$env:BILLING_APP_ROOT = 'C:\Users\L.L\AppData\Local\Temp\Billing-2.1.0-RB3-Gate\Billing'
. "$PSScriptRoot\f1-common.ps1"
$currentMonth = B '5pys5pyI'
$previous = B '6L6D5LiK5LiA5pyf'
Activate-App
$combos = @(); foreach ($n in (All (Root))) { if ($n.Current.ControlType.ProgrammaticName -eq 'ControlType.ComboBox') { $combos += $n } }
$combos = $combos | Sort-Object { $_.Current.BoundingRectangle.X }
Select-ComboItem $combos[0] $currentMonth
Start-Sleep -Seconds 3
Activate-App
Select-ComboItem $combos[1] $previous
Start-Sleep -Seconds 3
Activate-App
Capture-Window 'rb3-report-back-current.png'
Write-Output 'RB3_REPORT_BACK_DONE'
