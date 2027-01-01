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
    static final long TOUCH_MS = 1_000; // 손가락이 닿고 이만큼은 홈·뒤로·최근 앱을 하지 않는다 (연락 창구 9b8c)
    static final long LATE_MS = 4_000; // 폰이 버벅여 이만큼 밀린 홈·뒤로·최근 앱은 버린다 (다시 하신 것과 겹쳐 두 번 되지 않게)
    static final int NEAR = 24; // dp: 빗나간 누르기를 가까운 단추로 맞춰 드리는 거리 (연락 창구 2238)

    private CoachPoint() {
    }

    /** 화면이 보낸 말 하나. */
    static final class Msg {
        String type = "", s = "", why = "", name = ""; // name = 할 일 (key: home·back·recents)
        long cameAt; // 앱에 온 때 (0 = 모름)
        Object id; // 글 또는 정수 그대로 돌려준다
        boolean on;
        double x, y, dy;
        int dx; // side: 손가락으로 민 쪽 (-1 왼쪽 = 다음 화면, 1 오른쪽 = 앞 화면)
    }

    /** 1.64 말씀을 시작하신(✨ 를 누르신) 순간의 점 자리 (화면 픽셀). 이것 하나만 자비스에 보낸다 (연락 창구 7a36). */
    static final class Aim {
        int x, y;
        String pkg = "";

        JSONObject json() throws JSONException {
            return new JSONObject().put("x", x).put("y", y);
        }
    }

    /** 알려진 홈 화면 앱. 앱 목록이 가려져(안드로이드 11+) 폰에 물으면 설정 앱(예비 홈 화면이 들어 있음)이라고 답할 때가 있어 이름으로 본다. */
    static boolean launcher(String pkg) {
        return pkg != null && pkg.matches("com\\.sec\\.android\\.app\\.launcher|com\\.android\\.launcher3?|com\\.google\\.android\\.apps\\.nexuslauncher|com\\.teslacoilsw\\.launcher|com\\.microsoft\\.launcher");
    }

    /** 가리키는 말이 있는지 ("이거 얼마야?"). PC 의 phone_point.py 와 같은 말들. */
    static boolean points(String said) {
        return POINTS.matcher(said == null ? "" : said).find();
    }

    private static final java.util.regex.Pattern POINTS = java.util.regex.Pattern.compile("(?:^|[\\s,])(?:이거|이것|이걸|이건|이게|요거|요건|요게|저거|저것|저걸|저건|저게|그거|얘|이\\s*(?:상품|제품|물건|사진|그림|가게|식당|단추|버튼|책|사람|글자|말|단어|집|곳|숫자|금액|메뉴|노래))");

    /** 1.64 점이 지나온 자리 (폰 안에서 4초만). 손가락으로 단추를 누르시면 점이 잠깐 물러나므로, 누르시기 직전 자리를 알려면 있어야 한다. */
    static final class Trail {
        private static final long KEEP = 4_000, STILL = 250;
        private final java.util.ArrayDeque<double[]> q = new java.util.ArrayDeque<>(); // {때, x, y, 보임}

        synchronized void add(long t, double x, double y, boolean seen) {
            q.addLast(new double[]{t, x, y, seen ? 1 : 0});
            while (q.size() > 1 && t - q.peekFirst()[0] > KEEP) q.removeFirst();
        }

        synchronized void clear() {
            q.clear();
        }

        /** 지금 보이는 점, 없으면 null. */
        synchronized double[] now(long t) {
            double[] e = q.peekLast();
            return e == null || e[3] == 0 || t - e[0] > KEEP ? null : new double[]{e[1], e[2]};
        }

        /** 그때 한곳에 멈춰 보이던 점. 지나가던 손(화면을 만지러 오는 손)이면 null. */
        synchronized double[] still(long t) {
            double[] at = null;
            for (double[] e : q) if (e[0] < t || e[0] == t && e[3] != 0) at = e; // 누르신 바로 그때 물러난 것은 빼고
            if (at == null || at[3] == 0 || t - at[0] > KEEP) return null;
            for (double[] e : q) if (e[0] < t && e[0] >= t - STILL && (e[3] == 0 || Math.abs(e[1] - at[1]) > 0.05 || Math.abs(e[2] - at[2]) > 0.04)) return null;
            return new double[]{at[1], at[2]};
        }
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
                return id(m, o) && at(m, o) && in(m.x) && in(m.y) ? m : null;
            case "key": // 1.62 손바닥을 펴고 쓱: 홈·뒤로·최근 앱
                m.name = o.optString("name", "");
                return id(m, o) && !key(m.name).isEmpty() ? m : null;
            case "snap": // 1.69 손가락 튕기기: 한 번 = 시키기, 두 번 = 자비스에게 묻기
                m.name = o.optString("name", "");
                return id(m, o) && !snap(m.name).isEmpty() ? m : null;
            case "side": // 1.64 집은 채 옆으로: 옆 화면
                m.dx = o.opt("dx") instanceof Number ? o.optInt("dx", 0) : 0;
                return id(m, o) && at(m, o) && in(m.x) && in(m.y) && Math.abs(m.dx) == 1 ? m : null;
            case "scroll":
                m.dy = o.optDouble("dy", Double.NaN);
                return at(m, o) && in(m.x) && in(m.y) && !Double.isNaN(m.dy) && !Double.isInfinite(m.dy) && m.dy != 0 ? m : null;
            default:
                return null;
        }
    }

    private static boolean id(Msg m, JSONObject o) {
        m.id = o.opt("id");
        return m.id instanceof Integer || m.id instanceof Long || m.id instanceof String && ((String) m.id).matches("[\\w.:-]{1,40}");
    }

    /** 점 옆에 보이고 화면에 돌려줄 이름. 모르는 것은 "". */
    static String key(String name) {
        return "home".equals(name) ? "홈" : "back".equals(name) ? "뒤로" : "recents".equals(name) ? "최근 앱" : "";
    }

    static String snap(String name) {
        return "order".equals(name) ? "시키기" : "ask".equals(name) ? "자비스에게 묻기" : "";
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

    static String side(int dx) {
        return dx < 0 ? "다음 화면" : "앞 화면";
    }

    /**
     * 홈 화면을 옆으로 미는 길 {처음 x, 끝 x, y}. 뒤로 가기 손짓이 되지 않게 양 끝에서, 알림줄·홈 손짓이 되지 않게 위아래 끝에서 띄운다.
     * mine = 비켜 갈 제 창들 (왼쪽·위·오른쪽·아래). 비킬 자리가 없으면 null.
     */
    static int[] flick(double y, int dx, int w, int h, java.util.List<int[]> mine) {
        int a = Math.round(w * 0.22f), b = w - a, top = Math.round(h * 0.15f), bottom = Math.round(h * 0.80f), gap = Math.round(h * 0.02f);
        int at = Math.max(top, Math.min(bottom, px(y, h))), best = -1;
        java.util.List<Integer> tries = new java.util.ArrayList<>();
        tries.add(at);
        for (int[] r : mine) {
            tries.add(r[1] - gap);
            tries.add(r[3] + gap);
        }
        for (int t : tries) {
            boolean ok = t >= top && t <= bottom;
            for (int[] r : mine) ok &= t < r[1] - gap / 2 || t > r[3] + gap / 2 || b < r[0] || a > r[2];
            if (ok && (best < 0 || Math.abs(t - at) < Math.abs(best - at))) best = t;
        }
        return best < 0 ? null : dx < 0 ? new int[]{b, a, best} : new int[]{a, b, best};
    }

    /** 이만큼 띄워서 화면을 훑는다: 훑는 일이 폰을 붙잡는 시간이 열에 하나쯤을 넘지 않게 (연락 창구 655a). took = 앞에 훑은 시간. */
    static long rest(long took) {
        return Math.max(400, Math.min(3_000, took * 8));
    }

    /** 그 자리에서 네모(왼쪽·위·오른쪽·아래) 안의 가장 가까운 자리 {x, y}. 가장자리에서는 inset 만큼 안쪽 (작은 네모면 한가운데까지만). */
    static int[] inside(int x, int y, int l, int t, int r, int b, int inset) {
        int dx = Math.min(inset, (r - l - 1) / 2), dy = Math.min(inset, (b - t - 1) / 2);
        return new int[]{Math.max(l + dx, Math.min(r - 1 - dx, x)), Math.max(t + dy, Math.min(b - 1 - dy, y))};
    }

    /** 그 자리에서 네모까지의 거리 (안이면 0). */
    static double far(int x, int y, int l, int t, int r, int b) {
        return Math.hypot(Math.max(0, Math.max(l - x, x - (r - 1))), Math.max(0, Math.max(t - y, y - (b - 1))));
    }

    /** 단추로 알리지 않아도 손가락을 받는 그림판(지도·영상·게임)과 막대: 여기서는 옆 단추로 맞추지 않는다. */
    static boolean canvas(String cls) {
        String c = cls == null ? "" : cls;
        return c.endsWith("SurfaceView") || c.endsWith("TextureView") || c.endsWith("SeekBar") || c.endsWith("MapView");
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

    /** 서버 /command 의 답이 {"kind":"hand_pointer","on":true|false} 이면 1 / -1, 아니면 0 (on 은 참·거짓일 때만). */
    static int asked(JSONObject body) {
        if (body == null) return 0;
        JSONObject c = body.optJSONObject("command");
        if (c != null && body.has("matched") && !body.optBoolean("matched", false)) return 0;
        if (c == null) c = body;
        Object on = c.opt("on");
        return !"hand_pointer".equals(c.optString("kind", "")) || !(on instanceof Boolean) ? 0 : (Boolean) on ? 1 : -1;
    }

    /** "손동작 켜 줘" = 1, "손동작 꺼 줘" = -1, 다른 말 = 0. 그 말뿐일 때만. */
    static int said(String text) {
        String t = text == null ? "" : text.replaceAll("[\\s.!?,~]+", "");
        String who = "^(자비스야?)?(손동작|핸드)(포인터|모드|기능)?(을|를|좀)?";
        if (t.matches(who + "(켜|시작해|시작)(줘|줘요|주세요|봐|줄래)?$")) return 1;
        if (t.matches(who + "(꺼|끄기|그만|중지|멈춰|종료해?|끝내)(줘|줘요|주세요|줄래)?$")) return -1;
        return 0;
    }
}
