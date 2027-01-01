package app.jarvis.urlapp;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

// 1.44 가게 이름을 말하지 않은 예약 (찰스님 2026-12-23 "고깃집이든 너가 추천해서 예약해달라고 하면 못하네?"): 캐치테이블 목록을 폰이 읽고 고른다.
// 고르는 기준: 그 시간에 자리가 있는 곳 → 말한 음식·지역 → 별점(평가가 적으면 덜 믿음) · 인원을 받는 곳. 고른 까닭은 확인 카드에 그대로 보인다.
// 목록에 없는 것은 지어내지 않는다. 안드로이드 없이 시험할 수 있다 (test/CoachTests.java).
final class CoachFind {
    private CoachFind() { }

    static final int MAX = 4; // 차례로 해 볼 가게 수

    static final class Shop {
        String name = "", region = "", kind = "";
        double rate;
        int count, max; // 평가 수 · 한 번에 받는 인원 (0 = 안 적힘)
        boolean slots, shut; // 시간 단추를 봤는지 · 그날 마감·휴무·전화만
        boolean open; // 그날 '예약 가능'이라고 적힘
        final Set<String> times = new TreeSet<>(); // 누를 수 있는 시간 HH:mm

        String key() {
            return name.replace(" ", "") + "|" + region;
        }

        void merge(Shop o) {
            slots |= o.slots;
            shut |= o.shut;
            open |= o.open;
            times.addAll(o.times);
            if (max == 0) max = o.max;
            if (rate == 0) {
                rate = o.rate;
                count = o.count;
            }
        }
    }

    /** 앱에서 고를 예약인지: 가게 이름은 없고 지역이나 음식을 말함. '송도 갈비'처럼 이름일 수도 있는 말은 추천을 부탁했을 때만. */
    static boolean wanted(CoachBook.Req r) {
        return !r.cancel && r.place.isEmpty() && r.places.isEmpty() && !"naver".equals(r.app) && (r.reco || r.maybe.isEmpty()) && !(r.area.isEmpty() && r.food.isEmpty())
                && !r.date.isEmpty() && !r.time.isEmpty() && r.people > 0;
    }

    /** 목록 주소에 붙일 날짜·시간·인원 (가게 주소의 '공유' 모양과 같은 이름). 앱이 모르면 그냥 목록만 뜬다. */
    static String extra(CoachBook.Req r) {
        return "&date=" + r.date.substring(2).replace("-", "") + "&time=" + r.time.replace(":", "") + "&personCount=" + r.people + "&isInitialDate=0";
    }

    // ---------- 음식 ----------

    private static final String[][] GROUPS = {
            {"고깃집|고기집|고기|삼겹살|돼지갈비|돼지고기|갈비", "육류|고기|구이|한우|갈비|삼겹"},
            {"소갈비|소고기|한우", "육류|소고기|한우|갈비"},
            {"곱창|막창", "곱창|막창|육류|구이"},
            {"횟집|회|해산물|대게|조개구이|해물탕|아구찜|낙지|쭈꾸미|주꾸미|장어", "해물|생선|해산물|회|장어|사시미|일식"},
            {"스시|초밥|오마카세", "스시|초밥|오마카세|사시미"},
            {"일식|돈까스|돈가스|라멘|우동", "일식|스시|이자카야|돈카츠|돈까스|라멘|우동|소바|일본|사시미|야키토리|샤브"},
            {"이자카야|술집|호프", "이자카야|술집|호프|바|펍|와인|주점|포차|야키토리"},
            {"중식|중국집|딤섬|훠궈|마라탕|양꼬치", "중식|중국|딤섬|훠궈|마라|양꼬치"},
            {"양식|파스타|이탈리안|스테이크|피자|브런치", "양식|파스타|이탈리아|이탈리안|스테이크|피자|프랑스|프렌치|브런치|비스트로|다이닝|유러피안|스페인|컨템포러리|아메리칸"},
            {"한식|한정식|보쌈|족발|백숙|국밥|보리밥|쌈밥|비빔밥", "한식|한정식|보쌈|족발|백숙|국|탕|솥밥"},
            {"카페", "카페|디저트|베이커리|브런치|차"},
            {"치킨|햄버거|버거", "치킨|닭|버거|아메리칸"},
            {"샤브샤브|샤브", "샤브|전골|일식"},
            {"태국음식|베트남음식|쌀국수", "태국|베트남|쌀국수|아시아|동남아"},
    };

    static String plain(String food) {
        return food.replaceAll("(집|맛집|전문점|요리|음식점|식당)$", "");
    }

    /** 말한 음식과 맞는지: 2 = 맞음, 1 = 모름(업종이 안 적혔거나 처음 보는 음식), 0 = 다른 음식. */
    static int fits(String food, Shop s) {
        if (food.isEmpty()) return 1;
        String f = plain(food), all = s.name + " " + s.kind;
        if (f.length() >= 2 && all.contains(f)) return 2;
        for (String[] g : GROUPS) {
            if (!food.matches("(" + g[0] + ")집?") && !f.matches(g[0])) continue;
            return s.kind.isEmpty() ? 1 : Pattern.compile(g[1]).matcher(s.kind).find() ? 2 : 0;
        }
        return s.kind.isEmpty() ? 1 : 0;
    }

    /** 찾을 말들, 좁은 것부터. */
    static List<String> queries(CoachBook.Req r) {
        LinkedHashSet<String> l = new LinkedHashSet<>();
        String a = r.area.trim(), s = a.isEmpty() ? "" : CoachBook.stem(a.substring(a.lastIndexOf(' ') + 1)), f = r.food;
        boolean meat = f.matches("고깃집|고기집|고기");
        if (!f.isEmpty()) {
            l.add((a + " " + (meat ? "고깃집" : f)).trim());
            String p = meat ? "고기" : plain(f);
            if (p.length() >= 2) l.add((s + " " + p).trim());
        }
        if (!a.isEmpty()) {
            l.add(a);
            l.add(s);
        }
        return new ArrayList<>(l);
    }

    // ---------- 목록 읽기 ----------

    private static final Pattern ROW = Pattern.compile("^([가-힣A-Za-z0-9/ ]{1,16}?) · ([가-힣A-Za-z,/& ]{1,24})$"), RATE = Pattern.compile("^([0-5]\\.\\d)$"), COUNT = Pattern.compile("^\\(\\s*([\\d,]+)\\+?\\s*\\)$"),
            SLOT = Pattern.compile("^(오전|오후) ?(\\d{1,2}):(\\d{2})$"), SIZE = Pattern.compile("최대 ?(\\d{1,3}) ?명"),
            CLOSED = Pattern.compile("예약이 모두 마감|온라인 예약을 받지 않는|예약은 전화로 ?확인|휴무일이에요|예약 가능한 테이블이 없"), OTHERS = Pattern.compile("(이런|비슷한).{0,8}(맛집|식당|매장|가게).{0,6}어때요|어때요\\?$"),
            STATE = Pattern.compile("^예약 ?(가능|마감|전화 ?문의|오픈 ?전)$|^휴무(일)?$"), CHIP_DAY = Pattern.compile("(오늘|내일|(\\d{1,2})\\.(\\d{1,2})) ?\\([월화수목금토일]\\)");

    /** 지금 보이는 목록의 가게들, 위에서 아래로. '이런 맛집은 어때요?' 아래의 가게와 결과 없는 화면은 뺀다. */
    static List<Shop> read(List<CoachStep.Cell> c, int H, java.time.LocalDate day, java.time.LocalDate today) {
        List<Shop> out = new ArrayList<>();
        if (CoachStep.none(c)) return out;
        int stop = Integer.MAX_VALUE;
        for (CoachStep.Cell x : c) if (x.cy() > H * 0.1 && x.s().length() < 60 && OTHERS.matcher(x.s()).find()) stop = Math.min(stop, x.t);
        List<CoachStep.Cell> rows = new ArrayList<>();
        List<String[]> what = new ArrayList<>();
        for (CoachStep.Cell x : c) {
            if (x.edit || x.t >= stop || x.cy() < H * 0.1) continue;
            Matcher m = ROW.matcher(x.kind.isEmpty() ? x.s() : (x.s().replaceAll(" ?·$", "") + " · " + x.kind));
            if (!m.matches() || m.group(1).matches(".*(영업|점심|저녁|날짜|인원).*") || m.group(2).matches(".*(영업|점심|저녁).*")) continue;
            rows.add(x);
            what.add(new String[]{m.group(1).trim(), m.group(2).trim()});
        }
        List<CoachStep.Cell> names = new ArrayList<>();
        for (CoachStep.Cell x : rows) { // 이름 = 그 줄 바로 위에서 가장 큰 글 (배지·상 이름은 작다)
            CoachStep.Cell best = null;
            for (CoachStep.Cell y : c) {
                if (y == x || y.edit || y.s().length() < 2 || y.s().length() > 30 || !y.text.isEmpty() && y.text.equals(x.text) || y.b < x.t - x.h() || y.b > x.t + x.h() * 0.4 || y.l > x.r || y.r < x.l - x.w() * 3 || y.cy() < H * 0.08) continue;
                if (RATE.matcher(y.s()).matches() || COUNT.matcher(y.s()).matches() || ROW.matcher(y.s()).matches()) continue;
                if (best == null || y.h() > best.h() * 1.15 || y.h() > best.h() * 0.87 && y.l < best.l) best = y;
            }
            names.add(best);
        }
        for (int i = 0; i < rows.size(); i++) {
            CoachStep.Cell x = rows.get(i), n = names.get(i);
            if (n == null) continue;
            int end = stop;
            for (int k = 0; k < rows.size(); k++) if (rows.get(k).t > x.b && names.get(k) != null) end = Math.min(end, names.get(k).t);
            Shop s = new Shop();
            s.name = n.s().replaceAll("\\s*[0-5]\\.\\d\\s*\\(.*$", "").trim();
            s.region = what.get(i)[0];
            s.kind = what.get(i)[1];
            CoachStep.Cell chip = null;
            for (CoachStep.Cell y : c) {
                String t = y.s();
                Matcher m;
                if (Math.abs(y.cy() - x.cy()) <= x.h() * 0.6 && y.r <= x.l + 4) {
                    if ((m = RATE.matcher(t)).matches()) s.rate = Double.parseDouble(m.group(1));
                    else if ((m = COUNT.matcher(t)).matches()) s.count = Integer.parseInt(m.group(1).replace(",", ""));
                }
                if (y.t < x.t || y.t >= end) continue;
                if ((m = SIZE.matcher(t)).find()) s.max = Integer.parseInt(m.group(1));
                else if ((m = SLOT.matcher(t)).matches()) {
                    s.slots = true;
                    if (y.enabled) s.times.add(CoachBook.time(m.group(1) + " " + m.group(2) + "시 " + m.group(3) + "분"));
                } else if (CLOSED.matcher(t).find()) s.shut = true;
                else if ((m = CHIP_DAY.matcher(t)).find() && day.equals(m.group(1).equals("오늘") ? today : m.group(1).equals("내일") ? today.plusDays(1) : on(today, m))) chip = y;
            }
            if (chip != null) for (CoachStep.Cell y : c) { // 그날 단추 아래의 '예약 가능'
                if (y.t < chip.t || y.t > chip.b + chip.h() || y.cx() < chip.l - chip.w() / 2 || y.cx() > chip.r + chip.w() / 2) continue;
                Matcher m = STATE.matcher(y.s());
                if (!m.matches()) continue;
                if ("가능".equals(m.group(1))) s.open = true;
                else s.shut = true;
            }
            if (s.name.length() >= 2) out.add(s);
        }
        return out;
    }

    private static java.time.LocalDate on(java.time.LocalDate today, Matcher m) {
        try {
            java.time.LocalDate d = java.time.LocalDate.of(today.getYear(), Integer.parseInt(m.group(2)), Integer.parseInt(m.group(3)));
            return d.isBefore(today) ? d.plusYears(1) : d;
        } catch (RuntimeException e) {
            return today.minusYears(1);
        }
    }

    /** 걸러 보기 단추에 그 지역이 들어가 있는지 (앱이 그 역 근처로 걸러 준 목록: '문정역'으로 찾으면 '지역' 대신 '문정역'). */
    static boolean filtered(List<CoachStep.Cell> c, String area) {
        if (area.isEmpty() || !CoachStep.resultPage(c)) return false;
        String a = area.substring(area.lastIndexOf(' ') + 1);
        int y = -1;
        for (CoachStep.Cell x : c) if (x.s().matches("필터( ?\\d+)?|음식 ?종류|오늘 ?방문")) y = x.cy();
        for (CoachStep.Cell x : c) if (y >= 0 && x.s().equals(a) && Math.abs(x.cy() - y) <= Math.max(8, x.h())) return true;
        return false;
    }

    // ---------- 고르기 ----------

    static boolean near(CoachBook.Req r, Shop s) {
        if (r.area.isEmpty()) return true;
        for (String a : r.area.split(" ")) {
            String t = CoachBook.stem(a);
            for (String g : s.region.split("[/ ]")) if (g.length() >= 2 && (g.contains(t) || t.contains(g))) return true;
            if (t.length() >= 2 && s.name.contains(t)) return true;
        }
        return false;
    }

    /** 원하신 시간에서 몇 분 떨어진 자리가 있는지. 0 = 그 시간, -1 = 시간표를 못 봄, 9999 = 자리 없음. */
    static int gap(CoachBook.Req r, Shop s) {
        if (!s.slots) return -1;
        int best = 9999;
        for (String t : s.times) best = Math.min(best, Math.abs(CoachBook.minutes(t) - CoachBook.minutes(r.time)));
        return best;
    }

    static double score(CoachBook.Req r, Shop s) {
        double v = (s.rate * s.count + 4.2 * 30) / (s.count + 30) * 10; // 평가가 적은 별점은 평균 쪽으로
        if (s.rate == 0) v -= 1;
        if (gap(r, s) == 0) v += 12;
        else if (s.open) v += 5;
        if (fits(r.food, s) == 2) v += 4;
        if (!r.food.isEmpty() && s.name.contains(plain(r.food))) v += 1;
        if (near(r, s)) v += 8; // 역으로 걸러 준 목록에도 먼 동네가 섞일 수 있다
        if (r.people >= 6 && s.max >= r.people) v += 2;
        return v;
    }

    /** 갈 수 없는 곳을 뺀 목록, 좋은 곳부터. late = 그 시간은 없고 90분 안의 다른 시간만 있는 곳들. */
    static List<Shop> best(CoachBook.Req r, java.util.Collection<Shop> all, boolean filtered, List<Shop> late) {
        List<Shop> l = new ArrayList<>();
        for (Shop s : all) {
            boolean no = s.shut || s.max > 0 && s.max < r.people || fits(r.food, s) == 0 || !filtered && !near(r, s);
            for (String x : r.skip) no |= x.replace(" ", "").equals(s.name.replace(" ", ""));
            int g = gap(r, s);
            if (no || g > 90) continue;
            if (g <= 0) l.add(s);
            else if (late != null) late.add(s);
        }
        l.sort((a, b) -> Double.compare(score(r, b), score(r, a)));
        if (late != null) late.sort((a, b) -> gap(r, a) != gap(r, b) ? gap(r, a) - gap(r, b) : Double.compare(score(r, b), score(r, a)));
        return l;
    }

    /** 더 내려 보지 않아도 되는지: 그 시간에 자리가 있는 곳 둘이면 바로, 시간표가 안 보이는 목록이면 셋. */
    static boolean enough(CoachBook.Req r, List<Shop> good) {
        int sure = 0;
        for (Shop s : good) if (gap(r, s) == 0) sure++;
        return sure >= 2 || good.size() >= 3 && sure == 0 || good.size() >= MAX;
    }

    static String nearest(CoachBook.Req r, Shop s) {
        String b = "";
        for (String t : s.times) if (b.isEmpty() || Math.abs(CoachBook.minutes(t) - CoachBook.minutes(r.time)) < Math.abs(CoachBook.minutes(b) - CoachBook.minutes(r.time))) b = t;
        return b;
    }

    /** 고른 까닭 (목록에서 읽은 것만). */
    static String why(CoachBook.Req r, Shop s) {
        List<String> l = new ArrayList<>();
        if (s.rate > 0) l.add("별점 " + s.rate + (s.count > 0 ? " (" + s.count + "명)" : ""));
        l.add(s.region + " · " + s.kind);
        if (gap(r, s) == 0) l.add("목록에 " + CoachBook.clock(r.time) + " 자리가 보임");
        else if (s.open) l.add("그날 예약 가능");
        if (s.max > 0) l.add("최대 " + s.max + "명");
        return "제가 고른 곳이에요 — " + String.join(", ", l) + "." + (near(r, s) ? "" : "\n⚠ 지역이 '" + s.region + "'(으)로 나와요 (말씀하신 곳: " + r.area + ").");
    }

    /** 말한 시간은 없고 가까운 시간만 있을 때 여쭙는 글. r.offer 에 그 시간을 적는다. */
    static String ask(CoachBook.Req r, Shop s) {
        r.offer = nearest(r, s);
        return CoachBook.query(r) + " " + CoachBook.when(r) + "\n" + CoachBook.clock(r.time) + "에 되는 곳은 못 찾았어요. 「" + s.name + "」" + (s.rate > 0 ? " (별점 " + s.rate + ")" : "") + "은(는) " + CoachBook.clock(r.offer)
                + "가 돼요.\n이 시간으로 할까요? ('응'이라고 하시거나 다른 시간·지역을 말씀해 주세요)";
    }

    static String names(Map<String, String> picks) {
        return String.join(", ", picks.keySet());
    }
}
