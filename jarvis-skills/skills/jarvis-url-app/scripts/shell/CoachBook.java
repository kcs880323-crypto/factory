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

    static final int STEPS = 24, PLACES = 3, PHONE_MOVES = 60; // PHONE_MOVES = 1.28 폰이 PC 에 묻지 않고 스스로 할 수 있는 횟수 (앱 하나)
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
        String query = "";  // 1.30 지금 앱에서 찾는 말
        String now = "", appLabel = ""; // 지금 해 보는 가게·앱
        String cancelWhat = "";
        String said = "";   // 찰스님이 한 말 그대로 (PC 가 가게 이름이 있는지 한 번 더 본다)
        boolean reco;       // 추천해 달라고 했는지
        String maybe = "";  // 1.27 받아쓰기가 이름을 띄어 썼을 수 있는 말 ('송도 갈비' → 송도갈비)
        boolean picked;     // 1.27 지점까지 정해졌는지 (찰스님이 골랐거나 말한 지역과 맞는 곳이 하나)
        boolean searched, told; // 1.27 이 앱에서 검색한 뒤인지 (첫 화면의 '최근 본 가게'만 보고 정하지 않게) · 검색부터 하라고 한 번 알렸는지
        final List<Branch> asked = new ArrayList<>(); // 1.27 지금 물어본 지점들
        final List<Branch> known = new ArrayList<>(); // 1.31 이번 이야기에서 본 지점 모두 (앱이 바뀌어도 '율동점으로'를 알아듣게)
        final java.util.Map<String, String> facts = new java.util.LinkedHashMap<>(); // 1.31 확인한 것: "가게|앱종류" → 까닭 (전화 예약만 받는 곳을 또 보러 가지 않게)
        final List<String> more = new ArrayList<>(); // 1.31 이 앱에서 결과가 없을 때 다음에 찾을 말
        boolean wide;       // 1.31 '있다니까 다시 찾아' → 지역 + 이름으로 넓게
        boolean blind;      // 1.37 창의 글이 안 읽혀 멈춤 → 이어서 할 때는 앱을 새로 연다
        boolean again;      // 1.37 글이 안 읽혀 이미 한 번 새로 열었음
        int insist;         // 1.31 같은 말을 거듭한 횟수
        boolean areaTried;  // 1.34 이 앱에서 '이름 + 지역점'으로 한 번 더 찾아봤는지
        String tel = "";    // 1.31 가게 전화 (말로 '전화해 줘')
        String openAt = "", openPkg = "", openWhat = ""; // 1.32 예약 창을 열어 둔 가게와 앱 ('이어서 해 줘'에 거기서부터)
        String kind = "", ref = ""; // 1.35 지금 앱의 종류(catch·map·naver·web) · 캐치테이블 가게 번호 (알면 검색 없이 그 가게로 바로)
        String note = "";   // 1.35 찾은 가게에 대해 알릴 것 ("캐치테이블에는 '문정송도갈비'로 나와요")
        String sheet = "";  // 1.35 신청서에서 읽은 글 (밀어 올리며 본 것 모두 — 확인 카드가 이것으로 맞춰 본다)
        final List<String> ticks = new ArrayList<>(); // 1.35 신청서에서 체크한 '[필수]' 글 (확인 카드에 그대로 보인다)
        final java.util.Map<String, String> answers = new java.util.LinkedHashMap<>(); // 1.35 신청서 질문 → 찰스님 답
        String formAsk = ""; // 1.35 지금 물어본 신청서 질문
        boolean here;       // 1.35 이 앱에서 찾을 이름이 정해졌는지 ('송도갈비 문정역점' → 캐치테이블의 '문정송도갈비'). 다른 앱에서는 처음 이름으로 다시
        int plans;          // 1.35 이 앱에서 PC 에 계획을 물은 횟수
        String okFor = "", nowAt = ""; // 1.35 승인받은 마지막 단추의 글 · 이어서 할 때 쓸, 이 앱에서 정한 가게 이름
        final List<String> formOpts = new ArrayList<>(); // 1.35 그 물음에서 고를 수 있는 것들 (글로 답할 물음이면 비어 있음)
        String offer = "";  // 1.35 '몇 시로 할까요?'에서 가장 가까운 시간 ('응'이면 이 시간으로)
        boolean redo;       // 1.35 신청 단추를 눌렀는데 앱이 더 할 것이 있다고 해서 신청서를 끝까지 다시 보는 중
        long okAt;          // 1.35 확인 카드에서 '약관 동의·예약하기·예약 확정'까지 한 번에 승인받은 때
        boolean fast;       // 1.35 기억해 둔 가게로 바로 연 것인지
        boolean listed;     // 1.36 마지막 단추를 누른 뒤 앱의 예약 목록에 그 예약이 들어간 것을 봄
        String open = "", shut = ""; // 1.36 예약 창까지 열린 앱 · 가게가 보이는데 못 연 앱 (그런 앱이 있으면 '전화로만 받아요'라고 하지 않는다)
        boolean own;        // 1.36 이 앱에서 끝낸 까닭을 폰이 화면에서 직접 봤는지 (PC 의 AI 가 지어낸 '전화 예약만 받아요'를 그대로 전하지 않게)
        boolean held;       // 1.36 지금 누르는 것이 자리만 잡고 신청서를 여는 단추인지 (CoachStep 이 그 창을 읽고 정함)
        CoachMemo.Spot like; // 1.35 지난번에 예약한 그 가게 (모르는 시간·인원을 '지난번처럼'으로 채울 때)
        final List<String> goods = new ArrayList<>(), goodsLine = new ArrayList<>(); // 1.47 여쭌 예약 상품의 이름 · 보여 드린 글
        final List<String> days = new ArrayList<>(); // 1.47 그 날은 안 되고 되는 날들 ('12월 28일')
        boolean goodsPay;   // 1.47 그 상품들이 돈을 먼저 내는 것인지
        String goodsApp = "", good = "", goodAt = ""; // 1.47 어느 앱에서 봤는지 · 고르신 상품과 그 가게
        String slim = "";   // 1.46 검색에 안 나와서 줄인 이름
        CoachStep.Mem mem = new CoachStep.Mem(); // 1.28 이 앱에서 어디까지 했는지 (앱을 열 때마다 새로)
        CoachCancel.Mem undo = new CoachCancel.Mem(); // 1.36 취소: 이 앱에서 어디까지 했는지
        final List<CoachCancel.Item> choices = new ArrayList<>(); // 1.36 '어느 예약을 취소할까요?'에 보여 드린 것
        final java.util.Map<String, String> picks = new java.util.LinkedHashMap<>(); // 1.44 앱 목록에서 고른 가게 → 고른 까닭
        String foundFor = ""; // 1.44 picks 를 고를 때의 날짜·시간·인원 (바뀌면 다시 고른다)
        String from = "";     // 1.44 앞 이야기에서 이어 쓴 것 (확인 카드에 보인다)
        String then = "";     // 1.44 취소한 다음 이어서 할 예약 ('취소하고 … 예약해 줘')
        boolean surely;     // 1.36 어느 앱의 예약인지 기록으로 아는 취소 (다른 앱은 보러 가지 않는다)

        /** 읽어 주는 가게: 문정동 「송도갈비」. */
        String spot() {
            return place.isEmpty() ? area : (area.isEmpty() || place.contains(area) ? "" : area + " ") + "「" + place + "」";
        }
    }

    // ---------- 말 읽기 ----------

    private static final Pattern MD = Pattern.compile("(\\d{1,2})\\s?월\\s?(\\d{1,2})\\s?일"), SLASH = Pattern.compile("(?<![\\d:])(\\d{1,2})[/.](\\d{1,2})(?![\\d:])"),
            DAY = Pattern.compile("(?<!\\d)(\\d{1,2})\\s?일(?!\\s?(뒤|후|전|식|인|정))"), AFTER = Pattern.compile("(\\d{1,2})\\s?일\\s?(뒤|후)"),
            WEEK = Pattern.compile("(이번\\s?주|다음\\s?주|담\\s?주|다다음\\s?주)?\\s?([월화수목금토일])요일");
    private static final Pattern TIME = Pattern.compile("(오전|아침|오후|점심|낮|저녁|밤)?\\s?(\\d{1,2})\\s?시\\s?(반|(\\d{1,2})\\s?분)?"),
            CLOCK = Pattern.compile("(오전|아침|오후|점심|낮|저녁|밤)?\\s?(\\d{1,2}):(\\d{2})");
    private static final Pattern PEOPLE = Pattern.compile("(\\d{1,2})\\s?(명|인)(?!분)"), PEOPLE_K = Pattern.compile("(두|세|네|다섯|여섯|일곱|여덟|아홉|열)\\s?명|(둘이|셋이|넷이)");
    private static final String FOODS = "고깃집|고기집|돼지갈비|소갈비|횟집|국밥|일식|한식|중식|중국집|양식|파스타|이탈리안|이자카야|술집|호프|카페|뷔페|오마카세|스시|초밥|삼겹살|갈비탕|갈비찜|닭갈비|갈비|한우|"
            + "소고기|돼지고기|치킨|샤브샤브|샤브|곱창|막창|족발|보쌈|해산물|한정식|스테이크|피자|쌀국수|태국음식|베트남음식|브런치|양꼬치|장어|냉면|칼국수|국수|감자탕|해장국|순대국|설렁탕|곰탕|찜닭|닭발|백숙|"
            + "오리고기|대게|조개구이|아구찜|해물탕|낙지|쭈꾸미|주꾸미|만두|라멘|우동|돈까스|돈가스|카레|마라탕|훠궈|딤섬|햄버거|버거|보리밥|쌈밥|비빔밥|두부|추어탕|매운탕|부대찌개|김치찌개|고기|회";
    private static final Pattern FOOD = Pattern.compile(FOODS.substring(0, FOODS.length() - 2)), // 낱말 속에서 찾을 때는 '회' 한 글자를 빼고 ('회관'·'회사')
            FOOD_TYPE = Pattern.compile("(" + FOODS + ")(집|맛집|전문점|요리|음식점|식당|당)?");
    /** 뒤에 '동·역·구'가 없어도 지역인 이름 (가게 이름과 가르려고). */
    private static final Pattern KNOWN_AREA = Pattern.compile("강남|홍대|성수|잠실|여의도|이태원|신촌|건대|종로|을지로|충무로|대학로|명동|압구정|청담|신사|논현|역삼|선릉|삼성|가로수길|한남|용산|마포|공덕|합정|망원|연남|상수|서초|교대|방배|"
            + "사당|이수|송파|문정|가락|방이|석촌|천호|강동|길동|하남|미사|위례|판교|분당|정자|서현|수내|미금|수지|광교|수원|인천|송도|부평|청라|일산|파주|김포|부천|광명|안양|평촌|과천|의정부|구리|남양주|다산|별내|노원|수유|"
            + "성북|혜화|광화문|시청|서촌|북촌|삼청|종각|동대문|왕십리|영등포|문래|목동|구로|가산|신림|서울|부산|해운대|광안리|서면|대구|동성로|대전|둔산|광주|상무|울산|세종|제주|서귀포|강릉|속초|춘천|천안|청주|전주|익산|여수|순천|포항|경주|창원|김해");
    private static final Pattern AREA_SUFFIX = Pattern.compile("[가-힣0-9]{1,8}(역|동|구|읍|면|구청|시청|로데오|거리|시장|신도시)");
    private static final Pattern GENERIC = Pattern.compile("식당|맛집|밥집|음식점|레스토랑|가게");
    private static final Pattern NOT_AREA = Pattern.compile("네이버|캐치|테이블|핸드폰|휴대폰|폰|앱|여기|거기|어디|식당|맛집|자비스|코치|가게|자리|시간|내가|너가|네가|우리|피씨|예약|추천", Pattern.CASE_INSENSITIVE);
    private static final Pattern NEAR = Pattern.compile("(근처|쪽|부근|주변|인근)(에|에서|으로|의)?");
    /** 가게 이름처럼 생긴 낱말: '송도갈비'·'골목식당'·'우래옥'. */
    private static final Pattern SHAPE = Pattern.compile(".{2,}(식당|반점|가든|회관|면옥|밥상|키친|다이닝|포차|주점|하우스|본가|명가|횟집|집|옥|각|관|본점|지점|점)");
    private static final Pattern RECO = Pattern.compile("추천|골라|아무\\s?(데|곳|식당|거나)|알아\\s?봐|맛집|괜찮은|맛있는|좋은\\s?(데|곳|식당|집)|유명한|분위기"),
            SOFT = Pattern.compile("알아서|(너|네|니|자비스|코치)가\\s?(직접\\s?)?(고르|고른|골라|정하|정한|정해|추천)|(?<![가-힣])다른\\s?(데|곳|가게|식당)"), // 1.44 가게 이름이 없을 때만 '골라 달라'는 뜻
            NO_RECO = Pattern.compile("추천\\s?(은|을|도)?\\s?(하지\\s?)?(말|필요|안\\s?해)");
    /** 가게 이름이 아닌 낱말 (낱말 전체가 맞을 때만). */
    private static final Pattern STOP_WORD = Pattern.compile("(예약|취소|추천|부탁|가능|검색|찾아|골라|알아봐|알아서|괜찮|맛있|유명|분위기|아무|잡아|바꿔|변경|신청|확인)[가-힣]*"
            + "|(식당|맛집|밥집|음식점|레스토랑|가게|집|곳|데|거|것|걸|자리|테이블|좌석|메뉴|술자리|회식|모임|식사|밥|생일|데이트|기념일|시간|날짜|인원|사람|날|때|핸드폰|휴대폰|폰|앱|어플|자비스|코치|찰스)(에서|에|으로|로|을|를|은|는|이|가|도|좀|용|이나|나|들)?"
            + "|(친구|가족|부모님|엄마|아빠|와이프|남편|아내|애들|아이들|아이|회사|팀원|팀|동료|손님|거래처|어른|직원|식구)(들)?(이랑|랑|하고|과|와|끼리|이|가|의|은|는)?"
            + "|해(줘|줘요|주세요|줄래|주라|달라|달라고|달라니까|봐|봐줘|라|요|서)?|할(게|게요|래|거야|까)?|하(고|자|게|는|려고)|줘|줘요|주세요|달라|달라고|봐줘|볼래|먹(게|고|으러|을|기|자|는|을래)|갈|가서|가려고|갈게|갈거야|거야|건데|인데|있는|있으면|되는|되면|돼|없으면|안|안되면|같은|대안[가-힣]*"
            + "|다시|또|계속|이어서|마저|있어|있어요|있다|있다고|있다니까|있잖아|있는데|있거든|맞아|맞는데|맞잖아|왜|분명|분명히|진짜|정말|아까|방금|말한|하던"
            + "|갈\\s?만한|먹을[가-힣]*|회식[가-힣]*|잘하는[가-힣]*|하나(만|로)?|한\\s?군데[가-힣]*|한\\s?곳[가-힣]*|가성비[가-힣]*|인기[가-힣]*|정(해|한|하는)[가-힣]*|고(른|르는|르고|르면)|받아서|이든|이든지|든지|새로|이번엔|이번에는|대신|괜찮으니까" // 1.44
            + "|좀|꼭|빨리|얼른|지금|바로|혹시|그냥|일단|제발|한번|정도|쯤|경|그럼|그러면|그리고|근데|아니|아니야|아니요|응|네|어|음|저기|말고|너가|네가|니가|내가|나|저|우리|저희|거기|여기|그|이|그\\s?중|중|수|다른|다음|후보|총|전부|다|모두|조용한|넓은|깨끗한|가까운|저렴한|싼|비싼|주차|편한|늦게|일찍|더|도|에|로|으로|을|를|은|는|가|좋은|둘이|셋이|넷이|시|분|명");

    /** 1.46 혼자 떨어진 말끝 (낱말 전체가 맞을 때만). */
    private static final Pattern TAIL = Pattern.compile("이야|야|이에요|예요|에요|이요|요|입니다|이라고|이라니까|라니까|말이야|말이에요|줄|수는|이서|이랑|있을까요?|있나요?|있니|될까요?|되나요?|되니|돼요?|됩니까|부탁이야|맞지|있지");

    private static final String[] KNUM = {"두", "세", "네", "다섯", "여섯", "일곱", "여덟", "아홉", "열"};

    /** 1.40 받아쓰기가 자주 틀리는 인원 ('네 명' → '내 명', '세 명' → '새 명', '1시에네 명' → '1시에 네 명'). */
    static String hear(String text) {
        String t = text == null ? "" : text.replaceAll("\\s+", " ").trim();
        t = t.replaceAll("(고짓|곡깃|곡기|고긱|고깆) ?(집|찝|짚)|고(깃|기)(찝|짚)|고깃 집", "고깃집").replaceAll("(?<![가-힣])(너|네|니)가(?=알아서|추천|골라|고른|고르|정해|정한)", "너가 "); // 1.44 '고짓집'·'너가알아서'
        return t.replaceAll("(시|분|반|날|일|에)(내|네|세|새|두|다섯|여섯|일곱|여덟)\\s?명", "$1 $2 명").replaceAll("(?<![가-힣])내\\s?명(?![가-힣]*[의함])", "네 명").replaceAll("(?<![가-힣])새\\s?명", "세 명");
    }

    private static final String[] HOURS = {"열두", "열한", "열", "아홉", "여덟", "일곱", "여섯", "다섯", "네", "세", "두", "한"}, SPANS = {"하루:1", "이틀:2", "사흘:3", "나흘:4", "닷새:5", "일주일:7", "한 ?주:7", "열흘:10", "보름:15", "두 ?주:14", "이 ?주일?:14", "2 ?주일?:14", "1 ?주일?:7"},
            TENS = {"십", "이십", "삼십", "사십", "오십"};
    private static final String DAY_WORD = "(오늘|내일|모레|글피|[월화수목금토일]요일|\\d{1,2} ?일|\\d{1,2} ?시( ?반)?|\\d{1,2} ?명)";

    /**
     * 1.46 날짜·시간·인원을 말하는 여러 가지 말을 읽을 수 있는 하나로 (기록 2026-12-23 23:54 '내일모레 7시'를 '내일' + 가게 이름 '모레'로 읽어 하루 이른 날짜로 '송도갈비 모레'를 찾아다님).
     * 가게 이름을 건드리지 않게, 혼자 떨어진 낱말이거나 뒤에 '뒤·시·명'이 붙은 것만 바꾼다.
     */
    static String plainWhen(String text) {
        String t = text.replaceAll("(내일|낼) ?모레", "모레").replaceAll("(?<![가-힣])낼(?=\\s|\\d|$)", "내일").replaceAll("([월화수목금토일])욜", "$1요일").replaceAll("(?<![가-힣])이번 ?(?=[월화수목금토일]요일)", "");
        for (String s : SPANS) {
            String[] p = s.split(":");
            t = t.replaceAll("(?<![가-힣0-9])" + p[0] + " ?(뒤|후|있다가|지나서)(에|로|으로)?(?![가-힣])", p[1] + "일 뒤");
        }
        t = t.replaceAll("(?<=\\d ?일 ?(뒤|후))(에|로|으로)(?![가-힣])", "");
        if (!MD.matcher(t).find()) t = t.replaceAll("(?<![가-힣])(크리스마스|성탄절) ?이브(날|에|때)?(?=\\s*(오전|오후|점심|저녁|낮|밤|\\d|에|$))", "12월 24일").replaceAll("(?<![가-힣])(크리스마스|성탄절)(날|에|때)?(?=\\s*(오전|오후|점심|저녁|낮|밤|\\d|에|$))", "12월 25일");
        for (int i = 0; i < HOURS.length; i++) {
            int n = 12 - i;
            t = t.replaceAll("(?<![가-힣])((?:오늘|내일|모레|요일|오전|아침|오후|점심|저녁|낮|밤)(?:에)?)?" + HOURS[i] + " ?시(?= ?(\\d|반(?![가-힣&&[^에으쯤]])|정각|쯤|경|에|로|으로|부터|이고|이요|요|[십이삼사오]+ ?분|\\s|$))", "$1 " + n + "시");
            t = t.replaceAll("(?<![가-힣])" + HOURS[i] + " ?(사람|분이서|분이요)(?![가-힣]*[의한])", n + "명");
            if (n > 10 || n == 1) t = t.replaceAll("(?<![가-힣])" + HOURS[i] + " ?명(?! ?더)", n + "명");
        }
        t = t.replaceAll("(?<![가-힣])스무 ?명", "20명").replaceAll("(\\d{1,2}) ?사람", "$1명");
        for (int i = 0; i < TENS.length; i++) t = t.replaceAll("(?<=\\d시) ?" + TENS[i] + " ?분", " " + (i + 1) * 10 + "분");
        t = t.replaceAll("(?<=\\d ?명|[두세네섯곱덟홉열] ?명)(이서|이랑|이고|씩|으로|이)(?![가-힣])", " ");
        String not = t.replaceAll("(?<![가-힣0-9])" + DAY_WORD + "(은|는|이|가|에)? ?(말고|아니고|아니라)", " "); // '내일 말고 모레'
        return not.replaceAll("\\s+", " ").trim();
    }

    /** 1.46 말끝을 뗀다: '문정점이야' → '문정점', '송도갈비라니까' → '송도갈비'. '밤이야' 같은 이름은 그대로. */
    private static final Pattern ENDING = Pattern.compile("^(.{2,}?)(이라니까요?|이라고요|이에요|이예요|입니다|이었어|이거든요?|인데요?|이요|이야|이지|라니까요?|라고요|예요|에요|거든요?|야|요)$");

    private static String said(String w) {
        Matcher m = ENDING.matcher(w);
        if (!m.matches()) return w;
        String b = m.group(1), e = m.group(2);
        boolean known = HAS_BRANCH.matcher(b).find() || shaped(b) || FOOD_TYPE.matcher(b).matches() || KNOWN_AREA.matcher(b).matches() || AREA_SUFFIX.matcher(b).matches();
        boolean full = batchim(b.charAt(b.length() - 1)) != 0, wants = e.startsWith("이") || e.startsWith("입") || e.startsWith("인");
        if (wants && !full && !e.startsWith("인") && !e.startsWith("입")) return w;
        return known || e.length() >= 3 && wants ? b : w;
    }

    /** 1.46 검색에 아무것도 안 나올 때, 이름 뒤에 잘못 붙은 듯한 낱말을 뺀 이름 ('송도갈비 호랑' → '송도갈비'). 뺄 것이 없으면 빈 글. 확인 카드에 그렇게 찾았다고 적힌다. */
    static String slim(Req r) {
        String[] w = brand(r).split(" ");
        if (r.cancel || r.reco || r.here || w.length < 2 || !shaped(w[0])) return "";
        int n = 1;
        while (n < w.length && (shaped(w[n]) || FOOD_TYPE.matcher(w[n]).matches() || HAS_BRANCH.matcher(w[n]).find() || KNOWN_AREA.matcher(w[n]).matches())) n++;
        for (int i = n; i < w.length; i++) if (HAS_BRANCH.matcher(w[i]).find()) return "";
        return n == w.length ? "" : String.join(" ", java.util.Arrays.copyOf(w, n));
    }

    private static final Pattern OTHER_TALK = Pattern.compile("(줘|주세요|해|하자|할까|할게|뭐|어때|적어|알려|열어|켜|꺼|가자|갈게|왔|봐|있|없|냐|니|까|요|다)$|알람|알림|일정|캘린더|달력|메모|배달|주문|배민|쿠팡|시켜|택시|버스|지하철|가는\\s?길|길\\s?찾|내비|전화|사진|약속|회의|미팅|병원|진료|미용실|호텔|기차|영화|유튜브|노래|뉴스");

    /**
     * 1.40 '예약' 말이 없어도 식당 예약인 말 (기록 19:31 '내일 1시에 네 명 문정갈비' → 배달앱을 열었음): 시간 + 인원(또는 날짜) + 가게 이름처럼 생긴 말뿐일 때만.
     * 가게를 찾은 뒤 확인 카드에서 승인하셔야 예약되는 것은 그대로다.
     */
    static boolean implied(String text, LocalDate today) {
        String t = hear(text).replaceAll("[.,!?~…]+$", "").trim();
        if (t.length() < 6 || t.length() > 60 || OTHER_TALK.matcher(t).find()) return false;
        Req q = parse(t, null, today);
        if (q.time.isEmpty() || q.date.isEmpty() && q.people == 0 || q.place.isEmpty() || q.reco) return false;
        String[] w = q.place.split(" ");
        boolean like = false;
        for (String x : w) like |= shaped(x);
        return like && w.length <= 3;
    }

    private static final Pattern WITH_TIME = Pattern.compile("예약|알람|알림|일정|캘린더|달력|메모|약속|타이머|깨워|기억|등록|추가|적어|저장|날씨|가는|출발|도착|회의|미팅|병원|기차|영화|버스|열차|비행기|명(?![가-힣])|\\d\\s?시");

    /** 1.40 앞에서 끊긴 말(head)에 이 말을 이어 붙일지: '내일 1시에' 뒤의 '유튜브 열어 줘'는 새 부탁이라 붙이지 않는다. */
    static boolean joins(String head, String next, LocalDate today) {
        if (!onlyWhen(head, today)) return true; // '갤러리 열어 가지고 …' (전과 같음)
        return onlyWhen(next, today) || implied(head + " " + next, today) || WITH_TIME.matcher(next).find() || !CoachTalk.order(next);
    }

    /** 1.40 날짜·시간·인원만 있고 무엇을 할지는 없는 말 ('내일 1시에 네 명') — 아직 말하는 중이라 시킬 수 없다. */
    static boolean onlyWhen(String text, LocalDate today) {
        String t = plainWhen(hear(text));
        if (t.isEmpty() || t.length() > 60) return false;
        Req q = parse(t, null, today);
        if (q.date.isEmpty() && q.time.isEmpty() && q.people == 0 || !q.place.isEmpty() || !q.area.isEmpty() || !q.food.isEmpty() || !q.app.isEmpty() || q.reco || q.room) return false;
        String rest = MD.matcher(t).replaceAll(" ").replaceAll("다다음\\s?날|글피|모레|내일|오늘|(오전|아침|오후|점심|낮|저녁|밤)", " ");
        rest = PEOPLE_K.matcher(PEOPLE.matcher(CLOCK.matcher(TIME.matcher(WEEK.matcher(rest).replaceAll(" ")).replaceAll(" ")).replaceAll(" ")).replaceAll(" ")).replaceAll(" ");
        return rest.replaceAll("(?<![가-힣])(에|으로|로|이|은|는|좀|음|어|그|저기)(?![가-힣])", " ").replaceAll("[\\s.,!?~…]+", "").isEmpty();
    }

    static Req parse(String text, Req prev, LocalDate today) {
        Req r = prev == null ? new Req() : prev;
        String heard = hear(text), t = plainWhen(heard);
        String rest = t;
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
        } else if ((m = WEEK.matcher(t)).find() && !(m.group(1) == null && DAY.matcher(t).find())) { // 1.46 '25일 금요일'은 25일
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
        if (d != null) {
            r.date = d.toString();
            rest = WEEK.matcher(AFTER.matcher(DAY.matcher(rest).replaceAll(" ")).replaceAll(" ")).replaceAll(" ").replaceAll("(?<![가-힣])(오늘|내일|모레)(은|는|로|에)?(?![가-힣])", " "); // 1.46 날짜를 두 번 말한 것이 가게 이름에 남지 않게
        }
        rest = rest.replaceAll("(?<![가-힣])((이번|다음|다다음|담) ?)?(주말|평일)(에|로|은|쯤)?(?![가-힣])|(?<![가-힣])(이번|다음|다다음|담) ?주(에|로|쯤)?(?![가-힣])", " "); // 요일이 없으면 날짜를 여쭌다
        // 시간
        String time = time(t);
        if (!time.isEmpty()) r.time = time;
        rest = CLOCK.matcher(TIME.matcher(rest).replaceAll(" ")).replaceAll(" ").replaceAll("(?<![가-힣])(오전|아침|오후|점심|낮|저녁|밤)(에|으로|때|시간|시간에|식사)?(?![가-힣])", " ");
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
        rest = rest.replaceAll("(캐치\\s?테이블|네이버\\s?(지도|예약)?|테이블링)(\\s?(앱|어플))?(에서(는|도)?|에다가?|에(는|도)?|으로|로|이나|이랑|랑)(?![가-힣])|캐치\\s?테이블|네이버\\s?(지도|예약)?|테이블링", " "); // 1.36 '캐치테이블에서 …'의 '에서'가 가게 이름에 남았다
        if (Pattern.compile("룸|단체석|프라이빗|개별실|별실").matcher(t).find()) r.room = true;
        rest = rest.replaceAll("(?<![가-힣])(룸|단체석|프라이빗|개별실|별실)(으로|로|이|에|에서|있는)?(?![가-힣])", " ");
        r.said = CoachPolicy.cut((r.said.isEmpty() ? "" : r.said + " / ") + heard, 200);
        words(r, t, rest, prev != null);
        return r;
    }

    /** 1.35 가게 이름보다 먼저 말한 지점 (기록 08:52: '문정역점 송도갈비'를 그대로 검색해 못 찾음). '백화점·음식점'은 아님. */
    private static final Pattern LEAD = Pattern.compile("본점|직영점|[가-힣0-9]{2,8}(역|동|구|사거리|입구|타운|타워|몰|시장)점|(" + KNOWN_AREA.pattern() + ")[가-힣0-9]{0,5}점");

    private static final Pattern STUCK = Pattern.compile("^(\\S{2,})((?:" + KNOWN_AREA.pattern() + ")[가-힣0-9]{0,5}점)$");

    /** 1.36 (영상 13:22 '송도갈비문정점') 붙여 말한 이름을 가게와 지점으로: '송도갈비 문정점'. 아는 동네 이름으로 끝날 때만. */
    static String apart(String name) {
        Matcher m = STUCK.matcher(name);
        return m.matches() ? m.group(1) + " " + m.group(2) : name;
    }

    /** 앞 글자의 받침: 0 없음, 1 ㄹ, 2 그 밖. */
    private static int batchim(char c) {
        if (c < '가' || c > '힣') return 0;
        int k = (c - '가') % 28;
        return k == 0 ? 0 : k == 8 ? 1 : 2;
    }

    /** 낱말 끝의 조사를 뗀다 — 문법에 맞을 때만 ('시골마을'의 '을', '송도'의 '도', '을지로'의 '로'는 이름이라 그대로). */
    private static String bare(String w) {
        w = said(w);
        for (String j : new String[]{"이라는", "라는", "이라고", "라고", "에서", "으로", "까지", "에", "을", "를", "은", "는", "로"}) {
            if (!w.endsWith(j) || w.length() - j.length() < 2) continue;
            int bt = batchim(w.charAt(w.length() - j.length() - 1));
            if (j.equals("으로") || j.equals("을") || j.equals("이라는") || j.equals("이라고")) {
                if (bt == 0) continue;
            } else if (j.equals("은")) {
                if (bt == 0 || w.length() < 4) continue;
            } else if (j.equals("를") || j.equals("라는") || j.equals("라고")) {
                if (bt != 0) continue;
            } else if (j.equals("는")) {
                if (bt != 0 || w.length() < 4) continue;
            } else if (j.equals("로")) {
                if (bt == 2 || KNOWN_AREA.matcher(w).matches()) continue;
            }
            return w.substring(0, w.length() - j.length());
        }
        return w;
    }

    private static boolean shaped(String w) {
        if (FOOD_TYPE.matcher(w).matches() || KNOWN_AREA.matcher(w).matches() || AREA_SUFFIX.matcher(w).matches()) return false;
        return SHAPE.matcher(w).matches() || w.length() >= 3 && FOOD.matcher(w).find();
    }

    /**
     * 남은 말에서 지역·음식·가게 이름을 낱말 단위로 가른다. 가게 이름 속의 음식 글자('송도갈비'의 갈비)는 이름의 일부다
     * (1.25 는 '갈비'만 떼어 내 가게 이름을 잃고 추천으로 넘어갔음 — 찰스님 "추천해 달라고도 안 했는데").
     */
    private static void words(Req r, String t, String rest, boolean follow) {
        Matcher q = Pattern.compile("「([^」]{2,40})」").matcher(t);
        if (q.find()) { // 후보에서 고름
            String was = r.place;
            r.place = q.group(1).trim();
            if (!r.place.equals(was)) {
                r.picked = false;
                r.asked.clear();
            }
            return;
        }
        boolean reco = RECO.matcher(t).find() && !NO_RECO.matcher(t).find();
        rest = rest.replaceAll("(?<![가-힣])((검색|찾|들어|열|골|눌|고르)[가-힣]{0,2} ?)?(가지고|갖고)(서)?(?![가-힣])", " ").replaceAll("(?<![가-힣])(어느 ?|무슨 ?)?지점(이|은|을|도|들|들이|으로)?( ?중(에|에서)?)?(?![가-힣])", " "); // 1.45 (기록 23:16 '봉피양 가지고 지점'을 가게 이름으로 검색)
        rest = rest.replaceAll("(?<![가-힣])다른\\s?(데|곳|가게|식당)(으로|로|에서|에|도|를|을|좀)?(?![가-힣])", " ").replaceAll("(?<=[가-힣]{2})(이든지|이든|든지|이나)(?=\\s)", " "); // 1.44 '다른데 너가알아서'가 가게 이름이 되었다 · '고깃집이든 횟집이든'
        if (follow && !r.place.isEmpty()) rest = rest.replaceAll(Pattern.quote(r.place) + "\\s?(은|는)?\\s?말고", " ");
        rest = rest.replaceAll("\\S+\\s말고|\\S+말고", " ").replaceAll("[^\\p{L}\\p{N}&' ]", " ").replaceAll("(태국|베트남)\\s음식", "$1음식").replaceAll("\\s+", " ").trim();
        String area = "", food = "", foodIn = "", maybe = "";
        List<String> name = new ArrayList<>();
        boolean strong = false; // 가게 이름이 틀림없어 보이는지 (이름처럼 생김·'몽탄으로 해 줘')
        String[] ws = rest.isEmpty() ? new String[0] : rest.split(" ");
        for (int i = 0; i < ws.length; i++) {
            String raw = ws[i], next = i + 1 < ws.length ? ws[i + 1] : "";
            if (STOP_WORD.matcher(raw).matches() || TAIL.matcher(raw).matches() || NEAR.matcher(raw).matches()) continue;
            Matcher at = Pattern.compile("(.{2,}?)(근처|쪽|부근|주변|인근)(에|에서|으로|의)?").matcher(raw);
            boolean near = at.matches() || NEAR.matcher(next).matches();
            String w = at.matches() ? at.group(1) : bare(raw);
            boolean placed = near || raw.endsWith("에서") || raw.endsWith("에있는") || raw.endsWith("에") && next.equals("있는");
            if (raw.endsWith("에있는")) w = raw.substring(0, raw.length() - 3);
            if (w.isEmpty() || STOP_WORD.matcher(w).matches()) continue;
            if (FOOD_TYPE.matcher(w).matches()) {
                String before = i == 0 ? "" : ws[i - 1];
                if (!reco && !name.isEmpty() && name.get(name.size() - 1).equals(before)) name.add(w); // '우래옥 냉면'
                else if (!reco && !area.isEmpty() && area.contains(" ") && area.endsWith(" " + before)) { // '문정동 송도 갈비' (받아쓰기가 이름을 띄어 씀)
                    name.add(before);
                    name.add(w);
                    area = area.substring(0, area.length() - before.length() - 1);
                    strong = true;
                } else {
                    food = w;
                    if (!reco && name.isEmpty() && KNOWN_AREA.matcher(before).matches()) maybe = before + w; // '송도 갈비' — 지역+음식일 수도, 가게 이름일 수도
                }
                if (foodIn.isEmpty()) foodIn = w;
                continue;
            }
            Matcher st = Pattern.compile("([가-힣]{2,}?(?:동|역))(.{2,})").matcher(w);
            if (!near && st.matches() && FOOD.matcher(st.group(2)).find()) { // 붙여 쓴 '문정동송도갈비'·'강남역고기집'
                area = area.isEmpty() ? st.group(1) : area + " " + st.group(1);
                w = st.group(2);
                if (FOOD_TYPE.matcher(w).matches()) {
                    food = foodIn = w;
                    continue;
                }
            }
            boolean sh = shaped(w), known = KNOWN_AREA.matcher(w).matches() || AREA_SUFFIX.matcher(w).matches();
            if (near || known || placed && !sh) {
                if (!NOT_AREA.matcher(w).find()) area = area.isEmpty() ? w : area + " " + w;
                continue;
            }
            if (NOT_AREA.matcher(w).matches()) continue;
            Matcher f = FOOD.matcher(w);
            if (sh && foodIn.isEmpty() && f.find()) foodIn = f.group();
            strong |= sh || raw.length() > w.length();
            name.add(w);
        }
        if (name.size() >= 2 && LEAD.matcher(name.get(0)).matches() && !HAS_BRANCH.matcher(name.get(name.size() - 1)).find()) name.add(name.remove(0)); // 1.35 '문정역점 송도갈비' → '송도갈비 문정역점'
        String nm = String.join(" ", name);
        if (nm.length() < 2 || nm.length() > 24) nm = "";
        String area0 = r.area, food0 = r.food, place0 = r.place;
        if (nm.isEmpty() && r.place.isEmpty() && SOFT.matcher(t).find() && !NO_RECO.matcher(t).find()) reco = true; // 1.44
        if (!area.isEmpty()) r.area = area;
        if (!nm.isEmpty() && reco && !(follow && strong)) { // 추천해 달라는 말 속의 낱말은 지역으로만 ('다산 식당 추천해서')
            if (r.area.isEmpty() && !strong && nm.length() <= 12) r.area = nm;
            nm = "";
        }
        if (!nm.isEmpty() && follow && !strong) { // 이어서 한 말의 모르는 낱말: 지역·가게를 물었을 때의 답으로만
            if (r.area.isEmpty() && r.place.isEmpty() && r.places.isEmpty()) r.area = nm;
            nm = "";
        }
        if (!nm.isEmpty()) r.place = apart(nm);
        else if (follow && !food.isEmpty()) r.place = ""; // '파스타로 바꿔 줘'
        if (!food.isEmpty() || r.food.isEmpty()) r.food = food.isEmpty() ? foodIn : food;
        if (follow && (!r.area.equals(area0) || !food.isEmpty() && !r.food.equals(food0))) r.places.clear();
        if (!maybe.isEmpty() || !follow || !r.place.isEmpty()) r.maybe = r.place.isEmpty() ? maybe : "";
        if (!r.place.equals(place0) || !r.area.equals(area0)) { // 가게나 지역을 바꿔 말함 → 지점은 다시 정한다
            r.picked = false;
            r.asked.clear();
            if (!r.place.isEmpty() && !r.place.equals(place0)) r.now = "";
        }
        r.reco = reco || follow && r.reco && !NO_RECO.matcher(t).find() && r.place.isEmpty();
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

    /** 1.44 가게를 골라 달라는 말인지 ('너가 추천하는 고깃집 찾아 달라고'·'다른 데로 예약해 줘'). */
    static boolean wantsPick(String text) {
        String t = hear(text);
        if (NO_RECO.matcher(t).find() || !(SOFT.matcher(t).find() || RECO.matcher(t).find())) return false;
        return parse(t, null, LocalDate.now()).place.isEmpty() && Pattern.compile("찾아|예약|잡아|골라|고른|알아서|(너|네|니)가").matcher(t).find()
                && (FOOD.matcher(t).find() || GENERIC.matcher(t).find() || Pattern.compile("다른|아무|(데|곳)(로|으로|를|을|에)?(?![가-힣])|예약").matcher(t).find());
    }

    /** 1.44 말한 지역, 없으면 말한 지점의 동네 ('백마김씨네 도곡본점' → 도곡). */
    static String areaOf(Req r) {
        if (!r.area.isEmpty()) return r.area;
        Matcher m = Pattern.compile("\\s([가-힣0-9]{2,8}점)$").matcher(r.place);
        String s = m.find() ? stem(m.group(1)) : "";
        return s.length() >= 2 && !s.matches("본|직영|.*점") ? s : "";
    }

    private static final Pattern GOES_ON = Pattern.compile("다른|다시|말고|대신|추천|알아서|골라|고른|그럼|그러면|이번엔|(너|네|니)가|아까|같은|바꿔");

    /** 1.44 바로 앞 예약 이야기(x)에서 말하지 않은 것을 이어 쓴다. 돌려주는 글은 확인 카드에 보일 말 (이어 쓴 것이 없으면 빈 글). on = 이어지는 말인 것이 틀림없음. */
    static String carry(Req r, Req x, String text, LocalDate today, boolean on) {
        if (x == null || r.cancel) return "";
        on |= GOES_ON.matcher(hear(text)).find();
        List<String> l = new ArrayList<>();
        String a = areaOf(x);
        if (r.place.isEmpty() && r.area.isEmpty() && !a.isEmpty()) {
            r.area = a;
            l.add(a);
        }
        if (on) {
            if (r.date.isEmpty() && !x.date.isEmpty() && !LocalDate.parse(x.date).isBefore(today)) {
                r.date = x.date;
                l.add("날짜");
            }
            if (r.time.isEmpty() && !x.time.isEmpty()) {
                r.time = x.time;
                l.add(clock(x.time));
            }
            if (r.people == 0 && x.people > 0) {
                r.people = x.people;
                l.add(x.people + "명");
            }
            if (r.place.isEmpty() && r.food.isEmpty() && x.place.isEmpty() && !x.food.isEmpty()) {
                r.food = x.food;
                l.add(x.food);
            }
        }
        return l.isEmpty() ? "" : "앞에서 말씀하신 대로: " + String.join("·", l);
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

    /** 1.35 '지난번 거기'·전에 예약한 가게면, 모르는 것을 물을 때 지난번 값을 같이 보인다 (없으면 빈 글). */
    static String lastTime(Req r) {
        CoachMemo.Spot s = r.like;
        if (s == null || !r.time.isEmpty() && r.people > 0 || s.time.isEmpty() || s.people <= 0) return "";
        return "지난번엔 " + clock(s.time) + " " + s.people + "명이었어요 — 같으면 '지난번처럼'" + (r.date.isEmpty() ? "에 날짜만 붙여" : "이라고") + " 말씀해 주세요.";
    }

    /** 지난번처럼: 말하지 않은 시간·인원을 지난번 것으로. */
    static void fillLast(Req r) {
        if (r.like == null) return;
        if (r.time.isEmpty()) r.time = r.like.time;
        if (r.people == 0) r.people = r.like.people;
    }

    /** '13:00' → '오후 1시', '19:30' → '오후 7시 30분'. */
    static String clock(String hm) {
        int h = Integer.parseInt(hm.substring(0, 2)), mi = Integer.parseInt(hm.substring(3));
        return (h < 12 ? "오전 " : "오후 ") + (h > 12 ? h - 12 : h == 0 ? 12 : h) + "시" + (mi == 0 ? "" : " " + mi + "분");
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
        return (p.isEmpty() ? "'" + query(r) + "'에서 고른 곳" : "「" + p + "」") + " " + when(r);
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
        return r.appLabel + " 앱에서 " + (named ? (r.area.isEmpty() || r.now.contains(r.area) ? "" : r.area + " ") + "'" + r.now + "' 식당을" : "'" + query(r) + "'(으)로 검색해 온라인 예약이 되는 식당을") + " 찾아 " + when(r) + "으로 예약 신청해 줘";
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
        if (r.now.isEmpty()) l.add("찰스님 말에 가게 이름이 있으면 그 가게만 고르기(추천 아님)" + (needBranch(r) ? ", 지점이 여럿이면 ask_user 로 '지점 선택: 지점이름들'" : "") + ". 이름이 없으면 지역·음식에 맞고 '예약' 표시가 있는 곳 중 평이 좋은 한 곳을 고르기.");
        else l.add("가게는 " + (r.area.isEmpty() || r.now.contains(r.area) ? "" : r.area + " ") + "'" + CoachPolicy.cut(r.now, 40) + "'만. 이름이 다른 가게로 바꾸지 말고, " + (needBranch(r) ? "지점이 여럿이거나 지역이 다르면 ask_user 로 '지점 선택: 지점이름들', " : "")
                + "없으면 ask_user 로 '예약불가: 가게를 못 찾음'. 전화 예약만 되면 '예약불가: 전화 예약만, 전화번호'.");
        l.add("그 시간이 마감이거나 인원이 안 되거나 예약 메뉴가 없으면(전화만) 다른 시간을 고르지 말고 ask_user 로 '예약불가: 이유, 가능한 다른 시간'.");
        l.add("결제·예약금·카드 화면이면 누르지 말고 ask_user 로 '결제 필요: 금액'. 로그인·본인 인증이면 ask_user 로 '로그인 필요'. 이름·전화번호는 입력하지 않기(저장된 값 사용).");
        l.add("마지막 예약 신청 버튼은 confirm_required=true. 광고·쿠폰·알림 창은 닫기. 예약 완료·신청됨 글이 보일 때만 done.");
        return l;
    }

    // ---------- 1.27 지점이 여럿이면 묻기 (찰스님 "파주교하점으로 예약해 달라고 안 했잖아 … 지점이 많으면 어느 지점으로 예약할까요? 물어봐야지") ----------

    /** 화면에서 읽은 가게 한 곳. suffix = 지점 글('파주교하점', 없으면 빈 글), region = 근처 글에서 읽은 지역. */
    static final class Branch {
        final String name, suffix, region;

        /** 1.29 이름이 비슷할 뿐 다른 가게 — 하나뿐이어도 저절로 고르지 않는다. */
        static Branch alike(String name) {
            return alike(name, "");
        }

        static Branch alike(String name, String region) {
            Branch b = new Branch(name, name, region);
            b.other = true;
            return b;
        }

        boolean other;

        Branch(String name, String suffix, String region) {
            this.name = name;
            this.suffix = suffix;
            this.region = region;
        }

        /** '다른 지점'이라고 한 곳을 기억하는 이름. */
        String key() {
            return suffix.isEmpty() ? label() : name;
        }

        String label() {
            return region.isEmpty() ? name : name + " (" + region + ")";
        }
    }

    static final String BRANCH = "branch", BRANCH_END = "❓ 지점 선택";
    static final int ASK_MAX = 6;
    private static final Pattern HAS_BRANCH = Pattern.compile("\\S(점|본관|신관|별관|직영)$");
    /** '점'으로 끝나지만 지점이 아닌 말 — 앞 글자만 보면 '문정점'·'광주점'까지 빠지므로 낱말 전체로 본다. */
    private static final Pattern NOT_BRANCH = Pattern.compile("(^|\\s)([가-힣]*(음식|전문|할인|백화|편의|대리|판매|취급|가맹|체인|프랜차이즈)|평|별|총|만|매|상|주|시|관|장|단|강|약|문제|득|정|리뷰|평균|최저|최고|신규|방문자|중|초|한|요|이|그|\\d+)점$");
    private static final Pattern REGION = Pattern.compile("(?:서울|경기|인천|부산|대구|대전|광주|울산|세종|강원|충북|충남|전북|전남|경북|경남|제주)(?:특별자치시|특별자치도|특별시|광역시|도|시)?\\s+[가-힣]{1,6}(?:시|구|군|읍|면)(?:\\s+[가-힣0-9]{1,8}(?:구|동|읍|면|리|가)(?![가-힣]))?"
            + "|[가-힣]{2,6}(?:구|시|군)\\s+[가-힣0-9]{1,8}(?:동|읍|면)(?![가-힣])");

    /** 1.34 네이버의 업종 이름 — 웹 화면에서는 가게 이름에 띄어쓰기 없이 붙어 읽힌다. */
    private static final String KINDS = "육류|고기요리|한식|한정식|백반|가정식|국밥|국수|칼국수|만두|냉면|곰탕|설렁탕|갈비탕|해장국|감자탕|순대|순댓국|족발|보쌈|곱창|막창|대창|양|닭갈비|닭요리|치킨|닭강정|찜닭|삼계탕|백숙|오리요리|소고기구이|돼지고기구이|양갈비|양꼬치"
            + "|해물|생선요리|생선회|조개요리|장어|먹장어요리|게요리|대게요리|낙지요리|주꾸미요리|아귀찜|해물찜|복어요리|추어탕|찌개|전골|두부요리|쌈밥|보리밥|비빔밥|죽|분식|종합분식|떡볶이|김밥|도시락|컵밥|일식당|일식|초밥|롤|우동|소바|일본식라면|덮밥|돈가스|이자카야|샤브샤브|철판요리|카레"
            + "|중식당|중식|마라탕|딤섬|양식|이탈리아음식|스파게티|파스타전문|피자|스테이크|립|프랑스음식|스페인음식|햄버거|샌드위치|패밀리레스토랑|뷔페|한식뷔페|고기뷔페|해산물뷔페|브런치|브런치카페|카페|디저트|베이커리|베트남음식|태국음식|인도음식|멕시코|남미음식|아시아음식|터키음식|퓨전음식"
            + "|요리주점|포장마차|맥주|호프|와인|바\\(BAR\\)|술집|전통|민속주점|야식|기사식당|음식점|다이닝바|채식|샐러드뷔페|샐러드|토스트|도넛|아이스크림|차|과일|주스전문점|푸드코트|향토음식|이북음식|사철|영양탕|매운탕|전|빈대떡";
    private static final Pattern GLUED = Pattern.compile("^(.{2,40}?(?:점|본관|신관|별관|직영))((?:" + KINDS + ")(?:[,·/](?:" + KINDS + "))*)$"),
            GLUED2 = Pattern.compile("^(.{2,40}?)((?:" + KINDS + ")(?:[,·/](?:" + KINDS + "))+)$"); // 지점 이름이 없으면 업종이 둘 이상('육류,고기요리')일 때만 — '한일식당'을 자르지 않게

    /** 1.34 (찰스님 기록 08:22: '송도갈비 문정역점육류,고기요리'가 보이는데 '문정역에는 없다'고 함) {가게 이름, 업종}. 붙은 것이 없으면 null. */
    static String[] unglue(String s) {
        String t = s == null ? "" : s.replaceAll("[\\u200b-\\u200f\\u2060-\\u206f]", "").replaceAll("\\s+", " ").trim();
        if (t.length() < 4 || t.length() > 80) return null;
        Matcher m = GLUED.matcher(t);
        if (!m.matches() && !(m = GLUED2.matcher(t)).matches()) return null;
        return new String[]{m.group(1).trim(), m.group(2)};
    }

    /** 1.34 검색창에 남은 '찾은 말'은 가게가 아니다 — 처음 나오는 똑같은 글 하나를 뺀다 (가게 화면의 제목은 그 뒤에 또 나온다). */
    static List<String> noQuery(List<String> lines, String query) {
        List<String> out = new ArrayList<>(lines);
        String q = query == null ? "" : query.replaceAll("\\s+", " ").trim();
        for (int i = 0; i < out.size() && !q.isEmpty(); i++) if (out.get(i).replaceAll("\\s+", " ").trim().equals(q)) {
            out.remove(i);
            break;
        }
        return out;
    }

    /** 1.34 가게 줄의 지점이 말한 곳인지. 지점을 아직 안 정했을 때 엉뚱한 지점을 누르지 않게 (지점 글이 없으면 그대로 됨). */
    static boolean fits(Req r, String line) {
        if (!needBranch(r)) return true;
        List<Branch> l = branches(brand(r), java.util.Collections.singletonList(line));
        return l.isEmpty() || l.get(0).suffix.isEmpty() || near(areas(r), l.get(0));
    }

    /** 1.34 말한 지역의 지점이 안 보일 때 한 번 더 찾을 말: '문정역' + '송도갈비' → '송도갈비 문정역점'. 없으면 빈 글. */
    static String areaQuery(Req r) {
        String[] as = areas(r);
        String b = brand(r);
        if (as.length == 0 || b.isEmpty() || r.picked) return "";
        String a = as[as.length - 1];
        return b + " " + (a.endsWith("역") ? a : stem(a)) + "점";
    }

    /** 1.34 본 곳들 가운데 말한 지역의 지점이 하나도 없는지. */
    static boolean areaMiss(Req r, List<Branch> l) {
        String[] as = areas(r);
        if (as.length == 0) return false;
        for (Branch b : l) if (!b.other && near(as, b)) return false;
        return true;
    }

    /** 지점을 정해야 하는 가게 이름 (없으면 빈 글). */
    static String brand(Req r) {
        return !r.now.isEmpty() ? r.now : !r.place.isEmpty() ? r.place : r.maybe;
    }

    /** 가게 이름만 말하고 지점은 아직 안 정해졌는지. 추천해 달라고 한 것은 고르는 것까지 맡긴 것이라 묻지 않는다. */
    static boolean needBranch(Req r) {
        String b = brand(r);
        return !r.cancel && !r.picked && !r.here && !r.reco && b.length() >= 2 && !HAS_BRANCH.matcher(b).find();
    }

    private static String region(String line) {
        Matcher m = REGION.matcher(line);
        if (m.find()) return m.group().replaceAll("\\s+", " ").replaceAll("(특별시|광역시|특별자치시|특별자치도)", "").trim();
        String first = line.trim().split("[/·,\\s]")[0];
        return line.trim().length() <= 14 && KNOWN_AREA.matcher(first).matches() && line.trim().matches("[가-힣]{2,6}([/·,\\s]+[가-힣]{2,6}){0,2}") ? line.trim() : "";
    }

    /**
     * 화면 글(위에서 아래로)에서 그 이름의 가게들을 읽는다. 글이 가게 이름으로 시작할 때만, '송도갈비탕'처럼 이어지는 다른 말은 아님.
     * 지점 글이 없는 같은 이름은 지역을 읽은 것만(검색창·제목의 글자일 수 있다).
     */
    static List<Branch> branches(String brand, List<String> lines) {
        List<Branch> out = new ArrayList<>();
        String b = brand == null ? "" : brand.replaceAll("\\s+", "");
        if (b.length() < 2 || lines == null) return out;
        StringBuilder rx = new StringBuilder("^[^가-힣A-Za-z0-9]{0,4}(?:\\d{1,2}[.)]\\s*|광고\\s*)?");
        for (int i = 0; i < b.length(); i++) rx.append(i == 0 ? "" : "\\s*").append(Pattern.quote(b.substring(i, i + 1)));
        Pattern head = Pattern.compile(rx.toString(), Pattern.CASE_INSENSITIVE);
        Pattern whole = Pattern.compile("^(?:\\s+|\\s*[(\\[])\\s*([가-힣A-Za-z0-9]{1,10}\\s[가-힣A-Za-z0-9]{0,10}(?:점|본관|신관|별관))\\s*[)\\]]?\\s*$"),
                one = Pattern.compile("^\\s*[(\\[]?\\s*([가-힣A-Za-z0-9]{1,14}(?:점|본관|신관|별관|직영))(?![가-힣A-Za-z0-9])");
        List<int[]> at = new ArrayList<>();
        List<String> sfx = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            String t = lines.get(i) == null ? "" : lines.get(i).replaceAll("[\\u200b-\\u200f\\u2060-\\u206f]", "").replaceAll("\\s+", " ").trim();
            String[] un = unglue(t); // 1.34 '송도갈비 문정역점육류,고기요리' → '송도갈비 문정역점 · 육류,고기요리'
            if (un != null) t = un[0] + " · " + un[1];
            Matcher h = head.matcher(t);
            if (!h.find()) continue;
            String rest = t.substring(h.end());
            Matcher m = whole.matcher(rest);
            boolean ok = m.find();
            if (!ok) ok = (m = one.matcher(rest)).find();
            if (ok && rest.matches("^[가-힣A-Za-z0-9].*") && !m.group(1).matches("(본|직영)점|직영") && !KNOWN_AREA.matcher(m.group(1)).lookingAt() && !m.group(1).matches("[가-힣]{2,6}(역|동)점")) continue; // 붙여 쓴 '송도갈비탕본점'은 다른 가게
            if (ok && !NOT_BRANCH.matcher(m.group(1)).find()) {
                at.add(new int[]{i, h.end() + m.end()});
                sfx.add(m.group(1).trim());
            } else if (rest.isEmpty() || rest.matches("\\s*[,|·(\\[].*")) {
                at.add(new int[]{i, h.end()});
                sfx.add("");
            }
        }
        for (int k = 0; k < at.size(); k++) {
            int i = at.get(k)[0], end = k + 1 < at.size() ? at.get(k + 1)[0] : lines.size();
            String own = lines.get(i).replaceAll("\\s+", " ").trim();
            String rg = region(own.substring(Math.min(own.length(), at.get(k)[1])));
            for (int j = i + 1; j < end && j <= i + 12 && rg.isEmpty(); j++) rg = lines.get(j) == null ? "" : region(lines.get(j));
            add(out, new Branch((brand.trim() + " " + sfx.get(k)).trim(), sfx.get(k), rg));
        }
        List<Branch> l = new ArrayList<>();
        for (Branch x : out) if (!x.suffix.isEmpty() || !x.region.isEmpty()) l.add(x);
        return l;
    }

    private static boolean same(Branch a, Branch b) {
        return a.suffix.replace(" ", "").equals(b.suffix.replace(" ", "")) && (!a.suffix.isEmpty() || a.region.isEmpty() || b.region.isEmpty() || a.region.startsWith(b.region) || b.region.startsWith(a.region));
    }

    /** 같은 곳이면 합치고(지역을 아는 쪽), 아니면 더한다. */
    static void add(List<Branch> l, Branch b) {
        for (int i = 0; i < l.size(); i++) {
            if (!same(l.get(i), b)) continue;
            if (l.get(i).region.length() < b.region.length()) l.set(i, b);
            return;
        }
        l.add(b);
    }

    /** 말한 지역(가게 이름의 일부인 말은 빼고). */
    private static String[] areas(Req r) {
        String a = r.area;
        if (r.now.isEmpty() && r.place.isEmpty() && !r.maybe.isEmpty()) a = a.contains(" ") ? a.substring(0, a.lastIndexOf(' ')) : "";
        return a.trim().isEmpty() ? new String[0] : a.trim().split("\\s+");
    }

    private static boolean near(String[] areas, Branch b) {
        for (String w : areas) {
            String stem = w.length() >= 3 ? w.replaceAll("(역|동|구|읍|면|시|군)$", "") : w;
            if (stem.length() >= 2 && (b.suffix.replace(" ", "").contains(stem) || b.region.contains(stem))) return true;
        }
        return false;
    }

    /** 본 곳들에서 바로 정할 수 있으면 그곳 하나, 물어야 하면 물을 곳들(하나여도 말하지 않은 지점이면 묻는다), 아직 모르면 빈 목록. auto[0] = 바로 정함. */
    static List<Branch> choose(Req r, List<Branch> l, boolean[] auto) {
        auto[0] = false;
        String[] as = areas(r);
        List<Branch> hit = new ArrayList<>();
        for (Branch b : l) if (!b.other && near(as, b)) hit.add(b);
        if (as.length > 0 && !hit.isEmpty()) {
            auto[0] = hit.size() == 1;
            return hit;
        }
        if (as.length == 0 && l.size() == 1 && !l.get(0).other && l.get(0).suffix.isEmpty()) auto[0] = true; // 그 이름의 가게가 한 곳뿐
        return new ArrayList<>(l);
    }

    // ---------- 1.31 하던 예약을 이어서 하는 말 (찰스님 기록 23:42 '다시 찾아 있어 문정역점') ----------

    /** 지점을 뗀 가게 이름: '송도갈비 문정역점' → '송도갈비'. */
    static String base(Req r) {
        String b = r.place.isEmpty() ? r.maybe : r.place;
        return b.replaceAll("\\s+\\S*(점|본관|신관|별관|직영)$", "").trim();
    }

    static String stem(String w) {
        String s = w.replaceAll("(?<=[가-힣]{2})본점$", "").replaceAll("(직영점|지점|점)$", ""); // 1.43 '도곡본점' → 도곡 (기록 21:08:50: '도곡본 백마김씨네'로 검색함)
        return s.length() >= 3 ? s.replaceAll("(역|동|구|읍|면|시|군)$", "") : s;
    }

    static final String AGAIN = "again", CHANGED = "changed";

    /** 이어서 한 말을 하던 예약에 반영한다. AGAIN = 같은 곳을 더 넓게 다시 찾기, CHANGED = 바뀐 것이 있음. */
    private static final Pattern SEAT = Pattern.compile("(홀|룸|바|방|테라스|창가|야외|개별 ?룸)(자리|석)?(으로|로|요)?");

    static String follow(String text, Req r, LocalDate today) {
        String core = plainWhen(CoachTalk.core(text)), base = base(r);
        Req t = parse(core, null, today); // 날짜·시간·인원은 이 말에서 읽은 것만
        boolean when = !t.date.isEmpty() || !t.time.isEmpty() || t.people > 0;
        String[] bw = base.split(" ");
        if (bw.length > 1 && r.known.isEmpty() && !r.picked && !t.place.isEmpty() && !core.contains(base) && shaped(bw[0]) && (t.place + " ").startsWith(bw[0] + " ")) { // 1.46 (기록 23:55:53 '송도갈비 모레'를 못 찾자 '송도갈비 문정'이라고 바로잡으심 → 잘못 알아들은 이름을 또 검색함)
            boolean junk = true;
            for (int i = 1; i < bw.length; i++) junk &= !core.contains(bw[i]) && !shaped(bw[i]) && !FOOD_TYPE.matcher(bw[i]).matches();
            if (junk) {
                r.place = r.now = r.maybe = "";
                parse(core, r, today);
                return CHANGED;
            }
        }
        String rest = core;
        for (String w : base.split(" ")) rest = rest.replace(w, " ");
        if (!base.isEmpty()) rest = rest.replace(base, " ");
        rest = rest.replaceAll("캐치\\s?테이블|네이버\\s?(지도|예약)?", " ").replaceAll("\\s+", " ").trim();
        List<String> ws = new ArrayList<>();
        for (String w : rest.split(" ")) {
            String b = bare(w);
            if (SEAT.matcher(w).matches()) continue; // 1.32 '테이블 타입 선택'에서 물은 답 ('홀로 해 줘')
            if (!b.isEmpty() && !TAIL.matcher(w).matches() && !STOP_WORD.matcher(b).matches() && !STOP_WORD.matcher(w).matches()) ws.add(b);
        }
        if (!t.app.isEmpty()) r.app = t.app;
        if (ws.isEmpty() && !when) {
            r.said = CoachPolicy.cut(r.said + " / " + text, 200);
            return AGAIN;
        }
        boolean branchy = !base.isEmpty() && !ws.isEmpty() && !when && !RECO.matcher(core).find();
        for (String w : ws) branchy &= HAS_BRANCH.matcher(w).find() && !NOT_BRANCH.matcher(w).find() || KNOWN_AREA.matcher(w).matches() || AREA_SUFFIX.matcher(w).matches();
        if (branchy && !core.contains("말고")) {
            r.said = CoachPolicy.cut(r.said + " / " + text, 200);
            String key = String.join(" ", ws);
            if (!r.picked && !r.area.isEmpty() && !HAS_BRANCH.matcher(key).find() && stem(key.replace(" ", "")).equals(stem(r.area.replace(" ", "")))) return AGAIN; // 1.34 (기록 08:22:39 '문정역에 있어') 이미 말한 그 지역 = '거기 있다니까'
            if (r.picked && r.place.replace(" ", "").contains(stem(ws.get(0)))) return AGAIN; // 지금 찾던 바로 그 지점 = '거기 있다니까'
            int k = pickBranch(key, r.known);
            if (k >= 0) {
                take(r, r.known.get(k));
                return CHANGED;
            }
            r.place = HAS_BRANCH.matcher(key).find() ? base + " " + key : base;
            r.area = HAS_BRANCH.matcher(key).find() ? "" : key;
            r.picked = HAS_BRANCH.matcher(key).find();
            r.maybe = "";
            r.now = "";
            r.asked.clear();
            r.places.clear();
            return CHANGED;
        }
        parse(core, r, today);
        return CHANGED;
    }

    /** 이 말이 하던 예약의 가게·본 지점을 가리키는지 ('거기 화면에서 문정송도갈비 눌러'처럼 다른 낱말이 섞여도). */
    static boolean mentions(Req r, String text) {
        String n = text.replace(" ", ""), b = base(r).replace(" ", "");
        if (b.length() >= 2 && n.contains(b)) return true;
        for (List<Branch> l : java.util.Arrays.asList(r.asked, r.known)) for (Branch x : l) if (n.contains((x.other ? x.name : x.suffix).replace(" ", "")) && x.name.length() > 2 && !(x.other ? x.name : x.suffix).isEmpty()) return true;
        return false;
    }

    /** 1.53 (기록 00:00:16) '몇 시로 할까요? (응이면 가장 가까운 12:30)'에 '응 예약 돼'·'응 그걸로 해 줘'. */
    static boolean takes(String text) {
        return CoachPc.yes(text) || text != null && text.trim().matches("^(응+|어+|네+|넵|예|그래|좋아)(?=[\\s,.]|$)[\\s,.]*((그걸로|그\\s?시간(으로|에)?|그렇게|그거|예약|돼|되지|될까|가능해|잡아|해|해\\s?줘|줘|부탁해)[\\s,.!~?]*)*$");
    }

    /** 날짜·시간·인원·예약을 말하는지 (이미 신청한 예약을 바꾸려는 말). */
    static boolean touches(String text, LocalDate today) {
        Req t = parse(text, null, today);
        return !t.date.isEmpty() || !t.time.isEmpty() || t.people > 0 || text.contains("예약");
    }

    /** 예약이 아니라 그 가게에 대해 묻거나 다른 일을 시키는 말. */
    static boolean aside(String text) {
        return text.matches(".*(길\\s?찾|위치|가는\\s?길|메뉴|리뷰|후기|영업\\s?시간|몇\\s?시까지|주차|보내|지도에서\\s?보여).*");
    }

    /** 결과가 없을 때 차례로 찾을 말: '송도갈비 문정역점' → '문정 송도갈비' → '송도갈비'. */
    static List<String> queries(String q) {
        List<String> out = new ArrayList<>();
        Matcher m = Pattern.compile("^(.+?)\\s+(\\S*(?:점|본관|신관|별관|직영))$").matcher(q == null ? "" : q.trim());
        if (!m.matches()) return out;
        String s = stem(m.group(2));
        if (s.length() >= 2 && !s.matches("본|직영|본관|신관|별관")) out.add(s + " " + m.group(1));
        out.add(m.group(1));
        return out;
    }

    /**
     * 1.36 캐치테이블에서 찾을 말들, 잘 나오는 것부터. 사이트에서 잰 것(2026-12-23): '문정역 송도갈비'는 14초가 걸리고 다른 가게가 먼저 나오는데
     * '문정 송도갈비'·'송도갈비 문정'은 6~7초에 그 가게가 맨 위. (기록 12:51:38: 첫 말로만 찾다가 못 열고 "전화로만 받아요"라고 잘못 알려 드림)
     */
    static List<String> catchWords(Req r, String place) {
        java.util.LinkedHashSet<String> out = new java.util.LinkedHashSet<>();
        String p = place == null ? "" : place.trim(), name = p, spot = "";
        if (p.isEmpty()) return new ArrayList<>();
        Matcher m = Pattern.compile("^(.+?)\\s+(\\S*(?:점|본관|신관|별관|직영))$").matcher(p);
        if (m.matches()) {
            name = m.group(1);
            spot = stem(m.group(2));
        } else if (!r.area.isEmpty()) {
            String[] a = r.area.trim().split("\\s+");
            spot = stem(a[a.length - 1]);
        }
        if (spot.length() >= 2 && !spot.matches("본|직영|본관|신관|별관") && !name.replace(" ", "").contains(spot)) {
            out.add(spot + " " + name);
            out.add(name + " " + spot);
        }
        out.add((r.area.isEmpty() || p.contains(r.area) || r.places.size() > 1 ? "" : r.area + " ") + p);
        out.add(name);
        return new ArrayList<>(out);
    }

    /** 찾던 지점·지역과 가까운 이름이 먼저 오게 ('문정역점'을 찾는데 '문정송도갈비'가 '송도갈비 송파가락점'보다 먼저). */
    static void rank(Req r, List<Branch> l) {
        List<String> k = new ArrayList<>();
        Matcher m = HAS_BRANCH.matcher(r.now.isEmpty() ? r.place : r.now);
        if (m.find()) k.add(stem((r.now.isEmpty() ? r.place : r.now).replaceAll("^.*\\s", "")));
        for (String a : r.area.split("\\s+")) if (a.length() >= 2) k.add(stem(a));
        l.sort((a, b) -> hits(b, k) - hits(a, k));
    }

    private static int hits(Branch b, List<String> k) {
        int n = 0;
        for (String s : k) if (s.length() >= 2 && (b.name + " " + b.region).contains(s)) n++;
        return n;
    }

    /** 찾는 지점·지역의 줄기 말: '송도갈비 문정역점' → 문정. */
    private static List<String> keys(Req r) {
        List<String> k = new ArrayList<>();
        String n = r.now.isEmpty() ? r.place : r.now;
        if (HAS_BRANCH.matcher(n).find() && n.contains(" ")) k.add(stem(n.replaceAll("^.*\\s", "")));
        for (String a : areas(r)) k.add(stem(a));
        k.removeIf(x -> x.length() < 2 || x.matches("본|직영|본관|신관|별관"));
        return k;
    }

    /**
     * 1.35 (기록 08:53:00: 찾던 '문정송도갈비'가 보이는데 4분을 헤맴) 이름이 비슷한 곳들 가운데 말한 동네의 그 가게가 딱 하나면 그곳.
     * '송도갈비 문정역점' ↔ '문정송도갈비'처럼 가게 이름에 동네 말만 더 붙었을 때만. 둘 이상이거나 애매하면 null (묻는다). 고른 이름은 확인 카드에 보인다.
     */
    static Branch sure(Req r, List<Branch> l) {
        Branch hit = null;
        int twins = 0;
        for (Branch x : l) if (CoachMemo.same(brand(r), x.name)) { // '문정송도갈비'라고 하셨는데 이 앱에는 '송도갈비 문정역점'
            hit = x;
            twins++;
        }
        if (twins == 1) return hit;
        hit = null;
        String b = base(r).replace(" ", "");
        List<String> k = keys(r);
        if (b.length() < 3 || k.isEmpty()) return null;
        for (Branch x : l) {
            String n = x.name.replaceAll("[\\s·()\\[\\]]", ""), rest = n.replace(b, "");
            if (!n.contains(b)) continue;
            boolean in = false, only = rest.isEmpty();
            for (String s : k) {
                in |= rest.contains(s) || x.region.contains(s);
                only |= rest.matches(Pattern.quote(s) + "(역|동|구|로|시장|법조타운)?(직영|본)?점?");
            }
            if (!in || !only) continue;
            if (hit != null) return null;
            hit = x;
        }
        return hit;
    }

    /** 1.35 비슷한 이름의 그 가게로 정한다. 찰스님이 말한 이름(place)은 그대로 두고 지금 앱에서 찾을 이름만 바꾼다 (다른 앱에서는 처음 이름으로 찾게). */
    static void settle(Req r, Branch b, String app) {
        r.note = b.name.replace(" ", "").equals(brand(r).replace(" ", "")) ? "" : "말씀하신 '" + brand(r) + "'은(는) " + app + "에 '" + b.name + "'" + (b.region.isEmpty() ? "" : " (" + b.region + ")") + "(으)로 나와 있어요.";
        r.now = b.name;
        r.here = true;
        r.asked.clear();
    }

    /** 확인한 것 적기·읽기. */
    static String fact(String place, String kind) {
        return place.replace(" ", "") + "|" + kind;
    }

    /** 지점을 정한다. */
    static void take(Req r, Branch b) {
        r.place = b.name;
        r.area = b.suffix.isEmpty() ? b.region : "";
        r.maybe = "";
        r.now = "";
        r.picked = true;
        r.asked.clear();
        r.places.clear();
    }

    /** 1.36 끝내 못 했을 때의 첫 줄: 예약 창이 열린 앱이 있었으면 '전화로만 받아요'가 아니다. */
    static String failHead(Req r) {
        if (r.place.isEmpty()) return when(r) + "으로 예약되는 곳을 찾지 못했어요. 예약하지 않았어요.";
        if (!r.open.isEmpty()) return r.spot() + " " + when(r) + " — " + r.open + "에서 예약을 받는 곳인데 끝까지 하지 못했어요. 예약하지 않았어요.";
        if (!r.shut.isEmpty()) return r.spot() + " " + when(r) + " — " + r.shut + "에 그 가게가 보이는데 눌러도 열리지 않아서 확인하지 못했어요. 예약하지 않았어요.";
        if (!r.facts.isEmpty() && !r.tel.isEmpty()) return r.spot() + "은(는) 앱 예약이 안 되고 전화로만 예약을 받아요. 아래 번호를 누르시거나 '전화해 줘'라고 하세요.\n원하신 것: " + when(r);
        return r.spot() + " " + when(r) + " — 앱에서 예약하지 못했어요.";
    }

    // ---------- 1.47 예약 상품을 여쭙기 ----------

    static void offerGoods(Req r, List<CoachStep.Good> l, boolean pay) {
        r.goods.clear();
        r.goodsLine.clear();
        r.goodsPay = pay;
        r.goodsApp = r.appLabel;
        for (CoachStep.Good g : l) if (!g.title.isEmpty() && r.goods.size() < ASK_MAX && !r.goods.contains(g.title)) {
            r.goods.add(g.title);
            r.goodsLine.add(g.label());
        }
    }

    /** '12. 28.' → '12월 28일'. */
    static String day(String d) {
        Matcher m = Pattern.compile("(\\d{1,2})\\D+(\\d{1,2})").matcher(d);
        return m.find() ? m.group(1) + "월 " + m.group(2) + "일" : d;
    }

    static String askGoods(Req r) {
        StringBuilder b = new StringBuilder((r.spot() + " " + when(r)).trim());
        b.append(r.goodsPay ? "\n" + r.goodsApp + "에는 돈을 먼저 내는(선결제) 예약만 있어요." : "\n" + r.goodsApp + "에 예약 상품이 여러 개예요. 어느 것으로 할까요?");
        for (int i = 0; i < r.goodsLine.size(); i++) b.append("\n").append(i + 1).append(". ").append(r.goodsLine.get(i));
        return b.append(r.goodsPay ? "\n" + (r.goods.size() == 1 ? "'그걸로 해 줘'" : "'1번으로 해 줘'") + "라고 하시면 날짜·인원·시간까지 골라 드릴게요. 결제는 제가 하지 않고 직접 하셔야 해요." : "\n'1번'이나 상품 이름으로 말해 주세요.").toString();
    }

    /** 여쭌 상품 가운데 어느 것인지. -1 = 고르는 말이 아님, -2 = 어느 것인지 모르겠음(다시 여쭙기). */
    static int pickGood(String text, Req r) {
        String t = text == null ? "" : text.replaceAll("\\s+", " ").trim();
        if (r.goods.isEmpty() || t.isEmpty() || t.length() > 60 || CoachPc.no(t) || t.contains("말고")) return -1;
        int hit = -1, best = 0;
        for (int i = 0; i < r.goods.size(); i++) {
            int sc = 0;
            for (String w : r.goods.get(i).split("[\\s,()\\[\\]/·+]+")) if (w.length() >= 2 && t.replace(" ", "").contains(w) && !w.matches("예약|방문|상품") && !r.place.contains(w)) sc += w.length();
            if (sc > best) {
                best = sc;
                hit = i;
            } else if (sc == best && sc > 0) hit = -2;
        }
        Matcher m = Pattern.compile("(\\d{1,2}) ?(번|번째|째)").matcher(t);
        int k = m.find() ? Integer.parseInt(m.group(1)) : t.matches("(첫 ?번째|첫째|맨 ?위|제일 ?위|처음).*") ? 1 : t.matches("(두 ?번째|둘째).*") ? 2 : t.matches("(세 ?번째|셋째).*") ? 3 : t.matches("(네 ?번째|넷째).*") ? 4 : t.matches("(마지막|맨 ?아래).*") ? r.goods.size() : 0;
        if (k >= 1 && k <= r.goods.size()) return k - 1;
        if (hit >= 0) return hit;
        boolean ok = CoachPc.yes(t) || t.matches("(그럼 |그래 |응 |네 )?(그걸로|그거로|그거|이걸로|이거로|선결제(로|라도|도)?|결제(는|할게|할께|하는 ?걸로)).{0,24}");
        return ok ? r.goods.size() == 1 ? 0 : -2 : hit == -2 ? -2 : -1;
    }

    static String askBranch(Req r, String app) {
        List<Branch> l = r.asked;
        String brand = brand(r), w = when(r);
        String[] as = areas(r);
        boolean hit = false, other = !l.isEmpty();
        for (Branch b : l) {
            hit |= near(as, b);
            other &= b.other;
        }
        StringBuilder t = new StringBuilder();
        if (other) { // 1.29
            String f = r.facts.isEmpty() || r.place.isEmpty() || !r.open.isEmpty() || !r.shut.isEmpty() ? "" : "'" + r.place + "'은(는) 앱으로는 예약을 안 받고 전화로만 받아요" + (r.tel.isEmpty() ? "" : " (📞 " + r.tel + ")") + ".\n";
            t.append(f).append(app).append("에는 '").append(f.isEmpty() ? brand : r.place).append("'이(가) 안 보이고, ");
            if (l.size() == 1) t.append("이름이 비슷한 '").append(l.get(0).name).append("'이(가) 있어요. 여기로 예약할까요?");
            else t.append("이름이 비슷한 곳이 ").append(l.size()).append("곳 있어요. 어디로 예약할까요?");
            if (!w.isEmpty()) t.append("\n부탁하신 것: ").append(w);
            return t.toString();
        }
        if (r.insist > 0) t.append("말씀하신 대로 다시 찾아봤는데도 "); // 1.34 같은 말을 되풀이하지 않는다
        if (as.length > 0 && !hit) t.append(String.join(" ", as)).append("에서는 '").append(brand).append("'을(를) 못 찾았어요.\n");
        if (l.size() == 1) t.append("'").append(brand).append("'은(는) ").append(app).append("에 ").append(l.get(0).label()).append(" 한 곳만 보여요. 여기로 예약할까요?");
        else t.append("'").append(brand).append("'이(가) 여러 곳이에요 (").append(app).append(" ").append(l.size()).append("곳). 어느 지점으로 예약할까요?");
        if (!w.isEmpty()) t.append("\n부탁하신 것: ").append(w);
        if (l.size() > 1) t.append("\n말로 '").append(l.get(l.size() - 1).suffix.isEmpty() ? l.get(l.size() - 1).region : l.get(l.size() - 1).suffix).append("'이나 '두 번째'라고 하셔도 돼요.");
        return t.toString();
    }

    private static final Pattern NOT_PICK = Pattern.compile("날씨|알려|열어|보여|찾아|얼마|어때|삭제|지워|보내|전화|뭐|왜|언제|요약|읽어|추천|다른|말고");

    /** 물은 지점에 대한 답 → 몇 번째 (0부터), 모르면 -1. 지점 이름을 다 말한 게 아니면 딴 얘기('파주 날씨 알려 줘')가 아닐 때만. */
    static int pickBranch(String text, List<Branch> l) {
        String t = text == null ? "" : text.replaceAll("\\s+", " ").trim(), n = t.replace(" ", "");
        if (n.isEmpty() || l.isEmpty() || t.length() > 40) return -1;
        if (CoachPc.no(t)) return -1;
        int hit = -1, best = 0;
        for (int i = 0; i < l.size(); i++) {
            Branch b = l.get(i);
            int sc = 0;
            String last = b.name.substring(b.name.lastIndexOf(' ') + 1);
            String sf = b.other && !last.equals(b.name) && HAS_BRANCH.matcher(last).find() ? last : b.suffix.replace(" ", ""); // '송도갈비 송파가락점' ← '송파가락점'
            if (!sf.isEmpty() && n.contains(sf)) sc = 100;
            else if (sf.length() >= 3 && n.contains(sf.replaceAll("(직영점|지점|점)$", ""))) sc = 90;
            else {
                if (!b.other || !HAS_BRANCH.matcher(t).find()) for (String w : (b.region + " " + sf.replaceAll("(직영점|지점|점)$", "")).split("\\s+")) {
                    String stem = w.length() >= 3 ? w.replaceAll("(역|동|구|읍|면|시|군)$", "") : w;
                    if (stem.length() >= 2 && n.contains(stem)) sc += 10;
                }
                for (int k = 2; k < sf.length() && sc == 0 && !(b.other && HAS_BRANCH.matcher(t).find()); k++) if (sf.length() - 1 > k && n.contains(sf.substring(0, k))) sc = 5; // '파주교하점' ← '파주로'
            }
            if (sc < 90 && (NOT_PICK.matcher(t).find() || t.matches(".*(에|에도) ?있(어|는데|다|잖|거든|을).*")) || t.contains("말고")) sc = 0; // 1.34 '문정역에 있어'는 고르는 말이 아니라 '거기 있다니까'
            if (sc > best) {
                best = sc;
                hit = i;
            } else if (sc == best && sc > 0) hit = -2; // 둘 다 맞는 말 → 다시 묻는다
        }
        if (hit >= 0) return hit;
        if (hit == -2 || NOT_PICK.matcher(t).find()) return -1;
        Matcher m = Pattern.compile("(\\d{1,2})\\s?(번|번째|째)(?!\\s?(출구|역))").matcher(t);
        int k = m.find() ? Integer.parseInt(m.group(1)) : t.matches(".*(첫\\s?번째|첫째|맨\\s?위|제일\\s?위|처음).*") ? 1 : t.matches(".*(두\\s?번째|둘째).*") ? 2 : t.matches(".*(세\\s?번째|셋째).*") ? 3
                : t.matches(".*(네\\s?번째|넷째).*") ? 4 : t.matches(".*(다섯\\s?번째|다섯째).*") ? 5 : t.matches(".*(마지막|맨\\s?아래).*") ? l.size() : 0;
        if (k == 0 && (l.size() == 1 && (CoachPc.yes(t) || t.matches(".*(여기로|거기로|그걸로|그\\s?곳으로|그\\s?지점).*")) || t.matches(".*(아무\\s?(데|곳|지점)|상관\\s?없).*"))) k = 1;
        return k >= 1 && k <= l.size() ? k - 1 : -1;
    }

    /** PC 계획이 '지점 선택: 문정점, 위례점'이라고 되물었을 때 그 이름들. */
    static List<Branch> branchesIn(String brand, String end) {
        List<Branch> out = new ArrayList<>();
        Matcher m = Pattern.compile("지점\\s?선택\\s?[:：]\\s*(.+)").matcher(end == null ? "" : end.replace('\n', ' '));
        if (!m.find()) return out;
        for (String x : m.group(1).split("[,/·]|\\s중\\s")) {
            String t = x.replaceAll("[\"'“”‘’「」]", "").trim();
            if (t.length() < 2 || t.length() > 40) continue;
            List<Branch> one = branches(brand, java.util.Collections.singletonList(t));
            if (one.isEmpty() && HAS_BRANCH.matcher(t).find() && !NOT_BRANCH.matcher(t).find()) one.add(new Branch(brand + " " + t, t, ""));
            for (Branch b : one) if (out.size() < ASK_MAX) add(out, b);
        }
        return out;
    }

    static List<String> lines(String screen) {
        return java.util.Arrays.asList((screen == null ? "" : screen).split(" \\| "));
    }

    /** 화면에 보이는, 정한 곳과 다른 지점 이름 (없으면 빈 글) — 확인 카드에서 알린다. */
    static String otherBranch(Req r, String screen) {
        String now = brand(r);
        if (now.isEmpty()) return "";
        String base = now.replaceAll("\\s\\S*(점|본관|신관|별관|직영)$", "").trim(), want = now.replace(" ", "");
        String found = "";
        for (Branch b : branches(base, lines(screen))) {
            if (b.suffix.isEmpty()) continue;
            if (b.name.replace(" ", "").equals(want) || !HAS_BRANCH.matcher(now).find() && near(areas(r), b)) return ""; // 말한 지역의 지점이면 맞음
            if (found.isEmpty()) found = b.name;
        }
        return found;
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
    static int pressLevel(String label, String screen) {
        return VISIT_OK.matcher(screen == null ? "" : screen).find() && label != null && OK_BTN.matcher(label.trim()).matches() ? 1 : pressLevel(label); // 일정 확인 창 다음에 예약자 화면이 있을 수 있다
    }

    /** '내일 방문이 맞으신가요?' 창 (캐치테이블). 그 다음이 어디까지 가는지 확인하지 못해 확인 카드를 거친다. */
    private static final Pattern VISIT_OK = Pattern.compile("(방문|예약|일정).{0,14}(맞으신가요|맞나요|맞으세요|맞습니까)|(방문|예약) ?일정을 ?(다시|한 ?번 ?더)");

    static int pressLevel(String label) {
        String b = label == null ? "" : label.replace(" ", "");
        return b.matches("(바로|지금)?예약(하기)?|다음|계속|(약관)?(모두|전체|전부)동의.{0,8}|위내용을확인.*동의합니다\\.?") ? 1 : 2; // 1.32 약관 네모 칸은 마지막 누르기가 아니다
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
        if (heldOnly(r, b, s)) return false;
        if (FINAL_BTN.matcher(b).find()) {
            boolean open = b.replace(" ", "").matches("(바로|지금)?예약(하기)?");
            return !open || FORM.matcher(s).find() || slots(s);
        }
        return OK_BTN.matcher(b).matches() && (VISIT_OK.matcher(s).find() || Pattern.compile("예약\\s?(을\\s?)?(하시겠|신청하|진행하|확정하)").matcher(s).find()
                || !b.equals("다음") && Pattern.compile("예약자|약관|환불\\s?규정").matcher(s).find());
    }

    /**
     * 1.35 캐치테이블의 '내일 방문이 맞으신가요?' 창의 [확인]은 자리를 몇 분 잡아 두고 신청서를 여는 단추다 (사이트 코드와 찰스님 기록 08:56:18 로 확인).
     * 가게·날짜·시간·인원이 모두 맞을 때는 카드 없이 누르고, 확인 카드는 신청서의 '예약하기'에서 한 번만.
     */
    static boolean heldOnly(Req r, String button, String screen) {
        if (r.cancel || !"catch".equals(r.kind) || r.date.isEmpty() || r.time.isEmpty() || r.people <= 0 || r.now.isEmpty()) return false;
        return VISIT_OK.matcher(screen).find() && OK_BTN.matcher(button).matches() && !Pattern.compile("결제|예약금|최종").matcher(screen).find() && !seen(r, screen).contains("❓");
    }

    /** 확인 카드에 보일 '화면에서 확인' 줄: 부탁한 날짜·시간·인원이 화면 글에 있는지. */
    static String seen(Req r, String screen) {
        String s = screen == null ? "" : screen;
        StringBuilder b = new StringBuilder();
        if (!r.date.isEmpty()) {
            LocalDate d = LocalDate.parse(r.date);
            int m = d.getMonthValue(), k = d.getDayOfMonth();
            long gap = java.time.temporal.ChronoUnit.DAYS.between(LocalDate.now(), d); // 1.35 신청서에는 '내일 (목) · 오후 1시 · 4명'으로 적혀 있다
            String rel = gap == 0 ? "오늘" : gap == 1 ? "내일" : gap == 2 ? "모레" : "";
            boolean near = !rel.isEmpty() && Pattern.compile(rel + "\\s?\\(" + "월화수목금토일".charAt(d.getDayOfWeek().getValue() - 1) + "\\)").matcher(s).find();
            b.append("날짜 ").append(near || Pattern.compile("(?<!\\d)0?" + m + "\\s?(월|[./-])\\s?0?" + k + "(?!\\d)").matcher(s).find() ? "✅" : "❓");
        }
        if (!r.time.isEmpty()) {
            int h = Integer.parseInt(r.time.substring(0, 2));
            String mi = r.time.substring(3);
            int h12 = h > 12 ? h - 12 : h == 0 ? 12 : h;
            Pattern p = Pattern.compile("(?<!\\d)" + r.time + "(?!\\d)|" + (h < 12 ? "오전" : "오후") + "\\s?0?" + h12 + "(:" + mi + "|시" + (mi.equals("00") ? "(?!\\s?\\d{1,2}\\s?분)" : "\\s?" + mi + "분") + ")");
            b.append(b.length() == 0 ? "" : " · ").append("시간 ").append(p.matcher(s).find() ? "✅" : "❓");
        }
        if (r.people > 0) b.append(b.length() == 0 ? "" : " · ").append("인원 ").append(Pattern.compile("(?<!\\d)" + r.people + "\\s?(명|인)").matcher(s).find() ? "✅" : "❓");
        if (!r.now.isEmpty()) { // 1.27 지점까지 맞을 때만 ✅ (전에는 지점을 떼고 봐서 다른 지점도 ✅ 였다)
            String flat = s.replace(" ", "");
            boolean full = flat.contains(r.now.replace(" ", "")), base = flat.contains(r.now.replaceAll("\\s\\S*점$", "").replace(" ", ""));
            b.append(b.length() == 0 ? "" : " · ").append("가게 ").append(full && otherBranch(r, s).isEmpty() ? "✅" : base ? "✅(지점 ❓)" : "❓");
        }
        return b.toString();
    }

    /** 예약 부탁으로 시작하지 않은 일에서도, 예약을 확정·취소하는 단추면 확인받는다 (미용실·병원·숙소 등). */
    static boolean bookingPress(String label, String screen) {
        String b = label == null ? "" : label.replaceAll("\\s+", " ").trim();
        if (!b.contains("예약") && !Pattern.compile("^(동의하고.*|신청\\s?하기|확정\\s?하기|웨이팅.*|대기\\s?(등록|신청).*)$").matcher(b).matches()) return false;
        if (!b.contains("예약") && (screen == null || !screen.contains("예약"))) return false;
        return finalPress(new Req(), b, screen);
    }

    static String confirmText(Req r, String button, String screen) {
        StringBuilder b = new StringBuilder();
        if (r.cancel) {
            b.append("🍽 예약 취소\n").append(r.cancelWhat.isEmpty() ? "" : r.cancelWhat + "\n").append(r.appLabel).append("에서 '").append(CoachPolicy.cut(button, 30)).append("'을(를) 누르려고 해요.");
            Matcher m = Pattern.compile("[^.。\\n|]{0,40}(수수료|위약금|환불\\s?불가)[^.。\\n|]{0,60}").matcher(screen == null ? "" : screen);
            if (m.find()) b.append("\n⚠ ").append(m.group().trim());
            return b.append("\n되돌릴 수 없어요 — 취소할까요?").toString();
        }
        if (r.now.isEmpty() && r.place.isEmpty()) // 이름을 말하지 않아 앱에서 고른 곳: 어느 가게인지 화면 글을 같이 보인다
            b.append("⚠ 가게는 앱에서 골랐어요 — 이름을 꼭 확인해 주세요.\n화면: ").append(CoachPolicy.cut(screen == null ? "" : screen, 90)).append("\n");
        String all = r.sheet.isEmpty() ? screen : screen + " | " + r.sheet; // 1.35 신청서는 밀어 올리며 본 글까지
        String ob = otherBranch(r, all);
        if (!ob.isEmpty()) b.append("⚠ 화면의 가게는 '").append(ob).append("'이에요 — 이 지점이 맞는지 봐 주세요.\n");
        b.append("🍽 ").append(label(r)).append("\n");
        if (!r.note.isEmpty()) b.append(r.note).append("\n");
        if (!r.from.isEmpty()) b.append("(").append(r.from).append(")\n"); // 1.44
        b.append(r.appLabel).append("에서 '").append(CoachPolicy.cut(button, 30)).append("'을(를) 누르려고 해요.\n화면에서 확인: ")
                .append(seen(r, all)).append(seen(r, all).contains("❓") ? "\n❓는 화면에서 못 찾은 것 — 뒤 화면을 봐 주세요." : "");
        if (r.redo) b.append("\n⚠ 방금 신청이 안 받아져서 신청서를 다시 살펴봤어요 — 아래대로 다시 신청할게요."); // 1.42
        if (!r.ticks.isEmpty()) {
            b.append("\n꼭 확인할 것에 체크해 뒀어요:");
            for (int i = 0; i < r.ticks.size() && i < 8; i++) b.append("\n· ").append(CoachPolicy.cut(r.ticks.get(i), 70));
            if (r.ticks.size() > 8) b.append("\n· … 그 밖에 ").append(r.ticks.size() - 8).append("개");
        }
        StringBuilder w = new StringBuilder();
        for (java.util.Map.Entry<String, String> e : r.answers.entrySet()) if (r.mem.tried.contains("적음" + e.getKey())) w.append("\n· ").append(CoachPolicy.cut(e.getKey(), 40)).append(" → ").append(CoachPolicy.cut(e.getValue(), 60));
        if (w.length() > 0) b.append("\n신청서에 적은 답:").append(w);
        if (!r.mem.agree.isEmpty()) {
            b.append("\n승인하시면 동의하고 신청해요:");
            for (String x : r.mem.agree) b.append("\n· ").append(CoachPolicy.cut(x, 70));
        }
        if (r.mem.form) b.append("\n누르면 바로 예약돼요 ('예약 확정' 창이 또 뜨면 그것까지 눌러요).");
        return b.toString();
    }

    private static final Pattern USEFUL = Pattern.compile("예약|인원|날짜|시간표|\\d ?명|오전|오후|\\d{1,2}:\\d{2}|다음|확인|닫기|검색|취소|웨이팅|전화");

    /** 예약할 때 PC 에 먼저 보낼 글 (한 화면에 60개까지라 지도·광고 글에 밀리지 않게). */
    static boolean useful(Req r, String text) {
        String b = brand(r);
        return text != null && !text.isEmpty() && text.length() < 80 && (USEFUL.matcher(text).find() || b.length() > 1 && text.replace(" ", "").contains(b.replace(" ", "")));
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
        return b.toString().replace('\u00a0', ' ').replaceAll("(?<!\\d)(\\d{1,3}) \\| (명|인|석)(?= \\|)", "$1$2"); // 1.32 웹 화면은 '4' + '명' 으로 나뉘어 온다
    }

    private static final Pattern DONE = Pattern.compile("예약\\s?(이\\s?|을\\s?)?(완료|확정|신청|접수)?\\s?(이\\s?|가\\s?)?(되었습니다|됐습니다|됐어요|되었어요|했습니다|했어요)|예약\\s?(신청|접수)?\\s?완료(?!\\s?(후|시|되면|하기|이|를|까지))|"
            + "예약\\s?확정(?!\\s?(후|시|되면|이|을|까지|안내|하기|대기))"),
            CANCELLED = Pattern.compile("취소\\s?(가\\s?)?(완료|처리)?\\s?(되었습니다|됐습니다|됐어요|되었어요)|취소\\s?완료(?!\\s?(후|시|되면))|예약\\s?취소됨");

    /** 아직 묻는 중이거나 처리 중인 창 (끝난 화면이 아님). */
    private static final Pattern STILL_ASKING = Pattern.compile("(예약|취소|신청|확정)\\s?(을|를)?\\s?(최종\\s?)?(확정|신청|취소|진행|접수)?\\s?(하시겠|할까요|하실래요)|계속\\s?진행하시겠"),
            BUSY = Pattern.compile("(예약|신청|취소)?[을를은]?\\s?(진행|처리|접수|신청)\\s?(중입니다|중이에요|하고\\s?있)|잠시만\\s?기다려"), // 처리 중인 표시
            DONE_LINE = Pattern.compile("예약\\s?[이을]\\s?(완료|확정|신청|접수)\\s?(되었습니다|됐습니다|됐어요|되었어요|했습니다|했어요)|예약했(습니다|어요)"); // 끝났다는 온전한 문장

    private static int count(Pattern p, String s) {
        Matcher m = p.matcher(s == null ? "" : s);
        int n = 0;
        while (m.find()) n++;
        return n;
    }

    /** 1.36 신청을 처리하는 중이라는 표시가 떠 있는지 (그동안은 더 기다린다). */
    static boolean busy(String screen) {
        return BUSY.matcher(screen == null ? "" : screen).find();
    }

    /** 마지막 누르기 뒤 화면에 완료 글이 새로 생겼는지 (예약 내역에 있던 옛 '취소 완료'는 세지 않는다). */
    static boolean doneScreen(Req r, String screen) {
        if (STILL_ASKING.matcher(screen).find()) return false; // 1.35 '예약을 최종 확정하시겠어요?' 창의 '예약 확정' 단추를 보고 끝난 줄 알았다
        Pattern p = r.cancel ? CANCELLED : BUSY.matcher(screen).find() ? DONE_LINE : DONE; // 1.36 (기록 12:52:49) 목록이 뜬 뒤에도 '예약을 진행 중입니다'가 남아 있었다 → 온전한 문장만 믿는다
        return count(p, screen) > count(p, r.before);
    }

    /**
     * 1.35 신청서 물음('어떤 걸로 할까요?'·'뭐라고 적을까요?')의 답으로 볼 말인지. 답이면 그 글, 손으로 하셨으면('이어서 해 줘'·'다 골랐어') 빈 글, 다른 이야기면 null.
     */
    static String formAnswer(Req r, String text) {
        String t = text == null ? "" : text.trim().replaceAll("[.!?~]+$", "");
        if (t.isEmpty() || t.matches("(예약 ?)?(그만|취소|하지 ?마|안 ?할래|안 ?해|멈춰).*")) return null;
        if (r.formOpts.isEmpty() && t.matches("((딱히|특별히|그냥|전혀|그런 ?거) ?)?없(어|어요|음|습니다|다)( ?(라고|고).{0,8})?")) return "없음";
        if (t.matches(".*(다|이제) ?(했|골랐|채웠|눌렀|적었|체크했)(어|어요|습니다)?") || CoachTalk.core(t).isEmpty()) return "";
        if (!r.formOpts.isEmpty()) {
            String f = t.replaceAll("\\s", "");
            for (String o : r.formOpts) if (f.contains(o.replaceAll("\\s", ""))) return o;
            Matcher n = Pattern.compile("(첫|두|세|네|다섯|[1-9])\\s?(번째|번)").matcher(t);
            int k = n.find() ? "첫두세네다".indexOf(n.group(1).charAt(0)) : t.contains("마지막") ? r.formOpts.size() - 1 : -1;
            if (k < 0 && n.reset().find() && Character.isDigit(n.group(1).charAt(0))) k = n.group(1).charAt(0) - '1';
            if (k >= 0 && k < r.formOpts.size()) return r.formOpts.get(k);
        }
        if (CoachPc.phoneTalk(t)) return null;
        if (!r.formOpts.isEmpty()) return t;
        t = t.replaceAll("\\s?(적어|써|입력해|입력 해|전해|말해|부탁해|부탁 해)\\s?(줘|줘요|주세요|줄래|드려)?$|\\s?(해|부탁)\\s?(줘|줘요|주세요|드려요|드립니다|합니다)$", "").trim();
        return t.replaceAll("있다고$", "있음").replaceAll("없다고$", "없음").replaceAll("(이?라고|다고)$", "").trim();
    }

    /** 1.35 가게는 되는데 그 시간만 없다는 끝 글인지. */
    static boolean noTime(String end) {
        return end != null && Pattern.compile("(오전|오후) ?\\d{1,2}시.{0,8}(마감|자리가 화면에 없음)").matcher(end).find();
    }

    /** 1.35 되는 시간 가운데 원하신 시간과 가장 가까운 것 (r.offer 에도 적는다). */
    static String offer(Req r) {
        r.offer = "";
        int best = 9999;
        for (String t : r.mem.times) {
            int d = Math.abs(minutes(t) - minutes(r.time));
            if (d < best) {
                best = d;
                r.offer = t;
            }
        }
        return r.offer;
    }

    static int minutes(String hm) {
        return Integer.parseInt(hm.substring(0, 2)) * 60 + Integer.parseInt(hm.substring(3));
    }

    /** 1.35 '1시는 자리가 없어요. 12시·2시는 돼요. 몇 시로 할까요?' */
    static String askTime(Req r, String label) {
        List<String> l = new ArrayList<>(r.mem.times);
        l.sort((a, b) -> Math.abs(minutes(a) - minutes(r.time)) - Math.abs(minutes(b) - minutes(r.time)));
        l = new ArrayList<>(new java.util.TreeSet<>(l.subList(0, Math.min(6, l.size()))));
        StringBuilder b = new StringBuilder();
        for (String t : l) b.append(b.length() == 0 ? "" : " · ").append(clock(t));
        return label + "\n" + clock(r.time) + "는 자리가 없어요. 되는 시간: " + b + "\n"
                + (l.size() == 1 ? clock(l.get(0)) + "로 할까요?" : "몇 시로 할까요? ('응'이라고 하시면 가장 가까운 " + clock(r.offer) + ")") + "\n예약 창은 열어 뒀어요 — 말씀하시면 바로 이어서 할게요.";
    }

    // ---------- 결과 가르기 ----------

    static final String OK = "ok", UNSURE = "unsure", NEXT = "next", DECLINED = "declined", STOP = "stop", LOGIN = "login", PAYMENT = "pay", OFFLINE = "offline";
    static final String LIST_NO = "❓ 예약 목록에는 아직 없어요"; // 1.36
    static final String PAY_END = "💳 결제(예약금) 화면이에요", NO_END = "취소했어요 — 누르지 않았어요.";
    static final String FORM_END = "❓ 신청서: "; // 1.35 신청서까지 왔는데 찰스님이 정하거나 적을 것이 있음
    static final String BLIND_END = "❓ 안 읽힘: "; // 1.37 창은 떠 있는데 글이 하나도 안 읽힘 (눌러 주셨는지 알 수 없다)
    static final String GOODS_END = "❓ 예약 상품: "; // 1.47 예약 상품이 여럿 → 어느 것으로 할지 여쭙는다
    static final String CHOOSE_END = "❓ 고르는 중: "; // 1.32 예약 창은 열렸는데 다 고르지 못함 (다른 가게로 넘어가지 않는다)

    /**
     * 앱 하나에서 끝난 글 → 다음에 할 일. pressed = Req.pressed, done = 완료 글을 봤는지.
     * 조금이라도 예약됐을 수 있으면 다음 가게로 넘어가지 않는다 (두 번 예약되지 않게) → UNSURE.
     */
    static String outcome(String end, int pressed, boolean done) {
        String e = end == null ? "" : end;
        if (e.startsWith("취소했어요")) return DECLINED;
        if (!done && pressed < 2 && e.startsWith("❓") && Pattern.compile("지점\\s?선택").matcher(e).find()) return BRANCH; // 1.27
        if (!done && (e.startsWith("💳") || Pattern.compile("결제\\s?필요|예약금").matcher(e).find())) return PAYMENT;
        if (done && (pressed > 0 || e.startsWith("✅"))) return OK;
        boolean gaveUp = pressed == 0 && (CoachPolicy.saidNo(e) || CoachThink.canned(e)); // 1.30 '못 찾았어요'를 끝난 것으로 알고 다음 앱도 안 열어 봤다 (아무 단추도 안 눌렀으니 예약됐을 리 없다)
        if (pressed == 2 || e.startsWith("✅") && !gaveUp || pressed == 1 && !e.contains("예약불가") && !e.contains("예약 불가")) return UNSURE;
        if (e.startsWith("■")) return STOP;
        if (e.startsWith("🔑") || e.contains("코치 서버에 닿지")) return OFFLINE;
        if (Pattern.compile("로그인|본인\\s?인증").matcher(e).find()) return LOGIN;
        return NEXT;
    }

    private static final Pattern TEL = Pattern.compile("(?<!\\d)(0\\d{1,3}[-. )]{1,2}\\d{3,4}[-. ]\\d{4}|1\\d{3}[-. ]\\d{4})(?!\\d)");

    /** 못 한 까닭 글 속의 가게 전화번호 (없으면 빈 글). */
    static String phone(String text) {
        Matcher m = TEL.matcher(text == null ? "" : text);
        return m.find() ? m.group(1).replaceAll("[^0-9]+", "-") : "";
    }

    /** '예약불가: 7시 마감, 6시 30분·8시 가능' 에서 까닭만 짧게. */
    static String reason(String end) {
        String e = (end == null ? "" : end).replaceAll("^[❓✅⚠🔒\\s]+", "").replaceAll("^예약\\s?불가\\s?[:：]?\\s*", "").replaceAll("\\s+", " ").trim();
        return CoachPolicy.cut(e, 90);
    }
}
