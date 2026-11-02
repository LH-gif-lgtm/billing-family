$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName UIAutomationClient
Add-Type -AssemblyName UIAutomationTypes
Add-Type -AssemblyName System.Windows.Forms
Add-Type -AssemblyName System.Drawing
Add-Type @"
using System;
using System.Runtime.InteropServices;
public static class W32Nav {
  [DllImport("user32.dll")] public static extern bool SetProcessDPIAware();
  [DllImport("user32.dll")] public static extern bool SetForegroundWindow(IntPtr h);
  [DllImport("user32.dll")] public static extern bool GetWindowRect(IntPtr h, out RECT r);
  [StructLayout(LayoutKind.Sequential)] public struct RECT { public int Left,Top,Right,Bottom; }
}
"@
[void][W32Nav]::SetProcessDPIAware()
function B([string]$b) { [Text.Encoding]::UTF8.GetString([Convert]::FromBase64String($b)) }
$tTxn = B '6LSm5Y2V'
$tReport = B '6LSi5Yqh5YiG5p6Q'
$out = 'C:\Users\L.L\Desktop\billing\docs\screenshots\phase5-final-quality'
$w = Get-Process Billing -ErrorAction SilentlyContinue | Where-Object { $_.MainWindowHandle -ne 0 } | Select-Object -First 1
if ($null -eq $w) { throw 'no Billing window' }
[void][W32Nav]::SetForegroundWindow($w.MainWindowHandle)
function Root { [System.Windows.Automation.AutomationElement]::FromHandle($w.MainWindowHandle) }
function All($r) { $r.FindAll([System.Windows.Automation.TreeScope]::Descendants, [System.Windows.Automation.Condition]::TrueCondition) }
function Find-Name($r, [string]$name) { foreach ($n in (All $r)) { if ($n.Current.Name -eq $name) { return $n } }; return $null }
function FocusPress($n, [string]$key) { $n.SetFocus(); Start-Sleep -Milliseconds 400; [System.Windows.Forms.SendKeys]::SendWait($key); Start-Sleep -Seconds 3 }
function Capture([string]$name) {
  $r = New-Object W32Nav+RECT
  [void][W32Nav]::GetWindowRect($w.MainWindowHandle, [ref]$r)
  $bmp = New-Object System.Drawing.Bitmap ($r.Right - $r.Left), ($r.Bottom - $r.Top)
  $g = [System.Drawing.Graphics]::FromImage($bmp)
  $g.CopyFromScreen($r.Left, $r.Top, 0, 0, $bmp.Size)
  $bmp.Save((Join-Path $out $name), [System.Drawing.Imaging.ImageFormat]::Png)
  $g.Dispose(); $bmp.Dispose()
  Write-Output "CAPTURE=$name"
}
$root = Root
$btn = Find-Name $root $tTxn
if ($null -eq $btn) { throw 'txn nav missing' }
FocusPress $btn ' '
Capture 'f1-02-txn-page.png'
$root = Root
Write-Output '--- TXN PAGE NAMES ---'
$i = 0
foreach ($n in (All $root)) {
  if ($i -ge 160) { break }
  if ($n.Current.Name -ne '') { Write-Output ("{0}|{1}|{2}" -f $n.Current.ControlType.ProgrammaticName, $n.Current.Name, $n.Current.AutomationId) }
  $i++
}
$rep = Find-Name (Root) $tReport
if ($null -eq $rep) { throw 'report nav missing' }
FocusPress $rep ' '
Capture 'f1-03-report-page.png'
$root = Root
Write-Output '--- REPORT PAGE NAMES ---'
$i = 0
foreach ($n in (All $root)) {
  if ($i -ge 220) { break }
  if ($n.Current.Name -ne '') { Write-Output ("{0}|{1}|{2}" -f $n.Current.ControlType.ProgrammaticName, $n.Current.Name, $n.Current.AutomationId) }
  $i++
}
Write-Output 'NAV_PROBE_DONE'
