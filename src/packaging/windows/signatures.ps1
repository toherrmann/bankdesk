# Listet im Release-Workflow (windows-latest) den Authenticode-Status aller ausführbaren Dateien, die beim Installieren
# und Starten von BankDesk laufen: App-Image (Starter, Java-Laufzeit), DLL-Aktionen im MSI (Binary-Tabelle) und die
# nativen JavaFX-DLLs (JavaFX entpackt sie zur Laufzeit aus den Jars). Smart App Control blockiert nicht signierten Code
# ohne Ruf (Feature 41); die Liste zeigt, was davon betroffen sein kann. Nur Ausgabe, kein Abbruch.
param(
    [Parameter(Mandatory)] [string] $Image,
    [Parameter(Mandatory)] [string] $Msi,
    [string] $Work = 'signaturen'
)
$ErrorActionPreference = 'Stop'
New-Item -ItemType Directory -Force $Work | Out-Null
$rows = New-Object System.Collections.Generic.List[object]

function Add-Files([string] $source, [string] $root) {
    Get-ChildItem -LiteralPath $root -Recurse -File -Include *.exe, *.dll | ForEach-Object {
        $signature = Get-AuthenticodeSignature -LiteralPath $_.FullName
        $signer = if ($signature.SignerCertificate) { $signature.SignerCertificate.GetNameInfo('SimpleName', $false) } else { '' }
        $rows.Add([pscustomobject]@{
            Quelle = $source
            Datei = $_.FullName.Substring($root.Length).TrimStart('\')
            Status = "$($signature.Status)"
            Signiert = $signer
        })
    }
}

Add-Files 'App-Image' (Resolve-Path $Image).Path

# DLL-Aktionen des MSI: Binary-Tabelle über den Decompiler von WiX auspacken
$binaries = Join-Path $Work 'msi'
try {
    wix msi decompile $Msi -x $binaries -o (Join-Path $Work 'msi.wxs') | Out-Null
    if (Test-Path $binaries) {
        Get-ChildItem -LiteralPath $binaries -Recurse -File | Where-Object { $_.Extension -eq '' } |
            Rename-Item -NewName { $_.Name + '.dll' }
        Add-Files 'MSI' (Resolve-Path $binaries).Path
    }
} catch {
    Write-Warning "MSI nicht ausgepackt: $_"
}

# native JavaFX-Bibliotheken aus den Jars des Modulpfads
$javafx = Join-Path $Work 'javafx'
Get-ChildItem -LiteralPath $Image -Recurse -Filter 'javafx-*-win.jar' | ForEach-Object {
    $target = Join-Path $javafx $_.BaseName
    Expand-Archive -LiteralPath $_.FullName -DestinationPath $target -Force
}
if (Test-Path $javafx) {
    Add-Files 'JavaFX' (Resolve-Path $javafx).Path
}

$table = $rows | Sort-Object Quelle, Status, Datei
$table | Format-Table -AutoSize | Out-String -Width 300 | Write-Host
$unsigned = @($rows | Where-Object Status -ne 'Valid').Count
Write-Host "$($rows.Count) Dateien, davon $unsigned ohne gültige Signatur."

if ($env:GITHUB_STEP_SUMMARY) {
    $lines = @('## Signaturen der Windows-Pakete', '', "$($rows.Count) Dateien, davon $unsigned ohne gültige Signatur.", '',
        '| Quelle | Datei | Status | Signiert von |', '|---|---|---|---|')
    $lines += $table | ForEach-Object { "| $($_.Quelle) | $($_.Datei) | $($_.Status) | $($_.Signiert) |" }
    $lines | Out-File -Append -Encoding utf8 $env:GITHUB_STEP_SUMMARY
}
