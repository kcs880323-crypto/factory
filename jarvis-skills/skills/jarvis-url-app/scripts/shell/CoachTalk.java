package app.jarvis.urlapp;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * 1.31 (찰스님 "이어서 말하기 하면 작업이 끝나기 전까지는 맥락에 맞게 작업하던 내용과 이어져야지") 하던 일을 이어서 하는 말인지 정한다.
 * 기록 23:42: '다시 찾아 있어 문정역점'을 '다시 있어 문정역점'이라는 가게 이름으로 검색했다 → 재촉·맞장구 말을 떼고, 남은 알맹이만 하던 일에 더한다.
 * 안드로이드 없이 시험하는 부분만 (CoachTests v131).
 */
final class CoachTalk {
    private CoachTalk() {
    }

    static final long OPEN_MS = 20 * 60_000L;
    static final long NEAR_MS = 3 * 60_000L; // 1.69 이만큼 지나면 분명히 이어 하는 말만 잇는다
    static final int NEW = 0, RETRY = 1, FIX = 2; // 새 일 · 하던 일 그대로 다시 · 하던 일을 고치거나 더하는 말

    /** 바로 앞에 시킨 일. open = 아직 끝나지 않음 (못 함·물어봄·멈춤). */
    static final class Task {
        final String said, end;
        final boolean open;
        final long at;

        Task(String said, String end, long at) {
            this(said, end, at, !finished(end));
        }

        Task(String said, String end, long at, boolean open) {
            this.said = said == null ? "" : said.replaceAll("\\s+", " ").trim();
            this.end = end == null ? "" : end.replaceAll("\\s+", " ").trim();
            this.open = open;
            this.at = at;
        }

        boolean fresh(long now) {
            return !said.isEmpty() && now - at < OPEN_MS;
        }
    }

    /** 결과 글이 '다 했다'(또는 찰스님이 하지 않기로 함)인지. '✅ 지울 게 없어요'는 '있잖아'라고 하실 수 있어 아직 끝이 아니다. */
    static boolean finished(String end) {
        return end == null || end.isEmpty() || end.startsWith("✅") && !end.split("[.\n]")[0].matches(".*(없어요|없음|못 ?찾).*") || end.startsWith("👋") || end.startsWith("📘") || end.startsWith("알겠어요") || end.startsWith("📝");
    }

    /** 재촉·맞장구·되풀이 말 (낱말 전체가 맞을 때만 — 가게 이름·파일 이름 속 글자는 그대로). */
    private static final Pattern FILLER = Pattern.compile("다시(금|한번)?|또|재시도(해|해줘)?|한번(더|만)?|더|계속(해|해줘|해서|하라고)?|마저(해|해줘)?|이어서(해|해줘)?|이어(해|해줘)"
            + "|찾아(봐|봐줘|줘|줘봐|보라고|보라니까|보면|라고|요)?|찾으(면|라고|라니까)|찾는거(야)?|검색(해|해봐|해줘|해봐줘|해보라고|하면|하라고)?|확인(해|해봐|해줘)?|알아봐(줘)?|봐(봐|줘|요)?|보면|보라고|보라니까"
            + "|있어(요)?|있다(고|니까|니깐|구)?|있는데(요)?|있잖아(요)?|있거든(요)?|있을(거야|걸|텐데)|있지|있네|있음|나와|나오는데|나오잖아|보이는데|보이잖아|맞아(요)?|맞다(고|니까)|맞는데|맞잖아|없다고|없대|없어"
            + "|줘|줘봐|줘요|주세요|줄래|해(봐|줘|줘요|줘봐|주세요|봐줘|보라고|달라고|달라니까|라고|라니까|요)?|하라고|하라니까|하던(거|일|걸|대로)?|하던|거|거야|걸|거를|그거|그게|그걸|그건|이거|이게|그대로|똑같이"
            + "|안(돼|되|되네|되잖아|됐어|됐잖아|된다고|했잖아|했어|나와)|못(해|하네|하잖아|했어|했잖아|찾아|찾네|찾았어|찾잖아|찾겠어)|멈췄(어|네|잖아)|틀렸(어|잖아)|끝까지|될때까지"
            + "|아니(야|요|오|지|라)?|아냐|아니라고|아닌데|왜|응|네|어|야|좀|제발|그냥|일단|분명(히)?|진짜(로)?|정말(로)?|잘|제대로|빨리|얼른|지금|방금|아까|그럼|그러면|그리고|근데|내가|나|너가|네가|니가|말한|말했잖아|말했지|말이야|자비스|코치(야)?");
    private static final Pattern AGAIN = Pattern.compile("다시|또|한\\s?번\\s?더|재시도|계속|마저|이어서|하던");
    private static final Pattern INSIST = Pattern.compile("있어|있다|있는데|있잖|있거든|있을|나오는데|나오잖|보이는데|보이잖|맞아|맞다|맞는데|맞잖|찾아|검색|확인|해\\s?봐|왜|아니|안\\s?[돼되했됐된]|못\\s?[하했찾]|끝까지");
    private static final Pattern REF = Pattern.compile("^(아니|아냐|그거|그게|그걸|그건|그중|그\\s중|거기|그\\s?다음|이어서|계속|마저|그리고|그럼|그러면|대신|방금|아까)|말고|빼고|제외|남겨|남기|두고|놔둬|놔두|바꿔|고쳐|(으로|로)\\s?(해|하자|할게|부탁)|[가-힣A-Za-z0-9](도|만)(\\s|$)");
    private static final Pattern STYLE = Pattern.compile("(^|\\s)(더|너무|덜)\\s|[가-힣]{2,6}(게|하게|히)\\s(해|써|말|바꿔|고쳐)"
            + "|(으로|로)\\s?(틀어|바꿔|찾아|검색|보내|열어|예약|재생|써|적어)\\s?(줘|주세요|봐|봐줘)?[.!~ ]*$");
    private static final Pattern ASKS = Pattern.compile("(몇|뭐|무엇|무슨|언제|누구|누가|어디|얼마|어때|어떻게|어떤|어느|왜)|(냐|니|까|나요|가요)\\?*$");
    private static final Pattern SCREEN = Pattern.compile("눌러|누르|터치|탭해|선택|골라|고르|스크롤|내려|올려|뒤로|넘겨|넘어가|입력|체크|닫아");
    private static final Pattern ORDER = Pattern.compile("(열어|켜|꺼|틀어|보내|알려|예약|저장|지워|삭제|정리|만들어|실행|재생|불러|읽어|요약|추가|등록|검색|찾아|주문|전화|설치|업데이트|바꿔|옮겨|보여|해)\\s?(줘|주세요|줄래|주라|봐|봐줘|달라|놔|놔줘|요|라)?[.!?~ ]*$"
            + "|[가-힣]\\s?(줘|주세요|줄래|주라)[.!?~ ]*$");

    /** 알맹이: 재촉·맞장구 말을 뗀 나머지 ('다시 찾아 있어 문정역점' → '문정역점', '다시 해 봐' → ''). */
    static String core(String text) {
        String t = text == null ? "" : text.replaceAll("[,!?~…]+|\\.(?!\\d)", " ").replaceAll("\\s+", " ").trim();
        List<String> out = new ArrayList<>();
        String[] ws = t.isEmpty() ? new String[0] : t.split(" ");
        for (int i = 0; i < ws.length; i++) {
            if (ws[i].matches("네|내") && i + 1 < ws.length && ws[i + 1].matches("(명|시|분|번째|번|곳|개|군데)([^가-힣].*|으로|이서|이요|이야|에|요|만)?")) { // 1.40 '네 명'의 '네'는 맞장구가 아니다
                out.add(ws[i]);
                continue;
            }
            if (FILLER.matcher(ws[i]).matches()) continue;
            if (i + 1 < ws.length && FILLER.matcher(ws[i] + ws[i + 1]).matches() && ws[i].length() <= 2) { // '한 번 더'·'할 거'처럼 띄어 쓴 것
                i++;
                continue;
            }
            if (ws[i].matches("한|번|더")) continue;
            out.add(ws[i]);
        }
        return String.join(" ", out);
    }

    /** 하던 일과의 사이. whole = 이 말만으로 다 갖춘 새 일(사진 정리·카톡 보내기·예약…)인지. */
    static int relate(String text, Task t, boolean whole, long now) {
        return relate(text, t, whole, now, false);
    }

    /** 1.69 (연락 창구 8fe3) 끝난 일·3분 지난 일·앱이 바뀐 일(moved)에는 새 말씀을 붙이지 않는다. '다시'·'그거 말고'처럼 분명히 이어 하는 말은 그대로 잇는다. */
    static int relate(String text, Task t, boolean whole, long now, boolean moved) {
        int r = link(text, t, whole, now);
        if (r != FIX) return r;
        String s = text.replaceAll("\\s+", " ").trim();
        if (!t.open && ALSO.matcher(s).find() && order(s)) return NEW; // 끝난 뒤의 '그리고 알림 꺼 줘'
        boolean late = now - t.at > NEAR_MS;
        if (!late && !moved || STILL.matcher(s).find()) return FIX;
        return t.open && asked(t) && !(late && moved) ? FIX : NEW; // 코치가 여쭌 것에 답하시는 말
    }

    private static final Pattern ALSO = Pattern.compile("^(그리고|그럼|그러면)\\s");
    private static final Pattern STILL = Pattern.compile("^((아니|아냐)\\s)?(그거|그게|그걸|그건|그중|이어서|계속|마저|하던|다시|방금|아까)|말고|(^|\\s)그\\s(주소|장소|번호|사진|그림|가게|식당|집|곳|사람|분|방|영상|노래|파일|글|내용|앱|편지|메일|약속|시간|날짜)");

    private static int link(String text, Task t, boolean whole, long now) {
        if (t == null || !t.fresh(now)) return NEW;
        String s = text == null ? "" : text.replaceAll("\\s+", " ").trim(), core = core(s);
        if (s.isEmpty()) return NEW;
        boolean again = AGAIN.matcher(s).find();
        if (core.isEmpty()) return again || t.open && INSIST.matcher(s).find() ? RETRY : NEW;
        if (whole) return NEW;
        if (REF.matcher(s).find() || t.open && again) return FIX;
        if (!t.open || ASKS.matcher(s).find()) return NEW; // '지금 몇 시야'는 다른 이야기
        if (STYLE.matcher(s).find()) return FIX; // '좀 더 짧게 해 줘''
        return SCREEN.matcher(s).find() || !ORDER.matcher(s).find() ? FIX : NEW; // 시키는 말꼴이 아닌 조각('문정역점'·'어제 것만')은 하던 일에 더하는 말
    }

    /** 1.52 (기록 20:25:51) 이어서 듣는 사이 옆 사람을 부르며 하신 말('가상아 같이 놀자')인지. 폰에 시키는 말꼴이면 아니다. */
    static boolean aside(String s) {
        String t = s == null ? "" : s.replaceAll("[,!~.]+", " ").replaceAll("\\s+", " ").trim();
        String[] w = t.split(" ", 2);
        if (w.length < 2 || !w[0].matches("[가-힣]{1,4}[아야]") || ORDER.matcher(t).find() || SCREEN.matcher(t).find()) return false;
        String n = w[0].substring(0, w[0].length() - 1);
        boolean b = (n.charAt(n.length() - 1) - 0xAC00) % 28 != 0;
        if (b != w[0].endsWith("아")) return false; // 받침 있으면 '아', 없으면 '야'
        return !FILLER.matcher(w[0]).matches() && !n.matches(".*(자비스|코치|찰스|비서|빅스비|거|뭐|여기|거기|저기|아니|어디|누구|이제|언제|진짜|해|돼|되|봐|가|와|어|써|줘|려|러|켜|져|쳐|겨|워|여|춰|꺼|커)")
                && !n.matches(".*(찾|받|잡|모|남|담|막|놓|닫|살|돌|날|앉|참|팔|깔|알|맞|같|많|않|좋|싫|볶|닦|낮|높|밟|작|짧|넣|있|없|했|됐|갔|왔|봤|방|번|시|분|명|찮)")
                && !n.matches("(찾|받|잡|모|남|담|막|놓|닫|살|돌|날|앉|참|팔|깔|알|맞|같|많|않|좋|싫|닦|괜찮)아");
    }

    private static final Pattern CORRECT = Pattern.compile("^(아니|아냐|그거|그게|그걸|그건|대신|방금|아까)|말고|대신");

    /** 앞의 부탁을 고치는 말로 시작하는지 ('아니 유튜브에서 틀어 줘' — 앱 이름과 시키는 말이 있어도 새 일이 아니다). */
    static boolean corrects(String s) {
        return CORRECT.matcher(s == null ? "" : s.trim()).find();
    }

    /** 앞 결과가 무엇을 물은 것인지 (그러면 앱 이름 하나만 말해도 그 답). */
    static boolean asked(Task t) {
        return t != null && (t.end.startsWith("❓") || t.end.contains("?") || t.end.contains("알려 주세요") || t.end.contains("말해 주세요"));
    }

    static boolean order(String s) {
        return ORDER.matcher(s == null ? "" : s.trim()).find();
    }

    /** 카톡 보내기를 고치는 말: '카톡으로 엄마한테 곧 간다고 보내 줘' 뒤의 '아니 10분 뒤에 간다고' → 받는 사람은 그대로 (고칠 수 없으면 null). 보내기는 언제나 [보내기 승인]에서만. */
    static String kakaoFix(String before, String text) {
        String[] k = CoachPolicy.kakaoSend(before);
        if (k == null || k[0].isEmpty()) return null;
        String t = (text == null ? "" : text).replaceAll("\\s+", " ").trim().replaceAll("^((아니(야|요)?|아냐|그거|그게|말고|다시|그냥|대신)[, ]+)+", "").trim();
        if (t.isEmpty() || !t.matches(".*(다고|라고|자고|냐고).*")) return null;
        if (!t.matches(".*(보내|전해|말해).*")) t += " 보내 줘";
        String s = CoachPolicy.kakaoSend("카톡으로 " + t) != null && !CoachPolicy.kakaoSend("카톡으로 " + t)[0].isEmpty() ? "카톡으로 " + t : "카톡으로 " + k[0] + "한테 " + t;
        String[] n = CoachPolicy.kakaoSend(s);
        return n == null || n[0].isEmpty() || n[1].isEmpty() ? null : s;
    }

    /** 남기라고 한 이름은 지울 것에서 빼서 남길 것으로. tk = {지울 것, 남길 것}. 뺀 수. */
    static int spare(List<List<String>> tk, List<String> keep) {
        if (keep == null || keep.isEmpty()) return 0;
        List<String> del = new ArrayList<>(), left = new ArrayList<>(tk.get(1));
        for (String n : tk.get(0)) {
            if (!kept(n, keep)) del.add(n);
            else if (!left.contains(n)) left.add(n);
        }
        int n = tk.get(0).size() - del.size();
        tk.set(0, del);
        tk.set(1, left);
        return n;
    }

    /** 처음 부탁과 이어서 한 말을 한 글로 (폰 안에서 읽는 일: 파일·사진 정리). */
    static String joined(Task t, String text, int max) {
        String add = text == null ? "" : text.replaceAll("\\s+", " ").trim(), a = t.said;
        if (a.length() + add.length() + 2 > max) a = a.substring(0, Math.max(0, Math.min(a.length(), max - add.length() - 2)));
        return a.isEmpty() ? add : a + ". " + add;
    }

    /** 이어서 한 말의 목표: 처음 부탁을 잃지 않게. read = PC 가 이 말만 듣고 읽은 목표. */
    static String goal(Task t, String text, String read, int max) {
        String r = read == null ? "" : read.trim();
        int same = 0, all = 0;
        for (String w : t.said.split("[\\s.,!?]+")) {
            if (w.length() < 2 || FILLER.matcher(w).matches()) continue;
            all++;
            if (r.contains(w.length() > 3 ? w.substring(0, w.length() - 1) : w)) same++;
        }
        if (!r.isEmpty() && all > 0 && same * 2 >= all) return r; // PC 가 앞 이야기까지 읽어 냈다
        String add = text == null ? "" : text.replaceAll("\\s+", " ").trim(), tail = " — 이어서 한 말: " + add;
        String a = t.said;
        if (a.length() + tail.length() > max) a = a.substring(0, Math.max(0, max - tail.length()));
        return a.isEmpty() ? CoachPolicy.cut(add, max) : a + tail;
    }

    /** 계획을 짜는 PC 에 같이 보낼 한 줄. */
    static String note(Task t, String text) {
        return "하던 일을 이어서 하는 말이다. 처음 부탁: “" + CoachPolicy.cut(t.said, 90) + "”" + (t.end.isEmpty() ? "" : " 지금까지: “" + CoachPolicy.cut(t.end, 70) + "”")
                + " 이번 말: “" + CoachPolicy.cut(text, 60) + "” — " + (t.open ? "이번 말대로 고쳐서 처음 부탁을 끝까지 하기." : "앞 일의 결과 화면에서 이어서 하기.");
    }

    private static final Pattern KEEP = Pattern.compile("([\\p{L}\\p{N}._-]{2,40}?)\\s?(은|는|이랑|랑|하고|도|만)?\\s?(파일\\s?)?(은|는)?\\s?(남겨|남기고|빼고|빼줘|빼\\s|제외|지우지\\s?(마|말)|놔둬|놔두|두고|그대로)");

    /** '1.26은 남겨 둬'·'jarvis-worker는 빼고' → 남길 이름들. */
    static List<String> keep(String text) {
        List<String> out = new ArrayList<>();
        java.util.regex.Matcher m = KEEP.matcher(text == null ? "" : text);
        while (m.find()) {
            String w = m.group(1).replaceAll("(은|는|이랑|랑|하고)$", "");
            if (w.length() >= 2 && !w.matches("최신|최신버전|최신\\s?버전|버전|하나|한개|사진|이미지|그거|그건|이거|이건|파일|나머지|원본|새거|제일|가장")) out.add(w);
        }
        return out;
    }

    static boolean kept(String name, List<String> keep) {
        String n = name.toLowerCase(java.util.Locale.ROOT).replace(" ", "");
        for (String k : keep) if (n.contains(k.toLowerCase(java.util.Locale.ROOT).replace(" ", ""))) return true;
        return false;
    }

    /** 듣는 막대에 보일 '무슨 일에 이어서'인지 (없으면 빈 글). */
    static String label(Task t, long now) {
        return t == null || !t.open || !t.fresh(now) || now - t.at > NEAR_MS && !asked(t) ? "" : CoachPolicy.cut(t.said, 22);
    }
}
