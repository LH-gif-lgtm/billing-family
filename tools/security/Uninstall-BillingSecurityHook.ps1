param(
    [Parameter(Mandatory = $true)][string]$Repo,
    [string]$BackupDir = ""
)
$ErrorActionPreference = "Stop"
$repoPath = (Resolve-Path $Repo).Path
$gitDir = Join-Path $repoPath ".git"
if (-not (Test-Path $gitDir)) { throw "not a Git repository: $repoPath" }
$hook = Join-Path $gitDir "hooks\pre-commit"
if (-not $BackupDir) {
    $root = Join-Path $gitDir "billing-security-hook-backup"
    if (-not (Test-Path $root)) { throw "no Billing security hook backup directory" }
    $BackupDir = Get-ChildItem $root -Directory | Sort-Object Name -Descending |
        Select-Object -First 1 -ExpandProperty FullName
}
$BackupDir = (Resolve-Path $BackupDir).Path
$backupFile = Join-Path $BackupDir "pre-commit"
if (Test-Path $backupFile) {
    Copy-Item -LiteralPath $backupFile -Destination $hook -Force
    $restored = (Get-FileHash $hook -Algorithm SHA256).Hash.ToLower()
    $expected = (Get-FileHash $backupFile -Algorithm SHA256).Hash.ToLower()
    if ($restored -ne $expected) { throw "restored hook hash mismatch" }
    "rollback=restored backup=$backupFile sha256=$restored"
} else {
    $current = Get-Content $hook -Raw -ErrorAction SilentlyContinue
    if ($null -eq $current -or $current -notmatch "BillingSecurityGate") {
        throw "no backup and current hook is not the Billing security hook; refusing to delete"
    }
    Remove-Item -Force $hook
    "rollback=removed-billing-hook (previous state was ABSENT)"
}
"repo=$repoPath"
"checkedAt=$(Get-Date -Format o)"
exit 0
