$env:BILLING_APP_ROOT = 'C:\Users\L.L\AppData\Local\Temp\Billing-2.1.0-RB5-Gate\Billing'
. "$PSScriptRoot\f1-common.ps1"
$budgetNav = B '6aKE566X'
$add = B '77yLIOiuvue9rumihOeulw=='
Start-App
[void](Login-As '' '482913' (B '5a625bqt5oiQ5ZGY55m75b2V'))
Activate-App
& "$PSScriptRoot\f1-dismiss-dialogs.ps1" | Out-Null
Invoke-Or-Press (Find-Name (Root) $budgetNav 'ControlType.Button')
Start-Sleep -Seconds 3
[void](Wait-Name (B '6aKE566X566h55CG') 10)
Activate-App
Capture-Window 'v3-budget-page.png'
Click-Ui (Find-Like (Root) $add 'ControlType.Button')
Start-Sleep -Seconds 2
Capture-Window 'v3-budget-dialog.png'
Dump-Names 160 | Out-File -Encoding utf8 "$PSScriptRoot\v3-last-dump.txt"
Write-Output 'V3_BUDGET_DIALOG_OPEN'
