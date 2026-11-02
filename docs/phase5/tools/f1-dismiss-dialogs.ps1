$env:BILLING_APP_ROOT = 'C:\Users\L.L\AppData\Local\Temp\Billing-2.1.0-Final-Quality-Gate-Fixed4\Billing'
. "$PSScriptRoot\f1-common.ps1"
Add-Type @"
using System;
using System.Text;
using System.Collections.Generic;
using System.Runtime.InteropServices;
public static class W32Dlg {
  public delegate bool EnumWindowsProc(IntPtr h, IntPtr l);
  [DllImport("user32.dll")] static extern bool EnumWindows(EnumWindowsProc cb, IntPtr l);
  [DllImport("user32.dll")] static extern bool IsWindowVisible(IntPtr h);
  [DllImport("user32.dll")] static extern int GetWindowText(IntPtr h, StringBuilder s, int n);
  [DllImport("user32.dll")] static extern uint GetWindowThreadProcessId(IntPtr h, out uint pid);
  [DllImport("user32.dll")] public static extern bool SetForegroundWindow(IntPtr h);
  public static List<IntPtr> List(uint wanted) {
    var result = new List<IntPtr>();
    EnumWindows((h,l) => {
      uint pid; GetWindowThreadProcessId(h, out pid);
      if (pid == wanted && IsWindowVisible(h)) result.Add(h);
      return true;
    }, IntPtr.Zero);
    return result;
  }
}
"@
$ok = B '56Gu5a6a'
$p = Get-Process Billing -ErrorAction SilentlyContinue | Where-Object { $_.MainWindowHandle -ne 0 } | Select-Object -First 1
if ($null -eq $p) { throw 'no Billing' }
for ($round = 0; $round -lt 4; $round++) {
    $dismissed = $false
    foreach ($h in [W32Dlg]::List([uint32]$p.Id)) {
        [void][W32Dlg]::SetForegroundWindow($h)
        Start-Sleep -Milliseconds 300
        $root = [System.Windows.Automation.AutomationElement]::FromHandle($h)
        $all = $root.FindAll([System.Windows.Automation.TreeScope]::Descendants, [System.Windows.Automation.Condition]::TrueCondition)
        foreach ($n in $all) {
            if ($n.Current.ControlType.ProgrammaticName -eq 'ControlType.Button' -and $n.Current.Name -eq $ok) {
                try {
                    $n.GetCurrentPattern([System.Windows.Automation.InvokePattern]::Pattern).Invoke()
                } catch {
                    $n.SetFocus(); Start-Sleep -Milliseconds 300
                    [System.Windows.Forms.SendKeys]::SendWait('{ENTER}')
                }
                Start-Sleep -Milliseconds 900
                $dismissed = $true
                Write-Output "DISMISSED=$($p.Id)"
                break
            }
        }
        if ($dismissed) { break }
    }
    if (-not $dismissed) { break }
}
Write-Output "DISMISS_DONE"
