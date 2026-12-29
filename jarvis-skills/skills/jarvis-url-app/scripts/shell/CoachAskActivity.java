package app.jarvis.urlapp;

// 모바일 라이브 코치의 [🎙 시키기] 창.
// 1.6 (찰스님 "말로 시킬 때 구글이 크게 안 나오게 — 하이 빅스비처럼 아래 '듣는 중'만"): 얼굴의 🎙 시키기를 누르면
//   화면 아래에 작은 '듣는 중…' 막대만 뜨고(앱 안에서 SpeechRecognizer 로 직접 듣는다 — 마이크 권한, 처음 한 번 묻는다),
//   말하는 동안 글자가 막대에 보이고, 말이 끝나면 바로 시킨다. 뒤의 화면은 어둡게 하지 않는다.
//   마이크 권한을 거절했거나 음성 인식 서비스가 없으면 예전처럼 폰의 음성 입력 창(구글)으로 듣는다.
//   막대의 ⌨ 는 글로 쓰는 창(예전 창), ✕ 나 바깥을 누르면 닫힌다.
// 1.40 (찰스님 "말하고있으면 중간에 말을 끊어버려"): 폰 인식기가 잠깐 조용하다고 끝내도 바로 시키지 않고, 말끝을 보고 더 기다리며 이어 듣는다 (CoachTurn).
//   다 말했으면 ▶(또는 🎙)로 바로 시킬 수 있다.
// [시키기]·말이 끝나면 창이 닫히고, 원래 보던 앱이 앞에 오면 코치가 그 화면에서 일을 시작한다 (CoachService.goal).
// 따로 작업 묶음(taskAffinity)이라 닫으면 자비스 코치 화면이 아니라 보던 앱으로 돌아간다.

import android.Manifest;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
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
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;

public class CoachAskActivity extends Activity {
    /** 얼굴의 🎙 시키기: 열자마자 아래 막대로 듣는다. */
    static final String EXTRA_VOICE = "voice";
    /** 1.12 이어서 대화: 일이 끝난 뒤 코치가 다시 연 막대 — 말이 없으면 조용히 닫히고, '그만'·✕ 면 대화를 끝낸다. */
    static final String EXTRA_FOLLOW = "follow";
    /** 1.15 📘 학습시키기: 지금부터 할 일을 적으면(말해도 됨) 보여 주기를 시작 (시키지 않는다). */
    static final String EXTRA_TEACH = "teach";

    private static final int REQ_VOICE = 61, REQ_MIC = 62;
    private static final int INK = Color.rgb(15, 23, 42), GRAY = Color.rgb(100, 116, 139);
    private static final int BLUE = 0xFF3B82F6, VIOLET = 0xFF8B5CF6;

    private FrameLayout root;
    private EditText input;
    private SpeechRecognizer sr;
    private CoachTurn.Session turn; // 1.40 말이 끝날 때까지 이어 듣기
    private View barGo;
    private boolean listening, submitted, micAsked, follow, teach;
    private TextView barText, barMic;
    private GradientDrawable glow;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        root = new FrameLayout(this);
        root.setOnClickListener(v -> close());
        setContentView(root);
        if (!CoachService.on(this) || CoachService.instance == null) {
            Toast.makeText(this, "자비스 코치가 꺼져 있어요 — 자비스 코치 앱을 열어 '코치 켜기'를 켜 주세요", Toast.LENGTH_LONG).show();
        }
        follow = getIntent().getBooleanExtra(EXTRA_FOLLOW, false);
        teach = getIntent().getBooleanExtra(EXTRA_TEACH, false);
        if (getIntent().getBooleanExtra(EXTRA_VOICE, false)) showBar();
        else showText();
    }

    @Override
    protected void onNewIntent(Intent intent) { // 창이 남아 있는데 얼굴의 🎙 시키기를 또 누르면 (singleTask)
        super.onNewIntent(intent);
        setIntent(intent);
        submitted = false;
        follow = intent.getBooleanExtra(EXTRA_FOLLOW, false);
        teach = intent.getBooleanExtra(EXTRA_TEACH, false);
        if (intent.getBooleanExtra(EXTRA_VOICE, false)) showBar();
        else if (teach) showText();
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    // ---------- 아래 '듣는 중' 막대 ----------

    private void showBar() {
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        hideKeyboard();
        textOpen = false;
        CoachService.faceAside(false);
        root.setOnApplyWindowInsetsListener(null);
        root.setPadding(0, 0, 0, 0);
        root.removeAllViews();
        LinearLayout pill = new LinearLayout(this);
        pill.setOrientation(LinearLayout.HORIZONTAL);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        pill.setPadding(dp(16), dp(10), dp(8), dp(10));
        pill.setClickable(true);
        glow = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{Color.WHITE, Color.WHITE});
        glow.setCornerRadius(dp(30));
        glow.setStroke(dp(2), BLUE);
        pill.setBackground(glow);
        pill.setElevation(dp(10));

        barMic = new TextView(this);
        barMic.setText("🎙");
        barMic.setTextSize(20);
        barMic.setGravity(Gravity.CENTER);
        barMic.setOnClickListener(v -> { // 듣는 중이면 '다 말했어요', 못 알아들었을 때는 다시
            if (turn != null && !turn.text().isEmpty()) turn.stop(SystemClock.elapsedRealtime());
            else startListening();
        });
        pill.addView(barMic, new LinearLayout.LayoutParams(dp(40), dp(40)));

        barText = new TextView(this);
        barText.setText(teach ? "📘 지금부터 할 일을 말해 주세요…" : follow ? "이어서 말씀하세요… ('그만'이면 끝)" : "듣는 중…");
        barText.setTextSize(16);
        barText.setTextColor(GRAY);
        barText.setMaxLines(2);
        barText.setEllipsize(TextUtils.TruncateAt.START);
        barText.setPadding(dp(8), 0, dp(8), 0);
        pill.addView(barText, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        barGo = small("▶", v -> { // 1.40 다 말했으면 기다리지 않고 바로
            if (turn != null) turn.stop(SystemClock.elapsedRealtime());
        });
        barGo.setContentDescription("바로 시키기");
        barGo.setVisibility(View.GONE);
        pill.addView(barGo);
        pill.addView(small("⌨", v -> { // 글로 쓰기
            stopListening();
            showText();
        }));
        pill.addView(small("✕", v -> {
            CoachService.endTalk(); // ✕ = 이어서 대화도 끝
            close();
        }));

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        lp.setMargins(dp(16), 0, dp(16), dp(28));
        root.addView(pill, lp);
        startListening();
    }

    private TextView small(String t, View.OnClickListener l) {
        TextView v = new TextView(this);
        v.setText(t);
        v.setTextSize(17);
        v.setTextColor(GRAY);
        v.setGravity(Gravity.CENTER);
        v.setOnClickListener(l);
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(44), dp(44)));
        return v;
    }

    private void bar(String text, boolean heard) {
        if (barText == null) return;
        barText.setText(text);
        barText.setTextColor(heard ? INK : GRAY);
    }

    private boolean micGranted() {
        return Build.VERSION.SDK_INT < 23 || checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
    }

    /** 1.31 무슨 일에 이어서 듣는지 보인다. */
    private String hearing() {
        String t = teach ? "" : CoachService.talkLabel();
        return t.isEmpty() ? "듣는 중…" : "이어서 듣는 중… · " + t;
    }

    private void startListening() {
        if (submitted) return;
        if (!micGranted()) {
            if (!micAsked && Build.VERSION.SDK_INT >= 23) {
                micAsked = true;
                bar("마이크를 허용하면 이 막대로 바로 들어요", false);
                requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC);
            } else {
                googleDialog(); // 거절했으면 예전처럼 폰의 음성 입력 창
            }
            return;
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            googleDialog();
            return;
        }
        stopListening();
        if (barGo != null) barGo.setVisibility(View.GONE);
        bar(hearing(), false);
        if (glow != null) glow.setStroke(dp(2), BLUE);
        long now = SystemClock.elapsedRealtime();
        CoachService.askMic(true); // 1.59 떠 있는 답 창의 소리를 멈춘다
        turn = new CoachTurn.Session(follow || CoachService.waitingAnswer(), CoachService.turnPace(this), new CoachTurn.Mic() {
            @Override
            public void start(boolean fresh) {
                openMic(fresh);
            }

            @Override
            public void finish() {
                if (sr != null) sr.stopListening();
            }
        }, new Heard(), now);
        turn.begin(now);
        if (turn != null) root.postDelayed(tick, 100);
    }

    /** 1.40 인식기를 켠다. 숨 쉬는 틈에 닫히지 않게 조용한 시간을 길게 부탁하고(안 들어주는 폰도 있다), 그래도 닫히면 CoachTurn 이 다시 켠다. */
    private void openMic(boolean fresh) {
        if (fresh && sr != null) {
            try {
                sr.cancel();
                sr.destroy();
            } catch (RuntimeException ignored) {
                // 이미 닫힘
            }
            sr = null;
        }
        try {
            if (sr == null) {
                CoachService.hushStop(); // 1.70 읽는 동안 듣던 마이크를 먼저 놓는다
                sr = SpeechRecognizer.createSpeechRecognizer(this);
                sr.setRecognitionListener(new Listener(turn));
            }
            Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ko-KR")
                    .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                    .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, Voice.SILENCE_MS)
                    .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, Voice.POSSIBLY_SILENCE_MS)
                    .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, Voice.MIN_LENGTH_MS)
                    .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, getPackageName());
            listening = true;
            sr.startListening(i);
        } catch (RuntimeException e) {
            listening = false;
            String had = turn == null ? "" : turn.text();
            if (had.isEmpty()) root.post(this::googleDialog);
            else root.post(() -> new Heard().done(had, ""));
        }
    }

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            CoachTurn.Session s = turn;
            if (s == null || root == null) return;
            s.tick(SystemClock.elapsedRealtime());
            if (turn == s) root.postDelayed(this, 100);
        }
    };

    private void stopListening() {
        listening = false;
        CoachService.askMic(false);
        if (turn != null) turn.close();
        turn = null;
        if (root != null) root.removeCallbacks(tick);
        if (sr != null) {
            try {
                sr.cancel();
                sr.destroy();
            } catch (RuntimeException ignored) {
                // 이미 닫힘
            }
            sr = null;
        }
    }

    /** 인식기의 알림을 그때의 듣기로 넘긴다 (끝난 듣기의 늦은 알림은 버려진다). */
    private final class Listener implements RecognitionListener {
        private final CoachTurn.Session s;

        Listener(CoachTurn.Session s) {
            this.s = s;
        }

        private CoachTurn.Session s() {
            return s != null ? s : turn; // 첫 듣기는 turn 이 정해지기 전에 만들어진다
        }

        @Override
        public void onReadyForSpeech(Bundle params) {
            if (s() != null && s().text().isEmpty()) bar(hearing(), false);
        }

        @Override
        public void onBeginningOfSpeech() {
            CoachService.speechBegan(); // 1.64 그때 손으로 가리키신 자리
            if (glow != null) glow.setStroke(dp(2), VIOLET);
        }

        @Override
        public void onRmsChanged(float rms) {
            if (s() != null) s().level(rms, SystemClock.elapsedRealtime());
            if (barMic == null) return;
            float k = 1f + Math.max(0f, Math.min(10f, rms)) / 25f; // 말소리 크기에 맞춰 마이크가 조금 커진다
            barMic.setScaleX(k);
            barMic.setScaleY(k);
        }

        @Override
        public void onBufferReceived(byte[] buffer) {
            // 쓰지 않음
        }

        @Override
        public void onEndOfSpeech() {
            // 1.40 끝인지는 CoachTurn 이 정한다
        }

        @Override
        public void onError(int error) {
            if (submitted) return;
            if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                googleDialog();
                return;
            }
            int kind = error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT ? CoachTurn.QUIET
                    : error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY || error == SpeechRecognizer.ERROR_CLIENT || error == 11 ? CoachTurn.BUSY : CoachTurn.FATAL;
            if (s() != null) s().error(kind, error, SystemClock.elapsedRealtime());
        }

        @Override
        public void onResults(Bundle results) {
            if (s() != null) s().result(first(results), SystemClock.elapsedRealtime());
        }

        @Override
        public void onPartialResults(Bundle partial) {
            CoachService.speechBegan(); // 시작을 알리지 않는 폰
            if (s() != null) s().partial(first(partial), SystemClock.elapsedRealtime());
        }

        @Override
        public void onEvent(int eventType, Bundle params) {
            // 쓰지 않음
        }
    }

    /** 1.40 듣기의 결과: 보이기 · 다 들음 · 못 들음. */
    private final class Heard implements CoachTurn.Out {
        @Override
        public void show(String text, boolean more) {
            bar(more ? text + " …  (계속 말씀하세요)" : text, true);
            if (barGo != null) barGo.setVisibility(View.VISIBLE);
        }

        @Override
        public void done(String t, String note) {
            stopListening();
            if (submitted) return;
            if (barGo != null) barGo.setVisibility(View.GONE);
            if (CoachPolicy.stopTalk(t) && !(CoachService.pcWaitingAnswer() && CoachPc.no(t)) || CoachService.justStop(t)) { // '그만'·'됐어'·'고마워' = 이어서 대화 끝
                submitted = true;
                CoachService.endTalk();
                CoachService.dropTask(); // 1.31 하던 일도 여기까지
                bar("👋 " + t + " — 필요하면 얼굴의 🎙 시키기", false);
                if (root != null) root.postDelayed(CoachAskActivity.this::close, 900);
                return;
            }
            bar("▶ " + t, true);
            CoachService.heardNote = note;
            if (root != null) root.postDelayed(() -> submit(t), 250); // 들은 글을 잠깐 보여 주고 시킨다
        }

        @Override
        public void fail(int error) {
            stopListening();
            if (submitted) return;
            boolean quiet = error == 0 || error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT;
            if (follow && quiet) {
                CoachService.endTalk(); // 이어서 대화에서 말이 없으면 조용히 끝
                close();
                return;
            }
            String why;
            if (quiet) why = "못 알아들었어요 — 🎙 를 눌러 다시 말해 주세요";
            else if (error == SpeechRecognizer.ERROR_NETWORK || error == SpeechRecognizer.ERROR_NETWORK_TIMEOUT) why = "인터넷이 불안정해요 — 🎙 를 눌러 다시";
            else if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) why = "음성 인식이 바빠요 — 잠시 뒤 🎙";
            else why = "듣지 못했어요 (" + error + ") — 🎙 를 눌러 다시, 또는 ⌨ 로 써 주세요";
            bar(why, false);
            if (barMic != null) {
                barMic.setScaleX(1f);
                barMic.setScaleY(1f);
            }
            if (glow != null) glow.setStroke(dp(2), Color.rgb(203, 213, 225));
        }
    }

    private static String first(Bundle b) {
        if (b == null) return "";
        ArrayList<String> r = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        if (r == null || r.isEmpty() || r.get(0) == null) return "";
        return r.get(0).trim();
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] perms, int[] res) {
        super.onRequestPermissionsResult(req, perms, res);
        if (req != REQ_MIC) return;
        if (res.length > 0 && res[0] == PackageManager.PERMISSION_GRANTED) startListening();
        else googleDialog();
    }

    // ---------- 예전 길: 폰의 음성 입력 창 (마이크 권한이 없을 때) ----------

    private void googleDialog() {
        stopListening();
        CoachService.askMic(true); // 1.64 폰의 음성 창은 말씀의 시작을 알려 주지 않으니 여는 순간의 자리로
        CoachService.speechBegan();
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ko-KR")
                .putExtra(RecognizerIntent.EXTRA_PROMPT, "자비스 코치에게 시킬 일을 말해 주세요");
        try {
            startActivityForResult(i, REQ_VOICE);
        } catch (ActivityNotFoundException e) {
            CoachService.askMic(false);
            Toast.makeText(this, "이 폰에서 음성 입력을 쓸 수 없어요 — 글로 써 주세요", Toast.LENGTH_LONG).show();
            showText();
        }
    }

    @Override
    protected void onActivityResult(int req, int code, Intent data) {
        super.onActivityResult(req, code, data);
        if (req != REQ_VOICE) return;
        CoachService.askMic(false);
        ArrayList<String> r = data == null || code != RESULT_OK ? null : data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
        if (r == null || r.isEmpty() || r.get(0) == null || r.get(0).trim().isEmpty()) {
            if (input == null) close(); // 막대에서 연 것이면 닫는다
            return;
        }
        submit(r.get(0).trim()); // 말로 하면 바로 시킨다
    }

    // ---------- 글로 쓰는 창 ----------

    private boolean textOpen;

    private void showText() {
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        getWindow().setDimAmount(0.45f);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE
                | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        textOpen = true;
        CoachService.faceAside(true); // 1.19 얼굴이 창의 글을 가리지 않게 잠깐 숨김
        root.removeAllViews();
        barText = null;
        barMic = null;
        glow = null;
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(20), dp(18), dp(20), dp(12));
        panel.setClickable(true);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.WHITE);
        bg.setCornerRadius(dp(22));
        panel.setBackground(bg);

        TextView title = new TextView(this);
        title.setText(teach ? "📘 학습시키기" : "🎙 자비스 코치에게 시키기");
        title.setTextSize(17);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(INK);
        panel.addView(title);
        TextView hint = new TextView(this);
        if (teach) hint.setText("지금부터 무엇을 할지 적고 [배우기 시작]을 누른 뒤 직접 해 보여 주세요. 누른 버튼 이름만 적어 두었다가, "
                + "다음에 같은(비슷한) 말을 하시면 제가 그대로 해요. 다 하시면 얼굴을 눌러 [✅ 다 했어요].\n"
                + "입력하는 글자·비밀번호 칸·금융 앱은 적지 않아요. 따라 할 때도 삭제·보내기는 확인을 받아요.");
        else hint.setText("예: 이 상품 낮은가격순으로 정렬해 줘 · 유튜브 열어서 아이유 검색해 줘 · 카톡으로 엄마한테 곧 도착 보내 줘"
                + " · 사진첩에서 캡처한 사진이랑 중복 사진 지워 줘 · 와이프 채팅방 요약해서 답장 보내 줘 · 메세지 열어서 안 읽은 거 다 읽음 처리해 줘"
                + " · 홈 화면 앱 폴더별로 정리해 줘\n"
                + "결제·전송·삭제 같은 버튼은 확인 카드에서 직접 승인해야 눌러요.");
        hint.setTextSize(12.5f);
        hint.setTextColor(GRAY);
        hint.setPadding(0, dp(6), 0, dp(8));
        panel.addView(hint);

        input = new EditText(this);
        input.setHint(teach ? "예: 내 파일에서 구버전 APK 지우기" : "무엇을 해 드릴까요?");
        input.setMinLines(2);
        input.setMaxLines(4);
        input.setImeOptions(EditorInfo.IME_ACTION_SEND);
        input.setOnEditorActionListener((v, id, e) -> {
            if (id == EditorInfo.IME_ACTION_SEND) {
                submit(input.getText().toString());
                return true;
            }
            return false;
        });
        panel.addView(input, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.END);
        row.setPadding(0, dp(8), 0, 0);
        row.addView(button("🎤 말로", v -> showBar()));
        row.addView(button("취소", v -> close()));
        Button go = button(teach ? "배우기 시작" : "시키기", v -> submit(input.getText().toString()));
        go.setTypeface(Typeface.DEFAULT_BOLD);
        row.addView(go);
        panel.addView(row);

        // 1.19 (찰스님 캡처: 타자 칠 때 키보드가 글 쓰는 칸을 가림) — 안드로이드 15+ 는 앱이 화면 끝까지 그려서(edge-to-edge)
        // ADJUST_RESIZE 로 창이 줄지 않는다 → 키보드·상태 줄 높이만큼 직접 비워 두고, 창은 위쪽에 두고, 넘치면 스크롤
        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(false);
        sv.addView(panel);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        lp.setMargins(dp(14), dp(16), dp(14), dp(12));
        root.addView(sv, lp);
        root.setOnApplyWindowInsetsListener((v, in) -> {
            int top, bottom;
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets i = in.getInsets(WindowInsets.Type.ime() | WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                top = i.top;
                bottom = i.bottom;
            } else {
                top = in.getSystemWindowInsetTop();
                bottom = in.getSystemWindowInsetBottom();
            }
            if (v.getPaddingTop() != top || v.getPaddingBottom() != bottom) {
                v.setPadding(0, top, 0, bottom);
                sv.post(() -> { // 키보드가 올라오면 글 칸과 버튼이 보이게
                    View f = input;
                    if (f != null) sv.smoothScrollTo(0, Math.max(0, f.getBottom() + dp(70) - sv.getHeight()));
                });
            }
            return in;
        });
        root.requestApplyInsets();
        input.requestFocus();
    }

    private Button button(String text, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setOnClickListener(l);
        return b;
    }

    private void hideKeyboard() {
        try {
            InputMethodManager im = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (im != null && root != null) im.hideSoftInputFromWindow(root.getWindowToken(), 0);
        } catch (RuntimeException ignored) {
            // 키보드 없음
        }
    }

    // ---------- 시키기 · 닫기 ----------

    private void submit(String text) {
        String t = text == null ? "" : text.trim();
        if (t.isEmpty() || submitted) return;
        if (teach ? !CoachService.teach(getApplicationContext(), t) // 1.15 학습시키기: 이 말을 이름으로 보여 주기 시작
                : !CoachService.goal(getApplicationContext(), t, true)) { // 1.12: 직접 시킨 말 → 끝나면 이어서 대화
            Toast.makeText(this, "자비스 코치가 꺼져 있어요 — 자비스 코치 앱을 열어 '코치 켜기'를 켜 주세요", Toast.LENGTH_LONG).show();
            return;
        }
        submitted = true;
        stopListening();
        finish();
        overridePendingTransition(0, 0);
    }

    private void close() {
        stopListening();
        finish();
        overridePendingTransition(0, 0);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (textOpen) CoachService.faceAside(true);
    }

    @Override
    protected void onPause() {
        super.onPause();
        CoachService.faceAside(false); // 창을 떠나면 얼굴은 다시
    }

    @Override
    protected void onStop() {
        super.onStop();
        // 다른 앱으로 넘어가면(홈 키 등) 마이크를 놓는다. 권한 창·음성 입력 창은 onStop 전에 결과가 오므로 여기서 닫지 않는다.
        if (listening && !isChangingConfigurations()) stopListening();
        if (follow && !submitted && !isChangingConfigurations()) CoachService.endTalk(); // 다른 앱으로 넘어가면 이어서 대화도 끝
    }

    @Override
    protected void onDestroy() {
        stopListening();
        super.onDestroy();
    }
}
