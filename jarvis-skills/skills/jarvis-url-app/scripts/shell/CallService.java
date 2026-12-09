package app.jarvis.urlapp;

// 이어폰 통화 모드 (--call-mode, 2026-12-09 자비스 1.32): 전화처럼 이어폰으로 계속 대화한다 — 화면을 끄거나 폰을 주머니에 넣어도.
//
//  - 마이크를 쓰는 '전경 서비스'라 알림 줄에 '🎧 자비스 이어폰 통화 중 · [통화 종료]' 가 늘 보이고, CPU 가 잠들지 않게(PARTIAL_WAKE_LOCK) 한다.
//  - 블루투스 이어폰을 통화용(SCO·LE 헤드셋)으로 잡고(BtMic), 앱이 직접 AudioRecord(VOICE_COMMUNICATION, 16kHz 모노 16비트)로
//    그 이어폰 마이크에서 녹음한다 (setPreferredDevice — WebView 마이크·구글 음성 인식을 거치지 않는다. 삼성 폰에서 둘 다 이어폰 마이크를
//    따르지 않아 주머니 속 폰 마이크로 듣던 1.31 의 문제).
//  - 말 구간(CallAudio.Vad)을 찾아 WAV 로 사이트의 POST /api/stt (로그인 쿠키 + Origin) 에 보내 글로 받고, 보이지 않는 웹 화면의
//    window.urlappAsk(글, {session}) 로 묻고(CallAsker), 답을 통화 소리(USAGE_VOICE_COMMUNICATION)로 이어폰에 읽어 준 뒤 다시 듣는다.
//  - 끝: 알림의 [통화 종료], 앱의 끝내기(사이트 window.urlappCallMode(false)·바로가기·설정 창), 말로 "그만 / 통화 종료",
//    전화가 오면(소리 모드가 벨·통화로 바뀌면), 이어폰 연결이 끊기면, 30분 동안 말이 없으면 (배터리). 끝나면 이어폰·소리 모드를 되돌린다.
//  - 안드로이드 14+ 는 앱이 뒤에 있을 때 마이크 서비스를 새로 켤 수 없다 → 앱 화면·바로가기·설정 창에서만 켠다 (켠 뒤에는 화면이 꺼져도 계속).
//  - 소리는 이 앱의 사이트(자비스 PC)로만 간다. 녹음 파일은 남기지 않는다 (메모리에서 바로 보내고 버린다).

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioFocusRequest;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.media.ToneGenerator;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.webkit.CookieManager;
import android.webkit.WebSettings;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class CallService extends Service {
    static final String ACTION_START = "app.jarvis.urlapp.action.CALL_START";
    static final String ACTION_STOP = "app.jarvis.urlapp.action.CALL_STOP";
    static final String HOLDER = "callmode";
    private static final String CHANNEL = "urlapp_call";
    static final int NOTE_ID = 0x7401, END_ID = 0x7402;
    static final long ANSWER_TIMEOUT_MS = 90_000;
    static final long IDLE_END_MS = 30 * 60_000L;   // 이만큼 말이 없으면 끝 (배터리)
    static final long ECHO_MUTE_MS = 300;           // 읽기가 끝난 직후의 울림은 듣지 않는다
    static final long WAKE_MAX_MS = 4 * 3600_000L;
    private static final int RATE = CallAudio.RATE, FRAME = CallAudio.FRAME;

    interface Listener {
        void changed();
    }

    // ---- 같은 앱 안의 상태 (메인 스레드) ----
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ArrayList<Listener> listeners = new ArrayList<>();
    private static final ExecutorService NET = Executors.newSingleThreadExecutor();
    static volatile CallService running;
    private static boolean requested;                 // start() 를 불렀고 서비스가 아직 안 떴음
    private static boolean cancelled;                 // 뜨기 전에 끄라고 함 (뜨자마자 끈다 — 뜨기 전에 멈추면 안드로이드가 앱을 닫는다)
    static volatile int phase = CallAudio.OFF;
    private static String mic = "", micType = "", heard = "", answer = "", lastReason = "";
    private static long since;

    static boolean built(Context c) {
        return NotifyJob.config(c).optBoolean("call_mode", false);
    }

    static boolean on() {
        return running != null || requested;
    }

    /** 켠다 (앱 화면이 보일 때만 — 안드로이드 14+). null = 켰거나 이미 켜져 있음, 아니면 이유. 메인 스레드. */
    static String start(Context c) {
        if (!built(c)) return "이 앱에는 이어폰 통화 모드가 없어요.";
        if (c.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            lastReason = "no-permission";
            changed();
            return CallAudio.reasonText(lastReason);
        }
        if (cancelled && requested) { // 끄기를 취소하고 뜨는 대로 그대로 쓴다
            cancelled = false;
            return null;
        }
        if (on()) return null;
        try {
            Intent i = new Intent(c, CallService.class).setAction(ACTION_START);
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i);
            else c.startService(i);
        } catch (Exception e) { // ForegroundServiceStartNotAllowedException 등
            lastReason = "start-failed";
            changed();
            return CallAudio.reasonText(lastReason);
        }
        requested = true;
        cancelled = false;
        lastReason = "";
        heard = "";
        answer = "";
        mic = "";
        micType = "";
        phase = CallAudio.STARTING;
        since = System.currentTimeMillis();
        changed();
        MAIN.postDelayed(() -> { // 시스템이 조용히 안 띄웠으면
            if (requested && running == null) {
                requested = false;
                phase = CallAudio.OFF;
                lastReason = "start-failed";
                changed();
            }
        }, 10_000);
        return null;
    }

    /** 끈다. 메인 스레드. */
    static void stop(Context c, String why) {
        CallService r = running;
        if (r != null) {
            r.end(why == null ? "user" : why);
            return;
        }
        if (requested) {
            requested = false;
            cancelled = true;
            phase = CallAudio.OFF;
            lastReason = why == null ? "user" : why;
            changed();
        }
    }

    /** 사이트·설정 창에 보일 상태: {on, phase, mic, micType, since, heard, answer, reason, message, built}. */
    static JSONObject state(Context c) {
        JSONObject o = new JSONObject();
        try {
            o.put("on", on());
            o.put("phase", CallAudio.phaseName(phase));
            o.put("mic", mic);
            o.put("micType", micType);
            o.put("since", on() ? since : 0);
            o.put("heard", heard);
            o.put("answer", answer);
            o.put("reason", lastReason);
            o.put("message", CallAudio.reasonText(lastReason));
            o.put("built", built(c));
        } catch (Exception ignored) {
            // 값은 우리가 만든 것뿐
        }
        return o;
    }

    static String statusText() {
        if (!on()) return "";
        return CallAudio.phaseText(phase) + (mic.isEmpty() ? "" : " · 마이크: " + mic);
    }

    static String lastReason() {
        return lastReason;
    }

    static void addListener(Listener l) {
        if (l != null && !listeners.contains(l)) listeners.add(l);
    }

    static void removeListener(Listener l) {
        listeners.remove(l);
    }

    private static void changed() {
        for (Listener l : new ArrayList<>(listeners)) {
            try {
                l.changed();
            } catch (RuntimeException ignored) {
                // 받는 쪽 문제
            }
        }
    }

    // ---------- 서비스 ----------

    private AudioManager am;
    private PowerManager.WakeLock wake;
    private Object focusReq;                     // AudioFocusRequest (26+)
    private AudioManager.OnAudioFocusChangeListener focusL;
    private Voice voice;
    private CallAsker asker;
    private BtMic.Listener btL;
    private volatile Thread worker;
    private volatile boolean quit, listening, reroute;
    private int lastStartId;
    private volatile long muteUntil;
    private volatile AudioDeviceInfo preferred;
    private boolean began, ended, btUsed;
    private int seq, sttFails, runId;
    private String shown = "";

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        lastStartId = startId;
        String a = intent == null ? null : intent.getAction();
        if (ACTION_STOP.equals(a)) { // 알림의 [통화 종료]
            if (running == this) end("user");
            else if (!requested) stopSelf(startId);
            return START_NOT_STICKY;
        }
        try {
            Notification n = note();
            if (Build.VERSION.SDK_INT >= 29) startForeground(NOTE_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
            else startForeground(NOTE_ID, n);
        } catch (Exception e) { // 뒤에서 켜려 했거나 마이크 권한이 없음
            requested = false;
            cancelled = false;
            phase = CallAudio.OFF;
            lastReason = "start-failed";
            changed();
            stopSelf(startId);
            return START_NOT_STICKY;
        }
        if (running == this) return START_NOT_STICKY; // 이미 통화 중 (알림만 다시 걸었다)
        if (cancelled) { // 뜨기 전에 끄라고 했다
            cancelled = false;
            requested = false;
            dropForeground();
            stopSelf(startId);
            changed();
            return START_NOT_STICKY;
        }
        running = this;
        requested = false;
        begin();
        // 시스템이 서비스를 다시 살려도 뒤에서는 마이크를 못 켜므로 다시 시작하지 않는다
        return START_NOT_STICKY;
    }

    private void begin() {
        began = true;
        runId++;
        quit = false;
        ended = false;
        btUsed = false;
        sttFails = 0;
        am = (AudioManager) getSystemService(AUDIO_SERVICE);
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) nm.cancel(END_ID);
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        if (pm != null) {
            wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "urlapp:call");
            wake.setReferenceCounted(false);
            wake.acquire(WAKE_MAX_MS);
        }
        HotwordService.hold("callmode", true); // '하이 자비스'는 마이크를 놓는다
        requestFocus();
        voice = new Voice(this);
        asker = new CallAsker(this);
        asker.preload(); // 첫 질문이 빨리 가게 사이트를 미리 연다
        BtMic m = BtMic.get(this);
        btL = this::onBt;
        m.addListener(btL);
        setPhase(CallAudio.STARTING);
        final int run = runId;
        m.acquire(HOLDER, bt -> {
            if (ended || run != runId) return;
            btUsed = bt && BtMic.get(this).on();
            preferred = pickInput();
            worker = new Thread(this::recordLoop, "urlapp-call");
            worker.start();
            boolean ear = btUsed || BtMic.get(this).starting()
                    || "wired".equals(CallAudio.micKind(preferred == null ? 0 : preferred.getType()));
            say(ear ? "이어폰 통화 모드예요. 말씀하세요." : "이어폰이 연결되어 있지 않아 폰 마이크로 들어요. 말씀하세요.", this::listen);
        });
    }

    @Override
    public void onDestroy() {
        if (began && !ended) end("system"); // 시작도 안 한 채(끄기·실패) 내려가면 알릴 것 없음
        super.onDestroy();
    }

    /** 끝낸다 (메인 스레드). 이어폰·소리 모드·화면 깨우기를 모두 되돌린다. */
    void end(String reason) {
        if (ended) return;
        ended = true;
        quit = true;
        listening = false;
        lastReason = reason;
        if (voice != null) voice.destroy();
        if (asker != null) asker.destroy();
        BtMic m = BtMic.get(this);
        if (btL != null) m.removeListener(btL);
        m.release(HOLDER, 0);
        abandonFocus();
        HotwordService.hold("callmode", false);
        if (wake != null && wake.isHeld()) wake.release();
        if (running == this) running = null;
        worker = null;
        requested = false;
        phase = CallAudio.OFF;
        dropForeground();
        if (!"user".equals(reason) && !"voice".equals(reason)) endNote(reason);
        stopSelf(lastStartId); // 그 사이 새로 켜라고 했으면(더 새 요청) 멈추지 않는다
        changed();
    }

    @SuppressWarnings("deprecation") // 안드로이드 7 의 stopForeground(boolean)
    private void dropForeground() {
        try {
            if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE);
            else stopForeground(true);
        } catch (RuntimeException ignored) {
            // 이미 내려옴
        }
    }

    // ---------- 녹음 (작업 스레드) ----------

    private void recordLoop() {
        AudioRecord rec = openRecord();
        if (rec == null) {
            MAIN.post(() -> end("mic-failed"));
            return;
        }
        short[] buf = new short[FRAME];
        CallAudio.Vad vad = new CallAudio.Vad(RATE);
        long lastSpeech = SystemClock.elapsedRealtime(), lastCheck = 0;
        boolean wasHearing = false;
        int errors = 0;
        String routed = null;
        try {
            while (!quit && worker == Thread.currentThread()) {
                if (reroute) {
                    reroute = false;
                    setPreferred(rec, preferred);
                }
                int n = rec.read(buf, 0, FRAME);
                if (n <= 0) {
                    if (n < 0 && ++errors > 10) {
                        MAIN.post(() -> end("mic-failed"));
                        return;
                    }
                    SystemClock.sleep(20);
                    continue;
                }
                errors = 0;
                long now = SystemClock.elapsedRealtime();
                if (now - lastCheck >= 500) {
                    lastCheck = now;
                    if (CallAudio.phoneCall(am == null ? 0 : am.getMode())) {
                        MAIN.post(() -> end("phone-call"));
                        return;
                    }
                    AudioDeviceInfo d = Build.VERSION.SDK_INT >= 24 ? rec.getRoutedDevice() : null;
                    int type = d == null ? 0 : d.getType();
                    String label = CallAudio.micLabel(type, d == null ? "" : String.valueOf(d.getProductName()));
                    if (!label.equals(routed)) { // 실제로 녹음되는 마이크 (getRoutedDevice)
                        routed = label;
                        String kind = CallAudio.micKind(type);
                        MAIN.post(() -> setMic(label, kind));
                    }
                    if (!listening) lastSpeech = now; // 말이 없던 시간은 듣는 동안만 센다
                    else if (now - lastSpeech > IDLE_END_MS) {
                        MAIN.post(() -> end("idle"));
                        return;
                    }
                }
                if (!listening || now < muteUntil) {
                    if (wasHearing || vad.hearing()) vad.reset();
                    wasHearing = false;
                    continue;
                }
                byte[] utt = vad.offer(buf, n);
                boolean h = vad.hearing();
                if (h != wasHearing) {
                    wasHearing = h;
                    MAIN.post(() -> {
                        if (listening && !ended) setPhase(h ? CallAudio.HEARING : CallAudio.LISTENING);
                    });
                }
                if (utt != null) {
                    listening = false;
                    wasHearing = false;
                    lastSpeech = now;
                    MAIN.post(() -> heard(utt));
                }
            }
        } finally {
            try {
                rec.stop();
            } catch (RuntimeException ignored) {
                // 이미 멈춤
            }
            rec.release();
        }
    }

    private AudioRecord openRecord() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return null;
        try {
            int min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
            AudioRecord r = new AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION, RATE,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, Math.max(min, RATE)); // 0.5초 버퍼
            if (r.getState() != AudioRecord.STATE_INITIALIZED) {
                r.release();
                return null;
            }
            setPreferred(r, preferred);
            r.startRecording();
            if (r.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) {
                r.release();
                return null;
            }
            return r;
        } catch (Exception e) {
            return null;
        }
    }

    private static void setPreferred(AudioRecord r, AudioDeviceInfo d) {
        if (Build.VERSION.SDK_INT < 23) return;
        try {
            r.setPreferredDevice(d); // null 이면 폰이 고르는 기본 마이크
        } catch (RuntimeException ignored) {
            // 그 장치를 못 씀 — 기본 마이크로
        }
    }

    /** 녹음할 입력 장치 (메인 스레드): 붙은 블루투스 이어폰 > 유선 이어폰 > null(기본). */
    private AudioDeviceInfo pickInput() {
        if (Build.VERSION.SDK_INT < 23 || am == null) return null;
        try {
            AudioDeviceInfo[] ins = am.getDevices(AudioManager.GET_DEVICES_INPUTS);
            int[] t = new int[ins.length];
            String[] n = new String[ins.length];
            for (int i = 0; i < ins.length; i++) {
                t[i] = ins[i].getType();
                CharSequence p = ins[i].getProductName();
                String s = p == null ? "" : p.toString().trim();
                n[i] = s.length() > 40 ? s.substring(0, 40) : s;
            }
            BtMic m = BtMic.get(this);
            int i = CallAudio.pickInput(t, n, m.targetType(), m.device());
            return i < 0 ? null : ins[i];
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** 이어폰이 나중에 붙거나(1.5초 넘게 걸림) 끊겼을 때. */
    private void onBt(BtMic m) {
        if (ended) return;
        if (m.on()) {
            btUsed = true;
            preferred = pickInput();
            reroute = true;
            return;
        }
        if (btUsed && !m.holding(HOLDER)) end("lost".equals(m.reason()) ? "bt-lost" : "bt-off");
    }

    // ---------- 듣기 → 글 → 묻기 → 말하기 (메인 스레드) ----------

    private void listen() {
        if (ended) return;
        muteUntil = SystemClock.elapsedRealtime() + ECHO_MUTE_MS;
        setPhase(CallAudio.LISTENING);
        listening = true;
    }

    private void heard(byte[] pcm) {
        if (ended) return;
        setPhase(CallAudio.THINKING);
        beep(); // 들었다는 표시 (주머니 속에서 화면을 못 보니까)
        byte[] wavBytes = CallAudio.wav(pcm, RATE);
        Context app = getApplicationContext();
        NET.execute(() -> {
            Stt r = transcribe(app, wavBytes);
            MAIN.post(() -> sttDone(r));
        });
    }

    private void sttDone(Stt r) {
        if (ended) return;
        if (!r.ok) {
            if (CallAudio.loginLost(r.code)) {
                sayThenEnd(r.text, "login");
            } else if (++sttFails >= 3) {
                sayThenEnd(r.text + " 통화 모드를 끝낼게요.", "stt-failed");
            } else {
                say(r.text + " 다시 말씀해 주세요.", this::listen);
            }
            return;
        }
        sttFails = 0;
        String text = r.text;
        if (text.isEmpty()) { // 소음뿐이었음
            listen();
            return;
        }
        heard = clip(text, 200);
        answer = "";
        changed();
        if (CallAudio.isStop(text)) {
            sayThenEnd("통화 모드를 끝낼게요.", "voice");
            return;
        }
        asker.ask(text, ANSWER_TIMEOUT_MS, (ok, a) -> {
            if (ended) return;
            if (!ok) {
                say(a, this::listen);
                return;
            }
            answer = clip(a, 300);
            changed();
            String s = VoiceChat.speakable(a);
            if (s.isEmpty()) listen();
            else say(s, this::listen);
        });
    }

    private void say(String text, Runnable after) {
        if (ended) return;
        listening = false;
        setPhase(CallAudio.SPEAKING);
        final int my = ++seq;
        voice.speak("call" + my, text, "", 1f, 1f, ev -> {
            if ("tts-start".equals(ev.optString("type")) || ended || my != seq) return;
            after.run();
        });
    }

    private void sayThenEnd(String text, String reason) {
        say(text, () -> end(reason));
        final int run = runId;
        MAIN.postDelayed(() -> { // 읽기가 끝나지 않아도
            if (run == runId) end(reason);
        }, 12_000);
    }

    private void beep() {
        try {
            int stream = BtMic.get(this).on() ? AudioManager.STREAM_VOICE_CALL : AudioManager.STREAM_MUSIC;
            ToneGenerator g = new ToneGenerator(stream, 60);
            g.startTone(ToneGenerator.TONE_PROP_BEEP, 120);
            MAIN.postDelayed(g::release, 400);
        } catch (RuntimeException ignored) {
            // 소리 장치가 바쁨
        }
    }

    // ---------- /api/stt ----------

    static final class Stt {
        final boolean ok;
        final int code;
        final String text;

        Stt(boolean ok, int code, String text) {
            this.ok = ok;
            this.code = code;
            this.text = text == null ? "" : text;
        }
    }

    /** 사이트의 POST /api/stt 로 말을 글로 바꾼다 (작업 스레드). 실패면 말해 줄 이유. */
    static Stt transcribe(Context ctx, byte[] wavBytes) {
        String origin = AlarmSync.origin(ctx);
        if (origin == null) return new Stt(false, 0, "앱 설정에 주소가 없어요.");
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(origin + "/api/stt").openConnection();
            c.setConnectTimeout(10_000);
            c.setReadTimeout(45_000);
            c.setInstanceFollowRedirects(false); // 로그인 화면 등 다른 곳으로 넘기면 읽지 않는다
            c.setUseCaches(false);
            try {
                String cookie = CookieManager.getInstance().getCookie(origin + "/");
                if (cookie != null) c.setRequestProperty("Cookie", cookie);
                c.setRequestProperty("User-Agent", WebSettings.getDefaultUserAgent(ctx));
            } catch (RuntimeException ignored) {
                // 웹 화면 구성 요소를 쓸 수 없는 때 (업데이트 중 등)
            }
            byte[] body = CallAudio.sttBody(wavBytes).getBytes(StandardCharsets.UTF_8);
            c.setDoOutput(true);
            c.setRequestMethod("POST");
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            c.setRequestProperty("Accept", "application/json");
            c.setRequestProperty("Origin", origin); // 사이트의 '같은 출처' 검사
            c.setFixedLengthStreamingMode(body.length);
            try (OutputStream out = c.getOutputStream()) {
                out.write(body);
            }
            int code = c.getResponseCode();
            String resp = read(code >= 400 ? c.getErrorStream() : c.getInputStream());
            if (code == 200) return new Stt(true, code, CallAudio.sttText(resp));
            return new Stt(false, code, CallAudio.sttError(code, resp));
        } catch (Exception e) {
            return new Stt(false, 0, CallAudio.sttError(0, ""));
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private static String read(InputStream in) throws java.io.IOException {
        if (in == null) return "";
        try (InputStream s = in) {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] b = new byte[8192];
            int r;
            while ((r = s.read(b)) > 0 && o.size() < 65_536) o.write(b, 0, r);
            return new String(o.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    // ---------- 소리 초점 (음악은 멈추고, 전화가 오면 끝낸다) ----------

    private void requestFocus() {
        if (am == null) return;
        // 다른 앱의 소리(읽어 주기 엔진 포함)가 잠깐 가져가는 것은 그대로 두고, 전화(벨·통화)일 때만 끝낸다
        focusL = change -> {
            if (!ended && change < 0 && am != null && CallAudio.phoneCall(am.getMode())) end("phone-call");
        };
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                AudioFocusRequest r = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                        .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                        .setOnAudioFocusChangeListener(focusL, MAIN)
                        .build();
                am.requestAudioFocus(r);
                focusReq = r;
            } else {
                requestFocusOld();
            }
        } catch (RuntimeException ignored) {
            // 초점 없이도 돈다
        }
    }

    @SuppressWarnings("deprecation") // 안드로이드 7 의 방식
    private void requestFocusOld() {
        am.requestAudioFocus(focusL, AudioManager.STREAM_VOICE_CALL, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT);
    }

    @SuppressWarnings("deprecation")
    private void abandonFocus() {
        if (am == null || focusL == null) return;
        try {
            if (Build.VERSION.SDK_INT >= 26 && focusReq != null) am.abandonAudioFocusRequest((AudioFocusRequest) focusReq);
            else am.abandonAudioFocus(focusL);
        } catch (RuntimeException ignored) {
            // 이미 놓음
        }
        focusReq = null;
        focusL = null;
    }

    // ---------- 알림 ----------

    private void setPhase(int p) {
        phase = p;
        updateNote();
        changed();
    }

    private void setMic(String label, String kind) {
        if (ended) return;
        mic = label;
        micType = kind;
        updateNote();
        changed();
    }

    private void updateNote() {
        if (ended || running != this) return;
        String key = phase + "|" + mic;
        if (key.equals(shown)) return;
        shown = key;
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) nm.notify(NOTE_ID, note());
    }

    private Notification note() {
        channel(this);
        PendingIntent stop = PendingIntent.getService(this, 1, new Intent(this, CallService.class).setAction(ACTION_STOP),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        String sub = CallAudio.phaseText(phase == CallAudio.OFF ? CallAudio.STARTING : phase) + (mic.isEmpty() ? "" : " · " + mic);
        Notification.Builder b = builder(this)
                .setContentTitle("🎧 자비스 이어폰 통화 중")
                .setContentText(sub)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(true)
                .setWhen(since > 0 ? since : System.currentTimeMillis())
                .setUsesChronometer(true)
                .setCategory(Notification.CATEGORY_SERVICE)
                .addAction(new Notification.Action.Builder(null, "통화 종료", stop).build());
        Intent launch = getPackageManager().getLaunchIntentForPackage(getPackageName());
        if (launch != null) {
            b.setContentIntent(PendingIntent.getActivity(this, 0, launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
        }
        if (Build.VERSION.SDK_INT >= 31) b.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        return b.build();
    }

    /** 사용자가 끄지 않았는데 끝났을 때 (전화·이어폰 끊김·로그인 등): 이유를 알림으로 남긴다. */
    private void endNote(String reason) {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm == null) return;
        channel(this);
        Notification.Builder b = builder(this)
                .setContentTitle("🎧 이어폰 통화 모드를 끝냈어요")
                .setContentText(CallAudio.reasonText(reason))
                .setAutoCancel(true);
        if (Build.VERSION.SDK_INT >= 26) b.setTimeoutAfter(30 * 60_000L);
        Intent launch = getPackageManager().getLaunchIntentForPackage(getPackageName());
        if (launch != null) {
            b.setContentIntent(PendingIntent.getActivity(this, 2, launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
        }
        nm.notify(END_ID, b.build());
    }

    private static Notification.Builder builder(Context c) {
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, CHANNEL) : new Notification.Builder(c);
        int icon = c.getResources().getIdentifier("urlapp_call", "drawable", c.getPackageName());
        if (icon == 0) icon = c.getApplicationInfo().icon;
        b.setSmallIcon(icon);
        int accent = c.getResources().getIdentifier("widget_accent", "color", c.getPackageName());
        if (accent != 0) b.setColor(c.getColor(accent));
        return b;
    }

    private static void channel(Context c) {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager nm = (NotificationManager) c.getSystemService(NOTIFICATION_SERVICE);
        if (nm == null) return;
        NotificationChannel ch = new NotificationChannel(CHANNEL, "이어폰 통화 모드", NotificationManager.IMPORTANCE_LOW);
        ch.setShowBadge(false);
        ch.setSound(null, null);
        nm.createNotificationChannel(ch);
    }

    private static String clip(String s, int n) {
        String t = s == null ? "" : s.trim();
        return t.length() > n ? t.substring(0, n) + "…" : t;
    }
}
