package sim;

import android.view.accessibility.*;
import java.time.*;
import java.util.*;

/**
 * 가짜 캐치테이블 (1.35). 찰스님 기록(2026-12-23 08:52~08:56)과 실제 사이트에서 본 화면 차례 그대로:
 * 결과 목록(검색 막대에 찾은 말이 남아 있음) → 가게 → 예약 창(달력·인원·시간) → '방문이 맞으신가요' → 예약 신청서('닫기'가 맨 위에 있음, 남은 시간이 줄어듦) → 최종 확정 → 완료.
 * 카드는 접근성으로는 '누를 수 없음'으로 보이고 손가락으로만 열린다. 화면을 한 번 읽는 데 40ms 가 걸린다.
 */
public class CatchApp implements Phone {
    static final int W = MapApp.W, H = MapApp.H;
    static final String PKG = "co.kr.catchtable.android.catchtable_app", REF = "7JB1wtOiZYrw_4cGZHu92w";
    final MapApp map;
    final List<String> ev;
    public Runnable event = () -> { }; // 접근성 이벤트
    // 상황: sure 최종 확정 창 · pay 결제 단추 · ask 글로 답할 질문 · full 그 시간이 마감 · nochk 꼭 확인할 것 없음 · nostate 네모 칸의 켜짐을 못 읽음 · agree 약관 동의 · late 약관을 안 해도 단추가 켜져 있고 누르면 알려 줌 · nolink 주소로 가게를 못 엶 · popup 신청서 위 안내
    public boolean hid, low; // hid 가게 이름이 위쪽 걸러 보기 줄에 깔림 · low 맨 아래 탭 줄에 깔림 (기록 08:53: 보이는데 눌러도 안 열림)
    public boolean sure, pay, ask, full, nochk, nostate, agree, late, nolink, dim; // dim 회색 단추가 꺼진 단추로 읽힘
    // 1.36 영상(2026-12-23 13:22): mute 골라진 날·인원이 표시로 읽히지 않음(찰스님 폰) · race 주소로 연 뒤 시간만 누르면 확인 창에 2명(실제 사이트에서 가끔) · shy [확인]이 코치의 누르기에 안 먹힘(찰스님이 9초 뒤 직접 누름)
    public boolean mute, race, race2, race3, shy; // race2 인원을 눌러도 첫 확인 창에는 2명 (취소하고 다시 골라야 맞음) · race3 주소로 연 창에서는 무엇을 해도 2명 (이름으로 찾아 들어가면 됨). 이미 골라진 인원을 또 누르면 아무 일도 없다
    public String lost = ""; // '방문이 맞으신가요' 창에서 '안 보임'으로 읽히는 글: d 날짜 · t 시간 · p 인원 · k 확인 단추
    public int net = 900;
    // 1.37 (기록 2026-12-23 17:10:31 신청서가 '글·칸 0') 화면은 멀쩡한데 접근성으로는 비어 읽힘.
    // hole: stale 보관해 둔 옛 화면(보관분을 비워야 읽힘) · blind 4초 동안 빔 · soft 감싼 칸만 '안 보임' · veil 모두 '안 보임' · cap 빈 창이 위에 · held 맨 위 창은 비었는데 붙잡아 둔 칸은 살아 있음 · nudge 밀어야 다시 읽힘 · dark 계속 빔
    // holeAt: bottom 신청서 맨 아래 · visit 방문 확인 창 · sheet 고르는 창 · tick 약관을 체크한 뒤 · press 예약하기를 누른 뒤
    public String hole = "", holeAt = "bottom";
    public boolean sticky; // 앱을 새로 열어도 계속 안 읽힘
    public boolean hand; // 찰스님이 9초 뒤 직접 체크하고 예약하기를 누름
    long holeFrom, holes;

    // 1.39 poster: 글자로는 하나도 안 읽히는 그림 광고가 그 화면(shop·sheet·form)을 덮는다. 닫기(X)는 그림 속에만 있다
    public String poster = "";
    // 1.42 (기록 2026-12-23 20:32: 베이비체어 '[필수]'를 건너뛰고 예약하기만 두 번) 실제 신청서: 네모 칸은 이름 없는 단추로 읽히고, 뒤에 깔린 가게 화면의 링크가 그 줄에 겹쳐 읽힌다.
    // 빠진 것이 있으면 캐치테이블은 아무 말 없이 그 자리로 화면만 올린다. nobox 네모 칸이 아예 안 읽힘(그림으로만 보임) · skips 처음 몇 번의 체크 누르기가 사라짐
    // unsaid '[필수]'라는 글이 없는데도 꼭 체크해야 하는 칸
    public boolean behind, nobox, unsaid;
    public int skips;
    // 1.43 (영상·기록 2026-12-23 21:09: 시간 줄을 화면 끝에서 밀어 '뒤로 가기'로 먹히고 예약 창이 닫힘) row 실제처럼 인원·시간 줄이 화면보다 길다 · frozen 손가락으로는 줄이 안 넘어감
    public boolean row, frozen, slip; // slip 줄이 미끄러지는 중에 눌러 옆 사람 수가 골라짐 (영상 21:09:22)
    int timeOff, peopleOff;
    // 1.45 (영상·기록 2026-12-23 23:19: 펼친 폰에서는 예약 창이 화면 가운데 좁은 칸으로 뜬다. 창 밖으로 넘친 시간 단추도 '보임'으로 읽혀, 회색 배경 위의 6시를 세 번 누르고 회색에서 줄을 밀었다)
    // wing 가운데 좁은 창 · flat 줄이 밀 수 있는 칸이라고 안 나옴 · memo 시간표가 보관분을 비워야 읽힘 · unlisted 시간표가 끝내 안 읽힘(사진으로만)
    public boolean wing, flat, memo, unlisted;
    static final int SL = 300, SR = 948;
    static final String WROW = "오전 11:30,오후 12:00,오후 12:30,오후 1:00,오후 1:30,오후 2:00,오후 2:30,오후 3:30,오후 4:00,오후 4:30,오후 5:00,오후 5:30,오후 6:00,오후 6:30,오후 7:00,오후 7:30";

    boolean wslide(int y, int d) {
        int was = timeOff + peopleOff * 10000;
        if (y > 1140 && y < 1260) timeOff = Math.max(0, Math.min(WROW.split(",").length * 118 + 24 - (SR - SL), timeOff + d));
        else if (y > 940 && y < 1080) peopleOff = Math.max(0, Math.min(12 * 73 + 24 - (SR - SL), peopleOff + d));
        ev.add("줄 밀림 " + d);
        event.run();
        return was != timeOff + peopleOff * 10000;
    }

    void pickTime(String t) {
        picked = t;
        ev.add("시간 " + t);
        go(rel().matches("오늘|내일") ? "visit" : "formload", 300 + net);
    }

    AccessibilityNodeInfo wingSheet(AccessibilityNodeInfo root) {
        root.kids.clear();
        AccessibilityNodeInfo back = btn(root, null, null, 0, 160, W, H, () -> { });
        YearMonth ym = YearMonth.from(day);
        btn(back, "오늘", null, 380, 200, 430, 260, () -> pickDay(LocalDate.now()));
        btn(back, null, "Previous page", 490, 200, 540, 260, () -> { });
        btn(back, ym.getYear() + "년 " + ym.getMonthValue() + "월", null, 550, 200, 700, 260, () -> { });
        btn(back, null, "Next page", 720, 200, 770, 260, () -> { });
        LocalDate d = ym.atDay(1);
        d = d.minusDays(d.getDayOfWeek().getValue() % 7);
        for (int i = 0; i < 42; i++, d = d.plusDays(1)) {
            final LocalDate dd = d;
            int l = 336 + i % 7 * 84, t = 300 + i / 7 * 100;
            AccessibilityNodeInfo c = btn(back, "" + d.getDayOfMonth(), "월화수목금토일".charAt(d.getDayOfWeek().getValue() - 1) + "요일, " + d.getMonthValue() + "월 " + d.getDayOfMonth() + ", " + d.getYear(), l, t, l + 72, t + 80, () -> pickDay(dd));
            c.sel = d.equals(day);
            c.off = d.isBefore(LocalDate.now());
            c.click = !c.off;
        }
        AccessibilityNodeInfo line = n(null, null, SL, 950, SR, 1070);
        line.scroll = !flat;
        line.on = a -> !flat && (a == 4096 || a == 8192) && wslide(1000, a == 4096 ? SR - SL : SL - SR);
        back.add(line);
        for (int k = 1; k <= 12; k++) {
            final int kk = k;
            int l = SL + 24 + (k - 1) * 73 - peopleOff;
            if (l < 0 || l > W) continue;
            AccessibilityNodeInfo r = btn(line, k + "명", null, l, 970, l + 66, 1036, () -> {
                if (people != kk) timesAt = System.currentTimeMillis() + net / 2;
                people = kk;
                ev.add("인원 " + kk + "명");
            });
            r.cls = "android.widget.RadioButton";
            r.checkable = true;
            r.checked = people == k;
        }
        if (System.currentTimeMillis() >= timesAt && !unlisted && !memo) {
            line = n(null, null, SL, 1150, SR, 1250);
            line.scroll = !flat;
            line.on = a -> !flat && (a == 4096 || a == 8192) && wslide(1200, a == 4096 ? SR - SL : SL - SR);
            back.add(line);
            int k = -1;
            for (String t : WROW.split(",")) {
                final int l = SL + 24 + ++k * 118 - timeOff;
                if (full && t.equals("오후 6:00") || l < 0 || l > W) continue;
                btn(line, t, null, l, 1160, l + 108, 1240, () -> {
                    if (l + 54 > SR || l + 54 < SL) ev.add("⚠ 창 밖에 가려진 " + t + " — 안 눌림"); // 기록 23:19:32~39: 세 번 다 안 눌림
                    else pickTime(t);
                });
            }
        }
        btn(back, "닫기", null, SL + 24, 1840, SR - 24, 1940, () -> {
            ev.add("예약 창을 닫음");
            go("shop", 300);
        });
        return root;
    }

    static final int EDGE = 110;

    /** 화면 끝에서 시작한 옆 밀기 = 안드로이드의 뒤로 가기. */
    void sideways(int x0, int y0, int x1) {
        if (wing && page.equals("sheet") && x0 >= EDGE && x0 <= W - EDGE) {
            if (x0 < SL || x0 > SR) ev.add("창 밖 회색에서 줄을 밂 (" + x0 + ")");
            else wslide(y0, x0 - x1);
            return;
        }
        if (x0 < EDGE || x0 > W - EDGE) {
            ev.add("⚠ 화면 끝에서 밀어 뒤로 가기가 됨 (" + x0 + ")");
            if (page.equals("sheet")) go("shop", 200);
            else if (page.equals("visit") || page.equals("form")) go("sheet", 200);
            else if (page.equals("shop")) go("results", 200);
            return;
        }
        if (!row || !page.equals("sheet") || frozen && y0 > 1140) return;
        slide(y0, x0 - x1);
    }

    boolean slide(int y, int d) {
        int was = timeOff + peopleOff * 10000;
        if (y > 1140 && y < 1260) timeOff = Math.max(0, Math.min(ROW.split(",").length * 215 + 45 - W, timeOff + d));
        else if (y > 940 && y < 1080) peopleOff = Math.max(0, Math.min(12 * 142 + 45 - W, peopleOff + d));
        ev.add("줄 밀림 " + d);
        event.run();
        return was != timeOff + peopleOff * 10000;
    }

    static final String ROW = "오전 11:30,오후 12:00,오후 12:30,오후 1:00,오후 1:30,오후 2:00,오후 5:00,오후 5:30,오후 6:00,오후 6:30,오후 7:00,오후 7:30";
    boolean posterUp;
    static final int[] X = {1080, 330, 1180, 430};

    @Override
    public synchronized java.awt.image.BufferedImage picture(boolean window, int[] err) {
        java.awt.image.BufferedImage i = new java.awt.image.BufferedImage(W, H, java.awt.image.BufferedImage.TYPE_INT_RGB);
        java.awt.Graphics2D g = i.createGraphics();
        g.setColor(java.awt.Color.WHITE);
        g.fillRect(0, 0, W, H);
        ev.add("사진 찍힘 (" + page + (posterUp ? " · 광고" : "") + ")");
        if (posterUp) {
            for (int k = 0; k < 8; k++) {
                g.setColor(new java.awt.Color(60 + k * 20, 90, 160 - k * 10));
                g.fillRect(80 + k * 120, 500 + k * 150, 300, 260);
            }
            g.setColor(new java.awt.Color(255, 130, 0));
            g.fillRect(X[0], X[1], X[2] - X[0], X[3] - X[1]);
        } else if (page.equals("sheet") && wing) {
            g.setColor(new java.awt.Color(120, 120, 120));
            g.fillRect(0, 160, SL, H);
            g.fillRect(SR, 160, W - SR, H);
            g.setColor(new java.awt.Color(255, 61, 0));
            g.fillOval(SL + 24 + (people - 1) * 73 - peopleOff, 970, 66, 66);
            for (int k = 0; k < 16; k++) {
                int l = SL + 24 + k * 118 - timeOff;
                if (l < SL || l + 108 > SR) continue;
                g.setColor(k == 12 ? new java.awt.Color(255, 130, 0) : new java.awt.Color(255, 61, 0)); // 6시만 사진을 보는 가짜 PC 가 알아보는 색
                g.fillRect(l, 1160, 108, 80);
            }
        } else if (page.equals("sheet") && row) { // 1.43 골라진 인원만 주황색으로 칠해진 동그라미
            for (int k = 1; k <= 12; k++) {
                int l = 45 + (k - 1) * 142 - peopleOff;
                g.setColor(k == people ? new java.awt.Color(255, 61, 0) : new java.awt.Color(150, 153, 158));
                if (k == people) g.fillOval(l, 960, 130, 100);
                else g.drawOval(l, 960, 130, 100);
            }
        } else if (page.equals("form")) { // 1.42 신청서의 네모 칸과 글 줄
            build();
            for (Map.Entry<int[], String> e : drawn.entrySet()) {
                int[] b = e.getKey();
                boolean c = on.contains(e.getValue());
                g.setColor(c ? new java.awt.Color(255, 61, 0) : new java.awt.Color(200, 203, 208));
                g.fillRoundRect(b[0], b[1], b[2] - b[0], b[3] - b[1], 12, 12);
                g.setColor(java.awt.Color.WHITE);
                if (!c) g.fillRoundRect(b[0] + 3, b[1] + 3, b[2] - b[0] - 6, b[3] - b[1] - 6, 10, 10);
                else {
                    g.setStroke(new java.awt.BasicStroke(5));
                    g.drawPolyline(new int[]{b[0] + 13, b[0] + 22, b[0] + 38}, new int[]{b[1] + 26, b[1] + 35, b[1] + 16}, 3);
                }
                g.setColor(new java.awt.Color(60, 60, 60));
                for (int k = 0; k < 24; k++) g.fillRect(130 + k * 36, b[1] + 10 + k % 3, 26, 28);
            }
        }
        return i;
    }

    void hole(String at) {
        if (poster.equals(at)) {
            posterUp = true;
            poster = "";
            ev.add("그림 광고가 덮음 (" + at + ")");
        }
        if (hole.isEmpty() || holes > 0 || !holeAt.equals(at)) return;
        holes++;
        holeFrom = System.currentTimeMillis();
        ev.add("화면이 비어 읽히기 시작 (" + at + ")");
    }

    boolean holed() {
        if (holeFrom > 0 && hole.equals("blind") && System.currentTimeMillis() - holeFrom > 4000) holeFrom = 0;
        return holeFrom > 0;
    }

    public synchronized void fresh() {
        if (hole.equals("stale")) holeFrom = 0;
        if (page.equals("sheet") && System.currentTimeMillis() >= timesAt) memo = false;
    }

    public synchronized AccessibilityNodeInfo truth() {
        try {
            Thread.sleep(2); // 칸 하나를 새로 읽는 시간
        } catch (InterruptedException ignored) {
        }
        AccessibilityNodeInfo t = build();
        return hole.equals("cap") || hole.equals("held") ? t : shown(t);
    }

    /** 접근성으로 읽히는 모습. */
    AccessibilityNodeInfo shown(AccessibilityNodeInfo t) {
        if (!holed()) return t;
        AccessibilityNodeInfo r = n(null, null, 0, 0, W, H);
        r.cls = t.cls;
        r.tag = "빈창";
        if (hole.equals("soft") || hole.equals("veil")) {
            t.ghost = true;
            if (hole.equals("veil")) {
                ArrayDeque<AccessibilityNodeInfo> q = new ArrayDeque<>(t.kids);
                while (!q.isEmpty()) {
                    AccessibilityNodeInfo k = q.poll();
                    k.ghost = true;
                    q.addAll(k.kids);
                }
            }
            r.add(t);
        } else if (hole.equals("stale")) {
            r.stale = true;
            r.kids.add(null);
        } else if (hole.equals("cap")) r.win = 9;
        return r;
    }
    final CatchMine mine = new CatchMine(this); // 1.36 예약 목록과 취소

    String page = "home", q = "", next, picked = "";
    long nextAt, formAt, timesAt, tick;
    int off, people = 2, typed;
    LocalDate day = LocalDate.now();
    boolean loaded, asked;
    final Set<String> on = new LinkedHashSet<>();
    final List<AccessibilityNodeInfo> tabs = new ArrayList<>();
    static final String[] ONE = {"[필수] 베이비체어 필요하실 때에는 요청사항에 기재 부탁드립니다."};
    static final String PRIVACY = "[필수] 개인정보 제3자 제공 동의 (와드)";

    static final String[] UNSAID = {"베이비체어 필요하실 때에는 요청사항에 기재 부탁드립니다."};

    String[] must() {
        return unsaid ? UNSAID : behind ? ONE : MUST;
    }

    static final String[] MUST = {"[필수] 예약 시간 10분 경과 시 자동 취소됩니다.", "[필수] 최대 이용 시간은 2시간입니다.", "[필수] 주차는 2시간 무료입니다."};

    CatchApp(MapApp map) {
        this.map = map;
        this.ev = map.events;
        Thread t = new Thread(() -> { // 줄어드는 시간·'몇 명이 보고 있어요' — 화면이 멈춰 있어도 이벤트가 계속 온다
            while (true) {
                try {
                    Thread.sleep(page.equals("form") || page.equals("shop") || next != null ? 400 : 1500);
                } catch (InterruptedException e) {
                    return;
                }
                if (NOW[0] == this) event.run();
            }
        });
        t.setDaemon(true);
        t.start();
    }

    // ---------- 화면 옮기기 ----------

    public int promo; // 1.53 (기록 2026-12-25 23:59:20) 광고가 눌려 기획전 화면으로 빠짐: 1 예약하기를 누를 때 · 2 가게를 누를 때

    synchronized void go(String p, int ms) {
        if (promo == 1 && p.equals("sheet") && page.equals("shop") || promo == 2 && p.equals("shop") && page.equals("results")) {
            ev.add("⚠ 광고가 눌림");
            p = promo == 1 ? "promo" : "promo2";
            promo = 0;
        }
        next = p;
        nextAt = System.currentTimeMillis() + ms;
    }

    synchronized void step() {
        while (next != null && System.currentTimeMillis() >= nextAt) {
            page = next;
            next = null;
            off = 0;
            if (page.equals("results")) {
                loaded = false;
                timesAt = nextAt + net;
            }
            if (page.equals("form")) formAt = nextAt;
            if (page.equals("visit")) visitAt = nextAt;
            if (page.equals("sheet")) {
                timeOff = unlisted ? 12 * 118 : 0; // 주소에 시간이 있으면 그 시간이 맨 앞에 오게 떠 있다
                peopleOff = row ? 284 : 0; // 3명부터 보임 (기록 21:09:08)
            }
            hole(page); // visit · sheet
            if (page.equals("saving")) {
                mine.booked(day, picked, people);
                if (!mine.on) mine.covered = mine.busy = false;
                go(mine.on ? "mine" : "done", net);
            }
            if (page.equals("undoing")) go("undone", 1800);
            if (page.equals("formload")) go("form", net);
            ev.add("화면: " + page);
            event.run();
        }
        mine.step();
        if (hand && holed() && page.equals("form") && next == null && System.currentTimeMillis() - holeFrom > 9000) {
            ev.add("찰스님이 직접 체크하고 [예약하기]를 누름");
            on.addAll(Arrays.asList(must()));
            holeFrom = 0;
            go("saving", 300);
        }
        if (page.equals("visit") && next == null && shy && System.currentTimeMillis() - visitAt > 9000) {
            ev.add("찰스님이 [확인]을 직접 누름");
            go("formload", 300);
        }
        if (page.equals("results") && !loaded && System.currentTimeMillis() >= timesAt) {
            loaded = true;
            event.run();
        }
    }

    public synchronized void open(android.content.Intent i) {
        String u = i.data == null ? "" : i.data.toString();
        try {
            u = java.net.URLDecoder.decode(java.net.URLDecoder.decode(u, "UTF-8"), "UTF-8");
        } catch (Exception ignored) {
        }
        if (!u.contains("catchtable") && !(u.isEmpty() && i.pkg.contains("catchtable"))) {
            NOW[0] = map;
            map.open(i);
            return;
        }
        NOW[0] = this;
        next = null;
        boolean fresh = (i.flags & 0x8000) != 0; // FLAG_ACTIVITY_CLEAR_TASK
        if (fresh && !sticky) holeFrom = 0; // 앱을 새로 열면 다시 읽힌다 (sticky 는 그래도 안 읽힘)
        if (u.contains("/mydining/") || u.contains("/reservation/detail/")) {
            mine.opened(fresh);
            page = "blank";
            if (mine.nolist) {
                ev.add("예약 목록 주소를 안 받음 → 홈");
                go("home", 1500);
                return;
            }
            ev.add((u.contains("/detail/") ? "예약 상세" : "예약 목록") + " 주소로 열림" + (fresh ? " (앱을 새로)" : ""));
            for (CatchMine.Res x : mine.all) if (u.endsWith("/" + x.ref)) mine.cur = x;
            go(u.contains("/detail/") ? "detail" : "mine", mine.late ? 3600 : 900);
            return;
        }
        if (fresh) mine.opened(true);
        if (u.contains("/ct/shop/")) {
            if (nolink) {
                ev.add("가게 주소를 안 받음 → 홈");
                page = "blank";
                go("home", 700);
                return;
            }
            ev.add("가게 주소로 열림 " + u.replaceAll("^.*/ct/shop/", ""));
            page = "blank";
            reset();
            java.util.regex.Matcher d = java.util.regex.Pattern.compile("[?&]date=(\\d{2})(\\d{2})(\\d{2})").matcher(u);
            if (d.find()) {
                day = LocalDate.of(2000 + Integer.parseInt(d.group(1)), Integer.parseInt(d.group(2)), Integer.parseInt(d.group(3)));
                chip = true;
            }
            d = java.util.regex.Pattern.compile("[?&]personCount=(\\d+)").matcher(u);
            if (d.find()) people = Integer.parseInt(d.group(1)); // 실제 사이트에서 확인: 인원도 골라진 채로 열린다
            stale = race || race2 || race3;
            go("shop", 900); // 실제 사이트: 예약 창이 아니라 가게 화면이 뜨고, 요약 칸에 날짜·인원이 이미 골라져 있다
            return;
        }
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("[?&]keyword=([^&]*)").matcher(u);
        if (m.find()) {
            q = m.group(1);
            java.util.regex.Matcher lt = java.util.regex.Pattern.compile("[?&]date=\\d{6}&time=(\\d{2})(\\d{2})").matcher(u);
            listTime = lt.find() ? lt.group(1) + ":" + lt.group(2) : "";
            off = 0;
            ev.add("검색 주소로 열림 '" + q + "'");
            if (race3) stale = false;
            page = "blank";
            go("results", 700);
        } else {
            ev.add("앱 열기");
            page = "blank";
            go("home", 2500);
        }
    }

    boolean chip; // 주소의 날짜가 요약 칸에 골라져 있음
    boolean stale; // 화면에는 골라져 있는데 확인 창에는 처음 값(2명)으로 나옴
    long visitAt;

    void reset() {
        chip = false;
        people = 2;
        day = LocalDate.now();
        picked = "";
        on.clear();
        answer = "";
        asked = false;
    }

    // ---------- 칸 ----------

    AccessibilityNodeInfo n(String t, String d, int l, int tp, int r, int b) {
        AccessibilityNodeInfo x = new AccessibilityNodeInfo();
        x.pkg = PKG;
        x.cls = "android.view.View";
        x.text = t;
        x.desc = d;
        x.b.set(l, tp, r, b);
        return x;
    }

    AccessibilityNodeInfo btn(AccessibilityNodeInfo root, String t, String d, int l, int tp, int r, int b, Runnable tap) {
        AccessibilityNodeInfo x = n(t, d, l, tp, r, b);
        x.click = true;
        x.cls = "android.widget.Button";
        x.on = a -> {
            if (a != 16) return false;
            tap.run();
            return true;
        };
        return root.add(x);
    }

    /** 접근성으로는 누를 수 없다고 보이지만 손가락으로는 눌리는 칸 (웹의 카드). */
    final Map<AccessibilityNodeInfo, Runnable> cards = new IdentityHashMap<>();

    void card(AccessibilityNodeInfo root, String t, String d, int l, int tp, int r, int b, Runnable tap) {
        if (b < (hid ? 180 : 320) || tp > H - 8) return; // hid: 붙박이 막대 밑에 깔린 글도 자리가 그대로 읽힌다 (웹의 sticky)
        AccessibilityNodeInfo x = n(t, d, l, hid ? tp : Math.max(tp, 310), r, Math.min(b, H));
        root.add(x);
        cards.put(x, tap);
    }

    void check(AccessibilityNodeInfo root, String t, int y) {
        if (y < 220 || y > H - 260) return;
        drawn.put(new int[]{60, y, 110, y + 50}, t);
        AccessibilityNodeInfo x = btn(root, nostate || behind ? "" : t, null, 60, y, 110, y + 50, () -> {
            if (skips > 0) {
                skips--;
                ev.add("체크 누르기가 사라짐 '" + t + "'");
                return;
            }
            if (!on.remove(t)) on.add(t);
            hole("tick");
            ev.add((on.contains(t) ? "체크 '" : "체크 끔 '") + t + "'");
        });
        if (nobox) { // 읽히지는 않지만 손가락으로는 눌린다
            x.click = false;
            cards.put(x, () -> x.performAction(16));
        }
        x.checkable = !nostate && !behind && !nobox;
        x.checked = on.contains(t);
        x.cls = nostate || behind || nobox ? "android.view.View" : "android.widget.CheckBox";
        if (t.startsWith("[")) { // 실제 화면: '[필수] ' 와 나머지가 따로 떨어진 칸
            root.add(n(t.substring(0, 5) + "\u00a0", null, 130, y, 240, y + 50));
            root.add(n(t.substring(5), null, 240, y, 1100, y + 50));
        } else root.add(n(t, null, 130, y, 1100, y + 50));
    }

    /** 맨 아래 탭 줄. */
    void tabs(AccessibilityNodeInfo root) {
        int x = 0;
        for (String w : new String[]{"홈", "검색", "타임라인", "마이다이닝", "MY"}) {
            btn(root, w, null, x, 1850, x + 240, 1960, w.equals("마이다이닝") ? () -> {
                ev.add("마이다이닝 탭");
                go("mine", 600);
            } : () -> { });
            x += 248;
        }
    }

    // ---------- 화면들 ----------

    AccessibilityNodeInfo build() {
        step();
        cards.clear();
        drawn.clear();
        AccessibilityNodeInfo root = n(null, null, 0, 0, W, H);
        root.cls = "android.webkit.WebView";
        if (page.equals("blank") || page.equals("formload") || posterUp) return root;
        int fy = page.equals("form") ? 96 : H - 9; // 신청서에서는 사이트 맨 아래 링크들이 '닫기' 자리와 겹쳐 읽힌다 (기록 08:56:18: 그래서 1.34 가 안내 창의 닫기로 보고 눌렀다)
        btn(root, "catchtable_official", null, 24, fy, 300, fy + 3, () -> { });
        btn(root, "@catchtable_official", null, 300, fy, 600, fy + 3, () -> { });
        btn(root, "id1485193566", null, 600, fy, 1200, fy + 3, () -> { });
        switch (page) {
            case "home":
                btn(root, "혜택을 검색해보세요!", null, 60, 90, 900, 170, () -> go("find", 500));
                root.add(n("캐치트렌드 연말 에디션", null, 60, 260, 700, 320));
                root.add(n("2026 가장 핫한 연말을 보낼 TOP 50", null, 60, 330, 900, 390));
                btn(root, "보러가기", null, 60, 420, 260, 490, () -> { });
                tabs(root);
                return root;
            case "promo":
            case "promo2":
                btn(root, "뒤로", null, 20, 90, 90, 170, () -> go("shop", 300));
                btn(root, "공유", null, 1100, 90, 1200, 170, () -> { });
                int py = 260;
                for (String s : new String[]{"가장 핫한 연말은 캐치테이블에서", "한정 수량 호텔 케이크", "트리 명소 공유 이벤트", "단독 콜라보 팝업", "프리미엄 다이너 랭킹 전체보기", "데이트 핫플 BEST 보러가기"}) btn(root, s, null, 60, py, 1100, (py += 120) - 20, () -> { });
                return root;
            case "find":
                btn(root, null, "뒤로", 20, 90, 90, 170, () -> go("results", 300));
                AccessibilityNodeInfo e = n(typed > 0 ? q : "", "매장, 지역, 음식을 검색해보세요", 100, 90, 1100, 170);
                e.edit = e.click = e.focus = true;
                e.on = a -> a == 16 || a == 16908372 && enter();
                e.put = t -> {
                    q = t;
                    typed = 1;
                };
                root.add(e);
                root.add(n("최근 검색어", null, 60, 330, 300, 380));
                btn(root, "전체 삭제", null, 1000, 330, 1180, 380, () -> { });
                if (!q.isEmpty()) btn(root, q, null, 60, 420, 500, 490, () -> {
                    ev.add("최근 검색어 '" + q + "' 누름");
                    go("results", 400);
                });
                return root;
            case "results":
                return results(root);
            case "shop":
                return shop(root);
            case "sheet":
                return sheet(root);
            case "apply":
                return applyWin(root);
            case "visit":
                return visit(root);
            case "form":
            case "sure":
                return form(root);
            case "saving":
                root.add(n("예약을 진행 중입니다. 잠시만 기다려 주세요.", null, 200, 900, 1000, 960));
                return root;
            case "done":
                root.add(n("예약이 완료되었습니다.", null, 200, 400, 1000, 460));
                root.add(n(shop, null, 200, 520, 700, 580));
                root.add(n(when(), null, 200, 600, 900, 660));
                btn(root, "예약 내역 보기", null, 60, 1700, 600, 1800, () -> { });
                btn(root, "홈으로", null, 640, 1700, 1180, 1800, () -> go("home", 300));
                return root;
            default: // my
                if (mine.has(page)) return mine.build(root, page);
                root.add(n("MY", null, 60, 90, 200, 160));
                root.add(n("팔로워 0", null, 60, 300, 300, 350));
                btn(root, "프로필 수정", null, 60, 380, 600, 450, () -> { });
                btn(root, "나의 저장", null, 60, 700, 400, 760, () -> { });
                btn(root, "리뷰", null, 460, 700, 700, 760, () -> { });
                return root;
        }
    }

    boolean enter() {
        ev.add("자판의 검색 '" + q + "'");
        go("results", 400);
        return true;
    }

    AccessibilityNodeInfo results(AccessibilityNodeInfo root) {
        btn(root, q, null, 93, 90, 900, 170, () -> {
            ev.add("검색 막대 누름");
            typed = 1;
            go("find", 500);
        });
        btn(root, "날짜", null, 930, 90, 1040, 170, () -> { });
        btn(root, "인원", null, 1060, 90, 1170, 170, () -> { });
        int x = 30;
        for (String w : (q.contains("문정역") ? "추천순,필터 1,문정역,음식 종류,오늘방문,가격" : "추천순,필터,지역,음식 종류,오늘방문,가격").split(",")) {
            btn(root, w, null, x, 220, x + 180, 290, () -> { });
            x += 200;
        }
        if (!loaded) return root;
        if (low) for (int k = 0; k < 5; k++) { // 아래 탭 줄 (목록 위에 떠 있음)
            String w = new String[]{"홈", "검색", "저장", "예약", "마이"}[k];
            tabs.add(btn(root, w, null, k * W / 5, H - 150, (k + 1) * W / 5, H, () -> {
                ev.add("아래 탭 '" + w + "' 누름!");
                go("home", 500);
            }));
        }
        int y = 330 - off;
        boolean exact = q.replace(" ", "").contains("문정송도갈비");
        String[][] shops = pickList().length > 0 || empty ? pickList() : exact ? new String[][]{{"문정송도갈비", "4.5", "(275)", "문정 · 육류,고기요리"}}
                : q.contains("송도갈비") ? new String[][]{{"송도갈비 송파가락점", "4.3", "(41)", "가락 · 육류,고기요리"}, {"흑백요리사 시즌2 식당", "", "", ""}, {"문정송도갈비", "4.5", "(275)", "문정 · 육류,고기요리"}} : new String[0][];
        if (shops.length == 0) root.add(n("조건에 맞는 매장이 없어요", null, 300, 900, 900, 960));
        for (String[] s : shops) {
            Runnable t = s[1].isEmpty() ? () -> { } : () -> tapShop(s[0]);
            card(root, s[0], null, 50, y, 420, y + 78, t);
            if (!s[1].isEmpty()) {
                card(root, s[1], null, 90, y + 88, 150, y + 130, t);
                card(root, s[2], null, 152, y + 88, 240, y + 130, t);
                card(root, s[3], null, 270, y + 88, 560, y + 130, t);
                for (int k = 0; k < 3; k++) card(root, null, "매장 이미지", 50 + k * 400, y + 160, 440 + k * 400, y + 550, t);
                if (s.length > 4) slots(root, s, y, t);
                else card(root, "최대 12명 예약 가능", null, 90, y + 600, 380, y + 642, t);
                card(root, "점심 저녁 동일가 1 - 5만원", null, 90, y + 660, 480, y + 702, t);
            }
            y += 900;
        }
        if (exact) card(root, "송도갈비 송파가락점과 비슷한 이런 맛집은 어때요?", null, 50, y, 1100, y + 60, () -> { });
        return root;
    }

    void tapShop(String name) {
        ev.add("누름 '" + name + "'");
        if (pickList().length > 0) shop = name;
        else if (!name.equals("문정송도갈비")) {
            go("home", 700);
            return;
        }
        reset();
        if (liar) full = shop.equals("육즙가득"); // 목록에는 자리가 있다고 나오는데 열어 보면 없음
        go("shop", 700);
    }

    // 1.44 가게 이름 없이 찾은 목록: 별점·업종·인원·시간 단추가 있는 실제 모양. noslot 원하는 시간은 모두 없음(30분 앞은 있음) · nodate 주소의 날짜를 안 받아 시간 단추가 없음 · empty 그런 가게 없음
    public String shop = "문정송도갈비", listTime = "";
    public boolean liar, noslot, nodate, empty;
    static final String[][] PICKS = {{"돌담숯불", "4.8", "(310)", "문정 · 육류,고기요리", "40", "17:00,-,19:30"}, {"한마당갈비", "4.9", "(3)", "문정 · 육류,고기요리", "2", "17:30,T,18:30"},
            {"바다횟집", "4.7", "(88)", "문정 · 해물,생선요리", "20", "17:30,T,18:30"}, {"문정송도갈비", "4.5", "(275)", "문정 · 육류,고기요리", "12", "17:30,T,18:30"},
            {"강남고기방", "4.9", "(900)", "강남 · 육류,고기요리", "30", "17:30,T,18:30"}, {"육즙가득", "4.6", "(120)", "문정 · 소고기구이", "60", "17:30,T,-"}};

    String[][] pickList() {
        for (String[] p : PICKS) if (!p[0].equals("문정송도갈비") && q.replace(" ", "").contains(p[0])) return new String[][]{p}; // 이름으로 찾음
        if (!q.matches(".*(고기|고깃집|갈비집).*") && !q.matches("문정(역|동)?")) return new String[0][];
        return empty ? new String[0][] : PICKS;
    }

    private void slots(AccessibilityNodeInfo root, String[] s, int y, Runnable t) {
        card(root, "최대 " + s[4] + "명 예약 가능", null, 90, y + 600, 380, y + 642, t);
        if (listTime.isEmpty() || nodate) return;
        int k = 0;
        for (String w : s[5].split(",")) {
            String at = w.equals("T") || w.equals("-") ? listTime : w;
            int h = Integer.parseInt(at.substring(0, 2));
            AccessibilityNodeInfo b = btn(root, (h < 12 ? "오전 " : "오후 ") + (h > 12 ? h - 12 : h) + ":" + at.substring(3), null, 90 + k * 260, y + 720, 330 + k * 260, y + 800, t);
            b.off = w.equals("-") || noslot && w.equals("T");
            k++;
        }
    }

    AccessibilityNodeInfo shop(AccessibilityNodeInfo root) {
        int x = 10;
        for (String w : new String[]{"뒤로", "홈", "검색", "북마크", "공유"}) {
            btn(root, null, w, x, 50, x + 80, 130, () -> {
                if (w.equals("뒤로")) go("results", 300);
            });
            x += w.equals("홈") ? 700 : 120;
        }
        for (int k = 1; k <= 3; k++) {
            AccessibilityNodeInfo g = btn(root, null, "매장 사진 " + k + " 보기", 20 + (k - 1) * 410, 160, 420 + (k - 1) * 410, 560, () -> { });
            AccessibilityNodeInfo im = n(null, "매장 사진 " + k, 20 + (k - 1) * 410, 160, 420 + (k - 1) * 410, 560);
            im.cls = "android.widget.Image";
            im.ex.putString("AccessibilityNodeInfo.targetUrl", "https://image.toast.com/aaaaaqx/catchtable/shopinfo/s" + REF + "/m/7jb1wtoizyrw4cgzhu92w_248191517450.jpg");
            g.add(im);
        }
        root.add(n(shop, null, 40, 600, 500, 660));
        btn(root, "비교 담기", null, 850, 600, 1010, 660, () -> { });
        btn(root, null, "전화", 1050, 600, 1130, 660, () -> { });
        btn(root, "4.5 리뷰 275개", null, 40, 680, 400, 730, () -> { });
        root.add(n("문정", null, 420, 680, 500, 730));
        root.add(n("육류,고기요리", null, 520, 680, 760, 730));
        btn(root, "8호선 문정역에서 215m", null, 80, 760, 500, 810, () -> { });
        root.add(n("최대 12명 예약", null, 40, 830, 300, 880));
        root.add(n("지금 " + (2 + System.currentTimeMillis() / 1500 % 7) + "명이 보고 있어요", null, 340, 830, 800, 880));
        x = 20;
        for (String w : new String[]{"홈", "메뉴", "사진 41", "리뷰 275", "매장정보", "커뮤니티"}) {
            btn(root, w, null, x, 980, x + 180, 1060, () -> { });
            x += 200;
        }
        if (chip) btn(root, day.getMonthValue() + "." + day.getDayOfMonth() + " (" + "월화수목금토일".charAt(day.getDayOfWeek().getValue() - 1) + ") · " + people + "명", null, 40, 1200, 420, 1280, () -> {
            ev.add("요약 칸 누름");
            timesAt = System.currentTimeMillis() + 500 + net;
            go("sheet", 500);
        });
        btn(root, "전화", null, 40, 1830, 200, 1930, () -> ev.add("전화 단추 누름"));
        btn(root, "예약하기", null, 240, 1830, 1200, 1930, () -> {
            ev.add("예약하기 누름");
            timesAt = System.currentTimeMillis() + 500 + net;
            go("sheet", 500);
        });
        return root;
    }

    AccessibilityNodeInfo sheet(AccessibilityNodeInfo root) {
        if (wing) return wingSheet(root);
        root.kids.clear();
        AccessibilityNodeInfo back = btn(root, null, null, 0, 160, W, H, () -> { });
        YearMonth ym = YearMonth.from(day);
        btn(back, "오늘", null, 400, 200, 470, 260, () -> pickDay(LocalDate.now()));
        btn(back, null, "Previous page", 480, 200, 560, 260, () -> { });
        btn(back, ym.getYear() + "년 " + ym.getMonthValue() + "월", null, 570, 200, 760, 260, () -> { });
        btn(back, null, "Next page", 770, 200, 850, 260, () -> { });
        LocalDate d = ym.atDay(1);
        d = d.minusDays(d.getDayOfWeek().getValue() % 7);
        for (int i = 0; i < 42; i++, d = d.plusDays(1)) {
            final LocalDate dd = d;
            int l = 120 + i % 7 * 150, t = 300 + i / 7 * 100;
            String w = "월화수목금토일".charAt(d.getDayOfWeek().getValue() - 1) + "요일, " + d.getMonthValue() + "월 " + d.getDayOfMonth() + ", " + d.getYear();
            AccessibilityNodeInfo c = btn(back, "" + d.getDayOfMonth(), d.equals(LocalDate.now()) ? "오늘, " + w : w, l, t, l + 90, t + 80, () -> pickDay(dd));
            c.sel = d.equals(day) && !mute;
            c.off = d.isBefore(LocalDate.now());
            c.click = !c.off;
        }
        AccessibilityNodeInfo line = back;
        for (int k = 1; k <= (row ? 12 : 8); k++) {
            final int kk = k;
            int l = row ? 45 + (k - 1) * 142 - peopleOff : 60 + (k - 1) * 145;
            if (row && (l + 130 < 40 || l > W - 40)) continue;
            AccessibilityNodeInfo r = btn(back, null, null, Math.max(0, l), 960, Math.min(W, l + 130), 1060, () -> {
                if (slip) {
                    slip = false;
                    people = kk + 1;
                    ev.add("미끄러져 인원 " + people + "명이 눌림");
                    return;
                }
                if (people != kk) { // 이미 골라진 것을 또 누르면 아무 일도 없다 (영상)
                    timesAt = System.currentTimeMillis() + net / 2;
                    if (!race2 && !race3) stale = false;
                }
                people = kk;
                ev.add("인원 " + kk + "명");
            });
            r.checkable = !mute;
            r.checked = !mute && people == k;
            r.cls = "android.widget.RadioButton";
            back.add(n("" + k, null, l + 40, 990, l + 62, 1030));
            back.add(n("명", null, l + 62, 990, l + 92, 1030));
        }
        if (System.currentTimeMillis() >= timesAt) {
            int l = 60;
            if (day.equals(LocalDate.now())) back.add(n("당일 예약은 전화로 확인해주세요", null, 400, 1200, 860, 1250));
            else if (row) {
                line = n(null, null, 0, 1150, W, 1250);
                line.scroll = true;
                line.on = a -> (a == 4096 || a == 8192) && slide(1200, a == 4096 ? 900 : -900);
                back.add(line);
                int k = -1;
                for (String t : ROW.split(",")) {
                    if (full && t.equals("오후 6:00")) continue;
                    int x = 45 + ++k * 215 - timeOff;
                    if (x + 190 < 10 || x > W - 10) continue;
                    btn(line, t, null, Math.max(0, x), 1160, Math.min(W, x + 190), 1240, () -> {
                        picked = t;
                        ev.add("시간 " + t);
                        go(apply ? "apply" : rel().matches("오늘|내일") ? "visit" : "formload", 300 + net);
                    });
                }
            } else for (String t : (full ? "오전 11:30,오후 12:00,오후 2:00,오후 2:30" : "오전 11:30,오후 12:00,오후 12:30,오후 1:00,오후 1:30,오후 2:00").split(",")) {
                btn(back, t, null, l, 1160, l + 180, 1240, () -> {
                    picked = t;
                    ev.add("시간 " + t);
                    go(apply ? "apply" : rel().matches("오늘|내일") ? "visit" : "formload", 300 + net); // 실제 사이트: 며칠 뒤 예약은 확인 창 없이 바로 신청서
                });
                l += 195;
            }
        }
        btn(back, "닫기", null, 60, 1840, 1180, 1940, () -> {
            ev.add("예약 창을 닫음");
            go("shop", 300);
        });
        return root;
    }

    void pickDay(LocalDate d) {
        if (!d.equals(day)) timesAt = System.currentTimeMillis() + net / 2;
        day = d;
        ev.add("날짜 " + d);
    }

    String rel() {
        long k = java.time.temporal.ChronoUnit.DAYS.between(LocalDate.now(), day);
        return k == 0 ? "오늘" : k == 1 ? "내일" : day.getMonthValue() + "월 " + day.getDayOfMonth() + "일";
    }

    String when() {
        return day.getMonthValue() + "." + day.getDayOfMonth() + "(" + "월화수목금토일".charAt(day.getDayOfWeek().getValue() - 1) + ") " + picked + " " + people + "명";
    }

    // 1.44 (기록 2026-12-23 22:29:13~48) 레스토랑이 확인해 주는 가게: 시간을 고르면 뒤의 가게 화면은 그대로 읽히고 '예약 신청' 단추가 든 창이 뜬 뒤에 신청서가 나온다. 신청서의 마지막 단추도 '예약 신청'
    public boolean apply;

    AccessibilityNodeInfo applyWin(AccessibilityNodeInfo root) {
        shop(root);
        root.add(n("레스토랑의 확인이 필요한 예약이에요", null, 60, 1500, 900, 1560));
        root.add(n("확인 후 예약이 확정돼요", null, 60, 1580, 900, 1630));
        btn(root, "닫기", null, 60, 1840, 600, 1940, () -> go("sheet", 300));
        btn(root, "예약 신청", null, 640, 1840, 1180, 1940, () -> {
            ev.add("창의 '예약 신청' 누름");
            go("formload", 300);
        });
        return root;
    }

    AccessibilityNodeInfo visit(AccessibilityNodeInfo root) {
        root.kids.clear();
        AccessibilityNodeInfo b = btn(root, null, null, 0, 500, W, H, () -> { });
        b.add(n(null, rel() + " 방문이 맞으신가요?", 0, 700, W, H));
        b.add(n(rel() + " 방문이 맞으신가요?", null, 60, 740, 600, 790));
        b.add(n("방문 일정을 다시 한번 확인해 주세요.", null, 60, 820, 900, 860));
        b.add(n(shop, null, 100, 960, 600, 1020));
        b.add(n("문정 · 육류,고기요리", null, 100, 1030, 600, 1070));
        b.add(n(day.getMonthValue() + "." + day.getDayOfMonth() + "(" + "월화수목금토일".charAt(day.getDayOfWeek().getValue() - 1) + ")", null, 330, 1160, 480, 1200)).ghost = lost.contains("d");
        b.add(n(picked, null, 540, 1160, 680, 1200)).ghost = lost.contains("t");
        b.add(n("" + (stale ? 2 : people), null, 740, 1160, 760, 1200)).ghost = lost.contains("p");
        b.add(n("명", null, 760, 1160, 790, 1200)).ghost = lost.contains("p");
        b.add(n("당일취소 및 노쇼는 레스토랑뿐만 아니라 다른 고객님께도 피해가 될 수 있으므로 신중히 예약 부탁드립니다 :)", null, 60, 1300, 1180, 1380));
        btn(b, "취소", null, 60, 1840, 600, 1940, () -> {
            ev.add("방문 확인에서 취소");
            race2 = false;
            go("sheet", 300);
        });
        btn(b, "확인", null, 640, 1840, 1180, 1940, () -> {
            if (shy) {
                ev.add("[확인]이 안 먹힘");
                return;
            }
            if (stale) ev.add("2명으로 확인함!");
            ev.add("방문 확인");
            go("formload", 300);
        }).ghost = lost.contains("k");
        return root;
    }

    AccessibilityNodeInfo form(AccessibilityNodeInfo root) {
        if (page.equals("sure")) root.kids.clear();
        else {
            int left = (int) (420 - (System.currentTimeMillis() - formAt) / 1000);
            btn(root, null, "닫기", 1140, 50, 1220, 130, () -> {
                ev.add("신청서를 닫음!");
                go("my", 500);
            });
            root.add(n(shop, null, 420, 60, 820, 120));
            root.add(n("7분간 예약 찜! 시간 내 예약을 완료해주세요.", null, 700, 150, 1130, 200));
            root.add(n(String.format("%02d", left / 60), null, 560, 150, 600, 200));
            root.add(n(String.format("%02d", left % 60), null, 620, 150, 660, 200));
            int y = 240 - off;
            y = line(root, "예약 정보", y);
            if (y - 80 > 220) btn(root, "더보기", null, 1040, y - 80, 1180, y - 30, () -> { });
            y = line(root, rel() + " (" + "월화수목금토일".charAt(day.getDayOfWeek().getValue() - 1) + ") · " + picked.replace(":00", "시").replaceAll(":(\\d+)", "시 $1분") + " · " + people + "명", y);
            check(root, "다른 사람이 방문해요", y);
            y += 90;
            y = line(root, "방문 목적 *복수 선택 가능", y);
            int x = 60;
            for (String w : new String[]{"생일", "기념일", "데이트", "가족식사"}) {
                if (y > 220 && y < H - 260) btn(root, w, null, x, y, x + 200, y + 70, () -> ev.add("방문 목적 " + w));
                x += 230;
            }
            y += 120;
            if (!nochk) {
                y = line(root, "매장 유의사항", y);
                y = line(root, unsaid ? "확인해주세요." : "[필수] 확인해주세요.", y);
                for (String m : must()) {
                    if (behind && y > 220 && y < H - 260) btn(root, "catchtable_official", null, 24, y - 12, 300, y + 62, () -> ev.add("⚠ 뒤에 깔린 링크를 누름"));
                    if (behind) noteAt = y + off;
                    check(root, m, y);
                    y += 110;
                }
            }
            if (ask) {
                y = line(root, "[필수] 알레르기가 있으면 적어 주세요.", y);
                if (y > 220 && y < H - 260) {
                    AccessibilityNodeInfo e = n(answer, "내용을 입력해주세요.", 60, y, 1180, y + 90);
                    e.cls = "android.widget.EditText";
                    e.edit = e.click = true;
                    e.put = t -> {
                        answer = t;
                        ev.add("답 적음 '" + t + "'");
                    };
                    root.add(e);
                }
                y += 120;
            }
            y = line(root, "고객 요청사항", y);
            y += 700;
            if (behind) {
                for (String m : new String[]{"모두 동의합니다.", PRIVACY, "[선택] 미식 성향 정보 제3자 제공 동의"}) {
                    check(root, m, y);
                    y += 110;
                }
                y = line(root, "결제 대행 서비스 이용약관 고지", y);
                y = line(root, "위 내용을 확인하였으며, 결제에 동의합니다.", y);
            }
            if (agree) {
                check(root, "모두 동의합니다.", y);
                y += 110;
                y = line(root, "[필수] 개인정보 제3자 제공 동의", y);
                y = line(root, "[선택] 마케팅 정보 수신 동의", y);
            }
            y = line(root, "예약 규정", y);
            max = Math.max(0, y + off - (H - 300));
            root.scroll = max > 0; // 실제 웹 화면처럼: 맨 아래면 '앞으로 밀기'가 없다
            if (off < max) root.acts.add(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD);
            if (off > 0) root.acts.add(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD);
            root.on = a -> {
                if (a != 4096 && a != 8192) return false;
                off = Math.max(0, Math.min(max, off + (a == 4096 ? 1 : -1) * (int) (H * 0.8)));
                if (off == max) hole("bottom");
                event.run();
                return true;
            };
            boolean ok = (nochk || on.containsAll(Arrays.asList(must()))) && (!behind || on.contains(PRIVACY)) && (!agree || late || on.contains("모두 동의합니다.")) && (!ask || !answer.isEmpty());
            if (toast > System.currentTimeMillis()) root.add(n("필수 약관에 동의해 주세요.", null, 300, 1500, 900, 1560));
            AccessibilityNodeInfo go = btn(root, pay ? "40,000원 결제하기" : "예약하기", null, 60, 1820, 1180, 1930, () -> {
                if (!ok) {
                    if (behind) { // 실제 사이트: 켜진 단추로 보이고, 눌러도 알림 없이 빠진 칸으로 화면만 올라간다
                        off = Math.max(0, Math.min(max, noteAt - 400));
                        ev.add("신청이 안 됨 — 말없이 빠진 칸으로 화면만 올라감");
                        event.run();
                        return;
                    }
                    ev.add("꺼진 예약하기 누름");
                    return;
                }
                ev.add("신청서의 예약하기 누름");
                hole("press");
                if (agree && late && !on.contains("모두 동의합니다.")) { // 단추는 켜져 있는데 눌러야 알려 주는 모양
                    toast = System.currentTimeMillis() + 2500;
                    ev.add("알림: 필수 약관에 동의해 주세요.");
                    return;
                }
                if (sure) {
                    page = "sure";
                    event.run();
                } else go("saving", 300);
            });
            root.add(n("예약 정보", null, 60, 1740, 230, 1790));
            root.add(n(day.getMonthValue() + "." + day.getDayOfMonth() + "(" + "월화수목금토일".charAt(day.getDayOfWeek().getValue() - 1) + ") · " + picked.replaceAll(" (\\d):", " 0$1:") + " ·", null, 700, 1740, 1080, 1790));
            root.add(n(people + "명", null, 1090, 1740, 1180, 1790));
            go.off = dim && !ok; // 실제 사이트: 회색인데도 꺼진 단추로 읽히지 않는다
            return root;
        }
        AccessibilityNodeInfo b = btn(root, null, null, 0, 0, W, H, () -> { });
        b.add(n("예약을 최종 확정하시겠어요?", null, 200, 800, 1000, 860));
        btn(b, "다시 보지 않기", null, 200, 900, 600, 960, () -> { });
        btn(b, "취소", null, 200, 1100, 600, 1200, () -> go("form", 200));
        btn(b, "예약 확정", null, 640, 1100, 1040, 1200, () -> {
            ev.add("예약 확정 누름");
            go("saving", 300);
        });
        return root;
    }

    int max, noteAt;
    long toast;
    final Map<int[], String> drawn = new LinkedHashMap<>(); // 그림에 그릴 네모 칸 {l, t, r, b} → 글
    String answer = "";

    int line(AccessibilityNodeInfo root, String t, int y) {
        if (y > 220 && y < H - 260) root.add(n(t, null, 60, y, 1000, y + 50));
        return y + 80;
    }

    // ---------- 폰 ----------

    public synchronized AccessibilityNodeInfo root() {
        try {
            Thread.sleep(40);
        } catch (InterruptedException ignored) {
        }
        return shown(build());
    }

    public synchronized List<AccessibilityWindowInfo> windows() {
        AccessibilityWindowInfo w = new AccessibilityWindowInfo();
        w.r = shown(build());
        w.no = w.r.win;
        w.act = true;
        if (holed() && hole.equals("cap")) {
            AccessibilityWindowInfo b = new AccessibilityWindowInfo();
            b.r = build();
            return Arrays.asList(w, b);
        }
        return Collections.singletonList(w);
    }

    public synchronized boolean global(int a) {
        if (a == 1) {
            ev.add("뒤로 (" + page + ")");
            if (page.equals("form")) ev.add("신청서를 닫음!");
            go(mine.has(page) ? mine.back(page) : page.equals("sheet") || page.startsWith("promo") ? "shop" : page.equals("shop") || page.equals("find") ? "results" : page.equals("form") ? "my" : "home", 300);
        }
        return true;
    }

    public synchronized void finger(float x0, float y0, float x1, float y1, long ms) {
        AccessibilityNodeInfo r = build();
        if (Math.abs(y1 - y0) <= 20 && Math.abs(x1 - x0) > 20) {
            sideways((int) x0, (int) y0, (int) x1);
            return;
        }
        if (Math.abs(y1 - y0) > 20 || Math.abs(x1 - x0) > 20) {
            int m = page.equals("form") ? max : page.equals("results") ? (pickList().length > 0 ? 4300 : 2100) : page.equals("mine") ? mine.max : 0;
            boolean first = page.equals("results") && off == 0;
            off = Math.max(0, Math.min(m, off + (int) (y0 - y1)));
            if (hole.equals("nudge")) holeFrom = 0;
            if (first && (hid || low)) off = 2130 - (hid ? 240 : H - 120); // 하필 가게 이름이 막대 밑에 깔린 자리에 멈춘다
            if (page.equals("results")) ev.add("목록을 밀어 가게 줄이 " + (2130 - off) + " 자리");
            event.run();
            return;
        }
        if (mine.dotAt(x0, y0)) return;
        if (next != null) { // 화면이 넘어가는 중에 누른 것은 사라진다
            ev.add("넘어가는 중에 누름 (사라짐)");
            return;
        }
        if (posterUp) {
            boolean x = x0 >= X[0] && x0 <= X[2] && y0 >= X[1] && y0 <= X[3];
            posterUp = !x;
            ev.add(x ? "그림 광고의 X 를 누름" : "⚠ 광고를 누름");
            event.run();
            return;
        }
        if (wing && page.equals("sheet")) {
            if (x0 < SL || x0 > SR) {
                ev.add("⚠ 창 밖 회색을 누름 (" + (int) x0 + ")");
                return;
            }
            int at = ((int) x0 - SL - 24 + timeOff) / 118;
            if (unlisted && y0 >= 1160 && y0 < 1240 && at >= 0 && at < WROW.split(",").length) {
                pickTime(WROW.split(",")[at]);
                event.run();
                return;
            }
        }
        AccessibilityNodeInfo hit = null;
        ArrayDeque<AccessibilityNodeInfo> st = new ArrayDeque<>();
        st.push(r);
        while (!st.isEmpty()) {
            AccessibilityNodeInfo n = st.poll();
            if ((n.click || cards.containsKey(n)) && n.b.contains((int) x0, (int) y0)) hit = n;
            st.addAll(n.kids);
        }
        if (hit == null) return;
        if (hid && page.equals("results") && y0 < 310 && cards.containsKey(hit)) return; // 위쪽 줄이 가로챔
        if (low && page.equals("results") && y0 >= H - 150) for (AccessibilityNodeInfo t : tabs) if (t.b.contains((int) x0, (int) y0) && r.kids.contains(t)) hit = t;
        if (cards.containsKey(hit)) cards.get(hit).run();
        else if (!hit.off || hit.text != null && hit.text.contains("예약")) hit.performAction(16);
        event.run();
    }
}
