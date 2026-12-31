package app.jarvis.urlapp;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.KeyguardManager;
import android.content.Context;
import android.os.Bundle;
import android.view.accessibility.AccessibilityNodeInfo;

import java.lang.reflect.Method;

import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/** 1.71 입력 전 확인 · 한 화면 90칸 · 답 창 이어 열기 · 워치와 이어폰에서 넘어온 일. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {34, 35}, shadows = WindowTest.Web.class, qualifiers = "w360dp-h780dp-xhdpi")
public class LinkTest {
    final AutoGoTest h = new AutoGoTest();
    CoachService s;

    @Before
    public void before() throws Exception {
        h.before();
        s = h.s;
        CoachService.prefs(h.app).edit().clear().putBoolean("on", true).commit();
        CoachLog.clear(h.app);
    }

    @After
    public void after() {
        h.after();
    }

    void type(Object after, String pkg, String field) throws Exception {
        h.screen(pkg, field, "다른 것");
        h.target.setEditable(true);
        h.target.setClassName("android.widget.EditText");
        JSONObject o = new JSONObject().put("type", "type_text").put("target_id", "n0").put("target_text", field).put("text", "가상 글").put("confirm_required", true);
        if (after != null) o.put("auto_after", after);
        CoachPolicy.Action a = CoachPolicy.action(o);
        CoachPolicy.Command cmd = new CoachPolicy.Command();
        cmd.goal = "가상 글 넣어 줘";
        CoachService.Screen scr = s.capture(cmd.kind, true, cmd);
        Method m = AutoGoTest.method("typeText", CoachPolicy.Action.class, CoachService.Screen.class, CoachPolicy.Command.class);
        h.end = null;
        Thread t = new Thread(() -> {
            Object r;
            try {
                r = m.invoke(s, a, scr, cmd);
            } catch (Throwable e) {
                r = e.getCause() == null ? e : e.getCause();
            }
            h.end = r == null ? "넣었음" : r;
        });
        t.setDaemon(true);
        t.start();
    }

    boolean typed() {
        return shadowOf(h.target).getPerformedActions().contains(AccessibilityNodeInfo.ACTION_SET_TEXT);
    }

    @Test
    public void 확인이_필요한_글은_카드를_보고_넣는다() throws Exception {
        type(null, AutoGoTest.SHOP, "요청 사항");
        boolean up = h.until(3000, () -> h.sees("이 글을 넣을까요?"));

        assertTrue("" + h.end + log(), up);
        assertTrue(h.sees("'요청 사항' 칸에") && h.sees("“가상 글”") && !typed());
        h.press("실행 허용");
        assertTrue(h.until(3000, () -> h.end != null));
        assertTrue("" + h.end, typed());
        assertFalse("넣은 글은 기록에 없다", String.join("\n", CoachLog.all(h.app)).contains("가상 글”"));
    }

    @Test
    public void 취소하시면_넣지_않는다() throws Exception {
        type(null, AutoGoTest.SHOP, "요청 사항");
        assertTrue(h.until(3000, () -> h.sees("이 글을 넣을까요?")));
        h.press("취소");
        assertTrue(h.until(3000, () -> h.end != null));
        assertEquals("취소했어요 — 넣지 않았어요.", h.end);
        assertFalse(typed());
    }

    @Test
    public void 자동_표시가_있으면_초를_세고_넣는다() throws Exception {
        type(3, AutoGoTest.SHOP, "검색어");
        assertTrue(h.until(3000, () -> h.sees("3초 뒤 자동으로")));
        assertFalse(typed());
        assertTrue(h.until(5000, () -> h.end != null));
        assertTrue("" + h.end, typed());
    }

    @Test
    public void 금융과_비밀번호_이름의_칸은_자동_표시가_있어도_여쭌다() throws Exception {
        type(3, AutoGoTest.SHOP, "결제 금액");
        assertTrue(h.until(3000, () -> h.sees("이 글을 넣을까요?")));
        assertFalse(h.sees("바로 실행") || h.until(3600, () -> h.end != null || typed()));
        h.press("취소");
        assertTrue(h.until(3000, () -> h.end != null));
        assertFalse(typed());
    }

    String[] words(int n) {
        String[] w = new String[n];
        for (int i = 0; i < n; i++) w[i] = "항목 " + i;
        return w;
    }

    int cells(String pkg, boolean control) {
        h.screen(pkg, words(120));
        CoachPolicy.Command cmd = new CoachPolicy.Command();
        cmd.explicit = true;
        return (control ? s.capture("", true, cmd) : s.capture(null, false)).nodes.length();
    }

    @Test
    public void 칸은_PC가_받는다고_알린_뒤에만_90개() throws Exception {
        assertEquals(60, cells(AutoGoTest.SHOP, true));
        CoachService.jarvisSeen(h.app, new JSONObject("{\"mobile_coach\":{\"enabled\":true}}"));
        assertEquals(60, cells(AutoGoTest.SHOP, true));
        CoachService.jarvisSeen(h.app, new JSONObject("{\"mobile_coach\":{\"enabled\":true,\"nodes_max\":90}}"));
        assertEquals(90, cells(AutoGoTest.SHOP, true));
        assertEquals("평소 보기는 그대로", 60, cells(AutoGoTest.SHOP, false));
        for (String p : new String[]{"com.google.android.gm", "com.samsung.android.dialer"}) assertEquals(p, 60, cells(p, true));
        String[] w = words(120);
        w[0] = "받은편지함";
        h.screen(AutoGoTest.SHOP, w);
        CoachPolicy.Command cmd = new CoachPolicy.Command();
        cmd.explicit = true;
        assertEquals("브라우저로 연 메일", 60, s.capture("", true, cmd).nodes.length());
        CoachService.jarvisSeen(h.app, new JSONObject("{\"mobile_coach\":{\"enabled\":true}}"));
        assertEquals("PC 가 되돌리면 되돌린다", 60, cells(AutoGoTest.SHOP, true));
    }

    @Test
    public void 답_창을_닫은_지_3분_안이면_이어서_연다() throws Exception {
        String o = WindowTest.SITE, u = o + "/coach?theme=dark" + CoachJarvis.CAN;
        CoachJarvisWeb a = CoachJarvisWeb.open(s, null, o, "/coach", u, "k1");
        assertEquals(u, shadowWeb(a).loads.get(0));
        a.loaded = true;
        a.leave(null);
        CoachJarvisWeb b = CoachJarvisWeb.open(s, null, o, "/coach", u, "k1");
        assertTrue("10분 안에는 살려 둔 화면 그대로", a == b);
        b.leave(null);
        CoachJarvisWeb c = CoachJarvisWeb.open(s, null, o, "/coach", u, "k2");
        assertEquals(u + "&resume=1", shadowWeb(c).loads.get(0));
        CoachService.prefs(h.app).edit().putLong("jarvis_left", System.currentTimeMillis() - 200_000).commit();
        CoachJarvisWeb d = CoachJarvisWeb.open(s, null, o, "/coach", u, "k3");
        assertEquals("오래 지났으면 새로", u, shadowWeb(d).loads.get(0));
        AutoGoTest.method("showFace").invoke(s);
    }

    static WindowTest.Web shadowWeb(CoachJarvisWeb w) {
        return (WindowTest.Web) org.robolectric.shadow.api.Shadow.extract(w.web);
    }

    void lock(boolean on) {
        shadowOf((KeyguardManager) h.app.getSystemService(Context.KEYGUARD_SERVICE)).setKeyguardLocked(on);
    }

    CoachPolicy.Command cmd(String json) throws Exception {
        return CoachPolicy.command(new JSONObject(json));
    }

    String log() {
        return String.join("\n", CoachLog.all(h.app));
    }

    @Test
    public void 넘어온_일은_잠겨_있으면_풀_때까지_기다린다() throws Exception {
        WindowTest.field(CoachService.class, "planRunning").set(s, false);
        WindowTest.field(CoachService.class, "plan").set(s, new android.os.Handler(android.os.Looper.getMainLooper()));
        CoachPolicy.Command c = cmd("{\"kind\":\"app_control\",\"initial_actions\":[{\"type\":\"home\"}]}");
        lock(true);
        assertEquals("locked", CoachService.ready(h.app));
        assertEquals("locked", CoachService.handed(h.app, c));
        assertTrue(WindowTest.field(CoachService.class, "held").get(s) == c);
        AutoGoTest.method("runHeld").invoke(s);
        assertTrue("아직 잠김", WindowTest.field(CoachService.class, "held").get(s) == c);
        lock(false);
        WindowTest.field(CoachService.class, "heldAt").set(s, System.currentTimeMillis() - 200_000);
        AutoGoTest.method("runHeld").invoke(s);
        assertNull(WindowTest.field(CoachService.class, "held").get(s));
        assertTrue("3분이 지났으면 하지 않는다", log().contains("3분이 지남") && !log().contains("시작"+"]"));
        lock(true);
        CoachService.handed(h.app, c);
        WindowTest.idle(0);
        lock(false);
        h.app.sendBroadcast(new android.content.Intent(android.content.Intent.ACTION_USER_PRESENT));
        WindowTest.idle(900);
        assertNull("잠금을 풀면 시작", WindowTest.field(CoachService.class, "held").get(s));
    }

    @Test
    public void 넘어온_일도_금융은_막고_바쁘면_알린다() throws Exception {
        assertEquals("busy", CoachService.ready(h.app));
        assertEquals("busy", CoachService.handed(h.app, cmd("{\"goal\":\"ㄱ\"}")));
        WindowTest.field(CoachService.class, "planRunning").set(s, false);
        assertEquals("ok", CoachService.ready(h.app));
        assertEquals("blocked", CoachService.handed(h.app, cmd("{\"goal\":\"ㄱ\",\"blocked\":true}")));
        assertEquals("off", CoachService.handed(h.app, null));
        CoachService.prefs(h.app).edit().putBoolean("on", false).commit();
        assertEquals("off", CoachService.ready(h.app));
        CoachService.instance = null;
        assertEquals("off", CoachService.ready(h.app));
    }

    @Test
    public void 짝이_아닌_앱은_넘기지_못한다() throws Exception {
        WindowTest.field(CoachService.class, "planRunning").set(s, false);
        CoachLink l = Robolectric.buildContentProvider(CoachLink.class).create().get();
        Bundle b = l.call("run", "{\"goal\":\"유튜브 열어 줘\"}", null);
        assertEquals("no", b.getString("state"));
        shadowOf(l).setCallingPackage("app.other.site");
        assertEquals("no", l.call("ready", null, null).getString("state"));
        shadowOf(l).setCallingPackage("app.test.site");
        assertEquals("짝인 앱은 된다", "ok", l.call("ready", null, null).getString("state"));
        assertEquals("no", l.call("run", null, null).getString("state"));
        assertEquals("blocked", l.call("run", "{\"goal\":\"ㄱ\",\"blocked\":true}", null).getString("state"));
        CoachLog.clear(h.app);
        assertFalse(log().contains("워치"));
        assertNull(l.query(null, null, null, null, null));
        assertEquals("코치 앱이 없으면", "no", CoachLink.state(h.app));
    }

    // ---------- 넘기는 쪽 (자비스 앱: 이어폰 통화·워치) ----------

    static String state = "ok";
    static final java.util.List<String> got = new java.util.ArrayList<>();

    /** 코치 앱 흉내. */
    public static class Fake extends android.content.ContentProvider {
        public boolean onCreate() {
            return true;
        }

        @Override
        public Bundle call(String m, String arg, Bundle x) {
            if ("run".equals(m)) got.add(arg);
            Bundle b = new Bundle();
            b.putString("state", state);
            return b;
        }

        public android.database.Cursor query(android.net.Uri u, String[] p, String s, String[] a, String o) {
            return null;
        }

        public String getType(android.net.Uri u) {
            return null;
        }

        public android.net.Uri insert(android.net.Uri u, android.content.ContentValues v) {
            return null;
        }

        public int delete(android.net.Uri u, String s, String[] a) {
            return 0;
        }

        public int update(android.net.Uri u, android.content.ContentValues v, String s, String[] a) {
            return 0;
        }
    }

    @Test
    public void 이어폰과_워치의_앱_제어를_코치에_넘긴다() throws Exception {
        Context jarvis = new android.content.ContextWrapper(h.app) { // 짝인 자비스 앱
            @Override
            public String getPackageName() {
                return "app.test.site";
            }
        };
        java.util.List<String> asked = new java.util.concurrent.CopyOnWriteArrayList<>();
        com.sun.net.httpserver.HttpServer pc = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        pc.createContext("/", x -> {
            String in = new String(x.getRequestBody().readAllBytes(), "UTF-8"), out;
            asked.add(x.getRequestURI().getPath() + " " + in);
            boolean open = in.contains("열어") || in.contains("검색") || in.contains("송금");
            String c = "{\"kind\":\"app_control\",\"goal\":\"유튜브 열어 줘\",\"say\":\"유튜브를 열게요\"" + (in.contains("송금") ? ",\"blocked\":true" : "") + "}";
            if (x.getRequestURI().getPath().endsWith("/command")) out = "{\"ok\":true,\"matched\":" + open + ",\"command\":" + (open ? c : "null") + "}";
            else out = open && in.contains("mobile_control_capable") ? "{\"ok\":true,\"text\":\"유튜브를 열게요\",\"mobile_command\":" + c + "}" : "{\"ok\":true,\"text\":\"말로 한 답\"}";
            byte[] b = out.getBytes("UTF-8");
            x.sendResponseHeaders(200, b.length);
            x.getResponseBody().write(b);
            x.close();
        });
        pc.start();
        java.lang.reflect.Field cfg = WindowTest.field(NotifyJob.class, "cfg");
        Object was = cfg.get(null);
        try {
            cfg.set(null, new JSONObject().put("url", "http://127.0.0.1:" + pc.getAddress().getPort() + "/"));
            assertEquals("코치 앱이 없으면 예전 그대로", "말로 한 답", CallService.askServer(jarvis, "유튜브 열어 줘", "s").text);
            assertFalse(asked.get(0).contains("mobile_control_capable"));
            assertNull(WatchAskJob.phone(jarvis, "유튜브 열어 줘"));
            assertEquals(1, asked.size());
            org.robolectric.shadows.ShadowContentResolver.registerProviderInternal("app.test.site" + ".coach.link", Robolectric.buildContentProvider(Fake.class).create("app.test.site" + ".coach.link").get());
            got.clear();
            state = "ok";
            assertEquals("유튜브를 열게요", CallService.askServer(jarvis, "유튜브 열어 줘", "s").text);
            assertTrue(got.size() == 1 && got.get(0).contains("app_control"));
            assertEquals("말로 한 답", CallService.askServer(jarvis, "날씨 어때", "s").text);
            assertEquals("유튜브를 열게요", WatchAskJob.phone(jarvis, "유튜브 열어 줘"));
            assertNull("앱 제어가 아니면 예전 길", WatchAskJob.phone(jarvis, "날씨 어때"));
            assertEquals(2, got.size());
            assertEquals("유튜브를 열게요", WatchAskJob.phone(jarvis, "은행 앱으로 송금해 줘"));
            assertEquals("금융은 넘기지 않는다", 2, got.size());
            state = "locked";
            assertTrue(CallService.askServer(jarvis, "유튜브 열어 줘", "s").text.contains("잠금을 푸시면"));
            assertEquals("잠겨 있을 때 알아보는 일은 예전처럼 말로", "말로 한 답", CallService.askServer(jarvis, "네이버에서 환율 검색해 줘", "s").text);
            assertNull(WatchAskJob.phone(jarvis, "네이버에서 환율 검색해 줘"));
            state = "off";
            int n = got.size();
            assertEquals("말로 한 답", CallService.askServer(jarvis, "유튜브 열어 줘", "s").text);
            assertNull(WatchAskJob.phone(jarvis, "유튜브 열어 줘"));
            assertEquals(n, got.size());
        } finally {
            cfg.set(null, was);
            pc.stop(0);
        }
    }
}
