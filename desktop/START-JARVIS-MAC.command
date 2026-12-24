#!/bin/bash
cd "$(dirname "$0")"
if command -v python3 >/dev/null 2>&1; then
  exec python3 jarvis_server.py
else
  open "static/index.html"
fi
