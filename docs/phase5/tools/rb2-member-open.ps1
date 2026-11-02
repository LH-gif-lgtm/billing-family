$env:BILLING_APP_ROOT = 'C:\Users\L.L\AppData\Local\Temp\Billing-2.1.0-RB3-Gate\Billing'
. "$PSScriptRoot\f1-common.ps1"
$family = B '5a625bqt5Lit5b+D'
$add = B '5paw5aKe5oiQ5ZGY'
Start-App
[void](Login-As '' '482913' (B '5a625bqt5oiQ5ZGY55m75b2V'))
Activate-App
& "$PSScriptRoot\f1-dismiss-dialogs.ps1" | Out-Null
Invoke-Or-Press (Find-Name (Root) $family 'ControlType.Button')
Start-Sleep -Seconds 3
[void](Wait-Name (B '5a625bqt5Y2P5L2c5Lit5b+D') 10)
Activate-App
Capture-Window 'rb2-family-page.png'
 Focus-Press (Find-Name (Root) $add 'ControlType.Button')
Start-Sleep -Seconds 2
Capture-Window 'rb2-member-dialog.png'
& "$PSScriptRoot\f1-dialog-dump.ps1" 2>&1 | head -50
Write-Output 'RB2_MEMBER_DIALOG_OPEN'
