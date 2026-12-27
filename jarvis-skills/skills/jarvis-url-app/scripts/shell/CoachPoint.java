package app.jarvis.urlapp;

import java.util.Locale;

import org.json.JSONException;
import org.json.JSONObject;

/**
 * 손동작 포인터 (연락 창구 20261227-172353-server-667d). 손 찾기·누르기 판정은 자비스 화면(/hand)이 하고, 앱은 점을 그리고 눌러 드리기만 한다.
 * 여기는 안드로이드 없이 시험하는 판단만: 화면이 보낸 말 읽기, 눌러도 되는지, 넘기는 길, 말로 켜고 끄기.
 * 카메라 그림은 화면(WebView) 안에만 있고, 손 좌표는 어디에도 적지 않는다.
 */
final class CoachPoint {
    static final String PATH = "/hand?float=1";
    static final long LOST_MS = 125_000; // 손이 이만큼 안 보이면 앱도 끈다 (화면이 먼저 끄지만, 화면이 멈췄을 때를 위해)
    static final int WIDTH = 260, HEIGHT = 76; // dp

    private CoachPoint() {
    }

    /** 화면이 보낸 말 하나. */
    static final class Msg {
        String type = "", s = "", why = "";
        Object id; // 글 또는 정수 그대로 돌려준다
        boolean on;
        double x, y, dy;
    }

    /** 모르는 말·이상한 값은 null. 점은 화면 안으로 당기고, 누르기·넘기기는 화면 밖이면 버린다. */
    static Msg read(String json) {
        if (json == null || json.length() > 2000) return null;
        JSONObject o;
        try {
            o = new JSONObject(json);
        } catch (JSONException e) {
            return null;
        }
        Msg m = new Msg();
        m.type = o.optString("type", "");
        switch (m.type) {
            case "ready":
                m.on = o.optBoolean("ok", false);
                return m;
            case "hand":
                m.on = o.optBoolean("on", false);
                m.why = CoachPolicy.cut(o.optString("why", "").replaceAll("\\s+", " ").trim(), 80);
                return m;
            case "move":
                m.s = o.optString("s", "none");
                if (!m.s.matches("point|pinch|scroll|pause")) m.s = "none"; // none·block·모르는 것 = 점을 지운다
                if (m.s.equals("none")) return m;
                if (!at(m, o)) return null;
                m.x = clamp(m.x);
                m.y = clamp(m.y);
                return m;
            case "tap":
                Object id = o.opt("id");
                if (!(id instanceof Integer || id instanceof Long || id instanceof String && ((String) id).matches("[\\w.:-]{1,40}"))) return null;
                m.id = id;
                return at(m, o) && in(m.x) && in(m.y) ? m : null;
            case "scroll":
                m.dy = o.optDouble("dy", Double.NaN);
                return at(m, o) && in(m.x) && in(m.y) && !Double.isNaN(m.dy) && !Double.isInfinite(m.dy) && m.dy != 0 ? m : null;
            default:
                return null;
        }
    }

    private static boolean at(Msg m, JSONObject o) {
        m.x = o.optDouble("x", Double.NaN);
        m.y = o.optDouble("y", Double.NaN);
        return !Double.isNaN(m.x) && !Double.isNaN(m.y) && !Double.isInfinite(m.x) && !Double.isInfinite(m.y);
    }

    private static boolean in(double v) {
        return v >= 0 && v <= 1;
    }

    private static double clamp(double v) {
        return Math.max(0, Math.min(1, v));
    }

    static int px(double v, int size) {
        return Math.max(0, Math.min(size - 1, (int) Math.round(v * size)));
    }

    /** 넘기는 길 {x, 처음 y, 끝 y}. 뒤로 가기·알림줄·홈 손짓이 되지 않게 화면 끝에서 띄운다. 너무 짧으면 null. */
    static int[] swipe(double x, double y, double dy, int w, int h) {
        int side = Math.round(w * 0.12f), top = Math.round(h * 0.12f), bottom = h - top;
        int len = (int) Math.round(Math.min(0.6, Math.abs(dy)) * h);
        if (len < h * 0.02) return null;
        int px = Math.max(side, Math.min(w - side, px(x, w))), from = Math.max(top, Math.min(bottom, px(y, h))), to = dy < 0 ? from - len : from + len;
        if (to < top) { // 갈 길이 모자라면 처음 자리를 옮긴다 (길이는 그대로)
            from += top - to;
            to = top;
        }
        if (to > bottom) {
            from -= to - bottom;
            to = bottom;
        }
        return new int[]{px, Math.max(top, Math.min(bottom, from)), to};
    }

    /** 카메라까지 멈출 화면이면 화면에 보일 이름, 아니면 "". password = 비밀번호 칸이 보임. */
    static String block(String pkg, String label, boolean password) {
        if (CoachPolicy.sensitive(pkg, label)) return "금융·인증 앱";
        if (password) return "비밀번호 칸";
        return "";
    }

    /** 시스템의 허락·설치 창: 손동작으로는 누르지 않는다. */
    static boolean system(String pkg) {
        String p = pkg == null ? "" : pkg.toLowerCase(Locale.ROOT);
        return p.contains("permissioncontroller") || p.contains("packageinstaller");
    }

    /** 바로 누르지 않고 [승인] 카드로 여쭐 단추인지. 메신저에서 이름 없는 단추는 보내기일 수 있어 여쭌다. */
    static boolean ask(String pkg, String label, String own, String all) {
        CoachPolicy.Action a = new CoachPolicy.Action();
        a.type = "click";
        a.targetText = own == null ? "" : own;
        if (CoachPolicy.needsConfirm(a, all, "")) return true;
        if (!CoachPolicy.messenger(pkg, label)) return CoachBook.pay(a.targetText);
        return (all == null || all.trim().isEmpty()) || CoachPolicy.leave(a.targetText, all);
    }

    /** 화면에 돌려줄 단추 이름: 짧게, 메신저의 글(대화 내용일 수 있음)은 돌려주지 않는다. */
    static String name(String pkg, String label, String own) {
        if (CoachPolicy.messenger(pkg, label)) return "";
        return CoachPolicy.cut(own == null ? "" : own.replaceAll("\\s+", " ").trim(), 40);
    }

    // ---------- 앱 → 화면 ----------

    static String call(String fn, String args) {
        return "(function(){try{if(typeof window." + fn + "==='function')window." + fn + "(" + args + ");}catch(e){}})()";
    }

    static String blockJs(String why) {
        return call("handBlock", why.isEmpty() ? "false" : "true," + CoachJarvis.quote(why));
    }

    static String resultJs(Object id, boolean ok, String label, String why) {
        JSONObject o = new JSONObject();
        try {
            o.put("id", id).put("ok", ok).put("label", label).put("why", why);
        } catch (JSONException ignored) {
            // 글과 참·거짓만
        }
        return call("handResult", o.toString().replace("\u2028", "\\u2028").replace("\u2029", "\\u2029"));
    }

    // ---------- 말로 ----------

    /** "손동작 켜 줘" = 1, "손동작 꺼 줘" = -1, 다른 말 = 0. 그 말뿐일 때만. */
    static int said(String text) {
        String t = text == null ? "" : text.replaceAll("[\\s.!?,~]+", "");
        String who = "^(자비스야?)?(손동작|핸드)(포인터|모드|기능)?(을|를|좀)?";
        if (t.matches(who + "(켜|시작해|시작)(줘|줘요|주세요|봐|줄래)?$")) return 1;
        if (t.matches(who + "(꺼|끄기|그만|중지|멈춰|종료해?|끝내)(줘|줘요|주세요|줄래)?$")) return -1;
        return 0;
    }
}
