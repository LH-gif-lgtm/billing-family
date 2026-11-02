$env:BILLING_APP_ROOT = 'C:\Users\L.L\AppData\Local\Temp\Billing-2.1.0-V3-Smoke\Billing'
. "$PSScriptRoot\f1-common.ps1"
Start-App
$w = Wait-AppWindow (B '5a625bqt5oiQ5ZGY55m75b2V') 40
Activate-App
Capture-Window 'v3-final-candidate-login.png'
$p = Get-Process Billing | Where-Object { $_.MainWindowHandle -ne 0 } | Select-Object -First 1
Write-Output "TITLE=$($p.MainWindowTitle)"
[void]$p.CloseMainWindow()
Start-Sleep -Seconds 3
Write-Output "ERROR_LOG_BYTES=$((Get-Item (Join-Path $env:BILLING_APP_ROOT 'logs\error.log')).Length)"
Write-Output "STILL_RUNNING=$([bool](Get-Process Billing -ErrorAction SilentlyContinue))"
Write-Output 'V3_SMOKE_DONE'
