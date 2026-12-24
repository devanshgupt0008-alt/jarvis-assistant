#!/usr/bin/env python3
"""
J.A.R.V.I.S. — Original Stark Edition Desktop Server & Launcher
Pure Python 3 standard library (zero mandatory dependencies).
Optional: `pip install psutil` for enhanced cross-platform CPU/RAM/battery telemetry.
"""
from __future__ import annotations

import argparse
import base64
import ctypes
import hashlib
import hmac
import json
import re
import secrets
import urllib.error
import urllib.request
import mimetypes
import os
import platform
import shutil
import socket
import ssl
import subprocess
import sys
import threading
import time
import urllib.parse
import webbrowser
from http import HTTPStatus
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from typing import Any

APP_VERSION = "13.4-PERKEY"
BASE_DIR = Path(__file__).resolve().parent
STATIC_DIR = BASE_DIR / "static"
DATA_DIR = BASE_DIR / "data"
MEMORY_FILE = DATA_DIR / "memory.json"
USERS_FILE = DATA_DIR / "users.json"
AVATARS_DIR = DATA_DIR / "avatars"
E2EE_DIR = DATA_DIR / "e2ee"
SEC_LOG_FILE = DATA_DIR / "security.log"
VERSION_FILE = STATIC_DIR / "version.json"
BOOT_TIME = time.time()

try:
    import psutil  # type: ignore
except Exception:
    psutil = None

_cpu_lock = threading.Lock()
_last_proc_stat: tuple[int, int] | None = None
_memory_lock = threading.Lock()
_auth_lock = threading.Lock()
_sessions: dict[str, dict[str, Any]] = {}   # sha256(token) -> {user_id, expires}
_otp_store: dict[str, dict[str, Any]] = {}  # phone -> {hash, expires, attempts}
_login_attempts: dict[str, list[float]] = {}
_is_https_mode = False
_firewall_active = True
_fw_blocked_count = 0
_fw_rate_map: dict[str, list[float]] = {}
_fw_ban_map: dict[str, float] = {}
_sec_log_lock = threading.Lock()
_voice_state_map: dict[str, dict[str, Any]] = {}
_access_pin = os.environ.get("JARVIS_ACCESS_PIN", "").strip()
_alert_webhook_url = os.environ.get("JARVIS_ALERT_WEBHOOK", "").strip()
_owner_alert_key = os.environ.get("JARVIS_OWNER_ALERT_KEY", "").strip()

FOUNDER_BIO = (
    "Devansh Gupta is the founder and creator of this personal J.A.R.V.I.S. AI assistant. "
    "Based in India, he envisioned a fast, private, voice-command assistant built around "
    "push-to-talk privacy, unique per-user keys, end-to-end encryption, 3-layer firewall protection, and complete personal security."
)
ANDROID_TARGET_VER = "5.9.4-PERKEY"
ANDROID_TARGET_CODE = 20

_FW_BAD_PATTERNS = re.compile(
    r"(\.\./|\.\.\\%5c|%2e%2e|<script|javascript:|union\s+select|;\s*rm\s+-rf|\x00|\$\(|`[^`]+`)",
    re.IGNORECASE,
)
_SUSPICIOUS_RULES: list[tuple[str, re.Pattern[str]]] = [
    ("SQL_INJECTION", re.compile(r"(union\s+select|'\s*or\s+1\s*=\s*1|drop\s+table|;\s*delete\s+from)", re.IGNORECASE)),
    ("XSS_SCRIPT", re.compile(r"(<script\b|onerror\s*=|onload\s*=|javascript:|vbscript:)", re.IGNORECASE)),
    ("PATH_TRAVERSAL", re.compile(r"(\.\./|\.\.\\|%2e%2e|/etc/passwd|cmd\.exe|powershell|system32)", re.IGNORECASE)),
    ("COMMAND_INJECTION", re.compile(r"(;\s*rm\s+-rf|\$\([^)]+\)|`[^`]+`|\x00)", re.IGNORECASE)),
    ("PHISHING_URL", re.compile(r"(http://\d{1,3}(?:\.\d{1,3}){3}|https?://[^/\s]*@|xn--)", re.IGNORECASE)),
]
_AI_BOT_UA_RE = re.compile(
    r"(GPTBot|ChatGPT-User|OAI-SearchBot|ClaudeBot|Claude-Web|anthropic-ai|Google-Extended|"
    r"CCBot|PerplexityBot|Bytespider|Amazonbot|Applebot-Extended|Meta-ExternalAgent|"
    r"Meta-ExternalFetcher|cohere-ai|Diffbot|Scrapy|sqlmap|nikto|nmap|acunetix|masscan|zgrab|dirbuster)",
    re.IGNORECASE,
)


def _classify_suspicious_query(text: str) -> str:
    s = str(text or "")
    for cat, pat in _SUSPICIOUS_RULES:
        if pat.search(s):
            return cat
    return ""


def _dispatch_owner_alert(entry: dict[str, Any]) -> None:
    """Async non-secret HTTPS webhook push (e.g. ntfy.sh private topic or owner endpoint)."""
    url = _alert_webhook_url
    if not url:
        return
    try:
        pu = urllib.parse.urlparse(url)
        if pu.scheme != "https" or not pu.hostname or pu.username is not None:
            return
    except Exception:
        return

    def _send() -> None:
        try:
            ctx = ssl.create_default_context()
            ctx.minimum_version = ssl.TLSVersion.TLSv1_2
            host_l = (pu.hostname or "").lower()
            if "ntfy.sh" in host_l:
                body = f"[{entry['tag']}] {entry['msg']} | who={entry['who']} | route={entry['route']} | ip={entry['ip']} | {entry['ts']}".encode("utf-8")
                hdrs = {"Title": f"JARVIS Alert: {entry['tag']}", "Priority": "high", "Content-Type": "text/plain; charset=utf-8"}
            else:
                body = json.dumps({
                    "app": "JARVIS-HTTPS",
                    "event": entry["tag"],
                    "level": entry["level"],
                    "message": entry["msg"],
                    "who": entry["who"],
                    "route": entry["route"],
                    "ip": entry["ip"],
                    "ts": entry["ts"],
                }).encode("utf-8")
                hdrs = {"Content-Type": "application/json", "User-Agent": f"JARVIS-Alert/{APP_VERSION}"}
            req = urllib.request.Request(url, data=body, headers=hdrs, method="POST")
            with urllib.request.urlopen(req, context=ctx, timeout=5) as _:
                pass
        except Exception:
            pass

    threading.Thread(target=_send, daemon=True).start()


def _audit(tag: str, msg: str, level: str = "VERIFIED", ip: str = "", who: str = "", route: str = "") -> None:
    entry = {
        "ts": time.strftime("%Y-%m-%d %H:%M:%S"),
        "tag": tag[:18],
        "level": level,
        "msg": str(msg)[:240],
        "ip": ip[:45],
        "who": str(who or "system")[:40],
        "route": str(route)[:60],
    }
    DATA_DIR.mkdir(parents=True, exist_ok=True)
    with _sec_log_lock:
        try:
            lines: list[str] = []
            if SEC_LOG_FILE.exists():
                lines = SEC_LOG_FILE.read_text(encoding="utf-8", errors="ignore").splitlines()[-199:]
            lines.append(json.dumps(entry, ensure_ascii=False))
            SEC_LOG_FILE.write_text("\n".join(lines) + "\n", encoding="utf-8")
            os.chmod(SEC_LOG_FILE, 0o600)
        except Exception:
            pass
    if level == "ALERT" and _alert_webhook_url:
        _dispatch_owner_alert(entry)


def _read_audit_logs(limit: int = 50) -> list[dict[str, Any]]:
    with _sec_log_lock:
        if not SEC_LOG_FILE.exists():
            return []
        try:
            lines = SEC_LOG_FILE.read_text(encoding="utf-8", errors="ignore").splitlines()[-limit:]
            out: list[dict[str, Any]] = []
            for ln in lines:
                try:
                    out.append(json.loads(ln))
                except Exception:
                    continue
            return out
        except Exception:
            return []


def _firewall_check(route: str, query_str: str, client_ip: str, raw_body: str = "", user_agent: str = "") -> tuple[bool, int, str]:
    global _fw_blocked_count
    allow_env = os.environ.get("JARVIS_ALLOW_IPS", "").strip()
    if allow_env:
        allowed = {x.strip() for x in allow_env.split(",") if x.strip()}
        if client_ip not in allowed and client_ip not in ("127.0.0.1", "::1"):
            _fw_blocked_count += 1
            _audit("FIREWALL", f"Blocked non-allowlisted IP {client_ip}", "ALERT", client_ip)
            return False, 403, "Blocked by IP allowlist firewall."
    if not _firewall_active:
        return True, 200, ""
    if user_agent and _AI_BOT_UA_RE.search(user_agent):
        _fw_blocked_count += 1
        _audit("ZERO-AI", f"Blocked bot/scanner UA: {user_agent[:60]}", "ALERT", client_ip)
        return False, 403, "Blocked by Zero-AI / Anti-Crawler Firewall."
    now = time.time()
    with _auth_lock:
        ban_until = _fw_ban_map.get(client_ip, 0.0)
        if ban_until > now:
            _fw_blocked_count += 1
            return False, 429, "Temporarily blocked by firewall."
        hits = [t for t in _fw_rate_map.get(client_ip, []) if now - t < 60.0]
        hits.append(now)
        _fw_rate_map[client_ip] = hits
        if len(hits) > 120:
            _fw_ban_map[client_ip] = now + 300.0
            _fw_blocked_count += 1
            _audit("FIREWALL", f"Rate-limit temp ban for {client_ip}", "ALERT", client_ip)
            return False, 429, "Rate limit exceeded. Blocked for 5 minutes."

    # Inspect path + query + non-E2EE body for obvious attack signatures
    probe_target = urllib.parse.unquote(route + "?" + query_str)
    if _FW_BAD_PATTERNS.search(probe_target):
        _fw_blocked_count += 1
        _audit("FIREWALL", f"Blocked suspicious request path {route[:60]}", "ALERT", client_ip)
        return False, 403, "Blocked by J.A.R.V.I.S. Firewall (suspicious pattern)."
    if raw_body and not route.startswith("/api/e2ee/") and not route.startswith("/api/auth/photo"):
        if _FW_BAD_PATTERNS.search(raw_body):
            _fw_blocked_count += 1
            _audit("FIREWALL", f"Blocked suspicious payload on {route[:60]}", "ALERT", client_ip)
            return False, 403, "Blocked by J.A.R.V.I.S. Firewall (unsafe payload)."
    return True, 200, ""


def _load_version_info() -> dict[str, Any]:
    base: dict[str, Any] = {
        "ok": True,
        "desktop_version": APP_VERSION,
        "android_version": ANDROID_TARGET_VER,
        "android_version_code": ANDROID_TARGET_CODE,
        "update_available": False,
        "released_at": time.strftime("%Y-%m-%d"),
        "signer_sha256": "63c8bd2f6072cbda741f9b73774ceb6715338a2364308a9f6a7e32e2903d4a82",
        "downloads": [],
    }
    if VERSION_FILE.exists():
        try:
            loaded = json.loads(VERSION_FILE.read_text(encoding="utf-8"))
            if isinstance(loaded, dict):
                base.update(loaded)
                base["ok"] = True
                base["desktop_version"] = APP_VERSION
        except Exception:
            pass
    return base


def _style_voice_reply(reply: str, style: str) -> str:
    if style == "hero_hi":
        return f"Ji Boss! {reply} System ekdum tayyar hai."
    if style == "tapori_hi":
        return f"Arre bhai, tension mat le! {reply} Ek number kaam hai, bidu."
    if style == "heavy_hi":
        return f"Sun bhai... baat pakki hai. {reply} Hisaab seedha rakhta hoon."
    if style == "angry_hi":
        return f"Dhyan se suniye! {reply} Bina ijazat koi aage nahi badh sakta."
    return reply


def _answer_backend_voice(query: str, user_name: str = "Sir", style: str = "jarvis") -> dict[str, Any]:
    q = re.sub(r"\s+", " ", (query or "").strip())
    low = q.lower()
    if style not in ("jarvis", "hero_hi", "tapori_hi", "heavy_hi", "angry_hi"):
        style = "jarvis"
    if not q:
        return {"ok": True, "reply": _style_voice_reply(f"Yes, {user_name}? Mic stays off until you tap Speak to Talk.", style), "source": "voice", "style": style, "mic_should_be": False}

    # Founder bio (Devansh Gupta)
    if re.search(r"founder|devansh|who\s+(?:made|built|created|founded)\s+you|who\s+is\s+your\s+(?:owner|boss|creator)|tumhe\s+kisne\s+banaya|malik\s+kaun", low):
        return {"ok": True, "reply": _style_voice_reply(FOUNDER_BIO, style), "source": "founder", "style": style, "mic_should_be": False}
    if re.search(r"\b(update|latest\s+version|new\s+version|version)\b", low):
        v = _load_version_info()
        return {"ok": True, "reply": _style_voice_reply(f"Desktop server is {APP_VERSION}. Latest Android build is {v.get('android_version')}. Visit /download for verified checksums.", style), "source": "update", "style": style, "mic_should_be": False}
    if re.search(r"\b(security|firewall|shield|e2ee|encrypt|hack)\b", low):
        return {"ok": True, "reply": _style_voice_reply(f"3-Layer Defense active: HTTPS {'ON' if _is_https_mode else 'local'}, Zero-AI Bot Firewall {'ON' if _firewall_active else 'OFF'} ({_fw_blocked_count} blocked), AES-256-GCM E2EE vault active, and audit log enabled.", style), "source": "shield", "style": style, "mic_should_be": False}
    if re.search(r"^(hi|hello|hey|namaste)\b", low):
        return {"ok": True, "reply": _style_voice_reply(f"Hello, {user_name}. 3-Layer Shield is active and microphone stays off until your next tap.", style), "source": "greeting", "style": style, "mic_should_be": False}
    if re.search(r"\btime\b", low):
        return {"ok": True, "reply": _style_voice_reply(f"It is {time.strftime('%I:%M %p')}.", style), "source": "clock", "style": style, "mic_should_be": False}
    if re.search(r"\bdate\b|\btoday\b", low):
        return {"ok": True, "reply": _style_voice_reply(f"Today is {time.strftime('%A, %B %d, %Y')}.", style), "source": "clock", "style": style, "mic_should_be": False}

    return {"ok": True, "reply": _style_voice_reply(f"Received '{q}'. On Android, I run full device control, offline Air-Gap lockdown, and Hindi/Hinglish voice styles.", style), "source": "backend", "style": style, "mic_should_be": False}
MAX_AVATAR_BYTES = 2 * 1024 * 1024
SESSION_TTL_SEC = 7 * 24 * 3600
OTP_TTL_SEC = 300


def _norm_identifier(raw: str) -> tuple[str, str]:
    v = (raw or "").strip()
    if "@" in v:
        low = v.lower()
        if re.match(r"^[^@\s]+@[^@\s]+\.[^@\s]+$", low):
            return ("email", low)
        return ("", "")
    digits = re.sub(r"[^0-9+]", "", v)
    if digits.startswith("00"):
        digits = "+" + digits[2:]
    if len(re.sub(r"[^0-9]", "", digits)) == 10 and not digits.startswith("+"):
        digits = "+91" + digits
    if re.match(r"^\+[1-9][0-9]{7,14}$", digits):
        return ("phone", digits)
    return ("", "")


def _hash_password(pw: str, salt_hex: str | None = None) -> tuple[str, str]:
    salt = bytes.fromhex(salt_hex) if salt_hex else secrets.token_bytes(16)
    dk = hashlib.pbkdf2_hmac("sha256", pw.encode("utf-8"), salt, 200_000)
    return salt.hex(), dk.hex()


_KEY_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"


def _norm_personal_key(raw: str) -> str:
    return re.sub(r"[\s]+", "", str(raw or "")).upper()


def _key_fingerprint(raw: str) -> str:
    return hashlib.sha256(("jvs_fp:" + _norm_personal_key(raw)).encode("utf-8")).hexdigest()


def _gen_personal_key() -> str:
    chars = "".join(secrets.choice(_KEY_ALPHABET) for _ in range(16))
    return f"JVS-{chars[0:4]}-{chars[4:8]}-{chars[8:12]}-{chars[12:16]}"


def _mask_personal_key(raw: str) -> str:
    n = _norm_personal_key(raw)
    if len(n) <= 8:
        return "••••-••••"
    return f"{n[:4]}••••{n[-4:]}"


def _assign_unique_key(users: dict[str, Any], target_user: dict[str, Any], custom_key: str = "") -> str:
    """Assigns a unique per-user Personal Key (auto-generated or user-chosen). Raises ValueError on invalid/duplicate."""
    cand = custom_key.strip()
    if cand:
        norm = _norm_personal_key(cand)
        if len(norm) < 12 or len(norm) > 64:
            raise ValueError("Personal Key must be 12 to 64 characters.")
        fp = _key_fingerprint(cand)
        for uid, other in users.items():
            if uid != target_user["id"] and other.get("key_fp") == fp:
                raise ValueError("That Personal Key is already used by another account. Every user must have a unique key.")
        plain = cand
    else:
        plain = _gen_personal_key()
        for _ in range(10):
            fp = _key_fingerprint(plain)
            if not any(u.get("key_fp") == fp for uid, u in users.items() if uid != target_user["id"]):
                break
            plain = _gen_personal_key()
        fp = _key_fingerprint(plain)
    k_salt, k_hash = _hash_password(_norm_personal_key(plain))
    target_user["key_salt"] = k_salt
    target_user["key_hash"] = k_hash
    target_user["key_fp"] = fp
    target_user["key_masked"] = _mask_personal_key(plain)
    return plain


def _find_user_by_key(raw_key: str) -> dict[str, Any] | None:
    norm = _norm_personal_key(raw_key)
    if len(norm) < 12:
        return None
    fp = _key_fingerprint(raw_key)
    with _auth_lock:
        users = _load_users()
        cand_user = next((u for u in users.values() if u.get("key_fp") == fp), None)
    if not cand_user or not cand_user.get("key_salt") or not cand_user.get("key_hash"):
        return None
    _, cand_hash = _hash_password(norm, cand_user["key_salt"])
    return cand_user if hmac.compare_digest(cand_hash, cand_user["key_hash"]) else None


def _load_users() -> dict[str, Any]:
    DATA_DIR.mkdir(parents=True, exist_ok=True)
    if not USERS_FILE.exists():
        return {}
    try:
        data = json.loads(USERS_FILE.read_text(encoding="utf-8"))
        return data if isinstance(data, dict) else {}
    except Exception:
        return {}


def _save_users(users: dict[str, Any]) -> None:
    DATA_DIR.mkdir(parents=True, exist_ok=True)
    USERS_FILE.write_text(json.dumps(users, indent=2, ensure_ascii=False), encoding="utf-8")
    try:
        os.chmod(USERS_FILE, 0o600)
    except Exception:
        pass


def _public_user(u: dict[str, Any]) -> dict[str, Any]:
    av = u.get("avatar_file", "")
    return {
        "id": u["id"],
        "name": u.get("name", "User"),
        "identifier": u.get("identifier", ""),
        "kind": u.get("kind", "email"),
        "provider": u.get("provider", "local"),
        "avatar_url": f"/api/auth/avatar/{av}" if av else "",
        "has_personal_key": bool(u.get("key_hash")),
        "key_masked": u.get("key_masked", ""),
        "created_at": u.get("created_at", ""),
    }


def _issue_session(user_id: str) -> str:
    tok = secrets.token_urlsafe(32)
    h = hashlib.sha256(tok.encode("utf-8")).hexdigest()
    with _auth_lock:
        _sessions[h] = {"user_id": user_id, "expires": time.time() + SESSION_TTL_SEC}
    return tok


def _lookup_session(tok: str) -> dict[str, Any] | None:
    if not tok:
        return None
    h = hashlib.sha256(tok.encode("utf-8")).hexdigest()
    with _auth_lock:
        s = _sessions.get(h)
        if not s or s["expires"] < time.time():
            _sessions.pop(h, None)
            return None
        uid = s["user_id"]
        users = _load_users()
        u = users.get(uid)
        return _public_user(u) if u else None


def _rate_limited(key: str) -> bool:
    now = time.time()
    with _auth_lock:
        hits = [t for t in _login_attempts.get(key, []) if now - t < 300]
        _login_attempts[key] = hits
        return len(hits) >= 8


def _record_fail(key: str) -> None:
    now = time.time()
    with _auth_lock:
        hits = [t for t in _login_attempts.get(key, []) if now - t < 300]
        hits.append(now)
        _login_attempts[key] = hits
        if len(hits) >= 8 and ":" in key:
            ip = key.split(":", 1)[0]
            _fw_ban_map[ip] = now + 900.0
            _audit("LAYER3", f"15-min intruder ban for {ip} after repeated failures", "ALERT", ip)


def _save_avatar_data_url(user_id: str, data_url: str) -> str:
    if not data_url:
        return ""
    m = re.match(r"^data:image/(jpeg|jpg|png|webp);base64,([A-Za-z0-9+/=\s]+)$", data_url.strip())
    if not m:
        raise ValueError("Only JPEG, PNG, or WebP images are allowed.")
    ext = "jpg" if m.group(1) in ("jpeg", "jpg") else m.group(1)
    raw = base64.b64decode(m.group(2), validate=False)
    if len(raw) > MAX_AVATAR_BYTES:
        raise ValueError("Photo must be under 2 MB.")
    # Magic-byte verification
    ok_magic = (
        (ext == "jpg" and raw.startswith(b"\xff\xd8\xff"))
        or (ext == "png" and raw.startswith(b"\x89PNG\r\n\x1a\n"))
        or (ext == "webp" and raw[:4] == b"RIFF" and raw[8:12] == b"WEBP")
    )
    if not ok_magic:
        raise ValueError("Invalid image file contents.")
    AVATARS_DIR.mkdir(parents=True, exist_ok=True)
    for old in AVATARS_DIR.glob(f"{user_id}.*"):
        try:
            old.unlink()
        except Exception:
            pass
    fname = f"{user_id}.{ext}"
    (AVATARS_DIR / fname).write_bytes(raw)
    return fname


def _read_linux_cpu() -> float | None:
    global _last_proc_stat
    stat_path = Path("/proc/stat")
    if not stat_path.exists():
        return None
    try:
        line = stat_path.read_text(encoding="utf-8").splitlines()[0]
        parts = [int(x) for x in line.split()[1:9]]
        idle = parts[3] + (parts[4] if len(parts) > 4 else 0)
        total = sum(parts)
        with _cpu_lock:
            if _last_proc_stat is None:
                _last_proc_stat = (total, idle)
                return 0.0
            prev_total, prev_idle = _last_proc_stat
            _last_proc_stat = (total, idle)
        dt = total - prev_total
        di = idle - prev_idle
        if dt <= 0:
            return 0.0
        return round(max(0.0, min(100.0, (1.0 - di / dt) * 100.0)), 1)
    except Exception:
        return None


def _read_ram() -> dict[str, Any]:
    if psutil is not None:
        vm = psutil.virtual_memory()
        return {
            "total_gb": round(vm.total / (1024 ** 3), 2),
            "used_gb": round(vm.used / (1024 ** 3), 2),
            "percent": round(vm.percent, 1),
        }
    meminfo = Path("/proc/meminfo")
    if meminfo.exists():
        try:
            vals: dict[str, int] = {}
            for line in meminfo.read_text(encoding="utf-8").splitlines():
                if ":" in line:
                    k, v = line.split(":", 1)
                    vals[k.strip()] = int(v.strip().split()[0])  # kB
            total_kb = vals.get("MemTotal", 0)
            avail_kb = vals.get("MemAvailable", vals.get("MemFree", 0))
            if total_kb > 0:
                used_kb = max(0, total_kb - avail_kb)
                return {
                    "total_gb": round(total_kb / (1024 ** 2), 2),
                    "used_gb": round(used_kb / (1024 ** 2), 2),
                    "percent": round((used_kb / total_kb) * 100.0, 1),
                }
        except Exception:
            pass
    if sys.platform.startswith("win"):
        try:
            class MEMORYSTATUSEX(ctypes.Structure):
                _fields_ = [
                    ("dwLength", ctypes.c_ulong),
                    ("dwMemoryLoad", ctypes.c_ulong),
                    ("ullTotalPhys", ctypes.c_ulonglong),
                    ("ullAvailPhys", ctypes.c_ulonglong),
                    ("ullTotalPageFile", ctypes.c_ulonglong),
                    ("ullAvailPageFile", ctypes.c_ulonglong),
                    ("ullTotalVirtual", ctypes.c_ulonglong),
                    ("ullAvailVirtual", ctypes.c_ulonglong),
                    ("sullAvailExtendedVirtual", ctypes.c_ulonglong),
                ]
            stat = MEMORYSTATUSEX()
            stat.dwLength = ctypes.sizeof(MEMORYSTATUSEX)
            if ctypes.windll.kernel32.GlobalMemoryStatusEx(ctypes.byref(stat)):  # type: ignore[attr-defined]
                total = stat.ullTotalPhys
                used = max(0, total - stat.ullAvailPhys)
                return {
                    "total_gb": round(total / (1024 ** 3), 2),
                    "used_gb": round(used / (1024 ** 3), 2),
                    "percent": float(stat.dwMemoryLoad),
                }
        except Exception:
            pass
    return {"total_gb": None, "used_gb": None, "percent": None}


def _read_battery() -> dict[str, Any] | None:
    if psutil is not None:
        try:
            b = psutil.sensors_battery()
            if b is not None:
                return {"percent": round(b.percent, 0), "plugged": bool(b.power_plugged)}
        except Exception:
            pass
    ps_dir = Path("/sys/class/power_supply")
    if ps_dir.exists():
        for entry in ps_dir.glob("BAT*"):
            cap = entry / "capacity"
            st = entry / "status"
            if cap.exists():
                try:
                    pct = float(cap.read_text(encoding="utf-8").strip())
                    status = st.read_text(encoding="utf-8").strip().lower() if st.exists() else ""
                    return {"percent": pct, "plugged": status in ("charging", "full")}
                except Exception:
                    continue
    return None


def get_system_telemetry() -> dict[str, Any]:
    disk_root = Path(os.environ.get("SystemDrive", "C:\\") if sys.platform.startswith("win") else "/")
    try:
        du = shutil.disk_usage(str(disk_root))
        disk = {
            "total_gb": round(du.total / (1024 ** 3), 1),
            "used_gb": round(du.used / (1024 ** 3), 1),
            "free_gb": round(du.free / (1024 ** 3), 1),
            "percent": round((du.used / du.total) * 100.0, 1) if du.total else 0.0,
        }
    except Exception:
        disk = {"total_gb": None, "used_gb": None, "free_gb": None, "percent": None}

    cpu_pct: float | None = None
    if psutil is not None:
        try:
            cpu_pct = round(float(psutil.cpu_percent(interval=None)), 1)
        except Exception:
            cpu_pct = None
    if cpu_pct is None:
        cpu_pct = _read_linux_cpu()

    return {
        "mode": "desktop",
        "version": APP_VERSION,
        "os": f"{platform.system()} {platform.release()}",
        "machine": platform.machine(),
        "hostname": platform.node(),
        "python": platform.python_version(),
        "cpu_cores": os.cpu_count() or 1,
        "cpu_percent": cpu_pct,
        "ram": _read_ram(),
        "disk": disk,
        "battery": _read_battery(),
        "uptime_sec": int(time.time() - BOOT_TIME),
        "psutil_active": psutil is not None,
        "timestamp": time.strftime("%Y-%m-%d %H:%M:%S"),
    }


def load_memory() -> dict[str, Any]:
    DATA_DIR.mkdir(parents=True, exist_ok=True)
    default_mem: dict[str, Any] = {
        "callsign": "Sir",
        "theme": "mk7",
        "coreVisual": "neural",
        "tasks": [
            {"id": 1, "title": "Inspect Mark LXXXV nanotech seal", "prio": "CRITICAL", "done": False},
            {"id": 2, "title": "Calibrate orbital relay telemetry", "prio": "ELEVATED", "done": False},
            {"id": 3, "title": "Archive flight test diagnostics", "prio": "ROUTINE", "done": True},
        ],
        "notes": "Workshop Log — Entry 001\n- J.A.R.V.I.S. Original Desktop Edition online.\n- Real host telemetry connected via local Python engine.",
    }
    with _memory_lock:
        if not MEMORY_FILE.exists():
            return default_mem
        try:
            data = json.loads(MEMORY_FILE.read_text(encoding="utf-8"))
            if isinstance(data, dict):
                default_mem.update(data)
            return default_mem
        except Exception:
            return default_mem


def save_memory(payload: dict[str, Any]) -> dict[str, Any]:
    DATA_DIR.mkdir(parents=True, exist_ok=True)
    allowed_keys = {"callsign", "theme", "coreVisual", "tasks", "notes"}
    current = load_memory()
    for k in allowed_keys:
        if k in payload:
            current[k] = payload[k]
    with _memory_lock:
        MEMORY_FILE.write_text(json.dumps(current, indent=2, ensure_ascii=False), encoding="utf-8")
    return current


def perform_safe_action(action: str, query: str = "") -> dict[str, Any]:
    """Strictly allowlisted desktop/web actions (no arbitrary shell execution)."""
    web_targets = {
        "open_youtube": ("https://www.youtube.com", "Opening YouTube, sir."),
        "open_google": ("https://www.google.com", "Opening Google."),
        "open_github": ("https://github.com", "Opening GitHub."),
        "open_gmail": ("https://mail.google.com", "Opening Gmail."),
        "open_wikipedia": ("https://www.wikipedia.org", "Opening Wikipedia knowledge base."),
    }
    if action in web_targets:
        url, msg = web_targets[action]
        webbrowser.open(url)
        return {"ok": True, "message": msg}

    if action == "search_web":
        clean_q = query.strip()[:200]
        if not clean_q:
            return {"ok": False, "message": "Please provide a search query."}
        url = "https://www.google.com/search?q=" + urllib.parse.quote_plus(clean_q)
        webbrowser.open(url)
        return {"ok": True, "message": f"Searching the web for '{clean_q}'."}

    if action == "open_calculator":
        try:
            if sys.platform.startswith("win"):
                subprocess.Popen(["calc.exe"])
            elif sys.platform == "darwin":
                subprocess.Popen(["open", "-a", "Calculator"])
            else:
                for cmd in ("gnome-calculator", "kcalc", "xcalc"):
                    if shutil.which(cmd):
                        subprocess.Popen([cmd])
                        break
                else:
                    return {"ok": False, "message": "No system calculator found; use the Workshop solver."}
            return {"ok": True, "message": "Launching system calculator."}
        except Exception as exc:
            return {"ok": False, "message": f"Could not launch calculator: {exc}"}

    if action == "open_files":
        try:
            target = str(BASE_DIR)
            if sys.platform.startswith("win"):
                os.startfile(target)  # type: ignore[attr-defined]
            elif sys.platform == "darwin":
                subprocess.Popen(["open", target])
            elif shutil.which("xdg-open"):
                subprocess.Popen(["xdg-open", target])
            else:
                return {"ok": False, "message": f"App directory: {target}"}
            return {"ok": True, "message": "Opening J.A.R.V.I.S. workspace folder."}
        except Exception as exc:
            return {"ok": False, "message": f"Could not open folder: {exc}"}

    return {"ok": False, "message": f"Action '{action}' is not in the allowlist."}


class JarvisHandler(BaseHTTPRequestHandler):
    def log_message(self, format: str, *args: Any) -> None:
        return  # Quiet console logs

    def _add_sec_headers(self) -> None:
        self.send_header("X-Content-Type-Options", "nosniff")
        self.send_header("X-Frame-Options", "DENY")
        self.send_header("Referrer-Policy", "no-referrer")
        self.send_header("Permissions-Policy", "microphone=(self), camera=(self)")
        self.send_header("Cross-Origin-Opener-Policy", "same-origin")
        self.send_header("Cross-Origin-Resource-Policy", "same-origin")
        self.send_header("X-Robots-Tag", "noindex, nofollow, noarchive, nosnippet, noai, noimageai")
        self.send_header("Content-Security-Policy", "default-src 'self' https:; img-src 'self' data: https:; style-src 'self' 'unsafe-inline'; script-src 'self' 'unsafe-inline'; connect-src 'self' https:;")
        if _is_https_mode:
            self.send_header("Strict-Transport-Security", "max-age=31536000; includeSubDomains")

    def _extract_token(self) -> str:
        auth = self.headers.get("Authorization", "")
        if auth.startswith("Bearer "):
            return auth[7:].strip()
        cookie = self.headers.get("Cookie", "")
        for part in cookie.split(";"):
            part = part.strip()
            if part.startswith("jarvis_session="):
                return part.split("=", 1)[1].strip()
        return ""

    def _send_json(self, code: int, data: dict[str, Any], set_token: str | None = None, clear_cookie: bool = False) -> None:
        raw = json.dumps(data, ensure_ascii=False).encode("utf-8")
        self.send_response(code)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(raw)))
        self.send_header("Cache-Control", "no-store")
        self._add_sec_headers()
        if set_token:
            sec = "; Secure" if _is_https_mode else ""
            self.send_header("Set-Cookie", f"jarvis_session={set_token}; Path=/; HttpOnly; SameSite=Strict; Max-Age={SESSION_TTL_SEC}{sec}")
        elif clear_cookie:
            self.send_header("Set-Cookie", "jarvis_session=; Path=/; HttpOnly; SameSite=Strict; Max-Age=0")
        self.end_headers()
        self.wfile.write(raw)

    def _read_json_raw(self) -> tuple[str, dict[str, Any], bool]:
        try:
            length = int(self.headers.get("Content-Length", "0") or 0)
        except ValueError:
            return "", {}, True
        if length > 4_000_000:
            return "", {}, True
        if length <= 0:
            return "", {}, False
        raw = self.rfile.read(length).decode("utf-8", errors="ignore")
        try:
            obj = json.loads(raw)
            return raw, (obj if isinstance(obj, dict) else {}), False
        except Exception:
            return raw, {}, False

    def _read_json(self) -> dict[str, Any]:
        _, obj, _ = self._read_json_raw()
        return obj

    def _pin_ok(self, route: str, query_str: str) -> bool:
        if not _access_pin:
            return True
        if route in ("/robots.txt", "/api/ping"):
            return True
        if self.headers.get("X-Jarvis-Pin", "").strip() == _access_pin:
            return True
        qs = urllib.parse.parse_qs(query_str)
        if qs.get("pin", [""])[0].strip() == _access_pin:
            return True
        cookie = self.headers.get("Cookie", "")
        for part in cookie.split(";"):
            part = part.strip()
            if part.startswith("jarvis_pin="):
                if secrets.compare_digest(part.split("=", 1)[1].strip(), hashlib.sha256(_access_pin.encode("utf-8")).hexdigest()):
                    return True
        if _lookup_session(self._extract_token()):
            return True
        return False

    def do_GET(self) -> None:
        global _fw_blocked_count
        parsed = urllib.parse.urlparse(self.path)
        route = parsed.path
        qstr = parsed.query or ""
        client_ip = self.client_address[0] if self.client_address else "local"
        ua = self.headers.get("User-Agent", "")
        fw_ok, fw_code, fw_msg = _firewall_check(route, qstr, client_ip, "", ua)
        if not fw_ok:
            return self._send_json(fw_code, {"ok": False, "error": fw_msg})

        if route == "/robots.txt":
            robots = (
                "User-agent: *\nDisallow: /\n"
                "User-agent: GPTBot\nDisallow: /\n"
                "User-agent: ChatGPT-User\nDisallow: /\n"
                "User-agent: OAI-SearchBot\nDisallow: /\n"
                "User-agent: Google-Extended\nDisallow: /\n"
                "User-agent: ClaudeBot\nDisallow: /\n"
                "User-agent: Claude-Web\nDisallow: /\n"
                "User-agent: anthropic-ai\nDisallow: /\n"
                "User-agent: CCBot\nDisallow: /\n"
                "User-agent: Bytespider\nDisallow: /\n"
                "User-agent: PerplexityBot\nDisallow: /\n"
                "User-agent: Amazonbot\nDisallow: /\n"
                "User-agent: Applebot-Extended\nDisallow: /\n"
                "User-agent: Meta-ExternalAgent\nDisallow: /\n"
                "User-agent: cohere-ai\nDisallow: /\n"
            ).encode("utf-8")
            self.send_response(HTTPStatus.OK)
            self.send_header("Content-Type", "text/plain; charset=utf-8")
            self.send_header("Content-Length", str(len(robots)))
            self._add_sec_headers()
            self.end_headers()
            self.wfile.write(robots)
            return
        if route.startswith("/api/") or route in ("/download", "/voice", "/account"):
            sec_site = self.headers.get("Sec-Fetch-Site", "").lower()
            if sec_site == "cross-site":
                _fw_blocked_count += 1
                _audit("LAYER1", f"Blocked cross-site request to {route}", "ALERT", client_ip)
                return self._send_json(HTTPStatus.FORBIDDEN, {"ok": False, "error": "Blocked by Layer 1 Origin Shield."})
        if not self._pin_ok(route, qstr):
            _fw_blocked_count += 1
            _audit("AUTH-GATE", f"Unauthorized access attempt to {route}", "ALERT", client_ip)
            return self._send_json(HTTPStatus.FORBIDDEN, {"ok": False, "error": "Access PIN required (pass ?pin=... or X-Jarvis-Pin header)."})
        if route == "/api/version":
            return self._send_json(HTTPStatus.OK, _load_version_info())
        if route == "/api/security/status":
            return self._send_json(HTTPStatus.OK, {
                "ok": True,
                "version": APP_VERSION,
                "verified": True,
                "https": _is_https_mode,
                "firewall_active": _firewall_active,
                "blocked_count": _fw_blocked_count,
                "e2ee_alg": "AES-256-GCM",
                "auth_kdf": "PBKDF2-SHA256 (200k)",
                "auto_log": True,
                "anti_ai_robots": True,
                "active_ai_bot_block": True,
                "pin_gate": bool(_access_pin),
                "push_to_talk_only": True,
                "layers": {
                    "layer1_network": "VERIFIED (Loopback/TLS 1.2+, Origin Shield, Active AI-Bot 403 Block, noai/robots.txt)",
                    "layer2_crypto": "VERIFIED (PBKDF2-SHA256 200k + E2EE AES-256-GCM + SameSite=Strict)",
                    "layer3_firewall": f"VERIFIED (Firewall {'ON' if _firewall_active else 'OFF'}, {_fw_blocked_count} blocked, Auto-Log ON)",
                },
                "founder": "Devansh Gupta",
            })
        if route == "/api/security/logs":
            user = _lookup_session(self._extract_token())
            if not user and client_ip not in ("127.0.0.1", "::1"):
                return self._send_json(HTTPStatus.UNAUTHORIZED, {"ok": False, "error": "Sign in required for security logs."})
            all_logs = _read_audit_logs(200)
            unique_ips = sorted({str(e.get("ip", "")) for e in all_logs if e.get("ip")})[:20]
            summary = {
                "total_events": len(all_logs),
                "total_opens": sum(1 for e in all_logs if e.get("tag") == "ACCESS"),
                "alerts": sum(1 for e in all_logs if e.get("level") == "ALERT"),
                "suspicious_searches": sum(1 for e in all_logs if e.get("tag") == "SUSPICIOUS"),
                "blocked_count": _fw_blocked_count,
                "unique_ips": unique_ips,
            }
            return self._send_json(HTTPStatus.OK, {"ok": True, "summary": summary, "logs": all_logs[-50:]})
        if route == "/api/security/alerts":
            user = _lookup_session(self._extract_token())
            req_ak = self.headers.get("X-Owner-Alert-Key", "").strip() or urllib.parse.parse_qs(qstr).get("alert_key", [""])[0].strip()
            ak_ok = bool(_owner_alert_key) and hmac.compare_digest(req_ak, _owner_alert_key)
            if not ak_ok and not user and client_ip not in ("127.0.0.1", "::1"):
                return self._send_json(HTTPStatus.UNAUTHORIZED, {"ok": False, "error": "Owner Alert Key or sign-in required."})
            all_logs = _read_audit_logs(200)
            alerts_only = [e for e in all_logs if e.get("level") == "ALERT"][-50:]
            unique_ips = sorted({str(e.get("ip", "")) for e in all_logs if e.get("ip")})[:20]
            summary = {
                "total_opens": sum(1 for e in all_logs if e.get("tag") == "ACCESS"),
                "alerts": sum(1 for e in all_logs if e.get("level") == "ALERT"),
                "suspicious_searches": sum(1 for e in all_logs if e.get("tag") == "SUSPICIOUS"),
                "blocked_count": _fw_blocked_count,
                "unique_ips": unique_ips,
                "webhook_configured": bool(_alert_webhook_url),
            }
            return self._send_json(HTTPStatus.OK, {"ok": True, "summary": summary, "alerts": alerts_only})
        if route == "/api/e2ee/vault":
            user = _lookup_session(self._extract_token())
            if not user:
                return self._send_json(HTTPStatus.UNAUTHORIZED, {"ok": False, "error": "Sign in required for E2EE vault."})
            vf = E2EE_DIR / f"{user['id']}.json"
            if not vf.is_file():
                return self._send_json(HTTPStatus.OK, {"ok": True, "vault": None})
            return self._send_json(HTTPStatus.OK, {"ok": True, "vault": json.loads(vf.read_text(encoding="utf-8"))})
        if route == "/api/voice/state":
            user = _lookup_session(self._extract_token())
            key = user["id"] if user else client_ip
            return self._send_json(HTTPStatus.OK, {"ok": True, "state": _voice_state_map.get(key, {"mic_on": False, "mode": "push"})})
        if route == "/api/ping":
            return self._send_json(HTTPStatus.OK, {"ok": True, "mode": "desktop", "version": APP_VERSION})
        if route == "/api/system":
            return self._send_json(HTTPStatus.OK, get_system_telemetry())
        if route == "/api/memory":
            return self._send_json(HTTPStatus.OK, load_memory())
        if route == "/api/auth/providers":
            return self._send_json(HTTPStatus.OK, {
                "ok": True,
                "https": _is_https_mode,
                "github": True,
                "github_oauth": bool(os.environ.get("GITHUB_CLIENT_ID") and os.environ.get("GITHUB_CLIENT_SECRET")),
                "facebook": bool(os.environ.get("FACEBOOK_APP_ID") and os.environ.get("FACEBOOK_APP_SECRET")),
                "sms": bool(os.environ.get("SMS_PROVIDER")),
            })
        if route == "/api/auth/me":
            user = _lookup_session(self._extract_token())
            if not user:
                return self._send_json(HTTPStatus.UNAUTHORIZED, {"ok": False, "error": "Not signed in."})
            return self._send_json(HTTPStatus.OK, {"ok": True, "user": user})
        if route.startswith("/api/auth/avatar/"):
            fname = route[len("/api/auth/avatar/"):]
            if not re.match(r"^[a-f0-9]{16,32}\.(jpg|png|webp)$", fname):
                return self._send_json(HTTPStatus.BAD_REQUEST, {"ok": False, "error": "Invalid avatar name."})
            av_path = (AVATARS_DIR / fname).resolve()
            if not str(av_path).startswith(str(AVATARS_DIR.resolve())) or not av_path.is_file():
                return self._send_json(HTTPStatus.NOT_FOUND, {"ok": False, "error": "Avatar not found."})
            raw = av_path.read_bytes()
            ct = "image/jpeg" if av_path.suffix == ".jpg" else f"image/{av_path.suffix[1:]}"
            self.send_response(HTTPStatus.OK)
            self.send_header("Content-Type", ct)
            self.send_header("Content-Length", str(len(raw)))
            self.send_header("Cache-Control", "private, max-age=300")
            self._add_sec_headers()
            self.end_headers()
            self.wfile.write(raw)
            return

        rel = {"/account": "account.html", "/voice": "voice.html", "/alerts": "alerts.html", "/download": "download.html", "/": "index.html", "": "index.html"}.get(route, route.lstrip("/"))
        if rel == "favicon.ico":
            rel = "icon.svg"
        target = (STATIC_DIR / rel).resolve()
        if not str(target).startswith(str(STATIC_DIR.resolve())) or not target.is_file():
            return self._send_json(HTTPStatus.NOT_FOUND, {"ok": False, "error": "Not found"})

        content = target.read_bytes()
        ctype, _ = mimetypes.guess_type(str(target))
        if target.suffix == ".js":
            ctype = "application/javascript; charset=utf-8"
        elif target.suffix == ".svg":
            ctype = "image/svg+xml"
        elif target.suffix == ".json":
            ctype = "application/manifest+json; charset=utf-8"
        elif target.suffix in (".html", ".css"):
            ctype = f"{ctype}; charset=utf-8"

        self.send_response(HTTPStatus.OK)
        self.send_header("Content-Type", ctype or "application/octet-stream")
        self.send_header("Content-Length", str(len(content)))
        if target.suffix == ".html":
            self.send_header("Cache-Control", "no-store")
            who_u = _lookup_session(self._extract_token())
            who_lbl = who_u["name"].split()[0] if who_u else "guest"
            _audit("ACCESS", "Opened page", "VERIFIED", client_ip, who=who_lbl, route=route or "/")
        self._add_sec_headers()
        if _access_pin and urllib.parse.parse_qs(qstr).get("pin", [""])[0].strip() == _access_pin:
            ph = hashlib.sha256(_access_pin.encode("utf-8")).hexdigest()
            sec = "; Secure" if _is_https_mode else ""
            self.send_header("Set-Cookie", f"jarvis_pin={ph}; Path=/; HttpOnly; SameSite=Strict; Max-Age=86400{sec}")
        self.end_headers()
        self.wfile.write(content)

    def do_POST(self) -> None:
        global _fw_blocked_count
        parsed = urllib.parse.urlparse(self.path)
        route = parsed.path
        qstr = parsed.query or ""
        client_ip = self.client_address[0] if self.client_address else "local"
        ua = self.headers.get("User-Agent", "")
        raw_body, body, too_big = self._read_json_raw()
        if too_big:
            _fw_blocked_count += 1
            _audit("FIREWALL", f"Rejected oversized payload on {route}", "ALERT", client_ip, route=route)
            return self._send_json(HTTPStatus.REQUEST_ENTITY_TOO_LARGE, {"ok": False, "error": "Payload too large."})
        fw_ok, fw_code, fw_msg = _firewall_check(route, qstr, client_ip, raw_body, ua)
        if not fw_ok:
            return self._send_json(fw_code, {"ok": False, "error": fw_msg})
        if route.startswith("/api/"):
            sec_site = self.headers.get("Sec-Fetch-Site", "").lower()
            if sec_site == "cross-site":
                _fw_blocked_count += 1
                _audit("LAYER1", f"Blocked cross-site POST to {route}", "ALERT", client_ip, route=route)
                return self._send_json(HTTPStatus.FORBIDDEN, {"ok": False, "error": "Blocked by Layer 1 Origin Shield."})
        if not self._pin_ok(route, qstr):
            _fw_blocked_count += 1
            _audit("AUTH-GATE", f"Unauthorized POST to {route}", "ALERT", client_ip, route=route)
            return self._send_json(HTTPStatus.FORBIDDEN, {"ok": False, "error": "Access PIN required."})

        if route == "/api/e2ee/vault":
            user = _lookup_session(self._extract_token())
            if not user:
                return self._send_json(HTTPStatus.UNAUTHORIZED, {"ok": False, "error": "Sign in required for E2EE vault."})
            if body.get("alg") != "AES-256-GCM" or not body.get("ct") or not body.get("iv") or not body.get("salt"):
                return self._send_json(HTTPStatus.BAD_REQUEST, {"ok": False, "error": "Expected client-encrypted AES-256-GCM payload."})
            E2EE_DIR.mkdir(parents=True, exist_ok=True)
            vf = (E2EE_DIR / f"{user['id']}.json").resolve()
            if not str(vf).startswith(str(E2EE_DIR.resolve())):
                return self._send_json(HTTPStatus.BAD_REQUEST, {"ok": False, "error": "Invalid user path."})
            vault_doc = {
                "v": 1, "alg": "AES-256-GCM", "kdf": "PBKDF2-SHA256",
                "iter": int(body.get("iter", 100000)),
                "salt": str(body["salt"])[:128], "iv": str(body["iv"])[:128],
                "ct": str(body["ct"])[:500_000],
                "updated_at": time.strftime("%Y-%m-%d %H:%M:%S"),
            }
            vf.write_text(json.dumps(vault_doc), encoding="utf-8")
            try:
                os.chmod(vf, 0o600)
            except Exception:
                pass
            _audit("E2EE", f"Stored AES-256-GCM ciphertext for {user['id'][:8]}", "VERIFIED", client_ip, who=user["name"].split()[0], route=route)
            return self._send_json(HTTPStatus.OK, {"ok": True, "updated_at": vault_doc["updated_at"]})

        if route == "/api/voice/state":
            user = _lookup_session(self._extract_token())
            key = user["id"] if user else client_ip
            mic_on = bool(body.get("mic_on", False))
            mode = str(body.get("mode", "push"))
            if mode not in ("push", "wake", "direct"):
                mode = "push"
            _voice_state_map[key] = {"mic_on": mic_on, "mode": mode, "updated_at": time.strftime("%H:%M:%S")}
            return self._send_json(HTTPStatus.OK, {"ok": True, "state": _voice_state_map[key]})

        if route == "/api/voice/ask":
            user = _lookup_session(self._extract_token())
            hdr_uk = self.headers.get("X-Jarvis-User-Key", "").strip()
            if not user and hdr_uk:
                user = _find_user_by_key(hdr_uk)
                if not user:
                    _fw_blocked_count += 1
                    _audit("AUTH-KEY", "Rejected invalid Personal Key on /api/voice/ask", "ALERT", client_ip, who="unknown", route=route)
                    return self._send_json(HTTPStatus.UNAUTHORIZED, {"ok": False, "error": "Invalid Personal Assistant Key. Create your own unique key at /account.", "mic_should_be": False})
            if not user:
                _audit("AUTH-KEY", "Blocked keyless /api/voice/ask access", "ALERT", client_ip, who="guest", route=route)
                return self._send_json(HTTPStatus.FORBIDDEN, {"ok": False, "error": "Unique Personal Key required. Sign up or create your own key at /account.", "mic_should_be": False})
            if not user.get("key_hash"):
                return self._send_json(HTTPStatus.FORBIDDEN, {"ok": False, "error": "Create your unique Personal Key at /account before using J.A.R.V.I.S.", "mic_should_be": False})
            uname = user["name"].split()[0]
            q = str(body.get("query", "")).strip()
            style = str(body.get("style", "jarvis")).strip()
            bad_cat = _classify_suspicious_query(q)
            if bad_cat:
                _fw_blocked_count += 1
                _audit("SUSPICIOUS", f"Blocked unsafe query ({bad_cat})", "ALERT", client_ip, who=uname, route=route)
                return self._send_json(HTTPStatus.OK, {"ok": False, "reply": _style_voice_reply(f"Blocked unsafe search pattern ({bad_cat}) and logged security alert.", style), "source": "firewall", "style": style, "flagged": bad_cat, "mic_should_be": False})
            key = user["id"]
            _voice_state_map[key] = {"mic_on": False, "mode": "push", "style": style, "last_query": q[:120], "updated_at": time.strftime("%H:%M:%S")}
            res = _answer_backend_voice(q, uname, style)
            _audit("VOICE", f"Question answered ({res['source']}, {res['style']})", "VERIFIED", client_ip, who=uname, route=route)
            return self._send_json(HTTPStatus.OK, res)

        if route == "/api/security/firewall/toggle":
            global _firewall_active
            user = _lookup_session(self._extract_token())
            if not user and client_ip not in ("127.0.0.1", "::1"):
                return self._send_json(HTTPStatus.UNAUTHORIZED, {"ok": False, "error": "Sign in required."})
            _firewall_active = bool(body.get("active", True))
            _audit("FIREWALL", f"Firewall set {'ON' if _firewall_active else 'OFF'}", "VERIFIED" if _firewall_active else "ALERT", client_ip)
            return self._send_json(HTTPStatus.OK, {"ok": True, "firewall_active": _firewall_active})

        if route == "/api/memory":
            updated = save_memory(body)
            return self._send_json(HTTPStatus.OK, {"ok": True, "memory": updated})
        if route == "/api/action":
            res = perform_safe_action(str(body.get("action", "")), str(body.get("query", "")))
            return self._send_json(HTTPStatus.OK, res)

        if route == "/api/auth/signup":
            name = str(body.get("name", "")).strip()[:60]
            kind, ident = _norm_identifier(str(body.get("identifier", "")))
            pw = str(body.get("password", ""))
            photo = str(body.get("photo_data_url", ""))
            custom_key = str(body.get("personal_key", "")).strip()
            if not name:
                return self._send_json(HTTPStatus.BAD_REQUEST, {"ok": False, "error": "Enter your name."})
            if not ident:
                return self._send_json(HTTPStatus.BAD_REQUEST, {"ok": False, "error": "Enter a valid email or mobile number (+91...)."})
            if len(pw) < 6:
                return self._send_json(HTTPStatus.BAD_REQUEST, {"ok": False, "error": "Password must be at least 6 characters."})
            with _auth_lock:
                users = _load_users()
                if any(u.get("identifier") == ident for u in users.values()):
                    return self._send_json(HTTPStatus.CONFLICT, {"ok": False, "error": "Account already exists. Sign in instead."})
                uid = secrets.token_hex(12)
                av_file = ""
                if photo:
                    try:
                        av_file = _save_avatar_data_url(uid, photo)
                    except ValueError as ve:
                        return self._send_json(HTTPStatus.BAD_REQUEST, {"ok": False, "error": str(ve)})
                salt_hex, hash_hex = _hash_password(pw)
                new_u: dict[str, Any] = {
                    "id": uid, "name": name, "identifier": ident, "kind": kind,
                    "provider": "local", "salt": salt_hex, "pw_hash": hash_hex,
                    "avatar_file": av_file, "created_at": time.strftime("%Y-%m-%d %H:%M:%S"),
                }
                try:
                    issued_key = _assign_unique_key(users, new_u, custom_key)
                except ValueError as ke:
                    return self._send_json(HTTPStatus.CONFLICT, {"ok": False, "error": str(ke)})
                users[uid] = new_u
                _save_users(users)
                pub = _public_user(new_u)
            tok = _issue_session(uid)
            _audit("AUTH", f"Account created with unique key ({ident})", "VERIFIED", client_ip, who=name.split()[0], route=route)
            return self._send_json(HTTPStatus.CREATED, {"ok": True, "token": tok, "user": pub, "personal_key": issued_key}, set_token=tok)

        if route == "/api/auth/key/rotate":
            user = _lookup_session(self._extract_token())
            if not user:
                return self._send_json(HTTPStatus.UNAUTHORIZED, {"ok": False, "error": "Sign in required to create or change your Personal Key."})
            custom_key = str(body.get("personal_key", "")).strip()
            with _auth_lock:
                users = _load_users()
                u = users.get(user["id"])
                if not u:
                    return self._send_json(HTTPStatus.NOT_FOUND, {"ok": False, "error": "User not found."})
                try:
                    issued_key = _assign_unique_key(users, u, custom_key)
                except ValueError as ke:
                    return self._send_json(HTTPStatus.CONFLICT, {"ok": False, "error": str(ke)})
                _save_users(users)
                pub = _public_user(u)
            _audit("AUTH-KEY", f"Rotated unique Personal Key ({u['key_masked']})", "VERIFIED", client_ip, who=u["name"].split()[0], route=route)
            return self._send_json(HTTPStatus.OK, {"ok": True, "personal_key": issued_key, "user": pub})

        if route == "/api/auth/key/verify":
            raw_k = str(body.get("personal_key", "")).strip()
            rkey = f"pk:{client_ip}"
            if _rate_limited(rkey):
                return self._send_json(HTTPStatus.TOO_MANY_REQUESTS, {"ok": False, "error": "Too many attempts. Wait 5 minutes."})
            if len(_norm_personal_key(raw_k)) < 12:
                return self._send_json(HTTPStatus.BAD_REQUEST, {"ok": False, "error": "Enter your unique Personal Key (12+ chars)."})
            match = _find_user_by_key(raw_k)
            if not match:
                _record_fail(rkey)
                _audit("AUTH-KEY", "Failed Personal Key sign-in", "ALERT", client_ip, who="unknown", route=route)
                return self._send_json(HTTPStatus.UNAUTHORIZED, {"ok": False, "error": "Personal Key not recognized."})
            tok = _issue_session(match["id"])
            _audit("AUTH-KEY", "Signed in with unique Personal Key", "VERIFIED", client_ip, who=match["name"].split()[0], route=route)
            return self._send_json(HTTPStatus.OK, {"ok": True, "token": tok, "user": _public_user(match)}, set_token=tok)

        if route == "/api/auth/login":
            kind, ident = _norm_identifier(str(body.get("identifier", "")))
            pw = str(body.get("password", ""))
            rkey = f"{client_ip}:{ident}"
            if _rate_limited(rkey):
                return self._send_json(HTTPStatus.TOO_MANY_REQUESTS, {"ok": False, "error": "Too many attempts. Wait 5 minutes."})
            if not ident or not pw:
                return self._send_json(HTTPStatus.BAD_REQUEST, {"ok": False, "error": "Enter email/phone and password."})
            with _auth_lock:
                users = _load_users()
                match = next((u for u in users.values() if u.get("identifier") == ident), None)
            if not match or not match.get("salt") or not match.get("pw_hash"):
                _record_fail(rkey)
                return self._send_json(HTTPStatus.UNAUTHORIZED, {"ok": False, "error": "Invalid credentials."})
            _, cand = _hash_password(pw, match["salt"])
            if not hmac.compare_digest(cand, match["pw_hash"]):
                _record_fail(rkey)
                _audit("AUTH", f"Failed login attempt ({ident})", "ALERT", client_ip)
                return self._send_json(HTTPStatus.UNAUTHORIZED, {"ok": False, "error": "Invalid credentials."})
            tok = _issue_session(match["id"])
            _audit("AUTH", f"Login verified ({ident})", "VERIFIED", client_ip)
            return self._send_json(HTTPStatus.OK, {"ok": True, "token": tok, "user": _public_user(match)}, set_token=tok)

        if route == "/api/auth/logout":
            tok = self._extract_token()
            if tok:
                with _auth_lock:
                    _sessions.pop(hashlib.sha256(tok.encode("utf-8")).hexdigest(), None)
            return self._send_json(HTTPStatus.OK, {"ok": True}, clear_cookie=True)

        if route == "/api/auth/photo":
            user = _lookup_session(self._extract_token())
            if not user:
                return self._send_json(HTTPStatus.UNAUTHORIZED, {"ok": False, "error": "Sign in required."})
            photo = str(body.get("photo_data_url", ""))
            with _auth_lock:
                users = _load_users()
                u = users.get(user["id"])
                if not u:
                    return self._send_json(HTTPStatus.NOT_FOUND, {"ok": False, "error": "User not found."})
                if not photo:
                    old = u.get("avatar_file", "")
                    if old:
                        try:
                            (AVATARS_DIR / old).unlink(missing_ok=True)
                        except Exception:
                            pass
                    u["avatar_file"] = ""
                else:
                    try:
                        u["avatar_file"] = _save_avatar_data_url(user["id"], photo)
                    except ValueError as ve:
                        return self._send_json(HTTPStatus.BAD_REQUEST, {"ok": False, "error": str(ve)})
                _save_users(users)
                pub = _public_user(u)
            return self._send_json(HTTPStatus.OK, {"ok": True, "user": pub})

        if route == "/api/auth/phone/send-otp":
            kind, phone = _norm_identifier(str(body.get("phone", "")))
            if kind != "phone":
                return self._send_json(HTTPStatus.BAD_REQUEST, {"ok": False, "error": "Enter a valid mobile number (e.g. +919876543210)."})
            if _rate_limited(f"otp:{client_ip}"):
                return self._send_json(HTTPStatus.TOO_MANY_REQUESTS, {"ok": False, "error": "Too many OTP requests. Try in 5 min."})
            _record_fail(f"otp:{client_ip}")
            code = f"{secrets.randbelow(900000) + 100000}"
            code_h = hashlib.sha256(f"{phone}:{code}".encode("utf-8")).hexdigest()
            with _auth_lock:
                _otp_store[phone] = {"hash": code_h, "expires": time.time() + OTP_TTL_SEC, "attempts": 0}
            if not os.environ.get("SMS_PROVIDER"):
                print(f"[J.A.R.V.I.S. LOCAL OTP] {phone} -> {code} (valid 5 min; set SMS_PROVIDER for real SMS)")
                return self._send_json(HTTPStatus.OK, {"ok": True, "dev_otp": code, "note": "Local dev OTP (no SMS gateway configured)."})
            return self._send_json(HTTPStatus.OK, {"ok": True, "note": "OTP queued via configured SMS provider."})

        if route == "/api/auth/phone/verify-otp":
            kind, phone = _norm_identifier(str(body.get("phone", "")))
            otp = re.sub(r"[^0-9]", "", str(body.get("otp", "")))
            name = str(body.get("name", "")).strip()[:60] or "Mobile User"
            if kind != "phone" or len(otp) != 6:
                return self._send_json(HTTPStatus.BAD_REQUEST, {"ok": False, "error": "Enter valid phone and 6-digit OTP."})
            with _auth_lock:
                rec = _otp_store.get(phone)
                if not rec or rec["expires"] < time.time():
                    _otp_store.pop(phone, None)
                    return self._send_json(HTTPStatus.UNAUTHORIZED, {"ok": False, "error": "OTP expired. Request a new code."})
                rec["attempts"] += 1
                if rec["attempts"] > 5:
                    _otp_store.pop(phone, None)
                    return self._send_json(HTTPStatus.TOO_MANY_REQUESTS, {"ok": False, "error": "Too many wrong OTP tries."})
                cand_h = hashlib.sha256(f"{phone}:{otp}".encode("utf-8")).hexdigest()
                if not hmac.compare_digest(cand_h, rec["hash"]):
                    return self._send_json(HTTPStatus.UNAUTHORIZED, {"ok": False, "error": "Wrong OTP code."})
                _otp_store.pop(phone, None)
                users = _load_users()
                match = next((u for u in users.values() if u.get("identifier") == phone), None)
                issued_key = ""
                if not match:
                    uid = secrets.token_hex(12)
                    match = {
                        "id": uid, "name": name, "identifier": phone, "kind": "phone",
                        "provider": "phone", "salt": "", "pw_hash": "", "avatar_file": "",
                        "created_at": time.strftime("%Y-%m-%d %H:%M:%S"),
                    }
                    issued_key = _assign_unique_key(users, match)
                    users[uid] = match
                    _save_users(users)
                pub = _public_user(match)
            tok = _issue_session(match["id"])
            resp_d: dict[str, Any] = {"ok": True, "token": tok, "user": pub}
            if issued_key:
                resp_d["personal_key"] = issued_key
            return self._send_json(HTTPStatus.OK, resp_d, set_token=tok)

        if route == "/api/auth/github":
            tok = str(body.get("token", "")).strip()
            if not tok or len(tok) < 12:
                return self._send_json(HTTPStatus.BAD_REQUEST, {"ok": False, "error": "Enter a valid GitHub Personal Access Token."})
            try:
                class _NoRedirect(urllib.request.HTTPRedirectHandler):
                    def redirect_request(self, req, fp, code, msg, headers, newurl):
                        return None
                gh_ctx = ssl.create_default_context()
                gh_ctx.minimum_version = ssl.TLSVersion.TLSv1_2
                gh_opener = urllib.request.build_opener(
                    urllib.request.HTTPSHandler(context=gh_ctx),
                    _NoRedirect(),
                )
                req = urllib.request.Request(
                    "https://api.github.com/user",
                    headers={
                        "Authorization": f"Bearer {tok}",
                        "Accept": "application/vnd.github+json",
                        "X-GitHub-Api-Version": "2022-11-28",
                        "User-Agent": f"JARVIS-HTTPS-Server/{APP_VERSION}",
                    },
                )
                with gh_opener.open(req, timeout=8) as r:
                    gh = json.loads(r.read().decode("utf-8"))
                login = str(gh.get("login", "")).strip()
                if not login:
                    return self._send_json(HTTPStatus.UNAUTHORIZED, {"ok": False, "error": "Invalid GitHub response."})
                email = str(gh.get("email") or f"{login}@users.noreply.github.com").lower()
                gname = str(gh.get("name") or login)[:60]
                av_url = str(gh.get("avatar_url") or "")
                with _auth_lock:
                    users = _load_users()
                    match = next((u for u in users.values() if u.get("provider") == "github" and u.get("gh_login") == login), None)
                    uid = match["id"] if match else secrets.token_hex(12)
                    av_file = match.get("avatar_file", "") if match else ""
                    parsed_av = urllib.parse.urlparse(av_url)
                    av_host = (parsed_av.hostname or "").lower()
                    if (
                        parsed_av.scheme == "https"
                        and parsed_av.username is None
                        and (av_host == "avatars.githubusercontent.com" or av_host.endswith(".githubusercontent.com"))
                    ):
                        try:
                            av_req = urllib.request.Request(av_url, headers={"User-Agent": f"JARVIS-HTTPS-Server/{APP_VERSION}"})
                            with gh_opener.open(av_req, timeout=6) as ar:
                                raw_img = ar.read(MAX_AVATAR_BYTES + 1)
                            if len(raw_img) <= MAX_AVATAR_BYTES:
                                ext = "png" if raw_img.startswith(b"\x89PNG\r\n\x1a\n") else ("jpg" if raw_img.startswith(b"\xff\xd8\xff") else "")
                                if ext:
                                    AVATARS_DIR.mkdir(parents=True, exist_ok=True)
                                    av_file = f"{uid}.{ext}"
                                    (AVATARS_DIR / av_file).write_bytes(raw_img)
                        except Exception:
                            pass
                    issued_key = ""
                    if not match:
                        match = {
                            "id": uid, "name": gname, "identifier": email, "kind": "github",
                            "provider": "github", "gh_login": login, "salt": "", "pw_hash": "",
                            "avatar_file": av_file, "created_at": time.strftime("%Y-%m-%d %H:%M:%S"),
                        }
                        issued_key = _assign_unique_key(users, match)
                    else:
                        match["name"] = gname
                        if av_file:
                            match["avatar_file"] = av_file
                        if not match.get("key_hash"):
                            issued_key = _assign_unique_key(users, match)
                    users[uid] = match
                    _save_users(users)
                    pub = _public_user(match)
                    pub["gh_login"] = login
                sess_tok = _issue_session(uid)
                _audit("AUTH", f"GitHub API login verified (@{login})", "VERIFIED", client_ip, who=gname.split()[0], route=route)
                resp_g: dict[str, Any] = {"ok": True, "token": sess_tok, "user": pub}
                if issued_key:
                    resp_g["personal_key"] = issued_key
                return self._send_json(HTTPStatus.OK, resp_g, set_token=sess_tok)
            except urllib.error.HTTPError as he:
                _audit("AUTH", f"GitHub API login failed (HTTP {he.code})", "ALERT", client_ip)
                return self._send_json(HTTPStatus.UNAUTHORIZED, {"ok": False, "error": f"GitHub API returned HTTP {he.code}."})
            except Exception as exc:
                return self._send_json(HTTPStatus.UNAUTHORIZED, {"ok": False, "error": f"GitHub verification failed: {exc}"})

        if route == "/api/auth/oauth/facebook":
            app_id = os.environ.get("FACEBOOK_APP_ID", "")
            app_secret = os.environ.get("FACEBOOK_APP_SECRET", "")
            access_tok = str(body.get("access_token", "")).strip()
            if not (app_id and app_secret):
                return self._send_json(HTTPStatus.NOT_IMPLEMENTED, {"ok": False, "error": "Set FACEBOOK_APP_ID and FACEBOOK_APP_SECRET env vars to enable Facebook Login."})
            if not access_tok:
                return self._send_json(HTTPStatus.BAD_REQUEST, {"ok": False, "error": "Missing Facebook access_token."})
            try:
                durl = f"https://graph.facebook.com/debug_token?input_token={urllib.parse.quote(access_tok)}&access_token={urllib.parse.quote(app_id + '|' + app_secret)}"
                with urllib.request.urlopen(durl, timeout=8) as r:
                    dbg = json.loads(r.read().decode("utf-8")).get("data", {})
                if not dbg.get("is_valid") or str(dbg.get("app_id")) != app_id:
                    return self._send_json(HTTPStatus.UNAUTHORIZED, {"ok": False, "error": "Invalid Facebook token."})
                murl = f"https://graph.facebook.com/me?fields=id,name,email&access_token={urllib.parse.quote(access_tok)}"
                with urllib.request.urlopen(murl, timeout=8) as r:
                    me = json.loads(r.read().decode("utf-8"))
                ident = str(me.get("email") or f"fb:{me.get('id')}").lower()
                fname = str(me.get("name", "Facebook User"))[:60]
                with _auth_lock:
                    users = _load_users()
                    match = next((u for u in users.values() if u.get("identifier") == ident), None)
                    if not match:
                        uid = secrets.token_hex(12)
                        match = {"id": uid, "name": fname, "identifier": ident, "kind": "email", "provider": "facebook", "salt": "", "pw_hash": "", "avatar_file": "", "created_at": time.strftime("%Y-%m-%d %H:%M:%S")}
                        users[uid] = match
                        _save_users(users)
                    pub = _public_user(match)
                tok = _issue_session(match["id"])
                return self._send_json(HTTPStatus.OK, {"ok": True, "token": tok, "user": pub}, set_token=tok)
            except Exception as exc:
                return self._send_json(HTTPStatus.UNAUTHORIZED, {"ok": False, "error": f"Facebook verification failed: {exc}"})

        return self._send_json(HTTPStatus.NOT_FOUND, {"ok": False, "error": "Endpoint not found"})



CERTS_DIR = BASE_DIR / "certs"


def _get_lan_ip() -> str:
    try:
        with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as s:
            s.connect(("8.8.8.8", 80))
            return s.getsockname()[0]
    except Exception:
        return "127.0.0.1"


def ensure_tls_cert(lan_ip: str | None = None) -> tuple[Path, Path]:
    CERTS_DIR.mkdir(parents=True, exist_ok=True)
    cert_path = CERTS_DIR / "jarvis.crt"
    key_path = CERTS_DIR / "jarvis.key"
    if cert_path.exists() and key_path.exists():
        return cert_path, key_path
    san = "DNS:localhost,IP:127.0.0.1"
    if lan_ip and lan_ip != "127.0.0.1":
        san += f",IP:{lan_ip}"
    if not shutil.which("openssl"):
        raise RuntimeError("OpenSSL not found. Install OpenSSL or run without --https.")
    cfg_path = CERTS_DIR / "openssl.cnf"
    cfg_path.write_text(
        "[req]\n"
        "default_bits = 2048\n"
        "prompt = no\n"
        "default_md = sha256\n"
        "distinguished_name = dn\n"
        "x509_extensions = v3_req\n"
        "[dn]\n"
        "CN = J.A.R.V.I.S. Local HTTPS\n"
        "[v3_req]\n"
        f"subjectAltName = {san}\n",
        encoding="utf-8",
    )
    subprocess.run(
        [
            "openssl", "req", "-x509", "-nodes", "-days", "825",
            "-newkey", "rsa:2048",
            "-keyout", str(key_path),
            "-out", str(cert_path),
            "-config", str(cfg_path),
        ],
        check=True,
        stdout=subprocess.DEVNULL,
        stderr=subprocess.DEVNULL,
    )
    try:
        os.chmod(key_path, 0o600)
    except Exception:
        pass
    return cert_path, key_path

def pick_free_port(preferred: int = 7890) -> int:
    for port in (preferred, preferred + 1, preferred + 2, 0):
        with socket.socket(socket.AF_INET, socket.SOCK_STREAM) as sock:
            sock.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
            try:
                sock.bind(("127.0.0.1", port))
                return int(sock.getsockname()[1])
            except OSError:
                continue
    return 7890


def launch_app_window(url: str) -> None:
    """Opens J.A.R.V.I.S. as a standalone desktop window if Edge/Chrome/Chromium is available."""
    app_arg = f"--app={url}"
    candidates: list[list[str]] = []
    if sys.platform.startswith("win"):
        candidates = [
            ["msedge", app_arg],
            ["chrome", app_arg],
            [r"C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe", app_arg],
            [r"C:\Program Files\Microsoft\Edge\Application\msedge.exe", app_arg],
            [r"C:\Program Files\Google\Chrome\Application\chrome.exe", app_arg],
        ]
    elif sys.platform == "darwin":
        candidates = [
            ["/Applications/Google Chrome.app/Contents/MacOS/Google Chrome", app_arg],
            ["/Applications/Microsoft Edge.app/Contents/MacOS/Microsoft Edge", app_arg],
            ["/Applications/Brave Browser.app/Contents/MacOS/Brave Browser", app_arg],
        ]
    else:
        for bin_name in ("google-chrome", "chromium", "chromium-browser", "microsoft-edge", "brave-browser"):
            found = shutil.which(bin_name)
            if found:
                candidates.append([found, app_arg])

    for cmd in candidates:
        try:
            exe = cmd[0]
            if os.path.sep in exe and not Path(exe).exists():
                continue
            subprocess.Popen(cmd, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            return
        except Exception:
            continue

    webbrowser.open(url)


def main() -> None:
    parser = argparse.ArgumentParser(description="J.A.R.V.I.S. Original Desktop Server")
    parser.add_argument("--port", type=int, default=0, help="Server port (default: 8443 for HTTPS, 7890 for HTTP)")
    parser.add_argument("--https", action="store_true", help="Enable local HTTPS (TLS) with auto-generated certificate")
    parser.add_argument("--lan", action="store_true", help="Bind 0.0.0.0 so your phone on the same Wi-Fi can connect")
    parser.add_argument("--access-pin", type=str, default="", help="Optional PIN required on all routes (or set JARVIS_ACCESS_PIN)")
    parser.add_argument("--alert-webhook", type=str, default="", help="Optional HTTPS webhook URL for second-phone alerts (e.g. https://ntfy.sh/topic)")
    parser.add_argument("--owner-alert-key", type=str, default="", help="Optional Owner Alert Key protecting /api/security/alerts")
    parser.add_argument("--no-browser", action="store_true", help="Do not auto-open browser window")
    args = parser.parse_args()

    global _access_pin, _alert_webhook_url, _owner_alert_key
    if args.access_pin.strip():
        _access_pin = args.access_pin.strip()
    if args.alert_webhook.strip():
        _alert_webhook_url = args.alert_webhook.strip()
    if args.owner_alert_key.strip():
        _owner_alert_key = args.owner_alert_key.strip()

    # Prime CPU measurement
    _read_linux_cpu()
    bind_host = "0.0.0.0" if args.lan else "127.0.0.1"
    lan_ip = _get_lan_ip() if args.lan else "127.0.0.1"
    desired_port = args.port if args.port > 0 else (8443 if args.https else 7890)
    port = pick_free_port(desired_port)
    scheme = "https" if args.https else "http"
    url = f"{scheme}://127.0.0.1:{port}"
    server = ThreadingHTTPServer((bind_host, port), JarvisHandler)

    global _is_https_mode
    if args.https:
        _is_https_mode = True
        cert_path, key_path = ensure_tls_cert(lan_ip if args.lan else None)
        ctx = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
        ctx.minimum_version = ssl.TLSVersion.TLSv1_2
        ctx.load_cert_chain(certfile=str(cert_path), keyfile=str(key_path))
        server.socket = ctx.wrap_socket(server.socket, server_side=True)

    print("==========================================")
    print("  J.A.R.V.I.S. — ORIGINAL STARK EDITION")
    print(f"  Version : {APP_VERSION}")
    print(f"  Local   : {url}")
    _audit("BOOT", f"Server {APP_VERSION} started ({scheme.upper()}, Firewall ON, E2EE ON)", "VERIFIED", "127.0.0.1")
    print(f"  Account : {url}/account  (Sign In / Sign Up / Phone OTP / Photo)")
    print(f"  Voice   : {url}/voice    (SPEAK TO TALK / Auto Mic Gate / E2EE / Logs)")
    print(f"  Download: {url}/download (Verified Checksums & Signer Fingerprint)")
    if args.lan:
        print(f"  Phone   : {scheme}://{lan_ip}:{port}")
    print(f"  TLS     : {'HTTPS (self-signed cert in ./certs)' if args.https else 'HTTP (local only)'}")
    print(f"  psutil  : {'active' if psutil else 'stdlib fallback'}")
    print("  Press Ctrl+C to shut down safely.")
    print("==========================================")

    if not args.no_browser:
        threading.Timer(0.6, launch_app_window, args=(url,)).start()

    try:
        server.serve_forever()
    except KeyboardInterrupt:
        print("\nShutting down J.A.R.V.I.S. Goodbye, sir.")
    finally:
        server.server_close()


if __name__ == "__main__":
    main()
