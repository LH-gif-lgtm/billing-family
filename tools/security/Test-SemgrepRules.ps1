param(
    [string]$Core = (Join-Path $env:USERPROFILE ".zcode\mimosa-runtime\semgrep-1.136.0\Lib\site-packages\semgrep\bin\semgrep-core.exe"),
    [string]$WorkRoot = "build\security-semgrep"
)
$ErrorActionPreference = "Stop"
$repo = (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path
Set-Location $repo
if (-not (Test-Path $Core)) { throw "semgrep-core not found: $Core" }
$root = Join-Path $repo $WorkRoot
if ($root -notmatch [regex]::Escape((Join-Path $repo "build"))) { throw "WorkRoot must stay under build." }
if (Test-Path $root) { Remove-Item -Recurse -Force $root }
New-Item -ItemType Directory -Force -Path $root | Out-Null
$config = Join-Path $repo "tools\security\semgrep\java-security.yml"
$fixtures = Join-Path $repo "tools\security\fixtures"
$results = @{}
foreach ($name in @("unsafe", "safe")) {
    $dir = Join-Path $root $name
    New-Item -ItemType Directory -Force -Path $dir | Out-Null
    $source = if ($name -eq "unsafe") { "UnsafeProbe.java.txt" } else { "SafeProbe.java.txt" }
    $target = Join-Path $dir "$name.java"
    Copy-Item (Join-Path $fixtures $source) $target
    $out = Join-Path $root "$name.json"
    $err = Join-Path $root "$name.err.txt"
    $oldEap = $ErrorActionPreference
    $ErrorActionPreference = "Continue"
    # Raw-byte redirection via cmd preserves semgrep-core's UTF-8 JSON. PowerShell
    # text redirection decodes child stdout with the OEM code page and corrupts
    # non-ASCII rule messages into unpaired surrogates, breaking ConvertFrom-Json.
    $cmdLine = '"' + $Core + '" -rules "' + $config + '" -json_nodots -lang java "' + $target + '" > "' + $out + '" 2> "' + $err + '"'
    & cmd /d /c $cmdLine
    $code = $LASTEXITCODE
    $ErrorActionPreference = $oldEap
    if ($code -ne 0) { throw "semgrep-core failed for $name ($code): $(Get-Content $err -Raw)" }
    $results[$name] = Get-Content $out -Raw -Encoding UTF8 | ConvertFrom-Json
}
$unsafeIds = @($results["unsafe"].results | ForEach-Object { $_.check_id } | Sort-Object -Unique)
$safeCount = @($results["safe"].results).Count
"UNSAFE_FINDINGS=$(@($results['unsafe'].results).Count)"
"UNSAFE_RULES=$($unsafeIds -join ',')"
"SAFE_FINDINGS=$safeCount"
$required = @(
    "billing-java-command-exec-concat",
    "billing-java-sql-concat-direct",
    "billing-java-weak-hash-md5"
)
$missing = $required | Where-Object { $unsafeIds -notcontains $_ }
if ($safeCount -ne 0 -or $missing.Count -gt 0) {
    "SEMGREP_RULE_TEST=FAIL"
    if ($missing.Count -gt 0) { "MISSING_RULES=$($missing -join ',')" }
    exit 1
}
"SEMGREP_RULE_TEST=PASS"
exit 0
