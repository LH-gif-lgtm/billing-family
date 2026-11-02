$env:BILLING_APP_ROOT = 'C:\Users\L.L\AppData\Local\Temp\Billing-2.1.0-RB3-Gate\Billing'
. "$PSScriptRoot\f1-common.ps1"
$save = B '5L+d5a2Y'
$cancel = B '5Y+W5raI'
Activate-App
# Wrong PIN
$edits = @(); foreach ($n in (All (Root))) { if ($n.Current.ControlType.ProgrammaticName -eq 'ControlType.Edit') { $edits += $n } }
$edits[0].SetFocus(); [System.Windows.Forms.SendKeys]::SendWait('000000'); [System.Windows.Forms.SendKeys]::SendWait('{ENTER}')
Start-Sleep -Seconds 2
Capture-Window 'rb3-reverify-wrong.png'
# Cancel
$cancelBtn = Find-Name (Root) $cancel 'ControlType.Button'
if ($null -ne $cancelBtn) { Click-Ui $cancelBtn }
Start-Sleep -Seconds 2
Capture-Window 'rb3-reverify-cancel.png'
# Retry save, correct PIN
Focus-Press (Find-Name (Root) $save 'ControlType.Button') ' '
Start-Sleep -Seconds 2
$edits = @(); foreach ($n in (All (Root))) { if ($n.Current.ControlType.ProgrammaticName -eq 'ControlType.Edit') { $edits += $n } }
$edits[0].SetFocus(); [System.Windows.Forms.SendKeys]::SendWait('482913'); [System.Windows.Forms.SendKeys]::SendWait('{ENTER}')
Start-Sleep -Seconds 4
Activate-App
Capture-Window 'rb3-reverify-correct.png'
Write-Output 'RB3_REVERIFY_PATHS_DONE'
