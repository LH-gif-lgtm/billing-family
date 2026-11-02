$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName UIAutomationClient
Add-Type -AssemblyName UIAutomationTypes
Add-Type -AssemblyName System.Windows.Forms
Add-Type -AssemblyName System.Drawing
Add-Type @"
using System;
using System.Runtime.InteropServices;
public static class W32Entry {
  [DllImport("user32.dll")] public static extern bool SetProcessDPIAware();
  [DllImport("user32.dll")] public static extern bool SetForegroundWindow(IntPtr h);
  [DllImport("user32.dll")] public static extern bool GetWindowRect(IntPtr h, out RECT r);
  [StructLayout(LayoutKind.Sequential)] public struct RECT { public int Left,Top,Right,Bottom; }
}
"@
[void][W32Entry]::SetProcessDPIAware()
function B([string]$b) { [Text.Encoding]::UTF8.GetString([Convert]::FromBase64String($b)) }
$entry = B '6K6w5LiA56yU'
$out = 'C:\Users\L.L\Desktop\billing\docs\screenshots\phase5-final-quality'
$w = Get-Process Billing -ErrorAction SilentlyContinue | Where-Object { $_.MainWindowHandle -ne 0 } | Select-Object -First 1
if ($null -eq $w) { throw 'no Billing window' }
[void][W32Entry]::SetForegroundWindow($w.MainWindowHandle)
$root = [System.Windows.Automation.AutomationElement]::FromHandle($w.MainWindowHandle)
$all = $root.FindAll([System.Windows.Automation.TreeScope]::Descendants, [System.Windows.Automation.Condition]::TrueCondition)
$btn = $null
foreach ($n in $all) { if ($n.Current.ControlType.ProgrammaticName -eq 'ControlType.Button' -and $n.Current.Name -eq $entry) { $btn = $n; break } }
if ($null -eq $btn) { throw 'entry nav missing' }
$btn.SetFocus(); Start-Sleep -Milliseconds 400
[System.Windows.Forms.SendKeys]::SendWait(' ')
Start-Sleep -Seconds 3
$r = New-Object W32Entry+RECT
[void][W32Entry]::GetWindowRect($w.MainWindowHandle, [ref]$r)
$bmp = New-Object System.Drawing.Bitmap ($r.Right - $r.Left), ($r.Bottom - $r.Top)
$g = [System.Drawing.Graphics]::FromImage($bmp)
$g.CopyFromScreen($r.Left, $r.Top, 0, 0, $bmp.Size)
$bmp.Save((Join-Path $out 'f1-04-entry-page.png'), [System.Drawing.Imaging.ImageFormat]::Png)
$g.Dispose(); $bmp.Dispose()
$root = [System.Windows.Automation.AutomationElement]::FromHandle($w.MainWindowHandle)
$all = $root.FindAll([System.Windows.Automation.TreeScope]::Descendants, [System.Windows.Automation.Condition]::TrueCondition)
Write-Output "NODES=$($all.Count)"
$i = 0
foreach ($n in $all) {
  if ($i -ge 260) { break }
  if ($n.Current.Name -ne '' -or $n.Current.ControlType.ProgrammaticName -in @('ControlType.Edit','ControlType.ComboBox')) {
    $pats = @()
    foreach ($pat in @([System.Windows.Automation.InvokePattern]::Pattern,[System.Windows.Automation.ValuePattern]::Pattern,[System.Windows.Automation.SelectionPattern]::Pattern,[System.Windows.Automation.ExpandCollapsePattern]::Pattern)) {
      try { if ($n.TryGetCurrentPattern($pat, [ref]([object]$null))) { $pats += $pat.ProgrammaticName } } catch { }
    }
    Write-Output ("{0}|{1}|{2}|{3}|{4}" -f $n.Current.ControlType.ProgrammaticName, ($n.Current.Name -replace "`r?`n",'/'), $n.Current.AutomationId, $n.Current.IsEnabled, ($pats -join ','))
  }
  $i++
}
Write-Output 'ENTRY_PROBE_DONE'
