package app.jarvis.urlapp;

// 1.56 자비스에게 묻기의 답 화면(PC 자비스의 /coach) 하나. 창이 닫혀도 잠깐 살려 두어 두 번째부터 빨리 뜬다.
//  - 안 보일 때는 멈춘다(onPause). 10분 동안 안 쓰면 아예 버린다(배터리·메모리).
//  - 맨 위 화면은 자비스의 그 주소만 연다. 다른 주소는 막고, 누른 링크는 창(Page)에 넘긴다.
//  - 화면의 알림(CoachHost.post)은 열쇠가 맞을 때만 듣는다 (안쪽 창 iframe 에도 통로가 보이므로 — CoachJarvis.hostJs).

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.MutableContextWrapper;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;
import android.net.http.SslError;
import android.os.Handler;
import android.os.Looper;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.JsPromptResult;
import android.webkit.JsResult;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.SslErrorHandler;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;

import java.util.UUID;

final class CoachJarvisWeb {
    /** 이 화면을 띄운 창. */
    interface Page {
        void loaded();                    // 화면이 다 열림 (말을 넘겨 볼 때)

        void failed(String kind);         // CoachJarvis.why

        void said(CoachJarvis.Msg m);

        void link(String url);

        void locate(String id, long ms);  // 1.58 위치 한 번 → place(id, …)

        boolean files(ValueCallback<Uri[]> cb, WebChromeClient.FileChooserParams p);
    }

    static final long KEEP_MS = 600_000;

    private static CoachJarvisWeb live;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Runnable EXPIRE = () -> {
        if (live != null && live.page == null) drop();
    };

    final WebView web;
    private final MutableContextWrapper ctx;
    private final String origin, path, key, script, token = UUID.randomUUID().toString();
    private final boolean over; // 1.58 액티비티 없이 떠 있는 창 (확인 창도 코치의 창 종류로)
    private boolean quiet;      // 1.59 조용히 있을 때 (마이크가 켜짐·창이 닫히거나 숨음)
    private Object focus;       // 1.59 음악을 잠깐 줄이는 소리 초점 (AudioFocusRequest, 안드로이드 7 은 듣는 이)
    CoachJarvis.Msg size;       // 1.58 화면이 마지막으로 알려 준 카드 크기
    private String startNote; // null = 문서 시작 때 CoachHost 가 들어감, 아니면 까닭 (그때는 열리는 동안 넣는다)
    private Page page;
    private Context act;
    private AlertDialog box;
    private JsResult asking;
    String failed = ""; // 화면이 안 열린 까닭
    boolean loaded;

    /** 살아 있는 화면이 있으면 그것을, 없거나 주소(밝기·흐림)가 바뀌었거나 못 열린 것이면 새로. */
    static CoachJarvisWeb open(Activity a, Page p, String origin, String path, String url) {
        return open(a, p, origin, path, url, url);
    }

    /** key 가 같으면 살아 있는 화면을 그대로 (1.58 떠 있는 창은 처음 높이만 다른 같은 화면). */
    static CoachJarvisWeb open(Context a, Page p, String origin, String path, String url, String key) {
        MAIN.removeCallbacks(EXPIRE);
        if (live != null && (!live.key.equals(key) || !live.failed.isEmpty())) drop();
        boolean fresh = live == null;
        if (fresh) live = new CoachJarvisWeb(a, origin, path, key);
        CoachJarvisWeb w = live;
        w.page = p;
        w.act = a;
        w.ctx.setBaseContext(a);
        w.detachView();
        w.web.onResume();
        if (fresh) w.web.loadUrl(CoachJarvis.resume(url, CoachService.prefs(a).getLong("jarvis_left", 0), System.currentTimeMillis()));
        return w;
    }

    /** 1.71 보시던 답 창이 닫힌 때 (앱이 새로 켜져도 3분 안이면 이어지게). */
    private void left() {
        if (loaded && failed.isEmpty()) CoachService.prefs(ctx).edit().putLong("jarvis_left", System.currentTimeMillis()).apply();
    }

    static boolean alive() {
        return live != null;
    }

    private static void drop() {
        CoachJarvisWeb w = live;
        live = null;
        if (w == null) return;
        w.cancelBox();
        w.state("");
        w.sound(false, false);
        if (w.page != null) w.left();
        w.page = null;
        w.act = null;
        w.detachView();
        try {
            w.web.destroy();
        } catch (RuntimeException ignored) {
            // 이미 죽은 화면
        }
    }

    /** 창이 사라질 때: 그 창이 띄운 것이면 화면을 떼어 멈춰 두고, 10분 뒤 버린다. */
    void leave(Page p) {
        if (page != p) return; // 새 창이 이미 가져감
        cancelBox();
        quiet(true); // 1.59 닫으면 소리도 멈춘다
        left();
        page = null;
        act = null;
        detachView();
        if (live != this) return;
        ctx.setBaseContext(ctx.getApplicationContext());
        web.onPause();
        MAIN.removeCallbacks(EXPIRE);
        MAIN.postDelayed(EXPIRE, KEEP_MS);
    }

    private void detachView() {
        if (web.getParent() instanceof ViewGroup) ((ViewGroup) web.getParent()).removeView(web);
    }

    void js(String script, ValueCallback<String> cb) {
        if (live != this) return;
        try {
            web.evaluateJavascript(script, cb);
        } catch (RuntimeException ignored) {
            // 막 버려진 화면
        }
    }

    // ---------- 1.59 소리 ----------

    /** 마이크가 켜지거나 창이 닫히고 숨으면 true: 나던 소리를 멈추고, 그동안은 새로 나지 않는다. */
    void quiet(boolean on) {
        if (quiet == on) return;
        quiet = on;
        js(CoachJarvis.quietJs(on), null);
        if (!on) return;
        state("");
        sound(false, false);
    }

    private final Runnable unfocus = this::dropFocus;

    /**
     * 화면에서 소리가 나기 시작함·끝남.
     * 1.70 (찰스님 "처음에는 연하게 얘기하다가 몇 초 지나면 톤이 바뀌어"): 읽어 주는 소리(audio)는 웹 화면이 스스로 소리 초점을 잡는다.
     * 그런데 앱도 따로 잡아서, 앱이 나중에 잡힌 때에는 웹 화면이 '양보하라'는 뜻으로 알고 첫 문장만 제 소리를 줄였다.
     * 그래서 웹 화면이 잡지 않는 소리(own)일 때만 앱이 잡는다. 전화가 오면 멈추는 것은 그대로 (소리가 나는 동안 살핀다).
     */
    private void sound(boolean on, boolean own) {
        MAIN.removeCallbacks(unfocus);
        MAIN.removeCallbacks(calls);
        if (on && !quiet) MAIN.postDelayed(calls, 300);
        if (!on || !own) {
            if (focus != null) MAIN.postDelayed(unfocus, 700); // 문장 사이의 짧은 틈에 음악이 들썩이지 않게
            return;
        }
        if (focus != null || quiet) return;
        android.media.AudioManager am = (android.media.AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
        if (am == null) return;
        android.media.AudioManager.OnAudioFocusChangeListener l = change -> {
            if (change < 0) callStop();
        };
        try {
            if (android.os.Build.VERSION.SDK_INT >= 26) {
                android.media.AudioFocusRequest r = new android.media.AudioFocusRequest.Builder(android.media.AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                        .setAudioAttributes(new android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_ASSISTANT)
                                .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH).build())
                        .setOnAudioFocusChangeListener(l, MAIN).build();
                am.requestAudioFocus(r);
                focus = r;
            } else {
                am.requestAudioFocus(l, android.media.AudioManager.STREAM_MUSIC, android.media.AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK);
                focus = l;
            }
        } catch (RuntimeException ignored) {
            // 초점 없이도 소리는 난다
        }
    }

    private final Runnable calls = new Runnable() {
        @Override
        public void run() {
            if (live != CoachJarvisWeb.this || quiet || callStop()) return;
            MAIN.postDelayed(this, 300);
        }
    };

    /** 전화(벨·통화)일 때만 화면의 소리를 멈춘다. */
    private boolean callStop() {
        android.media.AudioManager am = (android.media.AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
        if (am == null || !CallAudio.phoneCall(am.getMode())) return false;
        js(CoachJarvis.quietJs(true), null);
        js(CoachJarvis.quietJs(quiet), null);
        return true;
    }

    // ---------- 1.70 읽는 동안 말로 끊기 (CoachHush) ----------

    private CoachHush hush;
    private boolean speaking;

    /** 화면이 읽는 중(state=speaking)이면 듣고, 다른 상태가 오면 그만 듣는다. */
    private void state(String now) {
        boolean s = now.equals("speaking") && !quiet;
        if (s == speaking) return;
        speaking = s;
        if (s) {
            CoachService.readingStarts("말풍선 · PC 자비스 목소리");
            hear();
        } else {
            hushOff();
            CoachService.readingEnds();
        }
    }

    private void hear() {
        js("typeof window.coachHeard", r -> { // 화면에 그 함수가 있을 때만
            if (!speaking || quiet || hush != null || live != this || r == null || !r.contains("function")) return;
            hush = CoachService.hush(text -> {
                js(CoachJarvis.heardJs(text), v -> {
                    if (v != null && v.contains("true")) hushOff();
                });
                return false;
            }, why -> js(CoachJarvis.earJs(why), null));
        });
    }

    private void hushOff() {
        CoachHush h = hush;
        hush = null;
        if (h != null) h.stop();
    }

    /** 읽던 소리가 갑자기 멈췄는데 화면은 아직 읽는 중이라고 한다: 폰 안 인식이 소리를 가로챈 것이면 이 기능을 쉰다 (읽는 소리가 먼저다). */
    private void cut() {
        CoachHush h = hush;
        if (h == null || !h.fresh()) return;
        MAIN.postDelayed(() -> {
            if (hush != h || !speaking || quiet) return;
            hushOff();
            CoachService.hushBad("폰 안 인식이 켜질 때 읽는 소리가 멈춤");
            js(CoachJarvis.earJs("error"), null);
        }, 500);
    }

    @SuppressWarnings("deprecation") // 안드로이드 7 의 방식
    private void dropFocus() {
        Object f = focus;
        focus = null;
        android.media.AudioManager am = f == null ? null : (android.media.AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
        if (am == null) return;
        try {
            if (android.os.Build.VERSION.SDK_INT >= 26) am.abandonAudioFocusRequest((android.media.AudioFocusRequest) f);
            else am.abandonAudioFocus((android.media.AudioManager.OnAudioFocusChangeListener) f);
        } catch (RuntimeException ignored) {
            // 이미 놓음
        }
    }

    private void fail(String kind) {
        if (!failed.isEmpty()) return;
        failed = kind;
        if (page != null) page.failed(kind);
    }

    @SuppressWarnings("SetJavaScriptEnabled")
    private CoachJarvisWeb(Context c, String origin, String path, String key) {
        this.origin = origin;
        this.path = path;
        this.key = key;
        over = !(c instanceof Activity);
        String place = LocationOnce.built(c) ? asset(c, "urlapp-location.js") : null; // --location 으로 만든 앱만
        script = CoachJarvis.hostJs(origin, token) + "\n" + CoachJarvis.soundJs(origin, token) + (place == null ? "" : "\n" + CoachJarvis.placeJs(origin, token, place));
        ctx = new MutableContextWrapper(c);
        web = new WebView(ctx);
        web.setBackgroundColor(Color.TRANSPARENT);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setGeolocationEnabled(false);
        s.setMediaPlaybackRequiresUserGesture(false); // 1.59 🔊 를 켜 두셨으면 누르지 않아도 답을 읽게 (이 화면에만. 멈추는 때는 quiet)
        s.setSupportMultipleWindows(false);
        s.setJavaScriptCanOpenWindowsAutomatically(false);
        CookieManager.getInstance().setAcceptCookie(true);
        web.addJavascriptInterface(new Host(), CoachJarvis.RAW);
        if (place != null) web.addJavascriptInterface(new Place(), "UrlAppLocation");
        startNote = DocStart.add(web, script, new String[]{CoachJarvis.bare(origin)});
        web.setWebViewClient(new Client());
        web.setWebChromeClient(new Chrome());
        web.setDownloadListener((u, ua, disposition, mime, length) -> {
            if (page != null) page.link(u);
        });
    }

    /** 화면의 자바스크립트가 부르는 통로 (다른 줄에서 불린다). */
    private final class Host {
        @JavascriptInterface
        public void post(String key, String json) {
            if (!token.equals(key)) return;
            CoachJarvis.Msg m = CoachJarvis.read(json);
            if (m != null) MAIN.post(() -> {
                if (live != CoachJarvisWeb.this) return;
                if (m.type.equals("sound")) {
                    sound(m.on, m.own);
                    return;
                }
                if (m.type.equals("cut")) {
                    cut();
                    return;
                }
                if (m.type.equals("state")) state(m.value);
                if (m.type.equals("hushed")) {
                    hushOff();
                    CoachService.hushed(m.value);
                    return;
                }
                if (m.type.equals("size")) size = m;
                if (page != null) page.said(m);
            });
        }
    }

    /** 1.58 위치 (urlapp-location.js 가 부른다). 화면이 물을 때 한 번만 잰다. */
    private final class Place {
        @JavascriptInterface
        public String state(String key) {
            if (!token.equals(key)) return "{}";
            org.json.JSONObject o = new org.json.JSONObject();
            try {
                o.put("permission", LocationOnce.granted(ctx) ? "granted" : "prompt");
                o.put("enabled", LocationOnce.enabled(ctx));
            } catch (org.json.JSONException ignored) {
                // 글 둘
            }
            return o.toString();
        }

        @JavascriptInterface
        public void get(String key, String id, int ms) {
            if (!token.equals(key) || id == null || !id.matches("l[0-9]{1,9}")) return;
            MAIN.post(() -> {
                if (live != CoachJarvisWeb.this) return;
                if (page == null) place(id, LocationOnce.err("background"));
                else page.locate(id, LocationOnce.clampTimeout(ms));
            });
        }
    }

    /** 잰 위치(또는 까닭)를 물어본 화면에. */
    void place(String id, org.json.JSONObject r) {
        js("(function(){try{if(window.__urlappLocationDone)window.__urlappLocationDone(" + CoachJarvis.quote(id) + "," + r + ");}catch(e){}})()", null);
    }

    private static String asset(Context c, String name) {
        try (java.io.InputStream in = c.getAssets().open(name)) {
            return new String(NotifyJob.readAll(in, 200_000), java.nio.charset.StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        }
    }

    private void host(String u) {
        if (startNote != null && CoachJarvis.page(origin, path, u)) js(script, null);
    }

    private final class Client extends WebViewClient {
        @Override
        public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
            String u = r.getUrl() == null ? "" : r.getUrl().toString();
            if (!r.isForMainFrame()) { // 답 속 지도·영상 같은 안쪽 창: 웹 주소만 (통로는 그쪽에서 못 쓴다)
                String s = r.getUrl() == null || r.getUrl().getScheme() == null ? "" : r.getUrl().getScheme().toLowerCase(java.util.Locale.ROOT);
                if (s.equals("https") || s.equals("http") || s.equals("about") || s.equals("data") || s.equals("blob")) return false;
                if (r.hasGesture() && page != null) page.link(u);
                return true;
            }
            if (CoachJarvis.page(origin, path, u)) return false;
            if (r.isRedirect() && !loaded) fail(CoachJarvis.same(origin, u) ? "login" : "다른 주소로 넘어감"); // 로그인 화면으로 넘기는 서버
            else if (r.hasGesture() && page != null) page.link(u);
            return true;
        }

        @Override
        public void onPageStarted(WebView v, String u, Bitmap favicon) {
            if (!CoachJarvis.page(origin, path, u) && !"about:blank".equals(u)) { // 막지 못하고 넘어간 길(POST 등)도 열지 않는다
                v.stopLoading();
                fail("다른 주소로 넘어감");
                v.loadUrl("about:blank");
                return;
            }
            host(u);
        }

        @Override
        public void onPageCommitVisible(WebView v, String u) {
            host(u);
        }

        @Override
        public void onPageFinished(WebView v, String u) {
            if (!failed.isEmpty() || !CoachJarvis.page(origin, path, u)) return;
            host(u);
            loaded = true;
            if (quiet) js(CoachJarvis.quietJs(true), null);
            if (page != null) page.loaded();
        }

        @Override
        public void onReceivedHttpError(WebView v, WebResourceRequest r, WebResourceResponse e) {
            if (!r.isForMainFrame()) return;
            int c = e.getStatusCode();
            fail(c == 401 ? "login" : c == 404 ? "404" : c >= 502 && c <= 504 ? "net" : "HTTP " + c);
        }

        @Override
        public void onReceivedError(WebView v, WebResourceRequest r, WebResourceError e) {
            if (r.isForMainFrame()) fail("net");
        }

        @Override
        public void onReceivedSslError(WebView v, SslErrorHandler h, SslError e) {
            h.cancel();
            fail("보안 연결 오류");
        }

        @Override
        public boolean onRenderProcessGone(WebView v, RenderProcessGoneDetail d) {
            Page p = page;
            if (live == CoachJarvisWeb.this) drop();
            failed = "gone";
            if (p != null) p.failed("gone");
            return true; // 앱(코치)은 살아 있게
        }
    }

    // ---------- 확인 창 (자비스 화면의 alert · confirm · prompt) ----------

    private void cancelBox() {
        AlertDialog b = box;
        JsResult r = asking;
        box = null;
        asking = null;
        if (r != null) r.cancel(); // 답하지 않은 확인은 '취소'
        if (b != null) {
            try {
                b.dismiss();
            } catch (RuntimeException ignored) {
                // 창이 먼저 사라짐
            }
        }
    }

    private boolean ask(String msg, JsResult r, boolean two, EditText in) {
        cancelBox();
        Context a = act;
        if (a == null || a instanceof Activity && ((Activity) a).isFinishing()) {
            r.cancel();
            return true;
        }
        asking = r;
        AlertDialog.Builder b = new AlertDialog.Builder(a, android.R.style.Theme_DeviceDefault_Light_Dialog_Alert).setMessage(msg);
        if (in != null) b.setView(in);
        b.setPositiveButton("확인", (d, w) -> answer(r, true, in));
        if (two) b.setNegativeButton("취소", (d, w) -> answer(r, false, in));
        b.setOnCancelListener(d -> answer(r, false, in));
        try {
            box = b.create();
            if (over && box.getWindow() != null) box.getWindow().setType(android.view.WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY);
            box.show();
        } catch (RuntimeException e) {
            answer(r, false, in);
        }
        return true;
    }

    private void answer(JsResult r, boolean yes, EditText in) {
        if (asking != r) return;
        asking = null;
        box = null;
        if (!yes) r.cancel();
        else if (in != null) ((JsPromptResult) r).confirm(in.getText().toString());
        else r.confirm();
    }

    private final class Chrome extends WebChromeClient {
        @Override
        public boolean onJsAlert(WebView v, String u, String m, JsResult r) {
            return ask(m, r, false, null);
        }

        @Override
        public boolean onJsConfirm(WebView v, String u, String m, JsResult r) {
            return ask(m, r, true, null);
        }

        @Override
        public boolean onJsPrompt(WebView v, String u, String m, String was, JsPromptResult r) {
            Context a = act;
            if (a == null) {
                r.cancel();
                return true;
            }
            EditText in = new EditText(a);
            in.setText(was == null ? "" : was);
            return ask(m, r, true, in);
        }

        @Override
        public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
            return page != null && page.files(cb, p);
        }
    }
}
