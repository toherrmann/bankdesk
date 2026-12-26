# Prüft im Release-Workflow (windows-latest), dass Upgrade und Deinstallation des MSI den Datenordner
# %LOCALAPPDATA%\BankDesk nicht löschen. BankDesk 1.0.0 und 1.0.1 installierten dorthin, und jpackage löscht das
# Installationsverzeichnis beim Deinstallieren rekursiv (siehe wixResources in build.gradle.kts). Testdaten sind erfunden.
param(
    [Parameter(Mandatory)] [string] $NewMsi,
    [string] $OldRelease = 'v1.0.1',
    [string] $LogDir = 'msi-logs'
)
$ErrorActionPreference = 'Stop'
$data = Join-Path $env:LOCALAPPDATA 'BankDesk'
$program = Join-Path $env:LOCALAPPDATA 'Programs\BankDesk'
New-Item -ItemType Directory -Force $LogDir | Out-Null

function Invoke-Msi([string] $action, [string] $msi, [string] $name) {
    $log = Join-Path $LogDir "$name.log"
    $process = Start-Process msiexec.exe -ArgumentList $action, "`"$msi`"", '/qn', '/l*v', "`"$log`"" -Wait -PassThru
    if ($process.ExitCode -ne 0) {
        throw "msiexec $action $name endete mit $($process.ExitCode), Protokoll $log"
    }
    Write-Host "msiexec $action ${name}: ok"
}

function Assert-Path([string] $path, [bool] $exists, [string] $what) {
    if ((Test-Path -LiteralPath $path) -ne $exists) {
        Get-ChildItem -Recurse $env:LOCALAPPDATA\BankDesk, $env:LOCALAPPDATA\Programs\BankDesk -ErrorAction SilentlyContinue |
            Select-Object -ExpandProperty FullName | Write-Host
        throw "$what ($path) $(if ($exists) { 'fehlt' } else { 'ist noch da' })"
    }
    Write-Host "ok: $what"
}

function Write-TestData {
    New-Item -ItemType Directory -Force (Join-Path $data 'data') | Out-Null
    Set-Content -LiteralPath (Join-Path $data 'data\bankdesk.mv.db') -Value 'erfundene Testdaten'
    Set-Content -LiteralPath (Join-Path $data 'settings.properties') -Value 'updates.check-on-start=true'
}

# 1. Alte Version wie beim Benutzer: Programm und Daten im selben Ordner
gh release download $OldRelease --repo toherrmann/bankdesk --pattern '*windows-x64.msi' --dir alt --clobber
$oldMsi = (Get-ChildItem alt\*.msi | Select-Object -First 1).FullName
Invoke-Msi '/i' $oldMsi 'alt-installieren'
Assert-Path (Join-Path $data 'BankDesk.exe') $true 'alte Version in %LOCALAPPDATA%\BankDesk'
Write-TestData

# 2. Upgrade auf die neue Version: Daten bleiben, Programm im neuen Ordner, alte Programmdateien weg
Invoke-Msi '/i' $NewMsi 'upgrade'
Assert-Path (Join-Path $data 'data\bankdesk.mv.db') $true 'Datenbank nach dem Upgrade'
Assert-Path (Join-Path $data 'settings.properties') $true 'Einstellungen nach dem Upgrade'
Assert-Path (Join-Path $program 'BankDesk.exe') $true 'neue Version in %LOCALAPPDATA%\Programs\BankDesk'
Assert-Path (Join-Path $data 'BankDesk.exe') $false 'alte Programmdatei'

# 3. Deinstallieren der neuen Version: Programm weg, Daten bleiben
Invoke-Msi '/x' $NewMsi 'deinstallieren'
Assert-Path (Join-Path $program 'BankDesk.exe') $false 'Programm nach dem Deinstallieren'
Assert-Path (Join-Path $data 'data\bankdesk.mv.db') $true 'Datenbank nach dem Deinstallieren'

# 4. Neu installieren und wieder deinstallieren (ohne alte Version)
Invoke-Msi '/i' $NewMsi 'neu-installieren'
Invoke-Msi '/x' $NewMsi 'neu-deinstallieren'
Assert-Path (Join-Path $data 'data\bankdesk.mv.db') $true 'Datenbank nach erneutem Deinstallieren'
Write-Host 'Upgrade und Deinstallation behalten den Datenordner.'
