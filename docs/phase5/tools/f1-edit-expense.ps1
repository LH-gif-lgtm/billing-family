. "$PSScriptRoot\f1-common.ps1"
$rowName = B 'RjEgR1VJ5Y2I6aSQ'
$edit = B '57yW6L6R'
$save = B '5L+d5a2Y'
$w = Get-Win
[void][W32Common]::SetForegroundWindow($w.MainWindowHandle)
[void](Wait-Name $rowName 12)
$row = Find-Like (Root) $rowName 'ControlType.DataItem'
if ($null -eq $row) { throw 'lunch row missing' }
Select-Item $row
Start-Sleep -Milliseconds 800
$editBtn = Find-Name (Root) $edit 'ControlType.Button'
if ($null -eq $editBtn) { throw 'edit button missing' }
if (-not $editBtn.Current.IsEnabled) { throw 'edit button disabled' }
Focus-Press $editBtn ' '
Start-Sleep -Seconds 2
Capture-Window 'f1-08-edit-form.png'
$root = Root
$amount = Find-Name $root '' 'ControlType.Edit'
if ($null -eq $amount) { throw 'edit amount missing' }
Set-UiValue $amount '199.00'
Start-Sleep -Milliseconds 700
Capture-Window 'f1-09-edit-amount.png'
Focus-Press (Find-Name (Root) $save 'ControlType.Button') ' '
Start-Sleep -Seconds 4
Capture-Window 'f1-10-edit-saved.png'
$root = Root
$has = $false
foreach ($n in (All $root)) { if ($n.Current.Name -eq '-￥199.00') { $has = $true; break } }
Write-Output "LIST_HAS_199=$has"
Write-Output 'EDIT_FLOW_DONE'
