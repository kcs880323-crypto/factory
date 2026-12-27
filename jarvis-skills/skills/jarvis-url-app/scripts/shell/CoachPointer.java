package app.jarvis.urlapp;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.PermissionRequest;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.SslErrorHandler;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.TextView;

import java.util.UUID;

/**
 * 손동작 포인터의 작은 창과 점 (--hand 로 만든 앱에만. 연락 창구 667d).
 * 자비스 화면 /hand?float=1 을 작은 창에 띄우고, 화면이 알려 주는 자리에 점을 그린다. 누르기·넘기기는 CoachService 가 막을 곳을 보고 한다.
 * 창이 떠 있는 동안이 곧 '카메라 켜짐' 표시라 숨기지 않는다. 닫으면 WebView 를 버려 카메라도 함께 꺼진다.
 * 카메라 그림은 앱이 받지 않고, 손 좌표는 적지도 보내지도 않는다.
 */
final class CoachPointer {
    static final int REQ_CAM = 91;
    private static final long READY_MS = 30_000, TICK_MS = 1_000, OFF_MS = 2_500, OWN_MS = 200, TAG_MS = 1_300; // 처음에는 손 인식 파일을 받느라 늦다

    private final CoachService s;
    private final WindowManager wm;
    private final String token = UUID.randomUUID().toString();
    private String origin = "", path = "", script = "", startNote;

    private Box root;
    private WindowManager.LayoutParams lp, dotLp;
    WebView web;
    View dot;
    private GradientDrawable dotLook;
    private String dotState = "none";
    private HandlerThread thread;
    private Handler work;

    boolean up;
    private boolean ready, asked, camera; // asked = handStart 를 불렀음, camera = 화면이 켜졌다고 알림
    String block = ""; // 카메라를 멈춘 까닭 (빈 글 = 안 막음)
    private long openedAt, seenAt, lookedAt;
    private volatile long ownTill; // 이때까지의 누름은 앱이 대신 누른 것
    private volatile boolean busy;  // 누르는 중이거나 확인 카드를 기다리는 중
    private volatile CoachPoint.Msg move;
    private volatile long touchedAt; // 손가락이 닿은 때 (0 = 아직)
    private final java.util.ArrayDeque<String> keysDone = new java.util.ArrayDeque<>(); // 이미 한 key 번호
    private double lastX = 0.5, lastY = 0.5; // 점이 마지막으로 있던 자리 (글자를 그 옆에)
    TextView tag;

    CoachPointer(CoachService s) {
        this.s = s;
        wm = (WindowManager) s.getSystemService(Context.WINDOW_SERVICE);
    }

    static boolean allowed(Context c) {
        return Build.VERSION.SDK_INT < 23 || c.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED;
    }

    // ---------- 켜고 끄기 ----------

    /** 권한이 없으면 허락 창부터 (찰스님이 직접 허용하신다). */
    void start() {
        if (up) return;
        if (!allowed(s)) {
            try {
                s.startActivity(new Intent(s, CoachCamActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION));
            } catch (RuntimeException e) {
                s.pointerNote("카메라 허락 창을 열 수 없어요. 폰 설정 → 앱 → 자비스 코치 → 권한에서 카메라를 허용해 주세요.");
            }
            return;
        }
        org.json.JSONObject cfg = CoachApi.config(s);
        origin = cfg == null ? "" : cfg.optString("_origin", "");
        path = CoachPoint.PATH;
        if (origin.isEmpty() || wm == null) return;
        ready = asked = camera = busy = false;
        block = "";
        move = null;
        touchedAt = 0;
        keysDone.clear();
        lastX = lastY = 0.5;
        openedAt = seenAt = SystemClock.elapsedRealtime();
        lookedAt = 0;
        try {
            open();
        } catch (RuntimeException e) {
            CoachLog.add(s, "손동작", "창을 못 띄움 — " + e.getClass().getSimpleName());
            up = true;
            close("");
            s.pointerNote("손동작 창을 띄울 수 없어요.");
            return;
        }
        up = true;
        thread = new HandlerThread("coach-point");
        thread.start();
        work = new Handler(thread.getLooper());
        CoachLog.add(s, "손동작", "켬");
        look(true);
        s.main.postDelayed(tick, TICK_MS);
    }

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    private void open() {
        root = new Box(s);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.rgb(15, 23, 42));
        bg.setCornerRadius(dp(16));
        root.setBackground(bg);
        root.setClipToOutline(true);
        root.setElevation(dp(8));
        web = new WebView(s);
        web.setBackgroundColor(Color.TRANSPARENT);
        WebSettings w = web.getSettings();
        w.setJavaScriptEnabled(true);
        w.setDomStorageEnabled(true);
        w.setAllowFileAccess(false);
        w.setAllowContentAccess(false);
        w.setGeolocationEnabled(false);
        w.setMediaPlaybackRequiresUserGesture(false); // 카메라 그림이 누르지 않아도 흐르게 (소리는 없음)
        w.setSupportMultipleWindows(false);
        CookieManager.getInstance().setAcceptCookie(true);
        web.addJavascriptInterface(new Host(), CoachJarvis.RAW);
        script = CoachJarvis.hostJs(origin, token);
        startNote = DocStart.add(web, script, new String[]{CoachJarvis.bare(origin)});
        web.setWebViewClient(new Client());
        web.setWebChromeClient(new Chrome());
        root.addView(web, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        lp = new WindowManager.LayoutParams(dp(CoachPoint.WIDTH), dp(CoachPoint.HEIGHT), WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL | WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED, PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.setTitle("자비스 손동작 (카메라 켜짐)");
        int[] z = s.screen();
        SharedPreferences p = CoachService.prefs(s);
        lp.x = keep(p.getInt("point_x", (z[0] - lp.width) / 2), z[0] - lp.width);
        lp.y = keep(p.getInt("point_y", dp(32)), z[1] - lp.height);
        wm.addView(root, lp);
        String u = CoachJarvis.url(origin, path, (s.getResources().getConfiguration().uiMode & android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES, false);
        web.loadUrl(u.replace(CoachJarvis.CAN, ""));
    }

    /** 창을 닫는다 = WebView 를 버린다 = 카메라가 꺼진다. */
    void close(String why) {
        if (!up) return;
        up = false;
        s.main.removeCallbacks(tick);
        s.main.removeCallbacks(off);
        s.main.removeCallbacks(draw);
        noDot();
        noTag();
        if (web != null) {
            js(CoachPoint.call("handStop", ""));
            try {
                if (root != null) root.removeView(web);
                web.destroy();
            } catch (RuntimeException ignored) {
                // 이미 죽은 화면
            }
        }
        web = null;
        if (root != null) try {
            wm.removeView(root);
        } catch (RuntimeException ignored) {
            // 이미 사라짐
        }
        root = null;
        move = null;
        if (thread != null) thread.quitSafely();
        thread = null;
        work = null;
        CoachLog.add(s, "손동작", "끔" + (why.isEmpty() ? "" : " — " + why));
        s.pointerOff();
    }

    private final Runnable off = () -> close("화면이 끔");

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (!up) return;
            long now = SystemClock.elapsedRealtime();
            if (!ready && now - openedAt > READY_MS) {
                fail("자비스 PC 에서 손동작 화면이 열리지 않아요.");
                return;
            }
            if (camera && block.isEmpty() && now - seenAt > CoachPoint.LOST_MS) {
                close("손이 2분 동안 안 보임");
                return;
            }
            avoid();
            look(now - lookedAt > 3 * TICK_MS);
            s.main.postDelayed(this, TICK_MS);
        }
    };

    private void fail(String why) {
        close(why);
        s.pointerNote(why);
    }

    // ---------- 막을 화면 ----------

    /** 화면이 바뀜. pkg = 막 앞에 온 앱 (모르면 null): 금융 앱이면 훑어보기를 기다리지 않고 바로 멈춘다. */
    void changed(String pkg) {
        if (!up) return;
        if (pkg != null && !CoachPoint.block(pkg, s.label(pkg), false).isEmpty()) blocked(CoachPoint.block(pkg, s.label(pkg), false));
        look(pkg != null || SystemClock.elapsedRealtime() - lookedAt > 400);
    }

    private void look(boolean due) {
        Handler h = work;
        if (!due || h == null) return;
        lookedAt = SystemClock.elapsedRealtime();
        h.removeCallbacks(scan); // 확인 카드를 기다리는 동안은 줄이 막혀 있어 아래 tick 이 다시 부른다
        h.post(scan);
    }

    private final Runnable scan = this::scanNow;

    private void scanNow() {
        String b = s.pointBlock();
        s.main.post(() -> blocked(b));
    }

    private void blocked(String why) {
        if (!up || why.equals(block)) return;
        boolean was = !block.isEmpty();
        block = why;
        if (!why.isEmpty()) {
            noDot();
            noTag();
            if (!was) CoachLog.add(s, "손동작", why + " → 카메라 멈춤");
        }
        if (!ready) return;
        if (!asked) {
            if (why.isEmpty()) begin();
            return;
        }
        seenAt = SystemClock.elapsedRealtime();
        js(CoachPoint.blockJs(why));
    }

    /** 막을 화면이 아닐 때만 카메라를 켠다. */
    private void begin() {
        asked = true;
        seenAt = SystemClock.elapsedRealtime();
        js(CoachPoint.call("handStart", "{keys:true}")); // 1.62 홈·뒤로·최근 앱도 받는다 (모르는 화면은 그냥 넘긴다)
    }

    // ---------- 화면이 한 말 ----------

    private final class Host {
        @JavascriptInterface
        public void post(String key, String json) {
            if (!token.equals(key)) return;
            CoachPoint.Msg m = CoachPoint.read(json);
            if (m == null) return;
            m.cameAt = SystemClock.elapsedRealtime();
            if (m.type.equals("move")) { // 잦으므로 마지막 자리만
                boolean first = move == null;
                move = m;
                if (first) s.main.post(draw);
                return;
            }
            s.main.post(() -> said(m));
        }
    }

    void said(CoachPoint.Msg m) {
        if (!up) return;
        switch (m.type) {
            case "ready":
                if (!m.on) {
                    fail("자비스 PC 에 손동작 파일이 없어요.");
                    return;
                }
                ready = true;
                if (block.isEmpty() && !asked && scanned()) begin();
                break;
            case "hand":
                camera = m.on;
                s.main.removeCallbacks(off);
                if (m.on) {
                    seenAt = SystemClock.elapsedRealtime();
                    keysDone.clear(); // 화면이 번호를 처음부터 다시 셀 수 있다
                    break;
                }
                noDot();
                if (block.isEmpty()) s.main.postDelayed(off, OFF_MS); // 까닭을 읽으실 틈. 막아서 꺼진 것이면 창은 그대로
                break;
            case "key":
                seenAt = SystemClock.elapsedRealtime();
                String n = String.valueOf(m.id);
                if (keysDone.contains(n)) break; // 같은 번호는 한 번만
                keysDone.addLast(n);
                while (keysDone.size() > 40) keysDone.removeFirst();
                act(m);
                break;
            case "tap":
            case "scroll":
                act(m);
                break;
            default:
        }
    }

    /** 막을 화면인지 한 번은 본 뒤에 켠다. */
    private boolean scanned() {
        Handler h = work;
        if (h == null) return false;
        h.post(() -> {
            String b = s.pointBlock();
            s.main.post(() -> {
                blocked(b);
                if (up && ready && !asked && block.isEmpty()) begin();
            });
        });
        return false;
    }

    private void act(CoachPoint.Msg m) {
        Handler h = work;
        boolean tap = m.type.equals("tap"), key = m.type.equals("key");
        String no = !block.isEmpty() ? block + "에서는 쉬어요" : busy || h == null ? "앞의 것을 하는 중이에요" : "";
        if (!no.isEmpty()) {
            if (tap || key) js(CoachPoint.resultJs(m.id, false, "", no));
            return;
        }
        busy = true;
        h.post(() -> {
            String[] name = {""};
            String why;
            try {
                if (key) name[0] = CoachPoint.key(m.name);
                why = key ? s.pointKey(m.name, m.cameAt) : tap ? s.pointPress(m.x, m.y, name) : s.pointSwipe(m.x, m.y, m.dy);
            } catch (RuntimeException e) {
                why = (key ? "하지 못했어요 (" : "누르지 못했어요 (") + e.getClass().getSimpleName() + ")";
            } finally {
                busy = false;
            }
            final String w = why;
            s.main.post(() -> {
                if (!up || !tap && !key) return;
                if (key && w.isEmpty()) tag(name[0]); // 다르게 읽혔을 때 바로 알아보시게 (연락 창구 2517)
                if (key) CoachLog.add(s, "손동작", name[0] + (w.isEmpty() ? "" : " 안 함 — " + w));
                else CoachLog.add(s, "손동작", w.isEmpty() ? "누름" : "안 누름 — " + w); // 자리·단추 이름은 적지 않는다
                js(CoachPoint.resultJs(m.id, w.isEmpty(), name[0], w));
            });
        });
    }

    void js(String code) {
        if (web == null) return;
        try {
            web.evaluateJavascript(code, null);
        } catch (RuntimeException ignored) {
            // 막 닫힘
        }
    }

    // ---------- 점 ----------

    private final Runnable draw = this::drawNow;

    private void drawNow() {
        CoachPoint.Msg m = move;
        move = null;
        if (m == null || !up) return;
        if (m.s.equals("none") || !block.isEmpty()) {
            noDot();
            return;
        }
        seenAt = SystemClock.elapsedRealtime();
        lastX = m.x;
        lastY = m.y;
        int[] z = s.screen();
        int size = dp(30);
        if (dot == null) {
            dot = new View(s);
            dotLook = new GradientDrawable();
            dotLook.setShape(GradientDrawable.OVAL);
            dot.setBackground(dotLook);
            dotLp = new WindowManager.LayoutParams(size, size, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS, PixelFormat.TRANSLUCENT);
            dotLp.gravity = Gravity.TOP | Gravity.START;
            if (Build.VERSION.SDK_INT >= 30) {
                dotLp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
                dotLp.setFitInsetsTypes(0); // 화면 전체의 0~1 과 같은 자리
            }
            dotState = "";
        }
        if (!m.s.equals(dotState)) {
            dotState = m.s;
            boolean pinch = m.s.equals("pinch"), scroll = m.s.equals("scroll");
            dotLook.setColor(pinch ? Color.argb(235, 37, 99, 235) : scroll ? Color.argb(150, 22, 163, 74) : Color.argb(120, 37, 99, 235));
            dotLook.setStroke(dp(pinch ? 5 : 3), Color.WHITE);
            dot.setAlpha(m.s.equals("pause") ? 0.35f : 1f);
        }
        dotLp.x = CoachPoint.px(m.x, z[0]) - size / 2;
        dotLp.y = CoachPoint.px(m.y, z[1]) - size / 2;
        try {
            if (dot.getParent() == null) wm.addView(dot, dotLp);
            else wm.updateViewLayout(dot, dotLp);
        } catch (RuntimeException ignored) {
            // 막 사라짐
        }
    }

    private void noDot() {
        if (dot != null && dot.getParent() != null) try {
            wm.removeView(dot);
        } catch (RuntimeException ignored) {
            // 이미 사라짐
        }
        dot = null;
    }

    /** 방금 한 일을 점 옆에 잠깐: 홈 · 뒤로 · 최근 앱. 손가락도 손동작도 막지 않는다. */
    private void tag(String text) {
        noTag();
        if (text.isEmpty() || !block.isEmpty()) return;
        TextView t = new TextView(s);
        t.setText(text);
        t.setTextColor(Color.WHITE);
        t.setTextSize(16);
        t.setTypeface(null, android.graphics.Typeface.BOLD);
        t.setSingleLine();
        t.setPadding(dp(12), dp(6), dp(12), dp(6));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.argb(230, 15, 23, 42));
        bg.setCornerRadius(dp(14));
        t.setBackground(bg);
        t.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
        int w = t.getMeasuredWidth(), h = t.getMeasuredHeight(), gap = dp(22), edge = dp(8);
        int[] z = s.screen();
        int cx = CoachPoint.px(lastX, z[0]), x = cx + gap;
        if (x + w > z[0] - edge) x = cx - gap - w; // 오른쪽에 자리가 없으면 왼쪽에
        int y = keep(CoachPoint.px(lastY, z[1]) - h / 2, z[1] - h);
        x = keep(x, z[0] - w);
        Rect own = at();
        if (own != null && Rect.intersects(own, new Rect(x, y, x + w, y + h))) // '카메라 켜짐' 표시는 가리지 않는다
            y = own.bottom + edge + h <= z[1] ? own.bottom + edge : keep(own.top - edge - h, z[1] - h);
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(w, h, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS, PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.TOP | Gravity.START;
        if (Build.VERSION.SDK_INT >= 30) {
            p.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
            p.setFitInsetsTypes(0);
        }
        p.x = x;
        p.y = y;
        try {
            wm.addView(t, p);
        } catch (RuntimeException e) {
            return; // 글자만 못 보인다
        }
        tag = t;
        s.main.postDelayed(tagOff, TAG_MS);
    }

    private final Runnable tagOff = this::noTag;

    private void noTag() {
        s.main.removeCallbacks(tagOff);
        if (tag != null) try {
            wm.removeView(tag);
        } catch (RuntimeException ignored) {
            // 이미 사라짐
        }
        tag = null;
    }

    // ---------- 창 자리 ----------

    private int dp(float v) {
        return Math.round(v * s.getResources().getDisplayMetrics().density);
    }

    private static int keep(int v, int max) {
        return Math.max(0, Math.min(v, Math.max(0, max)));
    }

    /** 화면을 돌리거나 접고 펴셨다. */
    void turned() {
        if (!up) return;
        int[] z = s.screen();
        moveTo(lp.x, lp.y, z);
    }

    private void moveTo(int x, int y, int[] z) {
        lp.x = keep(x, z[0] - lp.width);
        lp.y = keep(y, z[1] - lp.height);
        try {
            if (root != null) wm.updateViewLayout(root, lp);
        } catch (RuntimeException ignored) {
            // 막 사라짐
        }
    }

    Rect at() {
        return up && lp != null ? new Rect(lp.x, lp.y, lp.x + lp.width, lp.y + lp.height) : null;
    }

    /** 코치의 다른 창이 '카메라 켜짐' 표시를 가리면 가리지 않는 끝으로 옮긴다. */
    void avoid() {
        Rect r = at();
        if (r == null || root == null || root.drag || !s.pointHidden(r)) return;
        int[] z = s.screen();
        for (int y : new int[]{dp(32), z[1] - lp.height - dp(56), (z[1] - lp.height) / 2}) {
            if (s.pointHidden(new Rect(lp.x, y, lp.x + lp.width, y + lp.height))) continue;
            moveTo(lp.x, y, z);
            return;
        }
    }

    /** 이제부터 잠깐은 앱이 대신 누르는 것. */
    void own(long ms) {
        ownTill = SystemClock.elapsedRealtime() + ms + OWN_MS;
    }

    /** 손가락이 화면에 닿음 (앱이 대신 누른 것은 빼고) → 손동작이 물러난다. */
    void touched() {
        if (!up || SystemClock.elapsedRealtime() <= ownTill || s.pressing()) return;
        touchedAt = SystemClock.elapsedRealtime();
        js(CoachPoint.call("handTouched", ""));
    }

    /** 방금 손가락으로 만지셨는지. */
    boolean justTouched() {
        return touchedAt > 0 && SystemClock.elapsedRealtime() - touchedAt < CoachPoint.TOUCH_MS;
    }

    private final class Box extends FrameLayout {
        private float downX, downY;
        private int fromX, fromY;
        boolean drag;

        Box(Context c) {
            super(c);
        }

        @Override
        public boolean dispatchTouchEvent(MotionEvent e) {
            if (e.getActionMasked() == MotionEvent.ACTION_OUTSIDE) {
                touched();
                return true;
            }
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) touched();
            return super.dispatchTouchEvent(e);
        }

        private boolean follow(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = e.getRawX();
                    downY = e.getRawY();
                    fromX = lp.x;
                    fromY = lp.y;
                    drag = false;
                    return false;
                case MotionEvent.ACTION_MOVE:
                    float dx = e.getRawX() - downX, dy = e.getRawY() - downY;
                    if (!drag && Math.hypot(dx, dy) > ViewConfiguration.get(s).getScaledTouchSlop() * 1.5) drag = true;
                    if (drag) moveTo(fromX + (int) dx, fromY + (int) dy, s.screen());
                    return drag;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    boolean was = drag;
                    if (was) CoachService.prefs(s).edit().putInt("point_x", lp.x).putInt("point_y", lp.y).apply();
                    drag = false;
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

    // ---------- 화면(WebView) ----------

    private void host(String u) {
        if (startNote != null && CoachJarvis.page(origin, path, u)) js(script);
    }

    private final class Chrome extends WebChromeClient {
        /** 자비스 화면이 카메라를 달라고 할 때만, 카메라만. (마이크 등 다른 것은 주지 않는다) */
        @Override
        public void onPermissionRequest(PermissionRequest r) {
            boolean cam = false;
            for (String x : r.getResources()) if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(x)) cam = true;
            if (up && cam && asked && block.isEmpty() && allowed(s) && web != null && CoachJarvis.page(origin, path, web.getUrl())
                    && CoachJarvis.same(origin, String.valueOf(r.getOrigin()))) r.grant(new String[]{PermissionRequest.RESOURCE_VIDEO_CAPTURE});
            else r.deny();
        }
    }

    private final class Client extends WebViewClient {
        @Override
        public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
            String u = r.getUrl() == null ? "" : r.getUrl().toString();
            if (CoachJarvis.page(origin, path, u)) return false;
            if (r.isForMainFrame() && !ready) fail(CoachJarvis.same(origin, u) ? "자비스 로그인이 필요해요. 코치 화면에서 로그인해 주세요." : "손동작 화면이 다른 주소로 넘어갔어요.");
            return true; // 다른 곳으로는 가지 않는다
        }

        @Override
        public void onPageStarted(WebView v, String u, android.graphics.Bitmap icon) {
            if (!CoachJarvis.page(origin, path, u) && !"about:blank".equals(u)) {
                v.stopLoading();
                fail("손동작 화면이 다른 주소로 넘어갔어요.");
                return;
            }
            host(u);
        }

        @Override
        public void onPageFinished(WebView v, String u) {
            host(u);
            if (up && v == web && !ready && CoachJarvis.page(origin, path, u)) login(v, 2);
        }

        /** 로그인 전에는 같은 주소가 로그인 화면을 200 으로 준다: 손동작 함수가 없으면 30초를 기다리지 않고 알린다 (연락 창구 2fce). */
        private void login(WebView v, int left) {
            v.evaluateJavascript("typeof window.handStart", r -> {
                if (!up || v != web || ready || !"\"undefined\"".equals(r)) return;
                if (left > 0) s.main.postDelayed(() -> {
                    if (up && v == web && !ready) login(v, left - 1);
                }, 700);
                else fail("자비스에 먼저 로그인해 주세요. '자비스 코치' 앱을 열면 로그인할 수 있어요.");
            });
        }

        @Override
        public void onReceivedHttpError(WebView v, WebResourceRequest r, WebResourceResponse e) {
            if (!r.isForMainFrame() || !up) return;
            int c = e.getStatusCode();
            if (c == 404) CoachService.handSeen(s, false);
            fail(c == 404 ? "손동작은 지금 꺼져 있어요 (자비스 PC)." : c == 401 ? "자비스 로그인이 필요해요. 코치 화면에서 로그인해 주세요." : "손동작 화면을 열지 못했어요 (HTTP " + c + ").");
        }

        @Override
        public void onReceivedError(WebView v, WebResourceRequest r, WebResourceError e) {
            if (r.isForMainFrame() && up) fail("자비스 PC 에 닿지 않아요.");
        }

        @Override
        public void onReceivedSslError(WebView v, SslErrorHandler h, android.net.http.SslError e) {
            h.cancel();
            if (up) fail("보안 연결 오류라 열지 않았어요.");
        }

        @Override
        public boolean onRenderProcessGone(WebView v, RenderProcessGoneDetail d) {
            if (up && v == web) fail("손동작 화면이 멈춰서 껐어요.");
            return true;
        }
    }
}
