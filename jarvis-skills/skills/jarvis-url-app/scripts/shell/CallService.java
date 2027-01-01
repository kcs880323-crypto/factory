package app.jarvis.urlapp;

// 이어폰 통화 모드 (--call-mode, 2026-12-09 자비스 1.32): 전화처럼 이어폰으로 계속 대화한다 — 화면을 끄거나 폰을 주머니에 넣어도.
//
//  - 마이크를 쓰는 '전경 서비스'라 알림 줄에 '🎧 자비스 이어폰 통화 중 · [통화 종료]' 가 늘 보이고, CPU 가 잠들지 않게(PARTIAL_WAKE_LOCK) 한다.
//  - 블루투스 이어폰을 통화용(SCO·LE 헤드셋)으로 잡고(BtMic), 앱이 직접 AudioRecord(VOICE_COMMUNICATION, 16kHz 모노 16비트)로
//    그 이어폰 마이크에서 녹음한다 (setPreferredDevice — WebView 마이크·구글 음성 인식을 거치지 않는다. 삼성 폰에서 둘 다 이어폰 마이크를
//    따르지 않아 주머니 속 폰 마이크로 듣던 1.31 의 문제).
//  - 말 구간(CallAudio.Vad)을 찾아 WAV 로 사이트의 POST /api/stt (로그인 쿠키 + Origin) 에 보내 글로 받고, 사이트의
//    POST /api/urlapp/ask {text, session} 로 바로 묻고(1.33 — 화면이 꺼지면 숨은 웹 화면이 멈춰 '생각 중'에 갇히던 1.32 문제),
//    답을 통화 소리(USAGE_VOICE_COMMUNICATION)로 이어폰에 읽어 준 뒤 다시 듣는다. 그 길이 없는 옛 사이트(404)만 숨은 웹 화면(CallAsker).
//  - 시작할 때 POST /api/stt/warm 으로 PC 의 음성 인식 모델을 미리 올린다 (첫 로딩 약 21초). 10분 넘게 쉬다 말하면 다시.
//  - 어떤 실패·예외·늦음이 있어도 '생각 중'·'말하는 중'에 갇히지 않는다: 한 차례마다 시간 제한(STALL_*)이 지나면 알리고 다시 듣는다.
//  - 읽는 크기는 TtsVolume(말하기 볼륨, 기본 70%) — 시스템 볼륨은 바꾸지 않는다. 통화 음량이 80% 이상이면 더 작게 읽고 시작할 때 알려 준다.
//  - 1.34: 사용자가 직접 켤 때만 이어폰을 통화용으로 잡는다 (일반 대화의 자동 전환 설정과 따로). 알아들음 '삑'은 기본 끔(설정 창에서 켬).
//  - 1.36 말 끊기 (통화 모드·이어폰 길은 그대로 두고 자비스가 읽던 말만 끊고 바로 듣기로):
//      · 말로 끼어들기(바지인, 설정 창 스위치 기본 켬): 말하는 동안에도 녹음은 열려 있다 (VOICE_COMMUNICATION + AcousticEchoCanceler·
//        1.38 부터 NoiseSuppressor 없음). 읽기 시작 0.4초 뒤부터 문턱을 넘는 소리가 0.35초 이어지면(CallAudio.Barge) 읽기를 끊고, 끊기 전 0.5초부터
//        그 말을 그대로 이어 녹음해 /api/stt 로 보낸다 (한 호흡). 에코 제거가 없거나 폰 스피커면 문턱을 높인다. '삑'은 넣지 않는다.
//      · 이어폰 단추 한 번(MediaSession — 통화 모드 동안만, 끝나면 바로 놓는다): HEADSETHOOK·재생/일시정지·정지.
//        통화 길이 단추로 끊긴 것 같으면(이어폰은 붙어 있는데 SCO 만 끊김) 끝내지 않고 다시 잡는다 (2분에 3번까지).
//      · 사이트의 window.urlappStopSpeak() (cutSpeech("web")).
//  - 1.37 목소리: 폰 고음질 TTS(기본 — Voice 가 삼성·구글 고음질·여성 톤을 고른다) 또는 PC 무료 Edge 뉴럴(설정 창 스위치):
//    문장마다 사이트의 POST /api/tts {"text", "engine":"edge"} MP3 를 받아(다음 문장은 트는 동안 미리) MediaPlayer 로 같은 소리 길에 튼다.
//    5초 안에 못 받거나 오류면 남은 글을 바로 폰 목소리로 읽고 2분 동안은 폰 목소리로 (끼어들기·단추·urlappStopSpeak 도 그대로 멈춘다).
//  - 1.38 주머니 속 지지직 줄이기: 녹음 스레드를 소리 우선순위(THREAD_PRIORITY_URGENT_AUDIO)로, 녹음 버퍼를 최소값의 4배·16KB 이상으로,
//    소음 줄이기(NoiseSuppressor)는 붙이지 않고(이어폰이 이미 다듬어서 겹치면 뭉개짐) 에코 제거는 말로 끼어들기를 쓸 때만,
//    이어폰 단추용 0.1초 무음은 말할 때마다가 아니라 통화 모드에서 처음 듣기 시작할 때 한 번만(읽기 시작과 겹치지 않게),
//    끼어들 수 없는 말(설정 꺼짐·끝내기 전 마지막 말)을 읽는 동안은 녹음(AudioRecord)을 멈춰 둔다. CPU 깨우기(PARTIAL_WAKE_LOCK)는 1.32 부터.
//  - 1.39 말하는 중 실시간 글자: 말을 듣는 동안(hearing) 1.2초 뒤부터 1.3초마다 지금까지의 녹음(최근 12초)을 사이트의
//    POST /api/stt/partial 로 보내(한 번에 한 건 — 앞 요청이 안 끝났으면 건너뜀, 3+4초 제한) 받은 중간 글자를 상태의 partial 로
//    (urlappcallmode 이벤트 → 사이트가 입력창에). 말이 끝나면 늦게 온 답은 버리고 partial 을 비운다. 최종 글은 예전처럼 /api/stt.
//    중간 글자가 실패해도 녹음·최종 인식에는 영향이 없다. 옛 사이트(404)면 그 통화 동안 보내지 않는다. 설정 창 스위치(기본 켬).
//  - 1.40 실시간 글자를 1초 안쪽으로: 안드로이드 13+ 에서 기기 안 음성 인식이 있으면 이 앱이 녹음한 이어폰 소리를 그 엔진에 직접 넣어
//    (LivePreview — 인터넷 없이) 중간 글자를 받는다. 안 되면(엔진 없음·한국어 데이터 없음·소리를 안 읽음·엔진이 마이크를 따로 잡음 등)
//    그 통화 동안 1.39 의 PC 중간 인식으로. 폰 인식에 넣는 말이라도 2초 안에 폰 글이 없으면 그 말은 PC 중간 인식도 보낸다(폰 글이 오면
//    PC 글로 덮지 않음). 상태에 partialSrc(마지막 말의 첫 글자 출처 phone·pc)·partialFirstMs(말 시작 → 첫 글자)·partialMs(PC 왕복)·previewNote.
//  - 1.41 (1.40 실사용: 실시간 글자는 맞는데 최종 글이 '…�T�…'로 깨짐 — 엔진이 소리 넣기를 무시하고 마이크를 따로 열어 이 앱 녹음이
//    흔들린 것으로 추정): 폰 인식은 통화 시작 때 점검(LivePreview.probe — 넣어 준 소리를 정말 읽나·녹음 수가 늘지 않나)을 통과해야 쓰고,
//    최종 인식 글에 깨진 글자(�)가 있거나 그 말 도중 엔진이 마이크를 따로 열었으면 자비스에 보내지 않고 다시 묻는다 (상태 sttGarbled).
//  - 1.42 (PC 요청 20261210-145552-server-174f — 실사용에서 폰 글 "마이크 테스트"가 PC 글 "많이 contested."로 덮임): 말이 끝나면
//    폰 인식의 마지막 글을 0.7초까지 기다려 3글자 이상이면 PC /api/stt 없이 그대로 /api/urlapp/ask (finalSrc=phone, finalReason=
//    phone_primary). 아니면 /api/stt 에 phone_text 와 함께, 응답의 garbled·low_confidence 면 폰 글(없으면 다시 묻기 —
//    CallAudio.pickFinal). PC 가 실패해도 폰 글이 있으면 그 글로. 설정 창에서 '늘 PC 로 다시 받아 적기'를 고를 수 있다.
//  - 1.43 (PC 요청 20261210-152157-server-6a71, 찰스님: "말하는 중간에 끊어 버린다 — 끝까지 듣고 끝나면 3초 뒤에 보내 줘"):
//    말 끝으로 보는 조용한 시간을 0.9초 → 3초(설정 창 1.5~5초, 상태 endSilenceMs)로, 한 말은 30초까지. 그 사이 쉬었다 이어 말하면
//    한 말로 이어 붙인다 (상태 mergedSegments). 폰 인식 엔진이 숨 쉬는 틈에 글을 확정하고 멈추면 같은 말 안에서 새 파이프로 다시 켜
//    조각 글을 이어 붙인다 (LivePreview). 말 뒤 0.5초 넘게 조용하면 상태 countdownSec 3·2·1. 바로 보내기: 말 끝 '보내'·'전송'
//    (앞 낱말이 '메일'·'철수한테'·'정리해서' 처럼 업무 지시면 제외 — CallAudio.sendTail) 뒤 0.4초 조용하면 그 낱말을 떼고 바로,
//    또는 사이트의 window.urlappCallSendNow(). 상태 endBy = silence·word·button·max.
//  - 1.44 (PC 요청 20261210-174234-server-68c0 — 1.43 실사용 17:35: 쉬어 가며 말한 세 조각 중 마지막 조각만 자비스에 감): 폰 엔진이
//    숨 쉬는 틈에 중간 글만 처음부터 새로 쓰는 것을 알아채 앞 글을 먼저 모은다 (LivePreview·CallAudio.Merge). 상태 mergedLengths =
//    폰 인식 조각별 글자 수 "12,18,24" (글은 없이 — 앞 조각이 빠졌는지 보는 진단용).
//  - 1.45 (PC 요청 20261210-183535-server-656e — 찰스님: "주머니에 넣고 말하면 잡음이 섞이고, 꺼내면 잘 들린다"): 녹음에 폰 기본
//    잡음 억제(NoiseSuppressor)·자동 음량(AutomaticGainControl)을 붙인다 (설정 창 '🔇 잡음 줄이기' — 둘 다(기본)·잡음 억제만·끔,
//    1.38 은 이어폰의 다듬기와 겹칠까 봐 뺐었다). 상태 noiseFx·ns·agc(실제로 붙었는지)·fxAvail. CPU 깨우기(PARTIAL_WAKE_LOCK)는
//    1.32 부터 통화 모드 동안 잡혀 있고 이제 30분마다 늘리며 상태 wakeLock 으로 보인다. 상태 routedMic = OS 가 실제로 녹음에 배정한
//    장치(getRoutedDevice, "bluetooth:제품명"), micFallback = 이어폰으로 듣기로 했는데 폰 마이크로 떨어짐, micSwitches = 통화 중 바뀐 횟수.
//    btDrops = 이 말(또는 마지막 말)에서 소리가 뚝 끊기거나(0) '딱' 튄 횟수 (CallAudio.DropMeter — 소리 모양으로 짐작한 진단),
//    btGaps·btClicks 는 그 나눔, btDropsTotal 은 통화 전체.
//  - 1.48 (PC 요청 20261211-084223-server-20cb·20261211-085239-server-9910 — 1.47 통화 모드에서 폰 실시간 인식이 한 번도 안 옴,
//    note=no-partials): 1.44 기준점으로 되돌린다. 잡음 줄이기 기본을 끔으로(설정 창에서 켤 때만 — 녹음은 1.44 처럼 에코 제거만),
//    1.48 첫 실행 때 한 번 noise_fx·폰 인식 '일주일 쉬기'를 지운다 (upgrade148). no-partials 는 그 통화만의 사정일 수 있어
//    3번 연달아일 때만 일주일 쉰다 (preview_np). previewNote 에 진단을 붙인다: "no-partials[busy8x3;silent=0;rec=2]"
//    (오류 이름·번호·횟수, 글 없던 2초 넘는 말 수, 폰 전체 녹음 수), 지난 통화 때문에 쉬는 중이면 "blocked:" 를 앞에.
//    상태 previewErrs = 이번 통화 폰 인식 오류 수. 통화 모드 동안은 앱의 다른 음성 인식(사이트 호출어·대화 창)이 돌지 않게 한다
//    (MainActivity·Voice — 같은 구글 인식 엔진이 둘이면 폰 인식이 '바쁨'으로 굶는다).
//  - 1.49 (PC 요청 20261214-234935-server-6982 — 카카오맵 길찾기·위치 공유): --location 앱에서 위치 권한이 있으면, 질문에 길찾기·위치
//    단서(얼마나 걸·어떻게 가·길찾·경로·주변·근처·여기·있는 곳·날씨)가 있을 때만 90초 안의 마지막 위치 또는 한 번 잰 값(4초까지)을
//    POST /api/urlapp/ask 의 geo {lat, lon, accuracy} 로 보낸다 (LocationOnce — 늘 따라다니지 않음). 주머니 속(화면 꺼짐)에서도 재도록
//    위치 권한이 있을 때 전경 서비스 종류에 location 을 더한다 (안 되면 마이크만으로). 상태 geo = 마지막 질문의 위치 결과
//    ("sent:25m"·"stale:120m"·"permission"·"off"·"timeout", 단서 없는 질문이면 "").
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
import android.media.AudioTrack;
import android.media.MediaDataSource;
import android.media.MediaPlayer;
import android.media.MediaRecorder;
import android.media.ToneGenerator;
import android.media.audiofx.AcousticEchoCanceler;
import android.media.audiofx.AutomaticGainControl;
import android.media.audiofx.NoiseSuppressor;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.view.KeyEvent;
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
    static final long ANSWER_TIMEOUT_MS = 90_000;  // 숨은 웹 화면으로 물을 때 (옛 사이트)
    static final int STT_CONNECT_MS = 10_000, STT_READ_MS = 45_000;  // 첫 모델 로딩(약 21초)도 기다린다
    static final int ASK_CONNECT_MS = 10_000, ASK_READ_MS = 95_000;
    static final long STALL_THINK_MS = STT_CONNECT_MS + STT_READ_MS + ASK_CONNECT_MS + ASK_READ_MS + 15_000L; // 생각 중 한계
    static final long REWARM_AFTER_MS = 10 * 60_000L; // 이만큼 쉬었다 말하면 음성 인식을 다시 데운다 (PC 가 15분 뒤 내린다)
    static final long IDLE_END_MS = 30 * 60_000L;   // 이만큼 말이 없으면 끝 (배터리)
    static final long ECHO_MUTE_MS = 300;           // 읽기가 끝난 직후의 울림은 듣지 않는다
    static final long WAKE_MAX_MS = 4 * 3600_000L;
    static final long WAKE_RENEW_MS = 30 * 60_000L; // 1.45: 이만큼마다 CPU 깨우기를 다시 4시간으로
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
    private static String interrupt = "", aecState = ""; // 1.36: 마지막으로 말을 끊은 방법(voice·button·web·sco), 에코 제거(on·off·none — 1.38: 끼어들기를 끄면 off)
    private static String voiceUsed = "";                // 1.37: 마지막으로 읽은 목소리 (edge·phone)
    static final int TTS_CONNECT_MS = 5000, TTS_READ_MS = 5000; // PC 목소리를 이만큼 못 받으면 폰 목소리로
    static final long EDGE_BACKOFF_MS = 120_000;
    private static final ExecutorService TTS_NET = Executors.newSingleThreadExecutor();
    private static final ExecutorService PARTIAL_NET = Executors.newSingleThreadExecutor(); // 1.39: 최종 인식(NET)과 따로
    private static volatile String partialText = "";     // 1.39: 말하는 중 중간 글자 (듣는 중에만)
    private static volatile String partialSrc = "", previewNote = ""; // 1.40: 지금 쓰는 실시간 글자 길(phone·pc), 폰 인식을 못 쓴 이유
    private static volatile long partialFirstMs, partialMs;            // 1.40: 마지막 말의 '말 시작 → 첫 글자', PC 중간 인식 왕복
    private static volatile int garbledCount;                          // 1.41: 이번 통화에서 깨진 글·겹친 말로 다시 물은 횟수
    private static volatile String finalSrc = "", finalReason = "";   // 1.42: 마지막 말을 자비스에 보낸 글의 출처(phone·server)·이유
    private static volatile int countdownSec, vadPieces, phonePieces;  // 1.43: 보내기까지 남은 초·이어 붙인 조각 수(녹음·폰 인식)
    private static volatile String endBy = "";                         // 1.43: 마지막 말이 끝난 방법 (silence·word·button·max)
    private static volatile String mergedLengths = "";                 // 1.44: 폰 인식 조각별 글자 수 (진단용 — 글은 없이)
    private static volatile String lastGeo = "";                       // 1.49: 마지막 질문의 위치 결과 (상태 geo)
    private static volatile Boolean locBuilt;                          // 1.49: 이 앱이 위치 권한을 선언했나 (--location)

    static boolean locationBuilt(Context c) {
        Boolean b = locBuilt;
        if (b == null) locBuilt = b = LocationOnce.built(c);
        return b;
    }
    private static volatile boolean nsOn, agcOn, micFallback;          // 1.45: 잡음 억제·자동 음량이 실제로 붙었나, 폰 마이크로 떨어졌나
    private static volatile String fxAvail = "", routedMic = "";       // 1.45: 폰이 가진 효과(ns,agc,aec), 실제 녹음 장치 (종류:제품명)
    private static volatile int micSwitches, btDrops, btGaps, btClicks, btDropsTotal; // 1.45: 녹음 장치가 바뀐 횟수, 끊김 진단
    private static long since, interruptAt;

    static boolean built(Context c) {
        return NotifyJob.config(c).optBoolean("call_mode", false);
    }

    /** 알아들음 '삑' 소리 (기본 끔 — 1.34). */
    static boolean beepOn(Context c) {
        return c.getApplicationContext().getSharedPreferences("urlapp_call", Context.MODE_PRIVATE).getBoolean("beep", false);
    }

    /** 1.36 말로 끼어들기 (설정 창 스위치, 기본 켬). */
    static boolean bargeOn(Context c) {
        return c.getSharedPreferences("urlapp_call", MODE_PRIVATE).getBoolean("barge", true);
    }

    static void setBarge(Context c, boolean on) {
        c.getSharedPreferences("urlapp_call", MODE_PRIVATE).edit().putBoolean("barge", on).apply();
        changed();
    }

    /**
     * 사이트(window.urlappStopSpeak)·이어폰 단추: 자비스가 읽던 말만 끊고 바로 듣기로 — 통화 모드·이어폰 길(SCO)은 그대로 (메인 스레드).
     * 말하는 중이 아니면 아무것도 하지 않고 false.
     */
    static boolean cutSpeech(String how) {
        CallService r = running;
        return r != null && r.cut(how);
    }

    /** 1.37 통화 목소리: true = PC 무료 Edge 뉴럴(/api/tts), false = 폰 고음질 TTS (기본). */
    /** 1.39 말하는 중 실시간 글자 (설정 창 스위치, 기본 켬). */
    static boolean partialOn(Context c) {
        return c.getSharedPreferences("urlapp_call", MODE_PRIVATE).getBoolean("partial", true);
    }

    /** 1.42 자비스로 보낼 글: phone(폰 인식 글이 3글자 이상이면 그대로 — 기본) 또는 pc(늘 PC 로 다시 받아 적기). */
    static boolean finalPhone(Context c) {
        return !"pc".equals(c.getSharedPreferences("urlapp_call", MODE_PRIVATE).getString("final_src", "phone"));
    }

    static void setFinalPhone(Context c, boolean phone) {
        c.getSharedPreferences("urlapp_call", MODE_PRIVATE).edit().putString("final_src", phone ? "phone" : "pc").apply();
        changed();
    }

    static String finalSrc() {
        return finalSrc;
    }

    static String finalReason() {
        return finalReason;
    }

    /** 1.45 잡음 줄이기: both(잡음 억제+자동 음량) · ns(잡음 억제만) · off (설정 창 — 1.48 부터 기본 off). */
    static String noiseFx(Context c) {
        upgrade148(c);
        return CallAudio.noiseFx(c.getSharedPreferences("urlapp_call", MODE_PRIVATE).getString("noise_fx", CallAudio.NOISE_FX_DEFAULT));
    }

    private static volatile boolean upgraded148;

    /**
     * 1.48 첫 실행 때 한 번: 1.45~1.47 의 잡음 줄이기 설정과 폰 인식 '일주일 쉬기'를 지운다 (1.44 기준점으로 — 1.47 에서 한 번
     * no-partials 가 나서 그 뒤 매 통화가 PC 로만 갔다). 그 뒤에 설정 창에서 바꾼 것은 그대로 둔다.
     */
    static void upgrade148(Context c) {
        if (upgraded148) return;
        upgraded148 = true;
        android.content.SharedPreferences p = c.getApplicationContext().getSharedPreferences("urlapp_call", MODE_PRIVATE);
        if (p.getBoolean("v148_reset", false)) return;
        p.edit().remove("noise_fx").remove("preview_bad").remove("preview_bad_at").remove("preview_np")
                .putBoolean("v148_reset", true).apply();
    }

    static void setNoiseFx(Context c, String mode) {
        c.getSharedPreferences("urlapp_call", MODE_PRIVATE).edit().putString("noise_fx", CallAudio.noiseFx(mode)).apply();
        changed();
    }

    /** 1.43 말 끝으로 볼 조용한 시간 (ms, 기본 3초 — 설정 창). */
    static int endSilenceMs(Context c) {
        return CallAudio.clampEndSilence(c.getSharedPreferences("urlapp_call", MODE_PRIVATE)
                .getInt("end_silence_ms", CallAudio.END_SILENCE_DEFAULT_MS));
    }

    static void setEndSilenceMs(Context c, int ms) {
        c.getSharedPreferences("urlapp_call", MODE_PRIVATE).edit().putInt("end_silence_ms", CallAudio.clampEndSilence(ms)).apply();
        changed();
    }

    /**
     * 1.43 window.urlappCallSendNow(): 듣는 중인 말을 3초 기다리지 않고 바로 보낸다 (메인). 듣는 중(hearing)이 아니면 false.
     */
    static boolean sendNow() {
        CallService r = running;
        return r != null && r.forceSend();
    }

    private boolean forceSend() {
        if (ended || !listening || phase != CallAudio.HEARING) return false;
        sendNowReq = true;
        return true;
    }

    static void setPartial(Context c, boolean on) {
        c.getSharedPreferences("urlapp_call", MODE_PRIVATE).edit().putBoolean("partial", on).apply();
        changed();
    }

    /** 1.40 실시간 글자 방식: phone(폰 안 인식, 안 되면 PC — 기본) 또는 pc. */
    static String partialSource(Context c) {
        return "pc".equals(c.getSharedPreferences("urlapp_call", MODE_PRIVATE).getString("partial_src", "phone")) ? "pc" : "phone";
    }

    /** 방식을 바꾸면 '일주일 쉬기'도 풀린다 (다시 해 보게). */
    static void setPartialSource(Context c, String src) {
        c.getSharedPreferences("urlapp_call", MODE_PRIVATE).edit().putString("partial_src", "pc".equals(src) ? "pc" : "phone")
                .remove("preview_bad").remove("preview_bad_at").apply();
        changed();
    }

    /** 폰 인식이 이 폰 엔진과 맞지 않아 쉬는 중이면 그 이유 (아니면 ""). */
    static String previewBlocked(Context c) {
        upgrade148(c);
        android.content.SharedPreferences p = c.getSharedPreferences("urlapp_call", MODE_PRIVATE);
        String why = p.getString("preview_bad", "");
        long at = p.getLong("preview_bad_at", 0);
        return why.isEmpty() || System.currentTimeMillis() - at > CallAudio.PREVIEW_BLOCK_MS ? "" : why;
    }

    private static void blockPreview(Context c, String why) {
        c.getSharedPreferences("urlapp_call", MODE_PRIVATE).edit().putString("preview_bad", why)
                .putLong("preview_bad_at", System.currentTimeMillis()).apply();
    }

    /** 1.48: no-partials 가 연달아 몇 번째 통화인지 올리고 그 수를 돌려준다. */
    private static int noPartialStreak(Context c) {
        android.content.SharedPreferences p = c.getSharedPreferences("urlapp_call", MODE_PRIVATE);
        int n = p.getInt("preview_np", 0) + 1;
        p.edit().putInt("preview_np", n).apply();
        return n;
    }

    /** 1.48: 폰 인식 글이 왔다 — 연달아 센 no-partials 를 0 으로. */
    private static void noPartialClear(Context c) {
        android.content.SharedPreferences p = c.getSharedPreferences("urlapp_call", MODE_PRIVATE);
        if (p.getInt("preview_np", 0) != 0) p.edit().remove("preview_np").apply();
    }

    static String partialSrc() {
        return partialSrc;
    }

    static String previewNote() {
        return previewNote;
    }

    static long partialFirstMs() {
        return partialFirstMs;
    }

    static boolean edgeOn(Context c) {
        return "edge".equals(c.getSharedPreferences("urlapp_call", MODE_PRIVATE).getString("voice", "phone"));
    }

    static void setEdge(Context c, boolean on) {
        c.getSharedPreferences("urlapp_call", MODE_PRIVATE).edit().putString("voice", on ? "edge" : "phone").apply();
        changed();
    }

    static void setBeep(Context c, boolean on) {
        c.getApplicationContext().getSharedPreferences("urlapp_call", Context.MODE_PRIVATE).edit().putBoolean("beep", on).apply();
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
            o.put("bargeIn", bargeOn(c));
            o.put("aec", on() ? aecState : "");
            o.put("interrupt", interrupt);
            o.put("interruptedAt", interruptAt);
            o.put("voice", edgeOn(c) ? "edge" : "phone");
            o.put("voiceUsed", on() ? voiceUsed : "");
            o.put("micPaused", on() && micPaused);
            o.put("partialOn", partialOn(c));
            o.put("partial", on() && phase == CallAudio.HEARING ? partialText : "");
            o.put("partialSrc", on() ? partialSrc : "");
            o.put("partialFirstMs", partialFirstMs);
            o.put("partialMs", partialMs);
            o.put("previewNote", previewNote);
            o.put("previewErrs", on() ? LivePreview.liveErrs : ""); // 1.48: 이번 통화 폰 인식 오류 수
            o.put("geo", on() ? lastGeo : "");                       // 1.49: 마지막 질문의 위치 결과
            o.put("sttGarbled", garbledCount);
            o.put("finalSrc", on() ? finalSrc : "");
            o.put("finalReason", on() ? finalReason : "");
            o.put("endSilenceMs", endSilenceMs(c));
            o.put("mergedSegments", on() ? Math.max(vadPieces, phonePieces) : 0);
            o.put("countdownSec", on() && phase == CallAudio.HEARING ? countdownSec : 0);
            o.put("endBy", on() ? endBy : "");
            o.put("mergedLengths", on() ? mergedLengths : "");
            o.put("noiseFx", noiseFx(c));                          // 1.45
            o.put("ns", on() && nsOn);
            o.put("agc", on() && agcOn);
            o.put("fxAvail", on() ? fxAvail : "");
            CallService r = running;
            o.put("wakeLock", r != null && r.wake != null && r.wake.isHeld());
            o.put("routedMic", on() ? routedMic : "");
            o.put("micFallback", on() && micFallback);
            o.put("micSwitches", on() ? micSwitches : 0);
            o.put("btDrops", on() ? btDrops : 0);
            o.put("btGaps", on() ? btGaps : 0);
            o.put("btClicks", on() ? btClicks : 0);
            o.put("btDropsTotal", on() ? btDropsTotal : 0);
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
    // 1.36 말로 끼어들기: 메인이 읽기 시작(tts-start)에 켜고(armed), 녹음 스레드가 끼어듦을 찾으면 barging 으로 그 말을 이어 듣는다
    private volatile boolean bargeArmed, barging, bargeStrong;
    private volatile int bargeGen, bargeSeq;
    private String endingReason;                 // 끝내기 전 마지막 말을 읽는 중이면 그 이유 (끊으면 바로 끝낸다)
    private MediaSession media;                  // 이어폰 단추 (통화 모드 동안만)
    private final long[] scoRetries = new long[CallAudio.SCO_RETRY_MAX];
    private MediaPlayer player;                  // PC 목소리를 트는 중 (메인)
    private long edgeDownUntil;                  // PC 목소리가 안 되면 이때까지 폰 목소리로
    private AcousticEchoCanceler aec;            // 녹음 스레드만
    private String effectsFor = "";              // 붙인 효과 묶음 (CallAudio.effectsKey — 끼어들기·잡음 줄이기 설정, 녹음 스레드만)
    private NoiseSuppressor ns;                  // 1.45: 녹음 스레드만
    private AutomaticGainControl agc;
    private volatile long wakeAt;                // 1.45: CPU 깨우기를 마지막으로 늘린 때 (메인이 쓰고 녹음 스레드가 본다)
    private volatile boolean micRest;            // 1.38: 끼어들 수 없는 말을 읽는 중 — 녹음을 쉰다
    private static volatile boolean micPaused;   // 1.38: 지금 녹음을 쉬는 중 (상태 칸)
    private boolean kicked;                      // 1.38: 이어폰 단추용 무음을 이번 통화 모드에서 냈는지
    private volatile int partialId;              // 1.39: 지금 듣는 말 번호 (녹음 스레드가 올림 — 늦게 온 중간 글자는 버린다)
    private volatile boolean partialBusy, partialDown; // 중간 글자 요청 중 / 옛 사이트라 안 보냄
    private volatile LivePreview preview;        // 1.40: 폰 안 인식 (메인이 만들고 녹음 스레드가 소리를 넣는다)
    private long hearAt;                         // 1.40: 지금 말이 시작된 때 (메인 — 첫 글자까지 시간을 잰다)
    private int firstFor = -1;                   // 첫 글자 시간을 잰 말 번호
    private volatile int phoneFor = -1;          // 폰 안 인식 글이 나온 말 번호 (그 말은 PC 중간 인식을 그만 보낸다)
    private boolean clash;                       // 1.41: 말하는 중에 엔진이 마이크를 따로 열었다 — 그 말의 녹음은 믿지 않고 다시 묻는다
    private int phoneTextId = -1, phoneDoneId = -1; // 1.42 (메인): 폰 인식 글이 마지막으로 온 말 번호·인식이 끝난 말 번호
    private String phoneTextLast = "";           // 그 말의 마지막 폰 인식 글
    private volatile boolean sendNowReq;         // 1.43: 사이트 보내기 단추 — 녹음 스레드가 지금 말을 바로 끝낸다
    private volatile int sendWordId = -1;        // 1.43: 말 끝에 '보내'·'전송'이 들린 말 번호 (조금 조용해지면 바로 끝낸다)
    private volatile int piecesFor = -1;         // 1.43: mergedSegments 를 세는 말 번호
    private int lastStartId;
    private volatile long muteUntil;
    private volatile AudioDeviceInfo preferred;
    private boolean began, ended, btUsed;
    private int seq, sttFails, runId, turn;
    private long lastNetAt;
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
            if (Build.VERSION.SDK_INT >= 29) {
                int type = ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE;
                if (locationBuilt(this) && LocationOnce.granted(this)) type |= ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION; // 1.49: 주머니 속에서도 한 번 재게
                try {
                    startForeground(NOTE_ID, n, type);
                } catch (Exception e) { // 위치 종류가 안 되면 예전처럼 마이크만 (통화 모드는 그대로)
                    if (type == ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE) throw e;
                    startForeground(NOTE_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
                }
            } else {
                startForeground(NOTE_ID, n);
            }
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
        endingReason = null;
        bargeArmed = false;
        barging = false;
        interrupt = "";
        interruptAt = 0;
        aecState = "";
        java.util.Arrays.fill(scoRetries, 0);
        edgeDownUntil = 0;
        voiceUsed = "";
        micRest = false;
        micPaused = false;
        kicked = false;
        partialText = "";
        partialBusy = false;
        partialDown = false;
        partialFirstMs = 0;
        partialMs = 0;
        garbledCount = 0;
        finalSrc = "";
        finalReason = "";
        countdownSec = 0;
        vadPieces = 0;
        phonePieces = 0;
        endBy = "";
        mergedLengths = "";
        lastGeo = ""; // 1.49
        nsOn = false;
        agcOn = false;
        micFallback = false;
        fxAvail = "";
        routedMic = "";
        micSwitches = 0;
        btDrops = 0;
        btGaps = 0;
        btClicks = 0;
        btDropsTotal = 0;
        sendNowReq = false;
        sendWordId = -1;
        piecesFor = -1;
        phoneTextId = -1;
        phoneDoneId = -1;
        phoneTextLast = "";
        firstFor = -1;
        phoneFor = -1;
        clash = false;
        startPreview();
        am = (AudioManager) getSystemService(AUDIO_SERVICE);
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) nm.cancel(END_ID);
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        if (pm != null) {
            wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "urlapp:call");
            wake.setReferenceCounted(false);
            wake.acquire(WAKE_MAX_MS);
            wakeAt = SystemClock.elapsedRealtime();
        }
        HotwordService.hold("callmode", true); // '하이 자비스'는 마이크를 놓는다
        requestFocus();
        startMedia(); // 이어폰 단추 한 번 = 자비스 말만 끊기 (통화 모드 동안만)
        voice = new Voice(this);
        warm(); // PC 의 음성 인식을 미리 올린다 (첫 마디가 21초 걸리지 않게)
        BtMic m = BtMic.get(this);
        btL = this::onBt;
        m.addListener(btL);
        setPhase(CallAudio.STARTING);
        final int run = runId;
        m.acquire(HOLDER, bt -> { // 사용자가 직접 켠 통화 모드 — '일반 대화 자동 사용' 설정과 상관없이 이어폰을 잡는다
            if (ended || run != runId) return;
            btUsed = bt && BtMic.get(this).on();
            preferred = pickInput();
            worker = new Thread(this::recordLoop, "urlapp-call");
            worker.start();
            boolean ear = btUsed || BtMic.get(this).starting()
                    || "wired".equals(CallAudio.micKind(preferred == null ? 0 : preferred.getType()));
            String hi = ear ? "이어폰 통화 모드예요." : "이어폰이 연결되어 있지 않아 폰 마이크로 들어요.";
            if (btUsed && TtsVolume.loud(TtsVolume.callRatio(this))) hi += " 소리가 크면 폰 옆 볼륨 버튼으로 줄여 주세요.";
            say(hi + " 말씀하세요.", this::listen);
        }, true);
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
        bargeArmed = false;
        micRest = false;
        micPaused = false;
        partialText = "";
        LivePreview pv = preview;
        preview = null;
        if (pv != null) pv.destroy();
        lastReason = reason;
        turn++; // 늦게 오는 답은 버린다
        stopMedia(); // 단추를 바로 놓는다 (평소 음악·유튜브 단추에 영향이 없게)
        stopPlayer();
        if (voice != null) voice.destroy();
        if (asker != null) asker.destroy();
        asker = null;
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
        try { // 1.38: 소리 우선순위 — 화면이 꺼진 주머니 속에서도 녹음 읽기가 밀리지 않게
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_AUDIO);
        } catch (RuntimeException ignored) {
            // 우선순위를 못 올려도 녹음은 된다
        }
        AudioRecord rec = openRecord();
        if (rec == null) {
            MAIN.post(() -> end("mic-failed"));
            return;
        }
        short[] buf = new short[FRAME];
        CallAudio.Vad vad = new CallAudio.Vad(RATE, endSilenceMs(this), CallAudio.Vad.CALL_MAX_MS); // 1.43: 말 끝 3초
        long lastSpeech = SystemClock.elapsedRealtime(), lastCheck = 0;
        boolean wasHearing = false;
        int errors = 0;
        String routed = null;
        CallAudio.Barge gate = null; // 말로 끼어들기 (자비스가 말하는 동안)
        int gateGen = -1;
        boolean aecOn = aec != null;
        CallAudio.DropMeter drops = new CallAudio.DropMeter(); // 1.45: 끊김 진단 (btDrops)
        int gapBase = 0, clickBase = 0, dropsSeen = 0;          // 지금 말이 시작될 때의 수 · 마지막으로 알린 통화 전체 수
        long hearStart = 0, partialSent = 0;         // 1.39: 이 말이 시작된 때·중간 글자를 마지막으로 보낸 때
        boolean partialPref = partialOn(this);
        LivePreview.Pipe feed = null;                // 1.40: 지금 말을 폰 안 인식에 넣는 통로 (없으면 PC 중간 인식)
        int endedId = -1;                            // 1.42: 방금 끝난 말의 번호와 그 말을 폰 인식에 넣었는지
        boolean endedFed = false;
        boolean paused = false;
        long pausedCheck = 0;
        try {
            while (!quit && worker == Thread.currentThread()) {
                if (reroute) {
                    reroute = false;
                    setPreferred(rec, preferred);
                }
                // 1.38: 끼어들 수 없는 말을 읽는 동안은 녹음을 멈춰 둔다 (듣기로 돌아오면 다시 켠다)
                boolean rest = micRest && !listening && !barging;
                if (rest != paused) {
                    if (rest) {
                        try {
                            rec.stop();
                        } catch (RuntimeException ignored) {
                            // 이미 멈춤
                        }
                        LivePreview.ownChanged();
                        gate = null;
                        if (wasHearing || vad.hearing()) {
                            vad.reset();
                            partialId++;
                        }
                        feed = endFeed(feed);
                        wasHearing = false;
                        hearStart = 0;
                    } else {
                        boolean want = CallAudio.wantEchoCanceler(bargeOn(this));
                        String fx = noiseFx(this);
                        if (!CallAudio.effectsKey(want, fx).equals(effectsFor)) {
                            attachEffects(rec.getAudioSessionId(), want, fx);
                            aecOn = aec != null;
                        }
                        drops.restart(); // 멈췄다 켠 사이의 0 은 끊김이 아니다
                        for (int k = 0; k < 3 && rec.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING; k++) {
                            if (k > 0) SystemClock.sleep(150); // 마이크가 잠깐 바쁠 수 있다 — 세 번까지
                            try {
                                rec.startRecording();
                            } catch (RuntimeException ignored) {
                                // 아래 상태 확인에서
                            }
                        }
                        LivePreview.ownChanged();
                        if (rec.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) {
                            MAIN.post(() -> end("mic-failed"));
                            return;
                        }
                    }
                    paused = rest;
                    micPaused = rest;
                }
                if (paused) {
                    long t = SystemClock.elapsedRealtime();
                    lastSpeech = t; // 말이 없던 시간은 듣는 동안만 센다
                    if (t - pausedCheck >= 500) {
                        pausedCheck = t;
                        if (CallAudio.phoneCall(am == null ? 0 : am.getMode())) {
                            MAIN.post(() -> end("phone-call"));
                            return;
                        }
                    }
                    SystemClock.sleep(20);
                    continue;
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
                if (drops.offer(buf, n) > 0 || drops.total() != dropsSeen) { // 1.45: 끊김 진단 — 이 말(듣는 중이면)과 통화 전체
                    dropsSeen = drops.total();
                    btDropsTotal = dropsSeen;
                    if (wasHearing || vad.hearing()) {
                        btGaps = drops.gaps() - gapBase;
                        btClicks = drops.clicks() - clickBase;
                        btDrops = btGaps + btClicks;
                    }
                    MAIN.post(CallService::changed);
                }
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
                        if (routed != null) micSwitches++; // 1.45: 통화 중에 바뀜 (주머니 속에서 이어폰 길이 풀리는 등)
                        routed = label;
                        String kind = CallAudio.micKind(type);
                        routedMic = CallAudio.routedMicId(type, d == null ? "" : String.valueOf(d.getProductName()));
                        MAIN.post(() -> setMic(label, kind));
                    }
                    AudioDeviceInfo pd = preferred; // 1.45: 이어폰으로 듣기로 했는데 폰 마이크로 떨어졌나
                    boolean fb = CallAudio.micFallback(CallAudio.micKind(pd == null ? 0 : pd.getType()), CallAudio.micKind(type));
                    if (fb != micFallback) {
                        micFallback = fb;
                        MAIN.post(CallService::changed);
                    }
                    boolean want = CallAudio.wantEchoCanceler(bargeOn(this));
                    String fx = noiseFx(this);
                    if (!CallAudio.effectsKey(want, fx).equals(effectsFor)) { // 통화 중에 끼어들기·잡음 줄이기 설정을 바꿈 — 효과를 다시 붙인다
                        attachEffects(rec.getAudioSessionId(), want, fx);
                        aecOn = aec != null;
                        gate = null;
                    }
                    if (wake != null && now - wakeAt >= WAKE_RENEW_MS) MAIN.post(this::renewWake); // 1.45: 4시간 한도 전에 늘린다
                    partialPref = partialOn(this);
                    int es = endSilenceMs(this);
                    if (es != vad.endMs()) vad.setEndMs(es); // 1.43: 통화 중에 설정을 바꿔도
                    if (feed != null && micSilenced(rec)) { // 1.40: 폰 인식 엔진이 마이크를 따로 잡아 이 앱 녹음이 막혔다
                        LivePreview pv = preview;
                        if (pv != null) MAIN.post(() -> pv.fail("mic-taken"));
                        feed = endFeed(feed);
                    }
                    if (!listening) lastSpeech = now; // 말이 없던 시간은 듣는 동안만 센다
                    else if (now - lastSpeech > IDLE_END_MS) {
                        MAIN.post(() -> end("idle"));
                        return;
                    }
                }
                if (!listening || now < muteUntil) {
                    if (bargeArmed && !listening) {
                        if (gate == null || gateGen != bargeGen) {
                            gateGen = bargeGen;
                            gate = new CallAudio.Barge(RATE, aecOn && bargeStrong, vad.floor());
                        }
                        if (gate.offer(buf, n)) { // 끼어들었다: 끊기 전 0.5초부터 그 말을 이어 듣는다 (메인이 읽기를 끊는다)
                            int s = bargeSeq;
                            barging = true;
                            bargeArmed = false;
                            vad.begin(gate.pre(), gate.voicedSamples());
                            partialId++; // 1.39: 끼어든 말도 새 말 — 중간 글자를 처음부터
                            newPieces(partialId);
                            gapBase = drops.gaps(); // 1.45: 이 말의 끊김을 처음부터 센다
                            clickBase = drops.clicks();
                            btDrops = btGaps = btClicks = 0;
                            hearStart = now;
                            partialSent = 0;
                            feed = endFeed(feed);
                            if (partialPref) feed = startFeed(partialId, vad);
                            gate = null;
                            wasHearing = true;
                            muteUntil = 0;
                            listening = true;
                            lastSpeech = now;
                            MAIN.post(() -> bargeIn(s));
                        }
                        continue;
                    }
                    gate = null;
                    if (wasHearing || vad.hearing()) {
                        vad.reset();
                        partialId++;
                    }
                    feed = endFeed(feed);
                    wasHearing = false;
                    hearStart = 0;
                    continue;
                }
                byte[] utt = vad.offer(buf, n);
                String endHow = utt == null ? null : vad.endedByMax() ? "max" : "silence";
                if (utt == null && wasHearing && vad.hearing()) { // 1.43: 보내기 단추 · 말 끝 '보내'(뒤 0.4초 조용) — 3초 기다리지 않고
                    boolean button = sendNowReq;
                    boolean word = !button && sendWordId == partialId && vad.silentMs() >= CallAudio.SEND_WORD_SILENCE_MS;
                    if (button || word) {
                        sendNowReq = false;
                        sendWordId = -1;
                        utt = vad.finish();
                        endHow = button ? "button" : "word";
                    }
                }
                boolean h = vad.hearing();
                if (!h) barging = false;
                if (h && !wasHearing) { // 1.39: 새 말 — 중간 글자 번호를 올린다 (앞 말의 늦은 답은 버려진다)
                    partialId++;
                    newPieces(partialId);
                    gapBase = drops.gaps(); // 1.45: 이 말의 끊김을 여기서부터 센다
                    clickBase = drops.clicks();
                    btDrops = btGaps = btClicks = 0;
                    hearStart = now;
                    partialSent = 0;
                    feed = endFeed(feed);
                    if (partialPref) feed = startFeed(partialId, vad); // 1.40: 폰 안 인식에 말 앞부분부터 (이 조각 포함)
                } else if (h && feed != null) {
                    LivePreview pv = preview;
                    if (pv == null || !pv.ready()) feed = endFeed(feed); // 도중에 폰 인식이 안 됨 — 이 말부터 PC 로
                    else feed.put(CallAudio.pcmBytes(buf, n), vad.lastVoiced()); // 1.43: 말소리인지도 (엔진을 다시 켤 때 쉼을 찾는다)
                } else if (!h && wasHearing) {
                    endedId = partialId;
                    endedFed = feed != null;
                    partialId++;
                    hearStart = 0;
                    feed = endFeed(feed); // 말 끝 — 통로를 닫으면 엔진이 마지막 글을 준다 (1.42: 3글자 이상이면 그 글을 자비스에)
                }
                if (h != wasHearing) {
                    wasHearing = h;
                    final long at = now;
                    MAIN.post(() -> {
                        if (!listening || ended) return;
                        if (h) hearAt = at;
                        setPhase(h ? CallAudio.HEARING : CallAudio.LISTENING);
                        if (h && SystemClock.elapsedRealtime() - lastNetAt > REWARM_AFTER_MS) warm(); // 말하는 사이에 데운다
                    });
                }
                int cd = h ? CallAudio.countdownSec(vad.silentMs(), vad.endMs()) : 0; // 1.43: ⏱ N초 뒤 전송
                int pcs = h ? vad.pieces() : vadPieces;
                if (cd != countdownSec || pcs != vadPieces) {
                    countdownSec = cd;
                    vadPieces = pcs;
                    MAIN.post(CallService::changed);
                }
                if (h && partialPref && !partialDown && vad.silentMs() < CallAudio.PC_PARTIAL_QUIET_MS // 1.43: 조용히 기다리는 동안은 같은 소리
                        && CallAudio.pcBackupDue(feed != null, phoneFor == partialId, now, hearStart)
                        && CallAudio.partialDue(now, hearStart, partialSent, partialBusy)) { // 1.40: 폰이 2초 넘게 글을 안 주면 PC 로도
                    byte[] snap = vad.snapshot(CallAudio.PARTIAL_MAX_MS); // 지금까지의 말 (최근 12초)
                    if (snap != null && snap.length >= CallAudio.PARTIAL_MIN_MS * RATE / 1000 * 2) {
                        partialSent = now;
                        sendPartial(partialId, snap);
                    }
                }
                if (utt != null) {
                    listening = false;
                    wasHearing = false;
                    lastSpeech = now;
                    final int uid = endedId;
                    final boolean fedU = endedFed;
                    final byte[] u = utt;
                    final String how = endHow;
                    endedId = -1;
                    endedFed = false;
                    MAIN.post(() -> {
                        endBy = how == null ? "silence" : how;
                        heard(u, uid, fedU);
                    });
                }
            }
        } finally {
            endFeed(feed);
            barging = false;
            micPaused = false;
            try {
                rec.stop();
            } catch (RuntimeException ignored) {
                // 이미 멈춤
            }
            LivePreview.ownChanged();
            releaseEffects();
            rec.release();
        }
    }

    private AudioRecord openRecord() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return null;
        try {
            int min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
            AudioRecord r = new AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION, RATE,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, CallAudio.recordBufferBytes(min)); // 1.38: 최소값 4배·16KB 이상
            if (r.getState() != AudioRecord.STATE_INITIALIZED) {
                r.release();
                return null;
            }
            setPreferred(r, preferred);
            attachEffects(r.getAudioSessionId(), CallAudio.wantEchoCanceler(bargeOn(this)), noiseFx(this));
            r.startRecording();
            LivePreview.ownChanged(); // 1.41: 우리 녹음이 켜짐 — 폰 인식 점검이 이 변화를 엔진 탓으로 보지 않게
            if (r.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) {
                releaseEffects();
                r.release();
                return null;
            }
            return r;
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * 에코 제거를 녹음에 붙인다 (1.36 — 말하는 동안 자기 목소리에 끊기지 않게, 없으면 끼어들기 문턱을 높인다).
     * 1.38: 말로 끼어들기를 쓸 때만. 1.45: 설정 '🔇 잡음 줄이기'에 따라 폰 기본 잡음 억제(NoiseSuppressor)·자동 음량
     * (AutomaticGainControl)도 — 폰에 없거나 켜지지 않으면 붙이지 않고 상태 ns·agc 가 false (녹음은 그대로).
     */
    private void attachEffects(int session, boolean useAec, String noiseMode) {
        releaseEffects();
        effectsFor = CallAudio.effectsKey(useAec, noiseMode);
        boolean aecAv = false, nsAv = false, agcAv = false;
        try {
            aecAv = AcousticEchoCanceler.isAvailable();
            if (useAec && aecAv) {
                aec = AcousticEchoCanceler.create(session);
                if (aec != null && aec.setEnabled(true) != android.media.audiofx.AudioEffect.SUCCESS) {
                    aec.release();
                    aec = null;
                }
            }
        } catch (RuntimeException e) {
            aec = null;
        }
        try {
            nsAv = NoiseSuppressor.isAvailable();
            if (CallAudio.wantNoiseSuppressor(noiseMode) && nsAv) {
                ns = NoiseSuppressor.create(session);
                if (ns != null && ns.setEnabled(true) != android.media.audiofx.AudioEffect.SUCCESS) {
                    ns.release();
                    ns = null;
                }
            }
        } catch (RuntimeException e) {
            ns = null;
        }
        try {
            agcAv = AutomaticGainControl.isAvailable();
            if (CallAudio.wantGainControl(noiseMode) && agcAv) {
                agc = AutomaticGainControl.create(session);
                if (agc != null && agc.setEnabled(true) != android.media.audiofx.AudioEffect.SUCCESS) {
                    agc.release();
                    agc = null;
                }
            }
        } catch (RuntimeException e) {
            agc = null;
        }
        aecState = aec != null ? "on" : aecAv ? "off" : "none";
        nsOn = ns != null;
        agcOn = agc != null;
        StringBuilder av = new StringBuilder();
        if (nsAv) av.append("ns");
        if (agcAv) av.append(av.length() > 0 ? "," : "").append("agc");
        if (aecAv) av.append(av.length() > 0 ? "," : "").append("aec");
        fxAvail = av.toString();
        MAIN.post(CallService::changed);
    }

    private void releaseEffects() {
        try {
            if (aec != null) aec.release();
        } catch (RuntimeException ignored) {
            // 이미 놓음
        }
        try {
            if (ns != null) ns.release();
        } catch (RuntimeException ignored) {
            // 이미 놓음
        }
        try {
            if (agc != null) agc.release();
        } catch (RuntimeException ignored) {
            // 이미 놓음
        }
        aec = null;
        ns = null;
        agc = null;
        nsOn = false;
        agcOn = false;
    }

    /** 1.45: 통화 모드가 4시간 넘게 이어져도 CPU 깨우기가 풀리지 않게 30분마다 늘린다 (메인 — 끝난 뒤에는 다시 잡지 않는다). */
    private void renewWake() {
        if (ended || wake == null || running != this) return;
        long t = SystemClock.elapsedRealtime();
        if (t - wakeAt < WAKE_RENEW_MS) return;
        wakeAt = t;
        try {
            wake.acquire(WAKE_MAX_MS);
        } catch (RuntimeException ignored) {
            // 다음에 다시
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
        if (!btUsed || m.holding(HOLDER)) return;
        if (CallAudio.phoneCall(am == null ? 0 : am.getMode())) {
            end("phone-call");
            return;
        }
        boolean lost = "lost".equals(m.reason());
        if (lost && !m.available().isEmpty() && CallAudio.scoRetryOk(scoRetries, SystemClock.elapsedRealtime())) {
            // 이어폰은 붙어 있는데 통화 길만 끊김 — 이어폰 단추가 '전화 끊기'로 간 경우가 많다: 끝내지 않고 말만 끊고 다시 잡는다 (1.36)
            cut("sco");
            final int run = runId;
            m.acquire(HOLDER, bt -> {
                if (ended || run != runId) return;
                if (!bt) {
                    end("bt-lost");
                    return;
                }
                btUsed = true;
                preferred = pickInput();
                reroute = true;
            }, true);
            return;
        }
        end(lost ? "bt-lost" : "bt-off");
    }

    // ---------- 듣기 → 글 → 묻기 → 말하기 (메인 스레드) ----------

    private void listen() {
        if (ended) return;
        bargeArmed = false;
        micRest = false;
        if (!kicked) { // 이어폰 단추가 이 앱으로 오게 — 통화 모드에서 처음 듣기 시작할 때 한 번 (읽기 시작과 겹치지 않게, 1.38)
            kicked = true;
            kickMedia();
        }
        if (!barging) muteUntil = SystemClock.elapsedRealtime() + ECHO_MUTE_MS; // 끼어든 말을 이어 듣는 중이면 막지 않는다
        setPhase(barging ? CallAudio.HEARING : CallAudio.LISTENING);
        listening = true;
    }

    /** 읽던 말만 끊고 바로 듣기로 (메인). 통화 모드·이어폰 길은 그대로. 끝내기 전 마지막 말이면 바로 끝낸다. */
    boolean cut(String how) {
        if (ended || phase != CallAudio.SPEAKING) return false;
        if (endingReason != null) {
            end(endingReason);
            return true;
        }
        seq++; // 읽기가 '끝났다'고 다음 일을 하지 않게
        bargeArmed = false;
        try {
            voice.stopSpeaking();
        } catch (RuntimeException ignored) {
            // 이미 멈춤
        }
        stopPlayer();
        noteCut(how);
        listen();
        return true;
    }

    /** 녹음 스레드가 말로 끼어든 것을 찾았다 (그 말은 이미 이어 듣는 중). */
    private void bargeIn(int s) {
        if (ended) return;
        if (s == seq && phase == CallAudio.SPEAKING && endingReason == null) {
            seq++;
            try {
                voice.stopSpeaking();
            } catch (RuntimeException ignored) {
                // 이미 멈춤
            }
            stopPlayer();
        }
        noteCut("voice");
        if (listening) {
            hearAt = SystemClock.elapsedRealtime();
            setPhase(CallAudio.HEARING);
        }
    }

    private static void noteCut(String how) {
        interrupt = how == null ? "" : how;
        interruptAt = System.currentTimeMillis();
    }

    /** 읽기가 시작됐다 (tts-start): 0.4초 뒤부터 말로 끼어들기를 본다. 이어폰이면 문턱을 낮게 (에코 제거가 있을 때). */
    private void armBarge(int my) {
        if (ended || my != seq || !bargeOn(this)) return;
        bargeStrong = btUsed || "wired".equals(CallAudio.micKind(preferred == null ? 0 : preferred.getType()));
        bargeSeq = my;
        bargeGen++;
        bargeArmed = true;
    }

    private void heard(byte[] pcm, int uttId, boolean fed) {
        if (ended) return;
        final int t = ++turn;
        setPhase(CallAudio.THINKING);
        if (beepOn(this)) beep(); // 들었다는 표시 — 1.34 부터 기본 끔 (이어폰에서 '삑'이 거슬림), 설정 창에서 켤 수 있다
        MAIN.postDelayed(() -> { // 무슨 일이 있어도 '생각 중'에 갇히지 않게
            if (!ended && t == turn && phase == CallAudio.THINKING) {
                turn++;
                say("답이 너무 늦어요. 다시 말씀해 주세요.", this::listen);
            }
        }, STALL_THINK_MS);
        boolean phoneFirst = fed && uttId >= 0 && finalPhone(this);
        if (phoneFirst) waitPhone(t, pcm, uttId, SystemClock.elapsedRealtime() + CallAudio.PHONE_FINAL_WAIT_MS);
        else serverStt(t, pcm, fed ? phoneTextFor(uttId) : "", fed, false);
    }

    /** 이 말의 폰 인식 글 (깨진 글자 뺌, 없으면 ""). */
    private String phoneTextFor(int id) {
        return id >= 0 && id == phoneTextId ? CallAudio.dropBad(phoneTextLast) : "";
    }

    /**
     * 1.42 (PC 요청): 폰 인식의 마지막 글을 잠깐(0.7초까지) 기다려, 3글자 이상이면 PC 로 다시 받아 적지 않고 그대로 자비스에.
     * 아니면(비었거나 1~2글자) PC /api/stt 에 phone_text 와 함께.
     */
    private void waitPhone(int t, byte[] pcm, int id, long until) {
        if (ended || t != turn) return;
        if (phoneDoneId < id && SystemClock.elapsedRealtime() < until) {
            MAIN.postDelayed(() -> waitPhone(t, pcm, id, until), 40);
            return;
        }
        String ph = phoneTextFor(id);
        if (CallAudio.phonePrimary(ph)) {
            clash = false;
            finalSrc = "phone";
            finalReason = "phone_primary";
            accept(t, ph);
            return;
        }
        serverStt(t, pcm, ph, true, true);
    }

    /** PC /api/stt 로 받아 적는다. sendPhone 이면 폰 글을 phone_text 로 함께 (서버가 고르기·발음 보정에). */
    private void serverStt(int t, byte[] pcm, String phoneText, boolean phoneActive, boolean sendPhone) {
        byte[] wavBytes;
        try {
            wavBytes = CallAudio.wav(pcm, RATE);
        } catch (RuntimeException | OutOfMemoryError e) {
            recover(t, "말을 처리하지 못했어요. 다시 말씀해 주세요.");
            return;
        }
        Context app = getApplicationContext();
        lastNetAt = SystemClock.elapsedRealtime();
        String send = sendPhone ? phoneText : "";
        net(() -> {
            Stt r;
            try {
                r = transcribe(app, wavBytes, send);
            } catch (Throwable e) {
                r = new Stt(false, 0, CallAudio.sttError(0, ""));
            }
            Stt done = r;
            MAIN.post(() -> sttDone(t, done, phoneText, phoneActive));
        }, () -> recover(t, "음성 인식을 시작하지 못했어요. 다시 말씀해 주세요."));
    }

    /** 이 차례(t)가 아직 살아 있으면 이유를 말하고 다시 듣는다. */
    private void recover(int t, String why) {
        if (ended || t != turn) return;
        turn++;
        say(why, this::listen);
    }

    private void sttDone(int t, Stt r, String phoneText, boolean phoneActive) {
        if (ended || t != turn) return;
        try {
            if (!r.ok && !CallAudio.loginLost(r.code) && !phoneText.isEmpty()) { // 1.42: PC 가 안 되면 폰 글이라도
                finalSrc = "phone";
                finalReason = "server_failed_phone";
                clash = false;
                accept(t, phoneText);
                return;
            }
            if (!r.ok) {
                if (CallAudio.loginLost(r.code)) {
                    turn++;
                    sayThenEnd(r.text, "login");
                } else if (++sttFails >= 3) {
                    turn++;
                    sayThenEnd(r.text + " 통화 모드를 끝낼게요.", "stt-failed");
                } else {
                    recover(t, r.text + " 다시 말씀해 주세요.");
                }
                return;
            }
            sttFails = 0;
            boolean clashed = clash;
            clash = false;
            // 1.41: 깨진 글(�)·엔진과 마이크가 겹친 말, 1.42: 서버의 garbled·low_confidence — 폰 글이 있으면 폰 글, 없으면 다시 묻기
            CallAudio.Final f = CallAudio.pickFinal(r.text, r.lowConf, r.garbled || clashed, phoneText, phoneActive);
            finalSrc = f.src;
            finalReason = f.reason;
            if ("use".equals(f.action)) {
                accept(t, f.text);
            } else if ("reask".equals(f.action)) {
                if ("reask_garbled".equals(f.reason)) garbledCount++;
                changed();
                recover(t, clashed && "reask_garbled".equals(f.reason)
                        ? "폰 인식과 마이크가 겹쳐 잘 못 들었어요. 이제 PC 인식으로 할게요. 다시 말씀해 주세요." : f.say);
            } else { // 소음뿐이었음
                changed();
                turn++;
                listen();
            }
        } catch (RuntimeException e) {
            recover(t, "잠깐 문제가 있었어요. 다시 말씀해 주세요.");
        }
    }

    /** 고른 글을 자비스에 보낸다 ('그만'이면 끝낸다). */
    private void accept(int t, String text) {
        if (ended || t != turn) return;
        try {
            String sent = CallAudio.sendTail(text); // 1.43: 말 끝 '보내'·'전송'은 떼고 (남는 말이 한 낱말뿐이면 그대로)
            if (sent != null) text = sent;
            sttFails = 0;
            heard = clip(text, 200);
            answer = "";
            changed();
            if (CallAudio.isStop(text)) {
                turn++;
                sayThenEnd("통화 모드를 끝낼게요.", "voice");
                return;
            }
            ask(t, text);
        } catch (RuntimeException e) {
            recover(t, "잠깐 문제가 있었어요. 다시 말씀해 주세요.");
        }
    }

    /** 사이트에 바로 묻는다 (POST /api/urlapp/ask). 옛 사이트(404)면 숨은 웹 화면으로. */
    private void ask(int t, String text) {
        Context app = getApplicationContext();
        String session = ChatSession.current(app);
        lastNetAt = SystemClock.elapsedRealtime();
        net(() -> {
            Ask a;
            try {
                a = askServer(app, text, session);
            } catch (Throwable e) {
                a = new Ask(false, 0, CallAudio.askError(0, ""));
            }
            Ask done = a;
            MAIN.post(() -> answered(t, text, done));
        }, () -> recover(t, "자비스에 묻지 못했어요. 다시 말씀해 주세요."));
    }

    private void answered(int t, String question, Ask a) {
        if (ended || t != turn) return;
        try {
            if (!a.ok && CallAudio.askMissing(a.code)) { // 옛 사이트 — 숨은 웹 화면으로 묻는다
                if (asker == null) asker = new CallAsker(this);
                asker.ask(question, ANSWER_TIMEOUT_MS, (ok, ans) -> {
                    if (ended || t != turn) return;
                    if (ok) speakAnswer(t, ans);
                    else recover(t, ans);
                });
                return;
            }
            if (!a.ok) {
                if (CallAudio.loginLost(a.code)) {
                    turn++;
                    sayThenEnd(a.text, "login");
                } else {
                    recover(t, a.text);
                }
                return;
            }
            speakAnswer(t, a.text);
        } catch (RuntimeException e) {
            recover(t, "답을 읽지 못했어요. 다시 말씀해 주세요.");
        }
    }

    private void speakAnswer(int t, String a) {
        if (ended || t != turn) return;
        turn++;
        answer = clip(a, 300);
        changed();
        String s = VoiceChat.speakable(a);
        if (s.isEmpty()) listen();
        else say(s, this::listen);
    }

    /** 네트워크 일 (한 줄로 차례대로). 맡기지도 못하면 fail. */
    private static void net(Runnable job, Runnable fail) {
        try {
            NET.execute(job);
        } catch (RuntimeException e) {
            fail.run();
        }
    }

    /** POST /api/stt/warm — PC 의 음성 인식 모델을 미리 올린다 (결과는 보지 않는다). */
    private void warm() {
        Context app = getApplicationContext();
        lastNetAt = SystemClock.elapsedRealtime();
        net(() -> {
            try {
                post(app, "/api/stt/warm", "{}", STT_CONNECT_MS, 15_000);
            } catch (Throwable ignored) {
                // 데우지 못해도 첫 마디가 조금 늦을 뿐
            }
        }, () -> { });
    }

    private void say(String text, Runnable after) {
        say(text, after, true);
    }

    /** barge: 이 말을 말로 끊을 수 있는지 (끝내기 전 마지막 말은 false). */
    private void say(String text, Runnable after, boolean barge) {
        if (ended) return;
        listening = false;
        bargeArmed = false;
        stopPlayer();
        setPhase(CallAudio.SPEAKING);
        final int my = ++seq;
        // 1.38: 끼어들 수 없는 말이면 읽는 동안 녹음을 쉰다 (무음 킥은 말할 때마다 하지 않는다 — listen 에서 한 번)
        micRest = CallAudio.restMicWhileSpeaking(bargeOn(this), barge);
        String t = text == null ? "" : text;
        long limit = CallAudio.speakLimitMs(t);
        java.util.List<String> parts = edgeOn(this) && SystemClock.elapsedRealtime() >= edgeDownUntil
                ? CallAudio.sentences(t, CallAudio.TTS_PART_MAX) : java.util.Collections.emptyList();
        if (!parts.isEmpty()) {
            new EdgeRun(my, parts, after, barge).start();
            limit += 10_000L + (long) parts.size() * 2_000L; // 받아 오는 시간까지
        } else if (!sayPhone(my, t, after, barge)) {
            return;
        }
        // 읽기 엔진이 끝을 알리지 않아도 '말하는 중'에 갇히지 않게 (글 길이만큼 넉넉히)
        MAIN.postDelayed(() -> {
            if (ended || my != seq || phase != CallAudio.SPEAKING) return;
            seq++;
            bargeArmed = false;
            try {
                voice.stopSpeaking();
            } catch (RuntimeException ignored) {
                // 이미 멈춤
            }
            stopPlayer();
            after.run();
        }, limit);
    }

    /** 폰 목소리(TextToSpeech — 고음질 자동)로 읽는다. 엔진 문제로 못 읽으면 말없이 다음으로 넘기고 false. */
    private boolean sayPhone(int my, String t, Runnable after, boolean barge) {
        noteVoice("phone");
        try {
            voice.speak("call" + my, t, "", 1f, 1f, ev -> {
                if ("tts-start".equals(ev.optString("type"))) {
                    if (barge) armBarge(my);
                    return;
                }
                if (ended || my != seq) return;
                bargeArmed = false;
                after.run();
            });
            return true;
        } catch (RuntimeException e) { // 읽어 주기 엔진 문제 — 말없이 다음으로
            if (my == seq) {
                seq++;
                after.run();
            }
            return false;
        }
    }

    private void noteVoice(String v) {
        if (v.equals(voiceUsed)) return;
        voiceUsed = v;
        changed();
    }

    /**
     * PC 무료 Edge 뉴럴 목소리로 한 번 말하기: 문장마다 /api/tts 에서 MP3 를 받아 차례로 튼다 (트는 동안 다음 문장을 미리 받는다).
     * 어느 문장이든 5초 안에 못 받거나 틀지 못하면 그 문장부터 남은 글을 폰 목소리로 읽고, 2분 동안은 폰 목소리로.
     */
    private final class EdgeRun {
        final int my;
        final java.util.List<String> parts;
        final Runnable after;
        final boolean barge;
        final byte[][] audio;
        final boolean[] failed;
        int playing = -1;
        boolean waiting = true;

        EdgeRun(int my, java.util.List<String> parts, Runnable after, boolean barge) {
            this.my = my;
            this.parts = parts;
            this.after = after;
            this.barge = barge;
            audio = new byte[parts.size()][];
            failed = new boolean[parts.size()];
        }

        void start() {
            fetch(0);
        }

        private boolean alive() {
            return !ended && my == seq;
        }

        private void fetch(int i) {
            if (i >= parts.size()) return;
            Context app = getApplicationContext();
            String text = parts.get(i);
            try {
                TTS_NET.execute(() -> {
                    byte[] b = null;
                    try {
                        b = edgeAudio(app, text);
                    } catch (Throwable ignored) {
                        // 아래에서 폰 목소리로
                    }
                    byte[] got = b;
                    MAIN.post(() -> arrived(i, got));
                });
            } catch (RuntimeException e) {
                MAIN.post(() -> arrived(i, null));
            }
        }

        private void arrived(int i, byte[] b) {
            if (!alive()) return;
            if (b == null) failed[i] = true;
            else audio[i] = b;
            if (waiting && i == playing + 1) next();
        }

        private void next() {
            if (!alive()) return;
            int i = playing + 1;
            if (i >= parts.size()) {
                bargeArmed = false;
                after.run();
                return;
            }
            if (failed[i]) {
                fallback(i);
                return;
            }
            if (audio[i] == null) {
                waiting = true; // 아직 받는 중
                return;
            }
            waiting = false;
            playing = i;
            byte[] b = audio[i];
            audio[i] = null;
            fetch(i + 1);
            play(my, b, () -> {
                noteVoice("edge");
                if (barge) armBarge(my);
            }, this::next, () -> fallback(i));
        }

        private void fallback(int i) {
            if (!alive()) return;
            edgeDownUntil = SystemClock.elapsedRealtime() + EDGE_BACKOFF_MS;
            StringBuilder rest = new StringBuilder();
            for (int k = i; k < parts.size(); k++) rest.append(k > i ? " " : "").append(parts.get(k));
            sayPhone(my, rest.toString(), after, barge);
        }
    }

    /** MP3 한 조각을 튼다 (메인). 말하기 볼륨·소리 길은 폰 목소리와 같게. */
    private void play(int my, byte[] b, Runnable started, Runnable done, Runnable failed) {
        stopPlayer();
        MediaPlayer mp = new MediaPlayer();
        player = mp;
        try {
            boolean comm = BtMic.get(this).on();
            mp.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(comm ? AudioAttributes.USAGE_VOICE_COMMUNICATION : AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build());
            mp.setDataSource(new Bytes(b));
            float g = TtsVolume.gain(TtsVolume.get(this), comm, comm ? TtsVolume.callRatio(this) : 0f);
            mp.setVolume(g, g);
            mp.setOnPreparedListener(p -> {
                if (player != mp || ended || my != seq) return;
                p.start();
                started.run();
            });
            mp.setOnCompletionListener(p -> {
                if (player != mp) return;
                stopPlayer();
                if (!ended && my == seq) done.run();
            });
            mp.setOnErrorListener((p, what, extra) -> {
                if (player != mp) return true;
                stopPlayer();
                if (!ended && my == seq) failed.run();
                return true;
            });
            mp.prepareAsync();
        } catch (Exception e) {
            stopPlayer();
            if (!ended && my == seq) failed.run();
        }
    }

    private void stopPlayer() {
        MediaPlayer mp = player;
        player = null;
        if (mp == null) return;
        try {
            mp.stop();
        } catch (RuntimeException ignored) {
            // 아직 준비 중이었음
        }
        try {
            mp.release();
        } catch (RuntimeException ignored) {
            // 이미 놓음
        }
    }

    /** 메모리의 MP3 를 MediaPlayer 에 (파일을 남기지 않는다). */
    private static final class Bytes extends MediaDataSource {
        private final byte[] b;

        Bytes(byte[] b) {
            this.b = b;
        }

        @Override
        public int readAt(long pos, byte[] buf, int off, int size) {
            if (pos >= b.length) return -1;
            int n = (int) Math.min(size, b.length - pos);
            System.arraycopy(b, (int) pos, buf, off, n);
            return n;
        }

        @Override
        public long getSize() {
            return b.length;
        }

        @Override
        public void close() {
            // 메모리뿐
        }
    }

    private void sayThenEnd(String text, String reason) {
        endingReason = reason;
        say(text, () -> end(reason), false);
        final int run = runId;
        MAIN.postDelayed(() -> { // 읽기가 끝나지 않아도
            if (run == runId) end(reason);
        }, 12_000);
    }

    // ---------- 이어폰 단추 (MediaSession, 1.36) ----------

    private void startMedia() {
        stopMedia();
        try {
            MediaSession s = new MediaSession(this, "urlapp-call");
            s.setCallback(new MediaSession.Callback() {
                @Override
                public boolean onMediaButtonEvent(Intent i) {
                    KeyEvent k = keyOf(i);
                    if (k == null || !CallAudio.stopKey(k.getKeyCode())) return super.onMediaButtonEvent(i);
                    if (k.getAction() == KeyEvent.ACTION_DOWN && k.getRepeatCount() == 0) cut("button");
                    return true; // 통화 모드 동안은 받아 둔다 (음악 앱이 다시 켜지지 않게)
                }

                @Override
                public void onPlay() {
                    cut("button");
                }

                @Override
                public void onPause() {
                    cut("button");
                }

                @Override
                public void onStop() {
                    cut("button");
                }
            }, MAIN);
            setButtonFlags(s);
            s.setPlaybackState(new PlaybackState.Builder()
                    .setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_PLAY_PAUSE | PlaybackState.ACTION_STOP)
                    .setState(PlaybackState.STATE_PLAYING, PlaybackState.PLAYBACK_POSITION_UNKNOWN, 1f)
                    .build());
            s.setActive(true);
            media = s;
        } catch (RuntimeException e) { // 단추 없이도 통화 모드는 돈다
            media = null;
        }
    }

    @SuppressWarnings("deprecation") // 안드로이드 7 은 이 표시가 있어야 단추를 준다 (8+ 는 늘 준다)
    private static void setButtonFlags(MediaSession s) {
        s.setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS | MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS);
    }

    private void stopMedia() {
        MediaSession s = media;
        media = null;
        if (s == null) return;
        try {
            s.setActive(false);
            s.release();
        } catch (RuntimeException ignored) {
            // 이미 놓음
        }
    }

    @SuppressWarnings("deprecation") // 안드로이드 13 이전의 getParcelableExtra(String)
    private static KeyEvent keyOf(Intent i) {
        if (i == null) return null;
        try {
            if (Build.VERSION.SDK_INT >= 33) return i.getParcelableExtra(Intent.EXTRA_KEY_EVENT, KeyEvent.class);
            return i.getParcelableExtra(Intent.EXTRA_KEY_EVENT);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     * 0.1초 무음을 이 앱이 직접 낸다: 안드로이드는 '가장 최근에 소리를 낸 앱'의 MediaSession 에 이어폰 단추를 준다.
     * 읽어 주기 소리는 읽기 엔진(다른 앱)이 내므로, 이것이 없으면 단추가 음악 앱으로 가 음악이 켜질 수 있다. 읽기와 같은 소리 길로.
     * 1.38: 통화 모드에서 처음 듣기 시작할 때 한 번만 (말할 때마다 내면 읽기 시작과 겹쳐 블루투스 통화 소리에 '틱·지지직').
     */
    private void kickMedia() {
        if (media == null) return;
        try {
            int n = RATE / 10;
            int usage = BtMic.get(this).on() ? AudioAttributes.USAGE_VOICE_COMMUNICATION : AudioAttributes.USAGE_MEDIA;
            AudioTrack t = new AudioTrack.Builder()
                    .setAudioAttributes(new AudioAttributes.Builder().setUsage(usage)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                    .setAudioFormat(new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(RATE)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .setBufferSizeInBytes(n * 2)
                    .build();
            t.write(new short[n], 0, n);
            t.play();
            MAIN.postDelayed(() -> {
                try {
                    t.stop();
                } catch (RuntimeException ignored) {
                    // 이미 끝남
                }
                t.release();
            }, 400);
        } catch (RuntimeException e) {
            // 소리 장치가 바쁨 — 단추가 이 앱으로 안 올 수 있을 뿐
        }
    }

    private void beep() {
        try {
            int stream = BtMic.get(this).on() ? AudioManager.STREAM_VOICE_CALL : AudioManager.STREAM_MUSIC;
            int vol = Math.max(10, Math.round(60 * TtsVolume.get(this) / TtsVolume.DEFAULT)); // 말하기 볼륨에 맞춰 (기본 60)
            ToneGenerator g = new ToneGenerator(stream, Math.min(100, vol));
            g.startTone(ToneGenerator.TONE_PROP_BEEP, 120);
            MAIN.postDelayed(g::release, 400);
        } catch (RuntimeException ignored) {
            // 소리 장치가 바쁨
        }
    }

    // ---------- 폰 안 인식 실시간 글자 (1.40) ----------

    /** 메인: 통화 모드를 시작할 때 폰 안 인식을 준비한다 (설정·폰이 맞을 때만). */
    private void startPreview() {
        LivePreview old = preview;
        preview = null;
        if (old != null) old.destroy();
        String blocked = previewBlocked(this);
        boolean possible = LivePreview.possible(this);
        String src = CallAudio.partialSource(partialSource(this), possible, !blocked.isEmpty());
        partialSrc = src;
        if (!partialOn(this)) {
            previewNote = "off";
            return;
        }
        if ("pc".equals(src)) {
            previewNote = !blocked.isEmpty() && "phone".equals(partialSource(this)) && possible ? "blocked:" + blocked // 1.48: 지난 통화 때문
                    : !possible ? (Build.VERSION.SDK_INT < 33 ? "sdk" : "unavailable") : "off";
            return;
        }
        previewNote = "";
        final boolean[] gotText = {false};
        preview = new LivePreview(this, new LivePreview.Sink() {
            @Override
            public void text(int id, String text, int pieces, String lengths) {
                if (!gotText[0]) { // 1.48: 이 통화에서 폰 글이 왔다 — no-partials 연달아 수를 지운다
                    gotText[0] = true;
                    noPartialClear(CallService.this);
                }
                if (id == piecesFor) {
                    if (pieces > phonePieces) phonePieces = pieces;
                    mergedLengths = lengths == null ? "" : lengths;
                }
                phoneFor = id;
                if (id >= phoneTextId) {
                    phoneTextId = id;
                    phoneTextLast = text;
                }
                partialShow(id, text, "phone");
            }

            @Override
            public void done(int id, String text, int pieces, String lengths) {
                if (id == piecesFor) {
                    if (pieces > phonePieces) phonePieces = pieces;
                    mergedLengths = lengths == null ? "" : lengths;
                    changed();
                }
                if (text != null && !text.isEmpty() && id >= phoneTextId) {
                    phoneTextId = id;
                    phoneTextLast = text;
                }
                if (id > phoneDoneId) phoneDoneId = id;
            }

            @Override
            public void failed(String why) {
                if (("mic-taken".equals(why) || "not-reading".equals(why)) && phase == CallAudio.HEARING) clash = true;
                preview = null;
                previewNote = CallAudio.previewNoteWith(why, LivePreview.lastDetail); // 1.48: 진단을 붙인다
                partialSrc = "pc";
                int streak = "no-partials".equals(why) && !gotText[0] ? noPartialStreak(CallService.this) : 0;
                if (CallAudio.previewBlockWorthy(why, streak)) blockPreview(CallService.this, previewNote);
                changed();
            }
        });
    }

    /** 녹음 스레드: 이 말을 폰 안 인식에 넣기 시작한다 (못 쓰면 null — PC 중간 인식으로). */
    private LivePreview.Pipe startFeed(int id, CallAudio.Vad vad) {
        LivePreview pv = preview;
        if (pv == null || !pv.ready()) return null;
        return pv.begin(id, vad.snapshot(CallAudio.PARTIAL_MAX_MS));
    }

    /** 녹음 스레드: 통로를 닫는다. 늘 null. */
    private LivePreview.Pipe endFeed(LivePreview.Pipe f) {
        if (f == null) return null;
        LivePreview pv = preview;
        if (pv != null) pv.finish(f);
        else {
            f.close();
            f.closeRead();
        }
        return null;
    }

    /** 이 앱 녹음이 다른 녹음에 밀려 무음이 됐는지 (안드로이드 10+). */
    private static boolean micSilenced(AudioRecord rec) {
        if (Build.VERSION.SDK_INT < 29) return false;
        try {
            android.media.AudioRecordingConfiguration c = rec.getActiveRecordingConfiguration();
            return c != null && c.isClientSilenced();
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** 메인: 중간 글자를 상태에 (폰·PC 어느 쪽이든). 아직 같은 말을 듣는 중일 때만. 첫 글자까지 시간을 잰다. */
    private void partialShow(int id, String raw, String src) {
        String text = CallAudio.dropBad(raw);
        if (ended || id != partialId || !listening || phase != CallAudio.HEARING || text == null || text.isEmpty()
                || text.equals(partialText)) return;
        if (firstFor != id) {
            firstFor = id;
            if (hearAt > 0) partialFirstMs = Math.max(0, SystemClock.elapsedRealtime() - hearAt);
            partialSrc = src; // 마지막 말의 첫 글자가 어디서 왔나 (폰이 늦어 PC 가 먼저 줬으면 pc)
        }
        partialText = text.length() > CallAudio.PARTIAL_TEXT_MAX ? text.substring(text.length() - CallAudio.PARTIAL_TEXT_MAX) : text;
        if (CallAudio.sendTail(text) != null) sendWordId = id; // 1.43: 말 끝 '보내'·'전송' — 조금 조용해지면 바로 보낸다
        else if (sendWordId == id) sendWordId = -1;         // 이어 말했다 ('보내주신 자료…')
        changed();
    }

    /** 녹음 스레드 (1.43): 새 말 — 이어 붙인 조각 수·바로 보내기 표시를 처음부터. */
    private void newPieces(int id) {
        piecesFor = id;
        vadPieces = 1;
        phonePieces = 0;
        mergedLengths = "";
        sendNowReq = false;
        sendWordId = -1;
    }

    // ---------- /api/stt/partial (1.39 — 말하는 중 실시간 글자) ----------

    /** 녹음 스레드가 부른다: 지금까지의 말을 중간 인식으로 보낸다 (한 번에 한 건 — 끝날 때까지 다음은 건너뛴다). */
    private void sendPartial(int id, byte[] pcm) {
        Context app = getApplicationContext();
        partialBusy = true;
        try {
            PARTIAL_NET.execute(() -> {
                int code = 0;
                String text = "";
                try {
                    long t0 = SystemClock.elapsedRealtime();
                    Resp r = post(app, "/api/stt/partial", CallAudio.sttBody(CallAudio.wav(pcm, RATE)),
                            CallAudio.PARTIAL_CONNECT_MS, CallAudio.PARTIAL_READ_MS);
                    code = r.code;
                    text = CallAudio.partialText(r.code, r.body);
                    if (r.code == 200) partialMs = SystemClock.elapsedRealtime() - t0; // 1.40: 보내고 받기까지
                } catch (Throwable ignored) {
                    // 중간 글자는 실패해도 그만 — 최종 인식(/api/stt)은 따로
                } finally {
                    partialBusy = false;
                }
                int c = code;
                String t = text;
                MAIN.post(() -> partialDone(id, c, t));
            });
        } catch (RuntimeException e) {
            partialBusy = false;
        }
    }

    private void partialDone(int id, int code, String text) {
        if (CallAudio.partialUnsupported(code)) partialDown = true; // 옛 사이트 — 이번 통화 동안 더 보내지 않는다
        if (phoneFor == id) return; // 이 말은 폰 안 인식이 이미 글을 주고 있다 (늦게 온 PC 글로 덮지 않는다)
        partialShow(id, text, "pc");
    }

    // ---------- /api/stt ----------

    static final class Stt {
        final boolean ok;
        final int code;
        final String text;
        final boolean lowConf, garbled; // 1.42: 서버의 low_confidence(작거나 짧은 소리)·garbled(깨짐) 표시

        Stt(boolean ok, int code, String text) {
            this(ok, code, text, false, false);
        }

        Stt(boolean ok, int code, String text, boolean lowConf, boolean garbled) {
            this.ok = ok;
            this.code = code;
            this.text = text == null ? "" : text;
            this.lowConf = lowConf;
            this.garbled = garbled;
        }
    }

    /** 사이트의 POST /api/stt 로 말을 글로 바꾼다 (작업 스레드). 실패면 말해 줄 이유. */
    static Stt transcribe(Context ctx, byte[] wavBytes, String phoneText) {
        Resp r = post(ctx, "/api/stt", CallAudio.sttBody(wavBytes, phoneText), STT_CONNECT_MS, STT_READ_MS);
        if (r.code == 200) return new Stt(true, r.code, CallAudio.sttText(r.body), CallAudio.sttFlag(r.body, "low_confidence"),
                CallAudio.sttFlag(r.body, "garbled"));
        return new Stt(false, r.code, r.code == -1 ? "앱 설정에 주소가 없어요." : CallAudio.sttError(r.code, r.body));
    }

    static final class Ask {
        final boolean ok;
        final int code;
        final String text;

        Ask(boolean ok, int code, String text) {
            this.ok = ok;
            this.code = code;
            this.text = text == null ? "" : text;
        }
    }

    /** 사이트의 POST /api/urlapp/ask {text, session} → {ok, text} (작업 스레드). */
    static Ask askServer(Context ctx, String text, String session) {
        JSONObject g = locationBuilt(ctx) ? LocationOnce.forQuestion(ctx, text) : null; // 1.49: 길찾기·위치 질문만
        lastGeo = g == null ? "" : LocationOnce.note(g);
        String phone = CoachLink.state(ctx); // 1.52 폰의 자비스 코치가 켜져 있으면 앱 제어도 (연락 창구 994f)
        Resp r = post(ctx, "/api/urlapp/ask", CallAudio.askBody(text, session, LocationOnce.geoOf(g), CoachLink.can(phone)), ASK_CONNECT_MS, ASK_READ_MS);
        JSONObject cmd = r.code == 200 ? CallAudio.askCommand(r.body) : null;
        if (cmd != null) {
            String a = CoachLink.talk(phone, text, cmd) ? null : CoachLink.give(ctx, cmd, CallAudio.askText(r.body));
            if (a != null) return new Ask(true, 200, a);
            r = post(ctx, "/api/urlapp/ask", CallAudio.askBody(text, session, LocationOnce.geoOf(g)), ASK_CONNECT_MS, ASK_READ_MS); // 못 넘기면 예전처럼 대화로
        }
        if (r.code == 200) {
            String a = CallAudio.askText(r.body);
            if (!a.isEmpty()) return new Ask(true, 200, a);
            return new Ask(false, 200, CallAudio.askError(200, r.body));
        }
        return new Ask(false, r.code, r.code == -1 ? "앱 설정에 주소가 없어요." : CallAudio.askError(r.code, r.body));
    }

    static final class Resp {
        final int code; // -1 주소 없음, 0 연결·시간 초과·예외
        final String body;

        Resp(int code, String body) {
            this.code = code;
            this.body = body == null ? "" : body;
        }
    }

    /** 사이트에 JSON 을 보낸다 (작업 스레드): 앱 웹 화면의 로그인 쿠키 + Origin(같은 출처 검사), 다른 곳으로 넘기면 따라가지 않는다. */
    /** POST /api/tts {"text", "engine":"edge"} → MP3 (5초 안에 못 받거나 소리가 아니면 null). */
    static byte[] edgeAudio(Context ctx, String text) {
        String origin = AlarmSync.origin(ctx);
        if (origin == null || text == null || text.trim().isEmpty()) return null;
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(origin + "/api/tts").openConnection();
            c.setConnectTimeout(TTS_CONNECT_MS);
            c.setReadTimeout(TTS_READ_MS);
            c.setInstanceFollowRedirects(false);
            c.setUseCaches(false);
            try {
                String cookie = CookieManager.getInstance().getCookie(origin + "/");
                if (cookie != null) c.setRequestProperty("Cookie", cookie);
                c.setRequestProperty("User-Agent", WebSettings.getDefaultUserAgent(ctx));
            } catch (RuntimeException ignored) {
                // 웹 화면 구성 요소를 쓸 수 없는 때
            }
            byte[] body = CallAudio.ttsBody(text, "edge").getBytes(StandardCharsets.UTF_8);
            c.setDoOutput(true);
            c.setRequestMethod("POST");
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            c.setRequestProperty("Accept", "audio/mpeg, audio/*");
            c.setRequestProperty("Origin", origin);
            c.setFixedLengthStreamingMode(body.length);
            try (OutputStream out = c.getOutputStream()) {
                out.write(body);
            }
            int code = c.getResponseCode();
            if (code != 200) return null;
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            try (InputStream in = c.getInputStream()) {
                byte[] buf = new byte[16384];
                int r;
                while ((r = in.read(buf)) > 0) {
                    o.write(buf, 0, r);
                    if (o.size() > CallAudio.TTS_MAX_BYTES) return null;
                }
            }
            byte[] b = o.toByteArray();
            return CallAudio.isAudio(code, c.getContentType(), b) ? b : null;
        } catch (Exception e) {
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    static Resp post(Context ctx, String path, String json, int connectMs, int readMs) {
        String origin = AlarmSync.origin(ctx);
        if (origin == null) return new Resp(-1, "");
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(origin + path).openConnection();
            c.setConnectTimeout(connectMs);
            c.setReadTimeout(readMs);
            c.setInstanceFollowRedirects(false); // 로그인 화면 등 다른 곳으로 넘기면 읽지 않는다
            c.setUseCaches(false);
            try {
                String cookie = CookieManager.getInstance().getCookie(origin + "/");
                if (cookie != null) c.setRequestProperty("Cookie", cookie);
                c.setRequestProperty("User-Agent", WebSettings.getDefaultUserAgent(ctx));
            } catch (RuntimeException ignored) {
                // 웹 화면 구성 요소를 쓸 수 없는 때 (업데이트 중 등)
            }
            byte[] body = json.getBytes(StandardCharsets.UTF_8);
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
            return new Resp(code, read(code >= 400 ? c.getErrorStream() : c.getInputStream()));
        } catch (Exception e) {
            return new Resp(0, "");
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
        if (p != CallAudio.HEARING) partialText = ""; // 1.39: 듣는 중이 아니면 중간 글자를 비운다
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
