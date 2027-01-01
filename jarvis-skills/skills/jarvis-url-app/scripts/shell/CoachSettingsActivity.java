package app.jarvis.urlapp;

// 모바일 라이브 코치 화면 (--coach): 앱 아이콘을 누르면 바로 이 창 (1.2 — 찰스님 "자비스 코치 앱 여니까 자비스만 열리는데?").
//   · [🔑 자비스 로그인 · 대화] → 사이트 화면 (코치가 서버를 부르려면 이 앱에서 한 번 로그인)
//   · 코치 켜기 (작은 얼굴 버블, 기본 끔) · 자동으로 봐 주기 (기본 켬)
//   · 접근성: 켜짐/꺼짐 + [접근성 켜기] (안드로이드 13+ 에서 '제한된 설정' 이 뜨면 [앱 정보] → ⋮ → '제한된 설정 허용')
//   · 서버: /api/mobile_coach/status (로그인 필요·연결됨·오늘 팁 수)
//   · 쉬는 중이면 [다시 시작] · 지키는 안전선 안내 · [접근성도 끄기] (서비스가 스스로 꺼짐)

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class CoachSettingsActivity extends Activity {
    /** 1.14 '배운 거 보여 줘' — 📘 배운 것이 보이게 내려 준다. */
    static final String EXTRA_LEARNED = "learned";
    /** 1.17 🧾 기록 보기 (찰스님 "로그 기록 보는 장치 — 어디서 왜 실패하는지"). */
    static final String EXTRA_LOG = "log";
    private static final int INK = Color.rgb(15, 23, 42), GRAY = Color.rgb(100, 116, 139), GREEN = Color.rgb(22, 163, 74),
            RED = Color.rgb(220, 38, 38);
    private LinearLayout panel;
    private ScrollView scrollView;
    private TextView learnedTitle;
    private boolean wantLearned, showLog;
    private String server = "확인 중…";
    private int serverColor = GRAY;
    private int seq;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        getWindow().setDimAmount(0.55f);
        FrameLayout root = new FrameLayout(this);
        root.setOnClickListener(v -> finish());
        ScrollView scroll = new ScrollView(this);
        scrollView = scroll;
        wantLearned = getIntent() != null && getIntent().getBooleanExtra(EXTRA_LEARNED, false);
        showLog = getIntent() != null && getIntent().getBooleanExtra(EXTRA_LOG, false);
        panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(22), dp(20), dp(22), dp(14));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.WHITE);
        bg.setCornerRadius(dp(24));
        scroll.setBackground(bg);
        scroll.setClickable(true);
        scroll.addView(panel);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        lp.setMargins(dp(20), dp(40), dp(20), dp(40));
        root.addView(scroll, lp);
        setContentView(root);
    }

    private String crash;

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
        if (i != null && i.getBooleanExtra(EXTRA_LEARNED, false)) wantLearned = true;
        showLog = i != null && i.getBooleanExtra(EXTRA_LOG, false); // 아이콘으로 다시 열면 평소 화면
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (crash == null) crash = CrashLog.take(this); // 코치가 멈췄으면 그 이유 (이 앱은 이 창으로 열리므로 여기서)
        render();
        checkServer();
        // 접근성 설정에서 막 돌아오면 서비스 연결이 조금 늦다 — 잠시 뒤 다시 본다
        if (panel != null) {
            panel.postDelayed(() -> { if (!isFinishing()) render(); }, 1200);
            panel.postDelayed(() -> { if (!isFinishing()) render(); }, 3500);
        }
        if (AppUpdater.enabled(this)) AppUpdater.check(this, false); // 앱 안 업데이트 (6시간에 한 번 — 이 앱은 이 창으로 열리므로 여기서)
    }

    private boolean needLogin;

    private void openSite() {
        // 이 창은 닫지 않는다: 사이트 화면에서 뒤로 가면 이 창으로 돌아와 서버 상태를 다시 보고,
        // 앱 아이콘을 다시 누르면 (singleTask·clearTaskOnLaunch) 사이트 화면이 아니라 늘 이 창이 열린다.
        try {
            startActivity(new Intent(this, MainActivity.class));
        } catch (RuntimeException ignored) {
            // 화면 없음
        }
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    /** 1.72 ✋ 말로 끊기 아래: 지난번에 됐는지, 못 들었으면 까닭, 한국어 인식이 폰에 없으면 받는 단추 (받는 것은 직접 누르신다). */
    private void hushState(LinearLayout box) {
        box.removeAllViews();
        if (!CoachService.hushOn(this)) return;
        String note = CoachService.hushNote(this);
        if (!note.isEmpty()) box.addView(text(note, 12.5f, GRAY, false));
        TextView ko = text("", 12.5f, GRAY, false);
        ko.setVisibility(android.view.View.GONE);
        box.addView(ko);
        LivePreview.check(this, k -> {
            if (isFinishing() || ko.getParent() != box) return;
            String s = CoachHush.korean(k);
            if (s.isEmpty()) return;
            ko.setText(s);
            ko.setVisibility(android.view.View.VISIBLE);
            if (k.equals("supported")) box.addView(button("📥 폰 한국어 인식 받기", v -> Toast.makeText(this, LivePreview.download(this)
                    ? "폰이 한국어 인식을 받기 시작해요 (화면이 뜨면 '받기'를 눌러 주세요)" : "이 폰에서는 받기를 시작하지 못했어요", Toast.LENGTH_LONG).show()));
        });
    }

    private TextView text(String s, float size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(0, dp(4), 0, dp(4));
        panel.addView(t);
        return t;
    }

    private Button button(String s, android.view.View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setOnClickListener(l);
        panel.addView(b, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return b;
    }

    private void render() {
        panel.removeAllViews();
        if (showLog) {
            renderLog();
            return;
        }
        boolean on = CoachService.on(this), acc = CoachService.accessibilityOn(this);
        CoachService svc = CoachService.instance;
        boolean linked = svc != null, shown = linked && svc.faceShown();
        text("👁 자비스 코치", 19, INK, true);
        text("보고 있는 앱에서 도움이 될 때만 작은 얼굴이 말풍선으로 조용히 알려 드리고, 🎙 시키기로 말하면 대신 눌러 드려요.", 13, GRAY, false);
        // 1.3 상태 점검 (찰스님 "설치했는데 캐릭터가 안 떠"): 어느 단계에서 막혔는지 한눈에
        text("상태 점검", 14, INK, true);
        text((on ? "✅" : "❌") + " ① 코치 켜기" + (on ? "" : " — 아래 '코치 켜기'를 체크"), 13.5f, on ? GREEN : RED, false);
        text((acc ? "✅" : "❌") + " ② 폰 설정의 접근성" + (acc ? "" : " — 아래 [접근성 켜기]"), 13.5f, acc ? GREEN : RED, false);
        if (acc) {
            text((linked ? "✅" : "❌") + " ③ 코치 연결" + (linked ? ""
                    : " — 접근성은 켜졌는데 코치가 붙지 않았어요. 접근성에서 '자비스 코치'를 껐다가 다시 켜 주세요 (안 되면 폰 다시 시작)"),
                    13.5f, linked ? GREEN : RED, false);
        }
        if (on && linked) {
            String why = CoachService.faceError;
            text((shown ? "✅ ④ 얼굴 떠 있음 — 화면 오른쪽, 가운데보다 조금 아래의 동그란 찰스 얼굴" : "❌ ④ 얼굴이 안 떠 있어요"
                    + (why != null ? " (" + why + ")" : "")), 13.5f, shown ? GREEN : RED, !shown);
            button(shown ? "얼굴 제자리로" : "얼굴 다시 띄우기", v -> {
                CoachService s = CoachService.instance;
                if (s == null) return;
                CoachService.prefs(this).edit().remove("face_x").remove("face_y").apply();
                s.main.post(s::reshowFace);
                panel.postDelayed(this::render, 600);
            });
        }
        if (crash != null) {
            text("⚠ 지난번에 멈춘 이유 (같은 일이 되풀이되면 이 화면을 캡처해 보내 주세요)", 13, RED, true);
            text(crash.length() > 600 ? crash.substring(0, 600) + "…" : crash, 11.5f, GRAY, false);
        }

        CheckBox sw = new CheckBox(this);
        sw.setText("코치 켜기 (작은 얼굴 버블)");
        sw.setTextSize(16);
        sw.setTextColor(INK);
        sw.setChecked(on);
        sw.setOnCheckedChangeListener((v, checked) -> {
            CoachService.setOn(this, checked);
            if (checked && !CoachService.accessibilityOn(this)) {
                Toast.makeText(this, "접근성에서 '자비스 코치'를 켜 주세요 (설치된 앱 → 자비스 코치 → 사용)", Toast.LENGTH_LONG).show();
                openAccessibility();
            }
            render();
        });
        panel.addView(sw);

        CheckBox auto = new CheckBox(this);
        auto.setText("자동으로 봐 주기 — 이럴 때만 먼저 말해요: 지울 만한 파일·캡처가 쌓였을 때, 전에 예약한 가게, 늘 하시던 일, PC 자비스가 화면에 있는 내용을 콕 짚어 말할 때. 누구나 아는 말은 안 해요. 지나치거나 ✕ 로 닫으시면 뜸해지고, 하루 지나면 풀려요 (끄면 얼굴의 ✨ 지금 봐줘 때만)");
        auto.setTextSize(13.5f);
        auto.setTextColor(INK);
        auto.setChecked(CoachService.auto(this));
        auto.setOnCheckedChangeListener((v, checked) -> CoachService.setAuto(this, checked));
        panel.addView(auto);

        CheckBox follow = new CheckBox(this); // 1.12
        follow.setText("🔁 이어서 대화 — 일이 끝나면 아래 막대로 다시 듣기 (말이 없거나 '그만'·✕ 이면 끝, 보내기·삭제는 여전히 승인 카드)");
        follow.setTextSize(13.5f);
        follow.setTextColor(INK);
        follow.setChecked(CoachService.follow(this));
        follow.setOnCheckedChangeListener((v, checked) -> CoachService.setFollow(this, checked));
        panel.addView(follow);

        final String[] paces = {"보통", "길게 (천천히 말할 때)", "짧게 (바로바로)"}; // 1.40 찰스님 "말하고있으면 중간에 말을 끊어버려"
        int pace = Math.max(0, Math.min(2, CoachService.turnPace(this)));
        button("👂 말 끝 기다리기: " + paces[pace] + "  (눌러서 바꾸기)", v -> {
            CoachService.setTurnPace(this, (pace + 1) % 3);
            render();
        });

        if (CoachService.floatKnown(this)) { // 1.58
            CheckBox flo = new CheckBox(this);
            flo.setText("🪟 자비스 답을 떠 있는 작은 창으로 — 답을 보면서 뒤 화면을 그대로 쓰세요 (윗줄을 끌면 옮겨지고, 끄면 화면 전체를 쓰는 예전 창)");
            flo.setTextSize(13.5f);
            flo.setTextColor(INK);
            flo.setChecked(CoachService.floatOn(this));
            flo.setOnCheckedChangeListener((v, checked) -> CoachService.setFloatOn(this, checked));
            panel.addView(flo);
        }

        CheckBox soon = new CheckBox(this); // 1.66
        soon.setText("⏳ 되돌릴 수 있는 일은 몇 초 뒤 자동 실행 — 3~5초 동안 [취소]가 떠 있고, 가만히 계시면 그대로 해요. "
                + "결제·보내기·삭제·예약·전화·설치·동의·권한은 지금처럼 직접 누르셔야 해요");
        soon.setTextSize(13.5f);
        soon.setTextColor(INK);
        soon.setChecked(CoachService.autoGo(this));
        soon.setOnCheckedChangeListener((v, checked) -> CoachService.setAutoGo(this, checked));
        panel.addView(soon);

        CheckBox hush = new CheckBox(this); // 1.70
        hush.setText("✋ 읽는 중에 말로 끊기 — 소리로 읽어 드릴 때 '알겠어 고마워', '응 그만', '됐어', '여기까지'라고 하시면 멈춰요. "
                + "읽는 동안만 폰 몸체 마이크로 듣고 폰 안에서만 알아들어요 (저장하거나 보내지 않아요). 금융·비밀번호·잠금 화면과 전화 중에는 듣지 않아요");
        hush.setTextSize(13.5f);
        hush.setTextColor(INK);
        hush.setChecked(CoachService.hushOn(this));
        LinearLayout hushBox = new LinearLayout(this); // 1.72 못 듣는 까닭과 받는 방법
        hushBox.setOrientation(LinearLayout.VERTICAL);
        hush.setOnCheckedChangeListener((v, checked) -> {
            CoachService.setHushOn(this, checked);
            hushState(hushBox);
        });
        panel.addView(hush);
        panel.addView(hushBox);
        hushState(hushBox);

        CheckBox eyes = new CheckBox(this); // 1.38
        eyes.setText("📷 화면 사진 같이 보기 — 글자만으로 모자랄 때(지도·그림, 이름 없는 그림 단추, '빨간 버튼'처럼 눈으로 봐야 아는 말, 예약하다 막힌 화면) 🎙 시키기·✨ 지금 봐줘 때만 화면 사진 한 장을 자비스 PC로 보내요. "
                + "PC가 바깥 AI(제미나이)에게 보여 줄 수 있어요 (대화 앱 사진은 빼고). 금융·결제·비밀번호·사진·파일·메일·연락처 앱은 찍지 않고(대화 앱은 아래 💬 를 켰을 때만), 사진은 폰에 저장하지 않아요" + (android.os.Build.VERSION.SDK_INT < 30 ? " (안드로이드 11부터 돼요)" : ""));
        eyes.setTextSize(13.5f);
        eyes.setTextColor(INK);
        eyes.setChecked(CoachService.eyes(this));
        eyes.setOnCheckedChangeListener((v, checked) -> CoachService.setEyes(this, checked));
        panel.addView(eyes);

        // 1.23 찰스님 "카카오톡 화면 읽기는 허용해 주고, 카톡 오면 미리 보기로 알려 줄 수 있나? 중요 내용이라 판단되는 것들"
        CheckBox kread = new CheckBox(this);
        kread.setText("💬 대화 앱 화면 보기 (카톡·텔레그램·문자) — ✨ 지금 봐줘·🎙 시키기 때만 대화 화면을 자비스 PC로 보내요 (위 📷 가 켜져 있으면 사진도). 자동으로는 안 봐요. 보내기·삭제·나가기는 확인 카드에서 승인해야 눌러요. "
                + "🔒 대화 내용은 PC가 '바깥 AI(엔비디아·오픈라우터 등)로 안 보냄'을 확인해 준 때만 보내요");
        kread.setTextSize(13.5f);
        kread.setTextColor(INK);
        kread.setChecked(CoachService.chatRead(this));
        kread.setOnCheckedChangeListener((v, checked) -> CoachService.setChatRead(this, checked));
        panel.addView(kread);
        CheckBox kalert = new CheckBox(this);
        kalert.setText("🔔 중요 카톡 바로 알림 — 일정·부탁·급한 일·1:1 질문·전화면 시킨 일을 하는 중에도 바로 카드로 (폰 안에서만 판단, 서버로 0바이트. 잠금 화면에는 안 띄우고 풀면 보여요). "
                + "카톡 설정 → 알림 → '메시지 미리보기'가 켜져 있어야 내용을 알 수 있어요");
        kalert.setTextSize(13.5f);
        kalert.setTextColor(INK);
        kalert.setChecked(CoachService.kakaoAlert(this));
        kalert.setOnCheckedChangeListener((v, checked) -> {
            CoachService.setKakaoAlert(this, checked);
            render();
        });
        panel.addView(kalert);
        if (CoachService.kakaoAlert(this)) {
            for (String key : new String[]{"kakao_vip", "kakao_mute"}) {
                java.util.List<String> l = CoachService.kakaoList(this, key);
                if (l.isEmpty()) continue;
                text(key.equals("kakao_vip") ? "⭐ 늘 알림" : "🔕 알림 끔", 13, INK, true);
                for (String n : l) {
                    final String nn = n, kk = key;
                    button("'" + n + "'   ✕ 지우기", v -> {
                        CoachService.kakaoListPut(this, kk, nn, false);
                        render();
                    });
                }
            }
            int learned = CoachService.kakaoLearnedCount(this); // 1.35 열어 보신 것·닫으신 것으로 배운 것
            if (learned > 0) button("📘 카톡을 열고 닫으신 것으로 배운 곳 " + learned + "   ✕ 잊기", v -> {
                CoachService.kakaoForget(this);
                render();
            });
        }

        text("접근성: " + (acc ? "켜짐 ✅" : "꺼짐 — 아래 [접근성 켜기] → 설치된 앱 → '자비스 코치' → 사용"), 14, acc ? GREEN : RED, true);
        if (!acc) {
            button("접근성 켜기", v -> openAccessibility());
            text("'제한된 설정' 창이 뜨면: [앱 정보] → 오른쪽 위 ⋮ → '제한된 설정 허용' → 다시 [접근성 켜기]. "
                    + "(파일로 설치한 앱이라 안드로이드가 한 번 더 묻는 거예요.)", 12.5f, GRAY, false);
            button("앱 정보", v -> {
                try {
                    startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())));
                } catch (RuntimeException ignored) {
                    // 설정 화면 없음
                }
            });
        }
        text("서버: " + server, 14, serverColor, true);
        button(needLogin ? "🔑 먼저 자비스에 로그인하기" : "🔑 자비스 로그인 · 대화 열기", v -> openSite());
        long until = CoachService.snoozeUntil(this);
        if (until > System.currentTimeMillis()) {
            text("😴 쉬는 중 (" + new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date(until)) + "까지)", 14, GRAY, false);
            button("다시 시작", v -> {
                CoachService.wake(this);
                render();
            });
        }
        // 1.8 카톡 채팅방 별명 (찰스님 "'세상에서 제일 좋은 여봉'을 와이프로 지정해서 '와이프 채팅방 요약해서 답장 보내 줘'")
        text("💬 카톡 채팅방 별명", 14, INK, true);
        java.util.Map<String, String> al = CoachService.aliases(this);
        if (al.isEmpty()) text("아직 없어요. 말로도 돼요: '카톡 채팅방 세상에서 제일 좋은 여봉을 와이프로 저장해 줘'", 12.5f, GRAY, false);
        for (java.util.Map.Entry<String, String> e : al.entrySet()) {
            final String k = e.getKey();
            button("'" + k + "' = " + e.getValue() + "   ✕ 지우기", v -> {
                CoachService.removeAlias(this, k);
                render();
            });
        }
        button("＋ 별명 추가", v -> addAlias());
        text("쓰는 법: 🎙 시키기에서 '와이프 채팅방 요약해서 답장 보내 줘' · '카톡으로 와이프한테 곧 도착 보내 줘'", 12.5f, GRAY, false);

        // 1.14 배운 것 (찰스님 "안 해 본 것도 같이 대화하면서 혹은 내가 대신 해 준 걸 기억해서 다음에 적용")
        learnedTitle = text("📘 배운 것", 14, INK, true);
        java.util.List<CoachPolicy.Recipe> rs = CoachService.recipes(this);
        java.util.List<CoachPolicy.Tip2> ts = CoachService.tips(this);
        // 1.35 한 번 한 일 (찰스님 "한 번 한 건 기억해서 또 할 때는 엄청 빠른 학습형 비서")
        java.util.List<CoachMemo.Spot> sp = CoachService.spots(this);
        java.util.List<CoachMemo.Route> ro = CoachService.routes(this);
        for (int i = 0; i < sp.size(); i++) {
            final int k = i;
            button("🍽 " + sp.get(i).line() + "   ✕", v -> {
                CoachService.removeSpot(this, k);
                render();
            });
        }
        for (int i = 0; i < ro.size(); i++) {
            final int k = i;
            CoachMemo.Route r = ro.get(i);
            button("⚡ " + r.line() + (r.used > 0 ? " · " + r.used + "번 바로 함" : "") + "   ✕", v -> {
                CoachService.removeRoute(this, k);
                render();
            });
        }
        if (!sp.isEmpty() || !ro.isEmpty())
            text("🍽 예약한 가게와 ⚡ 한 번 해 본 일은 저절로 기억해요. 다음엔 PC 에 묻지 않고 그대로 바로 해요. 잘못 배웠으면 눌러서 지우면 돼요 (다음에 새로 배워요).", 12.5f, GRAY, false);
        if (rs.isEmpty() && ts.isEmpty())
            text((sp.isEmpty() && ro.isEmpty() ? "아직 없어요. 시킨 일이 되면 저절로 기억해요. " : "") + "말로: '기억해, 내 파일에서 삭제는 파일을 길게 누르면 나와'. 보여 주기: '가르쳐 줄게 중복 파일 지우기' → 직접 하고 얼굴 눌러 [✅ 다 했어요]. "
                    + "코치가 막히면 다음 말로 방법을 알려 주셔도 돼요.", 12.5f, GRAY, false);
        for (int i = 0; i < rs.size(); i++) {
            final int k = i;
            CoachPolicy.Recipe r = rs.get(i);
            StringBuilder b = new StringBuilder();
            for (int j = 0; j < r.steps.size() && j < 6; j++) b.append(j == 0 ? "" : " → ").append(CoachPolicy.stepLabel(r.steps.get(j)));
            if (r.steps.size() > 6) b.append(" …");
            text("👀 " + r.goal + (r.label.isEmpty() ? "" : " · " + r.label) + "\n" + b, 12.5f, GRAY, false);
            button("   ✕ 이 방법 지우기", v -> {
                CoachService.removeRecipe(this, k);
                render();
            });
        }
        for (int i = 0; i < ts.size(); i++) {
            final int k = i;
            CoachPolicy.Tip2 t = ts.get(i);
            button("📝 " + (t.label.isEmpty() ? "" : "[" + t.label + "] ") + t.text + "   ✕", v -> {
                CoachService.removeTip(this, k);
                render();
            });
        }
        button("👀 학습시키기 — 지금부터 할 일 적고 보여 주기", v -> {
            try {
                startActivity(new Intent(this, CoachAskActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        .putExtra(CoachAskActivity.EXTRA_TEACH, true));
                finish();
            } catch (RuntimeException e) {
                Toast.makeText(this, "학습시키기 창을 열 수 없어요", Toast.LENGTH_SHORT).show();
            }
        });
        button("＋ 기억할 것 적기", v -> addTipDialog());
        text("배운 것은 이 폰에만 저장해요. 시킬 때 그 앱 것만 PC 자비스 계획에 참고로 보내요. 보여 주기는 누른 버튼 이름만 적고 "
                + "입력한 글자·비밀번호 칸·금융/인증 앱은 적지 않아요. 따라 할 때도 삭제·보내기 같은 버튼은 확인을 받아요.", 12.5f, GRAY, false);
        if (wantLearned && learnedTitle != null) {
            wantLearned = false;
            final TextView lt = learnedTitle;
            scrollView.post(() -> scrollView.smoothScrollTo(0, Math.max(0, lt.getTop() - dp(8))));
        }

        // 1.17 기록 보기
        text("🧾 기록", 14, INK, true);
        button("🧾 기록 보기 — 시킨 일이 어디서 왜 막혔는지", v -> {
            showLog = true;
            render();
        });

        text("🔒 지키는 것", 14, INK, true);
        text("· 은행·증권·카드·간편결제·인증서·비밀번호 앱은 읽지도, 서버로 보내지도, 시키지도 않아요 (0바이트).\n"
                + "· 카카오톡·메시지(문자)·텔레그램은 자동으로는 보지 않아요. ✨ 지금 봐줘·🎙 시키기를 누르셨을 때만 그 화면을 봐요 (위 💬 스위치로 끌 수 있어요). 인증번호는 가리고, 보내기·삭제·나가기는 확인 카드에서 승인해야 눌러요.\n"
                + "· '○○ 채팅방 요약해 줘'라고 직접 시킬 때만 그 방에 보이는 대화를 자비스 서버(찰스님 PC)로 보내 요약해요. 답장은 [보내기 승인]을 눌러야 보내요.\n"
                + "· 비밀번호 칸의 글자는 보내지 않고, 코치가 입력하지도 않아요.\n"
                + "· 결제·구매·주문·송금·이체·전송·보내기·삭제·탈퇴 같은 버튼은 찰스님이 직접 [실행 허용]을 눌러야 눌러요.\n"
                + "· 얼굴을 길게 누르면 바로 꺼져요.\n"
                + "· 얼굴을 빠르게 두 번 누르거나 [🗣 자비스에게 묻기]를 누르면 자비스 답이 말풍선으로 떠요. 보고 계신 화면은 보내지 않고 말씀하신 글만 보내요. "
                + "폰을 대신 눌러 드리는 건 🎙 시키기예요.", 12.5f, GRAY, false);
        if (acc && CoachService.instance != null) {
            button("접근성도 끄기", v -> {
                CoachService.setOn(this, false);
                CoachService s = CoachService.instance;
                if (s != null) s.disableSelf();
                render();
            });
        }
        button("닫기", v -> finish());
    }

    /** 1.17 🧾 기록: 시킨 일마다 어느 길로 갔고(배운 방법·파일 정리·PC 계획) 무엇을 눌렀고 무엇을 못 찾았는지. 최근 것이 위. */
    private void renderLog() {
        java.util.List<String> all = CoachLog.all(this);
        text("🧾 코치 기록", 19, INK, true);
        text("시킨 일마다 '━━━━' 줄로 시작해요. [길] 어느 방법으로 했는지 · [화면] 그때 앱 · [PC] 계획 · [동작]/[파일]/[배운] 누른 것과 못 찾은 것 · [끝] 결과. "
                + "이 폰에만 있고 서버로 보내지 않아요 (입력한 글자·비밀번호·금융 앱은 적지 않아요). 막힌 곳을 캡처하거나 [복사]해서 보내 주시면 고치기 쉬워요.", 12.5f, GRAY, false);
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.addView(smallButton("← 뒤로", v -> {
            showLog = false;
            render();
        }));
        bar.addView(smallButton("📋 복사", v -> {
            java.util.List<String> cp = CoachLog.all(this);
            int from = Math.max(0, cp.size() - 150); // 최근 150줄
            android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(android.content.ClipData.newPlainText("자비스 코치 기록", String.join("\n", cp.subList(from, cp.size()))));
            Toast.makeText(this, "최근 " + (cp.size() - from) + "줄을 복사했어요", Toast.LENGTH_SHORT).show();
        }));
        bar.addView(smallButton("🗑 지우기", v -> {
            CoachLog.clear(this);
            render();
        }));
        panel.addView(bar);
        if (all.isEmpty()) {
            text("아직 기록이 없어요. 🎙 시키기로 한 번 시켜 보세요.", 13, GRAY, false);
            return;
        }
        // 최근 시킨 일부터 (시작 줄 단위로 묶어 거꾸로)
        java.util.List<java.util.List<String>> runs = new java.util.ArrayList<>();
        for (String l : all) {
            if (l.contains("[시작]") || runs.isEmpty()) runs.add(new java.util.ArrayList<>());
            runs.get(runs.size() - 1).add(l);
        }
        int shownRuns = 0;
        for (int i = runs.size() - 1; i >= 0 && shownRuns < 15; i--, shownRuns++) {
            StringBuilder b = new StringBuilder();
            for (String l : runs.get(i)) b.append(b.length() == 0 ? "" : "\n").append(l);
            TextView t = text(b.toString(), 11.5f, INK, false);
            t.setTypeface(Typeface.MONOSPACE);
            t.setTextIsSelectable(true);
            GradientDrawable g = new GradientDrawable();
            g.setColor(Color.rgb(248, 250, 252));
            g.setCornerRadius(dp(10));
            t.setBackground(g);
            t.setPadding(dp(8), dp(6), dp(8), dp(6));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMargins(0, dp(6), 0, 0);
            t.setLayoutParams(lp);
        }
        if (runs.size() > 15) text("… 더 오래된 " + (runs.size() - 15) + "건은 [복사]로 볼 수 있어요.", 12, GRAY, false);
        scrollView.post(() -> scrollView.scrollTo(0, 0));
    }

    private Button smallButton(String s, android.view.View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setOnClickListener(l);
        b.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return b;
    }

    /** 1.14 기억할 것 적기: 모든 앱에 쓰는 요령 (앱 이름을 넣으면 그 앱 것으로). */
    private void addTipDialog() {
        android.widget.EditText tip = new android.widget.EditText(this);
        tip.setHint("예: 내 파일에서 삭제는 파일을 길게 누르면 아래에 나와");
        tip.setMinLines(2);
        LinearLayout box = new LinearLayout(this);
        box.setPadding(dp(20), dp(8), dp(20), 0);
        box.addView(tip, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        new android.app.AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Light_Dialog_Alert)
                .setTitle("📘 기억할 것")
                .setView(box)
                .setPositiveButton("저장", (d, w) -> {
                    String t = tip.getText().toString().trim();
                    if (t.length() < 4) {
                        Toast.makeText(this, "조금 더 자세히 써 주세요", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    String[] app = CoachPolicy.mentionedApp(t, launcherApps());
                    CoachService.addTip(this, app == null ? "" : app[0], app == null ? "" : app[1], t);
                    render();
                })
                .setNegativeButton("취소", null)
                .show();
    }

    private java.util.List<String[]> launcherApps() {
        java.util.List<String[]> out = new java.util.ArrayList<>();
        try {
            android.content.pm.PackageManager pm = getPackageManager();
            Intent q = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
            for (android.content.pm.ResolveInfo ri : pm.queryIntentActivities(q, 0))
                if (ri.activityInfo != null) out.add(new String[]{ri.activityInfo.packageName, String.valueOf(ri.loadLabel(pm))});
        } catch (RuntimeException ignored) {
            // 목록을 못 읽음
        }
        return out;
    }

    /** 별명 추가 창: 부를 이름 + 카톡 채팅방 이름 (카톡 채팅 목록에 보이는 그대로). */
    private void addAlias() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(8), dp(20), 0);
        android.widget.EditText alias = new android.widget.EditText(this);
        alias.setHint("부를 이름 (예: 와이프)");
        alias.setSingleLine(true);
        android.widget.EditText room = new android.widget.EditText(this);
        room.setHint("카톡 채팅방 이름 그대로 (예: 세상에서 제일 좋은 여봉)");
        room.setSingleLine(true);
        box.addView(alias);
        box.addView(room);
        new android.app.AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Light_Dialog_Alert)
                .setTitle("💬 카톡 채팅방 별명")
                .setView(box)
                .setPositiveButton("저장", (d, w) -> {
                    String a = alias.getText().toString().trim(), r = room.getText().toString().trim();
                    if (a.isEmpty() || r.isEmpty()) {
                        Toast.makeText(this, "부를 이름과 채팅방 이름을 둘 다 써 주세요", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    CoachService.putAlias(this, a.length() > 20 ? a.substring(0, 20) : a, r.length() > 60 ? r.substring(0, 60) : r);
                    render();
                })
                .setNegativeButton("취소", null)
                .show();
    }

    private void openAccessibility() {
        try {
            startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (RuntimeException e) {
            Toast.makeText(this, "설정 → 접근성 → 설치된 앱 → 자비스 코치", Toast.LENGTH_LONG).show();
        }
    }

    private void checkServer() {
        final int my = ++seq;
        new Thread(() -> {
            CoachApi.Res r = CoachApi.get(getApplicationContext(), "/api/mobile_coach/status");
            String s;
            int color;
            final boolean login = r.code == 401;
            if (r.ok()) CoachService.serverOk(); // 로그인하고 돌아오면 얼굴의 빨간 '로그인 필요'를 바로 푼다
            if (login) {
                s = "로그인 필요 — 아래 [🔑 먼저 자비스에 로그인하기]";
                color = RED;
            } else if (r.ok()) {
                JSONObject m = r.body.optJSONObject("mobile_coach");
                if (m != null && !m.optBoolean("enabled", true)) {
                    s = "연결됨 · PC 쪽에서 모바일 코치가 꺼져 있어요";
                    color = GRAY;
                } else {
                    s = "연결됨 ✅" + (m == null ? "" : " · 오늘 팁 " + m.optInt("today_tips", 0) + "개 · 시키기 " + m.optInt("today_plans", 0) + "번")
                            + (!CoachService.chatBroke(getApplicationContext()).isEmpty() ? "\n🔒 대화 보호: ⚠ PC가 바깥 AI를 써서 멈춤" : CoachPrivate.promised(r.body) ? "\n🔒 대화 보호: 카톡·문자는 바깥 AI로 안 보냄 ✅" : "\n🔒 대화 보호: PC 확인 전이라 카톡·문자 내용은 안 보내요");
                    color = GREEN;
                }
            } else {
                s = r.why;
                color = RED;
            }
            runOnUiThread(() -> {
                if (my != seq || isFinishing()) return;
                server = s;
                serverColor = color;
                needLogin = login;
                render();
            });
        }, "coach-status").start();
    }

}
