package sim;

import java.util.*;

/** 가짜 폰의 화면 켜짐·잠금·시간·알림. */
public class Ui {
    public static boolean screenOn = true, locked;
    public static int buzz;
    public static final List<String> opened = new ArrayList<>(), toasts = new ArrayList<>();
    public static final List<android.content.BroadcastReceiver> receivers = new ArrayList<>();
    public static android.os.Handler hold; // 이 손잡이에 맡긴 일은 하지 않고 모아 둔다
    public static final List<Runnable> held = new ArrayList<>();
    static final List<Object[]> later = new ArrayList<>();

    public static void later(Runnable r, long ms) {
        later.add(new Object[]{r, ms});
    }

    public static void drop(Runnable r) {
        later.removeIf(x -> r == null || x[0] == r);
    }

    /** ms 안에 하기로 한 일들을 한 번씩. */
    public static void pass(long ms) {
        List<Object[]> now = new ArrayList<>(later);
        now.sort(Comparator.comparingLong(x -> (long) x[1]));
        for (Object[] x : now) if ((long) x[1] <= ms && later.remove(x)) ((Runnable) x[0]).run();
        for (Object[] x : later) x[1] = Math.max(0, (long) x[1] - ms);
    }
}
