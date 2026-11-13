param(
    [string]$Deployment = "build\portable-accept\A",
    [string]$WorkRoot = "build\portable-export-smoke"
)
$ErrorActionPreference = "Stop"
$repo = (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path
Set-Location $repo
$a = (Resolve-Path $Deployment).Path
$jar = Join-Path $a "BillingRC\app\billing.jar"
$lib = Join-Path $a "BillingRC\app\lib\*"
$out = Join-Path $repo $WorkRoot
if (Test-Path $out) { Remove-Item -Recurse -Force $out }
New-Item -ItemType Directory -Force -Path $out | Out-Null
$javac = (Get-Command javac -ErrorAction Stop).Source
& $javac -cp "$jar;$lib" -d $out (Join-Path $repo "tools\acceptance\PortableExportSmoke.java")
if ($LASTEXITCODE -ne 0) { throw "javac failed" }
$oldLocal = $env:LOCALAPPDATA
$oldApp = $env:APPDATA
$env:LOCALAPPDATA = Join-Path $a "data\LocalAppData"
$env:APPDATA = Join-Path $a "data\AppData"
try {
    $java = (Get-Command java -ErrorAction Stop).Source
    & $java -cp "$out;$jar;$lib" PortableExportSmoke
    $code = $LASTEXITCODE
} finally {
    if ($null -eq $oldLocal) { Remove-Item Env:\LOCALAPPDATA -ErrorAction SilentlyContinue }
    else { $env:LOCALAPPDATA = $oldLocal }
    if ($null -eq $oldApp) { Remove-Item Env:\APPDATA -ErrorAction SilentlyContinue }
    else { $env:APPDATA = $oldApp }
}
$exportDir = Join-Path $a "data\LocalAppData\Billing\export"
$csv = Get-ChildItem $exportDir -Filter "*.csv" -ErrorAction SilentlyContinue |
    Sort-Object LastWriteTime -Descending | Select-Object -First 1
if (-not $csv) { throw "export file missing" }
"EXPORT_FILE=$($csv.FullName)"
"EXPORT_BYTES=$($csv.Length)"
if ($code -ne 0) { exit $code }
exit 0
