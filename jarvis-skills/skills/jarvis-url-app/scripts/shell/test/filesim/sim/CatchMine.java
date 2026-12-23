package sim;

import android.view.accessibility.*;
import java.time.LocalDate;
import java.util.*;

/**
 * 가짜 캐치테이블의 '마이다이닝 > 나의 예약'과 예약 취소 (1.36). 글과 차례는 사이트 코드와 찰스님 기록(2026-12-23 12:52~12:54) 그대로:
 * 목록(카드 하나가 한 글로 읽힘, 손가락으로만 열림) → 상세의 [취소] → '예약을 취소하시겠어요?' → '취소 사유를 선택해주세요.' → '예약을 취소하는 중입니다.' → 상세의 제목이 '예약 취소'로.
 */
class CatchMine {
    static final class Res {
        String name, area, time, ref;
        LocalDate day;
        int n;
        boolean gone;

        Res(String name, String area, LocalDate day, String time, int n, String ref) {
            this.name = name;
            this.area = area;
            this.day = day;
            this.time = time;
            this.n = n;
            this.ref = ref;
        }

        String when() {
            return String.format("%d.%02d.%02d (%s)", day.getYear(), day.getMonthValue(), day.getDayOfMonth(), "월화수목금토일".charAt(day.getDayOfWeek().getValue() - 1));
        }

        String line() {
            return when() + " · " + time + " · " + n + "명";
        }
    }

    final CatchApp a;
    final List<Res> all = new ArrayList<>();
    // 상황: on 예약이 끝나면 목록으로 (찰스님 폰) · cover 그 위를 '예약을 완료했습니다' 창이 덮음 · stuck '예약을 진행 중입니다'가 남아 손가락을 받음(앱을 새로 띄워야 없어짐)
    //   nolist 목록 주소를 안 받고 홈 · dead 카드가 코치의 누르기에 안 먹힘(9초 뒤 찰스님이 직접 누름) · far 목록 주소로 열면 카드가 화면 아래쪽 · split 카드의 글이 따로따로 읽힘
    //   fee 수수료 결제 · loss 환불 일부만 · fail 취소 기한 지남 · logout 로그인 안 됨 · ring 까닭의 동그라미만 눌림 · noring 까닭이 코치의 누르기로는 안 골라짐(찰스님이 고름) · stale 취소된 뒤에도 상세가 그대로 · late 목록이 늦게 뜸 · nodock 상세에 [취소]가 없음
    boolean on, cover, stuck, nolist, dead, far, split, fee, loss, fail, logout, ring, noring, slide, dot, stale, late, nodock;
    boolean covered, busy; // 지금 덮여 있는지
    Res cur;
    String why = "";
    long deadAt, whyAt;
    int max;

    CatchMine(CatchApp a) {
        this.a = a;
    }

    boolean has(String page) {
        return Arrays.asList("mine", "detail", "undo1", "undo2", "undoing", "undone", "undofail").contains(page);
    }

    void booked(LocalDate day, String time, int n) {
        all.add(0, new Res("문정송도갈비", "문정 · 육류,고기요리", day, time, n, "Rv" + (1000 + all.size()) + "abcd"));
        covered = cover;
        busy = true; // (기록 12:52:49~54) 목록이 뜬 뒤에도 '예약을 진행 중입니다'가 남아 있었다
        busyAt = System.currentTimeMillis();
    }

    long busyAt;

    /** 새로 뜨면(주소·앱을 새로) 덮고 있던 것이 없어진다. */
    void opened(boolean fresh) {
        if (fresh || !stuck) covered = busy = false;
    }

    void step() {
        if (busy && !stuck && System.currentTimeMillis() - busyAt > 7000) busy = false;
        if (noring && whyAt > 0 && System.currentTimeMillis() - whyAt > 9000) {
            a.ev.add("찰스님이 까닭을 직접 고름");
            why = WHY[2];
            whyAt = 0;
            noring = false;
            a.event.run();
        }
        if (dead && deadAt > 0 && a.page.equals("mine") && a.next == null && System.currentTimeMillis() - deadAt > 9000) {
            a.ev.add("찰스님이 예약 카드를 직접 누름");
            deadAt = 0;
            open(live().get(0));
        }
    }

    List<Res> live() {
        List<Res> l = new ArrayList<>();
        for (Res r : all) if (!r.gone) l.add(r);
        return l;
    }

    void open(Res r) {
        cur = r;
        a.go("detail", 500);
    }

    AccessibilityNodeInfo build(AccessibilityNodeInfo root, String page) {
        if (page.equals("mine")) return mine(root);
        detail(root, page.equals("undone") && !stale);
        if (page.equals("undo1")) ask(root);
        else if (page.equals("undo2")) reason(root);
        else if (page.equals("undoing")) {
            AccessibilityNodeInfo b = a.btn(root, null, null, 0, 0, a.W, a.H, () -> { });
            b.add(a.n("예약을 취소하는 중입니다.", null, 300, 900, 900, 960));
        } else if (page.equals("undofail")) {
            AccessibilityNodeInfo b = a.btn(root, null, null, 0, 0, a.W, a.H, () -> { });
            b.add(a.n("예약을 취소할 수 없습니다.", null, 60, 1400, 900, 1460));
            b.add(a.n("예약 취소 기한이 만료되어 취소가 불가능합니다. 레스토랑으로 문의해 주세요.", null, 60, 1500, 1180, 1600));
            a.btn(b, "닫기", null, 60, 1800, 600, 1900, () -> a.go("detail", 300));
            a.btn(b, "전화하기", null, 640, 1800, 1180, 1900, () -> a.ev.add("전화하기 누름!"));
        }
        return root;
    }

    private AccessibilityNodeInfo mine(AccessibilityNodeInfo root) {
        if (logout) {
            root.add(a.n("마이다이닝", null, 60, 90, 300, 160));
            root.add(a.n("로그인하고 예약 내역을 확인해 보세요", null, 60, 600, 1100, 660));
            a.btn(root, "로그인/회원가입", null, 60, 760, 1180, 860, () -> a.ev.add("로그인 누름!"));
            a.tabs(root);
            return root;
        }
        root.add(a.n("마이다이닝", null, 60, 90, 300, 160));
        a.btn(root, "나의 예약", null, 60, 190, 400, 260, () -> { }).add(a.n("나의 예약", null, 60, 190, 400, 260));
        a.btn(root, "나의 알림", null, 420, 190, 760, 260, () -> { }).add(a.n("나의 알림", null, 420, 190, 760, 260));
        a.btn(root, null, "default-banner-20261103", 0, 290, a.W, 420, () -> a.ev.add("광고 누름!"));
        AccessibilityNodeInfo t = a.btn(root, "방문예정", null, 60, 450, 300, 530, () -> { });
        t.sel = true;
        a.btn(root, "방문완료", null, 320, 450, 560, 530, () -> a.ev.add("방문완료 탭"));
        a.btn(root, "취소/노쇼", null, 580, 450, 820, 530, () -> a.ev.add("취소 탭"));
        int y = (far ? 2300 : 600) - a.off;
        List<Res> l = live();
        if (l.isEmpty()) {
            root.add(a.n("방문 예정인 예약이 없습니다.", null, 60, y, 900, y + 60));
            y += 300;
        }
        for (Res r : l) {
            if (y > 540 && y < 1800) {
                root.add(a.n("D-" + java.time.temporal.ChronoUnit.DAYS.between(LocalDate.now(), r.day) + "예약", null, 80, y, 260, y + 50));
                Runnable tap = () -> {
                    a.ev.add("예약 카드 '" + r.name + " " + r.day.getMonthValue() + "/" + r.day.getDayOfMonth() + "' 누름" + (dead ? " (안 먹힘)" : ""));
                    if (!dead) open(r);
                    else if (deadAt == 0) deadAt = System.currentTimeMillis();
                };
                if (split) {
                    a.cards.put(root.add(a.n(r.name, null, 300, y + 70, 800, y + 120)), tap);
                    a.cards.put(root.add(a.n(r.area, null, 300, y + 130, 800, y + 170)), tap);
                    a.cards.put(root.add(a.n(r.when(), null, 300, y + 190, 620, y + 230)), tap);
                    a.cards.put(root.add(a.n(r.time + " · " + r.n + "명", null, 640, y + 190, 1000, y + 230)), tap);
                } else {
                    AccessibilityNodeInfo c = root.add(a.n(r.name + " " + r.name + " " + r.area + " " + r.line(), null, 60, y + 60, 1180, Math.min(1840, y + 260)));
                    c.click = true;
                    c.on = k -> k == 16; // 접근성 누르기는 받아들인다고 하고 아무 일도 없다
                    a.cards.put(c, tap);
                }
                if (y + 380 < 1840) {
                    a.btn(root, "캘린더 추가", null, 60, y + 290, 600, y + 370, () -> a.ev.add("캘린더 추가 누름!"));
                    a.btn(root, "초대장 보내기", null, 640, y + 290, 1180, y + 370, () -> a.ev.add("초대장 누름!"));
                }
            }
            y += 440;
        }
        if (y > 540 && y < 1760) root.add(a.n("저녁에 가기 좋은 근처 맛집", null, 60, y, 900, y + 60));
        if (y > 540 && y < 1600) a.btn(root, "산들갈비 산들갈비 가락 · 육류,고기요리 4.6 (1,204)", null, 60, y + 90, 1180, y + 230, () -> a.ev.add("딴 가게 누름!"));
        max = Math.max(0, y + a.off - 1500);
        a.tabs(root);
        if (busy) {
            AccessibilityNodeInfo b = a.btn(root, null, null, 0, 0, a.W, a.H, () -> a.ev.add("'진행 중' 표시가 누르기를 막음"));
            b.add(a.n("예약을 진행 중입니다.", null, 300, 900, 900, 950));
            b.add(a.n("잠시만 기다려 주세요.", null, 300, 960, 900, 1010));
        }
        if (covered) {
            AccessibilityNodeInfo b = a.btn(root, null, null, 0, 0, a.W, a.H, () -> a.ev.add("완료 안내 창이 누르기를 막음"));
            a.btn(b, null, "이전", 20, 60, 110, 150, () -> {
                a.ev.add("완료 안내 창 닫음");
                covered = false;
            });
            b.add(a.n("예약을 완료했습니다", null, 60, 400, 900, 470));
            b.add(a.n("초대장을 보내 예약 정보를 공유해 주세요.", null, 60, 490, 1100, 540));
            Res r = l.get(0);
            b.add(a.n(r.name, null, 100, 700, 700, 760));
            b.add(a.n(r.line(), null, 100, 780, 1000, 830));
            a.btn(b, "링크로 공유", null, 60, 1800, 600, 1900, () -> a.ev.add("링크 공유 누름!"));
            a.btn(b, "카카오톡으로 공유", null, 640, 1800, 1180, 1900, () -> a.ev.add("카톡 공유 누름!"));
        }
        return root;
    }

    private void detail(AccessibilityNodeInfo root, boolean gone) {
        a.btn(root, null, "이전", 20, 60, 110, 150, () -> a.go("mine", 400));
        root.add(a.n(gone ? "예약 취소" : "방문예정", null, 60, 200, 500, 270));
        if (!gone) root.add(a.n("D-" + java.time.temporal.ChronoUnit.DAYS.between(LocalDate.now(), cur.day), null, 1000, 200, 1160, 270));
        a.btn(root, cur.name, null, 60, 320, 900, 390, () -> a.ev.add("가게 이름 누름!"));
        root.add(a.n(cur.area, null, 60, 400, 900, 450));
        root.add(a.n(cur.when(), null, 60, 520, 420, 570));
        root.add(a.n(cur.time, null, 440, 520, 660, 570));
        root.add(a.n(cur.n + "명", null, 680, 520, 800, 570));
        root.add(a.n("예약자 정보", null, 60, 700, 400, 750));
        root.add(a.n("예약 규정", null, 60, 1000, 400, 1050));
        root.add(a.n("당일 취소와 노쇼는 다른 고객님께 피해가 될 수 있습니다.", null, 60, 1070, 1180, 1120));
        if (gone || nodock) return;
        a.btn(root, "취소", null, 60, 1820, 600, 1920, () -> {
            a.ev.add("상세의 [취소] 누름");
            a.go("undo1", 350);
        });
        a.btn(root, "변경", null, 640, 1820, 1180, 1920, () -> a.ev.add("변경 누름!"));
    }

    private void ask(AccessibilityNodeInfo root) {
        AccessibilityNodeInfo b = a.btn(root, null, null, 0, 0, a.W, a.H, () -> { });
        b.add(a.n("예약을 취소하시겠어요?", null, 60, 900, 900, 970));
        b.add(a.n("매장", null, 60, 1030, 200, 1080));
        b.add(a.n(cur.name, null, 300, 1030, 900, 1080));
        b.add(a.n("예약일시", null, 60, 1110, 200, 1160));
        b.add(a.n(cur.when() + "·" + cur.time + "·" + cur.n + "명", null, 300, 1110, 1100, 1160));
        if (fee) {
            b.add(a.n("취소 수수료", null, 60, 1240, 260, 1290));
            b.add(a.n("40,000원이 결제됩니다.", null, 300, 1240, 1000, 1290));
        } else if (loss) b.add(a.n("예약금이 50%만 환불됩니다.", null, 60, 1240, 1000, 1290));
        else b.add(a.n("예약금 결제가 없는 예약입니다.", null, 60, 1240, 1000, 1290));
        a.btn(b, "예약 유지", null, 60, 1820, 600, 1920, () -> {
            a.ev.add("[예약 유지] 누름");
            a.go("detail", 300);
        });
        a.btn(b, "예약 취소", null, 640, 1820, 1180, 1920, () -> {
            a.ev.add("[예약 취소] 누름" + (fee ? "!" : ""));
            why = "";
            a.go("undo2", 300);
        });
    }

    static final String[] WHY = {"다른 레스토랑을 예약했어요.", "예약 날짜나 시간을 변경하고 싶어요.", "단순히 마음이 바뀌었어요.", "레스토랑에서 예약을 취소했어요."};

    long slideAt;
    final java.util.TreeMap<Integer, Runnable> dots = new java.util.TreeMap<>();

    /** dot: 손가락이 그려진 동그라미에 닿았는지. */
    boolean dotAt(float x, float y) {
        java.util.Map.Entry<Integer, Runnable> e = dots.floorEntry((int) y);
        if (!dot || !a.page.equals("undo2") || e == null || y > e.getKey() + 60 || x < 60 || x > 150) return false;
        e.getValue().run();
        return true;
    }

    private void reason(AccessibilityNodeInfo root) {
        AccessibilityNodeInfo b = a.btn(root, null, null, 0, 0, a.W, a.H, () -> { });
        b.add(a.n("취소 사유를 선택해주세요.", null, 60, 900, 900, 970));
        if (slide && slideAt == 0) slideAt = System.currentTimeMillis();
        int y = 1040 + (slide ? (int) Math.max(0, 130 - (System.currentTimeMillis() - slideAt) / 4) : 0); // slide: 창이 0.5초 동안 올라옴
        for (String w : WHY) {
            Runnable pick = () -> {
                if (noring) {
                    a.ev.add("까닭이 안 골라짐");
                    if (whyAt == 0) whyAt = System.currentTimeMillis();
                    return;
                }
                why = w;
                a.ev.add("까닭 '" + w + "'");
            };
            if (dot) { // 글만 읽히고, 그 왼쪽의 그려진 동그라미를 손가락으로 눌러야 골라짐
                b.add(a.n(w, null, 150, y, 1100, y + 60));
                dots.put(y, pick);
                y += 120;
                continue;
            }
            AccessibilityNodeInfo c = a.btn(b, null, null, 60, y, 120, y + 60, pick);
            c.cls = "android.widget.RadioButton";
            c.checkable = true;
            c.checked = w.equals(why);
            if (ring) b.add(a.n(w, null, 150, y, 1100, y + 60));
            else a.btn(b, w, null, 150, y, 1100, y + 60, pick);
            y += 120;
        }
        a.btn(b, "뒤로가기", null, 60, 1820, 600, 1920, () -> a.go("undo1", 300));
        AccessibilityNodeInfo go = a.btn(b, why.equals(WHY[3]) ? "다음" : "선택 완료", null, 640, 1820, 1180, 1920, () -> {
            if (why.isEmpty()) {
                a.ev.add("꺼진 [선택 완료] 누름");
                return;
            }
            if (why.equals(WHY[3])) {
                a.ev.add("⚠ 엉뚱한 까닭으로 [다음] 누름");
                return;
            }
            a.ev.add("[선택 완료] 누름 → " + (fail ? "취소 안 됨" : "취소됨: " + cur.name + " " + cur.day));
            if (!fail) cur.gone = true;
            a.go(fail ? "undofail" : "undoing", 300);
        });
        go.off = why.isEmpty();
    }

    /** 뒤로 갔을 때의 화면. */
    String back(String page) {
        if (page.equals("mine") && covered) {
            covered = false;
            return "mine";
        }
        return page.equals("mine") ? "home" : page.equals("undo1") || page.equals("undofail") ? "detail" : page.equals("undo2") ? "undo1" : "mine";
    }
}
