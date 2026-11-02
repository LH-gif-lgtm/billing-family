$env:BILLING_APP_ROOT = 'C:\Users\L.L\AppData\Local\Temp\Billing-2.1.0-RB5-Gate\Billing'
. "$PSScriptRoot\f1-common.ps1"
$nav = B '5Zu65a6a6LSm5Y2V'
$add = B '77yLIOaWsOWinuWbuuWumui0puWNlQ=='
Start-App
[void](Login-As '' '482913' (B '5a625bqt5oiQ5ZGY55m75b2V'))
Activate-App
& "$PSScriptRoot\f1-dismiss-dialogs.ps1" | Out-Null
Invoke-Or-Press (Find-Name (Root) $nav 'ControlType.Button')
Start-Sleep -Seconds 3
[void](Wait-Name (B '5Zu65a6a6LSm5Y2V') 10)
Activate-App
Capture-Window 'v3-recurring-page.png'
Click-Ui (Find-Like (Root) $add 'ControlType.Button')
Start-Sleep -Seconds 2
Capture-Window 'v3-recurring-dialog.png'
Dump-Names 160 | Out-File -Encoding utf8 "$PSScriptRoot\v3-last-dump.txt"
Write-Output 'V3_RECURRING_DIALOG_OPEN'
