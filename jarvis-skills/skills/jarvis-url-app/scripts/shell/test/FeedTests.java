package app.jarvis.urlapp;

// 사이트 JSON 위젯(--feed-widget, 1.50 '자비스 버스')의 읽기·정류장 전환 시험 (PC 자바, 안드로이드 없이).
//   javac -cp json.jar:android.jar -d out shell/FeedWidget.java shell/NotifyFeed.java … shell/test/FeedTests.java
//   (실행: json.jar 를 android.jar 보다 앞에)

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public class FeedTests {
    static int ok = 0, fail = 0;

    static void check(String label, boolean cond, Object detail) {
        if (cond) ok++;
        else fail++;
        System.out.println("  [" + (cond ? "통과" : "실패") + "] " + label + (cond ? "" : " — " + detail));
    }

    public static void main(String[] args) throws Exception {
        System.out.println("버스 위젯 응답 읽기");
        // PC 요청 20261221-192032-server-ee7d 의 예시 모양 그대로
        String sample = new JSONObject()
                .put("title", "🚌 실시간 버스 · 2곳")
                .put("rows", new JSONArray()
                        .put(new JSONObject().put("label", "[구리역→도농] 1-4번").put("value", "1분 · 1전").put("tone", "pos"))
                        .put(new JSONObject().put("label", "[효성→구리] 1330-4번").put("value", "2분 · 39석").put("tone", "pos"))
                        .put(new JSONObject().put("label", "[효성→구리] 9번").put("value", "도착 정보 없음").put("tone", "neg"))
                        .put(new JSONObject().put("label", "[구리역→도농] 88번").put("value", "12분").put("tone", "weird")))
                .put("note", "구리역→도농 / 효성→구리 · 19:15 기준")
                .put("open", "/urlapp-card/bus")
                .put("updated_at", "19:15:02")
                .put("refresh_sec", 15)
                .put("stations", new JSONArray()
                        .put(new JSONObject().put("id", "guri_to_donong").put("name", "구리역·롯데백화점")
                                .put("station_id", "221000240").put("direction", "도농 방면"))
                        .put(new JSONObject().put("id", "hyosung_to_guri").put("name", "효성해링턴타워")
                                .put("station_id", "221000999").put("direction", "구리역 방면")))
                .toString();
        FeedWidget.Parsed p = FeedWidget.parse(sample);
        check("모양을 읽음", p != null, sample);
        check("제목·아래 줄·여는 경로·기준 시각", p != null && p.title.equals("🚌 실시간 버스 · 2곳")
                && p.note.startsWith("구리역→도농") && p.open.equals("/urlapp-card/bus") && p.updated.equals("19:15:02")
                && p.refreshSec == 15, p == null ? null : p.title + "|" + p.open);
        check("줄 4개 (글·값·색)", p != null && p.rows.size() == 4 && p.rows.get(0)[0].equals("[구리역→도농] 1-4번")
                && p.rows.get(0)[1].equals("1분 · 1전") && p.rows.get(0)[2].equals("pos"), p == null ? null : p.rows.size());
        check("neg 는 흐린 줄, 모르는 tone 은 보통", p != null && p.rows.get(2)[2].equals("neg") && p.rows.get(3)[2].isEmpty(),
                p == null ? null : p.rows.get(3)[2]);
        check("정류장: station_id 를 서버에 보낼 값으로, 이름은 짧게", p != null && p.stations.size() == 2
                && p.stations.get(0).key.equals("221000240") && p.stations.get(1).key.equals("221000999")
                && p.stations.get(0).name.length() <= FeedWidget.STATION_NAME_MAX, p == null ? null : p.stations.size());

        // 줄이 많으면 앞 8줄만, 긴 글은 자름
        JSONArray many = new JSONArray();
        for (int i = 0; i < 12; i++) many.put(new JSONObject().put("label", "노선 " + i + " " + "가".repeat(60)).put("value", "9".repeat(40)));
        FeedWidget.Parsed m = FeedWidget.parse(new JSONObject().put("rows", many).toString());
        check("줄은 최대 8개", m != null && m.rows.size() == FeedWidget.MAX_ROWS, m == null ? null : m.rows.size());
        check("긴 글·값은 자르고 …", m != null && m.rows.get(0)[0].length() == FeedWidget.LABEL_MAX && m.rows.get(0)[0].endsWith("…")
                && m.rows.get(0)[1].length() == FeedWidget.VALUE_MAX, m == null ? null : m.rows.get(0)[0].length());

        // 이상한 응답: 로그인 화면(HTML)·rows 없음·빈 것 → null (지난 값을 지우지 않게)
        check("HTML(로그인 화면)은 읽지 않음", FeedWidget.parse("<!doctype html><title>로그인</title>") == null, "");
        check("rows 가 없으면 읽지 않음", FeedWidget.parse("{\"error\":\"login required\"}") == null, "");
        check("빈 글은 읽지 않음", FeedWidget.parse("") == null, "");
        check("rows 가 빈 배열이면 빈 위젯 (도착 정보가 없는 것도 값)", FeedWidget.parse("{\"rows\":[]}") != null
                && FeedWidget.parse("{\"rows\":[]}").rows.isEmpty(), "");

        // 열 경로는 같은 사이트 안만
        check("다른 사이트로 여는 경로는 버림", FeedWidget.parse("{\"rows\":[],\"open\":\"https://evil.example/x\"}").open.isEmpty()
                && FeedWidget.parse("{\"rows\":[],\"open\":\"//evil.example/x\"}").open.isEmpty()
                && FeedWidget.parse("{\"rows\":[],\"open\":\"/?open=bus\"}").open.equals("/?open=bus"), "");
        // 제어 문자·줄바꿈은 빈칸
        FeedWidget.Parsed c = FeedWidget.parse("{\"rows\":[{\"label\":\"a\\nb\\u0000c\",\"value\":\"1\"}]}");
        check("줄바꿈·제어 문자는 빈칸", c != null && c.rows.get(0)[0].equals("a b c"), c == null ? null : c.rows.get(0)[0]);
        // 정류장 값이 이상하면 뺀다 (주소에 붙으므로)
        FeedWidget.Parsed s = FeedWidget.parse("{\"rows\":[],\"stations\":[{\"station_id\":\"a b&c\",\"name\":\"x\"},"
                + "{\"id\":\"guri_to_donong\",\"name\":\"구리\"},{\"name\":\"id 없음\"}]}");
        check("정류장 값이 이상하면 빼고, station_id 가 없으면 id", s != null && s.stations.size() == 1
                && s.stations.get(0).key.equals("guri_to_donong"), s == null ? null : s.stations.size());

        System.out.println("정류장 전환 (전체 → 1번 → 2번 → 전체)");
        List<String> keys = Arrays.asList("221000240", "221000999");
        check("전체 → 1번", FeedWidget.nextStation(keys, "").equals("221000240"), "");
        check("1번 → 2번", FeedWidget.nextStation(keys, "221000240").equals("221000999"), "");
        check("2번 → 전체", FeedWidget.nextStation(keys, "221000999").isEmpty(), "");
        check("목록에 없는 값 → 전체", FeedWidget.nextStation(keys, "옛날 정류장").isEmpty(), "");
        check("정류장이 없으면 늘 전체", FeedWidget.nextStation(Collections.emptyList(), "x").isEmpty()
                && FeedWidget.nextStation(null, null).isEmpty(), "");

        System.out.println("위젯 누르기 (1.51: 다음 정류장 — 앱을 열지 않음)·정류장 이름·정류장별 저장");
        check("정류장 2곳 이상이면 누르면 다음 정류장", FeedWidget.tapCycles(2) && FeedWidget.tapCycles(3), "");
        check("1곳 이하면 누르면 새로고침", !FeedWidget.tapCycles(1) && !FeedWidget.tapCycles(0), "");
        List<FeedWidget.Station> st = p.stations;
        check("단추 글자: 전체 / 고른 정류장 이름 / 모르는 값은 전체",
                FeedWidget.stationLabel(st, "", true).equals("전체") && FeedWidget.stationLabel(st, "221000999", true).equals(st.get(1).name)
                        && FeedWidget.stationLabel(st, "없는값", true).equals("전체") && FeedWidget.stationLabel(null, "x", false).equals("All"),
                FeedWidget.stationLabel(st, "221000999", true));
        check("정류장별 저장 이름: 전체는 그대로, 정류장은 '이름:정류장'", FeedWidget.key("data", "").equals("data")
                && FeedWidget.key("at", "221000240").equals("at:221000240") && FeedWidget.key("data", null).equals("data"), "");

        System.out.println("읽을 주소");
        String o = "https://example.test";
        check("전체: 경로 그대로", "https://example.test/urlapp-bus.json".equals(FeedWidget.url(o, "/urlapp-bus.json", "")), "");
        check("정류장: ?station=", "https://example.test/urlapp-bus.json?station=221000240"
                .equals(FeedWidget.url(o, "/urlapp-bus.json", "221000240")), FeedWidget.url(o, "/urlapp-bus.json", "221000240"));
        check("경로에 ? 가 있으면 &station=", "https://example.test/x.json?a=1&station=s1".equals(FeedWidget.url(o, "/x.json?a=1", "s1")), "");
        check("이상한 정류장 값은 붙이지 않음", "https://example.test/urlapp-bus.json".equals(FeedWidget.url(o, "/urlapp-bus.json", "a&b=c")), "");
        check("다른 사이트 경로·사이트 없음은 null", FeedWidget.url(o, "//evil.example/x", "") == null
                && FeedWidget.url(o, "https://evil.example/x", "") == null && FeedWidget.url(null, "/x", "") == null, "");

        System.out.println("아래 줄");
        check("값 + 기준 시각(사이트가 줌) — 읽은 시각은 덧붙이지 않음",
                FeedWidget.noteLine(p, 1_000, 0, "", false, true).equals("구리역→도농 / 효성→구리 · 19:15 기준"),
                FeedWidget.noteLine(p, 1_000, 0, "", false, true));
        FeedWidget.Parsed q = FeedWidget.parse("{\"rows\":[],\"note\":\"2곳\",\"updated_at\":\"07:05:09\"}");
        check("note 에 기준 시각이 없으면 updated_at 의 시:분을 덧붙임", FeedWidget.noteLine(q, 1_000, 0, "", false, true).equals("2곳 · 07:05"),
                FeedWidget.noteLine(q, 1_000, 0, "", false, true));
        check("읽는 중", FeedWidget.noteLine(p, 1_000, 0, "", true, true).endsWith("· 새로고침 중…"), "");
        check("실패하면 지난 값 + ⚠ 이유", FeedWidget.noteLine(p, 1_000, 2_000, "로그인 필요", false, true).endsWith("· ⚠ 로그인 필요"), "");
        check("예전 실패는 다시 읽은 뒤 안 보임", !FeedWidget.noteLine(p, 3_000, 2_000, "로그인 필요", false, true).contains("⚠"), "");
        check("아직 없음: ⟳ 안내", FeedWidget.noteLine(null, 0, 0, "", false, true).startsWith("⟳"), "");
        check("아직 없음 + 실패: 이유만", FeedWidget.noteLine(null, 0, 5, "연결 안 됨", false, true).equals("⚠ 연결 안 됨"),
                FeedWidget.noteLine(null, 0, 5, "연결 안 됨", false, true));

        System.out.println();
        System.out.println(ok + "개 통과, " + fail + "개 실패");
        if (fail > 0) System.exit(1);
    }
}
