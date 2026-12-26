@echo off
cd /d "%~dp0"
echo Updating CaraTiempo website and account backend v0.6.0...
echo Use the same Cloudflare account as your existing private-voice-room.
echo Do not deploy during an active call.
where npm >nul 2>nul
if errorlevel 1 goto failed
call npm install
if errorlevel 1 goto failed
call npx wrangler deploy
if errorlevel 1 goto failed
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0SETUP-ACCOUNTS.ps1"
if errorlevel 1 goto failed
echo Deployment complete. Open https://private-voice-room.dioniciogarcia.workers.dev/
pause
exit /b 0
:failed
echo Update or account setup failed. Send the error output to ChatGPT. Do not manually replace an existing ACCOUNT_PEPPER.
pause
exit /b 1
