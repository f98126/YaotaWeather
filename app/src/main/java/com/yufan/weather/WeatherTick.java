package com.yufan.weather;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * 天气通知的定时刷新入口（AlarmManager 每 30 分钟一次）+ 开机重排闹钟。
 */
public class WeatherTick extends BroadcastReceiver {

    public static final String ACTION = "com.yufan.weather.WEATHER_TICK";

    @Override
    public void onReceive(Context context, Intent intent) {
        final Context app = context.getApplicationContext();
        String a = intent == null ? "" : intent.getAction();

        if (Intent.ACTION_BOOT_COMPLETED.equals(a)) {
            WeatherNotify.ensure(app);
            return;
        }
        if (!WeatherSource.notifyOn(app)) return;
        WeatherNotify.refreshAsync(app);
    }
}
