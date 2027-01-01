# Starttest der Release-Pakete (Job smoke im Release-Workflow), für Linux (.deb), Windows (.msi) und macOS (.dmg):
# installieren wie ein Benutzer, „BankDesk Testbank“ (Mock-Bank, erfundene Daten) zweimal starten und beenden,
# dann einmal mit Neustart (AppRestart).
# Geprüft: Spring, verschlüsselte Datenbank, Flyway, Hauptfenster, normales Beenden (stop()), Datenordner und das
# CDS-Archiv nach dem ersten Beenden (Feature 40). Nicht geprüft: Gatekeeper/SmartScreen, Schlüsselbund-Dialoge,
# Update-Funktion. Das Masterpasswort ist ein erfundener Testwert für eine leere Datenbank.
param(
    [Parameter(Mandatory)] [string] $Packages,
    [string] $LogDir = 'smoke-logs',
    [int] $TimeoutSeconds = 180
)
$ErrorActionPreference = 'Stop'
New-Item -ItemType Directory -Force $LogDir | Out-Null
$LogDir = (Resolve-Path $LogDir).Path
$Packages = (Resolve-Path $Packages).Path

function Get-Package([string] $filter) {
    $file = Get-ChildItem -LiteralPath $Packages -Filter $filter | Where-Object Name -notlike '*portable*' | Select-Object -First 1
    if (-not $file) { throw "Kein Paket $filter in $Packages" }
    $file.FullName
}

if ($IsWindows) {
    $msi = Get-Package '*.msi'
    $install = Start-Process msiexec.exe -ArgumentList '/i', "`"$msi`"", '/qn', '/l*v', "`"$LogDir\install.log`"" -Wait -PassThru
    if ($install.ExitCode -ne 0) { throw "msiexec endete mit $($install.ExitCode), Protokoll $LogDir\install.log" }
    $program = Join-Path $env:LOCALAPPDATA 'Programs\BankDesk'
    $command = @(Join-Path $program 'BankDesk Testbank.exe')
    $data = Join-Path $env:LOCALAPPDATA 'BankDesk'
    $archive = Join-Path $program 'app\bankdesk.jsa'
} elseif ($IsMacOS) {
    $dmg = Get-Package '*.dmg'
    $mount = '/tmp/bankdesk-dmg'
    # Das DMG zeigt die Lizenz (jpackage --license-file); ohne Zustimmung bricht hdiutil ab („attach canceled“)
    bash -c "yes | hdiutil attach -nobrowse -readonly -mountpoint '$mount' '$dmg' > /dev/null"
    if ($LASTEXITCODE -ne 0) { throw "hdiutil attach endete mit $LASTEXITCODE" }
    try {
        Copy-Item -Recurse -Force (Join-Path $mount 'BankDesk.app') '/Applications/'
    } finally {
        hdiutil detach $mount | Out-Null
    }
    $command = @('/Applications/BankDesk.app/Contents/MacOS/BankDesk Testbank')
    $data = Join-Path $HOME 'Library/Application Support/BankDesk'
    $archive = Join-Path $HOME 'Library/Caches/BankDesk/bankdesk.jsa'
} else {
    $deb = Get-Package '*.deb'
    # Der Runner ist ein Server ohne Menüverzeichnisse: prüft zugleich, dass das Paket dann trotzdem installiert
    # und die Menüeinträge als Dateien des Pakets anlegt (Bug 14, linuxResources in build.gradle.kts).
    sudo apt-get install -y $deb
    if ($LASTEXITCODE -ne 0) { throw "apt-get install endete mit $LASTEXITCODE" }
    if (-not (Test-Path '/usr/share/applications/bankdesk-BankDesk.desktop')) { throw 'Menüeintrag fehlt in /usr/share/applications' }
    # ohne Bildschirm: virtueller X-Server, damit die echte GTK-Oberfläche von JavaFX läuft
    $command = @('xvfb-run', '-a', '/opt/bankdesk/bin/BankDesk Testbank')
    $xdg = if ($env:XDG_DATA_HOME) { $env:XDG_DATA_HOME } else { Join-Path $HOME '.local/share' }
    $data = Join-Path $xdg 'bankdesk'
    $archive = Join-Path $HOME '.cache/bankdesk/bankdesk.jsa'
}
$log = Join-Path $data 'log/bankdesk.log'
if (Test-Path -LiteralPath $data) { throw "Datenordner $data gibt es schon; der Test braucht einen frischen Runner" }

$env:BANKDESK_DB_PASSWORD = 'starttest-erfunden-1'
$env:JAVA_TOOL_OPTIONS = '-Dbankdesk.smoke-test=true'

function Invoke-BankDesk([string] $run, [int] $windowsExpected = 1) {
    $info = [System.Diagnostics.ProcessStartInfo]::new($command[0])
    foreach ($argument in $command | Select-Object -Skip 1) { $info.ArgumentList.Add($argument) }
    $info.UseShellExecute = $false
    $info.RedirectStandardOutput = $true
    $info.RedirectStandardError = $true
    $before = if (Test-Path -LiteralPath $log) { @(Select-String -LiteralPath $log -Pattern 'Hauptfenster geöffnet').Count } else { 0 }
    $started = [DateTimeOffset]::Now
    $process = [System.Diagnostics.Process]::Start($info)
    $stdout = $process.StandardOutput.ReadToEndAsync()
    $stderr = $process.StandardError.ReadToEndAsync()
    $exited = $process.WaitForExit($TimeoutSeconds * 1000)
    if (-not $exited) {
        $process.Kill($true)
    }
    $process.WaitForExit()
    Set-Content -LiteralPath (Join-Path $LogDir "$run.out") -Value ($stdout.Result + $stderr.Result)
    if (-not $exited) { throw "${run}: BankDesk hat sich nach $TimeoutSeconds s nicht beendet" }
    if ($process.ExitCode -ne 0) { throw "${run}: BankDesk endete mit $($process.ExitCode), Ausgabe in $LogDir\$run.out" }
    if (-not (Test-Path -LiteralPath $log)) { throw "${run}: kein Log unter $log" }
    $windows = @(Select-String -LiteralPath $log -Pattern 'Hauptfenster geöffnet')
    if ($windows.Count -lt $before + $windowsExpected) { throw "${run}: 'Hauptfenster geöffnet' $($windows.Count - $before)-mal statt $windowsExpected-mal in $log" }
    $opened = [DateTimeOffset]::Parse(($windows[-1].Line -split '\s+')[0])
    $seconds = [math]::Round(($opened - $started).TotalSeconds, 1)
    Write-Host "${run}: Hauptfenster nach $seconds s, beendet mit 0"
    $seconds
}

$first = Invoke-BankDesk 'erster-start'
if (-not (Test-Path -LiteralPath $archive)) { throw "CDS-Archiv $archive fehlt nach dem ersten Beenden" }
$size = [math]::Round((Get-Item -LiteralPath $archive).Length / 1MB)
Write-Host "CDS-Archiv $archive ($size MB)"
$second = Invoke-BankDesk 'zweiter-start'
# Neustart wie nach dem Zurückspielen einer Datensicherung (Bug 17): Das alte BankDesk endet erst mit 0, wenn das neue sein
# Hauptfenster gezeigt hat; bleibt das aus, zeigt es eine Meldung und der Lauf scheitert an der Zeitgrenze.
$env:JAVA_TOOL_OPTIONS = '-Dbankdesk.smoke-test=true -Dbankdesk.smoke-restart=true'
$restart = Invoke-BankDesk 'neustart' 2
Copy-Item -LiteralPath $log -Destination $LogDir

if ($env:GITHUB_STEP_SUMMARY) {
    @("## Starttest $($PSVersionTable.OS)", '',
      '| Lauf | Hauptfenster nach |', '|---|---|',
      "| erster Start | $first s |", "| zweiter Start (mit CDS-Archiv, $size MB) | $second s |",
      "| Neustart (zweites Fenster, ab dem ersten Start) | $restart s |", '') |
        Out-File -Append -Encoding utf8 $env:GITHUB_STEP_SUMMARY
}
