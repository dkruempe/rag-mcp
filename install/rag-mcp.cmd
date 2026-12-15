@echo off
rem rag-mcp launcher for cmd.exe. The implementation is rag-mcp.ps1 next to
rem this file; keep both together. install.ps1 installs a copy in the bin
rem directory and adds rag-mcp.env so the CLI finds the configuration.
setlocal
set "SCRIPT_DIR=%~dp0"
if not exist "%SCRIPT_DIR%rag-mcp.ps1" (
    echo rag-mcp: ERROR: %SCRIPT_DIR%rag-mcp.ps1 is missing; reinstall rag-mcp. 1>&2
    exit /b 1
)
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%SCRIPT_DIR%rag-mcp.ps1" %*
exit /b %ERRORLEVEL%
