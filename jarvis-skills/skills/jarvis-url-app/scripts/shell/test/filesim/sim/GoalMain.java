package sim;

import com.sun.net.httpserver.*;
import org.json.*;
import java.lang.reflect.*;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;

/**
 * 시키기(🎙)를 CoachService 코드 그대로: GoalMain <상황> "<시킬 말>" ["다음 말"…]  (1.35 한 번 한 일 기억하기)
 * 상황: plain · nolink 유튜브가 검색 주소를 안 받음 · untold 영상 줄에 설명이 없음 · busy 결과 화면의 글이 계속 바뀜 · renamed 두 번째 말부터 설정의 '디스플레이'가 다른 이름 · video 유튜브가 보던 영상으로 열림 · deaf 접근성 누르기가 안 먹는 유튜브 · dark 다크 모드가 이미 켜짐 · off PC 꺼짐
 * 가짜 PC 는 화면 글을 보고 한 걸음씩 답하고, 답마다 4초가 걸린다 (찰스님 기록: 3~9초).
 * 1.36 PC 가 2026-12-23 에 바뀐 뒤: multi 확실하면 동작을 여러 개, pc26 답마다 2.6초 · blank·blank2 모델이 처음 한 번·두 번 답을 못 함 · okfalse 그때 ok:false · noime 자판의 검색이 안 먹음 · slowopen 검색 화면이 1.1초 뒤에 뜸
 * 1.36 처음 보는 날씨 앱의 고집 센 줄("날씨 앱에서 부산 날씨 보여 줘"): xslow 조금 길게 눌러야 · xleft 왼쪽만 · xouter 바깥 칸만 · xbar 아래 막대에 깔림 · xhand 사람 손만 · xcover 안내 창이 덮음 · xlate 1.7초 뒤에 열림 · banner 위에서 광고가 저절로 바뀜 · xtiny 눌리는데 글 하나만 바뀜 · fill (고집 없음) 목록이 나눠서 불러와짐. 가짜 PC 도 진짜처럼 같은 누르기를 세 번째는 막는다.
 * 1.38 그림으로만 된 지도 앱("그림지도에서 리뷰 보여 줘"): pix 뒤에 two icon move dead live keys secure black phone(AppsApp.pix), red 위험한 단추(pay 결제 · del 삭제 · noname 이름 모름), byid 칸 번호도 같이, wrong 자리 값이 어긋남,
 *   blindpc 사진을 안 보냈는데 자리를 보냄, noeyes 설정에서 끔. 가짜 PC 는 받은 사진에서 색으로 단추를 찾아 자리를 보내고, 알림이 찍혀 있으면 ⚠ 를 남긴다. 옛 폰은 -Dsdk=33 (SDK=33), 그 앱이 대화 앱(텔레그램)이면 -Dpixchat=true
 * alone xhand 인데 부탁해도 아무도 안 눌러 줌 → 나중에 '#'(찰스님이 그 줄을 누름) "이어서 해 줘"
 * 1.59 kia 기아 앱이 있음 (kiako 이름이 '기아') · 말이 '*앱*앱 이름*할 일'이면 말풍선이 부탁한 일로
 * 1.66 auto 기아 '내 차로 전송'에 auto_after 가 붙어 옴 (가짜 폰에는 얼굴이 없어 안내를 못 띄우면 확인 카드로 돌아가는지)
 * 말이 '!'로 시작하면 그 앞에 홈 화면으로 간다. '@초'는 그만큼 쉰다.
 */
public class GoalMain {
    static int plans, commands, blanks;
    static int asks;
    static List<String> sees; // 가짜 PC 가 본 것을 그대로 적는 곳
    static boolean multi, okFalse;

    static JSONObject act(String type, String text, String value) throws Exception {
        return new JSONObject().put("type", type).put("target_text", text).put("text", value);
    }

    static JSONObject plan(JSONObject b) throws Exception {
        String goal = b.optString("goal"), pkg = b.optString("package");
        java.util.regex.Matcher did = java.util.regex.Pattern.compile("이 일로 지금까지 한 것[^\"]*").matcher(String.valueOf(b.opt("learned")));
        if (System.getProperty("did") != null) System.out.println("   PC 가 받은 말: " + goal.replaceAll("\\s+", " ") + " | " + (did.find() ? did.group() : "한 일 없음"));
        List<String> t = new ArrayList<>();
        JSONArray n = b.optJSONArray("nodes");
        for (int i = 0; n != null && i < n.length(); i++) for (String k : new String[]{"text", "desc"}) if (!n.getJSONObject(i).optString(k).isEmpty()) t.add(n.getJSONObject(i).optString(k));
        JSONArray a = new JSONArray();
        JSONObject o = new JSONObject().put("ok", true).put("actions", a).put("source", "nvidia");
        if (pkg.equals(AppsApp.SHOP)) return reader(b, t, o, a);
        if (goal.contains("안내 시작")) return t.contains("안내 종료") || !t.contains("출발!") ? o.put("done", true).put("say", t.contains("안내 종료") ? "안내를 시작했어요." : "버튼을 찾지 못했어요.") : o.put("actions", a.put(act("click", "출발!", "")));
        if (goal.contains("리뷰")) return picmap(b, t, o, a);
        if (goal.contains("내 차로")) { // 1.59 기아 앱 계획: 보내기는 confirm_required:false (자리를 확인했다고)
            if (!pkg.equals(AppsApp.KIA)) return o.put("actions", a.put(new JSONObject().put("type", "open_app").put("package", AppsApp.KIA).put("app_name", "기아")));
            if (t.contains("목적지를 차량으로 전송했습니다.")) return o.put("done", true).put("say", "가상공원을 차로 보냈어요.");
            if (t.contains("내 차로 전송")) return o.put("actions", a.put(act("click", "내 차로 전송", "").put("confirm_required", mode0.contains("auto")).put("auto_after", mode0.contains("auto") ? 3 : 0).put("auto_text", "가상공원 — 내 차로 보낼게요.")));
            if (t.contains("가상공원 주차장")) return o.put("actions", a.put(act("click", "가상공원", "")));
            if (t.contains("지도")) return o.put("actions", a.put(act("click", "지도", "")));
            boolean edit = false;
            for (int i = 0; i < n.length(); i++) edit |= n.getJSONObject(i).optBoolean("editable");
            return o.put("actions", a.put(edit ? act("type_text", "장소, 주소 검색", "가상공원") : act("click", "장소, 주소 검색", "")));
        }
        if (goal.contains("편지")) { // 진짜 기록처럼: 목록에서 요약하지 않고 먼저 아래로 넘긴다
            boolean pic = !b.optString("screenshot_b64").isEmpty();
            if (!pkg.equals(AppsApp.MAIL)) return o.put("actions", a.put(new JSONObject().put("type", "open_app").put("package", AppsApp.MAIL).put("app_name", "포털")));
            if (mode0.contains("clip") && t.contains("받은편지함")) return o.put("done", true).put("say", ("편지함에 보이는 편지는 " + "가짜은행 보안팀, 총무팀 김가상, 가짜쇼핑, ".repeat(8)).substring(0, 172) + " 그리고 이 중에"); // 1.49 180자에서 잘린 답
            if (t.contains("99+ 편지함")) return o.put("actions", a.put(act("click", "99+ 편지함", "")));
            if (t.isEmpty() || !t.contains("받은편지함")) return o.put("done", true).put("used_vision", pic).put("say", pic ? "사진으로 읽음: 보안 로그인 알림, 회의실 변경" : "편지함을 못 읽었어요.");
            return o.put("actions", a.put(new JSONObject().put("type", "scroll").put("direction", "down")));
        }
        if (goal.contains("카톡 요약")) { // 1.69 카톡을 열어 안 읽은 글을 읽고 답 (speak)
            sees.add("PC 가 받은 kind '" + b.optString("kind") + "' 앞 " + pkg);
            if (!pkg.equals(AppsApp.TALK)) return o.put("actions", a.put(new JSONObject().put("type", "open_app").put("package", AppsApp.TALK).put("app_name", "카카오톡")));
            return o.put("done", true).put("speak", true).put("say", "새 글은 2개예요.");
        }
        if (goal.contains("구름 켜")) { // 1.69 대화 앱에서 시작해 다른 앱으로 (mode 에 tapfirst 가 있으면 대화 화면에서 먼저 하나 누른다)
            sees.add("앞 " + pkg + " 표시 " + b.optBoolean("no_external_ai") + " 기록 " + b.optJSONArray("history").length());
            if (pkg.equals(AppsApp.TALK) && mode0.contains("tapfirst") && plans < 3) return o.put("actions", a.put(new JSONObject().put("type", "scroll").put("direction", "down")));
            if (!pkg.equals(AppsApp.SKY)) return o.put("actions", a.put(new JSONObject().put("type", "open_app").put("package", AppsApp.SKY).put("app_name", "날씨")));
            return o.put("done", true).put("say", "맑아요.");
        }
        if (goal.contains("조용히 내려")) { // 1.68 quiet: 화면이 똑같아 보여도 되풀이로 멈추지 않는다 (mode 에 loud 가 있으면 표시 없이 — 예전처럼 멈추는지)
            if (!pkg.equals(AppsApp.SKY)) return o.put("actions", a.put(new JSONObject().put("type", "open_app").put("package", AppsApp.SKY).put("app_name", "날씨")));
            if (plans >= 9) return o.put("done", true).put("say", "여기까지 내렸어요.");
            return o.put("quiet", !mode0.contains("loud")).put("say", "내려 드릴게요").put("actions", a.put(new JSONObject().put("type", "scroll").put("direction", "down")));
        }
        if (goal.contains("부드럽게 내려")) { // 1.68 자동 스크롤: 할 수 있다고 알려 왔을 때만, 끝(done)과 함께 온다
            System.out.println("   PC 가 받은 can: " + b.opt("can"));
            if (!pkg.equals(AppsApp.SKY)) return o.put("actions", a.put(new JSONObject().put("type", "open_app").put("package", AppsApp.SKY).put("app_name", "날씨")));
            return o.put("done", true).put("say", "부드럽게 내려 드릴게요. 화면을 만지시면 멈춰요.").put("actions", a.put(new JSONObject().put("type", "auto_scroll").put("times", 1.0).put("seconds", 1800)));
        }
        if (goal.contains("날씨")) {
            if (!pkg.equals(AppsApp.SKY)) return o.put("actions", a.put(new JSONObject().put("type", "open_app").put("package", AppsApp.SKY).put("app_name", "날씨")));
            if (t.contains("습도 40%")) return o.put("done", true).put("say", "부산은 지금 9도예요.");
            String sig = pkg + "|" + String.join("|", t.subList(0, Math.min(18, t.size())));
            int n0 = same.merge(sig, 1, Integer::sum);
            if (n0 > 2 || goal.contains("(코치:") && goal.contains("다른 방법으로") && n0 > 1) { // 진짜 PC(mobile_coach.py)의 되풀이 막기
                String q = "같은 버튼을 눌러도 화면이 바뀌지 않아요. 다른 앱으로 열거나 직접 눌러 주실래요?";
                same.put(sig, n0 - 1);
                return o.put("done", true).put("say", q).put("actions", a.put(new JSONObject().put("type", "ask_user").put("question", q).put("text", q)));
            }
            return o.put("actions", a.put(act("click", "부산", "")));
        }
        if (goal.contains("메모")) {
            if (!pkg.equals(AppsApp.MEMO)) return o.put("actions", a.put(new JSONObject().put("type", "open_app").put("package", AppsApp.MEMO).put("app_name", "메모")));
            String memo = goal.replaceAll(".*메모에 ", "").replaceAll(" ?(적어|써).*", "");
            if (t.contains(memo)) return o.put("done", true).put("say", "메모에 적었어요.");
            if (t.contains("저장")) return o.put("actions", a.put(act("type_text", "내용을 입력하세요", memo)));
            a.put(act("click", "새 메모", ""));
            return multi ? o.put("actions", a.put(act("type_text", "", memo))) : o;
        }
        if (goal.contains("찾아봐") && t.contains("필터")) return o.put("done", true).put("say", "첫 번째는 '" + goal.replaceAll(".*유튜브에서 ", "").replaceAll(" ?\\d+개.*", "") + " 실시간 방송 1부'예요.");
        if (goal.contains("다크 모드") || goal.contains("배터리")) {
            if (!pkg.equals(AppsApp.SET)) a.put(new JSONObject().put("type", "open_app").put("package", AppsApp.SET).put("app_name", "설정"));
            else if (goal.contains("배터리")) {
                if (t.contains("73%")) o.put("done", true).put("say", "배터리는 73% 남았어요.");
                else a.put(act("click", "배터리", ""));
            } else if (mode0.startsWith("sw") && t.contains("다크 모드")) { // 1.64 스위치 상태를 보고 판단하는 PC
                Object on = null;
                int marked = 0;
                for (int i = 0; i < n.length(); i++) if (n.getJSONObject(i).has("checked")) {
                    marked++;
                    on = n.getJSONObject(i).get("checked");
                }
                phone.ev.add("PC: 상태 " + on + (marked == 1 ? "" : " ⚠ " + marked + "칸") + (b.has("pointed") ? " 가리킨 자리 " + b.get("pointed") : "") + (goal.contains("(코치:") ? " ⚠ 코치 덧말" : ""));
                if (Boolean.TRUE.equals(on)) o.put("done", true).put("say", "다크 모드를 켰어요.");
                else a.put(act("click", "다크 모드", ""));
            } else if (t.contains("다크 모드")) {
                if (b.optInt("step") > 1 && done) o.put("done", true).put("say", "다크 모드를 바꿨어요.");
                else {
                    a.put(act("click", "다크 모드", ""));
                    done = true;
                }
            } else a.put(act("click", t.contains("디스플레이") ? "디스플레이" : "화면 표시", ""));
            return o;
        }
        String word = goal.replaceAll(".*유튜브에서 ", "").replaceAll(" 틀어.*", "");
        if (t.contains("좋아요")) return o.put("done", true).put("say", word + " 영상을 틀었어요.");
        if (!pkg.equals(AppsApp.TUBE)) a.put(new JSONObject().put("type", "open_app").put("package", AppsApp.TUBE).put("app_name", "유튜브"));
        else if (t.contains("필터")) a.put(act("click", word + " 모음 2시간", ""));
        else if (t.contains(word + " 속보")) {
            JSONObject c = act("click", word, "");
            for (int i = 0; i < n.length(); i++) if (n.getJSONObject(i).optString("text").equals(word) && !n.getJSONObject(i).optBoolean("editable")) c.put("target_id", n.getJSONObject(i).optString("id"));
            a.put(c);
        }
        else if (t.contains("YouTube 검색")) {
            JSONObject c = act("type_text", "YouTube 검색", word); // 1.71 typeask 확인이 필요한 글 넣기 · typeauto 몇 초 안내 뒤
            if (mode0.contains("typea")) c.put("confirm_required", true).put("confirm_reason", mode0.contains("typeask") ? "이 칸은 한 번 여쭐게요." : "");
            if (mode0.contains("typeauto")) c.put("auto_after", 3);
            if (!String.valueOf(b.opt("can")).contains("type_confirm")) phone.ev.add("⚠ can 에 type_confirm 이 없음");
            a.put(c);
        }
        else if (t.contains("최근 본 검색어")) a.put(act("type_text", "", word)); // 앞에 넣은 글이 남아 있음
        else {
            a.put(act("click", "검색", "").put("target_id", "menu_item_view"));
            if (multi) a.put(act("type_text", "검색", word).put("target_id", "menu_item_view"));
        }
        return o;
    }

    static AppsApp phone;
    static final Set<String> heard = new TreeSet<>();
    static String readSig = "";
    static int readScrolls;

    /** 1.55 긴 화면을 끝까지 읽는 PC (연락 창구 ab2c): 아래로 열 번까지 넘기며 모으고, 같은 화면이 또 오면 끝인 줄 알고 답한다. */
    static JSONObject reader(JSONObject b, List<String> t, JSONObject o, JSONArray a) throws Exception {
        String goal = b.optString("goal"), sig = String.join("|", t).replaceAll("지금 .님이 보는 중", "");
        int longest = 0, all = 0;
        for (String s : t) {
            longest = Math.max(longest, s.length());
            all += s.length();
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("불만\\d+").matcher(s);
            while (m.find()) heard.add(m.group());
        }
        phone.ev.add("PC 물음" + (goal.contains("(코치:") ? " ⚠ 코치 덧말" : "") + (t.isEmpty() ? " ⚠ 글 없음" : "") + " (긴 칸 " + longest + "자, 모두 " + all + "자)");
        if (t.contains("리뷰 전체보기")) return o.put("actions", a.put(act("click", "리뷰 전체보기", "")));
        if (t.contains("찜한 사람")) return o.put("done", true).put("say", "이 화면에는 찜한 사람만 있어요.");
        for (String s : new String[]{"가짜 냄비", "가짜 주전자"}) if (mode0.contains("goods") && t.contains(s)) return o.put("actions", a.put(act("click", s.endsWith("냄비") ? "35" : "88", "")));
        if (mode0.contains("lack") && readScrolls >= 2) {
            phone.ev.add("PC: 못 찾음");
            if (mode0.contains("mark")) o.put("found", mode0.contains("markyes"));
            return o.put("done", true).put("say", mode0.contains("markyes") ? "후기에 혼자 고치기 어려워요라는 말이 많아요." : mode0.contains("mark") ? "상품 설명만 있는 화면이었어요." : "리뷰를 찾지 못했어요. 별점 옆 숫자를 눌러 리뷰 화면을 연 뒤 다시 시켜 주세요.");
        }
        if (sig.equals(readSig) || readScrolls >= 10) {
            phone.ev.add("PC: " + (sig.equals(readSig) ? "맨 아래" : "열 번") + " → 답함");
            readScrolls = 0;
            readSig = "";
            return o.put("done", true).put("say", mode0.contains("note") ? "단점은 손잡이가 헐거워지는 것이에요. 혼자 고치기 어려워요라는 말이 많고, 부품은 따로 살 수 없어요." : "단점은 " + heard.size() + "가지예요: 손잡이가 헐거워짐.");
        }
        if (mode0.contains("old")) return o.put("actions", a.put(new JSONObject().put("type", "scroll").put("direction", "down")));
        readSig = sig;
        readScrolls++;
        return o.put("say", "끝까지 읽고 있어요 (" + readScrolls + "화면째)").put("actions", a.put(new JSONObject().put("type", "scroll").put("direction", "down")));
    }
    static String mode0 = "";

    /** 진짜 PC 처럼 사진에서 단추를 찾아 자리(x·y 는 화면, rx·ry 는 천분율)를 준다. */
    static JSONObject picmap(JSONObject b, List<String> t, JSONObject o, JSONArray a) throws Exception {
        if (!b.optString("package").equals(AppsApp.PIX)) return o.put("actions", a.put(new JSONObject().put("type", "open_app").put("package", AppsApp.PIX).put("app_name", "그림지도")));
        o.put("used_vision", false);
        if (t.contains("리뷰 128개")) return o.put("done", true).put("say", "리뷰는 128개예요.");
        String raw = b.optString("screenshot_b64");
        int W = b.optInt("screen_w"), H = b.optInt("screen_h");
        if (raw.isEmpty() && mode0.contains("blindpc")) return o.put("actions", a.put(new JSONObject().put("type", "click").put("via", "vision").put("target_text", "리뷰 보기").put("x", 800).put("y", 1910)));
        if (raw.isEmpty()) return o.put("done", true).put("say", "화면에서 리뷰 버튼을 찾지 못했어요.");
        java.awt.image.BufferedImage i = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(Base64.getDecoder().decode(raw)));
        int w = i.getWidth(), h = i.getHeight(), n = 0, l = w, r = 0, u = h, d = 0, pink = 0, dark = 0;
        boolean green = false;
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int p = i.getRGB(x, y), R = p >> 16 & 255, G = p >> 8 & 255, B = p & 255;
            if (R > 200 && G < 90 && B > 200) pink++;
            if (R + G + B < 60) dark++;
            boolean gr = R < 60 && G > 140 && B < 110;
            if (!gr && !(R > 200 && G > 100 && G < 160 && B < 60) && !(R > 190 && G < 40 && B < 40)) continue;
            green |= gr;
            n++;
            l = Math.min(l, x);
            r = Math.max(r, x);
            u = Math.min(u, y);
            d = Math.max(d, y);
        }
        phone.ev.add("PC 가 받은 사진 " + w + "×" + h + "(화면 " + W + "×" + H + ", 까만 곳 " + dark * 100 / (w * h) + "%)" + (pink > 0 ? " ⚠ 알림이 찍힘" : "") + (Math.max(w, h) > 1024 ? " ⚠ 너무 큼" : ""));
        o.put("used_vision", true);
        if (n < 40) return o.put("done", true).put("say", "화면에서 리뷰 버튼을 찾지 못했어요.");
        int rx = (l + r) * 500 / w, ry = (u + d) * 500 / h, x = rx * W / 1000, y = ry * H / 1000;
        String name = green ? "더 보기" : mode0.contains("pay") ? "결제하기" : mode0.contains("del") ? "삭제" : mode0.contains("noname") ? "" : "리뷰 보기";
        String id = "";
        for (int k = 0; mode0.contains("byid") && k < b.optJSONArray("nodes").length(); k++) if (b.optJSONArray("nodes").getJSONObject(k).optString("id").startsWith("btn_rv")) id = b.optJSONArray("nodes").getJSONObject(k).optString("id");
        a.put(new JSONObject().put("type", "click").put("via", "vision").put("target_id", id).put("target_text", name).put("x", mode0.contains("wrong") ? x / 3 : x).put("y", y).put("rx", rx).put("ry", ry)
                .put("bounds", new JSONArray().put(x - 20).put(y - 20).put(x + 20).put(y + 20)).put("confirm_required", false).put("confirm_reason", ""));
        return o.put("done", mode0.contains("dead") || mode0.contains("sure"));
    }

    /** 1.44 네이버 지도의 안 읽히는 예약 창을 사진으로 보는 PC: 칸 번호 없이 자리만 준다. offby = 처음 두 번은 다른 시간을 고르려 함 */
    static void mapPc(MapApp f, String said, boolean offby) throws Exception {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\d+)명").matcher(said);
        String people = m.find() ? m.group(1) + "명" : "2명";
        java.time.LocalDate d = java.time.LocalDate.now().plusDays(1);
        int[] off = {offby ? 2 : 0};
        HttpServer pc = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        pc.setExecutor(Executors.newCachedThreadPool());
        pc.createContext("/", x -> {
            byte[] in = x.getRequestBody().readAllBytes();
            JSONObject o = new JSONObject();
            try {
                if (x.getRequestURI().getPath().endsWith("/plan")) {
                    Thread.sleep(3500);
                    JSONObject b = new JSONObject(new String(in, StandardCharsets.UTF_8));
                    boolean pic = !b.optString("screenshot_b64").isEmpty();
                    Object[] w = f.want(d.getMonthValue() + ". " + d.getDayOfMonth() + ".", people, "오후 6:00");
                    if (w != null && off[0] > 0 && ((String) w[0]).startsWith("오후")) {
                        off[0]--;
                        w = new Object[]{"오후 5:30", new int[]{20, 1120, 200, 1210}, w[2]};
                    }
                    f.events.add("PC 에 물음 (" + (pic ? "사진 있음" : "사진 없음") + ") → " + (w == null ? "못 찾음" : w[0]));
                    if (pic && w != null) {
                        int[] r = (int[]) w[1];
                        o.put("used_vision", true).put("actions", new JSONArray().put(new JSONObject().put("type", "click").put("via", "vision").put("target_id", "").put("target_text", w[0]).put("x", (r[0] + r[2]) / 2).put("y", (r[1] + r[3]) / 2)));
                    } else o.put("done", true).put("actions", new JSONArray()).put("say", "화면에서 버튼을 찾지 못했어요.");
                } else o.put("text", "").put("matched", false);
            } catch (Exception e) {
                e.printStackTrace();
            }
            byte[] b = o.toString().getBytes(StandardCharsets.UTF_8);
            x.sendResponseHeaders(200, b.length);
            x.getResponseBody().write(b);
            x.close();
        });
        pc.start();
        Field cc = Class.forName("app.jarvis.urlapp.CoachApi").getDeclaredField("cfgCache");
        cc.setAccessible(true);
        cc.set(null, new JSONObject().put("_origin", "http://127.0.0.1:" + pc.getAddress().getPort()));
    }

    /** 1.39 예약 중에 쓰는, 사진을 보는 PC: 사진 속 주황 칸을 찾아 자리로 답하고, 사진이 없으면 못 찾았다고 한다. */
    static void bookPc(List<String> ev, String name) throws Exception {
        HttpServer pc = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        pc.setExecutor(Executors.newCachedThreadPool());
        pc.createContext("/", x -> {
            byte[] in = x.getRequestBody().readAllBytes();
            JSONObject o = new JSONObject();
            try {
                if (x.getRequestURI().getPath().endsWith("/plan")) {
                    Thread.sleep(2600);
                    JSONObject b = new JSONObject(new String(in, StandardCharsets.UTF_8));
                    String raw = b.optString("screenshot_b64");
                    ev.add("PC 에 물음 (칸 " + b.getJSONArray("nodes").length() + (raw.isEmpty() ? ", 사진 없음)" : ", 사진 있음)"));
                    int n = 0;
                    long sx = 0, sy = 0;
                    java.awt.image.BufferedImage i = raw.isEmpty() ? null : javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(Base64.getDecoder().decode(raw)));
                    for (int v = 0; i != null && v < i.getHeight(); v++) for (int u = 0; u < i.getWidth(); u++) {
                        int c = i.getRGB(u, v);
                        if ((c >> 16 & 255) < 200 || (c >> 8 & 255) < 100 || (c >> 8 & 255) > 160 || (c & 255) > 60) continue;
                        n++;
                        sx += u;
                        sy += v;
                    }
                    if (n > 40) o.put("used_vision", true).put("actions", new JSONArray().put(new JSONObject().put("type", "click").put("via", "vision").put("target_id", "").put("target_text", name)
                            .put("x", sx * b.optInt("screen_w") / n / i.getWidth()).put("y", sy * b.optInt("screen_h") / n / i.getHeight())));
                    else o.put("done", true).put("actions", new JSONArray()).put("say", "화면에서 다음 버튼을 찾지 못했어요.");
                } else o.put("text", "").put("matched", false);
            } catch (Exception e) {
                e.printStackTrace();
            }
            byte[] b = o.toString().getBytes(StandardCharsets.UTF_8);
            x.sendResponseHeaders(200, b.length);
            x.getResponseBody().write(b);
            x.close();
        });
        pc.start();
        Field cc = Class.forName("app.jarvis.urlapp.CoachApi").getDeclaredField("cfgCache");
        cc.setAccessible(true);
        cc.set(null, new JSONObject().put("_origin", "http://127.0.0.1:" + pc.getAddress().getPort()));
    }

    static boolean done;
    static volatile boolean finished;
    static final Map<String, Integer> same = new HashMap<>();

    static void set(Object o, String n, Object v) throws Exception {
        Field f = o.getClass().getDeclaredField(n);
        f.setAccessible(true);
        f.set(o, v);
    }

    static Object get(Object o, String n) throws Exception {
        Field f = o.getClass().getDeclaredField(n);
        f.setAccessible(true);
        return f.get(o);
    }

    public static void main(String[] a) throws Exception {
        Class<?> cs = Class.forName("app.jarvis.urlapp.CoachService");
        String mode = a[0];
        AppsApp f = new AppsApp();
        sees = f.ev;
        Phone.NOW[0] = f;
        phone = f;
        mode0 = mode;
        if (mode.contains("pix")) f.pix = mode;
        f.tubeOnVideo = mode.contains("video");
        f.deaf = mode.contains("deaf");
        f.dark = mode.contains("dark");
        f.link = !mode.contains("nolink");
        f.busy = mode.contains("busy");
        f.told = !mode.contains("untold");
        f.ime = !mode.contains("noime");
        f.slow = mode.contains("slowopen") ? 1100 : 300;
        for (String s : new String[]{"slow", "left", "outer", "bar", "hand", "cover", "late", "tiny"}) if (mode.contains("x" + s)) f.stub = s;
        f.banner = mode.contains("banner");
        f.fill = mode.contains("fill");
        multi = mode.contains("multi");
        blanks = mode.contains("blank2") ? 2 : mode.contains("blank") || mode.contains("okfalse") ? 1 : 0;
        okFalse = mode.contains("okfalse");
        int think = mode.startsWith("read") ? 1500 : mode.contains("pc26") ? 2600 : 4000;
        Map<String, String> ap = android.content.pm.PackageManager.APPS;
        ap.put(AppsApp.TUBE, "유튜브");
        ap.put(AppsApp.SET, "설정");
        ap.put(AppsApp.MEMO, "메모");
        ap.put(AppsApp.SKY, "날씨");
        if (mode.contains("kia")) ap.put(mode.contains("kia2") ? "com.example.kia2" : AppsApp.KIA, mode.contains("kiako") ? "기아" : "Kia App");
        ap.put(AppsApp.PIX, "그림지도");
        ap.put(AppsApp.MAIL, "포털");
        if (mode.contains("mail")) {
            f.mail = mode.replaceAll("-.*", "");
            f.app = AppsApp.MAIL;
        }
        f.map = mode;
        if (mode.startsWith("read")) {
            f.app = AppsApp.SHOP;
            ap.put(AppsApp.SHOP, "가짜상점");
            if (mode.contains("full")) f.at.put(AppsApp.SHOP, "main");
            if (mode.contains("goods")) f.at.put(AppsApp.SHOP, "goods1");
        }
        if (mode.contains("aim")) {
            f.app = AppsApp.SET;
            f.at.put(AppsApp.SET, "display");
        }
        if (mode.contains("intalk")) f.app = AppsApp.TALK;
        if (mode.contains("other") && !mode.contains("aim")) f.at.put(AppsApp.TALK, "room:이순신");
        if (mode.contains("kt")) ap.put(AppsApp.CB, "재난문자");
        if (mode.contains("deafmap")) f.deaf = true;
        if (mode.contains("igway")) ap.put("com.instagram.android", "Instagram");
        if (!mode.contains("nomap")) ap.put(AppsApp.MAP, "카카오맵");
        ap.put("com.kakao.talk", "카카오톡");
        ap.put("com.kbstar.kbbank", "KB스타뱅킹");
        HttpServer pc = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        pc.setExecutor(Executors.newCachedThreadPool());
        pc.createContext("/", x -> {
            byte[] in = x.getRequestBody().readAllBytes();
            String p = x.getRequestURI().getPath(), out = "{\"ok\":true,\"matched\":false}";
            int[] code = {200};
            try {
                if (p.endsWith("/plan")) {
                    plans++;
                    if (mode.contains("broken")) throw new IllegalStateException("broken");
                    if (blanks-- > 0) {
                        Thread.sleep(300);
                        out = new JSONObject().put("ok", !okFalse).put("done", true).put("actions", new JSONArray()).put("source", "none").put("reason", "no_model")
                                .put("say", "지금 화면에서 안전하게 실행할 다음 버튼을 찾지 못했어요. 화면을 조금 옮기거나 직접 눌러 주세요.").toString();
                    } else if (mode.contains("kt")) { // 1.49 대화용 AI 가 답을 못 하던 날 (기록 2026-12-25 14:26)
                        f.ev.add("PC 에 대화 화면 물음");
                        Thread.sleep(3000);
                        out = new JSONObject().put("ok", true).put("done", false).put("actions", new JSONArray()).put("source", "none").put("reason", mode.contains("private") ? "no_model_private" : "no_model_warming").put("say", "켜고 있어요").toString();
                    } else {
                        Thread.sleep(think);
                        JSONObject q = new JSONObject(new String(in, StandardCharsets.UTF_8));
                        if (mode.contains("n90") && q.optJSONArray("nodes") != null) f.ev.add("칸 " + q.optJSONArray("nodes").length());
                        if (q.optBoolean("no_external_ai")) f.ev.add("PC: 바깥 AI 금지 표시");
                        out = plan(q).put("source", mode.contains("leak") ? "nvidia" : "claude").toString();
                    }
                } else if (p.endsWith("/command")) commands++;
                else if (p.endsWith("/ask")) { // 스스로 판단(AI) 은 오래 걸린다 (찰스님 기록 08:55: 32초)
                    asks++;
                    String ask = new JSONObject(new String(in, StandardCharsets.UTF_8)).optString("text");
                    if (mode.startsWith("read")) {
                        Thread.sleep(3000);
                        f.ev.add("⚠ PC 의 끝까지 읽기 대신 폰이 읽은 몇 쪽으로 답함");
                        out = new JSONObject().put("text", "폰이 읽은 몇 쪽만 보고 답함").toString();
                    } else if (ask.contains("화면을 보며 물으신 것")) {
                        Thread.sleep(3000);
                        f.ev.add("PC 가 읽은 글 " + ask.split("---")[1].trim().split("\n").length + "줄 (" + ask.length() + "자, 첫 줄 '" + ask.split("---")[1].trim().split("\n")[0] + "')");
                        out = new JSONObject().put("text", ask.contains("회의실") ? "1. 회의실이 3층으로 바뀜 2. 새 기기 로그인 확인" : "화면에 없음").toString();
                    } else {
                        Thread.sleep(8000);
                        out = "{\"text\":\"\"}";
                    }
                } else if (p.endsWith("/route/lookup")) { // 1.48 진짜 PC 의 모양 그대로 (server.py /api/route/lookup)
                    String q = java.net.URLDecoder.decode(x.getRequestURI().getRawQuery(), StandardCharsets.UTF_8), d = q.replaceAll(".*destination=([^&]*).*", "$1");
                    f.ev.add("장소 찾기 " + q);
                    Thread.sleep(1200);
                    JSONObject g = new JSONObject().put("name", d.equals("집") ? "우리 집" : d.equals("가온커피") ? "가온커피 부산서면점" : d.contains("엉뚱") ? "무지개주유소" : d).put("address", "서울 가상구 가상로 1").put("lat", 37.497942).put("lng", 127.027621);
                    JSONObject rt = new JSONObject().put("mode", "car").put("start", new JSONObject().put("name", "서울역").put("lat", 37.55).put("lng", 126.97)).put("goal", g).put("duration_min", 25);
                    if (mode.contains("many")) rt.put("candidates", new JSONArray().put(new JSONObject(g.toString()).put("name", "가온커피 문정점").put("lat", 37.48)).put(new JSONObject(g.toString()).put("name", "가온커피 장지점").put("lat", 37.47)));
                    if (d.contains("들러서") || d.contains("거쳐서")) { // 1.71 들를 곳 (연락 창구 5d4b): via·legs·kakao_app, 못 찾으면 여쭙는 말
                        String[] w = d.split(" (들러서|거쳐서) ");
                        g.put("name", w[w.length - 1].equals("집") ? "우리 집" : w[w.length - 1]);
                        JSONArray via = new JSONArray();
                        for (int i = 0; i < w.length - 1; i++) via.put(new JSONObject().put("name", w[i]).put("address", "서울 강남구 가상로 " + (i + 1)).put("lat", 37.51 + i / 100.0).put("lng", 127.05));
                        if (!mode.contains("oldpc")) rt.put("via", via).put("kakao_app", mode.contains("noapp") ? "" : "kakaomap://route?sp=37.55,126.97&vp=37.51,127.05&ep=37.5,127.1&by=CAR");
                        if (w[0].equals("어린이집")) {
                            out = "{\"error\":\"어느 ‘어린이집’에 들를까요? 이름이나 동네를 같이 말씀해 주세요.\"}";
                            code[0] = 404;
                        } else out = new JSONObject().put("route", rt).toString();
                    } else {
                    boolean no = d.contains("없는") || d.equals("집") && !q.contains("origin=");
                    out = no ? "{\"error\":\"자동차 경로를 찾지 못했어요.\"}" : new JSONObject().put("route", rt).toString();
                    if (no) code[0] = 404;
                    }
                } else if (p.endsWith("/status")) out = "{\"mobile_coach\":{\"enabled\":true" + (mode.contains("safe") ? ",\"chat_no_external_ai\":true" : "") + "}}";
            } catch (Exception e) {
                if (mode.contains("broken")) code[0] = 500;
                else e.printStackTrace();
            }
            byte[] b = out.getBytes(StandardCharsets.UTF_8);
            x.getResponseHeaders().set("Content-Type", "application/json");
            x.sendResponseHeaders(code[0], b.length);
            x.getResponseBody().write(b);
            x.close();
        });
        pc.start();
        if (!mode.contains("off")) {
            Field cc = Class.forName("app.jarvis.urlapp.CoachApi").getDeclaredField("cfgCache");
            cc.setAccessible(true);
            cc.set(null, new JSONObject().put("_origin", "http://127.0.0.1:" + pc.getAddress().getPort()));
        }
        Field uf = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        uf.setAccessible(true);
        Object svc = ((sun.misc.Unsafe) uf.get(null)).allocateInstance(cs);
        set(svc, "main", new android.os.Handler());
        for (Field x : cs.getDeclaredFields()) if (!Modifier.isStatic(x.getModifiers()) && !x.getType().isPrimitive()) {
            x.setAccessible(true);
            if (x.get(svc) != null) continue;
            if (x.getType() == String.class) x.set(svc, "");
            else if (x.getType() == ArrayDeque.class) x.set(svc, new ArrayDeque<>());
            else if (x.getType() == List.class && !x.getName().equals("trail")) x.set(svc, new ArrayList<>());
            else if (x.getType() == Set.class) x.set(svc, new HashSet<>());
            else if (x.getType() == Map.class) x.set(svc, new ConcurrentHashMap<>());
        }
        for (String s : new String[]{"localNote", "extraHint", "pendingHint", "folderAskApp"}) set(svc, s, null);
        Field le = cs.getDeclaredField("lastEventAt");
        le.setAccessible(true);
        f.event = () -> {
            try {
                le.set(svc, System.currentTimeMillis());
            } catch (Exception ignored) {
            }
        };
        Field chat = Class.forName("app.jarvis.urlapp.CoachPolicy").getDeclaredField("chatRead");
        chat.setAccessible(true);
        chat.set(null, true);
        if (mode.contains("taught")) { // 1.53 (기록 00:07~00:10) 예약 이야기를 하다가 다른 앱에서 보여 주며 가르치신 뒤 · taughtig 팔로우를 여러 번
            Method ps = null;
            for (Method m : Class.forName("app.jarvis.urlapp.CoachBook").getDeclaredMethods()) if (m.getName().equals("parse") && m.getParameterCount() == 3) ps = m;
            ps.setAccessible(true);
            set(svc, "bookReq", ps.invoke(null, "가상식당 내일 7시 2명 예약해줘", null, java.time.LocalDate.now()));
            Field ba = cs.getDeclaredField("bookAt");
            ba.setAccessible(true);
            ba.set(svc, System.currentTimeMillis() - 20_000);
            boolean ig = mode.contains("taughtig"), way = mode.contains("igway");
            String pk = ig ? "com.instagram.android" : AppsApp.MAIL;
            JSONArray st = new JSONArray();
            for (String w : way ? new String[]{"프로필", "152 팔로워", "프로필 사진 프로필 사진 gasang_ 가상이 메시지 보내기 닫기", "2,128 팔로워"} : ig ? new String[]{"요청됨", "메시지 보내기"} : new String[]{"99+ 편지함"}) st.put(new JSONObject().put("type", "click").put("pkg", pk).put("label", "앱").put("text", w));
            ((android.content.Context) svc).getSharedPreferences("urlapp_coach", 0).edit().putString("learn_recipes", new JSONArray().put(new JSONObject().put("way", way).put("goal", way ? "팔로우하기" : ig ? "팔로우 자동" : "편지 보기 자동")
                    .put("pkg", pk).put("label", "앱").put("at", System.currentTimeMillis()).put("steps", st)).toString()).apply();
        }
        if (mode.contains("n90")) ((android.content.Context) svc).getSharedPreferences("urlapp_coach", 0).edit().putInt("nodes_max", 90).apply(); // 1.71
        if (mode.contains("noeyes")) {
            Method m = cs.getDeclaredMethod("setEyes", android.content.Context.class, boolean.class);
            m.setAccessible(true);
            m.invoke(null, svc, false);
        }
        Thread no = new Thread(() -> {
            try {
                while (true) {
                    Object q = get(svc, "confirmQ");
                    if (q != null) {
                        boolean yes = mode.contains("yes");
                        f.ev.add("확인 카드 → " + (yes ? "네" : "아니요"));
                        ((ArrayBlockingQueue<Boolean>) q).offer(yes);
                        Thread.sleep(300);
                    }
                    Thread.sleep(50);
                }
            } catch (Exception ignored) {
            }
        });
        no.setDaemon(true);
        no.start();
        if (f.stub.equals("hand") && !mode.contains("alone")) { // 코치가 한 번 눌러 달라고 하면 2초 뒤에 누른다
            Method logs = Class.forName("app.jarvis.urlapp.CoachLog").getDeclaredMethod("all", android.content.Context.class);
            logs.setAccessible(true);
            Thread me = new Thread(() -> {
                try {
                    for (int seen = 0; ; Thread.sleep(200)) {
                        int n = 0;
                        for (Object s : (List<?>) logs.invoke(null, svc)) if (String.valueOf(s).contains("한 번 눌러 달라고 부탁")) n++;
                        if (n <= seen) continue;
                        seen = n;
                        Thread.sleep(2000);
                        f.hand();
                    }
                } catch (Exception ignored) {
                }
            });
            me.setDaemon(true);
            me.start();
        }
        if (System.getProperty("log") != null) Runtime.getRuntime().addShutdownHook(new Thread(() -> { // 시간이 다 되어 꺼질 때도 기록은 보여 준다
            try {
                if (finished) return;
                Method l = Class.forName("app.jarvis.urlapp.CoachLog").getDeclaredMethod("all", android.content.Context.class);
                l.setAccessible(true);
                System.out.println("⚠ 끝나기 전에 꺼짐 — " + String.join(" · ", new ArrayList<>(f.ev)));
                for (Object s : (List<?>) l.invoke(null, svc)) System.out.println("   " + s);
            } catch (Exception ignored) {
            }
        }));
        Method go = cs.getDeclaredMethod("runGoal", String.class, boolean.class);
        go.setAccessible(true);
        if (mode.contains("halt")) { // 1.52 16초 뒤 찰스님이 멈추심
            Method halt = cs.getDeclaredMethod("stopBy", String.class);
            halt.setAccessible(true);
            Thread th = new Thread(() -> {
                try {
                    Thread.sleep(16_000);
                    halt.invoke(svc, "🎙 고쳐 말하기");
                } catch (Exception e) {
                    System.out.println("⚠ 못 멈춤 " + e);
                }
            });
            th.setDaemon(true);
            th.start();
        }
        for (int k = 1; k < a.length; k++) {
            String s = a[k];
            if (s.equals("#")) { // 찰스님이 그 줄을 직접 누름
                f.hand();
                Thread.sleep(500);
                continue;
            }
            if (s.equals("$")) { // 1.57 다음 상품을 여심
                f.pages = 0;
                f.at.put(AppsApp.SHOP, "goods2");
                Thread.sleep(500);
                continue;
            }
            if (s.startsWith("@")) {
                Thread.sleep((long) (Double.parseDouble(s.substring(1)) * 1000));
                continue;
            }
            if (s.startsWith("!")) {
                f.global(2);
                Thread.sleep(400);
                s = s.substring(1);
            }
            if (k > 1 && mode.contains("renamed")) f.renamed = true;
            int p0 = plans, c0 = commands, e0 = f.ev.size(), q0 = asks;
            done = false;
            heard.clear();
            readSig = "";
            readScrolls = 0;
            if (mode.contains("aim")) { // 1.64 손으로 가리키며 말씀하심 (aimother = 다른 앱을 가리키신 뒤 화면이 바뀜)
                Class<?> ac = Class.forName("app.jarvis.urlapp.CoachPoint$Aim");
                java.lang.reflect.Constructor<?> mk = ac.getDeclaredConstructor();
                mk.setAccessible(true);
                Object aim = mk.newInstance();
                set(aim, "x", 760);
                set(aim, "y", 250);
                set(aim, "pkg", mode.contains("aimother") ? "com.example.other" : AppsApp.SET);
                set(svc, "goalAim", aim);
            }
            long t0 = System.currentTimeMillis();
            try {
                if (s.startsWith("*")) { // 1.59 말풍선이 부탁한 일 (mission): *<앱>*<앱 이름>*<할 일>
                    String[] m = s.split("\\*", 4);
                    Method mi = cs.getDeclaredMethod("runMission", String.class, String.class, String.class);
                    mi.setAccessible(true);
                    mi.invoke(svc, m[3], m[1], m[2]);
                } else go.invoke(svc, s, false);
            } catch (InvocationTargetException e) {
                e.getCause().printStackTrace();
            }
            Object task = get(svc, "task");
            System.out.println("“" + s + "” " + (System.currentTimeMillis() - t0) / 100 / 10.0 + "초 · PC에 물음 " + (plans - p0) + "번(읽기 " + (commands - c0) + (asks > q0 ? ", 스스로 판단 " + (asks - q0) : "") + ") → " + (task == null ? "(없음)" : String.valueOf(get(task, "end")).replace("\n", " / "))
                    + "\n     " + String.join(" · ", new ArrayList<>(f.ev).subList(e0, f.ev.size())) + (f.dark ? " · [다크 켜짐]" : ""));
        }
        finished = true;
        Method all = Class.forName("app.jarvis.urlapp.CoachLog").getDeclaredMethod("all", android.content.Context.class);
        all.setAccessible(true);
        if (System.getProperty("log") != null) for (Object s : (List<?>) all.invoke(null, svc)) System.out.println("   " + s);
        if (!android.graphics.Bitmap.live.isEmpty() || android.hardware.HardwareBuffer.open != 0) System.out.println("⚠ 버리지 않은 그림 " + android.graphics.Bitmap.live.size() + " · " + android.hardware.HardwareBuffer.open);
        System.exit(0);
    }
}
