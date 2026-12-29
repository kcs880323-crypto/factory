package app.jarvis.urlapp;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.Manifest;
import android.accessibilityservice.GestureDescription;
import android.app.Application;
import android.content.Intent;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.net.Uri;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import android.webkit.PermissionRequest;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadow.api.Shadow;

/** 손동작 포인터의 창·점·누르기 순서 (--hand). 진짜 카메라와 손은 여기서 알 수 없다. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {34, 35}, shadows = WindowTest.Web.class, qualifiers = "w360dp-h780dp-xhdpi")
public class PointerTest {
    static final String SITE = WindowTest.SITE;
    Application app;
    CoachService s;
    int W, H;

    @Before
    public void before() throws Exception {
        app = RuntimeEnvironment.getApplication();
        CoachPointer.paintOn = android.os.Looper.getMainLooper();
        WindowTest.webs.clear();
        WindowTest.Web.hand = "function";
        config(true);
        W = app.getResources().getDisplayMetrics().widthPixels;
        H = app.getResources().getDisplayMetrics().heightPixels;
        s = CoachService.instance = Robolectric.buildService(CoachService.class).get();
        WindowTest.field(CoachService.class, "wm").set(s, app.getSystemService(android.content.Context.WINDOW_SERVICE));
        CoachService.handSeen(app, true);
        shadowOf(app).grantPermissions(Manifest.permission.CAMERA);
        shadowOf(s).setCanDispatchGestures(true);
        screen("com.example.shop", node("다음", 0, 800, W, 1000, false));
        call("showFace");
    }

    @After
    public void after() {
        if (s.pointer != null) s.pointer.close("");
        CoachService.instance = null;
        CoachService.askMic = false;
    }

    void config(boolean hand) throws Exception {
        WindowTest.field(CoachApi.class, "cfgCache").set(null, new JSONObject().put("_origin", SITE).put("hand", hand));
    }

    void call(String m) throws Exception {
        Method x = CoachService.class.getDeclaredMethod(m);
        x.setAccessible(true);
        x.invoke(s);
    }

    Object f(String n) throws Exception {
        return WindowTest.field(CoachPointer.class, n).get(s.pointer);
    }

    AccessibilityNodeInfo node(String text, int l, int t, int r, int b, boolean pw) {
        AccessibilityNodeInfo n = AccessibilityNodeInfo.obtain();
        n.setText(text);
        n.setBoundsInScreen(new Rect(l, t, r, b));
        n.setClickable(true);
        n.setPassword(pw);
        n.setVisibleToUser(true);
        return n;
    }

    AccessibilityWindowInfo window(int type, String pkg, Rect at, AccessibilityNodeInfo... kids) {
        AccessibilityNodeInfo root = AccessibilityNodeInfo.obtain();
        root.setPackageName(pkg);
        root.setBoundsInScreen(at);
        root.setVisibleToUser(true);
        for (AccessibilityNodeInfo k : kids) {
            k.setPackageName(pkg);
            shadowOf(root).addChild(k);
        }
        AccessibilityWindowInfo w = Shadow.newInstanceOf(AccessibilityWindowInfo.class);
        shadowOf(w).setType(type);
        shadowOf(w).setBoundsInScreen(at);
        shadowOf(w).setRoot(root);
        shadowOf(w).setActive(true);
        return w;
    }

    void screen(String pkg, AccessibilityNodeInfo... kids) {
        shadowOf(s).setWindows(new ArrayList<>(Arrays.asList(window(AccessibilityWindowInfo.TYPE_APPLICATION, pkg, new Rect(0, 0, W, H), kids))));
    }

    interface Ok {
        boolean ok() throws Exception;
    }

    /** 손동작 스레드가 따로 돌아 조금 기다린다. */
    boolean until(Ok k) throws Exception {
        for (int i = 0; i < 100; i++) {
            WindowTest.idle(0);
            if (k.ok()) return true;
            Thread.sleep(20);
        }
        return false;
    }

    WindowTest.Web web() {
        return WindowTest.webs.get(WindowTest.webs.size() - 1);
    }

    boolean sent(String js) {
        for (String x : new ArrayList<>(web().scripts)) if (x.contains(js)) return true;
        return false;
    }

    void post(String json) throws Exception {
        Object host = web().bridge.get(CoachJarvis.RAW);
        Method m = host.getClass().getDeclaredMethod("post", String.class, String.class);
        m.setAccessible(true);
        m.invoke(host, f("token"), json);
        WindowTest.idle(0);
    }

    /** 창을 띄우고 카메라까지 켠다. */
    void on() throws Exception {
        s.pointer(true);
        WindowTest.idle(0);
        assertTrue(s.pointer.up);
        post("{\"type\":\"ready\",\"ok\":true}");
        assertTrue("카메라 켜기", until(() -> sent("window.handStart({keys:true,side:true,snap:true})")));
        post("{\"type\":\"hand\",\"on\":true}");
    }

    int gestures() {
        return shadowOf(s).getGesturesDispatched().size();
    }

    /** 앱이 보낸 손짓을 폰이 끝냈다고 알린다. */
    RectF pressed(int n) throws Exception {
        assertTrue("손짓 " + n, until(() -> gestures() == n));
        org.robolectric.shadows.ShadowAccessibilityService.GestureDispatch d = shadowOf(s).getGesturesDispatched().get(n - 1);
        d.callback().onCompleted(d.description());
        RectF r = new RectF();
        Path p = d.description().getStroke(0).getPath();
        p.computeBounds(r, true);
        return r;
    }

    void tap(int id, double x, double y) throws Exception {
        post("{\"type\":\"tap\",\"id\":" + id + ",\"x\":" + x + ",\"y\":" + y + "}");
    }

    double yy(int px) {
        return px / (double) H;
    }

    boolean answered(int id, boolean ok, String why) {
        for (String x : new ArrayList<>(web().scripts)) if (x.contains("handResult") && x.contains("\"id\":" + id) && x.contains("\"ok\":" + ok) && x.contains(why)) return true;
        return false;
    }

    PermissionRequest want(String origin, List<String> got, String... res) {
        return new PermissionRequest() {
            @Override
            public Uri getOrigin() {
                return Uri.parse(origin);
            }

            @Override
            public String[] getResources() {
                return res;
            }

            @Override
            public void grant(String[] r) {
                got.add("grant" + Arrays.toString(r));
            }

            @Override
            public void deny() {
                got.add("deny");
            }
        };
    }

    // ---------- 켜기 ----------

    @Test
    public void 넣지_않고_만든_앱과_서버에_화면이_없는_때는_단추도_창도_없다() throws Exception {
        config(false);
        assertFalse(CoachService.handOn(app));
        s.pointer(true);
        assertNull(s.pointer);
        call("buildBalloon");
        assertNull(WindowTest.field(CoachService.class, "rowHand").get(s));
        config(true);
        CoachService.handSeen(app, false);
        s.pointer(true);
        assertNull(s.pointer);
    }

    @Test
    public void 카메라_권한은_찰스님께_먼저_여쭌다() throws Exception {
        shadowOf(app).denyPermissions(Manifest.permission.CAMERA);
        s.pointer(true);
        assertFalse(s.pointer.up);
        assertTrue("화면도 아직 안 연다", WindowTest.webs.isEmpty());
        Intent i = shadowOf(app).getNextStartedActivity();
        assertEquals(CoachCamActivity.class.getName(), i.getComponent().getClassName());
        CoachCamActivity a = Robolectric.buildActivity(CoachCamActivity.class, i).setup().get();
        assertEquals(Manifest.permission.CAMERA, shadowOf(a).getLastRequestedPermission().requestedPermissions[0]);
        a.onRequestPermissionsResult(CoachPointer.REQ_CAM, new String[]{Manifest.permission.CAMERA}, new int[]{-1});
        assertTrue(a.isFinishing());
        assertFalse("거절하시면 켜지 않는다", s.pointer.up);
        shadowOf(app).grantPermissions(Manifest.permission.CAMERA);
        Robolectric.buildActivity(CoachCamActivity.class, i).setup();
        assertTrue("허용하시면 바로 켠다", s.pointer.up);
    }

    @Test
    public void 화면이_준비되고_막을_앱이_아닌_것을_본_뒤에만_카메라를_켠다() throws Exception {
        s.pointer(true);
        WindowTest.idle(0);
        assertTrue(web().loads.get(0).startsWith(SITE + "/hand?float=1&theme="));
        Thread.sleep(100);
        WindowTest.idle(0);
        assertFalse(sent("handStart"));
        WindowManager.LayoutParams lp = (WindowManager.LayoutParams) f("lp");
        assertEquals(WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, lp.type);
        assertTrue(lp.width == 520 && lp.height == 152 && lp.alpha == 1f);
        post("{\"type\":\"ready\",\"ok\":true}");
        assertTrue(until(() -> sent("window.handStart({keys:true,side:true,snap:true})")));
    }

    @Test
    public void 서버에_파일이_없으면_창을_닫고_까닭을_보인다() throws Exception {
        s.pointer(true);
        post("{\"type\":\"ready\",\"ok\":false}");
        assertFalse(s.pointer.up);
        assertTrue(web().dead);
    }

    @Test
    public void 자비스_화면의_카메라만_허락한다() throws Exception {
        List<String> got = new ArrayList<>();
        String cam = PermissionRequest.RESOURCE_VIDEO_CAPTURE, mic = PermissionRequest.RESOURCE_AUDIO_CAPTURE;
        s.pointer(true);
        shadowOf(s.pointer.web).getWebChromeClient().onPermissionRequest(want(SITE + "/", got, cam));
        assertEquals("handStart 전에는 안 준다", "deny", got.remove(0));
        on2();
        android.webkit.WebChromeClient c = shadowOf(s.pointer.web).getWebChromeClient();
        c.onPermissionRequest(want(SITE + "/", got, cam, mic));
        assertEquals("grant[" + cam + "]", got.remove(0));
        c.onPermissionRequest(want("https://evil.example/", got, cam));
        c.onPermissionRequest(want(SITE + "/", got, mic));
        assertEquals("[deny, deny]", got.toString());
        got.clear();
        screen("com.kbstar.kbbank", node("이체", 0, 800, W, 1000, false));
        assertTrue(until(() -> !s.pointer.block.isEmpty() || look()));
        c.onPermissionRequest(want(SITE + "/", got, cam));
        assertEquals("금융 앱에서는 안 준다", "[deny]", got.toString());
    }

    boolean look() {
        s.pointer.changed("com.kbstar.kbbank");
        return false;
    }

    void on2() throws Exception {
        post("{\"type\":\"ready\",\"ok\":true}");
        assertTrue(until(() -> sent("window.handStart({keys:true,side:true,snap:true})")));
        post("{\"type\":\"hand\",\"on\":true}");
    }

    // ---------- 점 ----------

    @Test
    public void 점은_말한_자리에_뜨고_손가락을_막지_않으며_손이_없으면_사라진다() throws Exception {
        on();
        post("{\"type\":\"move\",\"x\":0.5,\"y\":0.25,\"s\":\"point\"}");
        assertNotNull(s.pointer.dot().v);
        WindowManager.LayoutParams d = s.pointer.dot().at;
        assertEquals(W / 2, d.x + d.width / 2);
        assertEquals(H / 4, d.y + d.height / 2);
        assertTrue((d.flags & WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE) != 0 && (d.flags & WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE) != 0);
        post("{\"type\":\"move\",\"x\":0.5,\"y\":0.25,\"s\":\"pause\"}");
        assertTrue(s.pointer.dot().v.getAlpha() < 0.5f);
        post("{\"type\":\"move\",\"s\":\"none\"}");
        assertNull(s.pointer.dot().v);
        post("{\"type\":\"move\",\"x\":0.5,\"y\":0.25,\"s\":\"pinch\"}");
        post("{\"type\":\"hand\",\"on\":false,\"why\":\"끄기\"}");
        assertNull("카메라가 꺼지면 점도", s.pointer.dot().v);
        WindowTest.idle(3000);
        assertFalse("[끄기]를 누르시면 창도 닫힌다", s.pointer.up);
        assertTrue(web().dead);
    }

    @Test
    public void 집기로_바뀌어도_점의_가운데는_그대로() throws Exception {
        on();
        for (String st : new String[]{"point", "pinch", "scroll", "pause", "pinch", "point"}) {
            post("{\"type\":\"move\",\"x\":0.3,\"y\":0.6,\"s\":\"" + st + "\"}");
            WindowManager.LayoutParams d = s.pointer.dot().at;
            assertEquals(st, Math.round(W * 0.3), d.x + d.width / 2, 1);
            assertEquals(st, Math.round(H * 0.6), d.y + d.height / 2, 1);
            assertEquals(1f, s.pointer.dot().v.getScaleX(), 0);
            assertEquals(1f, s.pointer.dot().v.getScaleY(), 0);
        }
    }

    @Test
    public void 로그인_화면이_대신_나오면_30초를_기다리지_않고_알린다() throws Exception {
        WindowTest.Web.hand = "undefined";
        s.pointer(true);
        WindowTest.idle(0);
        android.webkit.WebView w = s.pointer.web;
        android.webkit.WebViewClient c = (android.webkit.WebViewClient) shadowOf(w).getWebViewClient();
        c.onPageFinished(w, w.getUrl());
        WindowTest.idle(500);
        assertTrue("늦게 생기는 함수일 수 있어 잠깐은 더 본다", s.pointer.up);
        for (int i = 0; i < 5; i++) WindowTest.idle(700);
        assertFalse(s.pointer.up);
        assertTrue(balloon(), balloon().contains("로그인"));
        WindowTest.Web.hand = "function";
        CoachService.handSeen(app, true); // 다른 시험의 가짜 서버가 /hand 에 404 를 답해 두었을 수 있다
        s.pointer(true);
        WindowTest.idle(0);
        w = s.pointer.web;
        ((android.webkit.WebViewClient) shadowOf(w).getWebViewClient()).onPageFinished(w, w.getUrl());
        for (int i = 0; i < 5; i++) WindowTest.idle(700);
        assertTrue("손동작 화면이면 그대로", s.pointer.up);
    }

    @Test
    public void 손_인식_파일을_받는_동안은_2분을_세지_않는다() throws Exception {
        s.pointer(true);
        WindowTest.idle(0);
        post("{\"type\":\"ready\",\"ok\":true}");
        assertTrue(until(() -> sent("window.handStart({keys:true,side:true,snap:true})")));
        for (int i = 0; i < 200; i++) WindowTest.idle(1000);
        assertTrue(s.pointer.up);
        post("{\"type\":\"hand\",\"on\":true}");
        for (int i = 0; i < 100; i++) WindowTest.idle(1000);
        assertTrue("켜진 때부터 센다", s.pointer.up);
    }

    @Test
    public void 자비스가_말을_읽어_켜고_끈다() throws Exception {
        java.lang.reflect.Method m = CoachService.class.getDeclaredMethod("handSaid", String.class, boolean.class);
        m.setAccessible(true);
        CoachService.handSeen(app, false);
        java.lang.reflect.Field talk = WindowTest.field(CoachService.class, "talk");
        talk.set(s, true);
        java.lang.reflect.Field me = WindowTest.field(CoachService.class, "instance");
        me.set(null, s); // 앱에서는 서비스가 연결될 때 채워진다
        try {
            m.invoke(s, "손으로 할래", true);
        } finally {
            me.set(null, null);
        }
        WindowTest.idle(0);
        assertTrue(s.pointer != null && s.pointer.up);
        assertFalse("듣는 창이 손동작 위에 다시 뜨지 않게", (Boolean) talk.get(s));
        m.invoke(s, "그만할래", false);
        WindowTest.idle(0);
        assertFalse(s.pointer.up);
        config(false); // 카메라를 뺀 되돌릴 판
        m.invoke(s, "손으로 할래", true);
        WindowTest.idle(0);
        assertFalse(s.pointer.up);
        assertTrue(balloon(), balloon().contains("들어 있지 않아요"));
    }

    // ---------- 홈·뒤로·최근 앱 ----------

    void key(Object id, String name) throws Exception {
        post("{\"type\":\"key\",\"id\":" + (id instanceof String ? "\"" + id + "\"" : id) + ",\"name\":\"" + name + "\"}");
    }

    void snap(int id, String name) throws Exception {
        post("{\"type\":\"snap\",\"id\":" + id + ",\"n\":" + (name.equals("ask") ? 2 : 1) + ",\"name\":\"" + name + "\"}");
    }

    String opened() {
        android.content.Intent i = shadowOf(app).getNextStartedActivity();
        return i == null ? "" : i.getComponent().getShortClassName().replaceAll(".*\\.", "");
    }

    @Test
    public void 한_번_튕기면_시키기_두_번은_자비스에게_묻기() throws Exception {
        on();
        opened();
        snap(31, "order");
        assertTrue(until(() -> answered(31, true, "시키기")));
        assertEquals("CoachAskActivity", opened());
        assertTrue("손동작은 그대로", s.pointer.up);
        assertEquals("아무것도 누르지 않는다", 0, gestures());
        assertEquals(0, did().size());
        snap(31, "order");
        WindowTest.idle(500);
        assertEquals("같은 번호는 한 번만", "", opened());
        CoachService.prefs(app).edit().putString(CoachJarvis.KEY, "/coach").apply();
        snap(32, "ask");
        assertTrue(until(() -> answered(32, true, "자비스에게 묻기")));
        assertEquals("CoachJarvisActivity", opened());
    }

    @Test
    public void 튕기기를_받지_않는_때() throws Exception {
        on();
        opened();
        int id = 40;
        CoachService.askMic(true);
        snap(++id, "order");
        final int a = id;
        assertTrue(until(() -> answered(a, false, "이미 듣는 중")));
        CoachService.askMic(false);
        CoachJarvisActivity.ears = true;
        snap(++id, "order");
        final int b = id;
        assertTrue(until(() -> answered(b, false, "이미 듣는 중")));
        CoachJarvisActivity.ears = false;
        WindowTest.field(CoachService.class, "planRunning").set(s, true);
        snap(++id, "ask");
        final int c = id;
        assertTrue(until(() -> answered(c, false, "하는 중")));
        WindowTest.field(CoachService.class, "planRunning").set(s, false);
        WindowTest.field(CoachService.class, "confirmQ").set(s, new java.util.concurrent.ArrayBlockingQueue<Boolean>(1));
        snap(++id, "order");
        final int d = id;
        assertTrue(until(() -> answered(d, false, "확인 카드")));
        WindowTest.field(CoachService.class, "confirmQ").set(s, null);
        android.media.AudioManager am = (android.media.AudioManager) app.getSystemService(android.content.Context.AUDIO_SERVICE);
        am.setMode(android.media.AudioManager.MODE_IN_CALL);
        snap(++id, "order");
        final int e = id;
        assertTrue(until(() -> answered(e, false, "전화 중")));
        am.setMode(android.media.AudioManager.MODE_NORMAL);
        screen("com.kbstar.kbbank", node("이체", 0, 800, W, 1000, false));
        String no = s.pointSnap("order", android.os.SystemClock.elapsedRealtime());
        assertTrue(no, no.contains("금융"));
        screen("com.example.shop", node("비밀번호", 0, 800, W, 1000, true));
        no = s.pointSnap("order", android.os.SystemClock.elapsedRealtime());
        assertTrue(no, no.contains("비밀번호"));
        WindowTest.idle(100);
        assertEquals("하나도 열리지 않았다", "", opened());
    }

    String keyNow(String name) {
        return s.pointKey(name, android.os.SystemClock.elapsedRealtime());
    }

    @Test
    public void 폰이_버벅여_밀린_것은_버린다() throws Exception {
        on();
        long now = android.os.SystemClock.elapsedRealtime();
        WindowTest.idle(4500);
        assertTrue(s.pointKey("back", now).contains("늦어서"));
        assertTrue(did().isEmpty());
        assertEquals("", s.pointKey("back", now + 3000));
        assertEquals(1, did().size());
    }

    List<Integer> did() {
        return shadowOf(s).getGlobalActionsPerformed();
    }

    static final int HOME = CoachService.GLOBAL_ACTION_HOME, BACK = CoachService.GLOBAL_ACTION_BACK, RECENTS = CoachService.GLOBAL_ACTION_RECENTS;

    @Test
    public void 홈_뒤로_최근_앱을_하고_무엇을_했는지_점_옆에_보인다() throws Exception {
        on();
        post("{\"type\":\"move\",\"x\":0.4,\"y\":0.6,\"s\":\"pause\"}");
        String[][] all = {{"home", "홈"}, {"back", "뒤로"}, {"recents", "최근 앱"}};
        for (int i = 0; i < 3; i++) {
            final int id = 10 + i;
            key(id, all[i][0]);
            String label = all[i][1];
            assertTrue(label, until(() -> answered(id, true, "\"label\":\"" + label + "\"")));
            assertEquals(i + 1, did().size());
            assertEquals(label, s.pointer.tag.getText().toString());
            WindowManager.LayoutParams p = (WindowManager.LayoutParams) s.pointer.tag.getLayoutParams();
            assertTrue("손가락을 막지 않는다", (p.flags & WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE) != 0);
            assertTrue("점 오른쪽 옆", p.x > W * 0.4 && p.x < W * 0.4 + 80 && p.y < H * 0.6 && p.y + p.height > H * 0.6);
            assertTrue("손동작은 계속 켜져 있다", s.pointer.up && s.pointer.dot().v != null);
        }
        assertEquals(Arrays.asList(HOME, BACK, RECENTS), did());
        WindowTest.idle(1500);
        assertNull("글자는 잠깐만", s.pointer.tag);
        assertEquals("화면을 누르지는 않는다", 0, gestures());
        tap(20, 0.5, yy(900));
        pressed(1);
        assertTrue("이어서 누르기", until(() -> answered(20, true, "다음")));
    }

    @Test
    public void 글자는_화면_밖이나_카메라_표시_위로_가지_않는다() throws Exception {
        on();
        double[][] at = {{0.99, 0.5}, {0.5, 0.0}, {0.0, 1.0}, {0.3, 0.06}};
        for (int i = 0; i < at.length; i++) {
            final int id = i;
            post("{\"type\":\"move\",\"x\":" + at[i][0] + ",\"y\":" + at[i][1] + ",\"s\":\"pause\"}");
            key(id, "recents");
            assertTrue(until(() -> answered(id, true, "최근 앱")));
            WindowManager.LayoutParams p = (WindowManager.LayoutParams) s.pointer.tag.getLayoutParams();
            Rect r = new Rect(p.x, p.y, p.x + p.width, p.y + p.height);
            assertTrue(r + "", r.left >= 0 && r.top >= 0 && r.right <= W && r.bottom <= H);
            assertFalse(r + "", Rect.intersects(r, s.pointer.at()));
        }
    }

    @Test
    public void 같은_번호는_한_번만_모르는_이름은_무시한다() throws Exception {
        on();
        key(5, "home");
        assertTrue(until(() -> answered(5, true, "홈")));
        key(5, "home");
        key(5, "back");
        key(6, "power");
        key(7, "");
        post("{\"type\":\"key\",\"name\":\"home\"}");
        Thread.sleep(150);
        WindowTest.idle(0);
        assertEquals(1, did().size());
        post("{\"type\":\"hand\",\"on\":true}"); // 카메라를 새로 켜면 번호가 처음부터일 수 있다
        key(5, "back");
        assertTrue(until(() -> did().size() == 2));
    }

    @Test
    public void 승인_카드가_떠_있으면_홈도_뒤로도_하지_않는다() throws Exception {
        screen("com.example.shop", node("삭제", 0, 800, W, 1000, false));
        on();
        tap(1, 0.5, yy(900));
        assertTrue(until(() -> WindowTest.field(CoachService.class, "confirmQ").get(s) != null && balloon().contains("누르기 승인")));
        for (String k : new String[]{"home", "back", "recents"}) {
            key(k + "1", k);
            assertFalse("직접 불러도", keyNow(k).isEmpty());
        }
        assertTrue(until(() -> answered2("home1") && answered2("back1") && answered2("recents1")));
        assertTrue("카드는 그대로", WindowTest.field(CoachService.class, "confirmQ").get(s) != null);
        assertTrue(did().isEmpty() && gestures() == 0);
        assertNull(s.pointer.tag);
        press("누르기 승인"); // 손가락으로
        pressed(1);
    }

    boolean answered2(String id) {
        for (String x : new ArrayList<>(web().scripts)) if (x.contains("handResult") && x.contains("\"id\":\"" + id + "\"") && x.contains("\"ok\":false")) return true;
        return false;
    }

    @Test
    public void 금융_앱_비밀번호_칸_잠금_화면에_늦게_온_것은_버린다() throws Exception {
        on();
        screen("com.kbstar.kbbank", node("이체", 0, 800, W, 1000, false));
        assertFalse("앱이 아직 못 알아챘어도", keyNow("home").isEmpty());
        key(1, "home");
        assertTrue(until(() -> answered(1, false, "금융")));
        screen("com.example.shop", node("", 0, 800, W, 1000, true));
        key(2, "back");
        assertTrue(until(() -> answered(2, false, "쉬어요")));
        screen("com.example.shop", node("다음", 0, 800, W, 1000, false));
        shadowOf((android.app.KeyguardManager) app.getSystemService(android.content.Context.KEYGUARD_SERVICE)).setKeyguardLocked(true);
        for (String k : new String[]{"home", "back", "recents"}) assertTrue(keyNow(k).contains("잠금"));
        shadowOf((android.app.KeyguardManager) app.getSystemService(android.content.Context.KEYGUARD_SERVICE)).setKeyguardLocked(false);
        assertTrue(did().isEmpty());
    }

    @Test
    public void 손가락으로_만진_직후와_일하는_중에는_쉬고_허락_창에서는_뒤로를_안_한다() throws Exception {
        on();
        View root = (View) f("root");
        root.dispatchTouchEvent(MotionEvent.obtain(0, 0, MotionEvent.ACTION_OUTSIDE, 0, 0, 0));
        key(1, "home");
        assertTrue(until(() -> answered(1, false, "손가락")));
        WindowTest.idle(1100);
        java.lang.reflect.Field run = WindowTest.field(CoachService.class, "planRunning");
        run.set(s, true);
        assertTrue(keyNow("home").contains("하는 중"));
        run.set(s, false);
        screen("com.google.android.permissioncontroller", node("허용", 0, 800, W, 1000, false));
        assertFalse(keyNow("back").isEmpty());
        assertTrue(did().isEmpty());
        screen("com.example.shop", node("다음", 0, 800, W, 1000, false));
        key(2, "home");
        assertTrue(until(() -> answered(2, true, "홈")));
        s.pointer(false);
        assertNull("끄면 글자도", s.pointer.tag);
        assertFalse("꺼진 뒤에 온 것", keyNow("home").isEmpty());
        assertEquals(1, did().size());
    }

    // ---------- 옆 화면 (1.64) ----------

    void side(int id, int dx, double x, double y) throws Exception {
        post("{\"type\":\"side\",\"id\":" + id + ",\"dx\":" + dx + ",\"x\":" + x + ",\"y\":" + y + "}");
    }

    final List<Integer> acts = new ArrayList<>();

    /** 옆이나 위아래로 움직이는 칸. */
    AccessibilityNodeInfo box(String cls, AccessibilityNodeInfo.AccessibilityAction... can) {
        AccessibilityNodeInfo n = node("", 0, 300, W, 1200, false);
        n.setClickable(false);
        n.setScrollable(true);
        n.setClassName(cls);
        for (AccessibilityNodeInfo.AccessibilityAction a : can) n.addAction(a);
        shadowOf(n).setOnPerformActionListener((a, b) -> {
            acts.add(a);
            return true;
        });
        return n;
    }

    static final AccessibilityNodeInfo.AccessibilityAction NEXT = AccessibilityNodeInfo.AccessibilityAction.ACTION_PAGE_RIGHT, PREV = AccessibilityNodeInfo.AccessibilityAction.ACTION_PAGE_LEFT,
            FWD = AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD, BWD = AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD;

    String sideNow(int dx) {
        return s.pointSide(0.5, 0.45, dx, android.os.SystemClock.elapsedRealtime());
    }

    @Test
    public void 옆으로_넘어가는_칸은_그_칸의_동작으로_한_장_넘긴다() throws Exception {
        screen("com.example.shop", box("android.view.View", NEXT, PREV, FWD, BWD));
        on();
        post("{\"type\":\"move\",\"x\":0.5,\"y\":0.45,\"s\":\"scroll\"}");
        side(1, -1, 0.5, 0.45);
        assertTrue(until(() -> answered(1, true, "\"label\":\"다음 화면\"")));
        assertEquals("다음 화면", s.pointer.tag.getText().toString());
        side(1, -1, 0.5, 0.45); // 같은 번호
        side(2, 1, 0.5, 0.45);
        assertTrue(until(() -> answered(2, true, "\"label\":\"앞 화면\"")));
        assertEquals(Arrays.asList(NEXT.getId(), PREV.getId()), acts);
        assertEquals("손가락 흉내는 없다", 0, gestures());
        acts.clear();
        screen("com.example.shop", box("android.widget.HorizontalScrollView", AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_RIGHT, FWD));
        assertEquals("", sideNow(-1));
        assertFalse("앞으로는 더 없다", sideNow(1).isEmpty());
        screen("com.example.shop", box("androidx.viewpager.widget.ViewPager", FWD, BWD)); // 옛 방식의 쪽
        assertEquals("", sideNow(1));
        assertEquals(Arrays.asList(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_RIGHT.getId(), BWD.getId()), acts);
    }

    @Test
    public void 목록에서는_옆으로_밀지_않는다() throws Exception { // 전화·문자·삭제가 되는 곳
        on();
        AccessibilityNodeInfo list = box("androidx.recyclerview.widget.RecyclerView", FWD, BWD);
        list.setCollectionInfo(AccessibilityNodeInfo.CollectionInfo.obtain(40, 1, false));
        screen("com.example.mail", list);
        side(1, -1, 0.5, 0.45);
        assertTrue(until(() -> answered(1, false, "여기는 옆으로 넘길 화면이 없어요")));
        screen("com.example.shorts", box("androidx.viewpager.widget.ViewPager", FWD, BWD, AccessibilityNodeInfo.AccessibilityAction.ACTION_PAGE_DOWN)); // 위아래로 넘기는 영상
        assertFalse(sideNow(-1).isEmpty());
        AccessibilityNodeInfo bar = box("android.widget.SeekBar", NEXT, PREV);
        bar.setRangeInfo(AccessibilityNodeInfo.RangeInfo.obtain(0, 0, 100, 50));
        screen("com.example.sound", bar); // 소리 막대
        assertFalse(sideNow(-1).isEmpty());
        screen("com.samsung.android.dialer", box("android.view.View", NEXT)); // 보호하는 앱은 누르기와 같이
        boolean kept = CoachPolicy.blockedForControl("com.samsung.android.dialer", "", "");
        assertEquals(kept, !sideNow(-1).isEmpty());
        assertTrue((acts.isEmpty() || !kept) && gestures() == 0);
        assertNull(s.pointer.tag);
    }

    @Test
    public void 홈_화면에서는_가장자리를_피해_한_번_민다() throws Exception {
        WindowTest.field(CoachService.class, "homeCache").set(s, "com.example.home");
        screen("com.example.home", node("전화", 0, 1300, 180, 1500, false));
        on();
        side(1, -1, 0.95, 0.5);
        RectF r = pressed(1);
        assertTrue(until(() -> answered(1, true, "다음 화면")));
        float[] a = ends(0);
        assertTrue("왼쪽으로 " + a[0] + "→" + a[2], a[0] > a[2] && a[0] <= W * 0.8f && a[2] >= W * 0.2f && a[0] - a[2] > W * 0.4f);
        assertEquals("곧게", 0, r.height(), 0.5);
        assertEquals(H * 0.5f, a[1], 3);
        Rect box = s.pointer.at();
        side(2, 1, box.left > W / 3 ? 0.02 : 0.98, box.centerY() / (double) H); // 카메라 표시 창과 같은 높이 → 비켜서
        pressed(2);
        a = ends(1);
        Rect own = s.pointer.at();
        assertTrue("오른쪽으로 " + a[1] + " " + own, a[0] < a[2] && (a[1] > own.bottom || a[1] < own.top) && a[1] >= H * 0.14f);
        assertTrue(until(() -> answered(2, true, "앞 화면")));
        screen("com.example.shop", node("다음", 0, 800, W, 1000, false));
        assertFalse("다른 앱에서는 밀지 않는다", sideNow(-1).isEmpty());
        assertEquals(2, gestures());
        WindowTest.field(CoachService.class, "homeCache").set(s, "com.android.settings"); // 앱 목록이 가려져 설정 앱을 홈이라고 답하는 폰 (에뮬레이터에서 확인)
        screen("com.android.settings", node("연결", 0, 800, W, 1000, false));
        assertEquals("여기는 옆으로 넘길 화면이 없어요", sideNow(-1));
        assertEquals("설정 목록에서는 밀지 않는다", 2, gestures());
        screen("com.sec.android.app.launcher", node("전화", 0, 1300, 180, 1500, false));
        side(3, -1, 0.5, 0.5);
        pressed(3);
        assertTrue(until(() -> answered(3, true, "다음 화면")));
    }

    float[] ends(int i) {
        Path p = shadowOf(s).getGesturesDispatched().get(i).description().getStroke(0).getPath();
        List<org.robolectric.shadows.ShadowPath.Point> l = shadowOf(p).getPoints();
        org.robolectric.shadows.ShadowPath.Point u = l.get(0), v = l.get(l.size() - 1);
        return new float[]{u.getX(), u.getY(), v.getX(), v.getY()};
    }

    @Test
    public void 옆_화면도_홈과_뒤로처럼_쉴_때는_쉰다() throws Exception {
        screen("com.example.shop", box("android.view.View", NEXT, PREV));
        on();
        long now = android.os.SystemClock.elapsedRealtime();
        WindowTest.idle(4500);
        assertTrue("밀린 것", s.pointSide(0.5, 0.45, -1, now).contains("늦어서"));
        ((View) f("root")).dispatchTouchEvent(MotionEvent.obtain(0, 0, MotionEvent.ACTION_OUTSIDE, 0, 0, 0));
        assertTrue(sideNow(-1).contains("손가락"));
        WindowTest.idle(1100);
        java.lang.reflect.Field run = WindowTest.field(CoachService.class, "planRunning"), q = WindowTest.field(CoachService.class, "confirmQ");
        run.set(s, true);
        assertTrue(sideNow(-1).contains("하는 중"));
        run.set(s, false);
        q.set(s, new java.util.concurrent.ArrayBlockingQueue<Boolean>(1));
        assertTrue(sideNow(-1).contains("확인 카드"));
        q.set(s, null);
        screen("com.kbstar.kbbank", box("android.view.View", NEXT, PREV));
        assertTrue(sideNow(-1).contains("금융"));
        assertTrue(acts.isEmpty() && gestures() == 0);
        screen("com.example.shop", box("android.view.View", NEXT, PREV));
        assertEquals("", sideNow(-1));
    }

    // ---------- 가리키며 말하기 (1.64) ----------

    void move(double x, double y, String st) throws Exception {
        post("{\"type\":\"move\",\"x\":" + x + ",\"y\":" + y + ",\"s\":\"" + st + "\"}");
    }

    CoachPoint.Aim take() throws Exception {
        Method m = CoachService.class.getDeclaredMethod("takeAim");
        m.setAccessible(true);
        return (CoachPoint.Aim) m.invoke(s);
    }

    void finger() throws Exception {
        long up = android.os.SystemClock.uptimeMillis();
        ((View) f("root")).dispatchTouchEvent(MotionEvent.obtain(up, up, MotionEvent.ACTION_OUTSIDE, 0, 0, 0));
    }

    @Test
    public void 말씀을_시작하신_순간의_자리를_기억하고_고리를_잠깐_보인다() throws Exception {
        on();
        CoachService.askMic(true);
        move(0.25, 0.4, "point");
        CoachService.speechBegan();
        assertTrue("고리", s.pointer.ring != null && (((WindowManager.LayoutParams) s.pointer.ring.getLayoutParams()).flags & WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE) != 0);
        move(0.8, 0.8, "point"); // 말씀하시는 동안 흔들림
        CoachService.speechBegan();
        tap(1, 0.5, yy(900));
        assertTrue("가리키다 집어도 누르지 않는다", until(() -> answered(1, false, "말씀하시는 동안")));
        side(2, -1, 0.5, 0.5);
        post("{\"type\":\"scroll\",\"x\":0.5,\"y\":0.5,\"dy\":-0.3}");
        assertTrue(until(() -> answered(2, false, "말씀하시는 동안")));
        assertEquals(0, gestures());
        CoachPoint.Aim a = take();
        CoachService.askMic(false);
        assertEquals("{\"x\":" + CoachPoint.px(0.25, W) + ",\"y\":" + CoachPoint.px(0.4, H) + "}", a.json().toString());
        assertEquals("com.example.shop", a.pkg);
        assertNull("한 번만 쓴다", take());
        WindowTest.idle(2100);
        assertNull("고리는 잠깐만", s.pointer.ring);
        tap(3, 0.5, yy(900));
        pressed(1);
        assertTrue("말씀이 끝나면 다시 누른다", until(() -> answered(3, true, "다음")));
        assertFalse("기록에 자리는 없다", String.join("\n", CoachLog.all(app)).contains("" + CoachPoint.px(0.4, H)));
    }

    @Test
    public void 점이_안_보였으면_가리킨_자리도_없다() throws Exception {
        CoachService.askMic(true);
        CoachService.speechBegan(); // 손동작을 안 켬
        assertNull(take());
        CoachService.askMic(false);
        on();
        move(0.25, 0.4, "point");
        post("{\"type\":\"move\",\"s\":\"none\"}");
        CoachService.askMic(true);
        CoachService.speechBegan();
        move(0.25, 0.4, "point"); // 말씀 도중에야 보임
        CoachService.speechBegan();
        assertNull(take());
        assertNull(s.pointer.ring);
        CoachService.askMic(false);
        CoachService.askMic(true);
        CoachService.speechBegan();
        CoachService.askMic(false);
        WindowTest.idle(6000);
        assertNull("오래된 자리는 쓰지 않는다", take());
    }

    @Test
    public void 손가락으로_단추를_누르셔서_점이_물러난_때는_누르시기_직전_자리() throws Exception {
        on();
        for (int i = 0; i < 4; i++) {
            move(0.25, 0.4 + i * 0.001, "point");
            WindowTest.idle(80);
        }
        finger();
        move(0, 0, "block"); // 화면이 1.2초 물러난다
        WindowTest.idle(300);
        CoachPoint.Aim a = s.pointer.aim(true);
        assertNotNull(a);
        assertEquals(H * 0.403, a.y, 3);
        assertEquals(CoachPoint.px(0.25, W), a.x);
        assertNotNull("✨ 도", s.pointer.aim(false));
        WindowTest.idle(1500);
        assertNull("한참 전 것은 아니다", s.pointer.aim(true));
        for (int i = 0; i < 4; i++) { // 화면을 만지러 오는 손이 카메라 앞을 지나감
            move(0.2 + i * 0.15, 0.4, "point");
            WindowTest.idle(60);
        }
        finger();
        move(0, 0, "block");
        assertNull(s.pointer.aim(true));
    }

    // ---------- 뒤로 갈수록 끊기던 것 (1.64) ----------

    int times(String js) {
        int n = 0;
        for (String x : new ArrayList<>(web().scripts)) if (x.contains(js)) n++;
        return n;
    }

    @Test
    public void 막지_않은_화면이_여러_번_바뀌어도_카메라를_다시_켜라고_하지_않는다() throws Exception {
        on();
        for (int i = 0; i < 6; i++) {
            screen("com.example.app" + i, node("다음", 0, 800, W, 1000, false));
            s.pointer.changed("com.example.app" + i);
            Thread.sleep(30);
            WindowTest.idle(500);
        }
        assertEquals(0, times("handBlock"));
        screen("com.kbstar.kbbank", node("이체", 0, 800, W, 1000, false));
        s.pointer.changed("com.kbstar.kbbank");
        shadowOf(s).setWindows(new ArrayList<>()); // 화면이 넘어가는 순간: 아무것도 안 읽힘
        s.pointer.changed(null);
        for (int i = 0; i < 2; i++) {
            s.pointer.changed("com.example.next");
            Thread.sleep(40);
            WindowTest.idle(0);
        }
        assertEquals("못 읽은 것을 '이제 괜찮다'로 알지 않는다", 0, times("handBlock(false)"));
        screen("com.example.shop", node("다음", 0, 800, W, 1000, false));
        s.pointer.changed("com.example.shop");
        assertTrue(until(() -> times("handBlock(false)") == 1));
        assertEquals(1, times("handBlock(true"));
        assertEquals("handStart 는 한 번", 1, times("window.handStart("));
    }

    @Test
    public void 앱이_누른_소식이_늦게_와도_찰스님_손가락으로_알지_않는다() throws Exception {
        on();
        tap(1, 0.5, yy(900));
        assertTrue(until(() -> gestures() == 1));
        long up = android.os.SystemClock.uptimeMillis();
        MotionEvent own = MotionEvent.obtain(up, up, MotionEvent.ACTION_OUTSIDE, 0, 0, 0);
        pressed(1);
        assertTrue(until(() -> answered(1, true, "다음")));
        WindowTest.idle(900); // 폰이 바빠 이제야 온다
        ((View) f("root")).dispatchTouchEvent(own);
        assertFalse(sent("handTouched"));
        assertFalse(s.pointer.justTouched());
        finger();
        assertTrue("찰스님 손가락은 바로", sent("handTouched"));
        assertTrue(s.pointer.justTouched());
    }

    @Test
    public void 점_소식이_몰려도_마지막_것만_그린다() throws Exception {
        on();
        Object host = web().bridge.get(CoachJarvis.RAW);
        Method m = host.getClass().getDeclaredMethod("post", String.class, String.class);
        m.setAccessible(true);
        for (int i = 0; i <= 200; i++) m.invoke(host, f("token"), "{\"type\":\"move\",\"x\":" + i / 250.0 + ",\"y\":0.5,\"s\":\"point\"}");
        WindowTest.idle(0);
        assertEquals("한 번만", 1, f("moves"));
        WindowManager.LayoutParams d = s.pointer.dot().at;
        assertEquals(CoachPoint.px(0.8, W), d.x + d.width / 2);
    }

    @Test
    public void 점은_따로_도는_스레드에서_그리고_끄면_지운다() throws Exception {
        CoachPointer.paintOn = null;
        on();
        move(0.5, 0.5, "point");
        CoachPointer.Dot d = s.pointer.dot();
        assertTrue(d.h.getLooper() != android.os.Looper.getMainLooper());
        assertTrue("화면 스레드가 바빠도 그려진다", until(() -> d.v != null));
        s.pointer.close("");
        assertTrue(until(() -> d.v == null && !d.h.getLooper().getThread().isAlive()));
    }

    @Test
    public void 껐다_켤_때마다_앞의_화면은_버린다() throws Exception {
        for (int i = 0; i < 5; i++) {
            on();
            s.pointer(false);
            assertTrue(sent("handStop") && web().dead);
        }
        on();
        int live = 0;
        for (WindowTest.Web w : WindowTest.webs) if (!w.dead) live++;
        assertEquals(1, live);
    }

    @Test
    public void 폰이_뜨거우면_한_번만_알리고_기능은_그대로() throws Exception {
        android.os.PowerManager p = (android.os.PowerManager) app.getSystemService(android.content.Context.POWER_SERVICE);
        on();
        for (int i = 0; i < 12; i++) {
            move(0.5, 0.5 + i * 0.001, "point");
            WindowTest.idle(1000);
        }
        assertNull(s.pointer.tag);
        shadowOf(p).setCurrentThermalStatus(android.os.PowerManager.THERMAL_STATUS_MODERATE);
        int told = 0;
        boolean was = false;
        for (int i = 0; i < 40; i++) {
            move(0.5, 0.5 + i * 0.001, "point");
            WindowTest.idle(1000);
            boolean is = s.pointer.tag != null;
            if (is && !was) {
                told++;
                assertTrue(s.pointer.tag.getText().toString().contains("뜨거워"));
            }
            was = is;
        }
        assertEquals(1, told);
        assertTrue(s.pointer.up);
        tap(1, 0.5, yy(900));
        pressed(1);
    }

    // ---------- 스위치 상태 (1.64) ----------

    @Test
    public void 켜고_끄는_칸에만_상태를_붙인다() throws Exception {
        AccessibilityNodeInfo sw = node("", 600, 800, W, 900, false), row = node("절전 모드", 0, 800, 600, 900, false);
        sw.setClickable(false);
        sw.setCheckable(true);
        sw.setClassName("android.widget.Switch");
        screen("com.android.settings", row, sw);
        CoachService.Screen a = s.capture(null, false);
        assertEquals("이름 없는 스위치도 남긴다", 2, a.nodes.length());
        assertFalse("다른 칸에는 붙이지 않는다", a.nodes.getJSONObject(0).has("checked"));
        assertEquals(Boolean.FALSE, a.nodes.getJSONObject(1).get("checked"));
        assertEquals("[600,800," + W + ",900]", a.nodes.getJSONObject(1).getJSONArray("bounds").toString());
        sw.setChecked(true);
        screen("com.android.settings", row, sw);
        CoachService.Screen b = s.capture(null, false);
        assertEquals(Boolean.TRUE, b.nodes.getJSONObject(1).get("checked"));
        assertFalse("글이 같아도 바뀐 화면으로 안다", a.sig.equals(b.sig));
        screen("com.kbstar.kbbank", row, sw);
        assertTrue("금융 앱은 하나도 안 읽는다", s.capture(null, false).blocked && s.capture(null, true).nodes.length() == 0);
    }

    // ---------- 누르기 ----------

    AccessibilityNodeInfo on(AccessibilityNodeInfo n) {
        n.setEnabled(true);
        return n;
    }

    @Test
    public void 조금_빗나가면_가까운_단추로_맞춘다() throws Exception { // xhdpi: 24dp = 48px
        screen("com.example.shop", on(node("다음", 100, 800, 400, 900, false)), on(node("이전", 100, 960, 400, 1060, false)));
        on();
        tap(1, 250.0 / W, yy(925)); // 다음에서 25, 이전에서 35
        RectF r = pressed(1);
        assertEquals(250, r.left, 2);
        assertTrue("단추 안쪽 " + r, r.top >= 800 && r.top < 895);
        assertTrue(until(() -> answered(1, true, "다음")));
        tap(2, 250.0 / W, yy(1200)); // 멀면 그 자리 그대로
        r = pressed(2);
        assertEquals(1200, r.top, 2);
    }

    @Test
    public void 승인이_필요한_단추나_꺼진_단추로는_맞추지_않는다() throws Exception {
        screen("com.example.shop", on(node("삭제", 100, 800, 400, 900, false)), node("다음", 500, 800, 700, 900, false));
        on();
        tap(1, 250.0 / W, yy(925));
        assertTrue("'삭제'가 있는 화면의 빈 곳은 여쭌다", until(() -> WindowTest.field(CoachService.class, "confirmQ").get(s) != null && balloon().contains("누르기 승인")));
        assertFalse("삭제로 맞추지 않음", balloon().contains("'삭제'"));
        assertEquals(0, gestures());
        press("누르기 승인");
        RectF r = pressed(1);
        assertEquals("승인하셔도 가리키신 빈 자리 그대로", 925, r.top, 2);
        assertTrue(until(() -> answered(1, true, "")));
        screen("com.example.shop", node("다음", 500, 800, 700, 900, false));
        tap(2, 600.0 / W, yy(925));
        r = pressed(2);
        assertEquals("꺼진 단추", 925, r.top, 2);
    }

    @Test
    public void 보통_단추는_그_자리를_한_번_누르고_이름을_돌려준다() throws Exception {
        on();
        tap(1, 0.5, yy(900));
        RectF r = pressed(1);
        assertEquals(W / 2f, r.left, 2);
        assertEquals(900, r.top, 2);
        assertTrue(until(() -> answered(1, true, "다음")));
        assertEquals(1, gestures());
    }

    @Test
    public void 폰이_거절한_것과_확인이_늦은_것을_가른다() throws Exception {
        on();
        tap(1, 0.5, yy(900));
        assertTrue(until(() -> gestures() == 1));
        org.robolectric.shadows.ShadowAccessibilityService.GestureDispatch d = shadowOf(s).getGesturesDispatched().get(0);
        d.callback().onCancelled(d.description());
        assertTrue(until(() -> answered(1, false, "누르지 못했어요")));
        String[] why = {null};
        Thread t = new Thread(() -> why[0] = s.pointPress(0.5, yy(900), new String[1]));
        t.start();
        assertTrue(until(() -> why[0] != null) || until(() -> why[0] != null)); // 앱은 3초, until 은 2초
        assertTrue("답이 없으면 '못 눌렀다'고 하지 않는다: " + why[0], why[0].contains("확인이 늦어요"));
        assertEquals("다시 누르지도 않는다", 2, gestures());
    }

    @Test
    public void 보내기_단추는_카드를_손가락으로_승인해야_누른다() throws Exception {
        screen("com.example.shop", node("보내기", 0, 800, W, 1000, false));
        on();
        tap(1, 0.5, yy(900));
        assertTrue(until(() -> WindowTest.field(CoachService.class, "confirmQ").get(s) != null && balloon().contains("누르기 승인")));
        assertTrue(balloon().contains("보내기"));
        tap(2, 0.5, yy(900));
        assertTrue("카드가 떠 있는 동안 손동작 누르기는 모두 거절", until(() -> answered(2, false, "하는 중")));
        assertFalse(s.pointPress(0.5, 0.5, new String[1]).isEmpty());
        assertEquals(0, gestures());
        press("누르기 승인");
        pressed(1);
        assertTrue(until(() -> answered(1, true, "보내기")));
    }

    @Test
    public void 승인하지_않으시거나_그사이_화면이_바뀌면_안_누른다() throws Exception {
        screen("com.example.shop", node("삭제", 0, 800, W, 1000, false));
        on();
        tap(1, 0.5, yy(900));
        assertTrue(until(() -> balloon().contains("누르기 승인")));
        press("취소");
        assertTrue(until(() -> answered(1, false, "승인하지 않으셔서")));
        tap(2, 0.5, yy(900));
        assertTrue(until(() -> balloon().contains("누르기 승인")));
        screen("com.example.shop", node("모두 삭제", 0, 800, W, 1000, false));
        press("누르기 승인");
        assertTrue(until(() -> answered(2, false, "화면이 바뀌어서")));
        assertEquals(0, gestures());
    }

    String balloon() throws Exception {
        View b = (View) WindowTest.field(CoachService.class, "balloon").get(s);
        return b == null || b.getParent() == null ? "" : WindowTest.seen(b);
    }

    void press(String t) throws Exception {
        Thread.sleep(500);
        WindowTest.idle(500); // 카드가 뜨자마자 눌린 승인은 받지 않는다
        android.view.ViewGroup b = (android.view.ViewGroup) WindowTest.field(CoachService.class, "balloon").get(s);
        View v = find(b, t);
        assertNotNull(t, v);
        v.performClick();
        WindowTest.idle(0);
    }

    View find(View v, String t) {
        if (v instanceof android.widget.TextView && v.isShown() && ((android.widget.TextView) v).getText().toString().contains(t) && v.hasOnClickListeners()) return v;
        if (v instanceof android.view.ViewGroup) for (int i = 0; i < ((android.view.ViewGroup) v).getChildCount(); i++) {
            View x = find(((android.view.ViewGroup) v).getChildAt(i), t);
            if (x != null) return x;
        }
        return null;
    }

    @Test
    public void 자판과_허락_창과_자비스_창은_손가락으로만() throws Exception {
        on();
        AccessibilityWindowInfo ime = window(AccessibilityWindowInfo.TYPE_INPUT_METHOD, "com.example.ime", new Rect(0, 1000, W, H)), shop = window(AccessibilityWindowInfo.TYPE_APPLICATION, "com.example.shop",
                new Rect(0, 0, W, H), node("다음", 0, 800, W, 1000, false));
        shadowOf(s).setWindows(new ArrayList<>(Arrays.asList(ime, shop)));
        tap(1, 0.5, yy(1200));
        assertTrue(until(() -> answered(1, false, "자판")));
        screen("com.google.android.permissioncontroller", node("허용", 0, 800, W, 1000, false));
        tap(2, 0.5, yy(900));
        assertTrue(until(() -> answered(2, false, "허락")));
        screen("com.example.shop", node("다음", 0, 0, W, H, false));
        Rect at = s.pointer.at();
        tap(3, at.centerX() / (double) W, yy(at.centerY()));
        assertTrue(until(() -> answered(3, false, "자비스 창")));
        assertEquals(0, gestures());
    }

    @Test
    public void 넘기기는_끝을_피해_한_번_민다() throws Exception {
        on();
        post("{\"type\":\"scroll\",\"x\":0.99,\"y\":0.5,\"dy\":-0.3}");
        RectF r = pressed(1);
        assertTrue(r.left < W * 0.9f);
        assertEquals(H * 0.3f, r.height(), 3);
        assertEquals(H * 0.5f, r.bottom, 3);
    }

    // ---------- 막기 ----------

    @Test
    public void 금융_앱에_들어가면_바로_카메라를_멈추고_나오면_다시() throws Exception {
        on();
        post("{\"type\":\"move\",\"x\":0.5,\"y\":0.25,\"s\":\"point\"}");
        screen("com.kbstar.kbbank", node("이체", 0, 800, W, 1000, false));
        s.pointer.changed("com.kbstar.kbbank");
        WindowTest.idle(0);
        assertTrue("훑어보기를 기다리지 않고 바로", sent("handBlock(true,\"금융·인증 앱\")"));
        assertNull(s.pointer.dot().v);
        tap(1, 0.5, yy(900));
        assertTrue(until(() -> answered(1, false, "금융")));
        assertFalse("직접 불러도 안 누른다", s.pointPress(0.5, yy(900), new String[1]).isEmpty());
        assertFalse(s.pointSwipe(0.5, 0.5, -0.3).isEmpty());
        post("{\"type\":\"hand\",\"on\":false,\"why\":\"은행 앱\"}");
        WindowTest.idle(5000);
        assertTrue("막아서 꺼진 것이면 창은 그대로", s.pointer.up);
        screen("com.example.shop", node("다음", 0, 800, W, 1000, false));
        s.pointer.changed("com.example.shop");
        assertTrue(until(() -> sent("handBlock(false)")));
        assertEquals(0, gestures());
    }

    @Test
    public void 비밀번호_칸이_보이면_멈추고_금융_앱_위에서_켜면_카메라를_안_켠다() throws Exception {
        on();
        screen("com.example.shop", node("", 0, 800, W, 1000, true));
        s.pointer.changed("com.example.shop");
        assertTrue(until(() -> sent("handBlock(true,\"비밀번호 칸\")")));
        s.pointer(false);
        assertFalse(s.pointer.up);
        s.pointer(true);
        post("{\"type\":\"ready\",\"ok\":true}");
        assertTrue(until(() -> !s.pointer.block.isEmpty()));
        assertFalse(sent("handStart"));
    }

    @Test
    public void 화면이_꺼지거나_코치를_끄면_카메라도_꺼진다() throws Exception {
        call("watchUnlock");
        on();
        app.sendBroadcast(new Intent(Intent.ACTION_SCREEN_OFF));
        WindowTest.idle(0);
        assertFalse(s.pointer.up);
        assertTrue(sent("handStop") && web().dead);
        on();
        call("removeOverlay");
        assertFalse(s.pointer.up);
        assertTrue(web().dead);
    }

    @Test
    public void 손이_2분_안_보이면_앱도_끈다() throws Exception {
        on();
        for (int i = 0; i < 100; i++) WindowTest.idle(1000);
        assertTrue(s.pointer.up);
        post("{\"type\":\"move\",\"x\":0.5,\"y\":0.25,\"s\":\"point\"}");
        for (int i = 0; i < 100; i++) WindowTest.idle(1000);
        assertTrue("보였으면 다시 센다", s.pointer.up);
        for (int i = 0; i < 40; i++) WindowTest.idle(1000);
        assertFalse(s.pointer.up);
    }

    @Test
    public void 손가락이_닿으면_물러나고_앱이_대신_누른_것은_모른_척() throws Exception {
        on();
        View root = (View) f("root");
        MotionEvent e = MotionEvent.obtain(0, 0, MotionEvent.ACTION_OUTSIDE, 0, 0, 0);
        s.pointer.own(60);
        root.dispatchTouchEvent(e);
        assertFalse(sent("handTouched"));
        WindowTest.idle(1000);
        root.dispatchTouchEvent(e);
        assertTrue(sent("handTouched"));
    }

    @Test
    public void 기록에는_자리와_단추_이름이_없다() throws Exception {
        on();
        tap(1, 0.5, yy(900));
        pressed(1);
        assertTrue(until(() -> answered(1, true, "다음")));
        String log = String.join("\n", CoachLog.all(app)).replace("다음 화면", ""); // 다른 시험의 옆 화면
        assertTrue(log.contains("손동작") && log.contains("누름"));
        assertFalse(log, log.contains("다음") || log.contains("0.5"));
    }

    @Test
    public void 다른_열쇠로_온_말은_듣지_않는다() throws Exception {
        on();
        Object host = web().bridge.get(CoachJarvis.RAW);
        Method m = host.getClass().getDeclaredMethod("post", String.class, String.class);
        m.setAccessible(true);
        m.invoke(host, "x", "{\"type\":\"tap\",\"id\":9,\"x\":0.5,\"y\":0.5}");
        WindowTest.idle(50);
        assertEquals(0, gestures());
    }
}
