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
    private static final int INK = Color.rgb(15, 23, 42), GRAY = Color.rgb(100, 116, 139), GREEN = Color.rgb(22, 163, 74),
            RED = Color.rgb(220, 38, 38);
    private LinearLayout panel;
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

    @Override
    protected void onResume() {
        super.onResume();
        render();
        checkServer();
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
        boolean on = CoachService.on(this), acc = CoachService.accessibilityOn(this);
        text("👁 자비스 코치", 19, INK, true);
        text("보고 있는 앱에서 도움이 될 때만 작은 얼굴이 말풍선으로 조용히 알려 드리고, 🎙 시키기로 말하면 대신 눌러 드려요.", 13, GRAY, false);
        if (on && acc && !needLogin) {
            text("✅ 준비됐어요 — 다른 앱(쇼핑·지도·유튜브 등)을 열면 오른쪽 아래에 작은 얼굴이 떠요.", 13.5f, GREEN, true);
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
        auto.setText("자동으로 봐 주기 (화면이 바뀌면, 12초 간격) — 끄면 얼굴의 ✨ 지금 봐줘 때만");
        auto.setTextSize(13.5f);
        auto.setTextColor(INK);
        auto.setChecked(CoachService.auto(this));
        auto.setOnCheckedChangeListener((v, checked) -> CoachService.setAuto(this, checked));
        panel.addView(auto);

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
        text("🔒 지키는 것", 14, INK, true);
        text("· 은행·증권·카드·간편결제·인증서·비밀번호 앱은 읽지도, 서버로 보내지도, 시키지도 않아요 (0바이트).\n"
                + "· 카카오톡·텔레그램·문자는 평소엔 보지 않고, 🎙 시키기로 '카톡 보내 줘'라고 직접 말할 때만 열어요 — 보내기는 확인 카드에서 승인해야 해요.\n"
                + "· 비밀번호 칸의 글자는 보내지 않고, 코치가 입력하지도 않아요.\n"
                + "· 결제·구매·주문·송금·이체·전송·보내기·삭제·탈퇴 같은 버튼은 찰스님이 직접 [실행 허용]을 눌러야 눌러요.\n"
                + "· 얼굴을 길게 누르면 바로 꺼져요.", 12.5f, GRAY, false);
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
            final boolean login = r.code == 401 || r.code == 403;
            if (login) {
                s = "로그인 필요 — 아래 [🔑 먼저 자비스에 로그인하기]";
                color = RED;
            } else if (r.ok()) {
                JSONObject m = r.body.optJSONObject("mobile_coach");
                if (m != null && !m.optBoolean("enabled", true)) {
                    s = "연결됨 · PC 쪽에서 모바일 코치가 꺼져 있어요";
                    color = GRAY;
                } else {
                    s = "연결됨 ✅" + (m == null ? "" : " · 오늘 팁 " + m.optInt("today_tips", 0) + "개 · 시키기 " + m.optInt("today_plans", 0) + "번");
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
