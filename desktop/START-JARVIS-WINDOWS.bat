@echo off
title J.A.R.V.I.S. - Original Stark Edition
cd /d "%~dp0"
echo ============================================
echo   J.A.R.V.I.S. - ORIGINAL STARK EDITION
echo ============================================
where python >nul 2>nul
if %errorlevel%==0 (
  python jarvis_server.py
  goto :end
)
where py >nul 2>nul
if %errorlevel%==0 (
  py -3 jarvis_server.py
  goto :end
)
echo [!] Python 3 was not found. Opening Portable Offline Mode...
start "" "%~dp0static\index.html"
pause
:end
