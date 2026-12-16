package com.yufan.weather;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.app.NotificationManagerCompat;

import java.lang.ref.WeakReference;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * 手机端「天气」页 —— 按参考 App（华为/荣耀天气）的版式重排：
 *
 *   顶部：定位按钮 + 当前地点（区 + 街道）+ 收藏 + 刷新
 *   ① 实况大卡：大温度 / 天气 / 天气图标 + 体感·风力·湿度·气压 四格 + 一句趋势提示
 *   ② 今天 / 明天 双卡（含空气质量徽章）
 *   ③ 24 小时预报：分层色带图（温度曲线 / 天气图标 / 降水概率 / 空气色带 / 风力色带 / 时间轴）
 *   ④ 15 天预报：昨天 + 今天 + 未来 15 天，温度区间条 + 风 + AQI
 *   ⑤ 未来趋势：升温次数 / 降水天数 / 区间最高最低
 *   ⑥ 太阳月亮：日出·月出·日落·月落 + 日月轨迹弧
 *   ⑦ 生活指数：农历（十一月初七）+ 建除宜忌 + 3×4 彩色图标九宫格
 *   ⑧ 空气质量：AQI + 四项污染物 + 24 小时色条
 *
 * 数据：WeatherApi（官方实况 + Open-Meteo + CAMS）；定位：LocationHelper；农历：Lunar。
 */
public class WeatherPage extends ScrollView {

    private static final int PAGE_BG = 0xFFF2F5F8;
    private static final int CARD_BG = 0xFFFFFFFF;
    private static final int TEXT_MAIN = 0xFF1F2C36;
    private static final int TEXT_SUB = 0xFF7C8B98;
    private static final int ACCENT = 0xFF3A6EA5;
    private static final int TINT_GREEN = 0xFF2E9E5B;
    private static final int TINT_RED = 0xFFD64545;

    private final Context ctx;

    private TextView tvCity, tvLocBtn, tvFav, tvStatus, tvUpdate;
    private LinearLayout cardAlert;
    private TextView tvAlert;
    private TextView tvTemp, tvText, tvTip;
    private GlyphView glyphNow;
    private TextView vFeel, vWind, vHum, vPress;
    private LinearLayout cardToday, cardTom, listDaily, listCurve, gridLife, boxTrend, cardAir;
    private MiniChart chart;
    private WxParticles particles;
    private TextView tvDailyTitle, tvModeCurve, tvModeList, tvExpand, tvExpandArrow;
    private View dailyCurveBox, dailyExpandBar;
    private boolean dailyCurveView;      // false = 列表，true = 曲线
    private boolean dailyExpanded;       // 列表是否已展开到 15 天
    private TextView tvMore;
    private TextView tvChartTitle;
    private MoonArc arc;
    private TextView vSunrise, vSunset, vMoonrise, vMoonset;
    private TextView tvLunarDay, tvLunarDate, tvYi, tvJi;
    private TextView tvAqi, tvAqiLevel, tvAqiHint, vPm25, vPm10, vO3, vNo2;
    private AirBar airBar;
    private TextView tvTrendUp, tvTrendRain, tvTrendRange;

    private WeatherApi.Bundle bundle;
    private WeatherApi.Trend trend40;
    private boolean loading;
    private boolean pendingRefresh;
    private boolean pendingNotify;
    private boolean show48;
    private String locName = "";

    /** 通知权限请求码（WeatherActivity.onRequestPermissionsResult 会转发进来） */
    static final int REQ_NOTIFY = 9101;

    private static final List<WeakReference<TextView>> STRIPS = new ArrayList<>();

    public WeatherPage(Context c) {
        super(c);
        ctx = c;
        setFillViewport(true);
        setBackgroundColor(PAGE_BG);
        setVerticalScrollBarEnabled(false);
    }

    // ───────────────────── 构建 ─────────────────────

    public static WeatherPage build(Context c) {
        WeatherPage page = new WeatherPage(c);
        page.init();
        return page;
    }

    private void init() {
        MiniChart.init(ctx);
        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(10), dp(8), dp(10), dp(18));
        addView(root, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        root.addView(buildHeader());
        root.addView(tvAlertCard());
        root.addView(buildHero());
        root.addView(buildTodayTomorrow());
        root.addView(buildChartCard());
        root.addView(buildDailyCard());
        root.addView(buildTrendCard());
        root.addView(buildSunMoonCard());
        root.addView(buildLifeCard());
        root.addView(buildAirCard());

        WeatherApi.Bundle cached = readCache();
        if (cached != null && cached.hasData()) {
            render(cached, true);
        } else {
            tvStatus.setText("正在取数…");
        }
        refresh();
    }

    private View buildHeader() {
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(4), dp(2), dp(4), dp(8));

        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        tvCity = tv("韶关", 19, TEXT_MAIN, true);
        tvCity.setOnClickListener(v -> showCityPicker());
        row.addView(tvCity, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        tvLocBtn = pill("⊙ 定位", 0xFFEAF1FF, ACCENT);
        tvLocBtn.setOnClickListener(v -> startLocate());
        LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(30));
        lp1.rightMargin = dp(6);
        row.addView(tvLocBtn, lp1);

        tvFav = pill("☆ 收藏", 0xFFFFFFFF, TEXT_MAIN);
        tvFav.setOnClickListener(v -> toggleFav());
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(30));
        lp2.rightMargin = dp(6);
        row.addView(tvFav, lp2);

        tvStatus = pill("刷新", 0xFFFFFFFF, TEXT_MAIN);
        tvStatus.setOnClickListener(v -> refresh());
        LinearLayout.LayoutParams lp3 = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(30));
        lp3.rightMargin = dp(6);
        row.addView(tvStatus, lp3);

        TextView tvCfg = pill("⚙", 0xFFFFFFFF, TEXT_MAIN);
        tvCfg.setOnClickListener(v -> showSettings());
        row.addView(tvCfg, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(30)));
        box.addView(row);

        tvUpdate = tv("", 11, TEXT_SUB, false);
        tvUpdate.setPadding(dp(2), dp(4), 0, 0);
        box.addView(tvUpdate);
        return box;
    }

    /** 顶部天气提醒条：有状况才出现（转雨 / 大风 / 极端温度 / 空气差） */
    private View tvAlertCard() {
        cardAlert = new LinearLayout(ctx);
        cardAlert.setOrientation(LinearLayout.HORIZONTAL);
        cardAlert.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable g = new GradientDrawable();
        g.setColor(0xFFEAF2FF);
        g.setCornerRadius(dp(14));
        cardAlert.setBackground(g);
        cardAlert.setPadding(dp(12), dp(10), dp(12), dp(10));

        tvAlert = tv("", 13, 0xFF2C5FA8, false);
        tvAlert.setLineSpacing(dp(2), 1f);
        cardAlert.addView(tvAlert, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(8);
        cardAlert.setLayoutParams(lp);
        cardAlert.setVisibility(View.GONE);
        cardAlert.setOnClickListener(v -> toast(alertText(bundle)));
        return cardAlert;
    }

    /** 提醒语：给页面、通知栏、小组件共用同一套判断 */
    public static String alertText(WeatherApi.Bundle b) {
        if (b == null) return "";
        List<WeatherApi.Hour> hs = b.hours;
        String nowText = hs.isEmpty() ? "" : WeatherApi.wmoText(hs.get(0).code);

        if (!hs.isEmpty()) {
            boolean nowWet = wet(hs.get(0).code);
            if (!nowWet) {
                for (int i = 1; i < Math.min(hs.size(), 4); i++) {
                    if (wet(hs.get(i).code)) {
                        String hh = hs.get(i).time.length() >= 13 ? hs.get(i).time.substring(11, 13) : "";
                        return "预计 " + hh + ":00 前后有" + WeatherApi.wmoText(hs.get(i).code)
                                + "，出门带伞";
                    }
                }
            } else {
                int stop = -1;
                for (int i = 1; i < Math.min(hs.size(), 7); i++) {
                    if (!wet(hs.get(i).code)) { stop = i; break; }
                }
                if (stop > 0) {
                    return "正在下" + nowText + "，约 " + stop + " 小时后转"
                            + WeatherApi.wmoText(hs.get(stop).code) + "，雨具先别收";
                }
                return "正在下" + nowText + "，未来几小时持续，注意路滑";
            }
        }

        if (!hs.isEmpty()) {
            double kmh = hs.get(0).wind;
            if (kmh >= 39) {   // 6 级及以上
                return "风力 " + WeatherApi.windScale(kmh) + "（" + hs.get(0).windDir
                        + "），注意高空坠物";
            }
        }
        if (b.obs.ok && b.obs.temp.length() > 0) {
            try {
                double t = Double.parseDouble(b.obs.temp);
                if (t >= 35) return "高温 " + b.obs.temp + "°，注意补水防晒，避开正午外出";
                if (t <= 3) return "低温 " + b.obs.temp + "°，注意保暖，小心路面结冰";
            } catch (Throwable ignored) { }
        }
        if (b.air.ok && b.air.aqi >= 150) {
            return "空气质量" + WeatherApi.aqiLevel(b.air.aqi) + "（AQI "
                    + Math.round(b.air.aqi) + "），敏感人群减少户外活动";
        }
        return "";
    }

    // ───────────────────── 设置：数据源 / 通知 ─────────────────────

    private void showSettings() {
        final WeatherStore st = WeatherStore.get(ctx);
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(18), dp(8), dp(18), dp(4));

        box.addView(tv("天气数据源", 13, TEXT_SUB, false));
        final RadioGroup rg = new RadioGroup(ctx);
        rg.setOrientation(RadioGroup.VERTICAL);
        String[] names = {"Open-Meteo（免 key，逐时 + 15 天）",
                "中国天气网（免 key，实况 + 5 天）",
                "和风天气（需自己填 key）"};
        for (int i = 0; i < names.length; i++) {
            RadioButton rb = new RadioButton(ctx);
            rb.setId(1000 + i);
            rb.setText(names[i]);
            rb.setTextSize(13);
            rb.setPadding(0, dp(2), 0, dp(2));
            rg.addView(rb);
        }
        rg.check(1000 + WeatherSource.get(ctx));
        box.addView(rg);

        final EditText etKey = new EditText(ctx);
        etKey.setHint("和风 key（只有选和风才用）");
        etKey.setTextSize(13);
        etKey.setSingleLine(true);
        etKey.setText(WeatherSource.qKey(ctx));
        box.addView(etKey);

        final CheckBox cbNotify = new CheckBox(ctx);
        cbNotify.setText("通知栏常驻天气（30 分钟更新）");
        cbNotify.setTextSize(13);
        cbNotify.setChecked(WeatherSource.notifyOn(ctx));
        box.addView(cbNotify);

        box.addView(tv("切到中国天气网时：实况/逐日来自天气网，逐小时由 Open-Meteo 补，卡片上会标注来源。",
                11, TEXT_SUB, false));

        // ── 外观：雨滴速度 / 组件背景透明度 ──
        final TextView tvSpeed = tv("雨滴速度 100%", 13, TEXT_SUB, false);
        box.addView(tvSpeed);
        final SeekBar sbSpeed = new SeekBar(ctx);
        sbSpeed.setMax(13);                                  // 30% ~ 160%，步进 10%
        sbSpeed.setProgress(Math.round((WeatherSource.rainSpeed(ctx) - 30) / 10f));
        sbSpeed.setPadding(0, dp(4), 0, 0);
        box.addView(sbSpeed);
        sbSpeed.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                tvSpeed.setText("雨滴速度 " + (30 + p * 10) + "%");
            }
            @Override public void onStartTrackingTouch(SeekBar sb) { }
            @Override public void onStopTrackingTouch(SeekBar sb) { }
        });
        tvSpeed.setText("雨滴速度 " + (30 + sbSpeed.getProgress() * 10) + "%");

        final TextView tvAlpha = tv("组件背景透明度 100%", 13, TEXT_SUB, false);
        box.addView(tvAlpha);
        final SeekBar sbAlpha = new SeekBar(ctx);
        sbAlpha.setMax(7);                                   // 30% ~ 100%，步进 10%
        sbAlpha.setProgress(Math.round((WeatherSource.widgetAlpha(ctx) - 30) / 10f));
        sbAlpha.setPadding(0, dp(4), 0, 0);
        box.addView(sbAlpha);
        sbAlpha.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                tvAlpha.setText("组件背景透明度 " + (30 + p * 10) + "%");
            }
            @Override public void onStartTrackingTouch(SeekBar sb) { }
            @Override public void onStopTrackingTouch(SeekBar sb) { }
        });
        tvAlpha.setText("组件背景透明度 " + (30 + sbAlpha.getProgress() * 10) + "%");

        // 一键把小组件钉到桌面（Android 8+ 的 requestPinAppWidget，桌面会弹一次确认）
        box.addView(tv("桌面小组件", 13, TEXT_SUB, false));
        LinearLayout pinRow = new LinearLayout(ctx);
        pinRow.setOrientation(LinearLayout.HORIZONTAL);
        pinRow.addView(pinButton("4×2 主卡", WeatherWidget.class),
                new LinearLayout.LayoutParams(0, dp(38), 1f));
        LinearLayout.LayoutParams p2 = new LinearLayout.LayoutParams(0, dp(38), 1f);
        p2.leftMargin = dp(6);
        pinRow.addView(pinButton("2×2 简版", WeatherWidget22.class), p2);
        LinearLayout.LayoutParams p3 = new LinearLayout.LayoutParams(0, dp(38), 1f);
        p3.leftMargin = dp(6);
        pinRow.addView(pinButton("4×1 条状", WeatherWidget41.class), p3);
        box.addView(pinRow);

        new AlertDialog.Builder(ctx)
                .setTitle("天气设置")
                .setView(box)
                .setPositiveButton("保存", (d, w) -> {
                    int sel = rg.getCheckedRadioButtonId() - 1000;
                    WeatherSource.set(ctx, sel < 0 ? WeatherSource.OPEN_METEO : sel);
                    WeatherSource.setQKey(ctx, etKey.getText().toString());
                    // 外观：雨滴速度 / 组件背景透明度（立即生效，组件重画一遍）
                    WeatherSource.setRainSpeed(ctx, 30 + sbSpeed.getProgress() * 10);
                    WeatherSource.setWidgetAlpha(ctx, 30 + sbAlpha.getProgress() * 10);
                    if (particles != null) {
                        particles.setSpeed(WeatherSource.rainSpeed(ctx) / 100f);
                    }
                    WeatherWidget.refreshAll(ctx);
                    boolean wantNotify = cbNotify.isChecked();
                    if (wantNotify && !WeatherSource.notifyOn(ctx)) {
                        if (!canNotify()) {
                            if (Build.VERSION.SDK_INT >= 33 && ctx instanceof Activity) {
                                pendingNotify = true;
                                try {
                                    ((Activity) ctx).requestPermissions(
                                            new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIFY);
                                    toast("允许通知后会自动开启天气提醒");
                                } catch (Throwable t) {
                                    toast("请到系统设置里允许宇帆软件发通知");
                                }
                            } else {
                                toast("请到系统设置里允许宇帆软件发通知");
                            }
                        } else {
                            WeatherNotify.enable(ctx);
                        }
                    } else if (!wantNotify) {
                        WeatherNotify.disable(ctx);
                    }
                    if (tvUpdate != null) {
                        tvUpdate.setText("来源 " + WeatherSource.name(ctx) + " · 正在刷新…");
                    }
                    toast("已保存，正在刷新");
                    refresh();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    /** 设置里的小组件按钮：走系统 requestPinAppWidget，桌面弹一次「添加」确认 */
    private TextView pinButton(String label, final Class<?> provider) {
        TextView b = tv(label, 12, ACCENT, false);
        b.setGravity(Gravity.CENTER);
        GradientDrawable g = new GradientDrawable();
        g.setColor(0xFFEAF1FF);
        g.setCornerRadius(dp(12));
        b.setBackground(g);
        b.setOnClickListener(v -> {
            if (Build.VERSION.SDK_INT < 26) {
                toast("长按桌面空白处 → 小组件 → 宇帆软件，手动添加");
                return;
            }
            try {
                android.appwidget.AppWidgetManager awm =
                        android.appwidget.AppWidgetManager.getInstance(ctx);
                android.content.ComponentName cn = new android.content.ComponentName(ctx, provider);
                if (awm.isRequestPinAppWidgetSupported()) {
                    awm.requestPinAppWidget(cn, null, null);
                    toast("在桌面上点「添加」即可");
                } else {
                    toast("长按桌面空白处 → 小组件 → 宇帆软件，手动添加");
                }
            } catch (Throwable t) {
                toast("长按桌面空白处 → 小组件 → 宇帆软件，手动添加");
            }
        });
        return b;
    }

    private boolean canNotify() {
        if (Build.VERSION.SDK_INT < 23) return true;
        return NotificationManagerCompat.from(ctx).areNotificationsEnabled();
    }

    private View buildHero() {
        LinearLayout card = newCard();

        LinearLayout sun = new LinearLayout(ctx);
        sun.setOrientation(LinearLayout.HORIZONTAL);
        sun.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout left = new LinearLayout(ctx);
        left.setOrientation(LinearLayout.VERTICAL);
        tvTemp = tv("--°", 50, TEXT_MAIN, true);
        tvTemp.setIncludeFontPadding(false);
        left.addView(tvTemp);
        tvText = tv("取数中", 15, TEXT_SUB, false);
        left.addView(tvText);
        sun.addView(left, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        glyphNow = new GlyphView(ctx);
        sun.addView(glyphNow, new LinearLayout.LayoutParams(dp(72), dp(72)));
        card.addView(sun);

        tvTip = tv("", 13, 0xFF3A6EA5, false);
        tvTip.setPadding(0, dp(2), 0, dp(8));
        card.addView(tvTip);

        card.addView(divider());

        LinearLayout quick = new LinearLayout(ctx);
        quick.setOrientation(LinearLayout.HORIZONTAL);
        quick.setPadding(0, dp(8), 0, 0);
        vFeel = addCell(quick, "体感", "--");
        vWind = addCell(quick, "风力", "--");
        vHum = addCell(quick, "湿度", "--");
        vPress = addCell(quick, "气压", "--");
        card.addView(quick);

        // 顶部实况大卡自己当「窗户」：里面下一层稀疏雨丝/雪花（真动画，View 绘制）
        android.widget.FrameLayout frame = new android.widget.FrameLayout(ctx);
        frame.addView(card, new android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        particles = new WxParticles(ctx);
        particles.setRound(dp(14));
        particles.setSpeed(WeatherSource.rainSpeed(ctx) / 100f);
        frame.addView(particles, new android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return frame;
    }

    private View buildTodayTomorrow() {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.bottomMargin = dp(10);
        lp.rightMargin = dp(8);
        cardToday = miniDayCard();
        row.addView(cardToday, lp);
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp2.bottomMargin = dp(10);
        cardTom = miniDayCard();
        row.addView(cardTom, lp2);
        return row;
    }

    private LinearLayout miniDayCard() {
        LinearLayout c = newCard();
        c.setOrientation(LinearLayout.VERTICAL);
        return c;
    }

    private View buildChartCard() {
        LinearLayout card = newCard();

        LinearLayout head = new LinearLayout(ctx);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        tvChartTitle = tv(show48 ? "48小时预报" : "24小时预报", 16, TEXT_MAIN, true);
        head.addView(tvChartTitle);
        TextView tag = pill("曲线", 0xFFFFFFFF, TEXT_SUB);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(24));
        tlp.leftMargin = dp(8);
        head.addView(tag, tlp);
        head.addView(new View(ctx), new LinearLayout.LayoutParams(0, 1, 1f));
        tvMore = tv("更多 ›", 13, TEXT_SUB, false);
        tvMore.setOnClickListener(v -> {
            show48 = !show48;
            tvMore.setText(show48 ? "收起 ›" : "更多 ›");
            chart.setColWidth(show48 ? 22f : 35f);   // 48 小时压窄列宽，一屏能多看几列
            if (bundle != null) {
                List<WeatherApi.Hour> hs = hoursFor(bundle, show48 ? 48 : 24);
                chart.setData(hs);
                int n = hs.size();
                tvChartTitle.setText(n > 24 ? n + "小时预报" : "24小时预报");
                if (show48 && n <= 24) toast("当前数据源只提供 24 小时逐时数据");
            }
        });
        head.addView(tvMore);
        card.addView(head);

        chart = new MiniChart(ctx);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(180));
        clp.topMargin = dp(6);
        card.addView(chart, clp);
        return card;
    }

    /**
     * 15 天预报卡（版式照参考 App）：
     *   顶部「15天预报」+ 右上「曲线 | 列表」切换；
     *   列表默认 7 天，底部「点击展开15日天气」展开到 15 天；
     *   曲线视图为横向滚动的一天一列（图标 + 高温/低温曲线 + 降水概率）。
     */
    private View buildDailyCard() {
        LinearLayout card = newCard();

        LinearLayout head = new LinearLayout(ctx);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        tvDailyTitle = tv("15天预报", 16, TEXT_MAIN, true);
        head.addView(tvDailyTitle);
        head.addView(new View(ctx), new LinearLayout.LayoutParams(0, 1, 1f));

        tvModeCurve = tv("曲线", 12.5f, 0xFF8C8C8B, false);
        tvModeCurve.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(dp(42), dp(28));
        mlp.rightMargin = dp(3);
        tvModeCurve.setOnClickListener(v -> setDailyMode(true));
        head.addView(tvModeCurve, mlp);

        View sep = new View(ctx);
        sep.setBackgroundColor(0xFFE1E6EE);
        head.addView(sep, new LinearLayout.LayoutParams(Math.max(1, dp(0.8f)), dp(12)));

        tvModeList = tv("列表", 12.5f, TEXT_MAIN, false);
        tvModeList.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams mlp2 = new LinearLayout.LayoutParams(dp(42), dp(28));
        mlp2.leftMargin = dp(3);
        tvModeList.setOnClickListener(v -> setDailyMode(false));
        head.addView(tvModeList, mlp2);
        card.addView(head);

        View line = new View(ctx);
        line.setBackgroundColor(0xFFEFF2F6);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, (int) dp(0.7f)));
        llp.topMargin = dp(6);
        card.addView(line, llp);

        listDaily = new LinearLayout(ctx);
        listDaily.setOrientation(LinearLayout.VERTICAL);
        listDaily.setPadding(0, dp(2), 0, 0);
        card.addView(listDaily);

        android.widget.HorizontalScrollView hs = new android.widget.HorizontalScrollView(ctx);
        hs.setHorizontalScrollBarEnabled(false);
        hs.setOverScrollMode(View.OVER_SCROLL_NEVER);
        listCurve = new LinearLayout(ctx);
        listCurve.setOrientation(LinearLayout.HORIZONTAL);
        listCurve.setPadding(dp(2), dp(2), dp(2), 0);
        hs.addView(listCurve, new android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        dailyCurveBox = hs;
        dailyCurveBox.setVisibility(View.GONE);
        card.addView(dailyCurveBox);

        card.addView(buildExpandBar());

        tvModeCurve.setTextColor(0xFF8C8C8B);
        tvModeList.setTextColor(TEXT_MAIN);
        return card;
    }

    /** 底部「点击展开15日天气」胶囊 */
    private View buildExpandBar() {
        LinearLayout wrap = new LinearLayout(ctx);
        wrap.setOrientation(LinearLayout.HORIZONTAL);
        wrap.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        wlp.topMargin = dp(9);
        wlp.bottomMargin = dp(1);

        LinearLayout pill = new LinearLayout(ctx);
        pill.setOrientation(LinearLayout.HORIZONTAL);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        pill.setBackground(bg(0xFFF3F6FA, 14));
        pill.setPadding(dp(12), dp(5), dp(12), dp(5));

        tvExpand = tv("点击展开15日天气", 12, TEXT_SUB, false);
        pill.addView(tvExpand);

        tvExpandArrow = tv("⌄", 12.5f, TEXT_SUB, false);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        alp.leftMargin = dp(4);
        pill.addView(tvExpandArrow, alp);

        pill.setOnClickListener(v -> {
            dailyExpanded = !dailyExpanded;
            fillDailyList();
        });
        wrap.addView(pill);
        wrap.setLayoutParams(wlp);
        dailyExpandBar = wrap;
        return wrap;
    }

    /** 列表 / 曲线 切换 */
    private void setDailyMode(boolean curve) {
        dailyCurveView = curve;
        if (tvModeCurve != null) tvModeCurve.setTextColor(curve ? TEXT_MAIN : 0xFF8C8C8B);
        if (tvModeList != null) tvModeList.setTextColor(curve ? 0xFF8C8C8B : TEXT_MAIN);
        if (listDaily != null) listDaily.setVisibility(curve ? View.GONE : View.VISIBLE);
        if (dailyCurveBox != null) dailyCurveBox.setVisibility(curve ? View.VISIBLE : View.GONE);
        // 参考 App：曲线视图不显示「点击展开」
        if (dailyExpandBar != null) dailyExpandBar.setVisibility(curve ? View.GONE : View.VISIBLE);
        if (bundle != null) fillDailyList();
    }

    /** 未来 40 日（版式照参考 App：两块彩色瓦片 + 右上「查看详情」） */
    private View buildTrendCard() {
        LinearLayout card = newCard();
        LinearLayout head = new LinearLayout(ctx);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(tv("未来40日", 16, TEXT_MAIN, true));
        head.addView(new View(ctx), new LinearLayout.LayoutParams(0, 1, 1f));
        TextView more = tv("查看详情 ›", 12.5f, TEXT_SUB, false);
        more.setOnClickListener(v -> showFortyDetail());
        head.addView(more);
        card.addView(head);

        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(10), 0, dp(4));

        LinearLayout c1 = trendTile(0xFFFDEEF2, "温度趋势", "🌡", 0xFFA2646E);
        tvTrendUp = tv("—", 19, 0xFFBF3F4C, true);
        c1.addView(tvTrendUp);
        LinearLayout.LayoutParams l1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        l1.rightMargin = dp(8);
        row.addView(c1, l1);

        LinearLayout c2 = trendTile(0xFFE7F7F4, "降水趋势", "💧", 0xFF4E8A86);
        tvTrendRain = tv("—", 19, 0xFF238B84, true);
        c2.addView(tvTrendRain);
        row.addView(c2, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        card.addView(row);
        tvTrendRange = tv("", 11, TEXT_SUB, false);
        card.addView(tvTrendRange);
        return card;
    }

    private LinearLayout trendTile(int bgColor, String label, String emoji, int labelColor) {
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(bg(bgColor, 14));
        box.setPadding(dp(12), dp(10), dp(12), dp(11));

        LinearLayout top = new LinearLayout(ctx);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(tv(label, 12, labelColor, false));
        top.addView(new View(ctx), new LinearLayout.LayoutParams(0, 1, 1f));
        TextView ic = tv(emoji, 17, labelColor, false);
        top.addView(ic);
        box.addView(top);

        LinearLayout.LayoutParams vp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        vp.topMargin = dp(6);
        box.setLayoutParams(vp);
        return box;
    }

    /** 「查看详情」：40 日温度曲线 + 降水柱条 */
    private void showFortyDetail() {
        WeatherApi.Trend t = trend40;
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(14), dp(16), dp(6));

        if (t == null || !t.ok()) {
            box.addView(tv("40 日趋势暂不可用（网络或数据源问题），下拉刷新后再看。", 13, TEXT_SUB, false));
            new android.app.AlertDialog.Builder(ctx)
                    .setTitle("未来40日").setView(box).setPositiveButton("知道了", null).show();
            return;
        }

        box.addView(tv("未来 40 天温度与降水", 14, TEXT_MAIN, true));
        TextView sub = tv(t.up + " 次升温 · " + t.rain + " 天降水 · " + t.srcNote, 11.5f, TEXT_SUB, false);
        sub.setPadding(0, dp(3), 0, dp(8));
        box.addView(sub);

        FortyChart chart40 = new FortyChart(ctx);
        chart40.setData(t);
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(178));
        cp.topMargin = dp(2);
        box.addView(chart40, cp);

        TextView note = tv("降水柱按当日降水量（mm）画，最长 12mm；每 10 天一个日期刻度。季节预报为集合平均，只看趋势。",
                10.5f, 0xFF9AA7B4, false);
        note.setPadding(0, dp(6), 0, 0);
        box.addView(note);

        new android.app.AlertDialog.Builder(ctx)
                .setTitle("未来40日").setView(box).setNegativeButton("关闭", null).show();
    }

    private View buildSunMoonCard() {
        LinearLayout card = newCard();
        LinearLayout head = new LinearLayout(ctx);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(tv("太阳月亮", 16, TEXT_MAIN, true));
        head.addView(new View(ctx), new LinearLayout.LayoutParams(0, 1, 1f));
        card.addView(head);

        LinearLayout g = new LinearLayout(ctx);
        g.setOrientation(LinearLayout.VERTICAL);
        g.setPadding(0, dp(8), 0, 0);

        LinearLayout r1 = new LinearLayout(ctx);
        r1.setOrientation(LinearLayout.HORIZONTAL);
        vSunrise = addTimeCell(r1, "🌅 日出", "--:--");
        vMoonrise = addTimeCell(r1, "🌙 月出", "--:--");
        g.addView(r1);

        LinearLayout r2 = new LinearLayout(ctx);
        r2.setOrientation(LinearLayout.HORIZONTAL);
        vSunset = addTimeCell(r2, "🌇 日落", "--:--");
        vMoonset = addTimeCell(r2, "🌙 月落", "--:--");
        g.addView(r2);
        card.addView(g);

        arc = new MoonArc(ctx);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(104));
        alp.topMargin = dp(4);
        card.addView(arc, alp);
        return card;
    }

    private View buildLifeCard() {
        LinearLayout card = newCard();
        LinearLayout head = new LinearLayout(ctx);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(tv("生活指数", 16, TEXT_MAIN, true));
        head.addView(new View(ctx), new LinearLayout.LayoutParams(0, 1, 1f));
        card.addView(head);

        // 农历 + 宜忌
        LinearLayout lunar = new LinearLayout(ctx);
        lunar.setOrientation(LinearLayout.HORIZONTAL);
        lunar.setBackground(bg(0xFFF2F1FD, 14));
        lunar.setPadding(dp(12), dp(10), dp(12), dp(10));
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        llp.topMargin = dp(8);
        llp.bottomMargin = dp(6);

        LinearLayout left = new LinearLayout(ctx);
        left.setOrientation(LinearLayout.VERTICAL);
        tvLunarDay = tv("农历", 21, 0xFF2B2F3A, true);
        left.addView(tvLunarDay);
        tvLunarDate = tv("", 11, 0xFF7A8092, false);
        left.addView(tvLunarDate);
        lunar.addView(left, new LinearLayout.LayoutParams(dp(96), ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout right = new LinearLayout(ctx);
        right.setOrientation(LinearLayout.VERTICAL);

        LinearLayout yiRow = new LinearLayout(ctx);
        yiRow.setOrientation(LinearLayout.HORIZONTAL);
        yiRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView yiTag = badge("宜", TINT_GREEN);
        yiRow.addView(yiTag);
        tvYi = tv("", 11.5f, 0xFF3B4552, false);
        tvYi.setSingleLine(true);
        tvYi.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams ylp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        ylp.leftMargin = dp(6);
        yiRow.addView(tvYi, ylp);
        right.addView(yiRow);

        LinearLayout jiRow = new LinearLayout(ctx);
        jiRow.setOrientation(LinearLayout.HORIZONTAL);
        jiRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView jiTag = badge("忌", TINT_RED);
        jiRow.addView(jiTag);
        tvJi = tv("", 11.5f, 0xFF3B4552, false);
        tvJi.setSingleLine(true);
        tvJi.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams jlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        jlp.leftMargin = dp(6);
        jlp.topMargin = dp(4);
        jiRow.addView(tvJi, jlp);
        right.addView(jiRow);

        lunar.addView(right, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(lunar, llp);

        gridLife = new LinearLayout(ctx);
        gridLife.setOrientation(LinearLayout.VERTICAL);
        card.addView(gridLife);
        return card;
    }

    private View buildAirCard() {
        LinearLayout card = newCard();
        LinearLayout head = new LinearLayout(ctx);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(tv("空气质量", 16, TEXT_MAIN, true));
        head.addView(new View(ctx), new LinearLayout.LayoutParams(0, 1, 1f));
        tvAqiHint = tv("US AQI", 12, TEXT_SUB, false);
        head.addView(tvAqiHint);
        card.addView(head);

        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(6), 0, dp(6));
        LinearLayout aqiBox = new LinearLayout(ctx);
        aqiBox.setOrientation(LinearLayout.VERTICAL);
        tvAqi = tv("--", 34, TEXT_MAIN, true);
        tvAqi.setIncludeFontPadding(false);
        aqiBox.addView(tvAqi);
        tvAqiLevel = tv("取数中", 13, TEXT_SUB, false);
        aqiBox.addView(tvAqiLevel);
        row.addView(aqiBox, new LinearLayout.LayoutParams(dp(96), ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout grid = new LinearLayout(ctx);
        grid.setOrientation(LinearLayout.HORIZONTAL);
        vPm25 = addCell(grid, "PM2.5", "--");
        vPm10 = addCell(grid, "PM10", "--");
        vO3 = addCell(grid, "O₃", "--");
        vNo2 = addCell(grid, "NO₂", "--");
        row.addView(grid, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(row);

        airBar = new AirBar(ctx);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(34));
        blp.topMargin = dp(4);
        card.addView(airBar, blp);
        return card;
    }

    // ───────────────────── 取数 / 定位 ─────────────────────

    public void onShown() {
        if (loading) return;
        long last = WeatherStore.get(ctx).lastSync();
        boolean stale = System.currentTimeMillis() - last > 10 * 60 * 1000L;
        if (bundle == null) {
            WeatherApi.Bundle cached = readCache();
            if (cached != null && cached.hasData()) render(cached, true);
            refresh();
        } else if (stale) {
            refresh();
        }
    }

    public void refresh() {
        if (loading) {
            pendingRefresh = true;   // 正在取数时又被点了（比如刚改完数据源），等这轮结束再补一次
            return;
        }
        loading = true;
        tvStatus.setText("取数中…");
        final Context app = ctx.getApplicationContext();
        new Thread(() -> {
            final WeatherStore s0 = WeatherStore.get(app);
            final WeatherApi.Trend[] h40 = new WeatherApi.Trend[1];
            Thread t40 = new Thread(() -> {
                try { h40[0] = WeatherApi.trend40(s0.lat(), s0.lon()); } catch (Throwable ignored) { }
            }, "wx-40");
            t40.start();

            WeatherApi.Bundle b = null;
            try { b = WeatherApi.load(app); } catch (Throwable ignored) { }
            try { t40.join(9000); } catch (InterruptedException ignored) { }
            final WeatherApi.Bundle fb = b;
            final WeatherApi.Trend f40 = h40[0];
            post(() -> {
                loading = false;
                tvStatus.setText("刷新");
                if (fb == null || !fb.hasData()) {
                    tvStatus.setText("取数失败 · 重试");
                    if (pendingRefresh) { pendingRefresh = false; refresh(); }
                    return;
                }
                bundle = fb;
                trend40 = f40;
                WeatherStore st = WeatherStore.get(app);
                try {
                    st.saveCache(WeatherApi.toJson(fb));
                    st.markSync();
                } catch (Throwable ignored) { }
                render(fb, false);
                notifyStrips(app);
                if (pendingRefresh) { pendingRefresh = false; refresh(); }
            });
        }, "wx-load").start();
    }

    private void startLocate() {
        if (!LocationHelper.hasPermission(ctx)) {
            if (ctx instanceof Activity) {
                ((Activity) ctx).requestPermissions(new String[]{
                        Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION}, LocationHelper.REQ_CODE);
            } else {
                toast("请先给宇帆软件开定位权限");
            }
            return;
        }
        doLocate();
    }

    private void doLocate() {
        tvStatus.setText("定位中…");
        LocationHelper.locate(ctx, loc -> {
            tvStatus.setText("刷新");
            if (loc == null || !loc.ok()) {
                toast(loc == null || loc.err.length() == 0 ? "定位失败" : loc.err);
                return;
            }
            locName = loc.title();
            if (loc.city0 != null) {
                WeatherStore.get(ctx).setCity(loc.city0);
                WeatherStore.get(ctx).setLocName(locName);
            }
            tvCity.setText(locName.length() > 0 ? locName : WeatherStore.get(ctx).label());
            arc.setLocation(loc.lat, loc.lon);
            toast(locName.length() > 0 ? "已定位到 " + locName + "（" + loc.source + "）"
                    : "已定位（" + loc.source + "）");
            refresh();
        });
    }

    /** WeatherActivity.onRequestPermissionsResult 转发过来 */
    public void onPermissionResult(int requestCode, String[] permissions, int[] grantResults) {
        if (requestCode == REQ_NOTIFY) {
            boolean ok = grantResults != null && grantResults.length > 0
                    && grantResults[0] == PackageManager.PERMISSION_GRANTED;
            if (ok) {
                pendingNotify = false;
                WeatherNotify.enable(ctx);
                toast("天气提醒已开启");
            } else {
                toast("没给通知权限，提醒开不了");
            }
            return;
        }
        if (requestCode != LocationHelper.REQ_CODE) return;
        boolean ok = grantResults != null && grantResults.length > 0
                && grantResults[0] == PackageManager.PERMISSION_GRANTED;
        if (ok) doLocate();
        else toast("未授权定位，可手动点城市名选城市");
    }

    // ───────────────────── 渲染 ─────────────────────

    private void render(WeatherApi.Bundle b, boolean cache) {
        WeatherStore st = WeatherStore.get(ctx);
        if (locName.length() == 0) locName = st.locName();
        String title = locName.length() > 0 ? locName : st.label();
        tvCity.setText(title + " ▾");
        tvFav.setText(st.isFav(st.city() + "|" + st.area()) ? "★ 已收藏" : "☆ 收藏");

        WeatherApi.Obs o = b.obs;
        WeatherApi.Day d0 = firstToday(b);
        WeatherApi.Hour h0 = b.hours.isEmpty() ? null : b.hours.get(0);

        // 实况
        String temp = o.ok && o.temp.length() > 0 ? o.temp : (d0 != null ? String.valueOf(Math.round(h0 != null ? h0.temp : d0.tmax)) : "--");
        tvTemp.setText(temp + "°");
        String textNow = o.ok && o.text.length() > 0 ? o.text : (h0 != null ? WeatherApi.wmoText(h0.code) : "—");
        tvText.setText(textNow + (d0 != null ? "  " + Math.round(d0.tmin) + "°~" + Math.round(d0.tmax) + "°" : ""));
        glyphNow.setCode(h0 != null ? h0.code : (d0 != null ? d0.code : 0));
        if (particles != null) particles.setWeather(h0 != null ? h0.code : (d0 != null ? d0.code : 0));
        tvTip.setText(summaryLine(b));

        String feel = h0 != null ? Math.round(h0.feel) + "°" : "--";
        vFeel.setText(feel);
        String wind = o.ok && o.wind.length() > 0 ? (o.windScale.length() > 0 ? o.windScale + o.wind : o.wind) : "--";
        if (h0 != null && (o.wind.length() == 0)) wind = WeatherApi.windScale(h0.wind) + h0.windDir;
        vWind.setText(wind);
        vHum.setText(o.ok && o.hum.length() > 0 ? o.hum : (h0 != null ? Math.round(h0.hum) + "%" : "--"));
        vPress.setText(o.ok && o.press.length() > 0 ? o.press + "hPa" : (h0 != null ? Math.round(h0.press) + "hPa" : "--"));

        // 今天 / 明天
        fillDayCard(cardToday, "今天", dayAt(b, 0));
        fillDayCard(cardTom, "明天", dayAt(b, 1));

        // 24 小时
        chart.setColWidth(show48 ? 22f : 35f);
        List<WeatherApi.Hour> hs = hoursFor(b, show48 ? 48 : 24);
        chart.setData(hs);
        if (tvChartTitle != null) {
            tvChartTitle.setText(hs.size() > 24 ? hs.size() + "小时预报" : "24小时预报");
        }

        // 15 天（中国天气网只给 5 天，标题跟着变）
        int shownDays = futureDays(b).size();
        if (tvDailyTitle != null && shownDays > 0) tvDailyTitle.setText(shownDays + "天预报");
        fillDailyList();

        // 未来 40 日
        fillTrend(trend40);

        // 太阳月亮
        fillSunMoon(b);

        // 生活指数
        fillLife(b);

        // 空气
        fillAir(b);

        String when = new SimpleDateFormat("HH:mm", Locale.CHINA).format(new Date(b.at));
        String srcTag = " · 来源 " + (b.src == null || b.src.length() == 0 ? WeatherSource.name(ctx) : b.src)
                + (b.srcNote.length() > 0 ? "（" + b.srcNote + "）" : "");
        tvUpdate.setText((cache ? "缓存 · " : "更新 · ") + when + srcTag
                + (b.err.length() > 0 ? " · " + b.err : ""));

        // 提醒条
        String alert = alertText(b);
        if (alert.length() == 0) {
            cardAlert.setVisibility(View.GONE);
        } else {
            tvAlert.setText(alert);
            cardAlert.setVisibility(View.VISIBLE);
        }
    }

    private String summaryLine(WeatherApi.Bundle b) {
        List<WeatherApi.Hour> hs = b.hours;
        if (hs.isEmpty()) return "";
        WeatherApi.Hour now = hs.get(0);
        String nowText = WeatherApi.wmoText(now.code);
        for (int i = 1; i < Math.min(hs.size() - 1, 12); i++) {
            int next = hs.get(i).code;
            if (next != now.code && wet(next) && !wet(now.code)) {
                String hh = hs.get(i).time.length() >= 13 ? hs.get(i).time.substring(11, 13) : "";
                return nowText + "，" + (i <= 6 ? "今天" : "明天") + hh + "点后转" + WeatherApi.wmoText(next);
            }
        }
        if (!hs.isEmpty() && hs.get(0).prob >= 40) {
            return nowText + "，未来两小时降水概率 " + Math.round(hs.get(0).prob) + "%";
        }
        WeatherApi.Day d1 = dayAt(b, 1);
        if (d1 != null) return nowText + "，" + WeatherApi.wmoText(d1.code) + " " + Math.round(d1.tmin) + "~" + Math.round(d1.tmax) + "°";
        return nowText;
    }

    private static boolean wet(int code) {
        return (code >= 51 && code <= 67) || (code >= 80 && code <= 82) || code >= 95;
    }

    private List<WeatherApi.Hour> hoursFor(WeatherApi.Bundle b, int n) {
        if (b == null || b.hours.isEmpty()) return new ArrayList<>();
        return b.hours.subList(0, Math.min(n, b.hours.size()));
    }

    private WeatherApi.Day firstToday(WeatherApi.Bundle b) {
        for (WeatherApi.Day d : b.days) if (!d.past) return d;
        return b.days.isEmpty() ? null : b.days.get(0);
    }

    /** index=0 今天，1 明天 …（跳过昨天） */
    private WeatherApi.Day dayAt(WeatherApi.Bundle b, int index) {
        int seen = -1;
        for (WeatherApi.Day d : b.days) {
            if (d.past) continue;
            seen++;
            if (seen == index) return d;
        }
        return null;
    }

    private void fillDayCard(LinearLayout card, String title, WeatherApi.Day d) {
        card.removeAllViews();
        LinearLayout head = new LinearLayout(ctx);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(tv(title, 15, TEXT_MAIN, true));
        if (d != null && d.aqi >= 0) {
            TextView bdg = badge(WeatherApi.aqiLevel(d.aqi), WeatherApi.aqiColor(d.aqi));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(18));
            lp.leftMargin = dp(6);
            head.addView(bdg, lp);
        }
        card.addView(head);
        if (d == null) {
            card.addView(tv("--", 13, TEXT_SUB, false));
            return;
        }
        TextView range = tv(Math.round(d.tmin) + "° ~ " + Math.round(d.tmax) + "°", 18, TEXT_MAIN, true);
        range.setPadding(0, dp(4), 0, dp(2));
        card.addView(range);

        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        GlyphView gv = new GlyphView(ctx);
        row.addView(gv, new LinearLayout.LayoutParams(dp(30), dp(30)));
        TextView txt = tv(WeatherApi.wmoText(d.code), 12.5f, TEXT_SUB, false);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.leftMargin = dp(6);
        row.addView(txt, tlp);
        if (d.prob >= 20) row.addView(tv(Math.round(d.prob) + "%", 11, 0xFF3C6FA8, false));
        card.addView(row);
        gv.setCode(d.code);
    }

    /** 未来几天（跳过昨天） */
    private List<WeatherApi.Day> futureDays(WeatherApi.Bundle b) {
        List<WeatherApi.Day> ds = new ArrayList<>();
        if (b == null) return ds;
        for (WeatherApi.Day d : b.days) if (!d.past) ds.add(d);
        if (ds.isEmpty()) ds.addAll(b.days);
        return ds;
    }

    private void fillDailyList() {
        WeatherApi.Bundle b = bundle;
        if (listDaily == null) return;
        listDaily.removeAllViews();
        if (listCurve != null) listCurve.removeAllViews();
        if (b == null || b.days.isEmpty()) {
            listDaily.addView(tv("暂无预报", 13, TEXT_SUB, false));
            return;
        }
        List<WeatherApi.Day> ds = futureDays(b);
        if (dailyCurveView) {
            fillDailyCurve(ds);
            return;
        }

        double lo = 999, hi = -999;
        for (WeatherApi.Day d : ds) {
            lo = Math.min(lo, d.tmin);
            hi = Math.max(hi, d.tmax);
        }
        int total = ds.size();
        int show = dailyExpanded ? total : Math.min(7, total);
        // 表头：白天 / 夜间
        LinearLayout head = new LinearLayout(ctx);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(dp(2), 0, dp(2), dp(1));
        head.addView(new View(ctx), new LinearLayout.LayoutParams(dp(40), 1));
        TextView hdDay = tv("白天", 9.5f, TEXT_SUB, false);
        hdDay.setGravity(Gravity.CENTER);
        head.addView(hdDay, new LinearLayout.LayoutParams(dp(34), ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView hdNight = tv("夜间", 9.5f, TEXT_SUB, false);
        hdNight.setGravity(Gravity.CENTER);
        head.addView(hdNight, new LinearLayout.LayoutParams(dp(34), ViewGroup.LayoutParams.WRAP_CONTENT));
        listDaily.addView(head);

        for (int i = 0; i < show; i++) {
            WeatherApi.Day d = ds.get(i);
            final WeatherApi.Day dd = d;
            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(2), dp(5), dp(2), dp(5));

            // 周几 / 日期
            LinearLayout left = new LinearLayout(ctx);
            left.setOrientation(LinearLayout.VERTICAL);
            left.addView(tv(dayLabel(d, i), 12.5f, TEXT_MAIN, true));
            left.addView(tv(dateLabel(d.date), 10, TEXT_SUB, false));
            row.addView(left, new LinearLayout.LayoutParams(dp(40), ViewGroup.LayoutParams.WRAP_CONTENT));

            // 白天：图标 + 文字
            LinearLayout dayBlk = new LinearLayout(ctx);
            dayBlk.setOrientation(LinearLayout.VERTICAL);
            dayBlk.setGravity(Gravity.CENTER_HORIZONTAL);
            dayBlk.addView(wxIcon(d.code, false, 21));
            dayBlk.addView(shortText(d.dayText(), TEXT_MAIN));
            row.addView(dayBlk, new LinearLayout.LayoutParams(dp(34), ViewGroup.LayoutParams.WRAP_CONTENT));

            // 夜间：图标 + 文字
            LinearLayout nightBlk = new LinearLayout(ctx);
            nightBlk.setOrientation(LinearLayout.VERTICAL);
            nightBlk.setGravity(Gravity.CENTER_HORIZONTAL);
            nightBlk.addView(wxIcon(d.nightCode(), true, 21));
            nightBlk.addView(shortText(d.nightText(), TEXT_SUB));
            row.addView(nightBlk, new LinearLayout.LayoutParams(dp(34), ViewGroup.LayoutParams.WRAP_CONTENT));

            // 温度区间条
            TempBar bar = new TempBar(ctx);
            bar.setRange(lo, hi, d.tmin, d.tmax);
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(0, dp(16), 1f);
            blp.leftMargin = dp(3);
            blp.rightMargin = dp(3);
            row.addView(bar, blp);

            row.addView(tv(Math.round(d.tmin) + "°", 10.5f, 0xFF4A7FB5, false));
            row.addView(tv(" / " + Math.round(d.tmax) + "°", 10.5f, 0xFFC05A3E, false));

            // 风 + AQI
            LinearLayout right = new LinearLayout(ctx);
            right.setOrientation(LinearLayout.VERTICAL);
            right.setGravity(Gravity.END);
            String windTxt = d.windNote.length() > 0
                    ? d.windDir + d.windNote
                    : (d.windDir.length() > 0 || d.windMax > 0 ? d.windDir + WeatherApi.windScale(d.windMax) : "");
            if (windTxt.length() > 0) right.addView(tv(windTxt, 9.5f, TEXT_SUB, false));
            if (d.aqi >= 0) {
                TextView bd = badge(WeatherApi.aqiLevel(d.aqi), WeatherApi.aqiColor(d.aqi));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, dp(14));
                lp.topMargin = dp(1);
                lp.gravity = Gravity.END;
                right.addView(bd, lp);
            }
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(dp(46), ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.leftMargin = dp(3);
            row.addView(right, rlp);

            row.setOnClickListener(v -> toast(dayTitle(dd) + " 白天" + dd.dayText() + " / 夜间" + dd.nightText()
                    + " " + Math.round(dd.tmin) + "~" + Math.round(dd.tmax) + "° 降水概率 " + Math.round(dd.prob) + "%"));
            listDaily.addView(row);
            if (i < show - 1) listDaily.addView(divider());
        }

        // 底部展开 / 收起
        boolean canExpand = total > 7;
        if (dailyExpandBar != null) dailyExpandBar.setVisibility(canExpand ? View.VISIBLE : View.GONE);
        if (tvExpand != null) tvExpand.setText(dailyExpanded ? "点击收起15日天气" : "点击展开15日天气");
        if (tvExpandArrow != null) tvExpandArrow.setText(dailyExpanded ? "⌃" : "⌄");
    }

    /** 曲线视图：横向滚动，一天一列（周/日期 + 图标 + 天气 + 高低温曲线 + 降水概率） */
    private void fillDailyCurve(List<WeatherApi.Day> ds) {
        if (listCurve == null || ds.isEmpty()) return;
        int n = ds.size();
        double[] tmax = new double[n], tmin = new double[n];
        double lo = 999, hi = -999;
        for (int i = 0; i < n; i++) {
            WeatherApi.Day d = ds.get(i);
            tmax[i] = d.tmax;
            tmin[i] = d.tmin;
            lo = Math.min(lo, d.tmin);
            hi = Math.max(hi, d.tmax);
        }
        String today = new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
        int colW = dp(58);
        for (int i = 0; i < n; i++) {
            WeatherApi.Day d = ds.get(i);
            boolean isToday = today.equals(d.date);

            LinearLayout col = new LinearLayout(ctx);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setGravity(Gravity.CENTER_HORIZONTAL);
            col.setPadding(0, dp(6), 0, dp(2));
            if (isToday) col.setBackground(bg(0x0D3A6EA5, 10));

            col.addView(tv(dayLabel(d, i), 12, isToday ? ACCENT : TEXT_MAIN, true));
            col.addView(tv(dateLabel(d.date), 10, TEXT_SUB, false));

            // 白天 / 夜间两个图标并排
            LinearLayout iconRow = new LinearLayout(ctx);
            iconRow.setOrientation(LinearLayout.HORIZONTAL);
            iconRow.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams irp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            irp.topMargin = dp(3);
            iconRow.addView(wxIcon(d.code, false, 23));
            iconRow.addView(wxIcon(d.nightCode(), true, 23));
            col.addView(iconRow, irp);

            TextView cond = tv(d.dayText(), 10, TEXT_SUB, false);
            cond.setSingleLine(true);
            col.addView(cond);

            CurveSeg seg = new CurveSeg(ctx);
            seg.set(tmax, tmin, lo, hi, i);
            col.addView(seg, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(148)));

            TextView prob = tv(d.prob >= 20 ? Math.round(d.prob) + "%" : "—",
                    10, d.prob >= 20 ? 0xFF3C6FA8 : 0xFFB9C4CF, false);
            prob.setGravity(Gravity.CENTER);
            col.addView(prob);

            final WeatherApi.Day dd = d;
            col.setOnClickListener(v -> toast(dayTitle(dd) + " " + WeatherApi.wmoText(dd.code)
                    + " " + Math.round(dd.tmin) + "~" + Math.round(dd.tmax) + "° 降水概率 " + Math.round(dd.prob) + "%"));
            listCurve.addView(col, new LinearLayout.LayoutParams(colW, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
    }

    private String dayTitle(WeatherApi.Day d) {
        return d.past ? "昨天" : dateLabel(d.date);
    }

    private String dayLabel(WeatherApi.Day d, int i) {
        if (d.past) return "昨天";
        String today = new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
        if (d.date.equals(today)) return "今天";
        Calendar cal = Calendar.getInstance();
        try {
            cal.setTime(new SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(d.date));
        } catch (Throwable ignored) { }
        String[] wk = {"周日", "周一", "周二", "周三", "周四", "周五", "周六"};
        String w = wk[cal.get(Calendar.DAY_OF_WEEK) - 1];
        if (isTomorrow(d.date)) return "明天";
        return w;
    }

    private boolean isTomorrow(String date) {
        Calendar c = Calendar.getInstance();
        c.add(Calendar.DAY_OF_MONTH, 1);
        return date.equals(new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(c.getTime()));
    }

    private String dateLabel(String iso) {
        if (iso == null || iso.length() < 10) return iso;
        return Integer.parseInt(iso.substring(5, 7)) + "/" + Integer.parseInt(iso.substring(8, 10));
    }

    private void fillTrend(WeatherApi.Trend t) {
        if (tvTrendUp == null) return;
        if (t == null || !t.ok()) {
            tvTrendUp.setText("—");
            tvTrendRain.setText("—");
            tvTrendRange.setText("40 日趋势暂不可用（网络或数据源问题）");
            return;
        }
        double lo = 999, hi = -999;
        for (int i = 0; i < t.days; i++) {
            lo = Math.min(lo, t.tmin.get(i));
            hi = Math.max(hi, t.tmax.get(i));
        }
        tvTrendUp.setText(t.up + "次升温");
        tvTrendRain.setText(t.rain + "天降水");
        tvTrendRange.setText("未来 " + t.days + " 天 " + Math.round(lo) + "° ~ " + Math.round(hi) + "° · " + t.srcNote);
    }

    private void fillSunMoon(WeatherApi.Bundle b) {
        WeatherApi.Day d = firstToday(b);
        String rise = d != null ? d.sunrise : "";
        String set = d != null ? d.sunset : "";
        vSunrise.setText(rise.length() > 0 ? rise : "--:--");
        vSunset.setText(set.length() > 0 ? set : "--:--");

        double lat = WeatherApi.parseD(WeatherStore.get(ctx).lat(), 24.8);
        double lon = WeatherApi.parseD(WeatherStore.get(ctx).lon(), 113.6);
        Lunar.Moon m = Lunar.moon(System.currentTimeMillis(), lat, lon);
        vMoonrise.setText(m.rise.length() > 0 ? m.rise : "—");
        vMoonset.setText(m.set.length() > 0 ? m.set : "—");
        arc.setData(rise, set, m.rise, m.set, m.phaseName, m.illum, lat, lon);
    }

    private void fillLife(WeatherApi.Bundle b) {
        Lunar.Info li = Lunar.of(System.currentTimeMillis());
        tvLunarDay.setText(li.monthDay);
        tvLunarDate.setText(li.solar + "  |  " + li.week + (li.jianchu.length() > 0 ? "  |  " + li.jianchu + "日" : ""));
        tvYi.setText(join(li.yi));
        tvJi.setText(join(li.ji));

        String[][] items = WeatherApi.lifeIndex(b.obs, b.hours, b.days);
        gridLife.removeAllViews();
        LinearLayout row = null;
        for (int i = 0; i < items.length; i++) {
            if (i % 3 == 0) {
                row = new LinearLayout(ctx);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setPadding(0, dp(4), 0, dp(4));
                gridLife.addView(row);
            }
            LinearLayout cell = new LinearLayout(ctx);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setGravity(Gravity.CENTER_HORIZONTAL);
            TextView emo = tv(items[i][0], 22, TEXT_MAIN, false);
            emo.setGravity(Gravity.CENTER);
            cell.addView(emo);
            TextView val = tv(items[i][2], 13.5f, TEXT_MAIN, true);
            val.setGravity(Gravity.CENTER);
            cell.addView(val);
            cell.addView(tv(items[i][1] + "指数", 10.5f, TEXT_SUB, false));
            row.addView(cell, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
    }

    private void fillAir(WeatherApi.Bundle b) {
        WeatherApi.Air a = b.air;
        if (a == null || !a.ok) {
            tvAqi.setText("--");
            tvAqiLevel.setText("暂无数据");
            return;
        }
        tvAqi.setText(String.valueOf(Math.round(a.aqi)));
        tvAqi.setTextColor(WeatherApi.aqiColor(a.aqi));
        tvAqiLevel.setText(WeatherApi.aqiLevel(a.aqi) + (a.aqi <= 50 ? " · 空气很好" : ""));
        tvAqiLevel.setTextColor(WeatherApi.aqiColor(a.aqi));
        vPm25.setText(fmt1(a.pm25));
        vPm10.setText(fmt1(a.pm10));
        vO3.setText(fmt1(a.o3));
        vNo2.setText(fmt1(a.no2));
        airBar.setData(a.hourTime, a.hourAqi);
    }

    private static String fmt1(double v) { return String.valueOf(Math.round(v)); }

    private static String join(String[] arr) {
        if (arr == null || arr.length == 0) return "—";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < arr.length; i++) {
            if (i > 0) sb.append(" ");
            sb.append(arr[i]);
        }
        return sb.toString();
    }

    private WeatherApi.Bundle readCache() {
        WeatherStore st = WeatherStore.get(ctx);
        try { return WeatherApi.fromJson(st.cache()); } catch (Throwable t) { return null; }
    }

    // ───────────────────── 城市 / 收藏 ─────────────────────

    private void showCityPicker() {
        final WeatherStore st = WeatherStore.get(ctx);
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(10), dp(16), dp(4));

        Spinner spCity = new Spinner(ctx);
        ArrayAdapter<String> ad1 = new ArrayAdapter<>(ctx, android.R.layout.simple_spinner_item,
                CityTable.cityNames());
        ad1.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spCity.setAdapter(ad1);
        box.addView(spCity);

        Spinner spArea = new Spinner(ctx);
        final List<CityTable.City> areas = new ArrayList<>();
        Runnable fillAreas = () -> {
            String city = (String) spCity.getSelectedItem();
            areas.clear();
            areas.addAll(CityTable.areasOf(city));
            List<String> names = new ArrayList<>();
            for (CityTable.City c : areas) names.add(c.area);
            ArrayAdapter<String> ad2 = new ArrayAdapter<>(ctx, android.R.layout.simple_spinner_item, names);
            ad2.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
            spArea.setAdapter(ad2);
        };
        fillAreas.run();
        spCity.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                fillAreas.run();
            }
            @Override public void onNothingSelected(AdapterView<?> parent) { }
        });
        box.addView(spArea);

        new AlertDialog.Builder(ctx)
                .setTitle("选择城市 / 区县（共 " + CityTable.size() + " 条）")
                .setView(box)
                .setPositiveButton("确定", (d, w) -> {
                    int idx = spArea.getSelectedItemPosition();
                    CityTable.City c = (idx >= 0 && idx < areas.size()) ? areas.get(idx) : null;
                    if (c != null) {
                        st.setCity(c);
                        st.setLocName("");
                        locName = "";
                        tvCity.setText(c.label() + " ▾");
                        bundle = null;
                        refresh();
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void toggleFav() {
        WeatherStore st = WeatherStore.get(ctx);
        String key = st.city() + "|" + st.area();
        st.toggleFav(key);
        tvFav.setText(st.isFav(key) ? "★ 已收藏" : "☆ 收藏");
        toast(st.isFav(key) ? "已收藏 " + st.label() : "已取消收藏");
    }

    // ───────────────────── 主界面细条 ─────────────────────

    public static View buildStrip(Context c, View.OnClickListener click) {
        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.HORIZONTAL);
        box.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable bgd = new GradientDrawable();
        bgd.setColor(0xFFEAF1FB);
        bgd.setCornerRadius(14 * c.getResources().getDisplayMetrics().density);
        box.setBackground(bgd);
        int pad = (int) (10 * c.getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad / 2, pad, pad / 2);

        TextView tvS = new TextView(c);
        tvS.setText("天气 · 点开查看");
        tvS.setTextSize(12.5f);
        tvS.setTextColor(0xFF2E5C8A);
        box.addView(tvS);
        STRIPS.add(new WeakReference<>(tvS));
        box.setOnClickListener(click);
        bindOne(c, tvS);
        return box;
    }

    private static void bindOne(Context c, TextView tv) {
        try {
            WeatherApi.Bundle b = WeatherApi.fromJson(WeatherStore.get(c).cache());
            tv.setText(stripText(c, b));
        } catch (Throwable ignored) { }
    }

    private static String stripText(Context c, WeatherApi.Bundle b) {
        WeatherStore st = WeatherStore.get(c);
        String label = st.locName().length() > 0 ? st.locName() : st.label();
        if (b == null || !b.hasData()) return label + " · 天气点开查看";
        String t = b.obs.ok && b.obs.temp.length() > 0 ? b.obs.temp : "--";
        String txt = b.obs.ok && b.obs.text.length() > 0 ? b.obs.text
                : (b.hours.isEmpty() ? "" : WeatherApi.wmoText(b.hours.get(0).code));
        String aqi = b.air != null && b.air.ok ? " · AQI " + Math.round(b.air.aqi) : "";
        return label + "  " + t + "°  " + txt + aqi;
    }

    public static void notifyStrips(Context c) {
        WeatherApi.Bundle b = null;
        try { b = WeatherApi.fromJson(WeatherStore.get(c).cache()); } catch (Throwable ignored) { }
        String text = stripText(c, b);
        for (int i = STRIPS.size() - 1; i >= 0; i--) {
            TextView tv = STRIPS.get(i).get();
            if (tv == null) { STRIPS.remove(i); continue; }
            tv.setText(text);
        }
        // 数据已进缓存：顺手把桌面小组件和通知栏也刷一遍（不再联网）
        WeatherWidget.pushCache(c);
        if (WeatherSource.notifyOn(c)) WeatherNotify.updateFromCache(c);
    }

    // ───────────────────── 基础控件 ─────────────────────

    private int dp(float v) { return (int) (v * ctx.getResources().getDisplayMetrics().density + 0.5f); }

    private TextView tv(String text, float sp, int color, boolean bold) {
        TextView t = new TextView(ctx);
        t.setText(text);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        t.setIncludeFontPadding(true);
        return t;
    }

    private TextView pill(String text, int bgColor, int textColor) {
        TextView t = tv(text, 12.5f, textColor, false);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(10), 0, dp(10), 0);
        GradientDrawable g = new GradientDrawable();
        g.setColor(bgColor);
        g.setCornerRadius(dp(15));
        g.setStroke((int) dp(1), 0x1A000000);
        t.setBackground(g);
        return t;
    }

    /** 15 天列表里的天气小字：一行、超宽省略（「雷阵雨伴冰雹」这种别撑破列宽） */
    private TextView shortText(String text, int color) {
        TextView t = tv(text, 10, color, false);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setGravity(Gravity.CENTER);
        return t;
    }

    /** 立体天气图标（参考 App 那套 PNG），night=true 取夜版（月亮/云月/雨夜/雪夜） */
    private ImageView wxIcon(int wmo, boolean night, int sizeDp) {
        ImageView iv = new ImageView(ctx);
        iv.setImageResource(MiniChart.iconResFor(wmo, night));
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        iv.setLayoutParams(new LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp)));
        return iv;
    }

    private TextView badge(String text, int color) {
        TextView t = tv(text, 10.5f, Color.WHITE, true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(5), 0, dp(5), 0);
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(9));
        t.setBackground(g);
        return t;
    }

    private TextView addCell(LinearLayout parent, String label, String value) {
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        TextView v = tv(value, 15, TEXT_MAIN, true);
        v.setGravity(Gravity.CENTER);
        box.addView(v);
        TextView l = tv(label, 11, TEXT_SUB, false);
        l.setGravity(Gravity.CENTER);
        box.addView(l);
        parent.addView(box, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return v;
    }

    private TextView addTimeCell(LinearLayout parent, String label, String value) {
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.HORIZONTAL);
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.addView(tv(label, 12, TEXT_SUB, false));
        TextView v = tv(value, 16, TEXT_MAIN, true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = dp(8);
        box.addView(v, lp);
        parent.addView(box, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return v;
    }

    private View divider() {
        View v = new View(ctx);
        v.setBackgroundColor(0xFFEFF2F6);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, (int) dp(0.8f)));
        v.setLayoutParams(lp);
        return v;
    }

    private LinearLayout newCard() {
        LinearLayout c = new LinearLayout(ctx);
        c.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable g = new GradientDrawable();
        g.setColor(CARD_BG);
        g.setCornerRadius(dp(16));
        c.setBackground(g);
        c.setPadding(dp(14), dp(12), dp(14), dp(12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = (int) dp(10);
        c.setLayoutParams(lp);
        return c;
    }

    private GradientDrawable bg(int color, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radiusDp));
        return g;
    }

    private void toast(String s) {
        try { Toast.makeText(ctx, s, Toast.LENGTH_SHORT).show(); } catch (Throwable ignored) { }
    }

    // ───────────────────── 自绘小部件 ─────────────────────

    /** 15 天曲线视图的一列：穿过本列的高温 / 低温线段 + 拐点 + 度数 */
    static class CurveSeg extends View {
        private final Paint pl = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint pf = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint pt = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint pd = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float dn;
        private double[] hiArr, loArr;
        private double min = 0, max = 1;
        private int idx;

        CurveSeg(Context c) {
            super(c);
            dn = c.getResources().getDisplayMetrics().density;
            pl.setStyle(Paint.Style.STROKE);
            pl.setStrokeWidth(1.7f * dn);
            pl.setStrokeCap(Paint.Cap.ROUND);
            pl.setStrokeJoin(Paint.Join.ROUND);
            pf.setStyle(Paint.Style.FILL);
            pf.setColor(0x143A6EA5);
            pt.setTextAlign(Paint.Align.CENTER);
            pt.setFakeBoldText(true);
            pt.setTextSize(11f * c.getResources().getDisplayMetrics().scaledDensity);
            pd.setStyle(Paint.Style.FILL);
        }

        void set(double[] hi, double[] lo, double min, double max, int i) {
            hiArr = hi;
            loArr = lo;
            this.min = min;
            this.max = Math.max(max, min + 0.8);
            idx = i;
            invalidate();
        }

        private float y(double t) {
            float padTop = 18 * dn, padBot = 18 * dn;
            float hh = getHeight() - padTop - padBot;
            if (hh < 4) hh = 4;
            return (float) (padTop + (max - t) / (max - min) * hh);
        }

        @Override
        protected void onDraw(Canvas cv) {
            if (hiArr == null || idx >= hiArr.length) return;
            float w = getWidth(), cx = w / 2f;
            int n = hiArr.length;
            float yH = y(hiArr[idx]), yL = y(loArr[idx]);
            float yHp = idx > 0 ? (y(hiArr[idx - 1]) + yH) / 2f : yH;
            float yHn = idx < n - 1 ? (yH + y(hiArr[idx + 1])) / 2f : yH;
            float yLp = idx > 0 ? (y(loArr[idx - 1]) + yL) / 2f : yL;
            float yLn = idx < n - 1 ? (yL + y(loArr[idx + 1])) / 2f : yL;

            Path band = new Path();
            band.moveTo(0, yHp);
            band.lineTo(cx, yH);
            band.lineTo(w, yHn);
            band.lineTo(w, yLn);
            band.lineTo(cx, yL);
            band.lineTo(0, yLp);
            band.close();
            cv.drawPath(band, pf);

            Path ph = new Path();
            ph.moveTo(0, yHp);
            ph.lineTo(cx, yH);
            ph.lineTo(w, yHn);
            pl.setColor(0xFFD2694A);
            cv.drawPath(ph, pl);

            Path plo = new Path();
            plo.moveTo(0, yLp);
            plo.lineTo(cx, yL);
            plo.lineTo(w, yLn);
            pl.setColor(0xFF4A7FB5);
            cv.drawPath(plo, pl);

            pd.setColor(0xFFFFFFFF);
            cv.drawCircle(cx, yH, 3.0f * dn, pd);
            cv.drawCircle(cx, yL, 3.0f * dn, pd);
            pd.setColor(0xFFD2694A);
            cv.drawCircle(cx, yH, 2.1f * dn, pd);
            pd.setColor(0xFF4A7FB5);
            cv.drawCircle(cx, yL, 2.1f * dn, pd);

            pt.setColor(0xFFC05A3E);
            cv.drawText(String.valueOf(Math.round(hiArr[idx])), cx, yH - 5.5f * dn, pt);
            pt.setColor(0xFF3F72A8);
            cv.drawText(String.valueOf(Math.round(loArr[idx])), cx, yL + 13f * dn, pt);
        }
    }

    /** 40 日趋势图：上=高低温曲线 + 区间带，下=降水柱，每 5 格一个日期刻度 */
    static class FortyChart extends View {
        private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint bar = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint txt = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint grid = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float dn;
        private WeatherApi.Trend t;

        FortyChart(Context c) {
            super(c);
            dn = c.getResources().getDisplayMetrics().density;
            line.setStyle(Paint.Style.STROKE);
            line.setStrokeWidth(1.6f * dn);
            line.setStrokeCap(Paint.Cap.ROUND);
            fill.setStyle(Paint.Style.FILL);
            fill.setColor(0x143A6EA5);
            bar.setStyle(Paint.Style.FILL);
            bar.setColor(0x663F8FD6);
            txt.setTextAlign(Paint.Align.CENTER);
            txt.setTextSize(9.5f * c.getResources().getDisplayMetrics().scaledDensity);
            grid.setColor(0xFFE9EEF4);
        }

        void setData(WeatherApi.Trend t) {
            this.t = t;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas cv) {
            if (t == null || t.days == 0) return;
            int n = t.days;
            float w = getWidth();
            float h = getHeight();
            float padTop = 14 * dn, padBot = 30 * dn;
            float colW = w / n;
            float rainH = (h - padTop - padBot) * 0.24f;
            float tempH = h - padTop - padBot - rainH - 8 * dn;
            float rainBase = padTop + tempH + 8 * dn + rainH;

            double lo = 999, hi = -999;
            for (int i = 0; i < n; i++) {
                lo = Math.min(lo, t.tmin.get(i));
                hi = Math.max(hi, t.tmax.get(i));
            }
            double span = Math.max(1.0, hi - lo);

            Path ph = new Path(), pl = new Path(), band = new Path();
            for (int i = 0; i < n; i++) {
                float x = (i + 0.5f) * colW;
                float yh = (float) (padTop + (hi - t.tmax.get(i)) / span * tempH);
                float yl = (float) (padTop + (hi - t.tmin.get(i)) / span * tempH);
                if (i == 0) {
                    ph.moveTo(x, yh);
                    pl.moveTo(x, yl);
                    band.moveTo(x, yh);
                } else {
                    ph.lineTo(x, yh);
                    pl.lineTo(x, yl);
                    band.lineTo(x, yh);
                }
            }
            for (int i = n - 1; i >= 0; i--) {
                float x = (i + 0.5f) * colW;
                float yl = (float) (padTop + (hi - t.tmin.get(i)) / span * tempH);
                band.lineTo(x, yl);
            }
            band.close();
            cv.drawPath(band, fill);

            line.setColor(0xFFE0846A);
            cv.drawPath(ph, line);
            line.setColor(0xFF6B9BD1);
            cv.drawPath(pl, line);

            // 降水柱
            for (int i = 0; i < n && i < t.precip.size(); i++) {
                double p = t.precip.get(i);
                if (p < 0.5) continue;
                float bh = (float) (Math.min(p, 12.0) / 12.0 * rainH);
                float x = (i + 0.5f) * colW;
                cv.drawRoundRect(new RectF(x - colW * 0.26f, rainBase - bh, x + colW * 0.26f, rainBase),
                        colW * 0.2f, colW * 0.2f, bar);
            }
            cv.drawLine(0, rainBase, w, rainBase, grid);

            // 每 10 格一条日期刻度
            txt.setColor(0xFF9AA7B4);
            for (int i = 0; i < n; i += 10) {
                float x = (i + 0.5f) * colW;
                String d = t.dates.get(i);
                if (d.length() >= 10) d = d.substring(5).replace('-', '/');
                cv.drawText(d, x, h - 8 * dn, txt);
            }
        }
    }

    /** 单个天气图标（矢量，颜色随天气码） */
    static class GlyphView extends View {
        private int code;
        GlyphView(Context c) { super(c); MiniChart.init(c); }
        void setCode(int code) { this.code = code; invalidate(); }
        @Override protected void onDraw(Canvas cv) {
            MiniChart.drawGlyph(cv, getWidth() / 2f, getHeight() / 2f,
                    Math.min(getWidth(), getHeight()) * 0.42f, code, 0xFF8FA6BF);
        }
    }

    /** 15 天列表里的温度区间条 */
    static class TempBar extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private double lo = 0, hi = 1, tmin = 0, tmax = 1;
        TempBar(Context c) { super(c); }
        void setRange(double lo, double hi, double tmin, double tmax) {
            this.lo = lo; this.hi = Math.max(hi, lo + 0.5); this.tmin = tmin; this.tmax = tmax;
            invalidate();
        }
        @Override protected void onDraw(Canvas cv) {
            float w = getWidth(), h = getHeight();
            float cy = h / 2f;
            float r = h * 0.18f;
            p.setColor(0xFFEDF1F5);
            cv.drawRoundRect(new RectF(0, cy - r, w, cy + r), r, r, p);
            float x0 = (float) ((tmin - lo) / (hi - lo) * w);
            float x1 = (float) ((tmax - lo) / (hi - lo) * w);
            x0 = Math.max(0, Math.min(w - 2, x0));
            x1 = Math.max(x0 + 2, Math.min(w, x1));
            LinearGradient sh = new LinearGradient(x0, 0, x1, 0, 0xFF67A9E0, 0xFFE08A4A, Shader.TileMode.CLAMP);
            p.setShader(sh);
            cv.drawRoundRect(new RectF(x0, cy - r, x1, cy + r), r, r, p);
            p.setShader(null);
        }
    }

    /** 24 小时空气质量色条 */
    static class AirBar extends View {
        private List<String> times = new ArrayList<>();
        private List<Double> values = new ArrayList<>();
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        AirBar(Context c) { super(c); }
        void setData(List<String> t, List<Double> v) {
            times = t == null ? new ArrayList<String>() : t;
            values = v == null ? new ArrayList<Double>() : v;
            invalidate();
        }
        @Override protected void onDraw(Canvas cv) {
            if (values.isEmpty()) return;
            int n = Math.min(values.size(), 24);
            float w = getWidth() / (float) n;
            float h = getHeight();
            for (int i = 0; i < n; i++) {
                p.setColor(WeatherApi.aqiColor(values.get(i)));
                cv.drawRect(i * w, h * 0.12f, (i + 1) * w, h * 0.52f, p);
            }
            p.setColor(0xFF8A98A5);
            p.setTextSize(h * 0.26f);
            p.setTextAlign(Paint.Align.LEFT);
            for (int i = 0; i < n; i += 6) {
                String t = times.get(i);
                String hh = t.length() >= 13 ? t.substring(11, 13) + ":00" : "";
                cv.drawText(hh, i * w, h * 0.94f, p);
            }
        }
    }

    /** 日月轨迹弧（日出/月出/月落/日落 位置示意） */
    static class MoonArc extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private String rise = "", set = "", mrise = "", mset = "", phase = "";
        private double illum;
        private double lat = 24.8, lon = 113.6;

        MoonArc(Context c) { super(c); }

        void setLocation(double lat, double lon) { this.lat = lat; this.lon = lon; }

        void setData(String rise, String set, String mrise, String mset, String phase, double illum,
                     double lat, double lon) {
            this.rise = rise; this.set = set; this.mrise = mrise; this.mset = mset;
            this.phase = phase; this.illum = illum; this.lat = lat; this.lon = lon;
            invalidate();
        }

        @Override protected void onDraw(Canvas cv) {
            float w = getWidth(), h = getHeight();
            float base = h - dp(20);   // 预留底部时间文字高度，避免被卡片裁掉
            float left = dp(8), right = w - dp(8);

            // 太阳弧（虚线，弧顶在上）
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(dp(1.4f));
            p.setPathEffect(new DashPathEffect(new float[]{dp(4), dp(4)}, 0));
            p.setColor(0x88E0B860);
            RectF sunArc = new RectF(left, dp(2), right, base * 2 - dp(2));
            cv.drawArc(sunArc, 180, 180, false, p);

            // 月亮弧（更矮，虚线）
            p.setColor(0x889B92C8);
            RectF moonArc = new RectF(left + dp(18), dp(18), right - dp(18), (base - dp(10)) * 2);
            cv.drawArc(moonArc, 180, 180, false, p);
            p.setPathEffect(null);

            // 基线
            p.setColor(0xFFDDE3EA);
            cv.drawLine(left, base, right, base, p);

            // 太阳位置（按当前时间在日出日落之间）
            float sunX = positionOnArc(rise, set, left, right);
            p.setStyle(Paint.Style.FILL);
            p.setColor(0xFFF0A93C);
            float sunY = arcY(sunX, left, right, base, dp(2));
            cv.drawCircle(sunX, sunY, dp(4.5f), p);

            // 月亮位置
            float moonX = positionOnArc(mrise, mset, left + dp(18), right - dp(18));
            p.setColor(0xFF8E86C9);
            float moonY = arcY(moonX, left + dp(18), right - dp(18), base - dp(10), dp(18));
            cv.drawCircle(moonX, moonY, dp(4.0f), p);

            // 文字：日出 / 月出 / 月落 / 日落
            p.setTextSize(dp(10));
            p.setColor(0xFF8A98A5);
            p.setTextAlign(Paint.Align.CENTER);
            cv.drawText("日出 " + (rise.length() > 0 ? rise : "--"), left + (right - left) * 0.18f, base + dp(13), p);
            cv.drawText("月出 " + (mrise.length() > 0 ? mrise : "--"), left + (right - left) * 0.38f, base + dp(13), p);
            cv.drawText("月落 " + (mset.length() > 0 ? mset : "--"), left + (right - left) * 0.68f, base + dp(13), p);
            cv.drawText("日落 " + (set.length() > 0 ? set : "--"), left + (right - left) * 0.88f, base + dp(13), p);

            if (phase.length() > 0) {
                p.setTextAlign(Paint.Align.RIGHT);
                p.setColor(0xFF8E86C9);
                cv.drawText(phase + " · " + Math.round(illum * 100) + "%", right, dp(12), p);
            }
        }

        private float positionOnArc(String from, String to, float left, float right) {
            int f = minutes(from), t = minutes(to);
            if (f < 0 || t < 0) return left + (right - left) / 2f;
            Calendar c = Calendar.getInstance();
            int now = c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE);
            if (t <= f) t += 1440;
            if (now < f) now += 1440;
            float k = (now - f) / (float) (t - f);
            k = Math.max(0.02f, Math.min(0.98f, k));
            return left + (right - left) * k;
        }

        private float arcY(float x, float left, float right, float base, float top) {
            float mid = (left + right) / 2f;
            float halfW = (right - left) / 2f;
            float k = (x - mid) / halfW;
            float spanY = (base - top) / 2f;
            return base - spanY * (1 - k * k);
        }

        private int minutes(String hhmm) {
            if (hhmm == null || hhmm.length() < 4) return -1;
            try {
                return Integer.parseInt(hhmm.substring(0, 2)) * 60 + Integer.parseInt(hhmm.substring(3, 5));
            } catch (Throwable t) {
                return -1;
            }
        }

        private float dp(float v) { return v * getResources().getDisplayMetrics().density; }
    }
}
