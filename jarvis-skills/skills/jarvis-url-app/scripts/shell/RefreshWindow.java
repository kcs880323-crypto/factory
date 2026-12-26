package app.jarvis.urlapp;

// 위젯 자동 새로고침을 하는 때 (순수 자바 — PC 에서 시험). 위젯 스크립트의 "// urlapp:refresh-hours 8-20"·"// urlapp:refresh-days 1-5"
// (2026-12-01 GA HUB: "평일 업무시간(08:00~20:00)에만 30분 간격, 밤·주말은 멈춤 — Google Cloud 요금"). 정하지 않으면 늘.
// 위젯의 새로고침 단추·앱을 열 때는 이 창과 상관없이 바로 새로 고친다.

public final class RefreshWindow {
    private RefreshWindow() {
    }

    /**
     * @param isoDay      요일 (1 = 월 … 7 = 일)
     * @param minuteOfDay 0 ~ 1439
     * @param hours       {시작 시, 끝 시} — 시작 시각부터 끝 시각 전까지 (8-20 = 08:00~19:59). null 이면 하루 종일
     * @param days        새로 고치는 요일들 (1~7). null·빈 것이면 매일
     */
    public static boolean allowed(int isoDay, int minuteOfDay, int[] hours, int[] days) {
        if (days != null && days.length > 0) {
            boolean ok = false;
            for (int d : days) ok |= d == isoDay;
            if (!ok) return false;
        }
        if (hours != null && hours.length == 2) {
            int start = hours[0] * 60, end = hours[1] * 60;
            if (start < end) return minuteOfDay >= start && minuteOfDay < end;
            if (start > end) return minuteOfDay >= start || minuteOfDay < end; // 밤을 넘는 창 (예: 22-6)
        }
        return true;
    }

    /**
     * 사이트를 열지 않는 새로고침(urlapp:refresh-offline)에서 보내도 되는 요청인지.
     * 사이트 서버(앱의 주소들)와 Gemini·Vertex AI 는 늘 막고, 허락 목록이 있으면 그 주소(와 하위 주소)만 보낸다.
     */
    public static boolean offlineAllowed(String scheme, String host, String[] siteHosts, String[] allow) {
        String h = host == null ? "" : host.toLowerCase(java.util.Locale.ROOT);
        if (!"https".equals(scheme) || h.isEmpty()) return false;
        if (h.equals("generativelanguage.googleapis.com") || h.endsWith("aiplatform.googleapis.com") || h.contains("gemini")) {
            return false; // 위젯 새로고침에서는 챗봇(Gemini)을 절대 부르지 않는다
        }
        for (String s : siteHosts == null ? new String[0] : siteHosts) {
            String o = s == null ? "" : s.toLowerCase(java.util.Locale.ROOT);
            if (!o.isEmpty() && (h.equals(o) || h.endsWith("." + o))) return false; // 사이트 서버(Cloud Run 등)를 깨우지 않는다
        }
        if (allow == null || allow.length == 0) return true;
        for (String s : allow) {
            String a = s == null ? "" : s.toLowerCase(java.util.Locale.ROOT);
            if (!a.isEmpty() && (h.equals(a) || h.endsWith("." + a))) return true;
        }
        return false;
    }

    /** java.util.Calendar 의 DAY_OF_WEEK(1 = 일 … 7 = 토) → 1 = 월 … 7 = 일. */
    public static int isoDay(int calendarDay) {
        return calendarDay == 1 ? 7 : calendarDay - 1;
    }
}
