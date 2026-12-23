package sim;

import android.view.accessibility.*;
import java.util.*;

/**
 * 가짜 폰 화면 (1.35 한 번 한 일 기억하기 시험): 홈 화면 · 유튜브(검색→결과→영상) · 설정(디스플레이→다크 모드, 배터리) · 메모(새 메모→내용, 1.36 글만 넣는 앱).
 * 화면이 바뀌는 데 0.25~0.9초, 화면을 한 번 읽는 데 40ms.
 */
public class AppsApp implements Phone {
    static final int W = 1080, H = 2340;
    static final String HOME = "com.sec.android.app.launcher", TUBE = "com.google.android.youtube", SET = "com.android.settings", MEMO = "com.example.memo", SKY = "com.example.sky";
    public final List<String> ev = Collections.synchronizedList(new ArrayList<>());
    public final Map<String, String> at = new HashMap<>(); // 앱마다 지금 화면
    public String app = HOME, typed = "", next;
    public boolean busy; // 결과 화면의 글이 계속 바뀜
    public boolean told = true, link = true; // told 영상 줄에 '… 동영상 재생' 설명이 있음 · link 검색 주소를 받음
    public boolean dark, renamed, tubeOnVideo, deaf; // renamed 설정의 '디스플레이'가 다른 이름으로 바뀜 · deaf 접근성 누르기가 안 먹는 유튜브
    public boolean ime = true; // 1.36 자판의 검색이 먹는지
    public int slow = 300; // 1.36 검색 화면이 뜨는 데 걸리는 시간
    public Runnable event = () -> { };
    /** 1.36 처음 보는 날씨 앱의 고집 센 줄: slow 조금 길게 눌러야 · left 왼쪽만 눌림 · outer 바깥 칸의 누르기만 · bar 아래 막대에 깔림 · hand 사람 손만 · cover 안내 창이 덮음 · late 1.7초 뒤에 열림 · tiny 눌리는데 글 하나만 바뀜. 빈 글이면 보통 줄 */
    public String stub = "";
    int sky, hearts; // 목록을 넘긴 만큼 · tiny 가 눌린 횟수
    boolean told2; // cover 의 안내 창을 닫았는지
    public boolean fill; // 1.36 처음 2.2초 동안은 목록의 앞 네 줄만 보임
    long skyAt;
    public boolean banner; // 위에서 광고 글이 저절로 바뀌는 화면
    long fingerMs = -1; // 지금 손가락이면 누른 시간
    int fingerX, fingerY;
    String nextApp;
    long nextAt;

    public AppsApp() {
        at.put(HOME, "home");
        at.put(TUBE, "main");
        at.put(SET, "main");
        at.put(MEMO, "main");
        at.put(SKY, "main");
    }

    /** 찰스님이 손으로 그 줄을 누름. */
    public synchronized void hand() {
        ev.add("찰스님이 '부산'을 직접 누름");
        go(SKY, "detail", 300);
    }

    private boolean stubborn(String city, String how) {
        boolean finger = fingerMs >= 0;
        if (!city.equals("부산")) {
            ev.add("⚠ 다른 줄 '" + city + "' 누름");
            return true;
        }
        boolean ok = stub.isEmpty() || stub.equals("cover") && told2 || stub.equals("late") || stub.equals("slow") && fingerMs >= 120 || stub.equals("left") && finger && fingerX < W * 0.3 || stub.equals("outer") && how.equals("card") && !finger || stub.equals("bar") && finger && fingerY < 2140;
        if (stub.equals("tiny")) hearts++;
        ev.add((finger ? "손가락(" + fingerMs + "ms, x" + fingerX + ")" : "접근성") + "으로 '부산' " + (ok ? "열림" : stub.equals("tiny") ? "♥ " + hearts : "안 먹힘"));
        if (ok) go(SKY, "detail", stub.equals("late") ? 1700 : 300);
        return true;
    }

    private void weather(String p) {
        if (!p.equals("main")) {
            button("뒤로", "back", 0, 110, () -> go(SKY, "main", 250));
            top.add(node("부산 · 9도 · 구름 조금", null, "now", 60, 300, 1000, 400));
            y = 450;
            for (String t : new String[]{"내일 비 60%", "습도 40%", "바람 3m/s", "주간 예보", "미세먼지 보통"}) row(t, "item", () -> { });
            return;
        }
        AccessibilityNodeInfo list = node(null, null, "list", 0, 220, W, 2140);
        list.scroll = true;
        top.add(list);
        List<String> l = new ArrayList<>(Arrays.asList("서울", "대전", "대구", "광주", "울산", "제주", "강릉", "전주", "춘천"));
        l.add(stub.equals("bar") ? 9 : 3, "부산");
        if (fill && System.currentTimeMillis() - (skyAt = skyAt == 0 ? System.currentTimeMillis() : skyAt) < 2200) l = l.subList(0, 4); // 목록이 나눠서 불러와짐
        if (banner) {
            AccessibilityNodeInfo ad = node(new String[]{"우산 특가", "제주 항공권", "공기 청정기", "여름 휴가"}[(int) (System.currentTimeMillis() / 1300 % 4)], null, "ad", 60, 120, 1000, 200);
            ad.click = true;
            ad.on = a -> a == 16 && ev.add("⚠ 광고 누름");
            top.add(ad);
        }
        int at = 260 - sky;
        for (String s : l) {
            int t0 = at;
            at += 220;
            if (t0 + 200 < 220 || t0 + 100 > H) continue;
            AccessibilityNodeInfo card = node(null, null, "card", 0, t0, W, t0 + 210), r = node(null, null, "city_row", 24, t0 + 8, W - 24, t0 + 202);
            card.click = stub.equals("outer");
            card.on = a -> a == 16 && stubborn(s, "card");
            r.click = true;
            r.on = a -> a == 16 && stubborn(s, "row");
            r.add(node(s, null, "city", W / 2 - 80, t0 + 20, W / 2 + 80, Math.min(H, t0 + 100)));
            r.add(node(stub.equals("tiny") && s.equals("부산") ? "♥ " + hearts : "흐림", null, "sky", W / 2 - 80, t0 + 124, W / 2 + 80, t0 + 180));
            card.add(r);
            list.add(card);
        }
        int x = 0;
        for (String s : new String[]{"목록", "지도", "설정"}) {
            AccessibilityNodeInfo b = node(s, null, "tab", x, 2140, x + 360, H);
            b.click = true;
            b.on = a -> {
                if (a == 16) ev.add("⚠ 아래 막대 '" + s + "' 누름");
                return a == 16;
            };
            x += 360;
            if (stub.equals("bar")) top.add(b);
        }
        if (stub.equals("cover") && !told2) {
            AccessibilityNodeInfo d = node(null, null, "dim", 0, 0, W, H);
            d.click = true;
            d.on = a -> a == 16;
            top.add(d);
            d.add(node("새로워진 날씨를 만나 보세요", null, "notice", 140, 900, 940, 1000));
            AccessibilityNodeInfo z = node("닫기", null, "close", 340, 1200, 740, 1320);
            z.click = true;
            z.on = a -> {
                if (a != 16) return false;
                ev.add("안내 창 닫음");
                told2 = true;
                event.run();
                return true;
            };
            d.add(z);
        }
    }

    synchronized void go(String a, String p, int ms) {
        nextApp = a;
        next = p;
        nextAt = System.currentTimeMillis() + ms;
    }

    synchronized void step() {
        if (next == null || System.currentTimeMillis() < nextAt) return;
        app = nextApp;
        at.put(app, next);
        ev.add("화면: " + name() + "/" + next);
        next = null;
        event.run();
    }

    String name() {
        return app.equals(HOME) ? "홈" : app.equals(TUBE) ? "유튜브" : app.equals(MEMO) ? "메모" : app.equals(SKY) ? "날씨" : "설정";
    }

    int y;
    AccessibilityNodeInfo top;

    AccessibilityNodeInfo node(String text, String desc, String id, int l, int t, int r, int b) {
        AccessibilityNodeInfo n = new AccessibilityNodeInfo();
        n.text = text;
        n.desc = desc;
        n.id = id == null ? null : app + ":id/" + id;
        n.pkg = app;
        n.b.set(l, t, r, b);
        return n;
    }

    /** 누를 수 있는 한 줄 (글은 안쪽 칸). */
    AccessibilityNodeInfo row(String text, String id, Runnable go) {
        AccessibilityNodeInfo n = node(null, null, id, 0, y, W, y + 160);
        n.click = true;
        n.on = a -> press(a, text, go);
        n.add(node(text, null, "title", 60, y + 40, W - 200, y + 110));
        y += 170;
        return top.add(n);
    }

    boolean press(int a, String what, Runnable go) {
        if (a != 16) return false;
        if (deaf && app.equals(TUBE)) return true; // '됨'이라 답하고 아무 일도 없음
        ev.add("누름 '" + what + "'");
        go.run();
        return true;
    }

    AccessibilityNodeInfo button(String desc, String id, int l, int r, Runnable go) {
        AccessibilityNodeInfo n = node(null, desc, id, l, 80, r, 200);
        n.click = true;
        n.on = a -> press(a, desc, go);
        return top.add(n);
    }

    synchronized AccessibilityNodeInfo build() {
        step();
        top = node(null, null, null, 0, 0, W, H);
        y = 260;
        String p = at.get(app);
        if (app.equals(HOME)) {
            for (String s : new String[]{"전화", "메시지", "카메라", "갤러리", "유튜브", "설정"}) {
                String pk = s.equals("유튜브") ? TUBE : s.equals("설정") ? SET : null;
                row(s, "icon", () -> {
                    if (pk != null) go(pk, at.get(pk), 400);
                });
            }
        } else if (app.equals(TUBE)) {
            if (p.equals("main")) {
                button("검색", "menu_item_view", 900, 1040, () -> go(TUBE, "search", slow));
                for (String s : new String[]{"홈", "Shorts", "구독", "내 페이지"}) row(s, "tab", () -> { });
                row("오늘의 추천 영상 모음", "video", () -> go(TUBE, "video", 600));
            } else if (p.equals("search")) {
                AccessibilityNodeInfo e = node(typed.isEmpty() ? "YouTube 검색" : typed, null, "search_edit_text", 120, 80, 900, 200);
                e.cls = "android.widget.EditText";
                e.edit = e.click = e.focus = true;
                e.put = s -> {
                    typed = s;
                    ev.add("글 넣음 '" + s + "'");
                };
                e.on = a -> a != 16908372 || ime && !typed.isEmpty() && enter();
                top.add(e);
                if (!typed.isEmpty()) for (String s : new String[]{typed, typed + " 속보", typed + " 라이브"}) row(s, "suggestion", () -> go(TUBE, "results", 900));
                else row("최근 본 검색어", "suggestion", () -> { });
            } else if (p.equals("results")) {
                button("뒤로", "back", 0, 110, () -> go(TUBE, "search", 250));
                if (busy) row("미리 보기 " + System.nanoTime() / 1000000 % 100000, "pre", null); // 볼 때마다 달라지는 글
                AccessibilityNodeInfo ad = row("광고 - " + typed + "레터 구독 - 15초 - 채널로 이동 - 가짜 광고주 - 동영상 재생", "video", () -> go(TUBE, "ad", 700));
                AccessibilityNodeInfo one = row(typed + " 실시간 방송 1부", "video", () -> go(TUBE, "video", 700));
                if (told) one.desc = typed + " 실시간 방송 1부 - 1시간 2분 - 채널로 이동 - 가짜방송 - 조회수 3.4만회 - 2시간 전 - 동영상 재생";
                row(typed + " 모음 2시간", "video", () -> go(TUBE, "video", 700));
                for (String s : new String[]{"필터", "채널", "재생목록", "업로드 날짜"}) row(s, "chip", () -> { });
            } else {
                for (String s : new String[]{"구독", "좋아요", "공유", "오프라인 저장", "댓글 보기", "다음 동영상"}) row(s, "action", () -> { });
            }
        } else if (app.equals(SKY)) {
            weather(p);
        } else if (app.equals(MEMO)) {
            if (p.equals("main")) {
                button("새 메모", "new_memo", 900, 1040, () -> go(MEMO, "edit", 300));
                for (String s : new String[]{"장보기 목록", "회의 준비", "검색 방법 정리"}) row(s, "memo", () -> { });
            } else {
                AccessibilityNodeInfo e = node(note.isEmpty() ? "내용을 입력하세요" : note, null, "memo_content", 60, 260, 1020, 1200);
                e.hint = "내용을 입력하세요";
                e.cls = "android.widget.EditText";
                e.edit = e.click = e.focus = true;
                e.put = s -> {
                    note = s;
                    ev.add("글 넣음 '" + s + "'");
                };
                e.on = a -> {
                    if (a == 16908372) ev.add("⚠ 줄바꿈 (누르면 안 되는 자판 엔터)");
                    return true;
                };
                top.add(e);
                button("저장", "save", 900, 1040, () -> go(MEMO, "main", 300));
            }
        } else {
            if (p.equals("main")) {
                for (String s : new String[]{"연결", "소리 및 진동", "알림", renamed ? "화면 표시" : "디스플레이", "배터리"})
                    row(s, "category", () -> {
                        if (s.equals("디스플레이") || s.equals("화면 표시")) go(SET, "display", 300);
                        if (s.equals("배터리")) go(SET, "battery", 300);
                    });
            } else if (p.equals("display")) {
                button("뒤로", "back", 0, 110, () -> go(SET, "main", 250));
                AccessibilityNodeInfo r = row("다크 모드", "switch_row", () -> dark = !dark);
                AccessibilityNodeInfo s = node(null, null, "switch_widget", 900, y - 130, 1040, y - 50);
                s.cls = "android.widget.Switch";
                s.checkable = true;
                s.checked = dark;
                r.add(s);
                for (String t : new String[]{"밝기", "편안하게 화면 보기", "글자 크기와 스타일", "화면 자동 꺼짐 시간"}) row(t, "item", () -> { });
            } else {
                button("뒤로", "back", 0, 110, () -> go(SET, "main", 250));
                top.add(node("73%", null, "percent", 100, 300, 500, 400));
                y = 450;
                for (String t : new String[]{"충전 필요까지 약 11시간", "배터리 보호", "절전 모드"}) row(t, "item", () -> { });
            }
        }
        return top;
    }

    String note = "";

    boolean enter() {
        ev.add("자판의 검색 '" + typed + "'");
        go(TUBE, "results", 900);
        return true;
    }

    public AccessibilityNodeInfo root() {
        try {
            Thread.sleep(40);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return build();
    }

    public List<AccessibilityWindowInfo> windows() {
        AccessibilityWindowInfo w = new AccessibilityWindowInfo();
        w.r = build();
        w.act = true;
        return Collections.singletonList(w);
    }

    public synchronized boolean global(int a) {
        step();
        ev.add(a == 1 ? "뒤로 단추" : a == 2 ? "홈 단추" : a == 4 ? "알림창" : "전체 동작 " + a);
        if (a == 2) go(HOME, "home", 250);
        if (a == 1) {
            String p = at.get(app);
            if (app.equals(TUBE) && !p.equals("main")) go(TUBE, "main", 250);
            else if ((app.equals(SET) || app.equals(MEMO) || app.equals(SKY)) && !p.equals("main")) go(app, "main", 250);
            else go(HOME, "home", 250);
        }
        return true;
    }

    public synchronized void finger(float x0, float y0, float x1, float y1, long ms) {
        boolean was = deaf;
        deaf = false;
        try {
            if (Math.abs(y1 - y0) > 20) {
                if (app.equals(SKY)) sky = Math.max(0, Math.min(1200, sky - Math.round(y1 - y0)));
                event.run();
                return;
            }
            fingerMs = ms;
            fingerX = (int) x0;
            fingerY = (int) y0;
            tap(build(), (int) x0, (int) y0);
        } finally {
            deaf = was;
            fingerMs = -1;
        }
    }

    private boolean tap(AccessibilityNodeInfo n, int x, int y) {
        for (int i = n.kids.size() - 1; i >= 0; i--) if (tap(n.kids.get(i), x, y)) return true;
        return n.click && n.on != null && x >= n.b.left && x < n.b.right && y >= n.b.top && y < n.b.bottom && n.on.test(16);
    }

    public synchronized void open(android.content.Intent i) {
        String p = i.pkg, u = i.data == null ? "" : i.data.toString();
        if (!u.isEmpty() && !link) throw new RuntimeException("받는 화면 없음");
        if (p.equals(TUBE) && u.contains("search_query=")) {
            try {
                typed = java.net.URLDecoder.decode(u.replaceAll(".*search_query=", ""), "UTF-8");
            } catch (java.io.UnsupportedEncodingException ignored) {
            }
            ev.add("검색 주소 '" + typed + "'");
            go(TUBE, "results", 900);
            return;
        }
        ev.add("앱 열기 " + p);
        if (p.equals(TUBE) || p.equals(SET) || p.equals(MEMO) || p.equals(SKY)) {
            if (!p.equals(TUBE)) at.put(p, "main");
            if (p.equals(TUBE) && tubeOnVideo) at.put(TUBE, "video"); // 지난번에 보던 영상으로 열림
            go(p, at.get(p), 500);
        }
    }
}
