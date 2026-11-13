param(
    [string]$MimosaCli = (Join-Path $env:USERPROFILE ".zcode\cli\plugins\cache\zcode-plugins-official\mimosa\1.0.3\payload\dist\cli.js"),
    [switch]$KeepTemp
)

$ErrorActionPreference = "Stop"

# G0-1 minimal reproduction: synthetic Java source/sink/control sample.
# The vulnerable sink is stored as .java.txt and materialized only in %TEMP%.
# This script never touches the real ledger, never runs the product, and never
# modifies the vendor Mimosa package.

$repo = (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path
$fixture = Join-Path $repo "docs\trade-fusion\final-delivery\evidence\gate0\g01-flow\fixture"
if (-not (Test-Path $fixture)) { throw "fixture directory not found: $fixture" }
if (-not (Test-Path $MimosaCli)) { throw "Mimosa CLI not found: $MimosaCli" }

$temp = Join-Path $env:TEMP ("mimosa-g01-flow-" + [Guid]::NewGuid().ToString("N"))
$project = Join-Path $temp "project"
$sourceDir = Join-Path $project "src\main\java\probe\flow"
$scanRoot = Join-Path $temp "scans"
New-Item -ItemType Directory -Force -Path $sourceDir | Out-Null
New-Item -ItemType Directory -Force -Path $scanRoot | Out-Null

Get-ChildItem $fixture -Filter "*.java.txt" | ForEach-Object {
    $dest = Join-Path $sourceDir ($_.Name -replace '\.txt$', '')
    Copy-Item -LiteralPath $_.FullName -Destination $dest
}

$javaFiles = Get-ChildItem $sourceDir -Filter "*.java"
if ($javaFiles.Count -ne 9) {
    throw "expected 9 synthetic Java files, found $($javaFiles.Count)"
}

$oldNoRuleUpdate = $env:MIMOSA_NO_RULE_UPDATE
$env:MIMOSA_NO_RULE_UPDATE = "1"
try {
    function Invoke-BillingMimosa {
        param([string[]]$CliArgs, [string]$OutFile, [string]$StdInPath = "")
        $errFile = "$OutFile.err.txt"
        $quoted = $CliArgs | ForEach-Object { '"' + ($_ -replace '"', '\"') + '"' }
        $argLine = ($quoted -join " ")
        $params = @{
            FilePath = "node"
            ArgumentList = @(('"' + $MimosaCli + '"'), $argLine)
            NoNewWindow = $true
            Wait = $true
            PassThru = $true
            RedirectStandardOutput = $OutFile
            RedirectStandardError = $errFile
        }
        if ($StdInPath) { $params.RedirectStandardInput = $StdInPath }
        $proc = Start-Process @params
        return [pscustomobject]@{ Code = $proc.ExitCode; Path = $OutFile; ErrPath = $errFile }
    }

    $normalFile = Join-Path $temp "normal.json"
    $normal = Invoke-BillingMimosa -CliArgs @("scan", $project, "--deep", "--json") -OutFile $normalFile
    if ($normal.Code -ne 0) { throw "normal scan exit $($normal.Code): $(Get-Content $normal.ErrPath -Raw)" }
    $sealedFile = Join-Path $temp "sealed.json"
    $sealed = Invoke-BillingMimosa -CliArgs @("security-scan", "run", $project, "--deep", "--json", "--output-dir", $scanRoot) -OutFile $sealedFile
    if ($sealed.Code -ne 0) { throw "sealed scan exit $($sealed.Code): $(Get-Content $sealed.ErrPath -Raw)" }

    $utf8 = New-Object System.Text.UTF8Encoding($false)
    $normalObj = [IO.File]::ReadAllText($normalFile, $utf8) | ConvertFrom-Json
    $sealedObj = [IO.File]::ReadAllText($sealedFile, $utf8) | ConvertFrom-Json
    $coverage = [IO.File]::ReadAllText((Join-Path $sealedObj.scanDir "coverage.json"), $utf8) | ConvertFrom-Json
    $findings = [IO.File]::ReadAllText((Join-Path $sealedObj.scanDir "findings.json"), $utf8) | ConvertFrom-Json

    $facts = $normalObj.callGraph.factsV1.coverage
    $path = $coverage.phases.pathAnalysis
    $edgeCount = [int]$facts.emittedEdges
    $symbolCount = [int]$facts.discoveredSymbols
    $sealedFunctions = [int]$path.observed.functions
    $sealedEdges = [int]$path.observed.callEdges
    $findingCount = @($findings.findings).Count

    $enforceArgs = @("scan", "--stdin", "java", "--json", "--ir-mode", "enforce",
        "--fail-on", "high", "--no-ignore-comments", "--chains", $project)
    $sinkFile = Join-Path $temp "enforce-sink.json"
    $sinkRun = Invoke-BillingMimosa -CliArgs $enforceArgs -OutFile $sinkFile `
        -StdInPath (Join-Path $fixture "SqlRunner.java.txt")
    $sinkObj = [IO.File]::ReadAllText($sinkFile, $utf8) | ConvertFrom-Json
    $sinkHigh = @($sinkObj.findings | Where-Object { $_.severity -eq "high" }).Count

    $safeFile = Join-Path $temp "enforce-safe.json"
    $safeRun = Invoke-BillingMimosa -CliArgs $enforceArgs -OutFile $safeFile `
        -StdInPath (Join-Path $fixture "SafeRepository.java.txt")
    $safeObj = [IO.File]::ReadAllText($safeFile, $utf8) | ConvertFrom-Json
    $safeCount = @($safeObj.findings).Count

    $whiteFile = Join-Path $temp "enforce-whitelist.json"
    $whiteRun = Invoke-BillingMimosa -CliArgs $enforceArgs -OutFile $whiteFile `
        -StdInPath (Join-Path $fixture "WhitelistService.java.txt")
    $whiteObj = [IO.File]::ReadAllText($whiteFile, $utf8) | ConvertFrom-Json
    $whiteCount = @($whiteObj.findings).Count

    Write-Host ("NORMAL: symbols={0} edges={1} coverage={2} reasons={3}" -f `
        $symbolCount, $edgeCount, $facts.status, (($facts.reasons) -join ","))
    Write-Host ("NORMAL engines: project_model={0} business_logic_evidence={1}" -f `
        $normalObj.coverage.engines.project_model.status, `
        $normalObj.coverage.engines.business_logic_evidence.status)
    Write-Host ("SEALED: completeness={0} runStatus={1} pathAnalysis={2} functions={3} callEdges={4} traces={5} findings={6}" -f `
        $coverage.completeness, $coverage.runStatus, $path.status, `
        $sealedFunctions, $sealedEdges, $path.observed.traces, $findingCount)
    Write-Host ("SEALED gaps: {0}" -f (($coverage.gaps) -join " | "))
    Write-Host ("IR_ENFORCE: sink_high={0} (exit {1}) safe={2} (exit {3}) whitelist={4} (exit {5})" -f `
        $sinkHigh, $sinkRun.Code, $safeCount, $safeRun.Code, $whiteCount, $whiteRun.Code)

    $ok = ($edgeCount -gt 0) -and ($sealedFunctions -eq 0) -and ($sealedEdges -eq 0) `
        -and ($findingCount -eq 0) -and ($sinkHigh -ge 1) `
        -and ($safeCount -eq 0) -and ($whiteCount -eq 0)
    if (-not $ok) {
        Write-Host "G01_PIPELINE_NOT_REPRODUCED"
        exit 2
    }
    Write-Host "G01_PIPELINE_REPRODUCED"
    exit 0
}
finally {
    if ($oldNoRuleUpdate -eq $null) { Remove-Item Env:\MIMOSA_NO_RULE_UPDATE -ErrorAction SilentlyContinue }
    else { $env:MIMOSA_NO_RULE_UPDATE = $oldNoRuleUpdate }
    if (-not $KeepTemp) {
        Remove-Item -LiteralPath $temp -Recurse -Force -ErrorAction SilentlyContinue
    } else {
        Write-Host "kept: $temp"
    }
}
