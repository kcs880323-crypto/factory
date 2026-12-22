package app.jarvis.urlapp;

// 1.25 폰에서 식당 예약·취소 (찰스님 "식당 예약은 내 핸드폰에서 네이버나 캐치테이블 앱을 열어서 해 줘야지",
//      "네이버가 예약이 없으면 캐치테이블 같은 대안도 센스 있게 찾아야 돼, 당연히 취소도 되야 하고") — 판단만, 화면 조작은 CoachService.
//   말 읽기 → (모르는 것만 묻기) → 가게 후보(PC 자비스 웹 검색, 안 되면 앱에서 바로 검색) → 네이버 지도/네이버 앱 → 안 되면 캐치테이블 → 다음 후보
// 지키는 선: 날짜·시간·인원을 지어내지 않는다. '예약 신청'·'예약 취소' 같은 마지막 누르기는 늘 찰스님 확인 카드(화면에서 읽은 내용을 같이 보여 줌).
//            결제·예약금·카드·로그인·본인 인증 화면이면 누르지 않고 그대로 찰스님께 넘긴다.
// 안드로이드를 쓰지 않아 JVM 시험(CoachTests)으로 확인한다.

import org.json.JSONArray;
import org.json.JSONObject;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class CoachBook {
    private CoachBook() {
    }

    static final int STEPS = 24, PLACES = 3;
    static final String NAVER_MAP = "com.nhn.android.nmap", NAVER = "com.nhn.android.search";

    /** 예약 부탁 하나. 모르는 것은 빈 글·0. */
    static final class Req {
        boolean cancel, room;
        int pressed;        // 확인받고 누른 정도: 0 없음 · 1 예약 창을 여는 '예약하기'·'다음' 같은 것 · 2 마지막 신청(취소) 단추
        String before = ""; // 마지막 누르기 직전 화면 글 (그때 이미 있던 '완료' 글은 세지 않는다)
        final List<String> skip = new ArrayList<>(); // 찰스님이 '다른 데'라고 한 곳
        String date = "", time = "", area = "", food = "", place = "", app = ""; // date yyyy-MM-dd, time HH:mm, app naver|catch
        int people;
        final List<String> places = new ArrayList<>();
        String now = "", appLabel = ""; // 지금 해 보는 가게·앱
        String cancelWhat = "";
    }

    // ---------- 말 읽기 ----------

    private static final Pattern MD = Pattern.compile("(\\d{1,2})\\s?월\\s?(\\d{1,2})\\s?일"), SLASH = Pattern.compile("(?<![\\d:])(\\d{1,2})[/.](\\d{1,2})(?![\\d:])"),
            DAY = Pattern.compile("(?<!\\d)(\\d{1,2})\\s?일(?!\\s?(뒤|후|전|식|인|정))"), AFTER = Pattern.compile("(\\d{1,2})\\s?일\\s?(뒤|후)"),
            WEEK = Pattern.compile("(이번\\s?주|다음\\s?주|담\\s?주|다다음\\s?주)?\\s?([월화수목금토일])요일");
    private static final Pattern TIME = Pattern.compile("(오전|아침|오후|점심|낮|저녁|밤)?\\s?(\\d{1,2})\\s?시\\s?(반|(\\d{1,2})\\s?분)?"),
            CLOCK = Pattern.compile("(오전|아침|오후|점심|낮|저녁|밤)?\\s?(\\d{1,2}):(\\d{2})");
    private static final Pattern PEOPLE = Pattern.compile("(\\d{1,2})\\s?(명|인)(?!분)"), PEOPLE_K = Pattern.compile("(두|세|네|다섯|여섯|일곱|여덟|아홉|열)\\s?명|(둘이|셋이|넷이)");
    private static final Pattern FOOD = Pattern.compile("고깃집|고기집|횟집|국밥집?|일식집?|한식집?|중식집?|중국집|양식집?|파스타|이탈리안|이자카야|술집|호프집?|카페|뷔페|오마카세|스시|초밥|삼겹살|갈비|한우|"
            + "소고기|돼지고기|치킨|샤브샤브|샤브|곱창|족발|보쌈|해산물|한정식|스테이크|피자|쌀국수|태국\\s?음식|베트남\\s?음식|브런치|닭갈비|양꼬치|장어|냉면|칼국수");
    private static final Pattern AREA = Pattern.compile("([가-힣A-Za-z0-9]{2,12})\\s?(근처|쪽|부근|주변|인근|에서|에\\s?있는)");
    private static final Pattern STATION = Pattern.compile("([가-힣]{1,8}(역|동|구청|시청|로데오|거리|시장))(?![가-힣]*(식당|집))");
    private static final Pattern NOT_AREA = Pattern.compile("네이버|캐치|테이블|핸드폰|휴대폰|폰|앱|여기|거기|어디|식당|맛집|자비스|코치|가게|자리|시간|내가|너가|네가|우리|피씨|예약|추천|그\\s?중|중", Pattern.CASE_INSENSITIVE);
    private static final Pattern GENERIC = Pattern.compile("식당|맛집|밥집|음식점|레스토랑|가게|술자리|회식|모임|추천|찾아|골라|알아봐|아무|괜찮은|좋은|맛있는|유명한|분위기");

    private static final String[] KNUM = {"두", "세", "네", "다섯", "여섯", "일곱", "여덟", "아홉", "열"};

    static Req parse(String text, Req prev, LocalDate today) {
        Req r = prev == null ? new Req() : prev;
        String t = text == null ? "" : text.replaceAll("\\s+", " ").trim();
        String rest = t, food0 = r.food;
        // 날짜
        LocalDate d = null;
        Matcher m = MD.matcher(t);
        if (m.find()) {
            d = day(today, Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)));
            rest = rest.replace(m.group(), " ");
        } else if ((m = Pattern.compile("다다음\\s?날|글피|모레|내일|오늘").matcher(t)).find()) {
            String w = m.group();
            d = today.plusDays(w.equals("오늘") ? 0 : w.equals("내일") ? 1 : w.equals("모레") ? 2 : 3);
            rest = rest.replace(w, " ");
        } else if ((m = AFTER.matcher(t)).find()) {
            d = today.plusDays(Integer.parseInt(m.group(1)));
            rest = rest.replace(m.group(), " ");
        } else if ((m = WEEK.matcher(t)).find()) {
            DayOfWeek dw = DayOfWeek.of("월화수목금토일".indexOf(m.group(2)) + 1);
            String wk = m.group(1) == null ? "" : m.group(1).replace(" ", "");
            LocalDate mon = today.minusDays(today.getDayOfWeek().getValue() - 1);
            if (wk.isEmpty()) {
                d = today.plusDays((dw.getValue() - today.getDayOfWeek().getValue() + 7) % 7);
            } else {
                d = mon.plusDays(dw.getValue() - 1 + (wk.equals("이번주") ? 0 : wk.equals("다다음주") ? 14 : 7));
                if (d.isBefore(today)) d = null; // '이번 주 월요일'인데 이미 지남 → 묻는다
            }
            rest = rest.replace(m.group(), " ");
        } else if ((m = SLASH.matcher(t)).find()) {
            d = day(today, Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)));
            rest = rest.replace(m.group(), " ");
        } else if ((m = DAY.matcher(t)).find()) {
            int dd = Integer.parseInt(m.group(1));
            for (int i = 0; i < 3 && d == null; i++) {
                LocalDate f = today.withDayOfMonth(1).plusMonths(i);
                if (dd >= 1 && dd <= f.lengthOfMonth() && !f.withDayOfMonth(dd).isBefore(today)) d = f.withDayOfMonth(dd);
            }
            rest = rest.replace(m.group(), " ");
        }
        if (d != null) r.date = d.toString();
        // 시간
        String time = time(t);
        if (!time.isEmpty()) r.time = time;
        rest = CLOCK.matcher(TIME.matcher(rest).replaceAll(" ")).replaceAll(" ").replaceAll("오전|아침|오후|점심|낮|저녁|밤", " ");
        // 인원
        m = PEOPLE.matcher(t);
        if (m.find()) {
            int n = Integer.parseInt(m.group(1));
            if (n >= 1 && n <= 40) r.people = n;
        } else if ((m = PEOPLE_K.matcher(t)).find()) {
            if (m.group(1) != null) {
                for (int i = 0; i < KNUM.length; i++) if (KNUM[i].equals(m.group(1))) r.people = i + 2;
            } else r.people = m.group(2).equals("둘이") ? 2 : m.group(2).equals("셋이") ? 3 : 4;
        }
        rest = PEOPLE_K.matcher(PEOPLE.matcher(rest).replaceAll(" ")).replaceAll(" ");
        // 앱
        boolean cat = Pattern.compile("캐치\\s?테이블").matcher(t).find(), nav = t.contains("네이버");
        if (cat != nav) r.app = cat ? "catch" : "naver"; // 둘 다 말하면 '이거 안 되면 저거' → 정한 것 없음 (네이버부터)
        rest = rest.replaceAll("캐치\\s?테이블|네이버\\s?(지도|예약)?|테이블링", " ");
        if (Pattern.compile("룸|단체석|프라이빗|개별실|별실").matcher(t).find()) r.room = true;
        rest = rest.replaceAll("룸|단체석|프라이빗|개별실|별실", " ");
        // 음식
        m = FOOD.matcher(rest);
        if (m.find()) {
            r.food = m.group().trim();
            rest = rest.replace(m.group(), " ");
        }
        // 가게 이름: 「」로 말했거나(후보에서 고름), 추천·식당 같은 말이 없고 남은 말이 가게 이름처럼 남을 때
        m = Pattern.compile("「([^」]{2,40})」").matcher(t);
        boolean named = m.find();
        if (named) r.place = m.group(1).trim();
        // 지역
        String area = "";
        m = AREA.matcher(rest);
        while (area.isEmpty() && m.find()) if (!NOT_AREA.matcher(m.group(1)).find()) area = m.group(1);
        if (area.isEmpty() && (m = STATION.matcher(rest)).find() && !NOT_AREA.matcher(m.group(1)).find()) area = m.group(1);
        if (!area.isEmpty()) {
            r.area = area;
            rest = rest.replaceAll(Pattern.quote(area) + "\\s?(근처|쪽|부근|주변|인근|에서|에\\s?있는|에)?", " ");
        }
        if (prev != null) { // 이어서 말한 것: '홍대로 바꿔 줘'·'고기집 말고 파스타' — 지역·음식이 바뀌면 후보도 새로
            m = Pattern.compile("([가-힣]{2,8}?)(으로|로)\\s?(바꿔|변경|해|할게|찾아)").matcher(rest);
            if (area.isEmpty() && m.find() && !NOT_AREA.matcher(m.group(1)).find() && !GENERIC.matcher(m.group(1)).find()) area = r.area = m.group(1);
            String left = leftover(rest);
            if (area.isEmpty() && !named && r.area.isEmpty() && r.place.isEmpty() && r.places.isEmpty() && !left.isEmpty()) area = r.area = left; // 지역을 물었을 때의 답
            if (!area.isEmpty() || !r.food.equals(food0)) r.places.clear();
        }
        if (!named && !r.cancel) {
            boolean generic = GENERIC.matcher(rest).find();
            String left = leftover(rest);
            if (!left.isEmpty() && prev == null) {
                if (generic || !r.food.isEmpty()) {
                    if (r.area.isEmpty() && left.length() <= 12) r.area = left; // '강남 식당 예약해 줘'
                } else r.place = left; // '몽탄 28일 7시 4명 예약해 줘'
            }
        }
        return r;
    }

    private static String leftover(String rest) {
        String s = rest.replaceAll("(핸드폰|휴대폰|폰|앱)(에서|으로|로)?|자비스|코치|찰스", " ")
                .replaceAll("(식당|맛집|밥집|음식점|레스토랑|가게|술자리|회식|모임)(에서|에|으로|로|을|를|은|는|이|가|도|좀)?", " ")
                .replaceAll("(추천|찾|골|알아봐|괜찮|좋은|맛있|유명|분위기|아무)[가-힣]*", " ")
                .replaceAll("예약[가-힣]*", " ").replaceAll("(가능|되는|있는|없으면|안\\s?되면|같은|대안)[가-힣]*", " ")
                .replaceAll("(자리|테이블)\\s?(좀\\s?)?(잡아)?[가-힣]*", " ").replaceAll("(^|\\s)(해\\s?줘|해\\s?주세요|해줘|해|줘|주세요|좀|잡아\\s?줘?|부탁해?|너가|네가|내가|우리|으로|로|에|을|를|은|는|이|가|도|하고|그리고|할|수|곳|데|걸로|거)(?=\\s|$)", " ")
                .replaceAll("[^\\p{L}\\p{N} ]", " ").replaceAll("\\s+", " ").trim();
        s = s.replaceAll("(으로|에서|에|을|를)$", "").trim();
        return s.length() < 2 || s.length() > 24 ? "" : s;
    }

    private static LocalDate day(LocalDate today, int mo, int da) {
        try {
            LocalDate d = LocalDate.of(today.getYear(), mo, da);
            return d.isBefore(today) ? LocalDate.of(today.getYear() + 1, mo, da) : d;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** 말 속의 시간 → HH:mm. '7시'처럼 오전·오후가 없으면 식당 예약이라 1~9시는 오후로 본다(확인 카드에 그대로 보인다). */
    static String time(String t) {
        Matcher m = TIME.matcher(t);
        String ap;
        int h, mi = 0;
        if (m.find()) {
            ap = m.group(1);
            h = Integer.parseInt(m.group(2));
            if (m.group(3) != null) mi = m.group(4) == null ? 30 : Integer.parseInt(m.group(4));
        } else if ((m = CLOCK.matcher(t)).find()) {
            ap = m.group(1);
            h = Integer.parseInt(m.group(2));
            mi = Integer.parseInt(m.group(3));
        } else return "";
        if (h > 23 || mi > 59) return "";
        boolean am = "오전".equals(ap) || "아침".equals(ap), noon = "점심".equals(ap) || "낮".equals(ap);
        if (h < 12 && !am) {
            if (noon) h = h <= 5 ? h + 12 : h;
            else if (ap != null || h >= 1 && h <= 9) h += 12;
        }
        return String.format(java.util.Locale.ROOT, "%02d:%02d", h, mi);
    }

    /** 예약에 더 필요한 것 (없으면 빈 글). */
    static String missing(Req r) {
        List<String> l = new ArrayList<>();
        if (r.date.isEmpty()) l.add("날짜");
        if (r.time.isEmpty()) l.add("시간");
        if (r.people == 0) l.add("인원");
        if (r.area.isEmpty() && r.place.isEmpty() && r.places.isEmpty()) l.add("지역(또는 가게 이름)");
        return String.join("·", l);
    }

    static String when(Req r) {
        StringBuilder b = new StringBuilder();
        if (!r.date.isEmpty()) {
            LocalDate d = LocalDate.parse(r.date);
            b.append(d.getMonthValue()).append("월 ").append(d.getDayOfMonth()).append("일(").append("월화수목금토일".charAt(d.getDayOfWeek().getValue() - 1)).append(")");
        }
        if (!r.time.isEmpty()) {
            int h = Integer.parseInt(r.time.substring(0, 2)), mi = Integer.parseInt(r.time.substring(3));
            b.append(b.length() == 0 ? "" : " ").append(h < 12 ? "오전 " : "오후 ").append(h > 12 ? h - 12 : h == 0 ? 12 : h).append("시").append(mi == 0 ? "" : " " + mi + "분");
        }
        if (r.people > 0) b.append(b.length() == 0 ? "" : " ").append(r.people).append("명");
        if (r.room) b.append(" 룸");
        return b.toString();
    }

    static String label(Req r) {
        String p = !r.now.isEmpty() ? r.now : r.place;
        return "「" + (p.isEmpty() ? "식당" : p) + "」 " + when(r);
    }

    // ---------- 가게 후보 ----------

    /**
     * PC 자비스에게 후보만 물을 글. PC 쪽 예약 절차(PC 크롬으로 예약)가 켜지지 않게 '예약해 줘' 꼴의 말은 쓰지 않는다 — 예약은 폰에서 한다.
     */
    static String askPlaces(Req r) {
        return (r.area.isEmpty() ? "" : r.area + " 근처에서 ") + when(r) + " 모임에 갈 " + (r.food.isEmpty() ? "식당" : r.food + " 맛집")
                + "을 웹에서 찾아 " + PLACES + "곳만 골라 줘. 네이버지도나 캐치테이블에서 온라인으로 자리를 받는 곳을 먼저, 지금 영업하는 곳만." + (r.room ? " 룸이나 단체석이 있는 곳으로." : "")
                + " 가게 이름은 지점까지 정확히 적고 꼭 「」로 감싸 줘. 곳마다 고른 까닭을 한 줄로. 확인하지 못한 것은 지어내지 말고 '확인 필요'라고 해 줘."
                + (r.skip.isEmpty() ? "" : " " + String.join(", ", r.skip) + "은(는) 빼 줘.") + " (자비스 코치 앱이 폰에서 이어서 할 거라 고르기만 하면 돼)";
    }

    static List<String> placesIn(String text) {
        List<String> out = new ArrayList<>();
        Matcher m = Pattern.compile("「([^」\\n]{2,40})」").matcher(text == null ? "" : text);
        while (m.find() && out.size() < PLACES) {
            String p = m.group(1).replaceAll("\\s+", " ").trim();
            if (!out.contains(p) && !GENERIC.matcher(p).matches()) out.add(p);
        }
        return out;
    }

    /** 후보를 못 받았을 때 앱에서 바로 찾을 말. */
    static String query(Req r) {
        String q = (r.area + " " + (r.food.isEmpty() ? "맛집" : r.food) + (r.room ? " 룸" : "")).trim();
        return q.isEmpty() ? "맛집" : q;
    }

    // ---------- 앱에 시킬 말 ----------

    static String goal(Req r) {
        if (r.cancel) return r.appLabel + " 앱에서 내 예약 내역(MY·예약)을 열어 " + (r.cancelWhat.isEmpty() ? "찰스님이 말한 식당 예약" : "'" + CoachPolicy.cut(r.cancelWhat, 80) + "'") + "을 찾아 예약을 취소해 줘";
        boolean named = !r.now.isEmpty();
        return r.appLabel + " 앱에서 " + (named ? "'" + r.now + "' 식당을" : "'" + query(r) + "'(으)로 검색해 온라인 예약이 되는 식당을") + " 찾아 " + when(r) + "으로 예약 신청해 줘";
    }

    /** 계획(PC)에 참고로 같이 보내는 규칙들 (한 줄 200자 안). */
    static List<String> rules(Req r) {
        List<String> l = new ArrayList<>();
        if (r.cancel) {
            l.add("식당 예약 취소 순서: 예약 내역 → 그 예약 상세 → 예약 취소. 날짜·가게가 맞는 그 예약 하나만. 못 찾으면 누르지 말고 ask_user 로 '예약불가: 내역에 없음'.");
            l.add("마지막 취소 버튼은 confirm_required=true. 수수료·위약금 글이 보이면 say 에 그대로 적기. 로그인 화면이면 ask_user 로 '로그인 필요'.");
            l.add("취소 완료 글이 화면에 보일 때만 done.");
            return l;
        }
        l.add("식당 예약 순서: 검색 → 가게 상세 → 예약 → 인원·날짜·시간 고르기 → 예약 신청. 인원 " + r.people + "명, " + when(r) + " 그대로만 고르기. 달력에 그 달이 없으면 다음 달로 넘기기.");
        l.add("그 시간이 마감이거나 인원이 안 되거나 예약 메뉴가 없으면(전화만) 다른 시간을 고르지 말고 ask_user 로 '예약불가: 이유, 가능한 다른 시간'.");
        l.add("결제·예약금·카드 화면이면 누르지 말고 ask_user 로 '결제 필요: 금액'. 로그인·본인 인증이면 ask_user 로 '로그인 필요'. 이름·전화번호는 입력하지 않기(저장된 값 사용).");
        l.add("마지막 예약 신청 버튼은 confirm_required=true. 광고·쿠폰·알림 창은 닫기. 예약 완료·신청됨 글이 보일 때만 done.");
        return l;
    }

    // ---------- 마지막 누르기인지 ----------

    private static final Pattern PAY = Pattern.compile("결제|카드\\s?(등록|추가)|예약금|보증금\\s?(내|납)|충전|토스|카카오\\s?페이|네이버\\s?페이|N\\s?Pay", Pattern.CASE_INSENSITIVE);
    private static final Pattern FINAL_BTN = Pattern.compile("예약\\s?(을\\s?)?(신청|확정|완료|요청|접수)|(신청|확정)\\s?하기|동의하고|^예약\\s?하기$|^(바로|지금)?\\s?예약$|\\d+\\s?명?\\s?예약\\s?하기|웨이팅|줄\\s?서기|대기\\s?(등록|신청)");
    private static final Pattern FORM = Pattern.compile("예약자|방문자\\s?(정보|이름|성함)|요청\\s?사항|약관|동의|취소\\s?(및\\s?)?환불|노쇼|위약금|예약금");
    private static final Pattern SLOT = Pattern.compile("(오전|오후)\\s?\\d{1,2}[:시]|(?<!\\d)([01]?\\d|2[0-3]):[0-5]\\d(?!\\d)");
    private static final Pattern OK_BTN = Pattern.compile("^(확인|네|예|동의|신청|진행|계속|다음)$");

    /** 화면에 고를 수 있는 시간이 셋 이상 있는지 ('11:00 - 22:00' 같은 영업시간은 뺀다). */
    private static boolean slots(String screen) {
        String s = screen.replaceAll("(오전|오후)?\\s?\\d{1,2}:\\d{2}\\s?[-~–]\\s?(오전|오후|다음\\s?날|익일)?\\s?\\d{1,2}:\\d{2}", " ");
        Matcher m = SLOT.matcher(s);
        int n = 0;
        while (m.find()) n++;
        return n >= 3;
    }

    /** 누른 정도: 예약 창을 열기만 할 수도 있는 말이면 1, 마지막 신청·취소면 2. */
    static int pressLevel(String label) {
        String b = label == null ? "" : label.replace(" ", "");
        return b.matches("(바로|지금)?예약(하기)?|다음|계속") ? 1 : 2;
    }

    static boolean pay(String label) {
        return PAY.matcher(label == null ? "" : label).find();
    }

    /**
     * 지금 누르려는 것이 되돌리기 어려운 마지막 누르기인지 → 확인 카드. label = 단추 글자, screen = 화면 글 전체.
     * '예약하기'는 가게 화면에서는 예약 창을 여는 것뿐이라, 화면에 시간표·예약자·약관 글이 있을 때만 마지막으로 본다. 애매하면 묻는 쪽.
     */
    static boolean finalPress(Req r, String label, String screen) {
        String b = label == null ? "" : label.replaceAll("\\s+", " ").trim(), s = screen == null ? "" : screen;
        if (r.cancel) {
            if (b.contains("취소")) return true;
            return OK_BTN.matcher(b).matches() && Pattern.compile("취소\\s?(하시겠|할까|됩니다|수수료)|취소를\\s?진행").matcher(s).find();
        }
        if (Pattern.compile("예약\\s?취소").matcher(b).find()) return true;
        if (FINAL_BTN.matcher(b).find()) {
            boolean open = b.replace(" ", "").matches("(바로|지금)?예약(하기)?");
            return !open || FORM.matcher(s).find() || slots(s);
        }
        return OK_BTN.matcher(b).matches() && (Pattern.compile("예약\\s?(을\\s?)?(하시겠|신청하|진행하|확정하)").matcher(s).find()
                || !b.equals("다음") && Pattern.compile("예약자|약관|환불\\s?규정").matcher(s).find());
    }

    /** 확인 카드에 보일 '화면에서 확인' 줄: 부탁한 날짜·시간·인원이 화면 글에 있는지. */
    static String seen(Req r, String screen) {
        String s = screen == null ? "" : screen;
        StringBuilder b = new StringBuilder();
        if (!r.date.isEmpty()) {
            LocalDate d = LocalDate.parse(r.date);
            int m = d.getMonthValue(), k = d.getDayOfMonth();
            b.append("날짜 ").append(Pattern.compile("(?<!\\d)0?" + m + "\\s?(월|[./-])\\s?0?" + k + "(?!\\d)").matcher(s).find() ? "✅" : "❓");
        }
        if (!r.time.isEmpty()) {
            int h = Integer.parseInt(r.time.substring(0, 2));
            String mi = r.time.substring(3);
            int h12 = h > 12 ? h - 12 : h == 0 ? 12 : h;
            Pattern p = Pattern.compile("(?<!\\d)" + r.time + "(?!\\d)|" + (h < 12 ? "오전" : "오후") + "\\s?0?" + h12 + "(:" + mi + "|시" + (mi.equals("00") ? "(?!\\s?\\d{1,2}\\s?분)" : "\\s?" + mi + "분") + ")");
            b.append(b.length() == 0 ? "" : " · ").append("시간 ").append(p.matcher(s).find() ? "✅" : "❓");
        }
        if (r.people > 0) b.append(b.length() == 0 ? "" : " · ").append("인원 ").append(Pattern.compile("(?<!\\d)" + r.people + "\\s?(명|인)").matcher(s).find() ? "✅" : "❓");
        return b.toString();
    }

    static String confirmText(Req r, String button, String screen) {
        StringBuilder b = new StringBuilder();
        if (r.cancel) {
            b.append("🍽 예약 취소\n").append(r.cancelWhat.isEmpty() ? "" : r.cancelWhat + "\n").append(r.appLabel).append("에서 '").append(CoachPolicy.cut(button, 30)).append("'을(를) 누르려고 해요.");
            Matcher m = Pattern.compile("[^.。\\n|]{0,40}(수수료|위약금|환불\\s?불가)[^.。\\n|]{0,60}").matcher(screen == null ? "" : screen);
            if (m.find()) b.append("\n⚠ ").append(m.group().trim());
            return b.append("\n되돌릴 수 없어요 — 취소할까요?").toString();
        }
        return b.append("🍽 ").append(label(r)).append("\n").append(r.appLabel).append("에서 '").append(CoachPolicy.cut(button, 30)).append("'을(를) 누르려고 해요.\n화면에서 확인: ")
                .append(seen(r, screen)).append(seen(r, screen).contains("❓") ? "\n❓는 화면에서 못 찾은 것 — 뒤 화면을 봐 주세요." : "").toString();
    }

    static String screenText(JSONArray nodes) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; nodes != null && i < nodes.length(); i++) {
            JSONObject n = nodes.optJSONObject(i);
            if (n == null) continue;
            String t = n.optString("text", ""), d = n.optString("desc", "");
            if (!t.isEmpty()) b.append(t).append(" | ");
            if (!d.isEmpty() && !d.equals(t)) b.append(d).append(" | ");
        }
        return b.toString();
    }

    private static final Pattern DONE = Pattern.compile("예약\\s?(이\\s?|을\\s?)?(완료|확정|신청|접수)?\\s?(이\\s?|가\\s?)?(되었습니다|됐습니다|됐어요|되었어요|했습니다|했어요)|예약\\s?(신청|접수)?\\s?완료(?!\\s?(후|시|되면|하기|이|를|까지))|"
            + "예약\\s?확정(?!\\s?(후|시|되면|이|을|까지|안내|하기|대기))"),
            CANCELLED = Pattern.compile("취소\\s?(가\\s?)?(완료|처리)?\\s?(되었습니다|됐습니다|됐어요|되었어요)|취소\\s?완료(?!\\s?(후|시|되면))|예약\\s?취소됨");

    private static int count(Pattern p, String s) {
        Matcher m = p.matcher(s == null ? "" : s);
        int n = 0;
        while (m.find()) n++;
        return n;
    }

    /** 마지막 누르기 뒤 화면에 완료 글이 새로 생겼는지 (예약 내역에 있던 옛 '취소 완료'는 세지 않는다). */
    static boolean doneScreen(Req r, String screen) {
        Pattern p = r.cancel ? CANCELLED : DONE;
        return count(p, screen) > count(p, r.before);
    }

    // ---------- 결과 가르기 ----------

    static final String OK = "ok", UNSURE = "unsure", NEXT = "next", DECLINED = "declined", STOP = "stop", LOGIN = "login", PAYMENT = "pay", OFFLINE = "offline";
    static final String PAY_END = "💳 결제(예약금) 화면이에요", NO_END = "취소했어요 — 누르지 않았어요.";

    /**
     * 앱 하나에서 끝난 글 → 다음에 할 일. pressed = Req.pressed, done = 완료 글을 봤는지.
     * 조금이라도 예약됐을 수 있으면 다음 가게로 넘어가지 않는다 (두 번 예약되지 않게) → UNSURE.
     */
    static String outcome(String end, int pressed, boolean done) {
        String e = end == null ? "" : end;
        if (e.startsWith("취소했어요")) return DECLINED;
        if (!done && (e.startsWith("💳") || Pattern.compile("결제\\s?필요|예약금").matcher(e).find())) return PAYMENT;
        if (done && (pressed > 0 || e.startsWith("✅"))) return OK;
        if (pressed == 2 || e.startsWith("✅") || pressed == 1 && !e.contains("예약불가") && !e.contains("예약 불가")) return UNSURE;
        if (e.startsWith("■")) return STOP;
        if (e.startsWith("🔑") || e.contains("코치 서버에 닿지")) return OFFLINE;
        if (Pattern.compile("로그인|본인\\s?인증").matcher(e).find()) return LOGIN;
        return NEXT;
    }

    /** '예약불가: 7시 마감, 6시 30분·8시 가능' 에서 까닭만 짧게. */
    static String reason(String end) {
        String e = (end == null ? "" : end).replaceAll("^[❓✅⚠🔒\\s]+", "").replaceAll("^예약\\s?불가\\s?[:：]?\\s*", "").replaceAll("\\s+", " ").trim();
        return CoachPolicy.cut(e, 90);
    }
}
