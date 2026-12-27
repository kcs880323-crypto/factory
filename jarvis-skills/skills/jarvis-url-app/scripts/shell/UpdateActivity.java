package app.jarvis.urlapp;

// 1.58 앱 아이콘을 꾹 눌러 '업데이트' (찰스님: "앱 꾹 눌러서 자동 업그레이드할 수 있게 해 줘"). 앱 화면을 열지 않고 작은 창만 떠서
// 새 버전 확인 → 받기 → 설치까지 이어서 한다. 최신이면 최신이라고만 알리고 사라진다.
// '이 출처 허용'이 꺼져 있으면 켜는 화면으로 안내하고, 켜고 돌아오시면 이어서 한다.

import android.app.Activity;
import android.os.Bundle;

public class UpdateActivity extends Activity {
    private static UpdateActivity me;
    private boolean asked, left; // asked = 허용이 필요해 설정을 안내함

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        me = this;
        asked = !AppUpdater.allowed(this);
        if (b == null) AppUpdater.now(this, this::end);
        else finish(); // 하다가 창이 다시 만들어짐 (폰이 정리함)
    }

    /** 설치가 끝났거나(실패·취소 포함) UpdateReceiver 가 알려 옴. */
    static void done() {
        if (me != null) me.end();
    }

    @Override
    protected void onDestroy() {
        if (me == this) me = null;
        super.onDestroy();
    }

    private void end() {
        if (isFinishing()) return;
        finish();
        overridePendingTransition(0, 0);
    }

    @Override
    protected void onPause() {
        super.onPause();
        left = true;
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!asked || !left) return;
        left = false;
        if (AppUpdater.allowed(this)) {
            asked = false;
            AppUpdater.now(this, this::end);
        } else end(); // 켜지 않고 돌아오심
    }
}
