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
 * 말이 '!'로 시작하면 그 앞에 홈 화면으로 간다. '@초'는 그만큼 쉰다.
 */
public class GoalMain {
    static int plans, commands;

    static JSONObject act(String type, String text, String value) throws Exception {
        return new JSONObject().put("type", type).put("target_text", text).put("text", value);
    }

    static JSONObject plan(JSONObject b) throws Exception {
        String goal = b.optString("goal"), pkg = b.optString("package");
        List<String> t = new ArrayList<>();
        JSONArray n = b.optJSONArray("nodes");
        for (int i = 0; n != null && i < n.length(); i++) for (String k : new String[]{"text", "desc"}) if (!n.getJSONObject(i).optString(k).isEmpty()) t.add(n.getJSONObject(i).optString(k));
        JSONArray a = new JSONArray();
        JSONObject o = new JSONObject().put("ok", true).put("actions", a);
        if (goal.contains("찾아봐") && t.contains("필터")) return o.put("done", true).put("say", "첫 번째는 '" + goal.replaceAll(".*유튜브에서 ", "").replaceAll(" ?\\d+개.*", "") + " 실시간 방송 1부'예요.");
        if (goal.contains("다크 모드") || goal.contains("배터리")) {
            if (!pkg.equals(AppsApp.SET)) a.put(new JSONObject().put("type", "open_app").put("package", AppsApp.SET).put("app_name", "설정"));
            else if (goal.contains("배터리")) {
                if (t.contains("73%")) o.put("done", true).put("say", "배터리는 73% 남았어요.");
                else a.put(act("click", "배터리", ""));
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
        else if (t.contains("YouTube 검색")) a.put(act("type_text", "YouTube 검색", word));
        else if (t.contains("최근 본 검색어")) a.put(act("type_text", "", word)); // 앞에 넣은 글이 남아 있음
        else a.put(act("click", "검색", ""));
        return o;
    }

    static boolean done;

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
        Phone.NOW[0] = f;
        f.tubeOnVideo = mode.contains("video");
        f.deaf = mode.contains("deaf");
        f.dark = mode.contains("dark");
        f.link = !mode.contains("nolink");
        f.busy = mode.contains("busy");
        f.told = !mode.contains("untold");
        Map<String, String> ap = android.content.pm.PackageManager.APPS;
        ap.put(AppsApp.TUBE, "유튜브");
        ap.put(AppsApp.SET, "설정");
        ap.put("com.kakao.talk", "카카오톡");
        ap.put("com.kbstar.kbbank", "KB스타뱅킹");
        HttpServer pc = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        pc.setExecutor(Executors.newCachedThreadPool());
        pc.createContext("/", x -> {
            byte[] in = x.getRequestBody().readAllBytes();
            String p = x.getRequestURI().getPath(), out = "{\"ok\":true,\"matched\":false}";
            try {
                if (p.endsWith("/plan")) {
                    plans++;
                    Thread.sleep(4000);
                    out = plan(new JSONObject(new String(in, StandardCharsets.UTF_8))).toString();
                } else if (p.endsWith("/command")) commands++;
            } catch (Exception e) {
                e.printStackTrace();
            }
            byte[] b = out.getBytes(StandardCharsets.UTF_8);
            x.getResponseHeaders().set("Content-Type", "application/json");
            x.sendResponseHeaders(200, b.length);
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
        Thread no = new Thread(() -> {
            try {
                while (true) {
                    Object q = get(svc, "confirmQ");
                    if (q != null) {
                        f.ev.add("확인 카드 → 아니요");
                        ((ArrayBlockingQueue<Boolean>) q).offer(false);
                        Thread.sleep(300);
                    }
                    Thread.sleep(50);
                }
            } catch (Exception ignored) {
            }
        });
        no.setDaemon(true);
        no.start();
        Method go = cs.getDeclaredMethod("runGoal", String.class, boolean.class);
        go.setAccessible(true);
        for (int k = 1; k < a.length; k++) {
            String s = a[k];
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
            int p0 = plans, c0 = commands, e0 = f.ev.size();
            done = false;
            long t0 = System.currentTimeMillis();
            try {
                go.invoke(svc, s, false);
            } catch (InvocationTargetException e) {
                e.getCause().printStackTrace();
            }
            Object task = get(svc, "task");
            System.out.println("“" + s + "” " + (System.currentTimeMillis() - t0) / 100 / 10.0 + "초 · PC에 물음 " + (plans - p0) + "번(읽기 " + (commands - c0) + ") → " + (task == null ? "(없음)" : String.valueOf(get(task, "end")).replace("\n", " / "))
                    + "\n     " + String.join(" · ", new ArrayList<>(f.ev).subList(e0, f.ev.size())) + (f.dark ? " · [다크 켜짐]" : ""));
        }
        Method all = Class.forName("app.jarvis.urlapp.CoachLog").getDeclaredMethod("all", android.content.Context.class);
        all.setAccessible(true);
        if (System.getProperty("log") != null) for (Object s : (List<?>) all.invoke(null, svc)) System.out.println("   " + s);
        System.exit(0);
    }
}
