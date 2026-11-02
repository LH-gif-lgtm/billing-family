$env:BILLING_APP_ROOT = 'C:\Users\L.L\AppData\Local\Temp\Billing-2.1.0-Final-Quality-Gate-Fixed4\Billing'
. "$PSScriptRoot\f1-common.ps1"
$allStatus = B '5YWo6YOo77yI5ZCr5bey5L2c5bqf77yJ'
$unvoid = B '5pKk6ZSA5L2c5bqf'
$query = B '5p+l6K+i'
$rowName = B 'RjEgR1VJ5Y2I6aSQ'

Activate-App
Capture-Window 'f1-19-voided.png'

# Show all statuses
$combos = @(); foreach ($n in (All (Root))) { if ($n.Current.ControlType.ProgrammaticName -eq 'ControlType.ComboBox') { $combos += $n } }
Write-Output "LIST_COMBOS=$($combos.Count)"
Select-ComboItem $combos[1] $allStatus
Start-Sleep -Seconds 3
Activate-App
Capture-Window 'f1-19b-all-status.png'

# Unvoid
$row = Find-Like (Root) $rowName 'ControlType.DataItem'
if ($null -eq $row) { throw 'row missing after void' }
Select-Item $row
Start-Sleep -Milliseconds 700
$unvoidBtn = Find-Name (Root) $unvoid 'ControlType.Button'
Write-Output "UNVOID_ENABLED=$($unvoidBtn.Current.IsEnabled)"
Click-Ui $unvoidBtn
Start-Sleep -Seconds 2
Capture-Window 'f1-20a-unvoid-confirm.png'
& "$PSScriptRoot\f1-click-dialog-mouse.ps1" '56Gu5a6a' | Out-Null
Start-Sleep -Seconds 3
Activate-App
Capture-Window 'f1-20-unvoided.png'

# Search
$edits = @(); foreach ($n in (All (Root))) { if ($n.Current.ControlType.ProgrammaticName -eq 'ControlType.Edit') { $edits += $n } }
Write-Output "EDITS=$($edits.Count)"
Set-UiValue $edits[0] $rowName
Click-Ui (Find-Name (Root) $query 'ControlType.Button')
Start-Sleep -Seconds 2
Activate-App
Capture-Window 'f1-21-search.png'
$names = @(); foreach ($n in (All (Root))) { if ($n.Current.Name -ne '') { $names += $n.Current.Name } }
Write-Output "ROW_RANGE=$($names | Where-Object { $_ -like '第 * 笔*' } | Select-Object -First 1)"
Write-Output 'STAGE_A4_DONE'
