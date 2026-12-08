#requires -Version 5.1
<#
.SYNOPSIS
    rag-mcp installer for Windows 10/11.

.DESCRIPTION
    Mirrors install/install.sh: installs a published release, verifies its
    SHA-256, keeps program and user data strictly separate and never overwrites
    an existing configuration, token or knowledge base. Re-running is safe.

    One-liner:
      irm https://raw.githubusercontent.com/dkruempe/rag-mcp/main/install/install.ps1 | iex

.EXAMPLE
    .\install.ps1 -Version 0.2.0 -DryRun

.EXAMPLE
    .\install.ps1 -NoStart
#>
[CmdletBinding()]
param(
    [string]$Version = $env:RAG_MCP_VERSION,
    [Alias('Config')][string]$ConfigDir = $env:RAG_MCP_CONFIG_DIR,
    [string]$Prefix = $env:RAG_MCP_PREFIX,
    [Alias('Data')][string]$DataDir = $env:RAG_MCP_DATA_DIR,
    [Alias('Logs')][string]$LogDir = $env:RAG_MCP_LOG_DIR,
    [Alias('Bin')][string]$BinDir = $env:RAG_MCP_BIN_DIR,
    [Alias('Host')][string]$BindHost,
    [int]$Port = 0,
    [switch]$Service,
    [switch]$NoStart,
    [switch]$InstallJava,
    [switch]$NoPath,
    [switch]$DryRun
)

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
$Repo = if ($env:RAG_MCP_REPO) { $env:RAG_MCP_REPO } else { 'dkruempe/rag-mcp' }
$BaseUrl = if ($env:RAG_MCP_BASE_URL) { $env:RAG_MCP_BASE_URL } else { '' }
$TaskName = 'rag-mcp'
$ServiceUser = "$env:USERDOMAIN\$env:USERNAME"
if (-not $env:USERNAME) {
    $ServiceUser = [Security.Principal.WindowsIdentity]::GetCurrent().Name
}

function Say([string]$Message) { Write-Output $Message }
function Info([string]$Message) { Write-Output "${Program}: $Message" }
function Warn([string]$Message) { [Console]::Error.WriteLine("${Program}: WARNING: $Message") }
function Die([string]$Message) { [Console]::Error.WriteLine("${Program}: ERROR: $Message"); exit 1 }

function Test-IsWindows {
    $variable = Get-Variable -Name IsWindows -ErrorAction SilentlyContinue
    if ($null -ne $variable) { return [bool]$variable.Value }
    return $true
}

function Resolve-AbsolutePath([string]$Path) {
    if ([string]::IsNullOrWhiteSpace($Path)) { return $Path }
    if ([IO.Path]::IsPathRooted($Path)) {
        return [IO.Path]::GetFullPath($Path)
    }
    return [IO.Path]::GetFullPath((Join-Path (Get-Location).Path $Path))
}

function Write-TextFile([string]$Path, [string]$Content) {
    $parent = Split-Path -Parent $Path
    if ($parent -and -not (Test-Path -LiteralPath $parent)) {
        New-Item -ItemType Directory -Force -Path $parent | Out-Null
    }
    $utf8 = New-Object -TypeName System.Text.UTF8Encoding -ArgumentList $false
    [IO.File]::WriteAllText($Path, $Content, $utf8)
}

function Quote-EnvValue([string]$Value) {
    # install.env uses shell syntax so the bash launcher can read it too.
    return "'" + ($Value -replace "'", "'\''") + "'"
}

# --- platform and defaults -------------------------------------------------

if (-not (Test-IsWindows)) {
    Die "unsupported operating system. Windows is required; use install/install.sh on Linux and macOS."
}

$arch = $env:PROCESSOR_ARCHITECTURE
if ($arch -notin @('AMD64', 'ARM64')) {
    Warn "unusual CPU architecture '$arch'; the jar is portable but only x86_64 and arm64 are tested."
}
if (-not $BindHost) {
    $BindHost = if ($env:KB_MCP_HOST) { $env:KB_MCP_HOST } else { '127.0.0.1' }
}
if (-not $PSBoundParameters.ContainsKey('Port')) {
    $Port = if ($env:KB_MCP_PORT) { [int]$env:KB_MCP_PORT } else { 8080 }
}

$localAppData = [Environment]::GetFolderPath('LocalApplicationData')
if (-not $localAppData) { $localAppData = $env:LOCALAPPDATA }
$roamingAppData = [Environment]::GetFolderPath('ApplicationData')
if (-not $roamingAppData) { $roamingAppData = $env:APPDATA }

$Prefix = if ($Prefix) { $Prefix } else { Join-Path $localAppData 'rag-mcp' }
$ConfigDir = if ($ConfigDir) { $ConfigDir } else { Join-Path $roamingAppData 'rag-mcp' }
$DataDir = if ($DataDir) { $DataDir } else { Join-Path $Prefix 'data' }
$LogDir = if ($LogDir) { $LogDir } else { Join-Path $Prefix 'logs' }
$BinDir = if ($BinDir) { $BinDir } else { Join-Path $Prefix 'bin' }

$Prefix = Resolve-AbsolutePath $Prefix
$ConfigDir = Resolve-AbsolutePath $ConfigDir
$DataDir = Resolve-AbsolutePath $DataDir
$LogDir = Resolve-AbsolutePath $LogDir
$BinDir = Resolve-AbsolutePath $BinDir

# --- Java ------------------------------------------------------------------

function Find-Java {
    if ($env:JAVA_HOME) {
        $candidate = Join-Path $env:JAVA_HOME 'bin\java.exe'
        if (Test-Path -LiteralPath $candidate) { return $candidate }
    }
    $command = Get-Command java.exe -CommandType Application -ErrorAction SilentlyContinue
    if ($command) { return $command.Source }
    foreach ($base in @($env:ProgramFiles, ${env:ProgramFiles(x86)})) {
        if (-not $base) { continue }
        foreach ($vendor in @('Eclipse Adoptium', 'Microsoft', 'Java', 'BellSoft')) {
            $root = Join-Path $base $vendor
            if (-not (Test-Path -LiteralPath $root)) { continue }
            $dirs = Get-ChildItem -LiteralPath $root -Directory -ErrorAction SilentlyContinue |
                Sort-Object Name -Descending
            foreach ($dir in $dirs) {
                $candidate = Join-Path $dir.FullName 'bin\java.exe'
                if (Test-Path -LiteralPath $candidate) { return $candidate }
            }
        }
    }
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

function Show-JavaHint {
    Say '  winget install --id EclipseAdoptium.Temurin.21.JRE'
    Say '  or download Temurin 21 from https://adoptium.net/'
}

function Install-JavaPackage {
    Info 'installing Java 21 with winget'
    $winget = Get-Command winget.exe -ErrorAction SilentlyContinue
    if (-not $winget) { Die 'winget is unavailable; install Java 21 manually and re-run the installer' }
    & $winget.Source install --id EclipseAdoptium.Temurin.21.JRE --silent `
        --accept-package-agreements --accept-source-agreements
    if ($LASTEXITCODE -ne 0) { Die "winget failed with exit code $LASTEXITCODE" }
}

function Assert-Java {
    $java = Find-Java
    if (-not $java -and $InstallJava) {
        Install-JavaPackage
        $java = Find-Java
    }
    if (-not $java) {
        Warn 'no Java runtime found; Java 21 is required.'
        Show-JavaHint
        Die 'install Java 21 and re-run the installer (or pass -InstallJava)'
    }
    $major = Get-JavaMajor $java
    if ($major -lt 21) {
        if ($InstallJava) {
            Install-JavaPackage
            $java = Find-Java
            $major = Get-JavaMajor $java
        }
        if ($major -lt 21) {
            Warn "Java 21 or newer is required; found $java (major $major)."
            Show-JavaHint
            Die 'upgrade Java and re-run the installer (or pass -InstallJava)'
        }
    }
    $script:JavaBin = $java
    Info "java: $java"
}

# --- download and verification --------------------------------------------

function ConvertFrom-FileUrl([string]$Url) {
    return ([Uri]$Url).LocalPath
}

function Get-RemoteFile([string]$Url, [string]$Target) {
    if ($Url -like 'file://*') {
        Copy-Item -LiteralPath (ConvertFrom-FileUrl $Url) -Destination $Target -Force
        return
    }
    $params = @{ Uri = $Url; OutFile = $Target; UseBasicParsing = $true; TimeoutSec = 120 }
    Invoke-WebRequest @params | Out-Null
}

function Get-ReleaseBase([string]$TargetVersion) {
    $base = if ($BaseUrl) { $BaseUrl.TrimEnd('/') } else { "https://github.com/$Repo/releases/download/v$TargetVersion" }
    # The sibling .sha256 is a corruption check against the same origin, not
    # authentication. Plain HTTP would let a mirror replace both files.
    if ($base -notlike 'https://*' -and $base -notlike 'file://*') {
        Die "refusing release base '$base': use https:// or file:// (pin RAG_MCP_SHA256 for mirrors)"
    }
    return $base
}

function Test-ReleaseAsset([string]$TargetVersion, [string]$Asset) {
    $url = "$(Get-ReleaseBase $TargetVersion)/$Asset"
    if ($url -like 'file://*') {
        return (Test-Path -LiteralPath (ConvertFrom-FileUrl $url))
    }
    try {
        $response = Invoke-WebRequest -Uri $url -Method Head -UseBasicParsing -TimeoutSec 15
        return ($response.StatusCode -ge 200 -and $response.StatusCode -lt 400)
    } catch {
        return $false
    }
}

function Resolve-ReleaseVersion {
    if ($Version) { return ($Version -replace '^v', '') }
    [Console]::WriteLine("${Program}: resolving the newest stable release")
    try {
        $releases = Invoke-RestMethod -Uri "https://api.github.com/repos/$Repo/releases?per_page=30" `
            -UseBasicParsing -TimeoutSec 30 `
            -Headers @{ 'User-Agent' = 'rag-mcp-installer'; 'Accept' = 'application/vnd.github+json' }
    } catch {
        Die "cannot query releases; set -Version ($($_.Exception.Message))"
    }
    foreach ($release in @($releases)) {
        $tag = [string]$release.tag_name
        if (-not $tag) { continue }
        $tag = $tag -replace '^v', ''
        if ($tag -notmatch '^\d+\.\d+\.\d+$') { continue }
        if (Test-ReleaseAsset $tag "kb-$tag.zip") { return $tag }
    }
    Die 'no published release contains kb-<version>.zip; publish a release with the installer first'
}

function Get-Sha256([string]$Path) {
    return (Get-FileHash -LiteralPath $Path -Algorithm SHA256).Hash.ToLowerInvariant()
}

function Assert-Checksum([string]$Path, [string]$Expected) {
    $actual = Get-Sha256 $Path
    if ($actual -ne $Expected.ToLowerInvariant()) {
        Die "SHA-256 mismatch for $(Split-Path -Leaf $Path) (expected $Expected, got $actual)"
    }
}

function Expand-ReleaseArchive([string]$Archive, [string]$Work, [string]$ExpectedRoot) {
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
                # Windows strips trailing dots and spaces, so '.. ' becomes '..'.
                $trimmed = $segment.TrimEnd('.', ' ')
                if ($trimmed -eq '' -or $trimmed -eq '.' -or $trimmed -eq '..') {
                    Die 'release archive contains an unsafe path'
                }
                if ($segment.Contains(':')) {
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
            $root = $name.Split('/')[0]
            if ($root -and $root -ne $ExpectedRoot) {
                Die "release archive has an unexpected root entry '$root'"
            }
        }
    } finally {
        if ($zip) { $zip.Dispose() }
    }
    $extract = Join-Path $Work 'extract'
    New-Item -ItemType Directory -Force -Path $extract | Out-Null
    Expand-Archive -LiteralPath $Archive -DestinationPath $extract -Force
    $rootPath = Join-Path $extract $ExpectedRoot
    if (-not (Test-Path -LiteralPath $rootPath)) {
        Die "release archive is incomplete (missing $ExpectedRoot)"
    }
    # Belt and braces: never keep anything outside the extraction root, even if
    # a namespacing trick slipped past the entry checks.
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
    return $rootPath
}

# --- configuration ---------------------------------------------------------

function Protect-Path([string]$Path, [switch]$Directory, [switch]$Critical) {
    $user = $ServiceUser
    if (-not $user -or $user -eq '\') {
        $user = [Security.Principal.WindowsIdentity]::GetCurrent().Name
    }
    $grant = if ($Directory) { "${user}:(OI)(CI)F" } else { "${user}:F" }
    $system = if ($Directory) { 'SYSTEM:(OI)(CI)F' } else { 'SYSTEM:F' }
    try {
        # /reset drops explicit ACEs and re-enables inheritance; /inheritance:r
        # then removes the inherited ones, so only the grants below remain.
        $null = & icacls.exe $Path /reset 2>&1
        if ($LASTEXITCODE -ne 0) { throw 'icacls /reset failed' }
        $null = & icacls.exe $Path /inheritance:r 2>&1
        if ($LASTEXITCODE -ne 0) { throw 'icacls /inheritance:r failed' }
        $null = & icacls.exe $Path /grant:r $grant $system 2>&1
        if ($LASTEXITCODE -ne 0) { throw 'icacls /grant:r failed' }
        $acl = Get-Acl -LiteralPath $Path
        $broad = @($acl.Access | Where-Object {
                $_.IdentityReference.Value -match 'Everyone|BUILTIN\\Users|Authenticated Users'
            })
        if ($broad.Count -gt 0) { throw 'the ACL still grants other users access' }
    } catch {
        if ($Critical) {
            Die "could not restrict permissions on $Path ($($_.Exception.Message)); refusing to store secrets or corpus data there"
        }
        Warn "could not restrict permissions on $Path ($($_.Exception.Message))"
    }
}

function New-Token {
    $bytes = New-Object -TypeName 'byte[]' -ArgumentList 32
    $rng = [Security.Cryptography.RandomNumberGenerator]::Create()
    try { $rng.GetBytes($bytes) } finally { $rng.Dispose() }
    return ([Convert]::ToBase64String($bytes).TrimEnd('=').Replace('+', '-').Replace('/', '_'))
}

function Write-InstallEnv([string]$TargetVersion) {
    $content = @(
        "RAG_MCP_VERSION=$(Quote-EnvValue $TargetVersion)"
        "RAG_MCP_APP_ROOT=$(Quote-EnvValue $Prefix)"
        "RAG_MCP_DATA_DIR=$(Quote-EnvValue $DataDir)"
        "RAG_MCP_LOG_DIR=$(Quote-EnvValue $LogDir)"
        "RAG_MCP_CONFIG_DIR=$(Quote-EnvValue $ConfigDir)"
        "RAG_MCP_HOST=$(Quote-EnvValue $BindHost)"
        "RAG_MCP_PORT=$(Quote-EnvValue ([string]$Port))"
        "RAG_MCP_SYSTEM='false'"
        "RAG_MCP_REPO=$(Quote-EnvValue $Repo)"
    ) -join "`r`n"
    Write-TextFile (Join-Path $ConfigDir 'install.env') ($content + "`r`n")
    Write-TextFile (Join-Path $Prefix 'install.env') ($content + "`r`n")
    Protect-Path (Join-Path $ConfigDir 'install.env')
}

function Write-McpEnv {
    $tokenFile = Join-Path $ConfigDir 'mcp-token'
    if (-not (Test-Path -LiteralPath $tokenFile)) {
        Write-TextFile $tokenFile ((New-Token) + "`r`n")
        Protect-Path $tokenFile -Critical
        Info 'generated an MCP bearer token (rag-mcp config token)'
    } else {
        Info 'keeping the existing MCP token'
    }
    $token = (Get-Content -LiteralPath $tokenFile -Raw).Trim()
    Write-TextFile (Join-Path $ConfigDir 'mcp.env') ("KB_MCP_TOKEN=$(Quote-EnvValue $token)`r`n")
    Protect-Path (Join-Path $ConfigDir 'mcp.env') -Critical
}

function Write-Launcher {
    $shim = @"
@echo off
setlocal
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0rag-mcp.ps1" %*
exit /b %ERRORLEVEL%
"@
    Write-TextFile (Join-Path $BinDir 'rag-mcp.cmd') ($shim -replace "`r?`n", "`r`n")
    # The launcher may live outside the program root, so leave a pointer to the
    # configuration next to it. install.env alone cannot be discovered there.
    Write-TextFile (Join-Path $BinDir 'rag-mcp.env') ("RAG_MCP_CONFIG_DIR=$(Quote-EnvValue $ConfigDir)`r`n")
}

function Register-LogonTask {
    if (-not $Service) { return }
    $scriptPath = Join-Path $BinDir 'rag-mcp.ps1'
    try {
        # The cmdlets emit a schema-valid task; hand-written XML is easy to get
        # wrong (element order) and needs escaping.
        $action = New-ScheduledTaskAction -Execute 'powershell.exe' `
            -Argument "-NoProfile -ExecutionPolicy Bypass -File `"$scriptPath`" __serve" `
            -WorkingDirectory $DataDir
        $trigger = New-ScheduledTaskTrigger -AtLogOn -User $ServiceUser
        $settings = New-ScheduledTaskSettingsSet -AllowStartIfOnBatteries `
            -DontStopIfGoingOnBatteries -MultipleInstances IgnoreNew `
            -ExecutionTimeLimit ([TimeSpan]::Zero)
        $principal = New-ScheduledTaskPrincipal -UserId $ServiceUser `
            -LogonType Interactive -RunLevel Limited
        Register-ScheduledTask -TaskName $TaskName -Action $action -Trigger $trigger `
            -Settings $settings -Principal $principal -Force | Out-Null
        Info "registered the logon task '$TaskName'"
    } catch {
        Warn "could not register the logon task '$TaskName' ($($_.Exception.Message)); run 'rag-mcp start' for the background mode"
    }
}

function Add-UserPath {
    if ($NoPath) { return }
    try {
        $current = [Environment]::GetEnvironmentVariable('Path', 'User')
        if (-not $current) { $current = '' }
        $parts = $current.Split(';', [StringSplitOptions]::RemoveEmptyEntries)
        if ($parts -contains $BinDir) {
            Info "$BinDir is already on the user PATH"
            return
        }
        $updated = if ($current.TrimEnd(';')) { $current.TrimEnd(';') + ';' + $BinDir } else { $BinDir }
        [Environment]::SetEnvironmentVariable('Path', $updated, 'User')
        $env:PATH = $env:PATH + ';' + $BinDir
        Info "added $BinDir to the user PATH (open a new terminal to use it)"
    } catch {
        Warn "could not add $BinDir to the user PATH ($($_.Exception.Message)); use the full launcher path"
    }
}

# --- release installation --------------------------------------------------

function Invoke-Jar([string[]]$JarArgs) {
    # Out-Host keeps the child output visible without leaking it into the
    # function's return value, which callers use as an exit code.
    & $script:JavaBin -jar (Get-InstalledJar) @JarArgs | Out-Host
    return $LASTEXITCODE
}

function Get-InstalledJar {
    return (Join-Path $Prefix ("versions\$script:InstalledVersion\kb.jar"))
}

function Initialize-Home([string]$TargetVersion) {
    $script:InstalledVersion = $TargetVersion
    [Console]::WriteLine("${Program}: initialising data and configuration")
    $rc = Invoke-Jar @("--kb.home=$DataDir", '--kb.mode=init', "--kb.mcp.host=$BindHost", "--kb.mcp.port=$Port")
    if ($rc -ne 0) {
        Warn 'init failed; the previous installation is unchanged'
        return $false
    }
    $generated = Join-Path $DataDir 'application.yml'
    $existing = Join-Path $ConfigDir 'application.yml'
    if (Test-Path -LiteralPath $generated) {
        if (Test-Path -LiteralPath $existing) {
            Remove-Item -LiteralPath $generated -Force
        } else {
            Move-Item -LiteralPath $generated -Destination $existing -Force
        }
    }
    if (-not (Test-Path -LiteralPath $existing)) {
        Warn "configuration was not created in $ConfigDir"
        return $false
    }
    return $true
}

function Set-CurrentVersion([string]$TargetVersion) {
    Write-TextFile (Join-Path $Prefix 'current.txt') ("versions\$TargetVersion`r`n")
}

function Get-CurrentVersion {
    $file = Join-Path $Prefix 'current.txt'
    if (-not (Test-Path -LiteralPath $file)) { return $null }
    $value = (Get-Content -LiteralPath $file -Raw).Trim()
    if (-not $value) { return $null }
    return $value
}

function Stop-RunningInstallation {
    $current = Get-CurrentVersion
    if (-not $current) { return }
    $jar = Join-Path $Prefix "$current\kb.jar"
    if (-not (Test-Path -LiteralPath $jar)) { return }
    $shim = Join-Path $BinDir 'rag-mcp.ps1'
    if (-not (Test-Path -LiteralPath $shim)) { return }
    $previous = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    try {
        $status = & powershell.exe -NoProfile -ExecutionPolicy Bypass -File $shim status 2>&1
    } finally {
        $ErrorActionPreference = $previous
    }
    $text = ($status | Out-String)
    if ($text -match 'service: active' -or $text -match 'process: running') {
        Info 'stopping the running installation before replacing program files'
        & powershell.exe -NoProfile -ExecutionPolicy Bypass -File $shim stop | Out-Null
        if ($LASTEXITCODE -ne 0) {
            Die 'could not stop the running installation; refusing to replace live program files'
        }
    }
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
    $versions = Join-Path $Prefix 'versions'
    New-Item -ItemType Directory -Force -Path $versions | Out-Null
    $target = Join-Path $versions $TargetVersion
    if (Test-Path -LiteralPath $target) {
        $keep = Join-Path $versions ".$TargetVersion.old.$([guid]::NewGuid().ToString('N'))"
        try {
            Move-ItemWithRetry $target $keep
        } catch {
            Die "cannot replace version $TargetVersion; the previous files are still in use ($($_.Exception.Message))"
        }
        try {
            Move-ItemWithRetry $Extracted $target
        } catch {
            Move-ItemWithRetry $keep $target
            Die "cannot install version $TargetVersion ($($_.Exception.Message))"
        }
        Remove-Item -LiteralPath $keep -Recurse -Force -ErrorAction SilentlyContinue
    } else {
        Move-ItemWithRetry $Extracted $target
    }
    $jar = Join-Path $target 'kb.jar'
    $launcher = Join-Path $target 'bin\rag-mcp.ps1'
    $bashLauncher = Join-Path $target 'bin\rag-mcp'
    if (-not (Test-Path -LiteralPath $jar) -or -not (Test-Path -LiteralPath $launcher)) {
        Die 'release archive is incomplete (kb.jar or bin/rag-mcp.ps1 missing)'
    }
    if (-not (Test-Path -LiteralPath $bashLauncher)) {
        Warn 'release archive has no bin/rag-mcp; the bash launcher will be missing on Unix clients'
    }
    Protect-Path $jar
    return $target
}

function Quote-NativeArgument([string]$Value) {
    if ($Value -notmatch '[\s"]') { return $Value }
    $escaped = $Value -replace '"', '\"'
    if ($escaped.EndsWith('\')) { $escaped = $escaped + '\' }
    return '"' + $escaped + '"'
}

function Start-Installation {
    # Start the JVM directly instead of through the launcher: a nested
    # powershell.exe child can block on exit when it owns a long-lived console
    # child, which made reinstall-while-running hang.
    $runDir = Join-Path $DataDir 'run'
    New-Item -ItemType Directory -Force -Path $runDir, $LogDir | Out-Null
    # The launcher normally exports these; the direct start must too.
    $tokenFile = Join-Path $ConfigDir 'mcp-token'
    if (-not $env:KB_MCP_TOKEN -and (Test-Path -LiteralPath $tokenFile)) {
        $env:KB_MCP_TOKEN = (Get-Content -LiteralPath $tokenFile -Raw).Trim()
    }
    if (-not $env:KB_LOG_FILE) { $env:KB_LOG_FILE = Join-Path $LogDir 'kb.log' }
    $opts = if ($env:JAVA_OPTS) { @($env:JAVA_OPTS -split '\s+' | Where-Object { $_ }) } else { @('-Xms256m', '-Xmx2g') }
    $configPath = ((Join-Path $ConfigDir 'application.yml') -replace '\\', '/')
    $all = $opts + @(
        "-XX:ErrorFile=$LogDir\hs_err_pid%p.log"
        '-XX:+HeapDumpOnOutOfMemoryError'
        "-XX:HeapDumpPath=$LogDir"
        '-jar'
        (Get-InstalledJar)
        "--kb.home=$DataDir"
        "--spring.config.additional-location=optional:file:$configPath"
        '--kb.mode=serve'
    )
    $quoted = ($all | ForEach-Object { Quote-NativeArgument $_ }) -join ' '
    $consoleLog = Join-Path $LogDir 'console.log'
    $consoleError = Join-Path $LogDir 'console-error.log'
    $commandLine = '/c ""' + $script:JavaBin + '" ' + $quoted +
        ' >> "' + $consoleLog + '" 2>> "' + $consoleError + '""'
    $startInfo = New-Object System.Diagnostics.ProcessStartInfo
    $startInfo.FileName = "$env:ComSpec"
    $startInfo.Arguments = $commandLine
    $startInfo.UseShellExecute = $false
    $startInfo.CreateNoWindow = $true
    $startInfo.WorkingDirectory = $DataDir
    try {
        $process = [System.Diagnostics.Process]::Start($startInfo)
    } catch {
        Warn "could not start the service ($($_.Exception.Message))"
        return $false
    }
    [IO.File]::WriteAllText((Join-Path $runDir 'rag-mcp.pid'), ([string]$process.Id) + "`r`n")

    $url = "http://${BindHost}:$Port/actuator/health"
    for ($i = 0; $i -lt 90; $i++) {
        try {
            $response = Invoke-WebRequest -Uri $url -UseBasicParsing -TimeoutSec 3
            if ($response.StatusCode -eq 200) { return $true }
        } catch {
            # not ready yet
        }
        Start-Sleep -Seconds 1
    }
    Warn "the service did not become healthy within 90 s ($url)"
    return $false
}

# --- main ------------------------------------------------------------------

Say ''
Say 'rag-mcp installer'
Say "  version: $(if ($Version) { $Version } else { 'latest' })"
Say "  system:  windows/$arch"
Say "  app:     $Prefix"
Say "  config:  $ConfigDir"
Say "  data:    $DataDir"
Say "  logs:    $LogDir"
Say "  bin:     $BinDir"
Say ''

if ($DryRun) {
    Info 'dry run: no changes made'
    exit 0
}

Assert-Java
$Version = Resolve-ReleaseVersion
if ($Version -notmatch '^\d+\.\d+\.\d+$') {
    Die "invalid release version '$Version' (expected X.Y.Z)"
}

New-Item -ItemType Directory -Force -Path (Join-Path $Prefix 'versions'), $ConfigDir, $DataDir, $LogDir, $BinDir | Out-Null
Protect-Path $Prefix -Directory
Protect-Path (Join-Path $Prefix 'versions') -Directory
Protect-Path $ConfigDir -Directory -Critical
Protect-Path $DataDir -Directory -Critical
Protect-Path $LogDir -Directory -Critical
if ($BinDir.StartsWith($Prefix, [StringComparison]::OrdinalIgnoreCase)) {
    Protect-Path $BinDir -Directory
}

$work = Join-Path ([IO.Path]::GetTempPath()) "rag-mcp-install-$([guid]::NewGuid().ToString('N'))"
New-Item -ItemType Directory -Force -Path $work | Out-Null
try {
    $base = Get-ReleaseBase $Version
    $archive = Join-Path $work "kb-$Version.zip"
    Info "downloading $base/kb-$Version.zip"
    try {
        Get-RemoteFile "$base/kb-$Version.zip" $archive
    } catch {
        Die "download failed: $base/kb-$Version.zip (release $Version may predate the installer)"
    }
    try {
        Get-RemoteFile "$base/kb-$Version.zip.sha256" (Join-Path $work 'release.sha256')
    } catch {
        Die "checksum file missing: $base/kb-$Version.zip.sha256"
    }
    $checksumLine = (Get-Content -LiteralPath (Join-Path $work 'release.sha256') -Raw).Trim()
    $checksum = ($checksumLine -split '\s+')[0]
    if ($checksum -notmatch '^[0-9a-fA-F]{64}$') {
        Die "checksum file is malformed: $checksumLine"
    }
    Assert-Checksum $archive $checksum
    if ($env:RAG_MCP_SHA256) {
        Assert-Checksum $archive $env:RAG_MCP_SHA256
    }
    if ($base -like 'http://*') {
        Warn "release base uses plain HTTP: $base"
    }

    $extracted = Expand-ReleaseArchive $archive $work "kb-$Version"
    Stop-RunningInstallation
    $previous = Get-CurrentVersion
    $target = Install-Version $extracted $Version
    Set-CurrentVersion $Version

    $ok = Initialize-Home $Version
    if (-not $ok) {
        if ($previous) {
            Write-TextFile (Join-Path $Prefix 'current.txt') ($previous + "`r`n")
        } else {
            # A failed first install must not leave a current pointer behind.
            Remove-Item -LiteralPath (Join-Path $Prefix 'current.txt') -Force -ErrorAction SilentlyContinue
        }
        Die 'initialisation failed; the previous installation is unchanged'
    }
    Write-McpEnv
    Write-InstallEnv $Version
    Write-Launcher
    Copy-Item -LiteralPath (Join-Path $target 'bin\rag-mcp.ps1') -Destination (Join-Path $BinDir 'rag-mcp.ps1') -Force
    Protect-Path (Join-Path $BinDir 'rag-mcp.ps1')
    Register-LogonTask
    Add-UserPath

    if (-not $NoStart) {
        Info 'starting rag-mcp'
        if (Start-Installation) {
            Info "installation OK: http://${BindHost}:$Port/"
        } else {
            Warn "the service did not become healthy; run '$BinDir\rag-mcp.cmd doctor' and '$BinDir\rag-mcp.cmd logs'"
            Warn "the installation itself is complete; start it with '$BinDir\rag-mcp.cmd start'"
            exit 1
        }
    } else {
        Info 'installation OK (not started, -NoStart)'
    }
} finally {
    Remove-Item -LiteralPath $work -Recurse -Force -ErrorAction SilentlyContinue
}

Say ''
Say 'Next steps'
Say "  command:  $BinDir\rag-mcp.cmd"
Say "  status:   $BinDir\rag-mcp.cmd status"
Say "  config:   $ConfigDir\application.yml"
Say "  token:    $BinDir\rag-mcp.cmd config token"
Say "  open:     http://${BindHost}:$Port/"
Say "  clients:  $BinDir\rag-mcp.cmd connect"
Say ''
Say "Add your documents to $DataDir and run '$BinDir\rag-mcp.cmd ingest'."

$pathEntries = @($env:PATH.Split(';') | Where-Object { $_ })
if ($pathEntries -notcontains $BinDir) {
    Warn "$BinDir is not on PATH; open a new terminal, add it manually or use the full launcher path."
}

exit 0
