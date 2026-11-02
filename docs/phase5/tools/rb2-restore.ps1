$env:BILLING_APP_ROOT = 'C:\Users\L.L\AppData\Local\Temp\Billing-2.1.0-RB3-Gate\Billing'
. "$PSScriptRoot\f1-common.ps1"
$sec = B '5pWw5o2u5a6J5YWo'
$restoreTab = B '5oGi5aSN'
$restoreBtn = B '5LuO6YCJ5Lit55qE5aSH5Lu95oGi5aSN'
$startRestore = B '5byA5aeL5oGi5aSN'
$exitNow = B '56uL5Y2z6YCA5Ye6'
$confirmWord = B '5oGi5aSN'
$fileName = 'backup_2026-11-02_113429_MANUAL.db'

Activate-App
Invoke-Or-Press (Find-Name (Root) $sec 'ControlType.Button')
Start-Sleep -Seconds 3
[void](Wait-Name (B '5pys5Zyw5aSH5Lu9') 10)
Activate-App
$row = Find-Like (Root) '_MANUAL.db' 'ControlType.DataItem'
if ($null -eq $row) { throw 'manual backup row missing' }
Select-Item $row
Start-Sleep -Milliseconds 700
Click-Ui (Find-Name (Root) $restoreTab 'ControlType.TabItem')
Start-Sleep -Seconds 2
Capture-Window 'rb2-restore-tab.png'
Click-Ui (Find-Name (Root) $restoreBtn 'ControlType.Button')
Start-Sleep -Seconds 2
Capture-Window 'rb2-restore-confirm.png'
$edits = @(); foreach ($n in (All (Root))) { if ($n.Current.ControlType.ProgrammaticName -eq 'ControlType.Edit') { $edits += $n } }
Write-Output "CONFIRM_EDITS=$($edits.Count)"
if ($edits.Count -eq 0) { throw 'restore confirm input missing' }
Set-UiValue $edits[0] $confirmWord
Click-Ui (Find-Name (Root) $startRestore 'ControlType.Button')
Start-Sleep -Seconds 2
Capture-Window 'rb2-restore-reverify.png'
$edits = @(); foreach ($n in (All (Root))) { if ($n.Current.ControlType.ProgrammaticName -eq 'ControlType.Edit') { $edits += $n } }
if ($edits.Count -eq 0) { throw 'restore reverify input missing' }
$edits[0].SetFocus(); Start-Sleep -Milliseconds 300
[System.Windows.Forms.SendKeys]::SendWait('482913')
Start-Sleep -Milliseconds 300
[System.Windows.Forms.SendKeys]::SendWait('{ENTER}')
Start-Sleep -Seconds 6
Capture-Window 'rb2-restore-done.png'
$exit = Find-Name (Root) $exitNow 'ControlType.Button'
if ($null -ne $exit) { Click-Ui $exit; Start-Sleep -Seconds 3 }
Write-Output "APP_RUNNING=$([bool](Get-Process Billing -ErrorAction SilentlyContinue))"
Write-Output 'RB2_RESTORE_DONE'
