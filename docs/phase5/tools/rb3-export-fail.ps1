$env:BILLING_APP_ROOT = 'C:\Users\L.L\AppData\Local\Temp\Billing-2.1.0-RB3-ExportFail\Billing'
. "$PSScriptRoot\f1-common.ps1"
$reportNav = B '6LSi5Yqh5YiG5p6Q'
$reportTitle = B '5LiT5Lia5oql6KGo'
$csv = B '5a+85Ye6IENTVg=='
Start-App
[void](Login-As '' '482913' (B '5a625bqt5oiQ5ZGY55m75b2V'))
Activate-App
& "$PSScriptRoot\f1-dismiss-dialogs.ps1" | Out-Null
Invoke-Or-Press (Find-Name (Root) $reportNav 'ControlType.Button')
Start-Sleep -Seconds 4
[void](Wait-Name $reportTitle 15)
Activate-App
Click-Ui (Find-Name (Root) $csv 'ControlType.Button')
Start-Sleep -Seconds 3
Capture-Window 'rb3-export-failed.png'
Write-Output "EXPORT_PATH_TYPE=$((Get-Item (Join-Path $script:AppRoot 'export')).PSIsContainer)"
Write-Output 'RB3_EXPORT_FAIL_DONE'
