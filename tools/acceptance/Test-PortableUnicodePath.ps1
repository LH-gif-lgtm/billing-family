param(
    [string]$ZipPath = "build\r12-portable\BillingRC-2.1.0-portable.zip"
)
$ErrorActionPreference = "Stop"
$repo = (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path
Set-Location $repo
$zip = (Resolve-Path $ZipPath).Path
$root = Join-Path $env:TEMP ("Billing 便携 中文 空格 " + [Guid]::NewGuid().ToString("N"))
$programRoot = Join-Path $root "程序 目录"
$dataRoot = Join-Path $root "数据 目录"
New-Item -ItemType Directory -Force -Path $programRoot, $dataRoot | Out-Null
$lines = [System.Collections.Generic.List[string]]::new()
function Add([string]$text) { $lines.Add($text) | Out-Null; Write-Output $text }
try {
    Expand-Archive -Path $zip -DestinationPath $programRoot
    $app = Join-Path $programRoot "BillingRC"
    $jar = Join-Path $app "app\billing.jar"
    $lib = Join-Path $app "app\lib\*"
    $exe = Join-Path $app "BillingRC.exe"
    $data = Join-Path $dataRoot "LocalAppData"
    $appData = Join-Path $dataRoot "AppData"
    New-Item -ItemType Directory -Force -Path $data, $appData | Out-Null
    & icacls $data /inheritance:r /grant:r "$($env:USERDOMAIN)\$($env:USERNAME):(OI)(CI)F" | Out-Null
    $env:LOCALAPPDATA = $data
    $env:APPDATA = $appData
    $java = (Get-Command java).Source
    function RunCli([string[]]$cliArgs) {
        $out = & $java -cp "$jar;$lib" com.billing.cli.BillingCli @cliArgs 2>&1
        return @{ Code = $LASTEXITCODE; Text = (($out | ForEach-Object { "$_" }) -join "`n") }
    }
    Add "root=$root"
    Add "program=$app"
    Add "data=$data"
    $seed = RunCli @("seed-demo", "--force")
    Add "seedExit=$($seed.Code)"
    $stats = RunCli @("stats")
    Add "statsExit=$($stats.Code)"
    Add "statsLine=$(($stats.Text -split "`n" | Where-Object { $_ -match '账单总数' }) -join '|')"
    $check = RunCli @("check")
    Add "checkExit=$($check.Code)"
    $db = Join-Path $data "Billing\data\billing.db"
    Add "dbExists=$([bool](Test-Path $db))"
    Add "programDbExists=$([bool](Test-Path (Join-Path $app 'data\billing.db')))"
    $proc = Start-Process -FilePath $exe -PassThru
    $deadline = (Get-Date).AddSeconds(30)
    $window = $null
    while ((Get-Date) -lt $deadline) {
        $window = Get-Process BillingRC -ErrorAction SilentlyContinue |
            Where-Object { $_.MainWindowHandle -ne [IntPtr]::Zero } | Select-Object -First 1
        if ($window) { break }
        Start-Sleep -Milliseconds 300
    }
    Add "guiWindow=$(if ($window) { 'PASS' } else { 'FAIL' })"
    Add "guiTitle=$($window.MainWindowTitle)"
    if ($window) { $window.CloseMainWindow() | Out-Null }
    Start-Sleep -Seconds 3
    Get-Process BillingRC -ErrorAction SilentlyContinue | Stop-Process -Force -ErrorAction SilentlyContinue
    $ok = ($seed.Code -eq 0) -and ($stats.Code -eq 0) -and ($stats.Text -match '145') -and
        ($check.Code -eq 0) -and (Test-Path $db) -and (-not (Test-Path (Join-Path $app 'data\billing.db'))) -and $window
    Add "result=$(if ($ok) { 'PORTABLE_UNICODE_PATH_VERIFIED' } else { 'PORTABLE_UNICODE_PATH_FAILED' })"
    Add "checkedAt=$(Get-Date -Format o)"
    $report = Join-Path $root "UNICODE_PATH_ACCEPTANCE.txt"
    $lines | Set-Content -Encoding UTF8 $report
    $artifact = Join-Path $repo "build\portable-unicode-path-report.txt"
    Copy-Item -LiteralPath $report -Destination $artifact -Force
    Write-Output "report=$report"
    Write-Output "artifact=$artifact"
    if (-not $ok) { exit 1 }
    exit 0
} finally {
    Remove-Item Env:\LOCALAPPDATA -ErrorAction SilentlyContinue
    Remove-Item Env:\APPDATA -ErrorAction SilentlyContinue
    Remove-Item -LiteralPath $root -Recurse -Force -ErrorAction SilentlyContinue
}
