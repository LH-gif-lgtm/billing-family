# G0-2 admin runbook helper. Never elevates; without -Run it only prints the plan.
param(
    [switch]$Run,
    [string]$EvidenceDir = "build/g02-symlink"
)
$ErrorActionPreference = "Stop"
$repo = (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path
Set-Location $repo
$tests = "com.billing.backup.BackupPathMigrationReconciliationTest#t12ExternalSymbolicLinkWithMatchingShaIsRejected+t12InternalSymbolicLinkWithMatchingShaIsRejected"
$cmd = "mvn -o -B -Dtest=`"$tests`" test"

$identity = [Security.Principal.WindowsIdentity]::GetCurrent()
$principal = New-Object Security.Principal.WindowsPrincipal($identity)
$admin = $principal.IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)
$priv = (& "$env:SystemRoot\System32\whoami.exe" /priv 2>&1 | Select-String "SeCreateSymbolicLinkPrivilege")
$privEnabled = $priv -and ($priv.Line -match "Enabled")

Write-Output "repo=$repo"
Write-Output "elevated=$admin"
Write-Output "SeCreateSymbolicLinkPrivilege=$([bool]$priv) enabled=$([bool]$privEnabled)"
Write-Output "command=$cmd"

if (-not $Run) {
    Write-Output "dryRun=true"
    Write-Output "action=Open an elevated PowerShell, verify the privilege is Enabled, then re-run this script with -Run."
    Write-Output "note=The tests use JUnit @TempDir and TempDb only; they must not touch %LOCALAPPDATA%\Billing."
    exit 0
}
if (-not $admin -and -not $privEnabled) {
    Write-Output "result=REFUSED_NOT_PRIVILEGED"
    Write-Output "action=Do not auto-elevate; ask the user to run from an elevated console or enable Developer Mode."
    exit 3
}

$out = Join-Path $repo $EvidenceDir
if ($out -notmatch [regex]::Escape((Join-Path $repo "build"))) {
    throw "EvidenceDir must stay under the repository build directory."
}
if (Test-Path $out) { Remove-Item -Recurse -Force $out }
New-Item -ItemType Directory -Force -Path $out | Out-Null
$log = Join-Path $out "mvn-g02.txt"
$previous = $ErrorActionPreference
$ErrorActionPreference = "Continue"
try {
    & mvn -o -B "-Dtest=$tests" test *> $log
    $code = $LASTEXITCODE
} finally {
    $ErrorActionPreference = $previous
}
$report = Join-Path $repo "target\surefire-reports\com.billing.backup.BackupPathMigrationReconciliationTest.txt"
$summary = if (Test-Path $report) { (Get-Content $report | Select-String "Tests run:").Line } else { "surefire report missing" }
$evidence = @(
    "repo=$repo",
    "elevated=$admin",
    "privilegePresent=$([bool]$priv) privilegeEnabled=$([bool]$privEnabled)",
    "command=$cmd",
    "mavenExit=$code",
    "surefire=$summary",
    "result=$(if ($code -eq 0 -and $summary -match 'Skipped: 0' -and $summary -match 'Failures: 0' -and $summary -match 'Errors: 0') { 'G02_PASS' } else { 'G02_FAIL_OR_SKIPPED' })"
)
$evidence | Set-Content -Encoding UTF8 (Join-Path $out "G02_EVIDENCE.txt")
$evidence | ForEach-Object { Write-Output $_ }
if ($code -ne 0 -or $summary -notmatch "Skipped: 0") { exit 1 }
exit 0
