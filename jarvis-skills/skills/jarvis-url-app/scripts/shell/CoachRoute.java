package app.jarvis.urlapp;

// 1.48 '강남역 길안내해 줘' (찰스님 "내 자비스에 카카오 api 정보 있으니까 그걸 활용해서 … 카카오맵 열어서 안내할 수 있게 해 줘").
// 좌표는 PC 자비스의 /api/route/lookup(카카오 로컬 API)이 찾고, 카카오 키는 PC 에만 있다. 폰은 kakaomap://route 로 카카오맵을 연다.
// 내 위치는 앱이 재지도, 보내지도 않는다 (위치 권한 없음): 출발지를 비워 두고 카카오맵이 제 위치를 쓰게 한다.
// 여기에는 안드로이드를 쓰지 않는 판단만 둔다 (여는 일은 CoachService.navigate).

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class CoachRoute {
    static final String APP = "net.daum.android.map";
    static final String CAR = "car", TRANSIT = "publictransit", FOOT = "foot", BIKE = "bicycle"; // 카카오맵 주소의 by 값 (공식 문서)
    static final long OPEN_MS = 180_000; // 이만큼은 '버스로'·'문정점으로' 같은 이어 하는 말을 받는다

    static final class Place {
        String name = "", address = "";
        double lat, lng;

        String label() {
            return address.isEmpty() || address.equals(name) || name.contains(address) ? name : name + " (" + address + ")";
        }

        String at() {
            return String.format(Locale.US, "%.6f,%.6f", lat, lng);
        }
    }

    static final class Nav {
        String dest = "", from = "", by = CAR, brand = ""; // brand = 지점을 여쭌 가게 이름
        boolean go = true;    // '안내'까지 (길찾기·가는 길은 길만 보여 드린다)
        boolean near;         // '근처 주유소' — 한 곳으로 정해지지 않음
        String point = "";    // here '여기로' · there '거기로·예약한 데로'
        boolean open;         // 어디인지 여쭤 둔 상태
        boolean maybe;        // 1.49 '골목 안채 안내해 줘' — 그런 곳이 정말 있을 때만 길안내
        Place to, start;
        final List<Place> asked = new ArrayList<>();
        final List<Place> via = new ArrayList<>(); // 1.71 들를 곳 (PC 가 찾아 준 차례대로)
        String app = "";      // 1.71 들를 곳까지 든 카카오맵 주소 (PC 가 만든 것)
        String fill = "";     // 1.71 어딘지 여쭌 말 ('어린이집') — 다음 말씀으로 그 자리만 바꾼다
        String say = "";      // 1.71 PC 가 여쭌 말
    }

    private CoachRoute() {
    }

    // ---------- 1.71 들를 곳 ('코엑스 들러서 집까지 길안내해 줘', 연락 창구 5d4b) ----------

    private static final String STOP = "(?:들러서?|들렀다가?|들렸다가?|들르고|들렸?러서|거쳐서?|경유해서?|경유하고|찍고|갔다가)";
    private static final Pattern VIA = Pattern.compile("(?<=\\S) ?" + STOP + "(?=\\s+\\S)");
    /** '집에 가는 길에 코엑스 들러서 안내해 줘'·'집까지 코엑스 들러서 길안내해 줘' = 도착지를 먼저 말씀하신 것. */
    private static final Pattern GOAL_FIRST = Pattern.compile("^(.{1,30}?)(?:(?:까지|으로|로|에)? ?가는 ?길에|까지|으로|로) (.{1,40} ?" + STOP + ") ((?:길 ?안내|길 ?찾|안내|경로|내비|네비|가 ?줘|가자|데려).*)$");

    static boolean stops(String dest) {
        return dest != null && VIA.matcher(dest).find();
    }

    /** 마지막으로 가실 곳 ('코엑스 들러서 집' → '집'). */
    static String goalOf(String dest) {
        Matcher m = VIA.matcher(dest);
        int at = 0;
        while (m.find()) at = m.end();
        return dest.substring(at).trim();
    }

    /** PC 가 아는 말로 (들렀다가·거쳐·경유 → 들러서·거쳐서·경유해서). */
    private static String stopWords(String dest) {
        return dest.replaceAll("(?<=\\S) ?(?:들러|들렀다가?|들렸다가?|들르고|들렸?러서)(?=\\s+\\S)", " 들러서").replaceAll("(?<=\\S) ?거쳐(?=\\s+\\S)", " 거쳐서")
                .replaceAll("(?<=\\S) ?(?:경유|경유하고)(?=\\s+\\S)", " 경유해서").replaceAll("\\s+", " ").trim();
    }

    private static final Pattern APP_URL = Pattern.compile("kakaomap://route\\?[\\w.,=&-]{5,600}");

    /** PC 가 준 카카오맵 주소. 모양이 다르거나 들를 곳이 없으면 빈 글. 출발지를 말씀하지 않으셨으면 떼어 내 지금 계신 곳에서 출발한다 (PC 는 폰이 어디 있는지 몰라 집으로 볼 수 있다). */
    static String appUrl(String s, boolean from) {
        String u = s == null ? "" : s.trim();
        if (!APP_URL.matcher(u).matches() || !u.contains("vp=")) return "";
        return from ? u : u.replaceFirst("([?&])sp=[^&]*(&|$)", "$1").replaceAll("[?&]$", "");
    }

    /** '코엑스·약국 들러 ' (없으면 빈 글). */
    static String stopLine(Nav n) {
        StringBuilder b = new StringBuilder();
        for (Place p : n.via) b.append(b.length() == 0 ? "" : " → ").append(p.name);
        return b.length() == 0 ? "" : b.append(" 들러 ").toString();
    }

    private static final Pattern QUOTED = Pattern.compile("[‘'\"“]([^’'\"”]{1,30})[’'\"”]");

    /** PC 가 "어느 ‘어린이집’에 들를까요?" 하고 되물었으면 말씀하신 글에 든 그 이름. */
    static String unsure(String dest, String error) {
        Matcher m = QUOTED.matcher(error == null ? "" : error);
        while (m.find()) if (!m.group(1).trim().isEmpty() && dest.contains(m.group(1).trim())) return m.group(1).trim();
        return "";
    }

    // ---------- 말 읽기 ----------

    private static final Pattern WANT = Pattern.compile("길 ?안내|길 ?찾기|길(을|좀| 좀)? ?찾아|내비(게이션)?|네비(게이션)?|경로 ?(안내|검색|찾|보여|알려)|안내|가는 ?(길|방법|법)|어떻게 ?가|데려다");
    private static final Pattern STRONG = Pattern.compile("길 ?안내|길 ?찾기|길(을|좀| 좀)? ?찾아|경로 ?(안내|검색|찾|보여|알려)");
    private static final Pattern BOOKED = Pattern.compile("(방금 ?|아까 ?|지난번 ?|어제 ?)?예약(한|했던|해 ?둔|된) ?(곳|데|식당|가게|집)");
    /** 길안내가 아닌 일, 다른 지도 앱을 부르신 말 → 있던 길로. */
    private static final Pattern OTHER = Pattern.compile("예약|취소|보내|전해|카톡|문자|메시지|메세지|답장|메일|알람|일정|캘린더|유튜브|영상|게임|검색|노래|음악|네이버 ?(지도|맵|앱|로|에서)|티맵|티멥|t ?map|구글 ?(지도|맵|로|에서)"
            + "|애플 ?지도|카카오 ?(내비|네비|t|티|택시)|(꺼|끄)(줘|고|기|라| )|종료|그만|멈춰|중지|정지|설정|배워|가르쳐|기억|저장|즐겨 ?찾기|얼마나|몇 ?(분|시간|시)|요약|읽어|안내 ?(문|메일|방송|장|데스크|견|창)", Pattern.CASE_INSENSITIVE);
    private static final Pattern KAKAO = Pattern.compile("카카오 ?(맵|지도)( ?앱)?(을|를)?( ?(으로|로|에서|에다가?|에|열어서|열어 ?가지고|열어|열고|켜서|켜고|켜|써서|이용해서))*");
    private static final String HEAD = "자비스야|자비스|코치야|코치|저기|음|어|아|그럼|그러면|이제|나|내가|나를|지금|빨리|바로|좀|오늘|혹시|일단|다시";
    private static final Pattern MY_PLACE = Pattern.compile("^((지금|현재|내|나|내가) ?)*(여기|있는 ?(곳|데)|위치|현 ?위치|현재)$");
    private static final Pattern MODE = Pattern.compile("(?<=^|\\s)(대중 ?교통|버스|지하철|전철|자동차|승용차|차|운전|택시|도보|걸어|걷기|뛰어|자전거)( ?(으로|로|타고|해서|서|이용해서))?(?=\\s|$)");
    private static final Pattern POLITE = Pattern.compile("(안내|시작|부탁|드려|찾아|알려|보여|검색|실행|켜|틀어|찍어|열어|해|하|줄래|줄 ?수 ?있|주세요|주라|줘|줄|주|봐|보자|달라고|달라|라고|라니까|할래|할게|싶어|좀|한번|빨리|바로|지금|얼른|이요|요|으로|로|을|를|까지|좀만|야|자비스|코치|제발|어|아|기|니|가|데려다|[.!?~, ])*");
    private static final Pattern NEAR = Pattern.compile("(제일|가장|젤)? ?(가까운|가까이 ?있는|근처|주변|인근|부근)( ?에)?( ?있는)?");
    private static final Pattern KIND = Pattern.compile("(주유소|주차장|공영 ?주차장|편의점|약국|병원|은행|화장실|카페|커피숍|마트|충전소|전기차 ?충전소|세차장|식당|맛집|밥집|ATM|PC방|찜질방|사우나|빵집|문구점|휴게소|정류장|버스 ?정류장|지하철역|경찰서|소방서|우체국|주민센터|공원)", Pattern.CASE_INSENSITIVE);
    /** 1.49 장소가 아닌 것을 안내해 달라는 말. */
    private static final Pattern NOT_PLACE = Pattern.compile("설정|화면|사용|방법|기능|메뉴|버튼|단추|순서|절차|내용|날씨|뉴스|가격|요금|할인|이벤트|신청|가입|등록|주문|배송|결제|환불|규정|정책|코치|자비스|이거|그거|저거|이것|그것|어떻게|무엇|뭐|왜|전체|다음|단계|음성|도움말|업데이트|버전|처음|다시|계속|하나씩|차근차근|자세히|친절|천천히|.*(는지|하는 ?거|하는 ?법|할지|게|대로)$");
    private static final Pattern THERE = Pattern.compile("(아까 ?)?(거기|그 ?(곳|데|식당|가게|집|장소))");
    private static final Pattern HERE = Pattern.compile("여기|이곳|이 ?(곳|가게|식당|집|장소|주소|데)|(화면에?|여기) ?(있는|나온|보이는) ?(곳|데|가게|식당|주소|장소)");
    /** '로'로 끝나는 진짜 이름 (을지로 길안내). 그 밖의 '로'는 말끝. */
    private static final Pattern ROAD = Pattern.compile("(을지|종|충무|세종|세종대|퇴계|테헤란|신사동 ?가로수|가로수|경리단|대학|원효|율곡|압구정|언주|학동|도산대|영동대|올림픽대|강남대|송파대|남부순환|경춘|동일|천호대|삼청|소월|만리재|양재대|서초대|구로|디지털|[가-힣]{1,4}대)로$|^구로$");
    private static final Pattern PLACEY = Pattern.compile("(역|동|구|시|읍|점|집|회사|병원|의원|공항|터미널|타워|빌딩|호텔|리조트|공원|학교|대학교|구청|시청|센터|마트|백화점|아울렛|시장|식당|카페|교회|성당|절|주유소|주차장|휴게소|박물관|미술관|경기장|아파트|단지|몰|플라자|해수욕장|\\d번지|\\d)$");
    private static final Pattern END = Pattern.compile("(까지|으로|로|에|가는|가자|가려고|가고 ?싶어|가고 ?싶은데|갈 ?건데|갈 ?거야|갈래|가야 ?(돼|해|되는데|하는데|함)|쪽|방향|좀|한번|빨리|다시|바로|지금|도착)$");

    static String mode(String text) {
        Matcher m = MODE.matcher(text == null ? "" : text);
        while (m.find()) {
            String w = m.group(1).replace(" ", "");
            if (m.group(2) == null && !w.matches("대중교통|도보|걸어|자전거")) continue; // '차'·'버스'만으로는 (버스 정류장 …)
            return w.matches("대중교통|버스|지하철|전철") ? TRANSIT : w.matches("도보|걸어|걷기|뛰어") ? FOOT : w.equals("자전거") ? BIKE : CAR;
        }
        return "";
    }

    private static String noMode(String s) {
        Matcher m = MODE.matcher(s);
        StringBuffer b = new StringBuffer();
        while (m.find()) m.appendReplacement(b, m.group(2) == null && !m.group(1).replace(" ", "").matches("대중교통|도보|걸어|자전거") ? Matcher.quoteReplacement(m.group()) : " ");
        m.appendTail(b);
        return tidy(b.toString());
    }

    private static String tidy(String s) {
        return s.replaceAll("[\"'“”‘’?!~]|[.,](?!\\d)", " ").replaceAll("\\s+", " ").trim();
    }

    /** 길안내를 시키신 말이면 어디로·어디서·무엇을 타고, 아니면 null (있던 길로). */
    static Nav parse(String text) {
        String t = tidy(text == null ? "" : text);
        Matcher first = GOAL_FIRST.matcher(t);
        if (first.matches()) t = first.group(2) + " " + first.group(1) + "까지 " + first.group(3);
        if (t.isEmpty() || t.length() > 80 || !WANT.matcher(t).find()) return null;
        boolean booked = BOOKED.matcher(t).find();
        if (booked) t = tidy(BOOKED.matcher(t).replaceAll(" 거기"));
        if (OTHER.matcher(t).find()) return null;
        boolean kakao = KAKAO.matcher(t).find();
        Nav n = new Nav();
        String by = mode(t);
        if (!by.isEmpty()) n.by = by;
        t = noMode(tidy(KAKAO.matcher(t).replaceAll(" ")));
        Matcher w = WANT.matcher(t);
        if (!w.find()) return null;
        String word = w.group(), head = t.substring(0, w.start()).trim(), tail = t.substring(w.end()).trim();
        boolean strong = STRONG.matcher(t).find(), plain = word.equals("안내"), drive = word.startsWith("내비") || word.startsWith("네비");
        String rest = POLITE.matcher(tail).replaceFirst("").trim(); // 시키는 말 뒤에 남은 말
        if (!rest.isEmpty()) {
            if (!head.isEmpty()) return null; // '강남역 길안내하고 음악 틀어 줘' 는 두 가지 일
            head = rest; // '길안내해 줘 강남역까지'
        }
        boolean to = head.matches(".*\\S(까지|으로|로|에)( 좀| 한번| 빨리| 지금)?$");
        String d = place(head, n);
        boolean placey = head.matches(".*\\S까지( 좀| 한번| 빨리| 지금)?$") || to && (PLACEY.matcher(d).find() || HERE.matcher(d).matches() || THERE.matcher(d).matches())
                || word.matches("가는.*|어떻게.*") && PLACEY.matcher(d).find();
        boolean stops = stops(d);
        if (stops) d = stopWords(d);
        n.maybe = plain && !strong && !kakao && !placey && d.length() >= 2 && (stops || d.length() <= 20 && d.split(" ").length <= 4) && !NOT_PLACE.matcher(d).find();
        if (!strong && !kakao && !(drive && !d.isEmpty()) && !placey && !n.maybe) return null; // '설정 안내해 줘'·'이 일을 어떻게 가야 해'
        if (d.isEmpty() && !strong) return null; // '내비 켜 줘' 는 앱 열기
        if (d.length() > (stops ? 78 : 40)) return null;
        n.go = plain || drive || t.contains("안내") || word.startsWith("데려");
        n.dest = d;
        settle(n);
        if (n.maybe && (n.near || !n.point.isEmpty())) n.maybe = false;
        return n;
    }

    /** 1.49 말씀하신 이름이 통째로(띄어쓰기는 무시) 들어 있는 곳인지 — 길안내인지 확실하지 않은 말에 쓴다. */
    static boolean sure(String dest, Place p) {
        String n = flat(p.name), a = n + flat(p.address);
        if (n.contains(flat(dest))) return true;
        boolean in = false;
        for (String w : dest.trim().split("\\s+")) {
            if (!a.contains(flat(w))) return false;
            in |= n.contains(flat(w));
        }
        return in;
    }

    /** 앞뒤의 군말을 떼고 목적지만 ('A에서 B까지'의 A 는 n.from 으로). */
    private static String place(String s, Nav n) {
        String d = tidy(s), was;
        do {
            was = d;
            d = d.replaceFirst("^(" + HEAD + ")(?=\\s|$)", "").trim();
        } while (!d.equals(was));
        Matcher f = Pattern.compile("^(.{1,30}?)(에서부터|에서|부터|서)\\s+(?:출발(?:해서|해|하는)?\\s+)?(.+)$").matcher(d);
        if (n != null && f.matches() && (!f.group(2).equals("서") || f.group(1).matches("여기|거기|저기"))) {
            if (!MY_PLACE.matcher(f.group(1).trim()).matches()) n.from = f.group(1).trim();
            d = f.group(3).trim();
        }
        do {
            was = d;
            if (ROAD.matcher(d).find() || d.matches(".*[가-힣]로")  && d.length() <= 2) break;
            d = END.matcher(d).replaceFirst("").trim();
        } while (!d.equals(was) && !d.isEmpty());
        if (d.length() >= 4 && (d.endsWith("을") && batchim(d.charAt(d.length() - 2)) > 0 || d.endsWith("를") && batchim(d.charAt(d.length() - 2)) == 0)) d = d.substring(0, d.length() - 1);
        do {
            was = d;
            d = d.replaceFirst("^(" + HEAD + ")(?=\\s)", "").trim();
        } while (!d.equals(was));
        return d;
    }

    private static void settle(Nav n) {
        if (THERE.matcher(n.dest).matches()) n.point = "there";
        else if (HERE.matcher(n.dest).matches()) n.point = "here";
        if (!n.point.isEmpty()) n.dest = "";
        if (stops(n.dest)) { // '근처 주유소 들러서 집' 은 근처 찾기가 아니다
            n.open = false;
            return;
        }
        Matcher m = NEAR.matcher(n.dest);
        if (m.find()) {
            String left = tidy(m.replaceFirst(" "));
            if (!left.isEmpty()) {
                n.near = true;
                n.dest = left;
            }
        } else if (KIND.matcher(n.dest).matches()) n.near = true;
        n.open = n.dest.isEmpty() && n.point.isEmpty();
    }

    private static final Pattern FIX = Pattern.compile("^(아니(야|요|라)?|아냐|그게 ?아니라)(\\s|$)|말고\\s");
    private static final Pattern ORDER = Pattern.compile("(열어|켜|꺼|틀어|보내|지워|찾아|눌러|알려|읽어|적어|닫아|올려|내려|넘겨|써|사)( ?(줘|주세요|봐|줄래))|\\?$|뭐|언제|누구|왜");

    /** 방금 한 길안내에 이어서 하는 말 ('버스로'·'문정점으로'·'2번'·'아니 역삼역'), 아니면 null. */
    static Nav follow(String text, Nav p) {
        if (p == null || text == null) return null;
        String t = tidy(text);
        if (t.isEmpty() || t.length() > 40 || OTHER.matcher(t).find()) return null;
        String by = mode(t);
        String left = noMode(t);
        if (!by.isEmpty() && !p.open && POLITE.matcher(left.replaceAll("말고|대신|바꿔서?|갈래|갈게|가자|가는|길", " ").trim()).replaceFirst("").trim().isEmpty()) {
            Nav n = copy(p);
            n.by = by;
            return n;
        }
        if (!p.asked.isEmpty()) {
            int k = pick(t, p.asked);
            if (k >= 0) {
                Nav n = copy(p);
                n.to = p.asked.get(k);
                n.dest = n.to.name;
                return n;
            }
        }
        boolean fix = FIX.matcher(t).find();
        if (!p.open && !fix || ORDER.matcher(t).find() && !WANT.matcher(t).find()) return null;
        String s = left.replaceFirst("^.*말고\\s", "").replaceFirst("^(아니(야|요|라)?|아냐|그게 ?아니라)\\s*", "");
        s = s.replaceFirst("(이요|요|이야|야|이라고|라고|입니다|이에요|예요)$", "").trim();
        Matcher w = WANT.matcher(s);
        if (w.find()) s = s.substring(0, w.start()).trim();
        s = s.replaceFirst("(가자|가 ?줘|가줘|갈래|갈게|해 ?줘|할게|해)$", "").trim();
        Nav n = new Nav();
        n.by = by.isEmpty() ? p.by : by;
        n.go = p.go;
        n.from = p.from;
        String d = place(s, n);
        if (!p.fill.isEmpty() && !d.isEmpty() && d.length() <= 30 && !stops(d) && !d.matches("응|어|네|예|그래|좋아|됐어|아니|아냐|싫어|몰라|취소|그냥|고마워|알겠어|오케이")) { // 1.71 여쭌 그 자리만 바꾼다
            n.dest = p.dest.replace(p.fill, d.contains(p.fill) || !d.matches(".*(점|역|동|구|쪽|근처)") ? d : d + " " + p.fill);
            n.from = p.from;
            return n;
        }
        if (d.isEmpty() || d.length() > 30 || d.matches("응|어|네|예|그래|좋아|됐어|아니|아냐|싫어|몰라|취소|그냥|고마워|알겠어|오케이")) return null;
        n.dest = !p.brand.isEmpty() && !flat(d).contains(flat(p.brand)) && d.matches(fix ? ".*점" : ".*(점|역|동|구|쪽|근처)") ? p.brand + " " + d : d;
        settle(n);
        return n;
    }

    static Nav copy(Nav p) {
        Nav n = new Nav();
        n.dest = p.dest;
        n.from = p.from;
        n.by = p.by;
        n.go = p.go;
        n.near = p.near;
        n.to = p.to;
        n.start = p.start;
        n.via.addAll(p.via);
        n.app = p.app;
        return n;
    }

    private static final String[] NUMS = {"첫", "두", "세", "네", "다섯"}, KOR = {"일", "이", "삼", "사", "오"};

    static int pick(String text, List<Place> l) {
        String t = flat(text);
        Matcher m = Pattern.compile("^(\\d)(번|번째)?(으로|로|요|이요|가자|해줘|안내해줘|길안내해줘)*$").matcher(t);
        int k = m.find() ? m.group(1).charAt(0) - '1' : -1;
        for (int i = 0; k < 0 && i < NUMS.length; i++) if (t.matches("^" + NUMS[i] + "번째.*|^" + KOR[i] + "번(으로|이요|요)?.*")) k = i;
        if (k >= 0) return k < l.size() ? k : -1;
        String d = flat(place(t, null));
        int hit = -1;
        for (int i = 0; d.length() >= 2 && i < l.size(); i++) if (flat(l.get(i).name + l.get(i).address).contains(d)) {
            if (hit >= 0) return -1; // 둘 이상 맞음
            hit = i;
        }
        return hit;
    }

    // ---------- PC 자비스의 답 ----------

    private static String enc(String s) {
        try {
            return java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20").replace("*", "%2A").replace("~", "%7E");
        } catch (java.io.UnsupportedEncodingException e) {
            return "";
        }
    }

    /** from 을 비우면 PC 가 아는 위치(없으면 집)에서 재어 본다 — 좌표만 쓰므로 어디든 된다. candidates = 같은 이름이 여럿이면 다 달라는 표시 (모르는 PC 는 무시). */
    static String lookup(String dest, String from) {
        return "/api/route/lookup?destination=" + enc(dest) + (from.isEmpty() ? "" : "&origin=" + enc(from)) + "&mode=car&candidates=1";
    }

    private static final Pattern LOOKUP = Pattern.compile("/api/route/lookup\\?destination=[0-9A-Za-z%._-]{1,760}(&origin=[0-9A-Za-z%._-]{1,600})?&mode=car&candidates=1");

    static boolean allowed(String path) {
        return LOOKUP.matcher(path).matches();
    }

    static Place place(JSONObject o) {
        if (o == null) return null;
        Place p = new Place();
        p.name = o.optString("name", "").trim();
        p.address = o.optString("address", "").trim();
        p.lat = o.optDouble("lat", 0);
        p.lng = o.optDouble("lng", 0);
        return p.lat > 32 && p.lat < 39.5 && p.lng > 123 && p.lng < 133 ? p : null; // 우리나라 밖이면 잘못 읽은 것
    }

    static List<Place> places(JSONArray a) {
        List<Place> l = new ArrayList<>();
        for (int i = 0; a != null && i < a.length() && l.size() < 5; i++) {
            Place p = place(a.optJSONObject(i));
            if (p != null && !p.name.isEmpty()) l.add(p);
        }
        return l;
    }

    static String flat(String s) {
        return s == null ? "" : s.replaceAll("[\\s·,.()\\-]+", "").toLowerCase(Locale.ROOT);
    }

    /** 찾은 곳이 말씀하신 곳인지: 가장 긴 낱말의 글자가 차례대로 이름에 들어 있어야 한다 ('인천공항' = '인천국제공항'). */
    static boolean fits(String dest, Place p) {
        String d = flat(dest), n = flat(p.name), a = n + flat(p.address);
        if (d.matches("(우리|내)?(집|회사)|직장|사무실|본사")) return n.contains("집") || n.contains("회사");
        Matcher num = Pattern.compile("(로|길|동|리)\\d+").matcher(d);
        if (num.find()) return a.contains(d.substring(num.start() + 1, num.end())) || !p.address.isEmpty() && Pattern.compile("\\d").matcher(p.address).find();
        String most = "";
        for (String w : dest.trim().split("\\s+")) if (flat(w).length() > most.length()) most = flat(w);
        return in(most, n) || in(most, a) && a.contains(most);
    }

    private static boolean in(String w, String s) {
        int k = 0;
        for (int i = 0; i < s.length() && k < w.length(); i++) if (s.charAt(i) == w.charAt(k)) k++;
        return !w.isEmpty() && k == w.length();
    }

    /** 가게 이름만 말씀하셔서 지점 하나를 PC 가 아무렇게나 고른 것인지 ('스타벅스' → '스타벅스 부산서면점'). */
    static boolean chain(String dest, Place p) {
        String d = flat(dest), n = flat(p.name);
        return !d.endsWith("점") && n.startsWith(d) && n.substring(d.length()).matches(".{2,14}점");
    }

    // ---------- 카카오맵 주소 ----------

    static String url(Nav n) {
        return "kakaomap://route?" + (n.start == null ? "" : "sp=" + n.start.at() + "&") + "ep=" + n.to.at() + "&by=" + n.by;
    }

    static String search(String word) {
        return "kakaomap://search?q=" + enc(word);
    }

    /** 카카오맵 앱이 없을 때 (공식 '지도 URL'). */
    static String web(Nav n) {
        return n.to == null ? "https://map.kakao.com/link/search/" + enc(n.dest) : "https://map.kakao.com/link/to/" + enc(n.to.name.replace(",", " ")) + "," + n.to.at();
    }

    // ---------- 카카오맵 화면 ----------

    private static final Pattern START = Pattern.compile("(길 ?)?안내 ?시작(하기)?|내비( ?게이션)? ?(안내 ?)?시작|(이 ?경로로 ?)?안내 ?받기");
    private static final Pattern NO_FROM = Pattern.compile("출발지(를)?( ?(입력|검색|선택|설정)(해 ?(주세요|보세요)|하세요)?)?");
    private static final Pattern MINE = Pattern.compile("(내|현재|현) ?위치(로|에서)?( ?(출발|설정|선택))?");

    private static int one(List<CoachStep.Cell> c, Pattern p) {
        for (int i = 0; i < c.size(); i++) if (c.get(i).click && c.get(i).enabled && p.matcher(c.get(i).s()).matches()) return i;
        return -1;
    }

    static int startAt(List<CoachStep.Cell> c) {
        return one(c, START);
    }

    private static final Pattern DRIVING = Pattern.compile("안내 ?(종료|중지|끝내기)|\\d+ ?(m|km|미터|킬로미터) ?(앞|후).*|.*(앞|후)에서? ?(우회전|좌회전|직진|유턴).*");

    /** 안내가 이미 시작된 화면인지. */
    static boolean driving(List<CoachStep.Cell> c) {
        for (CoachStep.Cell x : c) if (DRIVING.matcher(x.s()).matches()) return true;
        return false;
    }

    /** 출발지가 비어 있으면 그 칸. */
    static int noFrom(List<CoachStep.Cell> c) {
        return one(c, NO_FROM);
    }

    static int mine(List<CoachStep.Cell> c) {
        return one(c, MINE);
    }

    private static final Pattern STREET = Pattern.compile("(?:[가-힣]{2,7}(?:특별자치도|특별자치시|특별시|광역시|도|시)? )?(?:[가-힣]{1,5}[시군구] ){0,2}(?:[가-힣]{1,6}[읍면] )?[가-힣0-9]{1,12}(?:로|길) ?\\d{1,4}(?:-\\d{1,3})?(?!\\d|분|명|원|번 ?출구)");

    /** '여기로 길안내해 줘': 화면에 보이는 도로명 주소가 하나뿐일 때 그것. */
    static String address(List<CoachStep.Cell> c) {
        String hit = "";
        for (CoachStep.Cell x : c) {
            Matcher m = STREET.matcher(x.s());
            if (!m.find()) continue;
            String a = m.group().trim();
            if (!hit.isEmpty() && !flat(hit).endsWith(flat(a)) && !flat(a).endsWith(flat(hit))) return "";
            if (a.length() > hit.length()) hit = a;
        }
        return hit;
    }

    private static int batchim(char c) {
        return c < 0xAC00 || c > 0xD7A3 ? 0 : (c - 0xAC00) % 28;
    }

    /** '강남역으로'·'우리 집으로'·'을지로로'. */
    static String to(String s) {
        int k = s.isEmpty() ? 0 : batchim(s.charAt(s.length() - 1));
        return s + (k == 0 || k == 8 ? "로" : "으로");
    }

    static String how(String by) {
        return TRANSIT.equals(by) ? "대중교통" : FOOT.equals(by) ? "걷는 길" : BIKE.equals(by) ? "자전거" : "자동차";
    }
}
