$env:BILLING_APP_ROOT = 'C:\Users\L.L\AppData\Local\Temp\Billing-2.1.0-RB3-Gate\Billing'
. "$PSScriptRoot\f1-common.ps1"
$grantBtn = B '5YaN5qyh6aqM6K+B5bm25o6I5p2D'
$resource = B 'QueahOengeaIv+mSsQ=='
$grantee = B '5oiR'
Activate-App
$combos = @(); foreach ($n in (All (Root))) { if ($n.Current.ControlType.ProgrammaticName -eq 'ControlType.ComboBox') { $combos += $n } }
$combos = $combos | Sort-Object { $_.Current.BoundingRectangle.X }
Write-Output "COMBOS=$($combos.Count)"
Select-ComboItem $combos[0] $resource
Select-ComboItem $combos[1] $grantee
Start-Sleep -Milliseconds 800
Capture-Window 'rb3-grant-filled.png'
Click-Ui (Find-Name (Root) $grantBtn 'ControlType.Button')
Start-Sleep -Seconds 2
Capture-Window 'rb3-grant-reverify.png'
$edits = @(); foreach ($n in (All (Root))) { if ($n.Current.ControlType.ProgrammaticName -eq 'ControlType.Edit') { $edits += $n } }
$edits[0].SetFocus(); [System.Windows.Forms.SendKeys]::SendWait('135790'); [System.Windows.Forms.SendKeys]::SendWait('{ENTER}')
Start-Sleep -Seconds 4
Activate-App
Capture-Window 'rb3-grant-done.png'
Write-Output 'RB3_GRANT_EXECUTE_DONE'
