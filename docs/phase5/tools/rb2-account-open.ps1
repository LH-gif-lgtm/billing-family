$env:BILLING_APP_ROOT = 'C:\Users\L.L\AppData\Local\Temp\Billing-2.1.0-RB3-Gate\Billing'
. "$PSScriptRoot\f1-common.ps1"
$accountNav = B '6LSm5oi3'
$addAccount = B '5paw5aKe6LSm5oi3'
Start-App
[void](Login-As '' '482913' (B '5a625bqt5oiQ5ZGY55m75b2V'))
Activate-App
& "$PSScriptRoot\f1-dismiss-dialogs.ps1" | Out-Null
Invoke-Or-Press (Find-Name (Root) $accountNav 'ControlType.Button')
Start-Sleep -Seconds 3
[void](Wait-Name (B '6LSm5oi3566h55CG') 10)
Activate-App
Capture-Window 'rb2-account-page.png'
Click-Ui (Find-Like (Root) $addAccount 'ControlType.Button')
Start-Sleep -Seconds 2
Capture-Window 'rb2-account-dialog.png'
Dump-Names 120 | Out-File -Encoding utf8 "$PSScriptRoot\rb2-last-dump.txt"
Write-Output 'RB2_ACCOUNT_DIALOG_OPEN'
