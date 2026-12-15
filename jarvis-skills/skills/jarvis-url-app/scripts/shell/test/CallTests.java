package app.jarvis.urlapp;

// 이어폰 통화 모드(--call-mode) 순수 계산 시험 (PC 자바, 안드로이드 없이): 말 구간 찾기·WAV·base64·/api/stt 요청과 응답·
// 끝내는 말·마이크 고르기·상태 글, /api/urlapp/ask 요청과 응답·말하는 중 한계 시간·말하기 볼륨 (1.33).
//   javac -cp json.jar:android.jar -d out shell/CallAudio.java shell/TtsVolume.java shell/test/CallTests.java
//   java -cp json.jar:out app.jarvis.urlapp.CallTests

import org.json.JSONObject;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Random;

public class CallTests {
    static int ok = 0, fail = 0;

    static void check(String label, boolean cond, Object detail) {
        if (cond) ok++;
        else fail++;
        System.out.println("  [" + (cond ? "통과" : "실패") + "] " + label + (cond ? "" : " — " + detail));
    }

    static final int R = CallAudio.RATE, F = CallAudio.FRAME;

    /** 20ms 조각들: amp 크기의 사인파(말 흉내) 또는 작은 잡음. */
    static short[] frame(double amp, int idx, Random rnd) {
        short[] f = new short[F];
        for (int i = 0; i < F; i++) {
            double t = (double) (idx * F + i) / R;
            double v = amp > 0 ? amp * Math.sin(2 * Math.PI * 220 * t) : 0;
            v += rnd.nextGaussian() * 25; // 조용한 방의 잡음
            f[i] = (short) Math.max(-32768, Math.min(32767, Math.round(v)));
        }
        return f;
    }

    /** ms 동안 넣고, 나온 말들(마지막 것)을 돌려준다. hearingSeen[0] 은 듣는 중이 한 번이라도 있었는지. */
    static byte[] feed(CallAudio.Vad v, double amp, int ms, int[] idx, Random rnd, boolean[] hearingSeen, int[] outs) {
        byte[] last = null;
        for (int k = 0; k < ms / 20; k++) {
            byte[] o = v.offer(frame(amp, idx[0]++, rnd), F);
            if (v.hearing() && hearingSeen != null) hearingSeen[0] = true;
            if (o != null) {
                last = o;
                if (outs != null) outs[0]++;
            }
        }
        return last;
    }

    /** ms 동안 넣고, 끼어들기가 일어난 시각(이번 호출 안에서 ms, 없으면 -1)을 돌려준다. */
    static int bargeFeed(CallAudio.Barge g, double amp, int ms, int[] idx, Random rnd) {
        for (int k = 0; k < ms / 20; k++) {
            if (g.offer(frame(amp, idx[0]++, rnd), F)) return (k + 1) * 20;
        }
        return -1;
    }

    static boolean tryBegin(CallAudio.Vad v) {
        try {
            v.begin(null, 0);
            v.reset();
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    public static void main(String[] args) {
        Random rnd = new Random(7);

        System.out.println("말 구간 찾기 (VAD)");
        {
            CallAudio.Vad v = new CallAudio.Vad(R);
            int[] idx = {0};
            int[] outs = {0};
            boolean[] seen = {false};
            feed(v, 0, 1000, idx, rnd, seen, outs);
            check("조용하면 아무것도 안 나오고 듣는 중도 아님", outs[0] == 0 && !seen[0], outs[0]);
            byte[] during = feed(v, 3000, 1200, idx, rnd, seen, outs);
            check("말하는 동안은 '듣는 중'이고 아직 안 끝남", seen[0] && v.hearing() && during == null, v.hearing());
            byte[] utt = feed(v, 0, 1200, idx, rnd, null, outs);
            check("0.9초 조용하면 말 하나가 끝난다", utt != null && outs[0] == 1 && !v.hearing(), outs[0]);
            double sec = utt == null ? 0 : utt.length / 2.0 / R;
            check("말 앞 0.3초 + 말 1.2초 + 뒤 0.3초 안팎 (1.4~1.9초)", sec >= 1.4 && sec <= 1.9, sec);
            // 앞부분에 말 시작 전 조용한 소리가 들어 있다 (첫 음절이 잘리지 않게)
            short first = utt == null ? 0 : (short) ((utt[0] & 0xff) | utt[1] << 8);
            check("앞머리는 말 전 조용한 부분부터", Math.abs(first) < 400, first);
        }
        {
            CallAudio.Vad v = new CallAudio.Vad(R);
            int[] idx = {0};
            int[] outs = {0};
            feed(v, 0, 600, idx, rnd, null, outs);
            feed(v, 3000, 100, idx, rnd, null, outs); // 톡 (0.1초)
            byte[] o = feed(v, 0, 1200, idx, rnd, null, outs);
            check("0.1초짜리 톡 소리는 말로 보지 않는다", o == null && outs[0] == 0, outs[0]);
            feed(v, 3000, 40, idx, rnd, null, outs);
            check("0.04초(2조각)는 말 시작도 아님", !v.hearing(), v.hearing());
        }
        {
            CallAudio.Vad v = new CallAudio.Vad(R);
            int[] idx = {0};
            int[] outs = {0};
            byte[] o = feed(v, 2500, 800, idx, rnd, null, outs);
            check("처음 조각부터 말이어도 시작으로 잡는다 (기준을 300 으로 묶음)", v.hearing() || o != null, v.floor());
        }
        {
            CallAudio.Vad v = new CallAudio.Vad(R);
            int[] idx = {0};
            int[] outs = {0};
            feed(v, 0, 500, idx, rnd, null, outs);
            byte[] o = feed(v, 3000, 15_600, idx, rnd, null, outs);
            check("15초가 넘으면 끊어서 보낸다", o != null && outs[0] == 1 && Math.abs(o.length / 2.0 / R - 15.0) < 0.1,
                    o == null ? -1 : o.length / 2.0 / R);
            boolean[] seen = {false};
            int before = outs[0];
            feed(v, 3000, 3000, idx, rnd, seen, outs);
            check("15초 내내 같은 소리(차 소음 등)면 그 크기를 소음으로 보고 다시 열지 않는다", !seen[0] && outs[0] == before, v.floor());
        }
        {
            CallAudio.Vad v = new CallAudio.Vad(R);
            int[] idx = {0};
            feed(v, 0, 400, idx, rnd, null, null);
            feed(v, 3000, 300, idx, rnd, null, null);
            boolean was = v.hearing();
            v.reset();
            check("reset 하면 듣던 말을 버린다", was && !v.hearing(), was);
            byte[] o = feed(v, 0, 1200, idx, rnd, null, null);
            check("버린 뒤 조용하면 아무것도 안 나온다", o == null, "");
        }

        System.out.println("WAV · base64 · /api/stt");
        {
            byte[] pcm = new byte[] {1, 2, 3, 4, 5, 6};
            byte[] w = CallAudio.wav(pcm, R);
            ByteBuffer b = ByteBuffer.wrap(w).order(ByteOrder.LITTLE_ENDIAN);
            String riff = new String(w, 0, 4, StandardCharsets.US_ASCII), wave = new String(w, 8, 4, StandardCharsets.US_ASCII);
            String fmt = new String(w, 12, 4, StandardCharsets.US_ASCII), data = new String(w, 36, 4, StandardCharsets.US_ASCII);
            check("머리말 44바이트 + PCM", w.length == 44 + pcm.length, w.length);
            check("RIFF·WAVE·fmt·data", riff.equals("RIFF") && wave.equals("WAVE") && fmt.equals("fmt ") && data.equals("data"), riff + wave + fmt + data);
            check("RIFF 크기 = 36 + 데이터", b.getInt(4) == 36 + pcm.length, b.getInt(4));
            check("PCM·모노·16kHz·초당 32000바이트·블록 2·16비트", b.getInt(16) == 16 && b.getShort(20) == 1 && b.getShort(22) == 1
                    && b.getInt(24) == 16000 && b.getInt(28) == 32000 && b.getShort(32) == 2 && b.getShort(34) == 16, "");
            check("데이터 크기·내용", b.getInt(40) == pcm.length && w[44] == 1 && w[49] == 6, b.getInt(40));
        }
        {
            boolean same = true;
            String bad = "";
            for (int n = 0; n <= 10 && same; n++) {
                byte[] x = new byte[n];
                rnd.nextBytes(x);
                same = Base64.getEncoder().encodeToString(x).equals(CallAudio.base64(x));
                if (!same) bad = n + ": " + CallAudio.base64(x);
            }
            byte[] big = new byte[100_003];
            rnd.nextBytes(big);
            check("base64 가 자바 표준과 같다 (0~10바이트·10만 바이트)", same && Base64.getEncoder().encodeToString(big).equals(CallAudio.base64(big)), bad);
        }
        {
            byte[] w = CallAudio.wav(new byte[640], R);
            JSONObject o = new JSONObject(CallAudio.sttBody(w));
            byte[] back = Base64.getDecoder().decode(o.getString("audio"));
            check("요청 본문 {audio: base64 WAV, mime: audio/wav}", "audio/wav".equals(o.getString("mime")) && java.util.Arrays.equals(back, w)
                    && o.length() == 2, o.keySet());
            int fiveMin = (int) (CallAudio.Vad.MAX_MS / 1000.0 * R * 2 + 44);
            check("15초 말도 서버 한도(디코드 4MB) 안 — base64 는 약 " + (fiveMin * 4 / 3 / 1024) + "KB", fiveMin < 4_000_000, fiveMin);
            check("응답의 글 (앞뒤 공백 없앰)", "오늘 일정 알려줘".equals(CallAudio.sttText("{\"text\":\" 오늘 일정 알려줘 \",\"seconds\":1.2}")), "");
            check("응답이 JSON 이 아니거나 글이 없으면 빈 글", CallAudio.sttText("<html>").isEmpty() && CallAudio.sttText("{}").isEmpty()
                    && CallAudio.sttText(null).isEmpty(), "");
            check("401(로그인 필요)은 로그인 안내", CallAudio.sttError(401, "{\"error\":\"로그인이 필요합니다.\",\"login\":true}").contains("로그인")
                    && CallAudio.loginLost(401) && CallAudio.loginLost(302) && !CallAudio.loginLost(503), "");
            check("서버가 준 짧은 이유는 그대로", "음성 인식을 쓸 수 없어요".equals(CallAudio.sttError(503, "{\"error\":\"음성 인식을 쓸 수 없어요\"}")), "");
            check("이유가 없으면 상태 코드별 글", CallAudio.sttError(503, "").contains("PC") && CallAudio.sttError(0, "").contains("연결")
                    && CallAudio.sttError(413, "").contains("길") && !CallAudio.sttError(500, "x").isEmpty(), "");
            check("너무 긴 서버 글은 쓰지 않는다", CallAudio.sttError(400, "{\"error\":\"" + "가".repeat(120) + "\"}").length() < 60, "");
        }

        System.out.println("끝내는 말");
        for (String s : new String[] {"그만", "그만.", "그만!", "통화 종료", "통화 종료해 줘", "자비스, 그만", "그만해요", "끊어 줘",
                "통화 끝", "전화 끊어", "종료", "끝.", "Stop!", "hang up"}) {
            check("끝냄: " + s, CallAudio.isStop(s), "");
        }
        for (String s : new String[] {"그만 좀 알려줘", "오늘 일정 알려줘", "통화 종료 시간이 언제야", "끝말잇기 하자", "종료된 회의 정리해줘", "", null}) {
            check("끝내지 않음: " + s, !CallAudio.isStop(s), "");
        }

        System.out.println("마이크 고르기");
        final int SCO = CallAudio.TYPE_BLUETOOTH_SCO, BLE = CallAudio.TYPE_BLE_HEADSET, BUILTIN = CallAudio.TYPE_BUILTIN_MIC,
                WIRED = CallAudio.TYPE_WIRED_HEADSET, USB = CallAudio.TYPE_USB_HEADSET, TEL = 18;
        check("붙은 이어폰과 같은 이름의 블루투스 입력", CallAudio.pickInput(new int[] {BUILTIN, SCO, SCO}, new String[] {"SM-F956N", "Buds A", "Buds B"},
                SCO, "Buds B") == 2, "");
        check("이름이 달라도 같은 종류면 그것", CallAudio.pickInput(new int[] {BUILTIN, BLE}, new String[] {"SM-F956N", "Buds3"}, BLE, "Galaxy Buds3 Pro") == 1, "");
        check("블루투스가 붙지 않았으면 블루투스 입력을 고르지 않는다 (유선 이어폰)",
                CallAudio.pickInput(new int[] {BUILTIN, SCO, WIRED}, new String[] {"p", "b", "w"}, 0, "") == 2, "");
        check("USB 헤드셋도 유선으로", CallAudio.pickInput(new int[] {BUILTIN, USB}, new String[] {"p", "u"}, 0, "") == 1, "");
        check("폰 마이크·통화 입력만 있으면 -1 (폰이 고르는 기본)", CallAudio.pickInput(new int[] {BUILTIN, TEL}, new String[] {"p", "t"}, 0, "") == -1
                && CallAudio.pickInput(new int[0], new String[0], SCO, "x") == -1, "");
        check("종류 숫자가 AudioDeviceInfo 와 같음", SCO == 7 && BLE == 26 && BUILTIN == 15 && WIRED == 3 && USB == 22
                && CallAudio.TYPE_USB_DEVICE == 11, "");
        check("마이크 종류", "bluetooth".equals(CallAudio.micKind(SCO)) && "bluetooth".equals(CallAudio.micKind(BLE))
                && "wired".equals(CallAudio.micKind(WIRED)) && "phone".equals(CallAudio.micKind(BUILTIN))
                && "".equals(CallAudio.micKind(0)) && "other".equals(CallAudio.micKind(TEL)), "");
        check("마이크 이름", "Galaxy Buds3 Pro (블루투스 이어폰)".equals(CallAudio.micLabel(SCO, " Galaxy Buds3 Pro "))
                && "폰 마이크".equals(CallAudio.micLabel(BUILTIN, "SM-F956N")) && "유선 이어폰".equals(CallAudio.micLabel(WIRED, ""))
                && "".equals(CallAudio.micLabel(0, "")), CallAudio.micLabel(SCO, " Galaxy Buds3 Pro "));

        System.out.println("전화 · 상태 글");
        check("벨·통화·통화 거르기·돌리기면 전화", CallAudio.phoneCall(1) && CallAudio.phoneCall(2) && CallAudio.phoneCall(4) && CallAudio.phoneCall(5), "");
        check("보통·우리 통화 모드(3)는 전화 아님", !CallAudio.phoneCall(0) && !CallAudio.phoneCall(3), "");
        boolean names = true;
        for (int p = CallAudio.OFF; p <= CallAudio.SPEAKING; p++) names &= !CallAudio.phaseName(p).isEmpty() && !CallAudio.phaseText(p).isEmpty();
        check("단계 이름·글", names && "listening".equals(CallAudio.phaseName(CallAudio.LISTENING)) && "off".equals(CallAudio.phaseName(99)), "");
        boolean reasons = true;
        for (String r : new String[] {"user", "voice", "phone-call", "focus", "bt-lost", "bt-off", "idle", "login", "stt-failed",
                "mic-failed", "no-permission", "start-failed", "background", "system"}) {
            reasons &= !CallAudio.reasonText(r).isEmpty();
        }
        check("끝난 이유 글 (모든 이유)", reasons && CallAudio.reasonText("").isEmpty() && CallAudio.reasonText(null).isEmpty(), "");

        System.out.println("POST /api/urlapp/ask (1.33)");
        JSONObject ab = new JSONObject(CallAudio.askBody("오늘 일정 알려줘", "abc123"));
        check("묻기 본문 {text, session}", "오늘 일정 알려줘".equals(ab.optString("text")) && "abc123".equals(ab.optString("session")), ab);
        check("세션이 없으면 text 만", !new JSONObject(CallAudio.askBody("hi", "")).has("session")
                && !new JSONObject(CallAudio.askBody("hi", null)).has("session"), "");
        check("따옴표·줄바꿈도 JSON 으로", "a\"b\nc".equals(new JSONObject(CallAudio.askBody("a\"b\nc", "s")).optString("text")), "");
        check("답 읽기 {ok:true, text}", "오후 3시 회의가 있어요.".equals(
                CallAudio.askText("{\"ok\":true,\"text\":\" 오후 3시 회의가 있어요. \",\"conversation_id\":\"c1\"}")), "");
        check("ok:false 면 답 없음", CallAudio.askText("{\"ok\":false,\"text\":\"x\"}").isEmpty(), "");
        check("reply·answer 이름도 읽음", "r".equals(CallAudio.askText("{\"reply\":\"r\"}")) && "a".equals(CallAudio.askText("{\"answer\":\"a\"}")), "");
        check("JSON 아님·빈 글이면 \"\"", CallAudio.askText("<html>").isEmpty() && CallAudio.askText(null).isEmpty()
                && CallAudio.askText("{\"ok\":true,\"text\":\"\"}").isEmpty(), "");
        check("옛 사이트(404·405·501)는 숨은 웹 화면으로", CallAudio.askMissing(404) && CallAudio.askMissing(405) && CallAudio.askMissing(501)
                && !CallAudio.askMissing(500) && !CallAudio.askMissing(401) && !CallAudio.askMissing(0), "");
        check("묻기 실패 글: 로그인 풀림", CallAudio.askError(401, "{\"error\":\"로그인이 필요합니다.\"}").contains("로그인이 풀렸")
                && CallAudio.askError(302, "").contains("로그인"), "");
        check("묻기 실패 글: 사이트의 짧은 이유 그대로", "PC 가 바빠요.".equals(CallAudio.askError(500, "{\"error\":\"PC 가 바빠요.\"}")), "");
        check("묻기 실패 글: 연결·시간 초과·빈 답", CallAudio.askError(0, "").contains("늦어요") && CallAudio.askError(200, "{}").contains("받지 못")
                && CallAudio.askError(502, "<html>").contains("답하지 못"), "");
        check("긴 사이트 오류는 대신 짧게", CallAudio.askError(500, "{\"error\":\"" + "가".repeat(81) + "\"}").length() < 40, "");

        System.out.println("말하는 중 한계 시간");
        check("짧은 말 20초+", CallAudio.speakLimitMs("") == 20_000 && CallAudio.speakLimitMs(null) == 20_000
                && CallAudio.speakLimitMs("가나다") == 20_600, CallAudio.speakLimitMs("가나다"));
        check("긴 답도 넉넉히 (500자 → 2분)", CallAudio.speakLimitMs("가".repeat(500)) == 120_000, "");
        check("최대 10분", CallAudio.speakLimitMs("가".repeat(100_000)) == 600_000, "");

        System.out.println("말하기 볼륨 (TtsVolume)");
        check("기본 70%·범위 10~100%", TtsVolume.DEFAULT == 0.70f && TtsVolume.MIN == 0.10f && TtsVolume.MAX == 1.0f, "");
        check("0.1~1.0 그대로", TtsVolume.parse(0.75) == 0.75f && TtsVolume.parse(1.0) == 1.0f && TtsVolume.parse(0.1) == 0.1f, TtsVolume.parse(0.75));
        check("1 넘고 100 이하면 퍼센트", TtsVolume.parse(65) == 0.65f && TtsVolume.parse(100) == 1.0f && TtsVolume.parse(10) == 0.1f, TtsVolume.parse(65));
        check("너무 작으면 10%로", TtsVolume.parse(0.01) == 0.1f && TtsVolume.parse(0.05) == 0.1f, "");
        check("쓸 수 없는 값은 -1 (저장 안 함)", TtsVolume.parse(0) == -1f && TtsVolume.parse(-0.5) == -1f && TtsVolume.parse(Double.NaN) == -1f
                && TtsVolume.parse(Double.POSITIVE_INFINITY) == -1f && TtsVolume.parse(150) == -1f, "");
        check("소수 둘째 자리로", TtsVolume.parse(0.6666) == 0.67f, TtsVolume.parse(0.6666));
        check("보통 소리: 저장한 값 그대로", TtsVolume.gain(0.7f, false, 1.0f) == 0.7f && TtsVolume.gain(1.0f, false, 0.9f) == 1.0f, "");
        check("통화 소리 + 통화 음량 80% 이상이면 ×0.7", TtsVolume.gain(0.7f, true, 0.8f) == 0.49f && TtsVolume.gain(1.0f, true, 1.0f) == 0.7f,
                TtsVolume.gain(0.7f, true, 0.8f));
        check("통화 소리 + 통화 음량 보통이면 그대로", TtsVolume.gain(0.7f, true, 0.6f) == 0.7f && TtsVolume.gain(0.7f, true, 0f) == 0.7f, "");
        check("이상한 저장값은 기본 70%", TtsVolume.gain(Float.NaN, false, 0) == 0.7f && TtsVolume.gain(0f, false, 0) == 0.7f
                && TtsVolume.gain(5f, false, 0) == 1.0f, "");
        check("가장 작아도 0.07 (아주 안 들리지는 않게)", TtsVolume.gain(0.1f, true, 1f) == 0.07f, TtsVolume.gain(0.1f, true, 1f));
        check("크다 = 80% 이상", TtsVolume.loud(0.8f) && TtsVolume.loud(1f) && !TtsVolume.loud(0.79f) && !TtsVolume.loud(Float.NaN), "");
        check("퍼센트 글", TtsVolume.percent(0.7f) == 70 && TtsVolume.percent(0.65f) == 65, "");

        System.out.println("말로 끼어들기 (1.36, Barge)");
        {
            int[] idx = {0};
            CallAudio.Barge g = new CallAudio.Barge(R, true, 30);
            int firedAt = bargeFeed(g, 4000, 400, idx, rnd); // 읽기 시작 0.4초는 크게 튀어도 안 본다
            check("읽기 시작 0.4초는 판단하지 않는다", firedAt < 0, firedAt);
            g = new CallAudio.Barge(R, true, 30);
            firedAt = bargeFeed(g, 300, 2400, idx, rnd); // 에코가 남은 자기 목소리 (rms 약 210)
            check("작은 울림(자기 목소리)에는 끊지 않는다", firedAt < 0 && g.threshold() >= CallAudio.Barge.MIN_STRONG, g.threshold());
            firedAt = bargeFeed(g, 3000, 600, idx, rnd);
            check("말(rms 약 2100)이 0.35초 이어지면 끼어들기 (0.34~0.38초)", firedAt >= 340 && firedAt <= 380, firedAt);
            check("앞부분 0.5초를 들고 있다", g.pre().size() == 25 && g.pre().get(24).length == F, g.pre().size());
            check("말로 본 길이 = 0.35초 안팎", g.voicedSamples() >= R * 340L / 1000 && g.voicedSamples() <= R * 380L / 1000, g.voicedSamples());

            g = new CallAudio.Barge(R, true, 30);
            bargeFeed(g, 300, 600, idx, rnd);
            firedAt = bargeFeed(g, 3000, 200, idx, rnd);
            int quiet = bargeFeed(g, 300, 400, idx, rnd);
            check("0.2초 짧은 소리(기침·톡)는 끼어들기 아님", firedAt < 0 && quiet < 0, firedAt);

            g = new CallAudio.Barge(R, true, 30);
            bargeFeed(g, 300, 600, idx, rnd);
            int a = bargeFeed(g, 3000, 200, idx, rnd), b = bargeFeed(g, 0, 20, idx, rnd), c = bargeFeed(g, 3000, 200, idx, rnd);
            check("말 사이 0.02초 틈은 이어진 것으로 본다", a < 0 && b < 0 && c >= 0, c);
            g = new CallAudio.Barge(R, true, 30);
            bargeFeed(g, 300, 600, idx, rnd);
            a = bargeFeed(g, 3000, 200, idx, rnd);
            b = bargeFeed(g, 0, 60, idx, rnd);
            c = bargeFeed(g, 3000, 200, idx, rnd);
            check("0.06초 넘게 끊기면 처음부터 다시 센다", a < 0 && b < 0 && c < 0, c);

            CallAudio.Barge weak = new CallAudio.Barge(R, false, 30);
            CallAudio.Barge strong = new CallAudio.Barge(R, true, 30);
            bargeFeed(weak, 300, 600, idx, rnd);
            bargeFeed(strong, 300, 600, idx, rnd);
            int w = bargeFeed(weak, 2000, 600, idx, rnd), s2 = bargeFeed(strong, 2000, 600, idx, rnd);
            check("에코 제거가 없으면(또는 폰 스피커) 문턱이 높다 — 보통 크기 말(rms 1400)로는 안 끊김", w < 0 && s2 >= 0
                    && weak.threshold() >= CallAudio.Barge.MIN_WEAK, w + "/" + s2);
            weak = new CallAudio.Barge(R, false, 30);
            bargeFeed(weak, 300, 600, idx, rnd);
            check("에코 제거가 없어도 크게 말하면(rms 2800) 끊긴다", bargeFeed(weak, 4000, 600, idx, rnd) >= 0, weak.threshold());

            CallAudio.Barge loud = new CallAudio.Barge(R, false, 30);
            bargeFeed(loud, 1200, 400, idx, rnd); // 처음 0.4초 동안 크게 들린 자기 목소리 (rms 약 850)
            check("시작 때 울림이 크면 문턱이 그만큼 올라간다 (×5)", loud.threshold() > 4000 && bargeFeed(loud, 3000, 600, idx, rnd) < 0,
                    loud.threshold());
            check("울림이 줄면 문턱도 내려온다", bargeFeed(loud, 100, 2000, idx, rnd) < 0 && loud.threshold() < 2000, loud.threshold());
            check("소음 기준을 몰라도(-1) 돈다", new CallAudio.Barge(R, true, -1).threshold() == CallAudio.Barge.MIN_STRONG, "");
            CallAudio.Barge noisy = new CallAudio.Barge(R, true, 400);
            check("주변 소음이 크면 문턱도 (×3)", noisy.threshold() == 1200, noisy.threshold());
        }
        {
            CallAudio.Vad v = new CallAudio.Vad(R);
            int[] idx = {0};
            feed(v, 0, 600, idx, rnd, null, null);
            java.util.List<short[]> pre = new java.util.ArrayList<>();
            for (int k = 0; k < 25; k++) pre.add(frame(3000, idx[0]++, rnd));
            v.begin(pre, R * 350L / 1000);
            check("끼어든 말을 바로 '듣는 중'으로 이어 받는다", v.hearing(), "");
            int[] outs = {0};
            feed(v, 3000, 600, idx, rnd, null, outs);
            byte[] utt = feed(v, 0, 1000, idx, rnd, null, outs);
            double sec = utt == null ? -1 : utt.length / 2.0 / R;
            check("앞부분 0.5초 + 이어진 말 0.6초 + 뒤 0.3초 (1.3~1.5초)", utt != null && outs[0] == 1 && sec >= 1.3 && sec <= 1.5, sec);
            short first = utt == null ? 0 : (short) ((utt[1] << 8) | (utt[0] & 0xff));
            check("처음부터 말 소리 (앞머리가 잘리지 않음)", utt != null && Math.abs(first) < 3200, first);
            check("begin(null) 도 괜찮다", tryBegin(v), "");
        }

        System.out.println("이어폰 단추·통화 길 다시 잡기·말 끊기 답 (1.36)");
        check("한 번 누름·재생/일시정지·정지·재생·일시정지 = 말 끊기", CallAudio.stopKey(79) && CallAudio.stopKey(85) && CallAudio.stopKey(86)
                && CallAudio.stopKey(126) && CallAudio.stopKey(127), "");
        check("다음 곡·이전 곡·볼륨 단추는 건드리지 않는다", !CallAudio.stopKey(87) && !CallAudio.stopKey(88) && !CallAudio.stopKey(24)
                && !CallAudio.stopKey(25) && !CallAudio.stopKey(0), "");
        {
            long[] t = new long[CallAudio.SCO_RETRY_MAX];
            long now = 1_000_000;
            boolean r1 = CallAudio.scoRetryOk(t, now), r2 = CallAudio.scoRetryOk(t, now + 10_000), r3 = CallAudio.scoRetryOk(t, now + 20_000);
            boolean r4 = CallAudio.scoRetryOk(t, now + 30_000);
            check("통화 길이 끊겨도 2분에 3번까지는 다시 잡는다", r1 && r2 && r3 && !r4, r1 + "" + r2 + r3 + r4);
            check("2분이 지나면 다시 잡을 수 있다", CallAudio.scoRetryOk(t, now + 125_000), "");
            check("빈 기록은 거절", !CallAudio.scoRetryOk(null, now) && !CallAudio.scoRetryOk(new long[0], now), "");
        }
        {
            JSONObject a = new JSONObject(CallAudio.stopJson(true, true, "listening"));
            JSONObject b = new JSONObject(CallAudio.stopJson(false, false, ""));
            check("urlappStopSpeak 답: ok·stopped·call·phase", a.getBoolean("ok") && a.getBoolean("stopped") && a.getBoolean("call")
                    && "listening".equals(a.getString("phase")), a);
            check("통화 모드가 아니면 phase 'idle'", b.getBoolean("ok") && !b.getBoolean("stopped") && "idle".equals(b.getString("phase")), b);
        }

        System.out.println("PC 무료 Edge 뉴럴 목소리 (1.37)");
        {
            java.util.List<String> p = CallAudio.sentences("오늘 일정은 세 개예요. 오후 두 시에 회의가 있고요! 저녁엔 약속이 있어요?\n좋아요", 180);
            check("문장마다 나눈다 (짧은 끝말은 앞 문장에)", p.size() == 3 && p.get(0).equals("오늘 일정은 세 개예요.")
                    && p.get(1).equals("오후 두 시에 회의가 있고요!") && p.get(2).equals("저녁엔 약속이 있어요? 좋아요"), p);
            p = CallAudio.sentences("네. 알겠어요. 바로 찾아볼게요.", 180);
            check("짧은 문장은 합친다 (12자 이상씩)", p.size() == 1 && p.get(0).equals("네. 알겠어요. 바로 찾아볼게요."), p);
            String longS = "가".repeat(100) + ", " + "나".repeat(100) + " " + "다".repeat(50);
            p = CallAudio.sentences(longS, 180);
            boolean fits = true;
            for (String x : p) fits &= x.length() <= 180 && !x.isEmpty();
            check("긴 문장은 쉼표·띄어쓰기에서 180자 안으로 자른다", p.size() >= 2 && fits && p.get(0).endsWith(","), p);
            p = CallAudio.sentences("가".repeat(400), 180);
            fits = true;
            for (String x : p) fits &= x.length() <= 180;
            check("자를 곳이 없어도 180자씩", p.size() == 3 && fits && String.join("", p).length() == 400, p.size());
            check("빈 글·공백·null 은 없음", CallAudio.sentences("", 180).isEmpty() && CallAudio.sentences("   \n ", 180).isEmpty()
                    && CallAudio.sentences(null, 180).isEmpty(), "");
            check("소수점(3.5)·약어 사이에서는 자르지 않는다", CallAudio.sentences("기온은 3.5도예요. 내일은 더 추워요.", 180).size() == 1
                    && CallAudio.sentences("기온은 3.5도이고 바람이 강하게 불어요. 내일은 훨씬 더 추워진대요.", 180).get(0).contains("3.5도이고"), "");
            JSONObject tb = new JSONObject(CallAudio.ttsBody("안녕\"하세요", "edge"));
            check("/api/tts 본문: text·engine edge", "안녕\"하세요".equals(tb.getString("text")) && "edge".equals(tb.getString("engine"))
                    && "edge".equals(new JSONObject(CallAudio.ttsBody("x", "")).getString("engine")), tb);
            byte[] mp3 = new byte[200];
            mp3[0] = 'I'; mp3[1] = 'D'; mp3[2] = '3';
            byte[] sync = new byte[200];
            sync[0] = (byte) 0xff; sync[1] = (byte) 0xfb;
            byte[] html = "<!doctype html><html>로그인</html>".repeat(5).getBytes(StandardCharsets.UTF_8);
            check("소리 답: 200 + audio/mpeg, 또는 MP3 머리(ID3·프레임)", CallAudio.isAudio(200, "audio/mpeg", sync)
                    && CallAudio.isAudio(200, "", mp3) && CallAudio.isAudio(200, "application/octet-stream", sync), "");
            check("소리가 아닌 답: 로그인 화면·오류 JSON·429·짧은 답", !CallAudio.isAudio(200, "text/html", html)
                    && !CallAudio.isAudio(200, "application/json", mp3) && !CallAudio.isAudio(429, "audio/mpeg", sync)
                    && !CallAudio.isAudio(200, "audio/mpeg", new byte[10]) && !CallAudio.isAudio(200, "audio/mpeg", null), "");
        }

        System.out.println("\n[주머니 속 지지직 줄이기 1.38]");
        {
            check("녹음 버퍼: 최소값의 4배 (흔한 값 1280 → 16KB, 6144 → 24KB)", CallAudio.recordBufferBytes(1280) == 16384
                    && CallAudio.recordBufferBytes(6144) == 24576, CallAudio.recordBufferBytes(6144));
            check("녹음 버퍼: 작은 최소값이어도 16KB 이상 (예전 0.5초보다 작아지지 않게)", CallAudio.recordBufferBytes(640) == 16384
                    && CallAudio.recordBufferBytes(4096) == 16384 && CallAudio.recordBufferBytes(4097) == 16388, "");
            check("녹음 버퍼: 최소값을 못 읽으면(오류 0·음수) 16KB, 너무 크면 1MB 에서 멈춤", CallAudio.recordBufferBytes(0) == 16384
                    && CallAudio.recordBufferBytes(-2) == 16384 && CallAudio.recordBufferBytes(Integer.MAX_VALUE) == (1 << 20), "");
            check("말하는 동안 녹음 쉬기: 끼어들기를 쓰면 쉬지 않음", !CallAudio.restMicWhileSpeaking(true, true), "");
            check("말하는 동안 녹음 쉬기: 끼어들기 설정이 꺼져 있으면 쉼", CallAudio.restMicWhileSpeaking(false, true), "");
            check("말하는 동안 녹음 쉬기: 끝내기 전 마지막 말(끊을 수 없음)도 쉼", CallAudio.restMicWhileSpeaking(true, false)
                    && CallAudio.restMicWhileSpeaking(false, false), "");
            check("에코 제거는 끼어들기를 쓸 때만 (소음 줄이기는 붙이지 않음)", CallAudio.wantEchoCanceler(true)
                    && !CallAudio.wantEchoCanceler(false), "");
        }

        System.out.println("\n[말하는 중 실시간 글자 1.39]");
        {
            check("중간 글자: 말 시작 1.2초 전에는 안 보냄, 1.2초부터 첫 번째", !CallAudio.partialDue(10_000 + 1199, 10_000, 0, false)
                    && CallAudio.partialDue(10_000 + 1200, 10_000, 0, false), "");
            check("중간 글자: 그 뒤 1.3초 간격", !CallAudio.partialDue(20_000, 10_000, 18_800, false)
                    && CallAudio.partialDue(20_100, 10_000, 18_800, false), "");
            check("중간 글자: 앞 요청이 안 끝났으면(busy) 건너뜀, 말이 없으면(hearStart 0) 안 보냄",
                    !CallAudio.partialDue(20_000, 10_000, 0, true) && !CallAudio.partialDue(20_000, 0, 0, false), "");
            check("중간 글자 응답: text 를 읽고 공백 정리", "오늘 주식 시장".equals(CallAudio.partialText(200,
                    "{\"text\":\" 오늘  주식\\n시장 \",\"seconds\":3.2,\"ms\":380,\"engine\":\"sensevoice\",\"partial\":true}")), "");
            check("중간 글자 응답: busy·200 아님·JSON 아님·빈 글이면 \"\"", CallAudio.partialText(200, "{\"text\":\"\",\"busy\":true,\"partial\":true}").isEmpty()
                    && CallAudio.partialText(200, "{\"text\":\"x\",\"busy\":true}").isEmpty()
                    && CallAudio.partialText(503, "{\"text\":\"x\"}").isEmpty() && CallAudio.partialText(200, "<html>").isEmpty()
                    && CallAudio.partialText(200, null).isEmpty(), "");
            String longText = "가".repeat(500) + "끝";
            String cut = CallAudio.partialText(200, new JSONObject().put("text", longText).toString());
            check("중간 글자 응답: 너무 길면 뒤쪽 400자만 (지금 말하는 부분)", cut.length() == CallAudio.PARTIAL_TEXT_MAX && cut.endsWith("끝"), cut.length());
            check("옛 사이트(404·405·501)면 그 통화 동안 중간 글자를 보내지 않음, 다른 오류는 계속", CallAudio.partialUnsupported(404)
                    && CallAudio.partialUnsupported(405) && CallAudio.partialUnsupported(501) && !CallAudio.partialUnsupported(503)
                    && !CallAudio.partialUnsupported(0) && !CallAudio.partialUnsupported(401), "");

            Random pr = new Random(7);
            CallAudio.Vad v = new CallAudio.Vad(R);
            int[] idx = {0};
            check("녹음 사본: 듣는 중이 아니면 없음", v.snapshot(CallAudio.PARTIAL_MAX_MS) == null, "");
            for (int i = 0; i < 25; i++) v.offer(frame(0, idx[0]++, pr), F);         // 0.5초 조용
            for (int i = 0; i < 100; i++) v.offer(frame(3000, idx[0]++, pr), F);     // 2초 말
            byte[] s1 = v.snapshot(CallAudio.PARTIAL_MAX_MS);
            check("녹음 사본: 듣는 중이면 지금까지의 말 (앞 0.3초 포함, 약 2.3초)", v.hearing() && s1 != null
                    && s1.length >= R * 2 * 2 && s1.length <= R * 2 * 3, s1 == null ? -1 : s1.length);
            byte[] s2 = v.snapshot(1000);
            check("녹음 사본: 길면 최근 부분만 (1초면 32000바이트, 끝이 같음)", s2 != null && s2.length == R * 2
                    && s2[s2.length - 1] == s1[s1.length - 1] && s2[0] == s1[s1.length - R * 2], s2 == null ? -1 : s2.length);
            for (int i = 0; i < 10; i++) v.offer(frame(3000, idx[0]++, pr), F);
            byte[] s3 = v.snapshot(CallAudio.PARTIAL_MAX_MS);
            check("녹음 사본: 사본을 떠도 듣던 말은 그대로 이어짐", v.hearing() && s3.length == s1.length + 10 * F * 2, s3.length - s1.length);
            byte[] utt = null;
            for (int i = 0; i < 60 && utt == null; i++) utt = v.offer(frame(0, idx[0]++, pr), F);
            check("녹음 사본: 말이 끝나면 없음 (최종 말은 예전대로 나옴)", utt != null && v.snapshot(CallAudio.PARTIAL_MAX_MS) == null
                    && utt.length >= s3.length, utt == null ? -1 : utt.length);
        }

        System.out.println("\n[폰 안 인식 실시간 글자 1.40]");
        {
            java.util.List<String> none = java.util.Collections.emptyList();
            check("한국어 지원: 설치됨이 먼저 (ko·ko-KR·ko_KR 모두 한국어)", "installed".equals(CallAudio.koreanSupport(
                    java.util.Arrays.asList("en-US", "ko_KR"), java.util.Arrays.asList("ko-KR"), none))
                    && "installed".equals(CallAudio.koreanSupport(java.util.Arrays.asList("ko"), none, none)), "");
            check("한국어 지원: 받는 중 → pending, 받을 수 있음 → supported", "pending".equals(CallAudio.koreanSupport(
                    java.util.Arrays.asList("en-US"), java.util.Arrays.asList("ko-KR"), java.util.Arrays.asList("ko-KR")))
                    && "supported".equals(CallAudio.koreanSupport(java.util.Arrays.asList("en-US"), none, java.util.Arrays.asList("KO-kr"))), "");
            check("한국어 지원: 목록이 다 비면 unknown (엔진이 안 알려 줌 — 해 본다), 다른 말만 있으면 none",
                    "unknown".equals(CallAudio.koreanSupport(null, none, null))
                    && "none".equals(CallAudio.koreanSupport(java.util.Arrays.asList("en-US", "kok-IN"), none, null)), "");
            check("인식 오류 분류: 네트워크·오디오·엔진·권한·한국어 없음, 나머지(말 없음 등)는 null",
                    "network".equals(CallAudio.previewError(2)) && "audio".equals(CallAudio.previewError(3))
                    && "engine".equals(CallAudio.previewError(11)) && "permission".equals(CallAudio.previewError(9))
                    && "no-korean".equals(CallAudio.previewError(12)) && "no-korean".equals(CallAudio.previewError(13))
                    && CallAudio.previewError(7) == null && CallAudio.previewError(6) == null, "");
            check("가벼운 오류(바쁨·서버 끊김 등)만 세고 바로 포기하지 않음", CallAudio.previewSoftError(8) && CallAudio.previewSoftError(10)
                    && !CallAudio.previewSoftError(7) && !CallAudio.previewSoftError(3), "");
            check("포기: 글이 한 번이라도 나왔으면 안 함, 글 없이 오류 3번·조용한 말 2번이면 함",
                    !CallAudio.previewGiveUp(5, 1, 5) && CallAudio.previewGiveUp(3, 0, 0) && CallAudio.previewGiveUp(0, 0, 2)
                    && !CallAudio.previewGiveUp(2, 0, 1), "");
            check("일주일 쉬기: 엔진 성질(마이크 따로 잡음·소리 안 읽음·오디오·네트워크)만, 한국어 없음·꺼짐은 매번 확인",
                    CallAudio.previewBlockWorthy("mic-taken") && CallAudio.previewBlockWorthy("not-reading")
                    && CallAudio.previewBlockWorthy("network") && CallAudio.previewBlockWorthy("audio[audio3x1;silent=0]")
                    && !CallAudio.previewBlockWorthy("no-korean")
                    && !CallAudio.previewBlockWorthy("off") && !CallAudio.previewBlockWorthy(null), "");
            check("1.48: 글 없음(no-partials)은 한 번으로 일주일 쉬지 않음 — 연달아 3번째 통화부터",
                    !CallAudio.previewBlockWorthy("no-partials") && !CallAudio.previewBlockWorthy("no-partials", 1)
                    && !CallAudio.previewBlockWorthy("no-partials[busy8x3;silent=0]", 2)
                    && CallAudio.previewBlockWorthy("no-partials[busy8x3;silent=0]", 3)
                    && CallAudio.previewBlockWorthy("mic-taken", 0) && !CallAudio.previewBlockWorthy("no-korean", 9), "");
            int[] errCounts = new int[16];
            errCounts[8] = 3;
            errCounts[7] = 1;
            errCounts[9] = 2;
            check("1.48: 오류 수 진단은 번호 순 '이름번호x횟수'", "no-match7x1,busy8x3,permission9x2".equals(CallAudio.previewErrs(errCounts))
                    && "".equals(CallAudio.previewErrs(new int[16])) && "".equals(CallAudio.previewErrs(null)), CallAudio.previewErrs(errCounts));
            String det = CallAudio.previewDetail(errCounts, 2, 3);
            check("1.48: previewNote 진단 = 오류;silent=N;rec=N (녹음 수 모르면 뺌)", "no-match7x1,busy8x3,permission9x2;silent=2;rec=3".equals(det)
                    && "silent=0".equals(CallAudio.previewDetail(new int[16], 0, -1)), det);
            String note = CallAudio.previewNoteWith("no-partials", det);
            check("1.48: previewNote 는 이유[진단], 이유 부분만 다시 꺼낼 수 있음 (blocked: 앞붙임도)",
                    note.equals("no-partials[" + det + "]") && "no-partials".equals(CallAudio.previewBase(note))
                    && "no-partials".equals(CallAudio.previewBase("blocked:" + note)) && "mic-taken".equals(CallAudio.previewBase("mic-taken"))
                    && "no-partials".equals(CallAudio.previewNoteWith("no-partials", "")) && "".equals(CallAudio.previewBase(null)), note);
            check("1.48: 진단이 붙어도 한국어 안내는 같고, 지난 통화로 쉬는 중이면 그렇다고 말함",
                    CallAudio.previewNoteText(note).equals(CallAudio.previewNoteText("no-partials"))
                    && CallAudio.previewNoteText("blocked:" + note).contains("지난 통화")
                    && CallAudio.previewNoteText("blocked:off").isEmpty(), CallAudio.previewNoteText("blocked:" + note));
            check("1.48: 오류 이름 — 8 바쁨·9 권한·3 소리", "busy".equals(CallAudio.previewErrName(8))
                    && "permission".equals(CallAudio.previewErrName(9)) && "audio".equals(CallAudio.previewErrName(3))
                    && "err".equals(CallAudio.previewErrName(99)), "");
            check("방식: 기본 폰, PC 를 골랐거나 폰이 못 하거나 쉬는 중이면 PC", "phone".equals(CallAudio.partialSource("phone", true, false))
                    && "pc".equals(CallAudio.partialSource("pc", true, false)) && "pc".equals(CallAudio.partialSource("phone", false, false))
                    && "pc".equals(CallAudio.partialSource("phone", true, true)), "");
            short[] sm = {0, 1, -1, 0x1234, (short) 0x8001, 7};
            byte[] pb = CallAudio.pcmBytes(sm, 5);
            java.nio.ByteBuffer bb = java.nio.ByteBuffer.wrap(pb).order(java.nio.ByteOrder.LITTLE_ENDIAN);
            boolean same = pb.length == 10;
            for (int i = 0; same && i < 5; i++) same = bb.getShort() == sm[i];
            check("폰 인식에 넣는 소리: little-endian 16비트, n 개까지만 (WAV 와 같은 순서)", same, java.util.Arrays.toString(pb));
            check("폰 인식에 넣는 소리: 빈 것·넘치는 n 도 안전", CallAudio.pcmBytes(null, 5).length == 0
                    && CallAudio.pcmBytes(sm, 99).length == 12 && CallAudio.pcmBytes(sm, -1).length == 0, "");
            boolean texts = true;
            for (String w : new String[] {"sdk", "unavailable", "no-korean", "mic-taken", "not-reading", "no-partials", "engine"})
                texts &= !CallAudio.previewNoteText(w).isEmpty();
            check("못 쓴 이유는 모두 한국어 안내가 있음, 꺼짐·없음은 빈 글", texts && CallAudio.previewNoteText("off").isEmpty()
                    && CallAudio.previewNoteText("").isEmpty() && CallAudio.previewNoteText(null).isEmpty(), "");
            check("PC 중간 인식: 폰에 안 넣는 말이면 늘, 폰에 넣는 말은 2초 지나도 폰 글이 없을 때만 (글이 오면 그만)",
                    CallAudio.pcBackupDue(false, false, 100, 0) && !CallAudio.pcBackupDue(true, false, 1999, 0)
                    && CallAudio.pcBackupDue(true, false, 12000, 10000) && !CallAudio.pcBackupDue(true, true, 99000, 10000)
                    && !CallAudio.pcBackupDue(true, false, 99000, 0), "");
            check("폰 인식 기다림 값: 조용한 말 2초·쉬기 7일", CallAudio.PREVIEW_SILENT_MS == 2000
                    && CallAudio.PREVIEW_BLOCK_MS == 7L * 24 * 3600 * 1000, "");
        }

        System.out.println("\n[폰 인식 시작 점검·깨진 글 1.41]");
        {
            check("파이프 크기: 줄인 값 먼저, 못 줄이면 물어본 값, 둘 다 모르면 -1", CallAudio.pipeCapacity(4096, -1) == 4096
                    && CallAudio.pipeCapacity(-1, 65536) == 65536 && CallAudio.pipeCapacity(0, 0) == -1, "");
            check("시작 점검 통과: 파이프 크기보다 0.3초(9600바이트) 넘게 들어가야 (크기까지만 들어가면 엔진이 안 읽은 것)",
                    !CallAudio.probeRead(4096, 4096, 9000, true) && !CallAudio.probeRead(4096 + 9599, 4096, 9000, true)
                    && CallAudio.probeRead(4096 + 9600, 4096, 100, true), "");
            check("시작 점검: 파이프 크기를 모르면 새 녹음 없이 2.5초 (녹음 수도 모르면 바로)", !CallAudio.probeRead(0, -1, 2499, true)
                    && CallAudio.probeRead(0, -1, 2500, true) && CallAudio.probeRead(0, -1, 0, false), "");
            check("녹음 수가 늘었을 때만 '엔진이 마이크를 따로 엶', 모르면(-1) 아님", CallAudio.recordingAdded(1, 2)
                    && !CallAudio.recordingAdded(2, 2) && !CallAudio.recordingAdded(2, 1) && !CallAudio.recordingAdded(-1, 3)
                    && !CallAudio.recordingAdded(1, -1), "");
            byte[] nz = CallAudio.probeNoise(3200);
            java.nio.ByteBuffer nb = java.nio.ByteBuffer.wrap(nz).order(java.nio.ByteOrder.LITTLE_ENDIAN);
            int maxAbs = 0, distinct = 0, prev = Integer.MIN_VALUE;
            while (nb.remaining() >= 2) {
                int v = nb.getShort();
                maxAbs = Math.max(maxAbs, Math.abs(v));
                if (v != prev) distinct++;
                prev = v;
            }
            check("시작 점검 잡음: 3200바이트(0.1초), 아주 작고(48 미만) 같은 값만 되풀이되지 않음", nz.length == 3200 && maxAbs < 48
                    && distinct > 1000, maxAbs + "/" + distinct);
            check("시작 점검 잡음: 홀수 길이·음수도 안전", CallAudio.probeNoise(7).length == 6 && CallAudio.probeNoise(-3).length == 0, "");
            check("깨진 인식 글(�)은 다시 묻기, 보통 글·빈 글·null 은 아님", CallAudio.garbled("동네임가 \uFFFDT\uFFFD사니")
                    && !CallAudio.garbled("가나다라마바사") && !CallAudio.garbled("") && !CallAudio.garbled(null), "");
            check("미리보기 글에서 깨진 글자를 빼고 빈칸 정리", "오늘 날씨".equals(CallAudio.dropBad("오늘 \uFFFD 날씨\uFFFD"))
                    && CallAudio.dropBad(null).isEmpty() && CallAudio.dropBad("\uFFFD").isEmpty(), CallAudio.dropBad("오늘 \uFFFD 날씨\uFFFD"));
            check("엔진이 마이크를 따로 엶 안내가 그 뜻을 말함", CallAudio.previewNoteText("mic-taken").contains("마이크를 따로"), "");
            check("시작 점검 값: 잡음 1초(32000)·증거 0.3초·8초 안·파이프 4KB", CallAudio.PROBE_BYTES == 32000
                    && CallAudio.PROBE_PROOF_BYTES == 9600 && CallAudio.PROBE_MS == 8000 && CallAudio.PIPE_SMALL == 4096, "");
        }

        System.out.println("\n[폰 인식 글 우선 1.42]");
        {
            check("글자 수: 빈칸·문장부호는 안 셈 (한글·영문·숫자)", CallAudio.letters("마이크 테스트") == 6 && CallAudio.letters("네, 네!") == 2
                    && CallAudio.letters("A1 b") == 3 && CallAudio.letters(null) == 0 && CallAudio.letters("...") == 0, "");
            check("폰 글 바로 보내기: 3글자 이상만, 깨진 글자(�)가 있으면 아님", CallAudio.phonePrimary("두번째 테스트")
                    && CallAudio.phonePrimary("그만해") && !CallAudio.phonePrimary("네 네") && !CallAudio.phonePrimary("")
                    && !CallAudio.phonePrimary(null) && !CallAudio.phonePrimary("오늘 \uFFFD 날씨"), "");
            String b0 = CallAudio.sttBody(new byte[] {1, 2}, "");
            String b1 = CallAudio.sttBody(new byte[] {1, 2}, "그치 \"두\"");
            boolean bodyOk;
            try {
                org.json.JSONObject j0 = new org.json.JSONObject(b0), j1 = new org.json.JSONObject(b1);
                bodyOk = !j0.has("phone_text") && "그치 \"두\"".equals(j1.getString("phone_text")) && "audio/wav".equals(j1.getString("mime"))
                        && j1.getString("audio").equals(j0.getString("audio"));
            } catch (Exception e) {
                bodyOk = false;
            }
            check("/api/stt 요청: 폰 글이 있으면 phone_text (따옴표도 안전), 없으면 예전 모양", bodyOk && b0.equals(CallAudio.sttBody(new byte[] {1, 2})), b1);
            check("/api/stt 응답 표시: low_confidence·garbled, 없거나 JSON 아니면 false",
                    CallAudio.sttFlag("{\"text\":\"a\",\"low_confidence\":true}", "low_confidence")
                    && !CallAudio.sttFlag("{\"text\":\"a\"}", "low_confidence") && CallAudio.sttFlag("{\"garbled\":true,\"text\":\"\"}", "garbled")
                    && !CallAudio.sttFlag("<html>", "garbled") && !CallAudio.sttFlag(null, "garbled"), "");
            CallAudio.Final f1 = CallAudio.pickFinal("마이크 테스트", false, false, "네", true);
            check("서버 글 정상 → 서버 글 (server_ok)", "use".equals(f1.action) && "마이크 테스트".equals(f1.text) && "server".equals(f1.src)
                    && "server_ok".equals(f1.reason), f1.reason);
            CallAudio.Final f2 = CallAudio.pickFinal("많이 contested.", true, false, "네", true);
            check("low_confidence + 폰 글 → 폰 글 (server_low_confidence)", "use".equals(f2.action) && "네".equals(f2.text)
                    && "phone".equals(f2.src) && "server_low_confidence".equals(f2.reason), f2.reason);
            CallAudio.Final f3 = CallAudio.pickFinal("그치 두", true, false, "", true);
            check("low_confidence + 폰이 듣고도 글 없음 → 다시 묻기 (자비스에 안 보냄)", "reask".equals(f3.action) && f3.text.isEmpty()
                    && "reask_low_confidence".equals(f3.reason) && !f3.say.isEmpty(), f3.reason);
            CallAudio.Final f4 = CallAudio.pickFinal("그만", true, false, "", true);
            check("low_confidence 라도 '그만'은 그대로 (통화를 끝낼 수 있게)", "use".equals(f4.action) && "그만".equals(f4.text)
                    && "server_low_confidence_stop".equals(f4.reason), f4.reason);
            CallAudio.Final f5 = CallAudio.pickFinal("네 알겠어요", true, false, "", false);
            check("low_confidence + 폰 인식을 안 쓴 말(PC 방식) → 예전처럼 서버 글", "use".equals(f5.action) && "server".equals(f5.src)
                    && "server_low_confidence_used".equals(f5.reason), f5.reason);
            CallAudio.Final f6 = CallAudio.pickFinal("", true, false, "", true);
            check("low_confidence + 서버 글 없음 → 소음, 조용히 다시 듣기", "silent".equals(f6.action) && "server_empty".equals(f6.reason), f6.reason);
            CallAudio.Final f7 = CallAudio.pickFinal("", false, true, "응", true);
            check("garbled + 폰 글 → 폰 글 (server_garbled)", "use".equals(f7.action) && "응".equals(f7.text) && "server_garbled".equals(f7.reason), f7.reason);
            CallAudio.Final f8 = CallAudio.pickFinal("동네임가 \uFFFDT\uFFFD사니", false, false, "", false);
            check("서버 글에 � (표시 없어도) + 폰 글 없음 → 다시 묻기 (reask_garbled)", "reask".equals(f8.action)
                    && "reask_garbled".equals(f8.reason) && CallAudio.SAY_GARBLED.equals(f8.say), f8.reason);
            CallAudio.Final f9 = CallAudio.pickFinal("", false, false, "네", true);
            check("서버 글이 비고 폰 글이 있으면 폰 글 (server_empty_phone), 둘 다 없으면 조용히", "use".equals(f9.action)
                    && "server_empty_phone".equals(f9.reason) && "silent".equals(CallAudio.pickFinal("", false, false, "", false).action), f9.reason);
            CallAudio.Final f10 = CallAudio.pickFinal(null, false, false, "오늘 \uFFFD", true);
            check("폰 글의 깨진 글자는 빼고 씀, null 도 안전", "use".equals(f10.action) && "오늘".equals(f10.text), f10.text);
            check("폰 마지막 글 기다림 0.7초·최소 3글자", CallAudio.PHONE_FINAL_WAIT_MS == 700 && CallAudio.PHONE_PRIMARY_MIN == 3, "");
        }

        System.out.println("\n[말끝 3초 기다리기·조각 합치기·바로 보내기 1.43]");
        {
            CallAudio.Vad v = new CallAudio.Vad(R, 3000, CallAudio.Vad.CALL_MAX_MS);
            int[] idx = {0};
            int[] outs = {0};
            feed(v, 0, 600, idx, rnd, null, outs);
            feed(v, 3000, 1500, idx, rnd, null, outs);          // "동해물과 백두산이"
            byte[] mid = feed(v, 0, 1200, idx, rnd, null, outs); // 1.2초 숨
            check("3초 기준: 1.2초 쉬어도 말이 끝나지 않는다 (예전 0.9초면 끊김)", mid == null && v.hearing() && outs[0] == 0, outs[0]);
            check("쉬는 동안 조용한 시간 1.2초 안팎", v.silentMs() >= 1100 && v.silentMs() <= 1300, v.silentMs());
            feed(v, 3000, 1500, idx, rnd, null, outs);          // "마르고 닳도록"
            check("이어 말하면 조각 2개로 센다", v.pieces() == 2 && v.silentMs() == 0, v.pieces());
            byte[] wait = feed(v, 0, 2800, idx, rnd, null, outs);
            check("2.8초 조용해도 아직", wait == null && v.hearing(), v.silentMs());
            byte[] utt = feed(v, 0, 400, idx, rnd, null, outs);
            check("3초 조용하면 한 말로 끝 (두 조각이 한 녹음에)", utt != null && outs[0] == 1 && !v.hearing(), outs[0]);
            double sec = utt == null ? 0 : utt.length / 2.0 / R;
            check("길이 = 앞 0.3 + 1.5 + 1.2 + 1.5 + 뒤 0.3초 안팎", sec >= 4.5 && sec <= 5.0, sec);
            check("끝난 뒤에도 마지막 말의 조각 수는 남고, 조용해서 끝남", v.pieces() == 2 && !v.endedByMax(), v.pieces());
        }
        {
            CallAudio.Vad v = new CallAudio.Vad(R, 3000, CallAudio.Vad.CALL_MAX_MS);
            int[] idx = {0};
            int[] outs = {0};
            feed(v, 0, 400, idx, rnd, null, outs);
            feed(v, 3000, 1000, idx, rnd, null, outs);
            feed(v, 0, 600, idx, rnd, null, outs);
            check("말 중 0.6초 숨은 조각으로 세지 않는다", v.pieces() == 1, v.pieces());
            byte[] now = v.finish();
            check("바로 보내기(finish): 기다리지 않고 지금까지의 말", now != null && !v.hearing() && outs[0] == 0, now == null ? 0 : now.length);
            check("듣는 중이 아니면 finish 는 null", v.finish() == null, "");
            feed(v, 0, 400, idx, rnd, null, outs);
            feed(v, 3000, 100, idx, rnd, null, outs);
            check("너무 짧은 소리를 바로 보내면 null (보낼 말 없음)", v.finish() == null && !v.hearing(), "");
            check("기본 생성자는 예전 값 (0.9초·15초)", new CallAudio.Vad(R).endMs() == 900, "");
            CallAudio.Vad w = new CallAudio.Vad(R, 3000, CallAudio.Vad.CALL_MAX_MS);
            w.setEndMs(1500);
            check("통화 중 설정 바꾸기", w.endMs() == 1500, w.endMs());
            int[] i2 = {0};
            int[] o2 = {0};
            feed(w, 0, 400, i2, rnd, null, o2);
            byte[] longU = feed(w, 3000, 31_000, i2, rnd, null, o2);
            check("한 말은 30초까지 (넘으면 끊고 max)", longU != null && w.endedByMax(), o2[0]);
        }
        {
            check("남은 초: 0.4초 조용 → 0 (낱말 사이 숨)", CallAudio.countdownSec(400, 3000) == 0, "");
            check("남은 초: 0.5초 → 3, 1초 → 2, 2.2초 → 1, 3초 → 0", CallAudio.countdownSec(500, 3000) == 3
                    && CallAudio.countdownSec(1000, 3000) == 2 && CallAudio.countdownSec(2200, 3000) == 1
                    && CallAudio.countdownSec(3000, 3000) == 0, "");
            check("1.5초 설정이면 0.6초 → 1", CallAudio.countdownSec(600, 1500) == 1, CallAudio.countdownSec(600, 1500));
            check("설정값 범위·기본", CallAudio.clampEndSilence(0) == 3000 && CallAudio.clampEndSilence(200) == 1000
                    && CallAudio.clampEndSilence(20_000) == 8000 && CallAudio.clampEndSilence(2000) == 2000, "");
            check("설정 단추 1.5 → 2 → 3 → 4 → 5 → 1.5", CallAudio.nextEndSilence(1500) == 2000 && CallAudio.nextEndSilence(3000) == 4000
                    && CallAudio.nextEndSilence(5000) == 1500 && CallAudio.nextEndSilence(2500) == 3000, "");
            check("설정 창 글 1.5 / 3", "1.5".equals(CallAudio.secText(1500)) && "3".equals(CallAudio.secText(3000)), "");
        }
        {
            check("조각 이어 붙이기", "동해물과 백두산이 마르고 닳도록".equals(CallAudio.joinText("동해물과 백두산이", "마르고 닳도록")),
                    CallAudio.joinText("동해물과 백두산이", "마르고 닳도록"));
            check("다시 켤 때 겹친 낱말은 한 번만", "동해물과 백두산이 마르고 닳도록".equals(CallAudio.joinText("동해물과 백두산이", "백두산이 마르고 닳도록")),
                    CallAudio.joinText("동해물과 백두산이", "백두산이 마르고 닳도록"));
            check("빈 조각·null", "가나".equals(CallAudio.joinText("", " 가나 ")) && "가나".equals(CallAudio.joinText("가나", null))
                    && "".equals(CallAudio.joinText(null, "")), "");
        }
        {
            boolean[] a = new boolean[100]; // 앞 1초 말, 1초 쉼(엔진이 확정)
            for (int i = 0; i < 50; i++) a[i] = true;
            int f1 = CallAudio.resumeFrom(a);
            check("아직 조용 → 마지막 0.3초부터 (앞말을 다시 넣지 않음)", f1 == 85, f1);
            boolean[] b = new boolean[100]; // 말 0~39, 쉼 40~79, 다시 말 80~99 (엔진이 늦게 확정)
            for (int i = 0; i < 40; i++) b[i] = true;
            for (int i = 80; i < 100; i++) b[i] = true;
            int f2 = CallAudio.resumeFrom(b);
            check("이어 말했으면 그 앞 쉼 끝 0.3초부터 (앞머리를 놓치지 않음)", f2 == 65, f2);
            boolean[] c = new boolean[100];
            java.util.Arrays.fill(c, true);
            for (int i = 70; i < 80; i++) c[i] = false; // 0.2초 숨은 쉼으로 보지 않음
            check("0.6초 넘는 쉼이 없으면 최근 0.5초", CallAudio.resumeFrom(c) == 75 && CallAudio.resumeFrom(new boolean[10]) == 0
                    && CallAudio.resumeFrom(null) == 0, CallAudio.resumeFrom(c));
        }
        {
            check("말 끝 '보내' → 떼고 바로", "오늘 날씨 알려줘".equals(CallAudio.sendTail("오늘 날씨 알려줘 보내")), CallAudio.sendTail("오늘 날씨 알려줘 보내"));
            check("'전송'·문장부호도", "내일 회의 몇 시야".equals(CallAudio.sendTail("내일 회의 몇 시야 전송.")), CallAudio.sendTail("내일 회의 몇 시야 전송."));
            check("업무 지시는 제외: 메일 보내·문자 보내·철수한테 보내·정리해서 보내·그거 보내·카톡으로 보내",
                    CallAudio.sendTail("김 대리에게 메일 보내") == null && CallAudio.sendTail("엄마한테 문자 보내") == null
                            && CallAudio.sendTail("철수한테 보내") == null && CallAudio.sendTail("보고서 정리해서 보내") == null
                            && CallAudio.sendTail("그거 보내") == null && CallAudio.sendTail("사진 카톡으로 보내") == null
                            && CallAudio.sendTail("견적서를 보내") == null, "");
            check("남는 말이 한 낱말이면 그대로 바로 ('응 보내' — 보낼까요? 에 대한 답일 수 있음)", "응 보내".equals(CallAudio.sendTail("응 보내")),
                    CallAudio.sendTail("응 보내"));
            check("'보내' 하나뿐·'보내줘'·중간의 보내·빈 글은 아님", CallAudio.sendTail("보내") == null && CallAudio.sendTail("오늘 일정 보내줘") == null
                    && CallAudio.sendTail("보내 주신 자료 정리해 줘") == null && CallAudio.sendTail("") == null && CallAudio.sendTail(null) == null, "");
            String j = CallAudio.sendNowJson(true, true, "thinking");
            check("urlappCallSendNow 답 모양", j.contains("\"ok\":true") && j.contains("\"sent\":true") && j.contains("\"call\":true")
                    && j.contains("\"phase\":\"thinking\"") && CallAudio.sendNowJson(false, false, "").contains("\"phase\":\"idle\""), j);
            check("기본 3초·보내 뒤 0.4초·카운트다운은 0.5초부터·엔진 다시 켜기 15번", CallAudio.END_SILENCE_DEFAULT_MS == 3000
                    && CallAudio.SEND_WORD_SILENCE_MS == 400 && CallAudio.COUNTDOWN_FROM_MS == 500 && CallAudio.PREVIEW_MAX_RESTARTS == 15, "");
        }

        System.out.println("\n[앞말 지키기 1.44 — 17:35 실사용: 쉬어 가며 말한 세 조각 중 마지막만 감]");
        {
            // 엔진이 onResults·오류 없이 쉼 뒤 중간 글만 처음부터 새로 쓴다 (1.43 은 여기서 앞말을 잃었다)
            CallAudio.Merge m = new CallAudio.Merge();
            m.begin(0);
            m.partial("지금 내가", 0, 100);
            m.partial("지금 내가 방금 자릿수 단계", 0, 600);
            String late = m.partial("지금 내가 방금 자릿수 단계", 1, 1550);   // 쉼 뒤 엔진의 늦은 같은 글
            String s2 = m.partial("얘기한", 1, 1700);                         // 엔진이 새로 쓰기 시작
            check("쉼 뒤 엔진이 늦게 준 같은 글은 그대로", "지금 내가 방금 자릿수 단계".equals(late), late);
            check("쉼 뒤 중간 글이 새로 시작하면 앞 글을 모아 이어 보인다", "지금 내가 방금 자릿수 단계 얘기한".equals(s2), s2);
            String s3 = m.partial("애기한 거를", 1, 1900);                    // 새 조각 안의 고침 (앞 글자가 바뀌어도)
            check("모은 뒤 같은 조각 안의 고침은 앞 글을 또 모으지 않는다", "지금 내가 방금 자릿수 단계 애기한 거를".equals(s3), s3);
            String s4 = m.partial("한번 봐주다가", 2, 4000);
            check("두 번째 쉼 뒤에도", "지금 내가 방금 자릿수 단계 애기한 거를 한번 봐주다가".equals(s4), s4);
            check("조각 수 3·조각별 글자 수 (글 없이)", m.pieces() == 3 && "11,5,6".equals(m.lengths()), m.pieces() + " " + m.lengths());
            String fin = m.finish("한번 봐주다가");
            check("말이 끝나면 엔진의 마지막 글이 마지막 조각뿐이어도 세 조각 모두 보낸다",
                    "지금 내가 방금 자릿수 단계 애기한 거를 한번 봐주다가".equals(fin), fin);
            check("끝난 뒤 조각 수·글자 수", m.pieces() == 3 && "11,5,6".equals(m.lengths()), m.lengths());
        }
        {
            CallAudio.Merge m = new CallAudio.Merge();
            m.begin(0);
            m.partial("지금 내가 방금", 0, 100);
            m.partial("얘기한 거를", 1, 1500);
            String fin = m.finish("지금 내가 방금 얘기한 거를 봐 줘");
            check("엔진의 마지막 글이 그 세션 전체면 겹치지 않게 그것만", "지금 내가 방금 얘기한 거를 봐 줘".equals(fin), fin);
        }
        {
            CallAudio.Merge m = new CallAudio.Merge();
            m.begin(0);
            m.partial("지난", 0, 100);
            String r = m.partial("지금 내가", 0, 300);
            check("쉼 없이 말하는 중의 고침 (앞 글자가 바뀌어도) 은 그대로 바꾼다", "지금 내가".equals(r) && m.pieces() == 1, r);
            String c = m.partial("지금 내가 방금 말한", 1, 1500);
            check("쉼 뒤에도 앞 글을 이어 쓰면 그대로", "지금 내가 방금 말한".equals(c) && m.pieces() == 1, c);
            String g = m.partial("이거 봐", 1, 3200); // 같은 쉼 수지만 중간 글이 1.2초 넘게 안 오다가 옴
            check("중간 글이 1.2초 넘게 안 오다 새로 시작해도 앞 글을 모은다", "지금 내가 방금 말한 이거 봐".equals(g), g);
        }
        {
            CallAudio.Merge m = new CallAudio.Merge();
            m.begin(0);
            m.partial("오늘 회의", 0, 100);
            m.sessionEnd("");                       // 엔진이 빈 onResults 로 끝냄 (1.43 은 이때 중간 글을 버렸다)
            String a = m.partial("몇 시야", 0, 1600); // 다시 켠 엔진의 새 세션
            check("빈 onResults 로 세션이 끝나도 마지막 중간 글을 모은다", "오늘 회의 몇 시야".equals(a), a);
            String fin = m.finish("몇 시야");
            check("다시 켠 세션의 마지막 글과 합쳐 보낸다", "오늘 회의 몇 시야".equals(fin) && m.pieces() == 2, fin);
            CallAudio.Merge e = new CallAudio.Merge();
            e.begin(0);
            e.partial("네 알겠어요", 0, 100);
            check("오류로 끝나 마지막 글이 없어도 마지막 중간 글", "네 알겠어요".equals(e.finish("")), "");
            CallAudio.Merge z = new CallAudio.Merge();
            z.begin(5);
            check("아무 글도 없으면 빈 글·조각 0", "".equals(z.finish("")) && z.pieces() == 0 && "".equals(z.lengths()), "");
        }
        {
            check("새로 시작 판정: 쉼 없으면 아님", !CallAudio.partialReset("지금 내가", "얘기한", false), "");
            check("새로 시작 판정: 앞 글자 2개가 다르면", CallAudio.partialReset("지금 내가", "얘기한", true), "");
            check("새로 시작 판정: 앞 글을 이어 쓰면 아님", !CallAudio.partialReset("지금 내가", "지금 내가 방금", true), "");
            check("새로 시작 판정: 같은 말로 시작해도 크게 짧아지면 (앞 글의 60% 미만)", CallAudio.partialReset("지금 내가 방금 자릿수 단계", "지금", true), "");
            check("새로 시작 판정: 앞 글이 1글자면 아님·빈 글은 아님", !CallAudio.partialReset("네", "알겠어요", true)
                    && !CallAudio.partialReset("지금 내가", "", true), "");
            check("이어 붙이기: 다음 글이 앞 글 전체로 시작하면 다음 글만 (띄어쓰기 무시)",
                    "오늘 회의 몇 시야".equals(CallAudio.joinText("오늘회의", "오늘 회의 몇 시야")), CallAudio.joinText("오늘회의", "오늘 회의 몇 시야"));
            check("이어 붙이기: 앞 글이 다음 글로 끝나면 앞 글만", "오늘 회의 몇 시야".equals(CallAudio.joinText("오늘 회의 몇 시야", "몇 시야")), "");
            check("세션 글: 마지막 글이 모은 글 거의 전체(80%)로 시작하면 마지막 글만, 아니면 이어 붙임",
                    "지금 내가 방금 얘기한".equals(CallAudio.joinSession("지금 내가 방금", "지금 내가 방금 얘기한"))
                            && "지금 내가 얘기한".equals(CallAudio.joinSession("지금 내가", "얘기한"))
                            && "지금".equals(CallAudio.joinSession("지금", "")), CallAudio.joinSession("지금 내가", "얘기한"));
            check("글자만 비교 (띄어쓰기·문장부호 뺌)", "지금내가1".equals(CallAudio.normText(" 지금, 내가 1! ")) && CallAudio.commonPrefix("지금내가", "지금은") == 2, "");
            check("쉼 기준 0.4초·쉼 뒤 2.5초 동안 보기·중간 글 1.2초 틈", CallAudio.RESET_PAUSE_FRAMES == 20 && CallAudio.RESET_WINDOW_MS == 2500
                    && CallAudio.RESET_GAP_MS == 1200, "");
        }

        System.out.println("\n[주머니 속 잡음 1.45 — 잡음 억제·자동 음량 설정·끊김 진단·녹음 장치]");
        {
            check("1.48: 잡음 줄이기 기본은 끔 (1.44 기준점 — 모르는 값도)", "off".equals(CallAudio.noiseFx(null)) && "off".equals(CallAudio.noiseFx("x"))
                    && "off".equals(CallAudio.NOISE_FX_DEFAULT) && "both".equals(CallAudio.noiseFx("both"))
                    && !CallAudio.wantNoiseSuppressor(null) && !CallAudio.wantGainControl(null), CallAudio.noiseFx(null));
            check("누를 때마다 끔 → 둘 다 → 잡음 억제만 → 끔", "ns".equals(CallAudio.nextNoiseFx("both"))
                    && "off".equals(CallAudio.nextNoiseFx("ns")) && "both".equals(CallAudio.nextNoiseFx("off"))
                    && "both".equals(CallAudio.nextNoiseFx(null)), "");
            check("둘 다: 잡음 억제·자동 음량 모두", CallAudio.wantNoiseSuppressor("both") && CallAudio.wantGainControl("both"), "");
            check("잡음 억제만: 자동 음량은 안 붙임", CallAudio.wantNoiseSuppressor("ns") && !CallAudio.wantGainControl("ns"), "");
            check("끔: 둘 다 안 붙임 (1.38 처럼)", !CallAudio.wantNoiseSuppressor("off") && !CallAudio.wantGainControl("off"), "");
            check("효과 열쇠: 끼어들기·잡음 설정이 바뀌면 달라짐", !CallAudio.effectsKey(true, "both").equals(CallAudio.effectsKey(true, "ns"))
                    && !CallAudio.effectsKey(true, "both").equals(CallAudio.effectsKey(false, "both"))
                    && CallAudio.effectsKey(false, null).equals(CallAudio.effectsKey(false, "off")), CallAudio.effectsKey(true, "both"));
            check("설정 이름", "잡음 억제 + 자동 음량".equals(CallAudio.noiseFxText("both")) && "잡음 억제만".equals(CallAudio.noiseFxText("ns"))
                    && "끔".equals(CallAudio.noiseFxText("off")), "");
        }
        {
            check("녹음 장치: 블루투스 이어폰 '종류:제품명'", "bluetooth:Galaxy Buds4 Pro".equals(CallAudio.routedMicId(CallAudio.TYPE_BLUETOOTH_SCO, " Galaxy Buds4 Pro ")),
                    CallAudio.routedMicId(CallAudio.TYPE_BLUETOOTH_SCO, "Galaxy Buds4 Pro"));
            check("녹음 장치: 폰 마이크는 이름 없이 phone, 이름 없는 이어폰은 종류만, 모르면 빈 글",
                    "phone".equals(CallAudio.routedMicId(CallAudio.TYPE_BUILTIN_MIC, "SM-F981N"))
                            && "bluetooth".equals(CallAudio.routedMicId(CallAudio.TYPE_BLUETOOTH_SCO, ""))
                            && "".equals(CallAudio.routedMicId(0, null)), CallAudio.routedMicId(CallAudio.TYPE_BUILTIN_MIC, "SM-F981N"));
            String longName = "가나다라마바사아자차카타파하가나다라마바사아자차카타파하가나다라마바사아자차카타파하";
            String id = CallAudio.routedMicId(CallAudio.TYPE_WIRED_HEADSET, longName + "\n");
            check("녹음 장치 이름은 40자까지·줄바꿈 없음", id.startsWith("wired:") && id.length() == 46 && !id.contains("\n"), id);
            check("이어폰으로 듣기로 했는데 폰 마이크면 폰 마이크로 떨어짐", CallAudio.micFallback("bluetooth", "phone")
                    && CallAudio.micFallback("wired", "phone"), "");
            check("이어폰 그대로·처음부터 폰 마이크·모름은 떨어짐 아님", !CallAudio.micFallback("bluetooth", "bluetooth")
                    && !CallAudio.micFallback("phone", "phone") && !CallAudio.micFallback("", "phone")
                    && !CallAudio.micFallback("bluetooth", ""), "");
        }
        {
            // 끊김 진단 (DropMeter): 20ms 조각에 말소리(사인파 3000)를 넣고, 사이에 정확히 0 인 구간·'딱' 튐을 넣는다
            Random rnd45 = new Random(45);
            CallAudio.DropMeter m = new CallAudio.DropMeter();
            int ev = 0;
            for (int i = 0; i < 50; i++) ev += m.offer(frame(3000, i, rnd45), F);
            check("말소리·작은 잡음만이면 끊김 0", ev == 0 && m.total() == 0, m.gaps() + "/" + m.clicks());
            CallAudio.DropMeter hm = new CallAudio.DropMeter();
            int hev = 0;
            for (int k = 0; k < 100; k++) { // 큰 목소리 (배음 4kHz 까지 합 약 12000) + 'ㅅ' 같은 센 바람 소리 (잡음 4000)
                short[] f = new short[F];
                for (int i = 0; i < F; i++) {
                    double t = (double) (k * F + i) / R, v = 0;
                    for (int hn = 1; hn <= 18; hn++) v += 1300.0 / hn * Math.sin(2 * Math.PI * 220 * hn * t + hn);
                    if (k % 5 == 0) v += rnd45.nextGaussian() * 4000 * Math.sin(Math.PI * i / F); // 바람 소리는 서서히 커졌다 작아진다
                    f[i] = (short) Math.max(-32768, Math.min(32767, Math.round(v * 2.5)));
                }
                hev += hm.offer(f, F);
            }
            check("큰 목소리·센 바람 소리도 끊김 0 (평균 차이의 8배를 넘어야 튐)", hev == 0, hm.gaps() + "/" + hm.clicks());
            short[] g = frame(3000, 50, rnd45);
            for (int i = 100; i < 220; i++) g[i] = 0; // 7.5ms 패킷 하나가 0 으로
            int e1 = m.offer(g, F);
            check("말하는 중 7.5ms 가 정확히 0 으로 뚝 끊기면 gap 1", e1 == 1 && m.gaps() == 1 && m.clicks() == 0, e1 + " " + m.gaps() + "/" + m.clicks());
            short[] c = frame(3000, 51, rnd45);
            c[160] = 25000;
            int e2 = m.offer(c, F);
            check("한 샘플이 '딱' 튀면 click 1", e2 == 1 && m.clicks() == 1, m.clicks());
            short[] c2 = frame(3000, 52, rnd45);
            c2[50] = 25000;
            c2[200] = -25000;
            check("한 조각에 튐이 여러 번이어도 1번만", m.offer(c2, F) == 1 && m.clicks() == 2, m.clicks());
            short[] gc = frame(3000, 53, rnd45);
            for (int i = 100; i < 200; i++) gc[i] = 0;
            gc[200] = 20000; // 끊겼다 다시 이어지는 곳의 튐은 gap 하나로만
            check("끊김 뒤 튐은 gap 으로만 (같은 조각에서 click 을 또 세지 않음)", m.offer(gc, F) == 1 && m.gaps() == 2 && m.clicks() == 2,
                    m.gaps() + "/" + m.clicks());
            check("total = gap + click", m.total() == 4, m.total());
        }
        {
            Random rnd7 = new Random(7);
            CallAudio.DropMeter m = new CallAudio.DropMeter();
            short[] z = new short[F];
            for (int i = 0; i < 10; i++) m.offer(z, F);  // 녹음 처음의 0 (마이크가 켜지는 중)
            m.offer(frame(3000, 0, rnd7), F);
            check("녹음 처음의 0 은 끊김이 아님", m.total() == 0, m.total());
            for (int i = 0; i < 10; i++) m.offer(z, F);  // 200ms 0 = 마이크를 쉰 것 (100ms 넘음)
            m.offer(frame(3000, 1, rnd7), F);
            check("100ms 넘게 0 이면 쉰 것 — 끊김 아님", m.total() == 0, m.total());
            short[] fade = new short[F];
            for (int i = 0; i < 100; i++) fade[i] = (short) (100 - i);   // 조용해지며 0 으로 (이어폰의 잡음 문 닫힘)
            for (int i = 200; i < F; i++) fade[i] = (short) (i - 199);     // 다시 작게 열림
            check("작은 소리 끝에서 0 이 되었다 작게 열리는 잡음 문은 끊김 아님", m.offer(fade, F) == 0, m.total());
            short[] quiet = new short[F];
            for (int i = 0; i < F; i++) quiet[i] = (short) (rnd7.nextGaussian() * 40);
            quiet[100] = 300; // 조용한 방의 작은 튐 (9000 미만)
            check("작은 튐은 click 아님", m.offer(quiet, F) == 0, m.total());
            short[] g = frame(3000, 3, rnd7);
            for (int i = 0; i < 60; i++) g[i] = 0;
            m.restart(); // 녹음을 멈췄다 켬 — 앞뒤를 잇지 않는다
            check("녹음을 멈췄다 켠 직후의 0 은 끊김 아님", m.offer(g, F) == 0, m.total());
            check("끊김 기준: 3ms~100ms·앞뒤 소리 400 이상·튐 9000·평균의 8배",
                    CallAudio.DropMeter.GAP_MIN == 48 && CallAudio.DropMeter.GAP_MAX == 1600 && CallAudio.DropMeter.GAP_EDGE == 400
                            && CallAudio.DropMeter.CLICK_ABS == 9000 && CallAudio.DropMeter.CLICK_RATIO == 8, "");
        }
        {
            check("설정 창 한 줄: 둘 다 붙음·끊김 2번", "이번 통화: 잡음 억제 켜짐 · 자동 음량 켜짐 · 소리 끊김 2번 (짐작)"
                    .equals(CallAudio.fxStatusText("both", true, true, "ns,agc,aec", false, 2)), CallAudio.fxStatusText("both", true, true, "ns,agc,aec", false, 2));
            check("설정 창 한 줄: 폰에 없으면 없다고·폰 마이크로 떨어지면 경고",
                    "이번 통화: 이 폰엔 잡음 억제 없음 · 자동 음량 못 켬 · ⚠ 이어폰이 아니라 폰 마이크로 녹음 중"
                            .equals(CallAudio.fxStatusText("both", false, false, "agc", true, 0)), CallAudio.fxStatusText("both", false, false, "agc", true, 0));
            check("설정 창 한 줄: 끔·잡음 억제만", "이번 통화: 잡음 억제 끔".equals(CallAudio.fxStatusText("off", false, false, "ns,agc", false, 0))
                    && "이번 통화: 잡음 억제 켜짐".equals(CallAudio.fxStatusText("ns", true, false, "ns,agc", false, 0)), "");
        }

        System.out.println("현재 위치 한 번 (1.49 — LocationOnce·통화 질문 geo)");
        {
            String[] yes = {"여기서 강남역까지 얼마나 걸려?", "시청 어떻게 가", "길찾기 해 줘", "회사까지 경로 알려줘", "주변 맛집",
                    "근처 약국", "여기 어디야", "내가 있는 곳 날씨", "오늘 날씨 어때", "얼마나걸려", "어떻게가요", "있는곳 알려줘"};
            boolean allYes = true;
            for (String q : yes) allYes &= LocationOnce.wantsGeo(q);
            check("위치 단서가 있는 질문 (띄어쓰기 무시)", allYes, "");
            check("단서 없는 질문·빈 글은 위치를 안 붙임", !LocationOnce.wantsGeo("오늘 일정 알려줘") && !LocationOnce.wantsGeo("메일 정리해 줘")
                    && !LocationOnce.wantsGeo("") && !LocationOnce.wantsGeo(null), "");
            check("시간 제한 1~30초 (모르면 8초)", LocationOnce.clampTimeout(0) == 8000 && LocationOnce.clampTimeout(-5) == 8000
                    && LocationOnce.clampTimeout(200) == 1000 && LocationOnce.clampTimeout(5000) == 5000
                    && LocationOnce.clampTimeout(999_999) == 30000, "");
            check("마지막 위치 고르기: 90초 안의 것만", LocationOnce.pick(new long[]{100_000, 200_000}, new float[]{5, 5}, 90_000) == -1
                    && LocationOnce.pick(new long[]{100_000, 30_000}, new float[]{5, 50}, 90_000) == 1, "");
            check("마지막 위치 고르기: 가장 새것에서 10초 안이면 정확한 쪽", LocationOnce.pick(new long[]{1_000, 8_000, 40_000},
                    new float[]{80, 12, 3}, 90_000) == 1, LocationOnce.pick(new long[]{1_000, 8_000, 40_000}, new float[]{80, 12, 3}, 90_000));
            check("마지막 위치 고르기: 정확도 모름(0)은 가장 나쁨·나이 음수·빈 목록 제외",
                    LocationOnce.pick(new long[]{1_000, 2_000}, new float[]{0, 30}, 90_000) == 1
                            && LocationOnce.pick(new long[]{-1}, new float[]{5}, 90_000) == -1
                            && LocationOnce.pick(new long[0], new float[0], 90_000) == -1
                            && LocationOnce.pick(null, null, 90_000) == -1, "");
            JSONObject fix = new JSONObject().put("lat", 37.4979512345).put("lon", 127.0276198765).put("accuracy", 25)
                    .put("age", 3000).put("provider", "fused");
            JSONObject g = LocationOnce.geoOf(fix);
            check("서버로 보낼 geo {lat, lon, accuracy} (소수 6자리, 나이·제공자는 빼고)", g != null && g.length() == 3
                    && g.getDouble("lat") == 37.497951 && g.getDouble("lon") == 127.02762 && g.getInt("accuracy") == 25, g);
            check("오류·빈 결과면 geo 없음", LocationOnce.geoOf(LocationOnce.err("permission")) == null && LocationOnce.geoOf(null) == null, "");
            check("상태 한 줄: sent·stale·오류", "sent:25m".equals(LocationOnce.note(fix))
                    && "stale:25m".equals(LocationOnce.note(new JSONObject(fix.toString()).put("stale", true)))
                    && "timeout".equals(LocationOnce.note(LocationOnce.err("timeout"))) && "none".equals(LocationOnce.note(null)), "");
            JSONObject withGeo = new JSONObject(CallAudio.askBody("근처 약국", "s1", g));
            check("묻기 본문에 geo (단서가 있고 권한이 있을 때)", "근처 약국".equals(withGeo.optString("text")) && "s1".equals(withGeo.optString("session"))
                    && withGeo.optJSONObject("geo") != null && withGeo.getJSONObject("geo").getDouble("lat") == 37.497951, withGeo);
            check("geo 가 없으면 예전 본문 그대로", !new JSONObject(CallAudio.askBody("근처 약국", "s1", null)).has("geo")
                    && CallAudio.askBody("hi", "s").equals(CallAudio.askBody("hi", "s", null))
                    && !new JSONObject(CallAudio.askBody("hi", "s", new JSONObject().put("error", "x"))).has("geo"), "");
            check("90초·10분·질문 때 4초", LocationOnce.FRESH_MS == 90_000 && LocationOnce.STALE_MAX_MS == 600_000
                    && LocationOnce.ASK_TIMEOUT_MS == 4_000, "");
        }

        System.out.println("\n" + ok + "개 통과, " + fail + "개 실패");
        if (fail > 0) System.exit(1);
    }
}
