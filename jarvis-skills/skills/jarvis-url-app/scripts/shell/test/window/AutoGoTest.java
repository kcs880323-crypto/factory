package app.jarvis.urlapp;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.Context;
import android.graphics.Rect;
import android.media.AudioManager;
import android.os.PowerManager;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import android.widget.TextView;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;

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

/** 1.66 되돌릴 수 있는 일은 [취소] 안내 뒤 자동으로 (auto_after) — 언제 누르고 언제 누르지 않는지. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {34, 35}, shadows = WindowTest.Web.class, qualifiers = "w360dp-h780dp-xhdpi")
public class AutoGoTest {
    static final String KIA = "com.kia.oneapp.kr", SHOP = "com.example.shop";
    Application app;
    CoachService s;
    AccessibilityNodeInfo target;
    volatile Object end;
    long began, took;

    @Before
    public void before() throws Exception {
        app = RuntimeEnvironment.getApplication();
        WindowTest.field(CoachApi.class, "cfgCache").set(null, new JSONObject().put("_origin", WindowTest.SITE));
        s = CoachService.instance = Robolectric.buildService(CoachService.class).get();
        WindowTest.field(CoachService.class, "wm").set(s, app.getSystemService(Context.WINDOW_SERVICE));
        WindowTest.field(CoachService.class, "planRunning").set(s, true);
        shadowOf(s).setCanDispatchGestures(true);
        method("showFace").invoke(s);
    }

    @After
    public void after() {
        CoachService.setAutoGo(app, true);
        CoachService.instance = null;
    }

    static Method method(String n, Class<?>... a) throws Exception {
        Method m = CoachService.class.getDeclaredMethod(n, a);
        m.setAccessible(true);
        return m;
    }

    AccessibilityNodeInfo node(String text, int t) {
        AccessibilityNodeInfo n = AccessibilityNodeInfo.obtain();
        n.setText(text);
        n.setBoundsInScreen(new Rect(0, t, 600, t + 100));
        n.setClickable(true);
        n.setVisibleToUser(true);
        return n;
    }

    void screen(String pkg, String... words) {
        AccessibilityNodeInfo root = AccessibilityNodeInfo.obtain();
        Rect all = new Rect(0, 0, 720, 1560);
        root.setPackageName(pkg);
        root.setBoundsInScreen(all);
        root.setVisibleToUser(true);
        target = null;
        for (int i = 0; i < words.length; i++) {
            AccessibilityNodeInfo k = node(words[i], 200 + i * 120);
            k.setPackageName(pkg);
            shadowOf(root).addChild(k);
            if (target == null) target = k;
        }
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
        for (long t0 = System.currentTimeMillis(); System.currentTimeMillis() - t0 < ms; Thread.sleep(20)) {
            WindowTest.idle(0);
            if (k.ok()) return true;
        }
        return false;
    }

    /** 서버의 답 하나를 누르게 한다 (시킨 일을 하는 줄에서). */
    void go(Object after, String text) throws Exception {
        JSONObject o = new JSONObject().put("type", "click").put("target_text", text).put("confirm_required", true).put("auto_text", "가상공원 — 내 차로 보낼게요.");
        if (after != null) o.put("auto_after", after);
        CoachPolicy.Action a = CoachPolicy.action(o);
        CoachPolicy.Command cmd = new CoachPolicy.Command();
        cmd.goal = "가상공원 찾아서 해 줘";
        Object scr = s.capture(cmd.kind, true, cmd);
        assertNotNull(scr);
        WindowTest.field(CoachService.class, "pressTarget").set(s, target);
        Method m = method("click0", CoachPolicy.Action.class, CoachService.Screen.class, CoachPolicy.Command.class, boolean.class);
        end = null;
        began = System.currentTimeMillis();
        Thread t = new Thread(() -> {
            Object r;
            try {
                r = m.invoke(s, a, scr, cmd, false);
            } catch (Exception e) {
                r = e.getCause() == null ? e : e.getCause();
            }
            took = System.currentTimeMillis() - began;
            end = r == null ? "눌렀음" : r;
        });
        t.setDaemon(true);
        t.start();
    }

    boolean pressed() {
        return target.isClickable() && shadowOf(target).getPerformedActions().contains(AccessibilityNodeInfo.ACTION_CLICK) || !shadowOf(s).getGesturesDispatched().isEmpty();
    }

    TextView find(View v, String has) {
        if (v instanceof TextView && v.getVisibility() == View.VISIBLE && ((TextView) v).getText().toString().contains(has)) return (TextView) v;
        if (v instanceof ViewGroup && v.getVisibility() == View.VISIBLE) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) {
            TextView t = find(((ViewGroup) v).getChildAt(i), has);
            if (t != null) return t;
        }
        return null;
    }

    TextView button(View v, String name) {
        if (v.getVisibility() != View.VISIBLE) return null;
        if (v instanceof TextView && v.hasOnClickListeners() && name.contentEquals(((TextView) v).getText())) return (TextView) v;
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) {
            TextView t = button(((ViewGroup) v).getChildAt(i), name);
            if (t != null) return t;
        }
        return null;
    }

    boolean sees(String has) throws Exception {
        View b = (View) WindowTest.field(CoachService.class, "balloon").get(s);
        return b != null && b.getParent() != null && find(b, has) != null;
    }

    void press(String name) throws Exception {
        Thread.sleep(700); // 카드가 뜨자마자 눌린 것은 세지 않는다
        TextView t = button((View) WindowTest.field(CoachService.class, "balloon").get(s), name);
        assertNotNull(name, t);
        t.performClick();
    }

    /** 지금까지의 확인 카드가 뜨고, 가만히 두면 누르지 않는다. */
    void card() throws Exception {
        assertTrue("확인 카드", until(3000, () -> sees("실행 허용")));
        assertFalse(sees("바로 실행"));
        assertFalse(until(3600, () -> end != null || pressed()));
        press("취소");
        assertTrue(until(2000, () -> end != null));
        assertEquals("취소했어요 — 누르지 않았어요.", end);
        assertFalse(pressed());
    }

    @Test
    public void 가만히_계시면_줄어드는_초를_보이고_그만큼_뒤에_누른다() throws Exception {
        screen(KIA, "내 차로 전송", "가상공원");
        go(3, "내 차로 전송");
        assertTrue(until(2000, () -> sees("3초 뒤 자동으로")));
        assertFalse("손동작으로는 [바로 실행]이 눌리지 않는다", String.valueOf(method("pointGate", int.class, int.class, AccessibilityNodeInfo[].class).invoke(s, 10, 10, new AccessibilityNodeInfo[1])).isEmpty());
        assertTrue(sees("가상공원 — 내 차로 보낼게요.") && sees("누를 단추: '내 차로 전송'") && sees("취소") && sees("바로 실행") && !sees("실행 허용"));
        assertTrue(until(1500, () -> sees("2초 뒤")));
        assertTrue(until(1500, () -> sees("1초 뒤")));
        assertFalse("아직", pressed());
        assertTrue(until(3000, () -> end != null));
        assertEquals("눌렀음", end);
        assertTrue(pressed());
        assertTrue(took + "", took >= 3000 && took < 6000);
        assertNull(WindowTest.field(CoachService.class, "confirmQ").get(s));
    }

    @Test
    public void 바로_실행과_취소() throws Exception {
        screen(SHOP, "주문내역", "장바구니");
        go(10, "주문내역");
        assertTrue(until(2000, () -> sees("바로 실행")));
        press("바로 실행");
        assertTrue(until(3000, () -> end != null));
        assertEquals("눌렀음", end);
        assertTrue(pressed() && took < 5000);
        screen(SHOP, "주문내역", "장바구니");
        go(3, "주문내역");
        assertTrue(until(2000, () -> sees("바로 실행")));
        press("취소");
        assertTrue(until(2000, () -> end != null));
        assertEquals("취소했어요 — 누르지 않았어요.", end);
        assertFalse(until(3000, () -> pressed()));
    }

    @Test
    public void 멈추면_누르지_않는다() throws Exception {
        screen(SHOP, "주문내역");
        go(3, "주문내역");
        assertTrue(until(2000, () -> sees("바로 실행")));
        method("cutIn", String.class).invoke(s, "시험");
        assertTrue(until(2000, () -> end != null));
        assertFalse(until(3000, () -> pressed()));
    }

    @Test
    public void 표시가_없거나_설정에서_끄시면_지금_확인_카드() throws Exception {
        screen(SHOP, "주문내역");
        go(null, "주문내역");
        card();
        CoachService.setAutoGo(app, false);
        screen(SHOP, "주문내역");
        go(3, "주문내역");
        card();
    }

    @Test
    public void 서버가_틀려도_손으로만_하실_일은_확인_카드() throws Exception {
        for (String[] x : new String[][]{{SHOP, "내 차로 전송"}, {SHOP, "결제하기"}, {KIA, "예약 삭제"}, {"com.google.android.permissioncontroller", "앱 사용 중에만"}}) {
            screen(x[0], x[1]);
            go(3, x[1]);
            card();
        }
    }

    @Test
    public void 화면이_꺼지면_멈추고_확인_카드로() throws Exception {
        screen(SHOP, "주문내역");
        go(3, "주문내역");
        assertTrue(until(2000, () -> sees("바로 실행")));
        shadowOf((PowerManager) app.getSystemService(Context.POWER_SERVICE)).setIsInteractive(false);
        card();
    }

    @Test
    public void 전화가_오면_멈추고_확인_카드로() throws Exception {
        screen(SHOP, "주문내역");
        go(3, "주문내역");
        assertTrue(until(2000, () -> sees("바로 실행")));
        ((AudioManager) app.getSystemService(Context.AUDIO_SERVICE)).setMode(AudioManager.MODE_RINGTONE);
        card();
    }

    @Test
    public void 다른_앱으로_바뀌면_멈추고_승인하셔도_그_화면에서는_누르지_않는다() throws Exception {
        screen(SHOP, "주문내역");
        go(3, "주문내역");
        assertTrue(until(2000, () -> sees("바로 실행")));
        AccessibilityNodeInfo old = target;
        screen("com.example.other", "주문내역");
        assertTrue("확인 카드", until(3000, () -> sees("실행 허용")));
        press("실행 허용");
        assertTrue(until(3000, () -> end != null));
        assertEquals("누를 버튼('주문내역')을 찾지 못했어요.", end);
        assertFalse(pressed() || shadowOf(old).getPerformedActions().contains(AccessibilityNodeInfo.ACTION_CLICK));
    }

    @Test
    public void 기다리는_사이_단추나_화면이_바뀌면_누르지_않고_다시_본다() throws Exception {
        screen(KIA, "내 차로 전송", "가상공원", "가상로 1");
        go(3, "내 차로 전송");
        assertTrue(until(2000, () -> sees("바로 실행")));
        AccessibilityNodeInfo old = target;
        screen(KIA, "내 차로 전송", "다른 가게", "다른로 2"); // 단추 글은 같지만 다른 곳
        assertTrue(until(6000, () -> end != null));
        assertEquals("누를 버튼('내 차로 전송')을 찾지 못했어요.", end);
        assertFalse(pressed() || shadowOf(old).getPerformedActions().contains(AccessibilityNodeInfo.ACTION_CLICK));
        assertNotNull("PC 에 다시 묻는 말", CoachPolicy.recover(String.valueOf(end)));
    }

    @Test
    public void 안내가_안_뜨면_자동으로_하지_않는다() throws Exception {
        screen(SHOP, "주문내역");
        WindowTest.field(CoachService.class, "face").set(s, null);
        go(3, "주문내역");
        assertFalse(until(5000, () -> end != null || pressed()));
        method("cutIn", String.class).invoke(s, "시험");
        assertTrue(until(2000, () -> end != null));
        assertFalse(pressed());
    }
}
