$env:BILLING_APP_ROOT = 'C:\Users\L.L\AppData\Local\Temp\Billing-2.1.0-RB3-BadBackup\Billing'
. "$PSScriptRoot\f1-common.ps1"
$sec = B '5pWw5o2u5a6J5YWo'
$orphanTab = B '55uu5b2V5Lit55qE5YW25LuW5paH5Lu2'
$adopt = B '57qz5YWl566h55CG77yI5qCh6aqM5ZCO5Yqg5YWl5aSH5Lu95YiX6KGo77yJ'
Start-App
[void](Login-As '' '482913' (B '5a625bqt5oiQ5ZGY55m75b2V'))
Activate-App
& "$PSScriptRoot\f1-dismiss-dialogs.ps1" | Out-Null
Invoke-Or-Press (Find-Name (Root) $sec 'ControlType.Button')
Start-Sleep -Seconds 3
Activate-App
Click-Ui (Find-Name (Root) $orphanTab 'ControlType.TabItem')
Start-Sleep -Seconds 2
Activate-App
Capture-Window 'rb3-badbackup-tab.png'
$row = Find-Like (Root) 'bad_restore.db' 'ControlType.DataItem'
if ($null -eq $row) { throw 'bad backup row missing' }
Select-Item $row
Start-Sleep -Milliseconds 600
Click-Ui (Find-Name (Root) $adopt 'ControlType.Button')
Start-Sleep -Seconds 2
Capture-Window 'rb3-badbackup-confirm.png'
& "$PSScriptRoot\f1-click-dialog-mouse.ps1" '57qz5YWl566h55CG' | Out-Null
Start-Sleep -Seconds 4
Activate-App
Capture-Window 'rb3-badbackup-result.png'
Write-Output 'RB3_BAD_BACKUP_DONE'
