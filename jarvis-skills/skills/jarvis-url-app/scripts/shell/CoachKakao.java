package app.jarvis.urlapp;

// 1.49 (기록 14:26·15:15 '카카오톡으로 나한테 안녕이라 보내 봐' → PC 의 대화 전용 AI 가 답을 못 해 2분 넘게 헤매다 멈춤)
// 카톡 보내기를 폰이 직접: 방 찾기 → 확인 카드 → 입력·전송. 대화 내용도 방 목록도 PC 로 나가지 않는다.
// 여기에는 안드로이드를 쓰지 않는 판단만 둔다 (누르는 일은 CoachService.kakaoDirect).

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class CoachKakao {
    static final long OPEN_MS = 180_000;

    static final class Msg {
        String to = "", text = "";
        final List<String> asked = new ArrayList<>(); // 이름이 비슷한 방이 여럿일 때
    }

    private CoachKakao() {
    }

    private static final Pattern APP = Pattern.compile("(카카오톡|카톡)( ?앱)?( ?(을|를))?( ?(으로|로|에서|에|열어서|열어 ?가지고|열고|켜서|켜고|들어가서|가서)(?=\\s|$))*");
    private static final Pattern TO = Pattern.compile("^(\\S{1,20}?) ?(한테다가|한테|에게|께) ?(.+)$");
    private static final Pattern SEND = Pattern.compile("^(.+?) ?((좀|한번|한 번|빨리|바로) )*(보내|전송해|전송|전해)( ?(줘|주세요|주라|줄래|봐|볼래|라|요|줘요))*[.!~ ]*$");
    private static final Pattern OTHER = Pattern.compile("문자|텔레그램|라인|디엠|DM|메일|답장|요약|예약(해|하고)|그리고 |그 ?다음|(한|하고|보내고) ?(다음|나서)|채팅 ?방|톡 ?방|단톡", Pattern.CASE_INSENSITIVE);
    /** 무엇을 보낼지 정해지지 않은 말 ('사진 보내 줘'·'축하 메시지 보내 줘') → PC 와. */
    private static final Pattern THING = Pattern.compile("^(이거|이것|그거|그것|저거|방금|아까|지금 ?화면|화면)( |$).*|.*(메시지|메세지|사진|파일|영상|동영상|링크|위치|주소|톡|글|내용|인사|안부|캡처|스크린샷|선물|이모티콘|스티커|거|것|걸|일정|번호|자료|문서|계좌|돈|원)(을|를|도|만)?$");

    /** 누구한테 무슨 말을 보낼지 말씀 그대로 정해지면 그것, 조금이라도 모호하면 null (하던 대로 PC 가 읽는다). */
    static Msg direct(String text) {
        String s = text == null ? "" : text.replaceAll("\\s+", " ").trim();
        if (s.length() > 240 || !APP.matcher(s).find() || OTHER.matcher(s).find()) return null;
        s = APP.matcher(s).replaceFirst(" ").replaceAll("\\s+", " ").trim();
        for (String was = ""; !was.equals(s); ) {
            was = s;
            s = s.replaceFirst("^(자비스야|자비스|코치야|코치|지금|그럼|저기|빨리|바로) ", "");
        }
        Matcher m = TO.matcher(s);
        if (!m.matches()) return null;
        Matcher e = SEND.matcher(m.group(3).trim());
        if (!e.matches()) return null;
        String t = quoted(e.group(1).trim());
        if (t.isEmpty() || THING.matcher(t).matches()) return null;
        Msg r = new Msg();
        r.to = m.group(1);
        r.text = t;
        return r;
    }

    /** 옮겨 말하는 끝말을 뗀 말 ('안녕이라'→'안녕', '사랑해라고'→'사랑해'). 말투를 바꿔야 하는 말('늦는다고')은 빈 글. */
    private static String quoted(String s) {
        Matcher q = Pattern.compile("^[\"'“‘](.+)[\"'”’] ?(이?라고|이라|하고|고)?$").matcher(s);
        if (q.matches()) return q.group(1).trim();
        for (String x : new String[]{"이라고", "이라"}) if (s.endsWith(x) && s.length() > x.length() && batchim(s.charAt(s.length() - x.length() - 1))) return s.substring(0, s.length() - x.length()).trim();
        if (s.endsWith("라고")) {
            String b = s.substring(0, s.length() - 2).trim();
            return b.matches(".*(해|요|야|어|아|지|네|다|줘|니|까|자)[.!?~]*") ? b : "";
        }
        return s.matches(".*(고|이라|달라)") ? "" : s;
    }

    private static boolean batchim(char c) {
        return c >= 0xAC00 && c <= 0xD7A3 && (c - 0xAC00) % 28 != 0;
    }

    static boolean self(String who) {
        return who != null && who.trim().matches("나|내|저|제|나 ?자신|본인|나와의 ?(채팅|대화)( ?방)?");
    }

    // ---------- 카톡 화면 (CoachService.scanAll 의 칸들) ----------

    private static String flat(String s) {
        return s.replaceAll("[^\\p{L}\\p{N}]+", "").toLowerCase(java.util.Locale.ROOT);
    }

    private static int at(JSONObject n, int k) {
        JSONArray b = n.optJSONArray("bounds");
        return b == null ? -1 : b.optInt(k, -1);
    }

    private interface Is {
        boolean ok(String t, JSONObject n);
    }

    private static int find(JSONArray nodes, Is is) {
        for (int i = 0; nodes != null && i < nodes.length(); i++) {
            JSONObject n = nodes.optJSONObject(i);
            if (n == null || n.optBoolean("editable")) continue;
            if (is.ok(flat(n.optString("text")), n) || is.ok(flat(n.optString("desc")), n)) return i;
        }
        return -1;
    }

    /** '나와의 채팅' (내 프로필의 단추·목록의 방). */
    static int toSelf(JSONArray nodes) {
        int k = find(nodes, (t, n) -> t.matches("나와의(채팅|대화|톡)(방|하기|버튼|열기|시작하기)*"));
        if (k >= 0 || !mine(nodes)) return k;
        // 1.50 (기록 15:57:21) 단추 글이 다른 카톡: '프로필 편집'이 있는 내 프로필에서만 '채팅'도 같은 단추로 본다
        return find(nodes, (t, n) -> t.matches("(1?1?채팅|메시지|톡)(하기|보내기|버튼)?|나에게(보내기|채팅|톡)?|셀프채팅"));
    }

    /** 내 프로필 화면인지 (남의 프로필에는 고치는 단추가 없다). */
    static boolean mine(JSONArray nodes) {
        return find(nodes, (t, n) -> t.matches("(내|나의)?프로필(편집|관리|꾸미기|수정)(하기|버튼)?")) >= 0;
    }

    /** 아래(펼친 폰은 왼쪽) 막대의 '채팅' 탭. */
    static int chatsTab(JSONArray nodes, int w, int h) {
        return find(nodes, (t, n) -> t.matches("채팅(탭.*|버튼|\\d+개중.*|선택됨.*|안읽은.*|새메시지.*|\\d+)?") && (at(n, 1) > h * 0.85 || at(n, 2) < w * 0.16 && at(n, 1) > h * 0.1));
    }

    private static final Pattern SAFE = Pattern.compile("친구|채팅|검색|설정|알림|메뉴|뒤로(가기)?|닫기|취소|확인|더보기|쇼핑|숏폼|지금|오픈채팅|소식|추천|선물하기|송금|통화하기|(내|나의|멀티)?프로필.{0,6}|나(와|에게).{0,8}|11채팅|채팅.{0,6}|친구.{0,6}|생일인친구\\d*|업데이트한프로필\\d*|즐겨찾기\\d*|배경.{0,4}|음악.{0,4}|상태메시지.{0,4}|큐알코드|qr코드|공유(하기)?|편집");

    /** 기록에 남길 화면 모양: 정해진 단추 말만 그대로, 나머지(이름·대화)는 글자 수만. */
    static String shape(JSONArray nodes) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; nodes != null && i < nodes.length() && i < 26; i++) {
            JSONObject n = nodes.optJSONObject(i);
            if (n == null) continue;
            String t = flat(n.optString("text"));
            if (t.isEmpty()) t = flat(n.optString("desc"));
            b.append(b.length() == 0 ? "" : ", ").append(n.optBoolean("editable") ? "쓰는 칸" : SAFE.matcher(t).matches() ? t : "글" + t.length() + "자").append(n.optBoolean("row") ? "*" : "");
        }
        return b.toString();
    }

    /** 아래(펼친 폰은 왼쪽) 막대의 '친구' 탭. */
    static int friendsTab(JSONArray nodes, int w, int h) {
        return find(nodes, (t, n) -> t.matches("친구(탭.*|버튼|\\d+개중.*|선택됨.*)?") && (at(n, 1) > h * 0.85 || at(n, 2) < w * 0.16 && at(n, 1) > h * 0.1));
    }

    /** 정말 친구 탭인지. 채팅 목록의 첫 줄을 내 프로필로 알고 누르면 남의 방이 열려 '읽음'이 된다. */
    static boolean friends(JSONArray nodes, int h) {
        return find(nodes, (t, n) -> t.equals("친구") && at(n, 1) >= 0 && at(n, 1) < h * 0.2 || t.matches("생일인친구.*|업데이트한(프로필|친구).*|친구\\d+|추천친구.*|내프로필.*")) >= 0
                && find(nodes, (t, n) -> t.equals("채팅") && at(n, 1) >= 0 && at(n, 1) < h * 0.2) < 0;
    }

    private static final Pattern NOT_ME = Pattern.compile("친구.*|검색|설정|알림|메뉴|생일.*|업데이트.*|즐겨찾기.*|채널.*|추천.*|더보기.*|채팅.*|오픈채팅|쇼핑|숏폼|지금.*|광고.*|ad|소식.*|선물하기|송금|프로필업데이트.*|\\d*");

    /** 1.52 (기록 2026-12-25 20:24) 친구 탭 위쪽이 '친구 | 소식'으로 나뉜 카톡의 '친구' 단추 (없으면 -1). '소식' 쪽이 열려 있으면 줄들이 모두 남의 소식이다. */
    static int friendsChip(JSONArray nodes, int h) {
        int s = find(nodes, (t, n) -> t.matches("소식(탭.*|버튼|선택됨.*)?") && at(n, 1) >= 0 && at(n, 1) < h * 0.3);
        if (s < 0) return -1;
        int y = at(nodes.optJSONObject(s), 1);
        return find(nodes, (t, n) -> t.matches("친구(탭.*|버튼|선택됨.*)?") && Math.abs(at(n, 1) - y) < h * 0.03);
    }

    /** 1.52 (기록 16:30:31 '열었어 보내 봐') 부탁드린 방을 열어 두셨다는 말인지. */
    static boolean opened(String text) {
        String t = flat(text == null ? "" : text).replaceFirst("^(응|네|어|자|지금|이제|그방|방)+(?=열|들어|여기|이방|보내)", "");
        return t.matches("((채팅방|방)?(을)?(열었|열어놨|열어놓았|열어뒀|들어왔|들어갔|들어와있)(어|다|음|는데|으니까|지)?(요)?|여기(야|에|로|다)?|이방(이야|에|으로)?)?(이제|여기|여기에|이방에|그럼)*(보내|전송해|해)?(줘|봐|주세요|봐줘|줘봐|요|라)?")
                && t.matches(".*(열었|열어놨|열어놓|열어뒀|들어왔|들어갔|들어와|여기|이방|보내|전송).*");
    }

    /** 1.50 내 프로필일 수 있는 줄들을 위에서부터 (맨 위가 광고·소식 줄일 수도 있다). 이미 눌러 본 글은 빼고. */
    static int myRow(JSONArray nodes, int h, java.util.Collection<String> tried) {
        JSONArray left = new JSONArray();
        List<Integer> at = new ArrayList<>();
        for (int i = 0; nodes != null && i < nodes.length(); i++) {
            JSONObject n = nodes.optJSONObject(i);
            if (n == null || tried.contains(rowName(n))) continue;
            left.put(n);
            at.add(i);
        }
        int k = myRow(left, h);
        return k < 0 ? -1 : at.get(k);
    }

    static String rowName(JSONObject n) {
        String t = n.optString("text").trim();
        return t.isEmpty() ? n.optString("desc").trim() : t;
    }

    /** 확인 카드에 보일 받는 사람: 열린 방의 이름을 늘 같이 보인다. */
    static String selfShown(String room) {
        return room.isEmpty() || flat(room).startsWith("나와의채팅") ? "나와의 채팅" : "나와의 채팅 (열린 방: " + room + ")";
    }

    /** 친구 탭 맨 위의 내 프로필 줄. 잘못 짚어도 프로필만 열리고, '나와의 채팅'이 없으면 거기서 멈춘다. */
    static int myRow(JSONArray nodes, int h) {
        int k = find(nodes, (t, n) -> t.startsWith("내프로필") || t.startsWith("나의프로필"));
        if (k >= 0) return k;
        for (int i = 0; nodes != null && i < nodes.length(); i++) {
            JSONObject n = nodes.optJSONObject(i);
            if (n == null || !n.optBoolean("row") || n.optBoolean("editable") || at(n, 1) < h * 0.08 || at(n, 1) > h * 0.4) continue;
            String t = flat(n.optString("text"));
            if (t.isEmpty() || NOT_ME.matcher(t).matches()) continue;
            if (k < 0 || at(n, 1) < at(nodes.optJSONObject(k), 1)) k = i;
        }
        return k;
    }

    /** 검색에서 친구를 눌러 프로필이 열렸을 때의 '1:1 채팅' 단추. */
    static int profileChat(JSONArray nodes, String room) {
        if (find(nodes, (t, n) -> t.equals(flat(room))) < 0) return -1;
        return find(nodes, (t, n) -> t.matches("11채팅(하기)?"));
    }

    /** 말씀하신 이름이 든 방·친구 이름들 ('민수' → '김민수 팀장', '박민수'). 대화 글이 섞이지 않게 짧은 줄만. */
    static List<String> like(JSONArray nodes, String who, int h) {
        List<String> l = new ArrayList<>();
        String w = flat(who);
        for (int i = 0; w.length() >= 2 && nodes != null && i < nodes.length() && l.size() < 6; i++) {
            JSONObject n = nodes.optJSONObject(i);
            if (n == null || !n.optBoolean("row") || n.optBoolean("editable") || at(n, 1) < h * 0.1) continue;
            String t = n.optString("text").replaceAll("\\s+", " ").trim(), f = flat(t);
            if (f.contains(w) && f.length() <= w.length() + 8 && t.length() <= 24 && !f.matches(".*(검색|결과|더보기|찾기).*") && !l.contains(t)) l.add(t);
        }
        return l;
    }

    static int pick(String text, List<String> l) {
        String t = flat(text == null ? "" : text).replaceAll("(한테|에게|께)?(보내줘|보내봐|보내|이요|요)?$", "");
        Matcher m = Pattern.compile("^(\\d)번?(째)?$").matcher(t);
        if (m.matches()) return m.group(1).charAt(0) - '1' < l.size() ? m.group(1).charAt(0) - '1' : -1;
        int hit = -1;
        for (int i = 0; t.length() >= 2 && i < l.size(); i++) {
            String f = flat(l.get(i));
            if (f.equals(t)) return i;
            if (!f.contains(t)) continue;
            if (hit >= 0) return -1;
            hit = i;
        }
        return hit;
    }

    /** 재난문자(안전 안내문자) 창인지. */
    static boolean alert(String pkg, String label) {
        return pkg != null && pkg.contains("cellbroadcast") || label != null && label.matches("재난 ?문자|긴급 ?재난 ?문자|안전 ?안내 ?문자|긴급 ?경보.*");
    }

    /** PC 의 대화 전용 AI 가 답을 못 한다는 답 → 같은 것을 되풀이해 묻지 않는다. */
    static String noModel(String reason) {
        return reason.startsWith("no_model_warming") ? "⚠ PC 자비스가 대화용 AI를 켜는 중이에요 — 1~2분 뒤 '다시 해 줘'라고 해 주세요. (대화 내용은 바깥 AI로 보내지 않아요)"
                : "⚠ PC 자비스의 대화용 AI(Claude·PC 안 AI)가 지금 답을 못 해요 — 잠시 뒤 '다시 해 줘'라고 해 주세요. (대화 내용은 바깥 AI로 보내지 않아요)";
    }
}
