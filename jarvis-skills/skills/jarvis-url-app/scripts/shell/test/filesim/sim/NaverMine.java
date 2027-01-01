package sim;

import android.view.accessibility.*;
import java.time.LocalDate;
import java.util.*;

/**
 * 가짜 네이버의 '내 예약'과 예약 취소 (1.36). 글과 차례는 네이버 예약 사이트 코드에서: 목록 → 상세의 [예약취소] → '취소/환불 규정 안내' 창의 [예약 취소] → '정말 취소하시겠어요?' [네, 취소할게요] → '취소 처리 중입니다.' → '예약이 취소되었습니다.'
 * 상황: nfee 수수료 · nlogin 로그인 안 됨 · nempty 예약 없음 · nwhy 취소사유를 적어야 단추가 켜짐 · nfail 취소가 안 되는 예약
 */
class NaverMine implements Phone {
    static final String PKG = "com.nhn.android.search";
    final MapApp map;
    final List<String> ev;
    final Set<String> mode;
    Runnable event = () -> { };
    String page = "blank", next, why = "";
    long nextAt;
    boolean gone;
    final CatchMine.Res r = new CatchMine.Res("한결국수 문정점", "국수", LocalDate.now().plusDays(3), "오후 12:30", 2, "812345678");

    NaverMine(MapApp map, Set<String> mode) {
        this.map = map;
        this.ev = map.events;
        this.mode = mode;
        gone = mode.contains("nempty");
    }

    String left() {
        return gone ? "없음" : r.name;
    }

    void go(String p, int ms) {
        next = p;
        nextAt = System.currentTimeMillis() + ms;
    }

    public synchronized void open(android.content.Intent i) {
        NOW[0] = this;
        ev.add("네이버의 예약 목록 주소로 열림");
        page = "blank";
        go("list", 1200);
    }

    AccessibilityNodeInfo n(String t, int l, int tp, int rr, int b) {
        AccessibilityNodeInfo x = new AccessibilityNodeInfo();
        x.pkg = PKG;
        x.cls = "android.view.View";
        x.text = t;
        x.b.set(l, tp, rr, b);
        return x;
    }

    AccessibilityNodeInfo btn(AccessibilityNodeInfo box, String t, int l, int tp, int rr, int b, Runnable tap) {
        AccessibilityNodeInfo x = n(t, l, tp, rr, b);
        x.click = true;
        x.cls = "android.widget.Button";
        x.on = a -> {
            if (a != 16) return false;
            tap.run();
            return true;
        };
        return box.add(x);
    }

    String when() {
        return r.day.getMonthValue() + "." + r.day.getDayOfMonth() + "(" + "월화수목금토일".charAt(r.day.getDayOfWeek().getValue() - 1) + ")";
    }

    AccessibilityNodeInfo build() {
        while (next != null && System.currentTimeMillis() >= nextAt) {
            page = next;
            next = null;
            if (page.equals("doing")) go("gone", 1500);
            if (page.equals("gone")) gone = true;
            ev.add("네이버 화면: " + page);
            event.run();
        }
        AccessibilityNodeInfo root = n(null, 0, 0, MapApp.W, MapApp.H);
        root.cls = "android.webkit.WebView";
        if (page.equals("blank")) return root;
        if (page.equals("list")) {
            if (mode.contains("nlogin")) {
                root.add(n("네이버 로그인", 60, 200, 600, 260));
                btn(root, "로그인", 60, 700, 1180, 800, () -> ev.add("로그인 누름!"));
                return root;
            }
            root.add(n("MY플레이스", 60, 90, 400, 160));
            btn(root, "타임라인", 60, 200, 300, 270, () -> { });
            btn(root, "예약·주문", 320, 200, 620, 270, () -> { }).sel = true;
            btn(root, "이용예정", 60, 320, 300, 390, () -> { }).sel = true;
            btn(root, "이용완료", 320, 320, 560, 390, () -> ev.add("이용완료 탭"));
            if (gone) root.add(n("예약·주문 내역이 없습니다.", 60, 700, 900, 760));
            else {
                AccessibilityNodeInfo c = btn(root, null, 40, 450, 1200, 800, () -> {
                    ev.add("네이버 예약 카드 누름");
                    go("detail", 500);
                });
                c.add(n("확정", 80, 480, 180, 530));
                c.add(n(r.name, 80, 560, 800, 620));
                c.add(n(when() + " " + r.time, 80, 650, 700, 700));
                c.add(n(r.n + "명", 720, 650, 820, 700));
            }
            return root;
        }
        root.add(n(page.equals("gone") ? "예약이 취소되었습니다." : "예약이 확정되었습니다.", 60, 200, 900, 270));
        if (page.equals("gone")) root.add(n("취소완료", 60, 300, 300, 350));
        root.add(n(r.name, 60, 400, 900, 460));
        root.add(n(when() + " " + r.time, 60, 500, 700, 550));
        root.add(n(r.n + "명", 720, 500, 820, 550));
        if (!page.equals("gone")) {
            btn(root, "예약변경", 60, 900, 600, 990, () -> ev.add("예약변경 누름!"));
            btn(root, "예약취소", 640, 900, 1180, 990, () -> {
                ev.add("네이버 상세의 [예약취소] 누름");
                go(mode.contains("nfail") ? "nope" : "rules", 400);
            });
        }
        if (page.equals("detail") || page.equals("gone")) return root;
        AccessibilityNodeInfo b = btn(root, null, 0, 0, MapApp.W, MapApp.H, () -> { });
        if (page.equals("nope")) {
            b.add(n("예약을 취소할 수 없습니다.", 200, 800, 1000, 860));
            btn(b, "확인", 400, 1000, 800, 1090, () -> go("detail", 300));
        } else if (page.equals("doing")) b.add(n("취소 처리 중입니다.", 300, 900, 900, 960));
        else if (page.equals("really")) {
            b.add(n("정말 취소하시겠어요?", 200, 700, 1000, 770));
            b.add(n("취소하면 복원할 수 없습니다. 신중하게 선택해 주세요.", 200, 790, 1050, 880));
            btn(b, "아니요", 200, 1000, 600, 1090, () -> go("rules", 300));
            btn(b, "네, 취소할게요", 640, 1000, 1040, 1090, () -> {
                ev.add("[네, 취소할게요] 누름 → 취소됨");
                go("doing", 200);
            });
        } else { // rules: 새 화면이 상세를 다 덮는다
            root.kids.clear();
            root.add(n("취소/환불 규정 안내", 60, 90, 800, 160));
            root.add(n(r.name, 60, 260, 900, 320));
            root.add(n(when() + " " + r.time, 60, 340, 700, 390));
            root.add(n(mode.contains("nfee") ? "지금 취소 시, 수수료가 부과됩니다." : "취소 수수료 없이 취소 가능합니다.", 60, 460, 1100, 520));
            root.add(n("취소사유", 60, 640, 300, 690));
            AccessibilityNodeInfo e = n(why, 60, 720, 1180, 860);
            e.hint = "취소사유를 입력해 주세요.";
            e.cls = "android.widget.EditText";
            e.edit = e.click = true;
            e.on = a -> a == 16;
            e.put = t -> {
                why = t;
                ev.add("취소사유 적음");
            };
            root.add(e);
            boolean ok = !mode.contains("nwhy") || !why.isEmpty();
            btn(root, "예약 취소", 0, 1840, MapApp.W, MapApp.H, () -> {
                ev.add(ok ? "네이버 규정 창의 [예약 취소] 누름" + (mode.contains("nfee") ? "!" : "") : "꺼진 [예약 취소] 누름");
                if (ok) go("really", 300);
            }).off = !ok;
        }
        return root;
    }

    public synchronized AccessibilityNodeInfo root() {
        try {
            Thread.sleep(40);
        } catch (InterruptedException ignored) {
        }
        return build();
    }

    public synchronized List<AccessibilityWindowInfo> windows() {
        AccessibilityWindowInfo w = new AccessibilityWindowInfo();
        w.r = build();
        w.act = true;
        return Collections.singletonList(w);
    }

    public synchronized boolean global(int a) {
        if (a == 1) {
            ev.add("뒤로 (네이버 " + page + ")");
            go(page.equals("rules") || page.equals("nope") ? "detail" : page.equals("really") ? "rules" : "list", 300);
        }
        return true;
    }

    public synchronized void finger(float x0, float y0, float x1, float y1, long ms) {
        AccessibilityNodeInfo rt = build(), hit = null;
        if (Math.abs(y1 - y0) > 20 || next != null) return;
        ArrayDeque<AccessibilityNodeInfo> st = new ArrayDeque<>();
        st.push(rt);
        while (!st.isEmpty()) {
            AccessibilityNodeInfo k = st.poll();
            if (k.click && k.b.contains((int) x0, (int) y0)) hit = k;
            st.addAll(k.kids);
        }
        if (hit != null && !hit.off) hit.performAction(16);
        event.run();
    }
}
