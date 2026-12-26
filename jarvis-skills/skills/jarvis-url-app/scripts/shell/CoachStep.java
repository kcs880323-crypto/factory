package app.jarvis.urlapp;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 1.28 식당 예약 화면을 폰이 직접 보고 다음에 누를 곳을 정한다 (안드로이드 없이 시험 가능).
 * 찰스님 캡처 "이거 왜 예약이 안 되는 거야": 캐치테이블은 가게를 찾아 놓고 안내 팝업(글자 없는 ✕)을 못 닫았고,
 * 네이버지도는 눌러도 안 바뀌는 단추에서 PC 가 '되풀이'라며 끝냈다 → 뻔한 단계는 PC 에 묻지 않고 폰이 한다. 모르는 화면만 PC 에 묻는다.
 * 예약 신청·확정은 여기서도 늘 확인 카드를 거친다 (press = CoachService.click 의 확인 길).
 */
final class CoachStep {
    private CoachStep() {
    }

    /** 화면의 한 조각 (화면에 나온 순서). */
    static final class Cell {
        String text = "", desc = "", id = "", kind = ""; // kind = 1.34 이름에 붙어 있던 업종
        int l, t, r, b, up = -1; // up = 감싸는 칸의 차례 (없으면 -1)
        boolean click, edit, on, enabled = true; // click = 자기나 바로 바깥 작은 칸이 누를 수 있음, on = 이미 골라져 있음
        boolean box, radio; // 1.35 네모 칸(켜고 끄기) · 하나만 고르는 동그라미
        boolean own; // 1.36 (바깥 칸이 아니라) 제가 직접 누를 수 있는 칸인지
        boolean more; // 1.45 이 줄은 오른쪽으로 더 있음 (줄 밖으로 넘친 칸을 뺐다)
        boolean eye; // 1.42 글로는 안 읽혀 화면 그림에서 본 네모 칸인지 (on 도 그림에서 본 것)

        String s() {
            return (text.isEmpty() ? desc : text).replaceAll("[\\u200b-\\u200f\\u2060-\\u206f]", "").replaceAll("[\\s\\u00a0\\u202f\\u3000]+", " ").trim(); // 1.32 캐치테이블 달력은 '29' 뒤에 안 보이는 빈칸(nbsp)이 붙는다
        }

        int cx() {
            return (l + r) / 2;
        }

        int cy() {
            return (t + b) / 2;
        }

        int w() {
            return r - l;
        }

        int h() {
            return b - t;
        }
    }

    static long ahead; // 시험에서만 시계를 앞당긴다

    private static long now() {
        return System.currentTimeMillis() + ahead;
    }

    static final String ASK = "ask", TICK = "tick", FILL = "fill", SIGN = "sign", UP = "up"; // 1.35 신청서: 찰스님께 묻기 · 네모 칸 체크 · 답을 적기 · 확인 카드 한 장 · 위로 올리기
    static final String CLOSE = "close", TAP = "tap", PRESS = "press", CHOOSE = "choose", SWIPE = "swipe", DOWN = "down", WAIT = "wait", END = "end", HELP = "help", GOODS = "goods"; // GOODS = 1.47 예약 상품이 여럿이라 찰스님께 여쭙기 · HELP = 1.36 찰스님께 한 번 눌러 달라고 부탁하고 지켜보기

    /** 다음에 할 일. CHOOSE = 인원·날짜·시간 고르기(한 번만), TAP = 들어가기, PRESS = 예약·다음 단추(확인 카드를 거칠 수 있음), SWIPE = cell 줄을 왼쪽으로 밀기. */
    static final class Move {
        final String kind, why;
        final int cell;
        boolean ask; // 1.32 약관 동의처럼 꼭 확인 카드를 거칠 누르기
        boolean held; // 1.36 자리만 잡고 신청서를 여는 누르기 (확인 카드는 신청서에서 한 번만)
        int max; // 1.36 누른 뒤·기다릴 때 화면이 그대로면 몇 ms 까지 볼지 (0 = 보통)
        int from = -1, to = -1; // 1.32 SWIPE: 줄 안에서 어디서 어디로 (넓은 화면에서는 창 밖을 밀지 않게)

        Move(String kind, int cell, String why) {
            this.kind = kind;
            this.cell = cell;
            this.why = why;
        }
    }

    /** 앱 하나에서 예약하는 동안의 기억. */
    static final class Mem {
        final Set<String> tried = new HashSet<>();
        final TreeSet<String> times = new TreeSet<>();
        boolean shop, reserve, people, date, time; // 가게 화면에 왔는지 · 예약 단추를 봤는지 · 고른 것
        int swipes, months, looks, redo, again, under;
        int waits, typed, enters, opens, sheets, downs; // 1.30 검색·결과 목록
        int stale, reopens, nones, requeries, boots; // 1.31 옛 검색어가 남은 화면 · 결과 없음
        boolean entered; // 검색 칸에 글을 넣었는지
        boolean ghost, gDate, gPeople, gTime, gWent; // 1.44 예약 창이 글로 안 읽혀 사진으로 봄 · 사진으로 고른 것 · 시간까지 고르고 다음으로 넘어갔는지
        int ghosts, ghostAt = -1; // 1.47 같은 자리에서 '예약 창이 읽힘'을 되풀이한 횟수 · 그때까지 한 일의 수
        final java.util.Map<String, Good> goods = new java.util.LinkedHashMap<>(); // 1.47 '예약' 탭에서 본 상품들
        int goodDowns, goodTaps, goodWaits; // 1.47 상품을 찾아 내려 본 횟수 · 상품을 누른 횟수 · 열리기를 기다린 횟수
        String goodKey = "", goodLast = ""; // 1.47 상품을 누를 때의 화면 · 내려 보기 전의 화면
        int gBad; // 1.44 사진에서 다른 날짜·시간·인원을 누르려 한 횟수
        int peeks; // 1.43 인원이 맞게 골라졌는지 그림으로 본 횟수
        int opening, presses, back; // 1.32 예약 단추를 누른 뒤 창이 뜨는 중 · 예약 단추를 누른 횟수 · 인원 줄을 왼쪽으로 되돌린 횟수
        boolean sheet; // 1.32 고르는 창을 봤는지 (닫혔으면 다시 연다)
        int after, grey, settle, coming, finds, notice, day; // 1.32 시간을 고른 뒤 다음 창 기다리기 · 시간 단추가 꺼져 있는 동안 · 창이 덜 뜬 동안 · 가게 화면이 뜨는 동안 · 마지막 단추 찾아 내리기 · 시간 대신 뜬 안내 글 · 날짜를 다시 고른 횟수
        String tel = "", from = "", label = "", seen = "", old = "", title = ""; // 전화 · 1.32 예약 단추를 누른 화면과 그 단추
        boolean blind; // 1.32 골라진 날이 표시되지 않는 달력인지
        int detours; // 1.53 광고·기획전 화면으로 빠져 되돌아온 횟수
        int hits; // 1.34 가게 줄을 누른 횟수
        int hitsAll, shopHelps; // 1.36 다시 검색한 것까지 모두 합쳐 누른 횟수 · 가게를 눌러 달라고 부탁한 횟수
        long hitAt; // 1.36 그때
        boolean mid; // 1.35 가게 줄을 가운데로 옮겨 봤는지
        String tapped = ""; // 1.34 가게 줄을 누를 때의 화면
        long bareAt; // 1.45 달력·인원은 있는데 시간표만 안 읽히기 시작한 때
        boolean unread, unreadOnce, over; // 1.45 새로 읽어도 시간표가 안 읽힘 · 한 번이라도 그랬는지 · 줄이 창 오른쪽 밖으로 더 있음
        int left, right; // 1.36 신청서의 너비 (신청 단추가 보일 때 본 것)
        boolean tabbed; // 1.34 가게 화면의 탭을 봤는지
        int fresh, first3; // 1.32 그때 시간표가 바뀌기를 기다린 횟수 · 처음 시간표가 뜨기를 기다린 횟수
        boolean repress; // 1.32 그 단추를 한 번 다시 눌렀는지
        boolean form, wasOff, whenOk; // 1.35 신청서를 봤는지 · 신청 단추가 꺼져 있었는지 · 신청서의 날짜·시간·인원이 맞는지
        int blinds; // 1.37 화면이 비어 읽혀 다시 읽은 횟수
        int scans, retime, words, ups; // 1.35 신청서를 밀어 올린 횟수 · 시간을 다시 누른 횟수 · 최근 검색어를 누른 횟수 · 약관을 찾아 올린 횟수
        final List<String> agree = new ArrayList<>(); // 1.35 신청서에서 본, 꼭 동의해야 하는 약관 (승인받은 뒤에만 체크)
        final Set<String> signedBox = new HashSet<>(); // 1.35 승인받고 체크한 약관
        int eyes, had = -1, redone; // 1.42 신청서를 그림으로 본 횟수 · 신청이 안 됐을 때까지 체크한 개수 · 그 뒤 다시 체크한 개수
        boolean slid, unlit; // 1.42 '예약하기'를 눌렀더니 말없이 화면만 옮겨졌는지(= 빠진 칸이 있음) · 켜져 있어야 할 약관이 꺼져 있는 것을 봤는지
        String slidSec; // 1.42 화면이 옮겨 간 자리에서 비어 있던 첫 칸의 묶음 (거기가 빠진 곳)
        String slidAt = ""; // 1.42 그때 화면이 멈춘 자리
        String sec = "", ask = "", bottom = "", old2 = ""; // 1.35 신청서에서 지금 보는 묶음 · 그 묶음의 질문 · 맨 아래까지 봤는지 보려고 · 날짜·인원을 고르기 전의 시간표
        long choseAt; // 1.35 날짜·인원을 고른 때 (그 뒤에 뜬 시간표만 믿는다)
        boolean gap; // 1.35 그 뒤에 시간표가 한 번 비었는지 (= 새로 불러왔다)
        final java.util.Map<String, String> secOf = new java.util.HashMap<>(); // 1.35 신청서 글 → 묶음
        int shake; // 1.36 확인 창에 다르게 나온 것 (1 인원 · 2 날짜) — 화면에는 맞게 골라져 있으므로 옆의 것을 눌렀다가 다시 고른다
        boolean preset; // 1.36 주소로 열어 날짜·인원이 이미 골라진 채인지 (확인 창이 다르다고 하면 끈다)
        long askAt, pressAt; // 1.36 '방문이 맞으신가요' 창을 처음 본 때 · 그 창의 [확인]을 누른 때
        int oks, helps; // 1.36 [확인]을 누른 횟수 · 직접 눌러 달라고 부탁한 횟수
        String lost = ""; // 1.36 그 창에서 아직 못 읽은 것
        final List<String> deep = new ArrayList<>(); // 1.36 그 창의 글 전부 (화면에 안 보인다고 표시된 것까지)

        /** 1.35 기다리기 횟수들. 화면이 바뀌자마자 다시 보므로, 실제로 기다린 시간이 모일 때만 횟수가 늘게 되돌린다. */
        int[] counts() {
            return new int[]{waits, stale, nones, boots, opening, after, grey, settle, coming, notice, fresh, first3};
        }

        void restore(int[] n) {
            waits = n[0];
            stale = n[1];
            nones = n[2];
            boots = n[3];
            opening = n[4];
            after = n[5];
            grey = n[6];
            settle = n[7];
            coming = n[8];
            notice = n[9];
            fresh = n[10];
            first3 = n[11];
        }

        /** 같은 화면에서 같은 일은 한 번만 (처음이면 true). */
        boolean first(String key) {
            return tried.add(key);
        }

        /** 어디까지 갔는지 — 못 했을 때 찰스님께 그대로 말한다. */
        String where(String app) {
            if (time) return "인원·날짜·시간은 골랐는데 다음 화면에서 막혔어요.";
            if (people || date) return "예약 화면에서 " + (people ? "인원" : "") + (people && date ? "·" : "") + (date ? "날짜" : "") + "까지 골랐는데 " + (date ? "시간" : "날짜") + "에서 막혔어요.";
            if (reserve) return "예약 단추는 있었는데 인원·날짜 고르는 화면에서 막혔어요.";
            if (shop) return "가게 화면까지 갔는데 온라인 예약 단추가 안 보였어요 — 전화 예약만 받는 곳일 수 있어요.";
            return "가게 화면까지 가지 못했어요.";
        }
    }

    // ---------- 떨어진 글자 붙이기 (1.32) ----------

    private static final Pattern NUM_PART = Pattern.compile("^(?:성인 ?|인원 ?)?\\d{1,3}$"), YEAR_PART = Pattern.compile("^20\\d{2} ?년?$"), UNIT_PART = Pattern.compile("^(명|인|석|개|시|분|원)( .{0,60})?$");

    /**
     * 1.32 (찰스님 기록 00:11:46: 날짜는 골랐는데 인원에서 멈춤) 안드로이드는 웹의 '4명' 동그라미를 [이름 없는 라디오 단추] + '4' + '명' 세 조각으로 읽는다.
     * ① 바로 붙은 숫자와 단위를 한 글자 칸으로 ② 이름 없는 단추 안에 글이 하나뿐이면 그 글을 단추의 이름으로. 칸의 수와 차례는 그대로다 (refs 와 짝).
     */
    static void tidy(List<Cell> c) {
        for (Cell x : c) { // 1.34 '송도갈비 문정역점육류,고기요리' → 이름 + 업종
            String[] un = x.edit ? null : CoachBook.unglue(x.s());
            if (un == null) continue;
            x.text = un[0];
            x.desc = "";
            x.kind = un[1];
        }
        for (int i = 0; i + 1 < c.size(); i++) {
            Cell a = c.get(i);
            if (a.edit || !a.desc.isEmpty() || !NUM_PART.matcher(a.s()).matches()) continue;
            int k = i + 1;
            while (k + 1 < c.size() && k < i + 3 && c.get(k).s().isEmpty() && !c.get(k).edit) k++; // 1.36 사이에 글 없는 칸이 끼어 있어도
            Cell u = c.get(k);
            if (u.edit || !u.desc.isEmpty() || !UNIT_PART.matcher(u.s()).matches()) continue;
            if (Math.abs(a.cy() - u.cy()) > a.h() / 2 || u.l - a.r < -4 || u.l - a.r > Math.max(8, a.h() * 2 / 3)) continue;
            a.text = a.s() + u.s();
            a.l = Math.min(a.l, u.l);
            a.t = Math.min(a.t, u.t);
            a.r = Math.max(a.r, u.r);
            a.b = Math.max(a.b, u.b);
            a.click |= u.click;
            a.on |= u.on;
            a.enabled &= u.enabled;
            u.text = "";
            u.click = false;
        }
        for (int i = 0; i + 1 < c.size(); i++) { // 1.35 신청서는 '[필수]' + '개인정보 제3자 제공' + ' 동의' 로 쪼개져 읽힌다 (실제 화면) → 한 줄로
            Cell a = c.get(i);
            if (a.edit || a.box || a.radio || !a.s().matches("\\[(필수|선택)\\]")) continue;
            StringBuilder b = new StringBuilder(a.s());
            for (int k = i + 1; k < c.size() && k <= i + 4; k++) {
                Cell y = c.get(k);
                if (y.edit || y.box || y.radio || y.click && !a.click || y.s().isEmpty() || y.t >= a.b || y.b <= a.t || y.l < a.l - 4 || y.s().matches("\\[(필수|선택)\\].*")) break;
                b.append(' ').append(y.s());
                a.r = Math.max(a.r, y.r);
                a.b = Math.max(a.b, y.b);
                a.on |= y.on;
                a.enabled &= y.enabled;
                y.text = y.desc = "";
                y.click = false;
            }
            a.text = b.toString();
            a.desc = "";
        }
        for (int i = 0; i + 1 < c.size(); i++) { // ③ 네이버 달력 제목 '2026' + '. ' + '12'
            Cell a = c.get(i);
            if (a.edit || !YEAR_PART.matcher(a.s()).matches()) continue;
            int k = i + 1;
            if (k + 1 < c.size() && c.get(k).s().matches("[.년/\\- ]{1,3}")) k++;
            Cell u = c.get(k);
            if (!u.s().matches("(0?[1-9]|1[0-2]) ?월?") || Math.abs(a.cy() - u.cy()) > a.h() / 2 || u.l < a.r - 4 || u.l - a.r > a.h() * 2) continue;
            a.text = a.s() + (k > i + 1 ? c.get(i + 1).s() : a.s().endsWith("년") ? "" : ".") + " " + u.s();
            a.r = Math.max(a.r, u.r);
            for (int q = i + 1; q <= k; q++) c.get(q).text = "";
        }
        for (int i = 0; i < c.size(); i++) {
            Cell x = c.get(i);
            if (!x.click || x.edit || !x.s().isEmpty()) continue;
            int in = -1, many = 0;
            for (int k = i + 1; k < c.size() && k <= i + 8; k++) {
                Cell y = c.get(k);
                if (y.cx() < x.l || y.cx() >= x.r || y.cy() < x.t || y.cy() >= x.b || y.s().isEmpty() && !y.click) continue;
                many++;
                in = k;
            }
            if (many != 1) continue;
            Cell y = c.get(in);
            if (y.click || y.edit || y.s().isEmpty() || y.s().length() > 24 || x.h() > y.h() * 6) continue;
            x.text = y.text;
            x.desc = y.desc;
            x.enabled &= y.enabled;
            y.text = "";
            y.desc = "";
        }
    }

    // ---------- 팝업 ----------

    private static final Pattern NEVER = Pattern.compile("^(다시 ?보지 ?않기|(오늘|하루)( ?하루)?(은|는|동안)? ?(그만 ?보기|보지 ?않기|열지 ?않기|안 ?보기)|더 ?이상 ?보지 ?않기|(1|7|일|일주)일?(간|동안)? ?(그만 ?보기|보지 ?않기|안 ?보기)|나중에( ?(하기|할게요|보기|볼게요|받기))?|다음에( ?(하기|할게요))|건너뛰기|skip|괜찮아요|관심 ?없(음|어요))$", Pattern.CASE_INSENSITIVE);
    private static final Pattern SHUT = Pattern.compile("^((팝업|모달|배너|안내|창|레이어|광고)? ?(창 ?)?닫기( ?버튼)?|close( ?(button|popup|modal))?|dismiss|✕|✖|×|x)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern SHUT_ID = Pattern.compile("(?i)(^|[^a-z])(btn_?|button_?|img_?|iv_?|ib_?)?(close|dismiss)([^a-z]|$)|closeButton|CloseBtn|btnClose");

    /** 로그인·본인 인증·결제 화면은 안내 창이 아니다 — 닫지 않고 찰스님께 넘긴다. */
    private static final Pattern GATE = Pattern.compile("로그인|본인 ?인증|인증 ?번호|시작하기|비밀번호|결제|예약금");

    /** 1.29 걸러 보기 줄의 작은 단추인지 — 캐치테이블 지도 화면의 '예약금 0원 결제'·'자동결제' 단추를 결제 화면으로 잘못 봐서 안내 창을 못 닫던 것. */
    private static boolean chip(List<Cell> c, int i) {
        Cell x = c.get(i);
        int n = 0;
        for (Cell y : c) if (y != x && y.click && !y.s().isEmpty() && y.s().length() <= 12 && Math.abs(y.cy() - x.cy()) <= Math.max(6, x.h() / 2) && !y.s().equals(x.s())) n++;
        return n >= 3;
    }

    /** 누를 수 있는 상태인지 — 글자 칸은 켜져 있어도 감싼 단추가 꺼져 있으면(마감 시간) 아님. */
    static boolean live(List<Cell> c, int i) {
        Cell x = c.get(i);
        if (!x.enabled) return false;
        for (int a = x.up, n = 0; a >= 0 && n < 3; a = c.get(a).up, n++) if (!c.get(a).enabled && c.get(a).s().contains(x.s())) return false;
        return true;
    }

    /** 뒤에 나온(위에 얹힌) 다른 누를 것이 이 칸의 한가운데를 덮고 있는지 — 네이버 예약 창은 시간 단추가 '닫기·다음' 줄 밑에 깔린다. */
    static boolean covered(List<Cell> c, int i) {
        return covered(c, i, false);
    }

    /** form = 신청서: 뒤에 깔린 가게 화면의 링크는 덮은 것으로 보지 않는다 (1.42). */
    private static boolean covered(List<Cell> c, int i, boolean form) {
        Cell x = c.get(i);
        int low = 0, wide = 0;
        for (Cell y : c) {
            low = Math.max(low, y.b);
            wide = Math.max(wide, y.r);
        }
        for (int k = i + 1; k < c.size(); k++) {
            Cell y = c.get(k);
            if (!y.click || y.s().isEmpty() || y.cx() == x.cx() && y.cy() == x.cy() || form && SNS.matcher(y.s()).find()) continue;
            if (part(x, y)) continue;
            if (y.t > low * 0.85 && y.w() > wide * 0.3 && x.cy() >= y.t - 4 && x.cy() - y.cy() > y.h() / 3 && !y.s().contains(x.s())) return true; // 맨 아래 단추 줄의 바탕에 깔림
            if (x.cx() < y.l || x.cx() >= y.r || x.cy() < y.t || x.cy() >= y.b) continue;
            if (!x.s().isEmpty() && y.s().contains(x.s())) continue; // 줄 전체를 덮는 투명 단추 (같은 곳)
            int a = y.up;
            while (a > i) a = c.get(a).up;
            if (a != i) return true; // 제 안의 칸이 아니면 덮은 것
        }
        return false;
    }

    /** 1.44 (기록 22:24:49: '99+ 메일' 아이콘이 제 안의 '메일' 글에 깔렸다고 다섯 번이나 안 누름) y 가 x 의 한 부분인지: 글이 x 의 글에 들어 있고 자리도 x 안. */
    private static boolean part(Cell x, Cell y) {
        return !x.s().isEmpty() && x.s().contains(y.s()) && y.l >= x.l - 6 && y.t >= x.t - 6 && y.r <= x.r + 6 && y.b <= x.b + 6;
    }

    private static final Pattern MAP_WORD = Pattern.compile("지도|지도 ?레이어|거리뷰 ?레이어.{0,6}|내 ?위치로 ?이동|거리뷰 ?상세 ?보기|저장 ?장소"),
            MAP_OVER = Pattern.compile("(바로 ?)?예약(하기)?|다음|길찾기|전화|리뷰.{0,12}|로딩 ?중|불러오는 ?중|\\d+ ?명|.*(예약자|인원|날짜|일정|시간).*");

    /**
     * 1.44 (기록 22:28:25~55) 네이버 지도의 예약 창이 떠 있는데 뒤에 깔린 지도의 단추 열 개만 읽히는 때: 지도 단추가 셋 이상이고 가게·예약 글은 하나도 없음.
     * 이 단추들은 닫기(✕)가 아니다 ('지도 레이어'를 ✕로 알고 눌렀다).
     */
    static boolean shell(List<Cell> c) {
        int n = 0;
        for (Cell x : c) {
            if (MAP_WORD.matcher(x.s()).matches()) n++;
            else if (x.edit || MAP_OVER.matcher(x.s()).matches()) return false;
        }
        return n >= 3 && !formish(c);
    }

    private static final Pattern EYE_CLOCK = Pattern.compile("(오전|오후)? ?(\\d{1,2})(?::(\\d{2})|시(?: ?(\\d{1,2})분)?)"), EYE_DATE = Pattern.compile("(\\d{1,2}) ?[./월] ?(\\d{1,2})"), EYE_PEOPLE = Pattern.compile("^(\\d{1,2}) ?(명|인)$");

    /** 1.44 사진으로 찾아 누르려는 것이 부탁하신 날짜·시간·인원과 다르면 무엇이 다른지, 같거나 고르는 칸이 아니면 빈 글. */
    static String eyeWrong(CoachBook.Req r, String label) {
        String s = label == null ? "" : label.trim();
        Matcher p = EYE_PEOPLE.matcher(s), k = EYE_CLOCK.matcher(s), d = EYE_DATE.matcher(s);
        if (p.find()) return Integer.parseInt(p.group(1)) == r.people ? "" : "인원 " + s;
        if (k.find() && !r.time.isEmpty()) {
            int h = Integer.parseInt(k.group(2)), m = Integer.parseInt(k.group(3) != null ? k.group(3) : k.group(4) != null ? k.group(4) : "0"), want = min(r.time);
            boolean am = "오전".equals(k.group(1)), pm = "오후".equals(k.group(1));
            return h % 12 == want / 60 % 12 && m == want % 60 && !(am && want >= 720) && !(pm && want < 720) ? "" : "시간 " + s;
        }
        if (d.find() && !r.date.isEmpty()) {
            LocalDate w = LocalDate.parse(r.date);
            return Integer.parseInt(d.group(1)) == w.getMonthValue() && Integer.parseInt(d.group(2)) == w.getDayOfMonth() ? "" : "날짜 " + s;
        }
        return "";
    }

    /** 1.44 사진으로 하나 눌렀음을 적는다. */
    static void eyeDid(CoachBook.Req r, Mem m, String label) {
        String s = label == null ? "" : label.trim();
        if (EYE_PEOPLE.matcher(s).find()) m.gPeople = true;
        else if (EYE_CLOCK.matcher(s).find()) m.gTime = true;
        else if (EYE_DATE.matcher(s).find() || s.matches("\\d{1,2}") && !r.date.isEmpty() && Integer.parseInt(s) == LocalDate.parse(r.date).getDayOfMonth()) m.gDate = true;
        else if (m.gTime && s.matches(".*(다음|예약|확인|완료|신청).*")) m.gWent = true;
    }

    /** 1.44 아직 못 고른 것. */
    static String eyeLeft(CoachBook.Req r, Mem m) {
        return !m.gDate ? "날짜를 고르지 못한 상태" : !m.gPeople ? "인원 " + r.people + "명을 고르지 못한 상태" : !m.gTime ? CoachBook.clock(r.time) + " 자리를 찾지 못한 상태" : "[다음]을 누르지 못한 상태";
    }

    /** 1.44 사진으로만 보는 예약 창에서 PC 에 알려 줄 것: 고른 것과 남은 것. */
    static String eyeNeed(CoachBook.Req r, Mem m) {
        String did = (m.gDate ? "날짜 " : "") + (m.gPeople ? "인원 " : "") + (m.gTime ? "시간 " : "");
        String left = (m.gDate ? "" : "날짜 " + CoachBook.when(r) + ", ") + (m.gPeople ? "" : "인원 " + r.people + "명, ") + (m.gTime ? "" : "시간 " + CoachBook.clock(r.time) + ", ");
        return "이 예약 창은 UI 목록에 안 나온다 (목록은 뒤에 깔린 지도). 사진만 보고 판단. " + (did.isEmpty() ? "" : "이미 누른 것: " + did.trim() + ". ")
                + (left.isEmpty() ? "다 골랐으니 '다음' 단추를 누르기." : "아직 고를 것: " + left.substring(0, left.length() - 2) + ". 사진에 보이는 것 하나만 누르기, 안 보이면 scroll down.") + " 닫기·뒤로·지도 단추는 누르지 말기.";
    }

    /** 1.35 걸러 보기 단추 줄(한 줄에 셋 이상) 가운데 하나가 이 글과 겹쳐 있음 = 붙박이 막대 밑에 깔린 글. 누르면 막대가 받는다. */
    static boolean barred(List<Cell> c, int i) {
        Cell x = c.get(i);
        for (Cell y : c) {
            if (!y.click || y == x || y.s().isEmpty() || y.s().length() > 12 || y.s().equals(x.s()) || part(x, y) || Math.min(x.r, y.r) - Math.max(x.l, y.l) < 8 || Math.min(x.b, y.b) - Math.max(x.t, y.t) < x.h() * 0.2) continue;
            int n = 0;
            for (Cell z : c) if (z.click && !z.s().isEmpty() && z.s().length() <= 12 && Math.abs(z.cy() - y.cy()) <= 6 && Math.abs(z.h() - y.h()) <= 6) n++;
            if (n >= 3) return true;
        }
        return false;
    }

    private static boolean formish(List<Cell> c) {
        return !times(c, null).isEmpty() || peopleChips(c).size() >= 2 || days(c).size() >= 14;
    }

    /** 1.46 (기록 23:55:27) 검색 막대 안의 '닫기'(= 검색어 지우기)인지: 화면 위쪽이고 같은 줄에 '뒤로'나 검색 단추·글 칸이 있다. 펼친 폰은 화면이 낮아 막대가 맨 위 12% 보다 아래로 온다. */
    private static boolean clears(List<Cell> c, int i, int H) {
        Cell x = c.get(i);
        if (x.cy() > H * 0.25) return false;
        for (Cell y : c) if (y != x && Math.abs(y.cy() - x.cy()) < Math.max(x.h(), 30) * 0.7 && (y.edit || y.s().length() <= 20 && y.s().matches("뒤로( ?가기)?|.*(에이전트로 ?)?검색"))) return true;
        return false;
    }

    /** 읽을 글이 거의 없는 창 — 그림뿐인 안내 창이거나 아직 뜨는 중. */
    static boolean sparse(List<Cell> c) {
        int n = 0;
        for (Cell x : c) {
            if (x.edit) return false;
            if (x.s().length() > 1 && !SHUT.matcher(x.s()).matches()) n++;
        }
        return n <= 6;
    }

    /**
     * 화면을 덮은 안내·광고 창을 닫을 곳. hard = 화면이 안 바뀌어 막혔을 때 (더 넓게 찾는다). 없으면 null.
     * 예약 창(인원·날짜·시간)에도 '닫기'가 있으므로 그 화면에서는 '다시 보지 않기' 같은 말만.
     */
    static Move popup(List<Cell> c, int W, int H, boolean hard) {
        for (int i = c.size() - 1; i >= 0; i--) if (c.get(i).enabled && NEVER.matcher(c.get(i).s()).matches()) return new Move(CLOSE, i, "안내 창 '" + c.get(i).s() + "'");
        if (shell(c) || applyModal(c) >= 0) return null; // 1.44 '예약 신청'이 든 창의 닫기는 예약을 버리는 단추다
        if (formish(c) || applying(c)) return null; // 1.35 신청서의 '닫기'는 예약을 버리는 단추다
        for (int i = layer(c, W, H); i < c.size(); i++) if (GATE.matcher(c.get(i).s()).find() && c.get(i).s().length() < 40 && !chip(c, i) && !(FREE.matcher(c.get(i).s()).matches() && !lastPage(c))) return null;
        boolean thin = sparse(c);
        for (int i = c.size() - 1; i >= 0; i--) {
            Cell x = c.get(i);
            boolean named = SHUT.matcher(x.s()).matches() || x.s().isEmpty() && x.click && SHUT_ID.matcher(x.id).find();
            if (!named || x.w() > W * 0.95 && x.h() > H * 0.3) continue;
            boolean bar = x.cy() < H * 0.12; // 맨 위 막대의 '닫기'는 인터넷 창 자체를 닫는다
            if (clears(c, i, H)) continue; // 1.46
            boolean mid = icon(x, W) && Math.abs(x.cx() - W / 2) < W * 0.05 && x.cy() > H * 0.45 && x.cy() < H * 0.95; // 1.29 실제 이름은 '닫기'인 가운데 아래 동그라미
            if (mid || thin && !bar || hard && !bar || over(c, i)) return new Move(CLOSE, i, "창 닫기" + (x.s().isEmpty() ? "" : " '" + x.s() + "'"));
        }
        for (int i = c.size() - 1; i >= 0; i--) { // 글자 없는 ✕ (캐치테이블 안내 창: 가운데 아래 동그라미)
            Cell x = c.get(i);
            if (!x.click || !x.s().isEmpty() || !icon(x, W)) continue;
            boolean mid = Math.abs(x.cx() - W / 2) < W * 0.05 && x.cy() > H * 0.45 && x.cy() < H * 0.95;
            if (mid && (thin || over(c, i) || hard)) return new Move(CLOSE, i, "가운데 아래 ✕ 모양 단추");
        }
        if (thin) { // 창의 오른쪽 위 ✕
            int best = -1;
            for (int i = 0; i < c.size(); i++) {
                Cell x = c.get(i);
                if (x.click && x.s().isEmpty() && icon(x, W) && x.cx() > W * 0.72 && x.cy() > H * 0.05 && x.cy() < H * 0.55 && (best < 0 || x.t < c.get(best).t)) best = i;
            }
            if (best >= 0 && (hard || c.size() <= 12)) return new Move(CLOSE, best, "오른쪽 위 ✕ 모양 단추");
        }
        return null;
    }

    private static final Pattern FREE = Pattern.compile("예약금 ?(0 ?원|없음)( ?결제)?");

    /** 1.32 화면 전체를 덮은 막의 자리 (그 뒤에 나오는 칸이 창 안의 것). 막이 없으면 0. 뒤에 깔린 목록의 '예약금 0원' 표시를 결제 창으로 보고 안내 창을 못 닫던 것. */
    private static int layer(List<Cell> c, int W, int H) {
        for (int i = c.size() - 1; i > 0; i--) if (c.get(i).click && c.get(i).w() >= W * 0.95 && c.get(i).h() >= H * 0.85 && (c.get(i).s().isEmpty() || SHUT.matcher(c.get(i).s()).matches())) return i;
        return 0;
    }

    /** 같은 화면의 같은 창은 한 번만 닫아 본다. */
    static Move popupOnce(List<Cell> c, int W, int H, Mem m, boolean hard) {
        for (Cell x : c) if (SURE.matcher(x.s()).find()) return null; // 1.32 '최종 확정하시겠어요?' 창의 '다시 보지 않기'는 안내 창의 것이 아니다
        if (opening(c, m) && !hard) return null; // 1.32 예약 창이 올라오는 중 ('닫기'만 먼저 뜬다) — 안내 창으로 보고 닫지 않는다
        Move p = popup(c, W, H, hard);
        return p != null && m.first("팝업" + hard + key(c) + p.why) ? p : null;
    }

    /** 예약 단추를 누른 뒤 아직 고르는 칸이 안 뜬 창인지. */
    private static boolean opening(List<Cell> c, Mem m) {
        if (m.opening > 0 && loading(c)) return true; // 네이버는 뒤에 가게 화면 글이 그대로 남아 있다
        if (m.opening <= 0 || formish(c) || !sparse(c)) return false;
        for (Cell x : c) if (NEVER.matcher(x.s()).matches()) return false;
        return true;
    }

    private static final Pattern LOADING = Pattern.compile("^(로딩 ?중|불러오는 ?중|로드 ?중|loading)[.… ]*$|^(예약|날짜|시간|자리|일정).{0,12}불러오(는|고) ?.{0,6}$", Pattern.CASE_INSENSITIVE);

    /** 1.32 화면이 아직 '로딩중'인지 (네이버 예약 창은 뜨는 동안 이 글과 '닫기'만 있다). */
    static boolean loading(List<Cell> c) {
        for (Cell x : c) if (LOADING.matcher(x.text.trim()).matches() || LOADING.matcher(x.desc.trim()).matches()) return true;
        return false;
    }

    /** 1.37 글이 하나도 안 읽히는 화면 (칸이 0개이거나 모두 이름이 없음). */
    static boolean blank(List<Cell> c) {
        for (Cell x : c) if (x.edit || !x.s().trim().isEmpty()) return false;
        return true;
    }

    static String key(List<Cell> c) {
        StringBuilder b = new StringBuilder();
        for (Cell x : c) b.append(x.s()).append('\n');
        return Integer.toHexString(b.toString().hashCode());
    }

    private static final Pattern[] SHEET_WORDS = {Pattern.compile("^예약 ?정보$"), Pattern.compile("^방문 ?목적"), Pattern.compile("매장 ?유의 ?사항"), Pattern.compile("^\\[필수\\]"), Pattern.compile("^다른 ?사람이 ?방문"),
            Pattern.compile("예약 ?찜|시간 ?내 ?예약을 ?완료"), Pattern.compile("^고객 ?요청 ?사항|^요청 ?사항"), Pattern.compile("^예약 ?대기$|예약 ?신청 ?후 ?레스토랑"), Pattern.compile("^(오늘|내일|모레|\\d{1,2}월 ?\\d{1,2}일).{0,8}· ?(오전|오후) ?\\d{1,2}시.{0,6}· ?\\d+ ?명")};

    /**
     * 1.35 (기록 08:56:18: 예약 신청서가 떴는데 코치가 '닫기'를 눌러 스스로 닫음) 캐치테이블의 예약 신청서인지 — '예약 정보·방문 목적·매장 유의사항·[필수]' 가운데 둘 이상.
     * 이 화면의 '닫기'는 절대 누르지 않는다.
     */
    static boolean applying(List<Cell> c) {
        int n = 0;
        for (Pattern p : SHEET_WORDS) for (Cell x : c) if (x.s().length() <= 80 && p.matcher(x.s()).find()) {
            n++;
            break;
        }
        return n >= 2;
    }

    /** 예약자·약관을 보는 마지막 화면인지 (가게 화면 맨 아래의 '이용약관'은 아님). */
    static boolean lastPage(List<Cell> c) {
        if (applying(c)) return true;
        StringBuilder b = new StringBuilder();
        for (Cell x : c) b.append(x.s()).append('\n');
        return FINAL_PAGE.matcher(b.toString().replaceAll("이용 ?약관|개인 ?정보 ?처리 ?방침", "")).find();
    }

    /** 고르는 칸(4명·23·오후 1시)이면 두 번 누르지 않는다 — 다시 누르면 풀릴 수 있다. */
    static boolean choosing(List<Cell> c) {
        return formish(c);
    }

    /** 칸의 자리까지 넣은 화면 표시 — 창이 아직 올라오는 중인지 보려고 (움직이는 동안 누르면 안 먹는다). */
    static String spots(List<Cell> c) {
        StringBuilder b = new StringBuilder();
        for (Cell x : c) b.append(x.s()).append(x.l / 6).append(',').append(x.t / 6).append('\n');
        return Integer.toHexString(b.toString().hashCode());
    }

    /** 1.35 자리에 더해 골라짐·꺼짐까지 넣은 화면 표시. 초·분이 줄어드는 숫자와 '몇 명이 보고 있어요'는 빼서 멈춘 화면을 멈췄다고 본다. */
    static String look(List<Cell> c) {
        StringBuilder b = new StringBuilder();
        for (Cell x : c) {
            String t = x.s();
            if (TICKER.matcher(t).matches()) t = "#";
            b.append(t).append(x.l / 6).append(',').append(x.t / 6).append(x.on ? "+" : "").append(x.enabled ? "" : "!").append('\n');
        }
        return Integer.toHexString(b.toString().hashCode());
    }

    private static final Pattern TICKER = Pattern.compile("[0-5]\\d|\\d{1,2}:[0-5]\\d(:[0-5]\\d)?|.{0,12}\\d+ ?명이 .{0,10}(보고|찾고|예약).{0,8}|\\d+분간 예약 찜.*");

    static boolean choice(String label) {
        String s = label == null ? "" : label.trim();
        return PEOPLE.matcher(s).matches() || CLOCK.matcher(s).matches() || DAYNUM.matcher(s).matches();
    }

    /** 기록에 남길 화면 요약: 짧은 글 몇 개와 글자 없는 단추 수 (전화번호는 가림). */
    static String digest(List<Cell> c) {
        StringBuilder b = new StringBuilder();
        int n = 0, blank = 0, hit = 0;
        for (Cell x : c) {
            String s = x.s();
            if (s.isEmpty()) blank++;
            if (x.click) hit++;
            if (s.length() < 2 || s.length() > 24 || n >= 16) continue;
            b.append(n++ == 0 ? "" : " / ").append(s.replaceAll("\\d{3,4}[- ]\\d{4}", "****"));
        }
        return "글·칸 " + c.size() + " · 누를 곳 " + hit + " · 글자 없는 단추 " + blank + " · " + b;
    }

    /** 1.35 신청서에서 막혔을 때 남길 기록: 단추와 물음 글 (사람 이름·전화가 적힌 줄은 뺀다). 다음에 고칠 수 있게 네모 칸이 어떻게 읽히는지도. */
    static String formLog(List<Cell> c) {
        StringBuilder b = new StringBuilder();
        int n = 0, box = 0, radio = 0, blank = 0;
        for (Cell x : c) {
            String s = x.s();
            box += x.box ? 1 : 0;
            radio += x.radio ? 1 : 0;
            blank += x.click && s.isEmpty() ? 1 : 0;
            if (s.length() < 2 || n >= 40 || x.edit || s.matches(".*(\\d{3,4}[- ]?\\d{4}|@).*") || s.matches("(예약자|방문자|이름).*|[가-힣]{2,4} ?\\(.*")) continue;
            b.append(n++ == 0 ? "" : " / ").append(x.eye ? "👁" : "").append(x.box ? (x.on ? "☑" : "☐") : x.radio ? (x.on ? "◉" : "○") : x.click ? (x.enabled ? "▷" : "▷꺼짐 ") : "").append(CoachPolicy.cut(s, 40));
        }
        StringBuilder q = new StringBuilder(); // 1.42 이름 없는 칸이 무엇으로 읽히는지 (신청이 안 될 때 까닭을 찾으려고)
        int k = 0;
        for (int i = 0; i < c.size() && k < 8; i++) {
            Cell x = c.get(i);
            if (!x.s().isEmpty() || x.edit || !x.click || x.w() > 400 || x.h() > 200) continue;
            String t = boxText(c, i);
            if (t.matches(".*(\\d{3,4}[- ]?\\d{4}|@).*") || t.matches("(예약자|방문자|이름).*|[가-힣]{2,4} ?\\(.*")) t = "?";
            q.append(k++ == 0 ? " · 빈 단추: " : ", ").append(x.eye ? x.on ? "☑" : "☐" : "▢").append(x.l).append(',').append(x.t).append('‹').append(CoachPolicy.cut(t, 16)).append('›');
        }
        return "신청서 — 칸 " + c.size() + " · 네모 " + box + " · 동그라미 " + radio + " · 이름 없는 단추 " + blank + " · " + b + q;
    }

    private static boolean icon(Cell x, int W) {
        int w = x.w(), h = x.h();
        return w > W * 0.025 && w < W * 0.17 && h > W * 0.025 && h < W * 0.17 && w < h * 1.7 && h < w * 1.7;
    }

    /** 뒤에 있어야 할 다른 누를 것(감싸는 칸이 아님) 위에 걸쳐 있는지 = 덮은 창의 단추. */
    private static boolean over(List<Cell> c, int i) {
        Cell x = c.get(i);
        for (int k = 0; k < i; k++) {
            Cell y = c.get(k);
            if (!y.click || y.s().isEmpty()) continue;
            if (!(x.l < y.r && y.l < x.r && x.t < y.b && y.t < x.b)) continue;
            int a = x.up;
            while (a > k) a = c.get(a).up;
            if (a != k) return true;
        }
        return false;
    }

    // ---------- 예약 창: 인원·날짜·시간 ----------

    private static final Pattern PEOPLE = Pattern.compile("^(?:성인 ?|인원 ?)?(\\d{1,2}) ?(?:명|인)(?: ?(?:선택됨|선택))?$");
    private static final Pattern CLOCK = Pattern.compile("^(오전|오후|점심|저녁|AM|PM)? ?(\\d{1,2})(?::(\\d{2})|시(?: ?(\\d{1,2})분)?)(?: ?(AM|PM))?(?:$|[ ,](?!\\s*[-~–]).{0,18}$)", Pattern.CASE_INSENSITIVE);
    private static final Pattern OFF = Pattern.compile("마감|불가|매진|휴무|만석|선택할 수 없|비활성|sold ?out|closed", Pattern.CASE_INSENSITIVE);
    private static final Pattern MONTH = Pattern.compile("^(?:(20\\d{2}) ?[년.\\-/] ?)?(\\d{1,2}) ?월?$"), DAYNUM = Pattern.compile("^(\\d{1,2})일?(?:$|[ ,\\n].{0,14}$|(?:오늘|내일|신정|설날|추석|휴무|마감|매진|만석|불가|가능|대기|스페셜|특가|할인|이벤트|[가-힣]{1,6}(?:날|절|휴일|연휴))$)"),
            FULL = Pattern.compile("(?:(20\\d{2}) ?[년.\\-/] ?)?(\\d{1,2}) ?[월.\\-/] ?(\\d{1,2}) ?일?");
    private static final Pattern NEXT_MONTH = Pattern.compile("다음 ?달|다음 ?월|next ?(month|page)|다음 ?페이지|^다음$|^next$|^>$", Pattern.CASE_INSENSITIVE);

    private static final Pattern HOURS = Pattern.compile("영업|라스트|주문|브레이크|오픈|종료|시작|까지|부터|이후|작성|방문|전$");

    static List<Integer> peopleChips(List<Cell> c) {
        List<Integer> out = new ArrayList<>();
        for (int i = 0; i < c.size(); i++) if (PEOPLE.matcher(c.get(i).s()).matches()) out.add(i);
        return out;
    }

    /** 고를 수 있는 시간 칸들. at 이 있으면 'HH:mm' 을 같은 차례로 담는다. */
    static List<Integer> times(List<Cell> c, List<String> at) {
        List<Integer> out = new ArrayList<>();
        List<String> hm = new ArrayList<>();
        for (int i = 0; i < c.size(); i++) {
            String s = c.get(i).s();
            String v = clockOf(s, c, i);
            if (v == null) continue;
            out.add(i);
            hm.add(v);
        }
        if (out.size() < 3) { // 시간이 하나둘이면 영업시간·요약 글이다
            boolean chip = !out.isEmpty();
            for (int i : out) chip &= c.get(i).click;
            if (!chip) {
                out.clear();
                hm.clear();
            }
        }
        if (at != null) at.addAll(hm);
        return out;
    }

    /** 시간 글 → 'HH:mm' (시간이 아니면 null). */
    private static String clockOf(String s, List<Cell> c, int i) {
        Matcher m = CLOCK.matcher(s);
        if (!m.matches()) return null;
        int h = Integer.parseInt(m.group(2)), mi = m.group(3) != null ? Integer.parseInt(m.group(3)) : m.group(4) != null ? Integer.parseInt(m.group(4)) : 0;
        if (h > 24 || mi > 59 || HOURS.matcher(s).find()) return null;
        String mer = m.group(1) != null ? m.group(1) : m.group(5) != null ? m.group(5) : h >= 13 || h == 0 ? "" : header(c, i);
        boolean pm = mer.matches("(?i)오후|점심|저녁|PM") || mer.isEmpty() && h >= 1 && h <= 9; // 식당 '1:00'은 오후
        if (pm && h < 12 && !(mer.equals("점심") && h >= 10)) h += 12;
        else if (mer.matches("(?i)오전|AM") && h == 12) h = 0;
        return (h < 10 ? "0" : "") + h + ":" + (mi < 10 ? "0" : "") + mi;
    }

    /** 위쪽에서 가장 가까운 '오전'·'오후' 제목. */
    private static String header(List<Cell> c, int i) {
        String best = "";
        int bt = -1;
        for (Cell x : c) if (x.s().matches("오전|오후|점심|저녁") && x.t <= c.get(i).t && x.t > bt) {
            bt = x.t;
            best = x.s();
        }
        return best;
    }

    /** 달력의 날짜 칸 (숫자만 있는 칸). */
    static List<Integer> days(List<Cell> c) {
        List<Integer> out = new ArrayList<>();
        for (int i = 0; i < c.size(); i++) {
            Matcher m = DAYNUM.matcher(c.get(i).s());
            if (m.matches() && Integer.parseInt(m.group(1)) >= 1 && Integer.parseInt(m.group(1)) <= 31) out.add(i);
        }
        return out;
    }

    static boolean sameDate(String s, LocalDate want, LocalDate today) {
        if (s.matches("^오늘.*") && want.equals(today) || s.matches("^내일.*") && want.equals(today.plusDays(1)) || s.matches("^모레.*") && want.equals(today.plusDays(2))) return true;
        Matcher m = FULL.matcher(s);
        while (m.find()) if ((m.group(1) == null || Integer.parseInt(m.group(1)) == want.getYear()) && Integer.parseInt(m.group(2)) == want.getMonthValue() && Integer.parseInt(m.group(3)) == want.getDayOfMonth()) return true;
        return false;
    }

    /** 날짜 칸 고르기: {칸} 또는 {-1}=못 찾음, {-2, 칸}=다음 달로. */
    static int[] dateCell(List<Cell> c, LocalDate want, LocalDate today) {
        int full = -1;
        for (int i = 0; i < c.size(); i++) { // '2026년 12월 23일 수요일', 캐치테이블 '수요일, 12월 23, 2026' 처럼 다 적힌 칸
            Cell x = c.get(i);
            String d = x.desc.isEmpty() ? x.s() : x.desc;
            if (!x.click || d.length() > 40 || !DATED.matcher(d).find() || !sameDate(d, want, today) || d.contains("명") || CLOCKISH.matcher(d).find()) continue;
            if (full < 0 || x.enabled && !c.get(full).enabled) full = i; // 앞뒤 달 칸으로 두 번 나오면 누를 수 있는 쪽
        }
        if (full >= 0) return new int[]{full};
        List<Integer> ds = days(c);
        if (ds.size() < 14) { // 날짜가 옆으로 늘어선 줄: '12.23(수)' · '23 수' · '내일'
            for (int i = 0; i < c.size(); i++) {
                String s = c.get(i).s();
                if (c.get(i).click && s.length() <= 14 && !s.contains("명") && sameDate(s, want, today) && !CLOCKISH.matcher(s).find()) return new int[]{i};
            }
            return new int[]{-1};
        }
        ds.sort((a, b) -> Math.abs(c.get(a).cy() - c.get(b).cy()) > Math.max(12, c.get(a).h() / 2) ? c.get(a).cy() - c.get(b).cy() : c.get(a).cx() - c.get(b).cx());
        // 달 제목들 (위에서 아래로)
        List<int[]> heads = new ArrayList<>(); // {t, 달}
        int headCell = -1;
        for (int i = 0; i < c.size(); i++) {
            Matcher m = MONTH.matcher(c.get(i).s());
            if (!m.matches() || m.group(1) == null && !c.get(i).s().contains("월")) continue;
            int mo = Integer.parseInt(m.group(2));
            if (mo < 1 || mo > 12) continue;
            heads.add(new int[]{c.get(i).t, mo});
            if (headCell < 0) headCell = i;
        }
        heads.sort((a, b) -> a[0] - b[0]);
        int top = -1, bot = Integer.MAX_VALUE;
        if (!heads.isEmpty()) {
            for (int k = 0; k < heads.size(); k++) if (heads.get(k)[1] == want.getMonthValue()) {
                top = heads.get(k)[0];
                bot = k + 1 < heads.size() ? heads.get(k + 1)[0] : Integer.MAX_VALUE;
                break;
            }
            if (top < 0) { // 다른 달이 떠 있다
                int shown = heads.get(heads.size() - 1)[1], gap = (want.getMonthValue() - shown + 12) % 12;
                if (gap == 0 || gap > 3) return new int[]{-1};
                return new int[]{-2, nextMonth(c, headCell)};
            }
        } else if (want.getMonthValue() != today.getMonthValue()) return new int[]{-1};
        // 첫 '1' 부터 세어야 앞 달 끝 날짜와 안 헷갈린다
        boolean from = false;
        for (int i : ds) {
            Cell x = c.get(i);
            if (x.t < top || x.t >= bot) continue;
            Matcher m = DAYNUM.matcher(x.s());
            if (!m.matches()) continue;
            int d = Integer.parseInt(m.group(1));
            if (d == 1) from = true;
            if (!from && d < 20 && hasNoFirst(c, ds, top, bot)) from = true; // 지난 날짜를 안 보여 주는 달력
            if (d == want.getDayOfMonth() && (from || hasNoFirst(c, ds, top, bot))) return new int[]{i};
        }
        return new int[]{-1};
    }

    private static final Pattern DATED = Pattern.compile("\\d{1,2} ?월 ?\\d{1,2}( ?일|, ?20\\d{2})");
    private static final Pattern CLOCKISH = Pattern.compile("\\d{1,2}:\\d{2}|\\d{1,2}시");

    private static boolean hasNoFirst(List<Cell> c, List<Integer> ds, int top, int bot) {
        for (int i : ds) if (c.get(i).t >= top && c.get(i).t < bot && c.get(i).s().matches("1(일)?([ ,].*)?")) return false;
        return true;
    }

    /** '다음 달' 단추 (글자가 없으면 달 제목과 같은 줄 오른쪽의 작은 단추). 없으면 -1. */
    private static int nextMonth(List<Cell> c, int head) {
        for (int i = 0; i < c.size(); i++) if (c.get(i).click && c.get(i).enabled && NEXT_MONTH.matcher(c.get(i).s()).find() && (head < 0 || Math.abs(c.get(i).cy() - c.get(head).cy()) < 160)) return i;
        if (head < 0) return -1;
        int best = -1;
        for (int i = 0; i < c.size(); i++) {
            Cell x = c.get(i);
            if (x.click && x.s().isEmpty() && x.l >= c.get(head).r - 5 && Math.abs(x.cy() - c.get(head).cy()) < Math.max(40, c.get(head).h()) && (best < 0 || x.l < c.get(best).l)) best = i;
        }
        return best;
    }

    // ---------- 가게·예약 단추 ----------

    private static final Pattern RES = Pattern.compile("^(바로 ?|지금 ?|네이버 ?|실시간 ?|온라인 ?)?예약(하기|하러 가기)?( ?버튼)?$");
    private static final Pattern GO = Pattern.compile("^(다음( ?단계)?|확인|선택 ?완료|완료|적용(하기)?|계속(하기)?|(바로 ?|지금 ?)?예약(하기)?|예약 ?(진행|계속)(하기)?|(날짜|인원|시간) ?선택 ?완료|\\d{1,2}명.{0,20}예약하기)$");
    private static final Pattern SHOP_WORD = Pattern.compile("^(홈|메뉴|리뷰|사진|정보|소식|매장 ?정보|공유(하기)?|전화(하기|걸기)?|길 ?찾기|출발|도착|저장(하기)?|거리뷰|주변|편의 ?시설|영업 ?시간|위치|블로그( ?리뷰)?|방문자 ?리뷰)( ?[\\d,]+\\+?)?$");
    private static final Pattern NAV_WORD = Pattern.compile("^(홈|발견|주변|대중 ?교통|내비(게이션)?|MY|마이|마이 ?페이지|내 ?정보|저장|검색|웨이팅|내 ?주변|찜|알림|프로필)( ?탭)?([ ,].*)?$", Pattern.CASE_INSENSITIVE);
    private static final Pattern FINAL_PAGE = Pattern.compile("예약자|방문자 ?(정보|이름|성함)|요청 ?사항|약관|환불 ?규정|개인 ?정보");

    /** 맨 아래 메뉴 줄의 '예약' (예약 단추가 아니라 앱의 탭). */
    private static boolean navBar(List<Cell> c, int i, int H) {
        Cell x = c.get(i);
        if (x.cy() < H * 0.85) return false;
        int n = 0;
        for (Cell y : c) if (y != x && Math.abs(y.cy() - x.cy()) < 90 && NAV_WORD.matcher(y.s()).matches()) n++;
        return n >= 2;
    }

    /** 가게 한 곳의 화면인지 (메뉴·리뷰·사진·길찾기… 셋 이상). 맨 아래 앱 메뉴 줄은 빼고, 같은 단추가 되풀이되면 여러 가게의 목록이다. */
    static boolean detail(List<Cell> c, int H) {
        Set<String> w = new HashSet<>();
        int go = 0;
        List<Integer> rows = new ArrayList<>();
        for (Cell x : c) {
            Matcher m = SHOP_WORD.matcher(x.s());
            if (!m.matches() || x.cy() > H * 0.9) continue;
            String k = m.group(1).replace(" ", "");
            w.add(k);
            if (k.matches("출발|길찾기") && !rows.contains(x.cy())) {
                rows.add(x.cy());
                go++;
            }
        }
        return w.size() >= 3 && go < 2;
    }

    private static final Pattern TAB_WORD = Pattern.compile("^(홈|메뉴|리뷰|사진|정보|소식|매장 ?정보|주변|편의 ?시설|블로그 ?리뷰|방문자 ?리뷰)$"),
            LISTY = Pattern.compile("^(관련도순|거리순|정확도순|리뷰 ?많은 ?순|신규 ?장소 ?등록|주소 ?보기|검색 ?결과( ?\\d+.*)?)$");

    /** 1.34 가게 화면의 탭(홈·메뉴·리뷰·사진…)이 몇 개 보이는지. 목록 카드의 '리뷰 1,415'는 세지 않는다. */
    static int tabs(List<Cell> c, int H) {
        Set<String> w = new HashSet<>();
        for (int i = 0; i < c.size(); i++) if (c.get(i).cy() < H * 0.9 && TAB_WORD.matcher(c.get(i).s()).matches()) w.add(c.get(i).s().replace(" ", ""));
        return w.size();
    }

    /**
     * 1.34 (기록 08:22:12: 결과 목록에서 '예약 단추 찾아 내려 보기') 결과가 한두 곳뿐이면 카드 하나의 '전화·길찾기·공유·저장'이 가게 화면처럼 보인다.
     * 탭이 없고, 목록에만 있는 글이 있거나 가게 이름 자체가 누르는 글이면 아직 목록이다.
     */
    static boolean card(List<Cell> c, String name, int H) {
        if (tabs(c, H) >= 2) return false;
        for (Cell x : c) if (LISTY.matcher(x.s()).matches()) return true;
        if (name.isEmpty()) return false;
        for (int i : shopCells(c, name, H)) if (c.get(i).click) return true;
        return false;
    }

    /** 가게 이름이 든 화면 글. 가게 화면의 탭이 안 보이면 맨 위 막대의 글은 뺀다 — 찾은 말이 검색창에 그대로 남아 있다 (1.34). */
    private static String title(List<Cell> c, String name, int H) {
        Pattern p = named(name);
        boolean page = tabs(c, H) >= 2;
        for (Cell x : c) if (!x.edit && (page || x.cy() >= H * 0.13) && p.matcher(x.s()).find()) return x.s();
        return "";
    }

    /** 검색칸 말고 화면 글에 그 가게 이름이 있는지 (방문 확인 창). */
    static boolean titled(List<Cell> c, String name) {
        Pattern p = named(name);
        for (Cell x : c) if (!x.edit && p.matcher(x.s()).find()) return true;
        return false;
    }

    private static String base(String name) {
        return name.replaceAll("\\s+\\S*(점|본관|신관|별관|직영)$", "").trim();
    }


    /** 그 이름이 다른 이름의 뒷부분이 아닐 때만 ('송도갈비' 부탁에 '문정송도갈비' 화면을 같은 가게로 보지 않게). */
    private static Pattern named(String name) {
        StringBuilder b = new StringBuilder("(?<![가-힣A-Za-z0-9])");
        for (char ch : flat(name).toCharArray()) b.append(Pattern.quote(String.valueOf(ch))).append("[\\s·,()\\[\\]]*");
        return Pattern.compile(b.toString(), Pattern.CASE_INSENSITIVE);
    }

    private static String flat(String s) {
        return s.replaceAll("[\\s·,()\\[\\]]+", "").toLowerCase();
    }

    /** 검색 결과에서 그 가게 줄 (없으면 -1). */
    static int shopCell(List<Cell> c, String name, int H) {
        List<Integer> l = shopCells(c, name, H);
        return l.isEmpty() ? -1 : l.get(0);
    }

    /** 그 가게로 보이는 칸들, 그럴듯한 순서로. 이름이 똑같은 글 먼저, 그중 바로 아래에 별점·영업시간·'예약 가능'이 붙은 것 먼저 (지도 핀의 이름은 눌러도 안 열린다). */
    static List<Integer> shopCells(List<Cell> c, String name, int H) {
        return shopCells(c, name, "", H);
    }

    /** 그 글에 딸린 별점·영업시간·업종 같은 것들 (가게 줄이라는 표시). */
    private static Set<String> about(List<Cell> c, Cell x, int H) {
        Set<String> info = new HashSet<>();
        for (Cell y : c) if (y != x && y.t >= x.t && y.t < x.t + H * 0.18 && y.l < x.r + H * 0.1 && y.r > x.l && !CHIP.matcher(y.s()).matches()) { // 걸러 보기 단추('음식 종류')는 가게 이야기가 아니다
            Matcher m = INFO.matcher(y.s());
            if (m.find()) info.add(m.group());
            if (!y.kind.isEmpty()) info.add(y.kind); // 1.36 '문정 · 육류,고기요리'는 읽을 때 '문정 ·' + 업종으로 나뉘어 있다
        }
        if (!x.kind.isEmpty()) info.add(x.kind); // 1.34 이름에 붙어 있던 업종
        return info;
    }

    /** q = 찾은 말: 검색 막대에 남은 그 글은 가게가 아니다 (1.36, 기록 12:51:49: 넓은 화면에서 막대의 '문정역 송도갈비'를 가게로 알고 눌렀다). */
    static List<Integer> shopCells(List<Cell> c, String name, String q, int H) {
        String want = flat(name), bar = flat(q);
        List<Integer> out = new ArrayList<>();
        if (want.length() < 2) return out;
        int[] score = new int[c.size()];
        for (int i = 0; i < c.size(); i++) {
            Cell x = c.get(i);
            if (x.edit || x.cy() < H * 0.13) continue; // 검색칸·제목 막대
            String s = flat(x.s());
            boolean same = s.equals(want);
            if (!same && !(s.startsWith(want) && s.length() <= want.length() + 60 && !(s.length() > want.length() && HANGUL_NEXT.matcher(s.substring(want.length())).find()))) continue;
            score[i] = same ? 10 : 0;
            Set<String> info = about(c, x, H);
            if (info.isEmpty() && s.equals(bar) && x.cy() < H * 0.35) continue;
            if (!same && Pattern.compile("비슷한|어때요|추천|이런 ?맛집|함께 ?본").matcher(x.s()).find()) continue; // 1.32 '○○와 비슷한 이런 맛집은 어때요?' 는 제목
            if (!same && x.s().matches(".*(사진|이미지|프로필|지도|검색).*") && s.length() < want.length() + 12) continue;
            score[i] += Math.min(4, info.size()) + (x.click ? 1 : 0) - (covered(c, i) ? 3 : 0);
            out.add(i);
        }
        out.sort((a, b) -> score[a] != score[b] ? score[b] - score[a] : a - b);
        return out;
    }

    private static final Pattern INFO = Pattern.compile("예약 ?가능|전화 ?문의|영업|점심|저녁|리뷰|길 ?찾기|육류|고기|음식|[\\d.]+ ?(km|m)$");

    /** 1.29 그 이름의 가게는 없는데 이름이 비슷한 가게들 ('송도갈비 문정역점'을 찾는데 '문정송도갈비'·'송도갈비 송파가락점') — 마음대로 고르지 않고 묻는다. */
    static List<String> alike(String name, List<Cell> c, int H) {
        return alike(name, c, "", H);
    }

    static List<String> alike(String name, List<Cell> c, String q, int H) {
        List<String> out = new ArrayList<>();
        String base = base(name), b = flat(base), want = flat(name);
        if (b.length() < 3 || formish(c)) return out;
        boolean shop = detail(c, H), shut = shop && !card(c, base, H);
        Set<String> have = new HashSet<>();
        for (Cell x : c) {
            if (x.edit || x.cy() < H * 0.13) continue;
            String s = x.s().replaceAll("\\s*\\d\\.\\d.*$", "").trim();
            int half = s.length() / 2;
            if (s.length() > 5 && s.length() % 2 == 1 && s.charAt(half) == ' ' && s.substring(0, half).equals(s.substring(half + 1))) s = s.substring(0, half); // 핀은 이름이 두 번 적힌다
            String f = flat(s);
            if (!q.isEmpty() && f.equals(flat(q)) && x.cy() < H * 0.35 && about(c, x, H).isEmpty()) continue; // 1.36 검색 막대에 남은 찾은 말
            if (!f.equals(want) && s.length() <= 24 && s.length() >= 4 && CoachMemo.same(name, s)) { // 1.35 '문정송도갈비' = 이 앱의 '송도갈비 문정역점'
                if (!(shop && !card(c, base(s), H)) && have.add(f)) out.add(s);
                continue;
            }
            if (shut) continue;
            if (!f.contains(b) || f.startsWith(want) || !want.equals(b) && f.contains(want) || s.length() > 24 || !s.matches("[가-힣A-Za-z0-9 ()&·]+") || SHOPLESS.matcher(s).find()) continue;
            String rest = f.substring(f.indexOf(b) + b.length());
            if (!rest.isEmpty() && !rest.matches(".*(점|본관|신관|별관|직영)\\)?")) continue;
            if (have.add(f)) out.add(s);
        }
        return out;
    }

    /** 1.31 그 이름 아래에 적힌 지역 ('문정 · 육류,고기요리' → 문정). */
    static String regionOf(String name, List<Cell> c) {
        for (int i = 0; i < c.size(); i++) {
            if (!flat(c.get(i).s()).startsWith(flat(name))) continue;
            for (int j = i; j < c.size() && j <= i + 10; j++) {
                Matcher m = Pattern.compile("(?:^|\\s)([가-힣]{2,6}(?:/[가-힣]{2,6}){0,2}) · [가-힣]").matcher(c.get(j).s() + (c.get(j).kind.isEmpty() ? "" : " " + c.get(j).kind)); // 1.36 업종이 따로 떨어진 것까지
                if (m.find() && !m.group(1).matches("날짜|인원|시간|추천순|필터|지역")) return m.group(1);
            }
        }
        return "";
    }

    private static final Pattern SHOPLESS = Pattern.compile("검색|결과|예약|메뉴|리뷰|맛집|추천|후기|주문|대표|지도|블로그|사진");

    private static final Pattern HANGUL_NEXT = Pattern.compile("^(탕|집|찜|살|구이|전골|정식|본가|촌|네|옥|관)(?!점)");

    // ---------- 다음에 할 일 ----------

    // ---------- 1.30 검색·결과 목록 (찰스님 기록 23:18: 지도에서 결과가 뜨기 전 화면을 보고 9초 만에 끝냄) ----------

    static final String MIDDLE = "middle"; // 1.35 그 칸이 화면 가운데로 오게 밀기 (위쪽 막대나 아래 단추 줄에 깔린 가게 줄)
    static final String SHEET = "sheet", TYPE = "type", ENTER = "enter", REOPEN = "reopen", REQUERY = "requery", RETURN = "return"; // RETURN 1.53 뒤로 한 번
    private static final Pattern CHIP = Pattern.compile("^(추천순|거리순|평점순|필터|지역|음식 ?종류|오늘 ?방문|가격|테이블 ?타입|분위기|편의 ?시설|내 ?주변)$");
    private static final Pattern NONE = Pattern.compile("(조건에 ?맞는|검색된|검색 ?결과|찾으시는).{0,14}(없어요|없습니다|없음)");

    /** 1.31 검색 결과 화면(걸러 보기 단추들이 있는)인지. */
    static boolean resultPage(List<Cell> c) {
        Set<String> n = new HashSet<>();
        for (Cell x : c) if (CHIP.matcher(x.s()).matches()) n.add(x.s());
        return n.size() >= 3;
    }

    /** 1.31 '조건에 맞는 매장이 없어요' — 그 아래 추천 가게는 부탁한 곳이 아니다. */
    static boolean none(List<Cell> c) {
        for (Cell x : c) if (x.s().length() < 60 && NONE.matcher(x.s()).find()) return true;
        return false;
    }

    /** 1.31 위쪽 검색 막대 칸 (결과 화면에서는 읽기 전용이라 폰에는 '꺼진 칸'으로 보인다 — 그래서 1.30 은 못 알아보고 기다리기만 했다). 없으면 -1. */
    static int bar(List<Cell> c, int H) {
        int best = -1;
        for (int i = 0; i < c.size(); i++) {
            Cell x = c.get(i);
            if (x.cy() > H * 0.16 || x.s().isEmpty() && !x.edit) continue;
            if (x.edit) return i;
            if (!x.s().matches(".*[가-힣].*") || CHIP.matcher(x.s()).matches() || x.s().matches("(날짜|인원|날짜 ?· ?인원|뒤로.*|닫기|취소|지도|목록|저장.*|공유.*|검색|홈|.*(official|@).*|\\d+월.*|.*\\d+명.*)")) continue;
            if (best < 0 || x.w() > c.get(best).w()) best = i;
        }
        return best;
    }
    private static final Pattern FIND = Pattern.compile("(어디|어떤|무엇|매장|식당|맛집|가게|상호|지역|음식|장소|메뉴).{0,16}(찾|검색|입력|갈까)|^(통합 ?)?검색(하기|창|어를? ?입력.*)?$|검색어|검색해 ?보세요");
    private static final Pattern LIST = Pattern.compile("^(목록|리스트)( ?(보기|으로 ?보기|열기|펼치기))?$");

    /** 화면 위쪽(검색 막대)에 찾은 말이 보이는지 = 검색은 된 화면. */
    static boolean shows(List<Cell> c, String q, int H) {
        String w = flat(q);
        if (w.length() < 2) return false;
        for (Cell x : c) if (x.cy() < H * 0.16 && flat(x.s()).contains(w)) return true;
        return false;
    }

    /** 자판의 검색이 안 될 때 누를 곳: 위쪽의 '검색' 단추, 없으면 검색 칸 아래에 뜬 같은 말. */
    static int enterCell(List<Cell> c, String q, int H) {
        for (int i = 0; i < c.size(); i++) if (c.get(i).click && !c.get(i).edit && c.get(i).cy() < H * 0.2 && c.get(i).s().matches("검색( ?하기| ?버튼)?") && !covered(c, i)) return i;
        String w = flat(q);
        for (int i = 0; i < c.size(); i++) if (!c.get(i).edit && w.length() >= 2 && c.get(i).cy() > H * 0.1 && flat(c.get(i).s()).startsWith(w) && !covered(c, i)) return i;
        return -1;
    }

    /** 이름·전화번호가 적힌 예약자 화면 (AI 에게 보내지 않는다). */
    static boolean personal(List<Cell> c) {
        if (applying(c)) return true;
        for (Cell x : c) if (FINAL_PAGE.matcher(x.s().replaceAll("이용 ?약관|개인 ?정보 ?처리 ?방침", "")).find()) return true;
        return false;
    }

    private static final Pattern WORDS = Pattern.compile("^(최근|인기|추천|연관|급상승|지난) ?검색(어|한 ?매장)?$|검색어 ?(전체 ?)?삭제|^(전체|모두) ?삭제$|^자동 ?저장");

    /** 1.35 검색어를 넣는 화면(글 쓰는 칸이 위에 있거나 '최근 검색어'가 보임)인지. */
    static boolean typing(List<Cell> c, int H) {
        boolean ed = false, list = false;
        for (Cell x : c) {
            ed |= x.edit && x.cy() < H * 0.2;
            list |= WORDS.matcher(x.s()).find();
        }
        return (ed || list) && !resultPage(c) && !listed(c, H);
    }

    /** 1.35 그 화면에서 찾은 말과 똑같은 글 = 최근 검색어·추천 검색어 (가게가 아니다 — 기록 08:52~08:53: 이것을 가게로 알고 다섯 번 눌렀다). 없으면 -1. */
    static int word(CoachBook.Req r, List<Cell> c, int H) {
        String q = flat(r.query);
        if (q.length() < 2 || !typing(c, H)) return -1;
        for (int i = 0; i < c.size(); i++) if (!c.get(i).edit && c.get(i).cy() > H * 0.1 && flat(c.get(i).s()).equals(q) && !covered(c, i)) return i;
        return -1;
    }

    /** 결과 목록이 보이는지: 화면 아래 3/4 에 이름·평점·거리 같은 글이 여러 줄. */
    static boolean listed(List<Cell> c, int H) {
        int n = 0;
        for (Cell x : c) if (!x.edit && x.cy() > H * 0.16 && x.s().length() >= 2 && (!x.kind.isEmpty() || INFO.matcher(x.s()).find())) n++;
        return n >= 3;
    }

    /** 1.32 접힌 목록 맨 위의 손잡이 높이: 화면 아래쪽 걸러 보기 단추 줄(추천순·필터·지역…) 바로 위. 없으면 -1. (좁은 화면에서는 정해 둔 높이가 손잡이를 비껴갔다) */
    static int grip(List<Cell> c, int H) {
        for (int i = c.size() - 1; i >= 0; i--) {
            Cell x = c.get(i);
            if (!x.click || x.s().isEmpty() || x.s().length() > 12 || x.cy() < H * 0.72 || x.h() > H * 0.08) continue;
            int n = 0;
            for (Cell y : c) if (y.click && !y.s().isEmpty() && y.s().length() <= 12 && Math.abs(y.cy() - x.cy()) <= 6 && Math.abs(y.h() - x.h()) <= 6) n++;
            if (n >= 3 && x.t + x.h() * 2.2 > H) return x.t - x.h() / 2;
        }
        return -1;
    }

    /**
     * 찾는 가게가 화면에 없을 때 폰이 할 일. typed = 마지막에 넣은 검색어.
     * 검색 전: 검색 칸 누르기 → 글 넣기 → 자판의 검색. 검색 뒤: 뜨기를 기다림 → 목록 단추 → 숨은 목록 끌어올리기 → 내려 보기.
     */
    static Move seek(CoachBook.Req r, List<Cell> c, String q, int H, Mem m) {
        if (r.cancel || r.pressed > 0 || m.shop || m.reserve || q.isEmpty() || detail(c, H) && !(m.hits == 0 && card(c, base(CoachBook.brand(r)), H)) || formish(c)) return null;
        if (lastPage(c) && !listed(c, H) || FINAL_PAGE.matcher(digest(c)).find()) return null;
        int wd = m.words < 3 ? word(r, c, H) : -1;
        if (wd >= 0 && (r.searched || m.entered)) { // 1.35 검색어를 넣는 화면으로 와 버림 (기록 08:52:38) → 그 검색어를 눌러 결과로
            m.words++;
            return new Move(TAP, wd, "검색어 '" + CoachPolicy.cut(c.get(wd).s(), 24) + "'(으)로 결과 보기");
        }
        boolean page = resultPage(c), sh = shows(c, q, H);
        if (none(c) && (sh || r.searched)) { // 1.31 정말 없음 → 말을 줄여 다시 찾기 (처음 한 번은 아직 뜨는 중일 수 있어 다시 본다)
            if (m.nones++ < 1) return new Move(WAIT, -1, "'맞는 매장이 없어요' — 한 번 더 확인");
            String sl = r.more.isEmpty() && r.slim.isEmpty() ? CoachBook.slim(r) : "";
            if (!sl.isEmpty()) { // 1.46 잘못 붙은 낱말을 빼고 한 번 더
                r.note = "'" + r.now + "'(으)로는 안 나와서 '" + sl + "'(으)로 찾았어요.";
                r.slim = r.now = sl;
                r.more.add((r.area.isEmpty() || sl.contains(r.area) ? "" : r.area + " ") + sl);
            }
            return r.more.isEmpty() ? new Move(END, -1, "검색해도 그 가게가 안 나옴") : new Move(REQUERY, -1, "결과가 없음 → '" + r.more.get(0) + "'(으)로 다시 검색");
        }
        if (!r.searched && !m.entered && page && !sh) { // 1.31 (기록 23:42:52) 앞에 찾던 말이 남은 결과 화면
            if (m.stale++ < 2) return new Move(WAIT, -1, "앞에 찾던 말이 남아 있음 → 바뀌는지 봄");
            if (m.reopens++ < 1) return new Move(REOPEN, -1, "검색어가 안 바뀜 → 뒤로 갔다가 다시 검색");
            int b = bar(c, H);
            if (b >= 0 && m.typed++ < 2) return new Move(TYPE, b, "검색 막대를 눌러 '" + CoachPolicy.cut(q, 30) + "' 넣기");
        }
        if (!r.searched && !m.entered && !sh) {
            int ed = -1, go = -1;
            for (int i = 0; i < c.size(); i++) {
                Cell x = c.get(i);
                if (!x.enabled || covered(c, i)) continue;
                if (x.edit && (ed < 0 || x.on || x.cy() <= c.get(ed).cy())) ed = i;
                else if (go < 0 && x.click && (FIND.matcher(x.s()).find() && x.s().length() <= 40 || x.s().isEmpty() && x.id.toLowerCase(java.util.Locale.ROOT).contains("search"))) go = i;
            }
            if (ed >= 0 && m.typed++ < 2) return new Move(TYPE, ed, "검색 칸에 '" + CoachPolicy.cut(q, 30) + "' 넣기");
            if (go >= 0 && m.first("검색칸" + c.get(go).s() + c.get(go).cy() / 40) && m.opens++ < 3) return new Move(TAP, go, "검색 칸 열기");
            return m.boots++ < 5 ? new Move(WAIT, -1, "검색 화면이 뜨기를 기다림") : null;
        }
        if (!r.searched && m.entered && m.enters < 2) return new Move(ENTER, -1, "자판의 검색 누르기");
        if (listed(c, H)) m.waits = Math.max(m.waits, 1);
        int grip = grip(c, H); // 1.32 목록이 지도 아래에 접혀 있으면 오래 기다리지 않고 그 손잡이를 잡아 올린다
        if (!listed(c, H) && m.waits < (grip > 0 ? 2 + m.sheets : 4 + 2 * m.sheets)) { // 1.31 캐치테이블 결과는 10초 넘게 걸리기도 한다 (사이트에서 잼) → 끌어올릴 때마다 조금씩 더 기다린다
            m.waits++;
            return new Move(WAIT, -1, "검색 결과가 뜨기를 기다림 (" + m.waits + ")");
        }
        for (int i = 0; i < c.size(); i++) if (c.get(i).click && LIST.matcher(c.get(i).s()).matches() && m.first("목록단추")) return new Move(TAP, i, "'" + c.get(i).s() + "' 단추");
        if (!listed(c, H) && m.sheets < 3) {
            Move up = new Move(SHEET, m.sheets++, "지도 아래에 숨은 결과 목록 끌어올리기");
            up.from = grip;
            return up;
        }
        if (!listed(c, H) && !r.more.isEmpty() && (sh || r.searched)) return new Move(REQUERY, -1, "결과가 안 보임 → '" + r.more.get(0) + "'(으)로 다시 검색");
        if (m.hits > 0 && listed(c, H) && !CoachBook.brand(r).isEmpty()) { // 1.36 (기록 12:51:46) 눌렀는데 안 열리고 목록이 바뀌어 버림 → 더 내려가며 찾지 않고 다시 검색
            if (!r.more.isEmpty()) return new Move(REQUERY, -1, "누른 가게가 안 열림 → '" + r.more.get(0) + "'(으)로 다시 검색");
            if (m.reopens++ < 1) {
                m.tried.removeIf(x -> x.startsWith("가게"));
                m.mid = false;
                m.tapped = "";
                return new Move(REOPEN, -1, "누른 가게가 안 열림 → 검색을 새로 열어 다시");
            }
        }
        if (listed(c, H) && !CoachBook.brand(r).isEmpty()) {
            for (int i = 0; i < c.size() && !m.mid; i++) { // 1.35 이름이 위쪽 막대 밑에 깔린 첫 가게 (넘길 때 하필 거기 멈춤) → 조금 내려서 본다
                Cell x = c.get(i);
                if (x.edit || x.cy() < H * 0.07 || x.cy() >= H * 0.13 || !flat(x.s()).contains(flat(base(CoachBook.brand(r)))) || !CoachBook.fits(r, x.s())) continue;
                boolean bar = flat(x.s()).equals(flat(q)); // 찾은 말과 똑같은 글이 하나뿐이면 검색 막대
                for (Cell y : c) if (y != x && y.cy() < x.cy() && flat(y.s()).equals(flat(q))) bar = false;
                if (bar) continue;
                m.mid = true;
                return new Move(MIDDLE, i, "위쪽 막대에 가린 가게 줄을 가운데로 내림");
            }
            if (m.downs++ < 3) return new Move(DOWN, -1, "결과 목록 내려 보기");
        }
        if (listed(c, H) && page && !CoachBook.brand(r).isEmpty() && (sh || r.searched))
            return r.more.isEmpty() ? m.requeries > 0 ? new Move(END, -1, "검색 결과를 끝까지 봐도 그 가게가 없음") : null : new Move(REQUERY, -1, "그 가게가 안 보임 → '" + r.more.get(0) + "'(으)로 다시 검색");
        return null;
    }

    /** 화면 하나 → 할 일 하나. 모르겠으면 null (PC 에 묻는다). */
    static Move next(CoachBook.Req r, List<Cell> c, int W, int H, Mem m, LocalDate today) {
        Move mv = step(r, c, W, H, m, today);
        if (mv != null && mv.kind.equals(PRESS) && mv.cell >= 0 && !m.time && c.get(mv.cell).s().matches("(바로 ?)?예약( ?하기)?")) { // 1.32 어느 길로 예약 단추를 눌렀든 창이 다 뜰 때까지 기다린다
            StringBuilder b = new StringBuilder();
            for (Cell x : c) b.append(x.s()).append('\n');
            m.opening = 5;
            m.label = c.get(mv.cell).s();
            m.from = Integer.toHexString(b.toString().hashCode());
        }
        if (mv != null && CHOOSE.equals(mv.kind) && (mv.why.startsWith("인원 ") || mv.why.startsWith("날짜 "))) { // 1.35
            List<String> hm = new ArrayList<>();
            times(c, hm);
            m.old2 = hm.toString();
            m.gap = hm.isEmpty();
            m.choseAt = now(); // 폰은 누른 뒤의 시각으로 다시 적는다
        }
        return mv;
    }

    private static final Pattern PROMO = Pattern.compile("캐치테이블에서|이벤트|콜라보|팝업|PICK|BEST|기획전|응모|랭킹|보러 ?가기|특가|지원$");

    /** 1.53 (기록 23:59:20·00:10:34) 가게를 누르거나 예약하기를 누르는 사이 뜬 광고가 눌려 캐치테이블 기획전 화면으로 빠졌는지. 되돌아오지 않고 결과를 35초 기다렸다. */
    static boolean detour(List<Cell> c, String brand) {
        boolean back = false, share = false;
        int promo = 0;
        String b = brand == null ? "" : brand.replace(" ", "");
        for (Cell x : c) {
            String s = x.s();
            if (x.edit || s.matches("(바로 ?)?예약 ?하기|예약 ?신청|검색") || !b.isEmpty() && s.replace(" ", "").contains(b)) return false;
            back |= s.equals("뒤로");
            share |= s.equals("공유");
            if (PROMO.matcher(s).find()) promo++;
        }
        return back && share && promo >= 3;
    }

    private static Move step(CoachBook.Req r, List<Cell> c, int W, int H, Mem m, LocalDate today) {
        StringBuilder sb = new StringBuilder();
        for (Cell x : c) sb.append(x.s()).append('\n');
        String all = sb.toString(), key = Integer.toHexString(all.hashCode());
        Move p = popupOnce(c, W, H, m, false);
        if (p != null) return p;
        if ("catch".equals(r.kind) && !r.cancel && r.pressed == 0 && (m.hits > 0 || m.shop) && !m.time && !m.form && m.detours < 2 && detour(c, CoachBook.brand(r))) {
            m.detours++;
            m.opening = 0;
            m.tried.removeIf(x -> x.startsWith("예약")); // 돌아가서 예약 단추를 다시 누를 수 있게
            return new Move(RETURN, -1, "광고 화면으로 빠짐 → 뒤로");
        }
        boolean same = m.opening > 0 && key.equals(m.from) && !formish(c); // 1.32 예약 단추를 눌렀는데 화면이 아직 그대로
        if (same && m.opening == 3 && !m.repress) for (int i = 0; i < c.size(); i++) if (c.get(i).click && c.get(i).enabled && c.get(i).s().equals(m.label) && !covered(c, i)) {
            m.repress = true; // 화면이 덜 떠서 안 먹었을 때 한 번만 다시
            return new Move(PRESS, i, "'" + m.label + "' (안 눌려서 다시)");
        }
        if (same || opening(c, m)) {
            m.opening--;
            return new Move(WAIT, -1, "예약 창이 뜨는 중");
        }
        if (c.isEmpty() && !r.cancel && r.pressed < 2 && m.time && m.after > 0) {
            m.after--;
            return new Move(WAIT, -1, "예약자 화면이 뜨기를 기다림");
        }
        if (c.isEmpty() || r.cancel || r.pressed >= 2) return null; // 마지막 단추를 눌렀으면 더 건드리지 않는다
        boolean shopView = detail(c, H) && !(!m.shop && (m.hits == 0 || key.equals(m.tapped)) && card(c, base(CoachBook.brand(r)), H)); // 1.34 목록의 카드 하나를 가게 화면으로 보지 않는다 (한 번 눌러 본 뒤에는 전처럼)
        m.tabbed |= shopView && tabs(c, H) >= 2;
        if (shopView && !CoachBook.brand(r).isEmpty() && !title(c, CoachBook.brand(r), H).isEmpty() && CoachBook.fits(r, title(c, CoachBook.brand(r), H))) {
            m.shop = true;
            String tel = CoachBook.phone(all);
            if (!tel.isEmpty()) m.tel = tel;
        }
        Move v = visit(r, c, m, key, today);
        if (v != null) return v == PC ? null : v;
        if (!m.time && !m.form && m.sheet && "catch".equals(r.kind) && !r.time.isEmpty() && !r.date.isEmpty() && whenShown(c) && (inForm(c, H, m) || formLike(c, H))) m.time = true; // 1.45 (기록 23:18:51) 6시를 사진으로 누른 뒤의 신청서를 '모르는 화면'으로 보고 포기함. 적힌 날짜·시간·인원이 맞는지는 apply 가 본다
        if ((m.time || m.form) && (inForm(c, H, m) || "catch".equals(r.kind) && m.sheet && formLike(c, H))) return apply(r, c, W, H, m, today); // 1.35 예약 신청서 · 1.44 단추가 '예약 신청'인 신청서도 [필수]를 보고 나서
        if (!"catch".equals(r.kind) && !m.time && !m.form && goodsPage(c)) { // 1.47 네이버 가게의 '예약' 탭
            Move g = goods(r, c, H, m, key, today);
            if (g != null) return g == PC ? null : g;
        }
        Move k = pick(r, c, m, key);
        if (k != null) return k;
        if (m.time && m.sheet && m.after > 0 && pickTitle(c).isEmpty() && days(c).size() < 14 && peopleChips(c).size() < 4 && !lastPage(c)) { // 1.32 시간을 누르면 고르는 창이 닫히고 1~3초 뒤 '방문이 맞으신가요' 창이나 다음 화면이 뜬다
            boolean go = false;
            for (Cell x : c) go |= x.click && x.enabled && GO.matcher(x.s()).matches();
            if (!sured(c) && applyModal(c) < 0 && (!go || detail(c, H) || sparse(c))) { // 1.44 (기록 22:29:13~31: '예약 신청' 창이 이미 떠 있는데 18초를 기다림)
                m.after--;
                return new Move(WAIT, -1, "고른 시간으로 다음 창이 뜨기를 기다림");
            }
        }
        Move e = finish(r, c, m, key);
        if (e != null) return e;
        Move f = form(r, c, m, key, all, today);
        if (f != null) return f;
        if (lastPage(c)) return null; // 가게 화면 맨 아래의 '이용약관'은 예약자 화면이 아니다
        if (formish(c)) return detail(c, H) ? open(c, H, m, key) : null; // (가게 화면에 시간표가 같이 있는 앱) 예약자·약관 화면이나 알 수 없는 예약 창은 PC 가 보고, 누르기는 확인 카드로
        if (shopView) return shop(r, c, H, m, key);
        String name = CoachBook.brand(r);
        if (name.isEmpty()) return null;
        int go = -1, many = 0;
        for (int i = 0; i < c.size(); i++) if (c.get(i).click && c.get(i).enabled && c.get(i).s().matches("예약 ?하기") && !covered(c, i)) {
            go = i;
            many++;
        }
        if (many == 1 && c.get(go).cy() > H * 0.8 && exact(c, name, 0, H)) { // 네이버 예약의 상품 화면 (맨 아래 '예약하기' 하나)
            m.shop = m.reserve = true;
            return m.first("예약" + key) ? new Move(PRESS, go, "'" + c.get(go).s() + "'") : null;
        }
        if (exact(c, name, 0, H * 0.1)) { // 제목 막대에 그 가게 이름 = 이미 그 가게의 예약 화면 → 아래의 예약 상품을 찾아 내린다
            for (Cell x : c) if (!x.click && x.s().equals("예약") && x.cy() > H * 0.4 && m.looks++ < 3) return new Move(DOWN, -1, "예약 상품 찾아 내려 보기");
        }
        if (m.coming > 0 && !m.shop && !listed(c, H) && sparse(c)) { // 1.32 가게를 누른 뒤 화면이 다 뜨기 전에 제목을 또 누르지 않게
            m.coming--;
            return new Move(WAIT, -1, "가게 화면이 뜨기를 기다림");
        }
        if (m.coming > 0 && !m.shop && key.equals(m.tapped)) { // 1.34 (기록 08:22:17 → 08:22:19) 눌렀는데 아직 그대로 → 다른 가게를 누르지 않고 기다린다
            m.coming--;
            if (m.coming <= 0 && !m.mid && word(r, c, H) < 0) for (int i : shopCells(c, name, r.query, H)) if (CoachBook.fits(r, c.get(i).s()) && Math.abs(c.get(i).cy() - H / 2) > H * 0.12) { // 1.35 (기록 08:53:03~13: 보이는 가게를 눌러도 안 열림) 막대에 반쯤 깔렸을 수 있다 → 가운데로 옮겨 한 번 더
                m.mid = true;
                m.tapped = "";
                m.coming = 0;
                return new Move(MIDDLE, i, "눌러도 안 열림 → 가게 줄을 화면 가운데로 옮겨 다시");
            }
            return new Move(WAIT, -1, "누른 가게가 열리기를 기다림");
        }
        if (m.hits > 0 && !m.shop && now() - m.hitAt < 1300 && listed(c, H)) { // 1.36 (기록 12:52:29~30: 목록에 글이 더 붙어 화면이 달라지자 열리는 중인 가게를 세 번 눌렀다)
            Move w = new Move(WAIT, -1, "누른 가게가 열리기를 기다림");
            w.max = 300;
            return w;
        }
        if (asking(c) >= 0 || m.shop && m.time) return null; // 1.36 (영상 13:22) 확인 창에 적힌 가게 이름을 목록의 가게로 알고 눌렀다
        List<Integer> cells = word(r, c, H) >= 0 ? new ArrayList<>() : shopCells(c, name, r.query, H); // 1.35 최근 검색어는 가게가 아니다
        for (int i : cells) {
            boolean here = r.searched || !CoachBook.needBranch(r) && flat(c.get(i).s()).equals(flat(name)); // 검색 전이면 지점까지 똑같은 이름만
            if (!CoachBook.fits(r, c.get(i).s())) continue; // 1.34 말하지 않은 지점은 누르지 않는다 (문정역을 부탁했는데 '송파가락점'을 눌렀다)
            if (here && m.hitsAll >= 5) { // 1.36 (가짜 폰: 눌러도 안 열리는 목록에서 검색어마다 되풀이해 2분) 다섯 번까지만 누르고, 찰스님께 한 번 부탁한 뒤 다음 앱으로
                String shop = "'" + CoachPolicy.cut(c.get(i).s(), 24) + "'";
                return m.shopHelps++ < 1 ? new Move(HELP, i, shop) : new Move(END, i, "가게 " + shop + "을(를) 여러 번 눌러도 열리지 않음");
            }
            if (here && m.hits >= 3 && !r.more.isEmpty()) return new Move(REQUERY, -1, "가게를 세 번 눌러도 안 열림 → '" + r.more.get(0) + "'(으)로 다시 검색");
            if (here && !m.mid && (c.get(i).cy() > H * 0.92 || covered(c, i) || barred(c, i))) { // 1.35 맨 아래에 걸쳤거나 다른 단추에 덮임 → 먼저 가운데로
                m.mid = true;
                return new Move(MIDDLE, i, "가게 줄이 가려져 있어 화면 가운데로 옮김");
            }
            if (here && m.first("가게" + key + i + m.mid) && (m.coming = m.hits == 0 ? 3 : 1) > 0) { // 1.35 처음 누른 것이 안 열렸으면 같은 가게의 다른 칸은 짧게만 본다
                m.tapped = key;
                m.hitAt = now();
                m.hits++;
                m.hitsAll++;
                return new Move(TAP, i, "가게 '" + CoachPolicy.cut(c.get(i).s(), 30) + "'");
            }
        }
        if (m.hits > 0 && !m.shop && !cells.isEmpty() && !r.more.isEmpty() && flat(r.more.get(0)).equals(flat(name))) // 1.34 눌러도 안 열리면 그 이름으로 바로 검색
            return new Move(REQUERY, -1, "가게를 눌러도 안 열림 → '" + r.more.get(0) + "'(으)로 바로 검색");
        if (m.hits > 0 && !m.shop && key.equals(m.tapped)) { // 1.35 눌러도 그대로인 화면에서 '결과가 뜨기'를 더 기다리지 않는다
            m.waits = 999;
            m.sheets = Math.max(m.sheets, 3);
        }
        return null;
    }

    /** 1.36 찰스님이 가게를 눌러 주신 뒤인지: 가게 화면이 되었거나, 앞 화면의 글이 거의 남아 있지 않다. */
    static boolean opened(List<Cell> was, List<Cell> c, int H) {
        if (c.isEmpty()) return false;
        if (detail(c, H) && !detail(was, H)) return true;
        Set<String> a = new HashSet<>(), b = new HashSet<>();
        for (Cell x : was) if (!x.s().isEmpty()) a.add(x.s());
        for (Cell x : c) if (!x.s().isEmpty()) b.add(x.s());
        if (a.isEmpty() || b.isEmpty()) return false;
        int kept = 0;
        for (String s : a) if (b.contains(s)) kept++;
        return kept * 10 < a.size() * 4;
    }

    private static boolean exact(List<Cell> c, String name, double top, double bottom) {
        for (Cell x : c) if (!x.edit && x.cy() >= top && x.cy() < bottom && flat(x.s()).equals(flat(name))) return true;
        return false;
    }

    /** 이 화면은 폰이 정하지 않고 PC 에 묻는다. */
    private static final Move PC = new Move("pc", -1, "");

    private static final Pattern VISIT = Pattern.compile("(방문|예약|일정).{0,14}(맞으신가요|맞나요|맞으세요|맞습니까)|(방문|예약) ?일정을 ?(다시|한 ?번 ?더)");

    /**
     * 1.29 '내일 방문이 맞으신가요? 12.23(수) 오후 1:00 2명 [취소][확인]' 창: 적힌 것이 부탁한 것과 다 같을 때만 확인(확인 카드를 거침), 다르면 취소하고 다시 고른다.
     * (실제로 창이 막 뜰 때 누르면 인원이 처음 값 2명에 머문다.)
     */
    private static Move visit(CoachBook.Req r, List<Cell> c, Mem m, String key, LocalDate today) {
        int at = asking(c), ok = -1, no = -1;
        if (at < 0) {
            m.askAt = 0;
            m.lost = "";
            m.deep.clear();
            return null;
        }
        if (r.date.isEmpty() || r.time.isEmpty() || r.people <= 0) return null;
        final long now = now();
        if (m.askAt == 0) m.askAt = now;
        LocalDate want = LocalDate.parse(r.date);
        String day = "", time = "", ppl = "";
        boolean dayOk = false;
        List<Cell> own = c.subList(at, c.size());
        for (int i = at; i < c.size(); i++) {
            String s = c.get(i).s();
            if (c.get(i).click && s.matches("확인|네|예|맞아요|예약 ?진행(하기)?")) ok = i;
            else if (c.get(i).click && s.matches("취소|아니요|아니오|다시 ?선택(하기)?|수정(하기)?")) no = i;
            Matcher p = PEOPLE.matcher(s);
            if (p.matches()) ppl = p.group(1);
            if (time.isEmpty() && clockOf(s, own, i - at) != null) time = clockOf(s, own, i - at);
            if (day.isEmpty() && s.length() <= 24 && !s.contains("명") && Pattern.compile("\\d{1,2} ?[월./] ?\\d{1,2}").matcher(s).find()) {
                day = s;
                dayOk = sameDate(s, want, today);
            }
        }
        if (ok < 0 && no >= 0) ok = partner(c, at, no);
        // 1.36 (영상 13:22) 칸으로 못 읽은 것은 창의 글을 이어서, 그래도 없으면 안 보인다고 표시된 글까지
        StringBuilder near = new StringBuilder();
        for (int i = at + 1; i < (ok > at ? ok : c.size()); i++) near.append(c.get(i).s()).append(' ');
        for (String s : new String[]{near.toString(), String.join(" ", m.deep)}) {
            Matcher x = IN_PEOPLE.matcher(s);
            if (ppl.isEmpty() && x.find()) ppl = x.group(1);
            x = IN_CLOCK.matcher(s);
            if (time.isEmpty() && x.find() && clockOf(x.group().trim(), own, 0) != null) time = clockOf(x.group().trim(), own, 0);
            x = IN_DATE.matcher(s);
            if (day.isEmpty() && x.find()) {
                day = x.group().trim();
                dayOk = sameDate(day, want, today);
            }
        }
        boolean pOk = ppl.isEmpty() || Integer.parseInt(ppl) == r.people, tOk = time.isEmpty() || time.equals(r.time), dOk = day.isEmpty() || dayOk;
        m.lost = ((day.isEmpty() ? "날짜 " : "") + (time.isEmpty() ? "시간 " : "") + (ppl.isEmpty() ? "인원 " : "") + (ok < 0 ? "[확인] 단추" : "")).trim();
        final long gone = now - m.askAt;
        if (dOk && pOk && tOk) { // 다른 것이 하나도 없음
            if (gone < (ok < 0 ? 2500 : m.lost.isEmpty() ? 0 : 900)) return pause("확인 창의 글자를 다 읽는 중", 250);
            if (m.oks > 0 && now - m.pressAt < 2600) return pause("신청서가 뜨기를 기다림", 400); // 자리를 잡는 중
            if (ok < 0 || m.oks >= 2) return m.helps++ < 1 ? new Move(HELP, ok, "[확인]") : new Move(END, at, "확인 창의 [확인]이 눌리지 않음");
            boolean named = titled(own, CoachBook.brand(r)) || !r.place.isEmpty() && titled(own, r.place), other = false;
            if (!named) for (int i = at + 1; i < ok; i++) { // 1.35 창에 적힌 가게 이름을 확인 카드에 보여 드린다
                String x = c.get(i).s();
                if (c.get(i).click || x.length() < 2 || x.length() > 30 || VISIT.matcher(x).find() || x.matches(".*(방문|일정|확인).*|[\\d.:/ ]+") || CLOCK.matcher(x).matches() || PEOPLE.matcher(x).matches() || sameDate(x, want, today) || m.shop && x.matches(".{1,14} ?·.{0,30}")) continue; // '문정 · 육류,고기요리'는 가게 이름이 아니다
                r.note = "⚠ 확인 창에 적힌 가게는 '" + x + "'이에요.";
                other = true;
                break;
            }
            m.oks++;
            m.pressAt = now;
            if (!time.isEmpty() && !day.isEmpty() && !ppl.isEmpty()) m.people = m.date = m.time = m.sheet = true; // 1.45 확인 창에 다 맞게 적혀 있음 = 어느 길로 골랐든 고른 것
            Move y = new Move(PRESS, ok, "'" + c.get(ok).s() + "' (" + (m.lost.isEmpty() ? "날짜·시간·인원이 맞음" : "다른 것은 없고 " + m.lost + "은(는) 못 읽음 → 신청서에서 다시 봄") + (m.oks > 1 ? ", 안 눌려서 다시" : "") + ")");
            y.ask = other || !named && !m.shop; // 1.35 이름이 다르게 적혀 있으면 (가게 화면에서 본 곳이라도) 찰스님께 보여 드리고
            y.held = !y.ask;
            return y;
        }
        if (gone < 350) return pause("확인 창의 날짜·시간·인원을 맞춰 보는 중", 200); // 창이 막 뜨는 순간일 수 있다
        String what = !pOk ? "인원이 " + r.people + "명이 아니라 " + ppl + "명" : !tOk ? "시간이 " + CoachBook.clock(r.time) + "가 아니라 " + CoachBook.clock(time) : "날짜가 '" + day + "'";
        if (no < 0 || m.redo++ >= 2) return new Move(END, at, "확인 창에 " + what + "으로 나와서 멈춤 (누르지 않음)");
        m.people = m.date = m.time = m.preset = false;
        m.shake = !pOk ? 1 : !tOk ? 0 : 2;
        m.askAt = 0;
        m.swipes = 0;
        m.tried.clear();
        return new Move(TAP, no, "확인 창에 " + what + "으로 나옴 → 취소하고 다시 고름");
    }

    /** 1.36 고를 수 있는 옆 인원 (4명이면 5명, 없으면 3명). 없으면 -1. */
    private static int beside(List<Cell> c, List<Integer> pc, int people) {
        int up = -1, down = -1;
        for (int i : pc) {
            Matcher x = PEOPLE.matcher(c.get(i).s());
            if (!x.matches() || covered(c, i) || !live(c, i) || OFF.matcher(c.get(i).s()).find()) continue;
            int n = Integer.parseInt(x.group(1));
            if (n == people + 1) up = i;
            else if (n == people - 1) down = i;
        }
        return up >= 0 ? up : down;
    }

    /** 1.36 고를 수 있는 옆 날짜 (다음 날, 없으면 앞날). 없으면 -1. */
    private static int besideDay(List<Cell> c, LocalDate want, LocalDate today) {
        for (LocalDate d : new LocalDate[]{want.plusDays(1), want.minusDays(1)}) {
            int i = d.isBefore(today) ? -1 : dateCell(c, d, today)[0];
            if (i >= 0 && live(c, i) && !OFF.matcher(c.get(i).s() + " " + c.get(i).desc).find()) return i;
        }
        return -1;
    }

    private static final Pattern IN_PEOPLE = Pattern.compile("(?<!\\d)(\\d{1,2}) ?명"), IN_CLOCK = Pattern.compile("(오전|오후) ?\\d{1,2}(:\\d{2}|시( ?\\d{1,2}분)?)|(?<![\\d:])\\d{1,2}:\\d{2}(?![\\d:])"),
            IN_DATE = Pattern.compile("(?<![\\d.:])\\d{1,2} ?[월./] ?\\d{1,2}(?![\\d:])");

    /** 1.36 '내일 방문이 맞으신가요?' 창이 떠 있으면 그 제목의 자리 (없으면 -1). */
    static int asking(List<Cell> c) {
        for (int i = 0; i < c.size(); i++) if (c.get(i).s().length() <= 60 && !c.get(i).edit && VISIT.matcher(c.get(i).s()).find()) return i;
        return -1;
    }

    /** 1.36 가게 화면의 요약 칸('내일 (목) · 4명')이 보이는데 부탁과 다르면 true (주소에 넣은 날짜·인원이 안 먹은 것). */
    private static boolean chipOff(CoachBook.Req r, List<Cell> c, LocalDate today) {
        boolean bad = false;
        for (Cell x : c) {
            String s = x.s();
            Matcher p = DAY_CHIP.matcher(s);
            if (!x.click || s.length() > 30 || !p.matches()) continue;
            if (Integer.parseInt(p.group(2)) == r.people && sameDate(p.group(1).trim(), LocalDate.parse(r.date), today)) return false;
            bad = true;
        }
        return bad;
    }

    private static final Pattern DAY_CHIP = Pattern.compile("((?:오늘|내일|모레|\\d{1,2} ?[./월] ?\\d{1,2}).{0,14}?)[·,|] ?(\\d{1,2}) ?명");

    /** [취소]와 나란한 하나뿐인 다른 단추 (글자를 못 읽었어도). */
    private static int partner(List<Cell> c, int from, int no) {
        int hit = -1;
        for (int i = from; i < c.size(); i++) {
            Cell x = c.get(i), n = c.get(no);
            if (i == no || !x.click || !x.enabled || x.edit || Math.abs(x.cy() - n.cy()) > n.h() / 3 || Math.abs(x.h() - n.h()) > n.h() / 2 || x.w() < n.w() / 2 || x.w() > n.w() * 2 || undoes(x.s())) continue;
            if (hit >= 0) return -1;
            hit = i;
        }
        return hit;
    }

    private static Move pause(String why, int max) {
        Move v = new Move(WAIT, -1, why);
        v.max = max;
        return v;
    }

    /** 가게 화면에 시간표가 같이 있는데 날짜·인원이 다른 때: '12.22(화) · 2명' 같은 요약 칸을 눌러 고르는 창을 연다. */
    private static final Pattern SUM = Pattern.compile("^(날짜.{0,4}인원.*|인원.{0,4}날짜.*|(.*\\d{1,2} ?[./월] ?\\d{1,2}.*|(오늘|내일|모레).*)\\d{1,2} ?(명|인).*)$");

    private static Move open(List<Cell> c, int H, Mem m, String key) {
        if (days(c).size() >= 14 || peopleChips(c).size() >= 4) return null; // 고르는 창이 이미 떠 있다 (뒤에 깔린 가게 화면을 누르지 않게)
        for (int i = 0; i < c.size(); i++) {
            Cell x = c.get(i);
            if (x.click && x.s().length() <= 40 && SUM.matcher(x.s()).matches() && m.first("요약" + key)) return new Move(TAP, i, "날짜·인원 고르는 칸 '" + x.s() + "'");
        }
        int b = reserve(c, H);
        return b >= 0 && m.shop && m.first("예약" + key) ? new Move(PRESS, b, "'" + c.get(b).s() + "'") : null;
    }

    private static Move form(CoachBook.Req r, List<Cell> c, Mem m, String key, String all, LocalDate today) {
        if (r.date.isEmpty() || r.time.isEmpty() || r.people <= 0) return null;
        LocalDate want = LocalDate.parse(r.date);
        List<Integer> pc = peopleChips(c);
        List<String> hm = new ArrayList<>();
        List<Integer> ts = times(c, hm);
        boolean cal = days(c).size() >= 14;
        m.over = false;
        int[] pane = "catch".equals(r.kind) && cal ? pane(c) : null;
        if (pane != null) { // 1.45 (영상 23:19) 넓은 화면의 가운데 창 밖으로 넘친 칸은 보이지 않는 칸이다 → 누르거나 거기서 밀지 않는다
            for (int k = ts.size() - 1; k >= 0; k--) if (c.get(ts.get(k)).cx() < pane[0] || c.get(ts.get(k)).cx() > pane[1]) {
                m.over |= c.get(ts.get(k)).cx() > pane[1];
                ts.remove(k);
                hm.remove(k);
            }
            for (int k = pc.size() - 1; k >= 0; k--) if (c.get(pc.get(k)).cx() < pane[0] || c.get(pc.get(k)).cx() > pane[1]) pc.remove(k);
        }
        if (pc.size() < 2 && ts.isEmpty() && !cal) return null;
        m.reserve = m.sheet = true;
        m.opening = 0;
        m.gap |= m.choseAt > 0 && ts.isEmpty(); // 1.35 고르자마자 시간표가 비었다 = 새로 불러오는 중 (실제 사이트에서 재 보니 0.5초쯤 뒤에 새로 뜬다)
        if (!cal && ts.isEmpty() && pc.size() >= 2 && !m.date && m.settle++ < ("catch".equals(r.kind) ? 2 : 1)) return new Move(WAIT, -1, "예약 창이 다 뜨기를 기다림"); // 1.32 달력이 뜨기 전에 인원을 누르면 처음 값으로 되돌아간다
        if (cal && ts.isEmpty() && !m.date && m.first3 < 3 && !m.unread && !asks(c)) { // 1.32 캐치테이블은 처음 날짜의 시간표가 뜨기 전에 누른 것이 사라진다
            m.first3++;
            return new Move(WAIT, -1, "예약 창이 다 뜨기를 기다림");
        }
        if (m.people && pc.size() >= 2 && m.again < 4) { // 1.29 눌렀는데 다른 인원이 골라져 있으면 다시
            int on = 0;
            for (int i : pc) {
                Matcher x = PEOPLE.matcher(c.get(i).s());
                if (c.get(i).on && x.matches()) on = Integer.parseInt(x.group(1));
            }
            if (on > 0 && on != r.people) {
                m.people = m.time = false;
                m.again++;
            }
        }
        if (m.shake > 0) { // 1.36 화면에는 4명인데 확인 창에는 2명 (실제 사이트에서 일곱 번에 한 번): 이미 골라진 단추는 또 눌러도 아무 일이 없다 → 옆의 것을 눌렀다가 다시
            int near = m.shake == 1 ? beside(c, pc, r.people) : besideDay(c, want, today);
            if (near >= 0 || m.shake == 1 && pc.size() >= 2 || m.shake == 2 && cal) m.shake = 0;
            if (near >= 0) {
                m.people = m.date = m.time = false;
                m.times.clear();
                Move y = new Move(CHOOSE, near, "'" + c.get(near).s() + "'(으)로 바꿨다가 다시 고르기 (앱이 앞의 값을 들고 있어서)");
                y.max = 700;
                return y;
            }
        }
        // 인원
        if (!m.people && pc.size() >= 2) {
            int lo = 99, hi = 0, last = pc.get(0);
            for (int i : pc) {
                Matcher x = PEOPLE.matcher(c.get(i).s());
                if (!x.matches()) continue;
                int n = Integer.parseInt(x.group(1));
                if (n == r.people && !covered(c, i)) {
                    m.people = true;
                    m.swipes = 0;
                    if (!live(c, i) || OFF.matcher(c.get(i).s()).find()) return new Move(END, i, r.people + "명은 온라인으로 고를 수 없음");
                    if (c.get(i).on) break;
                    m.times.clear();
                    Move y = new Move(CHOOSE, i, "인원 " + r.people + "명");
                    if (m.preset) y.max = 260; // 1.36 이미 골라져 있어 화면이 그대로다 (사이트가 가끔 처음 값 2명으로 넘겨서, 한 번은 눌러 둔다)
                    return y;
                }
                lo = Math.min(lo, n);
                if (n >= hi) {
                    hi = n;
                    last = i;
                }
            }
            if (!m.people) {
                if (r.people > hi && m.swipes++ < 6 && m.first("인원줄" + key)) return swipe(c, pc, last, false, r.people - hi + 1, "인원 줄 넘기기 (" + hi + "명까지 보임)");
                if (r.people < lo && m.back++ < 6 && m.first("인원줄앞" + key + m.swipes)) return swipe(c, pc, pc.get(0), true, lo - r.people + 1, "인원 줄 앞으로 넘기기 (" + lo + "명부터 보임)");
                return r.people > hi && m.swipes > 0 ? new Move(END, last, r.people + "명은 온라인으로 고를 수 없음 (" + hi + "명까지 보임)") : null;
            }
        }
        if (!m.people && pc.size() == 1 && c.get(pc.get(0)).s().matches(".*(?<!\\d)" + r.people + " ?(명|인).*")) m.people = true; // 이미 맞게 골라져 있음
        if (m.preset && !m.date && !ts.isEmpty()) { // 1.36 주소로 열면 그날의 시간표가 이미 떠 있다 (실제 사이트로 확인). 맞는지는 시간을 누른 뒤의 확인 창에서 다시 본다
            m.date = hm.contains(r.time);
            m.preset = m.date;
            m.blind = false;
        }
        if (m.date && cal && !m.time && m.day < 3) { // 1.32 눌렀는데 다른 날이 골라져 있으면 다시 (창이 막 떴을 때 누르면 처음 값으로 돌아간다)
            int[] d = dateCell(c, want, today);
            boolean other = false;
            for (int i : days(c)) other |= c.get(i).on && !PEOPLE.matcher(c.get(i).s()).matches();
            if (d[0] >= 0 && c.get(d[0]).on) m.blind = false; // 고른 날이 표시됨
            if (d[0] >= 0 && !c.get(d[0]).on && other) {
                m.date = m.preset = false;
                m.day++;
            }
        }
        // 날짜
        if (!m.date) {
            int[] d = dateCell(c, want, today);
            if (d[0] >= 0) {
                Cell x = c.get(d[0]);
                m.date = true;
                m.swipes = 0;
                if (!live(c, d[0]) || OFF.matcher(x.s() + " " + x.desc).find()) return new Move(END, d[0], want.getMonthValue() + "월 " + want.getDayOfMonth() + "일은 고를 수 없음 (휴무이거나 마감)");
                m.blind = true;
                for (int i : days(c)) m.blind &= !c.get(i).on; // 골라진 날이 표시되지 않는 달력
                if (m.blind) m.old = hm.toString();
                m.times.clear(); // 앞 날짜의 시간을 '가능한 시간'이라고 말하지 않게
                if (!x.on) return new Move(CHOOSE, d[0], "날짜 " + want.getMonthValue() + "월 " + want.getDayOfMonth() + "일");
            } else if (d[0] == -2 && d[1] >= 0 && m.months++ < 4) return new Move(TAP, d[1], "다음 달로");
            else if (cal) return null;
        }
        if (m.date && m.blind && !m.time && !ts.isEmpty() && !m.old.equals("[]") && hm.toString().equals(m.old) && !shown(c, want)) { // 1.32 앞 날짜의 시간표가 남아 있는 동안 고르지 않게
            boolean later = "catch".equals(r.kind); // 1.36 (영상 13:22: 시간표가 같은 날이라 14초를 기다림) 캐치테이블은 시간을 누르면 날짜·시간·인원이 적힌 창이 떠서 거기서 맞춰 본다
            if (now() - m.choseAt < (later ? 1200 : 2500)) return pause("고른 날의 시간표로 바뀌기를 기다림", 400);
            int[] d = !later && m.day++ < 1 ? dateCell(c, want, today) : new int[]{-1};
            if (d[0] >= 0) { // 날짜마다 시간표가 같을 수도 있어 한 번만 다시 누르고 넘어간다
                return new Move(CHOOSE, d[0], "날짜 " + want.getMonthValue() + "월 " + want.getDayOfMonth() + "일 (시간표가 그대로라 다시)");
            }
        }
        if (m.choseAt > 0 && !m.time && !m.preset) { // 1.35 빨리 누르게 되어, 날짜·인원을 고른 뒤 시간표가 새로 뜬 것을 보고 시간을 고른다 (그대로면 1.2초까지만 기다림)
            if (!m.gap && hm.toString().equals(m.old2) && now() - m.choseAt < 1200) return pause("고른 것에 맞는 시간표로 바뀌기를 기다림", 400);
            if (!ts.isEmpty()) m.choseAt = 0;
        }
        // 시간 — 날짜와 인원이 맞는 화면에서만 (다른 날의 시간을 고르지 않게)
        if (!m.time && !ts.isEmpty()) {
            boolean dateOk = m.date, peopleOk = m.people || Pattern.compile("(?<!\\d)" + r.people + " ?(명|인)(?![가-힣])").matcher(all).find();
            for (String line : all.split("\n")) dateOk |= line.length() <= 40 && sameDate(line, want, today);
            if (!dateOk || !peopleOk) return null;
            boolean row = true, lit = false;
            for (int i : ts) lit |= live(c, i) && !OFF.matcher(c.get(i).s() + " " + c.get(i).desc).find();
            if (!lit && m.grey++ < 4) return new Move(WAIT, -1, "시간 단추가 켜지기를 기다림"); // 1.32 자리를 불러오는 동안 모두 꺼져 있다 ('마감'이 아님)
            int under = -1;
            for (int k = ts.size() - 1; k >= 0; k--) if (hm.lastIndexOf(hm.get(k)) != k) { // 1.29 뒤에 깔린 가게 화면에도 같은 시간표가 있다 → 위에 뜬 창의 것만
                ts.remove(k);
                hm.remove(k);
            }
            for (int k = 0; k < ts.size(); k++) if (live(c, ts.get(k)) && !OFF.matcher(c.get(ts.get(k)).s() + " " + c.get(ts.get(k)).desc).find()) m.times.add(hm.get(k)); // 마감이라고 말할 때 뒤쪽의 가능한 시간도 알려 준다
            for (int k = 0; k < ts.size(); k++) {
                Cell x = c.get(ts.get(k));
                boolean off = !live(c, ts.get(k)) || OFF.matcher(x.s() + " " + x.desc).find();
                row &= Math.abs(x.cy() - c.get(ts.get(0)).cy()) < 40;
                if (!hm.get(k).equals(r.time)) continue;
                if (covered(c, ts.get(k))) { // 뒤에 깔린 가게 화면의 같은 시간이거나, '닫기·다음' 줄 밑
                    under = ts.get(k);
                    continue;
                }
                if (off) return new Move(END, ts.get(k), CoachBook.clock(r.time) + " 마감" + left(m, r.time));
                m.time = true;
                m.swipes = 0;
                m.after = 7;
                if (!x.on) return new Move(CHOOSE, ts.get(k), "시간 " + CoachBook.clock(r.time));
            }
            if (!m.time && under >= 0) return m.under++ < 3 ? new Move(DOWN, under, CoachBook.clock(r.time) + "가 아래 단추에 가려짐 → 내림") : null;
            if (!m.time) {
                int first = min(hm.get(0)), end = min(hm.get(hm.size() - 1)), want2 = min(r.time);
                boolean line = row && ts.size() >= 3 && first < end; // 이른 시간부터 한 줄로 늘어선 때
                String seen = hm.toString();
                boolean am = false, pm = false;
                for (Cell x : c) {
                    am |= x.s().equals("오전");
                    pm |= x.s().equals("오후");
                }
                boolean below = !row || am && !pm && want2 >= 720 || seen.equals(m.seen); // 네이버: 오전 줄 아래에 오후 줄이 더 있다. 옆으로 밀어도 그대로면 아래를 본다
                if (!(line && !below && want2 > first && want2 < end) && m.swipes++ < 7 && m.first((below ? "시간아래" : "시간") + key)) { // 사이에 없으면 그 시간은 없는 것
                    String why = "시간 더 보기 (" + m.times.size() + "개 봄)";
                    m.seen = seen;
                    if (below) return new Move(DOWN, ts.get(ts.size() - 1), why);
                    boolean back = line && want2 < first;
                    return swipe(c, ts, ts.get(back ? 0 : ts.size() - 1), back, Math.max(1, ts.size() - ((back ? first - want2 : want2 - end) > 90 ? 1 : 3)), why); // 1.45 멀리 있으면 한 번에 넉넉히
                }
                if (line && want2 > end && (m.over || cut(c, ts))) return null; // 1.43 줄이 끝까지 안 넘어간 것뿐이다 → '자리가 없어요'라고 하지 않는다
                return new Move(END, ts.get(0), CoachBook.clock(r.time) + " 자리가 화면에 없음" + left(m, r.time));
            }
        }
        if (!m.time && ts.isEmpty() && !m.unread && (m.date || m.people) && m.first("기다림" + key + m.date + m.people)) return new Move(WAIT, -1, "시간표가 뜨길 기다림");
        if (!m.time && ts.isEmpty() && cal && m.date && m.people) { // 1.32 시간표 대신 까닭이 적혀 있으면 그대로 말한다 ('1인 예약은 전화로 확인해주세요')
            for (int i = 0; i < c.size(); i++) {
                String s = c.get(i).s();
                if (!NO_TIME.matcher(s).find() || s.length() > 60 || s.contains("당일") && !want.equals(today)) continue; // 앞 날짜의 안내가 아직 남은 것
                return m.notice++ < 1 ? new Move(WAIT, -1, "안내 글이 그대로인지 한 번 더 봄") : new Move(END, i, "'" + s + "' 라고 나옴");
            }
            if (!m.unread && m.notice++ < 3) return new Move(WAIT, -1, "시간표가 뜨길 기다림");
        }
        // 다 고름 → 아래쪽 단추
        if ((m.time || ts.isEmpty()) && (m.date || m.people)) {
            int go = -1;
            for (int i = 0; i < c.size(); i++) {
                Cell x = c.get(i);
                if (x.click && live(c, i) && !x.edit && GO.matcher(x.s()).matches() && !covered(c, i) && (go < 0 || x.t >= c.get(go).t)) go = i;
            }
            if (go >= 0 && m.first("다음" + key + m.people + m.date + m.time)) return new Move(PRESS, go, "'" + c.get(go).s() + "'");
            if (go < 0 && m.time && m.first("고른 뒤" + key)) return new Move(WAIT, -1, "다음 창이 뜨길 기다림");
            if (go < 0 && m.time && !ts.isEmpty() && m.retime < 2) for (int k = 0; k < ts.size(); k++) { // 1.35 시간표가 바뀌는 순간에 눌러 사라졌으면 한 번 더
                if (!hm.get(k).equals(r.time) || c.get(ts.get(k)).on || covered(c, ts.get(k)) || !live(c, ts.get(k))) continue;
                m.retime++;
                m.after = 7;
                return new Move(CHOOSE, ts.get(k), "시간 " + CoachBook.clock(r.time) + " (안 눌려서 다시)");
            }
        }
        return null;
    }

    private static final Pattern LAST_GO = Pattern.compile("^(예약|(매장 ?)?예약 ?(신청|접수|확정)|신청|(예약금 ?0원|자동결제)(으)?로 ?예약)( ?하기)?$|^동의하고 ?.*(예약|신청|결제).*|^(밀어서 ?|[\\d,]+ ?원 ?)?결제( ?하기)?$"),
            AGREE = Pattern.compile("^((약관 ?)?(모두|전체|전부) ?동의.{0,8}|위 ?내용을 ?확인.*동의합니다\\.?)$"), SURE = Pattern.compile("최종 ?확정하시겠|예약을 ?(확정|진행|신청)하시겠");

    /**
     * 1.32 예약자·약관이 있는 마지막 화면과 '예약을 최종 확정하시겠어요?' 창 (캐치테이블 사이트 코드에서 차례를 확인). 동의·예약 단추는 모두 확인 카드를 거친다.
     * 결제 단추를 골라도 click() 이 누르지 않고 '직접 결제해 주세요'로 끝낸다.
     */
    private static Move finish(CoachBook.Req r, List<Cell> c, Mem m, String key) {
        if (r.date.isEmpty() || r.time.isEmpty() || r.people <= 0 || days(c).size() >= 14 || peopleChips(c).size() >= 4) return null;
        boolean sure = false;
        for (Cell x : c) sure |= SURE.matcher(x.s()).find();
        sure |= "catch".equals(r.kind) && m.time && !lastPage(c) && applyModal(c) >= 0; // 1.44
        if (!sure && !(m.time && lastPage(c))) return null;
        String off = otherDay(r, c);
        if (!off.isEmpty()) return new Move(END, -1, "마지막 화면의 날짜가 '" + off + "'(으)로 나와 누르지 않음");
        int go = -1, ag = -1;
        for (int i = 0; i < c.size(); i++) {
            Cell x = c.get(i);
            String s = x.s();
            if (x.click && LAST_GO.matcher(s).matches() && !covered(c, i) && (go < 0 || sure && s.contains("확정") || !(sure && c.get(go).s().contains("확정")) && x.t >= c.get(go).t)) go = i;
            if (ag < 0 && AGREE.matcher(s).matches()) ag = i;
        }
        if (go < 0) return !sure && m.finds++ < 4 ? new Move(DOWN, -1, "마지막 예약 단추 찾아 내려 보기") : null;
        if (!sure && ag >= 0 && !c.get(go).s().startsWith("동의하고")) {
            int box = ag;
            for (int i = 0; i < c.size(); i++) { // 글 옆의 네모 칸
                Cell x = c.get(i);
                if (x.click && x.s().isEmpty() && Math.abs(x.cy() - c.get(ag).cy()) <= Math.max(12, c.get(ag).h() / 2) && x.r <= c.get(ag).l + 12 && (box == ag || x.r > c.get(box).r)) box = i;
            }
            if (!c.get(box).on && !c.get(ag).on && m.first("동의")) {
                Move a = new Move(PRESS, ag, "약관 '" + CoachPolicy.cut(c.get(ag).s(), 24) + "'");
                a.ask = true;
                return a;
            }
        }
        if (!live(c, go) || !m.first("마지막" + key)) return null;
        Move v = new Move(PRESS, go, "'" + c.get(go).s() + "' (마지막 단추)");
        v.ask = true; // 1.44 화면 글이 '안 보임'으로 표시돼 확인 카드 판정(finalPress)이 못 보는 창에서도 마지막 단추는 반드시 여쭌다
        return v;
    }

    // ---------- 1.35 예약 신청서 (캐치테이블) ----------

    /** 1.44 시간을 고르면 '예약 신청' 단추가 있는 창이 먼저 뜨는 가게(레스토랑이 확인해 주는 예약). 그 단추의 자리, 없으면 -1. */
    private static int applyModal(List<Cell> c) {
        for (int i = c.size() - 1; i >= 0; i--) if (c.get(i).click && c.get(i).enabled && c.get(i).s().matches("예약 ?신청(하기)?") && !covered(c, i)) return i;
        return -1;
    }

    /** 1.44 신청서처럼 생긴 화면인지 (마지막 단추가 있고 예약자·약관 글이 보임). */
    static boolean formLike(List<Cell> c, int H) {
        return !sured(c) && applyGo(c) >= 0 && lastPage(c) && !resultPage(c) && days(c).size() < 14 && peopleChips(c).size() < 4 && !detail(c, H);
    }

    private static boolean sured(List<Cell> c) {
        for (Cell x : c) if (SURE.matcher(x.s()).find()) return true;
        return false;
    }

    /** 글 하나가 새 묶음의 제목이면 그 묶음, 아니면 빈 글. */
    private static String section(String s) {
        if (s.length() > 40) return "";
        if (s.matches("예약 ?정보.{0,4}")) return "정보";
        if (s.matches("(방문|구매) ?목적.*")) return "목적";
        if (s.matches("(\\[필수\\] ?|\\[선택\\] ?)?(매장 ?)?(이용 ?|예약 ?)?유의 ?사항.{0,4}")) return "유의";
        if (s.matches("(고객 ?|매장에 ?)?(추가 ?)?요청 ?사항.*")) return "요청";
        if (s.matches("(예약|취소|환불|노쇼|위약금)[·/및 ]*(취소|환불|노쇼|위약금)?[·/및 ]*(규정|정책|안내).{0,4}|(결제|할인) ?(수단|금액|방법|정보).{0,4}|(예약금|쿠폰|포인트).{0,6}")) return "규정";
        if (s.matches("(이용 ?|서비스 ?)?약관.{0,10}")) return "약관";
        return "";
    }

    private static final Pattern FORM_WHEN = Pattern.compile("([^·|]{2,24})· ?(오전|오후) ?(\\d{1,2})시(?: ?(\\d{1,2})분)? ?· ?(\\d{1,2}) ?명"),
            CHOICE = Pattern.compile("선택|골라|고르|있으신가요|있나요|인가요|하시나요|하실|어떤|어느|\\?");

    /** 1.45 신청서에 날짜·시간·인원이 한 줄로 적혀 있는지. */
    private static boolean whenShown(List<Cell> c) {
        for (Cell x : c) if (FORM_WHEN.matcher(x.s()).find()) return true;
        return false;
    }

    /** 1.45 달력이 있는 고르는 창의 왼쪽·오른쪽 끝 (달력의 첫 칸·끝 칸에서 한 칸만큼 더). 달력이 아니면 null. */
    static int[] pane(List<Cell> c) {
        int l = Integer.MAX_VALUE, r = 0;
        for (int i : days(c)) {
            l = Math.min(l, c.get(i).cx());
            r = Math.max(r, c.get(i).cx());
        }
        return r - l < 60 ? null : new int[]{l - (r - l) * 95 / 600, r + (r - l) * 95 / 600};
    }

    /** 1.45 달력과 인원은 있는데 시간표가 하나도 안 읽히는 창인지 (까닭이 적혀 있으면 아님). */
    static boolean timeless(List<Cell> c) {
        return days(c).size() >= 14 && peopleChips(c).size() >= 2 && times(c, new ArrayList<>()).isEmpty() && !asks(c);
    }

    /** 신청서에 적힌 '내일 (목) · 오후 1시 · 4명'이 부탁과 다르면 그 글, 맞거나 안 보이면 빈 글. 맞으면 m.whenOk. */
    private static String wrongWhen(CoachBook.Req r, List<Cell> c, Mem m, LocalDate today) {
        LocalDate want = LocalDate.parse(r.date);
        for (Cell x : c) {
            Matcher w = FORM_WHEN.matcher(x.s());
            if (!w.find()) continue;
            int h = Integer.parseInt(w.group(3)) % 12 + (w.group(2).equals("오후") ? 12 : 0), mi = w.group(4) == null ? 0 : Integer.parseInt(w.group(4));
            String day = w.group(1).trim();
            boolean known = day.matches("^(오늘|내일|모레).*") || FULL.matcher(day).find();
            if (min(r.time) != h * 60 + mi || Integer.parseInt(w.group(5)) != r.people || known && !sameDate(day, want, today)) return x.s();
            m.whenOk |= known;
        }
        return "";
    }

    /** 이름 없는 링크가 주소의 끝으로 읽힌 것 ('catchtable_official'·'id1485193566'·'details?id=…') — 신청서의 칸이 아니다. */
    static final Pattern SNS = Pattern.compile("^@?[A-Za-z0-9.]*_[A-Za-z0-9_.]*$|^@[A-Za-z0-9.]{3,}$|^id\\d{6,}$|\\w\\?id=|^(https?:|www\\.)|^[^가-힣]*(?i:instagram|facebook|youtube|app ?store|google ?play)[^가-힣]*$");

    /** 네모 칸의 글: 제 이름, 없으면 같은 줄 바로 오른쪽 글, 그것도 없으면 바로 다음 글. */
    static String boxText(List<Cell> c, int i) {
        Cell x = c.get(i);
        if (!x.s().isEmpty()) return x.s();
        int best = -1, rank = 9;
        for (int k = 0; k < c.size(); k++) {
            Cell y = c.get(k);
            if (k == i || y.s().isEmpty() || y.edit || y.box || y.cx() <= x.cx() || Math.abs(y.cy() - x.cy()) > Math.max(x.h(), y.h()) / 2 + 8) continue;
            // 1.42 (기록 20:32: 뒤에 깔린 가게 화면의 링크가 이 줄에 겹쳐 읽혀, 베이비체어 '[필수]' 칸의 이름이 'catchtable_official'이 되고 건너뛰었다) 칸 오른쪽에서 시작하는 글 → 걸친 글 → 링크 차례로
            int q = SNS.matcher(y.s()).find() ? 2 : y.l >= x.cx() ? 0 : 1;
            if (best < 0 || q < rank || q == rank && y.l < c.get(best).l) {
                best = k;
                rank = q;
            }
        }
        for (int k = i + 1; (best < 0 || rank == 2) && k < c.size() && k <= i + 3; k++) if (!c.get(k).s().isEmpty() && !c.get(k).box && !c.get(k).edit && !SNS.matcher(c.get(k).s()).find() && best < 0) best = k;
        return best < 0 ? "" : c.get(best).s();
    }

    /**
     * 1.42 이름을 알 수 없는 네모 칸이 '[필수]' 제목 바로 아래, 제목과 같은 왼쪽 줄에 있으면 그 칸은 꼭 확인할 칸이다 → 부를 이름. 아니면 빈 글.
     */
    static String mustName(List<Cell> c, int i, int W) {
        Cell x = c.get(i);
        int head = -1;
        for (int k = 0; k < c.size(); k++) {
            Cell y = c.get(k);
            if (k == i || y.box || y.radio || y.edit || y.s().isEmpty() || y.b > x.cy() || SNS.matcher(y.s()).find()) continue;
            boolean must = y.s().startsWith("[필수]"), title = !section(y.s()).isEmpty() || y.s().startsWith("[선택]");
            if (!must && !title || Math.abs(y.l - x.l) > W * 0.03) continue;
            if (head < 0 || y.t > c.get(head).t) head = k;
        }
        if (head < 0) return "";
        String h = c.get(head).s();
        if (!h.startsWith("[필수]")) return "";
        int nth = 1;
        for (int k = 0; k < c.size(); k++) {
            Cell y = c.get(k);
            if (k != i && (y.box || y.click && y.s().isEmpty()) && y.t >= c.get(head).b - 4 && y.t < x.t && Math.abs(y.l - x.l) <= W * 0.03 && y.w() <= W * 0.12) nth++;
        }
        return "[필수] 확인 칸 " + nth + " ('" + CoachPolicy.cut(h.replaceFirst("^\\[필수\\] ?", ""), 20) + "' 아래)";
    }

    /** 1.42 '[필수]' 글이 보이는데 그 왼쪽에도 바로 아래에도 누를 네모 칸이 안 읽히는지 → 화면 그림에서 찾아본다. */
    static boolean wantEyes(List<Cell> c, int W, int H) {
        for (int i = 0; i < c.size(); i++) {
            Cell t = c.get(i);
            if (!t.s().startsWith("[필수]") || t.box || t.radio || t.b > H * 0.82) continue;
            int left = boxLeft(c, i, W);
            if (left >= 0 && (c.get(left).box || !covered(c, left, true))) continue;
            if (left >= 0) return true; // 뒤에 깔린 화면의 단추가 겹쳐 읽혀 눌러도 되는지 알 수 없는 칸
            boolean under = false;
            for (int k = 0; k < c.size() && !under; k++) {
                Cell x = c.get(k);
                under = k != i && (x.box || x.radio || x.edit || x.click && x.w() < W * 0.5) && !SNS.matcher(x.s()).find() && x.t >= t.t - 4 && x.t - t.b < H * 0.12;
            }
            if (!under) return true;
        }
        return false;
    }

    /** 1.42 그림에서 본 네모 칸들을 글 칸들에 보탠다: 이름 없는 단추로 읽힌 칸은 켜졌는지까지, 아예 안 읽힌 칸은 새로. refs 는 나란한 목록(없는 칸은 null). 돌려주는 값: 본 칸 수. */
    static <T> int merge(List<Cell> c, List<T> refs, List<CoachBox.Seen> seen, int W) {
        int n = 0;
        for (CoachBox.Seen z : seen) {
            int hit = -1;
            boolean named = false;
            for (int i = 0; i < c.size(); i++) {
                Cell x = c.get(i);
                if (z.cx() < x.l || z.cx() >= x.r || z.cy() < x.t || z.cy() >= x.b) continue;
                if ((x.box || x.radio) && !x.eye) named = true;
                if (x.click && x.s().isEmpty() && x.w() <= W * 0.12 && x.h() <= W * 0.12) hit = i;
            }
            if (named) continue;
            if (hit >= 0) {
                Cell x = c.get(hit);
                if (z.on == 0) continue;
                x.box = x.eye = true;
                x.on = z.on > 0;
                n++;
                continue;
            }
            Cell x = new Cell();
            x.l = z.l;
            x.t = z.t;
            x.r = z.r;
            x.b = z.b;
            x.click = x.box = x.eye = true;
            x.on = z.on > 0;
            int at = -1, before = -1; // 같은 줄 오른쪽 글의 바로 앞에 (묶음은 차례로 나눈다)
            for (int i = 0; i < c.size(); i++) {
                Cell y = c.get(i);
                if (y.s().isEmpty() || SNS.matcher(y.s()).find()) continue;
                if (y.b <= x.t + 4 && Math.abs(y.l - x.l) < W * 0.12 && (before < 0 || y.b >= c.get(before).b)) before = i;
                if (y.l < x.r - 4 || y.l - x.r > x.w() * 2 || Math.abs(y.cy() - x.cy()) > Math.max(x.h(), y.h()) / 2 + 8) continue;
                if (at < 0 || y.l < c.get(at).l) at = i;
            }
            if (at < 0 && before >= 0) {
                List<Cell> one = new ArrayList<>(c); // 오른쪽 글도 안 읽히면 '[필수]' 제목 아래의 칸일 때만
                one.add(x);
                if (!mustName(one, one.size() - 1, W).isEmpty()) at = before + 1;
            }
            if (at < 0) continue;
            for (Cell y : c) if (y.up >= at) y.up++;
            c.add(at, x);
            if (refs != null) refs.add(at, null);
            n++;
        }
        return n;
    }

    /** 1.42 누른 뒤 신청서가 말없이 다른 자리로 옮겨졌는지 (같은 글들의 자리가 바뀌었거나 다른 부분이 보임). 붙박이 막대·줄어드는 시간은 안 센다. */
    static boolean slid(List<Cell> was, List<Cell> now) {
        java.util.Map<String, Integer> at = new java.util.HashMap<>();
        for (Cell x : was) if (x.s().length() >= 4 && !TICKER.matcher(x.s()).matches()) at.put(x.s(), at.containsKey(x.s()) ? Integer.MIN_VALUE : x.t);
        int same = 0, moved = 0, fresh = 0;
        for (Cell x : now) {
            if (x.s().length() < 4 || TICKER.matcher(x.s()).matches()) continue;
            Integer t = at.get(x.s());
            if (t == null) fresh++;
            else if (t == Integer.MIN_VALUE) continue;
            else if (Math.abs(t - x.t) > 12) moved++;
            else same++;
        }
        return moved >= 2 || moved + fresh >= 3 && fresh >= 2;
    }

    /** 1.42 신청서의 왼쪽 줄을 알려 주는 글인지 ('[필수]'·'[선택]'·묶음 제목). */
    static boolean formLine(Cell x) {
        return !x.box && !x.edit && (x.s().startsWith("[필수]") || x.s().startsWith("[선택]") || !section(x.s()).isEmpty());
    }

    /** 1.42 신청서에서 지금 화면 위쪽에 보이는 묶음의 제목 (어디가 비었는지 말해 주려고). */
    static String place(List<Cell> c, int H) {
        String out = "";
        int top = Integer.MAX_VALUE;
        for (Cell x : c) {
            String s = x.s();
            if (x.box || x.edit || x.cy() > H * 0.7 || x.t < H * 0.05 || section(s).isEmpty() && !s.startsWith("[필수]") || section(s).equals("정보") || x.t >= top) continue;
            top = x.t;
            out = s;
        }
        return CoachPolicy.cut(out, 40);
    }

    /** 1.35 글 칸에 이미 적혀 있는지 ('내용을 입력해주세요' 같은 안내 글은 빈 칸). */
    private static boolean filled(Cell x) {
        String t = x.text.trim();
        return !t.isEmpty() && !t.equals(x.desc.trim()) && !t.matches(".*(입력|작성|적어|써).{0,6}(주세요|주십시오|하세요).*");
    }

    /** 1.35 그 글이 달린 네모 칸·동그라미가 몇 번째인지 (없으면 -1). */
    static int boxAt(List<Cell> c, String text) {
        for (int i = 0; i < c.size(); i++) if ((c.get(i).box || c.get(i).radio) && boxText(c, i).equals(text)) return i;
        return -1;
    }

    /** 1.35 그 네모 칸이 켜졌는지: 1 켜짐, -1 꺼짐, 0 못 찾음. */
    static int boxState(List<Cell> c, String text) {
        int i = boxAt(c, text);
        return i < 0 ? 0 : c.get(i).on ? 1 : -1;
    }

    private static boolean said(CoachBook.Req r, String group, String option) {
        String a = r.answers.get(group), o = flat(option);
        if (o.isEmpty()) return false;
        if (a != null) return flat(a).contains(o) || flat(a).length() >= 2 && o.contains(flat(a));
        return o.length() >= 2 && flat(r.said).contains(o);
    }

    /** 신청서의 맨 아래 예약 단추 (없으면 -1). 꺼진 단추도 찾는다. */
    static int applyGo(List<Cell> c) {
        int go = -1;
        for (int i = 0; i < c.size(); i++) if ((c.get(i).click || !c.get(i).enabled) && LAST_GO.matcher(c.get(i).s()).matches() && (go < 0 || c.get(i).t >= c.get(go).t)) go = i;
        return go;
    }

    /** 신청서 안인지: 밀어 올려 제목들이 안 보여도, 앞에서 본 신청서 글과 맨 아래 예약 단추가 그대로 있으면 신청서. */
    static boolean inForm(List<Cell> c, int H, Mem m) {
        if (sured(c)) return false;
        if (applying(c)) return true;
        if (!m.form || detail(c, H) || resultPage(c) || days(c).size() >= 14) return false;
        int n = 0;
        for (Cell x : c) if (x.s().length() >= 4 && m.secOf.containsKey(x.s())) n++;
        return n >= 1 && applyGo(c) >= 0;
    }

    private static final Pattern GUEST = Pattern.compile("로그인하고 ?예약하기|회원 ?가입하며 ?예약하기|비회원(으로)? ?예약하기");

    /** 동의하는 글인지 ('[필수] 개인정보 제3자 제공 동의'·'모두 동의합니다.'). */
    private static final Pattern CONSENT = Pattern.compile("동의|약관");

    /** 확인 카드에서 이 신청서의 마지막 단추까지 승인받았는지 (90초). */
    static boolean signed(CoachBook.Req r) {
        return r.okAt > 0 && System.currentTimeMillis() - r.okAt < 90_000;
    }

    /**
     * 신청서 한 화면에서 할 일 하나: ① 적힌 날짜·시간·인원이 맞는지 ② '[필수]'라고 적힌 확인 칸에 체크(무엇에 체크했는지 r.ticks 에 적어 확인 카드에 보임)
     * ③ 꼭 골라야 하거나 적어야 하는 질문은 묻기 ④ 끝까지 내려 보며 꼭 필요한 약관을 r.agree 에 적기 ⑤ 확인 카드 한 장(SIGN) ⑥ 승인받았으면 그 약관에 체크하고 맨 아래 예약 단추.
     * '다른 사람이 방문해요'·방문 목적·'[선택]'은 건드리지 않는다. 약관은 승인받기 전에는 체크하지 않는다.
     */
    private static Move apply(CoachBook.Req r, List<Cell> c, int W, int H, Mem m, LocalDate today) {
        if (r.date.isEmpty() || r.time.isEmpty() || r.people <= 0) return null;
        m.form = m.time = m.sheet = true;
        m.opening = m.after = 0;
        for (Cell x : c) if (GUEST.matcher(x.s()).matches()) return new Move(END, -1, "로그인이 안 되어 있어서 신청서에서 멈춤"); // 실제 화면: 로그인 전이면 이름·휴대폰·비밀번호를 적는 칸이 뜬다 (적지 않는다)
        for (Cell x : c) if (x.s().length() > 1 && !x.edit && r.sheet.length() < 6000 && !(" | " + r.sheet + " | ").contains(" | " + x.s() + " | ")) r.sheet += (r.sheet.isEmpty() ? "" : " | ") + x.s();
        String off = wrongWhen(r, c, m, today);
        if (off.isEmpty()) off = otherDay(r, c);
        if (!off.isEmpty()) return new Move(END, -1, "신청서에 '" + CoachPolicy.cut(off, 40) + "'(으)로 나와서 멈춤 (예약하지 않음)");
        int go = applyGo(c);
        boolean lit = go >= 0 && live(c, go);
        if (go >= 0 && !lit) m.wasOff = true;
        // 1.36 넓은 화면에서는 신청서 옆 칸의 SNS 아이콘이 먼저 읽힌다 (기록 12:52:36: 인스타그램 아이콘을 꼭 확인할 칸으로 알고 눌렀다) → 신청서 너비 밖은 보지 않는다
        if (W > H * 0.7 && go >= 0 && c.get(go).w() > W * 0.2) { // 보통 폰에서는 옆 칸이 없으므로 가리지 않는다
            m.left = c.get(go).l;
            m.right = c.get(go).r;
            for (Cell x : c) if (!x.s().isEmpty() && Math.abs(x.cy() - c.get(go).cy()) < c.get(go).h() && !SNS.matcher(x.s()).find()) { // '이전 | 예약하기'처럼 단추가 나란한 신청서
                m.left = Math.min(m.left, x.l);
                m.right = Math.max(m.right, x.r);
            }
        }
        boolean[] out = new boolean[c.size()];
        String[] name = new String[c.size()]; // 1.42 칸의 이름. 링크 이름이 잘못 붙었거나 이름이 없는 칸도 '[필수]' 제목 아래면 꼭 확인할 칸이다
        for (int i = 0; i < out.length; i++) {
            name[i] = boxText(c, i);
            boolean sns = SNS.matcher(name[i]).find();
            if (c.get(i).s().isEmpty() && (sns || name[i].isEmpty())) {
                String must = mustName(c, i, W);
                if (!must.isEmpty()) {
                    name[i] = must;
                    sns = false;
                }
            }
            out[i] = sns || m.right > 0 && (c.get(i).cx() < m.left - W * 0.04 || c.get(i).cx() > m.right + W * 0.04);
        }
        // 묶음 나누기: 밀어 올려 제목이 안 보여도 앞에서 본 글로 어느 묶음인지 안다
        String sec = m.sec, ask = m.ask;
        for (int i = 0; i < c.size(); i++) if (!out[i] && m.secOf.containsKey(c.get(i).s())) { // 1.36 그 글보다 앞에 읽힌 이름 없는 칸도 같은 묶음 (전에는 앞 화면의 맨 아래 묶음으로 알았다)
            String[] was = m.secOf.get(c.get(i).s()).split("\\|", 2);
            sec = was[0];
            ask = was[1];
            break;
        }
        boolean need = sec.endsWith("!");
        String[] secs = new String[c.size()], asks = new String[c.size()];
        for (int i = 0; i < c.size(); i++) {
            String t = c.get(i).s();
            if (out[i]) {
                secs[i] = asks[i] = "";
                continue;
            }
            String now = c.get(i).box ? "" : section(t);
            if (!now.isEmpty()) {
                sec = now;
                need = t.startsWith("[필수]");
                ask = "";
            }
            boolean must = t.startsWith("[필수]"), may = t.startsWith("[선택]");
            if (must || may) {
                need = must;
                String q = t.substring(4).trim();
                boolean item = c.get(i).box || c.get(i).l > 0 && boxLeft(c, i, W) >= 0; // 네모 칸이 달린 줄이면 제목이 아니라 확인할 글
                if (!item) ask = q.isEmpty() && i + 1 < c.size() ? c.get(i + 1).s() : q;
            }
            sec = sec.replace("!", "") + (need ? "!" : "");
            secs[i] = sec;
            asks[i] = ask;
            if (t.length() > 1 && !LAST_GO.matcher(t).matches()) m.secOf.put(t, sec + "|" + ask);
        }
        // 네모 칸들
        java.util.LinkedHashMap<String, List<Integer>> choose = new java.util.LinkedHashMap<>();
        int sign = -1, all = -1; // 체크할 약관 · '모두 동의'
        boolean here = r.redo && m.slid && m.scans == 0; // 1.42 '예약하기'를 눌렀더니 말없이 옮겨 온 바로 그 화면: '[필수]'라고 안 적혀 있어도 여기의 빈 칸이 빠진 것이다
        for (int i = 0; i < c.size(); i++) {
            Cell x = c.get(i);
            if (x.edit || !x.eye && covered(c, i, true)) continue; // 그림에서 본 칸은 덮이지 않은 것
            boolean square = x.click && x.s().isEmpty() && x.w() <= W * 0.12 && x.h() <= W * 0.12;
            if (!x.box && !x.radio && !square) continue;
            String t = name[i], g = asks[i];
            if (out[i]) continue;
            boolean lack = false;
            if (here && x.box && !x.on && x.cy() > H * 0.05 && x.cy() < H * 0.78 && !t.startsWith("[선택]") && !AGREE.matcher(t).matches() && !t.matches("다른 ?사람이 ?방문.*") && !secs[i].startsWith("목적") && !CoachBook.pay(t)) {
                if (m.slidSec == null) m.slidSec = secs[i] + "|" + g;
                lack = m.slidSec.equals(secs[i] + "|" + g);
                if (lack && t.isEmpty()) t = "빈 확인 칸 ('" + m.slidAt + "' 쪽)";
            }
            if (t.isEmpty() || t.startsWith("[선택]") || t.matches("다른 ?사람이 ?방문.*") || t.equals("[필수]")) continue;
            boolean must = secs[i].endsWith("!") || t.startsWith("[필수]") || lack;
            if (AGREE.matcher(t).matches()) {
                all = i;
                continue;
            }
            if (CONSENT.matcher(t).find() && t.length() <= 60 && !secs[i].startsWith("유의") && !secs[i].startsWith("목적")) { // 약관
                if (!must && !(m.agree.isEmpty() && t.matches("개인 ?정보 ?제 ?3자 ?제공 ?동의"))) continue;
                if (!CoachBook.pay(t) && !m.agree.contains(t)) m.agree.add(t);
                if (r.redo && x.eye && !x.on && m.signedBox.contains(t) && m.first("다시|" + t)) { // 1.42 체크했는데 그림에서 보니 꺼져 있음 → 한 번 더
                    m.signedBox.remove(t);
                    m.unlit = true;
                }
                if (sign < 0 && !x.on && !m.signedBox.contains(t) && !CoachBook.pay(t)) sign = i;
                continue;
            }
            if (!must || !lack && (secs[i].startsWith("목적") || secs[i].startsWith("약관") || secs[i].startsWith("규정") || section(t).length() > 0)) continue;
            boolean pickOne = x.radio || CHOICE.matcher(g).find() && !t.matches(".*(다|요|니다)[.!]?$"); // '확인해주세요'는 모두 체크, '골라 주세요'·물음은 고르기
            if (pickOne) {
                if (!choose.containsKey(g)) choose.put(g, new ArrayList<>());
                choose.get(g).add(i);
                continue;
            }
            if (x.on) continue;
            if (r.ticks.contains(t)) {
                if (!r.redo || !x.eye || !m.first("다시|" + t)) continue; // 1.42 신청이 안 됐고 그림에서 보니 꺼져 있음 → 한 번 더
                m.redone++;
            }
            return new Move(TICK, i, t);
        }
        for (java.util.Map.Entry<String, List<Integer>> e : choose.entrySet()) {
            boolean on = false;
            for (int i : e.getValue()) on |= c.get(i).on || r.ticks.contains(e.getKey() + " → " + boxText(c, i));
            if (on) continue;
            List<String> l = new ArrayList<>();
            r.formOpts.clear();
            for (int i : e.getValue()) {
                String t = boxText(c, i);
                r.formOpts.add(t);
                if (said(r, e.getKey(), t)) return new Move(TICK, i, e.getKey() + " → " + t);
                l.add(t);
            }
            r.formAsk = e.getKey().isEmpty() ? "고를 것" : e.getKey();
            return new Move(ASK, -1, "'" + r.formAsk + "' — " + String.join(" · ", l) + " 중에서 어떤 걸로 할까요?");
        }
        for (int i = 0; i < c.size(); i++) { // 꼭 적어야 하는 칸
            if (!c.get(i).edit || !secs[i].endsWith("!") || !secs[i].startsWith("유의") || asks[i].isEmpty() || filled(c.get(i)) || m.tried.contains("적음" + asks[i])) continue;
            if (r.answers.get(asks[i]) != null && m.first("적음" + asks[i])) return new Move(FILL, i, asks[i]);
            r.formOpts.clear();
            r.formAsk = asks[i];
            return new Move(ASK, -1, "'" + asks[i] + "' — 뭐라고 적을까요?");
        }
        m.sec = sec;
        m.ask = ask;
        boolean ok = signed(r);
        if (ok && sign >= 0) return new Move(TICK, sign, name[sign]); // 승인받은 약관
        String view = look(c);
        if (!ok) {
            boolean end = view.equals(m.bottom) || m.scans >= 8;
            if (!(lit && m.wasOff && !r.redo) && !end) { // 단추가 꺼져 있다가 켜졌으면 꼭 할 것은 다 한 것 — 더 내려가지 않는다
                m.bottom = view;
                m.scans++;
                return new Move(DOWN, -2, "신청서 아래쪽 확인");
            }
            if (all >= 0 && !c.get(all).on && m.agree.isEmpty() && !CoachBook.pay(boxText(c, all))) m.agree.add(boxText(c, all)); // 낱낱의 약관이 안 보일 때만 '모두 동의'
            if (go < 0) return new Move(ASK, -1, "신청서의 마지막 단추를 못 찾았어요. 화면을 봐 주세요.");
            if (r.redo && m.slid && !m.unlit && r.ticks.size() + m.redone <= m.had) return new Move(ASK, -1, stuck(c.get(go).s(), m)); // 1.42 끝까지 다시 봐도 빠진 것을 못 찾음 → 같은 단추를 또 누르지 않는다
            if (r.redo && m.agree.isEmpty()) return new Move(ASK, -1, "'" + c.get(go).s() + "'를 눌렀는데 신청서가 그대로예요. 화면에서 빠진 것이 있는지 봐 주신 뒤 '이어서 해 줘'라고 해 주세요.");
            if (CoachBook.pay(c.get(go).s())) return new Move(PRESS, go, "'" + c.get(go).s() + "' (결제 단추)"); // click() 이 누르지 않고 멈춘다
            if (!lit && m.agree.isEmpty()) return new Move(ASK, -1, "신청서에 더 채울 것이 있어서 '" + c.get(go).s() + "' 단추가 아직 꺼져 있어요. 열어 둔 화면에서 채워 주신 뒤 '이어서 해 줘'라고 해 주세요.");
            return new Move(SIGN, go, c.get(go).s());
        }
        if (all >= 0 && !c.get(all).on && m.agree.contains(boxText(c, all)) && !m.signedBox.contains(boxText(c, all))) return new Move(TICK, all, boxText(c, all));
        for (String t : m.agree) if (!m.signedBox.contains(t) && m.ups < 8) { // 체크할 약관이 위쪽에 있음
            boolean on = false;
            for (int i = 0; i < c.size(); i++) on |= c.get(i).on && boxText(c, i).equals(t);
            if (on) continue;
            m.ups++;
            return new Move(UP, -1, "동의할 약관을 찾아 올려 보기");
        }
        if (go < 0) return new Move(ASK, -1, "신청서의 마지막 단추를 못 찾았어요. 화면을 봐 주세요.");
        if (!lit && m.grey++ < 3) return new Move(WAIT, -1, "예약 단추가 켜지기를 기다림");
        if (!lit) return new Move(ASK, -1, "신청서에 더 채울 것이 있어서 '" + c.get(go).s() + "' 단추가 아직 꺼져 있어요. 열어 둔 화면에서 채워 주신 뒤 '이어서 해 줘'라고 해 주세요.");
        return m.first("신청") ? new Move(PRESS, go, "'" + c.get(go).s() + "' (신청서의 마지막 단추)") : null;
    }

    /** 1.42 눌러도 신청이 안 되고 빠진 것도 못 찾았을 때 하는 말. */
    static String stuck(String go, Mem m) {
        return "'" + go + "'를 눌러도 캐치테이블이 신청을 받지 않아요. " + (m.slidAt.isEmpty() ? "신청서에" : "'" + m.slidAt + "' 쪽에")
                + " 꼭 체크해야 하는 칸이 비어 있는 것 같은데 제가 못 찾았어요. 뒤 화면에서 그 칸을 눌러 주신 뒤 '이어서 해 줘'라고 해 주시면 바로 신청할게요.";
    }

    /** 그 글의 바로 왼쪽에 네모 칸이 있는지. */
    private static int boxLeft(List<Cell> c, int i, int W) {
        Cell t = c.get(i);
        for (int k = 0; k < c.size(); k++) {
            Cell x = c.get(k);
            if (k == i || x.edit || !(x.box || x.click && x.s().isEmpty() && x.w() <= W * 0.12 && x.h() <= W * 0.12)) continue;
            if (x.cx() < t.l + 12 && t.l - x.r < W * 0.12 && Math.abs(x.cy() - t.cy()) <= Math.max(x.h(), t.h()) / 2 + 8) return k;
        }
        return -1;
    }

    private static final Pattern FAILED = Pattern.compile("예약이 ?완료되지 ?않|예약을? ?(다시 ?시도|할 ?수 ?없|실패)|예약에 ?실패|이미 ?(예약|마감)된|마감되었|시간이 ?(만료|초과)|(동의|선택|입력|확인)해 ?주(세요|십시오)");

    /** 1.35 신청 단추를 누른 뒤에 뜬 '안 됐다'는 글 (신청서에 전부터 있던 글은 뺀다). 없으면 빈 글. */
    static String failed(CoachBook.Req r, List<Cell> c) {
        for (Cell x : c) if (x.s().length() <= 80 && FAILED.matcher(x.s()).find() && !r.sheet.contains(x.s()) && !x.edit) return x.s();
        return "";
    }

    /**
     * 1.35 신청 단추를 누른 뒤 (같은 승인 안에서): '예약을 최종 확정하시겠어요?' 창이면 '예약 확정'. 결제 단추는 고르지 않는다. 할 것이 없으면 null (완료 화면을 기다린다).
     */
    static Move after(CoachBook.Req r, List<Cell> c, Mem m) {
        if (r.cancel || !signed(r) || !sured(c) || !otherDay(r, c).isEmpty()) return null;
        for (int i = c.size() - 1; i >= 0; i--) if (c.get(i).click && live(c, i) && c.get(i).s().matches("(예약 ?)?(확정|신청|진행)( ?하기)?|확인|네|예") && !covered(c, i))
            return m.first("최종확정") ? new Move(PRESS, i, "'" + c.get(i).s() + "' (마지막 확인 창)") : null;
        return null;
    }

    private static final Pattern NO_TIME = Pattern.compile("예약 ?가능한 ?기간이 ?아니|예약.{0,8}전화로|전화로 ?(만 ?)?(확인|문의|예약)해|(가능한|예약 ?가능) ?(시간|자리|좌석)(이|가)? ?없|예약(이|은|을)? ?(모두 ?)?(마감되|마감됐|불가능|불가합|받지 ?않)|만석(입니다|이에요)|(이 ?날|선택한 ?날|해당 ?(날짜|일)).{0,8}휴무|빈자리 ?알림 ?(신청|받기)");

    /**
     * 1.43 (영상·기록 2026-12-23 21:09: 6시를 보려고 시간 줄을 미는데 '뒤로 가기'가 되어 예약 창이 닫힘) 화면 끝에서 시작한 옆 밀기는 안드로이드의 뒤로 가기다
     * → 옆으로 밀 때는 늘 양 끝에서 edge 만큼 안쪽에서 시작한다. 돌려주는 값: {어디서, 어디로}.
     */
    static int[] inner(int from, int to, int W, int edge) {
        int e = Math.min(edge, W / 4), a = Math.max(e, Math.min(W - e, from)), d = to - from;
        return new int[]{a, Math.max(e / 2, Math.min(W - e / 2, a + d))};
    }

    /** 1.43 줄의 마지막 칸이 화면(창) 끝에 잘려 있음 = 옆으로 더 있다. */
    private static boolean cut(List<Cell> c, List<Integer> row) {
        Cell z = c.get(row.get(row.size() - 1));
        int w = 0, r = 0;
        for (Cell x : c) {
            if (x.more && Math.abs(x.cy() - z.cy()) < 40) return true; // 1.45
            r = Math.max(r, x.r);
        }
        for (int i : row) w = Math.max(w, c.get(i).w());
        return z.r >= r - 3 || z.w() < w * 0.8;
    }

    /** 그 줄에 보이는 칸들 안에서만 need 칸쯤 민다. back = 앞쪽(오른쪽으로 밀기). */
    private static Move swipe(List<Cell> c, List<Integer> row, int cell, boolean back, int need, String why) {
        int l = Integer.MAX_VALUE, r = 0, n = 0, y = c.get(cell).cy();
        for (int i : row) if (Math.abs(c.get(i).cy() - y) < 40) {
            l = Math.min(l, c.get(i).cx());
            r = Math.max(r, c.get(i).cx());
            n++;
        }
        Move m = new Move(SWIPE, cell, why);
        if (r - l > 60 && n > 1) {
            int d = Math.min(r - l, Math.max(80, need * (r - l) / (n - 1))); // 손을 떼도 조금 더 미끄러지므로 필요한 칸만큼만
            m.from = back ? l : r;
            m.to = back ? l + d : r - d;
        }
        return m;
    }

    /** 1.32 고르는 창에서 아직 못 고른 것 — AI 에게 물을 때와 찰스님께 말할 때. */
    static String need(CoachBook.Req r, Mem m) {
        List<String> got = new ArrayList<>(), no = new ArrayList<>();
        if (!r.date.isEmpty()) {
            LocalDate d = LocalDate.parse(r.date);
            (m.date ? got : no).add("날짜 " + d.getMonthValue() + "월 " + d.getDayOfMonth() + "일");
        }
        if (r.people > 0) (m.people ? got : no).add("인원 " + r.people + "명");
        if (!r.time.isEmpty()) (m.time ? got : no).add("시간 " + CoachBook.clock(r.time));
        return (got.isEmpty() ? "" : String.join("·", got) + "은(는) 골랐고 ") + (no.isEmpty() ? m.title.isEmpty() ? "다음 단추를 못 찾은 상태" : "'" + m.title + "' 에서 고르실 차례" : String.join("·", no) + "을(를) 아직 못 고른 상태");
    }

    /** 달력만 있고 시간이 아직 없는 창이, 날짜를 먼저 고르라는 곳(네이버)이거나 까닭이 적힌 곳인지. */
    private static boolean asks(List<Cell> c) {
        for (Cell x : c) if (x.s().contains("선택해") || GO.matcher(x.s()).matches() || x.s().length() <= 60 && NO_TIME.matcher(x.s()).find()) return true;
        return false;
    }

    /** 고른 날이 글로 적혀 있는지 (네이버 '12. 24. (목) · 시간을 선택해 주세요'). */
    private static boolean shown(List<Cell> c, LocalDate want) {
        for (Cell x : c) {
            Matcher w = WEEKDAY.matcher(x.s());
            if (!x.click && x.s().length() <= 40 && w.find() && Integer.parseInt(w.group(1)) == want.getMonthValue() && Integer.parseInt(w.group(2)) == want.getDayOfMonth()) return true;
        }
        return false;
    }

    private static final Pattern WEEKDAY = Pattern.compile("(?<!\\d)(\\d{1,2}) ?[월./] ?(\\d{1,2}) ?[일.]? ?\\(?[일월화수목금토](요일)?\\)?(?![가-힣])");

    /** 마지막 화면에 적힌 날짜('12.23(수)')가 모두 부탁한 날이 아니면 그 글, 아니면 "". */
    static String otherDay(CoachBook.Req r, List<Cell> c) {
        LocalDate d = LocalDate.parse(r.date);
        String bad = "";
        for (Cell x : c) {
            if (x.s().length() > 60) continue; // 약관·안내 글 속의 날짜는 세지 않는다
            Matcher w = WEEKDAY.matcher(x.s());
            while (w.find()) {
                if (Integer.parseInt(w.group(1)) == d.getMonthValue() && Integer.parseInt(w.group(2)) == d.getDayOfMonth()) return "";
                if (bad.isEmpty()) bad = w.group();
            }
        }
        return bad;
    }

    /** 1.32 '테이블 타입 선택' 창: 이미 골랐으면 다음, 고를 수 있는 것이 하나뿐이거나 찰스님이 말한 것이면 고른다. 여럿이면 정하지 않는다 (메뉴는 값이 걸려 있어 늘 찰스님이). */
    private static Move pick(CoachBook.Req r, List<Cell> c, Mem m, String key) {
        String t = pickTitle(c);
        if (!m.time || t.isEmpty() || !Pattern.compile("테이블|좌석|자리|룸").matcher(t).find() || t.contains("메뉴") || c.size() > 40 || lastPage(c)) return null;
        int go = -1, one = -1, said = -1, on = -1, n = 0;
        for (int i = 0; i < c.size(); i++) {
            Cell x = c.get(i);
            if (GO.matcher(x.s()).matches()) { // 고르기 전의 '다음'은 꺼져 있어 누를 수 없다고 나온다
                go = i;
                continue;
            }
            if (!x.click || x.s().isEmpty() || PICK.matcher(x.s()).find() || !live(c, i) || x.s().length() > 12 || undoes(x.s()) || SHUT.matcher(x.s()).matches()) continue;
            n++;
            one = i;
            if (x.on) on = i;
            if (r.said.contains(x.s()) && x.s().length() > 1 || r.said.matches(".*(?<![가-힣])" + Pattern.quote(x.s()) + "(으로|로|에서|자리| |$).*")) said = i;
        }
        if (go < 0) return null;
        if (said >= 0 && on != said && m.first("타입" + t)) return new Move(CHOOSE, said, "'" + t + "' → " + c.get(said).s());
        if (on < 0 && n == 1 && m.first("타입" + t)) return new Move(CHOOSE, one, "'" + t + "' → " + c.get(one).s() + " (고를 수 있는 것이 하나)");
        return c.get(go).click && live(c, go) && (on >= 0 || !m.first("타입" + t)) && m.first("타입다음" + t) ? new Move(PRESS, go, "'" + c.get(go).s() + "' (" + t + ")") : null;
    }

    private static final Pattern PICK = Pattern.compile("(테이블|좌석|자리|메뉴|코스|옵션|룸|방문 ?목적|이용 ?시간).{0,10}(선택|골라|고르)");

    /** 창에 보이는 고를 것들까지: '테이블 타입 선택: 홀·룸'. */
    static String pickAsk(List<Cell> c) {
        String t = pickTitle(c);
        if (t.isEmpty()) return "";
        List<String> l = new ArrayList<>();
        for (int i = 0; i < c.size(); i++) {
            Cell x = c.get(i);
            if (x.click && live(c, i) && !x.s().isEmpty() && x.s().length() <= 12 && !GO.matcher(x.s()).matches() && !PICK.matcher(x.s()).find() && !undoes(x.s()) && !l.contains(x.s()) && l.size() < 6) l.add(x.s());
        }
        return t + (l.isEmpty() ? "" : ": " + String.join("·", l));
    }

    /** 이어서 할 수 있는 화면인지: 1 = 고르는 창, 2 = 그 다음 (방문 확인·테이블 타입·예약자 화면), 0 = 아님. */
    static int stage(List<Cell> c) {
        if (formish(c)) return 1;
        for (Cell x : c) if (VISIT.matcher(x.s()).find()) return 2;
        return lastPage(c) || !pickTitle(c).isEmpty() ? 2 : 0;
    }

    /** 시간 다음에 뜨는 '테이블 타입 선택'·'메뉴 선택' 같은 창의 제목 — 찰스님이 고를 것이라 코치가 정하지 않는다. */
    static String pickTitle(List<Cell> c) {
        for (Cell x : c) if (x.s().length() <= 30 && PICK.matcher(x.s()).find()) return x.s();
        return "";
    }

    /** 고르는 창에서 PC 가 시켜도 하지 않을 누르기 (기록 00:12:50·00:13:03: '오늘'·'닫기'를 눌러 고른 것을 되돌림). */
    static boolean undoes(String label) {
        return (label == null ? "" : label.trim()).matches("오늘|닫기|취소|뒤로( ?가기)?|이전.*|(?i)previous.*|close|초기화|처음으로");
    }

    private static String left(Mem m, String time) {
        if (m.times.isEmpty()) return "";
        List<String> l = new ArrayList<>(m.times);
        final int t = min(time);
        l.sort((a, b) -> Math.abs(min(a) - t) - Math.abs(min(b) - t));
        l = new ArrayList<>(new TreeSet<>(l.subList(0, Math.min(5, l.size()))));
        StringBuilder b = new StringBuilder(", 가능한 시간 ");
        for (int i = 0; i < l.size(); i++) b.append(i == 0 ? "" : "·").append(CoachBook.clock(l.get(i)));
        return b.toString();
    }

    private static int min(String hm) {
        return Integer.parseInt(hm.substring(0, 2)) * 60 + Integer.parseInt(hm.substring(3));
    }

    /** 예약 단추: '예약하기'가 있으면 그중 맨 아래, 아니면 '예약'. 앱 맨 아래 메뉴의 '예약' 탭은 아님. */
    private static int reserve(List<Cell> c, int H) {
        int best = -1;
        for (int i = 0; i < c.size(); i++) {
            Cell x = c.get(i);
            if (!RES.matcher(x.s()).matches() || !x.enabled || navBar(c, i, H)) continue;
            if (!x.click && !x.s().contains("하기")) continue; // 편의시설 설명의 '예약' 글자는 단추가 아니다 (네이버 가게 화면)
            boolean full = x.s().contains("하기"), was = best >= 0 && c.get(best).s().contains("하기");
            if (best < 0 || full && !was || full == was && (full ? x.t > c.get(best).t : x.click && !c.get(best).click)) best = i;
        }
        return best;
    }

    // ---------- 1.47 네이버 가게의 '예약' 탭: 예약 상품 고르기 ----------

    /** 예약 상품 하나 (기록 2026-12-24 00:12:28: 방문예약 / 선결제 / 바로확정 / 네이버페이 / … / 160,000원 (2~4인 예약) / 12. 27. (일)이용불가 / 12. 28. (월) 예약가능). */
    static final class Good {
        String title = "", price = "";
        boolean prepaid;
        int lo, hi; // 받는 인원 (0 = 안 적힘)
        final List<String> yes = new ArrayList<>(), no = new ArrayList<>(); // 되는 날 · 안 되는 날 ('12. 28.')
        int open;   // 부탁한 날짜: 1 예약가능 · -1 이용불가 · 0 안 보임
        int name = -1, cost = -1, day = -1; // 누를 수 있는 칸: 상품 이름 · 값 · 그 날짜

        boolean fits(int people) {
            return people <= 0 || (lo <= 0 || people >= lo) && (hi <= 0 || people <= hi);
        }

        String label() {
            return CoachPolicy.cut(title.isEmpty() ? "예약 상품" : title, 40) + (price.isEmpty() || price.matches("0 ?원~?|무료") ? "" : " · " + price) + (hi > 0 ? " (" + (lo > 0 && lo != hi ? lo + "~" : "") + hi + "명)" : "");
        }
    }

    private static final Pattern GOOD_TOP = Pattern.compile("방문 ?예약"), GOOD_FIND = Pattern.compile("인원, ?날짜, ?시간으로 ?검색"),
            GOOD_DAY = Pattern.compile("^(\\d{1,2}\\. ?\\d{1,2}\\.?) ?(\\([월화수목금토일]\\))? ?(예약 ?가능|이용 ?불가|예약 ?불가|예약 ?마감|마감|매진|휴무)$"),
            GOOD_COST = Pattern.compile("^([\\d,]+ ?원~?|무료)( ?\\(.*)?$"), GOOD_MEN = Pattern.compile("(?:(\\d{1,2}) ?[~∼-] ?)?(\\d{1,2}) ?(?:인|명)( ?예약)?\\)?$"),
            GOOD_TAG = Pattern.compile("^(방문 ?예약|선결제|예약금.{0,12}|바로 ?확정|네이버 ?페이.{0,8}|N ?페이.{0,8}|쿠폰.{0,10}|이벤트|할인.{0,8}|신규|인기|추천|NEW|BEST|\\d+%|\\d(\\.\\d+)? ?리뷰.*|별점.*|리뷰 ?[\\d,]+.*|더보기|상세.{0,6}|이전|다음)$", Pattern.CASE_INSENSITIVE);

    /** 가게 화면의 '예약' 탭(예약 상품 목록)인지. 날짜·인원·시간을 고르는 창이 떠 있으면 아니다. */
    static boolean goodsPage(List<Cell> c) {
        boolean find = false, top = false, day = false, cost = false;
        for (Cell x : c) {
            String s = x.s();
            find |= GOOD_FIND.matcher(s).find();
            top |= GOOD_TOP.matcher(s).matches();
            day |= GOOD_DAY.matcher(s).matches();
            cost |= GOOD_COST.matcher(s).matches() && s.contains("예약)");
        }
        return (find && (top || day || cost) || top && (day || cost)) && !formish(c);
    }

    /** 화면에 보이는 예약 상품들 (위에서 아래로). */
    static List<Good> goodsIn(List<Cell> c, LocalDate want, LocalDate today) {
        List<Cell> tops = new ArrayList<>();
        for (Cell x : c) if (GOOD_TOP.matcher(x.s()).matches()) {
            boolean twin = false; // 같은 글이 겹쳐 두 번 읽힌 것
            for (Cell y : tops) twin |= Math.abs(y.cy() - x.cy()) < Math.max(20, x.h());
            if (!twin) tops.add(x);
        }
        tops.sort((a, b) -> a.t - b.t);
        List<Good> out = new ArrayList<>();
        int end = -1; // 앞 상품의 마지막 칸 아래
        for (int k = 0; k < tops.size(); k++) {
            int from = tops.get(k).t - 6, to = k + 1 < tops.size() ? tops.get(k + 1).t - 6 : Integer.MAX_VALUE;
            Good g = new Good();
            int costTop = to, last = tops.get(k).b;
            for (int i = 0; i < c.size(); i++) {
                Cell x = c.get(i);
                String s = x.s();
                if (x.t < from || x.t >= to) continue;
                Matcher d = GOOD_DAY.matcher(s);
                if (d.matches()) {
                    boolean yes = d.group(3).contains("가능");
                    String w = d.group(1).trim();
                    if (!(yes ? g.yes : g.no).contains(w)) (yes ? g.yes : g.no).add(w);
                    if (want != null && sameDate(s, want, today)) {
                        g.open = yes ? 1 : -1;
                        if (yes) g.day = i;
                    }
                    last = Math.max(last, x.b);
                } else if (GOOD_COST.matcher(s).matches() && g.cost < 0) {
                    g.cost = i;
                    costTop = x.t;
                    g.price = s.replaceAll(" ?\\(.*", "");
                    Matcher p = GOOD_MEN.matcher(s);
                    if (p.find()) {
                        g.hi = Integer.parseInt(p.group(2));
                        g.lo = p.group(1) == null ? 0 : Integer.parseInt(p.group(1));
                    }
                    last = Math.max(last, x.b);
                } else if (s.matches("선 ?결제|예약금.{0,12}")) g.prepaid = true;
            }
            for (int i = 0; i < c.size(); i++) { // 이름: 표시들과 값 사이의 가장 긴 글
                Cell x = c.get(i);
                if (x.t < from || x.t >= costTop || !named(x)) continue;
                if (g.name < 0 || x.s().length() > c.get(g.name).s().length()) g.name = i;
            }
            if (g.name < 0) for (int i = 0; i < c.size(); i++) { // 이름이 표시들 위에 있는 모양
                Cell x = c.get(i);
                if (x.b <= tops.get(k).t + 6 && x.t >= end && tops.get(k).t - x.b < 160 && named(x) && (g.name < 0 || x.t > c.get(g.name).t)) g.name = i;
            }
            if (g.name >= 0) g.title = c.get(g.name).s();
            end = last;
            out.add(g);
        }
        return out;
    }

    private static boolean named(Cell x) {
        String s = x.s();
        return s.length() >= 3 && !x.edit && !GOOD_TAG.matcher(s).matches() && !GOOD_DAY.matcher(s).matches() && !GOOD_COST.matcher(s).matches() && !GOOD_FIND.matcher(s).find()
                && !TAB_WORD.matcher(s).matches() && !MAP_WORD.matcher(s).matches() && !(s.contains("방문예약") && s.contains("원"));
    }

    private static final Pattern GOOD_ODD = Pattern.compile("룸|대관|단체|행사|돌잔치|케이크|주차|포장|픽업|키즈|파티|코스|세트|특선|상차림|스페셜|크리스마스|이벤트"), LUNCH = Pattern.compile("런치|점심|lunch", Pattern.CASE_INSENSITIVE), DINNER = Pattern.compile("디너|저녁|dinner", Pattern.CASE_INSENSITIVE);

    /** 돈을 먼저 내지 않는 상품이 여럿일 때: 시간대가 안 맞는 것을 빼고, 보통 자리 예약 하나만 남으면 그것. 아니면 그대로(여쭙는다). */
    static List<Good> narrow(List<Good> l, String time) {
        List<Good> a = new ArrayList<>(l);
        if (!time.isEmpty()) {
            final boolean noon = min(time) < 16 * 60;
            a.removeIf(g -> noon ? DINNER.matcher(g.title).find() && !LUNCH.matcher(g.title).find() : LUNCH.matcher(g.title).find() && !DINNER.matcher(g.title).find());
        }
        if (a.isEmpty()) a = new ArrayList<>(l);
        if (a.size() < 2) return a;
        List<Good> plain = new ArrayList<>();
        for (Good g : a) if (!GOOD_ODD.matcher(g.title).find()) plain.add(g);
        return plain.size() == 1 ? plain : a;
    }

    private static Move goods(CoachBook.Req r, List<Cell> c, int H, Mem m, String key, LocalDate today) {
        if (!m.shop && !m.reserve && m.presses == 0) return null; // 이 가게로 들어온 것인지 모름
        List<Good> l = goodsIn(c, r.date.isEmpty() ? null : LocalDate.parse(r.date), today);
        m.shop = m.reserve = true;
        for (Good g : l) {
            String id = flat(g.title + g.price);
            Good was = m.goods.get(id);
            if (was == null || g.open != 0 || was.hi == 0) m.goods.put(id, g);
        }
        if (m.goodTaps > 0 && key.equals(m.goodKey) && m.goodWaits < 2) { // 누른 상품이 열리는 중
            m.goodWaits++;
            Move w = new Move(WAIT, -1, "누른 예약 상품이 열리기를 기다림");
            w.max = 900;
            return w;
        }
        boolean chosen = !r.good.isEmpty() && r.goodAt.equals(r.place);
        List<Good> free = new ArrayList<>();
        for (Good g : l) if (chosen ? flat(g.title).equals(flat(r.good)) : !g.prepaid && g.open >= 0 && g.fits(r.people)) free.add(g);
        if (!chosen) free = narrow(free, r.time);
        if (free.size() > 1) {
            CoachBook.offerGoods(r, free, false);
            if (r.goods.size() > 1) return new Move(GOODS, -1, "돈을 먼저 내지 않는 예약 상품이 " + r.goods.size() + "개");
            r.goods.clear(); // 이름이 안 읽히거나 똑같아 여쭐 수 없음 → 맨 위의 것 (마지막에 확인 카드가 뜬다)
            free = free.subList(0, 1);
        }
        if (free.size() == 1) {
            Good g = free.get(0);
            int[] at = {g.name, g.cost, g.day};
            for (int k = m.goodTaps; k < 3; k++) { // 이름 → 값 → 그 날짜 (눌러도 그대로면 다른 자리)
                int i = at[k];
                if (i < 0) continue;
                if (c.get(i).cy() > H * 0.93) break;
                m.goodTaps = k + 1;
                m.goodKey = key;
                m.goodWaits = 0;
                return new Move(TAP, i, "예약 상품 '" + CoachPolicy.cut(g.title.isEmpty() ? g.price : g.title, 30) + "'" + (g.prepaid ? " (선결제 — 말씀하신 것)" : ""));
            }
            if (m.goodTaps >= 3) return new Move(END, -1, "예약 상품 '" + CoachPolicy.cut(g.title, 24) + "'을(를) 눌러도 열리지 않음");
        }
        if (m.goodDowns < 4 && !key.equals(m.goodLast)) { // 아래에 더 있을 수 있다 (안 움직이면 끝까지 본 것)
            m.goodDowns++;
            m.goodLast = key;
            return new Move(DOWN, -1, "다른 예약 상품이 있는지 내려 보기");
        }
        if (m.goods.isEmpty()) return null;
        if (chosen) return new Move(END, -1, "고르신 예약 상품 '" + CoachPolicy.cut(r.good, 24) + "'이(가) 안 보임");
        List<Good> pay = new ArrayList<>();
        Set<String> men = new java.util.LinkedHashSet<>(), days = new java.util.LinkedHashSet<>();
        boolean shut = false;
        for (Good g : m.goods.values()) {
            if (!g.fits(r.people)) {
                men.add((g.lo > 0 ? g.lo + "~" : "") + g.hi + "명");
                continue;
            }
            if (g.open < 0) {
                shut = true;
                days.addAll(g.yes);
            } else if (g.prepaid) pay.add(g);
            else return PC; // 될 것 같은 상품을 지나쳤다 → 화면을 보고 판단
        }
        if (!pay.isEmpty()) {
            CoachBook.offerGoods(r, pay, true);
            return new Move(END, -1, "돈을 먼저 내는(선결제) 상품만 있음 — " + pay.get(0).label());
        }
        LocalDate w = r.date.isEmpty() ? null : LocalDate.parse(r.date);
        r.days.clear();
        for (String d : days) if (r.days.size() < 4) r.days.add(CoachBook.day(d));
        if (shut) return new Move(END, -1, (w == null ? "그 날" : w.getMonthValue() + "월 " + w.getDayOfMonth() + "일") + "은 예약을 안 받음" + (r.days.isEmpty() ? "" : ", 되는 날 " + String.join("·", r.days)));
        return new Move(END, -1, r.people + "명을 받는 예약 상품이 없음 (" + String.join(", ", men) + "만)");
    }

    /** 1.47 결제 화면인지: 누를 수 있는 '…원 결제하기' 같은 단추가 있고 날짜·인원을 고르는 창이 아니다. */
    static boolean payPage(List<Cell> c) {
        if (formish(c) || goodsPage(c)) return false;
        for (Cell x : c) if (x.click && x.enabled && x.s().length() <= 30 && x.s().matches("(총 ?)?([\\d,]+ ?원 ?)?(동의(하고)? ?)?결제(하기|하고 예약(하기|신청)?|진행(하기)?)")) return true;
        return false;
    }

    /** 1.47 감싼 칸이 '안 보임'이라 통째로 빠진 글까지 읽었을 때(b)가 보통 읽기(a)보다 훨씬 많은지. */
    static boolean fuller(int a, int b) {
        return a < 18 && b >= a + 6 && b >= a * 3 / 2;
    }

    static int texts(List<Cell> c) {
        int n = 0;
        for (Cell x : c) if (!x.s().isEmpty()) n++;
        return n;
    }

    private static final Pattern ASKED = Pattern.compile("예약 ?(이 ?)?(마감|안내|불가|오픈|전용|중지|문의|접수)|(당일|사전) ?예약");

    private static Move shop(CoachBook.Req r, List<Cell> c, int H, Mem m, String key) {
        int best = reserve(c, H);
        if (m.preset && (r.date.isEmpty() || r.people <= 0 || chipOff(r, c, LocalDate.now()))) m.preset = false;
        if (best >= 0) {
            m.reserve = true;
            boolean shut = m.sheet && m.presses < 4; // 1.32 고르는 창이 닫혀 가게 화면으로 돌아옴 → 다시 연다
            if (!m.shop || !m.first("예약" + key) && !shut) return null;
            if (shut) {
                m.people = m.date = m.time = false;
                m.seen = "";
                m.tried.removeIf(x -> x.startsWith("인원줄") || x.startsWith("시간")); // 1.43 새로 연 창에서는 줄을 다시 넘겨 볼 수 있다
            }
            m.sheet = false;
            m.swipes = m.back = 0;
            m.presses++;
            Move v = new Move(PRESS, best, "'" + c.get(best).s() + "'" + (shut ? " (창이 닫혀 다시 엶)" : ""));
            v.held = shut && "catch".equals(r.kind) && c.get(best).s().replace(" ", "").matches("예약(하기)?") && !lastPage(c) && times(c, new ArrayList<>()).isEmpty(); // 1.43 아까 그 단추로 날짜 고르는 창을 또 여는 것뿐이다 (기록 21:09:45: 닫히는 중인 창의 글을 보고 확인 카드를 띄움)
            return v;
        }
        if (!m.shop || r.now.isEmpty()) return null;
        boolean any = false;
        for (int i = 0; i < c.size(); i++) {
            String s = c.get(i).s();
            if (c.get(i).click && s.matches("전화 ?(로 ?)?예약(하기)?|전화로 ?예약하기")) return new Move(END, i, "온라인 예약은 안 받고 전화 예약만" + (m.tel.isEmpty() ? "" : " " + m.tel)); // 캐치테이블에 이름만 있는 가게
            any |= s.length() <= 30 && ASKED.matcher(s).find() && !navBar(c, i, H);
            any |= c.get(i).click && s.length() <= 20 && s.contains("예약") && !navBar(c, i, H) && !s.matches("예약 ?\\d*|.*(찜|최대 ?\\d+ ?명).*"); // 이름을 모르는 예약 단추가 있으면 '없다'고 하지 않는다
        }
        if (any) return null; // '예약 마감'·'예약 안내' 같은 글은 PC 가 읽는다
        if (m.looks++ < 2) return new Move(DOWN, -1, "예약 단추 찾아 내려 보기");
        if (!m.tabbed && !r.more.isEmpty() && flat(r.more.get(0)).equals(flat(CoachBook.brand(r)))) // 1.34 가게 화면의 탭을 한 번도 못 봤으면 '예약 없음'이라고 하지 않고 한 번 더
            return new Move(REQUERY, -1, "가게 화면인지 확실하지 않음 → '" + r.more.get(0) + "'(으)로 바로 검색");
        return new Move(END, -1, "가게 화면에 온라인 예약 단추가 없음, 전화 예약" + (m.tel.isEmpty() ? "" : " " + m.tel));
    }
}
