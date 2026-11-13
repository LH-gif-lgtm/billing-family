# Verify MSI metadata without installing. Read-only.
param(
    [string]$MsiPath = "build\r12-installer\Billing-2.1.0.msi",
    [string]$ExpectedVersion = "2.1.0",
    [string]$ExpectedUpgradeCode = "75453E03-80E2-4682-96C3-66652429C9B9"
)
$ErrorActionPreference = "Stop"
$repo = (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path
Set-Location $repo
$msi = (Resolve-Path $MsiPath).Path
$lines = [System.Collections.Generic.List[string]]::new()
$problems = [System.Collections.Generic.List[string]]::new()
function Add([string]$text) { $lines.Add($text) | Out-Null; Write-Output $text }
Add "msi=$msi"
Add "bytes=$((Get-Item $msi).Length)"
Add "sha256=$((Get-FileHash $msi -Algorithm SHA256).Hash.ToLower())"
$signature = Get-AuthenticodeSignature $msi
Add "signatureStatus=$($signature.Status)"
Add "signer=$($signature.SignerCertificate.Subject)"

$installer = New-Object -ComObject WindowsInstaller.Installer
$db = $installer.GetType().InvokeMember("OpenDatabase", "InvokeMethod", $null, $installer, @($msi, 0))
$properties = @{}
$view = $db.GetType().InvokeMember("OpenView", "InvokeMethod", $null, $db, @("SELECT Property,Value FROM Property"))
$view.GetType().InvokeMember("Execute", "InvokeMethod", $null, $view, $null) | Out-Null
while ($true) {
    $record = $view.GetType().InvokeMember("Fetch", "InvokeMethod", $null, $view, $null)
    if (-not $record) { break }
    $key = $record.GetType().InvokeMember("StringData", "GetProperty", $null, $record, @(1))
    $value = $record.GetType().InvokeMember("StringData", "GetProperty", $null, $record, @(2))
    $properties[$key] = $value
}
foreach ($key in @("ProductName", "ProductVersion", "Manufacturer", "ProductCode", "UpgradeCode", "ALLUSERS")) {
    Add "$key=$($properties[$key])"
}
if ($properties["ProductName"] -ne "Billing") { $problems.Add("ProductName != Billing") | Out-Null }
if ($properties["ProductVersion"] -ne $ExpectedVersion) { $problems.Add("ProductVersion != $ExpectedVersion") | Out-Null }
if ($properties["UpgradeCode"] -ne "{$ExpectedUpgradeCode}") { $problems.Add("UpgradeCode != $ExpectedUpgradeCode") | Out-Null }
if ($properties["ALLUSERS"] -ne "1") { $problems.Add("ALLUSERS != 1 (per-machine expected)") | Out-Null }

$directories = @{}
$view2 = $db.GetType().InvokeMember("OpenView", "InvokeMethod", $null, $db, @("SELECT Directory,Directory_Parent,DefaultDir FROM Directory"))
$view2.GetType().InvokeMember("Execute", "InvokeMethod", $null, $view2, $null) | Out-Null
while ($true) {
    $record = $view2.GetType().InvokeMember("Fetch", "InvokeMethod", $null, $view2, $null)
    if (-not $record) { break }
    $name = $record.GetType().InvokeMember("StringData", "GetProperty", $null, $record, @(1))
    $parent = $record.GetType().InvokeMember("StringData", "GetProperty", $null, $record, @(2))
    $default = $record.GetType().InvokeMember("StringData", "GetProperty", $null, $record, @(3))
    $directories[$name] = "$parent|$default"
}
Add "INSTALLDIR=$($directories['INSTALLDIR'])"
if ($directories["INSTALLDIR"] -notmatch "^ProgramFiles64Folder\|Billing$") {
    $problems.Add("INSTALLDIR is not ProgramFiles64Folder\Billing") | Out-Null
}
if ($directories.Values -match "LocalAppDataFolder") {
    $problems.Add("installer uses LocalAppDataFolder (would collide with app data root)") | Out-Null
}
if ((Get-Item $msi).Length -lt 50MB) { $problems.Add("MSI smaller than expected") | Out-Null }

$removeDirs = @()
$view3 = $db.GetType().InvokeMember("OpenView", "InvokeMethod", $null, $db, @("SELECT DirProperty FROM RemoveFile"))
$view3.GetType().InvokeMember("Execute", "InvokeMethod", $null, $view3, $null) | Out-Null
while ($true) {
    $record = $view3.GetType().InvokeMember("Fetch", "InvokeMethod", $null, $view3, $null)
    if (-not $record) { break }
    $removeDirs += $record.GetType().InvokeMember("StringData", "GetProperty", $null, $record, @(1))
}
Add "removeFileDirs=$($removeDirs -join ',')"
foreach ($removeDir in $removeDirs) {
    if ($directories.ContainsKey($removeDir)) {
        Add "removeFileDirMapping=$removeDir -> $($directories[$removeDir])"
        if ($directories[$removeDir] -match "LocalAppDataFolder") {
            $problems.Add("RemoveFile touches LocalAppDataFolder (user data risk)") | Out-Null
        }
    } else {
        $problems.Add("RemoveFile references unknown directory: $removeDir") | Out-Null
    }
}
$shortcuts = 0
$view4 = $db.GetType().InvokeMember("OpenView", "InvokeMethod", $null, $db, @("SELECT Directory_ FROM Shortcut"))
$view4.GetType().InvokeMember("Execute", "InvokeMethod", $null, $view4, $null) | Out-Null
while ($true) {
    $record = $view4.GetType().InvokeMember("Fetch", "InvokeMethod", $null, $view4, $null)
    if (-not $record) { break }
    $shortcuts++
}
Add "shortcutEntries=$shortcuts"
if ($shortcuts -eq 0) { $problems.Add("no shortcut entries in MSI") | Out-Null }

if ($problems.Count -eq 0) {
    Add "result=INSTALLER_PACKAGE_VERIFIED"
} else {
    Add "result=INSTALLER_PACKAGE_FAILED"
    $problems | ForEach-Object { Add "problem=$_" }
}
$lines | Set-Content -Encoding UTF8 (Join-Path (Split-Path $msi -Parent) "INSTALLER_VERIFICATION.txt")
if ($problems.Count -gt 0) { exit 1 }
exit 0
