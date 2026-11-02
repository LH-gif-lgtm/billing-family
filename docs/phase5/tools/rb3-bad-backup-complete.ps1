$env:BILLING_APP_ROOT = 'C:\Users\L.L\AppData\Local\Temp\Billing-2.1.0-RB3-BadBackup\Billing'
. "$PSScriptRoot\f1-common.ps1"
Activate-App
$edits = @(); foreach ($n in (All (Root))) { if ($n.Current.ControlType.ProgrammaticName -eq 'ControlType.Edit') { $edits += $n } }
Write-Output "REVERIFY_EDITS=$($edits.Count)"
$edits[0].SetFocus(); Start-Sleep -Milliseconds 300
[System.Windows.Forms.SendKeys]::SendWait('482913')
Start-Sleep -Milliseconds 300
[System.Windows.Forms.SendKeys]::SendWait('{ENTER}')
Start-Sleep -Seconds 5
Activate-App
Capture-Window 'rb3-badbackup-result.png'
Write-Output 'RB3_BAD_BACKUP_COMPLETE_DONE'
