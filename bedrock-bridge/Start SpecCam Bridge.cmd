@echo off
title SpecCam Bridge
cd /d "%~dp0"

where node >nul 2>nul
if errorlevel 1 (
  echo Node.js is required. Install it from https://nodejs.org and run this again.
  pause
  exit /b 1
)

if not exist node_modules (
  echo First run - installing dependencies...
  call npm install --no-audit --no-fund
)

echo.
echo Opening the control panel in your browser...
start "" http://localhost:8777

node bridge.js
pause
