# MSI lifecycle helper. Dry-run by default; never elevates.
# -Run requires an already-elevated shell and an isolated test machine/user.
param(
    [string]$MsiPath = "build\r12-installer\Billing-2.1.0.msi",
    [string]$UpgradeMsiPath = "build\r12-installer-211\Billing-2.1.1.msi",
    [string]$WorkDir = "build\r12-msi-lifecycle",
    [switch]$Run
)
$ErrorActionPreference = "Stop"
$repo = (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path
Set-Location $repo
$msi = (Resolve-Path $MsiPath).Path
$upgrade = if (Test-Path $UpgradeMsiPath) { (Resolve-Path $UpgradeMsiPath).Path } else { $null }
$identity = [Security.Principal.WindowsIdentity]::GetCurrent()
$principal = New-Object Security.Principal.WindowsPrincipal($identity)
$admin = $principal.IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)
$realLedger = Join-Path $env:LOCALAPPDATA "Billing\data\billing.db"
Write-Output "msi=$msi"
Write-Output "upgradeMsi=$upgrade"
Write-Output "elevated=$admin"
Write-Output "realLedgerPresent=$([bool](Test-Path $realLedger))"
Write-Output "scope=per-machine Program Files\Billing; user data stays in per-user LOCALAPPDATA"
if (-not $Run) {
    Write-Output "dryRun=true"
    Write-Output "action=Use a clean VM/test user, open an elevated PowerShell, then run this script with -Run."
    Write-Output "willDo=install 2.1.0 -> seed synthetic -> GUI -> upgrade 2.1.1 -> stats -> uninstall -> data retained -> reinstall -> uninstall"
    Write-Output "willNotDo=install on a machine with an existing real ledger; auto-elevate; delete real user data; change policy"
    exit 0
}
if (-not $admin) {
    Write-Output "result=REFUSED_NOT_ELEVATED"
    exit 3
}
if (Test-Path $realLedger) {
    Write-Output "result=REFUSED_REAL_LEDGER_PRESENT"
    exit 4
}
$root = Join-Path $repo $WorkDir
if ($root -notmatch [regex]::Escape((Join-Path $repo "build"))) { throw "WorkDir must stay under build." }
if (Test-Path $root) { Remove-Item -Recurse -Force $root }
New-Item -ItemType Directory -Force -Path $root | Out-Null
$env:LOCALAPPDATA = Join-Path $root "LocalAppData"
$env:APPDATA = Join-Path $root "AppData"
New-Item -ItemType Directory -Force -Path $env:LOCALAPPDATA, $env:APPDATA | Out-Null
$lines = [System.Collections.Generic.List[string]]::new()
function Add([string]$text) { $lines.Add($text) | Out-Null; Write-Output $text }
function Install-Msi([string]$file, [string]$tag) {
    $log = Join-Path $root "$tag-install.log"
    $p = Start-Process msiexec.exe -ArgumentList @("/i", $file, "/qn", "/norestart", "/l*v", $log) -PassThru -Wait
    Add "$tag-installExit=$($p.ExitCode)"
    return $p.ExitCode
}
function Uninstall-Msi([string]$file, [string]$tag) {
    $log = Join-Path $root "$tag-uninstall.log"
    $p = Start-Process msiexec.exe -ArgumentList @("/x", $file, "/qn", "/norestart", "/l*v", $log) -PassThru -Wait
    Add "$tag-uninstallExit=$($p.ExitCode)"
    return $p.ExitCode
}
$exe = "C:\Program Files\Billing\Billing.exe"
$jar = "C:\Program Files\Billing\app\billing.jar"
$lib = "C:\Program Files\Billing\app\lib\*"
$java = (Get-Command java -ErrorAction Stop).Source
function Cli([string[]]$args) {
    $out = & $java -cp "$jar;$lib" com.billing.cli.BillingCli @args 2>&1
    return @{ Code = $LASTEXITCODE; Text = (($out | ForEach-Object { "$_" }) -join "`n") }
}
function Stats([string]$text) {
    $map = [ordered]@{}
    foreach ($key in @('账单总数', '账户数量', '成员数量')) {
        if ($text -match ([regex]::Escape($key) + '\s*[:：]\s*(\d+)')) { $map[$key] = [int]$matches[1] }
    }
    return (($map.GetEnumerator() | ForEach-Object { "$($_.Key)=$($_.Value)" }) -join ';')
}

$installedMsi = $msi
$exit = Install-Msi $msi "base"
if ($exit -ne 0 -or -not (Test-Path $exe)) { Add "result=MSI_LIFECYCLE_FAILED"; $lines | Set-Content -Encoding UTF8 (Join-Path $root "MSI_LIFECYCLE.txt"); exit 1 }
$seed = Cli @("seed-demo", "--force")
Add "seedExit=$($seed.Code)"
$stats1 = Stats((Cli @("stats")).Text)
Add "statsAfterSeed=$stats1"
$gui = Start-Process -FilePath $exe -PassThru
$deadline = (Get-Date).AddSeconds(30)
while ((Get-Date) -lt $deadline) {
    $window = Get-Process Billing -ErrorAction SilentlyContinue | Where-Object { $_.MainWindowHandle -ne [IntPtr]::Zero } | Select-Object -First 1
    if ($window) { break }
    Start-Sleep -Milliseconds 300
}
Add "guiWindow=$(if ($window) { 'PASS' } else { 'FAIL' })"
if ($window) { $window.CloseMainWindow() | Out-Null }
Start-Sleep -Seconds 4
Get-Process Billing -ErrorAction SilentlyContinue | Stop-Process -Force -ErrorAction SilentlyContinue
if ($upgrade) {
    $exit = Install-Msi $upgrade "upgrade"
    if ($exit -ne 0) {
        Add "upgradeResult=FAILED"
    } else {
        Add "upgradeResult=PASS"
        $installedMsi = $upgrade
    }
}
$stats2 = Stats((Cli @("stats")).Text)
Add "statsAfterUpgrade=$stats2"
Add "statsPreservedAfterUpgrade=$($stats1 -eq $stats2)"
$exit = Uninstall-Msi $installedMsi "uninstall"
Add "programRemoved=$([bool](-not (Test-Path $exe)))"
Add "dataPreservedAfterUninstall=$([bool](Test-Path (Join-Path $env:LOCALAPPDATA 'Billing\data\billing.db')))"
$exit = Install-Msi $msi "reinstall"
$stats3 = ""
if ($exit -eq 0) {
    $stats3 = Stats((Cli @("stats")).Text)
    Add "statsPreservedAfterReinstall=$($stats1 -eq $stats3)"
    Add "reinstall=$stats3"
}
Uninstall-Msi $msi "final-uninstall" | Out-Null
Add "result=$(if ($stats1 -eq $stats2 -and $stats1 -eq $stats3) { 'MSI_LIFECYCLE_TESTED' } else { 'MSI_LIFECYCLE_FAILED' })"
$lines | Set-Content -Encoding UTF8 (Join-Path $root "MSI_LIFECYCLE.txt")
Add "evidence=$(Join-Path $root 'MSI_LIFECYCLE.txt')"
if ($lines -match "MSI_LIFECYCLE_FAILED") { exit 1 }
exit 0
