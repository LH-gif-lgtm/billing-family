$env:BILLING_APP_ROOT = 'C:\Users\L.L\AppData\Local\Temp\Billing-2.1.0-RB5-Gate\Billing'
. "$PSScriptRoot\f1-common.ps1"
$accountNav = B '6LSm5oi3'
$addAccount = B '5paw5aKe6LSm5oi3'
$create = B '5Yib5bu6'
$dlgName = B '5paw5aKe6LSm5oi3'
Start-App
[void](Login-As '' '482913' (B '5a625bqt5oiQ5ZGY55m75b2V'))
Activate-App
& "$PSScriptRoot\f1-dismiss-dialogs.ps1" | Out-Null
Invoke-Or-Press (Find-Name (Root) $accountNav 'ControlType.Button')
Start-Sleep -Seconds 3
Activate-App
Click-Ui (Find-Like (Root) $addAccount 'ControlType.Button')
Start-Sleep -Seconds 2
$dlg = $null
foreach ($n in (All (Root))) {
    if ($n.Current.ControlType.ProgrammaticName -eq 'ControlType.Window' -and $n.Current.Name -eq $dlgName) { $dlg = $n; break }
}
if ($null -eq $dlg) { throw 'account dialog missing' }
$d = $dlg.Current.BoundingRectangle
$edits = @()
foreach ($n in (All (Root))) {
    $b = $n.Current.BoundingRectangle
    if ($n.Current.ControlType.ProgrammaticName -eq 'ControlType.Edit' -and $b.X -ge $d.X -and $b.X -le ($d.X+$d.Width) -and $b.Y -ge $d.Y -and $b.Y -le ($d.Y+$d.Height)) { $edits += $n }
}
$edits = $edits | Sort-Object { $_.Current.BoundingRectangle.Y }
Set-UiValue $edits[0] (B 'R1VJ56eB5Lq66LSm5oi3')
Start-Sleep -Milliseconds 600
Capture-Window 'rb5-account-private-filled.png'
Click-Ui (Find-Name (Root) $create 'ControlType.Button')
Start-Sleep -Seconds 4
& "$PSScriptRoot\f1-dismiss-dialogs.ps1" | Out-Null
Activate-App
Capture-Window 'rb5-account-private-created.png'
Write-Output 'RB5_ACCOUNT_PRIVATE_DONE'
