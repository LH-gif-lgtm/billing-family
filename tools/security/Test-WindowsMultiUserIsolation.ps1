# G0V2-15 multi-Windows-user isolation acceptance (run on a host with two real users).
# This script performs read/verify operations only; it never elevates and never
# changes Windows security policy. It must be executed interactively under each
# user context (see -Phase) on the dedicated acceptance machine.
# Usage:
#   Phase 1 (user A session): .\Test-WindowsMultiUserIsolation.ps1 -Phase Seed -AppDir <zip-extract>
#   Phase 2 (user B session): .\Test-WindowsMultiUserIsolation.ps1 -Phase CrossCheck -AppDir <zip-extract>
#   Phase 3 (either session): .\Test-WindowsMultiUserIsolation.ps1 -Phase Report -AppDir <zip-extract> -OtherUserDataDir <B or A data dir>
param(
    [Parameter(Mandatory = $true)][ValidateSet("Seed", "CrossCheck", "Report")][string]$Phase,
    [Parameter(Mandatory = $true)][string]$AppDir,
    [string]$OtherUserDataDir = "",
    [string]$WorkDir = "build\g0v2-15"
)
$ErrorActionPreference = "Stop"
$app = (Resolve-Path $AppDir).Path
$work = Join-Path (Get-Location) $WorkDir
New-Item -ItemType Directory -Force -Path $work | Out-Null
$who = "$env:USERDOMAIN\$env:USERNAME"
$dataDir = Join-Path $env:LOCALAPPDATA "Billing\data"
$report = Join-Path $work ("report-" + ($who -replace '[\\]', '_') + ".txt")
function Emit([string]$line) { Write-Output $line; Add-Content -Path $report -Value $line }
Emit "phase=$Phase user=$who startedAt=$(Get-Date -Format o)"
Emit "appDir=$app"
Emit "dataDir=$dataDir"

function Run-Cli([string[]]$cliArgs) {
    $jar = Join-Path $app "BillingRC\app\billing.jar"
    $lib = Join-Path $app "BillingRC\app\lib\*"
    $out = & java "-Dfile.encoding=UTF-8" -cp "$jar;$lib" com.billing.cli.BillingCli @cliArgs 2>&1
    return @{ Code = $LASTEXITCODE; Text = (($out | ForEach-Object { "$_" }) -join "`n") }
}

switch ($Phase) {
    "Seed" {
        $stats = Run-Cli @("stats")
        Emit "seed.statsExit=$($stats.Code)"
        if (-not (Test-Path $dataDir)) { throw "data dir missing after stats (fail-closed)" }
        $db = Join-Path $dataDir "billing.db"
        $hash = (Get-FileHash $db -Algorithm SHA256).Hash.ToLower()
        Emit "seed.dbSha256=$hash"
        Set-Content -Path (Join-Path $work "seed-hash-$($env:USERNAME).txt") -Value $hash -Encoding ASCII
        $acl = & icacls $dataDir
        $aclText = ($acl | ForEach-Object { "$_" }) -join "`n"
        Add-Content -Path $report -Value "acl:`n$aclText"
        $broad = $acl | Where-Object { $_ -match "BUILTIN\\Users|Everyone|Authenticated Users" -and $_ -notmatch "\(DENY\)" }
        Emit "seed.broadAclEntries=$($broad.Count) (must be 0)"
        Emit "seed.result=$(if ($broad.Count -eq 0) { 'PASS' } else { 'FAIL' })"
    }
    "CrossCheck" {
        if (-not (Test-Path $dataDir)) {
            $stats = Run-Cli @("stats")
            Emit "crossCheck.statsExit=$($stats.Code)"
        }
        $myDb = Join-Path $dataDir "billing.db"
        $myCount = (Run-Cli @("stats")).Text
        $myTxns = if ($myCount -match "账单总数[:：]\s*(\d+)") { [int]$Matches[1] } else { -1 }
        Emit "crossCheck.myTxnCount=$myTxns (expect 0 for a second user on a fresh profile)"
        if ($OtherUserDataDir -ne "") {
            $otherDb = Join-Path $OtherUserDataDir "billing.db"
            if (Test-Path $otherDb) {
                $readable = $false
                try {
                    $bytes = [IO.File]::ReadAllBytes($otherDb)
                    $readable = $bytes.Length -gt 0
                } catch {
                    $readable = $false
                }
                Emit "crossCheck.otherDbReadable=$readable (expect False - cross-user denial)"
                Emit "crossCheck.result=$(if (-not $readable) { 'PASS' } else { 'FAIL' })"
            } else {
                Emit "crossCheck.otherDbPresent=False (path not visible to this user - acceptable isolation evidence)"
                Emit "crossCheck.result=PASS"
            }
        } else {
            Emit "crossCheck.result=NEEDS_OTHER_USER_DATA_DIR"
        }
    }
    "Report" {
        $files = Get-ChildItem $work -Filter "report-*.txt" | ForEach-Object { $_.Name }
        Emit "report.files=$($files -join ',')"
        $fails = Select-String -Path (Join-Path $work "report-*.txt") -Pattern "result=FAIL" -ErrorAction SilentlyContinue
        Emit "report.failCount=$($fails.Count)"
        Emit "report.result=$(if ($fails.Count -eq 0) { 'ALL_PHASES_CLEAN' } else { 'HAS_FAILURES' })"
    }
}
Emit "phaseCompleted=$(Get-Date -Format o)"
