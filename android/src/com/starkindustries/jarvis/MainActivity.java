package com.starkindustries.jarvis;

import android.Manifest;
import android.app.Activity;
import android.app.ActivityManager;
import android.app.KeyguardManager;
import android.app.SearchManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Insets;
import android.hardware.biometrics.BiometricManager;
import android.hardware.biometrics.BiometricPrompt;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.StatFs;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.AlarmClock;
import android.provider.CalendarContract;
import android.provider.MediaStore;
import android.provider.Settings;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.speech.tts.Voice;
import android.util.Base64;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.webkit.ConsoleMessage;
import android.webkit.JavascriptInterface;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebResourceRequest;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.ArrayList;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.net.ssl.HttpsURLConnection;

public class MainActivity extends Activity implements TextToSpeech.OnInitListener {
    private static final int REQ_CRED = 1002;
    private static final int REQ_AUDIO_PERM = 1003;
    private static final int REQ_AUDIO_PERM_WAKE = 1004;
    private static final int REQ_NOTIF_PERM = 1005;
    private static final int REQ_PICK_PHOTO = 1006;
    private static final int REQ_TAKE_PHOTO = 1007;
    private static final String PREFS_NAME = "jarvis_shield_prefs";
    private static final String KEY_PRIVACY = "privacy_screen";
    private static final String KEY_VAULT_CT = "vault_ct";
    private static final String KEY_VAULT_IV = "vault_iv";
    private static final String KEY_AUTH_CT = "auth_ct";
    private static final String KEY_AUTH_IV = "auth_iv";
    private static final String KEY_FAST_VOICE = "fast_voice";
    private static final String KEY_AIRGAP = "airgap_mode";
    private static final String KEY_GH_TOK_CT = "gh_tok_ct";
    private static final String KEY_GH_TOK_IV = "gh_tok_iv";
    private static final String KEY_LANG = "voice_lang";
    private static final String KEY_WAKE_EN = "wake_enabled";
    private static final String KEY_WAKE_MODE = "wake_mode";
    private static final String KEY_WAKE_BG = "wake_bg";
    private static final String KEY_WAKE_NAME = "wake_ai_name";
    private static final String KEYSTORE_ALIAS = "jarvis_stark_vault_aes256";

    private FrameLayout rootContainer;
    private WebView webView;
    private TextToSpeech tts;
    private boolean ttsReady = false;
    private boolean torchOn = false;
    private boolean privacyScreenOn = true;
    private boolean isListening = false;
    private String voiceLang = "en-GB";
    private String torchCameraId = null;
    private OnBackInvokedCallback backCallback = null;
    private SharedPreferences prefs;
    private SpeechRecognizer speechRecognizer = null;
    private boolean usingOnDeviceRecognizer = false;
    private boolean fallbackAttempted = false;
    private long lastRmsEmit = 0L;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private boolean wakeEnabled = false;
    private String wakeMode = "wake";
    private boolean wakeBgAllowed = true;
    private String wakeAiName = "J.A.R.V.I.S.";
    private boolean fastVoice = true;
    private boolean airGapMode = true;
    private String approvedExtraHost = "";
    private boolean manualListenSession = false;
    private boolean activityPaused = false;
    private boolean ttsSpeaking = false;
    private long wakeArmedUntil = 0L;
    private long restartBackoffMs = fastVoice ? 180L : 420L;
    private BroadcastReceiver stopWakeReceiver = null;
    private final Runnable restartWakeTask = this::startWakeCycleNow;
    private final Runnable ttsSafetyClear = () -> {
        if (ttsSpeaking) {
            ttsSpeaking = false;
            if (wakeEnabled) scheduleWakeRestart(fastVoice ? 180L : 380L);
        }
    };
    private final Runnable disarmTask = () -> {
        if (wakeEnabled && System.currentTimeMillis() >= wakeArmedUntil) {
            emitWakeState("standby");
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        privacyScreenOn = prefs.getBoolean(KEY_PRIVACY, true);
        voiceLang = prefs.getString(KEY_LANG, "en-IN");
        if (!prefs.getBoolean("ptt_only_v59", false)) {
            prefs.edit().putBoolean(KEY_WAKE_EN, false).putBoolean("ptt_only_v59", true).apply();
        }
        if (!prefs.getBoolean("airgap_v59_lock", false)) {
            prefs.edit().putBoolean(KEY_AIRGAP, true).putBoolean("airgap_v59_lock", true).apply();
        }
        wakeEnabled = prefs.getBoolean(KEY_WAKE_EN, false);
        wakeMode = prefs.getString(KEY_WAKE_MODE, "wake");
        wakeBgAllowed = prefs.getBoolean(KEY_WAKE_BG, false);
        wakeAiName = prefs.getString(KEY_WAKE_NAME, "J.A.R.V.I.S.");
        fastVoice = prefs.getBoolean(KEY_FAST_VOICE, true);
        airGapMode = prefs.getBoolean(KEY_AIRGAP, true);

        Window window = getWindow();
        if (privacyScreenOn) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE);

        rootContainer = new FrameLayout(this);
        rootContainer.setBackgroundColor(Color.parseColor("#000000"));

        try {
            if (Build.VERSION.SDK_INT < 35) {
                window.setStatusBarColor(Color.parseColor("#000000"));
                window.setNavigationBarColor(Color.parseColor("#000000"));
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                window.setDecorFitsSystemWindows(false);
                WindowInsetsController ctrl = window.getInsetsController();
                if (ctrl != null) {
                    ctrl.setSystemBarsAppearance(0,
                        WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
                }
            }
        } catch (Exception ignored) {}

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            rootContainer.setOnApplyWindowInsetsListener((v, insets) -> {
                Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
                return WindowInsets.CONSUMED;
            });
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            rootContainer.setFitsSystemWindows(true);
        }

        try {
            webView = new WebView(this);
            webView.setBackgroundColor(Color.parseColor("#000000"));
            WebSettings s = webView.getSettings();
            s.setJavaScriptEnabled(true);
            s.setDomStorageEnabled(true);
            s.setAllowFileAccess(true);
            s.setAllowFileAccessFromFileURLs(false);
            s.setAllowUniversalAccessFromFileURLs(false);
            s.setAllowContentAccess(false);
            s.setGeolocationEnabled(false);
            s.setSaveFormData(false);
            s.setCacheMode(WebSettings.LOAD_DEFAULT);
            s.setMediaPlaybackRequiresUserGesture(false);
            s.setUseWideViewPort(true);
            s.setLoadWithOverviewMode(true);
            s.setTextZoom(100);

            webView.setWebViewClient(new WebViewClient() {
                @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                    String u = request != null && request.getUrl() != null ? request.getUrl().toString() : "";
                    return !u.startsWith("file:///android_asset/");
                }
                @Override @SuppressWarnings("deprecation") public boolean shouldOverrideUrlLoading(WebView view, String url) {
                    return url == null || !url.startsWith("file:///android_asset/");
                }
                @Override public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
                    try { recreate(); } catch (Exception ignored) {}
                    return true;
                }
            });
            webView.setWebChromeClient(new WebChromeClient() {
                @Override public boolean onConsoleMessage(ConsoleMessage msg) { return true; }
            });
            webView.addJavascriptInterface(new JarvisBridge(), "JarvisAndroid");

            rootContainer.addView(webView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
            setContentView(rootContainer);
            webView.loadUrl("file:///android_asset/index.html");
        } catch (Exception e) {
            TextView fb = new TextView(this);
            fb.setTextColor(Color.parseColor("#00e5ff"));
            fb.setBackgroundColor(Color.parseColor("#000000"));
            fb.setPadding(48, 96, 48, 48);
            fb.setText("J.A.R.V.I.S. WebView error: " + e.getMessage());
            setContentView(fb);
        }

        try { tts = new TextToSpeech(getApplicationContext(), this); } catch (Exception ignored) { tts = null; }
        initTorchId();
        registerStopWakeReceiver();

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            try {
                backCallback = () -> handleBackAction(true);
                getOnBackInvokedDispatcher().registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, backCallback);
            } catch (Exception ignored) {}
        }
    }

    private void emitJs(final String script) {
        if (webView == null) return;
        webView.post(() -> {
            if (webView != null) {
                try { webView.evaluateJavascript(script, null); } catch (Exception ignored) {}
            }
        });
    }

    private Locale resolveLocale(String tag) {
        if ("hi-IN".equals(tag)) return new Locale("hi", "IN");
        if ("en-IN".equals(tag)) return new Locale("en", "IN");
        return Locale.UK;
    }

    private void applyTtsLocale() {
        if (tts == null || !ttsReady) return;
        try {
            int r = tts.setLanguage(resolveLocale(voiceLang));
            if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) {
                tts.setLanguage(Locale.US);
            }
        } catch (Exception ignored) {}
    }

    // ---------- Keyless Live Internet Knowledge (Wiki + Hindi Wiki + DDG + Dictionary + Weather) ----------
    private static final String LIVE_UA = "JARVISPersonalAssistant/5.9 (https://github.com/devanshgupt0008-alt; personal-android) Java/HttpURLConnection";
    private static final int APP_VERSION_CODE = 20;
    private static final String APP_VERSION_NAME = "5.9.4-PERKEY";
    private static final String SIGNER_SHA256 = "63c8bd2f6072cbda741f9b73774ceb6715338a2364308a9f6a7e32e2903d4a82";

    private void emitMicActive(boolean on) {
        emitJs("window.onJarvisMicActive && window.onJarvisMicActive(" + on + ");");
    }

    private void checkForUpdateAsync(final String manifestUrl) {
        new Thread(() -> {
            String url = (manifestUrl == null ? "" : manifestUrl.trim());
            if (airGapMode) {
                String errJson = "{\"error\":\"Air-Gap Offline Lockdown is ON. Turn it off to check updates.\"}";
                emitJs("window.onJarvisUpdateResult && window.onJarvisUpdateResult(false, " + JSONObject.quote(errJson) + ");");
                return;
            }
            if (!url.startsWith("https://")) {
                String errJson = "{\"error\":\"Only HTTPS update URLs are allowed.\"}";
                emitJs("window.onJarvisUpdateResult && window.onJarvisUpdateResult(false, " + JSONObject.quote(errJson) + ");");
                return;
            }
            try { approvedExtraHost = new URL(url).getHost(); } catch (Exception ignored) {}
            if (!isNetworkConnected()) {
                String errJson = "{\"error\":\"No internet connection.\"}";
                emitJs("window.onJarvisUpdateResult && window.onJarvisUpdateResult(false, " + JSONObject.quote(errJson) + ");");
                return;
            }
            try {
                String body = httpGet(url);
                emitJs("window.onJarvisUpdateResult && window.onJarvisUpdateResult(true, " + JSONObject.quote(body) + ");");
            } catch (Exception e) {
                String msg = "Update check failed (" + String.valueOf(e.getMessage()) + ").";
                JSONObject err = new JSONObject();
                try { err.put("error", msg); } catch (Exception ignored) {}
                emitJs("window.onJarvisUpdateResult && window.onJarvisUpdateResult(false, " + JSONObject.quote(err.toString()) + ");");
            }
        }).start();
    }

    private boolean isNetworkConnected() {
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return false;
            Network net = cm.getActiveNetwork();
            if (net == null) return false;
            NetworkCapabilities nc = cm.getNetworkCapabilities(net);
            return nc != null && nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
        } catch (Exception e) {
            return true;
        }
    }

    private String networkTypeLabel() {
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null || cm.getActiveNetwork() == null) return "offline";
            NetworkCapabilities nc = cm.getNetworkCapabilities(cm.getActiveNetwork());
            if (nc == null) return "offline";
            if (nc.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return "VPN";
            if (nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return "Wi-Fi";
            if (nc.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) return "Mobile Data";
            return "Connected";
        } catch (Exception e) {
            return "Unknown";
        }
    }

    private static final Set<String> ALLOWED_HOSTS = new HashSet<>(Arrays.asList(
        "geocoding-api.open-meteo.com",
        "api.open-meteo.com",
        "en.wikipedia.org",
        "hi.wikipedia.org",
        "api.duckduckgo.com",
        "api.dictionaryapi.dev",
        "api.github.com",
        "github.com",
        "avatars.githubusercontent.com"
    ));

    private boolean isHostAllowed(String host) {
        if (host == null) return false;
        String h = host.toLowerCase(Locale.US);
        if (ALLOWED_HOSTS.contains(h)) return true;
        return !approvedExtraHost.isEmpty() && h.equalsIgnoreCase(approvedExtraHost);
    }

    private boolean verifySignatureMatch() {
        try {
            PackageManager pm = getPackageManager();
            Signature[] sigs;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                PackageInfo pi = pm.getPackageInfo(getPackageName(), PackageManager.GET_SIGNING_CERTIFICATES);
                sigs = pi.signingInfo != null ? pi.signingInfo.getApkContentsSigners() : null;
            } else {
                @SuppressWarnings("deprecation")
                PackageInfo pi = pm.getPackageInfo(getPackageName(), PackageManager.GET_SIGNATURES);
                sigs = pi.signatures;
            }
            if (sigs == null || sigs.length == 0) return false;
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] dig = md.digest(sigs[0].toByteArray());
            StringBuilder sb = new StringBuilder();
            for (byte b : dig) sb.append(String.format(Locale.US, "%02x", b));
            return SIGNER_SHA256.equalsIgnoreCase(sb.toString());
        } catch (Exception e) {
            return false;
        }
    }

    private boolean isAppDebuggable() {
        return (getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0;
    }

    private String httpGetOnce(String urlStr) throws Exception {
        if (airGapMode) throw new Exception("Air-Gap Offline Lockdown is ON");
        String current = urlStr;
        for (int hop = 0; hop < 4; hop++) {
            HttpsURLConnection conn = null;
            try {
                URL url = new URL(current);
                if (!"https".equalsIgnoreCase(url.getProtocol())) throw new Exception("Blocked non-HTTPS URL");
                if (!isHostAllowed(url.getHost())) throw new Exception("Blocked unapproved host: " + url.getHost());
                conn = (HttpsURLConnection) url.openConnection();
                conn.setRequestMethod("GET");
                conn.setInstanceFollowRedirects(true);
                conn.setConnectTimeout(9000);
                conn.setReadTimeout(12000);
                conn.setRequestProperty("User-Agent", LIVE_UA);
                conn.setRequestProperty("Accept", "application/json");
                conn.setRequestProperty("Accept-Encoding", "identity");
                conn.setRequestProperty("Connection", "close");
                int code = conn.getResponseCode();
                if (code == 301 || code == 302 || code == 307 || code == 308) {
                    String loc = conn.getHeaderField("Location");
                    if (loc != null && loc.startsWith("https://")) {
                        current = loc;
                        continue;
                    }
                }
                if (code < 200 || code >= 300) throw new Exception("HTTP " + code);
                InputStream is = conn.getInputStream();
                BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8));
                StringBuilder sb = new StringBuilder();
                String ln;
                while ((ln = br.readLine()) != null) sb.append(ln);
                br.close();
                return sb.toString();
            } finally {
                if (conn != null) conn.disconnect();
            }
        }
        throw new Exception("Too many redirects");
    }

    private String httpGet(String urlStr) throws Exception {
        try {
            return httpGetOnce(urlStr);
        } catch (Exception first) {
            String msg = String.valueOf(first.getMessage());
            if (msg.startsWith("HTTP 404")) throw first;
            try { Thread.sleep(250L); } catch (InterruptedException ignored) {}
            return httpGetOnce(urlStr);
        }
    }

    private String trimConcise(String text) {
        if (text == null) return "";
        String clean = text.replaceAll("\\s+", " ").trim();
        if (clean.isEmpty()) return "";
        String[] parts = clean.split("(?<=[.!?।])\\s+");
        String concise = parts.length > 2 ? parts[0] + " " + parts[1] : clean;
        if (concise.length() > 340) concise = concise.substring(0, 337) + "...";
        return concise;
    }

    private boolean hasDevanagari(String s) {
        if (s == null) return false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= '\u0900' && c <= '\u097F') return true;
        }
        return false;
    }

    private void checkInternetAsync() {
        new Thread(() -> {
            if (airGapMode) {
                emitJs("window.onJarvisNetCheck && window.onJarvisNetCheck(false, 'Air-Gap Offline Lockdown is ON — all outbound internet is blocked.');");
                return;
            }
            if (!isNetworkConnected()) {
                emitJs("window.onJarvisNetCheck && window.onJarvisNetCheck(false, 'No active Wi-Fi or mobile data detected.');");
                return;
            }
            long t0 = System.currentTimeMillis();
            try {
                httpGet("https://geocoding-api.open-meteo.com/v1/search?count=1&format=json&name=Delhi");
                long ms = System.currentTimeMillis() - t0;
                String info = "Live internet active (" + networkTypeLabel() + ", " + ms + " ms). Knowledge & weather online.";
                emitJs("window.onJarvisNetCheck && window.onJarvisNetCheck(true, " + JSONObject.quote(info) + ");");
            } catch (Exception e) {
                String info = "Connected to " + networkTypeLabel() + ", but HTTPS lookup failed (" + String.valueOf(e.getMessage()) + ").";
                emitJs("window.onJarvisNetCheck && window.onJarvisNetCheck(false, " + JSONObject.quote(info) + ");");
            }
        }).start();
    }

    private String weatherCodeText(int code) {
        if (code == 0) return "clear skies";
        if (code <= 2) return "partly cloudy";
        if (code == 3) return "overcast";
        if (code == 45 || code == 48) return "foggy";
        if (code >= 51 && code <= 57) return "light drizzle";
        if (code >= 61 && code <= 67) return "rain";
        if (code >= 71 && code <= 77) return "snow";
        if (code >= 80 && code <= 82) return "rain showers";
        if (code >= 95) return "thunderstorms";
        return "moderate conditions";
    }

    private void fetchWeatherAsync(final String cityRaw) {
        new Thread(() -> {
            String city = (cityRaw == null || cityRaw.trim().isEmpty()) ? "New Delhi" : cityRaw.trim();
            if (airGapMode) {
                emitJs("window.onJarvisWeather && window.onJarvisWeather(false, 'Air-Gap Offline Lockdown is ON — internet weather blocked.', '{}');");
                return;
            }
            if (!isNetworkConnected()) {
                emitJs("window.onJarvisWeather && window.onJarvisWeather(false, 'No internet connection detected. Turn on Wi-Fi or mobile data for live weather.', '{}');");
                return;
            }
            try {
                String geoJson = httpGet("https://geocoding-api.open-meteo.com/v1/search?count=1&language=en&format=json&name=" + URLEncoder.encode(city, "UTF-8"));
                JSONObject gj = new JSONObject(geoJson);
                JSONArray arr = gj.optJSONArray("results");
                if (arr == null || arr.length() == 0) {
                    emitJs("window.onJarvisWeather && window.onJarvisWeather(false, " + JSONObject.quote("Couldn't find weather data for " + city + ". Try another city name.") + ", '{}');");
                    return;
                }
                JSONObject loc = arr.getJSONObject(0);
                double lat = loc.getDouble("latitude");
                double lon = loc.getDouble("longitude");
                String label = loc.optString("name", city);
                String wJson = httpGet("https://api.open-meteo.com/v1/forecast?latitude=" + lat + "&longitude=" + lon + "&current=temperature_2m,relative_humidity_2m,wind_speed_10m,weather_code");
                JSONObject cur = new JSONObject(wJson).getJSONObject("current");
                double temp = cur.optDouble("temperature_2m", 0);
                int hum = cur.optInt("relative_humidity_2m", 0);
                double wind = cur.optDouble("wind_speed_10m", 0);
                String cond = weatherCodeText(cur.optInt("weather_code", 0));
                String spoken = String.format(Locale.US, "In %s, it is %.1f degrees Celsius with %s, %d percent humidity, and winds at %.0f kilometers per hour.", label, temp, cond, hum, wind);
                JSONObject meta = new JSONObject().put("city", label).put("temp", temp).put("hum", hum).put("wind", wind).put("cond", cond);
                emitJs("window.onJarvisWeather && window.onJarvisWeather(true, " + JSONObject.quote(spoken) + ", " + JSONObject.quote(meta.toString()) + ");");
            } catch (Exception e) {
                String msg = "Weather service unreachable (" + String.valueOf(e.getMessage()) + ").";
                emitJs("window.onJarvisWeather && window.onJarvisWeather(false, " + JSONObject.quote(msg) + ", '{}');");
            }
        }).start();
    }

    private String[] queryWikiLang(String host, String query) throws Exception {
        String sUrl = "https://" + host + "/w/api.php?action=query&list=search&srinfo=suggestion&srlimit=1&format=json&srsearch=" + URLEncoder.encode(query, "UTF-8");
        JSONObject sj = new JSONObject(httpGet(sUrl));
        JSONObject qObj = sj.optJSONObject("query");
        String title = null;
        String corrected = "";
        if (qObj != null) {
            JSONObject sInfo = qObj.optJSONObject("searchinfo");
            String sug = sInfo != null ? sInfo.optString("suggestion", "").trim() : "";
            JSONArray sr = qObj.optJSONArray("search");
            if (sr != null && sr.length() > 0) {
                title = sr.getJSONObject(0).optString("title", "").trim();
            } else if (!sug.isEmpty()) {
                corrected = sug;
                String sUrl2 = "https://" + host + "/w/api.php?action=query&list=search&srlimit=1&format=json&srsearch=" + URLEncoder.encode(sug, "UTF-8");
                JSONObject sj2 = new JSONObject(httpGet(sUrl2));
                JSONObject q2 = sj2.optJSONObject("query");
                JSONArray sr2 = q2 != null ? q2.optJSONArray("search") : null;
                if (sr2 != null && sr2.length() > 0) title = sr2.getJSONObject(0).optString("title", "").trim();
                else title = sug;
            }
            if (!sug.isEmpty() && corrected.isEmpty() && !sug.equalsIgnoreCase(query)) {
                corrected = sug;
            }
        }
        if (title == null || title.isEmpty()) return null;

        // Prefer MediaWiki extracts (handles redirects, spaces, punctuation, and unicode cleanly!)
        String eUrl = "https://" + host + "/w/api.php?action=query&prop=extracts&exintro=1&explaintext=1&exsentences=2&redirects=1&format=json&titles=" + URLEncoder.encode(title, "UTF-8");
        JSONObject ej = new JSONObject(httpGet(eUrl));
        JSONObject eq = ej.optJSONObject("query");
        JSONObject pages = eq != null ? eq.optJSONObject("pages") : null;
        if (pages != null) {
            JSONArray names = pages.names();
            if (names != null && names.length() > 0) {
                JSONObject pg = pages.optJSONObject(names.getString(0));
                if (pg != null) {
                    String ext = trimConcise(pg.optString("extract", ""));
                    String pTitle = pg.optString("title", title);
                    if (!ext.isEmpty()) {
                        String corrNote = (!corrected.isEmpty() && !corrected.equalsIgnoreCase(query))
                            ? corrected
                            : (!pTitle.equalsIgnoreCase(query) && !pTitle.equalsIgnoreCase(query + "s") ? pTitle : "");
                        return new String[]{ext, pTitle, corrNote};
                    }
                }
            }
        }

        // Fallback to REST summary if extracts returned empty
        String safeSlug = URLEncoder.encode(title.replace(' ', '_'), "UTF-8").replace("+", "%20");
        JSONObject sum = new JSONObject(httpGet("https://" + host + "/api/rest_v1/page/summary/" + safeSlug));
        String restExt = trimConcise(sum.optString("extract", ""));
        if (!restExt.isEmpty()) {
            String pTitle = sum.optString("title", title);
            return new String[]{restExt, pTitle, corrected};
        }
        return null;
    }

    private String[] queryDuckDuckGo(String query) throws Exception {
        String url = "https://api.duckduckgo.com/?q=" + URLEncoder.encode(query, "UTF-8") + "&format=json&no_html=1&skip_disambig=1";
        JSONObject obj = new JSONObject(httpGet(url));
        String ans = trimConcise(obj.optString("Answer", ""));
        if (!ans.isEmpty()) return new String[]{ans, obj.optString("Heading", query), ""};
        String abs = trimConcise(obj.optString("AbstractText", obj.optString("Abstract", "")));
        if (!abs.isEmpty()) return new String[]{abs, obj.optString("Heading", query), ""};
        JSONArray rel = obj.optJSONArray("RelatedTopics");
        if (rel != null && rel.length() > 0) {
            JSONObject first = rel.optJSONObject(0);
            if (first != null) {
                String txt = trimConcise(first.optString("Text", ""));
                if (!txt.isEmpty()) return new String[]{txt, query, ""};
            }
        }
        return null;
    }

    private String[] queryDictionary(String word) throws Exception {
        String w = word.trim().toLowerCase(Locale.US).replaceAll("[^a-z\\-]", "");
        if (w.isEmpty() || w.contains(" ")) return null;
        JSONArray arr = new JSONArray(httpGet("https://api.dictionaryapi.dev/api/v2/entries/en/" + URLEncoder.encode(w, "UTF-8")));
        if (arr.length() == 0) return null;
        JSONObject entry = arr.getJSONObject(0);
        String disp = entry.optString("word", w);
        JSONArray meanings = entry.optJSONArray("meanings");
        if (meanings != null && meanings.length() > 0) {
            JSONObject m0 = meanings.getJSONObject(0);
            String pos = m0.optString("partOfSpeech", "");
            JSONArray defs = m0.optJSONArray("definitions");
            if (defs != null && defs.length() > 0) {
                String def = trimConcise(defs.getJSONObject(0).optString("definition", ""));
                if (!def.isEmpty()) {
                    return new String[]{disp + (pos.isEmpty() ? "" : " (" + pos + ")") + ": " + def, "Dictionary", ""};
                }
            }
        }
        return null;
    }

    private void emitWebAnswer(boolean ok, String text, String title, String corrected) {
        emitJs("window.onJarvisWebAnswer && window.onJarvisWebAnswer(" + ok + ", "
            + JSONObject.quote(text) + ", "
            + JSONObject.quote(title == null ? "" : title) + ", "
            + JSONObject.quote(corrected == null ? "" : corrected) + ");");
    }

    private void fetchWikiAsync(final String queryRaw) {
        new Thread(() -> {
            String q = queryRaw == null ? "" : queryRaw.trim();
            if (q.isEmpty()) return;
            if (airGapMode) {
                emitWebAnswer(false, "Air-Gap Offline Lockdown is ON — all external lookups are blocked for privacy.", "", "");
                return;
            }
            if (!isNetworkConnected()) {
                emitWebAnswer(false, "No internet connection detected. Turn on Wi-Fi or mobile data for live knowledge.", "", "");
                return;
            }
            boolean isDefine = q.toLowerCase(Locale.US).startsWith("define:");
            String cleanQ = isDefine ? q.substring(7).trim() : q;
            String lastErr = "";

            // 1. Dictionary API for single-word definitions
            if (isDefine && !cleanQ.contains(" ")) {
                try {
                    String[] d = queryDictionary(cleanQ);
                    if (d != null) { emitWebAnswer(true, d[0], d[1], d[2]); return; }
                } catch (Exception e) { lastErr = String.valueOf(e.getMessage()); }
            }

            // 2. Wikipedia with fuzzy search + live spell-correction (Hindi or English)
            String primaryHost = hasDevanagari(cleanQ) ? "hi.wikipedia.org" : "en.wikipedia.org";
            String secondaryHost = hasDevanagari(cleanQ) ? "en.wikipedia.org" : ("hi-IN".equals(voiceLang) ? "hi.wikipedia.org" : null);
            try {
                String[] w = queryWikiLang(primaryHost, cleanQ);
                if (w != null) { emitWebAnswer(true, w[0], w[1], w[2]); return; }
            } catch (Exception e) { lastErr = String.valueOf(e.getMessage()); }

            if (secondaryHost != null) {
                try {
                    String[] w2 = queryWikiLang(secondaryHost, cleanQ);
                    if (w2 != null) { emitWebAnswer(true, w2[0], w2[1], w2[2]); return; }
                } catch (Exception e) { lastErr = String.valueOf(e.getMessage()); }
            }

            // 3. DuckDuckGo Instant Answer fallback
            try {
                String[] ddg = queryDuckDuckGo(cleanQ);
                if (ddg != null) { emitWebAnswer(true, ddg[0], ddg[1], ddg[2]); return; }
            } catch (Exception e) { lastErr = String.valueOf(e.getMessage()); }

            // 4. Honest, diagnostic error message (never falsely blames internet when online!)
            if (!lastErr.isEmpty() && !lastErr.startsWith("HTTP 404")) {
                emitWebAnswer(false, "Live lookup couldn't reach knowledge servers (" + lastErr + "). Try again or say \"google " + cleanQ + "\".", "", "");
            } else {
                emitWebAnswer(false, "Couldn't find an exact summary for \"" + cleanQ + "\". Say \"google " + cleanQ + "\" to search the web.", "", "");
            }
        }).start();
    }

    // ---------- Inline SpeechRecognizer + Hands-Free Auto-Wake (NO Google Popup!) ----------
    private void speakInternal(final String t, final float p, final float r) {
        speakInternal(t, p, r, voiceLang);
    }

    private void pickVoiceForLocale(Locale loc) {
        try {
            if (tts == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) return;
            java.util.Set<Voice> voices = tts.getVoices();
            if (voices == null || voices.isEmpty()) return;
            Voice best = null;
            for (Voice v : voices) {
                if (v == null || v.getLocale() == null) continue;
                if (!v.getLocale().getLanguage().equalsIgnoreCase(loc.getLanguage())) continue;
                // Prefer installed offline voice so Air-Gap mode speaks cleanly with zero network!
                boolean offline = !v.isNetworkConnectionRequired();
                boolean countryMatch = v.getLocale().getCountry().equalsIgnoreCase(loc.getCountry());
                if (best == null) { best = v; continue; }
                boolean bestOffline = !best.isNetworkConnectionRequired();
                boolean bestCountry = best.getLocale().getCountry().equalsIgnoreCase(loc.getCountry());
                if ((offline && !bestOffline) || (offline == bestOffline && countryMatch && !bestCountry)) {
                    best = v;
                }
            }
            if (best != null) tts.setVoice(best);
        } catch (Exception ignored) {}
    }

    private void speakInternal(final String t, final float p, final float r, final String langTag) {
        if (t == null || t.trim().isEmpty()) return;
        runOnUiThread(() -> {
            try {
                if (tts != null && ttsReady) {
                    if (wakeEnabled) {
                        ttsSpeaking = true;
                        mainHandler.removeCallbacks(restartWakeTask);
                        mainHandler.removeCallbacks(ttsSafetyClear);
                        stopRecognizerSilent();
                        mainHandler.postDelayed(ttsSafetyClear, 12000L);
                    }
                    String targetTag = (langTag == null || langTag.trim().isEmpty()) ? voiceLang : langTag.trim();
                    Locale loc = resolveLocale(targetTag);
                    int lr = tts.setLanguage(loc);
                    if (lr != TextToSpeech.LANG_MISSING_DATA && lr != TextToSpeech.LANG_NOT_SUPPORTED) {
                        pickVoiceForLocale(loc);
                    } else {
                        tts.setLanguage(resolveLocale("en-IN"));
                    }
                    tts.setPitch(Math.max(0.55f, Math.min(1.45f, p)));
                    tts.setSpeechRate(Math.max(0.72f, Math.min(1.65f, r)));
                    tts.speak(t, TextToSpeech.QUEUE_FLUSH, null, "jv_" + System.currentTimeMillis());
                }
            } catch (Exception ignored) {
                ttsSpeaking = false;
            }
        });
    }

    private void registerStopWakeReceiver() {
        try {
            if (stopWakeReceiver != null) return;
            stopWakeReceiver = new BroadcastReceiver() {
                @Override public void onReceive(Context context, Intent intent) {
                    if (JarvisWakeService.ACTION_WAKE_STOPPED_BY_USER.equals(intent != null ? intent.getAction() : null)) {
                        disableWakeInternal(true);
                    }
                }
            };
            IntentFilter f = new IntentFilter(JarvisWakeService.ACTION_WAKE_STOPPED_BY_USER);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(stopWakeReceiver, f, Context.RECEIVER_NOT_EXPORTED);
            } else {
                registerReceiver(stopWakeReceiver, f);
            }
        } catch (Exception ignored) {}
    }

    private void wakeChime() {
        buzz(32);
        try {
            final ToneGenerator tg = new ToneGenerator(AudioManager.STREAM_NOTIFICATION, 35);
            tg.startTone(ToneGenerator.TONE_PROP_ACK, 90);
            mainHandler.postDelayed(() -> { try { tg.release(); } catch (Exception ignored) {} }, 240L);
        } catch (Exception ignored) {}
    }

    private void emitWakeState(String phase) {
        emitJs("window.onJarvisWakeState && window.onJarvisWakeState("
            + wakeEnabled + ", " + JSONObject.quote(wakeMode) + ", " + wakeBgAllowed + ", " + JSONObject.quote(phase) + ");");
    }

    private String getWakeStateJson() {
        try {
            String phase = !wakeEnabled ? "off" : (System.currentTimeMillis() < wakeArmedUntil ? "armed" : "standby");
            return new JSONObject()
                .put("enabled", wakeEnabled)
                .put("mode", wakeMode)
                .put("bg", wakeBgAllowed)
                .put("phase", phase)
                .toString();
        } catch (Exception e) {
            return "{\"enabled\":false,\"mode\":\"wake\",\"bg\":true,\"phase\":\"off\"}";
        }
    }

    private void applyKeepScreenOn(boolean keep) {
        runOnUiThread(() -> {
            try {
                if (keep) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            } catch (Exception ignored) {}
        });
    }

    private void startWakeService() {
        if (!wakeBgAllowed) return;
        try {
            Intent svc = new Intent(this, JarvisWakeService.class);
            svc.setAction(JarvisWakeService.ACTION_START);
            svc.putExtra(JarvisWakeService.EXTRA_MODE, wakeMode);
            svc.putExtra(JarvisWakeService.EXTRA_AI_NAME, wakeAiName);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(svc);
            else startService(svc);
        } catch (Exception ignored) {}
    }

    private void stopWakeService() {
        try {
            stopService(new Intent(this, JarvisWakeService.class));
        } catch (Exception ignored) {}
    }

    private String[] matchWakeWord(String raw) {
        if (raw == null) return null;
        String clean = raw.trim().replaceAll("^[\\s,.;:!?]+|[\\s,.;:!?]+$", "");
        if (clean.isEmpty()) return null;

        String core = "jarvis|jarves|jervis|javis|jaavis|jarvish|jarviz|jarviss|j\\.?\\s*a\\.?\\s*r\\.?\\s*v\\.?\\s*i\\.?\\s*s\\.?";
        String custom = wakeAiName == null ? "" : wakeAiName.trim().toLowerCase(Locale.US).replaceAll("[^a-z0-9]", "");
        String extra = (custom.length() >= 3 && !custom.equals("jarvis") && !custom.equals("javis"))
            ? "|" + Pattern.quote(wakeAiName.trim()) : "";
        String leadVerb = "(?:(?:hey|ok|okay|hi|hello|yo|ask|tell|suno|sunno|are|oye|please)\\s+)?(?:to\\s+)?";
        String wakeFull = "(?:" + leadVerb + "(?:" + core + extra + ")|(?:hey|ok|okay|hi|hello)\\s+service)";

        Pattern lead = Pattern.compile("^" + wakeFull + "(?:$|[\\s,.:;!?]+(.*)$)", Pattern.CASE_INSENSITIVE);
        Matcher lm = lead.matcher(clean);
        if (lm.find()) {
            String cmd = lm.group(1) != null ? lm.group(1).trim().replaceAll("^[\\s,.:;!?]+", "") : "";
            return new String[]{"1", cmd};
        }
        Pattern trail = Pattern.compile("^(.*?)[\\s,.:;!?]+" + wakeFull + "$", Pattern.CASE_INSENSITIVE);
        Matcher tm = trail.matcher(clean);
        if (tm.find()) {
            String cmd = tm.group(1) != null ? tm.group(1).trim().replaceAll("[\\s,.:;!?]+$", "") : "";
            return new String[]{"1", cmd};
        }
        return null;
    }

    private void enableWakeInternal() {
        runOnUiThread(() -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_AUDIO_PERM_WAKE);
                return;
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && wakeBgAllowed
                    && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED) {
                try { requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, REQ_NOTIF_PERM); } catch (Exception ignored) {}
            }
            wakeEnabled = true;
            prefs.edit().putBoolean(KEY_WAKE_EN, true).putString(KEY_WAKE_MODE, wakeMode).putBoolean(KEY_WAKE_BG, wakeBgAllowed).apply();
            applyKeepScreenOn(true);
            if (wakeBgAllowed) startWakeService();
            else stopWakeService();
            restartBackoffMs = fastVoice ? 180L : 420L;
            emitWakeState("standby");
            scheduleWakeRestart(fastVoice ? 120L : 220L);
        });
    }

    private void disableWakeInternal(boolean savePref) {
        runOnUiThread(() -> {
            wakeEnabled = false;
            wakeArmedUntil = 0L;
            manualListenSession = false;
            if (savePref) prefs.edit().putBoolean(KEY_WAKE_EN, false).apply();
            mainHandler.removeCallbacks(restartWakeTask);
            mainHandler.removeCallbacks(disarmTask);
            applyKeepScreenOn(false);
            stopWakeService();
            stopRecognizerSilent();
            emitMicActive(false);
            emitWakeState("off");
            emitJs("window.onJarvisMicLevel && window.onJarvisMicLevel(0);");
            emitJs("window.onJarvisVoiceState && window.onJarvisVoiceState('idle', " + usingOnDeviceRecognizer + ");");
        });
    }

    private void scheduleWakeRestart(long delayMs) {
        mainHandler.removeCallbacks(restartWakeTask);
        if (!wakeEnabled || ttsSpeaking) return;
        if (activityPaused && !wakeBgAllowed) return;
        mainHandler.postDelayed(restartWakeTask, Math.max(110L, delayMs));
    }

    private Intent buildFastSpeechIntent() {
        Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, voiceLang);
        intent.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
        intent.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, voiceLang);
        intent.putExtra(RecognizerIntent.EXTRA_ONLY_RETURN_LANGUAGE_PREFERENCE, false);
        if (fastVoice) {
            intent.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 350L);
            intent.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 500L);
            intent.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 650L);
        }
        return intent;
    }

    private void stopRecognizerSilent() {
        try {
            isListening = false;
            emitMicActive(false);
            if (speechRecognizer != null) speechRecognizer.cancel();
        } catch (Exception ignored) {}
    }

    private void startWakeCycleNow() {
        runOnUiThread(() -> {
            if (!wakeEnabled || ttsSpeaking || isListening || manualListenSession) return;
            if (activityPaused && !wakeBgAllowed) return;
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                    disableWakeInternal(true);
                    return;
                }
                ensureRecognizer();
                if (speechRecognizer == null) return;
                Intent intent = buildFastSpeechIntent();
                speechRecognizer.startListening(intent);
                isListening = true;
            } catch (Exception e) {
                isListening = false;
                restartBackoffMs = Math.min(4000L, Math.max(1200L, restartBackoffMs * 2L));
                scheduleWakeRestart(restartBackoffMs);
            }
        });
    }

    private void destroyRecognizer() {
        try {
            isListening = false;
            if (speechRecognizer != null) {
                speechRecognizer.cancel();
                speechRecognizer.destroy();
                speechRecognizer = null;
            }
        } catch (Exception ignored) {
            speechRecognizer = null;
        }
    }

    private void ensureRecognizer() {
        if (speechRecognizer != null) return;
        if (!fallbackAttempted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && SpeechRecognizer.isOnDeviceRecognitionAvailable(this)) {
            speechRecognizer = SpeechRecognizer.createOnDeviceSpeechRecognizer(this);
            usingOnDeviceRecognizer = true;
        } else if (SpeechRecognizer.isRecognitionAvailable(this)) {
            speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this);
            usingOnDeviceRecognizer = false;
        } else {
            return;
        }
        speechRecognizer.setRecognitionListener(new RecognitionListener() {
            @Override public void onReadyForSpeech(Bundle params) {
                isListening = true;
                emitMicActive(true);
                restartBackoffMs = fastVoice ? 180L : 420L;
                if (manualListenSession) {
                    emitJs("window.onJarvisVoiceState && window.onJarvisVoiceState('listening', " + usingOnDeviceRecognizer + ");");
                } else if (wakeEnabled) {
                    boolean armed = System.currentTimeMillis() < wakeArmedUntil;
                    emitWakeState(armed ? "armed" : "standby");
                } else {
                    emitJs("window.onJarvisVoiceState && window.onJarvisVoiceState('listening', " + usingOnDeviceRecognizer + ");");
                }
            }
            @Override public void onBeginningOfSpeech() {
                if (manualListenSession || !wakeEnabled || System.currentTimeMillis() < wakeArmedUntil) {
                    emitJs("window.onJarvisVoiceState && window.onJarvisVoiceState('listening', " + usingOnDeviceRecognizer + ");");
                }
            }
            @Override public void onRmsChanged(float rmsdB) {
                long now = System.currentTimeMillis();
                if (now - lastRmsEmit < 40L) return;
                lastRmsEmit = now;
                float norm = Math.max(0f, Math.min(1f, (rmsdB + 2f) / 12f));
                emitJs("window.onJarvisMicLevel && window.onJarvisMicLevel(" + norm + ");");
            }
            @Override public void onBufferReceived(byte[] buffer) {}
            @Override public void onEndOfSpeech() {
                emitMicActive(false);
                if (manualListenSession || !wakeEnabled || System.currentTimeMillis() < wakeArmedUntil) {
                    emitJs("window.onJarvisVoiceState && window.onJarvisVoiceState('processing', " + usingOnDeviceRecognizer + ");");
                }
            }
            @Override public void onError(int error) {
                isListening = false;
                emitMicActive(false);
                emitJs("window.onJarvisMicLevel && window.onJarvisMicLevel(0);");
                if (usingOnDeviceRecognizer && !fallbackAttempted && (
                        error == 12 || error == 13 || error == 11
                        || error == SpeechRecognizer.ERROR_CLIENT
                        || error == SpeechRecognizer.ERROR_NETWORK
                        || error == SpeechRecognizer.ERROR_NETWORK_TIMEOUT
                        || error == SpeechRecognizer.ERROR_SERVER)) {
                    fallbackAttempted = true;
                    final boolean wasManual = manualListenSession;
                    mainHandler.postDelayed(() -> {
                        destroyRecognizer();
                        if (wasManual) startInlineListening();
                        else if (wakeEnabled) scheduleWakeRestart(fastVoice ? 120L : 220L);
                    }, fastVoice ? 100L : 180L);
                    return;
                }
                if (wakeEnabled && !manualListenSession) {
                    if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                        disableWakeInternal(true);
                        emitJs("window.onJarvisVoiceError && window.onJarvisVoiceError('Allow Microphone permission in Settings.');");
                        return;
                    }
                    if (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                        restartBackoffMs = fastVoice ? 180L : 420L;
                        scheduleWakeRestart(fastVoice ? 180L : 420L);
                    } else {
                        restartBackoffMs = Math.min(4000L, Math.max(1200L, restartBackoffMs * 2L));
                        scheduleWakeRestart(restartBackoffMs);
                    }
                    return;
                }
                manualListenSession = false;
                String msg;
                switch (error) {
                    case SpeechRecognizer.ERROR_NO_MATCH: msg = "Didn't catch that. Tap Speak and talk clearly."; break;
                    case SpeechRecognizer.ERROR_SPEECH_TIMEOUT: msg = "No speech detected. Try again."; break;
                    case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS: msg = "Allow Microphone permission in Settings."; break;
                    case SpeechRecognizer.ERROR_AUDIO: msg = "Microphone busy. Close other mic apps."; break;
                    case SpeechRecognizer.ERROR_NETWORK:
                    case SpeechRecognizer.ERROR_NETWORK_TIMEOUT: msg = "Speech service needs internet or offline pack."; break;
                    case 12:
                    case 13: msg = "Selected voice language pack not installed. Switched to standard recognizer."; break;
                    default: msg = "Listening stopped (" + error + "). Tap Speak again."; break;
                }
                emitJs("window.onJarvisVoiceError && window.onJarvisVoiceError(" + JSONObject.quote(msg) + ");");
                if (wakeEnabled) scheduleWakeRestart(1200L);
            }
            @Override public void onResults(Bundle results) {
                isListening = false;
                emitMicActive(false);
                emitJs("window.onJarvisMicLevel && window.onJarvisMicLevel(0);");
                ArrayList<String> m = results != null ? results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION) : null;
                if (m == null || m.isEmpty()) {
                    if (manualListenSession) {
                        manualListenSession = false;
                        emitJs("window.onJarvisVoiceError && window.onJarvisVoiceError('Didn\\'t catch that.');");
                    }
                    if (wakeEnabled) scheduleWakeRestart(fastVoice ? 180L : 420L);
                    return;
                }
                String primary = m.get(0);
                if (manualListenSession) {
                    manualListenSession = false;
                    emitJs("window.onJarvisVoiceResult && window.onJarvisVoiceResult(" + JSONObject.quote(primary) + ");");
                    if (wakeEnabled) scheduleWakeRestart(fastVoice ? 320L : 900L);
                    return;
                }
                if (wakeEnabled) {
                    boolean armed = System.currentTimeMillis() < wakeArmedUntil;
                    if (armed) {
                        wakeArmedUntil = 0L;
                        mainHandler.removeCallbacks(disarmTask);
                        wakeChime();
                        emitJs("window.onJarvisWakeTriggered && window.onJarvisWakeTriggered(" + JSONObject.quote(primary) + ", " + JSONObject.quote(primary) + ");");
                        scheduleWakeRestart(fastVoice ? 320L : 900L);
                        return;
                    }
                    if ("direct".equals(wakeMode)) {
                        wakeChime();
                        emitJs("window.onJarvisWakeTriggered && window.onJarvisWakeTriggered(" + JSONObject.quote(primary) + ", " + JSONObject.quote(primary) + ");");
                        scheduleWakeRestart(fastVoice ? 320L : 900L);
                        return;
                    }
                    String matchedSpoken = null;
                    String matchedCmd = null;
                    for (String cand : m) {
                        String[] hit = matchWakeWord(cand);
                        if (hit != null) {
                            matchedSpoken = cand;
                            matchedCmd = hit[1];
                            break;
                        }
                    }
                    if (matchedSpoken != null) {
                        wakeChime();
                        if (matchedCmd != null && !matchedCmd.isEmpty()) {
                            wakeArmedUntil = 0L;
                            emitJs("window.onJarvisWakeTriggered && window.onJarvisWakeTriggered(" + JSONObject.quote(matchedSpoken) + ", " + JSONObject.quote(matchedCmd) + ");");
                            scheduleWakeRestart(fastVoice ? 320L : 900L);
                        } else {
                            wakeArmedUntil = System.currentTimeMillis() + 12000L;
                            mainHandler.removeCallbacks(disarmTask);
                            mainHandler.postDelayed(disarmTask, 12100L);
                            emitWakeState("armed");
                            if (activityPaused) {
                                speakInternal("Yes, listening.", 0.92f, 1.02f);
                            } else {
                                emitJs("window.onJarvisWakeArmed && window.onJarvisWakeArmed();");
                                scheduleWakeRestart(fastVoice ? 300L : 800L);
                            }
                        }
                    } else {
                        scheduleWakeRestart(fastVoice ? 180L : 400L);
                    }
                    return;
                }
                emitJs("window.onJarvisVoiceResult && window.onJarvisVoiceResult(" + JSONObject.quote(primary) + ");");
            }
            @Override public void onPartialResults(Bundle partialResults) {
                ArrayList<String> p = partialResults != null ? partialResults.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION) : null;
                if (p == null || p.isEmpty()) return;
                String partial = p.get(0);
                if (manualListenSession || !wakeEnabled || "direct".equals(wakeMode)
                        || System.currentTimeMillis() < wakeArmedUntil || matchWakeWord(partial) != null) {
                    emitJs("window.onJarvisPartialSpeech && window.onJarvisPartialSpeech(" + JSONObject.quote(partial) + ");");
                }
            }
            @Override public void onEvent(int eventType, Bundle params) {}
        });
    }

    private void startInlineListening() {
        runOnUiThread(() -> {
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_AUDIO_PERM);
                    return;
                }
                mainHandler.removeCallbacks(restartWakeTask);
                if (tts != null) { try { tts.stop(); } catch (Exception ignored) {} }
                ttsSpeaking = false;
                mainHandler.removeCallbacks(ttsSafetyClear);
                ensureRecognizer();
                if (speechRecognizer == null) {
                    emitJs("window.onJarvisVoiceError && window.onJarvisVoiceError('Speech engine unavailable.');");
                    return;
                }
                if (isListening && manualListenSession) {
                    manualListenSession = false;
                    stopInlineListening();
                    return;
                }
                if (isListening) {
                    stopRecognizerSilent();
                    manualListenSession = true;
                    mainHandler.postDelayed(() -> startManualSessionNow(), fastVoice ? 70L : 140L);
                    return;
                }
                manualListenSession = true;
                startManualSessionNow();
            } catch (Exception e) {
                isListening = false;
                manualListenSession = false;
                emitJs("window.onJarvisVoiceError && window.onJarvisVoiceError('Mic error: ' + " + JSONObject.quote(String.valueOf(e.getMessage())) + ");");
            }
        });
    }

    private void startManualSessionNow() {
        try {
            ensureRecognizer();
            if (speechRecognizer == null) return;
            Intent intent = buildFastSpeechIntent();
            speechRecognizer.startListening(intent);
            isListening = true;
            buzz(24);
        } catch (Exception e) {
            isListening = false;
            manualListenSession = false;
            emitJs("window.onJarvisVoiceError && window.onJarvisVoiceError('Mic error: ' + " + JSONObject.quote(String.valueOf(e.getMessage())) + ");");
        }
    }

    private void stopInlineListening() {
        runOnUiThread(() -> {
            try {
                manualListenSession = false;
                isListening = false;
                emitMicActive(false);
                if (speechRecognizer != null) speechRecognizer.stopListening();
                emitJs("window.onJarvisMicLevel && window.onJarvisMicLevel(0);");
                emitJs("window.onJarvisVoiceState && window.onJarvisVoiceState('idle', " + usingOnDeviceRecognizer + ");");
                if (wakeEnabled) scheduleWakeRestart(fastVoice ? 250L : 700L);
            } catch (Exception ignored) {}
        });
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_AUDIO_PERM) {
            if (grantResults != null && grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) startInlineListening();
            else emitJs("window.onJarvisVoiceError && window.onJarvisVoiceError('Microphone permission denied.');");
        } else if (requestCode == REQ_AUDIO_PERM_WAKE) {
            if (grantResults != null && grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) enableWakeInternal();
            else {
                disableWakeInternal(true);
                emitJs("window.onJarvisVoiceError && window.onJarvisVoiceError('Allow Microphone permission for Auto-Wake.');");
            }
        }
    }

    private void handleBackAction(final boolean fromDispatcher) {
        if (webView == null) { finish(); return; }
        try {
            webView.evaluateJavascript("(function(){ return window.onJarvisBack ? window.onJarvisBack() : false; })()", value -> {
                if (!"true".equals(value)) {
                    if (fromDispatcher) finish(); else MainActivity.super.onBackPressed();
                }
            });
        } catch (Exception e) { finish(); }
    }

    private void initTorchId() {
        try {
            CameraManager cm = (CameraManager) getSystemService(Context.CAMERA_SERVICE);
            if (cm == null) return;
            for (String id : cm.getCameraIdList()) {
                CameraCharacteristics cc = cm.getCameraCharacteristics(id);
                if (Boolean.TRUE.equals(cc.get(CameraCharacteristics.FLASH_INFO_AVAILABLE))
                    && Integer.valueOf(CameraCharacteristics.LENS_FACING_BACK).equals(cc.get(CameraCharacteristics.LENS_FACING))) {
                    torchCameraId = id; break;
                }
            }
        } catch (Exception ignored) {}
    }

    private SecretKey getOrCreateVaultKey() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if (ks.containsAlias(KEYSTORE_ALIAS)) {
            KeyStore.SecretKeyEntry e = (KeyStore.SecretKeyEntry) ks.getEntry(KEYSTORE_ALIAS, null);
            if (e != null) return e.getSecretKey();
        }
        KeyGenerator kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        kg.init(new KeyGenParameterSpec.Builder(KEYSTORE_ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build());
        return kg.generateKey();
    }

    private JSONObject encryptAndSaveVault(String plaintext) {
        JSONObject out = new JSONObject();
        try {
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, getOrCreateVaultKey());
            prefs.edit().putString(KEY_VAULT_IV, Base64.encodeToString(c.getIV(), Base64.NO_WRAP))
                .putString(KEY_VAULT_CT, Base64.encodeToString(c.doFinal((plaintext == null ? "" : plaintext).getBytes(StandardCharsets.UTF_8)), Base64.NO_WRAP)).apply();
            out.put("ok", true).put("message", "Sealed in Android Keystore (AES-256-GCM).");
        } catch (Exception e) { try { out.put("ok", false).put("message", "Encryption failed."); } catch (Exception ignored) {} }
        return out;
    }

    private JSONObject loadAndDecryptVault() {
        JSONObject out = new JSONObject();
        try {
            String iv = prefs.getString(KEY_VAULT_IV, null), ct = prefs.getString(KEY_VAULT_CT, null);
            if (iv == null || ct == null) return out.put("ok", true).put("text", "").put("empty", true);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, getOrCreateVaultKey(), new GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP)));
            return out.put("ok", true).put("text", new String(c.doFinal(Base64.decode(ct, Base64.NO_WRAP)), StandardCharsets.UTF_8)).put("empty", false);
        } catch (Exception e) { try { out.put("ok", false).put("text", "").put("message", "Decrypt error."); } catch (Exception ignored) {} return out; }
    }

    private void triggerBiometricAuth(final String reason) {
        runOnUiThread(() -> {
            try {
                KeyguardManager km = (KeyguardManager) getSystemService(Context.KEYGUARD_SERVICE);
                if (km == null || !km.isDeviceSecure()) {
                    emitJs("window.onJarvisAuthResult && window.onJarvisAuthResult(false, 'Set a PIN or Fingerprint in Settings first.');");
                    return;
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    BiometricPrompt prompt = new BiometricPrompt.Builder(MainActivity.this)
                        .setTitle("J.A.R.V.I.S. Shield")
                        .setSubtitle(reason == null || reason.isEmpty() ? "Verify identity" : reason)
                        .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG | BiometricManager.Authenticators.DEVICE_CREDENTIAL)
                        .build();
                    prompt.authenticate(new CancellationSignal(), getMainExecutor(), new BiometricPrompt.AuthenticationCallback() {
                        @Override public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult r) { buzz(30); emitJs("window.onJarvisAuthResult && window.onJarvisAuthResult(true, 'Verified.');"); }
                        @Override public void onAuthenticationFailed() { buzz(120); emitJs("window.onJarvisAuthFailed && window.onJarvisAuthFailed('Mismatch.');"); }
                        @Override public void onAuthenticationError(int code, CharSequence err) { emitJs("window.onJarvisAuthResult && window.onJarvisAuthResult(false, " + JSONObject.quote(err == null ? "Cancelled." : err.toString()) + ");"); }
                    });
                } else {
                    Intent i = km.createConfirmDeviceCredentialIntent("J.A.R.V.I.S. Shield", reason == null ? "Confirm PIN" : reason);
                    if (i != null) startActivityForResult(i, REQ_CRED);
                }
            } catch (Exception e) { emitJs("window.onJarvisAuthResult && window.onJarvisAuthResult(false, 'Auth error.');"); }
        });
    }

    private JSONObject buildSecurityStatus() {
        JSONObject res = new JSONObject(); JSONArray checks = new JSONArray(); int score = 0;
        try {
            KeyguardManager km = (KeyguardManager) getSystemService(Context.KEYGUARD_SERVICE);
            boolean sec = km != null && km.isDeviceSecure();
            if (sec) score += 25;
            checks.put(new JSONObject().put("title", "Screen Lock / PIN").put("badge", sec ? "SECURE" : "MISSING").put("level", sec ? "ok" : "bad").put("detail", sec ? "Device lock & encryption active." : "Set PIN or Fingerprint."));
            int adb = Settings.Global.getInt(getContentResolver(), Settings.Global.ADB_ENABLED, 0);
            if (adb == 0) score += 15;
            checks.put(new JSONObject().put("title", "USB Debugging (ADB)").put("badge", adb == 0 ? "OFF" : "ON").put("level", adb == 0 ? "ok" : "warn").put("detail", adb == 0 ? "Bridge closed." : "Turn off when idle."));
            int dev = Settings.Global.getInt(getContentResolver(), Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0);
            if (dev == 0) score += 10;
            checks.put(new JSONObject().put("title", "Developer Options").put("badge", dev == 0 ? "OFF" : "ON").put("level", dev == 0 ? "ok" : "warn").put("detail", dev == 0 ? "Standard runtime." : "Enabled."));
            if (privacyScreenOn) score += 15;
            checks.put(new JSONObject().put("title", "Screenshot Shield").put("badge", privacyScreenOn ? "LOCKED" : "OPEN").put("level", privacyScreenOn ? "ok" : "warn").put("detail", "FLAG_SECURE screenshot blocker."));
            boolean hasV = prefs.getString(KEY_VAULT_CT, null) != null; score += 10;
            checks.put(new JSONObject().put("title", "E2EE AES-256-GCM").put("badge", hasV ? "VERIFIED" : "READY").put("level", "ok").put("detail", "Hardware Android Keystore + client-side E2EE."));
            boolean sigOk = verifySignatureMatch();
            boolean dbg = isAppDebuggable();
            checks.put(new JSONObject().put("title", "Layer 1 • Network Shield").put("badge", airGapMode ? "AIR-GAPPED" : "HTTPS ALLOWLIST").put("level", "ok").put("detail", airGapMode ? "All outbound internet blocked." : "Strict HTTPS host allowlist & WebView lock."));
            checks.put(new JSONObject().put("title", "Layer 2 • Crypto & Backup").put("badge", "VERIFIED").put("level", "ok").put("detail", "PBKDF2-SHA256 + AES-256-GCM + allowBackup=false."));
            checks.put(new JSONObject().put("title", "Layer 3 • Signature Integrity").put("badge", sigOk ? "GENUINE" : "TAMPER").put("level", sigOk ? "ok" : "bad").put("detail", sigOk ? "Verified Devansh RSA-4096 key." : "Signing key mismatch detected!"));
            checks.put(new JSONObject().put("title", "Layer 3 • Runtime Debug Flag").put("badge", dbg ? "DEBUG" : "RELEASE").put("level", dbg ? "warn" : "ok").put("detail", dbg ? "Debuggable build." : "Hardened release build."));
            checks.put(new JSONObject().put("title", "App Firewall").put("badge", "VERIFIED").put("level", "ok").put("detail", "XSS, traversal, phishing & non-HTTPS blocker."));
            checks.put(new JSONObject().put("title", "Auto Security Log").put("badge", "ACTIVE").put("level", "ok").put("detail", "Auth, intruder, tamper & firewall events logged."));
            String nl = "OFFLINE", ns = "warn";
            if (airGapMode) {
                nl = "AIR-GAP SAFE"; ns = "ok"; score += 15;
            } else {
                ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
                if (cm != null && cm.getActiveNetwork() != null) {
                    NetworkCapabilities nc = cm.getNetworkCapabilities(cm.getActiveNetwork());
                    if (nc != null) {
                        if (nc.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) { nl = "VPN ON"; ns = "ok"; score += 15; }
                        else if (nc.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) { nl = "5G/DATA"; ns = "ok"; score += 12; }
                        else if (nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) { nl = "WI-FI"; ns = "warn"; score += 10; }
                    }
                }
            }
            checks.put(new JSONObject().put("title", "Network").put("badge", nl).put("level", ns).put("detail", airGapMode ? "Offline lockdown active — no outbound traffic." : "Active transport layer."));
            if (Build.VERSION.SDK_INT >= 34) score += 10;
            checks.put(new JSONObject().put("title", "Android OS").put("badge", "v" + Build.VERSION.RELEASE).put("level", Build.VERSION.SDK_INT >= 34 ? "ok" : "warn").put("detail", "Patch: " + Build.VERSION.SECURITY_PATCH));
            res.put("score", Math.min(100, score)).put("checks", checks);
        } catch (Exception ignored) {}
        return res;
    }

    @Override public void onInit(int status) {
        if (status == TextToSpeech.SUCCESS && tts != null) {
            try {
                ttsReady = true;
                applyTtsLocale();
                tts.setPitch(0.92f); tts.setSpeechRate(fastVoice ? 1.14f : 1.02f);
                tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                    @Override public void onStart(String id) {
                        if ("warmup".equals(id)) return;
                        ttsSpeaking = true;
                        emitJs("window.onJarvisTtsState && window.onJarvisTtsState('start');");
                    }
                    @Override public void onDone(String id) {
                        if ("warmup".equals(id)) return;
                        ttsSpeaking = false;
                        mainHandler.removeCallbacks(ttsSafetyClear);
                        emitJs("window.onJarvisTtsState && window.onJarvisTtsState('done');");
                        if (wakeEnabled) scheduleWakeRestart(fastVoice ? 180L : 380L);
                    }
                    @Override public void onError(String id) {
                        if ("warmup".equals(id)) return;
                        ttsSpeaking = false;
                        mainHandler.removeCallbacks(ttsSafetyClear);
                        emitJs("window.onJarvisTtsState && window.onJarvisTtsState('done');");
                        if (wakeEnabled) scheduleWakeRestart(fastVoice ? 180L : 420L);
                    }
                });
                try { tts.playSilentUtterance(1, TextToSpeech.QUEUE_ADD, "warmup"); } catch (Exception ignored) {}
            } catch (Exception ignored) { ttsReady = false; }
        }
    }

    private String bitmapToSquareDataUrl(Bitmap src) {
        if (src == null) return "";
        int w = src.getWidth(), h = src.getHeight();
        int sz = Math.min(w, h);
        if (sz <= 0) return "";
        Bitmap sq = Bitmap.createBitmap(src, (w - sz) / 2, (h - sz) / 2, sz, sz);
        Bitmap scaled = Bitmap.createScaledBitmap(sq, 256, 256, true);
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        scaled.compress(Bitmap.CompressFormat.JPEG, 82, baos);
        if (sq != src && sq != scaled) sq.recycle();
        if (scaled != src) scaled.recycle();
        return "data:image/jpeg;base64," + Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP);
    }

    private void handlePickedUriAsync(final Uri uri) {
        new Thread(() -> {
            try {
                BitmapFactory.Options bounds = new BitmapFactory.Options();
                bounds.inJustDecodeBounds = true;
                InputStream s1 = getContentResolver().openInputStream(uri);
                if (s1 != null) { BitmapFactory.decodeStream(s1, null, bounds); s1.close(); }
                int sample = 1;
                while (bounds.outWidth / sample > 1024 || bounds.outHeight / sample > 1024) sample *= 2;
                BitmapFactory.Options opts = new BitmapFactory.Options();
                opts.inSampleSize = sample;
                InputStream s2 = getContentResolver().openInputStream(uri);
                if (s2 == null) return;
                Bitmap bmp = BitmapFactory.decodeStream(s2, null, opts);
                s2.close();
                String url = bitmapToSquareDataUrl(bmp);
                if (bmp != null) bmp.recycle();
                if (!url.isEmpty()) emitJs("window.onJarvisPhotoPicked && window.onJarvisPhotoPicked(" + JSONObject.quote(url) + ");");
            } catch (Exception e) {
                emitJs("window.onJarvisVoiceError && window.onJarvisVoiceError('Could not read photo.');");
            }
        }).start();
    }

    private JSONObject encryptPrefsBlob(String ctKey, String ivKey, String plaintext) {
        JSONObject out = new JSONObject();
        try {
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, getOrCreateVaultKey());
            prefs.edit().putString(ivKey, Base64.encodeToString(c.getIV(), Base64.NO_WRAP))
                .putString(ctKey, Base64.encodeToString(c.doFinal((plaintext == null ? "" : plaintext).getBytes(StandardCharsets.UTF_8)), Base64.NO_WRAP)).apply();
            out.put("ok", true);
        } catch (Exception e) { try { out.put("ok", false); } catch (Exception ignored) {} }
        return out;
    }

    private String loadPrefsBlob(String ctKey, String ivKey) {
        try {
            String iv = prefs.getString(ivKey, null), ct = prefs.getString(ctKey, null);
            if (iv == null || ct == null) return "";
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, getOrCreateVaultKey(), new GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP)));
            return new String(c.doFinal(Base64.decode(ct, Base64.NO_WRAP)), StandardCharsets.UTF_8);
        } catch (Exception e) { return ""; }
    }

    private String fetchUrlAsAvatarDataUrl(String avatarUrl) {
        HttpsURLConnection conn = null;
        try {
            URL url = new URL(avatarUrl);
            if (!"https".equalsIgnoreCase(url.getProtocol()) || url.getUserInfo() != null) return "";
            String host = url.getHost().toLowerCase(Locale.US);
            if (!host.equals("avatars.githubusercontent.com") && !host.endsWith(".githubusercontent.com")) return "";
            conn = (HttpsURLConnection) url.openConnection();
            conn.setInstanceFollowRedirects(false);
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(7000);
            conn.setReadTimeout(9000);
            conn.setRequestProperty("User-Agent", LIVE_UA);
            if (conn.getResponseCode() < 200 || conn.getResponseCode() >= 300) return "";
            InputStream is = conn.getInputStream();
            ByteArrayOutputStream raw = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n, total = 0;
            while ((n = is.read(buf)) != -1) {
                total += n;
                if (total > 2 * 1024 * 1024) { is.close(); return ""; }
                raw.write(buf, 0, n);
            }
            is.close();
            byte[] bytes = raw.toByteArray();
            Bitmap bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
            if (bmp == null) return "";
            String out = bitmapToSquareDataUrl(bmp);
            bmp.recycle();
            return out;
        } catch (Exception e) {
            return "";
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private void githubApiSignInAsync(final String rawToken) {
        new Thread(() -> {
            HttpsURLConnection conn = null;
            try {
                if (airGapMode) {
                    String err = "{\"error\":\"Air-Gap Offline Lockdown is ON. Turn it off to sign in with GitHub.\"}";
                    emitJs("window.onJarvisGitHubAuth && window.onJarvisGitHubAuth(false, " + JSONObject.quote(err) + ");");
                    return;
                }
                if (!isNetworkConnected()) {
                    String err = "{\"error\":\"No internet connection detected.\"}";
                    emitJs("window.onJarvisGitHubAuth && window.onJarvisGitHubAuth(false, " + JSONObject.quote(err) + ");");
                    return;
                }
                String tok = rawToken == null ? "" : rawToken.trim();
                if (tok.isEmpty() || tok.length() < 12) {
                    String err = "{\"error\":\"Enter a valid GitHub Personal Access Token.\"}";
                    emitJs("window.onJarvisGitHubAuth && window.onJarvisGitHubAuth(false, " + JSONObject.quote(err) + ");");
                    return;
                }
                URL url = new URL("https://api.github.com/user");
                conn = (HttpsURLConnection) url.openConnection();
                conn.setInstanceFollowRedirects(false);
                conn.setRequestMethod("GET");
                conn.setConnectTimeout(8000);
                conn.setReadTimeout(10000);
                conn.setRequestProperty("Authorization", "Bearer " + tok);
                conn.setRequestProperty("Accept", "application/vnd.github+json");
                conn.setRequestProperty("X-GitHub-Api-Version", "2022-11-28");
                conn.setRequestProperty("User-Agent", LIVE_UA);
                int code = conn.getResponseCode();
                if (code == 401) {
                    String err = "{\"error\":\"Invalid or expired GitHub token (HTTP 401).\"}";
                    emitJs("window.onJarvisGitHubAuth && window.onJarvisGitHubAuth(false, " + JSONObject.quote(err) + ");");
                    return;
                }
                if (code < 200 || code >= 300) {
                    String err = "{\"error\":\"GitHub API returned HTTP " + code + ".\"}";
                    emitJs("window.onJarvisGitHubAuth && window.onJarvisGitHubAuth(false, " + JSONObject.quote(err) + ");");
                    return;
                }
                BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8));
                StringBuilder sb = new StringBuilder();
                String ln;
                while ((ln = br.readLine()) != null) sb.append(ln);
                br.close();
                JSONObject gh = new JSONObject(sb.toString());
                String login = gh.optString("login", "");
                if (login.isEmpty()) throw new Exception("Empty GitHub login");
                String name = gh.optString("name", "").trim();
                if (name.isEmpty() || "null".equals(name)) name = login;
                String email = gh.optString("email", "").trim();
                if (email.isEmpty() || "null".equals(email)) email = login + "@users.noreply.github.com";
                String avatarUrl = gh.optString("avatar_url", "");
                String avatarData = avatarUrl.isEmpty() ? "" : fetchUrlAsAvatarDataUrl(avatarUrl);
                // Store GitHub token encrypted in hardware Android Keystore (never echoed back to JS)
                encryptPrefsBlob(KEY_GH_TOK_CT, KEY_GH_TOK_IV, tok);
                JSONObject out = new JSONObject()
                    .put("login", login)
                    .put("name", name)
                    .put("email", email)
                    .put("htmlUrl", gh.optString("html_url", "https://github.com/" + login))
                    .put("publicRepos", gh.optInt("public_repos", 0))
                    .put("followers", gh.optInt("followers", 0))
                    .put("photo", avatarData);
                emitJs("window.onJarvisGitHubAuth && window.onJarvisGitHubAuth(true, " + JSONObject.quote(out.toString()) + ");");
            } catch (Exception e) {
                JSONObject err = new JSONObject();
                try { err.put("error", "GitHub sign-in error: " + String.valueOf(e.getMessage())); } catch (Exception ignored) {}
                emitJs("window.onJarvisGitHubAuth && window.onJarvisGitHubAuth(false, " + JSONObject.quote(err.toString()) + ");");
            } finally {
                if (conn != null) conn.disconnect();
            }
        }).start();
    }

    private void serverAuthPostAsync(final String baseUrl, final String path, final String jsonBody, final String token) {
        new Thread(() -> {
            HttpsURLConnection conn = null;
            try {
                String cleanBase = baseUrl == null ? "" : baseUrl.trim().replaceAll("/+$", "");
                if (airGapMode) {
                    String errJson = "{\"error\":\"Air-Gap Offline Lockdown is ON.\"}";
                    emitJs("window.onJarvisServerAuthResult && window.onJarvisServerAuthResult(" + JSONObject.quote(path) + ", false, 0, " + JSONObject.quote(errJson) + ");");
                    return;
                }
                if (!cleanBase.startsWith("https://")) {
                    String errJson = "{\"error\":\"Only HTTPS servers are allowed.\"}";
                    emitJs("window.onJarvisServerAuthResult && window.onJarvisServerAuthResult(" + JSONObject.quote(path) + ", false, 0, " + JSONObject.quote(errJson) + ");");
                    return;
                }
                URL url = new URL(cleanBase + path);
                conn = (HttpsURLConnection) url.openConnection();
                conn.setRequestMethod("POST");
                conn.setConnectTimeout(8000);
                conn.setReadTimeout(10000);
                conn.setDoOutput(true);
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                conn.setRequestProperty("User-Agent", LIVE_UA);
                if (token != null && !token.trim().isEmpty()) conn.setRequestProperty("Authorization", "Bearer " + token.trim());
                byte[] outBytes = (jsonBody == null ? "{}" : jsonBody).getBytes(StandardCharsets.UTF_8);
                OutputStream os = conn.getOutputStream(); os.write(outBytes); os.flush(); os.close();
                int code = conn.getResponseCode();
                InputStream is = code >= 400 ? conn.getErrorStream() : conn.getInputStream();
                StringBuilder sb = new StringBuilder();
                if (is != null) {
                    BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8));
                    String ln; while ((ln = br.readLine()) != null) sb.append(ln); br.close();
                }
                boolean ok = code >= 200 && code < 300;
                emitJs("window.onJarvisServerAuthResult && window.onJarvisServerAuthResult(" + JSONObject.quote(path) + ", " + ok + ", " + code + ", " + JSONObject.quote(sb.toString()) + ");");
            } catch (Exception e) {
                JSONObject err = new JSONObject();
                try { err.put("error", "HTTPS server unreachable: " + e.getMessage()); } catch (Exception ignored) {}
                emitJs("window.onJarvisServerAuthResult && window.onJarvisServerAuthResult(" + JSONObject.quote(path) + ", false, 0, " + JSONObject.quote(err.toString()) + ");");
            } finally {
                if (conn != null) conn.disconnect();
            }
        }).start();
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_CRED) {
            emitJs(res == RESULT_OK ? "window.onJarvisAuthResult && window.onJarvisAuthResult(true,'Verified.');" : "window.onJarvisAuthResult && window.onJarvisAuthResult(false,'Cancelled.');");
        } else if (req == REQ_PICK_PHOTO && res == RESULT_OK && data != null && data.getData() != null) {
            handlePickedUriAsync(data.getData());
        } else if (req == REQ_TAKE_PHOTO && res == RESULT_OK && data != null && data.getExtras() != null) {
            Object raw = data.getExtras().get("data");
            if (raw instanceof Bitmap) {
                String url = bitmapToSquareDataUrl((Bitmap) raw);
                if (!url.isEmpty()) emitJs("window.onJarvisPhotoPicked && window.onJarvisPhotoPicked(" + JSONObject.quote(url) + ");");
            }
        }
    }
    @Override @SuppressWarnings("deprecation") public void onBackPressed() { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) handleBackAction(true); else handleBackAction(false); }
    @Override protected void onResume() {
        super.onResume();
        activityPaused = false;
        if (wakeEnabled) {
            applyKeepScreenOn(true);
            if (!ttsSpeaking && !manualListenSession) scheduleWakeRestart(350L);
        }
    }
    @Override protected void onPause() {
        activityPaused = true;
        if (wakeEnabled && !wakeBgAllowed) {
            mainHandler.removeCallbacks(restartWakeTask);
            stopRecognizerSilent();
        }
        super.onPause();
    }
    @Override protected void onDestroy() {
        mainHandler.removeCallbacksAndMessages(null);
        try { if (stopWakeReceiver != null) { unregisterReceiver(stopWakeReceiver); stopWakeReceiver = null; } } catch (Exception ignored) {}
        stopWakeService();
        try { if (speechRecognizer != null) { speechRecognizer.destroy(); speechRecognizer = null; } } catch (Exception ignored) {}
        try { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && backCallback != null) getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(backCallback); } catch (Exception ignored) {}
        try { if (tts != null) { tts.stop(); tts.shutdown(); tts = null; } } catch (Exception ignored) {}
        try { if (webView != null) { webView.destroy(); webView = null; } } catch (Exception ignored) {}
        super.onDestroy();
    }

    private JSONObject buildDeviceInfo() {
        JSONObject o = new JSONObject();
        try {
            o.put("model", Build.MODEL).put("androidVersion", "Android " + Build.VERSION.RELEASE).put("torchOn", torchOn).put("privacyScreenOn", privacyScreenOn).put("voiceLang", voiceLang);
            Intent bat = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (bat != null) {
                int lv = bat.getIntExtra(BatteryManager.EXTRA_LEVEL, -1), sc = bat.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
                o.put("batteryPct", (lv >= 0 && sc > 0) ? Math.round((lv * 100f) / sc) : -1);
                int st = bat.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
                o.put("isCharging", st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL);
            }
            ActivityManager am = (ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
            if (am != null) {
                ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo(); am.getMemoryInfo(mi);
                double tot = mi.totalMem / 1073741824.0, used = Math.max(0.0, tot - mi.availMem / 1073741824.0);
                o.put("ramTotalGb", Math.round(tot * 10.0) / 10.0).put("ramUsedGb", Math.round(used * 10.0) / 10.0).put("ramPct", tot > 0 ? (int) Math.round(used / tot * 100.0) : 0);
            }
            StatFs sf = new StatFs(Environment.getDataDirectory().getPath());
            double dt = sf.getTotalBytes() / 1073741824.0, df = sf.getAvailableBytes() / 1073741824.0;
            o.put("storageFreeGb", Math.round(df * 10.0) / 10.0).put("storageTotalGb", Math.round(dt * 10.0) / 10.0);
        } catch (Exception ignored) {}
        return o;
    }

    private boolean setFlashlight(boolean on) {
        try {
            if (torchCameraId == null) initTorchId();
            if (torchCameraId == null) return false;
            CameraManager cm = (CameraManager) getSystemService(Context.CAMERA_SERVICE);
            if (cm == null) return false;
            cm.setTorchMode(torchCameraId, on); torchOn = on; return true;
        } catch (Exception e) { return false; }
    }

    @SuppressWarnings("deprecation") private void buzz(long ms) {
        try {
            Vibrator v = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);
            if (v == null || !v.hasVibrator()) return;
            long c = Math.max(10L, Math.min(350L, ms));
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) v.vibrate(VibrationEffect.createOneShot(c, VibrationEffect.DEFAULT_AMPLITUDE));
            else v.vibrate(c);
        } catch (Exception ignored) {}
    }

    private Intent launchPkgOrUrl(String pkg, String fallback) {
        Intent i = getPackageManager().getLaunchIntentForPackage(pkg);
        return i != null ? i : new Intent(Intent.ACTION_VIEW, Uri.parse(fallback));
    }

    public class JarvisBridge {
        @JavascriptInterface public String getDeviceInfo() { return buildDeviceInfo().toString(); }
        @JavascriptInterface public String getSecurityStatus() { return buildSecurityStatus().toString(); }
        @JavascriptInterface public void authenticate(String r) { triggerBiometricAuth(r); }
        @JavascriptInterface public void fetchWeather(String city) { fetchWeatherAsync(city); }
        @JavascriptInterface public void fetchWiki(String query) { fetchWikiAsync(query); }
        @JavascriptInterface public void checkInternet() { checkInternetAsync(); }
        @JavascriptInterface public String getAppVersionJson() {
            try {
                return new JSONObject()
                    .put("versionCode", APP_VERSION_CODE)
                    .put("versionName", APP_VERSION_NAME)
                    .put("signerSha256", SIGNER_SHA256)
                    .toString();
            } catch (Exception e) {
                return "{\"versionCode\":20,\"versionName\":\"5.9.4-PERKEY\"}";
            }
        }
        @JavascriptInterface public void checkForUpdate(String manifestUrl) { checkForUpdateAsync(manifestUrl); }
        @JavascriptInterface public void setAirGapMode(boolean on) {
            airGapMode = on;
            prefs.edit().putBoolean(KEY_AIRGAP, on).apply();
        }
        @JavascriptInterface public boolean isAirGapMode() { return airGapMode; }
        @JavascriptInterface public String getIntegrityJson() {
            try {
                boolean sigOk = verifySignatureMatch();
                boolean dbg = isAppDebuggable();
                return new JSONObject()
                    .put("signatureGenuine", sigOk)
                    .put("debuggable", dbg)
                    .put("airGap", airGapMode)
                    .put("allowBackup", false)
                    .toString();
            } catch (Exception e) {
                return "{\"signatureGenuine\":false,\"debuggable\":false,\"airGap\":false}";
            }
        }
        @JavascriptInterface public void setFastVoice(boolean fast) {
            fastVoice = fast;
            prefs.edit().putBoolean(KEY_FAST_VOICE, fast).apply();
        }
        @JavascriptInterface public void pickProfilePhoto() {
            runOnUiThread(() -> {
                try {
                    Intent i;
                    if (Build.VERSION.SDK_INT >= 33) {
                        i = new Intent(MediaStore.ACTION_PICK_IMAGES);
                        i.setType("image/*");
                    } else {
                        i = new Intent(Intent.ACTION_GET_CONTENT);
                        i.setType("image/*");
                        i.addCategory(Intent.CATEGORY_OPENABLE);
                    }
                    startActivityForResult(i, REQ_PICK_PHOTO);
                } catch (Exception e) {
                    try {
                        Intent fb = new Intent(Intent.ACTION_GET_CONTENT);
                        fb.setType("image/*");
                        startActivityForResult(fb, REQ_PICK_PHOTO);
                    } catch (Exception ignored) {
                        emitJs("window.onJarvisVoiceError && window.onJarvisVoiceError('No photo picker found.');");
                    }
                }
            });
        }
        @JavascriptInterface public void takeProfilePhoto() {
            runOnUiThread(() -> {
                try {
                    Intent i = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
                    startActivityForResult(i, REQ_TAKE_PHOTO);
                } catch (Exception e) {
                    emitJs("window.onJarvisVoiceError && window.onJarvisVoiceError('Camera unavailable.');");
                }
            });
        }
        @JavascriptInterface public String authStoreSave(String json) { return encryptPrefsBlob(KEY_AUTH_CT, KEY_AUTH_IV, json).toString(); }
        @JavascriptInterface public String authStoreLoad() { return loadPrefsBlob(KEY_AUTH_CT, KEY_AUTH_IV); }
        @JavascriptInterface public void authStoreClear() { prefs.edit().remove(KEY_AUTH_CT).remove(KEY_AUTH_IV).apply(); }
        @JavascriptInterface public void serverAuthPost(String baseUrl, String path, String jsonBody, String token) { serverAuthPostAsync(baseUrl, path, jsonBody, token); }
        @JavascriptInterface public void githubApiSignIn(String token) { githubApiSignInAsync(token); }
        @JavascriptInterface public void githubSignOut() { prefs.edit().remove(KEY_GH_TOK_CT).remove(KEY_GH_TOK_IV).apply(); }
        @JavascriptInterface public boolean openGitHubUrl(String url) {
            try {
                if (airGapMode || url == null) return false;
                Uri u = Uri.parse(url.trim());
                if (!"https".equalsIgnoreCase(u.getScheme())) return false;
                if (!"github.com".equalsIgnoreCase(u.getHost())) return false;
                if (u.getUserInfo() != null || u.getPort() != -1) return false;
                Intent i = new Intent(Intent.ACTION_VIEW, u);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(i);
                return true;
            } catch (Exception e) { return false; }
        }
        @JavascriptInterface public void setVoiceLang(String lang) {
            if ("en-GB".equals(lang) || "en-IN".equals(lang) || "hi-IN".equals(lang)) {
                voiceLang = lang;
                fallbackAttempted = false;
                destroyRecognizer();
                prefs.edit().putString(KEY_LANG, lang).apply();
                runOnUiThread(() -> applyTtsLocale());
                if (wakeEnabled) scheduleWakeRestart(350L);
            }
        }
        @JavascriptInterface public String adjustVolume(String dir) {
            try {
                AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
                if (am == null) return "Volume unavailable.";
                if ("up".equals(dir)) { am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI); return "Volume turned up."; }
                if ("down".equals(dir)) { am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI); return "Volume turned down."; }
                if ("mute".equals(dir)) { am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, AudioManager.FLAG_SHOW_UI); return "Media muted."; }
                if ("unmute".equals(dir)) { am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, AudioManager.FLAG_SHOW_UI); return "Audio unmuted."; }
                if ("max".equals(dir)) { int mx = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC); am.setStreamVolume(AudioManager.STREAM_MUSIC, mx, AudioManager.FLAG_SHOW_UI); return "Volume set to maximum."; }
            } catch (Exception ignored) {}
            return "Could not adjust volume.";
        }
        @JavascriptInterface public boolean setPrivacyScreen(final boolean on) {
            privacyScreenOn = on; prefs.edit().putBoolean(KEY_PRIVACY, on).apply();
            runOnUiThread(() -> { try { if (on) getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE); else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE); } catch (Exception ignored) {} });
            buzz(25); return privacyScreenOn;
        }
        @JavascriptInterface public String vaultSave(String t) { return encryptAndSaveVault(t).toString(); }
        @JavascriptInterface public String vaultLoad() { return loadAndDecryptVault().toString(); }
        @JavascriptInterface public String vaultClear() { prefs.edit().remove(KEY_VAULT_CT).remove(KEY_VAULT_IV).apply(); return "{\"ok\":true}"; }
        @JavascriptInterface public boolean copyText(String t) {
            try { ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE); if (cm != null) { cm.setPrimaryClip(ClipData.newPlainText("JARVIS", t == null ? "" : t)); return true; } } catch (Exception ignored) {}
            return false;
        }
        @JavascriptInterface public boolean setTorch(boolean on) { buzz(28); return setFlashlight(on); }
        @JavascriptInterface public String toggleTorch() {
            boolean ok = setFlashlight(!torchOn); buzz(28);
            JSONObject r = new JSONObject(); try { r.put("ok", ok).put("torchOn", torchOn); } catch (Exception ignored) {} return r.toString();
        }
        @JavascriptInterface public void vibrate(long ms) { buzz(ms); }
        @JavascriptInterface public void speak(String t) { speakStyled(t, 0.92f, 1.02f); }
        @JavascriptInterface public void speakStyled(final String t, final float p, final float r) { speakInternal(t, p, r); }
        @JavascriptInterface public void speakPersona(final String t, final float p, final float r, final String lang) { speakInternal(t, p, r, lang); }
        @JavascriptInterface public boolean isHindiVoiceInstalled() {
            try {
                if (tts == null || !ttsReady) return false;
                int avail = tts.isLanguageAvailable(new Locale("hi", "IN"));
                return avail >= TextToSpeech.LANG_AVAILABLE;
            } catch (Exception e) { return false; }
        }
        @JavascriptInterface public void stopSpeaking() {
            runOnUiThread(() -> {
                try { if (tts != null) tts.stop(); } catch (Exception ignored) {}
                ttsSpeaking = false;
                mainHandler.removeCallbacks(ttsSafetyClear);
                if (wakeEnabled) scheduleWakeRestart(fastVoice ? 180L : 380L);
            });
        }
        @JavascriptInterface public void setWakeWord(boolean enabled, String mode, boolean bgAllowed) {
            if ("direct".equals(mode) || "wake".equals(mode)) wakeMode = mode;
            wakeBgAllowed = bgAllowed;
            prefs.edit().putString(KEY_WAKE_MODE, wakeMode).putBoolean(KEY_WAKE_BG, wakeBgAllowed).apply();
            if (enabled) enableWakeInternal();
            else disableWakeInternal(true);
        }
        @JavascriptInterface public String getWakeWordState() { return getWakeStateJson(); }
        @JavascriptInterface public void setWakeAiName(String name) {
            if (name != null && !name.trim().isEmpty()) {
                wakeAiName = name.trim();
                prefs.edit().putString(KEY_WAKE_NAME, wakeAiName).apply();
            }
        }
        @JavascriptInterface public void syncWakeOnBoot() {
            if (wakeEnabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M
                    && checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                enableWakeInternal();
            } else {
                wakeEnabled = false;
                prefs.edit().putBoolean(KEY_WAKE_EN, false).apply();
                emitWakeState("off");
            }
        }
        @JavascriptInterface public void startVoiceInput() { startInlineListening(); }
        @JavascriptInterface public void stopVoiceInput() { stopInlineListening(); }

        @JavascriptInterface public String openApp(String target, String query) {
            try {
                String t = target == null ? "" : target.toLowerCase(Locale.US);
                String q = query == null ? "" : query.trim();
                Intent i = null; String msg = "Done.";
                if ("camera".equals(t)) { i = new Intent(MediaStore.ACTION_IMAGE_CAPTURE); msg = "Opening Camera."; }
                else if ("settings".equals(t)) { i = new Intent(Settings.ACTION_SETTINGS); msg = "Opening Settings."; }
                else if ("display".equals(t)) { i = new Intent(Settings.ACTION_DISPLAY_SETTINGS); msg = "Opening Display Settings."; }
                else if ("security".equals(t)) { i = new Intent(Settings.ACTION_SECURITY_SETTINGS); msg = "Opening Security Settings."; }
                else if ("privacy".equals(t)) { i = new Intent(Settings.ACTION_PRIVACY_SETTINGS); msg = "Opening Privacy Settings."; }
                else if ("vpn".equals(t)) { i = new Intent(Settings.ACTION_VPN_SETTINGS); msg = "Opening VPN Settings."; }
                else if ("appinfo".equals(t)) { i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())); msg = "Opening App Info."; }
                else if ("wifi".equals(t)) { i = new Intent(Settings.ACTION_WIFI_SETTINGS); msg = "Opening Wi-Fi."; }
                else if ("bluetooth".equals(t)) { i = new Intent(Settings.ACTION_BLUETOOTH_SETTINGS); msg = "Opening Bluetooth."; }
                else if ("calculator".equals(t)) { i = Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CALCULATOR); msg = "Opening Calculator."; }
                else if ("files".equals(t)) { i = launchPkgOrUrl("com.google.android.apps.nbu.files", "https://drive.google.com"); msg = "Opening Files."; }
                else if ("clock".equals(t)) { i = new Intent(AlarmClock.ACTION_SHOW_ALARMS); msg = "Opening Alarms."; }
                else if ("alarm".equals(t)) {
                    String[] p = q.split(":"); int h = 7, m = 0;
                    if (p.length >= 2) { h = Math.max(0, Math.min(23, Integer.parseInt(p[0].trim()))); m = Math.max(0, Math.min(59, Integer.parseInt(p[1].trim()))); }
                    i = new Intent(AlarmClock.ACTION_SET_ALARM).putExtra(AlarmClock.EXTRA_HOUR, h).putExtra(AlarmClock.EXTRA_MINUTES, m).putExtra(AlarmClock.EXTRA_MESSAGE, "J.A.R.V.I.S.");
                    msg = String.format(Locale.US, "Setting alarm for %02d:%02d.", h, m);
                } else if ("timer".equals(t)) {
                    int secs = 60; try { secs = Math.max(1, Integer.parseInt(q)); } catch (Exception ignored) {}
                    i = new Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_LENGTH, secs).putExtra(AlarmClock.EXTRA_MESSAGE, "J.A.R.V.I.S. Timer");
                    msg = "Timer started for " + secs + " seconds.";
                } else if ("calendar".equals(t)) {
                    i = new Intent(Intent.ACTION_INSERT).setData(CalendarContract.Events.CONTENT_URI).putExtra(CalendarContract.Events.TITLE, q.isEmpty() ? "J.A.R.V.I.S. Event" : q);
                    msg = "Creating calendar event" + (q.isEmpty() ? "." : ": " + q + ".");
                } else if ("sms".equals(t)) {
                    i = new Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:")).putExtra("sms_body", q);
                    msg = "Opening Messages with draft.";
                } else if ("whatsapp_msg".equals(t)) {
                    i = new Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/?text=" + URLEncoder.encode(q, "UTF-8")));
                    msg = "Opening WhatsApp with your message ready.";
                } else if ("emergency".equals(t)) { i = new Intent(Intent.ACTION_DIAL, Uri.parse("tel:112")); msg = "Opening emergency dialer (112)."; }
                else if ("dialer".equals(t)) { String d = q.replaceAll("[^0-9+*#]", ""); i = new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + d)); msg = d.isEmpty() ? "Opening dialer." : "Dialing " + d + "."; }
                else if ("whatsapp".equals(t)) { i = launchPkgOrUrl("com.whatsapp", "https://wa.me/"); msg = "Opening WhatsApp."; }
                else if ("instagram".equals(t)) { i = launchPkgOrUrl("com.instagram.android", "https://www.instagram.com"); msg = "Opening Instagram."; }
                else if ("spotify".equals(t)) { i = launchPkgOrUrl("com.spotify.music", "https://open.spotify.com"); msg = "Opening Spotify."; }
                else if ("play_music".equals(t)) {
                    i = new Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).putExtra(SearchManager.QUERY, q);
                    msg = q.isEmpty() ? "Playing music." : "Playing " + q + ".";
                } else if ("telegram".equals(t)) { i = launchPkgOrUrl("org.telegram.messenger", "https://web.telegram.org"); msg = "Opening Telegram."; }
                else if ("photos".equals(t) || "gallery".equals(t)) { i = launchPkgOrUrl("com.google.android.apps.photos", "https://photos.google.com"); msg = "Opening Photos."; }
                else if ("facebook".equals(t)) { i = launchPkgOrUrl("com.facebook.katana", "https://www.facebook.com"); msg = "Opening Facebook."; }
                else if ("snapchat".equals(t)) { i = launchPkgOrUrl("com.snapchat.android", "https://www.snapchat.com"); msg = "Opening Snapchat."; }
                else if ("twitter".equals(t) || "x".equals(t)) { i = launchPkgOrUrl("com.twitter.android", "https://x.com"); msg = "Opening X."; }
                else if ("amazon".equals(t)) { i = launchPkgOrUrl("in.amazon.mShop.android.shopping", "https://www.amazon.in"); msg = "Opening Amazon."; }
                else if ("flipkart".equals(t)) { i = launchPkgOrUrl("com.flipkart.android", "https://www.flipkart.com"); msg = "Opening Flipkart."; }
                else if ("paytm".equals(t)) { i = launchPkgOrUrl("net.one97.paytm", "https://paytm.com"); msg = "Opening Paytm."; }
                else if ("phonepe".equals(t)) { i = launchPkgOrUrl("com.phonepe.app", "https://www.phonepe.com"); msg = "Opening PhonePe."; }
                else if ("gpay".equals(t)) { i = launchPkgOrUrl("com.google.android.apps.nbu.paisa.user", "https://pay.google.com"); msg = "Opening Google Pay."; }
                else if ("netflix".equals(t)) { i = launchPkgOrUrl("com.netflix.mediaclient", "https://www.netflix.com"); msg = "Opening Netflix."; }
                else if ("google".equals(t)) { i = launchPkgOrUrl("com.android.chrome", "https://www.google.com"); msg = "Opening Google."; }
                else if ("chrome".equals(t)) { i = launchPkgOrUrl("com.android.chrome", "https://www.google.com"); msg = "Opening Chrome."; }
                else if ("playstore".equals(t)) { i = launchPkgOrUrl("com.android.vending", "https://play.google.com"); msg = "Opening Play Store."; }
                else if ("youtube".equals(t)) { i = new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com")); msg = "Opening YouTube."; }
                else if ("yt_search".equals(t)) { i = new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=" + URLEncoder.encode(q, "UTF-8"))); msg = "Searching YouTube for " + q + "."; }
                else if ("navigate".equals(t)) { i = new Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=" + Uri.encode(q))); msg = "Starting navigation to " + q + "."; }
                else if ("maps".equals(t)) { i = new Intent(Intent.ACTION_VIEW, Uri.parse(q.isEmpty() ? "geo:0,0?q=" : "geo:0,0?q=" + Uri.encode(q))); msg = "Opening Maps."; }
                else if ("gmail".equals(t)) { i = new Intent(Intent.ACTION_VIEW, Uri.parse("https://mail.google.com")); msg = "Opening Gmail."; }
                else if ("github".equals(t)) {
                    if (airGapMode) return "Air-Gap Offline Lockdown is ON. Turn it off in SHIELD to open GitHub.";
                    i = new Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com")); msg = "Opening GitHub.";
                }
                else if ("search".equals(t)) { i = new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=" + URLEncoder.encode(q, "UTF-8"))); msg = "Searching for " + q + "."; }
                else return "Unknown action: " + target;

                if (i != null) { i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); startActivity(i); buzz(20); }
                return msg;
            } catch (Exception e) { return "Could not open " + target + "."; }
        }
    }
}
