package app.jarvis.urlapp;

// 사이트 JSON 위젯 (--feed-widget, 자비스 1.50 '자비스 버스'). 앱이 직접 읽는다 (FeedWidget) — 위젯 스크립트와 따로.
//  - 제목 줄 오른쪽 ⟳: 누르면 바로 다시 읽음 (서버 0.5초, 숨은 웹 화면 없이)
//  - 정류장 단추(정류장이 2곳 이상일 때만): 전체 → 1번 → 2번 → … → 전체 (?station=)
//  - 본문을 누르면 앱이 응답의 open 경로(예: /urlapp-card/bus)를 최상위 화면으로 연다 (iframe 아님)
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

    @Override
    public void onUpdate(Context ctx, AppWidgetManager mgr, int[] ids) {
        mgr.updateAppWidget(ids, build(ctx));
        scheduleAuto(ctx);
        if (System.currentTimeMillis() - FeedWidget.prefs(ctx).getLong("at", 0) > STALE_MS) runNow(ctx);
    }

    @Override
    public void onEnabled(Context ctx) {
        scheduleAuto(ctx);
    }

    @Override
    public void onDisabled(Context ctx) {
        cancelAuto(ctx);
    }

    @Override
    public void onReceive(Context ctx, Intent intent) {
        String a = intent == null ? null : intent.getAction();
        if (ACTION_REFRESH.equals(a)) {
            runNow(ctx);
            return;
        }
        if (ACTION_STATION.equals(a)) {
            FeedWidget.cycleStation(ctx);
            redraw(ctx); // 단추 글자는 바로 바뀌고 줄은 곧 새로 읽은 값으로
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

    static boolean placed(Context ctx) {
        try {
            AppWidgetManager mgr = AppWidgetManager.getInstance(ctx);
            int[] ids = mgr == null ? null : mgr.getAppWidgetIds(new ComponentName(ctx, WidgetProviderFeed.class));
            return ids != null && ids.length > 0;
        } catch (RuntimeException e) {
            return false; // 매니페스트에 없는 앱
        }
    }

    /** 놓인 버스 위젯을 모두 다시 그린다 (읽은 뒤·투명도를 바꾼 뒤). */
    static void redraw(Context ctx) {
        try {
            AppWidgetManager mgr = AppWidgetManager.getInstance(ctx);
            if (mgr == null) return;
            int[] ids = mgr.getAppWidgetIds(new ComponentName(ctx, WidgetProviderFeed.class));
            if (ids != null && ids.length > 0) mgr.updateAppWidget(ids, build(ctx));
        } catch (RuntimeException ignored) {
            // 매니페스트에 없는 앱
        }
    }

    private static int id(Resources res, String pkg, String name) {
        return res.getIdentifier(name, "id", pkg);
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

    static RemoteViews build(Context ctx) {
        Resources res = ctx.getResources();
        String pkg = ctx.getPackageName();
        RemoteViews v = new RemoteViews(pkg, res.getIdentifier("urlapp_widget_feed", "layout", pkg));
        int bg = id(res, pkg, "w_bg");
        if (bg != 0) v.setInt(bg, "setImageAlpha", WidgetProvider.bgAlpha(WidgetProvider.transparency(ctx)));
        boolean ko = "ko".equals(Locale.getDefault().getLanguage());
        SharedPreferences p = FeedWidget.prefs(ctx);
        FeedWidget.Parsed data = FeedWidget.last(ctx);
        JSONObject cfg = FeedWidget.config(ctx);

        String title = data != null ? data.title : "";
        if (title.isEmpty()) title = cfg != null ? cfg.optString("label", "") : "";
        v.setTextViewText(id(res, pkg, "w_title"), title);

        int rowsInLayout = 0;
        int rr = res.getIdentifier("urlapp_widget_feed_rows", "integer", pkg);
        try {
            rowsInLayout = rr != 0 ? res.getInteger(rr) : 0;
        } catch (Resources.NotFoundException ignored) {
            rowsInLayout = 0;
        }
        int accent = color(res, pkg, "widget_accent", 0xFF4F46E5);
        int dim = color(res, pkg, "widget_note", 0xFF94A3B8);
        int normal = color(res, pkg, "widget_value", 0xFF0F172A);
        int label = color(res, pkg, "widget_label", 0xFF64748B);
        for (int i = 0; i < Math.min(rowsInLayout, FeedWidget.MAX_ROWS); i++) {
            int row = id(res, pkg, "w_row" + (i + 1));
            if (row == 0) break;
            String[] r = data != null && i < data.rows.size() ? data.rows.get(i) : null;
            if (r == null) {
                v.setViewVisibility(row, View.GONE);
                continue;
            }
            v.setViewVisibility(row, View.VISIBLE);
            int lab = id(res, pkg, "w_label" + (i + 1)), val = id(res, pkg, "w_value" + (i + 1));
            v.setTextViewText(lab, r[0]);
            v.setTextViewText(val, r[1]);
            v.setTextColor(lab, "neg".equals(r[2]) ? dim : label);
            v.setTextColor(val, "pos".equals(r[2]) ? accent : "neg".equals(r[2]) ? dim : normal);
        }

        long busyAt = p.getLong("busy_at", 0);
        boolean busy = busyAt > 0 && System.currentTimeMillis() - busyAt < BUSY_SHOW_MS;
        v.setTextViewText(id(res, pkg, "w_note"), FeedWidget.noteLine(data, p.getLong("at", 0), p.getLong("failed_at", 0),
                p.getString("why", ""), busy, ko));

        // ⟳ 새로고침
        int refresh = id(res, pkg, "w_refresh");
        if (refresh != 0) {
            v.setViewVisibility(refresh, View.VISIBLE);
            v.setOnClickPendingIntent(refresh, PendingIntent.getBroadcast(ctx, 22,
                    new Intent(ctx, WidgetProviderFeed.class).setAction(ACTION_REFRESH),
                    PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
        }

        // 정류장 전환 (2곳 이상일 때만): 지금 보는 것 이름 — 전체 / 1번 이름 …
        int stationBtn = id(res, pkg, "w_station");
        if (stationBtn != 0) {
            List<FeedWidget.Station> list = FeedWidget.stations(ctx);
            if (list.size() >= 2) {
                String sel = FeedWidget.station(ctx);
                String name = ko ? "전체" : "All";
                for (FeedWidget.Station s : list) if (s.key.equals(sel)) name = s.name;
                v.setViewVisibility(stationBtn, View.VISIBLE);
                v.setTextViewText(stationBtn, name + " ⇄");
                v.setOnClickPendingIntent(stationBtn, PendingIntent.getBroadcast(ctx, 23,
                        new Intent(ctx, WidgetProviderFeed.class).setAction(ACTION_STATION),
                        PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
            } else {
                v.setViewVisibility(stationBtn, View.GONE);
            }
        }

        // 본문을 누르면 앱이 그 경로를 연다 (응답의 open, 없으면 앱 첫 화면)
        String open = data != null ? data.open : "";
        Intent i = new Intent(ctx, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (!open.isEmpty()) i.setAction(MainActivity.ACTION_OPEN).putExtra("path", open);
        else i.setAction(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        v.setOnClickPendingIntent(id(res, pkg, "w_root"), PendingIntent.getActivity(ctx, 24, i,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
        return v;
    }
}
