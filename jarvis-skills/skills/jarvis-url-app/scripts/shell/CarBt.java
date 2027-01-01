package app.jarvis.urlapp;

// 차량 블루투스 → 운전 모드 자동 전환 (--car-bt, 2026-11-28 찰스님 "차에 타서 블루투스가 연결됐는데 운전 모드로 안 바뀐다").
// 웹 화면은 블루투스 기기 이름을 볼 수 없어서(WebView 보안), 앱이 연결된 기기 이름을 보고 사이트의 window.setCarMode(on, silent)를 부른다.
// 연결된 기기를 찾는 길 둘:
//   ① 소리 출력 장치(AudioManager — 블루투스 미디어·통화 장치의 이름): 권한 없이도 된다
//   ② 블루투스 프로필(A2DP·HFP 에 연결된 기기 이름·주소): 안드로이드 12+ 는 '근처 기기'(BLUETOOTH_CONNECT) 권한이 있을 때만
// 차로 보는 것: 이름이 패턴(기본 sportage|스포티지|kia|…)에 맞거나, 설정 화면에서 '차로 쓰기'를 고른 기기(주소).
// 짧은 영문 낱말(4자 이하 — kia·car·auto)은 낱말 단위로만 본다 (Nokia·Scarlet 이 잡히지 않게). 대소문자 무시.

import android.Manifest;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

public final class CarBt {
    static final String PREFS = "urlapp_car";
    public static final String DEFAULT_PATTERN = "sportage|스포티지|kia|기아|hyundai|현대|genesis|제네시스|car|auto";
    public static final int MAX_TOKENS = 20, TOKEN_MAX = 30;

    private CarBt() {
    }

    // ---------- 순수 (PC 에서 시험) ----------

    /** 패턴 → 낱말 목록 (| , 로 나눔, 소문자, 빈칸 정리, 중복·빈 것 빼고 20개·30자까지). */
    public static List<String> tokens(String pattern) {
        Set<String> out = new LinkedHashSet<>();
        for (String t : (pattern == null ? "" : pattern).split("[|,]")) {
            String s = t.replaceAll("[\\p{Cntrl}]+", " ").replaceAll("\\s+", " ").trim().toLowerCase(Locale.ROOT);
            if (s.isEmpty() || s.length() > TOKEN_MAX) continue;
            out.add(s);
            if (out.size() >= MAX_TOKENS) break;
        }
        return new ArrayList<>(out);
    }

    /** 기기 이름이 차 패턴에 맞는지. 4자 이하 영문·숫자 낱말은 낱말 단위, 나머지는 포함이면. */
    public static boolean matches(String name, String pattern) {
        if (name == null) return false;
        String n = name.toLowerCase(Locale.ROOT);
        for (String t : tokens(pattern)) {
            if (t.length() <= 4 && t.matches("[a-z0-9]+")) {
                if (Pattern.compile("(^|[^a-z0-9])" + Pattern.quote(t) + "($|[^a-z0-9])").matcher(n).find()) return true;
            } else if (n.contains(t)) {
                return true;
            }
        }
        return false;
    }

    /** 연결된 기기 중 차가 있는지 (이름 패턴 또는 고른 주소). */
    public static boolean isCar(List<String> names, List<String> addresses, String pattern, Set<String> chosen) {
        for (String a : addresses) if (a != null && chosen.contains(a.toUpperCase(Locale.ROOT))) return true;
        for (String n : names) if (matches(n, pattern)) return true;
        return false;
    }

    // ---------- 안드로이드 ----------

    static String pattern(Context ctx) {
        return NotifyJob.config(ctx).optString("car_bt", "").trim();
    }

    /** 이 앱에 차량 블루투스 기능이 있고 사용자가 끄지 않았는지. */
    static boolean enabled(Context ctx) {
        return !pattern(ctx).isEmpty() && prefs(ctx).getBoolean("auto", true);
    }

    static boolean built(Context ctx) {
        return !pattern(ctx).isEmpty();
    }

    static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** 블루투스 기기 이름·목록을 볼 수 있는지 (안드로이드 12+ '근처 기기' 권한). */
    static boolean permitted(Context ctx) {
        return Build.VERSION.SDK_INT < 31
                || ctx.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED;
    }

    static Set<String> chosen(Context ctx) {
        Set<String> out = new LinkedHashSet<>();
        for (String a : prefs(ctx).getStringSet("devices", new LinkedHashSet<>())) out.add(a.toUpperCase(Locale.ROOT));
        return out;
    }

    static void setChosen(Context ctx, String address, boolean on) {
        Set<String> s = new LinkedHashSet<>(chosen(ctx));
        if (on) s.add(address.toUpperCase(Locale.ROOT));
        else s.remove(address.toUpperCase(Locale.ROOT));
        prefs(ctx).edit().putStringSet("devices", s).apply();
    }

    interface Found {
        void done(List<String> names, List<String> addresses);
    }

    /** 지금 연결된 블루투스 기기의 이름·주소 (메인 스레드로, 2초 안에). 권한이 없으면 소리 장치에서 찾은 것만. */
    static void connected(Context ctx, Found found) {
        Context app = ctx.getApplicationContext();
        List<String> names = new ArrayList<>(), addrs = new ArrayList<>();
        audioDevices(app, names, addrs);
        Handler h = new Handler(Looper.getMainLooper());
        BluetoothAdapter adapter = null;
        if (permitted(app)) {
            try {
                BluetoothManager bm = (BluetoothManager) app.getSystemService(Context.BLUETOOTH_SERVICE);
                adapter = bm == null ? null : bm.getAdapter();
                if (adapter != null && !adapter.isEnabled()) adapter = null;
            } catch (RuntimeException e) {
                adapter = null;
            }
        }
        if (adapter == null) {
            h.post(() -> found.done(names, addrs));
            return;
        }
        final int[] left = {2};
        final boolean[] sent = {false};
        Runnable finish = () -> {
            if (sent[0]) return;
            sent[0] = true;
            found.done(names, addrs);
        };
        h.postDelayed(finish, 2000);
        BluetoothAdapter a = adapter;
        for (int profile : new int[] {BluetoothProfile.A2DP, BluetoothProfile.HEADSET}) {
            boolean asked;
            try {
                asked = a.getProfileProxy(app, new BluetoothProfile.ServiceListener() {
                    @Override
                    public void onServiceConnected(int p, BluetoothProfile proxy) {
                        try {
                            for (BluetoothDevice d : proxy.getConnectedDevices()) add(d, names, addrs);
                        } catch (RuntimeException ignored) {
                            // 권한이 막 꺼짐 등
                        }
                        try {
                            a.closeProfileProxy(p, proxy);
                        } catch (RuntimeException ignored) {
                            // 이미 닫힘
                        }
                        if (--left[0] <= 0) h.post(finish);
                    }

                    @Override
                    public void onServiceDisconnected(int p) {
                    }
                }, profile);
            } catch (RuntimeException e) {
                asked = false;
            }
            if (!asked && --left[0] <= 0) h.post(finish);
        }
    }

    private static void add(BluetoothDevice d, List<String> names, List<String> addrs) {
        try {
            String n = d.getName();
            if (n != null && !n.isEmpty() && !names.contains(n)) names.add(n);
            String a = d.getAddress();
            if (a != null && !addrs.contains(a)) addrs.add(a);
        } catch (RuntimeException ignored) {
            // 권한 없음
        }
    }

    /** 소리 출력·입력 장치 중 블루투스 (이름은 기기 이름 — 권한 없이 볼 수 있는 경우가 많다). */
    private static void audioDevices(Context ctx, List<String> names, List<String> addrs) {
        try {
            AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
            if (am == null) return;
            for (AudioDeviceInfo d : am.getDevices(AudioManager.GET_DEVICES_ALL)) {
                int t = d.getType();
                boolean bt = t == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || t == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
                        || (Build.VERSION.SDK_INT >= 31 && (t == AudioDeviceInfo.TYPE_BLE_HEADSET || t == AudioDeviceInfo.TYPE_BLE_SPEAKER));
                if (!bt) continue;
                CharSequence n = d.getProductName();
                if (n != null && n.length() > 0 && !names.contains(n.toString())) names.add(n.toString());
                if (Build.VERSION.SDK_INT >= 28) {
                    String a = d.getAddress();
                    if (a != null && !a.isEmpty() && !addrs.contains(a)) addrs.add(a);
                }
            }
        } catch (RuntimeException ignored) {
            // 소리 장치를 못 읽음
        }
    }

    /** 짝지은(페어링) 기기 목록: 이름·주소 (설정 화면용, 권한이 있을 때만). */
    static List<String[]> bonded(Context ctx) {
        List<String[]> out = new ArrayList<>();
        if (!permitted(ctx)) return out;
        try {
            BluetoothManager bm = (BluetoothManager) ctx.getSystemService(Context.BLUETOOTH_SERVICE);
            BluetoothAdapter a = bm == null ? null : bm.getAdapter();
            if (a == null) return out;
            for (BluetoothDevice d : a.getBondedDevices()) {
                String n = d.getName();
                out.add(new String[] {n == null || n.isEmpty() ? d.getAddress() : n, d.getAddress()});
            }
        } catch (RuntimeException ignored) {
            // 권한 없음·블루투스 꺼짐
        }
        return out;
    }
}
