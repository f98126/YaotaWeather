package com.yufan.weather;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * 天气数据源与提醒设置（独立 SharedPreferences）。
 *
 *   0  Open-Meteo    免 key，逐小时+逐天+空气，最全（默认）
 *   1  中国天气网     免 key，实况+生活指数+5 天；逐小时用 Open-Meteo 补
 *   2  和风天气       需自己填 key（免费开发版 1000 次/天），逐小时+7 天+空气
 */
public final class WeatherSource {

    public static final int OPEN_METEO = 0;
    public static final int CN_WEATHER = 1;
    public static final int QWEATHER = 2;

    private static final String SP = "yf_weather_src";
    private static final String K_SRC = "src";
    private static final String K_QKEY = "qkey";
    private static final String K_NOTIFY = "notify";
    private static final String K_RAIN_SPEED = "rain_speed";
    private static final String K_WIDGET_ALPHA = "widget_alpha";

    private WeatherSource() { }

    private static SharedPreferences sp(Context c) {
        return c.getApplicationContext().getSharedPreferences(SP, Context.MODE_PRIVATE);
    }

    public static int get(Context c) {
        int v = sp(c).getInt(K_SRC, OPEN_METEO);
        return (v < 0 || v > 2) ? OPEN_METEO : v;
    }

    public static void set(Context c, int src) {
        sp(c).edit().putInt(K_SRC, src).apply();
    }

    public static String name(int src) {
        switch (src) {
            case CN_WEATHER: return "中国天气网";
            case QWEATHER: return "和风天气";
            default: return "Open-Meteo";
        }
    }

    /** 当前生效的数据源名字 */
    public static String name(Context c) {
        return name(get(c));
    }

    /** 和风 key（用户自己填；空则自动回退 Open-Meteo） */
    public static String qKey(Context c) {
        String s = sp(c).getString(K_QKEY, "");
        return s == null ? "" : s.trim();
    }

    public static void setQKey(Context c, String key) {
        sp(c).edit().putString(K_QKEY, key == null ? "" : key.trim()).apply();
    }

    /** 通知栏常驻天气提醒开关 */
    public static boolean notifyOn(Context c) {
        return sp(c).getBoolean(K_NOTIFY, false);
    }

    public static void setNotify(Context c, boolean on) {
        sp(c).edit().putBoolean(K_NOTIFY, on).apply();
    }

    /** 天气页雨丝/雪花下落速度，百分比：100 = 标准，范围 30~160 */
    public static int rainSpeed(Context c) {
        int v = sp(c).getInt(K_RAIN_SPEED, 100);
        return v < 30 ? 30 : (v > 160 ? 160 : v);
    }

    public static void setRainSpeed(Context c, int pct) {
        int v = pct < 30 ? 30 : (pct > 160 ? 160 : pct);
        sp(c).edit().putInt(K_RAIN_SPEED, v).apply();
    }

    /** 桌面小组件背景不透明度，百分比：100 = 完全不透明，范围 30~100 */
    public static int widgetAlpha(Context c) {
        int v = sp(c).getInt(K_WIDGET_ALPHA, 100);
        return v < 30 ? 30 : (v > 100 ? 100 : v);
    }

    public static void setWidgetAlpha(Context c, int pct) {
        int v = pct < 30 ? 30 : (pct > 100 ? 100 : pct);
        sp(c).edit().putInt(K_WIDGET_ALPHA, v).apply();
    }
}
