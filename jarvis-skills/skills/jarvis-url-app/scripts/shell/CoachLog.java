package app.jarvis.urlapp;

import android.content.Context;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/**
 * 1.16 코치 기록 (찰스님 "로그 기록 보는 장치도 만들어서 어디서 왜 실패하는지 보게 해").
 * 시킨 일마다 어느 길로 갔는지(배운 방법·파일 정리·PC 계획…), 화면·계획·누른 것·못 찾은 것·넘기기 결과를 한 줄씩 남긴다.
 * 폰 안(앱 전용 폴더)에만 두고 서버로 보내지 않는다. 코치 화면의 '🧾 기록 보기'에서 보고, 복사·지우기는 찰스님이 한다.
 * 적지 않는 것: 입력한 글자(글자 수만)·비밀번호 칸·보호 앱(금융·인증) 화면 글자.
 */
final class CoachLog {
    static final int MAX_LINES = 600;
    private static final String FILE = "coach_log.txt";
    private static final ArrayDeque<String> lines = new ArrayDeque<>();
    private static boolean loaded;

    private CoachLog() {
    }

    private static File file(Context c) {
        return new File(c.getFilesDir(), FILE);
    }

    private static void load(Context c) {
        if (loaded) return;
        loaded = true;
        try {
            File f = file(c);
            if (f.isFile()) {
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                try (FileInputStream in = new FileInputStream(f)) { // 안드로이드 7 에는 Files 가 없다
                    byte[] buf = new byte[8192];
                    for (int k; (k = in.read(buf)) > 0; ) b.write(buf, 0, k);
                }
                for (String s : new String(b.toByteArray(), StandardCharsets.UTF_8).split("\n")) if (!s.isEmpty()) lines.addLast(s);
            }
        } catch (Exception ignored) {
            // 처음이거나 못 읽음
        }
        while (lines.size() > MAX_LINES) lines.removeFirst();
    }

    private static void save(Context c) {
        try (FileOutputStream o = new FileOutputStream(file(c))) {
            o.write(String.join("\n", lines).getBytes(StandardCharsets.UTF_8));
        } catch (Exception ignored) {
            // 저장 못 해도 코치는 계속
        }
    }

    /** 한 줄 남기기. */
    static synchronized void add(Context c, String tag, String msg) {
        if (c == null) return;
        load(c);
        lines.addLast(CoachPolicy.logLine(System.currentTimeMillis(), tag, msg));
        fold(lines);
        while (lines.size() > MAX_LINES) lines.removeFirst();
        save(c);
    }

    private static final java.util.regex.Pattern AGAIN = java.util.regex.Pattern.compile(" ⟲ 같은 기록 (\\d+)번 더 \\(~\\d\\d:\\d\\d:\\d\\d\\)$");

    /** 시각·걸린 시간·칸 수만 다른 줄은 같은 줄로 본다. */
    private static String same(String s) {
        String x = AGAIN.matcher(s).replaceAll("");
        return (x.length() > 9 ? x.substring(9) : x).replaceAll("\\d+\\.\\d초", "0초").replaceAll("(칸|보임|글|누를 곳|단추|자식) \\d+", "$1 0");
    }

    /**
     * 1.47 같은 줄 묶음(1~4줄)이 세 번 이어지면 하나로 접는다 (찰스님 기록 00:12:27~59: 되풀이한 줄 백여 개가 앞의 명령·버전을 밀어냈다).
     * 처음 두 번은 그대로 남고, 그 뒤는 마지막 줄에 '⟲ 같은 기록 n번 더'로 센다.
     */
    static void fold(ArrayDeque<String> q) {
        List<String> l = new ArrayList<>();
        java.util.Iterator<String> it = q.descendingIterator();
        while (it.hasNext() && l.size() < 12) l.add(it.next()); // 맨 뒤부터
        for (int p = 1; p <= 4 && l.size() >= p * 3; p++) {
            boolean ok = true;
            for (int i = 0; i < p && ok; i++) ok = !l.get(i).contains("━━━━") && same(l.get(i)).equals(same(l.get(i + p))) && same(l.get(i)).equals(same(l.get(i + p * 2)));
            if (!ok) continue;
            String at = l.get(0).substring(0, 8);
            for (int i = 0; i < p; i++) q.removeLast();
            String last = q.removeLast();
            java.util.regex.Matcher m = AGAIN.matcher(last);
            int n = m.find() ? Integer.parseInt(m.group(1)) : 0;
            q.addLast(AGAIN.matcher(last).replaceAll("") + " ⟲ 같은 기록 " + (n + 1) + "번 더 (~" + at + ")");
            return;
        }
    }

    /** 새로 시킨 일의 시작 줄. */
    static void start(Context c, String heard) {
        add(c, "시작", "━━━━ " + (heard == null ? "" : heard));
    }

    static synchronized List<String> all(Context c) {
        load(c);
        return new ArrayList<>(lines);
    }

    static synchronized void clear(Context c) {
        load(c);
        lines.clear();
        save(c);
    }
}
