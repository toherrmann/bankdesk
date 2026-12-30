# Prüft im Release-Workflow (windows-latest), dass das winget-Manifest (Feature 44) zum gebauten MSI passt:
# Manifest erzeugen, `winget validate`, mit winget installieren (MSI über einen HTTP-Server auf 127.0.0.1),
# Produktcode im Uninstall-Eintrag mit dem Manifest vergleichen, mit winget deinstallieren.
param(
    [Parameter(Mandatory)] [string] $Msi,
    [Parameter(Mandatory)] [string] $Version,
    [string] $Out = 'winget-manifest',
    [string] $LogDir = 'winget-logs'
)
$ErrorActionPreference = 'Stop'
New-Item -ItemType Directory -Force $LogDir | Out-Null

function Invoke-Checked([string] $what, [scriptblock] $command) {
    & $command
    if ($LASTEXITCODE -ne 0) { throw "$what endete mit $LASTEXITCODE" }
    Write-Host "ok: $what"
}

# winget ist nicht auf jedem Runner-Image vorhanden
if (-not (Get-Command winget -ErrorAction SilentlyContinue)) {
    Write-Host 'winget fehlt, wird eingerichtet'
    Install-PackageProvider -Name NuGet -Force | Out-Null
    Install-Module Microsoft.WinGet.Client -Force -Repository PSGallery | Out-Null
    Repair-WinGetPackageManager -AllUsers -Latest
    $env:PATH = "$env:LOCALAPPDATA\Microsoft\WindowsApps;$env:PATH"
}
winget --version

$port = 8765
$name = Split-Path -Leaf $Msi
Invoke-Checked 'Manifest erzeugen' {
    python src/packaging/winget/manifest.py --msi $Msi --version $Version --out $Out --url "http://127.0.0.1:$port/$name"
}
$manifest = Join-Path $Out $Version
Invoke-Checked 'winget validate' { winget validate --manifest $manifest --disable-interactivity }
$productCode = (Select-String -Path (Join-Path $manifest 'TorstenHerrmann.BankDesk.installer.yaml') `
    -Pattern "^ProductCode: '(.+)'").Matches[0].Groups[1].Value

Invoke-Checked 'lokale Manifeste erlauben' { winget settings --enable LocalManifestFiles }
$server = Start-Process python -ArgumentList '-m', 'http.server', $port, '--bind', '127.0.0.1', '--directory', (Split-Path -Parent (Resolve-Path $Msi)) -PassThru -WindowStyle Hidden
try {
    Start-Sleep -Seconds 2
    Invoke-Checked 'winget install' {
        winget install --manifest $manifest --silent --accept-package-agreements --accept-source-agreements `
            --disable-interactivity --log (Join-Path $LogDir 'install.log')
    }
} finally {
    Stop-Process -Id $server.Id -ErrorAction SilentlyContinue
}

# winget erkennt das installierte Paket über den Produktcode: Windows Installer muss genau diesen kennen
# (per Benutzer installiert, daher kein Eintrag unter HKCU\...\Uninstall, sondern in den Installer-Daten)
$installer = New-Object -ComObject WindowsInstaller.Installer
function Get-ProductInfo([string] $property) {
    $installer.GetType().InvokeMember('ProductInfo', 'GetProperty', $null, $installer, @($productCode, $property))
}
$state = $installer.GetType().InvokeMember('ProductState', 'GetProperty', $null, $installer, @($productCode))
if ($state -ne 5) {
    throw "Produkt $productCode nicht installiert (Zustand $state): Produktcode im Manifest passt nicht zum MSI"
}
$installed = @{
    Name      = Get-ProductInfo 'InstalledProductName'
    Version   = Get-ProductInfo 'VersionString'
    Publisher = Get-ProductInfo 'Publisher'
}
if ($installed.Version -ne $Version -or $installed.Name -ne 'BankDesk' -or $installed.Publisher -ne 'Torsten Herrmann') {
    throw "Installiertes Produkt passt nicht: $($installed.Name) $($installed.Version) $($installed.Publisher)"
}
Write-Host "ok: installiert als $productCode ($($installed.Name) $($installed.Version), $($installed.Publisher))"
$exe = Join-Path $env:LOCALAPPDATA 'Programs\BankDesk\BankDesk.exe'
if (-not (Test-Path $exe)) { throw "$exe fehlt nach winget install" }
Write-Host "ok: $exe"
winget list --name BankDesk --disable-interactivity --accept-source-agreements

Invoke-Checked 'winget uninstall' {
    winget uninstall --product-code $productCode --silent --disable-interactivity --accept-source-agreements `
        --log (Join-Path $LogDir 'uninstall.log')
}
if (Test-Path $exe) { throw "$exe nach winget uninstall noch da" }
Write-Host 'ok: deinstalliert'
