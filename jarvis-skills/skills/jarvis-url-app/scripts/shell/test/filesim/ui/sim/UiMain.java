package sim;

import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.*;
import android.widget.*;
import org.json.*;

import java.lang.reflect.*;
import java.util.*;

/**
 * 말풍선·중요 카톡 카드·제안을 CoachService 코드 그대로 (1.35 "화면 보고 제안하는 것도 좀 더 센스 있게, 카톡 알림도 중요한 메시지면 바로바로").
 * 화면 부품은 흉내(ui/android)라 모양은 못 보지만, 언제 뜨고 무엇이 덮고 무엇이 남는지는 볼 수 있다.
 */
public class UiMain {
    static int ok, bad;
    static Object svc;
    static Class<?> cs;

    static void check(String what, boolean y, Object detail) {
        if (y) ok++;
        else {
            bad++;
            System.out.println("  [실패] " + what + " — " + detail);
        }
    }

    static Field f(String n) throws Exception {
        Field x = cs.getDeclaredField(n);
        x.setAccessible(true);
        return x;
    }

    static Object get(String n) throws Exception {
        return f(n).get(svc);
    }

    static void set(String n, Object v) throws Exception {
        f(n).set(svc, v);
    }

    static Object call(String n, Object... a) throws Exception {
        for (Method m : cs.getDeclaredMethods()) if (m.getName().equals(n) && m.getParameterCount() == a.length) {
            boolean fit = true;
            for (int i = 0; i < a.length; i++) fit &= a[i] == null || m.getParameterTypes()[i].isPrimitive() || m.getParameterTypes()[i].isInstance(a[i]);
            if (!fit) continue;
            m.setAccessible(true);
            return m.invoke(svc, a);
        }
        throw new NoSuchMethodException(n);
    }

    /** 앞에 있는 앱: 패키지와 글들. */
    static class Screen implements Phone {
        final String pkg;
        final String[] texts;

        Screen(String p, String... t) {
            pkg = p;
            texts = t;
        }

        public AccessibilityNodeInfo root() {
            AccessibilityNodeInfo r = new AccessibilityNodeInfo();
            r.pkg = pkg;
            r.b.set(0, 0, 1080, 2340);
            int y = 100;
            for (String t : texts) {
                AccessibilityNodeInfo n = new AccessibilityNodeInfo();
                n.pkg = pkg;
                n.text = t.replace("*", "");
                n.click = t.startsWith("*");
                n.b.set(40, y, 1040, y + 80);
                y += 100;
                r.add(n);
            }
            return r;
        }

        public List<AccessibilityWindowInfo> windows() {
            return new ArrayList<>();
        }

        public boolean global(int a) {
            return true;
        }

        public void finger(float a, float b, float c, float d, long ms) {
            try {
                touch(a, b, System.currentTimeMillis() - ms, false);
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        }
    }

    // ---- 1.41 창마다 '손짓이 지나가게'가 조금 늦게 먹는 것까지 (진짜 폰은 창 속성이 다음 화면 그리기 때 바뀐다)

    static final List<Object[]> flags = Collections.synchronizedList(new ArrayList<>()); // 창, 속성, 언제
    static long lag = 40; // 창 속성이 먹기까지
    static int app, backs; // 앞에 있는 앱이 받은 손짓, 손짓 중에 '다시 눌리게'가 끼어들 뻔한 것

    static boolean takes(View v, long t) {
        boolean y = true;
        synchronized (flags) {
            for (Object[] x : flags) if (x[0] == v && (long) x[2] <= t - lag) y = ((int) x[1] & 16) == 0;
        }
        return y;
    }

    static boolean in(View v, float x, float y) {
        return x >= v.at[0] && y >= v.at[1] && x < v.at[0] + v.at[2] && y < v.at[1] + v.at[3];
    }

    static View deepest(View v, float x, float y) {
        if (v.getVisibility() != View.VISIBLE) return null;
        if (v instanceof ViewGroup) for (View k : ((ViewGroup) v).kids) {
            View d = deepest(k, x, y);
            if (d != null) return d;
        }
        return in(v, x, y) ? v : null;
    }

    /** t 에 (x,y) 를 누른 손가락 — 코치의 창이 받는지, 뒤의 앱이 받는지. */
    static void touch(float x, float y, long t, boolean person) throws Exception {
        for (Object[] k : Ui.later) if ((long) k[1] <= 200 && !person) backs++;
        for (String n : new String[]{"noteBar", "balloon", "face"}) {
            View w = (View) get(n);
            if (w == null || w.getParent() == null || !in(w, x, y) || !takes(w, t)) continue;
            View d = deepest(w, x, y);
            android.view.MotionEvent down = new android.view.MotionEvent(0, x, y), up = new android.view.MotionEvent(1, x, y);
            for (View v : d == w ? new View[]{w} : new View[]{d, w}) {
                if (v.touch != null && v.touch.onTouch(v, down)) {
                    v.touch.onTouch(v, up);
                    return;
                }
                if (v.click != null) {
                    if (v.touch != null) v.touch.onTouch(v, up);
                    v.click.onClick(v);
                    return;
                }
            }
            return;
        }
        app++;
        lastX = x;
    }

    static float lastX;

    static View find(View v, String label) {
        if (v instanceof TextView && String.valueOf(((TextView) v).getText()).contains(label)) return v;
        if (v instanceof ViewGroup) for (View k : ((ViewGroup) v).kids) {
            View d = find(k, label);
            if (d != null) return d;
        }
        return null;
    }

    static boolean up(String n) throws Exception {
        View v = (View) get(n);
        return v != null && v.getParent() != null;
    }

    static String text(String n) throws Exception {
        Object t = get(n);
        return t == null ? "" : String.valueOf(((TextView) t).getText());
    }

    /** 화면에 보이는 단추를 누른다. */
    static boolean press(String box, String label) throws Exception {
        return press((View) get(box), label);
    }

    static boolean press(View v, String label) {
        if (v == null || v.getVisibility() != View.VISIBLE) return false;
        if (v instanceof TextView && String.valueOf(((TextView) v).getText()).contains(label) && v.click != null) {
            v.click.onClick(v);
            return true;
        }
        if (v instanceof ViewGroup) for (View k : new ArrayList<>(((ViewGroup) v).kids)) if (press(k, label)) return true;
        return false;
    }

    static boolean sees(String box, String label) throws Exception {
        return sees((View) get(box), label);
    }

    static boolean sees(View v, String label) {
        if (v == null || v.getVisibility() != View.VISIBLE) return false;
        if (v instanceof TextView && String.valueOf(((TextView) v).getText()).contains(label)) return true;
        if (v instanceof ViewGroup) for (View k : ((ViewGroup) v).kids) if (sees(k, label)) return true;
        return false;
    }

    static int seq;

    /** 손가락으로 얼굴을 한 번: 떼고 나서 바로 무엇이 보이는지까지 (기다림 없이). */
    static void face(long gap) throws Exception {
        View v = (View) get("face");
        if (gap > 0) Thread.sleep(gap);
        if (v.touch == null) { // 진짜 얼굴에 붙는 것 그대로
            Constructor<?> c = Class.forName(cs.getName() + "$FaceTouch").getDeclaredConstructor(cs);
            c.setAccessible(true);
            v.touch = (View.OnTouchListener) c.newInstance(svc);
        }
        v.touch.onTouch(v, new android.view.MotionEvent(0, 5000, 5000));
        v.touch.onTouch(v, new android.view.MotionEvent(1, 5000, 5000));
    }

    static String openedNow() {
        String s = "";
        for (Object i : Ui.opened) s += String.valueOf(i) + ";";
        return s;
    }

    /** 1.56 자비스에게 묻기: 새 단추·두 번 누르기, 그리고 한 번 누르기·길게 누르기·시키기가 전과 같은지. */
    static void jarvis(android.content.SharedPreferences p, List<JSONObject> got) throws Exception {
        System.out.println("자비스에게 묻기 (1.56)");
        class Memo extends Screen { // 코치가 여는 창을 적어 둔다
            Memo(String pkg, String... x) {
                super(pkg, x);
            }

            public void open(android.content.Intent i) {
                Ui.opened.add(i.action);
            }
        }
        Phone memo = new Memo("com.example.memo", "회의 메모", "내용");
        p.edit().putString("jarvis_bubble", "").apply();
        clean();
        screen(memo, "com.example.memo");
        face(400);
        check("서버에 답 화면이 없으면 새 단추 없음, 말풍선은 전처럼", up("balloon") && !sees("balloon", "자비스에게 묻기") && sees("balloon", "🎙 시키기") && sees("balloon", "지금 봐줘") && sees("balloon", "듣기"), text("bTitle"));
        face(50);
        check("그때 빠르게 두 번은 전처럼 열렸다 닫힘", !up("balloon") && Ui.opened.isEmpty(), openedNow());

        call("jarvisSeen", svc, new JSONObject("{\"ok\":true,\"jarvis_bubble\":\"/coach\"}"));
        clean();
        long t0 = System.nanoTime();
        face(400);
        long ms = (System.nanoTime() - t0) / 1000000 - 400;
        check("한 번 누르기: 손을 떼자마자 말풍선 (기다림 없음)", up("balloon") && Ui.opened.isEmpty() && ms < 200, ms + "ms");
        check("새 단추가 보이고 시키기도 그대로", sees("balloon", "🗣 자비스에게 묻기") && sees("balloon", "🎙 시키기"), "");
        face(500);
        check("천천히 두 번(0.5초)은 전처럼 닫힘", !up("balloon") && Ui.opened.isEmpty(), openedNow());

        clean();
        face(400);
        face(80);
        check("빠르게 두 번: 말풍선은 사라지고 묻기 창", !up("balloon") && Ui.opened.size() == 1 && openedNow().contains("CoachJarvisActivity"), openedNow());
        face(80);
        check("바로 이어진 세 번째는 한 번 누르기", Ui.opened.size() == 1 && up("balloon"), openedNow());

        clean();
        face(400);
        press("balloon", "🗣 자비스에게 묻기");
        check("새 단추 → 묻기 창, 말풍선은 사라짐", Ui.opened.size() == 1 && openedNow().contains("CoachJarvisActivity") && !up("balloon"), openedNow());
        clean();
        face(400);
        press("balloon", "🎙 시키기");
        check("시키기는 전과 같은 창", Ui.opened.size() == 1 && openedNow().contains("CoachAskActivity"), openedNow());

        for (String bank : new String[]{"com.kbstar.kbbank", "viva.republica.toss"}) {
            clean();
            got.clear();
            screen(new Memo(bank, "이체", "*확인"), bank);
            face(400);
            face(80);
            check("금융 앱 위: 두 번 눌러도 안 열리고 까닭을 말함 " + bank, Ui.opened.isEmpty() && up("balloon") && text("bText").contains("금융"), openedNow() + text("bText"));
            press("balloon", "🗣 자비스에게 묻기");
            check("금융 앱 위: 새 단추도 " + bank, Ui.opened.isEmpty() && got.isEmpty(), openedNow() + got.size());
        }
        clean();
        screen(memo, "com.example.memo");
        set("planRunning", true);
        face(400);
        face(80);
        check("시킨 일을 하는 중에는 전처럼 (멈추기 말풍선, 창 안 뜸)", Ui.opened.isEmpty() && up("balloon") && sees("balloon", "멈추기") && !sees("balloon", "🗣 자비스에게"), openedNow() + up("balloon") + text("bTitle") + "/" + text("bText"));
        set("planRunning", false);
        clean();
        face(400);
        check("보통 말풍선 말고는 새 단추 없음 (승인·막힘 카드)", up("balloon"), "");
        call("showBalloon", "offer");
        check("막힘 카드에는 새 단추 없음", !sees("balloon", "자비스에게 묻기"), "");

        clean();
        got.clear();
        set("talk", true);
        set("instance", svc);
        call("openJarvis", "시험");
        set("instance", null);
        check("앞 일의 이어 듣기가 겹치지 않음 · 화면은 보내지 않음", !(boolean) get("talk") && got.isEmpty(), got.size());

        clean();
        View v = (View) get("face");
        Thread.sleep(400);
        v.touch.onTouch(v, new android.view.MotionEvent(0, 5000, 5000));
        boolean armed = false;
        for (Object[] k : Ui.later) armed |= (long) k[1] == 800;
        v.touch.onTouch(v, new android.view.MotionEvent(1, 5000, 5000));
        boolean still = false;
        for (Object[] k : Ui.later) still |= (long) k[1] == 800;
        check("길게 누르기는 전처럼 0.8초", armed && !still, armed + "," + still);
        face(80);
        Thread.sleep(320);
        clean();
        face(0);
        v.touch.onTouch(v, new android.view.MotionEvent(0, 5000, 5000));
        v.touch.onTouch(v, new android.view.MotionEvent(2, 5600, 5600));
        v.touch.onTouch(v, new android.view.MotionEvent(1, 5600, 5600));
        check("누르고 바로 끌면 옮기기 (묻기 아님)", Ui.opened.isEmpty(), openedNow());

        // 두 번 누르기의 첫 누르기가 제안을 닫아도 '싫어서 닫음'으로 세지 않는다
        clean();
        Thread.sleep(400);
        p.edit().putString("idea_stats", "").apply();
        face(0);
        set("tipUp", true);
        set("tipKind", "tip:com.example.memo");
        Thread.sleep(400);
        face(0);
        String one = p.getString("idea_stats", "");
        clean();
        p.edit().putString("idea_stats", "").apply();
        Thread.sleep(400);
        face(0);
        set("tipUp", true);
        set("tipKind", "tip:com.example.memo");
        Thread.sleep(400);
        face(0);
        face(80);
        check("한 번 눌러 닫으면 전처럼 세고, 두 번 누르기면 세지 않음", one.contains("memo") && p.getString("idea_stats", "").isEmpty() && Ui.opened.size() == 1, one + " / " + p.getString("idea_stats", ""));
        call("jarvisSeen", svc, new JSONObject("{\"ok\":true}"));
        clean();
        Thread.sleep(400);
        face(0);
        check("서버가 끄면 새 단추도 사라짐", !sees("balloon", "자비스에게 묻기") && p.getString("jarvis_bubble", "x").isEmpty(), "");
        clean();
    }

    static void kakao(String who, String room, String text) throws Exception {
        android.app.Notification n = new android.app.Notification();
        n.extras.putCharSequence("android.title", who);
        n.extras.putCharSequence("android.text", text);
        if (!room.isEmpty()) n.extras.putCharSequence("android.subText", room);
        n.contentIntent = new android.app.PendingIntent(who + (room.isEmpty() ? "" : "@" + room) + "#" + ++seq);
        call("onAccessibilityEvent", new AccessibilityEvent(64, "com.kakao.talk", n));
    }

    static void screen(Phone p, String pkg) throws Exception {
        Phone.NOW[0] = p;
        call("onAccessibilityEvent", new AccessibilityEvent(32, pkg, null));
    }

    static void clean() throws Exception {
        call("clearNotes");
        call("hideBalloon");
        Ui.later.clear();
        Ui.opened.clear();
        Ui.held.clear();
        Ui.buzz = 0;
        set("ideaAt", 0L);
        set("lastSig", "");
        set("taskEndAt", 0L);
        set("lastTip", null);
        set("planRunning", false);
        set("analyzing", false);
    }

    /** 승인 카드를 띄우고 찰스님이 누를 때까지 기다리는 일 (시킨 일을 하는 줄에서). */
    static Thread card(Object[] out) throws Exception {
        Thread t = new Thread(() -> {
            try {
                out[0] = call("confirm", "🍽 이대로 예약할까요?", false);
            } catch (Exception e) {
                out[0] = e;
            }
        });
        t.start();
        for (int i = 0; i < 100 && (get("confirmQ") == null || !sees("balloon", "실행 허용")); i++) Thread.sleep(10);
        return t;
    }

    /** 1.41 (기록 20:06:12: 승인받고 첫 약관을 누르는 순간 '■ 멈췄어요') 제 손짓이 제 단추를 누르지 않게, 승인을 두 번 눌러도 멈추지 않게. */
    static void hands(Phone memo) throws Exception {
        System.out.println("코치의 손짓과 코치의 단추 (1.41)");
        screen(memo, "com.example.memo");
        clean();
        View face = (View) get("face");
        face.at = new int[]{900, 1800, 150, 150};
        set("planRunning", true);
        set("planStop", false);
        call("showRunning", "🍽 약관 동의");
        View balloon = (View) get("balloon"), stop = find(balloon, "멈추기"), yes = find(balloon, "실행 허용");
        balloon.at = new int[]{300, 1200, 700, 560};
        stop.at = new int[]{320, 1620, 320, 90};
        yes.at = new int[]{320, 1620, 320, 90}; // 승인 단추가 있던 바로 그 자리에 ■ 멈추기
        Thread.sleep(100);

        app = 0;
        Object r = call("tap", 470, 1660);
        check("말풍선 뒤의 약관을 눌러도 ■ 멈추기가 눌리지 않음", !(boolean) get("planStop") && app == 1 && (boolean) r, get("planStop") + " 앱 " + app);
        set("planStop", false);
        backs = 0;
        call("tap", 470, 1660);
        call("tap", 470, 1660);
        check("이어서 누를 때 '다시 눌리게'가 끼어들지 않음", backs == 0 && !(boolean) get("planStop"), backs);
        Ui.pass(300);
        Thread.sleep(400);
        set("planStop", false);
        app = 0;
        lag = 260; // 폰이 바빠 창 속성이 아주 늦게 먹음
        call("tap", 470, 1660);
        check("늦게 먹어 제 단추에 닿으면: 모른 척하고 다시 눌러 앱에 닿음", !(boolean) get("planStop") && app == 1, get("planStop") + " 앱 " + app);
        lag = 40;
        Ui.pass(300);
        Thread.sleep(300);
        set("planStop", false);
        call("showRunning", "🍽 약관 동의");
        Thread.sleep(60);
        long t0 = System.currentTimeMillis();
        call("tap", 100, 400);
        check("말풍선과 떨어진 곳은 기다리지 않고 바로", System.currentTimeMillis() - t0 < 130, System.currentTimeMillis() - t0);
        Ui.pass(300);
        Thread.sleep(300);
        set("planStop", false);
        app = 0;
        call("longTap", 970, 1870, 200L);
        check("제 얼굴을 눌러 버리지도 않음", app == 1, app);
        Ui.pass(300);
        Thread.sleep(300);
        app = 0;
        lastX = -1;
        call("dragList", true, 0.5f, 100, false, 0);
        float usual = lastX;
        balloon.at = new int[]{(int) usual - 250, 200, 600, 2000}; // 늘 미는 자리를 말풍선이 가림
        call("dragList", true, 0.5f, 100, false, 0);
        check("목록은 말풍선에 안 가린 자리로 밀기", app == 2 && usual > 0 && (lastX < usual - 250 || lastX > usual + 350), app + " " + usual + " → " + lastX);
        balloon.at = new int[]{300, 1200, 700, 560};
        Thread hand = new Thread(() -> {
            try {
                call("longTap", 100, 400, 400L);
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
        hand.start();
        Thread.sleep(200);
        touch(470, 1660, System.currentTimeMillis(), true);
        check("다른 곳에 손짓하는 동안에도 찰스님이 ■ 멈추기를 누르면 바로 멈춤", (boolean) get("planStop"), "");
        hand.join();

        for (int gap : new int[]{0, 250, 800}) {
            set("planStop", false);
            Object[] out = {null};
            Thread t = card(out);
            Thread.sleep(600);
            press("balloon", "실행 허용");
            t.join(2000);
            Thread.sleep(gap);
            boolean hit = press("balloon", "멈추기");
            if (gap < 700) check("승인을 두 번 눌러도(" + gap + "ms 뒤 같은 자리) 멈추지 않음", hit && Boolean.TRUE.equals(out[0]) && !(boolean) get("planStop"), out[0] + " " + get("planStop"));
            else check("승인하고 조금 뒤에 누른 ■ 멈추기는 그대로 멈춤", hit && (boolean) get("planStop"), get("planStop"));
        }
        set("planStop", false);
        Object[] out = {null};
        Thread t = card(out);
        press("balloon", "실행 허용"); // ■ 멈추기를 누르려는 순간 카드가 떠서 승인이 눌림
        Thread.sleep(100);
        check("카드가 뜨자마자 눌린 승인은 승인이 아님", out[0] == null, out[0]);
        Thread.sleep(500);
        press("balloon", "실행 허용");
        t.join(2000);
        check("보고 나서 누르면 승인", Boolean.TRUE.equals(out[0]), out[0]);
        out[0] = null;
        t = card(out);
        press("balloon", "취소");
        t.join(2000);
        check("취소는 뜨자마자 눌러도 취소", Boolean.FALSE.equals(out[0]), out[0]);
        face.at = new int[4];
        balloon.at = new int[4];
        set("planStop", false);
        clean();
    }

    static Object res(String title, String tip, String action) throws Exception {
        Class<?> rc = Class.forName("app.jarvis.urlapp.CoachApi$Res");
        Constructor<?> c = rc.getDeclaredConstructor();
        c.setAccessible(true);
        Object r = c.newInstance();
        Field code = rc.getDeclaredField("code"), body = rc.getDeclaredField("body");
        code.setAccessible(true);
        body.setAccessible(true);
        code.set(r, 200);
        body.set(r, new JSONObject().put("state", "tip").put("tip", new JSONObject().put("title", title).put("tip", tip).put("action", action)));
        return r;
    }

    public static void main(String[] a) {
        try {
            run();
        } catch (Throwable e) { // 다른 줄이 남아 있어도 끝나게
            e.printStackTrace();
            System.exit(2);
        }
    }

    static void run() throws Exception {
        cs = Class.forName("app.jarvis.urlapp.CoachService");
        Constructor<?> c = cs.getDeclaredConstructor();
        c.setAccessible(true);
        svc = c.newInstance();
        android.content.Context ctx = (android.content.Context) svc;
        android.content.SharedPreferences p = ctx.getSharedPreferences("coach", 0);
        p.edit().putBoolean("on", true).putBoolean("auto", true).putBoolean("kakao_alert", true).putLong("snooze_until", 0L).apply();
        Map<String, String> ap = android.content.pm.PackageManager.APPS;
        ap.put("com.kakao.talk", "카카오톡");
        ap.put("com.sec.android.app.myfiles", "내 파일");
        ap.put("com.google.android.youtube", "유튜브");
        ap.put("com.coupang.mobile", "쿠팡");
        ap.put("com.example.memo", "메모");
        set("wm", java.lang.reflect.Proxy.newProxyInstance(UiMain.class.getClassLoader(), new Class[]{android.view.WindowManager.class}, (o, m, x) -> {
            if (m.getName().equals("addView")) ((View) x[0]).parent = "창";
            if (m.getName().equals("removeView")) ((View) x[0]).parent = null;
            else if (x != null && x.length == 2) flags.add(new Object[]{x[0], ((android.view.WindowManager.LayoutParams) x[1]).flags, System.currentTimeMillis()});
            return null;
        }));
        FrameLayout face = new FrameLayout(ctx);
        face.parent = "창";
        set("face", face);
        set("ring", new android.graphics.drawable.GradientDrawable());
        set("badge", new TextView(ctx));
        android.view.WindowManager.LayoutParams lp = new android.view.WindowManager.LayoutParams(100, 100, 2032, 0, -3);
        lp.y = 1800;
        set("faceLp", lp);
        Field cfg = Class.forName("app.jarvis.urlapp.CoachApi").getDeclaredField("cfgCache");
        cfg.setAccessible(true);
        cfg.set(null, new JSONObject().put("_origin", "http://127.0.0.1:9")); // PC 없음
        android.os.Handler plan = new android.os.Handler();
        set("plan", plan);
        Ui.hold = plan; // 시킨 일은 하지 않고 무엇을 맡겼는지만 본다
        call("watchUnlock");
        Phone memo = new Screen("com.example.memo", "메모", "*장보기 목록", "*회의 메모");
        screen(memo, "com.example.memo");

        System.out.println("중요 카톡");
        clean();
        kakao("친구", "", "ㅋㅋㅋㅋ");
        check("안 중요한 말은 그대로 넘김", !up("noteBar") && Ui.buzz == 0, "");
        kakao("홍길동", "", "지금 어디야");
        check("1:1 물음은 바로 카드로 (예전엔 2점이라 넘김)", up("noteBar") && text("nText").contains("어디야") && text("nTitle").contains("홍길동") && Ui.buzz == 1, text("nTitle") + "/" + text("nText") + "/" + Ui.buzz);
        check("얼굴에 💬", "note".equals(get("ringState")), get("ringState"));
        kakao("홍길동", "", "나 거의 다 왔는데");
        check("이어서 온 말도 같이", text("nText").contains("어디야") && text("nText").contains("거의 다 왔는데"), text("nText"));
        Ui.pass(31_000);
        check("30초 뒤 접히고 얼굴의 💬 는 남음", !up("noteBar") && "note".equals(get("ringState")), get("ringState"));
        call("onFaceTap");
        check("얼굴을 누르면 접힌 카톡 다시", up("noteBar") && text("nText").contains("어디야"), text("nText"));
        press("noteBar", "열기");
        check("[열기] → 마지막에 온 알림의 그 방", Ui.opened.size() == 1 && Ui.opened.get(0).startsWith("홍길동#") && !up("noteBar") && !"note".equals(get("ringState")), Ui.opened);

        clean();
        set("planRunning", true);
        call("showRunning", "▶ 1/5 검색을 눌러요");
        kakao("김대리", "총무팀", "@찰스 내일 회의 2시로 변경됐어요 확인 부탁드려요");
        check("일하는 중에도 바로 뜸", up("noteBar") && text("nTitle").contains("총무팀"), text("nTitle"));
        check("하던 일 말풍선은 그대로", up("balloon") && text("bText").contains("검색을 눌러요") && sees("balloon", "멈추기"), text("bText"));
        press("noteBar", "열기");
        check("일하는 중에 [열기] → 아직 안 엶", Ui.opened.isEmpty() && up("noteBar"), Ui.opened);
        Ui.pass(700);
        check("아직 하는 중이면 계속 기다림", Ui.opened.isEmpty(), Ui.opened);
        set("planRunning", false);
        Ui.pass(700);
        check("끝나자마자 엶 (한 번만)", Ui.opened.size() == 1 && !up("noteBar"), Ui.opened);
        Ui.pass(700);
        check("또 열지 않음", Ui.opened.size() == 1, Ui.opened);

        clean();
        call("showMessage", "시키기", "✅ 예약했어요", false);
        kakao("홍길동", "", "급해 전화 좀 줘");
        check("결과 말풍선과 카톡 카드가 같이 보임", up("noteBar") && up("balloon") && text("bText").contains("예약했어요") && text("nTitle").startsWith("🚨"), text("nTitle"));
        Ui.pass(31_000);
        check("급한 말은 30초가 지나도 남음", up("noteBar"), "");
        press("noteBar", "닫기");
        check("✕ → 카드만 닫힘", !up("noteBar") && up("balloon"), "");

        clean();
        Ui.screenOn = false;
        kakao("홍길동", "", "몇 시에 도착해?");
        check("화면이 꺼져 있으면 기다림", !up("noteBar") && (Boolean) get("notesWaiting"), "");
        Ui.screenOn = true;
        Ui.locked = true;
        for (android.content.BroadcastReceiver r : new ArrayList<>(Ui.receivers)) r.onReceive(ctx, null);
        Ui.pass(400);
        check("잠금 화면에는 글을 띄우지 않음", !up("noteBar"), "");
        Ui.locked = false;
        for (android.content.BroadcastReceiver r : new ArrayList<>(Ui.receivers)) r.onReceive(ctx, null);
        Ui.pass(400);
        check("잠금을 풀면 바로", up("noteBar") && text("nText").contains("도착"), text("nText"));

        clean();
        call("snooze");
        kakao("홍길동", "", "몇 시에 도착해?");
        check("쉬는 중엔 보통 것은 기다림", !up("noteBar"), "");
        kakao("엄마", "", "아빠 병원 가셨어 빨리 전화 좀");
        check("쉬는 중에도 급한 것은 바로", up("noteBar") && text("nTitle").contains("엄마"), text("nTitle"));
        p.edit().putLong("snooze_until", 0L).apply();

        clean();
        ((Map<?, ?>) get("lately")).clear();
        String[] talk = {"점심 먹었어?", "커피 마실래?", "오늘 야구 봤어?"};
        for (String t : talk) {
            kakao("박과장", "", t);
            check("한두 번 닫았다고 덜 알리지 않음: " + t, up("noteBar"), text("nWhy"));
            press("noteBar", "닫기");
            ((Map<?, ?>) get("lately")).clear();
        }
        kakao("박과장", "", "주말에 뭐 했어?");
        check("세 번 내리 닫은 사람의 가벼운 물음은 넘김", !up("noteBar"), text("nWhy"));
        kakao("박과장", "", "급해 결재 좀 빨리 부탁해");
        check("그래도 급한 말은 알림", up("noteBar"), "");
        press("noteBar", "이 방 알림 끔");
        kakao("박과장", "", "급해 급해");
        check("🔕 끄면 안 알림", !up("noteBar"), "");
        kakao("카톡", "", "x");
        screen(new Screen("com.kakao.talk", "채팅"), "com.kakao.talk");
        kakao("이부장", "", "내일 9시까지 보고서 부탁해요");
        screen(memo, "com.example.memo");
        screen(new Screen("com.kakao.talk", "채팅"), "com.kakao.talk");
        check("카톡을 직접 열면 본 것으로", !up("noteBar") && ((List<?>) get("notes")).isEmpty(), get("notes"));

        System.out.println("화면 보고 하는 제안");
        Runnable settle = (Runnable) get("settle");
        clean();
        FilesApp fa = new FilesApp();
        fa.files.addAll(Arrays.asList("자비스-1.33.apk", "자비스-1.34.apk", "회의록.pdf"));
        screen(fa, "com.sec.android.app.myfiles");
        settle.run();
        check("옛 버전이 보이면 폰이 바로 짚음", up("balloon") && text("bText").contains("자비스-1.33.apk") && sees("balloon", "이대로 해 줘"), text("bTitle") + "/" + text("bText"));
        kakao("홍길동", "", "지금 통화 돼?");
        check("제안이 떠 있어도 카톡 카드가 따로", up("noteBar") && up("balloon") && text("bText").contains("1.33"), "");
        press("noteBar", "닫기");
        press("balloon", "이대로 해 줘");
        check("▶ → 시킨 일로 맡김", Ui.held.size() == 1 && !text("bText").isEmpty(), Ui.held.size());
        clean();
        settle.run();
        check("같은 것은 하루에 한 번만", !up("balloon"), text("bText"));
        fa.files.add("자비스-1.32.apk");
        clean();
        p.edit().putString("idea_stats", "{}").apply();
        settle.run();
        press("balloon", "닫기");
        check("닫으면 뜸하게", p.getString("idea_stats", "").contains("\"p\":2"), p.getString("idea_stats", ""));
        clean();
        screen(memo, "com.example.memo");
        call("showMessage", "시키기", "✅ 다 했어요", false);
        screen(fa, "com.sec.android.app.myfiles");
        check("막 나온 결과는 앱이 바뀌어도 남음", up("balloon") && text("bText").contains("다 했어요"), "");
        p.edit().putString("idea_stats", "{}").apply();
        settle.run();
        check("읽고 있는 결과를 제안이 덮지 않음", text("bText").contains("다 했어요"), text("bText"));

        clean();
        screen(memo, "com.example.memo");
        set("analyzePkg", "com.example.memo");
        set("analyzeTexts", new ArrayList<>(Arrays.asList("메모", "장보기 목록", "회의 메모", "12월 24일 오후 1:00")));
        call("onAnalyzed", res("메모 활용", "검색 기능을 활용해 메모를 빠르게 찾아보세요.", "검색 버튼 누르기"), false);
        check("누구나 아는 팁은 말하지 않음", !up("balloon"), text("bText"));
        call("onAnalyzed", res("내일 회의", "‘회의 메모’에 12월 24일 오후 1:00 이 적혀 있어요. 알림을 걸어 둘까요?", "회의 메모"), false);
        check("화면에 있는 것을 짚은 팁은 보여 줌", up("balloon") && text("bText").contains("1:00"), text("bText"));
        call("hideBalloon");
        call("onAnalyzed", res("내일 회의", "‘회의 메모’에 12월 24일 오후 1:00 약속이 적혀 있어요.", "회의 메모"), false);
        check("같은 말을 또 하지 않음", !up("balloon"), text("bText"));
        call("onAnalyzed", res("📱 메모", "현재 화면에서 클릭 가능한 요소 12개를 확인했어요. 원하시는 작업을 말로 시켜 주시면 바로 도와드릴게요!", "원하는 동작을 말하거나 입력해 보세요"), true);
        check("✨ 를 눌렀을 때 정해진 말 대신 솔직하게", text("bTitle").contains("딱 짚어 드릴 게 없어요"), text("bTitle") + text("bText"));
        System.out.println("학습시키기");
        clean();
        call("startTeach", "취소해줘");
        check("보통 앱: 웹 안내 없이 시작", up("balloon") && text("bText").contains("직접 해 보여 주세요") && !text("bText").contains("인터넷 페이지"), text("bText"));
        call("finishTeach");
        check("보통 앱에서 0단계면 예전 그대로", text("bText").contains("누른 곳을 하나도 못 봤어요"), text("bText"));
        clean();
        // 1.53 (기록 00:09:37) 누르면 글이 바뀌는 단추 · 다 배운 뒤 그 이름으로 시키기
        Screen quiet = new Screen("com.example.memo", "*알림 켜기", "*목록");
        screen(quiet, "com.example.memo");
        call("startTeach", "알림 바꾸기 자동");
        Ui.pass(400);
        Thread.sleep(5);
        quiet.texts[0] = "*알림 켜짐";
        AccessibilityEvent tap = new AccessibilityEvent(1, "com.example.memo", null);
        tap.src = quiet.root().kids.get(0);
        tap.at = android.os.SystemClock.uptimeMillis();
        call("onAccessibilityEvent", tap);
        call("finishTeach");
        check("누르기 전 글('알림 켜기')로 배움", text("bText").contains("알림 켜기") && !text("bText").contains("알림 켜짐") && text("bText").contains("방금 보여 준 대로 해 줘"), text("bText"));
        check("본 화면은 버림", ((java.util.Collection<?>) get("teachSeen")).isEmpty(), get("teachSeen"));
        clean();
        call("startTeach", "팔로우 자동");
        check("1.54 팔로우 자동도 보여 주기를 받되 가는 길만 배운다고 알림", (boolean) get("teaching") && text("bText").contains("가는 길을 배워요"), text("bText"));
        for (String[] w : new String[][]{{"프로필", ""}, {"152 팔로워", ""}, {"팔로우", "요청됨"}, {"팔로우", "메시지 보내기"}}) {
            Class<?> sc = Class.forName("app.jarvis.urlapp.CoachPolicy$Step");
            java.lang.reflect.Constructor<?> mk = sc.getDeclaredConstructor();
            mk.setAccessible(true);
            Object st = mk.newInstance();
            for (String[] v : new String[][]{{"pkg", "com.instagram.android"}, {"text", w[0]}, {"after", w[1]}}) {
                java.lang.reflect.Field fl = sc.getDeclaredField(v[0]);
                fl.setAccessible(true);
                fl.set(st, v[1]);
            }
            ((List<Object>) get("teachSteps")).add(st);
        }
        call("finishTeach");
        check("가는 길 두 걸음만 배움", text("bTitle").contains("가는 길을 배웠어요") && text("bText").contains("2) 누름 '152 팔로워'") && !text("bText").contains("3)") && text("bText").contains("직접 눌러"), text("bText"));
        clean();
        Phone web = new Screen("co.kr.catchtable.android.catchtable_app") { // 캐치테이블처럼 화면 전체가 인터넷 페이지
            public AccessibilityNodeInfo root() {
                AccessibilityNodeInfo r = new AccessibilityNodeInfo(), w = new AccessibilityNodeInfo(), t = new AccessibilityNodeInfo();
                r.pkg = w.pkg = t.pkg = "co.kr.catchtable.android.catchtable_app";
                for (AccessibilityNodeInfo n : new AccessibilityNodeInfo[]{r, w, t}) n.b.set(0, 0, 1080, 2340);
                w.cls = "android.webkit.WebView";
                t.text = "나의 예약";
                r.add(w);
                w.add(t);
                return r;
            }
        };
        screen(web, "co.kr.catchtable.android.catchtable_app");
        call("startTeach", "취소해줘");
        check("웹 앱: 누른 곳이 안 보일 수 있다고 처음부터 알림 (기록 12:53:37~59: 22초 보여 주셨는데 0단계)", text("bText").contains("인터넷 페이지") && text("bText").contains("말로 알려"), text("bText"));
        call("finishTeach");
        check("0단계면 까닭과 말로 알려 주는 길", text("bText").contains("인터넷 페이지") && text("bText").contains("예약 내역에서"), text("bText"));
        check("바로 말로 알려 주시면 그 일의 설명으로 받음", "취소해줘".equals(get("stuckGoal")) && (long) get("stuckAt") > 0, get("stuckGoal"));

        hands(memo);

        System.out.println("화면 사진 (1.38)");
        List<JSONObject> got = Collections.synchronizedList(new ArrayList<>());
        com.sun.net.httpserver.HttpServer pc = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        boolean[] vow = {true}; // PC 가 '대화는 바깥 AI 로 안 보냄'을 약속했는지
        String[] by = {"claude"};
        pc.createContext("/", x -> {
            if (x.getRequestURI().getPath().endsWith("/status")) {
                byte[] o = new JSONObject().put("mobile_coach", new JSONObject().put("enabled", true).put("chat_no_external_ai", vow[0])).toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
                x.sendResponseHeaders(200, o.length);
                x.getResponseBody().write(o);
                x.close();
                return;
            }
            JSONObject b = new JSONObject(new String(x.getRequestBody().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
            byte[] out = new JSONObject().put("source", by[0]).put("state", "tip").put("used_vision", !b.optString("screenshot_b64").isEmpty()).put("tip", new JSONObject().put("title", "쿠폰").put("tip", "그림 속 쿠폰은 오늘 밤 12시에 끝나요.").put("action", "쿠폰 받기 누르기")).toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
            x.sendResponseHeaders(200, out.length);
            x.getResponseBody().write(out);
            x.close();
            got.add(b);
        });
        pc.start();
        cfg.set(null, new JSONObject().put("_origin", "http://127.0.0.1:" + pc.getAddress().getPort()));
        float[] seen = {-1, -1};
        class Drawn extends Screen { // 글은 적고 그림이 있는 화면
            Drawn(String p, String... t) {
                super(p, t);
            }

            public List<AccessibilityWindowInfo> windows() {
                AccessibilityWindowInfo w = new AccessibilityWindowInfo();
                w.r = root();
                w.act = true;
                return Collections.singletonList(w);
            }

            public java.awt.image.BufferedImage picture(boolean window, int[] err) {
                try {
                    seen[0] = face.getAlpha();
                    seen[1] = ((View) get("balloon")).getAlpha();
                } catch (Exception ignored) {
                }
                java.awt.image.BufferedImage i = new java.awt.image.BufferedImage(1080, 2340, java.awt.image.BufferedImage.TYPE_INT_RGB);
                java.awt.Graphics2D g = i.createGraphics();
                for (int k = 0; k < 10; k++) {
                    g.setColor(new java.awt.Color(40 + k * 20, 200 - k * 15, 90));
                    g.fillRect(k * 100, 300 + k * 150, 300, 200);
                }
                return i;
            }
        }
        ap.put("com.example.event", "이벤트");
        ap.put("com.samsung.android.messaging", "메시지");
        Object[][] cases = { // 앱, 글, 자동인지, 카톡 읽기, 설정 켬, 사진이 가야 하는지
                {"✨ 지금 봐줘 → 사진도 같이", "com.example.event", "이벤트", false, false, true, true},
                {"자동으로 볼 때는 글자만", "com.example.event", "이벤트", true, false, true, false},
                {"카톡은 ✨ 를 눌러도 글만, 사진은 안 보냄 (1.41)", "com.kakao.talk", "안녕하세요", false, true, true, false},
                {"문자의 인증번호가 보이면 글자만", "com.samsung.android.messaging", "인증번호 482913", false, true, true, false},
                {"문자도 글만 (1.41)", "com.samsung.android.messaging", "내일 봬요", false, true, true, false},
                {"설정에서 끄면 글자만", "com.example.event", "이벤트", false, false, false, false},
                {"전화번호가 보이는 화면은 글자만", "com.example.event", "문의 010-1234-5678", false, false, true, false}};
        for (Object[] k : cases) {
            clean();
            got.clear();
            seen[0] = seen[1] = -1;
            face.setAlpha(0.55f);
            p.edit().putBoolean("eyes", (boolean) k[5]).putBoolean("chat_read", (boolean) k[4]).apply();
            Class<?> pol = Class.forName("app.jarvis.urlapp.CoachPolicy");
            Field kr = pol.getDeclaredField("chatRead");
            kr.setAccessible(true);
            kr.set(null, k[4]);
            screen(new Drawn((String) k[1], (String) k[2]), (String) k[1]);
            if ((boolean) k[3]) call("analyze", call("capture", null, false), false);
            else call("lookNow");
            for (int i = 0; i < 100 && (got.isEmpty() || (boolean) get("analyzing")); i++) Thread.sleep(50);
            JSONObject b = got.isEmpty() ? new JSONObject() : got.get(0);
            boolean pic = !b.optString("screenshot_b64").isEmpty();
            check((String) k[0], !got.isEmpty() && b.optBoolean("manual") != (boolean) k[3] && pic == (boolean) k[6] && (pic ? b.optInt("screen_w") > 0 && b.optInt("screen_h") == 2340 : seen[0] < 0), got.size() + " " + pic + " " + b.optInt("screen_w") + "×" + b.optInt("screen_h"));
            if (pic) check("그림 속의 것을 짚은 팁도 보여 줌", text("bText").contains("쿠폰은 오늘 밤"), text("bTitle") + "/" + text("bText"));
            if (pic && android.os.Build.VERSION.SDK_INT < 34) check("옛 폰: 찍는 동안 얼굴·말풍선을 감추고, 끝나면 흐리기 그대로", seen[0] == 0 && seen[1] <= 0 && face.getAlpha() == 1f || seen[0] == 0 && face.getAlpha() > 0.5f, seen[0] + "," + seen[1] + " → " + face.getAlpha());
            if (pic && android.os.Build.VERSION.SDK_INT >= 34) check("새 폰: 창만 찍으니 얼굴을 감추지 않음", seen[0] > 0.5f, seen[0]);
        }
        clean();
        got.clear();
        p.edit().putBoolean("eyes", true).putBoolean("chat_read", true).apply();
        Field cr = Class.forName("app.jarvis.urlapp.CoachPolicy").getDeclaredField("chatRead");
        cr.setAccessible(true);
        cr.set(null, true);
        for (String k : new String[]{"com.kakao.talk", "com.samsung.android.messaging", "com.example.event"}) {
            if (k.equals("com.example.event")) check("대화 앱 보기를 켜도 자동으로는 아무것도 보내지 않음", got.isEmpty(), got.size());
            set("lastAnalyzeAt", 0L);
            screen(new Drawn(k, "안녕하세요", "내일 봬요"), k);
            Ui.pass(120_000);
            Thread.sleep(300);
        }
        check("견줌: 보통 앱은 같은 방법으로 자동 보기가 됨 (사진 없이)", got.size() == 1 && got.get(0).optString("screenshot_b64").isEmpty(), got.size());
        // 1.39 대화 내용은 바깥 AI 로 안 나가게
        Class<?> api = Class.forName("app.jarvis.urlapp.CoachApi");
        Field at = api.getDeclaredField("promisedAt");
        at.setAccessible(true);
        for (int n = 0; n < 4; n++) {
            clean();
            got.clear();
            seen[0] = -1;
            vow[0] = n != 0;
            by[0] = n == 1 ? "nvidia" : "claude";
            if (n != 2) at.set(null, 0L);
            if (n == 3) p.edit().remove("chat_broke").apply(); // 스위치를 다시 켜신 것
            screen(new Drawn("com.kakao.talk", "안녕하세요 " + n), "com.kakao.talk");
            call("lookNow");
            for (int i = 0; i < 60 && (i < 8 || (boolean) get("analyzing")); i++) Thread.sleep(50);
            String t = text("bTitle") + "/" + text("bText");
            if (n == 0) check("PC 의 약속이 없으면 카톡 글도 사진도 0바이트, 까닭을 알려 드림", got.isEmpty() && seen[0] < 0 && t.contains("보내지 않았어요") && t.contains("엔비디아"), got.size() + " " + t);
            if (n == 1) check("약속하고도 바깥 AI 를 썼다고 답하면 알아챔", got.size() == 1 && got.get(0).optBoolean("no_external_ai") && p.getString("chat_broke", "").equals("nvidia"), got.size() + " " + p.getString("chat_broke", ""));
            if (n == 2) check("그 뒤로는 보내지 않음", got.isEmpty() && t.contains("nvidia"), got.size() + " " + t);
            if (n == 3) check("고친 뒤 다시 켜면 이어서 됨", got.size() == 1, got.size() + " " + t);
        }
        check("찍은 그림은 다 버림", android.graphics.Bitmap.live.isEmpty() && android.hardware.HardwareBuffer.open == 0, android.graphics.Bitmap.live.size() + "," + android.hardware.HardwareBuffer.open);
        System.out.println("외국어 글·닫음 알림·긴 번역 (1.51)");
        String en = "The quick brown fox jumps over the lazy dog and keeps running. ".repeat(10);
        for (String k : new String[]{"com.example.event", "com.kbstar.kbbank"}) {
            clean();
            got.clear();
            set("lastAnalyzeAt", 0L);
            screen(new Drawn(k, en, "우리말 글이 길게 이어집니다. ".repeat(10)), k);
            Object cap = call("capture", null, false);
            Field bl = cap.getClass().getDeclaredField("blocked");
            bl.setAccessible(true);
            if (!(boolean) bl.get(cap)) call("analyze", cap, false);
            else call("lookNow");
            for (int i = 0; i < 40 && (i < 8 || (boolean) get("analyzing")); i++) Thread.sleep(50);
            if (k.contains("bank")) check("은행 앱은 외국어 글도 0바이트", got.isEmpty(), got.size());
            else {
                int[] len = {0, 0};
                org.json.JSONArray ns = got.isEmpty() ? new org.json.JSONArray() : got.get(0).optJSONArray("nodes");
                for (int i = 0; i < ns.length(); i++) len[ns.optJSONObject(i).optString("text").startsWith("The quick") ? 0 : 1] = Math.max(len[ns.optJSONObject(i).optString("text").startsWith("The quick") ? 0 : 1], ns.optJSONObject(i).optString("text").length());
                check("영어 칸은 400자, 우리말 칸은 80자로 보냄", len[0] == 400 && len[1] == 80, len[0] + "," + len[1]);
            }
        }
        for (int n = 0; n < 5; n++) { // 0 스스로 뜬 것을 ✕ · 1 직접 부르신 답 · 2 종류 없음 · 3 시간이 지나 사라짐 · 4 번역
            clean();
            got.clear();
            ((List<?>) get("toldTips")).clear();
            screen(memo, "com.example.memo");
            set("analyzePkg", "com.example.memo");
            set("analyzeTexts", new ArrayList<>(Arrays.asList("메모", "회의 메모", "12월 24일 오후 1:00")));
            Object r = res("회의 " + n, n == 4 ? "옮긴 글이 아주 길게 이어지는 문장입니다. ".repeat(24) : "‘회의 메모’에 12월 24일 오후 1:00 이 적혀 있어요.", "");
            Field body = r.getClass().getDeclaredField("body");
            body.setAccessible(true);
            JSONObject tip = ((JSONObject) body.get(r)).getJSONObject("tip");
            if (n != 2 && n != 4) tip.put("kind", "일정");
            if (n == 4) tip.put("translated", "영어");
            call("onAnalyzed", r, n == 1 || n == 4);
            check("말풍선이 뜸 " + n, up("balloon") && text("bTitle").contains("회의 " + n), text("bTitle"));
            if (n == 4) {
                int max = ((TextView) get("bText")).maxLines;
                check("긴 번역: 다 담고, 칸을 키우고, 밀어서 보라고 알림", text("bText").length() > 500 && max > 8 && sees("balloon", "밀면 끝까지"), text("bText").length() + " " + max);
                call("showMessage", "시키기", "짧은 말", false);
                check("다음 말풍선은 전처럼", ((TextView) get("bText")).maxLines == 8 && !sees("balloon", "밀면 끝까지"), ((TextView) get("bText")).maxLines);
                continue;
            }
            if (n == 3) ((Runnable) get("autoHide")).run();
            else press("balloon", "닫기");
            for (int i = 0; i < 20 && (i < 6 || n == 0 && got.isEmpty()); i++) Thread.sleep(50);
            if (n == 0) check("✕ → 앱·종류만 한 번 알림", got.size() == 1 && got.get(0).optString("package").equals("com.example.memo") && got.get(0).optString("kind").equals("일정") && got.get(0).optBoolean("closed") && got.get(0).length() == 3, got.toString());
            else check("알리지 않음 " + n, got.isEmpty(), got.toString());
        }
        jarvis(p, got);
        System.out.println("화면 부품 시험: " + ok + "개 통과, " + bad + "개 실패");
        System.exit(bad == 0 ? 0 : 1);
    }
}
