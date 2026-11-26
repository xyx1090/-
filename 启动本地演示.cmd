@echo off
setlocal
cd /d "%~dp0"
set "DENTAL_PWSH="
if exist "%ProgramFiles%\PowerShell\7\pwsh.exe" set "DENTAL_PWSH=%ProgramFiles%\PowerShell\7\pwsh.exe"
if not defined DENTAL_PWSH if exist "%LOCALAPPDATA%\Microsoft\PowerShell\7\pwsh.exe" set "DENTAL_PWSH=%LOCALAPPDATA%\Microsoft\PowerShell\7\pwsh.exe"
if not defined DENTAL_PWSH if exist "%USERPROFILE%\.cache\codex-runtimes\codex-primary-runtime\dependencies\native\powershell\pwsh.exe" set "DENTAL_PWSH=%USERPROFILE%\.cache\codex-runtimes\codex-primary-runtime\dependencies\native\powershell\pwsh.exe"
if not defined DENTAL_PWSH (
    for /f "delims=" %%P in ('where pwsh.exe 2^>nul') do if not defined DENTAL_PWSH set "DENTAL_PWSH=%%P"
)
if not defined DENTAL_PWSH (
    echo PowerShell 7 was not found. Install PowerShell 7, then run this file again.
    pause
    exit /b 1
)
if /i "%~1"=="--check" (
    echo PowerShell: "%DENTAL_PWSH%"
    echo Backend: "%~dp0scripts\dev\Start-Backend.ps1"
    exit /b 0
)
echo Starting the local dental demo. Keep this window open.
echo Dental Cloud website: http://127.0.0.1:8080/
echo Staff login: http://127.0.0.1:8080/web/staff-login.html
echo Patient mini program: open patient-miniprogram in WeChat DevTools.
echo Health: http://127.0.0.1:8080/api/v1/health
"%DENTAL_PWSH%" -NoProfile -File "%~dp0scripts\dev\Start-Backend.ps1" -Demo
set "DENTAL_EXIT=%ERRORLEVEL%"
echo Launcher finished. Exit code: %DENTAL_EXIT%
pause
exit /b %DENTAL_EXIT%
