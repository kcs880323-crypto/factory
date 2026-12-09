package app.jarvis.urlapp;

// 음성(Voice) 계속 듣기 판단 시험 (PC 자바, 안드로이드 없이 — 순수 함수만): 1.35 '말하는 중 마이크가 꺼졌다 켜짐' 고침.
//   javac -cp json.jar:android.jar -d out shell/*.java shell/test/VoiceTests.java
//   java -cp json.jar:out:android.jar app.jarvis.urlapp.VoiceTests

import android.speech.SpeechRecognizer;

public class VoiceTests {
    static int ok = 0, fail = 0;

    static void check(String label, boolean cond, Object detail) {
        if (cond) ok++;
        else fail++;
        System.out.println("  [" + (cond ? "통과" : "실패") + "] " + label + (cond ? "" : " — " + detail));
    }

    public static void main(String[] args) {
        final int NO_MATCH = SpeechRecognizer.ERROR_NO_MATCH, TIMEOUT = SpeechRecognizer.ERROR_SPEECH_TIMEOUT,
                BUSY = SpeechRecognizer.ERROR_RECOGNIZER_BUSY, CLIENT = SpeechRecognizer.ERROR_CLIENT,
                NETWORK = SpeechRecognizer.ERROR_NETWORK, AUDIO = SpeechRecognizer.ERROR_AUDIO,
                PERM = SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS;
        final int FIN = Voice.NEXT_FINISH, RE = Voice.NEXT_RESTART, NEW = Voice.NEXT_RECREATE;

        System.out.println("무음 허용 (1.35)");
        check("계속 듣기 무음 허용 5초·4초·최소 15초", Voice.SILENCE_MS == 5000 && Voice.POSSIBLY_SILENCE_MS == 4000 && Voice.MIN_LENGTH_MS == 15000, "");
        check("늘리는 때: 계속 듣기 + 중간 결과를 받을 때만", Voice.longSilence(true, true) && !Voice.longSilence(true, false)
                && !Voice.longSilence(false, true) && !Voice.longSilence(false, false), "");

        System.out.println("계속 듣기 — 다음에 할 일");
        check("한 마디 듣기(continuous=false)는 늘 끝", Voice.next(false, false, NO_MATCH, 0, 0) == FIN
                && Voice.next(false, false, BUSY, 0, 0) == FIN, "");
        check("stop 을 불렀으면 끝", Voice.next(true, true, NO_MATCH, 0, 0) == FIN && Voice.next(true, true, BUSY, 0, 0) == FIN, "");
        check("말이 없음(NO_MATCH·SPEECH_TIMEOUT)이면 알리지 않고 그 자리에서 다시", Voice.next(true, false, NO_MATCH, 0, 0) == RE
                && Voice.next(true, false, TIMEOUT, 3, 0) == RE, "");
        check("말 없이 " + Voice.QUIET_MAX + "번 다시 들었으면 끝 (사이트가 정함)", Voice.next(true, false, NO_MATCH, Voice.QUIET_MAX - 1, 0) == RE
                && Voice.next(true, false, NO_MATCH, Voice.QUIET_MAX, 0) == FIN, "");
        check("인식기 바쁨·클라이언트 오류는 새로 만들어 다시 (2번까지)", Voice.next(true, false, BUSY, 0, 0) == NEW
                && Voice.next(true, false, CLIENT, 0, 1) == NEW && Voice.next(true, false, BUSY, 0, Voice.BUSY_MAX) == FIN, "");
        check("네트워크·마이크·권한 오류는 끝 (사이트에 알림)", Voice.next(true, false, NETWORK, 0, 0) == FIN
                && Voice.next(true, false, AUDIO, 0, 0) == FIN && Voice.next(true, false, PERM, 0, 0) == FIN, "");
        check("오류 이름: 말 없음 → no-speech, 바쁨 → aborted", "no-speech".equals(Voice.errorName(NO_MATCH))
                && "no-speech".equals(Voice.errorName(TIMEOUT)) && "aborted".equals(Voice.errorName(BUSY)), "");

        System.out.println("목소리 고르기 (1.37, TtsPick)");
        java.util.List<TtsPick.Cand> sam = java.util.Arrays.asList(
                new TtsPick.Cand("ko-KR-SMTm00", "ko-KR", 400, false, false),
                new TtsPick.Cand("ko-KR-SMTf00", "ko-KR", 400, false, false),
                new TtsPick.Cand("en-US-SMTf00", "en-US", 500, false, false),
                new TtsPick.Cand("ko-KR-SMTl01", "ko-KR", 300, false, false));
        TtsPick.Cand b = TtsPick.best(sam, "ko-KR", true);
        check("삼성: 한국어 고음질 여성(SMTf00)을 고른다 (남성·보통 음질·다른 말 제외)", b != null && "ko-KR-SMTf00".equals(b.name), b == null ? null : b.name);
        java.util.List<TtsPick.Cand> goo = java.util.Arrays.asList(
                new TtsPick.Cand("ko-kr-x-koc-local", "ko-KR", 400, false, false),
                new TtsPick.Cand("ko-kr-x-kob-local", "ko-KR", 400, false, false),
                new TtsPick.Cand("ko-kr-x-ism-network", "ko-KR", 500, true, false),
                new TtsPick.Cand("ko-kr-x-kod-network", "ko-KR", 500, true, false),
                new TtsPick.Cand("ko-kr-x-ism-local", "ko-KR", 400, false, true));
        b = TtsPick.best(goo, "ko-KR", true);
        check("구글 + 인터넷: 최고음질 여성(ism-network)", b != null && "ko-kr-x-ism-network".equals(b.name), b == null ? null : b.name);
        b = TtsPick.best(goo, "ko-KR", false);
        check("구글 + 인터넷 없음: 폰 안 여성(kob-local) — 안 받은 목소리(notInstalled)는 빼고", b != null && "ko-kr-x-kob-local".equals(b.name),
                b == null ? null : b.name);
        java.util.List<TtsPick.Cand> mix = java.util.Arrays.asList(
                new TtsPick.Cand("ko-kr-x-kod-local", "ko-KR", 500, false, false),
                new TtsPick.Cand("ko-kr-x-kob-local", "ko-KR", 400, false, false));
        b = TtsPick.best(mix, "ko-KR", true);
        check("여성 톤 우선: 고음질 여성이 최고음질 남성보다 먼저", b != null && "ko-kr-x-kob-local".equals(b.name), b == null ? null : b.name);
        java.util.List<TtsPick.Cand> same = java.util.Arrays.asList(
                new TtsPick.Cand("voice-b", "ko-KR", 400, true, false),
                new TtsPick.Cand("voice-a", "ko-KR", 400, false, false),
                new TtsPick.Cand("voice-c", "ko", 400, false, false));
        b = TtsPick.best(same, "ko-KR", true);
        check("성별을 모르고 음질이 같으면 폰 안 목소리 → 나라까지 같은 말", b != null && "voice-a".equals(b.name), b == null ? null : b.name);
        check("고음질이 없으면 null (엔진 기본 그대로)", TtsPick.best(java.util.Arrays.asList(
                new TtsPick.Cand("ko-KR-low", "ko-KR", 300, false, false)), "ko-KR", true) == null
                && TtsPick.best(null, "ko-KR", true) == null && TtsPick.best(new java.util.ArrayList<>(), "ko-KR", true) == null, "");
        check("다른 말 목소리는 고르지 않는다", TtsPick.best(java.util.Arrays.asList(
                new TtsPick.Cand("en-us-x-tpf-local", "en-US", 500, false, false)), "ko-KR", true) == null, "");
        check("말 맞추기: ko-KR = ko_KR = kor-KOR, ko 만 같으면 1", TtsPick.langMatch("ko_KR", "ko-KR") == 2
                && TtsPick.langMatch("kor-KOR", "ko-KR") == 2 && TtsPick.langMatch("ko", "ko-KR") == 1
                && TtsPick.langMatch("en-US", "ko-KR") == 0 && TtsPick.langMatch("", "ko-KR") == 0, "");
        check("성별 짐작: 삼성 f/m, 구글 ism·kob/koc·kod, female/male, 모름", TtsPick.gender("ko-KR-SMTf01") == 1
                && TtsPick.gender("ko-KR-SMTm00") == -1 && TtsPick.gender("ko-kr-x-ism-local") == 1 && TtsPick.gender("ko-kr-x-kob-network") == 1
                && TtsPick.gender("ko-kr-x-koc-local") == -1 && TtsPick.gender("ko-kr-x-kod-network") == -1
                && TtsPick.gender("Korean Female") == 1 && TtsPick.gender("korean_male_2") == -1 && TtsPick.gender("ko-kr-x-abc") == 0
                && TtsPick.gender(null) == 0, "");
        check("음질 이름", "최고음질".equals(TtsPick.qualityText(500)) && "고음질".equals(TtsPick.qualityText(400))
                && "보통".equals(TtsPick.qualityText(300)), "");
        check("엔진 이름: 폰 기본·삼성·구글·그 밖은 폰이 준 이름", "폰 기본 엔진".equals(TtsPick.engineName("", ""))
                && "삼성 TTS".equals(TtsPick.engineName(TtsPick.SAMSUNG, "x")) && "Google 음성 서비스".equals(TtsPick.engineName(TtsPick.GOOGLE, ""))
                && "Acme TTS".equals(TtsPick.engineName("com.acme.tts", " Acme TTS ")) && "com.acme.tts".equals(TtsPick.engineName("com.acme.tts", "")), "");
        java.util.List<String[]> ord = TtsPick.order(java.util.Arrays.asList(new String[] {"com.acme.tts", "Acme"},
                new String[] {TtsPick.GOOGLE, "Google"}, new String[] {TtsPick.SAMSUNG, "Samsung"}, new String[] {TtsPick.GOOGLE, "dup"}));
        check("엔진 순서: 삼성 → 구글 → 그 밖 (겹치면 하나)", ord.size() == 3 && TtsPick.SAMSUNG.equals(ord.get(0)[0])
                && TtsPick.GOOGLE.equals(ord.get(1)[0]) && "com.acme.tts".equals(ord.get(2)[0]), ord.size());

        System.out.println("\nvoice 시험: " + ok + "개 통과, " + fail + "개 실패");
        if (fail > 0) System.exit(1);
    }
}
