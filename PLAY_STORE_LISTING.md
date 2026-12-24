# Google Play Store Listing & Upload Pack

> **Note:** Publishing to Google Play requires **your own** Google Play Console developer account (\$25 one-time fee, identity verification). Use the ready-made copy, assets, and verified `.aab` bundle below.

## 1. Store Listing Copy (Ready to Paste)

- **App Name (≤ 30 chars):** `J.A.R.V.I.S. Voice Shield`
- **Short Description (≤ 80 chars):**  
  `Private push-to-talk voice assistant with E2EE vault, firewall & unique keys.`
- **Full Description (includes Learn More / About GitHub link):**

```text
J.A.R.V.I.S. is a private, local-first personal voice assistant created by Devansh Gupta (@devanshgupt0008-alt).

Key Features:
• Strict Push-to-Talk Microphone: stays OFF until you tap SPEAK TO TALK, then turns OFF automatically before replies.
• Compulsory Unique Per-User Personal Keys: every user creates or receives their own unique key (hashed with PBKDF2-SHA256; duplicates rejected).
• 3-Layer Defense & Air-Gap Lockdown: Air-Gap offline mode is ON by default, HTTPS-only network policy, WebView asset lock, brute-force lockout, and runtime signing verification.
• End-to-End Encrypted Vault: client-side PBKDF2-SHA256 + AES-256-GCM encryption for private notes.
• Transparent Security Audit Log: visible security notice, blocked attack-pattern alerts (SQL injection, XSS, traversal, command injection, phishing URLs), with zero password/token/E2EE logging.
• 4 Original Hindi / Hinglish Voice Style Presets: Hi-Tech Hero (HI), Tapori Dost (Hinglish), Heavy Action (HI), and Angry Elder (HI) via offline device TTS modulation (original inspired styles, not real actor voices).
• Real GitHub API Sign-In: optional HTTPS sign-in verified directly via api.github.com/user with hardware Keystore token storage.

About / Learn More & Source Code (MIT License):
https://github.com/devanshgupt0008-alt/jarvis-assistant

Privacy Policy:
https://github.com/devanshgupt0008-alt/jarvis-assistant/blob/main/PRIVACY_POLICY.md

Security Policy & Vulnerability Reporting:
https://github.com/devanshgupt0008-alt/jarvis-assistant/blob/main/SECURITY.md

Developer: Devansh Gupta (@devanshgupt0008-alt)
```

## 2. Play Console URLs & Graphics

- **Website / Learn More URL:** `https://github.com/devanshgupt0008-alt/jarvis-assistant`
- **Privacy Policy URL:** `https://github.com/devanshgupt0008-alt/jarvis-assistant/blob/main/PRIVACY_POLICY.md`
- **App Icon (512×512 PNG):** `play-store/icon-512.png`
- **Feature Graphic (1024×500 PNG):** `play-store/feature-graphic-1024x500.png`
- **Upload Bundle:** `downloads/JARVIS-AI-v5.9.6-Final-Android16.aab` (`targetSdk 36`, `minSdk 24`)

## 3. Play Console Declarations to Complete

1. **Data Safety Form:** No ads, no analytics, no third-party data selling. Local storage only (plus optional user-initiated GitHub API sign-in).
2. **Foreground Service (`FOREGROUND_SERVICE_MICROPHONE`):** Select *Voice assistant / Audio interaction*, describe optional user-initiated hands-free wake notification with visible STOP button, and upload a short screen-recording demo if requested.
3. **Important Trademark Check Before Public Launch:**
   - Current package ID is `com.starkindustries.jarvis` (kept so your existing personal APK installs upgrade cleanly).
   - For a **public** Play Store listing, Google Play may flag trademarked movie names (`Stark Industries`, `J.A.R.V.I.S.`). Consider renaming the Play package ID (e.g., `io.github.devanshgupt0008alt.assistant`) and app title before public review.
4. **Google Play App Signing:** Enroll in Play App Signing when uploading the `.aab`. Use your existing private keystore as the **upload key** (never commit `*.jks` to GitHub).
5. **Closed Testing Requirement:** New personal Play Console accounts generally must complete a 14-day closed test with opted-in testers before production rollout.
