# Privacy Policy — J.A.R.V.I.S. Personal Assistant

**Effective Date:** December 24, 2026  
**Developer / Founder:** Devansh Gupta ([`@devanshgupt0008-alt`](https://github.com/devanshgupt0008-alt))  
**Official Source & Learn More:** https://github.com/devanshgupt0008-alt/jarvis-assistant  
**License:** [MIT License](./LICENSE)

## 1. Local-First Privacy by Default
- **Air-Gap Offline Lockdown is ON by default** on Android. No outbound internet requests happen unless you explicitly turn Air-Gap OFF in the **SHIELD** tab.
- **No ads, no analytics SDKs, no third-party tracking.**
- **Zero-knowledge Vault:** Notes saved with an E2EE passphrase are encrypted client-side with `PBKDF2-SHA256` (100,000 iterations) + `AES-256-GCM` before storage.

## 2. Permissions Used
- **Microphone (`RECORD_AUDIO`):** Strict **Push-to-Talk** by default — the microphone stays OFF until you tap **SPEAK TO TALK**, and turns OFF automatically before replies are spoken.
- **Foreground Service (`FOREGROUND_SERVICE_MICROPHONE`):** Used only if you manually enable optional Auto-Wake mode (shows a persistent notification with a **STOP** button).
- **Notifications (`POST_NOTIFICATIONS`):** Shows optional background listening status controls.
- **Biometrics (`USE_BIOMETRIC`):** Used solely on-device for optional App Lock / Vault unlock.
- **Internet (`INTERNET` / `ACCESS_NETWORK_STATE`):** Used only when you turn Air-Gap OFF to check live knowledge summaries, weather, optional updates, or GitHub API Sign-In.

## 3. Data Stored Locally & Security Logs
- Account records, unique per-user Personal Access Keys (`PBKDF2-SHA256` hashed), optional profile photos, and encrypted vault blobs remain local on your device or your own self-hosted HTTPS server.
- For security against unauthorized access and attack probes, the app/server logs access timestamps, route/screen opened, user label (or `guest`), client IP (on self-hosted Desktop HTTPS server), failed login attempts, and flagged unsafe query categories (`SQL_INJECTION`, `XSS_SCRIPT`, `PATH_TRAVERSAL`, `COMMAND_INJECTION`, `PHISHING_URL`).
- **Never logged:** Passwords, OTP codes, Personal Access Keys, GitHub tokens, E2EE vault plaintext, or raw query text.

## 4. Third-Party Services (Optional, User-Initiated Only)
- If you sign in with **GitHub API**, the app contacts `https://api.github.com/user` and `https://avatars.githubusercontent.com` directly over TLS 1.3 (redirects disabled). Your token is encrypted in hardware Android Keystore and never echoed back to scripts.
- If you configure an optional **Desktop HTTPS alert webhook** (e.g., `ntfy.sh`), only non-secret alert category, timestamp, route, user label, and client IP are sent.

## 5. Contact & Data Deletion
You can delete your local account, clear security logs, or wipe your vault anytime directly inside the app (**Account → Delete** / **SHIELD → WIPE** / **CLEAR**).  
For privacy questions or vulnerability reports, see [SECURITY.md](./SECURITY.md) or visit https://github.com/devanshgupt0008-alt/jarvis-assistant.
