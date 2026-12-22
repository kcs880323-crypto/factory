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
        while (lines.size() > MAX_LINES) lines.removeFirst();
        save(c);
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
