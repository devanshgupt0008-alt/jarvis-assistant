@echo off
title J.A.R.V.I.S. HTTPS Server
cd /d "%~dp0"
python jarvis_server.py --https --lan --port 8443
pause
