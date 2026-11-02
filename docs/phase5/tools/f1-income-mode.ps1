$env:BILLING_APP_ROOT = 'C:\Users\L.L\AppData\Local\Temp\Billing-2.1.0-Final-Quality-Gate-Fixed4\Billing'
. "$PSScriptRoot\f1-common.ps1"
$income = B '5pS25YWl'
Activate-App
$btn = Find-Name (Root) $income 'ControlType.Button'
Write-Output "BUTTON_FOUND=$($null -ne $btn) EN=$($btn.Current.IsEnabled) RECT=$($btn.Current.BoundingRectangle)"
Click-Ui $btn
Start-Sleep -Seconds 2
Activate-App
Capture-Window 'f1-11-income-mode.png'
Dump-Names 220 | Out-File -Encoding utf8 "$PSScriptRoot\f1-last-dump.txt"
Write-Output 'INCOME_MODE_DONE'
