package com.yufan.weather;

import android.app.AlarmManager;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Build;

import androidx.core.app.NotificationCompat;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * 天气的「通知栏常驻 + 定时刷新」。
 *
 *   · 30 分钟一次，用 AlarmManager 的 inexact repeating（不需要精确闹钟权限）
 *   · 开关在天气页长按城市名 → 天气设置里；关掉会 cancel 闹钟并撤掉通知
 *   · 点通知直接打开天气页（WeatherActivity extra: page=4）
 */
public final class WeatherNotify {

    static final String CHANNEL = "yf_weather";
    static final int ID = 0x7A11;
    static final long PERIOD = 30 * 60 * 1000L;

    private WeatherNotify() { }

    // ───────── 开关 ─────────

    public static void enable(Context c) {
        WeatherSource.setNotify(c, true);
        schedule(c);
        refreshAsync(c);
    }

    public static void disable(Context c) {
        WeatherSource.setNotify(c, false);
        cancelAlarm(c);
        try {
            NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.cancel(ID);
        } catch (Throwable ignored) { }
    }

    /** 应用启动时调用：开关开着就补一次刷新（重启后闹钟会丢，这里顺手重排） */
    public static void ensure(Context c) {
        if (!WeatherSource.notifyOn(c)) return;
        schedule(c);
        refreshAsync(c);
    }

    // ───────── 闹钟 ─────────

    static PendingIntent alarmIntent(Context c) {
        Intent i = new Intent(c, WeatherTick.class);
        i.setAction(WeatherTick.ACTION);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        return PendingIntent.getBroadcast(c, 42, i, flags);
    }

    public static void schedule(Context c) {
        try {
            AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;
            am.setInexactRepeating(AlarmManager.RTC, System.currentTimeMillis() + 60_000L,
                    PERIOD, alarmIntent(c));
        } catch (Throwable ignored) { }
    }

    public static void cancelAlarm(Context c) {
        try {
            AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
            if (am != null) am.cancel(alarmIntent(c));
        } catch (Throwable ignored) { }
    }

    // ───────── 取数 + 弹出 ─────────

    /** 子线程抓一整套，成功就更新通知；调用方不必等 */
    public static void refreshAsync(final Context c) {
        final Context app = c.getApplicationContext();
        new Thread(new Runnable() {
            @Override public void run() {
                WeatherApi.Bundle b = null;
                try { b = WeatherApi.load(app); } catch (Throwable ignored) { }
                if (b == null || !b.hasData()) {
                    // 抓不到就退回缓存，至少别让通知占位显示「--」
                    b = WeatherApi.fromJson(WeatherStore.get(app).cache());
                }
                if (b == null || !b.hasData()) return;
                try {
                    WeatherStore st = WeatherStore.get(app);
                    st.saveCache(WeatherApi.toJson(b));
                    st.markSync();
                } catch (Throwable ignored) { }
                post(app, b);
            }
        }, "wx-notify").start();
    }

    /** 只用缓存立刻刷一次（开开关时的即时反馈） */
    public static void updateFromCache(Context c) {
        WeatherApi.Bundle b = WeatherApi.fromJson(WeatherStore.get(c).cache());
        if (b != null && b.hasData()) post(c.getApplicationContext(), b);
    }

    static void post(Context c, WeatherApi.Bundle b) {
        try {
            ensureChannel(c);
            String city = WeatherStore.get(c).city();
            String temp = b.obs.ok && b.obs.temp.length() > 0 ? b.obs.temp + "°" : "--";
            String text = b.obs.ok && b.obs.text.length() > 0 ? b.obs.text
                    : (b.hours.isEmpty() ? "" : WeatherApi.wmoText(b.hours.get(0).code));
            String title = city + " " + temp + (text.length() > 0 ? " " + text : "");
            String body = WeatherPage.alertText(b);
            if (body.length() == 0) {
                int days = b.days == null ? 0 : b.days.size();
                body = days > 8 ? "点开查看 24 小时与 " + (days - 1) + " 天预报"
                                : (days > 0 ? "点开查看 24 小时与 " + days + " 天预报"
                                            : "点开查看 24 小时预报");
            }
            String when = new SimpleDateFormat("HH:mm", Locale.CHINA).format(new Date(b.at));
            String sub = when + " 更新 · " + b.src;

            Intent open = new Intent(c, WeatherActivity.class);
            open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            open.putExtra("page", 4);
            int piFlags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= 23) piFlags |= PendingIntent.FLAG_IMMUTABLE;
            PendingIntent pi = PendingIntent.getActivity(c, 7, open, piFlags);

            Bitmap icon = iconFor(c, b);
            NotificationCompat.Builder nb = new NotificationCompat.Builder(c, CHANNEL)
                    .setSmallIcon(R.mipmap.ic_launcher)
                    .setContentTitle(title)
                    .setContentText(body)
                    .setSubText(sub)
                    .setOngoing(true)
                    .setOnlyAlertOnce(true)
                    .setShowWhen(false)
                    .setPriority(NotificationCompat.PRIORITY_LOW)
                    .setContentIntent(pi);
            if (icon != null) nb.setLargeIcon(icon);

            NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.notify(ID, nb.build());
        } catch (Throwable ignored) { }
    }

    /** 用 24 小时里「现在」那个图标当大图标（读 drawable-nodpi 的 ic_wx_*） */
    static Bitmap iconFor(Context c, WeatherApi.Bundle b) {
        try {
            int res;
            if (b.hours.isEmpty()) {
                res = MiniChart.iconResFor(3, false);
            } else {
                WeatherApi.Hour h = b.hours.get(0);
                res = MiniChart.iconResFor(h.code, isNight(h.time));
            }
            return BitmapFactory.decodeResource(c.getResources(), res);
        } catch (Throwable t) {
            return null;
        }
    }

    static boolean isNight(String iso) {
        if (iso == null) return false;
        int t = iso.indexOf('T');
        int hour = 12;
        try { if (t >= 0 && iso.length() >= t + 3) hour = Integer.parseInt(iso.substring(t + 1, t + 3)); }
        catch (Throwable ignored) { }
        return hour < 6 || hour >= 18;
    }

    static void ensureChannel(Context c) {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        if (nm.getNotificationChannel(CHANNEL) != null) return;
        NotificationChannel ch = new NotificationChannel(CHANNEL, "天气提醒",
                NotificationManager.IMPORTANCE_LOW);
        ch.setDescription("常驻显示当前城市天气与提醒，30 分钟更新一次");
        ch.setShowBadge(false);
        nm.createNotificationChannel(ch);
    }

    /** 给界面用：一行「韶关 8° 多云 · 阵雨，出门带伞」 */
    public static String oneLine(WeatherApi.Bundle b, String city) {
        if (b == null) return "";
        String temp = b.obs.ok && b.obs.temp.length() > 0 ? b.obs.temp + "°" : "";
        String text = b.obs.ok && b.obs.text.length() > 0 ? b.obs.text
                : (b.hours.isEmpty() ? "" : WeatherApi.wmoText(b.hours.get(0).code));
        String tip = WeatherPage.alertText(b);
        StringBuilder sb = new StringBuilder(city).append(" ").append(temp);
        if (text.length() > 0) sb.append(" ").append(text);
        if (tip.length() > 0) sb.append(" · ").append(tip);
        return sb.toString();
    }
}
