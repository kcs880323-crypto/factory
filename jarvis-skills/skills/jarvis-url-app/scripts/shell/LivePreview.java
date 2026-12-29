package app.jarvis.urlapp;

// 말하는 중 실시간 글자 — 폰 안 인식 (1.40, 찰스님: "글자가 말보다 늦게 오는 걸 1초 미만으로").
//  - 이어폰 통화 모드(CallService)가 직접 녹음한 이어폰 소리를 안드로이드 13+ 의 기기 안 음성 인식
//    (SpeechRecognizer.createOnDeviceSpeechRecognizer — 삼성·구글 중 폰에 정해진 것)에 파이프로 넣어 준다
//    (RecognizerIntent.EXTRA_AUDIO_SOURCE, 16kHz 모노 16비트). 인터넷을 거치지 않아 중간 글자가 말과 거의 같이 나온다.
//  - 말 하나마다 파이프 하나: 말이 시작되면 그때까지의 녹음(말 앞 0.3초 포함)부터 넣고, 말이 끝나면 파이프를 닫는다(끝 = EOF).
//    녹음 스레드는 큐에 넣기만 한다 (엔진이 안 읽어도 녹음이 밀리지 않게 — 넘치면 버리고 '안 읽음'으로 본다).
//  - 최종 글은 예전처럼 PC 의 /api/stt — 이것은 미리보기일 뿐이다. 1.42 부터는 이 엔진의 마지막 글이 3글자 이상이면 그 글을
//    그대로 자비스에 보낸다 (PC 요청 — onResults·오류 때 Sink.done 으로 알린다).
//  - 안 되면(안드로이드 13 미만·기기 안 인식 없음·한국어 데이터 없음·엔진 오류·소리를 안 읽음·글이 안 나옴·엔진이 마이크를 따로 잡아
//    이 앱 녹음이 막힘) 그 통화 동안 PC 중간 인식(1.39, /api/stt/partial)으로 돌아간다.
//  - SpeechRecognizer 는 메인 스레드에서만. feed 는 녹음 스레드에서.
//  - 1.41 시작 점검 (1.40 실사용: 실시간 글자는 맞는데 PC 최종 글이 깨짐 '…�T�…'): 소리 넣기(EXTRA_AUDIO_SOURCE)를 지원하지 않는
//    엔진은 문서대로 마이크를 따로 열고, 그러면 이 앱의 이어폰 녹음이 흔들려 최종 인식이 망가진다. 그래서 통화 시작 때 파이프를 작게(4KB)
//    만들고 아주 작은 잡음 1초를 넣어 엔진이 정말 읽는지(파이프 크기보다 0.3초 넘게 들어가는지)와, 그 사이 녹음 수가 늘지 않는지
//    (AudioManager.getActiveRecordingConfigurations — 우리 녹음이 켜고 꺼질 때는 기준을 새로 잡음)를 본 뒤에야 쓴다 (그 전엔 PC).
//    말마다 엔진을 켤 때도 1초·2.5초 뒤 녹음 수를 다시 본다. 늘었으면 mic-taken, 못 읽으면 not-reading → 일주일 동안 PC.
//  - 1.43 (PC 요청 — 찰스님 "말하는 중간에 끊어 버린다"): 통화 모드가 말 끝을 3초로 늘려 쉬었다 이어 말해도 한 말(파이프 하나)이 된다.
//    엔진이 숨 쉬는 틈에 글을 확정(onResults)하거나 조용해서 멈춰도(말 없음 오류) 파이프가 아직 열려 있으면 끝으로 보지 않고, 그 글을
//    모아 두고(merged) 새 파이프로 바꿔(Pipe.swap — 최근 2초 중 마지막 쉼부터 먼저 넣음) 엔진을 다시 켠다 (한 말에 15번까지).
//    중간 글자·마지막 글(Sink.done)은 모은 조각 + 지금 조각을 이어 붙인 글이고 pieces = 조각 수.
//  - 1.44 (1.43 실사용 17:35 — 세 조각을 쉬어 가며 말했는데 마지막 조각만 감): 이 폰 엔진은 숨 쉬는 틈에 onResults·오류 없이 중간 글만
//    처음부터 새로 쓴다. 통로가 쉼(0.4초 넘게 조용했다 다시 말함)을 세고, 쉼 뒤 중간 글이 앞 글을 잇지 않고 새로 시작하면 앞 글을 먼저
//    모은다 (CallAudio.Merge — 시험할 수 있게 거기 둠). onResults 가 빈 글이어도 마지막 중간 글을 모은다. 조각별 글자 수(lengths) 도 알린다.

import android.content.Context;
import android.content.Intent;
import android.media.AudioFormat;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.speech.RecognitionListener;
import android.speech.RecognitionSupport;
import android.speech.RecognitionSupportCallback;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;

import java.io.OutputStream;
import java.util.ArrayList;
import java.util.concurrent.ArrayBlockingQueue;

final class LivePreview {
    interface Sink {
        /** 메인: 말 id 의 중간 글자 (1.43: 엔진이 앞서 확정한 조각들 + 지금 조각, pieces = 그 조각 수, 1.44: lengths = 조각별 글자 수 "12,18"). */
        void text(int id, String text, int pieces, String lengths);

        /** 메인: 이 통화 동안 폰 인식을 못 쓴다 (why = 짧은 이유 코드). */
        void failed(String why);

        /** 메인 (1.42): 말 id 의 인식이 끝났다 — text 는 마지막 글(없으면 ""). 자비스로 보낼 글을 고를 때 기다린다.
         *  1.43: 말 하나 안에서 엔진을 여러 번 다시 켰으면 그 조각 글을 모두 이어 붙인 글 (pieces = 조각 수). */
        void done(int id, String text, int pieces, String lengths);
    }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final byte[] END = new byte[0];
    static final int QUEUE_FRAMES = 400;        // 20ms 조각 400개 = 8초 (엔진이 안 읽으면 넘친다)
    static final long CHECK_WAIT_MS = 3000;     // 한국어 지원 확인을 이만큼 기다리고 안 오면 그냥 해 본다

    private final Context ctx;
    private final Sink sink;
    private SpeechRecognizer sr;                 // 메인
    private volatile boolean ready, dead;
    private Pipe pipe;                           // 메인이 시작한 지금 말의 통로
    private int cur = -1;
    private long curStart;
    private boolean curGot, cancelling;
    // 1.43 지금 말의 조각 (메인): 엔진이 숨 쉬는 틈에 확정한 글을 모아 두고 엔진을 다시 켠다
    private final CallAudio.Merge merge = new CallAudio.Merge(); // 1.44: 앞말을 지키는 글 모으기
    private int restarts;
    boolean quick;                               // 1.70 이 앱이 켜진 뒤 한 번 점검을 통과했으면 다시 점검하지 않는다 (코치)
    private static volatile boolean proven;
    int maxRestarts = CallAudio.PREVIEW_MAX_RESTARTS; // 1.70 코치의 말로 끊기는 조용한 동안에도 계속 듣는다
    private boolean listeningNow, doneSent;
    private long restartAt;
    private int texts, soft, silent;
    private boolean probeStarted, probing;
    private final int[] errs = new int[16];   // 1.48: 이번 통화에서 받은 오류 수 (SpeechRecognizer.ERROR_* 번호별)
    /** 1.48: 이번 통화 폰 인식 오류 수 "busy8x2,no-match7x1" (상태 previewErrs) · 마지막으로 그만둔 때의 진단 (previewNote 의 []). */
    static volatile String liveErrs = "", lastDetail = "";

    /** 우리 녹음(CallService)이 켜지거나 꺼질 때마다 오른다 — 그 사이의 녹음 수 변화는 엔진 탓으로 보지 않는다. */
    static volatile int ownGen;

    static void ownChanged() {
        ownGen++;
    }

    /** 지금 폰 전체의 녹음 수 (다른 앱 것은 익명으로 세어진다). 모르면 -1. */
    static int recordings(Context c) {
        try {
            android.media.AudioManager am = c.getSystemService(android.media.AudioManager.class);
            return am == null ? -1 : am.getActiveRecordingConfigurations().size();
        } catch (RuntimeException e) {
            return -1;
        }
    }

    /** 이 폰에서 해 볼 수 있는지 (안드로이드 13+ 이고 기기 안 인식 서비스가 있음). */
    static boolean possible(Context c) {
        if (Build.VERSION.SDK_INT < 33) return false;
        try {
            return SpeechRecognizer.isOnDeviceRecognitionAvailable(c);
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** 메인에서 만든다. 한국어 지원을 확인한 뒤 ready. 못 쓰면 sink.failed. */
    LivePreview(Context c, Sink s) {
        ctx = c.getApplicationContext();
        sink = s;
        liveErrs = ""; // 1.48: 새 통화
        lastDetail = "";
        if (Build.VERSION.SDK_INT < 33) {
            dead = true;
            MAIN.post(() -> sink.failed("sdk"));
            return;
        }
        try {
            sr = SpeechRecognizer.createOnDeviceSpeechRecognizer(ctx);
            sr.setRecognitionListener(new Listener());
        } catch (RuntimeException e) {
            sr = null;
            dead = true;
            MAIN.post(() -> sink.failed("unavailable"));
            return;
        }
        check();
    }

    boolean ready() {
        return ready && !dead;
    }

    private void check() {
        final boolean[] answered = {false};
        MAIN.postDelayed(() -> { // 확인 결과가 안 오면 해 본다 (엔진이 확인 기능을 안 갖춘 경우)
            if (!answered[0] && !dead) {
                answered[0] = true;
                probe();
            }
        }, CHECK_WAIT_MS);
        try {
            sr.checkRecognitionSupport(intent(null), ctx.getMainExecutor(), new RecognitionSupportCallback() {
                @Override
                public void onSupportResult(RecognitionSupport s) {
                    if (answered[0] || dead) return;
                    answered[0] = true;
                    String k = CallAudio.koreanSupport(s.getInstalledOnDeviceLanguages(), s.getPendingOnDeviceLanguages(),
                            s.getSupportedOnDeviceLanguages());
                    lastSupport = k;
                    if ("installed".equals(k) || "unknown".equals(k)) probe();
                    else fail("no-korean");
                }

                @Override
                public void onError(int error) {
                    if (answered[0] || dead) return;
                    answered[0] = true;
                    probe(); // 확인을 못 했을 뿐 — 해 본다
                }
            });
        } catch (RuntimeException e) {
            answered[0] = true;
            probe();
        }
    }

    /** 1.41 시작 점검 (메인, 한 번): 엔진이 넣어 준 소리를 정말 읽고 마이크를 따로 열지 않는지 본 뒤에야 ready. */
    private void probe() {
        if (dead || sr == null || probeStarted) return;
        probeStarted = true;
        if (quick && proven) {
            ready = true;
            return;
        }
        Pipe p;
        try {
            p = new Pipe(-1);
        } catch (Exception e) {
            fail("pipe");
            return;
        }
        final int cap = p.capacity;
        long total = (cap > 0 ? cap : 0) + CallAudio.PROBE_BYTES;
        byte[] noise = CallAudio.probeNoise(3200);
        for (long w = 0; w < total; w += noise.length) p.put(noise);
        p.close();
        probing = true;
        pipe = p;
        cur = -1;
        final int[] base = {recordings(ctx), ownGen};
        try {
            cancelling = true;
            sr.cancel();
            cancelling = false;
            sr.startListening(intent(p.read()));
        } catch (RuntimeException e) {
            cancelling = false;
            probing = false;
            fail("start");
            return;
        }
        final long t0 = SystemClock.elapsedRealtime();
        final Runnable[] poll = new Runnable[1];
        poll[0] = () -> {
            if (dead || pipe != p || !probing) return;
            int n = recordings(ctx), g = ownGen;
            long el = SystemClock.elapsedRealtime() - t0;
            if (g != base[1]) { // 우리 녹음이 그 사이 켜지거나 꺼짐 — 기준을 새로
                base[0] = n;
                base[1] = g;
            } else if (CallAudio.recordingAdded(base[0], n)) {
                probeEnd(p);
                fail("mic-taken");
                return;
            }
            if (CallAudio.probeRead(p.written(), cap, el, base[0] >= 0 && n >= 0)) {
                probeEnd(p);
                proven = true;
                ready = true;
                return;
            }
            if (el >= CallAudio.PROBE_MS) {
                probeEnd(p);
                fail("not-reading");
                return;
            }
            MAIN.postDelayed(poll[0], 250);
        };
        MAIN.postDelayed(poll[0], 250);
    }

    private void probeEnd(Pipe p) {
        probing = false;
        try {
            cancelling = true;
            if (sr != null) sr.cancel();
        } catch (RuntimeException ignored) {
            // 이미 끝남
        } finally {
            cancelling = false;
        }
        p.close();
        p.closeRead();
        if (pipe == p) pipe = null;
    }

    // ---------- 녹음 스레드 ----------

    /** 말이 시작됐다 (녹음 스레드): 통로를 만들고 앞부분부터 넣는다. 메인이 엔진을 시작한다. */
    Pipe begin(int id, byte[] pre) {
        if (!ready()) return null;
        Pipe p;
        try {
            p = new Pipe(id);
        } catch (Exception e) {
            MAIN.post(() -> fail("pipe"));
            return null;
        }
        if (pre != null && pre.length > 0) p.put(pre);
        MAIN.post(() -> start(p));
        return p;
    }

    /** 말이 끝났다(녹음 스레드): 통로를 닫는다 (엔진은 끝까지 읽고 마지막 글을 준다). */
    void finish(Pipe p) {
        if (p == null) return;
        p.close();
        MAIN.post(() -> ended(p));
    }

    // ---------- 메인 ----------

    private void start(Pipe p) {
        if (dead || sr == null) {
            p.close();
            p.closeRead();
            return;
        }
        if (pipe != null && pipe != p) pipe.closeRead();
        pipe = p;
        cur = p.id;
        curStart = SystemClock.elapsedRealtime();
        curGot = false;
        merge.begin(p.pauses());
        restarts = 0;
        doneSent = false;
        listeningNow = false;
        final int[] base = {recordings(ctx), ownGen};
        try {
            cancelling = true;
            sr.cancel(); // 앞 말이 아직 끝나지 않았으면
            cancelling = false;
            sr.startListening(intent(p.read()));
            listeningNow = true;
        } catch (RuntimeException e) {
            cancelling = false;
            fail("start");
            return;
        }
        Runnable watch = () -> { // 1.41: 엔진이 이번엔 마이크를 따로 열었나 (말하는 동안 우리 녹음은 켜진 그대로)
            if (dead || pipe != p || ownGen != base[1]) return;
            if (CallAudio.recordingAdded(base[0], recordings(ctx))) fail("mic-taken");
        };
        MAIN.postDelayed(watch, 1000);
        MAIN.postDelayed(watch, 2500);
    }

    private void ended(Pipe p) {
        if (dead) return;
        boolean mine = p.id == cur;
        long dur = mine ? SystemClock.elapsedRealtime() - curStart : 0;
        boolean got = mine && curGot;
        if (p.overflow && !got && texts == 0) { // 엔진이 넣어 준 소리를 읽지 않는다 (자기 마이크를 쓰려는 엔진)
            fail("not-reading");
            return;
        }
        if (mine && !got && dur >= CallAudio.PREVIEW_SILENT_MS) silent++;
        if (CallAudio.previewGiveUp(soft, texts, silent)) {
            if (mine) finishUtt(p.id, "");
            fail("no-partials");
            return;
        }
        if (mine && !listeningNow) finishUtt(p.id, ""); // 1.43: 엔진이 이미 쉬는 중 (다시 켜기 한도·실패) — 모은 글로 끝
        MAIN.postDelayed(() -> { // 마지막 글을 받을 틈을 두고 엔진을 쉬게 한다
            if (!dead && pipe == p) {
                finishUtt(p.id, ""); // 엔진이 끝내 답이 없으면 지금까지의 글로
                try {
                    cancelling = true;
                    sr.cancel();
                } catch (RuntimeException ignored) {
                    // 이미 끝남
                } finally {
                    cancelling = false;
                }
                p.closeRead();
                pipe = null;
            }
        }, 1500);
    }

    /** 녹음 스레드가 '이 앱 녹음이 막혔다'(엔진이 마이크를 따로 잡음)를 알릴 때도. 메인. */
    void fail(String why) {
        if (dead) return;
        lastDetail = CallAudio.previewDetail(errs, silent, recordings(ctx)); // 1.48: 왜 글이 안 왔는지 (오류 번호·바쁨·권한·녹음 수)
        if (!probing && cur >= 0 && pipe != null) finishUtt(cur, "");
        dead = true;
        ready = false;
        probing = false;
        destroyRecognizer();
        sink.failed(why == null ? "error" : why);
    }

    void destroy() {
        dead = true;
        ready = false;
        destroyRecognizer();
    }

    private void destroyRecognizer() {
        if (pipe != null) {
            pipe.close();
            pipe.closeRead();
            pipe = null;
        }
        if (sr != null) {
            try {
                sr.cancel();
            } catch (RuntimeException ignored) {
                // 이미 끝남
            }
            try {
                sr.destroy();
            } catch (RuntimeException ignored) {
                // 이미 놓음
            }
            sr = null;
        }
    }

    private Intent intent(ParcelFileDescriptor source) {
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ko-KR");
        i.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
        i.putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true);
        i.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1);
        if (source != null) {
            i.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, source);
            i.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT);
            i.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, CallAudio.RATE);
            i.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1);
            // 엔진이 스스로 말 끝을 정해 일찍 멈추지 않게 (말 끝은 이 앱이 통로를 닫아 알린다)
            i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 5000L);
            i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 5000L);
        }
        return i;
    }

    private final class Listener implements RecognitionListener {
        @Override
        public void onReadyForSpeech(Bundle params) {
            Pipe p = pipe;
            if (p != null) p.closeRead(); // 엔진이 받았다 — 이쪽 읽는 끝은 놓는다 (엔진이 그만 읽으면 쓰기가 멈추지 않게)
        }

        @Override
        public void onPartialResults(Bundle b) {
            got(b);
        }

        @Override
        public void onResults(Bundle b) {
            if (dead || probing || cur < 0) return;
            listeningNow = false;
            String t = text(b);
            Pipe p = pipe;
            if (p != null && p.id == cur && !p.closed()) { // 1.43: 말이 아직 이어지는데 엔진이 숨 쉬는 틈에 확정했다 — 모으고 다시 켠다
                merge.sessionEnd(t); // 1.44: 빈 글이면 마지막 중간 글을 모은다
                String all = merge.display();
                if (!all.isEmpty()) {
                    curGot = true;
                    texts++;
                    soft = 0;
                    sink.text(cur, all, merge.pieces(), merge.lengths());
                }
                again(p);
                return;
            }
            if (!t.isEmpty()) {
                curGot = true;
                texts++;
                soft = 0;
            }
            finishUtt(cur, t);
        }

        @Override
        public void onError(int error) {
            if (dead || cancelling) return;
            listeningNow = false;
            if (error >= 0 && error < errs.length) { // 1.48: 진단용으로 센다
                errs[error]++;
                liveErrs = CallAudio.previewErrs(errs);
            }
            String why = CallAudio.previewError(error);
            if (probing) { // 시작 점검 중: 잡음이라 '말 없음'은 당연 — 심한 오류만 (읽었는지는 poll 이 본다)
                if (why != null && !"network".equals(why)) fail(why);
                return;
            }
            if (why != null) {
                fail(why);
                return;
            }
            Pipe p = pipe;
            if (cur >= 0 && p != null && p.id == cur && !p.closed()) { // 1.43: 말이 이어지는 중 (조용해서 엔진이 멈춤 등) — 다시 켠다
                merge.sessionEnd(""); // 마지막 중간 글을 모은다
                again(p);
                return;
            }
            if (cur >= 0) finishUtt(cur, ""); // 1.42: 이 말은 더 기다릴 글이 없다 (말 없음·오류) — 1.44: 모은 글 + 마지막 중간 글
            if (CallAudio.previewSoftError(error)) soft++;
            if (CallAudio.previewGiveUp(soft, texts, silent)) fail("error-" + error);
        }

        @Override
        public void onBeginningOfSpeech() {
        }

        @Override
        public void onRmsChanged(float rmsdB) {
        }

        @Override
        public void onBufferReceived(byte[] buffer) {
        }

        @Override
        public void onEndOfSpeech() {
        }

        @Override
        public void onEvent(int eventType, Bundle params) {
        }
    }

    private static String text(Bundle b) {
        if (b == null) return "";
        ArrayList<String> r = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        return r == null || r.isEmpty() || r.get(0) == null ? "" : r.get(0).trim();
    }

    private void got(Bundle b) {
        if (dead || b == null || probing) return;
        String t = text(b);
        if (t.isEmpty()) return;
        curGot = true;
        texts++;
        soft = 0;
        Pipe p = pipe;
        String all = merge.partial(t, p == null ? 0 : p.pauses(), SystemClock.elapsedRealtime()); // 1.44: 쉼 뒤 새로 시작이면 앞 글을 모은다
        sink.text(cur, all, merge.pieces(), merge.lengths());
    }

    /** 메인 (1.43): 같은 말의 다음 조각을 받게 엔진을 다시 켠다 (새 파이프 + 최근 소리). 너무 빨리 되풀이되면 0.3초 뒤에. */
    private void again(Pipe p) {
        long since = SystemClock.elapsedRealtime() - restartAt;
        if (since < 600) MAIN.postDelayed(() -> restart(p), 300);
        else MAIN.post(() -> restart(p));
    }

    private void restart(Pipe p) {
        if (dead || sr == null || pipe != p || p.id != cur || listeningNow) return;
        if (p.closed()) { // 그 사이 말이 끝났다
            finishUtt(p.id, "");
            return;
        }
        if (restarts >= maxRestarts) return; // 말이 끝나면(ended) 모은 글로 끝낸다
        ParcelFileDescriptor rd;
        try {
            rd = p.swap();
        } catch (Exception e) {
            return;
        }
        if (rd == null) {
            finishUtt(p.id, "");
            return;
        }
        restarts++;
        restartAt = SystemClock.elapsedRealtime();
        try {
            cancelling = true;
            sr.cancel();
            cancelling = false;
            sr.startListening(intent(rd));
            listeningNow = true;
        } catch (RuntimeException e) {
            cancelling = false; // 이번 말만 여기까지 — 말이 끝나면 모은 글로
        }
    }

    /** 메인: 이 말의 마지막 글을 한 번만 알린다. last = 마지막 엔진 세션의 마지막 글 (없으면 "" — 마지막 중간 글을 쓴다). */
    private void finishUtt(int id, String last) {
        if (doneSent || id != cur) return;
        doneSent = true;
        String all = merge.finish(last);
        sink.done(id, all, merge.pieces(), merge.lengths());
    }

    // ---------- 소리 통로 ----------

    /**
     * 말 하나의 소리 통로: 녹음 스레드가 넣고(put), 따로 도는 스레드가 파이프에 쓴다.
     * 1.43: 말 하나 안에서 엔진이 숨 쉬는 틈에 글을 확정하고 멈추면 새 파이프(Chan)로 바꿔(swap) 엔진을 다시 켠다 — 최근 2초 소리(ring) 중
     * 마지막 쉼부터 먼저 넣어 이어 말한 앞머리를 놓치지 않는다. 녹음 스레드는 바뀐 줄 모르고 같은 Pipe 에 계속 넣는다.
     */
    static final class Pipe {
        final int id;
        final int capacity;                      // 첫 파이프 크기 (모르면 -1) — 1.41: 4KB 로 줄여 엔진이 읽는지 금방 안다
        volatile boolean overflow;
        private volatile boolean closed;
        private Chan chan;                       // 지금 엔진이 읽는 파이프 (this 로 잠금)
        private final Chan first;                // 첫 파이프 — '엔진이 안 읽음(overflow)'은 이것만 본다 (다시 켜기 한도 뒤의 파이프는 안 읽혀도 정상)
        private final java.util.ArrayDeque<byte[]> ring = new java.util.ArrayDeque<>();
        private final java.util.ArrayDeque<Boolean> ringVoiced = new java.util.ArrayDeque<>();
        private volatile int pauses;             // 1.44: 0.4초 넘게 조용했다 다시 말한 횟수 (엔진이 중간 글을 새로 쓰기 시작했나 볼 때)
        private int silentRun;

        Pipe(int id) throws java.io.IOException {
            this.id = id;
            chan = first = new Chan(this);
            capacity = chan.capacity;
        }

        /** 지금 파이프의 읽는 끝 (엔진에 넘긴다). */
        synchronized ParcelFileDescriptor read() {
            return chan.read;
        }

        /** 녹음 스레드: 막히지 않는다 (가득 차면 버리고 overflow). */
        void put(byte[] b) {
            put(b, true);
        }

        /** 1.43: voiced = 이 조각이 말소리였는지 (다시 켤 때 쉼을 찾는다). 긴 앞부분(pre)은 20ms 조각으로 나눠 최근 소리에 둔다. */
        synchronized void put(byte[] b, boolean voiced) {
            if (closed || b == null || b.length == 0) return;
            int step = CallAudio.FRAME * 2;
            for (int o = 0; o < b.length; o += step) {
                ring.addLast(b.length <= step ? b : java.util.Arrays.copyOfRange(b, o, Math.min(b.length, o + step)));
                ringVoiced.addLast(voiced);
                if (!voiced) silentRun++;
                else {
                    if (silentRun >= CallAudio.RESET_PAUSE_FRAMES) pauses++;
                    silentRun = 0;
                }
            }
            while (ring.size() > CallAudio.PREVIEW_RING_FRAMES) {
                ring.removeFirst();
                ringVoiced.removeFirst();
            }
            chan.put(b);
        }

        synchronized long written() {
            return chan.written;
        }

        int pauses() {
            return pauses;
        }

        boolean closed() {
            return closed;
        }

        /** 말이 끝났다 — 지금 파이프에 끝 표시 (엔진이 끝까지 읽고 마지막 글을 준다). */
        synchronized void close() {
            if (closed) return;
            closed = true;
            chan.close();
        }

        synchronized void closeRead() {
            chan.closeRead();
        }

        /** 메인 (1.43): 새 파이프로 바꾸고 최근 소리 중 마지막 쉼부터 먼저 넣는다. 새 읽는 끝 (이미 말이 끝났으면 null). */
        synchronized ParcelFileDescriptor swap() throws java.io.IOException {
            if (closed) return null;
            Chan n = new Chan(this);
            boolean[] v = new boolean[ringVoiced.size()];
            int i = 0;
            for (Boolean x : ringVoiced) v[i++] = x;
            int from = CallAudio.resumeFrom(v);
            i = 0;
            for (byte[] f : ring) if (i++ >= from) n.put(f);
            Chan old = chan;
            chan = n;
            old.close();
            old.closeRead();
            return n.read;
        }
    }

    /** 파이프 하나 (OS 파이프 + 쓰는 스레드). */
    private static final class Chan {
        final Pipe owner;
        final ParcelFileDescriptor read, write;
        final int capacity;
        private final ArrayBlockingQueue<byte[]> q = new ArrayBlockingQueue<>(QUEUE_FRAMES);
        private volatile boolean closed, readClosed;
        private volatile long written;

        Chan(Pipe owner) throws java.io.IOException {
            this.owner = owner;
            ParcelFileDescriptor[] p = ParcelFileDescriptor.createPipe();
            read = p[0];
            write = p[1];
            int set = -1, get = -1;
            try {
                set = android.system.Os.fcntlInt(write.getFileDescriptor(), 1031 /* F_SETPIPE_SZ */, CallAudio.PIPE_SMALL);
            } catch (Exception ignored) {
                // 못 줄임 — 크기를 묻는다
            }
            if (set <= 0) {
                try {
                    get = android.system.Os.fcntlInt(write.getFileDescriptor(), 1032 /* F_GETPIPE_SZ */, 0);
                } catch (Exception ignored) {
                    // 모름
                }
            }
            capacity = CallAudio.pipeCapacity(set, get);
            Thread t = new Thread(this::run, "urlapp-preview");
            t.setDaemon(true);
            t.start();
        }

        void put(byte[] b) {
            if (closed || b == null || b.length == 0) return;
            if (!q.offer(b) && owner.first == this) owner.overflow = true;
        }

        void close() {
            if (closed) return;
            closed = true;
            while (!q.offer(END)) q.poll(); // 가득 차 있으면 앞을 버려서라도 끝 표시를 넣는다
        }

        synchronized void closeRead() {
            if (readClosed) return;
            readClosed = true;
            try {
                read.close();
            } catch (Exception ignored) {
                // 이미 닫힘
            }
        }

        private void run() {
            try (OutputStream o = new ParcelFileDescriptor.AutoCloseOutputStream(write)) {
                while (true) {
                    byte[] b = q.take();
                    if (b == END) break;
                    o.write(b);
                    written += b.length; // 이 스레드만 쓴다
                }
            } catch (Exception ignored) {
                // 엔진이 그만 읽었다 (취소·오류·다른 파이프로 바뀜) — 끝
            }
        }
    }

    // ---------- 설정 창 ----------

    static volatile String lastSupport = "";    // 마지막으로 확인한 한국어 지원 (installed·pending·supported·none·unknown)

    /** 설정 창: 한국어 기기 안 인식이 준비됐는지 확인해 done(상태 코드)로 알린다 (메인). */
    static void check(Context c, java.util.function.Consumer<String> done) {
        if (!possible(c)) {
            done.accept(Build.VERSION.SDK_INT < 33 ? "sdk" : "unavailable");
            return;
        }
        Context app = c.getApplicationContext();
        SpeechRecognizer s;
        try {
            s = SpeechRecognizer.createOnDeviceSpeechRecognizer(app);
        } catch (RuntimeException e) {
            done.accept("unavailable");
            return;
        }
        final boolean[] answered = {false};
        Runnable finish = () -> {
            try {
                s.destroy();
            } catch (RuntimeException ignored) {
                // 이미 놓음
            }
        };
        MAIN.postDelayed(() -> {
            if (answered[0]) return;
            answered[0] = true;
            finish.run();
            done.accept("unknown");
        }, CHECK_WAIT_MS);
        try {
            Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ko-KR");
            s.checkRecognitionSupport(i, app.getMainExecutor(), new RecognitionSupportCallback() {
                @Override
                public void onSupportResult(RecognitionSupport r) {
                    if (answered[0]) return;
                    answered[0] = true;
                    finish.run();
                    String k = CallAudio.koreanSupport(r.getInstalledOnDeviceLanguages(), r.getPendingOnDeviceLanguages(),
                            r.getSupportedOnDeviceLanguages());
                    lastSupport = k;
                    done.accept(k);
                }

                @Override
                public void onError(int error) {
                    if (answered[0]) return;
                    answered[0] = true;
                    finish.run();
                    done.accept("unknown");
                }
            });
        } catch (RuntimeException e) {
            answered[0] = true;
            finish.run();
            done.accept("unknown");
        }
    }

    /** 설정 창: 한국어 기기 안 인식 데이터를 받게 한다 (폰이 받는다 — 화면이 뜰 수 있다). true = 요청함. */
    static boolean download(Context c) {
        if (!possible(c)) return false;
        Context app = c.getApplicationContext();
        try {
            SpeechRecognizer s = SpeechRecognizer.createOnDeviceSpeechRecognizer(app);
            s.triggerModelDownload(new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ko-KR"));
            MAIN.postDelayed(() -> {
                try {
                    s.destroy();
                } catch (RuntimeException ignored) {
                    // 이미 놓음
                }
            }, 60_000);
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }
}
