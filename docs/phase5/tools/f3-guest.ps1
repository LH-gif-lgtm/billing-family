$env:BILLING_APP_ROOT = 'C:\Users\L.L\AppData\Local\Temp\Billing-2.1.0-Final-Quality-Gate-Fixed4\Billing'
. "$PSScriptRoot\f1-common.ps1"
$loginTitle = B '5a625bqt5oiQ5ZGY55m75b2V'
$guest = B '6aqM5pS26K6/5a6iRA=='
$security = B '5pWw5o2u5a6J5YWo'
$settings = B '6K6+572u'
$newTxn = B '6K6w5LiA56yU'

Start-App
[void](Login-As $guest '112233' $loginTitle)
Activate-App
& "$PSScriptRoot\f1-dismiss-dialogs.ps1" | Out-Null
Activate-App
Capture-Window 'f3-guest-dashboard.png'

Invoke-Or-Press (Find-Name (Root) $security 'ControlType.Button')
Start-Sleep -Seconds 2
Activate-App
Capture-Window 'f3-guest-security.png'

Invoke-Or-Press (Find-Name (Root) $settings 'ControlType.Button')
Start-Sleep -Seconds 2
Activate-App
Capture-Window 'f3-guest-settings.png'

Invoke-Or-Press (Find-Name (Root) $newTxn 'ControlType.Button')
Start-Sleep -Seconds 2
Activate-App
Capture-Window 'f3-guest-new-txn.png'
Write-Output 'F3_GUEST_DONE'
