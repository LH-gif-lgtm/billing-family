$env:BILLING_APP_ROOT = 'C:\Users\L.L\AppData\Local\Temp\Billing-2.1.0-RB3-Gate\Billing'
. "$PSScriptRoot\f1-common.ps1"
$ok = B '56Gu5a6a'
$login = B '55m75b2V'
Activate-App
$edits = @(); foreach ($n in (All (Root))) { if ($n.Current.ControlType.ProgrammaticName -eq 'ControlType.Edit') { $edits += $n } }
if ($edits.Count -eq 0) { throw 'member name field missing' }
Set-UiValue $edits[0] (B 'R1VJ5oiQ5ZGYRQ==')
Click-Ui (Find-Name (Root) $ok 'ControlType.Button')
Start-Sleep -Seconds 2
Capture-Window 'rb2-member-role.png'
Click-Ui (Find-Name (Root) $ok 'ControlType.Button')
Start-Sleep -Seconds 2
Capture-Window 'rb2-member-reverify.png'
$edits = @(); foreach ($n in (All (Root))) { if ($n.Current.ControlType.ProgrammaticName -eq 'ControlType.Edit') { $edits += $n } }
if ($edits.Count -eq 0) { throw 'reverify PIN field missing' }
$edits[0].SetFocus(); Start-Sleep -Milliseconds 400
[System.Windows.Forms.SendKeys]::SendWait('482913')
Start-Sleep -Milliseconds 300
[System.Windows.Forms.SendKeys]::SendWait('{ENTER}')
Start-Sleep -Seconds 4
& "$PSScriptRoot\f1-dismiss-dialogs.ps1" | Out-Null
Activate-App
Capture-Window 'rb2-member-created.png'
Write-Output 'RB2_MEMBER_CREATE_DONE'
