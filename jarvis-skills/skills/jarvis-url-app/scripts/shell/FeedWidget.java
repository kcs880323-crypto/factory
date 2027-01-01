package app.jarvis.urlapp;

// 사이트 JSON 위젯 (--feed-widget "이름=/경로", 자비스 1.50 — PC 요청 20261221-192032-server-ee7d '자비스 버스').
// 위젯 스크립트·숨은 웹 화면 없이 앱이 직접 사이트의 JSON 을 읽는다 (앱과 같은 로그인 쿠키, 같은 사이트 안의 경로만):
//   GET <경로>[?station=<정류장>] → {title, rows:[{label, value, tone}], note, open, updated_at, refresh_sec,
//                                  stations:[{id, name, station_id, …}]}
// 401·403·로그인 화면이면 지난 값을 그대로 두고 '로그인 필요'만 덧붙인다 (지우지 않음). 지어낸 값은 넣지 않는다.
// 이 파일의 parse·nextStation·url·clip 은 안드로이드 없이 PC 자바로 시험한다 (test/FeedTests.java).

import android.content.Context;
import android.content.SharedPreferences;
import android.webkit.CookieManager;
import android.webkit.WebSettings;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

final class FeedWidget {
    static final String PREFS = "urlapp_feed";
    static final int MAX_ROWS = 8;
    static final int MAX_STATIONS = 6;
    static final int TITLE_MAX = 30, LABEL_MAX = 40, VALUE_MAX = 24, NOTE_MAX = 80, STATION_NAME_MAX = 8;
    static final int CONNECT_MS = 8_000, READ_MS = 10_000;

    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor();
    private static final AtomicBoolean BUSY = new AtomicBoolean(false);

    private FeedWidget() {
    }

    /** 정류장 하나 (전환 단추용): 서버에 보낼 값과 단추에 보일 이름. */
    static final class Station {
        final String key, name;

        Station(String key, String name) {
            this.key = key;
            this.name = name;
        }
    }

    /** 위젯에 그릴 값 (모양이 이상하면 null). */
    static final class Parsed {
        String title = "", note = "", open = "", updated = "";
        int refreshSec;
        final List<String[]> rows = new ArrayList<>(); // {label, value, tone}
        final List<Station> stations = new ArrayList<>();
    }

    static String clip(String s, int n) {
        s = s == null ? "" : s.replaceAll("[\\p{Cntrl}]+", " ").trim();
        return s.length() > n ? s.substring(0, n - 1) + "…" : s;
    }

    /** 서버 응답 → 그릴 값. rows 가 배열이 아니면 null (로그인 화면·다른 모양). */
    static Parsed parse(String json) {
        try {
            JSONObject o = new JSONObject(json);
            JSONArray rows = o.optJSONArray("rows");
            if (rows == null) return null;
            Parsed p = new Parsed();
            p.title = clip(o.optString("title", ""), TITLE_MAX);
            p.note = clip(o.optString("note", ""), NOTE_MAX);
            p.open = NotifyFeed.safePath(o.optString("open", ""));
            p.updated = clip(o.optString("updated_at", ""), 12);
            p.refreshSec = Math.max(0, o.optInt("refresh_sec", 0));
            for (int i = 0; i < rows.length() && p.rows.size() < MAX_ROWS; i++) {
                JSONObject r = rows.optJSONObject(i);
                if (r == null) continue;
                String tone = r.optString("tone", "");
                if (!"pos".equals(tone) && !"neg".equals(tone)) tone = "";
                p.rows.add(new String[] {clip(r.optString("label", ""), LABEL_MAX), clip(r.optString("value", ""), VALUE_MAX), tone});
            }
            JSONArray st = o.optJSONArray("stations");
            for (int i = 0; st != null && i < st.length() && p.stations.size() < MAX_STATIONS; i++) {
                JSONObject s = st.optJSONObject(i);
                if (s == null) continue;
                // 서버 약속: ?station=<station_id> (없으면 id)
                String key = s.optString("station_id", "");
                if (key.isEmpty()) key = s.optString("id", "");
                if (!key.matches("[A-Za-z0-9_.-]{1,40}")) continue;
                String name = s.optString("name", "");
                if (name.isEmpty()) name = s.optString("station_name", key);
                p.stations.add(new Station(key, clip(name, STATION_NAME_MAX)));
            }
            return p;
        } catch (Exception e) {
            return null;
        }
    }

    /** 정류장마다 따로 저장하는 값의 이름 (전체 = 그대로, 정류장 = "이름:정류장"). 바꾸자마자 그 정류장의 지난 값을 보이려고. */
    static String key(String base, String sel) {
        return sel == null || sel.isEmpty() ? base : base + ":" + sel;
    }

    /** 위젯을 눌렀을 때: 정류장이 2곳 이상이면 다음 정류장으로 (1.51, 찰스님 "누르면 다른 정류장으로 — 자비스가 열리는 게 아니라"),
     *  아니면 새로고침. */
    static boolean tapCycles(int stationCount) {
        return stationCount >= 2;
    }

    /** 정류장 단추 글자: 지금 보는 정류장 이름 (전체면 '전체'). */
    static String stationLabel(List<Station> list, String sel, boolean ko) {
        if (sel != null && !sel.isEmpty() && list != null) {
            for (Station s : list) if (s.key.equals(sel)) return s.name;
        }
        return ko ? "전체" : "All";
    }

    /** 전환 단추: 전체("") → 1번 → 2번 → … → 전체. 지금 값이 목록에 없으면 전체로. */
    static String nextStation(List<String> keys, String cur) {
        if (keys == null || keys.isEmpty()) return "";
        if (cur == null || cur.isEmpty()) return keys.get(0);
        int i = keys.indexOf(cur);
        return i < 0 || i + 1 >= keys.size() ? "" : keys.get(i + 1);
    }

    /** 읽을 주소: 사이트 + 경로 (+ ?station=). 경로가 이상하면 null. */
    static String url(String origin, String path, String station) {
        String p = NotifyFeed.safePath(path);
        if (origin == null || p.isEmpty()) return null;
        if (station == null || station.isEmpty() || !station.matches("[A-Za-z0-9_.-]{1,40}")) return origin + p;
        try {
            return origin + p + (p.contains("?") ? "&" : "?") + "station=" + URLEncoder.encode(station, "UTF-8");
        } catch (Exception e) {
            return origin + p;
        }
    }

    // ---------- 안드로이드 ----------

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** 설정(assets/urlapp.json)의 feed_widget {label, path, rows, refresh_min}. 없으면 null. */
    static JSONObject config(Context c) {
        try (InputStream in = c.getAssets().open("urlapp.json")) {
            JSONObject o = new JSONObject(new String(NotifyJob.readAll(in, 500_000), StandardCharsets.UTF_8));
            JSONObject f = o.optJSONObject("feed_widget");
            if (f == null || NotifyFeed.safePath(f.optString("path", "")).isEmpty()) return null;
            f.put("_origin", origin(o.optString("url", "")));
            return f;
        } catch (Exception e) {
            return null;
        }
    }

    private static String origin(String url) {
        try {
            URL u = new URL(url);
            if (!"https".equals(u.getProtocol()) && !"http".equals(u.getProtocol())) return null;
            return u.getProtocol() + "://" + u.getHost() + (u.getPort() > 0 ? ":" + u.getPort() : "");
        } catch (Exception e) {
            return null;
        }
    }

    /** 지금 고른 정류장 ("" = 전체). */
    static String station(Context c) {
        return prefs(c).getString("station", "");
    }

    /** 마지막 '전체' 응답의 정류장 목록 (전환 단추용 — 한 곳만 볼 때도 목록은 그대로). */
    static List<Station> stations(Context c) {
        List<Station> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(prefs(c).getString("stations", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject s = a.optJSONObject(i);
                if (s != null) out.add(new Station(s.optString("key"), s.optString("name")));
            }
        } catch (Exception ignored) {
            // 아직 없음
        }
        return out;
    }

    static void cycleStation(Context c) {
        List<String> keys = new ArrayList<>();
        for (Station s : stations(c)) keys.add(s.key);
        prefs(c).edit().putString("station", nextStation(keys, station(c))).apply();
    }

    /** 지금 고른 정류장의 마지막 값 (없으면 null). 정류장을 바꾸면 그 정류장의 지난 값이 바로 보이고, 새 값은 곧 덮어쓴다. */
    static Parsed last(Context c) {
        String raw = prefs(c).getString(key("data", station(c)), null);
        return raw == null ? null : parse(raw);
    }

    /** 지금 고른 정류장의 값을 읽은 시각 (없으면 0). */
    static long lastAt(Context c) {
        return prefs(c).getLong(key("at", station(c)), 0);
    }

    /** 지금 고른 정류장에서 난 실패 시각 (다른 정류장의 실패는 0). */
    static long failedAt(Context c) {
        SharedPreferences p = prefs(c);
        return station(c).equals(p.getString("failed_sel", "")) ? p.getLong("failed_at", 0) : 0;
    }

    /** 뒤에서 한 번 읽고 위젯을 다시 그린다. 이미 읽는 중이면 그 결과를 기다린다. done 은 끝날 때 (방송을 놓는 데). */
    static void fetchAsync(Context ctx, Runnable done) {
        Context app = ctx.getApplicationContext();
        if (!BUSY.compareAndSet(false, true)) {
            if (done != null) done.run();
            return;
        }
        prefs(app).edit().putLong("busy_at", System.currentTimeMillis()).apply();
        WidgetProviderFeed.redraw(app);
        WORKER.execute(() -> {
            try {
                // 읽는 동안 정류장을 또 바꿨으면 바뀐 정류장으로 한 번 더 (최대 4번 — 계속 누르고 있어도 끝나게)
                for (int i = 0; i < 4; i++) {
                    String sel = station(app);
                    fetch(app, sel);
                    if (sel.equals(station(app))) break;
                }
            } finally {
                BUSY.set(false);
                prefs(app).edit().remove("busy_at").apply();
                WidgetProviderFeed.redraw(app);
                if (done != null) done.run();
            }
        });
    }

    /** 사이트에서 읽어 저장한다 (백그라운드 스레드). 실패하면 지난 값은 그대로 두고 이유만 남긴다. */
    static void fetch(Context ctx, String sel) {
        JSONObject f = config(ctx);
        String origin = f == null ? null : f.optString("_origin", null);
        String u = f == null ? null : url(origin, f.optString("path", ""), sel);
        if (u == null) {
            fail(ctx, sel, "설정 없음");
            return;
        }
        try {
            HttpURLConnection c = (HttpURLConnection) new URL(u).openConnection();
            try {
                c.setConnectTimeout(CONNECT_MS);
                c.setReadTimeout(READ_MS);
                c.setInstanceFollowRedirects(false); // 로그인 화면 등으로 넘기면 읽지 않는다
                c.setUseCaches(false);
                c.setRequestProperty("Accept", "application/json");
                try {
                    String cookie = CookieManager.getInstance().getCookie(origin + "/");
                    if (cookie != null) c.setRequestProperty("Cookie", cookie);
                    c.setRequestProperty("User-Agent", WebSettings.getDefaultUserAgent(ctx));
                } catch (RuntimeException ignored) {
                    // 웹 화면 구성 요소를 쓸 수 없는 때 (업데이트 중 등)
                }
                int code = c.getResponseCode();
                if (code == 401 || code == 403) {
                    fail(ctx, sel, "로그인 필요");
                    return;
                }
                if (code != 200) {
                    fail(ctx, sel, "HTTP " + code);
                    return;
                }
                String body;
                try (InputStream in = c.getInputStream()) {
                    body = new String(NotifyJob.readAll(in, 300_000), StandardCharsets.UTF_8);
                }
                Parsed p = parse(body);
                if (p == null) {
                    fail(ctx, sel, "모양이 달라요");
                    return;
                }
                SharedPreferences.Editor e = prefs(ctx).edit()
                        .putString(key("data", sel), body).putLong(key("at", sel), System.currentTimeMillis());
                if (sel.equals(prefs(ctx).getString("failed_sel", ""))) e.remove("failed_at").remove("why").remove("failed_sel");
                // 전체를 본 응답의 정류장 목록만 전환 단추에 쓴다 (한 곳만 보면 목록이 한 개뿐일 수 있음)
                if (sel.isEmpty() || p.stations.size() > 1) {
                    JSONArray a = new JSONArray();
                    for (Station s : p.stations) a.put(new JSONObject().put("key", s.key).put("name", s.name));
                    e.putString("stations", a.toString());
                }
                e.apply();
            } finally {
                c.disconnect();
            }
        } catch (Exception e) {
            fail(ctx, sel, "연결 안 됨");
        }
    }

    private static void fail(Context ctx, String sel, String why) {
        prefs(ctx).edit().putLong("failed_at", System.currentTimeMillis()).putString("why", why)
                .putString("failed_sel", sel == null ? "" : sel).apply();
    }

    /** 아래 줄: 사이트의 note(기준 시각 포함) · 읽은 시각 · 상태. */
    static String noteLine(Parsed p, long at, long failedAt, String why, boolean busy, boolean ko) {
        String hm = at > 0 ? new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date(at)) : "";
        StringBuilder b = new StringBuilder();
        if (p != null) {
            b.append(p.note);
            // 기준 시각: 사이트의 updated_at(HH:mm) — note 에 이미 있으면 덧붙이지 않음. 없으면 앱이 읽은 시각
            String upd = p.updated.length() >= 5 ? p.updated.substring(0, 5) : p.updated;
            String when = !upd.isEmpty() ? upd : hm;
            if (!when.isEmpty() && !p.note.contains(when)) b.append(b.length() > 0 ? " · " : "").append(when);
        }
        if (busy) b.append(b.length() > 0 ? " · " : "").append(ko ? "새로고침 중…" : "Refreshing…");
        else if (failedAt > at) b.append(b.length() > 0 ? " · " : "").append("⚠ ").append(why == null || why.isEmpty() ? (ko ? "새로고침 실패" : "refresh failed") : why);
        if (p == null && !busy && failedAt <= at) b.append(ko ? "⟳ 를 누르면 불러와요 (앱에 로그인돼 있어야 해요)" : "Tap ⟳ to load (log in to the app first)");
        return b.toString();
    }
}
