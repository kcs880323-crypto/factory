package app.jarvis.urlapp;

// 모바일 라이브 코치의 [🎙 시키기] 창: 글로 쓰거나 [🎤 말로] (폰의 음성 입력 창 — 이 앱에 마이크 권한이 필요 없다).
// [시키기]를 누르면 창이 닫히고, 원래 보던 앱이 앞에 오면 코치가 그 화면에서 일을 시작한다 (CoachService.goal).
// 따로 작업 묶음(taskAffinity)이라 닫으면 자비스 코치 화면이 아니라 보던 앱으로 돌아간다.

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.speech.RecognizerIntent;
import android.view.Gravity;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;

public class CoachAskActivity extends Activity {
    private static final int REQ_VOICE = 61;
    private EditText input;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        getWindow().setDimAmount(0.45f);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE
                | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        FrameLayout root = new FrameLayout(this);
        root.setOnClickListener(v -> finish());
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(20), dp(18), dp(20), dp(12));
        panel.setClickable(true);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.WHITE);
        bg.setCornerRadius(dp(22));
        panel.setBackground(bg);

        TextView title = new TextView(this);
        title.setText("🎙 자비스 코치에게 시키기");
        title.setTextSize(17);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(Color.rgb(15, 23, 42));
        panel.addView(title);
        TextView hint = new TextView(this);
        hint.setText("예: 이 상품 낮은가격순으로 정렬해 줘 · 유튜브 열어서 아이유 검색해 줘 · 카톡으로 엄마한테 곧 도착 보내 줘\n"
                + "결제·전송·삭제 같은 버튼은 확인 카드에서 직접 승인해야 눌러요.");
        hint.setTextSize(12.5f);
        hint.setTextColor(Color.rgb(100, 116, 139));
        hint.setPadding(0, dp(6), 0, dp(8));
        panel.addView(hint);

        input = new EditText(this);
        input.setHint("무엇을 해 드릴까요?");
        input.setMinLines(2);
        input.setMaxLines(4);
        input.setImeOptions(EditorInfo.IME_ACTION_SEND);
        input.setOnEditorActionListener((v, id, e) -> {
            if (id == EditorInfo.IME_ACTION_SEND) {
                submit();
                return true;
            }
            return false;
        });
        panel.addView(input, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.END);
        row.setPadding(0, dp(8), 0, 0);
        row.addView(button("🎤 말로", v -> voice()));
        row.addView(button("취소", v -> finish()));
        Button go = button("시키기", v -> submit());
        go.setTypeface(Typeface.DEFAULT_BOLD);
        row.addView(go);
        panel.addView(row);

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        lp.setMargins(dp(18), dp(40), dp(18), dp(40));
        root.addView(panel, lp);
        setContentView(root);
        input.requestFocus();
        if (!CoachService.on(this) || CoachService.instance == null) {
            Toast.makeText(this, "자비스 코치가 꺼져 있어요 — 자비스 코치 앱을 열어 '코치 켜기'를 켜 주세요", Toast.LENGTH_LONG).show();
        }
    }

    private Button button(String text, android.view.View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setOnClickListener(l);
        return b;
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private void voice() {
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ko-KR")
                .putExtra(RecognizerIntent.EXTRA_PROMPT, "자비스 코치에게 시킬 일을 말해 주세요");
        try {
            startActivityForResult(i, REQ_VOICE);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "이 폰에서 음성 입력 창을 열 수 없어요 — 글로 써 주세요", Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onActivityResult(int req, int code, Intent data) {
        super.onActivityResult(req, code, data);
        if (req != REQ_VOICE || code != RESULT_OK || data == null) return;
        ArrayList<String> r = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
        if (r == null || r.isEmpty() || r.get(0) == null || r.get(0).trim().isEmpty()) return;
        input.setText(r.get(0).trim());
        input.setSelection(input.getText().length());
        submit(); // 말로 하면 바로 시킨다 (글로 고치려면 다시 열면 된다)
    }

    private void submit() {
        String t = input.getText().toString().trim();
        if (t.isEmpty()) return;
        if (!CoachService.goal(getApplicationContext(), t)) {
            Toast.makeText(this, "자비스 코치가 꺼져 있어요 — 자비스 코치 앱을 열어 '코치 켜기'를 켜 주세요", Toast.LENGTH_LONG).show();
            return;
        }
        finish();
        overridePendingTransition(0, 0);
    }
}
