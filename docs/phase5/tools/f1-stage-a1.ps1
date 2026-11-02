$env:BILLING_APP_ROOT = 'C:\Users\L.L\AppData\Local\Temp\Billing-2.1.0-Final-Quality-Gate-Fixed4\Billing'
. "$PSScriptRoot\f1-common.ps1"
$loginTitle = B '5a625bqt5oiQ5ZGY55m75b2V'
$entry = B '6K6w5LiA56yU'
$income = B '5pS25YWl'
$salary = B '5bel6LWE'
$bank = B '5a625bqt6ZO26KGM5Y2h'
$save = B '5L+d5a2Y'
$txnNav = B '6LSm5Y2V'
$buyFood = B '5Lmw6I+c'
$cash = B '5a625bqt546w6YeR'

Start-App
$login = Wait-AppWindow $loginTitle 40
[void][W32Common]::SetForegroundWindow($login.MainWindowHandle)
Start-Sleep -Milliseconds 800
Focus-Enter (Find-Name (Root) (B '5LiL5LiA5q2l') 'ControlType.Button')
Start-Sleep -Milliseconds 1200
$edit = $null
foreach ($n in (All (Root))) { if ($n.Current.ControlType.ProgrammaticName -eq 'ControlType.Edit') { $edit = $n; break } }
if ($null -eq $edit) { throw 'PIN field missing' }
$edit.SetFocus(); Start-Sleep -Milliseconds 300
[System.Windows.Forms.SendKeys]::SendWait('482913')
Start-Sleep -Milliseconds 400
[System.Windows.Forms.SendKeys]::SendWait('{ENTER}')
Start-Sleep -Seconds 6
$w = Get-AppWindow
Write-Output "LOGIN_TITLE=$($w.MainWindowTitle)"
Activate-App
& "$PSScriptRoot\f1-dismiss-dialogs.ps1" | Out-Null
Activate-App
Capture-Window 'f1-01-admin-dashboard.png'

# Open entry page
Invoke-Or-Press (Find-Name (Root) $entry 'ControlType.Button')
Start-Sleep -Seconds 2
[void](Wait-Name (B '5b+r5o236K6w6LSm') 10)
Activate-App
& "$PSScriptRoot\f1-dismiss-dialogs.ps1" | Out-Null
Activate-App
Capture-Window 'f1-04-entry-page.png'

# Income 500.00 to family bank
Focus-Press (Find-Name (Root) $income 'ControlType.Button') ' '
Start-Sleep -Milliseconds 1200
& "$PSScriptRoot\f1-dismiss-dialogs.ps1" | Out-Null
Activate-App
$amount = $null
foreach ($n in (All (Root))) { if ($n.Current.ControlType.ProgrammaticName -eq 'ControlType.Edit') { $amount = $n; break } }
if ($null -eq $amount) { throw 'amount field missing' }
Set-UiValue $amount '500.00'
$salaryBtn = Find-Like (Root) $salary 'ControlType.Button'
if ($null -ne $salaryBtn) {
    Focus-Press $salaryBtn ' '
} else {
    $combos = @(); foreach ($n in (All (Root))) { if ($n.Current.ControlType.ProgrammaticName -eq 'ControlType.ComboBox') { $combos += $n } }
    Select-ComboItem $combos[0] $salary
}
Focus-Press (Find-Name (Root) $bank 'ControlType.Button') ' '
Capture-Window 'f1-11-income-filled.png'
Focus-Press (Find-Name (Root) $save 'ControlType.Button') ' '
Start-Sleep -Seconds 4
& "$PSScriptRoot\f1-dismiss-dialogs.ps1" | Out-Null
Activate-App
Capture-Window 'f1-12-income-saved.png'

# Back to transaction list
Focus-Press (Find-Name (Root) $txnNav 'ControlType.Button') ' '
Start-Sleep -Seconds 2
[void](Wait-Name (B '6LSm5Y2V566h55CG') 10)
Capture-Window 'f1-13-txn-after-income.png'
$names = @(); foreach ($n in (All (Root))) { if ($n.Current.Name -ne '') { $names += $n.Current.Name } }
Write-Output "INCOME_LIST_HAS_12500=$([bool]($names -match '12500'))"
Write-Output 'STAGE_A1_DONE'
