package app.jarvis.urlapp;

// 1.25 PC 자비스에게 맡기기 (찰스님 "식당 추천해서 6명 예약 가능한데 찾아서 예약해 줘 — 네이버가 안 되면 캐치테이블 같은 대안도, 취소도",
//      "요청하는 거 센스 있게 알아서 하는 비서") — 폰 화면으로는 못 하는 일을 PC 자비스 대화·PC 작업에 맡기고 확인·되묻기·결과를 폰에서 이어받는 판단만.
//   대화   POST /api/urlapp/ask {text, session} → {ok, text, conversation_id}  (답 끝의 "'응'이라고 하시면 … 진행할게요" = 확인 기다림)
//   작업   GET  /api/jobs/active · /api/job/<id>?after=N&wait=S  (question·approval·step·done·error)
//   답     POST /api/agent/answer {id, text} · /api/agent/approve {id, allow} · /api/job/<id>/stop
//   취소   POST /api/agent/run {message} (PC 자비스에 예약 취소가 아직 없어 작업으로 맡긴다 — 취소 직전에 반드시 다시 묻는다)
// 지키는 선: 화면 글·팁에서 온 말로는 시작하지 않는다. '응'은 지금 보이는 확인 카드가 살아 있을 때만 그대로 보낸다.
//            PC 작업의 허용 카드(approval)는 말로 답하지 않고 눌러서만. 결제·예약금·로그인은 PC 쪽 규칙대로 멈추고 찰스님께.
// 안드로이드를 쓰지 않아 JVM 시험(CoachTests)으로 확인한다.

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class CoachPc {
    private CoachPc() {
    }

    static final String RESERVE = "reserve", CANCEL = "cancel", LIST = "list", ASK = "ask";
    static final long TALK_MS = 10 * 60_000L;     // 이만큼 안에 한 말은 이어서 하는 말로 볼 수 있다
    static final long PENDING_MS = 14 * 60_000L;  // PC 의 '응' 기다림(15분)보다 조금 짧게
    static final int LOG_MAX = 20;

    /** 앱의 로그인 쿠키로 부를 수 있는 길만 (1.13~1.24 는 /api/urlapp/ask 가 여기서 막혀 '자비스에게 요약 부탁'이 한 번도 나가지 못했다). */
    static boolean apiAllowed(String method, String path) {
        if (path == null || path.contains("..") || path.contains("//")) return false;
        if (path.startsWith("/api/mobile_coach/")) return true;
        if ("GET".equals(method)) return CoachRoute.allowed(path) || path.equals(CoachPoint.PATH) || path.equals("/api/jobs/active") || path.matches("/api/job/[0-9a-f]{12}\\?after=\\d{1,9}&wait=\\d{1,2}");
        if (!"POST".equals(method)) return false;
        return path.equals("/api/urlapp/ask") || path.equals("/api/agent/answer") || path.equals("/api/agent/approve")
                || path.equals("/api/agent/run") || path.matches("/api/job/[0-9a-f]{12}/stop");
    }

    // ---------- 어떤 말을 PC 자비스에게 맡기나 ----------

    private static final Pattern FOOD = Pattern.compile("식당|맛집|밥집|레스토랑|음식점|고깃집|고기집|횟집|국밥|일식|한식|중식|양식|파스타|이자카야|술집|호프|카페|뷔페|회식|"
            + "단체석|룸|오마카세|스시|초밥|삼겹살|갈비|한우|소고기|돼지고기|치킨|샤브|점심|저녁|캐치\\s?테이블|네이버\\s?예약|테이블링|자리|테이블|가게");
    private static final Pattern PEOPLE = Pattern.compile("\\d{1,2}\\s?(명|인)|(두|세|네|다섯|여섯|일곱|여덟|아홉|열)\\s?명");
    private static final Pattern NOT_FOOD = Pattern.compile("예약\\s?(발송|전송|문자|메시지|메세지|녹화|업로드|발행|송금|이체|재생)|병원|의원|치과|한의원|진료|미용실|헤어|네일|"
            + "기차|KTX|SRT|버스|비행기|항공|호텔|숙소|펜션|에어비앤비|택시|렌터카|영화|공연|골프|캠핑|회의실", Pattern.CASE_INSENSITIVE);
    private static final Pattern SEND = Pattern.compile("보내|전송|전해\\s?(줘|주)|카톡|카카오톡|문자|메시지|메세지|텔레그램|메일\\s?(써|보)");
    private static final Pattern CANCEL_W = Pattern.compile("예약.{0,14}(취소|없던\\s?걸로|안\\s?가)|취소.{0,8}예약");
    private static final Pattern LIST_W = Pattern.compile("예약.{0,8}(뭐\\s?있|내역|목록|현황|언제|어떻게\\s?(됐|되)|확인|보여|있어\\??$|있나|잡힌)");
    private static final Pattern RESERVE_W = Pattern.compile("예약\\s?(을|도|까지|좀)?\\s?(해|하고|하자|할|잡|부탁|가능|되는|돼|$)|(자리|룸|테이블)\\s?(좀\\s?)?(잡아|예약)");
    private static final Pattern PHONE_VERB = Pattern.compile("열어|실행해|켜\\s?(줘|주|$)|꺼\\s?(줘|주|$)|눌러|누르|터치|탭해|보내|카톡|카카오톡|문자|메시지|메세지|지워|삭제|정리|폴더|사진|캡처|재생|틀어|"
            + "스크롤|화면|여기|이거|이것|저거|뒤로|홈으로|설정|알람|타이머|녹음|읽음|설치|업데이트|로그인|다운로드|복사|붙여|입력|앱");
    private static final Pattern ASK_PC = Pattern.compile("^(자비스|피씨|PC|피시|컴퓨터|비서)\\s?(자비스)?\\s?(한테|에게|보고|에서|에|로|으로)\\s?(.+)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern INFO = Pattern.compile("(날씨|기온|미세\\s?먼지|비\\s?(와|올까|오나)|환율|주가|증시|뉴스|최저가|가격\\s?비교|시세)|"
            + "((내|오늘|내일|모레|이번\\s?주|다음\\s?주)\\s?(의\\s?)?일정)|(브리핑)|"
            + "((추천|비교|조사)\\s?(좀\\s?)?(해|부탁))|(알아\\s?봐|알아봐|찾아서\\s?알려|정리해서\\s?알려)");
    private static final Pattern APP_WORD = Pattern.compile("(쿠팡|유튜브|네이버|구글|지도|인스타|당근|갤러리|플레이\\s?스토어|크롬|멜론|배민|배달의)\\S*\\s?(에서|열|켜|들어가)");

    /**
     * 찰스님이 직접 한 말이 PC 자비스가 할 일인지: reserve(식당 예약)·cancel(예약 취소)·list(맡긴 예약 보기)·ask(조사·추천·물음), 아니면 null(평소 길).
     * 화면을 다루는 말('여기서 …', '열어', '눌러')과 보내기(카톡·문자)는 늘 평소 길 — 있던 기능은 그대로.
     */
    static String pcTask(String text) {
        String t = text == null ? "" : text.replaceAll("\\s+", " ").trim();
        if (t.length() < 3) return null;
        t = CoachBook.hear(t); // 1.40 '내 명' → '네 명'
        boolean food = FOOD.matcher(t).find(), people = PEOPLE.matcher(t).find();
        if (t.contains("예약") && !SEND.matcher(t).find() && (food || !NOT_FOOD.matcher(t).find())) {
            if (CANCEL_W.matcher(t).find()) return CANCEL;
            boolean open = Pattern.compile("(앱|네이버|캐치\\s?테이블|테이블링)\\S*\\s?(열어|켜|들어가)").matcher(t).find();
            boolean book = RESERVE_W.matcher(t).find() && (food || people || Pattern.compile("(?<![가-힣])(다른|아무)\\s?(데|곳)").matcher(t).find()); // 1.44 '다른 데로 예약해 줘'
            if (!open && LIST_W.matcher(t).find() && t.length() <= 28 && !Pattern.compile("예약\\s?(좀\\s?)?(해|잡|하고|하자)|가능|추천|찾아").matcher(t).find()) return LIST;
            if (!open && book) return RESERVE;
        } else if (food && !SEND.matcher(t).find() && Pattern.compile("(자리|룸|테이블)\\s?(좀\\s?)?잡아").matcher(t).find()) {
            return RESERVE;
        }
        if (SEND.matcher(t).find()) return null;
        if (!PHONE_VERB.matcher(t).find() && !NOT_FOOD.matcher(t).find() && CoachBook.implied(t, java.time.LocalDate.now())) return RESERVE; // 1.40
        Matcher m = ASK_PC.matcher(t);
        if (m.matches() && m.group(4).trim().length() >= 2 && !Pattern.compile("^(접속|연결|로그인|들어가)").matcher(m.group(4).trim()).find()) return ASK;
        if (!PHONE_VERB.matcher(t).find() && !APP_WORD.matcher(t).find() && INFO.matcher(t).find()
                && !Pattern.compile("(추가|등록|넣어|잡아|만들어|바꿔|옮겨)").matcher(t).find()) return ASK; // 일정 넣기 같은 '쓰기'는 평소 길
        return null;
    }

    /** 1.35 인원이나 음식 말이 없어도 식당 예약을 부탁하는 말인지 (전에 예약한 가게 이름과 같이 쓸 때만). */
    static boolean bookTalk(String text) {
        String t = text == null ? "" : text.replaceAll("\\s+", " ").trim();
        return t.contains("예약") && RESERVE_W.matcher(t).find() && !SEND.matcher(t).find() && !NOT_FOOD.matcher(t).find() && !CANCEL_W.matcher(t).find()
                && !Pattern.compile("(앱|네이버|캐치\\s?테이블|테이블링)\\S*\\s?(열어|켜|들어가)|예약 ?(확인|내역|목록|했|한 ?거|돼 ?있)").matcher(t).find();
    }

    private static final Pattern BOOK_WORD = Pattern.compile("예약|식당|맛집|가게|자리|룸|캐치\\s?테이블|네이버\\s?예약|테이블링|메뉴|인원|\\d{1,2}\\s?(명|인)(?!치)");
    private static final Pattern FOLLOW = Pattern.compile("\\d{1,2}\\s?(번|시|분|명|인|월|일)|[일이삼]\\s?번|오전|오후|저녁|점심|오늘|내일|모레|글피|주말|평일|요일|이번\\s?주|다음\\s?주|"
            + "(첫|두|세)\\s?번째|다른|말고|대신(?! ?(해|좀|눌러|하))|근처|[가-힣]{1,6}역|가격|평점|주차|분위기|가까운|네이버|캐치\\s?테이블");
    private static final Pattern MORE = Pattern.compile("^(그럼|그러면|그리고|그건|그게|그중|그\\s?중|왜|더|다시|자세히|그래서|아까)");

    /** 1.53 예약에 쓰는 말(날짜·시간·인원·자리·가게…)이 들어 있는지. */
    static boolean bookish(String t) {
        return t != null && (BOOK_WORD.matcher(t).find() || FOLLOW.matcher(t).find());
    }

    /** PC 자비스와 하던 얘기를 이어서 하는 말인지. */
    static boolean follow(String text, String kind) {
        String t = text == null ? "" : text.replaceAll("\\s+", " ").trim();
        if (t.isEmpty()) return false;
        if (yes(t) || no(t)) return true;
        boolean book = !ASK.equals(kind);
        if (PHONE_VERB.matcher(t).find() && !(book && BOOK_WORD.matcher(t).find())) return false;
        if (book) return BOOK_WORD.matcher(t).find() || FOLLOW.matcher(t).find() || t.length() <= 20;
        return MORE.matcher(t).find() || (t.length() <= 30 && FOLLOW.matcher(t).find());
    }

    private static final Pattern YES = Pattern.compile("^(응+|웅|어+|네+|넵|예|그래|좋아|오케이|ok|okay|ㅇㅇ|맞아|진행|그렇게|그대로|이대로|예약)(요)?"
            + "([\\s,]*(응|네|그래|좋아|그렇게|그대로|이대로|바로|진행|예약|해|해줘|해\\s?줘|해\\s?주세요|줘|부탁해|부탁해요|할게|하자))*[\\s,.!~요]*$", Pattern.CASE_INSENSITIVE);
    private static final Pattern NO = Pattern.compile("^(아니(야|요|오)?|아냐|싫어|안\\s?돼|하지\\s?마|취소(해|해\\s?줘|할게)?|그만|됐어|괜찮아|나중에|말고|예약\\s?하지\\s?마|안\\s?할래|안\\s?할게)[\\s,.!~요]*$");

    /** 폰에 새 일을 시키는 말인지 ('유튜브 열어 줘'). */
    static boolean phoneTalk(String t) {
        return PHONE_VERB.matcher(t).find();
    }

    static boolean yes(String t) {
        return t != null && t.trim().length() <= 24 && YES.matcher(t.trim()).matches();
    }

    static boolean no(String t) {
        return t != null && t.trim().length() <= 24 && NO.matcher(t.trim()).matches();
    }

    // ---------- PC 로 보낼 글 ----------

    /**
     * PC 자비스 대화에 보낼 글. pending = 지금 보이는 확인 카드가 살아 있는지.
     * 예약은 첫 말에 '안 되면 다른 예약처·다른 가게까지'를 붙이고, 이어서 하는 말에는 예약 이야기임을 붙인다(그래야 PC 가 예약 절차로 읽는다).
     * 카드가 없는데 '응'이면 그대로 보내지 않는다 — PC 에 남아 있던 옛 확인을 건드리지 않게.
     */
    static String send(String kind, String text, boolean followUp, boolean pending) {
        String t = CoachPolicy.cut(text == null ? "" : text.trim(), 600);
        if (no(t)) return pending ? "아니" : "아니, 그건 하지 말아 줘 (자비스 코치 앱에서 이어서 하는 말)";
        if (yes(t)) {
            if (pending) return "응";
            return RESERVE.equals(kind) ? "응, 방금 말한 그 내용 그대로 예약해 줘 (자비스 코치 앱에서 이어서 하는 말 — 예약 내용을 한 번 더 읽어 주고 확인받기)"
                    : "응, 방금 말한 그 내용대로 이어서 부탁할게 (자비스 코치 앱에서 이어서 하는 말)";
        }
        if (!RESERVE.equals(kind)) return t;
        if (followUp) return t + "\n(자비스 코치 앱: 식당 예약 부탁을 이어서 하는 말이야. 날짜·시간·인원·가게가 다 정해지면 읽어 주고 예약해 줘)";
        return t + "\n(자비스 코치 앱에서 부탁: 실제로 예약 가능한 식당을 추천하고 예약해 줘. 네이버 예약이 없거나 그 시간이 마감이면 캐치테이블·테이블링 같은 다른 예약처를 찾고, "
                + "그래도 안 되면 비슷한 다른 식당이나 가까운 시간도 찾아 줘. 자리가 있는지 확인하지 못한 곳은 '확인 필요'라고 말해 줘)";
    }

    /** 예약 취소를 PC 작업으로 맡길 글. 마지막 취소는 반드시 다시 물어본 뒤에만. */
    static String cancelTask(String said, Booking b) {
        StringBuilder s = new StringBuilder("[식당 예약 취소 맡기기 — 찰스님이 폰(자비스 코치 앱)에서 부탁했다]\n찰스님 말: ").append(CoachPolicy.cut(said, 200));
        if (b != null) s.append("\n취소할 예약(폰에 남은 기록): ").append(CoachPolicy.cut(b.label, 200)).append("\nPC가 예약했을 때의 결과: ").append(CoachPolicy.cut(b.result, 400));
        s.append("\n\n[절차]\n")
                .append("- 이 PC의 크롬(찰스님이 로그인해 둔 브라우저)에서 예약 내역을 연다. 예약처를 모르면 네이버 예약 → 캐치테이블 → 테이블링 순서로 찾는다. 로그인·본인 인증 화면이 나오면 멈추고 찰스님께 넘긴다.\n")
                .append("- 해당하는 예약이 여러 개거나 확실하지 않으면 ask_user로 어느 예약인지 묻는다. 못 찾으면 지어내지 말고 못 찾았다고 말한다.\n")
                .append("- 취소 버튼을 누르기 전에 반드시 ask_user로 가게·날짜·시간·인원·예약처·취소 수수료(위약금)를 읽어 주고 묻는다(선택지: '취소해 줘', '그대로 둬'). ")
                .append("'취소해 줘'라고 답했을 때만 그 예약 하나만 취소한다. 답이 없거나 다르면 취소하지 않는다.\n")
                .append("- 수수료 결제·카드 입력이 나오면 멈추고 찰스님께 넘긴다. 전화로만 취소되는 곳이면 전화번호만 알려 드린다.\n")
                .append("- 끝나면 예약 내역에서 취소된 것을 확인하고 짧게 보고한다. 확인하지 못했으면 확인하지 못했다고 말한다.");
        return s.toString();
    }

    // ---------- PC 답 읽기 ----------

    private static final Pattern PENDING = Pattern.compile("['‘’\"“”]?응['‘’\"“”]?\\s?이?라고 하시면\\s+(.{2,200}?)\\s?(?:을|를)?\\s?(?:진행할게요|할게요)");

    /** 확인을 기다리는 일의 이름 (PC 가 pending 칸을 주면 그것, 아니면 답 끝 줄에서). 없으면 "". */
    static String pendingLabel(JSONObject body) {
        if (body == null) return "";
        JSONObject p = body.optJSONObject("pending");
        if (p != null && !p.optString("label", "").trim().isEmpty()) return CoachPolicy.cut(p.optString("label", "").trim(), 200);
        return pendingLabel(body.optString("text", ""));
    }

    static String pendingLabel(String text) {
        Matcher m = PENDING.matcher(text == null ? "" : text.replaceAll("\\s+", " "));
        String last = "";
        while (m.find()) last = m.group(1).trim();
        return last;
    }

    /** 답 글에서 확인 줄(▶ '응'이라고 하시면 …)을 뺀 것 — 카드에는 단추가 있으니까. */
    static String withoutPending(String text) {
        return (text == null ? "" : text).replaceAll("▶?\\s*['‘’\"“”]?응['‘’\"“”]?\\s?이?라고 하시면[^\\n]{2,220}?(진행할게요|할게요)\\.?", "").trim();
    }

    /** 90초 안에 답을 못 끝낸 때 서버가 주는 빈 답. */
    static boolean emptyAnswer(String text) {
        String t = text == null ? "" : text.trim();
        return t.isEmpty() || t.contains("읽을 내용이 비어 있어요");
    }

    /** 작업 기록의 원래 글 → 말풍선에 보일 글 (표시 줄·표·주소·꾸밈 빼기). */
    static String plain(String raw) {
        String t = raw == null ? "" : raw;
        t = t.replaceAll("(?m)^[ \\t]*\\[\\[(기억|기억수정|잊기|개발요청|앱작업|예약|토론|기능부족|일정)\\]\\][^\\n]*", "").replaceAll("\\[\\[[^\\]\\n]{1,12}\\]\\]", "\n");
        t = t.replaceAll("(?m)^\\s*\\|?[\\s:|\\-]{4,}\\|?\\s*$", "").replaceAll("!?\\[([^\\]\\n]*)\\]\\(https?://[^)\\s]*\\)", "$1").replaceAll("https?://\\S+", "");
        t = t.replaceAll("[*#`>]", "").replaceAll("\\s*\\|\\s*", " · ").replaceAll("(?m)^( · )+|( · )+$", "").replaceAll("[ \\t]+", " ").replaceAll("\\n\\s*\\n+", "\n");
        return t.trim();
    }

    static boolean jobId(String id) {
        return id != null && id.matches("[0-9a-f]{12}");
    }

    /** /api/jobs/active 의 도는 작업 번호들. */
    static Set<String> running(JSONObject active) {
        Set<String> out = new HashSet<>();
        JSONArray a = active == null ? null : active.optJSONArray("running");
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject j = a.optJSONObject(i);
            if (j != null) out.add(j.optString("id", ""));
        }
        return out;
    }

    /** 방금 새로 시작된 PC 작업(agent) 번호. 먼저 돌던 것은 아니다. conv 를 주면 그 대화의 작업만('응' 뒤의 예약 작업은 새 대화라 빈 글). 없으면 "". */
    static String newJob(JSONObject active, Set<String> before, String conv) {
        JSONArray a = active == null ? null : active.optJSONArray("running");
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject j = a.optJSONObject(i);
            if (j == null || !"agent".equals(j.optString("kind", ""))) continue;
            String id = j.optString("id", "");
            if (jobId(id) && !before.contains(id) && (conv == null || conv.isEmpty() || conv.equals(j.optString("conv_id", "")))) return id;
        }
        return "";
    }

    /** 90초를 넘겨 아직 답을 만드는 그 대화의 작업 번호 (끝났는데 못 본 것도). 없으면 "". */
    static String chatJob(JSONObject active, String conv) {
        if (active == null || conv == null || conv.isEmpty()) return "";
        for (String k : new String[]{"running", "unseen"}) {
            JSONArray a = active.optJSONArray(k);
            for (int i = 0; a != null && i < a.length(); i++) {
                JSONObject j = a.optJSONObject(i);
                if (j != null && conv.equals(j.optString("conv_id", "")) && !"agent".equals(j.optString("kind", "")) && jobId(j.optString("id", ""))) return j.optString("id");
            }
        }
        return "";
    }

    /** PC 작업이 묻는 것 하나. approval = 허용/거절 카드(눌러서만), 아니면 질문(고르거나 말로). */
    static final class Ask {
        String id = "", text = "";
        final List<String> options = new ArrayList<>();
        boolean approval, danger;
    }

    static Ask ask(JSONObject ev) {
        if (ev == null) return null;
        String type = ev.optString("type", "");
        boolean ap = "approval".equals(type);
        if (!ap && !"question".equals(type)) return null;
        Ask a = new Ask();
        a.id = ev.optString("id", "");
        if (!a.id.matches("[0-9A-Za-z_-]{4,40}")) return null;
        a.approval = ap;
        a.danger = ev.optBoolean("danger", false);
        if (ap) {
            String why = ev.optString("reason", "").trim();
            a.text = CoachPolicy.cut(ev.optString("summary", "").trim(), 400) + (why.isEmpty() ? "" : "\n⚠ " + CoachPolicy.cut(why, 200));
        } else {
            a.text = CoachPolicy.cut(ev.optString("text", "").trim(), 700);
            JSONArray o = ev.optJSONArray("options");
            for (int i = 0; o != null && i < o.length() && a.options.size() < 6; i++) {
                String s = CoachPolicy.cut(o.optString(i, "").trim(), 80);
                if (!s.isEmpty()) a.options.add(s);
            }
        }
        return a;
    }

    // ---------- 맡긴 예약 기록 (폰에만) ----------

    static final class Booking {
        String kind = RESERVE, label = "", result = "";
        String place = "", date = "", time = "", app = ""; // 1.36 앱에 적힌 가게 이름 · yyyy-MM-dd · HH:mm · catch|naver
        int people;
        long at;

        /** 옛 기록(글만 있는 것)에서 가게·날짜·시간·인원·앱을 읽는다. */
        Booking fill() {
            if (!date.isEmpty() || label.isEmpty()) return this;
            Matcher m = Pattern.compile("「([^」]{1,80})」").matcher(label);
            if (m.find() && place.isEmpty()) place = m.group(1).trim();
            String rest = label.replaceAll("「[^」]*」", " ");
            CoachBook.Req r = CoachBook.parse(rest, null, java.time.Instant.ofEpochMilli(at).atZone(java.time.ZoneId.systemDefault()).toLocalDate());
            date = r.date;
            time = r.time;
            people = r.people;
            if (app.isEmpty()) app = label.contains("캐치") ? "catch" : label.contains("네이버") ? "naver" : "";
            return this;
        }
    }

    private static final Pattern BARE = Pattern.compile("(아까|방금|지금|좀 ?전에?|금방)? ?(이거|그거|저거|이것|그것|이걸|그걸|그|이|방금)? ?((잡은|한|했던|예약한|신청한) ?(거|것|예약)?|거|것)? ?(도|를|을|은)? ?(다시)? ?취소 ?(좀)? ?(해|해 ?줘|해 ?줘요|해 ?주세요|해 ?주라|해 ?봐|하자|할래|할게|할게요|부탁해?|시켜 ?줘|하고 ?싶어|해 ?버려)?");

    /** 1.36 (기록 12:53:11) '취소해줘'처럼 무엇인지 말하지 않은 취소 — 방금 한 예약이 있으면 그 예약 이야기다. */
    static boolean bareCancel(String text) {
        String t = text == null ? "" : text.replaceAll("[.!?~,]+", " ").replaceAll("\\s+", " ").trim();
        return !t.isEmpty() && BARE.matcher(t).matches();
    }

    /** 아직 취소하지 않은, 앞으로 갈 예약들 (새것부터). */
    static List<Booking> live(List<Booking> log, java.time.LocalDate today) {
        List<Booking> out = new ArrayList<>();
        Set<String> gone = new HashSet<>();
        for (int i = log.size() - 1; i >= 0; i--) {
            Booking b = log.get(i).fill();
            String k = b.place.isEmpty() && b.date.isEmpty() ? b.label : b.place.replace(" ", "") + "|" + b.date + "|" + b.time;
            if (CANCEL.equals(b.kind)) gone.add(k);
            else if (!gone.contains(k) && (b.date.isEmpty() || !java.time.LocalDate.parse(b.date).isBefore(today))) {
                gone.add(k); // 같은 예약이 두 번 적혀 있으면 한 번만
                out.add(b);
            }
        }
        return out;
    }

    static final long JUST_MS = 2 * 60 * 60_000L;

    /** 1.36 취소하려는 예약: 말한 가게·날짜와 맞는 것, 말이 없으면 하나뿐인 것이나 방금(두 시간 안에) 한 것. 모르면 null (앱의 목록에서 찾아 여쭙는다). */
    static Booking target(String said, List<Booking> log, java.time.LocalDate today, long now) {
        List<Booking> l = live(log, today);
        if (l.isEmpty()) return null;
        CoachBook.Req q = CoachBook.parse(said, null, today);
        String n = CoachCancel.flat(said);
        List<Booking> named = new ArrayList<>();
        for (Booking b : l) {
            boolean hit = b.place.length() >= 2 && n.contains(CoachCancel.flat(b.place));
            for (String w : b.place.split("[\\s()·,]+")) hit |= CoachCancel.flat(w).length() >= 3 && n.contains(CoachCancel.flat(w));
            if (hit || !q.place.isEmpty() && CoachCancel.sameShop(b.place, q.place)) named.add(b);
        }
        if (named.isEmpty() && !bareCancel(said) && !q.place.isEmpty() && !CoachCancel.flat(q.place).matches("(내|나의|그|저|이|방금|아까|식당|가게|음식점|저녁|점심)?(예약|거|것)?")) return null; // 기록에 없는 가게
        List<Booking> pool = named.isEmpty() ? l : named;
        if (!q.date.isEmpty()) {
            List<Booking> day = new ArrayList<>();
            for (Booking b : pool) if (b.date.equals(q.date)) day.add(b);
            if (day.isEmpty()) return null;
            pool = day;
        }
        return pool.size() == 1 || now - pool.get(0).at < JUST_MS ? pool.get(0) : null;
    }

    static JSONArray toJson(List<Booking> l) {
        JSONArray a = new JSONArray();
        for (Booking b : l) {
            try {
                JSONObject o = new JSONObject().put("kind", b.kind).put("label", b.label).put("result", b.result).put("at", b.at);
                if (!b.place.isEmpty()) o.put("place", b.place);
                if (!b.date.isEmpty()) o.put("date", b.date);
                if (!b.time.isEmpty()) o.put("time", b.time);
                if (!b.app.isEmpty()) o.put("app", b.app);
                if (b.people > 0) o.put("people", b.people);
                a.put(o);
            } catch (Exception ignored) {
                // 넣을 수 없는 값 없음
            }
        }
        return a;
    }

    static List<Booking> fromJson(String s) {
        List<Booking> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(s == null || s.isEmpty() ? "[]" : s);
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.optJSONObject(i);
                if (o == null) continue;
                Booking b = new Booking();
                b.kind = o.optString("kind", RESERVE);
                b.label = o.optString("label", "");
                b.result = o.optString("result", "");
                b.at = o.optLong("at", 0);
                b.place = o.optString("place", "");
                b.date = o.optString("date", "").matches("20\\d{2}-\\d{2}-\\d{2}") ? o.optString("date") : "";
                b.time = o.optString("time", "").matches("\\d{2}:\\d{2}") ? o.optString("time") : "";
                b.app = o.optString("app", "");
                b.people = o.optInt("people", 0);
                out.add(b);
            }
        } catch (Exception ignored) {
            // 깨진 기록은 버림
        }
        return out;
    }

    /** 취소하려는 예약: 말에 가게 이름이 있으면 그것, 없으면 맡긴 예약이 하나뿐일 때만 그것. 모르면 null (PC 가 찾아서 묻는다). */
    static Booking match(String said, List<Booking> log) {
        String n = said == null ? "" : said.replaceAll("[^\\p{L}\\p{N}]+", "").toLowerCase(java.util.Locale.ROOT);
        Booking only = null;
        int count = 0;
        for (int i = log.size() - 1; i >= 0; i--) {
            Booking b = log.get(i);
            if (!RESERVE.equals(b.kind)) continue;
            Matcher m = Pattern.compile("「([^」]{1,80})」").matcher(b.label);
            String place = m.find() ? m.group(1) : b.label;
            for (String w : place.split("[\\s()·,]+")) {
                String k = w.replaceAll("[^\\p{L}\\p{N}]+", "").toLowerCase(java.util.Locale.ROOT);
                if (k.length() >= 2 && n.contains(k)) return b;
            }
            count++;
            only = b;
        }
        return count == 1 ? only : null;
    }

    static String listText(List<Booking> log) {
        if (log.isEmpty()) return "코치로 한 예약 기록이 아직 없어요.\n예: '12월 28일 저녁 7시 강남에서 6명 되는 식당 추천해서 예약해 줘'";
        StringBuilder b = new StringBuilder("코치로 한 예약이에요 (화면에서 확인한 것 그대로 — 확정·대기는 앱의 예약 내역에서).");
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("M/d HH:mm", java.util.Locale.KOREA);
        int k = 0;
        for (int i = log.size() - 1; i >= 0 && k < 5; i--, k++) {
            Booking x = log.get(i);
            b.append("\n· ").append(CANCEL.equals(x.kind) ? "[취소] " : "").append(CoachPolicy.cut(x.label, 80)).append(" (").append(f.format(new java.util.Date(x.at)))
                    .append(")\n   → ").append(CoachPolicy.cut(x.result.replaceAll("\\s+", " "), 120));
        }
        return b.toString();
    }

    // ---------- 1.25 누른 뒤 화면이 정말 바뀌었는지 (찰스님 캡처: ▶ 이대로 해 줘 → '오코' 를 눌렀는데 그대로) ----------

    /** 화면 글 모음: 숫자는 뺀다 ('2분 24초 작업 중'처럼 저절로 바뀌는 글을 바뀐 화면으로 보지 않게). */
    static Set<String> words(JSONArray nodes) {
        Set<String> out = new HashSet<>();
        for (int i = 0; nodes != null && i < nodes.length(); i++) {
            JSONObject n = nodes.optJSONObject(i);
            if (n == null) continue;
            String t = (n.optString("text", "") + "/" + n.optString("desc", "")).replaceAll("[0-9]+", "").replaceAll("\\s+", " ").trim();
            if (t.length() > 1) out.add(t);
        }
        return out;
    }

    /** 두 화면이 얼마나 같은지 0~1 (둘 다 비면 1). */
    static double alike(Set<String> a, Set<String> b) {
        if (a.isEmpty() && b.isEmpty()) return 1;
        int same = 0;
        for (String s : a) if (b.contains(s)) same++;
        return same / (double) (a.size() + b.size() - same);
    }

    /** 눌렀는데 화면이 그대로일 때 PC 에 다시 보낼 목표. */
    static String unmoved(String goal, String target) {
        String t = target == null || target.isEmpty() ? "그 버튼" : "'" + CoachPolicy.cut(target, 40) + "'";
        return CoachPolicy.cut(goal, 220) + " (코치: 방금 " + t + "을(를) 눌렀는데 화면이 그대로예요. 지금 화면을 다시 보고, 이미 됐으면 동작 없이 done, 안 됐으면 같은 것을 다시 눌러 주세요)";
    }

    static final double SAME = 0.88;

    static boolean sameScreen(Set<String> a, Set<String> b) {
        return alike(a, b) >= SAME;
    }

    /** 누를 수 있는 바깥 칸이 글자보다 너무 커서(화면의 절반 넘게) 그 칸을 누르는 건 엉뚱한 일인지 → 글자 자리를 손가락으로. */
    static boolean tooWide(int innerH, int outerH, int screenH) {
        return outerH > screenH * 0.5 && outerH > innerH * 3;
    }
}
