#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
exec python3 jarvis_server.py --https --lan --port 8443
