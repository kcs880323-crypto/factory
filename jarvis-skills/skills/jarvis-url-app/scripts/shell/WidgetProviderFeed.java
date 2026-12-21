package app.jarvis.urlapp;

// 사이트 JSON 위젯 (--feed-widget, 자비스 1.50 '자비스 버스'). 앱이 직접 읽는다 (FeedWidget) — 위젯 스크립트와 따로.
//  - 제목 줄 오른쪽 ⟳: 누르면 바로 다시 읽음 (서버 0.5초, 숨은 웹 화면 없이)
//  - 위젯을 누르면 (1.51, 찰스님 "누르면 다른 버스 정거장으로 넘어가게 — 자비스가 열리는 게 아니라"):
//    정류장이 2곳 이상이면 다음 정류장(전체 → 1번 → 2번 → … → 전체, ?station=), 아니면 새로고침. 앱은 열지 않는다.
//    정류장 단추(지금 보는 정류장 이름)도 같은 동작. 바꾸자마자 그 정류장의 지난 값을 보이고 곧 새 값으로 바꾼다.
//  - 크기별 위젯 (1.51, --feed-sizes, 기본 4×3·4×2·2×2·4×1): WidgetProviderFeed(첫 크기)·Feed2·Feed3·Feed4.
//    모양 urlapp_widget_feed[2|3|4], 줄 수 <모양>_rows, 가로 한 줄 모양 <모양>_oneline (줄이 있으면 아래 줄을 숨김).
//  - 화면이 켜져 있고 위젯이 놓여 있을 때만 refresh_min 분마다 (깨우지 않는 알람). 꺼져 있으면 건너뜀.
// tone: pos = 강조색(곧 도착), neg = 흐린 색(미등록·도착 없음), 그 밖 = 보통.

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Resources;
import android.os.PowerManager;
import android.os.SystemClock;
import android.view.View;
import android.widget.RemoteViews;

import org.json.JSONObject;

import java.util.List;
import java.util.Locale;

public class WidgetProviderFeed extends AppWidgetProvider {
    static final String ACTION_REFRESH = "app.jarvis.urlapp.action.FEED_REFRESH";
    static final String ACTION_STATION = "app.jarvis.urlapp.action.FEED_STATION";
    static final String ACTION_AUTO = "app.jarvis.urlapp.action.FEED_AUTO";
    static final long BUSY_SHOW_MS = 25_000;   // '새로고침 중…'을 보이는 최대 시간
    static final long STALE_MS = 30_000;       // 놓거나 다시 그릴 때 이보다 오래된 값이면 새로 읽는다

    /** 크기 종류: "" 첫 크기, "2"·"3"·"4" 다른 크기 (모양 이름 urlapp_widget_feed + 종류). */
    String kind() {
        return "";
    }

    private static final Class<?>[] KINDS = {WidgetProviderFeed.class, WidgetProviderFeed2.class,
            WidgetProviderFeed3.class, WidgetProviderFeed4.class};
    private static final String[] KIND_NAMES = {"", "2", "3", "4"};

    @Override
    public void onUpdate(Context ctx, AppWidgetManager mgr, int[] ids) {
        mgr.updateAppWidget(ids, build(ctx, kind()));
        scheduleAuto(ctx);
        if (System.currentTimeMillis() - FeedWidget.lastAt(ctx) > STALE_MS) runNow(ctx);
    }

    @Override
    public void onEnabled(Context ctx) {
        scheduleAuto(ctx);
    }

    @Override
    public void onDisabled(Context ctx) {
        if (!placed(ctx)) cancelAuto(ctx); // 모든 크기를 홈 화면에서 치웠을 때만
    }

    @Override
    public void onReceive(Context ctx, Intent intent) {
        String a = intent == null ? null : intent.getAction();
        if (ACTION_REFRESH.equals(a)) {
            runNow(ctx);
            return;
        }
        if (ACTION_STATION.equals(a)) {
            if (FeedWidget.tapCycles(FeedWidget.stations(ctx).size())) {
                FeedWidget.cycleStation(ctx);
                redraw(ctx); // 정류장 이름과 그 정류장의 지난 값은 바로, 새 값은 곧
            }
            runNow(ctx);
            return;
        }
        if (ACTION_AUTO.equals(a)) {
            PowerManager pm = (PowerManager) ctx.getSystemService(Context.POWER_SERVICE);
            if ((pm == null || pm.isInteractive()) && placed(ctx)) runNow(ctx);
            else if (!placed(ctx)) cancelAuto(ctx);
            return;
        }
        super.onReceive(ctx, intent);
    }

    /** 그 자리에서 바로 읽는다 (작업 예약은 절전 때문에 미뤄질 수 있다). 끝날 때까지 방송을 붙잡아 둔다. */
    private void runNow(Context ctx) {
        final PendingResult pr = goAsync();
        try {
            FeedWidget.fetchAsync(ctx, pr::finish);
        } catch (RuntimeException e) {
            pr.finish();
        }
    }

    static int refreshMinutes(Context ctx) {
        JSONObject f = FeedWidget.config(ctx);
        return f == null ? 0 : Math.max(0, Math.min(60, f.optInt("refresh_min", 1)));
    }

    private static PendingIntent autoIntent(Context ctx) {
        return PendingIntent.getBroadcast(ctx, 21, new Intent(ctx, WidgetProviderFeed.class).setAction(ACTION_AUTO),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    static void scheduleAuto(Context ctx) {
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        int min = refreshMinutes(ctx);
        if (min <= 0 || !placed(ctx)) {
            am.cancel(autoIntent(ctx));
            return;
        }
        long every = min * 60_000L;
        am.setInexactRepeating(AlarmManager.ELAPSED_REALTIME, SystemClock.elapsedRealtime() + every, every, autoIntent(ctx));
    }

    static void cancelAuto(Context ctx) {
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        if (am != null) am.cancel(autoIntent(ctx));
    }

    /** 어느 크기든 홈 화면에 놓여 있는지. */
    static boolean placed(Context ctx) {
        AppWidgetManager mgr = AppWidgetManager.getInstance(ctx);
        if (mgr == null) return false;
        for (Class<?> c : KINDS) {
            try {
                int[] ids = mgr.getAppWidgetIds(new ComponentName(ctx, c));
                if (ids != null && ids.length > 0) return true;
            } catch (RuntimeException ignored) {
                // 매니페스트에 없는 크기
            }
        }
        return false;
    }

    /** 놓인 버스 위젯을 크기마다 모두 다시 그린다 (읽은 뒤·정류장을 바꾼 뒤·투명도를 바꾼 뒤). */
    static void redraw(Context ctx) {
        AppWidgetManager mgr = AppWidgetManager.getInstance(ctx);
        if (mgr == null) return;
        for (int i = 0; i < KINDS.length; i++) {
            try {
                int[] ids = mgr.getAppWidgetIds(new ComponentName(ctx, KINDS[i]));
                if (ids != null && ids.length > 0) mgr.updateAppWidget(ids, build(ctx, KIND_NAMES[i]));
            } catch (RuntimeException ignored) {
                // 매니페스트에 없는 크기 (또는 이 앱에 버스 위젯이 없음)
            }
        }
    }

    private static int id(Resources res, String pkg, String name) {
        return res.getIdentifier(name, "id", pkg);
    }

    private static int integer(Resources res, String pkg, String name, int fallback) {
        int r = res.getIdentifier(name, "integer", pkg);
        if (r == 0) return fallback;
        try {
            return res.getInteger(r);
        } catch (Resources.NotFoundException e) {
            return fallback;
        }
    }

    private static int color(Resources res, String pkg, String name, int fallback) {
        int c = res.getIdentifier(name, "color", pkg);
        if (c == 0) return fallback;
        try {
            return res.getColor(c, null);
        } catch (Resources.NotFoundException e) {
            return fallback;
        }
    }

    private static PendingIntent broadcast(Context ctx, int code, String action) {
        return PendingIntent.getBroadcast(ctx, code, new Intent(ctx, WidgetProviderFeed.class).setAction(action),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    static RemoteViews build(Context ctx, String kind) {
        Resources res = ctx.getResources();
        String pkg = ctx.getPackageName();
        String name = "urlapp_widget_feed" + (kind == null ? "" : kind);
        int layout = res.getIdentifier(name, "layout", pkg);
        if (layout == 0) {
            name = "urlapp_widget_feed";
            layout = res.getIdentifier(name, "layout", pkg);
        }
        RemoteViews v = new RemoteViews(pkg, layout);
        int bg = id(res, pkg, "w_bg");
        if (bg != 0) v.setInt(bg, "setImageAlpha", WidgetProvider.bgAlpha(WidgetProvider.transparency(ctx)));
        boolean ko = "ko".equals(Locale.getDefault().getLanguage());
        SharedPreferences p = FeedWidget.prefs(ctx);
        FeedWidget.Parsed data = FeedWidget.last(ctx);
        JSONObject cfg = FeedWidget.config(ctx);

        String title = data != null ? data.title : "";
        if (title.isEmpty()) title = cfg != null ? cfg.optString("label", "") : "";
        v.setTextViewText(id(res, pkg, "w_title"), title);

        // 그 모양에 있는 줄 수까지만 (줄 id 는 모양들이 같이 쓰므로, 모양에 없는 줄을 건드리면 위젯이 깨진다)
        int rowsInLayout = integer(res, pkg, name + "_rows", 0);
        int accent = color(res, pkg, "widget_accent", 0xFF4F46E5);
        int dim = color(res, pkg, "widget_note", 0xFF94A3B8);
        int normal = color(res, pkg, "widget_value", 0xFF0F172A);
        int label = color(res, pkg, "widget_label", 0xFF64748B);
        int shown = 0;
        for (int i = 0; i < Math.min(rowsInLayout, FeedWidget.MAX_ROWS); i++) {
            int row = id(res, pkg, "w_row" + (i + 1));
            if (row == 0) break;
            String[] r = data != null && i < data.rows.size() ? data.rows.get(i) : null;
            if (r == null) {
                v.setViewVisibility(row, View.GONE);
                continue;
            }
            v.setViewVisibility(row, View.VISIBLE);
            shown++;
            int lab = id(res, pkg, "w_label" + (i + 1)), val = id(res, pkg, "w_value" + (i + 1));
            v.setTextViewText(lab, r[0]);
            v.setTextViewText(val, r[1]);
            v.setTextColor(lab, "neg".equals(r[2]) ? dim : label);
            v.setTextColor(val, "pos".equals(r[2]) ? accent : "neg".equals(r[2]) ? dim : normal);
        }

        long busyAt = p.getLong("busy_at", 0);
        boolean busy = busyAt > 0 && System.currentTimeMillis() - busyAt < BUSY_SHOW_MS;
        int note = id(res, pkg, "w_note");
        v.setTextViewText(note, FeedWidget.noteLine(data, FeedWidget.lastAt(ctx), FeedWidget.failedAt(ctx),
                p.getString("why", ""), busy, ko));
        if (integer(res, pkg, name + "_oneline", 0) == 1) { // 가로 한 줄 모양: 줄이 있으면 그 줄, 없으면 안내 글
            v.setViewVisibility(note, shown > 0 ? View.GONE : View.VISIBLE);
        }

        // ⟳ 새로고침
        int refresh = id(res, pkg, "w_refresh");
        if (refresh != 0) {
            v.setViewVisibility(refresh, View.VISIBLE);
            v.setOnClickPendingIntent(refresh, broadcast(ctx, 22, ACTION_REFRESH));
        }

        // 위젯 전체와 정류장 단추: 다음 정류장 (2곳 미만이면 새로고침) — 앱은 열지 않는다
        PendingIntent tap = broadcast(ctx, 23, ACTION_STATION);
        List<FeedWidget.Station> list = FeedWidget.stations(ctx);
        int stationBtn = id(res, pkg, "w_station");
        if (stationBtn != 0) {
            if (FeedWidget.tapCycles(list.size())) {
                v.setViewVisibility(stationBtn, View.VISIBLE);
                v.setTextViewText(stationBtn, FeedWidget.stationLabel(list, FeedWidget.station(ctx), ko) + " ⇄");
                v.setOnClickPendingIntent(stationBtn, tap);
            } else {
                v.setViewVisibility(stationBtn, View.GONE);
            }
        }
        v.setOnClickPendingIntent(id(res, pkg, "w_root"), tap);
        return v;
    }
}
