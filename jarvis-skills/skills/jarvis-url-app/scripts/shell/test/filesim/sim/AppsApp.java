package sim;

import android.view.accessibility.*;
import java.util.*;

/**
 * 가짜 폰 화면 (1.35 한 번 한 일 기억하기 시험): 홈 화면 · 유튜브(검색→결과→영상) · 설정(디스플레이→다크 모드, 배터리) · 메모(새 메모→내용, 1.36 글만 넣는 앱).
 * 화면이 바뀌는 데 0.25~0.9초, 화면을 한 번 읽는 데 40ms.
 */
public class AppsApp implements Phone {
    static final int W = 1080, H = 2340;
    static final String HOME = "com.sec.android.app.launcher", TUBE = "com.google.android.youtube", SET = "com.android.settings", MEMO = "com.example.memo";
    public final List<String> ev = Collections.synchronizedList(new ArrayList<>());
    public final Map<String, String> at = new HashMap<>(); // 앱마다 지금 화면
    public String app = HOME, typed = "", next;
    public boolean busy; // 결과 화면의 글이 계속 바뀜
    public boolean told = true, link = true; // told 영상 줄에 '… 동영상 재생' 설명이 있음 · link 검색 주소를 받음
    public boolean dark, renamed, tubeOnVideo, deaf; // renamed 설정의 '디스플레이'가 다른 이름으로 바뀜 · deaf 접근성 누르기가 안 먹는 유튜브
    public boolean ime = true; // 1.36 자판의 검색이 먹는지
    public int slow = 300; // 1.36 검색 화면이 뜨는 데 걸리는 시간
    public Runnable event = () -> { };
    String nextApp;
    long nextAt;

    public AppsApp() {
        at.put(HOME, "home");
        at.put(TUBE, "main");
        at.put(SET, "main");
        at.put(MEMO, "main");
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
        return app.equals(HOME) ? "홈" : app.equals(TUBE) ? "유튜브" : app.equals(MEMO) ? "메모" : "설정";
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
            else if ((app.equals(SET) || app.equals(MEMO)) && !p.equals("main")) go(app, "main", 250);
            else go(HOME, "home", 250);
        }
        return true;
    }

    public synchronized void finger(float x0, float y0, float x1, float y1, long ms) {
        boolean was = deaf;
        deaf = false;
        try {
            if (Math.abs(y1 - y0) > 20) return;
            tap(build(), (int) x0, (int) y0);
        } finally {
            deaf = was;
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
        if (p.equals(TUBE) || p.equals(SET) || p.equals(MEMO)) {
            if (!p.equals(TUBE)) at.put(p, "main");
            if (p.equals(TUBE) && tubeOnVideo) at.put(TUBE, "video"); // 지난번에 보던 영상으로 열림
            go(p, at.get(p), 500);
        }
    }
}
