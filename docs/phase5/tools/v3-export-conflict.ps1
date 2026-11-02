$env:BILLING_APP_ROOT = 'C:\Users\L.L\AppData\Local\Temp\Billing-2.1.0-RB5-Gate\Billing'
. "$PSScriptRoot\f1-common.ps1"
$reportNav = B '6LSi5Yqh5YiG5p6Q'
$reportTitle = B '5LiT5Lia5oql6KGo'
$csv = B '5a+85Ye6IENTVg=='
$excel = B '5a+85Ye6IEV4Y2Vs'
Start-App
[void](Login-As '' '482913' (B '5a625bqt5oiQ5ZGY55m75b2V'))
Activate-App
& "$PSScriptRoot\f1-dismiss-dialogs.ps1" | Out-Null
Invoke-Or-Press (Find-Name (Root) $reportNav 'ControlType.Button')
Start-Sleep -Seconds 3
[void](Wait-Name $reportTitle 15)
Activate-App
Click-Ui (Find-Name (Root) $csv 'ControlType.Button')
Start-Sleep -Seconds 3
& "$PSScriptRoot\f1-dismiss-dialogs.ps1" | Out-Null
Click-Ui (Find-Name (Root) $excel 'ControlType.Button')
Start-Sleep -Seconds 4
& "$PSScriptRoot\f1-dismiss-dialogs.ps1" | Out-Null
Activate-App
Capture-Window 'v3-export-conflict.png'
Get-ChildItem (Join-Path $script:AppRoot 'export') -File | Sort-Object LastWriteTime -Descending | Select-Object -First 5 | ForEach-Object { Write-Output "EXPORT=$($_.Name)|$($_.Length)" }
Write-Output 'V3_EXPORT_CONFLICT_DONE'
