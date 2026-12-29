package app.jarvis.urlapp;

// 1.58 자비스에게 묻기 — 떠 있는 작은 창 (찰스님: "대화하면서 내가 다른 작업도 할 수 있어야 돼", 연락 창구 20261227-114023-server-ba18).
//  - 카드 크기만 한 창이라 바깥은 그대로 뒤 앱이 눌린다. 높이는 자비스 화면(/coach?float=1)이 알려 주고, 윗줄을 끌면 옮겨진다.
//  - 코치 얼굴과 같은 창 종류(TYPE_ACCESSIBILITY_OVERLAY)라 '다른 앱 위에 표시' 권한을 새로 묻지 않는다.
//  - 글을 쓰실 때만 자판을 받는다. 다 쓰시거나 뒤 앱을 누르시면 돌려준다.
//  - 듣기·위치·파일 고르기는 앞에 창(액티비티)이 있어야 되는 일이라 CoachFloatActivity 가 잠깐 떠서 한다.
//  - 코치가 화면을 누르는 동안, 승인 카드·보여 주기 중, 잠금 화면, 금융·결제·인증 앱 위에서는 숨는다 (답은 계속 만들어진다).
//  - PC 자비스가 이 화면을 모르거나 코치 설정에서 끄면 전처럼 투명한 창(CoachJarvisActivity)을 쓴다.

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.SystemClock;
import android.speech.SpeechRecognizer;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.WindowMetrics;
import android.view.inputmethod.InputMethodManager;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class CoachFloat implements CoachJarvisWeb.Page {
    private static final int INK = Color.rgb(15, 23, 42), GRAY = Color.rgb(100, 116, 139), VIOLET = Color.rgb(124, 58, 237);
    private static final long SLOW_MS = 15_000, RESEND_MS = 300_000, TICK_MS = 500, FIT_MS = 250, LOGIN_MS = 4_000;

    private final CoachService s;
    private final WindowManager wm;
    private Box root;
    private WindowManager.LayoutParams lp;
    private LinearLayout pill;
    private TextView pillText, pillGo, pillFix;

    private CoachJarvisWeb page;
    private CoachJarvisGo go;
    private String origin = "", path = "", broken = "";
    private boolean up, cardUp, mini;
    private int lastMax; // 화면에 알려 준 높이 (CSS px)

    private boolean hearing;
    private String heard = "", waiting = ""; // waiting = 다 들었지만 아직 화면에 못 넘긴 말
    private long waitingAt, openedAt, loginAt;
    private long userAt; // 1.59 찰스님이 마지막으로 말씀하시거나 이 창을 누르신 때 (mission 에 한 번 쓰면 0)

    private boolean hold, hand, hidden, typing; // hold = 허락 창·파일 창이 떠 있음, hand = 코치의 손짓이 지나가는 중
    private boolean low = true;                 // 아래에 붙여 둠
    private int edge = -1, atX = -1;            // 붙여 둔 끝(위 또는 아래)의 자리, 왼쪽 자리 (-1 = 처음 자리)
    private int kb = -1, kbGone, insetKb;       // 자판의 위쪽 자리 (-1 = 없음)
    private Object backCall;                    // 안드로이드 13+ 뒤로 가기

    private final Map<String, Long> places = new LinkedHashMap<>(); // 아직 답하지 않은 위치 물음
    private ValueCallback<Uri[]> fileCall;
    private boolean fileMany;

    CoachFloat(CoachService s) {
        this.s = s;
        wm = (WindowManager) s.getSystemService(Context.WINDOW_SERVICE);
    }

    boolean up() {
        return up;
    }

    /** 지금 화면에서 차지한 자리 (숨어 있거나 안 떠 있으면 null). */
    android.graphics.Rect at() {
        return !up || hidden || lp == null ? null : new android.graphics.Rect(lp.x, lp.y, lp.x + lp.width, lp.y + lp.height);
    }

    // ---------- 뜨고 지기 ----------

    /** 띄우고 바로 듣는다. 이미 떠 있으면 답은 그대로 두고 펴서 다시 듣는다. */
    boolean show() {
        if (up) {
            hold = false;
            if (page == null || !broken.isEmpty() || !page.failed.isEmpty()) load();
            else if (mini) page.js(CoachJarvis.floatJs(0, false), null);
            listen();
            sync();
            return true;
        }
        JSONObject cfg = CoachApi.config(s);
        origin = cfg == null ? "" : cfg.optString("_origin", "");
        path = CoachService.floatPath(s);
        if (origin.isEmpty() || path.isEmpty() || wm == null) return false;
        go = new CoachJarvisGo(s, origin, this::start);
        openedAt = SystemClock.elapsedRealtime();
        SharedPreferences p = CoachService.prefs(s);
        low = p.getBoolean("float_low", true);
        edge = p.getInt("float_edge", -1);
        atX = p.getInt("float_x", -1);
        broken = heard = waiting = "";
        cardUp = mini = hold = hand = hidden = typing = false;
        kb = -1;
        insetKb = lastMax = 0;
        loginAt = userAt = 0;
        root = new Box(s);
        buildPill();
        pill("자비스가 듣는 중…", false, false);
        lp = new WindowManager.LayoutParams(1, 1, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL | WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED, PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING; // 자판 자리는 우리가 비킨다
        lp.setTitle("자비스 답");
        place();
        try {
            wm.addView(root, lp);
        } catch (RuntimeException e) {
            CoachLog.add(s, "자비스", "떠 있는 창을 못 띄움 — " + e.getClass().getSimpleName());
            root = null;
            return false;
        }
        up = true;
        load();
        listen();
        s.main.postDelayed(tick, TICK_MS);
        return true;
    }

    void close() {
        if (!up) return;
        up = false;
        s.main.removeCallbacks(tick);
        s.main.removeCallbacks(fit);
        s.main.removeCallbacks(again);
        hearing = false;
        if (typing) keyboard(false);
        typing = false;
        backKey(false);
        CoachFloatActivity.end();
        places.clear();
        files(null);
        if (page != null) page.leave(this);
        page = null;
        try {
            wm.removeView(root);
        } catch (RuntimeException ignored) {
            // 이미 사라짐
        }
        root = null;
    }

    /** 화면을 돌리거나 접고 펴셨다. */
    void turned() {
        if (!up) return;
        kb = -1;
        layout();
    }

    /** 코치가 화면을 누르는 동안 비켜 있기. 방금 바뀌었으면 true (먹을 때까지 기다려야 한다). */
    boolean hand(boolean on) {
        if (!up || hand == on) return false;
        hand = on;
        boolean was = hidden;
        sync();
        return on && !was && hidden;
    }

    /** 허락 창·파일 창이 떠 있는 동안 가리지 않게. */
    void hold(boolean on) {
        hold = on;
        sync();
    }

    private long looks;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (!up) return;
            sync();
            if (loginAt > 0 && broken.equals("login") && ++looks % (LOGIN_MS / TICK_MS) == 0) s.askJarvis(); // 로그인하셨는지
            s.main.postDelayed(this, TICK_MS);
        }
    };

    /** 숨길 때인지 다시 보고 창에 반영한다. */
    void sync() {
        if (!up) return;
        boolean aside = s.floatAside(), hide = hold || hand || aside;
        if (page != null) page.quiet(hearing || aside || CoachService.askMic); // 1.59 말씀하실 때·숨은 동안은 소리도 멈춤
        if (hide && !hidden && typing) release();
        hidden = hide;
        int f = lp.flags;
        f = hidden ? f | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE : f & ~WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        f = typing && !hidden ? f & ~WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE : f | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        float a = hidden ? 0f : 1f; // 뷰를 숨기지 않는다: 자비스 화면이 멈추지 않고 답을 계속 만들게
        if (f == lp.flags && a == lp.alpha) return;
        lp.flags = f;
        lp.alpha = a;
        update();
    }

    private void update() {
        if (!up || root == null) return;
        try {
            wm.updateViewLayout(root, lp);
        } catch (RuntimeException ignored) {
            // 막 사라짐
        }
    }

    // ---------- 자리와 크기 ----------

    private int dp(float v) {
        return Math.round(v * s.getResources().getDisplayMetrics().density);
    }

    /** {화면 폭, 화면 높이, 쓸 수 있는 위쪽, 쓸 수 있는 아래쪽}. */
    private int[] area() {
        DisplayMetrics m = s.getResources().getDisplayMetrics();
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                WindowMetrics w = wm.getCurrentWindowMetrics();
                android.graphics.Insets i = w.getWindowInsets().getInsetsIgnoringVisibility(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                int W = w.getBounds().width(), H = w.getBounds().height();
                if (W > 0 && H > 0) return new int[]{W, H, i.top, H - i.bottom};
            } catch (RuntimeException ignored) {
                // 아래 방법으로
            }
        }
        int id = s.getResources().getIdentifier("status_bar_height", "dimen", "android");
        return new int[]{m.widthPixels, m.heightPixels, id > 0 ? s.getResources().getDimensionPixelSize(id) : dp(24), m.heightPixels};
    }

    private int limit(int[] z) {
        return kb > z[2] ? Math.min(kb, z[3]) : z[3];
    }

    private int css(int px) {
        return Math.round(px / s.getResources().getDisplayMetrics().density);
    }

    /** lp 의 폭·높이·자리를 정한다. */
    private void place() {
        int[] z = area();
        int limit = limit(z), w = CoachJarvis.floatWidth(z[0], s.getResources().getDisplayMetrics().density), max = CoachJarvis.floatMax(z[1], z[2], limit), h;
        if (card()) h = page.size != null ? (int) Math.ceil(page.size.height * s.getResources().getDisplayMetrics().density) : max;
        else {
            pill.measure(View.MeasureSpec.makeMeasureSpec(w - dp(16), View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            h = pill.getMeasuredHeight() + dp(16);
        }
        h = Math.max(dp(40), Math.min(h, limit - z[2]));
        lp.width = w;
        lp.height = h;
        lp.x = Math.max(0, Math.min(atX < 0 ? (z[0] - w) / 2 : atX, z[0] - w));
        lp.y = CoachJarvis.floatY(low, edge < 0 ? z[3] - dp(8) : edge, h, z[2], limit);
        if (page != null) { // 카드가 뜨기 전에는 화면이 제 크기를 잴 수 있게 다 뜬 때의 크기로 둔다 (창 밖은 안 보인다)
            FrameLayout.LayoutParams l = (FrameLayout.LayoutParams) page.web.getLayoutParams();
            int want = card() ? ViewGroup.LayoutParams.MATCH_PARENT : max;
            if (l != null && l.height != want) {
                l.height = want;
                page.web.setLayoutParams(l);
            }
        }
    }

    private void layout() {
        if (!up) return;
        place();
        update();
        int[] z = area();
        int max = css(CoachJarvis.floatMax(z[1], z[2], limit(z)));
        if (max != lastMax && page != null && page.loaded && broken.isEmpty()) {
            lastMax = max;
            page.js(CoachJarvis.floatJs(max, null), null);
        }
    }

    private boolean card() {
        return cardUp && broken.isEmpty() && page != null;
    }

    /** 카드를 담는 틀: 윗줄을 끌면 옮기고, 그냥 누르면 화면의 단추가 눌린다. */
    private final class Box extends FrameLayout {
        private float downX, downY;
        private int fromX, fromY;
        private boolean grip, drag;

        Box(Context c) {
            super(c);
            setOnApplyWindowInsetsListener((v, in) -> {
                insetKb = Build.VERSION.SDK_INT >= 30 ? in.getInsets(WindowInsets.Type.ime()).bottom : 0;
                return Build.VERSION.SDK_INT >= 30 ? WindowInsets.CONSUMED : in; // 자리는 우리가 비키므로 화면이 또 줄지 않게
            });
        }

        @Override
        public boolean dispatchTouchEvent(MotionEvent e) {
            if (e.getActionMasked() == MotionEvent.ACTION_OUTSIDE) { // 뒤 앱을 누르심 → 자판을 돌려준다
                if (typing) release();
                return true;
            }
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) userAt = SystemClock.elapsedRealtime();
            return super.dispatchTouchEvent(e);
        }

        @Override
        public boolean dispatchKeyEvent(KeyEvent e) {
            if (e.getKeyCode() == KeyEvent.KEYCODE_BACK) {
                if (e.getAction() == KeyEvent.ACTION_UP && !e.isCanceled()) close();
                return true;
            }
            return super.dispatchKeyEvent(e);
        }

        @Override
        public void requestDisallowInterceptTouchEvent(boolean no) {
            if (!grip) super.requestDisallowInterceptTouchEvent(no); // 윗줄에서는 화면이 끌기를 막지 못하게
        }

        private boolean follow(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = e.getRawX();
                    downY = e.getRawY();
                    fromX = lp.x;
                    fromY = lp.y;
                    drag = false;
                    grip = !card() || page.size != null && e.getY() < page.size.grip * getResources().getDisplayMetrics().density;
                    return false;
                case MotionEvent.ACTION_MOVE:
                    float dx = e.getRawX() - downX, dy = e.getRawY() - downY;
                    if (!drag && grip && Math.hypot(dx, dy) > dp(10)) drag = true;
                    if (drag) moveTo(fromX + (int) dx, fromY + (int) dy);
                    return drag;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    boolean was = drag;
                    if (drag) dropped();
                    drag = grip = false;
                    return was;
                default:
                    return drag;
            }
        }

        @Override
        public boolean onInterceptTouchEvent(MotionEvent e) {
            return follow(e);
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            follow(e);
            return true;
        }
    }

    private void moveTo(int x, int y) {
        int[] z = area();
        lp.x = Math.max(0, Math.min(x, z[0] - lp.width));
        lp.y = CoachJarvis.floatY(false, y, lp.height, z[2], limit(z));
        update();
    }

    private void dropped() {
        int[] z = area();
        low = CoachJarvis.low(lp.y, lp.height, z[2], limit(z));
        edge = low ? lp.y + lp.height : lp.y;
        atX = lp.x;
        CoachService.prefs(s).edit().putBoolean("float_low", low).putInt("float_edge", edge).putInt("float_x", atX).apply();
    }

    // ---------- 글 쓰기 (자판은 이때만) ----------

    private void type(boolean on) {
        if (on == typing || on && hidden) return;
        typing = on;
        sync();
        backKey(on);
        s.main.removeCallbacks(fit);
        if (on) {
            kbGone = 0;
            page.web.requestFocus();
            s.main.postDelayed(() -> {
                if (up && typing) keyboard(true);
            }, 150); // 창이 자판을 받을 수 있게 된 뒤에
            s.main.postDelayed(fit, FIT_MS);
        } else {
            keyboard(false);
            kb = -1;
            layout();
        }
    }

    /** 앱 쪽에서 글 쓰기를 끝낸다: 화면의 글 칸도 놓게 해서 다시 누르시면 또 알려 오게. */
    private void release() {
        if (page != null) page.js(CoachJarvis.BLUR, null);
        type(false);
    }

    private void keyboard(boolean show) {
        InputMethodManager im = (InputMethodManager) s.getSystemService(Context.INPUT_METHOD_SERVICE);
        if (im == null || root == null) return;
        if (show && page != null) im.showSoftInput(page.web, InputMethodManager.SHOW_IMPLICIT);
        else im.hideSoftInputFromWindow(root.getWindowToken(), 0);
    }

    /** 자판이 올라온 만큼 위로. 자판을 내리시면 뒤 앱에 돌려준다. */
    private final Runnable fit = new Runnable() {
        @Override
        public void run() {
            if (!up || !typing) return;
            int now = keyTop();
            if (now > 0) {
                kbGone = 0;
                if (now != kb) {
                    kb = now;
                    layout();
                }
            } else if (kb > 0 && ++kbGone >= 2) {
                release();
                return;
            }
            s.main.postDelayed(this, FIT_MS);
        }
    };

    private int keyTop() {
        int top = s.imeTop();
        if (top > 0) return top;
        if (insetKb <= 0) return -1;
        int[] at = new int[2];
        root.getLocationOnScreen(at);
        return at[1] + root.getHeight() - insetKb;
    }

    private void backKey(boolean on) {
        if (Build.VERSION.SDK_INT < 33) return; // 그 아래는 dispatchKeyEvent 로 온다
        try {
            android.window.OnBackInvokedDispatcher d = root == null ? null : root.findOnBackInvokedDispatcher();
            if (d == null) return;
            if (on && backCall == null) {
                android.window.OnBackInvokedCallback c = this::close;
                d.registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, c);
                backCall = c;
            } else if (!on && backCall != null) {
                d.unregisterOnBackInvokedCallback((android.window.OnBackInvokedCallback) backCall);
                backCall = null;
            }
        } catch (RuntimeException ignored) {
            // 창이 막 바뀌는 중
        }
    }

    // ---------- 자비스 화면 ----------

    private void load() {
        broken = "";
        cardUp = false;
        loginAt = 0;
        boolean dark = (s.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        int[] z = area();
        lastMax = css(CoachJarvis.floatMax(z[1], z[2], limit(z)));
        try {
            CoachJarvisWeb was = page;
            page = CoachJarvisWeb.open(s, this, origin, path, CoachJarvis.floatUrl(origin, path, dark, lastMax), CoachJarvis.url(origin, path, dark, false));
            if (was != null && was != page) was.leave(this);
        } catch (RuntimeException e) { // 웹 화면 구성 요소를 쓸 수 없는 때 (업데이트 중 등)
            page = null;
            failed(e.getClass().getSimpleName());
            return;
        }
        root.addView(page.web, 0, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(lastMax)));
        page.web.setVisibility(View.VISIBLE);
        layout();
        if (page.loaded) { // 살려 둔 화면: 접힌 채였어도 편다
            page.js(CoachJarvis.floatJs(lastMax, false), null);
            loaded();
        }
    }

    @Override
    public void loaded() {
        sync();
        tellHeard();
        flush();
    }

    @Override
    public void failed(String kind) {
        broken = kind;
        cardUp = false;
        CoachLog.add(s, "자비스", "답 화면이 안 열림 — " + kind);
        if (typing) release();
        if (page != null) page.web.setVisibility(View.INVISIBLE);
        if (!hearing) showBroken(); // 듣는 중이면 말씀은 끝까지 듣고
        layout();
    }

    private void showBroken() {
        String said = waiting.isEmpty() ? "" : "\n들은 말: " + CoachPolicy.cut(waiting, 60);
        boolean login = broken.equals("login"), gone = broken.equals("gone");
        pillFix.setText(login && loginAt == 0 ? "🔑 로그인" : gone ? "자비스 앱" : "다시");
        pillFix.setVisibility(View.VISIBLE);
        pillFix.setOnClickListener(v -> {
            if (login && loginAt == 0) {
                if (!start(new Intent(s, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))) return;
                loginAt = SystemClock.elapsedRealtime();
                showBroken();
            } else if (gone) go.jarvis("/");
            else retry();
        });
        pill(login && loginAt > 0 ? "로그인하시면 이어서 할게요" + said : CoachJarvis.why(broken) + said, true, false);
    }

    /** 서버가 로그인한 우리를 알아봤다 (CoachApi 의 상태 답). */
    void welcome() {
        if (!up || !broken.equals("login") || loginAt == 0) return;
        if (SystemClock.elapsedRealtime() - waitingAt > RESEND_MS) waiting = "";
        retry();
    }

    private void retry() {
        pillFix.setVisibility(View.GONE);
        load();
        if (!waiting.isEmpty()) {
            waitingAt = SystemClock.elapsedRealtime();
            pill("▶ " + waiting, true, false);
            flush();
        } else listen();
    }

    private void tellHeard() {
        if (page == null || !broken.isEmpty()) return;
        page.js(CoachJarvis.hearJs(hearing, heard), r -> {
            if ("\"1\"".equals(r)) cardOn();
        });
    }

    private void cardOn() {
        if (!up || cardUp || !broken.isEmpty() || !waiting.isEmpty()) return;
        cardUp = true;
        pill.setVisibility(View.GONE);
        layout();
    }

    private final Runnable again = this::flush;

    /** 다 들은 말을 화면에 넘긴다. 화면이 아직이면 조금 뒤 다시, 한 번 넘긴 말은 다시 보내지 않는다. */
    private void flush() {
        s.main.removeCallbacks(again);
        if (!up || waiting.isEmpty() || page == null || !broken.isEmpty()) return;
        if (SystemClock.elapsedRealtime() - waitingAt > SLOW_MS) {
            page.failed = "slow"; // 다시 누르면 새로 연다
            failed("slow");
            return;
        }
        if (!page.loaded) {
            s.main.postDelayed(again, 150);
            return;
        }
        String said = waiting;
        waiting = ""; // 답을 기다리는 사이 또 보내지 않게 먼저 비운다
        page.js(CoachJarvis.hearJs(false, ""), null);
        page.js(CoachJarvis.askJs(said, false), r -> {
            if (!up) return;
            if ("\"0\"".equals(r) && waiting.isEmpty()) { // 화면이 아직 준비 전 — 넘어가지 않았으니 다시
                waiting = said;
                s.main.postDelayed(again, 200);
                return;
            }
            boolean ok = "\"1\"".equals(r);
            CoachLog.add(s, "자비스", (ok ? "물음 넘김 (" : "⚠ 물음을 화면이 받다가 멈춤 (") + said.length() + "자)");
            if (ok) cardOn();
            else pill("자비스 화면이 말을 받다가 멈췄어요. 들은 말: " + CoachPolicy.cut(said, 60), true, false);
        });
    }

    @Override
    public void said(CoachJarvis.Msg m) {
        if (!up) return;
        switch (m.type) {
            case "asked":
                if (typing) userAt = SystemClock.elapsedRealtime(); // 자판의 엔터로 물으심
                break;
            case "mission":
                mission(m);
                break;
            case "ready":
                tellHeard();
                flush();
                break;
            case "size":
                mini = m.mini;
                if (card()) layout();
                break;
            case "typing":
                type(m.on);
                break;
            case "done":
                CoachLog.add(s, "자비스", m.ok ? "답 끝" : "답을 못 함 — " + CoachPolicy.cut(m.value, 60));
                break;
            case "mic":
                if (!hidden) listen(); // 보이지 않는 화면이 마이크를 켜지 못하게
                break;
            case "mic_stop":
                if (!CoachFloatActivity.finishEar()) {
                    hearing = false;
                    CoachFloatActivity.stopEar();
                    sync();
                    tellHeard();
                }
                break;
            case "open":
                if (!hidden && go.jarvis(m.value)) fold();
                break;
            case "url":
                if (!hidden && go.url(m)) fold();
                break;
            case "close":
                close();
                break;
            default: // state: 화면이 스스로 보여 준다
        }
    }

    /** 1.59 말풍선이 부탁한 '누르는 일' — 🎙 시키기와 같은 길. 찰스님이 방금 말씀하시거나 누르셨을 때 한 번만. */
    private void mission(CoachJarvis.Msg m) {
        if (hidden) {
            CoachLog.add(s, "자비스", "말풍선의 부탁(누르는 일)이 왔지만 숨어 있는 때라 하지 않음");
            if (page != null) page.js(CoachJarvis.missionJs(s.money() ? "money" : hold || hand ? "not_front" : "busy"), null);
            return;
        }
        String no = CoachJarvis.mission(m, SystemClock.elapsedRealtime(), userAt);
        if (s.mission(m, no, 0)) {
            userAt = 0;
            if (typing) release();
            fold(); // 단추를 가리지 않게 접는다 (누르는 동안은 아예 숨고, 끝나면 접힌 채로 다시 보인다)
        } else if (page != null) page.js(CoachJarvis.missionJs(s.missionNo), null);
    }

    /** 연 앱이 보이게 윗줄만 남긴다. */
    private void fold() {
        if (card()) page.js(CoachJarvis.floatJs(0, true), null);
    }

    @Override
    public void link(String url) {
        if (up && !hidden && go.link(url)) fold();
    }

    private boolean start(Intent i) {
        if (typing) release();
        try {
            s.startActivity(i);
            return true;
        } catch (RuntimeException e) { // 열 앱이 없음·막힘
            return false;
        }
    }

    private void toast(String t) {
        Toast.makeText(s, t, Toast.LENGTH_SHORT).show();
    }

    // ---------- 앞에 창이 있어야 되는 일 (CoachFloatActivity) ----------

    private boolean helper() {
        try {
            s.startActivity(new Intent(s, CoachFloatActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION));
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    @Override
    public void locate(String id, long ms) {
        if (!up) return;
        places.put(id, ms);
        if (!helper()) for (String x : new ArrayList<>(places.keySet())) located(x, LocationOnce.err("unavailable"));
    }

    Map<String, Long> places() {
        return places;
    }

    void located(String id, JSONObject r) {
        if (places.remove(id) == null || page == null) return;
        CoachLog.add(s, "자비스", "위치 — " + (r.has("lat") ? "한 번 잼" : r.optString("error", "?"))); // 어디인지는 적지 않는다
        page.place(id, r);
    }

    @Override
    public boolean files(ValueCallback<Uri[]> cb, WebChromeClient.FileChooserParams p) {
        files(null);
        fileCall = cb;
        fileMany = p.getMode() == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE;
        if (!up || !helper()) files(null);
        return true;
    }

    /** 0 = 고를 것 없음, 1 = 하나, 2 = 여럿. */
    int wantFiles() {
        return fileCall == null ? 0 : fileMany ? 2 : 1;
    }

    void files(Uri[] got) {
        ValueCallback<Uri[]> c = fileCall;
        fileCall = null;
        if (c != null) c.onReceiveValue(got);
    }

    // ---------- 듣기 ----------

    private void listen() {
        if (!up || !waiting.isEmpty()) return;
        hearing = true;
        heard = "";
        sync(); // 소리부터 멈추고 듣는다
        pillFix.setVisibility(View.GONE);
        if (!cardUp) pill("자비스가 듣는 중…", false, false);
        tellHeard();
        if (!helper()) deaf(SpeechRecognizer.ERROR_CLIENT);
    }

    boolean hearing() {
        return hearing;
    }

    void words(String text, boolean more) {
        if (!up || !hearing) return;
        heard = text;
        if (!cardUp) pill(text + (more ? " …" : ""), true, true);
        tellHeard();
    }

    void ask(String t) {
        hearing = false;
        String said = t == null ? "" : t.trim();
        if (!up) return;
        if (said.isEmpty()) {
            deaf(0);
            return;
        }
        userAt = SystemClock.elapsedRealtime();
        sync();
        CoachLog.add(s, "자비스", "말씀을 들음 (" + said.length() + "자, 창이 뜬 지 " + (SystemClock.elapsedRealtime() - openedAt) / 1000 + "초)");
        waiting = said;
        CoachPrivate.heard(said, System.currentTimeMillis());
        waitingAt = SystemClock.elapsedRealtime();
        if (!broken.isEmpty()) {
            showBroken();
            return;
        }
        if (!cardUp) pill("▶ " + said, true, false);
        flush();
    }

    /** 마이크를 기다리는 중 (허락 창이 떠 있음). */
    void micAsk() {
        if (up && !cardUp) pill("마이크를 허용하면 바로 들어요", false, false);
    }

    void deaf(int error) {
        hearing = false;
        if (!up) return;
        sync();
        tellHeard(); // coachHear({on:false})
        boolean quiet = error == 0 || error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT;
        CoachLog.add(s, "자비스", quiet ? "말씀이 없었음" : "듣지 못함 (" + error + ")");
        if (!broken.isEmpty()) showBroken();
        else if (!cardUp) pill(quiet ? "못 알아들었어요 — 🗣 를 눌러 다시 말씀해 주세요" : "듣지 못했어요 (" + error + ") — 🗣 를 눌러 다시", false, false);
        else toast(quiet ? "못 알아들었어요 — 마이크를 눌러 다시 말씀해 주세요" : "듣지 못했어요 (" + error + ")");
    }

    // ---------- 막대 (화면이 뜨기 전 · 못 들었을 때 · 안 열릴 때) ----------

    private void buildPill() {
        pill = new LinearLayout(s);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        pill.setPadding(dp(16), dp(10), dp(8), dp(10));
        pill.setElevation(dp(4));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.WHITE);
        bg.setCornerRadius(dp(26));
        bg.setStroke(dp(2), VIOLET);
        pill.setBackground(bg);
        TextView mic = small("🗣", v -> {
            if (!CoachFloatActivity.finishEar() && !hearing && broken.isEmpty() && waiting.isEmpty()) listen();
        });
        mic.setContentDescription("자비스에게 말하기");
        pill.addView(mic);
        pillText = new TextView(s);
        pillText.setTextSize(15);
        pillText.setMaxLines(4);
        pillText.setEllipsize(TextUtils.TruncateAt.START);
        pillText.setPadding(dp(6), 0, dp(6), 0);
        pill.addView(pillText, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        pillGo = small("▶", v -> CoachFloatActivity.finishEar());
        pillGo.setContentDescription("바로 묻기");
        pillGo.setTextColor(VIOLET);
        pill.addView(pillGo);
        pillFix = small("다시", null);
        pillFix.setTextColor(VIOLET);
        pillFix.setPadding(dp(8), 0, dp(8), 0);
        pillFix.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44)));
        pillFix.setVisibility(View.GONE);
        pill.addView(pillFix);
        TextView x = small("✕", v -> close());
        x.setContentDescription("닫기");
        pill.addView(x);
        FrameLayout.LayoutParams l = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        l.setMargins(dp(8), dp(8), dp(8), dp(8));
        root.addView(pill, l);
    }

    private TextView small(String t, View.OnClickListener l) {
        TextView v = new TextView(s);
        v.setText(t);
        v.setTextSize(16);
        v.setTextColor(GRAY);
        v.setGravity(Gravity.CENTER);
        v.setOnClickListener(l);
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(44), dp(44)));
        return v;
    }

    private void pill(String text, boolean dark, boolean goOn) {
        pillText.setText(text);
        pillText.setTextColor(dark ? INK : GRAY);
        pillGo.setVisibility(goOn ? View.VISIBLE : View.GONE);
        pill.setVisibility(View.VISIBLE);
        layout();
    }
}
