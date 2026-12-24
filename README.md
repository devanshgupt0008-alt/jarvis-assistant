# J.A.R.V.I.S. — Personal Voice & Security Assistant

Created by **Devansh Gupta** ([`@devanshgupt0008-alt`](https://github.com/devanshgupt0008-alt)) • Licensed under the **[MIT License](./LICENSE)**.

## Highlights (`v5.9.4-PERKEY` / Desktop HTTPS `v13.4-PERKEY`)

- **Compulsory Unique Per-User Personal Keys:** Every user generates/receives their own unique `JVS-XXXX-XXXX-XXXX-XXXX` key (hashed with `PBKDF2-SHA256`, duplicates rejected with `HTTP 409`, supports rotation & key sign-in).
- **3-Layer Defense & Zero-AI Firewall:**
  - Android: Air-Gap Offline Lockdown **ON by default**, `cleartextTrafficPermitted="false"`, WebView locked to local assets, strict `https://github.com` host validation with redirects disabled, RSA-4096 cert self-check.
  - Desktop HTTPS (`jarvis_server.py --https`): TLS 1.2+, active `HTTP 403` blocking of AI crawlers & scanners, expanded `/robots.txt`, cross-site Origin Shield, `Cache-Control: no-store`, optional `--access-pin`.
- **End-to-End Encryption (`AES-256-GCM`) & GitHub API Sign-In:** Zero-knowledge client-side vault encryption and real GitHub API verification (`api.github.com/user`). No Google Sign-In.
- **Strict Push-to-Talk Microphone:** Mic stays **OFF** until you tap `SPEAK TO TALK`, then turns **OFF** before speaking replies.
- **4 Original Hindi/Hinglish Voice Style Presets:** `Hi-Tech Hero (HI)`, `Tapori Dost (Hinglish)`, `Heavy Action (HI)`, and `Angry Elder (HI)` using offline TTS modulation (inspired archetypes, not real actor voices).
- **Transparent Access & Suspicious-Search Audit Log + 2nd-Phone Alerts:** Logs access time, route, user label, client IP, and categorized unsafe query blocks (`SQL_INJECTION`, `XSS_SCRIPT`, `PATH_TRAVERSAL`, `COMMAND_INJECTION`, `PHISHING_URL`) — never logs passwords, OTPs, tokens, or E2EE notes. View at `/alerts` or push via `--alert-webhook https://ntfy.sh/YOUR-PRIVATE-TOPIC`.

## Verified Downloads

| File | Size | SHA-256 |
|---|---|---|
| [`downloads/JARVIS-AI-v5.9.4-PerKey-Android16.apk`](./downloads/JARVIS-AI-v5.9.4-PerKey-Android16.apk) | `296,027` B | `c9f04ba455043d3e99e011661461204387d23852a10d0c83f0cf53d71d801cde` |
| [`downloads/JARVIS-Stark-Edition-HTTPS-v13.4.zip`](./downloads/JARVIS-Stark-Edition-HTTPS-v13.4.zip) | `569,186` B | `2aeaca2c54f94d9d4b737ee30ff40567c05d9572662371f425e9e1f09d8698a8` |
| [`downloads/SHA256SUMS.v5.9.4.txt`](./downloads/SHA256SUMS.v5.9.4.txt) | `207` B | Checksum manifest |

APK signing certificate SHA-256: `63c8bd2f6072cbda741f9b73774ceb6715338a2364308a9f6a7e32e2903d4a82` *(private signing keystore is intentionally excluded from this repository)*.

## Run Desktop HTTPS Server

```bash
cd desktop
python3 jarvis_server.py --https --lan \
  --alert-webhook https://ntfy.sh/YOUR-PRIVATE-TOPIC \
  --owner-alert-key YOUR-OWNER-KEY
```

- `/account` — Sign In / Sign Up / Unique Personal Key / GitHub API Sign-In / Add Photo
- `/voice` — Push-to-Talk Voice, Hindi/Hinglish Styles, E2EE Vault & Audit Log
- `/alerts` — Mobile-friendly Owner Alert Feed (auto-refresh every 5s)
- `/download` — Verified Download Portal

## Honest Limitations

- No software can guarantee "100% unhackable" protection.
- Voice presets are original archetype modulations via device/browser TTS (not real actor/celebrity voice clones).
- SMS OTP delivery and Facebook Login require configuring external provider credentials (`SMS_PROVIDER`, `FACEBOOK_APP_ID`, `FACEBOOK_APP_SECRET`).
- Local `--lan` HTTPS works on your Wi-Fi; public internet access requires hosting on a cloud HTTPS service.

## License & Security

- Licensed under the [MIT License](./LICENSE).
- See [SECURITY.md](./SECURITY.md) for private vulnerability reporting.
