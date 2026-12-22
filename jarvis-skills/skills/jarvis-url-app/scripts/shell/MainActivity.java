package app.jarvis.urlapp;

// URL 하나를 독립 앱처럼 띄우는 안드로이드 껍데기 (Hermit 의 "라이트 앱"과 같은 방식).
// 안드로이드 기본 API 만 쓴다 (androidx 등 외부 라이브러리 없음). 앱마다 다른 값은 모두
// assets/urlapp.json 에서 읽으므로 이 코드는 한 번만 컴파일해 모든 앱이 같이 쓴다.

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.os.Environment;
import android.provider.MediaStore;
import android.util.Base64;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.webkit.GeolocationPermissions;
import android.webkit.JavascriptInterface;
import android.webkit.MimeTypeMap;
import android.webkit.PermissionRequest;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.URLUtil;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class MainActivity extends Activity {
    static final String ACTION_HOME = "app.jarvis.urlapp.action.HOME";
    static final String ACTION_BROWSER = "app.jarvis.urlapp.action.BROWSER";
    static final String ACTION_CARDS = "app.jarvis.urlapp.action.CARDS"; // 카드 자동 등록 설정 (그 기능이 있는 앱만)
    static final String ACTION_UPDATE = "app.jarvis.urlapp.action.UPDATE"; // 업데이트 확인 (업데이트 주소가 있는 앱만)
    static final String ACTION_MIC = "app.jarvis.urlapp.action.MIC"; // 마이크 모드 (위젯의 마이크 단추·바로가기, --mic 앱만)
    static final String ACTION_HOTWORD = "app.jarvis.urlapp.action.HOTWORD"; // '하이 자비스' 설정 (--hotword 앱만)
    static final String ACTION_OPEN = "app.jarvis.urlapp.action.OPEN"; // 알림을 눌렀을 때: extra "path"(같은 사이트 경로)를 연다
    private static final int REQ_FILES = 41;
    private static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;

    private JSONObject cfg;
    private String startUrl;
    private final ArrayList<String> ownHosts = new ArrayList<>();
    private boolean linksToBrowser;
    private boolean fullscreen;
    private int themeColor;
    private int bgColor;

    private FrameLayout root;
    private View statusBg;
    private FrameLayout content;
    private WebView web;
    private ProgressBar progress;
    private View errorView;
    private boolean mainFrameError;
    private String failedUrl;
    private View customView;
    private WebChromeClient.CustomViewCallback customCallback;
    private ValueCallback<Uri[]> fileCallback;
    private Object backCallback; // API 33+ 의 OnBackInvokedCallback (옛 기기에서 클래스를 건드리지 않으려고 Object)
    private boolean backRegistered;

    // 페이지가 만든 파일(blob:, data:) 받기. 도우미 스크립트(assets/urlapp-download.js)는 자기 사이트의 맨 위 화면에만
    // 넣고, 앱과의 통신은 실행할 때마다 새로 만드는 토큰이 있어야 한다 (다른 사이트의 iframe 은 토큰을 모른다).
    private static final long MAX_DOWNLOAD = 200L * 1024 * 1024;
    private final String dlToken = newToken();
    private String downloadJs;
    private String widgetJs; // 위젯이 있는 앱만 (assets/urlapp-widget.js)

    // 음성 (--mic 로 만든 앱만): 웹 음성 기능을 폰의 음성 인식·읽어 주기로 대신하는 도우미(assets/urlapp-speech.js),
    // 사이트의 getUserMedia 마이크 허락, 마이크 모드(사이트의 urlappMic 또는 앱이 직접 하는 대화 VoiceChat + urlappAsk).
    private static final int REQ_MIC = 41;
    private String speechJs;
    // 1.47: 음성·알림 도우미를 문서 시작 스크립트로 걸었으면 null, 못 걸었으면 그 이유 (그때는 예전처럼 페이지 시작·보임·끝에 넣는다)
    private String docStartNote = "off";
    private Voice voice;
    private VoiceChat chat;
    private boolean pageReady;  // 자기 사이트 페이지를 다 읽었다
    private boolean coachAsked; // --coach: 이 화면에서 코치 설정 창을 한 번 띄웠다
    private boolean micPending; // 마이크 단추로 열렸다: 페이지가 뜨면 음성 대화를 시작한다
    private boolean micAsking;
    private boolean resumed;    // 앱이 앞에 보이는 중 (사이트의 듣기는 이때만)
    // 이어폰 통화 마이크 (--bt-mic): 사이트가 urlappBluetoothMic(true) 로 잡아 둔 것 (서버 녹음·연속 대화용). 앱이 뒤로 가면 놓는다
    private static final String BT_SITE = "site";
    private BtMic.Listener btListener;
    private CallService.Listener callListener; // 이어폰 통화 모드(--call-mode) 상태를 사이트에 (urlappcallmode 이벤트)
    private final ArrayList<Runnable[]> micWaiters = new ArrayList<>(); // {허락되면, 거절되면}

    // 알림 (--notify 로 만든 앱만): 웹 알림(Notification)을 폰 알림으로 (assets/urlapp-notify.js), 15분마다 사이트 알림 확인(NotifyJob)
    private static final int REQ_NOTIFY = 42;
    // 차량 블루투스 → 운전 모드 (--car-bt): 이 화면이 살아 있는 동안의 상태
    private static final int REQ_CAR_BT = 43;
    private Boolean carLast;        // 마지막으로 본 '차 연결' (null = 아직 안 봄)
    private boolean carAutoOn;      // 앱이 운전 모드를 켰음 (끊어지면 끈다 — 사용자가 직접 켠 것은 건드리지 않음)
    private boolean carPageInit;    // 새 페이지가 열림 → 차가 연결돼 있으면 켠다
    private boolean carEverOn;      // 이 화면에서 한 번이라도 켰음 (페이지를 다시 열면 조용히 다시 켠다)
    private boolean carAsking;
    private android.content.BroadcastReceiver carRx;
    private Object carAudio;        // AudioDeviceCallback (안드로이드 6+)
    private String notifyJs;
    private boolean notifyAsking;
    // 1.49 위치 (--location 으로 만든 앱만): 사이트의 navigator.geolocation(자기 사이트만, 물을 때 한 번 OS 권한)과
    // window.urlappGetLocation(timeoutMs) 한 번 재기 (assets/urlapp-location.js — LocationOnce). 늘 따라다니지 않는다.
    private static final int REQ_LOC = 44;
    private boolean locationOn;
    private String locationJs;
    private boolean locAsking;
    private final ArrayList<Runnable[]> locWaiters = new ArrayList<>();
    private final HashMap<String, PendingFile> pendingFiles = new HashMap<>();

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        cfg = loadConfig();
        startUrl = cfg.optString("url");
        JSONArray hosts = cfg.optJSONArray("hosts");
        if (hosts != null) {
            for (int i = 0; i < hosts.length(); i++) ownHosts.add(hosts.optString(i).toLowerCase(Locale.ROOT));
        }
        linksToBrowser = !"app".equals(cfg.optString("external", "browser"));
        fullscreen = cfg.optBoolean("fullscreen", false);
        themeColor = parseColor(cfg.optString("theme_color"), Color.WHITE);
        bgColor = parseColor(cfg.optString("background_color"), Color.WHITE);
        boolean night = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        if (night && Build.VERSION.SDK_INT >= 29) {
            // 안드로이드 10+ 다크 모드에서는 웹 화면도 어두운 화면을 요청하므로, 사이트가 준 다크용 색을 쓴다.
            themeColor = parseColor(cfg.optString("theme_color_dark"), themeColor);
        }
        if (cfg.optBoolean("keep_awake", false)) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }

        root = new FrameLayout(this);
        root.setBackgroundColor(bgColor);
        statusBg = new View(this);
        statusBg.setBackgroundColor(themeColor);
        root.addView(statusBg, new FrameLayout.LayoutParams(MATCH, 0, Gravity.TOP));
        content = new FrameLayout(this);
        root.addView(content, new FrameLayout.LayoutParams(MATCH, MATCH));

        web = new WebView(this);
        web.setBackgroundColor(bgColor);
        content.addView(web, new FrameLayout.LayoutParams(MATCH, MATCH));

        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);
        progress.setIndeterminate(false);
        progress.setProgressTintList(ColorStateList.valueOf(accentColor()));
        progress.setVisibility(View.GONE);
        content.addView(progress, new FrameLayout.LayoutParams(MATCH, dp(4), Gravity.TOP));

        setContentView(root);
        setupSystemBars();
        setupWebView();

        if (state == null) {
            Context appCtx = getApplicationContext(); // 호출어를 뺀 버전이면 남은 음성 모델을 지운다 (뒤에서)
            new Thread(() -> HotwordModel.cleanupIfUnused(appCtx), "hotword-cleanup").start();
            Intent in = getIntent();
            if (!handleViewLink(in) && (!handleShortcut(in) || ACTION_CARDS.equals(in.getAction()))) web.loadUrl(startUrl);
            maybeOfferCards();
        } else if (web.restoreState(state) == null) { // 화면 회전·다크 모드 전환 뒤에는 보던 페이지를 되살린다
            web.loadUrl(startUrl);
        }
        updateBackHandling();
    }

    // ---------- 설정 ----------

    private JSONObject loadConfig() {
        try {
            return new JSONObject(readAsset("urlapp.json"));
        } catch (Exception e) {
            throw new IllegalStateException("assets/urlapp.json 을 읽을 수 없습니다", e);
        }
    }

    private String readAsset(String name) throws IOException {
        try (InputStream in = getAssets().open(name)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private String readAssetOrNull(String name) {
        try {
            return readAsset(name);
        } catch (IOException e) {
            return null; // 이 앱에는 없는 기능
        }
    }

    private static String newToken() {
        byte[] b = new byte[24];
        new SecureRandom().nextBytes(b);
        StringBuilder sb = new StringBuilder();
        for (byte x : b) sb.append(String.format(Locale.ROOT, "%02x", x));
        return sb.toString();
    }

    private static int parseColor(String s, int fallback) {
        try {
            return s == null || s.isEmpty() ? fallback : Color.parseColor(s);
        } catch (IllegalArgumentException e) {
            return fallback;
        }
    }

    private static boolean isLight(int c) {
        double y = 0.299 * Color.red(c) + 0.587 * Color.green(c) + 0.114 * Color.blue(c);
        return y > 160;
    }

    private int accentColor() {
        int explicit = parseColor(cfg.optString("accent"), 0);
        if (explicit != 0) return explicit;
        // 진행 막대는 웹 화면 위에 그려지므로 배경과 구분되는 색을 쓴다.
        if (Math.abs(luma(themeColor) - luma(bgColor)) > 60) return themeColor;
        return isLight(bgColor) ? Color.rgb(26, 115, 232) : Color.rgb(138, 180, 248);
    }

    private static double luma(int c) {
        return 0.299 * Color.red(c) + 0.587 * Color.green(c) + 0.114 * Color.blue(c);
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    private static String t(String ko, String en) {
        return "ko".equals(Locale.getDefault().getLanguage()) ? ko : en;
    }

    /** 지난번에 앱이 꺼진 이유 (CrashLog — 이 폰 앱 안에만 있던 기록). '복사'로 그대로 전할 수 있다. */
    private void showCrash(String text) {
        try {
            new AlertDialog.Builder(this)
                    .setTitle(t("지난번에 앱이 꺼진 이유", "Why the app closed last time"))
                    .setMessage(text + "\n" + t("같은 일이 되풀이되면 '복사'를 눌러 앱을 만든 사람에게 전해 주세요.",
                            "If it keeps happening, tap Copy and send it to whoever made the app."))
                    .setPositiveButton(t("복사", "Copy"), (d, w) -> {
                        android.content.ClipboardManager cm =
                                (android.content.ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                        if (cm != null) {
                            cm.setPrimaryClip(ClipData.newPlainText("crash", text));
                            Toast.makeText(this, t("복사했어요", "Copied"), Toast.LENGTH_SHORT).show();
                        }
                    })
                    .setNegativeButton(t("닫기", "Close"), null)
                    .show();
        } catch (RuntimeException ignored) {
            // 창을 못 띄우면 그냥 넘어간다
        }
    }

    // ---------- 상태 표시줄·내비게이션 바 ----------

    @SuppressWarnings("deprecation")
    private void setupSystemBars() {
        Window w = getWindow();
        if (Build.VERSION.SDK_INT >= 35 || (fullscreen && Build.VERSION.SDK_INT >= 30)) {
            // 안드로이드 15+ 는 화면 끝까지 그리기(edge-to-edge)가 강제된다. 막대 아래 영역은 직접 칠하고,
            // 웹 화면은 막대·노치·키보드 영역만큼 띄운다 (키보드가 올라오면 웹 화면이 줄어든다).
            w.setDecorFitsSystemWindows(false);
            root.setOnApplyWindowInsetsListener((v, insets) -> {
                int types = WindowInsets.Type.displayCutout() | WindowInsets.Type.ime();
                if (!fullscreen || customView != null) types |= WindowInsets.Type.systemBars();
                android.graphics.Insets in = insets.getInsets(types);
                FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) content.getLayoutParams();
                lp.setMargins(in.left, in.top, in.right, in.bottom);
                content.setLayoutParams(lp);
                ViewGroup.LayoutParams sp = statusBg.getLayoutParams();
                sp.height = in.top;
                statusBg.setLayoutParams(sp);
                return WindowInsets.CONSUMED;
            });
        } else {
            w.setStatusBarColor(themeColor);
            w.setNavigationBarColor(bgColor);
            if (fullscreen) w.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        }
        applyBarAppearance();
        if (fullscreen) setBarsHidden(true);
    }

    @SuppressWarnings("deprecation")
    private void applyBarAppearance() {
        boolean lightStatus = isLight(themeColor);
        boolean lightNav = isLight(bgColor);
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController c = getWindow().getInsetsController();
            if (c == null) return;
            int mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                    | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
            int val = (lightStatus ? WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS : 0)
                    | (lightNav ? WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS : 0);
            c.setSystemBarsAppearance(val, mask);
        } else {
            View d = getWindow().getDecorView();
            int f = d.getSystemUiVisibility();
            f = lightStatus ? (f | View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR) : (f & ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
            if (Build.VERSION.SDK_INT >= 26) {
                f = lightNav ? (f | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR) : (f & ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
            }
            d.setSystemUiVisibility(f);
        }
    }

    @SuppressWarnings("deprecation")
    private void setBarsHidden(boolean hide) {
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController c = getWindow().getInsetsController();
            if (c == null) return;
            if (hide) {
                c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                c.hide(WindowInsets.Type.systemBars());
            } else {
                c.show(WindowInsets.Type.systemBars());
            }
        } else {
            View d = getWindow().getDecorView();
            if (hide) {
                d.setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION);
            } else {
                d.setSystemUiVisibility(0);
                applyBarAppearance();
            }
        }
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus && (fullscreen || customView != null)) setBarsHidden(true);
    }

    // ---------- 웹 화면 ----------

    private void setupWebView() {
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setSupportZoom(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setAllowFileAccess(false);
        s.setSupportMultipleWindows(false); // target=_blank 링크는 같은 화면에서 연다
        s.setJavaScriptCanOpenWindowsAutomatically(false);
        locationOn = cfg.optBoolean("location", false); // 1.49
        s.setGeolocationEnabled(locationOn);
        if (cfg.optBoolean("desktop", false)) s.setUserAgentString(desktopUserAgent(s.getUserAgentString()));
        // --live: 사이트를 자주 고치는 앱. 저장(캐시)한 화면·스크립트를 쓰지 않고 늘 서버에서 새로 받는다 (고친 내용이 바로 보이게)
        if (cfg.optBoolean("live", false)) s.setCacheMode(WebSettings.LOAD_NO_CACHE);
        if ("darken".equals(cfg.optString("dark")) && Build.VERSION.SDK_INT >= 33) {
            // 기기가 다크 모드일 때, 다크 모드를 지원하지 않는 사이트를 자동으로 어둡게 칠한다.
            s.setAlgorithmicDarkeningAllowed(true);
        }

        CookieManager cookies = CookieManager.getInstance();
        cookies.setAcceptCookie(true);
        cookies.setAcceptThirdPartyCookies(web, true);

        downloadJs = readAssetOrNull("urlapp-download.js");
        widgetJs = readAssetOrNull("urlapp-widget.js");
        if (downloadJs != null || widgetJs != null) web.addJavascriptInterface(new Bridge(), "UrlAppBridge");
        speechJs = readAssetOrNull("urlapp-speech.js");
        if (speechJs != null) web.addJavascriptInterface(new SpeechBridge(), "UrlAppSpeech");
        if (speechJs != null && BtMic.built(this)) { // 이어폰 마이크가 붙거나 끊기면 사이트에 알린다 (urlappbluetoothmic 이벤트)
            btListener = m -> {
                sendBtMic("", m);
                TtsVolume.keys(this); // 볼륨 버튼 = 지금 목소리가 나가는 길 (통화 소리면 통화 음량)
            };
            BtMic.get(this).addListener(btListener);
        }
        if (speechJs != null && CallService.built(this)) {
            callListener = () -> {
                sendCall("", null);
                if (CallService.on()) runOnUiThread(this::yieldMicToCall); // 1.48: 어디서 켰든 (이어폰 단추·알림·설정 창)
            };
            CallService.addListener(callListener);
        }
        notifyJs = readAssetOrNull("urlapp-notify.js");
        if (notifyJs != null) web.addJavascriptInterface(new NotifyBridge(), "UrlAppNotify");
        locationJs = locationOn ? readAssetOrNull("urlapp-location.js") : null; // 1.49
        if (locationJs != null) web.addJavascriptInterface(new LocationBridge(), "UrlAppLocation");
        if (AlarmSync.enabled(this)) web.addJavascriptInterface(new AlarmBridge(), "UrlAppAlarms");
        if (CoachApi.enabled(this)) web.addJavascriptInterface(new CoachBridge(), "UrlAppCoach"); // --coach: 말·채팅으로 앱 제어
        addDocStart();

        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                return route(r.getUrl(), r.hasGesture() && !r.isRedirect());
            }

            @Override
            public void onPageStarted(WebView v, String url, Bitmap favicon) {
                mainFrameError = false;
                pageReady = false;
                if (docStartNote != null) injectSpeech(url); // 1.47: 문서 시작 스크립트를 못 걸었으면 되도록 일찍 (그래도 늦을 수 있다)
            }

            @Override
            public void onPageCommitVisible(WebView v, String url) {
                injectSpeech(url); // 음성 도우미는 되도록 일찍 (사이트가 음성 기능을 찾기 전에)
            }

            @Override
            public void onPageFinished(WebView v, String url) {
                if (!mainFrameError && errorView != null) errorView.setVisibility(View.GONE);
                injectHelpers(url);
                updateBackHandling();
                pageReady = !mainFrameError && url != null && isOwnHost(Uri.parse(url).getHost());
                if (pageReady && speechJs != null) voice().warmTts(); // 1.47: 첫 인사가 엔진 준비를 기다리지 않게
                if (pageReady && micPending) startMicMode();
                if (pageReady) clickStartTab(url, false);
                if (pageReady && CarBt.enabled(MainActivity.this)) { // 새 페이지: 이미 차에 연결돼 있으면 운전 모드
                    carPageInit = true;
                    v.postDelayed(MainActivity.this::carCheck, 1200);
                }
            }

            @Override
            public void doUpdateVisitedHistory(WebView v, String url, boolean isReload) {
                updateBackHandling();
            }

            @Override
            public void onReceivedError(WebView v, WebResourceRequest r, WebResourceError e) {
                if (r.isForMainFrame()) {
                    mainFrameError = true;
                    failedUrl = r.getUrl().toString();
                    showError();
                }
            }

            @Override
            public boolean onRenderProcessGone(WebView v, RenderProcessGoneDetail detail) {
                // 웹 화면 프로세스가 죽어도 앱 전체가 꺼지지 않게 화면을 새로 만든다.
                if (v == web) {
                    content.removeView(web);
                    web.destroy();
                    web = null;
                    recreate();
                }
                return true;
            }
        });

        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView v, int p) {
                progress.setProgress(p);
                progress.setVisibility(p >= 100 ? View.GONE : View.VISIBLE);
            }

            @Override
            public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
                return openFileChooser(cb, p);
            }

            @Override
            public void onShowCustomView(View view, CustomViewCallback cb) {
                enterCustomView(view, cb);
            }

            @Override
            public void onHideCustomView() {
                exitCustomView();
            }

            @Override
            public void onPermissionRequest(PermissionRequest r) {
                runOnUiThread(() -> webPermission(r));
            }

            @Override
            public void onGeolocationPermissionsShowPrompt(String origin, GeolocationPermissions.Callback cb) {
                runOnUiThread(() -> geoPrompt(origin, cb)); // 1.49
            }
        });

        web.setDownloadListener((url, ua, disposition, mime, length) -> download(url, ua, disposition, mime));
    }

    private static String desktopUserAgent(String ua) {
        return ua.replaceAll("\\(Linux; Android[^)]*\\)", "(X11; Linux x86_64)").replace(" Mobile", "");
    }

    private boolean isOwnHost(String host) {
        if (host == null) return false;
        String h = host.toLowerCase(Locale.ROOT);
        for (String own : ownHosts) {
            if (h.equals(own) || h.endsWith("." + own)) return true;
        }
        return false;
    }

    /** true 를 돌려주면 웹 화면이 그 주소를 열지 않는다. */
    private boolean route(Uri uri, boolean userTapped) {
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        switch (scheme) {
            case "http":
            case "https":
                // Google 로그인 화면은 앱 안 웹 화면(WebView)에서 열면 Google 이 막는다 (403 disallowed_useragent).
                // 크롬(Custom Tab)에서 열고, 사이트가 로그인 결과를 앱으로 돌려보내면(아래 handleViewLink) 이어 간다.
                if (isGoogleSignIn(uri)) {
                    openSignInTab(uri);
                    return true;
                }
                // 사용자가 직접 누른 다른 사이트 링크만 브라우저로 보낸다. 로그인처럼 페이지가 스스로
                // 넘어가는 이동(리디렉션, 스크립트 이동)은 앱 안에 둔다.
                if (!linksToBrowser || !userTapped || isOwnHost(uri.getHost())) return false;
                openExternal(new Intent(Intent.ACTION_VIEW, uri));
                return true;
            case "about":
            case "data":
            case "blob":
            case "javascript":
                return false;
            case "file":
            case "content":
                return true; // 웹 페이지가 기기 안 파일을 열지 못하게 막는다
            case "intent":
                try {
                    Intent i = Intent.parseUri(uri.toString(), Intent.URI_INTENT_SCHEME);
                    i.addCategory(Intent.CATEGORY_BROWSABLE);
                    i.setComponent(null); // 웹 페이지가 특정 앱의 내부 화면을 직접 부르지 못하게
                    i.setSelector(null);
                    if (!startSafely(i)) {
                        String fallback = i.getStringExtra("browser_fallback_url");
                        if (fallback != null && (fallback.startsWith("https://") || fallback.startsWith("http://"))) {
                            web.loadUrl(fallback);
                        } else {
                            toast(t("이 링크를 열 앱이 없어요.", "No app can open this link."));
                        }
                    }
                } catch (URISyntaxException e) {
                    toast(t("이 링크를 열 수 없어요.", "Can't open this link."));
                }
                return true;
            default: // tel:, mailto:, sms:, market:, 카카오톡·카카오맵(kakaomap://) 같은 앱 링크
                if (!startSafely(new Intent(Intent.ACTION_VIEW, uri))) {
                    toast("kakaomap".equals(scheme) ? t("카카오맵 앱이 없어요 — Play 스토어에서 '카카오맵'을 설치해 주세요.",
                            "KakaoMap is not installed.") : t("이 링크를 열 앱이 없어요.", "No app can open this link."));
                }
                return true;
        }
    }

    /** Google 계정 로그인·동의 화면 (WebView 에서는 Google 이 막는 곳). */
    static boolean isGoogleSignIn(Uri uri) {
        String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
        if (!"accounts.google.com".equals(host)) return false;
        String path = uri.getPath() == null ? "" : uri.getPath();
        return !path.startsWith("/gsi/client") && !path.startsWith("/gsi/style"); // 스크립트·스타일은 그대로
    }

    /** 크롬 Custom Tab(없으면 기본 브라우저)으로 연다. 앱 안 화면은 그대로 남아 로그인 뒤 돌아올 자리가 된다. */
    private void openSignInTab(Uri uri) {
        Intent i = new Intent(Intent.ACTION_VIEW, uri);
        Bundle extras = new Bundle();
        extras.putBinder("android.support.customtabs.extra.SESSION", null); // Custom Tab 으로 열어 달라는 표시
        i.putExtras(extras);
        i.putExtra("android.support.customtabs.extra.TOOLBAR_COLOR", themeColor);
        toast(t("Google 로그인은 크롬에서 열어요. 끝나면 앱으로 돌아와요.", "Google sign-in opens in Chrome, then returns here."));
        openExternal(i);
    }

    /**
     * 이 앱의 사이트 주소로 앱이 열렸을 때 (예: 크롬에서 Google 로그인을 마친 사이트가 "앱으로 돌아가기"로 부름).
     * ?urlapp_return=<원래 주소> 가 있으면 그 주소(해시의 로그인 결과 포함)를 연다. 자기 사이트(https) 주소만.
     */
    private boolean handleViewLink(Intent i) {
        if (i == null || !Intent.ACTION_VIEW.equals(i.getAction()) || i.getData() == null) return false;
        Uri u = i.getData();
        if (!"https".equalsIgnoreCase(u.getScheme()) || !isOwnHost(u.getHost())) return false;
        String back = null;
        try {
            back = u.getQueryParameter("urlapp_return");
        } catch (RuntimeException e) {
            back = null;
        }
        String target = back != null ? back : u.toString();
        Uri b = Uri.parse(target);
        if (!"https".equalsIgnoreCase(b.getScheme()) || !isOwnHost(b.getHost())) return false;
        String cur = web.getUrl();
        if (cur != null && noFragment(cur).equals(noFragment(target)) && !cur.equals(target)) {
            // 같은 페이지에서 #… 만 다르면 웹 화면은 다시 읽지 않는다 → 주소를 바꾼 뒤 다시 읽어 사이트의 시작 코드가 #… 를 보게
            web.evaluateJavascript("(function(u){try{history.replaceState(history.state,'',u);location.reload();}"
                    + "catch(e){location.href=u;}})(" + JSONObject.quote(target) + ")", null);
        } else {
            web.loadUrl(target);
        }
        return true;
    }

    private static String noFragment(String url) {
        int h = url.indexOf('#');
        return h < 0 ? url : url.substring(0, h);
    }

    private boolean startSafely(Intent i) {
        try {
            startActivity(i);
            return true;
        } catch (ActivityNotFoundException | SecurityException e) {
            return false;
        }
    }

    private void openExternal(Intent i) {
        if (!startSafely(i)) toast(t("이 링크를 열 앱이 없어요.", "No app can open this link."));
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }

    // ---------- 오류 화면 ----------

    private void showError() {
        if (errorView == null) {
            LinearLayout box = new LinearLayout(this);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setGravity(Gravity.CENTER);
            box.setPadding(dp(32), dp(32), dp(32), dp(32));
            box.setBackgroundColor(bgColor);
            box.setClickable(true);
            int fg = isLight(bgColor) ? Color.rgb(32, 33, 36) : Color.rgb(232, 234, 237);

            TextView title = new TextView(this);
            title.setText(t("페이지를 열 수 없어요", "Can't open this page"));
            title.setTextSize(20);
            title.setTypeface(Typeface.DEFAULT_BOLD);
            title.setTextColor(fg);
            title.setGravity(Gravity.CENTER);
            box.addView(title);

            TextView msg = new TextView(this);
            msg.setText(t("인터넷 연결을 확인한 뒤 다시 시도해 주세요.", "Check your connection and try again."));
            msg.setTextSize(15);
            msg.setTextColor(fg);
            msg.setGravity(Gravity.CENTER);
            msg.setPadding(0, dp(12), 0, dp(20));
            box.addView(msg);

            Button retry = new Button(this);
            retry.setText(t("다시 시도", "Try again"));
            retry.setOnClickListener(v -> {
                errorView.setVisibility(View.GONE);
                web.loadUrl(failedUrl != null ? failedUrl : startUrl);
            });
            box.addView(retry);

            errorView = box;
            content.addView(errorView, new FrameLayout.LayoutParams(MATCH, MATCH));
        }
        errorView.setVisibility(View.VISIBLE);
        progress.bringToFront();
    }

    // ---------- 파일 올리기 ----------

    private boolean openFileChooser(ValueCallback<Uri[]> cb, WebChromeClient.FileChooserParams p) {
        if (fileCallback != null) fileCallback.onReceiveValue(null);
        fileCallback = cb;
        ArrayList<String> mimes = new ArrayList<>();
        String[] accept = p.getAcceptTypes();
        if (accept != null) {
            for (String raw : accept) {
                for (String part : raw.split(",")) {
                    String a = part.trim().toLowerCase(Locale.ROOT);
                    if (a.isEmpty()) continue;
                    if (a.startsWith(".")) {
                        String m = MimeTypeMap.getSingleton().getMimeTypeFromExtension(a.substring(1));
                        if (m != null) mimes.add(m);
                    } else if (a.contains("/")) {
                        mimes.add(a);
                    }
                }
            }
        }
        Intent i = new Intent(Intent.ACTION_GET_CONTENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        if (mimes.size() == 1) {
            i.setType(mimes.get(0));
        } else {
            i.setType("*/*");
            if (mimes.size() > 1) i.putExtra(Intent.EXTRA_MIME_TYPES, mimes.toArray(new String[0]));
        }
        if (p.getMode() == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE) {
            i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        }
        try {
            startActivityForResult(Intent.createChooser(i, null), REQ_FILES);
        } catch (ActivityNotFoundException e) {
            fileCallback = null;
            cb.onReceiveValue(null);
        }
        return true;
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        if (request != REQ_FILES || fileCallback == null) {
            super.onActivityResult(request, result, data);
            return;
        }
        Uri[] picked = null;
        if (result == RESULT_OK && data != null) {
            ClipData clip = data.getClipData();
            if (clip != null && clip.getItemCount() > 0) {
                picked = new Uri[clip.getItemCount()];
                for (int k = 0; k < picked.length; k++) picked[k] = clip.getItemAt(k).getUri();
            } else if (data.getData() != null) {
                picked = new Uri[] {data.getData()};
            }
        }
        fileCallback.onReceiveValue(picked);
        fileCallback = null;
    }

    // ---------- 다운로드 ----------

    private void download(String url, String ua, String disposition, String mime) {
        if (url != null && (url.startsWith("blob:") || url.startsWith("data:"))) {
            // 도우미가 클릭을 놓친 경우(문서에 붙지 않은 링크 등): 페이지 안에서 파일을 꺼내 저장한다.
            String js = "(function(){if(window.__urlappSave){window.__urlappSave(" + JSONObject.quote(url) + ","
                    + JSONObject.quote(nameFromDisposition(disposition)) + ");return 'ok';}return 'no';})()";
            web.evaluateJavascript(js, r -> {
                if (!"\"ok\"".equals(r)) {
                    toast(t("이 파일은 앱 안에서 받을 수 없어요. 브라우저에서 열어 주세요.",
                            "This file can't be downloaded in the app. Open it in a browser."));
                }
            });
            return;
        }
        if (url == null || !(url.startsWith("https://") || url.startsWith("http://"))) {
            toast(t("이 파일은 앱 안에서 받을 수 없어요. 브라우저에서 열어 주세요.",
                    "This file can't be downloaded in the app. Open it in a browser."));
            return;
        }
        enqueueDownload(url, ua, URLUtil.guessFileName(url, disposition, mime), mime);
    }

    private void enqueueDownload(String url, String ua, String fileName, String mime) {
        String name = safeFileName(fileName, mime);
        try {
            DownloadManager.Request r = new DownloadManager.Request(Uri.parse(url));
            String cookie = CookieManager.getInstance().getCookie(url);
            if (cookie != null) r.addRequestHeader("Cookie", cookie);
            if (ua != null) r.addRequestHeader("User-Agent", ua);
            r.setMimeType(mimeFor(name, mime));
            r.setTitle(name);
            r.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            if (Build.VERSION.SDK_INT >= 29) {
                r.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name);
            } else {
                r.setDestinationInExternalFilesDir(this, Environment.DIRECTORY_DOWNLOADS, name);
            }
            ((DownloadManager) getSystemService(DOWNLOAD_SERVICE)).enqueue(r);
            toast(t("내려받는 중: ", "Downloading: ") + name);
        } catch (RuntimeException e) {
            openExternal(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        }
    }

    /** 다운로드 도우미와 위젯 실행기는 자기 사이트의 맨 위 화면에만 넣는다 (evaluateJavascript 는 맨 위 화면에서만 돈다). */
    private void injectHelpers(String url) {
        if (url == null || web == null) return;
        if (!isOwnHost(Uri.parse(url).getHost())) return;
        String token = JSONObject.quote(dlToken);
        if (downloadJs != null) web.evaluateJavascript(downloadJs.replace("\"__URLAPP_TOKEN__\"", token), null);
        if (widgetJs != null) web.evaluateJavascript(widgetJs.replace("\"__URLAPP_TOKEN__\"", token), null);
        if (AlarmSync.enabled(this)) { // 사이트가 알람을 고친 뒤 부르면 곧바로 다시 읽는다
            web.evaluateJavascript("window.urlappSyncAlarms=function(){try{UrlAppAlarms.sync();return true;}catch(e){return false;}};", null);
        }
        if (CoachApi.enabled(this)) { // --coach: 사이트가 /api/mobile_coach/command 로 읽은 명령을 넘기면 코치가 앱을 연다·누른다 (PC 요청 2af8)
            web.evaluateJavascript("window.urlappMobileControl=function(c){try{return UrlAppCoach.control(typeof c==='string'?c:JSON.stringify(c));}catch(e){return false;}};", null);
        }
        injectSpeech(url);
    }

    // ---------- 차량 블루투스 → 운전 모드 (--car-bt) ----------

    /** 연결된 블루투스를 보고, 바뀌었으면 사이트의 window.setCarMode(on, silent) 를 부른다 (앱이 앞에 있고 사이트가 열려 있을 때만). */
    private void carCheck() {
        if (!CarBt.enabled(this) || web == null || !pageReady || !resumed) return;
        CarBt.connected(this, (names, addrs) -> {
            if (web == null || !pageReady || !resumed) return;
            boolean car = CarBt.isCar(names, addrs, CarBt.pattern(this), CarBt.chosen(this));
            if (carPageInit) { // 새 페이지 (앱을 열 때·다시 읽을 때)
                carPageInit = false;
                if (car) setCarMode(true, carEverOn); // 처음엔 안내와 함께, 다시 읽은 페이지면 조용히
                carLast = car;
                return;
            }
            if (carLast == null || car != carLast) {
                if (car) setCarMode(true, false);
                else if (carAutoOn) setCarMode(false, false); // 앱이 켠 것만 끈다
                carLast = car;
            }
        });
    }

    private void setCarMode(boolean on, boolean silent) {
        carAutoOn = on;
        if (on) carEverOn = true;
        callCarMode(on, silent, 0);
    }

    /** 사이트의 setCarMode 가 아직 준비 안 됐으면 1.5초 간격으로 5번까지 다시. */
    private void callCarMode(boolean on, boolean silent, int tries) {
        String u = web == null ? null : web.getUrl();
        if (u == null || !isOwnHost(Uri.parse(u).getHost())) return;
        web.evaluateJavascript("(function(){if(typeof window.setCarMode==='function'){window.setCarMode(" + on + "," + silent
                + ");return 'ok';}return 'none';})()", v -> {
            if (v != null && v.contains("none") && tries < 5 && web != null) {
                web.postDelayed(() -> callCarMode(on, silent, tries + 1), 1500);
            }
        });
    }

    /** 앱이 앞에 있는 동안: 블루투스 연결·해제와 소리 장치가 바뀌면 다시 본다 (프로필이 붙는 데 1~2초 걸린다). */
    private void carStartWatching() {
        if (carRx != null) return;
        carRx = new android.content.BroadcastReceiver() {
            @Override
            public void onReceive(android.content.Context c, Intent i) {
                if (web != null) web.postDelayed(MainActivity.this::carCheck, 1800);
            }
        };
        android.content.IntentFilter f = new android.content.IntentFilter();
        f.addAction(android.bluetooth.BluetoothDevice.ACTION_ACL_CONNECTED);
        f.addAction(android.bluetooth.BluetoothDevice.ACTION_ACL_DISCONNECTED);
        f.addAction("android.bluetooth.a2dp.profile.action.CONNECTION_STATE_CHANGED");
        f.addAction("android.bluetooth.headset.profile.action.CONNECTION_STATE_CHANGED");
        try {
            if (Build.VERSION.SDK_INT >= 33) registerReceiver(carRx, f, android.content.Context.RECEIVER_EXPORTED); // 시스템(블루투스)이 보낸다
            else registerReceiver(carRx, f);
        } catch (RuntimeException e) {
            carRx = null;
        }
        try {
            android.media.AudioManager am = (android.media.AudioManager) getSystemService(AUDIO_SERVICE);
            android.media.AudioDeviceCallback cb = new android.media.AudioDeviceCallback() {
                @Override
                public void onAudioDevicesAdded(android.media.AudioDeviceInfo[] added) {
                    if (web != null) web.postDelayed(MainActivity.this::carCheck, 800);
                }

                @Override
                public void onAudioDevicesRemoved(android.media.AudioDeviceInfo[] removed) {
                    if (web != null) web.postDelayed(MainActivity.this::carCheck, 800);
                }
            };
            if (am != null) {
                am.registerAudioDeviceCallback(cb, null);
                carAudio = cb;
            }
        } catch (RuntimeException ignored) {
            // 소리 장치 알림 없이 (블루투스 방송만)
        }
    }

    private void carStopWatching() {
        if (carRx != null) {
            try {
                unregisterReceiver(carRx);
            } catch (RuntimeException ignored) {
                // 이미 풀림
            }
            carRx = null;
        }
        if (carAudio != null) {
            try {
                android.media.AudioManager am = (android.media.AudioManager) getSystemService(AUDIO_SERVICE);
                if (am != null) am.unregisterAudioDeviceCallback((android.media.AudioDeviceCallback) carAudio);
            } catch (RuntimeException ignored) {
                // 이미 풀림
            }
            carAudio = null;
        }
    }

    /** '근처 기기' 권한 (안드로이드 12+): 처음 한 번만 묻는다. 거절해도 소리 장치 이름으로 대부분 알아본다 (설정: 바로가기 '차량 블루투스'). */
    private void carAskOnce() {
        if (Build.VERSION.SDK_INT < 31 || !resumed || !CarBt.enabled(this) || CarBt.permitted(this)) return;
        if (carAsking || notifyAsking || micAsking || locAsking) {
            if (web != null) web.postDelayed(this::carAskOnce, 4000);
            return;
        }
        if (CarBt.prefs(this).getBoolean("asked", false)) return;
        CarBt.prefs(this).edit().putBoolean("asked", true).apply();
        carAsking = true;
        requestPermissions(new String[] {Manifest.permission.BLUETOOTH_CONNECT}, REQ_CAR_BT);
    }

    /** 네이티브 알람: 사이트가 window.urlappSyncAlarms() 로 '알람을 고쳤으니 다시 읽어 달라'고 할 때. 읽기만 한다. */
    private final class AlarmBridge {
        @JavascriptInterface
        public void sync() {
            AlarmSync.requestSync(getApplicationContext(), "web", 1500);
        }
    }

    /** --coach: window.urlappMobileControl(command) — 코치(접근성)가 켜져 있으면 true. 안전선(민감 앱·확인 카드)은 CoachService 가 지킨다. */
    private final class CoachBridge {
        @JavascriptInterface
        public boolean control(String json) {
            CoachPolicy.Command c;
            try {
                c = CoachPolicy.command(new JSONObject(json == null ? "{}" : json));
            } catch (Exception e) {
                return false;
            }
            if (c == null) return false;
            boolean ok = CoachService.command(getApplicationContext(), c);
            if (!ok) runOnUiThread(() -> toast(t("자비스 코치가 꺼져 있어요 — 앱 아이콘을 길게 눌러 '코치 설정'에서 켜 주세요",
                    "Coach is off — long-press the app icon → Coach settings")));
            return ok;
        }
    }

    /**
     * 1.47: 음성·알림 도우미를 문서 시작 스크립트로 건다 — 문서가 만들어지자마자 사이트의 스크립트보다 먼저 돈다 (DocStart).
     * 예전처럼 페이지가 보이기 시작할 때 넣으면, 저장해 둔 화면으로 빨리 다시 읽힐 때(앱이 뒤에 있는 동안 웹 화면이 정리돼 다시 열림 등)
     * 사이트가 먼저 '음성 기능 없음'으로 판단했다 → 호출어 무응답·음성 입력 안 됨·폰 목소리 대신 PC 서버 목소리(남자 목소리일 수 있음).
     * 자기 사이트(https, 맨 위 화면)에만. 못 걸면 이유를 남기고 예전 방식(페이지 시작·보임·끝)으로 넣는다.
     */
    private void addDocStart() {
        if (speechJs == null && notifyJs == null && locationJs == null) return;
        String token = JSONObject.quote(dlToken);
        java.util.List<String> parts = new ArrayList<>();
        if (speechJs != null) parts.add(speechJs.replace("\"__URLAPP_TOKEN__\"", token));
        if (notifyJs != null) parts.add(notifyJs.replace("\"__URLAPP_TOKEN__\"", token));
        if (locationJs != null) parts.add(locationJs.replace("\"__URLAPP_TOKEN__\"", token)); // 1.49
        String[] rules = DocStart.originRules(ownHosts, startUrl);
        docStartNote = rules.length == 0 ? "rules" : DocStart.add(web, DocStart.wrap(ownHosts, parts), rules);
    }

    /** 음성·알림 도우미는 되도록 일찍 (사이트가 그 기능을 찾기 전에). 두 번 넣어도 한 번만 돈다. */
    private void injectSpeech(String url) {
        if (url == null || web == null || !isOwnHost(Uri.parse(url).getHost())) return;
        String token = JSONObject.quote(dlToken);
        if (speechJs != null) web.evaluateJavascript(speechJs.replace("\"__URLAPP_TOKEN__\"", token), null);
        if (notifyJs != null) web.evaluateJavascript(notifyJs.replace("\"__URLAPP_TOKEN__\"", token), null);
        if (locationJs != null) web.evaluateJavascript(locationJs.replace("\"__URLAPP_TOKEN__\"", token), null);
    }

    // ---------- 위치 (--location, 1.49) ----------

    /** 위치 권한이 있으면 바로, 없으면 한 번 묻고 (자세한 위치·대략적 위치 중 하나라도 허락하면) granted. 앱이 앞에 있을 때만 묻는다. */
    private void withLocation(Runnable granted, Runnable denied) {
        if (LocationOnce.granted(this)) {
            granted.run();
            return;
        }
        if (!resumed) {
            denied.run();
            return;
        }
        locWaiters.add(new Runnable[] {granted, denied});
        askLocationIfFree();
    }

    private void askLocationIfFree() {
        if (locWaiters.isEmpty() || locAsking || micAsking || notifyAsking || carAsking) return; // 다른 권한 창이 끝나면 다시
        locAsking = true;
        requestPermissions(new String[] {Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION}, REQ_LOC);
    }

    /** 사이트의 navigator.geolocation: 이 앱이 --location 이고 자기 사이트(https)일 때만, 권한이 있거나 허락하면 이번 한 번 허락 (기억하지 않음). */
    private void geoPrompt(String origin, GeolocationPermissions.Callback cb) {
        Uri o = origin == null ? null : Uri.parse(origin);
        if (!locationOn || o == null || !"https".equalsIgnoreCase(o.getScheme()) || !isOwnHost(o.getHost())) {
            cb.invoke(origin, false, false);
            return;
        }
        withLocation(() -> cb.invoke(origin, true, false), () -> cb.invoke(origin, false, false));
    }

    /** window.urlappGetLocation 의 답을 사이트에 돌려준다. */
    private void locationDone(String id, JSONObject r) {
        if (web == null) return;
        web.evaluateJavascript("(function(){try{if(window.__urlappLocationDone)window.__urlappLocationDone(" + JSONObject.quote(id) + ","
                + r + ");}catch(e){}})()", null);
    }

    private final class LocationBridge {
        /** {"permission": granted|prompt, "enabled": 위치 켜짐} — 묻지 않고 지금 상태만. */
        @JavascriptInterface
        public String state(String token) {
            if (!dlToken.equals(token)) return "{}";
            JSONObject o = new JSONObject();
            try {
                o.put("permission", LocationOnce.granted(MainActivity.this) ? "granted" : "prompt");
                android.location.LocationManager lm = getSystemService(android.location.LocationManager.class);
                o.put("enabled", lm != null && (Build.VERSION.SDK_INT < 28 || lm.isLocationEnabled()));
            } catch (Exception ignored) {
                // 아는 것만
            }
            return o.toString();
        }

        /** 한 번 잰다 → window.__urlappLocationDone(id, {lat, lon, accuracy, age, provider} 또는 {error}). */
        @JavascriptInterface
        public void get(String token, String id, int timeoutMs) {
            if (!dlToken.equals(token) || id == null || !id.matches("[A-Za-z0-9_-]{1,24}")) return;
            runOnUiThread(() -> {
                if (!resumed) {
                    locationDone(id, LocationOnce.err("background"));
                    return;
                }
                withLocation(() -> LocationOnce.get(MainActivity.this, LocationOnce.clampTimeout(timeoutMs), LocationOnce.FRESH_MS,
                        r -> locationDone(id, r)), () -> locationDone(id, LocationOnce.err("permission")));
            });
        }
    }

    // ---------- 알림 (--notify) ----------

    /** 웹 알림의 권한 상태: granted / denied / default(아직 안 물음). */
    private String notifyState() {
        if (Build.VERSION.SDK_INT >= 33) {
            if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return "granted";
            return getSharedPreferences(NotifyJob.PREFS, MODE_PRIVATE).getBoolean("asked", false) ? "denied" : "default";
        }
        android.app.NotificationManager nm = (android.app.NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        return nm == null || nm.areNotificationsEnabled() ? "granted" : "denied";
    }

    /** 알림 권한 묻기 (안드로이드 13+). force 가 아니면 처음 한 번만. 다른 권한을 묻는 중이면 다음에. */
    private void askNotify(boolean force) {
        if (notifyJs == null && !AlarmSync.enabled(this)) return; // 알람만 있는 앱도 알림 권한이 있어야 '끄기' 알림이 보인다
        if (Build.VERSION.SDK_INT < 33 || !"default".equals(notifyState()) && !force) {
            sendNotifyState();
            return;
        }
        if ("granted".equals(notifyState())) {
            sendNotifyState();
            return;
        }
        if (notifyAsking || micAsking || locAsking) return;
        notifyAsking = true;
        requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIFY);
    }

    private void sendNotifyState() {
        if (web == null || notifyJs == null) return;
        String u = web.getUrl();
        if (u == null || !isOwnHost(Uri.parse(u).getHost())) return;
        web.evaluateJavascript("window.__urlappNotifyPermission&&window.__urlappNotifyPermission("
                + JSONObject.quote(notifyState()) + ")", null);
    }

    /** 알림 도우미(notify.js)만 부르는 통로. 모든 호출에 토큰이 맞아야 한다. */
    private final class NotifyBridge {
        @JavascriptInterface
        public String permission(String token) {
            return dlToken.equals(token) ? notifyState() : "denied";
        }

        @JavascriptInterface
        public void request(String token) {
            if (dlToken.equals(token)) runOnUiThread(() -> askNotify(true));
        }

        @JavascriptInterface
        public String show(String token, String title, String body, String tag, String path) {
            if (!dlToken.equals(token)) return "";
            String key = "w:" + (tag == null || tag.isEmpty() ? newToken().substring(0, 12) : tag);
            boolean ok = NotifyJob.show(getApplicationContext(), key, NotifyFeed.clip(title, 80), NotifyFeed.clip(body, 300),
                    NotifyFeed.safePath(path));
            return ok ? key : "";
        }

        @JavascriptInterface
        public void close(String token, String key) {
            if (dlToken.equals(token) && key != null && key.startsWith("w:")) NotifyJob.cancel(getApplicationContext(), key);
        }
    }

    // ---------- 음성 (--mic) ----------

    private Voice voice() {
        if (voice == null) voice = new Voice(getApplicationContext());
        return voice;
    }

    private VoiceChat chat() {
        if (chat == null) {
            chat = new VoiceChat(this, voice(), new VoiceChat.Host() {
                @Override
                public void ask(String id, String question) {
                    askSite(id, question);
                }

                @Override
                public void keepAwake(boolean on) {
                    if (cfg.optBoolean("keep_awake", false)) return;
                    if (on) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                    else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                }
            }, content, accentColor());
        }
        return chat;
    }

    /** 마이크 권한이 있으면 바로, 없으면 한 번 묻고 결과에 따라. */
    private void withMic(Runnable granted, Runnable denied) {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            granted.run();
            return;
        }
        micWaiters.add(new Runnable[] {granted, denied});
        if (!micAsking && !notifyAsking && !locAsking) {
            micAsking = true;
            requestPermissions(new String[] {Manifest.permission.RECORD_AUDIO}, REQ_MIC);
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        super.onRequestPermissionsResult(code, perms, results);
        if (code == REQ_LOC) { // 1.49: 자세한·대략적 위치 중 하나라도 허락하면
            locAsking = false;
            boolean ok = false;
            for (int r : results) ok |= r == PackageManager.PERMISSION_GRANTED;
            ArrayList<Runnable[]> w = new ArrayList<>(locWaiters);
            locWaiters.clear();
            for (Runnable[] r : w) (ok ? r[0] : r[1]).run();
            if (!micWaiters.isEmpty() && !micAsking && !notifyAsking) { // 위치를 묻는 동안 기다린 마이크 요청
                micAsking = true;
                requestPermissions(new String[] {Manifest.permission.RECORD_AUDIO}, REQ_MIC);
            }
            return;
        }
        if ((code == REQ_MIC || code == REQ_NOTIFY || code == REQ_CAR_BT) && web != null) web.post(this::askLocationIfFree); // 1.49: 다른 권한 창 뒤에 기다린 위치 요청
        if (code == REQ_NOTIFY) {
            notifyAsking = false;
            if (results.length > 0) getSharedPreferences(NotifyJob.PREFS, MODE_PRIVATE).edit().putBoolean("asked", true).apply();
            sendNotifyState();
            if (!micWaiters.isEmpty() && !micAsking) { // 알림 권한을 묻는 동안 기다린 마이크 요청
                micAsking = true;
                requestPermissions(new String[] {Manifest.permission.RECORD_AUDIO}, REQ_MIC);
            }
            return;
        }
        if (code == REQ_CAR_BT) {
            carAsking = false;
            carCheck();
            return;
        }
        if (code != REQ_MIC) return;
        micAsking = false;
        boolean ok = results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED;
        ArrayList<Runnable[]> w = new ArrayList<>(micWaiters);
        micWaiters.clear();
        for (Runnable[] r : w) (ok ? r[0] : r[1]).run();
    }

    /** 사이트의 getUserMedia 마이크 요청: 이 앱이 --mic 이고 자기 사이트(https)일 때만 소리만 허락한다. */
    private void webPermission(PermissionRequest r) {
        boolean audio = false;
        for (String res : r.getResources()) audio |= PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(res);
        Uri o = r.getOrigin();
        if (speechJs == null || !audio || o == null || !"https".equalsIgnoreCase(o.getScheme()) || !isOwnHost(o.getHost())) {
            r.deny();
            return;
        }
        withMic(() -> r.grant(new String[] {PermissionRequest.RESOURCE_AUDIO_CAPTURE}), r::deny);
    }

    /** 마이크 모드: 사이트의 urlappMic(사이트가 직접 하는 음성 모드)이 먼저, 없으면 urlappAsk 로 앱이 직접 대화. */
    private void startMicMode() {
        micPending = false;
        withMic(() -> probeVoice(0), () -> toast(t(
                "마이크 권한이 없어 음성 대화를 할 수 없어요. 설정 → 앱 → 이 앱 → 권한에서 마이크를 켜 주세요.",
                "Microphone permission is needed for voice mode.")));
    }

    private void probeVoice(int attempt) {
        if (web == null) return;
        String u = web.getUrl();
        if (u == null || !isOwnHost(Uri.parse(u).getHost())) return;
        web.evaluateJavascript("(function(){return typeof window.urlappMic==='function'?'mic':"
                + "(typeof window.urlappAsk==='function'?'ask':'none');})()", v -> {
            String kind = v == null ? "" : v.replace("\"", "");
            if ("mic".equals(kind)) {
                web.evaluateJavascript("try{window.urlappMic();}catch(e){}", null);
            } else if ("ask".equals(kind)) {
                chat().start();
            } else if (attempt < 16) { // 사이트가 아직 준비 중일 수 있다 (약 5초 기다림)
                web.postDelayed(() -> probeVoice(attempt + 1), 300);
            } else {
                toast(t("이 사이트에는 아직 음성 대화 기능이 없어요 (urlappMic 또는 urlappAsk).",
                        "This site has no voice mode yet (urlappMic or urlappAsk)."));
            }
        });
    }

    /** VoiceChat 의 질문을 사이트의 urlappAsk 에 넘긴다. 답(글, 또는 {text})은 통로의 answer 로 돌아온다. */
    private void askSite(String id, String question) {
        if (web == null) return;
        String js = "(function(q,id,tok){Promise.resolve().then(function(){return window.urlappAsk(q);})"
                + ".then(function(r){var s=r&&typeof r==='object'?(r.text||r.reply||r.answer||''):(r==null?'':r);"
                + "UrlAppSpeech.answer(tok,id,String(s).slice(0,20000),true);},"
                + "function(){UrlAppSpeech.answer(tok,id,'',false);});})("
                + JSONObject.quote(question) + "," + JSONObject.quote(id) + "," + JSONObject.quote(dlToken) + ")";
        web.evaluateJavascript(js, null);
    }

    /** 안드로이드 음성 결과를 음성 도우미(speech.js)에 넘긴다 (자기 사이트 페이지일 때만). */
    private void sendSpeech(JSONObject ev) {
        if (web == null) return;
        String u = web.getUrl();
        if (u == null || !isOwnHost(Uri.parse(u).getHost())) return;
        web.evaluateJavascript("window.__urlappSpeechEvent&&window.__urlappSpeechEvent(" + ev + ")", null);
    }

    /** 음성 도우미(speech.js)만 부르는 통로. 모든 호출에 토큰이 맞아야 한다. */
    private final class SpeechBridge {
        /** continuous: 사이트가 늘 켜 두는 듣기(호출어·말 끊기)면 true — 이어폰을 통화용으로 바꾸지 않는다 (음악 음질이 계속 떨어지지 않게).
         *  한 마디씩 듣는 대화(continuous=false)만 이어폰 마이크로 (--bt-mic 앱, 이어폰이 있을 때). 이미 붙어 있으면 둘 다 이어폰으로 듣는다. */
        @JavascriptInterface
        public void listen(String token, String lang, boolean partial, boolean continuous) {
            if (!dlToken.equals(token)) return;
            runOnUiThread(() -> {
                // 앱이 뒤에 있거나 음성 대화(VoiceChat)·위젯 대화 창이 마이크를 쓰는 동안은 사이트의 듣기(호출어 등)를 받지 않는다
                // (2026-11-20: 사이트의 호출어 듣기가 폰 음성 인식을 붙잡아 대화 판의 듣기를 계속 끊었다)
                // 이어폰 통화 모드가 켜져 있으면 마이크는 통화 모드 것이다 (폰 음성 인식이 같이 잡으면 서로 끊긴다)
                if (!resumed || (chat != null && chat.active()) || CallService.on()) {
                    if (CallService.on()) sendCall("", null); // 1.48: 사이트가 통화 모드를 알고 호출어 듣기를 멈추게 (다시 시도하지 않게)
                    sendSpeech(Voice.ev("error").put2("error", "audio-capture"));
                    sendSpeech(Voice.ev("end"));
                    return;
                }
                withMic(() -> voice().listen(lang, partial, !continuous, continuous, MainActivity.this::sendSpeech), () -> {
                    sendSpeech(Voice.ev("error").put2("error", "not-allowed"));
                    sendSpeech(Voice.ev("end"));
                });
            });
        }

        @JavascriptInterface
        public void stop(String token) {
            if (dlToken.equals(token)) runOnUiThread(() -> voice().stopListening());
        }

        @JavascriptInterface
        public void abort(String token) {
            if (dlToken.equals(token)) runOnUiThread(() -> voice().cancelListening(true));
        }

        @JavascriptInterface
        public void speak(String token, String id, String text, String lang, double rate, double pitch) {
            if (!dlToken.equals(token) || id == null || id.length() > 40) return;
            runOnUiThread(() -> voice().speak(id, text, lang, (float) rate, (float) pitch, MainActivity.this::sendSpeech));
        }

        @JavascriptInterface
        public void cancelSpeak(String token) {
            if (dlToken.equals(token)) runOnUiThread(() -> voice().stopSpeaking());
        }

        /**
         * window.urlappStopSpeak() (1.36): 자비스가 읽던 말만 바로 끊는다. 이어폰 통화 모드면 통화·이어폰 길(SCO)은 그대로 두고 바로 듣기로
         * (urlappcallmode 이벤트 phase "listening"), 아니면 이 화면의 speechSynthesis 읽기만 멈춘다 (대화 판이 열려 있으면 그쪽은 두고).
         * 답: {"ok":true, "stopped":끊었는지, "call":통화 모드인지, "phase":"listening|…|idle"} (JSON 글).
         */
        @JavascriptInterface
        public String stopSpeak(String token) {
            if (!dlToken.equals(token)) return "";
            final String[] out = {null};
            java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
            runOnUiThread(() -> {
                try {
                    boolean call = CallService.on();
                    boolean stopped = call && CallService.cutSpeech("web");
                    if (voice != null && !(chat != null && chat.active())) {
                        stopped |= voice.speaking();
                        voice.stopSpeaking();
                    }
                    out[0] = CallAudio.stopJson(stopped, call, call ? CallAudio.phaseName(CallService.phase) : "idle");
                } catch (RuntimeException e) {
                    out[0] = CallAudio.stopJson(false, CallService.on(), "");
                } finally {
                    done.countDown();
                }
            });
            try {
                done.await(500, java.util.concurrent.TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            // 화면 스레드가 바빠 0.5초 안에 못 했어도 끊기는 곧 일어난다 (예상 값으로 답한다)
            return out[0] != null ? out[0] : CallAudio.stopJson(true, CallService.on(), CallService.on() ? "listening" : "idle");
        }

        /**
         * window.urlappCallSendNow() (1.43): 이어폰 통화 모드에서 듣는 중인 말을 3초 기다리지 않고 바로 자비스에 보낸다.
         * 답: {"ok":true, "sent":보냈는지(듣는 중이 아니면 false), "call":통화 모드인지, "phase":…} (JSON 글).
         */
        @JavascriptInterface
        public String callSendNow(String token) {
            if (!dlToken.equals(token)) return "";
            final String[] out = {null};
            java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
            runOnUiThread(() -> {
                try {
                    boolean call = CallService.on();
                    boolean sent = call && CallService.sendNow();
                    out[0] = CallAudio.sendNowJson(sent, call, call ? CallAudio.phaseName(CallService.phase) : "idle");
                } catch (RuntimeException e) {
                    out[0] = CallAudio.sendNowJson(false, CallService.on(), "");
                } finally {
                    done.countDown();
                }
            });
            try {
                done.await(500, java.util.concurrent.TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return out[0] != null ? out[0] : CallAudio.sendNowJson(false, CallService.on(), CallService.on() ? "busy" : "idle");
        }

        /** window.urlappOpenTtsSettings() (1.37): 폰의 '글자 읽어주기(TTS) 설정' 화면을 연다 (없으면 접근성 설정). 열었으면 true. */
        @JavascriptInterface
        public boolean openTtsSettings(String token) {
            if (!dlToken.equals(token)) return false;
            final boolean[] ok = {false};
            java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
            runOnUiThread(() -> {
                try {
                    ok[0] = Voice.openTtsSettings(MainActivity.this);
                } finally {
                    done.countDown();
                }
            });
            try {
                if (!done.await(1500, java.util.concurrent.TimeUnit.MILLISECONDS)) return true; // 화면 스레드가 바쁨 — 곧 열린다
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return ok[0];
        }

        /** window.urlappTtsVolume(0.1~1.0 | 없음): 앱의 말하기 볼륨을 저장하고(시스템 볼륨은 그대로) 지금 값을 돌려준다. v < 0 = 읽기만. */
        @JavascriptInterface
        public double ttsVolume(String token, double v) {
            if (!dlToken.equals(token)) return -1;
            Context c = getApplicationContext();
            float now = v < 0 || Double.isNaN(v) ? TtsVolume.get(c) : TtsVolume.set(c, v);
            return Math.round(now * 100f) / 100.0;
        }

        @JavascriptInterface
        public void answer(String token, String id, String text, boolean ok) {
            if (!dlToken.equals(token)) return;
            runOnUiThread(() -> {
                if (chat != null) chat.answer(id, text == null ? "" : text, ok);
            });
        }

        /** 이 앱에 이어폰 통화 마이크 기능이 있는지 (speech.js 가 window.urlappBluetoothMic 을 만들지 정한다). */
        @JavascriptInterface
        public boolean btMicBuilt(String token) {
            return dlToken.equals(token) && BtMic.built(getApplicationContext());
        }

        /** window.urlappBluetoothMic(true|false|없음): mode = on | off | state. 결과는 {type:"bt-mic", id, …} 로 돌려준다. */
        @JavascriptInterface
        public void btMic(String token, String id, String mode) {
            if (!dlToken.equals(token) || id == null || id.length() > 20) return;
            runOnUiThread(() -> siteBtMic(id, mode == null ? "" : mode));
        }

        /** 이 앱에 이어폰 통화 모드가 있는지 (speech.js 가 window.urlappCallMode 를 만들지 정한다). */
        @JavascriptInterface
        public boolean callModeBuilt(String token) {
            return dlToken.equals(token) && CallService.built(getApplicationContext());
        }

        /** window.urlappCallMode(true|false|없음): mode = on | off | state. 결과는 {type:"call-mode", id, …} 로 돌려준다. */
        @JavascriptInterface
        public void callMode(String token, String id, String mode) {
            if (!dlToken.equals(token) || id == null || id.length() > 20) return;
            runOnUiThread(() -> siteCallMode(id, mode == null ? "" : mode));
        }
    }

    /**
     * 1.48: 통화 모드가 켜져 있는 동안 앱의 다른 음성 인식(사이트 호출어·계속 듣기, 대화 창)을 내려놓는다. 같은 구글 인식 엔진을 둘이
     * 쓰면 통화 모드의 폰 실시간 인식이 '바쁨'으로 글을 못 받는다 (1.47 실사용: 통화 중 '[호출어] 대기 시작' → note=no-partials).
     * 통화 상태가 바뀔 때마다 불리므로 듣고 있지 않으면 아무것도 하지 않는다.
     */
    private void yieldMicToCall() {
        if (!CallService.on()) return;
        if (chat != null && chat.active()) chat.stop();
        if (voice != null && voice.listening()) voice.cancelListening(true);
    }

    /** 사이트가 이어폰 통화 모드를 켜고 끈다. 켜기는 앱이 앞에 있을 때만 (안드로이드 14+ 는 뒤에서 마이크 서비스를 못 켠다). */
    private void siteCallMode(String id, String mode) {
        if ("on".equals(mode)) {
            if (CallService.on()) {
                sendCall(id, null);
                return;
            }
            if (!resumed) {
                sendCall(id, "background");
                return;
            }
            withMic(() -> {
                // 사이트·대화 판의 듣기는 내려놓는다 (통화 모드가 이어폰 마이크로 직접 듣는다). 이어폰은 놓지 않는다 — 통화 모드가 이어 잡는다
                if (chat != null) chat.stop();
                if (voice != null) {
                    voice.cancelListening(true);
                    voice.stopSpeaking();
                }
                if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                        && !notifyAsking && !micAsking) { // 알림의 [통화 종료] 단추가 보이게 (없어도 돈다)
                    notifyAsking = true;
                    requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIFY);
                }
                String err = CallService.start(this);
                sendCall(id, err == null ? null : CallService.lastReason().isEmpty() ? "start-failed" : CallService.lastReason());
            }, () -> sendCall(id, "no-permission"));
        } else if ("off".equals(mode)) {
            CallService.stop(this, "user");
            sendCall(id, null);
        } else {
            sendCall(id, null);
        }
    }

    private void sendCall(String id, String reason) {
        JSONObject st = CallService.state(this);
        try {
            st.put("type", "call-mode");
            st.put("id", id == null ? "" : id);
            if (reason != null) {
                st.put("reason", reason);
                st.put("message", CallAudio.reasonText(reason));
            }
        } catch (Exception ignored) {
            // 값은 우리가 만든 것뿐
        }
        sendSpeech(st);
    }

    /** 사이트가 이어폰 마이크를 잡거나 놓는다 (서버 녹음 getUserMedia·연속 대화 전에). 앱이 앞에 있을 때만 잡는다. */
    private void siteBtMic(String id, String mode) {
        BtMic m = BtMic.get(this);
        if ("on".equals(mode)) {
            if (!resumed) {
                sendBtMic(id, m, "background");
                return;
            }
            m.acquire(BT_SITE, bt -> sendBtMic(id, BtMic.get(this)));
        } else if ("off".equals(mode)) {
            m.release(BT_SITE, 0);
            sendBtMic(id, m);
        } else {
            sendBtMic(id, m);
        }
    }

    private void sendBtMic(String id, BtMic m) {
        sendBtMic(id, m, null);
    }

    private void sendBtMic(String id, BtMic m, String reason) {
        JSONObject st = m.state();
        try {
            st.put("type", "bt-mic");
            st.put("id", id == null ? "" : id);
            st.put("held", m.holding(BT_SITE));
            if (reason != null) {
                st.put("reason", reason);
                st.put("message", BtMic.reasonText(reason));
            }
        } catch (Exception ignored) {
            // 값은 우리가 만든 것뿐
        }
        sendSpeech(st);
    }

    private static final Pattern DISPOSITION_NAME = Pattern.compile(
            "filename\\*\\s*=\\s*(?:UTF-8'')?([^;]+)|filename\\s*=\\s*\"?([^\";]+)\"?", Pattern.CASE_INSENSITIVE);

    static String nameFromDisposition(String disposition) {
        if (disposition == null) return "";
        Matcher m = DISPOSITION_NAME.matcher(disposition);
        if (!m.find()) return "";
        String v = m.group(1) != null ? m.group(1) : m.group(2);
        try {
            return Uri.decode(v.trim());
        } catch (RuntimeException e) {
            return v.trim();
        }
    }

    /** 폴더 구분자·제어 문자를 빼고, 확장자가 없으면 MIME 으로 붙인다. 비어 있으면 날짜 이름. */
    static String safeFileName(String name, String mime) {
        String n = name == null ? "" : name.replaceAll("[\\\\/:*?\"<>|\\x00-\\x1f\\x7f]", "_").trim();
        while (n.startsWith(".")) n = n.substring(1);
        if (n.length() > 120) n = n.substring(n.length() - 120);
        if (n.isEmpty()) n = "download-" + new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(new Date());
        if (n.lastIndexOf('.') <= 0 && mime != null && !mime.isEmpty()) {
            String ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime.split(";")[0].trim());
            if (ext != null) n += "." + ext;
        }
        return n;
    }

    static String mimeFor(String fileName, String mime) {
        int dot = fileName.lastIndexOf('.');
        if (dot > 0) {
            String byExt = MimeTypeMap.getSingleton().getMimeTypeFromExtension(
                    fileName.substring(dot + 1).toLowerCase(Locale.ROOT));
            if (byExt != null) return byExt;
        }
        if (mime != null && !mime.trim().isEmpty()) return mime.split(";")[0].trim();
        return "application/octet-stream";
    }

    private static final class PendingFile {
        final File tmp;
        final FileOutputStream out;
        final String name;
        final String mime;
        long written;

        PendingFile(File tmp, String name, String mime) throws IOException {
            this.tmp = tmp;
            this.out = new FileOutputStream(tmp);
            this.name = name;
            this.mime = mime;
        }

        void discard() {
            try {
                out.close();
            } catch (IOException ignored) {
                // 지우기 전 닫기 실패는 무시
            }
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
        }
    }

    /** 다운로드 도우미(urlapp-download.js)만 부르는 통로. 모든 호출에 토큰이 맞아야 한다. 호출은 웹 화면의 별도 스레드에서 온다. */
    private final class Bridge {
        @JavascriptInterface
        public String begin(String token, String name, String mime, double size) {
            if (!dlToken.equals(token)) return "";
            if (size > MAX_DOWNLOAD) {
                runOnUiThread(() -> toast(t("파일이 너무 커서(200MB 초과) 앱에서 받을 수 없어요.",
                        "The file is too large (over 200MB) to save in the app.")));
                return "";
            }
            try {
                File dir = new File(getCacheDir(), "urlapp-downloads");
                if (!dir.isDirectory() && !dir.mkdirs()) return "";
                String id = newToken().substring(0, 16);
                PendingFile f = new PendingFile(new File(dir, id + ".part"), name, mime);
                synchronized (pendingFiles) {
                    pendingFiles.put(id, f);
                }
                return id;
            } catch (IOException e) {
                return "";
            }
        }

        @JavascriptInterface
        public boolean chunk(String token, String id, String base64) {
            if (!dlToken.equals(token)) return false;
            PendingFile f;
            synchronized (pendingFiles) {
                f = pendingFiles.get(id);
            }
            if (f == null) return false;
            try {
                byte[] b = Base64.decode(base64, Base64.DEFAULT);
                f.written += b.length;
                if (f.written > MAX_DOWNLOAD) throw new IOException("too large");
                f.out.write(b);
                return true;
            } catch (IOException | IllegalArgumentException e) {
                drop(id);
                runOnUiThread(() -> toast(t("파일을 저장하지 못했어요.", "Couldn't save the file.")));
                return false;
            }
        }

        @JavascriptInterface
        public void end(String token, String id) {
            if (!dlToken.equals(token)) return;
            PendingFile f;
            synchronized (pendingFiles) {
                f = pendingFiles.remove(id);
            }
            if (f == null) return;
            try {
                f.out.close();
                String name = safeFileName(f.name, f.mime);
                String where = saveToDownloads(f.tmp, name, mimeFor(name, f.mime));
                runOnUiThread(() -> toast(t("다운로드 폴더에 저장했어요: ", "Saved to Downloads: ") + where));
            } catch (IOException | RuntimeException e) {
                runOnUiThread(() -> toast(t("파일을 저장하지 못했어요.", "Couldn't save the file.")));
            } finally {
                //noinspection ResultOfMethodCallIgnored
                f.tmp.delete();
            }
        }

        @JavascriptInterface
        public void fail(String token, String message) {
            if (!dlToken.equals(token)) return;
            runOnUiThread(() -> toast(t("파일을 저장하지 못했어요.", "Couldn't save the file.")));
        }

        /** 다른 주소의 &lt;a download&gt;: 사이트가 준 이름으로 다운로드 관리자에 맡긴다. */
        @JavascriptInterface
        public void download(String token, String url, String name) {
            if (!dlToken.equals(token) || url == null) return;
            if (!(url.startsWith("https://") || url.startsWith("http://"))) return;
            runOnUiThread(() -> {
                if (web == null) return;
                String fileName = name == null || name.isEmpty() ? URLUtil.guessFileName(url, null, null) : name;
                enqueueDownload(url, web.getSettings().getUserAgentString(), fileName, null);
            });
        }

        /** window.open(주소, "_blank") 대신: 자기 사이트면 앱 안에서, 다른 사이트면 브라우저로. */
        @JavascriptInterface
        public void openUrl(String token, String url) {
            if (!dlToken.equals(token) || url == null) return;
            if (!(url.startsWith("https://") || url.startsWith("http://"))) return;
            runOnUiThread(() -> {
                if (web == null) return;
                Uri u = Uri.parse(url);
                if (isOwnHost(u.getHost()) || !linksToBrowser) web.loadUrl(url);
                else openExternal(new Intent(Intent.ACTION_VIEW, u));
            });
        }

        /** 위젯 실행기가 읽은 요약 (작은 JSON). 저장하고 홈 화면 위젯을 다시 그린다. */
        @JavascriptInterface
        public void widget(String token, String json) {
            if (!dlToken.equals(token) || widgetJs == null || json == null || json.length() > 16000) return;
            try {
                new JSONObject(json); // 모양만 확인
            } catch (Exception e) {
                return;
            }
            WidgetProvider.save(getApplicationContext(), json);
        }

        private void drop(String id) {
            PendingFile f;
            synchronized (pendingFiles) {
                f = pendingFiles.remove(id);
            }
            if (f != null) f.discard();
        }
    }

    /** 임시 파일을 '다운로드' 폴더로 옮긴다. 안드로이드 10+ 는 권한 없이 MediaStore 로, 그 아래는 앱 전용 폴더로. */
    private String saveToDownloads(File src, String name, String mime) throws IOException {
        if (Build.VERSION.SDK_INT >= 29) return Api29.saveToDownloads(getContentResolver(), src, name, mime);
        File dir = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
        if (dir == null) dir = new File(getFilesDir(), "Download");
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("no download folder");
        File out = new File(dir, name);
        int dot = name.lastIndexOf('.');
        for (int k = 1; out.exists() && k < 1000; k++) {
            out = new File(dir, dot > 0 ? name.substring(0, dot) + " (" + k + ")" + name.substring(dot) : name + " (" + k + ")");
        }
        try (InputStream in = new FileInputStream(src); OutputStream os = new FileOutputStream(out)) {
            copy(in, os);
        }
        return out.getAbsolutePath();
    }

    static void copy(InputStream in, OutputStream out) throws IOException {
        byte[] buf = new byte[65536];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
    }

    /** 안드로이드 10 에서 생긴 MediaStore.Downloads 는 여기서만 쓴다. */
    private static final class Api29 {
        static String saveToDownloads(ContentResolver cr, File src, String name, String mime) throws IOException {
            ContentValues v = new ContentValues();
            v.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
            v.put(MediaStore.MediaColumns.MIME_TYPE, mime);
            v.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
            v.put(MediaStore.MediaColumns.IS_PENDING, 1);
            Uri uri = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
            if (uri == null) throw new IOException("MediaStore insert failed");
            try (InputStream in = new FileInputStream(src); OutputStream out = cr.openOutputStream(uri)) {
                if (out == null) throw new IOException("MediaStore open failed");
                copy(in, out);
            } catch (IOException | RuntimeException e) {
                cr.delete(uri, null, null);
                throw e;
            }
            v.clear();
            v.put(MediaStore.MediaColumns.IS_PENDING, 0);
            cr.update(uri, v, null, null);
            return Environment.DIRECTORY_DOWNLOADS + "/" + name;
        }
    }

    // ---------- 동영상 전체 화면 ----------

    private void enterCustomView(View view, WebChromeClient.CustomViewCallback cb) {
        if (customView != null) {
            cb.onCustomViewHidden();
            return;
        }
        customView = view;
        customCallback = cb;
        view.setBackgroundColor(Color.BLACK);
        root.addView(view, new FrameLayout.LayoutParams(MATCH, MATCH));
        content.setVisibility(View.GONE);
        setBarsHidden(true);
        updateBackHandling();
    }

    private void exitCustomView() {
        if (customView == null) return;
        root.removeView(customView);
        customView = null;
        content.setVisibility(View.VISIBLE);
        if (customCallback != null) customCallback.onCustomViewHidden();
        customCallback = null;
        setBarsHidden(fullscreen);
        root.requestApplyInsets();
        updateBackHandling();
    }

    // ---------- 뒤로 가기 ----------

    private boolean canHandleBack() {
        return customView != null || (web != null && web.canGoBack());
    }

    private void goBack() {
        if (customView != null) {
            exitCustomView();
        } else if (web != null && web.canGoBack()) {
            web.goBack();
        }
        updateBackHandling();
    }

    /** 안드로이드 13+ : 웹 화면에 뒤로 갈 곳이 있을 때만 뒤로 가기를 가로챈다 (없으면 시스템이 앱을 닫는다). */
    private void updateBackHandling() {
        if (Build.VERSION.SDK_INT < 33) return;
        boolean want = canHandleBack();
        if (want == backRegistered) return;
        if (backCallback == null) backCallback = Api33.callback(this::goBack);
        if (want) Api33.register(this, backCallback);
        else Api33.unregister(this, backCallback);
        backRegistered = want;
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() { // 안드로이드 12 이하
        if (canHandleBack()) goBack();
        else super.onBackPressed();
    }

    /** 안드로이드 13 에서 생긴 클래스는 여기서만 쓴다 (옛 기기에서 MainActivity 를 불러올 때 문제를 피하려고). */
    private static final class Api33 {
        static Object callback(Runnable r) {
            return (android.window.OnBackInvokedCallback) r::run;
        }

        static void register(Activity a, Object cb) {
            a.getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, (android.window.OnBackInvokedCallback) cb);
        }

        static void unregister(Activity a, Object cb) {
            a.getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback((android.window.OnBackInvokedCallback) cb);
        }
    }

    // ---------- 앱 아이콘을 길게 눌렀을 때의 바로가기 ----------

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (!handleViewLink(intent)) handleShortcut(intent);
    }

    private boolean handleShortcut(Intent i) {
        String action = i == null ? null : i.getAction();
        if (ACTION_HOME.equals(action)) {
            web.loadUrl(startUrl);
            return true;
        }
        if (ACTION_CARDS.equals(action) && CardEngine.available(this)) {
            startActivity(new Intent(this, CardSettingsActivity.class));
            return true;
        }
        if (ACTION_OPEN.equals(action)) { // 알림을 눌렀다: 그 알림의 페이지(같은 사이트 경로), 없으면 보던 화면 그대로
            String path = NotifyFeed.safePath(i.getStringExtra("path"));
            Uri s = Uri.parse(startUrl);
            if (!path.isEmpty()) web.loadUrl(s.getScheme() + "://" + s.getEncodedAuthority() + path);
            else if (web.getUrl() == null) web.loadUrl(startUrl);
            return true;
        }
        if (ACTION_MIC.equals(action) && speechJs != null) {
            // 마이크 모드(앱 아이콘 길게 누르기)도 위젯과 같은 대화 창으로 (빅스비처럼 위에 떠서 바로 듣기)
            startActivity(new Intent(this, VoiceActivity.class));
            return false;
        }
        if (ACTION_HOTWORD.equals(action) && HotwordService.available(this)) {
            startActivity(new Intent(this, HotwordActivity.class));
            return false; // 보던 화면은 그대로 (처음 열 때면 시작 주소를 연다)
        }
        if (ACTION_UPDATE.equals(action)) {
            AppUpdater.check(this, true);
            return false; // 보던 화면은 그대로 (처음 열 때면 시작 주소를 연다)
        }
        if (ACTION_BROWSER.equals(action)) {
            String current = web.getUrl();
            openExternal(new Intent(Intent.ACTION_VIEW, Uri.parse(current != null ? current : startUrl)));
            if (current == null) web.loadUrl(startUrl);
            return true;
        }
        return false;
    }

    // ---------- 생명 주기 ----------

    @Override
    protected void onResume() {
        super.onResume();
        if (web != null) web.onResume();
        resumed = true;
        String crash = CrashLog.take(this); // 지난번에 앱이 갑자기 꺼졌으면 그 이유를 한 번 보여 준다
        if (crash != null) showCrash(crash);
        // '하이 자비스': 앱 화면을 보는 동안은 마이크를 놓고(사이트가 스스로 듣는다), 켜 둔 것이면 듣기 서비스를 켠다
        // (안드로이드 14+ 는 앱이 앞에 있을 때만 마이크 서비스를 켤 수 있다)
        HotwordService.hold("app", true);
        HotwordService.appVisible(this);
        TtsVolume.keys(this);
        long away = pausedAt == 0 ? 0 : SystemClock.elapsedRealtime() - pausedAt;
        if (away >= START_TAB_AGAIN_MS && pageReady && web != null) clickStartTab(web.getUrl(), true); // 오래 나가 있다 다시 열면 시작 탭으로
        maybeLiveReload();
        if (speechJs != null && pageReady && web != null) {
            voice().warmTts(); // 1.47: 돌아와서 첫 인사가 엔진 준비를 기다리지 않게
            if (away >= 2000) web.postDelayed(this::notifyResumed, 1500);
        }
        if (widgetJs != null) {
            WidgetProvider.scheduleAuto(this); // 위젯 자동 새로고침 (켠 앱·위젯이 놓여 있을 때만)
            WidgetProvider.refresh(this);      // 혹시 남아 있는 "새로고침 중…"을 지운다
        }
        if (AppUpdater.enabled(this)) AppUpdater.check(this, false); // 새 버전 확인 (6시간에 한 번, 새 버전이면 묻는다)
        if (!coachAsked && web != null && CoachApi.enabled(this)) { // --coach: 코치가 아직 준비 안 됐으면 설정 창을 먼저 (앱을 열 때 한 번)
            coachAsked = true;
            if (CoachSettingsActivity.needsSetup(this)) {
                web.postDelayed(() -> {
                    if (!isFinishing()) startActivity(new Intent(this, CoachSettingsActivity.class));
                }, 900);
            }
        }
        if (CarBt.enabled(this) && web != null) {
            carStartWatching();
            web.postDelayed(this::carCheck, 600);       // 나가 있는 동안 차에 타거나 내렸으면
            web.postDelayed(this::carAskOnce, 4000);    // '근처 기기' 권한: 처음 한 번 (알림 권한을 먼저 묻는다)
        }
        if (AlarmSync.enabled(this)) {
            AlarmSync.requestSync(this, "앱 열기", 0); // 알람 목록을 읽어 정각 예약 (서버의 /urlapp-alarms.json)
            NotifyJob.schedule(this);                   // 앱을 안 열어도 15분마다 다시 읽기
            if (AlarmService.ringing) startActivity(new Intent(this, AlarmActivity.class)); // 울리는 중이면 끄기 화면
            if (notifyJs == null && web != null) web.postDelayed(() -> askNotify(false), 1500);
        }
        if (notifyJs != null && web != null) {
            NotifyJob.schedule(this); // 15분마다 사이트 알림 확인 (이미 걸려 있으면 그대로)
            web.postDelayed(() -> askNotify(false), 1500); // 알림 권한: 처음 한 번만 묻는다 (안드로이드 13+)
        }
        if (CardEngine.available(this)) {
            CardEngine.get(this).flushAsync(); // 못 보낸 카드 결제가 있으면 지금
            CardEngine.get(this).reportStatusAsync(false); // 사이트가 상태 주소를 주면 폰 상태 알리기 (30분에 한 번)
        }
    }

    /** 카드 자동 등록이 들어 있는 앱: 설정이 덜 끝났으면(담당자 없음, 알림 접근 꺼짐) 앱을 열 때 묻는다. */
    private void maybeOfferCards() {
        if (!CardEngine.available(this)) return;
        CardEngine engine = CardEngine.get(this);
        CardStore store = engine.store;
        boolean ownerMissing = store.owner() == null;
        boolean accessOff = "listener".equals(engine.via()) && !engine.listenerEnabled();
        if (!ownerMissing && !accessOff) return; // 다 됐으면 묻지 않는다
        if (store.neverAsk()) return;
        store.setPrompted();
        String why = ownerMissing ? t("이 폰의 담당자를 골라야 시작해요.", "Choose who uses this phone to start.")
                : t("알림 접근이 꺼져 있어서 카드 결제를 읽지 못하고 있어요.", "Notification access is off, so card payments are not read.");
        new AlertDialog.Builder(this)
                .setTitle(t("카드 결제 자동 등록", "Card payment auto-entry"))
                .setMessage(why + t("\n\n설정 화면은 앱 아이콘을 길게 눌러 '카드 자동 등록'으로도 열 수 있어요.",
                        "\n\nYou can also open it by long-pressing the app icon → 'Card auto-entry'."))
                .setPositiveButton(t("설정 열기", "Open settings"),
                        (d, w) -> startActivity(new Intent(this, CardSettingsActivity.class)))
                .setNegativeButton(t("나중에", "Later"), null)
                .setNeutralButton(t("다시 묻지 않기", "Don't ask again"), (d, w) -> store.setNeverAsk())
                .show();
    }

    /**
     * --start-tab: 앱을 열 때 사이트의 그 탭(단추)을 한 번 눌러 준다 — 사이트가 늘 첫 화면(예: 대시보드)으로 시작하고 주소로 탭을
     * 고를 수 없을 때 (2026-11-27 가계부: 열면 '변동지출' 탭). 보이는 button·a·role=tab|button 중 글자(빈칸 무시)가 정확히 같은
     * 첫 것을 누른다. 로그인 화면 등으로 아직 없으면 3분 동안 기다렸다가 나타나면 누르고, 한 화면(문서)에 한 번만.
     */
    static String startTabJs(JSONArray labels, boolean again) {
        return "(function(labels,again){if(!again&&window.__urlappStartTab)return;window.__urlappStartTab=true;"
                + "var until=Date.now()+180000;"
                + "function norm(s){return String(s||'').replace(/\\s+/g,'');}"
                + "var want=labels.map(norm);"
                + "function find(){var els=document.querySelectorAll('button,a,[role=\"tab\"],[role=\"button\"]');"
                + "for(var w=0;w<want.length;w++)for(var i=0;i<els.length;i++){var e=els[i];"
                + "if(norm(e.innerText||e.textContent)===want[w]){var r=e.getBoundingClientRect();if(r.width>0&&r.height>0)return e;}}return null;}"
                + "(function tick(){var e=find();if(e){e.click();return;}if(Date.now()<until)setTimeout(tick,400);})();"
                + "})(" + labels.toString() + "," + again + ")";
    }

    private static final long START_TAB_AGAIN_MS = 10 * 60_000L;

    /** 시작 탭 누르기: 첫 화면(시작 주소)일 때만. again 이면 이미 누른 문서라도 다시 (오래 나가 있다 돌아왔을 때). */
    private void clickStartTab(String url, boolean again) {
        JSONArray labels = cfg.optJSONArray("start_click");
        if (web == null || labels == null || labels.length() == 0 || url == null) return;
        if (!sameStart(url)) return; // 알림·바로가기로 다른 경로를 연 때는 그대로 둔다
        web.evaluateJavascript(startTabJs(labels, again), null);
    }

    private boolean sameStart(String url) {
        String a = url.replaceAll("#.*$", "").replaceAll("/+$", ""), b = startUrl.replaceAll("#.*$", "").replaceAll("/+$", "");
        return a.equals(b);
    }

    /**
     * 1.47: 앱에 돌아온 뒤(1.5초) 사이트에 알린다 — "urlappresume" 이벤트와 창 focus 이벤트. 웹 화면(WebView)은 앱에 돌아와도 창 focus 를
     * 늘 보내 주지는 않아서, focus 때 호출어 듣기를 다시 켜는 사이트(돌아온 직후 마이크가 잠깐 바빠 몇 번 실패하면 쉬는 사이트)가
     * 다시 켜지 않는 일이 있었다. 앱이 앞에 있고 자기 사이트 화면이 보일 때만.
     */
    private void notifyResumed() {
        if (!resumed || web == null || !pageReady || CallService.on()) return; // 1.48: 통화 중에는 사이트 듣기를 깨우지 않는다
        String u = web.getUrl();
        if (u == null || !isOwnHost(Uri.parse(u).getHost())) return;
        web.evaluateJavascript("(function(){if(document.hidden)return;try{window.dispatchEvent(new Event('urlappresume'));}catch(e){}"
                + "try{window.dispatchEvent(new Event('focus'));}catch(e){}})()", null);
    }

    /** --live: 30분 넘게 다른 앱에 있다 돌아오면 사이트를 새로 고친다 (그 사이 사이트를 고쳤으면 새 화면으로). */
    private static final long LIVE_RELOAD_AFTER_MS = 30 * 60_000L;
    private long pausedAt;

    private void maybeLiveReload() {
        long away = pausedAt == 0 ? 0 : SystemClock.elapsedRealtime() - pausedAt;
        pausedAt = 0;
        if (web == null || !cfg.optBoolean("live", false) || away < LIVE_RELOAD_AFTER_MS) return;
        String u = web.getUrl();
        if (u != null && u.startsWith("http")) web.reload();
    }

    @Override
    protected void onPause() {
        pausedAt = SystemClock.elapsedRealtime();
        resumed = false;
        carStopWatching();
        HotwordService.hold("app", false);
        if (voice != null && (chat == null || !chat.active())) voice.cancelListening(true); // 위에 대화 창이 떠도 사이트가 마이크를 붙잡지 않게
        if (web != null) web.onPause();
        CookieManager.getInstance().flush(); // 로그인 상태가 바로 저장되게
        super.onPause();
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        if (web != null) web.saveState(out);
    }

    @Override
    protected void onStop() {
        // 앱을 떠나면 마이크·읽어 주기를 놓는다 (권한 묻는 창은 onPause 만 부르므로 여기서)
        if (chat != null) chat.stop();
        if (voice != null) {
            voice.cancelListening(true);
            voice.stopSpeaking();
            voice.btRelease(); // 이어폰을 바로 음악 길(A2DP)로 (듣기 끝 뒤 기다림 없이)
        }
        if (btListener != null && BtMic.get(this).holding(BT_SITE)) {
            BtMic.get(this).release(BT_SITE, 0);
            sendBtMic("", BtMic.get(this), "background");
        }
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        if (voice != null) voice.destroy();
        if (callListener != null) { // 통화 모드는 앱 화면과 따로 계속된다 (알리기만 그만)
            CallService.removeListener(callListener);
            callListener = null;
        }
        if (btListener != null) {
            BtMic.get(this).removeListener(btListener);
            BtMic.get(this).release(BT_SITE, 0);
            btListener = null;
        }
        if (fileCallback != null) {
            fileCallback.onReceiveValue(null);
            fileCallback = null;
        }
        synchronized (pendingFiles) {
            for (PendingFile f : pendingFiles.values()) f.discard();
            pendingFiles.clear();
        }
        if (web != null) {
            content.removeView(web);
            web.destroy();
            web = null;
        }
        super.onDestroy();
    }
}
