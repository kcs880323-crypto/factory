package app.jarvis.urlapp;

// 음성: 안드로이드의 음성 인식(SpeechRecognizer)과 읽어 주기(TextToSpeech). (--mic 로 만든 앱만 쓴다)
// 앱의 웹 화면(WebView)에는 웹 음성 기능(SpeechRecognition·speechSynthesis)이 없거나 동작하지 않아서, 폰의 것을 대신 쓴다.
// 결과는 {"type": "start|speechstart|speechend|result|error|end|tts-start|tts-end|tts-error", …} 모양으로 알린다.
// 메인 스레드에서만 부른다. 마이크 권한(RECORD_AUDIO)은 MainActivity 가 먼저 받는다.
// 이어폰 통화 마이크(--bt-mic, BtMic): listen(…, bt=true) 이면 블루투스 이어폰을 통화용으로 바꾸고(최대 1.5초 기다림) 듣는다 —
// 끝나면 잠깐(2.5초) 뒤 음악 길로 되돌린다. 이어폰 마이크로 듣는 동안의 읽어 주기는 통화 소리(USAGE_VOICE_COMMUNICATION)로 이어폰에.
// 읽는 크기는 TtsVolume (말하기 볼륨, 기본 70%) — 시스템 볼륨은 건드리지 않는다 (1.33).
// 계속 듣기(사이트의 continuous=true, 1.35): 말 사이 무음 허용 5초·최소 15초를 엔진에 부탁하고(중간 결과를 받는 사이트만),
// 한 문장이 끝나도 같은 인식기로 바로 다시 듣는다 (마이크가 꺼졌다 켜지지 않게 — stop·abort 때만 end).
// 앞말 지키기(1.46 — 찰스님: "안녕 자비스 하고 이어서 말하면 말이 뚝 끊기고 채팅방이 다시 써진다", 사이트가 12-09 부터 대화 듣기를
// continuous=true 로): 이 폰의 인식 엔진은 숨 쉬는 틈에 onResults·오류 없이 중간 글을 처음부터 새로 쓰고, 빈 결과·'말 없음'으로 끝나
// 다시 들을 때 남은 중간 글이 버려졌다. 이제 회차(엔진 한 번)마다 CallAudio.ListenMerge 로 앞 조각을 모아 중간 글·최종 글을
// '앞 조각 + 지금 조각'으로 보내고(쉼은 onRmsChanged 소리 크기로 센다), 결과 없이 다시 들을 때는 남은 글을 최종 결과로 먼저 보낸다.
// 목소리(1.37): 설정 창에서 고른 엔진(폰 기본·삼성 TTS·Google 음성 서비스)으로 읽고, 말마다 고음질 목소리(400+, 여성 톤 우선,
// 인터넷이 없으면 폰 안 목소리 — TtsPick)를 고른다 (설정 창에서 끄면 엔진 기본 목소리). 설정이 바뀌면 다음 읽기부터 새 엔진으로.
// 1.47 (찰스님: "안녕 자비스" 뒤 인사 목소리가 안 나옴·앱에 돌아오면 호출어 무응답): ① 읽기 엔진을 페이지가 열릴 때·앱에 돌아올 때
// 미리 띄운다(warmTts — 첫 인사가 엔진 준비를 기다리다 사이트의 '4초 안에 소리 시작' 감시에 걸려 이후 읽기를 모두 보관해 버리던 것),
// ② 엔진이 뜨기를 기다리던 읽기를 그만둘 때도 사이트에 canceled 를 알린다(예전엔 말없이 버려 사이트가 끝 신호를 못 받았다),
// ③ 마이크가 잠깐 바빠(앱에 막 돌아옴·호출어 듣기가 마이크를 놓는 중) 인식기가 듣기 전에 실패하면 알리지 않고 0.3초 뒤 최대 3번 다시,
// ④ 마이크 권한이 있는데 '권한 없음'으로 실패하면(앱이 뒤에 있던 순간 등) not-allowed 대신 audio-capture 로 알린다
//    (사이트가 not-allowed 를 받으면 호출어 대기를 아예 꺼 버린다).
// 1.48 (PC 요청 20261211-084223-server-20cb — 1.47 통화 모드에서 폰 실시간 인식이 안 옴, 통화 중 '[호출어] 대기 시작'): ① 이어폰 통화
// 모드가 켜져 있으면 듣기를 시작하지도, 계속 듣기를 스스로 다시 켜지도 않는다 (통화 모드의 폰 인식과 같은 구글 엔진을 두고 다툰다 —
// 통화 모드를 이어폰 단추·알림으로 켜면 돌던 호출어 듣기가 계속 다시 켜졌다), ② 앱에 막 돌아와 '하이 자비스'(HotwordService)가
// 아직 마이크를 쥐고 있으면 놓을 때까지 최대 1.5초 기다렸다 시작한다 (마이크를 다투다 audio-capture 로 호출어가 꺼지던 것).

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.media.AudioAttributes;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.provider.Settings;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

final class Voice {
    interface Events {
        void on(JSONObject ev);
    }

    private final Context ctx;
    private final Handler main = new Handler(Looper.getMainLooper());
    static final long BT_LINGER_MS = 2500; // 듣기가 끝난 뒤 이어폰 마이크를 놓기까지 (곧 다시 들으면 끊지 않게)
    private final String btOwner = "voice" + System.identityHashCode(this) + ":";
    private boolean btListen;   // 이번 듣기가 이어폰 마이크를 잡았는지
    private boolean waitingBt;  // 이어폰 마이크가 붙기를 기다리는 중 (아직 음성 인식을 안 켬)
    private int ttsRoute;       // 0 손대지 않음, 1 통화 소리(이어폰 마이크 중), 2 다시 보통 소리

    /** 듣는 동안의 소리 크기(dB) — 대화 창의 구슬이 목소리에 맞춰 움직이게. 사이트 쪽(speech.js)으로는 보내지 않는다. */
    interface Level {
        void on(float rmsDb);
    }

    private Level level;

    void setLevelListener(Level l) {
        level = l;
    }

    // 듣기: 한 번에 하나
    private SpeechRecognizer sr;
    private Object session; // 지금 듣는 회차 (끝난 회차의 늦은 알림은 버린다)
    private Events srEvents;

    // 계속 듣기(continuous, 1.35): 사이트가 continuous=true 로 들으면 말 사이 숨 쉬는 동안 닫히지 않게 무음 허용을 늘리고,
    // 인식기가 한 문장을 끝내도(결과·'말 없음') 앱이 그 자리에서 곧바로 다시 듣는다 — 사이트로 end 를 보내 다시 시작하던 틈
    // (인식기를 새로 만들며 마이크가 꺼졌다 켜짐, 상단 마이크 표시가 깜빡임)을 없앤다. stop()/abort() 를 부르면 그때 끝.
    static final int SILENCE_MS = 5000, POSSIBLY_SILENCE_MS = 4000, MIN_LENGTH_MS = 15000;
    static final int QUIET_MAX = 8, BUSY_MAX = 2;          // 말 없이 다시 들은 횟수·인식기 '바쁨'으로 새로 만든 횟수 한계
    static final int NEXT_FINISH = 0, NEXT_RESTART = 1, NEXT_RECREATE = 2;
    private boolean continuous, stopping;
    private int quiet, busy;
    private boolean srReady;     // 1.47: 이번 인식기가 듣기 시작했나 (onReadyForSpeech)
    private int startTries;      // 1.47: 듣기 전 실패로 다시 만든 횟수 (listen 마다 0)
    static final int START_RETRY_MAX = 3;
    private Intent lastIntent;
    private final CallAudio.ListenMerge heard = new CallAudio.ListenMerge(); // 1.46: 회차마다 앞말 모으기 (메인 스레드)

    // 읽어 주기
    private TextToSpeech tts;
    private int ttsState; // 0 아직, 1 준비됨, -1 쓸 수 없음
    private final ArrayList<Waiting> ttsWaiting = new ArrayList<>();
    private final LinkedHashMap<String, Events> ttsEvents = new LinkedHashMap<>();
    private final HashSet<String> ttsStarted = new HashSet<>();
    private String ttsEngine = "";   // 지금 엔진 ("" = 폰 기본)
    private int ttsGen = -1;         // 이 엔진을 만든 때의 설정 차례 (설정이 바뀌면 다음 읽기에 새로 만든다)
    private static volatile int settingsGen;
    private final HashMap<String, String> voiceCache = new HashMap<>(); // 말|인터넷 → 고른 목소리 이름 ("" = 엔진 기본)

    /** 엔진이 뜨기를 기다리는 읽기 (1.47: 그만두면 사이트에 canceled 를 알리려고 id·알릴 곳을 같이 둔다). */
    private static final class Waiting {
        final String id;
        final Events ev;
        final Runnable go;

        Waiting(String id, Events ev, Runnable go) {
            this.id = id;
            this.ev = ev;
            this.go = go;
        }
    }

    Voice(Context c) {
        ctx = c;
    }

    boolean canListen() {
        try {
            return SpeechRecognizer.isRecognitionAvailable(ctx);
        } catch (RuntimeException e) {
            return false;
        }
    }

    boolean listening() {
        return sr != null || waitingBt;
    }

    // ---------- 듣기 ----------

    /** lang: "ko-KR" 처럼 (비면 폰의 언어). partial: 말하는 중간 결과도 알린다. */
    void listen(String lang, boolean partial, Events ev) {
        listen(lang, partial, false, ev);
    }

    /** bt: 블루투스 이어폰이 있으면 그 마이크로 (--bt-mic 앱만 — 아니면 폰 마이크). "start" 알림의 mic 가 bluetooth|phone. */
    void listen(String lang, boolean partial, boolean bt, Events ev) {
        listen(lang, partial, bt, false, ev);
    }

    /** cont: 계속 듣기 — stop/abort 전까지 한 문장이 끝나도 앱이 바로 다시 듣는다 (end 를 보내지 않고 결과만 이어서). */
    void listen(String lang, boolean partial, boolean bt, boolean cont, Events ev) {
        cancelListening(true);
        continuous = cont;
        stopping = false;
        quiet = 0;
        busy = 0;
        startTries = 0;
        heard.begin();
        if (!canListen()) {
            emit(ev, ev("error").put2("error", "service-not-allowed")
                    .put2("message", "이 폰에 음성 인식 서비스가 없어요 (Google 앱의 음성 인식이 필요해요)"));
            emit(ev, ev("end"));
            return;
        }
        if (callModeOn()) { // 1.48: 마이크는 이어폰 통화 모드 것
            emit(ev, ev("error").put2("error", "audio-capture").put2("message", "call-mode"));
            emit(ev, ev("end"));
            return;
        }
        final Object me = new Object();
        session = me;
        srEvents = ev;
        BtMic m = BtMic.get(ctx);
        if (bt && m.enabled()) {
            btListen = true;
            waitingBt = true;
            m.acquire(btOwner + "listen", onBt -> {
                if (session != me || !waitingBt) return; // 기다리는 사이 그만둠
                waitingBt = false;
                startWhenMicFree(me, lang, partial, onBt, ev, 0);
            });
            return;
        }
        startWhenMicFree(me, lang, partial, m.on(), ev, 0);
    }

    static final long HOTWORD_WAIT_MS = 1500, HOTWORD_POLL_MS = 100;

    /** 1.48: '하이 자비스'(HotwordService)가 아직 마이크를 쥐고 있으면 (앱에 막 돌아옴 — 놓으라는 신호는 이미 갔다) 놓을 때까지 기다린다. */
    private void startWhenMicFree(Object me, String lang, boolean partial, boolean onBt, Events ev, long waited) {
        if (session != me) return;
        if (waited < HOTWORD_WAIT_MS && HotwordService.micOpen()) {
            waitingBt = true; // 듣는 중으로 보이게 (그만두면 cancelListening 이 end 를 알린다)
            main.postDelayed(() -> {
                if (session != me) return;
                waitingBt = false;
                startWhenMicFree(me, lang, partial, onBt, ev, waited + HOTWORD_POLL_MS);
            }, HOTWORD_POLL_MS);
            return;
        }
        startRecognizer(me, lang, partial, onBt, ev);
    }

    /** 1.48: 이어폰 통화 모드가 켜져 있나 (통화 모드가 없는 앱은 늘 false). */
    private static boolean callModeOn() {
        try {
            return CallService.on();
        } catch (Throwable t) { // 시험(JVM)
            return false;
        }
    }

    private void startRecognizer(Object me, String lang, boolean partial, boolean onBt, Events ev) {
        srReady = false;
        try {
            sr = SpeechRecognizer.createSpeechRecognizer(ctx);
        } catch (RuntimeException e) {
            sr = null;
            finishSession(); // 잡았던 이어폰 마이크도 놓는다
            emit(ev, ev("error").put2("error", "service-not-allowed"));
            emit(ev, ev("end"));
            return;
        }
        sr.setRecognitionListener(new RecognitionListener() {
            private boolean mine() {
                return session == me;
            }

            @Override
            public void onReadyForSpeech(Bundle b) {
                if (!mine()) return;
                srReady = true;
                emit(ev, ev("start").put2("mic", onBt ? "bluetooth" : "phone"));
            }

            @Override
            public void onBeginningOfSpeech() {
                if (!mine()) return;
                quiet = 0;
                startTries = 0; // 소리가 실제로 들어왔다 — 다음 '듣기 전 실패'는 다시 3번까지
                emit(ev, ev("speechstart"));
            }

            @Override
            public void onRmsChanged(float v) {
                if (!mine()) return;
                heard.level(v, SystemClock.elapsedRealtime()); // 1.46: 쉼 세기
                Level l = level;
                if (l != null) l.on(v);
            }

            @Override
            public void onBufferReceived(byte[] b) {
            }

            @Override
            public void onEndOfSpeech() {
                if (mine()) emit(ev, ev("speechend"));
            }

            @Override
            public void onError(int code) {
                if (!mine()) return;
                if (!stopping && retryStart(srReady, code, startTries)) { // 1.47: 듣기 전에 마이크가 잠깐 바빴다 — 알리지 않고 다시
                    startTries++;
                    again(me, lang, partial, onBt, ev, true);
                    return;
                }
                int next = next(continuous, stopping, code, quiet, busy);
                String left = heard.pending(); // 1.46: 결과 없이 끝난 회차에 남은 중간 글 — 버리지 않고 최종 결과로 먼저 알린다
                if (!left.isEmpty()) emit(ev, finalText(left));
                if (next == NEXT_RESTART) { // 계속 듣기: 잠깐 말이 없었을 뿐 — 알리지 않고 그 자리에서 다시
                    if (left.isEmpty()) quiet++;
                    else quiet = 0;
                    again(me, lang, partial, onBt, ev, false);
                    return;
                }
                if (next == NEXT_RECREATE) { // 인식기가 바빴음 — 새로 만들어 다시
                    busy++;
                    again(me, lang, partial, onBt, ev, true);
                    return;
                }
                finishSession();
                emit(ev, ev("error").put2("error", errorName(code, micGranted())));
                emit(ev, ev("end"));
            }

            @Override
            public void onResults(Bundle b) {
                if (!mine()) return;
                JSONObject fin = result(b, true);
                fin = withText(fin, heard.end(best(fin))); // 1.46: 이 회차의 앞 조각 + 마지막 글 (마지막 글이 비면 마지막 중간 글)
                if (continuous && !stopping) { // 계속 듣기: 이 문장 결과만 알리고 바로 다시 (end 없음)
                    JSONObject r = fin;
                    if (hasText(r)) quiet = 0;
                    busy = 0;
                    emit(ev, r);
                    again(me, lang, partial, onBt, ev, false);
                    return;
                }
                finishSession();
                emit(ev, fin);
                emit(ev, ev("end"));
            }

            @Override
            public void onPartialResults(Bundle b) {
                if (!mine()) return;
                JSONObject r = result(b, false);
                emit(ev, withText(r, heard.partial(best(r), SystemClock.elapsedRealtime()))); // 1.46: 앞 조각 + 지금 조각
            }

            @Override
            public void onEvent(int type, Bundle b) {
            }
        });
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, partial)
                .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, ctx.getPackageName());
        String l = lang == null ? "" : lang.trim();
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, l.isEmpty() ? Locale.getDefault().toLanguageTag() : l);
        if (longSilence(continuous, partial)) { // 말 사이 숨 쉬는 동안 닫히지 않게 (엔진에 따라 무시될 수 있다 — 그래도 '바로 다시 듣기'가 막는다)
            i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, SILENCE_MS)
                    .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, POSSIBLY_SILENCE_MS)
                    .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, MIN_LENGTH_MS);
        }
        lastIntent = i;
        try {
            sr.startListening(i);
        } catch (RuntimeException e) {
            finishSession();
            emit(ev, ev("error").put2("error", "audio-capture"));
            emit(ev, ev("end"));
        }
    }

    /** 무음 허용을 늘릴지: 계속 듣기이고 중간 결과를 받는 사이트일 때만 (사이트가 중간 결과로 말끝을 정하고 abort 한다).
     *  중간 결과 없이 최종 결과만 기다리는 사이트(호출어 등)는 늘리면 최종 결과가 그만큼 늦으므로 그대로 — 그래도 바로 다시 듣는다. */
    static boolean longSilence(boolean cont, boolean partial) {
        return cont && partial;
    }

    /** 계속 듣기에서 다음에 할 일 (순수 함수 — PC 에서 시험): 끝(알리고 end) / 그 자리에서 다시 / 인식기를 새로 만들어 다시. */
    static int next(boolean cont, boolean stopping, int code, int quiet, int busy) {
        if (!cont || stopping) return NEXT_FINISH;
        if ((code == SpeechRecognizer.ERROR_NO_MATCH || code == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) && quiet < QUIET_MAX) return NEXT_RESTART;
        if ((code == SpeechRecognizer.ERROR_RECOGNIZER_BUSY || code == SpeechRecognizer.ERROR_CLIENT) && busy < BUSY_MAX) return NEXT_RECREATE;
        return NEXT_FINISH;
    }

    private static boolean hasText(JSONObject r) {
        JSONArray a = r.optJSONArray("alts");
        for (int k = 0; a != null && k < a.length(); k++) {
            JSONObject x = a.optJSONObject(k);
            if (x != null && !x.optString("t", "").trim().isEmpty()) return true;
        }
        return false;
    }

    /** 같은 회차로 다시 듣는다 (메인 스레드 다음 차례에). fresh 면 인식기를 새로 만든다 (바쁨·오류 뒤). 이어폰 마이크는 그대로 둔다. */
    private void again(Object me, String lang, boolean partial, boolean onBt, Events ev, boolean fresh) {
        main.postDelayed(() -> {
            if (session != me) return;
            if (stopping) { // 다시 듣기 전 틈에 stop() — 들은 것은 이미 알렸으니 끝만
                finishSession();
                emit(ev, ev("end"));
                return;
            }
            if (callModeOn()) { // 1.48: 그 사이 이어폰 통화 모드가 켜졌다 — 다시 켜지 않는다 (통화 모드의 폰 인식과 다툰다)
                finishSession();
                emit(ev, ev("error").put2("error", "audio-capture").put2("message", "call-mode"));
                emit(ev, ev("end"));
                return;
            }
            srReady = false; // 1.47: 다시 듣기 전 실패도 '듣기 전 실패'로 (마이크가 잠깐 바쁨)
            if (!fresh && sr != null && lastIntent != null) {
                try {
                    sr.startListening(lastIntent);
                    return;
                } catch (RuntimeException ignored) {
                    // 아래에서 새로 만든다
                }
            }
            if (sr != null) {
                try {
                    sr.cancel();
                    sr.destroy();
                } catch (RuntimeException ignored) {
                    // 이미 끝남
                }
                sr = null;
            }
            startRecognizer(me, lang, partial, onBt, ev);
        }, fresh ? 300 : 0);
    }

    /** 말을 다 했다고 보고 결과를 받는다 (결과 뒤에 end). 이어폰 마이크를 기다리는 중이면 들은 것 없이 끝. */
    void stopListening() {
        stopping = true; // 계속 듣기라도 이번 결과를 마지막으로
        if (sr != null) sr.stopListening();
        else if (waitingBt) cancelListening(true);
    }

    /** 듣기를 그만둔다. notify 면 듣던 쪽에 end 를 알린다. */
    void cancelListening(boolean notify) {
        Events ev = srEvents;
        boolean was = sr != null || waitingBt;
        finishSession();
        if (notify && was && ev != null) emit(ev, ev("end"));
    }

    private void finishSession() {
        session = null;
        srEvents = null;
        waitingBt = false;
        continuous = false;
        lastIntent = null;
        if (btListen) {
            btListen = false;
            BtMic.get(ctx).release(btOwner + "listen", BT_LINGER_MS);
        }
        if (sr != null) {
            try {
                sr.cancel();
                sr.destroy();
            } catch (RuntimeException ignored) {
                // 이미 끝남
            }
            sr = null;
        }
    }

    private static JSONObject result(Bundle b, boolean isFinal) {
        JSONArray alts = new JSONArray();
        ArrayList<String> texts = b == null ? null : b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        float[] scores = b == null ? null : b.getFloatArray(SpeechRecognizer.CONFIDENCE_SCORES);
        for (int i = 0; texts != null && i < texts.size(); i++) {
            JSONObject a = new JSONObject();
            try {
                a.put("t", texts.get(i) == null ? "" : texts.get(i));
                if (scores != null && i < scores.length && scores[i] >= 0) a.put("c", (double) scores[i]);
            } catch (Exception ignored) {
                // 값이 이상하면 뺀다
            }
            alts.put(a);
        }
        return ev("result").put2("final", isFinal).put2("alts", alts);
    }

    /** 결과의 첫 글 (없으면 ""). */
    static String best(JSONObject r) {
        JSONArray a = r == null ? null : r.optJSONArray("alts");
        JSONObject x = a == null ? null : a.optJSONObject(0);
        return x == null ? "" : x.optString("t", "").trim();
    }

    /**
     * 1.46: 결과의 글을 text 로 (앞 조각을 모은 글). 같거나 text 가 비면 그대로, 다르면 그 글 하나만 (다른 후보는 앞 조각이 없어 뺀다 —
     * 확신도는 첫 후보 것).
     */
    static JSONObject withText(JSONObject r, String text) {
        String t = text == null ? "" : text.trim();
        if (r == null || t.isEmpty() || t.equals(best(r))) return r;
        JSONArray a = r.optJSONArray("alts");
        JSONObject first = a == null ? null : a.optJSONObject(0);
        JSONObject alt = new JSONObject();
        try {
            alt.put("t", t);
            if (first != null && first.has("c")) alt.put("c", first.optDouble("c"));
            r.put("alts", new JSONArray().put(alt));
        } catch (Exception ignored) {
            // 우리가 만든 값뿐
        }
        return r;
    }

    /** 1.46: 결과 없이 끝난 회차에 남은 글을 최종 결과로. */
    static JSONObject finalText(String text) {
        JSONObject alt = new JSONObject();
        try {
            alt.put("t", text);
        } catch (Exception ignored) {
            // 우리가 만든 값뿐
        }
        return ev("result").put2("final", true).put2("alts", new JSONArray().put(alt));
    }

    /** 1.47: 마이크 권한이 있는데 '권한 없음'이면 잠깐 막힌 것(앱이 뒤에 있던 순간 등) — audio-capture 로 (사이트가 호출어를 아예 끄지 않게). */
    static String errorName(int code, boolean micGranted) {
        if (code == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS && micGranted) return "audio-capture";
        return errorName(code);
    }

    /**
     * 1.47: 인식기가 듣기 시작하기 전(onReadyForSpeech 전)에 마이크가 잠깐 바빠 실패했으면 알리지 않고 다시 만든다 (최대 3번).
     * 앱에 막 돌아왔을 때 호출어 듣기(하이 자비스)가 마이크를 놓는 중이거나, 앞 인식기가 아직 정리되는 중일 때.
     */
    static boolean retryStart(boolean ready, int code, int tries) {
        if (ready || tries >= START_RETRY_MAX) return false;
        return code == SpeechRecognizer.ERROR_AUDIO || code == SpeechRecognizer.ERROR_RECOGNIZER_BUSY
                || code == SpeechRecognizer.ERROR_CLIENT || code == 11; // 11 = ERROR_SERVER_DISCONNECTED (안드로이드 11+)
    }

    private boolean micGranted() {
        try {
            return ctx.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
        } catch (RuntimeException e) {
            return false;
        }
    }

    static String errorName(int code) {
        switch (code) {
            case SpeechRecognizer.ERROR_SPEECH_TIMEOUT:
            case SpeechRecognizer.ERROR_NO_MATCH:
                return "no-speech";
            case SpeechRecognizer.ERROR_AUDIO:
                return "audio-capture";
            case SpeechRecognizer.ERROR_NETWORK:
            case SpeechRecognizer.ERROR_NETWORK_TIMEOUT:
            case SpeechRecognizer.ERROR_SERVER:
                return "network";
            case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS:
                return "not-allowed";
            case 12: // ERROR_LANGUAGE_NOT_SUPPORTED (안드로이드 12+)
            case 13: // ERROR_LANGUAGE_UNAVAILABLE
                return "language-not-supported";
            default: // ERROR_CLIENT, ERROR_RECOGNIZER_BUSY …
                return "aborted";
        }
    }

    // ---------- 이어폰 마이크 (--bt-mic) ----------

    /** 연속 대화 내내 이어폰 마이크를 잡아 둔다 (듣기·생각·말하기 사이에 끊었다 붙였다 하지 않게). false 면 바로 놓는다. */
    void btHold(boolean on) {
        BtMic m = BtMic.get(ctx);
        if (on) {
            if (m.enabled() && !m.holding(btOwner + "hold")) m.acquire(btOwner + "hold", null);
        } else {
            m.release(btOwner + "hold", 0);
        }
    }

    /** 이 음성(Voice)이 잡은 이어폰 마이크를 모두 바로 놓는다 (화면이 뒤로 갈 때). */
    void btRelease() {
        BtMic.get(ctx).releaseOwner(btOwner);
    }

    /** 이어폰 마이크로 듣는 중이면 읽어 주기도 통화 소리로 (이어폰에서 전화처럼), 아니면 보통 소리로 되돌린다. */
    private void routeTts() {
        if (tts == null) return;
        boolean comm = BtMic.get(ctx).on();
        try {
            if (comm && ttsRoute != 1) {
                tts.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build());
                ttsRoute = 1;
            } else if (!comm && ttsRoute == 1) {
                tts.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build());
                ttsRoute = 2;
            }
        } catch (RuntimeException ignored) {
            // 소리 설정을 못 바꿈 — 그대로 읽는다
        }
    }

    // ---------- 읽어 주기 ----------

    void speak(String id, String text, String lang, float rate, float pitch, Events ev) {
        if ((tts != null || ttsState < 0) && ttsGen != settingsGen && ttsEvents.isEmpty() && ttsWaiting.isEmpty()) {
            shutdownTts(); // 설정 창에서 엔진·목소리를 바꿨다 — 읽는 중이 아닐 때 새로 만든다 (못 썼던 엔진도 다시 시도)
        }
        if (ttsState < 0) {
            emit(ev, ev("tts-error").put2("id", id).put2("error", "synthesis-unavailable"));
            return;
        }
        Runnable go = () -> doSpeak(id, text, lang, rate, pitch, ev);
        if (ttsState == 1) {
            go.run();
            return;
        }
        ttsWaiting.add(new Waiting(id, ev, go));
        if (tts != null) return; // 준비 중
        initTts(engineSetting(ctx));
    }

    /**
     * 1.47: 읽기 엔진을 미리 띄운다 (페이지가 열릴 때·앱에 돌아올 때). 첫 인사가 엔진 준비(삼성·구글 엔진 연결, 1~3초)를 기다리다
     * 사이트의 '4초 안에 소리 시작' 감시에 걸리지 않게. 이미 떴거나 뜨는 중이면 그대로, 설정 창에서 엔진을 바꿨으면 새로.
     */
    void warmTts() {
        if ((tts != null || ttsState < 0) && ttsGen != settingsGen && ttsEvents.isEmpty() && ttsWaiting.isEmpty()) shutdownTts();
        if (tts == null && ttsState == 0) initTts(engineSetting(ctx));
    }

    /** 엔진을 만든다. 고른 엔진이 안 뜨면(지워짐 등) 폰 기본 엔진으로 한 번 더. */
    private void initTts(String engine) {
        ttsEngine = engine == null ? "" : engine;
        ttsGen = settingsGen;
        voiceCache.clear();
        final String eng = ttsEngine;
        final TextToSpeech[] me = new TextToSpeech[1];
        TextToSpeech.OnInitListener l = status -> main.post(() -> {
            if (tts == null || tts != me[0]) return; // 그 사이 닫힘·새로 만듦
            if (status != TextToSpeech.SUCCESS && !eng.isEmpty()) {
                try {
                    tts.shutdown();
                } catch (RuntimeException ignored) {
                    // 이미 꺼짐
                }
                tts = null;
                initTts("");
                return;
            }
            ttsState = status == TextToSpeech.SUCCESS ? 1 : -1;
            if (ttsState == 1) tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                @Override
                public void onStart(String uid) {
                    main.post(() -> {
                        Events e = ttsEvents.get(uid);
                        if (e == null) return;
                        ttsStarted.add(uid);
                        emit(e, ev("tts-start").put2("id", uid));
                    });
                }

                @Override
                public void onDone(String uid) {
                    main.post(() -> ttsFinished(uid, null));
                }

                @Override
                @SuppressWarnings("deprecation") // onError(String): 안드로이드 5 이전부터의 것 (반드시 구현)
                public void onError(String uid) {
                    main.post(() -> ttsFinished(uid, "synthesis-failed"));
                }

                @Override
                public void onError(String uid, int code) {
                    main.post(() -> ttsFinished(uid, "synthesis-failed"));
                }

                @Override
                public void onStop(String uid, boolean interrupted) {
                    main.post(() -> ttsFinished(uid, interrupted ? "interrupted" : "canceled"));
                }
            });
            ArrayList<Waiting> waiting = new ArrayList<>(ttsWaiting);
            ttsWaiting.clear();
            for (Waiting w : waiting) w.go.run();
        });
        try {
            tts = eng.isEmpty() ? new TextToSpeech(ctx, l) : new TextToSpeech(ctx, l, eng);
            me[0] = tts;
        } catch (RuntimeException e) {
            tts = null;
            if (!eng.isEmpty()) {
                initTts("");
                return;
            }
            ttsState = -1;
            ArrayList<Waiting> waiting = new ArrayList<>(ttsWaiting);
            ttsWaiting.clear();
            for (Waiting w : waiting) w.go.run(); // 모두 synthesis-unavailable 로
        }
    }

    private void shutdownTts() {
        if (tts != null) {
            try {
                tts.shutdown();
            } catch (RuntimeException ignored) {
                // 이미 꺼짐
            }
        }
        tts = null;
        ttsState = 0;
        ttsRoute = 0;
        voiceCache.clear();
    }

    private void doSpeak(String id, String text, String lang, float rate, float pitch, Events ev) {
        if (ttsState < 0 || tts == null) {
            emit(ev, ev("tts-error").put2("id", id).put2("error", "synthesis-unavailable"));
            return;
        }
        String l = lang == null ? "" : lang.trim();
        Locale loc = l.isEmpty() ? Locale.getDefault() : Locale.forLanguageTag(l);
        if (tts.setLanguage(loc) < 0) {
            tts.setLanguage(Locale.getDefault());
            loc = Locale.getDefault();
        }
        pickVoice(loc); // 1.37: 고음질·여성 톤 목소리 (setLanguage 가 엔진 기본 목소리로 되돌리므로 말마다)
        tts.setSpeechRate(clamp(rate, 0.1f, 4f));
        tts.setPitch(clamp(pitch, 0.1f, 2f));
        String say = text == null ? "" : text;
        int max = TextToSpeech.getMaxSpeechInputLength();
        if (say.length() > max) say = say.substring(0, max);
        ttsEvents.put(id, ev);
        routeTts();
        // 소리 크기: 시스템 볼륨은 그대로 두고 엔진에 '이만큼'만 (TtsVolume — 기본 70%, 통화 소리이고 통화 음량이 크면 더 작게)
        Bundle params = new Bundle();
        params.putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, volume());
        if (tts.speak(say, TextToSpeech.QUEUE_ADD, params, id) != TextToSpeech.SUCCESS) {
            ttsFinished(id, "synthesis-failed");
        }
    }

    /** 지금 읽을 크기 (0.07~1.0): 저장한 말하기 볼륨 × 통화 소리 귀 보호. */
    float volume() {
        boolean comm = ttsRoute == 1;
        return TtsVolume.gain(TtsVolume.get(ctx), comm, comm ? TtsVolume.callRatio(ctx) : 0f);
    }

    private void ttsFinished(String id, String error) {
        Events e = ttsEvents.remove(id);
        boolean started = ttsStarted.remove(id);
        if (e == null) return;
        if (error == null) emit(e, ev("tts-end").put2("id", id));
        else emit(e, ev("tts-error").put2("id", id).put2("error", started && "canceled".equals(error) ? "interrupted" : error));
    }

    boolean speaking() {
        return !ttsEvents.isEmpty();
    }

    /** 읽던 것과 기다리던 것을 모두 멈춘다 (읽던 것은 interrupted, 기다리던 것은 canceled — 엔진이 뜨기를 기다리던 것도 1.47 부터 알린다). */
    void stopSpeaking() {
        ArrayList<Waiting> waiting = new ArrayList<>(ttsWaiting);
        ttsWaiting.clear();
        if (tts != null && ttsState == 1) tts.stop();
        ArrayList<Map.Entry<String, Events>> left = new ArrayList<>(ttsEvents.entrySet());
        ttsEvents.clear();
        for (Map.Entry<String, Events> x : left) {
            boolean started = ttsStarted.remove(x.getKey());
            emit(x.getValue(), ev("tts-error").put2("id", x.getKey()).put2("error", started ? "interrupted" : "canceled"));
        }
        for (Waiting w : waiting) emit(w.ev, ev("tts-error").put2("id", w.id).put2("error", "canceled"));
    }

    void destroy() {
        cancelListening(false);
        stopSpeaking();
        btRelease();
        shutdownTts();
    }

    // ---------- 목소리 고르기 (1.37) ----------

    /** 설정 창에서 고른 엔진 ("" = 폰 기본). */
    static String engineSetting(Context c) {
        try {
            return prefs(c).getString(TtsPick.KEY_ENGINE, "");
        } catch (RuntimeException e) {
            return "";
        }
    }

    /** 고음질 목소리 자동 고르기 (기본 켬). */
    static boolean hqSetting(Context c) {
        try {
            return prefs(c).getBoolean(TtsPick.KEY_HQ, true);
        } catch (RuntimeException e) {
            return true;
        }
    }

    static void setEngine(Context c, String pkg) {
        prefs(c).edit().putString(TtsPick.KEY_ENGINE, pkg == null ? "" : pkg).apply();
        settingsGen++;
    }

    static void setHq(Context c, boolean on) {
        prefs(c).edit().putBoolean(TtsPick.KEY_HQ, on).apply();
        settingsGen++;
    }

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(TtsPick.PREFS, Context.MODE_PRIVATE);
    }

    /** 이 폰에 깔린 읽어 주기 엔진들 {꾸러미, 이름} (삼성 → 구글 → 그 밖). */
    static List<String[]> engines(Context c) {
        List<String[]> out = new ArrayList<>();
        try {
            PackageManager pm = c.getPackageManager();
            for (ResolveInfo ri : pm.queryIntentServices(new Intent(TextToSpeech.Engine.INTENT_ACTION_TTS_SERVICE), 0)) {
                if (ri.serviceInfo == null) continue;
                CharSequence l = ri.loadLabel(pm);
                out.add(new String[] {ri.serviceInfo.packageName, l == null ? "" : l.toString()});
            }
        } catch (RuntimeException ignored) {
            // 목록을 못 읽음 — 폰 기본만
        }
        return TtsPick.order(out);
    }

    /** 폰의 '글자 읽어주기(TTS) 설정' 화면을 연다 (안 되면 접근성 설정). 열었으면 true. */
    static boolean openTtsSettings(Context c) {
        Intent[] tries = {new Intent("com.android.settings.TTS_SETTINGS"), new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)};
        for (Intent i : tries) {
            if (!(c instanceof android.app.Activity)) i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try {
                c.startActivity(i);
                return true;
            } catch (RuntimeException ignored) {
                // 이 폰에 그 화면이 없음 — 다음 것
            }
        }
        return false;
    }

    /** 고음질 목소리를 골라 쓴다 (설정이 켜져 있을 때). 고를 것이 없으면 엔진 기본 그대로. */
    private void pickVoice(Locale loc) {
        if (tts == null || !hqSetting(ctx)) return;
        boolean online = online();
        String want = loc.toLanguageTag();
        String key = want + "|" + online;
        String name = voiceCache.get(key);
        try {
            java.util.Set<android.speech.tts.Voice> all = null;
            if (name == null) {
                all = tts.getVoices();
                List<TtsPick.Cand> cands = new ArrayList<>();
                if (all != null) {
                    for (android.speech.tts.Voice v : all) {
                        if (v == null || v.getLocale() == null) continue;
                        java.util.Set<String> f = v.getFeatures();
                        boolean missing = f != null && f.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED);
                        cands.add(new TtsPick.Cand(v.getName(), v.getLocale().toLanguageTag(), v.getQuality(),
                                v.isNetworkConnectionRequired(), missing));
                    }
                }
                TtsPick.Cand best = TtsPick.best(cands, want, online);
                name = best == null ? "" : best.name;
                voiceCache.put(key, name);
            }
            if (name.isEmpty()) return;
            android.speech.tts.Voice cur = tts.getVoice();
            if (cur != null && name.equals(cur.getName())) return;
            if (all == null) all = tts.getVoices();
            if (all == null) return;
            for (android.speech.tts.Voice v : all) {
                if (v != null && name.equals(v.getName())) {
                    tts.setVoice(v);
                    return;
                }
            }
        } catch (RuntimeException ignored) {
            // 엔진이 목소리 목록을 못 줌 — 기본 목소리로 읽는다
        }
    }

    private boolean online() {
        try {
            ConnectivityManager cm = (ConnectivityManager) ctx.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return true;
            Network n = cm.getActiveNetwork();
            NetworkCapabilities nc = n == null ? null : cm.getNetworkCapabilities(n);
            return nc != null && nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
        } catch (RuntimeException e) {
            return true; // 모르면 있다고 보고 (엔진이 알아서 폰 안 목소리로 돌아간다)
        }
    }

    /** 지금 읽는 엔진·목소리 (설정 창): "삼성 TTS · ko-KR-SMTf00 (고음질)". 엔진이 아직 안 떴으면 "". */
    String voiceInfo() {
        if (tts == null || ttsState != 1) return "";
        try {
            String pkg = ttsEngine.isEmpty() ? tts.getDefaultEngine() : ttsEngine;
            String label = "";
            for (String[] e : engines(ctx)) if (e[0].equals(pkg)) label = e[1];
            android.speech.tts.Voice v = tts.getVoice();
            String eng = TtsPick.engineName(pkg, label);
            if (v == null) return eng;
            return eng + " · " + v.getName() + " (" + TtsPick.qualityText(v.getQuality())
                    + (v.isNetworkConnectionRequired() ? ", 인터넷" : "") + ")";
        } catch (RuntimeException e) {
            return "";
        }
    }

    // ---------- 도우미 ----------

    private static float clamp(float v, float lo, float hi) {
        return Float.isNaN(v) ? 1f : Math.max(lo, Math.min(hi, v));
    }

    private static void emit(Events e, JSONObject o) {
        if (e != null) e.on(o);
    }

    /** put 이 예외를 던지지 않는 JSONObject (값은 우리가 만든 것뿐). */
    static final class Ev extends JSONObject {
        Ev put2(String k, Object v) {
            try {
                put(k, v);
            } catch (Exception ignored) {
                // 숫자가 NaN 같은 경우만
            }
            return this;
        }
    }

    static Ev ev(String type) {
        return new Ev().put2("type", type);
    }
}
