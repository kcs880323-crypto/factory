package app.jarvis.urlapp;

import android.Manifest;
import android.app.Activity;
import android.os.Build;
import android.os.Bundle;
import android.view.View;

/** 손동작 포인터를 처음 켤 때 카메라 허락 창만 띄우는 투명한 창 (--hand). 허용하시면 바로 켠다. */
public class CoachCamActivity extends Activity {
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setContentView(new View(this));
        if (b != null) return; // 허락 창이 떠 있는 동안 다시 만들어짐
        if (Build.VERSION.SDK_INT >= 23 && !CoachPointer.allowed(this)) requestPermissions(new String[]{Manifest.permission.CAMERA}, CoachPointer.REQ_CAM);
        else done();
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] p, int[] r) {
        done();
    }

    private void done() {
        CoachService s = CoachService.instance;
        boolean ok = CoachPointer.allowed(this);
        finish();
        if (s == null) return;
        if (ok) s.pointer(true);
        else s.pointerNote("카메라를 허용하셔야 손동작을 쓸 수 있어요.\n폰 설정 → 앱 → 자비스 코치 → 권한 → 카메라에서 바꾸실 수 있어요.");
    }
}
