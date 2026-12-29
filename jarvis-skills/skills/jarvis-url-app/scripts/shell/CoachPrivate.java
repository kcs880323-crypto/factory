package app.jarvis.urlapp;

import java.util.Locale;
import java.util.regex.Pattern;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * 1.39 찰스님 "카톡이나 문자 등은 엔비디아·오픈라우터 AI 외부로 나가지 않게 관리".
 * 어느 AI 에 물을지는 PC 자비스가 고르므로, 폰은 ① 대화 내용이 실린 부탁을 알아보고 ② PC 가 '대화는 바깥 AI 로 안 보냄'을 약속했을 때만 보내고
 * ③ 답에 바깥 AI 를 썼다고 적혀 있으면 바로 멈춘다. PC 로 나가는 길은 모두 CoachApi.post 를 지나므로 거기 한 곳에서 거른다.
 * 여기는 안드로이드 없이 시험하는 판단만.
 */
final class CoachPrivate {
    private CoachPrivate() {
    }

    static final String FLAG = "no_external_ai"; // 폰 → PC: 이 부탁은 바깥 AI 로 보내지 말 것
    static final String PROMISE = "chat_no_external_ai"; // PC → 폰: /api/mobile_coach/status 의 약속
    static final String MARK = "from_chat"; // 폰 안에서만 쓰는 표시 (보내기 전에 뗀다)

    static final String WAITING = "카톡·문자 내용이 바깥 AI(엔비디아·오픈라우터 등)로 나가지 않게 보내지 않았어요. PC 자비스가 '대화는 바깥 AI로 안 보냄'을 확인해 주면 바로 돼요.";

    static String broken(String by) {
        return "PC 자비스가 대화 내용을 바깥 AI(" + by + ")로 보냈다고 답해서 대화 보기를 멈췄어요. PC 쪽을 고친 뒤 코치 설정의 💬 스위치를 껐다 켜면 다시 확인해요.";
    }

    /** 카톡·문자를 다루는 말인지 — 보낼 말·상대 이름이 같이 들어 있다. '문자 크기'·'위로의 메시지 영상'은 아니다. */
    private static final Pattern TALK = Pattern.compile("카톡|카카오 ?톡|텔레그램|채팅방|단톡|톡방|대화방|"
            + "((?<!틱)톡|문자|메시지|메세지)(를|을|으로|로|이|가|에|함)? ?.{0,12}(보내|전송|답장|답해|읽|확인|요약|지워|삭제|왔|온 ?거|써 ?(줘|주)|남겨)|(보내|답장).{0,8}(문자|메시지|메세지)");

    static boolean text(String said) {
        return said != null && TALK.matcher(said).find();
    }

    private static final Pattern INSIDE = Pattern.compile("메일|편지|통화|전화|메시지|메세지|알림");

    /** 1.69 답을 소리로 읽을 때 폰 안 목소리로만 읽을 일인지 (대화·메일·전화·알림 이야기). */
    static boolean inside(String said) {
        return said == null || text(said) || INSIDE.matcher(said).find();
    }

    private static final Pattern POINTS = Pattern.compile("이거|이걸|이것|이게|이건|그거|그걸|그것|저거|여기|거기|저기|(^|\\s)[이그저요]\\s?(주소|장소|번호|사진|그림|글|내용|시간|날짜|링크|가게|집|곳|데|분|사람|방|식당|약속)"
            + "|방금|아까|위에|아래|화면|보이는|말한|얘기|이야기|보낸|보내준|보내 ?온|받은|(^|\\s)온\\s|왔|적힌|적혀|써 ?있|나온|대화");

    /** 1.69 대화 앱을 보시다가 하신 말이 그 대화를 가리키는지 ('이 주소로'·'방금 온 거'). 애매하면 그렇다고 본다. */
    static boolean points(String said) {
        return said == null || said.trim().isEmpty() || POINTS.matcher(said).find();
    }

    private static final long TALK_MS = 10 * 60_000L;
    private static long heardAt, pointedAt; // 자비스 말풍선에 하신 말씀 (말 자체는 두지 않고 때만)

    static synchronized void heard(String said, long now) {
        heardAt = now;
        if (points(said) || text(said)) pointedAt = now;
    }

    /** 대화 앱이 앞에 있을 때 말풍선이 부탁한 일에 대화 내용이 섞였을 수 있는지. chatAt = 폰이 마지막으로 대화를 읽은 때. 모르면 그렇다고 본다. */
    static synchronized boolean mixed(long chatAt, long now) {
        return heardAt == 0 || now - heardAt > TALK_MS || pointedAt != 0 && now - pointedAt <= TALK_MS || chatAt != 0 && now - chatAt <= TALK_MS;
    }

    /** 1.69 대화 화면을 보고 PC 가 정한 것이 '다른 앱을 여는 것'뿐인지. 누르거나 적는 것이 하나라도 있으면 대화 내용이 섞였을 수 있다. */
    static boolean leaves(java.util.List<CoachPolicy.Action> l, boolean done) {
        boolean open = false;
        for (CoachPolicy.Action a : l) {
            if (!a.type.matches("open_app|home|wait") || !a.text.isEmpty() || !a.targetText.isEmpty()) return false;
            if (a.type.equals("open_app") && CoachPolicy.messenger(a.pkg, a.appName)) return false;
            open |= !a.type.equals("wait");
        }
        return open && !done;
    }

    /** PC 로 보낼 이 부탁에 대화 앱의 내용이 실려 있는지. */
    static boolean carries(JSONObject b) {
        if (b == null) return false;
        if (b.optBoolean(MARK, false) || b.has("chat_log") || b.optString("kind", "").toLowerCase(Locale.ROOT).startsWith("kakao")) return true;
        if (CoachPolicy.messenger(b.optString("package", ""), b.optString("app_name", ""))) return true;
        for (String k : new String[]{"goal", "text", "question", "message"}) if (text(b.optString(k, ""))) return true;
        return false;
    }

    /** 폰 안에서만 쓰는 표시를 떼고, 대화와 상관없는 부탁이면 앞서 한 대화 앱 일의 기록도 뺀다. */
    static void strip(JSONObject b, boolean chat) throws org.json.JSONException {
        b.remove(MARK);
        JSONArray h = b.optJSONArray("history");
        if (h == null) return;
        JSONArray out = new JSONArray();
        for (int i = 0; i < h.length(); i++) {
            JSONObject x = h.optJSONObject(i);
            if (x == null || x.optBoolean(MARK, false) && !chat) continue;
            JSONObject y = new JSONObject(x.toString());
            y.remove(MARK);
            out.put(y);
        }
        b.put("history", out);
    }

    /** PC 가 약속했는지 (status 답). 분명한 true 만. */
    static boolean promised(JSONObject status) {
        if (status == null) return false;
        JSONObject m = status.optJSONObject("mobile_coach");
        return Boolean.TRUE.equals(status.opt(PROMISE)) || m != null && Boolean.TRUE.equals(m.opt(PROMISE));
    }

    private static final Pattern OUTSIDE = Pattern.compile("nvidia|nemotron|qwen|open ?router|gemini|antigravity|gpt|openai|llama|deepseek|mistral|groq", Pattern.CASE_INSENSITIVE);

    /** 대화 내용을 보낸 답에 바깥 AI 를 썼다고 적혀 있으면 그 이름, 아니면 빈 글. */
    static String broke(JSONObject answer) {
        if (answer == null) return "";
        String s = answer.optString("source", "");
        if (OUTSIDE.matcher(s).find()) return CoachPolicy.cut(s, 30);
        return answer.optBoolean("external_ai", false) ? s.isEmpty() ? "이름 모름" : CoachPolicy.cut(s, 30) : "";
    }
}
