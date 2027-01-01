package sim;

import java.lang.reflect.*;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.*;

/**
 * 식당 예약 취소를 찰스님이 말한 그대로 (runGoal 부터) CoachService 코드로: UndoMain <상황> "<말>" ["다음 말"…]  (1.36, PC 는 꺼져 있음)
 * 처음: log 코치로 한 예약(기록이 있고 앱에도 있음) · old 그 예약이 어제 것 · app 앱에만 있음(직접 하신 예약) · gone 기록만 있고 앱에는 없음(직접 취소하심) · two 앱에 다른 예약 하나 더 · same 같은 가게의 다른 날 하나 더 · both 두 예약 다 코치로 함
 *   다 아니면 앱도 기록도 비어 있다 (먼저 예약하는 말부터). start 캐치테이블의 예약 목록을 보고 있음 · detail 상세를 보고 있음 · ct 캐치테이블 홈
 * 앱의 모양: CatchMine 의 on·cover·stuck·nolist·dead·far·split·fee·loss·fail·logout·ring·stale·late·nodock. no = 확인 카드에 '하지 않기'. nav = 네이버도 있음(NaverMine)
 */
public class UndoMain {
    static Class<?> cs;

    static Object get(Object o, String n) throws Exception {
        Field f = o.getClass().getDeclaredField(n);
        f.setAccessible(true);
        return f.get(o);
    }

    static void set(Object o, String n, Object v) throws Exception {
        Field f = o.getClass().getDeclaredField(n);
        f.setAccessible(true);
        f.set(o, v);
    }

    public static void main(String[] a) throws Exception {
        cs = Class.forName("app.jarvis.urlapp.CoachService");
        final Set<String> mode = new HashSet<>(Arrays.asList(a[0].split("[- ]")));
        final boolean yes = !mode.contains("no");
        MapApp map = new MapApp();
        map.timed = true;
        CatchApp ct = new CatchApp(map);
        map.ct = ct;
        for (Field f : CatchMine.class.getDeclaredFields()) if (f.getType() == boolean.class && mode.contains(f.getName())) f.setBoolean(ct.mine, true);
        ct.nochk = true;
        ct.row = mode.contains("row");
        LocalDate day = LocalDate.now().plusDays(1);
        CatchMine.Res one = new CatchMine.Res("문정송도갈비", "문정 · 육류,고기요리", day, "오후 1:00", 4, "RvSongdo01"),
                two = mode.contains("same") ? new CatchMine.Res("문정송도갈비", "문정 · 육류,고기요리", day.plusDays(7), "오후 6:30", 2, "RvSongdo02")
                        : new CatchMine.Res("산들갈비", "가락 · 육류,고기요리", day.plusDays(2), "오후 7:00", 2, "RvSandle01");
        boolean known = mode.contains("log") || mode.contains("old") || mode.contains("gone") || mode.contains("both");
        if (known && !mode.contains("gone") || mode.contains("app")) ct.mine.all.add(one);
        if (mode.contains("two") || mode.contains("same") || mode.contains("both")) ct.mine.all.add(two);
        ct.mine.cur = one;
        Phone.NOW[0] = map;
        if (mode.contains("start") || mode.contains("detail") || mode.contains("ct")) {
            Phone.NOW[0] = ct;
            ct.page = mode.contains("detail") ? "detail" : mode.contains("start") ? "mine" : "home";
        }
        Map<String, String> ap = android.content.pm.PackageManager.APPS;
        ap.put("com.nhn.android.nmap", "네이버지도");
        if (!mode.contains("nocatch")) ap.put(CatchApp.PKG, "캐치테이블");
        if (mode.contains("nav")) {
            ap.put("com.nhn.android.search", "네이버");
            map.nav = new NaverMine(map, mode);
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
        Runnable ev = () -> {
            try {
                le.set(svc, System.currentTimeMillis());
            } catch (Exception ignored) {
            }
        };
        ct.event = ev;
        if (map.nav != null) map.nav.event = ev;
        if (known) {
            Class<?> pc = Class.forName("app.jarvis.urlapp.CoachPc"), bk = Class.forName("app.jarvis.urlapp.CoachPc$Booking");
            List<Object> l = new ArrayList<>();
            for (CatchMine.Res r : mode.contains("both") ? new CatchMine.Res[]{two, one} : new CatchMine.Res[]{one}) {
                Constructor<?> k = bk.getDeclaredConstructor();
                k.setAccessible(true);
                Object b = k.newInstance();
                set(b, "kind", "reserve");
                set(b, "label", "「" + r.name + "」 " + r.day.getMonthValue() + "월 " + r.day.getDayOfMonth() + "일 " + r.time + " " + r.n + "명 (캐치테이블)");
                if (!mode.contains("before")) { // before = 1.35 가 남긴 기록 (label 만 있음)
                    set(b, "place", r.name);
                    set(b, "date", r.day.toString());
                    set(b, "time", r.time.contains("1:00") ? "13:00" : r.time.contains("7:00") ? "19:00" : "18:30");
                    set(b, "people", r.n);
                    set(b, "app", "catch");
                }
                set(b, "at", System.currentTimeMillis() - (mode.contains("old") ? 20 : 0) * 3600_000L - 60_000L);
                l.add(b);
            }
            Method tj = pc.getDeclaredMethod("toJson", List.class);
            tj.setAccessible(true);
            Method pf = cs.getDeclaredMethod("prefs", android.content.Context.class);
            pf.setAccessible(true);
            ((android.content.SharedPreferences) pf.invoke(null, svc)).edit().putString("book_log", String.valueOf(tj.invoke(null, l))).apply();
        }
        Thread no = new Thread(() -> {
            try {
                while (true) {
                    Object q = get(svc, "confirmQ");
                    if (q != null) {
                        map.events.add("확인 카드 → " + (yes ? "승인" : "아니요"));
                        Thread.sleep(400);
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
        Method go = cs.getDeclaredMethod("runGoal", String.class, boolean.class);
        go.setAccessible(true);
        Method all = Class.forName("app.jarvis.urlapp.CoachLog").getDeclaredMethod("all", android.content.Context.class);
        all.setAccessible(true);
        final int limit = Integer.getInteger("limit", 55); // 너무 오래 걸리면 거기까지 한 일을 보여 주고 끝낸다
        Thread dog = new Thread(() -> {
            try {
                Thread.sleep(limit * 1000L);
                System.out.println("[" + a[0] + "] ⏱ " + limit + "초가 지나도 안 끝남\n   " + String.join("\n   ", new ArrayList<>(map.events)));
                for (Object s : (List<?>) all.invoke(null, svc)) System.out.println("   " + s);
            } catch (Exception ignored) {
            }
            Runtime.getRuntime().halt(3);
        });
        dog.setDaemon(true);
        dog.start();
        for (int k = 1; k < a.length; k++) {
            long t0 = System.currentTimeMillis();
            int e0 = map.events.size();
            set(svc, "pcCard", null);
            map.events.add("── 말: " + a[k]);
            try {
                go.invoke(svc, a[k], false);
            } catch (InvocationTargetException e) {
                e.getCause().printStackTrace();
            }
            String[] c = (String[]) get(svc, "pcCard");
            Object task = get(svc, "task");
            System.out.println("[" + a[0] + "] “" + a[k] + "” " + (System.currentTimeMillis() - t0) / 100 / 10.0 + "초 → " + (c == null ? "(카드 없음) 끝=" + (task == null ? "없음" : String.valueOf(get(task, "end")).replace("\n", " / ")) : c[0] + " · " + c[1] + " · " + c[2].replace("\n", " / ")));
            List<String> now = new ArrayList<>(map.events).subList(e0, map.events.size());
            boolean bad = false;
            for (String e : now) bad |= e.contains("누름!") || e.contains("신청서를 닫음!");
            System.out.println((bad ? "[잘못 누름!] " : "[잘못 누름 없음] ") + String.join("\n   ", now));
        }
        StringBuilder left = new StringBuilder();
        for (CatchMine.Res r : ct.mine.live()) left.append(left.length() == 0 ? "" : ", ").append(r.name).append(" ").append(r.day);
        System.out.println("남은 예약: " + (left.length() == 0 ? "없음" : left) + (map.nav == null ? "" : " · 네이버 " + map.nav.left()));
        if (System.getProperty("log") != null) for (Object s : (List<?>) all.invoke(null, svc)) System.out.println("   " + s);
        System.exit(0);
    }
}
