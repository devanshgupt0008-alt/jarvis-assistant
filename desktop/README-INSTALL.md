# J.A.R.V.I.S. — Original Stark Edition (v9.0)

Your downloadable, Tony Stark-inspired desktop AI assistant featuring:
- **Golden *Age of Ultron* Neural Matrix 3D Orb** (switchable with the **3D Arc Reactor Core**)
- **Helmet HUD Reticle & Live Compass Heading Tape**
- **Real OS System Telemetry** (CPU %, RAM GB/%, Disk Usage, Battery/Platform — live when launched via Python desktop server!)
- **Real Allowlisted Desktop & Web Launchers** (`open youtube`, `open github`, `open calculator`, `open files`, `search ...`)
- **Voice Output & Microphone Input** (Web Speech API, optional British voice preference, custom callsign!)
- **5 Themes / Suit Protocols** (`MK7` Cyan, `MK85` Gold-Titanium, `CMBT` Crimson, `STLT` Stealth Green, `LAB` Daylight Workshop)
- **Installable PWA** with Arc Reactor icon (`manifest.json`, `sw.js`, `icon-192.png`, `icon-512.png`)
- **Persistent Local Memory** saved automatically to `data/memory.json`

## Quick Start (Zero Mandatory Installs!)

### Windows
1. Extract `JARVIS-Stark-Edition.zip` to any folder (e.g., `Desktop\JARVIS`).
2. Double-click **`START-JARVIS-WINDOWS.bat`**.
3. If Python 3 is installed, J.A.R.V.I.S. launches in a **standalone desktop app window** with real CPU/RAM/Disk sensors and real app launchers. If Python isn't installed, it automatically falls back to Portable Offline Mode.

### macOS
1. Extract `JARVIS-Stark-Edition.zip`.
2. Right-click **`START-JARVIS-MAC.command`** → **Open** (or run `./START-JARVIS-MAC.command` in Terminal).

### Linux
1. Extract `JARVIS-Stark-Edition.zip`.
2. Run:
   ```bash
   chmod +x start-jarvis-linux.sh
   ./start-jarvis-linux.sh
   ```

### Optional Enhanced Sensors
For even more accurate cross-platform CPU/RAM/Battery telemetry:
```bash
pip install -r requirements-optional.txt
```

### Android / iOS / Any Device (Portable Mode)
Simply open **`JARVIS-Portable.html`** directly in Chrome, Edge, or Safari — zero setup required!
(Or click **`INSTALL`** inside the app when running on the local server to pin J.A.R.V.I.S. as a standalone PWA icon.)

## Privacy & Security
- The desktop server binds strictly to `127.0.0.1` (your machine only).
- All notes, tasks, and preferences stay local in `data/memory.json`.
- Desktop launchers use a strict allowlist (no arbitrary shell execution).
