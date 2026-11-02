$env:BILLING_APP_ROOT = 'C:\Users\L.L\AppData\Local\Temp\Billing-2.1.0-RB3-Gate\Billing'
. "$PSScriptRoot\f1-common.ps1"
$grantRow = B '6LSm5oi3IMK3IELnmoTnp4HmiL/pkrE='
$revokeBtn = B '5pKk6ZSA5omA6YCJ5o6I5p2D'
$confirmRevoke = B '5pKk6ZSA5o6I5p2D'
Activate-App
Click-Ui (Find-Name (Root) $grantRow 'ControlType.Text')
Start-Sleep -Milliseconds 600
Click-Ui (Find-Name (Root) $revokeBtn 'ControlType.Button')
Start-Sleep -Seconds 2
Capture-Window 'rb3-revoke-confirm.png'
& "$PSScriptRoot\f1-click-dialog-mouse.ps1" '5pKk6ZSA5o6I5p2D' | Out-Null
Start-Sleep -Seconds 2
$edits = @(); foreach ($n in (All (Root))) { if ($n.Current.ControlType.ProgrammaticName -eq 'ControlType.Edit') { $edits += $n } }
Write-Output "REVERIFY_EDITS=$($edits.Count)"
$edits[0].SetFocus(); [System.Windows.Forms.SendKeys]::SendWait('135790'); [System.Windows.Forms.SendKeys]::SendWait('{ENTER}')
Start-Sleep -Seconds 4
Activate-App
Capture-Window 'rb3-revoke-done.png'
Write-Output 'RB3_REVOKE_DONE'
