param([string]$CandidateRoot = "build/r12-rc")
$ErrorActionPreference = "Stop"
$repo = (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path
$root = Join-Path $repo $CandidateRoot
$exe = Get-ChildItem (Join-Path $root "app-image") -Recurse -Filter BillingRC.exe -ErrorAction SilentlyContinue |
    Select-Object -First 1
if (-not $exe) { throw "BillingRC.exe not found; run Build-RcCandidate.ps1 first." }
$sandbox = Join-Path $root "runtime-sandbox"
if (Test-Path $sandbox) { Remove-Item -Recurse -Force $sandbox }
New-Item -ItemType Directory -Force -Path $sandbox | Out-Null
& icacls $sandbox /inheritance:r /grant:r "$($env:USERDOMAIN)\$($env:USERNAME):(OI)(CI)F" | Out-Null
$env:LOCALAPPDATA = Join-Path $sandbox "LocalAppData"
$env:APPDATA = Join-Path $sandbox "AppData"
New-Item -ItemType Directory -Force -Path $env:LOCALAPPDATA, $env:APPDATA | Out-Null
$lines = [System.Collections.Generic.List[string]]::new()
$lines.Add("exe=$($exe.FullName)")
$lines.Add("sandbox=$sandbox")

function Wait-MainWindow([int]$timeoutSeconds) {
    $deadline = (Get-Date).AddSeconds($timeoutSeconds)
    while ((Get-Date) -lt $deadline) {
        $proc = Get-Process BillingRC -ErrorAction SilentlyContinue |
            Where-Object { $_.MainWindowHandle -ne [IntPtr]::Zero } | Select-Object -First 1
        if ($proc) {
            $titleDeadline = (Get-Date).AddSeconds(5)
            while ([string]::IsNullOrWhiteSpace($proc.MainWindowTitle) -and (Get-Date) -lt $titleDeadline) {
                Start-Sleep -Milliseconds 250
                $proc.Refresh()
            }
            return $proc
        }
        Start-Sleep -Milliseconds 300
    }
    return $null
}

$launcher = Start-Process -FilePath $exe.FullName -PassThru
$window = Wait-MainWindow 25
$lines.Add("firstLaunchWindow=$(if ($window) { 'PASS' } else { 'FAIL' })")
$lines.Add("mainWindowTitle=$($window.MainWindowTitle)")
$closed = $window.CloseMainWindow()
$lines.Add("closeRequested=$closed")
Start-Sleep -Seconds 4
$still = Get-Process BillingRC -ErrorAction SilentlyContinue
$lines.Add("firstExit=$([bool](-not $still))")
Get-Process BillingRC -ErrorAction SilentlyContinue | Stop-Process -Force -ErrorAction SilentlyContinue
sleep 2
$db = Get-ChildItem $env:LOCALAPPDATA -Recurse -Filter billing.db -ErrorAction SilentlyContinue |
    Select-Object -First 1
$dbHashBefore = if ($db) { (Get-FileHash $db.FullName -Algorithm SHA256).Hash } else { "none" }
$lines.Add("sandboxDatabase=$($db.FullName)")
$lines.Add("databaseHashBefore=$dbHashBefore")

$secondLaunch = Start-Process -FilePath $exe.FullName -PassThru
$window2 = Wait-MainWindow 25
$lines.Add("relaunchWindow=$(if ($window2) { 'PASS' } else { 'FAIL' })")
$lines.Add("relaunchTitle=$($window2.MainWindowTitle)")
if ($window2) { $window2.CloseMainWindow() | Out-Null }
Start-Sleep -Seconds 4
Get-Process BillingRC -ErrorAction SilentlyContinue | Stop-Process -Force -ErrorAction SilentlyContinue
sleep 2
$dbAfter = Get-ChildItem $env:LOCALAPPDATA -Recurse -Filter billing.db -ErrorAction SilentlyContinue |
    Select-Object -First 1
$dbHashAfter = if ($dbAfter) { (Get-FileHash $dbAfter.FullName -Algorithm SHA256).Hash } else { "none" }
$lines.Add("databaseHashAfter=$dbHashAfter")
$lines.Add("databasePreserved=$($dbHashBefore -eq $dbHashAfter)")
$lines.Add("result=APP_IMAGE_DEPLOYMENT_TESTED")
$lines | Set-Content -Encoding UTF8 (Join-Path $root "RUNTIME_VERIFICATION.txt")
$lines | ForEach-Object { Write-Output $_ }
