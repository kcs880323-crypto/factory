package app.jarvis.urlapp;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.accessibilityservice.GestureDescription.StrokeDescription;
import android.annotation.TargetApi;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * 1.68 부드러운 자동 스크롤 (찰스님 "웹툰을 핸드폰 코치에 해달라는건데", 연락 창구 33f4).
 * 손가락으로 천천히 밀듯 이어서 내린다. 아무것도 누르지 않는다. 진짜 손가락이 닿으면 바로 멈춘다.
 * 한 획 = 빠르게 조금(끌기로 알아보게) → 정해진 빠르기로 쭉 → 잠깐 멈춤(관성으로 넘어가지 않게) → 뗌. 화면(메인) 스레드에서 부른다.
 */
@TargetApi(26)
final class CoachScroll {
    // ---------- 판단 (폰 없이 시험) ----------

    static final int[] DP_PER_SEC = {60, 90, 120, 160, 200, 250, 310, 380, 470, 580};
    static final int FIRST = 5, GRAB_MS = 60, STOP_MS = 120, MAX_DRAG_MS = 20_000;
    static final int START = 1, FASTER = 2, SLOWER = 3, PAUSE = 4, RESUME = 5, OFF = 6;

    static int clamp(int v) {
        return Math.max(1, Math.min(DP_PER_SEC.length, v));
    }

    /** times 배에 가장 가까운 단계. 말씀과 반대로 가거나 그대로 있지 않게 한다. */
    static int levelFor(int now, double times) {
        now = clamp(now);
        double want = DP_PER_SEC[now - 1] * times;
        int best = 1;
        for (int i = 2; i <= DP_PER_SEC.length; i++) if (Math.abs(DP_PER_SEC[i - 1] - want) < Math.abs(DP_PER_SEC[best - 1] - want)) best = i;
        if (times > 1.05 && best <= now) best = now + 1;
        if (times < 0.95 && best >= now) best = now - 1;
        return clamp(best);
    }

    /** 제 창을 지나지 않는 세로줄. 없으면 -1. */
    static float column(int width, float top, float bottom, List<Rect> mine) {
        for (float f : new float[]{0.5f, 0.68f, 0.32f, 0.82f, 0.18f}) {
            float x = width * f;
            boolean free = true;
            for (Rect r : mine) if (r != null && x >= r.left - 8 && x <= r.right + 8 && r.bottom >= top && r.top <= bottom) free = false;
            if (free) return x;
        }
        return -1;
    }

    /** 그 말뿐일 때만: START 자동 스크롤 켜기, 켜져 있을 때 듣는 FASTER·SLOWER·PAUSE·RESUME·OFF, 다른 말 = 0. */
    static int said(String text) {
        String t = text == null ? "" : text.replaceAll("[\\s.!?,~]+", "").replaceAll("^(자비스야?|코치야?)", "");
        String end = "(줘|줘요|주세요|봐|줄래|주라)?$", it = "^(이거|이화면|화면|스크롤|자동스크롤)?(을|를|은|좀)?(조금|좀)?(만)?(더)?(조금|좀)?(만)?";
        if (t.matches("^(이거|이화면|화면)?(을|를|좀)?(천천히|느리게|빠르게|빨리)?자동(으로)?스크롤(을|로|좀)?(천천히|느리게|빠르게|빨리)?(켜|해|시작|시작해|내려|부탁해)?" + end)) return START;
        if (t.matches(it + "(빨리|빠르게|빨르게|빠르게해|빨리해|빨리내려|빠르게내려|빨리가|속도올려|속도높여)" + end)) return FASTER;
        if (t.matches(it + "(천천히|느리게|천천히해|느리게해|천천히내려|느리게내려|천천히가|속도낮춰|속도줄여)" + end)) return SLOWER;
        if (t.matches("^(잠깐|잠시)?(만)?(자동스크롤|스크롤)?(을|좀)?(잠깐|잠시)?(만)?(멈춰|멈춤|정지|스톱|일시정지|일시정지해)" + end) || t.matches("^(잠깐|잠시)(만)?(요)?$")) return PAUSE;
        if (t.matches("^(다시|이어서)?(계속|이어서|다시)(해|내려|시작|시작해|가|스크롤|스크롤해)?" + end)) return RESUME;
        if (t.matches("^(이제)?(자동스크롤|스크롤)?(을|좀|은)?(이제)?(그만|그만해|그만내려|꺼|끄기|끝|끝내|중지|중지해|종료|종료해)" + end)) return OFF;
        return 0;
    }

    /** 켜는 말에 든 빠르기 (기억해 둔 빠르기의 몇 배). */
    static double timesSaid(String text) {
        String t = text == null ? "" : text;
        return t.matches("(?s).*(천천히|느리게).*") ? 0.6 : t.matches("(?s).*(빠르게|빨리).*") ? 1.5 : 1;
    }

    /** 옆으로만 움직인 소식(저절로 넘어가는 광고)인지: 내려간 것으로 치지 않는다. */
    static boolean sideways(int dx, int dy) {
        return dx != 0 && dx != -1 && (dy == 0 || dy == -1);
    }

    // ---------- 내리기 ----------

    static Looper workOn; // 시험에서만
    private static final int TICK_MS = 700, PAUSE_LIFE_MS = 5 * 60_000, END_LIFE_MS = 4_000, SHOW_MS = 3_000, SHOW_PAUSED_MS = 8_000;

    private final CoachService s;
    private final WindowManager wm;
    private HandlerThread thread;
    private Handler work;

    private int level;
    private boolean on, paused, byTouch; // byTouch = 손가락이 닿아 멈춤
    private boolean hidden; // 막대를 거둠 (보시는 데 거슬리지 않게, 연락 창구 0c20). 손가락이 닿으면 다시 나온다
    private long pausedAt, endedAt, until, downAt = -10_000;
    private int seconds;
    private int run; // 옛 획의 뒤늦은 소식을 버리는 번호
    private String pkg = "";
    private boolean unsure; // 앞 화면이 바뀐 것 같아 확인이 끝날 때까지 손가락을 대지 않는다
    private int checks;
    private boolean everMoved;
    private int moved, still;
    private volatile long sentAt, grabbedAt; // 손가락을 댄 때 (uptime) — 이때 닿은 것은 찰스님 손가락이 아니다
    private int strokes;
    private long liftedAt, gapSum, gapMost;

    static final String HOLD = "\u23F8\uFE0E"; // 색 있는 그림 글자로 바뀌지 않게
    private LinearLayout bar;
    private WindowManager.LayoutParams lp;
    private TextView words, number, toggle;

    CoachScroll(CoachService s) {
        this.s = s;
        wm = (WindowManager) s.getSystemService(Context.WINDOW_SERVICE);
    }

    boolean isOn() {
        return on;
    }

    boolean running() {
        return on && !paused;
    }

    /** 막대가 떠 있는지 (끝까지 내려온 뒤 잠깐도). */
    boolean shown() {
        return bar != null;
    }

    int level() {
        return level;
    }

    Rect at() {
        LinearLayout b = bar;
        if (b == null || b.getWidth() == 0) return null;
        int[] p = new int[2];
        b.getLocationOnScreen(p);
        return new Rect(p[0], p[1], p[0] + b.getWidth(), p[1] + b.getHeight());
    }

    boolean start(double times, int secs) {
        if (wm == null) return false;
        level = levelFor(saved(), times);
        if (times >= 0.95 && times <= 1.05) level = saved();
        seconds = Math.min(1800, Math.max(30, secs));
        try {
            open();
        } catch (RuntimeException e) {
            CoachLog.add(s, "스크롤", "막대를 못 띄움 — " + e.getClass().getSimpleName());
            close("");
            return false;
        }
        strokes = 0;
        gapSum = gapMost = liftedAt = 0;
        CoachLog.add(s, "스크롤", "켬 · 빠르기 " + level);
        again();
        return true;
    }

    /** 지금 보시는 앱에서 (다시) 시작. 막을 화면인지 본 뒤에 손가락을 댄다. */
    private void again() {
        on = true;
        paused = byTouch = false;
        pkg = "";
        everMoved = false;
        still = 0;
        until = SystemClock.uptimeMillis() + seconds * 1000L;
        unsure = true;
        final int id = ++run;
        s.rollEvents();
        tell("");
        reveal();
        check();
        s.main.removeCallbacks(tick);
        s.main.postDelayed(tick, TICK_MS);
        next(id);
    }

    void faster(int by) {
        level = clamp(level + by);
        CoachService.prefs(s).edit().putInt("roll_level", level).apply();
        tell("");
        reveal();
    }

    private int saved() {
        return clamp(CoachService.prefs(s).getInt("roll_level", FIRST));
    }

    void pause(boolean touch, String why) {
        if (!on || paused) return;
        paused = true;
        byTouch = touch;
        pausedAt = SystemClock.uptimeMillis();
        run++; // 끌던 획이 끝나면 keep 이 손가락을 뗀다
        liftedAt = 0;
        tell(why);
        reveal();
    }

    void resume() {
        if (bar == null || on && !paused) return;
        again();
    }

    /** 끝까지 내려옴 등: 까닭을 막대에 잠깐 보여 준다 ([▶] 로 다시 시작). */
    private void end(String why) {
        if (!on) return;
        on = paused = false;
        run++;
        endedAt = SystemClock.uptimeMillis();
        note(why);
        s.rollEvents();
        tell(why);
        reveal();
    }

    void close(String why) {
        boolean was = on;
        on = paused = false;
        run++;
        s.main.removeCallbacks(tick);
        s.main.removeCallbacks(tuck);
        if (bar != null) {
            try {
                wm.removeView(bar);
            } catch (RuntimeException ignored) {
                // 이미 사라짐
            }
            bar = null;
            if (was) note(why.isEmpty() ? "끔" : why);
        }
        if (thread != null) thread.quitSafely();
        thread = null;
        work = null;
        s.rollEvents();
    }

    private void note(String why) {
        CoachLog.add(s, "스크롤", why + " · " + strokes + "획" + (strokes < 2 ? "" : " · 사이 멈칫 평균 " + gapSum / (strokes - 1) + "ms, 가장 김 " + gapMost + "ms") + (everMoved ? "" : " · 앱이 스크롤 소식을 안 줌"));
    }

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (bar == null) return;
            long now = SystemClock.uptimeMillis();
            if (!on && now - endedAt > END_LIFE_MS || on && paused && now - pausedAt > PAUSE_LIFE_MS) {
                close("오래 멈춰 있어 닫음");
                return;
            }
            check();
            s.main.postDelayed(this, TICK_MS);
        }
    };

    private final Runnable tuck = () -> {
        if (bar == null || !on) return;
        hidden = true;
        look();
    };

    /** 막대를 보이고, 잠깐 뒤 다시 거둔다 (끝난 뒤의 말은 tick 이 닫는다). */
    private void reveal() {
        s.main.removeCallbacks(tuck);
        if (bar == null) return;
        hidden = false;
        if (on) s.main.postDelayed(tuck, paused ? SHOW_PAUSED_MS : SHOW_MS);
        look();
    }

    /** 얼굴을 누르심. 내리는 중이었으면 멈춘 것으로 끝 (true), 아니면 평소처럼 (false). */
    boolean faceTap() {
        if (!on) return false;
        boolean mine = running() || SystemClock.uptimeMillis() - pausedAt < 900; // 닿는 순간 이미 멈췄다
        pause(true, "");
        reveal();
        return mine;
    }

    /** 앞 화면을 다른 스레드에서 본다 (읽느라 획 사이가 늘어나지 않게). */
    private void check() {
        Handler h = work;
        if (h == null) return;
        final int c = ++checks;
        h.post(() -> {
            String no = s.rollNo(), front = s.front();
            s.main.post(() -> saw(c, no, front));
        });
    }

    private void saw(int c, String no, String front) {
        if (bar == null || c != checks || no == null) return; // null = 화면이 바뀌는 순간이라 못 읽음 → 다음 확인까지 손가락을 대지 않는다
        if (!no.isEmpty() && !no.equals(CoachService.ROLL_HOME)) {
            close(no + "에서는 멈춤");
            return;
        }
        if (!running()) return;
        if (s.rollBusy()) {
            pause(false, "");
            return;
        }
        boolean home = !no.isEmpty();
        if (pkg.isEmpty() && !home) pkg = front;
        if (home || !front.equals(pkg)) {
            pause(false, home ? "앱을 열고 ▶" : "다른 앱이에요 · ▶ 이어서");
            return;
        }
        unsure = false;
    }

    /** 화면이 바뀜 (다른 창이 앞에 왔을 수 있다). */
    void changed(String p) {
        if (!running() || p == null || p.equals(pkg)) return;
        unsure = true;
        check();
    }

    void onScrolled(AccessibilityEvent e) {
        CharSequence from = e.getPackageName();
        if (!running() || from == null || !pkg.contentEquals(from)) return;
        if (Build.VERSION.SDK_INT >= 28 && sideways(e.getScrollDeltaX(), e.getScrollDeltaY())) return;
        moved++;
        everMoved = true;
    }

    private void next(final int id) {
        if (!running() || id != run) return;
        if (SystemClock.uptimeMillis() > until) {
            end("오래 내려서 멈췄어요");
            return;
        }
        if (unsure) {
            liftedAt = 0;
            s.main.postDelayed(() -> next(id), 60);
            return;
        }
        int[] z = s.screen();
        final float top = z[1] * 0.20f, bottom = z[1] * 0.80f; // 위아래 끝의 시스템 손짓을 피한다
        final float x = column(z[0], top, bottom, s.rollAvoid());
        if (x < 0) {
            liftedAt = 0;
            tell("코치 창이 가려서 기다려요");
            if (hidden) reveal();
            s.main.postDelayed(() -> next(id), 700);
            return;
        }
        final float density = s.getResources().getDisplayMetrics().density;
        final float grab = ViewConfiguration.get(s).getScaledTouchSlop() * 1.5f, speed = DP_PER_SEC[level - 1] * density;
        final long ms = Math.min(MAX_DRAG_MS, Math.max(300, (long) ((bottom - grab - top) * 1000 / speed)));
        final float to = Math.max(top - 1, bottom - grab - speed * ms / 1000f);
        moved = 0;
        tell("");
        sentAt = SystemClock.uptimeMillis();
        grabbedAt = Long.MAX_VALUE;
        final StrokeDescription a = new StrokeDescription(line(x, bottom, bottom - grab), 0, GRAB_MS, true);
        send(id, a, x, bottom - grab, () -> {
            grabbedAt = SystemClock.uptimeMillis();
            strokes++;
            if (liftedAt > 0) {
                gapSum += grabbedAt - liftedAt;
                gapMost = Math.max(gapMost, grabbedAt - liftedAt);
            } else if (strokes > 1) strokes--; // 멈췄다 이은 것은 멈칫으로 세지 않는다
            final StrokeDescription b = a.continueStroke(line(x, bottom - grab, to), 0, ms, true);
            send(id, b, x, to, () -> {
                liftedAt = SystemClock.uptimeMillis(); // 여기서부터 다음 획이 끌기 시작할 때까지가 멈칫
                send(id, b.continueStroke(line(x, to, to - 1), 0, STOP_MS, false), x, to - 1, () -> done(id));
            });
        });
    }

    private void done(int id) {
        if (!running() || id != run) return;
        still = moved > 0 ? 0 : still + 1;
        if (everMoved && still >= 2) { // 소식을 주던 화면이 두 획째 조용하다
            end("끝까지 내려왔어요");
            return;
        }
        if (!everMoved && still >= 40) {
            end("더 내려가지 않는 것 같아 멈췄어요");
            return;
        }
        next(id);
    }

    private void send(int id, StrokeDescription stroke, float x, float y, Runnable then) {
        boolean ok;
        try {
            ok = s.dispatchGesture(new GestureDescription.Builder().addStroke(stroke).build(), new AccessibilityService.GestureResultCallback() {
                @Override
                public void onCompleted(GestureDescription g) {
                    if (running() && id == run) then.run();
                    else if (stroke.willContinue()) lift(stroke, x, y);
                }

                @Override
                public void onCancelled(GestureDescription g) { // 찰스님 손가락이 닿았다
                    grabbedAt = Math.min(grabbedAt, SystemClock.uptimeMillis());
                    if (id == run) pause(true, "");
                }
            }, s.main);
        } catch (RuntimeException e) {
            ok = false;
        }
        if (!ok) end("화면을 움직이지 못했어요");
    }

    /** 멈춘 뒤에는 잇지 않고, 대고 있던 손가락을 뗀다 (안 떼면 눌린 채로 남는다). */
    private void lift(StrokeDescription last, float x, float y) {
        try {
            s.dispatchGesture(new GestureDescription.Builder().addStroke(last.continueStroke(line(x, y, y - 1), 0, STOP_MS, false)).build(), null, null);
        } catch (RuntimeException ignored) {
            // 이미 끊긴 손짓
        }
    }

    private static Path line(float x, float y0, float y1) {
        Path p = new Path();
        p.moveTo(x, y0);
        p.lineTo(x, y1);
        return p;
    }

    /** 그때(uptime) 화면에 닿은 것이 이 스크롤의 손가락인지. */
    boolean own(long when) {
        return sentAt > 0 && when >= sentAt - 5 && (grabbedAt == Long.MAX_VALUE || when <= grabbedAt + 20);
    }

    // ---------- 막대 ----------

    private void open() {
        if (thread == null) {
            thread = new HandlerThread("coach-roll");
            thread.start();
            work = new Handler(workOn != null ? workOn : thread.getLooper());
        }
        if (bar != null) return;
        LinearLayout b = new LinearLayout(s) {
            @Override
            public boolean dispatchTouchEvent(MotionEvent e) {
                int m = e.getActionMasked();
                if (m == MotionEvent.ACTION_OUTSIDE || m == MotionEvent.ACTION_DOWN) touched(e.getEventTime(), m == MotionEvent.ACTION_DOWN);
                return m == MotionEvent.ACTION_OUTSIDE || super.dispatchTouchEvent(e);
            }
        };
        b.setGravity(Gravity.CENTER_VERTICAL);
        b.setPadding(dp(12), dp(3), dp(5), dp(3));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.argb(235, 15, 23, 42));
        bg.setCornerRadius(dp(22));
        b.setBackground(bg);
        words = text("", 12.5f);
        b.addView(words);
        b.addView(button("−", "느리게", v -> turn(-1)));
        number = text("", 14);
        number.setMinWidth(dp(20));
        b.addView(number);
        b.addView(button("+", "빠르게", v -> turn(1)));
        toggle = button(HOLD, "멈춤", v -> flip());
        b.addView(toggle);
        b.addView(button("✕", "자동 스크롤 끄기", v -> close("✕ 누르심")));
        lp = new WindowManager.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                FLAGS, PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        lp.y = dp(58); // 아래 단추 줄(뒤로·홈) 위로
        lp.setTitle("자비스 코치 자동 스크롤");
        wm.addView(b, lp);
        bar = b;
    }

    private static final int FLAGS = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL | WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN;

    private TextView text(String t, float size) {
        TextView v = new TextView(s);
        v.setText(t);
        v.setTextSize(size);
        v.setTextColor(Color.WHITE);
        v.setGravity(Gravity.CENTER);
        return v;
    }

    private TextView button(String t, String name, View.OnClickListener l) {
        TextView v = text(t, 17);
        v.setMinWidth(dp(40));
        v.setMinHeight(dp(40));
        v.setContentDescription(name);
        v.setOnClickListener(l);
        return v;
    }

    private void tell(String why) {
        if (bar == null) return;
        String w = why.isEmpty() ? !on ? "멈췄어요" : paused ? "잠깐 멈춤" : "⬇ 만지면 멈춰요" : why;
        if (!w.contentEquals(words.getText())) words.setText(w);
        String n = String.valueOf(level), t = running() ? HOLD : "▶";
        if (!n.contentEquals(number.getText())) number.setText(n);
        if (!t.contentEquals(toggle.getText())) {
            toggle.setText(t);
            toggle.setContentDescription(running() ? "멈춤" : "이어서 내리기");
        }
        look();
    }

    private void look() {
        if (bar == null) return;
        bar.setAlpha(hidden ? 0f : 1f);
        int f = (running() ? FLAGS | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON : FLAGS) // 내리는 동안만 화면을 켜 둔다
                | (hidden ? WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE : 0); // 거둔 자리는 손가락이 지나가게
        if (lp.flags != f) {
            lp.flags = f;
            try {
                wm.updateViewLayout(bar, lp);
            } catch (RuntimeException ignored) {
                // 이미 사라짐
            }
        }
    }

    /** 손가락이 닿음 (when = uptime). 획 사이 손을 뗀 틈에 닿아도 알아채려고 막대가 바깥 손가락도 듣는다. */
    void touched(long when, boolean mine) {
        if (mine) downAt = when;
        else if (own(when)) return;
        if (on && paused) reveal();
        pause(true, "");
    }

    /** 이번 누름 때문에 멈춘 것인지. */
    private boolean justNow() {
        return paused && byTouch && Math.abs(pausedAt - downAt) <= 400;
    }

    private void turn(int by) {
        boolean back = justNow();
        faster(by);
        if (back) resume();
    }

    private void flip() {
        if (justNow()) byTouch = false; // 내리는 중에 ⏸ 를 누르심: 닿는 순간 이미 멈췄다
        else if (running()) pause(false, "");
        else resume();
    }

    private int dp(float v) {
        return Math.round(v * s.getResources().getDisplayMetrics().density);
    }
}
