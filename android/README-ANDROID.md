# J.A.R.V.I.S. Shield v3.0 — Full Personal Android 16 App

Built for **Android 16 (`targetSdk 36`, `minSdk 24`) / realme UI 7.0 (Realme Narzo 70x 5G)**.

## Download & Install
1. Download **`JARVIS-Stark-Shield-v3-Android16.apk`** (93 KB, signed `v1 + v2 + v3`).
2. On realme UI 7.0:
   - **Settings → Security and privacy → More security and privacy → Installation sources** → allow **My Files** (or Chrome).
   - If **Advanced Protection → Device protection** is ON, toggle it OFF temporarily to install, then turn it back ON right afterward.
   - Tap **`More details` → `Install anyway`** on Google Play Protect's self-signed warning.
3. Open **J.A.R.V.I.S.** — upgrading from v1/v2 preserves your data automatically (same signing key & package ID).

## What's Included in v3.0-SHIELD (6 Tabs)
- **`CORE`:** Golden *Age of Ultron* Neural Matrix Orb ↔ 3D Arc Reactor, real Battery/RAM/Storage telemetry, Shield Score shortcut, native voice (`TAP TO SPEAK`), `TORCH`, `CAMERA`, `DIAL`, `ALARM`, `CALC`, `WHATS`, `VIDEO`, `MAPS`, `LOCK`, `PRIVACY`, `SOS 112` (opens dialer only).
- **`CHAT`:** Natural commands including `security scan`, `lock app`, `privacy on/off`, `open vault`, `check link https://...`, `generate password`, `turn on flashlight`, `set alarm 7:30`, math, timers, tasks.
- **`SHIELD` (Full Advanced Protection Suite):**
  - **Live 0–100 Phone Security Score** checking Screen Lock/PIN, USB Debugging (ADB), Developer Options, `FLAG_SECURE` Screenshot Shield, AES-256 Vault status, Network/VPN tunnel, and Android OS patch level.
  - **Biometric / Device Credential Lock (`BiometricPrompt`)** with opaque lock screen, optional Lock on Launch, and intruder failed-attempt alert log.
  - **Screenshot & Recents Blocker (`FLAG_SECURE`)** toggle.
  - **Hardware-Backed `AndroidKeyStore` AES-256-GCM Private Vault** (`android:allowBackup="false"`, zero cloud uploads).
  - **Suspicious Link / Phishing Scanner** (HTTP check, IP hosts, `@` tricks, punycode `xn--`, risky TLDs, lure keywords, subdomain depth).
  - **Cryptographic Password Generator** (`crypto.getRandomValues`, 20 chars, ~122 bits entropy) + copy button.
  - **Quick Safety Shortcuts** (`SECURITY`, `PRIVACY`, `VPN`, `APP INFO`, `SOS 112`).
- **`SUIT`:** Interactive armor schematic diagnostics (`SIM IMPACT`, `NANO REPAIR`) + power routing.
- **`RADAR`:** Touch-draggable 3D holographic Earth globe with Mark suit dispatch arcs.
- **`OPS`:** Persistent tasks, timers, safe math solver, and field notes.

## Minimal Permissions
- `INTERNET`, `ACCESS_NETWORK_STATE`, `VIBRATE`, `USE_BIOMETRIC`, `SET_ALARM`.
- No contacts, SMS, location, background mic, storage, or accessibility access.
