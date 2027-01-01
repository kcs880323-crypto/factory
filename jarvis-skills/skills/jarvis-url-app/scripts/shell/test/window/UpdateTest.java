package app.jarvis.urlapp;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.AlertDialog;
import android.app.Application;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.provider.Settings;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLConnection;
import java.net.URLStreamHandler;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowAlertDialog;
import org.robolectric.shadows.ShadowPackageInstaller;
import org.robolectric.shadows.ShadowToast;

/** 1.58 앱 아이콘 꾹 누르기 → '업데이트' (UpdateActivity): 묻지 않고 확인·받기·설치까지. 인터넷은 흉내다. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {34, 35}, shadows = UpdateTest.Params.class)
public class UpdateTest {
    static final String AT = "https://up.example.net/r/app.json";
    static final List<Integer> action = new ArrayList<>();

    @Implements(PackageInstaller.SessionParams.class)
    public static class Params {
        @Implementation
        protected void setRequireUserAction(int a) {
            action.add(a);
        }
    }

    /** https 를 흉내 낸다 (시험 전체에서 한 번만 걸 수 있어 자바 속성으로 나눠 쓴다). */
    @SuppressWarnings("unchecked")
    static Map<String, byte[]> net() {
        Map<Object, Object> p = System.getProperties();
        if (p.get("urlapp.net") == null) {
            Map<String, byte[]> m = new HashMap<>();
            p.put("urlapp.net", m);
            URL.setURLStreamHandlerFactory(s -> !s.equals("https") ? null : new URLStreamHandler() {
                @Override
                protected URLConnection openConnection(URL u) {
                    String k = u.toString().replaceAll("\\?.*", "");
                    byte[] b = m.get(k);
                    return new HttpURLConnection(u) {
                        public void connect() {
                        }

                        public void disconnect() {
                        }

                        public boolean usingProxy() {
                            return false;
                        }

                        public int getResponseCode() {
                            return b == null ? 404 : 200;
                        }

                        public long getContentLengthLong() {
                            return b.length;
                        }

                        public InputStream getInputStream() {
                            return new ByteArrayInputStream(b);
                        }
                    };
                }
            });
        }
        return (Map<String, byte[]>) p.get("urlapp.net");
    }

    Application app;
    ActivityController<UpdateActivity> c;

    @Before
    public void before() throws Exception {
        app = RuntimeEnvironment.getApplication();
        net().clear();
        action.clear();
        android.content.pm.PackageInfo me = app.getPackageManager().getPackageInfo(app.getPackageName(), 0);
        me.setLongVersionCode(57);
        me.versionName = "1.57";
        shadowOf(app.getPackageManager()).installPackage(me);
        shadowOf(app.getPackageManager()).setCanRequestPackageInstalls(true);
    }

    @After
    public void after() {
        try {
            c.pause().stop().destroy();
        } catch (RuntimeException ignored) {
            // 이미 닫힘
        }
    }

    void offer(int code, String name) throws Exception {
        byte[] apk = new byte[200_000];
        new java.util.Random(7).nextBytes(apk);
        StringBuilder h = new StringBuilder();
        for (byte b : MessageDigest.getInstance("SHA-256").digest(apk)) h.append(String.format("%02x", b));
        net().put("https://up.example.net/r/app-v" + code + ".apk", apk);
        net().put(AT, new JSONObject().put("package", app.getPackageName()).put("version_code", code).put("version_name", name)
                .put("apk", "https://up.example.net/r/app-v" + code + ".apk").put("sha256", h.toString()).put("size", apk.length).toString().getBytes("UTF-8"));
    }

    void press() {
        c = Robolectric.buildActivity(UpdateActivity.class).setup();
    }

    /** 다른 줄에서 받는 일이 끝날 때까지. */
    boolean until(java.util.function.BooleanSupplier x) throws Exception {
        for (int i = 0; i < 100; i++) {
            WindowTest.idle(0);
            if (x.getAsBoolean()) return true;
            Thread.sleep(20);
        }
        return false;
    }

    static boolean said(String t) {
        String s = ShadowToast.getTextOfLatestToast();
        return s != null && s.contains(t);
    }

    static String box() {
        AlertDialog d = (AlertDialog) ShadowAlertDialog.getLatestDialog();
        return d == null || !d.isShowing() ? "" : shadowOf(d).getTitle() + "|" + shadowOf(d).getMessage();
    }

    int sessions() {
        return app.getPackageManager().getPackageInstaller().getMySessions().size();
    }

    @Test
    public void 새_버전이면_묻지_않고_설치까지() throws Exception {
        offer(58, "1.58");
        press();
        assertTrue(box() + ShadowToast.getTextOfLatestToast(), until(() -> box().contains("설치하는 중")));
        assertTrue(box(), box().contains("1.57 → 1.58"));
        assertEquals("확인 창 없이 해 달라고 부탁", "[" + PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED + "]", action.toString());
        assertEquals(1, sessions());
        assertFalse(c.get().isFinishing());
        app.sendBroadcast(new Intent(app, UpdateReceiver.class).setAction(UpdateReceiver.ACTION));
        new UpdateReceiver().onReceive(app, new Intent(UpdateReceiver.ACTION).putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_SUCCESS));
        assertTrue("끝나면 창도 사라진다", c.get().isFinishing() && said("업데이트했어요"));
    }

    @Test
    public void 폰이_확인을_바라면_설치_확인_창() throws Exception {
        offer(58, "1.58");
        press();
        assertTrue(until(() -> box().contains("설치하는 중")));
        Intent ask = new Intent("android.content.pm.action.CONFIRM_INSTALL");
        new UpdateReceiver().onReceive(app, new Intent(UpdateReceiver.ACTION).putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_PENDING_USER_ACTION).putExtra(Intent.EXTRA_INTENT, ask));
        assertEquals(ask.getAction(), shadowOf(app).getNextStartedActivity().getAction());
        assertFalse(c.get().isFinishing());
        new UpdateReceiver().onReceive(app, new Intent(UpdateReceiver.ACTION).putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE_ABORTED));
        assertTrue("취소하시면 조용히 사라진다", c.get().isFinishing());
    }

    @Test
    public void 최신이거나_못_닿으면_알리고_사라진다() throws Exception {
        offer(57, "1.57");
        press();
        assertTrue(until(() -> c.get().isFinishing()));
        assertTrue(ShadowToast.getTextOfLatestToast(), said("최신 버전이에요 (1.57)"));
        assertEquals(0, sessions());
        after();
        net().clear();
        press();
        assertTrue(until(() -> c.get().isFinishing()));
        assertTrue(ShadowToast.getTextOfLatestToast(), said("확인하지 못했어요 (HTTP 404)"));
    }

    @Test
    public void 받은_파일이_다르면_설치하지_않는다() throws Exception {
        offer(58, "1.58");
        net().get("https://up.example.net/r/app-v58.apk")[5] ^= 1;
        press();
        assertTrue(until(() -> box().contains("받지 못했어요")));
        assertTrue(box(), box().contains("검사값"));
        assertEquals(0, sessions());
        ShadowAlertDialog.getLatestAlertDialog().dismiss();
        WindowTest.idle(0);
        assertTrue(c.get().isFinishing());
    }

    @Test
    public void 설치_허용을_켜고_돌아오면_이어서() throws Exception {
        shadowOf(app.getPackageManager()).setCanRequestPackageInstalls(false);
        offer(58, "1.58");
        press();
        assertTrue(until(() -> box().contains("설치 허용이 한 번 필요해요")));
        ((AlertDialog) ShadowAlertDialog.getLatestDialog()).getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        WindowTest.idle(0);
        assertEquals(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, shadowOf(app).getNextStartedActivity().getAction());
        c.pause().stop();
        shadowOf(app.getPackageManager()).setCanRequestPackageInstalls(true);
        c.restart().start().resume();
        assertTrue(until(() -> box().contains("설치하는 중")));
        assertEquals(1, sessions());
        after();

        shadowOf(app.getPackageManager()).setCanRequestPackageInstalls(false);
        press();
        assertTrue(until(() -> box().contains("설치 허용이 한 번 필요해요")));
        ((AlertDialog) ShadowAlertDialog.getLatestDialog()).getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
        WindowTest.idle(0);
        assertTrue(c.get().isFinishing());
    }

    @Test
    public void 앱을_열_때의_확인은_전처럼_묻는다() throws Exception {
        offer(58, "1.58");
        ActivityController<android.app.Activity> x = Robolectric.buildActivity(android.app.Activity.class).setup();
        AppUpdater.check(x.get(), false);
        assertTrue(until(() -> box().contains("새 버전이 있어요")));
        assertEquals("누르시기 전에는 받지 않는다", 0, sessions());
        assertNotNull(x.get());
        ((AlertDialog) ShadowAlertDialog.getLatestDialog()).getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
        WindowTest.idle(300);
        assertEquals(0, sessions());
        assertNull(shadowOf(app).getNextStartedActivity());
        x.pause().stop().destroy();
        c = Robolectric.buildActivity(UpdateActivity.class);
    }
}
