param(
    [int]$OwnerPid,
    [string]$Title,
    [string]$Target,
    [string]$Ready,
    [string]$Proceed,
    [string]$Screenshot,
    [switch]$Cancel
)
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName UIAutomationClient
Add-Type -AssemblyName UIAutomationTypes
$descendants = [Windows.Automation.TreeScope]::Descendants
Add-Type -TypeDefinition @'
using System;
using System.Runtime.InteropServices;
using System.Text;
public static class PickerWindows {
    public delegate bool Walker(IntPtr window, IntPtr unused);
    [DllImport("user32.dll")] public static extern bool EnumWindows(Walker walker, IntPtr unused);
    [DllImport("user32.dll")] public static extern bool EnumChildWindows(IntPtr window, Walker walker, IntPtr unused);
    [DllImport("user32.dll")] public static extern uint GetWindowThreadProcessId(IntPtr h, out uint pid);
    [DllImport("user32.dll")] public static extern bool IsWindowVisible(IntPtr h);
    [DllImport("user32.dll")] private static extern IntPtr GetDlgItem(IntPtr h, int id);
    [DllImport("user32.dll")] private static extern bool PostMessage(IntPtr h, uint message, IntPtr w, IntPtr l);
    [StructLayout(LayoutKind.Sequential)] public struct Rect { public int Left, Top, Right, Bottom; }
    [DllImport("user32.dll")] public static extern bool GetWindowRect(IntPtr h, out Rect rect);
    [DllImport("user32.dll")] public static extern bool PrintWindow(IntPtr h, IntPtr dc, uint flags);
    [DllImport("user32.dll", CharSet=CharSet.Unicode)] public static extern int GetWindowText(IntPtr h, StringBuilder s, int max);
    [DllImport("user32.dll", CharSet=CharSet.Unicode)] public static extern int GetClassName(IntPtr h, StringBuilder s, int max);
    [DllImport("user32.dll", CharSet=CharSet.Unicode)] private static extern IntPtr SendMessageTimeout(IntPtr h, uint message, IntPtr w, StringBuilder text, uint flags, uint timeout, out IntPtr result);
    [DllImport("user32.dll", CharSet=CharSet.Unicode)] private static extern IntPtr SendMessageTimeout(IntPtr h, uint message, IntPtr w, string text, uint flags, uint timeout, out IntPtr result);
    public static string EditText(IntPtr h) {
        var text = new StringBuilder(32768);
        IntPtr result;
        return SendMessageTimeout(h, 13, (IntPtr)text.Capacity, text, 2, 1200, out result) == IntPtr.Zero ? null : text.ToString();
    }
    public static bool SetEditText(IntPtr h, string text) {
        IntPtr result;
        return SendMessageTimeout(h, 12, IntPtr.Zero, text, 2, 1200, out result) != IntPtr.Zero && EditText(h) == text;
    }
    public static bool PressDialogButton(IntPtr h, int id) {
        return PostMessage(h, 273, (IntPtr)id, GetDlgItem(h, id));
    }
}
'@
function Find-NativePicker {
    $matches = [Collections.Generic.List[IntPtr]]::new()
    $callback = {
        param([IntPtr]$window, [IntPtr]$unused)
        $candidatePid = [uint32]0
        [void][PickerWindows]::GetWindowThreadProcessId($window, [ref]$candidatePid)
        if ($candidatePid -eq $OwnerPid -and [PickerWindows]::IsWindowVisible($window)) {
            $name = [Text.StringBuilder]::new(512)
            $class = [Text.StringBuilder]::new(128)
            [void][PickerWindows]::GetWindowText($window, $name, $name.Capacity)
            [void][PickerWindows]::GetClassName($window, $class, $class.Capacity)
            if ($class.ToString() -eq '#32770' -and $name.ToString() -eq $Title) {
                $matches.Add($window)
            }
        }
        return $true
    }.GetNewClosure()
    [void][PickerWindows]::EnumWindows($callback, [IntPtr]::Zero)
    if ($matches.Count -gt 1) { throw 'Multiple matching native dialogs; refusing to operate.' }
    if ($matches.Count -eq 1) { return $matches[0] }
}
function Wait-Until([scriptblock]$Query, [string]$State) {
    $deadline = [DateTime]::UtcNow.AddSeconds(25)
    do {
        $value = & $Query
        if ($value) { return $value }
        Start-Sleep -Milliseconds 100
    } while ([DateTime]::UtcNow -lt $deadline)
    throw "Timed out waiting for native state: $State"
}
function Find-Control($Dialog, [string]$Id) {
    $condition = [Windows.Automation.PropertyCondition]::new(
        [Windows.Automation.AutomationElement]::AutomationIdProperty, $Id)
    return $Dialog.FindFirst($descendants, $condition)
}
function Find-FilenameValue($Dialog) {
    $editType = [Windows.Automation.PropertyCondition]::new(
        [Windows.Automation.AutomationElement]::ControlTypeProperty,
        [Windows.Automation.ControlType]::Edit)
    foreach ($id in @('1001', '1148', 'FileNameControlHost')) {
        $element = Find-Control $Dialog $id
        if (-not $element) { continue }
        $value = $null
        if ($element.TryGetCurrentPattern(
            [Windows.Automation.ValuePattern]::Pattern, [ref]$value) -and
                -not $value.Current.IsReadOnly -and
                $value.Current.Value -eq 'inventory-ledger.csv') { return $value }
        foreach ($edit in $element.FindAll($descendants, $editType)) {
            $value = $null
            if ($edit.TryGetCurrentPattern([Windows.Automation.ValuePattern]::Pattern, [ref]$value) -and
                    -not $value.Current.IsReadOnly -and
                    $value.Current.Value -eq 'inventory-ledger.csv') { return $value }
        }
    }
    $matching = @(
        foreach ($edit in $Dialog.FindAll($descendants, $editType)) {
            $value = $null
            if ($edit.TryGetCurrentPattern([Windows.Automation.ValuePattern]::Pattern, [ref]$value) -and
                    -not $value.Current.IsReadOnly -and
                    $value.Current.Value -eq 'inventory-ledger.csv') { $value }
        }
    )
    if ($matching.Count -eq 1) { return $matching[0] }
}
function Find-VerifiedNativeEdit([IntPtr]$Dialog) {
    $matches = [Collections.Generic.List[IntPtr]]::new()
    $callback = {
        param([IntPtr]$window, [IntPtr]$unused)
        $class = [Text.StringBuilder]::new(128)
        [void][PickerWindows]::GetClassName($window, $class, $class.Capacity)
        if ($class.ToString() -eq 'Edit' -and
                [PickerWindows]::EditText($window) -eq 'inventory-ledger.csv') {
            $matches.Add($window)
        }
        return $true
    }.GetNewClosure()
    [void][PickerWindows]::EnumChildWindows($Dialog, $callback, [IntPtr]::Zero)
    if ($matches.Count -eq 1) { return $matches[0] }
}
function Save-WindowImage([IntPtr]$Dialog, [string]$Path) {
    Add-Type -AssemblyName System.Drawing
    $rect = [PickerWindows+Rect]::new()
    if (-not [PickerWindows]::GetWindowRect($Dialog, [ref]$rect)) { return }
    $width = $rect.Right - $rect.Left
    $height = $rect.Bottom - $rect.Top
    if ($width -lt 100 -or $height -lt 100 -or $width -gt 4096 -or $height -gt 4096) { return }
    $bitmap = [Drawing.Bitmap]::new($width, $height)
    $graphics = [Drawing.Graphics]::FromImage($bitmap)
    try {
        $dc = $graphics.GetHdc()
        try { $ok = [PickerWindows]::PrintWindow($Dialog, $dc, 2) }
        finally { $graphics.ReleaseHdc($dc) }
        if ($ok) { $bitmap.Save($Path, [Drawing.Imaging.ImageFormat]::Png) }
    } finally {
        $graphics.Dispose()
        $bitmap.Dispose()
    }
}
$win = Wait-Until { Find-NativePicker } 'picker-open'
try {
    if (-not $Cancel) {
        $nativeEdit = Find-VerifiedNativeEdit $win
        if ($nativeEdit) {
            if (-not [PickerWindows]::SetEditText($nativeEdit, $Target)) {
                throw 'Native filename value did not match.'
            }
        } else {
            $dialog = [Windows.Automation.AutomationElement]::FromHandle($win)
            $field = Find-FilenameValue $dialog
            if (-not $field) { throw 'Verified native filename edit field was not found.' }
            $field.SetValue($Target)
            if ($field.Current.Value -ne $Target) { throw 'Native filename value did not match.' }
        }
    }
    if ($Screenshot) {
        Save-WindowImage $win $Screenshot
    }
    [IO.File]::WriteAllText($Ready, [string]$win.ToInt64())
    if ($Proceed) { Wait-Until { Test-Path -LiteralPath $Proceed } 'permission-test-barrier' | Out-Null }
    $buttonId = if ($Cancel) { 2 } else { 1 }
    if (-not [PickerWindows]::PressDialogButton($win, $buttonId)) {
        throw 'Native save/cancel command could not be posted.'
    }
    Wait-Until { $null -eq (Find-NativePicker) } 'picker-closed' | Out-Null
} catch {
    if ((Find-NativePicker) -eq $win) { [void][PickerWindows]::PressDialogButton($win, 2) }
    throw
}
