package app.jarvis.urlapp;

// 이어폰 통화 모드 켜기·끄기 (--call-mode): 앱 아이콘 길게 누르기 바로가기 '이어폰 통화'와 설정 창의 단추가 연다.
// 화면 없이 잠깐 떴다가(마이크·알림 권한이 없으면 먼저 묻고) 통화 모드를 켜거나(꺼져 있을 때) 끈다(켜져 있을 때).
// 안드로이드 14+ 는 앱이 화면에 보일 때만 마이크 서비스를 켤 수 있어서 이 창을 거친다.

import android.Manifest;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.widget.Toast;

import java.util.ArrayList;

public class CallActivity extends Activity {
    static final String EXTRA_ACTION = "call";   // "start" | "stop" | 없음(켜져 있으면 끄고, 꺼져 있으면 켠다)
    private static final int REQ = 61;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        String want = getIntent() == null ? null : getIntent().getStringExtra(EXTRA_ACTION);
        if (!CallService.built(this)) {
            toast("이 앱에는 이어폰 통화 모드가 없어요.");
            finish();
            return;
        }
        if (CallService.on() && !"start".equals(want)) {
            CallService.stop(this, "user");
            toast("🎧 이어폰 통화 모드를 끝냈어요.");
            finish();
            return;
        }
        if ("stop".equals(want)) {
            finish();
            return;
        }
        ArrayList<String> ask = new ArrayList<>();
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            ask.add(Manifest.permission.RECORD_AUDIO);
        }
        // 알림 권한이 있어야 알림 줄의 [통화 종료] 단추가 보인다 (없어도 통화 모드는 돈다 — 말로 "그만")
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                && !getSharedPreferences("urlapp_call", MODE_PRIVATE).getBoolean("asked_notify", false)) {
            ask.add(Manifest.permission.POST_NOTIFICATIONS);
        }
        if (ask.isEmpty()) {
            go();
            return;
        }
        requestPermissions(ask.toArray(new String[0]), REQ);
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        super.onRequestPermissionsResult(code, perms, results);
        if (code != REQ) return;
        for (String p : perms) {
            if (Manifest.permission.POST_NOTIFICATIONS.equals(p)) {
                getSharedPreferences("urlapp_call", MODE_PRIVATE).edit().putBoolean("asked_notify", true).apply();
            }
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            go();
        } else {
            toast("마이크 권한이 있어야 이어폰 통화 모드를 쓸 수 있어요.");
            finish();
        }
    }

    private void go() {
        String err = CallService.start(this);
        toast(err == null ? "🎧 이어폰 통화 모드 — 화면을 꺼도 계속 들어요. 끝낼 땐 '그만' 또는 알림의 [통화 종료]." : err);
        finish();
    }

    private void toast(String s) {
        Toast.makeText(getApplicationContext(), s, Toast.LENGTH_LONG).show();
    }
}
