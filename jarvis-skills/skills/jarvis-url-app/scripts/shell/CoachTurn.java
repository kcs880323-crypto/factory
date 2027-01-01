package app.jarvis.urlapp;

import java.util.regex.Pattern;

/**
 * 1.40 말이 정말 끝났는지 (찰스님 "말하고있으면 중간에 말을 끊어버려").
 * 폰의 음성 인식은 잠깐만 조용해도 끝으로 보고 결과를 준다 — 기록 19:31: '내일 1시에' / '내일 1시에네 명' 에서 끊겨 그대로 시켜졌다.
 * 그래서 인식기가 끝났다고 해도 바로 시키지 않고, 들은 말의 끝을 보고 얼마나 더 기다릴지 여기서 정한다:
 *  - '…해 줘'처럼 다 한 말: 짧게 (전보다 느려지지 않게)
 *  - 이름·낱말로 끝남: 조금 더
 *  - '…에'·'…하고'·'1시'·'네 명'처럼 뒤가 남은 말: 길게
 * 그동안 다시 듣고, 들은 조각은 CallAudio.ListenMerge(통화 모드에서 쓰던 것)로 이어 붙인다. 안드로이드 없이 시험한다.
 */
final class CoachTurn {
    static final int NORMAL = 0, SLOW = 1, FAST = 2; // 설정 '말 끝 기다리기': 보통·길게·짧게
    static final int[][] WAIT = {{900, 1800, 3000}, {1500, 3000, 4500}, {600, 1100, 2000}}; // [다 한 말, 낱말로 끝, 뒤가 남음]
    static final long NOISE_MS = 2500;   // 둘레가 시끄러워도 글이 안 바뀐 지 이만큼이면 말로 치지 않는다
    static final long MAX_MS = 60_000;   // 한 번에 듣는 길이
    static final long EMPTY_MS = 12_000, EMPTY_FOLLOW_MS = 7_000; // 아무 말이 없을 때 그만 듣기까지

    private static final Pattern OPEN = Pattern.compile("(에|에서|에게|한테|께|으로|로|을|를|은|는|이랑|랑|하고|고|서|면|는데|은데|인데|의|와|과|부터|까지|보다|처럼|그리고|그럼|그러면|그다음에?|그래서|근데|음|어|저기|그)$");
    private static final Pattern VALUE = Pattern.compile("(\\d|시|분|반|명|인|월|일|요일|오늘|내일|모레|글피|오전|오후|점심|저녁|아침|낮|밤|이번주|다음주)$");
    private static final Pattern DONE = Pattern.compile("(줘|줘요|주세요|주십시오|줄래|줄래요|주라|달라고|해라|하자|할래|해요|할까|할까요|봐|봐요|열어|켜|꺼|틀어|닫아|눌러|지워|찾아|보내|알려|읽어|골라|옮겨|잡아|멈춰|해|부탁|부탁해요?"
            + "|뭐야|뭐지|뭐예요|어때|어때요|있어|있어요|없어|없어요|있나|돼|돼요|되나|되니|됐어|됐어요|했어|했어요|한가|인가|나요|가요|[할볼갈될을일줄먹올]까요?|[했됐었겠]니|냐|세요|할게요?|갈게요?|어요|아요|습니다|입니다|삭제|취소|그만|고마워|이대로|그대로)$");
    private static final Pattern WHOLE = Pattern.compile("응+|웅|어+|네+|넵|예|아니|아니야|아니요|그래|좋아|맞아|됐어|오케이|ok|okay|(\\d{1,2}|[일이삼사오]|첫|두|세|네)번(째)?(으로|거|걸로)?|다시|계속|이어서");

    private CoachTurn() {
    }

    private static String core(String t) {
        return t == null ? "" : t.replaceAll("[\\s.,!?~…]+", " ").trim();
    }

    /** 말의 끝: 0 다 한 말, 1 모르겠음(낱말로 끝), 2 뒤가 남음. follow = 코치가 물은 뒤의 대답일 수 있음 ('네 명'·'1시'만으로 답이 된다). */
    static int ending(String text, boolean follow) {
        String s = core(text);
        if (s.isEmpty()) return 1;
        String joined = s.replace(" ", "");
        if (WHOLE.matcher(joined).matches()) return 0;
        String last = s.substring(s.lastIndexOf(' ') + 1);
        if (joined.endsWith("다음에") || joined.endsWith("가지고")) return 2;
        if (DONE.matcher(last).find()) return 0;
        boolean few = follow && s.split(" ").length <= 2;
        if (VALUE.matcher(last).find() || last.endsWith("로")) return few || name(last) ? 1 : 2;
        return last.length() <= 1 || OPEN.matcher(last).find() && !name(last) ? 2 : 1;
    }

    /** 조사처럼 끝나지만 이름인 낱말 ('을지로'·'종로'·'최고'). */
    private static boolean name(String w) {
        return w.matches("종로|을지로|충무로|대학로|구로|테헤란로|퇴계로|최고|광고|창고|중고|냉장고|바로|서로|문서|순서|비서|회의|강의|결과|사과|치과|마을|가을|.*(냉|라|쫄|당|비빔|짜장)면");
    }

    /** 이 말 뒤로 얼마나 조용하면 끝으로 볼지 (ms). */
    static int need(String text, boolean follow, int pace) {
        return WAIT[pace < 0 || pace >= WAIT.length ? NORMAL : pace][ending(text, follow)];
    }

    /** 한 번 듣기 (메인 스레드에서만). 인식기가 몇 번을 끝내고 다시 시작해도 말 하나로 모은다. */
    static final class Ear {
        private final CallAudio.ListenMerge heard = new CallAudio.ListenMerge();
        private final boolean follow;
        private final int pace;
        private final long from;
        private String said = "", shown = "";
        private long changed, loud, levelAt;
        private float floor = Float.NaN;
        private int pieces;

        Ear(boolean follow, int pace, long now) {
            this.follow = follow;
            this.pace = pace;
            from = now;
            heard.begin();
        }

        /** 소리 크기 (글이 늦게 와도 아직 말하는 중인 것을 안다). */
        void level(float db, long now) {
            heard.level(db, now);
            if (Float.isNaN(db) || Float.isInfinite(db)) return;
            if (Float.isNaN(floor) || db < floor) floor = db;
            else if (levelAt > 0 && now > levelAt) floor += Math.min(db - floor, (now - levelAt) / 1000f * CallAudio.RmsPause.RISE_DB_PER_S);
            levelAt = now;
            if (db >= floor + CallAudio.RmsPause.SPEECH_DB) loud = now;
        }

        private String show(String t, long now) {
            if (t.isEmpty()) return shown;
            if (!CallAudio.normText(t).equals(CallAudio.normText(shown))) changed = now;
            shown = t;
            return shown;
        }

        /** 듣는 중의 글 → 지금까지의 말 전체. */
        String partial(String t, long now) {
            return show(CallAudio.joinText(said, heard.partial(t, now)), now);
        }

        /** 인식기가 끝남 (결과가 없으면 ""): 들은 것은 버리지 않는다. */
        String piece(String t, long now) {
            String x = heard.end(t);
            if (!x.isEmpty()) pieces++;
            said = CallAudio.joinText(said, x);
            if (said.isEmpty()) return shown;
            if (CallAudio.letters(said) > CallAudio.letters(shown) + 1) changed = Math.max(changed, now - 600); // 결과가 올 때는 이미 조용했다
            return shown = said;
        }

        String text() {
            return shown;
        }

        int pieces() {
            return pieces;
        }

        private long last() {
            return Math.max(changed, Math.min(loud, changed + NOISE_MS));
        }

        /** 끝으로 볼 때까지 남은 시간 (0 이면 끝). 아무 말도 없으면 -1. */
        long left(long now) {
            if (shown.isEmpty()) return -1;
            if (now - from >= MAX_MS) return 0;
            return Math.max(0, last() + need(shown, follow, pace) - now);
        }

        /** 뒤가 남은 말이라 더 기다리는 중인지 (막대에 '계속 말씀하세요'). */
        boolean hold(long now) {
            return !shown.isEmpty() && ending(shown, follow) == 2 && now - last() > 700;
        }

        /** 인식기가 끝났을 때 바로 시켜도 되는지 — 다 한 말이면 전처럼 바로. */
        boolean doneNow(long now) {
            return !shown.isEmpty() && (pace != SLOW && ending(shown, follow) == 0 || left(now) == 0);
        }

        /** 아무 말이 없어 그만 듣기. */
        boolean silent(long now) {
            return shown.isEmpty() && now - Math.max(from, Math.min(loud, from + 8_000)) > (follow ? EMPTY_FOLLOW_MS : EMPTY_MS);
        }
    }

    // ---------- 듣기 진행 (인식기를 언제 다시 켜고 언제 끝낼지) ----------

    static final int QUIET = 0, BUSY = 1, FATAL = 2; // 인식기 오류: 말 없음·못 알아들음 / 잠깐 바쁨 / 그 밖
    static final int BUSY_MAX = 3;
    static final long BUSY_MS = 300, RESTART_GAP_MS = 250, LAST_MS = 700; // 바쁠 때 다시 · 너무 빨리 되풀이하지 않게 · 마지막 결과를 기다리는 시간

    /** 인식기 (안드로이드 쪽은 CoachAskActivity). */
    interface Mic {
        /** 듣기 시작. fresh = 인식기를 새로 만들어서. */
        void start(boolean fresh);

        /** 그만 듣고 지금까지의 결과를 달라고 한다. */
        void finish();
    }

    interface Out {
        /** 들은 말. more = 뒤가 남은 말이라 더 기다리는 중. */
        void show(String text, boolean more);

        /** 말이 끝남. note = 기록에 남길 것. */
        void done(String text, String note);

        /** 아무 말도 못 들음 (code = 인식기 오류, 0 = 말 없음). */
        void fail(int code);
    }

    static final class Session {
        private final Ear ear;
        private final Mic mic;
        private final Out out;
        private final boolean follow;
        private final int pace;
        private boolean open, finishing, over, more;
        private long finishAt, startAt, retryAt;
        private int busy;

        Session(boolean follow, int pace, Mic mic, Out out, long now) {
            this.follow = follow;
            this.pace = pace;
            this.mic = mic;
            this.out = out;
            ear = new Ear(follow, pace, now);
        }

        void begin(long now) {
            start(true, now);
        }

        private void start(boolean fresh, long now) {
            retryAt = 0;
            startAt = now;
            open = true;
            mic.start(fresh);
        }

        private void again(long now) {
            if (now - startAt < RESTART_GAP_MS) retryAt = now + RESTART_GAP_MS;
            else start(false, now);
        }

        void level(float db, long now) {
            if (!over) ear.level(db, now);
        }

        void partial(String t, long now) {
            if (over || t == null || t.trim().isEmpty()) return;
            busy = 0;
            more = false;
            out.show(ear.partial(t, now), false);
        }

        void result(String t, long now) {
            if (over) return;
            open = false;
            ear.piece(t, now);
            busy = 0;
            if (ear.text().isEmpty()) {
                fail(0);
                return;
            }
            if (finishing || ear.doneNow(now)) {
                done(now);
                return;
            }
            out.show(ear.text(), more = ear.hold(now));
            again(now);
        }

        void error(int kind, int code, long now) {
            if (over) return;
            open = false;
            ear.piece("", now);
            boolean none = ear.text().isEmpty();
            if (kind == BUSY && !finishing && busy < BUSY_MAX) {
                busy++;
                retryAt = now + BUSY_MS;
                fresh = true;
                return;
            }
            if (none) fail(code);
            else if (finishing || ear.left(now) == 0) done(now);
            else if (kind == QUIET) again(now); // 숨 쉬는 틈일 뿐 → 다시 듣는다. 그 밖의 오류면 다시 켜지 않고 들은 말만 시킨다
        }

        private boolean fresh;

        /** 0.1초마다. */
        void tick(long now) {
            if (over) return;
            if (finishing) {
                if (now - finishAt >= LAST_MS) done(now);
                return;
            }
            long left = ear.left(now);
            if (left == 0) {
                stop(now);
                return;
            }
            if (left < 0 && ear.silent(now)) {
                fail(0);
                return;
            }
            if (retryAt > 0 && now >= retryAt) {
                boolean f = fresh;
                fresh = false;
                start(f, now);
            }
            boolean h = ear.hold(now);
            if (h != more) out.show(ear.text(), more = h);
        }

        /** 말이 끝났거나 ▶ 를 누르심: 마지막 결과를 잠깐 기다렸다가 끝. */
        void stop(long now) {
            if (over || finishing || ear.text().isEmpty()) return;
            finishing = true;
            finishAt = now;
            if (open) mic.finish();
            else done(now);
        }

        String text() {
            return ear.text();
        }

        /** 창이 닫힘: 이 뒤의 알림은 버린다. */
        void close() {
            over = true;
        }

        private void done(long now) {
            over = true;
            String t = ear.text();
            out.done(t, ear.pieces() > 1 || ending(t, follow) == 2 ? "말 조각 " + Math.max(1, ear.pieces()) + "개를 이어 들음 · 끝 기다림 " + need(t, follow, pace) / 100 / 10f + "초" : "");
        }

        private void fail(int code) {
            over = true;
            out.fail(code);
        }
    }
}
