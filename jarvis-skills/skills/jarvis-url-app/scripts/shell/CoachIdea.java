package app.jarvis.urlapp;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 1.35 화면을 보고 하는 제안 (찰스님 "화면 보고 제안하는 것도 좀 더 센스 있게").
 * 지금 화면에 실제로 있는 것 + 누르면 코치가 바로 해 줄 수 있는 일만 말한다. 누구나 아는 사용법은 말하지 않는다.
 * 판단은 폰 안에서만 하고 화면 글은 저장하지 않는다 (어떤 제안을 누르고 닫았는지만 센다). 안드로이드 없이 시험할 수 있는 규칙만 둔다.
 */
final class CoachIdea {
    private CoachIdea() {
    }

    static final class Idea {
        final String kind, key, title, text, say; // 종류 · 같은 내용을 또 말하지 않으려는 이름 · 제목 · 글 · 누르면 시킬 말
        boolean pc; // PC 자비스에게 맡길 일 (가격 찾기)

        Idea(String kind, String key, String title, String text, String say) {
            this.kind = kind;
            this.key = kind + ":" + key;
            this.title = title;
            this.text = text;
            this.say = say;
        }
    }

    // ---------- 언제 말할지: 닫으신 제안은 점점 뜸하게, 누르신 제안은 다시 ----------

    static final int SHOWN = 0, DONE = 1, CLOSED = 2, PASSED = 3;

    static final class Stat {
        int points, shown, done, closed; // points: 닫음 +2, 그냥 지나감 +1, 누름 −3
        long at;
    }

    static Map<String, Stat> stats(String json) {
        Map<String, Stat> m = new LinkedHashMap<>();
        try {
            JSONObject o = new JSONObject(json == null || json.isEmpty() ? "{}" : json);
            for (java.util.Iterator<String> i = o.keys(); i.hasNext(); ) {
                String k = i.next();
                JSONObject x = o.optJSONObject(k);
                if (x == null) continue;
                Stat s = new Stat();
                s.points = x.optInt("p", 0);
                s.shown = x.optInt("n", 0);
                s.done = x.optInt("y", 0);
                s.closed = x.optInt("x", 0);
                s.at = x.optLong("at", 0);
                m.put(k, s);
            }
        } catch (Exception ignored) {
            // 깨진 값이면 처음부터
        }
        return m;
    }

    static String json(Map<String, Stat> m) {
        JSONObject o = new JSONObject();
        try {
            for (Map.Entry<String, Stat> e : m.entrySet()) {
                Stat s = e.getValue();
                o.put(e.getKey(), new JSONObject().put("p", s.points).put("n", s.shown).put("y", s.done).put("x", s.closed).put("at", s.at));
            }
        } catch (Exception ignored) {
            // 넣을 수 없는 값 없음
        }
        return o.toString();
    }

    /** 이 종류를 다시 말해도 되는 때까지: 3분에서 시작해 지나치면 두 배, 닫으면 네 배씩 (반나절까지). 1.43: 전에는 5분에서 세 배씩 사흘까지라, 몇 번 지나치기만 해도 며칠 조용했다. */
    static long waitMs(int points) {
        long w = 3 * 60_000L;
        for (int i = 0; i < points && w < 12 * 3600_000L; i++) w *= 2;
        return Math.min(w, 12 * 3600_000L);
    }

    /** 1.43 하루 지날 때마다 한 점씩 풀린다. */
    private static int points(Stat s, long now) {
        return now < s.at ? s.points : (int) Math.max(0, s.points - (now - s.at) / (24 * 3600_000L));
    }

    /** 1.43 PC 에 다시 묻기까지: 다른 앱으로 넘어갔으면 바로, 같은 앱이면 12초. 그 앱에서 할 말이 없던 것이 이어지면 조금씩 뜸하게 (1분까지). */
    static long askGap(boolean otherApp, int dry) {
        long w = otherApp ? 3000 : 12_000;
        for (int i = 2; i < dry && w < 60_000; i++) w *= 2;
        return Math.min(w, 60_000);
    }

    static boolean may(Map<String, Stat> m, String kind, long now) {
        Stat s = m.get(kind);
        return s == null || now - s.at >= waitMs(points(s, now)) || now < s.at;
    }

    /** 같은 내용은 하루에 한 번. */
    static boolean fresh(Map<String, Stat> m, String key, long now) {
        Stat s = m.get(hash(key));
        return s == null || now - s.at >= 24 * 3600_000L || now < s.at;
    }

    static void react(Map<String, Stat> m, String kind, int how, long now) {
        Stat s = m.get(kind);
        if (s == null) m.put(kind, s = new Stat());
        s.points = points(s, now);
        if (how == SHOWN) {
            s.shown++;
            s.at = now;
        } else if (how == DONE) {
            s.done++;
            s.points = Math.max(0, s.points - 3);
        } else if (how == CLOSED) {
            s.closed++;
            s.points = Math.min(8, s.points + 2);
        } else s.points = Math.min(8, s.points + 1);
    }

    /** 이 내용을 말했다고 적어 둔다 (글 자체가 아니라 셈한 값만, 60개까지). */
    static void said(Map<String, Stat> m, String key, long now) {
        Stat s = new Stat();
        s.at = now;
        m.remove(hash(key));
        m.put(hash(key), s);
        int k = 0;
        for (String x : m.keySet()) if (x.startsWith("#")) k++;
        for (java.util.Iterator<String> i = m.keySet().iterator(); i.hasNext() && k > 60; ) if (i.next().startsWith("#")) {
            i.remove();
            k--;
        }
    }

    private static String hash(String key) {
        return "#" + Integer.toHexString(key.hashCode());
    }

    // ---------- 폰 안에서 바로 하는 제안 ----------

    private static final Set<String> STORES = new HashSet<>(Arrays.asList("com.coupang.mobile", "com.elevenst", "com.ebay.kr.gmarket", "com.ebay.kr.auction", "kr.co.ssg", "com.musinsa.store",
            "net.bucketplace", "com.oliveyoung", "com.dbs.kurly.m2", "com.lotteon", "com.tmon", "com.wemakeprice", "com.alibaba.aliexpresshd", "com.nhn.android.search", "com.nhn.android.shopping",
            "com.android.chrome", "com.sec.android.app.sbrowser"));

    static boolean gallery(String pkg) {
        return "com.sec.android.gallery3d".equals(pkg) || "com.google.android.apps.photos".equals(pkg);
    }

    /** 이 앱에서 폰이 스스로 짚어 줄 것이 있을 수 있는지 (아니면 화면을 더 읽지 않는다). */
    static boolean worth(String pkg, String label, boolean home, List<CoachMemo.Route> routes, List<CoachMemo.Spot> spots) {
        if (CoachPolicy.fileApp(pkg) || gallery(pkg) || STORES.contains(pkg)) return true;
        if (!spots.isEmpty() && shopApp(pkg, label)) return true;
        for (CoachMemo.Route r : routes) if (r.when.size() > 1 && (home || pkg.equals(r.app()))) return true;
        return false;
    }

    private static boolean shopApp(String pkg, String label) {
        return CoachBook.NAVER_MAP.equals(pkg) || CoachBook.NAVER.equals(pkg) || label != null && label.replace(" ", "").contains("캐치테이블");
    }

    private static final Pattern FULL = Pattern.compile("(저장 ?공간|내장 ?메모리|용량)(이|가)? ?(거의 )?(부족|모자라|가득|없)");
    private static final Pattern WON = Pattern.compile("(\\d{1,3}(,\\d{3})+|\\d{4,8}) ?원");
    private static final Pattern BUY = Pattern.compile("장바구니( ?(담기|에 담기))?|(바로 ?)?구매( ?하기)?|바로 ?구매|구입하기|사러 ?가기|선물하기");
    private static final Pattern NOT_NAME = Pattern.compile("배송|리뷰|상품평|쿠폰|적립|할인|혜택|도착|무료|카드|판매자|문의|로켓|원$|개월|찜|공유|검색|옵션|수량|품절|광고|http");
    private static final Pattern SHOTS = Pattern.compile("(스크린샷|캡처|Screenshots?)[^0-9]{0,6}(\\d{1,3}(,\\d{3})+|\\d{3,6}) ?(장|개)?", Pattern.CASE_INSENSITIVE);

    /**
     * 지금 화면에서 바로 해 드릴 수 있는 일 (급한 것 먼저, 셋까지).
     * rows = 파일 앱이면 보이는 파일들 · cells = 화면의 글·자리 · hour/minute 은 now 로 셈한다.
     */
    static List<Idea> ideas(String pkg, String label, boolean home, List<CoachStep.Cell> cells, List<CoachPolicy.FileRow> rows, List<CoachMemo.Route> routes, List<CoachMemo.Spot> spots, long now) {
        List<Idea> out = new ArrayList<>();
        StringBuilder all = new StringBuilder();
        for (CoachStep.Cell c : cells) all.append(c.s()).append('\n');
        if (FULL.matcher(all).find())
            out.add(new Idea("space", pkg, "💾 저장 공간이 모자란다고 떠 있어요", "옛 버전·중복 파일을 찾아 정리할까요? 지울 목록을 먼저 보여 드리고, 허락하신 것만 지워요.", CLEAN));
        if (CoachPolicy.fileApp(pkg) && rows != null && !rows.isEmpty()) {
            List<String> del = CoachPolicy.cleanupTargets(rows, true, true).get(0);
            if (!del.isEmpty())
                out.add(new Idea("files", String.join("|", del), "🧹 지울 만한 파일이 보여요", "‘" + CoachPolicy.cut(del.get(0), 40) + "’" + (del.size() > 1 ? " 등 " + del.size() + "개가" : "가")
                        + " 옛 버전이거나 복사본이에요. 이 폴더를 끝까지 찾아서 목록을 보여 드리고, 허락하신 것만 지울까요?", CLEAN));
        }
        if (gallery(pkg)) {
            Matcher m = SHOTS.matcher(all.toString().replace('\n', ' '));
            if (m.find() && num(m.group(2)) >= 100)
                out.add(new Idea("shots", m.group(2), "📸 캡처 사진이 " + m.group(2) + "장 있어요", "골라서 휴지통으로 보낼까요? 몇 장인지 먼저 보여 드리고, 안드로이드 확인 창에서 허용하셔야 옮겨져요.", "캡처한 사진 지워 줘"));
        }
        if (shopApp(pkg, label)) for (CoachMemo.Spot s : spots) {
            if (s.times < 1 || !CoachStep.titled(cells, s.name) || !CoachStep.detail(cells, height(cells))) continue;
            out.add(new Idea("spot", s.name, "🍽 전에 예약한 곳이네요", "‘" + s.name + "’" + (s.people > 0 ? " · 지난번 " + s.people + "명" : "") + (s.time.isEmpty() ? "" : " " + CoachBook.clock(s.time))
                    + ". 또 예약할까요? 누르고 날짜·시간만 말씀해 주세요.", s.name + " 예약해 줘"));
            break;
        }
        Idea h = habit(pkg, home, routes, now);
        if (h != null) out.add(h);
        if (STORES.contains(pkg)) {
            String[] p = product(cells);
            if (p != null) {
                Idea i = new Idea("price", p[0], "🔎 다른 데 가격도 볼까요?", "‘" + CoachPolicy.cut(p[0], 50) + "’ " + p[1] + " — 다른 쇼핑몰 가격을 PC 자비스가 찾아서 알려 드려요.", CoachPolicy.cut(p[0], 80) + " 최저가 알아봐 줘 (지금 보는 곳은 " + p[1] + ")");
                i.pc = true;
                out.add(i);
            }
        }
        while (out.size() > 3) out.remove(out.size() - 1);
        return out;
    }

    static final String CLEAN = "옛 버전 파일이랑 중복 파일 찾아서 지워 줘";

    private static int num(String s) {
        try {
            return Integer.parseInt(s.replace(",", ""));
        } catch (RuntimeException e) {
            return 0;
        }
    }

    private static int height(List<CoachStep.Cell> c) {
        int h = 0;
        for (CoachStep.Cell x : c) h = Math.max(h, x.b);
        return h;
    }

    /** 상품 화면이면 {이름, 값}: 값과 사기 단추가 있고, 이름처럼 긴 글이 하나 뚜렷할 때만. */
    static String[] product(List<CoachStep.Cell> c) {
        boolean buy = false;
        int prices = 0;
        String price = "";
        for (CoachStep.Cell x : c) {
            String t = x.s().trim();
            if (BUY.matcher(t).matches()) buy = true;
            Matcher m = WON.matcher(t);
            if (t.length() <= 24 && m.find()) {
                prices++;
                if (price.isEmpty()) price = m.group();
            }
        }
        if (!buy || price.isEmpty() || prices > 8) return null; // 값이 여럿이면 목록이지 상품 하나가 아니다
        String best = "";
        for (CoachStep.Cell x : c) {
            String t = x.s().replaceAll("\\s+", " ").trim();
            if (x.edit || t.length() < 10 || t.length() > 120 || NOT_NAME.matcher(t).find() || !t.contains(" ") || t.matches(".*(요|다|죠|까)[.!?]?$")) continue;
            if (t.length() > best.length()) best = t;
        }
        return best.isEmpty() ? null : new String[]{best, price};
    }

    /** 이 시간·이 앱에서 되풀이해 시키신 일. 방금(3시간 안) 했으면 말하지 않는다. */
    static Idea habit(String pkg, boolean home, List<CoachMemo.Route> routes, long now) {
        CoachMemo.Route best = null;
        int most = 0;
        boolean timed = false;
        for (CoachMemo.Route r : routes) {
            if (r.bad > 0 || r.when.isEmpty() || now - r.when.get(r.when.size() - 1) < 3 * 3600_000L) continue;
            boolean here = pkg.equals(r.app());
            if (!here && !home) continue;
            int near = 0, days = 0;
            long last = -1;
            for (long w : r.when) {
                if (apart(w, now) <= 90) near++;
                if (day(w) != last) days++;
                last = day(w);
            }
            boolean at = near >= 2 && days >= 2; // 다른 날에도 이 시간에
            if (!at && !(here && days >= 3)) continue;
            int score = near * 2 + days + (at ? 10 : 0);
            if (score <= most) continue;
            best = r;
            most = score;
            timed = at;
        }
        if (best == null) return null;
        return new Idea("habit", best.said + day(now), "⚡ 지난번처럼 해 드릴까요?", "“" + CoachPolicy.cut(best.said, 60) + "” — " + (timed ? "이 시간에 자주 시키셨어요." : "이 앱에서 자주 시키셨어요.") + " 누르면 바로 해요.", best.said);
    }

    /** ✨ 지금 봐줘에서만: 이 앱에서 가장 많이 시키신 일. */
    static Idea again(String pkg, List<CoachMemo.Route> routes) {
        CoachMemo.Route best = null;
        for (CoachMemo.Route r : routes) if (r.bad == 0 && pkg.equals(r.app()) && (best == null || r.when.size() + r.used > best.when.size() + best.used)) best = r;
        return best == null ? null : new Idea("again", best.said, "⚡ 이 앱에서 시키셨던 일", "“" + CoachPolicy.cut(best.said, 60) + "” — 누르면 전에 한 대로 바로 해요.", best.said);
    }

    private static long apart(long a, long b) { // 하루 가운데 몇 분 떨어졌는지
        Calendar x = Calendar.getInstance(), y = Calendar.getInstance();
        x.setTimeInMillis(a);
        y.setTimeInMillis(b);
        int d = Math.abs(x.get(Calendar.HOUR_OF_DAY) * 60 + x.get(Calendar.MINUTE) - y.get(Calendar.HOUR_OF_DAY) * 60 - y.get(Calendar.MINUTE));
        return Math.min(d, 1440 - d);
    }

    private static long day(long t) {
        Calendar x = Calendar.getInstance();
        x.setTimeInMillis(t);
        return x.get(Calendar.YEAR) * 400L + x.get(Calendar.DAY_OF_YEAR);
    }

    // ---------- PC 자비스가 준 팁 거르기 ----------

    /** 화면을 보낼 때 같이 보내는 부탁 (서버는 180자까지 읽는다). */
    static String brief(boolean manual, List<String> before) {
        StringBuilder b = new StringBuilder(manual ? "지금 이 화면에서 제일 도움 될 일 하나만. " : "자동 보기. ");
        b.append("누구나 아는 사용법은 빼고 화면에 적힌 이름·숫자를 그대로 짚어서. action 은 화면에 있는 단추 이름으로.");
        if (!manual) b.append(" 마땅치 않으면 useful=false.");
        for (int i = before.size() - 1; i >= 0 && b.length() < 140; i--) b.append(i == before.size() - 1 ? " 이미 한 말: " : " / ").append(CoachPolicy.cut(before.get(i), 24));
        return b.length() > 180 ? b.substring(0, 180) : b.toString();
    }

    private static final Pattern BLAND = Pattern.compile("(확인|활용|이용|사용|참고|검색|탐색|선택|시도|설정|조정|비교|체크|클릭|살펴|둘러|찾아|눌러|열어|골라) ?(해|하여)? ?(보세요|보시|주세요|봐요|하세요)|수 있(어요|습니다|답니다)|편리|다양한|원하(는|시는)|추천(해요|드려요|합니다)");
    private static final Pattern CANNED = Pattern.compile("클릭 ?가능한 ?요소 ?\\d+개|원하시는 ?작업을 ?말로");
    private static final Set<String> COMMON = new HashSet<>(Arrays.asList(("검색 메뉴 확인 취소 닫기 더보기 설정 알림 전체 로그인 공유 저장 편집 삭제 추가 뒤로 다음 이전 완료 선택 화면 버튼 목록 내용 정보 사용 이용 상품 리뷰 가격 옵션 필터 정렬 지도 경로 사진 동영상 "
            + "영상 파일 폴더 페이지 사이트 구독 좋아요 댓글 재생 카테고리 추천 최근 인기 즐겨찾기 장바구니 구매 주문 배송 할인 쿠폰 이벤트 혜택 고객센터 도움말 검색창 검색어 홈화면 앱 지금 오늘 내일 바로 여기 하기 보기 열기 새로 업데이트 "
            + "유튜브 네이버 쿠팡 카카오톡 구글 삼성 자비스 찰스님").split(" ")));

    private static List<String> words(String s) {
        List<String> out = new ArrayList<>();
        for (String w : s.toLowerCase(Locale.ROOT).split("[^0-9a-z가-힣,:.%]+")) {
            w = w.replaceAll("^[,:.]+|[,:.]+$", "");
            if (w.length() >= 2 && !COMMON.contains(w) && !out.contains(w)) out.add(w);
        }
        return out;
    }

    /** 화면에 있는 말을 몇 가지나 짚었는지 (긴 이름·숫자는 둘로 친다). */
    static int touches(String say, List<String> screen) {
        String t = say == null ? "" : say.toLowerCase(Locale.ROOT);
        Set<String> hit = new HashSet<>();
        int n = 0;
        for (String x : screen) for (String w : words(x)) {
            if (w.length() < 3 && !w.matches("\\d{2}") || !t.contains(w) || !hit.add(w)) continue;
            n += w.length() >= 5 || w.matches("[\\d,:.%]{3,}(원|개|명|시|분|건|장)?") ? 2 : 1;
        }
        return n;
    }

    /** PC 자비스가 준 팁을 보여 줄 만하면 빈 글, 아니면 그 까닭. 화면에 없는 단추를 하라는 말이면 [▶]만 뺀다. */
    static String dull(CoachPolicy.Tip t, List<String> screen, List<String> before) {
        String say = t.title + " " + t.tip + " " + t.action;
        if (CANNED.matcher(say).find()) return "정해진 말";
        if (!t.translated.isEmpty()) { // 1.51 외국어 화면을 우리말로 옮긴 글은 화면의 글자와 겹치지 않는 것이 당연하다
            for (String b : before) if (alike(b, t.title + " " + t.tip) >= 0.6) return "전에 한 말";
            return "";
        }
        int n = touches(say, screen);
        if (n == 0 && !t.vision) return "화면에 있는 것을 짚지 않음"; // 1.38 사진을 보고 한 말은 글자 목록에 없는 것을 짚을 수 있다
        if (n < 2 && BLAND.matcher(t.tip).find()) return "누구나 아는 말";
        for (String b : before) if (alike(b, t.title + " " + t.tip) >= 0.6) return "전에 한 말";
        if (!t.action.isEmpty() && !t.vision && touches(t.action, screen) == 0) t.action = "";
        return "";
    }

    /** 두 말의 낱말이 겹치는 정도 (0~1, 짧은 쪽 기준). */
    static double alike(String a, String b) {
        Set<String> x = new HashSet<>(words(a)), y = new HashSet<>(words(b));
        if (x.isEmpty() || y.isEmpty()) return 0;
        int same = 0;
        for (String w : x) for (String v : y) if (w.equals(v) || w.length() >= 3 && v.length() >= 3 && (w.startsWith(v) || v.startsWith(w))) {
            same++;
            break;
        }
        return (double) same / Math.min(x.size(), y.size());
    }
}
