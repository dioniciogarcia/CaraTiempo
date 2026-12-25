@echo off
cd /d "%~dp0"
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0SETUP-SIGNING.ps1"
if errorlevel 1 echo Signing setup stopped. Read the error above; do not generate a replacement key.
pause
