$env:BILLING_APP_ROOT = 'C:\Users\L.L\AppData\Local\Temp\Billing-2.1.0-RB3-Gate\Billing'
. "$PSScriptRoot\f1-common.ps1"
$accountNav = B '6LSm5oi3'
Start-App
[void](Login-As '' '482913' (B '5a625bqt5oiQ5ZGY55m75b2V'))
Activate-App
& "$PSScriptRoot\f1-dismiss-dialogs.ps1" | Out-Null
Invoke-Or-Press (Find-Name (Root) $accountNav 'ControlType.Button')
Start-Sleep -Seconds 3
Activate-App
Capture-Window 'rb3-grant-admin-sees.png'
$names = @(); foreach ($n in (All (Root))) { if ($n.Current.Name -ne '') { $names += $n.Current.Name } }
Write-Output "ADMIN_SEES_B_PRIVATE=$([bool]($names -match 'B的私房钱'))"
Write-Output 'RB3_GRANT_ADMIN_CHECK_DONE'
