package app.jarvis.urlapp;

// 1.56 자비스에게 묻기 창 (찰스님: 자비스 앱을 열지 않고, 코치에게 말하면 자비스의 답을 코치가 말풍선으로 그대로).
//  - 얼굴 두 번 누르기 또는 [🗣 자비스에게 묻기] → 이 투명한 창이 뜨고 바로 듣는다. 답은 PC 자비스의 /coach 화면이 그린다.
//  - 화면(/coach)이 뜨기 전에는 아래 작은 막대가 '듣는 중…'과 들은 말을 보인다. 듣기는 화면이 뜨기를 기다리지 않는다.
//  - 들은 말은 그대로 넘긴다. 보고 계신 화면은 읽지도 보내지도 않는다. 금융 앱 위에서는 CoachService 가 이 창을 띄우지 않는다.
//  - 🎙 시키기 창(CoachAskActivity)과는 따로다: 작업 묶음(taskAffinity)도 달라서 서로 덮거나 불러내지 않는다.

import android.Manifest;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.util.ArrayList;

public class CoachJarvisActivity extends Activity implements CoachJarvisWeb.Page {
    private static final int REQ_VOICE = 71, REQ_MIC = 72, REQ_FILES = 73, REQ_LOC = 74;
    private static final int INK = Color.rgb(15, 23, 42), GRAY = Color.rgb(100, 116, 139), VIOLET = Color.rgb(124, 58, 237);
    private static final long SLOW_MS = 15_000, RESEND_MS = 300_000;

    private FrameLayout root;
    private CoachJarvisWeb page;
    private String origin = "", path = "";
    private LinearLayout pill;
    private TextView pillText, pillGo, pillFix;
    private SpeechRecognizer sr;
    private CoachTurn.Session turn;
    private boolean micAsked, away, shown; // away = 우리가 연 다른 창(링크·로그인·허용 창)에 가 있음
    private boolean cardUp;                // 자비스 화면이 말을 받을 수 있음 → 아래 막대는 숨긴다
    private boolean hearing;
    private String heard = "", waiting = ""; // waiting = 다 들었지만 아직 화면에 못 넘긴 말
    private long waitingAt, openedAt;
    private int turnNo;
    static volatile boolean ears; // 1.69 이 창이 말씀을 듣는 중
    private String broken = "";
    private ValueCallback<Uri[]> fileCallback;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        openedAt = SystemClock.elapsedRealtime();
        root = new FrameLayout(this);
        root.setOnClickListener(v -> close());
        setContentView(root);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        root.setOnApplyWindowInsetsListener((v, in) -> { // 안드로이드 15+ 는 창이 저절로 줄지 않는다 → 키보드만큼 직접 비운다
            int l, t, r, m;
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets i = in.getInsets(WindowInsets.Type.ime() | WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                l = i.left;
                t = i.top;
                r = i.right;
                m = i.bottom;
            } else {
                l = in.getSystemWindowInsetLeft();
                t = in.getSystemWindowInsetTop();
                r = in.getSystemWindowInsetRight();
                m = in.getSystemWindowInsetBottom();
            }
            if (v.getPaddingLeft() != l || v.getPaddingTop() != t || v.getPaddingRight() != r || v.getPaddingBottom() != m) v.setPadding(l, t, r, m);
            return in;
        });
        JSONObject cfg = CoachApi.config(this);
        origin = cfg == null ? "" : cfg.optString("_origin", "");
        path = CoachService.jarvisPath(this);
        if (origin.isEmpty() || path.isEmpty() || CoachService.instance == null) {
            Toast.makeText(this, "자비스에게 묻기를 쓸 수 없어요 — 코치 앱에서 서버 상태를 봐 주세요", Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        buildPill();
        listen(); // 듣기는 화면이 뜨기를 기다리지 않는다
        load();
    }

    @Override
    protected void onNewIntent(Intent i) { // 창이 떠 있는데 또 부르면: 답은 그대로 두고 다시 듣는다
        super.onNewIntent(i);
        setIntent(i);
        if (pill == null) return;
        if (page == null || !page.failed.isEmpty()) load();
        listen();
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    // ---------- 자비스 화면 ----------

    private void load() {
        broken = "";
        cardUp = false;
        boolean dark = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        try {
            CoachJarvisWeb was = page;
            page = CoachJarvisWeb.open(this, this, origin, path, CoachJarvis.url(origin, path, dark, blur()));
            if (was != null && was != page) was.leave(this);
        } catch (RuntimeException e) { // 웹 화면 구성 요소를 쓸 수 없는 때 (업데이트 중 등)
            page = null;
            failed(e.getClass().getSimpleName());
            return;
        }
        root.addView(page.web, 0, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        page.web.setVisibility(View.VISIBLE);
        if (page.loaded) loaded(); // 살려 둔 화면
    }

    /** 뒤 화면을 흐리게 할 수 있는 폰이면 흐리게. */
    private boolean blur() {
        if (Build.VERSION.SDK_INT < 31) return false;
        try {
            WindowManager wm = getSystemService(WindowManager.class);
            if (wm == null || !wm.isCrossWindowBlurEnabled()) return false;
            WindowManager.LayoutParams lp = getWindow().getAttributes();
            lp.flags |= WindowManager.LayoutParams.FLAG_BLUR_BEHIND;
            lp.setBlurBehindRadius(dp(12));
            getWindow().setAttributes(lp);
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    private long userAt; // 1.59 찰스님이 마지막으로 말씀하시거나 누르신 때

    /** 1.59 말씀하시는 동안·창이 가려진 동안은 소리도 멈춘다. */
    private void hush() {
        if (page != null) page.quiet(hearing || !shown);
    }

    @Override
    public boolean dispatchTouchEvent(android.view.MotionEvent e) {
        if (e.getActionMasked() == android.view.MotionEvent.ACTION_DOWN) userAt = SystemClock.elapsedRealtime();
        return super.dispatchTouchEvent(e);
    }

    @Override
    public boolean dispatchKeyEvent(android.view.KeyEvent e) {
        userAt = SystemClock.elapsedRealtime();
        return super.dispatchKeyEvent(e);
    }

    @Override
    public void loaded() {
        hush();
        tellHeard();
        flush();
    }

    @Override
    public void failed(String kind) {
        broken = kind;
        cardUp = false;
        CoachLog.add(this, "자비스", "답 화면이 안 열림 — " + kind);
        if (page != null) page.web.setVisibility(View.INVISIBLE); // 서버의 오류 글 대신 우리 말로
        if (turn == null) showBroken(); // 듣는 중이면 말씀은 끝까지 듣고
    }

    private void showBroken() {
        String said = waiting.isEmpty() ? "" : "\n들은 말: " + CoachPolicy.cut(waiting, 60);
        boolean login = broken.equals("login"), gone = broken.equals("gone");
        pill(CoachJarvis.why(broken) + said, true, false);
        pillFix.setText(login ? "🔑 로그인" : gone ? "자비스 앱" : "다시");
        pillFix.setVisibility(View.VISIBLE);
        pillFix.setOnClickListener(v -> {
            if (login) go(new Intent(this, MainActivity.class));
            else if (gone) openJarvis("/");
            else retry();
        });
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

    /** 듣는 중인 것을 카드에. 화면이 아직이면 아래 막대가 보여 준다. */
    private void tellHeard() {
        if (page == null || !broken.isEmpty()) return;
        page.js(CoachJarvis.hearJs(hearing, heard), r -> {
            if ("\"1\"".equals(r)) card();
        });
    }

    private void card() {
        if (cardUp || !broken.isEmpty() || !waiting.isEmpty()) return;
        cardUp = true;
        pill.setVisibility(View.GONE);
    }

    private final Runnable again = this::flush;

    /** 다 들은 말을 화면에 넘긴다. 화면이 아직이면 조금 뒤 다시, 한 번 넘긴 말은 다시 보내지 않는다. */
    private void flush() {
        root.removeCallbacks(again);
        if (waiting.isEmpty() || page == null || !broken.isEmpty() || isFinishing()) return;
        if (SystemClock.elapsedRealtime() - waitingAt > SLOW_MS) {
            failed("slow");
            page.failed = "slow"; // 다시 누르면 새로 연다
            return;
        }
        if (!page.loaded) {
            root.postDelayed(again, 150);
            return;
        }
        String said = waiting;
        waiting = ""; // 답을 기다리는 사이 또 보내지 않게 먼저 비운다
        page.js(CoachJarvis.hearJs(false, ""), null);
        page.js(CoachJarvis.askJs(said, false), r -> { // 코치의 🔊 는 누를 때만이라 스스로 읽지 않는다
            if ("\"0\"".equals(r) && waiting.isEmpty()) { // 화면이 아직 준비 전 — 넘어가지 않았으니 다시
                waiting = said;
                root.postDelayed(again, 200);
                return;
            }
            boolean ok = "\"1\"".equals(r);
            CoachLog.add(this, "자비스", (ok ? "물음 넘김 (" : "⚠ 물음을 화면이 받다가 멈춤 (") + said.length() + "자)");
            if (ok) card();
            else {
                pill("자비스 화면이 말을 받다가 멈췄어요. 들은 말: " + CoachPolicy.cut(said, 60), true, false);
            }
        });
    }

    @Override
    public void said(CoachJarvis.Msg m) {
        switch (m.type) {
            case "ready":
                tellHeard();
                flush();
                break;
            case "done":
                CoachLog.add(this, "자비스", m.ok ? "답 끝" : "답을 못 함 — " + CoachPolicy.cut(m.value, 60));
                break;
            case "mic":
                if (shown) listen(); // 보이지 않는 화면이 마이크를 켜지 못하게
                break;
            case "mic_stop":
                if (turn != null && !turn.text().isEmpty()) turn.stop(SystemClock.elapsedRealtime());
                else {
                    stopListening();
                    tellHeard();
                }
                break;
            case "open":
                if (shown) openJarvis(m.value);
                break;
            case "url":
                if (shown) out().url(m);
                break;
            case "mission": // 1.59 누르는 일: 창을 닫고 🎙 시키기와 같은 길로 (화면은 10분 살아 있어 다시 부르면 이어진다)
                CoachService s = CoachService.instance;
                if (shown && s != null && s.mission(m, CoachJarvis.mission(m, SystemClock.elapsedRealtime(), userAt), 900)) {
                    userAt = 0;
                    close();
                } else if (page != null) page.js(CoachJarvis.missionJs(!shown ? "not_front" : s == null ? "off" : s.missionNo), null);
                break;
            case "close":
                close();
                break;
            default: // asked · state: 화면이 스스로 보여 준다
        }
    }

    // ---------- 다른 앱으로 ----------

    private boolean go(Intent i) {
        try {
            away = true;
            startActivity(i);
            return true;
        } catch (ActivityNotFoundException | SecurityException e) {
            away = false;
            return false;
        }
    }

    private CoachJarvisGo out() {
        return new CoachJarvisGo(this, origin, this::go);
    }

    /** 자비스 앱에서 이어 보기. 자비스 앱이 없으면 코치 안의 자비스 화면에서. */
    private void openJarvis(String p) {
        out().jarvis(p);
    }

    @Override
    public void link(String url) {
        if (shown) out().link(url);
    }

    // ---------- 1.58 위치 (화면이 물을 때 한 번만) ----------

    private final java.util.Map<String, Long> places = new java.util.LinkedHashMap<>(); // 허락을 기다리는 물음
    private boolean locAsked;

    @Override
    public void locate(String id, long ms) {
        if (page == null) return;
        if (!shown) {
            page.place(id, LocationOnce.err("background"));
            return;
        }
        if (LocationOnce.granted(this)) {
            measure(id, ms);
            return;
        }
        if (locAsked && places.isEmpty() || Build.VERSION.SDK_INT < 23) {
            page.place(id, LocationOnce.err("permission"));
            return;
        }
        places.put(id, ms);
        if (locAsked) return; // 허락 창이 떠 있다
        locAsked = away = true;
        requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION}, REQ_LOC);
    }

    private void measure(String id, long ms) {
        LocationOnce.get(this, ms, LocationOnce.FRESH_MS, r -> {
            if (page != null) page.place(id, r);
            if ("off".equals(r.optString("error")) && shown) {
                away = true;
                CoachFloatActivity.off(this);
            }
        });
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    @Override
    public boolean files(ValueCallback<Uri[]> cb, WebChromeClient.FileChooserParams p) {
        if (fileCallback != null) fileCallback.onReceiveValue(null);
        fileCallback = cb;
        Intent i = new Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
                .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, p.getMode() == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE);
        try {
            away = true;
            startActivityForResult(Intent.createChooser(i, null), REQ_FILES);
        } catch (ActivityNotFoundException e) {
            away = false;
            fileCallback = null;
            cb.onReceiveValue(null);
        }
        return true;
    }

    // ---------- 아래 막대 (화면이 뜨기 전 · 못 들었을 때 · 안 열릴 때) ----------

    private void buildPill() {
        pill = new LinearLayout(this);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        pill.setPadding(dp(16), dp(10), dp(8), dp(10));
        pill.setClickable(true);
        pill.setElevation(dp(10));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.WHITE);
        bg.setCornerRadius(dp(26));
        bg.setStroke(dp(2), VIOLET);
        pill.setBackground(bg);
        TextView mic = small("🗣", v -> {
            if (turn != null && !turn.text().isEmpty()) turn.stop(SystemClock.elapsedRealtime());
            else if (broken.isEmpty() && waiting.isEmpty()) listen();
        });
        mic.setContentDescription("자비스에게 말하기");
        pill.addView(mic);
        pillText = new TextView(this);
        pillText.setTextSize(15);
        pillText.setMaxLines(4);
        pillText.setEllipsize(TextUtils.TruncateAt.START);
        pillText.setPadding(dp(6), 0, dp(6), 0);
        pill.addView(pillText, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        pillGo = small("▶", v -> {
            if (turn != null) turn.stop(SystemClock.elapsedRealtime());
        });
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
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        lp.setMargins(dp(16), 0, dp(16), dp(20));
        root.addView(pill, lp);
    }

    private TextView small(String t, View.OnClickListener l) {
        TextView v = new TextView(this);
        v.setText(t);
        v.setTextSize(16);
        v.setTextColor(GRAY);
        v.setGravity(Gravity.CENTER);
        v.setOnClickListener(l);
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(44), dp(44)));
        return v;
    }

    private void pill(String text, boolean dark, boolean go) {
        pillText.setText(text);
        pillText.setTextColor(dark ? INK : GRAY);
        pillGo.setVisibility(go ? View.VISIBLE : View.GONE);
        pill.setVisibility(View.VISIBLE);
    }

    // ---------- 듣기 (🎙 시키기와 같은 방법: CoachTurn 이 말이 끝날 때까지 이어 듣는다) ----------

    private boolean micGranted() {
        return Build.VERSION.SDK_INT < 23 || checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
    }

    private void listen() {
        if (isFinishing() || !waiting.isEmpty()) return;
        if (!micGranted()) {
            if (!micAsked && Build.VERSION.SDK_INT >= 23) {
                micAsked = true;
                away = true;
                pill("마이크를 허용하면 바로 들어요", false, false);
                requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC);
            } else googleDialog();
            return;
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            googleDialog();
            return;
        }
        stopListening();
        pillFix.setVisibility(View.GONE);
        hearing = ears = true;
        heard = "";
        hush();
        if (!cardUp) pill("자비스가 듣는 중…", false, false);
        tellHeard();
        long now = SystemClock.elapsedRealtime();
        final int no = ++turnNo;
        turn = new CoachTurn.Session(false, CoachService.turnPace(this), new CoachTurn.Mic() {
            @Override
            public void start(boolean fresh) {
                if (no == turnNo) openMic(fresh, no);
            }

            @Override
            public void finish() {
                if (sr != null) sr.stopListening();
            }
        }, new Heard(), now);
        turn.begin(now);
        if (turn != null) root.postDelayed(tick, 100);
    }

    private void openMic(boolean fresh, int no) {
        if (fresh) killMic();
        try {
            if (sr == null) {
                CoachService.hushStop(); // 1.70 읽는 동안 듣던 마이크를 먼저 놓는다
                sr = SpeechRecognizer.createSpeechRecognizer(this);
                sr.setRecognitionListener(new Listener(no));
            }
            sr.startListening(new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ko-KR")
                    .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                    .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, Voice.SILENCE_MS)
                    .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, Voice.POSSIBLY_SILENCE_MS)
                    .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, Voice.MIN_LENGTH_MS)
                    .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, getPackageName()));
        } catch (RuntimeException e) {
            root.post(() -> {
                if (no != turnNo || turn == null) return;
                String had = turn.text();
                if (had.isEmpty()) googleDialog();
                else new Heard().done(had, "");
            });
        }
    }

    private void killMic() {
        if (sr == null) return;
        try {
            sr.cancel();
            sr.destroy();
        } catch (RuntimeException ignored) {
            // 이미 닫힘
        }
        sr = null;
    }

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            CoachTurn.Session s = turn;
            if (s == null) return;
            s.tick(SystemClock.elapsedRealtime());
            if (turn == s) root.postDelayed(this, 100);
        }
    };

    private void stopListening() {
        ears = false;
        turnNo++; // 늦게 오는 알림은 버린다
        hearing = false;
        hush();
        if (turn != null) turn.close();
        turn = null;
        root.removeCallbacks(tick);
        killMic();
    }

    private final class Listener implements RecognitionListener {
        private final int no;

        Listener(int no) {
            this.no = no;
        }

        private CoachTurn.Session s() {
            return no == turnNo ? turn : null;
        }

        @Override
        public void onReadyForSpeech(Bundle params) {
            // 막대가 이미 보인다
        }

        @Override
        public void onBeginningOfSpeech() {
            // CoachTurn 이 소리 크기로 안다
        }

        @Override
        public void onRmsChanged(float rms) {
            if (s() != null) s().level(rms, SystemClock.elapsedRealtime());
        }

        @Override
        public void onBufferReceived(byte[] buffer) {
            // 쓰지 않음
        }

        @Override
        public void onEndOfSpeech() {
            // 끝인지는 CoachTurn 이 정한다
        }

        @Override
        public void onError(int error) {
            if (s() == null) return;
            if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                googleDialog();
                return;
            }
            int kind = error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT ? CoachTurn.QUIET
                    : error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY || error == SpeechRecognizer.ERROR_CLIENT || error == 11 ? CoachTurn.BUSY : CoachTurn.FATAL;
            s().error(kind, error, SystemClock.elapsedRealtime());
        }

        @Override
        public void onResults(Bundle results) {
            if (s() != null) s().result(first(results), SystemClock.elapsedRealtime());
        }

        @Override
        public void onPartialResults(Bundle partial) {
            if (s() != null) s().partial(first(partial), SystemClock.elapsedRealtime());
        }

        @Override
        public void onEvent(int eventType, Bundle params) {
            // 쓰지 않음
        }
    }

    private static String first(Bundle b) {
        ArrayList<String> r = b == null ? null : b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        return r == null || r.isEmpty() || r.get(0) == null ? "" : r.get(0).trim();
    }

    private final class Heard implements CoachTurn.Out {
        @Override
        public void show(String text, boolean more) {
            heard = text;
            if (!cardUp) pill(text + (more ? " …" : ""), true, true);
            tellHeard();
        }

        @Override
        public void done(String t, String note) {
            stopListening();
            ask(t);
        }

        @Override
        public void fail(int error) {
            stopListening();
            tellHeard(); // coachHear({on:false})
            boolean quiet = error == 0 || error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT;
            CoachLog.add(CoachJarvisActivity.this, "자비스", quiet ? "말씀이 없었음" : "듣지 못함 (" + error + ")");
            if (!broken.isEmpty()) showBroken();
            else if (!cardUp) pill(quiet ? "못 알아들었어요 — 🗣 를 눌러 다시 말씀해 주세요" : "듣지 못했어요 (" + error + ") — 🗣 를 눌러 다시", false, false);
            else toast(quiet ? "못 알아들었어요 — 마이크를 눌러 다시 말씀해 주세요" : "듣지 못했어요 (" + error + ")");
        }
    }

    private void ask(String t) {
        String said = t == null ? "" : t.trim();
        if (said.isEmpty()) return;
        userAt = SystemClock.elapsedRealtime();
        CoachLog.add(this, "자비스", "말씀을 들음 (" + said.length() + "자, 창이 뜬 지 " + (SystemClock.elapsedRealtime() - openedAt) / 1000 + "초)");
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

    /** 마이크를 못 쓸 때: 폰의 음성 입력 창으로 (🎙 시키기와 같다). */
    private void googleDialog() {
        stopListening();
        tellHeard();
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ko-KR")
                .putExtra(RecognizerIntent.EXTRA_PROMPT, "자비스에게 물어볼 말을 해 주세요");
        try {
            away = true;
            startActivityForResult(i, REQ_VOICE);
        } catch (ActivityNotFoundException e) {
            away = false;
            pill("이 폰에서 음성 입력을 쓸 수 없어요 — 카드에 글로 써 주세요", false, false);
        }
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] perms, int[] res) {
        super.onRequestPermissionsResult(req, perms, res);
        if (req == REQ_LOC) {
            away = false;
            java.util.Map<String, Long> was = new java.util.LinkedHashMap<>(places);
            places.clear();
            for (java.util.Map.Entry<String, Long> x : was.entrySet()) {
                if (LocationOnce.granted(this)) measure(x.getKey(), x.getValue());
                else if (page != null) page.place(x.getKey(), LocationOnce.err("permission"));
            }
            return;
        }
        if (req != REQ_MIC || pill == null) return;
        away = false;
        if (res.length > 0 && res[0] == PackageManager.PERMISSION_GRANTED) listen();
        else googleDialog();
    }

    @Override
    protected void onActivityResult(int req, int code, Intent data) {
        super.onActivityResult(req, code, data);
        if (req == REQ_FILES && fileCallback != null) {
            Uri[] got = null;
            ClipData c = code != RESULT_OK || data == null ? null : data.getClipData();
            if (c != null && c.getItemCount() > 0) {
                got = new Uri[c.getItemCount()];
                for (int k = 0; k < got.length; k++) got[k] = c.getItemAt(k).getUri();
            } else if (code == RESULT_OK && data != null && data.getData() != null) got = new Uri[]{data.getData()};
            fileCallback.onReceiveValue(got);
            fileCallback = null;
        }
        if (req != REQ_VOICE || pill == null) return;
        ArrayList<String> r = data == null || code != RESULT_OK ? null : data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
        if (r != null && !r.isEmpty() && r.get(0) != null && !r.get(0).trim().isEmpty()) ask(r.get(0));
        else if (!cardUp) pill("못 알아들었어요 — 🗣 를 눌러 다시, 또는 카드에 글로 써 주세요", false, false);
    }

    // ---------- 뜨고 지기 ----------

    private void close() {
        finish();
        overridePendingTransition(0, 0);
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (page != null) page.web.onResume();
    }

    @Override
    protected void onResume() {
        super.onResume();
        shown = true;
        hush();
        CoachService.faceAside(true); // 얼굴이 카드를 가리지 않게
        if (!away) return;
        away = false;
        if (broken.equals("login") && pill != null) { // 로그인하고 돌아오심 → 새로 열고, 방금 물으신 말이면 이어서
            if (SystemClock.elapsedRealtime() - waitingAt > RESEND_MS) waiting = "";
            retry();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        shown = false;
        hush();
        CoachService.faceAside(false);
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (isChangingConfigurations()) return;
        if (root != null && pill != null) stopListening();
        if (page != null) page.web.onPause();
        if (!away && !isFinishing()) finish(); // 홈 키 등으로 떠나시면 창을 남기지 않는다 (화면은 잠깐 살아 있어 다시 부르면 이어진다)
    }

    @Override
    protected void onDestroy() {
        if (root != null && pill != null) {
            stopListening();
            root.removeCallbacks(again);
        }
        if (fileCallback != null) {
            fileCallback.onReceiveValue(null);
            fileCallback = null;
        }
        if (page != null) page.leave(this);
        super.onDestroy();
    }
}
