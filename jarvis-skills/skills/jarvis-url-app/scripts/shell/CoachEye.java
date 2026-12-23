package app.jarvis.urlapp;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * 1.38 화면 사진 (자비스 서버의 '실시간 멀티모달 비전' 요청): 글자 목록으로는 모자란 화면(지도·그림·글이 안 읽히는 웹 화면)에서만
 * 화면 사진 한 장을 같이 보내고, PC 가 사진에서 찾은 자리(via: vision, x·y)를 누른다.
 * 여기는 안드로이드 없이 시험하는 판단만: 찍어도 되는 화면인지 · 찍을 만한지 · 자리 값이 맞는지 · 두 사진이 같은 화면인지.
 * 찍기는 CoachCam (메모리에서만 다루고 파일로 남기지 않는다).
 */
final class CoachEye {
    private CoachEye() {
    }

    static final int LONG_SIDE = 1024, QUALITY = 75, MAX_SHOTS = 12, FEW = 10;
    static final int GRID = 8; // 비교용 흐린 그림: 보낸 사진의 8분의 1 크기

    /** 찍은 사진 한 장. b64 가 비었으면 못 찍은 것(why). g 는 같은 화면인지 견줄 아주 작은 흐린 회색 그림. */
    static final class Pic {
        String b64 = "", why = "";
        int W, H; // 진짜 화면 크기 (누르는 자리의 기준)
        int w, h; // 사진 크기
        int gw, gh;
        byte[] g;
        int bytes, ms;
        int[] frame; // 앱 창이 놓인 자리 {l,t,r,b} (그 밖은 까맣다)
        final List<int[]> cover = new ArrayList<>(); // 까맣게 덮은 자리들 (자판·알림·다른 앱)

        int[] px; // 1.42 폰 안에서만 볼 부분의 점들 (있으면 b64 는 만들지 않는다 — 보낼 그림이 없다)
        int pw, ph, pl, pt; // 그 부분의 크기(점) · 화면에서의 왼쪽 위
        double k = 1; // 화면 1칸이 몇 점인지

        boolean ok() {
            return !b64.isEmpty() || px != null;
        }

        String size() {
            return w + "×" + h + " · " + Math.max(1, bytes / 1024) + "KB · " + ms / 100 / 10.0 + "초";
        }
    }

    // ---------- 찍어도 되는 화면인지 ----------

    /** 사진·카메라·연락처·전화·메일·건강 앱 — 가족 사진·이름·번호·인증 메일이 그대로 찍힌다. */
    private static final Pattern PRIVATE_PKG = Pattern.compile("gallery|\\.photos|\\.camera|contacts|dialer|incallui|\\.phone$|\\.mail|mail\\.|gmail|\\.email|outlook|health|\\.gm$|voicenote|\\.notes?$|samsung\\.android\\.app\\.notes");
    private static final Pattern PRIVATE_LABEL = Pattern.compile("^(갤러리|사진|포토|앨범|카메라|연락처|주소록|전화|메일|이메일|건강|삼성 ?헬스|노트|메모)$|메일$|^(gallery|photos|camera|contacts|phone|gmail|outlook)$", Pattern.CASE_INSENSITIVE);
    /** 화면 글에 이런 말이 있으면 사진에 카드·주소·인증번호가 같이 찍힌다. 글자 목록은 가려서 보내지만 사진은 가릴 수 없다. */
    private static final Pattern PRIVATE_TEXT = Pattern.compile("카드 ?번호|계좌 ?번호|주민 ?(등록 ?)?번호|인증 ?번호|비밀 ?번호|배송지|받는 ?(분|사람)|수령인|예약자|결제 ?(하기|수단|정보)|유효 ?기간|cvc|\\[숫자\\]|(?<!\\d)01[016789][-. ]?\\d{3,4}[-. ]?\\d{4}(?!\\d)|[\\w.+-]+@[\\w-]+\\.[\\w.]+",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern CHAT_TEXT = Pattern.compile("카드 ?번호|계좌 ?번호|주민 ?(등록 ?)?번호|(인증|보안) ?(번호|코드)|비밀 ?번호|cvc|\\botp\\b|\\[숫자\\]", Pattern.CASE_INSENSITIVE);

    /**
     * 찍지 않는 까닭 (찍어도 되면 빈 글). 요청서의 보안 규칙(금융·인증·비밀번호 앱, 대화 앱)에 더해, 글자처럼 가려서 보낼 수 없는 개인 화면도 뺀다.
     * 카톡은 화면 읽기를 허용하셨어도 글자만 보낸다 — 대화는 글자로 다 읽히고, 사진에는 상대방 얼굴·사진이 같이 찍힌다.
     */
    static String no(String pkg, String label, boolean home, JSONArray nodes) {
        if (pkg == null || pkg.isEmpty()) return "앱을 모름";
        if (CoachPolicy.sensitive(pkg, label)) return "금융·인증 앱";
        boolean chat = CoachPolicy.messenger(pkg, label);
        if (chat && !(CoachPolicy.chatRead && CoachPolicy.chat(pkg))) return "대화 앱";
        if (home || pkg.contains("launcher")) return "홈 화면";
        if (CoachPolicy.fileApp(pkg)) return "파일 앱";
        if (PRIVATE_PKG.matcher(pkg.toLowerCase(java.util.Locale.ROOT)).find() || label != null && PRIVATE_LABEL.matcher(label.trim()).find()) return "사진·연락처·메일·메모 앱";
        for (int i = 0; nodes != null && i < nodes.length(); i++) {
            JSONObject n = nodes.optJSONObject(i);
            if (n == null) continue;
            if (n.optBoolean("is_password", false)) return "비밀번호 칸이 있는 화면";
            String t = n.optString("text", "") + "\n" + n.optString("desc", "");
            if (chat) { // 1.39 대화 앱은 보이게 (찰스님) — 인증번호·카드·계좌가 떠 있을 때만 글자로 (글자는 가려서 보낸다)
                if (CHAT_TEXT.matcher(t).find()) return "인증번호·카드·계좌가 보이는 대화";
            } else if (PRIVATE_TEXT.matcher(t).find()) return "개인정보·결제 화면";
        }
        return "";
    }

    // ---------- 찍을 만한지 ----------

    static final String FEW_WHY = "글이 적음";
    private static final Pattern ABOUT_SCREEN = Pattern.compile("(이|지금|여기|요) ?(화면|사진|그림|이미지|지도|그래프|차트|표|영상|만화|메뉴판|포스터)|(뭐|무엇|뭔)(가|이)? ?보(여|이)|보이는 ?(거|것|게|대로)|화면 ?(을|를)? ?(읽|설명|봐|보고)");

    /** 화면에 무엇이 보이는지를 묻는 말인지 ('이 그림 설명해 줘'). */
    static boolean asks(String said) {
        return said != null && ABOUT_SCREEN.matcher(said).find();
    }

    /** 1.39 색·자리·모양·몇 번째 그림처럼 눈으로 봐야 아는 것을 가리키는 말 ('빨간 버튼 눌러', '오른쪽 위 톱니바퀴', '두 번째 사진'). 글자 목록에는 색도 그림도 없다. */
    private static final Pattern LOOKS = Pattern.compile("(빨간|빨강|파란|파랑|노란|노랑|초록|녹색|검은|검정|하얀|흰|회색|분홍|보라|주황)(색|색깔)? ?(버튼|단추|아이콘|글씨|네모|동그라미|거|것|걸|부분|표시|점|줄)"
            + "|(왼쪽|오른쪽|맨 ?위|맨 ?아래|가운데|구석|위쪽|아래쪽|상단|하단)(에|의)? ?(위|아래|구석|끝)?(에|의)? ?(있는 ?)?(버튼|단추|아이콘|그림|사진|거|것|걸|표시)"
            + "|아이콘|톱니|점 ?(세|3) ?개|(하트|별|돋보기|종|화살표|플러스|엑스|햄버거) ?(모양|표시|버튼|단추)|(첫|두|세|네|다섯|마지막|\\d) ?번째 ?(사진|그림|영상|썸네일|이미지)|썸네일");

    static boolean looks(String said) {
        return said != null && LOOKS.matcher(said).find();
    }

    /** 글도 설명도 없이 누를 수만 있는 작은 칸(그림 단추)의 수. 안에 글이 든 칸은 뺀다. */
    static int icons(JSONArray nodes, int W, int H) {
        int many = 0;
        for (int i = 0; nodes != null && i < nodes.length(); i++) {
            JSONObject n = nodes.optJSONObject(i);
            JSONArray b = n == null ? null : n.optJSONArray("bounds");
            if (b == null || !n.optBoolean("clickable") || n.optBoolean("editable") || !(n.optString("text", "") + n.optString("desc", "")).trim().isEmpty()) continue;
            int l = b.optInt(0), t = b.optInt(1), r = b.optInt(2), d = b.optInt(3);
            if (r - l < 20 || d - t < 20 || r - l > W * 0.3 || d - t > H * 0.12) continue;
            boolean told = false;
            for (int k = 0; k < nodes.length() && !told; k++) {
                JSONObject m = k == i ? null : nodes.optJSONObject(k);
                JSONArray c = m == null ? null : m.optJSONArray("bounds");
                if (c == null || (m.optString("text", "") + m.optString("desc", "")).trim().isEmpty()) continue;
                int x = (c.optInt(0) + c.optInt(2)) / 2, y = (c.optInt(1) + c.optInt(3)) / 2;
                told = x >= l && x <= r && y >= t && y <= d;
            }
            if (!told) many++;
        }
        return many;
    }

    private static final Pattern FINDER = Pattern.compile("검색|찾기|search|find", Pattern.CASE_INSENSITIVE), BY_ICON = Pattern.compile("설정|메뉴|프로필|알림|공유|더 ?보기|장바구니|저장|필터|정렬|즐겨|좋아요|구독|캘린더|달력|카메라|다운로드|닫|편집|추가");

    /**
     * 1.39 시키신 것이 글자 목록에는 없고 이름 없는 그림 단추만 있는 화면인지 — 글자만 보내면 PC 가 못 찾겠다고 하거나 엉뚱한 것을 누른다. 그래서 막히기 전에 처음부터 사진을 같이 보낸다.
     * 검색으로 찾으면 되는 일(검색 칸이 보임)은 글자로 충분하다.
     */
    static boolean hidden(String said, String label, JSONArray nodes, int W, int H) {
        List<String> w = new ArrayList<>();
        String app = label == null ? "" : label.replace(" ", "").toLowerCase(java.util.Locale.ROOT);
        for (String x : CoachMemo.words(said)) if (x.length() >= 2 && !(!app.isEmpty() && (app.contains(x) || x.contains(app)))) w.add(x);
        if (w.isEmpty() || icons(nodes, W, H) == 0) return false;
        boolean finder = false;
        for (int i = 0; i < nodes.length(); i++) {
            JSONObject n = nodes.optJSONObject(i);
            if (n == null) continue;
            String t = (n.optString("text", "") + " " + n.optString("desc", "")).replace(" ", "").toLowerCase(java.util.Locale.ROOT);
            for (String x : w) if (t.contains(x)) return false;
            finder |= FINDER.matcher(t + " " + n.optString("id", "")).find();
        }
        return !finder || BY_ICON.matcher(said).find();
    }

    /**
     * 글자 목록만으로는 모자란 화면인지. top~bottom = 앱 창의 위아래 자리, H = 화면 높이.
     * 글이 적어도 작은 창(확인 창)은 글로 충분하고, 글이 조금 있어도 가운데가 통째로 비어 읽히면(지도·그림) 모자란 것이다.
     */
    static boolean few(JSONArray nodes, int top, int bottom, int H) {
        List<int[]> l = new ArrayList<>();
        for (int i = 0; nodes != null && i < nodes.length(); i++) {
            JSONObject n = nodes.optJSONObject(i);
            JSONArray b = n == null ? null : n.optJSONArray("bounds");
            if (b == null || (n.optString("text", "") + n.optString("desc", "")).trim().isEmpty()) continue;
            l.add(new int[]{b.optInt(1), b.optInt(3)});
        }
        if (l.isEmpty()) return true;
        int h = bottom - top;
        if (h < H * 0.5) return false;
        l.sort((x, y) -> x[0] - y[0]);
        int at = top, gap = 0;
        for (int[] x : l) {
            gap = Math.max(gap, x[0] - at);
            at = Math.max(at, x[1]);
        }
        gap = Math.max(gap, bottom - at);
        int n = l.size();
        return n < 5 || n < FEW && gap > h * 0.35 || n < 25 && gap > h * 0.6;
    }

    /**
     * 이번에 사진을 같이 보낼 까닭 (빈 글 = 글자만으로 충분). 글자로 다 되는 화면은 예전 그대로 글자만 보내 빠르다.
     * help = 앞에서 막힌 까닭(칸을 못 찾음·PC 가 못 찾겠다고 함), same = 방금 한 것으로 화면이 안 바뀜.
     */
    static String want(String help, boolean same, boolean few, int nodes, boolean first, String said, boolean hidden) {
        if (help != null && !help.isEmpty()) return help;
        if (few) return FEW_WHY + "(" + nodes + "칸)";
        if (same) return "방금 한 것이 안 먹음";
        if (first && asks(said)) return "화면을 물어보심";
        if (looks(said)) return "눈으로 봐야 아는 말";
        if (hidden) return "이름 없는 그림 단추뿐";
        return "";
    }

    // ---------- 사진 크기 ----------

    /** 보낼 사진 크기 (긴 쪽 LONG_SIDE 까지, 키우지는 않는다). */
    static int[] fit(int W, int H) {
        double k = Math.min(1.0, (double) LONG_SIDE / Math.max(1, Math.max(W, H)));
        return new int[]{Math.max(1, (int) Math.round(W * k)), Math.max(1, (int) Math.round(H * k))};
    }

    /**
     * 창만 찍은 그림(bw×bh)을 화면의 어디에 놓을지 {l,t,r,b}. 그림자 여백까지 찍혀 창보다 크면 가운데를 맞추고, 크기가 다르게 찍혔으면 창 크기에 맞춘다.
     */
    static int[] place(int bw, int bh, int l, int t, int r, int b) {
        int w = r - l, h = b - t;
        if (w <= 0 || h <= 0 || bw <= 0 || bh <= 0) return new int[]{l, t, l + bw, t + bh};
        if (bw >= w && bh >= h && bw - w <= w / 4 && bh - h <= h / 4) {
            int dx = (bw - w) / 2, dy = (bh - h) / 2;
            return new int[]{l - dx, t - dy, l - dx + bw, t - dy + bh};
        }
        return new int[]{l, t, r, b};
    }

    // ---------- 누를 자리 ----------

    /**
     * PC 가 사진에서 찾은 자리 → 화면 자리 {x, y}, 믿을 수 없는 값이면 null.
     * x·y 가 화면 밖이거나, 같이 온 천분율(rx·ry)·네모(bounds)와 크게 어긋나면 엉뚱한 곳을 누르지 않게 버린다.
     */
    static int[] spot(CoachPolicy.Action a, int W, int H) {
        if (a == null || !a.vision || W <= 0 || H <= 0) return null;
        int x = a.x, y = a.y;
        if (x < 0 || y < 0) {
            if (a.rx >= 0 && a.ry >= 0) {
                x = (int) Math.round(a.rx * W / 1000.0);
                y = (int) Math.round(a.ry * H / 1000.0);
            } else if (a.bounds != null) {
                x = (a.bounds[0] + a.bounds[2]) / 2;
                y = (a.bounds[1] + a.bounds[3]) / 2;
            } else return null;
        } else {
            if (a.rx >= 0 && a.ry >= 0 && (Math.abs(a.rx * W / 1000.0 - x) > W * 0.03 || Math.abs(a.ry * H / 1000.0 - y) > H * 0.03)) return null;
            if (a.bounds != null && (x < a.bounds[0] - W * 0.03 || x > a.bounds[2] + W * 0.03 || y < a.bounds[1] - H * 0.03 || y > a.bounds[3] + H * 0.03)) return null;
        }
        return x < 0 || y < 0 || x >= W || y >= H ? null : new int[]{x, y};
    }

    /** 사진으로 찾은 단추를 누르기 전에 물을 말 (빈 글 = 바로 누름). own = 그 자리에서 읽힌 글(없을 수 있음), screen = 화면 글 전체. */
    static String ask(CoachPolicy.Action a, String own, String screen, boolean chat) {
        String t = a.targetText.trim();
        if (a.confirmRequired) return a.reason.isEmpty() ? "'" + (t.isEmpty() ? "이 자리" : t) + "' 을(를) 누를까요?" : a.reason;
        if (t.isEmpty() && own.trim().isEmpty()) return "사진에서 찾은 자리인데 무슨 단추인지 이름을 몰라요. 눌러도 될까요?";
        if (chat && own.trim().isEmpty()) return "대화 앱에서 사진으로 찾은 '" + t + "' 자리예요 (단추 이름이 안 읽혀요). 눌러도 될까요?"; // 이름 없는 단추가 보내기·나가기일 수 있다
        if (chat && CoachPolicy.leave(t, own) || CoachPolicy.danger(t, own) || CoachBook.bookingPress(t, screen) || CoachBook.bookingPress(own.trim(), screen)) return "'" + (t.isEmpty() ? CoachPolicy.cut(own.trim(), 40) : t) + "' 을(를) 누를까요?";
        return "";
    }

    private static final Pattern BOOKISH = Pattern.compile("예약|신청|확정|취소|동의|완료|확인|결제|접수");

    /** 1.39 예약 중 사진으로 찾은 단추를 누르기 전에 확인 카드가 필요한지. 글이 거의 안 읽히는 화면에서는 어느 단계인지 모르므로 이름만으로도 묻는다. */
    static boolean finalSpot(CoachBook.Req r, String name, String own, String screen, boolean few) {
        String o = own == null ? "" : own.trim();
        return CoachBook.finalPress(r, name, screen) || !o.isEmpty() && CoachBook.finalPress(r, o, screen) || few && BOOKISH.matcher(name + " " + o).find() || name.trim().isEmpty() && o.isEmpty();
    }

    // ---------- 두 사진 견주기 ----------

    private static final int DIFF = 26; // 회색 0~255 에서 이만큼 다르면 바뀐 칸

    /** 바뀐 칸의 비율 (0~1). 크기가 다르면(화면을 돌림·접음) 1. */
    static double share(Pic a, Pic b) {
        if (a == null || b == null || a.g == null || b.g == null || a.gw != b.gw || a.gh != b.gh || a.g.length == 0) return 1;
        int n = 0;
        for (int i = 0; i < a.g.length; i++) if (Math.abs((a.g[i] & 255) - (b.g[i] & 255)) > DIFF) n++;
        return (double) n / a.g.length;
    }

    /** 화면 자리 (x, y) 둘레(긴 쪽의 5%)에서 바뀐 칸의 비율. */
    static double shareAt(Pic a, Pic b, int x, int y) {
        if (a == null || b == null || a.g == null || b.g == null || a.gw != b.gw || a.gh != b.gh || a.W <= 0 || a.H <= 0) return 1;
        int cx = (int) ((long) x * a.gw / a.W), cy = (int) ((long) y * a.gh / a.H), k = Math.max(2, Math.max(a.gw, a.gh) / 20), n = 0, all = 0;
        for (int j = Math.max(0, cy - k); j <= Math.min(a.gh - 1, cy + k); j++) for (int i = Math.max(0, cx - k); i <= Math.min(a.gw - 1, cx + k); i++) {
            all++;
            if (Math.abs((a.g[j * a.gw + i] & 255) - (b.g[j * a.gw + i] & 255)) > DIFF) n++;
        }
        return all == 0 ? 1 : (double) n / all;
    }

    /** 같은 화면으로 볼 만한지 (시계·작은 움직임은 넘어간다). at = 방금 누른 자리(그 둘레가 바뀌었으면 바뀐 것), 없으면 null. */
    static boolean same(Pic a, Pic b, int[] at) {
        return share(a, b) < 0.015 && (at == null || shareAt(a, b, at[0], at[1]) < 0.08);
    }

    /** 누르기 직전: 사진을 보낼 때 그 자리에 있던 것이 그대로인지. */
    static boolean still(Pic sent, Pic now, int x, int y) {
        return shareAt(sent, now, x, y) < 0.2;
    }

    /**
     * 글자 목록에 없는 것이 그림에 있는지: 읽힌 칸들(과 그 바깥 칸)의 자리 밖에서 무엇인가 그려진 칸의 수.
     * 글이 적어도 나머지가 빈 바탕이면(간단한 설정 화면) 사진이 더 알려 줄 것이 없다 → 보내지 않는다.
     */
    static int drawn(Pic p, JSONArray nodes) {
        if (p == null || p.g == null || p.gw < 3 || p.gh < 3 || p.W <= 0 || p.H <= 0) return 0;
        boolean[] known = new boolean[p.g.length];
        List<int[]> box = new ArrayList<>(), said = new ArrayList<>();
        for (int i = 0; nodes != null && i < nodes.length(); i++) {
            JSONObject n = nodes.optJSONObject(i);
            JSONArray b = n == null ? null : n.optJSONArray("bounds");
            if (b == null) continue;
            int[] r = {b.optInt(0), b.optInt(1), b.optInt(2), b.optInt(3)};
            box.add(r);
            if (!(n.optString("text", "") + n.optString("desc", "")).trim().isEmpty()) said.add(r);
        }
        for (int[] r : box) {
            boolean has = false;
            for (int[] x : said) has |= x == r || x[0] >= r[0] && x[1] >= r[1] && x[2] <= r[2] && x[3] <= r[3];
            if (!has || (long) (r[2] - r[0]) * (r[3] - r[1]) > (long) p.W * p.H / 6) continue; // 화면을 덮는 큰 칸은 안에 무엇이 그려졌는지 모른다
            int pad = p.H / 80;
            for (int j = Math.max(0, (r[1] - pad) * p.gh / p.H); j <= Math.min(p.gh - 1, (r[3] + pad) * p.gh / p.H); j++)
                for (int i = Math.max(0, (r[0] - pad) * p.gw / p.W); i <= Math.min(p.gw - 1, (r[2] + pad) * p.gw / p.W); i++) known[j * p.gw + i] = true;
        }
        for (int[] r : p.cover) mark(p, known, r, true);
        if (p.frame != null) mark(p, known, p.frame, false);
        int n = 0;
        for (int j = 1; j < p.gh - 1; j++) for (int i = 1; i < p.gw - 1; i++) {
            int k = j * p.gw + i;
            if (known[k]) continue;
            int lo = 255, hi = 0;
            for (int dy = -1; dy <= 1; dy++) for (int dx = -1; dx <= 1; dx++) {
                int v = p.g[k + dy * p.gw + dx] & 255;
                lo = Math.min(lo, v);
                hi = Math.max(hi, v);
            }
            if (hi - lo > 18) n++;
        }
        return n;
    }

    /** 덮은 자리(와 두 칸 둘레)를, 또는 inside 가 아니면 창 밖(과 창 가장자리 두 칸)을 볼 것 없는 곳으로. */
    private static void mark(Pic p, boolean[] known, int[] r, boolean inside) {
        int k = inside ? 2 : -2, l = r[0] * p.gw / p.W - k, t = r[1] * p.gh / p.H - k, x = r[2] * p.gw / p.W + k, y = r[3] * p.gh / p.H + k;
        for (int j = 0; j < p.gh; j++) for (int i = 0; i < p.gw; i++) if (inside == (i >= l && i <= x && j >= t && j <= y)) known[j * p.gw + i] = true;
    }

    static final int DRAWN = 24;

    /** 찍힌 그림이 통째로 까맣거나 한 색인지 (가려진 화면은 까맣게 찍힌다). */
    static boolean blank(byte[] g) {
        if (g == null || g.length == 0) return true;
        int lo = 255, hi = 0;
        for (byte x : g) {
            lo = Math.min(lo, x & 255);
            hi = Math.max(hi, x & 255);
        }
        return hi - lo < 6;
    }
}
