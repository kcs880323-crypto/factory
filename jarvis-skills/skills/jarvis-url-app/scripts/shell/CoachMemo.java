package app.jarvis.urlapp;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * 1.35 한 번 한 일 기억하기 (찰스님 "정말 센스있는, 한 번 한 건 기억해서 또 할 때는 엄청 빠른 학습형 비서").
 * ① 식당: 부른 이름 → 앱에 적힌 진짜 이름·가게 번호·전화·지난번 인원과 시간. 다음에는 검색하지 않고 그 가게의 예약 창을 바로 연다.
 * ② 길: 시킨 일을 끝까지 하면서 누른 차례. 같은 말을 또 하면 PC 에 묻지 않고 그대로 한다.
 * 모두 폰 안에만 두고 서버에 보내지 않는다. 안드로이드 없이 시험할 수 있는 순수 규칙만 여기 둔다.
 */
final class CoachMemo {
    private CoachMemo() { }

    static final int SPOTS = 40, ROUTES = 40, STEPS = 12;
    static final long PHONE_ONLY_MS = 30L * 86_400_000L;

    // ---------- ① 식당 ----------

    static final class Spot {
        String name = "", app = "", ref = "", area = "", tel = "", time = "";
        int people, times; // 지난번 인원 · 예약까지 끝낸 횟수
        long at;
        final List<String> says = new ArrayList<>(); // 찰스님이 부른 이름들
        final Map<String, Long> phoneOnly = new LinkedHashMap<>(); // 이 앱에서는 전화로만 받음 (언제 봤는지)
        final Map<String, String> answers = new LinkedHashMap<>(); // 신청서 물음에 답하신 것

        JSONObject json() {
            JSONObject o = new JSONObject();
            try {
                JSONObject p = new JSONObject(), a = new JSONObject();
                for (Map.Entry<String, Long> e : phoneOnly.entrySet()) p.put(e.getKey(), e.getValue());
                for (Map.Entry<String, String> e : answers.entrySet()) a.put(e.getKey(), e.getValue());
                o.put("name", name).put("app", app).put("ref", ref).put("area", area).put("tel", tel).put("time", time).put("people", people).put("times", times).put("at", at)
                        .put("says", new JSONArray(says)).put("phone", p).put("answers", a);
            } catch (Exception ignored) {
                // 넣을 수 없는 값 없음
            }
            return o;
        }

        static Spot of(JSONObject o) {
            if (o == null || o.optString("name", "").isEmpty()) return null;
            Spot s = new Spot();
            s.name = CoachPolicy.cut(o.optString("name", ""), 40);
            s.app = o.optString("app", "");
            s.ref = o.optString("ref", "").matches("[A-Za-z0-9_-]{22}") ? o.optString("ref", "") : "";
            s.area = CoachPolicy.cut(o.optString("area", ""), 20);
            s.tel = CoachPolicy.cut(o.optString("tel", ""), 20);
            s.time = o.optString("time", "").matches("\\d{2}:\\d{2}") ? o.optString("time", "") : "";
            s.people = o.optInt("people", 0);
            s.times = o.optInt("times", 0);
            s.at = o.optLong("at", 0);
            JSONArray a = o.optJSONArray("says");
            for (int i = 0; a != null && i < a.length() && i < 8; i++) if (!a.optString(i, "").isEmpty()) s.says.add(CoachPolicy.cut(a.optString(i, ""), 40));
            JSONObject p = o.optJSONObject("phone"), w = o.optJSONObject("answers");
            if (p != null) for (java.util.Iterator<String> k = p.keys(); k.hasNext(); ) {
                String x = k.next();
                s.phoneOnly.put(x, p.optLong(x, 0));
            }
            if (w != null) for (java.util.Iterator<String> k = w.keys(); k.hasNext(); ) {
                String x = k.next();
                s.answers.put(x, w.optString(x, ""));
            }
            return s;
        }

        /** 목록에 보일 한 줄. */
        String line() {
            return name + (area.isEmpty() || name.contains(area) ? "" : " (" + area + ")") + " · " + appName(app) + (people > 0 && !time.isEmpty() ? " · 지난번 " + CoachBook.clock(time) + " " + people + "명" : "")
                    + (says.isEmpty() || says.size() == 1 && flat(says.get(0)).equals(flat(name)) ? "" : " · 부르신 이름: " + String.join(", ", says));
        }
    }

    static String appName(String kind) {
        return "catch".equals(kind) ? "캐치테이블" : "map".equals(kind) ? "네이버 지도" : "네이버";
    }

    static List<Spot> spots(String json) {
        List<Spot> l = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(json == null || json.isEmpty() ? "[]" : json);
            for (int i = 0; i < a.length() && l.size() < SPOTS; i++) {
                Spot s = Spot.of(a.optJSONObject(i));
                if (s != null) l.add(s);
            }
        } catch (Exception ignored) {
            // 깨진 저장분은 버린다
        }
        return l;
    }

    static String spotsJson(List<Spot> l) {
        JSONArray a = new JSONArray();
        for (Spot s : l) a.put(s.json());
        return a.toString();
    }

    private static String flat(String s) {
        return s == null ? "" : s.replaceAll("[\\s·()\\[\\]'\"「」]", "");
    }

    /** 이름을 이루는 말의 줄기: '송도갈비 문정역점' → {문정, 송도갈비}. */
    private static TreeSet<String> stems(String s) {
        TreeSet<String> t = new TreeSet<>();
        for (String w : (s == null ? "" : s.trim()).split("[\\s·()]+")) if (!w.isEmpty() && !w.matches("본점|직영점|지점")) t.add(CoachBook.stem(w));
        return t;
    }

    /** 두 이름이 같은 말로 되어 있는지: '문정송도갈비' = '송도갈비 문정역점' = '문정 송도갈비'. */
    static boolean same(String a, String b) {
        if (flat(a).isEmpty() || flat(b).isEmpty()) return false;
        return flat(a).equals(flat(b)) || stems(a).equals(stems(b)) || glued(a, b) || glued(b, a);
    }

    /** 붙여 쓴 이름 one 이, 띄어 쓴 이름 many 의 말들로만 되어 있는지. */
    static boolean glued(String one, String many) {
        String[] ws = many.trim().split("\\s+");
        if (one.trim().contains(" ") || ws.length < 2) return false;
        String rest = flat(one);
        for (String w : ws) {
            String s = CoachBook.stem(flat(w));
            if (s.length() < 2 || !rest.contains(s)) return false;
            rest = rest.replaceFirst(Pattern.quote(s), "|");
        }
        return rest.replace("|", "").matches("(역|동)?점?"); // 1.36 '송도갈비문정점' = '송도갈비 문정역점'
    }

    private static final Pattern AGAIN = Pattern.compile("(지난 ?번|저번|전번|요전|전에|예전에|그때|늘|항상|맨날|자주|단골).{0,10}?(거기|그곳|곳|데|집|가게|식당|처럼|대로|그대로|똑같이|같이)|지난 ?번 ?(예약|식당|가게)|또 ?거기");
    private static final Pattern LIKE = Pattern.compile("(지난 ?번|저번|전번|그때|늘|항상).{0,14}?(처럼|대로|그대로|똑같이|같이)");

    /** '지난번 거기'·'늘 가던 데'라고 하셨는지. */
    static boolean recalls(String text) {
        return text != null && AGAIN.matcher(text).find();
    }

    /** 예약 말에서 '지난번에 갔던 거기'를 뗀 것 (가게 이름으로 읽히지 않게). */
    static String plain(String text) {
        return text == null ? "" : text.replaceAll("(지난 ?번|저번|전번|요전|전|예전|그때|늘|항상|맨날|자주|단골)(에|처럼|이랑|하고|과|와|의)?\\s?((갔|갔었|예약했|예약한|갔던|가던|가는|먹었|먹은|했)\\S*\\s?)*(거기|그곳|곳|데|집|가게|식당)?(로|으로|에|처럼|이랑|랑|하고|과|와|를|을)?(?=\\s|$)", " ")
                .replaceAll("(?<![가-힣])또 ?거기(로|에)?|(?<![가-힣])(똑같이|그대로|같이|같은 ?데|같은 ?곳)(로|으로)?(?![가-힣])", " ").replaceAll("\\s+", " ").trim();
    }

    /** 전에 예약한 가게를 부르는 예약 말인지 ('지난번 거기 예약해 줘', '몽탄 예약해 줘'). */
    static boolean calls(String text, List<Spot> l) {
        if (l == null || l.isEmpty() || text == null || !CoachPc.bookTalk(text)) return false;
        if (recalls(text)) return true;
        String t = flat(text);
        for (Spot s : l) {
            if (t.contains(flat(s.name))) return true;
            for (String x : s.says) if (flat(x).length() >= 2 && t.contains(flat(x))) return true;
        }
        return false;
    }

    /** '지난번처럼'이라 시간·인원까지 같은 것으로 해도 되는지. */
    static boolean likeLast(String text) {
        return text != null && LIKE.matcher(text).find();
    }

    /** 말한 가게와 같은 기억 (없으면 null). 지점을 말하지 않았으면('송도갈비') 예약까지 해 본 곳이 하나뿐일 때만. */
    static Spot find(List<Spot> l, String place, String area) {
        if (l == null || flat(place).length() < 2) return null;
        String full = (area == null || area.isEmpty() || place.contains(area) ? "" : area + " ") + place;
        Spot hit = null;
        for (Spot s : l) {
            boolean ok = same(s.name, full) || full.equals(place) && same(s.name, place);
            for (String x : s.says) ok |= same(x, full);
            if (!ok) continue;
            if (hit == null || s.at > hit.at) hit = s;
        }
        if (hit != null || !full.equals(place) || stems(place).size() > 1) return hit;
        for (Spot s : l) { // '송도갈비'만 말함 → 지난번에 예약까지 한 그 지점
            boolean in = s.times > 0 && (flat(s.name).contains(flat(place)));
            for (String x : s.says) in |= s.times > 0 && stems(x).contains(CoachBook.stem(flat(place)));
            if (!in) continue;
            if (hit != null) return null; // 여러 곳이면 묻는다
            hit = s;
        }
        return hit;
    }

    /** '지난번 거기'가 가리키는 곳: 말 속에 이름이 있으면 그곳, 없으면 가장 최근에 예약한 곳. */
    static Spot last(List<Spot> l, String text) {
        Spot hit = null;
        String t = flat(text);
        for (Spot s : l) if (t.contains(flat(s.name)) && (hit == null || s.at > hit.at)) hit = s;
        if (hit != null) return hit;
        for (Spot s : l) if (s.times > 0 && (hit == null || s.at > hit.at)) hit = s;
        if (hit == null) for (Spot s : l) if (hit == null || s.at > hit.at) hit = s;
        return hit;
    }

    /** 앱에서 확인한 가게를 기억한다 (이미 있으면 고친다). done = 예약까지 끝남. */
    static Spot learn(List<Spot> l, String name, String app, String ref, String said, String area, String time, int people, String tel, Map<String, String> answers, boolean done, long now) {
        if (flat(name).length() < 2) return null;
        Spot s = null;
        for (Spot x : l) if (x.app.equals(app) && (flat(x.name).equals(flat(name)) || !ref.isEmpty() && ref.equals(x.ref))) s = x;
        if (s == null) {
            s = new Spot();
            l.add(s);
        }
        s.name = name;
        s.app = app;
        if (ref.matches("[A-Za-z0-9_-]{22}")) s.ref = ref;
        if (!area.isEmpty()) s.area = area;
        if (!tel.isEmpty()) s.tel = tel;
        if (done || s.times == 0) {
            s.time = time;
            s.people = people;
        }
        if (answers != null) s.answers.putAll(answers);
        if (done) s.times++;
        s.at = now;
        if (!said.isEmpty()) {
            boolean had = false;
            for (String x : s.says) had |= flat(x).equals(flat(said));
            if (!had) s.says.add(said);
            while (s.says.size() > 6) s.says.remove(0);
        }
        l.sort((a, b) -> Long.compare(b.at, a.at));
        while (l.size() > SPOTS) l.remove(l.size() - 1);
        return s;
    }

    /** 그 앱에서는 전화로만 받는 곳이라고 30일 안에 봤는지. */
    static boolean phoneOnly(Spot s, String app, long now) {
        Long at = s == null ? null : s.phoneOnly.get(app);
        return at != null && now - at < PHONE_ONLY_MS && now >= at;
    }

    /** 가게의 예약 창을 그날·그 시간으로 여는 캐치테이블 주소 (가게 번호를 알 때). */
    static String shopUrl(String ref, String date, String time, int people) {
        if (!ref.matches("[A-Za-z0-9_-]{22}")) return "";
        String d = date.replaceAll("\\D", ""), t = time.replaceAll("\\D", "");
        return "https://app.catchtable.co.kr/ct/shop/" + ref + "?type=DINING" + (d.length() == 8 ? "&date=" + d.substring(2) : "") + (t.length() == 4 ? "&time=" + t : "")
                + (people > 0 ? "&personCount=" + people + "&isInitialDate=0" : ""); // 사이트의 '공유' 주소와 같은 모양: 날짜·시간·인원이 골라진 채로 열린다 (실제 사이트에서 확인)
    }

    private static final Pattern REF = Pattern.compile("/(?:shopinfo|rv)/s([A-Za-z0-9_-]{22})/");

    /** 가게 화면의 사진 주소에서 가게 번호 (없으면 빈 글). */
    static String refIn(String url) {
        Matcher m = REF.matcher(url == null ? "" : url);
        return m.find() ? m.group(1) : "";
    }

    // ---------- ② 길 ----------

    /** 한 동작. type: open(앱 열기)·home·click·long_click·type(글 넣기)·scroll·back. */
    static final class Act {
        String type = "click", pkg = "", label = "", text = "", desc = "", id = "", dir = "";
        int was; // 켜고 끄는 단추: 누르기 전에 1 켜져 있었음, -1 꺼져 있었음, 0 그런 단추가 아님
        int slot; // 1 = text 가 시킨 말 속의 바뀔 수 있는 말
        boolean enter; // 1.36 글을 넣고 자판의 검색까지 누름
        String way = ""; // 1.36 보통 누르기가 안 먹어 다른 방법으로 눌렀으면 그 방법 (CoachThink.ways)

        JSONObject json() {
            JSONObject o = new JSONObject();
            try {
                o.put("t", type).put("p", pkg).put("l", label).put("x", text).put("d", desc).put("i", id).put("w", was).put("s", slot).put("r", dir);
                if (enter) o.put("e", true);
                if (!way.isEmpty()) o.put("y", way);
            } catch (Exception ignored) {
                // 넣을 수 없는 값 없음
            }
            return o;
        }

        static Act of(JSONObject o) {
            if (o == null) return null;
            Act a = new Act();
            a.type = o.optString("t", "");
            if (!Arrays.asList("open", "home", "click", "long_click", "type", "scroll", "back").contains(a.type)) return null;
            a.pkg = CoachPolicy.cut(o.optString("p", ""), 120);
            a.label = CoachPolicy.cut(o.optString("l", ""), 40);
            a.text = CoachPolicy.cut(o.optString("x", ""), 80);
            a.desc = CoachPolicy.cut(o.optString("d", ""), 80);
            a.id = CoachPolicy.cut(o.optString("i", ""), 60);
            a.dir = o.optString("r", "");
            a.was = o.optInt("w", 0);
            a.slot = o.optInt("s", 0);
            a.enter = o.optBoolean("e", false);
            a.way = CoachPolicy.cut(o.optString("y", ""), 20);
            return a;
        }

        String target() {
            return !text.isEmpty() ? text : !desc.isEmpty() ? desc : id;
        }

        String show() {
            switch (type) {
                case "open":
                    return (label.isEmpty() ? pkg : label) + " 열기";
                case "type":
                    return "'" + text + (enter ? "' 검색" : "' 넣기");
                case "scroll":
                    return "넘기기";
                case "back":
                    return "뒤로";
                case "home":
                    return "홈 화면";
                default:
                    return ("long_click".equals(type) ? "길게 누름 '" : "누름 '") + CoachPolicy.cut(target(), 20) + "'";
            }
        }
    }

    static final class Route {
        String said = "", start = ""; // 시킨 말 · 시작할 때의 앱
        long at, ms, ran; // 언제 배웠나 · 처음에 걸린 시간 · 이 길만으로 끝까지 한 마지막 때
        int used, bad; // 이 길로 한 횟수 · 이어서 못 간 횟수
        boolean ask; // 화면을 보고 답해야 하는 일 ('날씨 알려 줘') — 마지막에 PC 가 한 번 읽는다
        boolean sure; // 마지막으로 이 길로 했을 때 끝 화면이 그때와 같았는지
        final List<Act> acts = new ArrayList<>();
        final List<Integer> end = new ArrayList<>(); // 끝난 화면의 글들 (글 자체가 아니라 셈한 값만)
        final List<Long> when = new ArrayList<>(); // 이 일을 한 때 (여덟 번까지) — 이 시간에 자주 시키는 일인지

        /** 이 일을 하는 앱 (처음 여는 앱, 없으면 시작한 앱). */
        String app() {
            for (Act a : acts) if (!a.pkg.isEmpty()) return a.pkg;
            return start;
        }

        void did(long at) {
            when.add(at);
            while (when.size() > 8) when.remove(0);
        }

        JSONObject json() {
            JSONObject o = new JSONObject();
            try {
                JSONArray a = new JSONArray();
                for (Act x : acts) a.put(x.json());
                o.put("said", said).put("start", start).put("at", at).put("ms", ms).put("ran", ran).put("used", used).put("bad", bad).put("ask", ask).put("sure", sure).put("acts", a).put("end", new JSONArray(end)).put("when", new JSONArray(when));
            } catch (Exception ignored) {
                // 넣을 수 없는 값 없음
            }
            return o;
        }

        static Route of(JSONObject o) {
            if (o == null || o.optString("said", "").isEmpty()) return null;
            Route r = new Route();
            r.said = CoachPolicy.cut(o.optString("said", ""), 200);
            r.start = o.optString("start", "");
            r.at = o.optLong("at", 0);
            r.ms = o.optLong("ms", 0);
            r.ran = o.optLong("ran", 0);
            r.used = o.optInt("used", 0);
            r.bad = o.optInt("bad", 0);
            r.ask = o.optBoolean("ask", false);
            r.sure = o.optBoolean("sure", false);
            JSONArray a = o.optJSONArray("acts"), e = o.optJSONArray("end");
            for (int i = 0; a != null && i < a.length() && i < STEPS; i++) {
                Act x = Act.of(a.optJSONObject(i));
                if (x == null) return null;
                r.acts.add(x);
            }
            for (int i = 0; e != null && i < e.length() && i < 40; i++) r.end.add(e.optInt(i, 0));
            JSONArray w = o.optJSONArray("when");
            for (int i = 0; w != null && i < w.length() && i < 8; i++) r.when.add(w.optLong(i, 0));
            return r.acts.isEmpty() ? null : r;
        }

        String line() {
            StringBuilder b = new StringBuilder("“" + CoachPolicy.cut(said, 40) + "” — ");
            for (int i = 0; i < acts.size(); i++) b.append(i == 0 ? "" : " → ").append(acts.get(i).show());
            return CoachPolicy.cut(b.toString(), 160);
        }
    }

    static List<Route> routes(String json) {
        List<Route> l = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(json == null || json.isEmpty() ? "[]" : json);
            for (int i = 0; i < a.length() && l.size() < ROUTES; i++) {
                Route r = Route.of(a.optJSONObject(i));
                if (r != null && lasts(r)) l.add(r);
            }
        } catch (Exception ignored) {
            // 깨진 저장분은 버린다
        }
        return l;
    }

    static String routesJson(List<Route> l) {
        JSONArray a = new JSONArray();
        for (Route r : l) a.put(r.json());
        return a.toString();
    }

    private static final Pattern POLITE = Pattern.compile("(해|좀|한번|다시|빨리|얼른|지금|자비스|코치|야|제발|그냥|바로)");
    private static final Pattern HERE = Pattern.compile("^(이|그|저)(거|것|게|걸|건|기|화면|글|사람|방|번호|사진|영상|노래|파일)?$|^(여기|거기|저기|지금|방금|아까|이걸|그걸|요거|이번|다음|첫|두|세|마지막|맨)$");

    /** 말의 알맹이 낱말들 (토씨·부탁하는 끝말을 뗀 것, 차례는 무시). '유튜브에서 뉴스 틀어 줘' = '뉴스 유튜브에서 좀 틀어줄래'. */
    static List<String> words(String text) {
        String t = (text == null ? "" : text).toLowerCase().replaceAll("[,.!?~…'\"“”]+", " ").replaceAll("\\s+", " ").trim();
        t = t.replaceAll("([가-힣])\\s?(줘요|줘봐|줘|주세요|주라|줄래요?|줄 수 있어|달라고|봐줘|보세요|봐)(?=\\s|$)", "$1");
        List<String> out = new ArrayList<>();
        for (String w : t.split(" ")) {
            if (w.isEmpty() || POLITE.matcher(w).matches()) continue;
            String s = w.length() >= 3 ? w.replaceAll("(에서|에다가|에다|에게|한테|으로|이랑|하고|까지|부터|에|을|를|은|는|이|가|로|랑|도|의)$", "") : w.length() == 2 ? w.replaceAll("(을|를|은|는)$", "") : w;
            out.add(s.isEmpty() ? w : s);
        }
        java.util.Collections.sort(out);
        return out;
    }

    /** '이거'·'여기'처럼 그때 화면을 가리키는 말이 있으면 기억하지 않는다. */
    static boolean pointing(String text) {
        for (String w : (text == null ? "" : text.replaceAll("[,.!?~]+", " ")).split("\\s+")) if (HERE.matcher(w).matches() || w.matches("(이거|이것|그거|그것|저거|여기|거기|이 ?화면|이 ?글|이 ?사람|이 ?방)(을|를|은|는|도|만|에|에서|로)?")) return true;
        return false;
    }

    private static final Pattern RISK = Pattern.compile("삭제|지워|지우|탈퇴|결제|구매|주문|송금|이체|보내|전송|답장|예약|취소|비밀번호|인증|로그 ?아웃|초기화|차단|신고|가입|동의|업로드|올려|게시|댓글|전화|통화");
    private static final Pattern READ = Pattern.compile("알려|뭐|무슨|몇|얼마|언제|어디|누구|읽어|요약|확인|보여|있는지|있어\\??$|어때|궁금|찾아|검색해서");
    private static final Pattern NOW = Pattern.compile("오늘|내일|어제|모레|이번 ?주|다음 ?주|\\d+ ?(시|분|일|월|명|개|번|원|층)");

    /** 이 말을 기억해도 되는지: 위험한 일·그때 화면을 가리키는 일은 늘 새로 본다. */
    static boolean keepable(String said) {
        String t = said == null ? "" : said.trim();
        return t.length() >= 3 && t.length() <= 80 && !CoachRead.fresh(t) && !RISK.matcher(t).find() && !pointing(t) && !words(t).isEmpty();
    }

    private static final Pattern ONOFF = Pattern.compile("(켜|꺼|끄)(줘|기|고|면|라|둬|놔|\\s|$)"), ONOFF_WORD = Pattern.compile("켜기|끄기|켜짐|꺼짐|사용|시작|중지|해제");

    private static final Pattern COUNT = Pattern.compile("[\\s(\\[★☆+-]*\\d[\\d.,]*\\s*(천|만|k|m)?\\+?\\s*(개|건|명|회)?[\\s)\\]★☆+]*", Pattern.CASE_INSENSITIVE);

    /** 1.57 숫자만 있는 칸('35' = 그 상품의 리뷰 수)을 누르는 걸음인지. 시킨 말 속의 숫자('7번 채널')는 아님. */
    static boolean count(Act a, String said) {
        return a.type.endsWith("click") && COUNT.matcher(a.target()).matches() && !flat(said).contains(a.target().replaceAll("[^\\d]", ""));
    }

    /** 다음에도 맞는 길인지 (1.57 전에 배워 둔 것도 거른다). */
    private static boolean lasts(Route r) {
        for (Act a : r.acts) if (count(a, r.said)) return false;
        return !CoachRead.fresh(r.said);
    }

    /** 화면을 보고 답해야 하는 일인지. */
    static boolean reads(String said) {
        return READ.matcher(said == null ? "" : said).find();
    }

    /**
     * 끝까지 한 차례를 기억할 길로: 갔다가 되돌아온 것(누름→뒤로)은 빼고, 글 넣기는 시킨 말 속의 글일 때만.
     * 기억할 수 없으면 null (이름 없는 칸을 누름·말에 없던 글을 넣음·너무 김).
     */
    static Route make(String said, String start, List<Act> acts, List<Integer> end, long ms, long now) {
        if (!keepable(said) || acts == null || acts.isEmpty()) return null;
        List<Act> l = new ArrayList<>();
        for (Act a : acts) {
            if ("back".equals(a.type)) {
                int k = l.size() - 1;
                while (k >= 0 && "scroll".equals(l.get(k).type)) l.remove(k--); // 갔던 화면에서 넘긴 것
                if (k >= 0 && (l.get(k).type.endsWith("click"))) {
                    l.remove(k);
                    continue;
                }
                l.add(a);
                continue;
            }
            if ("open".equals(a.type) || "home".equals(a.type)) l.clear(); // 새 앱부터 다시 시작한 것
            if (a.type.endsWith("click")) {
                if (a.target().isEmpty() || count(a, said) || RISK.matcher(a.text + " " + a.desc).find()) return null;
                Act p = l.isEmpty() ? null : l.get(l.size() - 1);
                if (p != null && p.type.equals(a.type) && p.target().equals(a.target()) && p.pkg.equals(a.pkg) && a.was == 0) { // 안 눌려서 두 번 누른 것
                    if (!a.way.isEmpty()) p.way = a.way;
                    continue;
                }
            }
            if ("type".equals(a.type)) {
                if (a.text.isEmpty() || !flat(said.toLowerCase()).contains(flat(a.text.toLowerCase()))) return null;
                a.slot = NOW.matcher(a.text).matches() ? 0 : 1;
            }
            l.add(a);
        }
        while (!l.isEmpty() && "scroll".equals(l.get(l.size() - 1).type) && !reads(said)) l.remove(l.size() - 1); // 다 하고 둘러본 것
        if (l.isEmpty() || l.size() > STEPS) return null;
        Act z = l.get(l.size() - 1);
        if (ONOFF.matcher(said).find() && z.type.endsWith("click") && z.was == 0 && !ONOFF_WORD.matcher(z.text + " " + z.desc).find()) return null; // 켰는지 껐는지 모르는 단추: 다음에 거꾸로 될 수 있다
        boolean on = Pattern.compile("켜").matcher(said).find(), off = Pattern.compile("꺼|끄").matcher(said).find();
        for (Act a : l) if (a.was != 0 && (on && !off && a.was > 0 || off && !on && a.was < 0)) return null; // '켜 줘'인데 끈 것
        boolean opens = "open".equals(l.get(0).type) || "home".equals(l.get(0).type);
        if (!opens && (start == null || start.isEmpty())) return null;
        Route r = new Route();
        r.said = CoachPolicy.cut(said.trim(), 200);
        r.start = opens ? "" : start;
        r.at = now;
        r.ms = ms;
        r.ask = reads(said);
        r.acts.addAll(l);
        if (end != null) r.end.addAll(end.subList(0, Math.min(40, end.size())));
        return r;
    }

    /** 찾은 길: 그대로 할 동작들과, 끝까지 아는지(whole). */
    static final class Hit {
        Route route;
        boolean whole = true;
        final List<Act> acts = new ArrayList<>();
    }

    /**
     * 이 말에 맞는 기억한 길. 알맹이 낱말이 모두 같을 때만 (켜 줘·꺼 줘, 다른 이름은 다른 일).
     * 찾는 말만 다르면('유튜브에서 ○○ 틀어 줘') 그 말을 넣는 데까지만 가고, 그다음은 PC 가 화면을 보고 잇는다.
     */
    static Hit match(String said, String now, List<Route> l) {
        if (!keepable(said) || l == null) return null;
        List<String> w = words(said);
        for (Route r : l) {
            if (r.bad >= 2 || !r.start.isEmpty() && !r.start.equals(now) || !words(r.said).equals(w)) continue;
            Hit h = new Hit();
            h.route = r;
            h.acts.addAll(r.acts);
            return h;
        }
        for (Route r : l) {
            if (r.bad >= 2 || !r.start.isEmpty() && !r.start.equals(now)) continue;
            Hit h = slot(said, r);
            if (h != null) return h;
        }
        return null;
    }

    private static Hit slot(String said, Route r) {
        int k = -1;
        for (int i = 0; i < r.acts.size(); i++) if ("type".equals(r.acts.get(i).type) && r.acts.get(i).slot == 1) {
            if (k >= 0) return null; // 바뀔 말이 둘이면 새로 본다
            k = i;
        }
        if (k < 0) return null;
        String old = r.acts.get(k).text, a = r.said.replaceAll("\\s+", " ").trim(), b = said.replaceAll("\\s+", " ").trim();
        int at = a.toLowerCase().indexOf(old.toLowerCase());
        if (at < 0) return null;
        String head = a.substring(0, at), tail = a.substring(at + old.length());
        if (flat(head).length() + flat(tail).length() < 4 || b.length() <= head.length() + 1 || !b.startsWith(head)) return null;
        // 끝말은 낱말로 견준다 ('틀어 줘' = '틀어줘')
        String rest = b.substring(head.length());
        String found = null;
        for (int i = 1; i < rest.length() && found == null; i++) if (flat(rest.substring(i)).equals(flat(tail)) || words(rest.substring(i)).equals(words(tail)) && !words(tail).isEmpty()) found = rest.substring(0, i).trim();
        if (found == null || found.isEmpty() || found.length() > 40 || pointing(found)) return null;
        found = found.replaceAll("(을|를|좀)$", "").trim();
        if (found.isEmpty()) return null;
        Hit h = new Hit();
        h.route = r;
        h.whole = false;
        for (int i = 0; i <= k; i++) {
            Act x = Act.of(r.acts.get(i).json());
            if (i == k) x.text = found;
            h.acts.add(x);
        }
        for (int i = k + 1; i < r.acts.size(); i++) { // 넣은 뒤의 '검색' 단추까지만 (결과 목록은 그때그때 다르다)
            Act x = r.acts.get(i);
            if (!x.type.endsWith("click") || !(x.text + "|" + x.desc).matches("(?i).*(검색|찾기|search|이동|확인).*") || x.target().length() > 12) break;
            h.acts.add(x);
        }
        return h;
    }

    // 1.36 글을 넣은 뒤 자판의 '검색'까지 (PC 는 앱 화면만 봐서 자판의 단추를 모른다 → 전에는 한 번 더 물었다)
    private static final Pattern SEARCH_BOX = Pattern.compile("(?i)검색|찾기|찾을|search|query|omnibox|url_?bar|location_?bar"),
            WRITE_BOX = Pattern.compile("(?i)메시지|메세지|댓글|답글|답장|내용|본문|제목|메모|받는|message|comment|reply|compose|memo|subject|recipient"),
            ONLY_TYPE = Pattern.compile("(적어|써|입력|타이핑|넣어)( ?만)?( ?해)? ?(줘|주세요|주라|놔|둬|두고)"), GOES_ON = Pattern.compile("검색|찾|틀|재생|보여|알려|예약|들려");

    /** 글을 넣은 칸이 검색 칸이라 자판의 검색까지 눌러도 되는지. marks = 그 칸의 이름표·설명·흐린 글 (넣은 글이 아니다). 글 쓰는 칸은 엔터가 보내기나 줄바꿈일 수 있어 누르지 않는다. */
    static boolean entersAfter(String marks, String said) {
        if (marks == null || !SEARCH_BOX.matcher(marks).find() || WRITE_BOX.matcher(marks).find()) return false;
        String t = said == null ? "" : said;
        return !ONLY_TYPE.matcher(t).find() || GOES_ON.matcher(t).find();
    }

    /** 방금 그 길로 했는데 1분 30초 안에 같은 말을 또 하시면 잘 안 된 것 → 그 길은 잊고 새로 (잘 된 것이 확실한 '다음 노래' 같은 일은 또 한다). */
    static boolean again(Route r, boolean retry, long now) {
        return r != null && r.ran > 0 && now - r.ran < 90_000 && (retry || !r.sure);
    }

    /** 새로 배운 길을 맨 앞에 (같은 말·같은 시작이면 바꿔 넣고, 쓴 횟수는 이어 센다). */
    static void put(List<Route> l, Route r) {
        for (int i = l.size() - 1; i >= 0; i--) {
            Route o = l.get(i);
            if (!o.start.equals(r.start) || !words(o.said).equals(words(r.said))) continue;
            r.used = Math.max(r.used, o.used);
            for (int k = o.when.size() - 1; k >= 0 && r.when.size() < 8; k--) if (!r.when.contains(o.when.get(k))) r.when.add(0, o.when.get(k));
            l.remove(i);
        }
        l.add(0, r);
        while (l.size() > ROUTES) l.remove(l.size() - 1);
    }

    /** 이어서 할 PC 에 알려 줄 말: 지난번에 한 차례와 지금 어디까지 했는지. */
    static String hint(Route r, int did) {
        StringBuilder b = new StringBuilder("지난번에 이 일은 이렇게 됐다: ");
        for (int i = 0; i < r.acts.size(); i++) b.append(i == 0 ? "" : " → ").append(r.acts.get(i).show());
        b.append(did <= 0 ? ". 아직 하나도 하지 않았다." : ". 지금은 앞의 " + did + "개까지 해 둔 화면이다 — 처음부터 다시 하지 말고 이어서 할 것.");
        return CoachPolicy.cut(b.toString(), 300);
    }

    /** 끝난 화면이 그때와 비슷한지 (셈한 값이 반 넘게 같음). 기억한 값이 적으면 알 수 없음 = false. */
    static boolean arrived(Route r, List<Integer> now) {
        if (r.end.size() < 4) return false;
        int hit = 0;
        for (Integer x : r.end) if (now.contains(x)) hit++;
        return hit * 2 >= r.end.size();
    }

    /** 화면의 바뀌지 않는 짧은 글들을 셈한 값으로 (숫자가 든 글·긴 글은 뺀다 — 글 자체는 남기지 않는다). */
    static List<Integer> marks(List<CoachStep.Cell> c) {
        List<Integer> l = new ArrayList<>();
        for (CoachStep.Cell x : c) {
            String s = x.s();
            if (x.edit || s.length() < 2 || s.length() > 14 || s.matches(".*\\d.*")) continue;
            int h = s.hashCode();
            if (!l.contains(h)) l.add(h);
            if (l.size() >= 40) break;
        }
        return l;
    }

    /** 화면의 칸 가운데 이 단추인 것들의 차례. 글이나 설명이 똑같아야 하고, 여럿이면 이름표(id)까지 같은 것만. 겹쳐 있는 바깥 칸·안쪽 글은 하나로. */
    static int[] where(Act x, List<CoachStep.Cell> c) {
        String want = !x.text.isEmpty() ? x.text : x.desc;
        if (want.isEmpty()) return new int[0];
        List<Integer> hit = new ArrayList<>(), ids = new ArrayList<>();
        for (int i = 0; i < c.size(); i++) {
            CoachStep.Cell k = c.get(i);
            if (k.edit != "type".equals(x.type) && k.edit) continue; // 글 넣는 칸에 적힌 같은 글은 단추가 아니다
            if (!want.equals(CoachPolicy.cut(k.text, 80)) && !want.equals(CoachPolicy.cut(k.desc, 80))) continue;
            boolean nested = false;
            for (int j : hit) nested |= within(c.get(j), k);
            if (nested) continue;
            hit.add(i);
            if (!x.id.isEmpty() && x.id.equals(k.id)) ids.add(i);
        }
        List<Integer> o = hit.size() > 1 && !ids.isEmpty() ? ids : hit;
        int[] r = new int[o.size()];
        for (int i = 0; i < r.length; i++) r[i] = o.get(i);
        return r;
    }

    /** 한 칸이 다른 칸 안에 (거의) 들어 있는지. */
    private static boolean within(CoachStep.Cell a, CoachStep.Cell b) {
        return a.l <= b.cx() && b.cx() <= a.r && a.t <= b.cy() && b.cy() <= a.b || b.l <= a.cx() && a.cx() <= b.r && b.t <= a.cy() && a.cy() <= b.b;
    }

    // ---------- ③ 앱 열기만 하는 말은 PC 에 묻지 않는다 ----------

    private static final Pattern OPEN = Pattern.compile("(앱|어플|어플리케이션)?(을|를|좀|으로|로)*(열|켜|실행|띄워|들어가)(어|기|해|시켜|요|봐|줘|주세요|줄래|주라|자)*"); // '틀어 줘'는 노래·영상을 틀라는 말일 수 있어 뺀다

    /** 앱에 적힌 이름과 다르게 부르는 말 (깔려 있을 때만 쓴다). */
    private static final String[][] CALLED = {{"유튜브", "com.google.android.youtube"}, {"유투브", "com.google.android.youtube"}, {"유튜브뮤직", "com.google.android.apps.youtube.music"},
            {"카톡", CoachPolicy.KAKAO}, {"카카오톡", CoachPolicy.KAKAO}, {"인스타", "com.instagram.android"}, {"인스타그램", "com.instagram.android"}, {"페이스북", "com.facebook.katana"},
            {"네이버", CoachBook.NAVER}, {"네이버지도", CoachBook.NAVER_MAP}, {"네이버맵", CoachBook.NAVER_MAP}, {"구글지도", "com.google.android.apps.maps"}, {"구글맵", "com.google.android.apps.maps"},
            {"크롬", "com.android.chrome"}, {"지메일", "com.google.android.gm"}, {"플레이스토어", "com.android.vending"}, {"쿠팡", "com.coupang.mobile"}, {"넷플릭스", "com.netflix.mediaclient"},
            {"내파일", "com.sec.android.app.myfiles"}, {"사진첩", "com.sec.android.gallery3d"}, {"갤러리", "com.sec.android.gallery3d"}, {"삼성인터넷", "com.sec.android.app.sbrowser"},
            {"아웃룩", "com.microsoft.office.outlook"}, {"클로드", "com.anthropic.claude"}, {"챗지피티", "com.openai.chatgpt"}};

    /** '유튜브 열어 줘'처럼 앱 이름과 '열어'뿐인 말이면 그 앱 {패키지, 이름}, 아니면 null. */
    static String[] openOnly(String text, List<String[]> apps) {
        if (text == null || text.length() > 30 || apps == null) return null;
        String t = text.toLowerCase().replaceAll("[\\s,.!?~]+", "").replaceAll("^(자비스|코치)야?", "");
        String[] hit = null;
        int many = 0;
        for (String[] a : apps) {
            String n = a[1].toLowerCase().replaceAll("[\\s,.!?~]+", "");
            if (n.length() < 2 || !t.startsWith(n) || !OPEN.matcher(t.substring(n.length())).matches()) continue;
            if (hit == null || n.length() > hit[1].replaceAll("\\s+", "").length()) {
                hit = a;
                many = 1;
            } else if (!a[0].equals(hit[0])) many++;
        }
        if (many > 0) return many == 1 ? hit : null;
        for (String[] k : CALLED) if (t.startsWith(k[0]) && OPEN.matcher(t.substring(k[0].length())).matches())
            for (String[] a : apps) if (a[0].equals(k[1])) return a;
        return null;
    }

    /** 1.43 '배민에서 치킨집 보여 줘'처럼 앱 이름으로 시작해 그 앱에서 할 일을 말했으면 그 앱 {패키지, 이름}. 어느 앱인지 하나로 정해지지 않으면 null. */
    static String[] into(String text, List<String[]> apps) {
        if (text == null || text.length() > 200 || apps == null) return null;
        String t = text.toLowerCase().replaceAll("\\s+", " ").trim().replaceAll("^(자비스|코치)(야)?[, ]+", "");
        List<String[]> names = new ArrayList<>();
        for (String[] a : apps) names.add(new String[]{a[1], a[0]});
        for (String[] k : CALLED) for (String[] a : apps) if (a[0].equals(k[1])) names.add(k);
        String pkg = "";
        int most = 0;
        boolean two = false;
        for (String[] k : names) {
            String n = k[0].toLowerCase().replaceAll("\\s+", "");
            if (n.length() < 2 || n.length() < most) continue;
            StringBuilder b = new StringBuilder("^");
            for (char x : n.toCharArray()) b.append(Pattern.quote(String.valueOf(x))).append(" ?");
            if (!Pattern.compile(b + "(앱|어플)?(에서|을|를|에)? ?((열|켜|들어가|실행해|가)(어|고|서|어서)? ?)?(?<=에서|열어서|열고|켜서|켜고|들어가서|실행해서) .+$").matcher(t).matches()) continue;
            two = n.length() == most && two || n.length() == most && !k[1].equals(pkg);
            most = n.length();
            pkg = k[1];
        }
        if (pkg.isEmpty() || two) return null;
        for (String[] a : apps) if (a[0].equals(pkg)) return a;
        return null;
    }

    // ---------- ④ 처음 시키는 일도 바로: '유튜브에서 뉴스 틀어 줘'는 그 앱이 여는 검색 주소로 (화면을 보며 한 걸음씩 묻지 않는다) ----------

    static final class Go {
        String pkg = "", label = "", query = "", url = "";
        boolean play; // 첫 영상을 틀기까지
        boolean more; // 결과를 보고 할 일이 남음 (읽어 주기·골라 누르기) → 거기서부터 PC 와
    }

    private static final String WEB = "https://www.google.com/search?q=";
    private static final String[][] SEARCH = { // 앱 · 검색 주소 앞 · 뒤 ({me} = 이 앱)
            {"com.google.android.youtube", "https://www.youtube.com/results?search_query=", ""}, {"com.google.android.apps.youtube.music", "https://music.youtube.com/search?q=", ""},
            {CoachBook.NAVER, "naversearchapp://inappbrowser?url=", "&target=new&version=6"}, {CoachBook.NAVER_MAP, "nmap://search?query=", "&appname={me}"},
            {"com.google.android.apps.maps", "geo:0,0?q=", ""}, {"com.android.vending", "market://search?c=apps&q=", ""}, {"net.daum.android.map", "kakaomap://search?q=", ""},
            {"com.android.chrome", WEB, ""}, {"com.sec.android.app.sbrowser", WEB, ""}};
    private static final Pattern GO_PLAY = Pattern.compile("^(.+?)\\s*(좀|을|를)?\\s*(틀어|재생|들려)(해|봐|보)?\\s*(줘|주세요|줄래|봐|보자|요|라|달라)*[.!?~ ]*$");
    private static final Pattern GO_FIND = Pattern.compile("^(.+?)\\s*(좀|을|를)?\\s*(검색|서치|찾아)(해|봐|보)?\\s*(보여)?\\s*(줘|주세요|줄래|봐|보자|요|라|달라)*[.!?~ ]*$");
    private static final Pattern GO_READ = Pattern.compile("^(.+?)\\s*(좀|을|를)?\\s*(알려|읽어|말해|정리해|요약해|찾아서 ?(알려|읽어|말해|요약해|정리해))\\s*(줘|주세요|줄래|봐|요|달라)*[.!?~ ]*$");
    private static final Pattern GO_THEN = Pattern.compile("^(.+?)\\s*(좀|을|를)?\\s*(검색|찾)(해서|하고|아서|은 ?(다음|뒤)(에)?|한 ?(다음|뒤)(에)?)\\s+(.+)$");
    private static final Pattern GO_COUNT = Pattern.compile("\\s*(\\d+|한|두|세|네|다섯|몇) ?(개|가지|건|편|곳)(만|씩|정도)?$");
    private static final Pattern GO_NOT = Pattern.compile("^(이거|저거|그거|이것|저것|그것|여기|저기|거기|이 |그 |저 |방금|아까|지금|현재|아무|다음|이전|처음|첫|맨 ?위|다시|어제 ?본|보던|듣던)|(^|\\s)(내|나의|제|우리|내가|제가)\\s|(봤|들었|듣|보|찾)던 |까지 |가는 ?(길|방법|법)|경로|길 $|업데이트|환불"
            + "|메일|구독|기록|보관함|재생 ?목록|좋아요|알림|내역|주문|장바구니|찜|즐겨 ?찾기|저장|계정|프로필|댓글|쪽지|카페|설정|로그인|화면|단추|버튼|메뉴|탭$|추천|(고|서|면|다가|다음에|뒤에)\\s");

    private static String enc(String s) {
        try {
            return java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20");
        } catch (java.io.UnsupportedEncodingException e) {
            return "";
        }
    }

    /** '앱에서 무엇을 찾아/틀어 줘'면 그 앱의 검색 주소, 아니면 null (그 앱이 깔려 있을 때만). */
    static Go go(String text, List<String[]> apps) {
        if (text == null || text.length() > 80 || apps == null) return null;
        String t = text.replaceAll("\\s+", " ").trim().replaceAll("^(자비스|코치)(야)?[, ]+", "");
        String pkg = "", rest = "";
        int most = 0;
        List<String[]> names = new ArrayList<>(java.util.Arrays.asList(CALLED));
        names.add(new String[]{"구글", "com.android.chrome"});
        for (String[] a : apps) names.add(new String[]{a[1], a[0]});
        for (String[] k : names) {
            String n = k[0].replaceAll("\\s+", "");
            if (n.length() < 2 || n.length() <= most) continue;
            StringBuilder b = new StringBuilder("^");
            for (char x : n.toCharArray()) b.append(Pattern.quote(String.valueOf(x))).append(" ?");
            java.util.regex.Matcher m = Pattern.compile(b + "(앱|어플)?(에서|에다가?|으로|에|로)? +(.+)$", Pattern.CASE_INSENSITIVE).matcher(t);
            if (!m.find()) continue;
            most = n.length();
            pkg = k[1];
            rest = m.group(3).trim();
        }
        String[] way = null;
        for (String[] s : SEARCH) if (s[0].equals(pkg)) way = s;
        if (way == null) return null;
        Go g = new Go();
        for (String[] a : apps) if (a[0].equals(pkg)) g.label = a[1];
        if (g.label.isEmpty()) return null; // 안 깔려 있음
        java.util.regex.Matcher then = GO_THEN.matcher(rest), play = GO_PLAY.matcher(rest), find = GO_FIND.matcher(rest), read = GO_READ.matcher(rest);
        if (then.matches()) {
            g.query = then.group(1);
            g.more = true;
        } else if (play.matches()) {
            g.query = play.group(1);
            g.play = pkg.equals("com.google.android.youtube");
            g.more = !g.play;
        } else if (read.matches()) {
            g.query = read.group(1);
            g.more = true;
        } else if (find.matches()) g.query = find.group(1);
        else return null;
        String q = GO_COUNT.matcher(g.query.trim()).replaceAll("").trim();
        g.more |= !g.play && !q.equals(g.query.trim()); // '최근 뉴스 3개 찾아봐' → 찾아서 읽어 드려야 한다
        g.query = q;
        if (q.length() < 1 || q.length() > 40 || GO_NOT.matcher(q + " ").find() || !Pattern.compile("[0-9A-Za-z가-힣]").matcher(q).find()) return null;
        g.pkg = pkg;
        g.url = way[1] + (pkg.equals(CoachBook.NAVER) ? enc("https://m.search.naver.com/search.naver?query=" + enc(q)) : enc(q)) + way[2];
        return g;
    }

    /** 찾은 말이 화면에 있는지 (빈칸 없이, 낱말마다). */
    static boolean asked(List<CoachStep.Cell> c, String query) {
        StringBuilder b = new StringBuilder();
        for (CoachStep.Cell x : c) b.append(x.s().replaceAll("\\s+", "").toLowerCase()).append('\n');
        for (String w : query.toLowerCase().split("\\s+")) if (b.indexOf(w) < 0) return false;
        return true;
    }

    private static final Pattern VIDEO = Pattern.compile("(동영상 ?재생|play video)$|조회수 ?[\\d.,]+ ?(만|천|억)? ?회|[\\d.,]+ ?(만|천)? ?명 ?(이|가)? ?시청 ?중|[\\d.,]+[KMB]? (views|watching)", Pattern.CASE_INSENSITIVE);
    private static final Pattern NO_VIDEO = Pattern.compile("광고|스폰서|sponsored|shorts|쇼츠|믹스|^재생목록", Pattern.CASE_INSENSITIVE);

    /** 유튜브 검색 결과에서 맨 위 영상 (광고·쇼츠·재생목록은 빼고), 없으면 -1. */
    static int video(List<CoachStep.Cell> c) {
        int best = -1;
        for (int i = 0; i < c.size(); i++) {
            CoachStep.Cell x = c.get(i);
            String s = x.s();
            if (!x.click || !x.enabled || x.edit || s.length() < 12 || !VIDEO.matcher(s).find() || NO_VIDEO.matcher(s).find()) continue;
            if (best < 0 || x.t < c.get(best).t) best = i;
        }
        return best;
    }

    /** '제목 - 4분 12초 - 채널로 이동 …'에서 제목만. */
    static String videoTitle(String s) {
        return CoachPolicy.cut(s.split("\\s[-–—]\\s(?=(\\d+ ?(시간|분|초|hour|minute|second)|채널로|실시간|조회수|go to))")[0].trim(), 40);
    }

    /** '다크 모드 켜 줘'인데 그 단추가 이미 켜져 있음 (on = 1 켜짐, -1 꺼짐, label = 단추 옆 글). 누르면 거꾸로 된다. */
    static boolean already(String said, String label, int on) {
        if (on == 0 || said == null) return false;
        boolean up = said.contains("켜"), down = said.contains("꺼") || said.contains("끄");
        if (up == down || up != on > 0) return false;
        String t = said.toLowerCase().replaceAll("\\s+", "").replace("와이파이", "wi-fi").replace("블루투스", "bluetooth");
        String l = label == null ? "" : label.toLowerCase().replace("와이파이", "wi-fi").replace("블루투스", "bluetooth");
        for (String w : l.split("[^0-9a-z가-힣-]+")) if (w.length() >= 2 && t.contains(w)) return true;
        return false;
    }

    private static final String END = "(가기|가|돌아가|넘어가|나가|이동|열어|켜|보여|내려|펼쳐|띄워|눌러|해)?(줘|주세요|봐|자|요|줄래)*";
    private static final String[][] MOVES = {
            {"back", "(한번)?(뒤로|이전(화면)?으로|전화면으로)(한번)?" + END},
            {"home", "(홈|홈화면|바탕화면)(으로)?" + END},
            {"recents", "(최근(에쓴|쓴|사용한)?앱(목록)?|앱목록|멀티태스킹)(을|를)?" + END},
            {"notifications", "(알림창|알림바|상태바|알림목록)(을|를)?" + END},
            {"quick", "(빠른설정(창)?|퀵패널|퀵설정(창)?)(을|를)?" + END},
            {"down", "(화면)?(을|를)?(더)?(아래로|밑으로)(더)?(스크롤|내려|넘겨|가|이동)?(해)?(줘|주세요|봐|자|요)*|(화면)?(을|를)?(더)?(내려|스크롤해)(줘|주세요|봐|요)*"},
            {"up", "(화면)?(을|를)?(더)?위로(더)?(스크롤|올려|넘겨|가|이동)?(해)?(줘|주세요|봐|자|요)*|(화면)?(을|를)?(더)?올려(줘|주세요|봐|요)*"}};

    /** '뒤로 가 줘'·'홈으로'·'알림창 내려 줘'·'아래로 내려 줘'처럼 누를 것 하나뿐인 말이면 그 이름, 아니면 빈 글. PC 에 묻지 않고 바로 한다. */
    static String quickMove(String text) {
        if (text == null || text.length() > 24) return "";
        String t = text.toLowerCase().replaceAll("[\\s,.!?~]+", "").replaceAll("^(자비스|코치)야?", "").replace("좀", "").replace("조금", "");
        for (String[] m : MOVES) if (t.matches(m[1])) return m[0];
        return "";
    }
}
