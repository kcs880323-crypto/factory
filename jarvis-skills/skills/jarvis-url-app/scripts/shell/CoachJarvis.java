package app.jarvis.urlapp;

import java.net.URI;
import java.util.Locale;

import org.json.JSONException;
import org.json.JSONObject;

/**
 * 1.56 코치에서 바로 자비스에게 묻기 (연락 창구 20261227-003840-server-7c8e).
 * 얼굴을 두 번 누르거나 [🗣 자비스에게 묻기]를 누르면 말을 듣고, 자비스 PC 의 답 화면(/coach)을 투명한 창에 그대로 띄운다.
 * 폰을 조작하는 🎙 시키기와는 다른 길이다: 보고 계신 화면은 읽지도 보내지도 않고, 말한 글만 보낸다.
 * 여기는 안드로이드 없이 시험하는 판단만: 주소, 다른 사이트 막기, 화면과 주고받는 말, 두 번 누르기.
 */
final class CoachJarvis {
    private CoachJarvis() {
    }

    static final String KEY = "jarvis_bubble"; // PC → 폰: /api/mobile_coach/status (예: "/coach", 빈 글 = 꺼짐)
    static final String FLOAT = "jarvis_bubble_float"; // 1.58 떠 있는 작은 창의 화면 주소 (예: "/coach?float=1", 빈 글 = 전처럼 투명한 창)
    static final String RAW = "UrlAppCoachHost"; // 폰이 넣는 통로의 진짜 이름 (아래 열쇠가 있어야 듣는다)
    static final long TWICE_MS = 300;

    // ---------- 두 번 누르기 ----------

    /** 앞 누르기를 뗀 때(up)에서 이번에 손을 댄 때(down)까지: 두 번 누르기인지. 한 번 누르기는 기다리지 않고 바로 한다. */
    static boolean twice(long up, long down) {
        return up > 0 && down >= up && down - up <= TWICE_MS;
    }

    // ---------- 주소 ----------

    /** 상태 답의 화면 주소. 없거나 이상하면 빈 글(단추를 숨긴다). */
    static String path(JSONObject status) {
        return path(status, KEY);
    }

    static String path(JSONObject status, String key) {
        if (status == null) return "";
        Object v = status.opt(key);
        JSONObject m = status.optJSONObject("mobile_coach");
        if (v == null && m != null) v = m.opt(key);
        return v instanceof String && inside((String) v) ? ((String) v).trim() : "";
    }

    /** 우리 사이트 안의 길인지 ("/coach"). "//다른곳"·"/\다른곳" 처럼 다른 사이트가 되는 모양은 아니다. */
    static boolean inside(String p) {
        String s = p == null ? "" : p.trim();
        if (!s.startsWith("/") || s.startsWith("//") || s.length() > 1000) return false;
        for (int i = 0; i < s.length(); i++) if (s.charAt(i) == '\\' || s.charAt(i) <= ' ') return false;
        return true;
    }

    /** 열 주소: 밝기는 폰 설정을 따라, 뒤를 흐리게 할 수 있으면 blur=1. */
    static String url(String origin, String path, boolean dark, boolean blur) {
        String p = path, hash = "";
        int h = p.indexOf('#');
        if (h >= 0) {
            hash = p.substring(h);
            p = p.substring(0, h);
        }
        return origin + p + (p.contains("?") ? "&" : "?") + "theme=" + (dark ? "dark" : "light") + (blur ? "&blur=1" : "") + hash;
    }

    /** 1.58 떠 있는 창의 주소: 처음 높이(max, CSS px)를 붙인다. 뒤 흐리기는 쓰지 않는다 (뒤 화면을 쓰셔야 하므로). */
    static String floatUrl(String origin, String path, boolean dark, int max) {
        String u = url(origin, path, dark, false);
        int h = u.indexOf('#');
        return (h < 0 ? u : u.substring(0, h)) + "&max=" + max + (h < 0 ? "" : u.substring(h));
    }

    private static String origin(String url) {
        try {
            URI u = new URI(url.trim());
            String s = u.getScheme() == null ? "" : u.getScheme().toLowerCase(Locale.ROOT), h = u.getHost();
            if (h == null || u.getRawUserInfo() != null || !s.equals("https") && !s.equals("http")) return "";
            int port = u.getPort() > 0 ? u.getPort() : s.equals("https") ? 443 : 80;
            return s + "://" + h.toLowerCase(Locale.ROOT) + ":" + port;
        } catch (Exception e) {
            return "";
        }
    }

    /** 자비스와 같은 곳(https·주소·포트가 모두 같음)인지. */
    static boolean same(String origin, String url) {
        if (origin == null || url == null) return false;
        String a = origin(origin);
        return !a.isEmpty() && a.equals(origin(url));
    }

    /** 이 창이 열어도 되는 화면: 자비스의 그 길 하나뿐. */
    static boolean page(String origin, String path, String url) {
        if (!same(origin, url)) return false;
        String want = path;
        for (char c : new char[]{'?', '#'}) if (want.indexOf(c) >= 0) want = want.substring(0, want.indexOf(c));
        try {
            String got = new URI(url.trim()).getRawPath();
            return got != null && (got.equals(want) || got.equals(want + "/"));
        } catch (Exception e) {
            return false;
        }
    }

    /** 자비스 안의 주소면 그 길("/…"), 아니면 빈 글. */
    static String inner(String origin, String url) {
        if (inside(url)) return url.trim();
        if (!same(origin, url)) return "";
        String u = url.trim();
        int i = u.indexOf('/', u.indexOf("://") + 3);
        String p = i < 0 ? "/" : u.substring(i);
        return inside(p) ? p : "";
    }

    /** 답 속 링크를 어떻게 열지: jarvis = 자비스 앱 · web = 브라우저 · app = 그 앱(지도·유튜브·전화 …) · intent · "" = 열지 않음. */
    static String link(String origin, String url) {
        String u = url == null ? "" : url.trim();
        if (!inner(origin, u).isEmpty()) return "jarvis";
        int c = u.indexOf(':');
        if (c <= 0 || !u.substring(0, c).matches("[A-Za-z][A-Za-z0-9+.-]*")) return "";
        String s = u.substring(0, c).toLowerCase(Locale.ROOT);
        switch (s) {
            case "http":
            case "https":
                return origin(u).isEmpty() ? "" : "web";
            case "intent":
                return "intent";
            case "about":
            case "data":
            case "blob":
            case "javascript":
            case "file":
            case "content":
            case "filesystem":
            case "android-app":
                return ""; // 폰 안의 것을 웹 화면이 열지 못하게
            default:
                return "app";
        }
    }

    /** 1.58 주소와 같이 온 앱 주소(app)를 그 앱으로 바로 열어도 되는지: 지도·유튜브 같은 앱 주소만. 웹·intent·폰 안의 파일은 아니다. */
    static boolean app(String origin, Msg m) {
        return m != null && !m.app.isEmpty() && link(origin, m.app).equals("app") && (m.pkg.isEmpty() || m.pkg.matches("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+"));
    }

    // ---------- 1.58 떠 있는 창의 자리 (모두 화면의 점) ----------

    /** 창의 폭: 폰에서는 화면만큼, 펼친 화면·태블릿에서는 480dp 까지 (남는 자리로 뒤 화면을 쓰시게). */
    static int floatWidth(int screenW, float density) {
        return Math.min(screenW, Math.round(480 * density));
    }

    /** 카드가 쓸 수 있는 가장 큰 높이: 화면의 60%. 자판이 올라오면(limit) 그 위에 남는 만큼. */
    static int floatMax(int screenH, int top, int limit) {
        return Math.max(1, Math.min(Math.round(screenH * 0.6f), limit - top));
    }

    /** 창의 위쪽 자리. 아래에 붙여 둔 창(low)은 아래 끝(edge)을, 위에 둔 창은 위 끝을 지키며 커진다. 화면과 자판 밖으로는 안 나간다. */
    static int floatY(boolean low, int edge, int h, int top, int limit) {
        int y = low ? edge - h : edge;
        return Math.max(top, Math.min(y, limit - h));
    }

    /** 끌어 놓은 자리에서 아래에 붙일지 (창의 가운데가 화면의 아래쪽). */
    static boolean low(int y, int h, int top, int limit) {
        return y + h / 2 > (top + limit) / 2;
    }

    // ---------- 화면과 주고받는 말 ----------

    /** 앱이 화면에게: 쓸 수 있는 높이(max, CSS px. 0 이면 뺌)와 접기·펴기(null 이면 그대로). */
    static String floatJs(int max, Boolean mini) {
        String o = (max > 0 ? "max:" + max : "") + (mini == null ? "" : (max > 0 ? "," : "") + "mini:" + mini);
        return "(function(){if(typeof window.coachFloat!=='function')return '0';try{window.coachFloat({" + o + "});}catch(e){return '2';}return '1';})()";
    }

    /** 글 쓰기를 그만두게 (뒤 앱을 누르셨거나 자판을 내리심). */
    static final String BLUR = "(function(){try{var a=document.activeElement;if(a&&a!==document.body&&a.blur)a.blur();}catch(e){}})()";

    /** 1.58 위치 함수(urlapp-location.js)를 자비스 화면의 맨 위에만 (안쪽 창에는 넣지 않는다). */
    static String placeJs(String origin, String token, String src) {
        return "(function(){try{if(window.top!==window)return;}catch(e){return;}if(location.origin!==" + quote(bare(origin)) + ")return;\n"
                + src.replace("\"__URLAPP_TOKEN__\"", quote(token)) + "\n})();";
    }

    /**
     * window.CoachHost 를 자비스 화면에만 만든다. 안드로이드의 통로(addJavascriptInterface)는 안쪽 창(iframe)에도 모두 보이므로,
     * 진짜 통로는 열쇠가 있어야 듣게 하고 열쇠는 맨 위 자비스 화면의 이 함수 안에만 둔다.
     */
    static String hostJs(String origin, String token) {
        return "(function(){try{if(window.top!==window)return;}catch(e){return;}"
                + "if(location.origin!==" + quote(bare(origin)) + "||window.CoachHost)return;"
                + "var r=window." + RAW + ",k=" + quote(token) + ";if(!r)return;"
                + "window.CoachHost={post:function(s){r.post(k,typeof s==='string'?s:JSON.stringify(s));}};})();";
    }

    /** location.origin 과 같은 모양 (기본 포트는 뺀다). */
    static String bare(String origin) {
        String o = origin(origin);
        if (o.startsWith("https://") && o.endsWith(":443")) return o.substring(0, o.length() - 4);
        if (o.startsWith("http://") && o.endsWith(":80")) return o.substring(0, o.length() - 3);
        return o;
    }

    /** 듣는 동안: 카드에 들은 말 보이기. 화면이 아직이면 "0" 을 돌려준다. */
    static String hearJs(boolean on, String text) {
        return "(function(){if(typeof window.coachHear!=='function')return '0';try{window.coachHear({on:" + on
                + (on ? ",text:" + quote(text == null ? "" : text) : "") + "});}catch(e){return '2';}return '1';})()";
    }

    /** 다 들은 말을 그대로 묻는다. "1" = 넘김 · "0" = 화면이 아직 · "2" = 화면이 받다가 멈춤(다시 보내면 두 번 물을 수 있다). */
    static String askJs(String text, boolean speak) {
        return "(function(){if(typeof window.coachAsk!=='function')return '0';try{var p=window.coachAsk(" + quote(text)
                + ",{voice:true,speak:" + speak + "});if(p&&p.catch)p.catch(function(){});}catch(e){return '2';}return '1';})()";
    }

    static String quote(String s) {
        return JSONObject.quote(s).replace("\u2028", "\\u2028").replace("\u2029", "\\u2029");
    }

    /** 화면이 보낸 알림. 모르는 것은 null. */
    static final class Msg {
        String type = "", value = "";
        boolean ok = true;
        String app = "", pkg = "";    // 1.58 url: 그 앱의 주소와 이름 (없을 수 있다)
        float height, grip;           // 1.58 size: 카드 높이 · 끌 수 있는 윗줄 (CSS px)
        boolean mini, on;             // 1.58 size: 접힘 · typing: 글 쓰는 중
    }

    static Msg read(String json) {
        if (json == null || json.length() > 200_000) return null;
        try {
            JSONObject o = new JSONObject(json);
            Msg m = new Msg();
            m.type = o.optString("type", "");
            m.ok = o.optBoolean("ok", true);
            switch (m.type) {
                case "open":
                    m.value = o.optString("path", "");
                    return m;
                case "url":
                    m.value = o.optString("url", "");
                    m.app = o.optString("app", "").trim();
                    m.pkg = o.optString("package", "").trim();
                    return m;
                case "size":
                    m.height = px(o, "height");
                    m.grip = px(o, "grip");
                    m.mini = o.optBoolean("mini", false);
                    return m.height > 0 ? m : null;
                case "typing":
                    m.on = o.optBoolean("on", false);
                    return m;
                case "state":
                    m.value = o.optString("value", "");
                    return m;
                case "done":
                    m.value = m.ok ? "" : o.optString("error", "");
                    return m;
                case "ready":
                case "asked":
                case "mic":
                case "mic_stop":
                case "close":
                    return m;
                default:
                    return null;
            }
        } catch (JSONException e) {
            return null;
        }
    }

    private static float px(JSONObject o, String k) {
        double v = o.optDouble(k, 0);
        return v > 0 && v < 20_000 ? (float) v : 0;
    }

    // ---------- 자비스 앱 ----------

    /** 코치와 짝인 자비스 앱의 이름 (….coach → …). 코치 이름이 그 모양이 아니면 빈 글. */
    static String mainApp(String me) {
        return me != null && me.endsWith(".coach") ? me.substring(0, me.length() - 6) : "";
    }

    // ---------- 안 될 때 보여 드릴 말 ----------

    static String why(String kind) {
        switch (kind) {
            case "login":
                return "자비스 로그인이 필요해요";
            case "404":
                return "PC 자비스에 아직 이 화면이 없어요. PC 자비스를 다시 켜면 될 수 있어요";
            case "gone":
                return "답 화면이 닫혔어요. 답은 자비스 앱 대화에 남아 있을 수 있어요";
            case "slow":
                return "PC 자비스 화면이 늦어요";
            case "net":
                return "PC 자비스에 닿지 못했어요. PC 가 켜져 있는지 봐 주세요";
            default:
                return "PC 자비스 화면을 열지 못했어요 (" + kind + ")";
        }
    }
}
