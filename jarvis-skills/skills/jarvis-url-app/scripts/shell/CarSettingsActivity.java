package app.jarvis.urlapp;

// 차량 블루투스 · 운전 모드 설정 (앱 아이콘을 길게 누르면 나오는 바로가기 '차량 블루투스'). 홈 화면 위에 작은 창으로 뜬다.
//   · 자동 전환 켜기/끄기
//   · 지금 연결된 블루투스와 '차로 인식' 여부
//   · '근처 기기' 권한 (안드로이드 12+ — 없으면 기기 목록·이름을 못 볼 수 있어 한 번 허용받는다)
//   · 짝지은 기기 중 '차로 쓰기' 고르기 (이름이 패턴에 맞는 기기는 자동)
//   · 일반 대화 이어폰 마이크(--bt-mic): 켜기/끄기(1.34 부터 기본 끔), 지금 쓸 수 있는 블루투스 이어폰
//   · 이어폰 통화 모드: 시작/종료, 알아들음 '삑' 소리(기본 끔)
//   · ✍️ 자비스로 보낼 글 (1.42): 폰 인식 글(3글자 이상이면 바로 — 기본) ↔ 늘 PC 로 다시 받아 적기
//   · ⌨️ 실시간 글자 방식 (1.40): 폰 안 인식(기본, 안 되면 PC) ↔ PC 중간 인식, 폰 한국어 인식 상태·데이터 받기, 최근 '말 시작 → 첫 글자'
//   · 🔊 자비스 말하기 볼륨 (1.33): 10~100%, 기본 70% — 시스템 볼륨은 그대로 두고 읽어 주기만 (TtsVolume). 손을 떼면 그 크기로 한 번 읽어 준다.
// 바로가기 이름: 둘 다 있으면 '블루투스', 차만 '차량 블루투스', 이어폰 마이크만 '이어폰 마이크'.

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

import java.util.List;
import java.util.Set;

public class CarSettingsActivity extends Activity {
    private static final int BLUE = Color.rgb(59, 111, 217), INK = Color.rgb(15, 23, 42), GRAY = Color.rgb(100, 116, 139);
    private static final int REQ = 51;
    private LinearLayout panel;
    private boolean dragging; // 볼륨 슬라이더를 끄는 중에는 다시 그리지 않는다
    private Voice preview;    // 볼륨 들어 보기
    private int previewSeq;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        getWindow().setDimAmount(0.55f);
        FrameLayout root = new FrameLayout(this);
        root.setOnClickListener(v -> finish());
        ScrollView scroll = new ScrollView(this);
        panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(22), dp(20), dp(22), dp(14));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.WHITE);
        bg.setCornerRadius(dp(24));
        scroll.setBackground(bg);
        scroll.setClickable(true);
        scroll.addView(panel);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        lp.setMargins(dp(20), dp(40), dp(20), dp(40));
        root.addView(scroll, lp);
        setContentView(root);
    }

    private final CallService.Listener callL = () -> { // 통화 모드 상태가 바뀌면 (듣는 중·생각 중·끝남) 다시 그린다
        if (!isFinishing() && !dragging) render();
        TtsVolume.keys(this);
    };

    @Override
    protected void onResume() {
        super.onResume();
        CallService.addListener(callL);
        TtsVolume.keys(this); // 볼륨 버튼 = 지금 목소리가 나가는 길
        render(); // 권한 화면에서 돌아왔을 때도
    }

    @Override
    protected void onPause() {
        CallService.removeListener(callL);
        if (preview != null) preview.stopSpeaking();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        if (preview != null) preview.destroy();
        preview = null;
        super.onDestroy();
    }

    private void render() {
        panel.removeAllViews();
        boolean car = CarBt.built(this), mic = BtMic.built(this);
        TextView title = text(20, INK, true);
        title.setText(car && mic ? "블루투스 · 운전 모드 · 이어폰 마이크" : car ? "차량 블루투스 · 운전 모드" : "이어폰 통화 마이크");
        if (!car && !mic) {
            text(14, GRAY, false).setText("이 앱에는 블루투스 기능이 없어요.");
            button("닫기", false).setOnClickListener(v -> finish());
            return;
        }
        if (mic && CallService.built(this)) renderCall();
        if (mic) renderVolume();
        if (mic) renderTts();
        if (mic) renderMic(car || CallService.built(this)); // 여러 칸이면 칸마다 제목
        if (car) renderCar();
        button("닫기", false).setOnClickListener(v -> finish());
    }

    /** 이어폰 통화 모드 (주머니): 시작·종료 단추와 지금 상태 (CallActivity 가 권한을 묻고 켜고 끈다). */
    private void renderCall() {
        TextView head = text(16, INK, true);
        head.setPadding(0, dp(12), 0, 0);
        head.setText("📞 이어폰 통화 모드 (주머니에서도)");
        TextView info = text(14, GRAY, false);
        info.setPadding(0, dp(6), 0, dp(4));
        info.setText("전화하듯 이어폰으로 계속 자비스와 대화해요. 화면을 끄거나 폰을 주머니에 넣어도 이어폰 마이크로 듣고 이어폰으로 답해요. "
                + "끝낼 때는 '그만' 또는 '통화 종료'라고 말하거나, 알림의 [통화 종료]를 누르세요. 전화가 오면 저절로 끝나요.");
        boolean on = CallService.on();
        Button b = button(on ? "📞 통화 종료" : "🎧 이어폰 통화 시작", !on);
        b.setOnClickListener(v -> {
            startActivity(new android.content.Intent(this, CallActivity.class)
                    .putExtra(CallActivity.EXTRA_ACTION, on ? "stop" : "start"));
            if (!on) finish(); // 켤 때는 창을 닫아 화면을 꺼도 되게
        });
        TextView state = text(14, INK, false);
        state.setPadding(0, dp(10), 0, dp(2));
        String why = CallAudio.reasonText(CallService.lastReason());
        state.setText(on ? "지금: " + CallService.statusText() : why.isEmpty() ? "꺼져 있어요." : "최근: " + why);
        boolean beep = CallService.beepOn(this);
        Button bb = button(beep ? "알아들음 '삑' 소리: 켜짐" : "알아들음 '삑' 소리: 꺼짐 (조용히)", false);
        bb.setOnClickListener(v -> {
            CallService.setBeep(this, !beep);
            render();
        });
        boolean barge = CallService.bargeOn(this);
        Button bg = button(barge ? "🗣️ 말로 끼어들기(바지인): 켜짐" : "🗣️ 말로 끼어들기(바지인): 꺼짐", false);
        bg.setOnClickListener(v -> {
            CallService.setBarge(this, !barge);
            render();
        });
        boolean partial = CallService.partialOn(this);
        Button pb = button(partial ? "⌨️ 말하는 중 실시간 글자 표시: 켜짐" : "⌨️ 말하는 중 실시간 글자 표시: 꺼짐", false);
        pb.setOnClickListener(v -> {
            CallService.setPartial(this, !partial);
            render();
        });
        if (partial) renderPartialSource();
        int endMs = CallService.endSilenceMs(this); // 1.43
        Button eb = button(String.format(java.util.Locale.ROOT, "⏱ 말 끝 기다리기: %s초 뒤 보내기", CallAudio.secText(endMs)), false);
        eb.setOnClickListener(v -> {
            CallService.setEndSilenceMs(this, CallAudio.nextEndSilence(endMs));
            render();
        });
        TextView ebInfo = text(13, GRAY, false);
        ebInfo.setPadding(0, dp(2), 0, dp(2));
        ebInfo.setText("말을 멈춘 뒤 이만큼 조용하면 자비스에 보내요 (누를 때마다 1.5 → 2 → 3 → 4 → 5초). 그 사이 이어 말하면 한 문장으로 "
                + "이어 붙여요. 기다리지 않으려면 말 끝에 \"보내\" 또는 \"전송\"이라고 하세요 (그 낱말은 빼고 보내요 — \"메일 보내\"처럼 "
                + "할 일이면 그대로 기다려요).");
        String fx = CallService.noiseFx(this); // 1.45
        Button nb = button("🔇 잡음 줄이기: " + CallAudio.noiseFxText(fx), false);
        nb.setOnClickListener(v -> {
            CallService.setNoiseFx(this, CallAudio.nextNoiseFx(fx));
            render();
        });
        TextView nbInfo = text(13, GRAY, false);
        nbInfo.setPadding(0, dp(2), 0, dp(2));
        nbInfo.setText("폰에 들어 있는 잡음 억제와 자동 음량을 녹음에 붙여요 — 주머니 속에서 옷 스치는 소리·웅웅거림이 섞일 때. "
                + "누를 때마다 잡음 억제 + 자동 음량(기본) → 잡음 억제만 → 끔. 이어폰이 이미 소리를 다듬어서 말이 뭉개지거나 "
                + "자비스가 말하는 중에 저절로 끊기면 '잡음 억제만'이나 '끔'으로 바꿔 보세요. 통화 중에 바꿔도 바로 적용돼요.");
        if (CallService.on()) {
            org.json.JSONObject cs = CallService.state(this);
            TextView nbNow = text(13, GRAY, false);
            nbNow.setPadding(0, 0, 0, dp(2));
            nbNow.setText(CallAudio.fxStatusText(fx, cs.optBoolean("ns"), cs.optBoolean("agc"), cs.optString("fxAvail"),
                    cs.optBoolean("micFallback"), cs.optInt("btDropsTotal")));
        }
        boolean edge = CallService.edgeOn(this);
        Button vb = button(edge ? "🗣 통화 목소리: PC 무료 Edge 뉴럴 (선희)" : "🗣 통화 목소리: 폰 고음질 TTS (기본)", false);
        vb.setOnClickListener(v -> {
            CallService.setEdge(this, !edge);
            render();
        });
        TextView bgInfo = text(13, GRAY, false);
        bgInfo.setPadding(0, dp(2), 0, 0);
        bgInfo.setText("자비스가 말하는 중에 말씀하시면 그 말을 끊고 바로 들어요. 주변이 시끄러워 자꾸 끊기면 끄세요. "
                + "끄면 자비스가 말하는 동안 마이크(녹음)를 쉬어요 — 주머니 속에서 소리가 지지직거리면 꺼 보세요. "
                + "이어폰 단추를 한 번 눌러도 말만 끊겨요 (통화 모드는 계속). "
                + "실시간 글자 표시를 켜 두면 말하는 동안 사이트 입력창에 글자가 차올라요 — 폰 안 인식은 거의 바로, "
                + "PC 중간 인식은 1.3초마다 물어 1~2초쯤 늦어요. 어느 쪽이든 말이 끝나면 자비스 PC 가 다시 정확히 받아 적어요. "
                + "끄면 말이 끝난 뒤에만 보내요 (데이터·배터리를 조금 아낌). "
                + "통화 목소리를 PC 의 Edge 뉴럴로 바꾸면 자비스 PC 에서 문장마다 받아 읽고, 5초 안에 못 받으면 폰 목소리로 읽어요.");
    }

    private String koSupport; // 1.40: 폰 한국어 인식 지원 (null = 아직 안 봄, "checking" = 보는 중)

    /** ⌨️ 실시간 글자 방식 (1.40): 폰 안 인식(빠름, 안 되면 PC) ↔ PC 중간 인식, 폰 한국어 인식 상태·받기, 최근 측정. */
    private void renderPartialSource() {
        boolean phone = !"pc".equals(CallService.partialSource(this));
        Button sb = button(phone ? "⚡ 실시간 글자 방식: 폰 안 인식 (빠름, 안 되면 PC)" : "⚡ 실시간 글자 방식: PC 중간 인식", false);
        sb.setOnClickListener(v -> {
            CallService.setPartialSource(this, phone ? "pc" : "phone");
            koSupport = null;
            render();
        });
        StringBuilder t = new StringBuilder();
        boolean offerDownload = false;
        if (!phone) {
            t.append("PC 중간 인식을 써요 — 말하고 1~2초쯤 뒤에 글자가 보여요.");
        } else {
            String blocked = CallService.previewBlocked(this);
            if (koSupport == null && CallService.on() && !LivePreview.lastSupport.isEmpty()) {
                koSupport = LivePreview.lastSupport; // 통화 중에는 인식 엔진을 하나 더 열지 않는다
            } else if (koSupport == null) {
                koSupport = "checking";
                LivePreview.check(this, k -> {
                    koSupport = k;
                    if (!isFinishing() && !dragging) render();
                });
            }
            switch (koSupport) {
                case "checking": t.append("폰 한국어 인식을 확인하는 중…"); break;
                case "installed": t.append("✅ 폰 한국어 인식 준비됨 — 통화를 시작할 때 이 폰 엔진이 이어폰 소리를 제대로 받는지 먼저 확인하고, "
                        + "통과하면 말하는 즉시 폰 안에서 글자를 만들어요."); break;
                case "pending": t.append("⏳ 폰이 한국어 인식 데이터를 받는 중이에요. 다 받기 전에는 PC 로 해요."); break;
                case "supported":
                    t.append("📥 한국어 인식 데이터를 받으면 폰 안에서 바로 글자를 만들어요 (아래 '받기'). 받기 전에는 PC 로 해요.");
                    offerDownload = true;
                    break;
                case "none": t.append("이 폰의 기기 안 인식은 한국어가 없어요 — PC 중간 인식으로 해요."); break;
                case "sdk":
                case "unavailable": t.append(CallAudio.previewNoteText(koSupport)).append(" — PC 중간 인식으로 해요."); break;
                default:
                    t.append("폰이 한국어 지원 여부를 알려 주지 않았어요. 통화 모드에서 해 보고 안 되면 저절로 PC 로 바꿔요.");
                    offerDownload = true;
            }
            if (!blocked.isEmpty()) {
                t.append("\n⚠️ ").append(CallAudio.previewNoteText(blocked))
                        .append(" — 일주일 동안 PC 로 해요 (방식을 한 번 바꿨다 돌리면 바로 다시 해 봐요).");
            }
        }
        if (phone) { // 1.42: 자비스로 보낼 글
            boolean fp = CallService.finalPhone(this);
            Button fb = button(fp ? "✍️ 자비스로 보낼 글: 폰 인식 글 (3글자 이상이면 바로)" : "✍️ 자비스로 보낼 글: 늘 PC 로 다시 받아 적기", false);
            fb.setOnClickListener(v -> {
                CallService.setFinalPhone(this, !fp);
                render();
            });
            t.append(fp ? "\n말이 끝나면 폰이 받아 적은 글이 3글자 이상이면 PC 를 거치지 않고 그대로 자비스에 보내요 (빠르고, 작은 이어폰 소리에도 잘 맞아요). "
                    + "짧거나 비면 PC 가 다시 받아 적어요."
                    : "\n말이 끝나면 PC 가 녹음 전체를 다시 받아 적어 보내요 (폰 글은 미리보기만).");
            String fs = CallService.finalSrc();
            if (!fs.isEmpty()) t.append("\n최근 말: ").append("phone".equals(fs) ? "폰 인식 글" : "PC 인식 글").append("로 보냄");
        }
        String last = CallService.partialSrc();
        long first = CallService.partialFirstMs();
        if (!last.isEmpty() && first > 0) {
            t.append("\n최근 통화: ").append("phone".equals(last) ? "폰 안 인식" : "PC 중간 인식")
                    .append(String.format(java.util.Locale.ROOT, " — 말 시작 뒤 첫 글자 %.1f초", first / 1000.0));
        }
        String note = CallAudio.previewNoteText(CallService.previewNote());
        if (!note.isEmpty() && CallService.on()) t.append("\n이번 통화: ").append(note);
        TextView st = text(13, GRAY, false);
        st.setPadding(0, dp(2), 0, dp(2));
        st.setText(t.toString());
        if (offerDownload) {
            Button db = button("📥 폰 한국어 인식 데이터 받기", false);
            db.setOnClickListener(v -> {
                boolean ok = LivePreview.download(this);
                android.widget.Toast.makeText(this, ok ? "폰이 한국어 인식 데이터를 받기 시작해요 (화면이 뜨면 '받기'를 누르세요)"
                        : "이 폰에서는 받기를 시작하지 못했어요", android.widget.Toast.LENGTH_LONG).show();
                koSupport = null;
            });
        }
    }

    /** 🗣 자비스 목소리 (1.37): 읽어 주기 엔진 고르기·고음질 자동 고르기·들어 보기·폰의 글자 읽어주기 설정. */
    private void renderTts() {
        TextView head = text(16, INK, true);
        head.setPadding(0, dp(16), 0, 0);
        head.setText("🗣 자비스 목소리 (폰 읽어주기)");
        TextView info = text(13, GRAY, false);
        info.setPadding(0, dp(4), 0, dp(2));
        info.setText("삼성·구글의 고음질 한국어 목소리를 먼저 써요 (여성 톤 우선, 인터넷이 없으면 폰 안 목소리). "
                + "고음질 목소리가 없으면 '폰 읽어주기 설정'에서 목소리 데이터를 내려받으세요.");
        String cur = Voice.engineSetting(this);
        java.util.List<String[]> engines = Voice.engines(this);
        boolean curFound = cur.isEmpty();
        Button def = button((cur.isEmpty() ? "✓ " : "") + "엔진: " + TtsPick.engineName("", ""), false);
        def.setOnClickListener(v -> {
            Voice.setEngine(this, "");
            render();
        });
        for (String[] e : engines) {
            if (e[0].equals(cur)) curFound = true;
            Button b = button((e[0].equals(cur) ? "✓ " : "") + "엔진: " + TtsPick.engineName(e[0], e[1]), false);
            b.setOnClickListener(v -> {
                Voice.setEngine(this, e[0]);
                render();
            });
        }
        if (!curFound) text(13, GRAY, false).setText("고른 엔진이 이 폰에 없어 폰 기본 엔진으로 읽어요.");
        boolean hq = Voice.hqSetting(this);
        Button hb = button(hq ? "고음질 목소리 자동 고르기: 켬 (여성 톤 우선)" : "고음질 목소리 자동 고르기: 꺼짐 (엔진 기본 목소리)", false);
        hb.setOnClickListener(v -> {
            Voice.setHq(this, !hq);
            render();
        });
        TextView now = text(13, INK, false);
        now.setPadding(0, dp(4), 0, 0);
        now.setText("'들어 보기'를 누르면 지금 목소리를 알려 드려요.");
        Button test = button("▶ 들어 보기", false);
        test.setOnClickListener(v -> {
            if (CallService.on()) { // 통화가 읽는 것과 겹치지 않게
                now.setText("이어폰 통화 중에는 들어 보기를 하지 않아요.");
                return;
            }
            if (preview == null) preview = new Voice(getApplicationContext());
            preview.stopSpeaking();
            final int mySeq = ++previewSeq;
            preview.speak("tts-test", "안녕하세요, 자비스예요. 이 목소리로 읽어 드릴게요.", "ko-KR", 1f, 1f, ev -> {
                if (mySeq != previewSeq || !"tts-start".equals(ev.optString("type"))) return;
                String i = preview.voiceInfo();
                now.setText(i.isEmpty() ? "지금 목소리를 알 수 없어요." : "지금: " + i);
            });
        });
        Button open = button("⚙ 폰 읽어주기 설정 열기", false);
        open.setOnClickListener(v -> {
            if (!Voice.openTtsSettings(this)) now.setText("이 폰에서 읽어주기 설정 화면을 열지 못했어요.");
        });
    }

    /** 🔊 자비스 말하기 볼륨: 슬라이더(10~100%). 시스템 볼륨은 바꾸지 않는다. */
    private void renderVolume() {
        TextView head = text(16, INK, true);
        head.setPadding(0, dp(16), 0, 0);
        int now = TtsVolume.percent(TtsVolume.get(this));
        head.setText("🔊 자비스 말하기 볼륨: " + now + "%");
        SeekBar bar = new SeekBar(this);
        bar.setMax(90); // 10~100%
        bar.setProgress(Math.max(0, Math.min(90, now - 10)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44));
        lp.topMargin = dp(4);
        panel.addView(bar, lp);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                head.setText("🔊 자비스 말하기 볼륨: " + (p + 10) + "%");
            }

            @Override
            public void onStartTrackingTouch(SeekBar s) {
                dragging = true;
            }

            @Override
            public void onStopTrackingTouch(SeekBar s) {
                dragging = false;
                TtsVolume.set(CarSettingsActivity.this, s.getProgress() + 10);
                if (!CallService.on()) { // 통화 중이면 통화가 읽는 것과 겹치지 않게 들어 보기는 하지 않는다
                    if (preview == null) preview = new Voice(getApplicationContext());
                    preview.stopSpeaking();
                    preview.speak("vol" + (++previewSeq), "이 크기로 말할게요.", "", 1f, 1f, null);
                }
            }
        });
        TextView info = text(13, GRAY, false);
        info.setPadding(0, dp(2), 0, dp(4));
        String loud = TtsVolume.loud(TtsVolume.callRatio(this)) ? " 지금 폰의 통화 음량이 높아서 이어폰 통화 소리로 읽을 때는 조금 더 작게 읽어요." : "";
        info.setText("자비스가 읽어 주는 목소리만 줄이고 키워요 (폰의 미디어·통화 볼륨은 그대로). 기본 70%. "
                + "이어폰으로 말하는 중에는 폰 옆 볼륨 버튼으로도 바로 줄일 수 있어요." + loud);
    }

    /** 이어폰 통화 마이크: 켜기/끄기, 쓸 수 있는 이어폰, 지금 쓰는 중인지. */
    private void renderMic(boolean withCar) {
        BtMic m = BtMic.get(this);
        if (withCar) {
            TextView head = text(16, INK, true);
            head.setPadding(0, dp(12), 0, 0);
            head.setText("🎧 일반 대화에서 이어폰 마이크");
        }
        TextView info = text(14, GRAY, false);
        info.setPadding(0, dp(6), 0, dp(4));
        info.setText("평소 대화(마이크 단추·대화 창)는 기본으로 폰 마이크로 빠르고 조용하게 들어요. 켜면 블루투스 이어폰·차 핸즈프리가 "
                + "연결돼 있을 때 말할 때마다 그 마이크로 바꿔 듣는데, 바꿀 때마다 이어폰에서 '띡' 소리가 나고 조금 느려질 수 있어요. "
                + "주머니 속 이어폰 대화는 위의 '이어폰 통화 모드'를 쓰세요 (이 설정과 상관없이 이어폰 마이크를 써요).");
        boolean on = m.enabled();
        Button toggle = button(on ? "일반 대화 이어폰 마이크: 켜짐" : "일반 대화 이어폰 마이크: 꺼짐 (기본 · 폰 마이크)", on);
        toggle.setOnClickListener(v -> {
            m.setEnabled(!on);
            render();
        });
        TextView state = text(14, INK, false);
        state.setPadding(0, dp(10), 0, dp(2));
        java.util.List<String> avail = m.available();
        String now = m.on() ? "지금 이어폰 마이크로 듣는 중: " + m.device()
                : avail.isEmpty() ? "통화용으로 쓸 블루투스 이어폰: 없음"
                : "통화용으로 쓸 수 있는 이어폰: " + android.text.TextUtils.join(", ", avail);
        String why = BtMic.reasonText(m.reason());
        state.setText(now + (on && !m.on() && !why.isEmpty() && !"off".equals(m.reason()) ? "\n최근: " + why : ""));
    }

    private void renderCar() {
        if (BtMic.built(this)) {
            TextView head = text(16, INK, true);
            head.setPadding(0, dp(18), 0, 0);
            head.setText("🚗 차량 블루투스 · 운전 모드");
        }
        boolean on = CarBt.prefs(this).getBoolean("auto", true);
        TextView info = text(14, GRAY, false);
        info.setPadding(0, dp(8), 0, dp(4));
        info.setText("차 블루투스에 연결되면 앱이 운전 모드를 켜고, 끊어지면 다시 꺼요 (앱을 열어 둘 때·열 때).");
        Button toggle = button(on ? "자동 전환: 켜짐" : "자동 전환: 꺼짐", on);
        toggle.setOnClickListener(v -> {
            CarBt.prefs(this).edit().putBoolean("auto", !on).apply();
            render();
        });
        TextView state = text(15, INK, true);
        state.setPadding(0, dp(14), 0, dp(2));
        state.setText("지금 연결된 블루투스: 확인 중…");
        CarBt.connected(this, (names, addrs) -> {
            if (isFinishing()) return;
            boolean car = CarBt.isCar(names, addrs, CarBt.pattern(this), CarBt.chosen(this));
            state.setText(names.isEmpty() ? "지금 연결된 블루투스: 없음"
                    : "지금 연결: " + android.text.TextUtils.join(", ", names) + (car ? "  → 차로 인식 🚗" : "  → 차 아님"));
        });
        if (!CarBt.permitted(this)) {
            TextView need = text(14, GRAY, false);
            need.setPadding(0, dp(10), 0, 0);
            need.setText("블루투스 기기 이름·목록을 보려면 '근처 기기' 권한이 필요해요. 없어도 소리가 차로 나가면 대부분 알아봐요.");
            button("근처 기기 권한 허용", true).setOnClickListener(v -> askPermission());
        } else {
            TextView head = text(15, INK, true);
            head.setPadding(0, dp(16), 0, dp(4));
            head.setText("차로 쓸 기기");
            List<String[]> devices = CarBt.bonded(this);
            Set<String> chosen = CarBt.chosen(this);
            String pattern = CarBt.pattern(this);
            if (devices.isEmpty()) text(14, GRAY, false).setText("짝지은 블루투스 기기가 없어요 (블루투스가 꺼져 있을 수도).");
            for (String[] d : devices) {
                CheckBox c = new CheckBox(this);
                boolean auto = CarBt.matches(d[0], pattern);
                c.setText(d[0] + (auto ? "  · 이름으로 자동" : ""));
                c.setTextSize(15);
                c.setTextColor(INK);
                c.setChecked(auto || chosen.contains(d[1].toUpperCase(java.util.Locale.ROOT)));
                c.setEnabled(!auto);
                c.setOnCheckedChangeListener((x, checked) -> CarBt.setChosen(this, d[1], checked));
                panel.addView(c);
            }
        }
        TextView note = text(12, GRAY, false);
        note.setPadding(0, dp(12), 0, 0);
        note.setText("이름에 " + android.text.TextUtils.join(" · ", CarBt.tokens(CarBt.pattern(this))) + " 가 들어가면 자동으로 차로 봐요.");
    }

    private void askPermission() {
        if (Build.VERSION.SDK_INT < 31) return;
        boolean askedBefore = CarBt.prefs(this).getBoolean("asked", false);
        if (askedBefore && !shouldShowRequestPermissionRationale(Manifest.permission.BLUETOOTH_CONNECT)) {
            // 두 번 거절 등으로 더 묻지 못함 → 앱 설정 화면 (권한 → 근처 기기)
            try {
                startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())));
            } catch (RuntimeException ignored) {
                // 설정을 열 수 없음
            }
            return;
        }
        CarBt.prefs(this).edit().putBoolean("asked", true).apply();
        requestPermissions(new String[] {Manifest.permission.BLUETOOTH_CONNECT}, REQ);
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        super.onRequestPermissionsResult(code, perms, results);
        if (code == REQ) render();
    }

    private TextView text(int sp, int color, boolean bold) {
        TextView v = new TextView(this);
        v.setTextSize(sp);
        v.setTextColor(color);
        v.setLineSpacing(dp(2), 1f);
        if (bold) v.setTypeface(Typeface.DEFAULT_BOLD);
        panel.addView(v);
        return v;
    }

    private Button button(String title, boolean primary) {
        Button v = new Button(this);
        v.setAllCaps(false);
        v.setText(title);
        v.setTextSize(15);
        v.setTextColor(primary ? Color.WHITE : BLUE);
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(24));
        g.setColor(primary ? BLUE : Color.TRANSPARENT);
        if (!primary) g.setStroke(dp(1), Color.rgb(203, 213, 225));
        v.setBackground(g);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48));
        p.topMargin = dp(10);
        panel.addView(v, p);
        return v;
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }
}
