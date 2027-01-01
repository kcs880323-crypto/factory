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
        CoachLog.clear(app);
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

    // ---------- 1.70 처음부터 끝까지 같은 목소리 · 말로 끊기 ----------

    boolean heard(String t) throws Exception {
        java.lang.reflect.Method m = CoachService.class.getDeclaredMethod("ownHeard", String.class);
        m.setAccessible(true);
        return (Boolean) m.invoke(s, t);
    }

    @Test
    public void 폰_안에_또렷한_목소리가_있으면_인터넷_목소리로_시작하지_않는다() throws Exception {
        voice("ko-kr-x-aaa-ism-network", true);
        voice("ko-kr-x-kob-local", false);
        s.sayAloud("날씨가 맑아요.", false);
        ready();
        assertEquals("ko-kr-x-kob-local", tts().getCurrentVoice().getName());
        String l = String.join("\n", CoachLog.all(s));
        assertTrue(l, l.contains("읽기 시작 — 폰 목소리 ko-kr-x-kob-local (폰 안)"));
        assertFalse("읽는 글은 적지 않는다", l.contains("맑아요"));
    }

    @Test
    public void 이어폰이_통화용_소리길에서_돌아온_뒤에_읽는다() throws Exception {
        voice("ko-kr-x-kob-local", false);
        android.media.AudioManager am = (android.media.AudioManager) s.getSystemService(Context.AUDIO_SERVICE);
        s.sayAloud("첫 답", false);
        ready();
        tts().clearLastSpokenText();
        am.setBluetoothScoOn(true);
        s.sayAloud("날씨가 맑아요.", false);
        WindowTest.idle(400);
        assertNull(tts().getLastSpokenText());
        am.setBluetoothScoOn(false);
        WindowTest.idle(200);
        assertEquals("날씨가 맑아요.", tts().getLastSpokenText());
        tts().clearLastSpokenText();
        am.setBluetoothScoOn(true);
        s.sayAloud("비가 와요.", false);
        WindowTest.idle(2000);
        assertEquals("안 돌아와도 1.5초 뒤에는 읽는다", "비가 와요.", tts().getLastSpokenText());
        s.sayAloud("닫으신 답", false);
        s.hideBalloon();
        java.lang.reflect.Method m = CoachService.class.getDeclaredMethod("hushAloud");
        m.setAccessible(true);
        m.invoke(s);
        WindowTest.idle(3000);
        assertEquals("기다리는 사이 닫으시면 읽지 않는다", "비가 와요.", tts().getLastSpokenText());
    }

    @Test
    public void 초점은_말하기_전에_한_번_잡고_다_읽은_뒤_한_번_놓는다() throws Exception {
        voice("ko-kr-x-kob-local", false);
        org.robolectric.shadows.ShadowAudioManager am = shadowOf((android.media.AudioManager) s.getSystemService(Context.AUDIO_SERVICE));
        s.sayAloud("날씨가 맑아요. 바람은 약해요.", false);
        ready();
        android.media.AudioFocusRequest r = am.getLastAudioFocusRequest().audioFocusRequest;
        assertEquals(android.media.AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK, r.getFocusGain());
        assertNull(am.getLastAbandonedAudioFocusRequest());
        s.sayAloud("이어서 온 답", false);
        WindowTest.idle(300);
        assertTrue("읽는 동안 다시 잡지 않는다", r == am.getLastAudioFocusRequest().audioFocusRequest && am.getLastAbandonedAudioFocusRequest() == null);
        ShadowTextToSpeech.getLastTextToSpeechInstance().stop();
        WindowTest.idle(2000);
        assertTrue("다 읽으면 놓는다", r == am.getLastAbandonedAudioFocusRequest());
    }

    @Test
    public void 읽는_동안_끊는_말이_들리면_멈춘다() throws Exception {
        voice("ko-kr-x-kob-local", false);
        s.sayAloud("회의는 여기까지 정리했어요.", false);
        ready();
        assertFalse(heard("회의는"));
        assertFalse("읽는 글을 다시 들은 것", heard("회의는 여기까지 정리"));
        assertTrue(on() && !tts().isStopped());
        assertTrue(heard("회의는 여기까지 응 알겠어 고마워"));
        assertTrue(!on() && tts().isStopped());
        assertTrue(String.join("\n", CoachLog.all(s)).contains("말씀으로 읽기를 멈춤 ('알겠어')"));
        assertFalse("들은 말은 적지 않는다", String.join("\n", CoachLog.all(s)).contains("고마워"));
        assertFalse("멈춘 뒤에는 아무 일 없음", heard("그만"));
        assertTrue("폰 안 인식이 없는 폰에서는 까닭을 적고 쉰다", String.join("\n", CoachLog.all(s)).contains("말로 끊기를 쉼 — "));
    }

    @Test
    public void 말로_끊기를_끄거나_이_폰에서_안_되면_듣지_않는다() throws Exception {
        CoachService.setHushOn(s, false);
        java.util.List<String> off = new java.util.ArrayList<>();
        assertNull(CoachService.hush(t -> true, off::add));
        assertEquals("[off]", off.toString());
        assertEquals("", CoachService.hushNote(s));
        assertFalse(String.join("\n", CoachLog.all(s)).contains("말로 끊기"));
        CoachService.setHushOn(s, true);
        CoachService.hushBad("시험");
        assertEquals("한 번은 우연일 수 있다", 0, CoachService.prefs(s).getLong("hush_bad", 0));
        CoachService.hushBad("시험");
        java.util.List<String> told = new java.util.ArrayList<>();
        assertNull(CoachService.hush(t -> true, told::add));
        String l = String.join("\n", CoachLog.all(s));
        assertTrue("1.72 말없이 쉬지 않는다", l.contains("말로 끊기는 쉬는 중 — 시험") && told.toString().equals("[resting]"));
        assertNull(CoachService.hush(t -> true));
        assertEquals("같은 말을 되풀이해 적지는 않는다", l, String.join("\n", CoachLog.all(s)));
        String note = CoachService.hushNote(s);
        assertTrue(note, note.contains("쉬는 중") && note.contains("시험") && note.contains("껐다 켜시면"));
        CoachService.prefs(s).edit().putInt("hush_ver", -1).apply();
        assertEquals("1.72 업데이트하신 뒤에는 다시 해 본다", 0, CoachService.hushRest(s));
        CoachService.hushBad("새 판");
        assertTrue("새 판의 첫 번째는 우연일 수 있다", CoachService.prefs(s).getBoolean("hush_once", false));
        CoachService.setHushOn(s, true);
        assertNull(CoachService.hush(t -> true));
        assertFalse("다시 켜시면 다시 해 본다", l.equals(String.join("\n", CoachLog.all(s))));
        assertTrue("폰 안 인식이 없는 까닭이 설정에 보인다", CoachService.hushNote(s).contains("듣지 못했어요 — "));
    }

    @Test
    public void 다_듣고_하신_끊는_말은_새_일로_시키지_않는다() throws Exception {
        assertTrue(CoachService.justStop("응 알겠어 그만") && CoachService.justStop("그만 여기까지"));
        assertFalse(CoachService.justStop("다 됐어") || CoachService.justStop("그만큼 내려 줘") || CoachService.justStop("그만 듣고 음악 틀어 줘"));
        WindowTest.field(CoachService.class, "task").set(s, new CoachTalk.Task("설정 열어 줘", "❓ 이대로 할까요?", System.currentTimeMillis(), true));
        assertFalse("여쭤본 것의 답일 수 있다", CoachService.justStop("응 알겠어 그만") || CoachService.justStop("오케이 충분해"));
    }
}
