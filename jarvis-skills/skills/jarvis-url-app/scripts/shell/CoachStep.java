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

    static final String CLOSE = "close", TAP = "tap", PRESS = "press", CHOOSE = "choose", SWIPE = "swipe", DOWN = "down", WAIT = "wait", END = "end";

    /** 다음에 할 일. CHOOSE = 인원·날짜·시간 고르기(한 번만), TAP = 들어가기, PRESS = 예약·다음 단추(확인 카드를 거칠 수 있음), SWIPE = cell 줄을 왼쪽으로 밀기. */
    static final class Move {
        final String kind, why;
        final int cell;
        boolean ask; // 1.32 약관 동의처럼 꼭 확인 카드를 거칠 누르기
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
        int opening, presses, back; // 1.32 예약 단추를 누른 뒤 창이 뜨는 중 · 예약 단추를 누른 횟수 · 인원 줄을 왼쪽으로 되돌린 횟수
        boolean sheet; // 1.32 고르는 창을 봤는지 (닫혔으면 다시 연다)
        int after, grey, settle, coming, finds, notice, day; // 1.32 시간을 고른 뒤 다음 창 기다리기 · 시간 단추가 꺼져 있는 동안 · 창이 덜 뜬 동안 · 가게 화면이 뜨는 동안 · 마지막 단추 찾아 내리기 · 시간 대신 뜬 안내 글 · 날짜를 다시 고른 횟수
        String tel = "", from = "", label = "", seen = "", old = "", title = ""; // 전화 · 1.32 예약 단추를 누른 화면과 그 단추
        boolean blind; // 1.32 골라진 날이 표시되지 않는 달력인지
        int hits; // 1.34 가게 줄을 누른 횟수
        String tapped = ""; // 1.34 가게 줄을 누를 때의 화면
        boolean tabbed; // 1.34 가게 화면의 탭을 봤는지
        int fresh, first3; // 1.32 그때 시간표가 바뀌기를 기다린 횟수 · 처음 시간표가 뜨기를 기다린 횟수
        boolean repress; // 1.32 그 단추를 한 번 다시 눌렀는지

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
            Cell a = c.get(i), u = c.get(i + 1);
            if (a.edit || u.edit || !a.desc.isEmpty() || !u.desc.isEmpty() || !NUM_PART.matcher(a.s()).matches() || !UNIT_PART.matcher(u.s()).matches()) continue;
            if (Math.abs(a.cy() - u.cy()) > a.h() / 2 || u.l - a.r < -4 || u.l - a.r > Math.max(6, a.h() / 3)) continue;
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
        Cell x = c.get(i);
        int low = 0, wide = 0;
        for (Cell y : c) {
            low = Math.max(low, y.b);
            wide = Math.max(wide, y.r);
        }
        for (int k = i + 1; k < c.size(); k++) {
            Cell y = c.get(k);
            if (!y.click || y.s().isEmpty() || y.cx() == x.cx() && y.cy() == x.cy()) continue;
            if (y.t > low * 0.85 && y.w() > wide * 0.3 && x.cy() >= y.t - 4 && x.cy() - y.cy() > y.h() / 3 && !y.s().contains(x.s())) return true; // 맨 아래 단추 줄의 바탕에 깔림
            if (x.cx() < y.l || x.cx() >= y.r || x.cy() < y.t || x.cy() >= y.b) continue;
            if (!x.s().isEmpty() && y.s().contains(x.s())) continue; // 줄 전체를 덮는 투명 단추 (같은 곳)
            int a = y.up;
            while (a > i) a = c.get(a).up;
            if (a != i) return true; // 제 안의 칸이 아니면 덮은 것
        }
        return false;
    }

    private static boolean formish(List<Cell> c) {
        return !times(c, null).isEmpty() || peopleChips(c).size() >= 2 || days(c).size() >= 14;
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
        if (formish(c)) return null;
        for (int i = layer(c, W, H); i < c.size(); i++) if (GATE.matcher(c.get(i).s()).find() && c.get(i).s().length() < 40 && !chip(c, i) && !(FREE.matcher(c.get(i).s()).matches() && !lastPage(c))) return null;
        boolean thin = sparse(c);
        for (int i = c.size() - 1; i >= 0; i--) {
            Cell x = c.get(i);
            boolean named = SHUT.matcher(x.s()).matches() || x.s().isEmpty() && x.click && SHUT_ID.matcher(x.id).find();
            if (!named || x.w() > W * 0.95 && x.h() > H * 0.3) continue;
            boolean bar = x.cy() < H * 0.12; // 맨 위 막대의 '닫기'는 인터넷 창 자체를 닫는다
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

    static String key(List<Cell> c) {
        StringBuilder b = new StringBuilder();
        for (Cell x : c) b.append(x.s()).append('\n');
        return Integer.toHexString(b.toString().hashCode());
    }

    /** 예약자·약관을 보는 마지막 화면인지 (가게 화면 맨 아래의 '이용약관'은 아님). */
    static boolean lastPage(List<Cell> c) {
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

    private static boolean sameDate(String s, LocalDate want, LocalDate today) {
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
    private static boolean titled(List<Cell> c, String name) {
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
        String want = flat(name);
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
            Set<String> info = new HashSet<>();
            for (Cell y : c) if (y != x && y.t >= x.t && y.t < x.t + H * 0.18 && y.l < x.r + H * 0.1 && y.r > x.l) {
                Matcher m = INFO.matcher(y.s());
                if (m.find()) info.add(m.group());
            }
            if (!x.kind.isEmpty()) info.add(x.kind); // 1.34 이름에 붙어 있던 업종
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
        List<String> out = new ArrayList<>();
        String base = base(name), b = flat(base), want = flat(name);
        if (b.length() < 3 || formish(c) || detail(c, H) && !card(c, base, H)) return out;
        Set<String> have = new HashSet<>();
        for (Cell x : c) {
            if (x.edit || x.cy() < H * 0.13) continue;
            String s = x.s().replaceAll("\\s*\\d\\.\\d.*$", "").trim();
            int half = s.length() / 2;
            if (s.length() > 5 && s.length() % 2 == 1 && s.charAt(half) == ' ' && s.substring(0, half).equals(s.substring(half + 1))) s = s.substring(0, half); // 핀은 이름이 두 번 적힌다
            String f = flat(s);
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
                Matcher m = Pattern.compile("(?:^|\\s)([가-힣]{2,6}(?:/[가-힣]{2,6}){0,2}) · [가-힣]").matcher(c.get(j).s());
                if (m.find()) return m.group(1);
            }
        }
        return "";
    }

    private static final Pattern SHOPLESS = Pattern.compile("검색|결과|예약|메뉴|리뷰|맛집|추천|후기|주문|대표|지도|블로그|사진");

    private static final Pattern HANGUL_NEXT = Pattern.compile("^(탕|집|찜|살|구이|전골|정식|본가|촌|네|옥|관)(?!점)");

    // ---------- 다음에 할 일 ----------

    // ---------- 1.30 검색·결과 목록 (찰스님 기록 23:18: 지도에서 결과가 뜨기 전 화면을 보고 9초 만에 끝냄) ----------

    static final String SHEET = "sheet", TYPE = "type", ENTER = "enter", REOPEN = "reopen", REQUERY = "requery";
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
        for (Cell x : c) if (FINAL_PAGE.matcher(x.s().replaceAll("이용 ?약관|개인 ?정보 ?처리 ?방침", "")).find()) return true;
        return false;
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
        if (FINAL_PAGE.matcher(digest(c)).find()) return null;
        boolean page = resultPage(c), sh = shows(c, q, H);
        if (none(c) && (sh || r.searched)) { // 1.31 정말 없음 → 말을 줄여 다시 찾기 (처음 한 번은 아직 뜨는 중일 수 있어 다시 본다)
            if (m.nones++ < 1) return new Move(WAIT, -1, "'맞는 매장이 없어요' — 한 번 더 확인");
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
        if (listed(c, H) && !CoachBook.brand(r).isEmpty() && m.downs++ < 3) return new Move(DOWN, -1, "결과 목록 내려 보기");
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
        return mv;
    }

    private static Move step(CoachBook.Req r, List<Cell> c, int W, int H, Mem m, LocalDate today) {
        StringBuilder sb = new StringBuilder();
        for (Cell x : c) sb.append(x.s()).append('\n');
        String all = sb.toString(), key = Integer.toHexString(all.hashCode());
        Move p = popupOnce(c, W, H, m, false);
        if (p != null) return p;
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
        Move k = pick(r, c, m, key);
        if (k != null) return k;
        if (m.time && m.sheet && m.after > 0 && pickTitle(c).isEmpty() && days(c).size() < 14 && peopleChips(c).size() < 4 && !lastPage(c)) { // 1.32 시간을 누르면 고르는 창이 닫히고 1~3초 뒤 '방문이 맞으신가요' 창이나 다음 화면이 뜬다
            boolean go = false;
            for (Cell x : c) go |= x.click && x.enabled && GO.matcher(x.s()).matches();
            if (!go || detail(c, H) || sparse(c)) {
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
            return new Move(WAIT, -1, "누른 가게가 열리기를 기다림");
        }
        List<Integer> cells = shopCells(c, name, H);
        for (int i : cells) {
            boolean here = r.searched || !CoachBook.needBranch(r) && flat(c.get(i).s()).equals(flat(name)); // 검색 전이면 지점까지 똑같은 이름만
            if (!CoachBook.fits(r, c.get(i).s())) continue; // 1.34 말하지 않은 지점은 누르지 않는다 (문정역을 부탁했는데 '송파가락점'을 눌렀다)
            if (here && m.first("가게" + key + i) && (m.coming = 3) > 0) {
                m.tapped = key;
                m.hits++;
                return new Move(TAP, i, "가게 '" + CoachPolicy.cut(c.get(i).s(), 30) + "'");
            }
        }
        if (m.hits > 0 && !m.shop && !cells.isEmpty() && !r.more.isEmpty() && flat(r.more.get(0)).equals(flat(name))) // 1.34 눌러도 안 열리면 그 이름으로 바로 검색
            return new Move(REQUERY, -1, "가게를 눌러도 안 열림 → '" + r.more.get(0) + "'(으)로 바로 검색");
        return null;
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
        int at = -1, ok = -1, no = -1;
        for (int i = 0; i < c.size(); i++) if (VISIT.matcher(c.get(i).s()).find()) {
            at = i;
            break;
        }
        if (at < 0 || r.date.isEmpty() || r.time.isEmpty() || r.people <= 0) return null;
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
        if (day.isEmpty() || time.isEmpty() || ppl.isEmpty() || ok < 0) return null;
        boolean pOk = Integer.parseInt(ppl) == r.people, tOk = time.equals(r.time);
        if (dayOk && pOk && tOk) return titled(own, CoachBook.brand(r)) && m.first("방문확인" + key) ? new Move(PRESS, ok, "'" + c.get(ok).s() + "' (날짜·시간·인원이 맞음)") : PC;
        String what = !pOk ? "인원이 " + r.people + "명이 아니라 " + ppl + "명" : !tOk ? "시간이 " + CoachBook.clock(r.time) + "가 아니라 " + CoachBook.clock(time) : "날짜가 '" + day + "'";
        if (no < 0 || m.redo++ >= 2) return new Move(END, at, "확인 창에 " + what + "으로 나와서 멈춤 (누르지 않음)");
        m.people = m.date = m.time = false;
        m.swipes = 0;
        m.tried.clear();
        return new Move(TAP, no, "확인 창에 " + what + "으로 나옴 → 취소하고 다시 고름");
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
        if (pc.size() < 2 && ts.isEmpty() && !cal) return null;
        m.reserve = m.sheet = true;
        m.opening = 0;
        if (!cal && ts.isEmpty() && pc.size() >= 2 && !m.date && m.settle++ < 2) return new Move(WAIT, -1, "예약 창이 다 뜨기를 기다림"); // 1.32 달력이 뜨기 전에 인원을 누르면 처음 값으로 되돌아간다
        if (cal && ts.isEmpty() && !m.date && m.first3 < 3 && !asks(c)) { // 1.32 캐치테이블은 처음 날짜의 시간표가 뜨기 전에 누른 것이 사라진다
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
                    return new Move(CHOOSE, i, "인원 " + r.people + "명");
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
        if (m.date && cal && !m.time && m.day < 3) { // 1.32 눌렀는데 다른 날이 골라져 있으면 다시 (창이 막 떴을 때 누르면 처음 값으로 돌아간다)
            int[] d = dateCell(c, want, today);
            boolean other = false;
            for (int i : days(c)) other |= c.get(i).on && !PEOPLE.matcher(c.get(i).s()).matches();
            if (d[0] >= 0 && c.get(d[0]).on) m.blind = false; // 고른 날이 표시됨
            if (d[0] >= 0 && !c.get(d[0]).on && other) {
                m.date = false;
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
            if (m.fresh++ < 2) return new Move(WAIT, -1, "고른 날의 시간표로 바뀌기를 기다림");
            int[] d = m.day++ < 1 ? dateCell(c, want, today) : new int[]{-1};
            if (d[0] >= 0) { // 날짜마다 시간표가 같을 수도 있어 한 번만 다시 누르고 넘어간다
                m.fresh = 0;
                return new Move(CHOOSE, d[0], "날짜 " + want.getMonthValue() + "월 " + want.getDayOfMonth() + "일 (시간표가 그대로라 다시)");
            }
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
                    return swipe(c, ts, ts.get(back ? 0 : ts.size() - 1), back, Math.max(1, ts.size() - 3), why);
                }
                return new Move(END, ts.get(0), CoachBook.clock(r.time) + " 자리가 화면에 없음" + left(m, r.time));
            }
        }
        if (!m.time && ts.isEmpty() && (m.date || m.people) && m.first("기다림" + key + m.date + m.people)) return new Move(WAIT, -1, "시간표가 뜨길 기다림");
        if (!m.time && ts.isEmpty() && cal && m.date && m.people) { // 1.32 시간표 대신 까닭이 적혀 있으면 그대로 말한다 ('1인 예약은 전화로 확인해주세요')
            for (int i = 0; i < c.size(); i++) {
                String s = c.get(i).s();
                if (!NO_TIME.matcher(s).find() || s.length() > 60 || s.contains("당일") && !want.equals(today)) continue; // 앞 날짜의 안내가 아직 남은 것
                return m.notice++ < 1 ? new Move(WAIT, -1, "안내 글이 그대로인지 한 번 더 봄") : new Move(END, i, "'" + s + "' 라고 나옴");
            }
            if (m.notice++ < 3) return new Move(WAIT, -1, "시간표가 뜨길 기다림");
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
        return live(c, go) && m.first("마지막" + key) ? new Move(PRESS, go, "'" + c.get(go).s() + "' (마지막 단추)") : null;
    }

    private static final Pattern NO_TIME = Pattern.compile("예약.{0,8}전화로|전화로 ?(만 ?)?(확인|문의|예약)해|(가능한|예약 ?가능) ?(시간|자리|좌석)(이|가)? ?없|예약(이|은|을)? ?(모두 ?)?(마감되|마감됐|불가능|불가합|받지 ?않)|만석(입니다|이에요)|(이 ?날|선택한 ?날|해당 ?(날짜|일)).{0,8}휴무|빈자리 ?알림 ?(신청|받기)");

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

    private static final Pattern ASKED = Pattern.compile("예약 ?(이 ?)?(마감|안내|불가|오픈|전용|중지|문의|접수)|(당일|사전) ?예약");

    private static Move shop(CoachBook.Req r, List<Cell> c, int H, Mem m, String key) {
        int best = reserve(c, H);
        if (best >= 0) {
            m.reserve = true;
            boolean shut = m.sheet && m.presses < 4; // 1.32 고르는 창이 닫혀 가게 화면으로 돌아옴 → 다시 연다
            if (!m.shop || !m.first("예약" + key) && !shut) return null;
            if (shut) m.people = m.date = m.time = false;
            m.sheet = false;
            m.swipes = m.back = 0;
            m.presses++;
            return new Move(PRESS, best, "'" + c.get(best).s() + "'" + (shut ? " (창이 닫혀 다시 엶)" : ""));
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
