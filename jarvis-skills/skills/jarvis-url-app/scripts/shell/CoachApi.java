package app.jarvis.urlapp;

// 모바일 라이브 코치(--coach)가 자기 사이트(자비스)의 코치 API 를 부른다 — 앱에 로그인한 쿠키 그대로 (웹 화면과 같은 쿠키 저장소).
//   GET  /api/mobile_coach/status
//   POST /api/mobile_coach/analyze   {package, app_name, screen_title, nodes, manual, question, cooldown_sec}
//   POST /api/mobile_coach/command   {text}
//   POST /api/mobile_coach/plan      {goal, package, app_name, screen_title, nodes, step, explicit_command}
// 다른 곳으로 넘기는 답(로그인 화면 등)은 따라가지 않는다. 백그라운드 스레드에서만 부른다.

import android.content.Context;
import android.webkit.CookieManager;
import android.webkit.WebSettings;

import org.json.JSONObject;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

final class CoachApi {
    private CoachApi() {
    }

    static final int CONNECT_MS = 8000;

    /** 답: code (0 = 연결 못 함), body (JSON 이 아니면 null), why (사람이 읽을 이유, 잘 되면 ""). */
    static final class Res {
        int code;
        JSONObject body;
        String why = "";

        boolean ok() {
            return code == 200 && body != null;
        }
    }

    private static volatile JSONObject cfgCache;

    /** assets/urlapp.json 의 coach 설정 (+ _origin). --coach 로 만든 앱이 아니면 null. */
    static JSONObject config(Context c) {
        JSONObject cached = cfgCache;
        if (cached != null) return cached;
        try (InputStream in = c.getAssets().open("urlapp.json")) {
            JSONObject o = new JSONObject(new String(NotifyJob.readAll(in, 500_000), StandardCharsets.UTF_8));
            JSONObject f = o.optJSONObject("coach");
            if (f == null) return null;
            URL u = new URL(o.optString("url", ""));
            if (!"https".equals(u.getProtocol()) && !"http".equals(u.getProtocol())) return null;
            f.put("_origin", u.getProtocol() + "://" + u.getHost() + (u.getPort() > 0 ? ":" + u.getPort() : ""));
            cfgCache = f;
            return f;
        } catch (Exception e) {
            return null;
        }
    }

    static boolean enabled(Context c) {
        return config(c) != null;
    }

    static Res get(Context c, String path) {
        return call(c, "GET", path, null, 10_000);
    }

    static Res post(Context c, String path, JSONObject body, int readMs) {
        return call(c, "POST", path, body, readMs);
    }

    private static Res call(Context ctx, String method, String path, JSONObject body, int readMs) {
        Res r = new Res();
        JSONObject f = config(ctx);
        String origin = f == null ? null : f.optString("_origin", null);
        if (origin == null || !path.startsWith("/api/mobile_coach/")) {
            r.why = "설정 없음";
            return r;
        }
        try {
            HttpURLConnection c = (HttpURLConnection) new URL(origin + path).openConnection();
            try {
                c.setConnectTimeout(CONNECT_MS);
                c.setReadTimeout(readMs);
                c.setInstanceFollowRedirects(false);
                c.setUseCaches(false);
                c.setRequestMethod(method);
                c.setRequestProperty("Accept", "application/json");
                try {
                    String cookie = CookieManager.getInstance().getCookie(origin + "/");
                    if (cookie != null) c.setRequestProperty("Cookie", cookie);
                    c.setRequestProperty("User-Agent", WebSettings.getDefaultUserAgent(ctx));
                } catch (RuntimeException ignored) {
                    // 웹 화면 구성 요소를 쓸 수 없는 때 (업데이트 중 등)
                }
                if (body != null) {
                    // 1.4 (찰스님 화면: 서버 연결됨인데 얼굴은 '로그인 필요'): 자비스 서버는 쓰기 요청(POST)에 같은 출처의
                    // Origin 머리글이 없으면 403 으로 막는다(CSRF 방어 — 앱의 통화·알람도 이렇게 보낸다). 1.3 까지는 빠져 있었다.
                    c.setRequestProperty("Origin", origin);
                    byte[] data = body.toString().getBytes(StandardCharsets.UTF_8);
                    c.setDoOutput(true);
                    c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                    c.setFixedLengthStreamingMode(data.length);
                    try (OutputStream out = c.getOutputStream()) {
                        out.write(data);
                    }
                }
                r.code = c.getResponseCode();
                InputStream in = r.code >= 400 ? c.getErrorStream() : c.getInputStream();
                if (in != null) {
                    try (InputStream s = in) {
                        String text = new String(NotifyJob.readAll(s, 300_000), StandardCharsets.UTF_8);
                        try {
                            r.body = new JSONObject(text);
                        } catch (Exception ignored) {
                            r.body = null;
                        }
                    }
                }
                if (r.code == 401) r.why = "로그인 필요";
                else if (r.code == 403) r.why = "서버가 막음 (403)";
                else if (r.code == 404) r.why = "서버에 코치 기능이 없어요 (404)";
                else if (r.code == 502 || r.code == 503 || r.code == 504) r.why = "PC 자비스가 답을 못 했어요 (HTTP " + r.code + ")";
                else if (r.code != 200) r.why = "HTTP " + r.code;
                else if (r.body == null) r.why = "답 모양이 달라요";
            } finally {
                c.disconnect();
            }
        } catch (Exception e) {
            r.code = 0;
            r.why = "연결 안 됨";
        }
        return r;
    }
}
