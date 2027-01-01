package app.jarvis.urlapp;

// 필요할 때 한 번만 위치를 잰다 (--location 앱, 1.49 — PC 요청 20261214-234935-server-6982: 카카오맵 길찾기·위치 공유를 앱 안에서도).
// 늘 따라다니지 않는다: 사이트가 window.urlappGetLocation() 을 부르거나, 이어폰 통화 모드에서 길찾기·위치 단서가 있는 질문을 할 때만
// 90초 안의 마지막 위치를 쓰고, 없으면 그 자리에서 한 번 잰다 (GPS·네트워크·fused 중 먼저 오는 것, 시간 제한). 백그라운드 위치 권한
// (ACCESS_BACKGROUND_LOCATION)은 쓰지 않는다 — 앱 화면이 보일 때, 또는 화면에서 켠 통화 모드(전경 서비스) 동안만.
// 결과 JSON: {lat, lon, accuracy(미터), age(ms), provider[, stale]} 또는 {error}: permission(권한 없음)·off(위치 꺼짐)·
// timeout(시간 안에 못 잼)·background(앱이 뒤에 있음)·unavailable(이 폰에 위치 기능 없음).

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Build;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

final class LocationOnce {
    static final long FRESH_MS = 90_000;        // 이만큼 안의 마지막 위치는 다시 재지 않고 쓴다
    static final long STALE_MAX_MS = 10 * 60_000L; // 시간 안에 못 재면 이만큼 안의 마지막 위치를 stale 로
    static final long ASK_TIMEOUT_MS = 4_000;   // 통화 모드 질문 때 한 번 재는 시간 (답이 늦어지지 않게)
    static final int MIN_TIMEOUT_MS = 1_000, MAX_TIMEOUT_MS = 30_000, DEFAULT_TIMEOUT_MS = 8_000;

    /** 길찾기·위치 단서 (PC 요청의 목록 — 띄어쓰기는 무시하고 본다). */
    static final String[] CUES = {"얼마나 걸", "어떻게 가", "길찾", "경로", "주변", "근처", "여기", "있는 곳", "날씨"};

    interface Done {
        void done(JSONObject r);
    }

    private LocationOnce() {
    }

    /** 질문에 길찾기·위치 단서가 있나 (띄어쓰기 무시). */
    static boolean wantsGeo(String question) {
        if (question == null || question.isEmpty()) return false;
        String t = question.replaceAll("\\s+", "");
        for (String c : CUES) {
            if (t.contains(c.replaceAll("\\s+", ""))) return true;
        }
        return false;
    }

    /** 사이트가 준 시간 제한을 1~30초로 (모르면 8초). */
    static int clampTimeout(long ms) {
        if (ms <= 0) return DEFAULT_TIMEOUT_MS;
        return (int) Math.max(MIN_TIMEOUT_MS, Math.min(MAX_TIMEOUT_MS, ms));
    }

    /**
     * 마지막 위치 후보들 중 쓸 것의 번호 (없으면 -1): maxAgeMs 안의 것만, 가장 새것에서 10초 안의 것들 중 정확도가 가장 좋은 것.
     * ages·accs 는 같은 길이 (정확도 모름은 0 이하 → 가장 나쁨으로).
     */
    static int pick(long[] ages, float[] accs, long maxAgeMs) {
        if (ages == null || accs == null) return -1;
        long freshest = Long.MAX_VALUE;
        for (long a : ages) if (a >= 0 && a <= maxAgeMs && a < freshest) freshest = a;
        if (freshest == Long.MAX_VALUE) return -1;
        int best = -1;
        float bestAcc = Float.MAX_VALUE;
        for (int i = 0; i < ages.length && i < accs.length; i++) {
            long a = ages[i];
            if (a < 0 || a > maxAgeMs || a - freshest > 10_000) continue;
            float acc = accs[i] > 0 ? accs[i] : Float.MAX_VALUE - 1;
            if (best < 0 || acc < bestAcc) {
                best = i;
                bestAcc = acc;
            }
        }
        return best;
    }

    /** 서버로 보낼 geo {lat, lon, accuracy} (위치 JSON 이 아니면 null). 소수 6자리(약 10cm)까지. */
    static JSONObject geoOf(JSONObject r) {
        if (r == null || !r.has("lat") || !r.has("lon")) return null;
        try {
            JSONObject g = new JSONObject();
            g.put("lat", round6(r.getDouble("lat")));
            g.put("lon", round6(r.getDouble("lon")));
            if (r.has("accuracy")) g.put("accuracy", r.optInt("accuracy", 0));
            return g;
        } catch (Exception e) {
            return null;
        }
    }

    /** 통화 모드 상태에 남길 한 줄: "sent:25m"·"stale:120m"·오류 이름. */
    static String note(JSONObject r) {
        if (r == null) return "none";
        if (r.has("lat")) return (r.optBoolean("stale", false) ? "stale:" : "sent:") + r.optInt("accuracy", 0) + "m";
        return r.optString("error", "none");
    }

    static double round6(double v) {
        return Math.round(v * 1e6) / 1e6;
    }

    static JSONObject err(String e) {
        JSONObject o = new JSONObject();
        try {
            o.put("error", e);
        } catch (Exception ignored) {
            // 글 하나
        }
        return o;
    }

    // ---------- 안드로이드 ----------

    static boolean granted(Context c) {
        try {
            return c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                    || c.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** 이 앱이 위치 권한을 선언했나 (--location 으로 만든 앱). */
    static boolean built(Context c) {
        try {
            String[] req = c.getPackageManager().getPackageInfo(c.getPackageName(), PackageManager.GET_PERMISSIONS).requestedPermissions;
            if (req == null) return false;
            for (String p : req) if (Manifest.permission.ACCESS_COARSE_LOCATION.equals(p)) return true;
        } catch (Exception ignored) {
            // 모름
        }
        return false;
    }

    /** 폰의 위치 스위치가 켜져 있나. */
    static boolean enabled(Context c) {
        LocationManager lm = c.getSystemService(LocationManager.class);
        return lm != null && servicesOn(lm);
    }

    private static boolean servicesOn(LocationManager lm) {
        try {
            if (Build.VERSION.SDK_INT >= 28) return lm.isLocationEnabled();
            return lm.isProviderEnabled(LocationManager.GPS_PROVIDER) || lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER);
        } catch (RuntimeException e) {
            return false;
        }
    }

    static JSONObject json(Location l) {
        JSONObject o = new JSONObject();
        try {
            o.put("lat", round6(l.getLatitude()));
            o.put("lon", round6(l.getLongitude()));
            o.put("accuracy", l.hasAccuracy() ? Math.round(l.getAccuracy()) : 0);
            o.put("age", Math.max(0, ageMs(l)));
            o.put("provider", l.getProvider() == null ? "" : l.getProvider());
        } catch (Exception ignored) {
            // 숫자뿐
        }
        return o;
    }

    private static long ageMs(Location l) {
        return (SystemClock.elapsedRealtimeNanos() - l.getElapsedRealtimeNanos()) / 1_000_000L;
    }

    /** 권한이 있을 때 폰이 알고 있는 마지막 위치 중 maxAgeMs 안의 가장 쓸 만한 것 (없으면 null). */
    static Location lastKnown(LocationManager lm, long maxAgeMs) {
        List<Location> ls = new ArrayList<>();
        try {
            for (String p : lm.getProviders(true)) {
                Location l = lm.getLastKnownLocation(p);
                if (l != null) ls.add(l);
            }
        } catch (SecurityException | IllegalArgumentException e) {
            return null;
        }
        long[] ages = new long[ls.size()];
        float[] accs = new float[ls.size()];
        for (int i = 0; i < ls.size(); i++) {
            ages[i] = ageMs(ls.get(i));
            accs[i] = ls.get(i).hasAccuracy() ? ls.get(i).getAccuracy() : 0;
        }
        int i = pick(ages, accs, maxAgeMs);
        return i < 0 ? null : ls.get(i);
    }

    /**
     * 한 번 잰다 (메인 스레드에서 부른다, done 도 메인에서). maxAgeMs 안의 마지막 위치가 있으면 그것을 바로,
     * 없으면 쓸 수 있는 위치 제공자마다 한 번씩 묻고 먼저 온 것을. timeoutMs 안에 못 재면 10분 안의 마지막 위치(stale) 또는 timeout.
     */
    static void get(Context ctx, long timeoutMs, long maxAgeMs, Done done) {
        Context c = ctx.getApplicationContext();
        LocationManager lm = c.getSystemService(LocationManager.class);
        if (lm == null) {
            done.done(err("unavailable"));
            return;
        }
        if (!granted(c)) {
            done.done(err("permission"));
            return;
        }
        if (!servicesOn(lm)) {
            done.done(err("off"));
            return;
        }
        Location last = lastKnown(lm, maxAgeMs);
        if (last != null) {
            done.done(json(last));
            return;
        }
        List<String> providers = new ArrayList<>();
        try {
            if (Build.VERSION.SDK_INT >= 31 && lm.hasProvider(LocationManager.FUSED_PROVIDER)
                    && lm.isProviderEnabled(LocationManager.FUSED_PROVIDER)) {
                providers.add(LocationManager.FUSED_PROVIDER);
            } else {
                if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) providers.add(LocationManager.GPS_PROVIDER);
                if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) providers.add(LocationManager.NETWORK_PROVIDER);
            }
        } catch (RuntimeException e) {
            providers.clear();
        }
        if (providers.isEmpty()) {
            done.done(err("off"));
            return;
        }
        Handler main = new Handler(Looper.getMainLooper());
        final boolean[] over = {false};
        final int[] left = {providers.size()};
        final CancellationSignal cancel = new CancellationSignal();
        final List<LocationListener> listeners = new ArrayList<>();
        final Runnable[] finish = new Runnable[1];
        java.util.function.Consumer<Location> got = l -> {
            if (over[0]) return;
            if (l == null) { // 이 제공자는 못 잼
                if (--left[0] <= 0) finish[0].run();
                return;
            }
            over[0] = true;
            stop(lm, cancel, listeners);
            done.done(json(l));
        };
        finish[0] = () -> { // 시간 끝·모두 못 잼
            if (over[0]) return;
            over[0] = true;
            stop(lm, cancel, listeners);
            Location old = lastKnown(lm, STALE_MAX_MS);
            if (old == null) {
                done.done(err("timeout"));
                return;
            }
            JSONObject o = json(old);
            try {
                o.put("stale", true);
            } catch (Exception ignored) {
                // 그대로
            }
            done.done(o);
        };
        try {
            for (String p : providers) {
                if (Build.VERSION.SDK_INT >= 30) {
                    lm.getCurrentLocation(p, cancel, c.getMainExecutor(), got);
                } else {
                    LocationListener ll = new LocationListener() {
                        @Override
                        public void onLocationChanged(Location l) {
                            got.accept(l);
                        }

                        @Override
                        public void onStatusChanged(String provider, int status, Bundle extras) {
                        }

                        @Override
                        public void onProviderEnabled(String provider) {
                        }

                        @Override
                        public void onProviderDisabled(String provider) {
                            got.accept(null);
                        }
                    };
                    listeners.add(ll);
                    lm.requestSingleUpdate(p, ll, Looper.getMainLooper());
                }
            }
        } catch (SecurityException e) {
            over[0] = true;
            stop(lm, cancel, listeners);
            done.done(err("permission"));
            return;
        } catch (RuntimeException e) {
            // 어떤 제공자가 안 됨 — 나머지·시간 끝을 기다린다
        }
        main.postDelayed(finish[0], timeoutMs);
    }

    private static void stop(LocationManager lm, CancellationSignal cancel, List<LocationListener> listeners) {
        try {
            cancel.cancel();
        } catch (RuntimeException ignored) {
            // 이미 끝
        }
        for (LocationListener l : listeners) {
            try {
                lm.removeUpdates(l);
            } catch (RuntimeException ignored) {
                // 이미 끝
            }
        }
    }

    /** 작업 스레드에서: 한 번 재기를 기다린다 (메인 스레드에서 부르지 않는다). */
    static JSONObject blocking(Context c, long timeoutMs, long maxAgeMs) {
        if (Looper.myLooper() == Looper.getMainLooper()) return err("unavailable");
        CountDownLatch latch = new CountDownLatch(1);
        JSONObject[] out = {null};
        new Handler(Looper.getMainLooper()).post(() -> get(c, timeoutMs, maxAgeMs, r -> {
            out[0] = r;
            latch.countDown();
        }));
        try {
            latch.await(timeoutMs + 1_500, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return out[0] == null ? err("timeout") : out[0];
    }

    /**
     * 통화 모드 질문(작업 스레드): 길찾기·위치 단서가 있고 위치 권한이 있을 때만 90초 안의 마지막 위치 또는 한 번 잰 값 (4초까지).
     * 단서가 없으면 null (재지 않는다), 있으면 결과 JSON (위치 또는 {error}).
     */
    static JSONObject forQuestion(Context c, String question) {
        if (!wantsGeo(question)) return null;
        if (!granted(c)) return err("permission");
        return blocking(c, ASK_TIMEOUT_MS, FRESH_MS);
    }
}
