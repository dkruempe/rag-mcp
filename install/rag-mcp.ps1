#requires -Version 5.1
<#
.SYNOPSIS
    rag-mcp command line for Windows: start, stop, status, logs, update, backup,
    doctor and uninstall for a native installation created by install.ps1.

.DESCRIPTION
    Mirrors install/rag-mcp. It intentionally has no dependency beyond
    PowerShell 5.1, Java 21 and the Windows inbox tools (icacls, schtasks).

.EXAMPLE
    rag-mcp status

.EXAMPLE
    rag-mcp update --version 0.3.0
#>

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

# Windows PowerShell 5.1 (.NET Framework) does not always negotiate TLS 1.2
# with api.github.com by default.
try {
    [Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12
} catch {
    # PowerShell 7 ignores the legacy setting.
}

$Program = 'rag-mcp'
$TaskName = 'rag-mcp'

function Say([string]$Message) { Write-Output $Message }
function Info([string]$Message) { Write-Output "${Program}: $Message" }
function Warn([string]$Message) { [Console]::Error.WriteLine("${Program}: WARNING: $Message") }
function Die([string]$Message) { [Console]::Error.WriteLine("${Program}: ERROR: $Message"); exit 1 }

function Show-Usage {
    Write-Output @'
Usage: rag-mcp <command> [options]

Commands:
  start                 Start the service (logon task or a background process)
  stop                  Stop the service
  restart               Restart the service
  status                Show service, health and version; exit 0 only when healthy
  logs [-f]             Show the application log (200 lines, -f follows)
  doctor                Check Java, paths, configuration, service and health
  backup [DIR]          Create a full backup (database + raw originals)
  update [--version V]  Install a newer release; keeps data and configuration
  uninstall [--purge]   Remove the program; data and configuration stay by default
  config                Show paths; config path|token|edit
  version               Print the installed version
  connect               Print MCP client snippets
  ingest [--full]       Run ingestion once (stops a running service first)
  init                  Initialise data/config if they are missing
  help                  Show this help

Environment:
  RAG_MCP_CONFIG_DIR    Overrides the configuration directory
  RAG_MCP_VERSION       Update target (same as update --version)
  RAG_MCP_BASE_URL      Alternative release base (https:// or file://)
  JAVA_HOME             Java 21 runtime to use
  JAVA_OPTS             Extra JVM options
'@
}

function Read-EnvironmentFile([string]$Path) {
    $map = @{}
    foreach ($line in (Get-Content -LiteralPath $Path -ErrorAction Stop -Encoding UTF8)) {
        if ($line -match '^\s*([A-Za-z_][A-Za-z0-9_]*)=(.*)$') {
            $key = $Matches[1]
            $value = $Matches[2]
            if ($value.Length -ge 2 -and $value.StartsWith("'") -and $value.EndsWith("'")) {
                $value = $value.Substring(1, $value.Length - 2).Replace("'\''", "'")
            }
            $map[$key] = $value
        }
    }
    return $map
}

function Get-Value($Map, [string]$Key, [string]$Default) {
    if ($Map.ContainsKey($Key) -and $Map[$Key]) { return $Map[$Key] }
    return $Default
}

function Find-ConfigDir {
    if ($env:RAG_MCP_CONFIG_DIR) {
        if (Test-Path -LiteralPath (Join-Path $env:RAG_MCP_CONFIG_DIR 'install.env')) {
            return $env:RAG_MCP_CONFIG_DIR
        }
    }
    $candidates = @()
    if ($PSScriptRoot) {
        $pointer = Join-Path $PSScriptRoot 'rag-mcp.env'
        if (Test-Path -LiteralPath $pointer) {
            $line = Get-Content -LiteralPath $pointer -Raw -Encoding UTF8
            if ($line -match "RAG_MCP_CONFIG_DIR='(.*)'") {
                $value = $Matches[1].Replace("'\''", "'")
                if (Test-Path -LiteralPath (Join-Path $value 'install.env')) { return $value }
            }
        }
        $candidates += (Join-Path $PSScriptRoot 'install.env')
        $candidates += (Join-Path (Split-Path -Parent $PSScriptRoot) 'install.env')
        $candidates += (Join-Path (Split-Path -Parent (Split-Path -Parent (Split-Path -Parent $PSScriptRoot))) 'install.env')
    }
    $roaming = [Environment]::GetFolderPath('ApplicationData')
    if ($roaming) { $candidates += (Join-Path $roaming 'rag-mcp\install.env') }
    if ($env:ProgramData) { $candidates += (Join-Path $env:ProgramData 'rag-mcp\install.env') }
    foreach ($candidate in $candidates) {
        if ($candidate -and (Test-Path -LiteralPath $candidate)) {
            return (Split-Path -Parent $candidate)
        }
    }
    return $null
}

$ConfigDir = Find-ConfigDir
if (-not $ConfigDir) {
    Die "no installation found (looked for %APPDATA%\rag-mcp and the launcher directory); run install/install.ps1 first"
}
$InstallEnv = Join-Path $ConfigDir 'install.env'
if (-not (Test-Path -LiteralPath $InstallEnv)) {
    Die "missing $InstallEnv; repair the installation or reinstall"
}
$Config = Read-EnvironmentFile $InstallEnv

$AppRoot = Get-Value $Config 'RAG_MCP_APP_ROOT' ''
$DataDir = Get-Value $Config 'RAG_MCP_DATA_DIR' ''
$LogDir = Get-Value $Config 'RAG_MCP_LOG_DIR' ''
$BindHost = Get-Value $Config 'RAG_MCP_HOST' '127.0.0.1'
$Port = [int](Get-Value $Config 'RAG_MCP_PORT' '8080')
$Version = Get-Value $Config 'RAG_MCP_VERSION' 'unknown'
$Repo = Get-Value $Config 'RAG_MCP_REPO' 'dkruempe/rag-mcp'
$RequestedVersion = if ($env:RAG_MCP_VERSION) { $env:RAG_MCP_VERSION } else { '' }
if (-not $AppRoot) { Die 'install.env has no RAG_MCP_APP_ROOT' }
if (-not $DataDir) { Die 'install.env has no RAG_MCP_DATA_DIR' }
if (-not $LogDir) { Die 'install.env has no RAG_MCP_LOG_DIR' }

$TokenFile = Join-Path $ConfigDir 'mcp-token'
$ConfigFile = Join-Path $ConfigDir 'application.yml'
$RunDir = Join-Path $DataDir 'run'
$PidFile = Join-Path $RunDir 'rag-mcp.pid'
$LogFile = if ($env:KB_LOG_FILE) { $env:KB_LOG_FILE } else { Join-Path $LogDir 'kb.log' }
if (-not $env:KB_LOG_FILE) { $env:KB_LOG_FILE = $LogFile }
if (-not $env:KB_MCP_TOKEN -and (Test-Path -LiteralPath $TokenFile)) {
    $env:KB_MCP_TOKEN = (Get-Content -LiteralPath $TokenFile -Raw).Trim()
}

$script:ExitCode = 0
$script:JarExitCode = 0

function Get-JarPath {
    $currentFile = Join-Path $AppRoot 'current.txt'
    if (Test-Path -LiteralPath $currentFile) {
        $current = (Get-Content -LiteralPath $currentFile -Raw -Encoding UTF8).Trim()
        if ($current) {
            $candidate = Join-Path $AppRoot (Join-Path $current 'kb.jar')
            if (Test-Path -LiteralPath $candidate) { return $candidate }
        }
    }
    $fallback = Join-Path $AppRoot 'current\kb.jar'
    if (Test-Path -LiteralPath $fallback) { return $fallback }
    return (Join-Path $AppRoot 'current\kb.jar')
}

function Get-CurrentVersion {
    $currentFile = Join-Path $AppRoot 'current.txt'
    if (-not (Test-Path -LiteralPath $currentFile)) { return '' }
    return (Get-Content -LiteralPath $currentFile -Raw -Encoding UTF8).Trim()
}

function Find-Java {
    if ($env:JAVA_HOME) {
        $candidate = Join-Path $env:JAVA_HOME 'bin\java.exe'
        if (Test-Path -LiteralPath $candidate) { return $candidate }
    }
    $command = Get-Command java.exe -CommandType Application -ErrorAction SilentlyContinue
    if ($command) { return $command.Source }
    return $null
}

function Get-JavaMajor([string]$Java) {
    # Windows PowerShell 5.1 turns redirected native stderr into a terminating
    # error under $ErrorActionPreference=Stop; java -version writes to stderr.
    $previous = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    try {
        $text = (& $Java -version 2>&1 | Out-String)
    } catch {
        return 0
    } finally {
        $ErrorActionPreference = $previous
    }
    if ($text -match 'version "(\d+)(?:\.(\d+))?') {
        $major = [int]$Matches[1]
        if ($major -eq 1 -and $Matches[2]) { $major = [int]$Matches[2] }
        return $major
    }
    return 0
}

function Require-Java {
    $java = Find-Java
    if (-not $java) { Die "java not found; install a Java 21 runtime (see 'rag-mcp doctor')" }
    $major = Get-JavaMajor $java
    if ($major -lt 21) {
        Die "Java 21 or newer is required (found major $major); install a newer runtime"
    }
    return $java
}

function Get-JavaOptions {
    if ($env:JAVA_OPTS) {
        return @($env:JAVA_OPTS -split '\s+' | Where-Object { $_ })
    }
    return @('-Xms256m', '-Xmx2g')
}

function Get-JarArguments {
    $configPath = ($ConfigFile -replace '\\', '/')
    return @(
        "-XX:ErrorFile=$LogDir\hs_err_pid%p.log"
        '-XX:+HeapDumpOnOutOfMemoryError'
        "-XX:HeapDumpPath=$LogDir"
        '-jar'
        (Get-JarPath)
        "--kb.home=$DataDir"
        "--spring.config.additional-location=optional:file:$configPath"
    )
}

function Invoke-Jar {
    param(
        [string[]]$ExtraArgs = @(),
        [switch]$Capture
    )
    $java = Require-Java
    $all = @(Get-JavaOptions) + @(Get-JarArguments) + $ExtraArgs
    if ($Capture) {
        # See Get-JavaMajor: 5.1 needs Continue while native stderr is merged.
        $previous = $ErrorActionPreference
        $ErrorActionPreference = 'Continue'
        try {
            $output = & $java @all 2>&1 | ForEach-Object {
                if ($_ -is [System.Management.Automation.ErrorRecord]) { $_.Exception.Message } else { "$_" }
            }
            $code = $LASTEXITCODE
        } finally {
            $ErrorActionPreference = $previous
        }
        return [pscustomobject]@{ Output = @($output); ExitCode = $code }
    }
    & $java @all
    $script:JarExitCode = $LASTEXITCODE
}

function Quote-NativeArgument([string]$Value) {
    if ($Value -notmatch '[\s"]') { return $Value }
    $escaped = $Value -replace '"', '\"'
    if ($escaped.EndsWith('\')) { $escaped = $escaped + '\' }
    return '"' + $escaped + '"'
}

function Test-PidActive {
    if (-not (Test-Path -LiteralPath $PidFile)) { return $false }
    $text = (Get-Content -LiteralPath $PidFile -Raw).Trim()
    if ($text -notmatch '^\d+$') { return $false }
    return [bool](Get-Process -Id ([int]$text) -ErrorAction SilentlyContinue)
}

function Get-RunningPid {
    if (-not (Test-Path -LiteralPath $PidFile)) { return '' }
    return (Get-Content -LiteralPath $PidFile -Raw).Trim()
}

function Test-ServiceTask {
    try {
        return [bool](Get-ScheduledTask -TaskName $TaskName -ErrorAction Stop)
    } catch {
        return $false
    }
}

function Get-ServiceTaskState {
    try {
        $task = Get-ScheduledTask -TaskName $TaskName -ErrorAction Stop
        return $task.State.ToString()
    } catch {
        return 'Unknown'
    }
}

function Start-ServiceTask {
    try {
        Start-ScheduledTask -TaskName $TaskName -ErrorAction Stop
    } catch {
        $previous = $ErrorActionPreference
        $ErrorActionPreference = 'Continue'
        try {
            $null = & schtasks.exe /Run /TN $TaskName 2>&1
        } finally {
            $ErrorActionPreference = $previous
        }
        if ($LASTEXITCODE -ne 0) { Die "could not start the task '$TaskName'" }
    }
}

function Stop-ServiceTask {
    try {
        Stop-ScheduledTask -TaskName $TaskName -ErrorAction Stop
    } catch {
        $previous = $ErrorActionPreference
        $ErrorActionPreference = 'Continue'
        try {
            $null = & schtasks.exe /End /TN $TaskName 2>&1
        } finally {
            $ErrorActionPreference = $previous
        }
    }
}

function Get-HealthUrl {
    return "http://${BindHost}:$Port/actuator/health"
}

function Test-Healthy {
    try {
        $response = Invoke-WebRequest -Uri (Get-HealthUrl) -UseBasicParsing -TimeoutSec 3
        return ($response.StatusCode -eq 200)
    } catch {
        return $false
    }
}

function Wait-Healthy([int]$Tries) {
    for ($i = 0; $i -lt $Tries; $i++) {
        if (Test-Healthy) { return $true }
        Start-Sleep -Seconds 1
    }
    return $false
}

function Start-Background {
    $java = Require-Java
    New-Item -ItemType Directory -Force -Path $RunDir, $LogDir | Out-Null
    Info "starting in the background (log: $LogFile)"
    $all = @(Get-JavaOptions) + @(Get-JarArguments) + @('--kb.mode=serve')
    $quoted = ($all | ForEach-Object { Quote-NativeArgument $_ }) -join ' '
    # cmd.exe performs the redirection. ProcessStartInfo inherits the caller's
    # environment (including KB_MCP_TOKEN) but no redirected stdout/stderr
    # handles, so this launcher can exit immediately and a nested start cannot
    # be held open by the JVM.
    $consoleLog = Join-Path $LogDir 'console.log'
    $consoleError = Join-Path $LogDir 'console-error.log'
    $commandLine = '/c ""' + $java + '" ' + $quoted + ' >> "' + $consoleLog + '" 2>> "' + $consoleError + '""'
    $startInfo = New-Object System.Diagnostics.ProcessStartInfo
    $startInfo.FileName = "$env:ComSpec"
    $startInfo.Arguments = $commandLine
    $startInfo.UseShellExecute = $false
    $startInfo.CreateNoWindow = $true
    $startInfo.WorkingDirectory = $DataDir
    try {
        $process = [System.Diagnostics.Process]::Start($startInfo)
    } catch {
        Die "could not start the background process ($($_.Exception.Message))"
    }
    [IO.File]::WriteAllText($PidFile, ([string]$process.Id) + "`r`n")
}

function Cmd-Start {
    New-Item -ItemType Directory -Force -Path $DataDir, $LogDir | Out-Null
    if (Test-ServiceTask) {
        if ((Get-ServiceTaskState) -eq 'Running') { Info 'already running'; $script:ExitCode = 0; return }
        Start-ServiceTask
    } elseif (Test-PidActive) {
        Info "already running (pid $(Get-RunningPid))"
        $script:ExitCode = 0
        return
    } else {
        Start-Background
    }
    if (Wait-Healthy 90) {
        Info "ready at http://${BindHost}:$Port/"
        $script:ExitCode = 0
        return
    }
    Warn 'service did not become healthy within 90 s'
    Warn "inspect: rag-mcp logs -f   (and $LogDir\console.log)"
    $script:ExitCode = 1
}

function Stop-RecordedProcess {
    if (-not (Test-PidActive)) {
        Remove-Item -LiteralPath $PidFile -Force -ErrorAction SilentlyContinue
        return $false
    }
    $processId = [int](Get-RunningPid)
    # /T also covers a leftover child when the service was started by a task.
    $previous = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    try {
        $null = & taskkill.exe /PID $processId /T /F 2>&1
    } finally {
        $ErrorActionPreference = $previous
    }
    $i = 0
    while ((Get-Process -Id $processId -ErrorAction SilentlyContinue) -and $i -lt 30) {
        $i++
        Start-Sleep -Seconds 1
    }
    if (Get-Process -Id $processId -ErrorAction SilentlyContinue) {
        Warn "process $processId did not stop within 30 s"
        Stop-Process -Id $processId -Force -ErrorAction SilentlyContinue
    }
    Remove-Item -LiteralPath $PidFile -Force -ErrorAction SilentlyContinue
    return $true
}

function Cmd-Stop {
    $stopped = Stop-RecordedProcess
    if (Test-ServiceTask) {
        Stop-ServiceTask
        $stopped = $true
    }
    if ($stopped) {
        Info 'stopped'
    } else {
        Info 'not running'
    }
    $script:ExitCode = 0
}

function Cmd-Restart {
    Cmd-Stop
    Cmd-Start
}

function Cmd-Status {
    $rc = 0
    Say "version: $Version"
    Say "app:     $AppRoot"
    Say "config:  $ConfigDir"
    Say "data:    $DataDir"
    Say "logs:    $LogDir"
    if (Test-ServiceTask) {
        if ((Get-ServiceTaskState) -eq 'Running') {
            Say 'service: active'
        } else {
            Say 'service: inactive'
            $rc = 1
        }
    } elseif (Test-PidActive) {
        Say "process: running (pid $(Get-RunningPid))"
    } else {
        Say 'process: stopped'
        $rc = 1
    }
    if (Test-Healthy) {
        Say "health:  UP ($(Get-HealthUrl))"
    } else {
        Say "health:  unreachable ($(Get-HealthUrl))"
        $rc = 1
    }
    $script:ExitCode = $rc
}

function Cmd-Logs([string[]]$Options) {
    $follow = $false
    foreach ($option in $Options) {
        switch ($option) {
            '-f' { $follow = $true }
            '--follow' { $follow = $true }
            default { Die "unknown logs option: $option" }
        }
    }
    if (-not (Test-Path -LiteralPath $LogFile)) {
        Die "no log file at $LogFile"
    }
    if ($follow) {
        Get-Content -LiteralPath $LogFile -Tail 200 -Wait
    } else {
        Get-Content -LiteralPath $LogFile -Tail 200
    }
}

function Test-PathWritable([string]$Path) {
    try {
        $probe = Join-Path $Path ('.write-probe-' + [guid]::NewGuid().ToString('N'))
        [IO.File]::WriteAllText($probe, 'x')
        Remove-Item -LiteralPath $probe -Force
        return $true
    } catch {
        return $false
    }
}

function Cmd-Doctor {
    $rc = 0
    Say 'rag-mcp doctor'
    $java = Find-Java
    if ($java) {
        $major = Get-JavaMajor $java
        Say "  java:      major $major ($java)"
    } else {
        Say '  java:      MISSING'
        $rc = 1
    }
    $jar = Get-JarPath
    if (Test-Path -LiteralPath $jar) {
        Say "  jar:       $jar"
    } else {
        Say "  jar:       MISSING ($jar)"
        $rc = 1
    }
    if (Test-Path -LiteralPath $ConfigFile) {
        Say "  config:    $ConfigFile"
    } else {
        Say '  config:    missing (defaults apply)'
    }
    if ((Test-Path -LiteralPath $DataDir) -and (Test-PathWritable $DataDir)) {
        Say "  data:      writable ($DataDir)"
    } else {
        Say "  data:      NOT WRITABLE ($DataDir)"
        $rc = 1
    }
    if ((Test-Path -LiteralPath $LogDir) -and (Test-PathWritable $LogDir)) {
        Say "  logs:      writable ($LogDir)"
    } else {
        Say "  logs:      NOT WRITABLE ($LogDir)"
        $rc = 1
    }
    if (Test-Path -LiteralPath $TokenFile) {
        Say "  mcp token: present ($TokenFile)"
    } else {
        Say '  mcp token: absent (loopback only)'
    }
    if (Test-ServiceTask) {
        Say '  service:   installed'
    } else {
        Say '  service:   not installed (background start is used)'
    }
    $active = ((Test-ServiceTask) -and (Get-ServiceTaskState) -eq 'Running') -or (Test-PidActive)
    if ($active) {
        Say '  state:     active'
        if (Test-Healthy) {
            Say '  health:    UP'
        } else {
            Say '  health:    unreachable'
            $rc = 1
        }
        Say '  database:  skipped (serve holds the instance lock)'
    } else {
        Say '  state:     stopped'
        if ($java -and (Test-Path -LiteralPath $jar)) {
            Say '  database:'
            $result = Invoke-Jar -ExtraArgs @('--kb.mode=doctor') -Capture
            foreach ($line in $result.Output) { Say "    $line" }
            if ($result.ExitCode -ne 0) { $rc = 1 }
        }
    }
    $script:ExitCode = $rc
}

function Cmd-Backup([string[]]$Options) {
    $target = ''
    if ($Options.Count -ge 1 -and $Options[0]) { $target = $Options[0] }
    $null = Require-Java
    $wasRunning = ((Test-ServiceTask) -and (Get-ServiceTaskState) -eq 'Running') -or (Test-PidActive)
    if ($wasRunning) { Cmd-Stop }
    $jarArgs = @('--kb.mode=backup')
    if ($target) { $jarArgs += "--kb.backup-dir=$target" }
    Invoke-Jar -ExtraArgs $jarArgs
    $rc = $script:JarExitCode
    if ($wasRunning) {
        Cmd-Start
        if ($script:ExitCode -ne 0) {
            Warn "the service did not start after the backup; check 'rag-mcp logs'"
            $rc = 1
        }
    }
    $script:ExitCode = $rc
}

function Get-Sha256([string]$Path) {
    return (Get-FileHash -LiteralPath $Path -Algorithm SHA256).Hash.ToLowerInvariant()
}

function Assert-Checksum([string]$Path, [string]$Expected) {
    $actual = Get-Sha256 $Path
    if ($actual -ne $Expected.ToLowerInvariant()) {
        Die "SHA-256 mismatch for $Path (expected $Expected, got $actual)"
    }
}

function Get-ReleaseBaseUrl([string]$TargetVersion) {
    $base = if ($env:RAG_MCP_BASE_URL) {
        $env:RAG_MCP_BASE_URL.TrimEnd('/')
    } else {
        "https://github.com/$Repo/releases/download/v$TargetVersion"
    }
    if ($base -notlike 'https://*' -and $base -notlike 'file://*') {
        Die "refusing release base '$base': use https:// or file:// (pin RAG_MCP_SHA256 for mirrors)"
    }
    return $base
}

function Test-ReleaseAsset([string]$TargetVersion) {
    $url = "$(Get-ReleaseBaseUrl $TargetVersion)/kb-$TargetVersion.zip"
    if ($url -like 'file://*') { return (Test-Path -LiteralPath ([Uri]$url).LocalPath) }
    try {
        $response = Invoke-WebRequest -Uri $url -Method Head -UseBasicParsing -TimeoutSec 15
        return ($response.StatusCode -ge 200 -and $response.StatusCode -lt 400)
    } catch {
        return $false
    }
}

function Resolve-LatestVersion {
    if ($RequestedVersion) { return ($RequestedVersion -replace '^v', '') }
    $url = "https://api.github.com/repos/$Repo/releases?per_page=30"
    try {
        $releases = Invoke-RestMethod -Uri $url -UseBasicParsing -TimeoutSec 30 `
            -Headers @{ 'User-Agent' = 'rag-mcp'; 'Accept' = 'application/vnd.github+json' }
    } catch {
        Die "cannot resolve releases from $url ($($_.Exception.Message))"
    }
    foreach ($release in @($releases)) {
        $tag = [string]$release.tag_name
        if (-not $tag) { continue }
        $tag = $tag -replace '^v', ''
        if ($tag -notmatch '^\d+\.\d+\.\d+$') { continue }
        if (Test-ReleaseAsset $tag) { return $tag }
    }
    Die 'no published release contains kb-<version>.zip'
}

function Get-RemoteFile([string]$Url, [string]$Target) {
    if ($Url -like 'file://*') {
        Copy-Item -LiteralPath ([Uri]$Url).LocalPath -Destination $Target -Force
        return
    }
    Invoke-WebRequest -Uri $Url -OutFile $Target -UseBasicParsing -TimeoutSec 120 | Out-Null
}

function Expand-Release([string]$Archive, [string]$Work, [string]$TargetVersion) {
    Add-Type -AssemblyName System.IO.Compression
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $zip = $null
    $totalBytes = 0L
    $entries = 0
    try {
        $zip = [IO.Compression.ZipFile]::OpenRead($Archive)
        foreach ($entry in $zip.Entries) {
            $entries++
            $totalBytes += $entry.Length
            if ($entries -gt 10000 -or $totalBytes -gt 2GB) {
                Die 'release archive is implausibly large'
            }
            $name = $entry.FullName.Replace('\', '/')
            if ($name.StartsWith('/') -or $name -match '^[A-Za-z]:') {
                Die 'release archive contains an absolute path'
            }
            foreach ($segment in $name.Split('/')) {
                if ($segment -eq '') { continue }
                $trimmed = $segment.TrimEnd('.', ' ')
                if ($trimmed -eq '' -or $trimmed -eq '.' -or $trimmed -eq '..' -or $segment.Contains(':')) {
                    Die 'release archive contains an unsafe path'
                }
                if ($trimmed -match '^(CON|PRN|AUX|NUL|COM[1-9]|LPT[1-9])$') {
                    Die 'release archive contains a reserved device name'
                }
            }
            $mode = ($entry.ExternalAttributes -shr 16) -band 0xFFFF
            if (($mode -band 0xF000) -eq 0xA000) {
                Die 'release archive contains symbolic links'
            }
        }
    } finally {
        if ($zip) { $zip.Dispose() }
    }
    $extract = Join-Path $Work 'extract'
    New-Item -ItemType Directory -Force -Path $extract | Out-Null
    Expand-Archive -LiteralPath $Archive -DestinationPath $extract -Force
    $prefix = [IO.Path]::GetFullPath($extract) + [IO.Path]::DirectorySeparatorChar
    foreach ($item in (Get-ChildItem -LiteralPath $extract -Recurse -Force)) {
        $full = [IO.Path]::GetFullPath($item.FullName)
        if (-not $full.StartsWith($prefix, [StringComparison]::OrdinalIgnoreCase)) {
            Die "release archive escaped the extraction directory: $full"
        }
        if (($item.Attributes -band [IO.FileAttributes]::ReparsePoint) -ne 0) {
            Die 'release archive contains symbolic links'
        }
    }
    $root = Join-Path $extract "kb-$TargetVersion"
    if (-not (Test-Path -LiteralPath (Join-Path $root 'bin\rag-mcp.ps1'))) {
        Die 'release archive has no bin/rag-mcp.ps1'
    }
    if (-not (Test-Path -LiteralPath (Join-Path $root 'kb.jar'))) {
        Die 'release archive has no kb.jar'
    }
    return $root
}

function Write-EnvValue([string]$Value) {
    return "'" + ($Value -replace "'", "'\''") + "'"
}

function Write-ConfigEnv([string]$TargetVersion) {
    $content = @(
        "RAG_MCP_VERSION=$(Write-EnvValue $TargetVersion)"
        "RAG_MCP_APP_ROOT=$(Write-EnvValue $AppRoot)"
        "RAG_MCP_DATA_DIR=$(Write-EnvValue $DataDir)"
        "RAG_MCP_LOG_DIR=$(Write-EnvValue $LogDir)"
        "RAG_MCP_CONFIG_DIR=$(Write-EnvValue $ConfigDir)"
        "RAG_MCP_HOST=$(Write-EnvValue $BindHost)"
        "RAG_MCP_PORT=$(Write-EnvValue ([string]$Port))"
        "RAG_MCP_SYSTEM='false'"
        "RAG_MCP_REPO=$(Write-EnvValue $Repo)"
    ) -join "`r`n"
    $utf8 = New-Object -TypeName System.Text.UTF8Encoding -ArgumentList $false
    [IO.File]::WriteAllText($InstallEnv, $content + "`r`n", $utf8)
    [IO.File]::WriteAllText((Join-Path $AppRoot 'install.env'), $content + "`r`n", $utf8)
}

function Move-ItemWithRetry([string]$Source, [string]$Destination) {
    for ($attempt = 1; $attempt -le 5; $attempt++) {
        try {
            Move-Item -LiteralPath $Source -Destination $Destination -ErrorAction Stop
            return
        } catch {
            if ($attempt -eq 5) { throw }
            # Antivirus and the just-stopped JVM can hold a file briefly.
            Start-Sleep -Milliseconds 500
        }
    }
}

function Install-Version([string]$Extracted, [string]$TargetVersion) {
    $versions = Join-Path $AppRoot 'versions'
    New-Item -ItemType Directory -Force -Path $versions | Out-Null
    $target = Join-Path $versions $TargetVersion
    if (Test-Path -LiteralPath $target) {
        $keep = Join-Path $versions (".$TargetVersion.old." + [guid]::NewGuid().ToString('N'))
        Move-ItemWithRetry $target $keep
        try {
            Move-ItemWithRetry $Extracted $target
        } catch {
            Move-ItemWithRetry $keep $target
            Die "cannot install version $TargetVersion"
        }
        Remove-Item -LiteralPath $keep -Recurse -Force -ErrorAction SilentlyContinue
    } else {
        Move-ItemWithRetry $Extracted $target
    }
    return $target
}

function Set-CurrentVersion([string]$TargetVersion) {
    $utf8 = New-Object -TypeName System.Text.UTF8Encoding -ArgumentList $false
    [IO.File]::WriteAllText((Join-Path $AppRoot 'current.txt'), "versions\$TargetVersion`r`n", $utf8)
}

function Sync-Launcher([string]$TargetVersion) {
    if (-not $PSScriptRoot) { return }
    $versionsRoot = Join-Path $AppRoot 'versions'
    if ($PSScriptRoot.StartsWith($versionsRoot, [StringComparison]::OrdinalIgnoreCase)) { return }
    $source = Join-Path $AppRoot "versions\$TargetVersion\bin"
    $utf8 = New-Object -TypeName System.Text.UTF8Encoding -ArgumentList $false
    foreach ($name in @('rag-mcp.ps1', 'rag-mcp.cmd')) {
        $from = Join-Path $source $name
        if (Test-Path -LiteralPath $from) {
            Copy-Item -LiteralPath $from -Destination (Join-Path $PSScriptRoot $name) -Force
        }
    }
    # The release is built on Linux, so the shipped .cmd may be LF-only. cmd.exe
    # wants CRLF; normalise the installed copy.
    $cmdPath = Join-Path $PSScriptRoot 'rag-mcp.cmd'
    if (Test-Path -LiteralPath $cmdPath) {
        $cmdText = (Get-Content -LiteralPath $cmdPath -Raw) -replace "`r?`n", "`r`n"
        [IO.File]::WriteAllText($cmdPath, $cmdText, $utf8)
    }
    [IO.File]::WriteAllText((Join-Path $PSScriptRoot 'rag-mcp.env'),
        "RAG_MCP_CONFIG_DIR=$(Write-EnvValue $ConfigDir)`r`n", $utf8)
}

function Remove-UserPathEntry([string]$Path) {
    $current = [Environment]::GetEnvironmentVariable('Path', 'User')
    if (-not $current) { return }
    $parts = @($current.Split(';') | Where-Object { $_ -and $_ -ne $Path })
    $updated = $parts -join ';'
    if ($updated -ne $current) {
        [Environment]::SetEnvironmentVariable('Path', $updated, 'User')
        Info "removed $Path from the user PATH"
    }
}

function Restore-Version([string]$Previous, [bool]$WasRunning) {
    if ($Previous) {
        $previousVersion = $Previous -replace '^versions\\', ''
        Set-CurrentVersion $previousVersion
        Write-ConfigEnv $previousVersion
        Sync-Launcher $previousVersion
    }
    if ($WasRunning) { Cmd-Start }
}

function Cmd-Update([string[]]$Options) {
    $target = ''
    $startAfter = $true
    $force = $false
    $i = 0
    while ($i -lt $Options.Count) {
        switch -Regex ($Options[$i]) {
            '^--version$' {
                if ($i + 1 -ge $Options.Count) { Die '--version needs a value' }
                $target = $Options[$i + 1]
                $i += 2
            }
            '^--version=(.+)$' { $target = $Matches[1]; $i++ }
            '^--no-start$' { $startAfter = $false; $i++ }
            '^--force$' { $force = $true; $i++ }
            default { Die "unknown update option: $($Options[$i])" }
        }
    }
    if (-not $target) { $target = Resolve-LatestVersion }
    $target = $target -replace '^v', ''
    if ($target -notmatch '^\d+\.\d+\.\d+$') {
        Die "invalid version '$target' (expected X.Y.Z)"
    }
    if ($target -eq $Version -and -not $force) {
        Info "already at version $target (use --force to reinstall)"
        $script:ExitCode = 0
        return
    }
    $null = Require-Java
    $work = Join-Path ([IO.Path]::GetTempPath()) ("rag-mcp-update-" + [guid]::NewGuid().ToString('N'))
    New-Item -ItemType Directory -Force -Path $work | Out-Null
    $wasRunning = ((Test-ServiceTask) -and (Get-ServiceTaskState) -eq 'Running') -or (Test-PidActive)
    if ($wasRunning) { Cmd-Stop }
    try {
        $backupDir = Join-Path $DataDir ("backup\pre-update-" + (Get-Date).ToUniversalTime().ToString('yyyy-MM-ddTHHmmssZ'))
        Info "backing up the current installation to $backupDir"
        Invoke-Jar -ExtraArgs @('--kb.mode=backup', "--kb.backup-dir=$backupDir")
        if ($script:JarExitCode -ne 0) {
            Die 'pre-update backup failed; nothing was changed'
        }

        $base = Get-ReleaseBaseUrl $target
        $archive = Join-Path $work "kb-$target.zip"
        Info "downloading $base/kb-$target.zip"
        try {
            Get-RemoteFile "$base/kb-$target.zip" $archive
            Get-RemoteFile "$base/kb-$target.zip.sha256" (Join-Path $work 'release.sha256')
        } catch {
            Die "download failed: $base/kb-$target.zip"
        }
        $line = (Get-Content -LiteralPath (Join-Path $work 'release.sha256') -Raw).Trim()
        Assert-Checksum $archive ($line -split '\s+')[0]
        if ($env:RAG_MCP_SHA256) { Assert-Checksum $archive $env:RAG_MCP_SHA256 }

        $extracted = Expand-Release $archive $work $target
        $previous = Get-CurrentVersion
        $null = Install-Version $extracted $target
        Set-CurrentVersion $target
        Write-ConfigEnv $target
        Sync-Launcher $target

        $result = Invoke-Jar -ExtraArgs @('--kb.mode=doctor') -Capture
        if ($result.ExitCode -ne 0) {
            Warn 'the new version failed its doctor check:'
            foreach ($line in $result.Output) { [Console]::Error.WriteLine("  $line") }
            Restore-Version $previous $wasRunning
            Die "update rolled back; backup stays at $backupDir"
        }
        Info 'new version passed the doctor check'

        if ($startAfter -and ($wasRunning -or (Test-ServiceTask))) {
            Cmd-Start
            if ($script:ExitCode -ne 0) {
                Warn 'the new version did not become healthy; rolling back'
                Restore-Version $previous $wasRunning
                Die "update rolled back; backup stays at $backupDir"
            }
        }
        Info "updated to $target"
        Info "backup: $backupDir"
        $script:ExitCode = 0
    } finally {
        Remove-Item -LiteralPath $work -Recurse -Force -ErrorAction SilentlyContinue
    }
}

function Test-PathIsInside([string]$Candidate) {
    return $Candidate.StartsWith($AppRoot + '\', [StringComparison]::OrdinalIgnoreCase)
}

function Cmd-Uninstall([string[]]$Options) {
    $purge = $false
    $assumeYes = $false
    foreach ($option in $Options) {
        switch ($option) {
            '--purge' { $purge = $true }
            '--yes' { $assumeYes = $true }
            '-y' { $assumeYes = $true }
            default { Die "unknown uninstall option: $option" }
        }
    }
    foreach ($path in @($DataDir, $ConfigDir, $LogDir, $AppRoot)) {
        if (-not $path -or $path -match '^[A-Za-z]:\\?$') {
            Die 'refusing to uninstall with an unsafe data/config/log path'
        }
    }
    if ($purge -and -not $assumeYes) {
        Say "This deletes ALL data: $DataDir and $ConfigDir."
        $answer = Read-Host 'Type DELETE to continue'
        if ($answer -ne 'DELETE') { Die 'purge cancelled; program and data kept' }
    }
    Cmd-Stop
    if (Test-ServiceTask) {
        try {
            Unregister-ScheduledTask -TaskName $TaskName -Confirm:$false -ErrorAction Stop
        } catch {
            $previous = $ErrorActionPreference
            $ErrorActionPreference = 'Continue'
            try {
                $null = & schtasks.exe /Delete /TN $TaskName /F 2>&1
            } finally {
                $ErrorActionPreference = $previous
            }
        }
        Info "removed the task '$TaskName'"
    }
    Remove-Item -LiteralPath (Join-Path $AppRoot 'versions') -Recurse -Force -ErrorAction SilentlyContinue
    Remove-Item -LiteralPath (Join-Path $AppRoot 'bin') -Recurse -Force -ErrorAction SilentlyContinue
    Remove-Item -LiteralPath (Join-Path $AppRoot 'share') -Recurse -Force -ErrorAction SilentlyContinue
    foreach ($file in @('current.txt', 'install.env', 'kb.jar')) {
        Remove-Item -LiteralPath (Join-Path $AppRoot $file) -Force -ErrorAction SilentlyContinue
    }
    if ($PSScriptRoot) {
        Remove-UserPathEntry $PSScriptRoot
        foreach ($name in @('rag-mcp.cmd', 'rag-mcp.ps1', 'rag-mcp.env')) {
            Remove-Item -LiteralPath (Join-Path $PSScriptRoot $name) -Force -ErrorAction SilentlyContinue
        }
    }
    if (-not (Test-PathIsInside $DataDir) -and -not (Test-PathIsInside $ConfigDir) -and -not (Test-PathIsInside $LogDir)) {
        Remove-Item -LiteralPath $AppRoot -Force -ErrorAction SilentlyContinue
    }
    Info 'program removed'
    if ($purge) {
        foreach ($path in @($DataDir, $ConfigDir, $LogDir)) {
            Remove-Item -LiteralPath $path -Recurse -Force -ErrorAction SilentlyContinue
        }
        Info 'data, configuration and logs removed'
    } else {
        Info "data kept:   $DataDir"
        Info "config kept: $ConfigDir"
        Info "logs kept:   $LogDir"
        Info 're-run with --purge --yes to delete them'
    }
    $script:ExitCode = 0
}

function Cmd-Config([string[]]$Options) {
    $sub = if ($Options.Count -ge 1 -and $Options[0]) { $Options[0] } else { 'show' }
    switch ($sub) {
        'show' {
            Say "app:    $AppRoot"
            Say "config: $ConfigFile"
            Say "data:   $DataDir"
            Say "logs:   $LogDir"
            Say "mcp:    http://${BindHost}:$Port/mcp"
            if (Test-Path -LiteralPath $TokenFile) { Say "token:  set ($TokenFile)" } else { Say 'token:  not set' }
        }
        'path' { Say $ConfigFile }
        'token' {
            if (-not (Test-Path -LiteralPath $TokenFile)) { Die 'no MCP token configured (loopback only)' }
            Say (Get-Content -LiteralPath $TokenFile -Raw).Trim()
        }
        'edit' {
            if (-not (Test-Path -LiteralPath $ConfigFile)) { Die "no configuration file at $ConfigFile" }
            $editor = if ($env:EDITOR) { $env:EDITOR } else { 'notepad.exe' }
            & $editor $ConfigFile
        }
        default { Die "unknown config command: $sub" }
    }
    $script:ExitCode = 0
}

function Cmd-Version {
    Say "rag-mcp $Version"
    if ((Find-Java) -and (Test-Path -LiteralPath (Get-JarPath))) {
        $result = Invoke-Jar -ExtraArgs @('--kb.mode=version') -Capture
        $jarVersion = ($result.Output | Out-String).Trim()
        if ($jarVersion) { Say "kb $jarVersion" }
    }
}

function Cmd-Connect {
    if (Test-Path -LiteralPath $TokenFile) {
        $env:KB_MCP_TOKEN = (Get-Content -LiteralPath $TokenFile -Raw).Trim()
    }
    Invoke-Jar -ExtraArgs @('--kb.mode=connect', "--kb.mcp.host=$BindHost", "--kb.mcp.port=$Port")
    $script:ExitCode = $script:JarExitCode
}

function Cmd-Ingest([string[]]$Options) {
    $null = Require-Java
    $full = $false
    foreach ($option in $Options) {
        switch ($option) {
            '--full' { $full = $true }
            '--full-rescan' { $full = $true }
            default { Die "unknown ingest option: $option" }
        }
    }
    $wasRunning = ((Test-ServiceTask) -and (Get-ServiceTaskState) -eq 'Running') -or (Test-PidActive)
    if ($wasRunning) { Cmd-Stop }
    $jarArgs = @('--kb.mode=batch')
    if ($full) { $jarArgs += '--kb.full-rescan=true' }
    Invoke-Jar -ExtraArgs $jarArgs
    $rc = $script:JarExitCode
    if ($wasRunning) {
        Cmd-Start
        if ($script:ExitCode -ne 0) { $rc = 1 }
    }
    $script:ExitCode = $rc
}

function Cmd-Init {
    Invoke-Jar -ExtraArgs @('--kb.mode=init', "--kb.mcp.host=$BindHost", "--kb.mcp.port=$Port")
    $script:ExitCode = $script:JarExitCode
}

function Cmd-Serve {
    $java = Require-Java
    New-Item -ItemType Directory -Force -Path $LogDir, $DataDir, $RunDir | Out-Null
    $all = @(Get-JavaOptions) + @(Get-JarArguments) + @('--kb.mode=serve')
    $quoted = ($all | ForEach-Object { Quote-NativeArgument $_ }) -join ' '
    # Record the JVM pid so stop can terminate exactly this process even when
    # the task scheduler started a powershell wrapper around it.
    $process = Start-Process -FilePath $java -ArgumentList $quoted -NoNewWindow -PassThru `
        -RedirectStandardOutput (Join-Path $LogDir 'console.log') `
        -RedirectStandardError (Join-Path $LogDir 'console-error.log')
    [IO.File]::WriteAllText($PidFile, ([string]$process.Id) + "`r`n")
    $process.WaitForExit()
    Remove-Item -LiteralPath $PidFile -Force -ErrorAction SilentlyContinue
    exit $process.ExitCode
}

$command = if ($args.Count -ge 1) { $args[0] } else { 'help' }
$rest = @()
if ($args.Count -gt 1) { $rest = @($args[1..($args.Count - 1)]) }

switch ($command) {
    'start' { Cmd-Start }
    'stop' { Cmd-Stop }
    'restart' { Cmd-Restart }
    'status' { Cmd-Status }
    'logs' { Cmd-Logs $rest }
    'doctor' { Cmd-Doctor }
    'backup' { Cmd-Backup $rest }
    'update' { Cmd-Update $rest }
    'uninstall' { Cmd-Uninstall $rest }
    'config' { Cmd-Config $rest }
    'version' { Cmd-Version }
    'connect' { Cmd-Connect }
    'ingest' { Cmd-Ingest $rest }
    'init' { Cmd-Init }
    '__serve' { Cmd-Serve }
    'help' { Show-Usage }
    '-h' { Show-Usage }
    '--help' { Show-Usage }
    default {
        Show-Usage
        [Console]::Error.WriteLine("${Program}: ERROR: unknown command: $command")
        $script:ExitCode = 1
    }
}
exit $script:ExitCode
