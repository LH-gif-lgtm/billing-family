$env:BILLING_APP_ROOT = 'C:\Users\L.L\AppData\Local\Temp\Billing-2.1.0-Final-Quality-Gate-Fixed4\Billing'
. "$PSScriptRoot\f1-common.ps1"
$entry = B '6K6w5LiA56yU'
$txnNav = B '6LSm5Y2V'
$buyFood = B '5Lmw6I+c'
$cash = B '5a625bqt546w6YeR'
$save = B '5L+d5a2Y'
$edit = B '57yW6L6R'
$saveEdit = B '5L+d5a2Y5L+u5pS5'
$rowName = B 'RjEgR1VJ5Y2I6aSQ'

Activate-App
# 1. Add a 150.50 expense through the entry form
Invoke-Or-Press (Find-Name (Root) $entry 'ControlType.Button')
Start-Sleep -Seconds 2
& "$PSScriptRoot\f1-dismiss-dialogs.ps1" | Out-Null
Activate-App
$amount = $null
foreach ($n in (All (Root))) { if ($n.Current.ControlType.ProgrammaticName -eq 'ControlType.Edit') { $amount = $n; break } }
if ($null -eq $amount) { throw 'amount missing' }
Set-UiValue $amount '150.50'
Invoke-Or-Press (Find-Like (Root) $buyFood 'ControlType.Button')
Invoke-Or-Press (Find-Like (Root) $cash 'ControlType.Button')
Capture-Window 'f1-14-expense-filled.png'
Invoke-Or-Press (Find-Name (Root) $save 'ControlType.Button')
Start-Sleep -Seconds 4
& "$PSScriptRoot\f1-dismiss-dialogs.ps1" | Out-Null
Activate-App

# 2. Back to list
Invoke-Or-Press (Find-Name (Root) $txnNav 'ControlType.Button')
Start-Sleep -Seconds 2
[void](Wait-Name (B '6LSm5Y2V566h55CG') 10)
Activate-App
Capture-Window 'f1-15-list-after-expense.png'

# 3. Edit the seeded lunch row (fresh session, should not require re-auth)
[void](Wait-Name $rowName 12)
$row = Find-Like (Root) $rowName 'ControlType.DataItem'
if ($null -eq $row) { throw 'lunch row missing' }
Select-Item $row
Start-Sleep -Milliseconds 700
Invoke-Or-Press (Find-Name (Root) $edit 'ControlType.Button')
Start-Sleep -Seconds 2
[void](Wait-Name (B '5L+u5pS56LSm5Y2V') 10)
Activate-App
$amount = $null
foreach ($n in (All (Root))) { if ($n.Current.ControlType.ProgrammaticName -eq 'ControlType.Edit') { $amount = $n; break } }
if ($null -eq $amount) { throw 'edit amount missing' }
Set-UiValue $amount '199.00'
Start-Sleep -Milliseconds 500
Invoke-Or-Press (Find-Name (Root) $saveEdit 'ControlType.Button')
Start-Sleep -Seconds 4
& "$PSScriptRoot\f1-dismiss-dialogs.ps1" | Out-Null
Activate-App
Capture-Window 'f1-16-edit-saved-form.png'

# 4. Return to list and verify the new amount
Invoke-Or-Press (Find-Name (Root) $txnNav 'ControlType.Button')
Start-Sleep -Seconds 2
[void](Wait-Name (B '6LSm5Y2V566h55CG') 10)
Activate-App
Capture-Window 'f1-16b-list-after-edit.png'
$names = @(); foreach ($n in (All (Root))) { if ($n.Current.Name -ne '') { $names += $n.Current.Name } }
Write-Output "LIST_HAS_199=$([bool]($names -match '199'))"
Write-Output 'STAGE_A2_DONE'
