package app.jarvis.urlapp;

// 1.71 자비스 앱(워치 질문·주머니 이어폰 통화)이 받은 '앱 제어' 일을 자비스 코치 앱의 실행기로 넘기는 통로 (연락 창구 994f).
//  - 코치 앱에만 이 제공자가 열려 있고(--coach), 같은 서명의 짝 앱(<코치 id> 에서 '.coach' 를 뺀 것)만 부를 수 있다. 자료는 아무것도 내주지 않는다.
//  - 넘어온 일은 폰에서 시키신 일과 똑같이 지킨다: 금융·결제·인증 앱 차단, 보내기·삭제·결제 단추는 확인 카드.
//  - 코치 앱이 없거나 꺼져 있으면 자비스 앱은 예전처럼 대화로 답한다.

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.Process;

import org.json.JSONObject;

import java.util.regex.Pattern;

public final class CoachLink extends ContentProvider {
    static final String TAIL = ".coach", AUTH = ".link";
    static final int MAX = 8000;

    // ---------- 받는 쪽 (자비스 코치 앱) ----------

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        Bundle b = new Bundle();
        Context c = getContext();
        if (c == null || !mate(c)) {
            b.putString("state", "no");
            return b;
        }
        String st = "no";
        if ("ready".equals(method)) st = CoachService.ready(c);
        else if ("run".equals(method) && arg != null && arg.length() <= MAX) {
            try {
                st = CoachService.handed(c, CoachPolicy.command(new JSONObject(arg)));
            } catch (Exception e) {
                st = "off";
            }
        }
        b.putString("state", st);
        return b;
    }

    /** 부른 앱이 짝인 자비스 앱인지: 이름이 맞고 서명도 같다. */
    private boolean mate(Context c) {
        return pair(c.getPackageName(), getCallingPackage()) && c.getPackageManager().checkSignatures(Binder.getCallingUid(), Process.myUid()) == PackageManager.SIGNATURE_MATCH;
    }

    static boolean pair(String me, String who) {
        return me.endsWith(TAIL) && me.substring(0, me.length() - TAIL.length()).equals(who);
    }

    @Override
    public Cursor query(Uri u, String[] p, String s, String[] a, String o) {
        return null;
    }

    @Override
    public String getType(Uri u) {
        return null;
    }

    @Override
    public Uri insert(Uri u, ContentValues v) {
        return null;
    }

    @Override
    public int delete(Uri u, String s, String[] a) {
        return 0;
    }

    @Override
    public int update(Uri u, ContentValues v, String s, String[] a) {
        return 0;
    }

    // ---------- 넘기는 쪽 (자비스 앱) ----------

    private static String send(Context c, String method, String arg) {
        try {
            Bundle b = c.getContentResolver().call(Uri.parse("content://" + c.getPackageName() + TAIL + AUTH), method, arg, null);
            String s = b == null ? null : b.getString("state");
            return s == null ? "no" : s;
        } catch (RuntimeException e) { // 코치 앱이 없거나 옛 판
            return "no";
        }
    }

    /** ok · busy · locked = 코치가 받을 수 있음. off · no = 예전처럼 대화로. */
    static String state(Context c) {
        return c.getPackageName().endsWith(TAIL) ? "no" : send(c, "ready", null);
    }

    static boolean can(String state) {
        return state.equals("ok") || state.equals("busy") || state.equals("locked");
    }

    private static final Pattern LOOKUP = Pattern.compile("검색|찾아|알려|얼마|읽어|요약|확인|뭐|어때|몇|언제|어디");

    /** 폰이 잠겨 있을 때는 알아보는 일이면 예전처럼 말로 답한다 (주머니 속에서 답을 못 듣게 되지 않게). */
    static boolean talk(String state, String text, JSONObject cmd) {
        return state.equals("locked") && !cmd.optBoolean("blocked") && !cmd.optString("kind").startsWith("kakao") && LOOKUP.matcher(text == null ? "" : text).find();
    }

    /** 서버가 준 mobile_command 를 넘기고 말로 답할 글. null = 못 넘김 → 예전처럼 대화로. */
    static String give(Context c, JSONObject cmd, String say) {
        String s = cmd.optString("say", "").trim();
        if (s.isEmpty()) s = say == null || say.trim().isEmpty() ? "폰에서 바로 시작할게요." : say.trim();
        if (cmd.optBoolean("blocked")) return s; // 금융·결제 앱: 서버의 거절 말만
        String j = cmd.toString();
        return reply(j.length() > MAX ? "no" : send(c, "run", j), s);
    }

    static String reply(String state, String say) {
        switch (state) {
            case "ok":
                return say;
            case "locked":
                return "폰이 잠겨 있어요. 3분 안에 잠금을 푸시면 바로 시작할게요.";
            case "busy":
                return "폰의 자비스 코치가 다른 일을 하는 중이에요. 끝나면 다시 말씀해 주세요.";
            case "blocked":
                return "은행·결제·인증 앱은 대신 누르지 않아요. 직접 진행해 주세요.";
            default:
                return null;
        }
    }
}
