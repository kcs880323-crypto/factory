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
    static final String CAN = "&can=mission,speak"; // 1.69 speak = 시킨 일의 답을 이 앱이 읽는다 (화면은 가만히). 1.59 이 판이 받는 새 신호 (연락 창구 20261227-143851-server-0309. 여럿이면 a,b)
    static final long JUST_MS = 90_000;       // 1.59 mission 은 찰스님이 말씀하시거나 누르신 뒤 이만큼 안에만 (답을 만드는 동안 포함)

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
        return origin + p + (p.contains("?") ? "&" : "?") + "theme=" + (dark ? "dark" : "light") + (blur ? "&blur=1" : "") + CAN + hash;
    }

    /** 1.58 떠 있는 창의 주소: 처음 높이(max, CSS px)를 붙인다. 뒤 흐리기는 쓰지 않는다 (뒤 화면을 쓰셔야 하므로). */
    static String floatUrl(String origin, String path, boolean dark, int max) {
        String u = url(origin, path, dark, false);
        int h = u.indexOf('#');
        return (h < 0 ? u : u.substring(0, h)) + "&max=" + max + (h < 0 ? "" : u.substring(h));
    }

    static final long RESUME_MS = 180_000;

    /** 1.71 새로 여는 화면인데 답 창을 닫은 지 3분 안이면 앞의 대화를 이어서 (연락 창구 994f). left = 닫은 때 (0 = 모름). */
    static String resume(String url, long left, long now) {
        if (left <= 0 || now < left || now - left > RESUME_MS || url.contains("resume=")) return url;
        int h = url.indexOf('#');
        return (h < 0 ? url : url.substring(0, h)) + (url.contains("?") ? "&" : "?") + "resume=1" + (h < 0 ? "" : url.substring(h));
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
        return m != null && !m.app.isEmpty() && link(origin, m.app).equals("app") && (m.pkg.isEmpty() || m.pkg.matches(PACKAGE));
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

    // ---------- 1.59 소리 (🔊 를 켜 두셨으면 누르지 않아도 답이 소리로) ----------

    /**
     * 자비스 화면의 소리를 앱이 멈추고(마이크를 켤 때·닫을 때·숨길 때), 소리가 나는지 앱에게 알리는 다리. 맨 위 화면에만.
     * 조용히 할 때(quiet) 새로 틀면 '눌러야 들림'과 같은 까닭(NotAllowedError)으로 돌려보내, 화면이 '눌러서 듣기'를 보이게 한다.
     */
    static String soundJs(String origin, String token) {
        return "(function(){try{if(window.top!==window)return;}catch(e){return;}"
                + "if(location.origin!==" + quote(bare(origin)) + "||window.__urlappSound)return;"
                + "var r=window." + RAW + ",k=" + quote(token) + ",q=false,on='',live=[],P=window.HTMLMediaElement&&HTMLMediaElement.prototype,S=window.AudioBufferSourceNode&&AudioBufferSourceNode.prototype;"
                + "function tell(){var n=live.length>0,o=!!S&&live.some(function(x){return x instanceof AudioBufferSourceNode;}),s=n+' '+o;if(s===on||!n&&!on)return;on=n?s:'';try{r.post(k,JSON.stringify({type:'sound',on:n,own:o}));}catch(e){}}"
                + "function add(x){if(live.indexOf(x)<0)live.push(x);tell();}"
                + "function del(x){var i=live.indexOf(x);if(i>=0)live.splice(i,1);tell();}"
                + "function hush(x){try{if(x.pause)x.pause();else x.stop();}catch(e){}}"
                + "function see(e){var x=e.target;if(!P||!(x instanceof HTMLMediaElement))return;"
                + "var z0=x.__urlappPz;if(e.type==='pause'||e.type==='playing')x.__urlappPz=0;" // 1.72 화면이 스스로 멈춘 것은 끊김이 아니다
                + "if(e.type==='pause'&&!z0&&!x.ended&&!q&&live.indexOf(x)>=0)try{r.post(k,JSON.stringify({type:'cut'}));}catch(z){}"
                + "if(e.type==='playing'||e.type==='volumechange'){if(x.paused||x.ended||x.muted)del(x);else if(q)hush(x);else add(x);}else del(x);}"
                + "if(P){var pz=P.pause;P.pause=function(){this.__urlappPz=1;return pz.apply(this,arguments);};}"
                + "var E=['playing','volumechange','pause','ended','error','emptied'];"
                + "E.forEach(function(t){document.addEventListener(t,see,true);});"
                + "if(P){var play=P.play;P.play=function(){if(q&&!this.muted)return Promise.reject(new DOMException('quiet','NotAllowedError'));"
                + "if(!this.isConnected&&!this.__urlappSeen){var x=this;Object.defineProperty(x,'__urlappSeen',{value:1});E.forEach(function(t){x.addEventListener(t,see);});}"
                + "return play.apply(this,arguments);};}"
                + "if(S){var start=S.start;S.start=function(){var x=this,v=start.apply(x,arguments);x.addEventListener('ended',function(){del(x);});if(q)hush(x);else add(x);return v;};}"
                + "Object.defineProperty(window,'__urlappSound',{value:function(v){q=!!v;if(q)live.slice().forEach(hush);}});})();";
    }

    static String quietJs(boolean quiet) {
        return "(function(){try{if(window.__urlappSound)window.__urlappSound(" + quiet + ");}catch(e){}})()";
    }

    /** 1.70 읽는 동안 폰 안에서 들은 말을 화면에 넘긴다 (끊는 말인지는 화면이 정한다). "true" = 화면이 읽기를 멈춤, "none" = 화면에 그 함수가 없음. */
    static String heardJs(String text) {
        String t = text.length() > 300 ? text.substring(text.length() - 300) : text;
        return "(function(){try{if(typeof window.coachHeard!=='function')return 'none';return window.coachHeard({text:" + quote(t) + "})===true?'true':'';}catch(e){return '';}})()";
    }

    /** 1.72 읽는 동안 듣고 있는지 화면에 알린다 (연락 창구 1bfb). why 가 비면 듣기 시작. 들은 말은 넣지 않는다. */
    static String earJs(String why) {
        return "(function(){try{if(typeof window.coachEar==='function')window.coachEar(" + (why.isEmpty() ? "{on:true}" : "{on:false,why:" + quote(why) + "}") + ");}catch(e){}})()";
    }

    // ---------- 1.59 말풍선이 부탁하는 '누르는 일' (mission) ----------

    /** 받아도 되는지: 빈 글 = 됨 · old = 말씀하신 지 오래됨 · money = 금융·결제·인증 앱 · bad = 이상함. userAt = 찰스님이 마지막으로 말씀하시거나 누르신 때 (0 = 이미 썼거나 없음). */
    static String mission(Msg m, long now, long userAt) {
        if (m == null || m.value.isEmpty() || !m.pkg.isEmpty() && !m.pkg.matches(PACKAGE)) return "bad";
        if (CoachPolicy.sensitive(m.pkg, m.app)) return "money";
        return userAt <= 0 || now < userAt || now - userAt > JUST_MS ? "old" : "";
    }

    /** 못 받은 까닭을 말풍선에 알리는 말 (연락 창구 d903). 화면에 그 함수가 없으면 아무 일도 없다. */
    static String missionJs(String no) {
        String r = no.equals("old") ? "late" : no.equals("money") ? "blocked_app" : no;
        return "(function(){try{if(typeof window.coachMission==='function')window.coachMission({ok:false,reason:" + quote(r) + "});}catch(e){}})()";
    }

    private static final String PACKAGE = "[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+";

    /** 화면이 보낸 알림. 모르는 것은 null. */
    static final class Msg {
        String type = "", value = "";
        boolean ok = true;
        String app = "", pkg = "";    // 1.58 url: 그 앱의 주소와 이름 (없을 수 있다)
        float height, grip;           // 1.58 size: 카드 높이 · 끌 수 있는 윗줄 (CSS px)
        boolean mini, on;             // 1.58 size: 접힘 · typing: 글 쓰는 중
        boolean own;                  // 1.70 sound: 소리 초점을 앱이 잡아 줘야 하는 소리 (웹 화면이 스스로 잡지 않는 것)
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
                case "mission": // 1.59 value = 할 일, app = 앱 이름, pkg = 앱
                    m.value = o.optString("goal", "").replaceAll("\\s+", " ").trim();
                    m.app = CoachPolicy.cut(o.optString("app_name", "").trim(), 60);
                    m.pkg = o.optString("package", "").trim();
                    return m.value.isEmpty() || m.value.length() > CoachPolicy.GOAL_MAX ? null : m; // 잘린 주소로 보내지 않게
                case "sound": // 1.59 소리가 나기 시작함·끝남 (soundJs)
                    m.own = o.optBoolean("own", false);
                case "typing":
                    m.on = o.optBoolean("on", false);
                    return m;
                case "state":
                    m.value = o.optString("value", "");
                    return m;
                case "done":
                    m.value = m.ok ? "" : o.optString("error", "");
                    return m;
                case "hushed": // 1.70 들은 말로 화면이 읽기를 멈춤
                    m.value = CoachPolicy.cut(o.optString("word", ""), 20);
                    return m;
                case "cut": // 1.70 읽던 소리가 중간에 멈춤 (soundJs)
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
