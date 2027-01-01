package app.jarvis.urlapp;

// 모바일 라이브 코치(--coach)가 자기 사이트(자비스)의 코치 API 를 부른다 — 앱에 로그인한 쿠키 그대로 (웹 화면과 같은 쿠키 저장소).
//   GET  /api/mobile_coach/status
//   POST /api/mobile_coach/analyze   {package, app_name, screen_title, nodes, manual, question, cooldown_sec}
//   POST /api/mobile_coach/command   {text}
//   1.39 대화 앱(카톡·문자 …)의 내용이 실린 것은 no_external_ai 를 붙이고, PC 가 status 에 chat_no_external_ai: true 를 줄 때만 보낸다 (CoachPrivate)
//   POST /api/mobile_coach/plan      {goal, package, app_name, screen_title, nodes, step, explicit_command}
//   1.25 PC 자비스에게 맡기기: /api/urlapp/ask · /api/jobs/active · /api/job/<id> · /api/agent/(answer|approve|run) — 부를 수 있는 길은 CoachPc.apiAllowed 만.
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
        boolean shut; // 1.39 대화 내용이라 폰이 보내지 않음 (why = 보여 드릴 말)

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

    static Res get(Context c, String path, int readMs) {
        return call(c, "GET", path, null, readMs);
    }

    static Res post(Context c, String path, JSONObject body, int readMs) {
        if (body == null || !path.startsWith("/api/mobile_coach/") && !path.equals("/api/urlapp/ask")) return call(c, "POST", path, body, readMs);
        boolean chat = CoachPrivate.carries(body); // 1.39 대화 내용은 바깥 AI 로 안 나가게
        try {
            CoachPrivate.strip(body, chat);
            if (chat) body.put(CoachPrivate.FLAG, true);
        } catch (org.json.JSONException e) {
            Res r = new Res();
            r.why = "보낼 글 오류";
            return r;
        }
        if (!chat) return call(c, "POST", path, body, readMs);
        Res g = chatGate(c);
        if (!g.ok()) return g;
        Res r = call(c, "POST", path, body, readMs);
        String by = CoachPrivate.broke(r.body);
        if (!by.isEmpty()) {
            promisedAt = 0;
            CoachService.setChatBroke(c, by);
            CoachLog.add(c, "대화", "⚠ PC 가 바깥 AI(" + by + ")를 썼다고 답함 → 대화 내용 보내기를 멈춤");
        }
        return r;
    }

    private static volatile long promisedAt; // PC 의 약속을 본 때 (10분마다 다시 본다)

    /** 대화 내용을 보내도 되는지: ok = 됨 · shut = 여기서 막음 · 그 밖 = PC 에 못 닿거나 로그인 필요. */
    static Res chatGate(Context c) {
        Res r = new Res();
        String by = CoachService.chatBroke(c);
        if (!by.isEmpty()) {
            r.shut = true;
            r.why = CoachPrivate.broken(by);
            return r;
        }
        long now = System.currentTimeMillis();
        if (promisedAt > 0 && now - promisedAt < 600_000) {
            r.code = 200;
            r.body = new JSONObject();
            return r;
        }
        Res s = get(c, "/api/mobile_coach/status");
        if (!s.ok()) return s;
        if (CoachPrivate.promised(s.body)) {
            promisedAt = now;
            return s;
        }
        r.shut = true;
        r.why = CoachPrivate.WAITING;
        return r;
    }

    /**
     * 1.25 PC 작업 시작(/api/agent/run): 서버는 작업이 끝날 때까지 줄 단위 JSON 을 흘려보내므로, 작업 번호가 적힌 첫 줄(meta)만 읽고 끊는다
     * (작업은 서버에서 계속되고, 진행은 /api/job/<id> 로 본다). body = {"job": 번호} 또는 오류 {"error": …}.
     */
    static Res startJob(Context c, JSONObject body) {
        return call(c, "POST", "/api/agent/run", body, 30_000);
    }

    private static JSONObject firstLine(InputStream s) throws java.io.IOException {
        java.io.BufferedReader br = new java.io.BufferedReader(new java.io.InputStreamReader(s, StandardCharsets.UTF_8));
        for (int i = 0; i < 20; i++) {
            String line = br.readLine();
            if (line == null) return null;
            try {
                JSONObject o = new JSONObject(line);
                if (CoachPc.jobId(o.optString("job", ""))) return o;
            } catch (Exception ignored) {
                // 다른 줄
            }
        }
        return null;
    }

    private static Res call(Context ctx, String method, String path, JSONObject body, int readMs) {
        Res r = new Res();
        JSONObject f = config(ctx);
        String origin = f == null ? null : f.optString("_origin", null);
        if (origin == null || !CoachPc.apiAllowed(method, path)) { // 1.25: 전에는 /api/mobile_coach/ 만 — '자비스에게 요약 부탁'(/api/urlapp/ask)이 여기서 막혀 나가지 못했다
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
                if (in != null && !path.equals(CoachPoint.PATH)) { // 손동작 화면은 있는지(코드)만 본다
                    if (r.code == 200 && path.equals("/api/agent/run")) {
                        r.body = firstLine(in); // 나머지는 안 읽고 끊는다 (finally 의 disconnect)
                    } else try (InputStream s = in) {
                        String text = new String(NotifyJob.readAll(s, 300_000), StandardCharsets.UTF_8);
                        try {
                            r.body = new JSONObject(text);
                        } catch (Exception ignored) {
                            r.body = null;
                        }
                    }
                }
                if (r.code == 200 && r.body != null && path.equals("/api/mobile_coach/status")) CoachService.jarvisSeen(ctx, r.body); // 1.56 자비스에게 묻기 화면이 있는지
                if (r.code == 401) r.why = "로그인 필요";
                else if (r.code == 403) r.why = "서버가 막음 (403)";
                else if (r.code == 404) r.why = "서버에 코치 기능이 없어요 (404)";
                else if (r.code == 502 || r.code == 503 || r.code == 504) r.why = "PC 자비스가 답을 못 했어요 (HTTP " + r.code + ")";
                else if (r.code != 200) r.why = "HTTP " + r.code;
                else if (r.body == null) r.why = "답 모양이 달라요";
            } finally {
                c.disconnect();
            }
        } catch (java.net.SocketTimeoutException e) { // 1.31 닿지 못한 것과 답이 늦은 것을 가른다 (기록 '0 연결 안 됨 (60초)')
            r.code = 0;
            r.why = "답이 늦음";
        } catch (Exception e) {
            r.code = 0;
            r.why = "연결 안 됨";
        }
        return r;
    }
}
