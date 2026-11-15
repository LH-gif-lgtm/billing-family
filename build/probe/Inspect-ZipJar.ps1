# Inspect the portable ZIP: entry naming, jar hash vs candidate input jar, guide header.
$ErrorActionPreference = "Stop"
Add-Type -AssemblyName System.IO.Compression.FileSystem
$zipPath = Join-Path $PSScriptRoot "..\r12-portable\BillingRC-2.1.0-portable.zip"
$zip = [System.IO.Compression.ZipFile]::OpenRead($zipPath)
try {
    $jarEntry = $zip.Entries | Where-Object { $_.FullName -like "*app*billing.jar" } |
        Select-Object -First 1
    Write-Output "jarEntry=$($jarEntry.FullName) bytes=$($jarEntry.Length)"
    $stream = $jarEntry.Open()
    $memory = New-Object IO.MemoryStream
    $stream.CopyTo($memory)
    $stream.Dispose()
    $sha = [System.Security.Cryptography.SHA256]::Create()
    $hash = (($sha.ComputeHash($memory.ToArray())) | ForEach-Object { $_.ToString('x2') }) -join ''
    $sha.Dispose()
    $memory.Dispose()
    Write-Output "zipJarSha256=$hash"
    $guide = $zip.Entries | Where-Object { $_.FullName -like "*USER_GUIDE.md" } |
        Select-Object -First 1
    $reader = New-Object IO.StreamReader($guide.Open())
    Write-Output "guideFirstLine=$($reader.ReadLine())"
    $reader.Dispose()
    $runtime = ($zip.Entries | Where-Object { $_.FullName -like "*runtime*" } | Measure-Object).Count
    Write-Output "runtimeEntries=$runtime"
    $total = ($zip.Entries | Measure-Object).Count
    Write-Output "totalEntries=$total"
} finally { $zip.Dispose() }
$manifest = Join-Path $PSScriptRoot "..\r12-rc\MANIFEST.txt"
Get-Content $manifest | Where-Object { $_ -match 'sourceCommit|inputJarSha256|builtAt' } |
    ForEach-Object { Write-Output "manifest: $_" }
