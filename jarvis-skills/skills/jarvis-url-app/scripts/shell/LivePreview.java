package app.jarvis.urlapp;

// 말하는 중 실시간 글자 — 폰 안 인식 (1.40, 찰스님: "글자가 말보다 늦게 오는 걸 1초 미만으로").
//  - 이어폰 통화 모드(CallService)가 직접 녹음한 이어폰 소리를 안드로이드 13+ 의 기기 안 음성 인식
//    (SpeechRecognizer.createOnDeviceSpeechRecognizer — 삼성·구글 중 폰에 정해진 것)에 파이프로 넣어 준다
//    (RecognizerIntent.EXTRA_AUDIO_SOURCE, 16kHz 모노 16비트). 인터넷을 거치지 않아 중간 글자가 말과 거의 같이 나온다.
//  - 말 하나마다 파이프 하나: 말이 시작되면 그때까지의 녹음(말 앞 0.3초 포함)부터 넣고, 말이 끝나면 파이프를 닫는다(끝 = EOF).
//    녹음 스레드는 큐에 넣기만 한다 (엔진이 안 읽어도 녹음이 밀리지 않게 — 넘치면 버리고 '안 읽음'으로 본다).
//  - 최종 글은 예전처럼 PC 의 /api/stt — 이것은 미리보기일 뿐이다.
//  - 안 되면(안드로이드 13 미만·기기 안 인식 없음·한국어 데이터 없음·엔진 오류·소리를 안 읽음·글이 안 나옴·엔진이 마이크를 따로 잡아
//    이 앱 녹음이 막힘) 그 통화 동안 PC 중간 인식(1.39, /api/stt/partial)으로 돌아간다.
//  - SpeechRecognizer 는 메인 스레드에서만. feed 는 녹음 스레드에서.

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
        /** 메인: 말 id 의 중간 글자. */
        void text(int id, String text);

        /** 메인: 이 통화 동안 폰 인식을 못 쓴다 (why = 짧은 이유 코드). */
        void failed(String why);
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
    private int texts, soft, silent;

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
                ready = true;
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
                    if ("installed".equals(k) || "unknown".equals(k)) ready = true;
                    else fail("no-korean");
                }

                @Override
                public void onError(int error) {
                    if (answered[0] || dead) return;
                    answered[0] = true;
                    ready = true; // 확인을 못 했을 뿐 — 해 본다
                }
            });
        } catch (RuntimeException e) {
            answered[0] = true;
            ready = true;
        }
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
        try {
            cancelling = true;
            sr.cancel(); // 앞 말이 아직 끝나지 않았으면
            cancelling = false;
            sr.startListening(intent(p.read));
        } catch (RuntimeException e) {
            cancelling = false;
            fail("start");
        }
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
        if (CallAudio.previewGiveUp(soft, texts, silent)) fail("no-partials");
        MAIN.postDelayed(() -> { // 마지막 글을 받을 틈을 두고 엔진을 쉬게 한다
            if (!dead && pipe == p) {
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
        dead = true;
        ready = false;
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
            got(b);
        }

        @Override
        public void onError(int error) {
            if (dead || cancelling) return;
            String why = CallAudio.previewError(error);
            if (why != null) {
                fail(why);
                return;
            }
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

    private void got(Bundle b) {
        if (dead || b == null) return;
        ArrayList<String> r = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        String t = r == null || r.isEmpty() || r.get(0) == null ? "" : r.get(0).trim();
        if (t.isEmpty()) return;
        curGot = true;
        texts++;
        soft = 0;
        sink.text(cur, t);
    }

    // ---------- 소리 통로 ----------

    /** 말 하나의 소리 통로: 녹음 스레드가 넣고(put), 따로 도는 스레드가 파이프에 쓴다. */
    static final class Pipe {
        final int id;
        final ParcelFileDescriptor read, write;
        private final ArrayBlockingQueue<byte[]> q = new ArrayBlockingQueue<>(QUEUE_FRAMES);
        volatile boolean overflow;
        private volatile boolean closed, readClosed;

        Pipe(int id) throws java.io.IOException {
            this.id = id;
            ParcelFileDescriptor[] p = ParcelFileDescriptor.createPipe();
            read = p[0];
            write = p[1];
            Thread t = new Thread(this::run, "urlapp-preview");
            t.setDaemon(true);
            t.start();
        }

        /** 녹음 스레드: 막히지 않는다 (가득 차면 버리고 overflow). */
        void put(byte[] b) {
            if (closed || b == null || b.length == 0) return;
            if (!q.offer(b)) overflow = true;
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
                }
            } catch (Exception ignored) {
                // 엔진이 그만 읽었다 (취소·오류) — 끝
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
