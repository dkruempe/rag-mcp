#requires -Version 5.1
<#
.SYNOPSIS
    Installer, update, backup and uninstall tests for Windows.

.DESCRIPTION
    Mirrors install/tests/run.sh. Runs in temporary directories without admin
    and without network: the release archives are built on the Linux CI job and
    served through file://.

    Usage: install/tests/run.ps1 [-ReleaseDir DIR]

    Environment: KEEP_TEST_DIR=1 keeps the sandbox.
#>
[CmdletBinding()]
param(
    [string]$ReleaseDir = ''
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

$Root = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
if (-not $ReleaseDir) { $ReleaseDir = Join-Path $Root 'target\release' }
if (-not (Test-Path -LiteralPath $ReleaseDir)) {
    [Console]::Error.WriteLine("release directory not found: $ReleaseDir (run scripts/package-release.sh first)")
    exit 2
}
$ReleaseDir = (Resolve-Path $ReleaseDir).Path
$ReleaseUrl = 'file:///' + ($ReleaseDir -replace '\\', '/')
$PowerShellExe = (Get-Process -Id $PID).Path
$Work = Join-Path ([IO.Path]::GetTempPath()) ("rag-mcp-installer-tests-" + [guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Force -Path $Work | Out-Null
$Pass = 0
$Fail = 0

function Ok([string]$Name) {
    $script:Pass++
    Write-Output "  ok   $Name"
}

function NotOk([string]$Name) {
    $script:Fail++
    Write-Output "  FAIL $Name"
}

function Check([string]$Name, [scriptblock]$Test) {
    try {
        if (& $Test) { Ok $Name } else { NotOk $Name }
    } catch {
        NotOk $Name
        Write-Output "       $($_.Exception.Message)"
    }
}

function Section([string]$Name) {
    Write-Output ''
    Write-Output "== $Name =="
}

function Get-Sha256([string]$Path) {
    return (Get-FileHash -LiteralPath $Path -Algorithm SHA256).Hash.ToLowerInvariant()
}

function Invoke-Captured([scriptblock]$Command) {
    # Windows PowerShell 5.1 turns redirected native stderr into a terminating
    # error under $ErrorActionPreference=Stop; capture with Continue instead.
    $previous = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    try {
        return (& $Command 2>&1 | Out-String)
    } finally {
        $ErrorActionPreference = $previous
    }
}

function Invoke-Script {
    param(
        [string]$Script,
        [string[]]$ArgumentList = @(),
        [hashtable]$Environment = @{},
        [string]$Stdin = $null
    )
    $saved = @{}
    foreach ($key in $Environment.Keys) {
        $saved[$key] = [Environment]::GetEnvironmentVariable($key)
        [Environment]::SetEnvironmentVariable($key, [string]$Environment[$key])
    }
    try {
        if ($null -ne $Stdin) {
            $output = Invoke-Captured { $Stdin | & $PowerShellExe -NoProfile -ExecutionPolicy Bypass -File $Script @ArgumentList }
        } else {
            $output = Invoke-Captured { & $PowerShellExe -NoProfile -ExecutionPolicy Bypass -File $Script @ArgumentList }
        }
        $code = $LASTEXITCODE
        return [pscustomobject]@{ Output = $output; ExitCode = $code }
    } finally {
        foreach ($key in $saved.Keys) {
            [Environment]::SetEnvironmentVariable($key, $saved[$key])
        }
    }
}

function Install-Here {
    param(
        [string]$Base,
        [string]$Version,
        [string[]]$Extra = @(),
        [hashtable]$Environment = @{},
        [switch]$WithPath
    )
    $installArgs = @(
        '-Version', $Version,
        '-Prefix', (Join-Path $Base 'app'),
        '-Config', (Join-Path $Base 'config'),
        '-Data', (Join-Path $Base 'data'),
        '-Logs', (Join-Path $Base 'logs'),
        '-Bin', (Join-Path $Base 'bin'),
        '-NoStart'
    )
    if (-not $WithPath) { $installArgs += '-NoPath' }
    $installArgs += $Extra
    $childEnvironment = @{ RAG_MCP_BASE_URL = $ReleaseUrl }
    foreach ($key in $Environment.Keys) { $childEnvironment[$key] = $Environment[$key] }
    return Invoke-Script -Script (Join-Path $Root 'install\install.ps1') -ArgumentList $installArgs -Environment $childEnvironment
}

function Invoke-Cli {
    param(
        [string]$Base,
        [string[]]$ArgumentList = @(),
        [switch]$NoConfigEnv,
        [string]$Stdin = $null,
        [hashtable]$Environment = @{}
    )
    $childEnvironment = @{ RAG_MCP_BASE_URL = $ReleaseUrl }
    if (-not $NoConfigEnv) { $childEnvironment['RAG_MCP_CONFIG_DIR'] = (Join-Path $Base 'config') }
    foreach ($key in $Environment.Keys) { $childEnvironment[$key] = $Environment[$key] }
    $parameters = @{
        Script = (Join-Path $Base 'bin\rag-mcp.ps1')
        ArgumentList = $ArgumentList
        Environment = $childEnvironment
    }
    if ($null -ne $Stdin) { $parameters['Stdin'] = $Stdin }
    return Invoke-Script @parameters
}

function New-ReleaseZip([string]$StageParent, [string]$ZipPath) {
    Add-Type -AssemblyName System.IO.Compression
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    if (Test-Path -LiteralPath $ZipPath) { Remove-Item -LiteralPath $ZipPath -Force }
    [IO.Compression.ZipFile]::CreateFromDirectory(
        $StageParent, $ZipPath, [IO.Compression.CompressionLevel]::Optimal, $false)
}

function Write-Checksum([string]$Archive) {
    $hash = Get-Sha256 $Archive
    $name = Split-Path -Leaf $Archive
    [IO.File]::WriteAllText("$Archive.sha256", "$hash  $name`n")
}

function Get-Current([string]$Base) {
    $file = Join-Path $Base 'app\current.txt'
    if (-not (Test-Path -LiteralPath $file)) { return '' }
    return (Get-Content -LiteralPath $file -Raw).Trim()
}

function Get-TokenLength([string]$Base) {
    $file = Join-Path $Base 'config\mcp-token'
    if (-not (Test-Path -LiteralPath $file)) { return 0 }
    return (Get-Content -LiteralPath $file -Raw).Trim().Length
}

function Test-OwnerOnly([string]$Path) {
    $acl = Get-Acl -LiteralPath $Path
    $broad = @($acl.Access | Where-Object {
            $_.IdentityReference.Value -match 'Everyone|BUILTIN\\Users|Authenticated Users'
        })
    return ($broad.Count -eq 0)
}

$exitCode = 0
try {
    Section 'fresh install is complete and idempotent'
    $base = Join-Path $Work 'fresh'
    $result = Install-Here -Base $base -Version '0.2.0'
    if ($result.ExitCode -eq 0) { Ok 'install exits 0' } else {
        NotOk 'install exits 0'
        Write-Output ($result.Output -replace '(?m)^', '    ')
    }
    Check 'current.txt exists' { Test-Path -LiteralPath (Join-Path $base 'app\current.txt') }
    Check 'current version points at 0.2.0' { (Get-Current $base) -eq 'versions\0.2.0' }
    Check 'jar is installed' { Test-Path -LiteralPath (Join-Path $base 'app\versions\0.2.0\kb.jar') }
    Check 'PowerShell launcher is installed' { Test-Path -LiteralPath (Join-Path $base 'bin\rag-mcp.ps1') }
    Check 'cmd shim is installed' { Test-Path -LiteralPath (Join-Path $base 'bin\rag-mcp.cmd') }
    Check 'config exists' { Test-Path -LiteralPath (Join-Path $base 'config\application.yml') }
    Check 'install.env exists' { Test-Path -LiteralPath (Join-Path $base 'config\install.env') }
    Check 'token has at least 32 characters' { (Get-TokenLength $base) -ge 32 }
    Check 'data directory exists' { Test-Path -LiteralPath (Join-Path $base 'data\derby') }
    Check 'config is owner-only' { Test-OwnerOnly (Join-Path $base 'config') }
    Check 'data directory is owner-only' { Test-OwnerOnly (Join-Path $base 'data') }

    $versionOut = (Invoke-Cli -Base $base -ArgumentList @('version')).Output
    Check 'version command' { $versionOut -match '0\.2\.0' }
    $configPath = (Invoke-Cli -Base $base -ArgumentList @('config', 'path')).Output.Trim()
    Check 'config path command' { $configPath -eq (Join-Path $base 'config\application.yml') }
    $discovered = (Invoke-Cli -Base $base -ArgumentList @('config', 'path') -NoConfigEnv).Output.Trim()
    Check 'CLI finds a custom config without RAG_MCP_CONFIG_DIR' {
        $discovered -eq (Join-Path $base 'config\application.yml')
    }
    $savedConfigEnv = $env:RAG_MCP_CONFIG_DIR
    Remove-Item Env:RAG_MCP_CONFIG_DIR -ErrorAction SilentlyContinue
    try {
        $shim = Join-Path $base 'bin\rag-mcp.cmd'
        $shimOut = (Invoke-Captured { & cmd.exe /c "call `"$shim`" config path" }).Trim()
    } finally {
        if ($savedConfigEnv) { $env:RAG_MCP_CONFIG_DIR = $savedConfigEnv }
    }
    Check 'cmd shim resolves the config' { $shimOut -eq (Join-Path $base 'config\application.yml') }

    $tokenBefore = (Get-Content -LiteralPath (Join-Path $base 'config\mcp-token') -Raw).Trim()
    [IO.File]::WriteAllText((Join-Path $base 'data\USER-DATA'), 'keep me')
    $null = Install-Here -Base $base -Version '0.2.0'
    Check 'token is preserved' {
        (Get-Content -LiteralPath (Join-Path $base 'config\mcp-token') -Raw).Trim() -eq $tokenBefore
    }
    Check 'user data is preserved' { (Get-Content -LiteralPath (Join-Path $base 'data\USER-DATA') -Raw) -match 'keep me' }

    Section 'checksum and archive validation'
    $bad = Join-Path $Work 'bad'
    Copy-Item -LiteralPath $ReleaseDir -Destination $bad -Recurse
    [IO.File]::WriteAllText((Join-Path $bad 'kb-0.2.0.zip.sha256'), (('0' * 64) + "  kb-0.2.0.zip`n"))
    $result = Invoke-Script -Script (Join-Path $Root 'install\install.ps1') -ArgumentList @(
        '-Version', '0.2.0',
        '-Prefix', (Join-Path $Work 'bad-app'), '-Config', (Join-Path $Work 'bad-config'),
        '-Data', (Join-Path $Work 'bad-data'), '-Logs', (Join-Path $Work 'bad-logs'),
        '-Bin', (Join-Path $Work 'bad-bin'), '-NoStart'
    ) -Environment @{ RAG_MCP_BASE_URL = ('file:///' + ($bad -replace '\\', '/')) }
    Check 'wrong checksum is rejected' { $result.ExitCode -ne 0 }
    Check 'no current.txt after failure' { -not (Test-Path -LiteralPath (Join-Path $Work 'bad-app\current.txt')) }

    Remove-Item -LiteralPath (Join-Path $bad 'kb-0.2.0.zip.sha256') -Force
    $result = Invoke-Script -Script (Join-Path $Root 'install\install.ps1') -ArgumentList @(
        '-Version', '0.2.0',
        '-Prefix', (Join-Path $Work 'bad2-app'), '-Config', (Join-Path $Work 'bad2-config'),
        '-Data', (Join-Path $Work 'bad2-data'), '-Logs', (Join-Path $Work 'bad2-logs'),
        '-Bin', (Join-Path $Work 'bad2-bin'), '-NoStart'
    ) -Environment @{ RAG_MCP_BASE_URL = ('file:///' + ($bad -replace '\\', '/')) }
    Check 'missing checksum is rejected' { $result.ExitCode -ne 0 }

    Section 'unsafe archives are rejected'
    $envResult = Invoke-Script -Script (Join-Path $Root 'install\install.ps1') -ArgumentList @(
        '-Version', '0.2.0',
        '-Prefix', (Join-Path $Work 'http-app'), '-Config', (Join-Path $Work 'http-config'),
        '-Data', (Join-Path $Work 'http-data'), '-Logs', (Join-Path $Work 'http-logs'),
        '-Bin', (Join-Path $Work 'http-bin'), '-NoStart'
    ) -Environment @{ RAG_MCP_BASE_URL = 'http://mirror.local' }
    Check 'plain http release base is refused' {
        $envResult.ExitCode -ne 0 -and $envResult.Output -match 'refusing release base'
    }

    Add-Type -AssemblyName System.IO.Compression
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $evil = Join-Path $Work 'evil'
    New-Item -ItemType Directory -Force -Path $evil | Out-Null
    $evilZip = Join-Path $evil 'kb-0.2.0.zip'
    $zip = [IO.Compression.ZipFile]::Open($evilZip, [IO.Compression.ZipArchiveMode]::Create)
    try {
        foreach ($name in @('kb-0.2.0/kb.jar', 'kb-0.2.0/bin/rag-mcp.ps1')) {
            $entry = $zip.CreateEntry($name)
            $writer = New-Object -TypeName System.IO.StreamWriter -ArgumentList $entry.Open()
            $writer.Write('placeholder')
            $writer.Dispose()
        }
        $slip = $zip.CreateEntry('kb-0.2.0/.. /escape.txt')
        $writer = New-Object -TypeName System.IO.StreamWriter -ArgumentList $slip.Open()
        $writer.Write('escape')
        $writer.Dispose()
    } finally {
        $zip.Dispose()
    }
    Write-Checksum $evilZip
    $result = Invoke-Script -Script (Join-Path $Root 'install\install.ps1') -ArgumentList @(
        '-Version', '0.2.0',
        '-Prefix', (Join-Path $Work 'evil-app'), '-Config', (Join-Path $Work 'evil-config'),
        '-Data', (Join-Path $Work 'evil-data'), '-Logs', (Join-Path $Work 'evil-logs'),
        '-Bin', (Join-Path $Work 'evil-bin'), '-NoStart'
    ) -Environment @{ RAG_MCP_BASE_URL = ('file:///' + ($evil -replace '\\', '/')) }
    Check 'zip-slip path is rejected' { $result.ExitCode -ne 0 -and $result.Output -match 'unsafe path' }
    Check 'evil archive installed nothing' { -not (Test-Path -LiteralPath (Join-Path $Work 'evil-app\current.txt')) }

    $symlinkDir = Join-Path $Work 'symlink'
    New-Item -ItemType Directory -Force -Path $symlinkDir | Out-Null
    $symlinkZip = Join-Path $symlinkDir 'kb-0.2.0.zip'
    $zip = [IO.Compression.ZipFile]::Open($symlinkZip, [IO.Compression.ZipArchiveMode]::Create)
    try {
        $entry = $zip.CreateEntry('kb-0.2.0/kb.jar')
        $writer = New-Object -TypeName System.IO.StreamWriter -ArgumentList $entry.Open()
        $writer.Write('placeholder')
        $writer.Dispose()
        $link = $zip.CreateEntry('kb-0.2.0/escape')
        $link.ExternalAttributes = -1577058304
        $writer = New-Object -TypeName System.IO.StreamWriter -ArgumentList $link.Open()
        $writer.Write('/etc/passwd')
        $writer.Dispose()
    } finally {
        $zip.Dispose()
    }
    Write-Checksum $symlinkZip
    $result = Invoke-Script -Script (Join-Path $Root 'install\install.ps1') -ArgumentList @(
        '-Version', '0.2.0',
        '-Prefix', (Join-Path $Work 'sym-app'), '-Config', (Join-Path $Work 'sym-config'),
        '-Data', (Join-Path $Work 'sym-data'), '-Logs', (Join-Path $Work 'sym-logs'),
        '-Bin', (Join-Path $Work 'sym-bin'), '-NoStart'
    ) -Environment @{ RAG_MCP_BASE_URL = ('file:///' + ($symlinkDir -replace '\\', '/')) }
    Check 'symlink member is rejected' { $result.ExitCode -ne 0 -and $result.Output -match 'symbolic links' }

    Section 'old Java is rejected with guidance'
    $fakeJava = Join-Path $Work 'fake-java'
    New-Item -ItemType Directory -Force -Path (Join-Path $fakeJava 'bin') | Out-Null
    [IO.File]::WriteAllText((Join-Path $fakeJava 'bin\java.exe'), 'not an executable')
    $result = Install-Here -Base (Join-Path $Work 'old') -Version '0.2.0' -Environment @{ JAVA_HOME = $fakeJava }
    Check 'mentions Java 21' { $result.Output -match 'Java 21' }

    Section 'doctor creates the database and backup captures database and raw'
    $base = Join-Path $Work 'backup'
    $null = Install-Here -Base $base -Version '0.2.0'
    $null = Invoke-Cli -Base $base -ArgumentList @('doctor')
    Check 'derby database exists after doctor' {
        Test-Path -LiteralPath (Join-Path $base 'data\derby\kb\service.properties')
    }
    $blobContent = 'raw original'
    $sha = [Security.Cryptography.SHA256]::Create()
    try {
        $blobHash = -join ($sha.ComputeHash([Text.Encoding]::UTF8.GetBytes($blobContent)) | ForEach-Object { $_.ToString('x2') })
    } finally {
        $sha.Dispose()
    }
    $blobDir = Join-Path $base ('data\raw\' + $blobHash.Substring(0, 2))
    New-Item -ItemType Directory -Force -Path $blobDir | Out-Null
    [IO.File]::WriteAllText((Join-Path $blobDir $blobHash), $blobContent)
    $result = Invoke-Cli -Base $base -ArgumentList @('backup', (Join-Path $base 'data\backup\test-backup'))
    if ($result.ExitCode -eq 0) { Ok 'backup exits 0' } else {
        NotOk 'backup exits 0'
        Write-Output ($result.Output -replace '(?m)^', '    ')
    }
    Check 'backup manifest exists' {
        Test-Path -LiteralPath (Join-Path $base 'data\backup\test-backup\manifest.json')
    }
    Check 'backup contains Derby' {
        Test-Path -LiteralPath (Join-Path $base 'data\backup\test-backup\database\kb\service.properties')
    }
    Check 'backup contains raw blob' {
        Test-Path -LiteralPath (Join-Path $base ('data\backup\test-backup\raw\' + $blobHash.Substring(0, 2) + '\' + $blobHash))
    }

    Section 'update keeps data, creates a pre-update backup and is reversible'
    $base = Join-Path $Work 'update'
    $null = Install-Here -Base $base -Version '0.2.0'
    [IO.File]::WriteAllText((Join-Path $base 'data\USER-DATA'), 'survives update')
    $result = Invoke-Cli -Base $base -ArgumentList @('update', '--version', '0.2.1', '--no-start')
    if ($result.ExitCode -eq 0) { Ok 'update exits 0' } else {
        NotOk 'update exits 0'
        Write-Output ($result.Output -replace '(?m)^', '    ')
    }
    $versionOut = (Invoke-Cli -Base $base -ArgumentList @('version')).Output
    Check 'update switches the version' { $versionOut -match '0\.2\.1' }
    Check 'current.txt points at the new version' { (Get-Current $base) -eq 'versions\0.2.1' }
    Check 'update keeps custom config discoverable' {
        (Invoke-Cli -Base $base -ArgumentList @('config', 'path') -NoConfigEnv).Output.Trim() -eq
        (Join-Path $base 'config\application.yml')
    }
    Check 'update keeps the launcher in sync' {
        (Test-Path -LiteralPath (Join-Path $base 'bin\rag-mcp.ps1')) -and
        ((Get-Content -LiteralPath (Join-Path $base 'bin\rag-mcp.env') -Raw) -match 'RAG_MCP_CONFIG_DIR')
    }
    $shim = Join-Path $base 'bin\rag-mcp.cmd'
    Check 'cmd shim still works after the update' {
        (Invoke-Captured { & cmd.exe /c "call `"$shim`" version" }) -match 'rag-mcp'
    }
    Check 'user data survives the update' {
        (Get-Content -LiteralPath (Join-Path $base 'data\USER-DATA') -Raw) -match 'survives update'
    }
    Check 'old version stays installed for rollback' {
        Test-Path -LiteralPath (Join-Path $base 'app\versions\0.2.0')
    }
    Check 'pre-update backup exists' {
        @(Get-ChildItem -LiteralPath (Join-Path $base 'data\backup') -Directory -Filter 'pre-update-*').Count -ge 1
    }
    Check 'pre-update backup has a manifest' {
        @(Get-ChildItem -LiteralPath (Join-Path $base 'data\backup') -Recurse -Filter 'manifest.json').Count -ge 1
    }
    $result = Invoke-Cli -Base $base -ArgumentList @('update') -Environment @{ RAG_MCP_VERSION = '0.2.1' }
    Check 'repeat update is a no-op' { $result.ExitCode -eq 0 -and $result.Output -match 'already at version' }

    Section 'a failed update rolls back to the previous version'
    $base = Join-Path $Work 'rollback'
    $null = Install-Here -Base $base -Version '0.2.0'
    $badRel = Join-Path $Work 'badrel'
    $badStageRoot = Join-Path $badRel 'stage'
    $badStage = Join-Path $badStageRoot 'kb-0.2.2'
    New-Item -ItemType Directory -Force -Path (Join-Path $badStage 'bin') | Out-Null
    Copy-Item -LiteralPath (Join-Path $base 'app\versions\0.2.0\bin\rag-mcp.ps1') -Destination (Join-Path $badStage 'bin\rag-mcp.ps1')
    [IO.File]::WriteAllText((Join-Path $badStage 'kb.jar'), 'not a jar')
    $badZip = Join-Path $badRel 'kb-0.2.2.zip'
    New-ReleaseZip $badStageRoot $badZip
    Write-Checksum $badZip
    $result = Invoke-Cli -Base $base -ArgumentList @('update', '--version', '0.2.2') `
        -Environment @{ RAG_MCP_BASE_URL = ('file:///' + ($badRel -replace '\\', '/')) }
    Check 'invalid update exits non-zero' { $result.ExitCode -ne 0 }
    $versionOut = (Invoke-Cli -Base $base -ArgumentList @('version')).Output
    Check 'failed update keeps the old version' { $versionOut -match '0\.2\.0' }
    Check 'failed update restores the old version pointer' { (Get-Current $base) -eq 'versions\0.2.0' }
    Check 'failed update leaves a pre-update backup' {
        @(Get-ChildItem -LiteralPath (Join-Path $base 'data\backup') -Directory -Filter 'pre-update-*').Count -ge 1
    }

    Section 'uninstall keeps user data by default'
    $base = Join-Path $Work 'uninstall'
    $null = Install-Here -Base $base -Version '0.2.0'
    [IO.File]::WriteAllText((Join-Path $base 'data\PRECIOUS'), 'precious')
    [IO.File]::WriteAllText((Join-Path $base 'config\PRECIOUS'), 'secret')
    $result = Invoke-Cli -Base $base -ArgumentList @('uninstall', '--yes')
    if ($result.ExitCode -eq 0) { Ok 'uninstall exits 0' } else {
        NotOk 'uninstall exits 0'
        Write-Output ($result.Output -replace '(?m)^', '    ')
    }
    Check 'program directory is gone' { -not (Test-Path -LiteralPath (Join-Path $base 'app')) }
    Check 'launcher is gone' { -not (Test-Path -LiteralPath (Join-Path $base 'bin\rag-mcp.cmd')) }
    Check 'data is kept' { Test-Path -LiteralPath (Join-Path $base 'data\PRECIOUS') }
    Check 'config is kept' { Test-Path -LiteralPath (Join-Path $base 'config\PRECIOUS') }

    Section 'uninstall --purge needs confirmation and deletes data'
    $base = Join-Path $Work 'purge'
    $null = Install-Here -Base $base -Version '0.2.0'
    $result = Invoke-Cli -Base $base -ArgumentList @('uninstall', '--purge') -Stdin ''
    Check 'purge without --yes and without input is refused' { $result.ExitCode -ne 0 }
    Check 'refused purge kept data' { Test-Path -LiteralPath (Join-Path $base 'data') }
    Check 'refused purge kept the program' { Test-Path -LiteralPath (Join-Path $base 'bin\rag-mcp.cmd') }
    $result = Invoke-Cli -Base $base -ArgumentList @('uninstall', '--purge', '--yes')
    Check 'confirmed purge exits 0' { $result.ExitCode -eq 0 }
    Check 'purge removes data' { -not (Test-Path -LiteralPath (Join-Path $base 'data')) }
    Check 'purge removes config' { -not (Test-Path -LiteralPath (Join-Path $base 'config')) }

    Section 'paths with spaces survive install, update and uninstall'
    $base = Join-Path $Work 'space dir'
    $result = Install-Here -Base $base -Version '0.2.0'
    if ($result.ExitCode -eq 0) { Ok 'install with spaces in paths exits 0' } else {
        NotOk 'install with spaces in paths exits 0'
        Write-Output ($result.Output -replace '(?m)^', '    ')
    }
    Check 'spaced config path is discoverable' {
        (Invoke-Cli -Base $base -ArgumentList @('config', 'path') -NoConfigEnv).Output.Trim() -eq
        (Join-Path $base 'config\application.yml')
    }
    Check 'spaced install.env keeps the path quoted' {
        (Get-Content -LiteralPath (Join-Path $base 'config\install.env') -Raw) -match "RAG_MCP_CONFIG_DIR='"
    }
    $null = Invoke-Cli -Base $base -ArgumentList @('uninstall', '--yes')
    Check 'spaced uninstall keeps data' { Test-Path -LiteralPath (Join-Path $base 'data') }

    Section 'dry run makes no changes'
    $result = Install-Here -Base (Join-Path $Work 'dry') -Version '0.2.0' -Extra @('-DryRun')
    Check 'dry run reports' { $result.Output -match 'no changes made' }
    Check 'dry run creates nothing' { -not (Test-Path -LiteralPath (Join-Path $Work 'dry')) }

    Section 'the user PATH entry is added by default and removed on uninstall'
    $base = Join-Path $Work 'pathenv'
    $binDir = Join-Path $base 'bin'
    $savedUserPath = [Environment]::GetEnvironmentVariable('Path', 'User')
    try {
        $null = Install-Here -Base $base -Version '0.2.0' -WithPath
        Check 'user PATH contains the bin directory' {
            @(([Environment]::GetEnvironmentVariable('Path', 'User') -split ';') | Where-Object { $_ -eq $binDir }).Count -eq 1
        }
        $null = Install-Here -Base $base -Version '0.2.0' -WithPath
        Check 'the PATH entry is idempotent' {
            @(([Environment]::GetEnvironmentVariable('Path', 'User') -split ';') | Where-Object { $_ -eq $binDir }).Count -eq 1
        }
        $null = Invoke-Cli -Base $base -ArgumentList @('uninstall', '--yes')
        Check 'uninstall removes the PATH entry' {
            @(([Environment]::GetEnvironmentVariable('Path', 'User') -split ';') | Where-Object { $_ -eq $binDir }).Count -eq 0
        }
        $noPathBase = Join-Path $Work 'nopath'
        $null = Install-Here -Base $noPathBase -Version '0.2.0' -WithPath -Extra @('-NoPath')
        Check '-NoPath skips the PATH entry' {
            @(([Environment]::GetEnvironmentVariable('Path', 'User') -split ';') | Where-Object { $_ -eq (Join-Path $noPathBase 'bin') }).Count -eq 0
        }
    } finally {
        [Environment]::SetEnvironmentVariable('Path', $savedUserPath, 'User')
    }

    Section 'logon task is registered and removed'
    $base = Join-Path $Work 'service'
    $result = Install-Here -Base $base -Version '0.2.0' -Extra @('-Service')
    if ($result.ExitCode -eq 0) { Ok 'install with -Service exits 0' } else {
        NotOk 'install with -Service exits 0'
        Write-Output ($result.Output -replace '(?m)^', '    ')
    }
    $task = Get-ScheduledTask -TaskName 'rag-mcp' -ErrorAction SilentlyContinue
    Check 'logon task exists' { [bool]$task }
    if ($task) {
        Check 'task has a logon trigger' { @($task.Triggers | Where-Object { $_.CimClass.CimClassName -eq 'MSFT_TaskLogonTrigger' }).Count -eq 1 }
        Check 'task runs with least privilege' {
            @('LeastPrivilege', 'Limited') -contains "$($task.Principal.RunLevel)"
        }
        $xml = Export-ScheduledTask -TaskName 'rag-mcp'
        Check 'task XML runs __serve' { $xml -match '__serve' }
    }
    $null = Invoke-Cli -Base $base -ArgumentList @('uninstall', '--yes')
    Check 'uninstall removes the task' { -not [bool](Get-ScheduledTask -TaskName 'rag-mcp' -ErrorAction SilentlyContinue) }
}
catch {
    NotOk "test harness error: $($_.Exception.Message)"
    Write-Output $_.ScriptStackTrace
}
finally {
    if ($env:KEEP_TEST_DIR -eq '1') {
        Write-Output "tests: kept $Work"
    } else {
        Remove-Item -LiteralPath $Work -Recurse -Force -ErrorAction SilentlyContinue
    }
}

Write-Output ''
Write-Output "$Pass passed, $Fail failed"
if ($Fail -gt 0) { exit 1 }
exit 0
