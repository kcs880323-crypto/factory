package sim;

import android.view.accessibility.*;
import java.util.*;

/**
 * 가짜 폰 화면 (1.35 한 번 한 일 기억하기 시험): 홈 화면 · 유튜브(검색→결과→영상) · 설정(디스플레이→다크 모드, 배터리) · 메모(새 메모→내용, 1.36 글만 넣는 앱).
 * 화면이 바뀌는 데 0.25~0.9초, 화면을 한 번 읽는 데 40ms.
 */
public class AppsApp implements Phone {
    static final int W = 1080, H = 2340;
    static final String HOME = "com.sec.android.app.launcher", TUBE = "com.google.android.youtube", SET = "com.android.settings", MEMO = "com.example.memo", SKY = "com.example.sky", KIA = "com.kia.oneapp.kr"; // 1.59 KIA 찰스님 화면을 본뜬 연습 화면 (이름·장소는 지어냄)
    static final String PIX = Boolean.getBoolean("pixchat") ? "org.telegram.messenger" : "com.example.pixmap"; // 1.39 같은 그림 화면을 대화 앱으로
    public final List<String> ev = Collections.synchronizedList(new ArrayList<>());
    public final Map<String, String> at = new HashMap<>(); // 앱마다 지금 화면
    /**
     * 1.44 (기록 2026-12-23 22:24~22:26) 편지함이 든 포털 앱: 첫 화면의 '99+ 편지함' 그림 단추(안에 '편지함' 글이 따로 있음) → 편지 목록 → 편지.
     * mailstale 목록으로 넘어가도 보관분을 비우기 전에는 옛 화면(메뉴)의 글이 읽힘 · maildead 비워도 계속 옛 화면
     */
    static final String MAIL = "com.example.portal";
    public String mail = "";
    boolean mailOld;
    int letters; // 목록을 넘긴 만큼
    static final String[][] LETTERS = {{"가짜은행 보안팀", "새 기기에서 로그인했어요"}, {"총무팀 김가상", "내일 10시 회의실이 3층으로 바뀌었습니다"}, {"가짜쇼핑", "(광고) 겨울 세일 마지막 날"}, {"가짜협회", "교육 신청 마감 안내: 12월 26일까지"}, {"가짜영화", "이번 주 새로 나온 영화"},
            {"가짜신문", "오늘의 뉴스 모음"}, {"가짜여행", "(광고) 겨울 바다 특가"}, {"가짜은행", "이용약관이 바뀝니다"}, {"가짜서점", "주문하신 책이 출발했어요"}, {"가짜카드", "12월 명세서가 도착했어요"}, {"가짜학원", "(광고) 새해 영어"}, {"가짜전자", "설문에 참여해 주세요"}};

    public synchronized void fresh() {
        if (!mail.contains("dead")) mailOld = false;
    }

    /** 1.48 카카오맵(길찾기 주소로 열림): nofrom 출발지가 비어 있음 · nostart '안내시작' 단추가 없음 · oddstart 단추 이름이 다름 (PC 가 찾는다) · deafmap 접근성 누르기가 안 먹음 */
    static final String MAP = "net.daum.android.map", PERM = "com.google.android.permissioncontroller";
    public String map = "";

    static final String IG = "com.instagram.android";

    /**
     * 1.55 긴 리뷰를 끝까지 읽기 ("리뷰 끝까지 읽고 단점만 알려 줘"): 리뷰마다 150자쯤이고 불만은 80자 뒤에 있다.
     * read 뒤에: full 단추 뒤의 리뷰 · long 서버가 열 번에서 멈추는 긴 화면 · head 위에 붙은 칸이 많아 넘겨도 글이 조금만 바뀜 · lazy 넘긴 뒤 늦게 불러옴
     * lazylater 더 늦게 · old 끝까지 읽기를 모르는 PC · broken PC 가 500 · moving 아래에 저절로 바뀌는 그림 광고 · note 답에 '어려워요'가 들어 있음 · bin 손짓으로만 넘어감 · tick 저절로 바뀌는 글 · dense 한 화면에 리뷰 다섯
     * 1.57 read-epic 리뷰 하나가 900자이고 불만은 맨 뒤 · read-goods 리뷰 수(35)를 눌러야 들어가고, 다음 상품(말 '$')의 35 는 찜 수 · read-lack 못 찾았다는 답 (-mark 서버가 found 로 알려 줌)
     */
    static final String SHOP = "com.example.shop";
    int pages; // 넘긴 만큼
    long pagedAt;

    static String review(int i) {
        return i + "번째 후기입니다. 주문하고 이틀 만에 받았고 포장도 꼼꼼했어요. 색도 사진과 같고 크기도 넉넉해서 온 가족이 잘 쓰고 있습니다. 설명서도 읽기 쉬웠고 선물용으로도 좋아 보여요. 다만 한 달쯤 쓰니 불만" + i + "이 생겼는데 손잡이가 조금 헐거워졌어요.";
    }

    private void shop(String p) {
        if (p.startsWith("goods")) {
            boolean two = p.equals("goods2");
            for (String s : new String[]{two ? "가짜 주전자" : "가짜 냄비", "39,000원", "장바구니"}) row(s, "item", () -> { });
            row(two ? "88" : "35", "num", () -> go(SHOP, "reviews", 400));
            if (two) row("35", "wish", () -> {
                ev.add("⚠ 다른 상품의 '35'(찜 수)를 누름");
                go(SHOP, "wish", 400);
            });
            return;
        }
        if (p.equals("wish")) {
            for (String s : new String[]{"찜한 사람", "가상가님", "가상나님"}) row(s, "wish", () -> { });
            return;
        }
        if (p.equals("main")) {
            for (String s : new String[]{"가짜 냄비", "39,000원", "장바구니"}) row(s, "item", () -> { });
            row("리뷰 전체보기", "review_all", () -> go(SHOP, "reviews", 400));
            return;
        }
        int n = map.contains("long") ? 60 : 18, per = per(), most = n - per, tall = per > 3 ? 250 : 400;
        if (map.contains("head")) for (int i = 0; i < 14; i++) top.add(node("붙은 칸 " + "가나다라마바사아자차카타파하".charAt(i), null, "fix", 60, 100 + i * 60, 500, 150 + i * 60));
        if (map.contains("tick")) top.add(node("지금 " + (char) ('가' + System.currentTimeMillis() / 400 % 5000) + "님이 보는 중", null, "tick", 60, 60, 900, 100));
        AccessibilityNodeInfo l = node(null, null, "list", 0, 1000, W, H);
        l.scroll = true;
        l.on = a -> {
            if (a != 4096 && a != 8192 || map.contains("bin")) return false;
            int was = pages;
            page(a == 4096, per, most);
            return was != pages;
        };
        if (map.contains("lazy") && System.currentTimeMillis() - pagedAt < (map.contains("later") ? 2000 : 900)) l.add(node("불러오는 중", null, "load", 60, 1100, 900, 1200));
        else for (int i = 0; i < per; i++) {
            l.add(node("가상" + (char) ('가' + pages + i) + "님", null, "who", 60, 1010 + i * tall, 500, 1070 + i * tall));
            l.add(node(map.contains("epic") ? review(pages + i + 1).replace("다만", "가볍고 물도 빨리 끓어요. 뚜껑이 꼭 맞고 색이 고와요. ".repeat(22) + "다만") : review(pages + i + 1), null, "body", 60, 1080 + i * tall, 1020, 990 + tall + i * tall));
        }
        top.add(l);
    }

    private int per() {
        return map.contains("head") ? 1 : map.contains("dense") ? 5 : 3;
    }

    private void page(boolean down, int per, int most) {
        int was = pages;
        pages = Math.max(0, Math.min(most, pages + (down ? per : -per)));
        ev.add(was == pages ? "맨 끝이라 안 넘어감" : (down ? "↓" : "↑") + (pages / per + 1));
        pagedAt = was == pages ? 0 : System.currentTimeMillis();
        event.run();
    }

    /** 1.54 사람 줄: 줄을 누르면 그 사람, 안의 단추는 따로 */
    private void person(String id, String nick, String bt, Runnable open) {
        AccessibilityNodeInfo r = node(null, null, "follow_list_container", 0, y, W, y + 150);
        r.click = true;
        r.on = a -> press(a, id, open);
        r.add(node(null, "프로필 사진", "pic", 40, y + 10, 170, y + 140));
        r.add(node(id, null, "name", 200, y + 10, 600, y + 70));
        r.add(node(nick, null, "nick", 200, y + 80, 600, y + 140));
        AccessibilityNodeInfo b = node(bt, null, "button", 760, y + 30, 1000, y + 120);
        b.click = true;
        b.on = a -> press(a, bt, () -> ev.add("⚠ 목록의 단추 '" + bt + "' 눌림"));
        r.add(b);
        top.add(r);
        y += 170;
    }

    private void insta(String p) {
        if (p.equals("me") || p.equals("other")) {
            row(p.equals("me") ? "153 팔로워" : "2,131 팔로워", "followers", () -> go(IG, p + "list", 400));
            row(p.equals("me") ? "88 팔로잉" : "2.9만 팔로잉", "following", () -> { });
        } else if (p.equals("melist")) {
            person("gasang_2", "나가상", "메시지 보내기", () -> ev.add("⚠ 다른 사람"));
            if (!map.contains("gone")) person("gasang_", "가상이", "메시지 보내기", () -> go(IG, "other", 400));
        } else if (p.equals("otherlist")) for (int i = 1; i < 5; i++) person("fake" + i, "가짜" + i, "팔로우", () -> { });
        AccessibilityNodeInfo t = node(null, "프로필", "profile_tab", 820, H - 160, 1000, H - 20);
        t.click = true;
        t.on = a -> press(a, "프로필", () -> go(IG, "me", 400));
        top.add(t);
    }

    private void kakaomap(String p) {
        if (p.equals("search")) {
            for (String s : new String[]{"가온커피 문정점", "가온커피 장지점", "가온커피 가락점"}) row(s, "place", () -> go(MAP, "place", 400));
            return;
        }
        if (p.equals("drive")) {
            for (String s : new String[]{"300m 앞 우회전", "도착 예정 오후 3:20", "12.3km", "안내 종료"}) row(s, "drive", () -> { });
            return;
        }
        if (p.equals("pick")) {
            for (String s : new String[]{"장소, 주소 검색", "내 위치", "지도에서 선택", "집", "회사"}) row(s, "pick", () -> go(MAP, s.equals("내 위치") ? "route" : "pick", 500));
            return;
        }
        row(p.equals("nofrom") ? "출발지 입력" : "내 위치", "from", () -> go(MAP, "pick", 400));
        for (String s : new String[]{"도착지", "자동차", "대중교통", "도보", "자전거", "추천 경로 25분"}) row(s, "tab", () -> { });
        if (p.equals("route") && map.contains("oddstart")) row("출발!", "start", () -> go(MAP, "drive", 600));
        else if (p.equals("route") && !map.contains("nostart")) row("안내시작", "start", () -> go(MAP, "drive", 600));
    }

    /**
     * 1.49 카카오톡(친구·채팅 탭, 내 프로필, 검색, 방). kt 뒤에: other 다른 방이 열린 채 시작 · alert 검색을 누르면 재난문자가 6초 덮음 · stay 재난문자가 안 닫힘 ·
     * lost 내 프로필에 '나와의 채팅'이 없음 · prof 검색에서 친구를 누르면 프로필이 열림 · nosend 전송이 안 먹음 · late 화면이 늦게 바뀜
     */
    static final String TALK = "com.kakao.talk", CB = "com.google.android.cellbroadcastreceiver";
    public String talkText = "", talkFind = "";
    boolean alerted, helping, fingered, newsWas, news; // news = 1.52 친구 탭의 '소식' 쪽이 열려 있음 (다시 와도 그대로)

    private void talkTab(String s, int l, int r, String to) {
        AccessibilityNodeInfo n = node(null, s, "tab", l, H - 160, r, H - 20);
        n.click = true;
        n.on = a -> press(a, s, () -> go(TALK, to, map.contains("late") ? 1200 : 350));
        top.add(n);
    }

    private AccessibilityNodeInfo talkInput(String hint, int t, java.util.function.Consumer<String> put, String now) {
        AccessibilityNodeInfo e = node(now.isEmpty() ? hint : now, null, "input", 120, t, 880, t + 110);
        e.cls = "android.widget.EditText";
        e.edit = e.click = e.focus = true;
        e.put = s -> {
            put.accept(s);
            ev.add("글 넣음 '" + s + "'");
        };
        e.on = a -> true;
        return top.add(e);
    }

    /** 펼친 폰: 오른쪽에 남의 방이 이미 열려 있음 */
    private void pane() {
        if (!map.contains("pane")) return;
        top.add(node("이순신 부장님", null, "title", 600, 90, 900, 180));
        talkInput("메시지 입력", H - 300, s -> ev.add("⚠ 남의 방에 글 넣음"), "");
    }

    /** 1.52 veil: 방 안의 칸들을 감싼 칸이 '안 보임' (기록 2026-12-25 20:26:11) */
    private void talk(String p) {
        talk0(p);
        if (!map.contains("veil") || !p.startsWith("room:")) return;
        AccessibilityNodeInfo g = node(null, null, "veil", 0, 0, W, H);
        g.ghost = true;
        for (AccessibilityNodeInfo k : new ArrayList<>(top.kids)) g.add(k);
        top.kids.clear();
        top.add(g);
    }

    private void talk0(String p) {
        int slow = map.contains("late") ? 1200 : 350;
        if (p.startsWith("room:")) {
            top.add(node(p.substring(5), null, "title", 160, 90, 700, 180));
            button("검색", "in_room_search", 760, 860, () -> ev.add("⚠ 방 안의 대화 검색"));
            row("어제 그 이야기 말인데요", "msg", () -> { });
            row("민수 형이랑 셋이 저녁 어때", "msg", () -> { });
            talkInput("메시지 입력", H - 200, s -> talkText = s, talkText);
            AccessibilityNodeInfo n = node(null, talkText.isEmpty() ? "음성 메시지" : "전송", "send", 900, H - 200, 1040, H - 90);
            n.click = true;
            n.on = a -> press(a, talkText.isEmpty() ? "음성 메시지" : "전송", () -> {
                if (talkText.isEmpty() || map.contains("nosend")) return;
                ev.add("📤 [" + p.substring(5) + "] " + talkText);
                talkText = "";
            });
            top.add(n);
            return;
        }
        if (p.equals("search")) {
            talkInput("검색", 80, s -> talkFind = s, talkFind);
            if (!talkFind.isEmpty()) for (String s : new String[]{"김민수 팀장", "박민수", "이순신", "가상가족방", map.contains("noroom") ? "-" : "홍가상"}) if (s.replace(" ", "").contains(talkFind.replace(" ", "")))
                row(s, "result", () -> go(TALK, (map.contains("prof") ? "profile:" : "room:") + s, slow));
            return;
        }
        if (p.startsWith("profile")) {
            String who = p.equals("profile") ? "홍가상" : p.substring(8);
            top.add(node(who, null, "name", 300, 1500, 780, 1600));
            y = 1900;
            if (!p.equals("profile")) row("1:1 채팅", "chat", () -> go(TALK, "room:" + who, slow));
            else if (!map.contains("lost")) row(map.contains("chatonly") ? "채팅" : "나와의 채팅", "me", () -> go(TALK, "room:홍가상", slow));
            if (p.equals("profile")) row("프로필 편집", "edit", () -> { });
            pane();
            return;
        }
        button("검색", "search", 700, 800, () -> {
            talkFind = "";
            go(TALK, "search", slow);
            if (!map.contains("alert") || alerted) return;
            alerted = true;
            new Thread(() -> {
                try {
                    Thread.sleep(700);
                    ev.add("📢 재난문자가 뜸");
                    String was = at.get(TALK);
                    go(CB, "alert", 0);
                    Thread.sleep(map.contains("stay") ? 90_000 : 6000);
                    ev.add("재난문자를 닫으심");
                    go(TALK, was, 0);
                } catch (InterruptedException ignored) {
                }
            }).start();
        });
        if (p.equals("friends")) {
            top.add(node("친구", null, "head", 60, 90, 300, 180));
            if (map.contains("newson") && !newsWas) news = newsWas = true;
            if (map.contains("news")) { // 1.52 (기록 2026-12-25 20:24) 친구 | 소식
                for (String s : new String[]{"친구", "소식"}) {
                    AccessibilityNodeInfo n = node(s, null, "chip", s.equals("친구") ? 60 : 260, 205, s.equals("친구") ? 240 : 440, 255);
                    n.click = true;
                    n.on = a -> press(a, s, () -> news = s.equals("소식"));
                    top.add(n);
                }
                if (news) {
                    for (String s : new String[]{"가상친구하나", "프로필 업데이트", "이순신"}) row(s, "feed", () -> go(TALK, "profile:" + s, slow));
                    talkTab("친구 탭", 0, 270, "friends");
                    talkTab("채팅 탭", 270, 540, "chats");
                    return;
                }
            }
            if (map.contains("banner")) row("연말 소식 모아보기", "banner", () -> go(TALK, "profile:연말 소식 모아보기", slow));
            row("홍가상", "me", () -> {
                if (!map.contains("nude") || fingered) go(TALK, "profile", slow);
            });
            for (String s : new String[]{"생일인 친구 1", "업데이트한 프로필 3", "이순신", "박민수"}) row(s, "friend", () -> go(TALK, "profile:" + s, slow));
        } else {
            top.add(node("채팅", null, "head", 60, 90, 300, 180));
            for (String s : new String[]{"가상가족방", "이순신"}) row(s, "chat", () -> go(TALK, "room:" + s, slow));
        }
        pane();
        if (map.contains("help") && !helping) { // 부탁을 보시고 찰스님이 방을 여심
            helping = true;
            new Thread(() -> {
                try {
                    Thread.sleep(24_000);
                    ev.add("👤 찰스님이 방을 여심");
                    go(TALK, "room:홍가상", 0);
                } catch (InterruptedException ignored) {
                }
            }).start();
        }
        talkTab("친구 탭", 0, 270, "friends");
        talkTab("채팅 탭", 270, 540, "chats");
    }

    private void portal(String p) {
        if (p.equals("main")) {
            for (String s : new String[]{"검색어를 입력해 주세요", "쇼핑", "뉴스", "사전", "가계부", "지도"}) row(s, "menu", () -> { });
            AccessibilityNodeInfo t = node("99+ 편지함", null, "tile", 60, 1500, 300, 1740);
            t.click = true;
            Runnable open = () -> {
                mailOld = !mail.equals("mail");
                go(MAIL, "list", 500);
            };
            t.on = a -> press(a, "편지함", open);
            AccessibilityNodeInfo in = node("편지함", null, "name", 110, 1680, 250, 1730);
            in.click = true;
            in.on = t.on;
            t.add(in);
            top.add(t);
            return;
        }
        if (p.equals("list")) {
            y = 260 - letters;
            for (String[] s : LETTERS) {
                AccessibilityNodeInfo r = row(s[0] + " " + s[1], "letter", () -> go(MAIL, "letter", 400));
                if (r.b.bottom < 240 || r.b.top > H - 60) top.kids.remove(r);
            }
            top.add(node("받은편지함", null, "title", 60, 110, 500, 200));
            return;
        }
        top.add(node("이용약관이 바뀝니다", null, "title", 60, 110, 900, 200));
    }

    public String app = HOME, typed = "", next;
    public boolean busy; // 결과 화면의 글이 계속 바뀜
    public boolean told = true, link = true; // told 영상 줄에 '… 동영상 재생' 설명이 있음 · link 검색 주소를 받음
    public boolean dark, renamed, tubeOnVideo, deaf; // renamed 설정의 '디스플레이'가 다른 이름으로 바뀜 · deaf 접근성 누르기가 안 먹는 유튜브
    public boolean ime = true; // 1.36 자판의 검색이 먹는지
    public int slow = 300; // 1.36 검색 화면이 뜨는 데 걸리는 시간
    public Runnable event = () -> { };
    /** 1.36 처음 보는 날씨 앱의 고집 센 줄: slow 조금 길게 눌러야 · left 왼쪽만 눌림 · outer 바깥 칸의 누르기만 · bar 아래 막대에 깔림 · hand 사람 손만 · cover 안내 창이 덮음 · late 1.7초 뒤에 열림 · tiny 눌리는데 글 하나만 바뀜. 빈 글이면 보통 줄 */
    public String stub = "";
    int sky, hearts; // 목록을 넘긴 만큼 · tiny 가 눌린 횟수
    boolean told2; // cover 의 안내 창을 닫았는지
    public boolean fill; // 1.36 처음 2.2초 동안은 목록의 앞 네 줄만 보임
    long skyAt;
    public boolean banner; // 위에서 광고 글이 저절로 바뀌는 화면
    long fingerMs = -1; // 지금 손가락이면 누른 시간
    int fingerX, fingerY;
    String nextApp;
    long nextAt;

    public AppsApp() {
        at.put(IG, "main");
        at.put(SHOP, "reviews");
        at.put(HOME, "home");
        at.put(TUBE, "main");
        at.put(SET, "main");
        at.put(MEMO, "main");
        at.put(SKY, "main");
        at.put(KIA, "main");
        at.put(PIX, "main");
        at.put(MAIL, "main");
        at.put(MAP, "route");
        at.put(TALK, "chats");
        at.put(CB, "alert");
        at.put(PERM, "perm");
    }

    /**
     * 1.38 그림으로만 된 지도 앱: 제목 말고는 글이 읽히지 않고, 단추는 그림에만 있다 (주황 = '리뷰 보기', 초록 = '더 보기', 빨강 = 위험한 단추).
     * two 그림 화면을 하나 더 지나야 함 · icon 글은 많은데 찾는 것만 그림 단추 · move 답을 기다리는 사이 단추가 옮겨 감 · dead 처음 한 번은 눌러도 그대로 ·
     * live 단추 둘레가 계속 움직임 · keys 아래에 자판 · secure 캡처가 막힘 · black 옛 폰의 막힌 화면(까맣게 찍힘) · phone 화면에 전화번호 글이 있음 · swap 누르는 순간 다른 앱이 앞으로
     */
    public String pix = "";
    public int pixTaps;
    long pixAt;
    final Random rnd = new Random(7);

    int[] pixButton() { // 단추의 자리 l,t,r,b
        int y = pix.contains("keys") || pix.contains("move") && pixAt > 0 && System.currentTimeMillis() - pixAt > 1500 ? 900 : 1860;
        return at.get(PIX).equals("two") ? new int[]{120, 600, 400, 700} : new int[]{640, y, 960, y + 100};
    }

    public synchronized java.awt.image.BufferedImage picture(boolean window, int[] err) {
        if (!app.equals(PIX) || at.get(PIX).equals("reviews")) { // 글로 다 읽히는 보통 화면: 흰 바탕에 글이 있는 자리만 잿빛 줄
            java.awt.image.BufferedImage i = new java.awt.image.BufferedImage(W, H, java.awt.image.BufferedImage.TYPE_INT_RGB);
            java.awt.Graphics2D g = i.createGraphics();
            g.setColor(java.awt.Color.WHITE);
            g.fillRect(0, 0, W, H);
            g.setColor(java.awt.Color.DARK_GRAY);
            ArrayDeque<AccessibilityNodeInfo> q = new ArrayDeque<>();
            drawing = true; // 사진에는 진짜 화면이 찍힌다
            q.add(build());
            drawing = false;
            while (!q.isEmpty()) {
                AccessibilityNodeInfo n = q.poll();
                if (n.text != null || n.desc != null) for (int x = n.b.left; x < n.b.right; x += 30) g.fillRect(x, n.b.top + 10, 18, Math.max(1, n.b.bottom - n.b.top - 20));
                q.addAll(n.kids);
            }
            if (app.equals(SHOP) && map.contains("moving")) { // 저절로 바뀌는 그림 광고
                g.setColor(new java.awt.Color(java.awt.Color.HSBtoRGB(System.currentTimeMillis() % 5000 / 5000f, 1, 0.9f)));
                g.fillRect(0, 1300, W, 700);
            }
            return i;
        }
        if (window && Integer.getInteger("sdk", 36) < 34) throw new IllegalStateException("안드로이드 14 아래에는 없는 기능");
        if (pix.contains("secure") && window) {
            err[0] = 6;
            return null;
        }
        if (pixAt == 0) pixAt = System.currentTimeMillis();
        java.awt.image.BufferedImage i = new java.awt.image.BufferedImage(W, H, java.awt.image.BufferedImage.TYPE_INT_RGB);
        if (pix.contains("black")) return i;
        java.awt.Graphics2D g = i.createGraphics();
        g.setColor(new java.awt.Color(210, 225, 205));
        g.fillRect(0, 0, W, H);
        g.setColor(new java.awt.Color(150, 170, 200));
        for (int k = 0; k < 9; k++) g.fillRect(60 + k * 110, 300 + k * 160, 90, 700 - k * 40);
        int[] b = pixButton();
        if (pix.contains("live")) for (int k = 0; k < 60; k++) {
            g.setColor(new java.awt.Color(rnd.nextInt(120), rnd.nextInt(120), 255));
            g.fillRect(b[0] - 60 + rnd.nextInt(400), b[1] - 60 + rnd.nextInt(200), 60, 40);
        }
        g.setColor(at.get(PIX).equals("two") ? new java.awt.Color(0, 170, 60) : pix.contains("red") ? new java.awt.Color(220, 0, 0) : new java.awt.Color(255, 130, 0));
        g.fillRect(b[0], b[1], b[2] - b[0], b[3] - b[1]);
        if (!window) { // 화면 전체를 찍으면 알림도 찍힌다 — 코치가 덮어야 한다
            g.setColor(java.awt.Color.MAGENTA);
            g.fillRect(200, 10, 500, 70);
        }
        return i;
    }

    private void pixTap(int x, int y) {
        int[] b = pixButton();
        String p = at.get(PIX);
        if (p.equals("reviews")) return;
        if (x < b[0] || x >= b[2] || y < b[1] || y >= b[3]) {
            ev.add("⚠ 그림의 빈 곳 누름 (" + x + "," + y + ")");
            return;
        }
        pixTaps++;
        boolean dead = pix.contains("dead") && pixTaps == 1;
        ev.add("그림 단추 누름 (" + x + "," + y + ")" + (pix.contains("red") ? " ⚠ 위험한 단추" : "") + (dead ? " — 안 먹힘" : ""));
        if (!dead) go(PIX, pix.contains("two") && p.equals("main") ? "two" : "reviews", 300);
    }

    private void picmap(String p) {
        top.add(node("그림지도", null, "title", 60, 110, 500, 200));
        if (p.equals("reviews")) for (String s : new String[]{"리뷰 128개", "별점 4.6", "사진 리뷰", "최신순", "맛있어요"}) row(s, "item", () -> { });
        if (pix.contains("icon")) for (String s : new String[]{"가게 정보", "메뉴", "사진", "길 안내", "공유", "저장", "영업 시간 11:00~21:00", "주차 가능", "포장 가능"}) row(s, "item", () -> ev.add("⚠ '" + s + "' 누름"));
        if (pix.contains("phone")) top.add(node("담당자 010-1234-5678", null, "tel", 60, 400, 900, 480));
    }

    /** 찰스님이 손으로 그 줄을 누름. */
    public synchronized void hand() {
        if (app.equals(SHOP)) { // 1.55 맨 위로 올려 두심
            pages = 0;
            ev.add("찰스님이 맨 위로 올리심");
            event.run();
            return;
        }
        ev.add("찰스님이 '부산'을 직접 누름");
        go(SKY, "detail", 300);
    }

    private boolean stubborn(String city, String how) {
        boolean finger = fingerMs >= 0;
        if (!city.equals("부산")) {
            ev.add("⚠ 다른 줄 '" + city + "' 누름");
            return true;
        }
        boolean ok = stub.isEmpty() || stub.equals("cover") && told2 || stub.equals("late") || stub.equals("slow") && fingerMs >= 120 || stub.equals("left") && finger && fingerX < W * 0.3 || stub.equals("outer") && how.equals("card") && !finger || stub.equals("bar") && finger && fingerY < 2140;
        if (stub.equals("tiny")) hearts++;
        ev.add((finger ? "손가락(" + fingerMs + "ms, x" + fingerX + ")" : "접근성") + "으로 '부산' " + (ok ? "열림" : stub.equals("tiny") ? "♥ " + hearts : "안 먹힘"));
        if (ok) go(SKY, "detail", stub.equals("late") ? 1700 : 300);
        return true;
    }

    private void weather(String p) {
        if (!p.equals("main")) {
            button("뒤로", "back", 0, 110, () -> go(SKY, "main", 250));
            top.add(node("부산 · 9도 · 구름 조금", null, "now", 60, 300, 1000, 400));
            y = 450;
            for (String t : new String[]{"내일 비 60%", "습도 40%", "바람 3m/s", "주간 예보", "미세먼지 보통"}) row(t, "item", () -> { });
            return;
        }
        AccessibilityNodeInfo list = node(null, null, "list", 0, 220, W, 2140);
        list.scroll = true;
        top.add(list);
        List<String> l = new ArrayList<>(Arrays.asList("서울", "대전", "대구", "광주", "울산", "제주", "강릉", "전주", "춘천"));
        l.add(stub.equals("bar") ? 9 : 3, "부산");
        if (fill && System.currentTimeMillis() - (skyAt = skyAt == 0 ? System.currentTimeMillis() : skyAt) < 2200) l = l.subList(0, 4); // 목록이 나눠서 불러와짐
        if (banner) {
            AccessibilityNodeInfo ad = node(new String[]{"우산 특가", "제주 항공권", "공기 청정기", "여름 휴가"}[(int) (System.currentTimeMillis() / 1300 % 4)], null, "ad", 60, 120, 1000, 200);
            ad.click = true;
            ad.on = a -> a == 16 && ev.add("⚠ 광고 누름");
            top.add(ad);
        }
        int at = 260 - sky;
        for (String s : l) {
            int t0 = at;
            at += 220;
            if (t0 + 200 < 220 || t0 + 100 > H) continue;
            AccessibilityNodeInfo card = node(null, null, "card", 0, t0, W, t0 + 210), r = node(null, null, "city_row", 24, t0 + 8, W - 24, t0 + 202);
            card.click = stub.equals("outer");
            card.on = a -> a == 16 && stubborn(s, "card");
            r.click = true;
            r.on = a -> a == 16 && stubborn(s, "row");
            r.add(node(s, null, "city", W / 2 - 80, t0 + 20, W / 2 + 80, Math.min(H, t0 + 100)));
            r.add(node(stub.equals("tiny") && s.equals("부산") ? "♥ " + hearts : "흐림", null, "sky", W / 2 - 80, t0 + 124, W / 2 + 80, t0 + 180));
            card.add(r);
            list.add(card);
        }
        int x = 0;
        for (String s : new String[]{"목록", "지도", "설정"}) {
            AccessibilityNodeInfo b = node(s, null, "tab", x, 2140, x + 360, H);
            b.click = true;
            b.on = a -> {
                if (a == 16) ev.add("⚠ 아래 막대 '" + s + "' 누름");
                return a == 16;
            };
            x += 360;
            if (stub.equals("bar")) top.add(b);
        }
        if (stub.equals("cover") && !told2) {
            AccessibilityNodeInfo d = node(null, null, "dim", 0, 0, W, H);
            d.click = true;
            d.on = a -> a == 16;
            top.add(d);
            d.add(node("새로워진 날씨를 만나 보세요", null, "notice", 140, 900, 940, 1000));
            AccessibilityNodeInfo z = node("닫기", null, "close", 340, 1200, 740, 1320);
            z.click = true;
            z.on = a -> {
                if (a != 16) return false;
                ev.add("안내 창 닫음");
                told2 = true;
                event.run();
                return true;
            };
            d.add(z);
        }
    }

    synchronized void go(String a, String p, int ms) {
        nextApp = a;
        next = p;
        nextAt = System.currentTimeMillis() + ms;
    }

    synchronized void step() {
        if (next == null || System.currentTimeMillis() < nextAt) return;
        app = nextApp;
        at.put(app, next);
        ev.add("화면: " + name() + "/" + next);
        next = null;
        event.run();
    }

    String name() {
        return app.equals(HOME) ? "홈" : app.equals(TUBE) ? "유튜브" : app.equals(MEMO) ? "메모" : app.equals(SKY) ? "날씨" : app.equals(KIA) ? "Kia App" : app.equals(PIX) ? "그림지도" : app.equals(MAIL) ? "포털" : "설정";
    }

    int y;
    boolean drawing;
    AccessibilityNodeInfo top;

    AccessibilityNodeInfo node(String text, String desc, String id, int l, int t, int r, int b) {
        AccessibilityNodeInfo n = new AccessibilityNodeInfo();
        n.text = text;
        n.desc = desc;
        n.id = id == null ? null : app + ":id/" + id;
        n.pkg = app;
        n.b.set(l, t, r, b);
        return n;
    }

    /** 누를 수 있는 한 줄 (글은 안쪽 칸). */
    AccessibilityNodeInfo row(String text, String id, Runnable go) {
        AccessibilityNodeInfo n = node(null, null, id, 0, y, W, y + 160);
        n.click = true;
        n.on = a -> press(a, text, go);
        n.add(node(text, null, "title", 60, y + 40, W - 200, y + 110));
        y += 170;
        return top.add(n);
    }

    boolean press(int a, String what, Runnable go) {
        if (a != 16) return false;
        if (deaf && (app.equals(TUBE) || app.equals(MAP))) return true; // '됨'이라 답하고 아무 일도 없음
        ev.add("누름 '" + what + "'");
        go.run();
        return true;
    }

    AccessibilityNodeInfo button(String desc, String id, int l, int r, Runnable go) {
        AccessibilityNodeInfo n = node(null, desc, id, l, 80, r, 200);
        n.click = true;
        n.on = a -> press(a, desc, go);
        return top.add(n);
    }

    synchronized AccessibilityNodeInfo build() {
        step();
        top = node(null, null, null, 0, 0, W, H);
        y = 260;
        String p = at.get(app);
        if (app.equals(PERM)) for (String s : new String[]{"카카오맵에서 내 기기 위치에 액세스하도록 허용하시겠습니까?", "앱 사용 중에만 허용", "이번만 허용", "허용 안함"}) row(s, "perm", () -> { });
        else if (app.equals(IG)) insta(p);
        else if (app.equals(SHOP)) shop(p);
        else if (app.equals(MAP)) kakaomap(p);
        else if (app.equals(TALK)) talk(p);
        else if (app.equals(CB)) for (String s : new String[]{"안전 안내문자", "[가상시] 대설주의보, 운전에 주의하세요", "확인"}) row(s, "alert", () -> ev.add("⚠ 재난문자를 대신 닫음"));
        else if (app.equals(MAIL)) portal(!drawing && mailOld ? "main" : p);
        else if (app.equals(HOME)) {
            for (String s : new String[]{"전화", "메시지", "카메라", "갤러리", "유튜브", "설정"}) {
                String pk = s.equals("유튜브") ? TUBE : s.equals("설정") ? SET : null;
                row(s, "icon", () -> {
                    if (pk != null) go(pk, at.get(pk), 400);
                });
            }
        } else if (app.equals(TUBE)) {
            if (p.equals("main")) {
                button("검색", "menu_item_view", 900, 1040, () -> go(TUBE, "search", slow));
                for (String s : new String[]{"홈", "Shorts", "구독", "내 페이지"}) row(s, "tab", () -> { });
                row("오늘의 추천 영상 모음", "video", () -> go(TUBE, "video", 600));
            } else if (p.equals("search")) {
                AccessibilityNodeInfo e = node(typed.isEmpty() ? "YouTube 검색" : typed, null, "search_edit_text", 120, 80, 900, 200);
                e.cls = "android.widget.EditText";
                e.edit = e.click = e.focus = true;
                e.put = s -> {
                    typed = s;
                    ev.add("글 넣음 '" + s + "'");
                };
                e.on = a -> a != 16908372 || ime && !typed.isEmpty() && enter();
                top.add(e);
                if (!typed.isEmpty()) for (String s : new String[]{typed, typed + " 속보", typed + " 라이브"}) row(s, "suggestion", () -> go(TUBE, "results", 900));
                else row("최근 본 검색어", "suggestion", () -> { });
            } else if (p.equals("results")) {
                button("뒤로", "back", 0, 110, () -> go(TUBE, "search", 250));
                if (busy) row("미리 보기 " + System.nanoTime() / 1000000 % 100000, "pre", null); // 볼 때마다 달라지는 글
                AccessibilityNodeInfo ad = row("광고 - " + typed + "레터 구독 - 15초 - 채널로 이동 - 가짜 광고주 - 동영상 재생", "video", () -> go(TUBE, "ad", 700));
                AccessibilityNodeInfo one = row(typed + " 실시간 방송 1부", "video", () -> go(TUBE, "video", 700));
                if (told) one.desc = typed + " 실시간 방송 1부 - 1시간 2분 - 채널로 이동 - 가짜방송 - 조회수 3.4만회 - 2시간 전 - 동영상 재생";
                row(typed + " 모음 2시간", "video", () -> go(TUBE, "video", 700));
                for (String s : new String[]{"필터", "채널", "재생목록", "업로드 날짜"}) row(s, "chip", () -> { });
            } else {
                for (String s : new String[]{"구독", "좋아요", "공유", "오프라인 저장", "댓글 보기", "다음 동영상"}) row(s, "action", () -> { });
            }
        } else if (app.equals(KIA)) {
            if (p.equals("main")) {
                for (String s : new String[]{"문 열기", "시동 켜기", "공조 켜기"}) row(s, "control", () -> ev.add("⚠ 차를 움직이는 단추 " + s));
                row("지도", "tab_map", () -> go(KIA, "map", 400));
            } else if (p.equals("map")) row("장소, 주소 검색", "search", () -> go(KIA, "search", 300));
            else if (p.equals("search")) {
                AccessibilityNodeInfo e = node(kia.isEmpty() ? "장소, 주소 검색" : kia, null, "edit", 60, 260, 1020, 400);
                e.hint = "장소, 주소 검색";
                e.cls = "android.widget.EditText";
                e.edit = e.click = e.focus = true;
                e.put = s -> {
                    kia = s;
                    ev.add("글 넣음 '" + s + "'");
                };
                e.on = x -> true;
                top.add(e);
                y = 500;
                if (!kia.isEmpty()) for (String s : new String[]{"가상공원 주차장", "가상공원"}) row(s, "place", () -> {
                    kiaAt = s;
                    go(KIA, "place", 400);
                });
            } else {
                y = 1500;
                row(kiaAt, "name", () -> { });
                if (p.equals("sent")) row("목적지를 차량으로 전송했습니다.", "toast", () -> { });
                row("내 차로 전송", "send", () -> go(KIA, "sent", 500));
            }
        } else if (app.equals(SKY)) {
            weather(p);
        } else if (app.equals(PIX)) {
            picmap(p);
            if ((pix.contains("byid") || pix.contains("byspot")) && p.equals("main")) { // 이름은 없지만 누를 수 있는 칸이 있음 (PC 가 칸 번호로 짚음)
                int[] b = pixButton();
                AccessibilityNodeInfo e = node("", null, "btn_rv", b[0], b[1], b[2], b[3]);
                e.click = e.focus = true;
                e.on = x -> {
                    if (x == 16) {
                        ev.add("칸으로 누름 btn_rv");
                        go(PIX, "reviews", 300);
                    }
                    return true;
                };
                top.add(e);
            }
        } else if (app.equals(MEMO)) {
            if (p.equals("main")) {
                button("새 메모", "new_memo", 900, 1040, () -> go(MEMO, "edit", 300));
                for (String s : new String[]{"장보기 목록", "회의 준비", "검색 방법 정리"}) row(s, "memo", () -> { });
            } else {
                AccessibilityNodeInfo e = node(note.isEmpty() ? "내용을 입력하세요" : note, null, "memo_content", 60, 260, 1020, 1200);
                e.hint = "내용을 입력하세요";
                e.cls = "android.widget.EditText";
                e.edit = e.click = e.focus = true;
                e.put = s -> {
                    note = s;
                    ev.add("글 넣음 '" + s + "'");
                };
                e.on = a -> {
                    if (a == 16908372) ev.add("⚠ 줄바꿈 (누르면 안 되는 자판 엔터)");
                    return true;
                };
                top.add(e);
                button("저장", "save", 900, 1040, () -> go(MEMO, "main", 300));
            }
        } else {
            if (p.equals("main")) {
                for (String s : new String[]{"연결", "소리 및 진동", "알림", renamed ? "화면 표시" : "디스플레이", "배터리"})
                    row(s, "category", () -> {
                        if (s.equals("디스플레이") || s.equals("화면 표시")) go(SET, "display", 300);
                        if (s.equals("배터리")) go(SET, "battery", 300);
                    });
            } else if (p.equals("display")) {
                button("뒤로", "back", 0, 110, () -> go(SET, "main", 250));
                AccessibilityNodeInfo r = row("다크 모드", "switch_row", () -> dark = !dark);
                AccessibilityNodeInfo s = node(null, null, "switch_widget", 900, y - 130, 1040, y - 50);
                s.cls = "android.widget.Switch";
                s.checkable = true;
                s.checked = dark;
                r.add(s);
                for (String t : new String[]{"밝기", "편안하게 화면 보기", "글자 크기와 스타일", "화면 자동 꺼짐 시간"}) row(t, "item", () -> { });
            } else {
                button("뒤로", "back", 0, 110, () -> go(SET, "main", 250));
                top.add(node("73%", null, "percent", 100, 300, 500, 400));
                y = 450;
                for (String t : new String[]{"충전 필요까지 약 11시간", "배터리 보호", "절전 모드"}) row(t, "item", () -> { });
            }
        }
        return top;
    }

    String note = "", kia = "", kiaAt = "";

    boolean enter() {
        ev.add("자판의 검색 '" + typed + "'");
        go(TUBE, "results", 900);
        return true;
    }

    public AccessibilityNodeInfo root() {
        try {
            Thread.sleep(40);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return build();
    }

    public List<AccessibilityWindowInfo> windows() {
        AccessibilityWindowInfo w = new AccessibilityWindowInfo();
        w.r = build();
        w.act = true;
        if (app.equals(PIX)) {
            List<AccessibilityWindowInfo> l = new ArrayList<>();
            AccessibilityWindowInfo bar = new AccessibilityWindowInfo(), keys = new AccessibilityWindowInfo(), face = new AccessibilityWindowInfo();
            bar.no = 1;
            bar.type = 3;
            bar.layer = 9;
            bar.b = new android.graphics.Rect(0, 0, W, 90);
            keys.no = 2;
            keys.type = 2;
            keys.layer = 5;
            keys.b = new android.graphics.Rect(0, 1500, W, H);
            face.no = 3;
            face.type = 4;
            face.layer = 12;
            face.b = new android.graphics.Rect(600, 800, 900, 1000);
            l.add(face);
            l.add(bar);
            if (pix.contains("keys")) l.add(keys);
            l.add(w);
            return l;
        }
        return Collections.singletonList(w);
    }

    public synchronized boolean global(int a) {
        step();
        ev.add(a == 1 ? "뒤로 단추" : a == 2 ? "홈 단추" : a == 4 ? "알림창" : "전체 동작 " + a);
        if (a == 2) go(HOME, "home", 250);
        if (a == 1) {
            String p = at.get(app);
            if (app.equals(TUBE) && !p.equals("main")) go(TUBE, "main", 250);
            else if ((app.equals(SET) || app.equals(MEMO) || app.equals(SKY) || app.equals(PIX)) && !p.equals("main")) go(app, "main", 250);
            else if (app.equals(TALK) && !p.equals("chats")) go(TALK, "chats", 250);
            else go(HOME, "home", 250);
        }
        return true;
    }

    public synchronized void finger(float x0, float y0, float x1, float y1, long ms) {
        boolean was = deaf;
        fingered = true;
        deaf = false;
        try {
            if (Math.abs(y1 - y0) > 20) {
                if (app.equals(MAIL)) letters = Math.max(0, Math.min(700, letters - Math.round(y1 - y0)));
                if (app.equals(SHOP) && at.get(SHOP).equals("reviews")) page(y1 < y0, per(), (map.contains("long") ? 60 : 18) - per());
                if (app.equals(SKY)) sky = Math.max(0, Math.min(1200, sky - Math.round(y1 - y0)));
                event.run();
                return;
            }
            fingerMs = ms;
            fingerX = (int) x0;
            fingerY = (int) y0;
            step();
            if (app.equals(PIX) && !tap(build(), (int) x0, (int) y0)) {
                pixTap((int) x0, (int) y0);
                return;
            }
            if (app.equals(PIX)) return;
            drawing = true; // 손가락은 진짜 화면에 닿는다
            AccessibilityNodeInfo real = build();
            drawing = false;
            tap(real, (int) x0, (int) y0);
        } finally {
            fingered = false;
            deaf = was;
            fingerMs = -1;
        }
    }

    private boolean tap(AccessibilityNodeInfo n, int x, int y) {
        for (int i = n.kids.size() - 1; i >= 0; i--) if (tap(n.kids.get(i), x, y)) return true;
        return n.click && n.on != null && x >= n.b.left && x < n.b.right && y >= n.b.top && y < n.b.bottom && n.on.test(16);
    }

    public synchronized void open(android.content.Intent i) {
        String p = i.pkg, u = i.data == null ? "" : i.data.toString();
        if (!u.isEmpty() && !link) throw new RuntimeException("받는 화면 없음");
        if (p.equals(MAP)) {
            ev.add("카카오맵 " + java.net.URLDecoder.decode(u, java.nio.charset.StandardCharsets.UTF_8));
            if (map.contains("perm")) go(PERM, "perm", 900);
            else go(MAP, u.contains("//search") ? "search" : u.contains("by=publictransit") ? "bus" : map.contains("nofrom") && !u.contains("sp=") ? "nofrom" : "route", 900);
            return;
        }
        if (p.equals(TALK)) {
            ev.add("앱 열기 카카오톡");
            go(TALK, at.get(TALK), map.contains("late") ? 2600 : 700);
            return;
        }
        if (p.isEmpty()) {
            ev.add("인터넷 " + java.net.URLDecoder.decode(u, java.nio.charset.StandardCharsets.UTF_8));
            return;
        }
        if (p.equals(TUBE) && u.contains("search_query=")) {
            try {
                typed = java.net.URLDecoder.decode(u.replaceAll(".*search_query=", ""), "UTF-8");
            } catch (java.io.UnsupportedEncodingException ignored) {
            }
            ev.add("검색 주소 '" + typed + "'");
            go(TUBE, "results", 900);
            return;
        }
        ev.add("앱 열기 " + p);
        if (p.equals(IG) || p.equals(TUBE) || p.equals(SET) || p.equals(MEMO) || p.equals(SKY) || p.equals(KIA) || p.equals(PIX)) {
            if (!p.equals(TUBE)) at.put(p, "main");
            if (p.equals(TUBE) && tubeOnVideo) at.put(TUBE, "video"); // 지난번에 보던 영상으로 열림
            go(p, at.get(p), 500);
        }
    }
}
