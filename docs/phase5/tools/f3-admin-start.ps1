$env:BILLING_APP_ROOT = 'C:\Users\L.L\AppData\Local\Temp\Billing-2.1.0-Final-Quality-Gate-Fixed4\Billing'
. "$PSScriptRoot\f1-common.ps1"
$loginTitle = B '5a625bqt5oiQ5ZGY55m75b2V'
Start-App
[void](Login-As '' '482913' $loginTitle)
Activate-App
& "$PSScriptRoot\f1-dismiss-dialogs.ps1" | Out-Null
Activate-App
Capture-Window 'f3-session-admin-dashboard.png'
Write-Output 'F3_ADMIN_STARTED'
