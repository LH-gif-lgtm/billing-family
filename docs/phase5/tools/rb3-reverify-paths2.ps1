$env:BILLING_APP_ROOT = 'C:\Users\L.L\AppData\Local\Temp\Billing-2.1.0-RB3-Gate\Billing'
. "$PSScriptRoot\f1-common.ps1"
$save = B '5L+d5a2Y'
$cancel = B '5Y+W5raI'
Activate-App
& "$PSScriptRoot\f1-click-dialog-button.ps1" '5YWz6Zet' | Out-Null
Start-Sleep -Seconds 1
Activate-App
# Cancel path
Focus-Press (Find-Name (Root) $save 'ControlType.Button') ' '
Start-Sleep -Seconds 2
Capture-Window 'rb3-reverify-before-cancel.png'
Click-Ui (Find-Name (Root) $cancel 'ControlType.Button')
Start-Sleep -Seconds 2
Capture-Window 'rb3-reverify-cancel.png'
# Correct PIN path
Focus-Press (Find-Name (Root) $save 'ControlType.Button') ' '
Start-Sleep -Seconds 2
$edits = @(); foreach ($n in (All (Root))) { if ($n.Current.ControlType.ProgrammaticName -eq 'ControlType.Edit') { $edits += $n } }
$edits[0].SetFocus(); [System.Windows.Forms.SendKeys]::SendWait('482913'); [System.Windows.Forms.SendKeys]::SendWait('{ENTER}')
Start-Sleep -Seconds 4
Activate-App
Capture-Window 'rb3-reverify-correct.png'
Write-Output 'RB3_REVERIFY_PATHS2_DONE'
