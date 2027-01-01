package app.jarvis.urlapp;

// 1.7 (찰스님 "내 사진첩에서 캡처한 사진이나 중복된 사진 다 지워 줘 하면 자비스 코치가 지워 줘야 돼"): 코치의 사진 정리 창.
// - 🎙 시키기에서 '사진·캡처·중복 + 지워/삭제/정리' 말이 오면 코치가 서버에 묻지 않고 이 창을 연다 (CoachPolicy.photoCleanup).
// - 폰의 사진 목록(MediaStore)만 읽는다 — 사진은 폰 밖으로 한 장도 보내지 않는다.
//   캡처 = 스크린샷 폴더·이름(CoachPolicy.isScreenshot), 중복 = 크기가 같은 사진끼리 내용 전체 SHA-256 이 같은 것
//   (묶음마다 가장 먼저 찍은 한 장은 남긴다 — CoachPolicy.duplicates). 즐겨찾기한 사진은 빼고 센다.
// - 몇 장·몇 MB 인지 먼저 보여 주고(작은 미리보기), [🗑 휴지통으로] → 안드로이드의 확인 창(시스템)에서 '허용'해야 옮긴다
//   (MediaStore.createTrashRequest, 안드로이드 11+). 휴지통은 30일 뒤 자동으로 비워지고 그 전엔 되살릴 수 있다.
// - 어떤 사진인지 말하지 않았으면(예: "사진 정리해 줘") 둘 다 고르지 않은 채로 보여 주고 고르게 한다. 사진 전체 지우기는 없다.

import android.Manifest;
import android.app.Activity;
import android.app.PendingIntent;
import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.Intent;
import android.content.IntentSender;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.MediaStore;
import android.provider.Settings;
import android.util.Size;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.io.InputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public class PhotoCleanActivity extends Activity {
    static final String EXTRA_SHOTS = "shots", EXTRA_DUPS = "dups";
    private static final int REQ_PERM = 71, REQ_TRASH = 72;
    private static final int CHUNK = 300; // 휴지통 요청 한 번에 (안드로이드 확인 창 하나)
    private static final int INK = Color.rgb(15, 23, 42), GRAY = Color.rgb(100, 116, 139);

    private LinearLayout panel;
    private TextView status;
    private volatile boolean dead;
    private boolean wantShots, wantDups, partial;
    private final List<CoachPolicy.Photo> shots = new ArrayList<>(), dups = new ArrayList<>();
    private CheckBox cbShots, cbDups;
    private Button trashBtn;
    private List<Long> queue = new ArrayList<>();
    private int queuePos, moved;
    private long movedBytes;
    private final Map<Long, Long> sizeOf = new HashMap<>();

    static void start(android.content.Context c, boolean shots, boolean dups) {
        c.startActivity(new Intent(c, PhotoCleanActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION)
                .putExtra(EXTRA_SHOTS, shots).putExtra(EXTRA_DUPS, dups));
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        wantShots = getIntent().getBooleanExtra(EXTRA_SHOTS, false);
        wantDups = getIntent().getBooleanExtra(EXTRA_DUPS, false);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        getWindow().setDimAmount(0.45f);
        FrameLayout root = new FrameLayout(this);
        root.setOnClickListener(v -> close());
        panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(20), dp(18), dp(20), dp(12));
        panel.setClickable(true);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.WHITE);
        bg.setCornerRadius(dp(22));
        panel.setBackground(bg);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        lp.setMargins(dp(18), dp(40), dp(18), dp(40));
        root.addView(panel, lp);
        setContentView(root);
        header();
        if (Build.VERSION.SDK_INT < 30) {
            say("이 폰은 안드로이드 11보다 낮아서 코치가 사진을 휴지통으로 옮길 수 없어요 — 갤러리 앱에서 직접 지워 주세요.");
            buttons(false);
            return;
        }
        if (hasPhotoAccess()) scan();
        else askPermission();
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private void header() {
        panel.removeAllViews();
        TextView title = new TextView(this);
        title.setText("🧹 사진 정리");
        title.setTextSize(17);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(INK);
        panel.addView(title);
        status = new TextView(this);
        status.setTextSize(13.5f);
        status.setTextColor(GRAY);
        status.setPadding(0, dp(6), 0, dp(6));
        panel.addView(status);
    }

    private void say(String t) {
        if (status != null) status.setText(t);
    }

    // ---------- 권한 (사진 보기만 — 고른 사진만 허용하면 그 사진만 보인다) ----------

    private boolean granted(String p) {
        return checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED;
    }

    private boolean hasPhotoAccess() {
        partial = false;
        if (Build.VERSION.SDK_INT >= 33) {
            if (granted(Manifest.permission.READ_MEDIA_IMAGES)) return true;
            if (Build.VERSION.SDK_INT >= 34 && granted(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)) {
                partial = true;
                return true;
            }
            return false;
        }
        return granted(Manifest.permission.READ_EXTERNAL_STORAGE);
    }

    private void askPermission() {
        say("사진첩에서 캡처·중복 사진을 찾으려면 '사진 보기' 권한이 필요해요. 사진은 폰 밖으로 보내지 않아요.");
        String[] p = Build.VERSION.SDK_INT >= 34
                ? new String[]{Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED}
                : Build.VERSION.SDK_INT >= 33 ? new String[]{Manifest.permission.READ_MEDIA_IMAGES}
                : new String[]{Manifest.permission.READ_EXTERNAL_STORAGE};
        requestPermissions(p, REQ_PERM);
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] perms, int[] res) {
        super.onRequestPermissionsResult(req, perms, res);
        if (req != REQ_PERM) return;
        if (hasPhotoAccess()) {
            scan();
            return;
        }
        say("'사진 보기'를 허용하지 않아 찾을 수 없어요. 설정 → 권한 → 사진 및 동영상 → '모두 허용'을 눌러 주세요.");
        LinearLayout row = row();
        row.addView(button("설정 열기", v -> {
            try {
                startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (RuntimeException ignored) {
                // 설정 화면 없음
            }
            close();
        }));
        row.addView(button("닫기", v -> close()));
        panel.addView(row);
    }

    // ---------- 찾기 (백그라운드) ----------

    private void scan() {
        header();
        say("사진첩을 살펴보는 중…");
        ProgressBar pb = new ProgressBar(this);
        panel.addView(pb, new LinearLayout.LayoutParams(dp(36), dp(36)));
        new Thread(this::scanWork, "photo-clean").start();
    }

    private void post(Runnable r) {
        if (!dead) runOnUiThread(() -> {
            if (!dead) r.run();
        });
    }

    private void scanWork() {
        List<CoachPolicy.Photo> all = new ArrayList<>();
        List<CoachPolicy.Photo> shotList = new ArrayList<>();
        ContentResolver cr = getContentResolver();
        Uri base = MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
        String[] proj = {MediaStore.MediaColumns._ID, MediaStore.MediaColumns.SIZE, "datetaken", MediaStore.MediaColumns.DATE_ADDED,
                MediaStore.MediaColumns.RELATIVE_PATH, MediaStore.MediaColumns.BUCKET_DISPLAY_NAME, MediaStore.MediaColumns.DISPLAY_NAME,
                MediaStore.MediaColumns.IS_FAVORITE};
        try (Cursor c = cr.query(base, proj, null, null, null)) {
            if (c != null) {
                while (c.moveToNext() && !dead) {
                    long id = c.getLong(0), size = c.getLong(1);
                    long taken = c.isNull(2) ? 0 : c.getLong(2);
                    if (taken <= 0 && !c.isNull(3)) taken = c.getLong(3) * 1000L;
                    if (!c.isNull(7) && c.getInt(7) == 1) continue; // 즐겨찾기한 사진은 건드리지 않는다
                    CoachPolicy.Photo p = new CoachPolicy.Photo(id, size, taken, "");
                    all.add(p);
                    sizeOf.put(id, size);
                    if (CoachPolicy.isScreenshot(c.getString(4), c.getString(5), c.getString(6))) shotList.add(p);
                }
            }
        } catch (RuntimeException e) {
            post(() -> {
                header();
                say("사진첩을 읽지 못했어요 (" + e.getClass().getSimpleName() + ").");
                buttons(false);
            });
            return;
        }
        // 중복: 크기가 같은 사진만 내용을 끝까지 읽어 비교 (크기가 다르면 같은 사진일 수 없다)
        Map<Long, Integer> sameSize = new HashMap<>();
        for (CoachPolicy.Photo p : all) if (p.size > 0) sameSize.merge(p.size, 1, Integer::sum);
        List<CoachPolicy.Photo> cand = new ArrayList<>();
        for (CoachPolicy.Photo p : all) if (p.size > 0 && sameSize.get(p.size) > 1) cand.add(p);
        int n = 0;
        for (CoachPolicy.Photo p : cand) {
            if (dead) return;
            n++;
            if (n % 10 == 1) {
                final int k = n;
                post(() -> say("똑같은 사진인지 비교하는 중… " + k + " / " + cand.size()));
            }
            p.hash = sha256(cr, ContentUris.withAppendedId(base, p.id));
        }
        List<CoachPolicy.Photo> dupList = CoachPolicy.duplicates(cand);
        final int total = all.size();
        post(() -> {
            shots.clear();
            shots.addAll(shotList);
            dups.clear();
            dups.addAll(dupList);
            CoachLog.add(this, "사진", "사진 " + total + "장에서 캡처 " + shotList.size() + "장 · 중복 " + dupList.size() + "장 찾음");
            showResult(total);
        });
    }

    private static String sha256(ContentResolver cr, Uri u) {
        try (InputStream in = cr.openInputStream(u)) {
            if (in == null) return "";
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[65536];
            int r;
            while ((r = in.read(buf)) > 0) md.update(buf, 0, r);
            StringBuilder sb = new StringBuilder();
            for (byte x : md.digest()) sb.append(String.format(Locale.ROOT, "%02x", x));
            return sb.toString();
        } catch (Exception e) {
            return ""; // 못 읽은 사진은 중복으로 치지 않는다
        }
    }

    // ---------- 결과 ----------

    private static String mb(long bytes) {
        return String.format(Locale.ROOT, "%.1fMB", bytes / 1048576.0);
    }

    private static long bytes(List<CoachPolicy.Photo> l) {
        long s = 0;
        for (CoachPolicy.Photo p : l) s += Math.max(0, p.size);
        return s;
    }

    private void showResult(int total) {
        header();
        String head = "사진 " + total + "장을 살펴봤어요." + (partial ? "\n⚠ '고른 사진만' 허용이라 그 사진만 봤어요 — 전부 보려면 설정에서 '모두 허용'." : "");
        if (!wantShots && !wantDups) head += "\n어떤 사진을 지울지 골라 주세요 (사진 전체를 지우지는 않아요).";
        say(head);
        cbShots = new CheckBox(this);
        cbShots.setText("📸 캡처(스크린샷) " + shots.size() + "장 · " + mb(bytes(shots)));
        cbShots.setTextColor(INK);
        cbShots.setChecked(wantShots && !shots.isEmpty());
        cbShots.setEnabled(!shots.isEmpty());
        cbShots.setOnCheckedChangeListener((v, on) -> updateTrash());
        panel.addView(cbShots);
        panel.addView(thumbs(shots));
        cbDups = new CheckBox(this);
        cbDups.setText("👯 중복 " + dups.size() + "장 · " + mb(bytes(dups)) + "\n똑같은 사진 중 가장 먼저 찍은 한 장은 남겨요");
        cbDups.setTextColor(INK);
        cbDups.setChecked(wantDups && !dups.isEmpty());
        cbDups.setEnabled(!dups.isEmpty());
        cbDups.setOnCheckedChangeListener((v, on) -> updateTrash());
        panel.addView(cbDups);
        panel.addView(thumbs(dups));
        TextView note = new TextView(this);
        note.setText("즐겨찾기한 사진은 빼요. [휴지통으로]를 누르면 안드로이드 확인 창이 한 번 더 떠요 — '허용'해야 옮기고, 휴지통에서 30일 동안 되살릴 수 있어요.");
        note.setTextSize(12f);
        note.setTextColor(GRAY);
        note.setPadding(0, dp(6), 0, 0);
        panel.addView(note);
        buttons(true);
        updateTrash();
    }

    /** 지울 사진 미리보기 (앞에서 8장, 폰 안에서만). */
    private View thumbs(List<CoachPolicy.Photo> list) {
        HorizontalScrollView sv = new HorizontalScrollView(this);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        sv.addView(row);
        if (list.isEmpty()) return sv;
        List<Long> ids = new ArrayList<>();
        for (int i = 0; i < Math.min(8, list.size()); i++) ids.add(list.get(i).id);
        new Thread(() -> {
            for (long id : ids) {
                if (dead) return;
                Bitmap bm;
                try {
                    bm = getContentResolver().loadThumbnail(ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id),
                            new Size(dp(56), dp(56)), null);
                } catch (Exception e) {
                    continue;
                }
                final Bitmap b = bm;
                post(() -> {
                    ImageView iv = new ImageView(this);
                    iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                    iv.setImageBitmap(b);
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(52), dp(52));
                    lp.setMargins(0, dp(2), dp(4), dp(4));
                    row.addView(iv, lp);
                });
            }
        }, "photo-thumb").start();
        return sv;
    }

    private Set<Long> chosen() {
        Set<Long> ids = new LinkedHashSet<>();
        if (cbShots != null && cbShots.isChecked()) for (CoachPolicy.Photo p : shots) ids.add(p.id);
        if (cbDups != null && cbDups.isChecked()) for (CoachPolicy.Photo p : dups) ids.add(p.id);
        return ids;
    }

    private void updateTrash() {
        if (trashBtn == null) return;
        int n = chosen().size();
        trashBtn.setText(n == 0 ? "🗑 휴지통으로" : "🗑 휴지통으로 (" + n + "장)");
        trashBtn.setEnabled(n > 0);
    }

    private LinearLayout row() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.END);
        row.setPadding(0, dp(8), 0, 0);
        return row;
    }

    private Button button(String text, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setOnClickListener(l);
        return b;
    }

    private void buttons(boolean withTrash) {
        LinearLayout row = row();
        row.addView(button("닫기", v -> close()));
        if (withTrash) {
            trashBtn = button("🗑 휴지통으로", v -> startTrash());
            trashBtn.setTypeface(Typeface.DEFAULT_BOLD);
            row.addView(trashBtn);
        }
        panel.addView(row);
    }

    // ---------- 휴지통으로 (안드로이드 확인 창에서 허용해야) ----------

    private void startTrash() {
        queue = new ArrayList<>(chosen());
        queuePos = 0;
        moved = 0;
        movedBytes = 0;
        if (queue.isEmpty()) return;
        if (trashBtn != null) trashBtn.setEnabled(false);
        nextChunk();
    }

    private void nextChunk() {
        if (queuePos >= queue.size()) {
            finishTrash(true);
            return;
        }
        List<Uri> uris = new ArrayList<>();
        for (int i = queuePos; i < Math.min(queue.size(), queuePos + CHUNK); i++) {
            uris.add(ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, queue.get(i)));
        }
        try {
            PendingIntent pi = MediaStore.createTrashRequest(getContentResolver(), uris, true);
            say(queue.size() > CHUNK ? "안드로이드 확인 창에서 '허용'을 눌러 주세요 (" + (queuePos / CHUNK + 1) + " / "
                    + ((queue.size() + CHUNK - 1) / CHUNK) + "번째)" : "안드로이드 확인 창에서 '허용'을 눌러 주세요.");
            startIntentSenderForResult(pi.getIntentSender(), REQ_TRASH, null, 0, 0, 0);
        } catch (IntentSender.SendIntentException | RuntimeException e) {
            say("휴지통으로 옮기지 못했어요 (" + e.getClass().getSimpleName() + ").");
            finishTrash(false);
        }
    }

    @Override
    protected void onActivityResult(int req, int code, Intent data) {
        super.onActivityResult(req, code, data);
        if (req != REQ_TRASH) return;
        if (code != RESULT_OK) {
            finishTrash(false);
            return;
        }
        int end = Math.min(queue.size(), queuePos + CHUNK);
        for (int i = queuePos; i < end; i++) {
            moved++;
            Long s = sizeOf.get(queue.get(i));
            movedBytes += s == null ? 0 : Math.max(0, s);
        }
        queuePos = end;
        nextChunk();
    }

    private void finishTrash(boolean all) {
        header();
        CoachLog.add(this, "사진", moved == 0 ? all ? "옮길 사진이 없었음" : "안드로이드 확인 창에서 취소 — 지운 사진 없음" : "휴지통으로 " + moved + "장" + (all ? "" : " (나머지는 취소)")); // 1.49 기록에 결과가 안 남던 것
        if (moved == 0) say(all ? "옮길 사진이 없어요." : "취소했어요 — 지운 사진은 없어요.");
        else say("✅ " + moved + "장(" + mb(movedBytes) + ")을 휴지통으로 옮겼어요." + (all ? "" : " 나머지는 취소했어요.")
                + "\n휴지통에서 30일 동안 되살릴 수 있어요.");
        buttons(false);
    }

    private void close() {
        if (!dead && moved == 0) CoachLog.add(this, "사진", "정리 창을 닫음 — 지운 사진 없음");
        dead = true;
        finish();
        overridePendingTransition(0, 0);
    }

    @Override
    protected void onDestroy() {
        dead = true;
        super.onDestroy();
    }
}
