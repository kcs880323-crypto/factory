package app.jarvis.urlapp;

// 1.58 떠 있는 창(CoachFloat)을 돕는 보이지 않는 창. 앞에 창이 있어야만 되는 일만 하고 바로 사라진다:
//  - 듣기(마이크), 위치 한 번 재기, 파일 고르기, 그리고 그 허락 창. "사용 중에만 허용"으로도 되고, 뒤에서 재는 권한은 쓰지 않는다.
//  - 손가락은 그대로 뒤 앱에 간다 (창 전체가 투명하고 눌리지 않는다).

import android.Manifest;
import android.app.Activity;
import android.content.ClipData;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.provider.Settings;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.view.View;
import android.view.WindowManager;
import android.widget.Toast;

import org.json.JSONObject;

import java.util.ArrayList;

public class CoachFloatActivity extends Activity implements CoachEar.Out {
    private static final int REQ_VOICE = 81, REQ_MIC = 82, REQ_FILES = 83, REQ_LOC = 84;
    private static CoachFloatActivity me;
    private static long offShownAt;

    private CoachEar ear;
    private boolean micAsked, locAsked, speaking, picking; // speaking = 폰의 음성 입력 창, picking = 파일 창
    private int asking, measuring; // asking = 떠 있는 허락 창(REQ_…)

    static void end() {
        if (me != null) me.finish();
    }

    static boolean finishEar() {
        return me != null && me.ear != null && me.ear.finish();
    }

    static void stopEar() {
        if (me == null) return;
        if (me.ear != null) me.ear.stop();
        me.rest();
    }

    private static CoachFloat card() {
        CoachService s = CoachService.instance;
        CoachFloat f = s == null ? null : s.floating;
        return f != null && f.up() ? f : null;
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        me = this;
        WindowManager.LayoutParams lp = getWindow().getAttributes();
        lp.alpha = 0f; // 온전히 투명해야 손가락이 뒤 앱으로 지나간다 (안드로이드 12+)
        lp.flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        getWindow().setAttributes(lp);
        setContentView(new View(this));
        ear = new CoachEar(this, this);
        work();
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        work();
    }

    /** 밀린 일을 한다. 허락 창은 한 번에 하나씩. */
    private void work() {
        CoachFloat f = card();
        if (f == null) {
            finish();
            return;
        }
        if (asking != 0 || speaking || picking) return; // 끝나면 다시 온다
        if (f.wantFiles() > 0) {
            pick(f);
            return;
        }
        if (f.hearing() && !ear.on()) {
            hear(f);
            if (asking != 0 || speaking) return;
        }
        for (String id : new ArrayList<>(f.places().keySet())) {
            if (f.places().get(id) < 0) continue; // 재는 중
            if (!LocationOnce.granted(this)) {
                if (!locAsked && Build.VERSION.SDK_INT >= 23) {
                    locAsked = true;
                    ask(f, REQ_LOC, Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION);
                    return;
                }
                f.located(id, LocationOnce.err("permission"));
                continue;
            }
            long ms = f.places().put(id, -1L);
            measuring++;
            LocationOnce.get(this, ms, LocationOnce.FRESH_MS, r -> {
                measuring--;
                CoachFloat g = card();
                if (g != null) g.located(id, r);
                if ("off".equals(r.optString("error"))) off(this);
                rest();
            });
        }
        rest();
    }

    /** 폰의 위치가 꺼져 있음: 앱이 대신 켤 수는 없어 켜는 화면을 열어 드린다 (1분에 한 번만). */
    static void off(Activity a) {
        long now = SystemClock.elapsedRealtime();
        if (offShownAt > 0 && now - offShownAt < 60_000) return;
        offShownAt = now;
        Toast.makeText(a, "폰의 위치가 꺼져 있어요 — 켜신 뒤 다시 물어봐 주세요", Toast.LENGTH_LONG).show();
        try {
            a.startActivity(new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (RuntimeException ignored) {
            // 설정 화면이 없는 기기
        }
    }

    /** 할 일이 없으면 사라진다. */
    private void rest() {
        if (isFinishing() || asking != 0 || speaking || picking || measuring > 0 || ear.on()) return;
        CoachFloat f = card();
        if (f != null && (f.wantFiles() > 0 || !f.places().isEmpty())) {
            getWindow().getDecorView().post(this::work);
            return;
        }
        finish();
        overridePendingTransition(0, 0);
    }

    private void ask(CoachFloat f, int req, String... perms) {
        asking = req;
        f.hold(true); // 허락 창을 카드가 가리지 않게
        requestPermissions(perms, req);
    }

    private void back() {
        CoachFloat f = card();
        if (f != null) f.hold(false);
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] perms, int[] res) {
        super.onRequestPermissionsResult(req, perms, res);
        if (req != asking) return;
        asking = 0;
        back();
        work();
    }

    // ---------- 듣기 ----------

    private void hear(CoachFloat f) {
        if (Build.VERSION.SDK_INT >= 23 && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            if (!micAsked) {
                micAsked = true;
                f.micAsk();
                ask(f, REQ_MIC, Manifest.permission.RECORD_AUDIO);
            } else dialog();
            return;
        }
        if (SpeechRecognizer.isRecognitionAvailable(this)) ear.start();
        else dialog();
    }

    @Override
    public void text(String t, boolean more) {
        CoachFloat f = card();
        if (f != null) f.words(t, more);
    }

    @Override
    public void done(String t) {
        CoachFloat f = card();
        if (f != null) f.ask(t);
        rest();
    }

    @Override
    public void fail(int error) {
        CoachFloat f = card();
        if (f != null) f.deaf(error);
        rest();
    }

    /** 마이크를 못 쓸 때: 폰의 음성 입력 창으로. */
    @Override
    public void dialog() {
        CoachFloat f = card();
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ko-KR")
                .putExtra(RecognizerIntent.EXTRA_PROMPT, "자비스에게 물어볼 말을 해 주세요");
        try {
            speaking = true;
            if (f != null) f.hold(true);
            startActivityForResult(i, REQ_VOICE);
        } catch (RuntimeException e) {
            speaking = false;
            back();
            if (f != null) f.deaf(SpeechRecognizer.ERROR_CLIENT);
            Toast.makeText(this, "이 폰에서 음성 입력을 쓸 수 없어요 — 카드에 글로 써 주세요", Toast.LENGTH_LONG).show();
            rest();
        }
    }

    // ---------- 파일 ----------

    private void pick(CoachFloat f) {
        Intent i = new Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE, f.wantFiles() == 2);
        try {
            picking = true;
            f.hold(true);
            startActivityForResult(Intent.createChooser(i, null), REQ_FILES);
        } catch (RuntimeException e) {
            picking = false;
            back();
            f.files((Uri[]) null);
            rest();
        }
    }

    @Override
    protected void onActivityResult(int req, int code, Intent data) {
        super.onActivityResult(req, code, data);
        CoachFloat f = card();
        if (req == REQ_VOICE) {
            speaking = false;
            back();
            ArrayList<String> r = data == null || code != RESULT_OK ? null : data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
            if (f != null) f.ask(r == null || r.isEmpty() ? "" : r.get(0));
        } else if (req == REQ_FILES) {
            picking = false;
            back();
            Uri[] got = null;
            ClipData c = code != RESULT_OK || data == null ? null : data.getClipData();
            if (c != null && c.getItemCount() > 0) {
                got = new Uri[c.getItemCount()];
                for (int k = 0; k < got.length; k++) got[k] = c.getItemAt(k).getUri();
            } else if (code == RESULT_OK && data != null && data.getData() != null) got = new Uri[]{data.getData()};
            if (f != null) f.files(got);
        }
        work();
    }

    // ---------- 뜨고 지기 ----------

    @Override
    protected void onStop() {
        super.onStop();
        if (asking == 0 && !speaking && !picking && !isFinishing()) finish(); // 홈 키 등으로 떠나심
    }

    @Override
    protected void onDestroy() {
        if (me == this) me = null;
        boolean heard = ear != null && ear.on() || asking == REQ_MIC || speaking, place = asking == REQ_LOC;
        if (ear != null) ear.stop();
        CoachFloat f = card();
        if (f != null && me == null) {
            if (asking != 0 || speaking || picking) f.hold(false);
            if (heard) f.deaf(0); // 하던 일만 정리한다 (방금 새로 부탁받은 일은 새 창이 한다)
            if (picking) f.files((Uri[]) null);
            for (String id : new ArrayList<>(f.places().keySet()))
                if (place || f.places().get(id) < 0) f.located(id, LocationOnce.err(place ? "permission" : "background"));
        }
        super.onDestroy();
    }
}
