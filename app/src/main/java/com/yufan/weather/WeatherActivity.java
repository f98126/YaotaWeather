package com.yufan.weather;

import android.app.Activity;
import android.os.Build;
import android.os.Bundle;
import android.view.View;

/**
 * 宇帆天气：整个 App 就一个页面 —— 天气页（WeatherPage 自绘），
 * 顶部齿轮进设置（数据源 / 雨滴速度 / 组件背景透明度），
 * 桌面上另有 4×2 / 2×2 / 4×1 三块小组件。
 */
public class WeatherActivity extends Activity {

    private WeatherPage page;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (Build.VERSION.SDK_INT >= 23) {
            getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        }
        page = WeatherPage.build(this);
        setContentView(page);
        // 组件 5 分钟心跳（没有组件放着也无害，顺带在后台保持数据新鲜）
        try { WeatherWidget.scheduleTick(this); } catch (Throwable ignored) { }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (page != null) page.onShown();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (page != null) page.onPermissionResult(requestCode, permissions, grantResults);
    }
}
