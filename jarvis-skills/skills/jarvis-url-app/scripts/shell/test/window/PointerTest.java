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
        WindowTest.webs.clear();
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
        assertTrue("카메라 켜기", until(() -> sent("window.handStart()")));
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
        assertTrue(until(() -> sent("window.handStart()")));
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
        assertTrue(until(() -> sent("window.handStart()")));
        post("{\"type\":\"hand\",\"on\":true}");
    }

    // ---------- 점 ----------

    @Test
    public void 점은_말한_자리에_뜨고_손가락을_막지_않으며_손이_없으면_사라진다() throws Exception {
        on();
        post("{\"type\":\"move\",\"x\":0.5,\"y\":0.25,\"s\":\"point\"}");
        assertNotNull(s.pointer.dot);
        WindowManager.LayoutParams d = (WindowManager.LayoutParams) f("dotLp");
        assertEquals(W / 2, d.x + d.width / 2);
        assertEquals(H / 4, d.y + d.height / 2);
        assertTrue((d.flags & WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE) != 0 && (d.flags & WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE) != 0);
        post("{\"type\":\"move\",\"x\":0.5,\"y\":0.25,\"s\":\"pause\"}");
        assertTrue(s.pointer.dot.getAlpha() < 0.5f);
        post("{\"type\":\"move\",\"s\":\"none\"}");
        assertNull(s.pointer.dot);
        post("{\"type\":\"move\",\"x\":0.5,\"y\":0.25,\"s\":\"pinch\"}");
        post("{\"type\":\"hand\",\"on\":false,\"why\":\"끄기\"}");
        assertNull("카메라가 꺼지면 점도", s.pointer.dot);
        WindowTest.idle(3000);
        assertFalse("[끄기]를 누르시면 창도 닫힌다", s.pointer.up);
        assertTrue(web().dead);
    }

    // ---------- 누르기 ----------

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
        assertTrue("훑어보기를 기다리지 않고 바로", sent("handBlock(true,\"금융·인증 앱\")"));
        assertNull(s.pointer.dot);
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
        String log = String.join("\n", CoachLog.all(app));
        assertTrue(log.contains("손동작") && log.contains("누름"));
        assertFalse(log.contains("다음") || log.contains("0.5"));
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
