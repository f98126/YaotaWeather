package com.yufan.weather;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.widget.RemoteViews;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * 桌面天气小组件：4×2 主卡 / 2×2 简版 / 4×1 条状。
 *
 *   · 每次刷新先拿缓存渲染（秒出），再后台抓一份新的回填
 *   · 点击任意位置 → 打开 App 天气页
 */
public class WeatherWidget extends AppWidgetProvider {

    public static final String ACTION_REFRESH = "com.yufan.weather.WIDGET_REFRESH";

    /** 组件刷新周期：5 分钟（系统 updatePeriodMillis 给不了这么密，靠 AlarmManager 打点） */
    static final long TICK_MS = 5 * 60 * 1000L;

    @Override
    public void onUpdate(Context context, AppWidgetManager mgr, int[] ids) {
        for (int id : ids) renderFromCache(context, mgr, id);
        scheduleTick(context);
        fetchAndRender(context);
    }

    @Override
    public void onEnabled(Context context) {
        super.onEnabled(context);
        scheduleTick(context);
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        super.onReceive(context, intent);
        if (intent != null && ACTION_REFRESH.equals(intent.getAction())) {
            AppWidgetManager mgr = AppWidgetManager.getInstance(context);
            int[] ids = mgr.getAppWidgetIds(new ComponentName(context, WeatherWidget.class));
            for (int id : ids) renderFromCache(context, mgr, id);
            fetchAndRender(context);
        }
    }

    /** 心跳：先用缓存重画（秒出），再后台抓一份新的回填 */
    static void tick(Context c) {
        try {
            AppWidgetManager mgr = AppWidgetManager.getInstance(c);
            for (ComponentName cn : allComponents(c)) {
                int[] ids = mgr.getAppWidgetIds(cn);
                for (int id : ids) renderFromCache(c, mgr, id);
            }
        } catch (Throwable ignored) { }
        scheduleTick(c);
        fetchAndRender(c);
    }

    static PendingIntent tickIntent(Context c) {
        Intent i = new Intent(c, WidgetTick.class);
        i.setAction(WidgetTick.ACTION);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        return PendingIntent.getBroadcast(c, 43, i, flags);
    }

    public static void scheduleTick(Context c) {
        try {
            AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;
            am.setInexactRepeating(AlarmManager.RTC,
                    System.currentTimeMillis() + TICK_MS, TICK_MS, tickIntent(c));
        } catch (Throwable ignored) { }
    }

    public static void cancelTick(Context c) {
        try {
            AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
            if (am != null) am.cancel(tickIntent(c));
        } catch (Throwable ignored) { }
    }

    /** 让所有组件的实例重画一遍（App 里数据更新后调用） */
    public static void refreshAll(Context c) {
        try {
            Intent i = new Intent(c, WeatherWidget.class);
            i.setAction(ACTION_REFRESH);
            c.getApplicationContext().sendBroadcast(i);
        } catch (Throwable ignored) { }
    }

    /** 三个尺寸各是一个 receiver，取全部实例 */
    static ComponentName[] allComponents(Context c) {
        return new ComponentName[]{
                new ComponentName(c, WeatherWidget.class),
                new ComponentName(c, WeatherWidget22.class),
                new ComponentName(c, WeatherWidget41.class)
        };
    }

    /** 只拿缓存重画（数据刚存进缓存时调用，不再重复联网） */
    public static void pushCache(Context c) {
        try {
            AppWidgetManager mgr = AppWidgetManager.getInstance(c);
            for (ComponentName cn : allComponents(c)) {
                int[] ids = mgr.getAppWidgetIds(cn);
                for (int id : ids) renderFromCache(c, mgr, id);
            }
        } catch (Throwable ignored) { }
    }

    /** 后台抓一份新的再回填；外部（如通知刷新）也可直接调 */
    public static void fetchAndRender(final Context context) {
        final Context app = context.getApplicationContext();
        new Thread(new Runnable() {
            @Override public void run() {
                WeatherApi.Bundle b = null;
                try { b = WeatherApi.load(app); } catch (Throwable ignored) { }
                if (b == null || !b.hasData()) return;
                try {
                    WeatherStore st = WeatherStore.get(app);
                    st.saveCache(WeatherApi.toJson(b));
                    st.markSync();
                } catch (Throwable ignored) { }
                pushAll(app, b);
            }
        }, "wx-widget").start();
    }

    static void pushAll(Context c, WeatherApi.Bundle b) {
        try {
            AppWidgetManager mgr = AppWidgetManager.getInstance(c);
            for (ComponentName cn : allComponents(c)) {
                int[] ids = mgr.getAppWidgetIds(cn);
                for (int id : ids) {
                    RemoteViews rv = build(c, mgr, id, b);
                    if (rv != null) mgr.updateAppWidget(id, rv);
                }
            }
        } catch (Throwable ignored) { }
    }

    static void renderFromCache(Context c, AppWidgetManager mgr, int id) {
        WeatherApi.Bundle b = WeatherApi.fromJson(WeatherStore.get(c).cache());
        if (b == null || !b.hasData()) return;
        RemoteViews rv = build(c, mgr, id, b);
        if (rv != null) mgr.updateAppWidget(id, rv);
    }

    // ───────── 逐卡渲染 ─────────

    static RemoteViews build(Context c, AppWidgetManager mgr, int id, WeatherApi.Bundle b) {
        int layout = 0;
        try {
            android.appwidget.AppWidgetProviderInfo info = mgr.getAppWidgetInfo(id);
            if (info != null) layout = info.initialLayout;
        } catch (Throwable ignored) { }
        if (layout == 0) layout = R.layout.widget_weather_4x2;

        RemoteViews rv = new RemoteViews(c.getPackageName(), layout);
        String city = WeatherStore.get(c).city();

        String temp = b.obs.ok && b.obs.temp.length() > 0 ? b.obs.temp + "°"
                : (b.hours.isEmpty() ? "--" : Math.round(b.hours.get(0).temp) + "°");
        String text = b.obs.ok && b.obs.text.length() > 0 ? b.obs.text
                : (b.hours.isEmpty() ? "" : WeatherApi.wmoText(b.hours.get(0).code));
        String alert = WeatherPage.alertText(b);
        String range = rangeLine(b);
        String tip = alert.length() > 0 ? alert : range;
        String extra = new SimpleDateFormat("HH:mm", Locale.CHINA).format(new Date(b.at)) + " 更新";
        if (b.air.ok) extra = "AQI " + Math.round(b.air.aqi) + " " + WeatherApi.aqiLevel(b.air.aqi) + " · " + extra;
        // 4×2 底部只有一行空间：没有提醒语时把最高/最低并到 AQI 那一行
        boolean mergeLine = layout == R.layout.widget_weather_4x2 && alert.length() == 0 && range.length() > 0;
        if (mergeLine) { tip = ""; extra = range + " · " + extra; }

        boolean night;
        int code;
        if (!b.hours.isEmpty()) {
            WeatherApi.Hour h = b.hours.get(0);
            code = h.code;
            night = WeatherNotify.isNight(h.time);
        } else if (!b.days.isEmpty()) {
            code = b.days.get(0).code;
            night = false;
        } else {
            code = 3;
            night = false;
        }

        // 实况文字优先（中国天气网给的是「中雨」这种），让卡片配色跟文字对得上
        if (b.obs.ok && b.obs.text.length() > 0) {
            int oc = WeatherApi.codeOfText(b.obs.text);
            if (oc >= 0) code = oc;
        }
        int mainC = 0xFF12233B;
        int subC = 0xFF2C4767;
        int faintC = 0xCC3E5C7E;
        int lineC = 0xFF2C5F97;
        int fillC = 0x332C5F97;

        try {
            rv.setTextColor(R.id.w_city, subC);
            rv.setTextColor(R.id.w_temp, mainC);
            rv.setTextColor(R.id.w_text, subC);
            rv.setTextColor(R.id.w_tip, subC);
            rv.setTextColor(R.id.w_extra, faintC);
        } catch (Throwable ignored) { }

        // 整卡底图（按卡宽高比给像素，两块位图加起来别超 ~0.9MB，RemoteViews 走 Binder）
        int gw, gh;
        if (layout == R.layout.widget_weather_4x2) { gw = 300; gh = 238; }
        else if (layout == R.layout.widget_weather_4x1) { gw = 420; gh = 92; }
        else { gw = 240; gh = 240; }
        try {
            float rad = 11f * c.getResources().getDisplayMetrics().density;
            android.graphics.Bitmap bg = WxArt.card(c, code, gw, gh, rad,
                    WeatherSource.widgetAlpha(c));
            if (bg != null) rv.setImageViewBitmap(R.id.w_bg, bg);
            else rv.setInt(R.id.w_bg, "setBackgroundColor", 0xFFEAF1F7);
        } catch (Throwable ignored) { }

        rv.setTextViewText(R.id.w_city, city);
        rv.setTextViewText(R.id.w_temp, temp);
        rv.setTextViewText(R.id.w_text, text);
        rv.setTextViewText(R.id.w_tip, tip);
        rv.setTextViewText(R.id.w_extra, extra);
        try {
            boolean slim = layout == R.layout.widget_weather_4x1;
            rv.setViewVisibility(R.id.w_tip,
                    (mergeLine || slim) ? android.view.View.GONE : android.view.View.VISIBLE);
            if (slim) {
                rv.setViewVisibility(R.id.w_city, android.view.View.GONE);
                rv.setViewVisibility(R.id.w_extra, android.view.View.GONE);
            }
        } catch (Throwable ignored) { }

        // 曲线条位图按「实际显示像素」给，给大了再缩小会糊
        // 宽高比必须跟 ImageView 的实际可视区一致（fitXY 会拉伸），否则曲线/字体/图标会被纵向拉长
        float dn = c.getResources().getDisplayMetrics().density;
        int bw, bh;
        boolean showTime;
        if (layout == R.layout.widget_weather_4x2) {
            bw = Math.round(345 * dn); bh = Math.round(119 * dn); showTime = true;   // 4×2 可视区 ≈345×119dp
        } else if (layout == R.layout.widget_weather_4x1) {
            bw = Math.round(210 * dn); bh = Math.round(44 * dn); showTime = false;   // 4×1 可视区 ≈210×44dp
        } else {
            bw = Math.round(146 * dn); bh = Math.round(112 * dn); showTime = true;   // 2×2 可视区 ≈146×112dp
        }
        try {
            android.graphics.Bitmap sp = WidgetStrip.draw(c, b, bw, bh,
                    lineC, fillC, subC, faintC, showTime,
                    layout != R.layout.widget_weather_4x1);
            if (sp != null) rv.setImageViewBitmap(R.id.w_spark, sp);
        } catch (Throwable ignored) { }

        rv.setImageViewResource(R.id.w_icon, MiniChart.iconResFor(code, night));

        Intent open = new Intent(c, WeatherActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        open.putExtra("page", 4);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        rv.setOnClickPendingIntent(R.id.w_root,
                PendingIntent.getActivity(c, 11, open, flags));
        return rv;
    }


    /** 没有提醒语时的兜底：最高/最低 */
    static String rangeLine(WeatherApi.Bundle b) {
        if (b.days.isEmpty()) return "";
        WeatherApi.Day d = b.days.get(0);
        return Math.round(d.tmax) + "° / " + Math.round(d.tmin) + "°";
    }
}







