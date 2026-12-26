package app.jarvis.urlapp;

// 이어폰 통화 마이크(--bt-mic) 순수 판단 시험 (PC 자바, 안드로이드 없이).
//   javac -cp android.jar -d out shell/BtMic.java shell/NotifyJob.java … shell/test/BtMicTests.java
//   (실행: android.jar 를 classpath 에 — 순수 함수만 부른다)

public class BtMicTests {
    static int ok = 0, fail = 0;

    static void check(String label, boolean cond, Object detail) {
        if (cond) ok++;
        else fail++;
        System.out.println("  [" + (cond ? "통과" : "실패") + "] " + label + (cond ? "" : " — " + detail));
    }

    public static void main(String[] args) {
        final int SCO = BtMic.TYPE_BLUETOOTH_SCO, BLE = BtMic.TYPE_BLE_HEADSET;
        final int SPEAKER = 2, EARPIECE = 1, WIRED = 3, USB = 22, HEARING_AID = 23;

        System.out.println("통화용 장치 고르기");
        check("이어폰(SCO)이 있으면 그것", BtMic.pick(new int[] {EARPIECE, SPEAKER, SCO}) == 2, "");
        check("SCO 와 LE 헤드셋이 같이 있으면 SCO 먼저", BtMic.pick(new int[] {BLE, SPEAKER, SCO}) == 2, "");
        check("LE 오디오 헤드셋만 있으면 그것", BtMic.pick(new int[] {EARPIECE, SPEAKER, BLE}) == 2, "");
        check("폰 스피커·수화부·유선·USB·보청기만 있으면 없음(-1) → 폰 마이크",
                BtMic.pick(new int[] {EARPIECE, SPEAKER, WIRED, USB, HEARING_AID}) == -1, "");
        check("빈 목록·null 이면 없음", BtMic.pick(new int[0]) == -1 && BtMic.pick(null) == -1, "");
        check("AudioDeviceInfo 의 숫자와 같음 (SCO 7, BLE 헤드셋 26)", SCO == 7 && BLE == 26, SCO + "," + BLE);

        System.out.println("통화 길을 열어도 되는 때");
        check("보통 모드면 연다", BtMic.canStart(BtMic.MODE_NORMAL, false), "");
        check("전화 통화 중(IN_CALL)이면 건드리지 않음", !BtMic.canStart(BtMic.MODE_IN_CALL, false)
                && !BtMic.canStart(BtMic.MODE_IN_CALL, true), "");
        check("전화가 울리는 중(RINGTONE)이면 건드리지 않음", !BtMic.canStart(BtMic.MODE_RINGTONE, false), "");
        check("다른 통화 앱이 통신 모드로 쓰는 중이면 건드리지 않음", !BtMic.canStart(BtMic.MODE_IN_COMMUNICATION, false), "");
        check("우리가 바꿔 둔 통신 모드면 이어서 쓴다", BtMic.canStart(BtMic.MODE_IN_COMMUNICATION, true), "");
        check("모드 숫자가 AudioManager 와 같음", BtMic.MODE_NORMAL == 0 && BtMic.MODE_RINGTONE == 1
                && BtMic.MODE_IN_CALL == 2 && BtMic.MODE_IN_COMMUNICATION == 3, "");

        System.out.println("이유 문구");
        for (String r : new String[] {"off", "not-built", "none", "busy", "refused", "failed", "lost", "unsupported", "background"}) {
            String t = BtMic.reasonText(r);
            check("이유 '" + r + "' 는 한국어 문구", t != null && !t.isEmpty() && t.matches(".*[가-힣].*"), t);
        }
        check("이유가 없으면 빈 문구, 모르는 이유는 일반 문구", BtMic.reasonText("").isEmpty() && BtMic.reasonText(null).isEmpty()
                && !BtMic.reasonText("weird").isEmpty(), BtMic.reasonText("weird"));
        check("기다리는 시간: 최대 1.5초, 붙은 뒤 0.2초, 듣기 뒤 놓기까지 2.5초",
                BtMic.WAIT_MS == 1500 && BtMic.SETTLE_MS == 200 && Voice.BT_LINGER_MS == 2500, "");

        System.out.println("일반 대화 자동 사용 (1.34)");
        check("기본 꺼짐 — 이어폰을 꽂아도 평소 대화는 폰 마이크로 ('띡' 소리·느림 없음)", !BtMic.DEFAULT_ON, "");
        check("1.34 로 올릴 때 한 번 끄는 표시와 저장 이름", "reset134".equals(BtMic.KEY_RESET) && "on".equals(BtMic.KEY_ON), "");

        System.out.println("bt-mic 시험: " + ok + "개 통과, " + fail + "개 실패");
        if (fail > 0) System.exit(1);
    }
}
