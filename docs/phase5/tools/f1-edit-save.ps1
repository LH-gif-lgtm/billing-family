. "$PSScriptRoot\f1-common.ps1"
$saveEdit = B '5L+d5a2Y5L+u5pS5'
$w = Get-Win
[void][W32Common]::SetForegroundWindow($w.MainWindowHandle)
$btn = Find-Name (Root) $saveEdit 'ControlType.Button'
if ($null -eq $btn) { throw 'save edit button missing' }
Focus-Press $btn ' '
Start-Sleep -Seconds 4
Capture-Window 'f1-10-edit-saved.png'
$root = Root
$has = $false
foreach ($n in (All $root)) { if ($n.Current.Name -eq '-￥199.00') { $has = $true; break } }
Write-Output "LIST_HAS_199=$has"
Write-Output 'EDIT_SAVE_DONE'
