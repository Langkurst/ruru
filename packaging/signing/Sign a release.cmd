@echo off
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0ruru-signing.ps1" sign
echo.
pause
