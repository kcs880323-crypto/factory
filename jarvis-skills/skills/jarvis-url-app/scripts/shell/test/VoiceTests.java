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

        System.out.println("\nvoice 시험: " + ok + "개 통과, " + fail + "개 실패");
        if (fail > 0) System.exit(1);
    }
}
