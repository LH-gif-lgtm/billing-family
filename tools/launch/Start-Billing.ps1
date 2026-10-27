param([Parameter(ValueFromRemainingArguments = $true)][string[]]$Modes = @())

# Build/run current source with its resolved runtime dependencies, never old dist jars.
# Check/prepare modes must not initialize AppPaths or open any ledger.
$ErrorActionPreference = 'Stop'
[Console]::OutputEncoding = [Text.UTF8Encoding]::new($false)
try {
    $projectRoot = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..\..'))
    Set-Location -LiteralPath $projectRoot
    foreach ($mode in $Modes) {
        if ($mode -notin @('--check', '--prepare-only', '--source', '--packaged')) {
            throw "Unknown option: $mode"
        }
    }
    if (($Modes -contains '--packaged') -and $Modes.Count -ne 1) {
        throw '--packaged cannot be combined with other options.'
    }
    $portableExe = Join-Path $projectRoot 'dist\Billing\Billing.exe'
    if ($Modes -contains '--packaged') {
        if (-not (Test-Path -LiteralPath $portableExe -PathType Leaf)) { throw 'Portable app not found.' }
        Write-Host 'Starting the existing portable release, NOT the current source version.'
        Start-Process -FilePath $portableExe -WorkingDirectory (Split-Path $portableExe)
        exit 0
    }
    if (-not (Test-Path -LiteralPath 'pom.xml' -PathType Leaf)) { throw 'Source project not found.' }
    $maven = (Get-Command mvn -CommandType Application -ErrorAction Stop | Select-Object -First 1).Source
    $java = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME 'bin\java.exe' }
            else { (Get-Command java -CommandType Application -ErrorAction Stop | Select-Object -First 1).Source }
    if (-not (Test-Path -LiteralPath $java -PathType Leaf)) { throw 'Java not found. JDK 21 is required.' }
    $sourceMode = $Modes -contains '--source'
    if (-not $sourceMode -and -not (Test-Path -LiteralPath $portableExe -PathType Leaf)) {
        throw 'Existing portable app not found. Refusing to silently choose a different ledger. Use --source explicitly for a project-root ledger.'
    }
    Write-Host "Project: $projectRoot"
    Write-Host "Java: $java"
    Write-Host "Maven: $maven"
    if ($sourceMode) {
        Write-Host 'WARNING: --source uses project-root configuration/data, NOT the portable ledger.'
    } else {
        Write-Host 'Using portable configuration/data anchor; config overrides and fallback rules remain unchanged.'
    }
    if ($Modes -contains '--check') { exit 0 }

    # Unique output avoids silently reusing stale classpaths or replacing a running jar.
    $runDir = Join-Path $projectRoot ('target\launch\' + [Guid]::NewGuid().ToString('N'))
    New-Item -ItemType Directory -Path $runDir -Force | Out-Null
    $classpathFile = Join-Path $runDir 'runtime-classpath.txt'
    & $maven -B -q '-DskipTests' package dependency:build-classpath '-DincludeScope=runtime' "-Dmdep.outputFile=$classpathFile"
    if ($LASTEXITCODE -ne 0) { throw 'Build/dependency resolution failed. No old release was started.' }
    $builtJar = Join-Path $projectRoot 'target\billing.jar'
    if (-not (Test-Path -LiteralPath $builtJar -PathType Leaf)) { throw 'Build did not produce billing.jar.' }
    $dependencies = [IO.File]::ReadAllText($classpathFile).Trim()
    if ([string]::IsNullOrWhiteSpace($dependencies)) { throw 'Runtime classpath is empty.' }
    foreach ($entry in $dependencies.Split([IO.Path]::PathSeparator)) {
        if (-not [IO.Path]::IsPathRooted($entry) -or -not (Test-Path -LiteralPath $entry -PathType Leaf)) {
            throw "Invalid runtime dependency: $entry"
        }
    }
    $runtimeJar = Join-Path $runDir 'billing.jar'
    Copy-Item -LiteralPath $builtJar -Destination $runtimeJar
    $javaArgs = @('-Dfile.encoding=UTF-8', '-Duser.language=zh')
    if (-not $sourceMode) { $javaArgs += "-Djpackage.app-path=$portableExe" }
    $javaArgs += @('-cp', ($runtimeJar + [IO.Path]::PathSeparator + $dependencies), 'com.billing.Launcher')
    # Java @argfile handles spaces, non-ASCII paths and Windows command-line length limits.
    $argFile = Join-Path $runDir 'java.args'
    $quotedArgs = $javaArgs | ForEach-Object { '"' + $_.Replace('\', '\\').Replace('"', '\"') + '"' }
    [IO.File]::WriteAllLines($argFile, [string[]]$quotedArgs, [Text.UTF8Encoding]::new($false))
    Write-Host "Runtime arguments: $argFile"
    $hasher = [Security.Cryptography.SHA256]::Create()
    $stream = [IO.File]::OpenRead($runtimeJar)
    try { $jarHash = [BitConverter]::ToString($hasher.ComputeHash($stream)).Replace('-', '') }
    finally { $stream.Dispose(); $hasher.Dispose() }
    Write-Host "Application SHA256: $jarHash"
    if ($Modes -contains '--prepare-only') {
        Write-Host 'Prepared only. No application or ledger was opened; dist was not modified.'
        exit 0
    }
    # Start the app with javaw.exe (windowless console) instead of hiding java.exe:
    # a process started with -WindowStyle Hidden passes SW_HIDE to its FIRST window,
    # which used to leave the JavaFX login window invisible (the 'cannot open' report).
    # javaw.exe has no console to hide, so the app window shows normally.
    $javaw = Join-Path (Split-Path $java) 'javaw.exe'
    $appExe = if (Test-Path -LiteralPath $javaw -PathType Leaf) { $javaw } else { $java }
    $process = Start-Process -FilePath $appExe -ArgumentList ('@"' + $argFile + '"') -WorkingDirectory $projectRoot -PassThru
    Write-Host "Billing process started (PID $($process.Id)). Startup diagnostics: $runDir"
    exit 0
} catch {
    Write-Host "[ERROR] $($_.Exception.Message)" -ForegroundColor Red
    exit 1
}
