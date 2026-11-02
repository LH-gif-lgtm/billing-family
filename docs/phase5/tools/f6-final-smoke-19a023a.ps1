$env:BILLING_APP_ROOT = 'C:\Users\L.L\AppData\Local\Temp\Billing-2.1.0-Final-Quality-Smoke-19a023a\Billing'
. "$PSScriptRoot\f1-common.ps1"
Start-App
$w = Wait-AppWindow (B '5a625bqt5oiQ5ZGY55m75b2V') 40
Activate-App
Capture-Window 'f6-final-candidate-login-19a023a.png'
$p = Get-Process Billing -ErrorAction SilentlyContinue | Where-Object { $_.MainWindowHandle -ne 0 } | Select-Object -First 1
Write-Output "TITLE=$($p.MainWindowTitle)"
[void]$p.CloseMainWindow()
Start-Sleep -Seconds 3
$err = Join-Path $env:BILLING_APP_ROOT 'logs\error.log'
Write-Output "ERROR_LOG_BYTES=$((Get-Item $err).Length)"
Write-Output "STILL_RUNNING=$([bool](Get-Process Billing -ErrorAction SilentlyContinue))"
Write-Output 'F6_SMOKE_DONE'
