package com.yufan.weather;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * 桌面组件的 5 分钟心跳。
 *
 * 系统给 AppWidgetProvider 的 updatePeriodMillis 最低只能 30 分钟，
 * 想要 5 分钟就用 AlarmManager 自己打点，收到后重画 + 后台重新取数。
 */
public class WidgetTick extends BroadcastReceiver {

    static final String ACTION = "com.yufan.weather.WIDGET_TICK";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null) return;
        WeatherWidget.tick(context.getApplicationContext());
    }
}
