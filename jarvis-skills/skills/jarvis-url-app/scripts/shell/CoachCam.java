package app.jarvis.urlapp;

import android.accessibilityservice.AccessibilityService;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.hardware.HardwareBuffer;
import android.os.Build;
import android.util.Base64;
import android.view.Display;

import java.io.ByteArrayOutputStream;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * 1.38 화면 사진 찍기 (안드로이드 11+, 접근성 서비스의 화면 찍기). 앱 창 하나만 찍고(안드로이드 14+ 는 코치 얼굴·알림이 아예 안 찍힘),
 * 화면 크기의 빈 그림 위 제자리에 놓아 자리(x·y)가 늘 화면 기준이 되게 한다. 다른 앱 창·알림·자판 자리는 까맣게 덮는다.
 * 그림은 메모리에서만 다루고 바로 버린다 — 파일·갤러리에 남기지 않는다. 안드로이드 11 아래에서는 이 클래스를 부르지 않는다.
 */
final class CoachCam {
    private CoachCam() {
    }

    static final int SECURE = 6, SOON = 3; // AccessibilityService.ERROR_TAKE_SCREENSHOT_SECURE_WINDOW(14+) · …_INTERVAL_TIME_SHORT
    private static final long WAIT_S = 3;

    /** 찍을 것: 앱 창 번호·자리, 화면 크기, 덮을 자리들. */
    static final class Shot {
        int window = -1;
        Rect root = new Rect(), frame = new Rect();
        int W, H;
        List<Rect> cover;
        Rect part; // 1.42 이 부분만, 점 그대로 (폰 안에서 보고 버린다. 보낼 그림은 만들지 않는다)
        Runnable hide, show; // 안드로이드 11~13: 찍는 동안 코치 얼굴·말풍선을 감춘다
    }

    /** 앱 창 하나 (안드로이드 14+). 안 되면 화면 전체를 찍어 앱 창 자리만 남긴다. 부르는 스레드에서 기다린다(화면 스레드에서 부르지 않는다). */
    static CoachEye.Pic take(AccessibilityService s, Shot q) {
        long t0 = System.currentTimeMillis();
        CoachEye.Pic p = new CoachEye.Pic();
        p.W = q.W;
        p.H = q.H;
        try {
            int err = 1;
            if (Build.VERSION.SDK_INT >= 34 && q.window >= 0) {
                err = once(s, q, p, true);
                if (err == SECURE) {
                    p.why = "캡처가 막힌 화면";
                    return p;
                }
            }
            if (err != 0) {
                p.why = "";
                try {
                    if (q.hide != null) q.hide.run();
                    err = once(s, q, p, false);
                } finally {
                    if (q.show != null) q.show.run();
                }
            }
            if (err != 0 && p.why.isEmpty()) p.why = err == SECURE ? "캡처가 막힌 화면" : "찍지 못함 (" + err + ")";
        } catch (RuntimeException | OutOfMemoryError e) {
            p.b64 = "";
            p.why = "찍지 못함 (" + e.getClass().getSimpleName() + ")";
        }
        p.ms = (int) (System.currentTimeMillis() - t0);
        return p;
    }

    /** 한 번 찍기. 0 = 됨. 바로 앞에 찍어 '너무 이름'이면 잠깐 쉬고 한 번만 더. */
    private static int once(AccessibilityService s, Shot q, CoachEye.Pic p, boolean window) {
        int err = 1;
        for (int i = 0; i < 2; i++) {
            Got g = new Got();
            if (window) s.takeScreenshotOfWindow(q.window, Runnable::run, g);
            else s.takeScreenshot(Display.DEFAULT_DISPLAY, Runnable::run, g);
            AccessibilityService.ScreenshotResult r = g.await();
            if (r != null) {
                draw(r, q, p, window);
                return window && !p.ok() ? 1 : 0; // 창만 찍은 것이 비었으면(그림이 따로 그려지는 앱) 화면 전체로 한 번 더
            }
            err = g.err;
            if (err != SOON) break;
            try {
                Thread.sleep(360);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        return err;
    }

    private static final class Got implements AccessibilityService.TakeScreenshotCallback {
        private final CountDownLatch done = new CountDownLatch(1);
        private AccessibilityService.ScreenshotResult r;
        private boolean late;
        int err = 1;

        @Override
        public void onSuccess(AccessibilityService.ScreenshotResult x) {
            synchronized (this) {
                if (late) x.getHardwareBuffer().close(); // 기다리다 만 뒤에 온 그림은 바로 버린다
                else r = x;
            }
            done.countDown();
        }

        @Override
        public void onFailure(int code) {
            err = code;
            done.countDown();
        }

        AccessibilityService.ScreenshotResult await() {
            try {
                done.await(WAIT_S, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            synchronized (this) {
                late = true;
                return r;
            }
        }
    }

    private static void draw(AccessibilityService.ScreenshotResult r, Shot q, CoachEye.Pic p, boolean window) {
        Bitmap hard = null, soft = null, out = null, tiny = null;
        HardwareBuffer hb = r.getHardwareBuffer();
        try {
            hard = Bitmap.wrapHardwareBuffer(hb, r.getColorSpace());
            soft = hard == null ? null : hard.copy(Bitmap.Config.ARGB_8888, false); // 그래픽 메모리의 그림은 바로 그릴 수 없다
            if (soft == null) {
                p.why = "그림을 못 읽음";
                return;
            }
            int bw = soft.getWidth(), bh = soft.getHeight();
            if (q.part != null) {
                part(soft, q, p, window);
                return;
            }
            if (!window) { // 화면 전체를 찍었으면 그 크기가 진짜 화면 크기
                p.W = bw;
                p.H = bh;
            }
            int[] f = CoachEye.fit(p.W, p.H);
            out = Bitmap.createBitmap(f[0], f[1], Bitmap.Config.ARGB_8888);
            out.eraseColor(Color.BLACK);
            Canvas c = new Canvas(out);
            c.scale((float) f[0] / p.W, (float) f[1] / p.H);
            Rect in = place(q, bw, bh);
            Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
            if (window) {
                int[] at = CoachEye.place(bw, bh, in.left, in.top, in.right, in.bottom);
                p.frame = at;
                c.drawBitmap(soft, null, new Rect(at[0], at[1], at[2], at[3]), paint);
            } else {
                Rect only = new Rect(q.frame.isEmpty() ? q.root : q.frame);
                if (only.isEmpty()) only.set(0, 0, bw, bh);
                c.drawBitmap(soft, only, only, paint);
                p.frame = new int[]{only.left, only.top, only.right, only.bottom};
            }
            paint.setColor(Color.BLACK);
            p.cover.clear();
            if (q.cover != null) for (Rect x : q.cover) {
                c.drawRect(x, paint);
                p.cover.add(new int[]{x.left, x.top, x.right, x.bottom});
            }
            byte[] g = gray(tiny = Bitmap.createScaledBitmap(out, Math.max(1, f[0] / CoachEye.GRID), Math.max(1, f[1] / CoachEye.GRID), true));
            if (CoachEye.blank(g)) {
                p.why = "캡처가 막힌 화면"; // 안드로이드 11~13 은 막힌 화면을 까맣게 찍어 준다
                return;
            }
            ByteArrayOutputStream b = new ByteArrayOutputStream(160_000);
            if (!out.compress(Bitmap.CompressFormat.JPEG, CoachEye.QUALITY, b)) {
                p.why = "그림을 못 줄임";
                return;
            }
            p.w = f[0];
            p.h = f[1];
            p.gw = tiny.getWidth();
            p.gh = tiny.getHeight();
            p.g = g;
            p.bytes = b.size();
            p.b64 = Base64.encodeToString(b.toByteArray(), Base64.NO_WRAP);
        } finally {
            for (Bitmap x : new Bitmap[]{hard, soft, out, tiny}) if (x != null && !x.isRecycled()) x.recycle();
            hb.close();
        }
    }

    /** 찍힌 창 그림이 놓일 자리: 크기가 더 비슷한 쪽 (앱 화면·앱 창). */
    private static Rect place(Shot q, int bw, int bh) {
        return !q.root.isEmpty() && (q.frame.isEmpty() || Math.abs(q.root.width() - bw) + Math.abs(q.root.height() - bh) <= Math.abs(q.frame.width() - bw) + Math.abs(q.frame.height() - bh)) ? q.root : q.frame;
    }

    /** 1.42 신청서의 네모 칸을 보려고 그 부분의 점만 읽는다. */
    private static void part(Bitmap b, Shot q, CoachEye.Pic p, boolean window) {
        int bw = b.getWidth(), bh = b.getHeight();
        int left = 0, top = 0;
        double k = 1;
        if (window) {
            Rect in = place(q, bw, bh);
            int[] at = CoachEye.place(bw, bh, in.left, in.top, in.right, in.bottom);
            left = at[0];
            top = at[1];
            if (at[2] > at[0]) k = (double) bw / (at[2] - at[0]);
        }
        int l = Math.max(0, (int) ((q.part.left - left) * k)), t = Math.max(0, (int) ((q.part.top - top) * k));
        int r = Math.min(bw, (int) Math.ceil((q.part.right - left) * k)), z = Math.min(bh, (int) Math.ceil((q.part.bottom - top) * k));
        if (r - l < 6 || z - t < 6) {
            p.why = "볼 자리가 그림 밖";
            return;
        }
        int[] px = new int[(r - l) * (z - t)];
        b.getPixels(px, 0, r - l, l, t, r - l, z - t);
        p.pw = r - l;
        p.ph = z - t;
        p.pl = left + (int) Math.round(l / k);
        p.pt = top + (int) Math.round(t / k);
        p.k = k;
        p.px = px;
    }

    private static byte[] gray(Bitmap b) {
        int w = b.getWidth(), h = b.getHeight();
        int[] px = new int[w * h];
        b.getPixels(px, 0, w, 0, 0, w, h);
        byte[] g = new byte[px.length];
        for (int i = 0; i < px.length; i++) g[i] = (byte) ((((px[i] >> 16) & 255) * 30 + ((px[i] >> 8) & 255) * 59 + (px[i] & 255) * 11) / 100);
        return g;
    }
}
