package app.jarvis.urlapp;

// 1.58 자비스에게 묻기의 듣기 한 번 (떠 있는 창에서 쓰는 작은 투명 창 CoachFloatActivity 용).
// 방법은 투명한 창(CoachJarvisActivity)과 같다: 말이 끝났는지는 CoachTurn 이 정한다.

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;

import java.util.ArrayList;

final class CoachEar {
    interface Out {
        void text(String t, boolean more);

        void done(String t);

        void fail(int error); // 0 = 말씀이 없었음

        void dialog();        // 앱 안에서는 들을 수 없음 → 폰의 음성 입력 창으로
    }

    private final Activity a;
    private final Out out;
    private final Handler main = new Handler(Looper.getMainLooper());
    private SpeechRecognizer sr;
    private CoachTurn.Session turn;
    private int turnNo;

    CoachEar(Activity a, Out out) {
        this.a = a;
        this.out = out;
    }

    boolean on() {
        return turn != null;
    }

    void start() {
        stop();
        long now = SystemClock.elapsedRealtime();
        final int no = ++turnNo;
        turn = new CoachTurn.Session(false, CoachService.turnPace(a), new CoachTurn.Mic() {
            @Override
            public void start(boolean fresh) {
                if (no == turnNo) openMic(fresh, no);
            }

            @Override
            public void finish() {
                if (sr != null) sr.stopListening();
            }
        }, new CoachTurn.Out() {
            @Override
            public void show(String text, boolean more) {
                out.text(text, more);
            }

            @Override
            public void done(String t, String note) {
                stop();
                out.done(t);
            }

            @Override
            public void fail(int error) {
                stop();
                out.fail(error);
            }
        }, now);
        turn.begin(now);
        if (turn != null) main.postDelayed(tick, 100);
    }

    /** 바로 끝내기: 들은 말이 있으면 그 말로, 없으면 false. */
    boolean finish() {
        if (turn == null || turn.text().isEmpty()) return false;
        turn.stop(SystemClock.elapsedRealtime());
        return true;
    }

    void stop() {
        turnNo++; // 늦게 오는 알림은 버린다
        if (turn != null) turn.close();
        turn = null;
        main.removeCallbacks(tick);
        killMic();
    }

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            CoachTurn.Session s = turn;
            if (s == null) return;
            s.tick(SystemClock.elapsedRealtime());
            if (turn == s) main.postDelayed(this, 100);
        }
    };

    private void openMic(boolean fresh, int no) {
        if (fresh) killMic();
        try {
            if (sr == null) {
                CoachService.hushStop(); // 1.70 읽는 동안 듣던 마이크를 먼저 놓는다
                sr = SpeechRecognizer.createSpeechRecognizer(a);
                sr.setRecognitionListener(new Listener(no));
            }
            sr.startListening(new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ko-KR")
                    .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                    .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, Voice.SILENCE_MS)
                    .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, Voice.POSSIBLY_SILENCE_MS)
                    .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, Voice.MIN_LENGTH_MS)
                    .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, a.getPackageName()));
        } catch (RuntimeException e) {
            main.post(() -> {
                if (no != turnNo || turn == null) return;
                String had = turn.text();
                stop();
                if (had.isEmpty()) out.dialog();
                else out.done(had);
            });
        }
    }

    private void killMic() {
        if (sr == null) return;
        try {
            sr.cancel();
            sr.destroy();
        } catch (RuntimeException ignored) {
            // 이미 닫힘
        }
        sr = null;
    }

    private final class Listener implements RecognitionListener {
        private final int no;

        Listener(int no) {
            this.no = no;
        }

        private CoachTurn.Session s() {
            return no == turnNo ? turn : null;
        }

        @Override
        public void onReadyForSpeech(Bundle params) {
            // 창이 이미 '듣는 중'
        }

        @Override
        public void onBeginningOfSpeech() {
            // CoachTurn 이 소리 크기로 안다
        }

        @Override
        public void onRmsChanged(float rms) {
            if (s() != null) s().level(rms, SystemClock.elapsedRealtime());
        }

        @Override
        public void onBufferReceived(byte[] buffer) {
            // 쓰지 않음
        }

        @Override
        public void onEndOfSpeech() {
            // 끝인지는 CoachTurn 이 정한다
        }

        @Override
        public void onError(int error) {
            if (s() == null) return;
            if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                stop();
                out.dialog();
                return;
            }
            int kind = error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT ? CoachTurn.QUIET
                    : error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY || error == SpeechRecognizer.ERROR_CLIENT || error == 11 ? CoachTurn.BUSY : CoachTurn.FATAL;
            s().error(kind, error, SystemClock.elapsedRealtime());
        }

        @Override
        public void onResults(Bundle results) {
            if (s() != null) s().result(first(results), SystemClock.elapsedRealtime());
        }

        @Override
        public void onPartialResults(Bundle partial) {
            if (s() != null) s().partial(first(partial), SystemClock.elapsedRealtime());
        }

        @Override
        public void onEvent(int eventType, Bundle params) {
            // 쓰지 않음
        }
    }

    private static String first(Bundle b) {
        ArrayList<String> r = b == null ? null : b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        return r == null || r.isEmpty() || r.get(0) == null ? "" : r.get(0).trim();
    }
}
