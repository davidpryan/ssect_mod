@echo off
rem Starsector co-op setup for Windows. Double-click this file to set up step by step, or run it
rem from a Command Prompt with a command, for example:  coop-win.bat help
rem It runs coop-win.ps1 from the same folder with Windows PowerShell, which every Windows 10 and
rem 11 PC has. The script stays in this folder: nothing is installed system-wide.
setlocal
set "HERE=%~dp0"
if not exist "%HERE%coop-win.ps1" (
    echo STOP: coop-win.ps1 is not next to this file.
    echo Unzip the whole pack first: right-click the zip, Extract All, then run coop-win.bat from that folder.
    pause
    exit /b 1
)
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%HERE%coop-win.ps1" %*
set "CODE=%ERRORLEVEL%"
endlocal & exit /b %CODE%
