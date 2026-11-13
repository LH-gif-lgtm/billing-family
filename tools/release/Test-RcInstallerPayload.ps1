# Verify MSI payload by administrative extraction (no system install).
param(
    [string]$MsiPath = "build\r12-installer\Billing-2.1.0.msi",
    [string]$WorkDir = "build\r12-installer-payload",
    [switch]$StartGui
)
$ErrorActionPreference = "Stop"
$repo = (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path
Set-Location $repo
$msi = (Resolve-Path $MsiPath).Path
$root = Join-Path $repo $WorkDir
if ($root -notmatch [regex]::Escape((Join-Path $repo "build"))) {
    throw "WorkDir must stay under the repository build directory."
}
if (Test-Path $root) { Remove-Item -Recurse -Force $root }
New-Item -ItemType Directory -Force -Path $root | Out-Null
$process = Start-Process -FilePath "msiexec.exe" -ArgumentList @("/a", $msi, "/qn", "TARGETDIR=$root") -PassThru -Wait
$lines = [System.Collections.Generic.List[string]]::new()
$failures = [System.Collections.Generic.List[string]]::new()
function Add([string]$text) { $lines.Add($text) | Out-Null; Write-Output $text }
Add "msi=$msi"
Add "msiexecExit=$($process.ExitCode)"
if ($process.ExitCode -ne 0) { $failures.Add("administrative extraction failed") | Out-Null }
$exe = Get-ChildItem $root -Recurse -Filter Billing.exe -ErrorAction SilentlyContinue | Select-Object -First 1
if (-not $exe) { $failures.Add("Billing.exe missing from payload") | Out-Null } else {
    Add "exe=$($exe.FullName)"
    $app = $exe.Directory.FullName
    $jar = Join-Path $app "app\billing.jar"
    $lib = Join-Path $app "app\lib"
    $runtime = Join-Path $app "runtime\bin\server\jvm.dll"
    if (-not (Test-Path $jar)) { $failures.Add("billing.jar missing") | Out-Null } else {
        $payloadHash = (Get-FileHash $jar -Algorithm SHA256).Hash.ToLower()
        $candidate = Join-Path $repo "build\r12-rc\app-image\BillingRC\app\billing.jar"
        $candidateHash = if (Test-Path $candidate) { (Get-FileHash $candidate -Algorithm SHA256).Hash.ToLower() } else { "missing" }
        Add "payloadJarSha256=$payloadHash"
        Add "candidateJarSha256=$candidateHash"
        if ($payloadHash -ne $candidateHash) { $failures.Add("payload jar differs from candidate") | Out-Null }
    }
    Add "libJars=$(if (Test-Path $lib) { (Get-ChildItem $lib -Filter *.jar | Measure-Object).Count } else { 0 })"
    if (-not (Test-Path $runtime)) { $failures.Add("bundled runtime missing") | Out-Null }
    if ($StartGui) {
        $sandbox = Join-Path $root "sandbox"
        New-Item -ItemType Directory -Force -Path $sandbox | Out-Null
        & icacls $sandbox /inheritance:r /grant:r "$($env:USERDOMAIN)\$($env:USERNAME):(OI)(CI)F" | Out-Null
        $oldLocal, $oldRoaming = $env:LOCALAPPDATA, $env:APPDATA
        $env:LOCALAPPDATA = Join-Path $sandbox "LocalAppData"
        $env:APPDATA = Join-Path $sandbox "AppData"
        New-Item -ItemType Directory -Force -Path $env:LOCALAPPDATA, $env:APPDATA | Out-Null
        $gui = Start-Process -FilePath $exe.FullName -PassThru
        $deadline = (Get-Date).AddSeconds(30)
        $window = $null
        while ((Get-Date) -lt $deadline) {
            $window = Get-Process Billing -ErrorAction SilentlyContinue |
                Where-Object { $_.MainWindowHandle -ne [IntPtr]::Zero } | Select-Object -First 1
            if ($window) {
                $titleDeadline = (Get-Date).AddSeconds(5)
                while ([string]::IsNullOrWhiteSpace($window.MainWindowTitle) -and (Get-Date) -lt $titleDeadline) {
                    Start-Sleep -Milliseconds 250
                    $window.Refresh()
                }
                break
            }
            Start-Sleep -Milliseconds 300
        }
        Add "guiWindow=$(if ($window) { 'PASS' } else { 'FAIL' })"
        if ($window) { Add "guiTitle=$($window.MainWindowTitle)"; $window.CloseMainWindow() | Out-Null }
        Start-Sleep -Seconds 4
        Get-Process Billing -ErrorAction SilentlyContinue | Stop-Process -Force -ErrorAction SilentlyContinue
        $env:LOCALAPPDATA, $env:APPDATA = $oldLocal, $oldRoaming
        if (-not $window) { $failures.Add("extracted GUI did not start") | Out-Null }
    }
}
Add "result=$(if ($failures.Count -eq 0) { 'INSTALLER_PAYLOAD_VERIFIED' } else { 'INSTALLER_PAYLOAD_FAILED' })"
$failures | ForEach-Object { Add "problem=$_" }
Add "checkedAt=$(Get-Date -Format o)"
$lines | Set-Content -Encoding UTF8 (Join-Path $root "PAYLOAD_VERIFICATION.txt")
if ($failures.Count -gt 0) { exit 1 }
exit 0
