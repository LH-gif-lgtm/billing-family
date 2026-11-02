$env:BILLING_APP_ROOT = 'C:\Users\L.L\AppData\Local\Temp\Billing-2.1.0-RB3-Gate\Billing'
. "$PSScriptRoot\f1-common.ps1"
$backup = B '56uL5Y2z5aSH5Lu9'
Activate-App
Click-Ui (Find-Name (Root) $backup 'ControlType.Button')
Start-Sleep -Seconds 2
Capture-Window 'rb2-backup-reverify.png'
$edits = @(); foreach ($n in (All (Root))) { if ($n.Current.ControlType.ProgrammaticName -eq 'ControlType.Edit') { $edits += $n } }
Write-Output "REVERIFY_EDITS=$($edits.Count)"
if ($edits.Count -eq 0) { throw 'reverify pin missing' }
$edits[0].SetFocus(); Start-Sleep -Milliseconds 300
[System.Windows.Forms.SendKeys]::SendWait('482913')
Start-Sleep -Milliseconds 300
[System.Windows.Forms.SendKeys]::SendWait('{ENTER}')
Start-Sleep -Seconds 5
& "$PSScriptRoot\f1-dismiss-dialogs.ps1" | Out-Null
Activate-App
Capture-Window 'rb2-backup-created.png'
Get-ChildItem (Join-Path $script:AppRoot 'backup') -File | Sort-Object LastWriteTime -Descending | Select-Object -First 4 | ForEach-Object { Write-Output "BACKUP=$($_.Name)|$($_.Length)" }
Write-Output 'RB2_BACKUP_DONE'
