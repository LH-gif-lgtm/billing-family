$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName UIAutomationClient
Add-Type -AssemblyName UIAutomationTypes
Add-Type -AssemblyName System.Windows.Forms
Add-Type -AssemblyName System.Drawing
Add-Type @"
using System;
using System.Runtime.InteropServices;
public static class W32Common {
  [DllImport("user32.dll")] public static extern bool SetProcessDPIAware();
  [DllImport("user32.dll")] public static extern bool GetWindowRect(IntPtr h, out RECT r);
  [DllImport("user32.dll")] public static extern bool SetForegroundWindow(IntPtr h);
  [DllImport("user32.dll")] public static extern bool IsIconic(IntPtr h);
  [DllImport("user32.dll")] public static extern bool ShowWindow(IntPtr h, int cmd);
  [DllImport("user32.dll")] public static extern bool SetCursorPos(int x, int y);
  [DllImport("user32.dll")] public static extern void mouse_event(uint flags, uint dx, uint dy, uint data, UIntPtr extra);
  [DllImport("user32.dll")] public static extern bool SetWindowPos(IntPtr h, IntPtr after, int x, int y, int cx, int cy, uint flags);
  [DllImport("user32.dll")] public static extern IntPtr GetForegroundWindow();
  [DllImport("user32.dll")] public static extern uint GetWindowThreadProcessId(IntPtr h, out uint pid);
  [DllImport("kernel32.dll")] public static extern uint GetCurrentThreadId();
  [DllImport("user32.dll")] public static extern bool AttachThreadInput(uint attach, uint attachTo, bool fAttach);
  [DllImport("user32.dll")] public static extern bool BringWindowToTop(IntPtr h);
  [DllImport("user32.dll")] public static extern bool PrintWindow(IntPtr h, IntPtr hdc, uint flags);
  public const uint LEFTDOWN = 0x0002;
  public const uint LEFTUP = 0x0004;
  [StructLayout(LayoutKind.Sequential)] public struct RECT { public int Left,Top,Right,Bottom; }
}
"@
[void][W32Common]::SetProcessDPIAware()
if (-not $script:AppRoot) {
    $script:AppRoot = if ($env:BILLING_APP_ROOT) {
        $env:BILLING_APP_ROOT
    } else {
        'C:\Users\L.L\AppData\Local\Temp\Billing-2.1.0-Final-Quality-Gate\Billing'
    }
}
$script:ShotDir = 'C:\Users\L.L\Desktop\billing\docs\screenshots\phase5-final-quality'
New-Item -ItemType Directory -Force -Path $script:ShotDir | Out-Null
function B([string]$b) { [Text.Encoding]::UTF8.GetString([Convert]::FromBase64String($b)) }
function Get-AppWindow {
    Get-Process Billing -ErrorAction SilentlyContinue |
        Where-Object { $_.MainWindowHandle -ne 0 -and $_.MainWindowTitle -ne '' } |
        Select-Object -First 1
}
function Wait-AppWindow([string]$titleLike, [int]$seconds = 30) {
    $deadline = (Get-Date).AddSeconds($seconds)
    while ((Get-Date) -lt $deadline) {
        $w = Get-AppWindow
        if ($null -ne $w -and $w.MainWindowTitle -like "*$titleLike*") { return $w }
        Start-Sleep -Milliseconds 400
    }
    throw "window not found: $titleLike"
}
function Get-Win { $w = Get-AppWindow; if ($null -eq $w) { throw 'no Billing window' }; return $w }
function Force-Foreground([IntPtr]$h) {
    $foreground = [W32Common]::GetForegroundWindow()
    $pidFg = [uint32]0
    $fgThread = [W32Common]::GetWindowThreadProcessId($foreground, [ref]$pidFg)
    $current = [W32Common]::GetCurrentThreadId()
    $attached = $false
    if ($fgThread -ne 0 -and $fgThread -ne $current) {
        $attached = [W32Common]::AttachThreadInput($current, $fgThread, $true)
    }
    [void][W32Common]::BringWindowToTop($h)
    [void][W32Common]::SetForegroundWindow($h)
    Start-Sleep -Milliseconds 300
    if ($attached) { [void][W32Common]::AttachThreadInput($current, $fgThread, $false) }
}
function Activate-App {
    $w = Get-Win
    $shell = New-Object -ComObject WScript.Shell
    [void]$shell.AppActivate($w.Id)
    Start-Sleep -Milliseconds 300
    Force-Foreground $w.MainWindowHandle
    try { ([System.Windows.Automation.AutomationElement]::FromHandle($w.MainWindowHandle)).SetFocus() } catch { }
    Start-Sleep -Milliseconds 300
}
function Root { $w = Get-Win; [System.Windows.Automation.AutomationElement]::FromHandle($w.MainWindowHandle) }
function All($r) { $r.FindAll([System.Windows.Automation.TreeScope]::Descendants, [System.Windows.Automation.Condition]::TrueCondition) }
function Find-Name($r, [string]$name, [string]$type = '') {
    foreach ($n in (All $r)) {
        if ($n.Current.Name -eq $name -and ($type -eq '' -or $n.Current.ControlType.ProgrammaticName -eq $type)) { return $n }
    }
    return $null
}
function Find-Like($r, [string]$text, [string]$type = '') {
    foreach ($n in (All $r)) {
        if ($n.Current.Name -like "*$text*" -and ($type -eq '' -or $n.Current.ControlType.ProgrammaticName -eq $type)) { return $n }
    }
    return $null
}
function Wait-Name([string]$name, [int]$seconds = 20) {
    $deadline = (Get-Date).AddSeconds($seconds)
    while ((Get-Date) -lt $deadline) {
        if ($null -ne (Find-Name (Root) $name)) { return $true }
        Start-Sleep -Milliseconds 400
    }
    return $false
}
function Focus-Press($n, [string]$key = ' ') {
    if ($null -eq $n) { throw 'element missing' }
    $n.SetFocus()
    Start-Sleep -Milliseconds 350
    [System.Windows.Forms.SendKeys]::SendWait($key)
    Start-Sleep -Milliseconds 1200
}
function Invoke-Or-Press($n) {
    if ($null -eq $n) { throw 'element missing' }
    try {
        $n.GetCurrentPattern([System.Windows.Automation.InvokePattern]::Pattern).Invoke()
        Start-Sleep -Milliseconds 1200
    } catch {
        Focus-Press $n ' '
    }
}
function Focus-Enter($n) { Focus-Press $n '{ENTER}' }
function Set-UiValue($n, [string]$value) {
    if ($null -eq $n) { throw 'element missing' }
    $n.GetCurrentPattern([System.Windows.Automation.ValuePattern]::Pattern).SetValue($value)
    Start-Sleep -Milliseconds 500
}
function Select-ComboItem($combo, [string]$text) {
    if ($null -eq $combo) { throw 'combo missing' }
    $combo.GetCurrentPattern([System.Windows.Automation.ExpandCollapsePattern]::Pattern).Expand()
    Start-Sleep -Milliseconds 700
    $item = Find-Like (Root) $text 'ControlType.ListItem'
    if ($null -eq $item) { throw "combo item missing: $text" }
    try {
        $item.GetCurrentPattern([System.Windows.Automation.SelectionItemPattern]::Pattern).Select()
        Start-Sleep -Milliseconds 700
    } catch {
        Focus-Enter $item
    }
}
function Click-Ui($n) {
    if ($null -eq $n) { throw 'element missing' }
    $b = $n.Current.BoundingRectangle
    $x = [int]($b.X + $b.Width / 2); $y = [int]($b.Y + $b.Height / 2)
    [void][W32Common]::SetCursorPos($x, $y)
    Start-Sleep -Milliseconds 180
    [W32Common]::mouse_event([W32Common]::LEFTDOWN, 0, 0, 0, [UIntPtr]::Zero)
    Start-Sleep -Milliseconds 70
    [W32Common]::mouse_event([W32Common]::LEFTUP, 0, 0, 0, [UIntPtr]::Zero)
    Start-Sleep -Milliseconds 1200
}
function Select-Item($n) {
    if ($null -eq $n) { throw 'element missing' }
    $n.GetCurrentPattern([System.Windows.Automation.SelectionItemPattern]::Pattern).Select()
    Start-Sleep -Milliseconds 1000
}
function Capture-Window([string]$name) {
    $w = Get-Win
    if ([W32Common]::IsIconic($w.MainWindowHandle)) { [void][W32Common]::ShowWindow($w.MainWindowHandle, 9) }
    $shell = New-Object -ComObject WScript.Shell
    [void]$shell.AppActivate($w.Id)
    Force-Foreground $w.MainWindowHandle
    [void][W32Common]::SetWindowPos($w.MainWindowHandle, [IntPtr](-1), 0, 0, 0, 0, 0x0003)
    Start-Sleep -Milliseconds 1200
    $path = Join-Path $script:ShotDir $name
    for ($attempt = 0; $attempt -lt 4; $attempt++) {
        $r = New-Object W32Common+RECT
        [void][W32Common]::GetWindowRect($w.MainWindowHandle, [ref]$r)
        if (($r.Right - $r.Left) -lt 100 -or ($r.Bottom - $r.Top) -lt 100) {
            Start-Sleep -Milliseconds 700
            continue
        }
        $bmp = New-Object System.Drawing.Bitmap ($r.Right - $r.Left), ($r.Bottom - $r.Top)
        $g = [System.Drawing.Graphics]::FromImage($bmp)
        $g.CopyFromScreen($r.Left, $r.Top, 0, 0, $bmp.Size)
        $bmp.Save($path, [System.Drawing.Imaging.ImageFormat]::Png)
        $g.Dispose(); $bmp.Dispose()
        $len = (Get-Item $path).Length
        if ($len -gt 25000) {
            [void][W32Common]::SetWindowPos($w.MainWindowHandle, [IntPtr](-2), 0, 0, 0, 0, 0x0003)
            Write-Output "CAPTURE=$name SIZE=$len"
            return $path
        }
        Start-Sleep -Milliseconds 900
    }
    [void][W32Common]::SetWindowPos($w.MainWindowHandle, [IntPtr](-2), 0, 0, 0, 0, 0x0003)
    Write-Output "CAPTURE=$name SIZE=SMALL"
    return $path
}
function Dump-Names([int]$limit = 160) {
    $i = 0
    foreach ($n in (All (Root))) {
        if ($i -ge $limit) { break }
        if ($n.Current.Name -ne '') {
            Write-Output ("{0}|{1}|{2}" -f $n.Current.ControlType.ProgrammaticName, ($n.Current.Name -replace "`r?`n",'/'), $n.Current.AutomationId)
        }
        $i++
    }
}
function Start-App {
    Get-Process Billing -ErrorAction SilentlyContinue | Stop-Process -Force
    Start-Sleep -Milliseconds 800
    Start-Process -FilePath (Join-Path $script:AppRoot 'Billing.exe') -WorkingDirectory $script:AppRoot | Out-Null
}
function Login-As([string]$memberPrefix, [string]$pin, [string]$titleLike) {
    $login = Wait-AppWindow $titleLike 40
    [void][W32Common]::SetForegroundWindow($login.MainWindowHandle)
    Start-Sleep -Milliseconds 700
    $btnNext = B '5LiL5LiA5q2l'
    if ($memberPrefix -ne '') {
        $member = Find-Like (Root) $memberPrefix 'ControlType.Button'
        if ($null -eq $member) { throw "member not found: $memberPrefix" }
        Focus-Press $member ' '
    }
    Focus-Enter (Find-Name (Root) $btnNext 'ControlType.Button')
    Start-Sleep -Milliseconds 1200
    $edit = $null
    foreach ($n in (All (Root))) { if ($n.Current.ControlType.ProgrammaticName -eq 'ControlType.Edit') { $edit = $n; break } }
    if ($null -eq $edit) { throw 'PIN edit missing' }
    $edit.SetFocus(); Start-Sleep -Milliseconds 400
    [System.Windows.Forms.SendKeys]::SendWait($pin)
    Start-Sleep -Milliseconds 400
    [System.Windows.Forms.SendKeys]::SendWait('{ENTER}')
    Start-Sleep -Seconds 5
    $main = Get-AppWindow
    if ($null -eq $main) { throw 'main window missing after login' }
    return $main
}
