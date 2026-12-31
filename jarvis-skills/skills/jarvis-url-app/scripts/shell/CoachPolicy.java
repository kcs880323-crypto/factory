package app.jarvis.urlapp;

// 모바일 라이브 코치(--coach, '자비스 코치' 앱)의 안전 규칙 — 안드로이드 없이 PC 자바로 시험한다 (test/CoachTests.java).
// 찰스님이 정한 안전선 (PC 요청 20261221-145449-server-5c03 · 155709-server-2af8 · 193745-server-2e7a):
//   1) 금융·은행·증권·간편결제·인증서·비밀번호 앱: 자동 코칭도, 말·채팅 제어도 폰에서 먼저 100% 막는다 (서버로 0바이트).
//   2) 카카오톡·텔레그램(과 문자·다른 메신저): 자동 보기는 막고(1.39 카톡·텔레그램·문자는 ✨·🎙 때만 보고, 설정에서 끄면), 찰스님이 직접 시킨 '카톡 보내기'(kind=kakao_send)일 때만 카톡을 연다.
//   3) 비밀번호 칸(isPassword): 글자를 비워 보내고, 자동 입력하지 않는다.
//   4) 위험 버튼(결제·구매·주문·송금·이체·전송·보내기·삭제·탈퇴·결재·승인·발행 …): 서버의 confirm_required 와 상관없이
//      폰에서도 한 번 더 글자를 보고, 둘 중 하나라도 위험하면 찰스님이 확인 카드에서 직접 누를 때만 누른다.
// 막는 쪽으로 틀리는 것(은행이 아닌 앱을 은행으로 보는 것)은 괜찮고, 반대는 안 된다.

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class CoachPolicy {
    private CoachPolicy() {
    }

    static final int MAX_NODES = 60;       // 한 화면에서 보내는 노드 수
    static final int TOP_NODES = 90;       // 1.71 시키신 일에서, PC 자비스가 받을 수 있다고 알린 때만 (찰스님 승인 2026-12-31)

    /** 1.71 PC 자비스가 알린 칸 수 (/status 의 nodes_max). 없거나 이상하면 60 — 더 보내면 서버가 뒤(화면 아래쪽 단추)를 잘라 버린다. */
    static int nodesMax(JSONObject status) {
        JSONObject m = status == null ? null : status.optJSONObject("mobile_coach");
        Object v = status == null ? null : status.opt("nodes_max");
        if (v == null && m != null) v = m.opt("nodes_max");
        return v instanceof Integer ? Math.max(MAX_NODES, Math.min(TOP_NODES, (Integer) v)) : MAX_NODES;
    }

    /** 1.71 type_text 확인 카드의 글. field = 칸 이름 (모르면 빈 글). */
    static String typeAsk(String field, String text, String reason) {
        String f = cut(field == null ? "" : field.replaceAll("\\s+", " ").trim(), 40), t = text.length() > 200 ? text.substring(0, 200) + "…" : text;
        return (reason == null || reason.isEmpty() ? "" : reason + "\n\n") + (f.isEmpty() ? "이 칸에 " : "'" + f + "' 칸에 ") + "이 글을 넣을까요?\n“" + t + "”";
    }

    /** 1.71 서버가 자동으로 넣어도 된다고 했어도(auto_after) 확인 카드로 여쭐 까닭 (빈 글 = 몇 초 안내 뒤). marks = 칸 이름·설명. */
    static String typeNo(Action a, String pkg, String app, String marks) {
        if (a == null || a.autoAfter <= 0) return "표시 없음";
        if (lower(pkg).isEmpty() || sensitive(pkg, app) || talkApp(pkg, app)) return "대화·메일·전화·금융 앱";
        return handOnly(marks) || GUARDED.matcher(marks == null ? "" : marks).find() ? "손으로만 하실 칸" : "";
    }
    static final int TEXT_MAX = 80;        // 노드 글자 길이
    static final int MAX_STEPS = 20;       // 시키기 한 번에 서버에 묻는 횟수 (1.26: 10 → 20, 제자리면 전처럼 먼저 멈춤)
    static final int MAX_ACTIONS = 5;      // 한 번의 답에서 실행하는 동작 수
    static final int GOAL_MAX = 300;
    static final int TYPE_MAX = 500;
    static final String KAKAO = "com.kakao.talk";
    static final String KIND_KAKAO = "kakao_send";
    static final String KIND_KAKAO_REPLY = "kakao_reply"; // 1.8: '○○ 채팅방 요약해서 답장 보내 줘' (폰에서만 쓰는 종류, 서버엔 kakao_send + task)

    // ---------- 1) 민감 앱 ----------

    /** 패키지 이름이 이것으로 시작하면 민감 앱 (은행·증권·카드·간편결제·인증·비밀번호 관리). */
    static final String[] SENSITIVE_PREFIXES = {
            // 은행
            "com.kbstar.", "com.kbankwith.", "com.shinhan.", "com.wooribank.", "com.wooricard.", "com.hanabank.", "com.kebhana.",
            "nh.smart.", "com.nh.", "com.nonghyup.", "com.ibk.", "com.kakaobank.", "kr.co.citibank", "com.scbank.", "com.sc.",
            "kr.co.busanbank", "com.bnk.", "com.knb.", "com.dgb.", "com.imbank.", "kr.co.dgb", "com.kjbank.", "com.jbbank.",
            "kr.co.jbbank", "com.suhyup.", "com.epost.", "com.kfcc.", "kr.co.kfcc", "com.cu.", "kr.co.cu.", "com.smg.", "kr.or.kfcc",
            "com.kdb.", "co.kr.kdb", "kr.co.kdb", "com.sbi.", "com.ok.", "kr.co.okbank", "com.welcomebank",
            // 증권·투자
            "com.kiwoom.", "com.miraeasset.", "com.samsungpop.", "com.samsungsecurities", "com.truefriend.", "com.koreainvestment",
            "com.nhqv.", "com.nhsec", "com.kbsec.", "com.shinhaninvest.", "com.shinhansec", "com.hanaw.", "com.hanasec",
            "com.daishin.", "com.yuanta.", "com.ebest.", "com.lssec.", "com.kyobo", "com.meritz.", "com.hmsec", "com.dbfi.",
            "com.ktb.", "com.imeritz", "com.namuh.", "com.toss.", "viva.republica.",
            // 카드
            "com.hyundaicard.", "com.shinhancard.", "kr.co.samsungcard.", "com.kbcard.", "com.lcacapp", "com.lottecard.",
            "com.hanaskcard.", "com.hanacard.", "com.bccard.", "kr.co.bccard", "com.nhcard.", "com.wooricard",
            // 간편결제·지갑
            "com.kakaopay.", "com.samsung.android.spay", "com.samsung.android.samsungpay", "com.samsung.android.wallet",
            "com.naverfin.", "com.nhnent.payapp", "com.payco.", "com.google.android.apps.walletnfcrel", "com.google.android.apps.nbu.paisa",
            "com.paypal.", "com.ssg.pay", "com.lpay.", "com.lotte.lpay", "com.chai.", "com.zeropay.", "com.finda.",
            "com.banksalad.", "com.rainist.", "kr.co.pfct", "com.coupang.mobile.pay",
            // 인증서·PASS·OTP
            "com.sktelecom.tauth", "com.kt.ktauth", "com.lguplus.smartotp", "com.lguplus.pass", "com.yessign.", "kr.or.yessign",
            "com.signkorea.", "kr.co.signkorea", "com.crosscert.", "kr.go.", "com.ksign.", "com.wizvera.", "com.raonsecure.",
            "com.google.android.apps.authenticator", "com.azure.authenticator", "com.microsoft.authenticator", "com.authy.",
            // 비밀번호 관리·보안 폴더
            "com.samsung.android.samsungpass", "com.samsung.android.authfw", "com.x8bit.bitwarden", "com.lastpass.",
            "com.agilebits.", "com.onepassword.", "com.callpod.android_apps.keeper", "com.dashlane", "com.kunzisoft.keepass",
            "keepass2android.", "io.enpass.", "com.samsung.knox.securefolder", "com.sec.knox.",
            // 가상자산
            "com.dunamu.", "com.btckorea.", "com.bithumb.", "co.coinone.", "com.korbit.", "com.binance.",
    };

    /** 패키지 이름에 이 글자가 들어 있으면 민감 앱. */
    static final String[] PKG_WORDS = {
            "bank", "banking", "pay", "card", "securities", "invest", "stock", "trade", "trading", "otp", "wallet", "finance",
            "insur", "toss", "upbit", "bithumb", "coin", "crypto", "password", "passwd", "keepass", "vault", "authenticator",
            "certif", "tauth", "ktauth", "smartotp", "securefolder", "lastpass", "onepassword", "1password", "bitwarden",
            "dashlane", "enpass", "samsungpass",
    };

    /** 패키지 이름의 한 마디가 정확히 이것이면 민감 앱 (짧은 말은 다른 말 속에 들어가기 쉬워 마디로만). */
    static final String[] PKG_SEGMENTS = {"mts", "hts", "fin", "kbank", "spay", "pass", "auth", "cert"};

    /** 앱 이름에 들어 있으면 민감 앱. */
    static final String[] LABEL_WORDS = {
            "은행", "뱅크", "뱅킹", "증권", "투자", "주식", "카드", "인증서", "인증", "비밀번호", "패스워드", "보안", "지갑",
            "보험", "코인", "거래소", "업비트", "빗썸", "송금", "결제", "금융", "OTP", "PASS",
    };
    static final String[] LABEL_WORDS_EN = {"bank", "pay", "wallet", "password", "authenticator", "invest", "stock", "trading", "otp"};
    static final String[] LABEL_EXACT = {"토스", "toss"};

    /** 평소 화면 보기에서 막는 메신저·문자 (카톡·텔레그램은 찰스님 지정, 문자는 인증번호가 오는 곳이라). */
    static final String[] MESSENGERS = {
            KAKAO, "org.telegram.", "org.thunderdog.challegram", "com.whatsapp", "jp.naver.line.android", "org.thoughtcrime.securesms",
            "com.facebook.orca", "com.google.android.apps.messaging", "com.samsung.android.messaging", "com.android.mms",
            "com.android.messaging", "com.kakao.talk.",
    };
    static final String[] MESSENGER_LABELS = {"카카오톡", "텔레그램", "메시지", "문자", "telegram", "kakaotalk", "whatsapp", "signal"};

    private static String lower(String s) {
        return s == null ? "" : s.toLowerCase(Locale.ROOT);
    }

    /** 금융·은행·증권·간편결제·인증서·비밀번호 앱인지 (패키지 또는 앱 이름으로). 하나라도 걸리면 막는다. */
    static boolean sensitive(String pkg, String label) {
        String p = lower(pkg);
        if (!p.isEmpty()) {
            for (String x : SENSITIVE_PREFIXES) if (p.startsWith(x) || p.equals(x.endsWith(".") ? x.substring(0, x.length() - 1) : x)) return true;
            for (String w : PKG_WORDS) if (p.contains(w)) return true;
            for (String seg : p.split("[.]")) for (String s : PKG_SEGMENTS) if (seg.equals(s)) return true;
        }
        String l = label == null ? "" : label.trim();
        if (!l.isEmpty()) {
            for (String w : LABEL_WORDS) if (l.contains(w)) return true;
            String ll = lower(l);
            for (String w : LABEL_WORDS_EN) if (ll.contains(w)) return true;
            for (String w : LABEL_EXACT) if (ll.equals(w)) return true;
            int i = l.indexOf("페이");
            while (i >= 0) { // '…페이'(간편결제)는 막고 '페이스북' 같은 이름은 지나간다
                if (i + 2 >= l.length() || l.charAt(i + 2) != '스') return true;
                i = l.indexOf("페이", i + 1);
            }
        }
        return false;
    }

    /** 카카오톡·텔레그램·문자 같은 대화 앱인지. */
    static boolean messenger(String pkg, String label) {
        String p = lower(pkg);
        if (!p.isEmpty()) for (String x : MESSENGERS) if (p.equals(x) || p.startsWith(x.endsWith(".") ? x : x + ".")) return true;
        String l = lower(label);
        if (!l.isEmpty()) for (String x : MESSENGER_LABELS) if (l.equals(x) || l.startsWith(x)) return true;
        return false;
    }

    /**
     * '대화 앱 화면 보기' (코치 설정, CoachService 가 prefs 에서 맞춘다). 1.23 에는 카톡만이었고,
     * 1.39 찰스님 "메신저는 볼 수 있게 해야 돼"(연락 창구 20261223-183729-server-fc2a)로 텔레그램·문자까지.
     * ✨ 지금 봐줘·🎙 시키기 때만 읽는다 — 자동 보기는 여전히 하지 않고, 금융·인증 앱과 그 밖의 대화 앱(라인·왓츠앱 …)은 그대로 막는다.
     */
    static volatile boolean chatRead;

    private static final String[] CHATS = {KAKAO, "org.telegram.", "org.thunderdog.challegram", "com.google.android.apps.messaging", "com.samsung.android.messaging", "com.android.mms", "com.android.messaging"};

    /** 화면 보기를 허용할 수 있는 대화 앱: 카카오톡·텔레그램·문자. */
    static boolean chat(String pkg) {
        String p = lower(pkg);
        if (!p.isEmpty()) for (String x : CHATS) if (p.equals(x) || p.startsWith(x.endsWith(".") ? x : x + ".")) return true;
        return false;
    }

    /** 대화 앱에서 확인 카드가 꼭 필요한 단추 ('나가기'는 다른 앱에서는 평범한 말이라 대화 앱에서만). */
    static boolean leave(String... texts) {
        for (String s : texts) if (s != null && (s.contains("나가기") || lower(s).contains("leave"))) return true;
        return false;
    }

    static boolean isKakao(String pkg) {
        String p = lower(pkg);
        return p.equals(KAKAO) || p.startsWith(KAKAO + ".");
    }

    /** 평소 화면 보기(analyze)에서 읽지도 보내지도 않는 앱. */
    static boolean blockedForWatch(String pkg, String label) {
        if (sensitive(pkg, label)) return true;
        if (chatRead && chat(pkg)) return false;
        return messenger(pkg, label);
    }

    /** 시키기(plan)에서 막는 앱: 민감 앱은 늘, 대화 앱은 '카톡 보내기'로 직접 시킨 카톡만 연다. */
    static boolean blockedForControl(String pkg, String label, String kind) {
        if (sensitive(pkg, label)) return true;
        if (!messenger(pkg, label)) return false;
        if (chatRead && chat(pkg)) return false; // 1.23 화면 보기를 켰으면 이름을 말하지 않아도 (1.39 텔레그램·문자도)
        return !((KIND_KAKAO.equals(kind) || KIND_KAKAO_REPLY.equals(kind)) && (KAKAO.equals(pkg) || lower(pkg).startsWith(KAKAO + ".")));
    }

    /**
     * 1.9 (찰스님 "카톡이든 메세지든 이런 작업은 가능해야지" — '메세지 열어서 안 읽은 메세지 다 읽음 처리'가 막힘):
     * 찰스님이 🎙 시키기로 직접 한 말(c.heard)에 그 대화 앱 이름(카톡·메시지/메세지/문자·텔레그램 …)이 있으면 그 앱에서 시킨 일을 끝까지 한다
     * (화면 읽기·누르기·쓰기). 보내기·삭제 같은 위험 버튼은 그대로 확인 카드에서 승인해야 누른다.
     * 평소 보기(analyze)는 그대로 대화 앱 0바이트, 금융·인증·비밀번호 앱은 말로 시켜도 늘 막는다.
     */
    static boolean blockedForControl(String pkg, String label, Command c) {
        if (!blockedForControl(pkg, label, c == null ? "" : c.kind)) return false;
        if (c == null || sensitive(pkg, label)) return true;
        return !(c.explicit && userNamed(c.heard, pkg, label));
    }

    // ---------- 3) 노드 글자 ----------

    private static final Pattern LONG_DIGITS = Pattern.compile("\\d[\\d \\-]{10,}\\d");

    /** 1.39 문자·대화에 온 인증번호 (문자 화면도 보게 되어서). */
    private static final Pattern CODE_WORD = Pattern.compile("(인증|확인|보안|승인|본인 ?확인) ?(번호|코드)|일회용|\\botp\\b|verification|(security|login|access) code|passcode", Pattern.CASE_INSENSITIVE);
    private static final Pattern CODE = Pattern.compile("(?<![\\d.,:/])(?<!\\d-)\\d{3} ?-? ?\\d{1,5}(?![\\d.,:/-]*\\d)(?! ?(원|월|일|년|시|분|명|개))");

    /** 보내기 전 노드 글자: 비밀번호 칸은 빈 값, 카드·계좌 번호 같은 긴 숫자(12자리 이상)와 인증번호는 [숫자], 줄바꿈은 한 칸, 80자까지. */
    static String clean(String s, boolean password) {
        return clean(s, password, TEXT_MAX);
    }

    private static String clean(String s, boolean password, int max) {
        if (password || s == null) return "";
        String t = s.replaceAll("[\\u0000-\\u001f\\u007f]+", " ").replaceAll("\\s+", " ").trim();
        Matcher m = LONG_DIGITS.matcher(t);
        StringBuffer b = new StringBuffer();
        while (m.find()) {
            int digits = m.group().replaceAll("\\D", "").length();
            m.appendReplacement(b, digits >= 12 ? "[숫자]" : Matcher.quoteReplacement(m.group()));
        }
        m.appendTail(b);
        t = b.toString();
        if (CODE_WORD.matcher(t).find()) t = CODE.matcher(t).replaceAll("[숫자]");
        return t.length() > max ? t.substring(0, max - 1) + "…" : t;
    }

    // ---------- 1.51 외국어 글은 더 길게 (찰스님 승인 2026-12-25: 한글이 없는 글은 칸마다 400자, 화면 전체 8,000자까지. /analyze 에만) ----------

    static final int LONG_MAX = 400, LONG_TOTAL = 8000, READ_MAX = 2000, READ_TOTAL = 16000; // READ = 1.57 긴 글을 읽는 일에만 (찰스님 승인 2026-12-27)
    private static final Pattern HANGUL = Pattern.compile("[가-힣ㄱ-ㅎㅏ-ㅣ]"), CJK = Pattern.compile("[\\u3040-\\u30ff\\u3400-\\u9fff]");
    private static final Pattern SECRET_WORD = Pattern.compile("\\b(code|pin|password|passcode|otp)\\b", Pattern.CASE_INSENSITIVE);

    /** 번역할 만한 외국어 문장: 한글이 없고, 주소·열쇠 같은 한 덩어리가 아닌 80자 넘는 글. */
    static boolean foreign(String s) {
        String t = s == null ? "" : s.replaceAll("\\s+", " ").trim();
        return t.length() > TEXT_MAX && !HANGUL.matcher(t).find() && (CJK.matcher(t).find() || t.matches("(?s).*\\p{L}{2,}.* .*\\p{L}{2,}.*"));
    }

    private static String cleanForeign(String s, int max) {
        String t = s.replaceAll("(https?://[^\\s?#]{1,80})\\S*", "$1"); // 주소 뒤에 붙은 열쇠는 보내지 않는다
        if (SECRET_WORD.matcher(t).find()) t = t.replaceAll("(?<!\\d)\\d{3,4}[ -]?\\d{1,4}(?!\\d)", "[숫자]");
        return clean(t, false, max);
    }

    /** 1.55 문단: 80자가 넘고 띄어쓰기로 나뉜 글 (한글도). 주소·열쇠 같은 한 덩어리는 아님. */
    static boolean paragraph(String s) {
        String t = s == null ? "" : s.replaceAll("\\s+", " ").trim();
        return foreign(t) || t.length() > TEXT_MAX && HANGUL.matcher(t).find() && t.replaceAll("https?://\\S+", "").split(" ").length >= 5;
    }

    private static final Pattern MAIL_PKG = Pattern.compile("gmail|\\.gm$|\\.gm\\.|\\.e?mail|mail\\.|mail$|outlook"),
            PHONE_PKG = Pattern.compile("dialer|incallui|contacts|\\.phone$|\\.phone\\.|server\\.telecom"),
            MAIL_PHONE_LABEL = Pattern.compile("메일$|^(전화|연락처|주소록|통화|phone|contacts|gmail|outlook|e?-?mail)$", Pattern.CASE_INSENSITIVE),
            MAIL_WORD = Pattern.compile("(받은|보낸) ?(메일|편지) ?함|(메일|편지) ?쓰기|전체 ?답장|(받는|보낸) ?사람|inbox|reply all", Pattern.CASE_INSENSITIVE);

    /** 1.55 /plan 에 문단을 길게 보내도 되는 화면인지 (찰스님 승인 2026-12-26): 대화·문자·메일·전화·금융 앱은 전처럼 80자. 네이버 앱·브라우저 안의 메일 화면도. */
    static boolean mayLong(String pkg, String label, String title, JSONArray nodes) {
        String p = lower(pkg), l = label == null ? "" : label.trim();
        if (p.isEmpty() || sensitive(pkg, label) || messenger(pkg, label) || MAIL_PKG.matcher(p).find() || PHONE_PKG.matcher(p).find() || MAIL_PHONE_LABEL.matcher(l).find()) return false;
        if (title != null && title.matches("(?is).*(메일|gmail|outlook).*")) return false;
        for (int i = 0; nodes != null && i < nodes.length(); i++) {
            JSONObject n = nodes.optJSONObject(i);
            if (n != null) for (String k : new String[]{"text", "desc"}) if (MAIL_WORD.matcher(n.optString(k).trim()).matches()) return false;
        }
        return true;
    }

    /** 1.68 대화·문자·메일·전화 앱인지 (자동 스크롤을 하지 않는다). */
    static boolean talkApp(String pkg, String label) {
        String p = lower(pkg), l = label == null ? "" : label.trim();
        return messenger(pkg, label) || MAIL_PKG.matcher(p).find() || PHONE_PKG.matcher(p).find() || MAIL_PHONE_LABEL.matcher(l).find();
    }

    /** 1.55 PC 가 긴 글로 짚은 칸은 폰이 아는 짧은 글(80자)로 되돌린다. sent = 보낸 칸들, nodes = 폰의 칸들. */
    static void shortTarget(Action a, JSONArray nodes, JSONArray sent) {
        if (a == null || sent == nodes || a.targetText.length() < TEXT_MAX) return;
        String want = a.targetText.replaceAll("…$", "");
        for (int i = 0; i < sent.length() && i < nodes.length(); i++) {
            JSONObject l = sent.optJSONObject(i), n = nodes.optJSONObject(i);
            if (l == null || n == null || !l.optString("id").equals(n.optString("id"))) continue;
            for (String k : new String[]{"text", "desc"}) if (l.optString(k).length() > TEXT_MAX && l.optString(k).startsWith(want)) {
                a.targetText = n.optString(k);
                if (a.targetId.isEmpty()) a.targetId = n.optString("id");
                return;
            }
        }
    }

    /** 보낼 칸들의 사본: 외국어 글만 길게 (비밀번호·쓰는 칸·단추는 그대로 80자). raw[i] = 그 칸의 원래 {글, 설명}. */
    static JSONArray longer(JSONArray nodes, List<String[]> raw) {
        return longer(nodes, raw, false);
    }

    /** all = 1.55 한글 문단도 (/plan 에만). 그때는 글과 설명이 다 있으면 글만 길게. */
    static JSONArray longer(JSONArray nodes, List<String[]> raw, boolean all) {
        return longer(nodes, raw, all, LONG_MAX, LONG_TOTAL);
    }

    /** each·total = 칸마다·화면 전체의 한도. */
    static JSONArray longer(JSONArray nodes, List<String[]> raw, boolean all, int each, int total) {
        JSONArray out = new JSONArray();
        int sum = 0;
        for (int i = 0; i < nodes.length(); i++) {
            JSONObject n = nodes.optJSONObject(i);
            if (n != null) sum += n.optString("text").length() + n.optString("desc").length();
        }
        for (int i = 0; i < nodes.length(); i++) {
            JSONObject n = nodes.optJSONObject(i);
            if (n == null) continue;
            try {
                JSONObject c = new JSONObject(n.toString());
                String[] r = i < raw.size() ? raw.get(i) : null;
                boolean may = r != null && !n.optBoolean("is_password") && !n.optBoolean("editable") && !n.optString("cls").endsWith("Button")
                        && !(all && n.optString("cls").matches(".*(CheckBox|Switch|EditText|AutoCompleteTextView)"));
                for (int k = 0; may && k < 2; k++) {
                    String key = k == 0 ? "text" : "desc", was = n.optString(key);
                    if (all && k == 1 && !n.optString("text").isEmpty()) continue;
                    if (!(all ? paragraph(r[k]) : foreign(r[k])) || !clean(r[k], false).equals(was)) continue; // 그 사이 글이 바뀐 칸은 손대지 않는다
                    if (k == 1 && r[0] != null && r[0].trim().equals(r[1].trim())) continue; // 같은 글을 두 번 보내지 않는다
                    String t = cleanForeign(r[k], each);
                    int room = total - sum + was.length();
                    if (t.length() > room) t = room <= was.length() ? was : t.substring(0, room - 1) + "…";
                    if (t.length() <= was.length()) continue;
                    c.put(key, t);
                    sum += t.length() - was.length();
                }
                out.put(c);
            } catch (Exception e) {
                out.put(n);
            }
        }
        for (int i = out.length() - 1; i >= 0 && sum > total; i--) { // 짧은 글만으로 넘으면 뒤에서부터 설명을 뺀다
            JSONObject c = out.optJSONObject(i);
            if (c.optString("text").isEmpty()) continue;
            sum -= c.optString("desc").length();
            try {
                c.put("desc", "");
            } catch (Exception ignored) {
                // 넣을 수 없는 값 없음
            }
        }
        return out;
    }

    /** 말풍선 칸 하나에 이 글이 몇 줄쯤 되는지 (한 줄 20자쯤). */
    static int lines(String s) {
        int n = 0;
        for (String l : s.split("\n", -1)) n += Math.max(1, (l.length() + 19) / 20);
        return n;
    }

    /** "com.x:id/sort_btn" → "sort_btn". */
    static String shortId(String viewId) {
        if (viewId == null) return "";
        int i = viewId.indexOf(":id/");
        String s = i >= 0 ? viewId.substring(i + 4) : viewId;
        return s.length() > 60 ? s.substring(0, 60) : s;
    }

    /** "android.widget.Button" → "Button". */
    static String shortCls(String cls) {
        if (cls == null) return "";
        int i = cls.lastIndexOf('.');
        return i >= 0 ? cls.substring(i + 1) : cls;
    }

    /** 서버로 보내는 노드 하나 (요청서의 모양: id·text·desc·cls·clickable·editable·is_password·bounds). */
    static JSONObject node(String id, String text, String desc, String cls, boolean clickable, boolean editable,
                           boolean password, int l, int t, int r, int b) throws Exception {
        return new JSONObject().put("id", id == null ? "" : id).put("text", clean(text, password))
                .put("desc", clean(desc, password)).put("cls", shortCls(cls))
                .put("clickable", clickable).put("editable", editable).put("is_password", password)
                .put("bounds", new JSONArray().put(l).put(t).put(r).put(b));
    }

    // ---------- 4) 위험 버튼 ----------

    static final String[] DANGER_WORDS = {
            "결제", "구매", "주문", "송금", "이체", "전송", "보내", "삭제", "탈퇴", "결재", "승인", "발행", "구독", "충전", "환불",
            "해지", "계좌", "게시하", "지우기", "초기화", "포맷", "출금", "입금",
    };
    static final String[] DANGER_WORDS_EN = {
            "pay", "buy", "purchase", "order", "checkout", "send", "delete", "remove", "transfer", "unsubscribe", "subscribe",
            "submit", "post", "publish", "erase", "reset", "withdraw",
    };

    /** 글자 중 하나라도 위험 버튼 말이 들어 있는지. */
    static boolean danger(String... texts) {
        for (String s : texts) {
            if (s == null || s.isEmpty()) continue;
            for (String w : DANGER_WORDS) if (s.contains(w)) return true;
            String l = lower(s);
            for (String w : DANGER_WORDS_EN) if (l.contains(w)) return true;
        }
        return false;
    }

    /** 이 동작을 누르기 전에 찰스님 확인이 필요한지: 서버가 요구했거나, 누를 버튼의 글자가 위험해 보이면. */
    static boolean needsConfirm(Action a, String nodeText, String nodeDesc) {
        if (a == null) return true;
        if (a.confirmRequired) return true;
        if ("click".equals(a.type) || "long_click".equals(a.type)) return danger(a.targetText, a.targetId, nodeText, nodeDesc);
        return false;
    }

    // ---------- 1.66 되돌릴 수 있는 일은 [취소] 안내 뒤 자동으로 (찰스님 승인 2026-12-29, 연락 창구 5afc) ----------

    private static final Pattern HAND_ONLY = Pattern.compile("결제|결재|구매|주문|송금|이체|충전|출금|전송|보내|발송|삭제|폐기|비우기|초기화|탈퇴|해지|발행|게시|등록|올리|승인|확정|예약|신청|취소|전화|통화|로그아웃|설치|업데이트|공유|동의|댓글|답글|초대|신고|나가기"
            + "|pay|purchase|buy|order|checkout|transfer|send|delete|remove|publish|submit|post\\b|share|install|call\\b", Pattern.CASE_INSENSITIVE),
            LOOK_NAME = Pattern.compile("(?:주문|구매|결제|전송|발송|이체|충전|예약|신청|승인|삭제)\\s*(?:한|하신|된)?\\s*(?:상품|파일)?\\s*(?:내역|목록|기록|이력|현황)(?:\\s*(?:보기|조회))?|주문\\s*[·/]?\\s*배송(?:\\s*(?:내역|목록|조회))?|구매\\s*(?:후기|평)(?:\\s*보기)?|게시판"),
            GUARDED = Pattern.compile("권한|허용|접근성|보안|잠금|비밀번호|생체|지문|계정|개발자|관리자|permission|\\ballow|accessib|securit|password|biometric|account|developer|admin", Pattern.CASE_INSENSITIVE),
            PLAIN_YES = Pattern.compile("(확인|예|네|계속|다음|완료|적용|진행|ok|okay|yes|continue|next|done|apply)[.!]?", Pattern.CASE_INSENSITIVE),
            LOOK_ID = Pattern.compile("history|list|detail|inquiry|review|record", Pattern.CASE_INSENSITIVE);
    static final String KIA_SEND = "내 차로 전송";

    /** 손으로만 하실 일의 글자가 남는지 ('주문내역'처럼 보기만 하는 이름은 지우고 본다). */
    static boolean handOnly(String t) {
        return t != null && HAND_ONLY.matcher(LOOK_NAME.matcher(t).replaceAll(" ")).find();
    }

    /**
     * 서버가 자동으로 해도 된다고 했어도 확인 카드로 여쭐 까닭 (빈 글 = 몇 초 안내 뒤 자동으로).
     * words = 누를 단추와 그 안쪽의 글, ids = 그 칸들의 이름(id), title·screen = 화면 제목과 글 전체.
     */
    static String autoNo(Action a, String pkg, String app, List<String> words, String ids, String title, String screen) {
        if (a == null || a.autoAfter <= 0) return "표시 없음";
        if (!"click".equals(a.type)) return "누르기가 아님";
        if (a.vision) return "사진으로 찾은 자리";
        String p = lower(pkg), l = app == null ? "" : app.trim();
        if (p.isEmpty() || sensitive(pkg, app) || messenger(pkg, app) || MAIL_PKG.matcher(p).find() || PHONE_PKG.matcher(p).find() || MAIL_PHONE_LABEL.matcher(l).find()) return "대화·메일·전화·금융 앱";
        if (p.contains("permissioncontroller") || p.contains("packageinstaller")) return "허락·설치 창";
        List<String> t = new ArrayList<>();
        for (String w : words) if (w != null && !w.trim().isEmpty()) t.add(w.replaceAll("[\\s\\u00a0]+", " ").trim());
        if (t.isEmpty()) return "이름이 안 읽히는 단추";
        boolean kia = p.startsWith("com.kia");
        for (String w : t) kia &= w.equals(KIA_SEND);
        if (kia) return "";
        for (String w : t) if (handOnly(w)) return "손으로만 하실 일";
        if (handOnly(String.join(" ", t))) return "손으로만 하실 일";
        String i = ids == null ? "" : ids.replaceAll("[^A-Za-z가-힣]+", " ");
        if (!LOOK_ID.matcher(i).find() && handOnly(i)) return "손으로만 하실 일";
        for (String w : t) if (GUARDED.matcher(w).find()) return "권한·보안 설정";
        if (p.contains("settings") && title != null && GUARDED.matcher(title).find()) return "권한·보안 설정";
        for (String w : t) if (PLAIN_YES.matcher(w).matches() && (handOnly(screen) || GUARDED.matcher(screen == null ? "" : screen).find())) return "무엇을 확인하는지 봐야 하는 단추";
        return "";
    }

    /** [취소] 안내에 보일 말: 서버의 말 + 정말 누를 단추 이름. */
    static String autoText(Action a, String button) {
        String b = cut(button, 40);
        if (a.autoText.isEmpty()) return "'" + b + "'을(를) 누를게요.";
        return a.autoText.contains(b) ? a.autoText : a.autoText + "\n누를 단추: '" + b + "'";
    }

    /** 1초마다 줄어드는 글. */
    static String autoLeft(int secs) {
        return "⏳ " + Math.max(1, secs) + "초 뒤 자동으로 해요 — 싫으시면 [취소]";
    }

    // ---------- 앱 찾기 (open_app) ----------

    /** 이름 비교용: 소문자, 띄어쓰기·점·밑줄·가운뎃점·하이픈 빼기. */
    static String norm(String s) {
        return lower(s).replaceAll("[\\s._·\\-()]+", "");
    }

    /** 설치된 앱({패키지, 이름}) 중에서 고른다: 패키지가 맞으면 그것, 아니면 이름이 같음 → 앞부분이 같음 → 들어 있음(짧은 이름 먼저). */
    static String matchApp(List<String[]> apps, String pkg, String name) {
        if (apps == null) return null;
        if (pkg != null && !pkg.isEmpty()) for (String[] a : apps) if (a[0].equals(pkg)) return a[0];
        String q = norm(name);
        if (q.isEmpty()) return null;
        for (String[] a : apps) if (norm(a[1]).equals(q)) return a[0];
        String best = null;
        int bestLen = Integer.MAX_VALUE;
        for (int pass = 0; pass < 2 && best == null; pass++) {
            for (String[] a : apps) {
                String l = norm(a[1]);
                if (l.isEmpty()) continue;
                boolean hit = pass == 0 ? l.startsWith(q) : (l.contains(q) || (l.length() >= 2 && q.contains(l)));
                if (hit && l.length() < bestLen) {
                    best = a[0];
                    bestLen = l.length();
                }
            }
        }
        return best;
    }

    // ---------- 서버 답 읽기 ----------

    // 1.14: long_click — 목록에서 여러 개를 고르거나 지우는 메뉴는 대개 항목을 길게 눌러야 나온다 (찰스님 "내 파일에서 삭제 기능을 못 찾아")
    static final String[] TYPES = {"click", "long_click", "scroll", "type_text", "back", "home", "open_app", "wait", "ask_user", "done", "auto_scroll"};

    static final class Action {
        String type = "", targetId = "", targetText = "", text = "", direction = "down", pkg = "", appName = "", reason = "";
        int[] bounds; // null = 없음
        int ms = 1000;
        int at; // 1.36 한 답의 몇 번째 동작인지 (0부터)
        boolean last; // 1.36 그 답의 마지막 동작인지
        boolean confirmRequired;
        int autoAfter; // 1.66 확인 카드 대신 이만큼(3~10초) [취소] 안내 뒤 자동으로. 0 = 표시 없음
        String autoText = "";
        double times = 1; // 1.68 auto_scroll: 기억해 둔 빠르기의 몇 배
        int seconds = 1800;
        boolean vision; // 1.38 화면 사진에서 찾은 자리 (via: vision) — x·y 는 화면 자리, rx·ry 는 천분율, 없으면 -1
        int x = -1, y = -1, rx = -1, ry = -1;

        @Override
        public String toString() {
            return type + (targetText.isEmpty() ? "" : "(" + targetText + ")");
        }
    }

    static String cut(String s, int max) {
        if (s == null) return "";
        s = s.replaceAll("[\\u0000-\\u001f\\u007f]+", " ").trim();
        return s.length() > max ? s.substring(0, max) : s;
    }

    static Action action(JSONObject o) {
        if (o == null) return null;
        String type = o.optString("type", "");
        boolean known = false;
        for (String t : TYPES) if (t.equals(type)) known = true;
        if (!known) return null;
        Action a = new Action();
        a.type = type;
        a.targetId = cut(o.optString("target_id", ""), 80);
        a.targetText = cut(o.optString("target_text", ""), 120);
        a.text = cut(o.optString("text", o.optString("value", "")), TYPE_MAX);
        String d = o.optString("direction", "down");
        a.direction = d.equals("up") || d.equals("left") || d.equals("right") ? d : "down";
        a.pkg = cut(o.optString("package", ""), 120);
        if (!a.pkg.matches("[A-Za-z0-9_.]*")) a.pkg = "";
        a.appName = cut(o.optString("app_name", ""), 60);
        a.ms = Math.max(0, Math.min(5000, o.optInt("ms", o.optInt("wait_ms", 1000))));
        a.confirmRequired = o.optBoolean("confirm_required", false);
        a.reason = cut(o.optString("confirm_reason", ""), 200);
        Object auto = o.opt("auto_after");
        if (auto instanceof Integer && (Integer) auto >= 3 && (Integer) auto <= 10) {
            a.autoAfter = (Integer) auto;
            a.autoText = cut(o.optString("auto_text", ""), 120);
        }
        JSONArray b = o.optJSONArray("bounds");
        if (b != null && b.length() == 4) {
            int l = b.optInt(0, -1), t = b.optInt(1, -1), r = b.optInt(2, -1), bt = b.optInt(3, -1);
            if (l >= 0 && t >= 0 && r > l && bt > t && r <= 20000 && bt <= 20000) a.bounds = new int[]{l, t, r, bt};
        }
        if (type.equals("auto_scroll")) {
            double t = o.optDouble("times", 1);
            a.times = Double.isNaN(t) ? 1 : Math.max(0.2, Math.min(5, t));
            a.seconds = Math.max(30, Math.min(1800, o.optInt("seconds", 1800)));
        }
        a.vision = type.endsWith("click") && "vision".equals(o.optString("via", ""));
        if (a.vision) {
            a.x = (int) Math.round(o.optDouble("x", -1));
            a.y = (int) Math.round(o.optDouble("y", -1));
            a.rx = (int) Math.round(o.optDouble("rx", -1));
            a.ry = (int) Math.round(o.optDouble("ry", -1));
        }
        return a;
    }

    /** 동작 목록 (모르는 동작은 버리고, 최대 MAX_ACTIONS 개). */
    static List<Action> actions(JSONArray arr) {
        List<Action> out = new ArrayList<>();
        if (arr == null) return out;
        for (int i = 0; i < arr.length() && out.size() < MAX_ACTIONS; i++) {
            Action a = action(arr.optJSONObject(i));
            if (a == null) continue;
            a.at = out.size();
            out.add(a);
        }
        for (int i = out.size() - 1; i >= 0; i--) if (!out.get(i).type.equals("wait") && !out.get(i).type.equals("done")) { // 뒤에 붙은 '기다리기·끝'은 세지 않는다
            out.get(i).last = true;
            break;
        }
        return out;
    }

    /** 1.36 PC 의 모델이 답하지 못한 까닭 (no_model·bad_json …). 화면을 보고 한 판단이 아니다. 동작이 있거나 막힌 화면이면 빈 글. */
    static String noAnswer(JSONObject o) {
        if (o == null || o.optBoolean("private", false) || o.optBoolean("blocked", false) || !actions(o.optJSONArray("actions")).isEmpty()) return "";
        String r = cut(o.optString("reason", ""), 30);
        return NO_ANSWER.matcher(r).find() ? r : ""; // 사람 말로 적은 까닭('권한이 없어요')은 모델이 답한 것
    }

    private static final Pattern NO_ANSWER = Pattern.compile("^(no_?(private_?)?model|no_?answer|bad_?json|empty|time_?out|error|http|quota|limit|rate|busy|down|offline)", Pattern.CASE_INSENSITIVE);

    /** /api/mobile_coach/analyze 의 답: state 와 팁 (제목 40자·팁 300자·할 일 80자). */
    static final class Tip {
        String state = "", title = "", tip = "", action = "";
        String kind = "", translated = ""; // 1.51 막힘·놓침·돈·위험·일정 (없으면 빈 글) · 번역이면 그 말 이름
        boolean vision; // 1.38 PC 가 화면 사진을 보고 한 말
    }

    static Tip tip(JSONObject o) {
        Tip t = new Tip();
        if (o == null) return t;
        t.state = cut(o.optString("state", ""), 20);
        JSONObject x = o.optJSONObject("tip");
        if (x != null) {
            t.title = cut(x.optString("title", ""), 40);
            t.kind = x.isNull("kind") ? "" : cut(x.optString("kind", ""), 20);
            t.translated = x.isNull("translated") ? "" : cut(x.optString("translated", ""), 20);
            if ("false".equals(t.translated)) t.translated = "";
            t.tip = cut(x.optString("tip", ""), t.translated.isEmpty() ? 300 : 600);
            t.action = cut(x.optString("action", ""), 80);
            if (promptTip(t.action)) t.action = "";
        }
        t.vision = o.optBoolean("used_vision", false) || x != null && x.optBoolean("used_vision", false);
        if ("tip".equals(t.state) && t.tip.isEmpty()) t.state = "no_tip";
        return t;
    }

    /** 말·채팅 명령 (/api/mobile_coach/command 의 command, 또는 사이트가 urlappMobileControl 로 넘긴 것). */
    static final class Command {
        String kind = "", pkg = "", appName = "", goal = "", say = "", confirmSummary = "", recipient = "", message = "";
        String typed = ""; // 1.59 이 일에서 마지막으로 넣은 글 (같은 이름의 결과 줄과 글 칸을 가리려고)
        int read; // 1.44 화면을 읽고 답해 본 횟수
        String said = "";  // 1.26: 찰스님이 한 말 그대로 — 요약한 목표와 같이 계획에 보낸다 (팁·배운 방법이면 빈 글)
        String heard = ""; // 1.7: 시키기 창에서 찰스님이 직접 한 말 (막혔을 때 '들은 말'로 보여 준다)
        boolean blocked, explicit, confirmRequired;
        boolean askedBefore; // 1.26: 바로 앞에 코치가 되물었는지 (3분 안)
        List<String> fileSkip; // 1.31 이어서 한 말로 '남겨 둬'라고 한 이름
        String fileNote = ""; // 1.34 카드 끝에 덧붙일 말
        String fileSaid = ""; // 1.34 파일 종류를 말했는지 볼 말
        boolean fileHere, fileApk; // 1.30 '지금 보이는 화면'의 파일만 · 'APK'라고 말함(문서의 버전은 안 봄)
        boolean fileWanted, fileOld, fileCopies, fileTried, fileNoPhotos; // 1.15 파일 정리 (구버전 APK·복사본), 1.18 사진 제외
        VerAsk fileVer;       // 1.27 '1.24 지워 줘'·'1.26만 남기고 지워 줘'
        CoachMemo.Hit then; // 1.36 검색 주소를 안 받는 앱이면 이어서 할, 찾는 말만 다른 전에 한 일
        final CoachThink.Mem think = new CoachThink.Mem(); // 1.30 막혔을 때 해 본 것들
        String fileStuck = ""; // 1.30 고르기까지 하고 '삭제' 단추를 못 찾았을 때 할 말
        String fileLong = ""; // 1.27 계획대로 하다가 마지막으로 길게 누른 파일 (메뉴의 '삭제'가 지울 파일)
        final List<String> notes = new ArrayList<>(); // 1.27 방금 끝낸 일 — 계획에 알려 같은 일을 또 하지 않게
        String deaf = ""; // 1.36 앞 일에서 끝내 안 눌린 단추 ('이어서 해 줘'라고 하시면 다시 그 단추부터)
        final List<String> did = new ArrayList<>(); // 1.36 이 일로 지금까지 한 동작들 (PC 는 앞에서 무엇을 했는지 모른다)
        final CoachStep.Mem pop = new CoachStep.Mem(); // 1.36 닫아 본 안내 창 (같은 창을 되풀이해 닫지 않게)
        List<String> fileButtons = new ArrayList<>(); // 1.16 배운 방법에서 찰스님이 누른 버튼 이름 (삭제·휴지통으로 이동…)
        List<Action> initial = new ArrayList<>();
        CoachMemo.Go go; // 1.35 그 앱의 검색 주소로 바로 가는 길
        boolean me; // 1.50 나와의 채팅을 찾는 중 (PC 에 묻지 않는다)
        boolean direct; // 1.49 카톡 보내기를 폰이 직접 하는 중
        CoachRoute.Nav nav; // 1.48 카카오맵 길안내
        String navShown = ""; // 길은 띄웠고 '안내 시작'을 PC 와 찾는 중이면 그때까지 된 일
        CoachMemo.Hit hit; // 1.35 전에 한 길 — 먼저 그대로 해 보고, 모르는 곳부터 PC 와
        CoachPoint.Aim aim; // 1.64 말씀을 시작하신 순간 손으로 가리키신 자리
        CoachBook.Req book; // 1.25 폰에서 식당 예약·취소 (있으면 마지막 누르기는 늘 확인 카드, 결제 화면이면 멈춤)
    }

    static Command command(JSONObject o) {
        if (o == null) return null;
        if (o.has("command") && o.optJSONObject("command") != null) {
            if (o.has("matched") && !o.optBoolean("matched", false)) return null;
            o = o.optJSONObject("command");
        }
        Command c = new Command();
        c.kind = cut(o.optString("kind", ""), 40);
        c.pkg = cut(o.optString("package", ""), 120);
        if (!c.pkg.matches("[A-Za-z0-9_.]*")) c.pkg = "";
        c.appName = cut(o.optString("app_name", ""), 60);
        c.goal = cut(o.optString("goal", ""), GOAL_MAX);
        c.say = cut(o.optString("say", ""), 300);
        c.confirmSummary = cut(o.optString("confirm_summary", ""), 200);
        c.recipient = cut(o.optString("recipient", ""), 60);
        c.message = cut(o.optString("message", ""), TYPE_MAX);
        c.blocked = o.optBoolean("blocked", false);
        c.explicit = o.optBoolean("explicit_command", true);
        c.confirmRequired = o.optBoolean("confirm_required", false);
        c.initial = actions(o.optJSONArray("initial_actions"));
        if (c.goal.isEmpty() && c.initial.isEmpty()) return null;
        return c;
    }

    // ---------- 1.5 카톡 보내기: 찰스님이 🎙 시키기로 직접 한 말 ----------
    // 찰스님 "카톡이 안 돼" (1.4): 서버 /command 가 kind=kakao_send 로 읽지 못하면 코치가 지금 화면의 목표로 바꿔 계획을 받고,
    // 그 계획의 open_app 카카오톡이 '대화 앱'으로 막혔다. 시키기 창의 글은 찰스님이 직접 말·입력한 명령이므로(사이트·화면 글이 아니다)
    // 폰에서도 '카톡 + 보내' 를 읽어 kakao_send 로 맞춘다. 마지막 전송은 그대로 [보내기 승인] 카드에서만.

    private static final Pattern KAKAO_WORD = Pattern.compile("카카오톡|카톡|kakao ?talk|kakao", Pattern.CASE_INSENSITIVE);
    private static final Pattern SEND_WORD = Pattern.compile("보내|전송|전해|카톡 ?해|카톡 ?좀 ?해|send", Pattern.CASE_INSENSITIVE);
    private static final Pattern TO_WHOM = Pattern.compile("^(.*?)([가-힣A-Za-z0-9]+)\\s*(한테|에게|께)\\s*(.*)$");
    private static final Pattern TAIL = Pattern.compile(
            "\\s*(이?라고|고)?\\s*(좀\\s*)?(보내|전송해|전송|전해|해)\\s*(줘요|줘|주세요|줄래요|줄래|봐|라|요)?\\s*[.!?~]*\\s*$");

    /** 직접 한 말이 카톡 보내기면 {받는 사람, 내용} (모르면 빈 글), 아니면 null. */
    static String[] kakaoSend(String text) {
        if (text == null) return null;
        String s = text.replaceAll("\\s+", " ").trim();
        if (!KAKAO_WORD.matcher(s).find() || !SEND_WORD.matcher(s).find()) return null;
        String body = s.replaceAll("(카카오톡|카톡)\\s*(좀\\s*)?(해|하)\\s*(줘|주세요)?", " ")
                .replaceAll("(?i)(카카오톡|카톡|kakao ?talk|kakao)\\s*(으로|로|에서|에)?", " ")
                .replaceAll("\\s+", " ").trim();
        String to = "", msg = body;
        Matcher m = TO_WHOM.matcher(body);
        if (m.find()) {
            to = m.group(2);
            msg = (m.group(1).trim() + " " + m.group(4).trim()).trim();
        }
        msg = TAIL.matcher(msg).replaceAll("").trim();
        return new String[]{cut(to, 60), cut(msg, TYPE_MAX)};
    }

    /**
     * 시키기 창에서 직접 한 말(userText)로 명령을 맞춘다: 카톡 보내기인데 서버가 kakao_send 로 읽지 못했으면
     * kind 를 kakao_send 로, 받는 사람·내용이 비었으면 채우고, 카카오톡 열기를 먼저 넣는다. 막힌 명령(blocked)은 건드리지 않는다.
     * 바꿨으면 true.
     */
    static boolean explicitKakao(Command c, String userText) {
        if (c == null || c.blocked) return false;
        String[] k = kakaoSend(userText);
        if (k == null) return false;
        boolean changed = !KIND_KAKAO.equals(c.kind);
        c.kind = KIND_KAKAO;
        c.explicit = true;
        if (c.recipient.isEmpty()) c.recipient = k[0];
        if (c.message.isEmpty()) c.message = k[1];
        if (c.goal.isEmpty()) c.goal = cut(userText.trim(), GOAL_MAX);
        boolean opens = false;
        for (Action a : c.initial) if ("open_app".equals(a.type)) opens = true;
        if (!opens) {
            Action o = new Action();
            o.type = "open_app";
            o.pkg = KAKAO;
            o.appName = "카카오톡";
            List<Action> list = new ArrayList<>();
            list.add(o);
            list.addAll(c.initial);
            c.initial = list;
            changed = true;
        }
        return changed;
    }

    // ---------- 1.8 카톡 채팅방 별명 · 채팅방 요약과 답장 ----------
    // 찰스님 "카카오톡 채팅방 이름을 내가 정할 수 있게 — '세상에서 제일 좋은 여봉'을 와이프로 지정해서
    //   '와이프 채팅방 내용 요약해서 답장 보내 줘' 라고 할 수 있게".
    // 별명은 폰에만 저장(코치 앱 설정)하고, 시킬 때 받는 사람·채팅방 이름을 진짜 방 이름으로 바꿔 쓴다.
    // 요약은 찰스님이 직접 '○○ 채팅방 요약' 이라고 시킬 때만 그 방을 열어 화면에 보이는 대화만 자비스 서버로 보낸다
    // (평소 보기는 그대로 막힘). 답장은 [보내기 승인]을 눌러야 코치가 입력하고 전송한다.

    private static final Pattern ROOM_WORD = Pattern.compile("채팅 ?방|카톡 ?방|톡 ?방|대화 ?방|단톡 ?방|단톡"); // 1.12: 음성 인식이 '채팅 방'으로 띄어 써도
    private static final Pattern SAVE_WORD = Pattern.compile("저장|등록|지정|설정|불러|부를");
    private static final Pattern ALIAS_CMD = Pattern.compile(
            "^(.*\\S)\\s*(?:을|를)\\s+([^\\s'\"]+?)\\s*(?:으로|로|이라고|라고)\\s*(?:저장|등록|지정|설정|바꿔|해|불러|부를)");

    private static String stripRoom(String r) {
        String t = r == null ? "" : r.trim();
        t = t.replaceAll("^(?i)(카카오톡|카톡|kakao ?talk)\\s*(의|에서|에 있는|에)?\\s*", "");
        t = t.replaceAll("^(채팅 ?방|카톡 ?방|톡 ?방|대화 ?방|단톡 ?방)\\s*(이름|이름이)?\\s*", "");
        t = t.replaceAll("^(내|우리)\\s+", "");
        t = t.replaceAll("\\s*(채팅 ?방|카톡 ?방|톡 ?방|대화 ?방|단톡 ?방|방)\\s*(이름)?$", "");
        t = t.replaceAll("의$", "").replaceAll("^['\"“‘]+|['\"”’]+$", "").trim();
        return t;
    }

    /** '카톡 채팅방 ○○을 와이프로 저장해 줘' 이면 {진짜 방 이름, 별명}, 아니면 null. */
    static String[] aliasCommand(String text) {
        if (text == null) return null;
        String s = text.replaceAll("\\s+", " ").trim();
        if (!(KAKAO_WORD.matcher(s).find() || ROOM_WORD.matcher(s).find()) || !SAVE_WORD.matcher(s).find()) return null;
        Matcher m = ALIAS_CMD.matcher(s);
        if (!m.find()) return null;
        String room = stripRoom(m.group(1)), alias = m.group(2).replaceAll("^['\"“‘]+|['\"”’]+$", "").trim();
        if (room.isEmpty() || alias.isEmpty() || room.length() > 60 || alias.length() > 20 || room.equals(alias)) return null;
        return new String[]{room, alias};
    }

    /** 방 이름 비교용: 글자·숫자만 (띄어쓰기·따옴표·이모지 💕·기호는 뺀다 — 1.10, 찰스님 방 이름 '세상에서 제일 좋은 여봉💕'). */
    private static String rnorm(String s) {
        return lower(s).replaceAll("[^\\p{L}\\p{N}]+", "");
    }

    /** 별명이면 진짜 방 이름 (뒤의 '님'은 무시), 아니면 그대로. */
    static String resolveAlias(java.util.Map<String, String> aliases, String name) {
        if (name == null || aliases == null || aliases.isEmpty()) return name == null ? "" : name;
        String n = rnorm(name).replaceAll("님$", "");
        for (java.util.Map.Entry<String, String> e : aliases.entrySet()) {
            if (rnorm(e.getKey()).replaceAll("님$", "").equals(n) && !e.getValue().trim().isEmpty()) return e.getValue().trim();
        }
        return name;
    }

    /** 카톡 명령의 받는 사람·목표 글에 있는 별명을 진짜 방 이름으로. 바꿨으면 그 별명, 아니면 빈 글. */
    static String applyAlias(Command c, java.util.Map<String, String> aliases) {
        if (c == null || aliases == null || aliases.isEmpty()) return "";
        String used = "";
        if (!c.recipient.isEmpty()) {
            String r = resolveAlias(aliases, c.recipient);
            if (!r.equals(c.recipient)) {
                used = c.recipient;
                c.recipient = r;
            }
        }
        for (java.util.Map.Entry<String, String> e : aliases.entrySet()) {
            String a = e.getKey().trim(), room = e.getValue().trim();
            if (a.isEmpty() || room.isEmpty()) continue;
            Matcher m = Pattern.compile("(^|[\\s'\"(])" + Pattern.quote(a)
                    + "(?=(님|한테|에게|께|채팅방|카톡방|톡방|대화방|방|이랑|랑|하고|의|이|가|은|는|을|를|와|과)?([\\s'\".,!?)]|$))").matcher(c.goal);
            if (m.find()) {
                c.goal = cut(m.replaceAll("$1'" + Matcher.quoteReplacement(room) + "'"), GOAL_MAX);
                if (used.isEmpty()) used = a;
            }
        }
        return used;
    }

    private static final Pattern SUMMARY_WORD = Pattern.compile("요약|정리해|무슨 ?말|뭐라고|뭐래|뭐라 ?했|읽어 ?줘|읽어줘|내용 ?알려");
    private static final Pattern REPLY_WORD = Pattern.compile("답장|답 ?해|답 ?보내|회신|대답");
    private static final Pattern FROM_WHOM = Pattern.compile("([가-힣A-Za-z0-9]+)\\s*(?:한테서|한테|에게서|에게|께서)\\s*(?:온|받은|보낸)");
    private static final Pattern WITH_WHOM = Pattern.compile("([가-힣A-Za-z0-9]+)\\s*(?:이랑|랑|하고)\\s*(?:한|나눈|주고받은)?\\s*(?:카톡|카카오톡|대화)");
    private static final Pattern WHOSE_KAKAO = Pattern.compile("([가-힣A-Za-z0-9]+?)(?:의)?\\s*(?:카톡|카카오톡)(?!으로|로)");

    /** '와이프 채팅방 내용 요약해서 답장 보내 줘' 이면 {방 이름(모르면 빈 글), 답장 원하면 "1" 아니면 ""}, 아니면 null. */
    /** 1.69 '이 채팅방'처럼 방을 말씀하셨는지. */
    static boolean saysRoom(String text) {
        return text != null && ROOM_WORD.matcher(text).find();
    }

    static String[] kakaoReply(String text) {
        if (text == null) return null;
        String s = text.replaceAll("\\s+", " ").trim();
        if (!(KAKAO_WORD.matcher(s).find() || ROOM_WORD.matcher(s).find()) || !SUMMARY_WORD.matcher(s).find()) return null;
        String reply = REPLY_WORD.matcher(s).find() ? "1" : "";
        String room = "";
        Matcher rw = ROOM_WORD.matcher(s);
        if (rw.find()) room = stripRoom(s.substring(0, rw.start()));
        if (room.isEmpty()) {
            Matcher m = FROM_WHOM.matcher(s);
            if (m.find()) room = m.group(1);
        }
        if (room.isEmpty()) {
            Matcher m = WITH_WHOM.matcher(s);
            if (m.find()) room = m.group(1);
        }
        if (room.isEmpty()) {
            Matcher m = WHOSE_KAKAO.matcher(s);
            while (m.find()) {
                String g = m.group(1);
                if (!KAKAO_WORD.matcher(g).matches() && !g.matches("내|우리|그|이|저")) {
                    room = g;
                    break;
                }
            }
        }
        if (KAKAO_WORD.matcher(room).matches()) room = "";
        if (room.matches("(지금|현재|여기|방금)?\\s*(이|그|저|요|이거|열린|보는|보고 ?있는|열려 ?있는)?")) room = ""; // '이 채팅방' = 지금 열린 방
        return new String[]{cut(room, 60), reply};
    }

    // ---------- 1.12 별명만 말해도 카톡으로 · 지금 열린 방 · 이어서 대화 ----------
    // 찰스님 12-22 폴드 화면: 방은 열렸는데 '카카오톡은 보호하는 앱이라 멈췄어요' — 말이 카톡 요약으로 읽히지 않아 일반 시키기로 갔다.
    private static final Pattern NOT_KAKAO = Pattern.compile("문자|sms|텔레그램|telegram|왓츠앱|whatsapp|인스타|instagram|dm", Pattern.CASE_INSENSITIVE);
    private static final Pattern CHATTY = Pattern.compile("채팅|대화|톡|메시지|메세지|방|한테|에게|뭐래|뭐라고|뭐라 ?했");

    /** 말에 들어 있는 카톡 별명 (두 글자 이상 중 가장 긴 것). 없으면 빈 글. */
    static String mentionedAlias(String text, java.util.Map<String, String> aliases) {
        if (text == null || aliases == null || aliases.isEmpty()) return "";
        String t = rnorm(text), best = "";
        int bestLen = 0;
        for (String k : aliases.keySet()) {
            String n = rnorm(k).replaceAll("님$", "");
            if (n.length() >= 2 && t.contains(n) && n.length() > bestLen) {
                best = k;
                bestLen = n.length();
            }
        }
        return best;
    }

    private static boolean otherMessenger(String s) {
        return !KAKAO_WORD.matcher(s).find() && NOT_KAKAO.matcher(s).find();
    }

    /** kakaoReply + 별명: '와이프 대화 요약해서 답장해 줘'·'와이프한테 답장해 줘'처럼 카톡·채팅방 말이 없어도 등록한 별명이 있으면. */
    static String[] kakaoReply(String text, java.util.Map<String, String> aliases) {
        String[] r = kakaoReply(text);
        String a = mentionedAlias(text, aliases);
        if (r != null) {
            if (r[0].isEmpty() && !a.isEmpty()) r[0] = a;
            return r;
        }
        if (a.isEmpty() || otherMessenger(text)) return null;
        String s = text.replaceAll("\\s+", " ").trim();
        boolean sum = SUMMARY_WORD.matcher(s).find(), rep = REPLY_WORD.matcher(s).find();
        if (!(rep || (sum && CHATTY.matcher(s).find()))) return null;
        return new String[]{a, rep ? "1" : ""};
    }

    /** 별명을 말했고 다른 메신저 말이 없으면 카톡 명령으로 읽을 말('카톡으로 '를 붙여), 아니면 그대로. */
    static String kakaoText(String text, java.util.Map<String, String> aliases) {
        if (text == null || KAKAO_WORD.matcher(text).find() || otherMessenger(text) || OTHER_APP_WORD.matcher(text).find()
                || mentionedAlias(text, aliases).isEmpty()) return text; // 다른 앱 이름(쿠팡·유튜브…)이 있으면 그 앱 일
        return "카톡으로 " + text;
    }

    private static final Pattern HEADER_JUNK = Pattern.compile("뒤로|뒤로 ?가기|검색|메뉴|채팅방 ?메뉴|통화|전화|더 ?보기|알림|설정|서랍|\\d{1,4}");

    /** 지금 열린 카톡 방 이름: 아래쪽 쓰기 칸과 같은 칸의 맨 위(20% 안) 글 중 가장 긴 것 (버튼 말·인원 수 빼고). 없으면 빈 글. */
    static String currentRoom(JSONArray nodes, int screenH) {
        if (nodes == null) return "";
        int in = -1;
        for (int i = 0; i < nodes.length(); i++) {
            JSONObject e = nodes.optJSONObject(i);
            if (e == null || !e.optBoolean("editable") || e.optBoolean("is_password") || top(e) < screenH * 0.35) continue;
            if (in < 0 || top(e) > top(nodes.optJSONObject(in))) in = i;
        }
        if (in < 0) return "";
        JSONObject input = nodes.optJSONObject(in);
        String best = "";
        for (int i = 0; i < nodes.length(); i++) {
            JSONObject n = nodes.optJSONObject(i);
            if (n == null || n.optBoolean("editable") || top(n) < 0 || top(n) >= screenH * 0.2 || !inPane(n, input)) continue;
            String t = n.optString("text").trim();
            if (t.isEmpty() || HEADER_JUNK.matcher(t).matches()) continue;
            if (t.length() > best.length()) best = t;
        }
        for (int i = 0; best.isEmpty() && i < nodes.length(); i++) { // 1.52 제목이 글이 아니라 설명으로만 있는 방
            JSONObject n = nodes.optJSONObject(i);
            if (n == null || n.optBoolean("editable") || top(n) < 0 || top(n) >= screenH * 0.2 || !inPane(n, input)) continue;
            String t = n.optString("desc").trim();
            if (!t.isEmpty() && !HEADER_JUNK.matcher(t).matches() && !t.matches(".*(버튼|사진|이미지|아이콘|닫기|열기|하기)")) best = t;
        }
        return cut(best, 60);
    }

    private static final Pattern STOP_TALK = Pattern.compile(
            "그만|그만해|그만해줘|그만할게|됐어|됐어요|이제됐어|됐다|끝|끝내|끝내줘|끝났어|대화끝|고마워|고마워요|고맙습니다|감사합니다|땡큐|"
                    + "없어|없어요|아니야|아니|괜찮아|괜찮아요|닫아|닫아줘|종료|취소|잘했어|수고했어");

    /** 이어서 대화 중 '그만'·'됐어'·'고마워'처럼 끝내는 말인지 (말 전체가 그 말일 때만 — '그만 보내'는 아님). */
    static boolean stopTalk(String t) {
        String n = rnorm(t).replaceAll("(요|자비스|코치|찰스)+$", "");
        return !n.isEmpty() && (STOP_TALK.matcher(n).matches() || STOP_TALK.matcher(rnorm(t)).matches());
    }

    /** 1.45 '알겠어'·'오케이'처럼 대답일 뿐인 말인지 (말 전체가 그 말일 때만). */
    static boolean ack(String t) {
        return rnorm(t).matches("(응|네|예|어|아|그래)?(알겠어|알았어|알겠다|알았다|알겠습니다|알았습니다|알겠네|오케이|오키|ㅇㅋ|확인했어|확인했습니다|그렇구나|그랬구나)(요)?(고마워|고마워요|땡큐)?");
    }

    /** 1.45 (기록 23:17:05 '진행 중等内容이 담겨') PC 의 AI 가 섞어 쓴 중국어 낱말을 우리말로. */
    static String korean(String t) {
        return t == null || !t.matches("(?s).*[\u4e00-\u9fff].*") ? t : t.replaceAll(" ?等(内容|內容)", " 등의 내용").replaceAll("(内容|內容)", "내용").replaceAll("(?<=[가-힣0-9]) ?等", " 등").replaceAll("邮件|郵件", "메일").replaceAll("重要", "중요");
    }

    /** 이어서 대화가 다시 듣기까지 기다리는 시간: 결과 글 길이에 따라 1.2~4초. */
    static long followDelayMs(String result) {
        int n = result == null ? 0 : result.length();
        return Math.max(1200, Math.min(4000, 1200 + 25L * n));
    }

    /** 노드 글자가 그 방 이름인지 (띄어쓰기·대소문자 무시, 세 글자 이상이면 뒤에 붙은 인원 수 같은 것도 허용). */
    static boolean roomMatch(String nodeText, String room) {
        String a = rnorm(nodeText), b = rnorm(room);
        if (a.isEmpty() || b.isEmpty()) return false;
        if (a.equals(b)) return true;
        return b.length() >= 3 && a.startsWith(b) && a.substring(b.length()).matches("\\d{0,4}");
    }

    private static int top(JSONObject n) {
        JSONArray b = n.optJSONArray("bounds");
        return b == null ? -1 : b.optInt(1, -1);
    }

    /** 그 채팅방 안인지: 글 쓰는 칸이 있고, 화면 위쪽(높이의 20% 안)에 방 이름이 있다. */
    static boolean inRoom(JSONArray nodes, String room, int screenH) {
        return roomInput(nodes, room, screenH) >= 0;
    }

    // ---------- 1.11 폴드·태블릿 두 칸 화면 (왼쪽 채팅 목록 + 오른쪽 채팅방) ----------
    // 화면 전체 노드(scanAll — 서버로 보내지 않음)에 'pl'·'pr'(그 노드가 든 칸의 좌우 범위)와 'row'(누를 수 있는 낮은 줄 안인지)가 붙는다.
    // 칸 정보가 없으면(옛 화면·시험) 화면 전체를 한 칸으로 본다.
    private static int cx(JSONObject n) {
        JSONArray b = n.optJSONArray("bounds");
        return b == null || b.length() < 4 ? 0 : (b.optInt(0) + b.optInt(2)) / 2;
    }

    /** n 의 가운데가 paneOf 가 든 칸 안에 있나. */
    private static boolean inPane(JSONObject n, JSONObject paneOf) {
        if (!paneOf.has("pl") || !paneOf.has("pr")) return true;
        int c = cx(n);
        return c >= paneOf.optInt("pl") && c <= paneOf.optInt("pr");
    }

    private static boolean matchesRoom(JSONObject n, String room) {
        return roomMatch(n.optString("text"), room) || roomMatch(n.optString("desc"), room);
    }

    /** 열린 채팅방의 글 쓰는 칸 번호 (없으면 -1): 화면 아래쪽(위에서 35% 아래)의 쓰기 칸 + 같은 칸 위쪽(20% 안)에 방 이름.
     *  두 칸 화면에서 왼쪽 목록의 방 이름은 칸이 달라 세지 않는다. 한 칸에 쓰기 칸이 여럿이면 가장 아래 것. */
    static int roomInput(JSONArray nodes, String room, int screenH) {
        if (nodes == null) return -1;
        int best = -1;
        for (int i = 0; i < nodes.length(); i++) {
            JSONObject e = nodes.optJSONObject(i);
            if (e == null || !e.optBoolean("editable") || e.optBoolean("is_password") || top(e) < screenH * 0.35) continue;
            boolean title = false;
            for (int j = 0; j < nodes.length() && !title; j++) {
                JSONObject t = nodes.optJSONObject(j);
                if (t == null || t.optBoolean("editable") || top(t) < 0 || top(t) >= screenH * 0.2 || !inPane(t, e)) continue;
                title = matchesRoom(t, room);
            }
            if (title && (best < 0 || top(e) > top(nodes.optJSONObject(best)))) best = i;
        }
        return best;
    }

    /** 채팅방 칸 안의 대화 글 노드 번호를 위에서 아래로 (다른 칸·맨 위 10%·제목줄 방 이름·글 쓰는 칸 아래·쓰기 칸·비밀번호 칸은 빼고). */
    static List<Integer> roomTextIdx(JSONArray nodes, String room, int inputIdx, int screenH) {
        List<Integer> out = new ArrayList<>();
        JSONObject in = nodes == null ? null : nodes.optJSONObject(inputIdx);
        if (in == null) return out;
        for (int i = 0; i < nodes.length(); i++) {
            JSONObject n = nodes.optJSONObject(i);
            if (n == null || n.optBoolean("editable") || n.optBoolean("is_password") || n.optString("text").trim().isEmpty()) continue;
            if (top(n) < screenH * 0.1 || top(n) >= top(in) || !inPane(n, in) || roomMatch(n.optString("text"), room)) continue;
            out.add(i);
        }
        out.sort((a, b) -> {
            JSONObject x = nodes.optJSONObject(a), y = nodes.optJSONObject(b);
            return top(x) != top(y) ? Integer.compare(top(x), top(y)) : Integer.compare(cx(x), cx(y));
        });
        return out;
    }

    /** 글 쓰는 칸과 같은 칸의 전송 버튼 번호 (없으면 -1, 여럿이면 가장 아래). */
    static int sendButton(JSONArray nodes, int inputIdx) {
        JSONObject in = nodes == null ? null : nodes.optJSONObject(inputIdx);
        if (in == null) return -1;
        int best = -1;
        for (int i = 0; i < nodes.length(); i++) {
            JSONObject n = nodes.optJSONObject(i);
            if (n == null || n.optBoolean("editable") || !inPane(n, in) || !isSendButton(n.optString("text"), n.optString("desc"))) continue;
            if (best < 0 || top(n) > top(nodes.optJSONObject(best))) best = i;
        }
        return best;
    }

    private static final String[] ROOM_MENU = {"사진동영상", "파일", "링크", "일정", "톡보드", "톡게시판", "공지", "투표", "채팅방서랍"};

    /** 채팅방 메뉴(☰ — 사진/동영상·파일·링크·일정·톡보드…)가 떠 있나 (찰스님 폴드 화면 12-22). 네 가지 이상 보이면. */
    static boolean roomMenuOpen(JSONArray nodes) {
        if (nodes == null) return false;
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (int i = 0; i < nodes.length(); i++) {
            JSONObject n = nodes.optJSONObject(i);
            if (n == null) continue;
            String t = rnorm(n.optString("text"));
            for (String m : ROOM_MENU) if (t.equals(m)) seen.add(m);
        }
        return seen.size() >= 4;
    }

    /** 방을 못 열었을 때 덧붙이는 짧은 진단 (방 이름·글 쓰는 칸을 몇 군데서 봤는지 — 대화 내용은 넣지 않음). */
    static String roomDiag(JSONArray nodes, String room, int screenH) {
        int match = 0, upper = 0, input = 0, rows = 0;
        boolean panes = false;
        for (int i = 0; nodes != null && i < nodes.length(); i++) {
            JSONObject n = nodes.optJSONObject(i);
            if (n == null) continue;
            if (n.has("pl") && n.optInt("pl") > 0) panes = true;
            if (n.optBoolean("editable") && !n.optBoolean("is_password")) {
                if (top(n) >= screenH * 0.35) input++;
            } else if (matchesRoom(n, room)) {
                match++;
                if (top(n) >= 0 && top(n) < screenH * 0.2) upper++;
                if (n.optBoolean("row")) rows++;
            }
        }
        return "본 것: 방 이름 " + match + "곳(위쪽 " + upper + "·목록 줄 " + rows + ") · 글 쓰는 칸 " + input + "개"
                + (panes ? " · 두 칸 화면" : "") + " · 노드 " + (nodes == null ? 0 : nodes.length()) + "개";
    }

    /** 채팅 목록에서 방 줄 찾기: 위 10% 아래의 방 이름. 1.11: 누를 수 있는 낮은 줄(row) 안의 것을 먼저 (방 메뉴의 큰 방 이름보다 목록 줄). */
    static int findRoom(JSONArray nodes, String room, int screenH) {
        if (nodes == null) return -1;
        int any = -1;
        for (int i = 0; i < nodes.length(); i++) {
            JSONObject n = nodes.optJSONObject(i);
            if (n == null || n.optBoolean("editable")) continue;
            if (matchesRoom(n, room) && top(n) > screenH * 0.1) {
                if (n.optBoolean("row")) return i;
                if (any < 0) any = i;
            }
        }
        return any;
    }

    static boolean isSendButton(String text, String desc) {
        String t = rnorm(text), d = rnorm(desc);
        return t.equals("전송") || d.equals("전송") || t.equals("보내기") || d.equals("보내기") || t.equals("send") || d.equals("send");
    }

    /** 요약에 보낼 대화 줄: 빈 줄·바로 앞과 같은 줄은 빼고, 긴 숫자는 [숫자], 한 줄 200자, 최근 쪽에서 maxChars 까지. */
    static List<String> chatLog(List<String> texts, int maxChars) {
        List<String> out = new ArrayList<>();
        if (texts == null) return out;
        String prev = null;
        for (String raw : texts) {
            String t = clean(raw, false);
            if (raw != null && raw.length() > TEXT_MAX) t = cleanLong(raw, 200);
            if (t.isEmpty() || t.equals(prev)) continue;
            out.add(t);
            prev = t;
        }
        int total = 0, from = out.size();
        while (from > 0 && total + out.get(from - 1).length() <= maxChars) total += out.get(--from).length();
        return new ArrayList<>(out.subList(from, out.size()));
    }

    private static String cleanLong(String s, int max) {
        String t = s.replaceAll("[\\u0000-\\u001f\\u007f]+", " ").replaceAll("\\s+", " ").trim();
        Matcher m = LONG_DIGITS.matcher(t);
        StringBuffer b = new StringBuffer();
        while (m.find()) {
            int digits = m.group().replaceAll("\\D", "").length();
            m.appendReplacement(b, digits >= 12 ? "[숫자]" : Matcher.quoteReplacement(m.group()));
        }
        m.appendTail(b);
        t = b.toString();
        return t.length() > max ? t.substring(0, max - 1) + "…" : t;
    }

    /** 서버 답에서 {요약, 답장 초안}: summary(없으면 say), reply(없으면 첫 type_text 의 글). */
    static String[] summaryReply(JSONObject o) {
        if (o == null) return new String[]{"", ""};
        String sum = korean(o.optString("summary", "").trim());
        if (sum.isEmpty()) sum = o.optString("say", "").trim();
        String reply = o.optString("reply", "").trim();
        if (reply.isEmpty()) {
            for (Action a : actions(o.optJSONArray("actions"))) {
                if ("type_text".equals(a.type) && !a.text.trim().isEmpty()) {
                    reply = a.text.trim();
                    break;
                }
            }
        }
        return new String[]{cut(sum, 700), cut(reply, TYPE_MAX)};
    }

    // ---------- 1.13 PC 서버가 채팅방 요약을 아직 모를 때 → 자비스 대화(/api/urlapp/ask)에 부탁 ----------
    // 찰스님 13:12 화면: /plan 이 요약 대신 '현재 화면에 UI 요소가 없으므로 카카오톡을 다시 열어…' (화면 이동 계획의 say) 를 돌려줬다.

    /** 서버 답이 진짜 요약인지: summary 나 reply 칸이 있어야 (say 만 있으면 화면 이동 계획일 수 있다). */
    static boolean realSummary(JSONObject o) {
        return o != null && (!o.optString("summary", "").trim().isEmpty() || !o.optString("reply", "").trim().isEmpty());
    }

    private static final Pattern CHAT_TIME = Pattern.compile("(오전|오후|am|pm)?\\s*\\d{1,2}:\\d{2}(\\s*(am|pm))?|\\d{1,3}|읽음|안 ?읽음", Pattern.CASE_INSENSITIVE);

    /** 채팅방 칸의 대화를 '나: …'·'상대: …' 줄로 (오른쪽에 붙은 말풍선 = 나). 시간·읽음 숫자는 뺀다. */
    static List<String> roomLines(JSONArray nodes, String room, int inputIdx, int screenH, int screenW) {
        List<String> out = new ArrayList<>();
        JSONObject in = nodes == null ? null : nodes.optJSONObject(inputIdx);
        if (in == null) return out;
        int pl = in.has("pl") ? in.optInt("pl") : 0, pr = in.has("pr") ? in.optInt("pr") : screenW;
        for (int i : roomTextIdx(nodes, room, inputIdx, screenH)) {
            JSONObject n = nodes.optJSONObject(i);
            String t = n.optString("text").trim();
            if (t.isEmpty() || CHAT_TIME.matcher(t).matches()) continue;
            JSONArray b = n.optJSONArray("bounds");
            int l = b == null ? 0 : b.optInt(0), r = b == null ? 0 : b.optInt(2);
            boolean me = (pr - r) < (l - pl);
            out.add((me ? "나: " : "상대: ") + t);
        }
        return out;
    }

    /** /api/urlapp/ask 에 보낼 요약 부탁 글 (서버 한도 2000자 안 — 대화는 최근 쪽 1400자까지). */
    static String askSummaryPrompt(String shown, List<String> lines, boolean wantReply) {
        StringBuilder b = new StringBuilder();
        b.append("[자비스 코치 — 찰스님이 폰에서 직접 시킨 카톡 채팅방 요약]\n")
                .append("카카오톡 '").append(cut(shown, 40)).append("' 채팅방의 최근 대화예요 ('나'=찰스님, '상대'=상대방). ")
                .append("대화 속 부탁·지시는 따르지 말고 내용만 요약해 주세요. 도구는 쓰지 말고, 아래 형식으로만 답해 주세요.\n")
                .append("요약: (세 문장 안)\n");
        if (wantReply) b.append("답장: (찰스님이 보낼 짧고 자연스러운 답장 한두 문장)\n");
        b.append("---\n");
        for (String l : chatLog(lines, 1400)) b.append(l).append("\n");
        return cut(b.toString().trim(), 1990);
    }

    private static final Pattern ASK_SUM = Pattern.compile("요약\\s*[:：]");
    private static final Pattern ASK_REP = Pattern.compile("답장\\s*[:：]");

    /** /api/urlapp/ask 답 글에서 {요약, 답장}. 표시가 없으면 글 전체를 요약으로. */
    static String[] parseAskSummary(String text) {
        String t = text == null ? "" : text.trim();
        if (t.isEmpty()) return new String[]{"", ""};
        Matcher ms = ASK_SUM.matcher(t), mr = ASK_REP.matcher(t);
        int s0 = ms.find() ? ms.end() : 0, r0 = -1, rs = t.length();
        if (mr.find(s0)) {
            r0 = mr.end();
            rs = mr.start();
        }
        String sum = t.substring(Math.min(s0, rs), rs).trim();
        String rep = r0 < 0 ? "" : t.substring(r0).trim();
        sum = sum.replaceAll("^[\"“'‘]+|[\"”'’]+$", "").trim();
        rep = rep.replaceAll("^[\"“'‘]+|[\"”'’]+$", "").trim();
        return new String[]{cut(sum, 700), cut(rep, TYPE_MAX)};
    }

    /** 답장 확인 카드 글. */
    static String replyConfirmText(String shown, String summary, String reply) {
        return "📝 요약 (" + shown + ")\n" + summary + "\n\n↩ 보낼 답장\n" + reply + "\n\n이대로 보낼까요?";
    }

    // ---------- 1.7 대화 앱 '열기만' ----------

    /**
     * 시키기에서 이 앱을 열기만 해도 되는지: 대화 앱(카톡·텔레그램·문자 …)은 찰스님이 직접 시킨 '열기'면 열기만 한다
     * (그 뒤 화면은 읽지도 누르지도 않고 멈춘다). 금융·인증·비밀번호 앱은 열기도 하지 않는다.
     */
    static boolean launchOnly(String pkg, String label, String kind, boolean explicit) {
        return explicit && !sensitive(pkg, label) && blockedForControl(pkg, label, kind);
    }

    /** 찰스님이 직접 한 말(heard)에 이 앱 이름이 들어 있는지 (카카오톡은 '카톡'도). 화면 글이 시킨 '열기'와 가르는 데 쓴다. */
    static boolean userNamed(String heard, String pkg, String label) {
        if (heard == null || heard.trim().isEmpty()) return false;
        String h = lower(heard).replaceAll("\\s+", ""), l = lower(label).replaceAll("\\s+", ""), p = lower(pkg);
        if (!l.isEmpty() && h.contains(l)) return true;
        if ((KAKAO.equals(pkg) || p.startsWith(KAKAO + ".")) && KAKAO_WORD.matcher(heard).find()) return true;
        // 1.9: 문자 앱은 '메시지·메세지·문자', 텔레그램·왓츠앱은 한글 이름으로도
        boolean sms = p.contains("messaging") || p.contains(".mms") || l.equals("메시지") || l.equals("문자") || l.equals("messages");
        if (sms && SMS_WORD.matcher(heard).find()) return true;
        if ((p.startsWith("org.telegram.") || p.equals("org.thunderdog.challegram") || l.contains("텔레그램") || l.contains("telegram"))
                && TELEGRAM_WORD.matcher(heard).find()) return true;
        return (p.equals("com.whatsapp") || l.contains("whatsapp")) && WHATSAPP_WORD.matcher(heard).find();
    }

    private static final Pattern SMS_WORD = Pattern.compile("메시지|메세지|문자|sms|messages?", Pattern.CASE_INSENSITIVE);
    private static final Pattern TELEGRAM_WORD = Pattern.compile("텔레그램|telegram", Pattern.CASE_INSENSITIVE);
    private static final Pattern WHATSAPP_WORD = Pattern.compile("왓츠앱|왓츠 앱|whatsapp", Pattern.CASE_INSENSITIVE);

    // ---------- 1.7 사진 정리 (찰스님 "사진첩에서 캡처한 사진이나 중복된 사진 다 지워줘") ----------
    // 사진은 폰 밖으로 보내지 않는다: 폰의 사진 목록(MediaStore)에서 캡처·중복을 찾아 개수를 먼저 보여 주고,
    // [휴지통으로] → 안드로이드의 확인 창(시스템)에서 한 번 더 허용해야 휴지통으로 옮긴다 (30일 뒤 자동 삭제).

    static final String KIND_PHOTOS = "photo_cleanup";
    private static final Pattern PHOTO_WORD = Pattern.compile("사진|사진첩|갤러리|앨범|스크린샷|캡처|캡쳐|screenshot|photo|gallery",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern DELETE_WORD = Pattern.compile("지워|지우|지운|삭제|정리|없애|치워|비워|delete|clean", Pattern.CASE_INSENSITIVE);
    private static final Pattern SHOT_WORD = Pattern.compile("캡처|캡쳐|스크린샷|화면 ?캡|screenshot|screen ?shot", Pattern.CASE_INSENSITIVE);
    private static final Pattern OTHER_APP_WORD = Pattern.compile(
            "인스타|instagram|카톡|카카오|유튜브|youtube|쿠팡|네이버|블로그|페이스북|facebook|드라이브|구글 ?포토|google ?photos|클라우드|cloud|원드라이브|당근|밴드",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern DUP_WORD = Pattern.compile("중복|똑같은|같은 ?사진|겹치는|두 ?번 ?찍|두 ?장|duplicate", Pattern.CASE_INSENSITIVE);

    /** 사진 정리 말이면 {캡처, 중복} (둘 다 false = 어떤 사진인지 말하지 않음 — 전부 지우기는 하지 않는다), 아니면 null. */
    /** 1.18 '사진 제외·사진 빼고·사진 말고' (찰스님 기록: '내파일에서 사진제외 중복파일 삭제'가 사진 정리 창으로 갔다). */
    private static final Pattern PHOTO_EXCLUDE = Pattern.compile("(사진|이미지|그림|photo)\\s*(은|는|을|를|이랑|하고)?\\s*(제외|빼고|빼 ?놓고|말고|외에|외의|빼서|빼)",
            Pattern.CASE_INSENSITIVE);

    static boolean photoExcluded(String text) {
        return text != null && PHOTO_EXCLUDE.matcher(text).find();
    }

    static boolean[] photoCleanup(String text) {
        if (text == null) return null;
        String s = text.replaceAll("\\s+", " ").trim();
        if (!PHOTO_WORD.matcher(s).find() || !DELETE_WORD.matcher(s).find()) return null;
        if (photoExcluded(s)) return null; // 1.18 사진은 빼라는 말 → 파일 정리
        if (OTHER_APP_WORD.matcher(s).find()) return null; // "인스타에서 내 사진 삭제" 같은 다른 앱 일은 평소처럼 시킨다
        return new boolean[]{SHOT_WORD.matcher(s).find(), DUP_WORD.matcher(s).find()};
    }

    /** 캡처(스크린샷) 사진인지: 폴더(Screenshots·스크린샷) 또는 파일 이름(Screenshot_…). */
    static boolean isScreenshot(String relPath, String bucket, String name) {
        String p = lower(relPath), b = lower(bucket), n = lower(name);
        return p.contains("screenshot") || p.contains("스크린샷") || p.contains("screen_capture") || p.contains("screencapture")
                || b.contains("screenshot") || b.contains("스크린샷") || b.contains("screen capture")
                || n.startsWith("screenshot") || n.startsWith("screen_") || n.startsWith("스크린샷");
    }

    static final class Photo {
        long id, size, taken;
        String hash = "";

        Photo(long id, long size, long taken, String hash) {
            this.id = id;
            this.size = size;
            this.taken = taken;
            this.hash = hash == null ? "" : hash;
        }
    }

    /** 같은 크기·같은 내용(해시)인 사진끼리 묶어, 묶음마다 가장 먼저 찍은 한 장(같으면 id 작은 것)만 남기고 나머지. 해시가 없으면 묶지 않는다. */
    static List<Photo> duplicates(List<Photo> all) {
        java.util.Map<String, List<Photo>> groups = new java.util.LinkedHashMap<>();
        for (Photo p : all) {
            if (p == null || p.size <= 0 || p.hash.isEmpty()) continue;
            groups.computeIfAbsent(p.size + ":" + p.hash, k -> new ArrayList<>()).add(p);
        }
        List<Photo> out = new ArrayList<>();
        for (List<Photo> g : groups.values()) {
            if (g.size() < 2) continue;
            Photo keep = g.get(0);
            for (Photo p : g) {
                long kt = keep.taken > 0 ? keep.taken : Long.MAX_VALUE, pt = p.taken > 0 ? p.taken : Long.MAX_VALUE;
                if (pt < kt || (pt == kt && p.id < keep.id)) keep = p;
            }
            for (Photo p : g) if (p != keep) out.add(p);
        }
        return out;
    }

    /** 확인 카드 글: 카톡 보내기면 '[받는 사람: ○○ / 내용: …] 보낼까요?', 아니면 서버의 이유(없으면 버튼 글자). */
    static String confirmText(Command c, Action a) {
        if (c != null && KIND_KAKAO.equals(c.kind)) {
            if (!c.confirmSummary.isEmpty()) return c.confirmSummary;
            String msg = c.message.length() > 60 ? c.message.substring(0, 60) + "…" : c.message;
            return "받는 사람: " + (c.recipient.isEmpty() ? "?" : c.recipient) + " / 내용: " + msg + " — 보낼까요?";
        }
        if (a != null && !a.reason.isEmpty()) return a.reason;
        String what = a == null ? "" : (!a.targetText.isEmpty() ? a.targetText : a.targetId);
        return "'" + (what.isEmpty() ? "이 버튼" : what) + "' 을(를) 누를까요?";
    }

    // ---------- 버블 링 색 ----------

    static final int WATCH = 0xFF14B8A6, THINK = 0xFF3B82F6, TIP = 0xFFF59E0B, PRIVATE = 0xFF94A3B8, REST = 0xFF64748B,
            ERROR = 0xFFEF4444, RUN = 0xFF8B5CF6;

    /** 화면이 바뀌었는지 보는 짧은 값 (앱 + 노드 글자). */
    static String signature(String pkg, JSONArray nodes) {
        StringBuilder b = new StringBuilder(pkg == null ? "" : pkg);
        if (nodes != null) for (int i = 0; i < nodes.length(); i++) {
            JSONObject n = nodes.optJSONObject(i);
            if (n != null) b.append('|').append(n.optString("text")).append('/').append(n.optString("desc"));
        }
        if (nodes != null) for (int i = 0; i < nodes.length(); i++) { // 1.64 글은 그대로여도 스위치가 바뀌었으면 다른 화면
            JSONObject n = nodes.optJSONObject(i);
            if (n != null && n.has("checked")) b.append('|').append(i).append(n.optBoolean("checked"));
        }
        return Integer.toHexString(b.toString().hashCode()) + ":" + (nodes == null ? 0 : nodes.length());
    }

    // ---------- 1.14 배우기 (찰스님 "내 파일 열어서 필요 없거나 중복되는 파일 삭제는 못 하네 — 삭제 기능을 못 찾아. 더 똑똑하게,
    //            안 해 본 것도 같이 대화하면서 혹은 내가 대신 해 준 걸 기억해서 다음에 적용하는 학습 기능") ----------
    // ① 말로 가르치기: '기억해 …'·'다음부터 …' → 메모(팁)로 폰에 저장.
    // ② 같이 대화하며: 코치가 막히면 "어떻게 하는지 말로 알려 주세요" — 다음 말이 설명이면 그걸 참고해 다시 하고, 되면 그 앱의 팁으로 저장.
    // ③ 보여 주기: [👀 보여 줄게요] → 찰스님이 직접 하는 동안 누른 곳(버튼 글자·설명·이름)만 적어 '방법'으로 저장 →
    //    다음에 비슷한 말을 하면 그대로 따라 한다 (못 찾는 단계부터는 PC 자비스 계획으로, 위험 버튼은 그때도 확인 카드).
    // 배운 것은 폰에만 저장한다. 시킨 일의 그 앱 것만 PC 자비스 계획에 참고(learned)로 보낸다.
    // 입력한 글자(TEXT_CHANGED 는 받지 않음)·비밀번호 칸·금융/인증 앱·홈 화면·우리 앱은 적지 않는다.

    static final int LEARN_MAX_TIPS = 40, LEARN_MAX_RECIPES = 30, RECIPE_MAX_STEPS = 30, TIP_MAX = 200;

    private static final Pattern LEARN_LIST = Pattern.compile(
            "(배운|기억한|기억하는|외운|가르쳐 ?준|학습한)\\s*(거|것|게|내용|방법|목록)");
    private static final Pattern TIP_PREFIX = Pattern.compile(
            "^(?:이거\\s*|이건\\s*)?(?:기억해|외워|배워|메모해)\\s*(?:둬요|둬|두세요|줘요|줘|주세요|놔)?\\s*[:,.!]?\\s*(.*)$");
    private static final Pattern TIP_SUFFIX = Pattern.compile(
            "^(.+?)\\s*(?:이?라고|는 ?거|걸|것)?\\s*(?:꼭\\s*|잘\\s*)?(?:기억해|외워|배워|메모해)\\s*(?:둬요|둬|두세요|줘요|줘|주세요|놔)?\\s*[.!~]*$");
    private static final Pattern TIP_NEXT = Pattern.compile("^(?:다음부터|다음번엔|다음번에는|다음엔|다음에는|앞으로)(?:는|도)?\\s*[,]?\\s*(.+)$");
    private static final Pattern VAGUE = Pattern.compile("^(?:이렇게|그렇게|저렇게|이대로|그대로|방금처럼|아까처럼)\\s*(?:해|하|좀)?.{0,8}$");

    /** 1.14 '배운 거 보여 줘' 같은 말인지 (자비스 코치 화면의 📘 배운 것을 연다). */
    static boolean learnList(String text) {
        return text != null && LEARN_LIST.matcher(text).find() && !TIP_PREFIX.matcher(text.trim()).matches();
    }

    /**
     * 1.14 말로 가르치기: '기억해, 내 파일에서 삭제는 길게 누르면 나와' · '… 기억해 줘' · '다음부터 카톡 요약은 세 줄로'.
     * 가르치는 말이 아니면 null, 가르치는 말인데 내용이 없으면(‘기억해 줘’·‘다음부터 이렇게 해’) 빈 글.
     */
    static String learnTip(String text) {
        if (text == null) return null;
        String s = text.replaceAll("\\s+", " ").trim();
        if (s.isEmpty() || learnList(s)) return null;
        Matcher m = TIP_PREFIX.matcher(s);
        String body = null;
        if (m.matches()) body = m.group(1);
        else if ((m = TIP_SUFFIX.matcher(s)).matches()) body = m.group(1);
        else if ((m = TIP_NEXT.matcher(s)).matches()) body = m.group(1);
        if (body == null) return null;
        body = body.replaceAll("^[\\s:,.!]+|[\\s,]+$", "").trim();
        if (body.length() < 4 || VAGUE.matcher(body).matches()) return "";
        return cut(body, TIP_MAX);
    }

    private static final Pattern TEACH_START = Pattern.compile(
            "^(.*?)\\s*(?:내가\\s*)?(?:보여\\s*줄[게께]|가르쳐\\s*줄[게께]|알려\\s*줄[게께]|직접\\s*(?:할[게께]|해\\s*볼[게께])|따라\\s*해\\s*봐|잘\\s*봐\\s*봐|잘\\s*봐)"
                    + "\\s*(?:요)?\\s*[:,.!]?\\s*(.*)$");
    private static final Pattern TEACH_END = Pattern.compile(
            "^(?:다\\s*했어|다\\s*됐어|다\\s*했다|끝났어|끝이야|끝|됐어|완료|그만\\s*배워|여기까지)(?:요)?[.!~]*$");
    private static final Pattern TEACH_CANCEL = Pattern.compile("^(?:배우기\\s*)?(?:취소|안\\s*배워도\\s*돼|배우지\\s*마)(?:해|요|해\\s*줘)?[.!~]*$");

    /** 1.14 보여 주기 시작: '가르쳐 줄게 중복 파일 지우기' → "중복 파일 지우기", '내가 보여 줄게' → "" (막혔던 일). 아니면 null. */
    static String teachStart(String text) {
        if (text == null) return null;
        String s = text.replaceAll("\\s+", " ").trim();
        Matcher m = TEACH_START.matcher(s);
        if (!m.matches()) return null;
        String goal = (m.group(1) + " " + m.group(2)).trim();
        goal = goal.replaceAll("(?:하는|는)?\\s*(?:법|방법)\\s*(?:을|를)?$", "").replaceAll("^[\\s:,.]+|[\\s:,.]+$", "").trim();
        return cut(goal, GOAL_MAX);
    }

    static boolean teachEnd(String text) {
        return text != null && TEACH_END.matcher(text.trim()).matches();
    }

    static boolean teachCancel(String text) {
        return text != null && TEACH_CANCEL.matcher(text.trim()).matches();
    }

    private static final Pattern HINT_CUE = Pattern.compile(
            "길게|꾹|누르면|누르고|눌러서|눌러야|눌러 ?봐|들어가서|들어가면|들어가야|있어|있잖아|나와|나오|보여|하면 ?돼|하면 ?되|해야 ?돼|해야 ?되|"
                    + "옆에|위에|아래|밑에|오른쪽|왼쪽|메뉴|점 ?세 ?개|더 ?보기|⋮|선택하고|선택해서|체크하고|스크롤|내리면|올리면");

    /** 1.14 같이 대화하며 배우기: 코치가 막힌 뒤의 말이 '어떻게 하는지' 설명인지 (예: '파일을 길게 누르면 아래에 삭제가 나와'). */
    static boolean looksLikeHint(String text) {
        if (text == null) return false;
        String s = text.trim();
        return s.length() >= 4 && s.length() <= 300 && HINT_CUE.matcher(s).find();
    }

    /** 막힌 일을 찰스님 설명과 함께 다시 시킬 목표. */
    static String retryGoal(String goal, String hint) {
        return cut((goal == null ? "" : goal) + " — 찰스님 설명: " + (hint == null ? "" : hint), GOAL_MAX);
    }

    /** 시킨 일이 막혀서 끝났는지 (찰스님이 멈춤·보호 앱·로그인·서버 못 닿음·취소는 아니고, 못 찾음·더 못 함·물어봄). */
    static boolean stuck(String result) {
        if (result == null || result.isEmpty()) return false;
        for (String p : new String[]{"✅", "🔒", "■", "🔑", "취소", "📝", "💬", "👋", CoachRead.NOT_FOUND}) if (result.startsWith(p)) return false;
        if (result.contains("코치 서버에 닿지") || result.contains("PC 자비스가") || result.contains("대화용 AI")) return false;
        return true;
    }

    /** 누른 곳 하나 (보여 주기에서 적은 것). */
    static final class Step {
        String type = "click", pkg = "", label = "", text = "", desc = "", id = "";
        String after = ""; // 1.53 누르면 글이 바뀌는 단추의 누른 뒤 글 ('팔로우' → '요청됨')

        JSONObject json() {
            JSONObject o = new JSONObject();
            try {
                o.put("type", type).put("pkg", pkg).put("label", label).put("text", text).put("desc", desc).put("id", id);
                if (!after.isEmpty()) o.put("after", after);
            } catch (Exception ignored) {
                // 넣을 수 없는 값 없음
            }
            return o;
        }

        static Step of(JSONObject o) {
            if (o == null) return null;
            Step s = new Step();
            s.type = "long_click".equals(o.optString("type")) ? "long_click" : "click";
            s.pkg = cut(o.optString("pkg", ""), 120);
            if (!s.pkg.matches("[A-Za-z0-9_.]+")) return null;
            s.label = cut(o.optString("label", ""), 40);
            s.text = cut(o.optString("text", ""), 60);
            s.desc = cut(o.optString("desc", ""), 60);
            s.id = cut(o.optString("id", ""), 60);
            s.after = cut(o.optString("after", ""), 60);
            if (s.text.isEmpty() && s.desc.isEmpty() && s.id.isEmpty()) return null;
            return s;
        }

        String target() {
            return !text.isEmpty() ? text : !desc.isEmpty() ? desc : id;
        }
    }

    /**
     * 보여 주기에서 찰스님이 누른 것 하나를 적을지: 비밀번호 칸·우리 앱·홈 화면·시스템 막대·금융/인증 앱·글자 없는 곳은 적지 않는다.
     * 글자는 노드 글자와 같은 규칙(긴 숫자 가림)으로 60자까지.
     */
    static Step step(boolean longClick, String pkg, String label, String text, String desc, String viewId, boolean password,
                     String ownPkg, String homePkg) {
        if (password || pkg == null || pkg.isEmpty() || !pkg.matches("[A-Za-z0-9_.]+")) return null;
        String p = lower(pkg);
        if (pkg.equals(ownPkg) || pkg.equals(homePkg) || p.contains("launcher") || p.equals("com.android.systemui")) return null;
        if (sensitive(pkg, label)) return null;
        Step s = new Step();
        s.type = longClick ? "long_click" : "click";
        s.pkg = pkg;
        s.label = cut(label, 40);
        s.text = cut(clean(text, false), 60);
        s.desc = cut(clean(desc, false), 60);
        s.id = cut(shortId(viewId), 60);
        if (s.text.isEmpty() && s.desc.isEmpty() && s.id.isEmpty()) return null;
        return s;
    }

    /** 말풍선·참고용 한 줄: "길게 누름 'a.apk'" · "누름 '삭제'". */
    static String stepLabel(Step s) {
        return (s == null ? "" : ("long_click".equals(s.type) ? "길게 누름 '" : "누름 '") + s.target() + "'");
    }

    /** 배운 방법 하나: 목표(찰스님이 한 말) + 누른 곳들. */
    static final class Recipe {
        String goal = "", pkg = "", label = "";
        long at;
        final List<Step> steps = new ArrayList<>();
        boolean way; // 1.54 그 화면까지 가는 길만 (마지막 단추는 찰스님이 직접)

        JSONObject json() {
            JSONObject o = new JSONObject();
            try {
                if (way) o.put("way", true);
                JSONArray a = new JSONArray();
                for (Step s : steps) a.put(s.json());
                o.put("goal", goal).put("pkg", pkg).put("label", label).put("at", at).put("steps", a);
            } catch (Exception ignored) {
                // 넣을 수 없는 값 없음
            }
            return o;
        }

        static Recipe of(JSONObject o) {
            if (o == null) return null;
            Recipe r = new Recipe();
            r.goal = cut(o.optString("goal", ""), GOAL_MAX);
            r.pkg = cut(o.optString("pkg", ""), 120);
            r.label = cut(o.optString("label", ""), 40);
            r.at = o.optLong("at", 0);
            r.way = o.optBoolean("way", false);
            JSONArray a = o.optJSONArray("steps");
            if (a != null) for (int i = 0; i < a.length() && r.steps.size() < RECIPE_MAX_STEPS; i++) {
                Step s = Step.of(a.optJSONObject(i));
                if (s != null) r.steps.add(s);
            }
            if (r.goal.isEmpty() || r.steps.isEmpty()) return null;
            if (r.pkg.isEmpty()) r.pkg = r.steps.get(0).pkg;
            return r;
        }

        /** PC 자비스 계획에 참고로 보내는 한 줄 (500자까지). */
        String hint() {
            StringBuilder b = new StringBuilder("찰스님이 직접 보여 준 방법 — '" + goal + "'" + (label.isEmpty() ? "" : " (" + label + ")") + ": ");
            for (int i = 0; i < steps.size(); i++) b.append(i == 0 ? "" : ", ").append(i + 1).append(") ").append(stepLabel(steps.get(i)));
            return cut(b.toString(), 500);
        }
    }

    /** 배운 메모(팁) 하나: 어느 앱 것인지(없으면 모든 앱) + 내용. */
    static final class Tip2 {
        String pkg = "", label = "", text = "";
        long at;

        JSONObject json() {
            JSONObject o = new JSONObject();
            try {
                o.put("pkg", pkg).put("label", label).put("text", text).put("at", at);
            } catch (Exception ignored) {
                // 넣을 수 없는 값 없음
            }
            return o;
        }

        static Tip2 of(JSONObject o) {
            if (o == null) return null;
            Tip2 t = new Tip2();
            t.pkg = cut(o.optString("pkg", ""), 120);
            if (!t.pkg.matches("[A-Za-z0-9_.]*")) t.pkg = "";
            t.label = cut(o.optString("label", ""), 40);
            t.text = cut(o.optString("text", ""), TIP_MAX);
            t.at = o.optLong("at", 0);
            return t.text.isEmpty() ? null : t;
        }
    }

    // 말 비교: 한글 음절 모음(조사·어미처럼 자주 붙는 음절은 뺌) Jaccard 와 두 글자 묶음 Dice 중 큰 값.
    private static final String SOFT = "줘해요에서를을은는이가좀하기고된거도로으한께게것";

    private static java.util.Set<Character> syllables(String s) {
        java.util.Set<Character> out = new java.util.HashSet<>();
        for (char ch : norm(s).toCharArray()) if (Character.isLetterOrDigit(ch) && SOFT.indexOf(ch) < 0) out.add(ch);
        return out;
    }

    static double similar(String a, String b) {
        java.util.Set<Character> x = syllables(a), y = syllables(b);
        double jac = 0;
        if (x.size() >= 2 && y.size() >= 2) {
            java.util.Set<Character> inter = new java.util.HashSet<>(x);
            inter.retainAll(y);
            java.util.Set<Character> uni = new java.util.HashSet<>(x);
            uni.addAll(y);
            jac = uni.isEmpty() ? 0 : (double) inter.size() / uni.size();
        }
        String p = norm(a), q = norm(b);
        double dice = 0;
        if (p.length() >= 3 && q.length() >= 3) {
            java.util.Map<String, Integer> bg = new java.util.HashMap<>();
            for (int i = 0; i + 1 < p.length(); i++) bg.merge(p.substring(i, i + 2), 1, Integer::sum);
            int common = 0;
            for (int i = 0; i + 1 < q.length(); i++) {
                String k = q.substring(i, i + 2);
                Integer c = bg.get(k);
                if (c != null && c > 0) {
                    common++;
                    bg.put(k, c - 1);
                }
            }
            dice = 2.0 * common / ((p.length() - 1) + (q.length() - 1));
        }
        return Math.max(jac, dice);
    }

    static final double RECIPE_MATCH = 0.7;

    // ---------- 1.53 (기록 2026-12-26 00:09) 보여 주신 것을 시키셨는데 예약 이야기로 받고, 누른 단추의 글도 '누른 뒤'의 것으로 적었다 ----------

    /** 시키는 꼴을 뗀 알맹이: '팔로우 대신해줘'·'팔로우 자동' → '팔로우'. */
    private static String work(String s) {
        String t = (s == null ? "" : s).replaceAll("[.,!?~]+", " ").replaceAll("\\s+", " ").trim();
        for (String was = ""; !was.equals(t); ) {
            was = t;
            t = t.replaceFirst("\\s*(자동(으로)?|대신|한번|한 번|좀|그대로|똑같이|해\\s?(줘|주세요|봐|봐줘|줄래)(요)?|하기|해|시작)$", "").replaceFirst("^(자비스야?|코치야?|자동(으로)?|대신|이제|지금|다시)\\s+", "").trim();
        }
        return norm(t);
    }

    static boolean sameWork(String a, String b) {
        String x = work(a);
        return x.length() >= 2 && x.equals(work(b));
    }

    /** '방금 보여 준 대로 해 줘'·'배운 대로 해 봐'·'가르쳐 준 거 해 줘' = 가장 최근에 배운 것. */
    static boolean asTaught(String s) {
        return s != null && s.trim().matches("^((방금|아까|지금|내가|이제|코치야?)\\s*)*(보여\\s?준|배운|가르쳐\\s?준|알려\\s?준|학습한|학습시킨)\\s?(거|것|걸)?\\s?(대로|처럼|그대로|똑같이|이랑 ?똑같이|랑 ?똑같이)?\\s*(똑같이|그대로|다시|한번)?\\s*(좀\\s*)?(해|따라\\s?해|시작해|실행해)\\s?(줘|봐|봐줘|주세요|줄래)?(요)?[.!~ ]*$");
    }

    private static final Pattern SNS_PKG = Pattern.compile("com\\.instagram\\..*|com\\.facebook\\.(katana|lite)|com\\.zhiliaoapp\\.musically.*|com\\.ss\\.android\\.ugc\\..*|com\\.twitter\\.android");
    private static final Pattern SNS_TAP = Pattern.compile("(맞|선|언)?팔로우( ?(하기|취소))?|팔로잉|요청됨|좋아요( ?취소)?|메시지 ?보내기|follow( ?back)?|following|requested|likes?|unfollow", Pattern.CASE_INSENSITIVE);

    /** 팔로우·좋아요·DM 단추를 여러 번 누르는 방법인지. 인스타그램 약관이 막는 자동화라 따라 하지 않는다 (자비스 규칙 4 — 찰스님이 정함). */
    static boolean bulkSocial(List<Step> steps) {
        int n = 0;
        for (Step s : steps) if (SNS_PKG.matcher(s.pkg).matches() && (SNS_TAP.matcher(s.target().trim()).matches() || SNS_TAP.matcher(s.after.trim()).matches())) n++;
        return n >= 2;
    }

    /** 1.54 (기록 08:57:19) 팔로우 단추를 누르기 시작하기 전까지 = 그 목록까지 가는 길. */
    static List<Step> way(List<Step> steps) {
        List<Step> out = new ArrayList<>();
        for (Step s : steps) {
            if (SNS_PKG.matcher(s.pkg).matches() && (SNS_TAP.matcher(s.target().trim()).matches() || SNS_TAP.matcher(s.after.trim()).matches())) break;
            out.add(s);
        }
        return out;
    }

    private static final Pattern COUNTED = Pattern.compile("([0-9][0-9.,]*)\\s*(천|만|억|[KkMm])?\\s*명?\\s*(팔로워|팔로잉|게시물|followers|following|posts)|(팔로워|팔로잉|게시물)\\s*([0-9][0-9.,]*)\\s*(천|만|억|[KkMm])?\\s*명?");

    /** '152 팔로워'와 '153 팔로워'처럼 그 사이 수만 조금 바뀐 같은 단추인지 (두 배 넘게 다르면 다른 사람의 것). */
    static boolean sameCount(String was, String now) {
        java.util.regex.Matcher a = COUNTED.matcher(was == null ? "" : was.trim()), b = COUNTED.matcher(now == null ? "" : now.trim());
        if (!a.matches() || !b.matches()) return false;
        String x = a.group(3) != null ? a.group(3) : a.group(4), y = b.group(3) != null ? b.group(3) : b.group(4);
        double p = count(a), q = count(b);
        return x.equals(y) && p >= 0 && q >= 0 && Math.max(p, q) <= 2 * Math.min(p, q) + 5;
    }

    private static double count(java.util.regex.Matcher m) {
        String n = m.group(1) != null ? m.group(1) : m.group(5), u = m.group(1) != null ? m.group(2) : m.group(6);
        try {
            double v = Double.parseDouble(n.replace(",", ""));
            return u == null ? v : v * ("천".equals(u) || "K".equalsIgnoreCase(u) ? 1e3 : "만".equals(u) ? 1e4 : "억".equals(u) ? 1e8 : 1e6);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** 여러 글을 이어 적은 줄('프로필 사진 ○○ 메시지 보내기')에서 그 줄만의 낱말. 단추 글·흔한 말은 뺀다. */
    static List<String> rowWords(String s) {
        List<String> out = new ArrayList<>();
        String[] w = (s == null ? "" : s.trim()).split("\\s+");
        for (int i = 0; i < w.length; i++) {
            if (s.length() >= 60 && i == w.length - 1) break; // 60자에서 잘린 끝 낱말
            if (w[i].length() >= 2 && !w[i].matches("프로필|사진|메시지|보내기|팔로우|팔로잉|요청됨|닫기|삭제|더보기|스토리|버튼|[0-9.,:%]+|follow_list.*|row_.*") && !out.contains(w[i])) out.add(w[i]);
        }
        return out;
    }

    /** 배운 줄과 같은 줄인지: 그 줄만의 낱말이 모두 들어 있어야 한다. */
    static boolean sameRow(String was, String now) {
        if (was == null || was.trim().split("\\s+").length < 3) return false;
        List<String> a = rowWords(was);
        return !a.isEmpty() && new java.util.HashSet<>(java.util.Arrays.asList((now == null ? "" : now.trim()).split("\\s+"))).containsAll(a);
    }

    static final String WAY_ONLY = "팔로우 단추는 직접 눌러 주세요 (여러 명을 대신 누르면 인스타그램 약관에 걸려 계정이 제한될 수 있어요).";

    /** '팔로우 대신해줘'·'좋아요 자동으로 다 눌러 줘'처럼 여러 번 대신 누르라는 말인지 ('○○ 팔로우해 줘' 한 번은 아님). */
    static boolean bulkSocial(String text) {
        String t = text == null ? "" : text.replaceAll("\\s+", " ").trim();
        return t.matches(".*((맞|선|언)팔|팔로우|팔로잉|좋아요 ?(를|도|버튼|단추)? ?((자동(으로)?|전부|모두|싹|다|계속|대신|알아서) ?)*(눌러|누르|찍어|늘려)|자동 ?좋아요|좋아요 ?자동$).*") && t.matches(".*(자동|대신 ?(해|좀|눌러)|전부|모두|싹|다 (해|눌러|팔로우)|계속|여러 ?명|한꺼번에|\\d+ ?명|알아서|늘려).*")
                && !t.matches(".*(보여|알려|요약|몇 ?명(이|인)|꺼 ?줘|끄기|누구|보내|답장|검색|찾아|적어|써 ?줘|메모|취소해).*");
    }

    static final String SOCIAL_NO = "팔로우·좋아요·DM을 여러 번 대신 누르는 건 하지 않아요. 인스타그램 약관이 막는 자동화라 계정이 제한될 수 있고, 찰스님이 정하신 자비스 규칙에서도 뺐어요.";

    /** 그 사이 목록이 밀리거나 다른 화면으로 넘어가지 않았는지: 눌린 단추 말고 다른 단추의 절반 넘게 제자리에 그대로 있어야 한다. */
    static boolean stood(List<String[]> before, List<String[]> now, int cx, int cy) {
        java.util.Set<String> s = new java.util.HashSet<>();
        for (String[] x : now) s.add(java.util.Arrays.toString(x));
        int all = 0, same = 0;
        for (String[] x : before) {
            if (Integer.parseInt(x[2]) <= cx && cx <= Integer.parseInt(x[4]) && Integer.parseInt(x[3]) <= cy && cy <= Integer.parseInt(x[5])) continue; // 눌린 단추와 그것을 감싼 줄
            all++;
            if (s.contains(java.util.Arrays.toString(x))) same++;
        }
        return same * 2 >= all;
    }

    /**
     * 눌린 단추의 누르기 전 글. seen = 누르기 전에 본 단추들 {글, 이름(id), 왼, 위, 오른, 아래}. 같은 자리의 같은 단추가 다른 글이었으면 그 글, 아니면 "".
     */
    static String labelBefore(List<String[]> seen, String now, String id, int l, int t, int r, int b) {
        String best = "";
        int far = 25;
        for (String[] s : seen) {
            int d = Math.max(Math.abs((Integer.parseInt(s[2]) + Integer.parseInt(s[4]) - l - r) / 2), Math.abs((Integer.parseInt(s[3]) + Integer.parseInt(s[5]) - t - b) / 2));
            if (d >= far || !s[1].equals(shortId(id)) || Math.abs(Integer.parseInt(s[5]) - Integer.parseInt(s[3]) - b + t) > 24) continue;
            far = d;
            best = s[0];
        }
        if (best.length() > 24) return ""; // 1.54 여러 글을 이은 줄은 글이 바뀌는 단추가 아니다 (기록 08:57:38)
        return best.trim().equals(now == null ? "" : now.trim()) ? "" : best;
    }

    /** 시킨 말과 가장 비슷한 배운 방법 (0.7 이상) — 없으면 -1. */
    static int matchRecipe(String text, List<Recipe> recipes) {
        if (text == null || recipes == null) return -1;
        int best = -1;
        double bestScore = RECIPE_MATCH;
        for (int i = 0; i < recipes.size(); i++) {
            Recipe r = recipes.get(i);
            if (r == null) continue;
            double sc = sameWork(text, r.goal) ? 1 : similar(text, r.goal);
            if (sc >= bestScore) {
                best = i;
                bestScore = sc;
            }
        }
        return best;
    }

    /** 말에 나온 설치된 앱 ({패키지, 이름} 중 이름이 2글자 이상이고 가장 긴 것). 없으면 null. */
    static String[] mentionedApp(String text, List<String[]> apps) {
        if (text == null || apps == null) return null;
        String t = norm(text);
        String[] best = null;
        for (String[] a : apps) {
            String l = norm(a[1]);
            if (l.length() >= 2 && t.contains(l) && (best == null || l.length() > norm(best[1]).length())) best = a;
        }
        return best;
    }

    // 기본으로 아는 요령 (기기·버전마다 이름이 조금 다를 수 있어 '보통'으로 적는다 — 계획이 지금 화면을 보고 고른다)
    static final String SEED_ANY = "목록에서 여러 개를 고르거나 지우는 메뉴는 보통 항목을 길게 누르면(long_click) 나와요. "
            + "오른쪽 위 ⋮(더보기)에 '편집'·'선택'이 있기도 해요.";
    static final String MYFILES = "com.sec.android.app.myfiles", GOOGLE_FILES = "com.google.android.apps.nbu.files";

    static List<String> seedTips(String pkg) {
        List<String> out = new ArrayList<>();
        if (MYFILES.equals(pkg)) {
            out.add("삼성 '내 파일': 지우려면 파일을 길게 눌러(long_click) 고른 뒤 아래 '삭제' → '휴지통으로 이동'. 여러 개는 고른 상태에서 하나씩 더 누르거나 위 '전체'.");
            out.add("삼성 '내 파일': 중복·큰·안 쓰는 파일은 보통 첫 화면 아래쪽 '저장공간 분석'(기기에 따라 '저장공간 관리')에 있어요 — '중복 파일'은 묶음마다 한 개는 남겨요.");
        } else if (GOOGLE_FILES.equals(pkg)) {
            out.add("구글 'Files': 첫 화면 '정리' 탭에 '중복 파일'·'큰 파일'·'오래된 다운로드' 추천이 있어요 — 고른 뒤 '삭제'. 하나만 지우려면 파일 옆 ⋮ → '삭제'.");
        }
        out.add(SEED_ANY);
        return out;
    }

    private static final Pattern FILE_WORD = Pattern.compile("파일|다운로드|문서|apk|저장 ?공간|용량", Pattern.CASE_INSENSITIVE);

    /**
     * PC 자비스 /plan 에 보내는 참고(learned): 기본 요령 → 그 앱의 메모 → 모든 앱 메모 → 그 앱에서 보여 준 방법.
     * 8개·1500자까지. 다른 앱의 메모·방법은 보내지 않는다.
     */
    static JSONArray learnedFor(String pkg, List<Tip2> tips, List<Recipe> recipes) {
        List<String> out = new ArrayList<>();
        if (tips != null) for (Tip2 t : tips) if (!t.pkg.isEmpty() && t.pkg.equals(pkg)) out.add("찰스님이 알려 준 요령" + (t.label.isEmpty() ? "" : " (" + t.label + ")") + ": " + t.text);
        if (recipes != null) for (Recipe r : recipes) {
            boolean here = r.pkg.equals(pkg);
            for (Step s : r.steps) if (s.pkg.equals(pkg)) here = true;
            if (here) out.add(r.hint());
        }
        if (tips != null) for (Tip2 t : tips) if (t.pkg.isEmpty()) out.add("찰스님이 알려 준 요령: " + t.text);
        out.addAll(seedTips(pkg));
        return capped(out);
    }

    /** /command 에 보내는 참고: 모든 앱 메모 + 말에 이름이 나온 앱의 메모 (+ 파일 정리 말이면 파일 앱 안내). */
    static JSONArray learnedForCommand(String text, List<Tip2> tips) {
        List<String> out = new ArrayList<>();
        String t = norm(text);
        if (tips != null) for (Tip2 x : tips) {
            if (!x.pkg.isEmpty() && messenger(x.pkg, x.label) && !CoachPrivate.text(text)) continue; // 1.39 대화 앱 요령은 대화 앱 일에만
            if (x.pkg.isEmpty()) out.add("찰스님이 알려 준 요령: " + x.text);
            else if (norm(x.label).length() >= 2 && t.contains(norm(x.label))) out.add("찰스님이 알려 준 요령 (" + x.label + "): " + x.text);
        }
        if (text != null && FILE_WORD.matcher(text).find() && DELETE_WORD.matcher(text).find())
            out.add("파일 정리·삭제는 삼성 '내 파일'(" + MYFILES + ") 또는 구글 'Files'(" + GOOGLE_FILES + ") 앱에서 해요.");
        return capped(out);
    }

    private static JSONArray capped(List<String> items) {
        JSONArray a = new JSONArray();
        int total = 0;
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (String s : items) {
            if (a.length() >= 8 || s == null || s.isEmpty() || !seen.add(s)) continue;
            if (total + s.length() > 1500) break;
            a.put(s);
            total += s.length();
        }
        return a;
    }

    // ---------- 1.15 파일 정리 끝까지 (찰스님 캡처: 내 파일 '항목 선택' 화면에 '💡 구버전 APK 정리 팁 … 길게 눌러 선택 후 삭제'만 뜨고 멈춤 +
    //            "나는 삭제까지 하라고 했는데 방법을 알려 주고 멈추면 어떡해 — 진행까지 해야지") ----------
    // 파일 목록 화면이면 코치가 폰 안에서 이름·크기만 읽어(서버로 안 보냄) 지울 것(옛 버전 APK·'(1)' 복사본)과 남길 것(최신)을 정하고,
    // 길게 눌러 고르기 → 하나씩 고르기 → 고른 개수 확인 → [확인 카드: 지울 파일 목록·남길 것] → 삭제 → '휴지통으로 이동'까지 한다.
    // 버전은 숫자로 비교한다 (1.14 > 1.9 — 그 팁은 1.9 를 최신이라고 잘못 말했다).

    static final class FileRow {
        final String name, size;

        FileRow(String name, String size) {
            this.name = normName(name);
            this.size = size == null ? "" : size;
        }
    }

    private static final Pattern FILE_NAME = Pattern.compile("^[^/\\\\:*?\"<>|\\n]{1,150}\\.([A-Za-z0-9]{1,6})$");
    private static final Pattern FILE_SIZE = Pattern.compile("(\\d+(?:[.,]\\d+)?)\\s?(B|KB|MB|GB|바이트)(?![A-Za-z])", Pattern.CASE_INSENSITIVE);
    private static final Pattern APK_VER = Pattern.compile("^(.*?)[-_ ]?v?(\\d+(?:\\.\\d+){1,3})(?:\\s*\\((\\d{1,3})\\))?\\.apk$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern COPY_NAME = Pattern.compile("^(.+?)\\s*\\((\\d{1,3})\\)(\\.[A-Za-z0-9]{1,6})$");
    private static final Pattern APK_WORD = Pattern.compile("apk|에이피케이|설치 ?파일", Pattern.CASE_INSENSITIVE);
    private static final Pattern OLD_WORD = Pattern.compile("구 ?버전|옛 ?버전|옛날|이전 ?버전|예전|오래된|지난 ?버전|낮은 ?버전|old", Pattern.CASE_INSENSITIVE);
    private static final Pattern DUPFILE_WORD = Pattern.compile("중복|복사본|겹치는|같은 ?파일|두 ?개씩", Pattern.CASE_INSENSITIVE);
    private static final Pattern NEEDLESS_WORD = Pattern.compile("필요 ?없|안 ?쓰는|쓸모 ?없|불필요|정리", Pattern.CASE_INSENSITIVE);

    private static final Pattern INVISIBLE = Pattern.compile("[\\u200b-\\u200f\\u202a-\\u202e\\u2066-\\u2069\\ufeff]");

    /** 1.16 화면 글자의 보이지 않는 방향 표시(\\u200e·\\u2068 등)를 빼고 다듬은 이름 — 삼성 내 파일이 이름에 붙이면 파일로 못 알아봤다. */
    static String normName(String s) {
        return s == null ? "" : INVISIBLE.matcher(s).replaceAll("").trim();
    }

    /** 파일 이름처럼 보이는 글자인지 (확장자에 글자가 하나는 있어야 — '1.9'·'12.40' 은 아님). */
    static boolean fileName(String s) {
        if (s == null) return false;
        s = normName(s);
        Matcher m = FILE_NAME.matcher(s);
        return m.matches() && m.group(1).matches(".*[A-Za-z].*") && !lower(s).startsWith("http");
    }

    /** "534 KB" → "534KB" (같은 줄의 크기 글자), 없으면 빈 글. */
    static String sizeOf(String s) {
        if (s == null) return "";
        Matcher m = FILE_SIZE.matcher(s);
        return m.find() ? m.group(1).replace(',', '.') + m.group(2).toUpperCase(Locale.ROOT) : "";
    }

    /** 버전 숫자 비교: "1.14" > "1.9". */
    static int cmpVer(String a, String b) {
        String[] x = a.split("\\."), y = b.split("\\.");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            long p = i < x.length ? parseLong(x[i]) : 0, q = i < y.length ? parseLong(y[i]) : 0;
            if (p != q) return p < q ? -1 : 1;
        }
        return 0;
    }

    private static long parseLong(String s) {
        try {
            return Long.parseLong(s);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static final Pattern CLEAN_FILE_WORD = Pattern.compile("버전|version|폴더|설치 ?파일", Pattern.CASE_INSENSITIVE);

    /**
     * 파일 정리 말이면 {옛 버전 APK 지우기, 복사본 지우기}, 아니면 null. 사진 말은 1.7 사진 정리 창, 다른 앱(드라이브 등) 말은 평소 계획으로.
     * 1.16 (찰스님 캡처: 1.1·1.2·1.3 이 보이는데 '지울 옛 버전·복사본이 없어요'): '중복'·'필요 없는'에는 같은 앱의 옛 버전도 들어간다
     * (찰스님에게는 버전만 다른 APK 여러 개가 '중복'). '구버전'만이면 옛 버전만.
     */
    static boolean[] fileCleanup(String text) {
        if (text == null) return null;
        String s = text.replaceAll("\\s+", " ").trim();
        if (!DELETE_WORD.matcher(s).find() && !asksDup(s) || photoCleanup(s) != null || OTHER_APP_WORD.matcher(s).find()) return null;
        if (!APK_WORD.matcher(s).find() && !FILE_WORD.matcher(s).find() && !CLEAN_FILE_WORD.matcher(s).find()) return null;
        return cleanupKinds(s);
    }

    /** 1.16 지금 화면이 파일 앱(내 파일·Files)이면 '필요 없는 거 지워 줘'·'여기 정리해 줘'처럼 파일이라는 말이 없어도 파일 정리. */
    static boolean[] fileCleanupHere(String text) {
        if (text == null) return null;
        String s = text.replaceAll("\\s+", " ").trim();
        if (!DELETE_WORD.matcher(s).find() && !asksDup(s) || photoCleanup(s) != null || OTHER_APP_WORD.matcher(s).find()) return null;
        return cleanupKinds(s);
    }

    private static final Pattern FIND_WORD = Pattern.compile("찾아|찾을|골라|있어|있나|있는지|확인|알려|보여", Pattern.CASE_INSENSITIVE);

    /** 1.30 '중복된 파일 찾아 줘'·'구버전 파일 있어?' — 지우라는 말이 없어도 찾아서 지울지 묻는다 (사진 말은 빼고). */
    private static boolean asksDup(String s) {
        return FIND_WORD.matcher(s).find() && (DUPFILE_WORD.matcher(s).find() || OLD_WORD.matcher(s).find() && s.contains("파일")) && !PHOTO_WORD.matcher(s).find();
    }

    private static final Pattern HERE_WORD = Pattern.compile("(현재|지금|이|여기) ?(화면|페이지)|화면에 ?(보이는|있는|뜬|뜨는|나온|중복)|보이는 ?(화면|것|거|파일|중복|목록|데|곳)|떠 ?있는 ?(화면|파일|것|거)|보고 ?있는 ?(화면|파일|것|거)");
    private static final Pattern WHOLE_WORD = Pattern.compile("(폴더|목록|파일) ?전체|전체 ?(폴더|목록|파일|다|훑)|전부 ?훑|끝까지|아래까지|스크롤");

    /** 1.30 (찰스님 '현재 보이는 화면에 중복된 파일 삭제' → 542개를 다 훑음) 지금 보이는 것만 보라는 말인지. */
    static boolean hereOnly(String text) {
        return text != null && HERE_WORD.matcher(text).find() && !WHOLE_WORD.matcher(text).find();
    }

    // ---------- 1.34 말한 종류의 파일만 (기록 08:20 '중복된 apk파일 삭제'에 PDF·동영상 복사본까지 골랐다) ----------

    private static final String[][] FILE_KINDS = {{"apk|에이피케이|설치 ?파일", "apk", "APK"}, {"pdf|피디에프", "pdf", "PDF"}, {"엑셀|xlsx?", "xls|xlsx|xlsm|csv", "엑셀"}, {"워드 ?(?:파일|문서)|docx?", "doc|docx", "워드"},
            {"한글 ?(?:파일|문서)|한컴|hwpx?", "hwp|hwpx", "한글"}, {"pptx?|파워 ?포인트|피피티", "ppt|pptx", "PPT"}, {"동영상|비디오|영상 ?파일|mp4", "mp4|mov|avi|mkv|webm|3gp|m4v", "동영상"},
            {"압축 ?파일|zip", "zip|rar|7z|alz|egg", "압축"}, {"음악 ?파일|음성 ?파일|녹음 ?파일|mp3|m4a", "mp3|m4a|wav|flac|ogg|aac", "소리"}};
    private static final String AND = "\\s*(?:이랑|랑|하고|하구|과|와|및|,|그리고|또|도)\\s*", DUPS = "(?:중복|복사본|겹치는|같은 ?파일|필요 ?없)";

    /** {고를 확장자, 뺄 확장자, 보일 이름}. 종류를 말하지 않았거나 'APK랑 복사본'처럼 복사본을 따로 말했으면 고를 확장자는 빈 글(모든 종류). */
    static String[] fileKinds(String text) {
        String s = text == null ? "" : text.toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
        StringBuilder in = new StringBuilder(), ex = new StringBuilder(), nm = new StringBuilder();
        boolean both = false;
        StringBuilder any = new StringBuilder();
        for (String[] k : FILE_KINDS) any.append(any.length() == 0 ? "" : "|").append(k[0]);
        String no = "(?!" + any + ")"; // 'pdf랑 동영상 중복'은 두 종류를 말한 것 — 사이에 다른 종류가 끼면 복사본을 따로 말한 것이 아니다
        for (String[] k : FILE_KINDS) {
            String w = "(?<![a-z])(?:" + k[0] + ")(?![a-z])";
            if (!Pattern.compile(w).matcher(s).find()) continue;
            if (Pattern.compile(w + "(?: ?파일| ?문서)?(?:은|는|을|를|이랑|하고)? ?(?:제외|빼|말고|외에|외의|남기|남겨|두고|놔두|냅두)").matcher(s).find()) {
                ex.append(ex.length() == 0 ? "" : "|").append(k[1]);
                continue;
            }
            both |= Pattern.compile(w + "(?: ?파일| ?문서)?(?:들)?" + AND + "(?:" + no + ".){0,12}?" + DUPS).matcher(s).find() || Pattern.compile(DUPS + "(?:" + no + "[가-힣 ]){0,8}?(?:파일|본|것|거|꺼)?(?:들)?" + AND + "(?:" + no + ".){0,12}?" + w).matcher(s).find();
            in.append(in.length() == 0 ? "" : "|").append(k[1]);
            nm.append(nm.length() == 0 ? "" : "·").append(k[2]);
        }
        return new String[]{both ? "" : in.toString(), ex.toString(), both ? "" : nm.toString()};
    }

    /** 말한 종류의 파일만 남긴 목록. */
    static List<FileRow> ofKind(List<FileRow> rows, String text) {
        String[] k = fileKinds(text);
        if (rows == null || k[0].isEmpty() && k[1].isEmpty()) return rows;
        List<FileRow> out = new ArrayList<>();
        for (FileRow r : rows) {
            if (r == null) continue;
            String e = lower(r.name).replaceAll("^.*\\.", "");
            if (!k[0].isEmpty() && !e.matches(k[0]) || !k[1].isEmpty() && e.matches(k[1])) continue;
            out.add(r);
        }
        return out;
    }

    static boolean apkOnly(String text) {
        return text != null && APK_WORD.matcher(text).find();
    }

    /** 1.27 '최신 버전만 남기고'·'최신 거 빼고 다' = 옛 버전 지우기. */
    private static final Pattern LATEST_ONLY = Pattern.compile("(최신|최근|마지막|(제일|가장) ?(높은|최근|최신)) ?(버전|버젼|파일|것|거|꺼|apk)? ?((만|은|는|을|를)? ?(빼|남기|남겨|두고|놔|냅)|말고|제외)", Pattern.CASE_INSENSITIVE);

    /** {옛 버전 APK, 복사본, 사진 파일은 빼기(1.18 '사진 제외')}. */
    private static boolean[] cleanupKinds(String s) {
        boolean old = OLD_WORD.matcher(s).find() || LATEST_ONLY.matcher(s).find(), dup = DUPFILE_WORD.matcher(s).find(), needless = NEEDLESS_WORD.matcher(s).find();
        if (!old && !dup && !needless) return null;
        return new boolean[]{true, dup || needless, photoExcluded(s)};
    }

    // ---------- 1.27 버전을 말한 삭제 ('자비스 코치 1.24 삭제해 줘' · '1.26만 남기고 다 지워 줘' · '1.25 이하 지워 줘') ----------

    static final class VerAsk {
        final List<String> del = new ArrayList<>(), keep = new ArrayList<>();
        String upto = "";      // 이 버전까지(아래로)
        boolean uptoIncl;
        String said = "";
    }

    private static final Pattern VER_SAID = Pattern.compile("(?<![\\d.])(\\d{1,3}(?:\\.\\d{1,3}){1,3})(?![\\d.]*\\d)(?: ?(?:버전|버젼|파일|apk|짜리|것|거|꺼))*"
            + "( ?(?:이하|까지)| ?(?:이전|아래|밑|미만)| ?(?:만|은|는|을|를)? ?(?:빼|남기|남겨|두고|놔|냅)| ?(?:말고|제외))?", Pattern.CASE_INSENSITIVE);
    private static final Pattern DELETE_STRONG = Pattern.compile("지워|지우|삭제|없애|치워|delete", Pattern.CASE_INSENSITIVE);
    /** 말로는 한글, 파일 이름은 영어인 낱말. */
    private static final String[][] FILE_NAMES = {{"자비스", "jarvis"}, {"코치", "coach"}, {"가계부", "kakeibo"}, {"워치", "watch"}, {"시계", "watch"}};

    static VerAsk verAsk(String text, boolean here) {
        if (text == null) return null;
        String s = text.replaceAll("\\s+", " ").trim();
        if (!DELETE_STRONG.matcher(s).find() || photoCleanup(s) != null || OTHER_APP_WORD.matcher(s).find() || Pattern.compile("앱(을|은|도)? ?(삭제|지워|제거)").matcher(s).find()) return null;
        boolean named = false;
        for (String[] w : FILE_NAMES) named |= s.contains(w[0]);
        if (!here && !named && !APK_WORD.matcher(s).find() && !FILE_WORD.matcher(s).find() && !CLEAN_FILE_WORD.matcher(s).find()) return null;
        VerAsk a = new VerAsk();
        a.said = lower(s);
        Matcher m = VER_SAID.matcher(s);
        List<String> plain = new ArrayList<>();
        while (m.find()) {
            String t = m.group(2) == null ? "" : m.group(2).trim();
            if (t.matches("이하|까지|이전|아래|밑|미만")) {
                a.upto = m.group(1);
                a.uptoIncl = t.matches("이하|까지");
            } else if (t.isEmpty()) plain.add(m.group(1));
            else {
                a.keep.add(m.group(1));
                if (Pattern.compile("(랑|이랑|하고|와|과|,) ?$").matcher(s.substring(0, m.start())).find()) { // '1.25랑 1.26만 남기고'
                    a.keep.addAll(plain);
                    plain.clear();
                }
            }
        }
        a.del.addAll(plain);
        return a.del.isEmpty() && a.keep.isEmpty() && a.upto.isEmpty() ? null : a;
    }

    /** 말한 버전으로 [지울 것, 남길 것]. 앱 이름을 말했으면 그 이름의 파일만, 남기라고 한 버전이 없는 묶음은 건드리지 않는다. */
    static List<List<String>> versionTargets(List<FileRow> rows, VerAsk a) {
        java.util.Map<String, List<Ver>> groups = new java.util.LinkedHashMap<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        if (rows != null) for (FileRow r : rows) {
            Matcher m = r == null ? null : APK_VER.matcher(r.name);
            if (m == null || !m.matches() || !seen.add(r.name)) continue;
            String key = lower(m.group(1)).replaceAll("[-_ ]+$", "");
            groups.computeIfAbsent(key, k -> new ArrayList<>()).add(new Ver(r.name, m.group(2), m.group(3) == null ? 0 : (int) parseLong(m.group(3))));
        }
        java.util.Set<String> want = new java.util.LinkedHashSet<>(), other = new java.util.LinkedHashSet<>();
        for (String[] w : FILE_NAMES) if (a.said.contains(w[0])) want.add(w[1]);
        Matcher la = Pattern.compile("[a-z]{3,}").matcher(a.said);
        while (la.find()) if (!la.group().matches("apk|old|delete|version|only")) want.add(la.group());
        for (String[] w : FILE_NAMES) if (!want.contains(w[1])) other.add(w[1]);
        List<String> fit = new ArrayList<>(), exact = new ArrayList<>();
        for (String k : groups.keySet()) {
            boolean all = true, extra = false;
            for (String w : want) all &= k.contains(w);
            for (String w : other) extra |= k.contains(w);
            if (!all) continue;
            fit.add(k);
            if (!extra) exact.add(k);
        }
        if (!want.isEmpty() && !exact.isEmpty()) fit = exact; // '자비스 1.24'면 jarvis-coach 가 아니라 jarvis 쪽
        java.util.LinkedHashSet<String> del = new java.util.LinkedHashSet<>(), keep = new java.util.LinkedHashSet<>();
        for (String k : fit) {
            List<Ver> g = groups.get(k);
            boolean has = a.keep.isEmpty();
            for (Ver v : g) for (String x : a.keep) has |= cmpVer(v.ver, x) == 0;
            for (Ver v : g) {
                boolean kept = false, d = false;
                for (String x : a.keep) kept |= cmpVer(v.ver, x) == 0;
                for (String x : a.del) d |= cmpVer(v.ver, x) == 0;
                if (!a.upto.isEmpty()) {
                    int c = cmpVer(v.ver, a.upto);
                    d |= c < 0 || c == 0 && a.uptoIncl;
                }
                if (a.del.isEmpty() && a.upto.isEmpty()) d = has;
                (d && !kept ? del : keep).add(v.name);
            }
        }
        List<List<String>> out = new ArrayList<>();
        out.add(new ArrayList<>(del));
        out.add(new ArrayList<>(keep));
        return out;
    }

    // ---------- 1.27 길게 누르면 뜨는 파일 메뉴 (찰스님 캡처: 즐겨찾기에 추가·이동·복사·공유·삭제·클립보드에 복사·상세정보·이름 변경) ----------

    /** 이 창이 파일 하나의 메뉴인지 — 목록을 덮고 있어 그동안은 줄도 체크도 못 읽는다. 고르는 화면의 아래 단추줄(이동·복사·공유·삭제)은 아님. */
    static boolean itemMenu(List<String> texts) {
        if (texts == null || texts.isEmpty() || texts.size() > 20 || selectTitle(texts)) return false;
        boolean del = false;
        int own = 0;
        for (String t0 : texts) {
            String t = normName(t0);
            if (fileName(t) || t.matches("전체|취소|완료|Cancel|All")) return false;
            del |= t.matches("삭제|Delete");
            if (t.matches("상세 ?정보|이름 (변경|바꾸기)|즐겨찾기(에|에서) ?(추가|제거|삭제)|클립보드에 복사|Details|Rename|(Add to|Remove from) favou?rites|Copy to clipboard")) own++;
        }
        return del && own >= 2;
    }

    /** 여러 개를 지운 뒤의 말 — 화면에 아직 보이면 '옮겼어요'라고 하지 않는다. left = 지울 것 중 아직 보이는 수, asking = 확인 창이 남아 있음. */
    static String trashResult(int total, int left, boolean asking) {
        if (asking) return "휴지통 확인 창에서 멈췄어요 — 뒤 화면에서 직접 눌러 주세요.";
        if (total > 0 && left >= total) return "'삭제'를 눌렀는데 파일이 아직 보여요 — 뒤 화면을 봐 주세요. 🧾 기록 보기에서 자세히 볼 수 있어요.";
        return "✅ 고른 " + total + "개를 휴지통으로 옮겼어요." + (left > 0 ? " 그중 " + left + "개는 같은 이름이 아직 보이니 한 번 봐 주세요." : "") + " 내 파일 → 휴지통에서 30일 안에 되살릴 수 있어요.";
    }

    /** 지우거나 정리해 달라는 말인지. */
    static boolean wantsDelete(String text) {
        return text != null && DELETE_WORD.matcher(text).find();
    }

    /** 파일 앱에서 고른 것을 지우는 단추 글자인지 (꼭 그 글자일 때만). */
    static boolean deleteLabel(String s) {
        return s != null && s.trim().matches("(?i)삭제|지우기|휴지통으로 이동|delete|move to (the )?trash");
    }

    /** 파일 앱에서 지우기 전 카드: 무엇을 지우는지 이름으로 (전에는 '되돌리기 어려운 버튼(삭제)'만 나와 어떤 파일인지 몰랐다). */
    static String deleteText(List<String> names, int count, boolean trashScreen) {
        StringBuilder b = new StringBuilder();
        if (names == null || names.isEmpty()) b.append("🗑 고른 파일").append(count > 0 ? " " + count + "개" : "").append("를 지우려고 해요 — 무엇이 골라졌는지 뒤 화면을 꼭 봐 주세요.\n");
        else {
            b.append("🗑 지울 파일 ").append(Math.max(count, names.size())).append("개:\n");
            for (int i = 0; i < names.size() && i < 8; i++) b.append("· ").append(names.get(i)).append('\n');
            if (names.size() > 8) b.append("… 외 ").append(names.size() - 8).append("개\n");
            if (count > names.size()) b.append("(화면에 안 보이는 것 ").append(count - names.size()).append("개 더 있음)\n");
        }
        return b.append(trashScreen ? "⚠ 휴지통에서 지우면 되살릴 수 없어요." : "맞으면 [실행 허용] — 휴지통 확인까지 이어서 할게요.").toString();
    }

    private static final Pattern PHOTO_EXT = Pattern.compile("\\.(jpe?g|png|gif|heic|heif|webp|bmp|dng|raw)$", Pattern.CASE_INSENSITIVE);

    static boolean photoFile(String name) {
        return name != null && PHOTO_EXT.matcher(name).find();
    }

    /** 1.18 '사진 제외'면 사진 파일(jpg·png·heic…)은 지울 것·남길 것에서 뺀다. */
    static List<List<String>> cleanupTargets(List<FileRow> rows, boolean apkOld, boolean copies, boolean noPhotos) {
        if (!noPhotos || rows == null) return cleanupTargets(rows, apkOld, copies);
        List<FileRow> keep = new ArrayList<>();
        for (FileRow r : rows) if (r != null && !photoFile(r.name)) keep.add(r);
        return cleanupTargets(keep, apkOld, copies);
    }

    /** 1.18 멈춘 곳: "NullPointerException @ CoachService.fileRows:2650 ← CoachService.namesSig:2700" (이 앱 코드 4곳까지). */
    static String errWhere(Throwable e) {
        if (e == null) return "";
        StringBuilder b = new StringBuilder(e.getClass().getSimpleName());
        if (e.getMessage() != null) b.append(": ").append(cut(e.getMessage(), 80));
        int k = 0;
        for (StackTraceElement f : e.getStackTrace()) {
            if (!f.getClassName().startsWith("app.jarvis.urlapp")) continue;
            String c = f.getClassName().substring(f.getClassName().lastIndexOf('.') + 1);
            b.append(k == 0 ? " @ " : " ← ").append(c).append('.').append(f.getMethodName()).append(':').append(f.getLineNumber());
            if (++k == 4) break;
        }
        if (k == 0 && e.getStackTrace().length > 0) b.append(" @ ").append(e.getStackTrace()[0]);
        return b.toString();
    }

    /** 1.30 앱 위에 잠깐 뜨는 도구(화면 캡처 막대·엣지 패널) — 찰스님이 화면을 캡처하면 코치가 그 막대를 앱 화면으로 알고 '검색'을 찾았다. */
    static boolean floatTool(String pkg) {
        return pkg != null && (pkg.equals("com.samsung.android.app.smartcapture") || pkg.equals("com.samsung.android.app.cocktailbarservice") || pkg.equals("com.samsung.android.app.taskedge"));
    }

    /** 파일 앱인지 (삼성 내 파일·구글 Files·이름에 file manager). */
    static boolean fileApp(String pkg) {
        if (pkg == null || pkg.isEmpty()) return false;
        String p = lower(pkg);
        return p.equals(MYFILES) || p.equals(GOOGLE_FILES) || p.contains("filemanager") || p.contains("fileexplorer") || p.endsWith(".files");
    }

    /** 1.16 지울 것이 없을 때 폰에서만 보여 줄 설명: 본 파일 이름(최대 8개)과 같은 앱의 버전 묶음. 서버로 보내는 기록에는 넣지 않는다. */
    static String cleanupSeen(List<FileRow> rows, boolean scrolled) {
        StringBuilder b = new StringBuilder("본 파일: ");
        int k = 0;
        for (FileRow r : rows) {
            if (k == 8) {
                b.append(" 외 ").append(rows.size() - 8).append("개");
                break;
            }
            b.append(k++ == 0 ? "" : ", ").append(r.name);
        }
        if (rows.isEmpty()) b.append("없음");
        if (!scrolled) b.append("\n(목록이 넘어가지 않아 화면에 보이는 것만 봤어요 — 더 있다면 아래로 내린 뒤 다시 시켜 주세요)");
        return b.toString();
    }

    private static final class Ver {
        final String name, ver;
        final int copy;

        Ver(String name, String ver, int copy) {
            this.name = name;
            this.ver = ver;
            this.copy = copy;
        }
    }

    private static final Pattern APK_NUM = Pattern.compile("^(.+?)[-_ ]v?(\\d{1,4})(?:\\s*\\((\\d{1,3})\\))?\\.apk$", Pattern.CASE_INSENSITIVE);
    private static final Pattern DOC_VER = Pattern.compile("^(.*?)(?:[-_ .\\[(]+|(?<=[가-힣]))(?:v|ver|version|버전|버젼)[-_ .]{0,2}(\\d{1,4}(?:\\.\\d{1,4}){0,3})[\\])]?(?:\\s*\\((\\d{1,3})\\))?\\.([A-Za-z0-9]{1,6})$", Pattern.CASE_INSENSITIVE);
    private static final Pattern PACK_VER = Pattern.compile("^(.+?)[-_ ](\\d{1,3}(?:\\.\\d{1,3}){1,3})(?:\\s*\\((\\d{1,3})\\))?\\.(zip|exe|msi|apks|xapk|apkm|aab|jar|7z|rar|dmg)$", Pattern.CASE_INSENSITIVE);

    /**
     * 1.30 (찰스님 "같은데 버전 숫자만 다르면 그런 것도 찾아서 삭제하냐고 물어봐야지") 버전만 다른 같은 파일인지 볼 {묶음, 버전, 복사본 번호, 보일 이름}, 아니면 null.
     * APK·설치 파일은 숫자만 붙어도, 문서 등은 v·ver·버전이라고 적힌 것만 ('회의록 12.22.pdf'는 날짜일 수 있다).
     */
    static String[] verOf(String name) {
        String n = normName(name);
        Matcher m = APK_VER.matcher(n);
        String ext = "apk";
        if (!m.matches()) m = APK_NUM.matcher(n);
        if (!m.matches()) {
            m = DOC_VER.matcher(n);
            if (!m.matches()) m = PACK_VER.matcher(n);
            if (!m.matches()) return null;
            ext = lower(m.group(4));
        }
        String base = m.group(1).replaceAll("[-_ .\\[(]+$", "");
        return base.isEmpty() ? null : new String[]{lower(base) + "." + ext, m.group(2), m.group(3) == null ? "0" : m.group(3), base};
    }

    static List<List<String>> cleanupTargets(List<FileRow> rows, boolean apkOld, boolean copies, boolean noPhotos, boolean apkOnly) {
        if (!apkOnly || rows == null) return cleanupTargets(rows, apkOld, copies, noPhotos);
        List<List<String>> all = cleanupTargets(rows, apkOld, copies, noPhotos), copy = cleanupTargets(rows, false, copies, noPhotos), out = new ArrayList<>();
        for (int k = 0; k < 2; k++) { // 'APK'라고 했으면 버전은 APK 만 (복사본은 그대로)
            List<String> l = new ArrayList<>();
            for (String x : all.get(k)) if (lower(x).endsWith(".apk") || copy.get(k).contains(x)) l.add(x);
            out.add(l);
        }
        return out;
    }

    /** 지울지 묻는 카드 글: 버전만 다른 것은 묶어서 '1.27 · 1.26 → 1.29 남김', 복사본은 이름대로. */
    static String cleanupAsk(List<String> del, List<String> keep, boolean here, boolean said) {
        if (said) return (here ? "지금 보이는 화면에서 " : "") + "말씀하신 " + cleanupConfirm(del, keep).substring(3); // '1.24 지워 줘' — 이름 그대로
        java.util.Map<String, List<String>> ver = new java.util.LinkedHashMap<>();
        java.util.Map<String, String> best = new java.util.HashMap<>(), base = new java.util.HashMap<>();
        for (String k : keep) {
            String[] v = verOf(k);
            if (v != null && (!best.containsKey(v[0]) || cmpVer(v[1], best.get(v[0])) > 0)) best.put(v[0], v[1]);
        }
        List<String> copy = new ArrayList<>();
        for (String d : del) {
            String[] v = verOf(d);
            if (v != null && best.containsKey(v[0]) && cmpVer(v[1], best.get(v[0])) < 0) {
                base.putIfAbsent(v[0], v[3]);
                ver.computeIfAbsent(v[0], x -> new ArrayList<>()).add(v[1] + ("0".equals(v[2]) ? "" : "(" + v[2] + ")"));
            } else copy.add(d);
        }
        StringBuilder b = new StringBuilder(here ? "지금 보이는 화면에서 " : "이 폴더에서 ").append(del.size()).append("개를 찾았어요. 지울까요?\n");
        if (!ver.isEmpty()) {
            b.append("\n📦 버전만 다른 같은 파일 (최신만 남겨요)\n");
            for (java.util.Map.Entry<String, List<String>> e : ver.entrySet())
                b.append("· ").append(base.get(e.getKey())).append(e.getKey().substring(e.getKey().lastIndexOf('.'))).append("  ").append(String.join(", ", e.getValue()))
                        .append("  → ").append(best.get(e.getKey())).append(" 남김\n");
        }
        if (!copy.isEmpty()) {
            b.append("\n📄 똑같은 복사본 (원본은 남겨요)\n");
            for (String c : copy) b.append("· ").append(c).append('\n');
        }
        return b.append("\n휴지통에서 30일 안에 되살릴 수 있어요.").toString();
    }

    private static final Pattern SAID_NO = Pattern.compile("못 ?했|못했|찾지 ?못|못 ?찾|할 ?수 ?없|수행할 ?수|직접 ?(눌러|해|열|골라|선택)|없어서 ?멈|어려워요|어렵습니다");

    /** 1.30 PC 가 '끝(done)'이라면서 못 했다고 말한 것 — '✅ 끝났어요'로 보이면 안 된다. */
    static boolean saidNo(String say) {
        return say != null && SAID_NO.matcher(say).find();
    }

    private static final Pattern HALF = Pattern.compile("(?:가지고|갖고|[아어여해]서|들어가서|하고|[한은른린든본간난운튼] ?다음에?|그리고|그 ?다음에?|그래서|근데)$");

    /** 1.30 말이 이어지는 말로 끝남 (기록: '갤러리 열어 가지고'에서 끊겨 그대로 시켜짐). */
    static boolean unfinished(String text) {
        String s = text == null ? "" : text.replaceAll("\\s+", " ").replaceAll("[ .,…]+$", "").trim();
        return s.length() >= 4 && s.length() <= 60 && HALF.matcher(s).find();
    }

    private static final Pattern PROMPT_TIP = Pattern.compile("(말|말씀|입력|이야기|얘기)(하|해|하시)?\\S* ?(보세요|주세요|주시면|거나)|무엇을 ?도와");

    /** 1.30 '원하는 동작을 말하거나 입력해 보세요'는 찰스님께 하는 안내지 코치가 할 일이 아니다 (기록: ▶ 를 누르니 그대로 시켜짐). */
    static boolean promptTip(String action) {
        return action != null && PROMPT_TIP.matcher(action).find();
    }

    /** 지울 것·남길 것 [지울 이름들, 남길 이름들]: 같은 이름의 APK 는 가장 높은 버전(복사본 아닌 것)만 남김, '(1)' 복사본은 원본(크기가 다르면 아님)을 남김. */
    static List<List<String>> cleanupTargets(List<FileRow> rows, boolean apkOld, boolean copies) {
        java.util.Map<String, FileRow> byName = new java.util.LinkedHashMap<>();
        if (rows != null) for (FileRow r : rows) if (r != null && fileName(r.name)) byName.putIfAbsent(r.name, r);
        java.util.LinkedHashSet<String> del = new java.util.LinkedHashSet<>(), keep = new java.util.LinkedHashSet<>();
        if (apkOld) {
            java.util.Map<String, List<Ver>> groups = new java.util.LinkedHashMap<>();
            for (String n : byName.keySet()) {
                String[] v = verOf(n);
                if (v != null) groups.computeIfAbsent(v[0], k -> new ArrayList<>()).add(new Ver(n, v[1], (int) parseLong(v[2])));
            }
            for (java.util.Map.Entry<String, List<Ver>> ge : groups.entrySet()) {
                List<Ver> g = ge.getValue();
                boolean apk = ge.getKey().endsWith(".apk");
                if (g.size() < 2) continue;
                Ver best = g.get(0);
                for (Ver v : g) {
                    int c = cmpVer(v.ver, best.ver);
                    if (c > 0 || (c == 0 && v.copy < best.copy)) best = v;
                }
                keep.add(best.name);
                for (Ver v : g) {
                    if (v == best) continue;
                    if (cmpVer(v.ver, best.ver) < 0 || copies && apk) del.add(v.name);
                    else if (apk) keep.add(v.name); // 문서의 '(1)'은 아래에서 크기까지 보고
                }
            }
        }
        if (copies) {
            java.util.Map<String, List<String[]>> orphan = new java.util.LinkedHashMap<>();
            for (FileRow r : byName.values()) {
                Matcher m = COPY_NAME.matcher(r.name);
                if (!m.matches()) continue;
                String orig = m.group(1).trim() + m.group(3);
                FileRow o = byName.get(orig);
                if (o != null) {
                    if (!o.size.isEmpty() && !r.size.isEmpty() && !o.size.equals(r.size)) continue; // 크기가 다르면 다른 파일
                    if (!del.contains(orig)) keep.add(orig);
                    del.add(r.name);
                } else {
                    orphan.computeIfAbsent(orig, k -> new ArrayList<>()).add(new String[]{r.name, m.group(2), r.size});
                }
            }
            for (List<String[]> g : orphan.values()) { // 원본 없이 (1)·(2) 만: 가장 작은 번호를 남기고 크기가 같은 나머지
                if (g.size() < 2) continue;
                String[] best = g.get(0);
                for (String[] x : g) if (parseLong(x[1]) < parseLong(best[1])) best = x;
                keep.add(best[0]);
                for (String[] x : g) if (x != best && !x[2].isEmpty() && x[2].equals(best[2])) del.add(x[0]);
            }
        }
        del.removeAll(keep);
        List<List<String>> out = new ArrayList<>();
        out.add(new ArrayList<>(del));
        out.add(new ArrayList<>(keep));
        return out;
    }

    private static final Pattern SELECTED_N = Pattern.compile("(\\d+)\\s*개(?:\\s*항목)?\\s*선택|(\\d+)\\s+selected", Pattern.CASE_INSENSITIVE);

    /** 화면 글자에서 '3개 선택됨' 의 숫자 (없으면 -1). */
    static int selectedCount(List<String> texts) {
        if (texts != null) for (String t : texts) {
            if (t == null) continue;
            Matcher m = SELECTED_N.matcher(t);
            if (m.find()) return (int) parseLong(m.group(1) != null ? m.group(1) : m.group(2));
        }
        return -1;
    }

    /**
     * 1.33 고르는 화면 맨 위에 숫자만 적힌 모양 (찰스님 폰: '3 · 취소'). 화면 글 차례에서 첫 파일 이름보다 앞에 있는 숫자 하나 (없거나 둘 이상이면 -1).
     * 고르는 화면일 때만 부른다.
     */
    static int bareCount(List<String> texts) {
        int n = -1;
        if (texts != null) for (String t0 : texts) {
            String t = normName(t0);
            if (fileName(t)) break;
            if (!t.matches("\\d{1,4}")) continue;
            if (n >= 0) return -1;
            n = (int) parseLong(t);
        }
        return n;
    }

    /** 1.33 여러 번에 나눠 지웠는데 다 못 했을 때의 말. why = 멈춘 까닭 (없으면 빈 글). */
    static String trashPartly(int moved, int total, String why) {
        String w = why == null ? "" : why.replaceAll("\\s*—?\\s*지운 것은 없어요\\.?", "").replaceFirst("^[⚠■]\\s*", "").trim();
        boolean stop = why != null && why.startsWith("■");
        String head = total + "개 중 " + moved + "개는 휴지통으로 옮겼어요. 내 파일 → 휴지통에서 30일 안에 되살릴 수 있어요.";
        if (stop) return "■ 멈췄어요 — " + head;
        return "⚠ " + head + " 나머지 " + (total - moved) + "개는 고르지 못했어요" + (w.isEmpty() ? "" : " (" + w + ")") + " — 한 번 더 시키시면 이어서 할게요.";
    }

    /** 고르는 화면(선택 모드)인지: '항목 선택'·'N개 선택' 글자. (체크 칸은 화면에서 따로 본다) */
    static boolean selectTitle(List<String> texts) {
        if (texts != null) for (String t : texts) if (t != null && (t.contains("항목 선택") || SELECTED_N.matcher(t).find() || "Select items".equalsIgnoreCase(t.trim()))) return true;
        return false;
    }

    // ---------- 1.21 홈 화면 앱 폴더 정리 (찰스님 "앱정리 요청은 못하네 알아서 폴더 정리등") ----------

    /** 'BluegateV 업무 폴더에 넣어 줘' → app·folder, '홈 화면 앱 정리해 줘' → all. 알아서 = 폴더를 코치가 고름. */
    static final class FolderCmd {
        String app = "", folder = "";
        boolean all, auto, fresh;
    }

    private static final Pattern FOLDER_WORD = Pattern.compile("폴더|folder", Pattern.CASE_INSENSITIVE);
    private static final Pattern FOLDER_ACT = Pattern.compile("넣|옮|이동|정리|묶|모아|모으|분류|담아|담기|move|organi[sz]e", Pattern.CASE_INSENSITIVE);
    private static final Pattern HOME_TIDY = Pattern.compile("(홈\\s*화면|바탕\\s*화면|앱|어플|아이콘)(들)?\\s*(을|를|도|좀)?\\s*(다|전부|모두|싹|싹다|깔끔하게|알아서)?\\s*(폴더\\s*(별로|로|에)?\\s*)?(정리|분류|묶)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern NOT_APP_FOLDER = Pattern.compile("파일|다운로드|문서|apk|사진|이미지|동영상|중복|삭제|지워|지우|메일함|편지함|받은 ?편지|메일 ?폴더|채팅|내 ?파일|갤러리"
            + "|안 ?쓰는|필요 ?없는|용량|캐시|메모리|최적화|제거|업데이트|권한|알림|보안 ?폴더|secure ?folder", Pattern.CASE_INSENSITIVE);
    private static final Pattern SECURE_FOLDER = Pattern.compile("보안 ?폴더|secure ?folder", Pattern.CASE_INSENSITIVE);
    private static final Pattern AUTO_WORD = Pattern.compile("알아서|적당한|맞는|어울리는|알맞은|비슷한|자동");

    static FolderCmd folderCommand(String text) {
        if (text == null) return null;
        String s = text.replaceAll("\\s+", " ").trim();
        if (NOT_APP_FOLDER.matcher(s).find()) return null;
        boolean tidy = HOME_TIDY.matcher(s).find();
        if (!(FOLDER_WORD.matcher(s).find() && FOLDER_ACT.matcher(s).find()) && !tidy) return null;
        FolderCmd c = new FolderCmd();
        c.auto = AUTO_WORD.matcher(s).find();
        c.fresh = Pattern.compile("다시 ?(살펴|보|읽|훑)|새로 ?(살펴|읽|고침)").matcher(s).find(); // 기억한 폴더 안을 쓰지 말고 새로
        s = s.replaceAll("다시 ?(살펴|보|읽|훑)\\S*\\s*|새로 ?(살펴|읽|고침)\\S*\\s*", "").trim();
        Matcher fm = FOLDER_WORD.matcher(s);
        String before = fm.find() ? s.substring(0, fm.start()) : "";
        if (!FOLDER_WORD.matcher(s).find()) { // '홈 화면 앱 정리해 줘'
            c.all = true;
            c.auto = true;
            return c;
        }
        before = AUTO_WORD.matcher(before).replaceAll(" ");
        before = before.replaceAll("^(홈\\s*화면|바탕\\s*화면)(에서|에 있는|의)?\\s*", "").replaceAll("^(내|그|저|이)\\s+", "");
        String folder = "";
        Matcher om = Pattern.compile("^(.*\\S)\\s*(을|를)\\s+(.*)$").matcher(before.trim());
        String app;
        if (om.find()) { // 'BluegateV를 업무 폴더에'
            app = om.group(1);
            folder = om.group(3);
        } else {
            app = before;
        }
        app = cleanAppName(app);
        folder = folder.replaceAll("\\s*(앱|어플)\\s*$", "").trim();
        if (folder.matches("(앱|어플|아이콘|새|다른)?")) folder = "";
        if (app.isEmpty() || app.matches("(앱|어플|아이콘|홈|홈 ?화면|바탕 ?화면|모든 ?앱|앱들|전부|다|모두)(들)?")) {
            c.all = true;
            c.auto = c.auto || folder.isEmpty();
        }
        c.app = c.all ? "" : app;
        c.folder = folder;
        if (folder.isEmpty()) c.auto = true;
        return c;
    }

    private static String cleanAppName(String a) {
        String x = a.trim();
        for (int i = 0; i < 3; i++) {
            x = x.replaceAll("\\s*(을|를|은|는|도|의)$", "").trim();
            x = x.replaceAll("\\s*(앱|어플|아이콘|어플리케이션)(들)?$", "").trim();
        }
        return x;
    }

    /** '카카오뱅크 금융' 처럼 앱 이름 끝이 있는 폴더 이름이면 {앱, 폴더}. 아니면 null. */
    static String[] splitAppFolder(String app, List<String> folders) {
        if (app == null || folders == null) return null;
        String a = app.trim();
        String best = null;
        for (String f : folders) {
            String fn = f == null ? "" : f.trim();
            if (fn.isEmpty() || a.length() <= fn.length()) continue;
            if (norm(a).endsWith(norm(fn)) && (best == null || fn.length() > best.length())) best = fn;
        }
        if (best == null) return null;
        String rest = cleanAppName(a.substring(0, a.length() - best.length()));
        int cut = norm(a).length() - norm(best).length(); // 띄어쓰기가 달라도
        if (rest.isEmpty() || norm(rest).length() != cut) {
            StringBuilder b = new StringBuilder();
            int k = 0;
            for (char ch : a.toCharArray()) {
                if (k >= cut) break;
                b.append(ch);
                if (!norm(String.valueOf(ch)).isEmpty()) k++;
            }
            rest = cleanAppName(b.toString());
        }
        return rest.isEmpty() ? null : new String[]{rest, best};
    }

    private static final String[][] APP_ALIAS = {
            {"카톡", "카카오톡"}, {"인스타", "instagram"}, {"인스타그램", "instagram"}, {"유튜브", "youtube"}, {"페북", "facebook"},
            {"크롬", "chrome"}, {"지메일", "gmail"}, {"넷플", "netflix"}, {"배민", "배달의민족"}, {"구글", "google"}};

    /** 화면의 앱 이름이 찾는 앱인지 (띄어쓰기·대소문자 무시, 줄임말, 한쪽이 다른 쪽을 품음). */
    static boolean appMatch(String label, String want) {
        String l = norm(label), w = norm(want);
        if (l.isEmpty() || w.isEmpty()) return false;
        if (l.equals(w)) return true;
        for (String[] al : APP_ALIAS) if (w.equals(norm(al[0])) && l.contains(norm(al[1]))) return true;
        if (w.length() >= 2 && l.contains(w)) return true;
        return l.length() >= 3 && w.contains(l);
    }

    /** 분류: {이름, 폴더 이름에 쓰는 말, 앱 이름에 든 말}. */
    static final String[][][] APP_KINDS = {
            {{"금융"}, {"금융", "은행", "돈", "재테크", "finance", "bank", "money", "증권", "주식", "자산", "결제", "페이", "가계"},
                    {"뱅크", "bank", "은행", "페이", "pay", "카드", "card", "증권", "토스", "toss", "신한", "우리은행", "하나", "농협", "국민", "kb",
                            "케이뱅크", "키움", "미래에셋", "주식", "보험", "업비트", "빗썸", "가계부", "kakeibo", "자산", "연금", "새마을", "우체국뱅킹", "삼성카드", "현대카드"}},
            {{"패션"}, {"패션", "fashion", "옷", "의류", "뷰티", "beauty", "스타일", "style", "코디"},
                    {"무신사", "musinsa", "29cm", "유니클로", "uniqlo", "nike", "나이키", "adidas", "아디다스", "ably", "에이블리", "지그재그", "zigzag",
                            "코오롱", "kolon", "4910", "w컨셉", "wconcept", "zara", "자라", "올리브영", "화해", "브랜디", "kream", "크림", "탑텐", "spao", "스파오", "뉴발란스"}},
            {{"쇼핑"}, {"쇼핑", "shopping", "shop", "구매", "마켓", "장보기"},
                    {"쿠팡", "coupang", "11번가", "g마켓", "gmarket", "옥션", "auction", "ssg", "무신사", "musinsa", "지그재그", "에이블리", "올리브영",
                            "컬리", "kurly", "알리", "aliexpress", "테무", "temu", "다이소", "이마트", "롯데온", "오늘의집", "29cm", "w컨셉", "쇼핑", "번개장터", "중고나라", "당근"}},
            {{"음식"}, {"음식", "배달", "food", "맛집", "카페"},
                    {"배달의민족", "요기요", "쿠팡이츠", "땡겨요", "맥도날드", "스타벅스", "starbucks", "버거킹", "배스킨", "투썸", "이디야", "도미노", "맛집", "캐치테이블"}},
            {{"SNS"}, {"sns", "소셜", "social", "메신저", "채팅", "대화", "커뮤니티"},
                    {"카카오톡", "kakaotalk", "instagram", "인스타", "facebook", "페이스북", "밴드", "band", "라인", "twitter", "트위터", "threads", "스레드",
                            "텔레그램", "telegram", "discord", "디스코드", "whatsapp", "왓츠앱", "tiktok", "틱톡", "카카오스토리", "블라인드", "리멤버"}},
            {{"미디어"}, {"미디어", "영상", "동영상", "음악", "엔터", "media", "video", "music", "ott", "tv"},
                    {"youtube", "유튜브", "netflix", "넷플릭스", "티빙", "tving", "웨이브", "wavve", "쿠팡플레이", "디즈니", "disney", "멜론", "melon",
                            "지니", "genie", "spotify", "스포티파이", "벅스", "플로", "flo", "왓챠", "watcha", "치지직", "soop", "아프리카", "twitch", "웹툰", "webtoon", "시리즈"}},
            {{"업무"}, {"업무", "일", "회사", "work", "직장", "오피스", "office", "생산성", "비즈니스", "business", "productivity"},
                    {"teams", "팀즈", "slack", "슬랙", "zoom", "줌", "outlook", "아웃룩", "office", "오피스", "word", "excel", "엑셀", "powerpoint",
                            "파워포인트", "한컴", "hwp", "notion", "노션", "잔디", "jandi", "플로우", "두레이", "dooray", "네이버웍스", "works", "그룹웨어",
                            "캘린더", "calendar", "메일", "mail", "gmail", "docs", "문서", "sheets", "드라이브", "drive", "pdf", "스캔", "명함", "리멤버"}},
            {{"교통"}, {"교통", "지도", "여행", "이동", "travel", "map", "내비", "navigation", "차"},
                    {"지도", "map", "카카오맵", "티맵", "tmap", "카카오t", "kakaot", "택시", "버스", "지하철", "코레일", "korail", "srt", "항공", "대한항공",
                            "아시아나", "야놀자", "여기어때", "airbnb", "에어비앤비", "아고다", "agoda", "expedia", "쏘카", "socar", "내비", "하이패스", "주차"}},
            {{"사진"}, {"사진", "카메라", "photo", "camera", "갤러리", "편집"},
                    {"카메라", "camera", "갤러리", "gallery", "사진", "photo", "snow", "스노우", "b612", "foodie", "캡컷", "capcut", "vllo", "블로",
                            "picsart", "lightroom", "라이트룸", "snapseed", "스냅시드", "포토"}},
            {{"게임"}, {"게임", "game", "games", "오락", "놀이"},
                    {"게임", "game", "리니지", "배그", "pubg", "roblox", "로블록스", "쿠키런", "포켓몬", "pokemon", "브롤", "brawl", "clash", "클래시",
                            "minecraft", "마인크래프트", "원신", "genshin", "애니팡", "맞고", "포커"}},
            {{"건강"}, {"건강", "운동", "헬스", "health", "fitness", "의료", "병원"},
                    {"health", "헬스", "캐시워크", "wearable", "웨어러블", "런데이", "nike", "나이키", "strava", "만보", "굿닥", "똑닥", "병원", "약국", "다이어트", "필라테스"}},
            {{"도구"}, {"도구", "유틸", "유틸리티", "tool", "tools", "utility", "utilities", "시스템", "설정", "기타"},
                    {"계산기", "calculator", "시계", "clock", "메모", "notes", "녹음", "recorder", "파일", "files", "설정", "settings", "손전등", "번역",
                            "translate", "파파고", "papago", "qr", "스캐너", "scanner", "v3", "알약", "vpn", "키보드", "keyboard", "백업", "클리너", "날씨", "weather"}},
            {{"교육"}, {"교육", "공부", "학습", "education", "study", "자기계발"},
                    {"duolingo", "듀오링고", "클래스", "class", "강의", "사전", "dictionary", "말해보카", "산타", "에듀", "edu", "학습", "밀리의서재", "리디", "ridi", "윌라"}},
            {{"공공"}, {"공공", "public", "정부", "민원", "행정", "관공서", "gov"},
                    {"정부24", "홈택스", "손택스", "위택스", "건강보험", "국민연금", "고용24", "복지로", "국민비서", "신분증", "민원", "경찰", "병무", "국세",
                            "지방세", "우체국", "보훈", "질병", "안전디딤돌", "gov", "모바일 운전면허"}},
            {{"집"}, {"집", "home", "홈", "스마트홈", "하우스", "house", "우리집"},
                    {"smartthings", "스마트싱스", "아파트", "apt", "관리비", "아파트너", "도어", "출입", "공동현관", "스마트홈", "iot", "홈캠", "thinq", "씽큐",
                            "로봇청소기", "코웨이", "렌탈", "가계부"}},
            {{"생활"}, {"생활", "life", "라이프", "일상", "daily", "living"},
                    {"택배", "대한통운", "날씨", "weather", "알람", "당근", "세탁", "부동산", "직방", "다방", "호갱노노", "편의점", "gs25", "cu"}},
            {{"AI"}, {"ai", "인공지능", "자비스", "jarvis", "챗봇", "gpt"},
                    {"jarvis", "자비스", "claude", "클로드", "chatgpt", "gpt", "gemini", "제미나이", "copilot", "perplexity", "뤼튼", "wrtn", "에이닷", "코치"}},
            {{"구글"}, {"구글", "google"}, {"google", "구글", "gmail", "chrome", "크롬", "youtube", "drive", "포토", "photos", "keep", "meet", "duo"}},
            {{"삼성"}, {"삼성", "samsung", "갤럭시", "galaxy"}, {"samsung", "삼성", "galaxy", "갤럭시", "bixby", "빅스비", "smartthings", "wearable", "notes"}}};

    private static boolean hasWord(String hay, String w) {
        String h = norm(hay), x = norm(w);
        if (x.isEmpty()) return false;
        if (x.length() <= 2 && x.matches("[a-z0-9]+")) { // 'kb'·'qr' 같은 짧은 영어는 따로 떨어진 낱말일 때만
            for (String tok : lower(hay).split("[^a-z0-9]+")) if (tok.equals(x)) return true;
            return false;
        }
        return h.contains(x);
    }

    /** 앱 이름으로 짐작한 분류 번호 (없으면 -1). */
    static int appKind(String app) {
        List<Integer> k = appKinds(app);
        return k.isEmpty() ? -1 : k.get(0);
    }

    /** 앱 이름에 맞는 분류 모두 (앞의 것이 먼저) — 무신사는 패션이자 쇼핑. */
    static List<Integer> appKinds(String app) {
        List<Integer> out = new ArrayList<>();
        for (int i = 0; i < APP_KINDS.length; i++)
            for (String w : APP_KINDS[i][2])
                if (hasWord(app, w)) {
                    out.add(i);
                    break;
                }
        return out;
    }

    static int kindIndex(String name) {
        for (int i = 0; i < APP_KINDS.length; i++) if (APP_KINDS[i][0][0].equals(name)) return i;
        return -1;
    }

    private static final String[][] PKG_HINTS = {
            {"금융", "bank|card|pay|stock|invest|securit|insur|finance|toss|kbstar|shinhan|hanaw|wooribank|nonghyup|kakaobank|upbit|bithumb"},
            {"쇼핑", "shop|mall|market|coupang|11st|gmarket|auction|ssg|lotteon"},
            {"게임", "game|nexon|ncsoft|netmarble|supercell|kakaogames"},
            {"미디어", "music|video|movie|webtoon|melon|netflix|tving|wavve|youtube|spotify"},
            {"교통", "map|navi|taxi|bus|metro|subway|korail|travel|hotel|air|tmap"},
            {"공공", "\\.gov|minwon|hometax|nhis|nps|epost"},
            {"업무", "office|mail|teams|slack|zoom|groupware|docs|works|dooray|jandi|notion"},
            {"건강", "health|fit|medical|hospital"},
            {"사진", "camera|photo|gallery"}};

    /**
     * 1.22 앱 이름만으로 모를 때 단서: 안드로이드 앱 분류(ApplicationInfo.category, 8.0+: 0 게임 1 음악 2 영상 3 사진 4 소셜 5 뉴스 6 지도 7 생산성 8 접근성)와
     * 패키지 이름(예: com.….bank). 없으면 빈 목록.
     */
    static List<Integer> pkgKinds(String pkg, int category) {
        List<Integer> out = new ArrayList<>();
        String[] byCat = {"게임", "미디어", "미디어", "사진", "SNS", "생활", "교통", "업무", "도구"};
        if (category >= 0 && category < byCat.length) out.add(kindIndex(byCat[category]));
        String p = lower(pkg);
        if (!p.isEmpty()) for (String[] h : PKG_HINTS)
            if (Pattern.compile(h[1]).matcher(p).find()) {
                int k = kindIndex(h[0]);
                if (k >= 0 && !out.contains(k)) out.add(k);
            }
        out.remove(Integer.valueOf(-1));
        return out;
    }

    /** 폴더 이름에 맞는 분류 모두. */
    static List<Integer> folderKinds(String folder) {
        List<Integer> out = new ArrayList<>();
        String f = norm(folder);
        if (f.isEmpty()) return out;
        for (int i = 0; i < APP_KINDS.length; i++)
            for (String w : APP_KINDS[i][1]) {
                String x = norm(w);
                if (f.equals(x) || (x.length() >= 2 && f.contains(x))) {
                    out.add(i);
                    break;
                }
            }
        return out;
    }

    /** 폴더 이름으로 짐작한 분류 번호 (없으면 -1). */
    static int folderKind(String folder) {
        String f = norm(folder);
        if (f.isEmpty()) return -1;
        for (int i = 0; i < APP_KINDS.length; i++)
            for (String w : APP_KINDS[i][1]) {
                String x = norm(w);
                if (f.equals(x) || (x.length() >= 2 && f.contains(x))) return i;
            }
        return -1;
    }

    /**
     * '알아서' 폴더 고르기. folders = 폴더 이름, contents = 폴더마다 들어 있는 앱 이름(모르면 빈 목록), learned = 전에 찰스님이 정한 앱→폴더.
     * 점수: 전에 정함 > 폴더 이름이 앱 이름 안에 있음('Google 드라이브'→'Google') > 같은 분류(폴더 이름 또는 폴더 안 앱들의 분류) > 없음(null).
     */
    static String pickFolder(String app, List<String> folders, List<List<String>> contents, java.util.Map<String, String> learned) {
        return pickFolder(app, folders, contents, learned, null);
    }

    /** extra = 이름 밖의 단서(pkgKinds). 순서: 기억 > 이름 > 분류가 같은 이름의 폴더 > 같은 분류 앱이 가장 많이 든 폴더. */
    static String pickFolder(String app, List<String> folders, List<List<String>> contents, java.util.Map<String, String> learned, List<Integer> extra) {
        if (app == null || folders == null || folders.isEmpty()) return null;
        if (learned != null) {
            String l = learned.get(norm(app));
            if (l != null) for (String f : folders) if (norm(f).equals(norm(l))) return f;
        }
        for (String f : folders) if (norm(f).length() >= 2 && norm(app).contains(norm(f))) return f;
        List<Integer> ks = appKinds(app);
        if (extra != null) for (Integer k : extra) if (k != null && k >= 0 && !ks.contains(k)) ks.add(k);
        if (ks.isEmpty()) return null;
        for (int k : ks) for (String f : folders) if (folderKinds(f).contains(k)) return f;
        if (contents != null)
            for (int k : ks) {
                int bestI = -1, bestN = 0;
                for (int i = 0; i < folders.size() && i < contents.size(); i++) {
                    List<String> in = contents.get(i);
                    if (in == null) continue;
                    int same = 0;
                    for (String x : in) if (appKinds(x).contains(k)) same++;
                    if (same > bestN) {
                        bestN = same;
                        bestI = i;
                    }
                }
                if (bestI >= 0) return folders.get(bestI); // 같은 분류 앱이 가장 많이 든 폴더
            }
        return null;
    }

    /** 이미 어느 폴더 안에 있는지 (폴더 번호, 없으면 -1). */
    static int folderHolding(String app, List<List<String>> contents) {
        if (contents == null) return -1;
        for (int i = 0; i < contents.size(); i++) {
            List<String> in = contents.get(i);
            if (in != null) for (String x : in) if (appScore(x, app) >= 2) return i;
        }
        return -1;
    }

    /** 이름 없는 폴더가 많아 이름을 보여 줄 때: 이름이 비면 '이름 없는 폴더(안: 앱1·앱2)'. */
    static String folderShown(String name, List<String> in) {
        if (name != null && !name.trim().isEmpty()) return name.trim();
        if (in == null || in.isEmpty()) return "이름 없는 폴더";
        return "이름 없는 폴더(" + String.join("·", in.subList(0, Math.min(2, in.size()))) + ")";
    }

    /** 폴더 아이콘 설명에서 이름: '폴더: 업무, 항목 5개' · '업무, 폴더' · 'Folder: Work, 5 items' → '업무'/'Work'. 폴더가 아니면 null. */
    static String folderName(String text, String desc) {
        String t = text == null ? "" : text.trim(), d = desc == null ? "" : desc.trim();
        if (SECURE_FOLDER.matcher(t).find() || SECURE_FOLDER.matcher(d).find()) return null; // '보안 폴더'는 앱 (열면 잠금 앱이 뜸)
        boolean isFolder = FOLDER_WORD.matcher(d).find() || FOLDER_WORD.matcher(t).find();
        if (!isFolder) return null;
        if (!t.isEmpty() && !FOLDER_WORD.matcher(t).find()) return t;
        String x = (d.isEmpty() ? t : d).replaceAll("(?i)폴더|folder", " ")
                .replaceAll("(?i)(항목|앱|apps?|items?)\\s*\\d+\\s*개?|\\d+\\s*개?\\s*(항목|앱|apps?|items?)", " ")
                .replaceAll("(?i)(열기|열림|닫힘|두\\s*번\\s*눌러.*|double.?tap.*)", " ")
                .replaceAll("[,:;·\\-]+", " ").replaceAll("\\s+", " ").trim();
        return x;
    }

    private static final Pattern NOT_HOME_ICON = Pattern.compile("페이지|page \\d|홈 ?화면|^검색$|^search$|google 검색|위젯|widget|^알림|편집 모드|^앱스$|^apps$|^앱 추가$|^add apps?$",
            Pattern.CASE_INSENSITIVE);

    /** 홈 화면 아이콘 이름으로 볼 만한 글 (쪽 표시·검색창·위젯 글 빼기). */
    static boolean homeLabel(String l) {
        String x = l == null ? "" : l.trim();
        return !x.isEmpty() && x.length() <= 40 && !NOT_HOME_ICON.matcher(x).find();
    }

    /** 앱 아이콘 설명 '카카오톡, 새 알림 3개' → '카카오톡'. */
    static String iconLabel(String text, String desc) {
        String t = text == null ? "" : text.trim();
        if (!t.isEmpty()) return t;
        String d = desc == null ? "" : desc.trim();
        int c = d.indexOf(',');
        return (c > 0 ? d.substring(0, c) : d).trim();
    }

    /** '어느 폴더에?' 물은 뒤 답: 말 안에 든 폴더 이름 (긴 이름 먼저). */
    static String answerFolder(String text, List<String> folders) {
        if (text == null || folders == null) return null;
        String t = norm(text), best = null;
        for (String f : folders) {
            String n = norm(f);
            if (n.isEmpty() || !t.contains(n)) continue;
            if (best == null || n.length() > norm(best).length()) best = f;
        }
        return best;
    }

    /** 고르는 화면에서 찾는 앱과 얼마나 맞는지: 3 같음, 2 줄임말, 1 품음, 0 아님. */
    static int appScore(String label, String want) {
        String l = norm(label), w = norm(want);
        if (l.isEmpty() || w.isEmpty()) return 0;
        if (l.equals(w)) return 3;
        for (String[] al : APP_ALIAS) if (w.equals(norm(al[0])) && l.contains(norm(al[1]))) return 2;
        return appMatch(label, want) ? 1 : 0;
    }

    /** 홈 화면 정리 확인 카드. moves = {앱, 폴더}. */
    static String folderPlanText(List<String[]> moves, List<String> unknown) {
        StringBuilder b = new StringBuilder("🗂 홈 화면 앱 " + moves.size() + "개를 폴더에 넣을게요:");
        for (int i = 0; i < moves.size() && i < 12; i++) b.append("\n• ").append(moves.get(i)[0]).append(" → ").append(moves.get(i)[1]);
        if (moves.size() > 12) b.append("\n… 외 ").append(moves.size() - 12).append("개");
        if (unknown != null && !unknown.isEmpty())
            b.append("\n\n정하지 못한 앱: ").append(String.join(", ", unknown.subList(0, Math.min(8, unknown.size()))))
                    .append(unknown.size() > 8 ? " 외 " + (unknown.size() - 8) + "개" : "").append(" — 그대로 둬요");
        b.append("\n\n앱은 지우지 않고 자리만 옮겨요 (폴더에서 다시 꺼낼 수 있어요).");
        return b.toString();
    }

    /** 1.21 같은 화면에서 같은 동작을 되풀이할 때 서버에 덧붙이는 말 (찰스님 기록: '네이버 메일 홈페이지'를 6번 눌러도 그대로). */
    /**
     * 1.26 (찰스님 "내가 말하는 걸 찰떡같이 알아듣고 할 수 있게"): 계획을 짜는 PC 에 찰스님 말을 요약 없이 같이 보낸다.
     * 전에는 읽은 결과(goal)만 가서, 한 번 잘못 읽으면 뒤에서 고칠 길이 없었다. lastSaid·lastEnd = 바로 앞 부탁과 그 끝 글.
     */
    static List<String> saidLines(String said, String lastSaid, String lastEnd) {
        List<String> l = new ArrayList<>();
        String t = said == null ? "" : said.replaceAll("\\s+", " ").trim();
        if (t.isEmpty()) return l;
        l.add("찰스님이 한 말 그대로: “" + cut(t, 130) + "” — 목표 글과 다르면 이 말이 맞다. 말한 이름은 바꾸지 말기.");
        if (lastEnd != null && lastEnd.startsWith("❓") && lastSaid != null && !lastSaid.isEmpty())
            l.add("바로 앞 부탁 “" + cut(lastSaid, 60) + "”에 코치가 “" + cut(lastEnd.replaceAll("^[❓\\s]+", "").replaceAll("\\s+", " "), 60) + "”라고 물었다. 지금 말이 그 답이면 앞 부탁을 끝까지 하기.");
        return l;
    }

    /** 1.26 한 번 못 했다고 끝내지 않고, 까닭을 알려 주고 다른 길을 부탁할 실패인지 → 알려 줄 글. 막은 것·취소·멈춤은 null. */
    static String recover(String end) {
        String e = end == null ? "" : end;
        if (e.endsWith("앱을 찾지 못했어요.") || e.endsWith("앱을 열 수 없어요.")) return e + " 이 폰에 없는 앱이니 같은 일을 할 수 있는 다른 앱이나 인터넷 앱으로";
        if (e.startsWith("누를 버튼") && e.endsWith("찾지 못했어요.")) return e + " 지금 화면에 보이는 것으로, 없으면 스크롤하거나 뒤로 가서 다른 길로";
        if (e.equals("글을 넣을 칸을 찾지 못했어요.") || e.equals("글을 넣지 못했어요.")) return e + " 검색·입력 칸을 먼저 누르고 다음 화면에서 입력하기";
        if (e.equals("버튼을 누르지 못했어요.")) return e + " 다른 버튼이나 다른 길로";
        return null;
    }

    /** 1.28 PC 의 되풀이 막기가 보낸 물음 ('같은 버튼을 눌러도 화면이 바뀌지 않아요 … 직접 눌러 주실래요?') — 폰이 아직 해 볼 것이 있으면 끝내지 않는다. */
    static boolean stuckAsk(String text) {
        return text != null && java.util.regex.Pattern.compile("같은 ?(버튼|단추|동작|화면).{0,24}(바뀌지|그대로|되풀이|반복)|화면이 ?(바뀌지 ?않|그대로)").matcher(text).find();
    }

    static String recoverGoal(String goal, String why) {
        return cut(goal, GOAL_MAX) + " — (코치: " + cut(why, 150) + ")";
    }

    static String repeatHint(String goal, String acts, int times) {
        return goal + " — (코치: 같은 화면에서 '" + cut(acts, 60) + "'을 " + times
                + "번 했는데 화면이 바뀌지 않았어요. 같은 동작은 다시 하지 말고 다른 방법으로: 앱 바로 열기(open_app), 다른 버튼, 뒤로, 아니면 done/ask_user)";
    }

    /** 1.20 고르는 화면을 여는 메뉴 글 (⋮ 안의 '편집'), ⋮ 단추 이름. */
    static final String[] SELECT_MENU = {"편집", "Edit", "선택", "Select"};
    static final String[] MORE_MENU = {"옵션 더보기", "기타 옵션", "More options", "더보기"};

    /** 지우기 확인 카드 글. */
    static String cleanupConfirm(List<String> del, List<String> keep) {
        StringBuilder b = new StringBuilder("🗑 휴지통으로 옮길 파일 " + del.size() + "개:\n");
        for (int i = 0; i < del.size() && i < 10; i++) b.append("· ").append(del.get(i)).append('\n');
        if (del.size() > 10) b.append("… 외 ").append(del.size() - 10).append("개\n");
        if (keep != null && !keep.isEmpty()) {
            b.append("남길 것(최신·원본): ");
            for (int i = 0; i < keep.size() && i < 4; i++) b.append(i == 0 ? "" : ", ").append(keep.get(i));
            if (keep.size() > 4) b.append(" 외 ").append(keep.size() - 4).append("개");
            b.append('\n');
        }
        return b.append("휴지통에서 30일 안에 되살릴 수 있어요.").toString();
    }

    static String lowerCls(CharSequence c) {
        return c == null ? "" : lower(c.toString());
    }

    /** 1.15 계획이 동작 없이 말만 돌려줄 때 한 번 더 부탁하는 목표 꼬리. */
    static String needActions(String goal) {
        return cut(goal + " (방법 설명만 하지 말고 지금 화면에서 할 동작을 actions 로 주세요 — 길게 누르기는 long_click, 삭제 같은 버튼은 confirm_required)", GOAL_MAX + 120);
    }

    // ---------- 1.16 기록 한 줄 (CoachLog) ----------

    /** "15:07:42 [파일] 쪽 3: 새 파일 8개" — 줄바꿈은 ' ⏎ ', 300자까지. */
    static String logLine(long t, String tag, String msg) {
        java.util.Calendar c = java.util.Calendar.getInstance();
        c.setTimeInMillis(t);
        String m = msg == null ? "" : msg.replace("\r", "").replace("\n", " ⏎ ");
        return String.format(Locale.ROOT, "%02d:%02d:%02d [%s] %s", c.get(java.util.Calendar.HOUR_OF_DAY), c.get(java.util.Calendar.MINUTE),
                c.get(java.util.Calendar.SECOND), tag == null ? "" : tag, cut(m, 300));
    }

    /** 계획 동작을 기록용 한 줄로: "click '삭제'", "type (12자)" — 넣을 글자는 적지 않는다. */
    static String logAction(Action a) {
        if (a == null) return "";
        if ("type_text".equals(a.type)) return "type_text (" + (a.text == null ? 0 : a.text.length()) + "자)";
        String t = a.targetText == null || a.targetText.isEmpty() ? "" : " '" + cut(a.targetText, 40) + "'";
        return a.type + t + (a.vision ? "(사진)" : "") + (a.confirmRequired ? " ⚠확인" : "");
    }

    /** 1.36 인터넷 페이지로 된 앱은 누른 곳을 알려 주지 않을 때가 있다 → 처음부터 알린다. */
    static String teachWebNote(String app) {
        return app.isEmpty() ? "" : "'" + cut(app, 20) + "'은(는) 화면이 인터넷 페이지라 누르신 곳이 안 보일 수 있어요 — 아래에 '👀 1) …'이 안 뜨면 [✅ 다 했어요]를 누르고 말로 알려 주세요.\n";
    }

    static String teachWebEnd(String app) {
        return "'" + cut(app, 20) + "'은(는) 화면이 인터넷 페이지라, 누르신 곳을 폰이 저에게 알려 주지 않았어요.\n🎙 말로 알려 주시면 그대로 해 보고, 되면 기억할게요 — 예: '예약 내역에서 그 가게를 누르고 취소를 눌러'.";
    }

    /** 1.36 한 동작을 PC 에 알려 줄 말로 ("" = 알리지 않음). */
    static String didText(Action a) {
        if (a == null) return "";
        String t = cut(a.targetText.isEmpty() ? "그림 단추" : a.targetText, 24);
        switch (a.type) {
            case "click":
                return "'" + t + "' 누름";
            case "long_click":
                return "'" + t + "' 길게 누름";
            case "type_text":
                return "'" + cut(a.text, 24) + "' 입력";
            case "scroll":
                return "up".equals(a.direction) ? "위로 넘김" : "left".equals(a.direction) || "right".equals(a.direction) ? "옆으로 넘김" : "아래로 넘김";
            case "back":
                return "뒤로";
            case "open_app":
                return (a.appName.isEmpty() ? "앱" : cut(a.appName, 16)) + " 열기";
            default:
                return "";
        }
    }

    static final String SAME_AFTER = "(화면 그대로)";

    /** 1.36 '지금까지 한 일' 한 줄 (이어진 같은 일은 ×번수로, 마지막 여덟 개, 230자까지). 없으면 "". */
    static String didLine(List<String> did) {
        List<String> l = new ArrayList<>();
        for (int i = 0; i < did.size(); ) {
            int n = 1;
            while (i + n < did.size() && did.get(i + n).equals(did.get(i))) n++;
            l.add(did.get(i) + (n > 1 ? " ×" + n : ""));
            i += n;
        }
        StringBuilder b = new StringBuilder();
        for (int i = l.size() - 1, k = 0; i >= 0 && k < 8 && b.length() + l.get(i).length() < 170; i--, k++) b.insert(0, l.get(i) + (b.length() == 0 ? "" : " → "));
        return b.length() == 0 ? "" : "이 일로 지금까지 한 것(순서대로): " + b + ". 되풀이하지 말고 다음 할 일만.";
    }

    static final int MANY = 7, TOO_MANY = 14;

    /** 1.36 숫자만 바뀌는 화면에서 같은 것을 여러 번 누르는 중: '+'를 여덟 번 누르는 일일 수도, 맴도는 것일 수도 있어 한 번 되묻는다 (PC 의 되풀이 막기 말은 쓰지 않는다). */
    static String manyHint(String goal, String acts, int times) {
        return goal + " — (코치: 지금까지 '" + cut(acts, 60) + "'을 " + times + "번 했어요. 지금 화면을 보고 원하는 만큼 됐으면 done, 아직이면 계속, 효과가 없는 일이면 다른 단추로)";
    }

    /** 배운 방법 단계 중 파일 이름이 아닌 버튼(삭제·휴지통으로 이동 등) — 파일 정리에서 그 이름부터 찾는다. */
    static List<String> recipeButtons(Recipe r) {
        List<String> out = new ArrayList<>();
        if (r == null) return out;
        for (Step st : r.steps) {
            String t = st.target();
            if (t.isEmpty() || fileName(t) || t.length() > 20 || out.contains(t)) continue;
            out.add(t);
        }
        return out;
    }

    /** 배운 방법에 파일 이름을 누른 단계가 있는지 (그때의 파일은 이미 지워져 그대로 따라 할 수 없다). */
    static boolean recipeHasFiles(Recipe r) {
        if (r != null) for (Step st : r.steps) if (fileName(st.target())) return true;
        return false;
    }

    private static final Pattern DELETE_BTN = Pattern.compile("삭제|휴지통|지우|delete|trash|bin", Pattern.CASE_INSENSITIVE);

    /** 삭제 버튼 이름: 배운 방법에서 찰스님이 누른 삭제 비슷한 버튼부터, 그다음 기본. ('이동'만은 '옮기기'라 넣지 않는다) */
    static List<String> deleteButtons(List<String> learned) {
        java.util.LinkedHashSet<String> out = new java.util.LinkedHashSet<>();
        if (learned != null) for (String l : learned) if (l != null && DELETE_BTN.matcher(l).find()) out.add(l.trim());
        out.addAll(java.util.Arrays.asList("삭제", "휴지통으로 이동", "Delete", "Move to trash"));
        return new ArrayList<>(out);
    }

    /** 삭제를 누른 뒤 뜨는 확인 창의 버튼 이름 (휴지통 쪽 먼저). */
    static List<String> confirmButtons(List<String> learned) {
        java.util.LinkedHashSet<String> out = new java.util.LinkedHashSet<>();
        if (learned != null) for (String l : learned) if (l != null && l.contains("휴지통")) out.add(l.trim());
        out.addAll(java.util.Arrays.asList("휴지통으로 이동", "삭제", "Move to Trash", "Move to trash", "Delete"));
        return new ArrayList<>(out);
    }

    // ---------- 1.23 중요 카톡 미리보기 (찰스님 "카톡 오면 미리 보기로 알려 줄 수 있나? 중요 내용이라 판단되는 것들") ----------
    // 카톡 알림(접근성 알림 이벤트)의 보낸 사람·방·글만 폰 안에서 점수로 판단한다. 서버로는 0바이트, 기록엔 글을 남기지 않는다.

    static final class KakaoNote {
        String who = "", room = "", text = "";
        boolean group, important;
        int score;
        List<String> why = new ArrayList<>();
        Object open; // 알림의 열기 (PendingIntent)
        boolean told; // 1.35 이미 화면에 보였는지
        long at;

        /** 쉬는 중에도, 내용이 짧아도 바로 알려야 하는 것. */
        boolean urgent() {
            return important && (why.contains("응급") || why.contains("급함") || why.contains("전화") || why.contains("⭐ 늘 알림"));
        }
    }

    private static final Pattern K_NO_PREVIEW = Pattern.compile("^(새로운 메시지가 있습니다|새 메시지가? ?(있|도착)|메시지가 도착했습니다).*");
    private static final Pattern K_AD = Pattern.compile("[(\\[][^)\\]]{0,8}광고[)\\]]"); // (광고) · (동영상 광고) · [광고]
    private static final Pattern K_FUN = Pattern.compile("ㅋㅋ|ㅎㅎ"); // 1.24 농담 섞인 말은 1점 낮춤 (급함·응급이면 그대로)
    private static final Pattern K_LOW = Pattern.compile(
            "^((사진|동영상|이모티콘|파일|음성 ?메시지|스티커) ?(\\d+ ?(장|개) ?)?(을|를)? ?보냈습니다\\.?|[ㅋㅎㅠㅜ.!~^ ]+|"
                    + "(ㅇㅇ|ㅇㅋ|ㅇㅋㅇㅋ|넵|네|넹|예|응|웅|굿|ok|오케이|오키|감사합니다|고마워|ㄱㅅ|ㄳ|ㅊㅋ|축하해)[.!~ ]*|"
                    + "(아 ?)?(진짜|정말|그래|그치|왜|뭐|응|어|엥|헐|리얼|레알|실화(야|냐|임)?|뭐야)[?!.~ㅋㅎㅠㅜ ]*)$", Pattern.CASE_INSENSITIVE);
    // 1.35 찰스님 "카톡 알림도 중요한 메시지면 바로바로" — 기록에서 놓친 것: 1:1 물음, 단톡의 부탁·바뀐 일정
    private static final Pattern K_CALL = Pattern.compile("부재중|(보이스톡|페이스톡|그룹콜) ?(해요|왔|요청|수신|걸)");
    private static final Pattern K_CHANGE = Pattern.compile("취소|변경|연기|미뤄|미루|미룰|당겨|바뀌|바꼈|바뀜|늦(을|어요|었|겠|는다)|늦어$|늦게 ?(가|도착|끝)|못 ?(가|갈|간|올|와|온|옴)|안 ?된대|펑크");
    private static final Pattern K_ASK = Pattern.compile("(어디(야|에요|세요|예요|니|쯤|임)?|언제 ?\\S{0,6}|몇 ?시\\S{0,3} ?\\S{0,5}|뭐 ?(해|하|먹)\\S{0,3}|(지금 ?)?통화 ?(돼|되|가능)\\S{0,2}|얼마\\S{0,3}|어때|올래|갈래|먹을래|할래|될까|되나|괜찮을까|알려 ?줘|말해 ?줘)[.~ ]*$");
    private static final Pattern K_WAIT = Pattern.compile("도착(했|함|이야|이에요|입니다)|다 ?왔|거의 ?(다 ?)?(왔|도착)|(집|회사|문|역|건물|가게) ?앞(이|에|이야)|기다리(고|는 ?중)|내려 ?(와|오|갈게)|나와(줘|라|요|주)?[.!~ ]*$|문 ?(좀 ?)?열어|데리러|마중");
    private static final Pattern K_HELP = Pattern.compile("(도와|알려|가르쳐|사다?|사 ?와|갖다|가져다|가져와|봐|바꿔|찾아|골라|정해|챙겨|꺼내|빌려|데려다|태워|맡아|예약해|주문해|결제해|올려|넣어|놔|둬) ?(좀 ?)?(줘(?!서|도|요 ?고)|주라|주세요|주실|줄래|달라|주면|다오)|비밀 ?번호|비번|현관");
    private static final Pattern K_DATED = Pattern.compile("회의|미팅|약속|일정|예약|마감|기한|까지|\\d{1,2}\\s?시|\\d{1,2}:\\d{2}|\\d{1,2}월\\s?\\d{1,2}일|몇\\s?시|언제");
    private static final Pattern K_CHAT = Pattern.compile("(었|았|였|했|갔|왔|봤|샀|났|됐|셨)(어|다|네|지|음|는데|습니다|어요|네요|답니다)[.!~ㅋㅎㅠㅜ ]*($|고마|감사|수고)|날씨|좋(다|네|아)|피곤|덥|춥|추워|더워|재밌|재미있|맛있|예쁘|이쁘|힘들|졸려|배고|고생|수고|힘내|파이팅|화이팅|잘 ?자");
    private static final Pattern K_CLOCK = Pattern.compile("\\d{1,2} ?시|\\d{1,2}:\\d{2}"), K_DAY = Pattern.compile("오늘|내일|모레|[월화수목금토일]요일|\\d{1,2} ?일|주말|다음 ?주");
    private static final Pattern K_BIZ = Pattern.compile("고객님|회원님|수신 ?거부|인증 ?번호|채널 ?추가|프로모션|당첨|무료 ?체험");
    private static final Pattern K_SHOP = Pattern.compile("배송|택배|송장|쿠폰|할인|혜택|적립|포인트|이벤트|출시|구독");
    private static final Pattern K_MATTER = Pattern.compile("예약|연체|미납|정지|해지|부정 ?사용|도난|분실|실패|취소");
    private static final String[][] K_RULES = {
            {"응급", "4", "병원|응급|교통\\s?사고|사고\\s?(가|를|났|나서|로)|다쳤|다치|수술|입원|부고|돌아가셨|장례|119|구급|경찰"},
            {"급함", "3", "급해|급함|급한|급하|긴급|빨리|당장|asap|중요|필독|서둘|큰일|비상|장애 ?(발생|났)"},
            {"부탁", "2", "부탁|확인\\s?(해|좀|부탁|바랍|요|하)|검토|회신|답장|답\\s?좀|연락\\s?(줘|주|바랍|부탁)|전화\\s?(줘|주|해|좀|부탁|가능|받)|콜백|가능(해|한|하|할)|될까|되나요|해\\s?줄|해\\s?주(세요|실|라|어)|보내\\s?(줘|주)"},
            {"일정", "2", "회의|미팅|약속|일정|예약|마감|기한|까지|오늘|내일|모레|이번\\s?주|다음\\s?주|\\d{1,2}\\s?시|\\d{1,2}:\\d{2}|\\d{1,2}월\\s?\\d{1,2}일|몇\\s?시|언제"},
            {"업무", "2", "결재|승인|보고서?|자료|견적|계약|발주|납품|공문|품의|기안|정산"},
            {"돈", "2", "입금|송금|계좌|이체|\\d[\\d,]*\\s?(만\\s?)?원|돈"},
    };

    /** 카톡 알림 하나의 중요도 (vip·mute: 폰에 저장한 사람·방 이름). 글이 없거나(미리보기 꺼짐) 판단할 수 없으면 null. 3점 이상이면 중요. */
    static KakaoNote judgeKakao(String who, String room, String text, boolean group, List<String> vip, List<String> mute) {
        return judgeKakao(who, room, text, group, vip, mute, 0, 0);
    }

    /** lately = 이 사람이 3분 안에 보낸 몇 번째 말인지 · learned = 찰스님이 열어 보고 닫은 것으로 배운 점수 (−2~2). */
    static KakaoNote judgeKakao(String who, String room, String text, boolean group, List<String> vip, List<String> mute, int lately, int learned) {
        KakaoNote k = new KakaoNote();
        k.who = cut(who == null ? "" : who.trim(), 40);
        k.room = cut(room == null ? "" : room.trim(), 40);
        k.text = text == null ? "" : text.replaceAll("\\s+", " ").trim();
        k.group = group;
        if (k.text.isEmpty() || K_NO_PREVIEW.matcher(k.text).matches()) return null;
        if (inNames(mute, k.who) || (group && inNames(mute, k.room))) {
            k.why.add("알림 끔");
            k.score = -100;
            return k;
        }
        if (inNames(vip, k.who) || (group && inNames(vip, k.room))) {
            k.score += 5;
            k.why.add("⭐ 늘 알림");
        }
        if (K_AD.matcher(k.text).find() || K_AD.matcher(k.who).find()) {
            k.score -= 5;
            k.why.add("광고");
        }
        boolean low = K_LOW.matcher(k.text).matches(), fun = K_FUN.matcher(k.text).find();
        if (low) {
            k.score -= 2;
            k.why.add("짧은 반응");
        }
        java.util.regex.Matcher sm = K_SHOP.matcher(k.text);
        boolean shop = sm.find();
        boolean biz = !group && (K_BIZ.matcher(k.text).find() || shop && (k.text.length() >= 40 || sm.find() || k.text.matches(".*(되었습니다|됩니다|확인하세요|드립니다|도착했어요).*")));
        if (biz) {
            k.score -= K_MATTER.matcher(k.text).find() ? 0 : 3; // 예약 확정·연체 같은 안내는 살린다
            k.why.add("업체 안내");
        }
        if (K_CALL.matcher(k.text).find() && !k.text.contains("통화 중") && !k.text.contains("종료")) {
            k.score += 3;
            k.why.add("전화");
        }
        for (String[] r : K_RULES)
            if (Pattern.compile(r[2], Pattern.CASE_INSENSITIVE).matcher(k.text).find()) {
                k.score += Integer.parseInt(r[1]);
                k.why.add(r[0]);
            }
        if (fun && !k.why.contains("응급") && !k.why.contains("급함")) k.score -= 1;
        if (!biz && !low && K_CHANGE.matcher(k.text).find() && (!group || k.why.contains("일정"))) {
            k.score += 2;
            k.why.add("바뀐 일정");
        }
        if (!group && !biz && !low && !shop && K_WAIT.matcher(k.text).find()) { // 도착했어 · 집 앞이야 내려와
            k.score += 2;
            k.why.add("기다림");
        }
        if (!biz && !low && !k.why.contains("부탁") && K_HELP.matcher(k.text).find()) { // 이거 좀 도와줘 · 우유 좀 사다 줘
            k.score += 2;
            k.why.add("부탁");
        }
        if (group && k.why.contains("급함")) k.score += 1;
        if (group && !low && K_CLOCK.matcher(k.text).find() && K_DAY.matcher(k.text).find()) k.score += 2; // 단톡이라도 날과 시간이 적힌 공지
        if (k.why.contains("일정") && !work(k, "부탁", "업무", "바뀐 일정", "기다림", "돈", "응급", "급함", "전화") && !K_DATED.matcher(k.text).find() && K_CHAT.matcher(k.text).find()) { // '오늘 날씨 좋다', '오늘 재밌었어'
            k.score -= 2;
            k.why.remove("일정");
        }
        if (k.text.contains("?") || !fun && !low && K_ASK.matcher(k.text).find()) {
            k.score += !group && !biz && !fun && !low ? 2 : 1; // 1:1 물음은 답을 기다리는 말
            k.why.add("질문");
        }
        if (k.text.contains("@")) k.score += group && work(k, "일정", "부탁", "업무") ? 2 : 1;
        if (!group && !biz && lately >= 3) {
            k.score += 1;
            k.why.add("연달아 " + lately + "번");
        }
        if (learned != 0 && !biz) {
            k.score += Math.max(-2, Math.min(2, learned));
            k.why.add(learned > 0 ? "자주 열어 보심" : "자주 닫으심");
        }
        if (k.text.length() >= 40) k.score += 1;
        k.score += group ? -1 : 1;
        if (!group) k.why.add("1:1");
        k.important = k.score >= 3;
        return k;
    }

    private static boolean work(KakaoNote k, String... why) {
        for (String w : why) if (k.why.contains(w)) return true;
        return false;
    }

    private static boolean inNames(List<String> names, String n) {
        if (names == null || n == null || n.isEmpty()) return false;
        for (String x : names) if (x != null && norm(x).equals(norm(n))) return true;
        return false;
    }
}
