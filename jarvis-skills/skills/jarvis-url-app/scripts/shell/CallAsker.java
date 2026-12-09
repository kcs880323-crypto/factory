package app.jarvis.urlapp;

// 이어폰 통화 모드(--call-mode)가 사이트에 묻는 곳: 보이지 않는 웹 화면 하나를 통화하는 동안 열어 두고(앱과 같은 로그인 쿠키)
// window.urlappAsk(질문, {session}) 의 답을 받는다 — 워치 질문(WatchAskJob)과 같은 방식이지만 질문마다 페이지를 새로 열지 않아 빠르다.
// 보이지 않는 페이지는 오래 두면 타이머가 느려지므로 4분 넘게 쉬었으면 묻기 전에 다시 연다. 사이트 밖으로는 가지 않는다.
// 메인 스레드에서만 부른다.

import android.content.Context;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONArray;
import org.json.JSONObject;

import java.security.SecureRandom;
import java.util.Locale;

final class CallAsker {
    static final long RELOAD_MS = 4 * 60_000L;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private final Context ctx;
    private final String url;
    private final JSONArray hosts;
    private final boolean desktop;
    private WebView web;
    private int gen;              // 몇 번째로 연 페이지인지 (옛 페이지의 늦은 알림은 버린다)
    private boolean ready;        // urlappAsk 가 준비됨
    private String failed;        // 페이지를 못 열었거나 urlappAsk 가 없음 (이유)
    private long usedAt;          // 마지막으로 연·물은 때
    private String token;         // 지금 묻는 질문
    private WatchAskJob.Done done;
    private Runnable timeout;
    private String pendingQ;      // 페이지가 준비되면 물을 질문

    CallAsker(Context ctx) {
        this.ctx = ctx.getApplicationContext();
        JSONObject cfg = NotifyJob.config(ctx);
        url = cfg.optString("url", "");
        hosts = cfg.optJSONArray("hosts");
        desktop = cfg.optBoolean("desktop", false);
    }

    /** 통화를 시작할 때 미리 열어 둔다 (첫 질문이 빨리 가게). */
    void preload() {
        if (web == null) open();
    }

    /** 묻는다. timeoutMs 안에 done 을 반드시 한 번 부른다 (실패면 말해 줄 이유와 함께). */
    void ask(String question, long timeoutMs, WatchAskJob.Done d) {
        String q = question == null ? "" : question.trim();
        if (q.isEmpty() || q.length() > WatchAskJob.MAX_QUESTION) {
            d.answer(false, "질문이 비었거나 너무 길어요.");
            return;
        }
        if (done != null) finish(false, "앞 질문을 멈췄어요."); // 한 번에 하나
        done = d;
        token = randomToken();
        timeout = () -> finish(false, ready ? "자비스가 시간 안에 답하지 않았어요." : "자비스 화면을 열지 못했어요. 인터넷을 확인해 주세요.");
        MAIN.postDelayed(timeout, timeoutMs);
        pendingQ = q;
        long now = SystemClock.elapsedRealtime();
        if (web == null || failed != null || now - usedAt > RELOAD_MS) open();
        else if (ready) send();
        // 아니면 준비되는 대로 (probe 가 send 를 부른다)
    }

    void destroy() {
        if (done != null) finish(false, "통화 모드를 끝냈어요.");
        close();
    }

    // ---------- 페이지 ----------

    private void open() {
        close();
        if (url.isEmpty()) {
            failed = "앱 설정에 주소가 없어요.";
            if (done != null) finish(false, failed);
            return;
        }
        final int my = ++gen;
        ready = false;
        failed = null;
        usedAt = SystemClock.elapsedRealtime();
        try {
            web = new WebView(ctx);
        } catch (RuntimeException e) {
            web = null;
            failed = "폰에서 웹 화면을 열 수 없어요.";
            if (done != null) finish(false, failed);
            return;
        }
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        if (desktop) {
            s.setUserAgentString(s.getUserAgentString().replaceAll("\\(Linux; Android[^)]*\\)", "(X11; Linux x86_64)")
                    .replace(" Mobile", ""));
        }
        CookieManager.getInstance().setAcceptCookie(true);
        web.addJavascriptInterface(new Object() {
            @JavascriptInterface
            public void answer(String t, String text, boolean ok) {
                MAIN.post(() -> {
                    if (gen != my || token == null || !token.equals(t)) return;
                    String a = text == null ? "" : text.trim();
                    finish(ok && !a.isEmpty(), ok ? (a.isEmpty() ? "답이 비어 있어요." : a) : "자비스가 답하지 못했어요.");
                });
            }
        }, "UrlAppAsk");
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                return !own(r.getUrl()); // 사이트 밖으로는 가지 않는다
            }

            @Override
            public void onPageFinished(WebView v, String u) {
                if (gen == my && !ready && failed == null && own(Uri.parse(u))) probe(v, my, 0);
            }

            @Override
            public void onReceivedError(WebView v, WebResourceRequest r, WebResourceError e) {
                if (!r.isForMainFrame() || gen != my) return;
                MAIN.post(() -> fail(my, "폰이 자비스에 연결하지 못했어요. 인터넷(Tailscale)을 확인해 주세요."));
            }
        });
        web.loadUrl(url);
    }

    /** 사이트가 urlappAsk 를 준비했는지 (약 12초). 로그인 화면이면 준비되지 않는다. */
    private void probe(WebView v, int my, int attempt) {
        if (gen != my || ready || failed != null) return;
        v.evaluateJavascript("(function(){return typeof window.urlappAsk==='function'?'ask':'none';})()", r -> {
            if (gen != my || ready || failed != null) return;
            if (r != null && r.contains("ask")) {
                ready = true;
                if (done != null && pendingQ != null) send();
            } else if (attempt < 40) {
                MAIN.postDelayed(() -> probe(v, my, attempt + 1), 300);
            } else {
                fail(my, "자비스 로그인이 풀린 것 같아요. 앱을 열어 로그인해 주세요.");
            }
        });
    }

    private void fail(int my, String why) {
        if (gen != my) return;
        failed = why;
        if (done != null) finish(false, why);
    }

    private void send() {
        String q = pendingQ;
        pendingQ = null;
        if (q == null || web == null || token == null) return;
        usedAt = SystemClock.elapsedRealtime();
        web.evaluateJavascript(WatchAskJob.askJs(q, token, ChatSession.current(ctx)), null);
    }

    private void finish(boolean ok, String text) {
        WatchAskJob.Done d = done;
        done = null;
        token = null;
        pendingQ = null;
        if (timeout != null) {
            MAIN.removeCallbacks(timeout);
            timeout = null;
        }
        usedAt = SystemClock.elapsedRealtime();
        if (!ok && failed == null && web != null && !ready) failed = text; // 열다 실패했으면 다음 질문 때 다시 연다
        if (d != null) d.answer(ok, text);
    }

    private void close() {
        gen++;
        ready = false;
        WebView w = web;
        web = null;
        if (w == null) return;
        try {
            w.stopLoading();
            w.destroy();
        } catch (RuntimeException ignored) {
            // 이미 정리됨
        }
        CookieManager.getInstance().flush();
    }

    private boolean own(Uri u) {
        return WatchAskJob.own(u, hosts);
    }

    private static String randomToken() {
        byte[] b = new byte[16];
        new SecureRandom().nextBytes(b);
        StringBuilder s = new StringBuilder();
        for (byte x : b) s.append(String.format(Locale.ROOT, "%02x", x));
        return s.toString();
    }
}
