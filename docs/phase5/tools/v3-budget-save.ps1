$env:BILLING_APP_ROOT = 'C:\Users\L.L\AppData\Local\Temp\Billing-2.1.0-RB5-Gate\Billing'
. "$PSScriptRoot\f1-common.ps1"
$save = B '5L+d5a2Y'
Activate-App
$edits = @(); foreach ($n in (All (Root))) { if ($n.Current.ControlType.ProgrammaticName -eq 'ControlType.Edit') { $edits += $n } }
$edits = $edits | Sort-Object { $_.Current.BoundingRectangle.Y }
$amount = $edits[0]
Set-UiValue $amount ''
Start-Sleep -Milliseconds 500
$btn = Find-Name (Root) $save 'ControlType.Button'
Write-Output "EMPTY_SAVE_ENABLED=$($btn.Current.IsEnabled)"
Capture-Window 'v3-budget-invalid.png'
Set-UiValue $amount '3000.00'
Start-Sleep -Milliseconds 500
Click-Ui $btn
Start-Sleep -Seconds 4
& "$PSScriptRoot\f1-dismiss-dialogs.ps1" | Out-Null
Activate-App
Capture-Window 'v3-budget-saved.png'
Write-Output 'V3_BUDGET_SAVE_DONE'
