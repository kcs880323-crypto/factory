package app.jarvis.urlapp;

// 모바일 라이브 코치 (--coach, '자비스 코치' 앱 — 찰스님 2026-12-22 "따로 앱으로 라이브코치 만들어줘").
// PC 요청 20261221-145449-server-5c03 (얼굴 버블 + 접근성 코칭·앱 제어) · 155709-server-2af8 (말·채팅으로 앱 제어, 카톡은 확인 후 전송).
//
//  - 접근성 서비스가 화면 위에 작은 얼굴(56dp, 자비스 아이콘)을 띄운다 (접근성 오버레이 — '다른 앱 위에 표시' 권한이 따로 필요 없다).
//    링 색: 지켜보는 중 청록 · 생각 중 파랑 · 팁 도착 황금 · 민감 앱 보호 중 회색(🔒 눈감기) · 쉬는 중 진회색 · 시키는 중 보라 · 로그인 필요 빨강.
//    끌어서 옮기고, 누르면 말풍선, 길게 누르면 코치 끄기.
//  - 말풍선(글자만 조용히, 자동 음성 없음): [🔊 듣기] [✨ 지금 봐줘] [🎙 시키기] [😴 30분] [✕]
//  - 자동 코칭: 화면이 바뀌고 잠잠해지면(최소 12초 간격) 지금 앱의 이름·제목·노드(최대 60개)를 /api/mobile_coach/analyze 로.
//  - 시키기: /api/mobile_coach/command 로 명령을 읽고(카톡 보내기·앱 열기 등) /api/mobile_coach/plan 을 최대 10번 — 답의 동작
//    (click·type_text·scroll·back·home·open_app·wait·ask_user·done)을 차례로. confirm_required 이거나 버튼 글자가 위험해 보이면
//    확인 카드에서 찰스님이 [실행 허용]/[보내기 승인]을 직접 누를 때만 누른다 (90초 안 누르면 취소).
//  - 안전선은 CoachPolicy: 금융·결제·인증·비밀번호 앱은 읽지도 보내지도 시키지도 않고(0바이트), 메신저는 평소 보기에서 막고
//    직접 시킨 카톡 보내기만, 비밀번호 칸은 비워 보내고 입력하지 않는다.
//  - 코치 스위치(기본 끔)를 끄면 이벤트를 아예 받지 않는다 (접근성 설정을 켜 두어도).

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.accessibilityservice.GestureDescription;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.provider.Settings;
import android.speech.tts.TextToSpeech;
import android.text.method.ScrollingMovementMethod;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

public class CoachService extends AccessibilityService {
    static final String PREFS = "urlapp_coach";
    static final int EVENTS = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED | AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED;
    /** 1.14 보여 주기 동안만 (찰스님이 [👀 보여 줄게요]를 누른 뒤 ~ [✅ 다 했어요]) 누른 곳도 받는다. 평소엔 받지 않는다. */
    static final int TEACH_EVENTS = EVENTS | AccessibilityEvent.TYPE_VIEW_CLICKED | AccessibilityEvent.TYPE_VIEW_LONG_CLICKED;
    static final int TEACH_CLICKS = AccessibilityEvent.TYPE_VIEW_CLICKED | AccessibilityEvent.TYPE_VIEW_LONG_CLICKED;
    static final long TEACH_MAX_MS = 5 * 60_000L, STUCK_FRESH_MS = 3 * 60_000L, RESULT_HOLD_MS = 60_000L;
    static final long EARLY_MS = 500, EARLY_MAX_MS = 1500, SETTLE_MS = 900, SETTLE_MAX_MS = 3000, TIP_SHOW_MS = 15_000;
    static final long SNOOZE_MS = 30 * 60_000L, AUTH_BACKOFF_MS = 10 * 60_000L, CONFIRM_WAIT_S = 90;

    static volatile CoachService instance;

    final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService net = Executors.newCachedThreadPool(); // 1.43 전에는 한 줄이라, ✨ 를 눌러도 하던 자동 보기가 끝날 때까지(길게는 25초) 기다렸다
    private HandlerThread planThread;
    private Handler plan;

    private WindowManager wm;
    private FrameLayout face;
    private TextView badge;
    private GradientDrawable ring;
    private WindowManager.LayoutParams faceLp, balloonLp;
    private LinearLayout balloon, rowMain, rowMain2, rowConfirm, rowRun;
    private TextView bTitle, bText, bAction, bAllow;

    private volatile long lastEventAt, pendingSince;
    private String fgPkg = "", lastSig = "";
    private long lastAnalyzeAt, authFailAt;
    private boolean analyzing, loginWarned;
    private volatile boolean planRunning, planStop;
    private CoachPolicy.Tip lastTip;
    private String ringState = "watch";
    private volatile ArrayBlockingQueue<Boolean> confirmQ;
    private TextToSpeech tts;
    /** 1.12 이어서 대화: 켜져 있는지, 이어진 횟수(10번까지), 최근 3번의 말과 결과(서버 /command·/plan 에 history 로). */
    volatile boolean talk;
    volatile int talkTurns;
    private final ArrayDeque<String[]> history = new ArrayDeque<>();
    /** 1.14 배우기: 보여 주기 중인지·무엇을·누른 곳들, 막힌 일(같이 대화하며 배우기), 마지막 계획 화면의 앱. */
    private volatile boolean teaching;
    private String teachGoal = "";
    private CoachPolicy.Command teachCmd;
    private final List<CoachPolicy.Step> teachSteps = new ArrayList<>();
    private long teachLastAt;
    private volatile String stuckGoal = "", stuckHeard = "", stuckPkg = "", stuckLabel = "";
    private volatile long stuckAt;
    private volatile String lastPkg = "", lastLabel = "";
    private volatile String pendingHint, extraHint;
    private LinearLayout rowTeach, rowOffer, rowDo, rowLog;
    private LinearLayout rowKakaoAllow; // 1.23 카톡 허용 · 중요 카톡 미리보기
    // 1.25 PC 자비스에게 맡기기 (CoachPc)
    private LinearLayout rowPc;
    private final String pcSess = "coach-" + Long.toHexString(System.nanoTime());
    private volatile String pcKind = "", pcConv = "", pcLabel = "", pcJob = "", pcJobLabel = "", pcStep = "";
    private volatile long pcLabelAt, pcTalkAt;
    private volatile CoachPc.Ask pcAsk;
    private volatile String[] pcCard; // 아직 못 보여 준 카드 {모양, 제목, 글}
    private LinearLayout rowKakaoSum; // 1.24 PC 가 카톡 화면을 막을 때: 이미 되는 '채팅방 요약' 길로
    private volatile long taskEndAt;
    private volatile String localNote; // 1.16 폰 말풍선에만 보이는 덧말 (파일 이름 등 — 서버로 가는 기록에는 넣지 않음)
    private CoachPolicy.Tip tipShown;
    private TextView bOffer;
    private boolean ttsReady;
    private String ttsPending;
    private List<String[]> appsCache;
    private long appsAt;

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    // ---------- 1.8 카톡 채팅방 별명 (폰에만 저장) ----------

    /** {별명: 카톡 채팅방 이름}, 저장한 순서대로. */
    static java.util.Map<String, String> aliases(Context c) {
        java.util.Map<String, String> m = new java.util.LinkedHashMap<>();
        try {
            JSONObject o = new JSONObject(prefs(c).getString("kakao_alias", "{}"));
            java.util.Iterator<String> it = o.keys();
            while (it.hasNext()) {
                String k = it.next();
                String v = o.optString(k, "").trim();
                if (!k.trim().isEmpty() && !v.isEmpty()) m.put(k.trim(), v);
            }
        } catch (Exception ignored) {
            // 깨진 값이면 빈 목록
        }
        return m;
    }

    static void putAlias(Context c, String alias, String room) {
        java.util.Map<String, String> m = aliases(c);
        m.remove(alias.trim());
        m.put(alias.trim(), room.trim());
        saveAliases(c, m);
    }

    static void removeAlias(Context c, String alias) {
        java.util.Map<String, String> m = aliases(c);
        m.remove(alias);
        saveAliases(c, m);
    }

    private static void saveAliases(Context c, java.util.Map<String, String> m) {
        JSONObject o = new JSONObject();
        try {
            for (java.util.Map.Entry<String, String> e : m.entrySet()) o.put(e.getKey(), e.getValue());
        } catch (Exception ignored) {
            // 넣을 수 없는 값 없음
        }
        prefs(c).edit().putString("kakao_alias", o.toString()).apply();
    }

    // ---------- 1.21 앱 → 폴더 (찰스님이 정한 것, 폰에만) ----------

    static java.util.Map<String, String> folderLearned(Context c) {
        java.util.Map<String, String> m = new java.util.LinkedHashMap<>();
        try {
            JSONObject o = new JSONObject(prefs(c).getString("folder_learned", "{}"));
            java.util.Iterator<String> it = o.keys();
            while (it.hasNext()) {
                String k = it.next();
                String v = o.optString(k, "").trim();
                if (!k.isEmpty() && !v.isEmpty()) m.put(k, v);
            }
        } catch (Exception ignored) {
            // 깨진 값이면 빈 목록
        }
        return m;
    }

    static void putFolderLearned(Context c, String app, String folder) {
        java.util.Map<String, String> m = folderLearned(c);
        String k = CoachPolicy.norm(app);
        if (k.isEmpty() || folder == null || folder.trim().isEmpty()) return;
        m.remove(k);
        m.put(k, folder.trim());
        JSONObject o = new JSONObject();
        try {
            int skip = Math.max(0, m.size() - 200), i = 0;
            for (java.util.Map.Entry<String, String> e : m.entrySet()) if (i++ >= skip) o.put(e.getKey(), e.getValue());
        } catch (Exception ignored) {
            // 넣을 수 없는 값 없음
        }
        prefs(c).edit().putString("folder_learned", o.toString()).apply();
    }

    /** 1.22 폴더 안 앱 이름 기억 {폴더 열쇠: {at, apps}} — 폴더를 매번 다 열지 않게 (폰에만, 7일). */
    static java.util.Map<String, List<String>> folderCache(Context c) {
        java.util.Map<String, List<String>> m = new java.util.LinkedHashMap<>();
        long now = System.currentTimeMillis();
        try {
            JSONObject o = new JSONObject(prefs(c).getString("folder_cache", "{}"));
            java.util.Iterator<String> it = o.keys();
            while (it.hasNext()) {
                String k = it.next();
                JSONObject e = o.optJSONObject(k);
                if (e == null || now - e.optLong("at", 0) > 7L * 24 * 3600_000) continue;
                JSONArray a = e.optJSONArray("apps");
                List<String> l = new ArrayList<>();
                if (a != null) for (int i = 0; i < a.length(); i++) l.add(a.optString(i, ""));
                m.put(k, l);
            }
        } catch (Exception ignored) {
            // 깨진 값이면 빈 목록
        }
        return m;
    }

    static void putFolderCache(Context c, String key, List<String> apps) {
        try {
            JSONObject o = new JSONObject(prefs(c).getString("folder_cache", "{}"));
            JSONArray a = new JSONArray();
            for (String x : apps) a.put(x);
            o.put(key, new JSONObject().put("at", System.currentTimeMillis()).put("apps", a));
            prefs(c).edit().putString("folder_cache", o.toString()).apply();
        } catch (Exception ignored) {
            // 저장 못 함
        }
    }

    // ---------- 1.14 배운 것 (폰에만 저장) ----------

    static List<CoachPolicy.Tip2> tips(Context c) {
        List<CoachPolicy.Tip2> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(prefs(c).getString("learn_tips", "[]"));
            for (int i = 0; i < a.length(); i++) {
                CoachPolicy.Tip2 t = CoachPolicy.Tip2.of(a.optJSONObject(i));
                if (t != null) out.add(t);
            }
        } catch (Exception ignored) {
            // 깨진 값이면 빈 목록
        }
        return out;
    }

    static void addTip(Context c, String pkg, String label, String text) {
        List<CoachPolicy.Tip2> l = tips(c);
        CoachPolicy.Tip2 t = new CoachPolicy.Tip2();
        t.pkg = pkg == null ? "" : pkg;
        t.label = CoachPolicy.cut(label, 40);
        t.text = CoachPolicy.cut(text, CoachPolicy.TIP_MAX);
        t.at = System.currentTimeMillis();
        for (int i = l.size() - 1; i >= 0; i--) if (l.get(i).pkg.equals(t.pkg) && l.get(i).text.equals(t.text)) l.remove(i);
        l.add(t);
        while (l.size() > CoachPolicy.LEARN_MAX_TIPS) l.remove(0);
        JSONArray a = new JSONArray();
        for (CoachPolicy.Tip2 x : l) a.put(x.json());
        prefs(c).edit().putString("learn_tips", a.toString()).apply();
    }

    static void removeTip(Context c, int i) {
        List<CoachPolicy.Tip2> l = tips(c);
        if (i < 0 || i >= l.size()) return;
        l.remove(i);
        JSONArray a = new JSONArray();
        for (CoachPolicy.Tip2 x : l) a.put(x.json());
        prefs(c).edit().putString("learn_tips", a.toString()).apply();
    }

    static List<CoachPolicy.Recipe> recipes(Context c) {
        List<CoachPolicy.Recipe> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(prefs(c).getString("learn_recipes", "[]"));
            for (int i = 0; i < a.length(); i++) {
                CoachPolicy.Recipe r = CoachPolicy.Recipe.of(a.optJSONObject(i));
                if (r != null) out.add(r);
            }
        } catch (Exception ignored) {
            // 깨진 값이면 빈 목록
        }
        return out;
    }

    static void saveRecipes(Context c, List<CoachPolicy.Recipe> l) {
        while (l.size() > CoachPolicy.LEARN_MAX_RECIPES) l.remove(0);
        JSONArray a = new JSONArray();
        for (CoachPolicy.Recipe r : l) a.put(r.json());
        prefs(c).edit().putString("learn_recipes", a.toString()).apply();
    }

    static void removeRecipe(Context c, int i) {
        List<CoachPolicy.Recipe> l = recipes(c);
        if (i < 0 || i >= l.size()) return;
        l.remove(i);
        saveRecipes(c, l);
    }

    // ---------- 1.35 한 번 한 일 기억 (폰에만 저장, 서버로 보내지 않음) — 규칙은 CoachMemo ----------

    static List<CoachMemo.Spot> spots(Context c) {
        return CoachMemo.spots(prefs(c).getString("learn_spots", ""));
    }

    static void saveSpots(Context c, List<CoachMemo.Spot> l) {
        prefs(c).edit().putString("learn_spots", CoachMemo.spotsJson(l)).apply();
    }

    static void removeSpot(Context c, int i) {
        List<CoachMemo.Spot> l = spots(c);
        if (i < 0 || i >= l.size()) return;
        l.remove(i);
        saveSpots(c, l);
    }

    static List<CoachMemo.Route> routes(Context c) {
        return CoachMemo.routes(prefs(c).getString("learn_routes", ""));
    }

    static void saveRoutes(Context c, List<CoachMemo.Route> l) {
        prefs(c).edit().putString("learn_routes", CoachMemo.routesJson(l)).apply();
    }

    static void removeRoute(Context c, int i) {
        List<CoachMemo.Route> l = routes(c);
        if (i < 0 || i >= l.size()) return;
        l.remove(i);
        saveRoutes(c, l);
    }

    /** 코치 스위치 (기본 끔). */
    static boolean on(Context c) {
        return prefs(c).getBoolean("on", false);
    }

    static boolean auto(Context c) {
        return prefs(c).getBoolean("auto", true);
    }

    static long snoozeUntil(Context c) {
        return prefs(c).getLong("snooze_until", 0);
    }

    static void setOn(Context c, boolean v) {
        prefs(c).edit().putBoolean("on", v).remove("snooze_until").apply();
        CoachService s = instance;
        if (s != null) s.main.post(s::applyOn);
    }

    static void setAuto(Context c, boolean v) {
        prefs(c).edit().putBoolean("auto", v).apply();
    }

    /** 1.12 이어서 대화: 일이 끝나면 아래 막대로 다시 듣기 (기본 켬 — 찰스님 12-22 '작업 끝나면 다시 대화 활성화'). */
    static boolean follow(Context c) {
        return prefs(c).getBoolean("talk_follow", true);
    }

    static void setFollow(Context c, boolean v) {
        prefs(c).edit().putBoolean("talk_follow", v).apply();
        if (!v) endTalk();
    }

    // ---------- 1.23 카톡 화면 읽기 · 중요 카톡 미리보기 (폰 설정, 기본 끔) ----------

    /** 1.38 화면 사진 같이 보기 (기본 켬 — 직접 시키거나 ✨ 지금 봐줘를 누르셨을 때만 찍는다). */
    static boolean eyes(Context c) {
        return prefs(c).getBoolean("eyes", true);
    }

    static void setEyes(Context c, boolean v) {
        prefs(c).edit().putBoolean("eyes", v).apply();
    }

    /** 1.39 대화 내용을 바깥 AI 로 보냈다고 PC 가 답한 적이 있으면 그 이름 (💬 스위치를 다시 켜면 지운다). */
    static String chatBroke(Context c) {
        return prefs(c).getString("chat_broke", "");
    }

    static void setChatBroke(Context c, String by) {
        prefs(c).edit().putString("chat_broke", by).apply();
    }

    private volatile long chatAt; // 1.69 마지막으로 대화를 읽거나 본 때
    private volatile boolean chatDeep; // 1.69 대화 앱의 내용이 정말 섞였는지 (아니면 다른 앱으로 넘어간 뒤 chatJob 을 푼다 — 찰스님 허락 12-29)
    private volatile boolean chatJob; // 1.39 지금 하는 일에 대화 앱의 내용이 섞였는지 (그 일이 끝날 때까지, 다른 앱으로 옮겨 가도)

    /** 1.39 대화 앱 (카톡·텔레그램·문자). 처음 값은 켬 — 1.23 카톡 스위치를 직접 끄셨으면 끔 그대로. */
    static boolean chatRead(Context c) {
        SharedPreferences p = prefs(c);
        return p.getBoolean("chat_read", p.getBoolean("kakao_read", true));
    }

    static boolean kakaoAlert(Context c) {
        return prefs(c).getBoolean("kakao_alert", false);
    }

    static void setChatRead(Context c, boolean v) {
        prefs(c).edit().putBoolean("chat_read", v).remove("chat_broke").apply();
        CoachPolicy.chatRead = v;
        CoachService s = instance;
        if (s != null) s.main.post(s::refreshRing);
    }

    static void setKakaoAlert(Context c, boolean v) {
        prefs(c).edit().putBoolean("kakao_alert", v).apply();
        CoachService s = instance;
        if (s != null) s.main.post(() -> s.setEvents(s.teaching ? s.events() | TEACH_CLICKS : s.events()));
    }

    /** 카톡 미리보기의 '늘 알림'(kakao_vip)·'알림 끔'(kakao_mute) 이름 (폰에만, 각 100개). */
    static List<String> kakaoList(Context c, String key) {
        List<String> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(prefs(c).getString(key, "[]"));
            for (int i = 0; i < a.length(); i++) if (!a.optString(i, "").isEmpty()) out.add(a.optString(i));
        } catch (Exception ignored) {
            // 깨진 값이면 빈 목록
        }
        return out;
    }

    static void kakaoListPut(Context c, String key, String name, boolean add) {
        if (name == null || name.trim().isEmpty()) return;
        String other = "kakao_vip".equals(key) ? "kakao_mute" : "kakao_vip";
        for (String k : add ? new String[]{key, other} : new String[]{key}) {
            List<String> l = kakaoList(c, k);
            l.removeIf(x -> CoachPolicy.norm(x).equals(CoachPolicy.norm(name)));
            if (add && k.equals(key)) l.add(name.trim());
            while (l.size() > 100) l.remove(0);
            prefs(c).edit().putString(k, new JSONArray(l).toString()).apply();
        }
    }

    /** 1.35 열어 보신 것(+1점)과 거듭 닫으신 것(세 번에 −1점 — ✕ 는 '다 읽었다'는 뜻일 때가 많다)으로 배운 점수 (−2~2, 폰에만, 100곳). */
    static int kakaoLearned(Context c, String name) {
        try {
            return new JSONObject(prefs(c).getString("kakao_learn", "{}")).optInt(CoachPolicy.norm(name), 0) / 3;
        } catch (Exception e) {
            return 0;
        }
    }

    static void kakaoLearn(Context c, String name, int add) {
        if (name == null || name.trim().isEmpty()) return;
        try {
            JSONObject o = new JSONObject(prefs(c).getString("kakao_learn", "{}"));
            String k = CoachPolicy.norm(name);
            int v = Math.max(-6, Math.min(6, o.optInt(k, 0) + add));
            o.remove(k);
            if (v != 0) o.put(k, v);
            while (o.length() > 100) o.remove(o.keys().next());
            prefs(c).edit().putString("kakao_learn", o.toString()).apply();
        } catch (Exception ignored) {
            // 배우지 못해도 그만
        }
    }

    static int kakaoLearnedCount(Context c) {
        try {
            return new JSONObject(prefs(c).getString("kakao_learn", "{}")).length();
        } catch (Exception e) {
            return 0;
        }
    }

    static void kakaoForget(Context c) {
        prefs(c).edit().remove("kakao_learn").apply();
    }

    /** 받을 이벤트: 창·내용 바뀜 + (중요 카톡 미리보기를 켰으면) 알림. */
    int events() {
        return EVENTS | (kakaoAlert(this) ? AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED : 0) | (roll != null && roll.isOn() ? AccessibilityEvent.TYPE_VIEW_SCROLLED : 0);
    }

    /** 이어서 대화를 끝낸다 (✕·'그만'·말 없음·설정에서 끔). */
    static void endTalk() {
        CoachService s = instance;
        if (s == null) return;
        s.talk = false;
        s.talkTurns = 0;
    }

    static void wake(Context c) {
        prefs(c).edit().remove("snooze_until").apply();
        CoachService s = instance;
        if (s != null) s.main.post(s::applyOn);
    }

    /** 접근성 설정에서 이 서비스가 켜져 있는지. */
    static boolean accessibilityOn(Context c) {
        if (instance != null) return true;
        try {
            String list = Settings.Secure.getString(c.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            String me = c.getPackageName() + "/" + CoachService.class.getName();
            return list != null && (list.contains(me) || list.contains(c.getPackageName() + "/.CoachService"));
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** 시키기 창·사이트(urlappMobileControl)에서: 글로 시킨 일. 코치가 꺼져 있으면 false. */
    static boolean goal(Context c, String text) {
        return goal(c, text, false);
    }

    /** talk=true: 시키기 막대·창에서 찰스님이 직접 말한 것 — 끝나면 이어서 대화(다시 듣기). */
    static boolean goal(Context c, String text, boolean talk) {
        CoachService s = instance;
        if (s == null || !on(c) || text == null || text.trim().isEmpty()) return false;
        if (talk) s.talk = true;
        String t = text.trim();
        if (t.length() > CoachPolicy.GOAL_MAX) t = t.substring(0, CoachPolicy.GOAL_MAX);
        final String goal = t;
        if (talk && s.planRunning) s.cutIn("하는 중에 새로 말씀하심"); // 1.31 하는 중에 한 말: 멈추고, 그 말을 더해 이어서
        CoachPoint.Aim a = talk ? s.takeAim() : null;
        s.plan.postDelayed(() -> {
            s.goalAim = a;
            s.runGoal(goal);
        }, 900); // 시키기 창이 닫히고 원래 앱이 앞에 오기를 기다린다
        return true;
    }

    /** 사이트가 /api/mobile_coach/command 로 읽어 넘긴 명령. */
    static boolean command(Context c, CoachPolicy.Command cmd) {
        CoachService s = instance;
        if (s == null || !on(c) || cmd == null) return false;
        s.plan.post(() -> {
            s.begin(cmd.goal.isEmpty() ? cmd.heard : cmd.goal);
            s.runCommand(cmd);
        });
        return true;
    }

    // ---------- 1.71 자비스 앱(워치·이어폰 통화)에서 넘어온 일 (CoachLink, 연락 창구 994f) ----------

    static final long HELD_MS = 180_000;
    private volatile CoachPolicy.Command held; // 폰이 잠겨 있어 기다리는 일 (하나, 3분)
    private volatile long heldAt;

    /** 지금 받을 수 있는지: ok · busy(하는 중) · locked(화면이 꺼졌거나 잠김) · off. */
    static String ready(Context c) {
        CoachService s = instance;
        if (s == null || !on(c)) return "off";
        if (s.planRunning || s.confirmQ != null || s.teaching) return "busy";
        return s.away() ? "locked" : "ok";
    }

    /** 넘겨받은 일을 시작한다. 안전선(금융 앱 차단·확인 카드)은 폰에서 시키신 것과 같다. 잠겨 있으면 풀 때까지 3분 갖고 있는다. */
    static String handed(Context c, CoachPolicy.Command cmd) {
        String st = cmd == null ? "off" : cmd.blocked ? "blocked" : ready(c);
        CoachService s = instance;
        if (s == null) return "off";
        if (st.equals("locked")) {
            s.held = cmd;
            s.heldAt = System.currentTimeMillis();
            s.ui(s::watchUnlock);
        }
        s.log("받음", "워치·이어폰에서 시키신 일" + (st.equals("ok") ? "" : " → " + (st.equals("locked") ? "잠겨 있어 풀면 시작" : st)));
        return st.equals("ok") && !command(c, cmd) ? "off" : st;
    }

    /** 잠금을 푸셨으면 기다리던 일을 시작한다. */
    private void runHeld() {
        CoachPolicy.Command c = held;
        if (c == null || away()) return;
        held = null;
        if (System.currentTimeMillis() - heldAt > HELD_MS || planRunning || confirmQ != null || teaching) {
            log("받음", "기다리던 일을 하지 않음 — " + (planRunning || confirmQ != null || teaching ? "다른 일을 하는 중" : "3분이 지남"));
            return;
        }
        command(this, c);
    }

    // ---------- 1.31 하던 일 이어서 (찰스님 "이어서 말하기 하면 작업이 끝나기 전까지는 맥락에 맞게 작업하던 내용과 이어져야지") ----------

    private volatile CoachTalk.Task task; // 방금 시킨 일 (끝났는지·어디까지 갔는지)
    private volatile String taskSaid = "";

    private void begin(String said) {
        taskSaid = CoachPolicy.cut(said == null ? "" : said.trim(), CoachPolicy.GOAL_MAX);
        boolean front = CoachPolicy.messenger(currentPkg(), "");
        chatDeep = CoachPrivate.text(taskSaid) || front && CoachPrivate.points(taskSaid);
        chatJob = chatDeep || front;
        task = new CoachTalk.Task(taskSaid, "하는 중", System.currentTimeMillis(), true);
    }

    /** 이어서 한 말을 하던 일에 더해 적는다. */
    private void beginMore(String text) {
        CoachTalk.Task p = task;
        begin(p == null || !p.fresh(System.currentTimeMillis()) ? text : CoachTalk.core(text).isEmpty() ? p.said : CoachTalk.joined(p, text, CoachPolicy.GOAL_MAX));
    }

    private volatile String taskPkg = ""; // 1.69 그 일이 끝났을 때 앞에 있던 앱

    /** 그 일이 끝난 뒤 다른 앱으로 옮기셨는지 (알 수 없으면 아니다). */
    private boolean moved() {
        String p = taskPkg == null ? "" : taskPkg, n = currentPkg();
        return !p.isEmpty() && !n.isEmpty() && !p.equals(n) && !away(p) && !away(n);
    }

    private boolean away(String pkg) {
        return pkg.equals(getPackageName()) || pkg.equals("com.android.systemui") || pkg.equals("android");
    }

    /** 1.69 화면을 나눠 쓰시는 등 대화 앱이 아직 보이는지 (못 읽으면 보인다고 본다). */
    private boolean chatSeen() {
        try {
            for (AccessibilityWindowInfo w : getWindows()) {
                if (w.getType() != AccessibilityWindowInfo.TYPE_APPLICATION) continue;
                AccessibilityNodeInfo r = w.getRoot();
                String p = r == null ? "" : str(r.getPackageName());
                if (CoachPolicy.messenger(p, label(p))) return true;
            }
            return false;
        } catch (RuntimeException e) {
            return true;
        }
    }

    /** 이 말만으로 다 갖춘 새 일인지. */
    private boolean whole(String text, Map<String, String> al) {
        if (CoachPolicy.folderCommand(text) != null || CoachPolicy.photoCleanup(text) != null || CoachPolicy.aliasCommand(text) != null || CoachPolicy.kakaoReply(text, al) != null
                || CoachPolicy.fileCleanup(text) != null || CoachPolicy.verAsk(text, CoachPolicy.fileApp(currentPkg())) != null || CoachPc.pcTask(text) != null) return true;
        String[] k = CoachPolicy.kakaoSend(CoachPolicy.kakaoText(text, al));
        if (k != null && !k[0].isEmpty()) return true;
        String[] app = CoachTalk.corrects(text) ? null : CoachPolicy.mentionedApp(text, apps());
        return app != null && (CoachTalk.order(text) || !CoachTalk.asked(task) && text.replace(" ", "").length() <= app[1].replace(" ", "").length() + 1); // '유튜브 열어 줘'·'유튜브'
    }

    /** at 뒤에 다른 일을 시켰는지. */
    private boolean laterThan(long at) {
        CoachTalk.Task t = task;
        return t != null && t.at > at + 3000 || taughtAt > at; // 1.53 그 뒤에 보여 주며 가르치셨으면 그 이야기
    }

    /** 1.41 멈추는 까닭을 기록에 남긴다 (기록 20:06:12 는 무엇이 멈췄는지 알 수 없었다). */
    private void stopBy(String who) {
        if (planRunning && !planStop) log("멈춤", who);
        planStop = true;
    }

    private volatile long allowedAt, confirmAt; // 승인을 누르신 때, 승인 카드가 뜬 때

    /** 승인 단추를 두 번 누르신 것이면(그 자리에 바로 생긴 ■ 멈추기) 멈추지 않는다. */
    private boolean doubled() {
        long now = System.currentTimeMillis();
        if (!CoachHand.twice(now, allowedAt)) return false;
        log("동작", "승인하고 " + (now - allowedAt) + "ms 뒤 같은 자리가 또 눌림 → 두 번 누르신 것으로 보고 이어서 함");
        return true;
    }

    /** 하는 중에 멈추기 (눌러도 되는지 묻던 것은 '아니오'로). */
    private void cutIn(String who) {
        stopBy(who);
        answerConfirm(false);
    }

    /** 듣는 막대에 보일 '무슨 일에 이어서' (없으면 빈 글). */
    static volatile String heardNote = ""; // 1.40 어떻게 들었는지 (기록에 한 줄)

    /** 1.40 말 끝 기다리기 설정 (CoachTurn.NORMAL·SLOW·FAST). */
    static int turnPace(Context c) {
        return prefs(c).getInt("turn_pace", CoachTurn.NORMAL);
    }

    static void setTurnPace(Context c, int pace) {
        prefs(c).edit().putInt("turn_pace", pace).apply();
    }

    /** 1.40 코치가 물어본 것이 있어 '네 명'·'1시'만으로도 답이 되는 때인지. */
    static boolean waitingAnswer() {
        CoachService s = instance;
        return s != null && (s.pcAsk != null || s.bookReq != null && System.currentTimeMillis() - s.bookAt < 120_000);
    }

    static String talkLabel() {
        CoachService s = instance;
        return s == null ? "" : CoachTalk.label(s.task, System.currentTimeMillis());
    }

    /** '그만'·'고마워' = 하던 일도 여기까지. */
    static void dropTask() {
        CoachService s = instance;
        if (s != null) s.task = null;
    }

    // ---------- 생명 주기 ----------

    /** 코치 화면이 서버에 닿았다 (로그인 쿠키로 /status 200): 로그인 기다림을 풀고 링을 원래대로. */
    static void serverOk() {
        CoachService s = instance;
        if (s == null) return;
        s.main.post(() -> {
            if (s.authFailAt == 0) return;
            s.authFailAt = 0;
            s.loginWarned = false;
            s.hideBalloon();
            s.refreshRing();
        });
    }

    /** 1.3 상태 점검: 얼굴을 띄우지 못한 이유 (코치 화면에 보인다). */
    static volatile String faceError;

    /** 얼굴이 지금 화면에 붙어 있는지. */
    boolean faceShown() {
        return face != null && face.getParent() != null;
    }

    /**
     * 1.19 글로 시키는 창이 열려 있는 동안 얼굴을 잠깐 숨긴다 (찰스님 캡처: 얼굴이 창의 안내 글을 가림).
     * 보이지 않게 + 손가락도 통과(FLAG_NOT_TOUCHABLE) — 창이 닫히거나 3분이 지나면 다시.
     */
    static void faceAside(boolean aside) {
        CoachService s = instance;
        if (s != null) s.main.post(() -> s.setFaceAside(aside));
    }

    private final Runnable faceBack = () -> setFaceAside(false);

    private void setFaceAside(boolean aside) {
        main.removeCallbacks(faceBack);
        if (face == null || faceLp == null || wm == null) return;
        face.setVisibility(aside ? View.INVISIBLE : View.VISIBLE);
        if (aside) faceLp.flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        else faceLp.flags &= ~WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        try {
            if (face.getParent() != null) wm.updateViewLayout(face, faceLp);
        } catch (RuntimeException ignored) {
            // 얼굴 창이 막 떨어짐
        }
        if (aside) main.postDelayed(faceBack, 180_000);
    }

    /** 코치 화면의 [얼굴 다시 띄우기]: 떼었다가 다시 붙인다. */
    void reshowFace() {
        removeOverlay();
        applyOn();
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
        CoachPolicy.chatRead = chatRead(this);
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        planThread = new HandlerThread("coach-plan");
        planThread.start();
        plan = new Handler(planThread.getLooper());
        // 1.3: 접근성을 켠 것 자체가 '코치를 쓰겠다'는 뜻 — 코치 켜기를 한 번도 만진 적 없으면 같이 켠다
        // (1.2 까지는 '코치 켜기'와 접근성을 따로 켜야 해서, 접근성만 켜면 얼굴이 안 떴다)
        if (!prefs(this).contains("on")) prefs(this).edit().putBoolean("on", true).apply();
        try {
            applyOn();
        } catch (RuntimeException e) { // 서비스가 죽으면 안드로이드가 접근성을 꺼 버리므로, 이유만 남기고 살아 있는다
            faceError = e.getClass().getSimpleName() + ": " + e.getMessage();
        }
        resumePc(); // 1.25 지켜보던 PC 작업(예약 등) 이어서
        watchUnlock();
    }

    @Override
    public boolean onUnbind(Intent intent) {
        shutdown();
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        shutdown();
        super.onDestroy();
    }

    private void shutdown() {
        if (instance == this) instance = null;
        stopBy("폰이 코치의 접근성 서비스를 끝냄");
        ArrayBlockingQueue<Boolean> q = confirmQ;
        if (q != null) q.offer(false);
        main.removeCallbacksAndMessages(null);
        if (unlocked != null) {
            try {
                unregisterReceiver(unlocked);
            } catch (RuntimeException ignored) {
                // 이미 풀림
            }
            unlocked = null;
        }
        removeOverlay();
        if (tts != null) {
            try {
                tts.shutdown();
            } catch (RuntimeException ignored) {
                // 이미 닫힘
            }
            tts = null;
            unfocusOwn();
        }
        if (planThread != null) planThread.quitSafely();
        net.shutdownNow();
    }

    @Override
    public void onInterrupt() {
        // 읽어 주기를 하지 않으므로 멈출 것이 없다
    }

    /** 스위치에 맞게: 켜면 이벤트를 받고 얼굴을 띄운다, 끄면 이벤트도 얼굴도 없다. */
    void applyOn() {
        boolean on = on(this);
        try {
            AccessibilityServiceInfo info = getServiceInfo();
            if (info != null) {
                info.eventTypes = on ? (teaching ? events() | TEACH_CLICKS : events()) : 0;
                setServiceInfo(info);
            }
        } catch (RuntimeException ignored) {
            // 연결 중
        }
        if (!on) {
            stopBy("코치가 꺼짐");
            answerConfirm(false);
            removeOverlay();
            return;
        }
        showFace();
        refreshRing();
        lookJarvis(); // 1.56
        lookHand();
    }

    private boolean snoozed() {
        return System.currentTimeMillis() < snoozeUntil(this);
    }

    // ---------- 이벤트 ----------

    @Override
    public void onAccessibilityEvent(AccessibilityEvent e) {
        if (e == null || !on(this)) return;
        CharSequence p = e.getPackageName();
        if (p == null) return;
        String pkg = p.toString();
        if (pkg.equals(getPackageName()) || pkg.equals("com.android.systemui")) return;
        int type = e.getEventType();
        if (type == AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED) {
            onNotice(e, pkg);
            return;
        }
        if (type == AccessibilityEvent.TYPE_VIEW_SCROLLED) { // 1.68 자동 스크롤 중에만 받는다
            if (roll != null) roll.onScrolled(e);
            return;
        }
        if (pcCard != null) showPcCard(); // 1.25 PC 자비스의 물음·결과 (바빠서 미룬 것)
        if (notesWaiting) showNotes(); // 화면이 꺼져 있거나 바빠서 미룬 중요 카톡
        if (type == AccessibilityEvent.TYPE_VIEW_CLICKED || type == AccessibilityEvent.TYPE_VIEW_LONG_CLICKED) {
            if (teaching) recordStep(e, pkg, type == AccessibilityEvent.TYPE_VIEW_LONG_CLICKED);
            return;
        }
        if (teaching && !teachDue) { // 1.53 계속 움직이는 화면에서도 돌게 미루지 않고 한 번씩
            teachDue = true;
            main.postDelayed(teachLook, 300);
        }
        long now = System.currentTimeMillis();
        if (roll != null && type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && !isIme(pkg)) roll.changed(pkg);
        if (pointer != null) pointer.changed(type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && !isIme(pkg) ? pkg : null); // 손동작: 막을 화면이면 카메라부터 멈춘다
        if (e.getEventType() == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && !pkg.equals(fgPkg) && !isIme(pkg)) {
            fgPkg = pkg;
            onForeground();
            syncFloat(); // 1.58 금융 앱이 앞에 오면 답 창을 바로 숨긴다
        }
        lastEventAt = now;
        if (pendingSince == 0) pendingSince = now;
        main.removeCallbacks(settle);
        long at = Math.min(SETTLE_MS, Math.max(0, pendingSince + SETTLE_MAX_MS - now));
        main.postDelayed(settle, at);
        if (earlySince == 0) earlySince = now; // 1.43 폰이 스스로 짚는 일은 더 빨리
        main.removeCallbacks(early);
        main.postDelayed(early, Math.min(EARLY_MS, Math.max(0, earlySince + EARLY_MAX_MS - now)));
    }

    private boolean isIme(String pkg) {
        String p = pkg.toLowerCase(Locale.ROOT);
        return p.contains("inputmethod") || p.contains("honeyboard") || p.contains("keyboard") || p.endsWith(".ime");
    }

    private void onForeground() {
        if (planRunning) return;
        lastIdea = null;
        if (balloon != null && balloon.getParent() != null && rowConfirm.getVisibility() != View.VISIBLE
                && (tipUp || lastTip != null && System.currentTimeMillis() - balloonAt > 4000)) hideBalloon(); // 1.35 막 나온 결과가 뒤늦은 화면 소식에 사라지지 않게
        if (CoachPolicy.isKakao(fgPkg) && !notes.isEmpty()) clearNotes(); // 카톡을 직접 여셨으니 보신 것
        refreshRing();
    }

    /** 앞에 있는 앱에 맞는 링 색. */
    private void refreshRing() {
        if (face == null) return;
        if (planRunning) setRing("run");
        else if (snoozed()) setRing("rest");
        else if (!notes.isEmpty()) setRing("note");
        else if (!fgPkg.isEmpty() && CoachPolicy.blockedForWatch(fgPkg, label(fgPkg))) setRing("private");
        else if (authFailAt > 0 && System.currentTimeMillis() - authFailAt < AUTH_BACKOFF_MS) setRing("error");
        else setRing("watch");
    }

    private long earlySince;

    /** 지금은 스스로 말을 꺼내지 않을 때인지. */
    private boolean hush() {
        if (!on(this) || planRunning || confirmQ != null || teaching) return true;
        if (roll != null && roll.shown()) return true; // 1.68 보시는 중에 팁이 뜨지 않게 (PC 에도 묻지 않는다)
        if (pcCard != null || pcVisible()) return true; // 1.25 PC 자비스의 물음·확인 카드를 자동 팁이 덮지 않게
        if (System.currentTimeMillis() - taskEndAt < RESULT_HOLD_MS) return true; // 1.15 시킨 일의 결과를 자동 팁이 덮지 않게
        if (snoozed() || !auto(this)) return true;
        return balloon != null && balloon.getParent() != null && (!tipUp || ideaUp != null); // 1.35 읽고 계신 결과·물음을(1.43 폰이 짚은 제안도) 팁이 덮지 않게
    }

    /** 1.43 폰이 바로 짚을 일은 화면이 0.5초 멈추면 (PC 에 묻지 않으니 기다릴 까닭이 없다). */
    private final Runnable early = new Runnable() {
        @Override
        public void run() {
            earlySince = 0;
            if (!hush()) idea(currentPkg());
        }
    };

    private final Map<String, Integer> dry = new HashMap<>(); // 1.43 그 앱에서 PC 가 할 말이 없던 것이 이어진 횟수

    private final Runnable settle = new Runnable() {
        @Override
        public void run() {
            pendingSince = 0;
            if (analyzing || hush()) return;
            String pkg = currentPkg();
            if (idea(pkg)) return; // 1.35 폰이 바로 짚어 줄 것이 있으면 PC 에 묻지 않는다
            if (pkg.isEmpty() || pkg.equals(homePkg()) || !CoachIdea.may(ideaStats(), "tip:" + pkg, System.currentTimeMillis())) return; // 홈 화면 · 팁을 늘 닫으신 앱
            if (authFailAt > 0 && System.currentTimeMillis() - authFailAt < AUTH_BACKOFF_MS) return;
            long gap = System.currentTimeMillis() - lastAnalyzeAt, need = CoachIdea.askGap(!pkg.equals(analyzePkg), dry.containsKey(pkg) ? dry.get(pkg) : 0);
            if (gap < need) {
                main.removeCallbacks(this);
                main.postDelayed(this, need - gap);
                return;
            }
            Screen s = capture(null, false);
            if (s == null || s.own) return;
            if (s.blocked) {
                setRing("private");
                return;
            }
            if (CoachPolicy.messenger(s.pkg, s.label)) return; // 1.23 카톡 읽기를 켜도 자동 보기는 안 함 (대화마다 서버로 가지 않게 — 누를 때만)
            if (s.nodes.length() == 0 || s.sig.equals(lastSig)) return;
            analyze(s, false);
        }
    };

    // ---------- 화면 읽기 ----------

    /** 읽은 화면: 앱·이름·제목·보낼 노드, 그리고 동작에 쓸 실제 노드 (보낸 순서 그대로). */
    static final class Screen {
        int skipped; // 1.52 카톡: 통째로 건너뛴 '안 보임' 칸 수
        String pkg = "", label = "", title = "", sig = "";
        boolean blocked, own;
        JSONArray nodes = new JSONArray();
        final List<AccessibilityNodeInfo> refs = new ArrayList<>();
        final Map<String, Integer> index = new HashMap<>();
    }

    private boolean okRoot(AccessibilityNodeInfo r) {
        if (r == null || r.getPackageName() == null) return false;
        String p = r.getPackageName().toString();
        return !p.equals("com.android.systemui");
    }

    /** 앞에 있는 앱 창의 맨 위 노드 (우리 얼굴·시스템 막대는 빼고). */
    private AccessibilityNodeInfo appRoot() {
        AccessibilityNodeInfo r = null;
        try {
            r = getRootInActiveWindow();
        } catch (RuntimeException ignored) {
            // 창이 바뀌는 중
        }
        if (okRoot(r) && !getPackageName().contentEquals(r.getPackageName()) && !CoachPolicy.floatTool(str(r.getPackageName()))) return r;
        try {
            List<AccessibilityWindowInfo> ws = getWindows();
            for (int pass = 0; pass < 2; pass++) {
                for (AccessibilityWindowInfo w : ws) {
                    if (w.getType() != AccessibilityWindowInfo.TYPE_APPLICATION) continue;
                    if (pass == 0 && !(w.isActive() || w.isFocused())) continue;
                    AccessibilityNodeInfo x = w.getRoot();
                    if (okRoot(x) && !getPackageName().contentEquals(x.getPackageName()) && !CoachPolicy.floatTool(str(x.getPackageName()))) return x;
                }
            }
        } catch (RuntimeException ignored) {
            // 창 목록을 못 읽음
        }
        return okRoot(r) ? r : null; // 우리 앱(자비스 코치 화면)이 앞일 때
    }

    String label(String pkg) {
        if (pkg == null || pkg.isEmpty()) return "";
        try {
            PackageManager pm = getPackageManager();
            return String.valueOf(pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)));
        } catch (Exception e) {
            return "";
        }
    }

    /**
     * 지금 화면을 읽는다. kind: 시키기의 명령 종류(카톡 보내기면 카톡을 연다), forControl: 시키기인지(평소 보기와 막는 앱이 다르다).
     * 막는 앱이면 노드는 하나도 읽지 않는다 (blocked=true).
     */
    Screen capture(String kind, boolean forControl) {
        return capture(kind, forControl, null);
    }

    /** cmd 가 있으면 1.9 규칙(찰스님이 말로 이름을 부른 대화 앱은 시킬 수 있음)으로 막을지 정한다. */
    Screen capture(String kind, boolean forControl, CoachPolicy.Command cmd) {
        AccessibilityNodeInfo root = appRoot();
        if (root == null) return null;
        Screen s = new Screen();
        s.pkg = String.valueOf(root.getPackageName());
        s.label = label(s.pkg);
        if (s.pkg.equals(getPackageName())) {
            s.own = true;
            return s;
        }
        s.blocked = !forControl ? CoachPolicy.blockedForWatch(s.pkg, s.label)
                : cmd != null ? CoachPolicy.blockedForControl(s.pkg, s.label, cmd) : CoachPolicy.blockedForControl(s.pkg, s.label, kind);
        if (s.blocked) return s;
        try {
            AccessibilityWindowInfo w = root.getWindow();
            CharSequence t = w == null ? null : w.getTitle();
            s.title = t == null ? "" : CoachPolicy.clean(t.toString(), false);
        } catch (RuntimeException ignored) {
            s.title = "";
        }
        // 넓이 우선으로 최대 600개를 훑고, 누르거나 쓸 수 있는 노드 먼저, 남는 자리에 글자 노드 (모두 60개까지 — 1.71 PC 가 받으면 시킨 일에서 90개, 화면 순서대로)
        List<AccessibilityNodeInfo> all = new ArrayList<>();
        List<Boolean> interactive = new ArrayList<>();
        final CoachBook.Req bk = cmd == null ? null : cmd.book;
        final int most = bk == null ? 600 : 1500;
        final int how = inner(root);
        hiddenBoxes = 0;
        gather(root, all, interactive, most, how);
        if (how == 0 && hiddenBoxes > 0 && !all.isEmpty() && innerSoon(texts(all))) { // 1.47 PC 에 보내는 화면도 (지도 앱의 가게 화면이 단추 열 개로만 보였다)
            List<AccessibilityNodeInfo> a2 = new ArrayList<>();
            List<Boolean> i2 = new ArrayList<>();
            gather(root, a2, i2, most, 3);
            if (CoachStep.fuller(texts(all), texts(a2))) {
                innerOn(root, 3, texts(all), texts(a2));
                all = a2;
                interactive = i2;
            }
        }
        if (all.isEmpty()) gather(root, all, interactive, most, readAll ? 2 : 1); // 1.37 비어 읽힘 → cells 와 같은 차례로 다른 길
        if (all.isEmpty() && freshAgain(root)) gather(root, all, interactive, most, readAll ? 2 : 1);
        AccessibilityNodeInfo alt = altRoot;
        if (all.isEmpty() && alt != null && s.pkg.contentEquals(str(alt.getPackageName())) && alt.refresh()) gather(alt, all, interactive, most, readAll ? 2 : 1);
        int max = nodesMax(this, forControl, cmd, s);
        fill(s, all, interactive, bk, max);
        if (max > CoachPolicy.MAX_NODES && s.nodes.length() > CoachPolicy.MAX_NODES && !CoachPolicy.mayLong(s.pkg, s.label, s.title, s.nodes)) { // 브라우저로 연 메일 등은 그대로 60칸
            s.nodes = new JSONArray();
            s.refs.clear();
            s.index.clear();
            fill(s, all, interactive, bk, CoachPolicy.MAX_NODES);
        }
        s.sig = CoachPolicy.signature(s.pkg, s.nodes);
        return s;
    }

    /** 1.71 이 화면에서 보낼 칸 수: 시키신 일이고 대화·메일·전화·금융 앱이 아니며, PC 자비스가 더 받는다고 알렸을 때만 60보다 많이. */
    private int nodesMax(Context c, boolean forControl, CoachPolicy.Command cmd, Screen s) {
        int most = prefs(c).getInt("nodes_max", CoachPolicy.MAX_NODES);
        if (most <= CoachPolicy.MAX_NODES || !forControl || cmd == null || !cmd.explicit || chatJob || cmd.kind.startsWith("kakao")) return CoachPolicy.MAX_NODES;
        return CoachPolicy.sensitive(s.pkg, s.label) || CoachPolicy.talkApp(s.pkg, s.label) ? CoachPolicy.MAX_NODES : Math.min(most, CoachPolicy.TOP_NODES);
    }

    private void fill(Screen s, List<AccessibilityNodeInfo> all, List<Boolean> interactive, CoachBook.Req bk, int max) {
        boolean[] pick = new boolean[all.size()];
        int count = 0;
        if (bk != null) for (int i = 0; i < all.size() && count < max; i++) // 1.28 예약 화면: 가게·인원·날짜·시간 글이 지도·광고에 밀려 빠지지 않게
            if (CoachBook.useful(bk, str(all.get(i).getText())) || CoachBook.useful(bk, str(all.get(i).getContentDescription()))) { pick[i] = true; count++; }
        for (int i = 0; i < all.size() && count < max; i++) if (!pick[i] && interactive.get(i)) { pick[i] = true; count++; }
        for (int i = 0; i < all.size() && count < max; i++) if (!pick[i]) { pick[i] = true; count++; }
        Rect r = new Rect();
        for (int i = 0; i < all.size(); i++) {
            if (!pick[i]) continue;
            AccessibilityNodeInfo n = all.get(i);
            String id = CoachPolicy.shortId(n.getViewIdResourceName());
            if (id.isEmpty()) id = "n" + s.refs.size();
            String key = id;
            for (int k = 2; s.index.containsKey(key); k++) key = id + "#" + k;
            n.getBoundsInScreen(r);
            try {
                JSONObject o = CoachPolicy.node(key, str(n.getText()), str(n.getContentDescription()),
                        n.getClassName() == null ? "" : n.getClassName().toString(), n.isClickable(), n.isEditable(),
                        n.isPassword(), r.left, r.top, r.right, r.bottom);
                if (n.isCheckable()) o.put("checked", n.isChecked()); // 1.64 켜고 끄는 칸에만 (찰스님 허락, 연락 창구 7a36)
                s.nodes.put(o);
            } catch (Exception ignored) {
                continue;
            }
            s.index.put(key, s.refs.size());
            s.refs.add(n);
        }
    }

    private static int texts(List<AccessibilityNodeInfo> l) {
        int n = 0;
        for (AccessibilityNodeInfo x : l) if (str(x.getText()).length() + str(x.getContentDescription()).length() > 0) n++;
        return n;
    }

    /** 넓이 우선으로 글이 있거나 누를 수 있는 칸을 모은다. how 는 read 와 같다. */
    private void gather(AccessibilityNodeInfo root, List<AccessibilityNodeInfo> all, List<Boolean> interactive, int most, int how) {
        ArrayDeque<AccessibilityNodeInfo> q = new ArrayDeque<>();
        q.add(root);
        ArrayDeque<int[]> clip = new ArrayDeque<>(); // 1.45 q 와 나란히: 옆으로 미는 줄의 왼쪽·오른쪽 끝
        clip.add(new int[]{Integer.MIN_VALUE, Integer.MAX_VALUE});
        int seen = 0;
        Rect r = new Rect();
        while (!q.isEmpty() && seen < most) {
            AccessibilityNodeInfo n = q.poll();
            int[] in = clip.poll();
            seen++;
            if (n == null) continue;
            boolean ok = n.isVisibleToUser();
            if (!ok && how == 0) {
                if (n.getChildCount() > 0) hiddenBoxes++;
                continue;
            }
            if (!ok && how == 3 && web(n)) continue;
            if (!ok && how == 2) {
                n.getBoundsInScreen(r);
                ok = r.width() >= 8 && r.height() >= 8 && r.left >= 0 && r.top >= 0;
            }
            boolean act = n.isClickable() || n.isEditable() || n.isCheckable(); // 1.64 이름 없는 스위치도 (같은 줄의 이름은 PC 가 자리로 붙인다)
            boolean hasText = (n.getText() != null && n.getText().length() > 0)
                    || (n.getContentDescription() != null && n.getContentDescription().length() > 0);
            if (ok && (act || hasText) && in[1] != Integer.MAX_VALUE) { // 줄 밖으로 넘쳐 안 보이는 칸은 PC 에도 보내지 않는다
                n.getBoundsInScreen(r);
                ok = r.isEmpty() || r.centerX() >= in[0] && r.centerX() <= in[1];
            }
            if (n.isScrollable()) {
                n.getBoundsInScreen(r);
                if (r.width() >= 48) in = new int[]{Math.max(in[0], r.left), Math.min(in[1], r.right)};
            }
            if (ok && (act || hasText)) {
                all.add(n);
                interactive.add(act);
            }
            for (int i = 0; i < n.getChildCount(); i++) {
                AccessibilityNodeInfo c = n.getChild(i);
                if (c == null) continue;
                q.add(c);
                clip.add(in);
            }
        }
    }

    private static String str(CharSequence c) {
        return c == null ? "" : c.toString();
    }

    // ---------- 1.38 화면 사진 ----------

    private volatile CoachEye.Pic eye; // 이번 계획에 같이 보낸 사진 (누르기 직전에 다시 찍었으면 그것)
    private volatile int[] eyeAt;      // 방금 사진으로 찾아 누른 자리
    private int eyeShots;
    private String eyeSaid = "";
    private static final String EYE_NODE = "칸으로";

    /** 지금 화면을 찍지 않는 까닭 (찍어도 되면 빈 글). */
    private String eyeNo(Screen s) {
        if (!eyes(this)) return "설정에서 끔";
        if (android.os.Build.VERSION.SDK_INT < 30) return "안드로이드 11부터 됨";
        if (s == null || s.blocked || s.own) return "보호하는 화면";
        String no = CoachEye.no(s.pkg, s.label, s.pkg.equals(homePkg()), s.nodes);
        return !no.isEmpty() ? no : CoachStep.personal(cells(appRoot(), new ArrayList<>())) ? "이름·번호가 있는 화면" : "";
    }

    /** 글자 목록만으로는 모자란 화면인지. */
    private boolean few(Screen s) {
        AccessibilityNodeInfo root = appRoot();
        Rect r = new Rect();
        if (root != null) root.getBoundsInScreen(r);
        int H = screenSize()[1];
        return CoachEye.few(s.nodes, r.isEmpty() ? 0 : r.top, r.isEmpty() ? H : r.bottom, H);
    }

    /** 1.39 글은 안 읽혀도 화면에 그림이 떠서 멈춰 있는지 (불러오는 중인 흰 화면·도는 동그라미가 아닌지). 사진 두 장을 폰 안에서만 견주고 버린다. */
    private boolean painted(Screen s) {
        if (!eyeNo(s).isEmpty()) return false;
        CoachEye.Pic a = shot(s.pkg);
        if (!a.ok() || CoachEye.drawn(a, s.nodes) < CoachEye.DRAWN || !sleep(400)) return false;
        CoachEye.Pic b = shot(s.pkg);
        return b.ok() && CoachEye.share(a, b) < 0.1;
    }

    /** 까닭(why)이 있으면 찍는다. 안 찍거나 못 찍으면 null (글자만 보낸다). */
    private CoachEye.Pic look(CoachPolicy.Command cmd, Screen s, String why) {
        if (why.isEmpty()) return null;
        String no = eyeShots >= CoachEye.MAX_SHOTS ? "이 일에서 충분히 찍음" : eyeNo(s);
        if (no.isEmpty() && CoachPolicy.messenger(s.pkg, s.label)) no = "대화 화면은 글로만 봄"; // 1.41 PC 도 대화 사진은 바로 버린다
        if (!no.isEmpty()) {
            if (!eyeSaid.equals(s.pkg + no) && !no.equals("홈 화면")) log("사진", "안 찍음 — " + no + " (" + why + ")"); // 같은 까닭은 한 번만
            eyeSaid = s.pkg + no;
            return null;
        }
        CoachEye.Pic p = shot(s.pkg);
        if (!p.ok()) {
            log("사진", p.why + " → 글자만 보냄");
            return null;
        }
        if (why.startsWith(CoachEye.FEW_WHY) && CoachEye.drawn(p, s.nodes) < CoachEye.DRAWN) return null; // 글만 적은 화면 — 사진이 더 알려 줄 것이 없다
        eyeShots++;
        log("사진", "같이 보냄 — " + why + " · " + p.size());
        ui(() -> showRunning("📷 화면 사진도 같이 보고 있어요…"));
        return p;
    }

    private void putEye(JSONObject body, CoachEye.Pic p, String why) {
        log("사진", p.ok() ? "같이 보냄 — " + why + " · " + p.size() : p.why + " → 글자만 보냄");
        try {
            body.put("screenshot_b64", p.b64).put("screen_w", p.W).put("screen_h", p.H);
        } catch (Exception ignored) {
            // 넣을 수 없는 값 없음
        }
    }

    /** 앞에 있는 앱(pkg)의 창을 찍는다. 화면 스레드에서 부르지 않는다. 그 사이 다른 앱으로 넘어갔으면 찍지 않는다. */
    private CoachEye.Pic shot(String pkg) {
        return shot(pkg, null);
    }

    /** part 가 있으면 그 부분의 점만 (폰 안에서 보고 버린다). */
    private CoachEye.Pic shot(String pkg, Rect part) {
        CoachEye.Pic bad = new CoachEye.Pic();
        CoachCam.Shot q = new CoachCam.Shot();
        try {
            AccessibilityNodeInfo root = appRoot();
            if (root == null || !pkg.contentEquals(str(root.getPackageName()))) {
                bad.why = "다른 화면으로 넘어감";
                return bad;
            }
            int[] z = screenSize();
            q.W = z[0];
            q.H = z[1];
            root.getBoundsInScreen(q.root);
            AccessibilityWindowInfo w = root.getWindow();
            if (w == null) for (AccessibilityWindowInfo x : getWindows()) if (x.getId() == root.getWindowId()) w = x;
            if (w == null) {
                bad.why = "창을 못 찾음";
                return bad;
            }
            q.window = w.getId();
            w.getBoundsInScreen(q.frame);
            q.cover = new ArrayList<>();
            for (AccessibilityWindowInfo x : getWindows()) { // 위에 덮인 자판·알림·다른 앱은 까맣게 (우리 얼굴은 창만 찍거나 감춰서 안 찍힌다)
                if (x.getId() == w.getId() || x.getLayer() <= w.getLayer() || x.getType() == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY) continue;
                Rect r = new Rect();
                x.getBoundsInScreen(r);
                if (!r.intersect(q.frame)) continue;
                if ((long) r.width() * r.height() > (long) q.frame.width() * q.frame.height() * 6 / 10) {
                    if (android.os.Build.VERSION.SDK_INT >= 34) continue; // 창만 찍으니 안 찍힌다
                    bad.why = "다른 창이 덮고 있음";
                    return bad;
                }
                q.cover.add(r);
            }
        } catch (RuntimeException e) {
            bad.why = "창을 못 읽음";
            return bad;
        }
        q.part = part;
        q.hide = () -> veil(true);
        q.show = () -> veil(false);
        return CoachCam.take(this, q);
    }

    /**
     * 1.42 예약 신청서의 네모 칸들을 화면 그림에서 본다 (글로는 이름도, 켜졌는지도 안 읽힌다). 신청서에는 이름·번호가 있으므로 이 그림은 폰 안에서만 보고 바로 버린다 — PC·AI 로 보내지 않는다.
     * 못 보면 null (설정에서 끔 · 안드로이드 11 아래 · 캡처가 막힘).
     */
    private List<CoachBox.Seen> eyeBoxes(Rect part) {
        CoachEye.Pic p = eyePart(part);
        if (p == null) return null;
        int min = (int) (dp(14) * p.k), max = (int) (dp(34) * p.k);
        List<CoachBox.Seen> l = CoachBox.find(p.px, p.pw, p.ph, min, max);
        p.px = null;
        for (CoachBox.Seen z : l) onScreen(z, p);
        return l;
    }

    /** 1.42 그 자리의 네모 칸 하나가 지금 켜져 있는지. */
    private CoachBox.Seen eyeBox(CoachStep.Cell x) {
        int g = dp(5);
        CoachEye.Pic p = eyePart(new Rect(x.l - g, x.t - g, x.r + g, x.b + g));
        if (p == null) return null;
        CoachBox.Seen z = CoachBox.at(p.px, p.pw, p.ph, (int) ((x.l - p.pl) * p.k), (int) ((x.t - p.pt) * p.k), (int) ((x.r - p.pl) * p.k), (int) ((x.b - p.pt) * p.k), (int) (dp(14) * p.k), (int) (dp(34) * p.k));
        p.px = null;
        onScreen(z, p);
        return z;
    }

    /** 1.43 인원 줄에서 색칠된 칸이 몇 명인지 (폰 안에서만 보고 버린다). 모르면 0. */
    private int eyePeople() {
        List<CoachStep.Cell> c = cells(appRoot(), new ArrayList<>());
        List<Integer> pc = CoachStep.peopleChips(c);
        if (pc.size() < 2) return 0;
        Rect a = new Rect(Integer.MAX_VALUE, Integer.MAX_VALUE, 0, 0);
        for (int i : pc) a.set(Math.min(a.left, c.get(i).l), Math.min(a.top, c.get(i).t), Math.max(a.right, c.get(i).r), Math.max(a.bottom, c.get(i).b));
        if (a.height() > dp(120)) return 0;
        CoachEye.Pic p = eyePart(new Rect(a));
        if (p == null) return 0;
        List<int[]> l = new ArrayList<>();
        for (int i : pc) {
            CoachStep.Cell x = c.get(i);
            l.add(new int[]{(int) ((x.l - p.pl) * p.k), (int) ((x.t - p.pt) * p.k), (int) ((x.r - p.pl) * p.k), (int) ((x.b - p.pt) * p.k)});
        }
        int at = CoachBox.filled(p.px, p.pw, p.ph, l);
        p.px = null;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\d{1,2}").matcher(at < 0 ? "" : c.get(pc.get(at)).s());
        return m.find() ? Integer.parseInt(m.group()) : 0;
    }

    private static void onScreen(CoachBox.Seen z, CoachEye.Pic p) {
        z.l = p.pl + (int) Math.round(z.l / p.k);
        z.t = p.pt + (int) Math.round(z.t / p.k);
        z.r = p.pl + (int) Math.round(z.r / p.k);
        z.b = p.pt + (int) Math.round(z.b / p.k);
    }

    private CoachEye.Pic eyePart(Rect part) {
        String[] app = bookApp;
        if (app == null || eyeDark || !eyes(this) || android.os.Build.VERSION.SDK_INT < 30) return null;
        int[] z = screenSize();
        if (!part.intersect(new Rect(0, 0, z[0], z[1]))) return null;
        CoachEye.Pic p = shot(app[0], part);
        if (p.px != null) return p;
        eyeDark = p.why.contains("막힌"); // 캡처가 막힌 앱이면 더 찍어 보지 않는다
        log("사진", "신청서의 칸을 그림으로 보지 못함 — " + p.why);
        return null;
    }

    private boolean eyeDark;

    /** 1.42 신청서 한 화면의 칸들에 그림에서 본 네모 칸을 보탠다. */
    private void eyeForm(List<CoachStep.Cell> c, List<AccessibilityNodeInfo> refs, int[] z, CoachStep.Mem m) {
        m.eyes++;
        int l = z[0], r = 0, t = z[1], b = 0;
        for (CoachStep.Cell x : c) if (CoachStep.formLine(x)) l = Math.min(l, x.l);
        if (l >= z[0]) return;
        for (CoachStep.Cell x : c) if (Math.abs(x.l - l) < dp(60)) {
            r = Math.max(r, x.l);
            t = Math.min(t, x.t);
            b = Math.max(b, x.b);
        }
        List<CoachBox.Seen> seen = eyeBoxes(new Rect(l - dp(44), t - dp(4), r + dp(24), b + dp(8)));
        if (seen == null) return;
        int n = CoachStep.merge(c, refs, seen, z[0]), on = 0;
        for (CoachStep.Cell x : c) on += x.eye && x.on ? 1 : 0;
        log("사진", "신청서의 네모 칸을 눈으로 봄 (폰 안에서만) — " + n + "개, 켜진 것 " + on);
    }

    private float faceAlpha = 1f;

    /** 화면 전체를 찍는 동안(안드로이드 11~13)만 얼굴·말풍선·알림 카드를 감춘다. */
    private void veil(boolean on) {
        CountDownLatch d = new CountDownLatch(1);
        main.post(() -> {
            if (face != null) {
                if (on) faceAlpha = face.getAlpha(); // 쉬는 동안 흐리게 해 둔 것 그대로 되돌린다
                face.setAlpha(on ? 0f : faceAlpha);
            }
            for (View v : new View[]{balloon, noteBar, whisper}) if (v != null) v.setAlpha(on ? 0f : 1f);
            d.countDown();
        });
        if (!on) return;
        try {
            d.await(1, TimeUnit.SECONDS);
            Thread.sleep(90); // 감춘 화면이 그려질 때까지
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * PC 가 사진에서 찾은 자리 누르기. null = 눌렀음, EYE_NODE = 글이 똑같은 칸이 하나 있어 그 칸으로(pressTarget), 그 밖은 까닭.
     * 자리는 틀리면 엉뚱한 단추가 눌리므로: 사진을 보낸 답일 때만 · 화면이 그때 그대로일 때만 · 결제 단추는 누르지 않고 · 위험하거나 이름을 모르면 확인 카드로.
     */
    private String eyeClick(CoachPolicy.Action a, Screen s, CoachPolicy.Command cmd, boolean longPress) {
        clickPlain = false;
        deafNode = null;
        String name = a.targetText.isEmpty() ? "사진에서 찾은 자리" : CoachPolicy.cut(a.targetText, 40), none = "누를 버튼('" + name + "')을 찾지 못했어요.";
        CoachEye.Pic sent = eye;
        int[] p = sent == null || s == null ? null : CoachEye.spot(a, sent.W, sent.H);
        eyeAct = null;
        int level = 0; // 1.39 승인받은 예약 누르기의 단계
        CoachMemo.Act known = null;
        if (p == null) {
            log("사진", sent == null ? "사진을 보내지 않았는데 자리만 옴 → 누르지 않음" : "자리 값이 맞지 않음 (" + a.x + "," + a.y + " / " + a.rx + "," + a.ry + ") → 누르지 않음");
            return none;
        }
        List<AccessibilityNodeInfo> refs = new ArrayList<>();
        List<CoachStep.Cell> c = cells(appRoot(), refs);
        int at = -1, many = 0;
        for (int i = 0; i < c.size(); i++) if (!a.targetText.isEmpty() && c.get(i).s().equals(a.targetText.trim()) && !CoachStep.covered(c, i)) {
            at = i;
            many++;
        }
        if (many == 1 && !longPress && Math.abs(c.get(at).cx() - p[0]) < sent.W * 0.12 && Math.abs(c.get(at).cy() - p[1]) < sent.H * 0.06) {
            pressTarget = refs.get(at);
            return EYE_NODE;
        }
        for (int round = 0; ; round++) {
            AccessibilityNodeInfo root = appRoot();
            String pkg = root == null ? "" : str(root.getPackageName());
            if (!pkg.equals(s.pkg) || !eyeNo(s).isEmpty()) return none;
            CoachEye.Pic now = shot(pkg);
            if (!now.ok() && sleep(400)) now = shot(pkg);
            if (!now.ok()) { // 그대로인지 볼 수 없으면 누르지 않는다
                log("사진", now.why + " → 그대로인지 몰라 누르지 않음");
                return none;
            } else {
                if (!CoachEye.still(sent, now, p[0], p[1])) {
                    if (!sleep(400)) return "■ 멈췄어요.";
                    CoachEye.Pic again = shot(pkg);
                    boolean moving = again.ok() && !CoachEye.still(now, again, p[0], p[1]) && CoachEye.share(sent, again) < 0.35; // 영상·움직이는 지도: 그 자리는 늘 다르게 찍힌다
                    if (!moving) {
                        log("사진", "답을 기다리는 사이 그 자리가 바뀜 → 누르지 않고 다시 봄");
                        return none;
                    }
                    now = again;
                }
                eye = now;
            }
            if (round > 0) break;
            AccessibilityNodeInfo n = nodeAt(p[0], p[1]);
            Rect r = new Rect();
            if (n != null) n.getBoundsInScreen(r);
            String own = n == null || (long) r.width() * r.height() > (long) sent.W * sent.H / 4 ? "" : (str(n.getText()) + " " + str(n.getContentDescription())).trim(); // 화면을 덮는 큰 칸의 글은 그 자리의 글이 아니다
            if (cmd.book != null && (CoachBook.pay(a.targetText) || CoachBook.pay(own))) return CoachBook.PAY_END + " — 여기까지 해 뒀어요. 내용을 보고 직접 결제해 주세요 (코치는 결제하지 않아요).";
            if (CoachBook.pay(a.targetText) || CoachBook.pay(own)) return "🔒 결제 단추는 사진만 보고 누르지 않아요 — 내용을 보고 직접 눌러 주세요.";
            String scr = CoachBook.screenText(s.nodes), label = own.isEmpty() ? name : CoachPolicy.cut(own, 40);
            if (cmd.book != null && (CoachEye.finalSpot(cmd.book, a.targetText, own, scr, few(s)) || cmd.book.mem.ghost && cmd.book.mem.gTime && a.targetText.matches(".*(예약|신청|확정|완료|확인|동의).*"))) { // 1.39 예약의 마지막 누르기는 사진으로 찾았어도 예약 확인 카드로
                confirmLook = cmd.book.cancel ? new String[]{"🍽 예약 취소 확인", "예약 취소하기"} : new String[]{"🍽 예약 확인", "예약 승인"};
                boolean yes;
                try {
                    yes = confirm(CoachBook.confirmText(cmd.book, label, scr) + "\n📷 글이 안 읽혀 화면 사진으로 찾은 단추예요 — 뒤 화면을 꼭 봐 주세요.", false);
                } finally {
                    confirmLook = null;
                }
                if (!yes) return CoachBook.NO_END;
                level = CoachBook.pressLevel(label, scr);
                cmd.book.before = scr;
                sent = eye;
                continue;
            }
            String q = CoachEye.ask(a, own, scr, CoachPolicy.messenger(s.pkg, s.label));
            if (q.isEmpty()) {
                known = iconAt(n, sent);
                break;
            }
            if (!confirm(q, false)) return cmd.book != null ? CoachBook.NO_END : "취소했어요 — 누르지 않았어요.";
            sent = eye; // 카드를 보시는 동안 화면이 바뀌었는지 한 번 더
        }
        boolean ok = longPress ? longTap(p[0], p[1]) : tap(p[0], p[1]);
        log("사진", "사진에서 찾은 '" + name + "' " + (longPress ? "길게 " : "") + "누름 (" + p[0] + "," + p[1] + ")" + (ok ? "" : " → 손짓이 취소됨"));
        if (!ok) return "버튼을 누르지 못했어요.";
        if (level > 0) {
            cmd.book.pressed = Math.max(cmd.book.pressed, level);
            log("동작", "찰스님 승인 → 누름 (" + cmd.book.pressed + ")");
        }
        eyeAct = longPress || cmd.book != null ? null : known;
        eyeAt = p;
        return sleep(450) ? null : "■ 멈췄어요.";
    }

    private CoachMemo.Act eyeAct; // 1.39 사진으로 찾아 누른 자리가 이름표(id)만 있는 그림 단추였으면 그것

    /** 1.39 사진으로 찾은 자리에 이름표가 하나뿐인 그림 단추가 있으면 기억할 수 있다 — 다음에는 사진도 PC 도 없이 바로 누른다. 확인이 필요한 단추는 기억하지 않는다. */
    private CoachMemo.Act iconAt(AccessibilityNodeInfo n, CoachEye.Pic sent) {
        for (int i = 0; n != null && !n.isClickable() && i < 4; i++) n = n.getParent();
        if (n == null || !n.isClickable() || n.isEditable() || CoachPolicy.shortId(n.getViewIdResourceName()).isEmpty()) return null;
        Rect r = new Rect();
        n.getBoundsInScreen(r);
        if (r.width() > sent.W * 0.35 || r.height() > sent.H * 0.15) return null;
        CoachMemo.Act t = actOf(n, false);
        AccessibilityNodeInfo f = findAct(t); // 화면에 하나뿐인 이름표인지
        Rect q = new Rect();
        if (f != null) f.getBoundsInScreen(q);
        return f != null && q.left == r.left && q.top == r.top ? t : null;
    }

    // ---------- 자동·수동 코칭 ----------

    private void analyze(Screen s, boolean manual) {
        analyze(s, manual, null);
    }

    /** aim = 1.64 ✨ 를 누르실 때 손으로 가리키고 계신 자리 (없으면 null). */
    private void analyze(Screen s, boolean manual, CoachPoint.Aim aim) {
        analyzing = true;
        lastAnalyzeAt = System.currentTimeMillis();
        lastSig = s.sig;
        if (CoachPolicy.messenger(s.pkg, s.label)) chatAt = lastAnalyzeAt;
        analyzePkg = s.pkg;
        analyzeTexts = new ArrayList<>();
        List<String[]> raw = new ArrayList<>(); // 1.51 외국어 글은 400자까지 (비밀번호·쓰는 칸은 읽지도 않는다)
        for (AccessibilityNodeInfo n : s.refs) raw.add(n.isPassword() || n.isEditable() ? null : new String[]{str(n.getText()), str(n.getContentDescription())});
        final JSONArray nodes = CoachPolicy.longer(s.nodes, raw);
        for (int i = 0; i < nodes.length(); i++) {
            JSONObject n = nodes.optJSONObject(i);
            if (n != null) for (String k : new String[]{"text", "desc"}) if (!n.optString(k, "").isEmpty()) analyzeTexts.add(n.optString(k));
        }
        setRing("think");
        final JSONObject body = new JSONObject();
        try {
            body.put("package", s.pkg).put("app_name", s.label).put("screen_title", s.title).put("nodes", nodes)
                    .put("manual", manual).put("question", CoachIdea.brief(manual, toldTips)).put("cooldown_sec", 60);
            if (aim != null) {
                body.put("pointed", aim.json());
                pointer.ring(aim);
            }
            if (CoachPolicy.chatRead && CoachPolicy.isKakao(s.pkg)) body.put("user_allowed", "kakao_read"); // 1.23 폰에서 찰스님이 허용
        } catch (Exception ignored) {
            // 넣을 수 없는 값 없음
        }
        final long t0 = System.currentTimeMillis();
        if (!manual) {
            final int no = lookNo;
            net.execute(() -> {
                CoachApi.Res res = CoachApi.post(this, "/api/mobile_coach/analyze", body, 25_000);
                main.post(() -> {
                    if (no != lookNo) return; // 1.43 그 사이 ✨ 를 누르심 → 그 답이 먼저
                    lookMs = System.currentTimeMillis() - t0;
                    onAnalyzed(res, false);
                });
            });
            return;
        }
        final String eyeNo = eyeNo(s); // 1.38 사진은 누르셨을 때만
        final boolean pic = eyeNo.isEmpty() && !CoachPolicy.messenger(s.pkg, s.label), words = !pic || !few(s);
        if (!pic) log("사진", "안 찍음 — " + (eyeNo.isEmpty() ? "대화 화면은 글로만 봄" : eyeNo));
        final int no = ++lookNo;
        lookLeft = (pic ? 1 : 0) + (words ? 1 : 0);
        lookTip = null;
        lookRes = null;
        JSONObject b2 = body;
        if (pic && words) try {
            b2 = new JSONObject(body.toString());
        } catch (Exception ignored) {
            // 방금 만든 글이라 늘 읽힌다
        }
        final JSONObject seen = b2;
        if (words) net.execute(() -> { // 1.43 글만 보고 하는 답(2~4초)을 먼저 보여 드리고, 사진까지 본 답(6초쯤)은 덧붙인다
            CoachApi.Res res = CoachApi.post(this, "/api/mobile_coach/analyze", body, 25_000);
            main.post(() -> onLook(res, no, false, System.currentTimeMillis() - t0));
        });
        if (pic) net.execute(() -> {
            CoachEye.Pic p = shot(s.pkg);
            if (!p.ok() && words) { // 못 찍었으면 같은 글을 두 번 묻지 않는다
                log("사진", p.why + " → 글자만 봄");
                main.post(() -> onLook(null, no, true, 0));
                return;
            }
            putEye(seen, p, "지금 봐줘");
            CoachApi.Res res = CoachApi.post(this, "/api/mobile_coach/analyze", seen, 35_000);
            main.post(() -> onLook(res, no, true, System.currentTimeMillis() - t0));
        });
    }

    // 1.43 ✨ 지금 봐줘 한 번: 번호 · 아직 안 온 답 · 먼저 보여 드린 PC 답 · 보여 줄 것이 없던 답 · 걸린 시간
    private int lookNo, lookLeft;
    private CoachPolicy.Tip lookTip;
    private CoachApi.Res lookRes;
    private long lookMs;

    /** ✨ 지금 봐줘의 답 하나 (글만 본 것 · 사진까지 본 것). 쓸 만한 답이 먼저 오면 바로 보여 드리고, 나중 답은 새로운 말일 때만 덧붙인다. */
    private void onLook(CoachApi.Res res, int no, boolean pic, long ms) {
        if (no != lookNo || face == null) return; // 그 사이 다시 누르심
        lookLeft--;
        CoachPolicy.Tip t = res == null || !res.ok() ? new CoachPolicy.Tip() : CoachPolicy.tip(res.body);
        boolean tip = "tip".equals(t.state);
        String dull = tip ? CoachIdea.dull(t, analyzeTexts, new ArrayList<>()) : "";
        if (res != null) log("PC", "지금 봐줘 " + ms / 100 / 10.0 + "초·" + (pic ? "사진" : "글") + ": " + (!res.ok() ? res.code + " " + res.why : !tip ? "할 말 없음" : dull.isEmpty() ? "됨" : "넘김 — " + dull));
        if (lookTip != null) { // 앞의 답을 읽고 계신 중
            if (!tip || !dull.isEmpty() || !t.translated.isEmpty() && !lookTip.translated.isEmpty() || CoachIdea.alike(lookTip.title + " " + lookTip.tip, t.title + " " + t.tip) >= 0.5) return;
            if (balloon == null || balloon.getParent() == null || !tipUp || tipShown != lookTip && ideaUp == null) return;
            bText.setText(bText.getText() + "\n\n📷 " + t.tip);
            told(t);
            return;
        }
        boolean good = tip && dull.isEmpty(), stop = res != null && (res.code == 401 || res.shut || "private".equals(t.state) || "disabled".equals(t.state));
        if (!good && !stop) {
            if (res != null && (lookRes == null || res.ok())) lookRes = res;
            if (lookLeft > 0) return; // 남은 답을 기다린다
            res = lookRes;
        }
        if (stop) lookNo++;
        if (res == null) return;
        if (good) lookTip = t;
        onAnalyzed(res, true);
        if (good && tipShown != null) lookTip = tipShown;
    }

    private void onAnalyzed(CoachApi.Res res, boolean manual) {
        analyzing = false;
        if (face == null) return;
        if (res.code == 401) { // 403 은 로그인 문제가 아니다 (출처 검사 등) — 아래 '연결 안 됨'으로
            authFailAt = System.currentTimeMillis();
            setRing("error");
            if (manual || !loginWarned) {
                loginWarned = true;
                showMessage("🔑 로그인이 필요해요", "'자비스 코치' 앱을 열어 [🔑 자비스 로그인]으로 한 번 로그인해 주세요. 그 뒤로 코치가 다시 봐 드려요.", false);
            }
            return;
        }
        authFailAt = 0;
        if (res.shut) { // 1.39
            refreshRing();
            log("대화", "대화 내용이라 보내지 않음");
            if (manual) showMessage("🔒 대화 내용은 보내지 않았어요", res.why, false);
            return;
        }
        if (!res.ok()) {
            refreshRing();
            if (manual) showMessage("연결 안 됨", "코치 서버에 닿지 못했어요 (" + res.why + "). 잠시 뒤 다시 눌러 주세요.", false);
            return;
        }
        CoachPolicy.Tip t = CoachPolicy.tip(res.body);
        switch (t.state) {
            case "tip": {
                String dull = CoachIdea.dull(t, analyzeTexts, manual ? new ArrayList<>() : toldTips);
                if (!manual) {
                    dry.put(analyzePkg, dull.isEmpty() ? 0 : (dry.containsKey(analyzePkg) ? dry.get(analyzePkg) : 0) + 1);
                    log("제안", (dull.isEmpty() ? "PC 팁" : "PC 팁 넘김 — " + dull) + " (" + lookMs / 100 / 10.0 + "초)");
                }
                if (manual) {
                    onLooked(dull.isEmpty() ? t : null);
                    break;
                }
                if (!dull.isEmpty() || balloon != null && balloon.getParent() != null && (!tipUp || ideaUp != null)) { // 1.35 화면에 있는 것을 짚지 못한 말·전에 한 말은 하지 않는다
                    refreshRing();
                    break;
                }
                lastTip = t;
                setRing("tip");
                showTip(t, true);
                shown("tip:" + analyzePkg, "");
                told(t);
                break;
            }
            case "private":
                setRing("private");
                if (manual && CoachPolicy.isKakao(analyzePkg) && CoachPolicy.chatRead) {
                    showMessage("🔒 PC 자비스가 아직 카톡 화면 팁을 막고 있어요", "PC 자비스에 풀어 달라고 부탁해 뒀어요. 그동안 채팅방 안에서는 아래 단추로 지금 방을 요약하거나 답장 초안을 받을 수 있어요 "
                            + "(누르면 지금 방에 보이는 대화를 PC 자비스로 보내요, 답장은 확인 카드에서 승인해야 보내요).", false);
                    rowKakaoSum.setVisibility(View.VISIBLE);
                }
                else if (manual) showMessage("🔒 민감한 화면", "이 화면은 서버도 보호 화면으로 봤어요. 코칭하지 않아요.", false);
                break;
            case "disabled":
                setRing("rest");
                if (manual) showMessage("코치가 꺼져 있어요", "자비스 PC 쪽에서 모바일 코치가 꺼져 있어요.", false);
                break;
            default:
                refreshRing();
                if (manual) onLooked(null);
                else if ("no_tip".equals(t.state)) dry.put(analyzePkg, (dry.containsKey(analyzePkg) ? dry.get(analyzePkg) : 0) + 1);
        }
    }

    private void told(CoachPolicy.Tip t) {
        toldTips.add(t.title + " " + t.tip);
        while (toldTips.size() > 10) toldTips.remove(0);
    }

    /** ✨ 지금 봐줘의 답: 폰이 짚은 일이 먼저, PC 자비스의 말은 화면에 맞을 때만 덧붙인다. */
    private void onLooked(CoachPolicy.Tip t) {
        CoachIdea.Idea i = lookIdea;
        lookIdea = null;
        refreshRing();
        if (i != null) {
            showIdea(i, false);
            if (t != null) bText.setText(i.text + "\n\n💡 " + t.tip);
        } else if (t != null) {
            lastTip = t;
            setRing("tip");
            showTip(t, false);
        } else showMessage("💬 딱 짚어 드릴 게 없어요", "이 화면에서는 특별히 도와드릴 게 안 보여요. 하시려는 일을 🎙 시키기로 말씀하시면 바로 해 볼게요.", false);
        if (t != null) told(t);
    }

    private CoachIdea.Idea lookIdea;

    /** ✨ 지금 봐줘 */
    private void lookNow() {
        if (planRunning) return;
        Screen s = capture(null, false);
        if (s == null) {
            showMessage("화면을 못 읽었어요", "잠시 뒤 다시 눌러 주세요.", false);
            return;
        }
        if (s.own) {
            showMessage("다른 앱에서 눌러 주세요", "코칭을 받을 앱(쇼핑·지도·유튜브 등)을 연 뒤 ✨ 지금 봐줘를 눌러 주세요.", false);
            return;
        }
        if (s.blocked) {
            setRing("private");
            if (CoachPolicy.chat(s.pkg) && !CoachPolicy.sensitive(s.pkg, s.label)) { // 1.23 대화 앱은 찰스님이 허용할 수 있다
                showMessage("🔒 대화 앱 보기가 꺼져 있어요", "[💬 대화 앱 허용]을 누르면 ✨ 지금 봐줘·🎙 시키기가 카톡·텔레그램·문자에서도 돼요 (누를 때만 자비스 PC로 보내고, 자동으로는 안 봐요). "
                        + "중요해 보이는 카톡이 오면 미리보기도 띄워요 — 중요한지는 폰 안에서만 판단해요. 금융 앱은 그대로 안 봐요.", false);
                rowKakaoAllow.setVisibility(View.VISIBLE);
                return;
            }
            showMessage("🔒 이 앱은 보지 않아요", CoachPolicy.messenger(s.pkg, s.label) && !CoachPolicy.sensitive(s.pkg, s.label) ? "대화 앱은 카톡·텔레그램·문자만 봐요. 이 앱은 읽지도, 서버로 보내지도 않아요."
                    : "금융·결제·인증·비밀번호 앱은 읽지도, 서버로 보내지도 않아요.", false);
            return;
        }
        List<CoachIdea.Idea> l = findIdeas(s.pkg);
        if (l.isEmpty()) {
            CoachIdea.Idea a = CoachIdea.again(s.pkg, routes(this)); // 이 앱에서 전에 시키신 일
            if (a != null) l.add(a);
        }
        lookIdea = l.isEmpty() ? null : l.get(0);
        if (lookIdea == null) showMessage("🤔 보는 중…", "지금 화면을 보고 있어요.", false);
        else { // 1.35 폰이 짚은 것은 기다리지 않고 바로
            showIdea(lookIdea, false);
            bAction.setText("PC 자비스도 더 보고 있어요…");
            bAction.setVisibility(View.VISIBLE);
        }
        analyze(s, true, pointer == null ? null : pointer.aim(false));
    }

    // ---------- 시키기 (plan 루프 — plan 스레드에서) ----------

    private void runGoal(String text) {
        runGoal(text, false);
    }

    private String headText = ""; // 1.30 말이 중간에 끊긴 앞부분 ('갤러리 열어 가지고')
    private long headAt;
    private volatile CoachPoint.Aim goalAim, headAim; // 1.64 방금 말씀·끊긴 앞부분을 시작하신 순간 가리키신 자리

    private void runGoal(String heard, boolean fromTip) {
        final String text = !fromTip && !headText.isEmpty() && System.currentTimeMillis() - headAt < 45_000 && CoachBook.joins(headText, heard, java.time.LocalDate.now()) ? headText + " " + heard : heard;
        headText = "";
        final CoachPoint.Aim aim = fromTip ? null : goalAim != null ? goalAim : text.equals(heard) ? null : headAim;
        goalAim = headAim = null;
        if (planRunning) {
            ui(() -> showRunning("이미 하는 중이에요 — ■ 멈추기를 누른 뒤 다시 시켜 주세요."));
            return;
        }
        CoachLog.start(this, text);
        log("화면", "지금 앱: " + currentPkg() + " · 코치 " + myVersion());
        String how = heardNote;
        heardNote = "";
        if (!fromTip && !how.isEmpty()) log("듣기", how);
        if (!fromTip && !teaching && rollSaid(text)) return; // 1.68
        final boolean bare = !fromTip && !teaching && !waitingAnswer() && (task == null || !CoachTalk.asked(task)) && CoachBook.onlyWhen(text, java.time.LocalDate.now()); // 1.40 '내일 1시에 네 명' — 무엇을 할지가 없다
        if (bare || !fromTip && !teaching && text.equals(heard) && CoachPolicy.unfinished(text)) { // 1.30 말이 덜 끝났으면 실행하지 않고 이어서 듣는다
            headText = text;
            headAt = System.currentTimeMillis();
            headAim = aim;
            log("길", bare ? "날짜·시간·인원만 들음 → 무엇을 할지 이어서 듣기" : "말이 덜 끝남 → 이어서 듣기");
            ui(() -> showMessage("👂 이어서 말씀해 주세요", "“" + CoachPolicy.cut(text, 60) + " …”" + (bare ? "\n무엇을 할까요? (예: 식당 이름)" : ""), false));
            CoachTalk.Task keep = task; // 하던 일은 그대로 둔다
            afterTask(text, "이어서 말씀해 주세요.");
            task = keep;
            return;
        }
        if (!fromTip && bookTail != null && !bookTail.isEmpty() && System.currentTimeMillis() - bookTailAt < 180_000 && CoachPc.yes(text)) { // 1.44 '새 예약은 할까요?'에 '응'
            beginMore(text);
            startBook(bookTail);
            return;
        }
        if (handOn(this) && CoachPoint.said(text) != 0) { // '손동작 켜 줘'·'손동작 꺼 줘'
            handSaid(text, CoachPoint.said(text) > 0);
            return;
        }
        kakaoTried = false;
        if (!fromTip && selfOpened(text)) return;
        if (!fromTip && kakaoPick(text)) return; // 1.49 '김민수 팀장' (누구한테 보낼지 여쭌 뒤)
        if (!fromTip && !teaching && pcAsk == null && routeSaid(text)) return; // 1.48 '강남역 길안내해 줘'
        if (!fromTip && !teaching && pcAsk == null && taughtJob(text)) return; // 1.53 배운 일을 부르는 말이 예약 이야기보다 먼저
        if (!fromTip && !teaching && CoachPolicy.teachStart(text) == null && CoachPolicy.bulkSocial(text)) { // 1.53
            log("길", "팔로우·좋아요를 여러 번 대신 → 하지 않는 일이라고 알려 드림");
            ui(() -> showMessage("🙏 이건 대신하지 않아요", CoachPolicy.SOCIAL_NO + "\n그 화면까지 여는 것은 도와드릴게요 — 예: '인스타그램 열어 줘'. 누르는 건 직접 해 주세요.", false));
            return;
        }
        if (!fromTip && pcAsk == null && bookFollowUp(text)) return; // 1.25 폰 예약 이야기 이어서 (시간·인원·가게 바꾸기)
        if (!fromTip && pcFollowUp(text)) return; // 1.25 PC 자비스와 하던 얘기 (물음에 답·'응'·날짜 바꾸기)
        if (learnGoal(text)) { // 1.14 배우기 (보여 주기·말로 가르치기·막힌 뒤 설명)
            log("길", "배우기 말로 처리 (보여 주기·기억·목록)");
            return;
        }
        // 1.21 홈 화면 앱 폴더 정리 (찰스님 "앱정리 요청은 못하네 알아서 폴더 정리등") — 앱 이름은 서버에 보내지 않고 폰 안에서
        if (folderAskApp != null && System.currentTimeMillis() - folderAskAt < 180_000) {
            String ans = CoachPolicy.answerFolder(text, folderAskList);
            if (ans != null && (text.trim().length() <= 25 || text.contains("폴더") || text.contains("넣"))) {
                CoachPolicy.FolderCmd fa = new CoachPolicy.FolderCmd();
                fa.app = folderAskApp;
                fa.folder = ans;
                folderAskApp = null;
                log("길", "앱 폴더 — 물어본 답 '" + ans + "'");
                runFolder(text, fa);
                return;
            }
        }
        // 1.31 하던 일을 이어서 하는 말인지 ('다시 해 봐'·'아니 1.26은 남겨 둬'·'어제 것만')
        final CoachTalk.Task prev = task;
        Map<String, String> al = aliases(this);
        if (!fromTip && CoachPolicy.ack(text) && (prev == null || !prev.end.matches(".*(\\?|까요|하세요|주세요).*"))) { // 1.45 (기록 23:17:22 '알겠어'에 보시던 메일을 닫음) 대답일 뿐 시키는 말이 아니다
            log("길", "대답 — 할 일 없음");
            endTalk();
            ui(() -> showMessage("👋 네", "필요하실 때 불러 주세요.", true));
            return;
        }
        if (!fromTip && (CoachPolicy.stopTalk(text) || CoachHush.only(text) && !teaching && confirmQ == null && !waitingAnswer() && !pcWaitingAnswer() && (prev == null || !CoachTalk.asked(prev) && !prev.end.matches(".*(\\?|까요|하세요|주세요).*")))) {
            task = null;
            log("길", "그만하기");
            ui(() -> showMessage("👋 알겠어요", "하던 일은 여기까지 할게요.", true));
            return;
        }
        int rel0 = fromTip ? CoachTalk.NEW : CoachTalk.relate(text, prev, whole(text, al), System.currentTimeMillis(), moved());
        if (rel0 != CoachTalk.NEW && !prev.open && CoachPc.RESERVE.equals(CoachPc.pcTask(prev.said))) { // 신청까지 끝난 예약: 두 번 예약되지 않게
            if (rel0 == CoachTalk.RETRY || CoachBook.touches(text, java.time.LocalDate.now())) {
                log("길", "이미 신청한 예약 이야기 → 새로 예약하지 않고 알려 드림");
                ui(() -> showMessage("🍽 식당 예약", "그 예약은 이미 신청했어요. 바꾸시려면 '예약 취소해 줘'라고 하신 뒤 다시 예약하거나, 하나 더 하시려면 가게·날짜·시간·인원을 다 말해 주세요.", false));
                return;
            }
            rel0 = CoachTalk.NEW;
        }
        if (!fromTip && rel0 == CoachTalk.FIX && CoachTalk.aside(text)) { // 1.52 (기록 20:25:51) 옆 사람에게 하신 말로 카톡을 1분 반 헤맸다
            log("길", "옆 분께 하신 말로 보여 아무것도 하지 않음 (하던 일은 그대로)");
            ui(() -> showMessage("👂 저한테 하신 말이 아닌 것 같아 그대로 뒀어요", "이어서 하려면 '다시 해 줘', 보낼 말이었으면 '카톡으로 ○○한테 … 보내 줘'라고 해 주세요.", false));
            return;
        }
        final int rel = rel0;
        final String said = rel == CoachTalk.RETRY ? prev.said : rel == CoachTalk.FIX ? CoachTalk.joined(prev, text, CoachPolicy.GOAL_MAX) : text;
        if (rel != CoachTalk.NEW) {
            log("길", (rel == CoachTalk.RETRY ? "하던 일 다시" : "하던 일에 더하는 말") + " — 처음 부탁 '" + CoachPolicy.cut(prev.said, 60) + "' (앞 결과: " + CoachPolicy.cut(prev.end, 60) + ")");
        }
        boolean chatBefore = rel != CoachTalk.NEW && chatJob;
        begin(said);
        chatDeep |= chatBefore || CoachPolicy.kakaoSend(CoachPolicy.kakaoText(said, al)) != null;
        chatJob |= chatDeep;
        CoachPolicy.FolderCmd fcmd = CoachPolicy.folderCommand(said);
        if (fcmd != null) {
            log("길", "앱 폴더 정리 (" + (fcmd.all ? "홈 화면 전체" : "앱 '" + fcmd.app + "'") + (fcmd.folder.isEmpty() ? "" : " · 폴더 '" + fcmd.folder + "'")
                    + (fcmd.auto ? " · 알아서" : "") + ") — 폰 안에서");
            runFolder(said, fcmd);
            return;
        }
        // 1.7: 사진 정리(캡처·중복)는 서버에 묻지 않고 폰 안에서 — 사진 정리 창이 개수를 보여 주고, 안드로이드 확인 창에서 허용해야 휴지통으로
        boolean[] photos = CoachPolicy.photoCleanup(said);
        if (photos != null) {
            log("길", "사진 정리 창 (캡처 " + photos[0] + " · 중복 " + photos[1] + ")");
            ui(() -> {
                try {
                    PhotoCleanActivity.start(this, photos[0], photos[1]);
                    showMessage("🧹 사진 정리", "사진첩에서 찾는 중이에요 — 정리 창에서 확인해 주세요.", true);
                } catch (RuntimeException e) {
                    showMessage("시키기", "사진 정리 창을 열지 못했어요.", false);
                }
            });
            task = new CoachTalk.Task(said, "✅ 사진 정리 창을 엶", System.currentTimeMillis());
            return;
        }
        // 1.8: '카톡 채팅방 ○○을 와이프로 저장해 줘' — 폰에만 저장
        String[] alias = CoachPolicy.aliasCommand(text);
        if (alias != null) {
            log("길", "카톡 별명 저장");
            putAlias(this, alias[1], alias[0]);
            String saved = "✅ 이제 '" + alias[1] + "' = 카톡 채팅방 '" + alias[0] + "'\n"
                    + "예: '" + alias[1] + " 채팅방 요약해서 답장 보내 줘' · '" + alias[1] + "한테 곧 도착한다고 보내 줘'";
            ui(() -> showMessage("💬 카톡 별명 저장", saved, false));
            afterTask(text, saved);
            return;
        }
        // 1.8: '와이프 채팅방 내용 요약해서 답장 보내 줘'
        String[] reply = CoachPolicy.kakaoReply(said, al); // 1.12: '와이프 대화 요약해서 답장해 줘'처럼 별명만 말해도
        if (reply != null && reply[0].isEmpty() && reply[1].isEmpty() && !CoachPolicy.saysRoom(said) && !roomOpen()) { // 1.69 (찰스님 "카톡 요약 읽고 말로 해달라고 했는데 그걸 못하네") 전에는 방 이름을 되묻고 끝났다
            log("길", "카톡 요약 — 방을 말씀하지 않으심 → 카톡을 열어 PC 와 읽음");
            reply = null;
        }
        if (reply != null) {
            log("길", "카톡 요약·답장");
            runKakaoReply(said, reply[0], "1".equals(reply[1]));
            return;
        }
        // 1.14: 찰스님이 보여 준 방법이 있으면 그대로 따라 한다 (못 찾는 단계부터는 PC 자비스 계획으로)
        boolean[] fc = CoachPolicy.fileCleanup(said); // 1.15 파일 목록 화면에 닿으면 폰 안에서 끝까지
        if (fc == null && CoachPolicy.fileApp(currentPkg())) fc = CoachPolicy.fileCleanupHere(said); // 1.16 내 파일에서 '필요 없는 거 지워 줘'
        CoachPolicy.VerAsk ver = fc == null ? CoachPolicy.verAsk(said, CoachPolicy.fileApp(currentPkg())) : null; // 1.27 '1.24 지워 줘'·'1.26만 남기고 지워 줘'
        if (ver != null) fc = new boolean[]{true, false, false};
        List<CoachPolicy.Recipe> rs = recipes(this);
        int ri = rel == CoachTalk.FIX && fc == null ? -1 : CoachPolicy.matchRecipe(said, rs); // 고쳐 말한 일은 배운 그대로 따라 하지 않는다
        CoachPolicy.Recipe fileRecipe = null;
        if (ri >= 0) {
            CoachPolicy.Recipe rc = rs.get(ri);
            if (fc != null) {
                // 1.16 (찰스님 "학습을 시켜도 못하네"): 파일 정리는 그때 누른 파일이 이미 지워져 그대로 따라 할 수 없다 →
                // 폰 안 파일 정리로 하되, 찰스님이 누른 버튼 이름(삭제·휴지통으로 이동…)부터 찾고, 가는 길은 계획에 참고로
                fileRecipe = rc;
                log("길", "배운 방법 '" + rc.goal + "' (" + rc.steps.size() + "단계) — 파일 정리라 그대로 따라 하지 않고 버튼 "
                        + CoachPolicy.recipeButtons(rc) + "만 씀");
            } else {
                log("길", "배운 방법 '" + rc.goal + "' 따라 하기 (" + rc.steps.size() + "단계)");
                runRecipe(rc, said);
                return;
            }
        } else if (!rs.isEmpty()) {
            log("길", "배운 방법 " + rs.size() + "개 중 비슷한 것 없음");
        }
        String pc = fromTip || ri >= 0 || fc != null ? null : CoachPc.pcTask(said); // 1.25 식당 예약·취소, 조사·추천은 PC 자비스에게
        if (!fromTip && ri < 0 && fc == null && pc == null && rel == CoachTalk.NEW && CoachPc.bareCancel(text) && undoMeant(prev)) { // 1.36 (기록 12:53:11) '취소해줘' = 방금 한 그 예약
            pc = CoachPc.CANCEL;
            log("길", "'취소해 줘' = 예약 이야기 → 폰이 직접 취소");
        }
        if (!fromTip && ri < 0 && fc == null && (pc == null || CoachPc.ASK.equals(pc)) && CoachMemo.calls(said, spots(this))) { // 1.35 '지난번 거기 예약해 줘'·전에 예약한 가게 이름
            pc = CoachPc.RESERVE;
            log("길", "전에 예약한 가게를 부르는 말 → 식당 예약");
        }
        if (!fromTip && ri < 0 && fc == null && (pc == null || CoachPc.ASK.equals(pc)) && bookCtx != null && System.currentTimeMillis() - bookCtxAt < CoachTalk.OPEN_MS && !CoachPc.phoneTalk(said) && !wantsPc(said) && CoachBook.wantsPick(said)) {
            pc = CoachPc.RESERVE; // 1.44 (기록 20:59 '너가 추천하는 고깃집 찾아달라고') 예약하던 중에 골라 달라는 말
            log("길", "예약하던 중에 골라 달라는 말 → 식당 예약");
        }
        if (pc != null) {
            log("길", "PC 자비스에게 맡기기 (" + pc + ")");
            startPc(pc, said);
            return;
        }
        final String kt0 = CoachPolicy.kakaoText(said, al);
        if (!fromTip && rel != CoachTalk.FIX && fc == null && ri < 0) { // 1.49 누구한테 무슨 말인지 다 말씀하셨으면 PC 를 거치지 않는다
            CoachKakao.Msg km = CoachKakao.direct(kt0);
            if (km != null && kakaoDirect(said, km)) return;
        }
        if (!fromTip && rel != CoachTalk.FIX && fc == null && ri < 0 && CoachPolicy.kakaoSend(kt0) == null && atOnce(said, kt0, rel == CoachTalk.RETRY)) return; // 1.35 PC 에 묻지 않아도 되는 일
        CoachPolicy.Command cmd = null;
        try {
            CoachApi.Res r = CoachApi.post(this, "/api/mobile_coach/command", new JSONObject().put("text", rel == CoachTalk.RETRY ? said : text).put("history", historyJson()).put(CoachPrivate.MARK, chatJob)
                    .put("learned", CoachPolicy.learnedForCommand(said, tips(this))), 25_000);
            if (r.code == 401) {
                log("PC", "명령 읽기: 로그인 필요(401)");
                ui(() -> showMessage("🔑 로그인이 필요해요", "'자비스 코치' 앱을 열어 자비스에 로그인해 주세요.", false));
                task = new CoachTalk.Task(said, "🔑 로그인이 필요함", System.currentTimeMillis());
                return;
            }
            if (r.ok() && !fromTip && CoachPoint.asked(r.body) != 0) { // 자비스가 '손동작 켜기·끄기'로 읽음
                handSaid(text, CoachPoint.asked(r.body) > 0);
                return;
            }
            if (r.ok()) cmd = CoachPolicy.command(r.body);
            log("PC", "명령 읽기: " + (r.shut ? "대화 앱 일이라 PC 에 묻지 않고 폰이 읽음" : r.ok() ? (cmd == null ? "읽지 못함" : "kind=" + cmd.kind + " 목표='" + cmd.goal + "' 첫 동작 " + cmd.initial.size() + "개")
                    : "실패 (" + r.code + " " + r.why + ")"));
        } catch (Exception e) {
            log("PC", "명령 읽기 오류: " + e.getClass().getSimpleName());
            cmd = null;
        }
        if (cmd == null) { // 명령으로 못 읽으면 지금 화면에서 그 목표로
            cmd = new CoachPolicy.Command();
            cmd.goal = said;
            cmd.explicit = true;
        }
        // 1.5: 찰스님이 직접 한 '카톡으로 ○○한테 … 보내 줘' 는 서버가 못 읽어도 카톡 보내기로 (전송은 [보내기 승인] 에서만)
        if (rel == CoachTalk.FIX && !CoachPolicy.KIND_KAKAO.equals(cmd.kind)) cmd.goal = CoachTalk.goal(prev, text, cmd.goal, CoachPolicy.GOAL_MAX); // 처음 부탁을 잃지 않게
        String kf = rel == CoachTalk.FIX ? CoachTalk.kakaoFix(CoachPolicy.kakaoText(prev.said, al), text) : null;
        String kt = kf != null ? kf : CoachPolicy.kakaoText(rel == CoachTalk.RETRY ? said : text, al); // 1.12: 등록한 별명을 말하면 카톡을 직접 부른 것으로 ('와이프한테 곧 간다고 보내 줘')
        CoachPolicy.explicitKakao(cmd, kt);
        if (CoachPolicy.KIND_KAKAO.equals(cmd.kind)) CoachPolicy.applyAlias(cmd, al); // 1.8: '와이프' → 진짜 방 이름
        String[] in = fromTip || rel != CoachTalk.NEW || fc != null || !cmd.kind.isEmpty() || !cmd.goal.isEmpty() && !cmd.initial.isEmpty() ? null : CoachMemo.into(said, apps());
        if (in != null && !in[0].equals(currentPkg()) && (cmd.pkg.isEmpty() || cmd.pkg.equals(in[0])) && !CoachPolicy.messenger(in[0], in[1]) && !CoachPolicy.sensitive(in[0], in[1])) { // 1.43 말한 앱을 여는 것은 PC 에 묻지 않는다 (한 번 묻는 2~4초)
            CoachPolicy.Action a = new CoachPolicy.Action();
            a.type = "open_app";
            a.pkg = in[0];
            a.appName = in[1];
            cmd.initial.add(0, a);
            log("길", "말한 앱 '" + in[1] + "'부터 바로 엶");
        }
        if (CoachPolicy.KIND_KAKAO.equals(cmd.kind) && !cmd.blocked && !kakaoTried && !fromTip && fc == null && !cmd.recipient.isEmpty() && !cmd.message.isEmpty()) { // 1.49 PC 가 읽어 준 받는 사람·내용으로도 폰이 직접
            CoachKakao.Msg km = new CoachKakao.Msg();
            km.to = cmd.recipient;
            km.text = cmd.message;
            if (kakaoDirect(said, km)) return;
        }
        cmd.heard = kt;
        cmd.said = fromTip ? "" : said;
        cmd.aim = aim;
        cmd.askedBefore = !fromTip && System.currentTimeMillis() - taskEndAt < 180_000;
        if (fc != null) {
            cmd.fileWanted = true;
            cmd.fileOld = fc[0];
            cmd.fileCopies = fc[1];
            cmd.fileNoPhotos = fc.length > 2 && fc[2];
            cmd.fileHere = CoachPolicy.hereOnly(said);
            cmd.fileApk = CoachPolicy.apkOnly(said);
            cmd.fileSaid = said;
            cmd.fileVer = ver;
            if (cmd.goal.isEmpty() || cmd.fileNoPhotos || rel == CoachTalk.FIX) cmd.goal = said;
            cmd.fileSkip = CoachTalk.keep(said);
            if (fileRecipe != null) {
                cmd.fileButtons = CoachPolicy.recipeButtons(fileRecipe);
                extraHint = fileRecipe.hint(); // 파일 목록까지 가는 길은 계획에 참고로 (runCommand 가 끝나면 지운다)
            }
            if (ver != null) log("길", "버전을 말한 삭제 — 지울 " + ver.del + (ver.upto.isEmpty() ? "" : " " + ver.upto + (ver.uptoIncl ? " 이하" : " 아래")) + " · 남길 " + ver.keep);
            log("길", "파일 정리 (옛 버전 " + fc[0] + " · 복사본 " + fc[1] + (cmd.fileNoPhotos ? " · 사진 파일 제외" : "") + (cmd.fileHere ? " · 지금 보이는 화면만" : "") + ") — 파일 목록이 보이면 폰 안에서 끝까지");
        }
        if (rel != CoachTalk.NEW) {
            cmd.did.addAll(lastDid); // 1.36 앞에서 어디까지 했는지
            cmd.deaf = lastDeaf;
            String n = CoachTalk.note(prev, text);
            extraHint = extraHint == null ? n : n + " " + extraHint;
            if (rel == CoachTalk.FIX && prev.open && CoachPolicy.looksLikeHint(text)) pendingHint = CoachPolicy.cut(text, CoachPolicy.TIP_MAX); // 설명대로 해서 되면 기억
        }
        runCommand(cmd);
    }

    // ---------- 1.35 한 번 한 일은 기억했다가 바로 (찰스님 "한 번 한 건 기억해서 또 할 때는 엄청 빠른 학습형 비서") ----------

    /** PC 에 묻지 않고 바로: ① 뒤로·홈·알림창 ② '유튜브 열어 줘' ③ 전에 한 일. 했으면 true. */
    private boolean atOnce(String said, String heard, boolean retry) {
        String mv = CoachMemo.quickMove(said);
        if (!mv.isEmpty()) {
            log("길", "바로 하는 동작 (" + mv + ")");
            stillAt = 0;
            boolean ok = true;
            if ("down".equals(mv) || "up".equals(mv)) scroll(mv);
            else ok = performGlobalAction("back".equals(mv) ? GLOBAL_ACTION_BACK : "home".equals(mv) ? GLOBAL_ACTION_HOME : "recents".equals(mv) ? GLOBAL_ACTION_RECENTS
                    : "quick".equals(mv) ? GLOBAL_ACTION_QUICK_SETTINGS : GLOBAL_ACTION_NOTIFICATIONS);
            final String m = ok ? "✅ 했어요." : "그 동작을 할 수 없어요.";
            ui(() -> {
                refreshRing();
                showMessage(ok(m) ? "✅" : "시키기", m, true);
            });
            log("끝", m);
            afterTask(said, m);
            return true;
        }
        CoachPolicy.Command c = new CoachPolicy.Command();
        c.explicit = true;
        c.said = said;
        c.heard = heard == null || heard.isEmpty() ? said : heard;
        String[] app = CoachMemo.openOnly(said, apps());
        if (app != null) { // 앱 이름과 '열어'뿐인 말: 바로 연다 (막는 앱·대화 앱 규칙은 openApp 에서 그대로)
            log("길", "앱 열기 — PC 에 묻지 않고 바로");
            c.pkg = app[0];
            c.appName = app[1];
            c.say = "'" + app[1] + "'을(를) 열었어요.";
            CoachPolicy.Action a = new CoachPolicy.Action();
            a.type = "open_app";
            a.pkg = app[0];
            a.appName = app[1];
            c.initial.add(a);
            runCommand(c); // 목표가 비어 있으면 첫 동작만 하고 끝난다
            return true;
        }
        long now = System.currentTimeMillis();
        List<CoachMemo.Route> l = routes(this);
        CoachMemo.Hit h = CoachMemo.match(said, currentPkg(), l);
        c.go = retry ? null : CoachMemo.go(said, apps()); // 다시 해 달라시면 이번엔 화면을 보며
        boolean same = c.go != null && c.go.url.equals(goLast) && now - goAt < 60_000 && c.go.pkg.equals(currentPkg()); // 그 결과를 보고 계시면서 곧바로 같은 말을 또 하심 = 첫 결과가 아닌 것
        if (same || c.go != null && prefs(this).getInt("go_miss_" + c.go.pkg, 0) >= 2) { // 두 번 연달아 안 열린 앱이면 이 길은 안 됨
            log("길", same ? "방금 한 것과 같은 말 → 이번엔 화면을 보며" : c.go.label + "은(는) 검색 주소로 안 열렸던 앱 → 화면을 보며");
            c.go = null;
        }
        if (c.go != null && (h == null || !h.whole || CoachMemo.again(h.route, false, now))) {
            log("길", "검색 주소로 바로 — " + c.go.label + (c.go.play ? " · 첫 영상 틀기" : c.go.more ? " · 결과는 PC 와" : ""));
            c.goal = said;
            if (h != null && !h.whole) c.then = h; // 1.36 그 주소가 막혀 있으면 전에 배운 길로
            runCommand(c);
            return true;
        }
        if (h == null) return false;
        if (h.whole && CoachMemo.again(h.route, retry, now)) {
            l.remove(h.route);
            saveRoutes(this, l);
            log("배운", "방금 이 길로 했는데 다시 시키심 → 그 길은 잊고 새로 봄");
            return false;
        }
        log("배운", "전에 한 일 — " + h.acts.size() + "단계 " + (h.whole ? "" : "(찾는 말만 다름) ") + "그대로 해 봄 (처음 " + h.route.ms / 1000 + "초, " + h.route.used + "번 다시 함)");
        c.goal = said;
        c.hit = h;
        runCommand(c);
        return true;
    }

    private static boolean ok(String m) {
        return m.startsWith("✅");
    }

    private volatile List<CoachMemo.Act> trail; // 시킨 일을 하며 실제로 한 차례. null = 기억하지 않는 일 (예약·파일·카톡·확인이 필요했던 일)
    private String trailFrom = "";

    private void track(CoachMemo.Act a) {
        List<CoachMemo.Act> t = trail;
        if (t != null && a != null) t.add(a);
    }

    private void track(String type, String pkg, String label, String text, String dir) {
        CoachMemo.Act a = new CoachMemo.Act();
        a.type = type;
        a.pkg = pkg == null ? "" : pkg;
        a.label = label == null ? "" : label;
        a.text = text == null ? "" : text;
        a.dir = dir == null ? "" : dir;
        track(a);
    }

    /** 누를 칸을 나중에 다시 찾을 수 있게 (글·설명·이름표). */
    private static CoachMemo.Act actOf(AccessibilityNodeInfo n, boolean longPress) {
        CoachMemo.Act a = new CoachMemo.Act();
        a.type = longPress ? "long_click" : "click";
        a.pkg = str(n.getPackageName());
        a.text = CoachPolicy.cut(str(n.getText()), 80);
        a.desc = CoachPolicy.cut(str(n.getContentDescription()), 80);
        a.id = CoachPolicy.shortId(n.getViewIdResourceName());
        ArrayDeque<AccessibilityNodeInfo> q = new ArrayDeque<>();
        q.add(n);
        for (int k = 0; !q.isEmpty() && k < 12 && a.text.isEmpty() && a.desc.isEmpty(); k++) { // 글자가 안쪽에 있는 줄
            AccessibilityNodeInfo x = q.poll();
            a.text = CoachPolicy.cut(str(x.getText()), 80);
            a.desc = CoachPolicy.cut(str(x.getContentDescription()), 80);
            kids(q, x);
        }
        return a;
    }

    /** 켜고 끄는 단추의 지금 상태: 1 켜짐, -1 꺼짐, 0 그런 단추가 아님(또는 여럿이라 모름). */
    private static int onOff(AccessibilityNodeInfo n) {
        AccessibilityNodeInfo t = n;
        for (int i = 0; t != null && !t.isClickable() && !t.isCheckable() && i < 4; i++) t = t.getParent();
        if (t == null) t = n;
        if (t == null) return 0;
        if (t.isCheckable()) return t.isChecked() ? 1 : -1;
        ArrayDeque<AccessibilityNodeInfo> q = new ArrayDeque<>();
        q.add(t);
        int st = 0, many = 0;
        for (int k = 0; !q.isEmpty() && k < 40; k++) {
            AccessibilityNodeInfo x = q.poll();
            if (x.isCheckable()) {
                many++;
                st = x.isChecked() ? 1 : -1;
            }
            kids(q, x);
        }
        return many == 1 ? st : 0;
    }

    /** 기억한 단추가 지금 화면에 하나뿐일 때만 그 칸. 여럿이면 이름표(id)까지 같은 것 하나. */
    private AccessibilityNodeInfo findAct(CoachMemo.Act x) {
        AccessibilityNodeInfo root = appRoot();
        if (root == null || !x.pkg.contentEquals(str(root.getPackageName()))) return null;
        List<AccessibilityNodeInfo> refs = new ArrayList<>();
        List<CoachStep.Cell> c = seen(refs);
        int[] at = CoachMemo.where(x, c);
        if (at.length == 1) return refs.get(at[0]);
        if (at.length > 1 || !x.text.isEmpty() || !x.desc.isEmpty() || x.id.isEmpty()) return null;
        AccessibilityNodeInfo one = null; // 글이 없는 단추: 이름표만으로
        try {
            for (AccessibilityNodeInfo n : root.findAccessibilityNodeInfosByViewId(x.pkg + ":id/" + x.id)) {
                if (!n.isVisibleToUser()) continue;
                if (one != null) return null;
                one = n;
            }
        } catch (RuntimeException e) {
            return null;
        }
        return one;
    }

    /**
     * 그 단추가 나올 때까지. 화면이 멈췄는데도 0.7초 동안 없으면 없는 것 (불러오는 중이면 더 기다린다).
     * was = 앞에서 누르기 직전의 화면: 아직 그대로면 앱이 답을 가져오는 중일 수 있어 max 까지 기다린다 (성급히 또 누르지 않게).
     */
    private AccessibilityNodeInfo waitAct(CoachMemo.Act x, String was, long max) {
        long t0 = System.currentTimeMillis(), since = t0;
        String last = "";
        while (!planStop) {
            AccessibilityNodeInfo n = findAct(x);
            if (n != null) return n;
            AccessibilityNodeInfo root = appRoot();
            List<CoachStep.Cell> c = cells(root, new ArrayList<>());
            String look = CoachStep.look(c);
            long now = System.currentTimeMillis();
            if (!look.equals(last) || CoachStep.loading(c) || c.size() < 4 || root != null && !x.pkg.contentEquals(str(root.getPackageName()))) {
                last = look;
                since = now;
            }
            if (now - since > 700 && !look.equals(was) || now - t0 > max || !sleep(POLL_MS)) return null;
        }
        return null;
    }

    /** 접근성으로 눌렀는데 오래 그대로면 그 자리를 손가락으로 한 번. 화면이 바뀌면 true. */
    private boolean byFinger(CoachMemo.Act x, String was) {
        AccessibilityNodeInfo t = lookNowText().equals(was) ? findAct(x) : null;
        if (t == null) return false;
        Rect b = new Rect();
        t.getBoundsInScreen(b);
        if (b.isEmpty()) return false;
        log("동작", "눌러도 그대로 → 손가락으로");
        if (!tap(b.centerX(), b.centerY()) || !until(was, 80, 1500)) return false;
        learnTap(x.pkg);
        return true;
    }

    /** 누른 줄이 그 자리에서 사라졌는지 = 정말 다음 화면으로 넘어갔는지 (움직이는 글이 있는 화면은 '바뀜'만으로 알 수 없다). */
    private boolean gone(CoachStep.Cell x, long max) {
        long t0 = System.currentTimeMillis();
        while (!planStop && System.currentTimeMillis() - t0 < max) {
            if (!sleep(POLL_MS)) return false;
            List<CoachStep.Cell> c = cells(appRoot(), new ArrayList<>());
            boolean still = c.isEmpty();
            for (CoachStep.Cell y : c) still |= y.s().equals(x.s()) && Math.abs(y.t - x.t) < 24;
            if (!still) return true;
        }
        return false;
    }

    // ---------- 1.48 카카오맵 길안내 ----------

    private volatile CoachRoute.Nav navNow; // 방금 한 길안내 ('버스로'·'문정점으로'를 이어 듣는다)
    private volatile long navAt;

    /** 길안내를 시키신 말이면 해 드리고 true. 가르쳐 주신 방법이 있으면 그 길로 둔다. */
    private boolean routeSaid(String text) {
        CoachRoute.Nav n = CoachRoute.parse(text), p = navNow;
        if (n == null && p != null && System.currentTimeMillis() - navAt < CoachRoute.OPEN_MS && !laterThan(navAt)) {
            if (p.open && CoachPc.no(text)) {
                navNow = null;
                return false;
            }
            n = CoachRoute.follow(text, p);
        }
        if (n == null || CoachPolicy.matchRecipe(text, recipes(this)) >= 0) return false;
        if (n.maybe) { // 1.49 (기록 11:11 '골목 안채 안내해 줘 봐' → 네이버 지도에서 가게 소개만 읽어 드림) 그런 곳이 있으면 길안내, 없으면 하던 대로
            planStop = false;
            progress("🗺 '" + n.dest + "' 찾는 중…");
            findPlace(n);
            if (planStop) {
                ui(() -> showMessage("시키기", "■ 멈췄어요.", true));
                return true;
            }
            if (n.to == null && n.asked.isEmpty() && n.brand.isEmpty() && n.fill.isEmpty()) {
                log("길", "'" + n.dest + "'(이)라는 곳을 못 찾음 → 길안내가 아닌 말로 봄");
                return false;
            }
        }
        goRoute(text, n);
        return true;
    }

    private void goRoute(String text, CoachRoute.Nav n) {
        begin(text);
        chatJob = chatDeep = false;
        navNow = n;
        log("길", "카카오맵 길안내 — " + (n.point.isEmpty() ? "'" + n.dest + "'" : n.point.equals("here") ? "화면에 보이는 곳" : "예약한 곳") + (n.from.isEmpty() ? "" : " · 출발 '" + n.from + "'") + " · "
                + CoachRoute.how(n.by) + (n.near ? " · 가까운 곳 찾기" : "") + (n.go ? "" : " · 길만"));
        CoachPolicy.Command c = new CoachPolicy.Command();
        c.explicit = true;
        c.said = c.heard = c.goal = text;
        c.nav = n;
        runCommand(c);
        navAt = System.currentTimeMillis();
    }

    private String navAsk(CoachRoute.Nav n, String q) {
        n.open = true;
        return "❓ " + q;
    }

    /** 카카오맵으로: 어디인지 PC 자비스(카카오 장소 찾기)에게 묻고 → 길을 열고 → '안내 시작'까지. */
    private String navigate(CoachPolicy.Command cmd) {
        CoachRoute.Nav n = cmd.nav;
        trail = null; // 늘 이 길이 제일 빠르다
        n.open = false;
        n.asked.clear();
        boolean had = !n.fill.isEmpty(); // 1.71 앞에서 이미 물어봄 (안내인지 확실하지 않던 말)
        if (n.point.equals("there")) {
            CoachBook.Req b = bookCtx;
            CoachMemo.Spot s = b != null && !b.place.isEmpty() && System.currentTimeMillis() - bookCtxAt < 6 * 3600_000L ? null : CoachMemo.last(spots(this), "");
            n.dest = s != null ? (s.area.isEmpty() || s.name.contains(s.area) ? "" : s.area + " ") + s.name : b != null && !b.place.isEmpty() ? b.place : "";
        } else if (n.point.equals("here") && !CoachPolicy.messenger(currentPkg(), "")) n.dest = CoachRoute.address(cells(appRoot(), new ArrayList<>()));
        if (!n.dest.isEmpty() && !n.point.isEmpty()) log("길", (n.point.equals("here") ? "화면의 주소" : "예약한 가게") + "로 — '" + n.dest + "'");
        if (n.dest.isEmpty()) return navAsk(n, (n.point.equals("here") ? "화면에서 주소를 하나로 못 정했어요. " : "") + "어디로 안내할까요? (예: 강남역)");
        String note = "";
        if (n.to == null && !n.near) {
            progress("🗺 '" + n.dest + "' 찾는 중…");
            if (!had) note = findPlace(n);
            if (planStop) return "■ 멈췄어요.";
            if (!n.say.isEmpty()) return navAsk(n, n.say); // 1.71 들를 곳이 어딘지 모름 → PC 가 여쭌 말 그대로
            if (!n.asked.isEmpty()) {
                StringBuilder b = new StringBuilder("'" + n.dest + "'이(가) 여러 곳이에요. 어디로 안내할까요?");
                for (int i = 0; i < n.asked.size(); i++) b.append("\n").append(i + 1).append(". ").append(n.asked.get(i).label());
                return navAsk(n, b.toString());
            }
        }
        boolean have = false;
        for (String[] a : apps()) have |= a[0].equals(CoachRoute.APP);
        if (have && CoachPolicy.blockedForControl(CoachRoute.APP, "카카오맵", cmd)) return "🔒 카카오맵은 시킬 수 없는 앱이에요.";
        boolean stops = have && n.to != null && n.by.equals(CoachRoute.CAR) && !n.app.isEmpty(); // 1.71
        String url = stops ? n.app : have ? n.to == null ? CoachRoute.search(n.dest) : CoachRoute.url(n) : CoachRoute.web(n);
        progress("🗺 카카오맵 여는 중…");
        stillAt = 0;
        long t0 = System.currentTimeMillis();
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (have) i.setPackage(CoachRoute.APP);
            anew(i);
            startActivity(i);
        } catch (RuntimeException e) {
            log("동작", "카카오맵이 길찾기 주소를 안 받음 (" + e.getClass().getSimpleName() + ")");
            return "카카오맵을 열지 못했어요. 카카오맵 앱을 한 번 열어 본 뒤 다시 시켜 주세요.";
        }
        log("동작", (have ? "카카오맵" : "카카오맵(인터넷)") + (n.to == null ? " 검색을 엶" : " 길찾기를 엶"));
        if (n.to == null) {
            n.open = !n.near;
            return "✅ 카카오맵에 '" + n.dest + "' 검색을 열었어요." + (n.near || !n.brand.isEmpty() || !note.isEmpty() ? note : " (정확한 자리를 못 찾아서요.)") + "\n갈 곳을 누르시거나, "
                    + (n.brand.isEmpty() ? "이름을 넣어 '○○ 길안내해 줘'라고" : "지점을 '문정점으로'처럼") + " 말씀해 주세요.";
        }
        String where = (stops ? CoachRoute.stopLine(n) : "") + CoachRoute.to(n.to.name), addr = n.to.address.isEmpty() || n.to.name.contains(n.to.address) ? "" : "\n📍 " + n.to.address;
        if (!stops && !n.via.isEmpty()) n.go = false; // 들를 곳이 빠진 길로는 출발까지 누르지 않는다
        if (stops) for (CoachRoute.Place v : n.via) if (!v.address.isEmpty() && !v.name.contains(v.address)) addr += "\n🚩 " + v.name + " — " + v.address;
        if (!stops && !n.via.isEmpty()) addr += "\n⚠ 들를 곳(" + CoachRoute.stopLine(n).replace(" 들러 ", "") + ")은 " + (!have ? "카카오맵 앱에서만 넣을 수 있어" : n.app.isEmpty() ? "PC 자비스가 주소를 주지 않아" : "자동차 길에만 넣을 수 있어") + " 빠졌어요."
                + (have && !n.app.isEmpty() ? " '자동차로'라고 하시면 들러서 가요." : "");
        String tail = addr + (n.by.equals(CoachRoute.CAR) ? "\n'버스로'·'걸어서'라고 하시면 바꿔 드려요." : "");
        if (!have) return "✅ 카카오맵 앱이 없어 인터넷으로 " + where + " 가는 길을 열었어요." + addr + "\n카카오맵 앱을 설치하시면 안내까지 바로 돼요.";
        String shown = "✅ 카카오맵에 " + where + " 가는 길을 띄웠어요 (" + CoachRoute.how(n.by) + ").";
        if (!n.go || n.by.equals(CoachRoute.TRANSIT)) return arrive(CoachRoute.APP, 350, 2500) ? shown + tail : "■ 멈췄어요.";
        String look = "", did = "";
        long since = t0;
        while (System.currentTimeMillis() - t0 < 9000) {
            if (planStop) return "■ 멈췄어요.";
            AccessibilityNodeInfo root = appRoot();
            String pk = root == null ? "" : str(root.getPackageName());
            if (pk.contains("permissioncontroller") || pk.contains("packageinstaller")) return shown + "\n카카오맵이 위치 권한을 묻고 있어요. 허용해 주시면 지금 계신 곳에서 출발해요.";
            List<AccessibilityNodeInfo> refs = new ArrayList<>();
            List<CoachStep.Cell> c = pk.equals(CoachRoute.APP) ? cells(root, refs) : new ArrayList<>();
            String now = CoachStep.look(c);
            if (!now.equals(look) || c.size() < 4 || CoachStep.loading(c)) {
                look = now;
                since = System.currentTimeMillis();
            }
            long still = System.currentTimeMillis() - since;
            int go = CoachRoute.startAt(c), me = did.contains("출발지") ? CoachRoute.mine(c) : -1, from = did.contains("출발지") ? -1 : CoachRoute.noFrom(c);
            int k = from >= 0 ? from : me >= 0 && !did.contains("내 위치") ? me : go;
            if (k >= 0 && still >= 250) {
                CoachStep.Cell x = c.get(k);
                log("길", k == from ? "출발지가 비어 있음 → 내 위치로" : "'" + x.s() + "' 누름 (" + (System.currentTimeMillis() - t0) / 100 / 10.0 + "초)");
                CoachPolicy.Action a = new CoachPolicy.Action();
                a.type = "click";
                a.targetText = x.s();
                pressTarget = refs.get(k);
                String r = click(a, null, cmd, false);
                if (r != null) return shown + "\n" + r;
                boolean moved = gone(x, 1800);
                if (!moved && !planStop) {
                    tap(x.cx(), x.cy());
                    moved = gone(x, 2000);
                }
                if (planStop) return "■ 멈췄어요.";
                if (k == go) return moved ? "✅ " + where + " 안내를 시작했어요." + tail : shown + "\n'" + x.s() + "'이(가) 안 눌려요. 한 번 눌러 주세요." + addr;
                did += k == from ? "출발지" : "내 위치";
                since = System.currentTimeMillis();
                look = "";
                continue;
            }
            if (c.size() >= 4 && still > 3000) break; // 다 떴는데 단추가 없음
            if (!sleep(POLL_MS)) return "■ 멈췄어요.";
        }
        log("화면", "카카오맵에서 '안내 시작' 단추를 못 찾음 · " + windowLog());
        cmd.navShown = shown + addr;
        cmd.goal = "카카오맵에서 길안내 시작하기 ('안내 시작' 버튼 누르기)";
        extraHint = "이미 카카오맵에 " + where + " 가는 길찾기 결과를 열어 둔 화면이다. 다시 검색하거나 목적지·출발지를 바꾸지 말고, 내비게이션 안내를 시작하는 버튼 하나만 누른다. 없으면 done 으로 끝낸다.";
        return null;
    }

    /** 좌표 찾기. 한 곳으로 정해지면 n.to, 여럿이면 n.asked, 못 정하면 둘 다 비워 둔다 (카카오맵 검색으로). 돌려주는 말 = 결과에 덧붙일 까닭. */
    private String findPlace(CoachRoute.Nav n) {
        long t0 = System.currentTimeMillis();
        String home = "서울역"; // 출발지는 좌표를 받는 데만 쓰인다: 집에서 집으로 물으면 PC 가 길을 못 찾았다고 하므로
        String from = !n.from.isEmpty() ? n.from : n.dest.matches("(우리 ?|내 ?)?집") ? home : "";
        CoachApi.Res r = CoachApi.get(this, CoachRoute.lookup(n.dest, from), 9000);
        if (CoachRoute.stops(n.dest)) return findStops(n, r, t0); // 1.71 다른 출발지로 다시 묻지 않는다 (404 의 말은 여쭙는 말이다)
        if (r.code == 404 && from.isEmpty() && !planStop) r = CoachApi.get(this, CoachRoute.lookup(n.dest, home), 9000);
        if (r.code == 404 && n.dest.contains(" ") && !planStop) r = CoachApi.get(this, CoachRoute.lookup(n.dest.replace(" ", ""), from.isEmpty() ? home : from), 9000); // 1.49 '골목 안채' = '골목안채'
        JSONObject o = r.ok() && r.body != null ? r.body.optJSONObject("route") : null;
        String took = " (" + (System.currentTimeMillis() - t0) / 100 / 10.0 + "초)";
        if (o == null) {
            log("PC", "장소 찾기: 못 찾음 — " + r.code + " " + (r.code == 404 ? "" : r.why) + took + " → 카카오맵 검색으로");
            return r.code == 401 ? " (자비스 코치 앱에서 로그인하시면 바로 안내해 드려요.)" : r.code == 404 || r.ok() ? "" : " (PC 자비스에 닿지 않아 검색만 했어요.)";
        }
        CoachRoute.Place p = CoachRoute.place(o.optJSONObject("goal"));
        List<CoachRoute.Place> l = CoachRoute.places(o.optJSONArray("candidates"));
        if (p == null || !(n.maybe ? CoachRoute.sure(n.dest, p) : CoachRoute.fits(n.dest, p))) {
            log("PC", "장소 찾기: 다른 곳이 나옴" + (p == null ? "" : " '" + p.name + "'") + took + " → 카카오맵 검색으로");
            return "";
        }
        if (CoachRoute.chain(n.dest, p)) { // 지점을 말씀하지 않으셨다 → PC 가 고른 먼 지점으로 안내하지 않는다
            log("PC", "장소 찾기: 지점이 여럿 '" + p.name + "'…" + took + (l.size() > 1 ? " → 여쭘" : " → 카카오맵 검색으로"));
            n.brand = n.dest;
            if (l.size() > 1) n.asked.addAll(l);
            return "";
        }
        n.to = p;
        if (!n.from.isEmpty()) n.start = CoachRoute.place(o.optJSONObject("start"));
        log("PC", "장소 찾기: '" + p.label() + "'" + took);
        return "";
    }

    /** 1.71 들를 곳이 있는 길: PC 가 찾은 들를 곳과 카카오맵 주소를 그대로 쓴다. 못 찾았으면 PC 의 말로 여쭌다 — 들를 곳을 말없이 빼고 안내하지 않는다. */
    private String findStops(CoachRoute.Nav n, CoachApi.Res r, long t0) {
        String took = " (" + (System.currentTimeMillis() - t0) / 100 / 10.0 + "초)", last = CoachRoute.goalOf(n.dest);
        JSONObject o = r.ok() && r.body != null ? r.body.optJSONObject("route") : null;
        n.via.clear();
        n.fill = n.say = n.app = "";
        if (o == null) {
            String e = r.code == 404 && r.body != null ? CoachPolicy.cut(r.body.optString("error", "").trim(), 200) : "";
            n.fill = CoachRoute.unsure(n.dest, e);
            if (!e.isEmpty()) n.say = e;
            else n.say = r.code == 401 ? "자비스 코치 앱에서 로그인하신 뒤 다시 말씀해 주세요." : r.code == 404 ? "들를 곳이나 도착지를 찾지 못했어요. 이름을 조금 더 자세히 말씀해 주세요." : "PC 자비스에 닿지 않아 들를 곳을 찾지 못했어요. 잠시 뒤 다시 말씀해 주세요.";
            log("PC", "들를 곳 찾기: 못 찾음 — " + r.code + took + (n.fill.isEmpty() ? "" : " → '" + n.fill + "'이(가) 어디인지 여쭘"));
            return "";
        }
        CoachRoute.Place p = CoachRoute.place(o.optJSONObject("goal"));
        List<CoachRoute.Place> v = CoachRoute.places(o.optJSONArray("via"));
        if (v.isEmpty()) {
            log("PC", "들를 곳 찾기: PC 자비스가 들를 곳을 못 알아들음" + took);
            n.say = "PC 자비스가 들를 곳을 못 찾았어요 (PC 자비스가 옛 판이면 업데이트가 필요해요). 들를 곳 없이 가시려면 '" + last + "까지 길안내해 줘'라고 말씀해 주세요.";
            return "";
        }
        if (p == null || !CoachRoute.fits(last, p)) {
            log("PC", "들를 곳 찾기: 도착지가 다른 곳으로 나옴" + (p == null ? "" : " '" + p.name + "'") + took);
            n.fill = last;
            n.say = "'" + last + "'이(가) 어디인지 정확히 못 찾았어요. 도착지를 조금 더 자세히 말씀해 주세요.";
            return "";
        }
        n.to = p;
        n.via.addAll(v);
        if (!n.from.isEmpty()) n.start = CoachRoute.place(o.optJSONObject("start"));
        n.app = CoachRoute.appUrl(o.optString("kakao_app", ""), !n.from.isEmpty());
        log("PC", "들를 곳 찾기: " + CoachRoute.stopLine(n) + "'" + p.label() + "'" + took + (n.app.isEmpty() ? " — 카카오맵 주소가 없음" : ""));
        return "";
    }

    private String goLast = "";
    private long goAt;

    private void goWorks(CoachMemo.Go g, boolean yes) {
        String k = "go_miss_" + g.pkg;
        prefs(this).edit().putInt(k, yes ? 0 : prefs(this).getInt(k, 0) + 1).apply();
        if (!yes) return;
        goLast = g.url;
        goAt = System.currentTimeMillis();
    }

    private boolean goShut; // 1.36 방금 그 앱이 검색 주소를 아예 안 받음 (화면은 그대로)

    /** 1.35 그 앱의 검색 주소로 바로 가서, 틀어 달라시면 첫 영상까지. null = 여기서부터 PC 와 이어서, 아니면 끝난 글. */
    private String goSearch(CoachPolicy.Command cmd) {
        CoachMemo.Go g = cmd.go;
        goShut = false;
        if (CoachPolicy.blockedForControl(g.pkg, g.label, cmd)) return null;
        long t0 = System.currentTimeMillis();
        progress("⚡ " + g.label + "에서 '" + CoachPolicy.cut(g.query, 24) + "' 바로 찾기");
        String was = lookNowText(), prev = null, at0 = "";
        int same = 0;
        boolean opened = false;
        stillAt = 0;
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(g.url.replace("{me}", getPackageName()))).setPackage(g.pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (RuntimeException e) {
            log("길", "'" + g.label + "'이(가) 검색 주소를 안 받음 → 화면을 보며");
            goWorks(g, false);
            goShut = true;
            return null;
        }
        trail = null; // 다음에도 이 길이 제일 빠르다
        while (System.currentTimeMillis() - t0 < 7000) {
            if (planStop) return "■ 멈췄어요.";
            AccessibilityNodeInfo root = appRoot();
            List<AccessibilityNodeInfo> refs = new ArrayList<>();
            List<CoachStep.Cell> c = root != null && g.pkg.contentEquals(str(root.getPackageName())) ? cells(root, refs) : new ArrayList<>();
            String look = CoachStep.look(c);
            boolean open = !look.equals(was) && c.size() >= 4 && !CoachStep.loading(c) && CoachMemo.asked(c, g.query);
            int v = open && g.play ? CoachMemo.video(c) : -1;
            String at = !open ? "" : v >= 0 ? c.get(v).s() + "@" + c.get(v).t : "결과";
            same = !at.isEmpty() && at.equals(at0) ? same + 1 : 0;
            boolean calm = open && (look.equals(prev) || same >= 4); // 미리 보기·광고가 계속 움직여도 누를 것이 제자리면 됨
            prev = look;
            at0 = at;
            opened |= open;
            if (g.play && v < 0 && same >= 15) break; // 결과는 다 떴는데 영상 줄을 못 알아봄 → 더 기다리지 않는다
            if (!calm) v = -1;
            if (calm && (!g.play || v >= 0)) goWorks(g, true);
            if (calm && !g.play) {
                String took = (System.currentTimeMillis() - t0) / 100 / 10.0 + "초";
                log("길", "검색 결과가 열림 (" + took + ")" + (g.more ? " → 결과는 PC 와 봄" : ""));
                if (!g.more) return "✅ " + g.label + "에서 '" + g.query + "'을(를) 찾았어요 (" + took + ").";
                extraHint = "이미 " + g.label + "에서 '" + g.query + "' 검색 결과를 열어 둔 화면이다. 다시 검색하지 말고 이 화면에서 이어서 한다.";
                return null;
            }
            if (v >= 0) {
                String title = CoachMemo.videoTitle(c.get(v).s());
                CoachPolicy.Action a = new CoachPolicy.Action();
                a.type = "click";
                a.targetText = title;
                pressTarget = refs.get(v);
                String r = click(a, null, cmd, false);
                if (r != null) return r;
                if (!gone(c.get(v), 1500) && !planStop) { // 접근성 누르기를 안 받는 화면 → 손가락으로 한 번
                    tap(c.get(v).cx(), c.get(v).cy());
                    if (!gone(c.get(v), 2500) && !planStop) {
                        log("길", "첫 영상을 눌러도 결과 화면 그대로 → PC 와");
                        extraHint = "이미 " + g.label + "에서 '" + g.query + "' 검색 결과를 열어 둔 화면이다. 다시 검색하지 말고 이 화면에서 맞는 영상을 누른다.";
                        return null;
                    }
                }
                if (planStop) return "■ 멈췄어요.";
                String took = (System.currentTimeMillis() - t0) / 100 / 10.0 + "초";
                log("길", "첫 영상을 누름 (" + took + ")");
                return "✅ '" + title + "'을(를) 틀었어요 (" + took + ").";
            }
            if (!sleep(POLL_MS)) return "■ 멈췄어요.";
        }
        log("길", (opened ? "검색 결과는 열렸는데 영상 줄을 못 알아봄" : "검색 결과를 못 알아봄") + " → 여기서부터 PC 와");
        if (!opened) goWorks(g, false);
        extraHint = opened ? "이미 " + g.label + "에서 '" + g.query + "' 검색 결과를 열어 둔 화면이다. 다시 검색하지 말고 이 화면에서 맞는 영상을 누른다." : "'" + g.query + "' 검색 주소로 " + g.label + "을(를) 열어 둔 화면이다.";
        return null;
    }

    /** 전에 한 길 그대로. null = 여기서부터 PC 와 이어서, 아니면 끝난 글. */
    private String replay(CoachPolicy.Command cmd) {
        CoachMemo.Hit h = cmd.hit;
        long t0 = System.currentTimeMillis();
        int did = 0, skipped = 0, flips = 0, n = h.acts.size();
        String lost = "", before = ""; // before = 마지막으로 누르기 직전의 화면 (아직 그대로인지 보려고)
        CoachMemo.Act last = null; // 마지막으로 누른 것 (켜고 끄는 단추·확인받은 것은 다시 누르지 않으므로 뺀다)
        for (int i = 0; i < n; i++) {
            if (planStop) return "■ 멈췄어요.";
            CoachMemo.Act x = h.acts.get(i), next = i + 1 < n ? h.acts.get(i + 1) : null;
            progress("⚡ 전에 한 대로 " + (i + 1) + "/" + n + " — " + x.show());
            if (("scroll".equals(x.type) || "back".equals(x.type)) && next != null && next.type.endsWith("click") && findAct(next) != null) { // 이미 그 단추가 보임
                track(x);
                did++;
                continue;
            }
            String was = lookNowText();
            if ("open".equals(x.type)) {
                CoachPolicy.Action a = new CoachPolicy.Action();
                a.type = "open_app";
                a.pkg = x.pkg;
                a.appName = x.label;
                String r = openApp(a, cmd, true);
                if (r != null) return r;
            } else if ("home".equals(x.type) || "back".equals(x.type)) {
                stillAt = 0;
                performGlobalAction("home".equals(x.type) ? GLOBAL_ACTION_HOME : GLOBAL_ACTION_BACK);
                until(was, 80, 700);
                track(x);
            } else if ("scroll".equals(x.type)) {
                scroll(x.dir);
                until(was, 60, 700);
                track(x);
            } else if ("type".equals(x.type)) {
                AccessibilityNodeInfo e = editNow(1800);
                if (e == null) {
                    lost = "글 넣을 칸";
                    break;
                }
                if (!putText(e, x.text)) {
                    lost = "글 넣기";
                    break;
                }
                until(was, 80, 600);
                if (x.enter) pressEnter();
                track(x);
            } else {
                AccessibilityNodeInfo t = waitAct(x, before, 3500);
                if (t == null && last != null && !planStop && (byFinger(last, before) || lookNowText().equals(before) && moreWays(cmd, last.way))) t = waitAct(x, "", 3500);
                last = null;
                if (t == null && i > 0 && "open".equals(h.acts.get(i - 1).type)) { // 앱이 지난번에 보던 화면으로 열림 → 그 앱 안에서만 두 번까지 뒤로
                    for (int k = 0; k < 2 && t == null && !planStop; k++) {
                        String w = lookNowText();
                        stillAt = 0;
                        performGlobalAction(GLOBAL_ACTION_BACK);
                        until(w, 80, 700);
                        if (!x.pkg.equals(currentPkg())) { // 앱에서 나가 버림 → 다시 연다
                            CoachPolicy.Action a = new CoachPolicy.Action();
                            a.type = "open_app";
                            a.pkg = x.pkg;
                            String r = openApp(a, cmd, true);
                            if (r != null) return r;
                            t = waitAct(x, "", 2500);
                            break;
                        }
                        t = waitAct(x, "", 1500);
                    }
                }
                if (planStop) return "■ 멈췄어요.";
                if (t == null) {
                    lost = "'" + CoachPolicy.cut(x.target(), 24) + "'";
                    break;
                }
                int st = x.was == 0 ? 0 : onOff(t);
                if (st != 0 && st != x.was) { // 이미 켜져(꺼져) 있음 → 누르면 거꾸로 된다
                    log("배운", "이미 그렇게 되어 있음 → 누르지 않음");
                    track(x);
                    skipped++;
                    did++;
                    continue;
                }
                before = lookNowText();
                CoachPolicy.Action a = new CoachPolicy.Action();
                a.type = x.type;
                a.targetText = x.target();
                pressTarget = t;
                String r = click(a, null, cmd, "long_click".equals(x.type)); // 위험한 단추면 여기서 확인 카드
                if (r != null) return r;
                last = clickPlain && x.was == 0 ? x : null;
                if (last != null && !x.way.isEmpty() && lookNowText().equals(before) && moreWays(cmd, x.way)) last = null; // 1.36 그때도 보통 누르기는 안 먹었다 → 그때 된 방법부터
                if (x.was != 0) {
                    flips++;
                    if (same(x)) byFinger(x, lookNowText());
                }
            }
            did++;
        }
        if (planStop) return "■ 멈췄어요.";
        List<CoachMemo.Route> l = routes(this);
        CoachMemo.Route me = null;
        for (CoachMemo.Route r : l) if (r.said.equals(h.route.said) && r.start.equals(h.route.start)) me = r;
        long ms = System.currentTimeMillis() - t0;
        if (did == n && h.whole && !h.route.ask) {
            boolean here = ended(h.route, before);
            if (!here && last != null && !planStop && byFinger(last, before)) here = ended(h.route, "");
            boolean changed = before.isEmpty() || skipped > 0 || flips > 0 || !lookNowText().equals(before);
            if (planStop) return "■ 멈췄어요.";
            if (here || h.route.end.size() < 4 && changed) {
                if (me != null) {
                    me.used++;
                    me.bad = 0;
                    me.sure = here && changed;
                    me.ran = System.currentTimeMillis();
                    me.did(me.ran);
                    saveRoutes(this, l);
                }
                trail = null; // 이미 아는 길
                log("배운", "전에 한 대로 끝 — " + ms / 100 / 10.0 + "초");
                return "✅ " + (skipped > 0 && flips == 0 ? "이미 그렇게 되어 있어요." : "전에 한 대로 바로 했어요 (" + ms / 100 / 10.0 + "초" + (h.route.ms > ms * 1.3 ? ", 처음엔 " + Math.round(h.route.ms / 1000.0) + "초" : "") + ").");
            }
            lost = "끝 화면";
        }
        if (me != null && did < n && did <= 1) { // 거의 처음부터 안 맞음 → 두 번 그러면 쓰지 않는다
            me.bad++;
            saveRoutes(this, l);
        }
        log("배운", lost.isEmpty() ? "여기까지 바로 옴 (" + did + "/" + n + ", " + ms / 100 / 10.0 + "초) → 화면은 PC 와 봄" : lost + "이(가) 전과 달라 여기서부터 PC 와 (" + did + "/" + n + ")");
        extraHint = CoachMemo.hint(h.route, did);
        return null;
    }

    /** 끝 화면이 그때와 비슷해질 때까지 (3초까지, 화면이 바뀌어 멈췄는데 다르면 바로 그만). */
    private boolean ended(CoachMemo.Route r, String was) {
        long t0 = System.currentTimeMillis(), since = t0;
        String last = "";
        while (!planStop && r.end.size() >= 4) {
            List<CoachStep.Cell> c = cells(appRoot(), new ArrayList<>());
            if (CoachMemo.arrived(r, CoachMemo.marks(c))) return true;
            String look = CoachStep.look(c);
            long now = System.currentTimeMillis();
            if (!look.equals(last) || CoachStep.loading(c)) {
                last = look;
                since = now;
            }
            if (now - since > 900 && !look.equals(was) || now - t0 > 3000 || !sleep(POLL_MS)) return false;
        }
        return false;
    }

    /** 누른 뒤에도 켜짐·꺼짐이 그대로인지. */
    private boolean same(CoachMemo.Act x) {
        for (int i = 0; i < 9; i++) {
            if (onOffNow(x) != x.was) return false;
            if (!sleep(100)) return false;
            stillAt = 0;
        }
        return true;
    }

    /** 지금 글을 넣을 칸: 골라져 있는 칸, 없으면 화면에 하나뿐인 칸. */
    private AccessibilityNodeInfo editNow(long max) {
        long t0 = System.currentTimeMillis();
        while (!planStop) {
            AccessibilityNodeInfo f = focusedEdit();
            if (f != null) return f;
            List<AccessibilityNodeInfo> refs = new ArrayList<>();
            List<CoachStep.Cell> c = cells(appRoot(), refs);
            AccessibilityNodeInfo one = null;
            int many = 0;
            for (int i = 0; i < c.size(); i++) if (c.get(i).edit && !refs.get(i).isPassword()) {
                many++;
                one = refs.get(i);
            }
            if (many == 1) return one;
            if (System.currentTimeMillis() - t0 > max || !sleep(POLL_MS)) return null;
        }
        return null;
    }

    /** 끝까지 된 일의 길을 기억한다. 기억했으면 보여 줄 말. */
    private String keepRoute(CoachPolicy.Command cmd, long ms) {
        List<CoachMemo.Act> t = trail;
        trail = null;
        if (t == null || t.isEmpty()) return "";
        for (CoachMemo.Act a : t) if (!a.pkg.isEmpty() && CoachPolicy.messenger(a.pkg, label(a.pkg)) && !"open".equals(a.type)) return ""; // 대화 앱 안에서 한 일(사람 이름이 보이는 화면)은 적지 않는다
        CoachMemo.Route r = CoachMemo.make(cmd.said, trailFrom, t, CoachMemo.marks(cells(appRoot(), new ArrayList<>())), ms, System.currentTimeMillis());
        if (r == null || cmd.askedBefore && !r.start.isEmpty()) return ""; // 앞 이야기에 이어진 말은 앱부터 여는 길만
        boolean fresh = cmd.hit == null;
        if (!fresh) {
            r.used = cmd.hit.whole ? cmd.hit.route.used + 1 : 0;
            r.ms = Math.max(ms, cmd.hit.whole ? cmd.hit.route.ms : 0);
        }
        r.did(System.currentTimeMillis());
        List<CoachMemo.Route> l = routes(this);
        CoachMemo.put(l, r);
        saveRoutes(this, l);
        log("배운", "길 기억 — " + r.acts.size() + "단계" + (r.ask ? " (마지막에 화면 읽기)" : ""));
        return fresh ? "📘 이 일을 기억했어요 (" + ms / 1000 + "초) — 다음엔 바로 해요." : "";
    }

    /** /plan 같은 POST: PC 자비스가 잠깐 답을 못 하면(5xx — 찰스님 화면 'HTTP 502') 2초 뒤 한 번 더. */
    private CoachApi.Res postRetry(String path, JSONObject body, int timeoutMs) {
        long t0 = System.currentTimeMillis();
        CoachApi.Res r = net(path, body, timeoutMs);
        if (r.code >= 500 && r.code <= 599 && !planStop && sleep(2000)) r = net(path, body, timeoutMs);
        else if (r.code == 0 && !r.shut && System.currentTimeMillis() - t0 < 12_000 && !planStop && sleep(3000)) r = net(path, body, timeoutMs); // 1.30 잠깐 끊긴 것
        return r;
    }

    /** 1.31 답을 기다리는 동안에도 ■ 멈추기·🎙 고쳐 말하기가 바로 듣게 (기록 23:43: 답을 60초 기다리는 동안 멈추기가 안 먹음). */
    private CoachApi.Res net(String path, JSONObject body, int timeoutMs) {
        final CoachApi.Res[] out = new CoachApi.Res[1];
        final String raw = body.toString(); // 멈춘 뒤 부른 쪽이 고쳐도 보내는 글은 그대로
        Thread t = new Thread(() -> {
            CoachApi.Res r;
            try {
                r = CoachApi.post(this, path, new JSONObject(raw), timeoutMs);
            } catch (Exception e) {
                r = new CoachApi.Res();
                r.why = "보낼 글 오류";
            }
            synchronized (out) {
                out[0] = r;
                out.notifyAll();
            }
        }, "coach-net");
        t.setDaemon(true);
        t.start();
        synchronized (out) {
            while (out[0] == null && !planStop) {
                try {
                    out.wait(150);
                } catch (InterruptedException e) {
                    break;
                }
            }
            if (out[0] != null) return out[0];
        }
        CoachApi.Res r = new CoachApi.Res();
        r.why = "멈춤";
        return r;
    }

    // ---------- 1.8 카톡 채팅방 요약 · 답장 (plan 스레드에서) ----------

    private boolean roomOpen() {
        for (int i = 0; i < 4 && getPackageName().equals(currentPkg()); i++) if (!sleep(200)) return false; // 말씀하시던 창이 닫히기를
        return CoachPolicy.isKakao(currentPkg()) && !currentKakaoRoom().isEmpty();
    }

    private void runKakaoReply(String heard, String said, boolean wantReply) {
        planRunning = true;
        planStop = false;
        chatJob = chatDeep = true;
        String end;
        try {
            end = kakaoReplyLoop(heard, said, wantReply);
        } catch (RuntimeException e) {
            end = "⚠ 멈췄어요 (" + e.getClass().getSimpleName() + ")";
        } finally {
            planRunning = false;
            runCmd = null;
        }
        final String fin = end;
        ui(() -> {
            refreshRing();
            showMessage(fin.startsWith("✅") || fin.startsWith("📝") ? "💬 카톡 채팅방" : "시키기", fin, false);
            if (CoachRead.aloud(heard) && fin.startsWith("📝")) sayAloud(fin, true);
        });
        afterTask(heard, fin);
    }

    // ---------- 1.49 카톡 보내기를 폰이 직접 ----------

    private volatile boolean kakaoTried;     // 이 말에서 이미 폰이 직접 해 봤는지
    private volatile CoachKakao.Msg kakaoAsk; // 누구한테인지 여쭌 것
    private volatile long kakaoAskAt;
    private volatile List<String> kakaoLike;  // 검색에 나온 비슷한 이름들
    private volatile String kakaoNo = "";     // PC 의 대화용 AI 가 답을 못 함

    private boolean kakaoPick(String text) {
        CoachKakao.Msg m = kakaoAsk;
        if (m == null || System.currentTimeMillis() - kakaoAskAt > CoachKakao.OPEN_MS || laterThan(kakaoAskAt)) return false;
        int k = CoachKakao.pick(text, m.asked);
        if (k < 0) return false;
        CoachKakao.Msg n = new CoachKakao.Msg();
        n.to = m.asked.get(k);
        n.text = m.text;
        begin(taskSaid.isEmpty() ? text : taskSaid);
        return kakaoDirect(taskSaid, n);
    }

    /** 방을 열고 → 확인 카드 → 입력·전송. 폰이 방을 못 열었으면 false (하던 대로 PC 와). */
    private boolean kakaoDirect(String heard, CoachKakao.Msg m) {
        if (planRunning) return false;
        kakaoTried = true;
        kakaoAsk = null;
        selfMsg = CoachKakao.self(m.to) ? m : null;
        planRunning = true;
        planStop = false;
        chatJob = chatDeep = true;
        String end;
        quick(true);
        try {
            end = kakaoSendLoop(heard, m);
        } catch (RuntimeException e) {
            log("오류", CoachPolicy.errWhere(e));
            end = "⚠ 멈췄어요 (" + e.getClass().getSimpleName() + ")";
        } finally {
            quick(false);
            planRunning = false;
            runCmd = null;
        }
        if (end == null) {
            log("길", "폰이 직접은 방을 못 열음 → PC 와 함께");
            return false;
        }
        log("끝", end.startsWith("✅") ? "✅ 카톡을 보냄" : end.startsWith("❓") ? "❓ 누구한테 보낼지 여쭘" : end);
        final String fin = end;
        ui(() -> {
            refreshRing();
            if (kakaoAsk != null) {
                pcCard = new String[]{"who", "💬 누구한테 보낼까요?", fin};
                showPcCard();
            } else showMessage(fin.startsWith("✅") ? "💬 카톡" : "시키기", fin, false);
        });
        afterTask(heard, fin);
        kakaoAskAt = System.currentTimeMillis();
        return true;
    }

    private String kakaoSendLoop(String heard, CoachKakao.Msg m) {
        String who = CoachPolicy.resolveAlias(aliases(this), m.to);
        boolean self = CoachKakao.self(who);
        String shown = self ? "나와의 채팅" : who.equals(m.to) ? who : m.to + "(" + who + ")";
        log("길", "카톡 보내기 — 폰이 직접" + (self ? " (나와의 채팅)" : "") + " · " + m.text.length() + "자");
        long t0 = System.currentTimeMillis();
        ui(() -> {
            setRing("run");
            showRunning("▶ 💬 '" + shown + "'에 보낼 준비 중…");
        });
        CoachPolicy.Command cmd = new CoachPolicy.Command();
        cmd.kind = CoachPolicy.KIND_KAKAO_REPLY;
        cmd.explicit = true;
        cmd.heard = heard;
        cmd.recipient = who;
        CoachPolicy.Action open = new CoachPolicy.Action();
        open.type = "open_app";
        open.pkg = CoachPolicy.KAKAO;
        open.appName = "카카오톡";
        String r = openApp(open, cmd, true);
        if (r != null) return r;
        String[] why = {""};
        int h = getResources().getDisplayMetrics().heightPixels;
        String room = who;
        kakaoNo = "";
        kakaoLike = new ArrayList<>();
        cmd.direct = true;
        for (long t1 = System.currentTimeMillis(); System.currentTimeMillis() - t1 < 6000; ) { // 카톡이 늦게 뜨는 폰
            AccessibilityNodeInfo root = appRoot();
            if (root != null && CoachPolicy.KAKAO.equals(str(root.getPackageName()))) break;
            if (!alertGone() || !sleep(150)) return "■ 멈췄어요.";
        }
        Screen s = self ? openSelf(why, cmd) : openRoom(who, cmd, why);
        if (planStop) return "■ 멈췄어요.";
        List<String> l = kakaoLike;
        if (s == null && l != null && l.size() > 1) {
            m.asked.clear();
            m.asked.addAll(l);
            kakaoAsk = m;
            StringBuilder b = new StringBuilder("❓ '" + who + "'이(가) 든 이름이 여럿이에요. 누구한테 보낼까요?");
            for (int i = 0; i < l.size(); i++) b.append("\n").append(i + 1).append(". ").append(l.get(i));
            return b.toString();
        }
        if (s == null && l != null && l.size() == 1) {
            room = l.get(0);
            kakaoLike = null;
            s = openRoom(room, cmd, why);
            if (planStop) return "■ 멈췄어요.";
        }
        if (s == null) {
            log("화면", "카톡 방을 못 열음 — " + why[0]);
            return !kakaoNo.isEmpty() ? "카톡에서 '" + shown + "' 방을 폰이 직접 찾지 못했어요. 그 방을 연 뒤 다시 시켜 주세요.\n" + kakaoNo : null;
        }
        if (self) room = CoachPolicy.currentRoom(s.nodes, h);
        if (room.isEmpty()) return null;
        String to = self ? "나와의 채팅" : room.equals(m.to) ? room : m.to.equals(who) ? room : m.to + "(" + room + ")";
        log("동작", "방을 엶 (" + (System.currentTimeMillis() - t0) / 100 / 10.0 + "초) → 확인 카드");
        if (!confirm("받는 사람: " + (self ? CoachKakao.selfShown(room) : to) + "\n보낼 말: " + m.text + "\n\n이대로 보낼까요?", true)) return planStop ? "■ 멈췄어요. 보내지 않았어요." : "취소했어요 — 보내지 않았어요.";
        if (self) keepMe(room);
        if (!alertGone()) return "■ 재난문자가 떠 있어 보내지 않았어요. 닫으신 뒤 다시 시켜 주세요.";
        String no = sendReply(room, m.text);
        if (no != null) return no.replace("답장을", "글을").replace("답장은", "글은");
        Screen f = scanAll();
        int in = f == null ? -1 : CoachPolicy.roomInput(f.nodes, room, h);
        if (in >= 0 && f.nodes.optJSONObject(in).optString("text").trim().equals(m.text.trim())) return "전송을 눌렀는데 글이 입력창에 그대로 있어요. 전송을 한 번 눌러 주세요.";
        return "✅ '" + to + "'에 보냈어요: " + m.text;
    }

    /** 재난문자 창이 떠 있으면 찰스님이 닫으실 때까지 기다린다 (대신 닫지 않는다). 40초가 지나도 떠 있으면 false. */
    private boolean alertGone() {
        for (long t0 = System.currentTimeMillis(); ; ) {
            AccessibilityNodeInfo root = appRoot();
            String p = root == null ? "" : str(root.getPackageName());
            if (!CoachKakao.alert(p, label(p))) return true;
            if (System.currentTimeMillis() - t0 < 200) {
                log("화면", "재난문자가 떠서 기다림");
                progress("📢 재난문자가 떴어요. 읽고 닫으시면 이어서 할게요.");
            }
            if (System.currentTimeMillis() - t0 > 40_000 || !sleep(400)) return false;
        }
    }

    private String kakaoMe; // 1.50 '나와의 채팅' 방 이름 (폰에만)
    private volatile long selfAskAt;
    private volatile CoachKakao.Msg selfMsg; // 1.52 '나와의 채팅'에 보내려던 말

    /** 1.52 (기록 16:30:31) 방을 열어 달라고 부탁드린 뒤의 '열었어 보내 봐' → 열린 방에 이어서. */
    private boolean selfOpened(String text) {
        CoachKakao.Msg m = selfMsg;
        if (m == null || System.currentTimeMillis() - selfAskAt > CoachKakao.OPEN_MS || !CoachKakao.opened(text)) return false;
        log("길", "부탁드린 방을 여셨다는 말 → 이어서 보내기");
        begin(taskSaid.isEmpty() ? text : taskSaid);
        return kakaoDirect(taskSaid, m);
    }

    private String kakaoMe() {
        if (kakaoMe == null || kakaoMe.isEmpty()) {
            try {
                kakaoMe = prefs(this).getString("kakao_me", "");
            } catch (RuntimeException e) {
                kakaoMe = "";
            }
        }
        return kakaoMe == null ? "" : kakaoMe;
    }

    /** 찰스님이 확인 카드에서 승인하신 방만 기억한다. */
    private void keepMe(String room) {
        if (room.isEmpty() || room.equals(kakaoMe())) return;
        kakaoMe = room;
        try {
            prefs(this).edit().putString("kakao_me", room).apply();
        } catch (RuntimeException ignored) {
            // 못 적으면 다음에 다시 찾는다
        }
        log("배운", "'나와의 채팅' 방을 기억함");
    }

    /**
     * 나와의 채팅 (1.50, 기록 15:57:21 내 프로필까지 갔는데 그 단추를 못 찾음):
     * ① 기억한 방 → ② 친구 탭의 내 프로필(후보를 위에서부터) → ③ 내 이름으로 검색 → ④ 찰스님께 한 번 열어 달라고 하고 지켜봄.
     */
    private Screen openSelf(String[] why, CoachPolicy.Command cmd) {
        int w = getResources().getDisplayMetrics().widthPixels, h = getResources().getDisplayMetrics().heightPixels;
        cmd.me = true;
        if (System.currentTimeMillis() - selfAskAt < CoachKakao.OPEN_MS) { // 방금 부탁드린 방을 열어 두고 다시 시키심
            selfAskAt = 0;
            Screen f = scanAll();
            if (f != null && !CoachPolicy.currentRoom(f.nodes, h).isEmpty()) return f;
        }
        if (!kakaoMe().isEmpty()) {
            Screen f = openMine(kakaoMe(), cmd, why, w, h);
            if (f != null || planStop) return f;
            log("화면", "기억한 '나와의 채팅' 방이 안 보임 → 내 프로필로");
        }
        String[] name = {""};
        Screen f = selfByProfile(why, name, w, h);
        if (f != null || planStop) return f;
        if (!name[0].isEmpty()) {
            log("길", "내 프로필에 '나와의 채팅'이 안 보임 → 내 이름으로 방 찾기");
            f = openMine(name[0], cmd, why, w, h);
            if (f != null || planStop) return f;
        }
        return askSelf(h);
    }

    /** 채팅 탭에서 그 이름의 방을 (없으면 검색으로). */
    private Screen openMine(String room, CoachPolicy.Command cmd, String[] why, int w, int h) {
        for (int i = 0; i < 3; i++) {
            Screen f = scanAll();
            if (f == null) return null;
            if (CoachPolicy.inRoom(f.nodes, room, h)) return f;
            int t = CoachKakao.chatsTab(f.nodes, w, h);
            if (t >= 0) {
                pressNode(f.refs.get(t));
                if (!sleep(500)) return null;
                break;
            }
            performGlobalAction(GLOBAL_ACTION_BACK);
            if (!sleep(500)) return null;
        }
        return openRoom(room, cmd, why);
    }

    /** 친구 탭 → 내 프로필 → '나와의 채팅'. 정말 내 프로필이었으면 name[0]에 내 이름. */
    private Screen selfByProfile(String[] why, String[] name, int w, int h) {
        boolean pressed = false, tab = false, finger = false;
        String me = "", before = "";
        List<String> tried = new ArrayList<>();
        int backs = 0, looks = 0, retab = 0;
        boolean chip = false;
        for (int step = 1; step <= 40; step++) {
            if (planStop) return null;
            settle(250, 350, 2000);
            if (!alertGone()) return null;
            Screen f = scanAll();
            if (f == null || f.nodes.length() < 2) {
                if (!sleep(300)) return null;
                continue;
            }
            why[0] = "칸 " + f.nodes.length() + "개 · 친구 탭 " + tab + " · 눌러 본 줄 " + tried.size() + "개 · 나와의 채팅 " + pressed;
            String open = CoachPolicy.currentRoom(f.nodes, h);
            if (pressed) { // 펼친 폰: 오른쪽에 먼저 열려 있던 남의 방을 내 방으로 알지 않는다
                if (!open.isEmpty() && (!open.equals(before) || open.equals(me) || open.equals(kakaoMe()))) return f;
                if (looks++ > 8) {
                    log("화면", "'나와의 채팅'을 눌렀는데 방이 안 열림 — " + CoachKakao.shape(f.nodes));
                    return null;
                }
                if (!sleep(300)) return null;
                continue;
            }
            boolean list = CoachKakao.friends(f.nodes, h) && CoachKakao.friendsTab(f.nodes, w, h) >= 0;
            int k = CoachKakao.toSelf(f.nodes);
            if (k >= 0) {
                if (!me.isEmpty() && !list) name[0] = me;
                pressed = true;
                looks = 0;
                before = open;
                progress("💬 나와의 채팅 여는 중…");
                pressNode(f.refs.get(k));
                if (!sleep(400)) return null;
                continue;
            }
            if (!me.isEmpty()) {
                if (CoachKakao.mine(f.nodes)) name[0] = me;
                if (looks++ < 3) {
                    if (!sleep(300)) return null;
                    continue;
                }
                looks = 0;
                if (list && !finger) { // 줄을 눌렀는데 그대로 → 같은 줄을 손가락으로
                    finger = true;
                    for (int i = 0; i < f.refs.size(); i++) if (CoachKakao.rowName(f.nodes.optJSONObject(i)).equals(me)) {
                        Rect r = new Rect();
                        f.refs.get(i).getBoundsInScreen(r);
                        log("동작", "내 프로필 줄이 안 눌림 → 손가락으로 — " + CoachKakao.shape(f.nodes));
                        tap(r.centerX(), r.centerY());
                        break;
                    }
                    if (!sleep(500)) return null;
                    continue;
                }
                if (!list) {
                    log("화면", tried.size() + "번째 줄을 열었는데 '나와의 채팅'이 없음 — " + CoachKakao.shape(f.nodes));
                    performGlobalAction(GLOBAL_ACTION_BACK);
                    if (!sleep(500)) return null;
                }
                if (!name[0].isEmpty() || tried.size() >= 3) return null;
                me = "";
                continue;
            }
            if (!tab || !list) {
                int t = CoachKakao.friendsTab(f.nodes, w, h);
                if (t >= 0 && (!tab || !tried.isEmpty() && retab++ < 3)) { // 프로필에서 돌아오니 채팅 탭인 폰
                    tab = true;
                    pressNode(f.refs.get(t));
                    if (!sleep(400)) return null;
                    continue;
                }
                if (!tab) {
                    if (backs++ >= 3) return null; // 다른 방·검색 창이 열려 있어 아래 막대가 안 보임
                    performGlobalAction(GLOBAL_ACTION_BACK);
                    if (!sleep(500)) return null;
                    continue;
                }
            }
            int c = chip ? -1 : CoachKakao.friendsChip(f.nodes, h);
            chip = true;
            if (c >= 0) { // 1.52 '소식' 쪽이 열려 있으면 줄들이 모두 남의 소식이다
                pressNode(f.refs.get(c));
                if (!sleep(400)) return null;
                continue;
            }
            int r = CoachKakao.friends(f.nodes, h) ? CoachKakao.myRow(f.nodes, h, tried) : -1;
            if (r < 0) {
                if (looks++ > 6) {
                    log("화면", "친구 탭에서 내 프로필 줄을 못 찾음 — " + CoachKakao.shape(f.nodes));
                    return null;
                }
                if (!sleep(300)) return null;
                continue;
            }
            me = CoachKakao.rowName(f.nodes.optJSONObject(r));
            tried.add(me);
            finger = false;
            looks = 0;
            pressNode(f.refs.get(r));
            if (!sleep(500)) return null;
        }
        return null;
    }

    /** 어떻게 해도 못 찾음: 찰스님이 그 방을 한 번 열어 주시면 이어서 보내고, 승인하시면 그 방을 기억한다 (45초까지). */
    private Screen askSelf(int h) {
        Screen f = scanAll();
        String before = f == null ? "" : CoachPolicy.currentRoom(f.nodes, h), last = "";
        log("동작", "'나와의 채팅'을 못 찾음 → 한 번 열어 달라고 부탁하고 지켜봄");
        progress("👆 카톡에서 '나와의 채팅' 방을 한 번만 열어 주세요 — 열리면 제가 이어서 보내고, 다음부터는 바로 찾아갈게요");
        selfAskAt = System.currentTimeMillis(); // 1.52 기다리는 사이 멈추고 '열었어 보내 봐'라고 하셔도 이어서
        String seen = "";
        int told = 0;
        for (long t0 = System.currentTimeMillis(); System.currentTimeMillis() - t0 < 45_000 && sleep(400); ) {
            stillAt = 0;
            f = scanAll();
            String now = f == null ? "" : CoachPolicy.currentRoom(f.nodes, h);
            if (!now.isEmpty() && !now.equals(before) && now.equals(last)) {
                log("동작", "찰스님이 방을 열어 주셔서 이어서 함");
                return f;
            }
            if (now.isEmpty() && f != null) before = "";
            String shape = f == null || !now.isEmpty() ? seen : CoachKakao.shape(f.nodes);
            if (!shape.equals(seen) && told++ < 4) log("화면", "열어 주신 화면에서 방을 못 알아봄 (칸 " + f.nodes.length() + "개) — " + shape);
            seen = shape;
            last = now;
        }
        if (planStop) return null;
        selfAskAt = System.currentTimeMillis();
        kakaoNo = "그 방에서 한 번만 보내시면 기억해 두고, 다음부터는 제가 바로 찾아가요.";
        return null;
    }

    private String kakaoReplyLoop(String heard, String said0, boolean wantReply) {
        String said = said0;
        if (said.isEmpty()) said = currentKakaoRoom(); // 1.12: '이 채팅방 요약해 줘' — 지금 열린 방
        String room = CoachPolicy.resolveAlias(aliases(this), said);
        String shown = room.equals(said) ? room : said + "(" + room + ")";
        ui(() -> {
            setRing("run");
            showRunning("▶ 💬 '" + shown + "' 채팅방 " + (wantReply ? "요약·답장" : "요약"));
        });
        if (room.isEmpty()) {
            return "어느 채팅방인지 말해 주세요 — 예: '와이프 채팅방 요약해서 답장 보내 줘'.\n"
                    + "별명은 '카톡 채팅방 ○○을 와이프로 저장해 줘' 또는 자비스 코치 앱의 '카톡 채팅방 별명'에서.";
        }
        CoachPolicy.Command cmd = new CoachPolicy.Command();
        cmd.kind = CoachPolicy.KIND_KAKAO_REPLY;
        cmd.explicit = true;
        cmd.heard = heard;
        cmd.recipient = room;
        CoachPolicy.Action open = new CoachPolicy.Action();
        open.type = "open_app";
        open.pkg = CoachPolicy.KAKAO;
        open.appName = "카카오톡";
        String r = openApp(open, cmd, true);
        if (r != null) return r;
        String[] why = {""};
        Screen s = openRoom(room, cmd, why);
        if (planStop) return "■ 멈췄어요.";
        if (s == null) return why[0].isEmpty() ? "카톡에서 '" + room + "' 채팅방을 찾지 못했어요. 그 방을 직접 연 뒤 다시 시켜 주세요." : why[0];
        // 화면에 보이는 대화만 읽는다 (비밀번호 칸·글 쓰는 칸·맨 위 제목줄은 빼고, 긴 숫자는 [숫자])
        List<String> log = CoachPolicy.chatLog(roomTexts(room), 3000);
        if (log.isEmpty()) return "'" + shown + "' 채팅방에서 읽을 대화가 보이지 않아요.";
        progress("📝 대화 " + log.size() + "줄 요약하는 중…");
        JSONObject body = new JSONObject();
        try {
            body.put("goal", "카톡 '" + shown + "' 채팅방의 최근 대화(chat_log)를 3줄 안으로 요약해 summary(없으면 say)에 써 줘."
                            + (wantReply ? " 찰스님 대신 보낼 짧고 자연스러운 답장 초안을 reply(없으면 type_text 동작의 text)로 줘." : "")
                            + " 전송 버튼은 누르지 마 (보내기는 폰에서 찰스님이 승인).")
                    .put("package", s.pkg).put("app_name", s.label).put("screen_title", s.title)
                    .put("nodes", new JSONArray()) // 1.12: 화면 노드는 보내지 않는다 (두 칸 화면의 다른 방 목록이 섞이지 않게 — 대화는 chat_log 만)
                    .put("step", 1).put("explicit_command", true).put("kind", CoachPolicy.KIND_KAKAO)
                    .put("task", "summarize_reply").put("room", room).put("recipient", room).put("message", "")
                    .put("alias", room.equals(said) ? "" : said)
                    .put("want_reply", wantReply).put("chat_log", new JSONArray(log));
        } catch (Exception ignored) {
            // 넣을 수 없는 값 없음
        }
        CoachApi.Res res = postRetry("/api/mobile_coach/plan", body, 60_000);
        if (planStop) return "■ 멈췄어요.";
        if (res.code == 401) return "🔑 로그인이 필요해요 — '자비스 코치' 앱을 열어 로그인해 주세요.";
        if (res.shut) return "🔒 " + res.why;
        String[] sr;
        if (res.ok() && CoachPolicy.realSummary(res.body)) {
            sr = CoachPolicy.summaryReply(res.body);
        } else {
            // 1.13: PC 서버 /plan 이 아직 채팅방 요약을 모르면(화면 이동 계획·5xx) → 자비스 대화(/api/urlapp/ask)에 요약을 부탁
            progress("📝 자비스에게 요약 부탁하는 중…");
            CoachApi.Res a;
            try {
                a = CoachApi.post(this, "/api/urlapp/ask",
                        new JSONObject().put("text", CoachPolicy.askSummaryPrompt(shown, log, wantReply)).put(CoachPrivate.MARK, true), 95_000);
            } catch (Exception e) {
                return "요약을 부탁하지 못했어요 (" + e.getClass().getSimpleName() + ").";
            }
            if (planStop) return "■ 멈췄어요.";
            if (a.code == 401) return "🔑 로그인이 필요해요 — '자비스 코치' 앱을 열어 로그인해 주세요.";
            if (!a.ok()) return "요약을 받지 못했어요 (" + a.why + ") — PC 자비스가 켜져 있는지 봐 주세요.";
            sr = CoachPolicy.parseAskSummary(a.body.optString("text", ""));
        }
        if (sr[0].isEmpty()) return "요약을 받지 못했어요 — 잠시 뒤 다시 시켜 주세요.";
        if (!wantReply) return "📝 '" + shown + "' 채팅방 요약\n" + sr[0];
        if (sr[1].isEmpty()) return "📝 '" + shown + "' 채팅방 요약\n" + sr[0] + "\n\n(답장 초안은 받지 못했어요 — 보낼 말을 직접 말해 주세요)";
        if (!confirm(CoachPolicy.replyConfirmText(shown, sr[0], sr[1]), true)) return "취소했어요 — 보내지 않았어요.\n📝 요약: " + sr[0];
        String sent = sendReply(room, sr[1]);
        if (sent != null) return sent + "\n📝 요약: " + sr[0];
        return "✅ '" + shown + "' 채팅방에 답장을 보냈어요: " + sr[1] + "\n📝 요약: " + sr[0];
    }

    /** 카톡을 그 채팅방까지 연다: 이미 방 안이면 그대로, 목록에 보이면 누르고, 아니면 서버 계획(검색 등)으로 몇 번. */
    private Screen openRoom(String room, CoachPolicy.Command cmd, String[] why) {
        int h = getResources().getDisplayMetrics().heightPixels;
        boolean searched = false;
        int clicks = 0, menuBacks = 0, otherBacks = 0, tries = 0, late = 0;
        String diag = "";
        for (int step = 1; step <= 8; step++) {
            if (planStop) return null;
            waitSettle();
            Screen s = capture(cmd.kind, true);
            if (s == null || s.own) continue;
            if (CoachKakao.alert(s.pkg, s.label)) { // 1.49 (기록 15:15:44 카톡을 찾는 중에 재난문자가 뜸)
                if (!alertGone()) return null;
                step--;
                continue;
            }
            if (!CoachPolicy.KAKAO.equals(s.pkg)) {
                why[0] = "카카오톡이 아닌 화면('" + (s.label.isEmpty() ? s.pkg : s.label) + "')이 떠서 멈췄어요.";
                return null;
            }
            if (s.blocked) return null;
            // 1.11: 방 찾기는 화면 전체(서버로 보내지 않음)로 — 폴드·태블릿의 두 칸 화면(왼쪽 목록 + 오른쪽 방)도
            Screen f = scanAll();
            if (f == null) f = s;
            diag = CoachPolicy.roomDiag(f.nodes, room, h);
            if (CoachPolicy.inRoom(f.nodes, room, h)) return f;
            if (CoachPolicy.roomMenuOpen(f.nodes) && menuBacks < 2) {
                menuBacks++;
                performGlobalAction(GLOBAL_ACTION_BACK);
                progress("↩ 채팅방 메뉴를 닫는 중…");
                if (!sleep(800)) return null;
                continue;
            }
            int pro = cmd.direct ? CoachKakao.profileChat(f.nodes, room) : -1;
            if (pro >= 0 && clicks < 4) { // 1.49 검색에서 친구를 눌러 프로필이 열림
                clicks++;
                pressNode(f.refs.get(pro));
                if (!sleep(900)) return null;
                continue;
            }
            int i = CoachPolicy.findRoom(f.nodes, room, h);
            if (cmd.direct && i < 0 && !searched && otherBacks < 2 && !CoachPolicy.currentRoom(f.nodes, h).isEmpty() && CoachKakao.friendsTab(f.nodes, getResources().getDisplayMetrics().widthPixels, h) < 0) { // 1.49 다른 방이 열려 있음 → 목록으로 (그 방의 '대화 검색'에 이름을 넣지 않게)
                otherBacks++;
                performGlobalAction(GLOBAL_ACTION_BACK);
                if (!sleep(600)) return null;
                continue;
            }
            if (i >= 0 && i < f.refs.size()) {
                if (++clicks > 3) {
                    why[0] = "카톡에서 '" + room + "' 방을 눌렀는데 열린 걸 확인하지 못했어요 (" + diag + "). 이 화면을 캡처해 보내 주세요.";
                    return null;
                }
                AccessibilityNodeInfo n = f.refs.get(i);
                AccessibilityNodeInfo c = n;
                while (c != null && !c.isClickable()) c = c.getParent();
                boolean done = false;
                try {
                    done = c != null && c.performAction(AccessibilityNodeInfo.ACTION_CLICK);
                } catch (RuntimeException ignored) {
                    done = false;
                }
                if (!done) {
                    Rect b = new Rect();
                    n.getBoundsInScreen(b);
                    tap(b.centerX(), b.centerY());
                }
                progress("💬 '" + room + "' 채팅방 여는 중…");
                if (!sleep(900)) return null;
                continue;
            }
            // 1.10: 목록에 없으면 먼저 카톡의 🔍 검색에 방 이름을 넣어 본다 (서버 없이)
            if (!searched) {
                searched = true;
                if (kakaoSearch(f, room, h)) continue;
                if (cmd.direct && ++tries < 4) { // 1.49 검색 칸이 늦게 뜨거나 그 사이 다른 창이 덮음 → 다시
                    searched = false;
                    if (!sleep(500)) return null;
                    continue;
                }
            }
            if (cmd.direct && kakaoLike != null) { // 1.49 똑같은 이름은 없고 비슷한 이름이 있음
                List<String> l = CoachKakao.like(f.nodes, room, h);
                if (!l.isEmpty()) {
                    kakaoLike = l;
                    return null;
                }
            }
            if (cmd.direct && late++ < 3) { // 결과가 늦게 나옴
                step--;
                if (!sleep(500)) return null;
                continue;
            }
            if (cmd.me) return null;
            JSONObject body = new JSONObject();
            try {
                body.put("goal", "카카오톡에서 '" + room + "' 채팅방을 찾아 열어 줘 (채팅 탭·검색). 채팅방이 열리면 done. 메시지는 쓰거나 보내지 마.")
                        .put("package", s.pkg).put("app_name", s.label).put("screen_title", s.title).put("nodes", s.nodes)
                        .put("step", step).put("explicit_command", true).put("kind", CoachPolicy.KIND_KAKAO)
                        .put("task", "open_room").put("room", room).put("recipient", room).put("message", "");
            } catch (Exception ignored) {
                // 넣을 수 없는 값 없음
            }
            CoachApi.Res r = postRetry("/api/mobile_coach/plan", body, 45_000);
            if (planStop) return null;
            if (r.code == 401) {
                why[0] = "🔑 로그인이 필요해요 — '자비스 코치' 앱을 열어 로그인해 주세요.";
                return null;
            }
            if (r.shut) {
                why[0] = "카톡에서 '" + room + "' 방을 폰이 직접 찾지 못했어요. 그 방을 연 뒤 다시 시켜 주세요.\n🔒 " + r.why;
                return null;
            }
            if (!r.ok()) {
                why[0] = "코치 서버에 닿지 못했어요 (" + r.why + ").";
                return null;
            }
            List<CoachPolicy.Action> acts = CoachPolicy.actions(r.body.optJSONArray("actions"));
            String none = CoachPolicy.noAnswer(r.body);
            if (none.startsWith("no_model")) {
                why[0] = kakaoNo = CoachKakao.noModel(none);
                return null;
            }
            for (CoachPolicy.Action a : acts) {
                if (planStop) return null;
                if (!("click".equals(a.type) || "scroll".equals(a.type) || "back".equals(a.type) || "wait".equals(a.type)
                        || "type_text".equals(a.type))) continue; // 방 찾기에서는 누르기·검색 글·넘기기만
                if ("type_text".equals(a.type) && CoachPolicy.inRoom(s.nodes, room, h)) continue; // 방 안 글 쓰는 칸에는 쓰지 않는다
                String res = exec(a, s, cmd);
                if (res != null) {
                    why[0] = res;
                    return null;
                }
            }
            if (acts.isEmpty() && !r.body.optBoolean("done", false)) {
                String say = r.body.optString("say", "");
                if (!say.isEmpty()) why[0] = say;
                return null;
            }
        }
        if (why[0].isEmpty() && !diag.isEmpty()) why[0] = "카톡에서 '" + room + "' 채팅방을 찾지 못했어요 (" + diag + "). 그 방을 직접 연 뒤 다시 시켜 주세요.";
        return null;
    }

    /** 카톡 위쪽의 🔍(검색)을 눌러 방 이름을 넣는다. 넣었으면 true (다음 차례에 결과 목록에서 방을 누른다). */
    private boolean kakaoSearch(Screen s, String room, int h) {
        AccessibilityNodeInfo search = null;
        Rect b = new Rect();
        for (AccessibilityNodeInfo n : s.refs) {
            String t = str(n.getText()).trim(), d = str(n.getContentDescription()).trim();
            if (!(t.equals("검색") || d.equals("검색") || d.startsWith("검색") || d.equalsIgnoreCase("search"))) continue;
            n.getBoundsInScreen(b);
            if (b.top < h * 0.2 && !n.isEditable()) {
                search = n;
                break;
            }
        }
        if (search != null) {
            AccessibilityNodeInfo c = search;
            while (c != null && !c.isClickable()) c = c.getParent();
            boolean done = false;
            try {
                done = c != null && c.performAction(AccessibilityNodeInfo.ACTION_CLICK);
            } catch (RuntimeException ignored) {
                done = false;
            }
            if (!done) {
                search.getBoundsInScreen(b);
                tap(b.centerX(), b.centerY());
            }
            if (!sleep(1000)) return false;
        }
        AccessibilityNodeInfo root = appRoot();
        if (root == null || !CoachPolicy.KAKAO.equals(String.valueOf(root.getPackageName()))) return false;
        AccessibilityNodeInfo input = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        if (input == null || !input.isEditable()) {
            Screen s2 = capture(CoachPolicy.KIND_KAKAO_REPLY, true);
            input = null;
            if (s2 != null) for (AccessibilityNodeInfo x : s2.refs) {
                x.getBoundsInScreen(b);
                if (x.isEditable() && !x.isPassword() && b.top < h * 0.25) { input = x; break; } // 위쪽 검색 칸만 (아래 글 쓰는 칸 아님)
            }
        }
        if (input == null || input.isPassword()) return false;
        Bundle args = new Bundle();
        args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, room);
        boolean ok;
        try {
            ok = input.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args);
        } catch (RuntimeException e) {
            ok = false;
        }
        if (!ok) return false;
        progress("🔍 카톡에서 '" + room + "' 찾는 중…");
        return sleep(1500);
    }

    /** 1.11: 카톡 화면 전체 노드 (최대 1500개 — 방 찾기·읽기에만, 서버로 보내지 않는다).
     *  각 노드에 'pl'·'pr' = 그 노드가 든 가장 안쪽 큰 칸(높이 40% 이상·넓이 20~95%)의 좌우 범위(없으면 화면 전체),
     *  'row' = 가장 가까운 누를 수 있는 조상의 높이가 화면 20% 미만(목록 한 줄)인지. */
    private Screen scanAll() {
        Screen s = scanAll(false);
        if (s == null || s.skipped == 0) return s;
        // 1.52 (기록 20:26:11) 감싼 칸만 '안 보임'이고 그 안의 글은 보이는 카톡 화면: 방의 글 쓰는 칸·내 프로필의 단추가 거기 있으면 그 안까지 읽은 것으로
        Screen d = scanAll(true);
        if (d == null || d.nodes.length() <= s.nodes.length()) return s;
        int h = getResources().getDisplayMetrics().heightPixels;
        boolean more = CoachPolicy.currentRoom(s.nodes, h).isEmpty() && !CoachPolicy.currentRoom(d.nodes, h).isEmpty()
                || CoachKakao.toSelf(s.nodes) < 0 && CoachKakao.toSelf(d.nodes) >= 0 || CoachStep.fuller(s.nodes.length(), d.nodes.length());
        return more ? d : s;
    }

    private Screen scanAll(boolean deep) {
        AccessibilityNodeInfo root = appRoot();
        if (root == null || !CoachPolicy.KAKAO.equals(String.valueOf(root.getPackageName()))) return null;
        int w = getResources().getDisplayMetrics().widthPixels, h = getResources().getDisplayMetrics().heightPixels;
        Screen s = new Screen();
        s.pkg = CoachPolicy.KAKAO;
        s.label = "카카오톡";
        ArrayDeque<Object[]> q = new ArrayDeque<>();
        q.add(new Object[]{root, 0, w, -1});
        Rect r = new Rect();
        int seen = 0;
        while (!q.isEmpty() && seen++ < 1500) {
            Object[] e = q.poll();
            AccessibilityNodeInfo n = (AccessibilityNodeInfo) e[0];
            int pl = (Integer) e[1], pr = (Integer) e[2], rowH = (Integer) e[3];
            if (n == null) continue;
            boolean veiled = !n.isVisibleToUser();
            if (veiled && n.getChildCount() > 0) s.skipped++;
            if (veiled && (!deep || web(n))) continue;
            n.getBoundsInScreen(r);
            if (r.height() >= h * 0.4 && r.width() > w * 0.2 && r.width() < w * 0.95) {
                pl = r.left;
                pr = r.right;
            }
            if (n.isClickable()) rowH = r.height();
            boolean hasText = (n.getText() != null && n.getText().length() > 0)
                    || (n.getContentDescription() != null && n.getContentDescription().length() > 0);
            if (!veiled && (n.isEditable() || hasText)) {
                try {
                    JSONObject o = CoachPolicy.node("n" + s.refs.size(), str(n.getText()), str(n.getContentDescription()),
                            n.getClassName() == null ? "" : n.getClassName().toString(), n.isClickable(), n.isEditable(),
                            n.isPassword(), r.left, r.top, r.right, r.bottom);
                    o.put("pl", pl).put("pr", pr).put("row", rowH > 0 && rowH < h * 0.2);
                    s.nodes.put(o);
                    s.refs.add(n);
                } catch (Exception ignored) {
                    // 넣을 수 없는 노드는 건너뛴다
                }
            }
            for (int i = 0; i < n.getChildCount(); i++) {
                AccessibilityNodeInfo c = n.getChild(i);
                if (c != null) q.add(new Object[]{c, pl, pr, rowH});
            }
        }
        return s;
    }

    /** 열린 채팅방 칸의 대화 글을 위에서 아래로 (두 칸 화면의 왼쪽 목록·맨 위 제목줄·글 쓰는 칸·비밀번호 칸은 빼고). */
    private List<String> roomTexts(String room) {
        List<String> out = new ArrayList<>();
        Screen f = scanAll();
        if (f == null) return out;
        int h = getResources().getDisplayMetrics().heightPixels;
        int in = CoachPolicy.roomInput(f.nodes, room, h);
        if (in < 0) return out;
        return CoachPolicy.roomLines(f.nodes, room, in, h, getResources().getDisplayMetrics().widthPixels); // 1.13: '나:'·'상대:' 줄
    }

    /** 승인받은 답장을 그 채팅방 글 쓰는 칸에 넣고 전송을 누른다. 못 하면 그 이유. */
    private String sendReply(String room, String text) {
        int h = getResources().getDisplayMetrics().heightPixels;
        Screen f = scanAll(); // 1.11: 두 칸 화면에서도 그 방 칸의 글 쓰는 칸·전송 버튼만
        int in = f == null ? -1 : CoachPolicy.roomInput(f.nodes, room, h);
        if (in < 0) return "채팅방 화면이 바뀌어서 보내지 않았어요.";
        AccessibilityNodeInfo input = f.refs.get(in);
        if (input.isPassword()) return "글 쓰는 칸을 찾지 못해 보내지 않았어요.";
        Bundle args = new Bundle();
        args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text);
        boolean ok;
        try {
            if (!input.isFocused()) input.performAction(AccessibilityNodeInfo.ACTION_FOCUS);
            ok = input.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args);
        } catch (RuntimeException e) {
            ok = false;
        }
        if (!ok) return "답장을 입력하지 못했어요.";
        if (!sleep(700)) return "■ 멈췄어요 — 답장은 입력창에 넣어 뒀어요.";
        Screen f2 = scanAll();
        int in2 = f2 == null ? -1 : CoachPolicy.roomInput(f2.nodes, room, h);
        int b = in2 < 0 ? -1 : CoachPolicy.sendButton(f2.nodes, in2);
        if (b < 0) return "답장을 입력창에 넣어 뒀어요 — 전송 버튼을 찾지 못해 직접 눌러 주세요.";
        AccessibilityNodeInfo n = f2.refs.get(b);
        AccessibilityNodeInfo c = n;
        while (c != null && !c.isClickable()) c = c.getParent();
        boolean done = false;
        try {
            done = c != null && c.performAction(AccessibilityNodeInfo.ACTION_CLICK);
        } catch (RuntimeException ignored) {
            done = false;
        }
        if (!done) {
            Rect r = new Rect();
            n.getBoundsInScreen(r);
            done = tap(r.centerX(), r.centerY());
        }
        if (!done) return "답장을 입력창에 넣어 뒀어요 — 전송은 직접 눌러 주세요.";
        sleep(600);
        return null;
    }

    private List<String> lastDid = new ArrayList<>(); // 1.36 바로 앞 일에서 마지막으로 한 동작들 ('이어서 해 줘'라고 하실 때 PC 에 알려 준다)

    private String lastDeaf = ""; // 1.36 바로 앞 일에서 끝내 안 눌린 단추

    private void runCommand(CoachPolicy.Command cmd) {
        if (planRunning) {
            ui(() -> showRunning("이미 하는 중이에요 — ■ 멈추기를 누른 뒤 다시 시켜 주세요."));
            return;
        }
        planRunning = true;
        planStop = false;
        ui(this::syncFloat); // 1.59 떠 있는 답 창이 바로 비키게
        ui(() -> {
            if (roll != null) roll.pause(false, "");
        });
        String result;
        localNote = null;
        rollWant = null;
        quiet = quietRun = quietEnd = speakEnd = talkSeen = false;
        quick(true);
        final long t0 = System.currentTimeMillis();
        trailFrom = currentPkg();
        trail = cmd.book == null && !cmd.fileWanted && !cmd.kind.startsWith("kakao") && !cmd.confirmRequired && !cmd.goal.isEmpty() && CoachMemo.keepable(cmd.said) ? new ArrayList<>() : null; // 1.35 한 번 한 길을 기억하려고
        try {
            result = loop(cmd);
            if (result.startsWith("✅")) {
                String m = keepRoute(cmd, System.currentTimeMillis() - t0);
                if (!m.isEmpty()) localNote = localNote == null || localNote.isEmpty() ? m : localNote + "\n" + m;
            }
        } catch (RuntimeException e) {
            log("오류", CoachPolicy.errWhere(e));
            result = "⚠ 멈췄어요 (" + e.getClass().getSimpleName() + ")";
        } finally {
            planRunning = false;
            runCmd = null;
            trail = null;
            lastDeaf = "";
            if (deafNode != null && !deafLabel.isEmpty()) for (String x : cmd.think.tried) if (x.startsWith("다함|") && x.endsWith("|" + deafLabel)) lastDeaf = deafLabel;
            deafNode = null;
            lastDid = new ArrayList<>(cmd.did.subList(Math.max(0, cmd.did.size() - 6), cmd.did.size()));
            quick(false);
        }
        if (!cmd.navShown.isEmpty() && !result.startsWith("■")) { // 1.48 PC 와 찾아도 '안내 시작'이 없었거나, 눌렀거나
            boolean on = CoachRoute.driving(cells(appRoot(), new ArrayList<>()));
            result = on ? "✅ " + CoachRoute.to(cmd.nav.to.name) + " 안내를 시작했어요." : cmd.navShown + "\n안내는 화면의 '안내 시작'을 눌러 주세요.";
        }
        String hint = pendingHint;
        pendingHint = null;
        extraHint = null;
        if (hint != null && result.startsWith("✅")) { // 1.14: 찰스님 설명대로 해서 됐으면 그 앱의 요령으로 기억
            String pkg = stuckPkg.isEmpty() ? lastPkg : stuckPkg, lb = stuckPkg.isEmpty() ? lastLabel : stuckLabel;
            addTip(this, pkg, lb, hint);
            result += "\n📘 배웠어요" + (lb.isEmpty() ? "" : " (" + lb + ")") + ": " + hint + " — 다음부터 참고할게요.";
        }
        final boolean stuckNow = cmd.nav == null && CoachPolicy.stuck(result);
        if (stuckNow) {
            stuckGoal = cmd.goal.isEmpty() ? cmd.heard : cmd.goal;
            stuckHeard = cmd.heard.isEmpty() ? stuckGoal : cmd.heard;
            stuckPkg = lastPkg;
            stuckLabel = lastLabel;
            stuckAt = System.currentTimeMillis();
        } else if (result.startsWith("✅")) {
            stuckAt = 0;
        }
        log("끝", result);
        final String end = result;
        final String note = localNote;
        localNote = null;
        final CoachPolicy.Action rolls = result.startsWith("✅") ? rollWant : null;
        rollWant = null;
        final boolean aloud = !planStop && (speakEnd || result.startsWith("✅") && CoachRead.aloud(cmd.said)); // 1.69
        final boolean secret = chatJob || talkSeen || CoachPrivate.inside(cmd.said) || CoachPolicy.talkApp(lastPkg, lastLabel);
        final boolean calm = quietRun, mute = !aloud && quietEnd && !planStop && result.startsWith("✅") && note == null; // 1.68
        quiet = quietRun = quietEnd = speakEnd = false;
        if (rolls != null) endTalk(); // 이어서 듣는 창이 보시는 화면 위에 다시 뜨지 않게
        final String shown = note == null || note.isEmpty() ? end : end + "\n" + note;
        ui(() -> {
            refreshRing();
            if (calm) noWhisper();
            if (mute && rolls == null) {
                hideBalloon();
                return;
            }
            if (rolls != null) {
                hideBalloon();
                startRoll(rolls.times, rolls.seconds);
            } else if (cmd.nav != null && !cmd.nav.asked.isEmpty()) {
                pcCard = new String[]{"route", "🗺 어디로 갈까요?", shown};
                showPcCard();
            } else if (cmd.nav != null) showMessage("🗺 길안내", shown, false);
            else if (stuckNow) showStuck(shown);
            else showMessage(end.startsWith("✅") ? "✅ 끝났어요" : end.startsWith(CoachRead.NOT_FOUND) ? "🔎 못 찾았어요" : "시키기", end.startsWith(CoachRead.NOT_FOUND) ? shown.substring(CoachRead.NOT_FOUND.length()) : shown, false);
        });
        if (aloud && rolls == null && cmd.nav == null) ui(() -> sayAloud(end, secret));
        if (calm && rolls == null) ui(() -> {
            if (balloon != null && balloon.getParent() != null && confirmQ == null && !planRunning) main.postDelayed(autoHide, QUIET_END_MS); // 만지시면 그대로 둔다
        });
        afterTask(cmd.heard, end);
    }

    // 1.55 PC 가 긴 화면을 끝까지 읽는 중 · 마지막 넘기기가 더는 안 넘어감 (맨 아래)
    private volatile boolean reading, atEnd;

    /** 1.55 /plan 에 보낼 칸: 찰스님이 시키신 일이면 문단은 400자까지 (모두 8,000자), 1.57 긴 글을 읽는 일이면 2,000자까지 (모두 16,000자). 쓰는 칸·단추·비밀번호 칸과 대화·메일·전화·금융 화면은 그대로. */
    private JSONArray planNodes(CoachPolicy.Command cmd, Screen s) {
        if (!cmd.explicit || chatJob || !CoachPolicy.mayLong(s.pkg, s.label, s.title, s.nodes)) return s.nodes;
        List<String[]> raw = new ArrayList<>();
        for (AccessibilityNodeInfo n : s.refs) raw.add(n.isPassword() || n.isEditable() ? null : new String[]{str(n.getText()), str(n.getContentDescription())});
        boolean read = cmd.book == null && (reading || CoachRead.job(cmd.said));
        return CoachPolicy.longer(s.nodes, raw, true, read ? CoachPolicy.READ_MAX : CoachPolicy.LONG_MAX, read ? CoachPolicy.READ_TOTAL : CoachPolicy.LONG_TOTAL);
    }

    private String loop(CoachPolicy.Command cmd) {
        reading = atEnd = false;
        runCmd = cmd;
        ui(() -> {
            setRing("run");
            showRunning("▶ " + (cmd.goal.isEmpty() ? "시킨 일" : cmd.goal));
        });
        if (cmd.blocked) return "🔒 금융·결제·인증·비밀번호 앱은 시킬 수 없어요.";
        if (!cmd.say.isEmpty()) progress(cmd.say);
        String fixGoal = null, lastFix = "";
        int fixes = 0;
        for (CoachPolicy.Action a : cmd.initial) {
            String r = exec(a, null, cmd);
            if (r == null) {
                did(cmd, a);
                continue;
            }
            String fb = cmd.goal.isEmpty() ? null : CoachPolicy.recover(r); // 1.26 첫 앱을 못 찾아도 포기하지 않고 다른 길로
            if (fb == null) return r;
            log("길", "못 함 → 까닭을 알려 주고 다른 길로: " + r);
            fixGoal = CoachPolicy.recoverGoal(cmd.goal, fb);
            lastFix = r;
            fixes = 1;
            break;
        }
        if (cmd.nav != null) {
            String r = navigate(cmd);
            if (r != null) return r;
        }
        if (cmd.goal.isEmpty()) return "✅ " + (cmd.say.isEmpty() ? "했어요." : cmd.say);
        tapOnce = false;
        if (cmd.hit != null) {
            String r = replay(cmd);
            if (r != null) return r;
        }
        if (cmd.go != null) {
            String r = goSearch(cmd);
            if (r != null) return r;
            if (cmd.then != null && goShut) { // 1.36
                log("배운", "전에 한 일 — " + cmd.then.acts.size() + "단계 (찾는 말만 다름) 그대로 해 봄");
                cmd.hit = cmd.then;
                r = replay(cmd);
                if (r != null) return r;
            }
        }
        boolean nudge = false, nudged = false;
        java.util.Set<String> softWords = null; // 1.25
        String softSig = "", doneSig = null, manySig = "";
        int soft = 0, many = 0;
        String repSig = "", repGoal = fixGoal; // 1.21 같은 화면에서 같은 동작 되풀이 (찰스님 기록: '네이버 메일 홈페이지' 6번)
        int rep = 0;
        java.util.Set<String> stillWords = null; // 1.28 예약: 했는데도 화면이 그대로인 횟수
        int still = 0, guards = 0, blanks = 0;
        String sitKey = ""; // 1.47 제자리걸음: 화면도 한 일도 그대로인 채 도는 시간
        long sitAt = 0;
        int sits = 0;
        boolean acted = false, hinted = false;
        int turned = 0;
        int slowRead = 0;
        String didSig = ""; // 1.36 지난번에 본 화면 (한 일이 화면을 바꿨는지 PC 에 알리려고)
        String pickNeed = ""; // 1.39 고르는 창에서 막혀 사진으로 묻는 중 (아직 못 고른 것)
        String eyeHelp = "", eyeKey = ""; // 1.38 사진이 필요한 까닭 · 글이 거의 없는 화면을 사진으로 가려 보는 번호
        final java.util.Set<String> eyeTried = new java.util.HashSet<>();
        eye = null;
        eyeAt = null;
        eyeShots = 0;
        eyeSaid = "";
        final long loopAt = System.currentTimeMillis();
        waitFrom = 0;
        waitWhy = "";
        phoneMoves = 0;
        lastTap = null;
        lastBookKey = "";
        final java.util.Set<String> empties = new java.util.HashSet<>();
        int maxSteps = cmd.nav != null ? 3 : cmd.book == null ? CoachPolicy.MAX_STEPS : CoachBook.STEPS; // 1.25 예약은 고를 것이 많다
        for (int step = 1; step <= maxSteps; step++) {
            if (planStop) return "■ 멈췄어요.";
            if (cmd.book != null) calm(700); // 1.35 예약은 폰이 화면을 이어서 보고 있어 따로 쉬지 않는다
            else {
                settle(250, 400, 2500);
                freshen(); // 1.44 (영상 22:24~22:26: 네이버 메일이 떠 있는데 글은 앞의 메뉴 화면 그대로 → 없는 '메일' 자리를 눌러 왓챠 메일이 열림) PC 에 보내기 전에는 늘 새로 읽는다
            }
            Screen s = capture(cmd.kind, true, cmd);
            if (s == null && cmd.book != null && sleep(600)) s = capture(cmd.kind, true, cmd); // 화면이 넘어가는 순간
            if (s == null) return "화면을 읽지 못해 멈췄어요.";
            if (s.own) return "다른 앱 화면에서 시켜 주세요 (예: 쿠팡을 연 뒤 🎙 시키기).";
            if (cmd.book == null && !s.blocked && s.nodes.length() == 0 && empties.add(s.pkg)) { // 1.37 0칸인 화면을 PC 에 묻지 않고 먼저 다시 읽는다
                log("화면", "글이 하나도 안 읽힘 → 다시 읽기 · " + windowLog());
                for (long t0 = System.currentTimeMillis(); System.currentTimeMillis() - t0 < 2500; ) {
                    if (!sleep(150)) return "■ 멈췄어요.";
                    if (System.currentTimeMillis() - t0 > 900 && altRoot == null) otherRoot(s.pkg);
                    Screen e = capture(cmd.kind, true, cmd);
                    if (e == null || e.nodes.length() == 0 && !e.blocked && !e.own) continue;
                    s = e;
                    break;
                }
                if (s.own) return "다른 앱 화면에서 시켜 주세요 (예: 쿠팡을 연 뒤 🎙 시키기).";
            }
            if (CoachKakao.alert(s.pkg, s.label)) { // 1.49 하던 일 위로 재난문자가 뜸 → 읽고 닫으시면 이어서
                if (!alertGone()) return planStop ? "■ 멈췄어요." : "■ 재난문자가 떠 있어 멈췄어요. 닫으신 뒤 '이어서 해 줘'라고 해 주세요.";
                step--;
                continue;
            }
            log("화면", step + "번째: " + (s.label.isEmpty() ? s.pkg : s.label) + (s.blocked ? " (보호 앱)" : " · 제목 '" + CoachPolicy.cut(s.title, 30) + "'"));
            if (s.blocked) {
                String app = s.label.isEmpty() ? s.pkg : s.label;
                String heard = cmd.heard.isEmpty() ? "" : "\n들은 말: “" + cmd.heard + "”";
                if (CoachPolicy.messenger(s.pkg, s.label)) // 1.12: 대화 앱은 말에 앱 이름이나 등록한 별명을 넣으면 된다
                    return "🔒 '" + app + "'은(는) 말에 앱 이름이나 채팅방 별명이 있어야 시킬 수 있어요 (예: '카톡 와이프 채팅방 요약해 줘')." + heard;
                return "🔒 '" + app + "'은(는) 보호하는 앱이라 멈췄어요." + heard;
            }
            lastPkg = s.pkg;
            lastLabel = s.label;
            talkSeen |= CoachPolicy.talkApp(s.pkg, s.label); // 1.69
            if (CoachPolicy.messenger(s.pkg, s.label) || cmd.kind.startsWith("kakao")) { // 1.39
                chatJob = true;
                chatDeep |= cmd.kind.startsWith("kakao");
            } else if (chatJob && !chatDeep && !s.own && !s.pkg.isEmpty() && !s.pkg.equals("com.android.systemui") && !CoachPolicy.talkApp(s.pkg, s.label) && !chatSeen()) { // 1.69
                chatJob = false;
                log("대화", "대화 앱에서 나왔고 대화 내용이 섞이지 않음 → 대화 표시를 뗌");
            }
            if (step == 1 && cmd.book == null && !cmd.fileWanted && !reading && CoachRead.here(cmd.said) && !CoachRead.through(cmd.said) && !(cmd.aim != null && cmd.aim.pkg.equals(s.pkg) && CoachPoint.points(cmd.said))) { // 1.64 손으로 가리키며 물으신 것은 PC 가 그 자리를 본다
                // 1.44 지금 보이는 화면에 대한 물음은 누르지 않고 읽어서 답한다
                String a = readOut(cmd, s);
                if (a != null) return a;
            }
            if (reading && !atEnd) for (long t0 = System.currentTimeMillis(); ; ) { // 1.55 넘겼는데 글이 늦게 옴 → 맨 아래로 잘못 알리거나 한 쪽을 빠뜨리지 않게
                boolean load = slowRead < 2 && CoachStep.loading(cells(appRoot(), new ArrayList<>()));
                long dt = System.currentTimeMillis() - t0;
                if (!load && !didSig.equals(s.sig) || dt > (load ? 3000 : 1500)) {
                    if (load) slowRead++; // '불러오는 중'이 늘 떠 있는 화면이면 더는 기다리지 않는다
                    break;
                }
                if (!sleep(200)) return "■ 멈췄어요.";
                Screen e = capture(cmd.kind, true, cmd);
                if (e != null && !e.own && !e.blocked && e.pkg.equals(s.pkg) && e.nodes.length() > 0) s = e;
            }
            boolean sameNow = step > 1 && didSig.equals(s.sig), bottom = reading && atEnd && sameNow; // bottom = 맨 아래: 이 화면을 그대로 한 번 더 보내야 PC 가 끝인 줄 안다
            pickNeed = "";
            if (cmd.book != null || cmd.fileWanted && !cmd.fileTried) eye = null;
            else { // 1.38 글자만으로 모자라면 화면 사진도 (예약·파일 정리는 폰이 하는 일이라 찍지 않는다)
                CoachEye.Pic was = eye, base = was != null ? was : idle;
                boolean few = few(s);
                eye = look(cmd, s, s.sig.equals(ghostSig) ? "글이 옛 화면" : CoachEye.want(eyeHelp, sameNow && !bottom, few, s.nodes.length(), step == 1, cmd.said, cmd.hit == null && CoachEye.hidden(cmd.said.isEmpty() ? cmd.goal : cmd.said, s.label, s.nodes, screenSize()[0], screenSize()[1])));
                eyeHelp = "";
                boolean kept = was != null && eye != null && CoachEye.same(was, eye, eyeAt);
                if (sameNow && !bottom && !few && s.nodes.length() >= 6 && base != null && eye != null && !s.sig.equals(ghostSig) && CoachEye.share(base, eye) > 0.12) { // 1.44 새로 읽어도 글은 옛 화면 → 이 글은 믿지 않는다
                    ghostSig = s.sig;
                    log("화면", "화면은 바뀌었는데 글은 옛 화면 그대로 → 사진만 보고 함 (그림 " + Math.round(CoachEye.share(base, eye) * 100) + "% 바뀜) · " + windowLog());
                    kick();
                    sameNow = false;
                }
                if (was != null && eye != null && !kept) sameNow = false; // 글은 그대로여도 그림이 바뀌었다
                if (!few || eye == null) eyeKey = "";
                else if (!kept) eyeKey = "사진" + step;
                eyeAt = null;
                if (planStop) return "■ 멈췄어요.";
            }
            if (sameNow && !cmd.did.isEmpty() && !cmd.did.get(cmd.did.size() - 1).endsWith(CoachPolicy.SAME_AFTER)) cmd.did.add(cmd.did.remove(cmd.did.size() - 1) + CoachPolicy.SAME_AFTER);
            didSig = s.sig;
            if (cmd.book != null && cmd.book.pressed < 2 && !cmd.book.cancel && !cmd.book.mem.ghost) { // 1.28 안내 창 닫기·막힌 화면 풀기는 폰이 먼저 (취소는 cancelStep 이 제 창인지 먼저 본다)
                java.util.Set<String> w0 = CoachPc.words(s.nodes);
                still = acted && stillWords != null && CoachPc.sameScreen(stillWords, w0) ? still + 1 : 0;
                stillWords = w0;
                acted = false;
                if (phonePopup(cmd, s, false) || still >= 2 && unstick(cmd, s)) {
                    if (phoneMoves <= CoachBook.PHONE_MOVES) step--;
                    continue;
                }
            }
            if (cmd.book != null && CoachBook.needBranch(cmd.book)) { // 1.27 같은 이름의 지점이 보이면 고르지 않고 묻는다
                String bg = branchGate(cmd);
                if (bg != null && !bg.isEmpty()) return bg;
                if (bg != null) continue; // 말한 지역과 맞는 곳으로 정함 → 화면을 다시 보고
            }
            if (cmd.book != null) { // 1.28 뻔한 단계(가게·예약·인원·날짜·시간)는 PC 에 묻지 않고 폰이 바로
                String ps = phoneStep(cmd, s);
                int run = 0;
                while (ps != null && ps.isEmpty() && !planStop && ((cmd.book.mem.form || cmd.book.mem.sheet) && cmd.book.pressed == 0 && run < 60 || cmd.book.cancel && run < 240) && phoneMoves <= CoachBook.PHONE_MOVES) {
                    run++;
                    ps = phoneStep(cmd, s); // 1.35 신청서 안에서는(1.36 고르는 창에서도, 취소는 내내) PC 에 보낼 화면을 따로 읽지 않고 이어서
                }
                if (ps != null && ps.isEmpty() && cmd.book.pressed == 0 && !planStop) { // 1.47 (기록 00:12:27~59: 아무것도 누르지 않고 57번 맴돎) 어떤 까닭이든 같은 화면에서 12초 넘게 한 일이 없으면 다른 방법으로
                    String k = s.sig + "|" + phoneMoves;
                    if (!k.equals(sitKey)) {
                        sitKey = k;
                        sitAt = System.currentTimeMillis();
                    } else if (System.currentTimeMillis() - sitAt > 12_000) {
                        sitAt = System.currentTimeMillis();
                        log("화면", "같은 화면에서 12초째 나아가지 못함 (" + (sits + 1) + "번째) → " + (sits < 2 ? "화면을 보고 판단" : "여기서는 그만") + " · " + windowLog());
                        kick();
                        if (++sits > 2) {
                            cmd.book.own = true;
                            return "❓ 예약불가: 예약 화면에서 더 나아가지 못함";
                        }
                        ps = null;
                        run = 0;
                    }
                }
                if (ps == null && run > 0) { // 화면을 새로 읽고 다시
                    if (phoneMoves <= CoachBook.PHONE_MOVES) step--;
                    continue;
                }
                if (ps != null && !ps.isEmpty()) return ps;
                if (ps != null) {
                    if (phoneMoves <= CoachBook.PHONE_MOVES) step--;
                    continue;
                }
                if (formStuck) { // 1.32 (기록 00:11:51~00:14:10) 고르는 창에서 PC 는 '검색어 입력'·'닫기'·'오늘'만 되풀이했다
                    formStuck = false;
                    String need = CoachStep.need(cmd.book, cmd.book.mem);
                    if (cmd.book.mem.unread && !cmd.book.mem.time && eyeTried.add("고르는 창" + s.pkg + s.sig)) eye = look(cmd, s, "시간표가 글로 안 읽힘"); // 1.45 글로 묻는 15초를 건너뛴다
                    String h = eye != null ? null : cmd.book.mem.title.isEmpty() ? selfHelp(cmd, s, need) : null; // 자리·메뉴가 여럿이면 AI 가 고르지 않고 찰스님께 묻는다
                    if (h == null && cmd.book.mem.title.isEmpty() && eyeTried.add("고르는 창" + s.pkg + s.sig)) eye = look(cmd, s, "고르는 창에서 막힘"); // 1.39 포기하기 전에 눈으로 한 번
                    if (h == null && eye == null) return CoachBook.CHOOSE_END + need;
                    if (h != null && !h.isEmpty()) return h;
                    if (h != null) continue;
                    pickNeed = need;
                }
            }
            if (cmd.book != null && eye == null && !(few(s) && (cmd.book.cancel || cmd.book.mem.form || cmd.book.mem.time))) // 1.39 폰이 모르는 예약 화면은 사진도. 안 읽히는 신청서·예약 내역은 이름·전화번호가 있을 수 있어 찍지 않는다
            {
                CoachEye.Pic was = eyeGhost;
                eye = look(cmd, s, "폰이 모르는 예약 화면");
                if (cmd.book.mem.ghost) { // 1.44
                    if (eye == null) return "예약 창의 글이 안 읽히고 화면 사진도 쓸 수 없었어요.";
                    if (cmd.book.pressed > 0) {
                        eye = eyeGhost = null;
                        return "승인하신 단추를 눌렀는데 이 화면의 글이 안 읽혀 예약이 됐는지는 확인하지 못했어요.";
                    }
                    if (cmd.book.mem.gTime && was != null && CoachEye.share(was, eye) > 0.4) { // 시간을 고르자 화면이 넘어감 = 이름·전화번호가 있는 신청서일 수 있다 → 이 사진은 보내지 않고 버린다
                        eye = eyeGhost = null;
                        log("사진", "시간을 고른 뒤 화면이 넘어감 → 신청서일 수 있어 사진을 보내지 않음");
                        return ghostForm(cmd.book);
                    }
                    eyeGhost = eye;
                }
            }
            if (cmd.fileWanted && !cmd.fileTried) { // 1.15 파일 목록 화면이면 폰 안에서 끝까지 (옛 버전 APK·복사본)
                String fr = fileCleanup(cmd);
                if (fr != null) return fr;
                if (cmd.fileTried) continue; // 삭제 버튼을 못 찾아 목표를 바꿈 → 화면을 다시 보고 계획
            }
            JSONObject body = new JSONObject();
            final JSONArray sent = planNodes(cmd, s);
            try {
                JSONArray learned = CoachPolicy.learnedFor(s.pkg, tips(this), recipes(this)); // 1.14 배운 것 (이 앱 것만)
                String xh = extraHint;
                if (xh != null && !xh.isEmpty()) {
                    JSONArray l2 = new JSONArray().put(xh);
                    for (int k = 0; k < learned.length() && l2.length() < 8; k++) l2.put(learned.optString(k));
                    learned = l2;
                }
                List<String> own = new ArrayList<>(); // 1.26 찰스님 말 그대로 (앞 부탁에 되물은 답인지도)
                if (!cmd.said.isEmpty()) {
                    String[] last = null;
                    synchronized (history) {
                        if (!history.isEmpty() && cmd.askedBefore) last = history.getLast();
                    }
                    if (last != null && last.length > 2 && last[1].startsWith("❓")) chatJob = chatDeep = true; // 대화 앱 일에서 되물은 것에 답하시는 중
                    own.addAll(CoachPolicy.saidLines(cmd.said, last == null ? "" : last[0], last == null ? "" : last[1]));
                }
                own.addAll(cmd.notes); // 1.27 방금 끝낸 일 (지운 파일을 또 지우려 하지 않게)
                String line = cmd.book != null ? "" : CoachPolicy.didLine(cmd.did); // 1.36 PC 는 앞에서 무엇을 했는지 모른다 (처음 하는 일에서 같은 자리를 맴돌던 까닭)
                if (!line.isEmpty()) own.add(line);
                if (cmd.book != null && cmd.book.mem.ghost) own.add(CoachStep.eyeNeed(cmd.book, cmd.book.mem)); // 1.44
                if (cmd.book == null && eye != null && s.sig.equals(ghostSig)) own.add("이 앱은 화면이 바뀌어도 글이 옛 화면으로 읽혀 UI 목록을 뺐다. 사진만 보고 판단.");
                if (cmd.book == null && CoachRead.wants(cmd.said)) own.add("알려 달라는 일이면 done 의 summary 와 say 를 150자 안에서 끝맺기 (180자에서 잘린다). 목록을 옮겨 적지 말고 중요한 것부터.");
                if (!pickNeed.isEmpty()) own.add("지금 고르는 창에서 막힘: " + CoachPolicy.cut(pickNeed, 120) + " 사진에서 그것을 찾아 누를 자리 하나만. 닫기·뒤로·검색은 하지 말기.");
                if (cmd.book != null) own.addAll(CoachBook.rules(cmd.book)); // 1.25 예약 규칙 (날짜·시간·인원 그대로, 안 되면 '예약불가: …', 결제·로그인은 멈춤)
                if (!own.isEmpty()) {
                    JSONArray l3 = new JSONArray();
                    for (String b : own) l3.put(b);
                    for (int k = 0; k < learned.length() && l3.length() < 8; k++) l3.put(learned.optString(k));
                    learned = l3;
                }
                body.put("goal", nudge ? CoachPolicy.needActions(cmd.goal) : repGoal != null ? repGoal : cmd.goal).put("package", s.pkg).put("app_name", s.label).put("screen_title", s.title)
                        .put("nodes", eye != null && s.sig.equals(ghostSig) ? new JSONArray() : sent).put("step", Math.min(step, 9)).put("explicit_command", true).put("history", historyJson())
                        .put("learned", learned);
                if (CoachPolicy.chatRead && CoachPolicy.isKakao(s.pkg)) body.put("user_allowed", "kakao_read");
                if (!cmd.kind.isEmpty()) body.put("kind", cmd.kind);
                if (step == 1 && cmd.aim != null && cmd.aim.pkg.equals(s.pkg)) body.put("pointed", cmd.aim.json()); // 1.64 '이거'가 무엇인지 (첫 걸음에만, 가리키신 그 앱일 때만)
                if (nudge) body.put("need_actions", true);
                JSONArray can = new JSONArray(); // 1.71 이 판이 할 수 있는 것
                if (cmd.book == null && android.os.Build.VERSION.SDK_INT >= 26) can.put("auto_scroll"); // 1.68
                body.put("can", can.put("nodes_v2").put("type_confirm"));
                body.put(CoachPrivate.MARK, chatJob);
                if (eye != null) body.put("screenshot_b64", eye.b64).put("screen_w", eye.W).put("screen_h", eye.H);
            } catch (Exception ignored) {
                // 넣을 수 없는 값 없음
            }
            if (cmd.book != null && cmd.book.cancel && cmd.book.plans++ >= 6) return "여러 번 해 봤지만 취소 화면을 끝까지 가지 못했어요."; // 1.36
            List<CoachStep.Cell> sawCells = cmd.book != null ? null : seen(new ArrayList<>()); // 1.36 이 계획을 물을 때의 화면
            if (cmd.book != null && !cmd.book.cancel && !CoachBook.brand(cmd.book).isEmpty() && cmd.book.pressed == 0 && (cmd.book.plans++ >= (cmd.book.mem.ghost ? 9 : 3) || System.currentTimeMillis() - loopAt > 100_000)) { // 1.44 사진으로 보는 창은 날짜·인원·시간·다음까지 여러 번 물어야 끝난다 (전에는 '2명'까지 누르고 3번에 걸려 캐치테이블로 넘어갔다)
                log("길", "이 앱에서는 더 헤매지 않음 (PC 에 " + (cmd.book.plans - 1) + "번 물음, " + (System.currentTimeMillis() - loopAt) / 1000 + "초)"); // 1.35 (기록 08:52~08:56: PC 에 14번 묻고 4분을 헤맴)
                return "여러 번 해 봤지만 예약 화면을 끝까지 가지 못했어요.";
            }
            long askAt = System.currentTimeMillis();
            idle = null;
            final String nowPkg = s.pkg;
            if (cmd.book == null && eye == null && !s.own && !s.blocked && android.os.Build.VERSION.SDK_INT >= 34 && !CoachPolicy.messenger(s.pkg, s.label) && eyeNo(s).isEmpty()) new Thread(() -> { // 1.44 답을 기다리는 동안 지금 모습을 폰 안에만 담아 둔다 (보내지 않음) — 누른 뒤 화면이 정말 바뀌었는지 견줄 것
                CoachEye.Pic p = shot(nowPkg);
                if (p.ok()) idle = p;
            }).start();
            CoachApi.Res r = postRetry("/api/mobile_coach/plan", body, 45_000);
            String took = (System.currentTimeMillis() - askAt) / 100 / 10.0 + "초"; // 1.36 PC 답이 느린지 기록에서 보이게
            if (planStop) return "■ 멈췄어요.";
            if (r.code == 401) return "🔑 로그인이 필요해요 — '자비스 코치' 앱을 열어 로그인해 주세요.";
            if (r.shut) {
                log("대화", "대화 내용이라 보내지 않음 — " + (chatBroke(this).isEmpty() ? "PC 의 확인을 기다림" : "PC 가 바깥 AI 를 씀"));
                return "🔒 " + r.why;
            }
            if (!r.ok()) {
                log("PC", "계획 실패 " + took + " (" + r.code + " " + r.why + ")");
                if (cmd.book == null && CoachRead.through(cmd.said) && CoachRead.wants(cmd.said)) { // 1.55 끝까지 읽기를 못 하면 전처럼 폰이 읽은 데까지
                    String a = readOut(cmd, s);
                    if (a != null) return a;
                }
                return "코치 서버에 닿지 못했어요 (" + r.why + ").";
            }
            JSONObject o = r.body;
            StringBuilder la = new StringBuilder();
            for (CoachPolicy.Action a : CoachPolicy.actions(o.optJSONArray("actions"))) la.append(la.length() == 0 ? "" : ", ").append(CoachPolicy.logAction(a));
            String from = CoachPolicy.cut(o.optString("source", ""), 16);
            log("PC", "계획 " + took + (from.isEmpty() ? "" : "·" + from) + (nudge ? "(동작으로 다시)" : "") + (repGoal != null ? "(다른 방법으로)" : "") + ": " + (la.length() == 0 ? "동작 없음" : la)
                    + (eye == null ? "" : o.optBoolean("used_vision", false) ? " · 사진 봄" : " · 사진은 안 씀")
                    + (o.optBoolean("done", false) ? " · done" : "") + (o.optString("say", "").isEmpty() ? "" : " · 말 '" + CoachPolicy.cut(o.optString("say", ""), 60) + "'"));
            if (chatJob && !chatDeep) chatDeep = !CoachPrivate.leaves(CoachPolicy.actions(o.optJSONArray("actions")), o.optBoolean("done", false)); // 1.69
            if (o.optBoolean("done", false) && Boolean.TRUE.equals(o.opt("speak"))) speakEnd = true; // 1.69
            quietly(cmd.book == null && o.optBoolean("quiet", false), o.optBoolean("done", false)); // 1.68
            String noAnswer = CoachPolicy.noAnswer(o); // 1.36 모델이 답하지 못함 — 잠깐 그런 것이 많아, 오래 걸리는 스스로 판단 전에 바로 한 번만 다시 묻는다
            if (!noAnswer.isEmpty()) {
                boolean stop = noAnswer.startsWith("no_model_warming") || noAnswer.startsWith("no_model_private") && blanks > 0; // 1.49 (기록 14:26~14:28 25초씩 네 번을 되풀이해 물음)
                log("PC", "모델이 답을 못 함 (" + noAnswer + ")" + (stop ? " → 여기서 멈추고 알려 드림" : blanks == 0 ? " → 바로 한 번 더" : ""));
                if (stop) return CoachKakao.noModel(noAnswer);
                if (blanks++ == 0) {
                    if (cmd.book != null && cmd.book.plans > 0) cmd.book.plans--;
                    if (!sleep(500)) return "■ 멈췄어요.";
                    step--;
                    continue;
                }
            } else blanks = 0;
            String sigNow = s.sig + eyeKey + "|" + la;
            // 1.25: 숫자·시간만 저절로 바뀌는 화면('2분 24초 작업 중')도 비슷한 화면으로 세어 두 번째는 손가락으로 (전에는 매번 새 화면으로 보아 안 켜졌다).
            // 멈추기·다른 방법(rep)은 예전처럼 똑같은 화면일 때만 — '인원 +'를 여러 번 누르는 일은 그대로 된다.
            java.util.Set<String> wordsNow = CoachPc.words(s.nodes);
            String softNow = s.pkg + "|" + la;
            boolean repeat = softNow.equals(softSig); // 바로 앞과 같은 동작인지
            soft = la.length() > 0 && softNow.equals(softSig) && softWords != null && (CoachPc.sameScreen(softWords, wordsNow) || still0()) ? soft + 1 : 1; // 1.36 광고 글만 저절로 바뀌는 화면도 같은 화면
            softSig = softNow;
            softWords = wordsNow;
            if (la.length() > 0 && !o.optBoolean("done", false) && sigNow.equals(repSig)) rep++;
            else {
                rep = 1;
                repSig = sigNow;
                if (la.length() > 0) repGoal = null;
            }
            if (quiet && la.toString().startsWith("scroll")) { // 1.68 PC 가 이어서 내리는 중: 글 없는 그림 화면이라 똑같아 보여도 되풀이로 세지 않는다 (끝은 PC 가 정한다)
                rep = soft = 1;
            }
            if (rep >= 4) {
                String h = selfHelp(cmd, s, "같은 동작을 되풀이해도 화면이 안 바뀜");
                if (h != null && !h.isEmpty()) return h;
                if (h != null) {
                    rep = 0;
                    repSig = "";
                    repGoal = null;
                    continue;
                }
                if (pressHelp(cmd)) { // 1.36
                    rep = soft = 0;
                    repSig = softSig = "";
                    repGoal = null;
                    doneSig = null;
                    continue;
                }
                if (planStop) return "■ 멈췄어요.";
            }
            many = la.length() > 0 && softNow.equals(manySig) && stays() ? many + 1 : 1; // 다른 화면으로 넘어가지 않으면서 똑같은 동작이 이어진 수 ('다음'으로 쪽을 넘기는 것은 세지 않는다)
            manySig = softNow;
            if (cmd.book == null && many == CoachPolicy.MANY && rep < 3 && !la.toString().startsWith("scroll")) { // 1.36 글 하나만 바뀌는 단추를 스무 번 누르던 것 → 한 번 되묻고, 그래도 이어지면 멈춘다
                repGoal = CoachPolicy.manyHint(cmd.goal, la.toString(), many - 1);
                log("길", "같은 동작 " + (many - 1) + "번 → 원하는 만큼 됐는지 다시 물음");
                continue;
            }
            if (cmd.book == null && Math.max(soft, la.toString().startsWith("scroll") ? 0 : many) >= CoachPolicy.TOO_MANY) return "같은 동작(" + CoachPolicy.cut(CoachPolicy.didText(CoachPolicy.actions(o.optJSONArray("actions")).get(0)), 40) + ")을 " + (Math.max(soft, many) - 1) + "번 했는데 끝나지 않아 멈췄어요. 지금 화면을 봐 주세요.";
            if (rep >= 4) return "같은 화면에서 같은 동작('" + CoachPolicy.cut(la.toString(), 40) + "')을 되풀이해도 바뀌지 않아 멈췄어요 — "
                    + "📘 학습시키기로 한 번 보여 주시면 다음엔 그대로 해요.";
            if (rep == 3) { // 세 번째는 하지 않고 다른 방법을 부탁
                repGoal = CoachPolicy.repeatHint(cmd.goal, la.toString(), 2);
                log("길", "같은 동작 되풀이 → 다른 방법을 부탁");
                eyeHelp = "같은 동작이 안 먹음";
                continue;
            }
            eyeTold = eye != null && o.optBoolean("used_vision", false);
            boolean finger = rep == 2 || soft == 2 || (doneSig != null && doneSig.contentEquals(la));
            tapOnce = finger; // 두 번째는 진짜 손가락으로 (웹 화면 링크는 접근성 누르기가 '됨'이어도 안 넘어갈 때가 있다)
            if (o.optBoolean("private", false) || o.optBoolean("blocked", false)) {
                return CoachPolicy.messenger(s.pkg, s.label) ? "🔒 PC 자비스가 이 대화 앱 화면을 아직 막고 있어요 — 풀어 달라고 부탁해 뒀어요."
                        : "🔒 보호하는 화면이라 멈췄어요.";
            }
            String say = CoachPolicy.korean(o.optString("say", ""));
            if (!o.optBoolean("ok", true) && noAnswer.isEmpty()) return say.isEmpty() ? "이 일은 할 수 없다고 해요." : say;
            if (!say.isEmpty() && noAnswer.isEmpty()) progress(say);
            List<CoachPolicy.Action> acts = CoachPolicy.actions(o.optJSONArray("actions"));
            for (CoachPolicy.Action a : acts) CoachPolicy.shortTarget(a, s.nodes, sent);
            if (cmd.book == null && CoachRead.going(say) && !acts.isEmpty() && "scroll".equals(acts.get(0).type)) { // 1.55
                if (!reading) log("길", "PC가 끝까지 읽는 중 → 넘기는 대로 따라감");
                reading = true;
                if (maxSteps < CoachPolicy.MAX_STEPS + 12) maxSteps++; // 넘기며 읽은 것은 걸음으로 세지 않는다
            }
            if (!pickNeed.isEmpty() && (acts.isEmpty() || !acts.get(0).type.matches("click|scroll|wait") || CoachStep.undoes(acts.get(0).targetText))) { // 1.32 에서 본 것: 고르는 창에서 PC 는 '닫기'·'검색'으로 되돌리려 한다
                log("길", "사진으로도 고를 것을 못 찾음 → 여기까지");
                return CoachBook.CHOOSE_END + pickNeed;
            }
            if (cmd.book == null && turned < 3 && !acts.isEmpty() && !acts.get(0).type.matches("open_app|home|wait|done")) { // 1.36 답을 기다리는 사이 앞의 누르기가 늦게 먹혀 화면이 넘어감 → 옛 화면의 계획으로 새 화면을 누르지 않는다
                List<CoachStep.Cell> now = cells(appRoot(), new ArrayList<>());
                if (!now.isEmpty() && CoachThink.effect(sawCells, now, null) == 2 && (repeat || !stillThere(acts.get(0), s))) {
                    turned++;
                    step--;
                    tapOnce = false;
                    log("길", "답을 기다리는 사이 화면이 넘어감 → 새 화면을 보고 다시");
                    continue;
                }
            }
            if (cmd.book == null && !reading && (step > 1 || CoachRead.through(cmd.said) && o.optBoolean("done", false)) && CoachRead.wants(cmd.said) && (o.optBoolean("done", false) || !acts.isEmpty() && "scroll".equals(acts.get(0).type)) && (acts.isEmpty() || acts.get(0).type.matches("scroll|done"))) { // 1.44 목록에 닿았으면 폰이 화면의 글을 모아 한 번에 묻는다
                String a = readOut(cmd, s);
                if (a != null) return a;
            }
            boolean again = false;
            Screen onto = s; // 1.36 마지막 동작을 한 화면
            for (CoachPolicy.Action a : acts) {
                if (planStop) return "■ 멈췄어요.";
                if ("ask_user".equals(a.type) && guards < 3 && CoachPolicy.stuckAsk(a.text + " " + a.reason)) { // 1.28 (찰스님 캡처) PC 의 '되풀이 막기' → 폰이 다른 방법으로 눌러 보고 계속
                    guards++;
                    log("길", "PC가 '화면이 안 바뀐다'고 멈추려 함 → 폰이 다른 방법으로 (" + guards + ")");
                    if (deafNode == null && cmd.book == null && !cmd.deaf.isEmpty()) recallDeaf(cmd.deaf); // 1.36 '이어서 해 줘'인데 앞에서 안 눌리던 단추가 그대로
                    if (!allTried(cmd, s) && otherWay(cmd, s) || unstick(cmd, s) || moreWays(cmd, "")) {
                        repGoal = null;
                        rep = 0;
                        again = true;
                        break;
                    }
                    if (planStop) return "■ 멈췄어요.";
                    if (cmd.book == null && !hinted && deafNode != null && !deafLabel.isEmpty()) { // 1.36 폰의 방법이 다 안 되면, 그 단추 말고 다른 길이 있는지 PC 에 한 번 더 묻고
                        hinted = again = true;
                        rep = 0;
                        repGoal = CoachPolicy.repeatHint(cmd.goal, "click " + CoachPolicy.cut(deafLabel, 40), 2);
                        log("길", "그 단추 말고 다른 길을 부탁");
                        break;
                    }
                    if (pressHelp(cmd)) { // 그래도 없으면 한 번 눌러 달라고 하고 이어서
                        repGoal = null;
                        rep = 0;
                        again = true;
                        break;
                    }
                    if (planStop) return "■ 멈췄어요.";
                    if (cmd.book == null && allTried(cmd, s)) return wornText(); // 어느 단추인지 이름을 넣어 알린다
                }
                if ("ask_user".equals(a.type) && cmd.book == null && eye == null && CoachThink.stuck(a.text + " " + a.reason) && eyeTried.add(s.pkg + s.sig) && eyeNo(s).isEmpty()) { // 1.38
                    log("길", "글자만으로는 못 찾겠다고 함 → 화면 사진을 같이 보내 한 번 더");
                    eyeHelp = "PC가 못 찾겠다고 함";
                    again = true;
                    break;
                }
                if (cmd.book == null && "click".equals(a.type) && !a.vision && worn(cmd, s, a)) { // 1.36 폰의 방법이 다 안 된 그 단추를 또 누르라고 함 (화면 글이 저절로 바뀌면 PC 의 되풀이 막기가 안 걸린다)
                    if (!hinted) {
                        hinted = true;
                        repGoal = CoachPolicy.repeatHint(cmd.goal, "click " + CoachPolicy.cut(deafName, 40), 2);
                        log("길", "그 단추 말고 다른 길을 부탁");
                    } else if (pressHelp(cmd)) repGoal = null;
                    else return planStop ? "■ 멈췄어요." : wornText();
                    rep = 0;
                    again = true;
                    break;
                }
                if (cmd.book != null && cmd.book.mem.ghost) { // 1.44 사진으로 고를 때: 다른 날짜·시간·인원, 닫기는 누르지 않는다
                    String bad = "click".equals(a.type) ? CoachStep.eyeWrong(cmd.book, a.targetText) : a.type.matches("back|home|open_app") ? a.type : "";
                    if (bad.isEmpty() && "click".equals(a.type) && (CoachStep.undoes(a.targetText) || !a.vision)) bad = "'" + CoachPolicy.cut(a.targetText, 20) + "'";
                    if (!bad.isEmpty()) {
                        log("길", "사진으로 고르는 중 — " + bad + "은(는) 부탁하신 것이 아니라 누르지 않음");
                        if (cmd.book.mem.gBad++ >= 2) return CoachBook.CHOOSE_END + CoachStep.eyeLeft(cmd.book, cmd.book.mem);
                        again = true;
                        break;
                    }
                }
                acted = true;
                Screen on = s;
                if (a.at > 0 && !"wait".equals(a.type) && !"done".equals(a.type) && !"ask_user".equals(a.type)) { // 1.36 한 답의 둘째 동작부터: 앞 동작으로 화면이 바뀌었다
                    if (cmd.book != null) { // 예약은 한 번에 하나만 하고 화면을 다시 본다
                        again = true;
                        break;
                    }
                    on = follow(a, s, cmd);
                    if (planStop) return "■ 멈췄어요.";
                    if (on == null) {
                        log("길", CoachPolicy.logAction(a) + " — 앞 동작으로 바뀐 화면에 그 칸이 없음 → 다시 보고 정함");
                        again = true;
                        break;
                    }
                }
                onto = on;
                atEnd = false;
                String res = exec(a, on, cmd);
                if (res == null) did(cmd, a);
                if (res == null && cmd.book != null && cmd.book.mem.ghost && "click".equals(a.type)) { // 1.44
                    CoachStep.eyeDid(cmd.book, cmd.book.mem, a.targetText);
                    if (!sleep(500)) return "■ 멈췄어요.";
                }
                if (res != null) {
                    log("동작", CoachPolicy.logAction(a) + " → " + res);
                    String fb = CoachPolicy.recover(res); // 1.26 한 번 못 찾았다고 끝내지 않는다 (같은 실패가 이어지거나 세 번이면 멈춤)
                    if (fb == null || step >= maxSteps) return res;
                    if (fixes >= 3 || res.equals(lastFix)) {
                        String h = selfHelp(cmd, s, fb);
                        if (h == null) return res;
                        if (!h.isEmpty()) return h;
                        lastFix = "";
                        repGoal = null;
                        again = true;
                        break;
                    }
                    fixes++;
                    lastFix = res;
                    repGoal = CoachPolicy.recoverGoal(cmd.goal, fb);
                    log("길", "까닭을 알려 주고 다른 길로 (" + fixes + ")");
                    eyeHelp = "그 칸을 못 찾음";
                    again = true;
                    break;
                }
            }
            tapOnce = false;
            if (again) {
                nudge = false;
                continue;
            }
            lastFix = "";
            boolean told = o.optBoolean("done", false) && acts.isEmpty() && noAnswer.isEmpty() && cmd.book == null && cmd.nav == null; // 1.57 PC 가 다 보고 한 마지막 답 (found: 물으신 것을 찾았는지)
            boolean none = told && (o.has("found") ? !o.optBoolean("found", true) : (reading || CoachRead.job(cmd.said)) && CoachRead.none(say));
            boolean lost = !(told && o.has("found")) && acts.isEmpty() && (!noAnswer.isEmpty() || !(reading && o.optBoolean("done", false)) && CoachThink.stuck(say)); // 1.55 끝까지 읽고 한 답의 '어려워요'는 못 했다는 말이 아니다 · 1.30 '못 찾겠다' = 끝난 게 아니라 막힌 것
            if (lost && !noAnswer.isEmpty() && cmd.book == null && CoachRead.through(cmd.said) && CoachRead.wants(cmd.said)) { // 1.55
                String a = readOut(cmd, s);
                if (a != null) return a;
            }
            if (lost && !cmd.fileStuck.isEmpty()) return "⚠ " + cmd.fileStuck; // 고른 파일은 그대로 두고 멈춘다
            if (lost && cmd.book == null && eye == null && step < maxSteps && eyeTried.add(s.pkg + s.sig) && eyeNo(s).isEmpty()) { // 1.38 오래 걸리는 스스로 판단 전에 사진으로 한 번
                log("길", "글자만으로는 못 찾겠다고 함 → 화면 사진을 같이 보내 한 번 더");
                eyeHelp = "PC가 못 찾겠다고 함";
                nudge = false;
                repGoal = null;
                continue;
            }
            if (lost && cmd.nav != null) return "⚠ 안내 시작 단추를 못 찾음"; // 1.48 길은 이미 띄워 드렸다 → 오래 붙잡고 있지 않는다
            if (lost || cmd.book != null && o.optBoolean("done", false) && cmd.book.pressed == 0 && !CoachBook.doneScreen(cmd.book, CoachBook.screenText(s.nodes))) {
                log("길", (CoachThink.canned(say) ? "PC가 정해진 말로 답함 (화면을 본 판단이 아님)" : lost ? "PC가 못 하겠다고 함" : "끝이라는데 예약한 증거가 화면에 없음") + " → 스스로 판단");
                String h = step >= maxSteps ? null : selfHelp(cmd, s, say);
                if (h != null && !h.isEmpty()) return h;
                if (h != null) {
                    nudge = false;
                    repGoal = null;
                    continue;
                }
                if (!noAnswer.isEmpty() && cmd.think.did.isEmpty()) return "⚠ PC 자비스의 AI가 지금 답을 못 하고 있어요 — 잠시 뒤 다시 시켜 주세요."; // 1.36
                if (lost) return CoachThink.giveUp(cmd.think, say);
            }
            if (o.optBoolean("done", false)) {
                // 1.25 (찰스님 캡처: ▶ 이대로 해 줘 → 눌렀다는데 그대로): 누르고 '끝'이라면 화면이 정말 바뀌었는지 본다.
                // 그대로면 바로 또 누르지 않고(재생·담기가 두 번 될 수 있다) PC 가 화면을 다시 보게 한다 — 이미 됐으면 끝, 또 같은 누르기면 그때 손가락으로.
                CoachPolicy.Action lastA = acts.isEmpty() ? null : acts.get(acts.size() - 1);
                if (lastA != null && lastA.vision && eye != null && doneSig == null && step < maxSteps) { // 1.38 사진으로 찾아 눌렀으면 사진으로 확인
                    if (!sleep(500)) return "■ 멈췄어요.";
                    CoachEye.Pic now = shot(s.pkg);
                    if (now.ok() && CoachEye.same(eye, now, eyeAt)) {
                        log("동작", "사진으로 찾아 눌렀는데 화면이 그대로 → PC가 다시 보고 판단");
                        doneSig = la.toString();
                        repGoal = CoachPc.unmoved(cmd.goal, lastA.targetText);
                        eyeHelp = "방금 누른 것이 안 먹음";
                        continue;
                    }
                }
                if (lastA != null && "click".equals(lastA.type) && clickPlain) {
                    boolean mv = moved(onto, onto == s ? wordsNow : CoachPc.words(onto.nodes), cmd);
                    if (mv && finger) learnTap(s.pkg);
                    if (!mv && doneSig == null && step < maxSteps) {
                        log("동작", "눌렀는데 화면이 그대로 → PC가 다시 보고 판단");
                        doneSig = la.toString();
                        repGoal = CoachPc.unmoved(cmd.goal, lastA.targetText);
                        continue;
                    }
                    if (!mv && finger) {
                        log("동작", "손가락으로 눌러도 그대로");
                        if (step < maxSteps && (moreWays(cmd, "") || pressHelp(cmd))) { // 1.36 포기하지 않고
                            rep = soft = 0;
                            repSig = softSig = "";
                            repGoal = null;
                            doneSig = null;
                            nudge = false;
                            continue;
                        }
                        if (planStop) return "■ 멈췄어요.";
                        if (allTried(cmd, s)) return wornText();
                        return "'" + CoachPolicy.cut(lastA.targetText.isEmpty() ? "그 버튼" : lastA.targetText, 40) + "'을(를) 두 가지 방법으로 눌러 봤지만 화면이 바뀌지 않았어요 — "
                                + "📘 학습시키기로 한 번 보여 주시면 다음엔 그대로 해요.";
                    }
                }
                if (!reading && CoachRead.clipped(say)) { // 1.49 (기록 14:03 '이 중 다른 계정이' 에서 끊긴 답) 화면을 폰이 읽어 끝까지 답한다
                    log("PC", "답이 180자에서 잘림 → 화면을 읽고 다시 답하기");
                    String a = readOut(cmd, s);
                    if (a != null) return a;
                    say = CoachRead.whole(say);
                }
                if (none) log("PC", "찾는 것을 못 찾았다는 답 → '끝났어요'라고 하지 않음");
                return none ? CoachRead.NOT_FOUND + (say.isEmpty() ? "찾지 못했어요." : say) : "✅ " + (say.isEmpty() ? "다 했어요." : say);
            }
            if (finger && clickPlain && acts.size() == 1 && "click".equals(acts.get(0).type)) {
                if (moved(s, wordsNow, cmd)) learnTap(s.pkg);
                else if (moreWays(cmd, "")) { // 1.36 PC 에 또 묻기 전에 폰이 다른 방법으로 눌러 본다
                    rep = soft = 0;
                    repSig = softSig = "";
                    repGoal = null;
                    doneSig = null;
                }
            }
            if (acts.isEmpty()) {
                // 1.15 (찰스님 "방법을 알려 주고 멈추면 어떡해 — 진행까지"): 말만 오면 한 번 더 '동작으로' 부탁
                if (!nudged) {
                    nudged = true;
                    nudge = true;
                    continue;
                }
                return say.isEmpty() ? "더 할 일이 없다고 해요." : say;
            }
            nudge = false;
        }
        if (cmd.book != null) return "여러 번 해 봤지만 예약 화면을 끝까지 가지 못했어요.";
        return "스무 번까지 해 봤지만 끝나지 않아 멈췄어요. '이어서 해 줘'라고 하시면 계속할게요.";
    }

    /** 1.44 화면의 글을 세 쪽까지 모아 한 번에 묻고 답을 돌려준다. 읽을 것이 없거나 답이 없으면 null (하던 대로). 대화·파일 앱과 보호하는 앱에서는 하지 않는다. */
    private String readOut(CoachPolicy.Command cmd, Screen s) {
        if (s.blocked || s.own || cmd.read >= 2 || s.pkg.equals(homePkg()) || CoachPolicy.messenger(s.pkg, s.label) || CoachPolicy.fileApp(s.pkg) || s.sig.equals(ghostSig)) return null;
        List<String> lines = new ArrayList<>();
        CoachRead.add(lines, CoachRead.texts(cells(appRoot(), new ArrayList<>())));
        if (!CoachRead.worth(lines)) return null; // 메뉴처럼 짧은 이름뿐인 화면
        cmd.read++;
        progress("📖 화면을 읽는 중…");
        int page = 1, down = 0;
        for (; page < 3 && CoachRead.size(lines) < 1300; page++) {
            String was = lookNowText();
            scroll("down");
            if (!until(was, 60, 900)) break;
            down++;
            freshen();
            if (!s.pkg.equals(currentPkg()) || CoachRead.add(lines, CoachRead.texts(cells(appRoot(), new ArrayList<>()))) == 0) break;
        }
        for (; down > 0 && !planStop && s.pkg.equals(currentPkg()); down--) { // 보시던 자리로 되돌려 놓는다
            String was = lookNowText();
            scroll("up");
            until(was, 60, 600);
        }
        if (planStop) return "■ 멈췄어요.";
        long t0 = System.currentTimeMillis();
        CoachApi.Res a;
        chatDeep |= chatJob;
        try {
            a = net("/api/urlapp/ask", new JSONObject().put("text", CoachRead.prompt(cmd.said, s.label, lines)).put("session", thinkSess).put("tone", "calm").put(CoachPrivate.MARK, chatJob), 45_000);
        } catch (Exception e) {
            return null;
        }
        if (planStop) return "■ 멈췄어요.";
        String t = a.ok() ? CoachRead.answer(a.body.optString("text", "")) : "";
        if (CoachPc.emptyAnswer(t)) t = "";
        log("PC", "화면 읽고 답하기: 글 " + lines.size() + "줄 · " + page + "쪽 · " + (t.isEmpty() ? "답 없음 (" + (a.ok() ? "화면에 없음" : a.code + " " + a.why) + ")" : "답 받음") + " " + (System.currentTimeMillis() - t0) / 100 / 10.0 + "초");
        return t.isEmpty() ? null : (CoachRead.job(cmd.said) && CoachRead.none(t) ? CoachRead.NOT_FOUND : "✅ ") + t;
    }

    /** 1.36 한 동작을 '지금까지 한 일'에 적는다. 대화·파일 앱에서 누른 것은 적지 않는다 (이름이 들어 있다). */
    private void did(CoachPolicy.Command cmd, CoachPolicy.Action a) {
        String t = cmd.book != null || CoachPolicy.messenger(lastPkg, lastLabel) || CoachPolicy.fileApp(lastPkg) ? "" : CoachPolicy.didText(a);
        if (!t.isEmpty()) cmd.did.add(t);
    }

    /** 1.36 답을 기다리는 사이 화면이 더 불러와졌어도(유튜브·네이버) 누르라는 칸이 같은 글로 제자리에 있는지 — 그러면 다시 묻지 않는다. */
    private boolean stillThere(CoachPolicy.Action a, Screen s) {
        if (!a.type.matches("click|long_click|type_text")) return false;
        Integer i = a.targetId.isEmpty() ? null : s.index.get(a.targetId);
        for (int k = 0; i == null && !a.targetText.isEmpty() && k < s.nodes.length(); k++) { // 번호 없이 글만 온 답
            JSONObject x = s.nodes.optJSONObject(k);
            if (x == null || !a.targetText.equals(x.optString("text", "")) && !a.targetText.equals(x.optString("desc", ""))) continue;
            for (int q = k + 1; q < s.nodes.length(); q++) if (s.nodes.optJSONObject(q) != null && a.targetText.equals(s.nodes.optJSONObject(q).optString("text", ""))) return false; // 같은 글이 또 있으면 어느 것인지 모름
            i = k;
        }
        JSONObject o = i == null ? null : s.nodes.optJSONObject(i);
        JSONArray b = o == null ? null : o.optJSONArray("bounds");
        if (b == null) return false;
        AccessibilityNodeInfo n = s.refs.get(i);
        Rect r = new Rect();
        try {
            if (!n.refresh() || !shown(n)) return false; // 목록은 같은 칸을 다른 글로 다시 쓰기도 한다 → 글과 자리를 함께 본다
            n.getBoundsInScreen(r);
        } catch (RuntimeException e) {
            return false;
        }
        String t = o.optString("text", ""), d = o.optString("desc", "");
        if (t.isEmpty() && d.isEmpty() && !n.isEditable()) return false;
        return CoachPolicy.cut(str(n.getText()).trim(), 20).startsWith(CoachPolicy.cut(t.trim(), 12)) && CoachPolicy.cut(str(n.getContentDescription()).trim(), 20).startsWith(CoachPolicy.cut(d.trim(), 12))
                && Math.abs(r.centerY() - (b.optInt(1) + b.optInt(3)) / 2) < dp(20) && Math.abs(r.centerX() - (b.optInt(0) + b.optInt(2)) / 2) < dp(20);
    }

    /**
     * 1.36 PC 가 한 번에 보낸 동작들의 둘째부터: 앞 동작으로 바뀐 지금 화면에서 그 칸을 글로 다시 찾는다 (1.8초까지). 못 찾으면 null.
     * 그 답을 만들 때의 자리·차례 번호는 쓰지 않는다 — 다른 단추가 거기 와 있을 수 있다.
     */
    private Screen follow(CoachPolicy.Action a, Screen s, CoachPolicy.Command cmd) {
        boolean click = a.type.endsWith("click");
        if (click && a.targetText.isEmpty()) {
            Integer i = s.index.get(a.targetId);
            JSONObject o = i == null ? null : s.nodes.optJSONObject(i);
            if (o != null) a.targetText = CoachPolicy.cut(o.optString("text", "").isEmpty() ? o.optString("desc", "") : o.optString("text", ""), 120);
        }
        a.bounds = null;
        if (a.targetId.matches("n\\d+(#\\d+)?") || a.targetId.contains("#") || click && !a.targetText.isEmpty()) a.targetId = "";
        long t0 = System.currentTimeMillis();
        while (!planStop) {
            Screen now = capture(cmd.kind, true, cmd);
            if (now != null && (now.own || now.blocked)) return null;
            if (now != null && !click) return now;
            if (now != null) {
                AccessibilityNodeInfo n = find(a, now);
                if (n != null) {
                    pressTarget = n;
                    return now;
                }
            }
            if (System.currentTimeMillis() - t0 > 1800 || !sleep(POLL_MS)) break;
        }
        return null;
    }

    /** 동작 하나. 계속하면 null, 멈추면 마지막 글. */
    private String exec(CoachPolicy.Action a, Screen s, CoachPolicy.Command cmd) {
        switch (a.type) {
            case "done":
                return "✅ " + (a.text.isEmpty() ? "다 했어요." : a.text);
            case "ask_user":
                return "❓ " + (a.text.isEmpty() ? (a.reason.isEmpty() ? "더 알려 주실 게 있어요." : a.reason) : a.text);
            case "wait":
                return sleep(a.ms) ? null : "■ 멈췄어요.";
            case "back":
                String w0 = lookNowText();
                stillAt = 0;
                performGlobalAction(GLOBAL_ACTION_BACK);
                until(w0, 80, 500);
                track("back", lastPkg, "", "", "");
                return planStop ? "■ 멈췄어요." : null;
            case "home":
                stillAt = 0;
                performGlobalAction(GLOBAL_ACTION_HOME);
                track("home", "", "", "", "");
                return sleep(600) ? null : "■ 멈췄어요.";
            case "open_app":
                return openApp(a, cmd, s == null);
            case "click":
                return click(a, s, cmd, false);
            case "long_click":
                return click(a, s, cmd, true);
            case "type_text":
                if (cmd.book != null && CoachBook.brand(cmd.book).length() >= 2 && a.text.replace(" ", "").contains(CoachBook.brand(cmd.book).replace(" ", ""))) {
                    cmd.book.searched = true;
                    cmd.notes.clear(); // '검색부터' 부탁은 끝남
                }
                String tr = typeText(a, s, cmd);
                if (tr == null) cmd.typed = a.text.trim();
                if (tr == null) typed(typedPkg, a.text, cmd.book == null && a.last && !CoachPolicy.messenger(typedPkg, label(typedPkg)) && CoachMemo.entersAfter(typedMarks, cmd.said.isEmpty() ? cmd.goal : cmd.said));
                return tr == null && planStop ? "■ 멈췄어요." : tr;
            case "auto_scroll":
                return rollAsked(a, cmd);
            case "scroll":
                String w1 = lookNowText();
                scroll(a.direction);
                until(w1, 60, 600);
                if (!reading) track("scroll", lastPkg, "", "", a.direction); // 1.55 읽느라 넘긴 것은 기억할 길이 아니다 (다음에 맨 아래부터 읽게 된다)
                return planStop ? "■ 멈췄어요." : null;
            default:
                return null;
        }
    }

    /** initial = 시킨 말의 첫 동작(서버가 찰스님 말을 읽은 것), 아니면 화면을 보고 받은 계획의 동작. */
    private String openApp(CoachPolicy.Action a, CoachPolicy.Command cmd, boolean initial) {
        String want = !a.pkg.isEmpty() ? a.pkg : cmd.pkg;
        String name = !a.appName.isEmpty() ? a.appName : cmd.appName;
        String pkg = CoachPolicy.matchApp(apps(), want, name);
        if (pkg == null) return "'" + (name.isEmpty() ? want : name) + "' 앱을 찾지 못했어요.";
        String label = label(pkg);
        String shown = label.isEmpty() ? pkg : label;
        boolean launchOnly = false;
        if (CoachPolicy.blockedForControl(pkg, label, cmd)) {
            // 1.7 (찰스님 "여전히 카톡은 못 열어"): 찰스님이 직접 '카톡 열어 줘' 하면 대화 앱도 열기만 한다 — 그 안의 화면은 읽지도 누르지도 않고 멈춘다.
            // 화면 글을 보고 받은 계획이 스스로 대화 앱을 열려는 것은 찰스님 말에 그 앱 이름이 있을 때만. 금융·인증 앱은 늘 막는다.
            launchOnly = CoachPolicy.launchOnly(pkg, label, cmd.kind, cmd.explicit) && (initial || CoachPolicy.userNamed(cmd.heard, pkg, label));
            if (!launchOnly) {
                return "🔒 '" + shown + "'은(는) 시킬 수 없는 앱이에요." + (cmd.heard.isEmpty() ? "" : "\n들은 말: \u201c" + cmd.heard + "\u201d");
            }
        }
        Intent i = getPackageManager().getLaunchIntentForPackage(pkg);
        if (i == null) return "'" + label + "' 앱을 열 수 없어요.";
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        try {
            startActivity(i);
        } catch (RuntimeException e) {
            return "'" + label + "' 앱을 열 수 없어요.";
        }
        progress("📱 " + shown + " 여는 중…");
        if (launchOnly) {
            return "✅ '" + shown + "'을(를) 열었어요. 그 앱에서 더 시키려면 말에 앱 이름을 넣어 주세요 (예: '" + shown + " 열어서 안 읽은 거 다 읽음 처리해 줘')."
                    + (CoachPolicy.KAKAO.equals(pkg) ? "\n보낼 땐 '카톡으로 엄마한테 곧 도착 보내 줘'처럼 말해 주세요 (전송은 [보내기 승인]에서)." : "");
        }
        stillAt = 0;
        runCmd = cmd;
        track("open", pkg, label, "", "");
        return arrive(pkg, 350, 2300) ? null : "■ 멈췄어요."; // 1.35 떠서 멈추면 바로
    }

    /** 설치된 앱 (홈 화면에 아이콘이 있는 것) {패키지, 이름}. 1분 보관. */
    private List<String[]> apps() {
        if (appsCache != null && System.currentTimeMillis() - appsAt < 60_000) return appsCache;
        List<String[]> out = new ArrayList<>();
        try {
            PackageManager pm = getPackageManager();
            Intent q = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
            for (ResolveInfo ri : pm.queryIntentActivities(q, 0)) {
                if (ri.activityInfo == null) continue;
                out.add(new String[]{ri.activityInfo.packageName, String.valueOf(ri.loadLabel(pm))});
            }
        } catch (RuntimeException ignored) {
            // 목록을 못 읽음
        }
        appsCache = out;
        appsAt = System.currentTimeMillis();
        return out;
    }

    /** 노드와 그 안쪽 글자 (최대 12개) — 위험 버튼 판정용. */
    private static String texts(AccessibilityNodeInfo n) {
        StringBuilder b = new StringBuilder();
        ArrayDeque<AccessibilityNodeInfo> q = new ArrayDeque<>();
        q.add(n);
        int k = 0;
        while (!q.isEmpty() && k < 12) {
            AccessibilityNodeInfo x = q.poll();
            if (x == null) continue;
            k++;
            if (x.getText() != null) b.append(' ').append(x.getText());
            if (x.getContentDescription() != null) b.append(' ').append(x.getContentDescription());
            if (x.getViewIdResourceName() != null) b.append(' ').append(CoachPolicy.shortId(x.getViewIdResourceName()));
            kids(q, x);
        }
        return b.toString();
    }

    private AccessibilityNodeInfo find(CoachPolicy.Action a, Screen s) {
        if (s != null && !a.targetId.isEmpty()) {
            Integer i = s.index.get(a.targetId);
            if (i != null) {
                AccessibilityNodeInfo n = s.refs.get(i);
                try {
                    if (n.refresh() && shown(n)) return n;
                } catch (RuntimeException ignored) {
                    // 사라짐
                }
            }
        }
        AccessibilityNodeInfo root = appRoot();
        if (root == null) return null;
        String pkg = String.valueOf(root.getPackageName());
        if (!a.targetId.isEmpty() && !a.targetId.matches("n\\d+(#\\d+)?")) {
            String id = a.targetId.replaceAll("#\\d+$", "");
            try {
                for (AccessibilityNodeInfo n : root.findAccessibilityNodeInfosByViewId(pkg + ":id/" + id)) if (n.isVisibleToUser()) return n;
            } catch (RuntimeException ignored) {
                // 못 찾음
            }
        }
        if (!a.targetText.isEmpty()) {
            AccessibilityNodeInfo loose = null, field = null;
            CoachPolicy.Command now = runCmd;
            boolean own = "click".equals(a.type) && now != null && a.targetText.equals(now.typed); // 1.59 방금 넣은 글과 같은 이름을 누르라면 글 칸이 아니라 결과 줄
            try {
                for (AccessibilityNodeInfo n : root.findAccessibilityNodeInfosByText(a.targetText)) {
                    if (!n.isVisibleToUser()) continue;
                    if (own && n.isEditable()) {
                        if (field == null) field = n;
                        continue;
                    }
                    if (a.targetText.contentEquals(str(n.getText())) || a.targetText.contentEquals(str(n.getContentDescription()))) return n;
                    if (loose == null) loose = n;
                }
            } catch (RuntimeException ignored) {
                // 못 찾음
            }
            return field != null ? field : loose; // 이름이 꼭 같은 줄이 없으면 전처럼
        }
        return null;
    }

    /** 화면의 한 점에 있는 가장 안쪽 노드 (bounds 로만 누를 때 그 자리의 글자를 보려고). */
    private AccessibilityNodeInfo nodeAt(int x, int y) {
        return nodeAt(appRoot(), x, y);
    }

    private AccessibilityNodeInfo nodeAt(AccessibilityNodeInfo root, int x, int y) {
        if (root == null) return null;
        AccessibilityNodeInfo best = null;
        ArrayDeque<AccessibilityNodeInfo> q = new ArrayDeque<>();
        q.add(root);
        Rect r = new Rect();
        int seen = 0;
        while (!q.isEmpty() && seen++ < 800) {
            AccessibilityNodeInfo n = q.poll();
            if (n == null || !n.isVisibleToUser()) continue;
            n.getBoundsInScreen(r);
            if (!r.contains(x, y)) continue;
            best = n;
            kids(q, n);
        }
        return best;
    }

    // 1.25 접근성 누르기는 '됨'이라 답하고 아무 일도 안 하는 앱 — 손가락으로 해서 됐으면 기억했다가 다음부터 처음부터 손가락으로 (폰에만)
    private java.util.Set<String> tapApps;

    private java.util.Set<String> tapApps() {
        if (tapApps == null) tapApps = new java.util.HashSet<>(prefs(this).getStringSet("tap_apps", new java.util.HashSet<>()));
        return tapApps;
    }

    private void learnTap(String pkg) {
        if (pkg == null || pkg.isEmpty() || !tapApps().add(pkg)) return;
        prefs(this).edit().putStringSet("tap_apps", new java.util.HashSet<>(tapApps)).apply();
        log("배움", "이 앱은 손가락으로 눌러야 돼요 — 기억했어요");
    }

    private volatile boolean clickPlain; // 1.25 방금 누른 것이 확인이 필요 없고 켜고 끄는 것도 아니어서 한 번 더 눌러도 되는지

    /** 1.25 누른 뒤 화면이 바뀌었는지 (2.4초까지 본다). 읽을 수 없거나 다른 앱이면 바뀐 것으로. */
    private boolean moved(Screen s, java.util.Set<String> before, CoachPolicy.Command cmd) {
        for (int i = 0; i < 16; i++) { // 1.35 더 자주 본다 (전체 2.4초는 그대로)
            if (planStop || !sleep(150)) return true;
            Screen now = capture(cmd.kind, true, cmd);
            if (now == null || now.own || now.blocked || !now.pkg.equals(s.pkg) || !now.title.equals(s.title)) return true;
            if (!CoachPc.sameScreen(before, CoachPc.words(now.nodes)) && !still0()) return true;
        }
        return false;
    }

    private CoachMemo.Act tapped; // 방금 누른 칸 (기억할 때만)

    /** 그 단추의 지금 켜짐·꺼짐 (화면에 없으면 0 = 넘어감). */
    private int onOffNow(CoachMemo.Act t) {
        try {
            AccessibilityNodeInfo n = findAct(t);
            return n == null ? 0 : onOff(n);
        } catch (RuntimeException e) {
            return 0;
        }
    }

    private String click(CoachPolicy.Action a, Screen s, CoachPolicy.Command cmd, boolean longPress) {
        tapped = null;
        Integer known = a.vision && pressTarget == null && s != null && !a.targetId.isEmpty() ? s.index.get(a.targetId) : null;
        if (known != null) try { // PC 가 칸 번호도 줬으면 자리보다 그 칸이 먼저 (요청서 4번)
            AccessibilityNodeInfo n = s.refs.get(known);
            if (n.refresh() && shown(n)) pressTarget = n;
        } catch (RuntimeException ignored) {
            // 사라짐 → 사진 자리로
        }
        if (a.vision && pressTarget == null) { // 1.38
            String e = eyeClick(a, s, cmd, longPress);
            if (!EYE_NODE.equals(e)) {
                if (e == null && eyeAct != null) {
                    track(eyeAct);
                    log("배운", "그림 단추의 이름표를 기억 — 다음에는 사진 없이");
                } else if (e == null) trail = null; // 자리로 누른 일은 기억하지 않는다 (다음에는 다른 것이 거기 있을 수 있다)
                return e;
            }
        }
        String r = click0(a, s, cmd, longPress);
        CoachMemo.Act t = tapped;
        tapped = null;
        if (r != null || trail == null) return r;
        if (t == null) {
            trail = null; // 무엇을 눌렀는지 모름 → 이 일은 기억하지 않는다
            return null;
        }
        if (t.was != 0) { // 켜고 끄는 단추였는지: 누른 뒤 정말 뒤집혔을 때만
            int now = onOffNow(t);
            for (int i = 0; i < 4 && now == t.was && sleep(100); i++) {
                stillAt = 0;
                now = onOffNow(t);
            }
            if (now == t.was) trail = null; // 켜졌는지 꺼졌는지 모른다 → 다음에 거꾸로 하지 않게 기억하지 않는다
            else if (now == 0) t.was = 0;
        }
        track(t);
        return null;
    }

    private String click0(CoachPolicy.Action a, Screen s, CoachPolicy.Command cmd, boolean longPress) {
        clickPlain = false;
        AccessibilityNodeInfo n = pressTarget != null ? pressTarget : find(a, s);
        pressTarget = null;
        boolean sure = false; // 확인 카드에서 허용받은 누르기 (한 번만 누른다)
        int pressed0 = cmd.book == null ? 0 : cmd.book.pressed;
        int x, y;
        if (n != null) {
            if (n.getPackageName() == null || getPackageName().contentEquals(n.getPackageName())) return "누를 버튼을 찾지 못했어요.";
            Rect r = new Rect();
            n.getBoundsInScreen(r);
            x = r.centerX();
            y = r.centerY();
        } else if (a.bounds != null) {
            x = (a.bounds[0] + a.bounds[2]) / 2;
            y = (a.bounds[1] + a.bounds[3]) / 2;
            n = nodeAt(x, y);
            if (n != null && n.getPackageName() != null && getPackageName().contentEquals(n.getPackageName())) return "누를 버튼을 찾지 못했어요.";
        } else {
            return "누를 버튼('" + (a.targetText.isEmpty() ? a.targetId : a.targetText) + "')을 찾지 못했어요.";
        }
        // 누를 곳이 보호하는 앱으로 바뀌었으면 멈춘다
        if (n != null && n.getPackageName() != null) {
            String p = n.getPackageName().toString();
            if (CoachPolicy.blockedForControl(p, label(p), cmd)) return "🔒 보호하는 앱이라 멈췄어요.";
        }
        if (cmd.book == null && n != null && n.getPackageName() != null && CoachPolicy.fileApp(n.getPackageName().toString())) { // 1.27 파일 앱에서는 검증된 길로
            if (longPress && CoachPolicy.wantsDelete(cmd.said.isEmpty() ? cmd.goal : cmd.said)) {
                String fname = fileNameIn(n, a);
                if (!fname.isEmpty()) return longFile(fname, cmd);
            }
            if (!longPress && (CoachPolicy.deleteLabel(str(n.getText())) || CoachPolicy.deleteLabel(str(n.getContentDescription())) || CoachPolicy.deleteLabel(a.targetText)))
                return deleteInFiles(cmd, n);
        }
        // 위험 버튼: 서버가 요구했거나 글자가 위험해 보이면 찰스님이 직접 승인할 때만
        AccessibilityNodeInfo clickable = n;
        while (clickable != null && !clickable.isClickable()) clickable = clickable.getParent();
        String nodeText = (n == null ? "" : texts(n)) + (clickable == null || clickable == n ? "" : texts(clickable));
        if (cmd.book == null && !longPress && n != null && CoachMemo.already(cmd.said.isEmpty() ? cmd.goal : cmd.said, nodeText, onOff(n))) { // 1.35 켜 달라셨는데 이미 켜져 있음 → 누르면 꺼진다
            log("동작", "이미 그렇게 되어 있음 → 누르지 않음");
            trail = null; // 마지막 누르기가 빠진 길은 기억하지 않는다
            return "✅ 이미 " + (cmd.said.contains("켜") || cmd.said.isEmpty() && cmd.goal.contains("켜") ? "켜져" : "꺼져") + " 있어요.";
        }
        if (cmd.book != null && !longPress) { // 1.25 예약·취소: 결제는 멈추고, 마지막 누르기는 화면에서 읽은 내용을 보여 주고 확인
            String own = n == null ? "" : (str(n.getText()) + " " + str(n.getContentDescription())).trim();
            String label = own.isEmpty() ? (a.targetText.isEmpty() ? CoachPolicy.cut(nodeText.trim(), 40) : a.targetText) : own;
            String screen = bookText(s);
            if (!cmd.book.searched && CoachBook.needBranch(cmd.book)) { // 1.27 검색 전에 '최근 본 가게'의 지점을 누르려 함 → 검색부터
                List<CoachBook.Branch> lb = CoachBook.branches(CoachBook.brand(cmd.book), java.util.Arrays.asList(label, nodeText.trim()));
                if (!lb.isEmpty() && !cmd.book.told) {
                    cmd.book.told = true;
                    cmd.notes.clear();
                    cmd.notes.add("아직 검색하지 않았다. 최근 본 가게·추천의 지점은 누르지 말고 검색창에 '" + CoachPolicy.cut(CoachBook.brand(cmd.book), 40) + "'를 입력해 검색부터 하기.");
                    log("길", "검색 전에 지점을 누르려 함 → 검색부터 부탁");
                    return null;
                }
                if (!lb.isEmpty()) cmd.book.searched = true; // 그래도 누르면 들어간 화면에서 그 지점이 맞는지 묻는다
            }
            if (CoachBook.pay(label)) {
                log("동작", "결제 단추라 멈춤");
                return CoachBook.PAY_END + " — 여기까지 해 뒀어요. 내용을 보고 직접 결제해 주세요 (코치는 결제하지 않아요).";
            }
            boolean fin = !cmd.book.held && CoachBook.finalPress(cmd.book, label, screen); // 1.36 held: 자리만 잡고 신청서를 여는 단추 (CoachStep 이 그 창을 읽고 정함)
            if (CoachStep.signed(cmd.book) && cmd.book.mem.form && label.trim().equals(cmd.book.okFor)) { // 1.35 신청서의 확인 카드에서 방금 승인받은 그 단추
                sure = true;
                cmd.book.before = screen;
                cmd.book.pressed = 2;
                log("동작", "승인받은 '" + CoachPolicy.cut(label, 20) + "' 누름");
            } else if (!fin && CoachPolicy.danger(own)) { // 예약과 상관없는 위험 단추(삭제·보내기 등)는 평소 확인 카드
                if (!confirm(CoachPolicy.confirmText(cmd, a), false)) return CoachBook.NO_END;
                sure = true;
            } else if (fin || a.confirmRequired) {
                confirmLook = cmd.book.cancel ? new String[]{"🍽 예약 취소 확인", "예약 취소하기"} : new String[]{"🍽 예약 확인", "예약 승인"};
                boolean yes;
                try {
                    yes = confirm(CoachBook.confirmText(cmd.book, label, screen), false);
                } finally {
                    confirmLook = null;
                }
                if (!yes) return CoachBook.NO_END;
                sure = true;
                cmd.book.before = screen;
                cmd.book.pressed = Math.max(cmd.book.pressed, CoachBook.pressLevel(label, screen));
                log("동작", "찰스님 승인 → 누름 (" + cmd.book.pressed + ")");
            }
        } else if (CoachPolicy.needsConfirm(a, nodeText, "") || s != null && CoachPolicy.messenger(s.pkg, s.label) && CoachPolicy.leave(a.targetText, nodeText) || !longPress && CoachBook.bookingPress(
                n == null || (str(n.getText()) + str(n.getContentDescription())).trim().isEmpty() ? a.targetText : (str(n.getText()) + " " + str(n.getContentDescription())).trim(),
                s == null ? "" : CoachBook.screenText(s.nodes))) { // 1.26 어떤 예약이든(미용실·병원·숙소) 확정·취소는 확인받고
            String auto = longPress || n == null ? null : autoLabel(a, s, cmd, n, clickable);
            if (auto != null) { // 1.66 되돌릴 수 있는 일: [취소] 안내 뒤 자동으로
                java.util.Set<String> look = CoachPc.words(s.nodes);
                String p = String.valueOf(n.getPackageName());
                Boolean go = countdown(CoachPolicy.autoText(a, auto), a.autoAfter, p);
                if (go == null) go = confirm(CoachPolicy.confirmText(cmd, a), false);
                if (!go) return "취소했어요 — 누르지 않았어요.";
                n = autoSame(n, p, auto, look, cmd);
                if (planStop) return "■ 멈췄어요.";
                if (n == null) {
                    log("동작", "기다리는 사이 화면이 바뀜 → 누르지 않고 다시 봄");
                    return "누를 버튼('" + CoachPolicy.cut(auto, 40) + "')을 찾지 못했어요.";
                }
                Rect r = new Rect();
                n.getBoundsInScreen(r);
                x = r.centerX();
                y = r.centerY();
                log("동작", "되돌릴 수 있는 일 → 누름");
            } else if (!confirm(CoachPolicy.confirmText(cmd, a), CoachPolicy.KIND_KAKAO.equals(cmd.kind))) return "취소했어요 — 누르지 않았어요.";
        } else {
            clickPlain = !longPress && !(n != null && n.isCheckable()) && !(clickable != null && clickable.isCheckable());
        }
        if (cmd.book != null && !longPress) {
            String own = n == null ? a.targetText : (str(n.getText()) + " " + str(n.getContentDescription())).trim();
            String res = bookTap(n, x, y, sure, sure || CoachStep.choice(own) || n != null && n.isCheckable(), s, cmd);
            if (LOST.equals(res) && sure) { // 1.35 카드를 보시는 사이 화면이 다시 그려짐 → 같은 글의 단추가 하나뿐이면 그것 (다시 여쭙지 않는다)
                List<AccessibilityNodeInfo> refs = new ArrayList<>();
                List<CoachStep.Cell> c = cells(appRoot(), refs);
                int at = -1, many = 0;
                for (int i = 0; i < c.size(); i++) if (c.get(i).click && c.get(i).s().equals(own) && CoachStep.live(c, i) && !CoachStep.covered(c, i)) {
                    at = i;
                    many++;
                }
                if (many == 1) res = bookTap(refs.get(at), c.get(at).cx(), c.get(at).cy(), true, true, s, cmd);
            }
            if (LOST.equals(res)) {
                cmd.book.pressed = pressed0; // 누르지 못했다
                return "누를 버튼('" + CoachPolicy.cut(own.isEmpty() ? a.targetText : own, 40) + "')을 찾지 못했어요.";
            }
            return res;
        }
        if (trail != null && n != null) {
            tapped = actOf(n, longPress);
            tapped.was = longPress ? 0 : onOff(n);
        }
        if (clickPlain && n != null) {
            lastTap = n;
            lastTapWords = s == null ? null : CoachPc.words(s.nodes);
            CoachStep.Cell own = new CoachStep.Cell(); // 1.36 화면이 그대로일 때 다른 방법으로 (moreWays)
            own.text = str(n.getText()).trim();
            own.desc = str(n.getContentDescription()).trim();
            deafNode = n;
            deafOn = onOff(n);
            deafLabel = own.s();
            deafName = !deafLabel.isEmpty() ? deafLabel : !a.targetText.isEmpty() ? a.targetText : "그림 단추";
            deafCells = seen(new ArrayList<>());
            if (a.targetText.isEmpty()) a.targetText = CoachPolicy.cut(deafLabel, 40);
        } else deafNode = null;
        boolean known = !longPress && n != null && n.getPackageName() != null && tapApps().contains(n.getPackageName().toString());
        if ((tapOnce || known) && clickPlain && deafNode != null && y >= 0) { // 1.36 아래 막대 같은 것에 깔린 칸을 손가락으로 누르면 그 막대가 눌린다 → 가운데로 옮겨서
            int at = deafAt(deafCells), z[] = screenSize();
            if (at >= 0 && !eyeTold && (CoachStep.covered(deafCells, at) || CoachStep.barred(deafCells, at))) { // 1.44 PC 가 사진에서 그 단추를 보고 골랐으면 가려진 것이 아니다
                CoachStep.Cell c0 = deafCells.get(at);
                List<AccessibilityNodeInfo> refs = new ArrayList<>();
                List<CoachStep.Cell> c = deafCells;
                int to = -1;
                if (inScroll(n)) {
                    String look = CoachStep.look(c);
                    int d = toMiddle(c0, z);
                    until(look, 60, 900);
                    c = cells(appRoot(), refs);
                    to = CoachThink.near(c, c0.s(), c0.cx(), c0.cy() + d, z[1] / 3);
                }
                if (planStop) return "■ 멈췄어요.";
                if (to >= 0 && !CoachStep.covered(c, to) && !CoachStep.barred(c, to)) {
                    log("동작", "다른 단추에 깔려 있어 화면 가운데로 옮긴 뒤 손가락으로");
                    deafNode = n = refs.get(to);
                    deafCells = c;
                    x = c.get(to).cx();
                    y = c.get(to).cy();
                } else {
                    log("동작", "다른 단추에 깔려 있어 손가락으로는 누르지 않음");
                    tapOnce = known = false;
                }
            }
        }
        if ((tapOnce || known) && !longPress && x >= 0 && y >= 0) {
            log("동작", tapOnce ? "같은 누르기 두 번째 — 손가락으로 톡" : "이 앱은 손가락으로 눌러야 되는 앱(기억) — 톡");
            tapOnce = false;
            String was = lookNowText();
            return tap(x, y) ? (until(was, 80, 900) || !planStop ? null : "■ 멈췄어요.") : "버튼을 누르지 못했어요.";
        }
        String was = lookNowText(); // 1.35 0.7초를 늘 쉬지 않고 화면이 바뀌어 멈추면 바로
        return press(n, x, y, longPress) ? (until(was, 80, 700) || !planStop ? null : "■ 멈췄어요.") : "버튼을 누르지 못했어요.";
    }

    private volatile boolean tapOnce;

    // ---------- 1.28 예약: 폰이 직접 (찰스님 "이거 왜 예약이 안 되는 거야 … 될 수 있게끔 해야지") ----------

    private static final String LOST = "(사라짐)";
    private int tapMax; // 1.36 누른 뒤 화면이 그대로일 때 몇 ms 까지 볼지 (0 = 보통)
    private AccessibilityNodeInfo pressTarget, lastTap; // 폰이 정한 누를 곳 · 방금 접근성으로 누른 곳
    private java.util.Set<String> lastTapWords;
    private int phoneMoves;

    /** 예약 화면의 누르기: 사람처럼 손가락으로 먼저, 화면이 그대로면 접근성 누르기로 한 번 더. once = 고르는 칸이나 확인받은 단추는 한 번만. */
    private String bookTap(AccessibilityNodeInfo n, int x, int y, boolean sure, boolean once, Screen s, CoachPolicy.Command cmd) {
        if (n != null) {
            try {
                if (n.refresh() && shown(n)) {
                    Rect r = new Rect();
                    n.getBoundsInScreen(r);
                    if (!r.isEmpty()) {
                        x = r.centerX();
                        y = r.centerY();
                    }
                } else if (sure) return LOST; // 확인하는 사이 화면이 바뀜 → 엉뚱한 곳을 누르지 않는다
            } catch (RuntimeException ignored) {
                if (sure) return LOST;
            }
        }
        DisplayMetrics m = getResources().getDisplayMetrics();
        boolean in = x > 0 && y > 0 && x < m.widthPixels && y < m.heightPixels + dp(60);
        String was = lookNowText();
        if (n != null && s != null && !sure) { // 앞에서 손가락으로 눌러 안 바뀐 바로 그 단추면 이번엔 접근성으로 (한 번에 한 번씩만 — '+'·다음 달이 두 번 되지 않게)
            String k = texts(n) + "@" + n.getViewIdResourceName();
            java.util.Set<String> w = CoachPc.words(s.nodes);
            boolean second = k.equals(lastBookKey) && lastBookWords != null && CoachPc.sameScreen(lastBookWords, w);
            lastBookKey = second ? "" : k;
            lastBookWords = w;
            if (second && press(n, x, y, false)) return until(was, 80, 1000) || !planStop ? null : "■ 멈췄어요.";
        }
        if (!in || !tap(x, y)) return planStop ? "■ 멈췄어요." : press(n, x, y, false) ? (until(was, 80, 800) || !planStop ? null : "■ 멈췄어요.") : "버튼을 누르지 못했어요.";
        boolean mv = until(was, 80, tapMax > 0 ? tapMax : 900); // 1.35 바뀌어 멈추면 바로 다음으로
        if (planStop) return "■ 멈췄어요.";
        if (once || mv || s == null || n == null || changed(s, cmd)) return planStop ? "■ 멈췄어요." : null;
        log("동작", "손가락으로 눌러도 그대로 → 접근성 누르기로 한 번 더");
        press(n, x, y, false);
        until(was, 80, 800);
        return planStop ? "■ 멈췄어요." : null;
    }

    // ---------- 1.30 검색·목록을 폰이 직접, 막히면 스스로 판단 ----------

    /** 지도 아래에 접힌 목록을 끌어올린다 (손잡이 자리가 앱마다 달라 세 높이로). */
    private boolean sheetUp(int k) {
        return sheetUp(k, -1);
    }

    /** 1.43 옆으로 긴 줄을 손가락 없이 넘긴다 (줄을 감싼 칸의 '앞으로/뒤로 밀기', 없으면 끝에 걸친 칸을 화면 안으로). */
    private boolean rowScroll(AccessibilityNodeInfo n, boolean back, int[] z) {
        try {
            AccessibilityNodeInfo p = n;
            for (int i = 0; p != null && i < 7; i++, p = p.getParent()) {
                Rect b = new Rect();
                p.getBoundsInScreen(b);
                if (b.height() > z[1] * 0.3) break; // 화면 전체를 미는 칸은 아니다
                if (!p.isScrollable()) continue;
                stillAt = 0;
                if (p.performAction(back ? AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD : AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) return true;
            }
            stillAt = 0;
            return n != null && n.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SHOW_ON_SCREEN.getId());
        } catch (RuntimeException e) {
            return false;
        }
    }

    private boolean sheetUp(int k, int grip) {
        int[] z = screenSize();
        float[] from = {0.86f, 0.79f, 0.91f};
        Path p = new Path();
        p.moveTo(z[0] * 0.5f, grip > 0 ? grip : z[1] * from[Math.floorMod(k, 3)]);
        p.lineTo(z[0] * 0.5f, z[1] * 0.28f);
        String was = lookNowText();
        gesture(new GestureDescription.Builder().addStroke(new GestureDescription.StrokeDescription(p, 0, 420)).build(), z[0] * 0.5f, grip > 0 ? grip : z[1] * from[Math.floorMod(k, 3)]);
        until(was, 60, 1100);
        return !planStop;
    }

    private AccessibilityNodeInfo focusedEdit() {
        AccessibilityNodeInfo root = appRoot(), f = root == null ? null : root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        return f != null && f.isEditable() && !f.isPassword() ? f : null;
    }

    private boolean putText(AccessibilityNodeInfo n, String text) {
        stillAt = 0;
        Bundle b = new Bundle();
        b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text);
        try {
            if (!n.isFocused()) n.performAction(AccessibilityNodeInfo.ACTION_FOCUS);
            return n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b);
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** 검색 칸을 눌러(누르면 검색 화면이 새로 열리는 앱이 있다) 거기 뜬 칸에 찾을 말을 넣는다. */
    private String searchType(AccessibilityNodeInfo n, CoachStep.Cell x, CoachBook.Req r) {
        if (focusedEdit() == null) {
            String was = lookNowText();
            if (tap(x.cx(), x.cy())) until(was, 120, 1300);
            if (planStop) return "■ 멈췄어요.";
        }
        AccessibilityNodeInfo f = focusedEdit();
        if (f == null) {
            List<AccessibilityNodeInfo> refs = new ArrayList<>();
            List<CoachStep.Cell> c = cells(appRoot(), refs);
            for (int i = 0; i < c.size(); i++) if (c.get(i).edit && c.get(i).enabled && c.get(i).cy() < screenSize()[1] * 0.3 && !refs.get(i).isPassword()) f = refs.get(i); // 나중 것 = 위에 뜬 화면의 칸
        }
        if (f == null && x.edit && x.enabled) f = n;
        String was = lookNowText();
        boolean ok = f != null && putText(f, r.query);
        log("동작", "검색 칸에 글 넣기 " + (ok ? "됨" : "실패") + " (" + r.query.length() + "자)");
        r.mem.entered = ok;
        until(was, 80, 700);
        return planStop ? "■ 멈췄어요." : null;
    }

    private boolean imeEnter() {
        AccessibilityNodeInfo f = focusedEdit();
        if (f == null || android.os.Build.VERSION.SDK_INT < 30) return false;
        try {
            return f.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.getId());
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** 자판의 검색 → 안 되면 화면의 '검색' 단추나 아래에 뜬 같은 말. */
    private String searchEnter(CoachBook.Req r) {
        r.mem.enters++;
        String was = lookNowText();
        stillAt = 0;
        boolean ok = r.mem.enters == 1 && imeEnter();
        String how = "자판의 검색";
        if (!ok) {
            List<AccessibilityNodeInfo> refs = new ArrayList<>();
            List<CoachStep.Cell> c = cells(appRoot(), refs);
            int at = CoachStep.enterCell(c, r.query, screenSize()[1]);
            if (at >= 0) {
                how = "'" + CoachPolicy.cut(c.get(at).s(), 30) + "' 누르기";
                ok = tap(c.get(at).cx(), c.get(at).cy());
            }
        }
        log("동작", how + (ok ? "" : " — 안 됨"));
        if (ok || r.mem.enters >= 2) r.searched = true;
        until(was, 150, 2200);
        return planStop ? "■ 멈췄어요." : null;
    }

    private boolean hasScroll() {
        AccessibilityNodeInfo root = appRoot();
        if (root == null) return false;
        ArrayDeque<AccessibilityNodeInfo> q = new ArrayDeque<>();
        q.add(root);
        for (int seen = 0; !q.isEmpty() && seen < 600; seen++) {
            AccessibilityNodeInfo n = q.poll();
            if (!n.isVisibleToUser()) continue;
            if (n.isScrollable()) return true;
            kids(q, n);
        }
        return false;
    }

    /**
     * 1.30 (찰스님 "화면을 보고 스스로 판단해서 해결책을 찾아가면서") 막혔을 때: ① 화면이 아직 뜨는 중인지 다시 보고 ② AI 에게 화면·해 본 것을 보여 주고 까닭과 다음 방법을 정하게 해 해 보고
     * ③ AI 가 못 하면 폰이 아는 방법을 차례로. 돌려주는 값: "" = 화면을 다시 보고 계속 · 글 = 여기서 끝 · null = 더 해 볼 것이 없음.
     */
    private String selfHelp(CoachPolicy.Command cmd, Screen s, String say) {
        CoachThink.Mem m = cmd.think;
        if (cmd.book != null && cmd.book.pressed >= 2 || planStop) return null;
        List<AccessibilityNodeInfo> refs = new ArrayList<>();
        List<CoachStep.Cell> c = cells(appRoot(), refs);
        int[] z = screenSize();
        if (m.waits < 5) {
            m.waits++;
            boolean mv = until(CoachStep.look(c), 0, 1300);
            if (planStop) return "■ 멈췄어요.";
            refs = new ArrayList<>();
            c = cells(appRoot(), refs);
            if (mv) {
                log("판단", "화면이 아직 바뀌는 중 → 다시 봄");
                return "";
            }
        }
        String key = s.pkg + CoachStep.key(c);
        if (cmd.book != null) { // 1.31 예약은 뻔한 방법이 먼저 (기록 23:43: AI 답만 60초 기다리고 아무것도 안 함)
            String l = ladderStep(cmd, s, c, key, z[1]);
            if (l != null) return l;
        }
        if (!CoachStep.blank(c) && System.currentTimeMillis() > thinkOffUntil && m.asks < (cmd.book == null || cmd.book.cancel || CoachBook.brand(cmd.book).isEmpty() ? CoachThink.ASK_MAX : 1) && m.dead < 2 && !cmd.kind.startsWith("kakao") && !CoachPolicy.messenger(s.pkg, s.label) && !CoachPolicy.fileApp(s.pkg) && !CoachStep.personal(c)) {
            m.asks++;
            List<Integer> idx = CoachThink.pick(c);
            String ans = think(CoachThink.prompt(cmd.said.isEmpty() ? cmd.goal : cmd.said + " (" + cmd.goal + ")", s.label.isEmpty() ? s.pkg : s.label, c, idx, z[1], m, CoachThink.canned(say) ? "" : say), cmd.book == null ? 95_000 : 15_000); // 1.36 (영상 13:22: 22초 넘게 '생각하는 중') 예약은 자리가 몇 분뿐이라 15초까지만
            if (planStop) return "■ 멈췄어요.";
            CoachThink.Step st = CoachThink.read(ans, idx);
            if (st == null) {
                m.dead++;
                log("판단", "AI 답을 못 받음" + (ans.isEmpty() ? "" : " (형식이 다름)") + " → 폰이 아는 방법으로");
            } else {
                String what = st.kind + (st.cell < 0 ? "" : " '" + CoachPolicy.cut(c.get(st.cell).s().isEmpty() ? "글자 없는 단추" : c.get(st.cell).s(), 24) + "'");
                log("판단", (st.why.isEmpty() ? "" : st.why + " → ") + what);
                if (!CoachThink.fresh(m, key, st)) log("판단", "이미 해 본 것 → 다른 방법으로");
                else if (cmd.book != null && st.cell >= 0 && CoachStep.choosing(c) && CoachStep.undoes(c.get(st.cell).s())) { // 1.32
                    log("판단", "고른 것을 되돌리는 단추라 누르지 않음");
                    m.note(what + " → 하면 안 됨");
                }
                else if (CoachThink.ASK.equals(st.kind)) return "❓ " + st.text;
                else if (CoachThink.DONE.equals(st.kind) && cmd.book == null) return "✅ " + (st.why.isEmpty() ? "다 했어요." : st.why);
                else if (!CoachThink.NO.equals(st.kind) && !CoachThink.DONE.equals(st.kind)) {
                    if (!st.why.isEmpty()) progress("🤔 " + st.why);
                    String res = doThought(st, st.cell < 0 ? null : c.get(st.cell), st.cell < 0 ? null : refs.get(st.cell), s, cmd);
                    boolean mv = !(s.pkg + CoachStep.key(cells(appRoot(), new ArrayList<>()))).equals(key);
                    m.note(what + (mv ? "" : " → 그대로"));
                    log("판단", "해 봄: " + what + " → " + (res != null ? CoachPolicy.cut(res, 60) : mv ? "화면이 바뀜" : "그대로"));
                    return res == null || CoachPolicy.recover(res) != null ? "" : res;
                } else if (!st.why.isEmpty()) m.why = st.why;
            }
        }
        return ladderStep(cmd, s, c, key, z[1]);
    }

    private volatile long thinkOffUntil; // 1.31 판단 답이 늦거나 안 오면 잠시 폰이 아는 방법만

    /** 폰이 아는 방법 하나씩: "" = 화면이 바뀜 · "■ …" = 멈춤 · null = 더 없음. */
    private String ladderStep(CoachPolicy.Command cmd, Screen s, List<CoachStep.Cell> c, String key, int H) {
        CoachThink.Mem m = cmd.think;
        for (String w = CoachThink.ladder(m, key, CoachThink.mapLike(c, H), hasScroll()); !w.isEmpty(); w = CoachThink.ladder(m, key, CoachThink.mapLike(c, H), hasScroll())) {
            if (planStop) return "■ 멈췄어요.";
            boolean did = CoachThink.SHUT.equals(w) ? phonePopup(cmd, s, true) : CoachThink.SHEET.equals(w) && sheetUp(0);
            if (CoachThink.DOWN.equals(w)) {
                String was = lookNowText();
                scroll("down");
                until(was, 60, 900);
                did = !planStop;
            }
            if (!did || (s.pkg + CoachStep.key(cells(appRoot(), new ArrayList<>()))).equals(key)) continue; // 바뀐 게 없으면 다음 방법
            m.note(w);
            log("판단", "폰이 해 봄: " + w + " → 화면이 바뀜");
            return "";
        }
        return null;
    }

    /** AI 가 정한 한 가지를 한다. 누르기는 늘 click() 을 지나 위험·예약 단추는 확인 카드를 거친다. */
    private String doThought(CoachThink.Step st, CoachStep.Cell x, AccessibilityNodeInfo n, Screen s, CoachPolicy.Command cmd) {
        switch (st.kind) {
            case CoachThink.TAP:
            case CoachThink.LONG:
                CoachPolicy.Action a = new CoachPolicy.Action();
                a.type = "click";
                a.targetText = x.s().isEmpty() ? "글자 없는 단추" : x.s();
                a.targetId = x.id;
                if (x.s().isEmpty()) { // 무슨 단추인지 모르면 그냥 누르지 않는다 (지우기·보내기 그림일 수 있다)
                    if (cmd.book != null) return null;
                    a.confirmRequired = true;
                }
                pressTarget = n;
                return click(a, s, cmd, cmd.book == null && CoachThink.LONG.equals(st.kind));
            case CoachThink.TYPE:
                if (n == null || !n.isEditable() || n.isPassword()) return null;
                if (!(cmd.said + cmd.heard + cmd.goal).replace(" ", "").contains(st.text.replace(" ", ""))) { // 찰스님이 하지 않은 말은 넣지 않는다 (이름·전화번호를 지어내지 않게)
                    log("판단", "시킨 말에 없는 글이라 넣지 않음");
                    return null;
                }
                String was = lookNowText(), mk = marks(n);
                if (!putText(n, st.text)) return planStop ? "■ 멈췄어요." : null;
                until(was, 80, 700);
                if (planStop) return "■ 멈췄어요.";
                if (cmd.book == null) {
                    typed(s.pkg, st.text, !CoachPolicy.messenger(s.pkg, s.label) && ((x.desc + x.id).matches("(?is).*(검색|search|찾).*") || CoachMemo.entersAfter(mk, cmd.said.isEmpty() ? cmd.goal : cmd.said)));
                    return planStop ? "■ 멈췄어요." : null;
                }
                was = lookNowText();
                stillAt = 0;
                trail = null; // 예약은 길로 적지 않는다
                imeEnter();
                until(was, 120, 1500);
                return planStop ? "■ 멈췄어요." : null;
            case CoachThink.DOWN:
            case CoachThink.UP:
                String w1 = lookNowText();
                scroll(CoachThink.DOWN.equals(st.kind) ? "down" : "up");
                until(w1, 60, 900);
                track("scroll", s.pkg, "", "", CoachThink.DOWN.equals(st.kind) ? "down" : "up");
                return planStop ? "■ 멈췄어요." : null;
            case CoachThink.SHEET:
                trail = null;
                return sheetUp(cmd.think.asks) ? null : "■ 멈췄어요.";
            case CoachThink.BACK:
                String w2 = lookNowText();
                stillAt = 0;
                performGlobalAction(GLOBAL_ACTION_BACK);
                until(w2, 80, 1000);
                track("back", s.pkg, "", "", "");
                return planStop ? "■ 멈췄어요." : null;
            default:
                until(lookNowText(), 0, 1800);
                return planStop ? "■ 멈췄어요." : null;
        }
    }

    private final String thinkSess = "coach-think-" + Long.toString(System.currentTimeMillis(), 36);

    private String think(String prompt, int limit) {
        long t0 = System.currentTimeMillis();
        CoachApi.Res a;
        final boolean[] on = {true};
        final Runnable tick = new Runnable() { // 살아 있는지 보이게 초를 센다
            @Override
            public void run() {
                if (!on[0] || planStop) return;
                long sec = (System.currentTimeMillis() - t0) / 1000;
                showRunning("🤔 왜 막혔는지 화면을 보고 생각하는 중…" + (sec < 3 ? "" : " (" + sec + "초)"));
                main.postDelayed(this, 2000);
            }
        };
        main.post(tick);
        chatDeep |= chatJob;
        try {
            a = net("/api/urlapp/ask", new JSONObject().put("text", prompt).put("session", thinkSess).put("tone", "calm").put(CoachPrivate.MARK, chatJob), limit); // 서버는 90초까지 답을 모아 준다
        } catch (Exception e) {
            return "";
        } finally {
            on[0] = false;
            main.removeCallbacks(tick);
        }
        if (planStop) return "";
        if (!a.ok() && limit >= 60_000) thinkOffUntil = System.currentTimeMillis() + 10 * 60_000L;
        log("PC", "판단 부탁: " + (a.ok() ? "답 받음" : a.code + " " + a.why) + " (" + (System.currentTimeMillis() - t0) / 1000 + "초)");
        String t = a.ok() ? a.body.optString("text", "") : "";
        return CoachPc.emptyAnswer(t) ? "" : t;
    }

    private String lastBookKey = "";
    private java.util.Set<String> lastBookWords;

    /** 누른 뒤 화면이 조금이라도(숫자 하나라도) 바뀌었는지 — 1.5초까지 (앞에서 0.9초를 이미 봤다). 못 읽으면 바뀐 것으로 (두 번 누르지 않는 쪽). */
    private boolean changed(Screen s, CoachPolicy.Command cmd) {
        String was = CoachBook.screenText(s.nodes);
        for (int i = 0; i < 10; i++) {
            if (planStop || !sleep(150)) return true;
            Screen now = capture(cmd.kind, true, cmd);
            if (now == null || now.own || now.blocked || !now.pkg.equals(s.pkg) || !now.title.equals(s.title) || !CoachBook.screenText(now.nodes).equals(was)) return true;
        }
        return false;
    }

    /** 화면을 나온 순서대로 읽는다 (판단은 폰 안에서만, 서버로 보내지 않음). 비밀번호 칸은 글을 읽지 않는다. */
    private volatile CoachPolicy.Command runCmd; // 지금 하는 일 (대화 앱을 말로 부르셨는지)
    private final Map<String, String> labels = new java.util.concurrent.ConcurrentHashMap<>();

    /** 1.35 보호 앱(금융·인증·부르지 않은 대화 앱)은 화면이 바뀌었는지 보는 데도 읽지 않는다. */
    private boolean guarded(AccessibilityNodeInfo root) {
        String p = str(root.getPackageName());
        if (p.isEmpty()) return false;
        String l = labels.get(p);
        if (l == null) labels.put(p, l = label(p));
        return CoachPolicy.blockedForControl(p, l, runCmd);
    }

    // 1.37 (기록 2026-12-23 17:10:31 신청서가 '글·칸 0'): 화면은 멀쩡한데 접근성으로는 비어 읽힐 때가 있다
    private volatile boolean readAll; // '안 보임'으로 표시된 칸도 읽는다 (방금까지 읽히던 창이 비었을 때만 blind 가 켠다)
    private volatile AccessibilityNodeInfo altRoot; // 맨 위 창이 비어 있을 때 대신 읽을 창
    private volatile List<AccessibilityNodeInfo> lastRefs = new ArrayList<>(); // 마지막으로 읽힌 화면의 칸들 (거기서 거슬러 올라가 다시 읽는다)
    private volatile long freshAt;
    private volatile boolean thru; // 1.44 '안 보임' 표시까지 늘 읽는다 (예약 창이 그렇게만 읽힐 때)
    private volatile String innerPkg; // 1.47 감싼 칸만 '안 보임'이고 그 안의 글은 보이는 화면을 쓰는 앱 (그 글까지 읽는다)
    private volatile int innerHow, hiddenBoxes; // 1.47 그 앱을 읽는 법 (3 = 안 보이는 웹 화면은 빼고, 1 = 모두) · 방금 읽을 때 통째로 건너뛴 칸
    private volatile long innerAt;
    private volatile boolean altFirst; // 1.44 맨 위 창 대신 altRoot 를 읽는다
    private volatile CoachEye.Pic idle; // 1.44 계획을 묻던 때의 모습 (폰 안에서만 견주고 보내지 않는다)
    private volatile String ghostSig = ""; // 1.44 화면은 바뀌었는데 글은 옛 화면 그대로인 앱의 글 (그 글이면 사진만 믿는다)
    private boolean eyeTold; // 1.44 PC 가 화면 사진을 보고 고른 자리인지
    private boolean thruSheet; // 1.45 고르는 창에서만 thru
    private long bareFresh;
    private long blankAt; // 예약 화면이 비어 읽히기 시작한 때

    private List<CoachStep.Cell> cells(AccessibilityNodeInfo root, List<AccessibilityNodeInfo> refs) {
        if (root == null || guarded(root)) return new ArrayList<>();
        AccessibilityNodeInfo top = altRoot;
        if (altFirst && top != null && str(top.getPackageName()).equals(str(root.getPackageName())) && top.refresh() && !guarded(top)) root = top;
        int how = thru ? 2 : inner(root);
        List<CoachStep.Cell> out = read(root, refs, how);
        if (how == 0 && hiddenBoxes > 0 && !CoachStep.blank(out) && innerSoon(CoachStep.texts(out))) { // 1.47 (기록 00:12:27~59: 예약 창의 글이 '안 보임' 칸에 싸여 있어 뒤의 지도 단추 열 개만 읽힘)
            List<AccessibilityNodeInfo> r2 = new ArrayList<>();
            List<CoachStep.Cell> d = read(root, r2, 3);
            if (CoachStep.fuller(CoachStep.texts(out), CoachStep.texts(d))) {
                innerOn(root, 3, CoachStep.texts(out), CoachStep.texts(d));
                refs.clear();
                refs.addAll(r2);
                out = d;
            }
        }
        if (CoachStep.blank(out)) { // 뜨는 중일 수도 있어 기다리지는 않고, 다른 길로 한 번 더 읽어만 본다
            List<AccessibilityNodeInfo> r2 = new ArrayList<>();
            List<CoachStep.Cell> d = read(root, r2, readAll ? 2 : 1);
            if (CoachStep.blank(d) && freshAgain(root)) d = read(root, r2 = new ArrayList<>(), readAll ? 2 : 1);
            AccessibilityNodeInfo alt = altRoot;
            if (CoachStep.blank(d) && alt != null && alt.refresh() && !guarded(alt)) d = read(alt, r2 = new ArrayList<>(), readAll ? 2 : 1);
            if (CoachStep.blank(d)) return out;
            refs.clear();
            refs.addAll(r2);
            out = d;
        }
        lastRefs = refs;
        return out;
    }

    /** 1.47 이 앱을 읽는 법. */
    private int inner(AccessibilityNodeInfo root) {
        return innerPkg != null && innerPkg.equals(str(root.getPackageName())) ? innerHow : 0;
    }

    /** 1.47 글이 몇 개 안 읽혔고 통째로 건너뛴 칸이 있을 때만, 0.4초에 한 번. 캐치테이블은 제 읽는 법이 따로 있다. */
    private boolean innerSoon(int texts) {
        CoachPolicy.Command c = runCmd;
        long now = System.currentTimeMillis();
        if (texts >= 18 || now - innerAt < 400 || c != null && c.book != null && "catch".equals(c.book.kind)) return false;
        innerAt = now;
        return true;
    }

    private void innerOn(AccessibilityNodeInfo root, int how, int was, int now) {
        innerPkg = str(root.getPackageName());
        innerHow = how;
        if (planRunning) log("화면", "글이 '안 보임' 칸에 싸여 있어 그 안까지 읽음 (글 " + was + " → " + now + "개)");
    }

    private static boolean web(AccessibilityNodeInfo n) {
        return str(n.getClassName()).endsWith("WebView");
    }

    /** 누를 수 있게 보이는 칸인지 ('안 보임'으로 잘못 표시되는 창을 읽는 중이면 그 표시는 믿지 않는다). */
    private boolean shown(AccessibilityNodeInfo n) {
        return readAll || thru || n.isVisibleToUser();
    }

    /** 빈 화면: 보관해 둔 옛 화면을 보고 있을 수 있다 (자식 번호가 바뀌면 안드로이드는 빈 것으로 준다) → 비우고 새로. 0.7초에 한 번만. */
    private boolean freshAgain(AccessibilityNodeInfo root) {
        long now = System.currentTimeMillis();
        if (now - freshAt < 700) return false;
        freshAt = now;
        freshen();
        return root.refresh();
    }

    /** how: 0 보이는 칸만 · 1 '안 보임'으로 표시된 칸 안에 든 보이는 칸까지 · 3 = 1.47 1과 같은데 안 보이는 웹 화면은 통째로 뺀다 · 2 '안 보임'이어도 자리가 화면 안이면. */
    private List<CoachStep.Cell> read(AccessibilityNodeInfo root, List<AccessibilityNodeInfo> refs, int how) {
        List<CoachStep.Cell> out = new ArrayList<>();
        ArrayDeque<AccessibilityNodeInfo> q = new ArrayDeque<>();
        ArrayDeque<int[]> ups = new ArrayDeque<>(); // q 와 나란히: {감싸는 칸의 차례}
        q.push(root);
        ups.push(new int[]{-1, Integer.MIN_VALUE, Integer.MAX_VALUE, -1}); // 1.45 + 밀 수 있는 줄의 왼쪽·오른쪽 끝, 그 줄의 번호
        List<int[]> rows = new ArrayList<>(); // 1.45 {그 줄에서 마지막으로 담은 칸, 오른쪽 밖에서 뺀 칸이 있는지}
        Rect r = new Rect();
        int tall = (int) (getResources().getDisplayMetrics().heightPixels * 0.35), wide = getResources().getDisplayMetrics().widthPixels;
        int boxes = 0;
        for (int seen = 0; !q.isEmpty() && seen < 1800; seen++) {
            AccessibilityNodeInfo n = q.pop();
            int[] from = ups.pop(), mine = from.clone(); // 이 칸을 담으면 아래에서 제 차례로 바뀐다 (자식들과 같이 쓰는 배열)
            boolean seenOk = n.isVisibleToUser();
            if (!seenOk && how == 0) {
                if (n.getChildCount() > 0) boxes++;
                continue;
            }
            if (!seenOk && how == 3 && web(n)) continue;
            if (n.isScrollable()) { // 1.45 (영상 23:19: 창 밖으로 넘친 시간 단추도 '보임'이라고 나와, 회색 배경 위의 6시를 눌렀다) 옆으로 미는 줄 밖의 칸은 안 보이는 칸
                n.getBoundsInScreen(r);
                if (r.width() >= 48) {
                    mine[1] = Math.max(mine[1], r.left);
                    mine[2] = Math.min(mine[2], r.right);
                    mine[3] = rows.size();
                    rows.add(new int[]{-1, 0});
                }
            }
            for (int pass = 0, got = 0; pass < 2 && got == 0; pass++) {
                if (pass == 1 && (how == 0 || n.getChildCount() == 0 || !n.refresh())) break; // 자식이 있다는데 하나도 안 주면 옛 정보 → 새로 읽고 한 번 더
                for (int i = n.getChildCount() - 1; i >= 0; i--) {
                    AccessibilityNodeInfo k = n.getChild(i);
                    if (k == null) continue;
                    q.push(k);
                    ups.push(mine);
                    got++;
                }
            }
            if (!seenOk) {
                if (how != 2) continue;
                n.getBoundsInScreen(r);
                if (r.width() < 8 || r.height() < 8 || r.left < 0 || r.top < 0) continue;
            }
            CoachStep.Cell c = new CoachStep.Cell();
            c.up = mine[0];
            if (!n.isPassword()) {
                c.text = CoachPolicy.cut(str(n.getText()), 120);
                c.desc = CoachPolicy.cut(str(n.getContentDescription()), 120);
            }
            c.edit = n.isEditable();
            c.click = c.own = n.isClickable();
            if (c.text.isEmpty() && c.desc.isEmpty() && !c.click && !c.edit) continue;
            n.getBoundsInScreen(r);
            if (r.isEmpty() || r.centerX() < 0 || r.centerX() >= wide) continue; // 옆으로 넘기는 달력의 앞뒤 달
            if (r.centerX() < from[1] || r.centerX() > from[2]) {
                if (r.centerX() > from[2] && from[3] >= 0) rows.get(from[3])[1] = 1;
                continue;
            }
            if (from[3] >= 0) rows.get(from[3])[0] = out.size();
            c.l = r.left;
            c.t = r.top;
            c.r = r.right;
            c.b = r.bottom;
            c.id = CoachPolicy.shortId(n.getViewIdResourceName());
            c.enabled = n.isEnabled();
            c.on = picked(n);
            if (n.isCheckable()) { // 1.35 신청서의 확인 칸
                String k = str(n.getClassName());
                c.radio = k.endsWith("RadioButton");
                c.box = !c.radio;
            }
            AccessibilityNodeInfo p = n;
            for (int up = 0; up < 3 && !(c.text.isEmpty() && c.desc.isEmpty()) && (p = p.getParent()) != null; up++) { // 글자를 감싼 작은 칸
                p.getBoundsInScreen(r);
                if (r.height() > tall) break;
                if (!p.isEnabled()) c.enabled = false; // 꺼진 단추 안의 글자
                if (!p.isClickable()) continue;
                c.click = true;
                c.enabled &= p.isEnabled();
                c.on |= picked(p);
                break;
            }
            mine[0] = out.size();
            out.add(c);
            refs.add(n);
        }
        for (int[] x : rows) if (x[1] > 0 && x[0] >= 0) out.get(x[0]).more = true;
        if (how == 0) hiddenBoxes = boxes;
        CoachStep.tidy(out); // 1.32 '4' + '명' → '4명', 이름 없는 라디오 단추에 옆 글을 이름으로
        return out;
    }

    private static boolean picked(AccessibilityNodeInfo n) {
        if (n.isSelected() || n.isCheckable() && n.isChecked()) return true;
        CharSequence st = android.os.Build.VERSION.SDK_INT >= 30 ? n.getStateDescription() : null;
        return st != null && st.toString().matches("(?i).*(선택됨|selected).*") && !st.toString().matches("(?i).*(안 ?됨|not).*");
    }

    private int[] screenSize() {
        DisplayMetrics m = getResources().getDisplayMetrics();
        int w = m.widthPixels, h = m.heightPixels;
        try {
            for (AccessibilityWindowInfo x : getWindows()) {
                Rect r = new Rect();
                x.getBoundsInScreen(r);
                w = Math.max(w, r.right);
                h = Math.max(h, r.bottom);
            }
        } catch (RuntimeException ignored) {
            // 기본 크기로
        }
        return new int[]{w, h};
    }

    /** 화면을 덮은 안내·광고 창 닫기. 닫아 봤으면 true. */
    private boolean phonePopup(CoachPolicy.Command cmd, Screen s, boolean hard) {
        CoachStep.Mem m = cmd.book == null ? cmd.pop : cmd.book.mem; // 1.36 다른 일에서도 같은 창은 한 번만 닫아 본다
        if (phoneMoves > CoachBook.PHONE_MOVES) return false;
        List<AccessibilityNodeInfo> roots = new ArrayList<>(appWindows(s.pkg));
        if (roots.size() > 1) roots = new ArrayList<>(roots.subList(0, 1)); // 맨 위 창
        AccessibilityNodeInfo ar = appRoot();
        if (ar != null && !roots.contains(ar)) roots.add(ar);
        int[] z = screenSize();
        for (AccessibilityNodeInfo root : roots) {
            List<AccessibilityNodeInfo> refs = new ArrayList<>();
            List<CoachStep.Cell> c = cells(root, refs);
            CoachStep.Move mv = CoachStep.popupOnce(c, z[0], z[1], m, hard);
            if (mv == null) continue;
            phoneMoves++;
            log("길", "화면을 덮은 창 닫기 — " + mv.why + " (" + CoachStep.digest(c) + ")");
            progress("안내 창을 닫는 중…");
            CoachStep.Cell x = c.get(mv.cell);
            bookTap(refs.get(mv.cell), x.cx(), x.cy(), false, false, s, cmd);
            return true;
        }
        return false;
    }

    /** 전화 예약만 되는 곳: 번호만 넣어 전화 화면을 연다 (거는 건 찰스님). */
    private void telPill(LinearLayout b, String text, int ink, int soft) {
        final String tel = CoachBook.phone(text);
        if (tel.isEmpty()) return;
        b.addView(pill("📞 " + tel, ink, soft, v -> {
            hideBalloon();
            if (!dial(tel)) showMessage("🍽 식당 예약", tel, true);
        }));
    }

    private boolean dial(String tel) {
        try {
            startActivity(new Intent(Intent.ACTION_DIAL, android.net.Uri.parse("tel:" + tel)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    private boolean formStuck; // 1.32 날짜·인원·시간을 고르는 창에서 폰이 막힘 → PC 의 계획(검색어 넣기·닫기)이 아니라 화면을 보고 판단

    private CoachEye.Pic eyeGhost; // 1.44 앞에서 본 예약 창 사진

    private static String ghostForm(CoachBook.Req r) {
        if (r.pressed > 0) return "승인하신 단추를 눌렀는데 이 화면의 글이 안 읽혀 예약이 됐는지는 확인하지 못했어요.";
        return CoachBook.FORM_END + "날짜·인원·시간까지 골랐어요. 여기부터는 이름·전화번호가 있는 화면이라 사진으로 보내지 않았고, 이 화면은 글로도 안 읽혀요. 뒤 화면이 맞으면 [예약하기]만 눌러 주세요.";
    }

    /**
     * 1.44 네이버 지도의 예약 창이 떠 있는데 뒤의 지도만 읽힐 때: 보관분을 비우고 새로 → 다른 창 → '안 보임' 표시까지 → 읽기를 다시 걸기 (2.6초).
     * 돌려주는 값: "" = 이제 읽힘, null = 안 읽힘 → 화면 사진으로, 글 = 끝.
     */
    private String ghost(CoachPolicy.Command cmd, Screen s) {
        CoachStep.Mem m = cmd.book.mem;
        long t0 = System.currentTimeMillis();
        boolean first = !m.ghost, kicked = false;
        if (first) {
            log("화면", "예약 창 대신 뒤의 지도만 읽힘 → 새로 읽기 · " + windowLog());
            progress("🍽 예약 창을 다시 읽는 중…");
        }
        do {
            long dt = System.currentTimeMillis() - t0;
            freshen();
            thru = first ? dt > 900 : thru;
            if (dt > 1700 && !kicked) {
                kicked = true;
                kick();
            }
            List<CoachStep.Cell> c = cells(appRoot(), new ArrayList<>());
            if (CoachStep.shell(c) && first && dt > 400) for (AccessibilityNodeInfo x : appWindows(s.pkg)) {
                if (x == null || guarded(x)) continue;
                List<CoachStep.Cell> e = read(x, new ArrayList<>(), 1);
                if (CoachStep.blank(e) || CoachStep.shell(e)) continue;
                altRoot = x;
                altFirst = true;
                innerOn(x, 1, CoachStep.texts(c), CoachStep.texts(e)); // 1.47 읽힌 그 방법으로 계속 읽는다 (다음 읽기가 옛 방법으로 돌아가 30초를 맴돌았다)
                c = e;
                break;
            }
            if (!CoachStep.shell(c) && !CoachStep.blank(c)) {
                if (m.ghostAt == phoneMoves) m.ghosts++;
                else m.ghosts = 0;
                m.ghostAt = phoneMoves;
                if (m.ghosts >= 2) { // 1.47 읽었다는데 다음에 또 지도만 읽힘 → 되풀이하지 않고 사진으로
                    log("화면", "읽혔다가 다시 지도만 읽히기를 되풀이 → 화면 사진을 보고 고름");
                    m.ghost = true;
                    eyeGhost = null;
                    return null;
                }
                log("화면", "예약 창이 읽힘 (" + (altFirst ? "다른 창에서" : thru ? "'안 보임' 표시까지 읽어" : kicked ? "읽기를 다시 걸어" : "새로 읽으니") + ", " + dt / 100 / 10.0 + "초) — " + CoachStep.digest(c));
                m.ghost = false;
                m.opening = 0;
                stillAt = 0;
                return "";
            }
            if (first && !sleep(200)) return "■ 멈췄어요.";
        } while (first && System.currentTimeMillis() - t0 < 2600);
        if (first) {
            thru = false;
            m.ghost = true;
            eyeGhost = null;
            log("화면", "예약 창이 글로는 안 읽힘 → 화면 사진을 보고 고름");
        }
        if (m.gWent) return ghostForm(cmd.book);
        return null;
    }

    private long waitFrom; // 1.35 이어서 기다리기 시작한 때 (기다리기 횟수는 2초에 한 번씩만 센다)
    private String waitWhy = "";

    /** 뻔한 단계 하나. null = 모르는 화면(PC 에 묻기), "" = 했음, 글 = 끝. */
    private String phoneStep(CoachPolicy.Command cmd, Screen s) {
        if (phoneMoves > CoachBook.PHONE_MOVES) return null;
        CoachBook.Req r = cmd.book;
        if (r.cancel) return cancelStep(cmd, s); // 1.36
        if (r.pressed >= 2) { // 1.32 마지막 단추를 누른 뒤에는 완료 화면이 뜨는지부터 본다 (또 누르지 않는다)
            String f = afterPress(cmd, s);
            if (f != null) return f;
        }
        List<AccessibilityNodeInfo> refs = new ArrayList<>();
        List<CoachStep.Cell> c = seen(refs);
        for (int i = 0; i < 12 && CoachStep.choosing(c) && System.currentTimeMillis() - stillAt > 350; i++) { // 1.29 고르는 창이 다 올라오고 멈춘 뒤에 누른다 (움직이는 동안 누르면 인원이 처음 값 2명에 머문다)
            String at = CoachStep.look(c);
            if (!sleep(200)) return "■ 멈췄어요.";
            refs = new ArrayList<>();
            c = cells(appRoot(), refs);
            if (CoachStep.look(c).equals(at)) break;
        }
        if (otherSoon(c, s.pkg)) {
            refs = new ArrayList<>();
            c = cells(appRoot(), refs);
        }
        if (r.pressed == 1 && r.mem.time) { // 1.44 '예약하기'가 마지막이었던 앱(네이버): 완료 글이 떠 있는데 다음 창을 20초 기다리던 것
            StringBuilder b = new StringBuilder();
            for (CoachStep.Cell x : c) b.append(x.s()).append('\n');
            if (CoachBook.doneScreen(r, b.toString())) return "✅ 예약 완료 화면을 확인했어요.";
        }
        if (r.pressed == 1 && !"catch".equals(r.kind) && CoachStep.payPage(c)) { // 1.47 '예약하기'가 마지막이 아니라 결제 화면으로 넘어감 → 여기서부터는 찰스님이
            log("화면", "결제 화면 · " + CoachStep.digest(c));
            return CoachBook.PAY_END + " — 여기까지 해 뒀어요. 내용을 보고 직접 결제해 주세요 (코치는 결제하지 않아요).";
        }
        if (!"catch".equals(r.kind) && r.pressed < 2 && !r.mem.label.isEmpty() && CoachStep.shell(c)) return ghost(cmd, s); // 1.44
        r.mem.ghost = false;
        if (thruSheet && !CoachStep.choosing(c)) { // 고르는 창을 떠났으면 다시 보통 읽기로
            thru = thruSheet = false;
            c = cells(appRoot(), refs = new ArrayList<>());
        }
        if ("catch".equals(r.kind) && r.pressed < 2 && !r.mem.time && !r.mem.form && CoachStep.timeless(c)) { // 1.45 (기록 23:18:00~49: 시간표가 화면에는 떠 있는데 글로는 안 읽혀 49초) 기다리기만 하지 않고 새로 읽는다
            long now = System.currentTimeMillis();
            if (r.mem.bareAt == 0) r.mem.bareAt = now;
            long dt = now - Math.max(r.mem.bareAt, r.mem.choseAt);
            String how = "";
            if (dt > 900 && now - bareFresh > 1200) {
                bareFresh = now;
                freshen();
                c = cells(appRoot(), refs = new ArrayList<>());
                how = "보관분을 비우고";
            }
            if (dt > 2400 && !thru && CoachStep.timeless(c)) {
                thru = true;
                List<AccessibilityNodeInfo> r2 = new ArrayList<>();
                List<CoachStep.Cell> d = cells(appRoot(), r2);
                if (CoachStep.choosing(d) && !CoachStep.timeless(d)) {
                    c = d;
                    refs = r2;
                    thruSheet = true;
                    how = "'안 보임' 표시까지";
                } else thru = false;
            }
            if (!CoachStep.timeless(c)) log("화면", "시간표가 안 읽히다가 " + how + " 읽으니 나옴 (" + dt / 100 / 10.0 + "초)");
            else if (dt > (r.mem.unreadOnce ? 2000 : 4500)) {
                if (!r.mem.unreadOnce) log("화면", "시간표가 글로는 안 읽힘 → 인원·날짜를 고른 뒤 바로 화면 사진으로");
                r.mem.unread = r.mem.unreadOnce = true;
            } else r.mem.unread = false;
        } else {
            r.mem.bareAt = 0;
            r.mem.unread = false;
        }
        final String look = CoachStep.look(c);
        int[] z = screenSize();
        int asks = r.mem.lost.isEmpty() ? -1 : CoachStep.asking(c);
        if (asks >= 0) { // 1.36 (영상 13:22) '내일 방문이 맞으신가요?' 창에서 못 읽은 것이 있다 → 화면에 안 보인다고 표시된 칸까지 읽는다
            c = new ArrayList<>(c);
            deepRead(refs.get(asks), c, refs, z, r.mem);
        }
        if (r.mem.time && CoachStep.inForm(c, z[1], r.mem) && r.mem.first("첫 신청서")) log("화면", "첫 화면 " + CoachStep.formLog(c)); // 1.42
        if (r.mem.time && r.pressed < 2 && r.mem.eyes < 24 && CoachStep.inForm(c, z[1], r.mem) && (r.redo || CoachStep.wantEyes(c, z[0], z[1]))) { // 1.42 신청이 안 받아졌거나, '[필수]' 글은 있는데 누를 칸이 안 읽힘 → 눈으로 본다
            c = new ArrayList<>(c);
            refs = new ArrayList<>(refs);
            eyeForm(c, refs, z, r.mem);
        }
        if (r.mem.time && !r.redo && r.okAt == 0 && !CoachStep.look(c).equals(r.mem.bottom) && CoachStep.inForm(c, z[1], r.mem) && atBottom()) r.mem.bottom = CoachStep.look(c); // 1.35 신청서의 맨 아래 → 한 번 더 밀어 보지 않는다
        if (!r.searched && !r.query.isEmpty() && !r.mem.entered && CoachStep.shows(c, r.query, z[1]) && CoachStep.listed(c, z[1])) r.searched = true; // 1.30 검색 주소로 열려 이미 결과가 보임
        if (!r.searched && !r.query.isEmpty() && r.mem.sheets > 0 && CoachStep.resultPage(c) && CoachStep.shows(c, r.query, z[1]) && !r.now.isEmpty() && !CoachStep.alike(r.now, c, r.query, z[1]).isEmpty()) r.searched = true; // 1.31 목록은 안 펴졌어도 지도 위에 가게 이름이 보임
        int[] n0 = r.mem.counts();
        java.util.Set<String> t0 = new java.util.HashSet<>(r.mem.tried);
        CoachStep.Move mv = CoachStep.next(r, c, z[0], z[1], r.mem, java.time.LocalDate.now());
        if (r.slim.isEmpty() && r.pressed == 0 && !r.mem.shop && !r.now.isEmpty() && (r.searched || CoachStep.shows(c, r.query, z[1])) // 1.46 말씀하신 이름 그대로는 없고, 뒤에 잘못 붙은 낱말을 빼면 있음 → 그 이름으로
                && (mv == null || mv.kind.equals(CoachStep.END) || mv.kind.equals(CoachStep.REQUERY) || (r.mem.downs > 0 || r.mem.waits > 1) && mv.kind.matches(CoachStep.WAIT + "|" + CoachStep.DOWN + "|" + CoachStep.SHEET))) {
            String sl = CoachBook.slim(r);
            if (!sl.isEmpty() && CoachStep.shopCells(c, r.now, r.query, z[1]).isEmpty() && (!CoachStep.shopCells(c, sl, r.query, z[1]).isEmpty() || !CoachStep.alike(sl, c, r.query, z[1]).isEmpty())) {
                log("길", "'" + r.now + "'은(는) 없고 '" + sl + "'은(는) 있음 → 그 이름으로");
                r.note = "'" + r.now + "'(으)로는 안 나와서 '" + sl + "'(으)로 찾았어요.";
                r.slim = r.now = sl;
                r.place = sl;
                r.mem = new CoachStep.Mem();
                return "";
            }
        }
        if (mv == null && (r.searched || CoachStep.resultPage(c) && CoachStep.shows(c, r.query, z[1])) && !r.reco && r.pressed == 0 && !r.mem.shop && !r.now.isEmpty()) { // 1.29 그 가게는 없고 이름이 비슷한 가게만 → 고르지 않고 묻는다
            List<String> al = CoachStep.alike(r.now, c, r.query, z[1]);
            if (!al.isEmpty() && CoachStep.shopCells(c, r.now, r.query, z[1]).isEmpty()) {
                List<CoachBook.Branch> got = new ArrayList<>(); // 1.31 첫 곳만 보고 묻지 않는다 (기록 23:41:58: 바로 아래에 '문정송도갈비'가 있었는데 '송파가락점'만 물음)
                for (String x : al) CoachBook.add(got, CoachBook.Branch.alike(x, CoachStep.regionOf(x, c)));
                if (settleOn(cmd, r, got)) return ""; // 1.35 '송도갈비 문정역점' = 이 앱의 '문정송도갈비' (틀림없는 하나면 바로)
                phoneMoves++;
                until(look, 0, 700);
                if (planStop) return "■ 멈췄어요.";
                java.util.Set<String> last = null;
                for (int k = 0; k < 5; k++) {
                    c = cells(appRoot(), new ArrayList<>());
                    if (!CoachStep.shopCells(c, r.now, r.query, z[1]).isEmpty()) return ""; // 찾던 그 가게가 나옴
                    for (String x : CoachStep.alike(r.now, c, r.query, z[1])) CoachBook.add(got, CoachBook.Branch.alike(x, CoachStep.regionOf(x, c)));
                    if (settleOn(cmd, r, got)) return "";
                    java.util.Set<String> now = new java.util.HashSet<>();
                    for (CoachStep.Cell x : c) now.add(x.s());
                    if (now.equals(last) || got.size() >= CoachBook.ASK_MAX) break;
                    last = now;
                    if (k == 0) progress("🔎 비슷한 이름의 가게를 더 찾는 중…");
                    if (!sheetUp(1)) return "■ 멈췄어요.";
                }
                al.clear();
                for (CoachBook.Branch x : got) {
                    al.add(x.label());
                    CoachBook.add(r.known, x);
                }
                CoachBook.rank(r, got);
                r.asked.clear();
                for (CoachBook.Branch x : got) if (!r.skip.contains(x.key()) && r.asked.size() < CoachBook.ASK_MAX) r.asked.add(x);
                log("길", "'" + r.now + "' 없음, 비슷한 이름 " + al + (r.asked.isEmpty() ? " (이미 물어본 곳)" : " → 물어봄"));
                return r.asked.isEmpty() ? "❓ 예약불가: 그 가게가 검색에 안 나옴" : CoachBook.BRANCH_END;
            }
        }
        if (r.kind.equals("catch") && r.ref.isEmpty() && r.mem.shop && !r.now.isEmpty() && !r.mem.form && !CoachStep.choosing(c) && CoachStep.titled(c, r.now) && r.mem.first("번호" + r.mem.sheets)) { // 1.35 다음에는 검색하지 않게 가게 번호를 읽어 둔다
            r.ref = shopRef();
            log("배운", r.ref.isEmpty() ? "가게 번호를 못 읽음" : "가게 번호를 읽음 (다음에 바로 열려고)");
        }
        if (r.fast && mv != null && CoachStep.PRESS.equals(mv.kind) && mv.ask) { // 1.35 기억한 번호로 열린 곳의 이름이 다름 → 번호를 잊고 이름으로 다시
            log("배운", "기억한 주소가 다른 가게를 엶 (" + CoachPolicy.cut(r.note, 60) + ") → 이름으로 찾기");
            forgetRef(r.ref);
            r.fast = false;
            r.ref = r.note = "";
            r.mem = new CoachStep.Mem();
            r.searched = bookApp != null && openBookApp(bookApp, r.query) && bookSearched;
            phoneMoves++;
            return landed(bookApp, r.query, 2500) ? "" : "■ 멈췄어요.";
        }
        if (mv == null) mv = CoachStep.seek(r, c, r.query, z[1], r.mem); // 1.30 가게가 안 보이면 폰이 검색·기다리기·목록 끌어올리기
        if (mv != null && CoachStep.WAIT.equals(mv.kind) && blankAt > 0 && System.currentTimeMillis() - blankAt > 3000 && CoachStep.blank(c) && (r.mem.form || r.mem.time || r.mem.sheet)
                && blindWait++ < 2 && peek(s)) return ""; // 뜨기를 기다리는 동안에도 3초 넘게 비어 있으면 '안 보임' 칸까지 읽어 본다 (안 되면 하던 대로 기다린다)
        if (mv != null && CoachStep.WAIT.equals(mv.kind) && blankAt > 0 && System.currentTimeMillis() - blankAt > 3000 && CoachStep.blank(c) && !r.mem.form && !r.mem.time && !r.cancel && r.pressed == 0
                && !r.mem.tried.contains("빈화면사진")) { // 1.39 뜨기를 기다리는데 글이 없음: 정말 덜 뜬 것인지(흰 화면) 그림 광고처럼 글 없이 떠 있는 것인지 눈으로 본다 (이 사진은 보내지 않는다)
            if (peek(s)) return "";
            if (planStop) return "■ 멈췄어요.";
            if (painted(s)) {
                r.mem.tried.add("빈화면사진");
                log("사진", "글은 하나도 안 읽히는데 화면에는 떠 있음 → 기다리지 않고 화면 사진으로");
                return null;
            }
            blankAt = System.currentTimeMillis();
        }
        if (mv == null && r.pressed < 2 && CoachStep.blank(c)) { // 1.37 (기록 17:10:31) 0칸은 막힌 것이 아니라 못 읽은 것
            String b = blind(cmd, s);
            if (b != null) return b;
        }
        formStuck = mv == null && r.pressed < 2 && (CoachStep.choosing(c) || r.mem.time);
        if (formStuck) r.mem.title = r.mem.time ? CoachStep.pickAsk(c) : "";
        if (mv == null) {
            log("화면", formStuck ? "고르는 창에서 막힘 — " + CoachStep.need(r, r.mem) + " · " + CoachStep.digest(c) : "폰이 모르는 화면 → PC: " + CoachStep.digest(c));
            return null;
        }
        boolean idle = CoachStep.WAIT.equals(mv.kind);
        if (!idle) {
            waitFrom = 0;
            waitWhy = "";
        }
        if (!idle || !mv.why.equals(waitWhy)) log("길", "폰이 직접 — " + mv.why);
        if (idle) { // 1.35 화면이 바뀌면 바로, 안 바뀌면 1.3초까지. 횟수는 정말 2초를 기다렸을 때만 센다 (느린 인터넷에서 예전만큼 기다리게)
            long now = System.currentTimeMillis();
            if (waitFrom == 0) waitFrom = now;
            waitWhy = mv.why;
            if (r.mem.time && r.mem.choseAt >= 0 && mv.why.startsWith("고른 시간으로") && r.mem.after <= 5 && r.mem.first("기다림 기록")) log("화면", "기다리는 중의 화면: " + CoachStep.formLog(c)); // 1.44 무엇이 떠 있는데 못 알아본 것인지
            progress("🍽 " + CoachPolicy.cut(mv.why, 40));
            until(look, 0, mv.max > 0 ? mv.max : 1300);
            if (planStop) return "■ 멈췄어요.";
            if (mv.max > 0) return ""; // 1.36 얼마나 기다렸는지 CoachStep 이 시계로 센다
            if (System.currentTimeMillis() - waitFrom < 2000) {
                r.mem.restore(n0);
                r.mem.tried.retainAll(t0);
            } else {
                waitFrom = 0;
                phoneMoves++;
            }
            return "";
        }
        phoneMoves++;
        if (CoachStep.END.equals(mv.kind)) {
            log("화면", CoachStep.digest(c));
            r.own = true;
            return "❓ 예약불가: " + mv.why;
        }
        if (CoachStep.GOODS.equals(mv.kind)) { // 1.47
            log("화면", mv.why + " · " + CoachStep.digest(c));
            r.own = true;
            return CoachBook.GOODS_END + mv.why;
        }
        if (CoachStep.HELP.equals(mv.kind)) { // 1.36 두 가지로 눌러도 안 넘어가는 단추: 찰스님이 한 번 눌러 주시면 이어서 한다
            log("동작", mv.why + " 이(가) 안 눌림 → 한 번 눌러 달라고 부탁하고 지켜봄 · " + CoachStep.digest(c));
            progress("👆 뒤 화면의 " + mv.why + "을(를) 한 번 눌러 주세요 — 넘어가면 제가 이어서 할게요");
            int gone = 0;
            boolean win = CoachStep.asking(c) >= 0; // 확인 창의 단추인지, 목록의 가게인지
            for (long at = System.currentTimeMillis(); System.currentTimeMillis() - at < (win ? 45_000 : 20_000) && !planStop && gone < 2 && sleep(250); ) {
                List<CoachStep.Cell> e = cells(appRoot(), new ArrayList<>());
                gone = (win ? CoachStep.asking(e) < 0 : CoachStep.opened(c, e, z[1])) ? gone + 1 : 0;
            }
            if (planStop) return "■ 멈췄어요.";
            if (gone < 2 && !win) {
                log("동작", "눌러 주시지 않아 여기까지");
                r.own = true;
                return "❓ 예약불가: 가게 " + mv.why + "을(를) 여러 번 눌러도 열리지 않음";
            }
            if (gone < 2) return CoachBook.CHOOSE_END + mv.why + " 단추가 제 누르기에는 안 눌리는 상태";
            log("동작", "찰스님이 눌러 주셔서 이어서 함");
            stillAt = 0;
            return "";
        }
        if (CoachStep.ASK.equals(mv.kind)) { // 1.35 신청서에서 찰스님이 정할 것
            log("화면", CoachStep.formLog(c));
            return CoachBook.FORM_END + mv.why;
        }
        progress("🍽 " + CoachPolicy.cut(mv.why, 40));
        boolean sheet = CoachStep.SHEET.equals(mv.kind); // 이때 cell 은 몇 번째 높이인지
        CoachStep.Cell x = mv.cell < 0 || sheet ? null : c.get(mv.cell);
        AccessibilityNodeInfo n = mv.cell < 0 || sheet ? null : refs.get(mv.cell);
        String res = null;
        switch (mv.kind) {
            case CoachStep.UP:
                scroll("up");
                until(look, 60, 900);
                break;
            case CoachStep.DOWN:
                if (mv.cell >= 0) { // 위에 뜬 창 안을 손가락으로 밀어 올린다
                    Path u = new Path();
                    u.moveTo(z[0] * 0.5f, z[1] * 0.70f);
                    u.lineTo(z[0] * 0.5f, z[1] * 0.45f);
                    gesture(new GestureDescription.Builder().addStroke(new GestureDescription.StrokeDescription(u, 0, 450)).build(), z[0] * 0.5f, z[1] * 0.70f);
                } else scroll("down");
                until(look, 60, r.mem.form ? 450 : 900); // 밀기가 끝난 뒤라 신청서는 0.45초면 바닥인지 안다
                break;
            case CoachStep.MIDDLE: // 1.35 그 가게 줄이 가운데로 오게 민다
                toMiddle(x, z);
                until(look, 60, 900);
                break;
            case CoachStep.SHEET:
                res = sheetUp(mv.cell, mv.from) ? null : "■ 멈췄어요.";
                break;
            case CoachStep.TYPE:
                res = searchType(n, x, r);
                break;
            case CoachStep.ENTER:
                res = searchEnter(r);
                break;
            case CoachStep.TICK:
                res = tickBox(mv.why, CoachStep.boxText(c, mv.cell), x, n, s, cmd);
                break;
            case CoachStep.FILL:
                boolean put = n != null && putText(n, String.valueOf(r.answers.get(mv.why)));
                log("동작", "신청서에 답 적기 " + (put ? "됨" : "실패"));
                until(look, 80, 700);
                break;
            case CoachStep.SIGN: // 1.35 확인 카드 한 장: 약관 동의·예약하기·예약 확정까지
                log("화면", CoachStep.formLog(c));
                confirmLook = new String[]{"🍽 예약 확인", "예약 승인"};
                boolean yes;
                try {
                    yes = confirm(CoachBook.confirmText(r, mv.why, bookText(s)), false);
                } finally {
                    confirmLook = null;
                }
                if (!yes) return CoachBook.NO_END;
                r.okAt = System.currentTimeMillis();
                r.okFor = mv.why;
                log("동작", "찰스님 승인 → " + (r.mem.agree.isEmpty() ? "" : "약관 " + r.mem.agree.size() + "개 동의하고 ") + "'" + mv.why + "'");
                break;
            case CoachStep.REQUERY: // 1.31 말을 줄여 다시 찾기
                int nth = r.mem.requeries + 1, hits = r.mem.hitsAll, helps = r.mem.shopHelps;
                r.query = r.more.remove(0);
                r.mem = new CoachStep.Mem();
                r.mem.requeries = nth;
                r.mem.hitsAll = hits;
                r.mem.shopHelps = helps;
                r.searched = false;
                if (bookApp != null && openBookApp(bookApp, r.query)) r.searched = bookSearched;
                res = landed(bookApp, r.query, 2500) ? null : "■ 멈췄어요.";
                break;
            case CoachStep.RETURN:
                performGlobalAction(GLOBAL_ACTION_BACK);
                until(look, 80, 1500);
                if (planStop) return "■ 멈췄어요.";
                break;
            case CoachStep.REOPEN:
                performGlobalAction(GLOBAL_ACTION_BACK);
                until(look, 80, 900);
                if (planStop) return "■ 멈췄어요.";
                if (bookApp != null) openBookApp(bookApp, r.query);
                res = landed(bookApp, r.query, 2500) ? null : "■ 멈췄어요.";
                break;
            case CoachStep.SWIPE:
                int[] ft = CoachStep.inner(mv.from >= 0 ? mv.from : (int) (z[0] * 0.80f), mv.to >= 0 ? mv.to : (int) (z[0] * 0.25f), z[0], Math.max(dp(64), z[0] / 10)); // 1.32 그 줄 안에서 (넓은 화면의 예약 창은 가운데 절반만 쓴다) · 1.43 화면 끝에서 시작하지 않게
                boolean moved = false;
                if (!r.mem.tried.contains("손가락으로 안 넘어감")) {
                    Path p = new Path();
                    p.moveTo(ft[0], x.cy());
                    p.lineTo(ft[1], x.cy());
                    gesture(new GestureDescription.Builder().addStroke(new GestureDescription.StrokeDescription(p, 0, 400)).build(), ft[0], x.cy());
                    moved = until(look, 60, 900);
                    if (moved && !planStop) sleep(180); // 손을 뗀 뒤 조금 더 미끄러진다
                    stillAt = 0;
                }
                if (!moved && !planStop) { // 1.45 줄은 넘어갔는데 글만 옛 자리일 수 있다 → 새로 읽어 보고 (두 번 넘기지 않게)
                    freshen();
                    moved = until(look, 60, 250);
                }
                if (!moved && !planStop && rowScroll(n, ft[1] > ft[0], z)) { // 1.43
                    if (until(look, 60, 900) && r.mem.tried.add("손가락으로 안 넘어감")) log("동작", "손가락으로는 줄이 안 넘어감 → 접근성으로 넘김");
                }
                break;
            case CoachStep.PRESS: // 예약·다음 단추: 마지막 누르기면 click 이 확인 카드를 띄운다
                if (r.mem.form || r.mem.sheet) { // 1.35 신청서(1.36 고르는 창)에서는 이어서 왔으므로 지금 화면으로
                    Screen f = capture(cmd.kind, true, cmd);
                    if (f != null) s = f;
                }
                CoachPolicy.Action a = new CoachPolicy.Action();
                a.type = "click";
                a.targetText = x.s();
                a.confirmRequired = mv.ask;
                pressTarget = n;
                pressCells = r.mem.form ? cells(appRoot(), new ArrayList<>()) : null; // 1.42
                r.held = mv.held;
                try {
                    res = click(a, s, cmd, false);
                } finally {
                    r.held = false;
                }
                if (res != null && CoachPolicy.recover(res) != null) res = null; // 그사이 사라짐 → 다시 보고
                break;
            default:
                boolean when = CoachStep.CHOOSE.equals(mv.kind) && (mv.why.startsWith("인원 ") || mv.why.startsWith("날짜 ")), once = CoachStep.CHOOSE.equals(mv.kind) || mv.why.startsWith("다음 달");
                if (r.mem.sheet && !once) { // 1.36 눌러도 그대로인지는 지금 화면과 견준다
                    Screen f = capture(cmd.kind, true, cmd);
                    if (f != null) s = f;
                }
                tapMax = mv.max;
                res = bookTap(n, x.cx(), x.cy(), false, once, s, cmd);
                tapMax = 0;
                if (when) r.mem.choseAt = System.currentTimeMillis(); // 1.35 이 뒤에 새로 뜬 시간표만 믿는다
                if (res == null && mv.why.startsWith("인원 ") && "catch".equals(r.kind) && r.mem.peeks < 3) { // 1.43 (영상 21:09:22: 2명을 눌렀는데 3명이 골라짐 — 줄이 미끄러지는 중이었음) 글로는 안 읽히므로 그림으로 본다
                    r.mem.peeks++;
                    int got = eyePeople();
                    if (got > 0 && got != r.people) {
                        log("동작", "👁 " + got + "명이 골라져 있음 → " + r.people + "명으로 다시");
                        r.mem.people = false;
                        r.mem.tried.removeIf(k -> k.startsWith("인원줄"));
                    }
                }
                if (res != null && CoachPolicy.recover(res) != null) res = null;
        }
        if (planStop) return "■ 멈췄어요.";
        return res == null ? "" : res;
    }

    /**
     * 1.36 창의 글을 '화면에 안 보임'으로 표시된 칸까지 읽어 m.deep 에 (영상: 창이 다 떠 있는데 일부를 못 읽었다). 제목에서 위로 올라가며 [취소]·[확인]이 다 든 칸을 창으로 본다.
     * [확인]이 그렇게 숨어 있으면 자리를 알아내 누를 수 있는 칸으로 보탠다. 비밀번호 칸은 읽지 않는다.
     */
    private void deepRead(AccessibilityNodeInfo title, List<CoachStep.Cell> c, List<AccessibilityNodeInfo> refs, int[] z, CoachStep.Mem m) {
        if (m.first("깊이" + m.askAt)) freshen(); // 옛 화면을 보고 있었을 수도 있다
        try {
            AccessibilityNodeInfo box = title;
            for (int up = 0; box != null && up < 10; up++, box = box.getParent()) {
                List<String> all = new ArrayList<>();
                AccessibilityNodeInfo ok = null;
                boolean no = false;
                ArrayDeque<AccessibilityNodeInfo> q = new ArrayDeque<>();
                q.push(box);
                for (int k = 0; !q.isEmpty() && k < 400; k++) {
                    AccessibilityNodeInfo n = q.pop();
                    if (n.isPassword()) continue;
                    String t = str(n.getText()).trim(), d = str(n.getContentDescription()).trim();
                    if (!t.isEmpty()) all.add(t);
                    if (!d.isEmpty() && !d.equals(t)) all.add(d);
                    no |= t.equals("취소") || d.equals("취소");
                    if (t.equals("확인") || d.equals("확인")) ok = n;
                    for (int i = n.getChildCount() - 1; i >= 0; i--) {
                        AccessibilityNodeInfo g = n.getChild(i);
                        if (g != null) q.push(g);
                    }
                }
                if (ok == null && !no) continue;
                m.deep.clear();
                m.deep.addAll(all);
                if (ok != null && m.lost.contains("확인")) {
                    Rect b = new Rect();
                    ok.getBoundsInScreen(b);
                    if (b.width() > 20 && b.height() > 20 && b.left >= 0 && b.top >= 0 && b.right <= z[0] && b.bottom <= z[1]) {
                        CoachStep.Cell x = new CoachStep.Cell();
                        x.text = "확인";
                        x.l = b.left;
                        x.t = b.top;
                        x.r = b.right;
                        x.b = b.bottom;
                        x.click = true;
                        c.add(x);
                        refs.add(ok);
                    }
                }
                return;
            }
        } catch (RuntimeException ignored) {
            // 화면이 바뀌는 중 — 다음에
        }
    }

    /**
     * 1.37 (기록 17:10:31: 신청서가 떠 있는데 '글·칸 0' → 다시 읽지도 않고 '막힘'으로 끝냄) 화면이 통째로 비어 읽힐 때.
     * 새로 읽기 → 다른 창·붙잡아 둔 칸에서 거슬러 올라가기 → '안 보임' 표시까지 → 살짝 밀어 깨우기 → 그래도면 한 번 눌러 달라고 하고 지켜보다 이어서.
     * 돌려주는 값: "" = 다시 읽힘, 글 = 끝, null = 아직 고르기 전의 빈 화면(뜨는 중일 수 있음) → 하던 대로.
     */
    private String blind(CoachPolicy.Command cmd, Screen s) {
        CoachBook.Req r = cmd.book;
        CoachStep.Mem m = r.mem;
        boolean was = m.form || m.time || m.sheet || !m.label.isEmpty(); // 조금 전까지 읽히던 예약 창 (또는 예약 단추를 눌러 연 창)
        if (!was && !m.first("빈화면" + m.sheets)) return null;
        phoneMoves++;
        log("화면", "글이 하나도 안 읽힘 → 다시 읽기 · " + windowLog());
        progress("🍽 화면을 다시 읽는 중…");
        int[] z = screenSize();
        long t0 = System.currentTimeMillis();
        String how = "기다리니";
        boolean kicked = false;
        int nudges = 0;
        if (was && m.blinds++ < 4) while (System.currentTimeMillis() - t0 < 6000) {
            long dt = System.currentTimeMillis() - t0;
            if (dt > 300 && altRoot == null && otherRoot(s.pkg)) how = "다른 창에서";
            else if (dt > 1200 && !readAll) {
                readAll = true;
                how = "'안 보임' 표시까지 읽어";
            } else if (dt > 2000 + nudges * 1500L && nudges < 2) { // 손가락으로 살짝 밀었다 놓기 (누르지 않는다)
                float y0 = nudges++ % 2 == 0 ? 0.42f : 0.52f, y1 = 0.94f - y0;
                Path p = new Path();
                p.moveTo(z[0] * 0.5f, z[1] * y0);
                p.lineTo(z[0] * 0.5f, z[1] * y1);
                gesture(new GestureDescription.Builder().addStroke(new GestureDescription.StrokeDescription(p, 0, 260)).build(), z[0] * 0.5f, z[1] * y0);
                how = "살짝 밀어 깨우니";
            } else if (dt > 4500 && !kicked) {
                kicked = true;
                kick();
                how = "읽기를 다시 걸어";
            }
            if (awake(how, t0)) return "";
            if (!sleep(120)) return "■ 멈췄어요.";
        }
        else for (int i = 0; i < 12; i++) {
            if (awake(how, t0)) return "";
            if (!sleep(120)) return "■ 멈췄어요.";
        }
        if (!was) return null;
        if (!m.form && !m.time && !r.cancel && m.first("빈화면사진") && eyeNo(s).isEmpty()) { // 1.39 글은 안 읽혀도 눈에는 보인다 (신청서 전 단계만 — 신청서에는 이름·전화번호가 있다)
            log("사진", "글이 끝내 안 읽힘 → 화면 사진으로 봄");
            return null;
        }
        // 끝내 안 읽힘: 앱은 멀쩡하니 찰스님이 눌러 주시면 된다. 지켜보다가 읽히는 화면이 나오면 이어서 한다.
        String todo = m.form ? "[필수] 동의에 체크하고 [예약하기]를" : "다음 단추를";
        boolean can = !r.again && bookApp != null && "catch".equals(bookApp[2]) && !r.ref.isEmpty(); // 가게 번호를 알면 앱을 새로 열어 한 번 더 할 수 있다
        if (can && !m.form) return CoachBook.BLIND_END + "예약 창"; // 잡아 둔 자리가 없으니 묻지 않고 바로 새로
        log("동작", "계속 안 읽힘 → 직접 눌러 달라고 부탁하고 지켜봄 · " + windowLog());
        progress("👆 이 화면만 제가 글을 못 읽고 있어요. " + todo + " 눌러 주세요" + (can ? " (30초 안에 안 누르시면 제가 새로 열어 다시 할게요)" : " — 넘어가면 제가 이어서 볼게요"));
        int ok = 0;
        for (long at = System.currentTimeMillis(); System.currentTimeMillis() - at < (can ? 30_000 : 60_000); ) {
            if (!sleep(250)) return "■ 멈췄어요.";
            List<CoachStep.Cell> c = cells(appRoot(), new ArrayList<>());
            ok = CoachStep.blank(c) ? 0 : ok + 1;
            if (ok < 2) continue;
            Screen e = capture("", true, cmd);
            String text = bookText(e);
            if (CoachBook.busy(text) && ok < 60) continue; // 예약을 진행하는 중
            if (CoachBook.doneScreen(r, text)) return "✅ 예약 완료 화면을 확인했어요.";
            if (CoachCancel.booked(r, c, z[0], z[1], java.time.LocalDate.now()) == 1) {
                r.listed = true;
                return "✅ 예약 목록에 들어간 것을 확인했어요.";
            }
            log("동작", "다시 읽혀서 이어서 함 — " + CoachStep.digest(c));
            stillAt = 0;
            return "";
        }
        log("동작", "눌러 주시지 않아 여기까지");
        return CoachBook.BLIND_END + (m.form ? "예약 신청서" : "예약 창");
    }

    private int blindWait;

    /** 기다리는 중에 잠깐: 다른 창 → '안 보임' 표시까지 → 살짝 밀기 (1.2초). 읽히면 true. */
    private boolean peek(Screen s) {
        long t0 = System.currentTimeMillis();
        boolean all = readAll;
        String how = "다른 창에서";
        if (altRoot == null) otherRoot(s.pkg);
        if (awake(how, t0)) return true;
        readAll = true;
        for (int i = 0; i < 6; i++) {
            if (awake("'안 보임' 표시까지 읽어", t0)) return true;
            if (!sleep(200)) return true;
        }
        readAll = all;
        return false;
    }

    /** 글이 다시 읽히는지. 읽히면 어떻게 읽혔는지 남긴다 (다음에 까닭을 알 수 있게). */
    private boolean awake(String how, long from) {
        List<CoachStep.Cell> c = cells(appRoot(), new ArrayList<>());
        if (CoachStep.blank(c)) return false;
        log("화면", "다시 읽힘 (" + how + ", " + (System.currentTimeMillis() - from) / 100 / 10.0 + "초) — " + CoachStep.digest(c));
        stillAt = 0;
        return true;
    }

    /** 1초 넘게 비어 읽히면 (새 창이 뜨는 중일 수도 있어 1초는 그냥 둔다) 다른 창에서 읽게 바꾼다. 바꿨으면 true → 다시 읽기. */
    private boolean otherSoon(List<CoachStep.Cell> c, String pkg) {
        long now = System.currentTimeMillis();
        if (!CoachStep.blank(c)) blankAt = 0;
        else if (blankAt == 0) blankAt = now;
        else if (altRoot == null && now - blankAt > 1000 && otherRoot(pkg)) {
            log("화면", "맨 위 창이 비어 있어 다른 창에서 읽음 · " + windowLog());
            return true;
        }
        return false;
    }

    /** 맨 위 창이 비었을 때: 같은 앱의 다른 창, 또는 아까 읽힌 칸에서 거슬러 올라간 맨 위. 읽히면 altRoot 로 둔다. */
    private boolean otherRoot(String pkg) {
        List<AccessibilityNodeInfo> l = new ArrayList<>(appWindows(pkg));
        try {
            List<AccessibilityNodeInfo> old = lastRefs;
            for (int i = 0, tries = 0; i < old.size() && tries < 6; i += Math.max(1, old.size() / 6), tries++) {
                AccessibilityNodeInfo n = old.get(i), p;
                if (n == null || !pkg.contentEquals(str(n.getPackageName())) || !n.refresh()) continue;
                for (int up = 0; up < 60 && (p = n.getParent()) != null; up++) n = p;
                n.refresh();
                l.add(n);
                break;
            }
        } catch (RuntimeException ignored) {
            // 그 칸들은 이제 없다
        }
        for (AccessibilityNodeInfo x : l) {
            if (x == null || guarded(x) || CoachStep.blank(read(x, new ArrayList<>(), 1))) continue;
            altRoot = x;
            return true;
        }
        return false;
    }

    /** 창마다 몇 칸인지 (글은 남기지 않는다): 비어 읽힌 까닭을 기록으로 가려낼 수 있게. */
    private String windowLog() {
        StringBuilder b = new StringBuilder();
        try {
            AccessibilityNodeInfo top = appRoot();
            b.append("앞 창 ").append(count(top));
            for (AccessibilityWindowInfo w : getWindows()) {
                if (w.getType() != AccessibilityWindowInfo.TYPE_APPLICATION || b.length() > 400) continue;
                AccessibilityNodeInfo x = w.getRoot();
                b.append(" / ").append(w.isActive() ? "앞" : "뒤").append(w.isFocused() ? "·초점 " : " ").append(x == null ? "비었음" : label(str(x.getPackageName())) + " " + count(x));
            }
            int live = 0;
            List<AccessibilityNodeInfo> old = lastRefs;
            for (int i = 0; i < old.size() && i < 5; i++) if (old.get(i) != null && old.get(i).refresh()) live++;
            b.append(" / 아까 칸 ").append(live).append("/").append(Math.min(5, old.size())).append(" 살아 있음");
        } catch (RuntimeException e) {
            b.append(" (창 목록을 못 읽음)");
        }
        return b.toString();
    }

    private String count(AccessibilityNodeInfo root) {
        if (root == null || guarded(root)) return "-";
        int all = 0, vis = 0, text = 0, lost = 0;
        String web = "";
        ArrayDeque<AccessibilityNodeInfo> q = new ArrayDeque<>();
        q.add(root);
        while (!q.isEmpty() && all < 500) {
            AccessibilityNodeInfo n = q.poll();
            all++;
            if (n.isVisibleToUser()) vis++;
            if (str(n.getText()).length() + str(n.getContentDescription()).length() > 0) text++;
            if (web.isEmpty() && str(n.getClassName()).endsWith("WebView")) web = "·웹 " + (n.isVisibleToUser() ? "" : "안 보임 ") + "자식 " + n.getChildCount();
            for (int i = 0; i < n.getChildCount(); i++) {
                AccessibilityNodeInfo k = n.getChild(i);
                if (k == null) lost++;
                else q.add(k);
            }
        }
        return "칸 " + all + "·보임 " + vis + "·글 " + text + (lost > 0 ? "·못 받은 자식 " + lost : "") + web;
    }

    /** 1.36 예약 취소의 한 단계. null = 모르는 화면(PC 에 묻기), "" = 했음, 글 = 끝 (까닭은 r.undo.code). */
    private String cancelStep(CoachPolicy.Command cmd, Screen s) {
        CoachBook.Req r = cmd.book;
        CoachCancel.Mem m = r.undo;
        List<AccessibilityNodeInfo> refs = new ArrayList<>();
        List<CoachStep.Cell> c = seen(refs);
        if (otherSoon(c, s.pkg)) c = cells(appRoot(), refs = new ArrayList<>()); // 1.37
        int[] z = screenSize();
        final String look = CoachStep.look(c);
        java.time.LocalDate today = java.time.LocalDate.now();
        CoachCancel.Move mv = CoachCancel.next(r, c, z[0], z[1], m, today, System.currentTimeMillis());
        if (mv == null) {
            if (r.pressed < 2 && phonePopup(cmd, s, false)) return "";
            log("화면", "취소 — 폰이 모르는 화면 → PC: " + CoachStep.digest(c));
            return null;
        }
        if (CoachCancel.WAIT.equals(mv.kind)) { // 얼마나 기다렸는지는 CoachCancel 이 시계로 센다
            if (!mv.why.equals(waitWhy)) log("길", "폰이 직접 — " + mv.why);
            waitWhy = mv.why;
            progress("🍽 " + CoachPolicy.cut(mv.why, 40) + "…");
            until(look, 0, 600);
            return planStop ? "■ 멈췄어요." : "";
        }
        waitWhy = "";
        if (CoachCancel.END.equals(mv.kind)) {
            log("화면", "취소 " + m.code + " — " + CoachPolicy.cut(m.text, 120) + (CoachCancel.DONE.equals(m.code) ? "" : " · " + CoachStep.digest(c)));
            return (CoachCancel.DONE.equals(m.code) ? "✅ " : "❓ 취소: ") + m.text;
        }
        if (CoachCancel.WHICH.equals(mv.kind)) {
            log("길", "묻기 — " + mv.why);
            r.choices.clear();
            r.choices.addAll(m.choices);
            m.code = CoachCancel.WHICH;
            return "❓ 취소: 어느 예약인지 여쭤봄";
        }
        if (CoachCancel.TAP.equals(mv.kind) && !m.detail && CoachCancel.window(c) == null && m.hits > 0 && phonePopup(cmd, s, false)) { // 안내 창이 덮고 있으면 먼저 닫는다
            m.hits--;
            return "";
        }
        phoneMoves++;
        log("길", "폰이 직접 — " + CoachPolicy.cut(mv.why, 90));
        progress("🍽 " + CoachPolicy.cut(mv.why, 40));
        CoachStep.Cell x = mv.cell < 0 ? null : c.get(mv.cell);
        AccessibilityNodeInfo n = mv.cell < 0 ? null : refs.get(mv.cell);
        switch (mv.kind) {
            case CoachCancel.OPEN:
                if (bookApp == null || !openUndo(bookApp, "", mv.fresh)) return null;
                break;
            case CoachCancel.SHOW:
                String ref = m.ref;
                m.ref = "";
                if (!openUndo(bookApp, ref, false)) log("동작", "예약 번호 주소를 안 받음");
                break;
            case CoachCancel.DOWN:
                scroll("down");
                until(look, 60, 900);
                break;
            case CoachCancel.BACK:
                stillAt = 0;
                performGlobalAction(GLOBAL_ACTION_BACK);
                until(look, 80, 1200);
                break;
            case CoachCancel.HELP:
                boolean why = CoachCancel.REASONS.equals(mv.why);
                log("길", "눌러도 " + (why ? "안 골라짐" : "안 열림") + " → 한 번 눌러 달라고 부탁하고 지켜봄");
                progress(why ? "👆 뒤 화면에서 취소 사유를 하나 골라 주세요 — 고르시면 제가 이어서 할게요"
                        : "👆 뒤 화면의 " + CoachPolicy.cut(mv.why, 40) + " 예약을 한 번 눌러 주세요 — 열리면 제가 이어서 취소할게요");
                for (long t0 = System.currentTimeMillis(); System.currentTimeMillis() - t0 < 45_000 && !planStop && sleep(300); ) {
                    List<CoachStep.Cell> h = cells(appRoot(), new ArrayList<>());
                    int[] win = CoachCancel.window(h);
                    int g = win == null ? -1 : CoachCancel.goButton(h, win[0], win[1]);
                    if (why ? win == null || win[0] != 2 || g >= 0 && CoachStep.live(h, g) : win != null || CoachCancel.undoButton(h, z[1]) >= 0 && !CoachCancel.listPage(h)) break;
                }
                break;
            case CoachCancel.CARD:
                confirmLook = new String[]{"🍽 예약 취소 확인", "예약 취소하기"};
                boolean yes;
                String card = CoachCancel.cardText(r, m, c, today);
                log("동작", "확인 카드 — " + CoachPolicy.cut(card.replace("\n", " / "), 260));
                try {
                    yes = confirm(card, false);
                } finally {
                    confirmLook = null;
                }
                if (!yes) { // 묻는 창을 열어 두지 않는다: [예약 유지]
                    refs = new ArrayList<>();
                    c = cells(appRoot(), refs);
                    int keep = CoachCancel.window(c) == null ? -1 : CoachCancel.keepButton(c);
                    if (keep >= 0) {
                        log("동작", "하지 않기 → '" + c.get(keep).s() + "'");
                        press(refs.get(keep), c.get(keep).cx(), c.get(keep).cy(), false);
                    }
                    return CoachBook.NO_END;
                }
                m.ok = true;
                log("동작", "찰스님 승인 → '" + mv.why + "'");
                break;
            case CoachCancel.FINAL:
                if (!m.ok || CoachBook.pay(x.s())) return CoachBook.PAY_END + " — 여기는 직접 눌러 주세요.";
                r.pressed = Math.max(r.pressed, mv.level);
                r.before = CoachBook.screenText(s.nodes);
                undoTap(n, x, 0.5, 0.5, mv.level < 2);
                break;
            case CoachCancel.FILL:
                boolean put = n != null && putText(n, mv.why);
                log("동작", "취소 사유 적기 " + (put ? "됨" : "실패"));
                until(look, 80, 700);
                break;
            default: // TAP·PICK
                if (m.ref.isEmpty() && !m.detail && m.hits == 1) m.ref = undoRef(n);
                undoTap(n, x, mv.fx, mv.fy, CoachCancel.TAP.equals(mv.kind));
        }
        return planStop ? "■ 멈췄어요." : "";
    }

    /** 1.36 취소 화면의 누르기: 손가락으로, 그대로면(twice) 접근성 누르기로 한 번 더. 정말 취소되는 마지막 단추는 한 번만. */
    private void undoTap(AccessibilityNodeInfo n, CoachStep.Cell c, double fx, double fy, boolean twice) {
        Rect b = new Rect(c.l, c.t, c.r, c.b);
        try {
            if (n != null && n.refresh() && shown(n)) {
                Rect q = new Rect();
                n.getBoundsInScreen(q);
                if (!q.isEmpty()) b = q;
            }
        } catch (RuntimeException ignored) {
            // 읽어 둔 자리로
        }
        int x = b.left + (int) (b.width() * fx), y = b.top + (int) (b.height() * fy);
        String was = lookNowText();
        stillAt = 0;
        boolean mv = tap(x, y) && until(was, 80, twice ? 1300 : 2500);
        if (mv || planStop || !twice || n == null) return;
        log("동작", "손가락으로 눌러도 그대로 → 접근성 누르기로 한 번 더");
        press(n, x, y, false);
        until(was, 80, 1300);
    }

    private static final java.util.regex.Pattern UNDO_REF = java.util.regex.Pattern.compile("/reservation/detail/([A-Za-z0-9_\\-]{6,60})");

    /** 카드에 붙은 예약 상세 주소의 번호 (없으면 빈 글). */
    private static String undoRef(AccessibilityNodeInfo n) {
        try {
            ArrayDeque<AccessibilityNodeInfo> q = new ArrayDeque<>();
            AccessibilityNodeInfo p = n;
            for (int i = 0; p != null && i < 4; i++, p = p.getParent()) q.add(p);
            if (n != null) for (int i = 0; i < n.getChildCount(); i++) if (n.getChild(i) != null) q.add(n.getChild(i));
            for (AccessibilityNodeInfo k : q) {
                Bundle x = k.getExtras();
                CharSequence u = x == null ? null : x.getCharSequence("AccessibilityNodeInfo.targetUrl");
                java.util.regex.Matcher m = UNDO_REF.matcher(u == null ? "" : u);
                if (m.find()) return m.group(1);
            }
        } catch (RuntimeException ignored) {
            // 못 읽음
        }
        return "";
    }

    /** 1.36 예약 목록(ref 가 있으면 그 예약의 상세)을 주소로 연다. fresh = 앱을 처음부터 새로 띄워 위에 남은 창까지 없앤다. */
    private boolean openUndo(String[] app, String ref, boolean fresh) {
        bookApp = app;
        String was = app[0].equals(currentPkg()) ? lookNowText() : "";
        stillAt = 0;
        String url = "catch".equals(app[2]) ? "https://app.catchtable.co.kr/ct/" + (ref.isEmpty() ? "mydining/my/planned" : "customer/reservation/detail/" + ref)
                : "naver".equals(app[2]) ? "naversearchapp://inappbrowser?url=" + android.net.Uri.encode("https://m.booking.naver.com/my/bookings") + "&target=new&version=6" : "";
        boolean ok = false;
        if (!url.isEmpty()) {
            Intent i = new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | (fresh ? Intent.FLAG_ACTIVITY_CLEAR_TASK : 0));
            i.setPackage(app[0]);
            anew(i);
            try {
                startActivity(i);
                ok = true;
                log("동작", app[1] + "의 예약 " + (ref.isEmpty() ? "목록" : "상세") + "을 주소로 엶" + (fresh ? " (앱을 새로)" : ""));
            } catch (RuntimeException e) {
                log("동작", app[1] + "이(가) 예약 목록 주소를 안 받음 → 앱을 열고 찾아감");
            }
        }
        if (!ok) {
            Intent l = getPackageManager().getLaunchIntentForPackage(app[0]);
            if (l == null) return false;
            l.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | (fresh ? Intent.FLAG_ACTIVITY_CLEAR_TASK : Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED));
            try {
                startActivity(l);
            } catch (RuntimeException e) {
                return false;
            }
        }
        if (!was.isEmpty()) until(was, 250, 2200); // 같은 앱 안에서 바뀌는 중 (이미 그 목록이면 그대로일 수 있다)
        return landed(app, "", 3000);
    }

    /** 1.35 비슷한 이름 가운데 말한 동네의 그 가게가 틀림없이 하나면 그곳으로 정한다 (이 앱에서만). */
    private boolean settleOn(CoachPolicy.Command cmd, CoachBook.Req r, List<CoachBook.Branch> got) {
        CoachBook.Branch one = CoachBook.sure(r, got);
        if (one == null || r.skip.contains(one.key())) return false;
        String was = CoachBook.brand(r);
        CoachBook.settle(r, one, r.appLabel);
        cmd.goal = CoachPolicy.cut(CoachBook.goal(r), CoachPolicy.GOAL_MAX);
        log("길", "'" + was + "' = 이 앱의 '" + one.label() + "' → 이 가게로 (확인 카드에 이름을 보여 드림)");
        progress("🍽 " + one.label() + "(으)로 볼게요…");
        return true;
    }

    private List<CoachStep.Cell> pressCells; // 1.42 신청 단추를 누르기 직전의 신청서

    /** 1.42 켜졌는지 글로 못 읽는 칸: 누른 뒤 화면 그림에서 켜졌는지 보고, 꺼져 있으면 다른 방법으로 다시. 돌려주는 값은 기록에 붙일 말. */
    private String eyeTick(CoachStep.Cell x, AccessibilityNodeInfo n) {
        CoachBox.Seen a = eyeBox(x);
        if (a == null || a.on == 0) return " (켜졌는지 못 읽음)";
        if (a.on > 0) return " (👁 켜진 것을 봄)";
        for (int i = 0; i < 2 && !planStop; i++) {
            if (i == 0) tap(a.cx(), a.cy());
            else if (n == null || !press(n, a.cx(), a.cy(), false)) break;
            sleep(330);
            CoachBox.Seen b = eyeBox(x);
            if (b == null || b.on == 0) return " (켜졌는지 못 읽음)";
            if (b.on > 0) return " (👁 꺼져 있어서 다시 눌러 켬)";
            if (b.ink < a.ink - 0.04) { // 켜진 모양을 꺼진 것으로 잘못 본 것 → 되돌린다
                tap(b.cx(), b.cy());
                sleep(330);
                return " (👁 켜진 모양으로 되돌림)";
            }
            a = b;
        }
        return " (⚠ 👁 눌러도 안 켜짐)";
    }

    /** 1.35 신청서의 네모 칸 하나에 체크. 켜졌는지 읽을 수 있는 칸은 화면을 다시 읽어 확인하고, 0.6초가 지나도 꺼져 있으면 접근성 누르기로 한 번 더. */
    private String tickBox(String what, String text, CoachStep.Cell x, AccessibilityNodeInfo n, Screen s, CoachPolicy.Command cmd) {
        CoachBook.Req r = cmd.book;
        boolean seen = (x.box || x.radio) && !x.eye, tapped = false, look = !seen && !eyeDark && eyes(this) && android.os.Build.VERSION.SDK_INT >= 30;
        if (seen && n != null) { // 켜졌는지 읽을 수 있는 칸: 그 칸이 켜지는 것만 보면 된다 (화면이 다 멈추기를 기다리지 않는다)
            try {
                Rect b = new Rect();
                if (n.refresh() && shown(n)) n.getBoundsInScreen(b);
                tapped = !b.isEmpty() && tap(b.centerX(), b.centerY());
            } catch (RuntimeException ignored) {
                // 아래에서 예전 방식으로
            }
            if (planStop) return "■ 멈췄어요.";
        }
        String res;
        try {
            if (look) tapMax = 260; // 1.42 켜져도 글로는 그대로 읽히는 칸 → 0.9초를 기다리지 않고 눈으로 본다
            res = tapped ? null : bookTap(n, x.cx(), x.cy(), false, true, s, cmd);
        } finally {
            if (look) tapMax = 0;
        }
        if (res != null) return CoachPolicy.recover(res) != null ? null : res;
        String how = look ? eyeTick(x, n) : "";
        if (seen) {
            int st = 0; // 1 = 켜짐, -1 = 꺼진 채
            for (int i = 0; i < 6; i++) {
                if (i == 0 && !sleep(60)) return "■ 멈췄어요.";
                List<AccessibilityNodeInfo> refs = new ArrayList<>();
                List<CoachStep.Cell> c = cells(appRoot(), refs);
                st = CoachStep.boxState(c, text);
                if (st != -1) break;
                if (!sleep(POLL_MS)) return "■ 멈췄어요.";
                if (i < 5) continue;
                how = " (손가락으로 안 켜져서 접근성 누르기로)";
                int at = CoachStep.boxAt(c, text);
                press(refs.get(at), c.get(at).cx(), c.get(at).cy(), false);
                sleep(250);
            }
            if (st == 0) how = " (켜졌는지 못 읽음)";
        }
        if (r.mem.agree.contains(what)) r.mem.signedBox.add(what);
        else r.ticks.add(what);
        log("동작", "신청서 체크 — '" + CoachPolicy.cut(what, 40) + "'" + how);
        return planStop ? "■ 멈췄어요." : null;
    }

    /** 1.35 마지막 단추를 누른 뒤: 완료 화면이 뜰 때까지 본다. 같은 승인 안의 '예약 확정' 창은 이어서 누른다. 끝나지 않으면 null. */
    private String afterPress(CoachPolicy.Command cmd, Screen s) {
        CoachBook.Req r = cmd.book;
        int[] z = screenSize();
        long t0 = System.currentTimeMillis();
        boolean busy = false, stay = false;
        int slid = 0;
        while (System.currentTimeMillis() - t0 < (busy ? 15_000 : 9000)) {
            Screen e = capture("", true, cmd);
            String text = bookText(e);
            if (e != null && CoachBook.doneScreen(r, text)) return "✅ 예약 완료 화면을 확인했어요.";
            List<AccessibilityNodeInfo> refs = new ArrayList<>();
            List<CoachStep.Cell> c = cells(appRoot(), refs);
            if (otherSoon(c, s.pkg)) c = cells(appRoot(), refs = new ArrayList<>()); // 1.37
            if (CoachCancel.booked(r, c, z[0], z[1], java.time.LocalDate.now()) == 1) { // 1.36 (기록 12:52:49) 완료 창 없이 바로 예약 목록이 뜨기도 한다
                r.listed = true;
                return "✅ 예약 목록에 들어간 것을 확인했어요.";
            }
            busy = CoachBook.busy(text);
            stay = false;
            for (CoachStep.Cell x : c) stay |= x.click && x.enabled && CoachBook.pay(x.s()) && !r.sheet.contains(x.s()); // 결제 화면이 떴으면 나가지 않는다
            if (stay && !busy && !"catch".equals(r.kind) && System.currentTimeMillis() - t0 > 700 && CoachStep.payPage(c)) return CoachBook.PAY_END + " — 여기는 직접 해 주세요."; // 1.47 네이버 선결제: 9초를 더 기다리지 않는다
            CoachStep.Move mv = CoachStep.after(r, c, r.mem);
            if (mv != null && !CoachBook.pay(c.get(mv.cell).s())) {
                log("길", "폰이 직접 — " + mv.why);
                CoachStep.Cell x = c.get(mv.cell);
                bookTap(refs.get(mv.cell), x.cx(), x.cy(), true, true, s, cmd);
                t0 = System.currentTimeMillis();
                continue;
            }
            String bad = r.mem.form ? CoachStep.failed(r, c) : "";
            long dt = System.currentTimeMillis() - t0;
            if (!r.mem.form && "catch".equals(r.kind) && !busy && dt > 500 && !CoachStep.loading(c) && (CoachStep.applying(c) || dt > 2500 && CoachStep.formLike(c, z[1])) && CoachStep.applyGo(c) >= 0) { // 1.44 (기록 22:29:33~48: '예약 신청'을 누르자 신청서가 떴는데 완료 화면만 기다리다 예약 목록으로 나가 버림)
                log("길", "누른 뒤 신청서가 나옴 → 이어서 · " + CoachStep.formLog(c));
                r.mem.form = true;
                r.pressed = 1;
                r.okAt = 0;
                r.okFor = "";
                return "";
            }
            if (!r.mem.form && dt > 3000 && r.mem.first("누른 뒤 기록")) log("화면", "누른 뒤 3초: " + CoachStep.formLog(c));
            boolean same = r.mem.form && CoachStep.inForm(c, screenSize()[1], r.mem) && !CoachStep.loading(c);
            slid = same && !busy && pressCells != null && CoachStep.slid(pressCells, c) ? slid + 1 : 0; // 1.42 캐치테이블은 빠진 것이 있으면 아무 말 없이 그 자리로 화면만 올린다
            if (r.redo && same && !busy && bad.isEmpty() && (slid >= 2 && dt > 600 || dt > 8500)) { // 1.42 두 번째도 안 받음 → 신청서를 떠나지 않고(자리를 몇 분 잡아 둔다) 어디가 비었는지 말한다
                r.mem.slidAt = CoachStep.place(c, z[1]);
                log("화면", "다시 눌러도 신청서가 그대로 · " + CoachStep.formLog(c));
                CoachStep.Cell go = null;
                for (CoachStep.Cell x : c) if (x.click && x.s().contains("예약하기")) go = x;
                return CoachBook.FORM_END + CoachStep.stuck(go == null ? "예약하기" : go.s(), r.mem);
            }
            if (!r.redo && same && (dt > 600 && bad.matches(".*(동의|약관|선택|입력|체크).*") || slid >= 2 && dt > 600 && bad.isEmpty() || dt > 4000 && bad.isEmpty())) { // 신청되지 않고 신청서가 그대로 → 끝까지 내려 보며 빠진 것을 찾아 다시 여쭙는다 (또 누르지는 않는다)
                log("길", "눌렀는데 신청서가 그대로" + (bad.isEmpty() ? "" : " ('" + CoachPolicy.cut(bad, 40) + "')") + " → 빠진 것을 찾음" + (slid < 2 ? "" : " (말없이 '" + CoachStep.place(c, z[1]) + "' 쪽으로 화면이 옮겨짐)"));
                progress("🍽 신청이 안 받아져서 빠진 칸을 찾는 중…");
                r.mem.slid = slid >= 2;
                r.mem.slidAt = slid < 2 ? "" : CoachStep.place(c, z[1]);
                r.mem.had = r.ticks.size() + r.mem.redone;
                r.mem.unlit = false;
                r.mem.slidSec = null;
                r.redo = true;
                r.okAt = 0;
                r.okFor = "";
                r.pressed = 1;
                r.mem.scans = 0;
                r.mem.bottom = "";
                r.mem.tried.remove("신청");
                return "";
            }
            if (!bad.isEmpty() && dt > 600) {
                log("화면", "신청한 뒤: " + CoachStep.formLog(c));
                return "❓ 앱에 '" + CoachPolicy.cut(bad, 60) + "' 라고 나왔어요";
            }
            if (!sleep(200)) return "■ 멈췄어요.";
        }
        if (stay) return CoachBook.PAY_END + " — 여기는 직접 해 주세요.";
        return inList(cmd);
    }

    /** 1.36 완료 화면을 못 봤을 때: 앱의 예약 목록을 열어 정말 들어갔는지 본다 (신청은 이미 눌렀으니 다시 누르지 않는다). 알 수 없으면 null. */
    private String inList(CoachPolicy.Command cmd) {
        CoachBook.Req r = cmd.book;
        if (bookApp == null || !"catch".equals(bookApp[2]) && !"naver".equals(bookApp[2]) || r.date.isEmpty() || !r.mem.first("목록확인")) return null;
        progress("🍽 예약이 들어갔는지 예약 목록에서 보는 중…");
        log("길", "완료 화면을 못 봄 → 예약 목록을 열어 확인");
        boolean anew = r.again; // 1.37 글이 안 읽히던 창이면 앱을 새로
        if (!openUndo(bookApp, "", anew)) return null;
        int[] z = screenSize();
        long t0 = System.currentTimeMillis(), no = 0, dark = 0, none = 0;
        while (System.currentTimeMillis() - t0 < 8000) {
            List<CoachStep.Cell> c = cells(appRoot(), new ArrayList<>());
            long now = System.currentTimeMillis();
            if (!CoachStep.blank(c)) dark = 0;
            else if (dark == 0) dark = now;
            else if (!anew && now - dark > 2500) { // 목록 글도 안 읽힘 → 앱을 새로 열어 한 번 더
                log("화면", "예약 목록의 글이 안 읽힘 → 앱을 새로 엶 · " + windowLog());
                anew = true;
                if (!openUndo(bookApp, "", true)) return null;
                t0 = System.currentTimeMillis();
                dark = no = none = 0;
                continue;
            }
            int in = CoachCancel.booked(r, c, z[0], z[1], java.time.LocalDate.now());
            if (in != 0 || CoachStep.loading(c) || !CoachCancel.listPage(c)) none = 0;
            else if (none == 0) none = now;
            else if ((r.pressed == 0 || CoachCancel.empty(c)) && now - none > 4000) return CoachBook.LIST_NO + (r.pressed == 0 ? "" : " (예약이 하나도 없음)"); // 코치가 누른 적이 없고(1.42 또는 빈 목록의 글이 보이고), 목록이 4초 넘게 비어 있음 = 예약 없음
            if (in == 1) {
                r.listed = true;
                return "✅ 예약 목록에 들어간 것을 확인했어요.";
            }
            if (in == 0) no = 0;
            else if (no == 0) no = System.currentTimeMillis();
            else if (System.currentTimeMillis() - no > 2500) return CoachBook.LIST_NO;
            if (!sleep(200)) return "■ 멈췄어요.";
        }
        log("화면", "예약 목록을 못 읽음 — " + CoachStep.digest(cells(appRoot(), new ArrayList<>())));
        return "❓ 완료 화면도 예약 목록도 읽지 못했어요";
    }

    /** 1.35 앱을 연 뒤 기다리기: 그 앱이 떠서 멈출 때까지. 검색 주소로 열었으면 찾은 말이 보이는 화면이면 더 빨리. */
    private boolean landed(String[] app, String query, long max) {
        long t0 = System.currentTimeMillis();
        String pkg = app == null ? "" : app[0], prev = null;
        while (!planStop && System.currentTimeMillis() - t0 < max) {
            if (!sleep(System.currentTimeMillis() - t0 < 250 ? 250 : POLL_MS)) break;
            AccessibilityNodeInfo root = appRoot();
            if (root == null || !pkg.isEmpty() && !pkg.contentEquals(str(root.getPackageName()))) continue;
            List<AccessibilityNodeInfo> refs = new ArrayList<>();
            List<CoachStep.Cell> c = cells(root, refs);
            String now = CoachStep.look(c);
            boolean same = now.equals(prev) && c.size() >= 4 && !CoachStep.loading(c);
            prev = now;
            if (!same) continue;
            if (System.currentTimeMillis() - t0 < 900 && !(query.length() >= 2 && CoachStep.shows(c, query, screenSize()[1]))) continue; // 앞서 있던 화면이 먼저 보일 수 있다
            still(c, refs, now);
            return true;
        }
        return !planStop;
    }

    /** 했는데도 화면이 그대로일 때 스스로 푼다: 덮은 창 닫기 → 검색칸이면 검색 누르기 → 뒤로 한 번. */
    private boolean unstick(CoachPolicy.Command cmd, Screen s) {
        if (phonePopup(cmd, s, true)) return true;
        if (cmd.book == null) return false;
        CoachStep.Mem m = cmd.book.mem;
        AccessibilityNodeInfo root = appRoot(), f = root == null ? null : root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        if (f != null && f.isEditable() && !f.isPassword() && android.os.Build.VERSION.SDK_INT >= 30 && m.first("검색누르기" + s.sig)) {
            log("길", "화면이 그대로 → 자판의 검색 누르기");
            try {
                String was = lookNowText();
                stillAt = 0;
                if (f.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.getId())) {
                    until(was, 120, 1500);
                    return !planStop;
                }
            } catch (RuntimeException ignored) {
                // 안 되면 다음 방법
            }
        }
        List<AccessibilityNodeInfo> refs = new ArrayList<>();
        List<CoachStep.Cell> c = cells(root, refs);
        log("화면", "막힘 — " + CoachStep.digest(c));
        if (CoachStep.shell(c)) return false; // 1.44 예약 창이 떠 있는데 지도만 읽히는 것 — 뒤로 가면 창이 닫힌다
        if (CoachStep.sparse(c) && m.first("뒤로" + CoachStep.key(c))) { // 읽을 것이 없는 창만 뒤로 닫는다 (예약 화면에서 나가지 않게)
            log("길", "읽을 글이 없는 창 → 뒤로");
            String was = CoachStep.look(c);
            stillAt = 0;
            performGlobalAction(GLOBAL_ACTION_BACK);
            until(was, 80, 1200);
            return !planStop;
        }
        return false;
    }

    /** 그 칸이 화면 가운데로 오게 민다. 돌려주는 값: 민 만큼(아래로 +). */
    private int toMiddle(CoachStep.Cell x, int[] z) {
        float d = Math.max(-0.4f, Math.min(0.4f, 0.5f - (float) x.cy() / z[1])) * z[1], from = d > 0 ? z[1] * 0.38f : z[1] * 0.80f;
        Path p = new Path();
        p.moveTo(z[0] * 0.5f, from);
        p.lineTo(z[0] * 0.5f, from + d);
        gesture(new GestureDescription.Builder().addStroke(new GestureDescription.StrokeDescription(p, 0, 600)).build(), z[0] * 0.5f, from);
        return Math.round(d);
    }

    // ---------- 1.36 눌러도 그대로인 단추를 포기하지 않는다 (찰스님 "한번도 해본적없던걸 요청해도 할수있는 능력이 있는거야?") ----------

    private AccessibilityNodeInfo deafNode; // 방금 누른 칸 (위험하거나 켜고 끄는 단추가 아닌 것만)
    private int deafOn; // 1.64 그 칸(이나 안쪽 스위치)이 누르기 전에 켜져 있었는지: 1·-1, 0 = 스위치가 아님
    private String deafLabel = "", deafName = ""; // 그 칸의 글 · 찰스님께 보일 이름
    private List<CoachStep.Cell> deafCells; // 누르기 전 화면

    /** 방금 누른 칸이 지금 화면 어디에 있는지. 없으면(사라졌으면) -1. */
    private int deafAt(List<CoachStep.Cell> c) {
        Rect b = new Rect();
        deafNode.getBoundsInScreen(b);
        return CoachThink.near(c, deafLabel, b.centerX(), b.centerY(), dp(40));
    }

    /** 방금 누른 것이 아무 일도 안 했는지 (저절로 돌아가는 광고만 바뀐 화면도). 모르면 false. */
    private boolean still0() {
        if (deafNode == null || deafCells == null) return false;
        List<CoachStep.Cell> c = cells(appRoot(), new ArrayList<>());
        int at = deafAt(c);
        return at >= 0 && CoachThink.effect(deafCells, c, CoachThink.band(c, at, screenSize()[1])) == 0;
    }

    /** 마지막 누르기 뒤에도 그 단추가 있는 같은 화면인지 (글 하나쯤 바뀐 것은 같은 화면). 누른 것이 없으면 true. */
    private boolean stays() {
        if (deafNode == null || deafCells == null) return true;
        List<CoachStep.Cell> c = cells(appRoot(), new ArrayList<>());
        return deafAt(c) >= 0 && CoachThink.stays(deafCells, c);
    }

    /** 1.36 앞 일에서 안 눌리던 단추가 지금 화면에 하나뿐이면 다시 그 단추로 (방법들을 한 번 더 → 안 되면 눌러 달라고). */
    private void recallDeaf(String label) {
        List<AccessibilityNodeInfo> refs = new ArrayList<>();
        List<CoachStep.Cell> c = cells(appRoot(), refs);
        int at = -1;
        for (int i = 0; i < c.size(); i++) {
            CoachStep.Cell x = c.get(i);
            if (!x.click || !x.s().equals(label)) continue;
            if (at >= 0 && (x.t >= c.get(at).b || x.b <= c.get(at).t)) return; // 떨어진 곳에 같은 이름이 또 있으면 모름
            if (at < 0) at = i;
        }
        if (at < 0) return;
        deafNode = refs.get(at);
        deafOn = 0;
        deafLabel = deafName = label;
        deafCells = c;
        log("길", "앞에서 안 눌리던 '" + CoachPolicy.cut(label, 24) + "'부터 다시");
    }

    private String wornText() {
        return "'" + CoachPolicy.cut(deafName, 40) + "'을(를) 여러 방법으로 눌러 봤지만 화면이 바뀌지 않았어요 — 직접 한 번 눌러 주신 뒤 '이어서 해 줘'라고 하시면 계속할게요.";
    }

    /** 넘기는 목록(웹 화면 포함) 안의 칸인지 — 아래에 붙박인 막대의 단추는 밀어도 안 움직인다. */
    private static boolean inScroll(AccessibilityNodeInfo n) {
        for (int i = 0; n != null && i < 40; i++, n = n.getParent()) if (n.isScrollable() || str(n.getClassName()).endsWith("WebView")) return true;
        return false;
    }

    /**
     * 접근성으로도 손가락으로도 화면이 그대로인 단추: 안내 창이 덮었으면 닫고, 같은 칸을 다른 방법으로 하나씩 (CoachThink.ways). 화면이 바뀌면 true → 새 화면을 보고 잇는다.
     * 조금이라도 먹힌 것 같으면 하지 않는다 (CoachThink.effect).
     */
    private boolean moreWays(CoachPolicy.Command cmd, String first) {
        if (deafNode == null || deafCells == null || cmd.book != null || planStop || deafNode.isEditable()) return false;
        List<AccessibilityNodeInfo> refs = new ArrayList<>();
        List<CoachStep.Cell> c = cells(appRoot(), refs);
        int at = deafAt(c);
        int[] z = screenSize();
        if (at < 0 || CoachThink.effect(deafCells, c, CoachThink.band(c, at, z[1])) > 0) return false;
        int on = deafOn == 0 ? 0 : onOff(refs.get(at));
        if (on != 0 && on != deafOn) return false; // 1.64 이름 없는 스위치가 이미 바뀜 → 또 누르면 되돌아간다
        Screen s = capture(cmd.kind, true, cmd);
        if (s == null || s.own || s.blocked || cmd.think.ways >= 8 || !cmd.think.tried.add("방법|" + s.sig + "|" + deafLabel)) return false; // 같은 화면의 같은 단추에는 한 차례만
        cmd.think.ways++;
        String name = "'" + CoachPolicy.cut(deafName, 24) + "'", look = CoachStep.look(c);
        progress("🤔 " + name + "이(가) 안 눌려서 다른 방법으로 해 보는 중…");
        if (CoachThink.behind(c, at) && phonePopup(cmd, s, false) && !CoachStep.look(cells(appRoot(), new ArrayList<>())).equals(look)) {
            cmd.think.note("안내 창 닫기");
            refs = new ArrayList<>();
            c = cells(appRoot(), refs);
            at = deafAt(c);
            if (planStop || at < 0 || CoachThink.behind(c, at)) return !planStop;
            log("동작", "덮고 있던 창을 닫아서 " + name + " 다시 누름");
            look = CoachStep.look(c);
            if (press(refs.get(at), c.get(at).cx(), c.get(at).cy(), false)) until(look, 80, 900);
            return !planStop;
        }
        List<CoachThink.Way> l = CoachThink.ways(c, at, z[0], z[1], inScroll(refs.get(at)), first.isEmpty() ? cmd.think.way : first);
        List<CoachStep.Cell> seen = c; // 바로 앞에 본 화면 (저절로 바뀌는 곳을 견줄 때)
        for (int k = 0; k < l.size(); k++) {
            if (planStop) return false;
            CoachThink.Way w = l.get(k);
            CoachStep.Cell x = c.get(at);
            int px = w.x, py = w.y;
            if (w.mid) {
                int d = toMiddle(x, z);
                until(look, 60, 900);
                refs = new ArrayList<>();
                seen = c = cells(appRoot(), refs);
                look = CoachStep.look(c);
                at = CoachThink.near(c, x.s(), x.cx(), x.cy() + d, z[1] / 3);
                if (at < 0) return !planStop; // 다른 화면이 됨 → 다시 보고
                px = c.get(at).cx();
                py = c.get(at).cy();
                l = k > 0 ? new ArrayList<>() : CoachThink.ways(c, at, z[0], z[1], false, ""); // 깔려 있던 칸이면 옮긴 자리에서 나머지 방법도
                k = -1;
            }
            boolean sent;
            stillAt = 0;
            if (w.node >= 0) {
                try {
                    sent = refs.get(w.node).isClickable() && refs.get(w.node).performAction(AccessibilityNodeInfo.ACTION_CLICK);
                } catch (RuntimeException e) {
                    sent = false;
                }
            } else sent = longTap(px, py, w.ms);
            if (sent) until(look, 80, 900);
            List<CoachStep.Cell> now = sent ? cells(appRoot(), new ArrayList<>()) : seen;
            int e = sent ? CoachThink.effect(seen, now, CoachThink.band(c, at, z[1])) : 0;
            log("동작", name + " 다른 방법 — " + w.why + " → " + (!sent ? "못 함" : e == 2 ? "화면이 바뀜" : e == 1 ? "조금 바뀜" : "그대로"));
            seen = now;
            look = CoachStep.look(now);
            if (e == 0) continue;
            List<CoachMemo.Act> t = trail; // 다음에 같은 일을 할 때는 이 방법부터
            if (t != null && !t.isEmpty() && "click".equals(t.get(t.size() - 1).type)) t.get(t.size() - 1).way = w.why;
            cmd.think.way = w.why;
            cmd.think.note(name + " " + w.why);
            deafNode = null;
            return !planStop;
        }
        cmd.think.note(name + " 누르기 → 그대로");
        cmd.think.tried.add("다함|" + s.pkg + "|" + s.title + "|" + deafLabel);
        return !planStop && until(look, 0, 700) && CoachThink.effect(seen, cells(appRoot(), new ArrayList<>()), CoachThink.band(c, at, z[1])) > 0; // 늦게라도 바뀌었는지
    }

    /** 어떤 방법으로도 안 눌리는 단추: 찰스님께 한 번 눌러 달라고 하고, 화면이 넘어가면 이어서 한다 (30초까지). */
    private boolean pressHelp(CoachPolicy.Command cmd) {
        if (deafNode == null || deafCells == null || cmd.book != null || planStop) return false;
        List<CoachStep.Cell> c = cells(appRoot(), new ArrayList<>());
        int at = deafAt(c);
        int[] band = at < 0 ? null : CoachThink.band(c, at, screenSize()[1]);
        if (at < 0 || CoachThink.effect(deafCells, c, band) > 0) return false;
        Screen s = capture(cmd.kind, true, cmd);
        if (s == null || s.own || s.blocked || !cmd.think.tried.add("부탁|" + s.pkg + "|" + s.title + "|" + deafLabel)) return false;
        String name = "'" + CoachPolicy.cut(deafName, 24) + "'";
        log("동작", name + " 이(가) 어떤 방법으로도 안 눌림 → 한 번 눌러 달라고 부탁하고 지켜봄");
        progress("👆 뒤 화면의 " + name + "을(를) 한 번 눌러 주세요 — 넘어가면 제가 이어서 할게요");
        for (long t0 = System.currentTimeMillis(); System.currentTimeMillis() - t0 < 30_000 && sleep(300); ) {
            stillAt = 0;
            List<CoachStep.Cell> now = cells(appRoot(), new ArrayList<>());
            if (now.isEmpty() || CoachThink.effect(c, now, band) == 0) continue;
            trail = null; // 제 누르기로는 안 되는 단추가 든 길은 기억하지 않는다
            log("동작", "찰스님이 눌러 주셔서 이어서 함");
            cmd.did.add(name + " 누름(찰스님이 직접)");
            progress("이어서 하는 중…");
            until("", 0, 700);
            return !planStop;
        }
        return false;
    }

    /** 폰이 이 화면의 이 단추에 할 수 있는 방법을 이미 다 해 봤는지. */
    private boolean allTried(CoachPolicy.Command cmd, Screen s) {
        return deafNode != null && cmd.think.tried.contains("다함|" + s.pkg + "|" + s.title + "|" + deafLabel) && still0();
    }

    /** PC 가 누르라는 것이 폰의 방법이 다 안 됐던 바로 그 단추인지. */
    private boolean worn(CoachPolicy.Command cmd, Screen s, CoachPolicy.Action a) {
        if (deafNode == null || !allTried(cmd, s)) return false;
        AccessibilityNodeInfo n = find(a, s);
        if (n == null) return false;
        Rect r = new Rect(), was = new Rect();
        n.getBoundsInScreen(r);
        deafNode.getBoundsInScreen(was);
        return r.left < was.right && was.left < r.right && r.top < was.bottom && was.top < r.bottom;
    }

    /** 1.28 접근성으로 눌러 안 바뀐 곳을 손가락으로 (PC 의 되풀이 막기 때문에 두 번째 누르기 기회가 없던 것). */
    private boolean otherWay(CoachPolicy.Command cmd, Screen s) {
        AccessibilityNodeInfo n = lastTap;
        lastTap = null;
        if (n == null || lastTapWords == null || !CoachPc.sameScreen(lastTapWords, CoachPc.words(s.nodes)) && !still0()) return false;
        Rect r = new Rect();
        try {
            if (!n.refresh() || !shown(n)) return false;
            n.getBoundsInScreen(r);
        } catch (RuntimeException e) {
            return false;
        }
        if (r.isEmpty()) return false;
        log("동작", "손가락으로 다시 — '" + CoachPolicy.cut(texts(n), 30) + "'");
        if (!tap(r.centerX(), r.centerY()) || !sleep(700)) return false;
        boolean mv = moved(s, lastTapWords, cmd);
        if (mv) learnTap(s.pkg);
        return mv;
    }

    /** 누르기 / 1.14 길게 누르기: 누를 수 있는(길게 누를 수 있는) 바깥 노드에 동작을 보내고, 안 되면 그 자리를 손가락으로. */
    private boolean press(AccessibilityNodeInfo n, int x, int y, boolean longPress) {
        stillAt = 0;
        AccessibilityNodeInfo t = n;
        while (t != null && !(longPress ? t.isLongClickable() : t.isClickable())) t = t.getParent();
        boolean done = false;
        if (t != null && t != n && n != null && x >= 0 && y >= 0) { // 1.25 누를 수 있는 바깥 칸이 화면만큼 크면(목록 전체 등) 그건 그 항목이 아니다 → 손가락으로
            Rect in = new Rect(), out = new Rect();
            n.getBoundsInScreen(in);
            t.getBoundsInScreen(out);
            if (CoachPc.tooWide(in.height(), out.height(), getResources().getDisplayMetrics().heightPixels)) {
                log("동작", "누를 칸이 화면만큼 커서 → 글자 자리를 손가락으로");
                t = null;
            }
        }
        if (t != null) {
            try {
                done = t.performAction(longPress ? AccessibilityNodeInfo.ACTION_LONG_CLICK : AccessibilityNodeInfo.ACTION_CLICK);
            } catch (RuntimeException ignored) {
                done = false;
            }
        }
        if (!done) done = longPress ? longTap(x, y) : tap(x, y);
        return done;
    }

    private String typedMarks = "", typedPkg = ""; // 1.36 방금 글을 넣은 칸의 이름표·설명·흐린 글, 그 칸의 앱

    /** 글 넣는 칸이 무슨 칸인지 알려 주는 말 (이미 적혀 있는 글은 빼고). */
    private static String marks(AccessibilityNodeInfo n) {
        String m = CoachPolicy.shortId(n.getViewIdResourceName()) + " " + str(n.getContentDescription());
        if (android.os.Build.VERSION.SDK_INT < 26) return m;
        return m + " " + str(n.getHintText()) + (n.isShowingHintText() ? " " + str(n.getText()) : "");
    }

    /** 1.36 글을 넣은 것을 길에 적고, 검색 칸이면 자판의 검색까지 누른다 (안 먹으면 전처럼 PC 가 화면을 보고 잇는다). */
    private void typed(String pkg, String text, boolean enter) {
        CoachMemo.Act t = new CoachMemo.Act();
        t.type = "type";
        t.pkg = pkg == null ? "" : pkg;
        t.text = text;
        t.enter = enter && pressEnter();
        track(t);
    }

    /** 자판의 검색. 화면이 바뀌었는지. */
    private boolean pressEnter() {
        String was = lookNowText();
        stillAt = 0;
        if (planStop || !imeEnter()) return false;
        boolean moved = until(was, 120, 1500);
        log("동작", "자판의 검색까지 누름" + (moved ? "" : " — 화면은 그대로"));
        return moved;
    }

    /** 1.71 확인이 필요한 글 넣기 (연락 창구 994f): 넣어도 되면 null. 카톡 보내기는 지금처럼 [보내기 승인] 카드에서 여쭌다. */
    private String typeOk(CoachPolicy.Action a, AccessibilityNodeInfo n, CoachPolicy.Command cmd) {
        if (!a.confirmRequired || CoachPolicy.KIND_KAKAO.equals(cmd.kind)) return null;
        String p = str(n.getPackageName()), hint = "";
        if (android.os.Build.VERSION.SDK_INT >= 26) hint = str(n.getHintText()).trim() + (n.isShowingHintText() ? " " + str(n.getText()).trim() : "");
        String desc = str(n.getContentDescription()).trim(), id = CoachPolicy.shortId(n.getViewIdResourceName());
        String field = !hint.trim().isEmpty() ? hint.trim() : !desc.isEmpty() ? desc : a.targetText;
        String q = CoachPolicy.typeAsk(field, a.text, a.reason);
        Boolean go = null;
        if (a.autoAfter > 0) {
            String no = !autoGo(this) ? "설정에서 끔" : cmd.book != null ? "예약 중" : CoachPolicy.typeNo(a, p, label(p), hint + " " + desc + " " + a.targetText + " " + id.replaceAll("[^A-Za-z가-힣]+", " "));
            if (no.isEmpty()) go = countdown((a.autoText.isEmpty() ? "" : a.autoText + "\n") + (field.isEmpty() ? "이 칸에" : "'" + CoachPolicy.cut(field, 40) + "' 칸에") + " “" + CoachPolicy.cut(a.text, 200) + "”을(를) 넣을게요.", a.autoAfter, p);
            else log("동작", "자동으로 넣지 않고 여쭘 — " + no);
        }
        if (go == null) go = confirm(q, false);
        log("동작", "글 넣기(" + a.text.length() + "자) " + (go ? "승인" : "취소"));
        if (!go) return planStop ? "■ 멈췄어요." : "취소했어요 — 넣지 않았어요.";
        return away() || !p.equals(currentPkg()) ? "취소했어요 — 화면이 바뀌어 넣지 않았어요." : null;
    }

    private String typeText(CoachPolicy.Action a, Screen s, CoachPolicy.Command cmd) {
        if (a.text.isEmpty()) return null;
        typedMarks = "";
        AccessibilityNodeInfo n = find(a, s);
        if (n == null || !n.isEditable()) {
            AccessibilityNodeInfo root = appRoot();
            n = root == null ? null : root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
            if (a.at > 0 && (n == null || !n.isEditable())) n = editNow(1800); // 1.36 같은 답의 앞 동작('검색' 누르기)으로 칸이 막 뜨는 중
        }
        if (n == null && s != null) for (AccessibilityNodeInfo x : s.refs) if (x.isEditable()) { n = x; break; }
        if (n == null) return "글을 넣을 칸을 찾지 못했어요.";
        if (n.isPassword()) return "🔒 비밀번호 칸은 직접 입력해 주세요 (코치는 넣지 않아요).";
        if (n.getPackageName() != null && getPackageName().contentEquals(n.getPackageName())) return "글을 넣을 칸을 찾지 못했어요.";
        if (a.confirmRequired) {
            String no = typeOk(a, n, cmd);
            if (no != null) return no;
            boolean same = false;
            try {
                same = n.refresh();
            } catch (RuntimeException ignored) {
                // 사라짐 → 다시 찾는다
            }
            if (!same) n = find(a, s);
            if (n == null || !n.isEditable()) return "글을 넣을 칸을 찾지 못했어요.";
            if (n.isPassword()) return "🔒 비밀번호 칸은 직접 입력해 주세요 (코치는 넣지 않아요).";
        }
        typedMarks = marks(n);
        typedPkg = n.getPackageName() == null ? lastPkg : n.getPackageName().toString();
        Bundle args = new Bundle();
        args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, a.text);
        boolean ok;
        try {
            if (!n.isFocused()) n.performAction(AccessibilityNodeInfo.ACTION_FOCUS);
            ok = n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args);
        } catch (RuntimeException e) {
            ok = false;
        }
        if (!ok) return "글을 넣지 못했어요.";
        stillAt = 0;
        return sleep(300) ? null : "■ 멈췄어요.";
    }

    /** 1.35 더 내려갈 곳이 없는지: 밀 수 있는 칸이 '위로'만 되고 '앞으로'는 안 되면 맨 아래 (웹 화면은 맨 아래에서 그 동작이 사라진다 — 크롬 소스에서 확인). 모르겠으면 false. */
    private boolean atBottom() {
        AccessibilityNodeInfo n = scroller();
        if (n == null) return false;
        boolean fwd = false, back = false;
        try {
            for (AccessibilityNodeInfo.AccessibilityAction a : n.getActionList()) {
                fwd |= a.getId() == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD;
                back |= a.getId() == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD;
            }
        } catch (RuntimeException e) {
            return false;
        }
        return back && !fwd;
    }

    /** 화면에서 가장 넓은, 밀 수 있는 칸 (없으면 null). */
    private AccessibilityNodeInfo scroller() {
        AccessibilityNodeInfo best = scroller(appRoot());
        return best == null && altRoot != null ? scroller(altRoot) : best;
    }

    private AccessibilityNodeInfo scroller(AccessibilityNodeInfo root) {
        AccessibilityNodeInfo best = null;
        long bestArea = 0;
        if (root != null) {
            ArrayDeque<AccessibilityNodeInfo> q = new ArrayDeque<>();
            q.add(root);
            Rect r = new Rect();
            int seen = 0;
            while (!q.isEmpty() && seen++ < 600) {
                AccessibilityNodeInfo n = q.poll();
                if (n == null || !n.isVisibleToUser() && (inner(root) == 0 || web(n))) continue;
                if (n.isScrollable()) {
                    n.getBoundsInScreen(r);
                    long area = (long) r.width() * r.height();
                    if (area > bestArea) {
                        best = n;
                        bestArea = area;
                    }
                }
                kids(q, n);
            }
        }
        return best;
    }

    private void scroll(String dir) {
        stillAt = 0;
        atEnd = false;
        AccessibilityNodeInfo best = scroller();
        boolean forward = dir.equals("down") || dir.equals("right");
        if (best != null && (dir.equals("down") || dir.equals("up"))) {
            try {
                if (best.performAction(forward ? AccessibilityNodeInfo.ACTION_SCROLL_FORWARD : AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)) return;
                atEnd = true; // 1.55 손짓으로도 글이 그대로면 맨 끝
            } catch (RuntimeException ignored) {
                // 손짓으로
            }
        }
        DisplayMetrics m = getResources().getDisplayMetrics();
        int w = m.widthPixels, h = m.heightPixels;
        Path p = new Path();
        switch (dir) {
            case "up":
                p.moveTo(w / 2f, h * 0.35f);
                p.lineTo(w / 2f, h * 0.70f);
                break;
            case "left":
                p.moveTo(w * 0.25f, h * 0.5f);
                p.lineTo(w * 0.75f, h * 0.5f);
                break;
            case "right":
                p.moveTo(w * 0.75f, h * 0.5f);
                p.lineTo(w * 0.25f, h * 0.5f);
                break;
            default:
                p.moveTo(w / 2f, h * 0.70f);
                p.lineTo(w / 2f, h * 0.35f);
        }
        gesture(new GestureDescription.Builder().addStroke(new GestureDescription.StrokeDescription(p, 0, 350)).build(), w * ("left".equals(dir) ? 0.25f : "right".equals(dir) ? 0.75f : 0.5f), h * ("left".equals(dir) || "right".equals(dir) ? 0.5f : "up".equals(dir) ? 0.35f : 0.70f));
    }

    private boolean tap(int x, int y) {
        if (x < 0 || y < 0) return false;
        Path p = new Path();
        p.moveTo(x, y);
        return gesture(new GestureDescription.Builder().addStroke(new GestureDescription.StrokeDescription(p, 0, 60)).build(), x, y);
    }

    private boolean longTap(int x, int y) {
        return longTap(x, y, 900);
    }

    private boolean longTap(int x, int y, long ms) {
        if (x < 0 || y < 0) return false;
        Path p = new Path();
        p.moveTo(x, y);
        return gesture(new GestureDescription.Builder().addStroke(new GestureDescription.StrokeDescription(p, 0, ms)).build(), x, y);
    }

    // 1.41 코치의 손짓이 코치의 단추를 누르지 않게 (판단은 CoachHand)
    private volatile float handX = -1, handY = -1; // 지금 코치의 손가락이 닿는 자리
    private volatile long handTill;
    private volatile boolean handHit; // 제 창에 닿았음
    private boolean handTouch; // 지금 이어지는 누름이 코치의 것
    private final Runnable touchBack = () -> {
        for (int i = 0; i < 3; i++) touchAgain(i);
        handOff();
    };

    private void handOff() {
        if (floating != null) floating.hand(false); // 1.58 비켜 있던 답 창을 다시
    }

    /** 얼굴·말풍선·카톡 카드에 닿은 것이 코치 자신의 손짓이면 true (모른 척한다). */
    private boolean ownHand(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
            handTouch = CoachHand.mine(System.currentTimeMillis(), handTill, handX, handY, e.getRawX(), e.getRawY(), dp(6));
            if (handTouch) handHit = true;
        }
        return handTouch;
    }

    /** 손짓을 보내고 끝날 때까지 기다린다. (x, y) = 손가락이 처음 닿는 자리. 그동안 그 자리를 가린 얼굴·말풍선은 손짓이 지나가게 (우리 단추를 누르지 않게). */
    private boolean gesture(GestureDescription g, float x, float y) {
        boolean ok = gestureOnce(g, x, y, CoachHand.APPLY_MS);
        if (!handHit || planStop) return ok;
        log("동작", "제 손가락이 제 말풍선에 닿음 → 모른 척하고 다시 누름");
        return gestureOnce(g, x, y, CoachHand.APPLY_LONG_MS);
    }

    private boolean gestureOnce(GestureDescription g, float x, float y, long apply) {
        stillAt = 0;
        final boolean[] ok = {false}, over = {false};
        final boolean was = planStop;
        CountDownLatch hidden = new CountDownLatch(1);
        main.removeCallbacks(touchBack); // 앞 손짓 뒤의 '다시 눌리게'가 이 손짓 중에 끼어들지 않게
        handHit = false;
        main.post(() -> {
            try {
                over[0] = letThrough(x, y);
            } finally {
                hidden.countDown();
            }
        });
        try {
            hidden.await(1, TimeUnit.SECONDS);
            if (over[0] || apply > CoachHand.APPLY_MS) Thread.sleep(apply); // 창 속성은 다음 화면을 그릴 때 먹는다
            if (planStop && !was) return false; // 그사이 ■ 멈추기
            handX = x;
            handY = y;
            handTill = Long.MAX_VALUE;
            CountDownLatch done = new CountDownLatch(1);
            boolean sent = dispatchGesture(g, new GestureResultCallback() {
                @Override
                public void onCompleted(GestureDescription d) {
                    ok[0] = true;
                    done.countDown();
                }

                @Override
                public void onCancelled(GestureDescription d) {
                    done.countDown();
                }
            }, main);
            if (sent) done.await(3, TimeUnit.SECONDS);
            if (over[0]) Thread.sleep(40); // 제 창에 닿았다면 그 소식이 오기까지
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            handTill = System.currentTimeMillis() + 150;
            main.postDelayed(touchBack, CoachHand.BACK_MS);
        }
        return ok[0];
    }

    /** 확인 카드 — 찰스님이 직접 누를 때까지 (90초, 멈추기·끄기는 취소). */
    private boolean confirm(String text, boolean kakao) {
        trail = null; // 1.35 확인이 필요했던 일은 길로 기억하지 않는다 (늘 화면을 새로 보고)
        ArrayBlockingQueue<Boolean> q = new ArrayBlockingQueue<>(1);
        confirmQ = q;
        ui(() -> showConfirm(text, kakao));
        Boolean r = null;
        try {
            r = q.poll(CONFIRM_WAIT_S, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        confirmQ = null;
        final boolean yes = Boolean.TRUE.equals(r) && !planStop;
        ui(() -> showRunning(yes ? "▶ 승인받아 누르는 중…" : "취소했어요."));
        return yes;
    }

    // ---------- 1.66 되돌릴 수 있는 일은 몇 초 [취소] 안내 뒤 자동으로 ----------

    /** 설정 (기본 켬). */
    static boolean autoGo(Context c) {
        return prefs(c).getBoolean("auto_go", true);
    }

    static void setAutoGo(Context c, boolean v) {
        prefs(c).edit().putBoolean("auto_go", v).apply();
    }

    /** 칸과 그 안쪽의 글 (words) 과 이름 (ids, 띄어서). */
    private void wordsIn(AccessibilityNodeInfo n, List<String> words, StringBuilder ids) {
        ArrayDeque<AccessibilityNodeInfo> q = new ArrayDeque<>();
        q.add(n);
        for (int k = 0; !q.isEmpty() && k < 40; k++) {
            AccessibilityNodeInfo x = q.poll();
            if (x == null) continue;
            if (x.getText() != null) words.add(x.getText().toString());
            if (x.getContentDescription() != null) words.add(x.getContentDescription().toString());
            if (x.getViewIdResourceName() != null) ids.append(' ').append(CoachPolicy.shortId(x.getViewIdResourceName()));
            kids(q, x);
        }
    }

    /** 자동으로 해도 되면 그 단추의 글, 아니면 null (= 지금 확인 카드). */
    private String autoLabel(CoachPolicy.Action a, Screen s, CoachPolicy.Command cmd, AccessibilityNodeInfo n, AccessibilityNodeInfo clickable) {
        if (a.autoAfter <= 0 || s == null || cmd.book != null || CoachPolicy.KIND_KAKAO.equals(cmd.kind)) return null;
        String no;
        List<String> words = new ArrayList<>();
        if (!autoGo(this)) no = "설정에서 끔";
        else {
            StringBuilder ids = new StringBuilder();
            wordsIn(n, words, ids);
            if (clickable != null && clickable != n) wordsIn(clickable, words, ids);
            String p = n.getPackageName() == null ? "" : n.getPackageName().toString(), screen = CoachBook.screenText(s.nodes);
            no = !p.equals(s.pkg) ? "화면의 앱이 다름" : CoachPolicy.autoNo(a, p, label(p), words, ids.toString(), s.title, screen);
            if (no.isEmpty()) for (String w : words) if (CoachBook.pay(w) || CoachBook.bookingPress(w.trim(), screen)) no = "예약·결제 단추";
        }
        if (no.isEmpty()) for (String w : words) if (!w.trim().isEmpty()) return w.trim();
        log("동작", "자동으로 하지 않고 여쭘 — " + (no.isEmpty() ? "이름이 안 읽히는 단추" : no));
        return null;
    }

    /** 누르기 직전에 다시 본다: 같은 앱, 거의 같은 화면, 같은 글의 단추 하나일 때만 그 단추 (아니면 null). */
    private AccessibilityNodeInfo autoSame(AccessibilityNodeInfo n, String pkg, String label, java.util.Set<String> look, CoachPolicy.Command cmd) {
        stillAt = 0;
        if (away() || !pkg.equals(currentPkg())) return null;
        Screen now = capture(cmd.kind, true, cmd);
        if (now == null || now.own || now.blocked || !pkg.equals(now.pkg) || !CoachPc.sameScreen(look, CoachPc.words(now.nodes))) return null;
        try {
            if (n.refresh() && shown(n) && named(n, label)) return n;
        } catch (RuntimeException ignored) {
            // 사라짐 → 같은 글의 단추를 찾는다
        }
        AccessibilityNodeInfo one = null;
        for (AccessibilityNodeInfo x : now.refs) {
            if (!shown(x) || !named(x, label)) continue;
            if (one != null) {
                Rect a = new Rect(), b = new Rect();
                one.getBoundsInScreen(a);
                x.getBoundsInScreen(b);
                if (a.contains(b)) one = x; // 같은 단추의 바깥 칸과 안쪽 글
                else if (!b.contains(a)) return null; // 둘이면 어느 것인지 모른다
            } else one = x;
        }
        return one;
    }

    private static boolean named(AccessibilityNodeInfo n, String label) {
        if (label.equals(str(n.getText()).trim()) || label.equals(str(n.getContentDescription()).trim())) return true;
        if (!str(n.getText()).trim().isEmpty() || !str(n.getContentDescription()).trim().isEmpty()) return false;
        for (int i = 0; i < n.getChildCount(); i++) { // 글이 안쪽 칸에 있는 단추
            AccessibilityNodeInfo k = n.getChild(i);
            if (k != null && (label.equals(str(k.getText()).trim()) || label.equals(str(k.getContentDescription()).trim()))) return true;
        }
        return false;
    }

    /** 통화 중이거나 벨이 울리는지 (권한이 필요 없는 소리 상태로 본다). */
    private boolean onCall() {
        android.media.AudioManager am = (android.media.AudioManager) getSystemService(AUDIO_SERVICE);
        return am != null && CallAudio.phoneCall(am.getMode());
    }

    /**
     * [취소] 안내를 띄우고 secs 초를 센다. true = 해도 됨, false = 취소하심, null = 자동으로 하지 않고 확인 카드로
     * (안내가 화면에 안 떴거나, 화면이 꺼짐·잠김·다른 앱·전화).
     */
    private Boolean countdown(String text, int secs, String pkg) {
        trail = null;
        ArrayBlockingQueue<Boolean> q = new ArrayBlockingQueue<>(1);
        ArrayBlockingQueue<Boolean> up = new ArrayBlockingQueue<>(1);
        confirmQ = q;
        ui(() -> up.offer(confirmQ == q && showAuto(text, secs)));
        String hold = "";
        Boolean r = null;
        try {
            if (!Boolean.TRUE.equals(up.poll(3, TimeUnit.SECONDS))) hold = "안내를 못 띄움";
            long end = System.nanoTime() + secs * 1_000_000_000L;
            int told = secs;
            while (hold.isEmpty() && r == null && !planStop) {
                long left = end - System.nanoTime();
                hold = away() ? "화면이 꺼지거나 잠김" : onCall() ? "전화" : !pkg.equals(currentPkg()) ? "다른 앱으로 바뀜" : "";
                if (!hold.isEmpty()) break;
                if (left <= 0) {
                    r = q.poll(); // 끝나는 순간 누르신 [취소]가 먼저
                    if (r == null) r = true;
                    break;
                }
                int now = (int) Math.ceil(left / 1e9);
                if (now != told) {
                    told = now;
                    ui(() -> {
                        if (confirmQ == q && bAction != null) bAction.setText(CoachPolicy.autoLeft(now));
                    });
                }
                r = q.poll(Math.min(100, left / 1_000_000L + 1), TimeUnit.MILLISECONDS);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            r = false;
        }
        if (!hold.isEmpty() && !planStop) {
            Boolean late = q.poll();
            if (late == null) {
                log("동작", "자동으로 하지 않고 여쭘 — " + hold);
                return null; // confirmQ 는 이어지는 확인 카드가 바꿔 놓는다
            }
            r = late;
        }
        confirmQ = null;
        final boolean yes = Boolean.TRUE.equals(r) && !planStop;
        ui(() -> showRunning(yes ? "▶ 누르는 중…" : "취소했어요."));
        return yes;
    }

    /** 화면에 정말 떴는지 돌려준다. */
    private boolean showAuto(String text, int secs) {
        if (face == null) return false;
        buildBalloon();
        bTitle.setText("⏳ 곧 자동으로 해요");
        bText.setText(text);
        bText.scrollTo(0, 0);
        bAction.setText(CoachPolicy.autoLeft(secs));
        bAction.setVisibility(View.VISIBLE);
        bAllow.setText("바로 실행");
        setRing("tip");
        confirmAt = System.currentTimeMillis();
        showBalloon("confirm");
        return balloon.getParent() != null;
    }

    private void answerConfirm(boolean yes) {
        ArrayBlockingQueue<Boolean> q = confirmQ;
        if (q != null) q.offer(yes);
    }

    // ---------- 1.68 부드러운 자동 스크롤 (CoachScroll) ----------

    volatile CoachScroll roll;
    private volatile CoachPolicy.Action rollWant; // 이 일이 끝나면 시작할 자동 스크롤
    static final String ROLL_HOME = "홈 화면";

    /** 자동 스크롤을 하지 않을 까닭. 해도 되면 "", 화면이 바뀌는 중이라 모르면 null. */
    String rollNo() {
        String b = pointSee(); // 잠금·금융·결제·인증·비밀번호
        if (b == null || !b.isEmpty()) return b;
        if (onCall()) return "전화 중";
        String p = currentPkg(), l = label(p);
        if (p.isEmpty()) return null;
        if (p.equals(getPackageName()) || CoachPoint.system(p)) return "이 화면";
        if (CoachPolicy.blockedForControl(p, l, "") && !CoachPolicy.messenger(p, l)) return "보호하는 앱";
        if (CoachPolicy.talkApp(p, l)) return "대화·메일·전화 앱";
        return !p.equals("com.android.settings") && p.equals(homePkg()) || CoachPoint.launcher(p) ? ROLL_HOME : "";
    }

    String front() {
        return currentPkg();
    }

    boolean rollBusy() {
        return planRunning || confirmQ != null || teaching;
    }

    /** 그 위로는 끌지 않을 제 창들. */
    List<Rect> rollAvoid() {
        List<Rect> l = new ArrayList<>();
        for (int i = 0; i < 4; i++) l.add(mineRect(i));
        if (pointer != null) l.add(pointer.at());
        if (roll != null) l.add(roll.at());
        return l;
    }

    void rollEvents() {
        refreshRing(); // 얼굴을 흐리게·또렷하게
        setEvents(teaching ? events() | TEACH_CLICKS : events());
    }

    /** PC 가 부탁한 자동 스크롤: 이 일을 끝낸 뒤 시작한다. */
    private String rollAsked(CoachPolicy.Action a, CoachPolicy.Command cmd) {
        if (cmd.book != null || android.os.Build.VERSION.SDK_INT < 26) return "이 폰에서는 자동 스크롤을 할 수 없어요.";
        String no = rollNo();
        if (ROLL_HOME.equals(no)) return "내려 볼 앱을 먼저 열어 주세요.";
        if (no != null && !no.isEmpty()) return "🔒 " + no + "에서는 자동 스크롤을 하지 않아요.";
        trail = null; // 넘기는 일은 길로 기억하지 않는다
        rollWant = a;
        return "✅ 부드럽게 내려 드릴게요. 화면을 만지시면 멈춰요.";
    }

    private void startRoll(double times, int seconds) {
        if (rollBusy() || !on(this)) return;
        if (roll == null) roll = new CoachScroll(this);
        if (!roll.start(times, seconds)) showMessage("⬇ 자동 스크롤", "지금은 자동 스크롤을 켤 수 없어요.", true);
    }

    /** 자동 스크롤을 켜는 말, 켜져 있을 때의 '더 빠르게·천천히·멈춰·계속·그만'은 PC 에 묻지 않고 바로 (plan 스레드에서). */
    private boolean rollSaid(String text) {
        if (android.os.Build.VERSION.SDK_INT < 26) return false;
        final int k = CoachScroll.said(text);
        final CoachScroll r = roll;
        boolean up = r != null && r.shown();
        if (k == CoachScroll.START && "".equals(rollNo())) {
            log("길", "자동 스크롤 켜기 — 폰이 바로");
            endTalk();
            afterTask(text, "✅ 자동 스크롤을 켰어요.");
            ui(() -> {
                hideBalloon();
                refreshRing();
                startRoll(CoachScroll.timesSaid(text), 1800);
            });
            return true;
        }
        if (!up) return false;
        if (k <= CoachScroll.START) {
            ui(() -> r.close("다른 일을 시키심"));
            return false;
        }
        log("길", "자동 스크롤 — " + (k == CoachScroll.FASTER ? "더 빠르게" : k == CoachScroll.SLOWER ? "더 천천히" : k == CoachScroll.PAUSE ? "잠깐 멈춤" : k == CoachScroll.RESUME ? "이어서" : "끄기"));
        endTalk();
        ui(() -> {
            hideBalloon();
            refreshRing();
            if (k == CoachScroll.OFF) r.close("끄라고 하심");
            else if (k == CoachScroll.PAUSE) r.pause(false, "");
            else {
                if (k != CoachScroll.RESUME) r.faster(k == CoachScroll.FASTER ? 1 : -1);
                r.resume();
            }
        });
        return true;
    }

    /** 화면이 잠잠해질 때까지 (0.7초 동안 바뀜 없음, 최대 3초). */
    private void waitSettle() {
        settle(500, 700, 3000);
    }

    private void settle(long min, long quiet, long max) {
        long start = System.currentTimeMillis();
        while (!planStop) {
            long now = System.currentTimeMillis();
            if (now - start >= min && now - lastEventAt >= quiet) return;
            if (now - start >= max) return;
            if (!sleep(Math.min(150, quiet))) return;
        }
    }

    // ---------- 1.35 빠르게 (찰스님 "이렇게 느리면 내가 하는 게 낫지"): 정해진 시간을 쉬지 않고, 화면이 바뀌어 멈추는 것을 보자마자 다음으로 ----------

    private static final long POLL_MS = 110;
    private List<CoachStep.Cell> stillC; // 방금 두 번 연달아 같은 것을 본(= 멈춘) 화면. 누르거나 밀면 버린다
    private List<AccessibilityNodeInfo> stillR;
    private String stillLook = "";
    private volatile long stillAt;

    private void still(List<CoachStep.Cell> c, List<AccessibilityNodeInfo> refs, String look) {
        stillC = c;
        stillR = refs;
        stillLook = look;
        stillAt = System.currentTimeMillis();
    }

    /** 지금 화면의 칸들 (방금 멈춘 것을 봤으면 그것을 그대로 쓴다). refs 에 짝이 되는 실제 칸. */
    private List<CoachStep.Cell> seen(List<AccessibilityNodeInfo> refs) {
        List<CoachStep.Cell> c = stillC;
        List<AccessibilityNodeInfo> r = stillR;
        if (c != null && r != null && System.currentTimeMillis() - stillAt < 350) {
            refs.addAll(r);
            return c;
        }
        return cells(appRoot(), refs);
    }

    private String lookNowText() {
        return System.currentTimeMillis() - stillAt < 350 ? stillLook : CoachStep.look(cells(appRoot(), new ArrayList<>()));
    }

    /** 화면이 was 와 달라지고 두 번 연달아 같을 때까지. 안 바뀌면 max 까지만. 돌려주는 값: 바뀌었는지. */
    private boolean until(String was, long min, long max) {
        long t0 = System.currentTimeMillis();
        String prev = null;
        boolean diff = false, wiped = false;
        while (!planStop) {
            long dt = System.currentTimeMillis() - t0;
            if (dt >= min) {
                List<AccessibilityNodeInfo> refs = new ArrayList<>();
                List<CoachStep.Cell> c = cells(appRoot(), refs);
                String now = CoachStep.look(c);
                diff = !now.equals(was);
                if (diff && now.equals(prev) && !c.isEmpty() && !CoachStep.loading(c)) {
                    still(c, refs, now);
                    return true;
                }
                prev = now;
                if (!diff && !wiped && dt > 650) { // 바뀐 것을 알리는 소식을 놓쳐 옛 화면을 보고 있을 수 있다 → 한 번만 새로 읽는다
                    wiped = true;
                    freshen();
                }
            }
            dt = System.currentTimeMillis() - t0;
            if (dt >= max) break;
            if (!sleep(Math.min(dt < min ? min - dt : POLL_MS, max - dt))) break;
        }
        return diff;
    }

    /** 앱을 연 뒤 그 앱의 화면이 떠서 멈출 때까지 (앞서 있던 화면이 먼저 보일 수 있어 min 은 지킨다). */
    private boolean arrive(String pkg, long min, long max) {
        long t0 = System.currentTimeMillis();
        String prev = null;
        while (!planStop) {
            long dt = System.currentTimeMillis() - t0;
            if (dt >= min) {
                AccessibilityNodeInfo root = appRoot();
                if (root != null && (pkg == null || pkg.isEmpty() || pkg.contentEquals(str(root.getPackageName())))) {
                    List<AccessibilityNodeInfo> refs = new ArrayList<>();
                    List<CoachStep.Cell> c = cells(root, refs);
                    String now = CoachStep.look(c);
                    if (now.equals(prev) && c.size() >= 4 && !CoachStep.loading(c)) {
                        still(c, refs, now);
                        return true;
                    }
                    prev = now;
                }
            }
            dt = System.currentTimeMillis() - t0;
            if (dt >= max) break;
            if (!sleep(Math.min(dt < min ? min - dt : POLL_MS, max - dt))) break;
        }
        return !planStop;
    }

    /** 두 번 연달아 같은 화면이 될 때까지 (방금 확인했으면 바로). */
    private void calm(long max) {
        if (System.currentTimeMillis() - stillAt < 350) return;
        long t0 = System.currentTimeMillis();
        String prev = null;
        while (!planStop) {
            List<AccessibilityNodeInfo> refs = new ArrayList<>();
            List<CoachStep.Cell> c = cells(appRoot(), refs);
            String now = CoachStep.look(c);
            if (now.equals(prev)) {
                still(c, refs, now);
                return;
            }
            prev = now;
            if (System.currentTimeMillis() - t0 >= max || !sleep(POLL_MS)) return;
        }
    }

    /** 화면 읽기의 보관분을 비운다 (안드로이드 13부터). 비우면 다음 읽기가 느려서, 바뀐 것이 안 보일 때만. */
    private void freshen() {
        if (android.os.Build.VERSION.SDK_INT < 33) return; // 그 아래는 blind 의 kick
        try {
            clearCache();
        } catch (RuntimeException ignored) {
            // 다음 읽기에서
        }
    }

    /**
     * 1.37 예약 창의 글이 끝내 안 읽힐 때: 찰스님이 그 사이 눌러 끝내셨는지 예약 목록부터 보고(두 번 예약하지 않게), 없으면 그 가게를 새로 열어 한 번만 더.
     * 목록을 못 읽으면 알 수 없으니 하지 않는다.
     */
    private String anewOnce(CoachPolicy.Command c, CoachBook.Req r, String[] app, String place, String end) {
        r.again = true;
        remember(r, place, app[2], false);
        CoachMemo.Spot sp = CoachMemo.find(spots(this), r.place, r.area);
        if (sp == null || sp.ref.isEmpty()) return end;
        String in = inList(c);
        if (planStop) return "■ 멈췄어요.";
        if (in != null && in.startsWith("✅")) return in;
        if (!CoachBook.LIST_NO.equals(in)) return end;
        log("길", "예약 목록에 없음 → 그 가게를 새로 열어 처음부터 한 번 더");
        progress("🍽 새로 열어 다시 하는 중…");
        startOver(r);
        readAll = false;
        altRoot = null;
        blankAt = 0;
        clean = true;
        boolean ok = openShop(app, sp, r);
        clean = false;
        if (!ok) return end;
        r.searched = r.mem.shop = r.fast = true;
        r.mem.preset = !r.date.isEmpty() && !r.time.isEmpty() && r.people > 0;
        return loop(c);
    }

    private static void startOver(CoachBook.Req r) {
        r.mem = new CoachStep.Mem();
        r.ticks.clear();
        r.sheet = r.before = r.formAsk = "";
        r.pressed = r.plans = 0;
        r.redo = r.listed = r.own = false;
        r.okAt = 0;
        r.okFor = "";
    }

    /** 1.37 가게 주소로 바로 연 창에서 인원·날짜가 자꾸 다르게 나올 때: 주소에 넣은 값이 엉킨 것일 수 있어 이름으로 찾아 들어가 한 번 더. */
    private String bySearch(CoachPolicy.Command c, CoachBook.Req r, String[] app, String end) {
        log("길", "바로 연 예약 창에서 안 맞음 (" + CoachPolicy.cut(end, 60) + ") → 이름으로 찾아 들어가 한 번 더");
        progress("🍽 다른 길로 다시 들어가는 중…");
        startOver(r);
        r.fast = false;
        if (!openBookApp(app, r.query)) return end;
        r.searched = bookSearched;
        if (!landed(app, r.query, 3000)) return "■ 멈췄어요.";
        return loop(c);
    }

    /** 1.37 같은 설정을 다시 건다: 안드로이드가 보관분을 비우고, 앱(크롬 엔진)에도 읽는 서비스가 있다고 다시 알려진다. */
    private void kick() {
        freshen();
        try {
            AccessibilityServiceInfo info = getServiceInfo();
            if (info != null) setServiceInfo(info);
        } catch (RuntimeException ignored) {
            // 연결 중
        }
    }

    /**
     * 시킨 일을 시작하고 끝낼 때: 화면이 멈춘 때를 새로 센다.
     * 1.35 부터 소식을 모아 받지 않는다 (설정의 notificationTimeout 0): 0.3초씩 모으면 화면을 늦게 알고, 같은 종류는 마지막 하나만 와서
     * 카톡 메시지 알림이 바로 뒤에 온 묶음 알림에 묻혔다 (안드로이드 소스의 'Allow at most one pending event').
     */
    private void quick(boolean on) {
        stillAt = 0;
        readAll = thru = thruSheet = altFirst = false; // 1.37
        innerPkg = null; // 1.47
        altRoot = null;
        blankAt = 0;
        lastRefs = new ArrayList<>();
    }

    private boolean sleep(long ms) {
        long end = System.currentTimeMillis() + ms;
        while (!planStop && System.currentTimeMillis() < end) {
            try {
                Thread.sleep(Math.min(150, Math.max(1, end - System.currentTimeMillis())));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        return !planStop;
    }

    private void progress(String text) {
        ui(() -> showRunning(text));
    }

    private void ui(Runnable r) {
        main.post(r);
    }

    // ---------- 얼굴 ----------

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private WindowManager.LayoutParams overlayLp(int w, int h) {
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(w, h, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        return lp;
    }

    private void showFace() {
        if (face != null || wm == null) return;
        int size = dp(56);
        face = new FrameLayout(this);
        ring = new GradientDrawable();
        ring.setShape(GradientDrawable.OVAL);
        ring.setColor(Color.WHITE);
        ring.setStroke(dp(3), CoachPolicy.WATCH);
        face.setBackground(ring);
        face.setPadding(dp(4), dp(4), dp(4), dp(4));
        face.setElevation(dp(6));
        ImageView img = new ImageView(this);
        img.setImageDrawable(getApplicationInfo().loadIcon(getPackageManager()));
        img.setScaleType(ImageView.ScaleType.CENTER_CROP);
        img.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View v, Outline o) {
                o.setOval(0, 0, v.getWidth(), v.getHeight());
            }
        });
        img.setClipToOutline(true);
        face.addView(img, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        badge = new TextView(this);
        badge.setTextSize(12);
        badge.setGravity(Gravity.CENTER);
        GradientDrawable bb = new GradientDrawable();
        bb.setShape(GradientDrawable.OVAL);
        bb.setColor(Color.WHITE);
        badge.setBackground(bb);
        badge.setVisibility(View.GONE);
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(dp(20), dp(20), Gravity.BOTTOM | Gravity.END);
        face.addView(badge, blp);
        face.setContentDescription("자비스 코치");
        faceLp = overlayLp(size, size);
        DisplayMetrics m = getResources().getDisplayMetrics();
        SharedPreferences p = prefs(this);
        faceLp.x = clamp(p.getInt("face_x", m.widthPixels - size - dp(12)), 0, m.widthPixels - size);
        faceLp.y = clamp(p.getInt("face_y", (int) (m.heightPixels * 0.62f)), 0, m.heightPixels - size);
        face.setOnTouchListener(new FaceTouch());
        try {
            wm.addView(face, faceLp);
            faceError = null;
        } catch (RuntimeException e) {
            faceError = e.getClass().getSimpleName() + ": " + e.getMessage();
            face = null;
        }
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    private void setRing(String state) {
        ringState = state;
        if (face == null || ring == null) return;
        int color;
        String b = "";
        float alpha = 1f;
        switch (state) {
            case "think":
                color = CoachPolicy.THINK;
                b = "…";
                break;
            case "tip":
                color = CoachPolicy.TIP;
                b = "💡";
                break;
            case "note": // 1.35 안 보신 중요 카톡이 있음
                color = CoachPolicy.TIP;
                b = "💬";
                break;
            case "private":
                color = CoachPolicy.PRIVATE;
                b = "🔒";
                alpha = 0.7f;
                break;
            case "rest":
                color = CoachPolicy.REST;
                b = "z";
                alpha = 0.55f;
                break;
            case "run":
                color = CoachPolicy.RUN;
                b = "▶";
                break;
            case "error":
                color = CoachPolicy.ERROR;
                b = "!";
                break;
            default:
                color = CoachPolicy.WATCH;
        }
        ring.setStroke(dp(3), color);
        boolean dim = dimmed();
        face.setAlpha(dim ? 0.4f : alpha);
        sizeFace(dim);
        badge.setText(b);
        badge.setTextColor(color);
        badge.setVisibility(b.isEmpty() ? View.GONE : View.VISIBLE);
        face.setContentDescription("자비스 코치 · " + state);
    }

    // ---------- 1.68 내리는 동안 말풍선 숨기기 (찰스님 "말풍선때문에 거슬려 내릴때는 말풍선 넣어줘", 연락 창구 0c20) ----------

    private volatile boolean quiet, quietRun, quietEnd; // 지금 숨김 · 이 일에서 숨긴 적이 있음 · 마지막 답도 숨기라고 함
    private static final long WHISPER_MS = 1500, QUIET_END_MS = 4000;
    private TextView whisper;
    private boolean small; // 얼굴을 작게 해 둠

    /** /plan 답에 "quiet":true 가 붙었는지 (plan 스레드에서). 승인·[취소] 안내는 이것과 상관없이 뜬다. */
    private void quietly(boolean on, boolean done) {
        boolean first = on && !quietRun, back = !on && quiet;
        quiet = on;
        quietEnd = on && done;
        if (on) quietRun = true;
        if (!first && !back) return;
        log("말풍선", on ? "내리는 동안 숨김 — 얼굴을 누르시면 멈춤" : "다시 보임");
        ui(() -> {
            if (first && quiet) {
                hideBalloon();
                if (!done) whisper("내려 드릴게요 · 얼굴을 누르면 멈춰요");
            }
            refreshRing();
        });
    }

    /** 얼굴 옆에 작게 잠깐. 손가락은 그대로 지나간다. */
    private void whisper(String text) {
        noWhisper();
        if (face == null || wm == null) return;
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(11.5f);
        t.setTextColor(Color.WHITE);
        t.setPadding(dp(10), dp(5), dp(10), dp(5));
        GradientDrawable d = new GradientDrawable();
        d.setColor(Color.argb(200, 15, 23, 42));
        d.setCornerRadius(dp(12));
        t.setBackground(d);
        WindowManager.LayoutParams lp = overlayLp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        int w = getResources().getDisplayMetrics().widthPixels;
        boolean right = faceLp.x + dp(28) > w / 2;
        lp.gravity = Gravity.TOP | (right ? Gravity.RIGHT : Gravity.LEFT);
        lp.x = right ? Math.max(0, w - faceLp.x + dp(4)) : faceLp.x + dp(60);
        lp.y = faceLp.y + dp(14);
        try {
            wm.addView(t, lp);
            whisper = t;
            main.postDelayed(whisperOff, WHISPER_MS);
        } catch (RuntimeException ignored) {
            // 창을 띄울 수 없음
        }
    }

    private final Runnable whisperOff = this::noWhisper;

    private void noWhisper() {
        main.removeCallbacks(whisperOff);
        if (whisper != null) try {
            wm.removeView(whisper);
        } catch (RuntimeException ignored) {
            // 이미 사라짐
        }
        whisper = null;
    }

    /** 얼굴을 작고 흐리게 둘 때인지. 확인 카드가 떠 있으면 또렷하게. */
    private boolean dimmed() {
        return confirmQ == null && (quiet && planRunning || roll != null && roll.shown());
    }

    /** 가운데는 그대로 두고 크기만 바꾼다. */
    private void sizeFace(boolean dim) {
        if (dim == small || face == null || faceLp == null) return;
        small = dim;
        int size = dp(dim ? 40 : 56), by = (faceLp.width - size) / 2;
        DisplayMetrics m = getResources().getDisplayMetrics();
        faceLp.x = clamp(faceLp.x + by, 0, m.widthPixels - size);
        faceLp.y = clamp(faceLp.y + by, 0, m.heightPixels - size);
        faceLp.width = faceLp.height = size;
        try {
            wm.updateViewLayout(face, faceLp);
        } catch (RuntimeException ignored) {
            // 막 사라짐
        }
    }

    private int passing; // 지금 손짓이 지나가게 해 둔 창 (1 얼굴 · 2 말풍선 · 4 카톡 카드)

    private View mine(int i) {
        return i == 0 ? face : i == 1 ? balloon : noteBar;
    }

    private WindowManager.LayoutParams mineLp(int i) {
        return i == 0 ? faceLp : i == 1 ? balloonLp : noteLp;
    }

    /** 제 창 i 가 그 자리를 가리는지. */
    private boolean covers(int i, float x, float y) {
        View v = mine(i);
        if (v == null || mineLp(i) == null || v.getParent() == null) return false;
        try {
            int[] at = new int[2];
            v.getLocationOnScreen(at);
            return CoachHand.covers(at[0], at[1], v.getWidth(), v.getHeight(), x, y, dp(28));
        } catch (RuntimeException e) {
            return true; // 막 바뀌는 중
        }
    }

    /** 그 자리를 가린 제 창만 손짓이 지나가게 (다른 때는 그대로 눌린다 — ■ 멈추기가 늘 들게). 방금 바꾼 것이 있으면 true: 먹을 때까지 기다려야 한다. */
    private boolean letThrough(float x, float y) {
        boolean fresh = floating != null && floating.hand(true);
        for (int i = 0; i < 3; i++) {
            if (!covers(i, x, y)) {
                touchAgain(i);
                continue;
            }
            WindowManager.LayoutParams lp = mineLp(i);
            if ((lp.flags & WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE) != 0) continue; // 이미 지나감
            passing |= 1 << i;
            fresh = true;
            lp.flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
            relay(i);
        }
        return fresh;
    }

    private void touchAgain(int i) {
        if ((passing & 1 << i) == 0) return;
        passing &= ~(1 << i);
        WindowManager.LayoutParams lp = mineLp(i);
        if (lp == null) return;
        lp.flags &= ~WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE; // 그사이 접힌 창도 다음에 뜰 때 눌리게
        relay(i);
    }

    private void relay(int i) {
        View v = mine(i);
        if (v == null || v.getParent() == null) return;
        try {
            wm.updateViewLayout(v, mineLp(i));
        } catch (RuntimeException ignored) {
            // 막 사라짐
        }
    }

    private final class FaceTouch implements View.OnTouchListener {
        float downX, downY;
        long tapAt; // 1.56 바로 앞에 한 번 누르고 뗀 때
        boolean second;
        String ringWas, ideasWas;
        int startX, startY;
        boolean dragging, longFired;
        final Runnable longPress = () -> {
            longFired = true;
            setOn(CoachService.this, false);
            Toast.makeText(CoachService.this, "자비스 코치를 껐어요 — '자비스 코치' 앱에서 다시 켤 수 있어요", Toast.LENGTH_LONG).show();
        };

        @Override
        public boolean onTouch(View v, MotionEvent e) {
            if (ownHand(e)) return true; // 1.41 길게 누르는 손짓이 얼굴에 닿아 코치를 꺼 버리지 않게
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = e.getRawX();
                    downY = e.getRawY();
                    second = CoachJarvis.twice(tapAt, android.os.SystemClock.uptimeMillis());
                    tapAt = 0;
                    startX = faceLp.x;
                    startY = faceLp.y;
                    dragging = false;
                    longFired = false;
                    main.postDelayed(longPress, 800);
                    return true;
                case MotionEvent.ACTION_MOVE:
                    float dx = e.getRawX() - downX, dy = e.getRawY() - downY;
                    if (!dragging && Math.hypot(dx, dy) > dp(10)) {
                        dragging = true;
                        main.removeCallbacks(longPress);
                        hideBalloon();
                    }
                    if (dragging && face != null) {
                        DisplayMetrics m = getResources().getDisplayMetrics();
                        faceLp.x = clamp(startX + (int) dx, 0, m.widthPixels - face.getWidth());
                        faceLp.y = clamp(startY + (int) dy, 0, m.heightPixels - face.getHeight());
                        try {
                            wm.updateViewLayout(face, faceLp);
                        } catch (RuntimeException ignored) {
                            // 막 사라짐
                        }
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    main.removeCallbacks(longPress);
                    if (dragging) {
                        prefs(CoachService.this).edit().putInt("face_x", faceLp.x).putInt("face_y", faceLp.y).apply();
                    } else if (!longFired && e.getActionMasked() == MotionEvent.ACTION_UP) {
                        // 1.56 한 번 누르기는 기다리지 않고 전처럼 바로. 0.3초 안에 또 누르시면 방금 뜬 말풍선을 거두고 자비스에게 묻기
                        if (second && faceTwice(ringWas, ideasWas)) return true;
                        ringWas = ringState;
                        ideasWas = prefs(CoachService.this).getString("idea_stats", "");
                        onFaceTap();
                        tapAt = android.os.SystemClock.uptimeMillis();
                    }
                    return true;
                default:
                    return false;
            }
        }
    }

    // ---------- 1.56 자비스에게 묻기 (답은 PC 자비스의 /coach 화면이 그린다 — CoachJarvisActivity) ----------

    private LinearLayout rowJarvis;
    private volatile long jarvisLookAt;

    /** 서버가 알려 준 답 화면의 길 ("/coach"). 빈 글이면 꺼진 것 — 단추도 두 번 누르기도 없다. */
    static String jarvisPath(Context c) {
        return prefs(c).getString(CoachJarvis.KEY, "");
    }

    /** 1.58 떠 있는 창의 화면 주소 ("/coach?float=1"). 빈 글이면 PC 자비스가 아직 모르거나 설정에서 끔 → 투명한 창으로. */
    static String floatPath(Context c) {
        return floatOn(c) ? prefs(c).getString(CoachJarvis.FLOAT, "") : "";
    }

    static boolean floatKnown(Context c) {
        return !prefs(c).getString(CoachJarvis.FLOAT, "").isEmpty();
    }

    static boolean floatOn(Context c) {
        return prefs(c).getBoolean("float_on", true);
    }

    static void setFloatOn(Context c, boolean on) {
        prefs(c).edit().putBoolean("float_on", on).apply();
        CoachService s = instance;
        if (s != null && !on) s.main.post(() -> {
            if (s.floating != null) s.floating.close();
        });
    }

    static volatile boolean askMic; // 1.59 🎙 시키기가 듣는 중

    static void askMic(boolean on) {
        if (askMic == on) return;
        askMic = on;
        askAt = android.os.SystemClock.elapsedRealtime();
        CoachService s = instance;
        if (s != null && on) {
            s.main.post(s::hushAloud); // 1.69 읽던 소리를 말씀으로 듣지 않게
            s.main.post(CoachService::hushStop);
            s.aim = null;
            s.aimed = false;
        }
        if (s != null) s.main.post(s::syncFloat);
    }

    // 1.64 가리키며 말하기 (연락 창구 7a36): 말씀을 시작하신 순간의 점 자리 하나만 기억한다
    private static volatile long askAt; // 듣기를 켜거나 끈 때
    private volatile CoachPoint.Aim aim;
    private volatile boolean aimed; // 이번 듣기에서 이미 정했음 (말씀하시는 동안 점이 흔들려도 그대로)

    /** 🎙 시키기에 말씀하시는 중인지 (창이 갑자기 닫혀도 2분 뒤에는 아닌 것으로). */
    static boolean talking() {
        return askMic && android.os.SystemClock.elapsedRealtime() - askAt < 120_000;
    }

    /** 말씀이 시작됨 (한 번 듣는 동안 처음 것만). */
    static void speechBegan() {
        CoachService s = instance;
        if (s == null || !askMic || s.aimed) return;
        s.aimed = true;
        CoachPointer c = s.pointer;
        CoachPoint.Aim a = c == null ? null : c.aim(true);
        if (a == null) return;
        AccessibilityNodeInfo r = s.appRoot();
        a.pkg = r == null ? "" : str(r.getPackageName());
        s.aim = a;
        c.ring(a);
        s.log("듣기", "손으로 가리키며 말씀하심"); // 자리는 적지 않는다
    }

    /** 방금 말씀과 함께 가리키신 자리 (한 번만). */
    private CoachPoint.Aim takeAim() {
        CoachPoint.Aim a = aim;
        aim = null;
        return askMic || android.os.SystemClock.elapsedRealtime() - askAt < 5_000 ? a : null;
    }

    /**
     * 1.59 말풍선이 부탁한 '누르는 일'(mission, 연락 창구 20261227-143851-server-0309): 🎙 시키기로 그 말을 하신 것과 같게.
     * no = 못 받는 까닭(CoachJarvis.mission). 금융·결제 앱 차단과 확인 카드는 시키기의 것을 그대로 지난다.
     */
    String missionNo = ""; // 바로 앞 부탁을 못 받은 까닭 (말풍선에 알린다)

    boolean mission(CoachJarvis.Msg m, String no, long wait) {
        if (no.isEmpty() && !on(this)) no = "off";
        if (no.isEmpty() && (planRunning || confirmQ != null || teaching)) no = "busy";
        if (no.isEmpty() && money()) no = "money";
        missionNo = no;
        if (!no.isEmpty()) {
            log("자비스", "말풍선의 부탁(누르는 일)을 받지 않음 — " + no);
            if (no.equals("money")) showMessage("🔒 보호 중", "금융·결제·인증 앱은 대신 누르지 않아요.", false);
            else if (no.equals("old")) Toast.makeText(this, "말씀하신 지 좀 지나서 누르지 않았어요 — 다시 말씀해 주세요", Toast.LENGTH_LONG).show();
            else if (no.equals("busy")) Toast.makeText(this, "다른 일을 하는 중이에요 — 끝나면 다시 말씀해 주세요", Toast.LENGTH_LONG).show();
            return false;
        }
        talk = true; // 끝나면 시키기처럼 이어서 듣기 (설정을 따름)
        plan.postDelayed(() -> runMission(m.value, m.pkg, m.app), wait);
        return true;
    }

    /** 앱이 정해져 온 일이라, 말의 갈래(예약·카톡·길안내)를 다시 가리지 않고 그 앱을 열어 PC 의 계획대로 누른다. */
    private void runMission(String goal, String pkg, String name) {
        String got = pkg.isEmpty() && name.isEmpty() ? null : CoachPolicy.matchApp(apps(), pkg, name);
        if (pkg.isEmpty() && name.isEmpty() || got != null && CoachPolicy.messenger(got, label(got)) || CoachPolicy.bulkSocial(goal)) {
            runGoal(goal); // 대화 앱(보내기 승인)·앱을 모르는 일·대신하지 않는 일은 말로 시키신 것과 똑같이
            return;
        }
        if (planRunning) return;
        CoachLog.start(this, goal);
        log("화면", "지금 앱: " + currentPkg() + " · 코치 " + myVersion());
        log("길", "말풍선에서 부탁한 일 — 앱 '" + (name.isEmpty() ? pkg : name) + "' " + (got == null ? "없음" : got.equals(pkg) ? "있음" : "이름으로 찾음 (" + got + ")"));
        headText = "";
        begin(goal);
        chatDeep |= chatJob && CoachPrivate.mixed(chatAt, System.currentTimeMillis());
        if (got == null) {
            String end = "'" + (name.isEmpty() ? pkg : name) + "' 앱이 이 폰에 없어요. 설치하신 뒤 다시 말씀해 주세요.";
            log("끝", end);
            ui(() -> showMessage("시키기", end, false));
            afterTask(goal, end);
            return;
        }
        log("앱", "'" + label(got) + "' 공유 글 받기 " + takes(got, new Intent(Intent.ACTION_SEND).setType("text/plain"))
                + " · 위치 주소(geo) 받기 " + takes(got, new Intent(Intent.ACTION_VIEW, android.net.Uri.parse("geo:37.5,127.0?q=37.5,127.0")))); // 다음에 더 빠른 길이 있는지 보려고
        CoachPolicy.Command c = new CoachPolicy.Command();
        c.goal = c.said = c.heard = goal;
        c.explicit = true;
        c.pkg = got;
        c.appName = name;
        CoachPolicy.Action a = new CoachPolicy.Action();
        a.type = "open_app";
        a.pkg = got;
        a.appName = name;
        c.initial.add(a);
        runCommand(c);
    }

    private String takes(String pkg, Intent i) {
        try {
            return getPackageManager().queryIntentActivities(i.setPackage(pkg), 0).isEmpty() ? "안 됨" : "됨";
        } catch (RuntimeException e) {
            return "모름";
        }
    }

    CoachFloat floating; // 1.58 자비스 답이 떠 있는 창 (한 번도 안 띄웠으면 null)

    /** 떠 있는 답 창이 비켜야 할 때: 코치가 일하는 중(승인·보여 주기 포함) · 잠금 화면 · 금융·결제·인증 앱 위. */
    boolean floatAside() {
        return planRunning || confirmQ != null || teaching || away() || money();
    }

    private void syncFloat() {
        if (floating != null) floating.sync();
    }

    /** 자판의 위쪽 자리 (화면의 점). 없거나 떠 있는 작은 자판이면 -1. */
    int imeTop() {
        try {
            int w = getResources().getDisplayMetrics().widthPixels;
            for (AccessibilityWindowInfo x : getWindows()) {
                if (x.getType() != AccessibilityWindowInfo.TYPE_INPUT_METHOD) continue;
                Rect r = new Rect();
                x.getBoundsInScreen(r);
                if (r.width() * 10 >= w * 6 && r.height() >= dp(100) && r.top > 0) return r.top;
            }
        } catch (RuntimeException ignored) {
            // 창이 바뀌는 중
        }
        return -1;
    }

    /** 로그인하고 오셨는지 서버에 묻는다 (떠 있는 창이 로그인을 기다릴 때만). */
    void askJarvis() {
        try {
            net.execute(() -> CoachApi.get(getApplicationContext(), "/api/mobile_coach/status"));
        } catch (RuntimeException ignored) {
            // 끝나는 중
        }
    }

    @Override
    public void onConfigurationChanged(android.content.res.Configuration c) {
        super.onConfigurationChanged(c);
        if (floating != null) floating.turned(); // 화면을 돌리거나 접고 펴심
        if (pointer != null) pointer.turned();
    }

    // ---------- 손동작 포인터 (--hand 로 만든 앱에만. 연락 창구 20261227-172353-server-667d) ----------

    private LinearLayout rowHand;
    private TextView pillHand;
    CoachPointer pointer;

    /** 카메라 권한을 넣어 만든 앱인지. */
    static boolean handBuilt(Context c) {
        JSONObject cfg = CoachApi.config(c);
        return cfg != null && cfg.optBoolean("hand", false);
    }

    /** 단추를 보일지: 그렇게 만든 앱이고, 자비스 PC 에 화면(/hand)이 있을 때. */
    static boolean handOn(Context c) {
        return handBuilt(c) && prefs(c).getBoolean("hand_page", false);
    }

    static void handSeen(Context c, boolean there) {
        if (prefs(c).getBoolean("hand_page", false) != there) prefs(c).edit().putBoolean("hand_page", there).apply();
    }

    /** 켜고 끄기 (단추·말). 하던 일·확인 카드·금융 앱 위에서는 켜지 않는다. */
    void pointer(boolean yes) {
        if (!yes) {
            if (pointer != null) pointer.close("찰스님이 끔");
            hideBalloon();
            return;
        }
        if (!handOn(this) || confirmQ != null || planRunning || teaching || away()) return;
        if (money()) {
            pointerNote("금융·결제·인증 앱 위에서는 손동작도 쉬어요. 다른 화면에서 켜 주세요.");
            return;
        }
        hideBalloon();
        if (pointer == null) pointer = new CoachPointer(this);
        pointer.start();
    }

    /** 말로 켜고 끄기 (폰이 알아들었거나 자비스가 /command 로 알려 줌). */
    private void handSaid(String text, boolean yes) {
        boolean built = handBuilt(this);
        log("길", "손동작 " + (yes ? "켜기" : "끄기") + (built ? "" : " — 이 버전에는 없음"));
        String no = "이 버전에는 손동작(카메라)이 들어 있지 않아요.";
        if (built && yes) endTalk(); // 이어서 듣는 창이 손동작 위에 다시 뜨지 않게
        afterTask(text, !built ? no : yes ? "🖐 손동작을 켭니다" : "🖐 손동작을 껐어요");
        if (built && yes) handSeen(this, true); // 자비스가 켜라고 했으면 화면도 있다 (없으면 열 때 404 로 알게 된다)
        ui(() -> {
            hideBalloon();
            refreshRing();
            if (built) pointer(yes);
            else pointerNote(no);
        });
    }

    void pointerNote(String text) {
        ui(() -> showMessage("🖐 손동작", text, false));
    }

    /** 손동작을 끄면 그 손동작이 띄운 확인 카드도 거둔다. */
    void pointerOff() {
        if (handAsking) answerConfirm(false);
    }

    int[] screen() {
        return screenSize();
    }

    /** 코치가 대신 누르는 중인지 (찰스님의 손가락과 가르기 위해). */
    boolean pressing(long when) {
        long ago = android.os.SystemClock.elapsedRealtime() - when;
        return System.currentTimeMillis() - ago <= handTill || roll != null && roll.own(android.os.SystemClock.uptimeMillis() - ago);
    }

    private volatile boolean handAsking; // 손동작이 띄운 확인 카드

    /** 코치의 얼굴·말풍선·카톡 카드·답 창이 그 네모를 가리는지. */
    boolean pointHidden(Rect r) {
        for (int i = 0; i < 4; i++) {
            Rect m = mineRect(i);
            if (m != null && Rect.intersects(m, r)) return true;
        }
        return false;
    }

    private Rect mineRect(int i) {
        if (i == 3) return floating == null ? null : floating.at();
        View v = mine(i);
        if (v == null || v.getParent() == null || v.getVisibility() != View.VISIBLE) return null;
        int[] at = new int[2];
        v.getLocationOnScreen(at);
        return new Rect(at[0], at[1], at[0] + v.getWidth(), at[1] + v.getHeight());
    }

    /** 보이는 앱 중에 카메라를 멈춰야 할 것이 있으면 그 이름, 없으면 "". */
    String pointBlock() {
        String b = pointSee();
        return b == null ? "" : b;
    }

    /** pointBlock 과 같되, 화면이 바뀌는 순간이라 못 읽었으면 null. */
    String pointSee() {
        if (away()) return "잠금 화면";
        try {
            List<AccessibilityNodeInfo> roots = new ArrayList<>();
            for (AccessibilityWindowInfo w : getWindows()) {
                if (w.getType() != AccessibilityWindowInfo.TYPE_APPLICATION) continue;
                AccessibilityNodeInfo r = w.getRoot();
                if (r != null) roots.add(r);
            }
            if (roots.isEmpty() && appRoot() != null) roots.add(appRoot());
            if (roots.isEmpty()) return null;
            for (AccessibilityNodeInfo r : roots) {
                String pkg = str(r.getPackageName()), b = CoachPoint.block(pkg, label(pkg), false);
                if (!b.isEmpty()) return b;
            }
            for (AccessibilityNodeInfo r : roots) if (password(r)) return CoachPoint.block("", "", true);
        } catch (RuntimeException ignored) {
            return null; // 화면이 바뀌는 중 — 다음에 다시 본다
        }
        return "";
    }

    private boolean password(AccessibilityNodeInfo root) {
        ArrayDeque<AccessibilityNodeInfo> q = new ArrayDeque<>();
        q.add(root);
        for (int seen = 0; !q.isEmpty() && seen < 600; seen++) {
            AccessibilityNodeInfo n = q.poll();
            if (n == null || !n.isVisibleToUser()) continue;
            if (n.isPassword()) return true;
            kids(q, n);
        }
        return false;
    }

    /** 그 자리의 맨 위 창 (제 창은 빼고). 없으면 null. */
    private AccessibilityWindowInfo windowAt(int x, int y) {
        Rect r = new Rect();
        for (AccessibilityWindowInfo w : getWindows()) { // 위에 있는 것부터
            if (w.getType() == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY) continue;
            w.getBoundsInScreen(r);
            if (r.contains(x, y)) return w;
        }
        return null;
    }

    /** 손동작으로 그 자리를 누르거나 넘겨도 되는지. 안 되면 까닭, 되면 "" (root[0] = 그 창). */
    private String pointGate(int x, int y, AccessibilityNodeInfo[] root) {
        if (confirmQ != null) return "확인 카드는 손가락으로 눌러 주세요";
        if (planRunning) return "시키신 일을 하는 중이에요";
        if (pointer == null || !pointer.up) return "손동작이 꺼져 있어요";
        Rect at = new Rect(x, y, x + 1, y + 1), own = pointer.at();
        if (own != null && Rect.intersects(own, at) || pointHidden(at)) return "자비스 창은 손가락으로 눌러 주세요";
        String b = pointBlock();
        if (!b.isEmpty()) return b + "에서는 누르지 않아요";
        AccessibilityWindowInfo w = windowAt(x, y);
        if (w != null && w.getType() == AccessibilityWindowInfo.TYPE_INPUT_METHOD) return "자판은 손가락으로 눌러 주세요";
        AccessibilityNodeInfo r = w == null ? null : w.getRoot();
        if (r == null) return "화면을 읽을 수 없어 누르지 않았어요";
        String pkg = str(r.getPackageName());
        if (CoachPolicy.blockedForControl(pkg, label(pkg), "")) return "보호하는 앱이라 누르지 않아요";
        if (CoachPoint.system(pkg)) return "허락·설치 창은 손가락으로 눌러 주세요";
        root[0] = r;
        return "";
    }

    /** 손동작의 누르기 하나 (손동작 스레드에서). 눌렀으면 "", 아니면 까닭. name[0] = 화면에 돌려줄 단추 이름. */
    String pointPress(double px, double py, String[] name) {
        int[] z = screenSize();
        int x = CoachPoint.px(px, z[0]), y = CoachPoint.px(py, z[1]);
        AccessibilityNodeInfo[] root = {null};
        String no = pointGate(x, y, root);
        if (!no.isEmpty()) return no;
        String pkg = str(root[0].getPackageName());
        int[] near = pointNear(root[0], x, y);
        if (near != null && pointGate(near[0], near[1], new AccessibilityNodeInfo[1]).isEmpty() && !pointAsk(pkg, pointWords(root[0], near[0], near[1]))) {
            x = near[0]; // 승인이 필요한 단추로는 맞추지 않는다 (정확히 가리키셨을 때만)
            y = near[1];
        }
        String[] t = pointWords(root[0], x, y);
        name[0] = CoachPoint.name(pkg, label(pkg), t[0]);
        boolean ask = pointAsk(pkg, t);
        if (ask) {
            if (!pointConfirm(name[0].isEmpty() ? "이 단추" : "'" + name[0] + "'")) return "승인하지 않으셔서 누르지 않았어요";
            root[0] = null;
            no = pointGate(x, y, root);
            if (!no.isEmpty()) return no;
            if (!pkg.equals(str(root[0].getPackageName())) || !java.util.Arrays.equals(t, pointWords(root[0], x, y))) return "그사이 화면이 바뀌어서 누르지 않았어요";
        }
        Path p = new Path();
        p.moveTo(x, y);
        return pointGesture(p, 60, "누르지 못했어요", "눌렀는데 확인이 늦어요. 화면을 봐 주세요");
    }

    /** 바로 누르지 않고 여쭐 단추인지 (예약의 마지막 누르기도). */
    private boolean pointAsk(String pkg, String[] t) {
        if (CoachPoint.ask(pkg, label(pkg), t[0], t[1])) return true;
        if (t[0].isEmpty()) return false;
        Screen now = capture("", true);
        return now != null && now.nodes != null && CoachBook.bookingPress(t[0], CoachBook.screenText(now.nodes));
    }

    private static boolean pressable(AccessibilityNodeInfo n) {
        return n.isClickable() || n.isLongClickable() || n.isCheckable() || n.isEditable();
    }

    /** 그 자리에 누를 것이 없을 때만: 24dp 안에서 가장 가까운 단추의 안쪽 자리. 없으면 null. */
    private int[] pointNear(AccessibilityNodeInfo root, int x, int y) {
        AccessibilityNodeInfo at = nodeAt(root, x, y);
        if (at != null && CoachPoint.canvas(str(at.getClassName()))) return null;
        for (AccessibilityNodeInfo n = at; n != null; n = n.getParent()) if (pressable(n)) return null;
        float dp = getResources().getDisplayMetrics().density;
        double best = CoachPoint.NEAR * dp;
        AccessibilityNodeInfo hit = null;
        ArrayDeque<AccessibilityNodeInfo> q = new ArrayDeque<>();
        q.add(root);
        Rect r = new Rect();
        for (int seen = 0; !q.isEmpty() && seen < 800; seen++) {
            AccessibilityNodeInfo n = q.poll();
            if (n == null || !n.isVisibleToUser()) continue;
            n.getBoundsInScreen(r);
            if (n.isClickable() && n.isEnabled() && !r.isEmpty()) {
                double d = CoachPoint.far(x, y, r.left, r.top, r.right, r.bottom);
                if (d <= best && (hit == null || d < best)) {
                    best = d;
                    hit = n;
                }
            }
            kids(q, n);
        }
        if (hit == null) return null;
        hit.getBoundsInScreen(r);
        int[] p = CoachPoint.inside(x, y, r.left, r.top, r.right, r.bottom, Math.round(6 * dp));
        AccessibilityNodeInfo c = nodeAt(root, p[0], p[1]);
        while (c != null && !c.isClickable()) c = c.getParent();
        return hit.equals(c) ? p : null; // 다른 것이 덮고 있으면 맞추지 않는다
    }

    /** {그 자리 단추의 글, 그것과 그것을 품은 누르는 칸의 글 전부}. */
    private String[] pointWords(AccessibilityNodeInfo root, int x, int y) {
        AccessibilityNodeInfo n = nodeAt(root, x, y), c = n;
        while (c != null && !c.isClickable()) c = c.getParent();
        if (n == null) return new String[]{"", ""};
        String own = (str(n.getText()) + " " + str(n.getContentDescription())).trim();
        if (own.isEmpty() && c != null) own = (str(c.getText()) + " " + str(c.getContentDescription())).trim();
        return new String[]{own, (texts(n) + (c == null || c == n ? "" : texts(c))).trim()};
    }

    /** 손동작의 넘기기 하나. */
    String pointSwipe(double px, double py, double dy) {
        int[] z = screenSize(), w = CoachPoint.swipe(px, py, dy, z[0], z[1]);
        if (w == null) return "너무 짧아요";
        String no = pointGate(w[0], w[1], new AccessibilityNodeInfo[1]);
        if (!no.isEmpty()) return no;
        Path p = new Path();
        p.moveTo(w[0], w[1]);
        p.lineTo(w[0], w[2]);
        return pointGesture(p, 220, "넘기지 못했어요", "넘겼는데 확인이 늦어요");
    }

    /** 손동작의 홈·뒤로·최근 앱 하나 (손동작 스레드에서). 했으면 "", 아니면 까닭. 승인 카드는 승인도 취소도 손가락으로만. */
    String pointKey(String name, long cameAt) {
        if (confirmQ != null) return "확인 카드는 손가락으로 눌러 주세요";
        if (planRunning) return "시키신 일을 하는 중이에요";
        CoachPointer c = pointer;
        if (c == null || !c.up) return "손동작이 꺼져 있어요";
        if (c.justTouched()) return "방금 손가락으로 만지셔서 쉬어요";
        String b = pointBlock();
        if (!b.isEmpty()) return b + "에서는 쉬어요";
        if ("back".equals(name)) { // 뒤로는 앞에 있는 앱이 받는다: 누르기를 막는 곳은 뒤로도 막는다 (홈·최근 앱은 폰이 받는다)
            AccessibilityNodeInfo r = appRoot();
            String pkg = r == null ? "" : str(r.getPackageName());
            if (CoachPoint.system(pkg)) return "허락·설치 창은 손가락으로 눌러 주세요";
            if (CoachPolicy.blockedForControl(pkg, label(pkg), "")) return "보호하는 앱이라 하지 않아요";
        }
        int act = "home".equals(name) ? GLOBAL_ACTION_HOME : "back".equals(name) ? GLOBAL_ACTION_BACK : "recents".equals(name) ? GLOBAL_ACTION_RECENTS : 0;
        if (android.os.SystemClock.elapsedRealtime() - cameAt > CoachPoint.LATE_MS) return "너무 늦어서 하지 않았어요. 다시 해 주세요";
        return act != 0 && performGlobalAction(act) ? "" : "폰이 받지 않았어요";
    }

    /**
     * 손동작의 옆 화면 하나 (연락 창구 3aa2). dx -1 = 다음 화면, 1 = 앞 화면. 했으면 "", 아니면 까닭.
     * 옆으로 미는 것이 전화·문자·삭제가 되는 목록이 있어, 옆으로 넘어가는 칸이 있을 때 그 칸의 동작으로만 한다. 손가락 흉내는 홈 화면에서만.
     */
    String pointSide(double px, double py, int dx, long cameAt) {
        CoachPointer c = pointer;
        if (c != null && c.justTouched()) return "방금 손가락으로 만지셔서 쉬어요";
        int[] z = screenSize();
        int x = CoachPoint.px(px, z[0]), y = CoachPoint.px(py, z[1]);
        AccessibilityNodeInfo[] root = {null};
        String no = pointGate(x, y, root);
        if (!no.isEmpty()) return no;
        String late = "너무 늦어서 하지 않았어요. 다시 해 주세요";
        AccessibilityNodeInfo n = nodeAt(root[0], x, y);
        for (int i = 0; n != null && i < 40; i++, n = n.getParent()) {
            int act = sideAction(n, dx < 0);
            if (act == 0) continue;
            if (android.os.SystemClock.elapsedRealtime() - cameAt > CoachPoint.LATE_MS) return late;
            if (n.performAction(act)) return "";
        }
        String app = str(root[0].getPackageName());
        if (!CoachPoint.launcher(app) && (!app.equals(homePkg()) || app.equals("com.android.settings"))) return "여기는 옆으로 넘길 화면이 없어요";
        List<int[]> mine = new ArrayList<>();
        for (int i = -1; i < 4; i++) {
            Rect r = i >= 0 ? mineRect(i) : c == null ? null : c.at();
            if (r != null) mine.add(new int[]{r.left, r.top, r.right, r.bottom});
        }
        int[] w = CoachPoint.flick(py, dx, z[0], z[1], mine);
        if (w == null) return "자비스 창이 가려서 넘기지 못했어요";
        if (android.os.SystemClock.elapsedRealtime() - cameAt > CoachPoint.LATE_MS) return late;
        Path p = new Path();
        p.moveTo(w[0], w[2]);
        p.lineTo(w[1], w[2]);
        return pointGesture(p, 220, "넘기지 못했어요", "넘겼는데 확인이 늦어요");
    }

    /** 그 칸을 옆으로 한 장 넘기는 동작 (없으면 0). 위아래로 움직이는 칸과 소리·밝기 막대는 아니다. */
    private static int sideAction(AccessibilityNodeInfo n, boolean next) {
        if (n.getRangeInfo() != null || CoachPoint.canvas(str(n.getClassName()))) return 0;
        List<AccessibilityNodeInfo.AccessibilityAction> l = n.getActionList();
        AccessibilityNodeInfo.AccessibilityAction step = next ? AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_RIGHT : AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_LEFT;
        boolean tall = l.contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_UP) || l.contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_DOWN);
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            AccessibilityNodeInfo.AccessibilityAction page = next ? AccessibilityNodeInfo.AccessibilityAction.ACTION_PAGE_RIGHT : AccessibilityNodeInfo.AccessibilityAction.ACTION_PAGE_LEFT;
            if (l.contains(page)) return page.getId();
            tall |= l.contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_PAGE_UP) || l.contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_PAGE_DOWN);
        }
        if (l.contains(step)) return step.getId();
        AccessibilityNodeInfo.CollectionInfo c = n.getCollectionInfo();
        boolean flat = c != null ? c.getRowCount() == 1 && c.getColumnCount() > 1 : str(n.getClassName()).matches(".*(ViewPager|HorizontalScrollView)");
        if (tall || !flat) return 0;
        step = next ? AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD : AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD;
        return l.contains(step) ? step.getId() : 0;
    }

    /** 됐으면 "", 폰이 거절했으면 fail, 보냈는데 답이 없으면 late (못 눌렀다고 하면 두 번 누르시게 된다). */
    private String pointGesture(Path p, long ms, String fail, String late) {
        CoachPointer c = pointer;
        if (c == null) return fail;
        final String[] end = {late};
        CountDownLatch done = new CountDownLatch(1);
        c.own(ms + 3500);
        boolean sent = dispatchGesture(new GestureDescription.Builder().addStroke(new GestureDescription.StrokeDescription(p, 0, ms)).build(), new GestureResultCallback() {
            @Override
            public void onCompleted(GestureDescription d) {
                end[0] = "";
                done.countDown();
            }

            @Override
            public void onCancelled(GestureDescription d) {
                end[0] = fail;
                done.countDown();
            }
        }, main);
        try {
            if (sent) done.await(3, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        c.own(0);
        return sent ? end[0] : fail;
    }

    /** 손동작이 위험한 단추를 가리킴 → 지금 쓰는 확인 카드. 카드가 떠 있는 동안 손동작 누르기는 모두 막혀 손가락으로만 승인된다. */
    private boolean pointConfirm(String what) {
        if (face == null) return false; // 카드를 띄울 자리가 없음
        ArrayBlockingQueue<Boolean> q = new ArrayBlockingQueue<>(1);
        handAsking = true;
        confirmQ = q;
        ui(() -> {
            confirmLook = new String[]{"🖐 손동작 확인", "누르기 승인"};
            showConfirm("손동작으로 " + what + "을(를) 누르려고 하세요.\n맞으면 손가락으로 [누르기 승인]을 눌러 주세요.", false);
            confirmLook = null;
        });
        Boolean r = null;
        try {
            r = q.poll(CONFIRM_WAIT_S, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        CountDownLatch gone = new CountDownLatch(1);
        ui(() -> {
            if (confirmQ == q) confirmQ = null; // 묻는 중에는 말풍선이 안 닫힌다. 그사이 온 손동작은 CoachPointer 의 busy 가 막는다
            hideBalloon();
            refreshRing();
            gone.countDown();
        });
        try {
            gone.await(1, TimeUnit.SECONDS);
            Thread.sleep(250); // 카드가 화면에서 사라질 때까지
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        handAsking = false;
        return Boolean.TRUE.equals(r);
    }

    /** 상태 답이 올 때마다 (CoachApi). */
    static void jarvisSeen(Context c, JSONObject status) {
        String now = CoachJarvis.path(status), flo = CoachJarvis.path(status, CoachJarvis.FLOAT);
        int most = CoachPolicy.nodesMax(status);
        if (most != prefs(c).getInt("nodes_max", CoachPolicy.MAX_NODES)) {
            prefs(c).edit().putInt("nodes_max", most).apply();
            CoachLog.add(c, "자비스", "한 화면에 " + most + "칸까지 받음");
        }
        CoachService s = instance;
        if (s != null) s.jarvisLookAt = System.currentTimeMillis();
        if (s != null) s.ui(() -> {
            if (s.floating != null) s.floating.welcome();
        });
        if (!flo.equals(prefs(c).getString(CoachJarvis.FLOAT, ""))) prefs(c).edit().putString(CoachJarvis.FLOAT, flo).apply();
        if (now.equals(jarvisPath(c))) return;
        prefs(c).edit().putString(CoachJarvis.KEY, now).apply();
        CoachLog.add(c, "자비스", now.isEmpty() ? "묻기 꺼짐 (서버에 답 화면 없음)" : "묻기 켜짐");
        if (s != null) s.ui(() -> {
            if (s.rowJarvis != null && s.rowMain != null) s.rowJarvis.setVisibility(s.rowMain.getVisibility() == View.VISIBLE && !now.isEmpty() ? View.VISIBLE : View.GONE);
        });
    }

    /** 답 화면이 있는지 서버에 묻는다 (10분에 한 번, 얼굴이 뜨거나 말풍선이 열릴 때). */
    private void lookJarvis() {
        long now = System.currentTimeMillis();
        if (now - jarvisLookAt < 600_000 || !CoachApi.enabled(this)) return;
        jarvisLookAt = now;
        try {
            net.execute(() -> {
                boolean here = CoachApi.get(getApplicationContext(), "/api/mobile_coach/status").ok();
                if (!here) jarvisLookAt = System.currentTimeMillis() - 570_000; // 못 닿았으면 30초 뒤부터 다시
            });
        } catch (RuntimeException ignored) {
            // 끝나는 중
        }
    }

    private volatile long handLookAt;

    /** 손동작 화면이 자비스에 있는지 (10분에 한 번, 못 닿았으면 30초 뒤부터 다시). 카메라 권한을 넣어 만든 앱에서만. */
    private void lookHand() {
        long now = System.currentTimeMillis();
        if (!handBuilt(this) || now - handLookAt < 600_000) return;
        handLookAt = now;
        try {
            net.execute(() -> {
                int code = CoachApi.get(getApplicationContext(), CoachPoint.PATH).code;
                if (code == 200 || code == 404) handSeen(getApplicationContext(), code == 200);
                else handLookAt = System.currentTimeMillis() - 570_000;
                if (code == 200) ui(() -> {
                    if (rowHand != null && rowMain != null && rowMain.getVisibility() == View.VISIBLE) rowHand.setVisibility(View.VISIBLE);
                });
            });
        } catch (RuntimeException ignored) {
            // 끝나는 중
        }
    }

    /** 두 번 누르기. 하던 일·승인·보여 주기 중이거나 서버에 답 화면이 없으면 false = 지금까지처럼 한 번 누르기 두 번. */
    private boolean faceTwice(String ringWas, String ideasWas) {
        if (confirmQ != null || teaching || planRunning || jarvisPath(this).isEmpty()) return false;
        if (ideasWas != null) prefs(this).edit().putString("idea_stats", ideasWas).apply(); // 첫 누르기가 닫은 제안을 '싫어서 닫음'으로 세지 않는다
        hideBalloon();
        if ("tip".equals(ringWas) && (lastTip != null || lastIdea != null)) setRing("tip"); // 아직 안 읽으신 팁은 남긴다
        openJarvis("두 번 누름");
        return true;
    }

    /** 앞에 있는 앱이 금융·결제·인증 앱인지 (말·채팅도 막는 앱). */
    boolean money() {
        String p = currentPkg();
        return CoachPolicy.sensitive(p, label(p)) || p.isEmpty() && !fgPkg.isEmpty() && CoachPolicy.sensitive(fgPkg, label(fgPkg));
    }

    /** 화면은 읽지 않는다. 말한 글만 자비스에게 간다. */
    private void openJarvis(String how) {
        if (confirmQ != null || teaching || planRunning) return;
        if (money()) {
            log("자비스", "금융 앱 위라 열지 않음");
            showMessage("🔒 보호 중", "금융·결제·인증 앱 위에서는 자비스에게 묻기도 쉬어요. 다른 화면에서 다시 불러 주세요.", false);
            return;
        }
        endTalk(); // 앞 일의 '이어서 듣기' 막대가 겹쳐 뜨지 않게
        if (tts != null && tts.isSpeaking()) tts.stop(); // 읽어 주는 소리를 말씀으로 듣지 않게
        hideBalloon();
        log("자비스", "묻기 — " + how);
        if (!floatPath(this).isEmpty() || floating != null && floating.up()) {
            if (floating == null) floating = new CoachFloat(this);
            if (floating.show()) return;
        }
        try {
            startActivity(new Intent(this, CoachJarvisActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION));
        } catch (RuntimeException e) {
            Toast.makeText(this, "자비스에게 묻기 창을 열 수 없어요", Toast.LENGTH_SHORT).show();
        }
    }

    private void onFaceTap() {
        if (confirmQ != null) return; // 확인 카드는 [허용]/[취소]로만 닫는다
        if (teaching) {
            if (balloon != null && balloon.getParent() != null) hideBalloon();
            else showTeach(false);
            return;
        }
        if (quiet && planRunning) { // 1.68 숨어 있을 때는 한 번 누르면 바로 멈춘다
            quiet = false;
            noWhisper();
            stopBy("얼굴을 누르심");
            showRunning("■ 멈추는 중…");
            refreshRing();
            return;
        }
        if (roll != null && roll.faceTap()) return;
        if (balloon != null && balloon.getParent() != null) {
            if (planRunning) return;
            reacted(CoachIdea.CLOSED);
            hideBalloon();
            return;
        }
        if (!notes.isEmpty() && !noteUp()) { // 1.35 접힌 중요 카톡 (얼굴에 💬)
            showNotes();
            if (noteUp()) return;
        }
        if (!planRunning && (pcAsk != null || pcPending())) { // 1.25 닫아 둔 PC 물음·확인 카드 다시 보기
            if (pcAsk != null) askCard(pcAsk);
            else pcCard = new String[]{"confirm", "🖥 이대로 할까요?", pcLabel};
            showPcCard();
            return;
        }
        if (planRunning) {
            showRunning(bText != null && bText.getText().length() > 0 ? bText.getText().toString() : "▶ 하는 중…");
            return;
        }
        if (snoozed()) {
            showMessage("😴 쉬는 중", "30분 쉬기 중이에요. ✨ 지금 봐줘를 누르면 바로 다시 봐 드려요.", false);
            return;
        }
        if ("private".equals(ringState)) {
            showMessage("🔒 보호 중", "금융·결제·인증·비밀번호 앱과 허용하지 않은 대화 앱은 읽지도, 서버로 보내지도 않아요.", false);
            return;
        }
        if (lastIdea != null && "tip".equals(ringState)) {
            showIdea(lastIdea, false);
            return;
        }
        if (lastTip != null && "tip".equals(ringState)) {
            showTip(lastTip, false);
            setRing("watch");
            return;
        }
        showMessage("👁 자비스 코치", "화면이 바뀌면 조용히 보고, 도움이 될 때만 말풍선으로 알려 드려요.", false);
    }

    // ---------- 말풍선 ----------

    private TextView pill(String text, int fg, int bg, View.OnClickListener l) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(12.5f);
        t.setTextColor(fg);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(10), dp(7), dp(10), dp(7));
        GradientDrawable d = new GradientDrawable();
        d.setColor(bg);
        d.setCornerRadius(dp(14));
        t.setBackground(d);
        t.setOnClickListener(l);
        t.setOnTouchListener((v, e) -> ownHand(e)); // 1.41 코치 자신의 손짓이면 눌리지 않는다
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMargins(dp(3), dp(3), dp(3), dp(3));
        t.setLayoutParams(lp);
        return t;
    }

    private LinearLayout row() {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        return r;
    }

    private void buildBalloon() {
        if (balloon != null) return;
        int ink = Color.rgb(15, 23, 42), gray = Color.rgb(100, 116, 139), soft = Color.rgb(241, 245, 249);
        balloon = new LinearLayout(this);
        balloon.setOrientation(LinearLayout.VERTICAL);
        balloon.setPadding(dp(14), dp(12), dp(14), dp(10));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.WHITE);
        bg.setCornerRadius(dp(18));
        bg.setStroke(dp(1), Color.rgb(226, 232, 240));
        balloon.setBackground(bg);
        balloon.setElevation(dp(8));
        bTitle = new TextView(this);
        bTitle.setTextSize(14);
        bTitle.setTypeface(Typeface.DEFAULT_BOLD);
        bTitle.setTextColor(ink);
        balloon.addView(bTitle);
        bText = new TextView(this);
        bText.setTextSize(14);
        bText.setTextColor(ink);
        bText.setMaxLines(8);
        bText.setMovementMethod(new ScrollingMovementMethod());
        bText.setPadding(0, dp(4), 0, dp(2));
        bText.setOnTouchListener((v, e) -> {
            if (ownHand(e)) return true;
            hushAloud();
            main.removeCallbacks(autoHide); // 1.51 밀어서 읽으시는 중에 사라지지 않게
            return false;
        });
        balloon.addView(bText);
        bAction = new TextView(this);
        bAction.setTextSize(12);
        bAction.setTextColor(gray);
        balloon.addView(bAction);
        rowMain = row();
        rowMain.addView(pill("🔊 듣기", ink, soft, v -> speak()));
        rowMain.addView(pill("✨ 지금 봐줘", ink, soft, v -> lookNow()));
        rowMain.addView(pill("🎙 시키기", ink, soft, v -> openAsk()));
        balloon.addView(rowMain);
        rowJarvis = row(); // 1.56 자비스에게 묻기: 🎙 시키기(흰 단추)와 헷갈리지 않게 보라색 한 줄
        rowJarvis.addView(pill("🗣 자비스에게 묻기", Color.WHITE, Color.rgb(124, 58, 237), v -> openJarvis("단추")));
        balloon.addView(rowJarvis);
        if (handBuilt(this)) { // 손동작 포인터 (--hand 로 만든 앱에만)
            rowHand = row();
            pillHand = pill("🖐 손동작 켜기", ink, soft, v -> pointer(pointer == null || !pointer.up));
            rowHand.addView(pillHand);
            balloon.addView(rowHand);
        }
        rowDo = row(); // 1.15 팁이 할 일을 말하면 [▶ 이대로 해 줘] — 방법만 알려 주고 멈추지 않게
        rowDo.addView(pill("▶ 이대로 해 줘", Color.WHITE, Color.rgb(37, 99, 235), v -> doTip()));
        balloon.addView(rowDo);
        rowMain2 = row();
        rowMain2.addView(pill("📘 학습시키기", ink, soft, v -> openTeachAsk()));
        rowMain2.addView(pill("😴 30분", ink, soft, v -> snooze()));
        rowMain2.addView(pill("✕ 닫기", ink, soft, v -> {
            closedTip();
            reacted(CoachIdea.CLOSED);
            lastIdea = null;
            hideBalloon();
            refreshRing();
        }));
        balloon.addView(rowMain2);
        rowConfirm = row();
        bAllow = pill("실행 허용", Color.WHITE, Color.rgb(220, 38, 38), v -> {
            long now = System.currentTimeMillis();
            if (CoachHand.sudden(now, confirmAt)) { // 1.41 ■ 멈추기를 누르려는 순간 그 자리에 승인이 뜬 것
                log("동작", "카드가 뜨고 " + (now - confirmAt) + "ms 만에 눌린 승인은 세지 않음");
                return;
            }
            allowedAt = now;
            answerConfirm(true);
        });
        rowConfirm.addView(bAllow);
        rowConfirm.addView(pill("취소", ink, soft, v -> answerConfirm(false)));
        balloon.addView(rowConfirm);
        rowRun = row();
        rowRun.addView(pill("■ 멈추기", ink, soft, v -> {
            if (doubled()) return;
            stopBy("찰스님이 ■ 멈추기를 누름");
            answerConfirm(false);
            showRunning("멈추는 중…");
        }));
        rowRun.addView(pill("🎙 고쳐 말하기", ink, soft, v -> { // 1.31 하던 일을 멈추고, 이어서 한 말을 더해 다시
            if (doubled()) return;
            cutIn("찰스님이 🎙 고쳐 말하기를 누름");
            showRunning("🎙 고칠 말을 듣는 중… (예: '아니 문정역점으로' · '1.26은 남겨 둬' · '계속')");
            main.postDelayed(this::openAsk, 350);
        }));
        balloon.addView(rowRun);
        // 1.14 보여 주기 중 / 막혔을 때
        rowTeach = row();
        rowTeach.addView(pill("✅ 다 했어요", Color.WHITE, Color.rgb(22, 163, 74), v -> finishTeach()));
        rowTeach.addView(pill("✕ 그만", ink, soft, v -> cancelTeach()));
        balloon.addView(rowTeach);
        rowOffer = row();
        bOffer = pill("👀 보여 줄게요", Color.WHITE, Color.rgb(37, 99, 235), v -> {
            String g = stuckHeard.isEmpty() ? stuckGoal : stuckHeard;
            startTeach(g);
        });
        rowOffer.addView(bOffer);
        rowOffer.addView(pill("🎙 말로 알려 줄게요", ink, soft, v -> openAsk()));
        rowOffer.addView(pill("✕", ink, soft, v -> hideBalloon()));
        balloon.addView(rowOffer);
        rowKakaoAllow = row(); // 1.23
        rowKakaoAllow.addView(pill("💬 대화 앱 허용 (읽기 + 중요 카톡 알림)", Color.WHITE, Color.rgb(37, 99, 235), v -> {
            setChatRead(this, true);
            setKakaoAlert(this, true);
            log("카톡", "대화 앱 화면 보기·중요 알림 켬 (잠금 카드)");
            showMessage("✅ 대화 앱 허용", "이제 카톡·텔레그램·문자에서도 ✨ 지금 봐줘·🎙 시키기가 돼요 (누를 때만 자비스 PC로 보내요). 중요해 보이는 카톡이 오면 미리보기를 띄워요 — "
                    + "판단은 폰 안에서만, 서버로 안 보내요. 끄기는 코치 설정에서.", false);
        }));
        balloon.addView(rowKakaoAllow);
        rowKakaoSum = row(); // 1.24 찰스님 캡처 'PC 자비스가 아직 카톡 화면을 막고 있어요' — 기다리지 않게
        rowKakaoSum.addView(pill("📝 이 방 요약", Color.WHITE, Color.rgb(37, 99, 235), v -> kakaoSumNow(false)));
        rowKakaoSum.addView(pill("💬 요약 + 답장 초안", ink, soft, v -> kakaoSumNow(true)));
        balloon.addView(rowKakaoSum);
        rowPc = new LinearLayout(this); // 1.25 PC 자비스 카드의 단추 (모양마다 새로 채움)
        rowPc.setOrientation(LinearLayout.VERTICAL);
        balloon.addView(rowPc);
        rowLog = row(); // 1.17 막혔을 때 [🧾 어디서 막혔는지 기록 보기]
        rowLog.addView(pill("🧾 어디서 왜 막혔는지 기록 보기", ink, soft, v -> openLog()));
        balloon.addView(rowLog);
        rowStuckPc = row(); // 1.25 폰에서 막힌 일은 PC 자비스에게 (누를 때만)
        rowStuckPc.addView(pill("🖥 PC 자비스에게 맡기기", ink, soft, v -> {
            String h = stuckHeard;
            if (planRunning || h == null || h.isEmpty()) return;
            hideBalloon();
            plan.post(() -> {
                CoachLog.start(this, h);
                log("길", "막힌 일을 PC 자비스에게 맡기기");
                String k = CoachPc.pcTask(h);
                startPc(k == null ? CoachPc.ASK : k, h);
            });
        }));
        balloon.addView(rowStuckPc);
        balloon.setOnTouchListener((v, e) -> {
            if (ownHand(e)) return true;
            hushAloud();
            main.removeCallbacks(autoHide);
            return false;
        });
        int w = Math.min(getResources().getDisplayMetrics().widthPixels - dp(24), dp(330));
        balloonLp = overlayLp(w, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private final Runnable autoHide = () -> {
        if (reading()) { // 1.69 읽어 드리는 중이면 다 읽고
            hideLater();
            return;
        }
        reacted(CoachIdea.PASSED);
        hideBalloon();
    };

    private void place() {
        if (face == null) return;
        DisplayMetrics m = getResources().getDisplayMetrics();
        int size = dp(56), w = balloonLp.width;
        boolean right = faceLp.x + size / 2 > m.widthPixels / 2;
        balloonLp.x = clamp(right ? faceLp.x + size - w : faceLp.x, dp(8), m.widthPixels - w - dp(8));
        if (faceLp.y > m.heightPixels / 2) { // 얼굴이 아래쪽이면 위에
            balloonLp.gravity = Gravity.BOTTOM | Gravity.START;
            balloonLp.y = m.heightPixels - faceLp.y + dp(8);
        } else {
            balloonLp.gravity = Gravity.TOP | Gravity.START;
            balloonLp.y = faceLp.y + size + dp(8);
        }
    }

    private void showBalloon(String mode) {
        if (face == null) return;
        buildBalloon();
        tipUp = false;
        ideaUp = null;
        balloonAt = System.currentTimeMillis();
        rowMain.setVisibility("main".equals(mode) ? View.VISIBLE : View.GONE);
        rowMain2.setVisibility("main".equals(mode) ? View.VISIBLE : View.GONE);
        rowJarvis.setVisibility("main".equals(mode) && !jarvisPath(this).isEmpty() ? View.VISIBLE : View.GONE);
        if (rowHand != null) {
            rowHand.setVisibility("main".equals(mode) && handOn(this) ? View.VISIBLE : View.GONE);
            pillHand.setText(pointer != null && pointer.up ? "🖐 손동작 끄기" : "🖐 손동작 켜기");
        }
        lookJarvis();
        lookHand();
        rowConfirm.setVisibility("confirm".equals(mode) ? View.VISIBLE : View.GONE);
        rowRun.setVisibility("run".equals(mode) ? View.VISIBLE : View.GONE);
        rowTeach.setVisibility("teach".equals(mode) ? View.VISIBLE : View.GONE);
        rowOffer.setVisibility("offer".equals(mode) ? View.VISIBLE : View.GONE);
        rowLog.setVisibility("offer".equals(mode) ? View.VISIBLE : View.GONE);
        rowPc.setVisibility("pc".equals(mode) ? View.VISIBLE : View.GONE);
        rowStuckPc.setVisibility("offer".equals(mode) && stuckHeard != null && !stuckHeard.isEmpty() ? View.VISIBLE : View.GONE);
        rowKakaoAllow.setVisibility(View.GONE);
        rowKakaoSum.setVisibility(View.GONE);
        rowDo.setVisibility(View.GONE);
        bText.setMaxLines(8);
        place();
        main.removeCallbacks(autoHide);
        try {
            if (balloon.getParent() == null) wm.addView(balloon, balloonLp);
            else wm.updateViewLayout(balloon, balloonLp);
        } catch (RuntimeException ignored) {
            // 창을 띄울 수 없음
        }
    }

    void hideBalloon() {
        hushAloud();
        main.removeCallbacks(autoHide);
        if (balloon != null && balloon.getParent() != null && confirmQ == null) {
            try {
                wm.removeView(balloon);
            } catch (RuntimeException ignored) {
                // 이미 사라짐
            }
        }
    }

    // ---------- 1.25 PC 자비스에게 맡기기 (식당 예약·취소, 조사·추천) — 판단은 CoachPc ----------

    private LinearLayout rowStuckPc;
    private volatile String[] confirmLook;

    // ---- 폰에서 식당 예약·취소 (찰스님 "내 핸드폰에서 네이버나 캐치테이블 앱을 열어서 해 줘야지") — 판단은 CoachBook

    private volatile CoachBook.Req bookReq; // 물어보는 중이거나 방금 못 한 예약 (이어서 말하면 고쳐서 다시)
    private volatile long bookAt;
    private volatile CoachBook.Req bookCtx; // 1.44 바로 앞 예약 이야기 (지역·날짜·시간·인원을 이어 쓴다)
    private volatile long bookCtxAt;
    private String bookHead, bookTail, listExtra; // 1.44 다음 카드 앞에 붙일 말 · 취소할 예약이 없어 미뤄 둔 새 예약 · 목록 주소에 붙일 것
    private long bookTailAt;

    private static boolean wantsPc(String t) {
        return t.matches("(?i).*(피씨|\\bpc|피시|컴퓨터)\\s?(자비스)?\\s?(로|에서|한테|에게|에).*");
    }

    /** 1.47 고르신 예약 상품으로 이어서 (그 상품을 본 네이버부터). */
    private void takeGood(String text, CoachBook.Req r, int k) {
        r.good = r.goods.get(k);
        r.goodAt = r.place;
        r.app = "naver";
        r.facts.clear();
        log("길", "예약 상품을 고르심 — " + (k + 1) + "번" + (r.goodsPay ? " (선결제, 결제는 직접)" : ""));
        runBook(text, r);
    }

    /** 지금 보고 계신 앱이 예약과 상관없는 앱인지 (홈·지도·캐치테이블·네이버가 아님). */
    private boolean elsewhere() {
        String p = currentPkg();
        return !p.isEmpty() && !p.equals(getPackageName()) && !p.equals(homePkg()) && !p.contains("launcher") && !p.contains("catchtable") && !p.startsWith("com.nhn.android") && !p.startsWith("net.daum.android.map") && !p.contains("systemui");
    }

    private volatile long taughtAt; // 1.53 보여 주기를 마친 때

    /** 1.53 배운 일을 그대로 부르는 말('팔로우 자동'·'방금 보여 준 대로 해 줘')이면 배운 대로. 예약·취소·파일 정리는 하던 길로. */
    private boolean taughtJob(String text) {
        List<CoachPolicy.Recipe> l = recipes(this);
        CoachPolicy.Recipe r = null;
        boolean last = CoachPolicy.asTaught(text);
        for (CoachPolicy.Recipe x : l) if (last ? r == null || x.at >= r.at : CoachPolicy.sameWork(text, x.goal) && (r == null || x.at >= r.at)) r = x;
        if (r == null) {
            if (!last) return false;
            String m = "아직 배운 것이 없어요. '가르쳐 줄게 ○○'라고 하신 뒤 해 보여 주시면, 다음부터 '○○'라고만 하셔도 따라 할게요.";
            ui(() -> showMessage("📘 배운 것", m, false));
            return true;
        }
        String g = last ? r.goal : text;
        if (CoachPc.pcTask(g) != null || CoachPc.bareCancel(g) || CoachPc.yes(g) || CoachPc.no(g) || CoachPolicy.fileCleanup(g) != null || CoachPolicy.photoCleanup(g) != null || CoachPolicy.fileApp(r.pkg)) {
            if (!last || CoachPolicy.asTaught(g)) return false;
            log("길", "방금 배운 '" + g + "'(으)로 이어서");
            runGoal(g, false);
            return true;
        }
        begin(g);
        log("길", "배운 방법 '" + r.goal + "' 따라 하기 (" + r.steps.size() + "단계)");
        runRecipe(r, g);
        return true;
    }

    /** 예약 이야기를 이어서 하는 말이면(날짜·시간·인원·가게 고치기) true. */
    private boolean bookFollowUp(String text) {
        CoachBook.Req r = bookReq;
        if (r == null || System.currentTimeMillis() - bookAt > CoachTalk.OPEN_MS || bookAt < stuckAt) return false;
        if (laterThan(bookAt) && !text.contains("예약") && !CoachBook.mentions(r, text)) return false; // 1.31 그 뒤에 다른 일을 시켰으면 '다시 해 줘'는 그 일 이야기
        if (!r.cancel && r.asked.size() > 1 && CoachPc.yes(text) && pcCard != null) { // 여러 곳을 물었는데 '응' → 어느 곳인지 다시 묻는다
            ui(this::showPcCard);
            afterTask(text, pcCard[2]);
            return true;
        }
        if (r.cancel) { // 취소: '어느 예약을 취소할까요?'의 답, '다시·이어서 해 줘' (로그인한 뒤, 직접 눌러 여신 뒤 등)
            int k = CoachCancel.pick(text, r.choices, java.time.LocalDate.now());
            if (k >= 0) {
                beginMore(text);
                takeUndo(text, r, r.choices.get(k));
                return true;
            }
            if (CoachPc.no(text) && !CoachPc.bareCancel(text)) {
                bookReq = null;
                task = null;
                log("길", "예약 취소 그만");
                ui(() -> showMessage("🍽 예약 취소", "알겠어요 — 예약은 그대로예요.", true));
                return true;
            }
            if (!CoachPc.bareCancel(text) && !text.trim().matches("(이제\\s?)?(다시|이어서|계속).{0,12}")) return false;
            log("길", "예약 취소 다시");
            beginMore(text);
            runBook(text, r);
            return true;
        }
        String fresh = CoachPc.pcTask(text);
        if (r.like != null && !CoachBook.missing(r).isEmpty() && (CoachMemo.likeLast(text) || CoachPc.yes(text))) { // 1.35 '지난번처럼' (날짜는 말해 주셔야 한다)
            CoachBook.parse(CoachMemo.plain(text), r, java.time.LocalDate.now());
            if (r.place.isEmpty()) r.place = r.like.name;
            CoachBook.fillLast(r);
            log("길", "지난번처럼 — " + CoachBook.when(r));
            beginMore(text);
            runBook(text, r);
            return true;
        }
        if (!r.goods.isEmpty() && (fresh == null || CoachPc.RESERVE.equals(fresh) && !CoachBook.missing(CoachBook.parse(text, null, java.time.LocalDate.now())).isEmpty())) { // 1.47 "어느 예약으로 할까요?"의 답
            int k = CoachBook.pickGood(text, r);
            if (k == -2 && pcCard != null) {
                ui(this::showPcCard);
                afterTask(text, pcCard[2]);
                return true;
            }
            if (k >= 0) {
                beginMore(text);
                takeGood(text, r, k);
                return true;
            }
        }
        if (!r.offer.isEmpty()) { // 1.35 '몇 시로 할까요?'에 '응' = 가장 가까운 시간
            String t = r.offer;
            r.offer = "";
            if (CoachBook.takes(text)) {
                r.time = t;
                log("길", "가장 가까운 시간으로 이어서 " + t);
                beginMore(text);
                runBook(text, r);
                return true;
            }
        }
        if (!r.formAsk.isEmpty() && (fresh == null || CoachPc.RESERVE.equals(fresh) && !CoachBook.missing(CoachBook.parse(text, null, java.time.LocalDate.now())).isEmpty())) { // 1.35 신청서 물음의 답
            String a = CoachBook.formAnswer(r, text);
            if (a != null) {
                if (!a.isEmpty()) r.answers.put(r.formAsk, a);
                log("길", "신청서 물음에 답하심 (" + a.length() + "자) → 이어서");
                beginMore(text);
                runBook(text, r);
                return true;
            }
        }
        if (!r.asked.isEmpty() && (fresh == null || CoachPc.RESERVE.equals(fresh))) { // 1.27 "어느 지점으로 예약할까요?"의 답
            CoachBook.Req t = CoachBook.parse(text, null, java.time.LocalDate.now());
            int k = fresh != null && CoachBook.missing(t).isEmpty() ? -1 : CoachBook.pickBranch(text, r.asked); // 다 갖춘 새 예약은 처음부터
            if (k >= 0) {
                if (!t.time.isEmpty()) r.time = t.time; // '문정점으로 8시에'
                if (!t.date.isEmpty()) r.date = t.date;
                if (t.people > 0) r.people = t.people;
                beginMore(text);
                takeBranch(text, r, r.asked.get(k));
                return true;
            }
            if (text.matches(".*다른\\s?(지점|데|곳).*")) { // 본 지점은 빼고 다시
                for (CoachBook.Branch b : r.asked) if (!r.skip.contains(b.key())) r.skip.add(b.key());
                r.asked.clear();
                log("길", "다른 지점 찾기 — 빼고 " + r.skip);
                beginMore(text);
                runBook(text, r);
                return true;
            }
        }
        boolean other = text.matches(".*(다른\\s?(데|곳|가게|식당)|다음\\s?후보|거기\\s?말고|여기\\s?말고|비슷한\\s?(데|곳|가게|식당)).*");
        if (fresh != null && !CoachPc.RESERVE.equals(fresh) && !(other && CoachPc.ASK.equals(fresh))) return false; // 취소·목록·다른 물음은 새 부탁
        if (!r.tel.isEmpty() && text.matches(".*전화.{0,6}(해|걸|연결|할게|하자|눌러).*")) { // 1.31 전화로만 받는 가게: 전화 창까지 (거는 것은 찰스님이)
            log("길", "가게 전화 창 열기");
            boolean ok = dial(r.tel);
            String m = (ok ? "✅ 전화 창을 열었어요 — 초록 단추를 누르시면 걸려요.\n" : "📞 ") + r.tel + "\n말씀하실 것: " + (r.spot() + " " + CoachBook.when(r)).trim() + " 예약";
            ui(() -> showMessage("📞 전화 예약", m, false));
            afterTask(text, m);
            return true;
        }
        if (CoachPc.no(text)) {
            bookReq = null;
            task = null;
            log("길", "예약 그만");
            ui(() -> showMessage("🍽 식당 예약", "알겠어요 — 예약하지 않았어요.", true));
            return true;
        }
        if (fresh == null && !other && elsewhere() && CoachTalk.order(text) && !CoachTalk.core(text).isEmpty() && !CoachPc.bookish(text) && !CoachBook.mentions(r, text) && !CoachBook.touches(text, java.time.LocalDate.now()) && !text.matches(".*(으로|로)\\s?(해|하자|부탁|바꿔|찾아).*")) {
            log("길", "다른 앱을 보며 시키신 일 → 예약 이야기가 아님"); // 1.53 (기록 00:09:59 인스타그램에서 '팔로우 대신해줘')
            return false;
        }
        boolean whole = fresh != null && CoachBook.missing(CoachBook.parse(text, null, java.time.LocalDate.now())).isEmpty();
        if (whole || !CoachPc.follow(text, CoachPc.RESERVE) && !CoachTalk.core(text).isEmpty() && !(CoachBook.mentions(r, text) && !CoachBook.aside(text))) return false; // 다 갖춘 새 예약은 처음부터
        String place0 = r.place;
        beginMore(text);
        if (!other && !r.place.isEmpty() && CoachBook.wantsPick(text)) { // 1.44 '너가 추천하는 고깃집 찾아 달라고' = 그 가게 말고 골라 달라
            for (String x : new String[]{r.now, r.place}) if (!x.isEmpty() && !r.skip.contains(x)) r.skip.add(x);
            r.area = CoachBook.areaOf(r);
            r.place = r.now = r.food = "";
            r.picked = false;
            r.asked.clear();
            r.places.clear();
            r.reco = true;
        }
        if (!other && !r.reco) { // 1.31 (기록 23:42 '다시 찾아 있어 문정역점'을 가게 이름으로 검색함) 재촉은 다시 찾기로, 지점은 하던 가게의 지점으로
            String how = CoachBook.follow(text, r, java.time.LocalDate.now());
            if (CoachBook.AGAIN.equals(how) && r.blind) r.insist = 0; // 1.37 가게는 맞았고 화면이 안 읽혔을 뿐 → 기억한 가게로 바로 새로 연다
            else if (CoachBook.AGAIN.equals(how)) {
                r.wide = true;
                r.asked.clear();
                r.skip.clear(); // 아니라고 하셨던 곳도 다시 보여 드린다
                if (++r.insist >= 2) r.facts.clear(); // 거듭 말씀하시면 앞에서 확인한 것도 다시 본다
            } else r.insist = 0;
            log("길", "예약 이어서 — " + (CoachBook.AGAIN.equals(how) ? r.blind ? "글이 안 읽히던 창을 새로 열어 다시" : "같은 곳을 더 넓게 다시" : "바꾼 것 반영") + ": " + (r.spot() + " " + CoachBook.when(r)).trim());
            runBook(text, r);
            return true;
        }
        CoachBook.parse(text, r, java.time.LocalDate.now());
        if (other && (r.place.isEmpty() || r.place.equals(place0))) { // 본 곳은 빼고 다음 후보 (새 가게 이름을 말했으면 그 가게로)
            r.reco = true;
            for (String x : new String[]{r.now, r.place}) if (!x.isEmpty() && !r.skip.contains(x)) r.skip.add(x);
            r.places.removeAll(r.skip);
            if (r.skip.contains(r.place)) {
                r.area = CoachBook.areaOf(r); // 1.44 '백마김씨네 도곡본점' 말고 다른 데 → 도곡에서
                r.place = "";
            }
        }
        log("길", "예약 이어서 — " + CoachBook.when(r));
        runBook(text, r);
        return true;
    }

    /** 1.36 '취소해 줘'만 말하셨을 때 예약 이야기인지: 방금 한 예약이 있거나, 예약 화면을 보고 계시거나, 바로 앞 일이 예약이었을 때. */
    private boolean undoMeant(CoachTalk.Task prev) {
        List<CoachPc.Booking> live = CoachPc.live(CoachPc.fromJson(prefs(this).getString("book_log", "")), java.time.LocalDate.now());
        if (!live.isEmpty() && (System.currentTimeMillis() - live.get(0).at < CoachPc.JUST_MS || prev != null && CoachPc.RESERVE.equals(CoachPc.pcTask(prev.said)))) return true;
        String pkg = currentPkg();
        for (String[] a : undoApps(new CoachBook.Req())) {
            if (!a[0].equals(pkg)) continue;
            List<CoachStep.Cell> c = cells(appRoot(), new ArrayList<>());
            return CoachCancel.window(c) != null || CoachCancel.listPage(c) || CoachCancel.undoButton(c, screenSize()[1]) >= 0;
        }
        return false;
    }

    /** 1.36 찰스님이 고른 예약을 취소하러 (단추·말). */
    private void takeUndo(String heard, CoachBook.Req r, CoachCancel.Item b) {
        log("길", "취소할 예약 고름 — " + b.label());
        r.place = r.now = b.name;
        r.date = b.date == null ? "" : b.date.toString();
        r.time = b.time;
        r.people = b.people;
        r.cancelWhat = b.label();
        if (!b.app.isEmpty()) {
            r.app = b.app;
            r.surely = true;
        }
        r.choices.clear();
        runBook(heard, r);
    }

    /** 1.27 찰스님이 고른 지점으로 이어서 (단추·말). */
    private void takeBranch(String heard, CoachBook.Req r, CoachBook.Branch b) {
        log("길", "지점 고름 '" + b.label() + "'");
        CoachBook.take(r, b);
        runBook(heard, r);
    }

    /** 화면 글을 위에서 아래 순서로 (가게 이름과 그 아래 주소가 이어지게 깊이 우선). 글 쓰는 칸은 뺀다. */
    private List<String> screenLines() {
        List<String> out = new ArrayList<>();
        AccessibilityNodeInfo root = appRoot();
        if (root == null) return out;
        ArrayDeque<AccessibilityNodeInfo> st = new ArrayDeque<>();
        st.push(root);
        int seen = 0;
        while (!st.isEmpty() && seen++ < 1500) {
            AccessibilityNodeInfo n = st.pop();
            if (n == null || !n.isVisibleToUser()) continue;
            if (!n.isEditable() && !n.isPassword()) {
                String t = str(n.getText()).trim(), d = str(n.getContentDescription()).trim();
                if (!t.isEmpty()) out.add(CoachPolicy.cut(t.replace('\n', ' '), 200));
                if (!d.isEmpty() && !d.equals(t)) out.add(CoachPolicy.cut(d.replace('\n', ' '), 200));
            }
            ArrayDeque<AccessibilityNodeInfo> k = new ArrayDeque<>();
            kids(k, n);
            while (!k.isEmpty()) st.push(k.pollLast()); // 첫 아이가 먼저 나오게
        }
        return out;
    }

    /**
     * 1.27 지점 고르기 (찰스님 "파주교하점으로 예약해 달라고 안 했잖아 … 어느 지점으로 예약할까요? 하고 물어봐야지").
     * null = 같은 이름의 가게가 안 보임(그대로 진행), "" = 말한 지역과 맞는 한 곳으로 정함(화면을 다시 봄), 그 밖 = 끝 글(묻기·멈춤).
     */
    private String branchGate(CoachPolicy.Command cmd) {
        CoachBook.Req r = cmd.book;
        if (r.place.isEmpty() && r.picks.containsKey(r.now)) return null; // 1.44 앱 목록에서 고른 이름 그대로
        if (!r.searched) return null; // 앱 첫 화면의 '최근 본 가게'·광고만 보고 정하지 않는다
        List<CoachBook.Branch> l = CoachBook.branches(CoachBook.brand(r), CoachBook.noQuery(screenLines(), r.query));
        if (l.isEmpty() && CoachStep.alike(CoachBook.brand(r), cells(appRoot(), new ArrayList<>()), screenSize()[1]).isEmpty()) return null;
        List<CoachBook.Branch> near = new ArrayList<>(l); // 1.35 '문정동 송도갈비' = '문정송도갈비' 처럼 틀림없는 하나면 바로
        List<CoachStep.Cell> c0 = cells(appRoot(), new ArrayList<>());
        for (String x : CoachStep.alike(CoachBook.brand(r), c0, screenSize()[1])) CoachBook.add(near, CoachBook.Branch.alike(x, CoachStep.regionOf(x, c0)));
        if (settleOn(cmd, r, near)) return "";
        until(CoachStep.look(c0), 0, 600); // 목록이 아직 뜨는 중일 수 있다
        if (planStop) return "■ 멈췄어요.";
        for (CoachBook.Branch b : CoachBook.branches(CoachBook.brand(r), CoachBook.noQuery(screenLines(), r.query))) CoachBook.add(l, b);
        for (String x : CoachStep.alike(CoachBook.brand(r), cells(appRoot(), new ArrayList<>()), screenSize()[1])) CoachBook.add(l, CoachBook.Branch.alike(x)); // 1.29 '문정동 송도갈비' ↔ '문정송도갈비'
        if (l.isEmpty()) return null;
        l.removeIf(b -> r.skip.contains(b.key()));
        boolean[] auto = {false};
        List<CoachBook.Branch> c = CoachBook.choose(r, l, auto);
        int down = 0;
        for (; down < 3 && !auto[0] && l.size() < CoachBook.ASK_MAX; down++) { // 아래에 더 있을 수 있다
            int n0 = l.size();
            String was = lookNowText();
            scroll("down");
            until(was, 60, 900);
            if (planStop) return "■ 멈췄어요.";
            for (CoachBook.Branch b : CoachBook.branches(CoachBook.brand(r), CoachBook.noQuery(screenLines(), r.query))) if (!r.skip.contains(b.key())) CoachBook.add(l, b);
            c = CoachBook.choose(r, l, auto);
            if (l.size() == n0) {
                down++;
                break;
            }
        }
        for (CoachBook.Branch b : l) CoachBook.add(r.known, b);
        if (l.isEmpty()) return "❓ 예약불가: 다른 지점을 못 찾음";
        StringBuilder seen = new StringBuilder();
        for (CoachBook.Branch b : l) seen.append(seen.length() == 0 ? "" : ", ").append(b.label());
        log("길", "지점 " + l.size() + "곳 봄: " + CoachPolicy.cut(seen.toString(), 200) + (auto[0] ? " → '" + c.get(0).label() + "'로" : " → 물어봄"));
        if (!auto[0]) {
            String more = CoachBook.areaMiss(r, l) && !r.areaTried ? CoachBook.areaQuery(r) : "";
            if (!more.isEmpty() && bookApp != null) { // 1.34 말한 지역의 지점이 안 보이면 묻기 전에 그 이름으로 한 번 더 찾는다
                r.areaTried = true;
                log("길", "말한 지역의 지점이 안 보임 → '" + more + "'(으)로 한 번 더 검색");
                r.query = more;
                r.mem = new CoachStep.Mem();
                r.searched = openBookApp(bookApp, more) && bookSearched;
                return landed(bookApp, more, 2500) ? "" : "■ 멈췄어요.";
            }
            r.asked.clear();
            for (CoachBook.Branch b : c) if (r.asked.size() < CoachBook.ASK_MAX) r.asked.add(b);
            return CoachBook.BRANCH_END;
        }
        for (int k = 0; k < down; k++) { // 정한 곳이 다시 보이게
            String was = lookNowText();
            scroll("up");
            until(was, 60, 500);
            if (planStop) return "■ 멈췄어요.";
        }
        CoachBook.take(r, c.get(0));
        r.now = r.place;
        if (bookApp != null && !"catch".equals(bookApp[2]) && !r.place.equals(r.query)) r.more.add(0, r.place); // 1.34 눌러도 안 열릴 때 바로 검색할 이름
        cmd.goal = CoachPolicy.cut(CoachBook.goal(r), CoachPolicy.GOAL_MAX);
        progress("🍽 " + c.get(0).label() + "(으)로 볼게요…");
        return "";
    }

    private void startBook(String text) {
        List<CoachMemo.Spot> l = spots(this);
        boolean back = CoachMemo.recalls(text);
        CoachBook.Req r = CoachBook.parse(back ? CoachMemo.plain(text) : text, null, java.time.LocalDate.now());
        if (back && r.place.isEmpty() && !r.reco) { // 1.35 '지난번 거기 내일 1시에 4명'
            CoachMemo.Spot s = CoachMemo.last(l, text);
            if (s != null) {
                r.place = s.name;
                r.area = r.food = r.maybe = "";
                r.like = s;
                log("길", "'지난번 거기' = 「" + s.name + "」 (" + CoachMemo.appName(s.app) + ")");
            }
        }
        if (r.like == null) r.like = CoachMemo.find(l, r.place, r.area);
        if (r.like != null && CoachMemo.likeLast(text)) CoachBook.fillLast(r);
        String tail = bookTail;
        bookTail = null;
        boolean chained = tail != null && tail.equals(text);
        CoachBook.Req x = bookCtx;
        if (x != null && System.currentTimeMillis() - bookCtxAt < CoachTalk.OPEN_MS) { // 1.44 하던 이야기의 지역·시간을 이어서
            if (chained && r.place.isEmpty() && r.food.isEmpty() && r.area.isEmpty() && !r.reco) r.place = x.place; // '취소하고 다시 예약해 줘'
            r.from = CoachBook.carry(r, x, text, java.time.LocalDate.now(), chained);
            if (!r.from.isEmpty()) log("길", r.from);
            if (r.reco && !x.now.isEmpty() && text.matches(".*(다른|말고).*")) r.skip.add(x.now);
        }
        runBook(text, r);
    }

    /** 1.35 가게 화면의 사진 주소에서 캐치테이블 가게 번호 (다음에 검색 없이 바로 열려고). 못 읽으면 빈 글. */
    private String shopRef() {
        AccessibilityNodeInfo root = appRoot();
        if (root == null || guarded(root)) return "";
        ArrayDeque<AccessibilityNodeInfo> q = new ArrayDeque<>();
        q.push(root);
        try {
            for (int seen = 0; !q.isEmpty() && seen < 900; seen++) {
                AccessibilityNodeInfo n = q.pop();
                for (int i = n.getChildCount() - 1; i >= 0; i--) {
                    AccessibilityNodeInfo k = n.getChild(i);
                    if (k != null) q.push(k);
                }
                Bundle x = n.getExtras();
                CharSequence u = x == null ? null : x.getCharSequence("AccessibilityNodeInfo.targetUrl"); // 크롬 웹 화면이 사진·링크에 붙여 주는 주소
                String ref = u == null ? "" : CoachMemo.refIn(u.toString());
                if (!ref.isEmpty()) return ref; // 맨 위 대표 사진
            }
        } catch (RuntimeException ignored) {
            // 못 읽음 → 다음에도 이름으로 찾는다
        }
        return "";
    }

    /** 기억한 가게의 예약 창을 주소로 바로 연다. 그 가게(예약 창 또는 이름)가 보이면 true. */
    private boolean openShop(String[] app, CoachMemo.Spot sp, CoachBook.Req r) {
        String was = app[0].equals(currentPkg()) ? lookNowText() : null;
        stillAt = 0;
        bookApp = app;
        bookSearched = false;
        Intent i = new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(CoachMemo.shopUrl(sp.ref, r.date, r.time, r.people)));
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        i.setPackage(app[0]);
        anew(i);
        long t0 = System.currentTimeMillis();
        try {
            startActivity(i);
        } catch (RuntimeException e) {
            log("동작", "가게 주소를 안 받음");
            return false;
        }
        String last = "";
        long since = t0;
        while (!planStop && System.currentTimeMillis() - t0 < 7000) {
            if (!sleep(System.currentTimeMillis() - t0 < 200 ? 200 : POLL_MS)) return false;
            AccessibilityNodeInfo root = appRoot();
            if (root == null || !app[0].contentEquals(str(root.getPackageName()))) continue;
            List<CoachStep.Cell> c = cells(root, new ArrayList<>());
            String at = CoachStep.look(c);
            if (!at.equals(last)) {
                last = at;
                since = System.currentTimeMillis();
            }
            if (was != null && System.currentTimeMillis() - t0 < 3000 && at.equals(was)) continue; // 앞서 있던 화면
            if (CoachStep.choosing(c) || CoachStep.titled(c, sp.name)) {
                log("동작", "기억한 가게를 바로 엶 (" + (System.currentTimeMillis() - t0) / 100 / 10.0 + "초)");
                return true;
            }
            if (System.currentTimeMillis() - t0 > 2500 && System.currentTimeMillis() - since > 1300 && c.size() >= 6 && !CoachStep.loading(c)) return false; // 다른 화면이 떠서 멈춤 → 더 기다리지 않고 이름으로 찾는다
        }
        return false;
    }

    /** 그 가게 번호로는 안 열리거나 다른 가게가 열림 → 번호만 잊는다 (이름은 남긴다). */
    private void forgetRef(String ref) {
        List<CoachMemo.Spot> l = spots(this);
        for (CoachMemo.Spot s : l) if (s.ref.equals(ref)) s.ref = "";
        saveSpots(this, l);
    }

    /** 1.35 신청서까지 간 가게를 기억한다. done = 예약까지 끝냄. */
    private boolean remember(CoachBook.Req r, String place, String app, boolean done) {
        String name = r.now.isEmpty() ? r.place : r.now;
        if (r.cancel || name.isEmpty()) return false;
        List<CoachMemo.Spot> l = spots(this);
        long now = System.currentTimeMillis();
        CoachMemo.Spot s = CoachMemo.learn(l, name, app, r.ref, place, r.area, r.time, r.people, r.tel, r.answers, done, now);
        if (s == null) return false;
        for (String k : r.facts.keySet()) {
            int at = k.lastIndexOf('|');
            if (k.substring(0, at).equals(place.replace(" ", ""))) s.phoneOnly.put(k.substring(at + 1), now); // 그 앱에서는 전화로만
        }
        saveSpots(this, l);
        log("배운", "가게 기억 — 「" + name + "」 " + CoachMemo.appName(app) + (s.ref.isEmpty() ? " (번호 없음 → 다음에는 이 이름으로 찾음)" : " (번호 있음 → 다음에는 바로 엶)") + (done ? " · 예약 " + s.times + "번" : ""));
        return true;
    }

    /** 앱 {패키지, 이름, 종류(map·naver·catch)} — 깔려 있는 것만, 찰스님이 말한 앱 먼저. */
    private List<String[]> bookApps(CoachBook.Req r) {
        List<String[]> out = new ArrayList<>();
        String map = null, nav = null, cat = null;
        for (String[] a : apps()) {
            if (a[0].equals(CoachBook.NAVER_MAP)) map = a[1];
            else if (a[0].equals(CoachBook.NAVER)) nav = a[1];
            else if (a[1].replace(" ", "").contains("캐치테이블") && !a[1].contains("사장") && !a[1].contains("매니저")) {
                cat = a[1];
                out.add(new String[]{a[0], a[1], "catch"});
            }
        }
        String[] n = map != null ? new String[]{CoachBook.NAVER_MAP, map, "map"} : nav != null ? new String[]{CoachBook.NAVER, nav, "naver"} : null;
        if (n != null) out.add("catch".equals(r.app) ? out.size() : 0, n);
        if (map != null) out.add(out.indexOf(n) + 1, nav != null ? new String[]{CoachBook.NAVER, nav, "naver", "backup"} : new String[]{"", "네이버(인터넷)", "web", "backup"});
        if (n == null) out.add("catch".equals(r.app) ? out.size() : 0, new String[]{"", "네이버(인터넷)", "web"}); // 네이버 앱이 없으면 인터넷 앱으로 들어가서
        return out;
    }

    /** 앱 열기: 네이버 지도는 검색 결과로 바로(공식 주소 nmap://search), 네이버는 검색 화면으로, 나머지는 그냥 열기. */
    private boolean bookSearched; // 1.27 검색 결과 화면으로 바로 열렸는지

    /**
     * 1.31 (기록 23:42:52) 처음 열었던 것과 똑같은 주소로 다시 열면 안드로이드는 새 검색을 전하지 않고 떠 있던 화면만 앞으로 가져온다
     * → '다시 있어 문정역점'이 그대로 남았다. 부를 때마다 다른 표시를 달아 늘 새 검색으로.
     */
    private void anew(Intent i) {
        if (clean) i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK); // 1.37 글이 안 읽히던 창을 두고 새로
        if (android.os.Build.VERSION.SDK_INT >= 29) i.setIdentifier("coach-" + System.currentTimeMillis());
    }

    private String[] bookApp; // 지금 예약을 해 보는 앱
    private boolean clean;

    private boolean openBookApp(String[] app, String query) {
        stillAt = 0;
        bookApp = app;
        bookSearched = false;
        Intent i = null;
        String q = android.net.Uri.encode(query);
        if (!query.isEmpty() && app[2].equals("map")) i = new Intent(Intent.ACTION_VIEW, android.net.Uri.parse("nmap://search?query=" + q + "&appname=" + getPackageName()));
        else if (!query.isEmpty() && app[2].equals("naver"))
            i = new Intent(Intent.ACTION_VIEW, android.net.Uri.parse("naversearchapp://inappbrowser?url=" + android.net.Uri.encode("https://m.search.naver.com/search.naver?query=" + q) + "&target=new&version=6"));
        if (!query.isEmpty() && app[2].equals("catch") && !app[0].isEmpty()) { // 1.30 검색 주소로 바로 (앱이 안 받으면 아래에서 그냥 열고 폰이 검색 칸에 넣는다)
            Intent c = new Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://app.catchtable.co.kr/ct/map/search-map?keyword=" + q + "&keywordSearch=" + q + "&isKeywordSearch=1&bottomSheetHeightType=FULL_LIST" + (listExtra == null ? "" : listExtra))); // 1.32 결과 목록을 처음부터 펼쳐서
            c.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            c.setPackage(app[0]);
            anew(c);
            try {
                startActivity(c);
                log("동작", "캐치테이블을 검색 주소로 엶");
                return true; // 검색이 됐는지는 화면을 보고 정한다
            } catch (RuntimeException e) {
                log("동작", "캐치테이블이 검색 주소를 안 받음 → 앱을 열고 직접 검색");
            }
        }
        if (!query.isEmpty() && app[2].equals("web")) i = new Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://m.search.naver.com/search.naver?query=" + q));
        if (i != null) {
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (!app[0].isEmpty()) i.setPackage(app[0]);
            anew(i);
            try {
                startActivity(i);
                bookSearched = true;
                return true;
            } catch (RuntimeException e) {
                log("동작", "검색 주소로 못 엶 (" + e.getClass().getSimpleName() + ") → 앱만 열기");
            }
        }
        if (app[0].isEmpty()) return false;
        Intent l = getPackageManager().getLaunchIntentForPackage(app[0]);
        if (l == null) return false;
        l.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        try {
            startActivity(l);
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    private void runBook(String heard, CoachBook.Req r) {
        if (planRunning) {
            ui(() -> showRunning("이미 하는 중이에요 — ■ 멈추기를 누른 뒤 다시 시켜 주세요."));
            return;
        }
        bookReq = r;
        bookAt = System.currentTimeMillis();
        pcTalkAt = 0; // 이제부터 이어서 하는 말은 폰 예약 이야기
        String head = bookHead == null ? "" : bookHead; // 1.44 '✅ … 취소했어요'
        bookHead = "";
        String miss = r.cancel ? "" : CoachBook.missing(r);
        if (!r.cancel) {
            bookCtx = r;
            bookCtxAt = System.currentTimeMillis();
        }
        if (!miss.isEmpty()) {
            String w = CoachBook.when(r);
            String last = CoachBook.lastTime(r);
            String ask = head + "🍽 " + miss + "을(를) 알려 주세요." + ((r.spot() + w).isEmpty() ? "" : "\n지금까지: " + (r.spot() + " " + w).trim()) + "\n" + (last.isEmpty() ? "예: '12월 28일 저녁 7시 6명, 강남역 근처'" : last);
            log("끝", "예약 — 물어봄: " + miss);
            pcCard = new String[]{"talk", "🍽 식당 예약", ask};
            ui(this::showPcCard);
            afterTask(heard, ask);
            return;
        }
        planRunning = true;
        planStop = false;
        localNote = null;
        String[] card;
        long t0 = System.currentTimeMillis();
        quick(true);
        try {
            card = r.cancel ? cancelLoop(heard, r) : bookLoop(heard, r);
        } catch (RuntimeException e) {
            log("오류", CoachPolicy.errWhere(e));
            card = new String[]{"bookfail", "시키기", "⚠ 멈췄어요 (" + e.getClass().getSimpleName() + ")" + (r.pressed > 0 ? "\n예약 단추는 눌렀어요 — 앱의 예약 내역에서 확인해 주세요." : "")};
        } finally {
            planRunning = false;
            runCmd = null;
            quick(false);
        }
        long took = (System.currentTimeMillis() - t0) / 1000;
        log("끝", "예약에 걸린 시간 " + took + "초 · '" + CoachPolicy.cut(heard, 60) + "'"); // 1.47 앞이 잘린 기록에서도 무엇을 시키셨는지 보이게
        if ("done".equals(card[0])) card[2] += "\n⏱ " + took + "초 걸렸어요.";
        log("끝", card[1] + " · " + CoachPolicy.cut(card[2], 160));
        bookAt = System.currentTimeMillis();
        if (r.cancel && !r.then.isEmpty()) { // 1.44 '취소하고 … 예약해 줘': 취소된 것을 본 뒤에만 새 예약을 시작한다
            String tail = r.then;
            if (card[1].startsWith("✅") || CoachCancel.ALREADY.equals(r.undo.code)) {
                r.then = "";
                r.place = r.now.isEmpty() ? r.place : r.now;
                bookCtx = r;
                bookCtxAt = System.currentTimeMillis();
                bookHead = (card[1].startsWith("✅") ? "✅ " + CoachCancel.label(r) + " 예약은 취소했어요." : CoachCancel.label(r) + " 예약은 이미 취소돼 있었어요.") + "\n";
                log("길", "취소 끝 → 이어서 새 예약 '" + CoachPolicy.cut(tail, 60) + "'");
                bookTail = tail;
                startBook(tail);
                return;
            }
            if (CoachCancel.GONE.equals(r.undo.code)) {
                r.then = "";
                bookTail = tail;
                bookTailAt = System.currentTimeMillis();
                card[2] += "\n새 예약은 할까요? '응'이라고 하시면 바로 할게요.";
            } else card[2] += "\n새 예약은 아직 시작하지 않았어요" + (bookReq == r ? " — 취소가 끝나면 이어서 할게요." : " (취소됐는지 먼저 확인해 주세요).");
        }
        card[2] = head + card[2];
        pcCard = card;
        final String said = card[2];
        ui(() -> {
            refreshRing();
            showPcCard();
        });
        afterTask(heard, said, "done".equals(card[0]));
    }

    private String[] bookLoop(String heard, CoachBook.Req r) {
        String title = "🍽 식당 예약";
        ui(() -> {
            setRing("run");
            showRunning("🍽 " + (r.spot() + " " + CoachBook.when(r)).trim() + " 예약하러 가는 중…");
        });
        appsCache = null; // 방금 깐 앱도
        r.days.clear();
        r.goods.clear(); // 1.47 이번에 새로 본 것만
        r.goodsLine.clear();
        r.goodsPay = false;
        List<String[]> as = bookApps(r);
        if (as.isEmpty()) return new String[]{"bookfail", title, "네이버 지도(또는 네이버)나 캐치테이블 앱이 폰에 없어요 — 하나를 깔고 로그인한 뒤 다시 시켜 주세요."};
        List<String> places = new ArrayList<>();
        String[] cat = null;
        for (String[] x : as) if ("catch".equals(x[2])) cat = x;
        if (r.place.isEmpty() && !r.picks.isEmpty() && !r.foundFor.equals(r.date + r.time + r.people)) r.places.clear(); // 1.44 시간이 바뀌면 다시 고른다
        if (cat != null && CoachFind.wanted(r)) { // 1.44 폰이 캐치테이블 목록에서 고른다
            String[] card = findShops(cat, r);
            if (planStop) return new String[]{"talk", title, "■ 멈췄어요 — 예약하지 않았어요."};
            if (card != null) return card;
        }
        if (!r.place.isEmpty()) places.add(r.place);
        else if (!r.places.isEmpty()) places.addAll(r.places); // 이어서 말한 것(시간만 바꿈) → 같은 후보로
        else if (r.reco) { // 1.26 추천해 달라고 했을 때만 PC 에 묻는다. 아니면 바로 앱을 열어 말한 대로 찾는다
            String what = (r.area + " " + (r.food.isEmpty() ? "식당" : r.food)).trim();
            progress("🍽 " + what + " 추천할 곳을 고르는 중… (최대 1~2분)");
            places.addAll(CoachBook.placesIn(askOnce(CoachBook.askPlaces(r))));
            if (planStop) return new String[]{"talk", title, "■ 멈췄어요 — 예약하지 않았어요."};
            r.places.addAll(places);
            log("PC", "가게 후보 " + places.size() + "곳");
        }
        if (places.isEmpty()) places.add(""); // 후보가 없으면 앱에서 바로 검색
        CoachMemo.Spot memo = r.reco || r.insist > 0 ? null : CoachMemo.find(spots(this), r.place, r.area); // 1.35 전에 예약한 그 가게면 그때 된 앱부터
        if (memo != null) {
            r.like = memo;
            log("배운", "기억한 가게 — " + memo.line() + (memo.ref.isEmpty() ? "" : " · 번호 있음"));
            for (java.util.Map.Entry<String, String> e : memo.answers.entrySet()) if (!r.answers.containsKey(e.getKey())) r.answers.put(e.getKey(), e.getValue()); // 신청서 답도 (확인 카드에 보인다)
            for (int k = 1; k < as.size(); k++) if (as.get(k)[2].equals(memo.app) && as.get(k).length <= 3 && (r.app.isEmpty() || as.get(k)[2].equals(r.app) || !memo.app.equals("catch") && "naver".equals(r.app))) {
                as.add(0, as.remove(k));
                break;
            }
        }
        for (int k = 1; k < as.size(); k++) if (r.good.isEmpty() && !r.openPkg.isEmpty() && as.get(k)[0].equals(r.openPkg) && places.contains(r.openAt) && stillOpen(r.openPkg) > 0) { // 1.43 (기록 21:08:12 '이어서해' → 열어 둔 캐치테이블 창을 두고 네이버지도로 감)
            as.add(0, as.remove(k));
            r.wide = false;
            log("길", "예약 창이 열려 있는 " + as.get(0)[1] + "부터");
            break;
        }
        StringBuilder tried = new StringBuilder();
        r.open = r.shut = "";
        String nearShop = "", nearTime = ""; // 1.44 고른 가게 가운데 가까운 시간이 되는 곳
        long limit = System.currentTimeMillis() + 8 * 60_000L; // 폰을 너무 오래 붙잡지 않게
        for (String place0 : places) {
            String place = place0;
            boolean mapLost = false;
            for (String[] app : as) {
                if (System.currentTimeMillis() > limit) {
                    tried.append("\n· 8분이 지나 여기까지만 봤어요");
                    return new String[]{"bookfail", title, "예약되는 곳을 아직 찾지 못했어요. 예약하지 않았어요." + tried};
                }
                if (planStop) return new String[]{"talk", title, "■ 멈췄어요 — 예약하지 않았어요." + tried};
                if (!r.slim.isEmpty() && !r.picked) place = r.place = r.slim; // 1.46 앞 앱에서 줄여서 찾은 이름
                if (r.picked && !r.place.isEmpty()) place = r.place; // 1.27 앞 앱에서 지점이 정해졌으면 그 지점으로
                boolean pick = r.place.isEmpty() && r.picks.containsKey(place); // 1.44 캐치테이블 목록에서 고른 가게는 그 앱에서만
                if (pick && !"catch".equals(app[2])) continue;
                if (app.length > 3 && !mapLost) continue; // 1.30 네이버 지도에서 가게까지 못 간 때만 네이버 검색 화면으로 한 번 더
                String known = place.isEmpty() ? null : r.facts.get(CoachBook.fact(place, app[2]));
                if (known != null) { // 1.31 방금 확인한 것은 또 보러 가지 않는다
                    tried.append("\n· ").append(place).append(" / ").append(app[1]).append(": ").append(known);
                    if (!r.tel.isEmpty() && tried.indexOf(r.tel) < 0) tried.append("\n  📞 ").append(r.tel);
                    log("길", app[1] + "는 방금 확인함 (" + known + ") → 다음 앱");
                    continue;
                }
                if (memo != null && r.app.isEmpty() && CoachMemo.phoneOnly(memo, app[2], System.currentTimeMillis())) { // 1.35 한 달 안에 전화로만 받는 것을 본 앱은 또 가지 않는다
                    tried.append("\n· ").append(place).append(" / ").append(app[1]).append(": 지난번에 보니 온라인 예약은 없고 전화로만 받았어요.");
                    if (!memo.tel.isEmpty() && tried.indexOf(memo.tel) < 0) tried.append("\n  📞 ").append(memo.tel);
                    log("배운", app[1] + "는 전화로만 받는 곳으로 기억함 → 건너뜀");
                    continue;
                }
                boolean mine = memo != null && memo.app.equals(app[2]) && !r.wide; // 이 앱에서 전에 예약한 가게
                r.now = mine ? memo.name : place;
                r.here = mine; // 1.35
                r.fast = false;
                r.ref = mine ? memo.ref : "";
                r.kind = app[2];
                r.note = mine ? (memo.times > 0 ? "지난번에 예약한 그 가게예요" : "지난번에 찾은 그 가게예요") + (CoachMemo.same(place, memo.name) && place.replace(" ", "").equals(memo.name.replace(" ", "")) ? "." : " (말씀하신 '" + place + "').") : "";
                if (pick) {
                    r.here = true; // 앱에 적힌 이름 그대로
                    r.note = r.picks.get(place);
                }
                r.plans = 0;
                r.redo = eyeDark = false;
                r.okAt = 0;
                r.okFor = "";
                r.appLabel = app[1];
                String q = place.isEmpty() ? CoachBook.query(r) : (r.area.isEmpty() || place.contains(r.area) || places.size() > 1 ? "" : r.area + " ") + place;
                progress("🍽 " + (place.isEmpty() ? q : place) + " — " + app[1] + "에서 예약되는지 보는 중…");
                log("길", "예약 — " + app[1] + " '" + q + "'");
                r.searched = false;
                r.told = false;
                r.areaTried = false;
                r.more.clear();
                if (r.wide && !"catch".equals(app[2]) && !CoachBook.areaQuery(r).isEmpty()) { // 1.34 '문정역에 있어'라고 하시면 그 지점 이름으로
                    q = CoachBook.areaQuery(r);
                    r.areaTried = true;
                    log("길", "말을 바꿔 검색 '" + q + "'");
                }
                if (pick) q = place;
                if (mine) q = memo.name; // 앱에 적힌 그 이름 그대로 찾으면 바로 나온다
                if ("catch".equals(app[2]) && !pick) {
                    r.more.addAll(CoachBook.catchWords(r, place)); // 1.36 이 앱에서 잘 나오는 말부터 ('문정 송도갈비' → '송도갈비 문정' → 말씀하신 그대로 → '송도갈비')
                    if (!mine && !r.more.isEmpty()) {
                        if (!r.more.get(0).equals(q)) log("길", "캐치테이블에서 잘 찾아지는 말로 '" + r.more.get(0) + "'");
                        q = r.more.get(0);
                    }
                    r.more.remove(q);
                    r.wide = false;
                }
                r.query = q;
                String what = r.date + " " + r.time + " " + r.people;
                int open = !place.equals(r.openAt) || !app[0].equals(r.openPkg) ? 0 : stillOpen(app[0]); // 1.32 그 가게의 예약 창이 아직 열려 있으면 거기서 이어서
                if (open == 2 && !(r.mem.time && what.equals(r.openWhat))) open = 0; // 예약자 화면은 같은 날짜·시간·인원으로 코치가 데려온 것일 때만
                boolean here = open > 0;
                String nowWas = r.nowAt; // 1.35 신청서에서 이어서 할 때 정해 둔 가게 이름
                CoachStep.Mem was = r.mem;
                r.mem = new CoachStep.Mem();
                r.formAsk = "";
                if (open == 2 && was.form) { // 1.35 신청서에서 이어서: 앞에서 본 것(약관·묶음)을 그대로 두고 다시 내려가며 본다
                    r.mem = was;
                    was.scans = was.ups = was.grey = 0;
                    was.bottom = "";
                    was.tried.remove("신청");
                }
                if (open == 0) {
                    r.sheet = "";
                    r.ticks.clear();
                } else if (!nowWas.isEmpty()) {
                    r.now = nowWas;
                    r.here = true;
                }
                if (open == 2) r.mem.people = r.mem.date = r.mem.time = r.mem.sheet = true;
                r.openWhat = what;
                r.openAt = place;
                r.openPkg = app[0];
                clean = r.blind && !here;
                r.blind = r.again = false;
                blindWait = 0;
                if (here) {
                    bookApp = app;
                    r.searched = r.mem.shop = r.mem.reserve = true;
                    log("길", "열려 있는 예약 창에서 이어서");
                } else if (mine && "catch".equals(app[2]) && !memo.ref.isEmpty() && openShop(app, memo, r)) { // 1.35 검색하지 않고 그 가게의 예약 창으로
                    r.searched = r.mem.shop = r.fast = true;
                    r.mem.preset = !r.date.isEmpty() && !r.time.isEmpty() && r.people > 0; // 1.36 주소에 날짜·인원을 넣어 열어서 이미 골라져 있다
                } else {
                    if (planStop) return new String[]{"talk", title, "■ 멈췄어요 — 예약하지 않았어요."};
                    if (mine && "catch".equals(app[2]) && !memo.ref.isEmpty()) {
                        log("배운", "기억한 가게 주소로는 안 열림 → 이름으로 찾기");
                        forgetRef(memo.ref);
                        r.ref = "";
                    }
                    if (!openBookApp(app, q)) continue;
                    r.searched = bookSearched;
                    if (!landed(app, q, 3000)) return new String[]{"talk", title, "■ 멈췄어요 — 예약하지 않았어요."};
                }
                CoachPolicy.Command c = new CoachPolicy.Command();
                c.explicit = true;
                c.heard = heard;
                c.said = r.said.isEmpty() ? heard : r.said;
                c.pkg = app[0];
                c.appName = app[1];
                c.goal = CoachPolicy.cut(CoachBook.goal(r), CoachPolicy.GOAL_MAX);
                c.book = r;
                r.pressed = 0;
                r.before = "";
                r.listed = r.own = false;
                String end = loop(c);
                if (end.startsWith(CoachBook.BLIND_END) && !r.again && "catch".equals(app[2]) && !r.ref.isEmpty() && !planStop) end = anewOnce(c, r, app, place, end); // 1.37
                if (r.fast && r.pressed == 0 && end.contains("확인 창에") && end.contains("아니라") && !planStop) end = bySearch(c, r, app, end); // 1.37
                if (r.pressed == 0 && !end.startsWith("■") && !end.startsWith(CoachBook.BLIND_END) && app[0].equals(currentPkg()) && CoachStep.blank(cells(appRoot(), new ArrayList<>()))) {
                    log("화면", "끝난 화면도 글이 안 읽힘 (" + CoachPolicy.cut(end, 60) + ") · " + windowLog());
                    end = CoachBook.BLIND_END + app[1] + " 화면"; // 1.37 못 읽은 것을 '예약을 안 받는 곳'으로 보고 다음 앱으로 넘어가지 않는다
                }
                r.nowAt = r.here ? r.now : "";
                if (end.startsWith(CoachBook.FORM_END)) remember(r, place, app[2], false);
                if (end.startsWith(CoachBook.FORM_END)) return new String[]{"talk", title, CoachBook.label(r) + " (" + app[1] + ")\n예약 신청서까지 왔어요" + ("catch".equals(app[2]) ? " (자리는 몇 분 동안만 잡혀 있어요)" : "") + ". 아직 예약하지 않았어요.\n"
                        + end.substring(CoachBook.FORM_END.length())};
                if (end.startsWith(CoachBook.GOODS_END)) { // 1.47
                    log("길", "예약 상품을 여쭘 — " + r.goods.size() + "개");
                    return new String[]{"goods", "🍽 어느 예약으로 할까요?", CoachBook.askGoods(r) + (tried.length() == 0 ? "" : "\n앞에서 본 것:" + tried)};
                }
                if (end.startsWith(CoachBook.CHOOSE_END)) return new String[]{"talk", title, CoachBook.label(r) + " (" + app[1] + ")\n예약 창까지 왔는데 " + end.substring(CoachBook.CHOOSE_END.length())
                        + "예요. 아직 예약하지 않았어요.\n창은 그대로 열어 뒀어요 — 직접 눌러 주신 뒤 '이어서 해 줘'라고 하시거나, 고를 것을 말씀해 주시면 거기서부터 계속할게요."};
                if (end.startsWith(CoachBook.BLIND_END)) { // 1.37
                    if (r.mem.shop || r.mem.form) remember(r, place, app[2], false);
                    r.blind = true;
                    return new String[]{"talk", title, CoachBook.label(r) + " (" + app[1] + ")\n" + end.substring(CoachBook.BLIND_END.length()) + "까지 왔는데 이 화면의 글이 저에게 안 읽혀서 저는 [예약하기]를 누르지 않았어요.\n"
                            + "창은 그대로 열어 뒀어요 — " + (end.contains("신청서") ? "[필수] 동의에 체크하고 [예약하기]를 눌러" : CoachBook.when(r) + "으로 직접 골라 예약해") + " 주시면 끝나요 (이미 누르셨으면 앱의 예약 목록에 있어요).\n아직이면 '이어서 해 줘'라고 해 주세요 — 처음부터 다시 열어 볼게요."};
                }
                boolean done = r.listed;
                String screen = "";
                if (done) {
                    Screen s = capture("", true, c);
                    screen = bookText(s);
                } else if ((r.pressed > 0 || end.startsWith("✅")) && !end.startsWith(CoachBook.LIST_NO)) {
                    for (int k = 0; k < 14 && !done; k++) { // 완료 글이 늦게 뜰 수 있다
                        Screen s = capture("", true, c);
                        screen = bookText(s);
                        done = CoachBook.doneScreen(r, screen);
                        if (!done && !sleep(250)) break;
                    }
                }
                String oc = CoachBook.outcome(end, r.pressed, done);
                log("길", app[1] + " 결과: " + oc + " · " + CoachPolicy.cut(end, 90));
                String label = CoachBook.label(r) + " (" + app[1] + ")";
                boolean booked = CoachBook.OK.equals(oc) || CoachBook.UNSURE.equals(oc) && r.pressed >= 2 && !end.startsWith(CoachBook.LIST_NO);
                boolean fresh = memo == null || memo.times == 0;
                if (!CoachBook.DECLINED.equals(oc) && (booked || r.mem.form)) remember(r, place, app[2], booked);
                switch (oc) {
                    case CoachBook.OK:
                        String okText = (r.listed ? app[1] + " 예약 목록에 들어간 것을 확인했어요. " : "예약 완료(신청) 화면을 확인했어요. ") + CoachBook.seen(r, screen);
                        saveBooking(r, label, okText);
                        bookReq = null;
                        return new String[]{"done", "✅ 예약했어요", label + "\n" + okText + "\n확정인지 대기인지는 앱의 예약 내역에서 확인해 주세요."
                                + (fresh ? "\n📘 이 가게를 기억했어요 — 다음엔 찾지 않고 바로 예약 창을 열어요. ('지난번 거기 토요일 7시에 4명'처럼 말해도 돼요)" : "")};
                    case CoachBook.UNSURE:
                        if (r.pressed == 0) return new String[]{"talk", title, label + "\n화면은 열어 뒀는데 예약됐는지 확인하지 못했어요 — 뒤 화면을 봐 주세요.\n(" + CoachPolicy.cut(end, 120) + ")"};
                        saveBooking(r, label, "단추는 눌렀지만 완료 화면을 확인하지 못함");
                        bookReq = null;
                        if (end.startsWith(CoachBook.LIST_NO)) return new String[]{"done", title, label + "\n신청 단추까지 눌렀는데 " + app[1] + " 예약 목록에는 아직 없어요 — 뒤 화면이 그 목록이에요. 잠시 뒤에도 없으면 예약이 안 된 것이니 다시 시켜 주세요."};
                        return new String[]{"done", title, label + "\n단추까지 눌렀는데 완료 화면은 확인하지 못했어요 — " + app[1] + " 앱의 예약 내역에서 확인해 주세요.\n(" + CoachPolicy.cut(end, 120) + ")"};
                    case CoachBook.BRANCH: // 1.27 어느 지점인지 묻는다 (고르면 이어서)
                        if (r.asked.isEmpty()) r.asked.addAll(CoachBook.branchesIn(CoachBook.brand(r), end));
                        if ("catch".equals(app[2])) r.app = "catch"; // 여기서 찾은 지점은 이 앱부터
                        if (r.asked.isEmpty()) return new String[]{"talk", "🍽 어느 지점으로 예약할까요?", "'" + CoachBook.brand(r) + "' 지점이 여러 곳이에요 (" + app[1] + "). 지점 이름을 말해 주세요 — 예: '" + CoachBook.brand(r) + " 문정점'"};
                        boolean oth = false;
                        for (CoachBook.Branch x : r.asked) oth |= x.other;
                        log("길", "묻기 — " + r.asked.size() + "곳" + (oth ? " (이름이 비슷한 가게 포함)" : ""));
                        return new String[]{"branch", oth ? r.asked.size() == 1 ? "🍽 이 가게가 맞나요?" : "🍽 어느 가게로 예약할까요?" : r.asked.size() == 1 ? "🍽 이 지점이 맞나요?" : "🍽 어느 지점으로 예약할까요?",
                                CoachBook.askBranch(r, app[1]) + (tried.length() == 0 ? "" : "\n앞에서 본 것:" + tried)};
                    case CoachBook.DECLINED:
                        return new String[]{"talk", title, "누르지 않았어요 — 예약하지 않았어요. 시간이나 가게를 바꿔 말하면 다시 해 볼게요."};
                    case CoachBook.STOP:
                        return new String[]{"talk", title, "■ 멈췄어요 — 예약하지 않았어요." + tried};
                    case CoachBook.PAYMENT:
                        if (pick && r.pressed < 2 && places.indexOf(place) < places.size() - 1) { // 1.44 제가 고른 곳이면 돈을 먼저 내지 않아도 되는 다음 곳으로
                            tried.append("\n· ").append(place).append(" / ").append(app[1]).append(": 예약금 결제가 필요해서 다음 곳을 봤어요.");
                            log("길", "예약금이 필요한 곳 → 다음 후보로");
                            break;
                        }
                        return new String[]{"talk", "💳 결제는 직접 해 주세요", label + "\n" + CoachPolicy.cut(end, 200) + "\n화면은 그대로 뒀어요. 결제해야 예약이 끝나요."};
                    case CoachBook.LOGIN:
                        return new String[]{"talk", "🔑 " + app[1] + " 로그인이 필요해요", app[1] + " 앱에서 로그인한 뒤 '다시 해 줘'라고 해 주세요.\n(" + CoachPolicy.cut(end, 120) + ")"};
                    case CoachBook.OFFLINE: // 1.36 PC 에 물을 수 없어도 다음 앱은 폰이 혼자 할 수 있다 (PC 가 꺼져 있으면 캐치테이블을 보지도 않고 끝났다)
                        if (!moreApps(as, app, r, place, mapLost)) return new String[]{"bookfail", title, end + tried};
                        tried.append("\n· ").append(place.isEmpty() ? q : place).append(" / ").append(app[1]).append(": 처음 보는 화면이라 PC 자비스에게 물으려 했는데 닿지 못했어요.");
                        if ((r.mem.sheet || mine) && !place.isEmpty()) r.open = app[1]; // 1.37 mine: 전에 여기서 예약 창까지 간 가게
                        else if (r.mem.hitsAll > 0 && !r.mem.shop) r.shut = app[1];
                        log("길", "PC 에 못 물음 → 다음 앱은 폰이 직접");
                        break;
                    default:
                        if (pick && !r.mem.times.isEmpty() && CoachBook.noTime(end)) { // 1.44
                            String t = CoachBook.offer(r);
                            r.offer = "";
                            if (!t.isEmpty() && (nearTime.isEmpty() || Math.abs(CoachBook.minutes(t) - CoachBook.minutes(r.time)) < Math.abs(CoachBook.minutes(nearTime) - CoachBook.minutes(r.time)))) {
                                nearShop = place;
                                nearTime = t;
                            }
                        }
                        if (!pick && !r.reco && r.mem.shop && !r.mem.times.isEmpty() && CoachBook.noTime(end) && ("catch".equals(r.app) ? "catch".equals(app[2]) : !moreApps(as, app, r, place, mapLost))) { // 1.35 가게는 찾았고 그 시간만 없음 → 되는 시간을 바로 여쭙는다 (창은 열어 둔다)
                            String near = CoachBook.offer(r);
                            log("길", "그 시간이 없음 → 되는 시간을 물어봄 (" + r.mem.times.size() + "개, 가까운 " + near + ")");
                            return new String[]{"talk", "🍽 몇 시로 할까요?", CoachBook.askTime(r, label) + (tried.length() == 0 ? "" : "\n앞에서 본 것:" + tried)};
                        }
                        if ((r.mem.sheet || mine) && !place.isEmpty()) r.open = app[1];
                        else if (r.mem.hitsAll > 0 && !r.mem.shop) r.shut = app[1];
                        if ("map".equals(app[2])) mapLost = !r.mem.shop && !end.contains("예약불가") && !end.contains("예약 불가");
                        tried.append("\n· ").append(place.isEmpty() ? q + " / " : place + " / ").append(app[1]).append(": ")
                                .append((end.contains("예약불가") || end.contains("예약 불가")) && (r.own || r.mem.shop || !end.contains("전화")) ? CoachBook.reason(end) : r.mem.where(app[1])); // 1.28 어디까지 갔는지 그대로 (1.36 가게 화면을 못 열었는데 AI 가 '전화 예약만'이라고 한 것은 전하지 않는다)
                        if (!r.mem.tel.isEmpty() && tried.indexOf(r.mem.tel) < 0) tried.append("\n  📞 ").append(r.mem.tel);
                        if (!r.mem.tel.isEmpty()) r.tel = r.mem.tel;
                        if (!place.isEmpty() && end.contains("전화 예약") && r.own && r.mem.shop) r.facts.put(CoachBook.fact(place, app[2]), "온라인 예약은 없고 전화 예약만 받아요.");
                }
            }
        }
        if (!nearShop.isEmpty()) { // 1.44 고른 곳이 모두 그 시간은 없음 → 가장 가까운 시간을 여쭙는다
            CoachFind.Shop s = new CoachFind.Shop();
            s.name = nearShop;
            s.times.add(nearTime);
            return askNear(r, s, tried.toString());
        }
        if (!r.goods.isEmpty() && r.goodsPay && !r.place.isEmpty()) { // 1.47 다른 앱에서도 안 됨 → 선결제 상품이라도 하실지 여쭙는다
            log("길", "선결제 상품만 있었음 → 그것으로 할지 여쭘");
            return new String[]{"goods", "💳 먼저 결제하는 예약만 있어요", CoachBook.askGoods(r) + "\n본 것:" + tried};
        }
        if (!r.picks.isEmpty() && r.place.isEmpty()) r.places.clear(); // 다시 시키시면 새로 고른다
        return new String[]{"bookfail", title, CoachBook.failHead(r) + tried
                + (!r.days.isEmpty() ? "\n'" + r.days.get(0) + "로 해 줘'처럼 날짜를 말해 주시면 바로 이어서 할게요." // 1.47
                : r.place.isEmpty() ? "\n시간·날짜·지역을 바꿔 말하면 다시 찾아볼게요." : r.open.isEmpty() && r.shut.isEmpty() ? "\n시간을 바꿔 말하거나 '다른 데 추천해 줘'라고 해 보세요."
                : "\n'다시 해 줘'라고 하시거나 " + (r.open.isEmpty() ? r.shut : r.open) + "에서 직접 고르셔도 돼요.")};
    }

    private String[] askNear(CoachBook.Req r, CoachFind.Shop s, String tried) {
        String ask = CoachFind.ask(r, s) + (tried.isEmpty() ? "" : "\n앞에서 본 것:" + tried);
        if (!r.picks.containsKey(s.name)) r.picks.put(s.name, CoachFind.why(r, s));
        r.now = r.nowAt = "";
        r.places.clear();
        r.places.add(s.name);
        r.foundFor = r.date + r.offer + r.people; // '응'이면 이 가게로
        log("길", "그 시간에 되는 곳이 없음 → 「" + s.name + "」 " + r.offer + "을(를) 여쭘");
        return new String[]{"talk", "🍽 이 시간으로 할까요?", ask};
    }

    /** 1.44 캐치테이블 목록을 읽어 예약할 가게를 고른다 (r.places·r.picks). 여쭤볼 것이 있으면 그 카드, 아니면 null. */
    private String[] findShops(String[] app, CoachBook.Req r) {
        final long t0 = System.currentTimeMillis();
        final java.time.LocalDate day = java.time.LocalDate.parse(r.date), today = java.time.LocalDate.now();
        final int[] z = screenSize();
        CoachPolicy.Command cmd = new CoachPolicy.Command();
        cmd.explicit = true;
        cmd.pkg = app[0];
        cmd.appName = app[1];
        cmd.book = r;
        r.kind = app[2];
        r.appLabel = app[1];
        r.mem = new CoachStep.Mem();
        r.openAt = r.openPkg = r.nowAt = r.now = "";
        r.picks.clear();
        List<CoachFind.Shop> good = new ArrayList<>(), late = new ArrayList<>();
        for (String q : CoachFind.queries(r)) {
            if (planStop || System.currentTimeMillis() - t0 > 30_000) break;
            progress("🍽 " + q + " — " + CoachBook.when(r) + "에 되는 곳을 고르는 중…");
            log("길", "가게 고르기 — " + app[1] + " '" + q + "'");
            listExtra = CoachFind.extra(r);
            boolean opened = openBookApp(app, q);
            listExtra = "";
            if (!opened || !landed(app, q, 3000)) break;
            java.util.Map<String, CoachFind.Shop> all = new java.util.LinkedHashMap<>();
            boolean near = false;
            for (int k = 0; k < 6 && !planStop; k++) {
                List<CoachStep.Cell> c = cells(appRoot(), new ArrayList<>());
                List<CoachFind.Shop> now = CoachFind.read(c, z[1], day, today);
                for (long w = System.currentTimeMillis(), pop = 0; k == 0 && now.isEmpty() && !CoachStep.none(c) && !planStop && System.currentTimeMillis() - w < 5000; ) { // 목록이 늦게 뜸 · 안내 창이 덮음
                    if (!sleep(150)) break;
                    stillAt = 0;
                    if (System.currentTimeMillis() - w > 900 && pop++ == 0) {
                        Screen s = capture("", true, cmd);
                        if (s != null) phonePopup(cmd, s, false);
                    }
                    c = cells(appRoot(), new ArrayList<>());
                    now = CoachFind.read(c, z[1], day, today);
                }
                near |= CoachFind.filtered(c, r.area);
                for (CoachFind.Shop s : now) {
                    CoachFind.Shop was = all.get(s.key());
                    if (was == null) all.put(s.key(), s);
                    else was.merge(s);
                }
                late.clear();
                good = CoachFind.best(r, all.values(), near, late);
                if (now.isEmpty() || CoachFind.enough(r, good) || System.currentTimeMillis() - t0 > 30_000) break;
                String look = CoachStep.look(c);
                scroll("down");
                if (!until(look, 60, 900)) break;
            }
            StringBuilder b = new StringBuilder();
            for (CoachFind.Shop s : good) b.append(b.length() == 0 ? "" : ", ").append(s.name).append(s.rate > 0 ? " " + s.rate : "").append(CoachFind.gap(r, s) == 0 ? " ○" : "");
            log("길", "목록에서 " + all.size() + "곳 봄 → 되는 곳 " + good.size() + (late.isEmpty() ? "" : " · 다른 시간만 " + late.size()) + (b.length() == 0 ? "" : ": " + CoachPolicy.cut(b.toString(), 160)));
            if (!good.isEmpty() || !late.isEmpty()) break;
        }
        if (planStop) return null;
        log("길", "가게 고르기에 " + (System.currentTimeMillis() - t0) / 100 / 10.0 + "초");
        if (good.isEmpty() && !late.isEmpty()) return askNear(r, late.get(0), "");
        for (CoachFind.Shop s : good) {
            if (r.places.size() >= CoachFind.MAX) break;
            if (r.places.contains(s.name)) continue;
            r.places.add(s.name);
            r.picks.put(s.name, CoachFind.why(r, s));
        }
        r.foundFor = r.date + r.time + r.people;
        if (!r.places.isEmpty()) progress("🍽 「" + r.places.get(0) + "」(으)로 골랐어요 — 자리를 확인하는 중…");
        return null;
    }

    /** 그 앱이 앞에 있고 1 = 날짜·인원·시간 고르는 창, 2 = 예약자·약관 화면이 열려 있는지. */
    /** 이 앱 다음에 더 볼 앱이 있는지. */
    private static boolean moreApps(List<String[]> as, String[] app, CoachBook.Req r, String place, boolean mapLost) {
        for (int k = as.indexOf(app) + 1; k < as.size(); k++) {
            String[] n = as.get(k);
            if (n.length > 3 && !mapLost || r.facts.containsKey(CoachBook.fact(place, n[2]))) continue;
            return true;
        }
        return false;
    }

    private int stillOpen(String pkg) {
        AccessibilityNodeInfo root = appRoot();
        if (root == null || root.getPackageName() == null || !pkg.contentEquals(root.getPackageName())) return 0;
        List<CoachStep.Cell> c = cells(root, new ArrayList<>());
        return bookReq != null && bookReq.mem.form && CoachStep.inForm(c, screenSize()[1], bookReq.mem) ? 2 : CoachStep.stage(c);
    }

    /** PC 자비스 대화에 한 번 묻고 답 글만 (가게 후보). 못 받으면 "". */
    private String askOnce(String text) {
        long t0 = System.currentTimeMillis();
        CoachApi.Res a;
        try {
            a = CoachApi.post(this, "/api/urlapp/ask", new JSONObject().put("text", text).put("session", pcSess), 105_000);
        } catch (Exception e) {
            return "";
        }
        long took = System.currentTimeMillis() - t0;
        log("PC", "가게 고르기: " + (a.ok() ? "답 받음" : a.code + " " + a.why) + " (" + took / 1000 + "초)");
        if (!a.ok() || planStop) return "";
        String t = a.body.optString("text", "");
        if (took > 85_000 && CoachBook.placesIn(t).isEmpty() || CoachPc.emptyAnswer(t)) {
            String rest = pcRest(CoachPc.chatJob(CoachApi.get(this, "/api/jobs/active").body, a.body.optString("conversation_id", "")));
            if (!rest.isEmpty()) t = CoachPc.plain(rest);
        }
        return t;
    }

    private void saveBooking(CoachBook.Req r, String label, String result) {
        List<CoachPc.Booking> l = CoachPc.fromJson(prefs(this).getString("book_log", ""));
        CoachPc.Booking b = new CoachPc.Booking();
        b.kind = r.cancel ? CoachPc.CANCEL : CoachPc.RESERVE;
        b.label = label;
        b.place = r.now.isEmpty() ? r.place : r.now; // 1.36 앱에 적힌 이름 그대로 → '취소해 줘'에 그 예약을 바로 찾는다
        b.date = r.date;
        b.time = r.time;
        b.people = r.people;
        b.app = "catch".equals(r.kind) ? "catch" : "naver";
        b.result = CoachPolicy.cut(result, 500);
        b.at = System.currentTimeMillis();
        l.add(b);
        while (l.size() > CoachPc.LOG_MAX) l.remove(0);
        prefs(this).edit().putString("book_log", CoachPc.toJson(l).toString()).apply();
    }

    /** 1.36 어느 예약을 말씀하시는지 폰의 기록으로 알아내어 취소하러 간다. 여럿이면 여쭙고, 모르면 앱의 예약 목록에서 찾는다. */
    private void startCancel(String whole) {
        String[] two = CoachCancel.split(whole); // 1.44
        final String text = two == null ? whole : two[0];
        if (two != null) log("길", "두 가지 일 — 먼저 취소, 그다음 '" + CoachPolicy.cut(two[1], 60) + "'");
        java.time.LocalDate today = java.time.LocalDate.now();
        List<CoachPc.Booking> log = CoachPc.fromJson(prefs(this).getString("book_log", ""));
        CoachPc.Booking b = CoachPc.target(text, log, today, System.currentTimeMillis());
        CoachBook.Req q = CoachBook.parse(CoachCancel.plain(text), null, today), c = new CoachBook.Req();
        c.cancel = true;
        c.said = text;
        c.then = two == null ? "" : two[1];
        if (b != null) {
            c.place = c.now = b.place;
            c.date = b.date;
            c.time = b.time;
            c.people = b.people;
            c.cancelWhat = b.label;
            c.app = q.app.isEmpty() ? b.app : q.app;
            c.surely = !c.app.isEmpty() && c.app.equals(b.app);
        } else {
            c.place = c.now = q.place;
            c.date = q.date;
            c.time = q.time;
            c.app = q.app;
            c.cancelWhat = ((q.place.isEmpty() ? "" : "「" + q.place + "」 ") + CoachBook.when(q)).trim();
            List<CoachPc.Booking> live = CoachPc.live(log, today);
            if (q.place.isEmpty() && q.date.isEmpty() && q.app.isEmpty() && live.size() > 1) { // 코치로 한 예약이 여럿 → 앱을 열기 전에 여쭙는다
                for (CoachPc.Booking x : live.subList(0, Math.min(6, live.size()))) c.choices.add(CoachCancel.item(x));
                log("길", "취소할 예약을 물어봄 (" + c.choices.size() + "개)");
                bookReq = c;
                bookAt = System.currentTimeMillis();
                pcTalkAt = 0;
                String ask = "코치로 하신 예약이에요." + CoachCancel.lines(c.choices) + "\n'첫 번째'나 가게·날짜로 말씀해 주세요.";
                pcCard = new String[]{"undo", "🍽 어느 예약을 취소할까요?", ask};
                ui(this::showPcCard);
                afterTask(text, ask);
                return;
            }
        }
        log("길", "취소할 예약 — " + (c.cancelWhat.isEmpty() ? "(앱의 목록에서 찾음)" : c.cancelWhat));
        runBook(text, c);
    }

    /** 취소하러 볼 앱: 기록이나 말로 아는 앱만, 모르면 캐치테이블 → 네이버. */
    private List<String[]> undoApps(CoachBook.Req r) {
        List<String[]> out = new ArrayList<>();
        String[] cat = null, nav = null, map = null;
        for (String[] a : apps()) {
            if (a[0].equals(CoachBook.NAVER_MAP)) map = new String[]{a[0], a[1], "map"};
            else if (a[0].equals(CoachBook.NAVER)) nav = new String[]{a[0], a[1], "naver"};
            else if (a[1].replace(" ", "").contains("캐치테이블") && !a[1].contains("사장") && !a[1].contains("매니저")) cat = new String[]{a[0], a[1], "catch"};
        }
        if (nav == null) nav = map; // 네이버 앱이 없으면 지도 앱의 예약 내역으로
        if ("naver".equals(r.app)) {
            if (nav != null) out.add(nav);
            if (!r.surely && cat != null) out.add(cat);
        } else {
            if (cat != null) out.add(cat);
            if (!r.surely && nav != null) out.add(nav);
        }
        return out;
    }

    private String[] cancelLoop(String heard, CoachBook.Req r) {
        final String title = "🍽 예약 취소";
        ui(() -> {
            setRing("run");
            showRunning("🍽 예약 목록을 여는 중…");
        });
        appsCache = null; // 방금 깐 앱도
        List<String[]> as = undoApps(r);
        if (as.isEmpty()) return new String[]{"bookfail", title, "캐치테이블이나 네이버 앱이 폰에 없어요 — 예약한 앱을 깔고 로그인한 뒤 다시 시켜 주세요."};
        StringBuilder tried = new StringBuilder();
        for (int k = 0; k < as.size(); k++) {
            String[] app = as.get(k);
            if (planStop) return new String[]{"talk", title, "■ 멈췄어요 — 예약은 그대로예요." + tried};
            r.undo = new CoachCancel.Mem();
            r.mem = new CoachStep.Mem();
            r.kind = app[2];
            r.appLabel = app[1];
            r.pressed = r.plans = 0;
            r.before = r.query = "";
            r.searched = true;
            log("길", "예약 취소 — " + app[1]);
            bookApp = app;
            if (undoHere(app, r)) log("길", "열려 있는 취소 화면에서 이어서");
            else {
                r.undo.opens = 1;
                progress("🍽 " + app[1] + "에서 예약 목록을 여는 중…");
                if (!openUndo(app, "", false)) continue;
            }
            CoachPolicy.Command c = new CoachPolicy.Command();
            c.explicit = true;
            c.heard = heard;
            c.said = r.said.isEmpty() ? heard : r.said;
            c.pkg = app[0];
            c.appName = app[1];
            c.goal = CoachPolicy.cut(CoachBook.goal(r), CoachPolicy.GOAL_MAX);
            c.book = r;
            String[] card = cancelEnd(r, app, loop(c), tried, title, k + 1 < as.size());
            if (card != null) return card;
        }
        return new String[]{"bookfail", title, "취소할 예약을 찾지 못했어요 — 예약은 그대로예요." + tried};
    }

    /** 지금 화면이 그 예약의 상세나 취소를 묻는 창인지 (그러면 목록을 새로 열지 않는다). */
    private boolean undoHere(String[] app, CoachBook.Req r) {
        if (!app[0].equals(currentPkg())) return false;
        List<CoachStep.Cell> c = cells(appRoot(), new ArrayList<>());
        if (CoachCancel.window(c) != null || CoachCancel.onList(r, c, screenSize()[0], screenSize()[1], java.time.LocalDate.now())) return true;
        return !CoachCancel.listPage(c) && CoachCancel.undoButton(c, screenSize()[1]) >= 0 && !CoachCancel.look(r, c, 0, java.time.LocalDate.now()).wrong();
    }

    /** 앱 하나에서 끝난 결과 → 카드. 다음 앱도 봐야 하면 null. */
    private String[] cancelEnd(CoachBook.Req r, String[] app, String end, StringBuilder tried, String title, boolean more) {
        CoachCancel.Mem m = r.undo;
        if (m.found != null) { // 말씀하지 않은 날짜·시간은 목록에서 본 그대로 (기록에 남겨 다음에 헷갈리지 않게)
            CoachBook.Req w = CoachCancel.whole(r, m);
            r.now = w.now;
            r.date = w.date;
            r.time = w.time;
            r.people = w.people;
        }
        String label = CoachCancel.label(r) + " (" + app[1] + ")";
        String tel = m.tel.isEmpty() ? "" : "\n📞 " + m.tel;
        log("길", app[1] + " 결과: " + (m.code.isEmpty() ? CoachPolicy.cut(end, 90) : m.code));
        switch (m.code) {
            case CoachCancel.DONE:
                saveBooking(r, label, m.text);
                bookReq = null;
                return new String[]{"done", "✅ 예약을 취소했어요", label + "\n" + m.text + (m.note.isEmpty() ? "" : "\n" + CoachPolicy.cut(m.note, 80))};
            case CoachCancel.ALREADY:
                saveBooking(r, label, "앱에 이미 취소된 예약으로 나옴");
                bookReq = null;
                return new String[]{"done", title, label + "\n이미 취소된 예약이에요 — 더 하실 것은 없어요."};
            case CoachCancel.GONE:
                if (more) {
                    tried.append("\n· ").append(app[1]).append(": 예약 목록에 없어요.").append(m.text.isEmpty() ? "" : " (있는 예약: " + CoachPolicy.cut(m.text, 120) + ")");
                    return null;
                }
                if (r.surely && !r.date.isEmpty()) saveBooking(r, label, "예약 목록에 없음 (이미 취소됐을 수 있음)");
                bookReq = null;
                boolean any = r.place.isEmpty() && r.date.isEmpty();
                return new String[]{"talk", title, (any ? app[1] + "의 예약 목록에 앞으로 갈 예약이 없어요." : label + "\n" + app[1] + "의 예약 목록에 이 예약이 없어요 — 이미 취소됐을 수 있어요.")
                        + (m.text.isEmpty() ? "" : "\n지금 있는 예약: " + CoachPolicy.cut(m.text, 160)) + tried};
            case CoachCancel.FEE:
                return new String[]{"talk", "💳 취소 수수료가 있어요 — 직접 눌러 주세요", label + "\n⚠ " + CoachPolicy.cut(m.text, 140) + "\n돈이 나가는 단추는 제가 누르지 않아요. 뒤 화면에서 취소를 직접 누르시거나, 그대로 두시면 예약이 유지돼요."};
            case CoachCancel.LOGIN:
                return new String[]{"talk", "🔑 " + app[1] + " 로그인이 필요해요", app[1] + " 앱에서 로그인한 뒤 '다시 해 줘'라고 해 주세요."};
            case CoachCancel.FAILED:
                return new String[]{"talk", title, label + "\n취소하지 못했어요 — " + CoachPolicy.cut(m.text, 180) + "\n예약은 그대로예요. 가게에 전화하시는 것이 빨라요." + tel};
            case CoachCancel.UNSURE:
                saveBooking(r, label, "취소 단추는 눌렀지만 취소된 화면을 확인하지 못함");
                bookReq = null;
                return new String[]{"done", title, label + "\n" + m.text + "\n" + app[1] + " 앱의 예약 목록에서 한 번 확인해 주세요."};
            case CoachCancel.STUCK:
                if (CoachCancel.REASONS.equals(m.text)) return new String[]{"talk", title, label + "\n취소 사유를 고르는 창까지 왔는데 제 누르기로는 골라지지 않아요 — 아직 취소되지 않았어요.\n하나 고르시고 '이어서 해 줘'라고 하시거나, 직접 [선택 완료]를 눌러 주세요."};
                return new String[]{"talk", title, label + "\n예약은 찾았는데 눌러도 열리지 않아요. 그 예약을 한 번 눌러 여신 뒤 '이어서 해 줘'라고 하시면 거기서부터 제가 취소할게요."};
            case CoachCancel.WHICH:
                return new String[]{"undo", r.choices.size() == 1 ? "🍽 이 예약을 취소할까요?" : "🍽 어느 예약을 취소할까요?", CoachCancel.whichText(r.choices, app[1])};
            default:
        }
        switch (CoachBook.outcome(end, r.pressed, end.startsWith("✅") && r.pressed > 0 && CoachBook.doneScreen(r, screenNow()))) { // PC 와 같이 한 길
            case CoachBook.OK:
                saveBooking(r, label, "취소 완료 화면을 확인했어요.");
                bookReq = null;
                return new String[]{"done", "✅ 예약을 취소했어요", label + "\n취소 완료 화면을 확인했어요."};
            case CoachBook.UNSURE:
                if (r.pressed == 0) return new String[]{"talk", title, label + "\n취소됐는지 확인하지 못했어요 — 뒤 화면을 봐 주세요.\n(" + CoachPolicy.cut(end, 120) + ")"};
                saveBooking(r, label, "단추는 눌렀지만 완료 화면을 확인하지 못함");
                bookReq = null;
                return new String[]{"done", title, label + "\n단추까지 눌렀는데 완료 화면은 확인하지 못했어요 — " + app[1] + " 앱의 예약 내역에서 확인해 주세요.\n(" + CoachPolicy.cut(end, 120) + ")"};
            case CoachBook.DECLINED:
                return new String[]{"talk", title, "누르지 않았어요 — 예약은 그대로예요."};
            case CoachBook.STOP:
                return new String[]{"talk", title, "■ 멈췄어요" + (r.pressed < 2 ? " — 예약은 그대로예요." : " — 취소 단추는 눌렀어요. 앱의 예약 목록에서 확인해 주세요.") + tried};
            case CoachBook.PAYMENT:
                return new String[]{"talk", "💳 결제는 직접 해 주세요", label + "\n" + CoachPolicy.cut(end, 200) + "\n화면은 그대로 뒀어요."};
            case CoachBook.LOGIN:
                return new String[]{"talk", "🔑 " + app[1] + " 로그인이 필요해요", app[1] + " 앱에서 로그인한 뒤 '다시 해 줘'라고 해 주세요.\n(" + CoachPolicy.cut(end, 120) + ")"};
            case CoachBook.OFFLINE:
                return new String[]{"bookfail", title, tried.length() == 0 ? end : label + tried + "\n· " + app[1] + ": 예약 목록을 읽지 못했어요 — " + end}; // 앞의 앱에서 본 것도 알려 준다
            default:
                tried.append("\n· ").append(app[1]).append(": ").append(CoachBook.reason(end));
                return null;
        }
    }

    private String screenNow() {
        Screen s = capture("", true, runCmd);
        return bookText(s);
    }

    /** 1.44 화면의 글. '안 보임'으로 표시된 창까지 읽는 중(thru)이면 그 글도 — 빠지면 마지막 누르기를 못 알아보고, 끝난 예약도 못 알아본다. */
    private String bookText(Screen s) {
        if (s == null) return "";
        String t = CoachBook.screenText(s.nodes);
        if (!thru && !readAll && !altFirst || !s.pkg.equals(currentPkg())) return t;
        StringBuilder b = new StringBuilder(t);
        for (CoachStep.Cell x : cells(appRoot(), new ArrayList<>())) if (!x.s().isEmpty() && !t.contains(x.s())) b.append('\n').append(x.s());
        return b.toString();
    }

    /** PC 자비스 카드가 지금 떠 있는지. */
    private boolean pcVisible() {
        return balloon != null && balloon.getParent() != null && rowPc != null && rowPc.getVisibility() == View.VISIBLE;
    }

    /** 지금 '응'을 기다리는 확인이 살아 있는지 (PC 쪽 기다림 15분보다 짧게). */
    private boolean pcPending() {
        return !pcLabel.isEmpty() && System.currentTimeMillis() - pcLabelAt < CoachPc.PENDING_MS;
    }

    /** 시키기 막대에서 '아니'·'그만'이 PC 물음의 답인지 (이어서 대화 끝내기로 보지 않게). */
    static boolean pcWaitingAnswer() {
        CoachService s = instance;
        return s != null && ((s.pcAsk != null && !s.pcAsk.approval) || s.pcPending());
    }

    /** 하던 얘기를 이어서 하는 말이면 처리하고 true (plan 스레드). */
    private boolean pcFollowUp(String text) {
        CoachPc.Ask q = pcAsk;
        String kind = pcKind.isEmpty() ? CoachPc.ASK : pcKind;
        if (q != null && (CoachPc.follow(text, CoachPc.RESERVE))) {
            if (q.approval) { // 허용 카드는 말로 답하지 않는다 — 눌러서만
                log("길", "PC 허용 카드 — 눌러서만");
                ui(() -> {
                    askCard(q);
                    showPcCard();
                });
                return true;
            }
            log("길", "PC 자비스의 물음에 답");
            answerPc(q, text);
            return true;
        }
        long now = System.currentTimeMillis();
        boolean live = pcPending();
        if (CoachPc.CANCEL.equals(kind) && !live) return false; // 취소는 PC 작업이 카드로 묻는다 — 다른 말은 새 부탁으로
        if (pcTalkAt == 0 || (now - pcTalkAt > CoachPc.TALK_MS && !live) || pcTalkAt < stuckAt) return false;
        if (!live && laterThan(pcTalkAt) && CoachTalk.core(text).isEmpty()) return false; // 1.31 그 뒤에 시킨 일 이야기
        String fresh = CoachPc.pcTask(text);
        if (live && CoachPc.CANCEL.equals(fresh)) { // 아직 하지도 않은 예약을 '취소해 줘' = 하지 않기
            log("길", "PC 확인 카드 — 하지 않기");
            runPc(kind, text, "아니");
            return true;
        }
        if (fresh != null && !CoachPc.RESERVE.equals(fresh)) return false; // 새 부탁
        if (!CoachPc.follow(text, kind)) return false;
        log("길", "PC 자비스와 이어서 (" + kind + (live ? ", 확인 기다림" : "") + ")");
        runPc(kind, text, CoachPc.send(kind, text, true, live));
        return true;
    }

    private void startPc(String kind, String text) {
        if (CoachPc.LIST.equals(kind)) {
            String l = CoachPc.listText(CoachPc.fromJson(prefs(this).getString("book_log", "")));
            ui(() -> showMessage("🍽 맡긴 예약", l, false));
            afterTask(text, l, true);
            return;
        }
        boolean phone = !wantsPc(text) && android.os.Build.VERSION.SDK_INT >= 26; // 찰스님: 예약은 폰의 앱에서. 'PC로 …'라고 할 때만 PC 크롬
        if (CoachPc.CANCEL.equals(kind)) {
            if (phone) startCancel(text);
            else cancelBooking(text);
            return;
        }
        if (CoachPc.RESERVE.equals(kind) && phone) {
            startBook(text);
            return;
        }
        pcStart(kind, text);
    }

    private void pcStart(String kind, String text) {
        bookReq = null;
        pcKind = kind;
        pcJobLabel = "";
        runPc(kind, text, CoachPc.send(kind, text, false, false));
    }

    /** PC 자비스 대화에 한 번 묻고 답을 카드로 (plan 스레드). */
    private void runPc(String kind, String heard, String send) {
        if (planRunning) {
            ui(() -> showRunning("이미 하는 중이에요 — ■ 멈추기를 누른 뒤 다시 시켜 주세요."));
            return;
        }
        final boolean book = CoachPc.RESERVE.equals(kind), go = "응".equals(send);
        planRunning = true;
        planStop = false;
        pcLabel = "";
        ui(() -> {
            setRing("run");
            showRunning(go ? "▶ PC 자비스에게 진행하라고 알리는 중…" : "아니".equals(send) ? "PC 자비스에게 하지 말라고 알리는 중…"
                    : book ? "🍽 PC 자비스가 식당을 찾는 중… (1~2분 걸릴 수 있어요)" : "🖥 PC 자비스에게 묻는 중…");
        });
        String[] card;
        try {
            card = pcTurn(book, send);
        } catch (RuntimeException e) {
            log("오류", CoachPolicy.errWhere(e));
            card = new String[]{"talk", "시키기", "⚠ 멈췄어요 (" + e.getClass().getSimpleName() + ")"};
        } finally {
            planRunning = false;
            runCmd = null;
        }
        log("끝", card[0] + " · " + CoachPolicy.cut(card[2], 120));
        pcTalkAt = System.currentTimeMillis();
        pcCard = card;
        final String said = card[2];
        final boolean talked = "talk".equals(card[0]) && !planStop && CoachRead.aloud(heard);
        ui(() -> {
            refreshRing();
            showPcCard();
            if (talked) sayAloud(said, CoachPrivate.inside(heard) || CoachPrivate.points(heard) && CoachPolicy.talkApp(currentPkg(), "")); // 1.69
        });
        if (!"run".equals(card[0])) afterTask(heard, said, "done".equals(card[0]) || CoachPc.ASK.equals(kind) && "talk".equals(card[0]) && !said.trim().endsWith("?") && !said.startsWith("⚠")); // 진행 중이면 다시 듣지 않고, 끝나면 카드로
    }

    /** {모양(confirm·run·talk), 제목, 글}. */
    private String[] pcTurn(boolean book, String send) {
        CoachApi.Res act0 = CoachApi.get(this, "/api/jobs/active");
        java.util.Set<String> before = CoachPc.running(act0.body);
        long t0 = System.currentTimeMillis();
        CoachApi.Res a;
        try {
            a = CoachApi.post(this, "/api/urlapp/ask", new JSONObject().put("text", send).put("session", pcSess), 105_000);
        } catch (Exception e) {
            return new String[]{"talk", "시키기", "PC 자비스에게 보내지 못했어요 (" + e.getClass().getSimpleName() + ")."};
        }
        long took = System.currentTimeMillis() - t0;
        log("PC", "대화 답: " + (a.ok() ? "됨" : a.code + " " + a.why) + " (" + took / 1000 + "초)");
        if (planStop) return new String[]{"talk", "시키기", "■ 멈췄어요."};
        if (a.code == 401) return new String[]{"talk", "🔑 로그인이 필요해요", "'자비스 코치' 앱을 열어 자비스에 로그인해 주세요."};
        if (!a.ok()) {
            String err = a.body == null ? "" : a.body.optString("error", "");
            return new String[]{"talk", "시키기", err.isEmpty() ? "PC 자비스에게 닿지 못했어요 (" + a.why + ") — PC가 켜져 있는지 봐 주세요." : "PC 자비스: " + err};
        }
        String conv = a.body.optString("conversation_id", "");
        if (!conv.isEmpty()) pcConv = conv;
        String text = a.body.optString("text", ""), label = CoachPc.pendingLabel(a.body);
        CoachApi.Res act = CoachApi.get(this, "/api/jobs/active");
        if (took > 85_000 || CoachPc.emptyAnswer(text)) { // 서버는 90초까지만 기다린다 → 이어서 만들고 있는 답을 끝까지 받는다
            String rest = pcRest(CoachPc.chatJob(act.body, conv));
            if (!rest.isEmpty()) {
                label = CoachPc.pendingLabel(rest);
                text = CoachPc.plain(rest);
            } else if (CoachPc.emptyAnswer(text)) {
                text = "답이 아직 안 왔어요 — PC 자비스 대화창에는 나올 수 있어요. 조금 뒤 다시 물어봐 주세요.";
            }
            act = CoachApi.get(this, "/api/jobs/active");
        }
        String job = a.body.optString("job", "");
        if (!CoachPc.jobId(job)) job = act0.ok() && act.ok() ? CoachPc.newJob(act.body, before, "응".equals(send) ? "" : conv) : ""; // 먼저 돌던 작업을 못 봤으면 짐작하지 않는다
        if (!job.isEmpty()) {
            pcTaskWatch(job, pcJobLabel, book ? CoachPc.RESERVE : CoachPc.ASK, true);
            return new String[]{"run", book ? "🍽 PC에서 예약 진행 중" : "🖥 PC에서 하는 중", text};
        }
        if (!label.isEmpty()) {
            pcLabel = label;
            pcLabelAt = System.currentTimeMillis();
            pcJobLabel = label;
            String t = CoachPc.withoutPending(text);
            return new String[]{"confirm", book ? "🍽 이대로 예약할까요?" : "🖥 이대로 할까요?", "▶ " + label + (t.isEmpty() ? "" : "\n" + t)};
        }
        return new String[]{"talk", book ? "🍽 식당 예약" : "🖥 PC 자비스", text};
    }

    /** 90초를 넘긴 답을 끝까지 (4분까지). 못 받으면 "". */
    private String pcRest(String job) {
        if (job.isEmpty()) return "";
        progress("🖥 PC 자비스가 아직 찾는 중이에요…");
        long end = System.currentTimeMillis() + 4 * 60_000L;
        int after = 0;
        while (!planStop && System.currentTimeMillis() < end) {
            CoachApi.Res r = CoachApi.get(this, "/api/job/" + job + "?after=" + after + "&wait=20", 35_000);
            if (!r.ok()) return "";
            JSONArray ev = r.body.optJSONArray("events");
            for (int i = 0; ev != null && i < ev.length(); i++) {
                JSONObject o = ev.optJSONObject(i);
                if (o != null && "done".equals(o.optString("type"))) return o.optString("text", "");
                if (o != null && "error".equals(o.optString("type"))) return o.optString("message", "");
            }
            after = Math.max(after, r.body.optInt("next", after));
            JSONObject j = r.body.optJSONObject("job");
            if (j != null && !"running".equals(j.optString("status")) && (ev == null || ev.length() == 0)) return "";
        }
        return "";
    }

    // ---- 예약 취소: PC 작업으로 (취소 직전에 PC 가 다시 묻는다)

    private void cancelBooking(String text) {
        List<CoachPc.Booking> l = CoachPc.fromJson(prefs(this).getString("book_log", ""));
        CoachPc.Booking b = CoachPc.match(text, l);
        String what = b == null ? "'" + CoachPolicy.cut(text, 80) + "'" : b.label;
        planRunning = true;
        planStop = false;
        String end;
        boolean started = false;
        try {
            if (!confirm("🍽 예약 취소\n" + what + "\n\nPC 자비스가 예약 내역(네이버 예약·캐치테이블 등)에서 찾아 취소 수수료까지 확인하고, 취소 버튼을 누르기 전에 한 번 더 여쭤봐요. 시작할까요?", false)) {
                end = "취소 부탁을 멈췄어요 — 예약은 그대로예요.";
            } else {
                JSONObject body = new JSONObject();
                try {
                    body.put("message", CoachPc.cancelTask(text, b)).put("voice", false).put("title", "예약 취소");
                    if (!pcConv.isEmpty()) body.put("conversation_id", pcConv);
                } catch (Exception ignored) {
                    // 넣을 수 없는 값 없음
                }
                CoachApi.Res r = CoachApi.startJob(this, body);
                String job = r.body == null ? "" : r.body.optString("job", "");
                if (r.code == 200 && CoachPc.jobId(job)) {
                    started = true;
                    pcTaskWatch(job, what, CoachPc.CANCEL, true);
                    end = "PC 자비스가 예약을 찾고 있어요. 취소하기 전에 여기서 다시 여쭤볼게요.";
                } else {
                    String err = r.body == null ? "" : r.body.optString("error", "");
                    end = r.code == 401 ? "🔑 로그인이 필요해요 — '자비스 코치' 앱을 열어 로그인해 주세요." : "취소를 시작하지 못했어요 — 예약은 그대로예요. (" + (err.isEmpty() ? r.why : CoachPolicy.cut(err, 160)) + ")";
                }
            }
        } finally {
            planRunning = false;
            runCmd = null;
        }
        log("끝", end);
        pcTalkAt = System.currentTimeMillis();
        pcKind = CoachPc.CANCEL;
        pcCard = new String[]{started ? "run" : "talk", "🍽 예약 취소", end};
        final boolean wait = started;
        ui(() -> {
            refreshRing();
            showPcCard();
        });
        if (!wait) afterTask(text, end);
    }

    // ---- PC 작업 지켜보기

    /** PC 작업을 따라가며 물음은 카드로, 끝나면 결과를 알린다. 서비스가 다시 켜지면 이어서 본다(pc_job). */
    private void pcTaskWatch(String id, String label, String kind, boolean save) {
        if (id.equals(pcJob)) return;
        pcJob = id;
        pcJobLabel = label == null ? "" : label;
        pcAsk = null;
        pcStep = "";
        if (save) {
            try {
                prefs(this).edit().putString("pc_job", new JSONObject().put("id", id).put("label", pcJobLabel).put("kind", kind).put("at", System.currentTimeMillis()).toString()).apply();
            } catch (Exception ignored) {
                // 넣을 수 없는 값 없음
            }
        }
        Thread t = new Thread(() -> watchLoop(id, pcJobLabel, kind), "coach-pc");
        t.setDaemon(true);
        t.start();
    }

    private void watchLoop(String id, String label, String kind) {
        int after = 0, fails = 0;
        String fin = null;
        while (instance == this && id.equals(pcJob)) {
            CoachApi.Res r = CoachApi.get(this, "/api/job/" + id + "?after=" + after + "&wait=20", 35_000);
            if (r.code == 404) {
                fin = "PC 작업 기록을 찾을 수 없어요 (PC 서버가 다시 켜졌을 수 있어요). 됐는지 확인하지 못했어요 — 예약처에서 직접 확인해 주세요.";
                break;
            }
            if (!r.ok()) {
                if (++fails >= 40) {
                    fin = "PC 자비스와 연결이 끊겨 결과를 확인하지 못했어요 (" + r.why + "). 자비스 대화창이나 예약처에서 확인해 주세요.";
                    break;
                }
                android.os.SystemClock.sleep(Math.min(30_000L, 3000L * fails));
                continue;
            }
            fails = 0;
            JSONArray ev = r.body.optJSONArray("events");
            for (int i = 0; ev != null && i < ev.length(); i++) {
                JSONObject o = ev.optJSONObject(i);
                if (o == null) continue;
                String type = o.optString("type", "");
                CoachPc.Ask q = CoachPc.ask(o);
                if (q != null) {
                    pcAsk = q;
                    log("PC", q.approval ? "허용을 물어봄" : "질문 (선택 " + q.options.size() + "개)");
                    ui(() -> {
                        askCard(q);
                        showPcCard();
                    });
                } else if ("answered".equals(type)) {
                    CoachPc.Ask c = pcAsk;
                    if (c != null && c.id.equals(o.optString("id", ""))) ui(this::askDone);
                } else if ("step".equals(type)) {
                    pcStep = CoachPolicy.cut(o.optString("text", ""), 80);
                    ui(this::stepShown);
                } else if ("done".equals(type)) {
                    fin = CoachPc.plain(o.optString("text", ""));
                    if (o.optBoolean("stopped", false)) fin = "■ PC 작업이 멈췄어요. " + fin;
                } else if ("error".equals(type)) {
                    fin = "⚠ " + CoachPc.plain(o.optString("message", ""));
                }
            }
            after = Math.max(after, r.body.optInt("next", after));
            JSONObject j = r.body.optJSONObject("job");
            if (fin != null) break;
            if (j != null && !"running".equals(j.optString("status")) && (ev == null || ev.length() == 0)) {
                fin = "PC 작업이 끝났는데 결과 글이 없어요 — 예약처에서 직접 확인해 주세요.";
                break;
            }
        }
        if (fin == null || !id.equals(pcJob)) return; // 서비스가 꺼짐 (다시 켜지면 이어서) · 새 작업으로 바뀜
        final String res = fin.isEmpty() ? "PC 작업이 끝났어요." : fin;
        log("PC", "작업 끝 · " + CoachPolicy.cut(res, 100));
        prefs(this).edit().remove("pc_job").apply();
        pcJob = "";
        pcAsk = null;
        pcTalkAt = System.currentTimeMillis();
        boolean book = CoachPc.RESERVE.equals(kind) || CoachPc.CANCEL.equals(kind);
        if (book) {
            List<CoachPc.Booking> l = CoachPc.fromJson(prefs(this).getString("book_log", ""));
            CoachPc.Booking b = new CoachPc.Booking();
            b.kind = kind;
            b.label = label;
            b.result = CoachPolicy.cut(res, 500);
            b.at = System.currentTimeMillis();
            l.add(b);
            while (l.size() > CoachPc.LOG_MAX) l.remove(0);
            prefs(this).edit().putString("book_log", CoachPc.toJson(l).toString()).apply();
        }
        pcCard = new String[]{"done", CoachPc.RESERVE.equals(kind) ? "🍽 예약 — PC 자비스가 알려 준 결과" : CoachPc.CANCEL.equals(kind) ? "🍽 예약 취소 — PC 자비스가 알려 준 결과" : "🖥 PC 자비스 결과",
                (label.isEmpty() ? "" : label + "\n") + res};
        ui(this::showPcCard);
    }

    /** 서비스가 다시 켜졌을 때: 지켜보던 PC 작업이 있으면 이어서 (3시간 안). */
    private void resumePc() {
        try {
            String s = prefs(this).getString("pc_job", "");
            if (s.isEmpty()) return;
            JSONObject o = new JSONObject(s);
            if (System.currentTimeMillis() - o.optLong("at", 0) > 3 * 3600_000L || !CoachPc.jobId(o.optString("id", ""))) {
                prefs(this).edit().remove("pc_job").apply();
                return;
            }
            pcKind = o.optString("kind", CoachPc.ASK);
            pcTaskWatch(o.optString("id"), o.optString("label", ""), pcKind, false);
        } catch (Exception e) {
            prefs(this).edit().remove("pc_job").apply();
        }
    }

    /** 물음에 답 (글·고른 것). 되돌릴 수 없는 일의 마지막 판단은 PC 쪽 규칙 그대로. */
    private void answerPc(CoachPc.Ask q, String text) {
        try {
            sendPc(q, "/api/agent/answer", new JSONObject().put("id", q.id).put("text", CoachPolicy.cut(text.trim(), 500)));
        } catch (Exception ignored) {
            // 넣을 수 없는 값 없음
        }
    }

    private void allowPc(CoachPc.Ask q, boolean yes) {
        try {
            JSONObject b = new JSONObject().put("id", q.id).put("allow", yes);
            new Thread(() -> sendPc(q, "/api/agent/approve", b), "coach-pc-allow").start();
        } catch (Exception ignored) {
            // 넣을 수 없는 값 없음
        }
    }

    private void sendPc(CoachPc.Ask q, String path, JSONObject body) {
        CoachApi.Res r = CoachApi.post(this, path, body, 20_000);
        boolean ok = r.ok() && r.body.optBoolean("ok", false);
        log("PC", "답 보냄: " + (ok ? "됨" : r.ok() ? "이미 끝난 물음" : r.code + " " + r.why));
        if (!r.ok()) { // 보내지 못함 → 물음은 그대로 두고 다시 누를 수 있게
            ui(() -> {
                askCard(q);
                pcCard[2] = "⚠ PC에 답을 보내지 못했어요 (" + r.why + ") — 다시 눌러 주세요.\n" + pcCard[2];
                showPcCard();
            });
            return;
        }
        if (pcAsk == q) pcAsk = null;
        pcTalkAt = System.currentTimeMillis();
        if (pcCard != null && "done".equals(pcCard[0])) return; // 그 사이 끝남
        pcCard = new String[]{"run", "🖥 PC에서 이어서 하는 중", ok ? "답을 전했어요 — 끝나거나 또 물을 게 있으면 알려 드릴게요." : "이미 답했거나 시간이 지난 물음이에요."};
        ui(this::showPcCard);
    }

    /** 다른 화면(PC·태블릿)에서 답함 → 카드 정리. */
    private void askDone() {
        pcAsk = null;
        if (pcCard != null && ("question".equals(pcCard[0]) || "approval".equals(pcCard[0]))) pcCard = null;
        if (pcVisible() && (pcShown.equals("question") || pcShown.equals("approval"))) hideBalloon();
    }

    private void askCard(CoachPc.Ask q) {
        pcCard = q.approval ? new String[]{"approval", (q.danger ? "⚠ " : "🖥 ") + "PC 자비스가 허용을 물어봐요", q.text}
                : new String[]{"question", "🖥 PC 자비스가 물어봐요", q.text};
    }

    private String pcShown = "";

    private void stepShown() {
        if ("run".equals(pcShown) && pcVisible() && !pcStep.isEmpty()) {
            bAction.setText("지금: " + pcStep);
            bAction.setVisibility(View.VISIBLE);
        }
    }

    /** 미뤄 둔 PC 카드 보이기 (바쁘거나 화면이 꺼져 있으면 그대로 두었다가 다음 화면 변화 때). */
    private void showPcCard() {
        String[] c = pcCard;
        if (c == null || face == null) return;
        android.os.PowerManager pm = (android.os.PowerManager) getSystemService(POWER_SERVICE);
        if (planRunning || confirmQ != null || teaching || (pm != null && !pm.isInteractive())) return;
        CoachPc.Ask q = pcAsk;
        pcCard = null;
        if (q == null && ("question".equals(c[0]) || "approval".equals(c[0]))) return; // 다른 화면에서 이미 답함
        pcShown = c[0];
        int ink = Color.rgb(15, 23, 42), soft = Color.rgb(241, 245, 249), blue = Color.rgb(37, 99, 235), red = Color.rgb(220, 38, 38);
        buildBalloon();
        bTitle.setText(c[1]);
        bText.setText(c[2]);
        bText.scrollTo(0, 0);
        bAction.setVisibility(View.GONE);
        rowPc.removeAllViews();
        LinearLayout a = row(), b = row();
        switch (c[0]) {
            case "confirm":
                bAction.setText("눌러야 진행해요 · 예약금·결제·로그인이 나오면 PC가 멈추고 물어봐요");
                bAction.setVisibility(View.VISIBLE);
                a.addView(pill("✅ 이대로 진행", Color.WHITE, blue, v -> pcYes(true)));
                a.addView(pill("✕ 하지 않기", ink, soft, v -> pcYes(false)));
                b.addView(pill("🎙 바꿔 말하기", ink, soft, v -> openAsk()));
                break;
            case "question":
                for (String o : q.options) {
                    LinearLayout r = row();
                    r.addView(pill(o, ink, Color.rgb(219, 234, 254), v -> pcPick(q, o)));
                    rowPc.addView(r);
                }
                a.addView(pill("🎙 말로 답하기", ink, soft, v -> openAsk()));
                b.addView(pill("■ PC 작업 멈추기", ink, soft, v -> stopPc()));
                break;
            case "branch": // 1.27 어느 지점으로 예약할까요?
                final CoachBook.Req br = bookReq;
                if (br != null) for (CoachBook.Branch o : new ArrayList<>(br.asked)) {
                    LinearLayout r = row();
                    r.addView(pill(br.asked.size() == 1 ? "✅ 여기로 예약" : o.label(), ink, Color.rgb(219, 234, 254), v -> {
                        hideBalloon();
                        plan.post(() -> {
                            if (bookReq == br && !planRunning) takeBranch(o.label(), br, o);
                        });
                    }));
                    rowPc.addView(r);
                }
                telPill(b, c[2], ink, soft);
                a.addView(pill("🎙 말로 답하기", ink, soft, v -> openAsk()));
                a.addView(pill("✕ 그만", ink, soft, v -> {
                    bookReq = null;
                    hideBalloon();
                }));
                break;
            case "goods": // 1.47 어느 예약 상품으로 할까요?
                final CoachBook.Req gr = bookReq;
                if (gr != null) for (int k = 0; k < gr.goods.size(); k++) {
                    final int at = k;
                    final String name = gr.goods.get(k);
                    LinearLayout r = row();
                    r.addView(pill((gr.goodsPay ? "💳 " : "") + CoachPolicy.cut(name, 26), ink, Color.rgb(219, 234, 254), v -> {
                        hideBalloon();
                        plan.post(() -> {
                            if (bookReq == gr && !planRunning && at < gr.goods.size() && gr.goods.get(at).equals(name)) takeGood(name, gr, at);
                        });
                    }));
                    rowPc.addView(r);
                }
                a.addView(pill("🎙 말로 답하기", ink, soft, v -> openAsk()));
                a.addView(pill("✕ 그만", ink, soft, v -> {
                    bookReq = null;
                    hideBalloon();
                }));
                break;
            case "who": // 1.49 누구한테 보낼까요?
                final CoachKakao.Msg km = kakaoAsk;
                if (km != null) for (String o : new ArrayList<>(km.asked)) {
                    LinearLayout r = row();
                    r.addView(pill(CoachPolicy.cut(o, 40), ink, Color.rgb(219, 234, 254), v -> {
                        hideBalloon();
                        plan.post(() -> {
                            if (kakaoAsk == km && !planRunning) kakaoPick(o);
                        });
                    }));
                    rowPc.addView(r);
                }
                a.addView(pill("🎙 말로 답하기", ink, soft, v -> openAsk()));
                a.addView(pill("✕ 그만", ink, soft, v -> {
                    kakaoAsk = null;
                    hideBalloon();
                }));
                break;
            case "route": // 1.48 어디로 갈까요?
                final CoachRoute.Nav nv = navNow;
                if (nv != null) for (CoachRoute.Place o : new ArrayList<>(nv.asked)) {
                    LinearLayout r = row();
                    r.addView(pill(CoachPolicy.cut(o.label(), 40), ink, Color.rgb(219, 234, 254), v -> {
                        hideBalloon();
                        plan.post(() -> {
                            if (navNow != nv || planRunning) return;
                            CoachRoute.Nav n = CoachRoute.copy(nv);
                            n.to = o;
                            n.dest = o.name;
                            goRoute(o.name, n);
                        });
                    }));
                    rowPc.addView(r);
                }
                a.addView(pill("🎙 말로 답하기", ink, soft, v -> openAsk()));
                a.addView(pill("✕ 그만", ink, soft, v -> {
                    navNow = null;
                    hideBalloon();
                }));
                break;
            case "undo": // 1.36 어느 예약을 취소할까요?
                final CoachBook.Req ur = bookReq;
                if (ur != null) for (CoachCancel.Item o : new ArrayList<>(ur.choices)) {
                    LinearLayout r = row();
                    r.addView(pill(ur.choices.size() == 1 ? "이 예약을 취소" : o.label(), ink, Color.rgb(219, 234, 254), v -> {
                        hideBalloon();
                        plan.post(() -> {
                            if (bookReq == ur && !planRunning) takeUndo(o.label(), ur, o);
                        });
                    }));
                    rowPc.addView(r);
                }
                a.addView(pill("🎙 말로 답하기", ink, soft, v -> openAsk()));
                a.addView(pill("✕ 그대로 두기", ink, soft, v -> {
                    bookReq = null;
                    hideBalloon();
                }));
                break;
            case "approval":
                bAction.setText("직접 누르실 때만 허용돼요 (말로는 안 돼요)");
                bAction.setVisibility(View.VISIBLE);
                a.addView(pill("허용", Color.WHITE, q.danger ? red : blue, v -> {
                    hideBalloon();
                    allowPc(q, true);
                }));
                a.addView(pill("거절", ink, soft, v -> {
                    hideBalloon();
                    allowPc(q, false);
                }));
                b.addView(pill("■ PC 작업 멈추기", ink, soft, v -> stopPc()));
                break;
            case "run":
                a.addView(pill("✕ 닫기 (끝나면 알려 드려요)", ink, soft, v -> hideBalloon()));
                b.addView(pill("■ PC 작업 멈추기", ink, soft, v -> stopPc()));
                break;
            case "bookfail": // 폰에서 못 함 → 바꿔 말하거나 PC 로도 (누를 때만)
                a.addView(pill("🎙 바꿔 말하기", Color.WHITE, blue, v -> openAsk()));
                a.addView(pill("✕", ink, soft, v -> hideBalloon()));
                telPill(b, c[2], ink, soft);
                b.addView(pill("🖥 PC 자비스로도 찾아보기", ink, soft, v -> bookOnPc()));
                rowPc.addView(pill("🧾 왜 막혔는지 기록 보기", ink, soft, v -> {
                    hideBalloon();
                    openLog();
                }));
                break;
            default:
                a.addView(pill("🔊 듣기", ink, soft, v -> speak()));
                a.addView(pill("🎙 이어서 말하기", ink, soft, v -> openAsk()));
                a.addView(pill("✕", ink, soft, v -> hideBalloon()));
        }
        if (a.getChildCount() > 0) rowPc.addView(a);
        if (b.getChildCount() > 0) rowPc.addView(b);
        showBalloon("pc");
        setRing("run".equals(c[0]) ? "run" : "tip");
        taskEndAt = System.currentTimeMillis(); // 결과를 자동 팁이 바로 덮지 않게
        if ("run".equals(c[0])) stepShown();
    }

    private void bookOnPc() {
        CoachBook.Req r = bookReq;
        if (planRunning || r == null) return;
        hideBalloon();
        String t = r.cancel ? (r.cancelWhat.isEmpty() ? "식당" : r.cancelWhat) + " 예약 취소해 줘"
                : (r.area.isEmpty() ? "" : r.area + " 근처 ") + (r.place.isEmpty() ? (r.food.isEmpty() ? "식당" : r.food) + " 추천해서 " : "「" + r.place + "」 ") + CoachBook.when(r) + " 예약해 줘";
        plan.post(() -> {
            CoachLog.start(this, t);
            log("길", "PC 자비스로도 (찰스님이 누름)");
            if (r.cancel) cancelBooking(t);
            else pcStart(CoachPc.RESERVE, t);
        });
    }

    private void pcYes(boolean yes) {
        if (planRunning) return;
        hideBalloon();
        if (!pcPending()) {
            showMessage("🍽 시간이 지났어요", "확인을 기다리는 시간(15분)이 지나 진행하지 않았어요 — 다시 부탁해 주세요.", false);
            return;
        }
        plan.post(() -> runPc(pcKind, yes ? "응" : "아니", yes ? "응" : "아니"));
    }

    private void pcPick(CoachPc.Ask q, String option) {
        hideBalloon();
        new Thread(() -> answerPc(q, option), "coach-pc-answer").start();
    }

    private void stopPc() {
        String id = pcJob;
        hideBalloon();
        if (id.isEmpty()) return;
        new Thread(() -> {
            CoachApi.Res r = CoachApi.post(this, "/api/job/" + id + "/stop", new JSONObject(), 20_000);
            log("PC", "작업 멈추기: " + (r.ok() ? "보냄" : r.code + " " + r.why));
            if (!r.ok()) ui(() -> showMessage("🖥 PC 작업", "멈추라고 알리지 못했어요 (" + r.why + ") — PC에서 직접 멈춰 주세요.", false));
        }, "coach-pc-stop").start();
    }

    // ---------- 1.23 중요 카톡 미리보기 → 1.35 바로바로 (찰스님 "카톡 알림도 중요한 메시지면 바로바로 안내") ----------
    // 말풍선과 따로 뜨는 카드라 일하는 중·물어보는 중에도 바로 보이고, 팁이나 결과와 서로 덮지 않는다.

    private final List<CoachPolicy.KakaoNote> notes = new ArrayList<>(); // 아직 열거나 닫지 않은 중요 카톡 (다섯까지)
    private final java.util.LinkedHashMap<String, Long> noteSeen = new java.util.LinkedHashMap<>();
    private final java.util.LinkedHashMap<String, List<Long>> lately = new java.util.LinkedHashMap<>(); // 1:1 로 연달아 온 때
    private CoachPolicy.KakaoNote noteCur;
    private boolean notesWaiting;
    private LinearLayout noteBar;
    private TextView nTitle, nText, nWhy;
    private WindowManager.LayoutParams noteLp;
    private android.content.BroadcastReceiver unlocked;
    private String analyzePkg = "";
    static final long NOTE_SHOW_MS = 30_000, NOTE_URGENT_MS = 10 * 60_000L;

    /** 카톡 알림 → 보낸 사람·방·글을 꺼내 폰 안에서 중요도를 매긴다. 서버로 보내지 않고, 기록엔 글을 적지 않는다. */
    private void onNotice(AccessibilityEvent e, String pkg) {
        if (!CoachPolicy.isKakao(pkg) || !kakaoAlert(this)) return;
        String who = "", room = "", text = "";
        boolean group = false;
        Object open = null;
        try {
            android.os.Parcelable pd = e.getParcelableData();
            if (pd instanceof android.app.Notification) {
                android.app.Notification n = (android.app.Notification) pd;
                if ((n.flags & android.app.Notification.FLAG_GROUP_SUMMARY) != 0) return; // 묶음 요약은 겹침
                Bundle x = n.extras;
                if (x != null) {
                    who = str(x.getCharSequence(android.app.Notification.EXTRA_TITLE));
                    text = str(x.getCharSequence(android.app.Notification.EXTRA_BIG_TEXT));
                    if (text.isEmpty()) text = str(x.getCharSequence(android.app.Notification.EXTRA_TEXT));
                    room = str(x.getCharSequence(android.app.Notification.EXTRA_SUB_TEXT));
                    String ct = str(x.getCharSequence(android.app.Notification.EXTRA_CONVERSATION_TITLE));
                    if (!ct.isEmpty()) room = ct;
                    group = x.getBoolean("android.isGroupConversation", false) || !room.isEmpty();
                    android.os.Parcelable[] ms = x.getParcelableArray(android.app.Notification.EXTRA_MESSAGES);
                    if (ms != null && ms.length > 0 && ms[ms.length - 1] instanceof Bundle) { // 대화형 알림: 마지막 말
                        Bundle b = (Bundle) ms[ms.length - 1];
                        String t = str(b.getCharSequence("text"));
                        if (!t.isEmpty()) text = t;
                        String sd = str(b.getCharSequence("sender"));
                        if (sd.isEmpty() && android.os.Build.VERSION.SDK_INT >= 28) {
                            Object pp = b.get("sender_person");
                            if (pp instanceof android.app.Person) sd = str(((android.app.Person) pp).getName());
                        }
                        if (!sd.isEmpty() && !sd.equals(who)) {
                            if (group && room.isEmpty()) room = who;
                            who = sd;
                        }
                    }
                }
                open = n.contentIntent;
            }
        } catch (RuntimeException ignored) {
            // 알림을 못 읽음 → 아래 글자로
        }
        if (text.isEmpty() && e.getText() != null) {
            StringBuilder b = new StringBuilder();
            for (CharSequence c : e.getText()) if (c != null) b.append(b.length() == 0 ? "" : " ").append(c);
            text = b.toString();
        }
        String key = who + "|" + room + "|" + text;
        long now = System.currentTimeMillis();
        Long at = noteSeen.get(key);
        if (at != null && now - at < 10 * 60_000L) return; // 같은 알림이 다시 옴 (다른 알림이 쌓이며 갱신)
        noteSeen.put(key, now);
        while (noteSeen.size() > 40) noteSeen.remove(noteSeen.keySet().iterator().next());
        int run = 0;
        if (!group && !who.isEmpty()) { // 3분 안에 연달아 온 말
            List<Long> t = lately.remove(who);
            if (t == null) t = new ArrayList<>();
            t.add(now);
            t.removeIf(x -> now - x > 180_000);
            run = t.size();
            lately.put(who, t);
            while (lately.size() > 30) lately.remove(lately.keySet().iterator().next());
        }
        CoachPolicy.KakaoNote k = CoachPolicy.judgeKakao(who, room, text, group, kakaoList(this, "kakao_vip"), kakaoList(this, "kakao_mute"), run, kakaoLearned(this, group && !room.isEmpty() ? room : who));
        if (k == null) {
            log("카톡", "알림 글이 없음 (카톡 설정의 '메시지 미리보기'가 꺼져 있으면 판단 못 함)");
            return;
        }
        k.at = now;
        k.open = open;
        CoachPolicy.KakaoNote more = null; // 아직 안 보신 중요한 말에 이어서 온 말이면 같이 보여 준다 ('급해' → '○○병원이야')
        for (CoachPolicy.KakaoNote o : notes) if (o.who.equals(k.who) && o.room.equals(k.room) && now - o.at < 5 * 60_000L) more = o;
        boolean join = more != null && !k.why.contains("짧은 반응");
        log("카톡", "알림 " + (k.group ? "단톡" : "1:1") + " · " + k.score + "점 (" + String.join("·", k.why) + ") → " + (join ? "앞 말에 이어서" : k.important ? "바로 알림" : "넘김"));
        if (join) {
            boolean louder = k.urgent() && !more.urgent();
            String all = more.text + "\n" + k.text;
            more.text = all.length() > 500 ? all.substring(all.length() - 500) : all;
            more.at = now;
            more.open = open == null ? more.open : open;
            for (String w : k.why) if (!more.why.contains(w)) more.why.add(w);
            if (louder) more.told = false;
            notes.remove(more);
            notes.add(more);
        } else {
            if (!k.important) return;
            notes.add(k);
            while (notes.size() > 5) notes.remove(0);
        }
        notesWaiting = true;
        main.post(this::showNotes);
    }

    /** 화면이 꺼졌거나 잠금 화면이면 true (대화 글이 남에게 보이지 않게 — 풀면 바로 보여 준다). */
    private boolean away() {
        android.os.PowerManager pm = (android.os.PowerManager) getSystemService(POWER_SERVICE);
        android.app.KeyguardManager km = (android.app.KeyguardManager) getSystemService(KEYGUARD_SERVICE);
        return pm != null && !pm.isInteractive() || km != null && km.isKeyguardLocked();
    }

    /** 화면을 켜거나 잠금을 풀면 그동안 온 중요 카톡을 바로 (시스템 방송이라 다른 앱에 열리지 않는다). */
    private void watchUnlock() {
        if (unlocked != null) return;
        unlocked = new android.content.BroadcastReceiver() {
            @Override
            public void onReceive(Context c, Intent i) {
                if (i != null && Intent.ACTION_SCREEN_OFF.equals(i.getAction())) { // 손동작: 화면이 꺼지면 카메라도
                    if (pointer != null) pointer.close("화면이 꺼짐");
                    return;
                }
                if (notesWaiting) main.postDelayed(CoachService.this::showNotes, 300);
                if (held != null) main.postDelayed(CoachService.this::runHeld, 700); // 1.71
            }
        };
        android.content.IntentFilter f = new android.content.IntentFilter(Intent.ACTION_USER_PRESENT);
        f.addAction(Intent.ACTION_SCREEN_ON);
        if (handBuilt(this)) f.addAction(Intent.ACTION_SCREEN_OFF);
        try {
            registerReceiver(unlocked, f);
        } catch (RuntimeException e) {
            unlocked = null; // 다음 화면 이벤트 때 보여 준다
        }
    }

    private void buildNoteBar() {
        if (noteBar != null) return;
        int ink = Color.rgb(15, 23, 42), gray = Color.rgb(100, 116, 139), soft = Color.rgb(241, 245, 249);
        noteBar = new LinearLayout(this);
        noteBar.setOrientation(LinearLayout.VERTICAL);
        noteBar.setPadding(dp(14), dp(10), dp(14), dp(10));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.rgb(255, 251, 235));
        bg.setCornerRadius(dp(18));
        bg.setStroke(dp(2), CoachPolicy.TIP);
        noteBar.setBackground(bg);
        noteBar.setElevation(dp(10));
        nTitle = new TextView(this);
        nTitle.setTextSize(14);
        nTitle.setTypeface(Typeface.DEFAULT_BOLD);
        nTitle.setTextColor(ink);
        nTitle.setMaxLines(2);
        noteBar.addView(nTitle);
        nText = new TextView(this);
        nText.setTextSize(15);
        nText.setTextColor(ink);
        nText.setMaxLines(6);
        nText.setMovementMethod(new ScrollingMovementMethod());
        nText.setPadding(0, dp(3), 0, dp(2));
        nText.setOnTouchListener((v, e) -> ownHand(e));
        noteBar.addView(nText);
        nWhy = new TextView(this);
        nWhy.setTextSize(11.5f);
        nWhy.setTextColor(gray);
        noteBar.addView(nWhy);
        LinearLayout r = row();
        r.addView(pill("💬 열기", Color.WHITE, Color.rgb(37, 99, 235), v -> openNote()));
        r.addView(pill("🔊 듣기", ink, soft, v -> speakText(nTitle.getText() + ". " + nText.getText())));
        r.addView(pill("✕ 닫기", ink, soft, v -> closeNote()));
        noteBar.addView(r);
        LinearLayout r2 = row();
        r2.addView(pill("⭐ 이 사람 늘 알림", ink, soft, v -> markNote(true)));
        r2.addView(pill("🔕 이 방 알림 끔", ink, soft, v -> markNote(false)));
        noteBar.addView(r2);
        noteBar.setOnTouchListener((v, e) -> {
            if (ownHand(e)) return true;
            main.removeCallbacks(noteHide); // 읽는 중이면 사라지지 않게
            return false;
        });
        noteLp = overlayLp(Math.min(getResources().getDisplayMetrics().widthPixels - dp(20), dp(360)), ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private boolean noteUp() {
        return noteBar != null && noteBar.getParent() != null;
    }

    private final Runnable noteHide = () -> { // 시간이 지나 접힘 — 안 보신 것은 얼굴의 💬 로 남는다
        dropNoteBar();
        refreshRing();
    };

    private void dropNoteBar() {
        main.removeCallbacks(noteHide);
        if (!noteUp()) return;
        try {
            wm.removeView(noteBar);
        } catch (RuntimeException ignored) {
            // 이미 사라짐
        }
    }

    /** 아직 안 보신 중요 카톡을 바로. 화면이 꺼졌거나 잠겨 있으면 풀 때, 쉬는 중이면 급한 것만 (나머지는 쉬기가 끝난 뒤). */
    private void showNotes() {
        if (notes.isEmpty() || face == null || wm == null) {
            notesWaiting = false;
            return;
        }
        CoachPolicy.KakaoNote k = notes.get(notes.size() - 1);
        if (away() || snoozed() && !k.urgent()) {
            notesWaiting = true;
            refreshRing();
            return;
        }
        notesWaiting = false;
        noteCur = k;
        buildNoteBar();
        nTitle.setText((k.urgent() ? "🚨 " : "💬 ") + "중요 카톡 · " + k.who + (k.group && !k.room.isEmpty() && !k.room.equals(k.who) ? " (" + k.room + ")" : ""));
        StringBuilder b = new StringBuilder(k.text.length() > 400 ? "…" + k.text.substring(k.text.length() - 400) : k.text);
        for (int i = notes.size() - 2; i >= 0 && i >= notes.size() - 4; i--) {
            CoachPolicy.KakaoNote o = notes.get(i);
            b.append("\n· ").append(o.who).append(": ").append(CoachPolicy.cut(o.text.replace('\n', ' '), 60));
        }
        nText.setText(b);
        nText.scrollTo(0, 0);
        nWhy.setText("왜: " + String.join("·", k.why) + " — 폰 안에서만 판단해요 (서버로 안 보냄)");
        DisplayMetrics m = getResources().getDisplayMetrics();
        boolean high = balloon != null && balloon.getParent() != null && faceLp != null && faceLp.y <= m.heightPixels / 2; // 말풍선이 위에 있으면 아래에
        noteLp.gravity = (high ? Gravity.BOTTOM : Gravity.TOP) | Gravity.CENTER_HORIZONTAL;
        noteLp.y = high ? dp(120) : dp(104); // 카톡 자체의 위쪽 알림을 덮지 않게 그 아래
        try {
            if (noteUp()) wm.updateViewLayout(noteBar, noteLp);
            else wm.addView(noteBar, noteLp);
        } catch (RuntimeException e) {
            log("카톡", "카드를 띄우지 못함 (" + e.getClass().getSimpleName() + ")");
            return;
        }
        if (!k.told) noteBar.performHapticFeedback(android.os.Build.VERSION.SDK_INT >= 30 ? android.view.HapticFeedbackConstants.CONFIRM : android.view.HapticFeedbackConstants.LONG_PRESS);
        k.told = true;
        main.removeCallbacks(noteHide);
        main.postDelayed(noteHide, k.urgent() ? NOTE_URGENT_MS : NOTE_SHOW_MS);
        refreshRing();
    }

    /** ✕: 다 본 것. 이 사람·방을 거듭 닫기만 하시면 가벼운 말은 덜 알린다 (급한 말은 그래도 알린다). */
    private void closeNote() {
        if (noteCur != null && !noteCur.urgent()) kakaoLearn(this, noteCur.group && !noteCur.room.isEmpty() ? noteCur.room : noteCur.who, -1);
        clearNotes();
    }

    private void clearNotes() {
        notes.clear();
        noteCur = null;
        notesWaiting = false;
        dropNoteBar();
        refreshRing();
    }

    /** 1.24 [📝 이 방 요약]·[💬 요약 + 답장 초안]: 지금 열린 카톡 방을 '이 채팅방 요약해 줘'와 같은 길로 (찰스님이 누른 것 = 직접 시킨 일). */
    private void kakaoSumNow(boolean wantReply) {
        if (planRunning || plan == null) return;
        hideBalloon();
        log("카톡", "막힘 카드에서 " + (wantReply ? "요약 + 답장 초안" : "이 방 요약"));
        plan.post(() -> {
            String said = wantReply ? "이 채팅방 요약해서 답장 초안" : "이 채팅방 요약해 줘";
            begin(said);
            runKakaoReply(said, "", wantReply);
        });
    }

    /** [💬 열기] 그 채팅방 (알림의 열기, 안 되면 카톡 앱). 시킨 일을 하는 중이면 망치지 않게 끝나자마자 연다. */
    private void openNote() {
        main.removeCallbacks(openLater);
        if (planRunning) {
            nWhy.setText("⏳ 하던 일이 끝나면 바로 열어 드릴게요");
            main.removeCallbacks(noteHide);
            main.postDelayed(openLater, 600);
            return;
        }
        if (noteCur != null) kakaoLearn(this, noteCur.group && !noteCur.room.isEmpty() ? noteCur.room : noteCur.who, 3);
        dropNoteBar();
        boolean ok = false;
        if (noteCur != null && noteCur.open instanceof android.app.PendingIntent) {
            try {
                android.app.PendingIntent pi = (android.app.PendingIntent) noteCur.open;
                if (android.os.Build.VERSION.SDK_INT >= 34) {
                    android.app.ActivityOptions o = android.app.ActivityOptions.makeBasic();
                    o.setPendingIntentBackgroundActivityStartMode(android.app.ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED);
                    pi.send(this, 0, null, null, null, null, o.toBundle());
                } else pi.send();
                ok = true;
            } catch (Exception ignored) {
                ok = false;
            }
        }
        if (!ok) {
            Intent i = getPackageManager().getLaunchIntentForPackage(CoachPolicy.KAKAO);
            if (i != null) {
                try {
                    startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                } catch (RuntimeException ignored) {
                    // 열 수 없음
                }
            }
        }
        if (noteCur != null) notes.remove(noteCur); // 나머지는 얼굴의 💬 로 남는다
        noteCur = null;
        refreshRing();
    }

    private final Runnable openLater = this::openNote;

    /** [⭐ 이 사람 늘 알림] / [🔕 이 방 알림 끔] — 폰에만 저장. */
    private void markNote(boolean vip) {
        CoachPolicy.KakaoNote k = noteCur;
        if (k == null) return;
        String name = vip ? k.who : (k.group && !k.room.isEmpty() ? k.room : k.who);
        kakaoListPut(this, vip ? "kakao_vip" : "kakao_mute", name, true);
        log("카톡", vip ? "늘 알림에 더함" : "알림 끔에 더함");
        Toast.makeText(this, vip ? "⭐ '" + name + "'의 카톡은 짧아도 늘 바로 알려 드려요 (코치 화면에서 지울 수 있어요)" : "🔕 '" + name + "' 카톡은 알리지 않아요 (코치 화면에서 지울 수 있어요)", Toast.LENGTH_LONG).show();
        if (vip) nWhy.setText("⭐ 늘 알림에 넣었어요");
        else clearNotes();
    }

    // ---------- 1.35 폰이 스스로 짚어 주는 제안 (판단은 CoachIdea) ----------

    private CoachIdea.Idea ideaUp, lastIdea; // 지금 말풍선에 있는 제안 · 접힌 제안 (얼굴을 누르면 다시)
    private boolean tipUp;       // 말풍선에 있는 것이 제안·팁인지 (결과·물음이 아니라)
    private String tipKind = ""; // 그 종류 — 누르고 닫으신 것을 세려고
    private String ideaPkg = "";
    private long ideaAt, balloonAt;
    private final List<String> toldTips = new ArrayList<>(); // 이미 한 말 (열 개, 폰이 켜져 있는 동안만)
    private List<String> analyzeTexts = new ArrayList<>();

    private Map<String, CoachIdea.Stat> ideaStats() {
        return CoachIdea.stats(prefs(this).getString("idea_stats", ""));
    }

    private void saveIdeas(Map<String, CoachIdea.Stat> m) {
        prefs(this).edit().putString("idea_stats", CoachIdea.json(m)).apply();
    }

    /** 제안을 누르셨는지·닫으셨는지 센다 → 닫으신 종류는 점점 뜸하게. */
    private void reacted(int how) {
        if (!tipUp || tipKind.isEmpty()) return;
        Map<String, CoachIdea.Stat> m = ideaStats();
        CoachIdea.react(m, tipKind, how, System.currentTimeMillis());
        saveIdeas(m);
        tipKind = "";
    }

    private void shown(String kind, String key) {
        Map<String, CoachIdea.Stat> m = ideaStats();
        CoachIdea.react(m, kind, CoachIdea.SHOWN, System.currentTimeMillis());
        if (!key.isEmpty()) CoachIdea.said(m, key, System.currentTimeMillis());
        saveIdeas(m);
        tipKind = kind;
    }

    private List<CoachIdea.Idea> findIdeas(String pkg) {
        boolean home = pkg.equals(homePkg());
        List<CoachMemo.Route> ro = routes(this);
        List<CoachMemo.Spot> sp = spots(this);
        if (!CoachIdea.worth(pkg, label(pkg), home, ro, sp)) return new ArrayList<>();
        return CoachIdea.ideas(pkg, label(pkg), home, cells(appRoot(), new ArrayList<>()), CoachPolicy.fileApp(pkg) ? fileRows() : null, ro, sp, System.currentTimeMillis());
    }

    /** 화면이 멈췄을 때: 폰이 바로 짚어 줄 것이 있으면 보여 주고 true (PC 에 묻지 않는다). */
    private boolean idea(String pkg) {
        long now = System.currentTimeMillis();
        if (pkg.isEmpty() || now - ideaAt < (pkg.equals(ideaPkg) ? 2500 : 0) || CoachPolicy.blockedForWatch(pkg, label(pkg)) || CoachPolicy.messenger(pkg, label(pkg))) return false;
        ideaAt = now;
        ideaPkg = pkg;
        Map<String, CoachIdea.Stat> st = null;
        for (CoachIdea.Idea i : findIdeas(pkg)) {
            if (st == null) st = ideaStats();
            if (!CoachIdea.may(st, i.kind, now) || !CoachIdea.fresh(st, i.key, now)) continue;
            showIdea(i, true);
            return true;
        }
        return false;
    }

    private void showIdea(CoachIdea.Idea i, boolean auto) {
        buildBalloon();
        bTitle.setText(i.title);
        bText.setText(i.text);
        bText.scrollTo(0, 0);
        bAction.setVisibility(View.GONE);
        showBalloon("main");
        tipUp = true;
        ideaUp = lastIdea = i;
        tipShown = null;
        rowDo.setVisibility(planRunning ? View.GONE : View.VISIBLE);
        setRing("tip");
        shown(i.kind, auto ? i.key : "");
        if (!auto) return;
        log("제안", "폰이 짚음 — " + i.kind); // 파일·상품 이름은 적지 않는다
        main.postDelayed(autoHide, TIP_SHOW_MS + 5000);
    }

    private void showTip(CoachPolicy.Tip t, boolean autoShown) {
        buildBalloon();
        bTitle.setText("💡 " + (t.title.isEmpty() ? "팁" : t.title));
        bText.setText(t.tip);
        bText.scrollTo(0, 0);
        bAction.setText(t.action.isEmpty() ? "" : "👉 " + t.action);
        bAction.setVisibility(t.action.isEmpty() ? View.GONE : View.VISIBLE);
        showBalloon("main");
        roomy(t);
        tipUp = true;
        lastIdea = null;
        tipShown = t;
        tipFrom = autoShown ? analyzePkg : "";
        rowDo.setVisibility(t.action.isEmpty() || planRunning ? View.GONE : View.VISIBLE);
        if (autoShown) main.postDelayed(autoHide, TIP_SHOW_MS);
    }

    private String tipFrom; // 1.51 스스로 뜬 팁이 나온 앱 (직접 부르신 답이면 빈 글)

    /** 1.51 스스로 뜬 말풍선을 ✕ 로 닫으심 → 그 종류를 PC 에 알린다 (앱 이름·종류만, 한 번만, 시간이 지나 사라진 것은 아님). */
    private void closedTip() {
        CoachPolicy.Tip t = tipShown;
        String from = tipFrom;
        if (!tipUp || ideaUp != null || t == null || t.kind.isEmpty() || from == null || from.isEmpty()) return;
        tipFrom = "";
        try {
            JSONObject b = new JSONObject().put("package", from).put("kind", t.kind).put("closed", true);
            net.execute(() -> {
                CoachApi.Res r = CoachApi.post(this, "/api/mobile_coach/feedback", b, 10_000);
                log("제안", "✕ 닫으심 (" + t.kind + ") → PC 에 알림" + (r.ok() ? "" : " 안 됨 " + r.code));
            });
        } catch (Exception ignored) {
            // 못 알려도 다시 하지 않는다
        }
    }

    /** 1.51 긴 글(번역)은 자리가 되는 만큼 크게, 그래도 넘치면 밀어서 끝까지 볼 수 있다고 알린다. */
    private void roomy(CoachPolicy.Tip t) {
        int need = CoachPolicy.lines(t.tip);
        if (need <= 8 || faceLp == null) return;
        int h = getResources().getDisplayMetrics().heightPixels;
        int space = faceLp.y > h / 2 ? faceLp.y : h - faceLp.y - dp(56);
        int max = clamp((space - dp(230)) / dp(20), 8, 16);
        bText.setMaxLines(max);
        if (need <= max) return;
        bAction.setText((t.action.isEmpty() ? "" : "👉 " + t.action + "\n") + "↕ 글을 위로 밀면 끝까지 보여요");
        bAction.setVisibility(View.VISIBLE);
    }

    private void showMessage(String title, String text, boolean autoHideIt) {
        buildBalloon();
        bTitle.setText(title);
        bText.setText(text);
        bText.scrollTo(0, 0);
        bAction.setVisibility(View.GONE);
        showBalloon("main");
        if (autoHideIt) main.postDelayed(autoHide, TIP_SHOW_MS);
    }

    private void showRunning(String text) {
        buildBalloon();
        bTitle.setText("🎙 시키는 중");
        bText.setText(text);
        bAction.setVisibility(View.GONE);
        if (quiet && planRunning) return; // 1.68 내리는 동안에는 얼굴만
        showBalloon(planRunning ? "run" : "main");
    }

    private void showConfirm(String text, boolean kakao) {
        buildBalloon();
        String[] look = confirmLook; // 1.25 예약 확인·예약 취소 확인
        bTitle.setText(look != null ? look[0] : kakao ? "💬 카톡 보내기 확인" : "⚠ 확인이 필요해요");
        bText.setText(text);
        bText.scrollTo(0, 0);
        bAction.setText("직접 누르실 때만 실행해요 (90초 지나면 취소)");
        bAction.setVisibility(View.VISIBLE);
        bAllow.setText(look != null ? look[1] : kakao ? "보내기 승인" : "실행 허용");
        setRing("tip");
        confirmAt = System.currentTimeMillis();
        showBalloon("confirm");
    }

    private void removeOverlay() {
        if (floating != null) floating.close();
        if (pointer != null) pointer.close("");
        if (roll != null) roll.close("코치가 꺼짐");
        main.removeCallbacks(autoHide);
        main.removeCallbacks(settle);
        main.removeCallbacks(noteHide);
        noWhisper();
        small = false;
        for (View v : new View[]{noteBar, balloon, face}) {
            if (v != null && v.getParent() != null) {
                try {
                    wm.removeView(v);
                } catch (RuntimeException ignored) {
                    // 이미 사라짐
                }
            }
        }
        noteBar = null;
        balloon = null;
        face = null;
    }

    // ---------- 단추 ----------

    private void snooze() {
        prefs(this).edit().putLong("snooze_until", System.currentTimeMillis() + SNOOZE_MS).apply();
        hideBalloon();
        setRing("rest");
        main.postDelayed(() -> {
            refreshRing();
            if (notesWaiting) showNotes();
        }, SNOOZE_MS + 1000);
    }

    // ---------- 1.14 배우기 ----------

    /** 시키기 말이 배우기 말이면 처리하고 true (plan 스레드에서). */
    private boolean learnGoal(String text) {
        if (teaching) {
            if (CoachPolicy.teachCancel(text)) ui(this::cancelTeach);
            else if (CoachPolicy.teachEnd(text)) ui(this::finishTeach);
            else ui(() -> showTeach(true));
            return true;
        }
        if (CoachPolicy.learnList(text)) {
            ui(() -> {
                try {
                    startActivity(new Intent(this, CoachSettingsActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            .putExtra(CoachSettingsActivity.EXTRA_LEARNED, true));
                } catch (RuntimeException ignored) {
                    // 화면을 못 엶
                }
                showMessage("📘 배운 것", learnedSummary(), false);
            });
            afterTask(text, "📘 배운 것 보여 줌");
            return true;
        }
        String goal = CoachPolicy.teachStart(text);
        if (goal != null) {
            if (goal.isEmpty() && System.currentTimeMillis() - stuckAt < 10 * 60_000L) goal = stuckHeard.isEmpty() ? stuckGoal : stuckHeard;
            if (goal.isEmpty()) {
                String m = "무엇을 보여 주실지 같이 말씀해 주세요 — 예: '가르쳐 줄게 내 파일에서 중복 파일 지우기'";
                ui(() -> showMessage("👀 보여 주기", m, false));
                afterTask(text, m);
                return true;
            }
            final String g = goal;
            ui(() -> startTeach(g));
            return true;
        }
        String tip = CoachPolicy.learnTip(text);
        if (tip != null) {
            String msg;
            if (tip.isEmpty()) {
                msg = "무엇을 기억할까요? '기억해, 내 파일에서 삭제는 파일을 길게 누르면 나와'처럼 말해 주세요. "
                        + "직접 보여 주시려면 '가르쳐 줄게 ○○'라고 하신 뒤 해 보여 주세요.";
            } else {
                String[] app = CoachPolicy.mentionedApp(tip, apps());
                String pkg = app != null ? app[0] : (System.currentTimeMillis() - stuckAt < STUCK_FRESH_MS ? stuckPkg : "");
                String lb = app != null ? app[1] : (pkg.isEmpty() ? "" : label(pkg));
                addTip(this, pkg, lb, tip);
                msg = "📘 기억했어요" + (lb.isEmpty() ? " (모든 앱)" : " (" + lb + ")") + ": " + tip
                        + "\n다음에 시킬 때 PC 자비스 계획에 참고로 같이 보내요. 지우려면 '배운 거 보여 줘'.";
            }
            final String m = msg;
            ui(() -> showMessage("📘 배우기", m, false));
            afterTask(text, m);
            return true;
        }
        // 같이 대화하며 배우기: 막힌 뒤 3분 안의 설명 → 그걸 참고해 다시 (되면 그 앱의 요령으로 기억)
        if (System.currentTimeMillis() - stuckAt < STUCK_FRESH_MS && !stuckGoal.isEmpty() && CoachPolicy.looksLikeHint(text)
                && !CoachTalk.core(text).isEmpty() && CoachPolicy.fileCleanup(stuckHeard) == null // 1.31 '있다니까 다시 봐'는 설명이 아니라 다시 하라는 말, 파일 정리는 폰 안 정리로 이어서
                && CoachPolicy.photoCleanup(text) == null && CoachPolicy.kakaoReply(text, aliases(this)) == null) {
            CoachPolicy.Command cmd = new CoachPolicy.Command();
            cmd.goal = CoachPolicy.retryGoal(stuckGoal, text);
            cmd.explicit = true;
            cmd.heard = stuckHeard + " " + text;
            pendingHint = CoachPolicy.cut(text, CoachPolicy.TIP_MAX);
            extraHint = "방금 찰스님이 알려 준 방법: " + text;
            stuckAt = 0;
            ui(() -> showRunning("📘 알려 주신 대로 다시 해 볼게요…"));
            beginMore(text);
            runCommand(cmd);
            return true;
        }
        return false;
    }

    private String learnedSummary() {
        List<CoachPolicy.Tip2> t = tips(this);
        List<CoachPolicy.Recipe> r = recipes(this);
        List<CoachMemo.Spot> sp = spots(this);
        List<CoachMemo.Route> ro = routes(this);
        if (t.isEmpty() && r.isEmpty() && sp.isEmpty() && ro.isEmpty()) return "아직 배운 게 없어요. 시킨 일이 되면 저절로 기억하고, '기억해 …'로 알려 주시거나 막혔을 때 [👀 보여 줄게요]로 보여 주셔도 돼요.";
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < sp.size() && i < 8; i++) b.append("🍽 ").append(sp.get(i).line()).append('\n');
        for (int i = 0; i < ro.size() && i < 8; i++) b.append("⚡ “").append(CoachPolicy.cut(ro.get(i).said, 40)).append("”").append(ro.get(i).used > 0 ? " · " + ro.get(i).used + "번 바로 함" : "").append('\n');
        if (ro.size() > 8) b.append("⚡ … 그 밖에 ").append(ro.size() - 8).append("가지\n");
        for (CoachPolicy.Recipe x : r) b.append("👀 ").append(x.goal).append(" (").append(x.steps.size()).append("단계)\n");
        for (CoachPolicy.Tip2 x : t) b.append("📝 ").append(x.label.isEmpty() ? "" : "[" + x.label + "] ").append(x.text).append('\n');
        b.append("자비스 코치 앱 → 📘 배운 것에서 지울 수 있어요.");
        return b.toString();
    }

    /** 막혀서 끝났을 때: 결과 + 말로 알려 주기·보여 주기 (main 스레드에서). */
    private void showStuck(String end) {
        buildBalloon();
        bTitle.setText("🤔 여기서 막혔어요");
        bText.setText(end + "\n\n어떻게 하는지 말로 알려 주시면(예: '파일을 길게 누르면 아래에 삭제가 나와') 그걸 참고해 다시 해 볼게요. "
                + "[👀 보여 줄게요]를 누르고 직접 해 보여 주시면 누른 곳을 배워 두고 다음엔 제가 할게요.");
        bText.scrollTo(0, 0);
        bAction.setVisibility(View.GONE);
        showBalloon("offer");
    }

    /** 보여 주기 시작 (main 스레드에서): 누른 곳을 받기 시작하고, 말풍선은 잠깐 뒤 접는다. */
    private void startTeach(String goal) {
        CoachLog.start(this, "👀 보여 주기 시작: " + goal);
        if (planRunning || goal == null || goal.trim().isEmpty()) return;
        endTalk();
        teaching = true;
        teachGoal = CoachPolicy.cut(goal.trim(), CoachPolicy.GOAL_MAX);
        teachCmd = new CoachPolicy.Command();
        teachCmd.goal = teachGoal;
        teachCmd.heard = teachGoal;
        teachCmd.explicit = true;
        synchronized (teachSteps) {
            teachSteps.clear();
        }
        teachLastAt = 0;
        teachWeb = webApp();
        dropSeen();
        main.post(teachLook);
        setEvents(events() | TEACH_CLICKS);
        main.removeCallbacks(teachTimeout);
        main.postDelayed(teachTimeout, TEACH_MAX_MS);
        showTeach(true);
    }

    private String teachWeb = ""; // 1.36 인터넷 페이지로 된 앱 이름 (기록 12:53:59: 캐치테이블에서 22초 동안 보여 주셨는데 0단계 — 이런 화면은 누른 곳을 알려 주지 않는 때가 있다)

    /** 지금 화면이 인터넷 페이지로 되어 있으면 그 앱 이름, 아니면 "". */
    private String webApp() {
        AccessibilityNodeInfo root = appRoot();
        if (root == null) return "";
        ArrayDeque<AccessibilityNodeInfo> q = new ArrayDeque<>();
        q.add(root);
        for (int i = 0; !q.isEmpty() && i < 300; i++) {
            AccessibilityNodeInfo n = q.poll();
            if (!n.isVisibleToUser()) continue;
            if (str(n.getClassName()).endsWith("WebView")) {
                String p = str(root.getPackageName()), l = label(p);
                return l.isEmpty() ? p : l;
            }
            kids(q, n);
        }
        return "";
    }

    private final ArrayDeque<Object[]> teachSeen = new ArrayDeque<>(); // 1.53 보여 주기 중 본 단추들 {본 때, 단추 목록} (폰의 메모리에만, 끝나면 버림)

    /** 1.53 (기록 00:09:37) 누르면 글이 바뀌는 단추('팔로우' → '요청됨')는 누른 뒤에야 알려 온다 → 누르기 전의 글을 미리 봐 둔다. */
    private boolean teachDue;

    private final Runnable teachLook = () -> {
        teachDue = false;
        if (!teaching) return;
        List<String[]> l = buttons();
        if (l == null) return;
        synchronized (teachSeen) {
            teachSeen.addLast(new Object[]{android.os.SystemClock.uptimeMillis(), l});
            while (teachSeen.size() > 4) teachSeen.removeFirst();
        }
    };

    /** 지금 화면의 누를 수 있는 단추들 {글, 이름, 왼, 위, 오른, 아래}. 보호 앱이면 null. */
    private List<String[]> buttons() {
        AccessibilityNodeInfo root = appRoot();
        if (root == null || CoachPolicy.blockedForWatch(str(root.getPackageName()), label(str(root.getPackageName())))) return null;
        List<String[]> l = new ArrayList<>();
        ArrayDeque<AccessibilityNodeInfo> q = new ArrayDeque<>();
        q.add(root);
        Rect r = new Rect();
        for (int i = 0; !q.isEmpty() && i < 500; i++) {
            AccessibilityNodeInfo n = q.poll();
            if (!n.isVisibleToUser()) continue;
            if (n.isClickable() && !n.isEditable() && !n.isPassword()) {
                String s = str(n.getText()).trim();
                if (s.isEmpty()) s = str(n.getContentDescription()).trim();
                if (s.isEmpty()) s = texts(n).trim();
                n.getBoundsInScreen(r);
                if (!s.isEmpty()) l.add(new String[]{s, CoachPolicy.shortId(str(n.getViewIdResourceName())), "" + r.left, "" + r.top, "" + r.right, "" + r.bottom});
            }
            kids(q, n);
        }
        return l;
    }

    private void dropSeen() {
        main.removeCallbacks(teachLook);
        teachDue = false;
        synchronized (teachSeen) {
            teachSeen.clear();
        }
    }

    /** 그때(누른 때)보다 먼저 본 것 가운데 가장 나중 것에서, 그 단추의 누르기 전 글. */
    @SuppressWarnings("unchecked")
    private String teachBefore(Rect r, String id, String now, long at) {
        List<String[]> l = null;
        synchronized (teachSeen) {
            for (Object[] x : teachSeen) if ((Long) x[0] <= at) l = (List<String[]>) x[1];
        }
        String was = l == null ? "" : CoachPolicy.labelBefore(l, now, id, r.left, r.top, r.right, r.bottom);
        if (was.isEmpty()) return "";
        List<String[]> is = buttons();
        return is != null && CoachPolicy.stood(l, is, r.centerX(), r.centerY()) ? was : "";
    }

    private final Runnable teachTimeout = () -> {
        if (teaching) finishTeach();
    };

    private void setEvents(int types) {
        try {
            AccessibilityServiceInfo info = getServiceInfo();
            if (info != null && on(this)) {
                info.eventTypes = types;
                setServiceInfo(info);
            }
        } catch (RuntimeException ignored) {
            // 연결 중
        }
    }

    private void showTeach(boolean fold) {
        if (face != null && ring != null) {
            ring.setStroke(dp(3), CoachPolicy.THINK);
            badge.setText("👀");
            badge.setVisibility(View.VISIBLE);
        }
        buildBalloon();
        bTitle.setText("👀 보고 있어요: " + teachGoal);
        StringBuilder b = new StringBuilder();
        synchronized (teachSteps) {
            for (int i = 0; i < teachSteps.size(); i++) b.append(i + 1).append(") ").append(CoachPolicy.stepLabel(teachSteps.get(i))).append('\n');
        }
        bText.setText(b.length() == 0 ? "직접 해 보여 주세요 (앱 열기부터). 누른 버튼 이름만 적어요 — 입력하는 글자·비밀번호·금융 앱은 적지 않아요.\n"
                + (CoachPolicy.bulkSocial(teachGoal) ? "그 목록까지 가는 길을 배워요 — 팔로우 단추는 배우지 않아요.\n" : "") + CoachPolicy.teachWebNote(teachWeb) + "다 하시면 얼굴을 눌러 [✅ 다 했어요]." : b + "다 하시면 얼굴을 눌러 [✅ 다 했어요].");
        bText.scrollTo(0, 0);
        bAction.setVisibility(View.GONE);
        showBalloon("teach");
        if (fold) main.postDelayed(autoHide, 5000);
    }

    /** 보여 주기 중 찰스님이 누른 것 하나 (main 스레드 — 접근성 이벤트). */
    private void recordStep(AccessibilityEvent e, String pkg, boolean longClick) {
        AccessibilityNodeInfo src = null;
        try {
            src = e.getSource();
        } catch (RuntimeException ignored) {
            // 노드 없음
        }
        StringBuilder t = new StringBuilder();
        if (e.getText() != null) for (CharSequence x : e.getText()) if (x != null) t.append(t.length() == 0 ? "" : " ").append(x);
        String text = t.toString();
        String desc = e.getContentDescription() == null ? "" : e.getContentDescription().toString();
        String id = "", after = "";
        boolean pw = e.isPassword();
        if (src != null) {
            try {
                if (src.getViewIdResourceName() != null) id = src.getViewIdResourceName();
                pw = pw || src.isPassword();
                if (text.isEmpty() && desc.isEmpty()) text = texts(src).trim();
                Rect at = new Rect();
                src.getBoundsInScreen(at);
                String was = pw || src.isEditable() ? "" : teachBefore(at, id, text.isEmpty() ? desc : text, e.getEventTime());
                if (!was.isEmpty()) {
                    after = text.isEmpty() ? desc : text;
                    text = was;
                    desc = "";
                }
            } catch (RuntimeException ignored) {
                // 사라짐
            }
        }
        String lb = label(pkg);
        if (teachCmd != null && CoachPolicy.blockedForControl(pkg, lb, teachCmd)) return; // 금융·인증 앱, 이름을 말하지 않은 대화 앱
        CoachPolicy.Step st = CoachPolicy.step(longClick, pkg, lb, text, desc, id, pw, getPackageName(), homePkg());
        if (st == null) {
            log("보여주기", "적지 않음: " + (lb.isEmpty() ? pkg : lb) + (pw ? " (비밀번호 칸)" : " (홈·보호 앱이거나 누른 곳에 글자가 없음)"));
            return;
        }
        st.after = CoachPolicy.cut(CoachPolicy.clean(after, pw), 60);
        long now = System.currentTimeMillis();
        synchronized (teachSteps) {
            if (!teachSteps.isEmpty()) {
                CoachPolicy.Step last = teachSteps.get(teachSteps.size() - 1);
                if (now - teachLastAt < 500 && last.target().equals(st.target()) && last.pkg.equals(st.pkg)) {
                    if (longClick) last.type = "long_click"; // 길게 누르면 누름·길게 누름이 같이 올 때가 있다
                    return;
                }
            }
            if (teachSteps.size() >= CoachPolicy.RECIPE_MAX_STEPS) return;
            teachSteps.add(st);
            teachLastAt = now;
        }
        log("보여주기", teachSteps.size() + ") " + CoachPolicy.stepLabel(st) + (st.after.isEmpty() ? "" : " (누른 뒤 '" + st.after + "')") + " · " + (lb.isEmpty() ? pkg : lb));
        Toast.makeText(this, "👀 " + teachSteps.size() + ") " + CoachPolicy.stepLabel(st), Toast.LENGTH_SHORT).show();
    }

    private String homeCache;

    private String homePkg() {
        if (homeCache != null) return homeCache;
        String h = "";
        try {
            ResolveInfo ri = getPackageManager().resolveActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
                    PackageManager.MATCH_DEFAULT_ONLY);
            if (ri != null && ri.activityInfo != null) h = ri.activityInfo.packageName;
        } catch (RuntimeException ignored) {
            // 모름
        }
        homeCache = h;
        return h;
    }

    /** [✅ 다 했어요] — 적은 것을 '방법'으로 저장 (main 스레드에서). */
    private void finishTeach() {
        if (!teaching) return;
        teaching = false;
        main.removeCallbacks(teachTimeout);
        setEvents(events());
        dropSeen();
        List<CoachPolicy.Step> got;
        synchronized (teachSteps) {
            got = new ArrayList<>(teachSteps);
            teachSteps.clear();
        }
        refreshRing();
        StringBuilder lg = new StringBuilder();
        for (CoachPolicy.Step st : got) lg.append(lg.length() == 0 ? "" : " → ").append(CoachPolicy.stepLabel(st));
        log("보여주기", "끝 '" + teachGoal + "': " + got.size() + "단계 " + lg);
        if (got.isEmpty()) {
            String web = teachWeb.isEmpty() ? webApp() : teachWeb;
            if (!web.isEmpty()) { // 1.36 말로 알려 주시면 그대로 해 보고 기억한다 (looksLikeHint 길)
                stuckGoal = stuckHeard = teachGoal;
                stuckPkg = currentPkg();
                stuckLabel = label(stuckPkg);
                stuckAt = System.currentTimeMillis();
            }
            showMessage("👀 보여 주기", web.isEmpty() ? "누른 곳을 하나도 못 봤어요 (홈 화면·금융 앱·비밀번호 칸은 적지 않아요). 다시 하시려면 '가르쳐 줄게 ○○'." : CoachPolicy.teachWebEnd(web), false);
            return;
        }
        taughtAt = System.currentTimeMillis();
        final boolean way = CoachPolicy.bulkSocial(got);
        if (way) { // 1.54 (기록 08:57:19~24 프로필 → 팔로워 → 그 계정 → 팔로워 목록) 가는 길은 배운다
            got = CoachPolicy.way(got);
            log("보여주기", "팔로우를 여러 번 누르는 부분은 빼고 가는 길 " + got.size() + "단계만 배움");
            if (got.isEmpty()) {
                stuckAt = 0;
                showMessage("🙏 팔로우 단추는 배우지 않아요", CoachPolicy.SOCIAL_NO + "\n그 목록까지 가는 길은 배울 수 있어요 — 인스타그램 첫 화면부터 보여 주세요.", false);
                return;
            }
        }
        CoachPolicy.Recipe r = new CoachPolicy.Recipe();
        r.goal = teachGoal;
        r.pkg = got.get(0).pkg;
        r.label = got.get(0).label;
        r.at = System.currentTimeMillis();
        r.steps.addAll(got);
        r.way = way;
        List<CoachPolicy.Recipe> all = recipes(this);
        for (int i = all.size() - 1; i >= 0; i--) if (CoachPolicy.similar(all.get(i).goal, r.goal) >= 0.95) all.remove(i); // 같은 일은 새로 배운 것으로
        all.add(r);
        saveRecipes(this, all);
        stuckAt = 0;
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < got.size(); i++) b.append(i + 1).append(") ").append(CoachPolicy.stepLabel(got.get(i))).append('\n');
        if (way) {
            showMessage("📘 가는 길을 배웠어요: " + teachGoal, b + "'" + teachGoal + "'라고 하시면 여기까지 열어 드릴게요. " + CoachPolicy.WAY_ONLY, false);
            return;
        }
        showMessage("📘 배웠어요: " + teachGoal, b + "다음에 비슷하게 시키시면 이대로 따라 할게요. 삭제·보내기 같은 버튼은 그때도 확인을 받아요. "
                + "지우려면 '배운 거 보여 줘'.\n시키실 때: '" + teachGoal + "' 또는 '방금 보여 준 대로 해 줘'", false);
    }

    private void cancelTeach() {
        if (!teaching) return;
        log("보여주기", "취소");
        teaching = false;
        main.removeCallbacks(teachTimeout);
        setEvents(events());
        dropSeen();
        synchronized (teachSteps) {
            teachSteps.clear();
        }
        refreshRing();
        showMessage("👀 보여 주기", "배우기를 그만뒀어요 — 아무것도 저장하지 않았어요.", true);
    }

    /** 배운 방법대로 따라 하기 (plan 스레드에서). 못 찾는 단계부터는 PC 자비스 계획(그 방법을 참고로)으로 이어 간다. */
    private void runRecipe(CoachPolicy.Recipe r, String heard) {
        if (CoachPolicy.bulkSocial(r.steps)) { // 1.53
            log("끝", "팔로우·좋아요를 여러 번 누르는 방법 → 따라 하지 않음");
            task = null;
            ui(() -> showMessage("🙏 이건 대신하지 않아요", CoachPolicy.SOCIAL_NO + "\n배운 것에서 지우시려면 '배운 거 보여 줘'.", false));
            return;
        }
        CoachPolicy.Command cmd = new CoachPolicy.Command();
        cmd.goal = heard;
        cmd.heard = heard;
        cmd.explicit = true;
        planRunning = true;
        planStop = false;
        String end = null;
        boolean handOver = false;
        try {
            ui(() -> {
                setRing("run");
                showRunning("📘 배운 방법대로: " + r.goal);
            });
            for (int i = 0; i < r.steps.size() && end == null; i++) {
                CoachPolicy.Step st = r.steps.get(i);
                if (planStop) {
                    end = "■ 멈췄어요.";
                    break;
                }
                String fg = currentPkg();
                if (!st.pkg.equals(fg)) {
                    for (int k = 0; i > 0 && k < 8 && !st.pkg.equals(fg); k++) { // 앞 단계로 화면이 넘어가는 중일 수 있다
                        if (!sleep(250)) break;
                        fg = currentPkg();
                    }
                    if (!st.pkg.equals(fg) && (i == 0 || !r.steps.get(i - 1).pkg.equals(st.pkg))) {
                        Intent li = getPackageManager().getLaunchIntentForPackage(st.pkg);
                        if (li != null) {
                            try {
                                startActivity(li.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                            } catch (RuntimeException ignored) {
                                // 못 엶
                            }
                            arrive(st.pkg, 350, 4000);
                        }
                    }
                }
                if (CoachPolicy.blockedForControl(st.pkg, st.label, cmd)) {
                    end = "🔒 '" + (st.label.isEmpty() ? st.pkg : st.label) + "'은(는) 보호하는 앱이라 멈췄어요.";
                    break;
                }
                final int no = i + 1;
                progress("📘 " + no + "/" + r.steps.size() + " " + CoachPolicy.stepLabel(st));
                AccessibilityNodeInfo n = findStep(st);
                log("배운", no + "/" + r.steps.size() + " " + CoachPolicy.stepLabel(st) + (n == null ? r.way ? " → 화면에 없음 (여기까지)" : " → 화면에 없음 (PC 계획으로)" : " → 찾음"));
                if (n == null && r.way) { // PC 가 이어서 팔로우를 누르지 않게 여기서 끝낸다
                    end = "여기까지 열었어요 — 다음에 누를 '" + CoachPolicy.cut(st.target(), 40) + "'이(가) 화면에 없어요. 직접 눌러 이어 가 주세요.";
                    break;
                }
                if (n == null) {
                    handOver = true;
                    progress("📘 " + no + "번째('" + st.target() + "')는 지금 화면에 없어요 — PC 자비스와 이어서 할게요.");
                    break;
                }
                Rect rc = new Rect();
                n.getBoundsInScreen(rc);
                String own = r.way ? rowText(n, rc) : null; // 1.54 그 계정 줄 안의 '메시지 보내기' 단추는 누르지 않으므로 묻지 않는다
                if (own != null ? CoachPolicy.danger(own) : CoachPolicy.danger(st.text, st.desc, st.id, texts(n))) {
                    CoachPolicy.Action a = new CoachPolicy.Action();
                    a.type = st.type;
                    a.targetText = st.target();
                    if (!confirm(CoachPolicy.confirmText(cmd, a), false)) {
                        end = "취소했어요 — 누르지 않았어요.";
                        break;
                    }
                }
                String was = lookNowText();
                if (!press(n, rc.centerX(), rc.centerY(), "long_click".equals(st.type))) {
                    handOver = !r.way;
                    if (r.way) end = "여기까지 열었어요 — '" + CoachPolicy.cut(st.target(), 40) + "'이(가) 안 눌려요. 직접 눌러 이어 가 주세요.";
                    break;
                }
                until(was, 80, 1200); // 1.35 정해진 시간을 쉬지 않고 화면이 바뀌는 대로
                if (planStop) end = "■ 멈췄어요.";
            }
            if (end == null && handOver) {
                extraHint = r.hint();
                end = loop(cmd);
                extraHint = null;
            }
            if (end == null && r.way) end = "✅ 배운 길로 여기까지 열었어요 (" + r.steps.size() + "단계). " + CoachPolicy.WAY_ONLY;
            if (end == null) end = "✅ 배운 방법('" + r.goal + "')대로 했어요 — 결과를 확인해 주세요.";
        } catch (RuntimeException e) {
            log("오류", CoachPolicy.errWhere(e));
            end = "⚠ 멈췄어요 (" + e.getClass().getSimpleName() + ")";
        } finally {
            planRunning = false;
            runCmd = null;
            extraHint = null;
        }
        final String fin = end;
        log("끝", fin);
        final boolean stuckNow = CoachPolicy.stuck(fin);
        if (stuckNow) {
            stuckGoal = heard;
            stuckHeard = heard;
            stuckPkg = lastPkg.isEmpty() ? r.pkg : lastPkg;
            stuckLabel = lastLabel.isEmpty() ? r.label : lastLabel;
            stuckAt = System.currentTimeMillis();
        }
        ui(() -> {
            refreshRing();
            if (stuckNow) showStuck(fin);
            else showMessage(fin.startsWith("✅") ? "✅ 끝났어요" : "시키기", fin, false);
        });
        afterTask(heard, fin);
    }

    private String currentPkg() {
        AccessibilityNodeInfo root = appRoot();
        return root == null || root.getPackageName() == null ? "" : root.getPackageName().toString();
    }

    /** 배운 단계의 버튼 찾기: 이름(id)+글자 → 글자 → 설명 → 글자 일부. 없으면 아래로 세 번까지 넘겨 본다. */
    private AccessibilityNodeInfo findStep(CoachPolicy.Step st) {
        for (int pass = 0; pass < 4; pass++) {
            AccessibilityNodeInfo n = findStepOnce(st);
            for (long t0 = System.currentTimeMillis(), quiet = pass == 0 ? 1500 : 0; n == null && !planStop && System.currentTimeMillis() - t0 < quiet; n = findStepOnce(st)) if (!sleep(POLL_MS)) return null; // 아직 뜨는 중일 수 있다
            if (n != null || planStop) return n;
            if (pass < 3) {
                String was = lookNowText();
                scroll("down");
                if (!until(was, 60, 700) && planStop) return null;
            }
        }
        return null;
    }

    private AccessibilityNodeInfo findStepOnce(CoachPolicy.Step st) {
        AccessibilityNodeInfo root = appRoot();
        if (root == null || root.getPackageName() == null || !st.pkg.contentEquals(root.getPackageName())) return null;
        try {
            if (!st.id.isEmpty()) {
                AccessibilityNodeInfo any = null;
                for (AccessibilityNodeInfo n : root.findAccessibilityNodeInfosByViewId(st.pkg + ":id/" + st.id)) {
                    if (!n.isVisibleToUser()) continue;
                    String tx = texts(n);
                    if (!st.text.isEmpty() && tx.contains(st.text)) return n;
                    if (!st.desc.isEmpty() && tx.contains(st.desc)) return n;
                    if (any == null) any = n;
                }
                if (any != null && st.text.isEmpty() && st.desc.isEmpty()) return any;
            }
            for (String q : new String[]{st.text, st.desc}) {
                if (q.isEmpty()) continue;
                AccessibilityNodeInfo loose = null;
                for (AccessibilityNodeInfo n : root.findAccessibilityNodeInfosByText(q)) {
                    if (!n.isVisibleToUser() || n.isPassword()) continue;
                    if (q.contentEquals(str(n.getText())) || q.contentEquals(str(n.getContentDescription()))) return n;
                    if (loose == null) loose = n;
                }
                if (loose != null) return loose;
            }
            return findLike(root, st.target());
        } catch (RuntimeException ignored) {
            // 화면이 바뀌는 중
        }
        return null;
    }

    /** 1.54 글이 똑같지 않아도 같은 단추: 수만 바뀐 '152 팔로워', 여러 글을 이어 적은 줄. 하나뿐일 때만. */
    private AccessibilityNodeInfo findLike(AccessibilityNodeInfo root, String was) {
        AccessibilityNodeInfo hit = null;
        ArrayDeque<AccessibilityNodeInfo> q = new ArrayDeque<>();
        q.add(root);
        for (int i = 0; !q.isEmpty() && i < 600; i++) {
            AccessibilityNodeInfo n = q.poll();
            if (n.isClickable() && n.isVisibleToUser() && !n.isPassword() && !n.isEditable()) {
                String s = said(n, false);
                if (CoachPolicy.sameCount(was, str(n.getText())) || CoachPolicy.sameCount(was, str(n.getContentDescription())) || CoachPolicy.sameCount(was, s) || CoachPolicy.sameRow(was, s)) {
                    if (hit != null) return null;
                    hit = n;
                    continue; // 그 안의 칸은 같은 것
                }
            }
            kids(q, n);
        }
        return hit;
    }

    /** 그 칸과 안쪽의 글만 이어 적는다 (이름(id)은 빼고). mine 이면 안에 따로 누르는 단추의 글은 뺀다. */
    private static String said(AccessibilityNodeInfo n, boolean mine) {
        StringBuilder b = new StringBuilder();
        ArrayDeque<AccessibilityNodeInfo> q = new ArrayDeque<>();
        q.add(n);
        for (int k = 0; !q.isEmpty() && k < 24; k++) {
            AccessibilityNodeInfo x = q.poll();
            if (mine && x != n && x.isClickable()) continue;
            if (x.getText() != null) b.append(' ').append(x.getText());
            if (x.getContentDescription() != null) b.append(' ').append(x.getContentDescription());
            kids(q, x);
        }
        return b.toString().trim();
    }

    /** 1.54 안에 다른 단추가 든 줄이면 그 단추들을 뺀 글. 줄이 아니거나 누를 자리(가운데)에 그 단추가 있으면 null (= 하던 대로 모두 본다). */
    private static String rowText(AccessibilityNodeInfo n, Rect r) {
        if (!n.isClickable()) return null;
        boolean inner = false;
        ArrayDeque<AccessibilityNodeInfo> q = new ArrayDeque<>();
        q.add(n);
        Rect b = new Rect();
        for (int k = 0; !q.isEmpty() && k < 24; k++) {
            AccessibilityNodeInfo x = q.poll();
            if (x != n && x.isClickable()) {
                x.getBoundsInScreen(b);
                if (b.contains(r.centerX(), r.centerY())) return null;
                inner = true;
            }
            kids(q, x);
        }
        return inner ? said(n, true) : null;
    }

    /**
     * 1.18 자식 노드를 줄에 넣기 — 화면이 바뀌는 중엔 getChild 가 null 을 주는데 ArrayDeque 는 null 을 받지 않아 NullPointerException 으로 멈췄다
     * (찰스님 기록: 413개 훑고 지울 것 6개를 정한 뒤 위로 올라가며 고르다 24초 만에 '⚠ 멈췄어요 (NullPointerException)').
     */
    private static void kids(ArrayDeque<AccessibilityNodeInfo> q, AccessibilityNodeInfo n) {
        int c;
        try {
            c = n.getChildCount();
        } catch (RuntimeException e) {
            return;
        }
        for (int i = 0; i < c; i++) {
            AccessibilityNodeInfo k;
            try {
                k = n.getChild(i);
            } catch (RuntimeException e) {
                k = null;
            }
            if (k != null) q.add(k);
        }
    }

    /** 1.16 기록 한 줄 (폰 안에만 — 🧾 기록 보기). */
    private void log(String tag, String msg) {
        CoachLog.add(this, tag, msg);
    }

    // ---------- 1.15 팁 → 해 주기 · 학습시키기 · 파일 정리 끝까지 ----------

    /** 팁의 [▶ 이대로 해 줘]: 팁이 말한 할 일을 지금 화면에서 시킨다 (찰스님이 누른 것 = 직접 시킨 일). */
    private void doTip() {
        CoachPolicy.Tip t = tipShown;
        CoachIdea.Idea i = ideaUp;
        if (planRunning || t == null && i == null) return;
        reacted(CoachIdea.DONE);
        if (i != null) { // 1.35 폰이 짚은 일: 찰스님이 누르신 것이라 직접 시키신 말로
            lastIdea = null;
            hideBalloon();
            showRunning("▶ " + CoachPolicy.cut(i.say, 80));
            plan.post(() -> {
                if (!i.pc) {
                    runGoal(i.say);
                    return;
                }
                CoachLog.start(this, i.say);
                begin(i.say);
                startPc(CoachPc.ASK, i.say);
            });
            return;
        }
        String g = CoachPolicy.cut(t.action.isEmpty() ? t.title : t.action, CoachPolicy.GOAL_MAX);
        if (g.isEmpty()) return;
        hideBalloon();
        showRunning("▶ " + g);
        plan.post(() -> runGoal(g, true)); // 1.25 화면을 보고 만든 팁 글로는 PC 맡기기(예약·취소)를 시작하지 않는다
    }

    /** 1.17 🧾 기록 보기 (코치 화면의 기록 쪽). */
    private void openLog() {
        hideBalloon();
        try {
            startActivity(new Intent(this, CoachSettingsActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    .putExtra(CoachSettingsActivity.EXTRA_LOG, true));
        } catch (RuntimeException e) {
            Toast.makeText(this, "기록 창을 열 수 없어요", Toast.LENGTH_SHORT).show();
        }
    }

    /** 📘 학습시키기: 지금부터 할 일을 적으면(말해도 됨) 보여 주기를 시작한다. */
    private void openTeachAsk() {
        if (planRunning) return;
        hideBalloon();
        Intent i = new Intent(this, CoachAskActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION)
                .putExtra(CoachAskActivity.EXTRA_TEACH, true);
        try {
            startActivity(i);
        } catch (RuntimeException e) {
            Toast.makeText(this, "학습시키기 창을 열 수 없어요", Toast.LENGTH_SHORT).show();
        }
    }

    /** 학습시키기 창·코치 화면에서: 지금부터 할 일 → 보여 주기 시작. 코치가 꺼져 있으면 false. */
    static boolean teach(Context c, String goal) {
        CoachService s = instance;
        if (s == null || !on(c) || goal == null || goal.trim().isEmpty()) return false;
        final String g = goal.trim();
        s.main.postDelayed(() -> {
            if (s.planRunning) s.showMessage("📘 학습시키기", "지금 하던 일이 끝난 뒤에 다시 눌러 주세요.", false);
            else s.startTeach(g);
        }, 700); // 창이 닫히고 원래 앱이 앞에 오기를 기다린다
        return true;
    }

    /** 지금 앱 창에 보이는 글자 (최대 1500 노드 — 폰 안에서만). */
    private List<String> screenTexts() {
        return textsOf(appRoot());
    }

    private static List<String> textsOf(AccessibilityNodeInfo root) {
        List<String> out = new ArrayList<>();
        if (root == null) return out;
        ArrayDeque<AccessibilityNodeInfo> q = new ArrayDeque<>();
        q.add(root);
        int seen = 0;
        while (!q.isEmpty() && seen++ < 1500) {
            AccessibilityNodeInfo n = q.poll();
            if (n == null || !n.isVisibleToUser()) continue;
            if (n.getText() != null && n.getText().length() > 0 && !n.isPassword()) out.add(n.getText().toString());
            kids(q, n);
        }
        return out;
    }

    /** 지금 화면의 파일 줄: 이름(확장자 있는 글자)과 같은 줄의 크기. */
    private List<CoachPolicy.FileRow> fileRows() {
        List<CoachPolicy.FileRow> out = new ArrayList<>();
        AccessibilityNodeInfo root = appRoot();
        if (root == null || root.getPackageName() == null || getPackageName().contentEquals(root.getPackageName())) return out;
        ArrayDeque<AccessibilityNodeInfo> q = new ArrayDeque<>();
        q.add(root);
        int seen = 0;
        while (!q.isEmpty() && seen++ < 1500) {
            AccessibilityNodeInfo n = q.poll();
            if (n == null || !n.isVisibleToUser()) continue;
            CharSequence t = n.getText();
            if (t != null && !n.isEditable() && CoachPolicy.fileName(t.toString())) {
                AccessibilityNodeInfo row = n;
                while (row != null && !row.isClickable()) row = row.getParent();
                out.add(new CoachPolicy.FileRow(t.toString(), row == null ? "" : CoachPolicy.sizeOf(texts(row))));
            }
            kids(q, n);
        }
        return out;
    }

    /** 이름이 꼭 같은 파일의 줄(누를 수 있는 조상). */
    private AccessibilityNodeInfo rowOf(String name) {
        AccessibilityNodeInfo root = appRoot();
        if (root == null) return null;
        try {
            for (AccessibilityNodeInfo n : root.findAccessibilityNodeInfosByText(name)) {
                if (!n.isVisibleToUser() || !name.equals(CoachPolicy.normName(str(n.getText())))) continue;
                AccessibilityNodeInfo row = n;
                while (row != null && !row.isClickable() && !row.isLongClickable()) row = row.getParent();
                return row == null ? n : row;
            }
        } catch (RuntimeException ignored) {
            // 화면이 바뀌는 중
        }
        return null;
    }

    /** 줄 안의 체크 칸 상태 (없으면 null). */
    private static Boolean checkedOf(AccessibilityNodeInfo row) {
        ArrayDeque<AccessibilityNodeInfo> q = new ArrayDeque<>();
        q.add(row);
        int k = 0;
        while (!q.isEmpty() && k++ < 25) {
            AccessibilityNodeInfo x = q.poll();
            if (x == null) continue;
            if (x.isCheckable()) return x.isChecked();
            kids(q, x);
        }
        return null;
    }

    /** 고르는 화면인지: 체크 칸이 보이거나 '항목 선택'·'N개 선택' 글자. */
    private boolean selectMode() {
        if (CoachPolicy.selectTitle(screenTexts())) return true;
        AccessibilityNodeInfo root = appRoot();
        if (root == null) return false;
        ArrayDeque<AccessibilityNodeInfo> q = new ArrayDeque<>();
        q.add(root);
        int seen = 0;
        while (!q.isEmpty() && seen++ < 800) {
            AccessibilityNodeInfo n = q.poll();
            if (n == null || !n.isVisibleToUser()) continue;
            if (n.isCheckable() && CoachPolicy.lowerCls(n.getClassName()).contains("checkbox")) return true;
            kids(q, n);
        }
        return false;
    }

    /** 글자가 꼭 같은 보이는 버튼 (앞의 글자부터). */
    private AccessibilityNodeInfo findButton(String... words) {
        AccessibilityNodeInfo root = appRoot();
        if (root == null) return null;
        for (String w : words) {
            try {
                for (AccessibilityNodeInfo n : root.findAccessibilityNodeInfosByText(w)) {
                    if (!n.isVisibleToUser()) continue;
                    if (!w.contentEquals(str(n.getText()).trim()) && !w.contentEquals(str(n.getContentDescription()).trim())) continue;
                    AccessibilityNodeInfo b = n;
                    while (b != null && !b.isClickable()) b = b.getParent();
                    if (b != null) return b;
                }
            } catch (RuntimeException ignored) {
                // 못 찾음
            }
        }
        return null;
    }

    private String namesSig() {
        return sig(rowNames());
    }

    static final int SCAN_PAGES = 260; // 1.40 건너뛰지 않게 겹쳐 넘기므로 150 → 260. 1.18 찰스님 다운로드 목록은 60쪽(413개)으로도 끝에 닿지 않았다
    private String lastScroll = "";

    /** 맨 위까지 올린다 (움직이지 않을 때까지, 최대 60쪽). 올린 쪽 수. */
    private int scrollTop() {
        int n = 0;
        while (n < SCAN_PAGES && !planStop && scrollList(false)) n++;
        return n;
    }

    /** 파일 이름이 들어 있는 목록 (이름 글자의 넘길 수 있는 조상) — 위의 '전체·AJ GA HUB…' 칩 줄이나 바깥 틀이 아니라. */
    private AccessibilityNodeInfo fileListNode() {
        AccessibilityNodeInfo root = appRoot();
        if (root == null) return null;
        ArrayDeque<AccessibilityNodeInfo> q = new ArrayDeque<>();
        q.add(root);
        int seen = 0;
        while (!q.isEmpty() && seen++ < 1500) {
            AccessibilityNodeInfo n = q.poll();
            if (n == null || !n.isVisibleToUser()) continue;
            CharSequence t = n.getText();
            if (t != null && !n.isEditable() && CoachPolicy.fileName(t.toString())) {
                for (AccessibilityNodeInfo p = n.getParent(); p != null; p = p.getParent()) if (p.isScrollable()) return p;
                return null;
            }
            kids(q, n);
        }
        return null;
    }

    /**
     * 1.16 파일 목록 한 쪽 넘기기 (찰스님 캡처: '파일 7개 확인' = 화면에 보이는 수 — 예전 scroll() 은 가장 큰 넘길 거리에 '넘겨'만 보내고
     * 움직였는지 보지 않았다). 목록 자체에 넘기기 → 이름이 안 바뀌면 그 목록 안에서 손가락으로 밀기. 움직였으면 true.
     */
    private boolean scrollList(boolean down) {
        return scrollList(down, false);
    }

    /**
     * 1.40 (기록 17:18~17:22, 파일 678개: 훑는 데 3분, 고르기는 '위로 안 넘어감' 6번에 0개): 위쪽 큰 제목 줄이 접히고 펴지는 폴더에서는 '목록 넘기기'가 제목 줄만 움직이고,
     * 화면의 1/4 자리에서 밀면 펴진 제목 줄을 미는 셈이었다 → 파일 줄이 보이는 자리에서만 밀고, 끝에서 잠깐 멈춰 미끄러지지 않게 한다(빠뜨리는 파일이 없게).
     * 잘 안 듣는 방법은 두 번 겪으면 뒤로 미룬다. far = 아직 멀어서 미끄러져도 됨.
     */
    private boolean scrollList(boolean down, boolean far) {
        List<String> was = rowNames();
        String before = sig(was);
        final boolean fingerFirst = listWay <= -2;
        for (int k = 0; k < 2 && !planStop; k++) {
            boolean finger = k == 0 == fingerFirst;
            if (finger) {
                dragList(down, hardUp % 2 == 0 ? 0.92f : 0.6f, 320, !far, hardUp);
                if (!rowsMoved(before, 700, far)) continue;
                lastScroll = "손가락 밀기";
            } else {
                AccessibilityNodeInfo list = fileListNode();
                if (list == null) continue;
                try {
                    list.performAction(down ? AccessibilityNodeInfo.ACTION_SCROLL_FORWARD : AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD);
                } catch (RuntimeException ignored) {
                    // 손가락으로
                }
                boolean ok = rowsMoved(before, listWay < 0 ? 450 : 900, far);
                int fresh = 0;
                if (ok) for (String n : rowNames()) if (!was.contains(n)) fresh++;
                listWay = fresh >= 3 ? 1 : Math.max(-2, Math.min(0, listWay) - 1); // 조금만 움직이면 못 믿을 방법
                if (!ok) continue;
                lastScroll = "목록 넘기기";
            }
            hardUp = 0;
            return true;
        }
        freshen(); // 1.37 화면 읽기의 보관분이 옛것일 수 있다
        boolean moved = !planStop && !before.equals(sig(rowNames()));
        if (!moved && hardUp >= 2 && !planStop) moved = scrollAny(down, before);
        hardUp = moved ? 0 : hardUp + 1;
        lastScroll = moved ? "늦게 보임" : "안 움직임(끝)";
        return moved;
    }

    private int listWay; // 1.40 '목록 넘기기'가 이 폴더에서 듣는지: 1 잘 됨, 0 모름, -1 한 번 안 됨, -2 안 됨(손가락 먼저)
    private int hardUp;  // 1.40 이어서 안 넘어간 횟수 (미는 자리를 바꿔 본다)

    /** 1.40 화면의 넘길 수 있는 것 모두에 넘기기를 부탁해 본다. */
    private boolean scrollAny(boolean down, String before) {
        AccessibilityNodeInfo root = appRoot();
        if (root == null) return false;
        ArrayDeque<AccessibilityNodeInfo> q = new ArrayDeque<>();
        q.add(root);
        int seen = 0, tried = 0;
        while (!q.isEmpty() && seen++ < 1500 && tried < 4 && !planStop) {
            AccessibilityNodeInfo n = q.poll();
            if (n == null || !n.isVisibleToUser()) continue;
            String c = str(n.getClassName());
            if (n.isScrollable() || c.contains("RecyclerView") || c.contains("ListView") || c.contains("GridView")) {
                tried++;
                try {
                    n.performAction(down ? AccessibilityNodeInfo.ACTION_SCROLL_FORWARD : AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD);
                } catch (RuntimeException ignored) {
                    // 다음 것
                }
                if (rowsMoved(before, 450, false)) return true;
            }
            kids(q, n);
        }
        return false;
    }

    private List<String> rowNames() {
        List<String> l = new ArrayList<>();
        for (CoachPolicy.FileRow r : fileRows()) l.add(r.name);
        return l;
    }

    private static String sig(List<String> names) {
        StringBuilder b = new StringBuilder();
        for (String n : names) b.append(n).append('|');
        return b.toString();
    }

    /** 보이는 파일이 바뀌었는지 (바뀌면 바로, quick 이 아니면 멈출 때까지 기다린다). */
    private boolean rowsMoved(String before, long ms, boolean quick) {
        long end = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < end) {
            if (!sleep(110)) return false;
            String now = namesSig();
            if (now.isEmpty() || now.equals(before)) continue;
            for (int k = 0; k < 6 && !quick; k++) {
                if (!sleep(110)) return true;
                String again = namesSig();
                if (again.equals(now)) break;
                now = again;
            }
            return true;
        }
        return false;
    }

    /** 1.40 파일 이름이 보이는 자리: 맨 위 이름 가운데 ~ 맨 아래 이름 가운데 (제목 줄·아래 단추줄이 아니라 목록 위라는 것이 확실한 곳). 없으면 빈 칸. */
    private Rect rowsBox() {
        Rect box = new Rect(), r = new Rect();
        AccessibilityNodeInfo root = appRoot();
        if (root == null) return box;
        ArrayDeque<AccessibilityNodeInfo> q = new ArrayDeque<>();
        q.add(root);
        int seen = 0, rows = 0, top = Integer.MAX_VALUE, bottom = 0, left = Integer.MAX_VALUE, right = 0;
        while (!q.isEmpty() && seen++ < 1500) {
            AccessibilityNodeInfo n = q.poll();
            if (n == null || !n.isVisibleToUser()) continue;
            CharSequence t = n.getText();
            if (t != null && !n.isEditable() && CoachPolicy.fileName(t.toString())) {
                n.getBoundsInScreen(r);
                if (r.height() > 0) {
                    rows++;
                    top = Math.min(top, r.centerY());
                    bottom = Math.max(bottom, r.centerY());
                    left = Math.min(left, r.left);
                    right = Math.max(right, r.right);
                }
            }
            kids(q, n);
        }
        if (rows > 1) box.set(left, top, right, bottom);
        return box;
    }

    /** 목록 안을 손가락으로 조금 민다 (part = 보이는 줄들 높이의 몇 배만큼). */
    private void dragList(boolean down, float part, int ms) {
        dragList(down, part, ms, true, 0);
    }

    /** hold = 끝에서 잠깐 멈춰(옆으로만 꼼지락) 미끄러지지 않게. way = 안 넘어갈 때 바꿔 보는 자리·빠르기. */
    private void dragList(boolean down, float part, int ms, boolean hold, int way) {
        DisplayMetrics m = getResources().getDisplayMetrics();
        Rect r = rowsBox();
        if (r.height() < dp(120) || r.width() < dp(60)) { // 줄이 거의 안 보임 → 넘길 목록의 자리
            AccessibilityNodeInfo list = fileListNode();
            if (list != null) list.getBoundsInScreen(r);
            if (r.height() < dp(160) || r.width() < dp(120)) r.set(0, (int) (m.heightPixels * 0.30f), m.widthPixels, (int) (m.heightPixels * 0.92f));
            r.inset(0, (int) (r.height() * 0.12f));
        }
        float at = way % 3 == 1 ? 0.2f : way % 3 == 2 ? 0.85f : 0.5f, y0 = r.top + r.height() * (down ? 0.5f + part / 2 : 0.5f - part / 2);
        for (float o : new float[]{at, 0.5f, 0.2f, 0.85f}) { // 1.41 말풍선에 안 가린 자리로 민다 (기다리지 않아도 되고, 미는 동안에도 ■ 멈추기가 눌린다)
            float ox = r.left + r.width() * o;
            if (covers(0, ox, y0) || covers(1, ox, y0) || covers(2, ox, y0)) continue;
            at = o;
            break;
        }
        float x = r.left + r.width() * at, a = r.top + r.height() * (0.5f + part / 2), b = r.top + r.height() * (0.5f - part / 2);
        if (way >= 2) ms *= 2; // 천천히도
        Path p = new Path();
        p.moveTo(x, down ? a : b);
        p.lineTo(x, down ? b : a);
        float len = Math.abs(a - b);
        if (hold && len > 0) {
            float side = dp(24), rest = len / ms * 150; // 손가락 빠르기는 늘 같으므로, 옆으로 이만큼 오가면 0.15초
            int n = Math.max(3, Math.min(60, (int) Math.ceil(rest / side)));
            for (int i = 1; i <= n; i++) p.lineTo(i % 2 == 1 ? x + side : x, down ? b : a);
            ms = (int) (ms * (len + n * side) / len);
        }
        gesture(new GestureDescription.Builder().addStroke(new GestureDescription.StrokeDescription(p, 0, ms)).build(), x, down ? a : b);
    }

    /**
     * 1.40 위로 도저히 안 넘어갈 때 마지막 방법: 폴더를 나갔다 다시 열면 맨 위부터 보인다. 고른 것이 없을 때만.
     * 뒤로 간 화면에 아까 그 폴더 이름(제목 줄에 있던 글)과 꼭 같은 칸이 있을 때만 누른다.
     */
    private boolean reopenFolder() {
        if (planStop || selectMode()) return false;
        List<String> was = rowNames();
        Rect box = rowsBox(), r = new Rect();
        if (was.isEmpty() || box.isEmpty()) return false;
        java.util.LinkedHashSet<String> heads = new java.util.LinkedHashSet<>();
        List<AccessibilityNodeInfo> refs = new ArrayList<>();
        for (CoachStep.Cell c : cells(appRoot(), refs)) {
            String h = CoachPolicy.normName(c.text);
            if (c.b < box.top && h.length() >= 2 && h.length() <= 40 && !CoachPolicy.fileName(h) && !h.matches("내 ?파일|내장 ?(저장 ?공간|메모리)|SD ?카드|홈|전체|이름|날짜|크기|종류|검색|필수 항목|뒤로.*|상위 메뉴.*|옵션 더보기|목록|그리드.*")) heads.add(h);
        }
        if (heads.isEmpty()) return false;
        performGlobalAction(GLOBAL_ACTION_BACK);
        rowsMoved(sig(was), 1200, false);
        if (planStop || sig(was).equals(namesSig())) return false;
        for (String h : heads) {
            AccessibilityNodeInfo b = findButton(h);
            if (b == null || !h.equals(CoachPolicy.normName(texts(b).trim())) && !texts(b).startsWith(h)) continue;
            b.getBoundsInScreen(r);
            if (!press(b, r.centerX(), r.centerY(), false)) continue;
            for (int w = 0; w < 12 && rowNames().isEmpty(); w++) if (!sleep(250)) return false;
            boolean ok = !rowNames().isEmpty();
            log("파일", "위로 안 넘어가서 폴더 '" + CoachPolicy.cut(h, 20) + "'를 다시 열어 맨 위부터 " + (ok ? "찾음" : "보려 했는데 목록이 안 보임"));
            return ok;
        }
        log("파일", "폴더를 다시 열려다 그 이름을 못 찾음");
        return false;
    }

    /** 목록이 그쪽으로 더 넘어갈 수 있다고 하는지. */
    private boolean canScroll(boolean down) {
        AccessibilityNodeInfo list = fileListNode();
        if (list == null) return false;
        try {
            list.refresh();
            return list.getActionList().contains(down ? AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD : AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD);
        } catch (RuntimeException e) {
            return false;
        }
    }

    /**
     * 1.15 파일 정리 끝까지: 파일 목록 화면이 아니면 null(계획이 그 화면으로 데려간다). 목록이면 이름·크기만 폰 안에서 읽어 지울 것을 정하고
     * 고르기 → 개수 확인 → 확인 카드 → 삭제 → 휴지통으로 이동. 끝 글을 돌려준다 (삭제 버튼을 못 찾으면 목표를 바꾸고 null).
     */
    private String fileCleanup(CoachPolicy.Command cmd) {
        closeMenu(); // 1.27 앞에서 뜬 파일 메뉴가 목록을 덮고 있으면 먼저 닫는다
        menuSeen = false;
        if (fileRows().isEmpty()) {
            log("파일", "아직 파일 목록 화면이 아님 → PC 계획으로 그 화면까지");
            return null;
        }
        cmd.fileTried = true;
        boolean wasSelect = selectMode();
        if (wasSelect) { // 1.30 전에 고르다 만 화면이면 뒤로 한 번으로 모두 풀고 시작 (안 보이는 곳에 골라 둔 것이 같이 지워지지 않게)
            java.util.Set<String> was = new java.util.HashSet<>();
            for (CoachPolicy.FileRow r : fileRows()) was.add(r.name);
            performGlobalAction(GLOBAL_ACTION_BACK);
            if (!sleep(700)) return "■ 멈췄어요.";
            wasSelect = selectMode();
            log("파일", "전에 고르던 화면 → 뒤로로 " + (wasSelect ? "안 풀림" : "풂"));
            boolean still = false;
            for (CoachPolicy.FileRow r : fileRows()) still |= was.contains(r.name);
            if (!still) return "⚠ 고르던 것을 풀다가 폴더 화면이 닫혔어요 — 폴더를 다시 연 뒤 시켜 주세요. 지운 것은 없어요.";
            if (wasSelect && cmd.fileHere) return "⚠ 전에 고르던 파일이 풀리지 않아 멈췄어요 — 위의 '취소'를 누른 뒤 다시 시켜 주세요. 지운 것은 없어요.";
        }
        if (cmd.fileHere) return cleanHere(cmd);
        progress("🔎 파일 목록을 맨 위부터 훑는 중… (이름·크기만, 폰 안에서)");
        listWay = hardUp = 0;
        log("파일", "목록 시작: 고르는 화면 " + wasSelect + " · 넘길 목록 " + (fileListNode() != null ? "찾음" : "못 찾음(손가락으로 밂)"));
        int up = scrollTop();
        log("파일", "맨 위로 " + up + "쪽 올림");
        Map<String, CoachPolicy.FileRow> all = new java.util.LinkedHashMap<>();
        java.util.LinkedHashSet<String> stale = new java.util.LinkedHashSet<>(); // 1.27 전에 골라 둔 채 남은 것 — 카드에 없는 파일이 같이 지워지지 않게 푼다
        boolean moved = false;
        int pages = 0, exact = 0;
        for (int page = 0; page < SCAN_PAGES; page++) {
            int before = all.size();
            List<CoachPolicy.FileRow> vis = fileRows();
            if (page > 0 && !vis.isEmpty() && !anyIn(vis, all) && !(exact >= 2 && "목록 넘기기".equals(lastScroll))) { // 1.40 앞 화면과 겹치는 줄이 없으면 건너뛴 파일이 있을 수 있다 → 조금 되돌아가 확인
                List<CoachPolicy.FileRow> far = vis;
                java.util.Set<String> ahead = new java.util.HashSet<>(), gap = new java.util.HashSet<>();
                for (CoachPolicy.FileRow r : far) ahead.add(r.name);
                for (int b = 0; b < 5 && !vis.isEmpty() && !planStop && !anyIn(vis, all); b++) {
                    String at = namesSig();
                    dragList(false, 0.5f, 260);
                    if (!rowsMoved(at, 600, false)) break;
                    vis = fileRows();
                    for (CoachPolicy.FileRow r : vis) if (!ahead.contains(r.name) && !all.containsKey(r.name)) gap.add(r.name);
                }
                if (gap.isEmpty()) { // 꼭 한 화면씩 넘어간 것 — 두 번 확인하면 그 방법은 믿는다
                    if ("목록 넘기기".equals(lastScroll)) exact++;
                } else {
                    if ("목록 넘기기".equals(lastScroll)) listWay = -2;
                    log("파일", "쪽 " + (page + 1) + ": 겹치는 줄 없이 넘어가 " + gap.size() + "개를 건너뛸 뻔함 → 되돌아가 읽음");
                }
            }
            for (CoachPolicy.FileRow r : vis) all.putIfAbsent(r.name, r);
            if (wasSelect) stale.addAll(checkedNames());
            pages = page + 1;
            if (planStop) return "■ 멈췄어요.";
            boolean ok = scrollList(true);
            if (!ok && !planStop && canScroll(true)) { // 1.30 한 번 안 넘어갔다고 끝으로 보지 않는다
                sleep(500);
                ok = scrollList(true);
            }
            int fresh = all.size() - before;
            if (page < 2 || page % 10 == 9 || !ok || fresh == 0 || !"목록 넘기기".equals(lastScroll)) // 기록은 10쪽마다 + 이상할 때만
                log("파일", "쪽 " + pages + ": 보이는 파일 " + vis.size() + " · 새 " + fresh + " (모두 " + all.size() + ") · 넘김 " + lastScroll);
            if (!ok) break; // 끝까지 왔거나 넘길 수 없음
            moved = true;
            if (page % 4 == 3) progress("🔎 훑는 중… " + all.size() + "개 (" + pages + "쪽)");
        }
        for (CoachPolicy.FileRow r : fileRows()) all.putIfAbsent(r.name, r);
        List<List<String>> tk = cmd.fileVer != null ? CoachPolicy.versionTargets(new ArrayList<>(all.values()), cmd.fileVer)
                : saidTargets(cmd, new ArrayList<>(all.values()));
        if (CoachTalk.spare(tk, cmd.fileSkip) > 0) log("파일", "남기라고 한 것 " + cmd.fileSkip + " 은 지울 것에서 뺌");
        List<String> del = tk.get(0), keep = tk.get(1);
        log("파일", (pages >= SCAN_PAGES ? "훑기 한도(" + SCAN_PAGES + "쪽)에서 멈춤" : "다 훑음") + ": " + pages + "쪽 · 파일 " + all.size() + "개 · 지울 것 " + del + " · 남길 것 " + keep);
        if (del.isEmpty() && cmd.fileVer != null) { // 말한 버전을 이름에서 못 찾음 → 전처럼 계획으로
            log("파일", "말한 버전을 목록에서 못 찾음 → PC 계획으로");
            scrollTop();
            return null;
        }
        if (del.isEmpty()) {
            localNote = CoachPolicy.cleanupSeen(new ArrayList<>(all.values()), moved);
            return "✅ 지울 옛 버전·복사본이 없어요 (파일 " + all.size() + "개 확인)." + cmd.fileNote;
        }
        return askAndTrash(cmd, new ArrayList<>(all.keySet()), del, keep, stale, false);
    }

    /** 1.34 말한 종류의 파일에서만 고른다 ('중복된 apk파일'이면 PDF·동영상 복사본은 그대로 두고, 카드에 그렇게 적는다). */
    private List<List<String>> saidTargets(CoachPolicy.Command cmd, List<CoachPolicy.FileRow> rows) {
        List<List<String>> tk = CoachPolicy.cleanupTargets(CoachPolicy.ofKind(rows, cmd.fileSaid), cmd.fileOld, cmd.fileCopies, cmd.fileNoPhotos, cmd.fileApk);
        String kind = CoachPolicy.fileKinds(cmd.fileSaid)[2];
        cmd.fileNote = "";
        if (!kind.isEmpty()) {
            int more = 0;
            for (String x : CoachPolicy.cleanupTargets(rows, cmd.fileOld, cmd.fileCopies, cmd.fileNoPhotos, false).get(0)) if (!tk.get(0).contains(x)) more++;
            cmd.fileNote = more == 0 ? "" : "\n\nℹ " + kind + " 파일만 골랐어요. 다른 종류의 중복 파일 " + more + "개는 그대로 둬요.";
            log("파일", "말한 종류만: " + kind + " (다른 종류의 중복 " + more + "개는 그대로)");
        }
        return tk;
    }

    /** 1.30 '지금 보이는 화면'만: 넘기지 않고 보이는 파일에서 찾는다. 없으면 폴더 전체를 볼지 묻는다. */
    private String cleanHere(CoachPolicy.Command cmd) {
        List<CoachPolicy.FileRow> vis = fileRows();
        List<List<String>> tk = cmd.fileVer != null ? CoachPolicy.versionTargets(vis, cmd.fileVer)
                : saidTargets(cmd, vis);
        if (CoachTalk.spare(tk, cmd.fileSkip) > 0) log("파일", "남기라고 한 것 " + cmd.fileSkip + " 은 지울 것에서 뺌");
        List<String> order = new ArrayList<>();
        for (CoachPolicy.FileRow r : vis) order.add(r.name);
        log("파일", "지금 보이는 화면만: 파일 " + vis.size() + "개 · 지울 것 " + tk.get(0) + " · 남길 것 " + tk.get(1));
        if (!tk.get(0).isEmpty()) return askAndTrash(cmd, order, tk.get(0), tk.get(1), new java.util.LinkedHashSet<>(), true);
        boolean yes;
        confirmLook = new String[]{"📂 폴더 전체를 볼까요?", "전체에서 찾기"};
        try {
            yes = confirm("지금 보이는 파일 " + vis.size() + "개 중에는 " + (cmd.fileVer != null ? "말씀하신 버전의" : "버전만 다르거나 똑같은") + " 파일이 없어요.\n이 폴더 전체를 훑어서 찾아볼까요? (파일이 많으면 1분쯤, 지우기 전에 다시 여쭤봐요)", false);
        } finally {
            confirmLook = null;
        }
        if (planStop) return "■ 멈췄어요.";
        if (!yes) return "✅ 보이는 화면에는 중복된 파일이 없어요 (파일 " + vis.size() + "개 확인). 지운 것은 없어요.";
        cmd.fileHere = false;
        return fileCleanup(cmd);
    }

    /**
     * 1.30 (찰스님 "버전 숫자만 다르면 그런 것도 찾아서 삭제하냐고 물어봐야지") 찾은 것을 먼저 보여 주고 묻는다 → 허락받은 것만 고르기 → 삭제 → 휴지통 확인.
     * 전에는 다 고른 뒤에야 물어서, 고르다 막히면 찾은 것을 보여 주지도 못했다.
     */
    private static boolean anyIn(List<CoachPolicy.FileRow> vis, Map<String, CoachPolicy.FileRow> all) {
        for (CoachPolicy.FileRow r : vis) if (all.containsKey(r.name)) return true;
        return false;
    }

    private String askAndTrash(CoachPolicy.Command cmd, List<String> order, List<String> del, List<String> keep, java.util.Set<String> stale, boolean here) {
        boolean yes;
        confirmLook = new String[]{"🗑 이 파일들을 지울까요?", "휴지통으로 옮기기"};
        try {
            yes = confirm(CoachPolicy.cleanupAsk(del, keep, here, cmd.fileVer != null) + cmd.fileNote, false);
        } finally {
            confirmLook = null;
        }
        if (planStop) return "■ 멈췄어요 — 지운 것은 없어요.";
        if (!yes) {
            log("파일", "묻는 카드에서 취소");
            return "그대로 뒀어요 — 지운 것은 없어요.";
        }
        log("파일", "허락받음: " + del.size() + "개");
        return trashAll(cmd, order, del, keep, stale);
    }

    /** 1.33 허락받은 파일을 남는 것이 없을 때까지 고르고 옮긴다. */
    private String trashAll(CoachPolicy.Command cmd, List<String> order, List<String> del, List<String> keep, java.util.Set<String> stale) {
        Trash t = new Trash(del);
        String fin = "";
        for (int round = 1; round <= 8 && !t.rest.isEmpty(); round++) { // 1.33 (기록 07:59 '2개 옮김, 28개는 못 고름') 허락받은 것이 남았으면 다시 시키실 필요 없이 이어서
            int had = t.rest.size();
            if (round > 1) log("파일", round + "번째: 남은 " + had + "개를 이어서 (허락받은 것)");
            progress("🗂 " + had + "개 고르는 중…" + (t.moved.isEmpty() ? "" : " (" + t.moved.size() + "개는 옮김)"));
            fin = trashRound(cmd, order, t, keep, stale);
            if (t.plan) return null;
            if (fin == null || !fin.startsWith("✅")) {
                if (fin == null && !planStop) continue; // 고른 것을 풀고 다시
                break;
            }
            if (t.rest.size() >= had || planStop) break;
        }
        if (fin == null) fin = planStop ? "■ 멈췄어요 — 지운 것은 없어요." : "";
        if (t.moved.isEmpty()) return fin.isEmpty() ? "⚠ 지울 파일을 화면에서 고르지 못했어요 — 지운 것은 없어요. 🧾 기록 보기에서 어디서 막혔는지 볼 수 있어요." : fin;
        if (t.rest.isEmpty()) {
            localNote = null; // 앞 번의 '못 고른 파일'은 지웠다
            if (!keep.isEmpty()) localNote = "남김: " + String.join(", ", keep.subList(0, Math.min(4, keep.size()))) + (keep.size() > 4 ? " 외 " + (keep.size() - 4) + "개" : "");
            return fin.startsWith("✅") ? CoachPolicy.trashResult(t.moved.size(), t.seen, false) : fin;
        }
        localNote = "못 옮긴 파일: " + String.join(", ", t.rest.subList(0, Math.min(5, t.rest.size()))) + (t.rest.size() > 5 ? " 외 " + (t.rest.size() - 5) + "개" : "");
        return CoachPolicy.trashPartly(t.moved.size(), del.size(), planStop ? "■" : fin.startsWith("✅") ? "" : fin);
    }

    /** 1.33 한 번 허락받은 삭제의 진행. plan = 삭제 단추를 몰라 계획에 넘김, redo = 개수가 안 맞아 한 번 다시 고름. */
    private static final class Trash {
        final List<String> rest, moved = new ArrayList<>();
        int seen;
        boolean plan, redo;

        Trash(List<String> del) {
            rest = new ArrayList<>(del);
        }
    }

    /** 한 번 고르고 지우기: "✅…" = 고른 것을 옮김(t 에 적음), null = 고른 것을 풀었으니 다시(또는 t.plan), 그 밖 = 여기서 멈춘 까닭. */
    private String trashRound(CoachPolicy.Command cmd, List<String> order, Trash t, List<String> keep, java.util.Set<String> stale) {
        List<String> del = new ArrayList<>(t.rest);
        closeMenu();
        menuSeen = false;
        countSure = false;
        stale.removeAll(del);
        if (!stale.isEmpty()) log("파일", "이미 골라져 있던 다른 파일 → 먼저 풀기: " + stale);
        List<String> line = new ArrayList<>(order);
        line.removeAll(t.moved);
        CoachPick.Result p = CoachPick.run(line, del, hands(stale));
        List<String> pl = new ArrayList<>(p.picked);
        log("파일", "고름 " + pl.size() + "/" + del.size() + (p.end.isEmpty() ? "" : " · 끝 " + p.end) + (p.missed.isEmpty() ? "" : " · 못 고른 것 " + p.missed));
        if (CoachPick.STOP.equals(p.end) || planStop) return "■ 멈췄어요 — 지운 것은 없어요.";
        if (CoachPick.OTHER.equals(p.end)) return "파일을 누르다 다른 화면이 열려서 멈췄어요 — 지운 것은 없어요. 🧾 기록 보기에서 자세히 볼 수 있어요.";
        if ((CoachPick.NOSELECT.equals(p.end) || CoachPick.LOST.equals(p.end)) && pl.isEmpty()) {
            if (menuSeen) return deleteByMenu(t); // 1.27 길게 누르면 메뉴만 뜨는 화면 → 메뉴의 '삭제'로 하나씩
            if (CoachPick.LOST.equals(p.end)) return "⚠ 고르던 화면이 자꾸 풀려서 멈췄어요 — 지운 것은 없어요. 🧾 기록 보기에서 자세히 볼 수 있어요.";
            localNote = "고르는 화면을 못 연 파일: " + p.at;
            return "⚠ 파일을 길게 눌러도(손가락·접근성·⋮ 편집 모두) 고르는 화면이 뜨지 않아 멈췄어요 — 지운 것은 없어요. 🧾 기록 보기에서 자세히 볼 수 있어요.";
        }
        if (!p.missed.isEmpty()) localNote = "못 고른 파일: " + String.join(", ", p.missed.subList(0, Math.min(5, p.missed.size()))) + (p.missed.size() > 5 ? " 외 " + (p.missed.size() - 5) + "개" : "");
        if (pl.isEmpty()) return "⚠ 지울 파일을 화면에서 고르지 못했어요 — 지운 것은 없어요. 🧾 기록 보기에서 어디서 막혔는지 볼 수 있어요.";
        for (int w = 0; w < 4 && closeMenu(); w++) if (!sleep(300)) return "■ 멈췄어요 — 지운 것은 없어요."; // 1.33 메뉴가 덮은 채로는 개수도 체크도 못 읽는다
        List<String> seen = checkedNames();
        for (String x : seen) if (!pl.contains(x) && del.contains(x)) { // 1.33 눌러 켜졌는데 메뉴에 가려 확인만 못 한 것 (허락받은 파일)
            pl.add(x);
            log("파일", "'" + x + "'도 골라져 있음 → 함께 옮김");
        }
        int shown = pickedCount();
        if (shown >= 0 && shown != pl.size() && sleep(600)) shown = pickedCount(); // 숫자가 늦게 바뀌는 중일 수 있다
        log("파일", "지우기 전 확인: 고른 것 " + pl.size() + "개 · 화면 숫자 " + (shown < 0 ? "없음" : shown + (countSure ? "" : "(확실하지 않음)")));
        if (shown >= 0 && shown != pl.size() && countSure) {
            if (!t.redo) { // 모두 풀고 한 번만 다시 고른다
                t.redo = true;
                performGlobalAction(GLOBAL_ACTION_BACK);
                if (!sleep(900)) return "■ 멈췄어요 — 지운 것은 없어요.";
                if (!selectMode() && !fileRows().isEmpty()) {
                    log("파일", "개수가 안 맞아 모두 풀고 다시 고름");
                    return null;
                }
            }
            return "⚠ 고른 개수가 맞지 않아(예상 " + pl.size() + "개, 화면 " + shown + "개) 지우지 않았어요 — 화면을 확인해 주세요.";
        }
        for (String x : seen) if (!pl.contains(x)) stale.add(x);
        if (!stale.isEmpty()) {
            localNote = "같이 골라져 있는 파일: " + String.join(", ", new ArrayList<>(stale).subList(0, Math.min(4, stale.size())));
            log("파일", "다른 파일이 같이 골라져 있음: " + stale);
            return "⚠ 지울 것이 아닌 파일이 같이 골라져 있어 지우지 않았어요 — 위의 '취소'로 고른 것을 푼 뒤 다시 시켜 주세요.";
        }
        List<String> dw = CoachPolicy.deleteButtons(cmd.fileButtons);
        AccessibilityNodeInfo delBtn = trashButton(dw);
        log("파일", "삭제 버튼 " + (delBtn == null ? "못 찾음 " + dw + " — 화면: " + screenDiag() : "찾음 '" + CoachPolicy.cut(texts(delBtn), 20) + "'"));
        if (planStop) return "■ 멈췄어요 — 지운 것은 없어요.";
        if (delBtn == null) { // 다른 파일 앱의 모르는 모양 → 고른 그대로 계획에 넘긴다 (삭제는 확인 카드)
            cmd.goal = "지금 고른 파일 " + pl.size() + "개만 삭제(휴지통으로 이동)해 줘 — 고른 것을 바꾸지 말 것";
            cmd.said = ""; // 1.27 (1.26 에서 생긴 문제): '찰스님 말이 목표보다 맞다'는 줄이 이 목표를 뒤집어 다른 파일을 다시 고르게 했다
            cmd.fileStuck = "파일 " + pl.size() + "개를 골라 뒀는데 '삭제' 버튼을 찾지 못했어요 — " + (t.moved.isEmpty() ? "지운 것은 없어요." : "앞의 " + t.moved.size() + "개는 휴지통으로 옮겼어요.") + " 뒤 화면에서 '삭제'만 눌러 주세요.";
            t.plan = true;
            return null;
        }
        Rect rc = new Rect();
        delBtn.getBoundsInScreen(rc);
        if (!press(delBtn, rc.centerX(), rc.centerY(), false)) {
            log("파일", "삭제 버튼 누르기 실패");
            return "⚠ 삭제 버튼을 누르지 못했어요 — 지운 것은 없어요.";
        }
        progress("🗑 " + pl.size() + "개를 휴지통으로 옮기는 중…");
        AccessibilityNodeInfo ok = null;
        for (int w = 0; w < 8 && ok == null; w++) { // 1.30 확인 창이 늦게 뜰 수 있다 (여러 개면 더)
            if (!sleep(400)) return "■ 멈췄어요 — 휴지통 확인 창이 떠 있으면 직접 정해 주세요.";
            ok = findButton(CoachPolicy.confirmButtons(cmd.fileButtons).toArray(new String[0])); // 허락받은 같은 일의 확인 창
            if (ok != null && !texts(ok).contains("휴지통") && !fileRows().isEmpty()) ok = null; // 목록 화면의 아래 단추줄이면 확인 창이 아니다
            if (ok == null && w >= 3 && !selectMode()) break; // 확인 창 없이 바로 지워짐
        }
        log("파일", "확인 창 버튼 " + (ok == null ? "없음 (바로 지워졌거나 다른 창)" : "'" + CoachPolicy.cut(texts(ok), 20) + "' 누름"));
        if (ok != null) {
            ok.getBoundsInScreen(rc);
            press(ok, rc.centerX(), rc.centerY(), false);
            sleep(1200);
            waitSettle();
        }
        boolean asking = stillAsking();
        int left = 0;
        for (int w = 0; w < 8; w++) { // 목록이 다시 그려지는 동안은 지운 줄이 잠깐 남아 보일 수 있다
            left = 0;
            for (String n : pl) if (rowOf(n) != null) left++;
            if (left == 0 || asking || !sleep(500)) break;
        }
        boolean same = left > 0 && selectMode(); // 아직 고르는 화면 그대로 = 안 지워짐
        log("파일", "지운 뒤 화면에 남은 지울 파일 " + left + "개 (보이는 범위에서)" + (same ? " · 고르는 화면 그대로" : "") + (asking ? " · 확인 창이 아직 떠 있음 — " + screenDiag() : ""));
        String fin = CoachPolicy.trashResult(pl.size(), same ? pl.size() : left, asking);
        if (fin.startsWith("✅")) {
            t.moved.addAll(pl);
            t.rest.removeAll(pl);
            t.seen += left;
        }
        return fin;
    }

    /** 이 앱의 버전 (기록에 남겨 어느 버전에서 난 일인지 알게). */
    private String myVersion() {
        try {
            return str(getPackageManager().getPackageInfo(getPackageName(), 0).versionName);
        } catch (Exception e) {
            return "?";
        }
    }

    /** 고른 개수: 'N개 선택됨', 없으면 고르는 화면 맨 위의 숫자만 있는 글 (-1 모름). */
    private int pickedCount() {
        List<String> ts = screenTexts();
        int n = CoachPolicy.selectedCount(ts);
        if (n >= 0) {
            countSure = true;
            return n;
        }
        return selectMode() ? CoachPolicy.bareCount(ts) : -1;
    }

    /** 그 숫자가 정말 고른 개수인지 ('선택' 글자가 있거나, 하나 고를 때 하나 늘어난 것을 봄). */
    private volatile boolean countSure;

    /** 고르는 화면의 '삭제' 단추: 앞 창 → 그 앱의 다른 창 → 목록을 조금 움직여 아래 단추줄이 다시 나오게 → ⋮ 안. */
    private AccessibilityNodeInfo trashButton(List<String> dw) {
        for (int k = 0; k < 4 && !planStop; k++) {
            closeMenu();
            AccessibilityNodeInfo b = findButton(dw.toArray(new String[0]));
            AccessibilityNodeInfo root = appRoot();
            if (b == null && root != null) for (AccessibilityNodeInfo w : appWindows(str(root.getPackageName()))) if (b == null) b = buttonIn(w, dw);
            if (b != null) return b;
            log("파일", "삭제 버튼이 안 보임 " + (k + 1) + " · 고르는 화면 " + selectMode() + (k == 0 ? " — " + screenDiag() : ""));
            if (k < 2) { // 아래로 넘기면 단추줄이 숨는 화면이 있다 → 반대로 조금
                dragList(k == 1, 0.25f, 300);
                sleep(700);
            } else if (k == 2) {
                AccessibilityNodeInfo more = findButton(CoachPolicy.MORE_MENU);
                String look = lookSig();
                if (more == null || !pressNode(more) || !sleep(800)) continue;
                b = findButton(dw.toArray(new String[0]));
                if (b == null && root != null) for (AccessibilityNodeInfo w : appWindows(str(root.getPackageName()))) if (b == null) b = buttonIn(w, dw);
                if (b != null) return b;
                if (look.equals(lookSig())) continue; // 1.33 메뉴가 안 열림 → 뒤로를 누르면 고른 것이 풀린다
                performGlobalAction(GLOBAL_ACTION_BACK);
                sleep(500);
            }
        }
        return null;
    }

    private CoachPick.Hands hands(final java.util.Set<String> stale) {
        return new CoachPick.Hands() {
            @Override
            public List<String> visible() {
                if (!stale.isEmpty()) unpick(stale);
                List<String> out = new ArrayList<>();
                for (CoachPolicy.FileRow r : fileRows()) out.add(r.name);
                return out;
            }

            @Override
            public boolean scroll(boolean down, boolean far) {
                return scrollList(down, far);
            }

            @Override
            public boolean top() {
                return reopenFolder();
            }

            @Override
            public void nudge(boolean down) {
                dragList(down, 0.25f, 350);
                sleep(500);
            }

            @Override
            public int start(String name) {
                return startSelect(name);
            }

            @Override
            public boolean selecting() {
                return selectMode();
            }

            @Override
            public Boolean checked(String name) {
                AccessibilityNodeInfo row = rowOf(name);
                return row == null ? null : checkedOf(row);
            }

            @Override
            public boolean tap(String name) {
                return tapCheck(name);
            }

            @Override
            public void calm() {
                closeMenu();
                sleep(600);
            }

            @Override
            public boolean stopped() {
                return planStop;
            }

            @Override
            public void log(String s) {
                CoachService.this.log("파일", s);
            }

            @Override
            public void progress(int picked, int total) {
                CoachService.this.progress("🗂 고르는 중… " + picked + "/" + total);
            }
        };
    }

    /** 전에 골라 둔 채 남은 파일을 보이는 것부터 푼다. 하나라도 눌렀으면 true. */
    private boolean unpick(java.util.Set<String> stale) {
        boolean any = false;
        for (String x : new ArrayList<>(stale)) {
            AccessibilityNodeInfo row = rowOf(x);
            if (row == null) continue;
            if (Boolean.TRUE.equals(checkedOf(row))) {
                any = true;
                pressNode(row);
                if (!sleep(400)) return any;
                row = rowOf(x);
            }
            if (row != null && !Boolean.TRUE.equals(checkedOf(row))) stale.remove(x);
        }
        return any;
    }

    /** 고르는 화면에서 그 줄을 눌러 체크하고, 켜졌는지 본다. */
    private boolean tapCheck(String name) {
        closeMenu(); // 1.33 늦게 뜬 메뉴가 덮고 있으면 줄을 못 찾는다
        AccessibilityNodeInfo row = rowOf(name);
        if (row == null) return false;
        Rect rc = new Rect();
        row.getBoundsInScreen(rc);
        int c0 = pickedCount();
        boolean pressed = press(row, rc.centerX(), rc.centerY(), false);
        Boolean ck = null;
        int c1 = c0, menus = 0;
        for (int w = 0; w < 5 && !Boolean.TRUE.equals(ck) && c1 == c0; w++) { // 줄이 다시 그려지므로 매번 새로 찾아 본다
            if (!sleep(w == 0 ? 350 : 250)) return false;
            if (menus < 2 && closeMenu()) { // 1.33 (기록 07:59:16) 누른 뒤 뜬 파일 메뉴가 목록을 덮음 → 닫고 처음부터 다시 본다
                menus++;
                w = 0;
            }
            AccessibilityNodeInfo again = rowOf(name);
            ck = again == null ? null : checkedOf(again);
            int c = pickedCount();
            if (c >= 0) c1 = c;
        }
        if (Boolean.TRUE.equals(ck) && c0 >= 1 && c1 == c0) { // 숫자가 조금 늦게 바뀔 수 있다
            if (!sleep(200)) return false;
            int c = pickedCount();
            if (c >= 0) c1 = c;
        }
        if (Boolean.TRUE.equals(ck) && c0 >= 0 && c1 == c0 + 1) countSure = true;
        log("파일", "고르기 '" + name + "': 누름 " + (pressed ? "됨" : "실패") + " · 체크 " + ck + " · 선택 수 " + c0 + "→" + c1 + (menus > 0 ? " · 덮은 메뉴 닫음" : ""));
        if (!pressed) return false;
        if (ck == null && c0 >= 0 && c1 >= 0 && c1 < c0) { // 이미 골라져 있던 것을 풀었다 → 다시 눌러 되돌림
            AccessibilityNodeInfo again = rowOf(name);
            if (again != null) {
                again.getBoundsInScreen(rc);
                press(again, rc.centerX(), rc.centerY(), false);
                if (!sleep(500)) return false;
            }
            boolean on = pickedCount() == c0;
            log("파일", "'" + name + "' 이미 골라져 있던 것 — 다시 켬 " + on);
            return on;
        }
        return Boolean.TRUE.equals(ck) || ck == null && c0 >= 0 && c1 > c0;
    }

    /**
     * 1.20 고르는 화면 시작. 예전엔 줄이 '길게 누르기'를 받지 않으면 위쪽 틀(목록 전체 등)을 길게 눌러 '됨'으로 적었다
     * → ① 진짜 손가락 1.2초 ② 그 줄에만 접근성 길게 ③ 손가락 2초 ④ ⋮(옵션 더보기) → 편집. 매번 새 화면으로 확인하고,
     * 다른 앱(설치 창 등)이 열리면 바로 멈춘다. 2 = 고르는 화면 + 이 파일 체크, 1 = 고르는 화면만, 0 = 못 함, -1 멈춤, -2 다른 화면.
     */
    private int startSelect(String name) {
        String pkg0 = rootPkg();
        AccessibilityNodeInfo r0 = rowOf(name);
        if (r0 != null) log("파일", "고르는 화면 시작 '" + name + "' — 줄 " + CoachPolicy.lowerCls(r0.getClassName())
                + " · 누름 " + r0.isClickable() + " · 길게 " + r0.isLongClickable());
        AccessibilityNodeInfo l0 = fileListNode();
        if (r0 != null && l0 != null) { // 1.30 맨 위·아래에 걸친 줄은 길게 눌러도 옆의 것이 눌린다 → 안쪽으로 조금 옮기고
            Rect a = new Rect(), b = new Rect();
            r0.getBoundsInScreen(a);
            l0.getBoundsInScreen(b);
            float f = b.height() < dp(160) ? 0.5f : (a.centerY() - b.top) / (float) b.height();
            if (f < 0.15f || f > 0.82f) {
                dragList(f > 0.82f, 0.25f, 350);
                if (!sleep(600)) return -1;
                if (rowOf(name) == null) { // 너무 갔으면 되돌림
                    dragList(f < 0.15f, 0.25f, 350);
                    if (!sleep(600)) return -1;
                }
            }
        }
        String[] hows = {"손가락 길게 1.2초", "접근성 길게(그 줄만)", "손가락 길게 2초", "⋮ 메뉴 → 편집"};
        int best = prefs(this).getInt("file_start_how", 0); // 1.33 지난번에 된 방법부터 (찰스님 폰은 2번째가 되는데 매번 4초를 썼다)
        for (int j = 0; j < hows.length; j++) {
            if (planStop) return -1;
            int k = best <= 0 || best >= hows.length ? j : j == 0 ? best : j <= best ? j - 1 : j;
            closeMenu(); // 덮은 메뉴가 있으면 줄이 안 보여 네 방법 모두 '못 보냄'이 된다
            AccessibilityNodeInfo row = rowOf(name);
            AccessibilityNodeInfo tn = nameNode(name);
            Rect rc = new Rect();
            if (tn != null) tn.getBoundsInScreen(rc);
            else if (row != null) row.getBoundsInScreen(rc);
            boolean sent;
            if (k == 3) sent = menuSelect();
            else if (row == null || rc.isEmpty()) sent = false;
            else if (k == 1) {
                try {
                    sent = row.isLongClickable() && row.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK);
                } catch (RuntimeException e) {
                    sent = false;
                }
            } else sent = longTap(rc.centerX(), rc.centerY(), k == 0 ? 1200 : 2000);
            int st = sent ? waitSelect(name, 2500) : 0;
            if (st == -1) return -1;
            String pkg = rootPkg();
            log("파일", "  " + (k + 1) + ") " + hows[k] + ": " + (sent ? "보냄" : "못 보냄") + " → "
                    + (st == 2 ? "고르는 화면 + 체크됨" : st == 1 ? "고르는 화면" : "그대로") + (pkg.equals(pkg0) ? "" : " · 다른 앱 " + pkg));
            if (!pkg.isEmpty() && !pkg0.isEmpty() && !pkg.equals(pkg0)) return -2;
            if (st > 0) {
                if (k != best) prefs(this).edit().putInt("file_start_how", k).apply();
                for (int w = 0; w < 3; w++) { // 1.33 길게 누른 메뉴는 1초쯤 늦게 뜨기도 한다 → 다음 파일을 누르기 전에 닫는다
                    if (!sleep(300)) return -1;
                    if (closeMenu()) break;
                }
                return st;
            }
        }
        log("파일", "고르는 화면이 안 뜸 — 화면: " + screenDiag());
        return 0;
    }

    /** 고르는 화면이 뜰 때까지 (최대 ms). 2 = 이 파일 체크됨, 1 = 고르는 화면, 0 = 그대로, -1 멈춤. */
    private int waitSelect(String name, long ms) {
        long end = System.currentTimeMillis() + ms;
        boolean seen = false;
        while (System.currentTimeMillis() < end) {
            if (!sleep(300)) return -1;
            if (closeMenu()) end = Math.max(end, System.currentTimeMillis() + 1500); // 1.27 메뉴가 목록을 덮으면 체크를 못 읽는다
            AccessibilityNodeInfo row = rowOf(name);
            if (row != null && Boolean.TRUE.equals(checkedOf(row))) return 2;
            if (CoachPolicy.selectedCount(screenTexts()) >= 1) return 2; // 아무것도 안 골랐던 상태에서 이 파일만 길게 눌렀다
            if (selectMode()) {
                if (seen) return 1; // 한 번 더 봐도 체크가 없으면 고르는 화면만
                seen = true;
            }
        }
        return seen ? 1 : 0;
    }

    // ---------- 1.27 길게 누르면 뜨는 파일 메뉴 · 파일 앱의 삭제를 끝까지 ----------
    // 찰스님 캡처(1.26): 파일을 길게 누르자 '즐겨찾기에 추가·이동·…·삭제·이름 변경' 메뉴가 목록을 덮었고, 카드에는 '되돌리기 어려운 버튼(삭제)'만 나왔다.
    // 메뉴가 떠 있는 동안 코치에게는 메뉴 글만 보여 파일 줄도 체크도 못 읽는다 (예전 기록 '길게 누름 됨 · 체크 null · 고르는 화면 false'와 같은 모양).

    private static final String MENU_ONLY = "(메뉴만 뜸)";
    private volatile boolean menuSeen;

    /** 파일 하나의 메뉴 창 (없으면 null). */
    private AccessibilityNodeInfo menuRoot() {
        AccessibilityNodeInfo root = appRoot();
        if (root == null || !CoachPolicy.fileApp(str(root.getPackageName()))) return null;
        if (CoachPolicy.itemMenu(textsOf(root))) return root;
        for (AccessibilityNodeInfo x : appWindows(str(root.getPackageName()))) if (CoachPolicy.itemMenu(textsOf(x))) return x;
        return null;
    }

    /** 그 앱의 창들 (메뉴·확인 창 뒤의 목록도). */
    private List<AccessibilityNodeInfo> appWindows(String pkg) {
        List<AccessibilityNodeInfo> out = new ArrayList<>();
        try {
            for (AccessibilityWindowInfo w : getWindows()) {
                if (w.getType() != AccessibilityWindowInfo.TYPE_APPLICATION) continue;
                AccessibilityNodeInfo x = w.getRoot();
                if (x != null && x.getPackageName() != null && pkg.contentEquals(x.getPackageName())) out.add(x);
            }
        } catch (RuntimeException ignored) {
            // 창 목록을 못 읽음
        }
        return out;
    }

    private boolean closeMenu() {
        if (menuRoot() == null) return false;
        menuSeen = true;
        performGlobalAction(GLOBAL_ACTION_BACK);
        boolean gone = false;
        for (int k = 0; k < 6 && !gone; k++) {
            if (!sleep(250)) break;
            gone = menuRoot() == null;
        }
        log("파일", "파일 메뉴가 목록을 덮어 뒤로로 닫음 → " + (gone ? "닫힘" : "그대로"));
        return true;
    }

    /** 체크된 파일 이름들 (메뉴·확인 창 뒤의 목록까지). */
    private List<String> checkedNames() {
        java.util.LinkedHashSet<String> out = new java.util.LinkedHashSet<>();
        AccessibilityNodeInfo root = appRoot();
        if (root == null) return new ArrayList<>(out);
        for (AccessibilityNodeInfo w : appWindows(str(root.getPackageName()))) {
            ArrayDeque<AccessibilityNodeInfo> q = new ArrayDeque<>();
            q.add(w);
            int seen = 0;
            while (!q.isEmpty() && seen++ < 1500) {
                AccessibilityNodeInfo n = q.poll();
                if (n == null || !n.isVisibleToUser()) continue;
                String t = str(n.getText());
                if (!n.isEditable() && CoachPolicy.fileName(t)) {
                    AccessibilityNodeInfo row = n;
                    while (row != null && !row.isClickable() && !row.isLongClickable()) row = row.getParent();
                    if (row != null && Boolean.TRUE.equals(checkedOf(row))) out.add(CoachPolicy.normName(t));
                }
                kids(q, n);
            }
        }
        return new ArrayList<>(out);
    }

    private static AccessibilityNodeInfo buttonIn(AccessibilityNodeInfo root, List<String> words) {
        if (root != null) for (String w : words) {
            try {
                for (AccessibilityNodeInfo n : root.findAccessibilityNodeInfosByText(w)) {
                    if (!n.isVisibleToUser() || !w.contentEquals(str(n.getText()).trim()) && !w.contentEquals(str(n.getContentDescription()).trim())) continue;
                    AccessibilityNodeInfo b = n;
                    while (b != null && !b.isClickable()) b = b.getParent();
                    return b == null ? n : b;
                }
            } catch (RuntimeException ignored) {
                // 화면이 바뀌는 중
            }
        }
        return null;
    }

    private boolean pressNode(AccessibilityNodeInfo n) {
        Rect r = new Rect();
        n.getBoundsInScreen(r);
        return press(n, r.centerX(), r.centerY(), false);
    }

    /** 누르려는 칸의 파일 이름 (없으면 빈 글). */
    private static String fileNameIn(AccessibilityNodeInfo n, CoachPolicy.Action a) {
        if (CoachPolicy.fileName(a.targetText)) return CoachPolicy.normName(a.targetText);
        for (String t : textsOf(n)) if (CoachPolicy.fileName(t)) return CoachPolicy.normName(t);
        AccessibilityNodeInfo row = n;
        while (row != null && !row.isClickable() && !row.isLongClickable()) row = row.getParent();
        if (row != null && row != n) {
            String only = "";
            for (String t : textsOf(row)) if (CoachPolicy.fileName(t)) {
                if (!only.isEmpty()) return ""; // 여러 파일이 든 큰 칸
                only = CoachPolicy.normName(t);
            }
            return only;
        }
        return "";
    }

    /** 계획이 지우려고 파일을 길게 누르라고 할 때: 폰 안 파일 정리와 같은 검증된 길로 고르고, 안 되면 그 파일의 메뉴를 열어 둔다. */
    private String longFile(String name, CoachPolicy.Command cmd) {
        cmd.fileLong = name;
        AccessibilityNodeInfo row = rowOf(name);
        if (menuRoot() == null && selectMode()) { // 이미 고르는 화면 → 그 줄만 더 고른다
            if (row == null) return "누를 버튼('" + name + "')을 찾지 못했어요.";
            if (!Boolean.TRUE.equals(checkedOf(row)) && !pressNode(row)) return "버튼을 누르지 못했어요.";
            return sleep(500) ? null : "■ 멈췄어요.";
        }
        closeMenu();
        menuSeen = false;
        int st = startSelect(name);
        if (st == -1) return "■ 멈췄어요.";
        if (st == -2) return "파일을 누르다 다른 화면이 열려서 멈췄어요 — 지운 것은 없어요.";
        if (st == 1 && (row = rowOf(name)) != null && !Boolean.TRUE.equals(checkedOf(row))) pressNode(row);
        if (st == 0 && !openMenu(name)) return "'" + name + "'을(를) 고르지 못했어요 — 지운 것은 없어요. 🧾 기록 보기에서 자세히 볼 수 있어요.";
        return sleep(500) ? null : "■ 멈췄어요.";
    }

    /** 그 파일을 길게 눌러 메뉴를 연다. */
    private boolean openMenu(String name) {
        AccessibilityNodeInfo t = nameNode(name);
        if (t == null) t = rowOf(name);
        if (t == null) return false;
        Rect r = new Rect();
        t.getBoundsInScreen(r);
        if (r.isEmpty()) return false;
        boolean node = prefs(this).getInt("file_start_how", 0) == 1; // 1.33 손가락 길게가 안 먹고 접근성 길게만 되는 폰 (기록 07:59:13)
        for (int way = 0; way < 2; way++, node = !node) {
            boolean sent = false;
            if (node) {
                AccessibilityNodeInfo row = rowOf(name);
                try {
                    sent = row != null && row.isLongClickable() && row.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK);
                } catch (RuntimeException ignored) {
                    // 사라짐
                }
            } else sent = longTap(r.centerX(), r.centerY(), 1200);
            for (int k = 0; sent && k < 8; k++) {
                if (!sleep(300)) return false;
                if (menuRoot() != null) return true;
            }
            if (planStop || selectMode()) return false; // 메뉴 없이 고르기만 됨 → 한 번 더 누르면 풀린다
        }
        return false;
    }

    /** 삭제를 누른 뒤의 '휴지통으로 이동할까요?' 창까지 (찰스님이 이미 허용한 같은 일). */
    private void finishTrash(List<String> learned) {
        if (!sleep(900)) return;
        waitSettle();
        if (menuRoot() != null) return;
        AccessibilityNodeInfo ok = buttonIn(appRoot(), CoachPolicy.confirmButtons(learned));
        if (ok != null && !texts(ok).contains("휴지통") && !fileRows().isEmpty()) ok = null; // 목록 화면의 아래 단추줄이면 확인 창이 아니다
        log("파일", "확인 창 버튼 " + (ok == null ? "없음 (바로 지워졌거나 다른 창)" : "'" + CoachPolicy.cut(texts(ok), 20) + "' 누름"));
        if (ok == null) return;
        pressNode(ok);
        sleep(1200);
        waitSettle();
    }

    /** '휴지통으로 이동할까요?' 창이 아직 떠 있는지 (떠 있으면 뒤의 목록이 안 읽혀 '지워졌다'고 잘못 볼 수 있다). */
    private boolean stillAsking() {
        AccessibilityNodeInfo b = buttonIn(appRoot(), java.util.Arrays.asList("휴지통으로 이동", "Move to Trash", "Move to trash"));
        return b != null || menuRoot() != null;
    }

    /** 계획이 파일 앱에서 '삭제'를 누르라고 할 때: 무엇을 지우는지 이름으로 묻고, 허용하면 휴지통 확인까지 끝낸 뒤 정말 없어졌는지 본다. */
    private String deleteInFiles(CoachPolicy.Command cmd, AccessibilityNodeInfo n) {
        boolean menu = menuRoot() != null;
        List<String> names = new ArrayList<>();
        if (menu && !cmd.fileLong.isEmpty()) names.add(cmd.fileLong);
        for (String x : checkedNames()) if (!names.contains(x)) names.add(x);
        int cnt = -1;
        boolean trash = false;
        AccessibilityNodeInfo root = appRoot();
        if (root != null) for (AccessibilityNodeInfo w : appWindows(str(root.getPackageName()))) {
            List<String> ts = textsOf(w);
            cnt = Math.max(cnt, CoachPolicy.selectedCount(ts));
            for (String t : ts) trash |= t.trim().matches("(?i)휴지통|trash|영구 ?삭제.*|완전히 ?삭제.*");
        }
        log("파일", "삭제 누르기 전: " + (menu ? "파일 메뉴 " : "고르는 화면 ") + names + " · 선택 수 " + cnt + (trash ? " · 휴지통 화면" : ""));
        if (!confirm(CoachPolicy.deleteText(names, cnt, trash), false)) {
            log("파일", "확인 카드에서 취소");
            return "취소했어요 — 지우지 않았어요.";
        }
        List<String> dw = CoachPolicy.deleteButtons(cmd.fileButtons);
        AccessibilityNodeInfo b = null;
        if (menu) { // 카드를 보는 사이 메뉴가 닫혔을 수 있다 → 같은 파일로 다시 연다
            AccessibilityNodeInfo m = menuRoot();
            if (m == null && names.size() == 1) {
                log("파일", "메뉴가 닫혀 있어 '" + names.get(0) + "'을(를) 다시 길게 누름");
                if (!checkedNames().equals(names) && openMenu(names.get(0))) m = menuRoot();
            }
            b = m != null ? buttonIn(m, dw) : new java.util.HashSet<>(checkedNames()).equals(new java.util.HashSet<>(names)) ? buttonIn(appRoot(), dw) : null;
        } else {
            if (!checkedNames().equals(names)) {
                log("파일", "카드를 보는 사이 고른 것이 바뀜: " + checkedNames());
                return "고른 파일이 바뀌어 지우지 않았어요 — 다시 시켜 주세요.";
            }
            try {
                if (n.refresh() && n.isVisibleToUser()) b = n;
            } catch (RuntimeException ignored) {
                // 사라짐
            }
            if (b == null) b = buttonIn(appRoot(), dw);
        }
        if (b == null || !pressNode(b)) {
            log("파일", "허용받았지만 삭제 단추를 " + (b == null ? "다시 못 찾음" : "못 누름"));
            return "삭제 단추를 다시 찾지 못했어요 — 지운 것은 없어요. 다시 시켜 주세요.";
        }
        finishTrash(cmd.fileButtons);
        if (planStop) return "■ 멈췄어요.";
        if (stillAsking()) {
            log("파일", "확인 창이 아직 떠 있음 — " + screenDiag());
            return "휴지통 확인 창에서 멈췄어요 — 뒤 화면에서 직접 눌러 주세요.";
        }
        int left = 0;
        for (String x : names) if (rowOf(x) != null) left++;
        log("파일", "지운 뒤 화면에 남은 지울 파일 " + left + "/" + names.size());
        if (!names.isEmpty() && left == names.size()) return "'삭제'를 눌렀는데 파일이 아직 보여요 — 뒤 화면을 봐 주세요. 🧾 기록 보기에서 자세히 볼 수 있어요.";
        cmd.fileLong = "";
        String what = names.isEmpty() ? "고른 파일" : String.join(", ", names.subList(0, Math.min(4, names.size()))) + (names.size() > 4 ? " 외 " + (names.size() - 4) + "개" : "");
        localNote = "🗑 " + (trash ? "지움: " : "휴지통으로 옮김: ") + what;
        cmd.notes.clear();
        cmd.notes.add("방금 끝낸 일: " + CoachPolicy.cut(what, 110) + " 삭제를 마쳤다. 찰스님이 말한 파일이 더 남아 있을 때만 이어서 하고, 없으면 바로 done.");
        progress(localNote);
        return null;
    }

    /** 고르는 화면이 안 되고 메뉴만 뜨는 화면: 한 번 확인받고 파일마다 길게 눌러 메뉴의 '삭제'로. */
    private String deleteByMenu(Trash t) {
        List<String> del = new ArrayList<>(t.rest);
        log("파일", "고르는 화면 대신 파일 메뉴의 '삭제'로 하나씩 (" + del.size() + "개, 허락받은 것)");
        java.util.LinkedHashSet<String> done = new java.util.LinkedHashSet<>(), tried = new java.util.LinkedHashSet<>();
        int fails = 0;
        for (int pass = 0; pass < 2 && done.size() < del.size() && fails < 3; pass++) {
            for (int page = 0; page < SCAN_PAGES + 10 && done.size() < del.size() && fails < 3; page++) {
                for (String name : del) {
                    if (planStop) return "■ 멈췄어요 — 지운 것은 없어요."; // 옮긴 것이 있으면 부른 쪽이 개수를 말한다
                    if (done.contains(name) || tried.contains(name) || rowOf(name) == null) continue;
                    progress("🗑 " + (done.size() + 1) + "/" + del.size() + " " + name);
                    boolean ok = false;
                    if (openMenu(name)) {
                        AccessibilityNodeInfo b = buttonIn(menuRoot(), CoachPolicy.deleteButtons(null));
                        if (b != null && pressNode(b)) {
                            finishTrash(null);
                            ok = !stillAsking() && rowOf(name) == null && CoachPolicy.fileApp(rootPkg());
                        }
                    }
                    log("파일", "메뉴로 지움 '" + name + "': " + (ok ? "됨" : "안 됨"));
                    if (ok) {
                        done.add(name);
                        t.moved.add(name);
                        t.rest.remove(name);
                    } else {
                        tried.add(name);
                        closeMenu();
                        if (++fails >= 3) break;
                    }
                }
                if (done.size() < del.size() && !scrollList(pass == 1)) break;
            }
            tried.clear();
        }
        if (done.isEmpty()) return "파일 메뉴의 '삭제'로도 지우지 못했어요 — 🧾 기록 보기에서 어디서 막혔는지 볼 수 있어요.";
        return CoachPolicy.trashResult(done.size(), 0, false);
    }

    /** ⋮(옵션 더보기) → 편집 (삼성 내 파일·구글 Files 의 '고르기' 시작). 메뉴가 열렸는데 편집이 없으면 닫는다. */
    private boolean menuSelect() {
        AccessibilityNodeInfo b = findButton(CoachPolicy.SELECT_MENU);
        if (b == null) {
            AccessibilityNodeInfo more = findButton(CoachPolicy.MORE_MENU);
            if (more == null) return false;
            Rect rc = new Rect();
            more.getBoundsInScreen(rc);
            String look = lookSig();
            if (!press(more, rc.centerX(), rc.centerY(), false) || !sleep(800)) return false;
            b = findButton(CoachPolicy.SELECT_MENU);
            if (b == null) {
                if (look.equals(lookSig())) return false; // 1.33 메뉴가 안 열렸는데 뒤로를 누르면 폴더를 나가 버린다
                performGlobalAction(GLOBAL_ACTION_BACK);
                sleep(400);
                return false;
            }
        }
        if (CoachPolicy.danger(texts(b))) return false; // 편집·선택만 (위험 버튼은 절대)
        Rect rc = new Rect();
        b.getBoundsInScreen(rc);
        return press(b, rc.centerX(), rc.centerY(), false);
    }

    /** 이름이 꼭 같은 파일 이름 글자 칸. */
    private AccessibilityNodeInfo nameNode(String name) {
        AccessibilityNodeInfo root = appRoot();
        if (root == null) return null;
        try {
            for (AccessibilityNodeInfo n : root.findAccessibilityNodeInfosByText(name))
                if (n.isVisibleToUser() && name.equals(CoachPolicy.normName(str(n.getText())))) return n;
        } catch (RuntimeException ignored) {
            // 화면이 바뀌는 중
        }
        return null;
    }

    /** 지금 앞 화면의 글과 창 수 (메뉴가 정말 열렸는지 앞뒤를 견준다). */
    private String lookSig() {
        int n = 0;
        try {
            n = getWindows().size();
        } catch (RuntimeException ignored) {
            // 창 목록을 못 읽음
        }
        return n + "|" + screenTexts();
    }

    private String rootPkg() {
        AccessibilityNodeInfo r = appRoot();
        return r == null || r.getPackageName() == null ? "" : r.getPackageName().toString();
    }

    /** 기록용: 화면의 짧은 글 10개(입력 칸·비밀번호 제외) + 체크 칸 수. */
    private String screenDiag() {
        AccessibilityNodeInfo root = appRoot();
        if (root == null) return "화면 없음";
        List<String> t = new ArrayList<>();
        int boxes = 0, seen = 0;
        ArrayDeque<AccessibilityNodeInfo> q = new ArrayDeque<>();
        q.add(root);
        while (!q.isEmpty() && seen++ < 800) {
            AccessibilityNodeInfo n = q.poll();
            if (n == null || !n.isVisibleToUser()) continue;
            if (n.isCheckable()) boxes++;
            if (!n.isEditable() && !n.isPassword() && t.size() < 10) {
                String x = str(n.getText()).trim();
                if (x.isEmpty()) x = str(n.getContentDescription()).trim();
                if (!x.isEmpty() && x.length() <= 24) t.add(x);
            }
            kids(q, n);
        }
        return "글 " + t + " · 체크 칸 " + boxes;
    }

    // ---------- 1.21 홈 화면 앱 폴더 정리 ----------

    private volatile String folderAskApp;
    private volatile List<String> folderAskList;
    private volatile long folderAskAt;

    /** 홈 화면에서 보이는 아이콘 (앱 또는 폴더). */
    static final class HomeIcon {
        String label = "";
        boolean folder, dock;
        int page;
        final Rect r = new Rect();
    }

    private void runFolder(String heard, CoachPolicy.FolderCmd fc) {
        if (planRunning) {
            ui(() -> showRunning("이미 하는 중이에요 — ■ 멈추기를 누른 뒤 다시 시켜 주세요."));
            return;
        }
        planRunning = true;
        planStop = false;
        localNote = null;
        String end;
        try {
            end = folderLoop(fc);
        } catch (RuntimeException e) {
            log("오류", CoachPolicy.errWhere(e));
            end = "⚠ 멈췄어요 (" + e.getClass().getSimpleName() + ")";
        } finally {
            planRunning = false;
            runCmd = null;
        }
        log("끝", end);
        final String fin = end, note = localNote;
        localNote = null;
        final String shown = note == null || note.isEmpty() ? fin : fin + "\n" + note;
        ui(() -> {
            refreshRing();
            showMessage(fin.startsWith("✅") ? "🗂 앱 폴더" : fin.startsWith("❓") ? "🗂 어느 폴더에?" : "시키기", shown, false);
        });
        afterTask(heard, fin);
    }

    private String folderLoop(CoachPolicy.FolderCmd fc) {
        ui(() -> {
            setRing("run");
            showRunning("▶ 🗂 홈 화면 보는 중…");
        });
        List<List<HomeIcon>> pages = homePages();
        if (pages == null) return "■ 멈췄어요.";
        if (pages.isEmpty()) return "홈 화면을 읽지 못했어요.";
        List<HomeIcon> folders = new ArrayList<>(), apps = new ArrayList<>();
        java.util.Set<String> seenApp = new java.util.HashSet<>();
        for (List<HomeIcon> pg : pages)
            for (HomeIcon h : pg) {
                if (h.folder) folders.add(h);
                else if (seenApp.add(CoachPolicy.norm(h.label))) apps.add(h);
            }
        List<String> names = new ArrayList<>();
        for (HomeIcon f : folders) names.add(f.label);
        log("폴더", "홈 화면 " + pages.size() + "쪽 · 폴더 " + names + " · 앱 " + apps.size() + "개");
        if (folders.isEmpty()) {
            log("폴더", "폴더를 못 찾음 — 화면: " + screenDiag());
            return "홈 화면에서 폴더를 찾지 못했어요 — 먼저 폴더를 하나 만들어 주세요 (앱 아이콘을 다른 앱 위로 끌어다 놓으면 폴더가 생겨요). "
                    + "🧾 기록 보기에 홈 화면에서 읽은 것을 적어 뒀어요.";
        }
        java.util.Map<String, String> learned = folderLearned(this);
        folderFresh = fc.fresh;
        if (fc.all) return tidyHome(pages, folders, apps, learned);

        String app = fc.app, want = fc.folder;
        if (want.isEmpty()) {
            String[] sp = CoachPolicy.splitAppFolder(app, names); // '카카오뱅크 금융 폴더에'
            if (sp != null) {
                app = sp[0];
                want = sp[1];
            }
        }
        HomeIcon appIcon = null;
        int best = 0;
        for (HomeIcon h : apps) {
            int sc = CoachPolicy.appScore(h.label, app);
            if (sc > best) {
                best = sc;
                appIcon = h;
            }
        }
        String appLabel = appIcon != null ? appIcon.label : app;
        log("폴더", "앱 '" + app + "' → 홈 화면에서 " + (appIcon == null ? "못 찾음 (앱 추가 목록에서 찾음)" : "'" + appIcon.label + "' " + (appIcon.page + 1) + "쪽"));
        HomeIcon target = null;
        String why = "";
        if (!want.isEmpty()) {
            for (HomeIcon f : folders) if (CoachPolicy.norm(f.label).equals(CoachPolicy.norm(want))) target = f;
            if (target == null) for (HomeIcon f : folders) if (CoachPolicy.norm(f.label).contains(CoachPolicy.norm(want)) && !CoachPolicy.norm(want).isEmpty()) target = f;
            if (target == null) return "'" + want + "' 폴더를 홈 화면에서 찾지 못했어요. 있는 폴더: " + String.join(", ", shownNames(folders)) + ".";
        } else {
            List<Integer> extra = appHints(appLabel); // 1.22 안드로이드 앱 분류·패키지 이름
            String pick = CoachPolicy.pickFolder(appLabel, names, null, learned, extra);
            List<List<String>> contents = null;
            if (pick == null || appIcon == null) { // 모르는 앱이거나 홈 화면에 없으면(폴더 안에 이미 있을 수 있음) 폴더 안을 본다 (기억이 있으면 바로)
                contents = folderContents(folders);
                if (contents == null) return "■ 멈췄어요.";
                int hold = CoachPolicy.folderHolding(appLabel, contents);
                if (hold >= 0) {
                    putFolderLearned(this, appLabel, folders.get(hold).label);
                    log("폴더", "'" + appLabel + "'은 이미 '" + folders.get(hold).label + "' 폴더 안");
                    return "✅ '" + appLabel + "'은(는) 이미 '" + CoachPolicy.folderShown(folders.get(hold).label, contents.get(hold)) + "' 폴더에 있어요"
                            + (cacheUsed ? " (기억해 둔 폴더 내용 기준 — 바뀌었으면 '폴더 다시 살펴보고 넣어 줘')." : ".");
                }
                if (pick == null) pick = CoachPolicy.pickFolder(appLabel, names, contents, learned, extra);
            }
            if (pick == null) {
                folderAskApp = appLabel;
                folderAskList = new ArrayList<>(names);
                folderAskAt = System.currentTimeMillis();
                return "❓ 폴더 " + folders.size() + "개를 다 봤는데 '" + appLabel + "'과(와) 비슷한 앱이 든 폴더가 없어요. 어느 폴더에 넣을까요?\n"
                        + "폴더: " + String.join(", ", shownNames(folders, contents)) + "\n폴더 이름만 말해 주세요 — 다음부터는 기억해서 알아서 넣어요.";
            }
            for (HomeIcon f : folders) if (f.label.equals(pick)) target = f;
            why = learned.containsKey(CoachPolicy.norm(appLabel)) ? "전에 정해 주신 곳" : "비슷한 앱이 있는 폴더";
            log("폴더", "알아서 고름: '" + pick + "' (" + why + ")");
        }
        if (target == null) return "폴더를 고르지 못했어요.";
        List<String> fails = new ArrayList<>();
        List<String> moved = moveIntoFolder(java.util.Collections.singletonList(appLabel), target, fails);
        if (moved == null) return "■ 멈췄어요.";
        if (moved.isEmpty()) return "'" + appLabel + "'을(를) '" + target.label + "' 폴더에 넣지 못했어요" + (fails.isEmpty() ? "" : " — " + fails.get(0))
                + ". 🧾 기록 보기에서 어디서 막혔는지 볼 수 있어요.";
        putFolderLearned(this, appLabel, target.label);
        cacheAdd(target, moved);
        return "✅ '" + moved.get(0) + "'을(를) '" + target.label + "' 폴더에 넣었어요" + (why.isEmpty() ? "." : " (" + why + ").");
    }

    private static List<String> shownNames(List<HomeIcon> folders) {
        return shownNames(folders, null);
    }

    private static List<String> shownNames(List<HomeIcon> folders, List<List<String>> contents) {
        List<String> out = new ArrayList<>();
        for (int i = 0; i < folders.size(); i++)
            out.add(CoachPolicy.folderShown(folders.get(i).label, contents != null && i < contents.size() ? contents.get(i) : null));
        return out;
    }

    /** 홈 화면 전체: 폴더 밖 앱(아래 고정 줄 빼고)을 맞는 폴더에. 확인 카드를 보여 준 뒤 폴더마다 한 번에 넣는다. */
    private String tidyHome(List<List<HomeIcon>> pages, List<HomeIcon> folders, List<HomeIcon> apps, java.util.Map<String, String> learned) {
        List<String> names = new ArrayList<>();
        for (HomeIcon f : folders) names.add(f.label);
        List<List<String>> contents = folderContents(folders);
        if (contents == null) return "■ 멈췄어요.";
        List<String[]> moves = new ArrayList<>();
        List<String> unknown = new ArrayList<>();
        for (HomeIcon a : apps) {
            if (a.dock) continue; // 아래 고정 줄은 그대로
            String f = CoachPolicy.pickFolder(a.label, names, contents, learned, appHints(a.label));
            if (f == null) unknown.add(a.label);
            else moves.add(new String[]{a.label, f});
        }
        log("폴더", "정리 계획: " + moves.size() + "개 넣기 · 못 정함 " + unknown);
        if (moves.isEmpty()) {
            localNote = unknown.isEmpty() ? null : "정하지 못한 앱: " + String.join(", ", unknown.subList(0, Math.min(10, unknown.size())));
            return "폴더에 넣을 앱을 정하지 못했어요 — 'BluegateV 업무 폴더에 넣어 줘'처럼 한 번 말해 주시면 기억해서 다음부터 알아서 넣어요.";
        }
        if (!confirm(CoachPolicy.folderPlanText(moves, unknown), false)) return "취소했어요 — 옮기지 않았어요.";
        java.util.LinkedHashMap<String, List<String>> byFolder = new java.util.LinkedHashMap<>();
        for (String[] m : moves) {
            List<String> l = byFolder.get(m[1]);
            if (l == null) byFolder.put(m[1], l = new ArrayList<>());
            l.add(m[0]);
        }
        int done = 0;
        List<String> fails = new ArrayList<>();
        for (java.util.Map.Entry<String, List<String>> e : byFolder.entrySet()) {
            HomeIcon target = null;
            for (HomeIcon f : folders) if (f.label.equals(e.getKey())) target = f;
            if (target == null) continue;
            progress("🗂 '" + e.getKey() + "' 폴더에 " + e.getValue().size() + "개 넣는 중… (" + done + "/" + moves.size() + ")");
            List<String> moved = moveIntoFolder(e.getValue(), target, fails);
            if (moved == null) return "■ 멈췄어요." + (done > 0 ? " (" + done + "개는 넣었어요)" : "");
            done += moved.size();
            cacheAdd(target, moved);
        }
        if (!fails.isEmpty()) localNote = "못 넣은 앱: " + String.join(", ", fails.subList(0, Math.min(8, fails.size())));
        return (done > 0 ? "✅ 앱 " + done + "개를 폴더 " + byFolder.size() + "곳에 넣었어요." : "앱을 폴더에 넣지 못했어요 — 🧾 기록 보기에서 어디서 막혔는지 볼 수 있어요.")
                + (unknown.isEmpty() ? "" : " 정하지 못한 앱 " + unknown.size() + "개는 그대로 뒀어요.");
    }

    /** 홈 키로 첫 쪽에 간 뒤 오른쪽으로 넘기며 쪽마다 아이콘을 읽는다 (최대 8쪽). 멈추면 null. */
    private List<List<HomeIcon>> homePages() {
        List<List<HomeIcon>> out = new ArrayList<>();
        if (!goHome()) return null;
        homePkg = rootPkg();
        log("폴더", "홈 화면 앱: " + homePkg);
        if (homePkg.isEmpty() || getPackageName().equals(homePkg)) return out;
        String lastSig = null;
        for (int pg = 0; pg < 8; pg++) {
            if (planStop) return null;
            List<HomeIcon> icons = homeIcons(pg);
            String sig = iconsSig(icons);
            if (sig.equals(lastSig) || !homePkg.equals(rootPkg())) break; // 더 넘어가지 않음 (끝) 또는 다른 화면
            out.add(icons);
            lastSig = sig;
            scroll("right");
            if (!sleep(700)) return null;
            waitSettle();
        }
        return out;
    }

    private String homePkg = "";

    private boolean goHome() {
        performGlobalAction(GLOBAL_ACTION_HOME);
        if (!sleep(900)) return false;
        waitSettle();
        return !planStop;
    }

    /** 첫 쪽에서 page 번 넘긴 쪽으로. */
    private boolean goPage(int page) {
        if (!goHome()) return false;
        for (int i = 0; i < page; i++) {
            scroll("right");
            if (!sleep(700)) return false;
            waitSettle();
        }
        return true;
    }

    private static String iconsSig(List<HomeIcon> icons) {
        StringBuilder b = new StringBuilder();
        for (HomeIcon h : icons) b.append(h.folder ? 'F' : 'A').append(h.label).append('@').append(h.r.centerX() / 20).append(',').append(h.r.centerY() / 20).append('|');
        return b.toString();
    }

    /** 지금 홈 화면의 앱·폴더 아이콘 (위젯 안은 보지 않음). */
    private List<HomeIcon> homeIcons(int page) {
        List<HomeIcon> out = new ArrayList<>();
        AccessibilityNodeInfo root = appRoot();
        if (root == null) return out;
        int h = getResources().getDisplayMetrics().heightPixels;
        java.util.Set<String> dup = new java.util.HashSet<>();
        ArrayDeque<AccessibilityNodeInfo> q = new ArrayDeque<>();
        q.add(root);
        int seen = 0;
        while (!q.isEmpty() && seen++ < 1500) {
            AccessibilityNodeInfo n = q.poll();
            if (n == null || !n.isVisibleToUser()) continue;
            if (CoachPolicy.lowerCls(n.getClassName()).contains("appwidget")) continue;
            String t = str(n.getText()).trim(), d = str(n.getContentDescription()).trim();
            if ((n.isClickable() || n.isLongClickable()) && !n.isEditable() && (!t.isEmpty() || !d.isEmpty())) {
                String fn = CoachPolicy.folderName(t, d);
                String label = fn != null ? fn : CoachPolicy.iconLabel(t, d);
                if (fn != null || CoachPolicy.homeLabel(label)) {
                    HomeIcon ic = new HomeIcon();
                    ic.label = label;
                    ic.folder = fn != null;
                    ic.page = page;
                    n.getBoundsInScreen(ic.r);
                    ic.dock = ic.r.top > h * 0.80;
                    if (!ic.r.isEmpty() && dup.add((ic.folder ? "F" : "A") + label + "@" + ic.r.centerX() + "," + ic.r.centerY())) out.add(ic);
                    continue; // 아이콘 안쪽은 더 보지 않음
                }
            }
            kids(q, n);
        }
        return out;
    }

    private java.util.Set<String> labelSet() {
        java.util.Set<String> s = new java.util.HashSet<>();
        for (HomeIcon h : homeIcons(0)) s.add(h.label);
        return s;
    }

    private boolean folderFresh, cacheUsed;

    private static String folderKey(HomeIcon f) {
        return f.label.isEmpty() ? "#" + f.page + ":" + f.r.centerX() / 40 + "," + f.r.centerY() / 40 : f.label;
    }

    /** 넣은 앱을 그 폴더의 기억에 더한다. */
    private void cacheAdd(HomeIcon folder, List<String> moved) {
        java.util.Map<String, List<String>> m = folderCache(this);
        List<String> l = m.get(folderKey(folder));
        if (l == null) return; // 기억이 없으면 다음에 읽을 때
        for (String a : moved) if (!l.contains(a)) l.add(a);
        putFolderCache(this, folderKey(folder), l);
    }

    /** 이름 밖의 분류 단서: 설치된 앱에서 찾아 안드로이드 앱 분류·패키지 이름. */
    private List<Integer> appHints(String label) {
        String pkg = CoachPolicy.matchApp(apps(), null, label);
        int cat = -1;
        if (pkg != null && android.os.Build.VERSION.SDK_INT >= 26) {
            try {
                cat = getPackageManager().getApplicationInfo(pkg, 0).category;
            } catch (Exception ignored) {
                cat = -1;
            }
        }
        List<Integer> k = CoachPolicy.pkgKinds(pkg == null ? "" : pkg, cat);
        if (!k.isEmpty()) log("폴더", "'" + label + "' 단서: 앱 분류 " + cat + " · 패키지 " + (pkg == null ? "못 찾음" : pkg));
        return k;
    }

    /** 폴더 안의 앱 이름 (기억이 있으면 바로, 없으면 하나씩 열어 읽고 기억 — 처음 한 번만 오래 걸림). 멈추면 null. */
    private List<List<String>> folderContents(List<HomeIcon> folders) {
        List<List<String>> out = new ArrayList<>();
        java.util.Map<String, List<String>> cache = folderFresh ? new java.util.HashMap<>() : folderCache(this);
        int need = 0;
        for (HomeIcon f : folders) if (!cache.containsKey(folderKey(f))) need++;
        cacheUsed = need < folders.size();
        log("폴더", "폴더 안 기억 " + (folders.size() - need) + "개 · 새로 읽을 것 " + need + "개");
        int cur = -1, k = 0;
        java.util.Set<String> before = null;
        for (int i = 0; i < folders.size(); i++) {
            if (planStop) return null;
            HomeIcon f = folders.get(i);
            List<String> known = cache.get(folderKey(f));
            if (known != null) {
                out.add(known);
                continue;
            }
            if (i >= 20) {
                out.add(new ArrayList<>());
                continue;
            }
            k++;
            progress("🗂 폴더 안 살펴보는 중… " + k + "/" + need + " (처음 한 번만 — 다음부터는 기억해서 바로)");
            if (f.page != cur) {
                if (!goPage(f.page)) return null;
                cur = f.page;
                before = null;
            }
            if (before == null) before = labelSet(); // 같은 쪽은 한 번만
            if (!openFolder(f)) {
                out.add(new ArrayList<>());
                continue;
            }
            List<String> in = new ArrayList<>();
            Rect first = null;
            for (HomeIcon h : homeIcons(f.page))
                if (!h.folder && !before.contains(h.label) && CoachPolicy.homeLabel(h.label)) {
                    in.add(h.label);
                    if (first == null) first = new Rect(h.r);
                }
            if (first != null) folderMore(in, before, f.page, first);
            out.add(in);
            if (!in.isEmpty()) putFolderCache(this, folderKey(f), in);
            log("폴더", "'" + CoachPolicy.folderShown(f.label, in) + "' 안: " + in);
            performGlobalAction(GLOBAL_ACTION_BACK);
            if (!sleep(600)) return null;
        }
        return out;
    }

    /**
     * 1.22 폴더 안이 여러 쪽이면(찰스님 '비즈니스' 폴더 점 2개) 접근성 '앞으로 넘기기'로 넘기며 더 읽는다. 손짓·누르기 없음 (최대 4쪽).
     * 넘길 곳은 폴더 안 첫 앱을 품은 가장 작은 넘김 칸, 화면의 70% 넘게 큰 것(뒤의 홈 화면)은 쓰지 않는다.
     */
    private void folderMore(List<String> in, java.util.Set<String> before, int page, Rect first) {
        for (int p = 0; p < 4 && !planStop; p++) {
            AccessibilityNodeInfo sc = scrollerAt(first.centerX(), first.centerY(), 0.7);
            if (sc == null) return;
            boolean ok;
            try {
                ok = sc.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD);
            } catch (RuntimeException e) {
                ok = false;
            }
            if (!ok || !sleep(700)) return;
            int added = 0;
            for (HomeIcon h : homeIcons(page))
                if (!h.folder && !before.contains(h.label) && CoachPolicy.homeLabel(h.label) && !in.contains(h.label)) {
                    in.add(h.label);
                    added++;
                }
            log("폴더", "폴더 안 " + (p + 2) + "쪽: 앱 " + added + "개 더");
            if (added == 0) return;
        }
    }

    /** (x,y)를 품은 넘김 칸 중 가장 작은 것 (화면 넓이의 maxPart 넘으면 제외). */
    private AccessibilityNodeInfo scrollerAt(int x, int y, double maxPart) {
        AccessibilityNodeInfo root = appRoot();
        if (root == null) return null;
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        long screen = (long) dm.widthPixels * dm.heightPixels;
        AccessibilityNodeInfo best = null;
        long bestArea = Long.MAX_VALUE;
        ArrayDeque<AccessibilityNodeInfo> q = new ArrayDeque<>();
        q.add(root);
        Rect r = new Rect();
        int seen = 0;
        while (!q.isEmpty() && seen++ < 800) {
            AccessibilityNodeInfo n = q.poll();
            if (n == null || !n.isVisibleToUser()) continue;
            if (n.isScrollable()) {
                n.getBoundsInScreen(r);
                long area = (long) r.width() * r.height();
                if (r.contains(x, y) && area < bestArea && area <= screen * maxPart) {
                    best = n;
                    bestArea = area;
                }
            }
            kids(q, n);
        }
        return best;
    }

    /** 폴더 아이콘을 눌러 연다 (이름으로 다시 찾고, 이름이 없으면 그 자리). */
    private boolean openFolder(HomeIcon f) {
        HomeIcon now = null;
        for (HomeIcon h : homeIcons(f.page))
            if (h.folder && (f.label.isEmpty() ? Math.abs(h.r.centerX() - f.r.centerX()) < 40 && Math.abs(h.r.centerY() - f.r.centerY()) < 40
                    : h.label.equals(f.label))) now = h;
        if (now == null) {
            log("폴더", "'" + f.label + "' 폴더가 그 자리에 없음");
            return false; // 엉뚱한 앱을 열지 않게
        }
        Rect rc = now.r;
        AccessibilityNodeInfo n = nodeAt(rc.centerX(), rc.centerY());
        boolean ok = n != null && n.getPackageName() != null && !getPackageName().contentEquals(n.getPackageName())
                ? press(n, rc.centerX(), rc.centerY(), false) : tap(rc.centerX(), rc.centerY());
        if (!ok || !sleep(900)) return false;
        waitSettle();
        return true;
    }

    /**
     * 폴더를 열고 [+ 앱 추가] → 앱을 골라(안 보이면 검색 칸에 이름) → [완료]. + 단추가 없으면 같은 쪽에 보이는 앱을 폴더 위로 끌어다 놓는다.
     * 넣은 앱 이름 목록, 멈추면 null.
     */
    private List<String> moveIntoFolder(List<String> apps, HomeIcon folder, List<String> fails) {
        List<String> moved = new ArrayList<>();
        if (!goPage(folder.page)) return null;
        java.util.Set<String> before = labelSet();
        if (!openFolder(folder)) {
            log("폴더", "'" + folder.label + "' 폴더를 열지 못함");
            fails.addAll(apps);
            return moved;
        }
        AccessibilityNodeInfo add = findButton("앱 추가", "Add apps", "Add app", "추가", "Add", "+");
        if (add == null) add = findDescLike("추가", "add");
        log("폴더", "'" + folder.label + "' 열림 · 앱 추가 단추 " + (add == null ? "없음 — 화면: " + screenDiag() : "찾음 '" + CoachPolicy.cut(texts(add), 20) + "'"));
        if (add == null) { // 끌어다 놓기로
            performGlobalAction(GLOBAL_ACTION_BACK);
            if (!sleep(600)) return null;
            for (String a : apps) {
                String r = dragIntoFolder(a, folder);
                if (r == null) moved.add(a);
                else {
                    fails.add(a);
                    log("폴더", "'" + a + "' 끌어다 놓기: " + r);
                }
                if (planStop) return null;
            }
            return moved;
        }
        Rect rc = new Rect();
        add.getBoundsInScreen(rc);
        if (!press(add, rc.centerX(), rc.centerY(), false) || !sleep(1200)) return planStop ? null : moved;
        waitSettle();
        int picked = 0;
        List<String> pickedNames = new ArrayList<>();
        for (String a : apps) {
            if (planStop) return null;
            AccessibilityNodeInfo row = pickerApp(a);
            boolean searched = false;
            if (row == null) {
                AccessibilityNodeInfo box = editBox();
                if (box != null && setText(box, a)) {
                    searched = true;
                    if (!sleep(1000)) return null;
                    row = pickerApp(a);
                }
            }
            if (row == null) {
                log("폴더", "앱 고르는 화면에서 '" + a + "' 못 찾음" + (searched ? " (검색해도)" : "") + " — 화면: " + screenDiag());
                fails.add(a);
                continue;
            }
            Boolean was = checkedOf(row);
            if (Boolean.TRUE.equals(was)) { // 이미 이 폴더에 있음
                pickedNames.add(a);
                continue;
            }
            row.getBoundsInScreen(rc);
            press(row, rc.centerX(), rc.centerY(), false);
            if (!sleep(400)) return null;
            AccessibilityNodeInfo again = pickerApp(a);
            Boolean ck = again == null ? null : checkedOf(again);
            log("폴더", "고르기 '" + a + "': 체크 " + ck);
            if (Boolean.FALSE.equals(ck)) {
                fails.add(a);
                continue;
            }
            picked++;
            pickedNames.add(a);
        }
        AccessibilityNodeInfo ok = findButton("완료", "Done", "추가", "Add", "확인", "OK");
        if (ok != null && CoachPolicy.danger(texts(ok))) ok = null;
        log("폴더", "고름 " + picked + "개 · 완료 단추 " + (ok == null ? "없음 — 화면: " + screenDiag() : "'" + CoachPolicy.cut(texts(ok), 20) + "'"));
        if (ok == null) {
            performGlobalAction(GLOBAL_ACTION_BACK);
            sleep(500);
            fails.addAll(pickedNames);
            return moved;
        }
        ok.getBoundsInScreen(rc);
        press(ok, rc.centerX(), rc.centerY(), false);
        if (!sleep(1000)) return null;
        waitSettle();
        // 확인: 폴더가 열린 채(폴더 안 + 뒤 홈 화면)와 닫은 뒤(홈 화면만)의 같은 이름 수를 비교 — 열렸을 때 더 많으면 폴더 안에 있다
        java.util.Map<String, Integer> open = new HashMap<>();
        for (String a : pickedNames) open.put(a, countIcons(a, folder.page));
        performGlobalAction(GLOBAL_ACTION_BACK); // 폴더 닫기
        if (!sleep(700)) return null;
        for (String a : pickedNames) {
            int o = open.get(a), c = countIcons(a, folder.page);
            boolean wasHere = false;
            for (String l : before) if (CoachPolicy.appScore(l, a) > 0) wasHere = true;
            boolean in = o > c || (wasHere && c == 0) || (!wasHere && o == 0 && c == 0);
            log("폴더", "'" + a + "' 확인: 폴더 열림 " + o + "개 · 닫힘 " + c + "개" + (wasHere ? " · 이 쪽에 있던 앱" : "")
                    + (in ? (o == 0 && c == 0 ? " → 넣음(화면으로 확인은 못 함)" : " → 넣음") : " → 안 들어감"));
            if (in) moved.add(a);
            else fails.add(a);
        }
        return moved;
    }

    /** 지금 화면에서 그 앱 이름 아이콘 수 (같은 이름 먼저, 없으면 비슷한 이름). */
    private int countIcons(String app, int page) {
        int exact = 0, near = 0;
        for (HomeIcon h : homeIcons(page)) {
            if (h.folder) continue;
            int sc = CoachPolicy.appScore(h.label, app);
            if (sc >= 2) exact++;
            else if (sc > 0) near++;
        }
        return exact > 0 ? exact : near;
    }

    /** 앱 고르는 화면에서 그 앱 줄 (가장 잘 맞는 이름, 같으면 짧은 이름). */
    private AccessibilityNodeInfo pickerApp(String want) {
        AccessibilityNodeInfo root = appRoot();
        if (root == null) return null;
        AccessibilityNodeInfo best = null;
        int bestSc = 0, bestLen = Integer.MAX_VALUE;
        ArrayDeque<AccessibilityNodeInfo> q = new ArrayDeque<>();
        q.add(root);
        int seen = 0;
        while (!q.isEmpty() && seen++ < 1500) {
            AccessibilityNodeInfo n = q.poll();
            if (n == null || !n.isVisibleToUser()) continue;
            if (!n.isEditable()) {
                String l = CoachPolicy.iconLabel(str(n.getText()), str(n.getContentDescription()));
                int sc = CoachPolicy.appScore(l, want);
                if (sc > bestSc || (sc == bestSc && sc > 0 && l.length() < bestLen)) {
                    AccessibilityNodeInfo row = n;
                    while (row != null && !row.isClickable() && !row.isCheckable()) row = row.getParent();
                    if (row != null) {
                        best = row;
                        bestSc = sc;
                        bestLen = l.length();
                    }
                }
            }
            kids(q, n);
        }
        return best;
    }

    private AccessibilityNodeInfo editBox() {
        AccessibilityNodeInfo root = appRoot();
        if (root == null) return null;
        ArrayDeque<AccessibilityNodeInfo> q = new ArrayDeque<>();
        q.add(root);
        int seen = 0;
        while (!q.isEmpty() && seen++ < 800) {
            AccessibilityNodeInfo n = q.poll();
            if (n == null || !n.isVisibleToUser()) continue;
            if (n.isEditable() && !n.isPassword()) return n;
            kids(q, n);
        }
        return null;
    }

    private boolean setText(AccessibilityNodeInfo n, String text) {
        Bundle args = new Bundle();
        args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text);
        try {
            if (!n.isFocused()) n.performAction(AccessibilityNodeInfo.ACTION_FOCUS);
            return n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args);
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** 글·설명에 그 말이 든 누를 수 있는 것 (예: 설명 '앱 추가'인 + 단추). */
    private AccessibilityNodeInfo findDescLike(String... words) {
        AccessibilityNodeInfo root = appRoot();
        if (root == null) return null;
        ArrayDeque<AccessibilityNodeInfo> q = new ArrayDeque<>();
        q.add(root);
        int seen = 0;
        while (!q.isEmpty() && seen++ < 1200) {
            AccessibilityNodeInfo n = q.poll();
            if (n == null || !n.isVisibleToUser()) continue;
            if (n.isClickable() && !n.isEditable()) {
                String x = (str(n.getText()) + " " + str(n.getContentDescription())).toLowerCase(Locale.ROOT);
                for (String w : words) if (x.contains(w.toLowerCase(Locale.ROOT)) && x.trim().length() <= 20 && !CoachPolicy.danger(x)) return n;
            }
            kids(q, n);
        }
        return null;
    }

    /** + 단추가 없을 때: 같은 쪽에 보이는 앱 아이콘을 길게 눌러 폴더 위로 끌어다 놓는다 (안드로이드 8 이상). 되면 null. */
    private String dragIntoFolder(String app, HomeIcon folder) {
        if (android.os.Build.VERSION.SDK_INT < 26) return "안드로이드 8 이상에서만 끌어다 놓을 수 있어요";
        if (!goPage(folder.page)) return "멈춤";
        HomeIcon a = null, f = null;
        for (HomeIcon h : homeIcons(folder.page)) {
            if (!h.folder && CoachPolicy.appScore(h.label, app) > 0 && (a == null || CoachPolicy.appScore(h.label, app) > CoachPolicy.appScore(a.label, app))) a = h;
            if (h.folder && (folder.label.isEmpty() ? h.r.equals(folder.r) : h.label.equals(folder.label))) f = h;
        }
        if (a == null) return "앱이 폴더와 같은 쪽에 없음";
        if (f == null) f = folder;
        int x1 = a.r.centerX(), y1 = a.r.centerY(), x2 = f.r.centerX(), y2 = f.r.centerY();
        Path p1 = new Path();
        p1.moveTo(x1, y1);
        GestureDescription.StrokeDescription hold = new GestureDescription.StrokeDescription(p1, 0, 900, true);
        Path p2 = new Path();
        p2.moveTo(x1, y1);
        p2.lineTo(x2, y2);
        GestureDescription.StrokeDescription move = hold.continueStroke(p2, 0, 900, true);
        Path p3 = new Path();
        p3.moveTo(x2, y2);
        GestureDescription.StrokeDescription stay = move.continueStroke(p3, 0, 900, false);
        boolean ok = gesture(new GestureDescription.Builder().addStroke(hold).build(), x1, y1)
                && gesture(new GestureDescription.Builder().addStroke(move).build(), x1, y1)
                && gesture(new GestureDescription.Builder().addStroke(stay).build(), x2, y2);
        if (!ok || !sleep(900)) return "끌기 실패";
        waitSettle();
        for (HomeIcon h : homeIcons(folder.page)) if (!h.folder && h.label.equals(a.label)) return "놓은 뒤에도 앱이 홈 화면에 그대로";
        log("폴더", "'" + a.label + "' 끌어다 놓기 됨");
        return null;
    }

    // ---------- 1.12 이어서 대화 ----------

    /** 일이 끝났을 때: 기록(최근 3번)하고, 이어서 대화가 켜져 있으면 결과를 읽을 틈을 준 뒤 아래 막대로 다시 듣는다. */
    private void afterTask(String heard, String result) {
        afterTask(heard, result, CoachTalk.finished(result));
    }

    private void afterTask(String heard, String result, boolean done) {
        taskEndAt = System.currentTimeMillis();
        taskPkg = currentPkg();
        if (chatJob) chatAt = taskEndAt;
        task = new CoachTalk.Task(taskSaid.isEmpty() ? heard : taskSaid, result, taskEndAt, !done); // 1.31 끝나기 전까지는 이어서 하는 말로
        synchronized (history) {
            String h = CoachPolicy.cut(heard == null ? "" : heard, 200), e = CoachPolicy.cut(result == null ? "" : result, 300);
            history.addLast(chatJob ? new String[]{h, e, "대화"} : new String[]{h, e}); // 1.39 대화 앱 일은 다른 부탁에 딸려 나가지 않는다
            while (history.size() > 3) history.removeFirst();
        }
        int most = done ? 10 : 30; // 1.31 일이 끝나기 전에는 더 오래 이어서 듣는다
        if (!talk || !follow(this) || planStop || talkTurns >= most) {
            if (talkTurns >= most) endTalk();
            return;
        }
        talkTurns++;
        main.postDelayed(this::openFollow, CoachPolicy.followDelayMs(result));
    }

    private void openFollow() {
        if (!talk || planRunning || confirmQ != null || !on(this) || teaching) return;
        if (reading() || tts != null && tts.isSpeaking()) { // 🔊 듣기로 읽는 중이면 다 읽은 뒤에
            main.postDelayed(this::openFollow, 600);
            return;
        }
        Intent i = new Intent(this, CoachAskActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION)
                .putExtra(CoachAskActivity.EXTRA_VOICE, true).putExtra(CoachAskActivity.EXTRA_FOLLOW, true);
        try {
            startActivity(i); // 결과 말풍선은 그대로 두고 아래 막대만
        } catch (RuntimeException e) {
            endTalk();
        }
    }

    private JSONArray historyJson() {
        JSONArray a = new JSONArray();
        synchronized (history) {
            for (String[] h : history) {
                try {
                    a.put(new JSONObject().put("said", h[0]).put("result", h[1]).put(CoachPrivate.MARK, h.length > 2));
                } catch (Exception ignored) {
                    // 넣을 수 없는 값 없음
                }
            }
        }
        return a;
    }

    /** 지금 앞에 열린 카톡 방 이름 (시키기 막대가 닫히고 카톡이 앞에 오기를 잠깐 기다린다). 없으면 빈 글. */
    private String currentKakaoRoom() {
        int h = getResources().getDisplayMetrics().heightPixels;
        for (int i = 0; i < 4; i++) {
            waitSettle();
            Screen f = scanAll();
            if (f != null) return CoachPolicy.currentRoom(f.nodes, h);
            if (!sleep(300)) return "";
        }
        return "";
    }

    private void openAsk() {
        talkTurns = 0;
        hideBalloon();
        Intent i = new Intent(this, CoachAskActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION)
                .putExtra(CoachAskActivity.EXTRA_VOICE, true); // 1.6: 바로 아래 막대로 듣는다 (⌨ 로 글쓰기)
        try {
            startActivity(i);
        } catch (RuntimeException e) {
            Toast.makeText(this, "시키기 창을 열 수 없어요", Toast.LENGTH_SHORT).show();
        }
    }

    /** 🔊 듣기 — 누를 때만 읽어 준다 (여성 목소리 우선, TtsPick). */
    private void speak() {
        speakText((bTitle == null ? "" : bTitle.getText() + ". ") + (bText == null ? "" : bText.getText()));
    }

    private void speakText(String said) {
        String text = said.replaceAll("[\\p{So}\\p{Cn}]", "").trim();
        if (text.isEmpty() && aloudText == null) return;
        if (tts == null) {
            ttsPending = text.isEmpty() ? null : text;
            tts = new TextToSpeech(getApplicationContext(), status -> main.post(() -> {
                ttsReady = status == TextToSpeech.SUCCESS;
                if (tts == null) return;
                if (ttsReady) {
                    pickVoice();
                    if (ttsPending != null && say(ttsPending)) ownStarts(ttsPending);
                }
                ttsPending = null;
                aloudGo();
            }));
            return;
        }
        if (text.isEmpty()) {
            if (ttsReady) aloudGo();
            return;
        }
        if (aloudText != null) hushAloud();
        if (ttsReady && ttsInside) {
            pickVoice();
            ttsInside = false;
        }
        if (!ttsReady) ttsPending = text;
        else if (say(text)) ownStarts(text);
    }

    // ---------- 1.69 "말로 해 줘"라고 하신 일의 답만 스스로 읽는다 (연락 창구 d769) ----------

    private volatile boolean talkSeen; // 이 일을 하며 대화·메일·전화 화면을 봄
    private volatile boolean speakEnd; // 마지막 답에 speak:true 가 붙음
    private String aloudText;          // 읽으려고 기다리는 글 (null = 없음)
    private boolean aloudOn, aloudIn, ttsInside;
    private long aloudAt;

    /** secret = 대화·메일·전화에서 나온 글: 폰 안에서 소리를 만드는 목소리로만, 없으면 읽지 않는다. (메인 스레드) */
    void sayAloud(String said, boolean secret) {
        String text = CoachPolicy.cut(said.replaceAll("[\\p{So}\\p{Cn}]", " "), 1500);
        String no = listening() ? "말씀을 듣는 중" : onCall() ? "전화 중" : "";
        if (text.isEmpty() || !no.isEmpty()) {
            if (!no.isEmpty()) log("소리", "읽지 않음 — " + no);
            return;
        }
        aloudText = text;
        aloudIn = secret;
        aloudOn = true;
        aloudAt = android.os.SystemClock.elapsedRealtime();
        speakText("");
    }

    private void aloudGo() {
        if (aloudText != null && ttsReady && callRoute() && android.os.SystemClock.elapsedRealtime() - aloudAt < 1_500) { // 1.70 이어폰이 통화용 소리길에서 돌아온 뒤에 (읽다가 소리가 바뀌지 않게)
            main.postDelayed(this::aloudGo, 150);
            return;
        }
        String text = aloudText;
        aloudText = null;
        if (text == null) return;
        String no = !ttsReady ? "폰의 읽어 주기를 쓸 수 없음" : listening() ? "말씀을 듣는 중" : aloudIn && !insideVoice() ? "폰 안 목소리가 없음 (대화 글이라 인터넷 목소리로는 읽지 않음)" : "";
        if (no.isEmpty()) {
            if (!aloudIn && ttsInside) {
                pickVoice();
                ttsInside = false;
            }
            aloudAt = android.os.SystemClock.elapsedRealtime();
            if (!say(text)) no = "폰이 읽지 못함";
        }
        if (!no.isEmpty()) aloudOn = false;
        log("소리", no.isEmpty() ? "답을 읽어 드림 (" + text.length() + "자" + (aloudIn ? " · 폰 안 목소리" : "") + ")" : "읽지 않음 — " + no);
        if (no.isEmpty()) ownStarts(text);
    }

    // ---------- 1.70 읽는 동안: 소리길 기록 · 말로 끊기 (연락 창구 1ffc) ----------

    private Object ownFocus;       // 코치가 스스로 읽는 동안 다른 앱의 음악을 잠깐 줄이는 소리 초점

    /** 답 하나를 한 번에 읽는다. 초점은 말하기 전에 한 번 잡고, 다 읽은 뒤 한 번 놓는다 (연락 창구 4610 — 읽다가 크기가 바뀌지 않게). */
    private boolean say(String text) {
        focusOwn();
        if (tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "coach") == TextToSpeech.SUCCESS) return true;
        if (ownText == null) unfocusOwn();
        return false;
    }

    private void focusOwn() {
        android.media.AudioManager am = (android.media.AudioManager) getSystemService(AUDIO_SERVICE);
        if (am == null || ownFocus != null || android.os.Build.VERSION.SDK_INT < 26) return;
        try {
            android.media.AudioFocusRequest r = new android.media.AudioFocusRequest.Builder(android.media.AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                    .setAudioAttributes(new android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_ASSISTANT)
                            .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH).build()).build();
            am.requestAudioFocus(r);
            ownFocus = r;
        } catch (RuntimeException ignored) {
            // 초점 없이도 읽는다
        }
    }

    private void unfocusOwn() {
        Object f = ownFocus;
        ownFocus = null;
        android.media.AudioManager am = f == null ? null : (android.media.AudioManager) getSystemService(AUDIO_SERVICE);
        if (am != null) am.abandonAudioFocusRequest((android.media.AudioFocusRequest) f);
    }

    private CoachHush hushing;     // 지금 듣는 것 (말풍선 것이든 코치 것이든 하나)
    private String ownText;        // 코치가 스스로 읽는 글 (null = 아님)
    private String route;          // 읽는 동안 살피는 소리길 (null = 살피지 않음)
    private long readAt;

    static boolean hushOn(Context c) {
        return prefs(c).getBoolean("hush_on", true);
    }

    static void setHushOn(Context c, boolean on) {
        prefs(c).edit().putBoolean("hush_on", on).remove("hush_bad").remove("hush_once").remove("hush_why").apply();
        if (!on) hushStop();
    }

    /** 통화용 소리길인지 (이 앱은 쓰지 않는다 — 폰의 음성 인식이나 다른 앱이 이어폰을 통화용으로 돌려 둔 동안). */
    private boolean callRoute() {
        android.media.AudioManager am = (android.media.AudioManager) getSystemService(AUDIO_SERVICE);
        return am != null && (am.getMode() == android.media.AudioManager.MODE_IN_COMMUNICATION || am.isBluetoothScoOn());
    }

    /** 지금 소리가 나가는 곳과 소리길 (장치 이름은 적지 않는다). */
    private String soundRoute() {
        android.media.AudioManager am = (android.media.AudioManager) getSystemService(AUDIO_SERVICE);
        if (am == null) return "모름";
        StringBuilder b = new StringBuilder();
        List<android.media.AudioDeviceInfo> to = new ArrayList<>();
        try {
            if (android.os.Build.VERSION.SDK_INT >= 33) to = am.getAudioDevicesForAttributes(new android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_MEDIA).build());
        } catch (RuntimeException ignored) {
            // 모름
        }
        for (android.media.AudioDeviceInfo d : to) b.append(b.length() > 0 ? "+" : "").append(CoachHush.device(d.getType()));
        if (b.length() == 0) b.append("어디로 나가는지 모름");
        return b.append(am.getMode() == 0 ? " · 보통 소리길" : am.getMode() == 3 ? " · 통화용 소리길" : " · 전화").append(am.isBluetoothScoOn() ? "(블루투스 통화)" : "").toString();
    }

    /** 읽기 시작: 목소리와 소리길을 적고, 읽는 동안 바뀌면 몇 초에 바뀌었는지 적는다. 읽는 글은 적지 않는다. */
    static void readingStarts(String voice) {
        CoachService s = instance;
        if (s == null) return;
        s.readAt = android.os.SystemClock.elapsedRealtime();
        s.route = s.soundRoute();
        s.log("소리", "읽기 시작 — " + voice + " · " + s.route);
        s.main.removeCallbacks(s.routeTick);
        s.main.postDelayed(s.routeTick, 400);
    }

    static void readingEnds() {
        CoachService s = instance;
        if (s == null || s.route == null || s.ownText != null) return; // 코치가 아직 읽는 중이면 그대로 살핀다
        s.route = null;
        s.main.removeCallbacks(s.routeTick);
    }

    private final Runnable routeTick = this::routeCheck;

    private void routeCheck() {
        if (route == null) return;
        String now = soundRoute();
        long t = android.os.SystemClock.elapsedRealtime() - readAt;
        if (!now.equals(route)) log("소리", String.format(Locale.ROOT, "읽는 중 %.1f초에 소리길이 바뀜: ", t / 1000f) + route + " → " + now);
        route = now;
        if (ownText != null && t > 700 && (tts == null || !tts.isSpeaking())) {
            ownText = null;
            unfocusOwn();
            hushStop();
            readingEnds();
            return;
        }
        main.postDelayed(routeTick, 400);
    }

    /** 코치가 스스로 읽기 시작함 (시키기 답·🔊 듣기). */
    private void ownStarts(String text) {
        ownText = text;
        String voice = "폰 목소리";
        try {
            android.speech.tts.Voice v = tts.getVoice();
            if (v != null) voice += " " + v.getName() + (v.isNetworkConnectionRequired() ? " (인터넷)" : " (폰 안)");
        } catch (RuntimeException ignored) {
            // 이름을 모름
        }
        readingStarts(voice);
        hushStop();
        hush(this::ownHeard);
    }

    /** 스스로 읽는 동안 들은 말: 끊는 말이면 멈추고 true. */
    private boolean ownHeard(String heard) {
        String w = ownText == null ? "" : CoachHush.word(heard, ownText);
        if (w.isEmpty()) return false;
        ownText = null;
        aloudOn = false;
        aloudText = null;
        if (tts != null) tts.stop();
        unfocusOwn();
        readingEnds();
        hushed(w);
        if (confirmQ == null && !planRunning) endTalk(); // 이어서 듣는 막대도 열지 않는다
        return true;
    }

    /** 말로 끊었음 (들은 말 전체는 적지 않는다). */
    static void hushed(String word) {
        CoachService s = instance;
        if (s == null) return;
        prefs(s).edit().remove("hush_once").apply(); // 잘 되는 폰
        s.log("소리", "말씀으로 읽기를 멈춤" + (word.isEmpty() ? "" : " ('" + CoachPolicy.cut(word, 12) + "')"));
    }

    /** 이 폰에서는 읽는 소리를 건드리거나 되지 않음: 두 번 이어지면 일주일 쉰다 (설정을 껐다 켜면 다시 해 본다). 한 번은 우연일 수 있다. */
    static void hushBad(String why) {
        CoachService s = instance;
        if (s == null) return;
        int v = version(s);
        boolean again = prefs(s).getBoolean("hush_once", false) && prefs(s).getInt("hush_ver", 0) == v;
        android.content.SharedPreferences.Editor e = prefs(s).edit().putBoolean("hush_once", !again).putInt("hush_ver", v).putString("hush_why", why);
        if (again) e.putLong("hush_bad", System.currentTimeMillis());
        e.apply();
        s.log("소리", "말로 끊기를 쉼 — " + why + (again ? " (또 그래서 일주일 쉼. 설정을 껐다 켜시면 다시 해 봄)" : ""));
    }

    private static int version(Context c) {
        try {
            return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionCode;
        } catch (android.content.pm.PackageManager.NameNotFoundException e) {
            return 0;
        }
    }

    /** 1.72 말로 끊기를 쉬는 중이면 언제까지인지, 아니면 0. 업데이트하신 뒤에는 한 번 다시 해 본다. */
    static long hushRest(Context c) {
        long bad = prefs(c).getLong("hush_bad", 0), now = System.currentTimeMillis();
        return bad == 0 || now < bad || now - bad >= HUSH_REST || prefs(c).getInt("hush_ver", 0) != version(c) ? 0 : bad + HUSH_REST;
    }

    private static final long HUSH_REST = 7 * 86_400_000L;
    private long hushSaid; // 쉬는 중이라고 적은 때

    /** 1.72 설정에 보여 드릴 한 줄 ("" = 드릴 말씀 없음). */
    static String hushNote(Context c) {
        String why = prefs(c).getString("hush_why", "");
        long to = hushRest(c);
        if (!hushOn(c)) return "";
        if (to > 0) return "⚠ 지금은 쉬는 중이에요 — " + why + ". " + new java.text.SimpleDateFormat("M월 d일", Locale.KOREA).format(new java.util.Date(to)) + "까지 쉬어요. 위 스위치를 껐다 켜시면 바로 다시 해 봐요.";
        return why.isEmpty() ? "" : why.equals("ok") ? "✅ 지난번 읽을 때 말씀을 잘 알아들었어요." : "⚠ 지난번에는 듣지 못했어요 — " + why + ".";
    }

    /** 메인: 읽는 동안 듣기 시작. 못 하는 때면 null. */
    static CoachHush hush(CoachHush.Ear ear) {
        return hush(ear, why -> {
        });
    }

    /** told (1.72): 듣기 시작하면 "", 못 들으면 짧은 까닭 (no_model·resting·mic_busy·screen·off·error). */
    static CoachHush hush(CoachHush.Ear ear, java.util.function.Consumer<String> told) {
        CoachService s = instance;
        if (s == null) return null;
        if (!hushOn(s)) {
            told.accept("off");
            return null;
        }
        if (hushRest(s) > 0) {
            long now = android.os.SystemClock.elapsedRealtime();
            if (s.hushSaid == 0 || now - s.hushSaid > 600_000) { // 말없이 쉬지 않는다
                s.hushSaid = now;
                s.log("소리", "말로 끊기는 쉬는 중 — " + prefs(s).getString("hush_why", "") + " (설정을 껐다 켜시면 다시 해 봄)");
            }
            told.accept("resting");
            return null;
        }
        hushStop();
        CoachHush h = new CoachHush(s, ear, new CoachHush.Out() {
            @Override
            public void off(String why, boolean bad) {
                if (bad) hushBad(why);
                else {
                    s.log("소리", "말로 끊기를 쉼 — " + why);
                    if (!passing) prefs(s).edit().putString("hush_why", why).apply();
                }
            }

            private boolean passing; // 그때 화면이나 전화 때문일 뿐 고칠 것이 아님

            @Override
            public void code(String code) {
                passing = code.equals("screen");
                told.accept(code);
            }

            @Override
            public void deaf(int secs) {
                String e = LivePreview.liveErrs;
                s.log("소리", "말로 끊기: 소리가 " + secs + "초 들어왔는데 글이 한 번도 안 나옴" + (e.isEmpty() ? "" : " (인식 " + e + ")"));
                prefs(s).edit().putString("hush_why", "마이크는 켜졌는데 폰 안 인식이 글을 주지 않음").apply();
                told.accept("error");
            }

            @Override
            public void ended(int secs, int loud, int texts) {
                s.log("소리", "말로 끊기 듣기 끝 — " + secs + "초 들음 · 소리 난 시간 " + loud + "초 · 글 나온 횟수 " + texts);
                if (texts > 0 && secs >= 3) prefs(s).edit().putString("hush_why", "ok").remove("hush_once").apply(); // 이 폰에서 된다
            }

            @Override
            public String no() {
                String b = s.money() ? "금융 앱" : s.pointBlock();
                return !b.isEmpty() ? b + "에서는 듣지 않음" : s.onCall() ? "전화 중" : s.listening() ? "다른 듣기가 켜짐" : "";
            }

            @Override
            public void started() {
                s.log("소리", "말로 끊기 듣는 중 (폰 몸체 마이크 · 폰 안 인식)");
                told.accept("");
            }
        });
        s.hushing = h.on() ? h : null;
        return s.hushing;
    }

    /** 다른 듣기가 마이크를 쓰기 전에, 또는 읽기가 끝나면. */
    static void hushStop() {
        CoachService s = instance;
        CoachHush h = s == null ? null : s.hushing;
        if (h == null) return;
        s.hushing = null;
        h.stop();
    }

    /** 1.70 '알겠어 고마워'·'응 알겠어 그만'처럼 끊는 말뿐인지 (코치가 물어본 것의 답이 될 수 있는 때는 아니다. '알겠어'만이면 하던 일은 남긴다). */
    static boolean justStop(String t) {
        CoachService s = instance;
        return s != null && !s.teaching && !s.planRunning && s.confirmQ == null && CoachHush.only(t) && !CoachPolicy.ack(t) && !waitingAnswer() && !pcWaitingAnswer()
                && (s.task == null || !CoachTalk.asked(s.task) && !s.task.end.matches(".*(\\?|까요|하세요|주세요).*"));
    }

    private boolean insideVoice() {
        ttsInside = true; // 다음에 다른 글을 읽을 때 목소리를 다시 고르게
        try {
            Map<String, android.speech.tts.Voice> byName = new HashMap<>();
            TtsPick.Cand c = TtsPick.inside(voices(byName), "ko-KR");
            return c != null && tts.setVoice(byName.get(c.name)) == TextToSpeech.SUCCESS;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** 스스로 읽어 드리는 중이거나 곧 읽을 참인지. */
    private boolean reading() {
        if (!aloudOn) return false;
        long t = android.os.SystemClock.elapsedRealtime() - aloudAt;
        aloudOn = aloudText != null ? t < 8_000 : t < 700 || tts != null && tts.isSpeaking();
        return aloudOn;
    }

    /** 만지시거나 닫으시거나 말씀하시면 멈춘다. 🔊 듣기로 들으시는 것은 그대로. */
    private void hushAloud() {
        if (!aloudOn) return;
        aloudOn = false;
        aloudText = null;
        if (tts != null) tts.stop();
    }

    private void hideLater() {
        main.postDelayed(autoHide, 1_500);
    }

    /** 어느 창이든 말씀을 듣는 중인지. */
    private boolean listening() {
        return talking() || CoachJarvisActivity.ears || floating != null && floating.up() && floating.hearing();
    }

    /** 손가락 튕기기 하나 (손동작 스레드에서): 🎙 시키기·🗣 자비스에게 묻기를 누르신 것과 같게. 마이크만 켠다. 했으면 "", 아니면 까닭. */
    String pointSnap(String name, long cameAt) {
        boolean ask = "ask".equals(name);
        String no = snapNo(ask);
        if (!no.isEmpty()) return no;
        String b = pointBlock();
        if (!b.isEmpty()) return b + "에서는 쉬어요";
        String[] why = {"폰이 바빠 켜지 못했어요"};
        java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
        main.post(() -> {
            try {
                String late = android.os.SystemClock.elapsedRealtime() - cameAt > CoachPoint.LATE_MS ? "너무 늦어서 하지 않았어요. 다시 해 주세요" : snapNo(ask); // 그 사이 바뀌었을 수 있다
                if (late.isEmpty()) {
                    ding();
                    if (ask) openJarvis("손가락 튕기기");
                    else openAsk();
                }
                why[0] = late;
            } finally {
                done.countDown();
            }
        });
        try {
            done.await(3, java.util.concurrent.TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return why[0];
    }

    private String snapNo(boolean ask) {
        CoachPointer c = pointer;
        return confirmQ != null ? "확인 카드는 손가락으로 눌러 주세요" : planRunning ? "시키신 일을 하는 중이에요" : teaching ? "보여 주시는 중이에요" : c == null || !c.up ? "손동작이 꺼져 있어요"
                : c.justTouched() ? "방금 손가락으로 만지셔서 쉬어요" : listening() ? "이미 듣는 중이에요" : onCall() ? "전화 중이에요" : ask && jarvisPath(this).isEmpty() ? "자비스에게 묻기를 쓸 수 없어요" : "";
    }

    /** 화면을 안 보셔도 켜진 줄 아시게 짧게. 무음·진동 모드면 소리는 나지 않는다 (알림 소리로 낸다). */
    private void ding() {
        if (face != null) face.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
        try {
            android.media.ToneGenerator g = new android.media.ToneGenerator(android.media.AudioManager.STREAM_NOTIFICATION, 60);
            g.startTone(android.media.ToneGenerator.TONE_PROP_BEEP, 120);
            main.postDelayed(g::release, 400);
        } catch (RuntimeException ignored) {
            // 소리 장치가 바쁨
        }
    }

    private List<TtsPick.Cand> voices(Map<String, android.speech.tts.Voice> byName) {
        List<TtsPick.Cand> list = new ArrayList<>();
        java.util.Set<android.speech.tts.Voice> all = tts.getVoices();
        if (all != null) for (android.speech.tts.Voice v : all) {
            byName.put(v.getName(), v);
            list.add(new TtsPick.Cand(v.getName(), v.getLocale().toLanguageTag(), v.getQuality(), v.isNetworkConnectionRequired(),
                    v.getFeatures() != null && v.getFeatures().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)));
        }
        return list;
    }

    private void pickVoice() {
        try {
            tts.setLanguage(Locale.KOREAN);
            Map<String, android.speech.tts.Voice> byName = new HashMap<>();
            TtsPick.Cand best = TtsPick.steady(voices(byName), "ko-KR"); // 1.70 읽다가 바뀌지 않는 목소리 먼저
            if (best != null && byName.get(best.name) != null) tts.setVoice(byName.get(best.name));
        } catch (RuntimeException ignored) {
            // 엔진 기본 목소리
        }
    }
}
