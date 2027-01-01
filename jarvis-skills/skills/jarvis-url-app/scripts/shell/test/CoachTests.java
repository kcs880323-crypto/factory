package app.jarvis.urlapp;

// 모바일 라이브 코치(--coach)의 안전 규칙 시험 (PC 자바, 안드로이드 없이).
//   javac -cp json.jar:android.jar -d out shell/CoachPolicy.java shell/test/CoachTests.java
//   (실행: json.jar 를 android.jar 보다 앞에)

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class CoachTests {
    static int ok = 0, fail = 0;

    static org.json.JSONObject pane(org.json.JSONObject n, int pl, int pr, boolean row) throws Exception {
        return n.put("pl", pl).put("pr", pr).put("row", row);
    }

    static void check(String label, boolean cond, Object detail) {
        if (cond) ok++;
        else fail++;
        System.out.println("  [" + (cond ? "통과" : "실패") + "] " + label + (cond ? "" : " — " + detail));
    }

    private static final int W = 1248, H = 1972;

    /** 화면 조각: "글@l,t,r,b" + 표시(*=누를 수 있음, ~=입력칸, +=골라짐, !=못 누름). 앞에 "d:"면 설명 글. */
    static java.util.List<CoachStep.Cell> cs(String... a) {
        java.util.List<CoachStep.Cell> out = new java.util.ArrayList<>();
        for (String x : a) {
            CoachStep.Cell c = new CoachStep.Cell();
            int at = x.lastIndexOf('@');
            String t = x.substring(0, at), p = x.substring(at + 1);
            if (t.startsWith("d:")) c.desc = t.substring(2);
            else c.text = t;
            c.click = p.contains("*");
            c.edit = p.contains("~");
            c.on = p.contains("+");
            c.enabled = !p.contains("!");
            c.box = p.contains("#"); // 네모 칸
            String[] n = p.replaceAll("[*~+!#]", "").split(",");
            c.l = Integer.parseInt(n[0]);
            c.t = Integer.parseInt(n[1]);
            c.r = Integer.parseInt(n[2]);
            c.b = Integer.parseInt(n[3]);
            out.add(c);
        }
        return out;
    }

    /** 사진 시험용 흐린 그림: 온통 bg, 네모들(l,t,r,b 화면 자리)만 fg. */
    static CoachEye.Pic pic(int W, int H, int bg, int fg, int[]... box) {
        CoachEye.Pic p = new CoachEye.Pic();
        p.W = W;
        p.H = H;
        int[] f = CoachEye.fit(W, H);
        p.w = f[0];
        p.h = f[1];
        p.gw = f[0] / CoachEye.GRID;
        p.gh = f[1] / CoachEye.GRID;
        p.g = new byte[p.gw * p.gh];
        Arrays.fill(p.g, (byte) bg);
        for (int[] b : box) for (int j = b[1] * p.gh / H; j < b[3] * p.gh / H; j++) for (int i = b[0] * p.gw / W; i < b[2] * p.gw / W; i++) p.g[j * p.gw + i] = (byte) fg;
        p.b64 = "x";
        return p;
    }

    static JSONObject nd(String text, int l, int t, int r, int b) throws Exception {
        return new JSONObject().put("text", text).put("desc", "").put("is_password", false).put("bounds", new JSONArray().put(l).put(t).put(r).put(b));
    }

    static JSONArray rows(int n, int from, int step) throws Exception {
        JSONArray a = new JSONArray();
        for (int i = 0; i < n; i++) a.put(nd("줄 " + i, 60, from + i * step, 900, from + i * step + 60));
        return a;
    }

    /** 1.38 화면 사진: 찍어도 되는지 · 찍을 만한지 · 자리 값 · 같은 화면인지. */
    static JSONObject js(String s) throws Exception {
        return new JSONObject(s.replace('\'', '"'));
    }

    static JSONObject ic(String id, String text, int l, int t, int r, int b) throws Exception {
        return CoachPolicy.node(id, text, "", "ImageView", true, false, false, l, t, r, b);
    }

    /** 1.39 찰스님 "화면 보는 기능을 통해 기존보다 더 똑똑하게". */
    static void v139eye() throws Exception {
        boolean all = true;
        for (String s : new String[]{"빨간 버튼 눌러 줘", "오른쪽 위 톱니바퀴 눌러", "오른쪽 위에 있는 거 눌러 줘", "두 번째 사진 열어 줘", "하트 모양 눌러", "점 세 개 눌러 줘", "맨 아래 아이콘 눌러 줘"}) all &= CoachEye.looks(s) && !CoachEye.want("", false, false, 40, false, s, false).isEmpty();
        check("색·자리·모양으로 말하면 처음부터 사진도", all, "");
        all = true;
        for (String s : new String[]{"유튜브에서 뉴스 틀어 줘", "새로 생긴 카페 찾아 줘", "내일 1시 4명 예약해 줘", "햄버거 메뉴 알려 줘", "오늘 날씨 어때", "빨간 구두 검색해 줘"}) all &= !CoachEye.looks(s);
        check("보통 말은 하던 대로 글자만 (느려지지 않게)", all, "");
        JSONArray bare = new JSONArray().put(ic("a1", "", 20, 100, 120, 200)).put(ic("a2", "", 960, 100, 1060, 200)).put(ic("t", "내 서재", 200, 100, 500, 200)).put(ic("row", "", 0, 400, 1080, 600)).put(ic("t2", "어젯밤 이야기", 40, 450, 700, 540));
        check("그림 단추 세기: 글이 든 줄은 빼고", CoachEye.icons(bare, 1080, 2340) == 2, CoachEye.icons(bare, 1080, 2340));
        check("시키신 것이 글에는 없고 그림 단추만 있으면 사진도", CoachEye.hidden("책방에서 설정 열어 줘", "책방", bare, 1080, 2340) && !CoachEye.want("", false, false, 40, false, "책방에서 설정 열어 줘", true).isEmpty(), "");
        check("글에 있으면 글자로", !CoachEye.hidden("책방에서 어젯밤 이야기 열어 줘", "책방", bare, 1080, 2340), "");
        JSONArray find = new JSONArray(bare.toString()).put(ic("s", "검색", 700, 100, 900, 200));
        check("검색으로 찾으면 되는 일은 글자로, 설정·공유 같은 단추는 검색 칸이 있어도 사진도", !CoachEye.hidden("책방에서 어린 왕자 찾아 줘", "책방", find, 1080, 2340) && CoachEye.hidden("책방에서 설정 열어 줘", "책방", find, 1080, 2340), "");
        CoachBook.Req r = new CoachBook.Req();
        r.people = 4;
        check("예약 중 사진으로 찾은 단추: 안 읽히는 화면의 예약·확인·이름 없는 자리는 확인 카드, 광고 닫기는 바로", CoachEye.finalSpot(r, "예약하기", "", "", true) && CoachEye.finalSpot(r, "확인", "", "", true) && CoachEye.finalSpot(r, "", "", "", true)
                && CoachEye.finalSpot(r, "신청하기", "", "예약자 정보 홍길동 [필수] 약관 동의", false) && !CoachEye.finalSpot(r, "닫기", "", "", true) && !CoachEye.finalSpot(r, "오후 1:00", "", "", true), "");
    }

    /** 1.39 찰스님 "카톡이나 문자 등은 엔비디아·오픈라우터 AI 외부로 나가지 않게 관리". */
    /** 1.40 기록 17:22 '안 넘어감 6 (위로 · 668~674/678 · 찾는 것 466번째) → 고름 0/4'. */
    /** 1.41 (기록 20:06:12) 코치의 손짓이 코치의 단추를 누르지 않게. */
    /** 네모 칸 하나를 그린다. how: 0 빈 칸(옅은 테두리) · 1 켜진 칸(주황 + 흰 ✓) · 2 옅은 회색 ✓ 만 (꺼진 모양) · 3 검정으로 켜진 칸 */
    private static void box(int[] px, int w, int l, int t, int s, int how) {
        int line = how == 1 ? 0xffff3d00 : how == 3 ? 0xff222222 : 0xffd5d8dc;
        for (int y = 0; y < s; y++) for (int x = 0; x < s; x++) {
            boolean corner = (x < 3 || x >= s - 3) && (y < 3 || y >= s - 3), edge = x < 3 || y < 3 || x >= s - 3 || y >= s - 3;
            boolean mark = Math.abs(y - s * 0.62 + Math.abs(x - s * 0.42) * 0.8) < 3 && x > s * 0.2 && x < s * 0.8;
            if (corner) continue;
            if (how == 1 || how == 3) px[(t + y) * w + l + x] = mark ? 0xffffffff : line;
            else if (edge || how == 2 && mark) px[(t + y) * w + l + x] = line;
        }
    }

    /** 고르는 창 (폭 1080): 인원 줄과 시간 줄. times = 보이는 시간들, 마지막 칸은 화면 끝에 잘려 있다. */
    private static java.util.List<CoachStep.Cell> pick143(boolean cut, String... times) {
        java.util.List<String> o = new java.util.ArrayList<>();
        o.add("오늘@400,300,470,350*");
        o.add("2026년 12월@500,300,700,350*");
        month(o, 400, 2, 31, 9, true, 23);
        for (int k = 0; k < 6; k++) o.add((k + 2) + "명@" + (45 + k * 123) + ",1220," + (155 + k * 123) + ",1330*");
        for (int k = 0; k < times.length; k++) {
            int l = 45 + k * 200;
            o.add(times[k] + "@" + l + ",1390," + (k == times.length - 1 && cut ? 1080 : l + 183) + ",1470*");
        }
        o.add("닫기@45,1520,1035,1625*");
        return cs(o);
    }

    private static CoachBook.Req say(String s) {
        CoachBook.Req r = CoachBook.parse(s, null, java.time.LocalDate.of(2026, 12, 23));
        return r;
    }

    private static final String SHELL = "지도@400,60,500,130*;;|지도 레이어@1130,150,1220,240*;;|저장 장소@1130,260,1220,350*;;|거리뷰 레이어 켜기@1130,370,1220,460*;;|내 위치로 이동@640,1700,730,1790*;;|거리뷰 상세 보기@1130,1700,1220,1790*";

    /** 1.46 (기록 2026-12-23 23:54~23:56) */
    /** 기록 2026-12-24 00:12:28 의 '예약' 탭 (상품 이름은 지어낸 것). */
    private static final String[] TAB = {"소식@47,20,111,66*", "메뉴@111,20,174,66*", "예약@174,20,237,66*", "리뷰@237,20,301,66*", "사진@301,20,364,66*", "주변@364,20,428,66*", "인원, 날짜, 시간으로 검색@16,90,459,130*"};

    private static java.util.List<CoachStep.Cell> tab(String... more) {
        java.util.List<String> l = new java.util.ArrayList<>(java.util.Arrays.asList(TAB));
        l.addAll(java.util.Arrays.asList(more));
        return cs(l);
    }

    private static String[] card(int y, boolean pay, String title, String price, String... days) {
        java.util.List<String> l = new java.util.ArrayList<>();
        l.add("방문예약@16," + y + ",70," + (y + 18));
        if (pay) l.add("선결제@74," + y + ",120," + (y + 18));
        l.add("바로확정@124," + y + ",180," + (y + 18));
        if (pay) l.add("네이버페이@184," + y + ",250," + (y + 18));
        if (!title.isEmpty()) l.add(title + "@16," + (y + 24) + ",459," + (y + 46) + "*");
        l.add("3.63리뷰 4@16," + (y + 50) + ",120," + (y + 68));
        l.add(price + "@16," + (y + 72) + ",300," + (y + 92) + "*");
        int x = 16;
        for (String d : days) {
            l.add(d + "@" + x + "," + (y + 100) + "," + (x + 100) + "," + (y + 140) + "*");
            x += 108;
        }
        return l.toArray(new String[0]);
    }

    private static String[] both(String[] a, String[] b) {
        java.util.List<String> l = new java.util.ArrayList<>(java.util.Arrays.asList(a));
        l.addAll(java.util.Arrays.asList(b));
        return l.toArray(new String[0]);
    }

    private static void v147() {
        System.out.println("1.47 네이버 '예약' 탭의 상품, 제자리걸음, 기록 접기");
        java.time.LocalDate today = java.time.LocalDate.of(2026, 12, 24);
        String[] d = {"12. 27. (일)이용불가", "12. 28. (월) 예약가능", "12. 29. (화) 예약가능"};
        String name = "크리스마스 한우 모둠 4인 코스 상차림 (음료 별도)";
        java.util.List<CoachStep.Cell> c = tab(card(160, true, name, "160,000원 (2~4인 예약)", d));
        ok47("예약 탭 알아봄", CoachStep.goodsPage(c));
        java.util.List<CoachStep.Good> g = CoachStep.goodsIn(c, java.time.LocalDate.of(2026, 12, 28), today);
        ok47("상품 하나 · 이름 · 선결제 · 2~4명 · 되는 날", g.size() == 1 && g.get(0).title.equals(name) && g.get(0).prepaid && g.get(0).lo == 2 && g.get(0).hi == 4 && g.get(0).open == 1 && g.get(0).price.equals("160,000원"));
        ok47("그 날은 이용불가", CoachStep.goodsIn(c, java.time.LocalDate.of(2026, 12, 27), today).get(0).open == -1);
        ok47("이름이 안 읽혀도 상품으로 봄", CoachStep.goodsIn(tab(card(160, true, "", "160,000원 (2~4인 예약)", d)), null, today).get(0).cost >= 0);
        for (String s : new String[]{CoachScreens.NV_NONE, CoachScreens.NV_SHOP, CoachScreens.NV_BIZ, CoachScreens.NV_ITEM, CoachScreens.NV_FORM, CoachScreens.NV_TIME, CoachScreens.NV_DONE})
            ok47("다른 네이버 화면은 예약 탭이 아님", !CoachStep.goodsPage(real(s)) && !CoachStep.payPage(real(s)));

        CoachBook.Req r = naver("2026-12-28", 3);
        CoachStep.Move m = CoachStep.next(r, c, 475, 750, r.mem, today);
        ok47("선결제뿐이면 누르지 않고 아래를 더 봄: " + say47(m), m != null && m.kind.equals(CoachStep.DOWN));
        m = CoachStep.next(r, c, 475, 750, r.mem, today);
        ok47("그래도 없으면 다음 앱: " + say47(m), m != null && m.kind.equals(CoachStep.END) && m.why.contains("선결제") && r.goodsPay && r.goods.contains(name));
        ok47("결과는 다음 앱으로", CoachBook.outcome("❓ 예약불가: " + m.why, 0, false).equals(CoachBook.NEXT));
        ok47("'응'·'그걸로 해 줘' = 그 상품", CoachBook.pickGood("응", r) == 0 && CoachBook.pickGood("그걸로 해 줘", r) == 0 && CoachBook.pickGood("결제할게 해 줘", r) == 0);
        ok47("'아니'·'다른 데 추천해 줘'는 고르는 말이 아님", CoachBook.pickGood("아니", r) == -1 && CoachBook.pickGood("다른 데 추천해 줘", r) == -1 && CoachBook.pickGood("그거 말고", r) == -1);
        CoachBook.Req q = naver("2026-12-28", 3);
        q.good = name;
        q.goodAt = q.place;
        m = CoachStep.next(q, c, 475, 750, q.mem, today);
        ok47("고르신 뒤에는 그 상품을 누름: " + say47(m), m != null && m.kind.equals(CoachStep.TAP) && c.get(m.cell).s().equals(name));

        r = naver("2026-12-27", 3);
        CoachStep.next(r, c, 475, 750, r.mem, today);
        m = CoachStep.next(r, c, 475, 750, r.mem, today);
        ok47("안 되는 날이면 되는 날을 말함: " + say47(m), m.kind.equals(CoachStep.END) && m.why.contains("12월 27일") && m.why.contains("12월 28일") && r.days.size() == 2);
        r = naver("2026-12-28", 6);
        CoachStep.next(r, c, 475, 750, r.mem, today);
        m = CoachStep.next(r, c, 475, 750, r.mem, today);
        ok47("인원이 안 맞으면 그 까닭: " + say47(m), m.kind.equals(CoachStep.END) && m.why.contains("6명") && m.why.contains("2~4명"));

        c = tab(both(card(160, true, name, "160,000원 (2~4인 예약)", d), card(400, false, "가온식탁 홀 좌석 예약", "0원 (1~8인 예약)", d)));
        r = naver("2026-12-28", 3);
        m = CoachStep.next(r, c, 475, 750, r.mem, today);
        ok47("돈을 안 내는 상품을 고름: " + say47(m), m.kind.equals(CoachStep.TAP) && c.get(m.cell).s().equals("가온식탁 홀 좌석 예약"));
        c = tab(both(card(160, false, "점심 홀 좌석", "0원 (1~8인 예약)", d), both(card(320, false, "1층 홀 좌석", "0원 (1~8인 예약)", d), card(480, false, "2층 창가 좌석", "0원 (1~8인 예약)", d))));
        r = naver("2026-12-28", 3);
        m = CoachStep.next(r, c, 475, 750, r.mem, today);
        ok47("저녁인데 점심은 빼고 둘이면 여쭘: " + say47(m), m.kind.equals(CoachStep.GOODS) && r.goods.size() == 2 && !r.goodsPay);
        ok47("'2층으로'·'1번'·'두 번째'·'응'", CoachBook.pickGood("2층으로 해 줘", r) == 1 && CoachBook.pickGood("1번", r) == 0 && CoachBook.pickGood("두 번째", r) == 1 && CoachBook.pickGood("응", r) == -2);
        CoachBook.Req cat = naver("2026-12-28", 3);
        cat.kind = "catch";
        m = CoachStep.next(cat, c, 475, 750, cat.mem, today);
        ok47("캐치테이블에서는 이 길을 쓰지 않음", m == null || !m.kind.equals(CoachStep.GOODS));

        ok47("결제 화면", CoachStep.payPage(cs("결제 수단@40,100,300,130", "160,000원 결제하기@40,700,440,740*")) && !CoachStep.payPage(cs("현장에서 결제 가능@40,100,300,130*", "예약하기@40,700,440,740*")));
        ok47("더 많이 읽힌 것만", CoachStep.fuller(11, 43) && !CoachStep.fuller(11, 13) && !CoachStep.fuller(40, 80));

        java.util.ArrayDeque<String> l = new java.util.ArrayDeque<>();
        l.add("00:12:00 [시작] ━━━━ 예약해 줘");
        for (int i = 0; i < 57; i++) for (String s : new String[]{"[화면] 1번째: 네이버지도", "[화면] 지도만 읽힘 · 칸 " + (405 + i % 5) + "·보임 100", "[화면] 읽힘 (0." + (4 + i % 3) + "초)"}) {
            l.add(String.format("00:12:%02d %s", i, s));
            CoachLog.fold(l);
        }
        ok47("되풀이한 줄은 접혀 시작 줄이 남음: " + l.size() + " · " + l.peekLast(), l.size() == 7 && l.peekFirst().contains("시작") && l.peekLast().contains("⟲ 같은 기록 55번 더 (~00:12:56)"));
        l.clear();
        for (int i = 0; i < 9; i++) {
            l.add("00:12:0" + i + " [길] " + (i + 1) + "번째 화면");
            CoachLog.fold(l);
        }
        ok47("다른 줄은 접지 않음", l.size() == 9);
    }

    private static void ok47(String label, boolean cond) {
        check(label, cond, "");
    }

    private static String msg(String s) {
        CoachKakao.Msg m = CoachKakao.direct(s);
        return m == null ? "-" : m.to + "/" + m.text;
    }

    private static org.json.JSONArray talk(String... s) { // 글@왼,위,오,아래[*줄][!쓰기]
        org.json.JSONArray a = new org.json.JSONArray();
        for (String x : s) {
            String[] p = x.split("@"), b = p[1].replaceAll("[*!]", "").split(",");
            org.json.JSONArray r = new org.json.JSONArray();
            for (String v : b) r.put(Integer.parseInt(v));
            a.put(json("{}").put(p[0].startsWith("d:") ? "desc" : "text", p[0].replaceFirst("^d:", "")).put("bounds", r).put("row", p[1].contains("*")).put("editable", p[1].contains("!")));
        }
        return a;
    }

    private static org.json.JSONArray sent(String cls, boolean edit, boolean pw, String... raw) throws Exception {
        org.json.JSONArray a = new org.json.JSONArray();
        List<String[]> r = new ArrayList<>();
        for (int i = 0; i < raw.length; i++) {
            a.put(CoachPolicy.node("n" + i, raw[i], "", cls, false, edit, pw, 0, 0, 10, 10));
            r.add(new String[]{raw[i], ""});
        }
        return CoachPolicy.longer(a, r);
    }

    private static int size(org.json.JSONArray a) {
        int n = 0;
        for (int i = 0; i < a.length(); i++) n += a.optJSONObject(i).optString("text").length() + a.optJSONObject(i).optString("desc").length();
        return n;
    }

    private static CoachPolicy.Step tapped(String pkg, String text, String after) {
        CoachPolicy.Step s = new CoachPolicy.Step();
        s.pkg = pkg;
        s.text = text;
        s.after = after;
        return s;
    }

    /** 1.55 /plan 에 한글 문단 400자 (찰스님 승인 2026-12-26, 연락 창구 ab2c·3448) · 긴 화면 끝까지 읽기. */
    /** 1.56 자비스에게 묻기 — 주소·다른 사이트 막기·주고받는 말·두 번 누르기. */
    /** 1.58 떠 있는 답 창(ba18) · 위치 함수(fc02) · 지도 앱으로 바로. */
    private static void v158() throws Exception {
        org.json.JSONObject st = json("{\"jarvis_bubble\":\"/coach\",\"jarvis_bubble_float\":\"/coach?float=1\"}");
        ok47("158 서버의 두 주소", CoachJarvis.path(st).equals("/coach") && CoachJarvis.path(st, CoachJarvis.FLOAT).equals("/coach?float=1"));
        ok47("158 mobile_coach 안에 있어도", CoachJarvis.path(json("{\"mobile_coach\":{\"jarvis_bubble_float\":\"/coach?float=1\"}}"), CoachJarvis.FLOAT).equals("/coach?float=1"));
        for (String bad : new String[]{"{}", "{\"jarvis_bubble_float\":\"\"}", "{\"jarvis_bubble_float\":\"//evil.example/a\"}", "{\"jarvis_bubble_float\":true}", "{\"jarvis_bubble_float\":\"https://evil.example\"}"})
            ok47("158 없거나 이상하면 예전 창: " + bad, CoachJarvis.path(json(bad), CoachJarvis.FLOAT).isEmpty());
        String site = "https://pc.example.net:8443";
        ok47("158 주소", CoachJarvis.floatUrl(site, "/coach?float=1", true, 420).equals(site + "/coach?float=1&theme=dark&can=mission,speak&max=420"));
        ok47("158 # 이 있어도", CoachJarvis.floatUrl(site, "/coach?float=1#a", false, 420).equals(site + "/coach?float=1&theme=light&can=mission,speak&max=420#a"));
        ok47("158 그 화면은 이 창이 연다", CoachJarvis.page(site, "/coach?float=1", CoachJarvis.floatUrl(site, "/coach?float=1", false, 420)) && !CoachJarvis.page(site, "/coach?float=1", site + "/other?float=1"));

        CoachJarvis.Msg m = CoachJarvis.read("{\"type\":\"size\",\"height\":312.5,\"grip\":52,\"mini\":false}");
        ok47("158 크기", m != null && m.height == 312.5f && m.grip == 52f && !m.mini);
        ok47("158 접힘", CoachJarvis.read("{\"type\":\"size\",\"height\":52,\"grip\":52,\"mini\":true}").mini);
        for (String bad : new String[]{"{\"type\":\"size\"}", "{\"type\":\"size\",\"height\":0}", "{\"type\":\"size\",\"height\":-5}", "{\"type\":\"size\",\"height\":\"NaN\"}", "{\"type\":\"size\",\"height\":1e9}"})
            ok47("158 이상한 크기는 버림: " + bad, CoachJarvis.read(bad) == null);
        ok47("158 글 쓰는 중", CoachJarvis.read("{\"type\":\"typing\",\"on\":true}").on && !CoachJarvis.read("{\"type\":\"typing\",\"on\":false}").on && !CoachJarvis.read("{\"type\":\"typing\"}").on);
        ok47("158 앱에게 알리는 말", CoachJarvis.floatJs(420, null).contains("coachFloat({max:420})") && CoachJarvis.floatJs(0, true).contains("coachFloat({mini:true})") && CoachJarvis.floatJs(420, false).contains("coachFloat({max:420,mini:false})"));

        String[][] apps = {{"kakaomap://route?sp=1,2&ep=3,4&by=FOOT", "net.daum.android.map", "1"}, {"nmap://route/walk?dlat=1", "com.nhn.android.nmap", "1"}, {"kakaomap://route?ep=1,2", "", "1"},
                {"https://evil.example/", "net.daum.android.map", ""}, {"intent://x#Intent;component=a/.B;end", "net.daum.android.map", ""}, {"javascript:alert(1)", "", ""}, {"file:///sdcard/a", "", ""},
                {"content://x/y", "", ""}, {"", "net.daum.android.map", ""}, {"kakaomap://route", "net.daum.android.map/.Secret", ""}, {"kakaomap://route", "map", ""}, {"kakaomap://route", "a b.c", ""}, {site + "/x", "", ""}};
        for (String[] x : apps) {
            CoachJarvis.Msg u = CoachJarvis.read(new org.json.JSONObject().put("type", "url").put("url", "https://map.kakao.com/link/map/1").put("app", x[0]).put("package", x[1]).toString());
            ok47("158 앱 주소 " + x[0] + " · " + x[1], u.value.equals("https://map.kakao.com/link/map/1") && CoachJarvis.app(site, u) == !x[2].isEmpty());
        }
        CoachJarvis.Msg plain = CoachJarvis.read("{\"type\":\"url\",\"url\":\"kakaomap://route?ep=1,2\"}");
        ok47("158 app 이 없으면 전처럼 url 로 (kakaomap:// 도 앱 주소)", !CoachJarvis.app(site, plain) && CoachJarvis.link(site, plain.value).equals("app") && !CoachJarvis.app(site, null));

        // 자리: 화면 1080×2340(3배), 위 막대 90, 아래 쓸 수 있는 끝 2200
        ok47("158 폰은 화면 폭, 펼친 화면은 480dp", CoachJarvis.floatWidth(1080, 3f) == 1080 && CoachJarvis.floatWidth(2208, 2.5f) == 1200);
        ok47("158 높이는 60%, 자판이 뜨면 남는 만큼", CoachJarvis.floatMax(2340, 90, 2200) == 1404 && CoachJarvis.floatMax(2340, 90, 1300) == 1210 && CoachJarvis.floatMax(400, 90, 80) == 1);
        ok47("158 아래에 붙이면 위로 자란다", CoachJarvis.floatY(true, 2176, 156, 90, 2200) == 2020 && CoachJarvis.floatY(true, 2176, 900, 90, 2200) == 1276);
        ok47("158 위에 붙이면 아래로 자란다", CoachJarvis.floatY(false, 200, 156, 90, 2200) == 200 && CoachJarvis.floatY(false, 200, 900, 90, 2200) == 200);
        ok47("158 자판 위로 비킨다", CoachJarvis.floatY(true, 2176, 900, 90, 1300) == 400 && CoachJarvis.floatY(false, 1000, 900, 90, 1300) == 400);
        ok47("158 화면 밖으로 안 나간다", CoachJarvis.floatY(false, -50, 156, 90, 2200) == 90 && CoachJarvis.floatY(true, 5000, 156, 90, 2200) == 2044 && CoachJarvis.floatY(true, 100, 900, 90, 2200) == 90);
        ok47("158 놓은 자리로 위·아래를 정한다", CoachJarvis.low(1500, 300, 90, 2200) && !CoachJarvis.low(200, 300, 90, 2200));

        String js = CoachJarvis.placeJs(site, "KEY\"1", "// 첫 줄\n(function (token) {})(\"__URLAPP_TOKEN__\");");
        ok47("158 위치 함수는 맨 위 자비스 화면에만", js.contains("window.top!==window") && js.contains("location.origin!==\"" + site + "\"") && js.contains("(\"KEY\\\"1\")") && !js.contains("__URLAPP_TOKEN__") && js.contains("\n// 첫 줄\n"));
    }

    /** 1.59 말풍선이 부탁하는 누르는 일(0309) · 소리. */
    private static void v159() throws Exception {
        String goal = "기아 앱에서 '가상공원' (가상시 가상구 가상로 1) 찾아서 내 차로 전송해 줘", kia = "com.kia.oneapp.kr";
        org.json.JSONObject j = new org.json.JSONObject().put("type", "mission").put("goal", goal).put("package", kia).put("app_name", "Kia App");
        CoachJarvis.Msg m = CoachJarvis.read(j.toString());
        ok47("159 부탁을 읽는다", m != null && m.value.equals(goal) && m.pkg.equals(kia) && m.app.equals("Kia App"));
        ok47("159 할 일이 없거나 너무 길면(잘린 주소로 보내지 않게) 버림", CoachJarvis.read("{\"type\":\"mission\"}") == null && CoachJarvis.read(new org.json.JSONObject(j.toString()).put("goal", "가".repeat(301)).toString()) == null);
        long now = 1_000_000;
        ok47("159 방금 말씀하셨으면", CoachJarvis.mission(m, now, now - 30_000).isEmpty() && CoachJarvis.mission(m, now, now).isEmpty());
        ok47("159 오래됐거나 이미 썼으면 안 함", CoachJarvis.mission(m, now, now - CoachJarvis.JUST_MS - 1).equals("old") && CoachJarvis.mission(m, now, 0).equals("old") && CoachJarvis.mission(m, now, now + 1).equals("old"));
        for (String[] x : new String[][]{{"com.kakaobank.channel", "카카오뱅크"}, {"viva.republica.toss", "토스"}, {"com.example.a", "가상은행"}, {"com.samsung.android.spay", ""}}) {
            CoachJarvis.Msg b = CoachJarvis.read(new org.json.JSONObject(j.toString()).put("package", x[0]).put("app_name", x[1]).toString());
            ok47("159 금융·결제 앱은 안 함: " + x[0], CoachJarvis.mission(b, now, now).equals("money"));
        }
        for (String x : new String[]{"kia", "com.kia/.A", "com.kia app", "../x.y"}) ok47("159 이상한 앱: " + x, CoachJarvis.mission(CoachJarvis.read(new org.json.JSONObject(j.toString()).put("package", x).toString()), now, now).equals("bad"));
        ok47("159 앱을 안 적었으면 말로 시킨 것처럼", CoachJarvis.mission(CoachJarvis.read(new org.json.JSONObject(j.toString()).put("package", "").put("app_name", "").toString()), now, now).isEmpty() && CoachJarvis.mission(null, now, now).equals("bad"));

        ok47("159 기아 앱은 막힌 앱이 아님", !CoachPolicy.sensitive(kia, "Kia App") && !CoachPolicy.sensitive(kia, "기아"));
        java.util.List<String[]> apps = new java.util.ArrayList<>();
        apps.add(new String[]{"com.example.kiabook", "기아 책방"});
        apps.add(new String[]{kia, "Kia App"});
        ok47("159 앱은 패키지 이름이 먼저", kia.equals(CoachPolicy.matchApp(apps, kia, "기아")));
        ok47("159 패키지가 다르면 이름으로", kia.equals(CoachPolicy.matchApp(apps, "com.kia.other", "Kia App")) && kia.equals(CoachPolicy.matchApp(apps, "", "kia")));
        apps.remove(0);
        ok47("159 폰의 이름이 'Kia App' 이면 '기아'로는 못 찾음 (서버에 알릴 것)", CoachPolicy.matchApp(apps, "com.kia.other", "기아") == null);
        for (String x : new String[]{"내 차로 전송", "차량으로 전송", "보내기"}) {
            CoachPolicy.Action a = new CoachPolicy.Action();
            a.type = "click";
            a.targetText = x;
            a.confirmRequired = false;
            ok47("159 서버가 확인이 필요 없다고 해도 확인 카드: " + x, CoachPolicy.needsConfirm(a, x, ""));
        }
        ok47("159 보낸 곳은 '한 번 한 일'로 기억해 되풀이하지 않는다", !CoachMemo.keepable(goal));

        ok47("159 소리 알림", CoachJarvis.read("{\"type\":\"sound\",\"on\":true}").on && !CoachJarvis.read("{\"type\":\"sound\",\"on\":false}").on);
        String js = CoachJarvis.soundJs("https://pc.example.net:8443", "K\"1");
        ok47("159 소리 다리는 맨 위 자비스 화면에만", js.contains("window.top!==window") && js.contains("location.origin!==\"https://pc.example.net:8443\"") && js.contains("k=\"K\\\"1\""));
    }

    /** 손동작 포인터 (연락 창구 667d): 화면이 보낸 말, 넘기는 길, 막을 화면, 확인 카드, 말로 켜고 끄기. */
    private static JSONObject js60(String s) {
        try {
            return new JSONObject(s);
        } catch (org.json.JSONException e) {
            return null;
        }
    }

    private static String read62(String s) {
        CoachPoint.Msg m = CoachPoint.read(s);
        return m == null ? "" : m.name + "/" + m.id;
    }

    private static void hand() {
        ok47("손동작: 자비스가 읽은 켜기·끄기", CoachPoint.asked(js60("{\"ok\":true,\"kind\":\"hand_pointer\",\"on\":true}")) == 1
                && CoachPoint.asked(js60("{\"command\":{\"kind\":\"hand_pointer\",\"on\":false}}")) == -1);
        ok47("손동작: on 이 참·거짓이 아니거나 다른 종류면 아님", CoachPoint.asked(js60("{\"kind\":\"hand_pointer\"}")) == 0 && CoachPoint.asked(js60("{\"kind\":\"hand_pointer\",\"on\":\"true\"}")) == 0
                && CoachPoint.asked(js60("{\"kind\":\"app_control\",\"on\":true}")) == 0 && CoachPoint.asked(js60("{\"matched\":false,\"command\":{\"kind\":\"hand_pointer\",\"on\":true}}")) == 0 && CoachPoint.asked(null) == 0);
        ok47("손동작: 홈·뒤로·최근 앱", read62("{\"type\":\"key\",\"id\":12,\"name\":\"home\"}").equals("home/12") && read62("{\"type\":\"key\",\"id\":\"a-1\",\"name\":\"back\"}").equals("back/a-1")
                && read62("{\"type\":\"key\",\"id\":13,\"name\":\"recents\"}").equals("recents/13"));
        for (String bad : new String[]{"{\"type\":\"key\",\"id\":1,\"name\":\"power\"}", "{\"type\":\"key\",\"id\":1}", "{\"type\":\"key\",\"name\":\"home\"}", "{\"type\":\"key\",\"id\":1.5,\"name\":\"home\"}",
                "{\"type\":\"key\",\"id\":1,\"name\":\"HOME\"}", "{\"type\":\"key\",\"id\":\"a b\",\"name\":\"home\"}"}) ok47("손동작: 모르는 key 는 버림 " + bad, CoachPoint.read(bad) == null);
        ok47("손동작: key 이름", CoachPoint.key("home").equals("홈") && CoachPoint.key("back").equals("뒤로") && CoachPoint.key("recents").equals("최근 앱") && CoachPoint.key("x").isEmpty() && CoachPoint.key(null).isEmpty());
        for (String bad : new String[]{"{\"type\":\"side\",\"id\":1,\"x\":0.5,\"y\":0.5}", "{\"type\":\"side\",\"id\":1,\"dx\":0,\"x\":0.5,\"y\":0.5}", "{\"type\":\"side\",\"id\":1,\"dx\":2,\"x\":0.5,\"y\":0.5}",
                "{\"type\":\"side\",\"id\":1,\"dx\":\"-1\",\"x\":0.5,\"y\":0.5}", "{\"type\":\"side\",\"id\":1,\"dx\":-1}", "{\"type\":\"side\",\"dx\":-1,\"x\":0.5,\"y\":0.5}", "{\"type\":\"side\",\"id\":1,\"dx\":-1,\"x\":1.5,\"y\":0.5}"})
            ok47("손동작: 버리는 side " + bad, CoachPoint.read(bad) == null);
        ok47("손동작: side", CoachPoint.read("{\"type\":\"side\",\"id\":12,\"dx\":-1,\"x\":0.51,\"y\":0.47}").dx == -1 && CoachPoint.side(-1).equals("다음 화면") && CoachPoint.side(1).equals("앞 화면"));
        java.util.List<int[]> none = new java.util.ArrayList<>(), some = java.util.Arrays.asList(new int[]{700, 900, 1000, 1100}, new int[]{0, 100, 60, 1900});
        ok47("손동작: 홈 화면 미는 길은 왼쪽·오른쪽", java.util.Arrays.equals(CoachPoint.flick(0.5, -1, 1000, 2000, none), new int[]{780, 220, 1000}) && java.util.Arrays.equals(CoachPoint.flick(0.5, 1, 1000, 2000, none), new int[]{220, 780, 1000}));
        ok47("손동작: 위아래 끝에서 띄움", CoachPoint.flick(0.01, -1, 1000, 2000, none)[2] == 300 && CoachPoint.flick(0.99, -1, 1000, 2000, none)[2] == 1600);
        ok47("손동작: 제 창은 비켜서", CoachPoint.flick(0.47, -1, 1000, 2000, some)[2] == 860 && CoachPoint.flick(0.53, -1, 1000, 2000, some)[2] == 1140);
        ok47("손동작: 비킬 자리가 없으면 안 밂", CoachPoint.flick(0.5, -1, 1000, 2000, java.util.Arrays.asList(new int[]{0, 0, 1000, 2000})) == null);
        ok47("손동작: 화면 훑기 띄우기", CoachPoint.rest(0) == 400 && CoachPoint.rest(100) == 800 && CoachPoint.rest(5000) == 3000);
        ok47("손동작: 홈 화면 앱", CoachPoint.launcher("com.sec.android.app.launcher") && CoachPoint.launcher("com.android.launcher3") && !CoachPoint.launcher("com.example.launcher") && !CoachPoint.launcher("") && !CoachPoint.launcher(null));
        ok47("손동작: 가리키는 말", CoachPoint.points("이거 얼마야?") && CoachPoint.points("그럼 이 상품 어때") && !CoachPoint.points("이 화면 요약해 줘") && !CoachPoint.points(null));
        CoachPoint.Trail tr = new CoachPoint.Trail();
        ok47("손동작: 점이 없었음", tr.now(100) == null && tr.still(100) == null);
        for (int i = 0; i < 100; i++) tr.add(1000 + i * 50, 0.3, 0.4, true);
        ok47("손동작: 지금 점·멈춘 점", tr.now(5960)[0] == 0.3 && tr.still(5960)[1] == 0.4 && tr.now(20_000) == null && tr.still(20_000) == null);
        tr.add(6000, 0, 0, false);
        ok47("손동작: 물러난 점은 지금 점이 아님", tr.now(6010) == null && tr.still(6010) == null && tr.still(6000) != null);
        tr.clear();
        ok47("손동작: 끄면 잊음", tr.still(6000) == null);
        try {
            org.json.JSONArray sa = new org.json.JSONArray("[{\"text\":\"절전\"},{\"text\":\"\",\"checked\":false}]"), sb = new org.json.JSONArray("[{\"text\":\"절전\"},{\"text\":\"\",\"checked\":true}]"), sc = new org.json.JSONArray("[{\"text\":\"절전\"},{\"text\":\"\"}]");
            ok47("스위치가 바뀌면 다른 화면", !CoachPolicy.signature("a", sa).equals(CoachPolicy.signature("a", sb)) && CoachPolicy.signature("a", sa).equals(CoachPolicy.signature("a", new org.json.JSONArray(sa.toString()))) && sc.length() == 2);
        } catch (org.json.JSONException e) {
            ok47("스위치 화면 " + e, false);
        }
        ok47("손동작: 네모까지 거리", CoachPoint.far(5, 5, 0, 0, 10, 10) == 0 && CoachPoint.far(13, 14, 0, 0, 11, 11) == 5 && CoachPoint.far(-3, 5, 0, 0, 10, 10) == 3);
        ok47("손동작: 단추 안쪽 자리", java.util.Arrays.equals(CoachPoint.inside(50, 130, 0, 0, 100, 100, 12), new int[]{50, 87})
                && java.util.Arrays.equals(CoachPoint.inside(0, 0, 10, 10, 15, 15, 12), new int[]{12, 12}));
        ok47("손동작: 지도·영상·막대에서는 안 맞춤", CoachPoint.canvas("android.view.SurfaceView") && CoachPoint.canvas("android.widget.SeekBar") && !CoachPoint.canvas("android.widget.FrameLayout") && !CoachPoint.canvas(null));
        CoachPoint.Msg m = CoachPoint.read("{\"type\":\"ready\",\"ok\":true}");
        ok47("손동작: ready ok", m != null && m.type.equals("ready") && m.on);
        ok47("손동작: ready ok 없음 = 파일 없음", !CoachPoint.read("{\"type\":\"ready\"}").on);
        m = CoachPoint.read("{\"type\":\"hand\",\"on\":false,\"why\":\"카메라\\n꺼짐\"}");
        ok47("손동작: hand 꺼짐 까닭", !m.on && m.why.equals("카메라 꺼짐"));
        m = CoachPoint.read("{\"type\":\"move\",\"x\":1.2,\"y\":-0.1,\"s\":\"point\"}");
        ok47("손동작: 점은 화면 안으로", m.x == 1 && m.y == 0 && m.s.equals("point"));
        ok47("손동작: block·none·모르는 상태는 점을 지움", CoachPoint.read("{\"type\":\"move\",\"s\":\"block\"}").s.equals("none")
                && CoachPoint.read("{\"type\":\"move\",\"s\":\"none\"}").s.equals("none") && CoachPoint.read("{\"type\":\"move\",\"x\":0.5,\"y\":0.5,\"s\":\"x\"}").s.equals("none"));
        ok47("손동작: 자리 없는 점은 버림", CoachPoint.read("{\"type\":\"move\",\"s\":\"point\"}") == null);
        ok47("손동작: tap 번호는 숫자·글 그대로", CoachPoint.read("{\"type\":\"tap\",\"id\":7,\"x\":0.5,\"y\":0.5}").id.equals(7)
                && CoachPoint.read("{\"type\":\"tap\",\"id\":\"t-7\",\"x\":0.5,\"y\":0.5}").id.equals("t-7"));
        for (String bad : new String[]{"{\"type\":\"tap\",\"id\":7,\"x\":1.01,\"y\":0.5}", "{\"type\":\"tap\",\"x\":0.5,\"y\":0.5}", "{\"type\":\"tap\",\"id\":\"a);alert(1\",\"x\":0.5,\"y\":0.5}",
                "{\"type\":\"tap\",\"id\":7,\"x\":\"NaN\",\"y\":0.5}", "{\"type\":\"scroll\",\"x\":0.5,\"y\":0.5}", "{\"type\":\"scroll\",\"x\":0.5,\"y\":0.5,\"dy\":0}", "{\"type\":\"mission\"}", "x", "", null})
            ok47("손동작: 버리는 말 " + bad, CoachPoint.read(bad) == null);
        int[] w = CoachPoint.swipe(0.5, 0.5, -0.3, 1000, 2000);
        ok47("손동작: dy 음수 = 손가락을 위로", w[0] == 500 && w[1] == 1000 && w[2] == 400);
        w = CoachPoint.swipe(0.01, 0.99, 0.5, 1000, 2000);
        ok47("손동작: 화면 끝에서는 띄워서 (뒤로 가기·홈이 되지 않게), 길이는 그대로", w[0] == 120 && w[2] == 1760 && w[2] - w[1] == 1000);
        w = CoachPoint.swipe(0.5, 0.1, -5, 1000, 2000);
        ok47("손동작: 아주 큰 넘기기도 화면 안", w[1] <= 1760 && w[2] == 240);
        ok47("손동작: 너무 짧은 넘기기는 안 함", CoachPoint.swipe(0.5, 0.5, 0.01, 1000, 2000) == null);
        ok47("손동작: 1.0 자리도 화면 안", CoachPoint.px(1, 1080) == 1079 && CoachPoint.px(0, 1080) == 0);
        ok47("손동작: 금융 앱·비밀번호 칸이면 카메라를 멈춤", !CoachPoint.block("com.kbstar.kbbank", "KB스타뱅킹", false).isEmpty() && !CoachPoint.block("com.example.shop", "가게", true).isEmpty()
                && CoachPoint.block("com.example.shop", "가게", false).isEmpty());
        for (String d : new String[]{"보내기", "전송", "삭제", "구매하기", "결제하기", "송금", "승인"}) ok47("손동작: 확인 카드 " + d, CoachPoint.ask("com.example.shop", "가게", d, d));
        ok47("손동작: 품은 칸의 글이 위험해도 확인 카드", CoachPoint.ask("com.example.shop", "가게", "확인", "확인 결제하기"));
        ok47("손동작: 보통 단추는 바로", !CoachPoint.ask("com.example.shop", "가게", "다음", "다음") && !CoachPoint.ask("com.example.shop", "가게", "", ""));
        ok47("손동작: 메신저의 이름 없는 단추·나가기는 확인 카드", CoachPoint.ask("com.kakao.talk", "카카오톡", "", "") && CoachPoint.ask("com.kakao.talk", "카카오톡", "채팅방 나가기", "채팅방 나가기"));
        ok47("손동작: 메신저의 글은 화면에 돌려주지 않음", CoachPoint.name("com.kakao.talk", "카카오톡", "내일 봐요").isEmpty() && CoachPoint.name("com.example.shop", "가게", " 다음\n쪽 ").equals("다음 쪽"));
        ok47("손동작: 허락·설치 창", CoachPoint.system("com.google.android.permissioncontroller") && CoachPoint.system("com.google.android.packageinstaller") && !CoachPoint.system("com.example.shop"));
        ok47("손동작: 결과 글은 새어 나가지 않게", CoachPoint.resultJs("a", false, "\"});alert(1)//", "x").contains("\\\"});alert(1)") && CoachPoint.resultJs(3, true, "다음", "").contains("\"id\":3"));
        ok47("손동작: 막기", CoachPoint.blockJs("금융·인증 앱").contains("handBlock(true,\"금융·인증 앱\")") && CoachPoint.blockJs("").contains("handBlock(false)"));
        for (String y : new String[]{"손동작 켜 줘", "손동작 포인터 켜줘", "자비스 손동작 켜줘요.", "손동작 모드 시작해 줘"}) ok47("손동작: 켜기 말 " + y, CoachPoint.said(y) == 1);
        for (String y : new String[]{"손동작 꺼 줘", "손동작 포인터 꺼줘", "손동작 그만"}) ok47("손동작: 끄기 말 " + y, CoachPoint.said(y) == -1);
        for (String y : new String[]{"손동작이 뭐야", "불 켜 줘", "손동작 켜는 법 검색해 줘", "카톡으로 손동작 꺼 줘라고 보내 줘", "", null}) ok47("손동작: 다른 말 " + y, CoachPoint.said(y) == 0);
    }

    /** 1.57 리뷰 읽기 (연락 창구 4ec9): 칸마다 2,000자 · 읽는 일은 전에 한 대로 하지 않음 · 못 찾았으면 '끝났어요'가 아님. */
    private static void v157() throws Exception {
        for (String s : new String[]{"리뷰 확인해서 단점 알려 줘", "리뷰 끝까지 읽고 단점만 알려 줘", "이 상품 후기 요약해 줘", "상품평 어때?", "약관 끝까지 읽어 줘", "공지 내용 알려 줘", "기사 요약해 줘"}) ok47("157 긴 글을 읽는 일: " + s, CoachRead.job(s));
        for (String s : new String[]{"", "유튜브에서 냄비 리뷰 틀어 줘", "리뷰 써 줘", "리뷰에 좋다고 적어 줘", "댓글 달아 줘", "편지함 들어가서 최근 편지 요약해줘", "다크 모드 켜 줘", "유튜브에서 뉴스 틀어 줘", "배터리 몇 퍼센트인지 알려 줘", "내일 6시 2명 예약해줘", "리뷰 삭제해 줘"}) ok47("157 아님: " + s, !CoachRead.job(s));
        ok47("157 null", !CoachRead.job(null) && !CoachRead.fresh(null) && !CoachRead.none(null));
        for (String s : new String[]{"리뷰 확인해서 단점 알려 줘", "약관 끝까지 읽어 줘", "쿠팡에서 냄비 후기 요약해 줘"}) ok47("157 전에 한 대로 하지 않음: " + s, CoachRead.fresh(s) && !CoachMemo.keepable(s));
        for (String s : new String[]{"유튜브에서 뉴스 틀어 줘", "회사 앱 공지 알려 줘", "편지함 들어가서 최근 편지 요약해줘", "배터리 몇 퍼센트인지 알려 줘", "유튜브에서 냄비 리뷰 틀어 줘"}) ok47("157 전처럼 기억함: " + s, CoachMemo.keepable(s));

        for (String s : new String[]{"리뷰를 찾지 못했어요. 상품 설명만 있어요.", "리뷰를 못 찾았어요.", "이 상품은 리뷰를 찾지 못했어요", "이 화면에서는 리뷰 화면을 찾을 수 없어요.", "리뷰가 보이지 않아요.", "후기를 하나도 못 읽었어요. 다시 시켜 주세요.", "리뷰는 안 보여요."}) ok47("157 못 찾음: " + s, CoachRead.none(s));
        for (String s : new String[]{"", "단점은 손잡이가 헐거워지는 것이에요. 혼자 고치기 어려워요라는 말이 많아요.", "리뷰 35개에서 단점은 찾지 못했어요.", "손잡이가 헐겁다는 리뷰는 찾지 못했어요.", "불편하다는 글은 못 찾았어요.", "리뷰를 찾지 못했지만 설명에는 무겁다고 적혀 있어요.", "단점은 세 가지예요. 사진 리뷰는 못 찾았어요.", "나쁜 리뷰는 안 보여요."}) ok47("157 다 읽고 한 답: " + s, !CoachRead.none(s));
        ok47("157 못 찾았으면 막힘 카드도 끝도 아님", !CoachPolicy.stuck("🔎 리뷰를 찾지 못했어요.") && !CoachTalk.finished("🔎 리뷰를 찾지 못했어요."));

        for (String s : new String[]{"35", "(35)", "4.8", "★ 4.8", "1,234", "35개", "1.2만", "999+"}) {
            ok47("157 숫자만 있는 칸은 기억하지 않음: " + s, road("가짜상점에서 냄비 보여 줘", act("open", ""), act("click", s)) == null);
        }
        ok47("157 말씀하신 숫자는 기억", road("가짜티비에서 7번 채널 틀어 줘", act("open", ""), act("click", "7")) != null);
        for (String s : new String[]{"99+ 편지함", "뉴스 모음 2시간", "리뷰 35", "2배속"}) ok47("157 글이 있는 칸은 기억: " + s, road("가짜상점에서 냄비 보여 줘", act("open", ""), act("click", s)) != null);
        CoachMemo.Route good = road("유튜브에서 뉴스 틀어 줘", act("open", ""), act("click", "검색"), act("type", "뉴스"), act("click", "뉴스")), num = road("가짜상점에서 냄비 보여 줘", act("open", ""), act("click", "냄비")), rev = road("유튜브에서 뉴스 틀어 줘", act("open", ""), act("click", "검색"));
        num.acts.get(1).text = "35"; // 1.56 까지 배워 둔 것
        rev.said = "리뷰 확인해서 단점 알려 줘";
        List<CoachMemo.Route> back = CoachMemo.routes(CoachMemo.routesJson(java.util.Arrays.asList(good, num, rev)));
        ok47("157 전에 배워 둔 숫자·리뷰 길은 버리고 나머지는 그대로", back.size() == 1 && back.get(0).said.equals("유튜브에서 뉴스 틀어 줘") && back.get(0).acts.size() == 4);

        StringBuilder big = new StringBuilder();
        while (big.length() < 2600) big.append("이 냄비는 두 달째 쓰고 있어요. 열이 고르게 퍼져서 좋아요. ");
        org.json.JSONArray nodes = new org.json.JSONArray();
        List<String[]> raw = new ArrayList<>();
        String[] cls = {"TextView", "Button", "EditText", "CheckBox"};
        for (int i = 0; i < 60; i++) {
            String c = "android.widget." + (i < 4 ? cls[i] : "TextView");
            nodes.put(CoachPolicy.node("n" + i, i + " " + big, "", c, false, i == 2, false, 0, i, 9, i + 1));
            raw.add(i == 2 ? null : new String[]{i + " " + big, ""});
        }
        nodes.put(CoachPolicy.node("pw", big.toString(), "", "android.widget.TextView", false, false, true, 0, 70, 9, 71));
        raw.add(null);
        String was = nodes.toString();
        org.json.JSONArray l = CoachPolicy.longer(nodes, raw, true, CoachPolicy.READ_MAX, CoachPolicy.READ_TOTAL), old = CoachPolicy.longer(nodes, raw, true);
        int sum = 0, s4 = 0;
        for (int i = 0; i < l.length(); i++) {
            sum += l.optJSONObject(i).optString("text").length();
            s4 += old.optJSONObject(i).optString("text").length();
        }
        ok47("157 읽는 일은 칸마다 2,000자", l.optJSONObject(0).optString("text").length() == 2000);
        for (int i = 1; i < 4; i++) ok47("157 단추·쓰는 칸은 80자 " + cls[i], l.optJSONObject(i).optString("text").length() == 80);
        ok47("157 비밀번호 칸은 빈 글", l.optJSONObject(60).optString("text").isEmpty());
        ok47("157 화면 전체 16,000자 " + sum, sum <= 16000 && sum > 15900);
        ok47("157 다른 일은 400자·8,000자 그대로 " + s4, old.optJSONObject(0).optString("text").length() == 400 && s4 <= 8000 && s4 > 7900);
        ok47("157 폰의 칸은 그대로", nodes.toString().equals(was));
        CoachPolicy.Action a = new CoachPolicy.Action();
        a.type = "click";
        a.targetText = l.optJSONObject(0).optString("text");
        CoachPolicy.shortTarget(a, nodes, l);
        ok47("157 긴 글로 짚어도 그 칸", a.targetId.equals("n0") && a.targetText.equals(nodes.optJSONObject(0).optString("text")));
        String card = big.substring(0, 900) + " 카드 1234-5678-9012-3456 인증번호 482913 입니다";
        org.json.JSONArray cn = new org.json.JSONArray().put(CoachPolicy.node("c", card, "", "android.widget.TextView", false, false, false, 0, 0, 9, 9));
        String cs157 = CoachPolicy.longer(cn, java.util.Arrays.<String[]>asList(new String[]{card, ""}), true, CoachPolicy.READ_MAX, CoachPolicy.READ_TOTAL).optJSONObject(0).optString("text");
        ok47("157 길어진 글 속의 카드·인증 번호도 가림", cs157.length() > 800 && !cs157.contains("5678") && !cs157.contains("482913"));
    }

    private static void v156() {
        String o = "https://pc.example.net:8443", o2 = "https://pc.example.net";
        ok47("두 번 누르기: 0.3초 안", CoachJarvis.twice(1000, 1300) && CoachJarvis.twice(1000, 1080));
        ok47("두 번 누르기 아님: 0.3초 넘음·처음", !CoachJarvis.twice(1000, 1301) && !CoachJarvis.twice(0, 100) && !CoachJarvis.twice(1000, 900));
        check("화면 주소", CoachJarvis.path(json("{\"jarvis_bubble\":\"/coach\"}")).equals("/coach"), "");
        check("화면 주소: 안쪽 칸", CoachJarvis.path(json("{\"mobile_coach\":{\"jarvis_bubble\":\"/coach\"}}")).equals("/coach"), "");
        for (String bad : new String[]{"{}", "{\"jarvis_bubble\":\"\"}", "{\"jarvis_bubble\":null}", "{\"jarvis_bubble\":true}", "{\"jarvis_bubble\":\"//evil.example/c\"}",
                "{\"jarvis_bubble\":\"https://evil.example/c\"}", "{\"jarvis_bubble\":\"/\\\\evil.example\"}", "{\"jarvis_bubble\":\"/a b\"}"})
            check("꺼짐·이상한 주소는 안 씀 " + bad, CoachJarvis.path(json(bad)).isEmpty(), CoachJarvis.path(json(bad)));
        check("없는 답", CoachJarvis.path(null).isEmpty(), "");
        check("주소 만들기", CoachJarvis.url(o, "/coach", true, true).equals(o + "/coach?theme=dark&blur=1&can=mission,speak"), CoachJarvis.url(o, "/coach", true, true));
        check("주소 만들기: 이미 ? 가 있음", CoachJarvis.url(o, "/coach?v=2#a", false, false).equals(o + "/coach?v=2&theme=light&can=mission,speak#a"), CoachJarvis.url(o, "/coach?v=2#a", false, false));
        ok47("그 화면만 연다", CoachJarvis.page(o, "/coach", o + "/coach?theme=dark") && CoachJarvis.page(o, "/coach?v=2", o + "/coach/") && CoachJarvis.page(o2, "/coach", o2 + ":443/coach#x"));
        for (String u : new String[]{"https://pc.example.net/coach", "http://pc.example.net:8443/coach", "https://pc.example.net.evil.example:8443/coach", "https://pc.example.net:8443@evil.example/coach",
                "https://evil.example/https://pc.example.net:8443/coach", o + "/login", o + "/coachx", o + "/", "javascript:1", "", "about:blank", "https://a@pc.example.net:8443/coach", "//pc.example.net:8443/coach"})
            check("열지 않는 주소 " + u, !CoachJarvis.page(o, "/coach", u), "");
        check("없는 주소", !CoachJarvis.page(o, "/coach", null) && !CoachJarvis.same(null, o), "");
        String[][] links = {{o + "/?conv=3", "jarvis"}, {"/files/a.pdf", "jarvis"}, {"https://map.kakao.com/link/map/1", "web"}, {"http://example.com", "web"}, {"kakaomap://route?ep=1,2", "app"}, {"nmap://route", "app"},
                {"vnd.youtube:abc", "app"}, {"tel:02-123-4567", "app"}, {"mailto:a@b.example", "app"}, {"market://details?id=x", "app"}, {"intent://x#Intent;scheme=nmap;end", "intent"}, {"INTENT://x", "intent"},
                {"javascript:alert(1)", ""}, {"JavaScript:alert(1)", ""}, {"file:///sdcard/a", ""}, {"content://x/y", ""}, {"data:text/html,x", ""}, {"blob:https://x", ""}, {"android-app://x", ""}, {"//evil.example/a", ""}, {"그냥 글", ""}, {"", ""}, {"https://", ""}};
        for (String[] l : links) check("링크 " + l[0], CoachJarvis.link(o, l[0]).equals(l[1]), CoachJarvis.link(o, l[0]));
        check("자비스 앱으로 넘길 길", CoachJarvis.inner(o, o + "/?conv=3#m").equals("/?conv=3#m") && CoachJarvis.inner(o, o).equals("/") && CoachJarvis.inner(o, "https://x.example/a").isEmpty(), "");
        check("출처 모양", CoachJarvis.bare("https://PC.example.net:443").equals(o2) && CoachJarvis.bare(o).equals(o) && CoachJarvis.bare("http://a.example").equals("http://a.example"), "");
        check("자비스 앱 이름", CoachJarvis.mainApp("app.x.y.coach").equals("app.x.y") && CoachJarvis.mainApp("app.x.y").isEmpty() && CoachJarvis.mainApp(null).isEmpty(), "");
        String said = "\"따옴표\" 랑 \\ 랑\n줄 </script> \u2028 끝";
        String js = CoachJarvis.askJs(said, false);
        check("들은 그대로 (글이 코드가 되지 않음)", js.contains("\\\"따옴표\\\"") && !js.contains("\n") && !js.contains("\u2028") && js.contains("voice:true,speak:false"), js);
        check("듣기 끝에는 글을 안 보냄", CoachJarvis.hearJs(false, "비밀").contains("on:false") && !CoachJarvis.hearJs(false, "비밀").contains("비밀"), "");
        CoachJarvis.Msg m = CoachJarvis.read("{\"type\":\"open\",\"path\":\"/?conv=1\"}");
        check("알림: 이어 보기", m != null && m.type.equals("open") && m.value.equals("/?conv=1"), "");
        m = CoachJarvis.read("{\"type\":\"done\",\"ok\":false,\"error\":\"시간\"}");
        check("알림: 답 못 함", m != null && !m.ok && m.value.equals("시간"), "");
        for (String t : new String[]{"ready", "asked", "state", "mic", "mic_stop", "close", "url", "done"}) check("알림 " + t, CoachJarvis.read("{\"type\":\"" + t + "\"}") != null, "");
        for (String t : new String[]{null, "", "글", "[]", "{}", "{\"type\":\"eval\"}"}) check("모르는 알림은 버림 " + t, CoachJarvis.read(t) == null, "");
        for (String w : new String[]{"login", "404", "gone", "slow", "net", "HTTP 500"}) check("안 될 때 말 " + w, CoachJarvis.why(w).length() > 5, "");
        for (String money : new String[]{"com.kbstar.kbbank", "viva.republica.toss", "com.kakaopay.app"}) check("묻기도 쉬는 앱 " + money, CoachPolicy.sensitive(money, ""), "");
    }

    private static void v155() throws Exception {
        String ko = "이 냄비는 두 달째 쓰고 있어요. 처음에는 열이 고르게 퍼지고 바닥이 두꺼워서 만족스러웠습니다. 뚜껑도 잘 맞고 넘치지도 않아요. 그런데 요즘 손잡이 나사가 자꾸 풀려서 불편합니다.";
        StringBuilder big = new StringBuilder();
        while (big.length() < 900) big.append(ko).append(' ');
        String url = "https://example.com/" + "a1".repeat(80), en = "This pan heats evenly and the lid fits well, but the handle screws keep coming loose after two months of daily use.";
        String[][] rows = {{ko, "", "android.widget.TextView"}, {big.toString(), "", "android.view.View"}, {ko, "", "android.widget.Button"}, {ko, "", "android.widget.EditText"}, {url, "", "android.widget.TextView"},
                {ko, "설명 " + ko, "android.widget.TextView"}, {"", "설명 " + ko, "android.view.View"}, {en, "", "android.widget.TextView"}, {ko + " 인증번호 482913 입니다. 카드 1234-5678-9012-3456", "", "android.widget.TextView"},
                {"가격 39,000원", "", "android.widget.TextView"}, {ko, "", "android.widget.CheckBox"}, {ko, "", "android.widget.ImageButton"}};
        org.json.JSONArray nodes = new org.json.JSONArray();
        List<String[]> raw = new ArrayList<>();
        for (int i = 0; i < rows.length; i++) {
            nodes.put(CoachPolicy.node("n" + i, rows[i][0], rows[i][1], rows[i][2], false, i == 3, false, 0, i * 100, 500, i * 100 + 90));
            raw.add(i == 3 ? null : new String[]{rows[i][0], rows[i][1]});
        }
        nodes.put(CoachPolicy.node("pw", ko, "", "android.widget.TextView", false, false, true, 0, 1300, 500, 1390));
        raw.add(null);
        String was = nodes.toString();
        org.json.JSONArray l = CoachPolicy.longer(nodes, raw, true);
        java.util.function.IntFunction<String> t = i -> l.optJSONObject(i).optString("text");
        ok47("155 한글 문단이 끝까지", t.apply(0).equals(ko));
        ok47("155 아주 긴 문단은 400자", t.apply(1).length() == 400 && t.apply(1).endsWith("…"));
        for (int i : new int[]{2, 3, 10, 11}) ok47("155 단추·쓰는 칸은 80자 " + rows[i][2], t.apply(i).length() == 80);
        ok47("155 주소 한 덩어리는 80자", t.apply(4).length() == 80);
        ok47("155 글과 설명이 다 있으면 글만", t.apply(5).equals(ko) && l.optJSONObject(5).optString("desc").length() == 80);
        ok47("155 설명만 있으면 설명을", l.optJSONObject(6).optString("desc").equals("설명 " + ko));
        ok47("155 외국어 문단도", t.apply(7).equals(en));
        ok47("155 인증번호·카드 번호는 가림", t.apply(8).contains("[숫자]") && !t.apply(8).contains("482913") && !t.apply(8).contains("5678"));
        ok47("155 짧은 글·비밀번호 칸 그대로", t.apply(9).equals("가격 39,000원") && t.apply(12).isEmpty());
        ok47("155 폰의 칸은 그대로 80자", nodes.toString().equals(was) && nodes.optJSONObject(0).optString("text").length() == 80);
        org.json.JSONArray al = CoachPolicy.longer(nodes, raw);
        ok47("155 평소 보기(analyze)는 한글 80자 그대로", al.optJSONObject(0).optString("text").length() == 80 && al.optJSONObject(7).optString("text").equals(en));
        org.json.JSONArray many = new org.json.JSONArray();
        List<String[]> mr = new ArrayList<>();
        for (int i = 0; i < 60; i++) {
            many.put(CoachPolicy.node("n" + i, i + " " + big, "", "android.widget.TextView", false, false, false, 0, i, 9, i + 1));
            mr.add(new String[]{i + " " + big, ""});
        }
        int sum = 0;
        org.json.JSONArray ml = CoachPolicy.longer(many, mr, true);
        for (int i = 0; i < ml.length(); i++) sum += ml.optJSONObject(i).optString("text").length();
        ok47("155 화면 전체 8,000자·60칸 " + sum, ml.length() == 60 && sum <= 8000 && sum > 7900);

        ok47("155 가게·브라우저·네이버는 길게", CoachPolicy.mayLong("com.coupang.mobile", "쿠팡", "", nodes) && CoachPolicy.mayLong("com.android.chrome", "Chrome", "이용약관", nodes) && CoachPolicy.mayLong("com.nhn.android.search", "NAVER", "", nodes));
        for (String[] p : new String[][]{{"com.kakao.talk", "카카오톡"}, {"org.telegram.messenger", "Telegram"}, {"com.samsung.android.messaging", "메시지"}, {"com.google.android.gm", "Gmail"}, {"com.samsung.android.email.provider", "이메일"},
                {"com.nhn.android.mail", "네이버 메일"}, {"com.microsoft.office.outlook", "Outlook"}, {"com.samsung.android.dialer", "전화"}, {"com.samsung.android.incallui", "통화"}, {"com.samsung.android.app.contacts", "연락처"},
                {"com.kbstar.kbbank", "KB스타뱅킹"}, {"viva.republica.toss", "토스"}, {"com.kakaopay.app", "카카오페이"}, {"", ""}})
            ok47("155 늘리지 않는 앱 " + p[1], !CoachPolicy.mayLong(p[0], p[1], "", nodes));
        org.json.JSONArray mail = new org.json.JSONArray().put(CoachPolicy.node("a", "받은메일함", "", "android.widget.TextView", true, false, false, 0, 0, 9, 9));
        ok47("155 네이버 앱 안의 메일 화면은 그대로", !CoachPolicy.mayLong("com.nhn.android.search", "NAVER", "", mail) && !CoachPolicy.mayLong("com.android.chrome", "Chrome", "네이버 메일 - Chrome", nodes));

        CoachPolicy.Action a = CoachPolicy.action(new org.json.JSONObject().put("type", "click").put("target_text", ko));
        CoachPolicy.shortTarget(a, nodes, l);
        ok47("155 긴 글로 짚은 칸은 폰의 칸으로", a.targetId.equals("n0") && a.targetText.equals(nodes.optJSONObject(0).optString("text")));
        a = CoachPolicy.action(new org.json.JSONObject().put("type", "click").put("target_text", "리뷰 전체보기"));
        CoachPolicy.shortTarget(a, nodes, l);
        ok47("155 짧은 글은 그대로", a.targetId.isEmpty() && a.targetText.equals("리뷰 전체보기"));

        for (String s : new String[]{"리뷰 끝까지 읽고 단점만 알려 줘", "약관 끝까지 읽어 줘", "이 페이지 끝까지 읽고 요약해 줘", "리뷰 다 읽고 중요한 거 알려 줘", "이 글 전부 읽고 요약해줘"}) ok47("155 끝까지 읽기 '" + s + "'", CoachRead.through(s));
        for (String s : new String[]{"현재 화면에서 최근 편지 요약해줘", "메시지 모두 읽음 처리해줘", "이 화면 요약해줘", "최근 메일 중 중요한 거 알려줘", "다 지워줘", "예약 끝까지 해줘"}) ok47("155 아님 '" + s + "'", !CoachRead.through(s));
        ok47("155 PC 가 읽는 중", CoachRead.going("끝까지 읽고 있어요 (3화면째)") && !CoachRead.going("아래로 조금 내려 볼게요.") && !CoachRead.going("화면을 찾고 있어요"));
    }

    private static void v154() {
        System.out.println("1.54 팔로우 목록까지 가는 길은 배움");
        String ig = "com.instagram.android", row = "프로필 사진 프로필 사진 gasang_ 가상이 메시지 보내기 닫기";
        List<CoachPolicy.Step> all = java.util.Arrays.asList(tapped(ig, "프로필", ""), tapped(ig, "152 팔로워", ""), tapped(ig, row, ""), tapped(ig, "2,128 팔로워", ""), tapped(ig, "팔로우", "요청됨"), tapped(ig, "팔로우", "메시지 보내기"), tapped(ig, "프로필", ""));
        List<CoachPolicy.Step> way = CoachPolicy.way(all);
        ok47("팔로우 앞의 네 걸음만", way.size() == 4 && way.get(3).target().equals("2,128 팔로워") && !CoachPolicy.bulkSocial(way) && CoachPolicy.way(all.subList(4, 6)).isEmpty());
        CoachPolicy.Recipe r = new CoachPolicy.Recipe();
        r.goal = "팔로우하기";
        r.steps.addAll(way);
        r.way = true;
        ok47("가는 길이라고 폰에 저장", CoachPolicy.Recipe.of(r.json()).way);
        r.way = false;
        ok47("전에 배운 것은 그대로", !CoachPolicy.Recipe.of(r.json()).way);
        ok47("수만 바뀐 단추", CoachPolicy.sameCount("152 팔로워", "153 팔로워") && CoachPolicy.sameCount("2,128 팔로워", "2,131 팔로워") && CoachPolicy.sameCount("9,998 팔로워", "1만 팔로워") && CoachPolicy.sameCount("팔로워 152명", "팔로워 160명"));
        ok47("다른 사람의 팔로워·다른 단추는 아님", !CoachPolicy.sameCount("152 팔로워", "2,128 팔로워") && !CoachPolicy.sameCount("152 팔로워", "152 팔로잉") && !CoachPolicy.sameCount("12월 31일", "12월 30일") && !CoachPolicy.sameCount("152 팔로워", "팔로워"));
        ok47("그 계정 줄", CoachPolicy.sameRow(row, "프로필 사진 gasang_ 가상이 팔로잉") && !CoachPolicy.sameRow(row, "프로필 사진 gasang_2 나가상 메시지 보내기") && !CoachPolicy.sameRow("프로필 사진 닫기", "프로필 사진 닫기") && !CoachPolicy.sameRow("삭제", "삭제"));
        ok47("이어 적은 줄은 글이 바뀌는 단추가 아님", CoachPolicy.labelBefore(java.util.Arrays.asList(new String[][]{{"follow_list_container 프로필 사진 follow_list_user_imageview ga", "c", "0", "300", "1000", "380"}}), "프로필 사진 gasang_ 가상이", "x:id/c", 0, 300, 1000, 380).isEmpty());
    }

    private static void v153() {
        System.out.println("1.53 배운 일이 예약 이야기보다 먼저 · 누르기 전 글 · 광고 화면에서 되돌아오기");
        ok47("같은 일", CoachPolicy.sameWork("메모 정렬 대신해줘", "메모 정렬 자동") && CoachPolicy.sameWork("출석 체크", "출석 체크하기") && !CoachPolicy.sameWork("메모", "메모 정렬") && !CoachPolicy.sameWork("해줘", "대신해줘"));
        for (String s : new String[]{"방금 보여 준 대로 해 줘", "배운 대로 해줘", "가르쳐 준 거 해 줘", "아까 보여준대로 똑같이 해줘", "학습한 대로 해봐"}) ok47("'" + s + "'", CoachPolicy.asTaught(s));
        for (String s : new String[]{"배운 거 보여 줘", "내가 보여 줄게", "보여 줘", "메뉴 보여 줘", "해줘"}) ok47("'" + s + "' 는 아님", !CoachPolicy.asTaught(s));
        for (String s : new String[]{"팔로우 대신해줘", "팔로우 자동", "좋아요 자동으로 다 눌러 줘", "맞팔 전부 해줘", "10명 팔로우해 줘"}) ok47("'" + s + "' 는 하지 않음", CoachPolicy.bulkSocial(s));
        for (String s : new String[]{"가상계정 팔로우해 줘", "팔로우", "이 영상 좋아요 눌러줘", "팔로우 알림 전부 꺼줘", "좋아요 모두 몇 명인지 알려줘", "메일 대신 써줘", "좋아요 계속 해줘", "좋아요 알아서 다 해줘", "카톡으로 가상이한테 인스타 전부 팔로우해 달라고 보내줘"}) ok47("'" + s + "' 는 전처럼", !CoachPolicy.bulkSocial(s));
        String ig = "com.instagram.android";
        ok47("요청됨·메시지 보내기로 적힌 옛 기억도 알아봄", CoachPolicy.bulkSocial(java.util.Arrays.asList(tapped(ig, "요청됨", ""), tapped(ig, "메시지 보내기", ""))) && CoachPolicy.bulkSocial(java.util.Arrays.asList(tapped(ig, "팔로우", "요청됨"), tapped(ig, "팔로우", "팔로잉")))
                && !CoachPolicy.bulkSocial(java.util.Arrays.asList(tapped(ig, "검색", ""), tapped(ig, "팔로우", "팔로잉"))) && !CoachPolicy.bulkSocial(java.util.Arrays.asList(tapped("com.example.memo", "좋아요", ""), tapped("com.example.memo", "좋아요", ""))));
        List<String[]> seen = java.util.Arrays.asList(new String[]{"켜기", "btn", "800", "300", "1000", "380"}, new String[]{"켜기", "btn", "800", "500", "1000", "580"});
        ok47("누르기 전 글", CoachPolicy.labelBefore(seen, "켜짐", "x:id/btn", 800, 300, 1000, 380).equals("켜기") && CoachPolicy.labelBefore(seen, "켜기", "x:id/btn", 800, 300, 1000, 380).isEmpty()
                && CoachPolicy.labelBefore(seen, "켜짐", "x:id/btn", 800, 400, 1000, 480).isEmpty() && CoachPolicy.labelBefore(seen, "켜짐", "x:id/other", 800, 300, 1000, 380).isEmpty());
        List<String[]> slid = java.util.Arrays.asList(new String[]{"켜짐", "btn", "800", "300", "1000", "380"}, new String[]{"켜기", "btn", "800", "700", "1000", "780"}), same = java.util.Arrays.asList(new String[]{"켜짐", "btn", "800", "300", "1000", "380"}, seen.get(1));
        ok47("목록이 밀렸으면 옆 줄의 글을 가져오지 않음", CoachPolicy.stood(seen, same, 900, 340) && !CoachPolicy.stood(seen, slid, 900, 340));
        CoachPolicy.Step b = CoachPolicy.Step.of(tapped(ig, "켜기", "켜짐").json());
        ok47("누른 뒤 글도 폰에 저장", b.after.equals("켜짐") && b.target().equals("켜기") && CoachPolicy.Step.of(tapped(ig, "켜기", "").json()).after.isEmpty());
        for (String s : new String[]{"응", "응 예약 돼", "네 그걸로 해 줘", "응 그 시간으로 예약해줘"}) ok47("'" + s + "' = 가까운 시간으로", CoachBook.takes(s));
        for (String s : new String[]{"응 7시로 해줘", "아니", "어제 것", "예약 취소해줘", "응 다른 데"}) ok47("'" + s + "' 는 아님", !CoachBook.takes(s));
        ok47("'대신해 줘'는 예약 이야기가 아님", !CoachPc.bookish("이거 대신해줘") && !CoachPc.bookish("설명 대신 해줘") && CoachPc.bookish("거기 대신 문정역으로") && CoachPc.bookish("7시로"));
        ok47("캐치테이블 기획전 화면", CoachStep.detour(promo(), "가상식당") && !CoachStep.detour(promo("가상식당 · 이탈리아음식"), "가상식당") && !CoachStep.detour(promo("예약하기"), "가상식당"));
    }

    private static List<CoachStep.Cell> promo(String... more) {
        List<String> l = new ArrayList<>(java.util.Arrays.asList("뒤로", "가장 핫한 연말은 캐치테이블에서", "공유", "한정 수량 호텔 케이크", "트리 명소 공유 이벤트", "단독 콜라보 팝업", "데이트 핫플 BEST 보러가기"));
        l.addAll(java.util.Arrays.asList(more));
        for (int i = 0; i < l.size(); i++) l.set(i, l.get(i) + "@60," + (90 + i * 120) + ",1100," + (190 + i * 120) + "*");
        return cs(l);
    }

    private static void v152() {
        System.out.println("1.52 친구 | 소식 · 열었어 보내 봐 · 옆 사람에게 한 말");
        org.json.JSONArray f = talk("친구@60,90,300,180", "친구@60,205,240,255*", "소식@260,205,440,255*", "홍가상@60,300,800,370*", "이순신@60,470,800,540*", "d:친구 탭@0,2180,270,2320");
        ok47("'소식'을 내 프로필로 알지 않음", CoachKakao.friendsChip(f, 2340) == 1 && CoachKakao.myRow(f, 2340, new ArrayList<>()) == 3);
        ok47("나뉘지 않은 카톡은 전처럼", CoachKakao.friendsChip(talk("친구@60,90,300,180", "홍가상@60,300,800,370*"), 2340) == -1);
        for (String s : new String[]{"열었어 보내 봐", "열었어", "방 열었어 보내줘", "보내 봐", "여기에 보내줘", "이 방이야", "응 열었어요"}) ok47("'" + s + "' 는 방을 열었다는 말", CoachKakao.opened(s));
        for (String s : new String[]{"유튜브 열어줘", "엄마한테 보내줘", "응", "다시 해 줘", "카톡 열었어", "", "해줘", "여기 어디야"}) ok47("'" + s + "' 는 아님", !CoachKakao.opened(s));
        for (String s : new String[]{"가상아 저기 같이 놀자", "미소야 친구랑 같이 놀아", "준민아 밥 먹자"}) ok47("'" + s + "' 는 옆 사람에게", CoachTalk.aside(s));
        for (String s : new String[]{"자비스야 어제 것만", "아니야 문정역점", "찾아야 되는 게 저거", "좋아 어제 것만", "문정역점", "거기야 문정역점", "가상아 유튜브 틀어 줘", "맞아 그 파일", "같아 보이는 것만", "봐야 할 것만", "코치야 두 번째", "먹어야 하는 약"}) ok47("'" + s + "' 는 아님", !CoachTalk.aside(s));
        ok47("설명으로만 있는 방 제목", CoachPolicy.currentRoom(talk("d:홍가상@160,90,700,180", "메시지 입력@120,2100,880,2210!"), 2340).equals("홍가상") && CoachPolicy.currentRoom(talk("d:뒤로가기 버튼@20,90,120,180", "메시지 입력@120,2100,880,2210!"), 2340).isEmpty());
    }

    private static void v151() throws Exception {
        System.out.println("1.51 외국어 글 400자 · 번역은 끝까지 · 닫음 알림");
        String en = "The quick brown fox jumps over the lazy dog and keeps running. ".repeat(12), ko = "가상의 우리말 문장이 길게 이어집니다. ".repeat(12), ja = "これは長い文章です。".repeat(60);
        String t = sent("android.widget.TextView", false, false, en).optJSONObject(0).optString("text");
        check("영어는 400자", t.length() == 400 && t.endsWith("…"), t.length());
        check("일본어도 400자", sent("android.widget.TextView", false, false, ja).optJSONObject(0).optString("text").length() == 400, "");
        check("한글이 있으면 80자", sent("android.widget.TextView", false, false, ko).optJSONObject(0).optString("text").length() == 80 && sent("x", false, false, en.substring(0, 300) + " 끝").optJSONObject(0).optString("text").length() == 80, "");
        check("쓰는 칸은 80자", sent("android.widget.EditText", true, false, en).optJSONObject(0).optString("text").length() == 80, "");
        check("비밀번호 칸은 빈 글", sent("android.widget.EditText", false, true, en).optJSONObject(0).optString("text").isEmpty(), "");
        check("단추는 80자", sent("android.widget.Button", false, false, en).optJSONObject(0).optString("text").length() == 80, "");
        check("주소 한 덩어리는 80자", sent("x", false, false, "https://example.com/a?token=" + "abc123".repeat(40)).optJSONObject(0).optString("text").length() == 80, "");
        t = sent("x", false, false, en.substring(0, 120) + " Reset here https://example.com/reset?token=SECRETSECRET now. Your code is 482913 and card 1234 5678 1234 5678 thanks").optJSONObject(0).optString("text");
        check("열쇠·코드·카드 번호는 가림", t.length() > 120 && !t.contains("SECRET") && !t.contains("482913") && !t.contains("5678"), t);
        String[] many = new String[60];
        java.util.Arrays.fill(many, en);
        org.json.JSONArray a = sent("x", false, false, many);
        check("화면 전체 8,000자까지", a.length() == 60 && size(a) <= 8000 && size(a) > 7900 && a.optJSONObject(59).optString("text").length() == 80, size(a));
        org.json.JSONArray both = new org.json.JSONArray();
        List<String[]> r = new ArrayList<>();
        for (int i = 0; i < 60; i++) {
            both.put(CoachPolicy.node("n" + i, ko, ko, "x", false, false, false, 0, 0, 1, 1));
            r.add(new String[]{ko, ko});
        }
        check("짧은 글만으로 넘어도 8,000자까지", size(CoachPolicy.longer(both, r)) <= 8000, size(CoachPolicy.longer(both, r)));
        org.json.JSONArray one = new org.json.JSONArray().put(CoachPolicy.node("n", en, en, "x", false, false, false, 0, 0, 1, 1));
        org.json.JSONArray out = CoachPolicy.longer(one, java.util.Collections.singletonList(new String[]{en, en}));
        ok47("같은 글은 한 번만 길게 · 원래 칸은 그대로", out.optJSONObject(0).optString("text").length() == 400 && out.optJSONObject(0).optString("desc").length() == 80 && one.optJSONObject(0).optString("text").length() == 80);
        CoachPolicy.Tip p = CoachPolicy.tip(json("{}").put("state", "tip").put("tip", json("{}").put("title", "번역").put("tip", ko.repeat(3)).put("translated", "영어").put("kind", org.json.JSONObject.NULL)));
        ok47("번역은 600자", p.tip.length() >= 590 && p.translated.equals("영어") && p.kind.isEmpty());
        ok47("번역은 '화면에 없는 말'이라고 버리지 않음", CoachIdea.dull(p, java.util.Arrays.asList(en), new ArrayList<>()).isEmpty());
        p = CoachPolicy.tip(json("{}").put("state", "tip").put("tip", json("{}").put("title", "가").put("tip", ko.repeat(3)).put("kind", "일정")));
        ok47("다른 팁은 전처럼 300자 · 종류", p.tip.length() <= 300 && p.kind.equals("일정") && p.translated.isEmpty());
    }

    private static void v150() {
        System.out.println("1.50 나와의 채팅: 다른 모양의 내 프로필 · 후보 줄 차례로 · 기록에 이름 안 남김");
        org.json.JSONArray me = talk("홍가상@300,1500,780,1600", "채팅@60,1900,500,1970*", "프로필 편집@560,1900,1000,1970*"), other = talk("이순신@300,1500,780,1600", "1:1 채팅@60,1900,500,1970*", "통화하기@560,1900,1000,1970*");
        ok47("내 프로필의 '채팅'", CoachKakao.mine(me) && CoachKakao.toSelf(me) == 1 && !CoachKakao.mine(other) && CoachKakao.toSelf(other) == -1);
        org.json.JSONArray f = talk("친구@60,90,300,180", "연말 소식 모아보기@60,300,800,370*", "홍가상@60,470,800,540*", "생일인 친구 1@60,640,800,710*", "d:친구 탭@0,2180,270,2320", "d:채팅 탭@270,2180,540,2320");
        ok47("후보 줄을 차례로", CoachKakao.myRow(f, 2340, new ArrayList<>()) == 1 && CoachKakao.myRow(f, 2340, java.util.Arrays.asList("연말 소식 모아보기")) == 2 && CoachKakao.myRow(f, 2340, java.util.Arrays.asList("연말 소식 모아보기", "홍가상")) == -1);
        ok47("채팅 탭", CoachKakao.chatsTab(f, 1080, 2340) == 5 && CoachKakao.chatsTab(talk("채팅@60,90,300,180"), 1080, 2340) == -1);
        String s = CoachKakao.shape(talk("홍가상@300,1500,780,1600", "프로필 편집@560,1900,1000,1970*", "내일 병원 예약@60,300,800,370"));
        check("기록에는 이름·대화가 안 남음", s.equals("글3자, 프로필편집*, 글6자"), s);
        ok47("확인 카드에 열린 방 이름", CoachKakao.selfShown("홍가상").contains("홍가상") && CoachKakao.selfShown("나와의 채팅").equals("나와의 채팅"));
    }

    private static void v149() {
        System.out.println("1.49 카톡 보내기는 폰이 직접 · '○○ 안내해 줘' · 끊긴 답");
        String[][] t = {{"카카오톡으로 나한테 안녕이라 보내 봐", "나/안녕"}, {"카카오톡 열어서 나한테 안녕이라 보내 봐", "나/안녕"}, {"카톡으로 엄마한테 곧 도착해요 보내줘", "엄마/곧 도착해요"}, {"카톡으로 이순신에게 사랑해라고 보내줘", "이순신/사랑해"},
                {"카톡으로 엄마한테 '오늘 늦어'라고 보내줘", "엄마/오늘 늦어"}, {"나한테 카톡으로 우유 사기 보내줘", "나/우유 사기"}, {"카톡으로 민수한테 밥 먹었어? 라고 보내줘", "민수/밥 먹었어?"},
                {"카톡으로 엄마한테 늦는다고 보내줘", "-"}, {"카톡으로 엄마한테 빨리 오라고 보내줘", "-"}, {"카톡으로 엄마한테 사진 보내줘", "-"}, {"카톡으로 엄마한테 이거 보내줘", "-"}, {"카톡으로 김 대리님한테 안녕하세요 보내줘", "-"},
                {"카톡으로 엄마한테 축하 메시지 보내줘", "-"}, {"엄마한테 문자로 안녕 보내줘", "-"}, {"카톡 열어줘", "-"}, {"카톡으로 엄마 대화 요약해서 답장 보내줘", "-"}, {"카톡으로 엄마한테 안녕 보내고 나서 유튜브 틀어줘", "-"}, {"카톡으로 엄마한테 돈 보내줘", "-"}};
        for (String[] x : t) check("'" + x[0] + "'", msg(x[0]).equals(x[1]), msg(x[0]));
        ok47("나", CoachKakao.self("나") && CoachKakao.self("나와의 채팅") && !CoachKakao.self("나영") && !CoachKakao.self("엄마"));
        org.json.JSONArray f = talk("친구@60,90,300,180", "홍가상@60,300,800,370*", "생일인 친구 1@60,470,800,540*", "이순신@60,640,800,710*", "d:친구 탭@0,2180,270,2320", "d:채팅 탭@270,2180,540,2320");
        ok47("채팅 목록에서는 내 프로필을 찾지 않음", CoachKakao.friends(f, 2340) && !CoachKakao.friends(talk("채팅@60,90,300,180", "가상가족방@60,300,800,370*", "d:친구 탭@0,2180,270,2320"), 2340));
        ok47("친구 탭·내 프로필", CoachKakao.friendsTab(f, 1080, 2340) == 4 && CoachKakao.myRow(f, 2340) == 1 && CoachKakao.toSelf(f) == -1 && CoachKakao.toSelf(talk("나와의 채팅@60,1900,800,1970")) == 0);
        f = talk("민수@120,80,880,190!", "김민수 팀장@60,300,800,370*", "박민수@60,470,800,540*", "민수야 내일 회의 자료 준비됐는지 알려줘@60,640,800,710*", "'민수' 검색 결과@60,800,800,870*");
        ok47("비슷한 이름", CoachKakao.like(f, "민수", 2340).toString().equals("[김민수 팀장, 박민수]") && CoachKakao.pick("김민수 팀장", CoachKakao.like(f, "민수", 2340)) == 0 && CoachKakao.pick("2번", CoachKakao.like(f, "민수", 2340)) == 1 && CoachKakao.pick("박민수한테", CoachKakao.like(f, "민수", 2340)) == 1
                && CoachKakao.pick("민수", CoachKakao.like(f, "민수", 2340)) == -1 && CoachKakao.pick("유튜브 열어줘", CoachKakao.like(f, "민수", 2340)) == -1);
        ok47("프로필의 1:1 채팅", CoachKakao.profileChat(talk("박민수@300,1500,780,1600", "1:1 채팅@60,1900,800,1970*"), "박민수") == 1 && CoachKakao.profileChat(talk("이순신@300,1500,780,1600", "1:1 채팅@60,1900,800,1970*"), "박민수") == -1);
        ok47("재난문자", CoachKakao.alert("com.google.android.cellbroadcastreceiver", "") && CoachKakao.alert("x", "재난문자") && !CoachKakao.alert("com.kakao.talk", "카카오톡") && !CoachKakao.alert("com.samsung.android.messaging", "메시지"));
        for (String s : new String[]{"골목 안채 안내해 줘 봐", "송도갈비 문정역점 안내해줘", "가온식탁 안내해 줘"}) {
            CoachRoute.Nav n = CoachRoute.parse(s);
            ok47("'" + s + "' 는 그런 곳이 있으면 길안내", n != null && n.maybe && n.go);
        }
        for (String s : new String[]{"사용법 안내해줘", "설정 안내해줘", "하는 방법 안내해줘", "주문 화면으로 안내해줘", "천천히 안내해줘", "안내해줘", "환불 규정 안내해줘"}) ok47("'" + s + "' 는 길안내 아님", CoachRoute.parse(s) == null);
        ok47("분명한 말은 그대로", !CoachRoute.parse("강남역 길안내해줘").maybe && !CoachRoute.parse("강남역까지 안내해줘").maybe);
        ok47("그 이름의 곳인지", CoachRoute.sure("골목 안채", spot("골목안채", "경기 가상시")) && !CoachRoute.sure("골목 안채", spot("골목식당", "")) && CoachRoute.sure("송도갈비 문정역점", spot("송도갈비 문정역점", "")) && !CoachRoute.sure("신나는 음악", spot("음악학원", "")));
        ok47("보이는 글에서 찾기", CoachRead.here("현재 화면에서 다른 계정이 권한 주문하면 찾아 줘") && CoachRead.here("이 목록에서 가장 최근 문서 찾아줘") && !CoachRead.here("현재 화면에서 설정 버튼 찾아줘") && !CoachRead.here("유튜브에서 뉴스 찾아줘") && !CoachRead.here("현재 화면에서 광고 찾아서 삭제해 줘"));
        String cutSay = "현재 '공유됨' 탭에 표시된 공유 항목은 다음과 같아요. " + "가상 문서 이름이 길게 이어집니다, ".repeat(6) + "총 7개 파일/폴더가 공유되어 있습니다. 이 중 다른 계정이";
        ok47("끊긴 답", CoachRead.clipped(cutSay) && CoachRead.whole(cutSay).endsWith("있습니다.") && !CoachRead.clipped("다 했어요") && !CoachRead.clipped(CoachRead.whole(cutSay)));
        ok47("AI 가 답 못 할 때", CoachKakao.noModel("no_model_warming").contains("켜는 중") && !CoachPolicy.stuck(CoachKakao.noModel("no_model_private")) && !CoachPolicy.stuck(CoachKakao.noModel("no_model_warming")));
    }

    /** '목적지/출발지/탈것/안내까지/근처/가리킴' */
    private static String nav(String text) {
        CoachRoute.Nav n = CoachRoute.parse(text);
        return show(n);
    }

    private static String show(CoachRoute.Nav n) {
        return n == null ? "-" : n.dest + (n.from.isEmpty() ? "" : "<" + n.from) + (n.by.equals("car") ? "" : "/" + n.by) + (n.go ? "" : "/길만") + (n.near ? "/근처" : "") + (n.point.isEmpty() ? "" : "/" + n.point);
    }

    private static org.json.JSONObject json(String s) {
        try {
            return new org.json.JSONObject(s);
        } catch (org.json.JSONException e) {
            throw new RuntimeException(e);
        }
    }

    private static CoachRoute.Place spot(String name, String addr) {
        CoachRoute.Place p = new CoachRoute.Place();
        p.name = name;
        p.address = addr;
        p.lat = 37.497942;
        p.lng = 127.027621;
        return p;
    }

    private static void v148() {
        System.out.println("1.48 카카오맵 길안내");
        String[][] t = {{"강남역 길안내해줘", "강남역"}, {"강남역까지 길 안내해 줘", "강남역"}, {"강남역으로 길안내 부탁해", "강남역"}, {"자비스야 강남역 가는 길 안내해줘", "강남역"},
                {"카카오맵으로 강남역 길안내해줘", "강남역"}, {"카카오맵 열어서 강남역까지 안내해줘", "강남역"}, {"강남역 카카오맵으로 안내해줘", "강남역"}, {"카카오지도로 서울숲 안내해줘", "서울숲"},
                {"집으로 길안내해줘", "집"}, {"집까지 안내해줘", "집"}, {"집에 가는 길 안내해줘", "집"}, {"우리 집으로 안내해줘", "우리 집"}, {"회사까지 내비 켜줘", "회사"}, {"내비 켜줘 잠실역", "잠실역"},
                {"을지로 길안내해줘", "을지로"}, {"을지로로 길안내해줘", "을지로"}, {"구로 길안내해줘", "구로"}, {"종로까지 길안내", "종로"}, {"롯데타워로 길안내해줘", "롯데타워"}, {"정의로8길 9 길안내해줘", "정의로8길 9"},
                {"강남역 버스로 길안내해줘", "강남역/publictransit"}, {"지하철로 강남역 가는 길 알려줘", "강남역/publictransit/길만"}, {"서울숲까지 걸어서 길안내해줘", "서울숲/foot"}, {"강남역 길안내해줘 버스로", "강남역/publictransit"},
                {"버스터미널로 길안내해줘", "버스터미널"}, {"동서울버스터미널 길찾기", "동서울버스터미널/길만"}, {"강남역에서 잠실역까지 길안내해줘", "잠실역<강남역"}, {"여기서 집까지 길안내해줘", "집"},
                {"지금 있는 곳에서 회사까지 길안내해줘", "회사"}, {"회사에서 집까지 가는 길 알려줘", "집<회사/길만"}, {"길안내해줘 강남역까지", "강남역"}, {"길안내해줘", ""}, {"길 안내 시작해줘", ""},
                {"근처 주유소 길안내해줘", "주유소/근처"}, {"제일 가까운 편의점으로 안내해줘", "편의점/근처"}, {"서울역 근처 주차장 길안내해줘", "서울역 주차장/근처"}, {"주차장까지 안내해줘", "주차장/근처"},
                {"거기로 길안내해줘", "/there"}, {"예약한 식당으로 길안내해줘", "/there"}, {"예약한 데까지 안내해줘", "/there"}, {"여기로 길안내해줘", "/here"}, {"이 가게까지 길안내해줘", "/here"}, {"화면에 있는 주소로 길안내해줘", "/here"},
                {"송도갈비 문정역점 길안내해줘", "송도갈비 문정역점"}, {"인천공항 제2터미널까지 길안내해줘", "인천공항 제2터미널"}, {"나 지금 강남역 가야 되는데 길안내 좀 해줘", "강남역"}, {"강남역 어떻게 가", "강남역/길만"}, {"강남역까지 어떻게 가", "강남역/길만"},
                // 길안내가 아닌 말 → 있던 길로
                {"설정 안내해줘", "-"}, {"내비 켜줘", "-"}, {"이 문제는 어떻게 가야 해", "-"}, {"네이버지도로 강남역 길안내해줘", "-"}, {"티맵으로 강남역 안내해줘", "-"}, {"엄마한테 강남역 길안내 보내줘", "-"}, {"길안내 꺼줘", "-"},
                {"길안내 그만해", "-"}, {"강남역 길안내하고 음악 틀어줘", "-"}, {"송도갈비 내일 6시 예약하고 길안내해줘", "-"}, {"강남역까지 얼마나 걸려", "-"}, {"안내문 읽어줘", "-"}, {"카카오맵 열어줘", "-"}, {"카톡 열어줘", "-"},
                {"유튜브에서 길찾기 영상 틀어줘", "-"}, {"문정동 송도갈비 내일 6명 예약해줘", "-"}, {"취소해줘", "-"}, {"내 파일에서 중복된 거 지워줘", "-"}, {"최근 편지 요약해줘", "-"}, {"주문 화면으로 안내해줘", "-"}};
        for (String[] x : t) check("'" + x[0] + "'", nav(x[0]).equals(x[1]), nav(x[0]) + " ← " + x[1]);

        CoachRoute.Nav p = CoachRoute.parse("강남역 길안내해줘");
        String[][] f = {{"버스로", "강남역/publictransit"}, {"버스로 바꿔줘", "강남역/publictransit"}, {"걸어서 갈래", "강남역/foot"}, {"아니 역삼역", "역삼역"}, {"강남역 말고 역삼역으로", "역삼역"}, {"아니 우리 집으로", "우리 집"}, {"유튜브 열어줘", "-"}, {"고마워", "-"}, {"지금 몇 시야", "-"}, {"역삼역", "-"}};
        for (String[] x : f) check("이어서 '" + x[0] + "'", show(CoachRoute.follow(x[0], p)).equals(x[1]), show(CoachRoute.follow(x[0], p)));
        p = CoachRoute.parse("길안내해줘");
        f = new String[][]{{"강남역", "강남역"}, {"강남역이요", "강남역"}, {"강남역으로 가자", "강남역"}, {"집으로 해줘", "집"}, {"응", "-"}, {"유튜브 열어줘", "-"}, {"카톡으로 엄마한테 보내줘", "-"}};
        for (String[] x : f) check("'어디로요?'에 '" + x[0] + "'", show(CoachRoute.follow(x[0], p)).equals(x[1]), show(CoachRoute.follow(x[0], p)));
        p = CoachRoute.parse("스타벅스 길안내해줘");
        p.brand = "스타벅스";
        p.open = true;
        check("지점 이어 말하기", show(CoachRoute.follow("문정점으로", p)).equals("스타벅스 문정점") && show(CoachRoute.follow("아니 강남역", p)).equals("강남역") && show(CoachRoute.follow("아니 문정점", p)).equals("스타벅스 문정점") && show(CoachRoute.follow("스타벅스 문정점", p)).equals("스타벅스 문정점") && show(CoachRoute.follow("강남역 쪽", p)).equals("스타벅스 강남역"), show(CoachRoute.follow("강남역 쪽", p)));
        p.asked.add(spot("스타벅스 문정점", "서울 송파구 법원로 1"));
        p.asked.add(spot("스타벅스 장지점", "서울 송파구 충민로 2"));
        ok47("여러 곳에서 고르기", CoachRoute.follow("2번", p).to == p.asked.get(1) && CoachRoute.follow("첫 번째로 가자", p).to == p.asked.get(0) && CoachRoute.follow("장지점으로", p).to == p.asked.get(1) && CoachRoute.pick("9번", p.asked) == -1);

        ok47("찾은 곳이 맞는지", CoachRoute.fits("강남역", spot("강남역 2호선", "")) && CoachRoute.fits("인천공항", spot("인천국제공항 제1여객터미널", "")) && CoachRoute.fits("서울대병원", spot("서울대학교병원", "")) && CoachRoute.fits("집", spot("우리 집", ""))
                && CoachRoute.fits("정의로8길 9", spot("가상빌딩", "서울 송파구 정의로8길 9")) && !CoachRoute.fits("가온식탁", spot("무지개주유소", "서울 강남구 가상로 3")));
        ok47("지점이 여럿인 가게", CoachRoute.chain("스타벅스", spot("스타벅스 부산서면점", "")) && !CoachRoute.chain("스타벅스 문정점", spot("스타벅스 문정점", "")) && !CoachRoute.chain("강남역", spot("강남역 2호선", "")) && !CoachRoute.chain("코엑스", spot("코엑스", "")));
        String look = CoachRoute.lookup("강남역 1번 출구", "");
        ok47("자비스에 묻는 주소만 허용", CoachPc.apiAllowed("GET", look) && CoachPc.apiAllowed("GET", CoachRoute.lookup("집", "서울역")) && !CoachPc.apiAllowed("POST", look) && !CoachPc.apiAllowed("GET", look + "&x=1") && !CoachPc.apiAllowed("GET", "/api/route/lookup")
                && !CoachPc.apiAllowed("GET", "/api/map/config") && CoachPc.apiAllowed("GET", CoachRoute.lookup("a&origin=b/c", "")));
        CoachRoute.Nav n = CoachRoute.parse("강남역 버스로 길안내해줘");
        n.to = CoachRoute.place(json("{\"name\":\"강남역\",\"lat\":37.497942,\"lng\":127.027621}"));
        check("카카오맵 주소", CoachRoute.url(n).equals("kakaomap://route?ep=37.497942,127.027621&by=publictransit"), CoachRoute.url(n));
        n.start = n.to;
        n.by = "car";
        check("출발지까지", CoachRoute.url(n).equals("kakaomap://route?sp=37.497942,127.027621&ep=37.497942,127.027621&by=car") && CoachRoute.place(json("{\"name\":\"x\",\"lat\":0,\"lng\":0}")) == null, CoachRoute.url(n));
        java.util.List<CoachStep.Cell> c = cs("내 위치@40,100,900,180*", "강남역@40,190,900,270*", "자동차@40,300,200,380*", "안내시작@700,2000,1040,2120*");
        ok47("안내 시작 단추", CoachRoute.startAt(c) == 3 && CoachRoute.noFrom(c) == -1 && CoachRoute.startAt(cs("안내 종료@1,1,90,90*", "안내시작@1,100,90,190")) == -1 && CoachRoute.noFrom(cs("출발지 입력@1,1,90,90*")) == 0 && CoachRoute.mine(cs("내 위치@1,1,90,90*")) == 0);
        ok47("안내 중인 화면", CoachRoute.driving(cs("300m 앞 우회전@1,1,90,90", "안내 종료@1,100,90,190*")) && !CoachRoute.driving(c) && !CoachRoute.driving(cs("도착 예정 25분@1,1,90,90")));
        ok47("화면의 주소 하나", CoachRoute.address(cs("가온식탁@1,1,90,90", "서울 송파구 정의로8길 9 1층@1,100,90,190", "정의로8길 9@1,200,90,290")).equals("서울 송파구 정의로8길 9") && CoachRoute.address(cs("서울 송파구 정의로8길 9@1,100,90,190", "서울 강남구 테헤란로 411@1,200,90,290")).isEmpty()
                && CoachRoute.address(cs("도보로 5분@1,1,90,90")).isEmpty());
        ok47("말끝", CoachRoute.to("강남역").equals("강남역으로") && CoachRoute.to("을지로").equals("을지로로") && CoachRoute.to("서울").equals("서울로"));
    }

    private static CoachBook.Req naver(String date, int people) {
        CoachBook.Req r = req("가온식탁", date, "18:00", people);
        r.kind = "map";
        r.mem.shop = r.mem.reserve = true;
        return r;
    }

    private static String say47(CoachStep.Move m) {
        return m == null ? "없음" : m.kind + " " + m.why;
    }

    private static void v146() {
        System.out.println("1.46 날짜·시간·인원을 여러 말로, 말끝, 검색 막대의 닫기");
        java.time.LocalDate today = java.time.LocalDate.of(2026, 12, 23);
        String[] rows = {
                "송도갈비;문정;2026-12-25;19:00;3|문정 송도갈비 내일모레 7시 3명예약",
                "송도갈비;문정;2026-12-25;19:00;3|문정 송도갈비 내일 모레 7시 3명 예약",
                "송도갈비 문정점;;2026-12-25;19:00;3|송도갈비 문정점 낼모레 저녁 7시 세명 예약해줘",
                "송도갈비 문정점;;2026-12-24;19:00;3|송도갈비 문정점 낼 7시 3명 예약",
                "송도갈비 문정점;;2026-12-25;19:00;3|송도갈비 문정점 이틀 뒤 7시 3명 예약해줘",
                "송도갈비 문정점;;2026-12-26;19:00;3|송도갈비 문정점 사흘 후에 7시 3명 예약해줘",
                "송도갈비 문정점;;;19:00;3|송도갈비 문정점 이번 주말 7시 3명 예약",
                "송도갈비 문정점;;2026-12-25;19:00;3|송도갈비 문정점 25일 금요일 7시 3명 예약해줘",
                "송도갈비 문정점;;2026-12-30;19:00;3|송도갈비 문정점 일주일 뒤 7시 3명 예약",
                "송도갈비 문정점;;2026-12-24;19:30;3|송도갈비 문정점 내일 저녁 일곱 시 반 세 사람 예약해줘",
                "송도갈비 문정점;;2026-12-24;18:30;12|송도갈비 문정점 내일 저녁 여섯시 삼십분에 열두 명 예약해줘",
                "송도갈비 문정점;;2026-12-24;19:00;3|송도갈비 문정점 내일 7시쯤 3명이서 예약해 줄 수 있어?",
                "송도갈비 문정점;;2026-12-24;19:00;3|문정 송도갈비 내일 7시 3명|송도갈비 문정점이야",
                "송도갈비 문정점;;2026-12-24;19:00;3|문정 송도갈비 내일 7시 3명|문정점이요",
                "송도갈비;문정;2026-12-25;19:00;3|문정 송도갈비 내일 7시 3명|아니 내일 말고 모레",
                "송도갈비;문정;2026-12-24;19:00;3|문정 송도갈비 호랑 내일 7시 3명|송도갈비 문정",
                "송도갈비;문정;2026-12-24;19:00;5|문정 송도갈비 내일 7시 3명|다섯 명이야",
                "열두달식당;;2026-12-24;19:00;2|내일 7시 2명 열두달식당 예약",
                "두시반카페;;2026-12-24;19:00;2|내일 7시 2명 두시반카페 예약",
                "밤이야;;2026-12-24;19:00;2|밤이야 내일 7시 2명 예약",
                "요리하는남자;;2026-12-24;19:00;2|요리하는남자 내일 7시 2명 예약",
                "골목식당;을지로;2026-12-24;19:00;2|을지로 골목식당 내일 7시 2명 예약"};
        for (String row : rows) {
            String[] p = row.split("\\|");
            CoachBook.Req r = CoachBook.parse(p[1], null, today);
            for (int i = 2; i < p.length; i++) CoachBook.follow(p[i], r, today);
            String got = r.place + ";" + r.area + ";" + r.date + ";" + r.time + ";" + r.people;
            check("'" + row.substring(row.indexOf('|') + 1) + "'", got.equals(p[0]), got);
        }
        CoachBook.Req s = req("송도갈비 호랑", "2026-12-25", "19:00", 3);
        check("안 나오면 뒤에 잘못 붙은 말을 뺌", CoachBook.slim(s).equals("송도갈비"), CoachBook.slim(s));
        s.now = "";
        s.place = "우래옥 냉면";
        String a = CoachBook.slim(s);
        s.place = "송도갈비 문정역점";
        check("음식·지점 이름은 빼지 않음", a.isEmpty() && CoachBook.slim(s).isEmpty(), a);
        java.util.List<CoachStep.Cell> bar = cs("뒤로@30,250,110,330*", "문정 송도갈비@130,250,800,330*", "AI 에이전트로 검색@900,250,1000,330*", "닫기@1040,250,1120,330*", "지도@0,340,1240,1700", "광고 안내@20,1600,120,1640*");
        check("검색 막대의 닫기는 광고 닫기가 아님", CoachStep.popup(bar, 1248, 1972, false) == null, "");
        check("가운데 광고 창의 닫기는 그대로 닫음", CoachStep.popup(cs("이벤트 안내@200,600,1000,700", "닫기@300,1300,900,1380*"), 1248, 1972, false) != null, "");
    }

    /** 1.45 (영상·기록 2026-12-23 23:16~23:20) */
    private static void v145() {
        System.out.println("1.45 펼친 폰의 좁은 예약 창, 사진으로 고른 시간, 말 알아듣기");
        java.time.LocalDate today = java.time.LocalDate.of(2026, 12, 23);
        java.util.List<String> l = new java.util.ArrayList<>();
        java.time.LocalDate d = java.time.LocalDate.of(2026, 11, 29);
        for (int i = 0; i < 42; i++, d = d.plusDays(1)) { // 화면 너비 1240, 창은 300~940
            int x = 336 + i % 7 * 84, y = 300 + i / 7 * 100;
            l.add(d.getDayOfMonth() + "@" + x + "," + y + "," + (x + 72) + "," + (y + 80) + "*");
        }
        for (int k = 2; k <= 9; k++) l.add(k + "명@" + (324 + (k - 2) * 73) + ",970," + (390 + (k - 2) * 73) + ",1036*");
        java.util.List<String> late = new java.util.ArrayList<>(l), early = new java.util.ArrayList<>(l);
        String[] t = {"오후 2:00", "오후 2:30", "오후 3:30", "오후 4:00", "오후 4:30", "오후 5:00", "오후 5:30", "오후 6:00"};
        for (int k = 0; k < t.length; k++) late.add(t[k] + "@" + (324 + k * 118) + ",1160," + (432 + k * 118) + ",1240*");
        for (int k = 0; k < 5; k++) early.add(t[k + 3] + "@" + (324 + k * 118) + ",1160," + (432 + k * 118) + ",1240*");
        CoachBook.Req r = req("문정송도갈비", "2026-12-24", "18:00", 2);
        r.kind = "catch";
        r.mem.people = r.mem.date = r.mem.sheet = true;
        CoachStep.Move m = CoachStep.next(r, cs(late.toArray(new String[0])), 1240, 930, r.mem, today);
        check("창 밖 회색에 있는 6시는 누르지 않고 줄을 넘김", m != null && m.kind.equals(CoachStep.SWIPE), (m == null ? "없음" : m.kind + " " + m.why));
        check("미는 자리는 창 안", m != null && m.from > 300 && m.from < 940 && m.to > 300 && m.to < m.from, m == null ? "" : m.from + "→" + m.to);
        m = CoachStep.next(r, cs(early.toArray(new String[0])), 1240, 930, r.mem, today);
        check("창 안에 보이면 누름", m != null && m.kind.equals(CoachStep.CHOOSE) && m.why.contains("오후 6시"), (m == null ? "없음" : m.kind + " " + m.why));
        r = req("문정송도갈비", "2026-12-24", "18:00", 2);
        r.kind = "catch";
        r.mem.people = r.mem.date = r.mem.sheet = true;
        for (int k = 0; k < 12 && (m = CoachStep.next(r, cs(late.toArray(new String[0])), 1240, 930, r.mem, today)) != null && !m.kind.equals(CoachStep.END); k++) { }
        check("줄이 안 넘어가도 '자리가 없어요'라고 하지 않음", m == null, (m == null ? "없음" : m.kind + " " + m.why));
        check("시간표만 안 읽히는 창", CoachStep.timeless(cs(l.toArray(new String[0]))) && !CoachStep.timeless(cs(late.toArray(new String[0]))), "");
        r = req("문정송도갈비", "2026-12-24", "18:00", 2);
        r.kind = "catch";
        r.mem.unread = true;
        m = CoachStep.next(r, cs(l.toArray(new String[0])), 1240, 930, r.mem, today);
        check("시간표가 안 읽히면 더 기다리지 않음", m == null || !m.kind.equals(CoachStep.WAIT), (m == null ? "없음" : m.kind + " " + m.why));

        String[] form = {"닫기@900,20,940,60*", "문정송도갈비@400,20,700,60", "06@350,80,380,110", "59@390,80,420,110", "예약 정보@320,150,420,180", "내일 (목) · 오후 6시 · 2명@320,200,700,230", "다른 사람이 방문해요@420,250,640,290*",
                "방문 목적 *복수 선택 가능@320,330,900,360", "매장 유의사항@320,500,480,530", "[필수] 확인해주세요.@320,540,900,570", "@320,590,345,615*#", "[필수] 베이비체어 필요하실 때에는 요청사항에 기재 부탁드립니다.@355,590,900,630", "예약하기@324,860,936,915*"};
        r = req("문정송도갈비", "2026-12-24", "18:00", 2);
        r.kind = "catch";
        r.mem.people = r.mem.date = r.mem.sheet = true; // 시간은 사진을 보고 눌러 적히지 않았다
        m = CoachStep.next(r, cs(form), 1240, 930, r.mem, today);
        check("사진으로 6시를 고른 뒤의 신청서도 알아봄", m != null && r.mem.form && m.kind.equals(CoachStep.TICK), (m == null ? "없음" : m.kind + " " + m.why));
        r = req("문정송도갈비", "2026-12-24", "18:30", 2);
        r.kind = "catch";
        r.mem.people = r.mem.date = r.mem.sheet = true;
        m = CoachStep.next(r, cs(form), 1240, 930, r.mem, today);
        check("그 신청서의 시간이 다르면 멈춤", m != null && m.kind.equals(CoachStep.END), (m == null ? "없음" : m.kind + " " + m.why));

        CoachBook.Req b = say("봉피양 검색해 가지고 지점 중에 내일 6시 2명 예약해줘");
        check("'봉피양 … 가지고 지점'의 가게 이름은 봉피양", b != null && b.place.equals("봉피양"), b == null ? "null" : b.place);
        b = say("송도갈비 문정역점 내일 6시 두 명 예약해 줘");
        check("지점 이름은 그대로", b != null && b.place.equals("송도갈비 문정역점"), b == null ? "null" : b.place);
        check("'알겠어'는 대답", CoachPolicy.ack("알겠어") && CoachPolicy.ack("응 알겠어") && CoachPolicy.ack("오케이") && !CoachPolicy.ack("알겠어 메일 닫아줘") && !CoachPolicy.ack("응"), "");
        check("섞인 중국어를 우리말로", CoachPolicy.korean("전수조사 1개 진행 중等内容이 담겨 있습니다.").equals("전수조사 1개 진행 중 등의 내용이 담겨 있습니다.") && CoachPolicy.korean("그대로").equals("그대로"), CoachPolicy.korean("전수조사 1개 진행 중等内容이 담겨 있습니다."));
        check("'가장 중요한 거 찾아 줘'는 읽고 답할 말", CoachRead.wants("아웃룩 메일 열어 가지고 최근에 온 메일 중에 가장 중요한 거 찾아 줘") && !CoachRead.wants("중요한 메일 찾아서 삭제해 줘") && !CoachRead.wants("근처 약국 찾아 줘"), "");
    }

    private static void v144() {
        System.out.println("1.44 추천해서 예약, 안 읽히는 예약 창, 예약 신청 창, 화면 읽고 답하기");
        java.time.LocalDate today = java.time.LocalDate.of(2026, 12, 23);
        // 말 알아듣기
        CoachBook.Req r = say("고짓집이든 고기집이든 너가 추천해서 내일 6시 4명 예약해줘");
        check("'고짓집이든 고기집이든 너가 추천해서'", r != null && r.reco && r.place.isEmpty() && r.people == 4 && r.time.equals("18:00") && CoachBook.missing(r).startsWith("지역"), r == null ? "null" : r.place + "|" + r.food + "|" + r.reco);
        r = say("문정역 고짓집 너가 추천해서 내일 6시 4명 예약해줘");
        check("잘못 들린 '고짓집'은 고깃집", r != null && r.food.equals("고깃집") && r.area.equals("문정역") && r.place.isEmpty() && CoachFind.wanted(r), r == null ? "null" : r.area + "|" + r.food);
        r = say("내일 6시 2명 잘하는 소고기집 예약해줘");
        check("'소고기집'은 가게 이름이 아니라 음식", r.place.isEmpty() && r.food.startsWith("소고기"), r.place + "|" + r.food);
        r = say("송도갈비 문정점 내일 6시 4명 예약해줘");
        check("가게를 말하면 추천하지 않음", !r.reco && r.place.contains("송도갈비") && !CoachFind.wanted(r), r.place);
        String[] two = CoachCancel.split("예약 취소하고 문정역 고깃집 내일 6시 4명 예약해줘");
        check("'취소하고 … 예약해줘'는 두 가지 일", two != null && two[0].contains("취소") && two[1].startsWith("문정역"), two == null ? "null" : two[0] + "|" + two[1]);
        check("취소 하나면 나누지 않음", CoachCancel.split("내일 예약 취소해줘") == null, "");
        CoachBook.Req old = req("백마김씨네 도곡점", "2026-12-24", "18:00", 2), x = say("다른 데로 너가 알아서 예약해줘");
        if (x == null) x = new CoachBook.Req();
        String did = CoachBook.carry(x, old, "다른 데로 너가 알아서 예약해줘", today, true);
        check("앞의 날짜·시간·인원·동네를 이어 씀", x.date.equals("2026-12-24") && x.time.equals("18:00") && x.people == 2 && x.area.equals("도곡"), x.area + " " + did);

        // 실제 목록 읽기
        java.util.List<CoachFind.Shop> a = CoachFind.read(real(CoachScreens.CT_ROWS1), 750, today.plusDays(1), today), b = CoachFind.read(real(CoachScreens.CT_ROWS2), 750, today.plusDays(1), today);
        StringBuilder n = new StringBuilder();
        for (CoachFind.Shop s : a) n.append(s.name).append('/').append(s.region).append('/').append(s.rate).append('/').append(s.count).append('/').append(s.max).append(' ');
        check("실제 목록에서 가게·동네·별점", n.toString().contains("문정송도갈비/문정/4.5/275") && n.toString().contains("송도갈비 송파가락점/송파/5.0/1"), n.toString());
        n.setLength(0);
        for (CoachFind.Shop s : b) n.append(s.name).append(' ');
        check("'이런 맛집은 어때요?' 아래의 가게는 세지 않음", !n.toString().contains("가상고기") && !n.toString().contains("지어낸갈비"), n.toString());

        // 고르기
        r = say("문정역 고깃집 내일 6시 4명 너가 추천해서 예약해줘");
        java.util.List<CoachStep.Cell> rows = new java.util.ArrayList<>();
        String[][] f = {{"먼데고기방", "4.9", "(900)", "강남 · 육류,고기요리"}, {"가까운숯불", "4.5", "(200)", "문정 · 육류,고기요리"}, {"만석숯불", "4.9", "(500)", "문정 · 육류,고기요리"}, {"바다가상횟집", "4.9", "(500)", "문정 · 해물,생선요리"}};
        int y = 300;
        for (String[] s : f) {
            rows.addAll(cs(s[0] + "@20," + y + ",220," + (y + 30), s[1] + "@36," + (y + 32) + ",58," + (y + 53), s[2] + "@60," + (y + 32) + ",93," + (y + 53), s[3] + "@105," + (y + 32) + ",300," + (y + 53),
                    "오후 5:30@30," + (y + 80) + ",130," + (y + 110) + "*", "오후 6:00@140," + (y + 80) + ",240," + (y + 110) + "*" + (s[0].startsWith("만석") ? "!" : ""), "오후 6:30@250," + (y + 80) + ",350," + (y + 110) + "*"));
            y += 300;
        }
        java.util.List<CoachFind.Shop> late = new java.util.ArrayList<>(), good = CoachFind.best(r, CoachFind.read(rows, 2300, today.plusDays(1), today), true, late);
        check("가까운 곳이 먼 곳의 높은 별점보다 먼저", !good.isEmpty() && good.get(0).name.equals("가까운숯불"), good.isEmpty() ? "없음" : good.get(0).name);
        boolean fish = false;
        for (CoachFind.Shop s : good) fish |= s.name.contains("횟집") || s.name.startsWith("만석");
        check("다른 음식·그 시간이 찬 곳은 빠짐", !fish && late.size() == 1 && late.get(0).name.startsWith("만석"), good.size() + " " + late.size());

        // 안 읽히는 네이버 예약 창
        java.util.List<CoachStep.Cell> sh = real(SHELL);
        check("뒤의 지도만 읽힘을 알아챔", CoachStep.shell(sh), "");
        check("지도 단추를 닫기(✕)로 보지 않음", CoachStep.popup(sh, 1248, 1972, true) == null, "");
        check("가게 정보가 읽히면 아님", !CoachStep.shell(real(SHELL + ";;예약@700,1500,900,1600*;;길찾기@100,1500,300,1600*")), "");
        check("예약 창이 읽히면 아님", !CoachStep.shell(real(SHELL + ";;인원@40,560,140,600;;2명@120,650,210,740*;;일정@40,800,140,840")), "");
        r = req("송도갈비 문정역점", "2026-12-24", "18:00", 2);
        String w = "";
        for (String s : new String[]{"2명", "12. 24. (목)", "오후 6:00", "6:00", "18:00", "오후 6시", "다음"}) w += CoachStep.eyeWrong(r, s);
        check("부탁하신 날짜·인원·시간은 눌러도 됨", w.isEmpty(), w);
        w = "";
        for (String s : new String[]{"3명", "12. 25. (금)", "오후 6:30", "오전 6:00", "5:30"}) if (CoachStep.eyeWrong(r, s).isEmpty()) w += s + " ";
        check("다른 것은 누르지 않음", w.isEmpty(), w);
        CoachStep.Mem g = new CoachStep.Mem();
        CoachStep.eyeDid(r, g, "다음");
        check("시간을 고르기 전의 '다음'은 신청서로 넘어간 것이 아님", !g.gWent, "");
        for (String s : new String[]{"12. 24. (목)", "2명", "오후 6:00"}) CoachStep.eyeDid(r, g, s);
        check("다 고르면 '다음'을 누르라고", g.gDate && g.gPeople && g.gTime && CoachStep.eyeNeed(r, g).contains("다 골랐으니"), CoachStep.eyeNeed(r, g));
        CoachStep.eyeDid(r, g, "다음");
        check("그 다음은 신청서", g.gWent, "");

        // '예약 신청'이 든 창 (22:29:13)
        java.util.List<CoachStep.Cell> ap = cs("문정 가상식당@60,300,600,360", "예약하기@60,1000,600,1080*", "레스토랑의 확인이 필요한 예약이에요@60,1500,900,1560", "닫기@60,1840,600,1940*", "예약 신청@640,1840,1180,1940*");
        r = req("가상식당", "2026-12-24", "18:00", 2);
        r.kind = "catch";
        r.mem.shop = r.mem.reserve = r.mem.sheet = r.mem.people = r.mem.date = r.mem.time = true;
        CoachStep.Move v = CoachStep.next(r, ap, 1248, 1972, r.mem, today);
        check("'예약 신청' 창에서 기다리지 않고 누름", v != null && v.cell >= 0 && ap.get(v.cell).s().equals("예약 신청"), v == null ? "null" : v.kind + " " + v.why);
        check("그 창의 [닫기]는 누르지 않음", CoachStep.popup(ap, 1248, 1972, true) == null, "");

        // 제 안의 글에 깔렸다고 보던 것 (22:24:49)
        java.util.List<CoachStep.Cell> tile = cs("99+ 메일@60,1500,300,1740*", "메일@110,1680,250,1730*", "쇼핑@360,1500,600,1740*");
        check("단추 안의 제 이름은 덮은 것이 아님", !CoachStep.covered(tile, 0) && !CoachStep.barred(tile, 0), "");
        check("정말 덮은 다른 단추는 그대로 알아챔", CoachStep.covered(cs("예약하기@60,1840,600,1940*", "상담하기@200,1800,900,1950*"), 0) || CoachStep.barred(cs("예약하기@60,1840,600,1940*", "상담하기@200,1800,900,1950*"), 0), "");

        // 화면 읽고 답하기
        w = "";
        for (String s : new String[]{"최근 메일 요약해줘", "현재 화면에서 가장 중요한 메일이 뭐야", "이 중에서 급한 거 알려줘", "이 화면 내용 읽어줘"}) if (!CoachRead.wants(s)) w += s + " / ";
        for (String s : new String[]{"메일 보내줘", "캡처 사진 다 지워", "유튜브에서 뉴스 틀어줘", "내일 6시 예약해줘", "다크 모드 켜줘"}) if (CoachRead.wants(s)) w += s + " / ";
        check("읽어 달라는 말만 읽기로", w.isEmpty(), w);
        check("지금 화면 물음과 어디로 가라는 말", CoachRead.here("이 중에서 가장 중요한 메일이 뭐야") && !CoachRead.here("메일 들어가서 최근 메일 요약해줘"), "");
        java.util.List<String> l = new java.util.ArrayList<>();
        CoachRead.add(l, java.util.Arrays.asList("총무팀 회의실이 바뀌었습니다", "총무팀 회의실이 바뀌었습니다", "연락 010-1234-5678 로", "a.b@example.com 에서 보냄", "12"));
        check("겹친 줄·숫자만은 빼고 번호·주소는 가림", l.size() == 3 && !String.join("", l).contains("1234") && !String.join("", l).contains("example"), l.toString());
        for (int i = 0; i < 200; i++) l.add("긴 목록의 " + i + "번째 줄이에요 — 자리를 채우는 글");
        check("서버 한도(2000자) 안", CoachRead.prompt("요약해줘", "포털", l).length() <= 2000, "" + CoachRead.prompt("요약해줘", "포털", l).length());
        check("메뉴뿐인 화면은 읽지 않음", !CoachRead.worth(java.util.Arrays.asList("쇼핑", "뉴스", "사전", "지도", "가계부", "99+ 메일")), "");
        check("'화면에 없음'은 답이 아님", CoachRead.answer("화면에 없음").isEmpty() && !CoachRead.answer("1. 회의실 변경").isEmpty(), "");

        // 취소 사유: 엉뚱한 까닭이 골라지면(단추가 '다음') 다시
        CoachCancel.Mem m = new CoachCancel.Mem();
        m.ok = m.sure = m.detail = true;
        m.picks = 1;
        m.finals = 1;
        CoachBook.Req q = new CoachBook.Req();
        q.cancel = true;
        q.kind = "catch";
        q.said = "예약 취소해줘";
        java.util.List<CoachStep.Cell> why = cs("취소 사유를 선택해주세요.@60,900,900,970", "단순히 마음이 바뀌었어요.@140,1050,900,1100*", "레스토랑에서 예약을 취소했어요.@140,1150,900,1200*", "뒤로가기@60,1820,500,1920*", "다음@560,1820,1020,1920*");
        CoachCancel.Move z = CoachCancel.next(q, why, 1080, 2300, m, today, 9000);
        check("엉뚱한 사유면 [다음] 대신 다시 고름", z != null && z.cell >= 0 && why.get(z.cell).s().startsWith("단순히"), z == null ? "null" : z.kind + " " + z.why);
    }

    private static void v143() {
        System.out.println("1.43 옆으로 밀기와 뒤로 가기 (찰스님 영상 21:09), 여는 앱, 제안 간격");
        int[] a = CoachStep.inner(1070, 270, 1080, 168), b = CoachStep.inner(5, 400, 1080, 168), c = CoachStep.inner(700, 400, 1080, 168), d = CoachStep.inner(300, 20, 320, 168);
        check("오른쪽 끝에 걸친 칸에서 밀기 시작하지 않음", a[0] == 912 && a[1] == 112, a[0] + ">" + a[1]);
        check("왼쪽 끝에서도", b[0] == 168 && b[1] == 563, b[0] + ">" + b[1]);
        check("가운데서 미는 것은 그대로", c[0] == 700 && c[1] == 400, c[0] + ">" + c[1]);
        check("좁은 창에서도 안쪽에서", d[0] == 240 && d[1] >= 0 && d[1] < d[0], d[0] + ">" + d[1]);
        CoachBook.Req r = req("백마김씨네", "2026-12-24", "18:00", 2);
        r.kind = "catch";
        r.mem.shop = r.mem.reserve = r.mem.sheet = r.mem.people = r.mem.date = true;
        String[] noon = {"오전 11:30", "오후 12:00", "오후 12:30", "오후 1:00", "오후 1:30", "오후 2:00"};
        String got = "";
        for (int i = 0; i < 6; i++) {
            String x = mv(r, pick143(true, noon));
            got += x + " ";
            if (x.startsWith("end") || x.equals("모름")) break;
        }
        check("시간 줄이 안 넘어갔을 뿐이면 '자리가 없음'이라고 하지 않음", got.contains("swipe:") && !got.contains("자리가 화면에 없음") && got.trim().endsWith("모름"), got);
        r = req("백마김씨네", "2026-12-24", "18:00", 2);
        r.kind = "catch";
        r.mem.shop = r.mem.reserve = r.mem.sheet = r.mem.people = r.mem.date = true;
        mv(r, pick143(true, noon));
        got = mv(r, pick143(false, "오후 1:30", "오후 2:00", "오후 5:30", "오후 6:30", "오후 7:00"));
        check("넘겨서 앞뒤 시간을 다 봤는데 없을 때만 없다고 함", got.contains("오후 6시 자리가 화면에 없음"), got);
        int w = 300;
        int[] px = new int[w * 60];
        java.util.Arrays.fill(px, 0xffffffff);
        java.util.List<int[]> l = new java.util.ArrayList<>();
        for (int k = 0; k < 4; k++) l.add(new int[]{10 + k * 70, 5, 60 + k * 70, 55});
        check("골라진 칸이 없으면 모름", CoachBox.filled(px, w, 60, l) == -1, "");
        for (int y = 5; y < 55; y++) for (int x = 150; x < 200; x++) if (Math.hypot(x - 175, y - 30) < 25) px[y * w + x] = 0xffff3d00;
        check("주황색으로 칠해진 셋째 칸", CoachBox.filled(px, w, 60, l) == 2, CoachBox.filled(px, w, 60, l));
        for (int y = 5; y < 55; y++) for (int x = 10; x < 60; x++) px[y * w + x] = 0xffff3d00;
        check("둘이 칠해져 있으면 모름", CoachBox.filled(px, w, 60, l) == -1, "");
        check("'도곡본점' → 도곡, '문정역점' → 문정, '본점'은 지역이 아님", CoachBook.stem("도곡본점").equals("도곡") && CoachBook.stem("문정역점").equals("문정") && !CoachBook.stem("본점").isEmpty(), CoachBook.stem("도곡본점") + "/" + CoachBook.stem("본점"));
        r = req("백마김씨네 도곡본점", "2026-12-24", "18:00", 2);
        check("캐치테이블 검색어", CoachBook.catchWords(r, r.place).get(0).equals("도곡 백마김씨네"), CoachBook.catchWords(r, r.place));
        java.util.List<String[]> apps = new java.util.ArrayList<>();
        for (String x : new String[]{"유튜브", "배달의민족", "메모", "삼성 노트"}) apps.add(new String[]{"pkg." + x, x});
        String[] y = CoachMemo.into("유튜브 열어서 아이유 노래 찾아 줘", apps), n = CoachMemo.into("메모에 우유 사기 적어 줘", apps), e = CoachMemo.into("유튜브 열어 줘", apps);
        check("앱 이름으로 시작하는 부탁은 그 앱부터 엶", y != null && y[0].equals("pkg.유튜브"), y == null ? "없음" : y[0]);
        check("'메모에 …'·'유튜브 열어 줘'는 해당 없음", n == null && e == null, "");
        check("화면 보기 간격: 앱이 바뀌면 3초, 같은 앱 12초, 헛수고가 이어지면 1분까지", CoachIdea.askGap(true, 0) == 3000 && CoachIdea.askGap(false, 0) == 12000 && CoachIdea.askGap(false, 9) == 60000 && CoachIdea.askGap(false, 3) == 24000, CoachIdea.askGap(false, 3));
    }

    private static void v142box() {
        System.out.println("1.42 신청서의 빈 필수 칸 (찰스님 기록 20:32 — 베이비체어 '[필수]'를 건너뛰고 예약하기만 두 번)");
        int w = 600, h = 400;
        int[] px = new int[w * h];
        java.util.Arrays.fill(px, 0xffffffff);
        box(px, w, 40, 30, 50, 0);
        box(px, w, 40, 120, 50, 1);
        box(px, w, 40, 210, 50, 2);
        box(px, w, 40, 300, 50, 3);
        for (int k = 0; k < 12; k++) for (int y = 0; y < 34; y++) for (int x = 0; x < 26; x++) if ((x * 7 + y * 3 + k) % 5 < 2 || y < 3 && k % 2 == 0) px[(38 + y) * w + 120 + k * 34 + x] = 0xff333333; // 글자
        for (int y = 0; y < 50; y++) for (int x = 0; x < 50; x++) if (Math.abs(Math.hypot(x - 25, y - 25) - 22) < 2) px[(120 + y) * w + 400 + x] = 0xff888888; // 둥근 체크 칸
        java.util.List<CoachBox.Seen> l = CoachBox.find(px, w, h, 35, 85);
        String got = "";
        for (CoachBox.Seen z : l) got += z.l + "," + z.t + ":" + z.on + " ";
        check("그림에서 네모 칸(둥근 칸도)만 찾고 켜졌는지 봄 (글자는 아님)", got.trim().equals("40,30:-1 40,120:1 402,122:-1 40,210:-1 40,300:1"), got);
        check("아무것도 안 그려진 자리는 모름", CoachBox.read(px, w, h, 200, 200, 250, 250).on == 0, "");
        CoachBox.Seen big = CoachBox.at(px, w, h, 20, 100, 110, 190, 35, 85);
        check("누를 자리가 그림보다 넓어도 그 안의 네모 칸을 봄", big.on == 1 && big.l == 40 && big.t == 120, big.l + "," + big.t + ":" + big.on);
        java.util.Arrays.fill(px, 0xff15171a); // 어두운 화면
        box(px, w, 40, 30, 50, 0);
        for (int y = 0; y < 50; y++) for (int x = 0; x < 50; x++) if (x > 2 && y > 2 && x < 47 && y < 47) px[(30 + y) * w + 40 + x] = 0xff15171a;
        box(px, w, 40, 120, 50, 1);
        check("어두운 화면에서도", CoachBox.read(px, w, h, 40, 30, 90, 80).on == -1 && CoachBox.read(px, w, h, 40, 120, 90, 170).on == 1, CoachBox.read(px, w, h, 40, 30, 90, 80).on);

        // 뒤에 깔린 가게 화면의 링크가 그 줄에 겹쳐 읽힌다
        String link = "catchtable_official@20,640,300,720*", head = "[필수] 확인해주세요.@40,560,700,610", item = "[필수] 베이비체어 필요하실 때에는 요청사항에 기재 부탁드립니다.@100,650,900,720", go = "예약하기@40,1900,1040,2000*!";
        CoachBook.Req r = req("문정송도갈비", "2026-12-24", "13:00", 4);
        r.mem.time = r.mem.people = r.mem.date = r.mem.sheet = true;
        java.util.List<CoachStep.Cell> c = cs(java.util.Arrays.asList(link, "예약 정보@40,120,400,170", "내일 (목) · 오후 1시 · 4명@40,190,700,240", "매장 유의사항@40,480,400,530", head, "@40,655,90,705*", item, go));
        CoachStep.Move m = CoachStep.next(r, c, 1080, 2300, r.mem, D23);
        check("겹쳐 읽힌 링크가 아니라 제 글로 알고 체크", m != null && m.kind.equals(CoachStep.TICK) && m.why.startsWith("[필수] 베이비체어"), m == null ? "없음" : m.kind + " " + m.why);
        r = req("문정송도갈비", "2026-12-24", "13:00", 4);
        r.mem.time = r.mem.people = r.mem.date = r.mem.sheet = true;
        c = cs(java.util.Arrays.asList(link, "예약 정보@40,120,400,170", "내일 (목) · 오후 1시 · 4명@40,190,700,240", "매장 유의사항@40,480,400,530", head, "@40,655,90,705*", go));
        m = CoachStep.next(r, c, 1080, 2300, r.mem, D23);
        check("글이 안 읽혀도 '[필수]' 제목 아래의 칸이면 체크", m != null && m.kind.equals(CoachStep.TICK) && m.why.contains("[필수] 확인 칸 1"), m == null ? "없음" : m.kind + " " + m.why);

        c = cs(java.util.Arrays.asList("예약 정보@40,120,400,170", "매장 유의사항@40,480,400,530", head, "@40,655,90,705*", item, "가게 소식 보기@20,640,300,720*", go));
        check("뒤 화면의 다른 단추가 칸 위에 겹쳐 읽히면 눈으로 봄", CoachStep.wantEyes(c, 1080, 2300), "");
        CoachBox.Seen on = new CoachBox.Seen();
        on.l = 40;
        on.t = 655;
        on.r = 90;
        on.b = 705;
        on.on = -1;
        r = req("문정송도갈비", "2026-12-24", "13:00", 4);
        r.mem.time = r.mem.people = r.mem.date = r.mem.sheet = true;
        CoachStep.merge(c, null, java.util.Collections.singletonList(on), 1080);
        m = CoachStep.next(r, c, 1080, 2300, r.mem, D23);
        check("눈으로 보인 칸이면 체크", m != null && m.kind.equals(CoachStep.TICK) && m.why.startsWith("[필수] 베이비체어"), m == null ? "없음" : m.kind + " " + m.why);

        // 네모 칸이 아예 안 읽힘 → 그림에서 본 것을 보탠다
        c = cs(java.util.Arrays.asList("예약 정보@40,120,400,170", "매장 유의사항@40,480,400,530", head, item, go));
        check("'[필수]' 글은 있는데 칸이 없으면 눈으로 봄", CoachStep.wantEyes(c, 1080, 2300), "");
        CoachBox.Seen z = new CoachBox.Seen();
        z.l = 40;
        z.t = 655;
        z.r = 90;
        z.b = 705;
        z.on = -1;
        java.util.List<String> refs = new java.util.ArrayList<>(java.util.Arrays.asList("a", "b", "c", "d", "e"));
        int n = CoachStep.merge(c, refs, java.util.Collections.singletonList(z), 1080);
        check("그 줄의 글 바로 앞에 보탬 (나란한 목록도 같이)", n == 1 && c.size() == 6 && c.get(3).eye && c.get(3).box && !c.get(3).on && refs.size() == 6 && refs.get(3) == null && refs.get(4).equals("d") && CoachStep.boxText(c, 3).startsWith("[필수] 베이비체어"), n + " " + c.size());
        check("보탠 뒤에는 더 찍지 않음", !CoachStep.wantEyes(c, 1080, 2300), "");
        z.l = 700;
        z.r = 750;
        z.t = 1300;
        z.b = 1350;
        check("글도 제목도 없는 곳의 네모는 칸이 아님", CoachStep.merge(c, refs, java.util.Collections.singletonList(z), 1080) == 0, "");
        java.util.List<CoachStep.Cell> real = real(CoachScreens.CTR_IN2);
        CoachStep.tidy(real);
        check("칸이 잘 읽히는 신청서에서는 찍지 않음 (느려지지 않게)", !CoachStep.wantEyes(real, 411, 850), "");

        // 눌렀는데 말없이 화면만 옮겨짐
        java.util.List<CoachStep.Cell> low = cs(java.util.Arrays.asList("06@300,60,340,90", "고객 요청사항@40,300,400,350", "모두 동의합니다.@100,900,500,950", "결제 대행 서비스 이용약관 고지@40,1200,700,1250", go));
        java.util.List<CoachStep.Cell> tick = cs(java.util.Arrays.asList("05@300,60,340,90", "고객 요청사항@40,300,400,350", "모두 동의합니다.@100,900,500,950", "결제 대행 서비스 이용약관 고지@40,1200,700,1250", go));
        c = cs(java.util.Arrays.asList("05@300,60,340,90", "매장 유의사항@40,300,400,350", "확인해주세요.@40,380,700,430", "@40,475,90,525*", "베이비체어 필요하실 때에는 요청사항에 기재 부탁드립니다.@100,470,900,530", "고객 요청사항@40,900,400,950", go));
        check("시간만 줄어든 것은 옮겨진 것이 아님 · 다른 부분이 보이면 옮겨진 것", !CoachStep.slid(low, tick) && CoachStep.slid(low, c), "");
        check("멈춘 자리의 이름", CoachStep.place(c, 2300).equals("매장 유의사항"), CoachStep.place(c, 2300));
        r = req("문정송도갈비", "2026-12-24", "13:00", 4);
        r.mem.time = r.mem.people = r.mem.date = r.mem.sheet = r.mem.form = true;
        r.redo = r.mem.slid = true;
        r.mem.had = 0;
        r.mem.slidAt = "매장 유의사항";
        c.get(3).box = c.get(3).eye = true;
        m = CoachStep.next(r, c, 1080, 2300, r.mem, D23);
        check("'[필수]'라고 안 적혀 있어도 화면이 멈춘 자리의 빈 칸이 빠진 것", m != null && m.kind.equals(CoachStep.TICK) && m.why.startsWith("베이비체어"), m == null ? "없음" : m.kind + " " + m.why);
        c.get(3).on = true;
        r.mem.bottom = CoachStep.look(c);
        m = CoachStep.next(r, c, 1080, 2300, r.mem, D23);
        check("끝까지 봐도 빠진 것이 없으면 또 누르지 않고 어디인지 말함", m != null && m.kind.equals(CoachStep.ASK) && m.why.contains("'매장 유의사항' 쪽"), m == null ? "없음" : m.kind + " " + m.why);
        r.ticks.add("베이비체어");
        r.mem.agree.add("[필수] 개인정보 제3자 제공 동의");
        m = CoachStep.next(r, c, 1080, 2300, r.mem, D23);
        check("빠진 칸을 채웠으면 다시 여쭙고 신청", m != null && m.kind.equals(CoachStep.SIGN) && CoachBook.confirmText(r, "예약하기", "").contains("신청이 안 받아져서"), m == null ? "없음" : m.kind + " " + m.why);

        // 기록 20:33:02 의 빈 예약 목록
        c = cs(java.util.Arrays.asList("마이다이닝@40,100,300,150", "나의 예약@40,200,300,250*", "나의 알림@320,200,600,250*", "방문예정@40,300,250,350*", "방문완료@270,300,480,350*", "취소/노쇼@500,300,720,350*", "내 주변 맛집 찾기@300,900,780,980*"));
        check("빈 예약 목록 = 예약이 안 들어감", CoachCancel.empty(c), "");
        c = cs(java.util.Arrays.asList("방문예정@40,300,250,350*", "방문완료@270,300,480,350*", "취소/노쇼@500,300,720,350*", "D-1예약@40,400,300,450", "캘린더 추가@40,500,300,550*", "저녁에 가기 좋은 근처 맛집@40,900,700,950"));
        check("예약이 있는 목록은 빈 목록이 아님", !CoachCancel.empty(c), "");
    }

    static void v141hand() throws Exception {
        System.out.println("1.41 코치의 손짓과 코치의 단추");
        check("말풍선 안의 자리는 가려진 곳", CoachHand.covers(300, 1200, 700, 560, 470, 1660, 28), "");
        check("글이 늘어 조금 커질 만큼도 가려진 곳으로", CoachHand.covers(300, 1200, 700, 560, 470, 1180, 28), "");
        check("떨어진 곳은 아님", !CoachHand.covers(300, 1200, 700, 560, 100, 400, 28), "");
        check("막 떠서 크기를 모르면 가려진 것으로", CoachHand.covers(0, 0, 0, 0, 100, 400, 28), "");
        check("손짓하는 동안 바로 그 자리면 코치의 것", CoachHand.mine(1000, Long.MAX_VALUE, 470, 1660, 471, 1659, 6), "");
        check("다른 자리면 찰스님 손가락", !CoachHand.mine(1000, Long.MAX_VALUE, 470, 1660, 520, 1660, 6), "");
        check("손짓이 끝난 뒤면 찰스님 손가락", !CoachHand.mine(2000, 1900, 470, 1660, 470, 1660, 6), "");
        check("손짓을 한 적이 없으면 찰스님 손가락", !CoachHand.mine(1000, 0, -1, -1, 0, 0, 6), "");
        check("승인 바로 뒤 같은 자리는 두 번 누르신 것", CoachHand.twice(10_250, 10_000) && !CoachHand.twice(10_900, 10_000) && !CoachHand.twice(10_000, 0), "");
        check("카드가 뜨자마자 눌린 승인은 세지 않음", CoachHand.sudden(10_100, 10_000) && !CoachHand.sudden(10_600, 10_000) && !CoachHand.sudden(10_000, 0), "");
    }

    static void v140files() {
        java.util.List<String> all = new java.util.ArrayList<>();
        for (int i = 0; i < 678; i++) all.add("파일_" + i + ".pdf");
        java.util.List<String> del = java.util.Arrays.asList(all.get(466), all.get(467), all.get(300), all.get(12));
        FakeFiles f = new FakeFiles(all);
        f.upDead = f.reopens = true;
        CoachPick.Result r = CoachPick.run(all, del, f);
        check("위로 안 넘어가면 폴더를 다시 열어 맨 위부터 고른다", r.picked.size() == 4 && f.on.equals(new java.util.HashSet<>(del)) && f.tops == 1, r.picked + " " + r.missed + " " + f.tops);
        f = new FakeFiles(all);
        f.upDead = true;
        r = CoachPick.run(all, del, f);
        check("다시 열기도 안 되면 한 번만 해 보고 못 고른 것으로 (지우지 않음)", r.picked.isEmpty() && r.missed.size() == 4 && f.on.isEmpty() && f.tops == 1, r.picked + " " + f.tops);
        f = new FakeFiles(all);
        f.upDead = f.reopens = true;
        r = CoachPick.run(all, java.util.Arrays.asList(all.get(675), all.get(20)), f);
        check("이미 고른 것이 있으면 폴더를 나가지 않는다 (고른 것이 풀리므로)", r.picked.contains(all.get(675)) && f.tops == 0, r.picked + " " + f.tops);
    }

    /** 1.40 기록 19:31 '내일 1시에 내 명 운정갈비' — '예약' 말이 없어 배달앱을 열었다. */
    static void v140book() {
        java.time.LocalDate d = java.time.LocalDate.of(2026, 12, 23);
        for (String x : new String[]{"내일 1시에 네 명 문정갈비", "내일 1시에 내 명 운정갈비", "내일 1시에네 명 문정갈비", "내일 1시에 문정갈비", "저녁 7시 두 명 송도갈비 문정점", "토요일 6시 4명 한결식당", "내일 1시에 내일 1시에네 명 문정갈비"}) {
            CoachBook.Req q = CoachBook.parse(x, null, d);
            check("'예약' 없이도 예약으로: " + x, CoachPc.RESERVE.equals(CoachPc.pcTask(x)), q.date + " " + q.time + " " + q.people + "명 '" + q.place + "'");
        }
        CoachBook.Req q = CoachBook.parse("내일 1시에 내 명 문정갈비", null, d);
        check("'내 명'은 네 명", q.people == 4 && q.time.equals("13:00") && q.date.equals("2026-12-24") && q.place.equals("문정갈비"), q.people + " " + q.time + " " + q.date + " " + q.place);
        q = CoachBook.parse("내일 1시에 내일 1시에네 명 문정갈비", null, d);
        check("끊겨서 두 번 말한 것도 한 예약으로", q.people == 4 && q.time.equals("13:00") && q.place.equals("문정갈비"), q.people + " " + q.time + " '" + q.place + "'");
        q = CoachBook.parse("내일 1시에 문정갈비", CoachBook.parse("내일 1시에 내 명 운정갈비", null, d), d);
        check("가게 이름만 고쳐 말하면 그 이름으로 (인원은 그대로)", q.place.equals("문정갈비") && q.people == 4, q.place + " " + q.people);
        for (String x : new String[]{"내일 1시에 엄마랑 갈비 먹는다고 적어 줘", "내일 1시에 문정갈비 가는 길", "내일 1시에 회의", "내일 1시 알람", "내일 1시에 네 명", "오늘 저녁 뭐 먹지", "유튜브에서 갈비 만드는 법 틀어 줘", "7시에 치킨 시켜 줘", "내일 1시 병원", "문정갈비", "내일 1시에 문정갈비 어때", "내일 7시 가족 회의 우리집"})
            check("예약으로 잘못 읽지 않음: " + x, !CoachPc.RESERVE.equals(CoachPc.pcTask(x)), CoachPc.pcTask(x));
        for (String x : new String[]{"내일 1시에", "내일 1시에네 명", "내일 1시에 내 명", "오후 3시", "12월 25일 저녁 7시 두 명"})
            check("무엇을 할지가 없는 말: " + x, CoachBook.onlyWhen(x, d), "");
        q = CoachBook.parse("내일 1시에 송도갈비 문정점", null, d);
        check("'인원을 알려 주세요'에 '네 명'·'내 명으로' (앞의 '네'를 맞장구로 지우던 것)", CoachBook.CHANGED.equals(CoachBook.follow("네 명", q, d)) && q.people == 4 && q.place.equals("송도갈비 문정점")
                && CoachBook.CHANGED.equals(CoachBook.follow("아니 세 명", q, d)) && q.people == 3 && CoachBook.CHANGED.equals(CoachBook.follow("내 명으로", q, d)) && q.people == 4, q.people + " " + q.place);
        check("맞장구 '네'는 그대로 뗀다", CoachTalk.core("네 그렇게 해 줘").equals(CoachTalk.core("그렇게 해 줘")) && CoachTalk.core("네 문정점이요").equals(CoachTalk.core("문정점이요")), CoachTalk.core("네 그렇게 해 줘"));
        check("'내일 1시에' 뒤의 새 부탁은 붙이지 않음", !CoachBook.joins("내일 1시에", "유튜브 열어 줘", d) && !CoachBook.joins("내일 1시에", "카톡 보내 줘", d), "");
        for (String x : new String[]{"네 명 문정갈비", "문정갈비", "알람 맞춰 줘", "문정갈비 예약해 줘", "네 명", "치과 일정 추가해 줘"}) check("'내일 1시에'에 이어 붙임: " + x, CoachBook.joins("내일 1시에", x, d), "");
        check("'갤러리 열어 가지고'에는 전처럼 무엇이든", CoachBook.joins("갤러리 열어 가지고", "캡처한 사진 지워 줘", d), "");
        for (String x : new String[]{"내일 1시에 문정갈비", "내일 1시에 알람 맞춰 줘", "내일 날씨", "오늘 일정 알려 줘", "유튜브 열어 줘", "내일 1시에 네 명 예약", "내일 문정동"})
            check("할 일이 있는 말: " + x, !CoachBook.onlyWhen(x, d), "");
    }

    /** 1.40 가짜 인식기: 낱말마다 말한 때가 있고, cut 만큼 조용하면 스스로 끝낸다 (폰마다 다른 여러 모양). */
    static final class FakeEar implements CoachTurn.Mic, CoachTurn.Out {
        final String[] words;
        final long[] at; // 낱말을 다 말한 때
        long now, from, heardTill, endAt = -1;
        int cut = 700, lag = 250, next, starts, busyAt = -1;
        boolean on, partials = true, rewrite, deafFinish, noise;
        String got = "", done, note = "", shown = "";
        int fail = -1;
        long doneAt;
        CoachTurn.Session s;

        FakeEar(Object... wa) {
            words = new String[wa.length / 2];
            at = new long[wa.length / 2];
            for (int i = 0; i < words.length; i++) {
                words[i] = (String) wa[i * 2];
                at[i] = (Integer) wa[i * 2 + 1];
            }
        }

        public void start(boolean fresh) {
            starts++;
            if (starts == busyAt) {
                on = false;
                pend = () -> s.error(CoachTurn.BUSY, 8, now);
                return;
            }
            on = true;
            from = now;
            heardTill = now;
            got = "";
        }

        Runnable pend;

        public void finish() {
            if (deafFinish) return;
            final String g = got;
            on = false;
            endAt = now + 300;
            pend2 = () -> s.result(g, now);
        }

        Runnable pend2;

        public void show(String t, boolean more) {
            shown = t;
        }

        public void done(String t, String n) {
            done = t;
            note = n;
            doneAt = now;
        }

        public void fail(int code) {
            fail = code;
            doneAt = now;
        }

        FakeEar run(boolean follow, int pace) {
            s = new CoachTurn.Session(follow, pace, this, this, 0);
            s.begin(0);
            for (now = 0; now < 90_000 && done == null && fail < 0; now += 50) {
                if (pend != null) {
                    Runnable p = pend;
                    pend = null;
                    p.run();
                    continue;
                }
                if (endAt >= 0 && now >= endAt) {
                    endAt = -1;
                    pend2.run();
                    continue;
                }
                boolean talking = false;
                for (long x : at) talking |= now > x - 350 && now <= x;
                s.level(talking || noise ? 7f : -1f, now);
                if (talking) heardTill = now;
                if (on && next < words.length && now >= at[next] + lag) {
                    if (at[next] - 350 >= from - 200) { // 켜져 있을 때 한 말만 듣는다
                        if (rewrite && next > 0 && at[next] - at[next - 1] > 900) got = "";
                        got = (got + " " + words[next]).trim();
                        if (partials) s.partial(got, now);
                    }
                    next++;
                }
                if (on && !noise && now - heardTill >= cut) {
                    on = false;
                    if (got.isEmpty()) s.error(CoachTurn.QUIET, 7, now);
                    else s.result(got, now);
                }
                if (now % 100 == 0) s.tick(now);
            }
            return this;
        }

        long after() {
            return doneAt - at[at.length - 1];
        }
    }

    /** 1.40 찰스님 "말하고있으면 중간에 말을 끊어버려" — 기록 19:31 의 말을 여러 인식기로. */
    static void v140turn() {
        String full = "내일 1시에 네 명 문정갈비 예약해 줘";
        for (String kind : new String[]{"잠깐 조용하면 끝내는 폰", "길게 기다려 주는 폰", "숨 쉬면 앞말을 지우는 폰", "듣는 중 글을 안 주는 폰", "다시 켤 때 바쁜 폰", "멈추라고 해도 답이 없는 폰", "둘레가 시끄러움"}) {
            FakeEar e = new FakeEar("내일", 500, "1시에", 1000, "네 명", 2700, "문정갈비", 4600, "예약해 줘", 5500);
            if (kind.startsWith("길게") || kind.startsWith("숨") || kind.startsWith("멈") || kind.startsWith("둘")) e.cut = 60_000;
            e.rewrite = kind.startsWith("숨");
            e.partials = !kind.startsWith("듣는 중");
            if (kind.startsWith("다시")) e.busyAt = 2;
            e.deafFinish = kind.startsWith("멈");
            e.noise = kind.startsWith("둘");
            e.run(false, CoachTurn.NORMAL);
            check("말을 쉬어 가며 해도 끊지 않고 하나로 — " + kind, full.equals(e.done) || kind.startsWith("다시") && e.done != null && e.done.startsWith("내일 1시에") && e.done.endsWith("예약해 줘"), e.done + " · 다시 켬 " + e.starts);
            check("다 말한 뒤 오래 기다리지 않음 — " + kind, e.after() <= (kind.startsWith("둘") ? 4300 : 2000), e.after() + "ms");
        }
        FakeEar q = new FakeEar("유튜브", 400, "열어", 800, "줘", 1000).run(false, CoachTurn.NORMAL);
        check("'…해 줘'로 끝나면 전처럼 바로 (0.7초에 끝내는 폰)", "유튜브 열어 줘".equals(q.done) && q.after() <= 1000 && q.starts == 1, q.after() + "ms · " + q.starts);
        q = new FakeEar("내일", 500, "1시에", 1000).run(false, CoachTurn.NORMAL);
        check("'내일 1시에'에서는 3초쯤 더 듣는다", "내일 1시에".equals(q.done) && q.after() >= 3000 && q.after() < 4500 && !q.note.isEmpty(), q.after() + "ms · " + q.note);
        q = new FakeEar("네 명", 600).run(true, CoachTurn.NORMAL);
        check("코치가 물은 뒤의 '네 명'은 대답이라 길게 끌지 않음", "네 명".equals(q.done) && q.after() <= 2600, q.after() + "ms");
        q = new FakeEar("응", 400).run(true, CoachTurn.NORMAL);
        check("'응'은 바로", "응".equals(q.done) && q.after() <= 1100, q.after() + "ms");
        q = new FakeEar("송도갈비", 600, "문정점", 3500).run(false, CoachTurn.SLOW);
        check("'길게'로 두면 3초 가까이 쉬어도 이어 듣는다", "송도갈비 문정점".equals(q.done), q.done);
        q = new FakeEar();
        q = new FakeEar("x", 80_000);
        q.cut = 5000;
        q.run(true, CoachTurn.NORMAL);
        check("아무 말이 없으면 전처럼 그만 듣는다", q.done == null && q.fail == 7 && q.doneAt <= 5200, q.fail + " " + q.doneAt);
        q = new FakeEar("x", 80_000);
        q.cut = 100_000;
        q.run(true, CoachTurn.NORMAL);
        check("인식기가 스스로 안 끝나도 말이 없으면 닫는다", q.done == null && q.fail == 0 && q.doneAt <= 7200, q.fail + " " + q.doneAt);
        q = new FakeEar("유튜브", 400, "열어", 800);
        q.cut = 60_000;
        q.s = new CoachTurn.Session(false, 0, q, q, 0);
        q.s.begin(0);
        q.s.partial("내일 1시에", 1000);
        q.now = 1100;
        q.s.stop(1100);
        q.s.result("내일 1시에 네", 1300);
        check("▶ 를 누르면 기다리지 않고 마지막 결과로", "내일 1시에 네".equals(q.done), q.done);
        q.done = null;
        q.s.result("늦은 결과", 1500);
        q.s.tick(9000);
        check("끝난 뒤의 늦은 알림은 버림", q.done == null, q.done);
        for (String x : new String[]{"유튜브 열어 줘", "카톡 와이프 채팅방 요약해 줘", "취소해줘", "내파일 중복 apk삭제", "이거 뭐야?", "내일 날씨 어때", "그만", "응", "2번", "예약해", "다크 모드 켜", "문정역에 있어", "예약할까"})
            check("다 한 말: " + x, CoachTurn.ending(x, false) == 0, "" + CoachTurn.ending(x, false));
        for (String x : new String[]{"내일 1시에", "내일 1시에네 명", "갤러리 열어 가지고", "카톡으로", "엄마한테", "유튜브 열고", "그 다음에", "내일", "문정동에서", "오후 3시", "사진을"})
            check("뒤가 남은 말: " + x, CoachTurn.ending(x, false) == 2, "" + CoachTurn.ending(x, false));
        for (String x : new String[]{"송도갈비 문정점", "문정갈비", "을지로", "물냉면", "내일 회의"})
            check("이름·낱말로 끝: " + x, CoachTurn.ending(x, false) == 1, "" + CoachTurn.ending(x, false));
        check("물은 뒤의 '문정점으로'·'1시'", CoachTurn.ending("문정점으로", true) == 1 && CoachTurn.ending("1시", true) == 1 && CoachTurn.ending("내일 1시에", true) == 2, "");
    }

    static void v139private() throws Exception {
        boolean all = true;
        for (String s : new String[]{"{'package':'com.kakao.talk','nodes':[]}", "{'package':'com.samsung.android.messaging'}", "{'package':'org.telegram.messenger'}", "{'package':'jp.naver.line.android','app_name':'LINE'}",
                "{'package':'com.android.chrome','from_chat':true}", "{'package':'x','kind':'kakao_send'}", "{'package':'x','chat_log':['가']}", "{'text':'카톡에서 홍길동한테 늦는다고 보내 줘'}", "{'goal':'문자 온 거 읽어 줘','package':'com.sec.launcher'}",
                "{'text':'홍길동한테 문자로 곧 간다고 보내 줘'}", "{'text':'메세지 안 읽은 거 다 읽음 처리'}"}) all &= CoachPrivate.carries(js(s));
        check("대화 내용이 실린 부탁을 알아봄 (앱·종류·대화 기록·시킨 말)", all, "");
        all = true;
        for (String s : new String[]{"유튜브에서 위로의 메시지 영상 틀어 줘", "글자 문자 크기 키워 줘", "틱톡에서 영상 보내기 버튼 어디야", "송도갈비 내일 1시 4명 예약해 줘", "내 파일에서 옛 버전 지워 줘", "부산 날씨 알려 줘"}) all &= !CoachPrivate.text(s);
        check("보통 부탁은 대화로 잘못 보지 않음 (하던 대로)", all && !CoachPrivate.carries(js("{'package':'com.google.android.youtube','goal':'뉴스 틀어 줘'}")), "");
        JSONObject b = js("{'from_chat':false,'history':[{'said':'홍길동한테 보내 줘','result':'✅ 보냄: 늦어요','from_chat':true},{'said':'유튜브','result':'✅','from_chat':false}]}");
        CoachPrivate.strip(b, false);
        check("다른 부탁에는 앞서 한 대화 앱 일의 기록이 딸려 나가지 않음", b.getJSONArray("history").length() == 1 && !b.toString().contains("홍길동") && !b.toString().contains("from_chat"), b);
        b = js("{'from_chat':true,'history':[{'said':'홍길동한테 보내 줘','result':'✅','from_chat':true}]}");
        CoachPrivate.strip(b, true);
        check("대화 앱 일에는 앞말이 이어짐", b.getJSONArray("history").length() == 1 && !b.toString().contains("from_chat"), b);
        check("PC 의 약속은 분명한 true 만", CoachPrivate.promised(js("{'mobile_coach':{'chat_no_external_ai':true}}")) && !CoachPrivate.promised(js("{'mobile_coach':{'enabled':true}}")) && !CoachPrivate.promised(js("{'mobile_coach':{'chat_no_external_ai':'true'}}")) && !CoachPrivate.promised(js("{'mobile_coach':{'chat_no_external_ai':false}}")) && !CoachPrivate.promised(null), "");
        all = true;
        for (String s : new String[]{"{'source':'nvidia'}", "{'source':'gemini_vision','external_ai':false}", "{'source':'qwen/qwen4-35b-a3b'}", "{'source':'openrouter:x'}", "{'source':'antigravity'}", "{'external_ai':true}"}) all &= !CoachPrivate.broke(js(s)).isEmpty();
        check("답에 바깥 AI 를 썼다고 적혀 있으면 알아챔", all && CoachPrivate.broke(js("{'source':'claude','external_ai':false}")).isEmpty() && CoachPrivate.broke(js("{'source':'local'}")).isEmpty() && CoachPrivate.broke(null).isEmpty(), "");
        List<CoachPolicy.Tip2> tips = new ArrayList<>();
        CoachPolicy.Tip2 t = new CoachPolicy.Tip2();
        t.pkg = "com.samsung.android.messaging";
        t.label = "메시지";
        t.text = "홍길동 방부터 연다";
        tips.add(t);
        check("대화 앱에서 배운 요령은 다른 부탁에 딸려 나가지 않음", !CoachPolicy.learnedForCommand("위로의 메시지 영상 틀어 줘", tips).toString().contains("홍길동") && CoachPolicy.learnedForCommand("메시지 읽어 줘", tips).toString().contains("홍길동"), "");
    }

    static void v138eye() throws Exception {
        System.out.println("1.38 화면 사진 (비전)");
        JSONArray none = new JSONArray();
        boolean all = true;
        for (String[] x : new String[][]{{"com.kbstar.kbbank", "KB스타뱅킹"}, {"viva.republica.toss", "토스"}, {"com.samsung.android.spay", "삼성 월렛"}, {"com.sktelecom.tauth", "PASS"}, {"com.x8bit.bitwarden", "Bitwarden"},
                {"com.kakao.talk", "카카오톡"}, {"org.telegram.messenger", "텔레그램"}, {"com.samsung.android.messaging", "메시지"}, {"com.google.android.apps.messaging", "메시지"}, {"jp.naver.line.android", "LINE"},
                {"com.sec.android.gallery3d", "갤러리"}, {"com.google.android.apps.photos", "포토"}, {"com.sec.android.app.camera", "카메라"}, {"com.sec.android.app.myfiles", "내 파일"},
                {"com.samsung.android.app.contacts", "연락처"}, {"com.samsung.android.dialer", "전화"}, {"com.google.android.gm", "Gmail"}, {"com.samsung.android.email.provider", "이메일"}, {"com.nhn.android.mail", "네이버 메일"},
                {"com.sec.android.app.shealth", "삼성 헬스"}, {"com.samsung.android.app.notes", "삼성 노트"}, {"com.sec.android.app.launcher", "One UI 홈"}}) if (CoachEye.no(x[0], x[1], false, none).isEmpty()) {
            all = false;
            System.out.println("     찍으면 안 되는데 찍음: " + x[0]);
        }
        check("금융·인증·비밀번호·대화·사진·파일·연락처·메일·건강·메모·홈은 찍지 않음", all, "");
        boolean kr = CoachPolicy.chatRead;
        CoachPolicy.chatRead = true;
        all = true;
        for (String x : new String[]{"com.kakao.talk", "org.telegram.messenger", "com.samsung.android.messaging", "com.google.android.apps.messaging"})
            all &= CoachEye.no(x, "", false, new JSONArray().put(nd("홍길동", 0, 0, 9, 9)).put(nd("010-1234-5678", 0, 9, 9, 18)).put(nd("배송지 알려 줘", 0, 18, 9, 27))).isEmpty();
        check("대화 앱 보기를 켜면 카톡·텔레그램·문자도 찍음 (찰스님 \"메신저는 볼 수 있게 해야 돼\")", all, "");
        check("켜도 인증번호·카드·계좌가 보이는 대화는 사진으로 안 찍고, 다른 대화 앱·금융 앱도 그대로", !CoachEye.no("com.samsung.android.messaging", "메시지", false, new JSONArray().put(nd("[Web발신] 인증번호 [숫자]", 0, 0, 9, 9))).isEmpty()
                && !CoachEye.no("com.kakao.talk", "카카오톡", false, new JSONArray().put(nd("계좌번호 [숫자]", 0, 0, 9, 9))).isEmpty() && !CoachEye.no("jp.naver.line.android", "LINE", false, none).isEmpty()
                && !CoachEye.no("com.kbstar.kbbank", "KB스타뱅킹", false, none).isEmpty(), "");
        CoachPolicy.chatRead = kr;
        all = true;
        for (String[] x : new String[][]{{"com.google.android.youtube", "YouTube"}, {"com.nhn.android.nmap", "네이버 지도"}, {"com.google.android.apps.maps", "지도"}, {"com.sec.android.app.sbrowser", "삼성 인터넷"}, {"com.android.settings", "설정"},
                {"com.coupang.mobile", "쿠팡"}, {"co.catchtable", "캐치테이블"}, {"com.nhn.android.search", "NAVER"}, {"com.example.game", "게임"}}) if (!CoachEye.no(x[0], x[1], false, rows(3, 300, 100)).isEmpty()) {
            all = false;
            System.out.println("     찍어도 되는데 안 찍음: " + x[0] + " " + CoachEye.no(x[0], x[1], false, rows(3, 300, 100)));
        }
        check("지도·유튜브·인터넷·쇼핑 앱은 찍을 수 있음", all, "");
        all = true;
        for (String x : new String[]{"담당 010-1234-5678", "card@example.com", "카드번호", "배송지: 서울시", "결제하기", "인증번호를 입력하세요", "[숫자]", "예약자 정보"}) if (CoachEye.no("com.coupang.mobile", "쿠팡", false, new JSONArray().put(nd(x, 0, 0, 9, 9))).isEmpty()) {
            all = false;
            System.out.println("     개인 화면인데 찍음: " + x);
        }
        check("카드·주소·전화번호·메일·인증번호가 보이는 화면은 찍지 않음 (사진은 가릴 수 없다)", all, "");
        check("비밀번호 칸이 있으면 찍지 않음", !CoachEye.no("com.example.shop", "가게", false, new JSONArray().put(nd("", 0, 0, 9, 9).put("is_password", true))).isEmpty(), "");
        check("가게 전화번호(02)·평범한 글은 괜찮음", CoachEye.no("com.nhn.android.nmap", "네이버 지도", false, new JSONArray().put(nd("02-449-6628", 0, 0, 9, 9)).put(nd("영업 중 11:00~21:30", 0, 9, 9, 18))).isEmpty(), "");

        check("0칸·지도처럼 가운데가 빈 화면은 글이 모자람", CoachEye.few(none, 0, 2340, 2340) && CoachEye.few(rows(3, 100, 90), 0, 2340, 2340)
                && CoachEye.few(new JSONArray(rows(6, 60, 70).toString().replaceAll("]$", "," + rows(6, 1950, 60).toString().substring(1))), 0, 2340, 2340), "");
        check("글이 고루 있는 화면·작은 확인 창은 글자만으로 충분", !CoachEye.few(rows(9, 100, 250), 0, 2340, 2340) && !CoachEye.few(rows(30, 100, 70), 0, 2340, 2340) && !CoachEye.few(rows(3, 1000, 90), 900, 1400, 2340), "");
        check("막혔으면 사진, 글자로 되면 사진 없음", CoachEye.want("못 찾음", false, false, 40, false, "", false).equals("못 찾음") && !CoachEye.want("", true, false, 40, false, "", false).isEmpty() && CoachEye.want("", false, false, 40, true, "다크 모드 켜 줘", false).isEmpty()
                && !CoachEye.want("", false, false, 40, true, "이 그림 설명해 줘", false).isEmpty() && CoachEye.want("", false, false, 40, false, "이 그림 설명해 줘", false).isEmpty(), "");
        check("화면을 묻는 말", CoachEye.asks("지금 화면에 뭐가 보여?") && CoachEye.asks("이 메뉴판 읽어 줘") && !CoachEye.asks("유튜브에서 뉴스 틀어 줘") && !CoachEye.asks("화면 밝기 올려 줘") && !CoachEye.asks("사진 정리해 줘"), "");

        CoachEye.Pic blank = pic(1080, 2340, 250, 60), map = pic(1080, 2340, 210, 60, new int[]{100, 1000, 500, 1100}, new int[]{600, 1500, 900, 1600});
        check("빈 바탕이면 사진을 보내지 않고, 그려진 단추가 있으면 보냄", CoachEye.drawn(blank, none) < CoachEye.DRAWN && CoachEye.drawn(map, none) >= CoachEye.DRAWN, CoachEye.drawn(map, none));
        CoachEye.Pic txt = pic(1080, 2340, 250, 60, new int[]{60, 300, 900, 360}, new int[]{60, 500, 900, 560});
        check("그려진 것이 다 읽힌 글이면 보내지 않음", CoachEye.drawn(txt, new JSONArray().put(nd("가", 60, 300, 900, 360)).put(nd("나", 60, 500, 900, 560))) < CoachEye.DRAWN, "");
        CoachEye.Pic cov = pic(1080, 2340, 250, 0, new int[]{0, 0, 1080, 90}, new int[]{0, 1500, 1080, 2340});
        cov.cover.add(new int[]{0, 0, 1080, 90});
        cov.cover.add(new int[]{0, 1500, 1080, 2340});
        check("까맣게 덮은 자판·알림의 가장자리는 세지 않음", CoachEye.drawn(cov, none) < CoachEye.DRAWN, CoachEye.drawn(cov, none));
        CoachEye.Pic dim = pic(1080, 2340, 0, 200, new int[]{100, 1000, 500, 1100});
        check("까만 바탕(다크 모드)의 단추도 봄", CoachEye.drawn(dim, none) >= CoachEye.DRAWN, CoachEye.drawn(dim, none));

        int[] f = CoachEye.fit(2448, 1848), g = CoachEye.fit(1080, 2340), s = CoachEye.fit(720, 900);
        check("긴 쪽 1024 까지 줄이고 키우지 않음", f[0] == 1024 && f[1] == 773 && g[1] == 1024 && g[0] == 473 && s[0] == 720 && s[1] == 900, f[0] + "," + f[1] + " " + g[0]);
        check("창 그림을 제자리에", Arrays.equals(CoachEye.place(1080, 2340, 0, 0, 1080, 2340), new int[]{0, 0, 1080, 2340}) && Arrays.equals(CoachEye.place(960, 660, 100, 800, 1000, 1400), new int[]{70, 770, 1030, 1430})
                && Arrays.equals(CoachEye.place(540, 1170, 0, 0, 1080, 2340), new int[]{0, 0, 1080, 2340}), Arrays.toString(CoachEye.place(960, 660, 100, 800, 1000, 1400)));

        CoachPolicy.Action a = CoachPolicy.action(new JSONObject("{\"type\":\"click\",\"via\":\"vision\",\"target_id\":\"\",\"target_text\":\"리뷰 보기\",\"x\":540,\"y\":1920,\"rx\":500,\"ry\":800,\"bounds\":[520,1900,560,1940],\"confirm_required\":false,\"confirm_reason\":\"\"}"));
        check("요청서의 예 그대로 읽힘", a.vision && a.x == 540 && a.y == 1920 && a.rx == 500 && a.ry == 800 && Arrays.equals(CoachEye.spot(a, 1080, 2400), new int[]{540, 1920}), a.x + "," + a.y);
        check("화면 크기가 다르면(천분율과 어긋남) 누르지 않음", CoachEye.spot(a, 2448, 1848) == null && CoachEye.spot(a, 1080, 1900) == null, "");
        a.x = a.y = -1;
        check("천분율만 와도 됨", Arrays.equals(CoachEye.spot(a, 1000, 2000), new int[]{500, 1600}), "");
        a.rx = a.ry = -1;
        check("네모만 와도 됨, 아무것도 없으면 안 누름", Arrays.equals(CoachEye.spot(a, 1080, 2400), new int[]{540, 1920}) && CoachEye.spot(CoachPolicy.action(new JSONObject("{\"type\":\"click\",\"via\":\"vision\",\"target_text\":\"가\"}")), 1080, 2400) == null, "");
        CoachPolicy.Action old = CoachPolicy.action(new JSONObject("{\"type\":\"click\",\"target_id\":\"n3\",\"target_text\":\"확인\",\"x\":5,\"y\":5}"));
        check("글자로 찾은 예전 답은 그대로 (자리로 누르지 않음)", !old.vision && CoachEye.spot(old, 1080, 2400) == null && CoachPolicy.logAction(old).equals("click '확인'"), CoachPolicy.logAction(old));
        check("스크롤·입력에는 사진 자리가 붙지 않음", !CoachPolicy.action(new JSONObject("{\"type\":\"scroll\",\"via\":\"vision\"}")).vision, "");

        a = CoachPolicy.action(new JSONObject("{\"type\":\"click\",\"via\":\"vision\",\"target_text\":\"리뷰 보기\",\"x\":1,\"y\":1}"));
        check("평범한 단추는 바로, 이름을 모르면 확인", CoachEye.ask(a, "", "", false).isEmpty() && !CoachEye.ask(CoachPolicy.action(new JSONObject("{\"type\":\"click\",\"via\":\"vision\",\"x\":1,\"y\":1}")), "", "", false).isEmpty(), CoachEye.ask(a, "", "", false));
        check("대화 앱: 글이 안 읽히는 단추·나가기는 늘 확인, 대화방 줄은 바로", !CoachEye.ask(a, "", "", true).isEmpty() && !CoachEye.ask(a, "채팅방 나가기", "", true).isEmpty() && CoachEye.ask(a, "홍길동", "", true).isEmpty() && CoachEye.ask(a, "나가기", "", false).isEmpty(), "");
        check("그 자리의 진짜 글이 위험하면 확인 (사진이 이름을 잘못 읽음)", !CoachEye.ask(a, "삭제", "", false).isEmpty() && !CoachEye.ask(a, "예약 신청하기", "", false).isEmpty(), "");
        a.confirmRequired = true;
        a.reason = "보낼까요?";
        check("PC 가 확인하라고 하면 확인", CoachEye.ask(a, "", "", false).equals("보낼까요?"), "");
        boolean risky = true;
        for (String x : new String[]{"삭제", "보내기", "송금하기", "구매하기", "탈퇴", "예약 확정하기"}) {
            CoachPolicy.Action k = CoachPolicy.action(new JSONObject().put("type", "click").put("via", "vision").put("target_text", x).put("x", 1).put("y", 1));
            if (CoachEye.ask(k, "", "", false).isEmpty()) {
                risky = false;
                System.out.println("     묻지 않음: " + x);
            }
        }
        check("위험한 이름은 늘 확인 카드", risky, "");

        CoachEye.Pic moved = pic(1080, 2340, 210, 60, new int[]{100, 1000, 500, 1100}, new int[]{600, 700, 900, 800});
        check("그대로인 화면은 같은 화면", CoachEye.same(map, pic(1080, 2340, 212, 62, new int[]{100, 1000, 500, 1100}, new int[]{600, 1500, 900, 1600}), new int[]{750, 1550}) && CoachEye.still(map, map, 750, 1550), "");
        check("단추가 옮겨 갔으면 누르지 않음, 다른 단추는 그대로", !CoachEye.still(map, moved, 750, 1550) && CoachEye.still(map, moved, 300, 1050) && !CoachEye.same(map, moved, null), CoachEye.shareAt(map, moved, 750, 1550));
        CoachEye.Pic on = pic(1080, 2340, 210, 60, new int[]{100, 1000, 500, 1100}, new int[]{600, 1500, 750, 1600});
        check("작은 단추 하나만 바뀌어도 누른 자리로 알아봄", CoachEye.share(map, on) < 0.015 && !CoachEye.same(map, on, new int[]{800, 1550}) && CoachEye.same(map, on, null), CoachEye.share(map, on));
        check("화면을 돌리거나 접으면 다른 화면", CoachEye.share(map, pic(2340, 1080, 210, 60)) == 1 && !CoachEye.still(map, pic(2340, 1080, 210, 60), 10, 10), "");
        check("까맣게 찍힌 화면은 막힌 것", CoachEye.blank(new byte[400]) && !CoachEye.blank(map.g), "");

        CoachPolicy.Tip tv = CoachPolicy.tip(new JSONObject("{\"state\":\"tip\",\"used_vision\":true,\"tip\":{\"title\":\"쿠폰\",\"tip\":\"그림 속 쿠폰은 오늘 밤 12시에 끝나요.\",\"action\":\"쿠폰 받기 누르기\"}}"));
        CoachPolicy.Tip t0 = CoachPolicy.tip(new JSONObject("{\"state\":\"tip\",\"used_vision\":false,\"tip\":{\"title\":\"쿠폰\",\"tip\":\"그림 속 쿠폰은 오늘 밤 12시에 끝나요.\",\"action\":\"쿠폰 받기 누르기\"}}"));
        List<String> scr = Arrays.asList("홈", "장바구니");
        check("사진을 보고 한 팁은 글자 목록에 없는 것도 보여 줌", CoachIdea.dull(tv, scr, new ArrayList<>()).isEmpty() && !tv.action.isEmpty() && !CoachIdea.dull(t0, scr, new ArrayList<>()).isEmpty(), CoachIdea.dull(tv, scr, new ArrayList<>()));
    }

    static CoachBook.Req req(String place, String date, String time, int people) {
        CoachBook.Req r = new CoachBook.Req();
        r.place = r.now = place;
        r.date = date;
        r.time = time;
        r.people = people;
        r.searched = true;
        return r;
    }

    static String mv(CoachBook.Req r, java.util.List<CoachStep.Cell> c) {
        CoachStep.ahead += 3000; // 1.36 기다리기는 시계로 센다 → 한 번 볼 때마다 3초가 지난 것으로
        CoachStep.Move m = CoachStep.next(r, c, W, H, r.mem, java.time.LocalDate.of(2026, 12, 22));
        return m == null ? "모름" : m.kind + ":" + (m.cell < 0 ? "" : c.get(m.cell).s()) + (m.kind.equals("end") ? "|" + m.why : "");
    }

    /** 달력 한 달. first = 1일의 요일(일=0), tail = 다음 달 며칠이 이어지는지, lead = 앞 달 끝 날짜를 보여 주는지. */
    static void month(java.util.List<String> o, int top, int first, int len, int tail, boolean lead, int today) {
        int k = 0;
        for (int i = 0; i < first; i++, k++) if (lead) o.add((30 - first + 1 + i) + "@" + (60 + k % 7 * 160) + "," + (top + k / 7 * 100) + "," + (180 + k % 7 * 160) + "," + (top + 80 + k / 7 * 100) + "*");
        for (int d = 1; d <= len + tail; d++, k++)
            o.add((d > len ? d - len : d) + "@" + (60 + k % 7 * 160) + "," + (top + k / 7 * 100) + "," + (180 + k % 7 * 160) + "," + (top + 80 + k / 7 * 100) + "*" + (d < today ? "!" : ""));
    }

    static java.util.List<CoachStep.Cell> cs(java.util.List<String> l) {
        return cs(l.toArray(new String[0]));
    }

    /** 1.30 가짜 '내 파일' 앱: 긴 목록, 한 번에 page 줄, 고르기를 시작하면 한동안 안 넘어감·고르는 화면이 풀림·메뉴가 덮음·줄이 가려짐을 흉내 낸다. */
    static final class FakeFiles implements CoachPick.Hands {
        final java.util.List<String> all;
        final java.util.Set<String> on = new java.util.LinkedHashSet<>(), hide = new java.util.HashSet<>(), dead = new java.util.HashSet<>();
        final java.util.List<String> logs = new java.util.ArrayList<>();
        int top, page = 8, opened, moves, refuse, refuseAfterStart, loseAt = -1, blank, stopAt = -1, startGives = 2;
        boolean sel, upDead, menu, menuCloses; // 1.33 menu = 파일 메뉴가 목록을 덮음
        int menuEvery, taps, menus, starts;

        boolean reopens; // 1.40 폴더를 다시 열면 맨 위부터
        int tops;

        public boolean top() {
            tops++;
            if (reopens) top = 0;
            return reopens;
        }

        FakeFiles(java.util.List<String> all) {
            this.all = all;
            top = Math.max(0, all.size() - page);
        }

        public java.util.List<String> visible() {
            if (blank > 0 || menu) return new java.util.ArrayList<>();
            java.util.List<String> v = new java.util.ArrayList<>();
            for (int i = top; i < Math.min(all.size(), top + page); i++) if (!hide.contains(all.get(i))) v.add(all.get(i));
            return v;
        }

        public boolean scroll(boolean down, boolean far) {
            moves++;
            if (moves == loseAt) {
                sel = false;
                on.clear();
            }
            if (refuse > 0) {
                refuse--;
                return false;
            }
            if (!down && upDead) return false;
            int t = Math.max(0, Math.min(all.size() - page, top + (down ? 7 : -7)));
            boolean mv = t != top;
            top = t;
            return mv;
        }

        public void nudge(boolean down) {
            hide.clear();
            top = Math.max(0, Math.min(all.size() - page, top + (down ? 2 : -2)));
        }

        public int start(String n) {
            starts++;
            if (startGives <= 0) return startGives;
            if (menu) return 0; // 줄이 안 보여 아무것도 못 보냄
            sel = true;
            if (startGives == 2) on.add(n);
            refuse = refuseAfterStart;
            return startGives;
        }

        public boolean selecting() {
            return sel && !menu;
        }

        public Boolean checked(String n) {
            return sel && !menu ? on.contains(n) : null;
        }

        public boolean tap(String n) {
            if (!sel) opened++; // 고르는 화면이 아니면 파일이 열려 버린다
            if (menu || dead.contains(n)) return false;
            if (!on.remove(n)) on.add(n);
            if (menuEvery > 0 && ++taps % menuEvery == 0) { // 눌러서 켜졌는데 메뉴가 떠서 확인을 못 함
                menu = true;
                menus++;
                return false;
            }
            return on.contains(n);
        }

        public void calm() {
            if (blank > 0) blank--;
            if (menu && menuCloses) { // 뒤로로 닫으면 고르던 것까지 풀리는 화면
                sel = false;
                on.clear();
            }
            menu = false;
        }

        public boolean stopped() {
            return stopAt >= 0 && moves >= stopAt;
        }

        public void log(String s) {
            logs.add(s);
        }

        public void progress(int p, int t) {
        }
    }

    /** 찰스님 기록 2026-12-23 07:58: 544개 중 30개 — 두 개 고르고 세 번째를 누르자 파일 메뉴(즐겨찾기에 추가·이동·…)가 목록을 덮음 → '고르는 화면이 안 뜸'으로 끝내고 2개만 지움. */
    /** 네이버 지도 목록 (2026-12-23 실제 글: 이름과 업종이 붙어 읽힌다). */
    private static final String NV_A = "송도갈비 문정역점육류,고기요리@42,360,700,422*;;15km@42,430,160,480;;서울 송파구 문정동 상세주소 열기@172,430,700,480*;;영업 전리뷰1,415@42,493,500,550*;;전화@42,580,222,660*;;길찾기@242,580,422,660*;;저장@442,580,622,660*;;공유@642,580,822,660*",
            NV_B = "송도갈비 송파가락점육류,고기요리@42,760,700,822*;;15km@42,830,160,880;;서울 송파구 가락동 상세주소 열기@172,830,700,880*;;영업 전리뷰2,557@42,893,500,950*;;전화@42,980,222,1060*;;길찾기@242,980,422,1060*;;저장@442,980,622,1060*;;공유@642,980,822,1060*",
            NV_TOP = "문정역 송도갈비@150,60,1000,160*;;",
            NV_SHOP = "송도갈비 문정역점@0,0,1248,120;;송도갈비 문정역점@42,134,460,220;;육류,고기요리@42,228,300,280;;리뷰 1,415@318,228,520,280*;;길찾기@42,969,232,1050*;;공유@257,969,447,1050*;;전화@472,969,662,1050*;;알림받기@687,969,877,1050*;;홈@0,1110,120,1230*;;소식@150,1110,270,1230*;;메뉴@300,1110,420,1230*;;리뷰@450,1110,570,1230*;;사진@600,1110,720,1230*;;정보@900,1110,1020,1230*;;전화번호@42,1680,100,1730;;02-000-6628@110,1680,360,1730";

    private static java.util.List<CoachPolicy.FileRow> rowsOf(String... names) {
        java.util.List<CoachPolicy.FileRow> l = new java.util.ArrayList<>();
        for (String x : names) l.add(new CoachPolicy.FileRow(x, "650 KB"));
        return l;
    }

    /** 1.35 신청서 한 화면에서 n 번 (누를 것이 없을 때까지 같은 화면에서 체크만 바꿔 가며). */
    static String form(CoachBook.Req r, int n, String... screens) {
        StringBuilder b = new StringBuilder();
        int at = 0;
        java.util.List<CoachStep.Cell> c = real(screens[0]);
        CoachStep.tidy(c);
        for (int i = 0; i < n; i++) {
            CoachStep.Move m = CoachStep.next(r, c, 411, 850, r.mem, java.time.LocalDate.of(2026, 12, 23));
            b.append(i == 0 ? "" : " > ").append(m == null ? "모름" : m.kind + (m.kind.equals("wait") || m.kind.equals("down") || m.kind.equals("up") ? "" : ":" + m.why));
            if (m == null || m.kind.equals("end") || m.kind.equals("ask")) break;
            if (m.kind.equals("tick")) {
                c.get(m.cell).on = true;
                if (r.mem.agree.contains(m.why)) r.mem.signedBox.add(m.why);
                else r.ticks.add(m.why);
            } else if (m.kind.equals("sign")) r.okAt = System.currentTimeMillis();
            else if (m.kind.equals("down") || m.kind.equals("up")) {
                at = Math.max(0, Math.min(screens.length - 1, at + (m.kind.equals("down") ? 1 : -1)));
                java.util.Set<String> on = new java.util.HashSet<>(r.ticks);
                on.addAll(r.mem.signedBox);
                c = real(screens[at]);
                CoachStep.tidy(c);
                for (int k = 0; k < c.size(); k++) if (c.get(k).box) c.get(k).on = on.contains(CoachStep.boxText(c, k));
            } else if (m.kind.equals("press")) break;
        }
        return b.toString();
    }

    /** 1.35 (찰스님 기록 08:52~08:56: 신청서를 스스로 닫음) 실제 신청서 화면 그대로. */
    static CoachMemo.Act act(String type, String text) {
        CoachMemo.Act a = new CoachMemo.Act();
        a.type = type;
        a.pkg = type.equals("home") ? "" : "com.google.android.youtube";
        a.text = type.equals("open") ? "" : text;
        a.label = type.equals("open") ? "유튜브" : "";
        return a;
    }

    static CoachMemo.Act flip(String text, int was) {
        CoachMemo.Act a = act("click", text);
        a.was = was;
        return a;
    }

    static CoachMemo.Route road(String said, CoachMemo.Act... acts) {
        return CoachMemo.make(said, "com.sec.android.app.launcher", java.util.Arrays.asList(acts), java.util.Arrays.asList(1, 2, 3, 4, 5), 30_000, 1_000_000);
    }

    static CoachStep.Cell box(String text, String desc, String id, int l, int t, int r, int b) {
        CoachStep.Cell c = new CoachStep.Cell();
        c.text = text;
        c.desc = desc;
        c.id = id;
        c.l = l;
        c.t = t;
        c.r = r;
        c.b = b;
        c.click = true;
        return c;
    }

    /** 1.35 바로 알릴 카톡 (찰스님 "카톡 알림도 중요한 메시지면 바로바로 안내"): 실제로 올 법한 말로. */
    static void v135kakao() {
        System.out.println("1.35 중요한 카톡 고르기");
        List<String> no = new ArrayList<>();
        String[] tell = {"지금 어디야",
                "밥 먹었어?",
                "몇시쯤 끝나",
                "전화 좀 받아",
                "부재중 보이스톡",
                "보이스톡 해요",
                "나 도착했어",
                "집 앞이야 내려와",
                "다 왔어 어디로 가면 돼",
                "기다리고 있을게 빨리 와",
                "큰일났어",
                "이거 좀 도와줘",
                "올 때 우유 좀 사다 줘",
                "주소 좀 알려줘",
                "내일 3시에 보자",
                "내일 저녁 같이 먹자",
                "오늘 못 갈 것 같아",
                "오늘 좀 늦을 것 같아",
                "약속 취소해야 할 것 같아",
                "30만원 입금했어",
                "계좌번호 보내줄게",
                "아빠 병원 가셨어",
                "비밀번호 뭐였지",
                "자료 보냈습니다 확인 부탁드립니다",
                "고객님, 예약이 확정되었습니다. 12월 24일 13:00 4명",
                "고객님 카드대금이 연체되었습니다. 오늘까지 입금 부탁드립니다",
                "오늘 병원 갔다 왔어",
                "현관 비번 뭐야",
                "내일 회의 몇 시였지",
                "문 좀 열어줘",
                "이번 주말에 시간 돼?",
                "배송 언제 와?",
                "[Web발신] 고객님 예약이 취소되었습니다"};
        String[] pass = {"[CJ대한통운] 고객님의 택배가 오늘 도착 예정입니다. 송장번호 1234567890",
                "(광고) 오늘만 50% 할인! 내일 마감",
                "ㅋㅋㅋㅋ",
                "진짜?",
                "ㅇㅇ",
                "응 알겠어",
                "알겠습니다",
                "고마워 잘 먹었어",
                "사진을 보냈습니다.",
                "사진 3장을 보냈습니다.",
                "이모티콘을 보냈습니다.",
                "나 이거 샀어",
                "오늘 날씨 좋다",
                "오늘 너무 피곤하다",
                "오늘 재밌었어 고마워",
                "어제 본 영화 재밌더라",
                "잘 자",
                "굿모닝",
                "웅 조심히 와",
                "ㅋㅋㅋ 그거 뭐야",
                "이거 웃기지 않냐 ㅋㅋㅋ",
                "11번가 쿠폰이 도착했어요! 지금 확인하세요",
                "포인트가 곧 소멸됩니다. 혜택을 확인하세요",
                "배송이 완료되었습니다. 문 앞에 놓았습니다",
                "오늘도 고생했어",
                "오늘 하루도 힘내",
                "맛있게 먹었어",
                "어제 잘 들어갔어 고마워",
                "나 다 먹었어",
                "봐줘서 고마워",
                "도와줘서 고마워",
                "오늘도 화이팅"};
        String[] team = {"회의 3시로 변경됐어요",
                "@찰스 확인 부탁드려요",
                "내일 회의 자료 누가 보내줄 수 있어요?",
                "긴급! 서버 장애 발생했습니다",
                "오늘 5시까지 보고서 제출 부탁드립니다",
                "김과장님 교통사고로 입원하셨답니다",
                "다음 주 월요일 워크숍 10시 출발입니다",
                "내일 3시 회의실에서 뵙겠습니다",
                "서버 비상입니다",
                "이번 주 금요일 18:30 회식입니다"};
        String[] talk = {"오늘 점심 뭐 먹지",
                "넵 알겠습니다",
                "네 확인했습니다",
                "감사합니다",
                "ㅋㅋㅋㅋㅋ 대박",
                "저도 갈래요",
                "오늘 고생하셨습니다",
                "맛있게 드세요~",
                "사진을 보냈습니다.",
                "내일 봬요",
                "생일 축하드려요!",
                "오늘 날씨 좋네요",
                "도착했습니다",
                "저 도착했어요 다들 어디세요",
                "네 내일 뵙겠습니다",
                "3시에 봐요",
                "오늘 야근이에요"};
        for (String t : tell) kakao(t, false, true);
        for (String t : pass) kakao(t, false, false);
        for (String t : team) kakao(t, true, true);
        for (String t : talk) kakao(t, true, false);
        CoachPolicy.KakaoNote k = CoachPolicy.judgeKakao("홍길동", "", "커피 마실래?", false, no, no, 1, -2);
        check("거듭 닫기만 하신 사람의 가벼운 물음은 넘김", !k.important, k.score + " " + k.why);
        k = CoachPolicy.judgeKakao("홍길동", "", "급해 전화 좀 줘", false, no, no, 1, -2);
        check("그래도 급한 말은 알림", k.important && k.urgent(), k.score + " " + k.why);
        k = CoachPolicy.judgeKakao("홍길동", "", "나 지금 거기야", false, no, no, 3, 1);
        check("자주 열어 보신 사람이 연달아 보내면 알림", k.important, k.score + " " + k.why);
        k = CoachPolicy.judgeKakao("쇼핑몰", "", "고객님께 드리는 혜택! 쿠폰이 도착했어요", false, no, no, 5, 2);
        check("업체 안내는 연달아 와도, 열어 보셨어도 그대로", !k.important, k.score + " " + k.why);
        k = CoachPolicy.judgeKakao("팀장", "", "ㅇㅇ", false, java.util.Arrays.asList("팀장"), no, 1, 0);
        check("⭐ 늘 알림은 짧은 말도, 쉬는 중에도", k.important && k.urgent(), k.score + " " + k.why);
        k = CoachPolicy.judgeKakao("홍길동", "", "몇 시에 도착해?", false, no, no, 1, 0);
        check("물음은 중요하지만 쉬는 중에 깨울 만큼은 아님", k.important && !k.urgent(), k.score + " " + k.why);
    }

    private static void kakao(String text, boolean group, boolean want) {
        CoachPolicy.KakaoNote k = CoachPolicy.judgeKakao("홍길동", group ? "총무팀" : "", text, group, new ArrayList<>(), new ArrayList<>());
        check((want ? "알림: " : "넘김: ") + (group ? "[단톡] " : "") + text, k != null && k.important == want, k == null ? "null" : k.score + " " + k.why);
    }

    private static CoachMemo.Route often(String said, String app, int bad, long... when) {
        CoachMemo.Route r = new CoachMemo.Route();
        r.said = said;
        r.start = app;
        r.bad = bad;
        for (long w : when) r.did(w);
        return r;
    }

    /** 1.35 화면 보고 하는 제안 (찰스님 "화면 보고 제안하는 것도 좀 더 센스 있게"). */
    static void v135ideas() {
        System.out.println("1.35 화면 보고 하는 제안");
        long H = 3600_000L, D = 24 * H, now = 1_798_000_000_000L;
        List<CoachMemo.Route> nr = new ArrayList<>();
        List<CoachMemo.Spot> ns = new ArrayList<>();
        List<CoachStep.Cell> none = new ArrayList<>();
        String FILES = "com.sec.android.app.myfiles", GAL = "com.sec.android.gallery3d", SHOP = "com.coupang.mobile";

        List<CoachPolicy.FileRow> rows = java.util.Arrays.asList(new CoachPolicy.FileRow("앱-1.33.apk", "1 MB"), new CoachPolicy.FileRow("앱-1.34.apk", "1 MB"), new CoachPolicy.FileRow("회의록.pdf", "1 MB"), new CoachPolicy.FileRow("회의록 (1).pdf", "1 MB"));
        List<CoachIdea.Idea> got = CoachIdea.ideas(FILES, "내 파일", false, none, rows, nr, ns, now);
        check("파일 앱: 옛 버전·복사본을 이름으로 짚음", got.size() == 1 && got.get(0).kind.equals("files") && got.get(0).text.contains("앱-1.33.apk") && got.get(0).text.contains("2개"), got.isEmpty() ? "없음" : got.get(0).text);
        boolean[] fc = CoachPolicy.fileCleanup(CoachIdea.CLEAN);
        check("그 제안을 누르면 옛 버전·중복 정리로 이어짐", fc != null && fc[0] && fc[1], java.util.Arrays.toString(fc));
        check("지울 것이 없으면 조용히", CoachIdea.ideas(FILES, "내 파일", false, none, rows.subList(1, 3), nr, ns, now).isEmpty(), "");
        List<CoachStep.Cell> full = java.util.Arrays.asList(box("저장공간이 거의 가득 찼어요", false, 0, 0, 900, 90));
        got = CoachIdea.ideas("com.android.settings", "설정", false, full, null, nr, ns, now);
        check("저장 공간이 모자란다고 떠 있으면 정리를 제안", got.size() == 1 && got.get(0).kind.equals("space"), got.size() + "");

        got = CoachIdea.ideas(GAL, "갤러리", false, java.util.Arrays.asList(box("스크린샷", true, 0, 0, 300, 60), box("1,284", false, 0, 60, 300, 90)), null, nr, ns, now);
        check("갤러리: 캡처 사진 수를 짚음", got.size() == 1 && got.get(0).text.contains("골라서") && got.get(0).title.contains("1,284"), got.isEmpty() ? "없음" : got.get(0).title);
        check("그 제안을 누르면 캡처 사진 정리로", CoachPolicy.photoCleanup(got.get(0).say) != null, got.get(0).say);
        check("몇 장 안 되면 말하지 않음", CoachIdea.ideas(GAL, "갤러리", false, java.util.Arrays.asList(box("스크린샷 12", true, 0, 0, 300, 60)), null, nr, ns, now).isEmpty(), "");

        List<CoachStep.Cell> item = java.util.Arrays.asList(box("검색", true, 0, 0, 300, 60), box("코멧 천연펄프 데코 엠보싱 화장지 30m 30롤", false, 0, 900, 900, 980), box("23,900원", false, 0, 1000, 300, 1060), box("로켓배송 내일 도착 보장", false, 0, 1100, 500, 1150),
                box("상품평 12,345개", false, 0, 1160, 300, 1200), box("장바구니 담기", true, 0, 2100, 500, 2200), box("바로구매", true, 520, 2100, 1040, 2200));
        got = CoachIdea.ideas(SHOP, "쿠팡", false, item, null, nr, ns, now);
        check("상품 화면: 이름·값을 짚어 다른 데 가격", got.size() == 1 && got.get(0).pc && got.get(0).text.contains("화장지") && got.get(0).text.contains("23,900원") && got.get(0).say.contains("화장지"), got.isEmpty() ? "없음" : got.get(0).text);
        check("사기 단추가 없으면 상품 화면이 아님", CoachIdea.product(item.subList(0, 5)) == null, "");
        List<CoachStep.Cell> many = new ArrayList<>(item);
        for (int i = 0; i < 9; i++) many.add(box((i + 1) + ",900원", false, 0, 1200 + i * 60, 300, 1250 + i * 60));
        check("값이 여럿인 목록도 아님", CoachIdea.product(many) == null, "");

        CoachMemo.Spot sp = new CoachMemo.Spot();
        sp.name = "문정송도갈비";
        sp.people = 4;
        sp.time = "13:00";
        sp.times = 1;
        got = CoachIdea.ideas("co.kr.catchtable.android.catchtable_app", "캐치테이블", false, real(CoachScreens.CTR_SHOP), null, nr, java.util.Arrays.asList(sp), now);
        check("전에 예약한 가게 화면이면 또 예약할지", got.size() == 1 && got.get(0).kind.equals("spot") && got.get(0).text.contains("4명") && got.get(0).say.startsWith("문정송도갈비"), got.isEmpty() ? "없음" : got.get(0).text);
        sp.times = 0;
        check("예약까지 한 적이 없으면 말하지 않음", CoachIdea.ideas("co.kr.catchtable.android.catchtable_app", "캐치테이블", false, real(CoachScreens.CTR_SHOP), null, nr, java.util.Arrays.asList(sp), now).isEmpty(), "");

        CoachMemo.Route r = often("유튜브에서 뉴스 틀어 줘", "com.google.android.youtube", 0, now - 2 * D + 10 * 60_000, now - D - 20 * 60_000);
        CoachIdea.Idea h = CoachIdea.habit("홈", true, java.util.Arrays.asList(r), now);
        check("다른 날 같은 시간에 시킨 일 → 홈에서 제안", h != null && h.say.equals("유튜브에서 뉴스 틀어 줘") && h.text.contains("이 시간에"), h == null ? "없음" : h.text);
        check("다른 앱에 있을 때는 말하지 않음", CoachIdea.habit("com.example", false, java.util.Arrays.asList(r), now) == null, "");
        check("시간이 다르면 말하지 않음", CoachIdea.habit("홈", true, java.util.Arrays.asList(r), now + 5 * H) == null, "");
        check("하루에 두 번 한 것만으로는 버릇이 아님", CoachIdea.habit("홈", true, java.util.Arrays.asList(often("유튜브에서 뉴스 틀어 줘", "x", 0, now - D, now - D + 60_000)), now) == null, "");
        check("방금 한 일은 또 권하지 않음", CoachIdea.habit("홈", true, java.util.Arrays.asList(often("유튜브에서 뉴스 틀어 줘", "x", 0, now - 2 * D, now - D, now - H)), now) == null, "");
        check("잘 안 됐던 일은 권하지 않음", CoachIdea.habit("홈", true, java.util.Arrays.asList(often("유튜브에서 뉴스 틀어 줘", "x", 1, now - 2 * D, now - D)), now) == null, "");
        check("그 앱에서 사흘 넘게 시킨 일은 그 앱에서", CoachIdea.habit("x", false, java.util.Arrays.asList(often("새 메일 보여 줘", "x", 0, now - 4 * D + 2 * H, now - 3 * D + 4 * H, now - 2 * D + 6 * H)), now) != null, "");
        check("✨ 를 누르면 이 앱에서 많이 시킨 일", CoachIdea.again("com.google.android.youtube", java.util.Arrays.asList(r)) != null && CoachIdea.again("com.example", java.util.Arrays.asList(r)) == null, "");
        List<CoachMemo.Route> back = CoachMemo.routes(CoachMemo.routesJson(java.util.Arrays.asList(road("유튜브에서 뉴스 틀어 줘", act("open", ""), act("click", "검색"), act("type", "뉴스")))));
        back.get(0).did(now);
        check("언제 했는지도 저장", CoachMemo.routes(CoachMemo.routesJson(back)).get(0).when.contains(now), back.get(0).when + "");
        check("볼 것이 없는 앱에서는 화면을 더 읽지 않음", !CoachIdea.worth("com.example", "아무 앱", false, nr, ns) && CoachIdea.worth(FILES, "내 파일", false, nr, ns) && CoachIdea.worth("홈", "홈", true, java.util.Arrays.asList(r), ns), "");

        java.util.Map<String, CoachIdea.Stat> m = CoachIdea.stats("");
        check("처음엔 바로 말해도 됨", CoachIdea.may(m, "files", now) && CoachIdea.fresh(m, "files:a", now), "");
        CoachIdea.react(m, "files", CoachIdea.SHOWN, now);
        CoachIdea.said(m, "files:a", now);
        check("같은 것은 하루에 한 번, 같은 종류는 5분 뒤에", !CoachIdea.fresh(m, "files:a", now + H) && CoachIdea.fresh(m, "files:a", now + 25 * H) && !CoachIdea.may(m, "files", now + 60_000) && CoachIdea.may(m, "files", now + 6 * 60_000), "");
        CoachIdea.react(m, "files", CoachIdea.CLOSED, now);
        check("닫으면 12분 (1.43)", !CoachIdea.may(m, "files", now + 11 * 60_000) && CoachIdea.may(m, "files", now + 13 * 60_000), "");
        CoachIdea.react(m, "files", CoachIdea.CLOSED, now);
        CoachIdea.react(m, "files", CoachIdea.CLOSED, now);
        check("거듭 닫으면 세 시간 (1.43 — 전에는 사흘)", !CoachIdea.may(m, "files", now + 3 * H) && CoachIdea.may(m, "files", now + 4 * H), "");
        CoachIdea.react(m, "files", CoachIdea.DONE, now);
        CoachIdea.react(m, "files", CoachIdea.DONE, now);
        check("누르시면 다시 자주", CoachIdea.may(m, "files", now + 6 * 60_000), "");
        java.util.Map<String, CoachIdea.Stat> m2 = CoachIdea.stats(CoachIdea.json(m));
        check("저장했다 읽어도 같음, 제안 글은 남기지 않음", m2.get("files").done == 2 && m2.get("files").closed == 3 && !CoachIdea.fresh(m2, "files:a", now + H) && !CoachIdea.json(m).contains("files:a"), CoachIdea.json(m));
        for (int i = 0; i < 90; i++) CoachIdea.said(m, "x" + i, now);
        check("말한 것은 예순 개까지만 적어 둠", m.size() <= 61 && m.containsKey("files"), m.size() + "");
        check("깨진 값이면 처음부터", CoachIdea.stats("{oops").isEmpty(), "");

        List<String> before = java.util.Arrays.asList("검색해 보세요 이 영상의 다음 편을 찾아서", "알림을 걸어 두면 좋아요 오늘 오후 회의가 있어요", "장보기 목록이 비어 있어요");
        for (boolean man : new boolean[]{true, false}) {
            String b = CoachIdea.brief(man, before);
            check("PC 에 같이 보내는 부탁은 180자까지", b.length() <= 180 && b.contains("화면") && b.contains("이미 한 말"), b.length() + " " + b);
        }
        List<String> scr = java.util.Arrays.asList("메모", "회의 메모", "12월 24일 오후 1:00", "총무팀 정기회의 3층 대회의실", "검색");
        check("누구나 아는 말은 버림", !CoachIdea.dull(tip("메모 활용", "검색 기능을 활용해 메모를 빠르게 찾아보세요.", "검색 버튼 누르기"), scr, new ArrayList<>()).isEmpty(), "");
        check("정해진 말은 버림", CoachIdea.dull(tip("📱 메모", "현재 화면에서 클릭 가능한 요소 12개를 확인했어요.", ""), scr, new ArrayList<>()).equals("정해진 말"), "");
        CoachPolicy.Tip good = tip("정기회의", "총무팀 정기회의가 12월 24일 오후 1:00, 대회의실이에요. 일정에 넣어 둘까요?", "회의 메모");
        check("화면에 있는 것을 짚으면 보여 줌", CoachIdea.dull(good, scr, new ArrayList<>()).isEmpty(), CoachIdea.dull(good, scr, new ArrayList<>()));
        check("같은 말을 또 하면 버림", CoachIdea.dull(good, scr, java.util.Arrays.asList("정기회의 총무팀 정기회의가 12월 24일 오후 1:00 에 있어요")).equals("전에 한 말"), "");
        CoachPolicy.Tip away = tip("정기회의", "총무팀 정기회의가 12월 24일 오후 1:00 이에요.", "캘린더 앱에서 새 일정 만들기 누르기");
        check("화면에 없는 단추를 하라는 말이면 ▶ 는 빼고 글만", CoachIdea.dull(away, scr, new ArrayList<>()).isEmpty() && away.action.isEmpty(), away.action);
    }

    private static CoachPolicy.Tip tip(String title, String text, String action) {
        CoachPolicy.Tip t = new CoachPolicy.Tip();
        t.state = "tip";
        t.title = title;
        t.tip = text;
        t.action = action;
        return t;
    }

    /** 1.35 처음 시키는 검색도 바로 (찰스님 "빠르게 하고 싶어서 요청하는 건데"). */
    static void v135go() {
        System.out.println("1.35 검색은 그 앱의 주소로 바로");
        List<String[]> apps = java.util.Arrays.asList(new String[]{"com.google.android.youtube", "YouTube"}, new String[]{"com.nhn.android.search", "네이버"}, new String[]{"com.nhn.android.nmap", "네이버 지도"},
                new String[]{"com.android.chrome", "Chrome"}, new String[]{"com.android.vending", "Play 스토어"}, new String[]{"com.coupang.mobile", "쿠팡"}, new String[]{"com.google.android.apps.maps", "지도"});
        String[][] yes = { // 말 · 앱 · 찾는 말 · play/more/-
                {"유튜브에서 뉴스 틀어 줘", "com.google.android.youtube", "뉴스", "play"}, {"유튜브로 재즈 피아노 좀 틀어줘", "com.google.android.youtube", "재즈 피아노", "play"},
                {"자비스야 유튜브에서 아이유 노래를 재생해 줘", "com.google.android.youtube", "아이유 노래", "play"}, {"유튜브에서 캠핑 브이로그 찾아 줘", "com.google.android.youtube", "캠핑 브이로그", "-"},
                {"유튜브에서 엑셀 강의 찾아서 첫 번째 거 틀어 줘", "com.google.android.youtube", "엑셀 강의", "more"}, {"네이버에서 최근뉴스 3개 찾아봐", "com.nhn.android.search", "최근뉴스", "more"},
                {"네이버에서 송도갈비 검색해 줘", "com.nhn.android.search", "송도갈비", "-"}, {"네이버 지도에서 문정역 주차장 찾아 줘", "com.nhn.android.nmap", "문정역 주차장", "-"},
                {"네이버지도에서 문정역 주차장 찾아줘요", "com.nhn.android.nmap", "문정역 주차장", "-"}, {"크롬에서 환율 검색해 줘", "com.android.chrome", "환율", "-"},
                {"구글에서 서울 날씨 알려 줘", "com.android.chrome", "서울 날씨", "more"}, {"플레이스토어에서 카메라 앱 찾아 줘", "com.android.vending", "카메라 앱", "-"}, {"구글 지도에서 강남역 찾아줘", "com.google.android.apps.maps", "강남역", "-"}};
        for (String[] x : yes) {
            CoachMemo.Go g = CoachMemo.go(x[0], apps);
            check("바로 감: " + x[0], g != null && g.pkg.equals(x[1]) && g.query.equals(x[2]) && (g.play ? "play" : g.more ? "more" : "-").equals(x[3]), g == null ? "null" : g.pkg + " '" + g.query + "' " + g.play + g.more);
        }
        for (String x : new String[]{"유튜브 열어 줘", "유튜브에서 이거 틀어 줘", "유튜브에서 구독 목록 찾아 줘", "유튜브에서 내 영상 찾아 줘", "유튜브에서 다음 영상 틀어 줘", "유튜브에서 시청 기록 찾아 줘", "네이버에서 내 메일 접속해 줘", "네이버 메일 열어줘",
                "네이버 메일 찾아 줘", "쿠팡에서 휴지 찾아 줘", "유튜브 꺼 줘", "내일 1시에 문정역 송도갈비 예약", "인스타에서 여행 사진 찾아 줘", "유튜브에서 아무거나 틀어 줘", "뉴스 틀어 줘", "유튜브에서 추천 영상 틀어 줘", "유튜브에서 노래 끄고 뉴스 틀어 줘",
                "네이버 지도에서 집까지 길 찾아 줘", "네이버지도에서 강남역 가는 길 찾아 줘", "유튜브에서 내가 어제 본 영상 찾아 줘", "유튜브에서 아까 보던 영상 틀어 줘", "플레이스토어에서 카카오톡 업데이트 찾아 줘", "네이버 지도에서 강남역 맛집 추천해 줘", "네이버에서 문정역 송도갈비 예약해 줘"})
            check("이 길로 안 감: " + x, CoachMemo.go(x, apps) == null, CoachMemo.go(x, apps) == null ? "" : CoachMemo.go(x, apps).query);
        check("주소: 유튜브", CoachMemo.go("유튜브에서 재즈 피아노 틀어 줘", apps).url.equals("https://www.youtube.com/results?search_query=%EC%9E%AC%EC%A6%88%20%ED%94%BC%EC%95%84%EB%85%B8"), CoachMemo.go("유튜브에서 재즈 피아노 틀어 줘", apps).url);
        check("주소: 네이버 앱 안에서", CoachMemo.go("네이버에서 환율 검색", apps).url.equals("naversearchapp://inappbrowser?url=https%3A%2F%2Fm.search.naver.com%2Fsearch.naver%3Fquery%3D%25ED%2599%2598%25EC%259C%25A8&target=new&version=6"), CoachMemo.go("네이버에서 환율 검색", apps).url);
        check("안 깔린 앱이면 안 감", CoachMemo.go("유튜브에서 뉴스 틀어 줘", apps.subList(1, 3)) == null, "");

        String tail = " - 채널로 이동 - 가짜방송 - 조회수 3.4만회 - 2시간 전 - 동영상 재생";
        List<CoachStep.Cell> c = java.util.Arrays.asList(box("필터", true, 0, 100, 200, 180), box("광고 - 뉴스레터 구독 - 15초" + tail, true, 0, 200, 1080, 800), box("뉴스 한 토막, 조회수 12만회 - Shorts 동영상 재생", true, 0, 820, 500, 1300),
                box("밤 9시 뉴스 다시 보기 - 1시간 2분" + tail, true, 0, 1900, 1080, 2300), box("[속보] 오늘의 뉴스 - 12분 3초" + tail, true, 0, 1320, 1080, 1880));
        int v = CoachMemo.video(c);
        check("맨 위 영상 (광고·쇼츠는 빼고)", v == 4 && CoachMemo.videoTitle(c.get(4).s()).equals("[속보] 오늘의 뉴스"), v + (v < 0 ? "" : " " + CoachMemo.videoTitle(c.get(v).s())));
        check("영상이 아닌 단추만 있으면 누르지 않음", CoachMemo.video(c.subList(0, 3)) == -1, "");
        check("찾은 말이 화면에 있어야 그 결과", CoachMemo.asked(c, "오늘의 뉴스") && !CoachMemo.asked(c, "재즈 피아노"), "");
        check("켜 달라셨는데 이미 켜져 있음", CoachMemo.already("다크 모드 켜 줘", "다크 모드", 1) && CoachMemo.already("와이파이 꺼 줘", "Wi-Fi", -1), "");
        check("아직이면 누름", !CoachMemo.already("다크 모드 켜 줘", "다크 모드", -1) && !CoachMemo.already("와이파이 꺼 줘", "Wi-Fi", 1), "");
        check("다른 단추·켜고 끄는 말이 섞인 부탁은 전처럼 누름", !CoachMemo.already("다크 모드 켜 줘", "블루투스", 1) && !CoachMemo.already("와이파이 끄고 블루투스 켜 줘", "블루투스", 1) && !CoachMemo.already("다크 모드 켜 줘", "다크 모드", 0), "");
    }

    /** 1.35 가게 이름이 붙박이 막대에 깔려 눌러도 안 열리던 것 (기록 08:53:03~13). */
    static void v135bar() {
        System.out.println("1.35 막대에 깔린 가게 줄");
        for (int[] k : new int[][]{{240, 1}, {200, 1}, {300, 0}, {900, 0}, {1840, 1}}) {
            CoachBook.Req r = CoachBook.parse("내일 1시에 4명으로 문정송도갈비 예약해 줘", null, java.time.LocalDate.of(2026, 12, 23));
            r.searched = true;
            r.now = r.place;
            r.query = "문정송도갈비";
            List<CoachStep.Cell> l = new ArrayList<>();
            l.add(box("문정송도갈비", true, 93, 90, 900, 170)); // 검색 막대
            int x = 30, y = k[0];
            for (String w : "추천순,필터 1,문정역,음식 종류,오늘방문,가격".split(",")) l.add(box(w, true, x += 200, 220, x + 180, 290));
            l.add(box("문정송도갈비", false, 50, y, 420, y + 78));
            l.add(box("4.5 리뷰 275개", false, 90, y + 88, 240, y + 130));
            l.add(box("문정 · 육류,고기요리", false, 270, y + 88, 560, y + 130));
            l.add(box("최대 12명 예약 가능", false, 90, y + 600, 380, y + 642));
            l.add(box("점심 저녁 동일가 1 - 5만원", false, 90, y + 660, 480, y + 702));
            l.add(box("다른 집 4.2 리뷰 31개", false, 90, 1500, 480, 1542));
            CoachStep.Move m = CoachStep.next(r, l, 1248, 1972, r.mem, java.time.LocalDate.of(2026, 12, 23));
            if (m == null) m = CoachStep.seek(r, l, r.query, 1972, r.mem);
            String got = m == null ? "null" : m.kind + (m.cell < 0 ? "" : " " + l.get(m.cell).s());
            check("이름이 " + y + " 자리 → " + (k[1] == 1 ? "가운데로 먼저" : "바로 누름"), got.equals((k[1] == 1 ? "middle" : "tap") + " 문정송도갈비"), got);
            if (k[1] == 1 && y != 200) {
                m = CoachStep.next(r, l, 1248, 1972, r.mem, java.time.LocalDate.of(2026, 12, 23));
                check("옮겨지지 않아도 그다음은 누름 (한 번만 옮김)", m != null && m.kind.equals("tap"), m == null ? "null" : m.kind);
            }
        }
    }

    /** 1.35 한 번 한 일은 기억했다가 바로 (찰스님 "한 번 한 건 기억해서 또 할 때는 엄청 빠른 학습형 비서"). */
    static void v135memo() {
        System.out.println("1.35 한 번 한 일 기억하기");
        check("낱말 차례·부탁하는 끝말이 달라도 같은 말", CoachMemo.words("유튜브에서 뉴스 틀어 줘").equals(CoachMemo.words("뉴스 유튜브에서 좀 틀어줘요")), CoachMemo.words("유튜브에서 뉴스 틀어 줘") + "");
        check("켜 줘와 꺼 줘는 다른 말", !CoachMemo.words("다크 모드 켜 줘").equals(CoachMemo.words("다크 모드 꺼 줘")), "");
        for (String x : new String[]{"유튜브 시청 기록 삭제해 줘", "쿠팡에서 휴지 주문해 줘", "이거 눌러 줘", "여기 글 읽어 줘", "이 화면 요약해 줘", "엄마한테 간다고 보내 줘", "응"}) check("기억하지 않는 말: " + x, !CoachMemo.keepable(x), "");
        for (String x : new String[]{"유튜브에서 뉴스 틀어 줘", "다크 모드 켜 줘", "배터리 몇 퍼센트인지 알려 줘", "아웃룩 새 메일 화면 열어 줘"}) check("기억하는 말: " + x, CoachMemo.keepable(x), "");

        CoachMemo.Route tube = road("유튜브에서 뉴스 틀어 줘", act("open", ""), act("click", "검색"), act("type", "뉴스"), act("click", "뉴스"), act("click", "뉴스 모음 2시간"));
        check("길 다섯 걸음을 그대로", tube != null && tube.acts.size() == 5 && tube.start.isEmpty() && !tube.ask && tube.acts.get(2).slot == 1, tube == null ? "없음" : tube.line());
        CoachMemo.Route back = road("유튜브에서 뉴스 틀어 줘", act("click", "잘못 들어간 곳"), act("open", ""), act("click", "구독"), act("scroll", ""), act("back", ""), act("click", "검색"), act("type", "뉴스"), act("click", "뉴스"));
        check("앱을 다시 연 것·갔다가 되돌아온 것은 뺀다", back != null && back.acts.size() == 4 && back.acts.get(1).text.equals("검색"), back == null ? "없음" : back.line());
        check("말에 없던 글을 넣은 일은 기억하지 않음", road("유튜브에서 노래 틀어 줘", act("open", ""), act("type", "아이유 신곡")) == null, "");
        check("이름 없는 단추를 누른 일은 기억하지 않음", road("유튜브에서 뉴스 틀어 줘", act("open", ""), act("click", "")) == null, "");
        check("지우기·보내기 단추가 든 일은 기억하지 않음", road("유튜브 목록 정리해 줘", act("open", ""), act("click", "모두 삭제")) == null, "");
        check("화면을 읽어야 하는 일은 마지막에 PC 가 본다", road("배터리 몇 퍼센트인지 알려 줘", act("open", ""), act("click", "배터리")).ask, "");
        check("켜는 일: 꺼져 있던 단추", road("다크 모드 켜 줘", act("open", ""), flip("다크 모드", -1)) != null, "");
        check("켜 달랬는데 끈 것은 기억하지 않음", road("다크 모드 켜 줘", act("open", ""), flip("다크 모드", 1)) == null, "");
        check("끄는 일: 켜져 있던 단추", road("다크 모드 꺼 줘", act("open", ""), flip("다크 모드", 1)) != null, "");
        check("켜졌는지 모르는 단추는 기억하지 않음 (다음에 거꾸로 될 수 있음)", road("다크 모드 켜 줘", act("open", ""), flip("다크 모드", 0)) == null, "");

        List<CoachMemo.Route> l = new ArrayList<>();
        CoachMemo.put(l, tube);
        CoachMemo.Hit h = CoachMemo.match("뉴스 유튜브에서 틀어줘", "app.x", l);
        check("같은 일: 끝까지 그대로", h != null && h.whole && h.acts.size() == 5, "");
        h = CoachMemo.match("유튜브에서 재즈 피아노 틀어 줘", "app.x", l);
        check("찾는 말만 다름: 넣는 데까지만 하고 나머지는 PC 와", h != null && !h.whole && h.acts.size() == 3 && h.acts.get(2).text.equals("재즈 피아노"), h == null ? "없음" : h.acts.size() + "");
        check("다른 일은 아님", CoachMemo.match("유튜브에서 구독 목록 보여 줘", "app.x", l) == null && CoachMemo.match("다크 모드 켜 줘", "app.x", l) == null, "");
        check("'유튜브에서 이거 틀어 줘'는 새로 본다", CoachMemo.match("유튜브에서 이거 틀어 줘", "app.x", l) == null, "");
        CoachMemo.Route in = CoachMemo.make("알림 화면 열어 줘", "com.android.settings", java.util.Arrays.asList(act("click", "알림")), new ArrayList<>(), 9000, 1);
        CoachMemo.put(l, in);
        check("앱을 여는 걸음이 없으면 그 앱에 있을 때만", CoachMemo.match("알림 화면 열어 줘", "com.android.settings", l) != null && CoachMemo.match("알림 화면 열어 줘", "com.kakao.talk", l) == null, "");
        List<CoachMemo.Route> l2 = CoachMemo.routes(CoachMemo.routesJson(l));
        check("저장했다 읽어도 같음", l2.size() == 2 && l2.get(1).line().equals(tube.line()) && l2.get(1).end.equals(tube.end) && l2.get(1).ms == 30_000, l2.size() + "");
        tube.bad = 2;
        check("두 번 처음부터 안 맞은 길은 쓰지 않음", CoachMemo.match("유튜브에서 뉴스 틀어 줘", "app.x", l) == null, "");
        CoachMemo.Route again = road("유튜브에서 뉴스 틀어 줘", act("open", ""), act("click", "검색"), act("type", "뉴스"), act("click", "뉴스 속보"));
        CoachMemo.put(l, again);
        check("새로 배우면 바꿔 넣음", l.size() == 2 && l.get(0) == again && CoachMemo.match("유튜브에서 뉴스 틀어 줘", "app.x", l) != null, l.size() + "");
        for (int i = 0; i < 60; i++) CoachMemo.put(l, road("유튜브에서 " + "가나다라마바사아자차".charAt(i % 10) + (char) ('가' + i * 28) + " 틀어 줘", act("open", "")));
        check("마흔 가지까지만", l.size() == CoachMemo.ROUTES, l.size() + "");
        again.ran = 1_000_000;
        check("방금 했는데 '다시' → 그 길은 잊는다", CoachMemo.again(again, true, 1_050_000) && CoachMemo.again(again, false, 1_050_000), "");
        again.sure = true;
        check("끝 화면까지 맞았던 일을 또 시킴 ('다음 노래') → 그대로 또", !CoachMemo.again(again, false, 1_050_000) && CoachMemo.again(again, true, 1_050_000), "");
        check("오래 지났으면 다시 쓴다", !CoachMemo.again(again, true, 2_000_000), "");
        String hint = CoachMemo.hint(tube, 3);
        check("PC 에 알려 줄 말에 어디까지 했는지", hint.contains("3개까지") && hint.contains("검색") && hint.length() <= 300, hint);

        CoachMemo.Act t = act("click", "다크 모드");
        t.id = "title";
        List<CoachStep.Cell> c = new ArrayList<>();
        c.add(box("밝기", "", "title", 60, 100, 900, 200));
        c.add(box("다크 모드", "", "title", 60, 300, 900, 400));
        check("같은 글 하나", CoachMemo.where(t, c).length == 1 && CoachMemo.where(t, c)[0] == 1, "");
        c.add(box("다크 모드 예약", "", "title", 60, 500, 900, 600));
        check("비슷한 글은 아님", CoachMemo.where(t, c).length == 1, "");
        c.add(box("다크 모드", "", "summary", 60, 1500, 900, 1600));
        check("같은 글이 둘이면 이름표까지 같은 것", CoachMemo.where(t, c).length == 1 && CoachMemo.where(t, c)[0] == 1, "");
        c.add(box("다크 모드", "", "title", 60, 1700, 900, 1800));
        check("그래도 둘이면 누르지 않음", CoachMemo.where(t, c).length == 2, "");
        c.clear();
        c.add(box("", "다크 모드", "row", 0, 280, 1080, 420));
        c.add(box("다크 모드", "", "title", 60, 300, 900, 400));
        check("바깥 칸과 안쪽 글은 하나로", CoachMemo.where(t, c).length == 1, "");
        CoachStep.Cell e = box("다크 모드", "", "search", 0, 0, 1080, 100);
        e.edit = true;
        c.clear();
        c.add(e);
        check("글 넣는 칸에 적힌 같은 글은 단추가 아님", CoachMemo.where(t, c).length == 0, "");

        String[][] mv = {{"뒤로 가 줘", "back"}, {"뒤로", "back"}, {"이전 화면으로 돌아가", "back"}, {"홈으로 가 줘", "home"}, {"홈 화면", "home"}, {"최근 앱 보여 줘", "recents"}, {"알림창 내려 줘", "notifications"}, {"빠른 설정 열어 줘", "quick"},
                {"아래로 좀 내려 줘", "down"}, {"화면 내려 줘", "down"}, {"위로 올려 줘", "up"}, {"홈플러스 열어 줘", ""}, {"알림 다 읽어 줘", ""}, {"내려받기 폴더 열어 줘", ""}, {"뒤로가기 버튼 색 바꿔 줘", ""}, {"가격 내려 줘", ""}, {"홈쇼핑 켜 줘", ""}};
        for (String[] m : mv) check("바로 하는 동작 '" + m[0] + "' = " + (m[1].isEmpty() ? "아님" : m[1]), CoachMemo.quickMove(m[0]).equals(m[1]), CoachMemo.quickMove(m[0]));
        List<String[]> ap = java.util.Arrays.asList(new String[]{"com.google.android.youtube", "YouTube"}, new String[]{"com.google.android.apps.youtube.music", "YouTube Music"}, new String[]{"com.kakao.talk", "카카오톡"},
                new String[]{"com.nhn.android.nmap", "네이버 지도"}, new String[]{"com.nhn.android.search", "네이버"}, new String[]{"com.android.settings", "설정"}, new String[]{"com.a.music", "음악"});
        String[][] op = {{"유튜브 열어 줘", "com.google.android.youtube"}, {"유튜브 켜", "com.google.android.youtube"}, {"카톡 열어줘", "com.kakao.talk"}, {"네이버 지도 실행시켜 줘", "com.nhn.android.nmap"}, {"네이버 앱 열어 줄래", "com.nhn.android.search"}, {"설정 들어가 줘", "com.android.settings"},
                {"유튜브에서 뉴스 틀어 줘", ""}, {"음악 틀어 줘", ""}, {"네이버 메일 열어 줘", ""}, {"멜론 열어 줘", ""}, {"유튜브 열어서 뉴스 틀어 줘", ""}};
        for (String[] m : op) {
            String[] got = CoachMemo.openOnly(m[0], ap);
            check("바로 여는 앱 '" + m[0] + "' = " + (m[1].isEmpty() ? "아님" : m[1]), (got == null ? "" : got[0]).equals(m[1]), got == null ? "없음" : got[0]);
        }
    }

    private static void v135() {
        System.out.println("1.35 실제 예약 신청서 · 가게 주소로 바로 열기 · 시간표 기다리기");
        String mj = "문정송도갈비", d = "2026-12-29", t = "14:00";
        java.util.List<CoachStep.Cell> c = real(CoachScreens.CTR_NOTE);
        int size = c.size();
        CoachStep.tidy(c);
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < c.size(); i++) if (c.get(i).box) b.append(CoachStep.boxText(c, i)).append(" / ");
        check("쪼개진 '[필수]'와 글을 한 줄로 읽음", b.toString().contains("[필수] 베이비체어 필요하실 때에는 요청사항에 기재 부탁드립니다. /") && b.toString().contains("[필수] 개인정보 수집 및 이용 동의 /") && b.toString().contains("[선택] 미식 성향 정보 제3자 제공 동의 /") && c.size() == size, b);
        CoachBook.Req r = req(mj, d, t, 4);
        r.mem.shop = r.mem.sheet = r.mem.date = r.mem.people = r.mem.time = true;
        String a = form(r, 12, CoachScreens.CTR_IN, CoachScreens.CTR_IN2);
        check("로그인한 신청서: 유의사항 체크 → 아래로 → 확인 카드 한 장 → 필수 약관만 → 예약하기", a.equals("tick:[필수] 베이비체어 필요하실 때에는 요청사항에 기재 부탁드립니다. > down > down > sign:예약하기 > tick:[필수] 캐치테이블 이용 약관 동의 > tick:[필수] 개인정보 수집 및 이용 약관 동의 > tick:[필수] 취소 및 환불 정책 동의 > tick:[필수] 개인정보 제3자 제공 동의 > press:'예약하기' (신청서의 마지막 단추)"), a);
        check("선택 약관(마케팅)은 건드리지 않음", !r.mem.agree.toString().contains("마케팅") && !r.mem.signedBox.toString().contains("마케팅"), r.mem.agree);
        r = req(mj, d, t, 4);
        r.mem.shop = r.mem.sheet = r.mem.date = r.mem.people = r.mem.time = true;
        a = form(r, 4, CoachScreens.CTR_FORM);
        check("로그인 전 신청서: 이름·휴대폰·비밀번호를 적지 않고 바로 멈춤", a.startsWith("end:로그인이 안 되어 있어서") && CoachBook.outcome("❓ 예약불가: " + a.substring(4), 0, false).equals(CoachBook.LOGIN), a);
        r = req(mj, "2026-12-30", t, 4);
        r.mem.shop = r.mem.sheet = r.mem.date = r.mem.people = r.mem.time = true;
        a = form(r, 4, CoachScreens.CTR_IN);
        check("신청서의 날짜가 부탁한 날과 다르면 아무것도 누르지 않고 멈춤", a.startsWith("end:신청서에 '12월 29일"), a);
        // 가게 주소로 바로 연 화면
        r = req(mj, d, t, 4);
        c = real(CoachScreens.CTR_SHOP);
        CoachStep.tidy(c);
        CoachStep.Move m = CoachStep.next(r, c, 411, 850, r.mem, java.time.LocalDate.of(2026, 12, 23));
        check("가게 주소로 열린 화면에서 바로 '예약하기'", m != null && m.kind.equals("press") && c.get(m.cell).s().equals("예약하기"), m == null ? "모름" : m.kind + m.why);
        // 인원을 고르면 시간표가 비었다가 0.5초쯤 뒤에 새로 뜬다 (실제 사이트에서 잼)
        r = req(mj, "2026-12-24", "13:00", 4);
        r.mem.shop = r.mem.date = true;
        c = real(CoachScreens.CTW_TIME);
        CoachStep.tidy(c);
        java.time.LocalDate day = java.time.LocalDate.of(2026, 12, 23);
        r.mem.people = true;
        java.util.List<String> hm = new java.util.ArrayList<>();
        CoachStep.times(c, hm);
        r.mem.old2 = hm.toString();
        r.mem.choseAt = System.currentTimeMillis() + CoachStep.ahead;
        m = CoachStep.next(r, c, 932, 672, r.mem, day);
        String one = m == null ? "모름" : m.kind + ":" + m.why;
        check("고른 바로 뒤에는 앞의 시간표를 누르지 않음", !hm.isEmpty() && one.startsWith("wait:고른 것에 맞는"), hm + " " + one);
        java.util.List<CoachStep.Cell> none = new java.util.ArrayList<>();
        for (CoachStep.Cell x : c) if (!x.s().matches("오[전후] .*")) none.add(x);
        for (CoachStep.Cell x : none) x.up = -1;
        CoachStep.next(r, none, 932, 672, r.mem, day);
        check("시간표가 비는 것을 봄", r.mem.gap && r.mem.choseAt > 0, r.mem.gap + " " + r.mem.choseAt);
        m = CoachStep.next(r, c, 932, 672, r.mem, day);
        one = m == null ? "모름" : m.kind + ":" + m.why;
        check("새로 뜨면 (글이 같아도) 기다리지 않고 바로 시간을 고름", one.startsWith("choose:시간 ") || one.startsWith("end:오후 1시"), one);
    }

    /** 실제 캐치테이블의 '내일 방문이 맞으신가요?' 창 (사이트를 보기만 해서 읽은 칸 그대로). */
    private static final String[] ASKING = {"내일 방문이 맞으신가요?@0,630,2452,1848*", "|내일 방문이 맞으신가요?@596,630,1856,1848", "내일 방문이 맞으신가요?@648,677,1104,732", "방문 일정을 다시 한번 확인해 주세요.@648,843,1803,893",
            "문정송도갈비@704,1013,1748,1082", "문정 · 육류,고기요리@704,1092,1748,1134", "12.24(목)@896,1292,1025,1328", "오후 1:00@1164,1292,1288,1328", "4@1467,1292,1487,1328", "명@1487,1292,1515,1328",
            "당일취소 및 노쇼는 레스토랑뿐만 아니라 다른 고객님께도 피해가 될 수 있으므로 신중히 예약 부탁드립니다 :)@648,1465,1803,1565", "취소@648,1670,1213,1796*", "확인@1239,1670,1803,1796*"};

    /** 그 창에서 drop 에 든 글로 시작하는 칸을 뺀 것 (폰이 못 읽은 것). */
    private static java.util.List<CoachStep.Cell> asking(String people, String... drop) {
        StringBuilder b = new StringBuilder();
        for (String x : ASKING) {
            boolean out = false;
            for (String d : drop) out |= x.startsWith(d + "@");
            if (!out) b.append(b.length() == 0 ? "" : ";;").append(x.startsWith("4@") ? people + x.substring(1) : x);
        }
        java.util.List<CoachStep.Cell> c = real(b.toString());
        CoachStep.tidy(c);
        return c;
    }

    private static String look(CoachBook.Req r, java.util.List<CoachStep.Cell> c, int ms) {
        CoachStep.ahead += ms;
        CoachStep.Move m = CoachStep.next(r, c, 2452, 1980, r.mem, java.time.LocalDate.of(2026, 12, 23));
        return m == null ? "모름" : m.kind + (m.cell < 0 ? "" : ":" + (c.get(m.cell).s().isEmpty() ? "글자 없는 단추" : c.get(m.cell).s())) + (m.held ? " (자리만)" : "") + (m.ask ? " (카드)" : "");
    }

    private static CoachBook.Req chosen(int people) {
        CoachBook.Req r = req("문정송도갈비", "2026-12-24", "13:00", people);
        r.kind = "catch";
        r.here = r.fast = true;
        r.mem.shop = r.mem.reserve = r.mem.sheet = r.mem.people = r.mem.date = r.mem.time = r.mem.preset = true;
        r.mem.after = 7;
        return r;
    }

    private static void v136asking() {
        System.out.println("1.36 '내일 방문이 맞으신가요?' 창 (찰스님 영상 13:22 — 창이 떠 있는데 [확인]을 안 누르고 가게 이름을 누른 뒤 '생각하는 중'에서 멈춤)");
        CoachBook.Req r = chosen(4);
        String a = look(r, asking("4"), 300);
        check("다 읽히면 바로 [확인] (카드 없이 — 자리만 잡고 신청서를 엶)", a.equals("press:확인 (자리만)"), a);
        for (String[] lost : new String[][]{{"4", "명"}, {"오후 1:00"}, {"12.24(목)"}, {"12.24(목)", "오후 1:00", "4", "명"}, {"문정송도갈비"}, {"문정송도갈비", "4", "명"}}) {
            String what = String.join("·", lost);
            r = chosen(4);
            java.util.List<CoachStep.Cell> c = asking("4", lost);
            a = look(r, c, 0) + " > " + look(r, c, 300) + " > " + look(r, c, 400) + " > " + look(r, c, 400);
            boolean only = lost.length == 1 && lost[0].equals("문정송도갈비");
            check("'" + what + "'을(를) 못 읽어도 1초 안에 [확인] (가게 이름을 누르지 않음)", a.startsWith(only ? "press:확인 (자리만)" : "wait > wait > wait > press:확인 (자리만)"), a + " " + r.note);
            if (only) continue;
            r = chosen(4);
            a = look(r, c, 0);
            for (String x : ASKING) r.mem.deep.add(x.substring(0, x.lastIndexOf('@')).replace("|", ""));
            a += " > " + look(r, c, 250);
            check("안 보인다고 표시된 글에서 찾으면 바로 [확인]: " + what, a.equals("wait > press:확인 (자리만)") && r.mem.lost.isEmpty(), a + " " + r.mem.lost);
        }
        r = chosen(4);
        java.util.List<CoachStep.Cell> two = asking("2");
        a = look(r, two, 0) + " > " + look(r, two, 400);
        check("창에 2명으로 나오면 취소하고 다시 고름 (실제 사이트에서 일곱 번에 한 번)", a.equals("wait > tap:취소") && !r.mem.people && !r.mem.date && !r.mem.time && !r.mem.preset, a + " " + r.mem.people + r.mem.preset);
        r = chosen(4);
        java.util.List<CoachStep.Cell> hid = asking("4", "4", "명");
        r.mem.deep.addAll(java.util.Arrays.asList("내일 방문이 맞으신가요?", "12.24(목)", "오후 1:00", "2", "명", "취소", "확인"));
        a = look(r, hid, 0) + " > " + look(r, hid, 400);
        check("안 보인다고 표시된 글이 2명이면 [확인]을 누르지 않음", a.equals("wait > tap:취소"), a);
        r = chosen(4);
        java.util.List<CoachStep.Cell> no = asking("4", "확인");
        a = look(r, no, 0) + " > " + look(r, no, 900) + " > " + look(r, no, 900) + " > " + look(r, no, 900) + " > " + look(r, no, 900);
        check("[확인]이 아예 안 읽히면 눌러 달라고 부탁, 그래도면 멈춤 (다른 곳은 안 누름)", a.equals("wait > wait > wait > help > end:내일 방문이 맞으신가요?"), a);
        r = chosen(4);
        no.add(cell("", 1239, 1670, 1803, 1796, true));
        a = look(r, no, 0);
        check("글자를 못 읽어도 [취소]와 나란한 하나뿐인 단추면 [확인]", a.equals("press:글자 없는 단추 (자리만)"), a);
        no.add(cell("", 1239, 1670, 1803, 1796, true));
        r = chosen(4);
        check("그런 단추가 둘이면 모름으로 두고 기다림", look(r, no, 0).equals("wait"), "");
        r = chosen(4);
        java.util.List<CoachStep.Cell> ok = asking("4");
        a = look(r, ok, 0) + " > " + look(r, ok, 500) + " > " + look(r, ok, 1500) + " > " + look(r, ok, 1000) + " > " + look(r, ok, 1000) + " > " + look(r, ok, 2000) + " > " + look(r, ok, 100);
        check("눌렀는데 창이 그대로면 기다렸다 한 번 더, 그래도면 부탁, 그다음에 멈춤", a.equals("press:확인 (자리만) > wait > wait > press:확인 (자리만) > wait > help:확인 > end:내일 방문이 맞으신가요?"), a);
        r = chosen(4);
        r.now = r.place = "가온비스트로";
        a = look(r, asking("4"), 0);
        check("창에 적힌 가게가 다르면 확인 카드", a.equals("press:확인 (카드)") && r.note.contains("문정송도갈비"), a + r.note);
        check("창이 떠 있는 동안에는 뒤의 가게를 누를 곳으로 보지 않음", CoachStep.asking(asking("4")) == 0 && CoachStep.asking(real("문정송도갈비@60,100,300,140*")) < 0, "");

        // 주소로 연 창: 날짜·인원이 이미 골라져 있고, 찰스님 폰에서는 골라진 표시가 안 읽힌다
        java.util.List<CoachStep.Cell> s = real(CoachScreens.CTW_TIME);
        CoachStep.tidy(s);
        for (CoachStep.Cell x : s) if (x.box || x.radio || x.on) x.on = x.box = x.radio = false;
        r = req("문정송도갈비", "2026-12-24", "13:00", 4);
        r.kind = "catch";
        r.fast = true;
        r.mem.shop = r.mem.preset = true;
        java.time.LocalDate day = java.time.LocalDate.of(2026, 12, 23);
        CoachStep.Move p = CoachStep.next(r, s, 932, 672, r.mem, day), q = CoachStep.next(r, s, 932, 672, r.mem, day);
        check("인원은 짧게 한 번, 날짜는 다시 누르지 않고 바로 시간 (영상에서는 여기서 14초를 기다림)", p != null && p.kind.equals("choose") && p.why.equals("인원 4명") && p.max > 0 && p.max <= 300 && q != null && q.why.startsWith("시간 오후 1시"), (p == null ? "" : p.why + p.max) + " > " + (q == null ? "" : q.why));
        // 확인 창에 2명으로 나온 뒤: 이미 골라진 4명은 눌러도 소용없으니 옆 인원을 눌렀다가 다시
        for (boolean lit : new boolean[]{false, true}) {
            r = req("문정송도갈비", "2026-12-24", "13:00", 4);
            r.kind = "catch";
            r.mem.shop = r.mem.reserve = r.mem.sheet = true;
            r.mem.shake = 1;
            for (CoachStep.Cell x : s) if (x.s().equals("4명")) x.on = lit;
            p = CoachStep.next(r, s, 932, 672, r.mem, day);
            String one = p == null ? "모름" : p.kind + ":" + s.get(p.cell).s() + " " + p.max;
            for (CoachStep.Cell x : s) if (x.s().equals("4명")) x.on = false;
            q = CoachStep.next(r, s, 932, 672, r.mem, day);
            check("확인 창에 다른 인원이 나왔으면 옆 인원을 눌렀다가 다시 4명 (골라진 표시가 " + (lit ? "보임" : "안 보임") + ")", one.matches("choose:[35]명 \\d+") && q != null && q.why.equals("인원 4명") && r.mem.shake == 0, one + " > " + (q == null ? "모름" : q.why));
        }
        r = req("문정송도갈비", "2026-12-24", "13:00", 4);
        r.kind = "catch";
        r.mem.shop = r.mem.reserve = r.mem.sheet = true;
        r.mem.shake = 2;
        p = CoachStep.next(r, s, 932, 672, r.mem, day);
        check("날짜가 다르게 나왔으면 옆 날짜를 눌렀다가 다시", p != null && p.kind.equals("choose") && CoachStep.sameDate(s.get(p.cell).desc.isEmpty() ? s.get(p.cell).s() : s.get(p.cell).desc, java.time.LocalDate.of(2026, 12, 25), day), p == null ? "모름" : p.why);

        // 예약 창이 열린 앱이 있었으면 '전화로만'이라고 하지 않는다 (가짜 폰 race: 방금 예약한 가게를 "전화로만 받아요"라고 함)
        r = req("송도갈비 문정점", "2026-12-24", "13:00", 4);
        r.facts.put(CoachBook.fact("송도갈비 문정점", "map"), "온라인 예약은 없고 전화 예약만 받아요.");
        r.tel = "02-000-0000";
        check("온라인 예약을 받는 앱이 하나도 없을 때만 '전화로만'", CoachBook.failHead(r).contains("전화로만"), CoachBook.failHead(r));
        r.open = "캐치테이블";
        check("캐치테이블 예약 창이 열렸으면 '캐치테이블에서 받는 곳인데 끝까지 못 했어요'", !CoachBook.failHead(r).contains("전화로만") && CoachBook.failHead(r).contains("캐치테이블에서 예약을 받는 곳"), CoachBook.failHead(r));

        r.open = "";
        r.shut = "캐치테이블";
        check("가게가 보이는데 못 열었으면 '전화로만'이 아니라 그대로 말함", !CoachBook.failHead(r).contains("전화로만") && CoachBook.failHead(r).contains("눌러도 열리지 않아서"), CoachBook.failHead(r));

        // 눌러도 안 열리는 가게: 검색어마다 되풀이하지 않는다 (가짜 폰에서 2분)
        java.util.List<CoachStep.Cell> list = real(CoachScreens.CT_PINS);
        r = req("문정송도갈비", "2026-12-24", "13:00", 4);
        r.kind = "catch";
        r.query = "문정 송도갈비";
        r.searched = true;
        r.more.add("송도갈비 문정");
        r.mem.hits = r.mem.hitsAll = 3;
        q = CoachStep.next(r, list, 475, 750, r.mem, day);
        check("세 번 눌러도 안 열리면 다시 검색", q != null && q.kind.equals("requery") && q.why.startsWith("가게를 세 번"), q == null ? "모름" : q.kind + " " + q.why);
        r.mem = new CoachStep.Mem();
        r.mem.hits = 2;
        r.mem.hitsAll = 5;
        r.more.clear();
        q = CoachStep.next(r, list, 475, 750, r.mem, day);
        String help = q == null ? "모름" : q.kind + " " + q.why;
        q = CoachStep.next(r, list, 475, 750, r.mem, day);
        check("모두 다섯 번이면 한 번 눌러 달라고 하고, 그래도면 그만", help.startsWith("help '문정송도갈비") && q != null && q.kind.equals("end") && q.why.contains("열리지 않음"), help + " > " + (q == null ? "모름" : q.kind + " " + q.why));
        check("눌러 주셨는지: 같은 목록이면 아직, 가게 화면이면 넘어감", !CoachStep.opened(list, list, 750) && CoachStep.opened(list, real(CoachScreens.CT_SHOP), 750), "");

        r = req("문정송도갈비", "2026-12-24", "20:30", 4);
        r.kind = "catch";
        r.mem.shop = r.mem.preset = r.mem.people = true;
        q = CoachStep.next(r, s, 932, 672, r.mem, day);
        check("그 시간이 시간표에 없으면 주소를 믿지 않고 날짜부터 고름", q != null && q.why.startsWith("날짜 12월 24일") && !r.mem.preset, q == null ? "모름" : q.why);
        r = req("문정송도갈비", "2026-12-24", "13:00", 4);
        r.kind = "catch";
        r.mem.shop = r.mem.preset = true;
        String shop = "|뒤로@638,26,722,110*;;|홈@743,26,827,110*;;|북마크@1625,26,1709,110*;;문정송도갈비@648,835,975,929;;4.5 리뷰 275개@648,929,1023,992*;;메뉴@850,1100,998,1180*;;매장정보@1453,1100,1602,1180*;;%s@648,1400,1803,1460*;;전화@753,1694,869,1815*;;예약하기@890,1687,1814,1823*";
        CoachStep.next(r, real(String.format(shop, "내일 (목) · 4명")), 2452, 1980, r.mem, day);
        boolean keep = r.mem.preset;
        r = req("문정송도갈비", "2026-12-24", "13:00", 4);
        r.kind = "catch";
        r.mem.shop = r.mem.preset = true;
        q = CoachStep.next(r, real(String.format(shop, "오늘 (수) · 2명")), 2452, 1980, r.mem, day);
        check("가게 화면의 요약 칸이 부탁과 다르면 주소가 안 먹은 것", !r.mem.preset && (keep || !java.time.LocalDate.now().equals(day)), keep + " " + r.mem.preset + (q == null ? "" : q.why));
    }

    // ---------- 1.36 예약 취소를 폰이 직접 ----------

    private static final java.time.LocalDate D23 = java.time.LocalDate.of(2026, 12, 23);

    /** 캐치테이블 '마이다이닝 → 나의 예약' (카드 하나가 한 글로 읽힌다). */
    private static java.util.List<CoachStep.Cell> mine(String... cards) {
        java.util.List<String> l = new java.util.ArrayList<>(java.util.Arrays.asList("마이다이닝@400,90,680,150", "나의 예약@60,200,300,260*+", "나의 알림@400,200,640,260*", "방문예정@60,300,240,360*+", "방문완료@300,300,480,360*", "취소/노쇼@540,300,720,360*"));
        int y = 420;
        for (String c : cards) {
            l.add("D-1예약@60," + y + ",200," + (y + 40));
            l.add(c + "@60," + (y + 60) + ",1020," + (y + 300) + "*");
            l.add("캘린더 추가@60," + (y + 320) + ",520," + (y + 390) + "*");
            l.add("초대장 보내기@560," + (y + 320) + ",1020," + (y + 390) + "*");
            y += 430;
        }
        return cs(l);
    }

    private static final String SONGDO = "문정송도갈비 문정송도갈비 문정 · 육류,고기요리 2026.12.24 (목) · 오후 1:00 · 4명", HANU = "가나한우 가나한우 강남 · 육류,고기요리 2026.12.26 (토) · 오후 7:00 · 2명";

    private static java.util.List<CoachStep.Cell> resv(String shop, String when, String... more) {
        java.util.List<String> l = new java.util.ArrayList<>(java.util.Arrays.asList("이전@20,90,100,170*", "방문예정@440,90,640,150", shop + "@60,300,600,360", when + "@60,400,900,450"));
        l.addAll(java.util.Arrays.asList(more));
        return cs(l);
    }

    private static final String[] DOCK = {"취소@60,2150,500,2250*", "변경@560,2150,1020,2250*"};

    private static String kinds(CoachBook.Req r, java.util.List<CoachStep.Cell> c, CoachCancel.Mem m, long from, int n, int step) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < n; i++) {
            CoachCancel.Move v = CoachCancel.next(r, c, 1080, 2300, m, D23, from + (long) i * step);
            String k = v == null ? "없음" : v.kind;
            if (!b.toString().endsWith(k + " ")) b.append(k).append(' ');
            if (v != null && CoachCancel.END.equals(v.kind)) break;
        }
        return b.toString().trim();
    }

    private static CoachBook.Req undoReq(String place, String date, String time, int people) {
        CoachBook.Req r = req(place, date, time, people);
        r.cancel = true;
        r.kind = "catch";
        r.said = "취소해줘";
        return r;
    }

    private static void v136cancel() {
        System.out.println("1.36 예약 취소를 폰이 직접 끝까지 (기록 12:53 \"예약은 하는데 취소를못하네\")");
        CoachBook.Req r = undoReq("문정송도갈비", "2026-12-24", "13:00", 4);
        CoachCancel.Mem m = r.undo;
        java.util.List<CoachCancel.Item> its = CoachCancel.items(mine(SONGDO, HANU), 1080, 2300, D23);
        check("한 글로 읽히는 카드에서 가게·날짜·시간·인원", its.size() == 2 && its.get(0).label().contains("「문정송도갈비」") && its.get(0).date.equals(D23.plusDays(1)) && its.get(0).time.equals("13:00") && its.get(0).people == 4
                && its.get(1).name.equals("가나한우") && its.get(1).time.equals("19:00"), its.size() + " " + (its.isEmpty() ? "" : its.get(0).label()));
        CoachCancel.Move v = CoachCancel.next(r, mine(SONGDO, HANU), 1080, 2300, m, D23, 1000);
        check("목록에서 그 예약을 누름", v.kind.equals(CoachCancel.TAP) && mine(SONGDO, HANU).get(v.cell).s().equals(SONGDO), v.kind + " " + v.why);
        java.util.List<CoachStep.Cell> page = resv("문정송도갈비", "2026.12.24 (목) · 오후 1:00 · 4명", DOCK);
        v = CoachCancel.next(r, page, 1080, 2300, m, D23, 2000);
        check("상세의 [취소] (아직 되돌릴 수 있는 누르기)", v.kind.equals(CoachCancel.TAP) && page.get(v.cell).s().equals("취소"), v.kind + " " + v.why);
        String[] w1 = {"예약을 취소하시겠어요?@60,900,900,970", "문정송도갈비@60,1000,500,1050", "2026.12.24 (목) · 오후 1:00 · 4명@60,1060,900,1110", "예약금 결제가 없는 예약입니다.@60,1300,900,1350", "예약 유지@60,1820,500,1920*", "예약 취소@560,1820,1020,1920*"};
        java.util.List<CoachStep.Cell> ask = resv("문정송도갈비", "2026.12.24 (목) · 오후 1:00 · 4명", w1);
        v = CoachCancel.next(r, ask, 1080, 2300, m, D23, 3000);
        String card = CoachCancel.cardText(r, m, ask, D23);
        check("되돌릴 수 없는 누르기 앞에는 늘 확인 카드", v.kind.equals(CoachCancel.CARD) && card.contains("문정송도갈비") && card.contains("오후 1시 4명") && card.contains("되돌릴 수 없어요") && !card.contains("다름"), v.kind + " " + card);
        m.ok = true;
        v = CoachCancel.next(r, ask, 1080, 2300, m, D23, 4000);
        check("승인받으면 [예약 취소]", v.kind.equals(CoachCancel.FINAL) && ask.get(v.cell).s().equals("예약 취소") && v.level == 1, v.kind + " " + v.level);
        r.pressed = 1;
        String[] w2 = {"취소 사유를 선택해주세요.@60,900,900,970", "단순히 마음이 바뀌었어요.@140,1050,900,1100*", "다른 레스토랑을 예약했어요.@140,1150,900,1200*", "예약 날짜나 시간을 변경하고 싶어요.@140,1250,900,1300*", "뒤로가기@60,1820,500,1920*", "선택 완료@560,1820,1020,1920*"};
        java.util.List<CoachStep.Cell> why = cs(w2);
        v = CoachCancel.next(r, why, 1080, 2300, m, D23, 4900);
        check("1.44 사유 창이 멈췄는지 한 번 더 보고", v.kind.equals(CoachCancel.WAIT), v.kind);
        v = CoachCancel.next(r, why, 1080, 2300, m, D23, 5000);
        check("까닭을 고르고", v.kind.equals(CoachCancel.PICK) && why.get(v.cell).s().startsWith("단순히"), v.kind + " " + v.why);
        v = CoachCancel.next(r, why, 1080, 2300, m, D23, 6000);
        check("[선택 완료]가 정말 취소되는 누르기", v.kind.equals(CoachCancel.FINAL) && v.level == 2, v.kind + " " + v.level);
        r.pressed = 2;
        check("목록에서 빠졌으면 끝", kinds(r, mine(HANU), m, 7000, 20, 300).endsWith("end") && m.code.equals(CoachCancel.DONE), m.code + " " + m.text);

        // 승인 없이는 어떤 창에서도 마지막 단추를 누르지 않는다
        String[] w3 = {"정말 취소하시겠어요?@60,900,900,970", "아니요@60,1820,500,1920*", "네, 취소할게요@560,1820,1020,1920*"};
        String[] w4 = {"취소/환불 규정 안내@60,300,900,360", "취소 수수료 없이 취소 가능합니다.@60,500,900,550", "취소사유@60,900,900,950", "예약 취소@60,2100,1020,2200*"};
        boolean never = true;
        for (String[] w : new String[][]{w1, w2, w3, w4}) {
            CoachBook.Req q = undoReq("문정송도갈비", "2026-12-24", "13:00", 4);
            String k = kinds(q, cs(w), q.undo, 0, 40, 400);
            CoachBook.Req in = undoReq("문정송도갈비", "2026-12-24", "13:00", 4); // 그 예약의 상세에서 연 창
            in.undo.detail = true;
            String k2 = kinds(in, cs(w), in.undo, 0, 40, 400);
            never &= !k.contains(CoachCancel.FINAL) && !k2.contains(CoachCancel.FINAL) && k2.startsWith(CoachCancel.CARD);
        }
        check("승인 전에는 마지막 단추를 절대 안 누름 (창 네 가지)", never, "");
        // 돈이 나가는 취소는 승인해도 누르지 않고 넘긴다
        CoachBook.Req fee = undoReq("문정송도갈비", "2026-12-24", "13:00", 4);
        fee.undo.ok = true;
        v = CoachCancel.next(fee, cs("예약을 취소하시겠어요?@60,900,900,970", "지금 취소 시, 수수료 10,000원이 결제됩니다.@60,1100,1000,1150", "예약 유지@60,1820,500,1920*", "예약 취소@560,1820,1020,1920*"), 1080, 2300, fee.undo, D23, 1000);
        check("수수료가 결제되는 취소는 누르지 않음", v.kind.equals(CoachCancel.END) && fee.undo.code.equals(CoachCancel.FEE) && v.why.contains("10,000원"), v.kind + " " + fee.undo.code + " " + v.why);
        check("수수료 글 가려 읽기", CoachCancel.charge("취소 수수료 없이 취소 가능합니다.").isEmpty() && !CoachCancel.charge("지금 취소 시, 수수료가 부과됩니다.").isEmpty() && CoachCancel.charge("예약금 결제가 없는 예약입니다.").isEmpty()
                && !CoachCancel.loss("예약금의 50%만 환불됩니다").isEmpty() && !CoachCancel.free("예약금 결제가 없는 예약입니다.").isEmpty(), CoachCancel.charge("지금 취소 시, 수수료가 부과됩니다."));
        // 다른 예약의 화면이면 취소로 가지 않는다
        CoachBook.Req o = undoReq("문정송도갈비", "2026-12-24", "13:00", 4);
        java.util.List<CoachStep.Cell> other = resv("가나한우", "2026.12.26 (토) · 오후 7:00 · 2명", DOCK);
        v = CoachCancel.next(o, other, 1080, 2300, o.undo, D23, 0);
        check("다른 예약의 상세면 [취소]를 안 누름", !v.kind.equals(CoachCancel.TAP) && (v.kind.equals(CoachCancel.OPEN) || v.kind.equals(CoachCancel.BACK)), v.kind + " " + v.why);
        java.util.List<CoachStep.Cell> wrong = cs("예약을 취소하시겠어요?@60,900,900,970", "가나한우@60,1000,500,1050", "2026.12.26 (토) · 오후 7:00 · 2명@60,1060,900,1110", "예약 유지@60,1820,500,1920*", "예약 취소@560,1820,1020,1920*");
        v = CoachCancel.next(o, wrong, 1080, 2300, o.undo, D23, 9000);
        check("다른 예약의 취소 창이면 [예약 유지]", v.kind.equals(CoachCancel.TAP) && wrong.get(v.cell).s().equals("예약 유지"), v.kind + " " + v.why);
        // 여러 개·없음
        CoachBook.Req any = undoReq("", "", "", 0);
        check("어느 예약인지 모르면 여쭙기", kinds(any, mine(SONGDO, HANU), any.undo, 0, 3, 300).equals(CoachCancel.WHICH) && any.undo.choices.size() == 2 && CoachCancel.whichText(any.undo.choices, "캐치테이블").contains("2) 「가나한우」"), any.undo.choices.size() + "");
        CoachBook.Req gone = undoReq("문정송도갈비", "2026-12-24", "13:00", 4);
        check("목록에 없으면 없다고 (다른 것을 누르지 않음)", kinds(gone, mine(HANU), gone.undo, 0, 60, 300).equals("wait down wait end") || gone.undo.code.equals(CoachCancel.GONE), kinds(gone, mine(HANU), gone.undo, 30_000, 3, 300) + " " + gone.undo.code);
        CoachBook.Req late = undoReq("문정송도갈비", "2026-12-25", "", 0);
        check("같은 가게의 다른 날짜만 있으면 여쭙기", kinds(late, mine(SONGDO), late.undo, 0, 60, 300).endsWith(CoachCancel.WHICH) && CoachCancel.whichText(late.undo.choices, "캐치테이블").contains("이걸 취소할까요?"), "");
        java.util.List<CoachCancel.Item> two = CoachCancel.items(mine(SONGDO, HANU), 1080, 2300, D23), one = CoachCancel.items(mine(SONGDO), 1080, 2300, D23);
        check("고르신 답", CoachCancel.pick("첫 번째", two, D23) == 0 && CoachCancel.pick("2", two, D23) == 1 && CoachCancel.pick("26일 거", two, D23) == 1 && CoachCancel.pick("가나한우", two, D23) == 1 && CoachCancel.pick("음", two, D23) == -1
                && CoachCancel.pick("응", one, D23) == 0 && CoachCancel.pick("아니", one, D23) == -1, CoachCancel.pick("26일 거", two, D23) + "");
        // [취소]가 없는 상세
        CoachBook.Req nb = undoReq("문정송도갈비", "2026-12-24", "13:00", 4);
        CoachCancel.next(nb, mine(SONGDO), 1080, 2300, nb.undo, D23, 0);
        String k = kinds(nb, resv("문정송도갈비", "2026.12.24 (목) · 오후 1:00 · 4명"), nb.undo, 1000, 40, 300);
        check("[취소]가 없으면 기다리고 내려 본 뒤 그렇다고 말함", k.equals("wait down end") && nb.undo.code.equals(CoachCancel.FAILED) && nb.undo.text.contains("[취소] 단추가 없어요"), k + " " + nb.undo.text);
        // 앱이 안 된다고 함
        CoachBook.Req no = undoReq("문정송도갈비", "2026-12-24", "13:00", 4);
        no.undo.ok = true;
        no.pressed = 2;
        v = CoachCancel.next(no, cs("예약을 취소할 수 없습니다.@60,900,900,970", "방문 1시간 전부터는 취소할 수 없어요.@60,1000,900,1050", "확인@60,1820,1020,1920*"), 1080, 2300, no.undo, D23, 0);
        check("취소가 안 된다고 하면 그 까닭 그대로", v.kind.equals(CoachCancel.END) && no.undo.code.equals(CoachCancel.FAILED) && v.why.contains("취소할 수 없"), v.kind + " " + v.why);
        // 말과 기록
        check("무엇인지 말하지 않은 취소", CoachPc.bareCancel("취소해줘") && CoachPc.bareCancel("방금 한 예약 취소") && CoachPc.bareCancel("이거 취소해줘.") && CoachPc.CANCEL.equals(CoachPc.pcTask("예약 취소해줘")) && CoachPc.CANCEL.equals(CoachPc.pcTask("방금 예약 취소해 줘")) && !CoachPc.bareCancel("송도갈비 예약 취소해줘") && !CoachPc.bareCancel("알람 취소해줘"), "");
        check("취소하라는 말을 뺀 나머지", CoachCancel.plain("송도갈비 예약 취소해줘").equals("송도갈비") && CoachCancel.plain("취소해줘").isEmpty(), CoachCancel.plain("송도갈비 예약 취소해줘"));
        java.util.List<CoachPc.Booking> log = new java.util.ArrayList<>();
        long t0 = 1_800_000_000_000L, day = 24 * 3600_000L;
        log.add(bk("문정송도갈비", "2026-12-24", "13:00", 4, t0 - day));
        log.add(bk("가나한우", "2026-12-26", "19:00", 2, t0 - day + 1000));
        check("말한 가게의 예약", "문정송도갈비".equals(placeOf(CoachPc.target("송도갈비 예약 취소해줘", log, D23, t0))) && "가나한우".equals(placeOf(CoachPc.target("26일 예약 취소해줘", log, D23, t0))), placeOf(CoachPc.target("26일 예약 취소해줘", log, D23, t0)));
        check("둘인데 말이 없으면 여쭙기 (모름)", CoachPc.target("취소해줘", log, D23, t0) == null, "");
        log.add(bk("다라식당", "2026-12-27", "18:00", 2, t0 - 60_000));
        check("방금 예약했으면 그 예약", "다라식당".equals(placeOf(CoachPc.target("취소해줘", log, D23, t0))), placeOf(CoachPc.target("취소해줘", log, D23, t0)));
        CoachPc.Booking x = bk("다라식당", "2026-12-27", "18:00", 2, t0 - 30_000);
        x.kind = CoachPc.CANCEL;
        log.add(x);
        check("이미 취소한 예약은 다시 고르지 않음", CoachPc.live(log, D23).size() == 2 && !"다라식당".equals(placeOf(CoachPc.target("취소해줘", log, D23, t0))), CoachPc.live(log, D23).size() + "");
        CoachPc.Booking old = new CoachPc.Booking(); // 1.35 까지의 기록에는 이름표만 있다
        old.kind = CoachPc.RESERVE;
        old.label = "「문정송도갈비」 12월 24일(목) 오후 1시 4명 (캐치테이블)";
        old.at = java.time.LocalDate.of(2026, 12, 23).atTime(12, 52).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli();
        old.fill();
        check("옛 기록의 이름표에서 가게·날짜·시간", old.place.equals("문정송도갈비") && old.date.equals("2026-12-24") && old.time.equals("13:00") && old.people == 4 && old.app.equals("catch"), old.place + " " + old.date + " " + old.time + " " + old.people + " " + old.app);
    }

    private static CoachPc.Booking bk(String place, String date, String time, int people, long at) {
        CoachPc.Booking b = new CoachPc.Booking();
        b.kind = CoachPc.RESERVE;
        b.place = place;
        b.date = date;
        b.time = time;
        b.people = people;
        b.app = "catch";
        b.label = "「" + place + "」";
        b.at = at;
        return b;
    }

    private static String placeOf(CoachPc.Booking b) {
        return b == null ? "없음" : b.place;
    }

    // ---------- 1.36 예약이 끝난 것 알아보기 · 잘 찾아지는 말 · 신청서 옆 칸 ----------

    /** 1.36 눌러도 그대로인 단추: 다른 방법들과, 누른 것이 먹혔는지. */
    static java.util.List<CoachStep.Cell> list136(String mark, String ad, boolean cover, int cityTop) {
        java.util.List<CoachStep.Cell> c = cs(ad + "@60,120,1000,200*", "서울@460,280,620,360*", "흐림@460,384,620,440*", "@24,768,1056,962*", "부산@460,780,620,860*", mark + "@460,884,620,940*", "목록@0,2140,360,2340*", "지도@360,2140,720,2340*");
        for (CoachStep.Cell x : c) x.own = x.s().isEmpty() || x.t > 2000 || x.t < 200;
        c.get(4).up = c.get(5).up = 3; // 글은 줄 안에
        int d = cityTop - 768;
        for (int i = 3; i < 6; i++) {
            c.get(i).t += d;
            c.get(i).b += d;
        }
        if (cover) {
            c.addAll(cs("@0,0,1080,2340*", "새 기능을 만나 보세요@140,900,940,1000", "닫기@340,1200,740,1320*"));
            c.get(c.size() - 3).own = c.get(c.size() - 1).own = true;
        }
        return c;
    }

    static String why(java.util.List<CoachThink.Way> l) {
        StringBuilder b = new StringBuilder();
        for (CoachThink.Way w : l) b.append(b.length() == 0 ? "" : ",").append(w.why).append(w.node >= 0 ? "#" + w.node : w.mid ? "" : "@" + w.x + "," + w.y);
        return b.toString();
    }

    static void v136deaf() {
        System.out.println("1.36 처음 하는 일에서 버튼이 안 먹을 때 (찰스님 \"한번도 해본적없던걸 요청해도 할수있는 능력이 있는거야?\")");
        java.util.List<CoachStep.Cell> c = list136("흐림", "우산 특가", false, 768);
        String w = why(CoachThink.ways(c, 4, W, H, true, ""));
        check("가운데 칸: 조금 길게 → 줄의 왼쪽 → 오른쪽", w.equals("조금 길게@540,820,왼쪽 자리@168,820,오른쪽 자리@912,820"), w);
        w = why(CoachThink.ways(c, 4, W, H, true, "왼쪽 자리"));
        check("지난번에 된 방법이 맨 앞으로", w.startsWith("왼쪽 자리@168,820,조금 길게"), w);
        java.util.List<CoachStep.Cell> d = list136("흐림", "우산 특가", false, 768);
        CoachStep.Cell more = cs("더보기@860,780,1040,950*").get(0);
        more.own = true;
        more.up = 3;
        d.add(6, more);
        w = why(CoachThink.ways(d, 4, W, H, true, ""));
        check("줄 끝에 다른 단추('더보기')가 있으면 그 자리는 안 누름", w.contains("왼쪽 자리") && !w.contains("오른쪽 자리"), w);
        d = list136("흐림", "우산 특가", false, 768);
        CoachStep.Cell card = cs("@0,760,1080,970*").get(0);
        card.own = true;
        d.add(3, card);
        d.get(4).up = 3;
        d.get(5).up = d.get(6).up = 4;
        w = why(CoachThink.ways(d, 5, W, H, true, ""));
        check("감싸는 바깥 칸이 따로 있으면 그것부터", w.startsWith("바깥 칸#3,조금 길게"), w);
        w = why(CoachThink.ways(list136("흐림", "우산 특가", true, 768), 4, W, H, true, ""));
        check("화면을 덮은 막이 있으면 손가락으로는 아무 데도 안 누름", w.isEmpty(), w);
        check("덮은 막 뒤에 깔린 칸을 알아봄", CoachThink.behind(list136("흐림", "우산 특가", true, 768), 4) && !CoachThink.behind(c, 4), "");
        w = why(CoachThink.ways(list136("흐림", "우산 특가", false, 2180), 4, W, H, true, ""));
        check("아래 막대에 깔린 칸: 가운데로 옮기는 것부터, 막대는 안 누름", w.equals("화면 가운데로 옮겨서"), w);
        w = why(CoachThink.ways(list136("흐림", "우산 특가", false, 2180), 4, W, H, false, ""));
        check("넘길 수 없는 화면이면 막대를 누르느니 아무것도 안 함", w.isEmpty(), w);
        w = why(CoachThink.ways(c, 7, W, H, false, ""));
        check("아래에 붙박인 단추 자신은 조금 길게 눌러 볼 수 있음", w.startsWith("조금 길게@540,2240"), w);

        int[] band = CoachThink.band(c, 4, H);
        check("그대로 = 0", CoachThink.effect(c, list136("흐림", "우산 특가", false, 768), band) == 0, "");
        check("위의 광고 글만 저절로 바뀜 = 0", CoachThink.effect(c, list136("흐림", "제주 항공권", false, 768), band) == 0, "" + CoachThink.effect(c, list136("흐림", "제주 항공권", false, 768), band));
        check("누른 줄의 글이 바뀜(♥) = 1 → 또 누르지 않음", CoachThink.effect(c, list136("♥ 1", "우산 특가", false, 768), band) > 0, "");
        check("광고가 바뀌면서 누른 줄도 바뀌면 먹힌 것", CoachThink.effect(c, list136("♥ 1", "제주 항공권", false, 768), band) > 0, "");
        java.util.List<CoachStep.Cell> a = cs("좋아요 12@60,300,300,360*", "본문@60,500,1000,900", "댓글@60,1000,300,1060*", "공유@400,1000,600,1060*"), b = cs("좋아요 13@60,300,300,360*", "본문@60,500,1000,900", "댓글@60,1000,300,1060*", "공유@400,1000,600,1060*");
        check("다른 자리의 숫자가 하나 늘어도 먹힌 것", CoachThink.effect(a, b, CoachThink.band(a, 3, H)) == 1, "" + CoachThink.effect(a, b, CoachThink.band(a, 3, H)));
        a = cs("방금 전 10:21@60,300,300,360", "본문@60,500,1000,900", "공유@400,1000,600,1060*");
        b = cs("방금 전 10:22@60,300,300,360", "본문@60,500,1000,900", "공유@400,1000,600,1060*");
        check("시계는 세지 않음", CoachThink.effect(a, b, CoachThink.band(a, 2, H)) == 0, "");
        b = cs("방금 전 10:21@60,300,300,360", "본문@60,500,1000,900", "공유@400,1000,600,1060*", "링크를 복사했어요@100,2000,900,2080");
        check("'복사했어요' 알림이 뜨면 먹힌 것", CoachThink.effect(a, b, CoachThink.band(a, 2, H)) > 0, "");
        check("다른 화면이면 2", CoachThink.effect(c, cs("부산 · 9도@60,300,1000,400", "습도 40%@60,450,1000,600", "바람 3m/s@60,650,1000,800"), band) == 2, "");
        check("같은 글이 둘이면 가까운 것", CoachThink.near(cs("부산@0,100,100,200", "부산@0,900,100,1000"), "부산", 50, 940, 200) == 1, "");
        check("멀리 있는 같은 글은 그 단추가 아님", CoachThink.near(cs("부산@0,100,100,200"), "부산", 50, 940, 200) == -1, "");

        // 같은 쪽에서 같은 단추를 되풀이하는지 ('다음'으로 쪽을 넘기는 것은 되풀이가 아님)
        check("누른 줄의 글 하나와 위의 광고만 바뀜 = 같은 쪽 (스무 번 누르던 것)", CoachThink.stays(c, list136("♥ 1", "제주 항공권", false, 768)), "");
        check("인원 숫자만 바뀜 = 같은 쪽", CoachThink.stays(cs("인원@60,300,300,360", "3 명@400,300,600,360", "추가@700,300,800,360*"), cs("인원@60,300,300,360", "4 명@400,300,600,360", "추가@700,300,800,360*")), "");
        check("'다음'만 남고 본문이 다 바뀜 = 다른 쪽", !CoachThink.stays(cs("첫째 날@60,300,300,360", "경복궁@60,400,600,460", "광장시장@60,500,600,560", "남산@60,600,600,660", "다음@400,2000,700,2080*"),
                cs("둘째 날@60,300,300,360", "수원 화성@60,400,600,460", "행궁동@60,500,600,560", "광교@60,600,600,660", "다음@400,2000,700,2080*")), "");
        check("남은 글이 하나도 없으면 다른 쪽", !CoachThink.stays(cs("서울@0,100,100,200"), cs("부산@0,100,100,200")), "");

        // 지금까지 한 일 한 줄
        java.util.List<String> did = new java.util.ArrayList<>(java.util.Arrays.asList("날씨 열기", "'부산' 누름", "'부산' 누름", "아래로 넘김"));
        String line = CoachPolicy.didLine(did);
        check("지금까지 한 일을 순서대로, 되풀이는 ×로", line.contains("날씨 열기 → '부산' 누름 ×2 → 아래로 넘김"), line);
        check("한 일이 없으면 보내지 않음", CoachPolicy.didLine(new java.util.ArrayList<>()).isEmpty(), "");
        for (int i = 0; i < 40; i++) did.add("'아주 긴 이름의 단추 " + i + "' 누름");
        check("길어도 240자를 넘지 않고 가장 최근 것이 남음 (PC 가 한 줄을 240자에서 자름)", CoachPolicy.didLine(did).length() <= 240 && CoachPolicy.didLine(did).contains("단추 39"), CoachPolicy.didLine(did).length() + "");
        check("숫자만 바뀌는 단추의 되묻기에는 PC 의 되풀이 막기 말이 없음", !java.util.regex.Pattern.compile("\\(코치\\s*:[^)]*(?:다른\\s*방법|화면이\\s*바뀌지|2번\\s*했는데)").matcher(CoachPolicy.manyHint("인원 8명으로", "click '+'", 6)).find(), CoachPolicy.manyHint("인원 8명으로", "click '+'", 6));

        // 학습시키기: 인터넷 페이지로 된 앱 (기록 12:53:59 '취소해줘': 0단계)
        check("웹 앱이면 처음부터 말로도 된다고 알림", CoachPolicy.teachWebNote("캐치테이블").contains("말로 알려") && CoachPolicy.teachWebNote("").isEmpty(), "");
        check("알려 준 예시 그대로 말하면 설명으로 알아들음", CoachPolicy.looksLikeHint("예약 내역에서 그 가게를 누르고 취소를 눌러") && CoachPolicy.teachWebEnd("캐치테이블").contains("예약 내역에서 그 가게를 누르고 취소를 눌러"), "");

        // PC 가 답을 못 했다는 표시는 정해진 코드일 때만
        try {
            check("no_private_model (대화를 볼 수 있는 AI 가 없음) 도 답 못 함 — '다 했다'로 읽지 않는다", CoachPolicy.noAnswer(new org.json.JSONObject().put("ok", true).put("done", true).put("reason", "no_private_model").put("actions", new org.json.JSONArray())).equals("no_private_model"), "");
            check("no_model·bad_json 은 답 못 함", CoachPolicy.noAnswer(new org.json.JSONObject().put("ok", true).put("reason", "no_model")).equals("no_model") && CoachPolicy.noAnswer(new org.json.JSONObject().put("reason", "bad_json")).equals("bad_json"), "");
            check("사람 말로 적은 까닭은 모델이 답한 것", CoachPolicy.noAnswer(new org.json.JSONObject().put("reason", "로그인이 필요해요")).isEmpty(), "");
            org.json.JSONArray l = new org.json.JSONArray().put(new org.json.JSONObject().put("type", "type_text").put("text", "뉴스")).put(new org.json.JSONObject().put("type", "wait").put("ms", 300));
            java.util.List<CoachPolicy.Action> acts = CoachPolicy.actions(l);
            check("뒤에 '기다리기'가 붙어도 글 넣기가 마지막 할 일", acts.size() == 2 && acts.get(0).last && acts.get(1).at == 1, "");
        } catch (org.json.JSONException e) {
            check("PC 답 읽기", false, e.toString());
        }

        // 배운 길에 '된 방법'이 남는다
        CoachMemo.Act x = new CoachMemo.Act();
        x.type = "click";
        x.pkg = "com.example.sky";
        x.text = "부산";
        x.way = CoachThink.LEFT;
        try {
            check("된 방법이 저장됐다 돌아옴", CoachMemo.Act.of(new org.json.JSONObject(x.json().toString())).way.equals(CoachThink.LEFT), x.json().toString());
        } catch (org.json.JSONException e) {
            check("된 방법이 저장됐다 돌아옴", false, e.toString());
        }
    }

    private static void v136done() {
        System.out.println("1.36 예약이 끝난 것 알아보기·검색어·신청서 옆 칸 (기록 12:51~12:52)");
        CoachBook.Req r = req("문정송도갈비", "2026-12-24", "13:00", 4);
        r.before = "예약하기 | 신청서";
        String busy = "예약을 진행 중입니다. | 잠시만 기다려 주세요.";
        check("처리 중 표시만 있으면 아직", CoachBook.busy(busy) && !CoachBook.doneScreen(r, busy) && !CoachBook.doneScreen(r, busy + " | 예약 확정"), "");
        check("처리 중 표시가 남아 있어도 완료 창은 완료", CoachBook.doneScreen(r, busy + " | 예약을 완료했습니다 | 초대장을 보내 예약 정보를 공유해 주세요.") && CoachBook.doneScreen(r, busy + " | 예약이 완료되었습니다"), "");
        check("묻는 창은 완료가 아님", !CoachBook.doneScreen(r, "예약을 최종 확정하시겠어요? | 예약 확정") && !CoachBook.doneScreen(r, "예약을 신청하시겠어요?"), "");
        check("예약 목록에 그 예약이 있으면 된 것", CoachCancel.booked(r, mine(SONGDO), 1080, 2300, D23) == 1 && CoachCancel.booked(r, mine(HANU), 1080, 2300, D23) == -1 && CoachCancel.booked(r, mine(), 1080, 2300, D23) == 0
                && CoachCancel.booked(r, ctPage("문정 송도갈비", "문정송도갈비", "문정 · 육류,고기요리"), 1080, 2300, D23) == 0, CoachCancel.booked(r, mine(SONGDO), 1080, 2300, D23) + "");
        CoachBook.Req seven = req("문정송도갈비", "2026-12-24", "19:00", 4);
        check("시간이 다른 예약은 그 예약이 아님", CoachCancel.booked(seven, mine(SONGDO), 1080, 2300, D23) == -1, "");

        CoachBook.Req p = CoachBook.parse("내일 1시 4명 송도갈비문정점 예약해줘", null, D23);
        check("붙여 말한 이름을 가게와 지점으로", p.place.equals("송도갈비 문정점") && CoachBook.apart("한우명가강남역점").equals("한우명가 강남역점") && CoachBook.apart("홍콩반점").equals("홍콩반점") && CoachBook.apart("문정송도갈비").equals("문정송도갈비"), p.place);
        check("캐치테이블에서 잘 나오는 말부터", CoachBook.catchWords(p, p.place).toString().equals("[문정 송도갈비, 송도갈비 문정, 송도갈비 문정점, 송도갈비]"), CoachBook.catchWords(p, p.place).toString());
        CoachBook.Req st = CoachBook.parse("문정역 송도갈비 내일 1시 4명 예약해줘", null, D23);
        check("역 이름을 앞에 붙여 말해도", CoachBook.catchWords(st, st.place).get(0).equals("문정 송도갈비"), CoachBook.catchWords(st, st.place).toString());
        CoachBook.Req mt = CoachBook.parse("내일 7시 몽탄 2명 예약해줘", null, D23);
        check("이름만 말했으면 그대로", CoachBook.catchWords(mt, mt.place).toString().equals("[몽탄]"), CoachBook.catchWords(mt, mt.place).toString());
        check("같은 가게의 다른 표기", CoachMemo.same("송도갈비문정점", "송도갈비 문정역점") && CoachMemo.same("송도갈비 문정점", "문정송도갈비") && !CoachMemo.same("송도갈비문정점", "송도갈비 송파가락점"), "");

        // 넓은 화면에서는 검색 막대가 목록 높이에 있다: 막대의 글은 가게가 아니다
        String q = "문정역 송도갈비";
        java.util.List<CoachStep.Cell> only = cs(q + "@400,150,800,210*", "날짜@850,150,950,210*", "인원@980,150,1080,210*", "추천순@400,260,500,310*", "필터@520,260,600,310*", "지역@620,260,700,310*", "음식 종류@720,260,860,310*");
        check("검색 막대에 남은 말을 가게로 보지 않음", CoachStep.shopCells(only, q, q, 1080).isEmpty() && CoachStep.alike("송도갈비 문정역점", only, q, 1080).isEmpty(), CoachStep.alike("송도갈비 문정역점", only, q, 1080).toString());
        java.util.List<CoachStep.Cell> hit = ctPage("문정 송도갈비", "문정송도갈비", "문정 · 육류,고기요리");
        CoachStep.tidy(hit);
        check("찾은 말과 같은 이름의 진짜 가게는 알아봄", CoachStep.alike("송도갈비 문정점", hit, "문정 송도갈비", 2300).toString().equals("[문정송도갈비]") && CoachStep.regionOf("문정송도갈비", hit).equals("문정") && !CoachStep.shopCells(hit, "문정송도갈비", "문정 송도갈비", 2300).isEmpty(),
                CoachStep.alike("송도갈비 문정점", hit, "문정 송도갈비", 2300) + " " + CoachStep.regionOf("문정송도갈비", hit));

        // 눌렀는데 목록에 글이 더 붙어 화면이 달라짐 → 또 누르지 않고 잠깐 기다린다
        CoachBook.Req s = seekReq("문정송도갈비", "문정 송도갈비", true);
        CoachStep.Move a = CoachStep.next(s, hit, 1080, 2300, s.mem, D23);
        java.util.List<CoachStep.Cell> more = ctPage("문정 송도갈비", "문정송도갈비", "문정 · 육류,고기요리", "가나갈비", "문정 · 육류,고기요리");
        CoachStep.tidy(more);
        CoachStep.Move b = CoachStep.next(s, more, 1080, 2300, s.mem, D23);
        CoachStep.ahead += 1500;
        CoachStep.Move c = CoachStep.next(s, more, 1080, 2300, s.mem, D23);
        CoachStep.ahead -= 1500;
        check("누른 가게가 열리는 동안 또 누르지 않음, 안 열리면 다시", a.kind.equals(CoachStep.TAP) && b.kind.equals(CoachStep.WAIT) && c.kind.equals(CoachStep.TAP), a.kind + " " + b.kind + " " + c.kind);
        s.more.add("송도갈비 문정");
        java.util.List<CoachStep.Cell> lost = ctPage("문정 송도갈비", "가나갈비", "문정 · 육류,고기요리", "다라갈비", "가락 · 육류,고기요리");
        CoachStep.ahead += 3000;
        CoachStep.Move d = CoachStep.seek(s, lost, s.query, 2300, s.mem);
        CoachStep.ahead -= 3000;
        check("누른 가게가 안 열리고 목록에서도 사라짐 → 다른 말로 다시 검색", d != null && d.kind.equals(CoachStep.REQUERY), d == null ? "없음" : d.kind + " " + d.why);

        // 넓은 화면의 신청서: 옆 칸의 인스타그램·앱 받기 아이콘
        CoachBook.Req f = req("문정송도갈비", "2026-12-24", "13:00", 4);
        f.mem.time = f.mem.people = f.mem.date = f.mem.sheet = true;
        String[] side = {"@60,500,100,540*", "catchtable_official@110,500,300,540*", "@60,560,100,600*", "id1485193566@110,560,300,600*", "details?id=co.kr.catchtable.android@110,620,300,660*"};
        java.util.List<String> top = new java.util.ArrayList<>(java.util.Arrays.asList(side));
        top.addAll(java.util.Arrays.asList("예약 정보@360,120,600,170", "내일 (목) · 오후 1시 · 4명@360,190,900,240", "매장 유의사항@360,700,700,750", "[필수] 확인해주세요.@360,770,900,820", "예약하기@360,980,1080,1060*!"));
        CoachStep.Move m1 = CoachStep.next(f, cs(top), 1432, 1080, f.mem, D23);
        java.util.List<String> low = new java.util.ArrayList<>(java.util.Arrays.asList(side));
        low.addAll(java.util.Arrays.asList("[필수] 확인해주세요.@360,120,900,170", "@360,200,400,240*", "주차는 2시간 무료입니다.@420,200,900,240", "예약하기@360,980,1080,1060*!"));
        CoachStep.Move m2 = CoachStep.next(f, cs(low), 1432, 1080, f.mem, D23);
        check("넓은 화면: 옆 칸의 아이콘은 안 누르고 신청서의 꼭 확인할 칸을 체크", m1.kind.equals(CoachStep.DOWN) && m2.kind.equals(CoachStep.TICK) && m2.why.equals("주차는 2시간 무료입니다."), m1.kind + " " + m1.why + " → " + m2.kind + " " + m2.why);
        CoachBook.Req g = req("문정송도갈비", "2026-12-24", "13:00", 4); // 기록 그대로: 앞 화면의 맨 아래가 '[필수]' 묶음일 때 맨 앞의 이름 없는 아이콘
        g.mem.time = g.mem.people = g.mem.date = g.mem.sheet = true;
        CoachStep.next(g, cs(top), 1080, 2300, g.mem, D23);
        CoachStep.Move m3 = CoachStep.next(g, cs(top), 1080, 2300, g.mem, D23);
        check("보통 화면에서도 SNS 아이콘은 신청서의 칸이 아님", !m3.kind.equals(CoachStep.TICK), m3.kind + " " + m3.why);
    }

    private static void v134() {
        System.out.println("1.34 말한 지점만 (찰스님 기록 08:22 — 문정역점이 보이는데 송파가락점을 누르고 같은 질문을 두 번) · 말한 종류의 파일만");
        java.time.LocalDate day = java.time.LocalDate.of(2026, 12, 23);
        String[] u = CoachBook.unglue("송도갈비 문정역점육류,고기요리");
        check("이름에 붙은 업종을 뗌", u != null && u[0].equals("송도갈비 문정역점") && u[1].equals("육류,고기요리"), java.util.Arrays.toString(u));
        String bad = "";
        for (String x : new String[]{"송도갈비 문정역점", "문정역점심특선", "한일식당", "본점", "리뷰 1,415", "", "육류,고기요리", "서울 송파구 문정동 상세주소 열기"}) if (CoachBook.unglue(x) != null) bad += x + " ";
        check("붙은 업종이 없으면 그대로", bad.isEmpty() && CoachBook.unglue(null) == null, bad);
        java.util.List<CoachBook.Branch> l = CoachBook.branches("송도갈비", java.util.Arrays.asList("송도갈비 문정역점육류,고기요리", "서울 송파구 문정동 상세주소 열기", "송도갈비 송파가락점육류,고기요리", "서울 송파구 가락동 상세주소 열기"));
        check("붙은 글에서도 지점 두 곳", l.size() == 2 && l.get(0).name.equals("송도갈비 문정역점") && l.get(1).name.equals("송도갈비 송파가락점"), l.size());
        CoachBook.Req r = CoachBook.parse("내일 1시에 4명으로 문정역 송도갈비 예약", null, day);
        check("말한 지역의 지점만 맞음", CoachBook.fits(r, "송도갈비 문정역점육류,고기요리") && !CoachBook.fits(r, "송도갈비 송파가락점육류,고기요리") && CoachBook.fits(r, "송도갈비"), r.place + "/" + r.area);
        check("한 번 더 찾을 이름", CoachBook.areaQuery(r).equals("송도갈비 문정역점"), CoachBook.areaQuery(r));
        check("문정역점이 있으면 '못 찾음'이 아님", !CoachBook.areaMiss(r, l) && CoachBook.areaMiss(r, l.subList(1, 2)), "");
        check("검색창에 남은 말은 한 번만 뺌", CoachBook.noQuery(java.util.Arrays.asList("송도갈비 문정역점", "가", "송도갈비 문정역점"), "송도갈비 문정역점").equals(java.util.Arrays.asList("가", "송도갈비 문정역점")), "");
        // 같은 지역을 다시 말하면 되묻지 않고 다시 찾는다
        r.asked.add(l.get(1));
        String how = CoachBook.follow("문정역에 있어", r, day);
        check("'문정역에 있어' = 거기 있다니까 (송파가락점을 고른 것이 아님)", CoachBook.AGAIN.equals(how) && !r.picked, how + " " + r.place);
        // 화면: 목록 → 가게
        r = CoachBook.parse("내일 1시에 4명으로 문정역 송도갈비 예약", null, day);
        r.searched = true;
        r.now = r.place;
        String go = walk(r, W, H, NV_TOP + NV_A + ";;" + NV_B, NV_TOP + NV_A + ";;" + NV_B, NV_TOP + NV_A + ";;" + NV_B);
        check("목록: 문정역점을 누르고, 늦게 열려도 송파가락점은 안 누름", go.startsWith("tap:송도갈비 문정역점 > wait > wait") && !go.contains("송파가락점"), go);
        r = CoachBook.parse("내일 1시에 4명으로 문정역 송도갈비 예약", null, day);
        r.searched = true;
        r.now = r.place;
        go = walk(r, W, H, NV_TOP + NV_B);
        check("다른 지점만 보이면 누르지 않음", !go.contains("tap:송도갈비 송파가락점"), go);
        r = CoachBook.parse("내일 1시에 4명으로 문정역 송도갈비 예약", null, day);
        r.searched = true;
        r.now = r.place;
        go = walk(r, W, H, NV_TOP + NV_A);
        check("카드 하나뿐인 목록을 가게 화면으로 보지 않음", go.startsWith("tap:송도갈비 문정역점"), go);
        java.util.List<CoachStep.Cell> c1 = real(NV_TOP + NV_A), c2 = real(NV_SHOP);
        CoachStep.tidy(c1);
        CoachStep.tidy(c2);
        check("탭이 있으면 가게 화면, 없으면 목록 카드", CoachStep.card(c1, "송도갈비", H) && !CoachStep.card(c2, "송도갈비", H) && CoachStep.tabs(c2, H) >= 5 && CoachStep.tabs(c1, H) == 0, CoachStep.tabs(c2, H));
        // 말한 종류의 파일만
        java.util.List<CoachPolicy.FileRow> rows = rowsOf("앱-1.2.apk", "앱-1.2 (1).apk", "안내문.pdf", "안내문 (1).pdf", "영상.mp4", "영상 (2).mp4");
        String said = "중복된 apk파일 삭제";
        check("'중복된 apk파일'이면 APK 만", CoachPolicy.cleanupTargets(CoachPolicy.ofKind(rows, said), true, true, false, false).get(0).toString().equals("[앱-1.2 (1).apk]"), CoachPolicy.cleanupTargets(CoachPolicy.ofKind(rows, said), true, true, false, false).get(0));
        check("'중복 파일 삭제'는 전처럼 모두", CoachPolicy.ofKind(rows, "중복 파일 삭제해 줘").size() == 6 && CoachPolicy.cleanupTargets(CoachPolicy.ofKind(rows, "중복 파일 삭제해 줘"), true, true, false, false).get(0).size() == 3, "");
        check("'옛날 APK랑 복사본'은 복사본을 따로 말한 것 → 모두", CoachPolicy.ofKind(rows, "옛날 APK랑 복사본 지워 줘").size() == 6 && CoachPolicy.ofKind(rows, "중복된 파일이랑 구버전 apk 지워 줘").size() == 6, "");
        check("'pdf 빼고'는 PDF 만 남겨 둠", CoachPolicy.ofKind(rows, "중복 파일 삭제해 줘 pdf는 빼고").size() == 4 && CoachPolicy.fileKinds("pdf 말고 중복 파일")[0].isEmpty(), CoachPolicy.ofKind(rows, "중복 파일 삭제해 줘 pdf는 빼고").size());
        check("'pdf랑 동영상 중복'은 두 종류", CoachPolicy.ofKind(rows, "pdf랑 동영상 중복된 거 지워 줘").size() == 4 && CoachPolicy.fileKinds("중복된 apk파일 삭제")[2].equals("APK"), CoachPolicy.ofKind(rows, "pdf랑 동영상 중복된 거 지워 줘").size());
        check("'중복된 동영상이랑 pdf'도 두 종류, '중복된 압축파일'은 하나", CoachPolicy.ofKind(rows, "중복된 동영상이랑 pdf 지워 줘").size() == 4 && CoachPolicy.fileKinds("중복된 압축파일 지워 줘")[2].equals("압축"), CoachPolicy.fileKinds("중복된 동영상이랑 pdf 지워 줘")[2]);
        check("'구버전 apk랑 다른 중복 파일'은 모두", CoachPolicy.ofKind(rows, "구버전 apk랑 다른 중복 파일 지워 줘").size() == 6 && CoachPolicy.ofKind(rows, "설치파일 중복된 거 지워").size() == 2, "");
        check("종류를 말하지 않으면 거르지 않음", CoachPolicy.ofKind(rows, "") == rows && CoachPolicy.ofKind(null, "apk") == null && CoachPolicy.fileKinds(null)[0].isEmpty(), "");
    }

    private static void v133() {
        System.out.println("1.33 파일 삭제 (찰스님 기록 07:58 — 544개를 훑고 30개 중 2개만)");
        java.util.List<String> all = new java.util.ArrayList<>(), del = new java.util.ArrayList<>();
        for (int i = 0; i < 544; i++) all.add("문서_" + i + ".pdf");
        for (int i = 0; i < 30; i++) {
            int at = i < 4 ? 543 - i : 12 + i * 17; // 맨 아래에 넷이 모여 있음
            all.set(at, "앱-1." + i + ".apk");
            del.add("앱-1." + i + ".apk");
        }
        for (int every : new int[]{2, 1, 5}) {
            FakeFiles f = new FakeFiles(all);
            f.menuEvery = every;
            CoachPick.Result r = CoachPick.run(all, del, f);
            check("누를 때 " + every + "번에 한 번 메뉴가 덮어도 30개 모두", r.end.isEmpty() && r.picked.size() == 30 && r.missed.isEmpty() && f.on.equals(new java.util.LinkedHashSet<>(r.picked)) && f.opened == 0 && f.menus > 0 && f.starts == 1,
                    r.picked.size() + "/30 끝 '" + r.end + "' 메뉴 " + f.menus + " 시작 " + f.starts);
        }
        FakeFiles f = new FakeFiles(all);
        f.menuEvery = 7;
        f.menuCloses = true;
        CoachPick.Result r = CoachPick.run(all, del, f);
        check("메뉴를 닫을 때 고른 것까지 풀리면 골랐다고 하지 않음 · 파일을 열지 않음", CoachPick.LOST.equals(r.end) && r.picked.isEmpty() && r.missed.size() == 30 && f.opened == 0, r.end + r.picked);
        f = new FakeFiles(all);
        f.loseAt = 40;
        f.menuEvery = 6;
        r = CoachPick.run(all, del, f);
        check("고르는 화면이 한 번 풀리고 메뉴도 뜨면 다시 골라 30개", r.picked.size() == 30 && f.on.equals(new java.util.LinkedHashSet<>(r.picked)) && f.opened == 0, r.picked.size() + r.end);
        // 화면 맨 위 숫자 (기록의 글 차례 그대로)
        check("'3 · 취소 · 파일 이름…'에서 고른 개수 3", CoachPolicy.bareCount(java.util.Arrays.asList("3", "취소", "앱-1.2.apk", "알 수 없음", "11월 17일 ‎오전 11:39", "268 KB")) == 3, "");
        check("파일 이름 뒤의 숫자·숫자 둘·없음은 모름", CoachPolicy.bareCount(java.util.Arrays.asList("취소", "앱-1.2.apk", "3")) == -1 && CoachPolicy.bareCount(java.util.Arrays.asList("3", "12", "앱-1.2.apk")) == -1
                && CoachPolicy.bareCount(java.util.Arrays.asList("항목 선택")) == -1 && CoachPolicy.bareCount(null) == -1, "");
        String part = CoachPolicy.trashPartly(27, 30, "");
        check("다 못 옮겼으면 옮긴 수와 남은 수", part.startsWith("⚠ 30개 중 27개는 휴지통으로 옮겼어요.") && part.contains("나머지 3개는 고르지 못했어요 — 한 번 더") && CoachPolicy.stuck(part), part);
        part = CoachPolicy.trashPartly(27, 30, "■ 멈췄어요 — 지운 것은 없어요.");
        check("옮긴 뒤 멈추면 '지운 것은 없어요'라고 하지 않음", part.startsWith("■ 멈췄어요 — 30개 중 27개는") && !part.contains("없어요"), part);
        part = CoachPolicy.trashPartly(2, 30, "⚠ 고른 개수가 맞지 않아(예상 5개, 화면 6개) 지우지 않았어요 — 화면을 확인해 주세요.");
        check("까닭도 함께", part.contains("나머지 28개는 고르지 못했어요 (고른 개수가 맞지 않아"), part);
    }

    private static void v130() {
        System.out.println("1.30 파일 삭제 (찰스님 기록 23:13 — 542개를 훑고 14개 중 1개만 고르고 끝)");
        java.util.List<String> all = new java.util.ArrayList<>();
        for (int i = 0; i < 542; i++) all.add("사진기록_" + i + ".jpg");
        java.util.List<String> del = new java.util.ArrayList<>();
        String[] olds = {"jarvis-coach-1.27.apk", "jarvis-coach-1.26.apk", "jarvis-coach-1.25.apk", "jarvis-coach-1.24.apk", "jarvis-coach-1.23.apk", "jarvis-coach-1.21.apk", "jarvis-coach-1.20.apk",
                "aj-ga-hub-1.13.apk", "릴스_선반 (1).mp4", "jarvis-worker (2).apk", "jarvis-worker (1).apk", "kakeibo-test2 (1).apk", "우리집가계부 (1).apk"};
        for (int i = 0; i < olds.length; i++) {
            all.set(3 + i * 9, olds[i]);
            del.add(olds[i]);
        }
        all.set(140, "사용서약서 (1).pdf"); // 맨 아래에서 올라오다 처음 만나는 것
        del.add("사용서약서 (1).pdf");
        java.util.function.BiFunction<FakeFiles, String, CoachPick.Result> run = (f, why) -> CoachPick.run(all, del, f);
        java.util.function.BiPredicate<FakeFiles, CoachPick.Result> full = (f, r) -> r.end.isEmpty() && r.missed.isEmpty() && f.on.equals(new java.util.LinkedHashSet<>(r.picked)) && r.picked.size() == 14
                && r.picked.containsAll(del) && f.opened == 0;

        FakeFiles f = new FakeFiles(all);
        CoachPick.Result r = run.apply(f, "");
        check("542개 목록에서 14개 모두 고름", full.test(f, r), r.picked.size() + " " + r.missed);
        check("한 번 올라가며 끝 (왔다 갔다 안 함)", f.moves <= 80, "" + f.moves);
        for (int bad = 1; bad <= 5; bad++) {
            f = new FakeFiles(all);
            f.refuseAfterStart = bad;
            r = run.apply(f, "");
            check("고르기를 시작하자마자 " + bad + "번 안 넘어가도 14개 모두 (찰스님 폰에서 난 일)", full.test(f, r) && f.logs.toString().contains("안 넘어감"), r.picked.size() + " " + r.end + " " + r.missed);
        }
        f = new FakeFiles(all);
        f.loseAt = 63;
        r = run.apply(f, "");
        check("도중에 고르는 화면이 풀려도 처음부터 다시 — 파일을 열지 않음", full.test(f, r) && f.logs.toString().contains("다시 고름"), r.picked.size() + " 연 것 " + f.opened + " " + f.logs);
        f = new FakeFiles(all);
        f.blank = 3;
        r = run.apply(f, "");
        check("메뉴가 목록을 덮고 있어도 닫고 계속", full.test(f, r), "" + r.picked.size());
        f = new FakeFiles(all);
        f.hide.add("jarvis-coach-1.24.apk");
        r = run.apply(f, "");
        check("단추에 가려진 줄은 조금 밀어서 고름", full.test(f, r), r.missed + " " + r.end + " " + f.logs + " " + f.top + " " + f.moves);
        f = new FakeFiles(all);
        f.startGives = 1;
        r = run.apply(f, "");
        check("고르는 화면만 뜨고 체크가 안 됐으면 눌러서", full.test(f, r), r.missed.toString());
        f = new FakeFiles(all);
        f.top = 0;
        r = run.apply(f, "");
        check("맨 위에서 시작해도", full.test(f, r), r.missed.toString());
        f = new FakeFiles(all);
        f.dead.add("jarvis-coach-1.25.apk");
        r = run.apply(f, "");
        check("하나가 안 골라져도 나머지 13개는 고르고 못 고른 것을 말함", r.picked.size() == 13 && r.missed.toString().equals("[jarvis-coach-1.25.apk]") && r.end.isEmpty(), r.picked.size() + " " + r.missed);
        f = new FakeFiles(all);
        f.top = 200;
        f.upDead = true;
        r = run.apply(f, "");
        check("위로는 도저히 안 넘어가면 멈춤 (끝없이 돌지 않음)", r.picked.isEmpty() && r.missed.size() == 14 && f.moves < 30, f.moves + " " + r.missed.size());
        f = new FakeFiles(all);
        f.startGives = 0;
        r = run.apply(f, "");
        check("길게 눌러도 안 되면 그렇게 말함", CoachPick.NOSELECT.equals(r.end) && r.at.equals("사용서약서 (1).pdf") && f.on.isEmpty(), r.end + r.at);
        f = new FakeFiles(all);
        f.startGives = -2;
        r = run.apply(f, "");
        check("다른 화면이 열리면 바로 멈춤", CoachPick.OTHER.equals(r.end) && f.on.isEmpty(), r.end);
        f = new FakeFiles(all);
        f.stopAt = 5;
        r = run.apply(f, "");
        check("■ 멈추기", CoachPick.STOP.equals(r.end) && f.moves == 5, r.end + f.moves);
        java.util.List<String> less = new java.util.ArrayList<>(all);
        less.subList(20, 60).clear(); // 훑을 때 못 본 줄이 있어도
        less.addAll(20, java.util.Arrays.asList(olds[2], olds[3], olds[4], olds[5], olds[6]));
        f = new FakeFiles(all);
        r = CoachPick.run(less, del, f);
        check("훑을 때와 차례가 조금 달라도", r.picked.size() == 14 && f.opened == 0, r.picked.size() + " " + r.missed);

        // 지금 보이는 화면만
        boolean h = true;
        for (String x : new String[]{"현재 보이는 화면에 중복된 파일 삭제", "지금 화면에 있는 중복 파일 지워 줘", "이 화면에서 구버전 파일 삭제해 줘", "보이는 것만 중복 파일 지워 줘", "화면에 보이는 중복 파일 삭제"}) h &= CoachPolicy.hereOnly(x) && CoachPolicy.fileCleanup(x) != null;
        for (String x : new String[]{"내 파일 열어서 중복 파일 삭제", "이 폴더 전체에서 중복 파일 지워 줘", "다운로드에 중복된 파일 제거해 줘", "현재 화면 말고 폴더 전체 중복 파일 삭제", "중복 파일 삭제"}) h &= !CoachPolicy.hereOnly(x);
        check("'현재 보이는 화면'이면 보이는 것만, 아니면 폴더 전체", h, "");
        java.util.List<CoachPolicy.FileRow> vis = new java.util.ArrayList<>();
        for (String x : new String[]{"jarvis-coach-1.29.apk", "jarvis-coach-1.28.apk", "jarvis-coach-1.27.apk", "영수증.pdf", "jarvis-1.51.apk", "jarvis-1.50.apk", "사진.jpg"}) vis.add(new CoachPolicy.FileRow(x, "650 KB"));
        java.util.List<java.util.List<String>> tk = CoachPolicy.cleanupTargets(vis, true, true, false, false);
        check("보이는 화면의 자비스 앱 옛 버전", tk.get(0).toString().equals("[jarvis-coach-1.28.apk, jarvis-coach-1.27.apk, jarvis-1.50.apk]") && tk.get(1).toString().equals("[jarvis-coach-1.29.apk, jarvis-1.51.apk]"), tk.toString());
        String ask = CoachPolicy.cleanupAsk(tk.get(0), tk.get(1), true, false);
        check("지울지 묻는 글: 묶어서, 무엇을 남기는지", ask.startsWith("지금 보이는 화면에서 3개를 찾았어요. 지울까요?") && ask.contains("· jarvis-coach.apk  1.28, 1.27  → 1.29 남김") && ask.contains("· jarvis.apk  1.50  → 1.51 남김") && !ask.contains("복사본"), ask);
        FakeFiles small = new FakeFiles(new java.util.ArrayList<>(java.util.Arrays.asList("jarvis-coach-1.29.apk", "jarvis-coach-1.28.apk", "jarvis-coach-1.27.apk", "영수증.pdf", "jarvis-1.51.apk", "jarvis-1.50.apk", "사진.jpg", "a.pdf")));
        r = CoachPick.run(small.all, tk.get(0), small);
        check("보이는 화면에서는 넘기지 않고 고름", r.picked.size() == 3 && small.moves == 0, "" + small.moves);

        // 버전 숫자만 다른 파일 (APK 가 아니어도)
        java.util.List<CoachPolicy.FileRow> mix = new java.util.ArrayList<>();
        for (String x : new String[]{"제안서_v1.pptx", "제안서_v2.pptx", "제안서_v10.pptx", "사용설명서 ver1.2.pdf", "사용설명서 ver1.10.pdf", "기획안 버전2.hwp", "기획안 버전3.hwp", "자비스코치-31.apk", "자비스코치-30.apk",
                "setup-2.4.1.exe", "setup-2.5.0.exe", "회의록 12.21.pdf", "회의록 12.22.pdf", "2026.12.21 보고.pdf", "보고서_1.pdf", "보고서_2.pdf", "samsungtv2.mp4", "samsungtv3.mp4", "제안서_v2.pdf"}) mix.add(new CoachPolicy.FileRow(x, "1 MB"));
        tk = CoachPolicy.cleanupTargets(mix, true, true, false, false);
        check("문서·설치 파일도 버전만 다르면 (v10 > v2, 1.10 > 1.2)", tk.get(0).toString().equals("[제안서_v1.pptx, 제안서_v2.pptx, 사용설명서 ver1.2.pdf, 기획안 버전2.hwp, 자비스코치-30.apk, setup-2.4.1.exe]"), tk.get(0).toString());
        check("날짜·차례 번호·이름 속 숫자·확장자가 다른 것은 버전으로 안 봄", !tk.toString().contains("회의록") && !tk.toString().contains("보고") && !tk.toString().contains("samsung") && !tk.toString().contains("제안서_v2.pdf"), tk.toString());
        check("'APK'라고 했으면 문서 버전은 안 건드림", CoachPolicy.cleanupTargets(mix, true, true, false, true).get(0).toString().equals("[자비스코치-30.apk]"), "");
        java.util.List<CoachPolicy.FileRow> cp = java.util.Arrays.asList(new CoachPolicy.FileRow("계약_v2.pdf", "1 MB"), new CoachPolicy.FileRow("계약_v2 (1).pdf", "2 MB"), new CoachPolicy.FileRow("표_v2.xlsx", "1 MB"), new CoachPolicy.FileRow("표_v2 (1).xlsx", "1 MB"));
        check("같은 버전의 '(1)' 문서는 크기까지 같아야 복사본", CoachPolicy.cleanupTargets(cp, true, true, false, false).get(0).toString().equals("[표_v2 (1).xlsx]"), "");
        boolean q = true;
        for (String x : new String[]{"중복된 파일 찾아 줘", "중복 파일 있는지 봐 줘", "구버전 파일 있어?"}) q &= CoachPolicy.fileCleanup(x) != null;
        for (String x : new String[]{"중복 사진 찾아 줘", "파일 찾아 줘", "예전에 간 식당 알려 줘", "카톡에서 중복 파일 찾아 줘"}) q &= CoachPolicy.fileCleanup(x) == null;
        check("'중복된 파일 찾아 줘'도 찾아서 지울지 물음", q, "");
        check("말한 버전은 이름 그대로 물음", CoachPolicy.cleanupAsk(java.util.Arrays.asList("jarvis-coach-1.27.apk"), new java.util.ArrayList<>(), false, true).startsWith("말씀하신 휴지통으로 옮길 파일 1개:\n· jarvis-coach-1.27.apk"), CoachPolicy.cleanupAsk(java.util.Arrays.asList("jarvis-coach-1.27.apk"), new java.util.ArrayList<>(), false, true));

        // 못 했는데 '✅'
        check("못 찾았다는 말은 '끝났어요'가 아님", CoachPolicy.saidNo("지금 화면에서 안전하게 실행할 다음 버튼을 찾지 못했어요. 화면을 조금 옮기거나 직접 눌러 주세요.") && !CoachPolicy.saidNo("갤러리를 열었어요.") && !CoachPolicy.saidNo("음악을 멈췄어요."), "");
        org.json.JSONObject tj = new org.json.JSONObject();
        try {
            tj.put("state", "tip").put("tip", new org.json.JSONObject().put("title", "안내").put("tip", "무엇이든").put("action", "원하는 동작을 말하거나 입력해 보세요"));
        } catch (Exception ignored) {
        }
        check("안내 글은 '▶ 이대로 해 줘'로 시키지 않음", CoachPolicy.tip(tj).action.isEmpty() && !CoachPolicy.promptTip("구버전 APK를 길게 눌러 선택 후 삭제") && !CoachPolicy.promptTip("검색창에 '송도갈비' 입력"), "");
        check("캡처 막대는 앱 화면이 아님", CoachPolicy.floatTool("com.samsung.android.app.smartcapture") && !CoachPolicy.floatTool("com.sec.android.app.myfiles") && !CoachPolicy.floatTool(null), "");
    }

    private static CoachStep.Cell box(String text, boolean click, int l, int t, int r, int b) {
        CoachStep.Cell c = new CoachStep.Cell();
        c.text = text;
        c.click = click;
        c.l = l;
        c.t = t;
        c.r = r;
        c.b = b;
        return c;
    }

    /** 찰스님 기록 23:18:40 의 네이버지도 화면 (글은 기록 그대로, 자리는 비슷하게): 검색은 됐는데 결과 목록이 없다. */
    private static java.util.List<CoachStep.Cell> mapOnly() {
        java.util.List<CoachStep.Cell> c = new java.util.ArrayList<>();
        c.add(box("뒤로", true, 10, 100, 110, 200));
        c.add(box("문정역 송도갈비", true, 120, 100, 700, 200));
        c.add(box("AI 에이전트로 검색", true, 720, 100, 820, 200));
        c.add(box("닫기", true, 830, 100, 930, 200));
        c.add(box("지도", false, 0, 0, 1080, 2300));
        c.add(box("지도 레이어", true, 960, 300, 1060, 400));
        c.add(box("저장 장소", true, 960, 420, 1060, 520));
        c.add(box("거리뷰 레이어 켜기", true, 960, 540, 1060, 640));
        c.add(box("내 위치로 이동", true, 20, 1900, 120, 2000));
        for (int i = 0; i < 9; i++) c.add(box("", true, 100 + i * 100, 900 + i * 30, 160 + i * 100, 960 + i * 30));
        return c;
    }

    private static java.util.List<CoachStep.Cell> mapList() {
        java.util.List<CoachStep.Cell> c = mapOnly();
        String[][] sh = {{"문정송도갈비", "육류,고기요리", "예약", "영업 중", "리뷰 512", "210m"}, {"송도갈비 송파가락점", "육류,고기요리", "", "영업 중", "리뷰 98", "1.2km"}};
        for (int k = 0; k < sh.length; k++) for (int i = 0; i < sh[k].length; i++) if (!sh[k][i].isEmpty()) c.add(box(sh[k][i], i == 0, 40 + i * 160, 1100 + k * 400, 190 + i * 160, 1160 + k * 400));
        return c;
    }

    private static CoachBook.Req seekReq(String now, String q, boolean searched) {
        CoachBook.Req r = req(now, "2026-12-23", "13:00", 4);
        r.query = q;
        r.searched = searched;
        r.mem = new CoachStep.Mem();
        return r;
    }

    private static void v130book() {
        System.out.println("1.30 식당 예약 (찰스님 기록 23:18 — 네이버지도에서 결과가 뜨기 전 화면을 보고 9초 만에 끝, 캐치테이블은 열지도 않음)");
        String canned = "지금 화면에서 안전하게 실행할 다음 버튼을 찾지 못했어요. 화면을 조금 옮기거나 직접 눌러 주세요.";
        check("PC의 정해진 말은 '확인 못 함'이 아니라 다음 앱으로", CoachBook.outcome("✅ " + canned, 0, false).equals(CoachBook.NEXT) && CoachBook.outcome("⚠ 끝까지 하지 못했어요.", 0, false).equals(CoachBook.NEXT), CoachBook.outcome("✅ " + canned, 0, false));
        check("단추를 누른 뒤라면 그대로 '확인 못 함' (두 번 예약되지 않게)", CoachBook.outcome("✅ " + canned, 1, false).equals(CoachBook.UNSURE) && CoachBook.outcome("✅ " + canned, 2, false).equals(CoachBook.UNSURE)
                && CoachBook.outcome("✅ 예약을 신청했어요.", 0, false).equals(CoachBook.UNSURE) && CoachBook.outcome("❓ 로그인 필요 — 직접 해 주세요", 0, false).equals(CoachBook.LOGIN), "");
        CoachBook.Req r = seekReq("송도갈비", "문정역 송도갈비", true);
        java.util.List<CoachStep.Cell> c = mapOnly();
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 20; i++) {
            check("모르는 화면이라 가게를 아무거나 누르지 않음", CoachStep.next(r, c, 1080, 2300, r.mem, java.time.LocalDate.of(2026, 12, 22)) == null, "");
            CoachStep.Move m = CoachStep.seek(r, c, r.query, 2300, r.mem);
            if (m == null) break;
            b.append(m.kind).append(' ');
        }
        check("그 화면이면: 네 번 기다리고 → 목록을 세 높이로 끌어올리고 → 그래도 없으면 넘김", b.toString().startsWith("wait wait wait wait sheet ") && b.toString().split("sheet").length == 4, b.toString());
        r = seekReq("문정송도갈비", "문정송도갈비", true);
        CoachStep.seek(r, c, r.query, 2300, r.mem);
        CoachStep.Move mv = CoachStep.next(r, mapList(), 1080, 2300, r.mem, java.time.LocalDate.of(2026, 12, 22));
        check("기다리는 사이 목록이 뜨면 그 가게를 누름", mv != null && mv.kind.equals(CoachStep.TAP) && mapList().get(mv.cell).s().equals("문정송도갈비"), mv == null ? "없음" : mv.why);
        check("'송도갈비'라고만 했는데 지점이 보이면 묻기부터", CoachBook.needBranch(seekReq("송도갈비", "문정역 송도갈비", true)) && !CoachBook.branches("송도갈비", java.util.Arrays.asList("송도갈비 송파가락점")).isEmpty(), "");
        r = seekReq("송도갈비 문정역점", "송도갈비 문정역점", true);
        check("그 지점이 없고 이름만 비슷한 가게뿐이면 누르지 않고 물을 거리로", CoachStep.next(r, mapList(), 1080, 2300, r.mem, java.time.LocalDate.of(2026, 12, 22)) == null && CoachStep.alike("송도갈비", mapList(), 2300).contains("문정송도갈비"), CoachStep.alike("송도갈비", mapList(), 2300).toString());

        // 캐치테이블: 검색을 PC 에 맡기지 않고 폰이 (기록 19:56: PC 가 같은 글을 세 번 넣고 같은 곳을 되풀이해 누름)
        r = seekReq("송도갈비 문정역점", "송도갈비 문정역점", false);
        java.util.List<CoachStep.Cell> home = new java.util.ArrayList<>();
        CoachStep.Cell e = box("", true, 130, 40, 830, 110);
        e.edit = true;
        home.add(e);
        home.add(box("내주변", true, 860, 1900, 1040, 1990));
        home.add(box("필터", true, 250, 2100, 410, 2200));
        mv = CoachStep.seek(r, home, r.query, 2300, r.mem);
        check("검색 칸에 바로 넣기", mv.kind.equals(CoachStep.TYPE) && mv.cell == 0, mv.why);
        r.mem.entered = true;
        e.text = r.query;
        mv = CoachStep.seek(r, home, r.query, 2300, r.mem);
        check("넣은 뒤엔 자판의 검색", mv.kind.equals(CoachStep.ENTER), mv.why);
        r.mem.enters = 1;
        r.searched = true;
        mv = CoachStep.seek(r, home, r.query, 2300, r.mem);
        check("검색 뒤엔 결과를 기다림 (글을 또 넣지 않음)", mv.kind.equals(CoachStep.WAIT), mv.why);
        java.util.List<CoachStep.Cell> h2 = new java.util.ArrayList<>(java.util.Arrays.asList(box("공지", true, 0, 40, 100, 110), box("어떤 맛집 찾으세요?", true, 130, 40, 830, 110), box("홈", true, 0, 2200, 200, 2300)));
        r = seekReq("송도갈비 문정역점", "송도갈비 문정역점", false);
        mv = CoachStep.seek(r, h2, r.query, 2300, r.mem);
        check("입력 칸이 아니라 단추 모양의 검색 칸도", mv.kind.equals(CoachStep.TAP) && mv.cell == 1, mv.why);
        check("검색 주소로 열려 위에 찾은 말이 보이면 검색된 것", CoachStep.shows(home, "송도갈비 문정역점", 2300) && !CoachStep.shows(h2, "송도갈비 문정역점", 2300), "");
        java.util.List<CoachStep.Cell> sg = new java.util.ArrayList<>(home);
        sg.add(box("송도갈비 문정역점 추천 검색", true, 40, 300, 900, 380));
        check("자판의 검색이 안 되면 아래 뜬 같은 말", CoachStep.enterCell(sg, "송도갈비 문정역점", 2300) == 3 && CoachStep.enterCell(home, "다른 말", 2300) == -1, "");
        for (String nm : new String[]{"CT_SHOP", "CT_FORM", "CT_VISIT"}) {
            java.util.List<CoachStep.Cell> x = real(nm.equals("CT_SHOP") ? CoachScreens.CT_SHOP : nm.equals("CT_FORM") ? CoachScreens.CT_FORM : CoachScreens.CT_VISIT);
            check("가게 화면·예약 창에서는 검색 쪽 일을 안 함 " + nm, CoachStep.seek(seekReq("문정송도갈비", "문정송도갈비", true), x, "문정송도갈비", 750, new CoachStep.Mem()) == null, "");
        }
        CoachBook.Req cx = seekReq("문정송도갈비", "문정송도갈비", true);
        cx.cancel = true;
        CoachBook.Req pr = seekReq("문정송도갈비", "문정송도갈비", true);
        pr.pressed = 1;
        check("취소할 때·단추를 누른 뒤엔 검색으로 돌아가지 않음", CoachStep.seek(cx, mapOnly(), "x문", 2300, cx.mem) == null && CoachStep.seek(pr, mapOnly(), "x문", 2300, pr.mem) == null, "");
    }

    private static CoachTalk.Task told(String said, String end) {
        return new CoachTalk.Task(said, end, 1000);
    }

    private static void rel(String text, CoachTalk.Task t, boolean whole, int want) {
        int got = CoachTalk.relate(text, t, whole, 60_000);
        String[] n = {"새 일", "그대로 다시", "하던 일에 더함"};
        check("'" + text + "' (앞: " + t.said + " / " + t.end + ") → " + n[want], got == want, n[got] + " · 알맹이 '" + CoachTalk.core(text) + "'");
    }

    private static void rel169(String text, CoachTalk.Task t, long after, boolean moved, int want) {
        int got = CoachTalk.relate(text, t, false, 1000 + after, moved);
        check("1.69 '" + text + "' (앞: " + t.end + " · " + after / 1000 + "초 뒤" + (moved ? " · 앱 바뀜" : "") + ")", got == want, got);
    }

    private static boolean leaves(boolean done, String... json) {
        org.json.JSONArray a = new org.json.JSONArray();
        for (String x : json) a.put(new org.json.JSONObject(x));
        return CoachPrivate.leaves(CoachPolicy.actions(a), done);
    }

    /** 1.69 (연락 창구 d769·8fe3) 답을 소리로 · 손가락 튕기기 · 끝난 일에 붙이지 않기 · 대화 표시 풀기 */
    /** 1.71 들를 곳 · 90칸 · 입력 전 확인 · 답 창 이어 열기 · 워치와 이어폰에서 넘기기. */
    private static void v171() throws Exception {
        System.out.println("1.71 들를 곳 · 90칸 · 입력 전 확인 · 이어 열기 · 넘기기");
        String[][] w = {{"코엑스 들러서 집까지 길안내해 줘", "코엑스 들러서 집", ""}, {"스타벅스 거쳐서 회사로 길안내해 줘", "스타벅스 거쳐서 회사", ""},
                {"근처 주유소 들러서 집까지 안내해 줘", "근처 주유소 들러서 집", ""}, {"약국 찍고 집까지 길안내", "약국 찍고 집", ""}, {"코엑스 경유해서 집 가는 길 안내해 줘", "코엑스 경유해서 집", ""},
                {"집에 가는 길에 코엑스 들러서 안내해 줘", "코엑스 들러서 집", ""}, {"집까지 코엑스 들렀다가 길안내해 줘", "코엑스 들러서 집", ""},
                {"회사에서 코엑스 들러 집까지 카카오맵으로 안내해 줘", "코엑스 들러서 집", "회사"}, {"코엑스 들렀다 약국 거쳐 집까지 길안내", "코엑스 들러서 약국 거쳐서 집", ""},
                {"강남역까지 길안내해 줘", "강남역", ""}, {"집까지 길안내해 줘", "집", ""}};
        for (String[] x : w) {
            CoachRoute.Nav n = CoachRoute.parse(x[0]);
            check("들를 곳 '" + x[0] + "'", n != null && n.dest.equals(x[1]) && n.from.equals(x[2]) && !n.near, n == null ? "null" : n.dest + " / " + n.from + " / " + n.near);
            String at = CoachRoute.lookup(n.dest, n.from);
            check("PC 에 물을 수 있는 주소", CoachRoute.allowed(at), at);
        }
        for (String t : new String[]{"학교 들러서 서류 떼는 방법 안내해 줘", "배달앱 들러서 쿠폰 확인해 줘", "코엑스 들러서 집에 가자고 카톡 보내 줘"}) check("길안내 아님 '" + t + "'", CoachRoute.parse(t) == null, "");
        check("마지막 곳", CoachRoute.goalOf("코엑스 들러서 약국 거쳐서 집").equals("집") && CoachRoute.goalOf("집").equals("집") && !CoachRoute.stops("집"), "");
        String u = "kakaomap://route?sp=37.1,127.1&vp=37.2,127.2&ep=37.3,127.3&by=CAR";
        check("출발지를 말씀 안 하셨으면 지금 계신 곳에서", CoachRoute.appUrl(u, false).equals("kakaomap://route?vp=37.2,127.2&ep=37.3,127.3&by=CAR") && CoachRoute.appUrl(u, true).equals(u), CoachRoute.appUrl(u, false));
        for (String s : new String[]{"", null, "intent://route?vp=1,2", "kakaomap://open?vp=1,2", "kakaomap://route?ep=1,2&by=CAR", u + "#x", u + " y", "https://a.b/?vp=1"}) check("다른 모양의 주소는 안 연다", CoachRoute.appUrl(s, true).isEmpty(), String.valueOf(s));
        CoachRoute.Nav p = CoachRoute.parse("어린이집 들러서 집까지 길안내해 줘");
        p.fill = CoachRoute.unsure(p.dest, "어느 ‘어린이집’에 들를까요? 이름을 말씀해 주세요.");
        p.open = true;
        check("여쭌 곳", p.fill.equals("어린이집") && CoachRoute.unsure(p.dest, "어느 ‘약국’요?").isEmpty() && CoachRoute.unsure(p.dest, null).isEmpty(), p.fill);
        check("그 자리만 바꿈", CoachRoute.follow("햇살어린이집", p).dest.equals("햇살어린이집 들러서 집") && CoachRoute.follow("문정동", p).dest.equals("문정동 어린이집 들러서 집"), "");
        for (String s : new String[]{"취소", "아니", "고마워"}) check("답이 아닌 말 " + s, CoachRoute.follow(s, p) == null || !CoachRoute.follow(s, p).dest.contains(s), "");

        check("칸 수: 알리지 않으면 60", CoachPolicy.nodesMax(null) == 60 && CoachPolicy.nodesMax(new JSONObject()) == 60 && CoachPolicy.nodesMax(new JSONObject("{\"mobile_coach\":{\"enabled\":true}}")) == 60, "");
        check("칸 수: 90까지만", CoachPolicy.nodesMax(new JSONObject("{\"nodes_max\":90}")) == 90 && CoachPolicy.nodesMax(new JSONObject("{\"mobile_coach\":{\"nodes_max\":80}}")) == 80
                && CoachPolicy.nodesMax(new JSONObject("{\"nodes_max\":500}")) == 90 && CoachPolicy.nodesMax(new JSONObject("{\"nodes_max\":10}")) == 60 && CoachPolicy.nodesMax(new JSONObject("{\"nodes_max\":\"90\"}")) == 60, "");
        JSONArray many = new JSONArray();
        List<String[]> raw = new ArrayList<>();
        StringBuilder big = new StringBuilder();
        while (big.length() < 500) big.append("가나다 라마바 사아자 ");
        for (int i = 0; i < 90; i++) {
            many.put(CoachPolicy.node("n" + i, i + " " + big, i + " 설명 " + big, "android.widget.TextView", false, false, false, 0, i, 9, i + 1));
            raw.add(new String[]{i + " " + big, i + " 설명 " + big});
        }
        int sum = 0;
        JSONArray ml = CoachPolicy.longer(many, raw, true);
        for (int i = 0; i < ml.length(); i++) sum += ml.optJSONObject(i).optString("text").length() + ml.optJSONObject(i).optString("desc").length();
        check("90칸이어도 화면 전체 8,000자 안", ml.length() == 90 && sum <= 8000, sum + "자");

        CoachPolicy.Action a = CoachPolicy.action(new JSONObject("{\"type\":\"type_text\",\"text\":\"안녕\",\"confirm_required\":true,\"auto_after\":3}"));
        check("입력 전 확인", a.confirmRequired && a.autoAfter == 3 && CoachPolicy.typeAsk("검색", "안녕", "").equals("'검색' 칸에 이 글을 넣을까요?\n“안녕”") && CoachPolicy.typeAsk("", "안녕", "까닭").startsWith("까닭\n\n이 칸에"), "");
        check("몇 초 안내 뒤 입력", CoachPolicy.typeNo(a, "com.example.shop", "가게", "검색어 입력").isEmpty(), "");
        for (String[] x : new String[][]{{"com.kakao.talk", "카카오톡", "메시지"}, {"com.google.android.gm", "Gmail", "제목"}, {"com.samsung.android.dialer", "전화", "번호"}, {"viva.republica.toss", "토스", "금액"}, {"com.example.shop", "가게", "비밀번호 확인"}, {"com.example.shop", "가게", "결제 금액"}})
            check("자동으로 넣지 않음 " + x[1] + " " + x[2], !CoachPolicy.typeNo(a, x[0], x[1], x[2]).isEmpty(), "");

        String o = "https://pc.example/coach?theme=dark&can=mission,speak";
        check("3분 안에 다시 열면 이어서", CoachJarvis.resume(o, 1000, 60_000).equals(o + "&resume=1") && CoachJarvis.resume(o + "#x", 1000, 181_000).equals(o + "&resume=1#x"), "");
        check("3분이 지났거나 처음이면 그대로", CoachJarvis.resume(o, 1000, 181_001).equals(o) && CoachJarvis.resume(o, 0, 5).equals(o) && CoachJarvis.resume(o, 9, 5).equals(o), "");

        check("통화: 코치가 있을 때만 앱 제어 표시", CallAudio.askBody("ㄱ", "s", null, false).equals(CallAudio.askBody("ㄱ", "s", null)) && new JSONObject(CallAudio.askBody("ㄱ", "s", null, true)).optBoolean("mobile_control_capable"), "");
        check("답에 든 일", CallAudio.askCommand("{\"ok\":true,\"text\":\"열게요\",\"mobile_command\":{\"kind\":\"app_control\"}}") != null && CallAudio.askCommand("{\"ok\":true,\"text\":\"맑아요\"}") == null && CallAudio.askCommand("x") == null, "");
        JSONObject app = new JSONObject("{\"kind\":\"app_control\",\"goal\":\"유튜브 열어 줘\"}"), kt = new JSONObject("{\"kind\":\"kakao_send\"}");
        check("잠겨 있을 때 알아보는 일은 말로", CoachLink.talk("locked", "네이버에서 환율 검색해 줘", app) && !CoachLink.talk("ok", "네이버에서 환율 검색해 줘", app) && !CoachLink.talk("locked", "유튜브 열어 줘", app) && !CoachLink.talk("locked", "카톡으로 확인했어 보내 줘", kt), "");
        check("넘긴 뒤 할 말", CoachLink.reply("ok", "열게요").equals("열게요") && CoachLink.reply("locked", "x").contains("잠금") && CoachLink.reply("busy", "x").contains("다른 일") && CoachLink.reply("off", "x") == null && CoachLink.reply("no", "x") == null, "");
        check("짝인 앱만", CoachLink.pair("a.b.coach", "a.b") && !CoachLink.pair("a.b.coach", "a.c") && !CoachLink.pair("a.b.coach", null) && !CoachLink.pair("a.b.coach", "a.b.coach") && !CoachLink.pair("a.b", "a.b"), "");
        check("못 받는 코치면 예전대로", !CoachLink.can("off") && !CoachLink.can("no") && CoachLink.can("ok") && CoachLink.can("locked") && CoachLink.can("busy"), "");
    }

    private static void v170() {
        System.out.println("1.70 처음부터 끝까지 같은 목소리 · 말로 끊기");
        String[][] w = {{"응 알겠어 고마워", "날씨가 맑아요", "알겠어"}, {"그 만", "날씨", "그만"}, {"됐어요", "날씨", "됐어요"}, {"오케이 오케이", "날씨", "오케이"}, {"감사합니다", "날씨", "감사합니다"}, {"멈춰 봐", "날씨", "멈춰"},
                {"여기까지", "회의는 여기까지 했어요", ""}, {"그만큼 해", "날씨", ""}, {"그만두라고", "날씨", ""}, {"안녕하세요", "날씨", ""}, {"", "", ""}, {null, null, ""}, {"예약이 됐어요 그만", "예약이 됐어요", "그만"}};
        for (String[] x : w) check("끊는 말 '" + x[0] + "'", CoachHush.word(x[0], x[1]).equals(x[2]), "");
        for (String t : new String[]{"알겠어 고마워", "응 알겠어 그만", "그만", "이제 됐어", "네, 감사합니다!", "오케이 여기까지", "고마워 자비스"}) check("끊는 말뿐 '" + t + "'", CoachHush.only(t), "");
        for (String t : new String[]{"됐어?", "다 됐어", "응", "네", "그만 보내", "알겠어 그럼 유튜브 열어 줘", "고마워라고 답장해 줘", "", null}) check("끊는 말뿐이 아님 '" + t + "'", !CoachHush.only(t), "");
        java.util.List<TtsPick.Cand> l = new java.util.ArrayList<>();
        l.add(new TtsPick.Cand("ko-kr-x-ism-network", "ko-KR", 500, true, false));
        check("폰 안 목소리가 없으면 전처럼", TtsPick.steady(l, "ko-KR").name.endsWith("network"), "");
        l.add(new TtsPick.Cand("ko-kr-x-kob-local", "ko-KR", 300, false, false));
        check("폰 안 것이 흐리면 전처럼 또렷한 것", TtsPick.steady(l, "ko-KR").name.endsWith("network"), "");
        l.add(new TtsPick.Cand("ko-kr-x-ism-local", "ko-KR", 400, false, false));
        check("폰 안에 또렷한 것이 있으면 그것", TtsPick.steady(l, "ko-KR").name.equals("ko-kr-x-ism-local"), "");
        check("하나도 없으면 null", TtsPick.steady(new java.util.ArrayList<>(), "ko-KR") == null, "");
        CoachJarvis.Msg m = CoachJarvis.read("{\"type\":\"hushed\",\"word\":\"알겠어\"}");
        check("hushed", m != null && m.value.equals("알겠어"), "");
        check("cut", CoachJarvis.read("{\"type\":\"cut\"}") != null, "");
        m = CoachJarvis.read("{\"type\":\"sound\",\"on\":true,\"own\":true}");
        check("sound own", m.on && m.own && !CoachJarvis.read("{\"type\":\"sound\",\"on\":true}").own, "");
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 500; i++) b.append(i % 10);
        String js = CoachJarvis.heardJs(b + "\");alert(1)//");
        check("들은 말은 끝 300자만, 따옴표에 안전하게", js.length() < 600 && js.contains("\\\");alert(1)"), "");
        check("까닭 말", CoachHush.reason("mic-taken[2]").contains("마이크") && CoachHush.reason("no-korean").contains("한국어") && CoachHush.reason(null) != null, "");
    }

    private static void v172() {
        System.out.println("1.72 말로 끊기가 안 되는 까닭을 드러내기");
        check("화면에 알릴 까닭", CoachHush.code("no-korean").equals("no_model") && CoachHush.code("unavailable").equals("no_model") && CoachHush.code("mic-taken[2]").equals("mic_busy")
                && CoachHush.code("not-reading").equals("error") && CoachHush.code(null).equals("error"), "");
        check("듣기 시작", CoachJarvis.earJs("").contains("window.coachEar({on:true})"), CoachJarvis.earJs(""));
        check("못 들음", CoachJarvis.earJs("resting").contains("{on:false,why:\"resting\"}") && CoachJarvis.earJs("resting").contains("typeof window.coachEar==='function'"), "");
        check("받을 수 있을 때만 받기 안내", CoachHush.korean("supported").contains("받기") && !CoachHush.korean("none").contains("'받기'")
                && CoachHush.korean("installed").isEmpty() && CoachHush.korean("unknown").isEmpty(), "");
    }

    private static void v169() {
        System.out.println("1.69 답을 소리로 · 손가락 튕기기 · 옛 일에 붙이지 않기 · 대화 표시");
        CoachTalk.Task open = told("웹툰 내려 줘", "■ 멈췄어요."), done = told("유튜브에서 아이유 노래 틀어 줘", "✅ 재생했어요."), ask = told("설정에서 글자 크기 키워 줘", "❓ 어느 메뉴인가요?");
        long min = 60_000;
        rel169("문정역점", open, min, false, CoachTalk.FIX);
        rel169("문정역점", open, 4 * min, false, CoachTalk.NEW);
        rel169("문정역점", open, min, true, CoachTalk.NEW);
        rel169("더 크게 해 줘", open, 10 * min, false, CoachTalk.NEW);
        rel169("네이버에서도 검색해 줘", done, min, false, CoachTalk.FIX);
        rel169("네이버에서도 검색해 줘", done, 4 * min, false, CoachTalk.NEW);
        rel169("볼륨도 올려 줘", done, min, true, CoachTalk.NEW);
        rel169("그리고 알림 꺼 줘", done, min, false, CoachTalk.NEW);
        rel169("그리고 알림 꺼 줘", open, min, false, CoachTalk.FIX);
        for (String x : new String[]{"아니 그거 말고 콘서트 영상으로", "그 주소도 저장해 줘", "그거 크게 해 줘", "이어서 다음 화도", "방금 그거 지워 줘"}) {
            rel169(x, done, 10 * min, true, CoachTalk.FIX);
            rel169(x, open, 10 * min, false, CoachTalk.FIX);
        }
        rel169("다시 해 줘", open, 10 * min, true, CoachTalk.RETRY);
        rel169("다시 해 줘", done, 10 * min, true, CoachTalk.RETRY);
        rel169("디스플레이", ask, min, true, CoachTalk.FIX); // 여쭌 것에 답
        rel169("디스플레이", ask, 10 * min, false, CoachTalk.FIX);
        rel169("디스플레이", ask, 10 * min, true, CoachTalk.NEW);
        check("1.69 막대의 '이어서' 표시도 3분까지", !CoachTalk.label(open, 1000 + min).isEmpty() && CoachTalk.label(open, 1000 + 4 * min).isEmpty() && !CoachTalk.label(ask, 1000 + 4 * min).isEmpty(), "");

        for (String x : new String[]{"카톡 요약 읽고 말로 해 줘", "오늘 날씨 말로 알려 줘", "이 화면 소리로 읽어 줘", "메일 요약해서 음성으로 들려줘", "뉴스 들려 줘", "소리 내서 읽어 줘", "말로 좀 설명해 줘", "카톡 온 거 말로 요약해 줘"})
            check("1.69 소리로: " + x, CoachRead.aloud(x), "");
        for (String x : new String[]{"메일 읽어 줘", "존댓말로 보내 줘", "반말로 답장해 줘", "영어로 말해 줘", "한국말로 바꿔 줘", "곧 간다는 말로 보내 줘", "아이유 노래 들려 줘", "말로만 하지 말고 해 줘", "소리 꺼 줘", "소리로 알림 설정해 줘", "말로 답장 보내 줘", ""})
            check("1.69 조용히: " + x, !CoachRead.aloud(x), "");
        for (String x : new String[]{"카톡 요약 읽고 말로 해 줘", "문자 온 거 말로 알려 줘", "메일 요약해서 음성으로 들려줘", "부재중 전화 말로 알려 줘", "알림 소리로 읽어 줘"}) check("1.69 폰 안 목소리로만: " + x, CoachPrivate.inside(x), "");
        check("1.69 날씨는 아무 목소리나", !CoachPrivate.inside("오늘 날씨 말로 알려 줘"), "");
        check("1.69 방을 말씀하셨는지", CoachPolicy.saysRoom("이 채팅방 요약해 줘") && !CoachPolicy.saysRoom("카톡 요약 읽고 말로 해 줘"), "");
        String[] k = CoachPolicy.kakaoReply("카톡 요약 읽고 말로 해 줘");
        check("1.69 방 이름을 지어내지 않는다", k != null && k[0].isEmpty() && k[1].isEmpty(), k == null ? "null" : k[0] + "|" + k[1]);

        List<TtsPick.Cand> v = new ArrayList<>();
        v.add(new TtsPick.Cand("ko-kr-x-ism-network", "ko-KR", 500, true, false));
        v.add(new TtsPick.Cand("en-us-local", "en-US", 500, false, false));
        v.add(new TtsPick.Cand("ko-kr-x-ism-local", "ko-KR", 400, false, true));
        check("1.69 인터넷 목소리·다른 말·안 받은 목소리뿐이면 없음", TtsPick.inside(v, "ko-KR") == null && TtsPick.inside(null, "ko-KR") == null, "");
        v.add(new TtsPick.Cand("ko-kr-x-koc-local", "ko-KR", 400, false, false));
        check("1.69 하나뿐이면 그것", TtsPick.inside(v, "ko-KR").name.equals("ko-kr-x-koc-local"), "");
        v.add(new TtsPick.Cand("ko-kr-x-kob-local", "ko-KR", 300, false, false));
        check("1.69 여성 먼저", TtsPick.inside(v, "ko-KR").name.equals("ko-kr-x-kob-local"), "");

        for (String x : new String[]{"내 차로 보내 줘", "기아 앱에서 '가상공원' (가상시 가상구 가상로 1) 찾아서 내 차로 전송해 줘", "날씨 알려 줘", "유튜브에서 아이유 노래 틀어 줘"}) check("1.69 대화를 가리키지 않음: " + x, !CoachPrivate.points(x), "");
        for (String x : new String[]{"이 주소 내 차로 보내 줘", "여기로 가 줘", "방금 온 주소로 길 안내해 줘", "이거 검색해 줘", "보낸 사진 저장해 줘", "화면에 있는 가게 예약해 줘", "그 식당 예약해 줘", "말한 데로 가 줘", "", null})
            check("1.69 대화를 가리킴: " + x, CoachPrivate.points(x), "");
        String kia = "{\"type\":\"open_app\",\"package\":\"com.kia.oneapp.kr\",\"app_name\":\"Kia App\"}", tap = "{\"type\":\"click\",\"target_text\":\"지도\"}";
        check("1.69 앱만 엶", leaves(false, kia) && leaves(false, "{\"type\":\"home\"}") && leaves(false, kia, "{\"type\":\"wait\"}"), "");
        check("1.69 누르거나 적거나 끝냈으면 섞인 것으로", !leaves(false, tap) && !leaves(false, kia, tap) && !leaves(false, kia, "{\"type\":\"type_text\",\"text\":\"가상로 1\"}") && !leaves(true, kia) && !leaves(false)
                && !leaves(false, "{\"type\":\"wait\"}") && !leaves(false, "{\"type\":\"open_app\",\"package\":\"com.kakao.talk\"}") && !leaves(false, "{\"type\":\"scroll\",\"direction\":\"down\"}"), "");

        long at = 100 * min;
        boolean blank = CoachPrivate.mixed(0, at);
        CoachPrivate.heard("내 차로 보내 줘", at);
        check("1.69 말풍선의 부탁: 모르면 섞인 것 · 그냥 하신 말씀은 아님", blank && !CoachPrivate.mixed(0, at + min) && CoachPrivate.mixed(0, at + 11 * min), blank);
        check("1.69 조금 전에 대화를 읽었으면 섞인 것", CoachPrivate.mixed(at - 5 * min, at + min) && !CoachPrivate.mixed(at - 20 * min, at + min), "");
        CoachPrivate.heard("이 주소 어디야", at + min);
        CoachPrivate.heard("내 차로 보내 줘", at + 2 * min);
        check("1.69 앞에서 대화를 가리키셨으면 섞인 것", CoachPrivate.mixed(0, at + 3 * min), "");
        CoachPoint.Msg m = CoachPoint.read("{\"type\":\"snap\",\"id\":7,\"n\":1,\"name\":\"order\"}"), m2 = CoachPoint.read("{\"type\":\"snap\",\"id\":8,\"n\":2,\"name\":\"ask\"}");
        check("1.69 튕기기", m != null && CoachPoint.snap(m.name).equals("시키기") && m2 != null && CoachPoint.snap(m2.name).equals("자비스에게 묻기"), "");
        for (String x : new String[]{"{\"type\":\"snap\",\"name\":\"order\"}", "{\"type\":\"snap\",\"id\":1,\"name\":\"home\"}", "{\"type\":\"snap\",\"id\":1}", "{\"type\":\"key\",\"id\":1,\"name\":\"order\"}"})
            check("1.69 모르는 튕기기는 버린다 " + x, CoachPoint.read(x) == null, "");
    }

    private static void v131talk() {
        System.out.println("1.31 하던 일 이어서 (찰스님 '이어서 말하기 하면 작업이 끝나기 전까지는 맥락에 맞게 작업하던 내용과 이어져야지')");
        check("알맹이만", CoachTalk.core("다시 찾아 있어 문정역점").equals("문정역점") && CoachTalk.core("다시 해 봐").isEmpty() && CoachTalk.core("아니 있다니까 왜 못 찾아").isEmpty()
                && CoachTalk.core("한 번 더 해 줘").isEmpty() && CoachTalk.core("계속해 줘").isEmpty() && CoachTalk.core("안되잖아 다시").isEmpty() && CoachTalk.core("1.26은 남겨 둬").equals("1.26은 남겨 둬"),
                CoachTalk.core("다시 찾아 있어 문정역점") + "|" + CoachTalk.core("다시 해 봐") + "|" + CoachTalk.core("아니 있다니까 왜 못 찾아") + "|" + CoachTalk.core("한 번 더 해 줘") + "|" + CoachTalk.core("계속해 줘") + "|" + CoachTalk.core("안되잖아 다시") + "|" + CoachTalk.core("1.26은 남겨 둬"));
        CoachTalk.Task file = told("내 파일에서 중복된 파일 지워 줘", "✅ 지울 옛 버전·복사본이 없어요 (파일 7개 확인)."), fileQ = told("내 파일에서 중복된 파일 지워 줘", "■ 멈췄어요."),
                yt = told("유튜브에서 아이유 노래 틀어 줘", "⚠ 끝까지 하지 못했어요."), ytOk = told("유튜브에서 아이유 노래 틀어 줘", "✅ 재생했어요."), set = told("설정에서 글자 크기 키워 줘", "❓ 어느 화면에서 할까요?");
        rel("있잖아 다시 봐", file, false, CoachTalk.RETRY);
        rel("아니 있다니까", file, false, CoachTalk.RETRY);
        rel("계속", fileQ, false, CoachTalk.RETRY);
        rel("이어서 해 줘", fileQ, false, CoachTalk.RETRY);
        rel("왜 안돼", yt, false, CoachTalk.RETRY);
        rel("못하잖아", yt, false, CoachTalk.RETRY);
        rel("다시 해 줘", ytOk, false, CoachTalk.RETRY);
        rel("1.26은 남겨 둬", fileQ, false, CoachTalk.FIX);
        rel("사진은 빼고", fileQ, false, CoachTalk.FIX);
        rel("아니 그거 말고 콘서트 영상으로", ytOk, false, CoachTalk.FIX);
        rel("콘서트 영상", yt, false, CoachTalk.FIX);
        rel("디스플레이에서", set, false, CoachTalk.FIX);
        rel("디스플레이 눌러", set, false, CoachTalk.FIX);
        rel("좀 더 크게 해 줘", set, false, CoachTalk.FIX);
        rel("볼륨도 올려 줘", ytOk, false, CoachTalk.FIX);
        rel("네이버 메일 열어 줘", yt, true, CoachTalk.NEW);
        rel("와이파이 켜 줘", yt, false, CoachTalk.NEW);
        rel("지금 몇 시야", yt, false, CoachTalk.NEW);
        rel("오늘 날씨 어때", yt, false, CoachTalk.NEW);
        rel("콘서트 영상", ytOk, false, CoachTalk.NEW);
        rel("사진첩에서 캡처한 사진 지워 줘", yt, true, CoachTalk.NEW);
        rel("알람 좀 맞춰 줘", yt, false, CoachTalk.NEW);
        rel("불 좀 꺼 줘", yt, false, CoachTalk.NEW);
        rel("엄마한테 전화", yt, false, CoachTalk.NEW);
        rel("콘서트 영상으로 틀어 줘", yt, false, CoachTalk.FIX);
        rel("더 짧게 해 줘", set, false, CoachTalk.FIX);
        check("물은 뒤에는 앱 이름 하나도 답", CoachTalk.asked(set) && !CoachTalk.asked(yt), "");
        check("20분이 지나면 새 일", CoachTalk.relate("다시 해 줘", yt, false, 1000 + CoachTalk.OPEN_MS) == CoachTalk.NEW && CoachTalk.relate("다시 해 줘", null, false, 1) == CoachTalk.NEW, "");
        check("앱 이름이 있어도 '아니 …'면 고치는 말", CoachTalk.corrects("아니 유튜브 뮤직에서 틀어 줘") && !CoachTalk.corrects("유튜브 뮤직에서 틀어 줘") && CoachTalk.order("유튜브 뮤직에서 틀어 줘") && !CoachTalk.order("콘서트 영상"), "");

        // 처음 부탁을 잃지 않는다
        String j = CoachTalk.joined(fileQ, "1.26은 남겨 둬", 300), g = CoachTalk.goal(yt, "콘서트 영상으로", "콘서트 영상 찾기", 300);
        check("파일 정리는 이어서 말해도 파일 정리", CoachPolicy.fileCleanup(j) != null && CoachTalk.keep(j).equals(java.util.Arrays.asList("1.26")), j + " " + CoachTalk.keep(j));
        check("목표에 처음 부탁과 이번 말이 같이", g.contains("아이유") && g.contains("콘서트 영상으로"), g);
        check("PC가 앞 이야기까지 읽어 냈으면 그 목표로", CoachTalk.goal(yt, "콘서트 영상으로", "유튜브에서 아이유 콘서트 영상 노래 틀기", 300).equals("유튜브에서 아이유 콘서트 영상 노래 틀기"), "");
        check("길어도 이번 말은 안 잘림", CoachTalk.joined(told(new String(new char[400]).replace('\0', '가'), ""), "사진은 빼고", 300).endsWith("사진은 빼고") && CoachTalk.joined(told(new String(new char[400]).replace('\0', '가'), ""), "사진은 빼고", 300).length() <= 300, "");
        java.util.List<java.util.List<String>> tk = new java.util.ArrayList<>(java.util.Arrays.asList(java.util.Arrays.asList("jarvis-coach-1.25.apk", "jarvis-coach-1.26.apk"), java.util.Arrays.asList("jarvis-coach-1.30.apk")));
        check("남기라고 한 것은 지울 것에서 빠짐", CoachTalk.spare(tk, CoachTalk.keep(j)) == 1 && tk.get(0).equals(java.util.Arrays.asList("jarvis-coach-1.25.apk")) && tk.get(1).size() == 2, tk.toString());
        check("'최신 버전만 남기고'는 이름이 아님", CoachTalk.keep("최신 버전만 남기고 다 지워 줘").isEmpty() && CoachTalk.keep("중복된 파일 지워 줘").isEmpty(), CoachTalk.keep("최신 버전만 남기고 다 지워 줘").toString());

        // 카톡: 받는 사람은 그대로, 내용만
        String kf = CoachTalk.kakaoFix("카톡으로 엄마한테 곧 간다고 보내 줘", "아니 10분 뒤에 간다고");
        String[] k = kf == null ? null : CoachPolicy.kakaoSend(kf);
        check("'아니 10분 뒤에 간다고' → 엄마한테, 내용만 바뀜", k != null && k[0].equals("엄마") && k[1].contains("10분 뒤에"), kf + " " + java.util.Arrays.toString(k));
        kf = CoachTalk.kakaoFix("카톡으로 엄마한테 곧 간다고 보내 줘", "아니 아빠한테 10분 뒤에 간다고 보내 줘");
        k = kf == null ? null : CoachPolicy.kakaoSend(kf);
        check("받는 사람을 바꿔 말하면 그 사람", k != null && k[0].equals("아빠"), kf);
        check("카톡 일이 아니면 그대로", CoachTalk.kakaoFix("유튜브 열어 줘", "아니 10분 뒤에 간다고") == null && CoachTalk.kakaoFix("카톡으로 엄마한테 곧 간다고 보내 줘", "사진도") == null, "");
        check("듣는 막대에 하던 일", CoachTalk.label(yt, 60_000).startsWith("유튜브에서") && CoachTalk.label(ytOk, 60_000).isEmpty() && CoachTalk.label(null, 1).isEmpty(), "");
    }

    /** 캐치테이블 결과 화면 (2026-12-22 사이트에서 본 모양): 위 막대는 읽기 전용. */
    private static java.util.List<CoachStep.Cell> ctPage(String query, String... shops) {
        java.util.List<CoachStep.Cell> c = new java.util.ArrayList<>();
        CoachStep.Cell bar = box(query, true, 170, 50, 800, 130);
        bar.enabled = false;
        c.add(bar);
        c.add(box("날짜 · 인원", true, 840, 60, 1000, 120));
        String[] chip = {"추천순", "필터", "지역", "음식 종류", "가격"};
        for (int i = 0; i < chip.length; i++) c.add(box(chip[i], true, 30 + i * 200, 1000, 200 + i * 200, 1080));
        int y = 1150;
        for (String s : shops) {
            c.add(box(s, true, 40, y, 700, y + 60));
            y += 260;
        }
        return c;
    }

    private static void v131book() {
        System.out.println("1.31 예약 이어서 (찰스님 기록 23:41~23:44 그대로)");
        java.time.LocalDate day = java.time.LocalDate.of(2026, 12, 22);
        CoachBook.Req r = CoachBook.parse("내일 1시 송도갈비4명 예약", null, day);
        CoachBook.take(r, new CoachBook.Branch("송도갈비 문정역점", "문정역점", ""));
        r.asked.add(CoachBook.Branch.alike("송도갈비 송파가락점"));
        check("앞: 문정역점으로 정해져 있음", r.place.equals("송도갈비 문정역점") && CoachBook.base(r).equals("송도갈비"), r.place + "|" + CoachBook.base(r));
        check("'다시 찾아 있어 문정역점'은 보인 다른 가게를 고른 말이 아님", CoachBook.pickBranch("다시 찾아 있어 문정역점", r.asked) == -1, "");
        String how = CoachBook.follow("다시 찾아 있어 문정역점", r, day);
        check("→ 가게 이름으로 삼지 않고 같은 지점을 다시 찾음", how.equals(CoachBook.AGAIN) && r.place.equals("송도갈비 문정역점") && r.date.equals("2026-12-23") && r.time.equals("13:00") && r.people == 4,
                how + " " + r.place + " " + r.date + " " + r.time + " " + r.people);
        how = CoachBook.follow("송도갈비 문정역점", r, day);
        check("'송도갈비 문정역점'도 같은 곳 다시", how.equals(CoachBook.AGAIN) && r.place.equals("송도갈비 문정역점"), how + " " + r.place);
        check("'있다니까 왜 못 찾아'도", CoachBook.follow("있다니까 왜 못 찾아", r, day).equals(CoachBook.AGAIN) && r.place.equals("송도갈비 문정역점"), r.place);
        CoachBook.follow("아니 율동점으로", r, day);
        check("지점만 바꿔 말하면 같은 가게의 그 지점", r.place.equals("송도갈비 율동점") && r.picked && r.time.equals("13:00") && r.people == 4, r.place);
        r.known.add(CoachBook.Branch.alike("문정송도갈비", "문정"));
        CoachBook.follow("2시로 바꿔 줘", r, day);
        check("시간만 바꿔 말하면 가게는 그대로", r.time.equals("14:00") && r.place.equals("송도갈비 율동점"), r.time + " " + r.place);
        CoachBook.follow("몽탄으로 해 줘", r, day);
        check("다른 가게로 바꿔 말하면 그 가게", r.place.equals("몽탄") && r.time.equals("14:00") && r.people == 4, r.place);
        check("찾는 말 바꾸기", CoachBook.queries("송도갈비 문정역점").equals(java.util.Arrays.asList("문정 송도갈비", "송도갈비")) && CoachBook.queries("몽탄").isEmpty(), CoachBook.queries("송도갈비 문정역점").toString());

        // 두 곳이 다 보이게, 문정 쪽이 먼저
        r = CoachBook.parse("내일 1시 송도갈비4명 예약", null, day);
        CoachBook.take(r, new CoachBook.Branch("송도갈비 문정역점", "문정역점", ""));
        r.now = r.place;
        java.util.List<CoachBook.Branch> l = new java.util.ArrayList<>(java.util.Arrays.asList(CoachBook.Branch.alike("송도갈비 송파가락점", "가락"), CoachBook.Branch.alike("문정송도갈비", "문정")));
        CoachBook.rank(r, l);
        check("문정송도갈비가 먼저", l.get(0).name.equals("문정송도갈비"), l.get(0).name);
        r.asked.addAll(l);
        r.facts.put(CoachBook.fact(r.place, "map"), "전화만");
        r.tel = "02-000-0000";
        String ask = CoachBook.askBranch(r, "캐치테이블");
        check("물을 때 까닭(전화 예약만)과 번호도", ask.contains("전화로만") && ask.contains("02-000-0000") && ask.contains("2곳"), ask);
        check("'문정송도갈비로'는 고른 것, '송도갈비 문정역점'은 고른 것이 아님", CoachBook.pickBranch("문정송도갈비로 해 줘", l) == 0 && CoachBook.pickBranch("송도갈비 문정역점", l) == -1 && CoachBook.pickBranch("첫 번째", l) == 0,
                CoachBook.pickBranch("문정송도갈비로 해 줘", l) + " " + CoachBook.pickBranch("송도갈비 문정역점", l));
        java.util.List<CoachStep.Cell> pg = ctPage("송도갈비 문정역점", "송도갈비 송파가락점", "가락 · 육류,고기요리", "문정송도갈비", "문정 · 육류,고기요리");
        check("이름 아래 지역", CoachStep.regionOf("문정송도갈비", pg).equals("문정") && CoachStep.alike("송도갈비 문정역점", pg, 2300).contains("문정송도갈비"), CoachStep.regionOf("문정송도갈비", pg) + CoachStep.alike("송도갈비 문정역점", pg, 2300));

        // 앞에 찾던 말이 남은 결과 화면 (기록 23:42:52~ '검색 화면이 뜨기를 기다림' 다섯 번)
        r = seekReq("송도갈비 문정역점", "송도갈비 문정역점", false);
        r.more.addAll(CoachBook.queries(r.query));
        java.util.List<CoachStep.Cell> old = ctPage("다시 있어 문정역점");
        StringBuilder b = new StringBuilder();
        CoachStep.Move m = null;
        for (int i = 0; i < 4; i++) {
            m = CoachStep.seek(r, old, r.query, 2300, r.mem);
            b.append(m == null ? "없음" : m.kind).append(' ');
        }
        check("잠깐 보고 → 뒤로 갔다 다시 열고 → 그래도면 막대를 눌러 새로 넣음", b.toString().equals("wait wait reopen type ") && m.cell == 0, b.toString());
        r = seekReq("송도갈비 문정역점", "송도갈비 문정역점", true);
        r.more.addAll(CoachBook.queries(r.query));
        java.util.List<CoachStep.Cell> none = ctPage("송도갈비 문정역점", "앗! 조건에 맞는 매장이 없어요.", "이런 맛집은 어때요?", "다시 だし");
        m = CoachStep.seek(r, none, r.query, 2300, r.mem);
        CoachStep.Move m2 = CoachStep.seek(r, none, r.query, 2300, r.mem);
        check("'맞는 매장이 없어요'면 한 번 더 보고 말을 줄여 다시 검색", m.kind.equals(CoachStep.WAIT) && m2.kind.equals(CoachStep.REQUERY), m.kind + " " + m2.kind);
        r.more.clear();
        check("더 바꿀 말이 없으면 끝 (추천 가게를 누르지 않음)", CoachStep.seek(r, none, r.query, 2300, r.mem).kind.equals(CoachStep.END), "");
        check("보통 가게 화면은 결과 화면이 아님", !CoachStep.resultPage(real(CoachScreens.CT_SHOP)) && !CoachStep.none(real(CoachScreens.CT_SHOP)) && !CoachStep.resultPage(real(CoachScreens.CT_FORM)), "");
        check("이미 신청한 예약을 바꾸려는 말인지", CoachBook.touches("아니 8시로 바꿔", day) && !CoachBook.touches("볼륨도 올려 줘", day), "");
        check("가게에 대해 묻는 말은 예약으로 안 봄", CoachBook.aside("송도갈비 메뉴 보여 줘") && !CoachBook.aside("송도갈비 문정역점 있다니까"), "");
    }

    private static void v130think() {
        System.out.println("1.30 막히면 스스로 판단 (찰스님 \"화면을 보고 스스로 판단해서 해결책을 찾아가면서\")");
        check("PC의 정해진 말 알아보기", CoachThink.canned("지금 화면에서 안전하게 실행할 다음 버튼을 찾지 못했어요. 화면을 조금 옮기거나 직접 눌러 주세요.") && !CoachThink.canned("갤러리를 열었어요.") && !CoachThink.canned("검색 결과에서 가게를 찾았습니다."), "");
        check("로그인·결제처럼 직접 하셔야 할 일은 이리저리 눌러 보지 않음", !CoachThink.stuck("로그인은 직접 해 주세요.") && !CoachThink.stuck("결제는 제가 할 수 없어요.") && CoachThink.stuck("검색 결과에서 가게를 찾지 못했어요.") && !CoachThink.stuck("갤러리를 열었어요."), "");
        java.util.List<CoachStep.Cell> c = mapOnly();
        java.util.List<Integer> idx = CoachThink.pick(c);
        CoachThink.Mem m = new CoachThink.Mem();
        m.note("누르기 '송도갈비' → 그대로");
        CoachStep.Cell sec = box("홍길동 010-1234-5678 hong@example.com", false, 0, 1200, 500, 1260);
        c.add(sec);
        idx = CoachThink.pick(c);
        String p = CoachThink.prompt("문정역 송도갈비 내일 1시 4명 예약", "네이버지도", c, idx, 2300, m, "");
        check("묻는 글: 2,000자 안 · 하려는 일 · 해 본 것 · 번호 붙은 화면", p.length() <= 1950 && p.contains("하려는 일: 문정역 송도갈비") && p.contains("되풀이 금지): 누르기 '송도갈비'") && p.contains("\n2 문정역 송도갈비 ") && p.contains("그림단추"), p);
        check("전화번호·메일은 안 보냄", !p.contains("5678") && !p.contains("example.com"), p);
        check("PC의 다른 기능(예약·앱 열기)을 부르는 말은 끊어서", !p.contains("예약") && p.contains("예·약") && CoachThink.plain("유튜브 열어서 재생").equals("유튜브 열·어서 재·생") && CoachThink.plain("켜 줘").equals("켜· 줘"), p);
        java.util.List<CoachStep.Cell> many = new java.util.ArrayList<>();
        for (int i = 0; i < 300; i++) many.add(box("아주 긴 단추 이름이 이어지는 화면의 칸 번호 " + i, true, 0, i * 7, 500, i * 7 + 6));
        String lp = CoachThink.prompt("가".repeat(500), "앱", many, CoachThink.pick(many), 2300, m, "나".repeat(300));
        check("칸이 많아도 2,000자 안이고 답 형식이 남아 있음", lp.length() <= 1960 && lp.contains("「할일」") && lp.endsWith("."), "" + lp.length());
        CoachThink.Step s = CoachThink.read("「까닭」결과 목록이 지도 아래에 접혀 있어요 「할일」끌어올리기", idx);
        check("답 읽기: 끌어올리기", s != null && s.kind.equals(CoachThink.SHEET) && s.why.contains("접혀"), "");
        s = CoachThink.read("까닭: 가게가 보여요. 할일: 누르기 2번", idx);
        check("괄호가 빠져도, '2번'", s != null && s.kind.equals(CoachThink.TAP) && s.cell == idx.get(1) && c.get(s.cell).s().equals("문정역 송도갈비"), "");
        s = CoachThink.read("「까닭」검색어가 비었어요「할일」입력 2=\"송도갈비\"", idx);
        check("입력할 글", s != null && s.kind.equals(CoachThink.TYPE) && s.text.equals("송도갈비"), s == null ? "" : s.text);
        s = CoachThink.read("「까닭」어느 날인지 몰라요「할일」물어보기 몇 시로 예·약할까요?", idx);
        check("물어보기", s != null && s.kind.equals(CoachThink.ASK) && s.text.equals("몇 시로 예약할까요?"), s == null ? "" : s.text);
        check("없는 번호·형식이 아닌 답은 안 함", CoachThink.read("「까닭」x「할일」누르기 88", idx) == null && CoachThink.read("네, 알겠습니다 찰스님!", idx) == null && CoachThink.read("", idx) == null && CoachThink.read(null, idx) == null && CoachThink.read("「까닭」x「할일」입력 2", idx) == null, "");
        CoachThink.Step a = CoachThink.read("「까닭」x「할일」누르기 2", idx);
        check("같은 화면에서 같은 일은 한 번만", CoachThink.fresh(m, "화면1", a) && !CoachThink.fresh(m, "화면1", a) && CoachThink.fresh(m, "화면2", a), "");
        CoachThink.Mem l = new CoachThink.Mem();
        String ord = CoachThink.ladder(l, "k", true, true) + ">" + CoachThink.ladder(l, "k", true, true) + ">" + CoachThink.ladder(l, "k", true, true) + ">" + CoachThink.ladder(l, "k", true, true);
        check("AI가 답을 못 하면 폰이 아는 차례로, 다 해 보면 멈춤", ord.equals("끌어올리기>창 닫기>아래로>") && CoachThink.ladder(l, "k2", false, false).equals("창 닫기") && CoachThink.ladder(l, "k2", false, false).isEmpty(), ord);
        check("지도 화면 알아보기", CoachThink.mapLike(mapOnly(), 2300) && !CoachThink.mapLike(mapList(), 2300) && !CoachThink.mapLike(real(CoachScreens.CT_FORM), 750), "");
        l.note("끌어올리기 → 그대로");
        String g = CoachThink.giveUp(l, "지금 화면에서 안전하게 실행할 다음 버튼을 찾지 못했어요.");
        check("못 했으면 ✅ 가 아니라 무엇을 해 봤는지", g.startsWith("⚠ 끝까지 하지 못했어요.") && g.contains("해 본 것: 끌어올리기") && !g.contains("안전하게 실행할"), g);
        l.why = "이 가게는 전화로만 받아요";
        check("AI가 짚은 까닭이 있으면 그것을", CoachThink.giveUp(l, "x").startsWith("⚠ 이 가게는 전화로만 받아요"), "");
        check("예약자 정보 화면은 AI에게 안 보냄", CoachStep.personal(java.util.Arrays.asList(box("예약자 정보", false, 0, 0, 10, 10))) && !CoachStep.personal(mapOnly()), "");
        boolean h = true;
        for (String x : new String[]{"갤러리 열어 가지고", "네이버 들어가서", "내 파일 열어서", "메일 확인하고", "사진 고른 다음에"}) h &= CoachPolicy.unfinished(x);
        for (String x : new String[]{"갤러리에서 캡처 사진 다 지워", "카톡 열어 줘", "내일 1시 4명 예약", "중복된 파일 삭제", "음악 틀어", "하고"}) h &= !CoachPolicy.unfinished(x);
        check("말이 덜 끝났으면 이어서 듣기", h, "");
    }

    /** 실제 화면 자료(CoachScreens) → 칸들. */
    static java.util.List<CoachStep.Cell> real(String screen) {
        java.util.List<CoachStep.Cell> out = new java.util.ArrayList<>();
        for (String x : screen.split(";;")) {
            int at = x.lastIndexOf('@');
            String p = x.substring(at + 1);
            int up = p.indexOf('^');
            java.util.List<CoachStep.Cell> one = cs(x.substring(0, at) + "@" + (up < 0 ? p : p.substring(0, up)));
            CoachStep.Cell c = one.get(0);
            int bar = c.text.indexOf('|');
            if (bar >= 0) {
                c.desc = c.text.substring(bar + 1);
                c.text = c.text.substring(0, bar);
            }
            if (up >= 0) c.up = Integer.parseInt(p.substring(up + 1));
            out.add(c);
        }
        return out;
    }

    /** 같은 화면에서 이어서 n 번 물었을 때의 움직임. */
    static String go(CoachBook.Req r, String screen, int n) {
        java.util.List<CoachStep.Cell> c = real(screen);
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < n; i++) {
            CoachStep.ahead += 3000;
            CoachStep.Move m = CoachStep.next(r, c, 475, 750, r.mem, java.time.LocalDate.of(2026, 12, 22));
            b.append(i == 0 ? "" : " > ").append(m == null ? "모름" : m.kind + (m.cell < 0 ? "" : ":" + c.get(m.cell).s() + "@" + c.get(m.cell).t) + (m.kind.equals("end") ? "|" + m.why : ""));
            if (m == null || m.kind.equals("end")) break;
        }
        return b.toString();
    }

    /** 화면이 차례로 바뀌는 동안의 움직임 (1.32: 안드로이드가 읽는 모양 그대로라 tidy 부터). */
    static String walk(CoachBook.Req r, int W, int H, String... screens) {
        return walk(r, W, H, 3000, screens);
    }

    /** ms = 한 번 볼 때마다 지난 것으로 칠 시간. */
    static String walk(CoachBook.Req r, int W, int H, int ms, String... screens) {
        StringBuilder b = new StringBuilder();
        for (String s : screens) {
            java.util.List<CoachStep.Cell> c = real(s);
            CoachStep.tidy(c);
            CoachStep.ahead += ms;
            CoachStep.Move m = CoachStep.next(r, c, W, H, r.mem, java.time.LocalDate.of(2026, 12, 23));
            b.append(b.length() == 0 ? "" : " > ").append(m == null ? "모름" : m.kind + (m.cell < 0 ? "" : ":" + c.get(m.cell).s()) + (m.kind.equals("end") ? "|" + m.why : ""));
        }
        return b.toString();
    }

    private static CoachStep.Cell cell(String text, int l, int t, int r, int b, boolean click) {
        CoachStep.Cell c = new CoachStep.Cell();
        c.text = text;
        c.l = l;
        c.t = t;
        c.r = r;
        c.b = b;
        c.click = click;
        return c;
    }

    /** 1.32 (찰스님 기록 00:10~00:14, 펼친 폰): 실제 사이트를 안드로이드가 읽는 모양으로 바꿔 끝까지 걸어 본다. */
    private static void v132() {
        System.out.println("1.32 펼친 폰의 실제 예약 화면");
        String mj = "문정송도갈비", d = "2026-12-24", t = "13:00";
        java.util.List<CoachStep.Cell> c = real(CoachScreens.CTW_OPEN);
        int before = c.size();
        check("쪼개진 '4'+'명'은 그대로 보면 인원 칸이 하나도 없음 (실패의 까닭)", CoachStep.peopleChips(c).isEmpty(), "" + CoachStep.peopleChips(c).size());
        CoachStep.tidy(c);
        java.util.List<Integer> pc = CoachStep.peopleChips(c);
        StringBuilder b = new StringBuilder();
        for (int i : pc) b.append(c.get(i).s()).append(c.get(i).click ? "*" : "").append(c.get(i).on ? "+ " : " ");
        check("붙여 읽으면 누를 수 있는 2명~10명, 골라진 것은 2명", b.toString().startsWith("2명*+ 3명* 4명* 5명*") && pc.size() == 9 && c.size() == before, b + "" + c.size());
        CoachBook.Req r = req(mj, d, t, 4);
        r.searched = true;
        String a = walk(r, 932, 672, CoachScreens.CTW_SHOP, CoachScreens.CTW_SHOP, CoachScreens.CTW_OPEN);
        check("가게 → 예약하기 → 화면이 그대로면 기다림 → 인원", a.equals("press:예약하기 > wait > choose:4명"), a);
        r = req(mj, d, t, 4);
        r.searched = true;
        String four = CoachScreens.CTW_TIME, on = pick(four, "4"), shop = CoachScreens.CTW_SHOP;
        a = walk(r, 932, 672, shop, pick(CoachScreens.CTW_OPEN, "2"), pick(CoachScreens.CTW_OPEN, "4"), on, shop, shop, CoachScreens.CTW_VISIT);
        check("예약하기 → 4명 → 24일 → 오후 1시 → (창이 닫힌 동안 기다림) → 확인", a.equals("press:예약하기 > choose:4명 > choose:24 > choose:오후 1:00 > wait > wait > press:확인"), a);
        r = req(mj, d, t, 4);
        r.searched = true;
        a = walk(r, 932, 672, shop, pick(CoachScreens.CTW_OPEN, "2"), pick(CoachScreens.CTW_OPEN, "2"), pick(CoachScreens.CTW_OPEN, "4"));
        check("누른 인원이 처음 값(2명)으로 되돌아가면 다시 누름", a.equals("press:예약하기 > choose:4명 > choose:4명 > choose:24"), a);
        r = req(mj, d, t, 4);
        r.searched = true;
        String grey = on.replaceAll("((오전|오후) \\d{1,2}:\\d{2}@[\\d,]+)\\*", "$1!");
        a = walk(r, 932, 672, shop, pick(CoachScreens.CTW_OPEN, "4"), grey, grey, on);
        check("시간 단추가 모두 꺼져 있으면 '마감'이 아니라 불러오는 중", a.equals("press:예약하기 > choose:24 > wait > wait > choose:오후 1:00"), a);
        r = req(mj, d, t, 4);
        r.searched = true;
        a = walk(r, 932, 672, shop, on, on, shop, shop, shop, shop, shop, shop, shop, shop);
        check("기다려도 다음 창이 안 뜨면 예약하기를 다시 눌러 처음부터", a.endsWith("wait > wait > wait > press:예약하기"), a);
        r = req(mj, "2026-12-23", t, 1);
        r.searched = true;
        r.date = "2027-01-06";
        a = walk(r, 932, 672, shop, CoachScreens.CTW_ONE, CoachScreens.CTW_ONE, CoachScreens.CTW_ONE, CoachScreens.CTW_ONE);
        check("시간 대신 뜬 안내를 그대로 말함", a.endsWith("end:1인 예약은 전화로 확인해주세요|'1인 예약은 전화로 확인해주세요' 라고 나옴"), a);

        String nm = "가온식탁";
        r = req(nm, "2026-12-24", "17:30", 4);
        r.searched = true;
        r.mem.opening = 5;
        a = walk(r, 932, 672, CoachScreens.NVW_LOAD, CoachScreens.NVW_LOAD);
        check("네이버: '로딩중'인 예약 창을 닫지 않고 기다림", a.equals("wait > wait"), a);
        r.mem.people = r.mem.date = true;
        a = walk(r, 932, 672, CoachScreens.NVW_AM, CoachScreens.NVW_PM);
        check("네이버: 오전 줄만 보이면 아래로 내려 오후 시간을 고름", a.equals("down:11:30 > choose:5:30"), a);
        c = real(CoachScreens.NVW_AM);
        CoachStep.tidy(c);
        java.time.LocalDate now = java.time.LocalDate.of(2026, 12, 23);
        int x = CoachStep.dateCell(c, java.time.LocalDate.of(2026, 12, 25), now)[0], n = CoachStep.dateCell(c, java.time.LocalDate.of(2027, 1, 7), now)[0];
        check("네이버: '25성탄절' 칸, 쪼개진 '2026 . 12' 제목에서 다음 달", x >= 0 && c.get(x).s().startsWith("25") && n == -2, x + " " + n);
        r = req(nm, "2026-12-24", "12:30", 4);
        r.mem.people = r.mem.date = true;
        a = walk(r, 932, 672, CoachScreens.NVW_PM);
        check("마감이면 뒤쪽의 가능한 시간까지 알려 줌", a.contains("오후 12시 30분 마감, 가능한 시간") && a.contains("오후 1시·"), a);

        org.json.JSONArray ns = new org.json.JSONArray();
        for (CoachStep.Cell q : real(CoachScreens.CTW_VISIT)) ns.put(new org.json.JSONObject().put("text", q.text).put("desc", q.desc));
        check("확인 카드: 쪼개진 '4'+'명'도 ✅", CoachBook.seen(req(mj, d, t, 4), CoachBook.screenText(ns)).equals("날짜 ✅ · 시간 ✅ · 인원 ✅ · 가게 ✅"), CoachBook.seen(req(mj, d, t, 4), CoachBook.screenText(ns)));

        String bi = "가온비스트로";
        r = req(bi, "2026-12-26", "12:30", 2);
        r.mem.shop = true;
        a = walk(r, 412, 850, CoachScreens.CT2_OPEN, CoachScreens.CT2_TODAY, CoachScreens.CT2_DAY);
        check("두 번째 달력: 처음 시간표가 뜬 뒤에 '26스페셜' → '오후 12:30 스페셜'", a.equals("wait > choose:26스페셜 > choose:오후 12:30 스페셜"), a);
        r = req(bi, "2026-12-26", "12:30", 2);
        r.mem.shop = true;
        a = walk(r, 412, 850, 900, CoachScreens.CT2_TODAY, CoachScreens.CT2_TODAY, CoachScreens.CT2_TODAY, CoachScreens.CT2_TODAY, CoachScreens.CT2_DAY);
        check("두 번째 달력: 시간표가 앞 날짜 그대로면 고르지 않고 기다렸다가 날짜를 다시 누름", a.equals("choose:26스페셜 > wait > wait > choose:26스페셜 > choose:오후 12:30 스페셜"), a);
        r = req(bi, "2026-12-26", "12:30", 2);
        r.mem.shop = true;
        r.kind = "catch"; // 1.36 캐치테이블은 시간을 누르면 날짜·시간·인원이 적힌 창이 떠서 거기서 맞춰 본다 → 1.2초만 기다리고 날짜를 또 누르지 않는다 (영상 13:22: 14초)
        a = walk(r, 412, 850, 700, CoachScreens.CT2_TODAY, CoachScreens.CT2_TODAY, CoachScreens.CT2_TODAY);
        check("캐치테이블: 시간표가 그대로여도 1.2초 뒤에는 시간을 고름", a.startsWith("choose:26스페셜 > wait > choose:오후 12:30"), a);
        r = req(bi, "2026-12-26", "13:00", 2);
        r.mem.shop = true;
        a = walk(r, 412, 850, CoachScreens.CT2_TODAY, CoachScreens.CT2_DAY);
        for (int i = 0; i < 9 && !a.contains("end:"); i++) a = walk(r, 412, 850, CoachScreens.CT2_DAY);
        check("앞 날짜에만 있던 '오후 1시'를 가능한 시간이라고 말하지 않음", a.contains("오후 1시 자리가 화면에 없음") && !a.substring(a.indexOf("가능한")).contains("오후 1시"), a);
        r = req(bi, "2026-12-25", "12:30", 2);
        r.mem.shop = true;
        a = walk(r, 412, 850, CoachScreens.CT2_TODAY);
        check("두 번째 달력: '25마감'은 고를 수 없다고 말함", a.contains("12월 25일은 고를 수 없음"), a);
        r = req(bi, "2026-12-30", "18:30", 3);
        r.searched = true;
        String bare = CoachScreens.CT2_COVER.substring(0, CoachScreens.CT2_COVER.indexOf("@0,0,932,672*;;"));
        a = walk(r, 932, 672, CoachScreens.CT2_COVER, bare, bare);
        check("목록의 '예약금 0원' 표시가 있어도 안내 창을 닫고 가게를 누름, '비슷한 이런 맛집' 제목은 안 누름", a.startsWith("close:닫기 > tap:" + bi) && !a.contains("비슷한"), a);
        String login = CoachScreens.CT2_COVER.replaceAll("이제 저장한 매장을[^@]*@", "로그인이 필요해요@");
        a = walk(req(bi, "2026-12-30", "18:30", 3), 932, 672, login);
        check("덮은 창이 로그인 창이면 닫지 않음", !a.startsWith("close"), a);
        r = req(bi, "2026-12-29", "19:00", 4);
        r.mem.shop = r.mem.sheet = r.mem.people = r.mem.date = r.mem.time = true;
        r.mem.after = 7;
        String hall = CoachScreens.CT2_TABLE, set = hall.replaceAll("(\\|홀@[\\d,]+\\*)", "$1+").replaceAll("다음@([\\d,]+)!", "다음@$1*");
        a = walk(r, 932, 672, hall, set);
        check("'테이블 타입 선택': 고를 수 있는 것이 홀 하나면 고르고 다음", a.equals("choose:홀 > press:다음"), a);
        String two = hall.replaceAll("(\\|룸@[\\d,]+)!", "$1*");
        r.mem.tried.clear();
        a = walk(r, 932, 672, two);
        java.util.List<CoachStep.Cell> tw = real(two);
        CoachStep.tidy(tw);
        check("둘 이상이면 정하지 않고 묻는다", a.equals("모름") && CoachStep.pickAsk(tw).equals("테이블 타입 선택: 홀·룸") && CoachStep.stage(tw) == 2, a + " " + CoachStep.pickAsk(tw));
        a = CoachBook.follow("룸으로 해 줘", r, java.time.LocalDate.of(2026, 12, 23));
        check("'룸으로 해 줘'는 가게나 지점이 아니라 그 답", a.equals(CoachBook.AGAIN) && r.place.equals(bi), a + " " + r.place);
        r.mem.tried.clear();
        a = walk(r, 932, 672, two);
        check("찰스님이 말한 룸을 고름", a.equals("choose:룸"), a);

        // 예약자 화면·최종 확정 창 (로그인이 필요해 직접 못 본다 → 캐치테이블 사이트 코드의 글로 만든 화면)
        java.util.List<CoachStep.Cell> f = new java.util.ArrayList<>();
        f.add(cell("예약자 정보", 246, 80, 400, 110, false));
        f.add(cell("모두 동의합니다.", 280, 420, 420, 445, false));
        f.add(cell("", 246, 420, 270, 444, true));
        f.add(cell("예약하기", 246, 600, 686, 650, true));
        r = req(mj, d, t, 4);
        r.mem.shop = r.mem.sheet = r.mem.people = r.mem.date = r.mem.time = true;
        CoachStep.Move m1 = CoachStep.next(r, f, 932, 672, r.mem, now), m2 = CoachStep.next(r, f, 932, 672, r.mem, now), m3 = CoachStep.next(r, f, 932, 672, r.mem, now);
        check("예약자 화면: 약관 동의(확인 카드) → 예약하기(확인 카드), 같은 화면에서 또 누르지 않음", m1 != null && m1.ask && m1.why.contains("동의") && m2 != null && m2.kind.equals("press") && f.get(m2.cell).s().equals("예약하기") && m3 == null, (m1 == null ? "" : m1.why) + "/" + (m2 == null ? "" : m2.why) + "/" + (m3 == null ? "" : m3.why));
        f.add(cell("12.23(수)", 246, 200, 400, 220, false));
        r.mem.tried.clear();
        CoachStep.Move bad = CoachStep.next(r, f, 932, 672, r.mem, now);
        check("마지막 화면의 날짜가 다르면 누르지 않고 멈춤", bad != null && bad.kind.equals("end") && bad.why.contains("12.23(수)") && CoachStep.otherDay(req(mj, "2026-12-23", t, 4), f).isEmpty(), bad == null ? "모름" : bad.why);
        java.util.List<CoachStep.Cell> s = new java.util.ArrayList<>();
        s.add(cell("예약을 최종 확정하시겠어요?", 246, 300, 686, 330, false));
        s.add(cell("다시 보지 않기", 246, 400, 400, 425, true));
        s.add(cell("취소", 246, 600, 460, 650, true));
        s.add(cell("예약 확정", 470, 600, 686, 650, true));
        CoachStep.Move m4 = CoachStep.next(r, s, 932, 672, r.mem, now);
        check("최종 확정 창: '다시 보지 않기'·취소가 아니라 '예약 확정'", m4 != null && s.get(m4.cell).s().equals("예약 확정") && CoachBook.finalPress(r, "예약 확정", "예약을 최종 확정하시겠어요?") && CoachBook.pressLevel("예약 확정") == 2, m4 == null ? "모름" : s.get(m4.cell).s());
        r.pressed = 2;
        check("마지막 단추를 누른 뒤에는 폰이 더 누르지 않음", CoachStep.next(r, s, 932, 672, r.mem, now) == null, "");
        check("결제 단추는 여전히 멈춤", CoachBook.pay("결제하기") && CoachBook.pay("밀어서 결제하기") && CoachBook.pay("50,000원 결제하기") && CoachBook.pay("예약금 0원으로 예약하기"), "");
    }

    /** 골라진 인원만 바꾼 같은 화면. */
    private static String pick(String screen, String people) {
        String[] x = screen.split(";;");
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < x.length; i++) {
            boolean radio = x[i].startsWith("@") && x[i].contains("*") && i + 1 < x.length && x[i + 1].matches("\\d{1,2}@.*");
            b.append(radio ? x[i].replace("+", "").replace("*", x[i + 1].startsWith(people + "@") ? "*+" : "*") : x[i]).append(";;");
        }
        return b.toString();
    }

    /** 1.29 실제 캐치테이블·네이버 화면으로 (1.28 은 여기서 안내 창을 못 닫고 날짜를 못 알아봤다). */
    private static void v129() {
        System.out.println("1.29 실제 예약 화면");
        String mj = "송도갈비 문정역점", d = "2026-12-23", t = "13:00";
        String a = go(req(mj, d, t, 4), CoachScreens.CT_POPUP, 2);
        check("찰스님 캡처의 안내 창을 닫음 ('예약금 0원 결제' 걸러 보기 단추가 있어도)", a.equals("close:닫기@579 > 모름"), a);
        java.util.List<CoachStep.Cell> pins = real(CoachScreens.CT_PINS), card = real(CoachScreens.CT_CARD);
        check("없는 지점이면 비슷한 이름을 물을 거리로만", CoachStep.alike(mj, pins, 750).toString().equals("[송도갈비 송파가락점, 문정송도갈비]") && go(req(mj, d, t, 4), CoachScreens.CT_PINS, 1).equals("모름") && go(req(mj, d, t, 4), CoachScreens.CT_CARD, 1).equals("모름"), CoachStep.alike(mj, pins, 750).toString());
        check("'송도갈비'만 말했을 때도 '문정송도갈비'는 다른 이름", CoachStep.alike("송도갈비", card, 750).toString().equals("[문정송도갈비]") && CoachStep.shopCell(card, "송도갈비", 750) < 0, "");
        check("가게 화면·예약 창에서는 안 물음", CoachStep.alike(mj, real(CoachScreens.CT_SHOP), 750).isEmpty() && CoachStep.alike(mj, real(CoachScreens.CT_FORM), 750).isEmpty(), "");
        a = go(req("문정송도갈비", d, t, 4), CoachScreens.CT_CARD, 1);
        check("지도 핀이 아니라 가게 카드의 이름", a.equals("tap:문정송도갈비@591"), a);
        a = go(req("문정송도갈비", d, t, 4), CoachScreens.CT_SHOP, 1);
        check("가게 화면 → 예약하기", a.equals("press:예약하기@688"), a);
        check("이름이 뒤에 붙은 다른 가게의 예약 단추는 안 누름", go(req("송도갈비", d, t, 4), CoachScreens.CT_SHOP, 1).equals("모름") && go(req(mj, d, t, 4), CoachScreens.CT_SHOP, 1).equals("모름"), "");
        a = go(req("송도갈비 송파가락점", d, t, 4), CoachScreens.CT_CALL, 1);
        check("'전화 예약하기'뿐인 가게", a.contains("온라인 예약은 안 받고 전화 예약만"), a);
        a = go(req("문정송도갈비", d, t, 4), CoachScreens.CT_FORM, 3);
        check("예약 창: 인원 → 시간 (날짜는 이미 골라짐, 뒤에 깔린 시간표 말고)", a.equals("choose:4 명@552 > choose:오후 1:00@625 > wait"), a);
        a = go(req("문정송도갈비", "2026-12-24", t, 6), CoachScreens.CT_FORM, 2);
        check("날짜 칸 '목요일, 12월 24, 2026'", a.equals("choose:6 명@552 > choose:24@386"), a);
        a = go(req("문정송도갈비", "2027-02-10", t, 6), CoachScreens.CT_FORM, 2);
        check("다음 달 단추 'Next page'", a.equals("choose:6 명@552 > tap:Next page@166"), a);
        a = go(req("문정송도갈비", d, t, 4), CoachScreens.CT_VISIT, 6);
        check("인원이 2명에 머문 확인 창 → 취소하고 다시, 계속 그러면 멈춤", a.startsWith("wait > tap:취소@682 > wait > tap:취소@682 > wait > end:") && a.contains("인원이 4명이 아니라 2명") && a.contains("누르지 않음"), a);
        check("취소한 뒤 처음부터 다시 고름", ((java.util.function.Supplier<String>) () -> {
            CoachBook.Req r = req("문정송도갈비", d, t, 4);
            go(r, CoachScreens.CT_FORM, 2);
            go(r, CoachScreens.CT_VISIT, 2);
            return go(r, CoachScreens.CT_FORM, 3);
        }).get().matches("choose:[35] 명@552 > choose:4 명@552 > choose:오후 1:00@625"), ""); // 1.36 이미 골라진 4명을 또 누르면 아무 일이 없어, 옆 인원을 눌렀다가
        a = go(req("문정송도갈비", d, t, 2), CoachScreens.CT_VISIT, 5);
        check("확인 창이 다 맞으면 확인 — 안 넘어가면 한 번 더, 그래도면 눌러 달라고 부탁, 그다음엔 멈춤 (1.36)", a.startsWith("press:확인@682 > press:확인@682 > help:확인@682 > end:"), a);
        check("시간·날짜가 다르면 확인 안 누름", go(req("문정송도갈비", d, "18:00", 2), CoachScreens.CT_VISIT, 2).equals("wait > tap:취소@682") && go(req("문정송도갈비", "2026-12-24", t, 2), CoachScreens.CT_VISIT, 2).equals("wait > tap:취소@682"), "");
        CoachBook.Req ov = req("강남면옥", d, t, 2);
        CoachStep.Move om = CoachStep.next(ov, real(CoachScreens.CT_VISIT), W, H, ov.mem, java.time.LocalDate.of(2026, 12, 22));
        check("창에 적힌 가게 이름이 다르면 확인 카드에 보여 드리고 누름 (1.35 — 전에는 못 알아봄)", om != null && om.kind.equals("press") && om.ask && ov.note.contains("문정송도갈비"), om == null ? "모름" : om.kind + om.ask + ov.note);
        String vs = "내일 방문이 맞으신가요? | 방문 일정을 다시 한번 확인해 주세요. | 문정송도갈비 | 12.23(수) | 오후 1:00 | 2 명 | 취소 | 확인";
        check("그 확인도 확인 카드를 거침", CoachBook.finalPress(req("문정송도갈비", d, t, 2), "확인", vs) && CoachBook.pressLevel("확인", vs) == 1 && CoachBook.pressLevel("확인", "예약을 신청하시겠어요?") == 2 && !CoachBook.finalPress(req("문정송도갈비", d, t, 2), "확인", "위치 정보를 허용해 주세요"), "");

        check("0칸 = 못 읽은 화면 (1.37, 기록 17:10:31)", CoachStep.blank(new java.util.ArrayList<>()) && CoachStep.blank(cs("@0,0,1248,2340*")), "");
        check("글이나 입력 칸이 하나라도 있으면 읽은 화면", !CoachStep.blank(cs("예약하기@40,2200,1200,2300*")) && !CoachStep.blank(cs("@40,600,1200,700~")) && !CoachStep.blank(real(CoachScreens.CT_FORM)), "");
        CoachBook.Req bl = req("송도갈비 문정점", d, t, 4);
        bl.open = "캐치테이블";
        bl.facts.put("송도갈비 문정점|map", "전화 예약");
        bl.tel = "02-000-6628";
        check("예약을 받는 앱을 알면 '전화로만 받아요'라고 하지 않음 (1.37)", CoachBook.failHead(bl).contains("캐치테이블에서 예약을 받는 곳인데") && !CoachBook.failHead(bl).contains("전화로만"), CoachBook.failHead(bl));
        CoachBook.Req n = req(mj, d, t, 4);
        a = go(n, CoachScreens.NV_NONE, 3);
        check("네이버: 편의 설명의 '예약, 단체 이용 가능'은 단추가 아님 → 전화번호와 함께 끝", a.startsWith("down > down > end|") && a.contains("온라인 예약 단추가 없음") && CoachBook.phone(a).equals("02-449-6628"), a);
        a = go(req(mj, d, t, 4), CoachScreens.NV_NONE + "빈자리 예약 보기@20,600,200,640*;;", 3);
        check("이름을 모르는 예약 단추가 있으면 '예약 없음'으로 끝내지 않음", a.equals("모름"), a);
        a = go(req("가온식탁", "2026-12-24", t, 2), CoachScreens.NV_SHOP, 1);
        check("네이버: 예약 단추", a.equals("press:예약@473"), a);
        check("네이버: 예약 상품까지 내려 보기 → 예약하기", go(req("가온식탁", "2026-12-24", t, 2), CoachScreens.NV_BIZ, 1).equals("down") && go(req("가온식탁", "2026-12-24", t, 2), CoachScreens.NV_ITEM, 1).equals("press:예약하기@689"), go(req("가온식탁", "2026-12-24", t, 2), CoachScreens.NV_ITEM, 1));
        a = go(req("가온식탁", "2026-12-24", t, 2), CoachScreens.NV_FORM, 9);
        check("네이버: 인원 → 날짜 → 기다림(1.32 부터 네 번), 꺼진 '다음'은 끝내 안 누름", a.equals("choose:2명@208 > choose:24@589 > wait > wait > wait > wait > 모름"), a);
        a = go(req("가온식탁", "2027-01-08", t, 2), CoachScreens.NV_FORM, 2);
        check("네이버: '2026 . 12' 달력에서 다음 달", a.equals("choose:2명@208 > tap:다음달@331"), a);
        a = go(req("가온식탁", "2026-12-24", t, 8), CoachScreens.NV_FORM, 3);
        check("네이버: 6명까지인 가게", a.contains("8명은 온라인으로 고를 수 없음 (6명까지 보임)"), a);
        a = go(req("가온식탁", "2026-12-24", t, 2), CoachScreens.NV_TIME, 2);
        check("네이버: 오후 1시", a.equals("choose:24@376 > choose:1:00@631"), a);
        a = go(req("가온식탁", "2026-12-24", "11:30", 2), CoachScreens.NV_TIME, 2);
        check("네이버: 꺼진 11:30 은 마감", a.contains("오전 11시 30분 마감") && a.contains("오전 11시"), a);
        a = go(req("가온식탁", "2026-12-24", "17:00", 2), CoachScreens.NV_TIME, 6);
        check("네이버: '닫기·다음' 줄에 깔린 시간은 누르지 않고 내림", a.equals("choose:24@376 > down:5:00@727 > down:5:00@727 > down:5:00@727 > 모름"), a);
        a = go(req("가온식탁", "2026-12-24", "14:00", 2), CoachScreens.NV_TIME, 2);
        check("네이버: 반쯤 가려진 시간도", a.equals("choose:24@376 > down:2:00@679"), a);
        a = go(req("가온식탁", "2026-12-24", t, 2), CoachScreens.NV_DONE, 3);
        check("네이버: 다 고르면 켜진 '다음'", a.equals("choose:24@376 > choose:1:00@631 > press:다음@700") || a.equals("choose:24@376 > press:다음@700"), a);
        check("네이버: 예약 창의 닫기는 안 누름", CoachStep.popup(real(CoachScreens.NV_TIME), 475, 750, true) == null && CoachStep.popup(real(CoachScreens.CT_FORM), 475, 750, true) == null, "");

        // 비슷한 이름 묻기
        CoachBook.Req k = req(mj, d, t, 4);
        for (String x : CoachStep.alike(mj, pins, 750)) k.asked.add(CoachBook.Branch.alike(x));
        a = CoachBook.askBranch(k, "캐치테이블");
        check("묻는 글", a.contains("캐치테이블에는 '송도갈비 문정역점'이(가) 안 보이고") && a.contains("2곳"), a);
        CoachBook.Req mix = req("송도갈비", d, t, 4);
        mix.asked.add(new CoachBook.Branch("송도갈비 송파가락점", "송파가락점", ""));
        mix.asked.add(CoachBook.Branch.alike("문정송도갈비"));
        check("같은 이름의 지점이 섞여 있으면 '여러 곳'", CoachBook.askBranch(mix, "캐치테이블").contains("여러 곳이에요") && !CoachBook.askBranch(mix, "캐치테이블").contains("안 보이고"), "");
        check("답 알아듣기", CoachBook.pickBranch("문정송도갈비로 해 줘", k.asked) == 1 && CoachBook.pickBranch("첫 번째", k.asked) == 0 && CoachBook.pickBranch("송파가락점", k.asked) == 0 && CoachBook.pickBranch("문정으로", k.asked) == 1 && CoachBook.pickBranch("송도갈비로", k.asked) == -1, "" + CoachBook.pickBranch("송파가락점", k.asked));
        boolean[] auto = {false};
        CoachBook.Req w = req("", d, t, 4);
        w.place = "송도갈비";
        w.area = "문정동";
        java.util.List<CoachBook.Branch> l = new java.util.ArrayList<>(java.util.Collections.singletonList(CoachBook.Branch.alike("문정송도갈비")));
        check("비슷한 이름 하나뿐이어도 저절로 안 고름", CoachBook.choose(w, l, auto).size() == 1 && !auto[0], "");
        CoachBook.take(k, k.asked.get(1));
        check("고르면 그 가게로", k.place.equals("문정송도갈비") && k.picked && k.area.isEmpty() && !CoachBook.needBranch(k), k.place);
    }

    /** 1.28 찰스님 캡처(7:55 캐치테이블 안내 창, 7:57 '같은 버튼을 눌러도 화면이 바뀌지 않아요') — 예약의 뻔한 단계를 폰이 직접. */
    private static void v128() {
        System.out.println("1.28 예약을 폰이 직접");
        String[] list = {"송도갈비 문정역점@150,150,900,220~", "날짜 · 인원@940,150,1160,220*", "예약 1@980,290,1110,360*", "d:내주변@1040,790,1200,890*", "추천순@60,1000,260,1090*",
                "송도갈비 문정역점@52,1160,700,1220*", "5.0 (1)@52,1240,300,1290", "d:매장 사진@52,1312,546,1700*", "d:매장 사진 2@550,1312,864,1700*", "영업중 • 11:30-22:00@52,1720,430,1780", "점심 2 - 5만원 • 저녁 3 - 8만원@52,1780,560,1840"};
        java.util.List<String> over = new java.util.ArrayList<>(java.util.Arrays.asList(list));
        over.add("@569,1590,679,1700*"); // 캡처 그대로: 가운데 아래 글자 없는 ✕
        CoachBook.Req r = req("송도갈비 문정역점", "2026-12-23", "13:00", 4);
        check("캡처: 뒤가 같이 읽히는 안내 창의 ✕", mv(r, cs(over)).equals("close:"), mv(req("송도갈비 문정역점", "2026-12-23", "13:00", 4), cs(over)));
        check("같은 창은 한 번만 닫아 보고 가게로", mv(r, cs(over)).equals("tap:송도갈비 문정역점"), "");
        check("캡처: 안내 창만 읽힐 때", mv(req("송도갈비", "2026-12-23", "13:00", 4), cs("d:저장 매장 안내@191,409,1057,1527", "@569,1590,679,1700*")).equals("close:"), "");
        check("다시 보지 않기", mv(req("송도갈비", "2026-12-23", "13:00", 4), cs("연말 이벤트@200,500,900,560", "오늘 하루 보지 않기@200,1500,600,1580*", "닫기@700,1500,1000,1580*")).equals("close:오늘 하루 보지 않기"), "");
        java.util.List<CoachStep.Cell> card = cs("매장 카드@50,1300,1200,1700*", "@569,1590,679,1700*", "매장 이름@60,500,400,560", "리뷰 보기@60,600,400,660", "하나@60,700,400,760", "두울@60,800,400,860", "세엣@60,900,400,960", "네엣@60,1000,400,1060");
        card.get(1).up = 0;
        check("카드 안의 글자 없는 단추(찜 등)는 창 닫기가 아님", CoachStep.popup(card, W, H, false) == null, "");
        check("안내 창 없으면 바로 가게", mv(req("송도갈비 문정역점", "2026-12-23", "13:00", 4), cs(list)).equals("tap:송도갈비 문정역점"), "");
        check("로그인·결제 화면은 닫지 않음", CoachStep.popup(cs("로그인이 필요해요@200,800,900,860", "닫기@300,1500,900,1580*"), W, H, true) == null
                && CoachStep.popup(cs("예약금 결제@200,800,900,860", "@569,1590,679,1700*"), W, H, true) == null, "");
        check("인터넷 창 맨 위의 '닫기'는 안 누름", CoachStep.popup(cs("닫기@20,120,140,200*", "네이버 예약@300,120,800,200"), W, H, true) == null, "");
        check("지도 목록의 다른 가게는 안 고름", CoachStep.shopCell(cs("송도갈비탕 본점@50,900,600,960*", "송도갈비 파주교하점@50,1200,600,1260*"), "송도갈비 문정역점", H) == -1, "");

        // 네이버 지도: 가게 화면의 '예약'은 누르고, 앱 맨 아래 메뉴의 '예약' 탭은 아님
        String[] nav = {"홈@20,1860,220,1950*", "발견@260,1860,460,1950*", "예약@500,1860,700,1950*", "대중교통@740,1860,960,1950*", "MY@1000,1860,1200,1950*"};
        String[] place = {"송도갈비 문정역점@60,900,700,970", "육류,고기요리@60,980,400,1030", "출발@60,1100,200,1180*", "도착@220,1100,360,1180*", "저장@400,1100,500,1180*", "공유@520,1100,640,1180*", "전화@660,1100,800,1180*",
                "홈@60,1300,200,1380*", "메뉴@220,1300,360,1380*", "리뷰@380,1300,520,1380*"};
        java.util.List<String> p1 = new java.util.ArrayList<>(java.util.Arrays.asList(place));
        p1.add(5, "예약@820,1100,960,1180*");
        p1.addAll(java.util.Arrays.asList(nav));
        check("가게 화면의 예약 단추", mv(req("송도갈비 문정역점", "2026-12-23", "13:00", 4), cs(p1)).equals("press:예약"), "");
        java.util.List<String> p2 = new java.util.ArrayList<>(java.util.Arrays.asList(place));
        p2.add("02-123-4567@60,1500,400,1560*");
        p2.addAll(java.util.Arrays.asList(nav));
        CoachBook.Req no = req("송도갈비 문정역점", "2026-12-23", "13:00", 4);
        String a1 = mv(no, cs(p2)), a2 = mv(no, cs(p2)), a3 = mv(no, cs(p2));
        check("온라인 예약이 없는 가게 → 내려 보고 전화번호까지", a1.equals("down:") && a2.equals("down:") && a3.startsWith("end:") && a3.contains("예약 단추가 없음") && a3.contains("02-123-4567") && CoachBook.phone(a3).equals("02-123-4567"), a3);
        check("그 까닭은 다음 앱으로", CoachBook.outcome("❓ 예약불가: 가게 화면에 온라인 예약 단추가 없음, 전화 예약 02-123-4567", 0, false).equals(CoachBook.NEXT), "");
        check("여러 가게 목록은 가게 화면이 아님", !CoachStep.detail(cs("송도갈비 문정역점@60,500,700,560", "출발@60,600,200,680*", "도착@220,600,360,680*", "저장@400,600,500,680*", "송도갈비 위례점@60,900,700,960", "출발@60,1000,200,1080*", "도착@220,1000,360,1080*"), H), "");

        // 예약 창: 인원 → 날짜 → 시간 → 다음
        java.util.List<String> f = new java.util.ArrayList<>();
        for (int i = 1; i <= 6; i++) f.add(i + "명@" + (i * 180 - 120) + ",300," + (i * 180 + 30) + ",380*" + (i == 2 ? "+" : ""));
        f.add("2026년 12월@400,450,800,510");
        f.add("@860,450,920,510*");
        month(f, 600, 2, 31, 2, true, 22); // 2026-12-01 은 화요일, 뒤에 1월 1·2일
        f.add("오전@60,1250,160,1300");
        f.add("11:30@60,1310,260,1380*");
        f.add("오후@60,1400,160,1450");
        f.add("12:00@60,1460,260,1530*");
        f.add("1:00@280,1460,480,1530*");
        f.add("5:30@500,1460,700,1530*!");
        f.add("다음@60,1800,1180,1900*");
        CoachBook.Req q = req("송도갈비 문정역점", "2026-12-23", "13:00", 4);
        java.util.List<String> f4 = new java.util.ArrayList<>(f); // 4명을 누르면 고른 표시가 4명으로
        for (int i = 0; i < f4.size(); i++) f4.set(i, f4.get(i).startsWith("2명@") ? f4.get(i).replace("+", "") : f4.get(i).startsWith("4명@") ? f4.get(i) + "+" : f4.get(i));
        java.util.List<String> f5 = new java.util.ArrayList<>(f4); // 23일을 누르면 고른 표시가 23일로
        for (int i = 0; i < f5.size(); i++) if (f5.get(i).startsWith("23@")) f5.set(i, f5.get(i) + "+");
        String s1 = mv(q, cs(f)), s2 = mv(q, cs(f4)), s3 = mv(q, cs(f5)), s4 = mv(q, cs(f5));
        check("인원 → 날짜 → 시간 → 다음", s1.equals("choose:4명") && s2.equals("choose:23") && s3.equals("choose:1:00") && s4.equals("press:다음"), s1 + " " + s2 + " " + s3 + " " + s4);
        java.util.List<CoachStep.Cell> fc = cs(f);
        check("앞·뒤 달의 같은 숫자와 안 헷갈림", fc.get(CoachStep.dateCell(fc, java.time.LocalDate.of(2026, 12, 30), java.time.LocalDate.of(2026, 12, 22))[0]).t > 900
                && fc.get(CoachStep.dateCell(fc, java.time.LocalDate.of(2026, 12, 23), java.time.LocalDate.of(2026, 12, 22))[0]).t == 900, "");
        int[] nm = CoachStep.dateCell(fc, java.time.LocalDate.of(2027, 1, 2), java.time.LocalDate.of(2026, 12, 22));
        check("다음 달은 달을 넘겨서 (이어 보이는 1·2일을 누르지 않고)", nm[0] == -2 && nm[1] >= 0 && fc.get(nm[1]).l == 860, java.util.Arrays.toString(nm));
        CoachBook.Req off = req("송도갈비 문정역점", "2026-12-23", "17:30", 4);
        mv(off, cs(f));
        mv(off, cs(f4));
        String e1 = mv(off, cs(f5));
        check("마감이면 지어내지 않고 보이는 시간만", e1.startsWith("end:") && e1.contains("오후 5시 30분 마감") && e1.contains("오후 1시") && !e1.contains("5시 30분·"), e1);
        CoachBook.Req gone = req("송도갈비 문정역점", "2026-12-23", "20:00", 4);
        String e2 = "";
        for (int i = 0; i < 9 && !e2.startsWith("end:"); i++) e2 = mv(gone, cs(i == 0 ? f : i == 1 ? f4 : f5));
        check("없는 시간은 더 찾아보고 말함", e2.contains("오후 8시 자리가 화면에 없음") && e2.contains("가능한 시간"), e2);
        CoachBook.Req big = req("송도갈비 문정역점", "2026-12-23", "13:00", 8);
        check("안 보이는 인원은 줄을 넘김", mv(big, cs(f)).equals("swipe:6명"), "");
        check("다른 날짜 시간표에서는 시간을 안 고름", !mv(req("송도갈비 문정역점", "2026-12-25", "13:00", 4), cs("오늘 12.22(화) · 2명@60,300,800,380", "오후 12:00@60,500,300,560*", "오후 1:00@320,500,560,560*", "오후 5:00@580,500,800,560*")).contains("1:00"), "");
        check("영업시간은 시간표가 아님", CoachStep.times(cs("11:30-22:00@0,0,10,10*", "22:00 영업 종료@0,0,10,10*", "21:00 라스트오더@0,0,10,10*"), null).isEmpty(), "");
        java.util.List<String> at = new java.util.ArrayList<>();
        CoachStep.times(cs("오전 11:30@0,0,9,9*", "오후 12:00@0,0,9,9*", "13:00@0,0,9,9*", "오후 7시 30분@0,0,9,9*", "PM 6:00@0,0,9,9*"), at);
        check("시간 글 읽기", at.toString().equals("[11:30, 12:00, 13:00, 19:30, 18:00]"), at.toString());
        check("가게 화면에 시간표가 같이 있으면 날짜·인원 칸부터", mv(req("송도갈비 문정역점", "2026-12-25", "13:00", 4), cs("송도갈비 문정역점@60,200,700,260", "홈@60,300,200,380*", "메뉴@220,300,360,380*", "리뷰@380,300,520,380*", "12.22 (화) · 2명@60,500,800,580*",
                "오후 12:00@60,700,300,760*", "오후 1:00@320,700,560,760*", "오후 5:00@580,700,800,760*", "예약하기@60,1800,1180,1900*")).equals("tap:12.22 (화) · 2명"), "");
        CoachBook.Req fin = req("송도갈비 문정역점", "2026-12-23", "13:00", 4);
        fin.pressed = 2;
        check("마지막 단추를 누른 뒤엔 더 안 누름", mv(fin, cs(f)).equals("모름") && mv(fin, cs(list)).equals("모름"), "");
        CoachBook.Req can = req("송도갈비 문정역점", "2026-12-23", "13:00", 4);
        can.cancel = true;
        check("취소는 그대로 PC 길", mv(can, cs(f)).equals("모름") && mv(can, cs(list)).equals("모름"), "");
        check("예약자·약관 화면은 PC 가 보고 확인 카드로", mv(req("송도갈비 문정역점", "2026-12-23", "13:00", 4), cs("예약자 정보@60,300,500,360", "송도갈비 문정역점@60,400,700,460*", "약관 동의@60,900,500,960*", "예약 신청하기@60,1800,1180,1900*")).equals("모름"), "");

        // 처음부터 끝까지: 안내 창 → 목록 → 가게 → 예약 창(다음 달) → 확인 단추
        CoachBook.Req g = req("송도갈비 문정역점", "2027-01-08", "18:00", 4);
        String at0 = "popup";
        StringBuilder path = new StringBuilder();
        boolean ppl = false, day = false, tm = false;
        for (int i = 0; i < 20 && !at0.equals("final") && !at0.equals("bad"); i++) {
            java.util.List<String> scr = new java.util.ArrayList<>();
            if (at0.equals("popup")) scr = over;
            else if (at0.equals("list")) scr.addAll(java.util.Arrays.asList(list));
            else if (at0.equals("place")) scr = p1;
            else {
                for (int k = 1; k <= 6; k++) scr.add(k + "명@" + (k * 180 - 120) + ",300," + (k * 180 + 30) + ",380*" + (ppl && k == 4 ? "+" : ""));
                scr.add((at0.equals("dec") ? "2026년 12월" : "2027년 1월") + "@400,450,800,510");
                scr.add("@860,450,920,510*");
                if (at0.equals("dec")) month(scr, 600, 2, 31, 0, true, 22);
                else month(scr, 600, 5, 31, 0, true, 0);
                if (day) for (String t : new String[]{"오후 5:00@60,1310,260,1380*", "오후 6:00@280,1310,480,1380*", "오후 7:00@500,1310,700,1380*"}) scr.add(t);
                scr.add("다음@60,1800,1180,1900*");
            }
            String m = mv(g, cs(scr));
            path.append(m).append(" → ");
            if (at0.equals("popup") && m.equals("close:")) at0 = "list";
            else if (at0.equals("list") && m.equals("tap:송도갈비 문정역점")) at0 = "place";
            else if (at0.equals("place") && m.equals("press:예약")) at0 = "dec";
            else if (m.equals("choose:4명")) ppl = true;
            else if (at0.equals("dec") && m.equals("tap:")) at0 = "jan";
            else if (at0.equals("jan") && m.equals("choose:8")) day = true;
            else if (m.equals("choose:오후 6:00")) tm = true;
            else if (m.equals("press:다음") && ppl && day && tm) at0 = "final";
            else if (!m.startsWith("wait")) at0 = "bad";
        }
        check("가짜 예약 앱을 처음부터 확인 단추까지", at0.equals("final"), path.toString());
        check("막힌 곳을 그대로 말함", new CoachStep.Mem().where("").contains("가게 화면까지 가지 못했어요") && g.mem.where("").contains("골랐는데"), "");
        check("PC 의 되풀이 멈춤을 알아봄 (캡처)", CoachPolicy.stuckAsk("같은 버튼을 눌러도 화면이 바뀌지 않아요. 다른 앱으로 열거나 직접 눌러 주실래요?") && !CoachPolicy.stuckAsk("어느 지점으로 예약할까요?") && !CoachPolicy.stuckAsk("예약불가: 7시 마감"), "");
        check("고르는 칸은 두 번 안 누름", CoachStep.choice("4명") && CoachStep.choice("오후 1:00") && CoachStep.choice("23") && !CoachStep.choice("예약하기") && !CoachStep.choice("송도갈비 문정역점"), "");
        check("예약 때 먼저 보낼 글", CoachBook.useful(q, "송도갈비 문정역점") && CoachBook.useful(q, "오후 1:00") && !CoachBook.useful(q, "블루리본"), "");
    }

    /** 1.27 (main 이 너무 길어 이름이 겹쳐 따로). */
    private static void v127(java.time.LocalDate td) throws Exception {
        // ---------- 1.27 ----------
        System.out.println("1.27 지점 묻기 · 파일 메뉴 · 삭제 끝까지 (찰스님 \"삭제가 안 되잖아\", \"어느 지점으로 예약할까요? 물어봐야지\")");
        { // 지점
            CoachBook.Req g = CoachBook.parse("송도갈비 내일 저녁 7시 6명 예약해 줘", null, td);
            List<String> list = java.util.Arrays.asList("송도갈비", "영업 중 · 육류,고기요리", "송도갈비 파주교하점", "4.5", "리뷰 50", "경기 파주시 교하동", "예약", "송도갈비 문정점", "서울 송파구 문정동", "예약",
                    "송도갈비 위례점, 4.4점, 서울 송파구 장지동", "송도갈비탕 본점", "송도갈비 음식점", "송도갈비 4.5점", "송도갈비 맛있어요");
            List<CoachBook.Branch> bl = CoachBook.branches(CoachBook.brand(g), list);
            List<String> nm = new java.util.ArrayList<>();
            for (CoachBook.Branch x : bl) nm.add(x.label());
            check("화면에서 지점 읽기 (이름만 비슷한 가게·평점·분류는 아님)", nm.toString().equals("[송도갈비 파주교하점 (경기 파주시 교하동), 송도갈비 문정점 (서울 송파구 문정동), 송도갈비 위례점 (서울 송파구 장지동)]"), nm.toString());
            boolean[] au = {false};
            check("가게 이름만 말하면 지점을 물어야 함", CoachBook.needBranch(g) && CoachBook.choose(g, bl, au).size() == 3 && !au[0], "");
            g.asked.addAll(bl);
            String q = CoachBook.askBranch(g, "네이버 지도");
            check("묻는 글", q.contains("어느 지점으로 예약할까요?") && q.contains("3곳") && q.contains("12월 23일(수) 오후 7시 6명"), q);
            check("답: 이름·지역·번째", CoachBook.pickBranch("문정점으로 해 줘", bl) == 1 && CoachBook.pickBranch("파주교하점", bl) == 0 && CoachBook.pickBranch("위례로", bl) == 2 && CoachBook.pickBranch("두 번째", bl) == 1
                    && CoachBook.pickBranch("3번으로 해줘", bl) == 2 && CoachBook.pickBranch("파주로 해줘", bl) == 0 && CoachBook.pickBranch("마지막 거", bl) == 2, "");
            check("답이 아니거나 둘 다 맞으면 고르지 않음", CoachBook.pickBranch("송파로", bl) == -1 && CoachBook.pickBranch("아니", bl) == -1 && CoachBook.pickBranch("응", bl) == -1 && CoachBook.pickBranch("내 파일에서 중복 파일 삭제해 줘", bl) == -1, "");
            check("딴 얘기는 지점 답으로 안 봄", CoachBook.pickBranch("파주 날씨 알려 줘", bl) == -1 && CoachBook.pickBranch("위례점 말고 다른 지점", bl) == -1 && CoachBook.pickBranch("문정점으로 8시에 해 줘", bl) == 1, "");
            CoachBook.take(g, bl.get(1));
            g.now = g.place;
            g.appLabel = "네이버 지도";
            check("고르면 그 지점 이름으로 예약", !CoachBook.needBranch(g) && CoachBook.goal(g).contains("'송도갈비 문정점' 식당을") && g.asked.isEmpty(), CoachBook.goal(g));
            check("확인 카드: 다른 지점 화면이면 알림", CoachBook.confirmText(g, "예약 신청", "송도갈비 파주교하점 | 12월 23일 | 오후 7:00 | 6명").contains("⚠ 화면의 가게는 '송도갈비 파주교하점'")
                    && !CoachBook.confirmText(g, "예약 신청", "송도갈비 문정점 | 12월 23일 | 오후 7:00 | 6명").contains("⚠"), CoachBook.confirmText(g, "예약 신청", "송도갈비 파주교하점 | 6명"));
            check("가게 ✅ 는 지점까지 맞을 때만", CoachBook.seen(g, "송도갈비 문정점 | 6명").endsWith("가게 ✅") && CoachBook.seen(g, "송도갈비 파주교하점 | 6명").endsWith("가게 ✅(지점 ❓)"), "");
            CoachBook.parse("8시로 바꿔 줘", g, td);
            check("시간만 바꾸면 지점은 그대로", g.picked && g.place.equals("송도갈비 문정점"), g.place);
            CoachBook.parse("우래옥으로 해 줘", g, td);
            check("가게를 바꾸면 지점은 다시", !g.picked && CoachBook.needBranch(g), g.place);

            CoachBook.Req m1 = CoachBook.parse("문정동 송도갈비 내일 7시 6명 예약해 줘", null, td);
            List<CoachBook.Branch> c1x = CoachBook.choose(m1, bl, au);
            check("지역을 말했고 맞는 지점이 하나면 묻지 않고 그곳", au[0] && c1x.size() == 1 && c1x.get(0).suffix.equals("문정점"), "");
            List<CoachBook.Branch> only = CoachBook.branches("송도갈비", java.util.Arrays.asList("송도갈비 파주교하점", "4.5", "리뷰 50개", "파주", "육류,고기요리", "경기도 파주시 교하동", "예약하기"));
            c1x = CoachBook.choose(m1, only, au);
            m1.asked.addAll(c1x);
            check("찰스님 캡처: 말한 곳과 다른 지점 하나뿐이면 그냥 가지 않고 물음", !au[0] && c1x.size() == 1 && CoachBook.askBranch(m1, "캐치테이블").startsWith("문정동에서는 '송도갈비'을(를) 못 찾았어요") && CoachBook.askBranch(m1, "캐치테이블").contains("여기로 예약할까요?"), CoachBook.askBranch(m1, "캐치테이블"));
            check("하나일 때 '응'은 그곳", CoachBook.pickBranch("응", only) == 0 && CoachBook.pickBranch("여기로 해 줘", only) == 0 && CoachBook.pickBranch("아니", only) == -1, "");
            CoachBook.Req sp = CoachBook.parse("송도 갈비 내일 7시 6명 예약해 줘", null, td);
            check("받아쓰기가 '송도 갈비'로 띄어 써도 지점을 물음", CoachBook.needBranch(sp) && CoachBook.brand(sp).equals("송도갈비") && CoachBook.choose(sp, bl, au).size() == 3 && !au[0], CoachBook.brand(sp));
            check("이름 띄어 쓴 화면도", CoachBook.branches("송도갈비", java.util.Arrays.asList("송도 갈비 문정 본점")).size() == 1 && CoachBook.branches("송도갈비", java.util.Arrays.asList("1. 송도갈비(위례점)")).size() == 1, "");
            check("지점을 말했으면 안 물음", !CoachBook.needBranch(CoachBook.parse("송도갈비 문정점 내일 7시 6명 예약해 줘", null, td)) && !CoachBook.needBranch(CoachBook.parse("강남에서 식당 추천해서 내일 7시 6명 예약해 줘", null, td)), "");
            check("같은 이름만 하나(지점 없음)면 그대로 진행", CoachBook.branches("우래옥", java.util.Arrays.asList("우래옥", "한식", "영업 중")).isEmpty(), "");
            check("PC 가 되물은 지점", CoachBook.outcome("❓ 지점 선택: 문정점, 위례점", 0, false).equals(CoachBook.BRANCH) && CoachBook.branchesIn("송도갈비", "❓ 지점 선택: 문정점, 송도갈비 위례점").size() == 2
                    && CoachBook.outcome(CoachBook.BRANCH_END, 0, false).equals(CoachBook.BRANCH) && CoachBook.outcome("❓ 지점 선택: 문정점", 2, false).equals(CoachBook.UNSURE), "");
            boolean rl = true;
            CoachBook.Req lg = CoachBook.parse("송도갈비 내일 7시 6명 예약해 줘", null, td);
            lg.area = "서울 송파구 문정동";
            lg.now = "가나다라마바사아자차카타파하가나다라마바사아자차카타파하가나다라마바사아자차카타파하";
            for (String x : CoachBook.rules(lg)) rl &= x.length() <= 200;
            check("규칙 한 줄 200자 안", rl, "");
        }
        { // 파일 메뉴
            List<String> menu = java.util.Arrays.asList("즐겨찾기에 추가", "이동", "복사", "공유", "삭제", "클립보드에 복사", "상세정보", "이름 변경");
            check("지운 뒤: 다 없어졌을 때만 옮겼다고 함", CoachPolicy.trashResult(3, 0, false).startsWith("✅ 고른 3개를 휴지통으로 옮겼어요. 내 파일") && !CoachPolicy.trashResult(3, 3, false).contains("옮겼어요")
                    && !CoachPolicy.trashResult(3, 0, true).contains("옮겼어요") && CoachPolicy.trashResult(3, 1, false).contains("1개는 같은 이름이 아직 보이니"), "");
            check("찰스님 캡처의 메뉴를 알아봄", CoachPolicy.itemMenu(menu), "");
            check("고르는 화면·목록·⋮ 메뉴·확인 창은 메뉴가 아님", !CoachPolicy.itemMenu(java.util.Arrays.asList("전체", "취소", "a-1.2.apk", "이동", "복사", "공유", "삭제", "더보기"))
                    && !CoachPolicy.itemMenu(java.util.Arrays.asList("1개 선택됨", "이동", "복사", "공유", "삭제", "상세정보", "이름 변경")) && !CoachPolicy.itemMenu(java.util.Arrays.asList("편집", "정렬", "상세정보"))
                    && !CoachPolicy.itemMenu(java.util.Arrays.asList("상세정보", "이름 변경", "클립보드에 복사", "압축")) && !CoachPolicy.itemMenu(java.util.Arrays.asList("파일 1개를 휴지통으로 이동할까요?", "취소", "휴지통으로 이동")), "");
            String dt = CoachPolicy.deleteText(java.util.Collections.singletonList("Screenshot_1_Orca.jpg"), 1, false);
            check("삭제 카드에 파일 이름", dt.contains("지울 파일 1개") && dt.contains("Screenshot_1_Orca.jpg") && CoachPolicy.deleteText(new java.util.ArrayList<>(), -1, false).contains("뒤 화면을 꼭") && CoachPolicy.deleteText(null, 2, true).contains("되살릴 수 없어요"), dt);
            check("삭제 단추 글자", CoachPolicy.deleteLabel("삭제") && CoachPolicy.deleteLabel(" 휴지통으로 이동 ") && !CoachPolicy.deleteLabel("삭제된 항목") && !CoachPolicy.deleteLabel("") && !CoachPolicy.deleteLabel(null), "");
        }
        { // 삭제 말 — 예전에 되던 길 그대로 (후퇴 막기) + 새로 되는 말
            String[] fold = {"내 파일 열어서 중복되는 파일 삭제", "내 파일에서 중복 파일 삭제해 줘", "구버전 삭제해 줘", "자비스 코치 옛날 버전 지워 줘", "필요 없는 파일 삭제해 줘", "자비스 코치 예전 파일 삭제해 줘", "다운로드 파일 정리해 줘", "사진 제외하고 중복 파일 지워 줘"};
            boolean okf = true;
            for (String x : fold) okf &= CoachPolicy.fileCleanup(x) != null && CoachPolicy.photoCleanup(x) == null && CoachPc.pcTask(x) == null && !CoachPc.follow(x, CoachPc.RESERVE) && !CoachPc.follow(x, CoachPc.ASK) && CoachPolicy.folderCommand(x) == null;
            check("전에 되던 파일 정리 말은 그대로 폰 안 파일 정리로", okf, "");
            boolean okp = true;
            for (String x : new String[]{"캡처한 사진 지워 줘", "중복된 사진 다 지워 줘", "사진첩에서 스크린샷 삭제해 줘"}) okp &= CoachPolicy.photoCleanup(x) != null && CoachPolicy.fileCleanup(x) == null && CoachPolicy.verAsk(x, true) == null;
            check("사진 정리 말은 그대로 사진 정리로", okp, "");
            check("'최신 버전만 남기고'는 옛 버전 정리", CoachPolicy.fileCleanup("최신 버전만 남기고 다 지워 줘") != null && CoachPolicy.fileCleanupHere("최신 것만 남기고 삭제해 줘") != null && CoachPolicy.fileCleanup("최신 버전 빼고 삭제해 줘") != null && CoachPolicy.fileCleanup("최신 파일 열어 줘") == null, "");
            List<CoachPolicy.FileRow> fr = new java.util.ArrayList<>();
            for (String x : new String[]{"jarvis-coach-1.26.apk", "Screenshot_20261222_190950_Orca.jpg", "jarvis-coach-1.25.apk", "jarvis-coach-1.24.apk", "jarvis-coach-1.24 (1).apk", "jarvis-1.24.apk", "kakeibo-v1.22.apk", "보고서 1.24.pdf"}) fr.add(new CoachPolicy.FileRow(x, ""));
            check("'자비스 코치 1.24 삭제'", CoachPolicy.versionTargets(fr, CoachPolicy.verAsk("자비스 코치 1.24 삭제해 줘", false)).get(0).toString().equals("[jarvis-coach-1.24.apk, jarvis-coach-1.24 (1).apk]"), "");
            check("'1.26만 남기고'", CoachPolicy.versionTargets(fr, CoachPolicy.verAsk("자비스 코치 1.26만 남기고 다 삭제해 줘", false)).get(0).toString().equals("[jarvis-coach-1.25.apk, jarvis-coach-1.24.apk, jarvis-coach-1.24 (1).apk]"), CoachPolicy.versionTargets(fr, CoachPolicy.verAsk("자비스 코치 1.26만 남기고 다 삭제해 줘", false)).toString());
            check("'1.25랑 1.26 버전만 남기고'", CoachPolicy.versionTargets(fr, CoachPolicy.verAsk("코치 1.25랑 1.26 버전만 남기고 지워 줘", false)).get(0).toString().equals("[jarvis-coach-1.24.apk, jarvis-coach-1.24 (1).apk]"), "");
            check("'1.25 이하'·'1.25 이전'", CoachPolicy.versionTargets(fr, CoachPolicy.verAsk("코치 1.25 이하 지워 줘", false)).get(0).size() == 3 && CoachPolicy.versionTargets(fr, CoachPolicy.verAsk("코치 1.25 이전 버전 파일 지워 줘", false)).get(0).size() == 2, "");
            check("'1.24랑 1.25 파일 지워 줘'", CoachPolicy.versionTargets(fr, CoachPolicy.verAsk("자비스 코치 1.24랑 1.25 파일 지워 줘", false)).get(0).size() == 3, "");
            check("이름을 말하지 않은 '자비스 1.24'는 자비스 쪽만", CoachPolicy.versionTargets(fr, CoachPolicy.verAsk("자비스 1.24 삭제해 줘", false)).get(0).toString().equals("[jarvis-1.24.apk]"), "");
            check("남기라는 버전이 없으면 아무것도 안 고름", CoachPolicy.versionTargets(fr, CoachPolicy.verAsk("자비스 코치 1.30만 남기고 지워 줘", false)).get(0).isEmpty(), "");
            check("버전 삭제가 아닌 말", CoachPolicy.verAsk("이 파일 삭제해 줘", true) == null && CoachPolicy.verAsk("1.24 지워 줘", false) == null && CoachPolicy.verAsk("1.24 지워 줘", true) != null && CoachPolicy.verAsk("자비스 코치 1.24 앱 삭제해 줘", false) == null && CoachPolicy.verAsk("자비스 코치 1.26 열어 줘", true) == null, "");
            check("지우려는 길게 누르기인지", CoachPolicy.wantsDelete("이 파일 지워 줘") && !CoachPolicy.wantsDelete("이 파일 이름 바꿔 줘") && !CoachPolicy.wantsDelete(null), "");
        }
    }

    // ---------- 1.66 되돌릴 수 있는 일은 [취소] 안내 뒤 자동으로 ----------

    static String autoNo(String pkg, String app, String ids, String title, String screen, String... words) throws Exception {
        return CoachPolicy.autoNo(CoachPolicy.action(new JSONObject().put("type", "click").put("target_text", words.length == 0 ? "" : words[0]).put("confirm_required", true).put("auto_after", 3)), pkg, app, java.util.Arrays.asList(words), ids, title, screen);
    }

    static void v168() throws Exception {
        System.out.println("1.68 부드러운 자동 스크롤");
        CoachPolicy.Action a = CoachPolicy.action(new JSONObject().put("type", "auto_scroll").put("times", 1.5).put("seconds", 99999));
        check("서버가 부탁한 자동 스크롤", a != null && a.times == 1.5 && a.seconds == 1800, a);
        a = CoachPolicy.action(new JSONObject().put("type", "auto_scroll"));
        check("값이 없으면 기억한 빠르기로 30분", a.times == 1 && a.seconds == 1800, a);
        a = CoachPolicy.action(new JSONObject().put("type", "auto_scroll").put("times", 900).put("seconds", -4));
        check("엉뚱한 값은 범위 안으로", a.times == 5 && a.seconds == 30, a.times + " " + a.seconds);
        check("막아야 할 단추로 보지 않음", !CoachPolicy.needsConfirm(a, "", ""), "");
        for (int l = 1; l <= 10; l++) {
            check("더 빠르게 " + l, CoachScroll.levelFor(l, 1.3) == Math.min(10, Math.max(l + 1, CoachScroll.levelFor(l, 1.3))), l);
            check("더 천천히 " + l, CoachScroll.levelFor(l, 0.7) < l || l == 1, l);
            check("그대로 " + l, CoachScroll.levelFor(l, 1) == l, l);
        }
        List<android.graphics.Rect> none = new ArrayList<>();
        check("가리는 창이 없으면 가운데", CoachScroll.column(1000, 200, 800, none) == 500, "");
        for (String t : new String[]{"자동 스크롤", "자동 스크롤 켜 줘", "자동 스크롤 해 줘", "자동으로 스크롤해 줘", "자동 스크롤 시작", "천천히 자동 스크롤 해 줘", "자비스야 자동스크롤 켜줘"}) check("켜기: " + t, CoachScroll.said(t) == CoachScroll.START, CoachScroll.said(t));
        for (String t : new String[]{"더 빠르게", "빨리", "조금 더 빨리", "더 빨리 내려 줘"}) check("빠르게: " + t, CoachScroll.said(t) == CoachScroll.FASTER, CoachScroll.said(t));
        for (String t : new String[]{"천천히", "좀 더 천천히", "더 느리게 해 줘"}) check("천천히: " + t, CoachScroll.said(t) == CoachScroll.SLOWER, CoachScroll.said(t));
        for (String t : new String[]{"멈춰", "잠깐 멈춰 줘", "잠깐만", "정지"}) check("멈춤: " + t, CoachScroll.said(t) == CoachScroll.PAUSE, CoachScroll.said(t));
        for (String t : new String[]{"계속", "계속 내려 줘", "다시 시작", "이어서 해 줘"}) check("이어서: " + t, CoachScroll.said(t) == CoachScroll.RESUME, CoachScroll.said(t));
        for (String t : new String[]{"그만", "자동 스크롤 꺼 줘", "스크롤 그만", "이제 그만해"}) check("끄기: " + t, CoachScroll.said(t) == CoachScroll.OFF, CoachScroll.said(t));
        for (String t : new String[]{"", "아래로 내려 줘", "맨 아래까지 내려 줘", "다음 화 눌러 줘", "빨리 예약해 줘", "네이버 웹툰 열어서 자동 스크롤 해 줘", "택시 빨리 불러 줘", "알람 꺼 줘", "자동 스크롤이 뭐야?"}) check("다른 말: " + t, CoachScroll.said(t) == 0, CoachScroll.said(t));
        check("켜면서 빠르기", CoachScroll.timesSaid("천천히 자동 스크롤") < 1 && CoachScroll.timesSaid("자동 스크롤") == 1, "");
        check("옆으로 넘어가는 광고", CoachScroll.sideways(300, 0) && !CoachScroll.sideways(0, 40) && !CoachScroll.sideways(-1, -1) && !CoachScroll.sideways(0, 0), "");
        for (String p : new String[]{"com.kakao.talk", "com.samsung.android.messaging", "com.samsung.android.dialer", "com.google.android.gm"}) check("대화·메일·전화: " + p, CoachPolicy.talkApp(p, ""), p);
        for (String p : new String[]{"com.nhn.android.webtoon", "com.android.chrome", "com.nhn.android.search"}) check("보는 앱: " + p, !CoachPolicy.talkApp(p, ""), p);
    }

    static void v166() throws Exception {
        System.out.println("1.66 되돌릴 수 있는 일은 자동으로");
        for (Object v : new Object[]{0, 2, 11, -3, 100, "3", 3.5, true, JSONObject.NULL}) {
            CoachPolicy.Action a = CoachPolicy.action(new JSONObject().put("type", "click").put("target_text", "주문내역").put("auto_after", v).put("auto_text", "x"));
            check("auto_after " + v + " 은 무시 (동작은 버리지 않음)", a != null && a.autoAfter == 0 && a.autoText.isEmpty(), a);
        }
        for (int v : new int[]{3, 5, 10}) check("auto_after " + v, CoachPolicy.action(new JSONObject().put("type", "click").put("auto_after", v)).autoAfter == v, v);
        CoachPolicy.Action m = CoachPolicy.action(new JSONObject().put("type", "click").put("target_text", "주문내역").put("confirm_required", true).put("auto_after", 3).put("auto_text", "'주문내역' 화면을 열게요."));
        check("confirm_required 는 그대로", CoachPolicy.needsConfirm(m, "", ""), "");
        check("서버 말에 단추 이름이 있으면 그대로", CoachPolicy.autoText(m, "주문내역").equals("'주문내역' 화면을 열게요."), CoachPolicy.autoText(m, "주문내역"));
        check("없으면 정말 누를 단추 이름을 붙임", CoachPolicy.autoText(m, "구매후기").endsWith("누를 단추: '구매후기'"), "");
        String shop = "com.example.shop", kia = "com.kia.oneapp.kr";
        for (String w : new String[]{"주문내역", "주문 내역 보기", "구매후기", "구매 후기 보기", "주문·배송 조회", "주문배송", "결제한 상품 목록", "예약 내역", "삭제된 파일 목록", "게시판", "전송 기록", "알림 소리"})
            check("자동으로 해도 됨: " + w, autoNo(shop, "가게", "btn_order_history", "", "", w).isEmpty(), autoNo(shop, "가게", "btn_order_history", "", "", w));
        for (String w : new String[]{"결제하기", "구매하기", "주문하기", "주문내역 삭제", "예약 내역 취소", "보내기", "전송", "내 차로 전송", "삭제", "예약하기", "신청", "취소", "전화 걸기", "로그아웃", "설치", "업데이트", "공유", "동의", "댓글", "신고", "나가기",
                "Buy now", "Send", "DELETE", "Post", "Call", "Checkout", "허용", "접근성", "보안 및 개인정보 보호", "계정", "Allow"})
            check("손으로만: " + w, !autoNo(shop, "가게", "", "", "", w).isEmpty(), "");
        check("안쪽 글에 위험한 말", !autoNo(shop, "가게", "", "", "", "주문내역", "모두 삭제").isEmpty(), "");
        check("이름(id)이 위험한 단추", !autoNo(shop, "가게", "btn_delete", "", "", "정리").isEmpty() && !autoNo(shop, "가게", "call_button", "", "", "가게").isEmpty(), "");
        check("기아 '내 차로 전송'만", autoNo(kia, "Kia App", "btn_send", "", "결제", "내 차로 전송", "내 차로  전송").isEmpty(), "");
        for (String w : new String[]{"내 차로 전송하기", "전송", "친구에게 전송", "내 차로 전송 취소"}) check("기아라도: " + w, !autoNo(kia, "Kia App", "", "", "", w).isEmpty(), "");
        check("기아라도 다른 글이 섞이면", !autoNo(kia, "Kia App", "", "", "", "내 차로 전송", "삭제").isEmpty(), "");
        check("기아인 척하는 앱", !autoNo("org.example.kia", "기아", "", "", "", "내 차로 전송").isEmpty(), "");
        for (String[] p : new String[][]{{"com.kakao.talk", "카카오톡"}, {"com.samsung.android.messaging", "메시지"}, {"com.google.android.gm", "Gmail"}, {"com.samsung.android.dialer", "전화"}, {"com.kbstar.kbbank", "KB스타뱅킹"},
                {"viva.republica.toss", "토스"}, {"com.google.android.permissioncontroller", "권한"}, {"com.google.android.packageinstaller", "설치"}, {"", ""}})
            check("앱: " + p[1], !autoNo(p[0], p[1], "", "", "", "주문내역").isEmpty(), "");
        check("이름 없는 단추", !autoNo(shop, "가게", "", "", "").isEmpty() && !autoNo(shop, "가게", "", "", "", " ", "").isEmpty(), "");
        check("설정: 소리는 됨", autoNo("com.android.settings", "설정", "", "소리 및 진동", "접근성 보안", "무음").isEmpty(), "");
        check("설정: 접근성 화면", !autoNo("com.android.settings", "설정", "", "접근성", "", "코치 사용").isEmpty(), "");
        check("'확인'은 무엇을 확인하는지 본다", !autoNo(shop, "가게", "", "", "모두 삭제할까요? 확인", "확인").isEmpty() && autoNo(shop, "가게", "", "", "알림 소리를 켰어요 확인", "확인").isEmpty(), "");
        CoachPolicy.Action v = CoachPolicy.action(new JSONObject().put("type", "click").put("target_text", "주문내역").put("via", "vision").put("x", 1).put("y", 1).put("auto_after", 3)), l = CoachPolicy.action(new JSONObject().put("type", "long_click").put("auto_after", 3));
        check("사진으로 찾은 자리·길게 누르기", !CoachPolicy.autoNo(v, shop, "", java.util.Arrays.asList("주문내역"), "", "", "").isEmpty() && !CoachPolicy.autoNo(l, shop, "", java.util.Arrays.asList("주문내역"), "", "", "").isEmpty(), "");
    }

    public static void main(String[] args) throws Exception {
        System.out.println("민감 앱 (금융·은행·증권·간편결제·인증서·비밀번호): 폰에서 먼저 막기");
        String[][] banks = {
                {"com.kbstar.kbbank", "KB스타뱅킹"}, {"com.shinhan.sbanking", "신한 SOL뱅크"}, {"com.wooribank.smart.npib", "우리WON뱅킹"},
                {"com.kebhana.hanapush", "하나원큐"}, {"nh.smart.banking", "NH스마트뱅킹"}, {"com.kakaobank.channel", "카카오뱅크"},
                {"viva.republica.toss", "토스"}, {"com.kbankwith.smartbank", "케이뱅크"}, {"com.ibk.android.ionebank", "i-ONE Bank"},
                {"com.kiwoom.heromts", "영웅문S#"}, {"com.miraeasset.trade", "M-STOCK"}, {"com.samsungpop.android.mpop", "mPOP"},
                {"com.kakaopay.app", "카카오페이"}, {"com.samsung.android.spay", "삼성 월렛"}, {"com.naverfin.payapp", "네이버페이"},
                {"com.nhnent.payapp", "PAYCO"}, {"com.sktelecom.tauth", "PASS by SKT"}, {"com.kt.ktauth", "PASS by kt"},
                {"com.x8bit.bitwarden", "Bitwarden"}, {"com.samsung.android.samsungpass", "Samsung Pass"},
                {"com.google.android.apps.authenticator2", "Google OTP"}, {"com.hyundaicard.appcard", "현대카드"},
                {"com.shinhancard.smartshinhan", "신한 SOL페이"}, {"kr.co.samsungcard.mpocket", "삼성카드"},
                {"com.dunamu.exchange", "업비트"}, {"com.samsung.knox.securefolder", "보안 폴더"},
                {"com.google.android.apps.walletnfcrel", "Google 월렛"}, {"com.epost.psf.sdsi", "우체국뱅킹"},
        };
        for (String[] b : banks) check(b[1] + " 막음", CoachPolicy.sensitive(b[0], b[1]), b[0]);
        check("패키지를 모르고 이름만 '○○은행'이어도 막음", CoachPolicy.sensitive("", "새마을금고 은행"), "");
        check("이름 모르는 낯선 패키지라도 bank 가 들어 있으면 막음", CoachPolicy.sensitive("io.unknown.mybanking", ""), "");
        check("'…페이' 이름 막음", CoachPolicy.sensitive("x.y.z", "쿠팡이츠페이") && CoachPolicy.sensitive("x.y", "SSG페이"), "");
        String[][] normal = {
                {"com.coupang.mobile", "쿠팡"}, {"com.google.android.youtube", "YouTube"}, {"com.nhn.android.nmap", "네이버 지도"},
                {"com.sampleapp", "배달의민족"}, {"com.facebook.katana", "페이스북"}, {"com.instagram.android", "Instagram"},
                {"com.android.settings", "설정"}, {"com.sec.android.app.launcher", "One UI 홈"}, {"com.android.chrome", "Chrome"},
                {"com.android.vending", "Play 스토어"}, {"com.instagram.barcelona", "Threads"}, {"com.nhn.android.search", "NAVER"},
        };
        for (String[] n : normal) check(n[1] + " 은 막지 않음", !CoachPolicy.sensitive(n[0], n[1]), n[0]);

        System.out.println("메신저: 평소 보기는 막고, 직접 시킨 카톡 보내기만");
        check("카톡·텔레그램·문자 평소 보기 막음", CoachPolicy.blockedForWatch("com.kakao.talk", "카카오톡")
                && CoachPolicy.blockedForWatch("org.telegram.messenger", "Telegram")
                && CoachPolicy.blockedForWatch("com.samsung.android.messaging", "메시지")
                && CoachPolicy.blockedForWatch("com.google.android.apps.messaging", "Google 메시지"), "");
        check("쿠팡은 평소 보기 됨", !CoachPolicy.blockedForWatch("com.coupang.mobile", "쿠팡"), "");
        check("카톡: kind=kakao_send 일 때만 시키기 됨", !CoachPolicy.blockedForControl("com.kakao.talk", "카카오톡", "kakao_send")
                && CoachPolicy.blockedForControl("com.kakao.talk", "카카오톡", "") && CoachPolicy.blockedForControl("com.kakao.talk", "카카오톡", "open_app"), "");
        check("텔레그램은 kakao_send 라도 막음", CoachPolicy.blockedForControl("org.telegram.messenger", "Telegram", "kakao_send"), "");
        check("은행은 어떤 명령이라도 막음", CoachPolicy.blockedForControl("com.kbstar.kbbank", "KB스타뱅킹", "kakao_send")
                && CoachPolicy.blockedForControl("com.kbstar.kbbank", "KB스타뱅킹", "open_app"), "");
        check("유튜브는 시키기 됨", !CoachPolicy.blockedForControl("com.google.android.youtube", "YouTube", "open_app"), "");

        System.out.println("노드 글자: 비밀번호 칸 비우기·긴 숫자 가리기");
        JSONObject pw = CoachPolicy.node("pw", "hunter2", "비밀번호", "android.widget.EditText", true, true, true, 0, 0, 10, 10);
        check("비밀번호 칸: text·desc 빈 값, is_password true", pw.getString("text").isEmpty() && pw.getString("desc").isEmpty()
                && pw.getBoolean("is_password") && pw.getString("cls").equals("EditText"), pw);
        check("카드 번호(16자리) → [숫자]", CoachPolicy.clean("카드 1234-5678-9012-3456 결제", false).equals("카드 [숫자] 결제"),
                CoachPolicy.clean("카드 1234-5678-9012-3456 결제", false));
        check("계좌 번호(띄어쓰기) → [숫자]", CoachPolicy.clean("110 123 456789", false).equals("[숫자]"), CoachPolicy.clean("110 123 456789", false));
        check("가격·전화 앞자리처럼 짧은 숫자는 그대로", CoachPolicy.clean("12,900원 · 010-1234", false).equals("12,900원 · 010-1234"), "");
        String longText = "가".repeat(200);
        check("80자까지 (…)", CoachPolicy.clean(longText, false).length() == CoachPolicy.TEXT_MAX && CoachPolicy.clean(longText, false).endsWith("…"), "");
        check("줄바꿈·제어 문자는 한 칸", CoachPolicy.clean("a\n\n b\u0007c", false).equals("a b c"), CoachPolicy.clean("a\n\n b\u0007c", false));
        JSONObject n = CoachPolicy.node(CoachPolicy.shortId("com.coupang.mobile:id/sort_btn"), "쿠팡 랭킹순", null,
                "android.widget.Button", true, false, false, 100, 200, 300, 260);
        check("노드 모양 (요청서 그대로)", n.getString("id").equals("sort_btn") && n.getString("text").equals("쿠팡 랭킹순")
                && n.getString("desc").isEmpty() && n.getString("cls").equals("Button") && n.getBoolean("clickable")
                && !n.getBoolean("editable") && n.getJSONArray("bounds").toString().equals("[100,200,300,260]"), n);

        System.out.println("위험 버튼: 서버 confirm_required 와 폰 글자 검사 둘 다");
        String[] dangerous = {"결제하기", "구매", "바로 주문", "송금", "이체하기", "전송", "보내기", "삭제", "회원 탈퇴", "결재", "승인",
                "발행", "Pay now", "Buy", "Place order", "Send", "Delete account", "Checkout"};
        for (String d : dangerous) check("'" + d + "' 위험", CoachPolicy.danger(d), d);
        String[] safe = {"쿠팡 랭킹순", "낮은가격순", "검색", "다음", "뒤로", "장바구니 보기", "Search", "Next"};
        for (String s : safe) check("'" + s + "' 위험 아님", !CoachPolicy.danger(s), s);
        CoachPolicy.Action click = CoachPolicy.action(new JSONObject().put("type", "click").put("target_id", "buy_btn_x")
                .put("target_text", "결제하기").put("confirm_required", false));
        check("서버가 confirm_required=false 라도 '결제하기'는 확인", CoachPolicy.needsConfirm(click, "", ""), "");
        CoachPolicy.Action click2 = CoachPolicy.action(new JSONObject().put("type", "click").put("target_id", "item3")
                .put("target_text", "").put("confirm_required", false));
        check("버튼 이름은 비었지만 실제 노드 글자가 '전송'이면 확인", CoachPolicy.needsConfirm(click2, "", "전송"), "");
        check("평범한 버튼은 확인 없이", !CoachPolicy.needsConfirm(click2, "낮은가격순", ""), "");
        CoachPolicy.Action srv = CoachPolicy.action(new JSONObject().put("type", "click").put("target_text", "다음")
                .put("confirm_required", true).put("confirm_reason", "결제 단계로 넘어가요"));
        check("서버가 confirm_required=true 면 글자가 평범해도 확인", CoachPolicy.needsConfirm(srv, "다음", ""), "");
        check("확인 글: 서버 이유", CoachPolicy.confirmText(null, srv).equals("결제 단계로 넘어가요"), CoachPolicy.confirmText(null, srv));

        System.out.println("서버 답 읽기");
        List<CoachPolicy.Action> acts = CoachPolicy.actions(new JSONArray()
                .put(new JSONObject().put("type", "click").put("target_id", "sort_btn").put("target_text", "쿠팡 랭킹순")
                        .put("bounds", new JSONArray().put(100).put(200).put(300).put(260)))
                .put(new JSONObject().put("type", "rm_rf").put("target_id", "x"))
                .put(new JSONObject().put("type", "scroll").put("direction", "sideways"))
                .put(new JSONObject().put("type", "wait").put("ms", 999999))
                .put(new JSONObject().put("type", "type_text").put("text", "아이유"))
                .put(new JSONObject().put("type", "open_app").put("package", "com.x; rm").put("app_name", "유튜브"))
                .put(new JSONObject().put("type", "done"))
                .put(new JSONObject().put("type", "back")));
        check("모르는 동작은 버림, 5개까지", acts.size() == 5 && acts.get(0).type.equals("click") && acts.get(1).type.equals("scroll"), acts);
        check("click bounds 읽음", acts.get(0).bounds != null && acts.get(0).bounds[2] == 300, "");
        check("scroll 방향이 이상하면 down", acts.get(1).direction.equals("down"), acts.get(1).direction);
        check("wait 는 5초까지", acts.get(2).ms == 5000, acts.get(2).ms);
        check("open_app 패키지가 이상하면 비우고 이름으로", acts.get(4).pkg.isEmpty() && acts.get(4).appName.equals("유튜브"), acts.get(4).pkg);
        CoachPolicy.Action badB = CoachPolicy.action(new JSONObject().put("type", "click")
                .put("bounds", new JSONArray().put(300).put(10).put(100).put(20)));
        check("뒤집힌 bounds 는 버림", badB.bounds == null, "");

        CoachPolicy.Tip t = CoachPolicy.tip(new JSONObject().put("state", "tip").put("tip", new JSONObject()
                .put("at", "14:40:12").put("title", "최저가 확인").put("tip", "정렬을 낮은가격순으로 바꾸면 …").put("action", "정렬 버튼 탭")));
        check("analyze 팁 읽기", t.state.equals("tip") && t.title.equals("최저가 확인") && t.action.equals("정렬 버튼 탭"), t.title);
        check("팁 글이 비면 no_tip", CoachPolicy.tip(new JSONObject().put("state", "tip")).state.equals("no_tip"), "");
        check("private 그대로", CoachPolicy.tip(new JSONObject().put("state", "private")).state.equals("private"), "");

        JSONObject cmdResp = new JSONObject().put("matched", true).put("command", new JSONObject()
                .put("kind", "kakao_send").put("blocked", false).put("package", "com.kakao.talk").put("app_name", "카카오톡")
                .put("recipient", "엄마").put("message", "안녕").put("goal", "카톡으로 엄마한테 안녕 보내기")
                .put("explicit_command", true).put("confirm_required", true)
                .put("confirm_summary", "[받는 사람: 엄마 / 내용: 안녕 — 보낼까요?]").put("say", "카톡을 열게요")
                .put("initial_actions", new JSONArray().put(new JSONObject().put("type", "open_app").put("package", "com.kakao.talk"))));
        CoachPolicy.Command c = CoachPolicy.command(cmdResp);
        check("command 읽기 (감싼 모양)", c != null && c.kind.equals("kakao_send") && c.explicit && c.initial.size() == 1
                && c.initial.get(0).pkg.equals("com.kakao.talk"), c == null ? null : c.kind);
        check("command 읽기 (안쪽만 — urlappMobileControl)", CoachPolicy.command(cmdResp.getJSONObject("command")) != null, "");
        check("matched=false 면 없음", CoachPolicy.command(new JSONObject().put("matched", false).put("command", new JSONObject().put("goal", "x"))) == null, "");
        check("카톡 확인 글 = confirm_summary", CoachPolicy.confirmText(c, null).equals("[받는 사람: 엄마 / 내용: 안녕 — 보낼까요?]"), "");
        c.confirmSummary = "";
        check("confirm_summary 가 없으면 받는 사람·내용으로", CoachPolicy.confirmText(c, null).equals("받는 사람: 엄마 / 내용: 안녕 — 보낼까요?"),
                CoachPolicy.confirmText(c, null));

        System.out.println("카톡 보내기: 직접 한 말 (1.5 — 서버가 kakao_send 로 못 읽어도)");
        String[] k1 = CoachPolicy.kakaoSend("카톡으로 엄마한테 곧 도착 보내 줘");
        check("'카톡으로 엄마한테 곧 도착 보내 줘' → 엄마 / 곧 도착", k1 != null && k1[0].equals("엄마") && k1[1].equals("곧 도착"),
                k1 == null ? null : Arrays.toString(k1));
        String[] k2 = CoachPolicy.kakaoSend("김철수에게 카카오톡으로 내일 10시에 보자고 보내줘");
        check("'김철수에게 카카오톡으로 내일 10시에 보자고 보내줘' → 김철수 / 내일 10시에 보자",
                k2 != null && k2[0].equals("김철수") && k2[1].equals("내일 10시에 보자"), k2 == null ? null : Arrays.toString(k2));
        String[] k3 = CoachPolicy.kakaoSend("엄마한테 카톡해 줘 저녁 먹었어");
        check("'엄마한테 카톡해 줘 저녁 먹었어' → 엄마 / 저녁 먹었어", k3 != null && k3[0].equals("엄마") && k3[1].equals("저녁 먹었어"),
                k3 == null ? null : Arrays.toString(k3));
        String[] k4 = CoachPolicy.kakaoSend("카톡 보내줘");
        check("'카톡 보내줘' → 카톡 보내기 (받는 사람·내용 모름)", k4 != null && k4[0].isEmpty() && k4[1].isEmpty(),
                k4 == null ? null : Arrays.toString(k4));
        String[] k5 = CoachPolicy.kakaoSend("동생한테 사진 잘 받았다고 카톡 보내 줘요.");
        check("'동생한테 사진 잘 받았다고 카톡 보내 줘요.' → 동생 / 사진 잘 받았다", k5 != null && k5[0].equals("동생")
                && k5[1].equals("사진 잘 받았다"), k5 == null ? null : Arrays.toString(k5));
        check("보내기 말이 없으면 아님 ('카톡 열어 줘', '카톡 읽어 줘')",
                CoachPolicy.kakaoSend("카톡 열어 줘") == null && CoachPolicy.kakaoSend("카톡 읽어 줘") == null, "");
        check("카톡이 아니면 아님 ('문자로 엄마한테 보내 줘', '유튜브 열어 줘')",
                CoachPolicy.kakaoSend("문자로 엄마한테 보내 줘") == null && CoachPolicy.kakaoSend("유튜브 열어 줘") == null
                        && CoachPolicy.kakaoSend(null) == null, "");
        CoachPolicy.Command g = new CoachPolicy.Command();
        g.goal = "카톡으로 엄마한테 곧 도착 보내 줘";
        check("서버가 못 읽은 목표 → kakao_send + 카카오톡 열기 먼저 + 받는 사람·내용",
                CoachPolicy.explicitKakao(g, g.goal) && CoachPolicy.KIND_KAKAO.equals(g.kind) && g.initial.size() == 1
                        && "open_app".equals(g.initial.get(0).type) && CoachPolicy.KAKAO.equals(g.initial.get(0).pkg)
                        && g.recipient.equals("엄마") && g.message.equals("곧 도착") && g.explicit, g.initial);
        check("그 뒤 카카오톡은 시키기에서 열림 (보기는 그대로 막힘)",
                !CoachPolicy.blockedForControl(CoachPolicy.KAKAO, "카카오톡", g.kind)
                        && CoachPolicy.blockedForWatch(CoachPolicy.KAKAO, "카카오톡"), "");
        check("확인 카드 = 받는 사람·내용", CoachPolicy.confirmText(g, null).equals("받는 사람: 엄마 / 내용: 곧 도착 — 보낼까요?"),
                CoachPolicy.confirmText(g, null));
        CoachPolicy.Command ks = CoachPolicy.command(new JSONObject().put("matched", true).put("command", new JSONObject()
                .put("kind", "kakao_send").put("recipient", "엄마").put("message", "안녕").put("goal", "x")
                .put("initial_actions", new JSONArray().put(new JSONObject().put("type", "open_app").put("package", "com.kakao.talk")))));
        check("서버가 이미 kakao_send 면 그대로 (받는 사람·열기 겹치지 않음)", ks != null && !CoachPolicy.explicitKakao(ks, "카톡으로 아빠한테 보내")
                && ks.recipient.equals("엄마") && ks.initial.size() == 1, ks == null ? null : ks.initial);
        CoachPolicy.Command bl = new CoachPolicy.Command();
        bl.goal = "카톡으로 보내";
        bl.blocked = true;
        check("서버가 막은 명령(blocked)은 바꾸지 않음", !CoachPolicy.explicitKakao(bl, bl.goal) && bl.kind.isEmpty(), "");
        CoachPolicy.Command tg = new CoachPolicy.Command();
        tg.goal = "텔레그램으로 보내 줘";
        check("텔레그램·문자는 그대로 막힘", !CoachPolicy.explicitKakao(tg, tg.goal)
                && CoachPolicy.blockedForControl("org.telegram.messenger", "Telegram", CoachPolicy.KIND_KAKAO), "");

        System.out.println("방 이름 뒤 이모지 (1.10)");
        check("'세상에서 제일 좋은 여봉💕' = '세상에서 제일 좋은 여봉' (이모지·기호 무시)",
                CoachPolicy.roomMatch("세상에서 제일 좋은 여봉💕", "세상에서 제일 좋은 여봉")
                        && CoachPolicy.roomMatch("★우리 가족★ 4", "우리 가족") && !CoachPolicy.roomMatch("💕", "엄마"), "");
        org.json.JSONArray el = new org.json.JSONArray()
                .put(CoachPolicy.node("t", "채팅", "", "TextView", false, false, false, 40, 100, 300, 160))
                .put(CoachPolicy.node("r", "세상에서 제일 좋은 여봉💕", "", "TextView", true, false, false, 300, 940, 900, 990));
        check("채팅 목록에서 이모지 붙은 방 찾기", CoachPolicy.findRoom(el, "세상에서 제일 좋은 여봉", 2400) == 1, "");
        java.util.Map<String, String> em = new java.util.LinkedHashMap<>();
        em.put("와이프", "세상에서 제일 좋은 여봉");
        check("별명 찾기도 이모지·기호 무시 ('와이프!')", CoachPolicy.resolveAlias(em, "와이프!").equals("세상에서 제일 좋은 여봉"), "");

        System.out.println("폴드·태블릿 두 칸 화면 (1.11)");
        // 찰스님 폴드 화면(12-22): 왼쪽 채팅 목록 [150,1050], 오른쪽 채팅방 [1080,2200], 높이 1800
        org.json.JSONArray two = new org.json.JSONArray();
        two.put(pane(CoachPolicy.node("nav", "22", "", "TextView", false, false, false, 60, 600, 120, 640), 0, 2200, false));
        two.put(pane(CoachPolicy.node("pay", "카카오페이", "", "TextView", false, false, false, 330, 560, 700, 610), 150, 1050, true));
        two.put(pane(CoachPolicy.node("rname", "세상에서 제일 좋은 여봉💕", "", "TextView", false, false, false, 330, 940, 900, 990), 150, 1050, true));
        two.put(pane(CoachPolicy.node("rprev", "딘짜숏츠같은데", "", "TextView", false, false, false, 330, 1000, 700, 1040), 150, 1050, true));
        two.put(pane(CoachPolicy.node("rtime", "오후 12:26", "", "TextView", false, false, false, 950, 940, 1040, 980), 150, 1050, true));
        two.put(pane(CoachPolicy.node("title", "세상에서 제일 좋은 여봉💕", "", "TextView", true, false, false, 1200, 120, 1700, 180), 1080, 2200, true));
        two.put(pane(CoachPolicy.node("m1", "오늘 몇 시에 와?", "", "TextView", false, false, false, 1300, 800, 1800, 850), 1080, 2200, false));
        two.put(pane(CoachPolicy.node("m0", "딘짜숏츠같은데", "", "TextView", false, false, false, 1300, 700, 1800, 750), 1080, 2200, false));
        two.put(pane(CoachPolicy.node("input", "", "메시지 입력", "EditText", true, true, false, 1200, 1650, 2000, 1720), 1080, 2200, false));
        two.put(pane(CoachPolicy.node("send", "", "전송", "Button", true, false, false, 2050, 1650, 2150, 1720), 1080, 2200, false));
        check("두 칸 화면: 오른쪽 칸에 방이 열린 걸 알아본다", CoachPolicy.inRoom(two, "세상에서 제일 좋은 여봉", 1800)
                && CoachPolicy.roomInput(two, "세상에서 제일 좋은 여봉", 1800) == 8, "");
        List<Integer> ti = CoachPolicy.roomTextIdx(two, "세상에서 제일 좋은 여봉", 8, 1800);
        check("두 칸 화면: 대화 글은 오른쪽 방 칸만 (왼쪽 목록·카카오페이·시간·배지·제목 빼고)", ti.equals(Arrays.asList(7, 6)), ti.toString());
        check("두 칸 화면: 전송 버튼도 방 칸에서", CoachPolicy.sendButton(two, 8) == 9, "");
        org.json.JSONArray menu = new org.json.JSONArray();
        menu.put(pane(CoachPolicy.node("rname", "세상에서 제일 좋은 여봉💕", "", "TextView", false, false, false, 330, 940, 900, 990), 150, 1050, true));
        menu.put(pane(CoachPolicy.node("back", "", "뒤로", "ImageButton", true, false, false, 1100, 110, 1180, 190), 1080, 2200, true));
        menu.put(pane(CoachPolicy.node("big", "세상에서 제일 좋은 여봉💕", "", "TextView", false, false, false, 1260, 440, 1700, 510), 1080, 2200, false));
        for (String m : new String[]{"사진/동영상", "파일", "링크", "일정", "톡보드", "공지", "투표", "통화"})
            menu.put(pane(CoachPolicy.node("m", m, "", "TextView", true, false, false, 1110, 600, 1400, 650), 1080, 2200, true));
        check("채팅방 메뉴(사진/동영상·파일·링크…)가 떠 있으면 방 안 아님 + 메뉴로 알아봄", !CoachPolicy.inRoom(menu, "세상에서 제일 좋은 여봉", 1800)
                && CoachPolicy.roomMenuOpen(menu) && !CoachPolicy.roomMenuOpen(two), "");
        check("방 찾기는 메뉴의 큰 방 이름보다 목록 줄 먼저", CoachPolicy.findRoom(menu, "세상에서 제일 좋은 여봉", 1800) == 0, "");
        org.json.JSONArray search = new org.json.JSONArray()
                .put(CoachPolicy.node("q", "세상에서 제일 좋은 여봉", "", "EditText", true, true, false, 200, 120, 900, 180))
                .put(CoachPolicy.node("res", "세상에서 제일 좋은 여봉💕", "", "TextView", true, false, false, 200, 300, 900, 350));
        check("카톡 검색 화면(위쪽 검색 칸)은 방 안이 아님", !CoachPolicy.inRoom(search, "세상에서 제일 좋은 여봉", 2400), "");
        String dg = CoachPolicy.roomDiag(two, "세상에서 제일 좋은 여봉", 1800);
        check("진단 글: 숫자만, 대화 내용 없음", dg.contains("글 쓰는 칸 1개") && dg.contains("두 칸 화면") && !dg.contains("숏츠"), dg);

        System.out.println("별명만 말해도 카톡 · 지금 열린 방 · 이어서 대화 (1.12)");
        java.util.Map<String, String> qal = new java.util.LinkedHashMap<>();
        qal.put("와이프", "세상에서 제일 좋은 여봉💕");
        qal.put("엄마", "엄마");
        String[] qk1 = CoachPolicy.kakaoReply("와이프 대화 요약해서 답장해 줘", qal);
        check("'와이프 대화 요약해서 답장해 줘' (카톡·채팅방 말 없이 별명만)", qk1 != null && qk1[0].equals("와이프") && qk1[1].equals("1"), java.util.Arrays.toString(qk1));
        String[] qk2 = CoachPolicy.kakaoReply("와이프한테 답장 보내줘", qal);
        check("'와이프한테 답장 보내줘'", qk2 != null && qk2[0].equals("와이프") && qk2[1].equals("1"), java.util.Arrays.toString(qk2));
        String[] qk3 = CoachPolicy.kakaoReply("와이프 채팅 방 내용 요약해서 답장 보내 줘", qal);
        check("음성 인식이 '채팅 방'으로 띄어 써도", qk3 != null && qk3[0].equals("와이프") && qk3[1].equals("1"), java.util.Arrays.toString(qk3));
        String[] qk4 = CoachPolicy.kakaoReply("와이프가 뭐래 요약해 줘", qal);
        check("'와이프가 뭐래 요약해 줘' (요약만)", qk4 != null && qk4[0].equals("와이프") && qk4[1].isEmpty(), java.util.Arrays.toString(qk4));
        check("별명이 있어도 대화 말이 없으면 카톡 아님 ('엄마 생일 일정 정리해 줘')", CoachPolicy.kakaoReply("엄마 생일 일정 정리해 줘", qal) == null, "");
        check("별명이 있어도 문자·인스타면 카톡 아님", CoachPolicy.kakaoReply("와이프 문자 요약해서 답장해 줘", qal) == null
                && CoachPolicy.kakaoReply("와이프 인스타 dm 답장해 줘", qal) == null, "");
        check("별명 없으면 그대로 (null)", CoachPolicy.kakaoReply("대화 요약해서 답장해 줘", qal) == null, "");
        String[] qk5 = CoachPolicy.kakaoReply("이 채팅방 요약해 줘", qal);
        check("'이 채팅방 요약해 줘' = 지금 열린 방 (방 이름 빈 글)", qk5 != null && qk5[0].isEmpty(), java.util.Arrays.toString(qk5));
        String[] qk6 = CoachPolicy.kakaoReply("지금 채팅방 요약해서 답장해 줘", qal);
        check("'지금 채팅방 …' = 지금 열린 방", qk6 != null && qk6[0].isEmpty() && qk6[1].equals("1"), java.util.Arrays.toString(qk6));
        check("기존: '와이프 채팅방 내용 요약해서 답장 보내 줘'", java.util.Arrays.equals(CoachPolicy.kakaoReply("와이프 채팅방 내용 요약해서 답장 보내 줘", qal),
                new String[]{"와이프", "1"}), "");
        check("별명을 말하면 카톡 명령으로 읽기 ('카톡으로 ' 붙임)", CoachPolicy.kakaoText("와이프한테 곧 간다고 보내 줘", qal).equals("카톡으로 와이프한테 곧 간다고 보내 줘")
                && CoachPolicy.kakaoText("카톡으로 와이프한테 보내 줘", qal).equals("카톡으로 와이프한테 보내 줘")
                && CoachPolicy.kakaoText("와이프한테 문자 보내 줘", qal).equals("와이프한테 문자 보내 줘")
                && CoachPolicy.kakaoText("쿠팡에서 휴지 찾아 줘", qal).equals("쿠팡에서 휴지 찾아 줘")
                && CoachPolicy.kakaoText("엄마 생일 선물 쿠팡에서 찾아 줘", qal).equals("엄마 생일 선물 쿠팡에서 찾아 줘"), "");
        String[] qks = CoachPolicy.kakaoSend(CoachPolicy.kakaoText("와이프한테 곧 간다고 보내 줘", qal));
        check("별명 + 보내 줘 → 카톡 보내기로 읽힘", qks != null && qks[0].equals("와이프"), java.util.Arrays.toString(qks));
        CoachPolicy.Command qkc = new CoachPolicy.Command();
        qkc.explicit = true;
        qkc.heard = CoachPolicy.kakaoText("와이프 대화 다 읽음 처리해 줘", qal);
        check("별명을 말했으면 카톡 화면도 시킬 수 있음 (보내기·삭제는 여전히 승인)", !CoachPolicy.blockedForControl(CoachPolicy.KAKAO, "카카오톡", qkc), qkc.heard);
        check("현재 방 이름: 두 칸 화면 오른쪽 방 제목", CoachPolicy.currentRoom(two, 1800).equals("세상에서 제일 좋은 여봉💕"), CoachPolicy.currentRoom(two, 1800));
        org.json.JSONArray qgrp = new org.json.JSONArray()
                .put(CoachPolicy.node("back", "뒤로", "", "TextView", true, false, false, 20, 100, 90, 160))
                .put(CoachPolicy.node("t", "운영본부_센터장", "", "TextView", false, false, false, 120, 100, 600, 160))
                .put(CoachPolicy.node("cnt", "34", "", "TextView", false, false, false, 610, 100, 660, 160))
                .put(CoachPolicy.node("m", "내일 회의 10시", "", "TextView", false, false, false, 100, 900, 700, 960))
                .put(CoachPolicy.node("in", "", "메시지 입력", "EditText", true, true, false, 100, 2200, 900, 2300));
        check("현재 방 이름: 단톡방(인원 수·뒤로 빼고)", CoachPolicy.currentRoom(qgrp, 2400).equals("운영본부_센터장"), CoachPolicy.currentRoom(qgrp, 2400));
        check("현재 방 이름: 방이 아니면 빈 글", CoachPolicy.currentRoom(new org.json.JSONArray().put(CoachPolicy.node("r", "엄마", "", "TextView", true, false, false, 200, 400, 800, 460)), 2400).isEmpty() && CoachPolicy.currentRoom(menu, 1800).isEmpty(), "");
        check("이어서 대화 끝내는 말", CoachPolicy.stopTalk("그만") && CoachPolicy.stopTalk("됐어요") && CoachPolicy.stopTalk("고마워 자비스")
                && CoachPolicy.stopTalk("그만해 줘") && CoachPolicy.stopTalk("수고했어"), "");
        check("끝내는 말이 아닌 것 ('그만 보내', '고마워라고 보내 줘', 새 명령)", !CoachPolicy.stopTalk("그만 보내") && !CoachPolicy.stopTalk("와이프한테 고마워라고 보내 줘")
                && !CoachPolicy.stopTalk("유튜브 열어 줘") && !CoachPolicy.stopTalk(""), "");
        check("다시 듣기까지 1.2~4초 (결과 글 길이)", CoachPolicy.followDelayMs("") == 1200 && CoachPolicy.followDelayMs("가나다라마바사아자차") == 1450
                && CoachPolicy.followDelayMs(new String(new char[500]).replace('\0', '가')) == 4000, "");

        System.out.println("PC 가 요약을 모를 때 자비스 대화로 (1.13)");
        check("화면 이동 계획(say 만)은 요약이 아님", !CoachPolicy.realSummary(new JSONObject()
                .put("say", "카카오톡 화면에서 채팅방을 찾아야 합니다. 현재 화면에 UI 요소가 없으므로 다시 열겠습니다.")
                .put("actions", new org.json.JSONArray().put(new JSONObject().put("type", "open_app"))))
                && CoachPolicy.realSummary(new JSONObject().put("summary", "S")) && CoachPolicy.realSummary(new JSONObject().put("reply", "R"))
                && !CoachPolicy.realSummary(null), "");
        org.json.JSONArray chat = new org.json.JSONArray()
                .put(CoachPolicy.node("title", "세상에서 제일 좋은 여봉💕", "", "TextView", true, false, false, 140, 150, 620, 220))
                .put(CoachPolicy.node("a", "나 10일날 출근할거같다고", "", "TextView", false, false, false, 135, 260, 590, 320))
                .put(CoachPolicy.node("t1", "오후 1:01", "", "TextView", false, false, false, 590, 410, 690, 440))
                .put(CoachPolicy.node("b", "헐", "", "TextView", false, false, false, 1135, 480, 1220, 560))
                .put(CoachPolicy.node("c", "자고오는건 불가할듯 ㅜ 담날 출근해야해", "", "TextView", false, false, false, 135, 960, 805, 1035))
                .put(CoachPolicy.node("d", "그래 약속을 너무 자주바꺼ㅓ서", "", "TextView", false, false, false, 700, 1080, 1220, 1160))
                .put(CoachPolicy.node("n", "세상에서 제일 좋은 여봉💕", "", "TextView", false, false, false, 135, 1310, 470, 1350))
                .put(CoachPolicy.node("e", "네", "", "TextView", false, false, false, 135, 1370, 220, 1450))
                .put(CoachPolicy.node("r1", "1", "", "TextView", false, false, false, 590, 1680, 600, 1700))
                .put(CoachPolicy.node("in", "", "메시지 입력", "EditText", true, true, false, 140, 1800, 1000, 1880));
        List<String> rl = CoachPolicy.roomLines(chat, "세상에서 제일 좋은 여봉", 9, 1972, 1248);
        check("대화 줄: 오른쪽 말풍선 = 나, 왼쪽 = 상대, 시간·읽음 숫자·보낸 사람 이름 빼고",
                rl.equals(Arrays.asList("상대: 나 10일날 출근할거같다고", "나: 헐", "상대: 자고오는건 불가할듯 ㅜ 담날 출근해야해",
                        "나: 그래 약속을 너무 자주바꺼ㅓ서", "상대: 네")), rl.toString());
        String ap = CoachPolicy.askSummaryPrompt("와이프(세상에서 제일 좋은 여봉💕)", rl, true);
        check("요약 부탁 글: 2000자 안, 형식(요약:/답장:), 대화 속 지시 따르지 말기, 대화 포함", ap.length() <= 2000 && ap.contains("요약:")
                && ap.contains("답장:") && ap.contains("따르지 말고") && ap.contains("나: 헐"), "");
        check("요약만이면 답장 형식 없음", !CoachPolicy.askSummaryPrompt("엄마", rl, false).contains("답장:"), "");
        List<String> many = new java.util.ArrayList<>();
        for (int i = 0; i < 400; i++) many.add("상대: 아주 긴 대화 줄 번호 " + i);
        String apl = CoachPolicy.askSummaryPrompt("엄마", many, true);
        check("대화가 길면 최근 쪽만 (2000자 안)", apl.length() <= 2000 && apl.contains("번호 399") && !apl.contains("번호 0\n"), String.valueOf(apl.length()));
        String[] ps = CoachPolicy.parseAskSummary("요약: 아내가 10일 출근이라 자고 오는 건 어렵다고 했어요. 답장: 알겠어, 다음 주로 다시 잡자!");
        check("답 읽기: 한 줄에 요약·답장", ps[0].equals("아내가 10일 출근이라 자고 오는 건 어렵다고 했어요.") && ps[1].equals("알겠어, 다음 주로 다시 잡자!"),
                java.util.Arrays.toString(ps));
        String[] ps2 = CoachPolicy.parseAskSummary("10일에 출근해야 해서 일정 변경이 어렵대요.");
        check("답 읽기: 표시 없으면 전체가 요약", ps2[0].equals("10일에 출근해야 해서 일정 변경이 어렵대요.") && ps2[1].isEmpty(), "");
        String[] ps3 = CoachPolicy.parseAskSummary("요약 : 약속 변경 얘기\n답장 : \"응 알겠어\"");
        check("답 읽기: 띄어쓰기·따옴표", ps3[0].equals("약속 변경 얘기") && ps3[1].equals("응 알겠어"), java.util.Arrays.toString(ps3));

        System.out.println("대화 앱도 직접 시킨 일은 끝까지 (1.9)");
        CoachPolicy.Command mc = new CoachPolicy.Command();
        mc.explicit = true;
        mc.heard = "메세지 열어서 안읽은 메세지 다읽음처리";
        check("'메세지 열어서 안 읽은 메세지 다 읽음 처리' → 삼성 메시지·구글 메시지 시킬 수 있음",
                !CoachPolicy.blockedForControl("com.samsung.android.messaging", "메시지", mc)
                        && !CoachPolicy.blockedForControl("com.google.android.apps.messaging", "Messages", mc), "");
        check("그 말에 이름이 없는 다른 대화 앱(카톡·텔레그램)은 그대로 막힘",
                CoachPolicy.blockedForControl(CoachPolicy.KAKAO, "카카오톡", mc)
                        && CoachPolicy.blockedForControl("org.telegram.messenger", "Telegram", mc), "");
        CoachPolicy.Command kc = new CoachPolicy.Command();
        kc.explicit = true;
        kc.heard = "카톡에서 안 읽은 거 다 읽음 처리해 줘";
        check("'카톡에서 안 읽은 거 다 읽음 처리해 줘' → 카카오톡 시킬 수 있음", !CoachPolicy.blockedForControl(CoachPolicy.KAKAO, "카카오톡", kc), "");
        CoachPolicy.Command tc = new CoachPolicy.Command();
        tc.explicit = true;
        tc.heard = "텔레그램 열어서 공지방 읽음 처리";
        check("'텔레그램 …' → 텔레그램", !CoachPolicy.blockedForControl("org.telegram.messenger", "Telegram", tc), "");
        CoachPolicy.Command bc = new CoachPolicy.Command();
        bc.explicit = true;
        bc.heard = "KB스타뱅킹 열어서 문자 인증해 줘";
        check("금융 앱은 이름을 말해도 늘 막힘 (문자라는 말이 있어도)", CoachPolicy.blockedForControl("com.kbstar.kbbank", "KB스타뱅킹", bc), "");
        CoachPolicy.Command nc = new CoachPolicy.Command();
        nc.heard = "메세지 열어 줘";
        nc.explicit = false;
        check("직접 시킨 게 아니거나(사이트·화면) 들은 말이 없으면 대화 앱은 막힘", CoachPolicy.blockedForControl("com.samsung.android.messaging", "메시지", nc)
                && CoachPolicy.blockedForControl("com.samsung.android.messaging", "메시지", new CoachPolicy.Command())
                && CoachPolicy.blockedForControl("com.samsung.android.messaging", "메시지", (CoachPolicy.Command) null), "");
        check("평소 보기는 대화 앱 그대로 막힘 (0바이트)", CoachPolicy.blockedForWatch("com.samsung.android.messaging", "메시지")
                && CoachPolicy.blockedForWatch(CoachPolicy.KAKAO, "카카오톡"), "");
        check("보통 앱은 들은 말과 상관없이 시킬 수 있음", !CoachPolicy.blockedForControl("com.google.android.youtube", "YouTube", nc), "");

        System.out.println("카톡 채팅방 별명 (1.8)");
        String[] al = CoachPolicy.aliasCommand("카톡 채팅방 세상에서 제일 좋은 여봉을 와이프로 저장해 줘");
        check("'카톡 채팅방 ○○을 와이프로 저장해 줘' → {방, 별명}", al != null && al[0].equals("세상에서 제일 좋은 여봉") && al[1].equals("와이프"),
                al == null ? null : Arrays.toString(al));
        String[] al2 = CoachPolicy.aliasCommand("세상에서 제일 좋은 여봉 채팅방을 와이프로 지정해 줘");
        check("'○○ 채팅방을 와이프로 지정해 줘'", al2 != null && al2[0].equals("세상에서 제일 좋은 여봉") && al2[1].equals("와이프"),
                al2 == null ? null : Arrays.toString(al2));
        String[] al3 = CoachPolicy.aliasCommand("카톡에서 '세상에서 제일 좋은 여봉'을 와이프라고 등록해");
        check("따옴표·'라고 등록'", al3 != null && al3[0].equals("세상에서 제일 좋은 여봉") && al3[1].equals("와이프"),
                al3 == null ? null : Arrays.toString(al3));
        String[] al4 = CoachPolicy.aliasCommand("카톡 엄마 방을 엄마로 저장해 줘");
        check("'카톡 엄마 방을 엄마로' → 같은 이름이면 저장하지 않음", al4 == null, al4 == null ? null : Arrays.toString(al4));
        check("저장 말이 아니면 아님 (카톡 보내기·사진 배경 설정)", CoachPolicy.aliasCommand("카톡으로 엄마한테 곧 도착 보내 줘") == null
                && CoachPolicy.aliasCommand("이 사진을 배경으로 설정해 줘") == null && CoachPolicy.aliasCommand(null) == null, "");
        java.util.Map<String, String> am = new java.util.LinkedHashMap<>();
        am.put("와이프", "세상에서 제일 좋은 여봉");
        check("별명 → 방 이름 ('님'·띄어쓰기 무시), 별명 아니면 그대로", CoachPolicy.resolveAlias(am, "와이프").equals("세상에서 제일 좋은 여봉")
                && CoachPolicy.resolveAlias(am, "와이프님").equals("세상에서 제일 좋은 여봉")
                && CoachPolicy.resolveAlias(am, "엄마").equals("엄마") && CoachPolicy.resolveAlias(null, "엄마").equals("엄마"), "");
        CoachPolicy.Command ac = new CoachPolicy.Command();
        ac.kind = CoachPolicy.KIND_KAKAO;
        ac.recipient = "와이프";
        ac.goal = "카카오톡에서 와이프에게 곧 도착이라고 보내기";
        String used = CoachPolicy.applyAlias(ac, am);
        check("카톡 보내기: 받는 사람·목표의 별명을 방 이름으로", used.equals("와이프") && ac.recipient.equals("세상에서 제일 좋은 여봉")
                && ac.goal.contains("'세상에서 제일 좋은 여봉'에게") && !ac.goal.contains("와이프"), ac.recipient + " / " + ac.goal);
        CoachPolicy.Command ac2 = new CoachPolicy.Command();
        ac2.recipient = "엄마";
        ac2.goal = "와이프로그램 열기";
        check("별명이 다른 낱말 안에 있으면 안 바꿈 ('와이프로그램')", CoachPolicy.applyAlias(ac2, am).isEmpty() && ac2.goal.equals("와이프로그램 열기")
                && ac2.recipient.equals("엄마"), ac2.goal);

        System.out.println("카톡 채팅방 요약·답장 (1.8)");
        String[] kr = CoachPolicy.kakaoReply("와이프 채팅방 내용 요약해서 답장 보내줘");
        check("'와이프 채팅방 내용 요약해서 답장 보내줘' → 와이프·답장", kr != null && kr[0].equals("와이프") && kr[1].equals("1"),
                kr == null ? null : Arrays.toString(kr));
        String[] kr2 = CoachPolicy.kakaoReply("세상에서 제일 좋은 여봉 채팅방 요약해 줘");
        check("긴 방 이름·요약만", kr2 != null && kr2[0].equals("세상에서 제일 좋은 여봉") && kr2[1].isEmpty(), kr2 == null ? null : Arrays.toString(kr2));
        String[] kr3 = CoachPolicy.kakaoReply("와이프한테 온 카톡 뭐래");
        check("'와이프한테 온 카톡 뭐래'", kr3 != null && kr3[0].equals("와이프") && kr3[1].isEmpty(), kr3 == null ? null : Arrays.toString(kr3));
        String[] kr4 = CoachPolicy.kakaoReply("와이프 카톡 요약하고 답장해 줘");
        check("'와이프 카톡 요약하고 답장해 줘'", kr4 != null && kr4[0].equals("와이프") && kr4[1].equals("1"), kr4 == null ? null : Arrays.toString(kr4));
        String[] kr5 = CoachPolicy.kakaoReply("카톡에서 와이프 채팅방 요약");
        check("'카톡에서 와이프 채팅방 요약'", kr5 != null && kr5[0].equals("와이프"), kr5 == null ? null : Arrays.toString(kr5));
        String[] kr6 = CoachPolicy.kakaoReply("카톡 요약해 줘");
        check("방 이름이 없으면 빈 글 (어느 방인지 묻는다)", kr6 != null && kr6[0].isEmpty(), kr6 == null ? null : Arrays.toString(kr6));
        check("요약 말이 아니면 아님 (카톡 보내기·기사 요약)", CoachPolicy.kakaoReply("카톡으로 엄마한테 곧 도착 보내 줘") == null
                && CoachPolicy.kakaoReply("이 기사 요약해 줘") == null && CoachPolicy.kakaoReply(null) == null, "");
        check("요약·답장도 카카오톡만 열고(텔레그램·은행은 그대로 막힘)",
                !CoachPolicy.blockedForControl(CoachPolicy.KAKAO, "카카오톡", CoachPolicy.KIND_KAKAO_REPLY)
                        && CoachPolicy.blockedForControl("org.telegram.messenger", "Telegram", CoachPolicy.KIND_KAKAO_REPLY)
                        && CoachPolicy.blockedForControl("com.kbstar.kbbank", "KB스타뱅킹", CoachPolicy.KIND_KAKAO_REPLY), "");
        check("방 이름 맞추기 (띄어쓰기 무시, 세 글자 이상은 뒤 인원 수 허용)", CoachPolicy.roomMatch("세상에서 제일좋은 여봉", "세상에서 제일 좋은 여봉")
                && CoachPolicy.roomMatch("우리 가족 4", "우리 가족") && CoachPolicy.roomMatch("엄마", "엄마")
                && !CoachPolicy.roomMatch("엄마랑 저녁", "엄마") && !CoachPolicy.roomMatch("가족4", "가족") && !CoachPolicy.roomMatch("", "엄마"), "");
        org.json.JSONArray room = new org.json.JSONArray()
                .put(CoachPolicy.node("title", "세상에서 제일 좋은 여봉", "", "TextView", false, false, false, 100, 120, 600, 180))
                .put(CoachPolicy.node("m1", "오늘 몇 시에 와?", "", "TextView", false, false, false, 100, 900, 600, 960))
                .put(CoachPolicy.node("input", "", "메시지 입력", "EditText", true, true, false, 100, 2200, 900, 2300));
        check("채팅방 안인지: 위쪽 방 이름 + 글 쓰는 칸", CoachPolicy.inRoom(room, "세상에서 제일 좋은 여봉", 2400)
                && !CoachPolicy.inRoom(room, "엄마", 2400), "");
        org.json.JSONArray list = new org.json.JSONArray()
                .put(CoachPolicy.node("t", "채팅", "", "TextView", false, false, false, 40, 100, 300, 160))
                .put(CoachPolicy.node("r1", "엄마", "", "TextView", true, false, false, 200, 400, 800, 460))
                .put(CoachPolicy.node("r2", "세상에서 제일 좋은 여봉", "", "TextView", true, false, false, 200, 600, 800, 660));
        check("채팅 목록에서 방 줄 찾기 (글 쓰는 칸 없으면 방 안 아님)", CoachPolicy.findRoom(list, "세상에서 제일 좋은 여봉", 2400) == 2
                && CoachPolicy.findRoom(list, "아빠", 2400) == -1 && !CoachPolicy.inRoom(list, "세상에서 제일 좋은 여봉", 2400), "");
        check("전송 버튼", CoachPolicy.isSendButton("", "전송") && CoachPolicy.isSendButton("보내기", "") && !CoachPolicy.isSendButton("전송하기", "")
                && !CoachPolicy.isSendButton("", ""), "");
        List<String> log = CoachPolicy.chatLog(Arrays.asList("", "여봉", "오늘 몇 시에 와?", "오늘 몇 시에 와?", "카드 1234-5678-9012-3456 이거야",
                "7시쯤"), 1000);
        check("대화 줄: 빈 줄·같은 줄 빼고 긴 숫자는 [숫자]", log.size() == 4 && log.get(1).equals("오늘 몇 시에 와?")
                && log.get(2).contains("[숫자]") && !log.get(2).contains("9012"), log);
        List<String> log2 = CoachPolicy.chatLog(Arrays.asList("가나다라마", "바사아자차", "카타파하"), 10);
        check("대화 줄: 최근 쪽부터 글자 수 한도까지", log2.equals(Arrays.asList("바사아자차", "카타파하")), log2);
        String[] sr = CoachPolicy.summaryReply(new JSONObject().put("say", "7시에 오냐고 물었어요")
                .put("actions", new org.json.JSONArray().put(new JSONObject().put("type", "type_text").put("text", "응 7시쯤 도착해"))));
        check("요약·답장: say + 첫 type_text", sr[0].equals("7시에 오냐고 물었어요") && sr[1].equals("응 7시쯤 도착해"), Arrays.toString(sr));
        String[] sr2 = CoachPolicy.summaryReply(new JSONObject().put("summary", "S").put("reply", "R").put("say", "x"));
        check("요약·답장: summary·reply 칸이 있으면 그것", sr2[0].equals("S") && sr2[1].equals("R"), Arrays.toString(sr2));
        check("확인 카드에 요약과 보낼 답장", CoachPolicy.replyConfirmText("와이프", "S", "R").contains("와이프")
                && CoachPolicy.replyConfirmText("와이프", "S", "R").contains("↩ 보낼 답장\nR"), "");

        System.out.println("대화 앱 '열기만' (1.7)");
        check("직접 시킨 카톡 열기 → 열기만", CoachPolicy.launchOnly(CoachPolicy.KAKAO, "카카오톡", "", true), "");
        check("카톡 보내기(kakao_send)는 열기만이 아니라 그대로 진행", !CoachPolicy.launchOnly(CoachPolicy.KAKAO, "카카오톡", CoachPolicy.KIND_KAKAO, true), "");
        check("직접 시킨 게 아니면 열지 않음", !CoachPolicy.launchOnly(CoachPolicy.KAKAO, "카카오톡", "", false), "");
        check("은행·인증 앱은 열기도 안 함", !CoachPolicy.launchOnly("com.kbstar.kbbank", "KB스타뱅킹", "", true)
                && !CoachPolicy.launchOnly("com.sampleapp", "PASS", "", true), "");
        check("보통 앱은 '열기만' 대상 아님 (그냥 시킨다)", !CoachPolicy.launchOnly("com.google.android.youtube", "YouTube", "", true), "");

        System.out.println("사진 정리 말 (1.7)");
        boolean[] p1 = CoachPolicy.photoCleanup("내 사진첩에서 캡처한 사진 다 지워줘");
        check("'사진첩에서 캡처한 사진 다 지워줘' → 캡처", p1 != null && p1[0] && !p1[1], p1 == null ? null : Arrays.toString(p1));
        boolean[] p2 = CoachPolicy.photoCleanup("중복된 사진 정리해 줘");
        check("'중복된 사진 정리해 줘' → 중복", p2 != null && !p2[0] && p2[1], p2 == null ? null : Arrays.toString(p2));
        boolean[] p3 = CoachPolicy.photoCleanup("갤러리에서 스크린샷이랑 똑같은 사진 삭제해");
        check("'스크린샷이랑 똑같은 사진 삭제해' → 둘 다", p3 != null && p3[0] && p3[1], p3 == null ? null : Arrays.toString(p3));
        boolean[] p4 = CoachPolicy.photoCleanup("사진 다 지워 줘");
        check("'사진 다 지워 줘' → 어떤 사진인지 모름 (전부 지우기 안 함)", p4 != null && !p4[0] && !p4[1], p4 == null ? null : Arrays.toString(p4));
        check("지우기 말이 없으면 아님 ('캡처한 사진 보여 줘', '유튜브 열어 줘')",
                CoachPolicy.photoCleanup("캡처한 사진 보여 줘") == null && CoachPolicy.photoCleanup("유튜브 열어 줘") == null
                        && CoachPolicy.photoCleanup(null) == null, "");
        check("다른 앱 일은 사진 정리가 아님 ('인스타에서 내 사진 삭제해 줘')", CoachPolicy.photoCleanup("인스타에서 내 사진 삭제해 줘") == null
                && CoachPolicy.photoCleanup("카톡 사진 지워 줘") == null, "");
        check("직접 말에 앱 이름: '카톡 열어 줘' → 카카오톡", CoachPolicy.userNamed("카톡 열어 줘", CoachPolicy.KAKAO, "카카오톡")
                && CoachPolicy.userNamed("텔레그램 켜 줘", "org.telegram.messenger", "Telegram") // 1.9: 한글 이름으로도
                && CoachPolicy.userNamed("메세지 열어 줘", "com.samsung.android.messaging", "메시지")
                && !CoachPolicy.userNamed("유튜브 열어 줘", "com.samsung.android.messaging", "메시지")
                && CoachPolicy.userNamed("텔레그램 켜 줘", "org.telegram.messenger", "텔레그램")
                && !CoachPolicy.userNamed("유튜브 열어 줘", CoachPolicy.KAKAO, "카카오톡") && !CoachPolicy.userNamed("", CoachPolicy.KAKAO, "카카오톡"), "");
        check("캡처 사진 알아보기: 폴더·이름", CoachPolicy.isScreenshot("DCIM/Screenshots/", "Screenshots", "a.jpg")
                && CoachPolicy.isScreenshot("Pictures/", "Camera", "Screenshot_20261222-100101_YouTube.jpg")
                && CoachPolicy.isScreenshot("Pictures/스크린샷/", "스크린샷", "x.png")
                && !CoachPolicy.isScreenshot("DCIM/Camera/", "Camera", "20261222_100101.jpg")
                && !CoachPolicy.isScreenshot(null, null, null), "");
        List<CoachPolicy.Photo> ph = Arrays.asList(new CoachPolicy.Photo(1, 100, 3000, "aa"), new CoachPolicy.Photo(2, 100, 1000, "aa"),
                new CoachPolicy.Photo(3, 100, 2000, "aa"), new CoachPolicy.Photo(4, 100, 1000, "bb"), new CoachPolicy.Photo(5, 200, 1000, "aa"),
                new CoachPolicy.Photo(6, 300, 0, ""), new CoachPolicy.Photo(7, 300, 0, ""), new CoachPolicy.Photo(8, 400, 0, "cc"),
                new CoachPolicy.Photo(9, 400, 0, "cc"));
        List<CoachPolicy.Photo> dup = CoachPolicy.duplicates(ph);
        java.util.Set<Long> ids = new java.util.HashSet<>();
        for (CoachPolicy.Photo x : dup) ids.add(x.id);
        check("중복: 같은 크기·같은 내용끼리, 가장 먼저 찍은 한 장(2번)은 남김 — 1·3번만", ids.contains(1L) && ids.contains(3L) && !ids.contains(2L),
                ids);
        check("중복: 내용이 다르거나(4) 크기가 다르면(5) 아님, 해시 없으면(6·7) 묶지 않음", !ids.contains(4L) && !ids.contains(5L)
                && !ids.contains(6L) && !ids.contains(7L), ids);
        check("중복: 찍은 시각이 없으면 id 작은 것(8)을 남김", ids.contains(9L) && !ids.contains(8L) && ids.size() == 3, ids);

        System.out.println("앱 찾기 (설치된 앱 이름으로, 대소문자·띄어쓰기 무시)");
        List<String[]> apps = Arrays.asList(new String[]{"com.google.android.youtube", "YouTube"},
                new String[]{"com.google.android.apps.youtube.music", "YouTube Music"},
                new String[]{"com.sampleapp", "배달의민족"}, new String[]{"com.nhn.android.nmap", "네이버 지도"},
                new String[]{"com.instagram.barcelona", "Threads"}, new String[]{"com.kakao.talk", "카카오톡"});
        check("패키지가 있으면 그것", "com.sampleapp".equals(CoachPolicy.matchApp(apps, "com.sampleapp", "아무거나")), "");
        check("'youtube' → YouTube (Music 아님)", "com.google.android.youtube".equals(CoachPolicy.matchApp(apps, "", "youtube")), "");
        check("'배달의 민족' (띄어쓰기) → 배민", "com.sampleapp".equals(CoachPolicy.matchApp(apps, "", "배달의 민족")), "");
        check("'네이버지도' → 네이버 지도", "com.nhn.android.nmap".equals(CoachPolicy.matchApp(apps, "", "네이버지도")), "");
        check("'threads' → Threads", "com.instagram.barcelona".equals(CoachPolicy.matchApp(apps, "", "THREADS")), "");
        check("없는 앱은 null", CoachPolicy.matchApp(apps, "", "없는앱이름") == null && CoachPolicy.matchApp(apps, "", "") == null, "");

        System.out.println("화면 바뀜");
        JSONArray a1 = new JSONArray().put(n);
        JSONArray a2 = new JSONArray().put(CoachPolicy.node("sort_btn", "낮은가격순", "", "Button", true, false, false, 1, 1, 2, 2));
        check("글자가 같으면 같은 값, 다르면 다른 값", CoachPolicy.signature("p", a1).equals(CoachPolicy.signature("p", new JSONArray().put(n)))
                && !CoachPolicy.signature("p", a1).equals(CoachPolicy.signature("p", a2)), "");


        System.out.println("1.14 길게 누르기·배우기 (찰스님 '내 파일에서 삭제 기능을 못 찾아 — 대화하며, 내가 해 준 걸 기억해서 다음에')");
        CoachPolicy.Action lc = CoachPolicy.action(new JSONObject().put("type", "long_click").put("target_text", "a.apk"));
        check("long_click 동작을 읽는다", lc != null && "long_click".equals(lc.type), lc);
        CoachPolicy.Action lcd = CoachPolicy.action(new JSONObject().put("type", "long_click").put("target_text", "삭제"));
        check("길게 누르기도 위험 버튼('삭제')이면 확인", CoachPolicy.needsConfirm(lcd, "", "") && !CoachPolicy.needsConfirm(lc, "a.apk", ""), "");
        check("말로 가르치기: '기억해, …'", "내 파일에서 삭제는 파일을 길게 누르면 나와".equals(CoachPolicy.learnTip("기억해, 내 파일에서 삭제는 파일을 길게 누르면 나와")),
                CoachPolicy.learnTip("기억해, 내 파일에서 삭제는 파일을 길게 누르면 나와"));
        check("말로 가르치기: '… 기억해 줘'", "카톡 요약은 세 줄로".equals(CoachPolicy.learnTip("카톡 요약은 세 줄로 기억해 줘")),
                CoachPolicy.learnTip("카톡 요약은 세 줄로 기억해 줘"));
        check("말로 가르치기: '… 있다고 기억해 둬' · '…라고 외워 줘'", "삭제는 점 세 개 메뉴에 있다고".equals(CoachPolicy.learnTip("삭제는 점 세 개 메뉴에 있다고 기억해 둬"))
                && "와이프 생일은 3월 2일".equals(CoachPolicy.learnTip("와이프 생일은 3월 2일이라고 외워 줘")),
                CoachPolicy.learnTip("삭제는 점 세 개 메뉴에 있다고 기억해 둬") + " / " + CoachPolicy.learnTip("와이프 생일은 3월 2일이라고 외워 줘"));
        check("말로 가르치기: '다음부터 …'", "유튜브는 소리 끄고 열어 줘".equals(CoachPolicy.learnTip("다음부터는 유튜브는 소리 끄고 열어 줘")),
                CoachPolicy.learnTip("다음부터는 유튜브는 소리 끄고 열어 줘"));
        check("내용 없는 '기억해 줘'·'다음부터 이렇게 해' → 빈 글(무엇을 기억할지 묻기)",
                "".equals(CoachPolicy.learnTip("기억해 줘")) && "".equals(CoachPolicy.learnTip("다음부터 이렇게 해 줘")), "");
        check("가르치는 말이 아니면 null (평소 명령·'배운 거 보여 줘')", CoachPolicy.learnTip("내 파일 열어서 중복 파일 지워 줘") == null
                && CoachPolicy.learnTip("배운 거 보여 줘") == null && CoachPolicy.learnTip("유튜브 열어 줘") == null, "");
        check("'배운 거 보여 줘'·'기억한 거 알려 줘' → 목록", CoachPolicy.learnList("배운 거 보여 줘") && CoachPolicy.learnList("기억한 것 알려 줘")
                && !CoachPolicy.learnList("유튜브 열어 줘"), "");
        check("보여 주기 시작: '가르쳐 줄게 중복 파일 지우기' → 목표", "중복 파일 지우기".equals(CoachPolicy.teachStart("가르쳐 줄게 중복 파일 지우기")),
                CoachPolicy.teachStart("가르쳐 줄게 중복 파일 지우기"));
        check("보여 주기 시작: '중복 파일 지우는 법 보여 줄게' → '중복 파일 지우'", "중복 파일 지우".equals(CoachPolicy.teachStart("중복 파일 지우는 법 보여 줄게")),
                CoachPolicy.teachStart("중복 파일 지우는 법 보여 줄게"));
        check("보여 주기 시작: '내가 보여 줄게' → 빈 목표(막혔던 일)", "".equals(CoachPolicy.teachStart("내가 보여 줄게")), CoachPolicy.teachStart("내가 보여 줄게"));
        check("'알려 줘'(부탁)는 보여 주기 아님", CoachPolicy.teachStart("날씨 알려 줘") == null && CoachPolicy.teachStart("유튜브 열어 줘") == null, "");
        check("보여 주기 끝·취소 말", CoachPolicy.teachEnd("다 했어") && CoachPolicy.teachEnd("끝") && CoachPolicy.teachEnd("됐어요")
                && !CoachPolicy.teachEnd("다 했어 이제 유튜브 열어") && CoachPolicy.teachCancel("취소") && CoachPolicy.teachCancel("배우기 취소"), "");
        check("막힌 뒤 설명으로 보는 말", CoachPolicy.looksLikeHint("파일을 길게 누르면 아래에 삭제가 나와") && CoachPolicy.looksLikeHint("오른쪽 위 점 세 개 눌러서 편집")
                && !CoachPolicy.looksLikeHint("유튜브 열어 줘") && !CoachPolicy.looksLikeHint("카톡 와이프한테 곧 간다고 보내 줘"), "");
        check("다시 시킬 목표에 설명을 붙임", CoachPolicy.retryGoal("중복 파일 지워", "길게 눌러").contains("찰스님 설명: 길게 눌러"), "");
        check("막힘 판정: 못 찾음·물어봄은 막힘, 끝남·멈춤·보호·로그인·서버 못 닿음·취소는 아님",
                CoachPolicy.stuck("누를 버튼('삭제')을 찾지 못했어요.") && CoachPolicy.stuck("❓ 어떤 파일인가요?")
                        && CoachPolicy.stuck("스무 번까지 해 봤지만 끝나지 않아 멈췄어요. 남은 건 직접 해 주세요.")
                        && !CoachPolicy.stuck("✅ 다 했어요.") && !CoachPolicy.stuck("■ 멈췄어요.") && !CoachPolicy.stuck("🔒 보호하는 앱이라 멈췄어요.")
                        && !CoachPolicy.stuck("🔑 로그인이 필요해요") && !CoachPolicy.stuck("코치 서버에 닿지 못했어요 (x).")
                        && !CoachPolicy.stuck("취소했어요 — 누르지 않았어요."), "");

        CoachPolicy.Step s1 = CoachPolicy.step(true, "com.sec.android.app.myfiles", "내 파일", "jarvis-coach-1.13 (1).apk 530KB", "", "com.sec.android.app.myfiles:id/name",
                false, "app.jarvis.web.myjarvis.coach", "com.sec.android.app.launcher");
        check("보여 주기 단계: 길게 누름·글자·짧은 이름", s1 != null && "long_click".equals(s1.type) && s1.id.equals("name")
                && s1.text.startsWith("jarvis-coach") && CoachPolicy.stepLabel(s1).startsWith("길게 누름 '"), s1 == null ? "null" : s1.json());
        check("보여 주기 단계를 적지 않는 곳: 비밀번호 칸·우리 앱·홈 화면·런처·은행 앱·글자 없음",
                CoachPolicy.step(false, "com.x", "x", "1234", "", "", true, "own", "home") == null
                        && CoachPolicy.step(false, "own", "자비스 코치", "버튼", "", "", false, "own", "home") == null
                        && CoachPolicy.step(false, "home", "One UI 홈", "내 파일", "", "", false, "own", "home") == null
                        && CoachPolicy.step(false, "com.sec.android.app.launcher", "", "내 파일", "", "", false, "own", "") == null
                        && CoachPolicy.step(false, "com.kbstar.kbbank", "KB스타뱅킹", "이체", "", "", false, "own", "home") == null
                        && CoachPolicy.step(false, "com.x", "x", "", "", "", false, "own", "home") == null, "");
        CoachPolicy.Step s2 = CoachPolicy.step(false, "com.x", "x", "카드 1234-5678-9012-3456", "", "", false, "own", "home");
        check("보여 주기 단계: 긴 숫자(카드 번호)는 가림", s2 != null && s2.text.contains("[숫자]") && !s2.text.contains("9012"), s2 == null ? "null" : s2.text);

        CoachPolicy.Recipe rc = new CoachPolicy.Recipe();
        rc.goal = "내 파일에서 중복 파일 지우기";
        rc.label = "내 파일";
        rc.pkg = "com.sec.android.app.myfiles";
        rc.at = 1;
        rc.steps.add(s1);
        CoachPolicy.Step del = CoachPolicy.step(false, "com.sec.android.app.myfiles", "내 파일", "삭제", "", "", false, "own", "home");
        rc.steps.add(del);
        CoachPolicy.Recipe rc2 = CoachPolicy.Recipe.of(new JSONObject(rc.json().toString()));
        check("배운 방법 저장·읽기 그대로", rc2 != null && rc2.goal.equals(rc.goal) && rc2.steps.size() == 2 && "long_click".equals(rc2.steps.get(0).type)
                && "삭제".equals(rc2.steps.get(1).text), rc2 == null ? "null" : rc2.json());
        check("깨진 방법(단계 없음·패키지 이상)은 버림", CoachPolicy.Recipe.of(new JSONObject().put("goal", "x").put("steps", new JSONArray())) == null
                && CoachPolicy.Step.of(new JSONObject().put("pkg", "a b").put("text", "x")) == null, "");
        check("참고 글: 목표·단계 순서", rc.hint().contains("내 파일에서 중복 파일 지우기") && rc.hint().contains("1) 길게 누름") && rc.hint().contains("2) 누름 '삭제'")
                && rc.hint().length() <= 500, rc.hint());
        List<CoachPolicy.Recipe> rcl = new java.util.ArrayList<>();
        CoachPolicy.Recipe wifi = new CoachPolicy.Recipe();
        wifi.goal = "와이파이 꺼 줘";
        wifi.pkg = "com.android.settings";
        wifi.steps.add(CoachPolicy.step(false, "com.android.settings", "설정", "Wi-Fi", "", "", false, "own", "home"));
        rcl.add(wifi);
        rcl.add(rc);
        check("비슷한 말이면 배운 방법: '내파일에서 중복된 파일 지워 줘' → 중복 파일 지우기",
                CoachPolicy.matchRecipe("내파일에서 중복된 파일 지워 줘", rcl) == 1, CoachPolicy.similar("내파일에서 중복된 파일 지워 줘", rc.goal));
        check("다른 일이면 아님: '내 파일에서 큰 파일 지워 줘'·'와이파이 켜 줘'·'유튜브 열어 줘'",
                CoachPolicy.matchRecipe("내 파일에서 큰 파일 지워 줘", rcl) == -1 && CoachPolicy.matchRecipe("와이파이 켜 줘", rcl) == -1
                        && CoachPolicy.matchRecipe("유튜브 열어 줘", rcl) == -1,
                CoachPolicy.similar("내 파일에서 큰 파일 지워 줘", rc.goal) + " / " + CoachPolicy.similar("와이파이 켜 줘", wifi.goal));
        check("같은 말이면 1.0", CoachPolicy.similar("와이파이 꺼 줘", "와이파이 꺼 줘") >= 0.99, "");

        List<String[]> apps2 = Arrays.asList(new String[]{"com.sec.android.app.myfiles", "내 파일"}, new String[]{"com.google.android.youtube", "YouTube"},
                new String[]{"com.x.my", "내"});
        String[] ma = CoachPolicy.mentionedApp("내 파일에서 삭제는 길게 누르면 나와", apps2);
        check("말에 나온 앱(가장 긴 이름): '내 파일'", ma != null && ma[0].equals("com.sec.android.app.myfiles"), ma == null ? "null" : ma[0]);
        check("앱이 안 나오면 null", CoachPolicy.mentionedApp("삭제는 길게 누르면 나와", apps2) == null, "");

        List<CoachPolicy.Tip2> tl = new java.util.ArrayList<>();
        CoachPolicy.Tip2 tp1 = CoachPolicy.Tip2.of(new JSONObject().put("pkg", "com.sec.android.app.myfiles").put("label", "내 파일").put("text", "길게 누르면 삭제"));
        CoachPolicy.Tip2 tp2 = CoachPolicy.Tip2.of(new JSONObject().put("pkg", "com.kakao.talk").put("label", "카카오톡").put("text", "요약은 세 줄"));
        CoachPolicy.Tip2 tp3 = CoachPolicy.Tip2.of(new JSONObject().put("pkg", "").put("text", "존댓말로 답해"));
        tl.add(tp1);
        tl.add(tp2);
        tl.add(tp3);
        JSONArray lf = CoachPolicy.learnedFor("com.sec.android.app.myfiles", tl, rcl);
        String lfs = lf.toString();
        check("계획 참고(learned): 그 앱 메모·그 앱 방법·모든 앱 메모·기본 요령, 다른 앱(카톡) 메모는 빼고",
                lfs.contains("길게 누르면 삭제") && lfs.contains("중복 파일 지우기") && lfs.contains("존댓말로 답해") && lfs.contains("저장공간 분석")
                        && !lfs.contains("요약은 세 줄") && !lfs.contains("와이파이"), lfs);
        int total = 0;
        for (int i = 0; i < lf.length(); i++) total += lf.optString(i).length();
        check("계획 참고: 8개·1500자까지", lf.length() <= 8 && total <= 1500, lf.length() + "/" + total);
        JSONArray lo = CoachPolicy.learnedFor("com.other", tl, rcl);
        check("다른 앱 화면이면 모든 앱 메모 + 기본 요령(길게 누르기)만", lo.toString().contains("존댓말") && lo.toString().contains("길게 누르면(long_click)")
                && !lo.toString().contains("길게 누르면 삭제") && !lo.toString().contains("중복 파일 지우기"), lo);
        JSONArray lc2 = CoachPolicy.learnedForCommand("내 파일 열어서 필요없거나 중복되는 파일 삭제해 줘", tl);
        check("/command 참고: 파일 정리 말이면 파일 앱 안내 + 말에 나온 앱(내 파일) 메모", lc2.toString().contains(CoachPolicy.MYFILES)
                && lc2.toString().contains("길게 누르면 삭제") && !lc2.toString().contains("요약은 세 줄"), lc2);
        check("Tip2 저장·읽기, 빈 내용은 버림", CoachPolicy.Tip2.of(new JSONObject(tp1.json().toString())).text.equals("길게 누르면 삭제")
                && CoachPolicy.Tip2.of(new JSONObject().put("text", "")) == null, "");


        System.out.println("1.15 파일 정리 끝까지 (찰스님 '삭제까지 하라고 했는데 방법만 알려 주고 멈추면 어떡해')");
        check("파일 이름 알아보기: apk·json·png 는 맞고 시간·버전 숫자·주소는 아님", CoachPolicy.fileName("jarvis-coach-1.7.apk")
                && CoachPolicy.fileName("download-20261222-123824.json") && CoachPolicy.fileName("1727912182871.png")
                && !CoachPolicy.fileName("12.40") && !CoachPolicy.fileName("1.9") && !CoachPolicy.fileName("https://a.com/x.apk")
                && !CoachPolicy.fileName("12월 22일 오후 12:40"), "");
        check("크기 글자: '534 KB' → 534KB, '1.2 MB'", "534KB".equals(CoachPolicy.sizeOf("jarvis-coach-1.4.apk MTP 호스트 534 KB"))
                && "1.2MB".equals(CoachPolicy.sizeOf("1.2 MB")) && CoachPolicy.sizeOf("없음").isEmpty(), CoachPolicy.sizeOf("534 KB"));
        check("버전은 숫자로: 1.14 > 1.9, 1.10 > 1.9, 2.0 > 1.99, 1.0 = 1", CoachPolicy.cmpVer("1.14", "1.9") > 0 && CoachPolicy.cmpVer("1.10", "1.9") > 0
                && CoachPolicy.cmpVer("2.0", "1.99") > 0 && CoachPolicy.cmpVer("1.0", "1") == 0, "");
        boolean[] f1 = CoachPolicy.fileCleanup("구버전 APK를 길게 눌러 선택 후 삭제");
        boolean[] f2 = CoachPolicy.fileCleanup("내파일 열어서 필요없거나 중복되는 파일 삭제해 줘");
        boolean[] f3 = CoachPolicy.fileCleanup("중복 파일 지워 줘");
        check("파일 정리 말: 팁의 할 일('구버전 APK … 삭제') → 옛 버전 APK", f1 != null && f1[0] && !f1[1], Arrays.toString(f1));
        check("파일 정리 말: '필요없거나 중복되는 파일 삭제' → 옛 버전 + 복사본", f2 != null && f2[0] && f2[1], Arrays.toString(f2));
        check("파일 정리 말: '중복 파일 지워 줘' → 복사본 + 같은 앱 옛 버전 (1.16 찰스님에게는 버전만 다른 APK 도 중복)", f3 != null && f3[1] && f3[0], Arrays.toString(f3));
        check("파일 정리 아님: 사진 말(1.7 사진 정리 창)·드라이브·지우기 말 없음",
                CoachPolicy.fileCleanup("중복 사진 지워 줘") == null && CoachPolicy.fileCleanup("드라이브에서 중복 파일 지워 줘") == null
                        && CoachPolicy.fileCleanup("내 파일 열어 줘") == null && CoachPolicy.fileCleanup("유튜브 열어 줘") == null, "");

        List<CoachPolicy.FileRow> rows = new java.util.ArrayList<>();
        for (String fnm : new String[]{"jarvis-coach-1.9.apk", "jarvis-coach-1.7.apk", "jarvis-coach-1.6.apk", "jarvis-coach-1.4.apk",
                "jarvis-coach-1.14.apk", "jarvis-coach-1.13.apk", "jarvis-coach-1.13 (1).apk", "jarvis-1.51.apk", "jarvis-1.50.apk",
                "download-20261222-123824.json", "1727912182871.png", "jarvis-call-1.2.apk"}) rows.add(new CoachPolicy.FileRow(fnm, "500KB"));
        List<List<String>> tk = CoachPolicy.cleanupTargets(rows, true, false);
        List<String> del1 = tk.get(0), keep1 = tk.get(1);
        check("옛 버전 APK: 코치는 1.14 를 남기고(1.9 아님!) 1.4·1.6·1.7·1.9·1.13 을 지움", keep1.contains("jarvis-coach-1.14.apk")
                && !keep1.contains("jarvis-coach-1.9.apk") && del1.containsAll(Arrays.asList("jarvis-coach-1.9.apk", "jarvis-coach-1.7.apk",
                "jarvis-coach-1.6.apk", "jarvis-coach-1.4.apk", "jarvis-coach-1.13.apk", "jarvis-coach-1.13 (1).apk"))
                && !del1.contains("jarvis-coach-1.14.apk"), del1 + " / " + keep1);
        check("옛 버전 APK: 앱 이름별로 따로 (자비스 1.51 남기고 1.50, 하나뿐인 통화 앱·json·png 는 그대로)",
                keep1.contains("jarvis-1.51.apk") && del1.contains("jarvis-1.50.apk") && !del1.contains("jarvis-call-1.2.apk")
                        && !del1.contains("download-20261222-123824.json") && !del1.contains("1727912182871.png"), del1);
        List<CoachPolicy.FileRow> rows2 = new java.util.ArrayList<>();
        rows2.add(new CoachPolicy.FileRow("jarvis-coach-1.14.apk", "542KB"));
        rows2.add(new CoachPolicy.FileRow("jarvis-coach-1.14 (1).apk", "542KB"));
        List<List<String>> tk2 = CoachPolicy.cleanupTargets(rows2, true, false);
        check("최신의 복사본은 '옛 버전'만이면 남기고, 복사본도 지우라면 지움", tk2.get(0).isEmpty()
                && CoachPolicy.cleanupTargets(rows2, true, true).get(0).contains("jarvis-coach-1.14 (1).apk"), tk2);
        List<CoachPolicy.FileRow> rows3 = new java.util.ArrayList<>();
        rows3.add(new CoachPolicy.FileRow("보고서.pdf", "1.2MB"));
        rows3.add(new CoachPolicy.FileRow("보고서 (1).pdf", "1.2MB"));
        rows3.add(new CoachPolicy.FileRow("계약서.docx", "30KB"));
        rows3.add(new CoachPolicy.FileRow("계약서 (1).docx", "31KB"));
        rows3.add(new CoachPolicy.FileRow("사진 (1).jpg", "2MB"));
        rows3.add(new CoachPolicy.FileRow("사진 (2).jpg", "2MB"));
        List<List<String>> tk3 = CoachPolicy.cleanupTargets(rows3, false, true);
        check("복사본: 크기가 같은 '보고서 (1).pdf' 는 지우고 원본은 남김, 크기가 다른 '계약서 (1)' 은 그대로",
                tk3.get(0).contains("보고서 (1).pdf") && tk3.get(1).contains("보고서.pdf") && !tk3.get(0).contains("계약서 (1).docx")
                        && !tk3.get(0).contains("계약서.docx"), tk3);
        check("복사본: 원본 없이 (1)·(2) 만 있으면 (1) 남기고 크기가 같은 (2)", tk3.get(0).contains("사진 (2).jpg") && tk3.get(1).contains("사진 (1).jpg"), tk3);
        check("지울 것과 남길 것은 겹치지 않음", java.util.Collections.disjoint(tk.get(0), tk.get(1)) && java.util.Collections.disjoint(tk3.get(0), tk3.get(1)), "");
        check("고른 개수 읽기: '3개 선택됨'·'12 selected', 없으면 -1", CoachPolicy.selectedCount(Arrays.asList("내 파일", "3개 선택됨")) == 3
                && CoachPolicy.selectedCount(Arrays.asList("12 selected")) == 12 && CoachPolicy.selectedCount(Arrays.asList("항목 선택", "전체")) == -1, "");
        check("고르는 화면 글자: '항목 선택'·'1개 선택됨'", CoachPolicy.selectTitle(Arrays.asList("항목 선택")) && CoachPolicy.selectTitle(Arrays.asList("1개 선택됨"))
                && !CoachPolicy.selectTitle(Arrays.asList("다운로드", "전체")), "");
        String cc = CoachPolicy.cleanupConfirm(del1, keep1);
        check("확인 카드: 지울 개수·파일 이름·남길 것·되살리기", cc.contains("휴지통으로 옮길 파일 " + del1.size() + "개") && cc.contains("jarvis-coach-1.9.apk")
                && cc.contains("남길 것") && cc.contains("jarvis-coach-1.14.apk") && cc.contains("30일"), cc);
        List<String> many2 = new java.util.ArrayList<>();
        for (int i = 0; i < 25; i++) many2.add("a-1." + i + ".apk");
        check("확인 카드: 10개까지 이름, 나머지는 '외 N개'", CoachPolicy.cleanupConfirm(many2, new java.util.ArrayList<>()).contains("외 15개"), "");
        check("말만 온 계획에 다시 부탁하는 목표: long_click·confirm_required 안내", CoachPolicy.needActions("파일 지우기").contains("long_click")
                && CoachPolicy.needActions("파일 지우기").startsWith("파일 지우기"), "");


        System.out.println("1.16 '지울 옛 버전·복사본이 없어요' 오판 (찰스님 캡처: jarvis-coach 1.1·1.2·1.3 이 보이는데 '파일 7개 확인 — 없어요')");
        List<CoachPolicy.FileRow> seen = new java.util.ArrayList<>();
        for (String fnm2 : new String[]{"1797912182871.png", "download-20261222-123824.json", "jarvis-coach-1.3.apk", "jarvis-coach-1.2.apk",
                "jarvis-app-keys-backup-2.zip", "jarvis-coach-1.1.apk", "jarvis-1.50.apk"}) seen.add(new CoachPolicy.FileRow(fnm2, "514KB"));
        boolean[] dupK = CoachPolicy.fileCleanup("중복된 파일 지워줘");
        List<List<String>> tkd = CoachPolicy.cleanupTargets(seen, dupK[0], dupK[1]);
        check("캡처 그대로: '중복된 파일 지워줘' → 1.1·1.2 지우고 1.3 남김 (zip·json·png·하나뿐인 자비스 1.50 은 그대로)",
                tkd.get(0).size() == 2 && tkd.get(0).containsAll(Arrays.asList("jarvis-coach-1.1.apk", "jarvis-coach-1.2.apk"))
                        && tkd.get(1).contains("jarvis-coach-1.3.apk") && !tkd.get(0).contains("jarvis-1.50.apk")
                        && !tkd.get(0).contains("jarvis-app-keys-backup-2.zip"), tkd);
        boolean[] oldK = CoachPolicy.fileCleanup("구버전 APK 지워 줘");
        check("'구버전 APK 지워 줘' → 옛 버전만 (복사본은 아님)", oldK != null && oldK[0] && !oldK[1], Arrays.toString(oldK));
        check("'오래된 버전 삭제해 줘'·'구버전 지워 줘'도 파일 정리 (버전이라는 말)", CoachPolicy.fileCleanup("오래된 버전 삭제해 줘") != null
                && CoachPolicy.fileCleanup("구버전 지워 줘") != null, "");
        check("'다운로드 파일 지워 줘'·'APK 지워 줘'만으로는 정리 아님 (무엇을 지울지 없음 → 평소 계획·확인)", CoachPolicy.fileCleanup("다운로드 파일 지워 줘") == null
                && CoachPolicy.fileCleanup("APK 지워 줘") == null, "");
        check("보이지 않는 방향 글자가 붙은 이름도 파일 (\\u200e·\\u2068…\\u2069)", CoachPolicy.fileName("jarvis-coach-1.3.apk\u200e")
                && CoachPolicy.fileName("\u2068jarvis-coach-1.3.apk\u2069") && "jarvis-coach-1.3.apk".equals(new CoachPolicy.FileRow("\u200fjarvis-coach-1.3.apk\u200e ", "").name), "");
        List<CoachPolicy.FileRow> inv = new java.util.ArrayList<>();
        inv.add(new CoachPolicy.FileRow("\u2068jarvis-coach-1.3.apk\u2069", "514KB"));
        inv.add(new CoachPolicy.FileRow("\u2068jarvis-coach-1.1.apk\u2069", "514KB"));
        check("보이지 않는 글자가 붙어도 옛 버전 고르기", CoachPolicy.cleanupTargets(inv, true, false).get(0).equals(Arrays.asList("jarvis-coach-1.1.apk")),
                CoachPolicy.cleanupTargets(inv, true, false));
        check("파일 앱 화면에서는 '필요 없는 거 지워 줘'·'여기 정리해 줘'도 파일 정리", Arrays.equals(CoachPolicy.fileCleanupHere("필요 없는 거 지워 줘"), new boolean[]{true, true, false})
                && CoachPolicy.fileCleanupHere("여기 정리해 줘") != null && CoachPolicy.fileCleanupHere("중복 지워") != null, "");
        check("파일 앱이어도 '이거 지워 줘'(무엇인지 말 없음)·사진 말은 정리 아님", CoachPolicy.fileCleanupHere("이거 지워 줘") == null
                && CoachPolicy.fileCleanupHere("중복 사진 지워 줘") == null && CoachPolicy.fileCleanupHere("구버전 앱 열어 줘") == null, "");
        check("파일 앱: 삼성 내 파일·구글 Files 는 맞고 카톡·갤러리는 아님", CoachPolicy.fileApp("com.sec.android.app.myfiles")
                && CoachPolicy.fileApp("com.google.android.apps.nbu.files") && !CoachPolicy.fileApp("com.kakao.talk")
                && !CoachPolicy.fileApp("com.sec.android.gallery3d") && !CoachPolicy.fileApp(""), "");
        String sn = CoachPolicy.cleanupSeen(seen, false);
        check("지울 게 없을 때 폰에만 보일 설명: 본 파일 이름 + 못 넘겼으면 그렇다고", sn.contains("jarvis-coach-1.3.apk") && sn.contains("넘어가지 않아")
                && !CoachPolicy.cleanupSeen(seen, true).contains("넘어가지"), sn);
        List<CoachPolicy.FileRow> twelve = new java.util.ArrayList<>();
        for (int i = 0; i < 12; i++) twelve.add(new CoachPolicy.FileRow("f" + i + ".txt", ""));
        check("본 파일 이름은 8개까지 + '외 N개'", CoachPolicy.cleanupSeen(twelve, true).contains("외 4개") && !CoachPolicy.cleanupSeen(twelve, true).contains("f8.txt"), "");


        System.out.println("1.17 🧾 기록 보기 + 파일 고르기 (찰스님 '학습을 시켜도 못하네??' + '로그 기록 보는 장치 — 어디서 왜 실패하는지')");
        java.util.Calendar cal = java.util.Calendar.getInstance();
        cal.set(2026, 11, 22, 15, 7, 42);
        String ll = CoachPolicy.logLine(cal.getTimeInMillis(), "파일", "쪽 3: 새 파일 8개\n다음 줄");
        check("기록 한 줄: 시각 [표시] 내용, 줄바꿈은 ⏎", ll.startsWith("15:07:42 [파일] 쪽 3") && ll.contains(" ⏎ 다음 줄") && !ll.contains("\n"), ll);
        StringBuilder longMsg = new StringBuilder();
        for (int i = 0; i < 100; i++) longMsg.append("가나다라마");
        check("기록 한 줄은 300자까지", CoachPolicy.logLine(0, "x", longMsg.toString()).length() < 330, "");
        CoachPolicy.Action la1 = new CoachPolicy.Action();
        la1.type = "type_text";
        la1.text = "비밀 메모 내용";
        CoachPolicy.Action la2 = new CoachPolicy.Action();
        la2.type = "long_click";
        la2.targetText = "jarvis-coach-1.1.apk";
        la2.confirmRequired = true;
        check("기록의 동작: 넣는 글자는 적지 않고 글자 수만", "type_text (8자)".equals(CoachPolicy.logAction(la1))
                && !CoachPolicy.logAction(la1).contains("비밀"), CoachPolicy.logAction(la1));
        check("기록의 동작: 누를 곳 + ⚠확인", "long_click 'jarvis-coach-1.1.apk' ⚠확인".equals(CoachPolicy.logAction(la2)), CoachPolicy.logAction(la2));
        CoachPolicy.Recipe tr = new CoachPolicy.Recipe();
        tr.goal = "중복 파일 지우기";
        tr.steps.add(CoachPolicy.step(true, "com.sec.android.app.myfiles", "내 파일", "jarvis-coach-1.2.apk", "", "", false, "app.jarvis.web.myjarvis.coach", "launcher"));
        tr.steps.add(CoachPolicy.step(false, "com.sec.android.app.myfiles", "내 파일", "삭제", "", "", false, "app.jarvis.web.myjarvis.coach", "launcher"));
        tr.steps.add(CoachPolicy.step(false, "com.sec.android.app.myfiles", "내 파일", "휴지통으로 이동", "", "", false, "app.jarvis.web.myjarvis.coach", "launcher"));
        check("보여 준 방법에 파일 이름 단계가 있으면 '그대로 따라 하기' 대신 파일 정리 (그 파일은 이미 지워졌다)", CoachPolicy.recipeHasFiles(tr), "");
        check("보여 준 방법의 버튼 이름: 파일 이름은 빼고 '삭제'·'휴지통으로 이동'", CoachPolicy.recipeButtons(tr).equals(Arrays.asList("삭제", "휴지통으로 이동")),
                CoachPolicy.recipeButtons(tr));
        CoachPolicy.Recipe nav = new CoachPolicy.Recipe();
        nav.steps.add(CoachPolicy.step(false, "com.sec.android.app.myfiles", "내 파일", "다운로드", "", "", false, "x", "launcher"));
        check("파일 이름이 없는 방법(가는 길만)은 그대로 따라 하기", !CoachPolicy.recipeHasFiles(nav), "");
        List<String> dbt = CoachPolicy.deleteButtons(Arrays.asList("다운로드", "완전 삭제", "이동"));
        check("삭제 버튼 이름: 배운 삭제 비슷한 것 먼저, '다운로드'·'이동'(옮기기)은 넣지 않음", dbt.get(0).equals("완전 삭제") && dbt.contains("삭제")
                && !dbt.contains("다운로드") && !dbt.contains("이동"), dbt);
        List<String> cbt = CoachPolicy.confirmButtons(Arrays.asList("삭제", "휴지통으로 이동"));
        check("확인 창 버튼: 휴지통 쪽 먼저, '이동'만은 없음", cbt.get(0).equals("휴지통으로 이동") && cbt.contains("삭제") && !cbt.contains("이동"), cbt);


        System.out.println("1.18 기록으로 찾은 것 (찰스님 🧾 기록: '사진제외 중복파일'이 사진 정리 창으로 · 413개 훑고 고르다 NullPointerException · 60쪽 한도)");
        check("'내파일에서 사진제외 중복파일 삭제' → 사진 정리 창 아님", CoachPolicy.photoCleanup("내파일에서 사진제외 중복파일 삭제") == null
                && CoachPolicy.photoCleanup("사진 빼고 중복 파일 지워 줘") == null && CoachPolicy.photoCleanup("사진은 말고 중복 지워") == null, "");
        check("사진 정리는 그대로: '중복 사진 지워 줘'·'캡처 사진 삭제'", CoachPolicy.photoCleanup("중복 사진 지워 줘") != null
                && CoachPolicy.photoCleanup("캡처 사진 삭제해 줘") != null, "");
        boolean[] np = CoachPolicy.fileCleanup("내파일에서 사진제외 중복파일 삭제");
        check("'사진제외 중복파일 삭제' → 파일 정리 (옛 버전 + 복사본 + 사진 파일 제외)", np != null && np[0] && np[1] && np.length > 2 && np[2], Arrays.toString(np));
        boolean[] nn = CoachPolicy.fileCleanup("내파일에서 중복파일 삭제");
        check("'중복파일 삭제' → 사진 제외 아님", nn != null && nn.length > 2 && !nn[2], Arrays.toString(nn));
        List<CoachPolicy.FileRow> mix = new java.util.ArrayList<>();
        for (String fnm3 : new String[]{"kakeibo-1.23.apk", "kakeibo-v1.22.apk", "kakeibo-v1.21.apk", "kakeibo-v1.20.apk", "aj-ga-hub-1.14.apk",
                "aj-ga-hub-1.13.apk", "jarvis-watch-1.29.apk", "jarvis-watch-1.29 (1).apk", "kakeibo-test2.apk", "kakeibo-test2 (1).apk",
                "1796724449578.jpg", "1796724449578 (1).jpg", "IMG_0001.HEIC", "IMG_0001 (1).HEIC"}) mix.add(new CoachPolicy.FileRow(fnm3, "500KB"));
        List<List<String>> tka = CoachPolicy.cleanupTargets(mix, true, true, false), tkn = CoachPolicy.cleanupTargets(mix, true, true, true);
        check("찰스님 목록 그대로: kakeibo 1.20~1.22·aj-ga-hub 1.13·(1) 복사본 2개 지움, kakeibo 1.23(v 없는 이름도 같은 앱)·1.14·원본 남김",
                tkn.get(0).containsAll(Arrays.asList("kakeibo-v1.22.apk", "kakeibo-v1.21.apk", "kakeibo-v1.20.apk", "aj-ga-hub-1.13.apk",
                        "jarvis-watch-1.29 (1).apk", "kakeibo-test2 (1).apk")) && tkn.get(0).size() == 6
                        && tkn.get(1).containsAll(Arrays.asList("kakeibo-1.23.apk", "aj-ga-hub-1.14.apk", "jarvis-watch-1.29.apk", "kakeibo-test2.apk")), tkn);
        check("사진 제외면 jpg·HEIC 복사본은 그대로, 아니면 지울 것에 들어감", !tkn.get(0).contains("1796724449578 (1).jpg") && !tkn.get(0).contains("IMG_0001 (1).HEIC")
                && tka.get(0).contains("1796724449578 (1).jpg") && tka.get(0).contains("IMG_0001 (1).HEIC"), tka);
        check("사진 파일: jpg·jpeg·png·heic·webp 맞고 apk·pdf 아님", CoachPolicy.photoFile("a.JPG") && CoachPolicy.photoFile("b.jpeg") && CoachPolicy.photoFile("c.heic")
                && CoachPolicy.photoFile("d.webp") && !CoachPolicy.photoFile("e.apk") && !CoachPolicy.photoFile("f.pdf"), "");
        String ew;
        try {
            new java.util.ArrayDeque<String>().add(null);
            ew = "";
        } catch (NullPointerException e) {
            ew = CoachPolicy.errWhere(e);
        }
        check("오류 위치 기록: 종류 + 이 앱 코드의 줄 (CoachTests.main:줄)", ew.startsWith("NullPointerException") && ew.contains("CoachTests.main:"), ew);
        check("오류 위치 기록: 없으면 빈 글", CoachPolicy.errWhere(null).isEmpty(), "");


        System.out.println("1.20 고르는 화면 시작 (찰스님 기록: 544개 훑고 7개 정한 뒤 '길게 누름 됨 · 체크 null · 고르는 화면 false')");
        boolean menuSafe = true;
        for (String w : CoachPolicy.SELECT_MENU) menuSafe &= !CoachPolicy.danger(w);
        for (String w : CoachPolicy.MORE_MENU) menuSafe &= !CoachPolicy.danger(w);
        check("⋮ → 편집 길의 단추는 위험 단추가 아님 (삭제·보내기 등은 이 길로 누르지 않음)", menuSafe, "");
        check("위험 단추는 여전히 위험: 삭제·휴지통으로 이동·보내기", CoachPolicy.danger("삭제") && CoachPolicy.danger("보내기"), "");
        check("'1개 선택됨'·'항목 선택'·'3 selected' 는 고르는 화면", CoachPolicy.selectTitle(Arrays.asList("1개 선택됨"))
                && CoachPolicy.selectTitle(Arrays.asList("항목 선택")) && CoachPolicy.selectTitle(Arrays.asList("3 selected"))
                && !CoachPolicy.selectTitle(Arrays.asList("다운로드", "kakeibo-v1.20.apk")), "");


        System.out.println("1.21 홈 화면 앱 폴더 정리 (찰스님: '앱정리 요청은 못하네 알아서 폴더 정리등', 기록 'bluegate v 앱폴더에 알아서 넣어줘')");
        CoachPolicy.FolderCmd fd1 = CoachPolicy.folderCommand("bluegate v 앱폴더에 알아서 넣어줘");
        check("'bluegate v 앱폴더에 알아서 넣어줘' → 앱 'bluegate v' · 폴더는 알아서", fd1 != null && !fd1.all && fd1.auto && "bluegate v".equals(fd1.app) && fd1.folder.isEmpty(),
                fd1 == null ? "null" : fd1.app + "|" + fd1.folder + "|" + fd1.auto);
        CoachPolicy.FolderCmd fd2 = CoachPolicy.folderCommand("BluegateV를 업무 폴더에 넣어줘");
        check("'BluegateV를 업무 폴더에 넣어줘' → 앱 BluegateV · 폴더 업무", fd2 != null && "BluegateV".equals(fd2.app) && "업무".equals(fd2.folder) && !fd2.auto,
                fd2 == null ? "null" : fd2.app + "|" + fd2.folder);
        CoachPolicy.FolderCmd fd3 = CoachPolicy.folderCommand("쿠팡 앱을 쇼핑 폴더로 옮겨 줘");
        check("'쿠팡 앱을 쇼핑 폴더로 옮겨 줘' → 쿠팡 · 쇼핑", fd3 != null && "쿠팡".equals(fd3.app) && "쇼핑".equals(fd3.folder), fd3 == null ? "null" : fd3.app + "|" + fd3.folder);
        CoachPolicy.FolderCmd fd4 = CoachPolicy.folderCommand("홈 화면 앱들 폴더별로 정리해줘"), fd5 = CoachPolicy.folderCommand("알아서 폴더 정리해줘"),
                fd6 = CoachPolicy.folderCommand("홈 화면 정리해 줘"), fd7 = CoachPolicy.folderCommand("앱 정리해줘");
        check("'홈 화면 앱들 폴더별로 정리'·'알아서 폴더 정리'·'홈 화면 정리'·'앱 정리' → 홈 화면 전체", fd4 != null && fd4.all && fd5 != null && fd5.all
                && fd6 != null && fd6.all && fd7 != null && fd7.all, "");
        check("파일·사진·삭제·안 쓰는 앱·보안 폴더는 앱 폴더 정리 아님", CoachPolicy.folderCommand("다운로드 폴더 정리해줘") == null
                && CoachPolicy.folderCommand("사진 폴더 정리해줘") == null && CoachPolicy.folderCommand("안 쓰는 앱 정리해줘") == null
                && CoachPolicy.folderCommand("내파일에서 중복파일 삭제") == null && CoachPolicy.folderCommand("보안 폴더에 넣어줘") == null
                && CoachPolicy.folderCommand("네이버 메일 열어줘") == null && CoachPolicy.folderCommand("폴더 만들어줘") == null, "");
        String[] sp1 = CoachPolicy.splitAppFolder("카카오뱅크 금융", Arrays.asList("업무", "금융", "Google"));
        check("'카카오뱅크 금융 폴더에' → 앱 카카오뱅크 · 폴더 금융 (있는 폴더 이름으로 나눔)", sp1 != null && "카카오뱅크".equals(sp1[0]) && "금융".equals(sp1[1]),
                sp1 == null ? "null" : sp1[0] + "|" + sp1[1]);
        check("'bluegate v' 는 나누지 않음 (폴더 이름으로 끝나지 않음)", CoachPolicy.splitAppFolder("bluegate v", Arrays.asList("업무", "금융")) == null, "");
        check("앱 이름 비교: 'bluegate v' = 'BluegateV', '카톡' = '카카오톡', '쿠팡' ⊂ '쿠팡이츠'", CoachPolicy.appScore("BluegateV", "bluegate v") == 3
                && CoachPolicy.appScore("카카오톡", "카톡") == 2 && CoachPolicy.appScore("쿠팡이츠", "쿠팡") == 1 && CoachPolicy.appScore("멜론", "쿠팡") == 0, "");
        java.util.Map<String, String> lrn = new java.util.HashMap<>();
        List<String> fnames = Arrays.asList("업무", "금융", "쇼핑", "Google");
        check("알아서: 카카오뱅크→금융, 쿠팡→쇼핑, Microsoft Teams→업무, Google 드라이브→Google", "금융".equals(CoachPolicy.pickFolder("카카오뱅크", fnames, null, lrn))
                && "쇼핑".equals(CoachPolicy.pickFolder("쿠팡", fnames, null, lrn)) && "업무".equals(CoachPolicy.pickFolder("Microsoft Teams", fnames, null, lrn))
                && "Google".equals(CoachPolicy.pickFolder("Google 드라이브", fnames, null, lrn)), "");
        check("알아서: 모르는 앱(BluegateV)은 고르지 않음 → 물어봄", CoachPolicy.pickFolder("BluegateV", fnames, null, lrn) == null, "");
        lrn.put(CoachPolicy.norm("BluegateV"), "업무");
        check("한 번 정해 주면 기억: BluegateV → 업무", "업무".equals(CoachPolicy.pickFolder("BluegateV", fnames, null, lrn)), "");
        List<String> unnamed = Arrays.asList("", "모음");
        List<List<String>> inside = Arrays.asList(Arrays.asList("멜론", "유튜브", "넷플릭스"), Arrays.asList("계산기"));
        check("이름 없는 폴더도 안의 앱으로 짐작: 티빙 → (멜론·유튜브·넷플릭스가 든 폴더)", "".equals(CoachPolicy.pickFolder("티빙", unnamed, inside, new java.util.HashMap<>())), "");
        check("폴더 이름 읽기: '폴더: 업무, 항목 5개'·('금융', '폴더')·'Folder: Work, 5 items', 앱은 null, 보안 폴더는 앱",
                "업무".equals(CoachPolicy.folderName("", "폴더: 업무, 항목 5개")) && "금융".equals(CoachPolicy.folderName("금융", "폴더"))
                        && "Work".equals(CoachPolicy.folderName("", "Folder: Work, 5 items")) && CoachPolicy.folderName("카카오톡", "카카오톡") == null
                        && CoachPolicy.folderName("보안 폴더", "보안 폴더") == null, "");
        check("아이콘 이름: '카카오톡, 새 알림 3개' → 카카오톡 · 쪽 표시·검색창은 아이콘 아님", "카카오톡".equals(CoachPolicy.iconLabel("", "카카오톡, 새 알림 3개"))
                && !CoachPolicy.homeLabel("페이지 2/3") && !CoachPolicy.homeLabel("검색") && CoachPolicy.homeLabel("BluegateV"), "");
        check("물어본 뒤 답: '업무' · '업무 폴더에 넣어' → 업무", "업무".equals(CoachPolicy.answerFolder("업무", fnames)) && "업무".equals(CoachPolicy.answerFolder("업무 폴더에 넣어", fnames))
                && CoachPolicy.answerFolder("날씨 알려줘", fnames) == null, "");
        String plan = CoachPolicy.folderPlanText(Arrays.asList(new String[]{"쿠팡", "쇼핑"}, new String[]{"카카오뱅크", "금융"}), Arrays.asList("BluegateV"));
        check("정리 확인 카드: 앱 → 폴더 목록 · 정하지 못한 앱 · 지우지 않음", plan.contains("쿠팡 → 쇼핑") && plan.contains("BluegateV") && plan.contains("지우지 않고"), plan);
        boolean fsafe = !CoachPolicy.danger("앱 추가") && !CoachPolicy.danger("완료") && !CoachPolicy.danger("추가");
        check("폴더 넣기에 누르는 단추(앱 추가·추가·완료)는 위험 단추가 아님", fsafe, "");
        String rh = CoachPolicy.repeatHint("네이버에서 내 메일 접속해 줘", "click '네이버 메일 홈페이지'", 2);
        check("같은 동작 되풀이 → 다른 방법 부탁 (open_app 등)", rh.startsWith("네이버에서 내 메일 접속해 줘") && rh.contains("open_app") && rh.contains("네이버 메일 홈페이지"), rh);


        System.out.println("1.22 폴더 정리 빠르게·똑똑하게 (찰스님 캡처: 폴더 14개를 하나씩 여는 중 — '화면을 스캔을 못해서 단번에 못 찾나')");
        List<String> cfold = Arrays.asList("Fashion", "Food", "Social", "Tools", "Shopping", "Travel", "Media", "Life", "Finance", "Home", "Public", "Work", "비즈니스");
        java.util.Map<String, String> nol = new java.util.HashMap<>();
        check("찰스님 영어 폴더 이름: 무신사→Fashion, 배달의민족→Food, 인스타그램→Social, 쿠팡→Shopping, 카카오T→Travel, 넷플릭스→Media",
                "Fashion".equals(CoachPolicy.pickFolder("무신사", cfold, null, nol)) && "Food".equals(CoachPolicy.pickFolder("배달의민족", cfold, null, nol))
                        && "Social".equals(CoachPolicy.pickFolder("Instagram", cfold, null, nol)) && "Shopping".equals(CoachPolicy.pickFolder("쿠팡", cfold, null, nol))
                        && "Travel".equals(CoachPolicy.pickFolder("카카오 T", cfold, null, nol)) && "Media".equals(CoachPolicy.pickFolder("넷플릭스", cfold, null, nol)), "");
        check("정부24→Public, 스마트싱스→Home, 카카오뱅크→Finance, Slack→Work, 계산기→Tools, 당근→Life 아닌 Shopping(쇼핑 먼저)",
                "Public".equals(CoachPolicy.pickFolder("정부24", cfold, null, nol)) && "Home".equals(CoachPolicy.pickFolder("SmartThings", cfold, null, nol))
                        && "Finance".equals(CoachPolicy.pickFolder("카카오뱅크", cfold, null, nol)) && "Work".equals(CoachPolicy.pickFolder("Slack", cfold, null, nol))
                        && "Tools".equals(CoachPolicy.pickFolder("계산기", cfold, null, nol)) && "Shopping".equals(CoachPolicy.pickFolder("당근", cfold, null, nol)), "");
        check("무신사는 Fashion 이 없으면 Shopping 으로 (분류 여러 개)", "Shopping".equals(CoachPolicy.pickFolder("무신사", Arrays.asList("Shopping", "Work"), null, nol)), "");
        List<String> biz = Arrays.asList("ChatGPT", "Claude", "Copilot", "NAVER", "Edge", "AJ GA HUB", "원격 데스크톱", "블로그발행", "AJ그룹웨어", "Antigravity", "Orca");
        check("이름이 맞는 폴더가 없으면 같은 분류 앱이 가장 많이 든 폴더: Gemini → 비즈니스(ChatGPT·Claude·Copilot)",
                "비즈니스".equals(CoachPolicy.pickFolder("Gemini", Arrays.asList("Fashion", "비즈니스"), Arrays.asList(Arrays.asList("무신사"), biz), nol)), "");
        check("안드로이드 앱 분류·패키지 단서: 분류 0(게임)→게임 · com.xx.bank→금융 · 모르면 없음",
                CoachPolicy.pkgKinds("", 0).contains(CoachPolicy.kindIndex("게임")) && CoachPolicy.pkgKinds("com.example.mybank", -1).contains(CoachPolicy.kindIndex("금융"))
                        && CoachPolicy.pkgKinds("com.example.bluegatev", -1).isEmpty(), "");
        check("단서로 고르기: BluegateV + 생산성(7) → Work", "Work".equals(CoachPolicy.pickFolder("BluegateV", cfold, null, nol, CoachPolicy.pkgKinds("com.x.y", 7))), "");
        check("이미 폴더 안: BluegateV 가 Home 안에 있으면 그 폴더 번호", CoachPolicy.folderHolding("bluegate v",
                Arrays.asList(Arrays.asList("SmartThings"), Arrays.asList("BluegateV", "아파트너"))) == 1
                && CoachPolicy.folderHolding("쿠팡", Arrays.asList(Arrays.asList("쿠팡이츠"))) == -1, "");
        CoachPolicy.FolderCmd fr = CoachPolicy.folderCommand("폴더 다시 살펴보고 BluegateV 업무 폴더에 넣어줘");
        check("'폴더 다시 살펴보고 …' → 기억 말고 새로 읽기", fr != null && fr.fresh && !CoachPolicy.folderCommand("BluegateV 업무 폴더에 넣어줘").fresh,
                fr == null ? "null" : fr.app + "|" + fr.folder + "|" + fr.fresh);


        System.out.println("1.23 카톡 화면 읽기 허용 · 중요 카톡 미리보기 (찰스님 \"카톡 화면 읽기는 허용, 카톡 오면 중요한 것 미리보기로\")");
        CoachPolicy.chatRead = false;
        check("기본: 카톡은 평소 보기에서 막힘", CoachPolicy.blockedForWatch("com.kakao.talk", "카카오톡"), "");
        CoachPolicy.chatRead = true;
        check("허용하면 카톡은 보기·시키기에서 안 막힘", !CoachPolicy.blockedForWatch("com.kakao.talk", "카카오톡")
                && !CoachPolicy.blockedForControl("com.kakao.talk", "카카오톡", ""), "");
        check("1.39 텔레그램·문자도 같이, 금융 앱과 다른 대화 앱은 그대로 막힘", !CoachPolicy.blockedForWatch("org.telegram.messenger", "Telegram")
                && !CoachPolicy.blockedForWatch("com.samsung.android.messaging", "메시지") && !CoachPolicy.blockedForControl("org.telegram.messenger", "Telegram", "") && CoachPolicy.blockedForWatch("com.kbstar.kbbank", "KB스타뱅킹")
                && CoachPolicy.blockedForControl("com.kbstar.kbbank", "KB스타뱅킹", "") && CoachPolicy.blockedForWatch("jp.naver.line.android", "LINE") && CoachPolicy.blockedForWatch("com.whatsapp", "WhatsApp"), "");
        check("문자의 인증번호는 가려서 보냄, 다른 숫자는 그대로", CoachPolicy.clean("[Web발신] [네이버] 인증번호 [482913]를 입력해 주세요", false).equals("[Web발신] [네이버] 인증번호 [[숫자]]를 입력해 주세요")
                && CoachPolicy.clean("Google 인증 코드: G-123456", false).equals("Google 인증 코드: G-[숫자]") && CoachPolicy.clean("OTP 1234", false).equals("OTP [숫자]") && CoachPolicy.clean("확인 번호는 문의 02-449-6628", false).contains("02-449-6628") && !CoachPolicy.clean("Your verification code is 123 456", false).contains("456") && CoachPolicy.clean("송도갈비 12월 24일 13:00 4명 35,000원", false).equals("송도갈비 12월 24일 13:00 4명 35,000원")
                && CoachPolicy.clean("인증번호 6자리 입력 02:59", false).equals("인증번호 6자리 입력 02:59"), CoachPolicy.clean("Google 인증 코드: G-123456", false) + " / " + CoachPolicy.clean("인증번호 6자리 입력 02:59", false));
        CoachPolicy.chatRead = false;
        java.util.List<String> nv = new java.util.ArrayList<>(), nm = new java.util.ArrayList<>();
        CoachPolicy.KakaoNote kn = CoachPolicy.judgeKakao("홍길동", "", "내일 3시 회의 자료 확인 부탁해요", false, nv, nm);
        check("1:1 '내일 3시 회의 자료 확인 부탁해요' → 중요 (일정·부탁·업무)", kn != null && kn.important && kn.why.contains("일정") && kn.why.contains("부탁"), kn == null ? "null" : kn.score + " " + kn.why);
        kn = CoachPolicy.judgeKakao("홍길동", "", "진짜?", false, nv, nm);
        check("1:1 '진짜?' → 안 중요 (짧은 질문)", kn != null && !kn.important, kn == null ? "null" : kn.score + " " + kn.why);
        kn = CoachPolicy.judgeKakao("친구", "", "ㅋㅋㅋㅋ", false, nv, nm);
        check("'ㅋㅋㅋㅋ' → 안 중요", kn != null && !kn.important, kn == null ? "null" : kn.score + "");
        kn = CoachPolicy.judgeKakao("엄마", "", "아빠 병원 가셨어", false, nv, nm);
        check("'아빠 병원 가셨어' → 중요 (응급)", kn != null && kn.important && kn.why.contains("응급"), kn == null ? "null" : kn.score + " " + kn.why);
        kn = CoachPolicy.judgeKakao("김대리", "총무팀", "오늘 점심 뭐 먹지", true, nv, nm);
        check("단톡 '오늘 점심 뭐 먹지' → 안 중요", kn != null && !kn.important, kn == null ? "null" : kn.score + " " + kn.why);
        kn = CoachPolicy.judgeKakao("김대리", "총무팀", "@찰스 결재 올렸습니다 확인 부탁드려요", true, nv, nm);
        check("단톡 '@… 결재 올렸습니다 확인 부탁드려요' → 중요", kn != null && kn.important, kn == null ? "null" : kn.score + " " + kn.why);
        kn = CoachPolicy.judgeKakao("쇼핑몰", "", "(광고) 오늘만 50% 할인! 내일 마감", false, nv, nm);
        check("'(광고) … 오늘만 … 마감' → 안 중요", kn != null && !kn.important, kn == null ? "null" : kn.score + " " + kn.why);
        check("미리보기 꺼진 알림('새로운 메시지가 있습니다')·빈 글 → 판단 안 함(null)",
                CoachPolicy.judgeKakao("카카오톡", "", "새로운 메시지가 있습니다.", false, nv, nm) == null && CoachPolicy.judgeKakao("a", "", " ", false, nv, nm) == null, "");
        nv.add("와이프");
        kn = CoachPolicy.judgeKakao("와이프", "", "ㅇㅋ", false, nv, nm);
        check("⭐ 늘 알림에 넣은 사람은 'ㅇㅋ'도 중요", kn != null && kn.important, kn == null ? "null" : kn.score + " " + kn.why);
        nm.add("총무팀");
        kn = CoachPolicy.judgeKakao("김대리", "총무팀", "긴급! 내일 9시 회의 자료 부탁", true, nv, nm);
        check("🔕 알림 끈 방은 급한 말이어도 안 띄움", kn != null && !kn.important, kn == null ? "null" : kn.score + " " + kn.why);


        System.out.println("1.24 중요 카톡 판단 다듬기 (광고 머리말·농담·'사고 싶다')");
        java.util.List<String> e0 = new java.util.ArrayList<>();
        kn = CoachPolicy.judgeKakao("쇼핑몰", "", "(동영상 광고)오늘만 신제품 50% 할인, 내일 마감", false, e0, e0);
        check("'(동영상 광고)…'도 광고", kn != null && !kn.important && kn.why.contains("광고"), kn == null ? "null" : kn.score + " " + kn.why);
        kn = CoachPolicy.judgeKakao("홍길동", "", "ㅋㅋㅋ 그거 나도 가능할까 ㅋㅋ", false, e0, e0);
        check("농담 섞인 말은 안 중요", kn != null && !kn.important, kn == null ? "null" : kn.score + " " + kn.why);
        kn = CoachPolicy.judgeKakao("홍길동", "", "나 이거 사고 싶다", false, e0, e0);
        check("'사고 싶다'는 사고(응급)가 아님", kn != null && !kn.important && !kn.why.contains("응급"), kn == null ? "null" : kn.score + " " + kn.why);
        kn = CoachPolicy.judgeKakao("홍길동", "", "오는 길에 접촉 사고 났어", false, e0, e0);
        check("'사고 났어'는 응급", kn != null && kn.important && kn.why.contains("응급"), kn == null ? "null" : kn.score + " " + kn.why);
        kn = CoachPolicy.judgeKakao("홍길동", "", "ㅋㅋ 아니 진짜 급해 전화 좀 줘", false, e0, e0);
        check("ㅋㅋ가 있어도 급한 말은 중요", kn != null && kn.important, kn == null ? "null" : kn.score + " " + kn.why);


        System.out.println("1.25 누른 뒤 화면이 그대로인지·부를 수 있는 길");
        check("/api/urlapp/ask 부를 수 있음 (1.13~1.24 는 막혔음)", CoachPc.apiAllowed("POST", "/api/urlapp/ask"), "");
        check("작업 보기·답 길", CoachPc.apiAllowed("GET", "/api/jobs/active") && CoachPc.apiAllowed("GET", "/api/job/0123456789ab?after=3&wait=20")
                && CoachPc.apiAllowed("POST", "/api/agent/answer") && CoachPc.apiAllowed("POST", "/api/job/0123456789ab/stop") && CoachPc.apiAllowed("POST", "/api/mobile_coach/plan"), "");
        check("손동작 화면은 보기만", CoachPc.apiAllowed("GET", CoachPoint.PATH) && !CoachPc.apiAllowed("POST", CoachPoint.PATH) && !CoachPc.apiAllowed("GET", "/hand/x"), "");
        check("다른 길은 못 부름", !CoachPc.apiAllowed("POST", "/api/reels/publish") && !CoachPc.apiAllowed("GET", "/api/memos") && !CoachPc.apiAllowed("POST", "/api/mobile_coach/../agent/run")
                && !CoachPc.apiAllowed("GET", "/api/agent/run") && !CoachPc.apiAllowed("POST", "/api/activity/act"), "");
        org.json.JSONArray sa = new org.json.JSONArray(), sb = new org.json.JSONArray(), sc = new org.json.JSONArray();
        for (int i = 0; i < 20; i++) {
            org.json.JSONObject nd = CoachPolicy.node("n" + i, "항목 " + (char) ('가' + i), "", "TextView", true, false, false, 0, i * 50, 500, i * 50 + 40);
            sa.put(nd);
            sb.put(nd);
            if (i < 8) sc.put(nd);
        }
        sa.put(CoachPolicy.node("t", "2분 24초 작업 중", "", "TextView", false, false, false, 0, 0, 9, 9));
        sb.put(CoachPolicy.node("t", "3분 1초 작업 중", "", "TextView", false, false, false, 0, 0, 9, 9));
        for (int i = 0; i < 12; i++) sc.put(CoachPolicy.node("d" + i, "실패 원인 " + (char) ('나' + i), "", "TextView", false, false, false, 0, 0, 9, 9));
        check("시간 글자만 바뀐 화면은 그대로", CoachPc.sameScreen(CoachPc.words(sa), CoachPc.words(sb)), CoachPc.alike(CoachPc.words(sa), CoachPc.words(sb)) + "");
        check("오른쪽 내용이 바뀌면 바뀐 화면", !CoachPc.sameScreen(CoachPc.words(sa), CoachPc.words(sc)), CoachPc.alike(CoachPc.words(sa), CoachPc.words(sc)) + "");
        check("누를 칸이 화면만큼 크면 손가락으로 / 보통 줄은 아님", CoachPc.tooWide(60, 1400, 2000) && !CoachPc.tooWide(60, 200, 2000) && !CoachPc.tooWide(900, 1400, 2000), "");

        System.out.println("1.25 PC 자비스에게 맡길 말인지");
        String[][] pt = {
                {"12월 28일 저녁 7시 강남에서 너가 식당 추천해서 6명 예약 가능한 데 찾아서 예약해 줘", "reserve"},
                {"내일 7시 홍대 근처 고기집 4명 예약해줘", "reserve"}, {"캐치테이블로 토요일 6시 2명 예약해 줘", "reserve"},
                {"식당 예약해 줘", "reserve"}, {"식당 예약 취소해 줘", "cancel"}, {"캐치테이블 예약 취소해줘", "cancel"}, {"예약 취소해 줘", "cancel"},
                {"예약 뭐 있어?", "list"}, {"식당 예약 내역 보여 줘", "list"},
                {"병원 예약해 줘", null}, {"기차 예약 취소해 줘", null}, {"엄마한테 식당 예약했다고 카톡 보내 줘", null}, {"예약 문자 보내 줘", null},
                {"캐치테이블 열어 줘", null}, {"네이버 예약 앱 열어 줘", null}, {"카톡 열어 줘", null}, {"내 사진첩에서 중복된 사진 지워 줘", null},
                {"홈 화면 앱 정리해 줘", null}, {"쿠팡에서 휴지 검색해 줘", null}, {"유튜브에서 뉴스 틀어 줘", null}, {"이 화면 요약해 줘", null}, {"내일 일정 추가해 줘", null},
                {"내일 날씨 어때?", "ask"}, {"자비스한테 이번 달 일정 물어봐 줘", "ask"}, {"공기청정기 최저가 알아봐 줘", "ask"}, {"안 읽은 메시지 다 읽음 처리해 줘", null}, {"볼륨 줄여 줘", null},
        };
        for (String[] p0 : pt) check("'" + p0[0] + "' → " + p0[1], java.util.Objects.equals(CoachPc.pcTask(p0[0]), p0[1]), "" + CoachPc.pcTask(p0[0]));
        check("이어서 하는 말", CoachPc.follow("7시 30분으로 해 줘", "reserve") && CoachPc.follow("2번", "reserve") && CoachPc.follow("응", "ask") && CoachPc.follow("다른 데", "reserve"), "");
        check("다른 부탁은 이어서가 아님", !CoachPc.follow("카톡 열어 줘", "reserve") && !CoachPc.follow("사진 정리해 줘", "reserve") && !CoachPc.follow("유튜브 켜 줘", "ask") && !CoachPc.follow("휴지 주문 화면 눌러 줘", "ask"), "");
        check("응/아니", CoachPc.yes("응") && CoachPc.yes("네 그대로 해줘") && CoachPc.yes("좋아요") && !CoachPc.yes("응급실 알려 줘") && !CoachPc.yes("네이버로 해 줘") && CoachPc.no("아니") && CoachPc.no("취소해 줘") && !CoachPc.no("아니 8시로"), "");
        java.util.regex.Pattern srvYes = java.util.regex.Pattern.compile("^(?:응+|어+|네+|예+|넵|그래(?:요)?|좋아(?:요)?|오케이|ok|okay|ㅇㅇ|웅|알았어(?:요)?|알겠어(?:요)?|해(?:줘|주세요)?|진행(?:해(?:줘|주세요)?)?|부탁(?:해|해요)?|맞아(?:요)?)[\\s,.!~요]*$");
        check("확인 카드가 살아 있을 때만 '응' 그대로", CoachPc.send("reserve", "응", true, true).equals("응") && !srvYes.matcher(CoachPc.send("reserve", "응", true, false)).matches()
                && !srvYes.matcher(CoachPc.send("ask", "좋아", true, false)).matches() && CoachPc.send("ask", "응", true, false).length() > 28, CoachPc.send("ask", "응", true, false));
        org.json.JSONObject rb = new org.json.JSONObject().put("text", "좋은 곳이에요. ▶ '응'이라고 하시면 「한우명가 강남점」 12월 28일(월) 19:00 6명 룸 예약을 진행할게요.");
        check("PC 답의 확인 기다림 읽기", CoachPc.pendingLabel(rb).equals("「한우명가 강남점」 12월 28일(월) 19:00 6명 룸 예약"), CoachPc.pendingLabel(rb));
        check("확인 줄 뺀 글", CoachPc.withoutPending(rb.optString("text")).equals("좋은 곳이에요."), CoachPc.withoutPending(rb.optString("text")));
        check("확인이 없는 답", CoachPc.pendingLabel(new org.json.JSONObject().put("text", "몇 시가 좋으세요?")).isEmpty(), "");
        org.json.JSONObject act = new org.json.JSONObject("{\"running\":[{\"id\":\"aaaaaaaaaaaa\",\"kind\":\"agent\",\"conv_id\":\"c1\"},{\"id\":\"bbbbbbbbbbbb\",\"kind\":\"agent\",\"conv_id\":\"c2\"},{\"id\":\"cccccccccccc\",\"kind\":\"chat\",\"conv_id\":\"c3\"}]}");
        java.util.Set<String> bf = new java.util.HashSet<>(java.util.Collections.singleton("aaaaaaaaaaaa"));
        check("새로 시작된 PC 작업만", CoachPc.newJob(act, bf, "").equals("bbbbbbbbbbbb") && CoachPc.newJob(act, bf, "c1").isEmpty() && CoachPc.chatJob(act, "c3").equals("cccccccccccc") && CoachPc.chatJob(act, "c2").isEmpty(), "");
        CoachPc.Ask qa = CoachPc.ask(new org.json.JSONObject("{\"type\":\"question\",\"id\":\"ab12cd34\",\"text\":\"7시는 마감이에요. 8시는 어때요?\",\"options\":[\"8시로\",\"다른 곳\"]}"));
        CoachPc.Ask qp = CoachPc.ask(new org.json.JSONObject("{\"type\":\"approval\",\"id\":\"ab12cd35\",\"summary\":\"클릭: 예약하기\",\"danger\":true,\"reason\":\"예약 확정\"}"));
        check("PC 물음·허용 카드", qa != null && !qa.approval && qa.options.size() == 2 && qp != null && qp.approval && qp.danger && qp.text.contains("예약 확정") && CoachPc.ask(new org.json.JSONObject("{\"type\":\"step\",\"id\":\"x\"}")) == null, "");

        System.out.println("1.25 폰에서 식당 예약 — 말 읽기");
        java.time.LocalDate td = java.time.LocalDate.of(2026, 12, 22); // 화요일
        CoachBook.Req b1 = CoachBook.parse("12월 28일 저녁 7시 강남에서 너가 식당 추천해서 6명 예약 가능한 데 찾아서 예약해 줘", null, td);
        check("날짜·시간·인원·지역", b1.date.equals("2026-12-28") && b1.time.equals("19:00") && b1.people == 6 && b1.area.equals("강남") && b1.place.isEmpty() && CoachBook.missing(b1).isEmpty(), b1.date + " " + b1.time + " " + b1.people + " [" + b1.area + "] [" + b1.place + "]");
        check("읽어 주는 글", CoachBook.when(b1).equals("12월 28일(월) 오후 7시 6명"), CoachBook.when(b1));
        CoachBook.Req b2 = CoachBook.parse("내일 7시 반 강남역 근처 고기집 룸으로 네 명 예약해줘", null, td);
        check("내일·반·역·음식·룸·네 명", b2.date.equals("2026-12-23") && b2.time.equals("19:30") && b2.people == 4 && b2.area.equals("강남역") && b2.food.equals("고기집") && b2.room && b2.place.isEmpty(), b2.date + " " + b2.time + " " + b2.people + " [" + b2.area + "] " + b2.food + " [" + b2.place + "]");
        CoachBook.Req b3 = CoachBook.parse("몽탄 28일 저녁 6시 4명 예약해 줘", null, td);
        check("가게 이름을 말함", b3.place.equals("몽탄") && b3.date.equals("2026-12-28") && b3.time.equals("18:00") && CoachBook.missing(b3).isEmpty(), "[" + b3.place + "] [" + b3.area + "] " + b3.date);
        CoachBook.Req b4 = CoachBook.parse("식당 예약해 줘", null, td);
        check("모르는 것은 묻는다 (지어내지 않음)", CoachBook.missing(b4).equals("날짜·시간·인원·지역(또는 가게 이름)"), CoachBook.missing(b4));
        CoachBook.parse("토요일 저녁 7시 6명", b4, td);
        check("이어서 채움", b4.date.equals("2026-12-26") && b4.time.equals("19:00") && b4.people == 6 && CoachBook.missing(b4).startsWith("지역"), b4.date + " " + CoachBook.missing(b4));
        CoachBook.parse("성수", b4, td);
        check("지역만 말한 답", b4.area.equals("성수") && CoachBook.missing(b4).isEmpty(), "[" + b4.area + "]");
        b4.places.add("가나다식당");
        CoachBook.parse("8시로 해 줘", b4, td);
        check("시간만 바꾸면 후보는 그대로", b4.time.equals("20:00") && b4.places.size() == 1 && b4.area.equals("성수"), b4.time + " " + b4.places + " " + b4.area);
        CoachBook.parse("홍대로 바꿔 줘", b4, td);
        check("지역을 바꾸면 후보도 새로", b4.area.equals("홍대") && b4.places.isEmpty() && b4.time.equals("20:00"), "[" + b4.area + "] " + b4.places);
        CoachBook.Req b5 = CoachBook.parse("다음 주 금요일 12시 홍대 식당 5명 예약", null, td);
        check("다음 주 금요일·12시", b5.date.equals("2027-01-01") && b5.time.equals("12:00") && b5.area.equals("홍대"), b5.date + " " + b5.time + " [" + b5.area + "]");
        check("오전·점심·24시 표기", CoachBook.time("오전 11시").equals("11:00") && CoachBook.time("점심 1시").equals("13:00") && CoachBook.time("19:30").equals("19:30") && CoachBook.time("밤 9시 15분").equals("21:15") && CoachBook.time("내일").isEmpty(), "");
        check("말한 앱", CoachBook.parse("캐치테이블로 28일 7시 2명 강남역 예약해 줘", null, td).app.equals("catch") && CoachBook.parse("네이버나 캐치테이블 같은 걸로 28일 7시 2명 강남역 식당 예약해 줘", null, td).app.isEmpty(), "");

        System.out.println("1.25 폰에서 식당 예약 — 후보·안전선");
        java.util.regex.Pattern cue = java.util.regex.Pattern.compile("예약(?:해|하고|하자|해\\s*줘|해\\s*주세요|까지|\\s*좀|\\s*잡아|\\s*부탁|\\s*가능)|(?:자리|룸|테이블|방)\\s*(?:잡아|예약|있는지|되는지)|예약\\s*(?:할\\s*수|되는\\s*곳)");
        check("후보 부탁 글이 PC 쪽 예약(PC 크롬)을 켜지 않음", !cue.matcher(CoachBook.askPlaces(b1)).find() && !cue.matcher(CoachBook.askPlaces(b2)).find(), CoachBook.askPlaces(b2));
        check("후보 이름 읽기", CoachBook.placesIn("첫째는 「한우명가 강남점」 룸이 있어요. 둘째는 「고기백화점」, 셋째 「한우명가 강남점」, 「대포집」, 「넷째집」").equals(java.util.Arrays.asList("한우명가 강남점", "고기백화점", "대포집")), "");
        b1.now = "한우명가";
        b1.appLabel = "캐치테이블";
        check("앱에 시킬 말", CoachBook.goal(b1).equals("캐치테이블 앱에서 강남 '한우명가' 식당을 찾아 12월 28일(월) 오후 7시 6명으로 예약 신청해 줘"), CoachBook.goal(b1));
        boolean ruleOk = true;
        for (String x : CoachBook.rules(b1)) ruleOk &= x.length() <= 200;
        check("규칙 한 줄 200자 안", ruleOk, "");
        String store = "한우명가 | 영업 중 | 11:30 - 22:00 | 방문자 리뷰 1,203 | 메뉴 | 예약 | 전화", slot = "12월 28일 | 6명 | 오후 6:00 | 오후 6:30 | 오후 7:00 | 예약하기", form = "예약자 정보 | 12.28(월) 오후 7:00 | 6명 | 약관 동의";
        check("가게 화면의 '예약'은 여는 것", !CoachBook.finalPress(b1, "예약", store) && !CoachBook.finalPress(b1, "예약하기", store), "");
        check("시간표·예약자 화면의 '예약하기'는 확인", CoachBook.finalPress(b1, "예약하기", slot) && CoachBook.finalPress(b1, "예약하기", form), "");
        check("'동의하고 예약 신청하기'는 늘 확인", CoachBook.finalPress(b1, "동의하고 예약 신청하기", "") && CoachBook.finalPress(b1, "예약 확정하기", store) && CoachBook.finalPress(b1, "확인", "이대로 예약하시겠습니까?"), "");
        check("날짜·시간 고르기는 확인 없이", !CoachBook.finalPress(b1, "28", slot) && !CoachBook.finalPress(b1, "오후 7:00", slot) && !CoachBook.finalPress(b1, "6명", slot) && !CoachBook.finalPress(b1, "검색", store), "");
        check("예약 중에 '예약 취소'를 누르려 하면 확인", CoachBook.finalPress(b1, "예약 취소", ""), "");
        check("결제 단추", CoachBook.pay("30,000원 결제하기") && CoachBook.pay("예약금 결제") && CoachBook.pay("네이버페이로 결제") && !CoachBook.pay("예약 신청하기") && !CoachBook.pay("오후 7:00"), "");
        CoachBook.Req bkc = new CoachBook.Req();
        bkc.cancel = true;
        bkc.appLabel = "네이버 지도";
        check("취소: '예약 취소'·'취소하기'·확인 창", CoachBook.finalPress(bkc, "예약 취소", "") && CoachBook.finalPress(bkc, "취소하기", "") && CoachBook.finalPress(bkc, "확인", "정말 취소하시겠습니까?") && !CoachBook.finalPress(bkc, "예약 내역", "") && !CoachBook.finalPress(bkc, "확인", "공지"), "");
        check("화면 확인 줄", CoachBook.seen(b1, form).equals("날짜 ✅ · 시간 ✅ · 인원 ✅ · 가게 ❓") && CoachBook.seen(b1, "12월 28일 오후 7:30 4명").equals("날짜 ✅ · 시간 ❓ · 인원 ❓ · 가게 ❓") && CoachBook.seen(b1, "한우명가 강남점 | 6명").endsWith("인원 ✅ · 가게 ✅") && CoachBook.seen(b1, "1월 28일 19:00 16명").equals("날짜 ❓ · 시간 ✅ · 인원 ❓ · 가게 ❓"), CoachBook.seen(b1, "12월 28일 오후 7:30 4명") + " / " + CoachBook.seen(b1, "1월 28일 19:00 16명"));
        check("취소 확인 글에 수수료", CoachBook.confirmText(bkc, "예약 취소", "가게 | 방문 1일 전 취소 수수료 50% | 확인").contains("취소 수수료 50%"), CoachBook.confirmText(bkc, "예약 취소", "가게 | 방문 1일 전 취소 수수료 50% | 확인"));
        check("완료 화면", CoachBook.doneScreen(b1, "예약이 완료되었습니다") && CoachBook.doneScreen(b1, "예약 신청 완료") && CoachBook.doneScreen(b1, "예약 확정 | 12.28") && !CoachBook.doneScreen(b1, "예약 확정 시 알림을 보내 드려요") && !CoachBook.doneScreen(b1, "예약 완료 후 변경 불가") && !CoachBook.doneScreen(b1, store), "");
        bkc.before = "취소 완료 | 11.02 다른 가게 | 예약 취소";
        check("예약 내역의 옛 '취소 완료'는 세지 않음", !CoachBook.doneScreen(bkc, "취소 완료 | 11.02 다른 가게") && CoachBook.doneScreen(bkc, "취소 완료 | 11.02 다른 가게 | 예약이 취소되었습니다"), "");
        check("눌렀으면 다른 가게로 안 넘어감 (두 번 예약 막기)", CoachBook.outcome("여러 번 해 봤지만", 2, false).equals(CoachBook.UNSURE) && CoachBook.outcome("❓ 예약불가: 마감", 2, false).equals(CoachBook.UNSURE)
                && CoachBook.outcome("화면을 읽지 못해 멈췄어요.", 1, false).equals(CoachBook.UNSURE) && CoachBook.outcome("✅ 다 했어요", 0, false).equals(CoachBook.UNSURE), "");
        check("안 되면 다음 후보로", CoachBook.outcome("❓ 예약불가: 7시 마감, 6시 30분 가능", 0, false).equals(CoachBook.NEXT) && CoachBook.outcome("❓ 예약불가: 마감", 1, false).equals(CoachBook.NEXT) && CoachBook.outcome("누를 버튼('예약')을 찾지 못했어요.", 0, false).equals(CoachBook.NEXT), "");
        check("완료·거절·결제·로그인·멈춤", CoachBook.outcome("✅ 예약했어요", 2, true).equals(CoachBook.OK) && CoachBook.outcome(CoachBook.NO_END, 1, false).equals(CoachBook.DECLINED) && CoachBook.outcome(CoachBook.PAY_END, 2, false).equals(CoachBook.PAYMENT)
                && CoachBook.outcome("❓ 로그인 필요", 0, false).equals(CoachBook.LOGIN) && CoachBook.outcome("■ 멈췄어요.", 0, false).equals(CoachBook.STOP), "");
        check("까닭만 짧게", CoachBook.reason("❓ 예약불가: 7시 마감, 6시 30분 가능").equals("7시 마감, 6시 30분 가능"), CoachBook.reason("❓ 예약불가: 7시 마감, 6시 30분 가능"));
        check("네이버·지도·캐치테이블은 막는 앱이 아님", !CoachPolicy.sensitive(CoachBook.NAVER_MAP, "네이버 지도") && !CoachPolicy.sensitive(CoachBook.NAVER, "네이버") && !CoachPolicy.sensitive("co.example.catchtable", "캐치테이블"), "");
        java.util.List<CoachPc.Booking> bkl = new java.util.ArrayList<>();
        CoachPc.Booking bk = new CoachPc.Booking();
        bk.label = "「한우명가 강남점」 12월 28일(월) 오후 7시 6명 (캐치테이블)";
        bk.result = "예약 완료";
        bkl.add(bk);
        check("취소할 예약 찾기", CoachPc.match("한우명가 예약 취소해 줘", bkl) == bk && CoachPc.match("예약 취소해 줘", bkl) == bk, "");
        CoachPc.Booking bk2 = new CoachPc.Booking();
        bk2.label = "「고기백화점」 1월 3일 2명";
        bkl.add(bk2);
        check("여러 개인데 말 안 하면 모름 → 묻는다", CoachPc.match("예약 취소해 줘", bkl) == null && CoachPc.match("고기백화점 예약 취소", bkl) == bk2, "");
        check("기록 저장·읽기", CoachPc.fromJson(CoachPc.toJson(bkl).toString()).size() == 2 && CoachPc.listText(bkl).contains("고기백화점") && CoachPc.fromJson("깨짐").isEmpty(), "");


        System.out.println("1.26 말한 가게 이름을 잃지 않기 (찰스님 '문정동 송도갈비 … 추천해 달라고도 안 했는데')");
        String[][] nameCases = { // 말(이어서 한 말은 / 로), 가게, 지역, 음식
                {"문정동 송도갈비 내일 6명 예약해달라", "송도갈비", "문정동", "갈비"}, {"송도갈비 문정동 내일 7시 6명 예약해 줘", "송도갈비", "문정동", "갈비"},
                {"송도갈비 문정점 내일 7시 6명 예약", "송도갈비 문정점", "", "갈비"}, {"내일 7시 문정동에 있는 송도갈비 6명 예약해줘", "송도갈비", "문정동", "갈비"},
                {"내일 7시 6명 문정동 송도갈비로 예약해줘", "송도갈비", "문정동", "갈비"}, {"문정동 송도 갈비 내일 7시 6명 예약해줘", "송도 갈비", "문정동", "갈비"},
                {"문정동송도갈비 내일 7시 6명 예약", "송도갈비", "문정동", "갈비"}, {"송도갈비에서 내일 7시 6명 예약해줘", "송도갈비", "", "갈비"},
                {"내일 7시 6명 송도갈비 찾아서 예약해줘", "송도갈비", "", "갈비"}, {"추천 말고 문정동 송도갈비 내일 7시 6명 예약해줘", "송도갈비", "문정동", "갈비"},
                {"성수 소문난감자탕 토요일 6시 3명 예약", "소문난감자탕", "성수", "감자탕"}, {"강남역 스시효 내일 12시 2명 예약해줘", "스시효", "강남역", "스시"},
                {"명동교자 내일 12시 2명 예약해줘", "명동교자", "", ""}, {"을지로 골목식당 내일 7시 2명 예약해줘", "골목식당", "을지로", ""},
                {"홍대 할머니집 내일 7시 2명 예약해줘", "할머니집", "홍대", ""}, {"시골마을 내일 7시 4명 예약해줘", "시골마을", "", ""},
                {"달밤포차 내일 밤 9시 2명 예약해줘", "달밤포차", "", ""}, {"한우명가 강남점 내일 7시 4명 룸으로 예약해줘", "한우명가 강남점", "", "한우"},
                // 이름을 말하지 않은 것은 가게로 지어내지 않는다
                {"문정동 갈비 내일 7시 6명 예약해줘", "", "문정동", "갈비"}, {"강남 고기집 내일 7시 4명 예약해줘", "", "강남", "고기집"}, {"문정동 감자탕 내일 7시 6명 예약해줘", "", "문정동", "감자탕"},
                {"내일 7시 문정동에서 갈비 먹게 6명 예약해줘", "", "문정동", "갈비"}, {"친구들이랑 내일 7시 홍대에서 4명 먹게 예약해줘", "", "홍대", ""},
                {"문정동 맛있는 갈비집 추천해서 내일 7시 6명 예약해줘", "", "문정동", "갈비집"}, {"다산 식당 추천해서 내일 7시 6명 예약해줘", "", "다산", ""},
                // 이어서 한 말
                {"문정동 송도갈비 내일 6명 예약해달라 / 7시", "송도갈비", "문정동", "갈비"}, {"문정동에서 내일 7시 6명 식당 예약해줘 / 추천 말고 송도갈비로 해 줘", "송도갈비", "문정동", "갈비"},
                {"문정동 송도갈비 내일 7시 6명 예약해줘 / 8시로 해 줘", "송도갈비", "문정동", "갈비"}, {"문정동 송도갈비 내일 7시 6명 예약해줘 / 파스타로 바꿔 줘", "", "문정동", "파스타"},
                {"강남 고기집 내일 7시 4명 예약해줘 / 몽탄으로 바꿔 줘", "몽탄", "강남", "고기집"}, {"강남 고기집 내일 7시 4명 예약해줘 / 좀 더 조용한 데로 해 줘", "", "강남", "고기집"},
                {"내일 7시 6명 식당 예약해줘 / 문정동 송도갈비", "송도갈비", "문정동", "갈비"}, {"내일 7시 6명 식당 예약해줘 / 문정동", "", "문정동", ""},
        };
        for (String[] c1 : nameCases) {
            CoachBook.Req rq = null;
            for (String part : c1[0].split(" / ")) rq = CoachBook.parse(part, rq, td);
            check("'" + c1[0] + "' → 가게[" + c1[1] + "] 지역[" + c1[2] + "]", rq.place.equals(c1[1]) && rq.area.equals(c1[2]) && rq.food.equals(c1[3]) && rq.date.equals(c1[0].contains("토요일") ? "2026-12-26" : "2026-12-23"),
                    "[" + rq.place + "] [" + rq.area + "] [" + rq.food + "] " + rq.date);
        }
        CoachBook.Req sg = CoachBook.parse("문정동 송도갈비 내일 6명 예약해달라", null, td);
        check("시간만 물음 + 들은 가게를 읽어 줌", CoachBook.missing(sg).equals("시간") && sg.spot().equals("문정동 「송도갈비」") && !sg.reco, CoachBook.missing(sg) + " " + sg.spot());
        CoachBook.parse("7시", sg, td);
        sg.now = sg.place;
        sg.appLabel = "네이버 지도";
        check("앱에 시킬 말에 지역·가게 이름", CoachBook.goal(sg).equals("네이버 지도 앱에서 문정동 '송도갈비' 식당을 찾아 12월 23일(수) 오후 7시 6명으로 예약 신청해 줘"), CoachBook.goal(sg));
        boolean only = false, len = true;
        for (String x : CoachBook.rules(sg)) {
            only |= x.contains("'송도갈비'만") && x.contains("바꾸지 말고");
            len &= x.length() <= 200;
        }
        check("다른 가게로 바꾸지 말라는 규칙", only && len, CoachBook.rules(sg).toString());
        CoachBook.Req vg = CoachBook.parse("송도 갈비 내일 7시 6명 예약해줘", null, td);
        check("이름인지 애매하면 추천 없이 말한 대로 앱에서 찾음", !vg.reco && vg.place.isEmpty() && CoachBook.query(vg).equals("송도 갈비") && CoachBook.rules(vg).toString().contains("그 가게만 고르기(추천 아님)"), CoachBook.query(vg));
        check("이름을 안 말했으면 확인 카드가 가게를 보라고 함", CoachBook.confirmText(vg, "예약 신청", "가나다갈비 | 6명").contains("이름을 꼭 확인") && CoachBook.confirmText(vg, "예약 신청", "가나다갈비 | 6명").contains("가나다갈비") && !CoachBook.confirmText(sg, "예약 신청", "송도갈비").contains("이름을 꼭 확인"), "");
        CoachBook.Req recoReq = CoachBook.parse("강남에서 식당 추천해서 내일 6명 예약 가능한 데 잡아 줘", null, td);
        CoachBook.parse("7시", recoReq, td);
        check("추천해 달라고 했으면 그대로 추천", recoReq.reco && recoReq.place.isEmpty() && !cue.matcher(CoachBook.askPlaces(recoReq)).find(), CoachBook.askPlaces(recoReq));
        check("전화번호", CoachBook.phone("전화 예약만, 02-123-4567").equals("02-123-4567") && CoachBook.phone("0507-1234-5678").equals("0507-1234-5678") && CoachBook.phone("7시 마감, 12.23 19:00").isEmpty(), "");


        System.out.println("1.26 모든 시키기: 말 그대로 넘기기·한 번 실패에 포기하지 않기 (찰스님 '찰떡같이 알아듣고')");
        java.util.List<String> sl = CoachPolicy.saidLines("문정동 송도갈비 내일 6명 예약해달라", "", "");
        check("하신 말이 그대로 감", sl.size() == 1 && sl.get(0).contains("“문정동 송도갈비 내일 6명 예약해달라”") && sl.get(0).contains("이 말이 맞다"), sl.toString());
        sl = CoachPolicy.saidLines("두 번째 거", "미용실 예약해 줘", "❓ 어느 지점으로 할까요?");
        check("되물은 뒤의 답이면 앞 부탁도 같이", sl.size() == 2 && sl.get(1).contains("미용실 예약해 줘") && sl.get(1).contains("어느 지점으로 할까요?"), sl.toString());
        check("앞이 되묻기가 아니면 안 붙임 / 팁이면 없음", CoachPolicy.saidLines("쿠팡 열어 줘", "앞", "✅ 끝").size() == 1 && CoachPolicy.saidLines("", "앞", "❓ 뭐").isEmpty(), "");
        String lg = new String(new char[400]).replace('\0', '가');
        boolean s200 = true;
        for (String x : CoachPolicy.saidLines(lg, lg, "❓ " + lg)) s200 &= x.length() <= 200;
        check("한 줄 200자 안", s200, "");
        check("못 찾은 것은 까닭을 알려 주고 다시", CoachPolicy.recover("'배민' 앱을 찾지 못했어요.") != null && CoachPolicy.recover("누를 버튼('검색')을 찾지 못했어요.") != null && CoachPolicy.recover("누를 버튼을 찾지 못했어요.") != null
                && CoachPolicy.recover("글을 넣을 칸을 찾지 못했어요.") != null && CoachPolicy.recover("버튼을 누르지 못했어요.") != null, "");
        check("막은 것·취소·멈춤·되묻기·결제는 다시 하지 않음", CoachPolicy.recover("🔒 보호하는 앱이라 멈췄어요.") == null && CoachPolicy.recover("취소했어요 — 누르지 않았어요.") == null && CoachPolicy.recover("■ 멈췄어요.") == null
                && CoachPolicy.recover("❓ 어느 지점?") == null && CoachPolicy.recover(CoachBook.PAY_END) == null && CoachPolicy.recover("✅ 했어요") == null && CoachPolicy.recover("🔒 비밀번호 칸은 직접 입력해 주세요 (코치는 넣지 않아요).") == null && CoachPolicy.recover("🔒 '은행'은(는) 시킬 수 없는 앱이에요.") == null, "");
        check("어떤 예약이든 확정·취소는 확인", CoachBook.bookingPress("예약 신청하기", "") && CoachBook.bookingPress("예약하기", "예약자 정보 | 약관 동의") && CoachBook.bookingPress("예약 취소", "") && CoachBook.bookingPress("동의하고 신청하기", "진료 예약 | 약관"), "");
        check("예약과 상관없는 단추는 전처럼", !CoachBook.bookingPress("확인", "약관 동의") && !CoachBook.bookingPress("신청하기", "이벤트") && !CoachBook.bookingPress("예약", "가게 | 메뉴 | 전화") && !CoachBook.bookingPress("검색", "예약") && !CoachBook.bookingPress("다음", "예약자 정보"), "");
        check("찾아봐·검색은 폰에서 직접, 알아봐·추천은 PC 가 답", CoachPc.pcTask("문정동 주차장 찾아봐 줘") == null && CoachPc.pcTask("근처 약국 검색해 줘") == null && "ask".equals(CoachPc.pcTask("주말에 갈 만한 곳 추천해 줘")), "");

        System.out.println();
        v127(td);
        v138eye();
        v139private();
        v139eye();
        v140turn();
        v140book();
        v140files();
        v141hand();
        v142box();
        v143();
        v144();
        v145();
        v146();
        v147();
        v148();
        v149();
        v150();
        v151();
        v152();
        v153();
        v154();
        v155();
        v156();
        v157();
        v158();
        v159();
        hand();
        v166();
        v168();
        v169();
        v170();
        v171();
        v172();
        v128();
        v129();
        v132();
        v136asking();
        v136cancel();
        v136done();
        v136deaf();
        v135();
        v135memo();
        v135go();
        v135bar();
        v135kakao();
        v135ideas();
        v134();
        v133();
        v130();
        v130book();
        v130think();
        v131talk();
        v131book();
        System.out.println("coach 시험: " + ok + "개 통과, " + fail + "개 실패");
        if (fail > 0) System.exit(1);
    }
}
