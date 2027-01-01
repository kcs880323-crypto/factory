package app.jarvis.urlapp;

// 1.70 말로 끊기 (연락 창구 20261229-174651-server-1ffc, 찰스님 "대화 중에 내가 끊을 수 있는 멘트… 알겠어 고마워, 응 알겠어 그만")
//  - 소리로 읽어 드리는 동안만 폰 몸체 마이크로 조용히 듣는다. 통화용 소리길·소리 초점·시작 소리를 쓰지 않아 읽는 소리가 나빠지지 않는다.
//  - 글로 바꾸는 것은 폰 안 인식만 (LivePreview — 넣어 준 소리를 정말 읽는지, 마이크를 따로 열지 않는지 스스로 점검한다).
//    스피커로 읽는 카톡 내용이 마이크로 다시 들어와도 폰 밖으로 나가지 않는다. 안 되는 폰이면 이 기능만 쉰다.
//  - 들은 말은 저장하지도 보내지도 기록하지도 않는다. 말풍선(/coach)에는 그 화면의 함수로만 넘긴다 (화면이 스스로 끊을지 정한다).

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.media.AudioDeviceInfo;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.media.audiofx.AcousticEchoCanceler;
import android.os.Build;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class CoachHush {
    interface Ear {
        /** 메인: 지금까지 들은 말. true 면 끊었으니 그만 듣는다. */
        boolean heard(String text);
    }

    interface Out {
        /** 메인: 듣지 못하게 됨 (까닭은 우리말). rest = 이 폰의 인식 성질이라 며칠 쉬는 것이 나음. */
        void off(String why, boolean rest);

        /** 메인: off 바로 앞에, 화면에 알릴 짧은 까닭 (1.72: no_model·mic_busy·screen·off·error). */
        default void code(String code) {
        }

        /** 메인 (1.72): 소리는 들어오는데 글이 한 번도 안 나옴 (계속 듣기는 한다). */
        default void deaf(int secs) {
        }

        /** 메인 (1.72): 그만 들음. 들은 시간·말소리가 난 시간(초)과 글이 나온 횟수만 (들은 말은 아니다). */
        default void ended(int secs, int loud, int texts) {
        }

        /** 듣는 스레드: 지금 들으면 안 되는 까닭 (금융·비밀번호·잠금 화면, 전화, 다른 듣기). 없으면 "". */
        String no();

        /** 메인: 듣기 시작함. */
        void started();
    }

    // ---------- 끊는 말 (안드로이드 없이 시험) ----------

    private static final String WORDS = "알겠(?:어요?|습니다|다)|알았(?:어요?|다)|고마(?:워요?|웠어요?|와)|감사(?:해요?|합니다)|그만(?!큼|한|두)(?:해요?|하자|해줘)?|됐(?:어요?|다)|멈춰|스톱|스탑|오케이|오키|여기까지|충분(?:해요?|합니다)";
    private static final Pattern STOP = Pattern.compile(WORDS);
    private static final Pattern ONLY = Pattern.compile("(?:응+|네+|넵|예|어|아|그래|좋아|이제|정말|진짜|너무|자비스야?|코치야?|찰스|" + WORDS + ")+");

    private static String bare(String t) {
        return t == null ? "" : t.replaceAll("[\\s.,!~…\"'“”‘’]+", "");
    }

    /** 읽는 도중에 들린 말에 끊는 말이 있으면 그 말, 없으면 "". 지금 읽는 글에 들어 있는 말은 스피커 소리를 다시 들은 것으로 보고 넘긴다. */
    static String word(String heard, String reading) {
        String r = bare(reading);
        for (Matcher m = STOP.matcher(bare(heard)); m.find(); ) if (!r.contains(m.group())) return m.group();
        return "";
    }

    /** 다 듣고 나서 하신 말이 끊는 말로만 되어 있는지 ('응 알겠어 그만'). '됐어?'처럼 묻는 말, '다 됐어'는 아니다. */
    static boolean only(String said) {
        String t = bare(said);
        return !t.isEmpty() && !t.contains("?") && ONLY.matcher(t).matches() && STOP.matcher(t).find();
    }

    /** 소리가 나가는 장치 (AudioDeviceInfo 번호) 이름. */
    static String device(int type) {
        switch (type) {
            case 1:
                return "수화기";
            case 2:
            case 24:
                return "스피커";
            case 3:
            case 4:
            case 11:
            case 22:
                return "유선 이어폰";
            case 7:
                return "블루투스 통화";
            case 8:
            case 26:
            case 27:
                return "블루투스 이어폰·차";
            default:
                return "장치 " + type;
        }
    }

    /** 폰 안 한국어 인식 상태 (LivePreview.check 의 답) → 보여 드릴 말. 준비됐거나 모르면 "". */
    static String korean(String k) {
        switch (k) {
            case "supported":
                return "📥 폰 안 한국어 인식이 아직 없어서 말로 끊기가 안 돼요. 아래 '받기'를 누르시면 돼요 (와이파이 권해요).";
            case "pending":
                return "⏳ 폰이 한국어 인식을 받는 중이에요. 다 받으면 말로 끊기가 돼요.";
            case "none":
                return "⚠ 이 폰의 폰 안 인식에는 한국어가 없어서 말로 끊기가 안 돼요.";
            case "sdk":
                return "⚠ 안드로이드 13부터 돼요.";
            case "unavailable":
                return "⚠ 이 폰에는 폰 안 음성 인식이 없어서 말로 끊기가 안 돼요.";
            default:
                return "";
        }
    }

    // ---------- 듣기 ----------

    private static final int RATE = CallAudio.RATE, FRAME = CallAudio.FRAME;
    private final Context c;
    private final Ear ear;
    private final Out out;
    private LivePreview pv;          // 메인
    private volatile long startAt = android.os.SystemClock.elapsedRealtime(); // 인식이나 마이크를 켠 때
    private volatile boolean on = true;
    private volatile AudioRecord rec;
    private volatile int texts;      // 1.72 글이 나온 횟수
    static final int DEAF_S = 6;     // 말소리가 이만큼(초) 났는데 글이 하나도 없으면 알린다

    /** 메인에서 만들면 바로 듣기를 준비한다 (처음 한 번은 점검하느라 1~3초). 못 하면 off 를 한 번 부른다. */
    CoachHush(Context c, Ear ear, Out out) {
        this.c = c;
        this.ear = ear;
        this.out = out;
        String no = c.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED ? "마이크를 허용하지 않으심"
                : Build.VERSION.SDK_INT < 33 ? "안드로이드 13부터 됨" : !LivePreview.possible(c) ? "폰 안 음성 인식이 없음" : "";
        if (!no.isEmpty()) {
            on = false;
            out.code(no.startsWith("마이크") ? "off" : "no_model");
            out.off(no, false);
            return;
        }
        pv = new LivePreview(c, new LivePreview.Sink() {
            @Override
            public void text(int id, String text, int pieces, String lengths) {
                if (!text.isEmpty()) texts++; // 메인에서만
                if (on && !text.isEmpty() && CoachHush.this.ear.heard(text)) stop();
            }

            @Override
            public void failed(String why) {
                fail(code(why), reason(why), why != null && why.matches("(mic-taken|not-reading|audio).*"));
            }

            @Override
            public void done(int id, String text, int pieces, String lengths) {
                // 읽기가 끝나면 우리가 닫는다
            }
        });
        pv.maxRestarts = 400; // 읽는 동안은 아무 말씀이 없는 것이 보통이다
        pv.quick = true;      // 앱이 켜진 뒤 한 번 점검했으면 다음 읽기부터는 바로
        Thread t = new Thread(this::run, "urlapp-hush");
        t.setDaemon(true);
        t.start();
    }

    static String reason(String why) {
        String w = why == null ? "" : why.replaceAll("[ (\\[].*", "");
        switch (w) {
            case "no-korean":
                return "폰 안 한국어 인식이 없음";
            case "mic-taken":
                return "폰의 인식이 마이크를 따로 열어 씀";
            case "not-reading":
            case "audio":
                return "폰의 인식이 우리가 넣어 준 소리를 읽지 않음";
            default:
                return "폰 안 인식이 안 됨 (" + w + ")";
        }
    }

    /** 1.72 화면(window.coachEar)에 알릴 짧은 까닭. */
    static String code(String why) {
        String w = why == null ? "" : why;
        return w.matches("(no-korean|sdk|unavailable).*") ? "no_model" : w.startsWith("mic-taken") ? "mic_busy" : "error";
    }

    boolean on() {
        return on;
    }

    /** 막 켠 때인지 (이때 읽는 소리가 멈추면 우리 탓으로 본다). */
    boolean fresh() {
        return on && android.os.SystemClock.elapsedRealtime() - startAt < 3_000;
    }

    /** 메인: 그만 듣는다. 마이크를 다른 듣기가 바로 쓸 수 있게 여기서 멈춘다. */
    void stop() {
        on = false;
        AudioRecord r = rec;
        if (r != null) {
            try {
                r.stop();
            } catch (IllegalStateException ignored) {
                // 이미 멈춤
            }
        }
        if (pv != null) pv.destroy();
        pv = null;
    }

    private void fail(String code, String why, boolean rest) {
        if (!on) return;
        stop();
        out.code(code);
        out.off(why, rest);
    }

    private void later(String code, String why) {
        post(() -> fail(code, why, false));
    }

    private static String noCode(String no) {
        return no.startsWith("전화") || no.startsWith("다른 듣기") ? "mic_busy" : "screen";
    }

    private static void post(Runnable r) {
        new android.os.Handler(android.os.Looper.getMainLooper()).post(r);
    }

    private static AudioDeviceInfo body(Context c) {
        AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
        if (am != null) for (AudioDeviceInfo d : am.getDevices(AudioManager.GET_DEVICES_INPUTS)) if (d.getType() == AudioDeviceInfo.TYPE_BUILTIN_MIC) return d;
        return null;
    }

    private void run() {
        AudioRecord r = null;
        AcousticEchoCanceler aec = null;
        LivePreview.Pipe pipe = null;
        LivePreview p = pv;
        int frames = 0, loud = 0;
        boolean deaf = false;
        try {
            AudioDeviceInfo mic = body(c);
            if (mic == null) {
                later("error", "폰 몸체 마이크를 못 찾음");
                return;
            }
            String no = out.no();
            if (!no.isEmpty()) {
                later(noCode(no), no);
                return;
            }
            while (on && p != null && !p.ready()) Thread.sleep(50); // 인식이 준비된 뒤에 마이크를 연다 (안 되는 폰이면 마이크 표시도 켜지지 않는다)
            if (!on || p == null) return;
            int min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
            r = new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, CallAudio.recordBufferBytes(min));
            if (r.getState() != AudioRecord.STATE_INITIALIZED || !r.setPreferredDevice(mic)) {
                later("mic_busy", "마이크를 열지 못함");
                return;
            }
            try {
                if (AcousticEchoCanceler.isAvailable()) {
                    aec = AcousticEchoCanceler.create(r.getAudioSessionId());
                    if (aec != null) aec.setEnabled(true);
                }
            } catch (RuntimeException ignored) {
                // 에코 제거 없이 — 읽는 글에 있는 말은 word 가 거른다
            }
            startAt = android.os.SystemClock.elapsedRealtime();
            r.startRecording();
            LivePreview.ownChanged();
            rec = r;
            if (r.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) {
                later("mic_busy", "마이크가 켜지지 않음");
                return;
            }
            // 1.72: 폰의 '지금 녹음' 목록에 우리 녹음이 오른 뒤에 인식을 켠다. 목록이 조금 늦게 바뀌면 우리 마이크를 인식이 따로 연 마이크로 잘못 세어 쉬어 버린다
            for (int i = 0; i < 25 && on && r.getActiveRecordingConfiguration() == null; i++) Thread.sleep(20);
            pipe = p.begin(1, null);
            post(() -> {
                if (on) out.started();
            });
            short[] b = new short[FRAME];
            for (int n = 0; on; n++) {
                int got = r.read(b, 0, FRAME);
                if (got <= 0) {
                    if (on) later("mic_busy", "마이크가 끊김");
                    return;
                }
                if (n == 10) { // 소리가 들어오기 시작한 뒤에야 어느 마이크인지 안다
                    AudioDeviceInfo d = r.getRoutedDevice();
                    if (d != null && d.getType() != AudioDeviceInfo.TYPE_BUILTIN_MIC) {
                        later("mic_busy", "폰 몸체 마이크가 아닌 것이 잡힘");
                        return;
                    }
                    if (Build.VERSION.SDK_INT >= 29 && r.getActiveRecordingConfiguration() != null && r.getActiveRecordingConfiguration().isClientSilenced()) {
                        later("mic_busy", "폰이 뒤에서 듣는 것을 막음");
                        return;
                    }
                }
                if (n % 50 == 49 && !(no = out.no()).isEmpty()) { // 1초마다: 금융 앱으로 옮기셨거나 전화가 왔으면 바로 끈다
                    later(noCode(no), no);
                    return;
                }
                if (pipe == null) return;
                long sum = 0;
                byte[] o = new byte[got * 2];
                for (int i = 0; i < got; i++) {
                    sum += (long) b[i] * b[i];
                    o[i * 2] = (byte) b[i];
                    o[i * 2 + 1] = (byte) (b[i] >> 8);
                }
                boolean voice = sum / got > 250L * 250L;
                pipe.put(o, voice);
                frames++;
                if (voice) loud++;
                if (!deaf && texts == 0 && loud >= DEAF_S * 50) {
                    deaf = true;
                    int secs = loud / 50;
                    post(() -> {
                        if (on) out.deaf(secs);
                    });
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException e) {
            later("error", "마이크 오류 (" + e.getClass().getSimpleName() + ")");
        } finally {
            rec = null;
            if (pipe != null) pipe.close();
            if (aec != null) aec.release();
            if (r != null) {
                r.release();
                LivePreview.ownChanged();
            }
            int secs = frames / 50, talk = loud / 50;
            if (frames > 0) post(() -> out.ended(secs, talk, texts));
        }
    }
}
