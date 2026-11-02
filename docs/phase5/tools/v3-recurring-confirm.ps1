$env:BILLING_APP_ROOT = 'C:\Users\L.L\AppData\Local\Temp\Billing-2.1.0-RB5-Gate\Billing'
. "$PSScriptRoot\f1-common.ps1"
$pendingTab = B '5b6F56Gu6K6k6LSm5Y2V'
$ruleName = B 'VjPlm7rlrprniankuJrotLk='
$confirm = B '5qC45a+55bm256Gu6K6k5YWl6LSm'
Activate-App
Click-Ui (Find-Like (Root) $pendingTab 'ControlType.TabItem')
Start-Sleep -Seconds 2
Activate-App
Capture-Window 'v3-recurring-pending.png'
$row = Find-Like (Root) $ruleName 'ControlType.DataItem'
if ($null -eq $row) { throw 'pending rule row missing' }
Select-Item $row
Start-Sleep -Milliseconds 700
Click-Ui (Find-Name (Root) $confirm 'ControlType.Button')
Start-Sleep -Seconds 2
Capture-Window 'v3-recurring-confirm-dialog.png'
& "$PSScriptRoot\f1-click-dialog-mouse.ps1" '56Gu5a6a' | Out-Null
Start-Sleep -Seconds 4
Activate-App
Capture-Window 'v3-recurring-confirmed.png'
Write-Output 'V3_RECURRING_CONFIRM_DONE'
