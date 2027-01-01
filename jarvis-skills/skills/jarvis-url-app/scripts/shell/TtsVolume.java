package app.jarvis.urlapp;

// 자비스 말하기 볼륨 (--mic 앱, 2026-12-09 자비스 1.33): 읽어 주기(TextToSpeech)의 소리 크기를 앱이 따로 정한다.
//   · 시스템 볼륨(미디어·통화)은 절대 바꾸지 않는다 — 읽어 줄 때 엔진에 '이만큼 작게'(KEY_PARAM_VOLUME)만 건넨다.
//   · 기본 70% (10~100%), 이 기기에 저장. 블루투스 설정 창의 슬라이더와 사이트의 window.urlappTtsVolume(0.1~1.0) 이 같은 값을 쓴다.
//   · 이어폰 통화 소리(USAGE_VOICE_COMMUNICATION)로 읽을 때 폰의 통화 음량이 80% 이상이면 귀가 아프지 않게 한 번 더 줄인다(×0.7).
//     삼성 폰 + 버즈는 통화 음량이 높게 잡혀 있는 경우가 많다 (1.32 '말할 때 볼륨이 최고로' 신고).
// 순수 계산은 PC(JVM)에서 시험한다 (test/CallTests.java).

import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioManager;

final class TtsVolume {
    static final float DEFAULT = 0.70f, MIN = 0.10f, MAX = 1.0f;
    static final float LOUD_RATIO = 0.8f, LOUD_CUT = 0.7f;
    private static final String PREFS = "urlapp_voice", KEY = "tts_volume";

    private TtsVolume() {
    }

    /** 받은 값을 저장할 볼륨으로: 0.1~1.0 (1 넘고 100 이하면 퍼센트로 본다). 쓸 수 없는 값이면 -1. */
    static float parse(double v) {
        if (Double.isNaN(v) || Double.isInfinite(v) || v <= 0) return -1f;
        if (v > 1.0 && v <= 100.0) v = v / 100.0;
        else if (v > 100.0) return -1f;
        double c = Math.max(MIN, Math.min(MAX, v));
        return Math.round(c * 100.0) / 100f;
    }

    /** 실제로 엔진에 줄 크기: 저장한 볼륨 × (통화 소리이고 통화 음량이 크면 0.7). */
    static float gain(float user, boolean comm, float callRatio) {
        float u = Float.isNaN(user) || user <= 0 ? DEFAULT : Math.max(MIN, Math.min(MAX, user));
        if (comm && loud(callRatio)) u *= LOUD_CUT;
        return Math.round(u * 100f) / 100f;
    }

    /** 통화 음량이 '크다'(80% 이상)인지. */
    static boolean loud(float callRatio) {
        return !Float.isNaN(callRatio) && callRatio >= LOUD_RATIO;
    }

    static int percent(float v) {
        return Math.round(v * 100f);
    }

    // ---------- 이 기기에 저장 ----------

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static float get(Context c) {
        float v = prefs(c).getFloat(KEY, DEFAULT);
        return v < MIN || v > MAX ? DEFAULT : v;
    }

    /** 저장하고 저장된 값을 돌려준다 (쓸 수 없는 값이면 지금 값 그대로). */
    static float set(Context c, double v) {
        float p = parse(v);
        if (p < 0) return get(c);
        prefs(c).edit().putFloat(KEY, p).apply();
        return p;
    }

    /** 폰 옆 볼륨 버튼이 지금 자비스 목소리가 나가는 길을 조절하게: 이어폰 통화 소리로 읽는 중이면 통화 음량, 아니면 기본. */
    static void keys(android.app.Activity a) {
        try {
            a.setVolumeControlStream(BtMic.get(a).on() ? AudioManager.STREAM_VOICE_CALL : AudioManager.USE_DEFAULT_STREAM_TYPE);
        } catch (RuntimeException ignored) {
            // 화면이 닫히는 중
        }
    }

    /** 폰의 통화 음량 비율 (0~1, 모르면 0). */
    static float callRatio(Context c) {
        try {
            AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
            if (am == null) return 0f;
            int max = am.getStreamMaxVolume(AudioManager.STREAM_VOICE_CALL);
            return max <= 0 ? 0f : (float) am.getStreamVolume(AudioManager.STREAM_VOICE_CALL) / max;
        } catch (RuntimeException e) {
            return 0f;
        }
    }
}
