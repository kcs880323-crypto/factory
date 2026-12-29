package app.jarvis.urlapp;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.Context;
import android.speech.tts.TextToSpeech;
import android.speech.tts.Voice;

import java.util.Collections;
import java.util.Locale;

import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowTextToSpeech;

/** 1.69 "말로 해 줘"라고 하신 일의 답만 소리로. 대화·메일 글은 폰 안 목소리로만. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {34, 35}, shadows = WindowTest.Web.class, qualifiers = "w360dp-h780dp-xhdpi")
public class AloudTest {
    CoachService s;

    @Before
    public void before() throws Exception {
        ShadowTextToSpeech.reset();
        Application app = RuntimeEnvironment.getApplication();
        WindowTest.field(CoachApi.class, "cfgCache").set(null, new JSONObject().put("_origin", WindowTest.SITE));
        s = CoachService.instance = Robolectric.buildService(CoachService.class).get();
        WindowTest.field(CoachService.class, "wm").set(s, app.getSystemService(Context.WINDOW_SERVICE));
        CoachService.prefs(app).edit().putBoolean("on", true).apply();
        java.lang.reflect.Method m = CoachService.class.getDeclaredMethod("showFace");
        m.setAccessible(true);
        m.invoke(s);
    }

    @After
    public void after() {
        CoachService.askMic = false;
        CoachService.instance = null;
    }

    static void voice(String name, boolean network) {
        ShadowTextToSpeech.addVoice(new Voice(name, Locale.KOREA, Voice.QUALITY_HIGH, Voice.LATENCY_NORMAL, network, Collections.emptySet()));
    }

    void ready() {
        TextToSpeech t = ShadowTextToSpeech.getLastTextToSpeechInstance();
        assertNotNull(t);
        shadowOf(t).getOnInitListener().onInit(TextToSpeech.SUCCESS);
        WindowTest.idle(0);
    }

    ShadowTextToSpeech tts() {
        return shadowOf(ShadowTextToSpeech.getLastTextToSpeechInstance());
    }

    boolean on() throws Exception {
        return (Boolean) WindowTest.field(CoachService.class, "aloudOn").get(s);
    }

    void message(String t) throws Exception {
        java.lang.reflect.Method m = CoachService.class.getDeclaredMethod("showMessage", String.class, String.class, boolean.class);
        m.setAccessible(true);
        m.invoke(s, "✅ 끝났어요", t, false);
    }

    @Test
    public void 대화_글은_폰_안_목소리로만() throws Exception {
        voice("ko-kr-x-ism-network", true);
        voice("ko-kr-x-kob-local", false);
        message("✅ 새 글 2개예요.");
        s.sayAloud("✅ 새 글 2개예요.", true);
        ready();
        assertEquals("새 글 2개예요.", tts().getLastSpokenText());
        assertEquals("ko-kr-x-kob-local", tts().getCurrentVoice().getName());
        s.sayAloud("날씨가 맑아요.", false);
        WindowTest.idle(0);
        assertEquals("날씨가 맑아요.", tts().getLastSpokenText());
        assertFalse("다른 글은 전처럼 고른 목소리", tts().getCurrentVoice() == null);
    }

    @Test
    public void 폰_안_목소리가_없으면_대화_글은_읽지_않는다() throws Exception {
        voice("ko-kr-x-ism-network", true);
        s.sayAloud("비밀 이야기", true);
        ready();
        assertNull(tts().getLastSpokenText());
        assertFalse(on());
        s.sayAloud("날씨가 맑아요.", false);
        WindowTest.idle(0);
        assertEquals("대화 글이 아니면 읽는다", "날씨가 맑아요.", tts().getLastSpokenText());
    }

    @Test
    public void 닫으시거나_말씀하시면_멈춘다() throws Exception {
        voice("ko-kr-x-kob-local", false);
        message("긴 답");
        s.sayAloud("긴 답", false);
        ready();
        assertTrue(on());
        s.hideBalloon();
        assertTrue(!on() && tts().isStopped());
        s.sayAloud("또 긴 답", false);
        WindowTest.idle(0);
        assertTrue(on());
        CoachService.askMic(true);
        WindowTest.idle(0);
        assertFalse("마이크가 켜지면", on());
        tts().clearLastSpokenText();
        s.sayAloud("듣는 중에 온 답", false);
        WindowTest.idle(0);
        assertNull("듣는 중에는 읽지 않는다", tts().getLastSpokenText());
    }

    @Test
    public void 준비되기_전에_닫으시면_읽지_않는다() throws Exception {
        voice("ko-kr-x-kob-local", false);
        message("답");
        s.sayAloud("답", false);
        s.hideBalloon();
        ready();
        assertNull(tts().getLastSpokenText());
    }

    @Test
    public void 읽는_소리를_못_쓰는_폰에서도_이어서_듣기가_막히지_않는다() throws Exception {
        s.sayAloud("답", false);
        shadowOf(ShadowTextToSpeech.getLastTextToSpeechInstance()).getOnInitListener().onInit(TextToSpeech.ERROR);
        WindowTest.idle(0);
        assertFalse(on());
        s.sayAloud("또", false);
        WindowTest.idle(0);
        java.lang.reflect.Method m = CoachService.class.getDeclaredMethod("reading");
        m.setAccessible(true);
        WindowTest.idle(9000);
        assertFalse((Boolean) m.invoke(s));
    }
}
