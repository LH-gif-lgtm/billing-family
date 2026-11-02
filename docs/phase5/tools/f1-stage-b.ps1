$env:BILLING_APP_ROOT = 'C:\Users\L.L\AppData\Local\Temp\Billing-2.1.0-Final-Quality-Gate-Fixed4\Billing'
. "$PSScriptRoot\f1-common.ps1"
$reportNav = B '6LSi5Yqh5YiG5p6Q'
$reportTitle = B '5LiT5Lia5oql6KGo'
$prev = B '5LiK5LiA5pyf'
$current = B '5Zue5Yiw5pys5pyf'
$csv = B '5a+85Ye6IENTVg=='
$excel = B '5a+85Ye6IEV4Y2Vs'
$print = B '5omT5Y2w'
$previewTitle = B '5omT5Y2w6aKE6KeIIC0gQmlsbGluZyDkuJPkuJrmiqXooag='
$tabs = @{
    '01-category' = B '5YiG57G75YiG5p6Q'
    '02-member'   = B '5oiQ5ZGY5YiG5p6Q'
    '03-structure'= B '57uT5p6E5YiG5p6Q'
    '04-account'  = B '6LSm5oi35YiG5p6Q'
    '05-budget'   = B '6aKE566X5YiG5p6Q'
    '06-annual'   = B '5bm05bqm5oql5ZGK'
}

Activate-App
Invoke-Or-Press (Find-Name (Root) $reportNav 'ControlType.Button')
Start-Sleep -Seconds 4
[void](Wait-Name $reportTitle 15)
Activate-App
& "$PSScriptRoot\f1-dismiss-dialogs.ps1" | Out-Null
Activate-App
Capture-Window 'f1-22-report-overview.png'

# Period switch
Invoke-Or-Press (Find-Name (Root) $prev 'ControlType.Button')
Start-Sleep -Seconds 3
Activate-App
Capture-Window 'f1-23-report-previous-period.png'
Invoke-Or-Press (Find-Name (Root) $current 'ControlType.Button')
Start-Sleep -Seconds 3
Activate-App

# Each lazy tab
foreach ($key in $tabs.Keys | Sort-Object) {
    $tab = Find-Name (Root) $tabs[$key] 'ControlType.TabItem'
    if ($null -eq $tab) { Write-Output "TAB_MISSING=$key"; continue }
    Click-Ui $tab
    Start-Sleep -Seconds 3
    Activate-App
    Capture-Window ("f1-24-report-tab-" + $key + ".png")
}

# Back to overview
Click-Ui (Find-Name (Root) (B '6LSi5Yqh5oC76KeI') 'ControlType.TabItem')
Start-Sleep -Seconds 2
Activate-App

# Exports
Click-Ui (Find-Name (Root) $csv 'ControlType.Button')
Start-Sleep -Seconds 3
& "$PSScriptRoot\f1-dismiss-dialogs.ps1" | Out-Null
Activate-App
Capture-Window 'f1-25-export-csv.png'
Click-Ui (Find-Name (Root) $excel 'ControlType.Button')
Start-Sleep -Seconds 4
& "$PSScriptRoot\f1-dismiss-dialogs.ps1" | Out-Null
Activate-App
Capture-Window 'f1-26-export-xlsx.png'
Get-ChildItem (Join-Path $script:AppRoot 'export') -File | Sort-Object LastWriteTime -Descending | Select-Object -First 4 | ForEach-Object { Write-Output "EXPORT=$($_.Name)|$($_.Length)" }

# Print preview
Click-Ui (Find-Name (Root) $print 'ControlType.Button')
Start-Sleep -Seconds 4
Capture-Window 'f1-27-print-preview.png'
& "$PSScriptRoot\f1-close-dialog.ps1" '5omT5Y2w6aKE6KeIIC0gQmlsbGluZyDkuJPkuJrmiqXooag=' | Out-Null
Start-Sleep -Seconds 1
Activate-App
Capture-Window 'f1-28-back-from-preview.png'
Write-Output 'STAGE_B_DONE'
