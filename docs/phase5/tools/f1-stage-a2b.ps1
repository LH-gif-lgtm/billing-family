$env:BILLING_APP_ROOT = 'C:\Users\L.L\AppData\Local\Temp\Billing-2.1.0-Final-Quality-Gate-Fixed4\Billing'
. "$PSScriptRoot\f1-common.ps1"
$txnNav = B '6LSm5Y2V'
$detail = B '5p+l55yL6K+m5oOF'
$void = B '5L2c5bqf'
$unvoid = B '5pKk6ZSA5L2c5bqf'
$allStatus = B '5YWo6YOo77yI5ZCr5bey5L2c5bqf77yJ'
$query = B '5p+l6K+i'
$rowName = B 'RjEgR1VJ5Y2I6aSQ'

Activate-App
Invoke-Or-Press (Find-Name (Root) $txnNav 'ControlType.Button')
Start-Sleep -Seconds 2
[void](Wait-Name (B '6LSm5Y2V566h55CG') 10)
Activate-App
Capture-Window 'f1-16b-list-after-edit.png'
$names = @(); foreach ($n in (All (Root))) { if ($n.Current.Name -ne '') { $names += $n.Current.Name } }
Write-Output "LIST_HAS_199=$([bool]($names -match '199'))"

# Detail (mouse click; InvokePattern would block on the modal)
[void](Wait-Name $rowName 10)
$row = Find-Like (Root) $rowName 'ControlType.DataItem'
if ($null -eq $row) { throw 'row missing before detail' }
Select-Item $row
Start-Sleep -Milliseconds 700
Click-Ui (Find-Name (Root) $detail 'ControlType.Button')
Start-Sleep -Seconds 2
Capture-Window 'f1-17-txn-detail.png'
& "$PSScriptRoot\f1-close-dialog.ps1" '6LSm5Y2V6K+m5oOF' | Out-Null
Start-Sleep -Seconds 1
Activate-App

# Void
$row = Find-Like (Root) $rowName 'ControlType.DataItem'
if ($null -eq $row) { throw 'row missing before void' }
Select-Item $row
Start-Sleep -Milliseconds 700
$voidBtn = Find-Name (Root) $void 'ControlType.Button'
Write-Output "VOID_ENABLED=$($voidBtn.Current.IsEnabled)"
Click-Ui $voidBtn
Start-Sleep -Seconds 2
Capture-Window 'f1-18-void-confirm.png'
& "$PSScriptRoot\f1-click-void-confirm.ps1" | Out-Null
Start-Sleep -Seconds 3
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
Start-Sleep -Seconds 3
Activate-App
Capture-Window 'f1-21-search.png'
$names = @(); foreach ($n in (All (Root))) { if ($n.Current.Name -ne '') { $names += $n.Current.Name } }
Write-Output "ROW_RANGE=$($names | Where-Object { $_ -like '第 * 笔*' } | Select-Object -First 1)"
Write-Output 'STAGE_A2B_DONE'
