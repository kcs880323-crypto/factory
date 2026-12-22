package app.jarvis.urlapp;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 1.28 식당 예약 화면을 폰이 직접 보고 다음에 누를 곳을 정한다 (안드로이드 없이 시험 가능).
 * 찰스님 캡처 "이거 왜 예약이 안 되는 거야": 캐치테이블은 가게를 찾아 놓고 안내 팝업(글자 없는 ✕)을 못 닫았고,
 * 네이버지도는 눌러도 안 바뀌는 단추에서 PC 가 '되풀이'라며 끝냈다 → 뻔한 단계는 PC 에 묻지 않고 폰이 한다. 모르는 화면만 PC 에 묻는다.
 * 예약 신청·확정은 여기서도 늘 확인 카드를 거친다 (press = CoachService.click 의 확인 길).
 */
final class CoachStep {
    private CoachStep() {
    }

    /** 화면의 한 조각 (화면에 나온 순서). */
    static final class Cell {
        String text = "", desc = "", id = "";
        int l, t, r, b, up = -1; // up = 감싸는 칸의 차례 (없으면 -1)
        boolean click, edit, on, enabled = true; // click = 자기나 바로 바깥 작은 칸이 누를 수 있음, on = 이미 골라져 있음

        String s() {
            return (text.isEmpty() ? desc : text).replaceAll("[\\u200b-\\u200f\\u2060-\\u206f]", "").replaceAll("\\s+", " ").trim();
        }

        int cx() {
            return (l + r) / 2;
        }

        int cy() {
            return (t + b) / 2;
        }

        int w() {
            return r - l;
        }

        int h() {
            return b - t;
        }
    }

    static final String CLOSE = "close", TAP = "tap", PRESS = "press", CHOOSE = "choose", SWIPE = "swipe", DOWN = "down", WAIT = "wait", END = "end";

    /** 다음에 할 일. CHOOSE = 인원·날짜·시간 고르기(한 번만), TAP = 들어가기, PRESS = 예약·다음 단추(확인 카드를 거칠 수 있음), SWIPE = cell 줄을 왼쪽으로 밀기. */
    static final class Move {
        final String kind, why;
        final int cell;

        Move(String kind, int cell, String why) {
            this.kind = kind;
            this.cell = cell;
            this.why = why;
        }
    }

    /** 앱 하나에서 예약하는 동안의 기억. */
    static final class Mem {
        final Set<String> tried = new HashSet<>();
        final TreeSet<String> times = new TreeSet<>();
        boolean shop, reserve, people, date, time; // 가게 화면에 왔는지 · 예약 단추를 봤는지 · 고른 것
        int swipes, months, looks;
        String tel = "";

        /** 같은 화면에서 같은 일은 한 번만 (처음이면 true). */
        boolean first(String key) {
            return tried.add(key);
        }

        /** 어디까지 갔는지 — 못 했을 때 찰스님께 그대로 말한다. */
        String where(String app) {
            if (time) return "인원·날짜·시간은 골랐는데 다음 화면에서 막혔어요.";
            if (people || date) return "예약 화면에서 " + (people ? "인원" : "") + (people && date ? "·" : "") + (date ? "날짜" : "") + "까지 골랐는데 " + (date ? "시간" : "날짜") + "에서 막혔어요.";
            if (reserve) return "예약 단추는 있었는데 인원·날짜 고르는 화면에서 막혔어요.";
            if (shop) return "가게 화면까지 갔는데 온라인 예약 단추가 안 보였어요 — 전화 예약만 받는 곳일 수 있어요.";
            return "가게 화면까지 가지 못했어요.";
        }
    }

    // ---------- 팝업 ----------

    private static final Pattern NEVER = Pattern.compile("^(다시 ?보지 ?않기|(오늘|하루)( ?하루)?(은|는|동안)? ?(그만 ?보기|보지 ?않기|열지 ?않기|안 ?보기)|더 ?이상 ?보지 ?않기|(1|7|일|일주)일?(간|동안)? ?(그만 ?보기|보지 ?않기|안 ?보기)|나중에( ?(하기|할게요|보기|볼게요|받기))?|다음에( ?(하기|할게요))|건너뛰기|skip|괜찮아요|관심 ?없(음|어요))$", Pattern.CASE_INSENSITIVE);
    private static final Pattern SHUT = Pattern.compile("^((팝업|모달|배너|안내|창|레이어|광고)? ?(창 ?)?닫기( ?버튼)?|close( ?(button|popup|modal))?|dismiss|✕|✖|×|x)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern SHUT_ID = Pattern.compile("(?i)(^|[^a-z])(btn_?|button_?|img_?|iv_?|ib_?)?(close|dismiss)([^a-z]|$)|closeButton|CloseBtn|btnClose");

    /** 로그인·본인 인증·결제 화면은 안내 창이 아니다 — 닫지 않고 찰스님께 넘긴다. */
    private static final Pattern GATE = Pattern.compile("로그인|본인 ?인증|인증 ?번호|시작하기|비밀번호|결제|예약금");

    private static boolean formish(List<Cell> c) {
        return !times(c, null).isEmpty() || peopleChips(c).size() >= 2 || days(c).size() >= 14;
    }

    /** 읽을 글이 거의 없는 창 — 그림뿐인 안내 창이거나 아직 뜨는 중. */
    static boolean sparse(List<Cell> c) {
        int n = 0;
        for (Cell x : c) {
            if (x.edit) return false;
            if (x.s().length() > 1 && !SHUT.matcher(x.s()).matches()) n++;
        }
        return n <= 6;
    }

    /**
     * 화면을 덮은 안내·광고 창을 닫을 곳. hard = 화면이 안 바뀌어 막혔을 때 (더 넓게 찾는다). 없으면 null.
     * 예약 창(인원·날짜·시간)에도 '닫기'가 있으므로 그 화면에서는 '다시 보지 않기' 같은 말만.
     */
    static Move popup(List<Cell> c, int W, int H, boolean hard) {
        for (int i = c.size() - 1; i >= 0; i--) if (c.get(i).enabled && NEVER.matcher(c.get(i).s()).matches()) return new Move(CLOSE, i, "안내 창 '" + c.get(i).s() + "'");
        if (formish(c)) return null;
        for (Cell x : c) if (GATE.matcher(x.s()).find() && x.s().length() < 40) return null;
        boolean thin = sparse(c);
        for (int i = c.size() - 1; i >= 0; i--) {
            Cell x = c.get(i);
            boolean named = SHUT.matcher(x.s()).matches() || x.s().isEmpty() && x.click && SHUT_ID.matcher(x.id).find();
            if (!named || x.w() > W * 0.95 && x.h() > H * 0.3) continue;
            boolean bar = x.cy() < H * 0.12; // 맨 위 막대의 '닫기'는 인터넷 창 자체를 닫는다
            if (thin && !bar || hard && !bar || over(c, i)) return new Move(CLOSE, i, "창 닫기" + (x.s().isEmpty() ? "" : " '" + x.s() + "'"));
        }
        for (int i = c.size() - 1; i >= 0; i--) { // 글자 없는 ✕ (캐치테이블 안내 창: 가운데 아래 동그라미)
            Cell x = c.get(i);
            if (!x.click || !x.s().isEmpty() || !icon(x, W)) continue;
            boolean mid = Math.abs(x.cx() - W / 2) < W * 0.05 && x.cy() > H * 0.45 && x.cy() < H * 0.95;
            if (mid && (thin || over(c, i) || hard)) return new Move(CLOSE, i, "가운데 아래 ✕ 모양 단추");
        }
        if (thin) { // 창의 오른쪽 위 ✕
            int best = -1;
            for (int i = 0; i < c.size(); i++) {
                Cell x = c.get(i);
                if (x.click && x.s().isEmpty() && icon(x, W) && x.cx() > W * 0.72 && x.cy() > H * 0.05 && x.cy() < H * 0.55 && (best < 0 || x.t < c.get(best).t)) best = i;
            }
            if (best >= 0 && (hard || c.size() <= 12)) return new Move(CLOSE, best, "오른쪽 위 ✕ 모양 단추");
        }
        return null;
    }

    /** 같은 화면의 같은 창은 한 번만 닫아 본다. */
    static Move popupOnce(List<Cell> c, int W, int H, Mem m, boolean hard) {
        Move p = popup(c, W, H, hard);
        return p != null && m.first("팝업" + hard + key(c) + p.why) ? p : null;
    }

    static String key(List<Cell> c) {
        StringBuilder b = new StringBuilder();
        for (Cell x : c) b.append(x.s()).append('\n');
        return Integer.toHexString(b.toString().hashCode());
    }

    /** 고르는 칸(4명·23·오후 1시)이면 두 번 누르지 않는다 — 다시 누르면 풀릴 수 있다. */
    static boolean choice(String label) {
        String s = label == null ? "" : label.trim();
        return PEOPLE.matcher(s).matches() || CLOCK.matcher(s).matches() || DAYNUM.matcher(s).matches();
    }

    /** 기록에 남길 화면 요약: 짧은 글 몇 개와 글자 없는 단추 수 (전화번호는 가림). */
    static String digest(List<Cell> c) {
        StringBuilder b = new StringBuilder();
        int n = 0, blank = 0, hit = 0;
        for (Cell x : c) {
            String s = x.s();
            if (s.isEmpty()) blank++;
            if (x.click) hit++;
            if (s.length() < 2 || s.length() > 24 || n >= 16) continue;
            b.append(n++ == 0 ? "" : " / ").append(s.replaceAll("\\d{3,4}[- ]\\d{4}", "****"));
        }
        return "글·칸 " + c.size() + " · 누를 곳 " + hit + " · 글자 없는 단추 " + blank + " · " + b;
    }

    private static boolean icon(Cell x, int W) {
        int w = x.w(), h = x.h();
        return w > W * 0.025 && w < W * 0.17 && h > W * 0.025 && h < W * 0.17 && w < h * 1.7 && h < w * 1.7;
    }

    /** 뒤에 있어야 할 다른 누를 것(감싸는 칸이 아님) 위에 걸쳐 있는지 = 덮은 창의 단추. */
    private static boolean over(List<Cell> c, int i) {
        Cell x = c.get(i);
        for (int k = 0; k < i; k++) {
            Cell y = c.get(k);
            if (!y.click || y.s().isEmpty()) continue;
            if (!(x.l < y.r && y.l < x.r && x.t < y.b && y.t < x.b)) continue;
            int a = x.up;
            while (a > k) a = c.get(a).up;
            if (a != k) return true;
        }
        return false;
    }

    // ---------- 예약 창: 인원·날짜·시간 ----------

    private static final Pattern PEOPLE = Pattern.compile("^(?:성인 ?|인원 ?)?(\\d{1,2}) ?(?:명|인)(?: ?(?:선택됨|선택))?$");
    private static final Pattern CLOCK = Pattern.compile("^(오전|오후|점심|저녁|AM|PM)? ?(\\d{1,2})(?::(\\d{2})|시(?: ?(\\d{1,2})분)?)(?: ?(AM|PM))?(?:$|[ ,](?!\\s*[-~–]).{0,18}$)", Pattern.CASE_INSENSITIVE);
    private static final Pattern OFF = Pattern.compile("마감|불가|매진|휴무|만석|선택할 수 없|비활성|sold ?out|closed", Pattern.CASE_INSENSITIVE);
    private static final Pattern MONTH = Pattern.compile("^(?:(20\\d{2}) ?[년.\\-/] ?)?(\\d{1,2}) ?월?$"), DAYNUM = Pattern.compile("^(\\d{1,2})일?(?:$|[ ,].{0,14}$)"),
            FULL = Pattern.compile("(?:(20\\d{2}) ?[년.\\-/] ?)?(\\d{1,2}) ?[월.\\-/] ?(\\d{1,2}) ?일?");
    private static final Pattern NEXT_MONTH = Pattern.compile("다음 ?달|다음 ?월|next ?month|^다음$|^next$|^>$", Pattern.CASE_INSENSITIVE);

    private static final Pattern HOURS = Pattern.compile("영업|라스트|주문|브레이크|오픈|종료|시작|까지|부터|이후|작성|방문|전$");

    static List<Integer> peopleChips(List<Cell> c) {
        List<Integer> out = new ArrayList<>();
        for (int i = 0; i < c.size(); i++) if (PEOPLE.matcher(c.get(i).s()).matches()) out.add(i);
        return out;
    }

    /** 고를 수 있는 시간 칸들. at 이 있으면 'HH:mm' 을 같은 차례로 담는다. */
    static List<Integer> times(List<Cell> c, List<String> at) {
        List<Integer> out = new ArrayList<>();
        List<String> hm = new ArrayList<>();
        for (int i = 0; i < c.size(); i++) {
            String s = c.get(i).s();
            Matcher m = CLOCK.matcher(s);
            if (!m.matches()) continue;
            int h = Integer.parseInt(m.group(2)), mi = m.group(3) != null ? Integer.parseInt(m.group(3)) : m.group(4) != null ? Integer.parseInt(m.group(4)) : 0;
            if (h > 24 || mi > 59 || HOURS.matcher(s).find()) continue;
            String mer = m.group(1) != null ? m.group(1) : m.group(5) != null ? m.group(5) : h >= 13 || h == 0 ? "" : header(c, i);
            boolean pm = mer.matches("(?i)오후|점심|저녁|PM") || mer.isEmpty() && h >= 1 && h <= 9; // 식당 '1:00'은 오후
            if (pm && h < 12 && !(mer.equals("점심") && h >= 10)) h += 12;
            else if (mer.matches("(?i)오전|AM") && h == 12) h = 0;
            out.add(i);
            hm.add((h < 10 ? "0" : "") + h + ":" + (mi < 10 ? "0" : "") + mi);
        }
        if (out.size() < 3) { // 시간이 하나둘이면 영업시간·요약 글이다
            boolean chip = !out.isEmpty();
            for (int i : out) chip &= c.get(i).click;
            if (!chip) {
                out.clear();
                hm.clear();
            }
        }
        if (at != null) at.addAll(hm);
        return out;
    }

    /** 위쪽에서 가장 가까운 '오전'·'오후' 제목. */
    private static String header(List<Cell> c, int i) {
        String best = "";
        int bt = -1;
        for (Cell x : c) if (x.s().matches("오전|오후|점심|저녁") && x.t <= c.get(i).t && x.t > bt) {
            bt = x.t;
            best = x.s();
        }
        return best;
    }

    /** 달력의 날짜 칸 (숫자만 있는 칸). */
    static List<Integer> days(List<Cell> c) {
        List<Integer> out = new ArrayList<>();
        for (int i = 0; i < c.size(); i++) {
            Matcher m = DAYNUM.matcher(c.get(i).s());
            if (m.matches() && Integer.parseInt(m.group(1)) >= 1 && Integer.parseInt(m.group(1)) <= 31) out.add(i);
        }
        return out;
    }

    private static boolean sameDate(String s, LocalDate want, LocalDate today) {
        if (s.matches("^오늘.*") && want.equals(today) || s.matches("^내일.*") && want.equals(today.plusDays(1)) || s.matches("^모레.*") && want.equals(today.plusDays(2))) return true;
        Matcher m = FULL.matcher(s);
        while (m.find()) if ((m.group(1) == null || Integer.parseInt(m.group(1)) == want.getYear()) && Integer.parseInt(m.group(2)) == want.getMonthValue() && Integer.parseInt(m.group(3)) == want.getDayOfMonth()) return true;
        return false;
    }

    /** 날짜 칸 고르기: {칸} 또는 {-1}=못 찾음, {-2, 칸}=다음 달로. */
    static int[] dateCell(List<Cell> c, LocalDate want, LocalDate today) {
        for (int i = 0; i < c.size(); i++) { // '2026년 12월 23일 수요일' 처럼 다 적힌 칸
            Cell x = c.get(i);
            String d = x.desc.isEmpty() ? x.s() : x.desc;
            if (x.click && d.length() <= 40 && Pattern.compile("\\d{1,2} ?월 ?\\d{1,2} ?일").matcher(d).find() && sameDate(d, want, today) && !d.contains("명") && !CLOCKISH.matcher(d).find()) return new int[]{i};
        }
        List<Integer> ds = days(c);
        if (ds.size() < 14) { // 날짜가 옆으로 늘어선 줄: '12.23(수)' · '23 수' · '내일'
            for (int i = 0; i < c.size(); i++) {
                String s = c.get(i).s();
                if (c.get(i).click && s.length() <= 14 && !s.contains("명") && sameDate(s, want, today) && !CLOCKISH.matcher(s).find()) return new int[]{i};
            }
            return new int[]{-1};
        }
        ds.sort((a, b) -> Math.abs(c.get(a).cy() - c.get(b).cy()) > Math.max(12, c.get(a).h() / 2) ? c.get(a).cy() - c.get(b).cy() : c.get(a).cx() - c.get(b).cx());
        // 달 제목들 (위에서 아래로)
        List<int[]> heads = new ArrayList<>(); // {t, 달}
        int headCell = -1;
        for (int i = 0; i < c.size(); i++) {
            Matcher m = MONTH.matcher(c.get(i).s());
            if (!m.matches() || m.group(1) == null && !c.get(i).s().contains("월")) continue;
            int mo = Integer.parseInt(m.group(2));
            if (mo < 1 || mo > 12) continue;
            heads.add(new int[]{c.get(i).t, mo});
            if (headCell < 0) headCell = i;
        }
        heads.sort((a, b) -> a[0] - b[0]);
        int top = -1, bot = Integer.MAX_VALUE;
        if (!heads.isEmpty()) {
            for (int k = 0; k < heads.size(); k++) if (heads.get(k)[1] == want.getMonthValue()) {
                top = heads.get(k)[0];
                bot = k + 1 < heads.size() ? heads.get(k + 1)[0] : Integer.MAX_VALUE;
                break;
            }
            if (top < 0) { // 다른 달이 떠 있다
                int shown = heads.get(heads.size() - 1)[1], gap = (want.getMonthValue() - shown + 12) % 12;
                if (gap == 0 || gap > 3) return new int[]{-1};
                return new int[]{-2, nextMonth(c, headCell)};
            }
        } else if (want.getMonthValue() != today.getMonthValue()) return new int[]{-1};
        // 첫 '1' 부터 세어야 앞 달 끝 날짜와 안 헷갈린다
        boolean from = false;
        for (int i : ds) {
            Cell x = c.get(i);
            if (x.t < top || x.t >= bot) continue;
            Matcher m = DAYNUM.matcher(x.s());
            if (!m.matches()) continue;
            int d = Integer.parseInt(m.group(1));
            if (d == 1) from = true;
            if (!from && d < 20 && hasNoFirst(c, ds, top, bot)) from = true; // 지난 날짜를 안 보여 주는 달력
            if (d == want.getDayOfMonth() && (from || hasNoFirst(c, ds, top, bot))) return new int[]{i};
        }
        return new int[]{-1};
    }

    private static final Pattern CLOCKISH = Pattern.compile("\\d{1,2}:\\d{2}|\\d{1,2}시");

    private static boolean hasNoFirst(List<Cell> c, List<Integer> ds, int top, int bot) {
        for (int i : ds) if (c.get(i).t >= top && c.get(i).t < bot && c.get(i).s().matches("1(일)?([ ,].*)?")) return false;
        return true;
    }

    /** '다음 달' 단추 (글자가 없으면 달 제목과 같은 줄 오른쪽의 작은 단추). 없으면 -1. */
    private static int nextMonth(List<Cell> c, int head) {
        for (int i = 0; i < c.size(); i++) if (c.get(i).click && NEXT_MONTH.matcher(c.get(i).s()).find() && (head < 0 || Math.abs(c.get(i).cy() - c.get(head).cy()) < 160)) return i;
        if (head < 0) return -1;
        int best = -1;
        for (int i = 0; i < c.size(); i++) {
            Cell x = c.get(i);
            if (x.click && x.s().isEmpty() && x.l >= c.get(head).r - 5 && Math.abs(x.cy() - c.get(head).cy()) < Math.max(40, c.get(head).h()) && (best < 0 || x.l < c.get(best).l)) best = i;
        }
        return best;
    }

    // ---------- 가게·예약 단추 ----------

    private static final Pattern RES = Pattern.compile("^(바로 ?|지금 ?|네이버 ?|실시간 ?|온라인 ?)?예약(하기|하러 가기)?( ?버튼)?$");
    private static final Pattern GO = Pattern.compile("^(다음( ?단계)?|확인|선택 ?완료|완료|적용(하기)?|계속(하기)?|(바로 ?|지금 ?)?예약(하기)?|예약 ?(진행|계속)(하기)?|(날짜|인원|시간) ?선택 ?완료|\\d{1,2}명.{0,20}예약하기)$");
    private static final Pattern SHOP_WORD = Pattern.compile("^(홈|메뉴|리뷰|사진|정보|소식|매장 ?정보|공유(하기)?|전화(하기|걸기)?|길 ?찾기|출발|도착|저장(하기)?|거리뷰|주변|편의 ?시설|영업 ?시간|위치|블로그( ?리뷰)?|방문자 ?리뷰)( ?[\\d,]+\\+?)?$");
    private static final Pattern NAV_WORD = Pattern.compile("^(홈|발견|주변|대중 ?교통|내비(게이션)?|MY|마이|마이 ?페이지|내 ?정보|저장|검색|웨이팅|내 ?주변|찜|알림|프로필)( ?탭)?([ ,].*)?$", Pattern.CASE_INSENSITIVE);
    private static final Pattern FINAL_PAGE = Pattern.compile("예약자|방문자 ?(정보|이름|성함)|요청 ?사항|약관|환불 ?규정|개인 ?정보");

    /** 맨 아래 메뉴 줄의 '예약' (예약 단추가 아니라 앱의 탭). */
    private static boolean navBar(List<Cell> c, int i, int H) {
        Cell x = c.get(i);
        if (x.cy() < H * 0.85) return false;
        int n = 0;
        for (Cell y : c) if (y != x && Math.abs(y.cy() - x.cy()) < 90 && NAV_WORD.matcher(y.s()).matches()) n++;
        return n >= 2;
    }

    /** 가게 한 곳의 화면인지 (메뉴·리뷰·사진·길찾기… 셋 이상). 맨 아래 앱 메뉴 줄은 빼고, 같은 단추가 되풀이되면 여러 가게의 목록이다. */
    static boolean detail(List<Cell> c, int H) {
        Set<String> w = new HashSet<>();
        int go = 0;
        List<Integer> rows = new ArrayList<>();
        for (Cell x : c) {
            Matcher m = SHOP_WORD.matcher(x.s());
            if (!m.matches() || x.cy() > H * 0.9) continue;
            String k = m.group(1).replace(" ", "");
            w.add(k);
            if (k.matches("출발|길찾기") && !rows.contains(x.cy())) {
                rows.add(x.cy());
                go++;
            }
        }
        return w.size() >= 3 && go < 2;
    }

    /** 검색칸 말고 화면 글에 그 가게 이름이 있는지. */
    private static boolean titled(List<Cell> c, String name) {
        for (Cell x : c) if (!x.edit && flat(x.s()).contains(flat(name))) return true;
        return false;
    }

    private static String flat(String s) {
        return s.replaceAll("[\\s·,()\\[\\]]+", "").toLowerCase();
    }

    /** 검색 결과에서 그 가게 줄. 이름이 똑같은 글을 먼저, 없으면 이름으로 시작하는 짧은 글. */
    static int shopCell(List<Cell> c, String name, int H) {
        String want = flat(name);
        if (want.length() < 2) return -1;
        int loose = -1;
        for (int i = 0; i < c.size(); i++) {
            Cell x = c.get(i);
            if (x.edit || x.cy() < H * 0.13) continue; // 검색칸·제목 막대
            String s = flat(x.s());
            if (s.equals(want)) return i;
            if (loose < 0 && s.startsWith(want) && s.length() <= want.length() + 60 && !(s.length() > want.length() && HANGUL_NEXT.matcher(s.substring(want.length())).find())) loose = i;
        }
        return loose;
    }

    private static final Pattern HANGUL_NEXT = Pattern.compile("^(탕|집|찜|살|구이|전골|정식|본가|촌|네|옥|관)(?!점)");

    // ---------- 다음에 할 일 ----------

    /** 화면 하나 → 할 일 하나. 모르겠으면 null (PC 에 묻는다). */
    static Move next(CoachBook.Req r, List<Cell> c, int W, int H, Mem m, LocalDate today) {
        StringBuilder sb = new StringBuilder();
        for (Cell x : c) sb.append(x.s()).append('\n');
        String all = sb.toString(), key = Integer.toHexString(all.hashCode());
        Move p = popupOnce(c, W, H, m, false);
        if (p != null) return p;
        if (c.isEmpty() || r.cancel || r.pressed >= 2) return null; // 마지막 단추를 눌렀으면 더 건드리지 않는다
        if (detail(c, H) && !CoachBook.brand(r).isEmpty() && titled(c, CoachBook.brand(r))) {
            m.shop = true;
            String tel = CoachBook.phone(all);
            if (!tel.isEmpty()) m.tel = tel;
        }
        Move f = form(r, c, m, key, all, today);
        if (f != null) return f;
        if (FINAL_PAGE.matcher(all).find()) return null;
        if (formish(c)) return detail(c, H) ? open(c, H, m, key) : null; // (가게 화면에 시간표가 같이 있는 앱) 예약자·약관 화면이나 알 수 없는 예약 창은 PC 가 보고, 누르기는 확인 카드로
        if (detail(c, H)) return shop(r, c, H, m, key);
        String name = CoachBook.brand(r);
        int s = name.isEmpty() ? -1 : shopCell(c, name, H);
        boolean here = r.searched || !CoachBook.needBranch(r) && s >= 0 && flat(c.get(s).s()).equals(flat(name)); // 검색 전이면 지점까지 똑같은 이름만
        if (s >= 0 && here && m.first("가게" + key)) return new Move(TAP, s, "가게 '" + c.get(s).s() + "'");
        return null;
    }

    /** 가게 화면에 시간표가 같이 있는데 날짜·인원이 다른 때: '12.22(화) · 2명' 같은 요약 칸을 눌러 고르는 창을 연다. */
    private static final Pattern SUM = Pattern.compile("^(날짜.{0,4}인원.*|인원.{0,4}날짜.*|(.*\\d{1,2} ?[./월] ?\\d{1,2}.*|(오늘|내일|모레).*)\\d{1,2} ?(명|인).*)$");

    private static Move open(List<Cell> c, int H, Mem m, String key) {
        for (int i = 0; i < c.size(); i++) {
            Cell x = c.get(i);
            if (x.click && x.s().length() <= 40 && SUM.matcher(x.s()).matches() && m.first("요약" + key)) return new Move(TAP, i, "날짜·인원 고르는 칸 '" + x.s() + "'");
        }
        int b = reserve(c, H);
        return b >= 0 && m.shop && m.first("예약" + key) ? new Move(PRESS, b, "'" + c.get(b).s() + "'") : null;
    }

    private static Move form(CoachBook.Req r, List<Cell> c, Mem m, String key, String all, LocalDate today) {
        if (r.date.isEmpty() || r.time.isEmpty() || r.people <= 0) return null;
        LocalDate want = LocalDate.parse(r.date);
        List<Integer> pc = peopleChips(c);
        List<String> hm = new ArrayList<>();
        List<Integer> ts = times(c, hm);
        boolean cal = days(c).size() >= 14;
        if (pc.size() < 2 && ts.isEmpty() && !cal) return null;
        m.reserve = true;
        // 인원
        if (!m.people && pc.size() >= 2) {
            int lo = 99, hi = 0, last = pc.get(0);
            for (int i : pc) {
                Matcher x = PEOPLE.matcher(c.get(i).s());
                if (!x.matches()) continue;
                int n = Integer.parseInt(x.group(1));
                if (n == r.people) {
                    m.people = true;
                    m.swipes = 0;
                    if (!c.get(i).enabled || OFF.matcher(c.get(i).s()).find()) return new Move(END, i, r.people + "명은 온라인으로 고를 수 없음");
                    if (c.get(i).on) break;
                    return new Move(CHOOSE, i, "인원 " + r.people + "명");
                }
                lo = Math.min(lo, n);
                if (n >= hi) {
                    hi = n;
                    last = i;
                }
            }
            if (!m.people) {
                if (r.people > hi && m.swipes++ < 4) return new Move(SWIPE, last, "인원 줄 넘기기 (" + hi + "명까지 보임)");
                return null;
            }
        }
        if (!m.people && pc.size() == 1 && c.get(pc.get(0)).s().matches(".*(?<!\\d)" + r.people + " ?(명|인).*")) m.people = true; // 이미 맞게 골라져 있음
        // 날짜
        if (!m.date) {
            int[] d = dateCell(c, want, today);
            if (d[0] >= 0) {
                Cell x = c.get(d[0]);
                m.date = true;
                m.swipes = 0;
                if (!x.enabled || OFF.matcher(x.s() + " " + x.desc).find()) return new Move(END, d[0], want.getMonthValue() + "월 " + want.getDayOfMonth() + "일은 고를 수 없음 (휴무이거나 마감)");
                if (!x.on) return new Move(CHOOSE, d[0], "날짜 " + want.getMonthValue() + "월 " + want.getDayOfMonth() + "일");
            } else if (d[0] == -2 && d[1] >= 0 && m.months++ < 4) return new Move(TAP, d[1], "다음 달로");
            else if (cal) return null;
        }
        // 시간 — 날짜와 인원이 맞는 화면에서만 (다른 날의 시간을 고르지 않게)
        if (!m.time && !ts.isEmpty()) {
            boolean dateOk = m.date, peopleOk = m.people || Pattern.compile("(?<!\\d)" + r.people + " ?(명|인)(?![가-힣])").matcher(all).find();
            for (String line : all.split("\n")) dateOk |= line.length() <= 40 && sameDate(line, want, today);
            if (!dateOk || !peopleOk) return null;
            boolean row = true;
            for (int k = 0; k < ts.size(); k++) {
                Cell x = c.get(ts.get(k));
                boolean off = !x.enabled || OFF.matcher(x.s() + " " + x.desc).find();
                if (!off) m.times.add(hm.get(k));
                row &= Math.abs(x.cy() - c.get(ts.get(0)).cy()) < 40;
                if (!hm.get(k).equals(r.time)) continue;
                if (off) return new Move(END, ts.get(k), CoachBook.clock(r.time) + " 마감" + left(m, r.time));
                m.time = true;
                m.swipes = 0;
                if (!x.on) return new Move(CHOOSE, ts.get(k), "시간 " + CoachBook.clock(r.time));
            }
            if (!m.time) {
                if (m.swipes++ < 4 && m.first("시간" + key)) return new Move(row ? SWIPE : DOWN, ts.get(ts.size() - 1), "시간 더 보기 (" + m.times.size() + "개 봄)");
                return new Move(END, ts.get(0), CoachBook.clock(r.time) + " 자리가 화면에 없음" + left(m, r.time));
            }
        }
        if (!m.time && ts.isEmpty() && (m.date || m.people) && m.first("기다림" + key + m.date + m.people)) return new Move(WAIT, -1, "시간표가 뜨길 기다림");
        // 다 고름 → 아래쪽 단추
        if ((m.time || ts.isEmpty()) && (m.date || m.people)) {
            int go = -1;
            for (int i = 0; i < c.size(); i++) {
                Cell x = c.get(i);
                if (x.enabled && !x.edit && GO.matcher(x.s()).matches() && (go < 0 || x.t >= c.get(go).t)) go = i;
            }
            if (go >= 0 && m.first("다음" + key + m.people + m.date + m.time)) return new Move(PRESS, go, "'" + c.get(go).s() + "'");
        }
        return null;
    }

    private static String left(Mem m, String time) {
        if (m.times.isEmpty()) return "";
        List<String> l = new ArrayList<>(m.times);
        final int t = min(time);
        l.sort((a, b) -> Math.abs(min(a) - t) - Math.abs(min(b) - t));
        l = new ArrayList<>(new TreeSet<>(l.subList(0, Math.min(5, l.size()))));
        StringBuilder b = new StringBuilder(", 가능한 시간 ");
        for (int i = 0; i < l.size(); i++) b.append(i == 0 ? "" : "·").append(CoachBook.clock(l.get(i)));
        return b.toString();
    }

    private static int min(String hm) {
        return Integer.parseInt(hm.substring(0, 2)) * 60 + Integer.parseInt(hm.substring(3));
    }

    /** 예약 단추: '예약하기'가 있으면 그중 맨 아래, 아니면 '예약'. 앱 맨 아래 메뉴의 '예약' 탭은 아님. */
    private static int reserve(List<Cell> c, int H) {
        int best = -1;
        for (int i = 0; i < c.size(); i++) {
            Cell x = c.get(i);
            if (!RES.matcher(x.s()).matches() || !x.enabled || navBar(c, i, H)) continue;
            boolean full = x.s().contains("하기"), was = best >= 0 && c.get(best).s().contains("하기");
            if (best < 0 || full && !was || full == was && (full ? x.t > c.get(best).t : x.click && !c.get(best).click)) best = i;
        }
        return best;
    }

    private static Move shop(CoachBook.Req r, List<Cell> c, int H, Mem m, String key) {
        int best = reserve(c, H);
        if (best >= 0) {
            m.reserve = true;
            return m.shop && m.first("예약" + key) ? new Move(PRESS, best, "'" + c.get(best).s() + "'") : null;
        }
        if (!m.shop || r.now.isEmpty()) return null;
        boolean any = false;
        for (int i = 0; i < c.size(); i++) any |= c.get(i).s().contains("예약") && !navBar(c, i, H) && !c.get(i).s().matches("예약 ?\\d*");
        if (any) return null; // '예약 마감'·'예약 안내' 같은 글은 PC 가 읽는다
        if (m.looks++ < 2) return new Move(DOWN, -1, "예약 단추 찾아 내려 보기");
        return new Move(END, -1, "가게 화면에 온라인 예약 단추가 없음, 전화 예약" + (m.tel.isEmpty() ? "" : " " + m.tel));
    }
}
