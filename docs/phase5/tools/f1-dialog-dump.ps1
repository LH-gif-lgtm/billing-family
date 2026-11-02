$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName UIAutomationClient
Add-Type -AssemblyName UIAutomationTypes
Add-Type @"
using System;
using System.Text;
using System.Collections.Generic;
using System.Runtime.InteropServices;
public static class W32Enum {
  public delegate bool EnumWindowsProc(IntPtr h, IntPtr l);
  [DllImport("user32.dll")] static extern bool EnumWindows(EnumWindowsProc cb, IntPtr l);
  [DllImport("user32.dll")] static extern bool IsWindowVisible(IntPtr h);
  [DllImport("user32.dll")] static extern int GetWindowText(IntPtr h, StringBuilder s, int n);
  [DllImport("user32.dll")] static extern uint GetWindowThreadProcessId(IntPtr h, out uint pid);
  [DllImport("user32.dll")] public static extern bool GetWindowRect(IntPtr h, out RECT r);
  [DllImport("user32.dll")] public static extern bool SetProcessDPIAware();
  [StructLayout(LayoutKind.Sequential)] public struct RECT { public int Left,Top,Right,Bottom; }
  public static List<string> List(uint wanted) {
    var result = new List<string>();
    EnumWindows((h,l) => {
      uint pid; GetWindowThreadProcessId(h, out pid);
      if (pid == wanted && IsWindowVisible(h)) {
        var sb = new StringBuilder(512); GetWindowText(h, sb, 512);
        RECT r; GetWindowRect(h, out r);
        result.Add(h.ToInt64() + "|" + sb.ToString() + "|" + r.Left + "," + r.Top + "," + r.Right + "," + r.Bottom);
      }
      return true;
    }, IntPtr.Zero);
    return result;
  }
}
"@
[void][W32Enum]::SetProcessDPIAware()
$p = Get-Process Billing -ErrorAction SilentlyContinue | Where-Object { $_.MainWindowHandle -ne 0 } | Select-Object -First 1
if ($null -eq $p) { throw 'no Billing' }
$wins = [W32Enum]::List([uint32]$p.Id)
Write-Output "PID=$($p.Id) WINDOWS=$($wins.Count)"
foreach ($line in $wins) {
    Write-Output "WIN=$line"
    $parts = $line.Split('|')
    $h = [IntPtr][int64]$parts[0]
    $root = [System.Windows.Automation.AutomationElement]::FromHandle($h)
    $all = $root.FindAll([System.Windows.Automation.TreeScope]::Descendants, [System.Windows.Automation.Condition]::TrueCondition)
    Write-Output "  UIA_NODES=$($all.Count)"
    $i = 0
    foreach ($n in $all) {
        if ($i -ge 60) { break }
        if ($n.Current.Name -ne '' -or $n.Current.ControlType.ProgrammaticName -in @('ControlType.Edit','ControlType.Button')) {
            $b = $n.Current.BoundingRectangle
            Write-Output ("  {0}|{1}|{2}|{3},{4},{5},{6}" -f $n.Current.ControlType.ProgrammaticName, ($n.Current.Name -replace "`r?`n",'/'), $n.Current.AutomationId, [int]$b.X, [int]$b.Y, [int]$b.Width, [int]$b.Height)
        }
        $i++
    }
}
Write-Output 'DIALOG_DUMP_DONE'
