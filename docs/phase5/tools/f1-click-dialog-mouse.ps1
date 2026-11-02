param([string]$NameBase64)
$env:BILLING_APP_ROOT = 'C:\Users\L.L\AppData\Local\Temp\Billing-2.1.0-Final-Quality-Gate-Fixed4\Billing'
. "$PSScriptRoot\f1-common.ps1"
Add-Type @"
using System;
using System.Collections.Generic;
using System.Runtime.InteropServices;
public static class W32DlgMouse {
  public delegate bool EnumWindowsProc(IntPtr h, IntPtr l);
  [DllImport("user32.dll")] static extern bool EnumWindows(EnumWindowsProc cb, IntPtr l);
  [DllImport("user32.dll")] static extern bool IsWindowVisible(IntPtr h);
  [DllImport("user32.dll")] static extern uint GetWindowThreadProcessId(IntPtr h, out uint pid);
  [DllImport("user32.dll")] static extern int GetWindowText(IntPtr h, System.Text.StringBuilder s, int n);
  [DllImport("user32.dll")] public static extern bool SetForegroundWindow(IntPtr h);
  public static List<IntPtr> List(uint wanted) {
    var result = new List<IntPtr>();
    EnumWindows((h,l) => { uint pid; GetWindowThreadProcessId(h, out pid);
      if (pid == wanted && IsWindowVisible(h)) result.Add(h); return true; }, IntPtr.Zero);
    return result;
  }
  public static string Title(IntPtr h) { var sb = new System.Text.StringBuilder(512); GetWindowText(h, sb, 512); return sb.ToString(); }
}
"@
Add-Type @"
using System;
using System.Runtime.InteropServices;
public static class W32DlgClick {
  [DllImport("user32.dll")] public static extern bool SetCursorPos(int x, int y);
  [DllImport("user32.dll")] public static extern void mouse_event(uint flags, uint dx, uint dy, uint data, UIntPtr extra);
}
"@
$wanted = B $NameBase64
$appTitle = B '5a625bqt6LSm5pysIOKAlCBCaWxsaW5n'
$p = Get-Process Billing -ErrorAction SilentlyContinue | Where-Object { $_.MainWindowHandle -ne 0 } | Select-Object -First 1
if ($null -eq $p) { throw 'no Billing' }
$shell = New-Object -ComObject WScript.Shell
[void]$shell.AppActivate($p.Id)
Start-Sleep -Milliseconds 500
$clicked = $false
foreach ($h in [W32DlgMouse]::List([uint32]$p.Id)) {
    if ([W32DlgMouse]::Title($h) -eq $appTitle) { continue }
    Force-Foreground $h
    Start-Sleep -Milliseconds 400
    $root = [System.Windows.Automation.AutomationElement]::FromHandle($h)
    $all = $root.FindAll([System.Windows.Automation.TreeScope]::Descendants, [System.Windows.Automation.Condition]::TrueCondition)
    foreach ($n in $all) {
        if ($n.Current.ControlType.ProgrammaticName -eq 'ControlType.Button' -and $n.Current.Name -eq $wanted) {
            $b = $n.Current.BoundingRectangle
            $x = [int]($b.X + $b.Width / 2); $y = [int]($b.Y + $b.Height / 2)
            [void][W32DlgClick]::SetCursorPos($x, $y)
            Start-Sleep -Milliseconds 250
            [W32DlgClick]::mouse_event(0x0002, 0, 0, 0, [UIntPtr]::Zero)
            Start-Sleep -Milliseconds 100
            [W32DlgClick]::mouse_event(0x0004, 0, 0, 0, [UIntPtr]::Zero)
            Start-Sleep -Milliseconds 1000
            Write-Output "CLICKED=$wanted AT=$x,$y"
            $clicked = $true
            break
        }
    }
    if ($clicked) { break }
}
if (-not $clicked) { Write-Output "NOT_FOUND=$wanted" }
