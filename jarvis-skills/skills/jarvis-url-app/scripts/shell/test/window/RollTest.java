package app.jarvis.urlapp;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.accessibilityservice.GestureDescription;
import android.app.Application;
import android.content.Context;
import android.graphics.Rect;
import android.media.AudioManager;
import android.os.PowerManager;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import android.widget.TextView;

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
import org.robolectric.shadows.ShadowAccessibilityService;

/** 1.68 부드러운 자동 스크롤 — 손가락을 어떻게 대고, 언제 멈추는지. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {34, 35}, shadows = WindowTest.Web.class, qualifiers = "w360dp-h780dp-xhdpi")
public class RollTest {
    static final String TOON = "com.example.webtoon";
    Application app;
    CoachService s;

    @Before
    public void before() throws Exception {
        app = RuntimeEnvironment.getApplication();
        WindowTest.field(CoachApi.class, "cfgCache").set(null, new JSONObject().put("_origin", WindowTest.SITE));
        s = CoachService.instance = Robolectric.buildService(CoachService.class).get();
        WindowTest.field(CoachService.class, "wm").set(s, app.getSystemService(Context.WINDOW_SERVICE));
        shadowOf(s).setCanDispatchGestures(true);
        CoachService.prefs(app).edit().remove("roll_level").putBoolean("on", true).apply();
        front(TOON);
    }

    @After
    public void after() {
        if (s.roll != null) s.roll.close("");
        CoachService.instance = null;
    }

    void front(String pkg) {
        AccessibilityNodeInfo root = AccessibilityNodeInfo.obtain();
        Rect all = new Rect(0, 0, 720, 1560);
        root.setPackageName(pkg);
        root.setBoundsInScreen(all);
        root.setVisibleToUser(true);
        AccessibilityWindowInfo w = Shadow.newInstanceOf(AccessibilityWindowInfo.class);
        shadowOf(w).setType(AccessibilityWindowInfo.TYPE_APPLICATION);
        shadowOf(w).setBoundsInScreen(all);
        shadowOf(w).setRoot(root);
        shadowOf(w).setActive(true);
        shadowOf(s).setWindows(new ArrayList<>(Arrays.asList(w)));
    }

    interface Ok {
        boolean ok() throws Exception;
    }

    boolean until(int ms, Ok k) throws Exception {
        for (long t0 = System.currentTimeMillis(); System.currentTimeMillis() - t0 < ms; Thread.sleep(15)) {
            WindowTest.idle(20);
            if (k.ok()) return true;
        }
        return false;
    }

    List<ShadowAccessibilityService.GestureDispatch> sent() {
        return shadowOf(s).getGesturesDispatched();
    }

    GestureDescription.StrokeDescription stroke(int i) {
        return sent().get(i).description().getStroke(0);
    }

    static float[] at(GestureDescription.StrokeDescription k, boolean end) {
        List<org.robolectric.shadows.ShadowPath.Point> p = shadowOf(k.getPath()).getPoints();
        org.robolectric.shadows.ShadowPath.Point q = p.get(end ? p.size() - 1 : 0);
        return new float[]{q.getX(), q.getY()};
    }

    /** n 번째 손짓이 올 때까지 기다린다 (1부터). */
    void wait(int n) throws Exception {
        boolean ok = until(4000, () -> sent().size() >= n);
        assertTrue(n + "번째 손짓 — 지금 " + sent().size() + " · 막을 까닭 '" + s.rollNo() + "' · 앞 " + s.front() + " · 막대 " + (bar() == null ? "없음" : ((TextView) ((ViewGroup) bar()).getChildAt(0)).getText()), ok);
    }

    void done(int n) {
        sent().get(n - 1).callback().onCompleted(sent().get(n - 1).description());
        WindowTest.idle(0);
    }

    void start() throws Exception {
        CoachPolicy.Action a = CoachPolicy.action(new JSONObject().put("type", "auto_scroll").put("times", 1.0).put("seconds", 1800));
        java.lang.reflect.Method m = CoachService.class.getDeclaredMethod("startRoll", double.class, int.class);
        m.setAccessible(true);
        m.invoke(s, a.times, a.seconds);
    }

    View bar() throws Exception {
        return (View) WindowTest.field(CoachScroll.class, "bar").get(s.roll);
    }

    TextView button(String name) throws Exception {
        ViewGroup b = (ViewGroup) bar();
        for (int i = 0; i < b.getChildCount(); i++) if (name.contentEquals(((TextView) b.getChildAt(i)).getText())) return (TextView) b.getChildAt(i);
        return null;
    }

    boolean says(String t) throws Exception {
        return bar() != null && ((TextView) ((ViewGroup) bar()).getChildAt(0)).getText().toString().contains(t);
    }

    void scrolled(String pkg) {
        AccessibilityEvent e = AccessibilityEvent.obtain(AccessibilityEvent.TYPE_VIEW_SCROLLED);
        e.setPackageName(pkg);
        s.onAccessibilityEvent(e);
    }

    @Test
    public void 한_획은_이어진_세_손짓이고_다음_획이_저절로_이어진다() throws Exception {
        start();
        wait(1);
        assertTrue("스크롤 소식을 받는다", (s.events() & AccessibilityEvent.TYPE_VIEW_SCROLLED) != 0);
        assertTrue("내리는 동안 화면을 켜 둔다", (((WindowManager.LayoutParams) bar().getLayoutParams()).flags & WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) != 0);
        assertTrue(stroke(0).willContinue() && stroke(0).getDuration() == 60);
        done(1);
        wait(2);
        assertTrue(stroke(1).willContinue());
        assertEquals("앞 손짓이 끝난 자리에서", at(stroke(0), true)[1], at(stroke(1), false)[1], 0.6f);
        float[] a = at(stroke(1), false), b = at(stroke(1), true);
        float dp = app.getResources().getDisplayMetrics().density;
        assertEquals("빠르기 5 = 초당 200dp", 200, (a[1] - b[1]) / dp * 1000 / stroke(1).getDuration(), 4);
        assertTrue("위아래 끝을 피한다", at(stroke(0), false)[1] <= 1560 * 0.81f && b[1] >= 1560 * 0.19f);
        assertEquals("똑바로", a[0], b[0], 0.1f);
        done(2);
        wait(3);
        assertFalse("뗀다", stroke(2).willContinue());
        assertTrue("넘어가지 않게 잠깐 멈춘 뒤", stroke(2).getDuration() >= 100 && at(stroke(2), false)[1] - at(stroke(2), true)[1] <= 1.1f);
        scrolled(TOON);
        done(3);
        wait(4);
        assertTrue(stroke(3).willContinue() && s.roll.running());
    }

    @Test
    public void 손가락이_닿으면_멈추고_이어서를_누르면_다시() throws Exception {
        start();
        wait(1);
        done(1);
        wait(2);
        sent().get(1).callback().onCancelled(sent().get(1).description());
        assertTrue(!s.roll.running() && s.roll.isOn() && says("멈춤"));
        assertFalse(until(1500, () -> sent().size() > 2));
        assertFalse("멈춘 동안은 화면을 붙잡지 않는다", (((WindowManager.LayoutParams) bar().getLayoutParams()).flags & WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) != 0);
        button("▶").performClick();
        wait(3);
        assertTrue(s.roll.running());
    }

    @Test
    public void 획_사이에_닿아도_멈추고_제_손가락에는_멈추지_않는다() throws Exception {
        start();
        wait(1);
        s.roll.touched(SystemClock.uptimeMillis(), false); // 끌기를 시작하는 제 손가락
        assertTrue(s.roll.running());
        done(1);
        wait(2);
        WindowTest.idle(100);
        s.roll.touched(SystemClock.uptimeMillis(), false);
        assertFalse(s.roll.running());
        done(2);
        wait(3);
        assertFalse("대고 있던 손가락을 뗀다", stroke(2).willContinue());
        assertFalse(until(1000, () -> sent().size() > 3));
    }

    @Test
    public void 빠르기_단추는_바로_이어서_내리고_기억한다() throws Exception {
        start();
        wait(1);
        done(1);
        wait(2);
        WindowTest.idle(100);
        s.roll.touched(SystemClock.uptimeMillis(), true); // [+] 에 닿은 순간 손짓이 끊긴다
        button("+").performClick();
        assertTrue(s.roll.running() && s.roll.level() == 6);
        assertEquals(6, CoachService.prefs(app).getInt("roll_level", 0));
        s.roll.pause(false, "");
        button("−").performClick();
        assertTrue("제가 멈춘 것은 빠르기만 바꾼다", !s.roll.running() && s.roll.level() == 5);
        button("✕").performClick();
        assertNull(bar());
        assertEquals("스크롤 소식을 더 받지 않는다", 0, s.events() & AccessibilityEvent.TYPE_VIEW_SCROLLED);
    }

    @Test
    public void 멈춤_단추는_닿는_순간_멈춘_것을_다시_켜지_않는다() throws Exception {
        start();
        wait(1);
        done(1);
        wait(2);
        WindowTest.idle(100);
        TextView b = button(CoachScroll.HOLD);
        s.roll.touched(SystemClock.uptimeMillis(), true);
        b.performClick();
        assertFalse(s.roll.running());
        WindowTest.idle(1000);
        s.roll.touched(SystemClock.uptimeMillis(), true);
        b.performClick();
        assertTrue(s.roll.running());
    }

    @Test
    public void 끝까지_내려오면_멈추고_소식을_안_주는_앱은_섣불리_멈추지_않는다() throws Exception {
        start();
        int n = 0;
        for (int k = 0; k < 6; k++) for (int i = 0; i < 3; i++) {
            wait(++n);
            done(n);
        }
        assertTrue("소식을 안 주는 앱", s.roll.running());
        wait(n + 1);
        scrolled("com.example.other");
        scrolled(TOON);
        for (int k = 0; k < 3; k++) for (int i = 0; i < 3; i++) {
            wait(++n);
            done(n);
        }
        assertTrue(!s.roll.isOn() && says("끝까지 내려왔어요") && bar().getAlpha() == 1f);
        button("▶").performClick();
        assertTrue("올려 놓고 다시", s.roll.running());
    }

    @Test
    public void 다른_앱이면_멈추고_금융_대화_앱이면_끈다() throws Exception {
        start();
        wait(1);
        front("com.example.other");
        assertTrue(until(3000, () -> !s.roll.running()));
        assertTrue(s.roll.isOn() && says("다른 앱"));
        for (String p : new String[]{"com.kakao.talk", "com.kbstar.kbbank", "com.samsung.android.messaging", "com.samsung.android.email.provider", "com.samsung.android.dialer"}) {
            front(TOON);
            start();
            assertTrue(p, until(3000, () -> s.roll.running()));
            front(p);
            assertTrue(p, until(3000, () -> bar() == null));
            int n = sent().size();
            start();
            assertTrue(p, until(3000, () -> bar() == null));
            assertEquals(p + " 에는 손가락을 대지 않는다", n, sent().size());
        }
    }

    @Test
    public void 화면이_꺼지거나_전화가_오면_끈다() throws Exception {
        start();
        wait(1);
        shadowOf((PowerManager) app.getSystemService(Context.POWER_SERVICE)).setIsInteractive(false);
        assertTrue(until(3000, () -> bar() == null));
        shadowOf((PowerManager) app.getSystemService(Context.POWER_SERVICE)).setIsInteractive(true);
        start();
        assertTrue(until(3000, () -> s.roll.running()));
        ((AudioManager) app.getSystemService(Context.AUDIO_SERVICE)).setMode(AudioManager.MODE_RINGTONE);
        assertTrue(until(3000, () -> bar() == null));
    }

    @Test
    public void 일을_하는_중에는_내리지_않는다() throws Exception {
        WindowTest.field(CoachService.class, "planRunning").set(s, true);
        start();
        assertNull(s.roll);
        WindowTest.field(CoachService.class, "planRunning").set(s, false);
        start();
        wait(1);
        WindowTest.field(CoachService.class, "planRunning").set(s, true);
        assertTrue(until(3000, () -> !s.roll.running()));
    }

    int flags() throws Exception {
        return ((WindowManager.LayoutParams) bar().getLayoutParams()).flags;
    }

    View face() throws Exception {
        return (View) WindowTest.field(CoachService.class, "face").get(s);
    }

    void showFace() throws Exception {
        java.lang.reflect.Method m = CoachService.class.getDeclaredMethod("showFace");
        m.setAccessible(true);
        m.invoke(s);
    }

    void tapFace() throws Exception {
        java.lang.reflect.Method m = CoachService.class.getDeclaredMethod("onFaceTap");
        m.setAccessible(true);
        m.invoke(s);
    }

    @Test
    public void 막대는_3초_뒤_숨고_만지시면_다시_나온다() throws Exception {
        showFace();
        int size = face().getLayoutParams().width;
        start();
        wait(1);
        done(1);
        wait(2);
        assertTrue(bar().getAlpha() == 1f && (flags() & WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE) == 0);
        assertTrue("얼굴은 작고 흐리게", face().getAlpha() == 0.4f && face().getLayoutParams().width < size);
        assertTrue(until(6000, () -> bar().getAlpha() == 0f));
        assertTrue("숨은 자리는 손가락이 지나가고, 화면은 켜 둔다", (flags() & WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE) != 0 && (flags() & WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) != 0);
        assertTrue("숨어도 계속 내린다", s.roll.running());
        s.roll.touched(SystemClock.uptimeMillis(), false);
        assertTrue(!s.roll.running() && bar().getAlpha() == 1f && (flags() & WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE) == 0);
        button("▶").performClick();
        assertTrue(until(6000, () -> bar().getAlpha() == 0f));
        tapFace();
        assertTrue("얼굴을 누르셔도 멈춤", !s.roll.running() && bar().getAlpha() == 1f);
        assertNull("그때 말풍선까지 뜨지는 않는다", ((View) balloon()) == null || balloon().getParent() == null ? null : balloon());
        button("✕").performClick();
        assertTrue("얼굴을 되돌린다", face().getAlpha() == 1f && face().getLayoutParams().width == size);
    }

    View balloon() throws Exception {
        return (View) WindowTest.field(CoachService.class, "balloon").get(s);
    }

    boolean up() throws Exception {
        return balloon() != null && balloon().getParent() != null;
    }

    void quiet(boolean on) throws Exception {
        java.lang.reflect.Method m = CoachService.class.getDeclaredMethod("quietly", boolean.class, boolean.class);
        m.setAccessible(true);
        m.invoke(s, on, false);
        WindowTest.idle(0);
    }

    void running(String t) throws Exception {
        java.lang.reflect.Method m = CoachService.class.getDeclaredMethod("progress", String.class);
        m.setAccessible(true);
        m.invoke(s, t);
        WindowTest.idle(0);
    }

    /** 0c20: 답에 quiet 가 붙은 동안은 말풍선이 뜨지 않고, 얼굴을 누르면 멈춘다. */
    @Test
    public void 조용히_하라는_동안은_말풍선을_숨기고_얼굴로_멈춘다() throws Exception {
        showFace();
        WindowTest.field(CoachService.class, "planRunning").set(s, true);
        running("하는 중");
        assertTrue("다른 일은 지금 그대로", up());
        quiet(true);
        assertFalse(up());
        View w = (View) WindowTest.field(CoachService.class, "whisper").get(s);
        assertTrue("처음에만 작게", w != null && w.getParent() != null && (((WindowManager.LayoutParams) w.getLayoutParams()).flags & WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE) != 0);
        for (int i = 0; i < 3; i++) {
            running("화면을 보는 중 " + i);
            quiet(true);
            assertFalse("걸음 사이에도", up());
        }
        WindowTest.idle(1600);
        assertNull(WindowTest.field(CoachService.class, "whisper").get(s));
        assertEquals(0.4f, face().getAlpha(), 0f);
        java.lang.reflect.Method m = CoachService.class.getDeclaredMethod("showConfirm", String.class, boolean.class);
        m.setAccessible(true);
        WindowTest.field(CoachService.class, "confirmQ").set(s, new java.util.concurrent.ArrayBlockingQueue<Boolean>(1));
        m.invoke(s, "정말 할까요?", false);
        assertTrue("승인 카드는 꼭 보인다", up() && face().getAlpha() == 1f);
        WindowTest.field(CoachService.class, "confirmQ").set(s, null);
        s.hideBalloon();
        running("또");
        assertFalse(up());
        tapFace();
        assertTrue("한 번 누르면 바로 멈춤", (Boolean) WindowTest.field(CoachService.class, "planStop").get(s));
        assertTrue(up());
    }

    @Test
    public void 표시가_없는_답이_오면_다시_보인다() throws Exception {
        showFace();
        WindowTest.field(CoachService.class, "planRunning").set(s, true);
        quiet(true);
        running("숨김");
        assertFalse(up());
        quiet(false);
        running("끝까지 내려왔어요");
        assertTrue(up() && face().getAlpha() == 1f);
    }

    /** 말로: 시작·더 빠르게·멈춰·계속·그만 은 PC 에 묻지 않는다. */
    @Test
    public void 말로_켜고_바꾸고_끈다() throws Exception {
        java.lang.reflect.Method m = CoachService.class.getDeclaredMethod("runGoal", String.class);
        m.setAccessible(true);
        String[] say = {"자동 스크롤 켜 줘", "더 빠르게", "멈춰", "계속", "조금 천천히", "그만"};
        for (int i = 0; i < say.length; i++) {
            final int k = i;
            m.invoke(s, say[i]);
            assertTrue(say[i], until(3000, () -> k == 5 ? bar() == null : s.roll != null && s.roll.running() == (k != 2) && s.roll.level() == (k == 0 || k == 4 ? 5 : 6)));
        }
        assertNotNull(s.roll);
    }
}
