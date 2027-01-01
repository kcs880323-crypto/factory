package app.jarvis.urlapp;

// 위젯 자동 새로고침의 때·사이트를 열지 않는 새로고침의 요청 막기 시험 (PC 자바, 안드로이드 없이).
//   javac -d out shell/RefreshWindow.java shell/test/RefreshTests.java && java -cp out app.jarvis.urlapp.RefreshTests

public class RefreshTests {
    static int ok = 0, fail = 0;

    static void check(String label, boolean cond, Object detail) {
        if (cond) ok++;
        else fail++;
        System.out.println("  [" + (cond ? "통과" : "실패") + "] " + label + (cond ? "" : " — " + detail));
    }

    static int hm(int h, int m) {
        return h * 60 + m;
    }

    public static void main(String[] args) {
        System.out.println("자동 새로고침 때 (평일 8~20시)");
        int[] hours = {8, 20}, weekdays = {1, 2, 3, 4, 5};
        check("월 08:00 은 됨", RefreshWindow.allowed(1, hm(8, 0), hours, weekdays), "");
        check("금 19:59 는 됨", RefreshWindow.allowed(5, hm(19, 59), hours, weekdays), "");
        check("수 07:59 는 안 됨 (아침 전)", !RefreshWindow.allowed(3, hm(7, 59), hours, weekdays), "");
        check("화 20:00 은 안 됨 (저녁)", !RefreshWindow.allowed(2, hm(20, 0), hours, weekdays), "");
        check("목 새벽 3시 안 됨", !RefreshWindow.allowed(4, hm(3, 0), hours, weekdays), "");
        check("토 12:00 안 됨 (주말)", !RefreshWindow.allowed(6, hm(12, 0), hours, weekdays), "");
        check("일 10:00 안 됨 (주말)", !RefreshWindow.allowed(7, hm(10, 0), hours, weekdays), "");
        check("정하지 않으면 늘 됨", RefreshWindow.allowed(7, hm(3, 0), null, null) && RefreshWindow.allowed(6, 0, null, new int[0]), "");
        check("밤을 넘는 창 22-6: 23시·5시 됨, 12시 안 됨", RefreshWindow.allowed(1, hm(23, 0), new int[] {22, 6}, null)
                && RefreshWindow.allowed(1, hm(5, 0), new int[] {22, 6}, null) && !RefreshWindow.allowed(1, hm(12, 0), new int[] {22, 6}, null), "");
        check("요일 변환: Calendar 일요일(1)→7, 월요일(2)→1, 토요일(7)→6",
                RefreshWindow.isoDay(1) == 7 && RefreshWindow.isoDay(2) == 1 && RefreshWindow.isoDay(7) == 6, "");

        System.out.println("사이트를 열지 않는 새로고침의 요청");
        String[] site = {"corporate-hub-2025-1067647975588.us-west1.run.app", "ajgahub.ai.studio"};
        String[] allow = {"firestore.googleapis.com", "identitytoolkit.googleapis.com", "securetoken.googleapis.com"};
        check("Firestore·로그인 주소는 보냄", RefreshWindow.offlineAllowed("https", "firestore.googleapis.com", site, allow)
                && RefreshWindow.offlineAllowed("https", "identitytoolkit.googleapis.com", site, allow)
                && RefreshWindow.offlineAllowed("https", "securetoken.googleapis.com", site, allow), "");
        check("사이트 서버(Cloud Run·사이트 주소와 하위)는 막음", !RefreshWindow.offlineAllowed("https", site[0], site, allow)
                && !RefreshWindow.offlineAllowed("https", "ajgahub.ai.studio", site, allow)
                && !RefreshWindow.offlineAllowed("https", "www.ajgahub.ai.studio", site, allow), "");
        check("Gemini·Vertex AI 는 허락 목록에 있어도 막음",
                !RefreshWindow.offlineAllowed("https", "generativelanguage.googleapis.com", site, new String[] {"generativelanguage.googleapis.com"})
                        && !RefreshWindow.offlineAllowed("https", "us-central1-aiplatform.googleapis.com", site, null)
                        && !RefreshWindow.offlineAllowed("https", "gemini.google.com", site, null), "");
        check("허락 목록 밖은 막음 (예: 다른 Google·다른 사이트)", !RefreshWindow.offlineAllowed("https", "www.google.com", site, allow)
                && !RefreshWindow.offlineAllowed("https", "example.com", site, allow), "");
        check("https 가 아니면 막음", !RefreshWindow.offlineAllowed("http", "firestore.googleapis.com", site, allow)
                && !RefreshWindow.offlineAllowed(null, "firestore.googleapis.com", site, allow), "");
        check("허락 목록이 없으면 사이트·Gemini 만 막고 나머지는 보냄", RefreshWindow.offlineAllowed("https", "example.com", site, null)
                && !RefreshWindow.offlineAllowed("https", site[0], site, null), "");

        System.out.println("refresh 시험: " + ok + "개 통과, " + fail + "개 실패");
        if (fail > 0) System.exit(1);
    }
}
