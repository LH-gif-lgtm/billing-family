$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName UIAutomationClient
Add-Type -AssemblyName UIAutomationTypes
Add-Type -AssemblyName System.Drawing
Add-Type @"
using System;
using System.Text;
using System.Runtime.InteropServices;
public static class W32Probe {
  [DllImport("user32.dll")] public static extern bool SetProcessDPIAware();
  [DllImport("user32.dll")] public static extern bool GetWindowRect(IntPtr h, out RECT r);
  [DllImport("user32.dll")] public static extern bool SetForegroundWindow(IntPtr h);
  [StructLayout(LayoutKind.Sequential)] public struct RECT { public int Left,Top,Right,Bottom; }
}
"@
[void][W32Probe]::SetProcessDPIAware()
$root = 'C:\Users\L.L\AppData\Local\Temp\Billing-2.1.0-Final-Quality-Gate\Billing'
$out = 'C:\Users\L.L\Desktop\billing\docs\screenshots\phase5-final-quality'
New-Item -ItemType Directory -Force -Path $out | Out-Null
Get-Process Billing -ErrorAction SilentlyContinue | Stop-Process -Force
Start-Sleep -Milliseconds 500
$p = Start-Process -FilePath (Join-Path $root 'Billing.exe') -WorkingDirectory $root -PassThru
$win = $null
for ($i = 0; $i -lt 80; $i++) {
    Start-Sleep -Milliseconds 500
    $win = Get-Process Billing -ErrorAction SilentlyContinue |
        Where-Object { $_.MainWindowHandle -ne 0 -and $_.MainWindowTitle -ne '' } |
        Select-Object -First 1
    if ($null -ne $win) { break }
}
if ($null -eq $win) { throw 'no login window' }
[void][W32Probe]::SetForegroundWindow($win.MainWindowHandle)
Start-Sleep -Milliseconds 800
$r = New-Object W32Probe+RECT
[void][W32Probe]::GetWindowRect($win.MainWindowHandle, [ref]$r)
$w = $r.Right - $r.Left; $h = $r.Bottom - $r.Top
$bmp = New-Object System.Drawing.Bitmap $w, $h
$g = [System.Drawing.Graphics]::FromImage($bmp)
$g.CopyFromScreen($r.Left, $r.Top, 0, 0, $bmp.Size)
$bmp.Save((Join-Path $out 'f0-login-window.png'), [System.Drawing.Imaging.ImageFormat]::Png)
$g.Dispose(); $bmp.Dispose()

$rootEl = [System.Windows.Automation.AutomationElement]::FromHandle($win.MainWindowHandle)
$all = $rootEl.FindAll([System.Windows.Automation.TreeScope]::Descendants,
    [System.Windows.Automation.Condition]::TrueCondition)
Write-Output "WINDOW=$($p.MainWindowTitle) RECT=$($r.Left),$($r.Top),$($r.Right),$($r.Bottom) NODES=$($all.Count)"
$i = 0
foreach ($n in $all) {
    if ($i -ge 120) { break }
    $pats = @()
    foreach ($pat in @([System.Windows.Automation.InvokePattern]::Pattern,
                       [System.Windows.Automation.TogglePattern]::Pattern,
                       [System.Windows.Automation.SelectionItemPattern]::Pattern,
                       [System.Windows.Automation.ValuePattern]::Pattern,
                       [System.Windows.Automation.ExpandCollapsePattern]::Pattern)) {
        try { if ($n.TryGetCurrentPattern($pat, [ref]([object]$null))) { $pats += $pat.ProgrammaticName } } catch { }
    }
    $b = $n.Current.BoundingRectangle
    Write-Output ("[{0}] {1} NAME='{2}' AID='{3}' RECT={4},{5},{6},{7} EN={8} PAT={9}" -f `
        $i, $n.Current.ControlType.ProgrammaticName, ($n.Current.Name -replace "`r?`n", '/'), `
        $n.Current.AutomationId, [int]$b.X, [int]$b.Y, [int]$b.Width, [int]$b.Height, `
        $n.Current.IsEnabled, ($pats -join ','))
    $i++
}
Write-Output 'PROBE_DONE'
