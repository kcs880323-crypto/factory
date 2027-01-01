package app.jarvis.urlapp;

// 블루투스 이어폰 통화 마이크 (--bt-mic, 2026-12-09 찰스님 "이어폰 마이크로 왜 전화하듯이 자비스한테 전달이 안 되지").
// 블루투스 이어폰(버즈·에어팟·차 핸즈프리)은 평소 A2DP(음악 전용)로 붙어 있어 마이크 길이 닫혀 있다 → 폰 본체 마이크로 듣게 된다.
// 웹(SpeechRecognition·getUserMedia)은 이 길을 바꿀 수 없어서, 앱이 듣는 동안만 통화용(SCO/HFP, LE 헤드셋)으로 바꾼다.
//   안드로이드 12+ : setMode(MODE_IN_COMMUNICATION) + getAvailableCommunicationDevices() 의 블루투스 SCO(또는 BLE 헤드셋)를
//                    setCommunicationDevice(장치) → 끝나면 clearCommunicationDevice() + setMode(MODE_NORMAL)
//   안드로이드 11 이하: setMode(MODE_IN_COMMUNICATION) + startBluetoothSco() + setBluetoothScoOn(true) → stopBluetoothSco()…
// 붙는 데 0.3~1.5초가 걸려서, 붙을 때까지(최대 1.5초) 기다렸다가 듣기를 시작한다 (첫 음절이 잘리지 않게, 붙은 뒤 0.2초 더).
// 누가 쓰는지(holder) 이름으로 세고, 아무도 안 쓰면 바로(또는 잠깐 뒤 — linger) 음악 길(A2DP)로 되돌린다.
// 지키는 것:
//   · 전화 통화 중이거나 다른 통화 앱이 쓰는 중(모드가 NORMAL 이 아님)이면 건드리지 않는다 (폰 마이크로 그대로)
//   · 권한·기기 문제(예외)는 조용히 폰 마이크로 — 앱이 죽지 않게
//   · 우리가 바꾼 모드만 되돌린다 (다른 앱이 그 사이 바꿨으면 그대로 둔다)
//   · 일반 대화(대화 창·사이트의 한 마디 듣기)에서 자동으로 쓰는 것은 설정 창(바로가기 '블루투스')에서 켤 때만 (1.34 부터 기본 끔 —
//     통화 길을 붙였다 뗄 때마다 버즈가 '띡' 소리를 내고 느려져서. 1.31~1.33 에서 켜져 있던 것도 1.34 로 올릴 때 한 번 끈다).
//     이어폰 통화 모드(CallService)는 사용자가 직접 켜는 것이라 이 설정과 상관없이 잡는다 (acquire(…, manual=true)).
// 메인 스레드에서만 부른다.

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

final class BtMic {
    static final String PREFS = "urlapp_btmic";
    static final String KEY_ON = "on", KEY_RESET = "reset134"; // 일반 대화 자동 사용 (기본 끔), 1.34 로 올릴 때 한 번 끄기 표시
    static final boolean DEFAULT_ON = false; // 1.34 (찰스님: 이어폰을 꽂아도 1.30 처럼 빠르고 '띡' 소리 없이)
    static final long WAIT_MS = 1500;   // 붙기를 기다리는 최대 시간 (넘으면 폰 마이크로 시작하고, 나중에 붙으면 그때부터 이어폰)
    static final long SETTLE_MS = 200;  // 붙은 뒤 첫 음절이 잘리지 않게 조금 더
    // AudioDeviceInfo 종류 (숫자로 — 옛 android.jar 로도 컴파일되게)
    static final int TYPE_BLUETOOTH_SCO = 7, TYPE_BLE_HEADSET = 26;
    // AudioManager 모드
    static final int MODE_NORMAL = 0, MODE_RINGTONE = 1, MODE_IN_CALL = 2, MODE_IN_COMMUNICATION = 3;

    interface Ready {
        /** bt: 이어폰 마이크로 바뀌었는지 (false 면 폰 마이크 — 이어폰이 없거나·꺼 두었거나·통화 중·아직 안 붙음). */
        void go(boolean bt);
    }

    interface Listener {
        void changed(BtMic m);
    }

    // ---------- 순수 (PC 에서 시험) ----------

    /** 통화용 장치 후보 중 고를 것: 블루투스 SCO 먼저, 없으면 BLE(LE 오디오) 헤드셋. 없으면 -1. */
    static int pick(int[] types) {
        if (types == null) return -1;
        for (int i = 0; i < types.length; i++) if (types[i] == TYPE_BLUETOOTH_SCO) return i;
        for (int i = 0; i < types.length; i++) if (types[i] == TYPE_BLE_HEADSET) return i;
        return -1;
    }

    /** 지금 모드에서 통화 길을 열어도 되는지: 보통 모드거나, 우리가 이미 바꿔 둔 통신 모드일 때만 (전화·다른 통화 앱 중이면 안 함). */
    static boolean canStart(int mode, boolean ours) {
        return mode == MODE_NORMAL || (ours && mode == MODE_IN_COMMUNICATION);
    }

    /** 사이트·설정 창에 보일 이유 (영문 짧은 말 → 한국어). */
    static String reasonText(String reason) {
        switch (reason == null ? "" : reason) {
            case "": return "";
            case "off": return "설정에서 꺼 두었어요";
            case "not-built": return "이 앱에는 이어폰 마이크 기능이 없어요";
            case "none": return "통화용으로 쓸 블루투스 이어폰이 연결돼 있지 않아요";
            case "busy": return "전화 통화 중(또는 다른 통화 앱이 쓰는 중)이라 폰 마이크로 들어요";
            case "refused": return "폰이 이어폰 마이크로 바꾸지 못했어요";
            case "failed": return "이어폰 마이크가 연결되지 않았어요";
            case "lost": return "이어폰 마이크 연결이 끊겼어요";
            case "unsupported": return "이 폰은 통화 외에 이어폰 마이크를 쓸 수 없어요";
            case "background": return "앱이 뒤에 있어 이어폰 마이크를 놓았어요";
            default: return "이어폰 마이크를 쓸 수 없어요";
        }
    }

    // ---------- 상태 ----------

    private static BtMic one;

    static BtMic get(Context ctx) {
        if (one == null) one = new BtMic(ctx.getApplicationContext());
        return one;
    }

    /** 이 앱에 이어폰 마이크 기능이 있는지 (--bt-mic 로 만든 앱). */
    static boolean built(Context ctx) {
        return NotifyJob.config(ctx).optBoolean("bt_mic", false);
    }

    private final Context app;
    private final AudioManager am;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final LinkedHashSet<String> holders = new LinkedHashSet<>();
    private final HashSet<String> manual = new HashSet<>(); // 설정과 상관없이 잡은 holder (이어폰 통화 모드)
    private final Map<String, Runnable> lingers = new HashMap<>();
    private final ArrayList<Ready> waiting = new ArrayList<>();
    private final ArrayList<Listener> listeners = new ArrayList<>();

    private int phase;            // 0 꺼짐, 1 붙는 중, 2 이어폰 마이크로 듣는 중
    private String device = "";   // 지금(또는 붙이는 중인) 이어폰 이름
    private String reason = "";   // 마지막으로 못 쓴 이유
    private boolean modeOurs;     // 모드를 우리가 바꿨는지
    private boolean legacy;       // 옛 방식(startBluetoothSco)으로 붙였는지
    private int targetId = -1;    // 12+: 고른 장치 id
    private int targetType;
    private boolean scoUp;        // SCO 소리 길이 붙어 있는지 (방송)
    private Object commListener;  // 12+: OnCommunicationDeviceChangedListener
    private BroadcastReceiver scoRx;
    private Runnable timeout;

    private BtMic(Context app) {
        this.app = app;
        this.am = (AudioManager) app.getSystemService(Context.AUDIO_SERVICE);
        try { // 1.34: 일반 대화 자동 사용을 한 번 끈다 (1.31~1.33 의 기본 켬 — '띡띡' 소리·느림)
            SharedPreferences p = prefs();
            if (!p.getBoolean(KEY_RESET, false)) p.edit().remove(KEY_ON).putBoolean(KEY_RESET, true).apply();
        } catch (RuntimeException ignored) {
            // 저장소를 못 씀 — 기본값(끔)
        }
    }

    SharedPreferences prefs() {
        return app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** 일반 대화에서 이어폰 마이크를 자동으로 쓰는지: 기능이 있고 설정에서 켰을 때만 (1.34 부터 기본 끔). */
    boolean enabled() {
        return built(app) && prefs().getBoolean(KEY_ON, DEFAULT_ON);
    }

    void setEnabled(boolean on) {
        prefs().edit().putBoolean(KEY_ON, on).apply();
        if (!on) { // 일반 대화가 잡은 것만 놓는다 (이어폰 통화 모드는 그대로)
            for (Iterator<String> it = holders.iterator(); it.hasNext(); ) {
                String k = it.next();
                if (manual.contains(k)) continue;
                it.remove();
                Runnable r = lingers.remove(k);
                if (r != null) h.removeCallbacks(r);
            }
            if (holders.isEmpty()) stop("off");
            else changed();
        } else {
            reason = "";
            changed();
        }
    }

    boolean on() {
        return phase == 2;
    }

    boolean starting() {
        return phase == 1;
    }

    String device() {
        return phase == 0 ? "" : device;
    }

    /** 붙은 이어폰의 소리 장치 종류 (SCO 7 · LE 헤드셋 26). 붙어 있지 않으면 0 — 이어폰 통화 모드가 녹음 장치를 고를 때. */
    int targetType() {
        return phase == 2 ? targetType : 0;
    }

    String reason() {
        return reason;
    }

    void addListener(Listener l) {
        if (l != null && !listeners.contains(l)) listeners.add(l);
    }

    void removeListener(Listener l) {
        listeners.remove(l);
    }

    /** 사이트에 보낼 상태: {on, starting, device, reason, message, enabled, built}. */
    JSONObject state() {
        JSONObject o = new JSONObject();
        try {
            o.put("on", on());
            o.put("starting", starting());
            o.put("device", device());
            o.put("reason", reason);
            o.put("message", reasonText(reason));
            o.put("enabled", enabled());
            o.put("built", built(app));
        } catch (Exception ignored) {
            // 값은 우리가 만든 것뿐
        }
        return o;
    }

    /** 지금 통화용으로 쓸 수 있는 블루투스 이어폰 이름들 (설정 창). */
    List<String> available() {
        List<String> out = new ArrayList<>();
        try {
            for (AudioDeviceInfo d : candidates()) {
                String n = name(d);
                if (!n.isEmpty() && !out.contains(n)) out.add(n);
            }
        } catch (RuntimeException ignored) {
            // 소리 장치를 못 읽음
        }
        return out;
    }

    JSONArray availableJson() {
        JSONArray a = new JSONArray();
        for (String n : available()) a.put(n);
        return a;
    }

    // ---------- 잡기·놓기 ----------

    /** holder 가 이어폰 마이크를 쓴다. ready 는 붙었거나(true)·못 붙였거나·1.5초가 지나면(false) 한 번 불린다 (메인 스레드, 다음 차례에). */
    void acquire(String holder, Ready ready) {
        acquire(holder, ready, false);
    }

    /** manual = 사용자가 직접 켠 것(이어폰 통화 모드) — 일반 대화 자동 사용 설정이 꺼져 있어도 잡는다. */
    void acquire(String holder, Ready ready, boolean manual) {
        Runnable l = lingers.remove(holder);
        if (l != null) h.removeCallbacks(l);
        if (manual ? !built(app) : !enabled()) {
            reason = built(app) ? "off" : "not-built";
            post(ready, false);
            return;
        }
        if (manual) this.manual.add(holder);
        else this.manual.remove(holder);
        holders.add(holder);
        if (phase == 2) {
            post(ready, true);
            return;
        }
        if (phase == 1) {
            if (ready != null) waiting.add(ready);
            return;
        }
        if (start()) {
            if (ready != null) waiting.add(ready);
        } else {
            holders.remove(holder); // 못 붙였으면 잡고 있지 않는다 (다음 acquire 가 다시 시도)
            this.manual.remove(holder);
            post(ready, false);
        }
    }

    /** holder 가 다 썼다. lingerMs 뒤에 놓는다 (그 사이 다시 잡으면 이어서 — 연속 대화에서 끊었다 붙였다 하지 않게). */
    void release(String holder, long lingerMs) {
        if (!holders.contains(holder)) return;
        Runnable old = lingers.remove(holder);
        if (old != null) h.removeCallbacks(old);
        if (lingerMs <= 0) {
            holders.remove(holder);
            manual.remove(holder);
            if (holders.isEmpty()) stop("");
            return;
        }
        Runnable later = () -> {
            lingers.remove(holder);
            holders.remove(holder);
            manual.remove(holder);
            if (holders.isEmpty()) stop("");
        };
        lingers.put(holder, later);
        h.postDelayed(later, lingerMs);
    }

    /** 이름이 prefix 로 시작하는 holder 를 모두 바로 놓는다 (화면이 뒤로 갈 때). */
    void releaseOwner(String prefix) {
        boolean any = false;
        for (Iterator<String> it = holders.iterator(); it.hasNext(); ) {
            String k = it.next();
            if (!k.startsWith(prefix)) continue;
            it.remove();
            manual.remove(k);
            Runnable r = lingers.remove(k);
            if (r != null) h.removeCallbacks(r);
            any = true;
        }
        if (any && holders.isEmpty()) stop("");
    }

    boolean holding(String holder) {
        return holders.contains(holder);
    }

    // ---------- 붙이기 ----------

    private boolean start() {
        reason = "";
        if (am == null) {
            reason = "unsupported";
            return false;
        }
        try {
            if (!canStart(am.getMode(), false)) {
                reason = "busy";
                return false;
            }
            boolean ok = Build.VERSION.SDK_INT >= 31 ? start31() : startLegacy();
            if (ok) changed();
            return ok;
        } catch (RuntimeException e) { // 권한(SecurityException)·기기 문제 → 폰 마이크로
            cleanup();
            reason = "failed";
            return false;
        }
    }

    private List<AudioDeviceInfo> candidates() {
        List<AudioDeviceInfo> out = new ArrayList<>();
        if (am == null) return out;
        if (Build.VERSION.SDK_INT >= 31) {
            for (AudioDeviceInfo d : am.getAvailableCommunicationDevices()) {
                int t = d.getType();
                if (t == TYPE_BLUETOOTH_SCO || t == TYPE_BLE_HEADSET) out.add(d);
            }
        } else {
            for (AudioDeviceInfo d : am.getDevices(AudioManager.GET_DEVICES_INPUTS)) {
                if (d.getType() == TYPE_BLUETOOTH_SCO) out.add(d);
            }
        }
        return out;
    }

    private boolean start31() {
        List<AudioDeviceInfo> list = am.getAvailableCommunicationDevices();
        int[] types = new int[list.size()];
        for (int i = 0; i < types.length; i++) types[i] = list.get(i).getType();
        int i = pick(types);
        if (i < 0) {
            reason = "none";
            return false;
        }
        AudioDeviceInfo d = list.get(i);
        targetId = d.getId();
        targetType = d.getType();
        device = name(d);
        if (am.getMode() == MODE_NORMAL) {
            am.setMode(MODE_IN_COMMUNICATION);
            modeOurs = true;
        }
        watchSco();
        AudioManager.OnCommunicationDeviceChangedListener l = dev -> {
            if (dev != null && dev.getId() == targetId) {
                if (phase == 1 && (targetType != TYPE_BLUETOOTH_SCO || scoUp)) connected();
            } else if (phase == 2) {
                lost();
            }
        };
        am.addOnCommunicationDeviceChangedListener(app.getMainExecutor(), l);
        commListener = l;
        if (!am.setCommunicationDevice(d)) {
            cleanup();
            reason = "refused";
            return false;
        }
        phase = 1;
        armTimeout();
        AudioDeviceInfo cur = am.getCommunicationDevice();
        if (cur != null && cur.getId() == targetId && (targetType != TYPE_BLUETOOTH_SCO || scoUp)) h.post(() -> {
            if (phase == 1) connected();
        });
        return true;
    }

    @SuppressWarnings("deprecation") // 안드로이드 11 이하의 방식 (12+ 는 setCommunicationDevice)
    private boolean startLegacy() {
        if (!am.isBluetoothScoAvailableOffCall()) {
            reason = "unsupported";
            return false;
        }
        AudioDeviceInfo found = null;
        for (AudioDeviceInfo d : am.getDevices(AudioManager.GET_DEVICES_INPUTS)) {
            if (d.getType() == TYPE_BLUETOOTH_SCO) {
                found = d;
                break;
            }
        }
        if (found == null) {
            reason = "none";
            return false;
        }
        device = name(found);
        targetType = TYPE_BLUETOOTH_SCO;
        watchSco();
        if (am.getMode() == MODE_NORMAL) {
            am.setMode(MODE_IN_COMMUNICATION);
            modeOurs = true;
        }
        legacy = true;
        phase = 1;
        am.startBluetoothSco();
        am.setBluetoothScoOn(true);
        armTimeout();
        if (scoUp) h.post(() -> {
            if (phase == 1) connected();
        });
        return true;
    }

    private void armTimeout() {
        if (timeout != null) h.removeCallbacks(timeout);
        timeout = () -> {
            timeout = null;
            if (phase != 1) return;
            // 12+: 방송이 늦거나 안 오는 기기 — 통화 장치가 이미 그 이어폰이면 붙은 것으로 본다
            if (Build.VERSION.SDK_INT >= 31 && targetId >= 0) {
                try {
                    AudioDeviceInfo cur = am.getCommunicationDevice();
                    if (cur != null && cur.getId() == targetId) {
                        connected();
                        return;
                    }
                } catch (RuntimeException ignored) {
                    // 못 읽음
                }
            }
            flush(false); // 기다리던 듣기는 폰 마이크로 시작 (나중에 붙으면 그때부터 이어폰)
        };
        h.postDelayed(timeout, WAIT_MS);
    }

    private void connected() {
        if (phase == 2) return;
        phase = 2;
        reason = "";
        if (timeout != null) {
            h.removeCallbacks(timeout);
            timeout = null;
        }
        changed();
        h.postDelayed(() -> flush(phase == 2), SETTLE_MS);
    }

    /** 붙어 있던 이어폰 마이크가 끊김 (이어폰을 뺌·전화가 옴). 잡고 있던 쪽은 그대로 두고 다음 acquire 가 다시 붙인다. */
    private void lost() {
        holders.clear();
        manual.clear();
        for (Runnable r : lingers.values()) h.removeCallbacks(r);
        lingers.clear();
        stop("lost");
    }

    private void watchSco() {
        if (scoRx != null) return;
        scoRx = new BroadcastReceiver() {
            @Override
            public void onReceive(Context c, Intent i) {
                int st = i.getIntExtra(AudioManager.EXTRA_SCO_AUDIO_STATE, AudioManager.SCO_AUDIO_STATE_ERROR);
                int prev = i.getIntExtra(AudioManager.EXTRA_SCO_AUDIO_PREVIOUS_STATE, AudioManager.SCO_AUDIO_STATE_ERROR);
                scoUp = st == AudioManager.SCO_AUDIO_STATE_CONNECTED;
                if (isInitialStickyBroadcast()) { // 지금 상태만 (예전에 있었던 실패를 이번 실패로 보지 않게)
                    if (scoUp && phase == 1 && targetType == TYPE_BLUETOOTH_SCO) h.post(() -> {
                        if (phase == 1 && (legacy || currentIsTarget())) connected();
                    });
                    return;
                }
                if (scoUp) {
                    if (phase == 1 && (legacy || currentIsTarget())) connected();
                } else if (st == AudioManager.SCO_AUDIO_STATE_DISCONNECTED) {
                    if (phase == 1 && legacy && prev == AudioManager.SCO_AUDIO_STATE_CONNECTING) {
                        stop("failed"); // 붙이려다 실패
                    } else if (phase == 2 && legacy) {
                        lost();
                    }
                }
            }
        };
        IntentFilter f = new IntentFilter(AudioManager.ACTION_SCO_AUDIO_STATE_UPDATED);
        try {
            if (Build.VERSION.SDK_INT >= 33) app.registerReceiver(scoRx, f, Context.RECEIVER_EXPORTED); // 시스템이 보낸다
            else app.registerReceiver(scoRx, f);
        } catch (RuntimeException e) {
            scoRx = null;
        }
    }

    private boolean currentIsTarget() {
        if (Build.VERSION.SDK_INT < 31 || targetId < 0) return false;
        try {
            AudioDeviceInfo cur = am.getCommunicationDevice();
            return cur != null && cur.getId() == targetId;
        } catch (RuntimeException e) {
            return false;
        }
    }

    // ---------- 되돌리기 ----------

    private void stop(String why) {
        boolean was = phase != 0 || modeOurs || legacy || commListener != null || scoRx != null;
        cleanup();
        if (why != null && !why.isEmpty()) reason = why;
        flush(false);
        if (was || (why != null && !why.isEmpty())) changed();
    }

    /** 통화 장치·SCO·모드·방송 받기를 모두 원래대로 (예외는 삼킨다). */
    @SuppressWarnings("deprecation") // 옛 방식 되돌리기
    private void cleanup() {
        if (timeout != null) {
            h.removeCallbacks(timeout);
            timeout = null;
        }
        if (am != null) {
            if (Build.VERSION.SDK_INT >= 31) {
                try {
                    if (commListener != null)
                        am.removeOnCommunicationDeviceChangedListener((AudioManager.OnCommunicationDeviceChangedListener) commListener);
                } catch (RuntimeException ignored) {
                    // 이미 빠짐
                }
                try {
                    if (targetId >= 0) am.clearCommunicationDevice();
                } catch (RuntimeException ignored) {
                    // 이미 풀림
                }
            }
            if (legacy) {
                try {
                    am.setBluetoothScoOn(false);
                    am.stopBluetoothSco();
                } catch (RuntimeException ignored) {
                    // 이미 끊김
                }
            }
            try {
                if (modeOurs && am.getMode() == MODE_IN_COMMUNICATION) am.setMode(MODE_NORMAL); // 그 사이 다른 앱이 바꿨으면 그대로
            } catch (RuntimeException ignored) {
                // 모드를 못 바꿈
            }
        }
        if (scoRx != null) {
            try {
                app.unregisterReceiver(scoRx);
            } catch (RuntimeException ignored) {
                // 이미 빠짐
            }
            scoRx = null;
        }
        commListener = null;
        phase = 0;
        legacy = false;
        modeOurs = false;
        targetId = -1;
        targetType = 0;
        scoUp = false;
    }

    // ---------- 도우미 ----------

    private void flush(boolean bt) {
        if (waiting.isEmpty()) return;
        ArrayList<Ready> w = new ArrayList<>(waiting);
        waiting.clear();
        for (Ready r : w) {
            try {
                r.go(bt);
            } catch (RuntimeException ignored) {
                // 받는 쪽 문제
            }
        }
    }

    private void post(Ready r, boolean bt) {
        if (r != null) h.post(() -> r.go(bt));
    }

    private void changed() {
        for (Listener l : new ArrayList<>(listeners)) {
            try {
                l.changed(this);
            } catch (RuntimeException ignored) {
                // 받는 쪽 문제
            }
        }
    }

    private static String name(AudioDeviceInfo d) {
        CharSequence n = d.getProductName();
        String s = n == null ? "" : n.toString().trim();
        return s.length() > 40 ? s.substring(0, 40) : s;
    }
}
