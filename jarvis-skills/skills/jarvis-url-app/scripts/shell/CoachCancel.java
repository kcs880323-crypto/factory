package app.jarvis.urlapp;

import app.jarvis.urlapp.CoachStep.Cell;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 1.36 식당 예약 취소를 폰이 직접 끝까지 한다 (안드로이드 없이 시험 가능).
 * 찰스님 기록(2026-12-23 12:53): 예약은 됐는데 '취소해줘'에는 예약 목록의 카드를 세 번 눌러도 열리지 않아 멈췄다 — "예약은 하는데 취소를못하네".
 * 차례: 예약 목록을 주소로 새로 열기 → 그 가게·날짜의 카드 → 상세의 [취소] → '예약을 취소하시겠어요?' 창 → 확인 카드 한 장 → [예약 취소] → 취소 사유 → [선택 완료] → 취소된 화면까지 확인.
 * 되돌릴 수 없는 누르기(FINAL)는 확인 카드에서 승인받은 뒤(Mem.ok)에만 나온다. 취소 수수료가 새로 결제되는 예약은 누르지 않고 찰스님께 넘긴다.
 * 캐치테이블·네이버 예약의 순서와 단추 이름은 두 사이트의 코드에서 확인한 것 (2026-12-23).
 */
final class CoachCancel {
    private CoachCancel() {
    }

    // 다음에 할 일
    static final String OPEN = "open", SHOW = "show", TAP = "tap", PICK = "pick", FILL = "fill", CARD = "card", FINAL = "final", DOWN = "down", BACK = "back", WAIT = "wait",
            HELP = "help", WHICH = "which", END = "end";
    // 끝난 까닭
    static final String DONE = "done", ALREADY = "already", GONE = "gone", FEE = "fee", LOGIN = "login", FAILED = "failed", STUCK = "stuck", UNSURE = "unsure";

    static final class Move {
        final String kind, why;
        final int cell;
        double fx = 0.5, fy = 0.5; // TAP: 칸 안의 어디를
        int level;      // FINAL: 1 다음 창을 여는 것 · 2 정말 취소되는 것
        boolean fresh;  // OPEN: 앱을 처음 화면부터 새로

        Move(String kind, int cell, String why) {
            this.kind = kind;
            this.cell = cell;
            this.why = why;
        }
    }

    /** 예약 목록의 한 줄. */
    static final class Item {
        int cell = -1, top;
        final List<Integer> alts = new ArrayList<>();
        String name = "", time = "", all = "", app = ""; // app: 기록에서 온 것이면 catch|naver
        LocalDate date;
        int people;

        String key() {
            return flat(name) + "|" + date + "|" + time;
        }

        CoachBook.Req req() {
            CoachBook.Req t = new CoachBook.Req();
            t.place = t.now = name;
            t.date = date == null ? "" : date.toString();
            t.time = time;
            t.people = people;
            return t;
        }

        String label() {
            return (name.isEmpty() ? "" : "「" + name + "」 ") + CoachBook.when(req());
        }
    }

    /** 앱 하나에서 취소하는 동안의 기억. */
    static final class Mem {
        int opens, fresh, hits, downs, backs, asks, finals, helps, covers, tabs, checks, picks;
        int optY = -1, moves, redo; // 1.44 까닭 칸의 자리(창이 멈췄는지) · 기다린 번 · 엉뚱한 까닭을 다시 고른 번 // picks 취소 사유를 고른 횟수
        boolean ok;     // 확인 카드에서 승인받음
        boolean listed, detail, filled, scrolled;
        String code = "", text = "", note = "", warn = "", line = "", waitWhy = "", bottom = "", before = "", ref = "", reason = "", tel = "", tapped = "";
        long waitAt, askedAt, finalAt;
        final Set<String> skip = new HashSet<>();
        final List<Item> choices = new ArrayList<>();
        Item found;     // 목록에서 연 그 예약 (말씀하지 않은 날짜·시간·인원은 여기서)
        int finalKind;  // 마지막 단추를 누른 창의 종류
        String listLook = ""; // 목록에서 누를 때의 화면
        boolean sure;   // 이 상세 화면이 그 예약인 것을 위쪽 글에서 확인함 (아래로 내려 가게·날짜가 안 보여도)
        int looks;      // 상세 화면에서 [취소]를 찾아 내려 본 횟수
    }

    /** 부탁하신 것에 목록에서 고른 예약의 날짜·시간·인원을 채운 것 (뒤 화면이 그 예약인지 견주고, 카드에 보이려고). */
    static CoachBook.Req whole(CoachBook.Req r, Mem m) {
        Item f = m.found;
        if (f == null) return r;
        CoachBook.Req t = new CoachBook.Req();
        t.place = r.place;
        t.now = f.name.isEmpty() ? r.now : f.name;
        t.date = r.date.isEmpty() && f.date != null ? f.date.toString() : r.date;
        t.time = r.time.isEmpty() ? f.time : r.time;
        t.people = r.people == 0 ? f.people : r.people;
        t.said = r.said;
        t.kind = r.kind;
        t.cancelWhat = r.cancelWhat;
        return t;
    }

    // ---------- 찰스님 말·폰의 기록 ----------

    private static final Pattern SAID = Pattern.compile("(예약\\s?(한|했던|된)?\\s?(거|것|건)?\\s?(를|을|은|는)?\\s?)?(좀\\s?)?(취소|캔슬)[가-힣]*(\\s?(좀|해|해줘|줘|줘요|줄래|주세요|부탁해?|드려요))*");

    /** 취소하라는 말을 뺀 나머지 (가게·날짜·앱 이름). */
    private static final Pattern TWO = Pattern.compile("^(.*?취소)\\s?(?:좀\\s?)?(?:하고\\s?나서|하고서|하고|한\\s?(?:다음|뒤|후)에?|시키고|해\\s?주고|해\\s?(?:줘|주세요)[.,]?\\s?그리고)[,\\s]*(.*(?:예약|잡아).*)$");

    /** 1.44 '예약 취소하고 … 예약해 줘' → {취소할 말, 이어서 할 예약}. 한 가지 일이면 null. (기록 20:58: 뒤의 예약 부탁을 잊어버림) */
    static String[] split(String text) {
        Matcher m = TWO.matcher(text == null ? "" : text.replaceAll("\\s+", " ").trim());
        if (!m.matches() || Pattern.compile("예약.{0,6}취소|예약하지").matcher(m.group(2)).find()) return null;
        String h = m.group(1).trim();
        return new String[]{(h.contains("예약") ? h : h.replaceAll("취소$", "예약 취소")) + "해 줘", m.group(2).trim()};
    }

    static String plain(String text) {
        return (text == null ? "" : SAID.matcher(text).replaceAll(" ")).replaceAll("\\s+", " ").trim();
    }

    /** 폰의 예약 기록 하나 → 고를 줄 하나. */
    static Item item(CoachPc.Booking b) {
        Item x = new Item();
        b.fill();
        x.name = b.place;
        x.time = b.time;
        x.people = b.people;
        x.app = b.app;
        x.all = b.label;
        try {
            x.date = b.date.isEmpty() ? null : LocalDate.parse(b.date);
        } catch (DateTimeException ignored) {
            // 날짜를 모르는 기록
        }
        return x;
    }

    /** "\n1) …\n2) …" (여섯 개까지). */
    static String lines(List<Item> l) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < l.size() && i < 6; i++) b.append("\n").append(i + 1).append(") ").append(l.get(i).label());
        return b.toString();
    }

    // ---------- 글 읽기 ----------

    static String flat(String s) {
        return s == null ? "" : s.replaceAll("[^\\p{L}\\p{N}]+", "").toLowerCase(java.util.Locale.ROOT);
    }

    private static final Pattern DATE = Pattern.compile("(20\\d{2}) ?[.\\-/년] ?(\\d{1,2}) ?[.\\-/월] ?(\\d{1,2})(?: ?일|\\.)?|(?<!\\d)(\\d{1,2}) ?월 ?(\\d{1,2}) ?일|(?<![\\d.])(\\d{1,2}) ?[./] ?(\\d{1,2})\\.? ?(?=\\( ?[월화수목금토일] ?\\))");
    private static final Pattern NEAR = Pattern.compile("(?<![가-힣])(오늘|내일|모레)(?= ?(\\(|오전|오후|\\d{1,2}:|\\d{1,2}시))");
    private static final Pattern CLOCK = Pattern.compile("(오전|오후|AM|PM)? ?(?<!\\d)(\\d{1,2})(?::(\\d{2})(?!\\d)| ?시(?: ?(\\d{1,2}) ?분| ?(반))?)", Pattern.CASE_INSENSITIVE);
    private static final Pattern PEOPLE = Pattern.compile("(?<!\\d)(\\d{1,2}) ?명(?! ?(이 ?보고|예약 ?가능))");

    /** 글 속의 날짜들 (해가 없으면 가까운 날로). */
    static List<LocalDate> dates(String s, LocalDate today) {
        List<LocalDate> out = new ArrayList<>();
        Matcher m = DATE.matcher(s == null ? "" : s);
        while (m.find()) {
            try {
                LocalDate d;
                if (m.group(1) != null) d = LocalDate.of(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)), Integer.parseInt(m.group(3)));
                else {
                    int mo = Integer.parseInt(m.group(4) != null ? m.group(4) : m.group(6)), da = Integer.parseInt(m.group(5) != null ? m.group(5) : m.group(7));
                    d = LocalDate.of(today.getYear(), mo, da);
                    if (d.isBefore(today.minusDays(180))) d = d.plusYears(1);
                    else if (d.isAfter(today.plusDays(200))) d = d.minusYears(1);
                }
                out.add(d);
            } catch (DateTimeException ignored) {
                // 날짜가 아닌 숫자
            }
        }
        m = NEAR.matcher(s == null ? "" : s);
        while (m.find()) out.add(today.plusDays(m.group(1).equals("오늘") ? 0 : m.group(1).equals("내일") ? 1 : 2));
        return out;
    }

    static List<String> clocks(String s) {
        List<String> out = new ArrayList<>();
        Matcher m = CLOCK.matcher(s == null ? "" : s);
        while (m.find()) {
            int h = Integer.parseInt(m.group(2)), mi = m.group(3) != null ? Integer.parseInt(m.group(3)) : m.group(4) != null ? Integer.parseInt(m.group(4)) : m.group(5) != null ? 30 : 0;
            if (h > 24 || mi > 59) continue;
            String a = m.group(1) == null ? "" : m.group(1).toUpperCase(java.util.Locale.ROOT);
            if (a.equals("오후") || a.equals("PM") || a.isEmpty() && h >= 1 && h <= 9) h = h < 12 ? h + 12 : h;
            else if ((a.equals("오전") || a.equals("AM")) && h == 12) h = 0;
            out.add((h < 10 ? "0" : "") + h + ":" + (mi < 10 ? "0" : "") + mi);
        }
        return out;
    }

    static List<Integer> heads(String s) {
        List<Integer> out = new ArrayList<>();
        Matcher m = PEOPLE.matcher(s == null ? "" : s);
        while (m.find()) out.add(Integer.parseInt(m.group(1)));
        return out;
    }

    private static String join(List<Cell> c, int from, int to) {
        StringBuilder b = new StringBuilder();
        for (int i = Math.max(0, from); i < Math.min(to, c.size()); i++) if (!c.get(i).s().isEmpty() && !c.get(i).edit) b.append(c.get(i).s()).append(" | ");
        return b.toString();
    }

    private static boolean has(List<Cell> c, Pattern p) {
        return at(c, p, 0) >= 0;
    }

    private static int at(List<Cell> c, Pattern p, int from) {
        for (int i = Math.max(0, from); i < c.size(); i++) if (!c.get(i).edit && p.matcher(c.get(i).s()).matches()) return i;
        return -1;
    }

    private static int last(List<Cell> c, Pattern p, int from) {
        for (int i = c.size() - 1; i >= Math.max(0, from); i--) if (!c.get(i).edit && p.matcher(c.get(i).s()).matches()) return i;
        return -1;
    }

    // ---------- 예약 목록 ----------

    /** 목록의 줄에서 가게 이름이 아닌 글. */
    private static final Pattern TAG = Pattern.compile("D-? ?(\\d+|DAY)( ?예약)?|(오늘|내일|모레|방문|온라인|당일|네이버|나의|내|MY) ?예약|예약( ?(확정|신청|대기|완료|취소|상세|변경|내역|중|승인|요청))?( ?중)?|(방문|이용) ?(예정|완료|전)|취소 ?/? ?노쇼|노쇼|취소( ?완료)?|변경|"
            + "캘린더 ?(추가|연동|에 ?추가)|초대장 ?보내기|(예약 ?)?상세( ?보기)?|확정|대기|리뷰.*|(나의|내) ?알림|빈자리 ?알림|마이 ?다이닝|음식점|식당|레스토랑|한식|일식|중식|양식|카페|이미지|사진|배너.*|.*banner.*|전화|길찾기|공유|더보기|닫기|이전|전체|\\d{1,2} ?명|[\\d.,:~() ]+",
            Pattern.CASE_INSENSITIVE);

    /** '문정송도갈비 문정송도갈비 문정 · 육류,고기요리 ' → 문정송도갈비 (카드 하나를 통째로 읽은 글에서). */
    static String nameIn(String before) {
        String s = before == null ? "" : before.replaceAll("[|]", " ").replaceAll("\\s+", " ").trim();
        for (Matcher m; (m = Pattern.compile("^(" + TAG.pattern() + ") (.+)$", Pattern.CASE_INSENSITIVE).matcher(s)).matches(); ) s = s.substring(m.end(1)).trim();
        String[] w = s.split(" ");
        for (int k = w.length / 2; k >= 1; k--) { // 사진 이름과 제목으로 두 번 읽힌다
            boolean twice = true;
            for (int i = 0; i < k && twice; i++) twice = w[i].equals(w[i + k]);
            if (twice) return String.join(" ", java.util.Arrays.copyOf(w, k));
        }
        int dot = s.indexOf(" · ");
        if (dot > 0) {
            String left = s.substring(0, dot);
            int sp = left.lastIndexOf(' ');
            s = sp > 0 ? left.substring(0, sp) : left; // 이름 뒤의 동네
        }
        return CoachPolicy.cut(s.trim(), 40);
    }

    static List<Item> items(List<Cell> c, int W, int H, LocalDate today) {
        List<Item> out = new ArrayList<>();
        int from = 0;
        for (int i = 0; i < c.size(); i++) {
            Cell x = c.get(i);
            if (x.edit || x.h() > H * 0.6) continue;
            String own = x.s();
            Matcher dm = DATE.matcher(own);
            List<LocalDate> ds = dates(own, today);
            if (ds.isEmpty()) continue;
            Item it = new Item();
            it.date = ds.get(0);
            it.top = x.t;
            String before = dm.find() ? own.substring(0, dm.start()) : own.replaceAll("(오늘|내일|모레).*$", "");
            String one = nameIn(before);
            if (one.replaceAll("[^가-힣A-Za-z]", "").length() >= 2 && !TAG.matcher(one).matches()) { // 카드 하나가 한 글로
                it.cell = i;
                it.name = one;
                it.all = own;
            } else {
                int box = -1;
                for (int a = x.up, n = 0; a >= 0 && n < 6; a = c.get(a).up, n++) {
                    Cell y = c.get(a);
                    if (y.click && y.h() < H * 0.5 && y.h() > x.h() * 1.6 && y.w() > W * 0.25) {
                        box = a;
                        break;
                    }
                }
                StringBuilder b = new StringBuilder();
                int name = -1;
                for (int k = box >= 0 ? box : from; k < c.size(); k++) {
                    Cell y = c.get(k);
                    if (y.edit || y.s().isEmpty()) continue;
                    boolean in = box >= 0 ? y.cx() >= c.get(box).l && y.cx() < c.get(box).r && y.cy() >= c.get(box).t && y.cy() < c.get(box).b
                            : y.b > x.t - H * 0.18 && y.t < x.b + H * 0.07 && Math.min(y.r, x.r + W / 3) - Math.max(y.l, x.l - W / 3) > 0;
                    if (!in) {
                        if (k > i && box < 0) break;
                        continue;
                    }
                    if (k > i && box < 0 && !dates(y.s(), today).isEmpty()) break; // 다음 예약
                    b.append(y.s()).append(" ");
                    String nm = nameIn(y.s());
                    if (name < 0 && k != i && nm.replaceAll("[^가-힣A-Za-z]", "").length() >= 2 && !TAG.matcher(nm).matches() && nm.indexOf(" · ") < 0 && clocks(nm).isEmpty()) {
                        name = k;
                        it.name = nm;
                    }
                }
                it.all = b.length() == 0 ? own : b.toString();
                it.cell = box >= 0 ? box : name >= 0 ? name : i;
                if (name >= 0 && name != it.cell) it.alts.add(name);
                if (it.cell != i) it.alts.add(i);
            }
            List<String> t = clocks(it.all.replaceAll(DATE.pattern(), " "));
            if (!t.isEmpty()) it.time = t.get(0);
            List<Integer> p = heads(it.all);
            if (!p.isEmpty()) it.people = p.get(0);
            from = i + 1;
            Item twin = null;
            for (Item o : out) if (o.date.equals(it.date) && Math.abs(o.top - it.top) < H * 0.2 && (o.name.isEmpty() || it.name.isEmpty() || sameShop(o.name, it.name)) && (o.time.isEmpty() || it.time.isEmpty() || o.time.equals(it.time))) twin = o;
            if (twin == null) out.add(it);
            else { // 감싼 칸과 그 안의 글이 따로 읽힌 같은 예약
                if (twin.name.isEmpty()) twin.name = it.name;
                if (twin.time.isEmpty()) twin.time = it.time;
                if (twin.people == 0) twin.people = it.people;
                if (it.cell != twin.cell) twin.alts.add(it.cell);
                twin.all += " " + it.all;
            }
        }
        return out;
    }

    static boolean sameShop(String a, String b) {
        String x = flat(a), y = flat(b);
        if (x.isEmpty() || y.isEmpty()) return false;
        return x.contains(y) || y.contains(x) || CoachMemo.same(a, b);
    }

    /** 0 아님 · 1 가게만 맞음(날짜를 못 읽음) · 2 가게·날짜 · 3 시간까지. 말하지 않은 것은 맞는 것으로 본다. */
    static int fits(CoachBook.Req r, Item x, LocalDate today) {
        if (x.date != null && x.date.isBefore(today)) return 0;
        boolean shop = r.place.isEmpty() || sameShop(x.name, r.place) || flat(x.all).contains(flat(r.place)) || !r.now.isEmpty() && sameShop(x.name, r.now);
        if (!shop || !r.date.isEmpty() && x.date != null && !r.date.equals(x.date.toString())) return 0;
        if (r.date.isEmpty() && r.place.isEmpty()) return 2;
        return x.date == null ? 1 : !r.time.isEmpty() && r.time.equals(x.time) ? 3 : 2;
    }

    /** 부탁하신 예약일 수 있는 것들 (가장 잘 맞는 것끼리만). */
    static List<Item> fit(CoachBook.Req r, List<Item> all, Mem m, LocalDate today) {
        List<Item> out = new ArrayList<>();
        int best = 1;
        for (Item x : all) {
            int f = m.skip.contains(x.key()) ? 0 : fits(r, x, today);
            if (f < best) continue;
            if (f > best) out.clear();
            best = f;
            out.add(x);
        }
        return out;
    }

    // ---------- 화면 알아보기 ----------

    static final Pattern WORKING = Pattern.compile("취소(하는| ?처리) ?중(입니다|이에요)?");
    private static final Pattern BUSY = Pattern.compile("예약을? ?(진행|처리|변경) ?중(입니다|이에요).*"), COVER = Pattern.compile("예약을 ?(완료|변경)했습니다\\.?"), DRAWER = Pattern.compile("예약이 ?(완료|변경)되었습니다\\.?");
    private static final Pattern PLANNED = Pattern.compile("(방문|이용) ?예정( ?\\d+)?"), VISITED = Pattern.compile("(방문|이용) ?완료( ?\\d+)?"), DROPPED = Pattern.compile("취소 ?[/·]? ?노쇼( ?\\d+)?|취소( ?내역)?|취소된 ?예약");
    private static final Pattern MINE = Pattern.compile("(나의|내|MY) ?예약( ?내역)?|예약 ?내역|예약 ?[·,/] ?주문|예약 ?목록", Pattern.CASE_INSENSITIVE);
    private static final Pattern TAB = Pattern.compile("마이 ?다이닝|MY ?다이닝|예약 ?내역", Pattern.CASE_INSENSITIVE);
    private static final Pattern UNDO = Pattern.compile("(예약 ?)?취소"), ALTER = Pattern.compile("(예약 ?)?변경"), UNDO_BIG = Pattern.compile("예약 ?취소( ?하기)?");
    private static final Pattern REASON = Pattern.compile("취소 ?사유를? ?(선택|골라).{0,10}"), REALLY = Pattern.compile("정말 ?(예약을 ?)?취소하시겠.{0,8}"),
            SURE = Pattern.compile("(이 ?|해당 ?)?예약을? ?취소(하시겠|할까요|하실|를 ?진행하시겠).{0,10}|취소하시겠(어요|습니까)\\??"), RULES = Pattern.compile("취소 ?/? ?환불 ?규정( ?안내)?"), WHY_BOX = Pattern.compile("취소 ?사유.{0,20}|환불 ?(예정 ?)?금액.{0,20}");
    private static final Pattern KEEP = Pattern.compile("예약 ?유지( ?하기)?|아니요?|아니오|닫기|돌아가기|뒤로( ?가기)?|유지( ?하기)?|안 ?할래요|다시 ?생각.{0,8}");
    private static final Pattern GO = Pattern.compile("예약 ?취소( ?하기)?|취소 ?하기|(네|예)[,.]? ?(예약을? ?)?취소.{0,8}|취소할게요"), GO2 = Pattern.compile("네|예|확인"), GO3 = Pattern.compile("취소");
    private static final Pattern NEXT = Pattern.compile("선택 ?완료|완료|다음|확인|취소 ?하기|예약 ?취소( ?하기)?");
    private static final Pattern SIGNIN = Pattern.compile("로그인( ?하기)?|로그인/회원가입|.{0,20}로그인(이 ?필요|해 ?주세요|하고|하시면|후 ?이용).{0,20}|(카카오톡?|네이버|애플|이메일|구글|휴대폰)(로|으로| 계정으로)? ?(로그인|시작하기|계속하기)");
    private static final Pattern CANNOT = Pattern.compile("(이미 ?취소된 ?예약|.{0,60}취소할 ?수 ?(없습니다|없어요)|예약 ?취소 ?불가|.{0,30}취소가 ?불가능.{0,8}|.{0,30}예약 ?취소가 ?어렵습니다.{0,30}|.{0,10}취소 ?(기한|기간|가능 ?시간).{0,8}(만료|지났|지나).{0,40}).{0,80}");
    static final Pattern CANCELLED = Pattern.compile("취소\\s?(가\\s?)?(완료|처리)?\\s?(되었습니다|됐습니다|됐어요|되었어요)|취소\\s?완료(?!\\s?(후|시|되면))|예약\\s?취소됨");

    /** 취소를 묻는 창: {종류 1 처음 묻는 창 · 2 까닭 고르기 · 3 정말 취소 · 4 환불 규정 안내, 제목 자리}. 없으면 null. */
    static int[] window(List<Cell> c) {
        int kind = 0, at = -1;
        for (int i = 0; i < c.size(); i++) {
            String s = c.get(i).s();
            if (s.isEmpty() || c.get(i).edit) continue;
            int k = REALLY.matcher(s).matches() ? 3 : SURE.matcher(s).matches() ? 1 : REASON.matcher(s).matches() ? 2 : 0;
            if (k == 0) continue;
            kind = k;
            at = i;
        }
        if (kind == 0) { // 네이버: 규정 안내 창 (맨 아래 '예약 취소') — 상세 화면의 규정 글과 다른 점은 '예약변경' 단추가 없는 것
            int r = at(c, RULES, 0);
            if (r < 0) r = at(c, WHY_BOX, 0);
            if (r >= 0 && last(c, GO, r + 1) >= 0 && !has(c, ALTER) && Pattern.compile("환불 ?금액|수수료|취소 ?사유").matcher(join(c, 0, c.size())).find()) return new int[]{4, r};
        }
        return kind == 0 ? null : new int[]{kind, at};
    }

    /** 그 창에서 취소로 가는 단추 (없으면 -1). '취소'만 있는 단추는 창을 닫는 것일 수 있어, 그만두는 단추가 따로 있을 때만. */
    static int goButton(List<Cell> c, int kind, int title) {
        if (kind == 2) return last(c, NEXT, title + 1);
        int i = last(c, GO, title + 1);
        if (i < 0) i = last(c, GO, 0) == title ? -1 : last(c, GO, 0);
        if (i >= 0 && i != title) return i;
        i = last(c, GO2, title + 1);
        if (i >= 0) return i;
        return has(c, KEEP) ? last(c, GO3, title + 1) : -1;
    }

    static int keepButton(List<Cell> c) {
        int i = last(c, Pattern.compile("예약 ?유지( ?하기)?"), 0);
        return i >= 0 ? i : last(c, KEEP, 0);
    }

    /** 상세 화면의 [취소] ([변경]과 나란한 것, 또는 '예약취소' 단추). 없으면 -1. */
    static int undoButton(List<Cell> c, int H) {
        for (int i = c.size() - 1; i >= 0; i--) {
            Cell x = c.get(i);
            if (x.edit || !UNDO.matcher(x.s()).matches()) continue;
            for (Cell y : c) if (y != x && ALTER.matcher(y.s()).matches() && Math.abs(y.cy() - x.cy()) <= Math.max(12, Math.max(x.h(), y.h()))) return i;
        }
        for (int i = c.size() - 1; i >= 0; i--) if (c.get(i).click && UNDO_BIG.matcher(c.get(i).s()).matches() && c.get(i).cy() > H * 0.15) return i;
        return -1;
    }

    /** 지금 화면이 덮인 것 없는 예약 목록이고 부탁하신 예약이 거기 하나 보이는지 (그러면 새로 열지 않고 바로 누른다). */
    static boolean onList(CoachBook.Req r, List<Cell> c, int W, int H, LocalDate today) {
        if (!listPage(c) || has(c, COVER) || has(c, DRAWER) || window(c) != null) return false;
        for (Cell x : c) if (BUSY.matcher(x.s()).matches()) return false;
        return fit(r, items(c, W, H, today), new Mem(), today).size() == 1;
    }

    /** 예약한 뒤: 앱의 예약 목록(방문예정)에 그 예약이 있는지. 1 있음 · -1 목록인데 없음 · 0 목록이 아니거나 아직 비어 있음. */
    static int booked(CoachBook.Req r, List<Cell> c, int W, int H, LocalDate today) {
        if (r.date.isEmpty() || !listPage(c)) return 0;
        List<Item> its = items(c, W, H, today);
        for (Item x : its) if (fits(r, x, today) >= 2 && (r.time.isEmpty() || x.time.isEmpty() || x.time.equals(r.time))) return 1;
        return its.isEmpty() ? 0 : -1;
    }

    private static final Pattern EMPTY = Pattern.compile("내 ?주변 ?맛집 ?찾기|(예정된|예약|방문 ?예정).{0,10}(없어요|없습니다|없네요|비어).*");

    /** 1.42 (기록 20:33:02) 예약이 하나도 없을 때 나오는 예약 목록인지. */
    static boolean empty(List<Cell> c) {
        if (!listPage(c)) return false;
        for (Cell x : c) if (EMPTY.matcher(x.s()).matches()) return true;
        return false;
    }

    static boolean listPage(List<Cell> c) {
        return has(c, PLANNED) && (has(c, VISITED) || has(c, DROPPED)) || has(c, MINE);
    }

    /** 화면 위쪽의 제목 글인지 (단추가 아닌). */
    private static int title(List<Cell> c, Pattern p, int H) {
        for (int i = 0; i < c.size(); i++) if (c.get(i).cy() < H * 0.3 && p.matcher(c.get(i).s()).matches()) return i;
        return -1;
    }

    private static final Pattern T_CANCELLED = Pattern.compile("예약 ?취소(됨)?|취소 ?완료|취소된 ?예약(입니다)?|예약이 ?취소(되었습니다|됐습니다|됐어요)\\.?"), T_PAST = Pattern.compile("방문 ?완료|이용 ?완료|노쇼");

    /** 화면의 예약이 부탁하신 것과 맞는지: 1 맞음 · 0 모름 · -1 다름. */
    static final class Look {
        int shop, date, time, people;
        String line = "";

        boolean wrong() {
            return date < 0 || shop < 0 && date <= 0;
        }

        String marks() {
            return "가게 " + mark(shop) + " · 날짜 " + mark(date) + " · 시간 " + mark(time) + " · 인원 " + mark(people);
        }

        private static String mark(int k) {
            return k > 0 ? "✓" : k < 0 ? "❗다름" : "❓";
        }
    }

    static Look look(CoachBook.Req r, List<Cell> c, int from, LocalDate today) {
        Look l = new Look();
        String all = join(c, from, c.size());
        String name = r.now.isEmpty() ? r.place : r.now;
        if (!name.isEmpty()) {
            l.shop = flat(all).contains(flat(name)) || !r.place.isEmpty() && flat(all).contains(flat(r.place)) ? 1 : -1;
            for (int i = Math.max(0, from); l.shop < 0 && i < c.size(); i++) if (c.get(i).s().length() <= 40 && CoachMemo.same(c.get(i).s(), name)) l.shop = 1;
        }
        String day = all.replaceAll("\\d{1,3}(,\\d{3})+ ?원", " ");
        if (!r.date.isEmpty()) {
            List<LocalDate> d = dates(day, today);
            l.date = d.isEmpty() ? 0 : d.contains(LocalDate.parse(r.date)) ? 1 : -1;
        }
        if (!r.time.isEmpty()) {
            List<String> t = clocks(day.replaceAll(DATE.pattern(), " "));
            l.time = t.isEmpty() ? 0 : t.contains(r.time) ? 1 : -1;
        }
        if (r.people > 0) {
            List<Integer> p = heads(day);
            l.people = p.isEmpty() ? 0 : p.contains(r.people) ? 1 : -1;
        }
        for (int i = Math.max(0, from); i < c.size() && l.line.isEmpty(); i++) {
            if (c.get(i).edit || dates(c.get(i).s(), today).isEmpty() || c.get(i).s().length() > 80) continue;
            StringBuilder b = new StringBuilder(c.get(i).s());
            for (int k = i + 1; k < c.size() && k <= i + 5 && (clocks(b.toString().replaceAll(DATE.pattern(), " ")).isEmpty() || heads(b.toString()).isEmpty()); k++) {
                String s = c.get(k).s();
                if (!s.isEmpty() && s.length() <= 14 && (!clocks(s).isEmpty() || !heads(s).isEmpty())) b.append(" · ").append(s);
            }
            l.line = b.toString();
        }
        return l;
    }

    // ---------- 수수료·환불 글 ----------

    private static final Pattern NO_FEE = Pattern.compile("예약금 ?결제가 ?없는 ?예약(입니다)?\\.?|무료 ?취소 ?가능|(취소 ?)?수수료 ?없이 ?취소 ?가능합니다\\.?|예약금이 ?100% ?환불됩니다\\.?|전액 ?환불.{0,10}|취소 ?수수료 ?(0 ?원|없음)");
    private static final Pattern CHARGE = Pattern.compile("(지금 ?취소 ?시,? ?|취소 ?시.{0,24})?(취소 ?)?수수료 ?[|]? ?(가|는|로)? ?([\\d,]+ ?[|]? ?원)? ?[|]? ?(이|가)? ?(결제|부과|청구|발생)(됩니다|돼요|되며|합니다)[^|]{0,30}");
    private static final Pattern LOSS = Pattern.compile("[^|]{0,60}(소멸|환불되지 ?않|\\d{1,2}% ?만|환불 ?불가|위약금)[^|]{0,60}");

    /** 새로 결제되는 취소 수수료 글 (없으면 빈 글). */
    static String charge(String window) {
        String s = window == null ? "" : window;
        if (Pattern.compile("(취소 ?)?수수료 ?없이 ?취소 ?가능").matcher(s).find()) return "";
        Matcher m = CHARGE.matcher(s);
        return m.find() ? m.group().replace("|", "").replaceAll("\\s+", " ").trim() : "";
    }

    static String loss(String window) {
        Matcher m = LOSS.matcher(window == null ? "" : window);
        return m.find() ? m.group().replaceAll("\\s+", " ").trim() : "";
    }

    static String free(String window) {
        Matcher m = NO_FEE.matcher(window == null ? "" : window);
        return m.find() ? m.group().replaceAll("\\s+", " ").trim() : "";
    }

    // ---------- 취소 사유 ----------

    static final String PLAIN = "단순히 마음이 바뀌었어요.";

    /** 찰스님 말에서 취소 사유를 (말씀이 없으면 '단순히 마음이 바뀌었어요'). */
    static String reason(String said) {
        String t = said == null ? "" : said;
        if (Pattern.compile("(다른|딴) ?(식당|가게|데|곳|레스토랑)").matcher(t).find()) return "다른 레스토랑을 예약했어요.";
        if (Pattern.compile("(날짜|시간|요일|일정).{0,8}(바꾸|바꿔|변경|옮기|옮겨|미루|미뤄)|다른 ?(날|시간)|미루|미뤄").matcher(t).find()) return "예약 날짜나 시간을 변경하고 싶어요.";
        return PLAIN;
    }

    private static int option(List<Cell> c, String want, int from) {
        String w = flat(want);
        for (int i = Math.max(0, from); i < c.size(); i++) if (!c.get(i).edit && !w.isEmpty() && flat(c.get(i).s()).equals(w)) return i;
        Pattern p = Pattern.compile(".*(단순|변심|마음이 ?바뀌|개인 ?사정).*");
        for (int i = Math.max(0, from); i < c.size(); i++) if (!c.get(i).edit && c.get(i).s().length() <= 40 && p.matcher(c.get(i).s()).matches()) return i;
        return -1;
    }

    // ---------- 다음에 할 일 ----------

    private static Move hold(Mem m, String why, long max, long now) {
        if (!why.equals(m.waitWhy)) {
            m.waitWhy = why;
            m.waitAt = now;
        }
        return now - m.waitAt > max ? null : new Move(WAIT, -1, why);
    }

    private static Move end(Mem m, String code, String text) {
        m.code = code;
        m.text = text;
        return new Move(END, -1, text);
    }

    private static Move open(Mem m, String why, boolean fresh) {
        m.opens++;
        if (fresh) m.fresh++;
        Move v = new Move(OPEN, -1, why);
        v.fresh = fresh;
        return v;
    }

    /** 다음에 할 일 하나. null = 모르는 화면. now = 지금 시각(ms). */
    static Move next(CoachBook.Req r, List<Cell> c, int W, int H, Mem m, LocalDate today, long now) {
        Move v = decide(r, c, W, H, m, today, now);
        if (v == null || !WAIT.equals(v.kind)) m.waitWhy = "";
        if (v != null && (OPEN.equals(v.kind) || BACK.equals(v.kind) || SHOW.equals(v.kind))) { // 다른 화면으로 간다
            m.sure = m.detail = false;
            m.looks = 0;
        }
        return v;
    }

    private static Move decide(CoachBook.Req r, List<Cell> c, int W, int H, Mem m, LocalDate today, long now) {
        if (c.isEmpty()) return hold(m, "화면이 뜨기를 기다림", 6000, now);
        String all = join(c, 0, c.size());
        String tel = CoachBook.phone(all);
        if (!tel.isEmpty()) m.tel = tel;
        if (WORKING.matcher(all).find()) {
            Move w = hold(m, "취소되는 중", 12_000, now);
            if (w != null) return w;
        }
        int[] win = window(c);
        if (r.pressed >= 1 && m.ok) { // 승인받고 누른 뒤에 앱이 안 된다고 하는지
            for (int i = 0; i < c.size(); i++) {
                String s = c.get(i).s();
                if (c.get(i).edit || s.isEmpty() || !CANNOT.matcher(s).matches() || m.before.contains(s)) continue;
                StringBuilder b = new StringBuilder(s);
                for (int k = i + 1; k < c.size() && k <= i + 4; k++) {
                    String t = c.get(k).s();
                    if (t.isEmpty() || c.get(k).edit) continue;
                    if (c.get(k).click && t.length() <= 8 || t.length() < 8) break;
                    if (b.indexOf(t) < 0 && !m.before.contains(t)) b.append(" ").append(t);
                }
                return end(m, s.startsWith("이미 취소") ? ALREADY : FAILED, CoachPolicy.cut(b.toString(), 160));
            }
        }
        if (r.pressed >= 2 && (win == null || win[0] == 4)) {
            Move a = after(r, c, W, H, m, today, now, all);
            if (a != null) return a;
        }
        if (win != null) return ask(r, c, m, win, today, now);
        if (r.pressed >= 2) return null;

        // 예약 직후의 창이 목록을 덮고 있으면 먼저 치운다 (손가락 누르기를 이 창이 받는다)
        boolean cover = has(c, COVER) && Pattern.compile("초대장|링크로 ?공유|카카오톡으로 ?공유").matcher(all).find(), drawer = has(c, DRAWER);
        if ((cover || drawer) && m.covers < 3) {
            int shut = at(c, Pattern.compile("이전|닫기"), 0);
            if (shut < 0 && drawer) shut = last(c, Pattern.compile("확인"), 0);
            m.covers++;
            if (shut >= 0 && m.covers < 3) return new Move(TAP, shut, "예약 완료 안내 창 닫기 '" + c.get(shut).s() + "'");
            return m.fresh == 0 ? open(m, "안내 창이 목록을 덮고 있음 → 목록을 새로 열기", true) : new Move(BACK, -1, "예약 완료 안내 창 닫기 (뒤로)");
        }
        boolean list = listPage(c);
        if (list && m.fresh == 0) for (Cell x : c) if (BUSY.matcher(x.s()).matches()) { // (기록 12:52:54) '예약을 진행 중입니다'가 목록 위에 남아 있음
            Move w = hold(m, "'진행 중' 표시가 사라지기를 기다림", 2500, now);
            return w != null ? w : open(m, "'진행 중' 표시가 안 사라짐 → 목록을 새로 열기", true);
        }

        int undo = undoButton(c, H);
        if (undo >= 0 && !(list && !items(c, W, H, today).isEmpty() && c.get(undo).cy() < H * 0.3)) return detail(r, c, m, undo, today, now);
        Look here = look(r, c, 0, today);
        if (!list && !here.wrong() && (here.shop > 0 || here.date > 0)) { // 상세 화면인데 취소 단추가 없음
            if (title(c, T_CANCELLED, H) >= 0) return end(m, ALREADY, "앱에 이미 취소된 예약으로 나와요.");
            if (title(c, T_PAST, H) >= 0) return end(m, FAILED, "이미 지난 예약으로 나와요 (" + c.get(title(c, T_PAST, H)).s() + ").");
            if (has(c, Pattern.compile("초대된 ?예약"))) return end(m, FAILED, "다른 분이 한 예약이라 예약하신 분만 취소할 수 있어요.");
        }

        if (!list && m.hits > 0 && (m.listed || !CoachStep.look(c).equals(m.listLook)) && (m.sure || !here.wrong() && here.shop > 0)) return bare(c, m, tel, now); // 카드를 눌러 연 상세 화면인데 [취소]가 안 보임

        List<Item> its = items(c, W, H, today), fit = fit(r, its, m, today);
        boolean exact = false; // 가게와 날짜가 한 줄에 같이 있음 → 어느 화면이든 그 예약이다
        for (Item x : fit) exact |= !r.place.isEmpty() && !r.date.isEmpty() && fits(r, x, today) >= 2;
        if (list || exact) {
            m.listed |= list;
            if (fit.size() == 1) {
                m.found = fit.get(0);
                m.listLook = CoachStep.look(c);
                m.detail = m.sure = false;
                return enter(c, m, m.found, list);
            }
            if (fit.size() > 1) {
                m.choices.clear();
                m.choices.addAll(fit);
                return new Move(WHICH, -1, "맞는 예약이 " + fit.size() + "개");
            }
            int tab = at(c, PLANNED, 0);
            boolean other = false;
            for (Cell x : c) other |= x.on && (VISITED.matcher(x.s()).matches() || DROPPED.matcher(x.s()).matches());
            if (other && tab >= 0 && !c.get(tab).on && m.tabs++ < 2) return new Move(TAP, tab, "'" + c.get(tab).s() + "' 탭");
            Move w = m.scrolled ? null : hold(m, "예약 목록을 읽는 중", its.isEmpty() ? 3000 : 900, now);
            if (w != null) return w;
            String at = CoachStep.look(c);
            if (m.downs < 5 && !at.equals(m.bottom)) {
                m.bottom = at;
                m.downs++;
                m.scrolled = true;
                return new Move(DOWN, -1, "예약 목록 아래쪽 보기");
            }
            List<Item> near = new ArrayList<>(); // 가게는 같은데 날짜가 다른 예약
            for (Item x : its) if (!m.skip.contains(x.key()) && !r.place.isEmpty() && sameShop(x.name, r.place) && (x.date == null || !x.date.isBefore(today))) near.add(x);
            if (!near.isEmpty() && !m.skip.isEmpty() && near.size() == its.size()) near.clear();
            if (!near.isEmpty()) {
                m.choices.clear();
                m.choices.addAll(near);
                return new Move(WHICH, -1, "그 날짜는 없고 같은 가게의 다른 날짜 " + near.size() + "개");
            }
            StringBuilder b = new StringBuilder();
            for (Item x : its) if (x.date != null && !x.date.isBefore(today) && !x.name.isEmpty()) b.append(b.length() == 0 ? "" : ", ").append(x.label());
            return end(m, GONE, b.toString());
        }
        int in = last(c, SIGNIN, 0);
        if (in >= 0 && its.isEmpty()) {
            Move w = hold(m, "로그인 화면인지 보는 중", 1500, now);
            return w != null ? w : end(m, LOGIN, "로그인 필요: " + CoachPolicy.cut(c.get(in).s(), 40));
        }
        int tab = -1;
        for (int i = 0; i < c.size(); i++) if (TAB.matcher(c.get(i).s()).matches() && c.get(i).cy() > H * 0.85) tab = i;
        if (tab >= 0 && m.opens > 0) {
            if (m.tabs++ < 2) return new Move(TAP, tab, "아래 '" + c.get(tab).s() + "' 탭");
        }
        if (CoachStep.sparse(c) || CoachStep.loading(c)) {
            Move w = hold(m, "화면이 뜨기를 기다림", 5000, now);
            if (w != null) return w;
        }
        if (m.opens == 0) return open(m, "예약 목록 열기", false);
        if (m.opens < 3) {
            Move w = hold(m, "예약 목록이 뜨기를 기다림", 2500, now);
            return w != null ? w : open(m, "예약 목록 다시 열기", m.opens == 2);
        }
        return null;
    }

    /** 카드를 연다. 안 열리면 다른 자리 → 주소로 → 목록을 새로 열어 → 그래도 안 되면 한 번 눌러 달라고 부탁하고 이어서. */
    private static Move enter(List<Cell> c, Mem m, Item it, boolean list) {
        String what = CoachPolicy.cut(it.label(), 60);
        m.tapped = it.key();
        int n = m.hits++;
        Move v;
        if (n == 0 || n == 3) v = new Move(TAP, it.cell, "예약 '" + what + "'");
        else if (n == 1) {
            if (!m.ref.isEmpty()) return new Move(SHOW, -1, "예약 번호로 상세 화면 열기");
            v = new Move(TAP, it.alts.isEmpty() ? it.cell : it.alts.get(0), "예약 '" + what + "' (다른 자리)");
            if (it.alts.isEmpty()) {
                v.fx = 0.7;
                v.fy = 0.3;
            }
        } else if (n == 2) return open(m, "눌러도 안 열림 → 목록을 새로 열기", true);
        else if (n == 4) {
            v = new Move(TAP, it.cell, "예약 '" + what + "' (왼쪽)");
            v.fx = 0.2;
        } else if (m.helps++ == 0) return new Move(HELP, it.cell, what);
        else return end(m, STUCK, what);
        return v;
    }

    /** 상세 화면인데 [취소]가 안 보임: 다 뜨기를 기다리고 → 아래로 내려 찾고 → 없으면 그렇다고 (엉뚱한 곳을 누르지 않는다). */
    private static Move bare(List<Cell> c, Mem m, String tel, long now) {
        m.sure = true;
        Move w = m.looks > 0 ? null : hold(m, "상세 화면의 [취소]가 뜨기를 기다림", 2200, now);
        if (w != null) return w;
        String at = CoachStep.look(c);
        if (m.looks < 5 && !at.equals(m.bottom)) {
            m.looks++;
            m.bottom = at;
            return new Move(DOWN, -1, "상세 화면에서 [취소]를 찾아 아래로");
        }
        return end(m, FAILED, "상세 화면에 [취소] 단추가 없어요 (취소 기한이 지났거나 가게에서만 취소할 수 있는 예약일 수 있어요).");
    }

    /** 상세 화면: 그 예약이 맞는지 보고 [취소] (아직 되돌릴 수 있다 — 묻는 창이 뜬다). */
    private static Move detail(CoachBook.Req q, List<Cell> c, Mem m, int undo, LocalDate today, long now) {
        CoachBook.Req r = whole(q, m);
        Look l = look(r, c, 0, today);
        if (!m.sure && l.wrong() && !(r.place.isEmpty() && r.date.isEmpty())) {
            if (!m.tapped.isEmpty()) m.skip.add(m.tapped); // 눌러 연 그 줄은 다시 열지 않는다
            m.tapped = "";
            m.found = null;
            m.hits = 0;
            if (m.backs++ < 3) return m.opens == 0 ? open(m, "다른 예약의 화면 → 예약 목록 열기", false) : new Move(BACK, -1, "다른 예약이라 뒤로 (" + CoachPolicy.cut(l.line, 40) + ")");
            return null;
        }
        m.detail = true;
        if (!l.line.isEmpty()) m.line = l.line;
        if (m.askedAt > 0) {
            Move w = now - m.askedAt < 2600 ? hold(m, "취소 창이 뜨기를 기다림", 2600, now) : null;
            if (w != null) return w;
        }
        if (m.asks >= 3) return end(m, FAILED, "상세 화면의 [" + c.get(undo).s() + "]를 눌러도 취소 창이 열리지 않아요 (취소 기한이 지난 예약일 수 있어요).");
        m.asks++;
        m.askedAt = now;
        return new Move(TAP, undo, "상세 화면의 [" + c.get(undo).s() + "]");
    }

    /** 묻는 창: 읽고 → 확인 카드(한 번) → 승인받은 뒤에만 누른다. */
    private static Move ask(CoachBook.Req q, List<Cell> c, Mem m, int[] win, LocalDate today, long now) {
        CoachBook.Req r = whole(q, m);
        int kind = win[0], from = win[1];
        boolean front = false; // 제목 앞(위)에 가게·일시가 적힌 창도 있어, 제목 뒤에 날짜가 없으면 화면 전체로 본다
        for (int i = from; i < c.size(); i++) front |= !dates(c.get(i).s(), today).isEmpty();
        Look l = look(r, c, front ? from : 0, today);
        String text = join(c, from, c.size());
        if (kind == 1 || kind == 4 || kind == 3) {
            if (!l.line.isEmpty()) m.line = l.line;
            String fee = charge(text);
            if (!fee.isEmpty()) return end(m, FEE, fee);
            String loss = loss(text), free = free(text);
            if (!loss.isEmpty() && kind != 4) m.warn = loss;
            if (!free.isEmpty()) m.note = free;
            boolean wrong = m.detail ? l.date < 0 && l.shop < 0 : l.wrong(); // 그 예약의 상세에서 연 창이면 가게·날짜가 안 적혀 있어도 그 예약이다
            if (!m.ok && wrong && !(r.place.isEmpty() && r.date.isEmpty())) {
                int keep = keepButton(c);
                m.asks = 0;
                if (m.backs++ < 3) return keep >= 0 ? new Move(TAP, keep, "다른 예약의 취소 창이라 그대로 두기") : new Move(BACK, -1, "다른 예약의 취소 창이라 뒤로");
                return null;
            }
        }
        int go = goButton(c, kind, from);
        if (go < 0) return hold(m, "창이 다 뜨기를 기다림", 3000, now);
        if (!m.ok) return new Move(CARD, go, c.get(go).s());
        if (kind == 2) { // 취소 사유
            if (m.reason.isEmpty()) m.reason = reason(r.said);
            int o = option(c, m.reason, from);
            if (o < 0) o = firstOption(c, from, go);
            if (o >= 0 && m.picks == 0) {
                if (m.optY != c.get(o).cy() && m.moves++ < 8) { // 1.44 창이 올라오는 중에 읽은 자리를 누르면 한 칸 아래 까닭('레스토랑에서 취소' → 단추가 '다음')이 골라졌다 → 멈출 때까지
                    m.optY = c.get(o).cy();
                    return new Move(WAIT, -1, "취소 사유 창이 멈추기를 기다림");
                }
                m.picks++;
                return new Move(PICK, o, c.get(o).s());
            }
            if (o >= 0 && m.picks > 0 && m.redo < 2 && c.get(go).s().equals("다음") && !m.reason.contains("레스토랑에서 예약을 취소")) { // 1.44 엉뚱한 까닭이 골라짐 → 다시
                m.redo++;
                Move v = new Move(TAP, o, c.get(o).s() + " (다른 까닭이 골라져서 다시)");
                v.fx = m.redo == 1 ? 0.3 : 0.6;
                return v;
            }
            if (!CoachStep.live(c, go)) {
                Move w = hold(m, "'" + c.get(go).s() + "'가 켜지기를 기다림", m.picks < 4 ? 700 : 1500, now);
                if (w != null) return w;
                if (o >= 0 && m.picks == 3) { // 1.44 글의 왼쪽(동그라미가 그려진 자리)을 손가락으로
                    m.picks++;
                    m.waitWhy = "";
                    Cell x = c.get(o);
                    Move v = new Move(TAP, o, x.s() + " (왼쪽 동그라미 자리)");
                    v.fx = -Math.max(24, x.h() * 0.8) / Math.max(1, x.w());
                    return v;
                }
                if (o >= 0 && m.picks < 3) { // 글을 눌러 안 골라졌으면 그 앞의 동그라미를, 그래도 안 되면 다른 까닭을
                    m.picks++;
                    int ring = m.picks == 2 ? ring(c, o, from) : -1;
                    if (ring < 0) ring = ring(c, firstOption(c, from, go), from);
                    return new Move(PICK, ring >= 0 ? ring : o, c.get(o).s());
                }
                return m.helps++ == 0 ? new Move(HELP, go, REASONS) : end(m, STUCK, REASONS);
            }
        }
        if (kind == 4 && !CoachStep.live(c, go) && !m.filled) for (int i = from; i < c.size(); i++) if (c.get(i).edit) { // 까닭을 적어야 켜지는 창
            m.filled = true;
            return new Move(FILL, i, "개인 사정");
        }
        if (m.finals > 0 && m.finalKind == kind && now - m.finalAt < 1500) {
            Move w = hold(m, "누른 뒤 다음 창을 기다림", 1500, now);
            if (w != null) return w;
        }
        if (m.finals >= 5) return null;
        m.finals++;
        m.finalKind = kind;
        m.finalAt = now;
        m.before = join(c, 0, c.size());
        Move v = new Move(FINAL, go, c.get(go).s());
        v.level = kind == 2 ? c.get(go).s().equals("다음") ? 1 : 2 : kind == 1 && "catch".equals(r.kind) || kind == 4 ? 1 : 2;
        return v;
    }

    static final String REASONS = "취소 사유";

    /** 그 글과 같은 줄의 동그라미(또는 글 없는 누를 칸). 없으면 -1. */
    private static int ring(List<Cell> c, int o, int from) {
        if (o < 0) return -1;
        Cell x = c.get(o);
        int best = -1;
        for (int i = Math.max(0, from); i < c.size(); i++) {
            Cell y = c.get(i);
            if (i == o || y.edit || Math.abs(y.cy() - x.cy()) > Math.max(12, x.h()) || !y.radio && !y.box && !(y.click && y.s().isEmpty() && y.h() < x.h() * 3)) continue;
            if (best < 0 || (y.radio || y.box) && !(c.get(best).radio || c.get(best).box)) best = i;
        }
        return best;
    }

    private static int firstOption(List<Cell> c, int from, int go) {
        for (int i = from + 1; i < go; i++) {
            String s = c.get(i).s();
            if ((c.get(i).radio || c.get(i).click) && s.length() >= 4 && !KEEP.matcher(s).matches() && !s.contains("레스토랑에서 예약을 취소") && !s.contains("가게에서")) return i;
        }
        return -1;
    }

    /** 마지막 단추를 누른 뒤: 취소된 화면이 뜨는지, 아니면 목록을 새로 열어 그 예약이 빠졌는지까지 본다. */
    private static Move after(CoachBook.Req r, List<Cell> c, int W, int H, Mem m, LocalDate today, long now, String all) {
        boolean list = listPage(c);
        List<Item> its = items(c, W, H, today);
        if (!list && title(c, T_CANCELLED, H) >= 0 && undoButton(c, H) < 0) return end(m, DONE, "취소된 화면을 확인했어요.");
        if (count(CANCELLED, all) > count(CANCELLED, m.before)) return end(m, DONE, "취소됐다는 글을 확인했어요.");
        if (list) {
            boolean there = false;
            for (Item x : its) there |= fits(r, x, today) >= 1;
            if (!there) {
                Move w = hold(m, "예약 목록에서 빠졌는지 보는 중", its.isEmpty() ? 2500 : 1000, now);
                return w != null ? w : end(m, DONE, "예약 목록에서 빠진 것을 확인했어요.");
            }
            if (m.checks > 0) {
                Move w = hold(m, "예약 목록이 바뀌는지 보는 중", 4000, now);
                return w != null ? w : end(m, UNSURE, "단추까지 눌렀는데 예약 목록에 아직 남아 있어요.");
            }
        }
        Move w = hold(m, "취소됐는지 보는 중", 3500, now);
        if (w != null) return w;
        if (m.checks++ == 0) return open(m, "취소됐는지 목록에서 확인", false);
        return end(m, UNSURE, "단추까지 눌렀는데 취소됐는지 확인하지 못했어요.");
    }

    private static int count(Pattern p, String s) {
        Matcher m = p.matcher(s == null ? "" : s);
        int n = 0;
        while (m.find()) n++;
        return n;
    }

    // ---------- 카드에 보일 글 ----------

    static String label(CoachBook.Req r) {
        String w = CoachBook.when(r), p = r.now.isEmpty() ? r.place : r.now;
        return p.isEmpty() && w.isEmpty() ? r.cancelWhat.isEmpty() ? "예약" : r.cancelWhat : ((p.isEmpty() ? "" : "「" + p + "」 ") + w).trim();
    }

    static String cardText(CoachBook.Req q, Mem m, List<Cell> c, LocalDate today) {
        CoachBook.Req r = whole(q, m);
        int[] win = window(c);
        boolean front = false;
        for (int i = win == null ? 0 : win[1]; i < c.size(); i++) front |= !dates(c.get(i).s(), today).isEmpty();
        Look l = look(r, c, front && win != null ? win[1] : 0, today);
        StringBuilder b = new StringBuilder("🍽 예약 취소\n").append(label(r));
        b.append("\n화면에서 확인: ").append(l.marks());
        String line = l.line.isEmpty() ? m.line : l.line;
        if (!line.isEmpty() && (l.time < 0 || l.people < 0 || r.date.isEmpty())) b.append("\n화면의 예약: ").append(CoachPolicy.cut(line, 80));
        if (!m.warn.isEmpty()) b.append("\n⚠ ").append(CoachPolicy.cut(m.warn, 140));
        if (!m.note.isEmpty()) b.append("\n").append(CoachPolicy.cut(m.note, 80));
        if (m.warn.isEmpty() && m.note.isEmpty()) b.append("\n❓ 수수료·환불 글을 찾지 못했어요 — 뒤 화면을 한 번 봐 주세요.");
        if ("catch".equals(r.kind)) b.append("\n취소 사유는 '").append(m.reason.isEmpty() ? reason(r.said) : m.reason).append("'로 고를게요.");
        return b.append("\n되돌릴 수 없어요 — 취소할까요?").toString();
    }

    /** '어느 예약을 취소할까요?' */
    static String whichText(List<Item> l, String app) {
        StringBuilder b = new StringBuilder(l.size() == 1 ? app + "에 말씀하신 날짜의 예약은 없고 이 예약이 있어요. 이걸 취소할까요?" : app + "에 있는 예약이에요.");
        b.append(lines(l));
        return b.append(l.size() == 1 ? "\n'응'이라고 하시면 이어서 할게요." : "\n'첫 번째'나 가게·날짜로 말씀해 주세요.").toString();
    }

    /** 그 물음의 답: 몇 번째인지 (0부터, 모르면 -1). */
    static int pick(String said, List<Item> l, LocalDate today) {
        String t = said == null ? "" : said.trim();
        if (l.isEmpty() || t.isEmpty()) return -1;
        if (l.size() == 1) return CoachPc.yes(t) || t.matches(".*(그거|그걸|이거|이걸|취소).*") && !CoachPc.no(t.replaceAll("취소.*", "")) ? 0 : -1;
        Matcher n = Pattern.compile("(첫|두|세|네|다섯|여섯|[1-6일이삼사오육])\\s?(번째|번)|^\\s?([1-6])\\s?$").matcher(t);
        int k = -1;
        if (n.find()) {
            String g = n.group(1) == null ? n.group(3) : n.group(1);
            for (String set : new String[]{"첫두세네다여", "123456", "일이삼사오육"}) if (k < 0) k = set.indexOf(g.charAt(0));
        } else if (t.contains("마지막")) k = l.size() - 1;
        if (k >= 0) return k < l.size() ? k : -1;
        List<LocalDate> d = dates(t + " ", today);
        CoachBook.Req q = CoachBook.parse(t, null, today);
        int hit = -1;
        for (int i = 0; i < l.size(); i++) {
            Item x = l.get(i);
            boolean day = !d.isEmpty() ? d.contains(x.date) : !q.date.isEmpty() && x.date != null && q.date.equals(x.date.toString());
            boolean name = x.name.length() >= 2 && flat(t).contains(flat(x.name));
            boolean time = !q.time.isEmpty() && q.time.equals(x.time);
            if (!day && !name && !time || !q.date.isEmpty() && !day) continue;
            if (hit >= 0) return -1; // 둘 이상
            hit = i;
        }
        return hit;
    }
}
