package app.jarvis.urlapp;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.AlertDialog;
import android.app.Application;
import android.content.ComponentName;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.Uri;
import android.os.Bundle;
import android.os.Looper;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.JsResult;
import android.webkit.ValueCallback;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.TextView;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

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
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.RealObject;
import org.robolectric.shadows.ShadowAlertDialog;
import org.robolectric.shadows.ShadowSpeechRecognizer;
import org.robolectric.shadows.ShadowWebView;

/**
 * 1.56 자비스에게 묻기 창을 안드로이드 14 실행 환경(Robolectric)에서 — 듣기·답 화면·로그인·링크·닫기의 순서.
 * 진짜 웹 화면과 음성 인식은 흉내다 (모양·속도·진짜 목소리는 폰에서만 알 수 있다). 돌리는 법: test/window/run.sh
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {34, 35}, shadows = WindowTest.Web.class)
public class WindowTest {
    static final String SITE = "https://pc.example.net:8443";
    static final List<Web> webs = new ArrayList<>();

    /** 자비스 화면 흉내: 받은 스크립트를 적고, 준비 상태에 맞게 답한다. */
    @Implements(WebView.class)
    public static class Web extends ShadowWebView {
        @RealObject WebView real;
        final List<String> loads = new ArrayList<>(), heard = new ArrayList<>(), asked = new ArrayList<>(), scripts = new ArrayList<>();
        final Map<String, Object> bridge = new HashMap<>();
        String ready = "0"; // coachHear·coachAsk 가 있으면 1
        int paused, resumed;
        boolean dead;

        @Implementation
        protected void loadUrl(String u) {
            if (loads.isEmpty()) webs.add(this);
            loads.add(u);
        }

        @Implementation
        protected String getUrl() {
            return loads.isEmpty() ? null : loads.get(loads.size() - 1);
        }

        @Implementation
        protected void addJavascriptInterface(Object o, String n) {
            bridge.put(n, o);
        }

        static String hand = "function"; // 손동작 화면에 handStart 가 있는지

        @Implementation
        protected void evaluateJavascript(String s, ValueCallback<String> cb) {
            scripts.add(s);
            String r = s.contains("coachHear") || s.contains("coachAsk") ? ready : "null";
            if (r.equals("1") && s.contains("window.coachHear(")) heard.add(s.substring(s.indexOf("window.coachHear("), s.indexOf(");}catch")));
            if (r.equals("1") && s.contains("window.coachAsk(")) asked.add(s.substring(s.indexOf("window.coachAsk("), s.indexOf(");if(p")));
            if (s.equals("typeof window.handStart")) r = hand;
            final String back = r;
            if (cb != null) new android.os.Handler(Looper.getMainLooper()).post(() -> cb.onReceiveValue("\"" + back + "\""));
        }

        @Implementation
        protected void onPause() {
            paused++;
        }

        @Implementation
        protected void onResume() {
            resumed++;
        }

        @Implementation
        protected void destroy() {
            dead = true;
        }

        WebViewClient client() {
            return getWebViewClient();
        }

        void finished() {
            ready = "1";
            client().onPageFinished(real, loads.get(loads.size() - 1));
            idle(0);
        }

        /** 화면이 앱에 보내는 알림. key 가 null 이면 진짜 열쇠. */
        void post(String key, String json) throws Exception {
            Object host = bridge.get(CoachJarvis.RAW);
            Method m = host.getClass().getDeclaredMethod("post", String.class, String.class);
            m.setAccessible(true);
            m.invoke(host, key == null ? token() : key, json);
            idle(0);
        }

        String token() throws Exception {
            Field f = CoachJarvisWeb.class.getDeclaredField("token");
            f.setAccessible(true);
            return (String) f.get(live());
        }
    }

    static Object live() throws Exception {
        Field f = CoachJarvisWeb.class.getDeclaredField("live");
        f.setAccessible(true);
        return f.get(null);
    }

    static void idle(long ms) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms));
    }

    static Web web() {
        return webs.get(webs.size() - 1);
    }

    static Field field(Class<?> c, String n) throws Exception {
        Field f = c.getDeclaredField(n);
        f.setAccessible(true);
        return f;
    }

    Application app;
    ActivityController<CoachJarvisActivity> c;
    CoachJarvisActivity a;

    @Before
    public void before() throws Exception {
        app = RuntimeEnvironment.getApplication();
        webs.clear();
        Method d = CoachJarvisWeb.class.getDeclaredMethod("drop");
        d.setAccessible(true);
        d.invoke(null);
        field(CoachApi.class, "cfgCache").set(null, new JSONObject().put("_origin", SITE));
        CoachService.instance = Robolectric.buildService(CoachService.class).get();
        CoachService.jarvisSeen(app, new JSONObject().put("jarvis_bubble", "/coach"));
        shadowOf(app).grantPermissions(android.Manifest.permission.RECORD_AUDIO);
        ComponentName rec = new ComponentName("com.example.speech", "com.example.speech.Rec");
        shadowOf(app.getPackageManager()).addServiceIfNotPresent(rec);
        IntentFilter f = new IntentFilter("android.speech.RecognitionService");
        shadowOf(app.getPackageManager()).addIntentFilterForService(rec, f);
        ShadowSpeechRecognizer.reset();
    }

    @After
    public void after() {
        try {
            if (c != null) c.pause().stop().destroy();
        } catch (RuntimeException ignored) {
            // 시험이 이미 닫음
        }
        CoachService.instance = null;
    }

    void open() {
        c = Robolectric.buildActivity(CoachJarvisActivity.class).setup();
        a = c.get();
        idle(0);
    }

    static Bundle words(String t) {
        Bundle b = new Bundle();
        ArrayList<String> l = new ArrayList<>();
        l.add(t);
        b.putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, l);
        return b;
    }

    static ShadowSpeechRecognizer mic() {
        return shadowOf(ShadowSpeechRecognizer.getLatestSpeechRecognizer());
    }

    void partial(String t) {
        mic().triggerOnPartialResults(words(t));
        idle(0);
    }

    /** 말이 끝남: 인식기의 결과 + CoachTurn 이 끝을 기다리는 시간. */
    void say(String t) {
        partial(t);
        mic().triggerOnResults(words(t));
        idle(6000);
    }

    /** 화면에 보이는 글 (숨긴 것 빼고). */
    static String seen(View v) {
        if (v.getVisibility() != View.VISIBLE) return "";
        StringBuilder s = new StringBuilder(v instanceof TextView ? ((TextView) v).getText() + "|" : "");
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) s.append(seen(((ViewGroup) v).getChildAt(i)));
        return s.toString();
    }

    String seen() {
        return seen(a.findViewById(android.R.id.content));
    }

    boolean press(View v, String t) {
        if (v.getVisibility() != View.VISIBLE) return false;
        if (v instanceof TextView && ((TextView) v).getText().toString().contains(t) && v.hasOnClickListeners()) {
            v.performClick();
            idle(0);
            return true;
        }
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) if (press(((ViewGroup) v).getChildAt(i), t)) return true;
        return false;
    }

    void press(String t) {
        assertTrue(t + " 단추: " + seen(), press(a.findViewById(android.R.id.content), t));
    }

    static WebResourceRequest req(String u, boolean main, boolean hand, boolean moved) {
        return new WebResourceRequest() {
            public Uri getUrl() {
                return Uri.parse(u);
            }

            public boolean isForMainFrame() {
                return main;
            }

            public boolean isRedirect() {
                return moved;
            }

            public boolean hasGesture() {
                return hand;
            }

            public String getMethod() {
                return "GET";
            }

            public Map<String, String> getRequestHeaders() {
                return new HashMap<>();
            }
        };
    }

    void httpError(int code) {
        web().client().onReceivedHttpError(web().real, req(SITE + "/coach?theme=light", true, false, false),
                new WebResourceResponse("text/html", "utf-8", code, "x", new HashMap<>(), null));
        web().client().onPageFinished(web().real, web().loads.get(0));
        idle(0);
    }

    // ---------- 듣기 → 답 화면 ----------

    @Test
    public void 화면이_뜨기_전부터_듣고_뜨면_카드로() throws Exception {
        open();
        assertEquals(SITE + "/coach?theme=light&can=mission,speak", web().loads.get(0));
        assertTrue(seen(), seen().contains("듣는 중"));
        partial("내일 날씨");
        assertTrue(seen(), seen().contains("내일 날씨"));
        web().finished();
        assertFalse("화면이 뜨면 아래 막대는 숨김: " + seen(), seen().contains("내일 날씨"));
        assertTrue(web().heard.toString(), web().heard.get(0).contains("on:true") && web().heard.get(0).contains("내일 날씨"));
        partial("내일 날씨 어때");
        assertTrue(web().heard.get(web().heard.size() - 1).contains("내일 날씨 어때"));
        assertTrue(web().asked.isEmpty());
        say("내일 날씨 어때");
        assertEquals("한 번만, 들은 그대로, 읽어 주기 없이: " + web().asked, 1, web().asked.size());
        assertEquals("window.coachAsk(\"내일 날씨 어때\",{voice:true,speak:false}", web().asked.get(0));
        assertTrue(web().heard.get(web().heard.size() - 1).contains("on:false"));
        idle(30_000);
        assertEquals("다시 보내지 않음", 1, web().asked.size());
        assertFalse(a.isFinishing());
    }

    @Test
    public void 화면이_말보다_늦게_떠도_한_번_묻는다() throws Exception {
        open();
        say("회의실 예약 규정 알려 줘");
        assertTrue(seen(), seen().contains("▶ 회의실 예약 규정 알려 줘"));
        assertTrue(web().asked.isEmpty());
        web().client().onPageFinished(web().real, web().loads.get(0)); // 떴지만 coachAsk 는 아직
        idle(700);
        assertTrue(web().asked.isEmpty());
        web().ready = "1";
        idle(1000);
        assertEquals(1, web().asked.size());
        assertFalse(seen(), seen().contains("▶"));
    }

    @Test
    public void 화면이_끝내_안_되면_들은_말을_보여_주고_다시() throws Exception {
        open();
        say("오늘 일정 알려 줘");
        idle(20_000);
        assertTrue(seen(), seen().contains("늦어요") && seen().contains("들은 말: 오늘 일정 알려 줘"));
        press("다시");
        assertEquals("새로 연다", 2, webs.size());
        web().finished();
        idle(500);
        assertEquals(1, web().asked.size());
        assertTrue(web().asked.get(0).contains("오늘 일정 알려 줘"));
        assertTrue(webs.get(0).asked.isEmpty());
    }

    @Test
    public void 로그인이_없으면_알리고_로그인하고_오면_이어서() throws Exception {
        open();
        httpError(401);
        assertTrue("듣는 중에는 끝까지 듣는다: " + seen(), seen().contains("듣는 중"));
        say("연차 며칠 남았어");
        assertTrue(seen(), seen().contains("로그인이 필요해요") && seen().contains("연차 며칠 남았어"));
        press("🔑 로그인");
        assertEquals(MainActivity.class.getName(), shadowOf(app).getNextStartedActivity().getComponent().getClassName());
        c.pause().stop();
        assertFalse("로그인 화면에 가 있는 동안 남아 있음", a.isFinishing());
        c.restart().start().resume();
        idle(0);
        assertEquals(2, webs.size());
        web().finished();
        idle(500);
        assertEquals(1, web().asked.size());
        assertTrue(web().asked.get(0).contains("연차 며칠 남았어"));
    }

    @Test
    public void 로그인_화면으로_넘기는_서버도() throws Exception {
        open();
        assertTrue(web().client().shouldOverrideUrlLoading(web().real, req(SITE + "/login?next=/coach", true, false, true)));
        say("안녕");
        assertTrue(seen(), seen().contains("로그인이 필요해요"));
    }

    @Test
    public void 못_알아들으면_다시() throws Exception {
        open();
        for (int i = 0; i < 12 && !seen().contains("못 알아들었어요"); i++) {
            mic().triggerOnError(SpeechRecognizer.ERROR_NO_MATCH);
            idle(2000);
        }
        assertTrue(seen(), seen().contains("못 알아들었어요"));
        assertTrue(web().asked.isEmpty());
        press("🗣");
        assertTrue(seen(), seen().contains("듣는 중"));
        web().finished();
        say("다시 물어볼게 환율 얼마야");
        assertEquals(1, web().asked.size());
    }

    @Test
    public void 마이크를_거절하면_폰의_음성_창으로() throws Exception {
        shadowOf(app).denyPermissions(android.Manifest.permission.RECORD_AUDIO);
        open();
        assertTrue(seen(), seen().contains("마이크를 허용하면"));
        a.onRequestPermissionsResult(72, new String[]{android.Manifest.permission.RECORD_AUDIO}, new int[]{-1});
        Intent i = shadowOf(a).getNextStartedActivityForResult().intent;
        if (!RecognizerIntent.ACTION_RECOGNIZE_SPEECH.equals(i.getAction())) i = shadowOf(a).getNextStartedActivityForResult().intent;
        assertEquals(RecognizerIntent.ACTION_RECOGNIZE_SPEECH, i.getAction());
        web().finished();
        a.onActivityResult(71, -1, new Intent().putStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS, words("점심 메뉴").getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)));
        idle(500);
        assertEquals(1, web().asked.size());
        assertTrue(web().asked.get(0).contains("점심 메뉴"));
    }

    // ---------- 두 번째부터 · 안 보일 때 ----------

    @Test
    public void 닫았다_열면_같은_화면_십분_뒤엔_버린다() throws Exception {
        open();
        web().finished();
        Web first = web();
        first.post(null, "{\"type\":\"close\"}");
        assertTrue(a.isFinishing());
        c.pause().stop().destroy();
        assertTrue("안 보일 때 멈춤", first.paused > 0 && !first.dead && first.real.getParent() == null);
        idle(60_000);
        int was = first.resumed;
        open();
        assertEquals("다시 읽지 않음", 1, first.loads.size());
        assertEquals(1, webs.size());
        assertTrue(first.resumed > was && first.real.getParent() != null);
        assertFalse("바로 카드로: " + seen(), seen().contains("듣는 중"));
        say("하나 더 물어볼게 지금 몇 시야");
        assertEquals(1, first.asked.size());
        c.pause().stop().destroy();
        idle(CoachJarvisWeb.KEEP_MS + 1000);
        assertTrue("10분 뒤 버림", first.dead && live() == null);
        open();
        assertEquals(2, webs.size());
    }

    @Test
    public void 새_창이_먼저_뜨고_옛_창이_늦게_사라져도() throws Exception {
        open();
        web().finished();
        ActivityController<CoachJarvisActivity> old = c;
        old.pause();
        open();
        old.stop().destroy();
        assertNotNull("새 창의 화면이 떨어지지 않음", web().real.getParent());
        say("이어서 물어볼게 환율은 얼마야");
        assertEquals(1, web().asked.size());
    }

    @Test
    public void 떠_있는데_또_부르면_답은_두고_다시_듣는다() throws Exception {
        open();
        web().finished();
        say("첫 번째 물음이야 알려 줘");
        a.onNewIntent(new Intent());
        idle(0);
        assertEquals(1, webs.size());
        assertTrue(web().heard.get(web().heard.size() - 1).contains("on:true"));
        say("두 번째 물음이야 알려 줘");
        assertEquals(2, web().asked.size());
    }

    @Test
    public void 홈으로_나가면_듣기도_창도_끝() throws Exception {
        open();
        web().finished();
        c.pause().stop();
        assertTrue(a.isFinishing());
        assertTrue(web().paused > 0);
        assertNull(field(CoachJarvisActivity.class, "turn").get(a));
        assertNull(field(CoachJarvisActivity.class, "sr").get(a));
        int n = web().heard.size();
        web().post(null, "{\"type\":\"mic\"}");
        assertNull("안 보이는 화면은 마이크를 못 켬", field(CoachJarvisActivity.class, "turn").get(a));
        web().post(null, "{\"type\":\"open\",\"path\":\"/\"}");
        assertNull(shadowOf(app).getNextStartedActivity());
        assertEquals(n, web().heard.size());
    }

    // ---------- 화면의 알림 · 링크 · 막기 ----------

    @Test
    public void 열쇠가_틀리면_듣지_않는다() throws Exception {
        open();
        web().finished();
        web().post("다른 열쇠", "{\"type\":\"close\"}");
        assertFalse(a.isFinishing());
        web().post(null, "모르는 글");
        web().post(null, "{\"type\":\"eval\"}");
        assertFalse(a.isFinishing());
        web().post(null, "{\"type\":\"close\"}");
        assertTrue(a.isFinishing());
    }

    @Test
    public void 카드의_마이크() throws Exception {
        open();
        web().finished();
        say("첫 물음이야 알려 줘");
        web().post(null, "{\"type\":\"mic\"}");
        assertNotNull(field(CoachJarvisActivity.class, "turn").get(a));
        partial("이어서 하나만");
        web().post(null, "{\"type\":\"mic_stop\"}");
        idle(3000);
        assertEquals(web().asked.toString(), 2, web().asked.size());
        web().post(null, "{\"type\":\"mic\"}");
        web().post(null, "{\"type\":\"mic_stop\"}");
        assertNull("말 없이 멈추면 그냥 끝", field(CoachJarvisActivity.class, "turn").get(a));
        assertEquals(2, web().asked.size());
    }

    @Test
    public void 이어_보기는_자비스_앱으로() throws Exception {
        open();
        web().finished();
        web().post(null, "{\"type\":\"open\",\"path\":\"/?conv=12\"}");
        Intent i = shadowOf(app).getNextStartedActivity();
        assertEquals(Intent.ACTION_VIEW, i.getAction());
        assertEquals("app.test.site", i.getPackage());
        assertEquals(SITE + "/?conv=12", i.getDataString());
        c.pause().stop();
        assertFalse("돌아오면 답이 그대로 있게", a.isFinishing());
        c.restart().start().resume();
        web().post(null, "{\"type\":\"open\",\"path\":\"//evil.example/a\"}");
        assertEquals("다른 사이트로는 못 감", SITE + "/", shadowOf(app).getNextStartedActivity().getDataString());
    }

    @Test
    public void 답_속_링크() throws Exception {
        open();
        web().finished();
        String[][] l = {{"https://map.kakao.com/link/map/1", "https://map.kakao.com/link/map/1"}, {"kakaomap://route?ep=1,2", "kakaomap://route?ep=1,2"}, {"tel:021234567", "tel:021234567"}, {"vnd.youtube:abc", "vnd.youtube:abc"}};
        for (String[] x : l) {
            web().post(null, new JSONObject().put("type", "url").put("url", x[0]).toString());
            Intent i = shadowOf(app).getNextStartedActivity();
            assertEquals(x[1], i.getDataString());
            assertNull(i.getPackage());
        }
        web().post(null, new JSONObject().put("type", "url").put("url", "intent://route#Intent;scheme=nmap;component=com.x/.Secret;end").toString());
        Intent i = shadowOf(app).getNextStartedActivity();
        assertNull("앱의 안쪽 창을 바로 부르지 못함", i.getComponent());
        for (String bad : new String[]{"javascript:alert(1)", "file:///sdcard/a", "content://x/y", "data:text/html,x", ""}) {
            web().post(null, new JSONObject().put("type", "url").put("url", bad).toString());
            assertNull(bad, shadowOf(app).getNextStartedActivity());
        }
    }

    @Test
    public void 자비스_말고는_열지_않는다() throws Exception {
        open();
        web().finished();
        WebViewClient w = web().client();
        assertFalse("그 화면은 엶", w.shouldOverrideUrlLoading(web().real, req(SITE + "/coach?theme=dark", true, false, false)));
        for (String u : new String[]{"https://evil.example/", SITE + "/other", "https://pc.example.net/coach", "http://pc.example.net:8443/coach", "intent://x#Intent;end", "file:///a"}) {
            assertTrue(u, w.shouldOverrideUrlLoading(web().real, req(u, true, false, false)));
            assertNull("스스로 넘어가는 것은 아무 데도 안 감", shadowOf(app).getNextStartedActivity());
        }
        assertTrue(w.shouldOverrideUrlLoading(web().real, req("https://news.example/1", true, true, false)));
        assertEquals("누르신 링크는 브라우저로", "https://news.example/1", shadowOf(app).getNextStartedActivity().getDataString());
        assertFalse("답 속 지도 창은 보임", w.shouldOverrideUrlLoading(web().real, req("https://map.kakao.com/embed", false, false, false)));
        assertTrue(w.shouldOverrideUrlLoading(web().real, req("intent://x#Intent;end", false, false, false)));
        assertNull(shadowOf(app).getNextStartedActivity());
        w.onPageStarted(web().real, "https://evil.example/", null); // 막지 못한 길(POST)
        idle(0);
        assertEquals("about:blank", web().loads.get(web().loads.size() - 1));
    }

    static JsResult result() throws Exception {
        Class<?> rc = Class.forName("android.webkit.JsResult$ResultReceiver");
        Object r = java.lang.reflect.Proxy.newProxyInstance(rc.getClassLoader(), new Class[]{rc}, (p, m, x) -> {
            yes.add(x[0]);
            return null;
        });
        Constructor<?> k = JsResult.class.getDeclaredConstructor(rc);
        k.setAccessible(true);
        return (JsResult) k.newInstance(r);
    }

    static final List<Object> yes = new ArrayList<>(); // confirm() 된 것 (cancel() 은 shadowOf(…).wasCancelled())

    static String answer(JsResult r) {
        return yes.contains(r) ? "예" : shadowOf(r).wasCancelled() ? "취소" : "아직";
    }

    static AlertDialog box() {
        idle(0);
        return (AlertDialog) ShadowAlertDialog.getLatestDialog();
    }

    static void click(int button) {
        box().getButton(button).performClick();
        idle(0);
    }

    @Test
    public void 확인_창은_찰스님이_누를_때만_예() throws Exception {
        open();
        web().finished();
        WebView v = web().real;
        android.webkit.WebChromeClient chrome = web().getWebChromeClient();
        JsResult r = result();
        assertTrue(chrome.onJsConfirm(v, SITE, "메일을 보낼까요?", r));
        assertTrue(box().isShowing());
        assertEquals("메일을 보낼까요?", shadowOf(box()).getMessage().toString());
        assertEquals("아직", answer(r));
        click(AlertDialog.BUTTON_POSITIVE);
        assertEquals("예", answer(r));
        chrome.onJsConfirm(v, SITE, "지울까요?", r = result());
        click(AlertDialog.BUTTON_NEGATIVE);
        assertEquals("취소", answer(r));
        chrome.onJsConfirm(v, SITE, "보낼까요?", r = result());
        box().cancel(); // 뒤로 가기·바깥 누름
        idle(0);
        assertEquals("취소", answer(r));
        chrome.onJsConfirm(v, SITE, "보낼까요?", r = result());
        idle(0);
        c.pause().stop().destroy();
        assertEquals("답하지 않고 닫으면 취소", "취소", answer(r));
        chrome.onJsConfirm(v, SITE, "보낼까요?", r = result());
        assertEquals("안 보이는 화면의 확인은 취소", "취소", answer(r));
        open();
        web().getWebChromeClient().onJsAlert(web().real, SITE, "끝났어요", r = result());
        click(AlertDialog.BUTTON_POSITIVE);
        assertEquals("예", answer(r));
    }

    // ---------- 그 밖 ----------

    @Test
    public void 화면이_죽어도_앱은_살고_다시_묻지는_않는다() throws Exception {
        open();
        web().finished();
        say("길게 조사해 줘");
        assertTrue(web().client().onRenderProcessGone(web().real, null));
        idle(0);
        assertTrue(seen(), seen().contains("자비스 앱 대화에 남아"));
        assertFalse(a.isFinishing());
        assertNull(live());
        press("자비스 앱");
        assertEquals("app.test.site", shadowOf(app).getNextStartedActivity().getPackage());
        assertEquals(1, webs.size());
    }

    @Test
    public void PC_에_못_닿으면() throws Exception {
        open();
        httpError(502);
        say("오늘 뉴스 알려 줘");
        assertTrue(seen(), seen().contains("닿지 못했어요") && seen().contains("오늘 뉴스 알려 줘"));
        press("다시");
        assertNotSame(webs.get(0), web());
        web().finished();
        idle(500);
        assertEquals(1, web().asked.size());
    }

    @Test
    public void 바깥을_누르면_닫힘_꺼져_있으면_안_뜸() throws Exception {
        open();
        ((View) field(CoachJarvisActivity.class, "root").get(a)).performClick();
        assertTrue(a.isFinishing());
        CoachService.jarvisSeen(app, new JSONObject().put("jarvis_bubble", ""));
        c = Robolectric.buildActivity(CoachJarvisActivity.class).create();
        assertTrue(c.get().isFinishing());
        c.destroy();
    }

    /** 1.59 예전 창에서도: 누르는 일은 창을 닫고 시키기로, 소리는 듣는 동안·닫으면 멈춤. */
    @Test
    public void 누르는_일을_맡기면_닫히고_소리는_듣는_동안_멈춘다() throws Exception {
        CoachService.prefs(app).edit().putBoolean("on", true).apply();
        int[] jobs = {0};
        field(CoachService.class, "plan").set(CoachService.instance, new android.os.Handler(Looper.getMainLooper()) {
            @Override
            public boolean sendMessageAtTime(android.os.Message m, long at) {
                jobs[0]++;
                return true;
            }
        });
        open();
        web().finished();
        assertEquals(1, FloatTest.quiet());
        web().post(null, FloatTest.KIA);
        assertEquals("아직 아무 말씀도 안 하심", 0, jobs[0]);
        say("내 차로 전송해 줘");
        assertEquals(0, FloatTest.quiet());
        web().post(null, FloatTest.KIA);
        assertEquals(1, jobs[0]);
        assertTrue(a.isFinishing());
        c.pause().stop().destroy();
        assertEquals(1, FloatTest.quiet());
        web().post(null, FloatTest.KIA);
        assertEquals(1, jobs[0]);
    }

    @Test
    @Config(qualifiers = "night")
    public void 어두운_화면이면_어둡게() throws Exception {
        open();
        assertEquals(SITE + "/coach?theme=dark&can=mission,speak", web().loads.get(0));
        assertSame(a, a);
    }
}
