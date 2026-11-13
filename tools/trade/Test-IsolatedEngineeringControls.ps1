# Isolated engineering security controls for the Billing project.
# This suite does NOT close G0-1/G0-2, does NOT approve release, and does NOT
# touch the real ledger. It produces auditable evidence under build\isolated-controls.
param(
    [string]$BaseRef = "d729643",
    [string]$MimosaCli = (Join-Path $env:USERPROFILE ".zcode\cli\plugins\cache\zcode-plugins-official\mimosa\1.0.3\payload\dist\cli.js"),
    [string]$WorkRoot = "build\isolated-controls"
)

$ErrorActionPreference = "Stop"
$repo = (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path
Set-Location $repo
$root = Join-Path $repo $WorkRoot
if ($root -notmatch [regex]::Escape((Join-Path $repo "build"))) {
    throw "WorkRoot must stay under build."
}
$stamp = Get-Date -Format "yyyyMMdd-HHmmss"
$runDir = Join-Path $root $stamp
New-Item -ItemType Directory -Force -Path $runDir | Out-Null
$lines = [System.Collections.Generic.List[string]]::new()
$failures = [System.Collections.Generic.List[string]]::new()
$controls = [ordered]@{}

function Add([string]$text) { $lines.Add($text) | Out-Null; Write-Output $text }
function Fail([string]$text) { $failures.Add($text) | Out-Null; Add "FAIL=$text" }
function Set-Control([string]$name, [string]$status, [string]$evidence) {
    $controls[$name] = [ordered]@{ status = $status; evidence = $evidence }
    Add ("control={0} status={1} evidence={2}" -f $name, $status, $evidence)
}

function Invoke-Tool {
    param([string]$FilePath, [string[]]$ArgList, [string]$OutFile, [string]$InFile = "")
    $errFile = "$OutFile.err.txt"
    $quoted = $ArgList | ForEach-Object { '"' + ($_ -replace '"', '\"') + '"' }
    $argLine = ($quoted -join " ")
    if ($FilePath -match '\.(cmd|bat)$') {
        $argLine = '/c "' + $FilePath + '" ' + $argLine
        $FilePath = $env:ComSpec
    }
    $params = @{
        FilePath = $FilePath
        ArgumentList = $argLine
        NoNewWindow = $true
        Wait = $true
        PassThru = $true
        RedirectStandardOutput = $OutFile
        RedirectStandardError = $errFile
    }
    if ($InFile) { $params.RedirectStandardInput = $InFile }
    $p = Start-Process @params
    return [pscustomobject]@{ Code = $p.ExitCode; Out = $OutFile; Err = $errFile }
}

function Invoke-Maven {
    param([string[]]$MvnArgs, [string]$OutFile)
    $old = $ErrorActionPreference
    $ErrorActionPreference = "Continue"
    & $mvn @MvnArgs 2>&1 | Out-File -FilePath $OutFile -Encoding UTF8
    $code = $LASTEXITCODE
    $ErrorActionPreference = $old
    return [pscustomobject]@{ Code = $code; Out = $OutFile; Err = $OutFile }
}

function Read-Surefire {
    param([string]$Dir, [string[]]$ClassNames)
    $result = [ordered]@{ tests = 0; skipped = 0; failures = 0; errors = 0; missing = @() }
    foreach ($name in $ClassNames) {
        $file = Join-Path $Dir ("TEST-" + $name + ".xml")
        if (-not (Test-Path $file)) {
            $result.missing += $name
            continue
        }
        [xml]$doc = Get-Content $file -Raw -Encoding UTF8
        $suite = $doc.testsuite
        $result.tests += [int]$suite.tests
        $result.skipped += [int]$suite.skipped
        $result.failures += [int]$suite.failures
        $result.errors += [int]$suite.errors
    }
    return [pscustomobject]$result
}

function Real-Ledger-Metadata {
    $real = Join-Path $env:LOCALAPPDATA "Billing\data\billing.db"
    if (-not (Test-Path $real)) {
        return [pscustomobject]@{ present = $false; ticks = 0; length = 0 }
    }
    $item = Get-Item $real
    return [pscustomobject]@{ present = $true; ticks = $item.LastWriteTimeUtc.Ticks; length = $item.Length }
}

Add "suite=isolated-engineering-controls"
Add "generatedAt=$(Get-Date -Format o)"
Add "repo=$repo"
Add "head=$((& git rev-parse HEAD).Trim())"
Add "baseRef=$BaseRef"
Add "mimosaCli=$MimosaCli"
Add "notice=This suite does not close G0-1/G0-2 and does not approve release."

$before = Real-Ledger-Metadata
Add "realLedgerPresent=$($before.present)"
Add "realLedgerTicksBefore=$($before.ticks) lengthBefore=$($before.length)"

# ---------------------------------------------------------------------------
# Control 1/2: Java IR enforce cross-file taint + SQL parameter-binding control.
# ---------------------------------------------------------------------------
$repro = Join-Path $repo "tools\trade\Repro-G01-JavaFlow.ps1"
$reproOut = Join-Path $runDir "java-ir-enforce.txt"
$r = Invoke-Tool -FilePath "powershell" `
    -ArgList @("-NoProfile", "-ExecutionPolicy", "Bypass", "-File", $repro) `
    -OutFile $reproOut
$reproText = Get-Content $reproOut -Raw -Encoding UTF8
Add "javaIrEnforceExit=$($r.Code)"
Add "javaIrEnforceResult=$((($reproText -split "`n") | Where-Object { $_ -match 'G01_PIPELINE_REPRODUCED|IR_ENFORCE:' }) -join ' | ')"
if ($r.Code -ne 0 -or $reproText -notmatch "G01_PIPELINE_REPRODUCED") {
    Fail "Java IR enforce cross-file reproduction did not pass"
    Set-Control "java_ir_enforce_cross_file" "FAIL" "java-ir-enforce.txt"
    Set-Control "sql_parameter_binding_negative" "FAIL" "java-ir-enforce.txt"
} else {
    $enforceLine = (($reproText -split "`n") | Where-Object { $_ -match "IR_ENFORCE:" } | Select-Object -First 1)
    if ($enforceLine -notmatch "sink_high=([1-9]\d*)" -or $enforceLine -notmatch "safe=0" -or $enforceLine -notmatch "whitelist=0") {
        Fail "IR enforce sink positive or safe/whitelist negative mismatch"
        Set-Control "java_ir_enforce_cross_file" "FAIL" "java-ir-enforce.txt"
        Set-Control "sql_parameter_binding_negative" "FAIL" "java-ir-enforce.txt"
    } else {
        Set-Control "java_ir_enforce_cross_file" "PASS" "java-ir-enforce.txt"
        Set-Control "sql_parameter_binding_negative" "PASS" "java-ir-enforce.txt"
    }
}

# ---------------------------------------------------------------------------
# Control 3/4/6: permissions, cost/export, same-session revocation (modern).
# ---------------------------------------------------------------------------
$mvn = (Get-Command mvn -ErrorAction Stop).Source
$modernClasses = @(
    "com.billing.integration.ContractPermissionTest",
    "com.billing.integration.VoucherSecurityTest",
    "com.billing.integration.ReportGatewayTest"
)
$modernLog = Join-Path $runDir "modern-permission-cost-export.log"
$m = Invoke-Maven -MvnArgs @("-o", "-B", "-f", "p5-modern\pom.xml", "-pl", "billing-integration", "-am",
        "test", "-Dtest=ContractPermissionTest,VoucherSecurityTest,ReportGatewayTest",
        "-Dsurefire.failIfNoSpecifiedTests=false") -OutFile $modernLog
$modernXml = Join-Path $repo "p5-modern\billing-integration\target\surefire-reports"
$modern = Read-Surefire $modernXml $modernClasses
Add "modernExit=$($m.Code) tests=$($modern.tests) skipped=$($modern.skipped) failures=$($modern.failures) errors=$($modern.errors) missing=$($modern.missing -join ',')"
if ($m.Code -ne 0 -or $modern.missing.Count -gt 0 -or $modern.tests -le 0 -or
    $modern.skipped -ne 0 -or $modern.failures -ne 0 -or $modern.errors -ne 0) {
    Fail "Modern permission/cost/export controls failed"
    Set-Control "sensitive_read_permission_negative" "FAIL" "modern-permission-cost-export.log"
    Set-Control "cost_and_export_permission" "FAIL" "modern-permission-cost-export.log"
    Set-Control "same_session_revocation" "FAIL" "modern-permission-cost-export.log"
} else {
    Set-Control "sensitive_read_permission_negative" "PASS" "modern-permission-cost-export.log"
    Set-Control "cost_and_export_permission" "PASS" "modern-permission-cost-export.log"
    Set-Control "same_session_revocation" "PASS" "modern-permission-cost-export.log"
}

# ---------------------------------------------------------------------------
# Control 5/6/7/8: repository isolation, revocation, path safety, backup/restore.
# ---------------------------------------------------------------------------
$formalClasses = @(
    "com.billing.app.AppPathsProductionTest",
    "com.billing.security.RoleChangeSessionSecurityTest",
    "com.billing.backup.PathBoundarySecurityTest",
    "com.billing.backup.BackupRestoreTest"
)
$formalLog = Join-Path $runDir "formal-isolation-session-path-backup.log"
$f = Invoke-Maven -MvnArgs @("-o", "-B",
        "-Dtest=AppPathsProductionTest,RoleChangeSessionSecurityTest,PathBoundarySecurityTest,BackupRestoreTest",
        "-Dsurefire.failIfNoSpecifiedTests=false", "test") -OutFile $formalLog
$formalXml = Join-Path $repo "target\surefire-reports"
$formal = Read-Surefire $formalXml $formalClasses
Add "formalExit=$($f.Code) tests=$($formal.tests) skipped=$($formal.skipped) failures=$($formal.failures) errors=$($formal.errors) missing=$($formal.missing -join ',')"
if ($f.Code -ne 0 -or $formal.missing.Count -gt 0 -or $formal.tests -le 0 -or
    $formal.skipped -ne 0 -or $formal.failures -ne 0 -or $formal.errors -ne 0) {
    Fail "Formal isolation/session/path/backup controls failed"
    Set-Control "repository_isolation" "FAIL" "formal-isolation-session-path-backup.log"
    Set-Control "same_session_revocation" "FAIL" "formal-isolation-session-path-backup.log"
    Set-Control "path_safety" "FAIL" "formal-isolation-session-path-backup.log"
    Set-Control "backup_restore" "FAIL" "formal-isolation-session-path-backup.log"
} else {
    Set-Control "repository_isolation" "PASS" "formal-isolation-session-path-backup.log"
    Set-Control "same_session_revocation" "PASS" "formal-isolation-session-path-backup.log"
    Set-Control "path_safety" "PASS" "formal-isolation-session-path-backup.log"
    Set-Control "backup_restore" "PASS" "formal-isolation-session-path-backup.log"
}

$after = Real-Ledger-Metadata
Add "realLedgerTicksAfter=$($after.ticks) lengthAfter=$($after.length)"
if ($before.present -ne $after.present -or $before.ticks -ne $after.ticks -or $before.length -ne $after.length) {
    Fail "real ledger metadata changed during controls"
    Set-Control "repository_isolation" "FAIL" "real-ledger-metadata.txt"
} else {
    Add "realLedgerMetadataUnchanged=True"
}
@("present=$($after.present)", "ticksBefore=$($before.ticks)", "ticksAfter=$($after.ticks)",
  "lengthBefore=$($before.length)", "lengthAfter=$($after.length)") |
    Set-Content -Encoding UTF8 (Join-Path $runDir "real-ledger-metadata.txt")

# ---------------------------------------------------------------------------
# Control 9: G0-2 symlink status is informational, never a pass.
# ---------------------------------------------------------------------------
$g02Log = Join-Path $runDir "g02-symlink.log"
$g = Invoke-Maven -MvnArgs @("-o", "-B", "-Dtest=BackupPathMigrationReconciliationTest",
        "-Dsurefire.failIfNoSpecifiedTests=false", "test") -OutFile $g02Log
$g02 = Read-Surefire (Join-Path $repo "target\surefire-reports") @("com.billing.backup.BackupPathMigrationReconciliationTest")
Add "g02Exit=$($g.Code) tests=$($g02.tests) skipped=$($g02.skipped) failures=$($g02.failures) errors=$($g02.errors)"
if ($g02.failures -ne 0 -or $g02.errors -ne 0) {
    Set-Control "g02_symlink_status" "FAIL" "g02-symlink.log"
} elseif ($g02.skipped -gt 0) {
    Set-Control "g02_symlink_status" "NOT_VERIFIED" "g02-symlink.log"
} else {
    Set-Control "g02_symlink_status" "NOT_APPLICABLE_NO_SKIP" "g02-symlink.log"
}

# ---------------------------------------------------------------------------
# Control 10: changed files and call-chain review.
# ---------------------------------------------------------------------------
$changedFile = Join-Path $runDir "changed-files.txt"
$changed = @()
$oldEap = $ErrorActionPreference
$ErrorActionPreference = "Continue"
$changed += (& git diff --name-only "$BaseRef" -- . 2>$null)
$changed += (& git ls-files --others --exclude-standard 2>$null | Where-Object {
    $_ -match '^(src|p5-modern)/' -or
    $_ -match '^tools/trade/' -or
    $_ -match '^docs/trade-fusion/final-delivery/'
})
$ErrorActionPreference = $oldEap
$changed = $changed | Where-Object { $_ -and $_.Trim() } | Sort-Object -Unique
$changed | Set-Content -Encoding UTF8 $changedFile
Add "changedFiles=$($changed.Count)"
$changed | ForEach-Object { Add "changed=$_" }

$protectedFiles = @(
    "src/test/java/com/billing/ui/trade/TradeGuiE2ETest.java",
    "src/test/resources/ui/native-save-picker.ps1",
    "tools/trade/R6CallGraph.java"
)
$preExistingProtected = @($changed | Where-Object { $protectedFiles -contains $_ })
Add "preExistingProtectedChanged=$($preExistingProtected -join ',')"

$javaChanged = $changed | Where-Object {
    $_ -match '\.java$' -and ($_ -match '^src/' -or $_ -match '^p5-modern/') -and
    ($protectedFiles -notcontains $_)
}
$javaFindings = 0
$javaScanned = 0
foreach ($file in $javaChanged) {
    if (-not (Test-Path $file)) { continue }
    $scanOut = Join-Path $runDir ("changed-scan-" + [IO.Path]::GetFileNameWithoutExtension($file) + ".json")
    $s = Invoke-Tool -FilePath "node" `
        -ArgList @($MimosaCli, "scan", $file, "--project", ".", "--json",
            "--fail-on", "high", "--no-ignore-comments") -OutFile $scanOut
    $javaScanned++
    try {
        $sj = [IO.File]::ReadAllText($scanOut, (New-Object Text.UTF8Encoding($false))) | ConvertFrom-Json
        $javaFindings += @($sj.findings | Where-Object { $_.severity -eq "high" }).Count
    } catch {
        Fail "changed Java scan output unreadable: $file"
    }
}
Add "changedJavaScanned=$javaScanned changedJavaHigh=$javaFindings"
if ($javaFindings -gt 0) { Fail "changed Java files contain high findings" }

$psChanged = $changed | Where-Object {
    $_ -match '\.ps1$' -and (Test-Path $_) -and
    ((Resolve-Path $_).Path -ne (Resolve-Path $PSCommandPath).Path)
}
$psProblems = 0
foreach ($file in $psChanged) {
    $errors = $null
    [System.Management.Automation.Language.Parser]::ParseFile(
        (Resolve-Path $file).Path, [ref]$null, [ref]$errors) | Out-Null
    if ($errors.Count -gt 0) {
        $psProblems += 1
        Fail "PowerShell syntax error: $file"
    }
    $text = Get-Content $file -Raw -Encoding UTF8
    if ($text -match 'Invoke-Expression|\biex\b|DownloadString|FromBase64String\s*\(|-Verb\s+RunAs') {
        $psProblems += 1
        Fail "PowerShell dangerous pattern: $file"
    }
}
Add "changedPowerShellChecked=$($psChanged.Count) problems=$psProblems"

$protectedProblems = @()
$oldEap = $ErrorActionPreference
$ErrorActionPreference = "Continue"
$status = & git status --porcelain 2>$null
$ErrorActionPreference = $oldEap
foreach ($row in $status) {
    if ($row -match '^\s*[MADRCU]\s+(.+)$') {
        $path = $matches[1].Trim('"')
        $allowed = @(
            "src/test/java/com/billing/ui/trade/TradeGuiE2ETest.java",
            "src/test/resources/ui/native-save-picker.ps1",
            "tools/trade/R6CallGraph.java"
        )
        if (($path -match '^src/main/' -or $path -match '^dist/' -or
             $path -match '^release-personal/' -or $path -match '^data/' -or
             $path -match '^pom.xml$') -and ($allowed -notcontains $path)) {
            $protectedProblems += $path
        }
    }
}
if ($protectedProblems.Count -gt 0) {
    Fail "protected path changed: $($protectedProblems -join ',')"
}
Add "protectedPathProblems=$($protectedProblems.Count)"

if ($javaFindings -eq 0 -and $protectedProblems.Count -eq 0 -and $psProblems -eq 0) {
    Set-Control "changed_files_and_call_chain_review" "PASS" "changed-files.txt"
} else {
    Set-Control "changed_files_and_call_chain_review" "FAIL" "changed-files.txt"
}

# ---------------------------------------------------------------------------
# Summary
# ---------------------------------------------------------------------------
$mandatory = @(
    "java_ir_enforce_cross_file",
    "sql_parameter_binding_negative",
    "sensitive_read_permission_negative",
    "cost_and_export_permission",
    "repository_isolation",
    "same_session_revocation",
    "path_safety",
    "backup_restore",
    "changed_files_and_call_chain_review"
)
$mandatoryFailures = @($mandatory | Where-Object { $controls[$_].status -ne "PASS" })
$result = if ($failures.Count -eq 0 -and $mandatoryFailures.Count -eq 0) {
    "ISOLATED_ENGINEERING_CONTROLS_VERIFIED"
} else {
    "ISOLATED_ENGINEERING_CONTROLS_FAILED"
}
Add "result=$result"
Add "g02Status=$($controls['g02_symlink_status'].status)"
Add "note=This result is not G0_PASS and not RELEASE_APPROVED."
Add "checkedAt=$(Get-Date -Format o)"

$summaryTxt = Join-Path $runDir "CONTROLS_SUMMARY.txt"
$lines | Set-Content -Encoding UTF8 $summaryTxt
$json = [ordered]@{
    suite = "isolated-engineering-controls"
    result = $result
    head = (& git rev-parse HEAD).Trim()
    baseRef = $BaseRef
    checkedAt = (Get-Date -Format o)
    controls = $controls
    failures = $failures
    realLedger = @{ present = $after.present; metadataUnchanged = ($before.ticks -eq $after.ticks -and $before.length -eq $after.length) }
    note = "Not G0_PASS; not RELEASE_APPROVED."
}
$json | ConvertTo-Json -Depth 8 | Set-Content -Encoding UTF8 (Join-Path $runDir "CONTROLS_SUMMARY.json")
Write-Output "evidence=$runDir"
if ($result -ne "ISOLATED_ENGINEERING_CONTROLS_VERIFIED") { exit 1 }
exit 0
