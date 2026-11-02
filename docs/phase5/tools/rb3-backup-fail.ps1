$env:BILLING_APP_ROOT = 'C:\Users\L.L\AppData\Local\Temp\Billing-2.1.0-RB3-BackupFail\Billing'
. "$PSScriptRoot\f1-common.ps1"
$sec = B '5pWw5o2u5a6J5YWo'
$backup = B '56uL5Y2z5aSH5Lu9'
Start-App
[void](Login-As '' '482913' (B '5a625bqt5oiQ5ZGY55m75b2V'))
Activate-App
& "$PSScriptRoot\f1-dismiss-dialogs.ps1" | Out-Null
Invoke-Or-Press (Find-Name (Root) $sec 'ControlType.Button')
Start-Sleep -Seconds 3
Activate-App
Click-Ui (Find-Name (Root) $backup 'ControlType.Button')
Start-Sleep -Seconds 2
Capture-Window 'rb3-backup-reverify.png'
$edits = @(); foreach ($n in (All (Root))) { if ($n.Current.ControlType.ProgrammaticName -eq 'ControlType.Edit') { $edits += $n } }
Write-Output "REVERIFY_EDITS=$($edits.Count)"
$edits[0].SetFocus(); Start-Sleep -Milliseconds 300
[System.Windows.Forms.SendKeys]::SendWait('482913')
Start-Sleep -Milliseconds 300
[System.Windows.Forms.SendKeys]::SendWait('{ENTER}')
Start-Sleep -Seconds 4
Capture-Window 'rb3-backup-failed.png'
Write-Output "BACKUP_PATH_TYPE=$((Get-Item (Join-Path $script:AppRoot 'backup')).PSIsContainer)"
Write-Output 'RB3_BACKUP_FAIL_DONE'
