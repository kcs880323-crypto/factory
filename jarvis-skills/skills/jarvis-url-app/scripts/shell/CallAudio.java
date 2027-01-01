package app.jarvis.urlapp;

// 이어폰 통화 모드(--call-mode)의 소리 계산 — 안드로이드에 기대지 않는 순수 함수라 PC 에서 시험한다 (CallTests).
//  - 말 구간 찾기(Vad): 20ms 조각의 소리 크기(RMS)로 말이 시작·끝나는 곳을 찾고, 말 앞 0.3초도 같이 넣는다 (첫 소리가 잘리지 않게).
//    주변 소음 크기는 따라가며(내려갈 땐 빨리, 올라갈 땐 천천히), 말이 0.9초 쉬면 끝, 15초가 넘으면 끊는다. 0.24초보다 짧은 소리는 버린다.
//    기준(소음의 3배·120 로 시작, 2배·90 로 이어짐)은 '하이 자비스'(HotwordService)에서 실제 폰으로 써 온 값과 같다.
//  - 16kHz 모노 16비트 WAV 머리말, base64 (안드로이드 7 에는 java.util.Base64 가 없어서 직접), /api/stt 요청·응답.
//  - "그만 / 통화 종료" 같은 끝내는 말, 녹음할 마이크 고르기(블루투스 > 유선 이어폰 > 기본), 상태·이유 글.
//  - 1.36 말 끊기: 말로 끼어들기 문턱(Barge — 읽기 시작 0.4초 뒤, 0.35초 이어진 소리, 끊기 전 0.5초부터 이어 녹음), 이어폰 단추 고르기,
//    통화 길이 끊겼을 때 다시 잡아도 되는지(2분에 3번), window.urlappStopSpeak 의 답.

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

final class CallAudio {
    static final int RATE = 16000, FRAME = 320; // 20ms

    // 통화 모드 단계 (사이트·알림에 보이는 것)
    static final int OFF = 0, STARTING = 1, LISTENING = 2, HEARING = 3, THINKING = 4, SPEAKING = 5;

    // 안드로이드 AudioDeviceInfo 종류 (숫자로 — PC 시험에서도 쓰게)
    static final int TYPE_WIRED_HEADSET = 3, TYPE_BLUETOOTH_SCO = 7, TYPE_USB_DEVICE = 11, TYPE_BUILTIN_MIC = 15,
            TYPE_USB_HEADSET = 22, TYPE_BLE_HEADSET = 26;

    private CallAudio() {
    }

    // ---------- 말 구간 ----------

    static double rms(short[] b, int n) {
        double s = 0;
        for (int i = 0; i < n; i++) s += (double) b[i] * b[i];
        return Math.sqrt(s / Math.max(1, n));
    }

    /** 말 구간 찾기. offer 에 20ms 조각을 차례로 넣으면, 말 하나가 끝났을 때 그 PCM(16비트 little-endian)을 돌려준다. */
    static final class Vad {
        static final int PRE_FRAMES = 15;        // 말 앞 0.3초
        static final int START_FRAMES = 3;       // 0.06초 넘게 커야 말 시작으로 본다 (톡 치는 소리는 무시)
        static final int END_MS = 900;           // 이만큼 조용하면 말 끝 (기본 — 1.43 통화 모드는 설정값, 기본 3초)
        static final int MAX_MS = 15_000;        // 한 번에 15초까지 (기본 — 1.43 통화 모드는 CALL_MAX_MS)
        static final int CALL_MAX_MS = 30_000;   // 1.43: 3초까지 쉬며 이어 말해도 한 말로 — 한 번에 30초까지
        static final int PAUSE_MS = 900;         // 1.43: 이보다 길게 쉬었다 이어 말하면 '이어 붙인 조각'으로 센다 (예전 말 끝 기준)
        static final int MIN_VOICED_MS = 240;    // 이보다 짧은 소리는 말로 보지 않는다
        static final int TAIL_MS = 300;          // 말 뒤 조용한 부분은 0.3초만 남긴다

        private final int rate;
        private int endMs;
        private final int maxMs;
        private double floor = -1;
        private double level;
        private boolean open, lastVoiced, inPause, endedLong;
        private int loudRun, pieces;
        private long voiced, silent, total;
        private double sumRms;
        private int frames;
        private ByteArrayOutputStream pcm;
        private final ArrayDeque<short[]> ring = new ArrayDeque<>();

        Vad(int rate) {
            this(rate, END_MS, MAX_MS);
        }

        /** 1.43: 말 끝(조용한 시간)·한 번 최대 길이를 정해서. */
        Vad(int rate, int endMs, int maxMs) {
            this.rate = rate;
            this.endMs = Math.max(200, endMs);
            this.maxMs = Math.max(this.endMs + 1000, maxMs);
        }

        int endMs() {
            return endMs;
        }

        /** 1.43: 통화 중에 설정을 바꾸면 다음 조각부터. */
        void setEndMs(int ms) {
            endMs = Math.max(200, Math.min(ms, maxMs - 1000));
        }

        /** 1.43: 듣는 중 말 뒤로 지금까지 조용했던 시간 (ms). 듣는 중이 아니면 0. */
        int silentMs() {
            return open ? (int) (silent * 1000 / rate) : 0;
        }

        /** 1.43: 이번(또는 마지막) 말에 이어 붙인 조각 수 — 0.9초 넘게 쉬었다 이어 말한 만큼 + 1. 말을 한 번도 안 들었으면 0. */
        int pieces() {
            return pieces;
        }

        /** 1.43: 마지막 조각이 말소리였는지 (폰 인식을 다시 켤 때 '쉼'을 찾는다). */
        boolean lastVoiced() {
            return lastVoiced;
        }

        /** 지금 말을 듣는 중인지 (말 시작 뒤 끝나기 전). */
        boolean hearing() {
            return open;
        }

        double level() {
            return level;
        }

        double floor() {
            return floor;
        }

        /** 듣던 말을 버린다 (생각·말하는 동안). 소음 크기는 그대로 둔다. */
        void reset() {
            open = false;
            loudRun = 0;
            pcm = null;
            inPause = false;
            ring.clear();
        }

        /** 끼어들기(1.36): 이미 들은 앞부분(pre — 끊기 직전 0.5초)부터 말 하나를 연다. voicedSamples = 그중 말로 본 길이. */
        void begin(Iterable<short[]> pre, long voicedSamples) {
            open = true;
            loudRun = 0;
            pieces = 1;
            inPause = false;
            pcm = new ByteArrayOutputStream(rate * 4);
            voiced = Math.max(0, voicedSamples);
            silent = 0;
            total = 0;
            sumRms = 0;
            frames = 0;
            ring.clear();
            if (pre == null) return;
            for (short[] f : pre) {
                write(f, f.length);
                total += f.length;
            }
        }

        byte[] offer(short[] b, int n) {
            if (n <= 0) return null;
            double r = rms(b, n);
            level = r;
            if (floor < 0) floor = Math.min(r, 300); // 처음 조각이 말이어도 기준이 너무 높아지지 않게
            if (!open) {
                boolean loud = r > Math.max(floor * 3.0, 120);
                lastVoiced = loud;
                if (loud) {
                    loudRun++;
                } else {
                    loudRun = 0;
                    floor = r < floor ? floor * 0.9 + r * 0.1 : floor * 0.995 + r * 0.005;
                }
                ring.addLast(Arrays.copyOf(b, n));
                while (ring.size() > PRE_FRAMES) ring.removeFirst();
                if (loudRun < START_FRAMES) return null;
                open = true;
                pieces = 1;
                inPause = false;
                pcm = new ByteArrayOutputStream(rate * 4);
                voiced = (long) loudRun * n;
                silent = 0;
                total = 0;
                sumRms = 0;
                frames = 0;
                for (short[] f : ring) {
                    write(f, f.length);
                    total += f.length;
                }
                ring.clear();
                return null;
            }
            write(b, n);
            total += n;
            sumRms += r;
            frames++;
            lastVoiced = r > Math.max(floor * 2.0, 90);
            if (lastVoiced) {
                if (inPause) { // 1.43: 쉬었다 다시 말함 — 예전엔 여기서 끊겼던 조각을 이어 붙인다
                    inPause = false;
                    pieces++;
                }
                voiced += n;
                silent = 0;
            } else {
                silent += n;
                if (silent >= (long) PAUSE_MS * rate / 1000) inPause = true;
            }
            boolean ended = silent >= (long) endMs * rate / 1000;
            boolean tooLong = total >= (long) maxMs * rate / 1000;
            if (!ended && !tooLong) return null;
            return close(tooLong);
        }

        /**
         * 1.43: 지금 듣는 말을 바로 끝낸다 ('보내'·보내기 단추). 그 말의 PCM (너무 짧으면 null). 듣는 중이 아니면 null.
         */
        byte[] finish() {
            if (!open || pcm == null) return null;
            return close(false);
        }

        /** 1.43: 마지막 말이 한 번 최대 길이에 닿아 끝났는지 (아니면 조용해서·바로 보내기로). */
        boolean endedByMax() {
            return endedLong;
        }

        private byte[] close(boolean tooLong) {
            inPause = false;
            endedLong = tooLong;
            byte[] all = pcm.toByteArray();
            long cut = Math.max(0, silent - (long) TAIL_MS * rate / 1000) * 2;
            byte[] out = voiced >= (long) MIN_VOICED_MS * rate / 1000 ? Arrays.copyOf(all, (int) Math.max(0, all.length - cut)) : null;
            if (tooLong && frames > 0) {
                // 15초 내내 '말'이었다면 대개 일정한 소음(차 소리 등) — 그 크기를 소음 기준으로 올려 같은 소음에 또 열리지 않게
                floor = Math.max(floor, sumRms / frames * 0.7);
            }
            open = false;
            loudRun = 0;
            pcm = null;
            return out;
        }

        /**
         * 1.39: 듣는 중인 말의 지금까지 녹음(16비트 PCM) — 앞부분을 잘라 최근 maxMs 만. 듣는 중이 아니면 null.
         * 말하는 중 실시간 글자(/api/stt/partial)에 쓴다. 듣던 말에는 손대지 않는다 (복사본).
         */
        byte[] snapshot(int maxMs) {
            if (!open || pcm == null) return null;
            byte[] all = pcm.toByteArray();
            int max = (int) Math.min(Integer.MAX_VALUE, Math.max(0L, (long) maxMs * rate / 1000 * 2));
            return all.length <= max ? all : Arrays.copyOfRange(all, all.length - max, all.length);
        }

        private void write(short[] f, int n) {
            byte[] bytes = new byte[n * 2];
            for (int i = 0; i < n; i++) {
                bytes[i * 2] = (byte) f[i];
                bytes[i * 2 + 1] = (byte) (f[i] >> 8);
            }
            pcm.write(bytes, 0, bytes.length);
        }
    }

    // ---------- 말로 끼어들기 (1.36) ----------

    /**
     * 자비스가 말하는 동안(읽기 시작 = tts-start 부터) 20ms 조각을 받아, 사용자가 말로 끼어들었는지 본다.
     *  - 처음 0.4초(GRACE_MS)는 판단하지 않고 그동안의 소리를 '자기 목소리 울림'의 기준으로 삼는다 (읽기 시작의 튀는 소리).
     *  - 문턱 = 하한과 (울림·소음 기준 × 배수) 중 큰 값. 에코 제거가 있고 이어폰이면(strong) 하한 700·3배,
     *    아니면(에코 제거 없음·폰 스피커) 하한 1600·5배 — 자비스 목소리에 스스로 끊기지 않게.
     *  - 문턱을 넘는 소리가 0.35초(HOLD_MS) 이어지면 끼어들기. 말 사이 0.04초까지의 틈은 이어진 것으로 본다.
     *  - 문턱 아래 조각으로 울림 기준을 따라간다 (내려갈 땐 빨리, 올라갈 땐 천천히).
     *  - 끼어든 말의 앞부분(최근 0.5초, PRE_MS)을 들고 있다가 pre() 로 넘긴다 (말 앞머리가 잘리지 않게 /api/stt 로).
     */
    static final class Barge {
        static final int GRACE_MS = 400, HOLD_MS = 350, GAP_MS = 40, PRE_MS = 500;
        static final double MIN_STRONG = 700, MIN_WEAK = 1600;
        static final double K_STRONG = 3.0, K_WEAK = 5.0;

        private final int rate;
        private final boolean strong;
        private final double floor;
        private double echo = -1;
        private long ms;
        private int runMs, gapMs;
        private final ArrayDeque<short[]> ring = new ArrayDeque<>();
        private long ringSamples;

        Barge(int rate, boolean strong, double floor) {
            this.rate = rate;
            this.strong = strong;
            this.floor = floor < 0 || Double.isNaN(floor) ? 0 : floor;
        }

        boolean strong() {
            return strong;
        }

        double threshold() {
            double base = Math.max(Math.max(echo, 0), floor);
            return Math.max(strong ? MIN_STRONG : MIN_WEAK, base * (strong ? K_STRONG : K_WEAK));
        }

        /** 한 조각. 끼어들었으면 true (그 뒤로는 다시 부르지 않는다 — 새로 만든다). */
        boolean offer(short[] b, int n) {
            if (n <= 0) return false;
            ring.addLast(Arrays.copyOf(b, n));
            ringSamples += n;
            long keep = (long) PRE_MS * rate / 1000;
            while (ring.size() > 1 && ringSamples - ring.peekFirst().length >= keep) ringSamples -= ring.removeFirst().length;
            int fm = (int) Math.max(1, (long) n * 1000 / rate);
            double r = rms(b, n);
            ms += fm;
            if (ms <= GRACE_MS) {
                echo = echo < 0 ? r : echo * 0.8 + r * 0.2;
                return false;
            }
            if (r > threshold()) {
                runMs += fm;
                gapMs = 0;
            } else {
                gapMs += fm;
                if (gapMs > GAP_MS) runMs = 0;
                if (runMs == 0) echo = echo < 0 ? r : r > echo ? echo * 0.97 + r * 0.03 : echo * 0.9 + r * 0.1;
            }
            return runMs >= HOLD_MS;
        }

        /** 끼어든 말의 앞부분 (최근 약 0.5초, 오래된 것부터). */
        java.util.List<short[]> pre() {
            return new java.util.ArrayList<>(ring);
        }

        /** 앞부분 중 말로 본 길이 (샘플 수). */
        long voicedSamples() {
            return (long) runMs * rate / 1000;
        }
    }

    // 이어폰 단추 (KeyEvent 숫자 — 안드로이드 없이 시험되게): 한 번 누름 = 자비스 말만 끊기
    static final int KEY_HEADSETHOOK = 79, KEY_PLAY_PAUSE = 85, KEY_STOP = 86, KEY_PLAY = 126, KEY_PAUSE = 127;

    /** 통화 모드 동안 받아서 '말 끊기'로 쓰는 단추인지. 다음 곡·볼륨 같은 다른 단추는 그대로 둔다. */
    static boolean stopKey(int code) {
        return code == KEY_HEADSETHOOK || code == KEY_PLAY_PAUSE || code == KEY_STOP || code == KEY_PLAY || code == KEY_PAUSE;
    }

    static final long SCO_RETRY_WINDOW_MS = 120_000;
    static final int SCO_RETRY_MAX = 3;

    /**
     * 통화 길(SCO)이 끊겼는데 이어폰은 아직 붙어 있을 때 다시 잡아도 되는지 (1.36). 이어폰 단추가 '전화 끊기'로 가서 길만 끊긴 경우를
     * 통화 모드 끝으로 보지 않으려는 것 — 단, 2분에 3번까지 (계속 끊기면 끝낸다). times = 최근 다시 잡은 시각들(고쳐 쓴다, 0 = 빈 칸).
     */
    static boolean scoRetryOk(long[] times, long now) {
        if (times == null || times.length == 0) return false;
        int recent = 0, oldest = 0;
        for (int i = 0; i < times.length; i++) {
            if (times[i] > 0 && now - times[i] < SCO_RETRY_WINDOW_MS) recent++;
            if (times[i] < times[oldest]) oldest = i;
        }
        if (recent >= SCO_RETRY_MAX) return false;
        times[oldest] = now;
        return true;
    }

    /** window.urlappStopSpeak() 의 답: {ok, stopped, call, phase}. */
    static String stopJson(boolean stopped, boolean call, String phase) {
        JSONObject o = new JSONObject();
        try {
            o.put("ok", true);
            o.put("stopped", stopped);
            o.put("call", call);
            o.put("phase", phase == null || phase.isEmpty() ? "idle" : phase);
        } catch (Exception ignored) {
            // 값은 우리가 만든 것뿐
        }
        return o.toString();
    }

    // ---------- 주머니 속 지지직 줄이기 (1.38) ----------

    static final int REC_BUF_MIN_BYTES = 16384; // 16kHz 16비트 모노 약 0.5초

    /**
     * 녹음 버퍼 크기(바이트): 안드로이드 최소값의 4배와 16KB 중 큰 값 (1.38 — 주머니 속 전파가 흔들려도 버퍼가 비지 않게).
     * getMinBufferSize 가 오류(0 이하)면 16KB.
     */
    static int recordBufferBytes(int min) {
        if (min <= 0) return REC_BUF_MIN_BYTES;
        long four = (long) min * 4;
        return (int) Math.min(1 << 20, Math.max(four, REC_BUF_MIN_BYTES));
    }

    /**
     * 자비스가 이 말을 읽는 동안 녹음을 쉴지 (1.38): 말로 끼어들기를 쓰지 않으면(설정 꺼짐, 또는 끝내기 전 마지막 말처럼 끊을 수 없는 말)
     * 마이크를 들을 일이 없으므로 AudioRecord 를 멈춰 둔다 — 듣기로 돌아오면 다시 켠다.
     */
    static boolean restMicWhileSpeaking(boolean bargeSetting, boolean bargeThisSpeech) {
        return !(bargeSetting && bargeThisSpeech);
    }

    /**
     * 녹음에 붙일 소프트웨어 효과 (1.38): 에코 제거(AcousticEchoCanceler)는 말로 끼어들기를 쓸 때만 — 자기 목소리에 끊기지 않으려고.
     * 소음 줄이기(NoiseSuppressor)는 붙이지 않았다 (버즈 같은 이어폰은 통화 소리를 이미 스스로 다듬어서, 겹치면 말이 뭉개질까 봐).
     * 1.45: 주머니 속 잡음 실사용 보고로 잡음 억제·자동 음량을 설정 '🔇 잡음 줄이기'(기본 켬)로 붙인다 — 뭉개지면 설정에서 끈다.
     */
    static boolean wantEchoCanceler(boolean bargeSetting) {
        return bargeSetting;
    }

    // ---------- 주머니 속 잡음 (1.45, PC 요청 20261210-183535-server-656e) ----------

    /**
     * 잡음 줄이기 설정 (설정 창 '🔇 잡음 줄이기'): both = 폰 기본 잡음 억제(NoiseSuppressor)+자동 음량(AutomaticGainControl),
     * ns = 잡음 억제만, off = 둘 다 끔 (1.38 처럼 — 이어폰이 이미 소리를 다듬어 겹쳐서 말이 뭉개지면).
     * 1.48 (PC 요청 20261211-085239-server-9910): 기본을 off 로 되돌린다 — 1.44 의 통화 모드 녹음(에코 제거만)이 폰 실시간 인식의
     * 기준점이다. 잡음 억제는 설정 창에서 직접 켤 때만.
     */
    static final String NOISE_FX_DEFAULT = "off";

    static String noiseFx(String v) {
        if ("ns".equals(v) || "both".equals(v) || "off".equals(v)) return v;
        return NOISE_FX_DEFAULT;
    }

    /** 설정 창 단추를 누를 때마다 off → both → ns → off. */
    static String nextNoiseFx(String v) {
        switch (noiseFx(v)) {
            case "both": return "ns";
            case "ns": return "off";
            default: return "both";
        }
    }

    static boolean wantNoiseSuppressor(String mode) {
        return !"off".equals(noiseFx(mode));
    }

    static boolean wantGainControl(String mode) {
        return "both".equals(noiseFx(mode));
    }

    static String noiseFxText(String mode) {
        switch (noiseFx(mode)) {
            case "ns": return "잡음 억제만";
            case "both": return "잡음 억제 + 자동 음량";
            default: return "끔";
        }
    }

    /** 설정 창의 '이번 통화' 한 줄: 잡음 억제·자동 음량이 실제로 붙었는지, 녹음 장치가 폰 마이크로 떨어졌는지, 끊김 수. */
    static String fxStatusText(String mode, boolean ns, boolean agc, String avail, boolean fallback, int dropsTotal) {
        String a = avail == null ? "" : avail;
        StringBuilder t = new StringBuilder("이번 통화: ");
        if (wantNoiseSuppressor(mode)) t.append(ns ? "잡음 억제 켜짐" : a.contains("ns") ? "잡음 억제 못 켬" : "이 폰엔 잡음 억제 없음");
        else t.append("잡음 억제 끔");
        if (wantGainControl(mode)) t.append(" · ").append(agc ? "자동 음량 켜짐" : a.contains("agc") ? "자동 음량 못 켬" : "이 폰엔 자동 음량 없음");
        if (fallback) t.append(" · ⚠ 이어폰이 아니라 폰 마이크로 녹음 중");
        if (dropsTotal > 0) t.append(" · 소리 끊김 ").append(dropsTotal).append("번 (짐작)");
        return t.toString();
    }

    /** 녹음에 붙일 효과 묶음의 열쇠 — 바뀌면 효과를 떼고 다시 붙인다. */
    static String effectsKey(boolean aec, String noiseMode) {
        return (aec ? "aec" : "-") + "|" + noiseFx(noiseMode);
    }

    /** 상태 routedMic: OS 가 실제로 녹음에 배정한 장치 "bluetooth:Galaxy Buds2 Pro" (종류:제품명, 이름은 40자까지). */
    static String routedMicId(int type, String name) {
        String n = name == null ? "" : name.trim().replaceAll("[\\r\\n\\t]", " ");
        if (n.length() > 40) n = n.substring(0, 40);
        String k = micKind(type);
        if (k.isEmpty()) return n;
        return n.isEmpty() || "phone".equals(k) ? k : k + ":" + n;
    }

    /** 이어폰(블루투스·유선)으로 듣기로 했는데 OS 가 폰 마이크로 녹음하고 있으면 true (주머니 속에서 이어폰 통화 길이 풀린 경우). */
    static boolean micFallback(String wantedKind, String routedKind) {
        return ("bluetooth".equals(wantedKind) || "wired".equals(wantedKind)) && "phone".equals(routedKind);
    }

    /**
     * 녹음 소리에서 끊김을 세는 추정 진단 (상태 btDrops — 블루투스 패킷이 빠지면 소리가 0 으로 뚝 끊기거나 '딱' 튄다).
     * gap = 소리가 나던 중에 3~100ms 동안 정확히 0 인 구간 (앞뒤 소리가 커서 갑자기 끊긴 것 — 조용해지며 0 이 되는 이어폰의 잡음 문
     * 닫힘은 세지 않는다. 100ms 넘는 0 은 마이크를 쉰 것). click = 한 조각 안에서 바로 옆 소리 차이가 크고(9000) 그 조각의 평균 차이의
     * 8배 넘게 튐 (조각마다 한 번까지, 같은 조각에 gap 이 있으면 세지 않는다). 정확한 패킷 손실 수가 아니라 소리 모양으로 짐작한 수다.
     */
    static final class DropMeter {
        static final int GAP_MIN = 48, GAP_MAX = 1600, GAP_EDGE = 400;
        static final int CLICK_ABS = 9000, CLICK_RATIO = 8;
        private int zeroRun, lastSound, prev;
        private boolean seenSound, havePrev;
        private int gaps, clicks;

        /** 이 조각에서 찾은 끊김 수 (0~2). */
        int offer(short[] b, int n) {
            int found = 0, maxDiff = 0;
            long sumDiff = 0;
            int diffs = 0;
            for (int i = 0; i < n; i++) {
                int s = b[i];
                if (s == 0) {
                    zeroRun++;
                } else {
                    if (seenSound && zeroRun >= GAP_MIN && zeroRun <= GAP_MAX
                            && Math.max(Math.abs(lastSound), Math.abs(s)) >= GAP_EDGE) {
                        gaps++;
                        found++;
                    }
                    zeroRun = 0;
                    seenSound = true;
                    lastSound = s;
                }
                if (havePrev) {
                    int d = Math.abs(s - prev);
                    sumDiff += d;
                    diffs++;
                    if (d > maxDiff) maxDiff = d;
                }
                prev = s;
                havePrev = true;
            }
            if (found == 0 && diffs > 1 && maxDiff >= CLICK_ABS) {
                double mean = (double) (sumDiff - maxDiff) / (diffs - 1);
                if (maxDiff >= CLICK_RATIO * Math.max(mean, 1.0)) {
                    clicks++;
                    found++;
                }
            }
            return found;
        }

        /** 녹음을 멈췄다 다시 켤 때 (앞뒤를 잇지 않는다). 센 수는 그대로. */
        void restart() {
            zeroRun = 0;
            seenSound = false;
            havePrev = false;
        }

        int gaps() {
            return gaps;
        }

        int clicks() {
            return clicks;
        }

        int total() {
            return gaps + clicks;
        }
    }

    // ---------- 말하는 중 실시간 글자 (1.39, POST /api/stt/partial) ----------

    static final int PARTIAL_FIRST_MS = 1200;    // 말 시작 뒤 이만큼 지나야 처음 보낸다
    static final int PARTIAL_EVERY_MS = 1300;    // 그 뒤 이 간격으로 (앞 요청이 끝났을 때만)
    static final int PARTIAL_MAX_MS = 12_000;    // 길어지면 최근 12초만
    static final int PARTIAL_MIN_MS = 600;       // 이보다 짧은 녹음은 보내지 않는다
    static final int PARTIAL_CONNECT_MS = 3000, PARTIAL_READ_MS = 4000;
    static final int PARTIAL_TEXT_MAX = 400;

    /**
     * 지금 중간 글자를 보낼 때인지: 앞 요청이 아직 안 끝났으면(busy) 이번엔 건너뛴다 (밀리지 않게).
     * hearStart = 말이 시작된 때, lastSent = 이 말에서 마지막으로 보낸 때(0 = 아직).
     */
    static boolean partialDue(long now, long hearStart, long lastSent, boolean busy) {
        if (busy || hearStart <= 0 || now - hearStart < PARTIAL_FIRST_MS) return false;
        return lastSent <= 0 || now - lastSent >= PARTIAL_EVERY_MS;
    }

    /** /api/stt/partial 응답의 중간 글자. 200 이 아니거나 busy(서버가 앞 조각 처리 중)·못 읽으면 "". */
    static String partialText(int code, String body) {
        if (code != 200) return "";
        try {
            JSONObject o = new JSONObject(body == null ? "" : body);
            if (o.optBoolean("busy", false)) return "";
            String t = o.optString("text", "").replaceAll("\\s+", " ").trim();
            return t.length() > PARTIAL_TEXT_MAX ? t.substring(t.length() - PARTIAL_TEXT_MAX) : t;
        } catch (Exception e) {
            return "";
        }
    }

    // ---------- 폰 안 인식으로 중간 글자 (1.40, LivePreview) ----------

    static final long PREVIEW_SILENT_MS = 2000;  // 이만큼 길게 말했는데 글이 하나도 안 나오면 '조용한 말'로 센다
    static final long PREVIEW_PC_BACKUP_MS = 2000; // 폰 인식이 말 시작 뒤 이만큼 글을 안 주면 그 말은 PC 중간 인식도 함께
    // 1.41 시작 점검: 엔진이 넣어 준 소리를 정말 읽는지 (안 읽는 엔진은 마이크를 따로 열어 이 앱 녹음을 흔든다 — 1.40 실사용)
    static final int PROBE_BYTES = 32000;          // 파이프 크기 + 1초 분량을 넣어 본다 (작은 잡음)
    static final int PROBE_PROOF_BYTES = 9600;     // 파이프 크기보다 0.3초 이상 더 들어가면 = 엔진이 읽었다
    static final long PROBE_MS = 8000;             // 이 안에 못 읽으면 '안 읽음'
    static final long PROBE_BLIND_MS = 2500;       // 파이프 크기를 모를 때: 이만큼 새 녹음이 없으면 해 본다
    static final int PIPE_SMALL = 4096;            // 파이프를 이만큼 줄여 본다 (F_SETPIPE_SZ)

    /** 파이프 크기: 줄이기(set)·묻기(get) 결과 중 아는 값, 모르면 -1. */
    static int pipeCapacity(int set, int get) {
        if (set > 0) return set;
        return get > 0 ? get : -1;
    }

    /** 시작 점검 통과: 파이프 크기를 알면 그보다 0.3초 넘게 들어갔을 때, 모르면 새 녹음 없이 2.5초가 지났을 때. */
    static boolean probeRead(long written, int capacity, long elapsedMs, boolean countKnown) {
        if (capacity > 0) return written >= (long) capacity + PROBE_PROOF_BYTES;
        return !countKnown || elapsedMs >= PROBE_BLIND_MS;
    }

    /** 녹음 수가 늘었나 (우리 녹음이 켜고 꺼지지 않은 동안만 — 그 사이면 기준을 새로 잡는다). 모르면(-1) false. */
    static boolean recordingAdded(int base, int now) {
        return base >= 0 && now >= 0 && now > base;
    }

    /** 시작 점검에 넣는 아주 작은 잡음 (16비트 little-endian, 같은 값이 되풀이되지 않게). */
    static byte[] probeNoise(int bytes) {
        byte[] out = new byte[Math.max(0, bytes) & ~1];
        int x = 0x2545F491;
        for (int i = 0; i < out.length; i += 2) {
            x ^= x << 13;
            x ^= x >>> 17;
            x ^= x << 5;
            short v = (short) (x % 48); // -47..47
            out[i] = (byte) v;
            out[i + 1] = (byte) (v >> 8);
        }
        return out;
    }

    /** 인식 글에 깨진 글자(�)가 있다 — 망가진 소리를 Whisper 가 헛들었을 때 나온다 (1.40 실사용). 자비스에 보내지 않고 다시 묻는다. */
    static boolean garbled(String t) {
        return t != null && t.indexOf('\uFFFD') >= 0;
    }

    /** 미리보기 글에서 깨진 글자를 뺀다. */
    static String dropBad(String t) {
        return t == null ? "" : t.replace("\uFFFD", "").replaceAll("\\s+", " ").trim();
    }

    static final long PREVIEW_BLOCK_MS = 7L * 24 * 3600_000; // 엔진이 맞지 않으면 일주일 동안 PC 로만 (설정을 바꾸면 풀림)

    /**
     * 기기 안 인식의 한국어 지원: installed(받아져 있음) · pending(받는 중) · supported(받을 수 있음) · none(없음) ·
     * unknown(목록이 모두 비어 있음 — 엔진이 알려 주지 않음, 해 본다).
     */
    static String koreanSupport(java.util.List<String> installed, java.util.List<String> pending, java.util.List<String> supported) {
        if (hasKorean(installed)) return "installed";
        if (hasKorean(pending)) return "pending";
        if (hasKorean(supported)) return "supported";
        boolean empty = (installed == null || installed.isEmpty()) && (pending == null || pending.isEmpty())
                && (supported == null || supported.isEmpty());
        return empty ? "unknown" : "none";
    }

    private static boolean hasKorean(java.util.List<String> l) {
        if (l == null) return false;
        for (String s : l) {
            String t = s == null ? "" : s.trim().toLowerCase(java.util.Locale.ROOT).replace('_', '-');
            if (t.equals("ko") || t.startsWith("ko-") || t.equals("kor")) return true;
        }
        return false;
    }

    /**
     * 기기 안 인식 오류 중 '이 통화 동안 폰 인식은 그만'인 것의 이유 코드 (아니면 null). 숫자는 SpeechRecognizer.ERROR_*:
     * 1·2 네트워크(기기 안이 아니라는 뜻), 3 소리, 4 서버, 9 권한, 11 엔진 끊김, 12·13 한국어 없음.
     */
    static String previewError(int code) {
        switch (code) {
            case 1:
            case 2:
                return "network";
            case 3:
                return "audio";
            case 4:
            case 11:
                return "engine";
            case 9:
                return "permission";
            case 12:
            case 13:
                return "no-korean";
            default:
                return null;
        }
    }

    /** 한 번쯤은 그럴 수 있는 오류 (8 바쁨·10 요청 많음·14·15 확인 못 함). 5 취소·6 말 없음·7 못 알아들음은 세지 않는다. */
    static boolean previewSoftError(int code) {
        return code == 8 || code == 10 || code == 14 || code == 15;
    }

    /** PC 중간 인식을 보내도 되나: 폰 인식에 안 넣는 말이거나, 넣는데 2초가 지나도 폰 글이 없을 때 (첫 말에 엔진이 늦는 경우). */
    static boolean pcBackupDue(boolean phoneFeeding, boolean phoneGotText, long now, long hearStart) {
        if (!phoneFeeding) return true;
        return !phoneGotText && hearStart > 0 && now - hearStart >= PREVIEW_PC_BACKUP_MS;
    }

    /** 글을 한 번도 못 받은 채 오류가 3번이거나, 2초 넘는 말 두 번에 글이 하나도 없으면 폰 인식은 그만. */
    static boolean previewGiveUp(int softErrors, int texts, int silentUtterances) {
        if (texts > 0) return false;
        return softErrors >= 3 || silentUtterances >= 2;
    }

    /** 이 이유로 폰 인식이 안 됐으면 다음 통화부터 일주일 쉰다 (엔진 성질이라 다시 해도 같음). 한국어 없음 등은 매번 확인. */
    static boolean previewBlockWorthy(String why) {
        String b = previewBase(why);
        return "mic-taken".equals(b) || "not-reading".equals(b) || "audio".equals(b) || "network".equals(b);
    }

    /** 1.48: no-partials(글이 한 번도 안 나옴)는 그 통화만의 사정일 수 있다 (같이 돈 다른 인식기 등) — 이만큼 연달아일 때만 일주일 쉰다. */
    static final int PREVIEW_NP_STREAK = 3;

    /** 1.48: 일주일 쉴지 — 엔진 성질인 이유는 바로, no-partials 는 연달아 PREVIEW_NP_STREAK 번째 통화부터. */
    static boolean previewBlockWorthy(String why, int noPartialStreak) {
        if (previewBlockWorthy(why)) return true;
        return "no-partials".equals(previewBase(why)) && noPartialStreak >= PREVIEW_NP_STREAK;
    }

    /** 1.48 previewNote 의 이유 부분 ("no-partials[busy8x3;silent=0]" → "no-partials", "blocked:no-partials[…]" → "no-partials"). */
    static String previewBase(String note) {
        String t = note == null ? "" : note;
        if (t.startsWith("blocked:")) t = t.substring(8);
        int i = t.indexOf('[');
        return (i >= 0 ? t.substring(0, i) : t).trim();
    }

    /** 1.48: 이유 + 진단 ("no-partials" + "busy8x3;silent=0;rec=2" → "no-partials[busy8x3;silent=0;rec=2]"). */
    static String previewNoteWith(String why, String detail) {
        String w = why == null || why.isEmpty() ? "error" : why;
        return detail == null || detail.isEmpty() ? w : w + "[" + detail + "]";
    }

    /** 1.48: SpeechRecognizer.ERROR_* 의 짧은 이름 (previewNote·previewErrs 진단용). */
    static String previewErrName(int code) {
        switch (code) {
            case 1: return "net-timeout";
            case 2: return "network";
            case 3: return "audio";
            case 4: return "server";
            case 5: return "client";
            case 6: return "speech-timeout";
            case 7: return "no-match";
            case 8: return "busy";
            case 9: return "permission";
            case 10: return "too-many";
            case 11: return "disconnected";
            case 12: return "lang-unsupported";
            case 13: return "lang-unavailable";
            case 14: return "cannot-check";
            case 15: return "cannot-listen";
            default: return "err";
        }
    }

    /**
     * 1.48: 폰 인식이 이번 통화에서 받은 오류 수 → "busy8x3,no-match7x1" (오류 번호 순, 없으면 ""). counts[코드] = 횟수.
     * 바쁨(8)이 많으면 다른 인식기와 겹친 것, permission(9)이면 권한, audio(3)·client(5)면 마이크·엔진 쪽.
     */
    static String previewErrs(int[] counts) {
        StringBuilder t = new StringBuilder();
        for (int c = 0; counts != null && c < counts.length; c++) {
            if (counts[c] <= 0) continue;
            if (t.length() > 0) t.append(',');
            t.append(previewErrName(c)).append(c).append('x').append(counts[c]);
        }
        return t.toString();
    }

    /** 1.48: previewNote 의 [] 안 — 오류 수 · 글 없던 2초 넘는 말 수 · 폰 전체 녹음 수(우리 것 포함, 모르면 뺌). */
    static String previewDetail(int[] counts, int silent, int recordings) {
        String e = previewErrs(counts);
        StringBuilder t = new StringBuilder(e);
        if (t.length() > 0) t.append(';');
        t.append("silent=").append(Math.max(0, silent));
        if (recordings >= 0) t.append(";rec=").append(recordings);
        return t.toString();
    }

    /** 실시간 글자를 어디서: phone(폰 안 인식, 안 되면 pc) 또는 pc. */
    static String partialSource(String pref, boolean phonePossible, boolean blocked) {
        return "pc".equals(pref) || !phonePossible || blocked ? "pc" : "phone";
    }

    /** 설정 창·상태에 보일 이유 글. */
    static String previewNoteText(String note) {
        if (note == null || note.isEmpty()) return "";
        String why = previewBase(note);
        if (note.startsWith("blocked:")) {
            String t = previewNoteText(why);
            return t.isEmpty() ? "" : t + " (지난 통화에서 — 일주일 동안 PC 로, 실시간 글자 방식을 바꾸면 다시 시도)";
        }
        switch (why) {
            case "sdk": return "안드로이드 13 미만이라 폰 안 인식을 쓸 수 없어요";
            case "unavailable": return "이 폰에 기기 안 음성 인식이 없어요";
            case "no-korean": return "폰에 한국어 인식 데이터가 없어요 (아래 '받기')";
            case "mic-taken": return "폰 인식 엔진이 이어폰 소리를 받지 않고 마이크를 따로 열어서 PC 로 바꿨어요";
            case "not-reading": return "폰 인식 엔진이 이어폰 소리를 받지 않아 PC 로 바꿨어요";
            case "no-partials": return "폰 인식에서 글이 나오지 않아 PC 로 바꿨어요";
            case "off": return "";
            default: return "폰 인식이 안 돼서 PC 로 바꿨어요 (" + why + ")";
        }
    }

    /** 중간 글자 길이 없는 옛 사이트 (이번 통화 모드 동안 더 보내지 않는다). */
    static boolean partialUnsupported(int code) {
        return code == 404 || code == 405 || code == 501;
    }

    // ---------- PC 무료 Edge 뉴럴 목소리 (1.37, POST /api/tts) ----------

    static final int TTS_PART_MAX = 180;     // 한 번에 받는 글 (서버는 400자까지 — 첫 소리가 빨리 나오게 문장 단위로)
    static final int TTS_PART_MIN = 12;      // 이보다 짧은 문장은 다음 문장과 합친다 (요청 수를 줄이게)
    static final int TTS_MAX_BYTES = 3 << 20;

    /** 읽을 글을 문장 단위로 나눈다 (마침표·물음표·느낌표·줄바꿈 뒤). 짧은 문장은 합치고, 너무 긴 문장은 쉼표·띄어쓰기에서 자른다. */
    static java.util.List<String> sentences(String text, int max) {
        java.util.List<String> raw = new java.util.ArrayList<>();
        String t = text == null ? "" : text.replace('\r', '\n');
        StringBuilder cur = new StringBuilder();
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            cur.append(c);
            boolean end = c == '\n' || ((c == '.' || c == '?' || c == '!' || c == '。' || c == '？' || c == '！' || c == '…')
                    && (i + 1 >= t.length() || Character.isWhitespace(t.charAt(i + 1))));
            if (end) {
                raw.add(cur.toString().trim());
                cur.setLength(0);
            }
        }
        raw.add(cur.toString().trim());
        java.util.List<String> out = new java.util.ArrayList<>();
        StringBuilder acc = new StringBuilder();
        for (String r : raw) {
            if (r.isEmpty()) continue;
            if (acc.length() > 0 && acc.length() + 1 + r.length() > max) {
                cutLong(acc.toString(), max, out);
                acc.setLength(0);
            }
            if (acc.length() > 0) acc.append(' ');
            acc.append(r);
            if (acc.length() >= TTS_PART_MIN) {
                cutLong(acc.toString(), max, out);
                acc.setLength(0);
            }
        }
        if (acc.length() > 0) {
            if (!out.isEmpty() && out.get(out.size() - 1).length() + 1 + acc.length() <= max) {
                out.set(out.size() - 1, out.get(out.size() - 1) + " " + acc); // 끝에 남은 짧은 말은 앞 문장에
            } else {
                cutLong(acc.toString(), max, out);
            }
        }
        return out;
    }

    private static void cutLong(String s, int max, java.util.List<String> out) {
        String rest = s.trim();
        while (rest.length() > max) {
            int cut = Math.max(rest.lastIndexOf(", ", max), rest.lastIndexOf("，", max));
            if (cut < max / 3) cut = rest.lastIndexOf(' ', max);
            if (cut < max / 3) cut = max - 1;
            out.add(rest.substring(0, cut + 1).trim());
            rest = rest.substring(cut + 1).trim();
        }
        if (!rest.isEmpty()) out.add(rest);
    }

    /** POST /api/tts 본문: {"text": 글, "engine": "edge"}. 목소리는 서버에 저장된 값(edge_voice, 기본 선희)을 쓴다. */
    static String ttsBody(String text, String engine) {
        JSONObject o = new JSONObject();
        try {
            o.put("text", text == null ? "" : text);
            o.put("engine", engine == null || engine.isEmpty() ? "edge" : engine);
        } catch (Exception ignored) {
            // 값은 우리가 만든 것뿐
        }
        return o.toString();
    }

    /** /api/tts 답이 소리 파일인지 (200 + audio/* 또는 MP3·WAV 머리). 로그인 화면·오류 JSON 은 false. */
    static boolean isAudio(int code, String type, byte[] b) {
        if (code != 200 || b == null || b.length < 64) return false;
        String t = type == null ? "" : type.toLowerCase(Locale.ROOT);
        if (t.startsWith("audio/")) return true;
        if (t.contains("json") || t.contains("html") || t.startsWith("text/")) return false;
        boolean id3 = b[0] == 'I' && b[1] == 'D' && b[2] == '3';
        boolean sync = (b[0] & 0xff) == 0xff && (b[1] & 0xe0) == 0xe0;
        boolean riff = b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F';
        return id3 || sync || riff;
    }

    // ---------- WAV · base64 · /api/stt ----------

    /** 20ms 조각 → 16비트 little-endian 바이트 (1.40 폰 안 인식 통로에 넣는 모양 — WAV 의 data 와 같다). */
    static byte[] pcmBytes(short[] b, int n) {
        int m = b == null ? 0 : Math.max(0, Math.min(n, b.length));
        byte[] out = new byte[m * 2];
        for (int i = 0; i < m; i++) {
            out[i * 2] = (byte) b[i];
            out[i * 2 + 1] = (byte) (b[i] >> 8);
        }
        return out;
    }

    /** 16비트 모노 PCM(little-endian) → WAV 파일. */
    static byte[] wav(byte[] pcm, int rate) {
        ByteBuffer h = ByteBuffer.allocate(44 + pcm.length).order(ByteOrder.LITTLE_ENDIAN);
        h.put("RIFF".getBytes(StandardCharsets.US_ASCII)).putInt(36 + pcm.length).put("WAVE".getBytes(StandardCharsets.US_ASCII));
        h.put("fmt ".getBytes(StandardCharsets.US_ASCII)).putInt(16).putShort((short) 1).putShort((short) 1)
                .putInt(rate).putInt(rate * 2).putShort((short) 2).putShort((short) 16);
        h.put("data".getBytes(StandardCharsets.US_ASCII)).putInt(pcm.length).put(pcm);
        return h.array();
    }

    private static final char[] B64 = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/".toCharArray();

    static String base64(byte[] b) {
        StringBuilder s = new StringBuilder((b.length + 2) / 3 * 4);
        for (int i = 0; i < b.length; i += 3) {
            int n = (b[i] & 0xff) << 16 | (i + 1 < b.length ? (b[i + 1] & 0xff) << 8 : 0) | (i + 2 < b.length ? b[i + 2] & 0xff : 0);
            s.append(B64[n >> 18 & 63]).append(B64[n >> 12 & 63])
                    .append(i + 1 < b.length ? B64[n >> 6 & 63] : '=').append(i + 2 < b.length ? B64[n & 63] : '=');
        }
        return s.toString();
    }

    /** POST /api/stt 본문: {"audio": base64 WAV, "mime": "audio/wav"}. */
    static String sttBody(byte[] wavBytes) {
        return sttBody(wavBytes, "");
    }

    /** 1.42: 폰 안 인식 글이 있으면 phone_text 로 함께 (서버가 최종 글 고르기·발음 보정에 쓴다). */
    static String sttBody(byte[] wavBytes, String phoneText) {
        String ph = dropBad(phoneText);
        String extra = ph.isEmpty() ? "" : ",\"phone_text\":" + JSONObject.quote(ph);
        return "{\"audio\":\"" + base64(wavBytes) + "\",\"mime\":\"audio/wav\"" + extra + "}";
    }

    /** /api/stt 응답의 참·거짓 표시 (low_confidence·garbled). 없거나 못 읽으면 false. */
    static boolean sttFlag(String json, String key) {
        try {
            return new JSONObject(json == null ? "" : json).optBoolean(key, false);
        } catch (Exception e) {
            return false;
        }
    }

    // ---------- 1.42 자비스로 보낼 글 고르기 (PC 연락 창구 20261210-145552-server-174f) ----------

    static final int PHONE_PRIMARY_MIN = 3;          // 폰 인식 글이 글자(문자·숫자) 3개 이상이면 그대로 자비스에
    static final long PHONE_FINAL_WAIT_MS = 700;     // 말이 끝난 뒤 폰 인식의 마지막 글을 이만큼 기다린다 (안 오면 마지막 중간 글)

    /** 글자(문자·숫자) 수 — 빈칸·문장부호는 세지 않는다. */
    static int letters(String t) {
        if (t == null) return 0;
        int n = 0;
        for (int i = 0; i < t.length(); ) {
            int c = t.codePointAt(i);
            if (Character.isLetterOrDigit(c)) n++;
            i += Character.charCount(c);
        }
        return n;
    }

    /** 폰 인식 글을 PC 로 다시 받아 적지 않고 그대로 보낼 만큼인가 (3글자 이상, 깨진 글자 없음). */
    static boolean phonePrimary(String t) {
        return t != null && !garbled(t) && letters(t) >= PHONE_PRIMARY_MIN;
    }

    /** 자비스로 보낼 글을 고른 결과: action = use(보냄)·reask(다시 묻기)·silent(소음 — 조용히 다시 듣기). */
    static final class Final {
        final String action, text, src, reason, say;

        Final(String action, String text, String src, String reason, String say) {
            this.action = action;
            this.text = text == null ? "" : text;
            this.src = src;
            this.reason = reason;
            this.say = say == null ? "" : say;
        }
    }

    static final String SAY_GARBLED = "잘 못 알아들었어요. 다시 말씀해 주세요.";
    static final String SAY_LOW = "잘 못 들었어요. 조금 더 또렷하게 다시 말씀해 주세요.";

    /**
     * PC /api/stt 결과로 보낼 글을 고른다 (폰 글이 3글자 미만이거나 폰 인식을 안 쓴 말).
     *  - 깨짐(garbled·� — 또는 그 말 도중 엔진과 마이크가 겹침): 폰 글이 있으면 폰 글, 없으면 다시 묻기
     *  - low_confidence(작거나 짧은 소리): 폰 글이 있으면 폰 글, 서버 글이 없으면 조용히 다시 듣기, '그만' 같은 끝내기 말은 그대로,
     *    폰 인식이 듣고도 아무 글이 없었으면 다시 묻기, 폰 인식을 안 쓴 말(PC 방식)이면 예전처럼 서버 글
     *  - 그 밖: 서버 글, 서버 글이 비면 폰 글, 둘 다 없으면 조용히 다시 듣기 (소음)
     */
    static Final pickFinal(String serverText, boolean lowConf, boolean garbledFlag, String phoneText, boolean phoneActive) {
        String sv = serverText == null ? "" : serverText.trim();
        String ph = dropBad(phoneText);
        if (garbledFlag || garbled(sv)) {
            if (!ph.isEmpty()) return new Final("use", ph, "phone", "server_garbled", "");
            return new Final("reask", "", "", "reask_garbled", SAY_GARBLED);
        }
        if (lowConf) {
            if (!ph.isEmpty()) return new Final("use", ph, "phone", "server_low_confidence", "");
            if (sv.isEmpty()) return new Final("silent", "", "", "server_empty", "");
            if (isStop(sv)) return new Final("use", sv, "server", "server_low_confidence_stop", "");
            if (phoneActive) return new Final("reask", "", "", "reask_low_confidence", SAY_LOW);
            return new Final("use", sv, "server", "server_low_confidence_used", "");
        }
        if (!sv.isEmpty()) return new Final("use", sv, "server", "server_ok", "");
        if (!ph.isEmpty()) return new Final("use", ph, "phone", "server_empty_phone", "");
        return new Final("silent", "", "", "server_empty", "");
    }

    // ---------- 1.43 말끝 3초 기다리기·조각 합치기·즉시 전송 (PC 요청, 찰스님: "내 말을 끝까지 듣고 끝나면 3초 뒤에 보내 줘") ----------

    static final int END_SILENCE_DEFAULT_MS = 3000;   // 말 끝으로 볼 조용한 시간 (설정 창에서 바꿈)
    static final int[] END_SILENCE_CHOICES = {1500, 2000, 3000, 4000, 5000};
    static final int COUNTDOWN_FROM_MS = 500;          // 이만큼 조용해야 '⏱ N초 뒤 전송'을 보인다 (낱말 사이 숨은 세지 않게)
    static final int SEND_WORD_SILENCE_MS = 400;       // 말 끝 '보내'·'전송' 뒤 이만큼 조용하면 바로 보낸다 (낱말을 끝까지 말하게)
    static final int PC_PARTIAL_QUIET_MS = 1500;       // 이만큼 조용하면 PC 중간 인식을 더 보내지 않는다 (같은 소리)
    static final int PREVIEW_MAX_RESTARTS = 15;        // 한 말 안에서 폰 인식 엔진을 다시 켜는 횟수 한도
    static final int PREVIEW_RING_FRAMES = 100;        // 다시 켤 때 먼저 넣을 최근 소리 (2초)
    static final int RESUME_GAP_FRAMES = 30;           // 0.6초 넘게 쉰 곳을 '엔진이 끊은 쉼'으로 본다
    static final int RESUME_KEEP_FRAMES = 15;          // 그 쉼의 끝 0.3초부터 넣는다
    static final int RESUME_FALLBACK_FRAMES = 25;      // 쉼이 없으면 최근 0.5초만

    /** 설정값을 고를 수 있는 범위로 (1~8초, 모르는 값이면 기본 3초). */
    static int clampEndSilence(int ms) {
        if (ms <= 0) return END_SILENCE_DEFAULT_MS;
        return Math.max(1000, Math.min(8000, ms));
    }

    /** 설정 창 단추: 다음 선택지 (1.5 → 2 → 3 → 4 → 5 → 1.5초). */
    static int nextEndSilence(int ms) {
        for (int c : END_SILENCE_CHOICES) if (c > ms) return c;
        return END_SILENCE_CHOICES[0];
    }

    /** 설정 창 글: 1500 → "1.5", 3000 → "3". */
    static String secText(int ms) {
        return ms % 1000 == 0 ? String.valueOf(ms / 1000) : String.format(java.util.Locale.ROOT, "%.1f", ms / 1000.0);
    }

    /** 남은 초 (3·2·1) — 말 뒤로 0.5초 넘게 조용할 때만, 아니면 0. */
    static int countdownSec(int silentMs, int endMs) {
        if (silentMs < COUNTDOWN_FROM_MS) return 0;
        int remain = endMs - silentMs;
        return remain <= 0 ? 0 : (remain + 999) / 1000;
    }

    /**
     * 앞 조각 글에 다음 조각 글을 이어 붙인다 (공백 하나). 엔진을 다시 켤 때 겹친 앞머리 낱말(3개까지)은 한 번만.
     * 1.44: 다음 글이 앞 글 전체로 시작하면(엔진이 앞말까지 다시 준 경우) 다음 글만, 앞 글이 다음 글로 끝나면 앞 글만 (띄어쓰기·문장부호 무시).
     */
    static String joinText(String a, String b) {
        String x = a == null ? "" : a.trim(), y = b == null ? "" : b.trim();
        if (x.isEmpty()) return y;
        if (y.isEmpty()) return x;
        String nx = normText(x), ny = normText(y);
        if (!nx.isEmpty() && ny.startsWith(nx)) return y;
        if (!ny.isEmpty() && nx.endsWith(ny)) return x;
        String[] xs = x.split("\\s+"), ys = y.split("\\s+");
        for (int k = Math.min(3, Math.min(xs.length, ys.length)); k >= 1; k--) {
            boolean same = true;
            for (int i = 0; i < k && same; i++) same = xs[xs.length - k + i].equals(ys[i]);
            if (!same) continue;
            StringBuilder r = new StringBuilder(x);
            for (int i = k; i < ys.length; i++) r.append(' ').append(ys[i]);
            return r.toString();
        }
        return x + " " + y;
    }

    /**
     * 폰 인식 엔진을 다시 켤 때 최근 소리(voiced = 조각마다 말소리였는지, 오래된 것부터) 중 어디부터 넣을지.
     * 0.6초 넘게 쉰 가장 최근 쉼을 찾아 그 쉼의 끝 0.3초부터 (엔진이 이미 받아 적은 앞말은 다시 넣지 않고, 이어 말한 앞머리는 놓치지 않게).
     * 쉼이 없으면 최근 0.5초.
     */
    static int resumeFrom(boolean[] voiced) {
        int n = voiced == null ? 0 : voiced.length, run = 0;
        for (int i = n - 1; i >= 0; i--) {
            if (voiced[i]) {
                run = 0;
                continue;
            }
            if (++run >= RESUME_GAP_FRAMES) {
                int lastSilent = i + run - 1;
                return Math.max(0, lastSilent - RESUME_KEEP_FRAMES + 1);
            }
        }
        return Math.max(0, n - RESUME_FALLBACK_FRAMES);
    }

    // ---------- 1.44 앞말 지키기 (1.43 실사용 17:35: 세 조각을 쉬어 가며 말했는데 마지막 조각만 감 — mergedSegments=3) ----------
    // 이 폰의 인식 엔진은 숨 쉬는 틈에 onResults·오류 없이 중간 글만 처음부터 새로 쓴다 (앞말이 사라진 중간 글). 1.43 은 onResults·오류 때만
    // 조각을 모아서 그 앞말을 잃었다. 이제 쉼 뒤에 중간 글이 앞 글을 잇지 않고 새로 시작하면 앞 글을 먼저 모은다 (Merge).

    static final int RESET_PAUSE_FRAMES = 20;    // 0.4초 넘게 조용했다 다시 말하면 '쉼'으로 센다 (폰 인식 통로가 센다)
    static final long RESET_WINDOW_MS = 2500;    // 쉼 뒤 이 동안 오는 중간 글은 '새로 시작했나'를 본다 (엔진의 늦은 고침 글이 먼저 와도)
    static final long RESET_GAP_MS = 1200;       // 중간 글이 이만큼 안 오다가 오면 그것도 쉼으로 본다

    /** 비교용: 글자·숫자만 (띄어쓰기·문장부호 뺌). */
    static String normText(String t) {
        if (t == null) return "";
        StringBuilder b = new StringBuilder(t.length());
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (Character.isLetterOrDigit(c)) b.append(c);
        }
        return b.toString();
    }

    static int commonPrefix(String a, String b) {
        int n = Math.min(a.length(), b.length()), i = 0;
        while (i < n && a.charAt(i) == b.charAt(i)) i++;
        return i;
    }

    /**
     * 쉼(paused) 뒤에 온 중간 글(next)이 앞 중간 글(prev)을 잇지 않고 새로 시작했나 — 앞 글자 2개가 다르거나 앞 글의 60% 보다 짧아졌으면.
     * 쉼이 없으면(말하는 중 엔진의 고침 글) 늘 false. 앞 글이 2글자 미만이면 false.
     */
    static boolean partialReset(String prev, String next, boolean paused) {
        if (!paused) return false;
        String p = normText(prev), n = normText(next);
        if (p.length() < 2 || n.isEmpty()) return false;
        return commonPrefix(p, n) < 2 || n.length() * 10 < p.length() * 6;
    }

    /** 엔진 한 번(세션) 안에서 모은 앞 조각(sess) + 그 세션의 마지막 글(fin): 마지막 글이 앞 조각 전체로 시작하면 마지막 글만 (엔진이 전체를 준 경우). */
    static String joinSession(String sess, String fin) {
        String s = sess == null ? "" : sess.trim(), f = fin == null ? "" : fin.trim();
        if (f.isEmpty()) return s;
        if (s.isEmpty()) return f;
        String ns = normText(s), nf = normText(f);
        if (nf.length() >= ns.length() && commonPrefix(ns, nf) * 10 >= ns.length() * 8) return f;
        return joinText(s, f);
    }

    /**
     * 말 하나의 폰 인식 글 모으기 (LivePreview 가 메인 스레드에서 쓴다 — 안드로이드 없이 시험할 수 있게 여기 둔다).
     *  - merged: 끝난 엔진 세션들의 글, sess: 지금 세션에서 쉼 뒤 새로 시작해 모아 둔 앞 글, part: 지금 중간 글.
     *  - 화면·자비스로 보낼 글은 늘 merged + sess + part 를 이은 것 (앞말이 사라지지 않게).
     */
    static final class Merge {
        private String merged = "", sess = "", part = "";
        private final ArrayList<Integer> lens = new ArrayList<>();
        private int segs, lastPauses;
        private long window, lastAt;

        /** 새 말 (pauses = 지금 통로의 쉼 수). */
        void begin(int pauses) {
            merged = "";
            sess = "";
            part = "";
            lens.clear();
            segs = 0;
            lastPauses = pauses;
            window = 0;
            lastAt = 0;
        }

        /** 중간 글 t (pauses = 통로가 센 쉼 수, now = ms). 보일 글을 돌려준다. */
        String partial(String t, int pauses, long now) {
            if (pauses != lastPauses) {
                lastPauses = pauses;
                window = now + RESET_WINDOW_MS;
            }
            boolean paused = now < window || (lastAt > 0 && now - lastAt >= RESET_GAP_MS);
            lastAt = now;
            String x = t == null ? "" : t.trim();
            if (x.isEmpty()) return display();
            if (partialReset(part, x, paused)) { // 엔진이 앞말을 버리고 새로 쓰기 시작 — 앞 글을 모은다
                sess = joinText(sess, part);
                lens.add(letters(part));
                segs++;
                window = 0;
            }
            part = x;
            return display();
        }

        /** 엔진 세션이 끝났는데 말은 이어진다 (onResults·오류 — 엔진을 다시 켠다). t = 그 세션의 마지막 글 (비면 마지막 중간 글). */
        void sessionEnd(String t) {
            merged = joinText(merged, sessionText(t));
            sess = "";
            part = "";
        }

        /** 말이 끝났다: 자비스로 보낼 글 전체. t = 마지막 세션의 마지막 글 (비면 마지막 중간 글). */
        String finish(String t) {
            merged = joinText(merged, sessionText(t));
            sess = "";
            part = "";
            return merged;
        }

        private String sessionText(String t) {
            String fin = t == null || t.trim().isEmpty() ? part : t.trim();
            String all = joinSession(sess, fin);
            int add = letters(all) - letters(sess);
            if (!fin.isEmpty() && add > 0) {
                lens.add(add);
                segs++;
            }
            return all;
        }

        String display() {
            return joinText(merged, joinText(sess, part));
        }

        /** 조각 수 (모은 것 + 지금 중간 글). */
        int pieces() {
            return segs + (part.isEmpty() ? 0 : 1);
        }

        /** 조각별 글자 수 "12,18,24" (글은 없이 — 진단용). */
        String lengths() {
            StringBuilder b = new StringBuilder();
            for (int n : lens) b.append(b.length() == 0 ? "" : ",").append(n);
            if (!part.isEmpty()) b.append(b.length() == 0 ? "" : ",").append(letters(part));
            return b.toString();
        }
    }

    /**
     * 소리 크기(onRmsChanged dB)로 쉼을 센다 (1.46 — 일반 듣기는 녹음 조각이 없어 엔진이 주는 소리 크기로).
     * 바닥(가장 조용한 값, 1초에 0.3dB 씩 천천히 따라 올라감)보다 4dB 넘게 크면 말, 말한 뒤 0.4초 넘게 조용했다가 다시 말하면 쉼 한 번.
     * 엔진이 소리 크기를 안 주거나 늘 같은 값이면 쉼은 0 (그래도 Merge 의 '중간 글이 1.2초 넘게 안 오다 새로 시작' 규칙은 돈다).
     */
    static final class RmsPause {
        static final float SPEECH_DB = 4f, RISE_DB_PER_S = 0.3f;
        static final long PAUSE_MS = 400;
        private float floor = Float.NaN;
        private long quietSince, lastAt;
        private boolean spoke;
        private int pauses;

        int offer(float db, long now) {
            if (Float.isNaN(db) || Float.isInfinite(db)) return pauses;
            if (Float.isNaN(floor) || db < floor) floor = db;
            else if (lastAt > 0 && now > lastAt) floor += Math.min(db - floor, (now - lastAt) / 1000f * RISE_DB_PER_S);
            lastAt = now;
            if (db >= floor + SPEECH_DB) {
                if (spoke && quietSince > 0 && now - quietSince >= PAUSE_MS) pauses++;
                spoke = true;
                quietSince = 0;
            } else if (quietSince == 0) {
                quietSince = now;
            }
            return pauses;
        }

        int pauses() {
            return pauses;
        }
    }

    /**
     * 사이트의 듣기(일반 대화·호출어 — 1.46): 폰 인식 엔진이 숨 쉬는 틈에 onResults·오류 없이 중간 글을 처음부터 새로 쓰거나,
     * 빈 결과·'말 없음'으로 끝나 다시 들을 때 앞말이 사라지지 않게 한다 (통화 모드 1.44 의 Merge 를 엔진 한 번(회차)마다 쓴다).
     * 같은 중간 글이 또 오면 넘긴다 (중간 글이 바뀐 때를 기준으로 '1.2초 넘게 안 오다 새로 시작'을 잰다).
     */
    static final class ListenMerge {
        private final Merge m = new Merge();
        private final RmsPause p = new RmsPause();
        private String last = "";

        /** 엔진의 새 회차 (듣기 시작·다시 듣기). */
        void begin() {
            m.begin(p.pauses());
            last = "";
        }

        void level(float db, long now) {
            p.offer(db, now);
        }

        /** 중간 글 → 보일 글 (이 회차의 앞 조각 + 지금 조각). */
        String partial(String t, long now) {
            String x = t == null ? "" : t.trim();
            if (x.isEmpty() || x.equals(last)) return m.display();
            last = x;
            return m.partial(x, p.pauses(), now);
        }

        /** 회차가 결과로 끝남: 보낼 글 (앞 조각 + 마지막 글, 마지막 글이 비면 마지막 중간 글). 다음 회차를 새로 시작한다. */
        String end(String fin) {
            String all = m.finish(fin);
            begin();
            return all;
        }

        /** 회차가 결과 없이 끝남 ('말 없음'·오류): 남아 있던 글 (없으면 ""). 다음 회차를 새로 시작한다. */
        String pending() {
            return end("");
        }

        int pieces() {
            return m.pieces();
        }
    }

    private static final String[] SEND_OBJECTS = {"메일", "이메일", "문자", "메시지", "메세지", "카톡", "카카오", "톡", "답장", "답",
            "사진", "파일", "링크", "초대", "알림", "편지", "팩스", "견적", "보고", "자료", "결과", "이거", "그거", "저거", "이것", "그것",
            "저것", "내용", "연락", "디엠", "dm", "메모", "일정", "문서", "주소", "위치", "선물", "돈", "송금", "공유"};
    private static final String[] SEND_OBJECT_ENDS = {"을", "를", "에게", "한테", "께", "에", "로", "서", "고", "도", "해", "어", "아",
            "랑", "와", "과"};

    /** '보내'·'전송' 앞 낱말이 보낼 것·받을 사람·이어진 일이면 (메일 보내·철수한테 보내·정리해서 보내) — 업무 지시라 바로 보내기가 아니다. */
    static boolean sendObject(String prev) {
        String w = prev == null ? "" : prev.trim().toLowerCase(java.util.Locale.ROOT);
        if (w.isEmpty()) return true;
        for (String o : SEND_OBJECTS) if (w.startsWith(o)) return true;
        for (String e : SEND_OBJECT_ENDS) if (w.endsWith(e)) return true;
        return false;
    }

    /**
     * 말 끝의 '보내'·'전송' (바로 보내 달라는 말)이면 자비스에 보낼 글, 아니면 null.
     * 꼬리 낱말을 떼고 보낸다 — 단, 남는 말이 한 낱말뿐이면(예: '응 보내' — 자비스가 '보낼까요?' 물은 데 대한 답일 수 있다) 그대로.
     * '메일 보내'·'철수한테 보내'·'정리해서 보내'처럼 앞 낱말이 보낼 것·사람·이어진 일이면 업무 지시라 null (3초 기다림 그대로).
     * '보내' 하나만 말했으면 null.
     */
    static String sendTail(String text) {
        if (text == null) return null;
        String t = text.trim();
        int end = t.length();
        while (end > 0 && ".,!?~…。 ".indexOf(t.charAt(end - 1)) >= 0) end--;
        t = t.substring(0, end).trim();
        if (t.isEmpty()) return null;
        String[] w = t.split("\\s+");
        int n = w.length;
        if (n < 2 || !("보내".equals(w[n - 1]) || "전송".equals(w[n - 1]))) return null;
        if (sendObject(w[n - 2])) return null;
        if (n - 1 < 2) return t;
        StringBuilder r = new StringBuilder(w[0]);
        for (int i = 1; i < n - 1; i++) r.append(' ').append(w[i]);
        return r.toString();
    }

    /** window.urlappCallSendNow() 답: {"ok":true, "sent":바로 보냈나, "call":통화 모드인지, "phase":…}. */
    static String sendNowJson(boolean sent, boolean call, String phase) {
        JSONObject o = new JSONObject();
        try {
            o.put("ok", true);
            o.put("sent", sent);
            o.put("call", call);
            o.put("phase", phase == null || phase.isEmpty() ? "idle" : phase);
        } catch (Exception ignored) {
            // 값은 우리가 만든 것뿐
        }
        return o.toString();
    }

    /** /api/stt 응답에서 알아들은 글. 못 읽으면 "". */
    static String sttText(String json) {
        try {
            return new JSONObject(json == null ? "" : json).optString("text", "").trim();
        } catch (Exception e) {
            return "";
        }
    }

    /** /api/stt 가 실패했을 때 말해 줄 글 (사이트가 준 짧은 이유가 있으면 그것). */
    static String sttError(int code, String body) {
        String server = "";
        try {
            server = new JSONObject(body == null ? "" : body).optString("error", "").trim();
        } catch (Exception ignored) {
            // JSON 이 아님 (로그인 화면 등)
        }
        if (code == 401 || code == 403 || code == 302 || code == 303) return "자비스 로그인이 풀렸어요. 앱을 열어 다시 로그인해 주세요.";
        if (!server.isEmpty() && server.length() <= 80) return server;
        if (code == 503) return "PC 의 음성 인식을 지금 쓸 수 없어요.";
        if (code == 413) return "말이 너무 길었어요. 조금 짧게 말씀해 주세요.";
        if (code <= 0) return "자비스에 연결하지 못했어요. 인터넷을 확인해 주세요.";
        return "음성 인식에 실패했어요.";
    }

    static boolean loginLost(int code) {
        return code == 401 || code == 403 || code == 302 || code == 303;
    }

    /** 한 번 읽기의 한계 시간 (읽기 엔진이 끝을 알리지 않아도 '말하는 중'에 갇히지 않게): 20초 + 글자당 0.2초, 최대 10분. */
    static long speakLimitMs(String text) {
        int n = text == null ? 0 : text.length();
        return Math.min(600_000L, 20_000L + n * 200L);
    }

    // ---------- POST /api/urlapp/ask (1.33 — 숨은 웹 화면 대신 사이트에 바로 묻기) ----------

    /** 본문: {"text": 질문, "session": 같은 대화 표시(15분)}. */
    static String askBody(String text, String session) {
        return askBody(text, session, null);
    }

    /** 1.52: phone = 폰의 자비스 코치가 앱 제어를 받을 수 있음 (서버가 mobile_command 로 답할 수 있다). */
    static String askBody(String text, String session, JSONObject geo, boolean phone) {
        String b = askBody(text, session, geo);
        try {
            return phone ? new JSONObject(b).put("mobile_control_capable", true).toString() : b;
        } catch (Exception e) {
            return b;
        }
    }

    /** 1.52: 답에 든 앱 제어 일 (없으면 null). */
    static JSONObject askCommand(String json) {
        try {
            JSONObject o = new JSONObject(json == null ? "" : json);
            return o.has("ok") && !o.optBoolean("ok", true) ? null : o.optJSONObject("mobile_command");
        } catch (Exception e) {
            return null;
        }
    }

    /** 1.49: geo {lat, lon, accuracy} 가 있으면 같이 (길찾기·위치 단서가 있는 질문 — LocationOnce.forQuestion). */
    static String askBody(String text, String session, JSONObject geo) {
        JSONObject o = new JSONObject();
        try {
            o.put("text", text == null ? "" : text);
            if (session != null && !session.isEmpty()) o.put("session", session);
            if (geo != null && geo.has("lat") && geo.has("lon")) o.put("geo", geo);
        } catch (Exception ignored) {
            // 글만 넣는다
        }
        return o.toString();
    }

    /** 응답 {"ok": true, "text": 답, …} 에서 읽을 답. ok 가 false 거나 못 읽으면 "". */
    static String askText(String json) {
        try {
            JSONObject o = new JSONObject(json == null ? "" : json);
            if (o.has("ok") && !o.optBoolean("ok", true)) return "";
            String t = o.optString("text", "").trim();
            if (t.isEmpty()) t = o.optString("reply", "").trim();
            if (t.isEmpty()) t = o.optString("answer", "").trim();
            return t;
        } catch (Exception e) {
            return "";
        }
    }

    /** 사이트에 이 길(/api/urlapp/ask)이 없는 옛 서버 → 숨은 웹 화면으로 묻는다. */
    static boolean askMissing(int code) {
        return code == 404 || code == 405 || code == 501;
    }

    /** /api/urlapp/ask 실패 때 말해 줄 글. */
    static String askError(int code, String body) {
        String server = "";
        try {
            server = new JSONObject(body == null ? "" : body).optString("error", "").trim();
        } catch (Exception ignored) {
            // JSON 이 아님
        }
        if (loginLost(code)) return "자비스 로그인이 풀렸어요. 앱을 열어 다시 로그인해 주세요.";
        if (!server.isEmpty() && server.length() <= 80) return server;
        if (code <= 0) return "자비스에 연결하지 못했거나 답이 너무 늦어요.";
        if (code == 200) return "답을 받지 못했어요.";
        return "자비스가 답하지 못했어요.";
    }

    // ---------- 끝내는 말 ----------

    private static final Set<String> STOP = new HashSet<>(Arrays.asList(
            "그만", "그만해", "그만해줘", "그만할게", "그만하자", "그만그만", "이제그만", "됐어그만", "그만끊어",
            "통화종료", "통화종료해", "통화종료해줘", "통화종료할게", "통화끝", "통화끝내", "통화끝내줘", "통화끝낼게",
            "통화끊어", "통화끊어줘", "통화끊을게", "전화끊어", "전화끊어줘", "전화끊을게", "끊어", "끊어줘", "끊을게",
            "종료", "종료해", "종료해줘", "종료할게", "끝", "끝내", "끝내줘", "끝내자", "끝낼게",
            "stop", "hangup", "endcall", "endthecall"));

    /** 말 전체가 '그만 / 통화 종료' 같은 끝내는 말인지 (문장 속 낱말은 아님: "그만 좀 알려줘"는 질문). */
    static boolean isStop(String text) {
        if (text == null) return false;
        String s = text.toLowerCase(Locale.ROOT).replaceAll("[\\s\\p{P}\\p{S}]+", "");
        s = s.replaceFirst("^(헤이)?(자비스야|자비스|찰스야|찰스)", "");
        if (STOP.contains(s)) return true;
        return s.endsWith("요") && STOP.contains(s.substring(0, s.length() - 1));
    }

    /** 소리 모드가 전화(벨·통화·통화 거르기·통화 돌리기)인지 — 그러면 통화 모드를 끝낸다. 우리 통화 모드는 3(IN_COMMUNICATION). */
    static boolean phoneCall(int mode) {
        return mode == 1 || mode == 2 || mode == 4 || mode == 5;
    }

    // ---------- 마이크 ----------

    /** 녹음할 입력 장치: 이어폰 마이크(블루투스, 붙어 있을 때만) > 유선·USB 이어폰 > -1(폰이 고르는 기본 마이크). */
    static int pickInput(int[] types, String[] names, int btType, String btName) {
        if (btType > 0) {
            int any = -1;
            for (int i = 0; i < types.length; i++) {
                if (types[i] != btType) continue;
                if (btName != null && !btName.isEmpty() && btName.equals(names[i])) return i;
                if (any < 0) any = i;
            }
            if (any >= 0) return any;
        }
        for (int i = 0; i < types.length; i++) {
            if (types[i] == TYPE_WIRED_HEADSET || types[i] == TYPE_USB_HEADSET) return i;
        }
        return -1;
    }

    /** 실제로 녹음되는 장치의 종류: bluetooth | wired | phone | "" (모름). */
    static String micKind(int type) {
        if (type == TYPE_BLUETOOTH_SCO || type == TYPE_BLE_HEADSET) return "bluetooth";
        if (type == TYPE_WIRED_HEADSET || type == TYPE_USB_HEADSET || type == TYPE_USB_DEVICE) return "wired";
        if (type == TYPE_BUILTIN_MIC) return "phone";
        return type > 0 ? "other" : "";
    }

    /** 알림·사이트에 보일 마이크 이름 ("Galaxy Buds2 Pro (블루투스 이어폰)", "폰 마이크"). */
    static String micLabel(int type, String name) {
        String n = name == null ? "" : name.trim();
        if (n.length() > 40) n = n.substring(0, 40);
        switch (micKind(type)) {
            case "bluetooth":
                return n.isEmpty() ? "블루투스 이어폰" : n + " (블루투스 이어폰)";
            case "wired":
                return n.isEmpty() ? "유선 이어폰" : n + " (유선 이어폰)";
            case "phone":
                return "폰 마이크";
            default:
                return n;
        }
    }

    // ---------- 상태 글 ----------

    static String phaseName(int p) {
        switch (p) {
            case STARTING: return "starting";
            case LISTENING: return "listening";
            case HEARING: return "hearing";
            case THINKING: return "thinking";
            case SPEAKING: return "speaking";
            default: return "off";
        }
    }

    static String phaseText(int p) {
        switch (p) {
            case STARTING: return "연결하는 중";
            case LISTENING: return "듣는 중";
            case HEARING: return "듣는 중 (말씀하시는 중)";
            case THINKING: return "생각하는 중";
            case SPEAKING: return "말하는 중";
            default: return "꺼짐";
        }
    }

    /** 통화 모드가 끝난 이유 → 사람이 읽을 글. */
    static String reasonText(String reason) {
        switch (reason == null ? "" : reason) {
            case "user": return "통화 종료를 눌렀어요.";
            case "voice": return "'그만'이라고 하셔서 끝냈어요.";
            case "phone-call": return "전화가 와서 끝냈어요.";
            case "focus": return "다른 앱이 통화(소리)를 가져가서 끝냈어요.";
            case "bt-lost": return "이어폰 연결이 끊겨서 끝냈어요.";
            case "bt-off": return "이어폰 마이크를 꺼서 끝냈어요.";
            case "idle": return "30분 동안 말씀이 없어서 끝냈어요 (배터리).";
            case "login": return "자비스 로그인이 풀려서 끝냈어요. 앱을 열어 로그인해 주세요.";
            case "stt-failed": return "음성 인식이 계속 안 돼서 끝냈어요.";
            case "mic-failed": return "마이크를 열지 못했어요 (다른 앱이 쓰는 중일 수 있어요).";
            case "no-permission": return "마이크 권한이 필요해요.";
            case "start-failed": return "통화 모드를 시작하지 못했어요. 앱을 연 채로 다시 켜 주세요.";
            case "background": return "앱 화면이 보일 때만 켤 수 있어요.";
            case "system": return "폰이 통화 모드를 껐어요.";
            default: return "";
        }
    }
}
