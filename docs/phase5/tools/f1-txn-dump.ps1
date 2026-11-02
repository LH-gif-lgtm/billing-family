. "$PSScriptRoot\f1-common.ps1"
$navTxn = B '6LSm5Y2V'
$w = Get-Win
[void][W32Common]::SetForegroundWindow($w.MainWindowHandle)
Focus-Press (Find-Name (Root) $navTxn 'ControlType.Button') ' '
Start-Sleep -Seconds 2
Capture-Window 'f1-07-txn-list.png'
$i = 0
foreach ($n in (All (Root))) {
    if ($n.Current.ControlType.ProgrammaticName -eq 'ControlType.DataItem') {
        $pats = @()
        foreach ($pat in @([System.Windows.Automation.SelectionItemPattern]::Pattern,
                           [System.Windows.Automation.InvokePattern]::Pattern,
                           [System.Windows.Automation.TableItemPattern]::Pattern)) {
            try { if ($n.TryGetCurrentPattern($pat, [ref]([object]$null))) { $pats += $pat.ProgrammaticName } } catch { }
        }
        $b = $n.Current.BoundingRectangle
        Write-Output ("ROW {0}|{1}|PAT={2}|{3},{4},{5},{6}" -f $i, $n.Current.Name, ($pats -join ','), [int]$b.X, [int]$b.Y, [int]$b.Width, [int]$b.Height)
        $i++
    }
}
Write-Output "ROWS=$i"
Write-Output 'TXN_DUMP_DONE'
