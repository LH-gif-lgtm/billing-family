$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName UIAutomationClient
Add-Type -AssemblyName UIAutomationTypes
Add-Type -AssemblyName System.Windows.Forms
Add-Type -AssemblyName System.Drawing
Add-Type @"
using System;
using System.Runtime.InteropServices;
public static class W32Type {
  [DllImport("user32.dll")] public static extern bool SetProcessDPIAware();
  [DllImport("user32.dll")] public static extern bool GetWindowRect(IntPtr h, out RECT r);
  [StructLayout(LayoutKind.Sequential)] public struct RECT { public int Left,Top,Right,Bottom; }
}
"@
[void][W32Type]::SetProcessDPIAware()
function B([string]$b) { [Text.Encoding]::UTF8.GetString([Convert]::FromBase64String($b)) }
$out = 'C:\Users\L.L\Desktop\billing\docs\screenshots\phase5-final-quality'
$w = Get-Process Billing -ErrorAction SilentlyContinue | Where-Object { $_.MainWindowHandle -ne 0 } | Select-Object -First 1
if ($null -eq $w) { throw 'no Billing window' }
$root = [System.Windows.Automation.AutomationElement]::FromHandle($w.MainWindowHandle)
$all = $root.FindAll([System.Windows.Automation.TreeScope]::Descendants, [System.Windows.Automation.Condition]::TrueCondition)
$edit = $null
foreach ($n in $all) { if ($n.Current.ControlType.ProgrammaticName -eq 'ControlType.Edit') { $edit = $n; break } }
if ($null -eq $edit) { throw 'edit missing' }
$edit.SetFocus()
Start-Sleep -Milliseconds 400
[System.Windows.Forms.SendKeys]::SendWait('482913')
Start-Sleep -Milliseconds 500
[System.Windows.Forms.SendKeys]::SendWait('{ENTER}')
Start-Sleep -Seconds 6
$w2 = Get-Process Billing -ErrorAction SilentlyContinue | Where-Object { $_.MainWindowHandle -ne 0 } | Select-Object -First 1
Write-Output "TITLE=$($w2.MainWindowTitle) HANDLE=$($w2.MainWindowHandle)"
$r = New-Object W32Type+RECT
[void][W32Type]::GetWindowRect($w2.MainWindowHandle, [ref]$r)
$bmp = New-Object System.Drawing.Bitmap ($r.Right - $r.Left), ($r.Bottom - $r.Top)
$g = [System.Drawing.Graphics]::FromImage($bmp)
$g.CopyFromScreen($r.Left, $r.Top, 0, 0, $bmp.Size)
$bmp.Save((Join-Path $out 'f1-01-admin-dashboard.png'), [System.Drawing.Imaging.ImageFormat]::Png)
$g.Dispose(); $bmp.Dispose()
$root2 = [System.Windows.Automation.AutomationElement]::FromHandle($w2.MainWindowHandle)
$all2 = $root2.FindAll([System.Windows.Automation.TreeScope]::Descendants, [System.Windows.Automation.Condition]::TrueCondition)
Write-Output "NODES=$($all2.Count)"
$i = 0
foreach ($n in $all2) {
  if ($i -ge 300) { break }
  $pats = @()
  foreach ($pat in @([System.Windows.Automation.InvokePattern]::Pattern,[System.Windows.Automation.TogglePattern]::Pattern,[System.Windows.Automation.SelectionItemPattern]::Pattern,[System.Windows.Automation.ValuePattern]::Pattern,[System.Windows.Automation.ExpandCollapsePattern]::Pattern,[System.Windows.Automation.SelectionPattern]::Pattern)) {
    try { if ($n.TryGetCurrentPattern($pat, [ref]([object]$null))) { $pats += $pat.ProgrammaticName } } catch { }
  }
  $b = $n.Current.BoundingRectangle
  Write-Output ("[{0}] {1} NAME='{2}' AID='{3}' RECT={4},{5},{6},{7} EN={8} PAT={9}" -f $i, $n.Current.ControlType.ProgrammaticName, ($n.Current.Name -replace "`r?`n", '/'), $n.Current.AutomationId, [int]$b.X, [int]$b.Y, [int]$b.Width, [int]$b.Height, $n.Current.IsEnabled, ($pats -join ','))
  $i++
}
Write-Output 'TYPE_PROBE_DONE'
