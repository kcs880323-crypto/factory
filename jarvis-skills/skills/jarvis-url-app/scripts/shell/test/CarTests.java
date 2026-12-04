package app.jarvis.urlapp;

// 차량 블루투스 이름 맞추기 시험 (PC 자바, 안드로이드 없이).
//   javac -cp json.jar:android.jar -d out shell/CarBt.java shell/NotifyJob.java … shell/test/CarTests.java
//   (실행: android.jar 를 classpath 에 — 순수 함수만 부른다)

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;

public class CarTests {
    static int ok = 0, fail = 0;

    static void check(String label, boolean cond, Object detail) {
        if (cond) ok++;
        else fail++;
        System.out.println("  [" + (cond ? "통과" : "실패") + "] " + label + (cond ? "" : " — " + detail));
    }

    public static void main(String[] args) {
        System.out.println("차량 블루투스 이름");
        String p = CarBt.DEFAULT_PATTERN;
        for (String n : new String[] {"Sportage", "SPORTAGE 1234", "기아 스포티지", "스포티지", "KIA MOTORS", "Kia",
                "My Car", "Hyundai BT", "GENESIS GV80", "Car Multimedia", "현대차", "car", "Android Auto"}) {
            check("차로 봄: " + n, CarBt.matches(n, p), n);
        }
        for (String n : new String[] {"Galaxy Buds2 Pro", "Nokia BH-705", "Scarlet Speaker", "Autobahn 헤드셋", "Cardio Band",
                "AirPods", "JBL Flip 5", "", null, "Skia"}) {
            check("차 아님: " + n, !CarBt.matches(n, p), n);
        }
        check("패턴 낱말: | 와 , 로 나눔, 소문자, 빈칸 정리, 중복·빈 것 뺌",
                CarBt.tokens(" Sportage | KIA,,My  Car |kia").equals(Arrays.asList("sportage", "kia", "my car")),
                CarBt.tokens(" Sportage | KIA,,My  Car |kia"));
        StringBuilder many = new StringBuilder();
        for (int i = 0; i < 30; i++) many.append("dev").append(i).append('|');
        check("낱말은 20개까지, 30자 넘는 낱말은 뺌", CarBt.tokens(many.toString()).size() == 20
                && CarBt.tokens("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa|ok").equals(Arrays.asList("ok")), CarBt.tokens(many.toString()).size());
        check("사용자 패턴: 긴 낱말은 포함으로 (대소문자 무시)", CarBt.matches("Mom's EV6 Audio", "ev6 audio")
                && !CarBt.matches("Mom's EV6", "ev6 audio"), "");
        check("짧은 영문 낱말은 낱말 단위: ev6 는 'EV6' 는 맞고 'EV60' 은 아님", CarBt.matches("KIA EV6", "ev6")
                && !CarBt.matches("EV60 speaker", "ev6"), "");
        check("빈 패턴이면 아무것도 차 아님", !CarBt.matches("Sportage", "") && !CarBt.matches("Sportage", null), "");

        System.out.println("연결된 기기 → 차?");
        List<String> none = Collections.emptyList();
        check("이름이 맞으면 차", CarBt.isCar(Arrays.asList("Galaxy Buds2", "Sportage"), none, p, new HashSet<>()), "");
        check("이름이 안 맞아도 설정에서 고른 기기(주소, 대소문자 무시)면 차",
                CarBt.isCar(Arrays.asList("BT-Audio"), Arrays.asList("aa:bb:cc:dd:ee:ff"), p,
                        new HashSet<>(Arrays.asList("AA:BB:CC:DD:EE:FF"))), "");
        check("이어폰만 연결돼 있으면 차 아님", !CarBt.isCar(Arrays.asList("Galaxy Buds2 Pro"), Arrays.asList("11:22:33:44:55:66"), p,
                new HashSet<>(Arrays.asList("AA:BB:CC:DD:EE:FF"))), "");
        check("아무것도 연결 안 됨 → 차 아님", !CarBt.isCar(none, none, p, new HashSet<>()), "");

        System.out.println("car 시험: " + ok + "개 통과, " + fail + "개 실패");
        if (fail > 0) System.exit(1);
    }
}
