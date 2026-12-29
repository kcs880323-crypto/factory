package app.jarvis.urlapp;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.Manifest;
import android.app.AlertDialog;
import android.app.Application;
import android.content.ComponentName;
import android.content.Intent;
import android.content.IntentFilter;
import android.location.Location;
import android.location.LocationManager;
import android.net.Uri;
import android.provider.Settings;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.webkit.JsResult;
import android.webkit.WebChromeClient;
import android.widget.TextView;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSpeechRecognizer;

/** 1.58 떠 있는 답 창(CoachFloat)과 그 도우미(CoachFloatActivity)·위치 함수. 흉내 화면은 WindowTest.Web. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {34, 35}, shadows = WindowTest.Web.class, qualifiers = "w360dp-h780dp-xhdpi")
public class FloatTest {
    static final String SITE = WindowTest.SITE;
    static final String LINE = "{\"type\":\"size\",\"height\":%s,\"grip\":52,\"mini\":%s}";

    Application app;
    CoachService s;
    ActivityController<CoachFloatActivity> h;
    CoachFloatActivity a;

    @Before
    public void before() throws Exception {
        app = RuntimeEnvironment.getApplication();
        WindowTest.webs.clear();
        Method d = CoachJarvisWeb.class.getDeclaredMethod("drop");
        d.setAccessible(true);
        d.invoke(null);
        WindowTest.field(CoachApi.class, "cfgCache").set(null, new JSONObject().put("_origin", SITE));
        s = CoachService.instance = Robolectric.buildService(CoachService.class).get();
        CoachService.jarvisSeen(app, new JSONObject().put("jarvis_bubble", "/coach").put("jarvis_bubble_float", "/coach?float=1"));
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO);
        ComponentName rec = new ComponentName("com.example.speech", "com.example.speech.Rec");
        shadowOf(app.getPackageManager()).addServiceIfNotPresent(rec);
        shadowOf(app.getPackageManager()).addIntentFilterForService(rec, new IntentFilter("android.speech.RecognitionService"));
        ShadowSpeechRecognizer.reset();
        WindowTest.field(CoachFloatActivity.class, "offShownAt").set(null, 0L);
    }

    @After
    public void after() {
        if (s.floating != null) s.floating.close();
        gone();
        CoachService.instance = null;
    }

    static void idle(long ms) {
        WindowTest.idle(ms);
    }

    static WindowTest.Web web() {
        return WindowTest.web();
    }

    void ask() throws Exception {
        Method m = CoachService.class.getDeclaredMethod("openJarvis", String.class);
        m.setAccessible(true);
        m.invoke(s, "시험");
        idle(0);
    }

    /** 도우미 창이 불려 왔으면 띄운다. */
    boolean help() {
        Intent i = shadowOf(app).getNextStartedActivity();
        if (i == null) return false;
        assertEquals(CoachFloatActivity.class.getName(), i.getComponent().getClassName());
        if (h != null && !a.isFinishing()) {
            a.onNewIntent(i);
        } else {
            gone();
            h = Robolectric.buildActivity(CoachFloatActivity.class, i).setup();
            a = h.get();
        }
        idle(0);
        return true;
    }

    void gone() {
        if (h == null) return;
        try {
            h.pause().stop().destroy();
        } catch (RuntimeException ignored) {
            // 이미 닫힘
        }
        h = null;
    }

    Object f(String n) throws Exception {
        return WindowTest.field(CoachFloat.class, n).get(s.floating);
    }

    WindowManager.LayoutParams lp() throws Exception {
        return (WindowManager.LayoutParams) f("lp");
    }

    View root() throws Exception {
        return (View) f("root");
    }

    String seen() throws Exception {
        return WindowTest.seen(root());
    }

    boolean has(int flag) throws Exception {
        return (lp().flags & flag) != 0;
    }

    void post(String json) throws Exception {
        web().post(null, json);
    }

    void say(String t) {
        WindowTest.mic().triggerOnPartialResults(WindowTest.words(t));
        idle(0);
        WindowTest.mic().triggerOnResults(WindowTest.words(t));
        idle(6000);
    }

    /** 창이 뜨고 첫 물음까지. */
    void talk() throws Exception {
        ask();
        assertTrue(help());
        web().finished();
        say("내일 날씨 어때");
        assertEquals(1, web().asked.size());
        gone();
        while (shadowOf(app).getNextStartedActivity() != null) idle(0);
    }

    static float dens() {
        return RuntimeEnvironment.getApplication().getResources().getDisplayMetrics().density;
    }

    boolean touch(int action, float x, float y) throws Exception {
        WindowManager.LayoutParams p = lp();
        MotionEvent e = MotionEvent.obtain(0, 0, action, x, y, 0); // 화면 좌표
        e.offsetLocation(-p.x, -p.y); // 창 안의 좌표 (getRawX 는 그대로 화면 좌표)
        boolean r = root().dispatchTouchEvent(e);
        idle(0);
        return r;
    }

    void lay() throws Exception { // 진짜 창처럼 크기를 준다
        View v = root();
        v.measure(View.MeasureSpec.makeMeasureSpec(lp().width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(lp().height, View.MeasureSpec.EXACTLY));
        v.layout(0, 0, lp().width, lp().height);
        web().real.setRight(lp().width); // 흉내 웹 화면은 스스로 크기를 재지 않는다
        web().real.setBottom(lp().height);
    }

    // ---------- 뜨기 · 크기 ----------

    @Test
    public void 떠_있는_창으로_뜨고_듣고_묻는다() throws Exception {
        ask();
        assertTrue(s.floating.up());
        assertEquals(WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, lp().type);
        assertTrue("바깥은 뒤 앱이 눌린다", has(WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL));
        assertTrue("자판·뒤로 가기를 뺏지 않는다", has(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE));
        assertFalse(has(WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE));
        String u = web().loads.get(0);
        assertTrue(u, u.matches("\\Qhttps://pc.example.net:8443/coach?float=1&theme=light&can=mission,speak&max=\\E\\d+"));
        int max = Integer.parseInt(u.substring(u.lastIndexOf('=') + 1));
        assertTrue("화면 높이의 60% " + max, max >= 440 && max <= 470);
        assertTrue(seen(), seen().contains("듣는 중"));
        assertTrue("처음엔 막대만큼만 " + lp().height, lp().height < 120 * dens());
        assertTrue(help());
        assertTrue("도우미 창은 안 보이고 안 눌린다", a.getWindow().getAttributes().alpha == 0f && (a.getWindow().getAttributes().flags & WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE) != 0);
        WindowTest.mic().triggerOnPartialResults(WindowTest.words("내일 날씨"));
        idle(0);
        assertTrue(seen(), seen().contains("내일 날씨"));
        web().finished();
        assertTrue(web().heard.toString(), web().heard.get(0).contains("on:true") && web().heard.get(0).contains("내일 날씨"));
        post(String.format(LINE, "120", "false"));
        assertEquals(Math.round(120 * dens()), lp().height, 1);
        say("내일 날씨 어때");
        assertEquals("window.coachAsk(\"내일 날씨 어때\",{voice:true,speak:false}", web().asked.get(0));
        assertTrue("다 들었으면 도우미 창은 바로 사라진다", a.isFinishing());
        idle(30_000);
        assertEquals("한 번만", 1, web().asked.size());
        assertTrue("답을 보시는 동안 떠 있다", s.floating.up());
    }

    @Test
    public void 답이_길어지면_위로_자라고_접어도_화면은_안_멈춘다() throws Exception {
        talk();
        post(String.format(LINE, "120", "false"));
        int bottom = lp().y + lp().height;
        post(String.format(LINE, "400", "false"));
        assertEquals(Math.round(400 * dens()), lp().height, 1);
        assertEquals("아래 끝은 그대로", bottom, lp().y + lp().height);
        assertTrue("화면 밖으로 안 나감", lp().y > 0);
        post(String.format(LINE, "52", "true"));
        assertEquals(Math.round(52 * dens()), lp().height, 1);
        assertEquals(bottom, lp().y + lp().height);
        assertEquals("접혀도 멈추지 않는다", 0, web().paused);
        post(String.format(LINE, "9000", "false"));
        assertTrue("아무리 커도 화면 안", lp().height <= app.getResources().getDisplayMetrics().heightPixels);
    }

    @Test
    public void 서버가_모르거나_설정에서_끄면_예전_창() throws Exception {
        CoachService.setFloatOn(app, false);
        ask();
        assertNull(s.floating);
        assertEquals(CoachJarvisActivity.class.getName(), shadowOf(app).getNextStartedActivity().getComponent().getClassName());
        CoachService.setFloatOn(app, true);
        CoachService.jarvisSeen(app, new JSONObject().put("jarvis_bubble", "/coach").put("jarvis_bubble_float", ""));
        ask();
        assertNull(s.floating);
        assertEquals(CoachJarvisActivity.class.getName(), shadowOf(app).getNextStartedActivity().getComponent().getClassName());
    }

    // ---------- 끌기 ----------

    @Test
    public void 윗줄을_끌면_옮겨지고_그냥_누르면_화면의_단추() throws Exception {
        talk();
        post(String.format(LINE, "300", "false"));
        lay();
        List<Integer> got = new ArrayList<>();
        web().real.setOnTouchListener((v, e) -> got.add(e.getActionMasked()));
        int y0 = lp().y;
        float x = 200, y = y0 + 20;
        touch(MotionEvent.ACTION_DOWN, x, y);
        web().real.getParent().requestDisallowInterceptTouchEvent(true); // 웹 화면이 끌기를 막으려 해도
        touch(MotionEvent.ACTION_MOVE, x, y + 5);
        assertEquals("조금 흔들린 것은 누르기", y0, lp().y);
        touch(MotionEvent.ACTION_UP, x, y + 5);
        assertEquals("누르기는 화면에 그대로 간다", "[0, 2, 1]", got.toString());
        got.clear();
        touch(MotionEvent.ACTION_DOWN, x, y);
        touch(MotionEvent.ACTION_MOVE, x, y - 100);
        touch(MotionEvent.ACTION_MOVE, x, y - 300);
        assertEquals(y0 - 300, lp().y);
        touch(MotionEvent.ACTION_UP, x, y - 300);
        assertTrue("끌기는 화면이 누른 것으로 알지 않는다 " + got, got.contains(MotionEvent.ACTION_CANCEL) && !got.contains(MotionEvent.ACTION_UP));
        got.clear();
        int y1 = lp().y;
        float in = y1 + 200; // 윗줄 아래
        touch(MotionEvent.ACTION_DOWN, x, in);
        touch(MotionEvent.ACTION_MOVE, x, in - 200);
        touch(MotionEvent.ACTION_UP, x, in - 200);
        assertEquals("답을 넘겨 보는 것은 창을 옮기지 않는다", y1, lp().y);
        assertEquals("[0, 2, 1]", got.toString());
        s.floating.close();
        ask();
        help();
        web().finished();
        assertEquals("다음에도 놓은 자리", y1 + Math.round(300 * dens()), lp().y + lp().height, 2);
    }

    // ---------- 글 쓰기 ----------

    @Test
    public void 글을_쓰실_때만_자판을_받는다() throws Exception {
        talk();
        post("{\"type\":\"typing\",\"on\":true}");
        assertFalse(has(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE));
        assertTrue("그래도 바깥은 눌린다", has(WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL));
        idle(400);
        post("{\"type\":\"typing\",\"on\":false}");
        assertTrue(has(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE));
        post("{\"type\":\"typing\",\"on\":true}");
        touch(MotionEvent.ACTION_OUTSIDE, 10, 10);
        assertTrue("뒤 앱을 누르시면 돌려준다", has(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE));
        assertTrue("창은 그대로", s.floating.up());
        post("{\"type\":\"typing\",\"on\":true}");
        root().dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK));
        root().dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK));
        assertFalse("글 쓰는 중의 뒤로 가기는 닫기", s.floating.up());
    }

    @Test
    public void 자판이_올라오면_그_위로_비키고_내리면_돌아온다() throws Exception {
        talk();
        post(String.format(LINE, "400", "false"));
        int y0 = lp().y, H = app.getResources().getDisplayMetrics().heightPixels, top = H * 6 / 10;
        post("{\"type\":\"typing\",\"on\":true}");
        android.view.accessibility.AccessibilityWindowInfo w = org.robolectric.shadow.api.Shadow.newInstanceOf(android.view.accessibility.AccessibilityWindowInfo.class);
        shadowOf(w).setType(android.view.accessibility.AccessibilityWindowInfo.TYPE_INPUT_METHOD);
        shadowOf(w).setBoundsInScreen(new android.graphics.Rect(0, top, app.getResources().getDisplayMetrics().widthPixels, H));
        shadowOf(s).setWindows(new ArrayList<>(java.util.Collections.singletonList(w)));
        idle(600);
        assertTrue("자판에 안 가린다 " + (lp().y + lp().height) + " ≤ " + top, lp().y + lp().height <= top && lp().y >= 0);
        shadowOf(s).setWindows(new ArrayList<>());
        idle(1200);
        assertTrue("자판을 내리시면 뒤 앱에 돌려준다", has(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE));
        assertEquals("제자리로", y0, lp().y);
        assertTrue(s.floating.up());
    }

    // ---------- 숨기 ----------

    @Test
    public void 코치가_일하는_동안과_금융_앱_위에서는_숨고_답은_계속() throws Exception {
        talk();
        post(String.format(LINE, "300", "false"));
        WindowTest.field(CoachService.class, "planRunning").set(s, true);
        idle(600);
        assertTrue(lp().alpha == 0f && has(WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE));
        assertEquals("웹 화면은 멈추지 않는다", 0, web().paused);
        assertEquals(View.VISIBLE, root().getVisibility());
        post("{\"type\":\"mic\"}");
        assertNull("숨은 화면은 마이크를 못 켠다", shadowOf(app).getNextStartedActivity());
        post("{\"type\":\"url\",\"url\":\"https://news.example/1\"}");
        assertNull("숨은 화면은 다른 앱도 못 연다", shadowOf(app).getNextStartedActivity());
        WindowTest.field(CoachService.class, "planRunning").set(s, false);
        idle(600);
        assertTrue(lp().alpha == 1f && !has(WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE));

        WindowTest.field(CoachService.class, "fgPkg").set(s, "com.kbstar.kbbank");
        idle(600);
        assertEquals("금융 앱 위", 0f, lp().alpha, 0f);
        WindowTest.field(CoachService.class, "fgPkg").set(s, "com.example.news");
        idle(600);
        assertEquals(1f, lp().alpha, 0f);

        shadowOf((android.app.KeyguardManager) app.getSystemService(android.content.Context.KEYGUARD_SERVICE)).setKeyguardLocked(true);
        idle(600);
        assertEquals("잠금 화면", 0f, lp().alpha, 0f);
        shadowOf((android.app.KeyguardManager) app.getSystemService(android.content.Context.KEYGUARD_SERVICE)).setKeyguardLocked(false);
        idle(600);
        assertTrue("코치의 손짓이 지나갈 때 방금 숨음", s.floating.hand(true) && !s.floating.hand(true) && lp().alpha == 0f);
        s.floating.hand(false);
        assertEquals(1f, lp().alpha, 0f);
    }

    // ---------- 1.59 말풍선이 부탁한 누르는 일 · 소리 ----------

    static final String KIA = "{\"type\":\"mission\",\"goal\":\"기아 앱에서 '가상공원' (가상로 1) 찾아서 내 차로 전송해 줘\",\"package\":\"com.kia.oneapp.kr\",\"app_name\":\"Kia App\"}";
    int jobs;

    /** 시키기가 도는 줄 대신 몇 번 맡겼는지만 센다. */
    void ready() throws Exception {
        CoachService.prefs(app).edit().putBoolean("on", true).apply();
        jobs = 0;
        WindowTest.field(CoachService.class, "plan").set(s, new android.os.Handler(android.os.Looper.getMainLooper()) {
            @Override
            public boolean sendMessageAtTime(android.os.Message m, long at) {
                jobs++;
                return true;
            }
        });
    }

    boolean folded() {
        for (String x : web().scripts) if (x.contains("coachFloat({mini:true})")) return true;
        return false;
    }

    /** 앱이 화면에 마지막으로 말한 소리 상태: 1 조용히, 0 소리 됨, -1 말한 적 없음. */
    static int quiet() {
        List<String> l = web().scripts;
        for (int i = l.size() - 1; i >= 0; i--) if (l.get(i).contains("__urlappSound(")) return l.get(i).contains("__urlappSound(true)") ? 1 : 0;
        return -1;
    }

    @Test
    public void 말풍선의_부탁은_시키기로_바로_맡기고_접힌다() throws Exception {
        ready();
        talk();
        post(String.format(LINE, "300", "false"));
        post(KIA);
        assertEquals(1, jobs);
        assertEquals("받았으면 까닭 없음", "", why());
        assertTrue("접는다", folded());
        post(KIA);
        assertEquals("한 번 말씀에 한 번만", 1, jobs);
        touch(MotionEvent.ACTION_DOWN, lp().x + 40, lp().y + 60);
        touch(MotionEvent.ACTION_UP, lp().x + 40, lp().y + 60);
        post(KIA);
        assertEquals("다시 누르시면 또", 2, jobs);
    }

    /** 화면에 알린 '못 받은 까닭' 가운데 마지막 (없으면 ""). */
    String why() {
        for (int i = web().scripts.size() - 1; i >= 0; i--) {
            String x = web().scripts.get(i);
            if (x.contains("coachMission({")) return x.replaceAll(".*reason:\"([a-z_]*)\".*", "$1");
        }
        return "";
    }

    @Test
    public void 부탁을_받지_않는_때() throws Exception {
        ready();
        talk();
        post(String.format(LINE, "300", "false"));
        post(KIA.replace("com.kia.oneapp.kr", "com.kakaobank.channel"));
        assertEquals("까닭도 알린다", "blocked_app", why());
        post(KIA.replace("com.kia.oneapp.kr", "../x"));
        assertEquals("금융 앱·이상한 앱", 0, jobs);
        WindowTest.field(CoachService.class, "fgPkg").set(s, "com.kbstar.kbbank");
        post(KIA);
        assertEquals("금융 앱 위에서 (창이 숨기 전이라도)", 0, jobs);
        idle(600);
        post(KIA);
        assertEquals("숨은 뒤에도", 0, jobs);
        assertEquals("blocked_app", why());
        WindowTest.field(CoachService.class, "fgPkg").set(s, "com.example.news");
        WindowTest.field(CoachService.class, "planRunning").set(s, true);
        post(KIA);
        idle(600);
        post(KIA);
        assertEquals("다른 일을 하는 동안", 0, jobs);
        assertEquals("busy", why());
        WindowTest.field(CoachService.class, "planRunning").set(s, false);
        idle(600);
        CoachService.prefs(app).edit().putBoolean("on", false).apply();
        post(KIA);
        assertEquals("코치가 꺼짐", 0, jobs);
        assertEquals("off", why());
        CoachService.prefs(app).edit().putBoolean("on", true).apply();
        assertFalse(folded());
        idle(CoachJarvis.JUST_MS);
        post(KIA);
        assertEquals("말씀하신 지 오래됨", 0, jobs);
        assertEquals("late", why());
        s.floating.close();
        post(KIA);
        assertEquals("닫은 뒤", 0, jobs);
    }

    @Test
    public void 소리는_누르지_않아도_나고_마이크와_닫기와_숨기에_멈춘다() throws Exception {
        android.media.AudioManager am = (android.media.AudioManager) app.getSystemService(android.content.Context.AUDIO_SERVICE);
        talk();
        assertFalse(web().real.getSettings().getMediaPlaybackRequiresUserGesture());
        assertEquals("다 들은 뒤에는 소리가 난다", 0, quiet());
        assertNull(shadowOf(am).getLastAudioFocusRequest());
        post("{\"type\":\"sound\",\"on\":true,\"own\":true}");
        android.media.AudioFocusRequest r = shadowOf(am).getLastAudioFocusRequest().audioFocusRequest;
        assertEquals("음악은 줄이기만", android.media.AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK, r.getFocusGain());
        post("{\"type\":\"sound\",\"on\":false}");
        idle(200);
        post("{\"type\":\"sound\",\"on\":true,\"own\":true}");
        idle(2000);
        assertNull("문장 사이에는 그대로", shadowOf(am).getLastAbandonedAudioFocusRequest());
        post("{\"type\":\"mic\"}");
        assertEquals("마이크를 켜면 바로 멈춤", 1, quiet());
        idle(1000);
        assertSame("음악을 돌려놓음", r, shadowOf(am).getLastAbandonedAudioFocusRequest());
        assertTrue(help());
        post("{\"type\":\"mic_stop\"}");
        assertEquals(0, quiet());
        CoachService.askMic(true); // 🎙 시키기가 듣는 동안
        idle(0);
        assertEquals(1, quiet());
        CoachService.askMic(false);
        idle(0);
        assertEquals(0, quiet());
        WindowTest.field(CoachService.class, "planRunning").set(s, true);
        idle(600);
        assertEquals("숨으면 멈춤", 1, quiet());
        WindowTest.field(CoachService.class, "planRunning").set(s, false);
        idle(600);
        assertEquals(0, quiet());
        s.floating.close();
        assertEquals("닫으면 멈춤", 1, quiet());
        ask();
        assertEquals("다시 부르면 듣는 동안은 조용히", 1, quiet());
        assertTrue(help());
        say("이어서 하나만");
        assertEquals(0, quiet());
    }

    @Test
    public void 읽어_주는_소리는_화면이_초점을_잡으니_앱은_잡지_않는다() throws Exception { // 1.70 첫 문장만 작게 들리던 것
        android.media.AudioManager am = (android.media.AudioManager) app.getSystemService(android.content.Context.AUDIO_SERVICE);
        talk();
        post("{\"type\":\"sound\",\"on\":true,\"own\":false}");
        idle(1000);
        assertNull(shadowOf(am).getLastAudioFocusRequest());
        int n = web().scripts.size();
        am.setMode(android.media.AudioManager.MODE_RINGTONE);
        idle(400);
        assertTrue("벨이 울리면 멈춘다", web().scripts.subList(n, web().scripts.size()).contains(CoachJarvis.quietJs(true)));
        assertEquals("그 뒤에는 다시 날 수 있게", 0, quiet());
        n = web().scripts.size();
        idle(2000);
        assertEquals(n, web().scripts.size());
        am.setMode(android.media.AudioManager.MODE_NORMAL);
        post("{\"type\":\"sound\",\"on\":true,\"own\":false}");
        post("{\"type\":\"sound\",\"on\":false,\"own\":false}");
        n = web().scripts.size();
        am.setMode(android.media.AudioManager.MODE_RINGTONE);
        idle(2000);
        assertEquals("소리가 끝나면 살피지 않는다", n, web().scripts.size());
    }

    @Test
    public void 말풍선이_읽는_동안_소리길을_적고_바뀌면_몇_초인지_적는다() throws Exception {
        android.media.AudioManager am = (android.media.AudioManager) app.getSystemService(android.content.Context.AUDIO_SERVICE);
        talk();
        post("{\"type\":\"state\",\"value\":\"thinking\"}");
        assertFalse(String.join("\n", CoachLog.all(app)).contains("읽기 시작"));
        post("{\"type\":\"state\",\"value\":\"speaking\"}");
        post("{\"type\":\"state\",\"value\":\"speaking\"}");
        String l = String.join("\n", CoachLog.all(app));
        assertEquals(l, 2, l.split("읽기 시작 — 말풍선", -1).length);
        assertTrue(l, l.contains("보통 소리길"));
        assertTrue("화면에 그 함수가 있는지 먼저 묻는다", web().scripts.contains("typeof window.coachHeard"));
        am.setMode(android.media.AudioManager.MODE_IN_COMMUNICATION);
        idle(900);
        assertTrue(String.join("\n", CoachLog.all(app)), String.join("\n", CoachLog.all(app)).contains("초에 소리길이 바뀜: "));
        post("{\"type\":\"state\",\"value\":\"idle\"}");
        l = String.join("\n", CoachLog.all(app));
        am.setMode(android.media.AudioManager.MODE_NORMAL);
        idle(2000);
        assertEquals("다 읽은 뒤에는 살피지 않는다", l, String.join("\n", CoachLog.all(app)));
        post("{\"type\":\"hushed\",\"word\":\"알겠어\"}");
        assertTrue(String.join("\n", CoachLog.all(app)).contains("말씀으로 읽기를 멈춤 ('알겠어')"));
    }

    // ---------- 다시 묻기 · 닫기 ----------

    @Test
    public void 닫으면_십분은_살려_두고_접힌_채였어도_펴서_다시() throws Exception {
        talk();
        post(String.format(LINE, "300", "false"));
        ask();
        assertTrue(help());
        assertEquals("떠 있는데 또 부르면 답은 두고 다시 듣는다", 1, WindowTest.webs.size());
        assertTrue(web().heard.get(web().heard.size() - 1).contains("on:true"));
        say("모레는 어때");
        assertEquals(2, web().asked.size());
        post("{\"type\":\"close\"}");
        assertFalse(s.floating.up());
        assertTrue(web().paused > 0 && !web().dead && web().real.getParent() == null);
        gone();
        idle(60_000);
        ask();
        assertTrue(help());
        assertEquals("다시 읽지 않는다", 1, WindowTest.webs.size());
        assertTrue(web().real.getParent() != null);
        assertEquals("크기도 기억", Math.round(300 * dens()), lp().height, 1);
        s.floating.close();
        gone();
        idle(CoachJarvisWeb.KEEP_MS + 1000);
        assertNull(WindowTest.live());
    }

    @Test
    public void 카드의_마이크와_홈으로_나가기() throws Exception {
        talk();
        post("{\"type\":\"mic\"}");
        assertTrue(help());
        WindowTest.mic().triggerOnPartialResults(WindowTest.words("이어서 하나만"));
        idle(0);
        post("{\"type\":\"mic_stop\"}");
        idle(3000);
        assertEquals(2, web().asked.size());
        post("{\"type\":\"mic\"}");
        assertTrue(help());
        post("{\"type\":\"mic_stop\"}");
        assertTrue("말 없이 멈추면 그냥 끝", a.isFinishing() && !s.floating.hearing());
        assertEquals(2, web().asked.size());
        post("{\"type\":\"mic\"}");
        assertTrue(help());
        h.pause().stop();
        assertTrue(a.isFinishing());
        gone();
        assertFalse(s.floating.hearing());
        assertTrue("듣기만 끝나고 답은 그대로", s.floating.up() && web().heard.get(web().heard.size() - 1).contains("on:false"));
    }

    // ---------- 다른 앱 ----------

    @Test
    public void 지도_앱으로_바로_열고_없으면_웹_주소() throws Exception {
        talk();
        String kakao = "{\"type\":\"url\",\"url\":\"https://map.kakao.com/link/by/walk/1\",\"app\":\"kakaomap://route?sp=1,2&ep=3,4&by=FOOT\",\"package\":\"net.daum.android.map\"}";
        post(kakao);
        Intent i = shadowOf(app).getNextStartedActivity();
        assertEquals("kakaomap://route?sp=1,2&ep=3,4&by=FOOT", i.getDataString());
        assertEquals("net.daum.android.map", i.getPackage());
        assertTrue((i.getFlags() & Intent.FLAG_ACTIVITY_NEW_TASK) != 0);
        assertTrue("창은 그대로 떠 있다", s.floating.up());
        post("{\"type\":\"url\",\"url\":\"https://news.example/1\",\"app\":\"intent://x#Intent;component=a/.B;end\",\"package\":\"a.b\"}");
        i = shadowOf(app).getNextStartedActivity();
        assertEquals("앱 주소가 이상하면 웹 주소로", "https://news.example/1", i.getDataString());
        assertNull(i.getPackage());
        post("{\"type\":\"url\",\"url\":\"kakaomap://route?ep=1,2\"}");
        assertEquals("kakaomap://route?ep=1,2", shadowOf(app).getNextStartedActivity().getDataString());
        shadowOf(app).checkActivities(true);
        android.content.pm.ActivityInfo web = new android.content.pm.ActivityInfo();
        web.packageName = "com.example.browser";
        web.name = "com.example.browser.Main";
        android.content.pm.ResolveInfo ri = new android.content.pm.ResolveInfo();
        ri.activityInfo = web;
        shadowOf(app.getPackageManager()).addResolveInfoForIntent(new Intent(Intent.ACTION_VIEW, Uri.parse("https://map.kakao.com/link/by/walk/1")), ri);
        post(kakao);
        assertEquals("카카오맵이 없으면", "https://map.kakao.com/link/by/walk/1", shadowOf(app).getNextStartedActivity().getDataString());
        shadowOf(app).checkActivities(false);
        post("{\"type\":\"open\",\"path\":\"/?conv=12&locate=1\"}");
        i = shadowOf(app).getNextStartedActivity();
        assertEquals("app.test.site", i.getPackage());
        assertEquals(SITE + "/?conv=12&locate=1", i.getDataString());
    }

    @Test
    public void 로그인하고_오시면_이어서() throws Exception {
        ask();
        help();
        web().client().onReceivedHttpError(web().real, WindowTest.req(SITE + "/coach?float=1", true, false, false),
                new android.webkit.WebResourceResponse("text/html", "utf-8", 401, "x", new java.util.HashMap<>(), null));
        say("연차 며칠 남았어");
        assertTrue(seen(), seen().contains("로그인이 필요해요") && seen().contains("연차 며칠 남았어"));
        press("🔑 로그인");
        assertEquals(MainActivity.class.getName(), shadowOf(app).getNextStartedActivity().getComponent().getClassName());
        assertTrue(seen(), seen().contains("로그인하시면"));
        CoachService.jarvisSeen(app, new JSONObject().put("jarvis_bubble", "/coach").put("jarvis_bubble_float", "/coach?float=1"));
        idle(0);
        assertEquals(2, WindowTest.webs.size());
        web().finished();
        idle(500);
        assertTrue(web().asked.get(0).contains("연차 며칠 남았어"));
    }

    void press(String t) throws Exception {
        assertTrue(t + ": " + seen(), press(root(), t));
        idle(0);
    }

    static boolean press(View v, String t) {
        if (v.getVisibility() != View.VISIBLE) return false;
        if (v instanceof TextView && ((TextView) v).getText().toString().contains(t) && v.hasOnClickListeners()) return v.performClick();
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) if (press(((ViewGroup) v).getChildAt(i), t)) return true;
        return false;
    }

    @Test
    public void 확인_창도_떠_있는_창으로() throws Exception {
        talk();
        JsResult r = WindowTest.result();
        assertTrue(web().getWebChromeClient().onJsConfirm(web().real, SITE, "메일을 보낼까요?", r));
        AlertDialog b = WindowTest.box();
        assertTrue(b.isShowing());
        assertEquals(WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, b.getWindow().getAttributes().type);
        assertEquals("아직", WindowTest.answer(r));
        WindowTest.click(AlertDialog.BUTTON_NEGATIVE);
        assertEquals("취소", WindowTest.answer(r));
    }

    @Test
    public void 파일_고르기() throws Exception {
        talk();
        List<Uri[]> got = new ArrayList<>();
        WebChromeClient.FileChooserParams p = new WebChromeClient.FileChooserParams() {
            public int getMode() {
                return MODE_OPEN_MULTIPLE;
            }

            public String[] getAcceptTypes() {
                return new String[0];
            }

            public boolean isCaptureEnabled() {
                return false;
            }

            public CharSequence getTitle() {
                return "";
            }

            public String getFilenameHint() {
                return "";
            }

            public Intent createIntent() {
                return null;
            }
        };
        assertTrue(web().getWebChromeClient().onShowFileChooser(web().real, got::add, p));
        assertTrue(help());
        assertNotNull(shadowOf(a).getNextStartedActivityForResult());
        assertEquals("고르시는 동안 가리지 않는다", 0f, lp().alpha, 0f);
        a.onActivityResult(83, -1, new Intent().setData(Uri.parse("content://x/1")));
        idle(0);
        assertEquals("content://x/1", got.get(0)[0].toString());
        assertTrue(a.isFinishing() && lp().alpha == 1f);
    }

    @Test
    public void 마이크_허락도_도우미_창에서() throws Exception {
        shadowOf(app).denyPermissions(Manifest.permission.RECORD_AUDIO);
        ask();
        assertTrue(help());
        assertTrue(seen(), seen().contains("마이크를 허용하면"));
        assertEquals("허락 창을 가리지 않는다", 0f, lp().alpha, 0f);
        a.onRequestPermissionsResult(82, new String[]{Manifest.permission.RECORD_AUDIO}, new int[]{-1});
        idle(0);
        Intent i = null;
        for (org.robolectric.shadows.ShadowActivity.IntentForResult x = shadowOf(a).getNextStartedActivityForResult(); x != null; x = shadowOf(a).getNextStartedActivityForResult()) if (RecognizerIntent.ACTION_RECOGNIZE_SPEECH.equals(x.intent.getAction())) i = x.intent;
        assertNotNull("폰의 음성 입력 창으로", i);
        web().finished();
        a.onActivityResult(81, -1, new Intent().putStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS, WindowTest.words("점심 메뉴").getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)));
        idle(500);
        assertTrue(web().asked.get(0).contains("점심 메뉴"));
        assertEquals(1f, lp().alpha, 0f);
    }

    // ---------- 위치 ----------

    static final List<String> told = new ArrayList<>();

    Object place(String key, String method, Object... x) throws Exception {
        Object o = web().bridge.get("UrlAppLocation");
        for (Method m : o.getClass().getDeclaredMethods()) {
            if (!m.getName().equals(method)) continue;
            m.setAccessible(true);
            Object[] all = new Object[x.length + 1];
            all[0] = key == null ? web().token() : key;
            System.arraycopy(x, 0, all, 1, x.length);
            Object r = m.invoke(o, all);
            idle(0);
            return r;
        }
        throw new AssertionError(method);
    }

    String answer(String id) {
        for (String t : web().scripts) if (t.contains("__urlappLocationDone(\"" + id + "\",")) return t.substring(t.indexOf("\",") + 2, t.lastIndexOf(");}catch"));
        return "";
    }

    void here() {
        LocationManager lm = app.getSystemService(LocationManager.class);
        shadowOf(lm).setLocationEnabled(true);
        shadowOf(lm).setProviderEnabled(LocationManager.GPS_PROVIDER, true);
        Location l = new Location(LocationManager.GPS_PROVIDER);
        l.setLatitude(37.123456);
        l.setLongitude(127.654321);
        l.setAccuracy(12);
        l.setTime(System.currentTimeMillis());
        l.setElapsedRealtimeNanos(android.os.SystemClock.elapsedRealtimeNanos());
        shadowOf(lm).simulateLocation(l);
    }

    @Test
    public void 위치는_처음_한_번_허락받고_물을_때만() throws Exception {
        talk();
        here();
        assertEquals("prompt", new JSONObject((String) place(null, "state")).getString("permission"));
        assertEquals("열쇠가 틀리면 답하지 않는다", "{}", place("남의 열쇠", "state"));
        place("남의 열쇠", "get", "l1", 8000);
        assertNull(shadowOf(app).getNextStartedActivity());
        place(null, "get", "l1", 8000);
        assertTrue(help());
        assertEquals("", answer("l1"));
        org.robolectric.shadows.ShadowActivity.PermissionsRequest q = shadowOf(a).getLastRequestedPermission();
        assertEquals("[android.permission.ACCESS_FINE_LOCATION, android.permission.ACCESS_COARSE_LOCATION]", java.util.Arrays.toString(q.requestedPermissions));
        assertEquals("허락 창을 가리지 않는다", 0f, lp().alpha, 0f);
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION);
        a.onRequestPermissionsResult(84, q.requestedPermissions, new int[]{0, 0});
        idle(0);
        JSONObject r = new JSONObject(answer("l1"));
        assertEquals(37.123456, r.getDouble("lat"), 1e-6);
        assertEquals(127.654321, r.getDouble("lon"), 1e-6);
        assertEquals(12, r.getInt("accuracy"));
        assertTrue("재고 나면 바로 사라진다", a.isFinishing());
        assertEquals(1f, lp().alpha, 0f);
        assertEquals("granted", new JSONObject((String) place(null, "state")).getString("permission"));
        gone();
        place(null, "get", "l2", 8000);
        assertTrue(help());
        assertTrue(answer("l2"), answer("l2").contains("37.123456"));
        assertFalse("기록에 자리를 남기지 않는다", CoachLog.all(app).toString().contains("37.12"));
    }

    @Test
    public void 위치를_거절하시거나_꺼져_있으면() throws Exception {
        talk();
        place(null, "get", "l1", 8000);
        assertTrue(help());
        a.onRequestPermissionsResult(84, new String[]{Manifest.permission.ACCESS_FINE_LOCATION}, new int[]{-1});
        idle(0);
        assertEquals("{\"error\":\"permission\"}", answer("l1"));
        assertTrue(a.isFinishing());
        gone();
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION);
        shadowOf(app.getSystemService(LocationManager.class)).setLocationEnabled(false);
        place(null, "get", "l2", 8000);
        assertTrue(help());
        assertEquals("{\"error\":\"off\"}", answer("l2"));
        assertEquals("켜는 화면을 열어 드린다", Settings.ACTION_LOCATION_SOURCE_SETTINGS, shadowOf(app).getNextStartedActivity().getAction());
        s.floating.close();
        while (shadowOf(app).getNextStartedActivity() != null) idle(0);
        place(null, "get", "l3", 8000);
        assertNull("창이 없으면 재지 않는다", shadowOf(app).getNextStartedActivity());
    }

    @Test
    public void 듣는_중에_위치를_물어도_둘_다() throws Exception {
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION);
        here();
        talk();
        post("{\"type\":\"mic\"}");
        assertTrue(help());
        place(null, "get", "l1", 8000);
        assertTrue(help());
        assertTrue(answer("l1"), answer("l1").contains("37.123456"));
        assertFalse("듣기는 이어진다", a.isFinishing());
        say("근처 카페 알려 줘");
        assertEquals(2, web().asked.size());
        assertTrue(a.isFinishing());
    }

    @Test
    public void 예전_창에서도_위치() throws Exception {
        CoachService.setFloatOn(app, false);
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION);
        here();
        ActivityController<CoachJarvisActivity> c = Robolectric.buildActivity(CoachJarvisActivity.class).setup();
        idle(0);
        web().finished();
        place(null, "get", "l1", 8000);
        assertTrue(answer("l1"), answer("l1").contains("37.123456"));
        shadowOf(app).denyPermissions(Manifest.permission.ACCESS_FINE_LOCATION);
        place(null, "get", "l2", 8000);
        assertEquals(74, shadowOf(c.get()).getLastRequestedPermission().requestCode);
        c.get().onRequestPermissionsResult(74, new String[]{Manifest.permission.ACCESS_FINE_LOCATION}, new int[]{-1});
        assertEquals("{\"error\":\"permission\"}", answer("l2"));
        post("{\"type\":\"url\",\"url\":\"https://map.kakao.com/link/map/1\",\"app\":\"kakaomap://route?ep=1,2\",\"package\":\"net.daum.android.map\"}");
        Intent i = shadowOf(app).getNextStartedActivity();
        assertEquals("kakaomap://route?ep=1,2", i.getDataString());
        assertEquals("net.daum.android.map", i.getPackage());
        assertSame(c.get(), c.get());
        c.pause().stop().destroy();
    }
}
