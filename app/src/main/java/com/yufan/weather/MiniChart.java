package com.yufan.weather;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.MotionEvent;
import android.view.View;
import android.widget.ScrollView;

import java.util.ArrayList;
import java.util.List;

/**
 * 24 小时预报图 —— 版式与绘制方式 1:1 复刻参考 App 的 com.dudubird.weather.view.Today24HourView
 * （已反编译核对源码常量，数值都是它写死的 dp）：
 *
 *   列宽 35dp、左侧留 40dp 给刻度、视图高 180dp、24 列横向滑动
 *   最高温 → 33.75dp，最低温 → 90dp（温度带高度按 (150-15)/4 与 2/3 的比例算出）
 *   曲线：单调三次样条，每段再切 8 份连线；描边 #6A7EFD
 *   面积：按“图标+降水率相同”的连续段做竖向渐变，白 → #D3DAFF；选中段白 → #A5B2FF
 *   组间白色细线，从面积底部画到曲线点
 *   图标 25dp（88~113dp），降水率 10sp #6A7EFD
 *   空气药丸 130~141dp、圆角 5dp、AQI 色 35% 透明度；选中实心 + 白字
 *   风力条 145~162dp、#EEEEEE、圆角 5dp、12sp
 *   时间轴 每 2 列一个、11sp 黑色
 *   气泡 #6A7EFD、106×22dp、圆角 10dp、13sp 白字，左半屏朝右、右半屏朝左
 */
public class MiniChart extends View {

    // ── 颜色（取自参考 App 的 colors.xml） ──
    private static final int C_LINE = 0xFF6A7EFD;       // color_45A0FD
    private static final int C_BUBBLE = 0xFF6A7EFD;     // shape_rangle_left/right_blue
    private static final int C_FILL_TOP = 0xFFD7DDFF;   // color_d7ddff：未选中整片淡蓝紫
    private static final int C_FILL_TOP_SEL = 0xFF8AB3F2; // 选中那一列压深（比未选中明显深一档）
    private static final int C_FILL_BOT = 0xFFFFFFFF;   // 向下渐隐到白
    private static final int C_FILL_BOT_SEL = 0xFFFFFFFF;
    private static final int C_PROB = 0xFF6A7EFD;
    private static final int C_WIND_BG = 0xFFEEEEEE;
    private static final int C_BLACK = 0xFF000000;

    // ── 版式（dp） ──
    private static final float COL = 35f;        // 列宽
    private static final float GUTTER = 40f;     // 左侧刻度区
    private static final float VIEW_H = 180f;    // 视图高
    private static final float T_TOP = 33.75f;   // 最高温所在 y
    private static final float T_BOT = 90f;      // 最低温所在 y
    private static final float ICON_TOP = 88f;   // 图标区起点
    private static final float ICON_H = 25f;     // 图标高
    private static final float PROB_DY = 20f;    // 降水率相对图标中心的偏移
    private static final float AREA_BOT = 145f;  // 面积填充底边
    private static final float AIR_TOP = 130f;   // 空气药丸顶
    private static final float AIR_H = 11f;      // 空气药丸高
    private static final float AIR_SEL_H = 14f;  // 选中空气块高
    private static final float WIND_TOP = 145f;  // 风力条顶
    private static final float WIND_H = 17f;     // 风力条高
    private static final float AXIS_TOP = 165f;  // 时间轴顶
    private static final float AXIS_H = 12f;
    private static final float BUBBLE_W = 106f;  // 气泡宽
    private static final float BUBBLE_H = 22f;
    private static final float DOT_R = 7f;       // 选中点外圈半径

    private List<WeatherApi.Hour> data = new ArrayList<>();
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

    private float sliceW, gutter;
    private float offset;
    private float downX, downY, lastX;
    private boolean dragging;
    private int cursor = 0;
    private long lastTapAt;

    public MiniChart(Context c) {
        super(c);
        init(c);
        sliceW = dp(COL);
        gutter = dp(GUTTER);
        p.setStrokeCap(Paint.Cap.ROUND);
    }

    // ───────────── 图标资源（从参考 App 的 APK 里原样解出的 26 张立体图标） ─────────────
    private static Resources RES;
    private static final android.util.SparseArray<Bitmap> BMP_CACHE = new android.util.SparseArray<>();

    /** 按参考 App 的 i0.b(code) 图标表建立；缺失的码统一落到「阴」 */
    private static final int[] ICON_RES = new int[46];

    static {
        ICON_RES[0] = R.drawable.ic_wx_0;   // 晴
        ICON_RES[1] = R.drawable.ic_wx_1;   // 多云（露太阳）
        ICON_RES[2] = R.drawable.ic_wx_2;   // 阴
        ICON_RES[3] = R.drawable.ic_wx_3;   // 阵雨
        ICON_RES[4] = R.drawable.ic_wx_4;   // 雷阵雨
        ICON_RES[5] = R.drawable.ic_wx_5;   // 雷阵雨伴冰雹
        ICON_RES[6] = R.drawable.ic_wx_6;   // 雨夹雪
        ICON_RES[7] = R.drawable.ic_wx_7;   // 小雨
        ICON_RES[8] = R.drawable.ic_wx_8;   // 中雨
        ICON_RES[9] = R.drawable.ic_wx_9;   // 大雨
        ICON_RES[10] = R.drawable.ic_wx_10; // 暴雨
        ICON_RES[13] = R.drawable.ic_wx_13; // 阵雪
        ICON_RES[14] = R.drawable.ic_wx_14; // 小雪
        ICON_RES[15] = R.drawable.ic_wx_15; // 中雪
        ICON_RES[16] = R.drawable.ic_wx_16; // 大雪
        ICON_RES[17] = R.drawable.ic_wx_17; // 暴雪
        ICON_RES[18] = R.drawable.ic_wx_18; // 雾
        ICON_RES[19] = R.drawable.ic_wx_19; // 冻雨
        ICON_RES[20] = R.drawable.ic_wx_20; // 沙尘
        ICON_RES[29] = R.drawable.ic_wx_29; // 风
        ICON_RES[30] = R.drawable.ic_wx_30; // 晴（夜）
        ICON_RES[31] = R.drawable.ic_wx_31; // 多云（夜）
        ICON_RES[33] = R.drawable.ic_wx_33; // 阵雨（夜）
        ICON_RES[34] = R.drawable.ic_wx_34; // 雨雪（夜）
        ICON_RES[35] = R.drawable.ic_wx_35; // 雷雨（夜）
        ICON_RES[45] = R.drawable.ic_wx_45;
    }

    public static void init(Context c) {
        if (RES == null && c != null) RES = c.getApplicationContext().getResources();
    }

    /** WMO 天气码 → 参考 App 的图标码（含昼夜区分：30 晴夜 / 31 多云夜 / 33 雨夜 / 34 雪夜 / 35 雷夜） */
    private static int codeMap(int wmo, boolean night) {
        if (wmo == 0) return night ? 30 : 0;
        if (wmo == 1) return night ? 31 : 1;
        if (wmo == 2) return night ? 31 : 2;
        if (wmo == 3) return 2;   // 阴昼夜同一张（没有「阴夜」素材，别拿多云夜冒充）
        if (wmo == 45 || wmo == 48) return 18;
        if (wmo >= 51 && wmo <= 55) return night ? 33 : 7;   // 小雨（夜=云+月+雨）
        if (wmo == 56 || wmo == 57) return night ? 33 : 19;  // 冻雨
        if (wmo == 61) return night ? 33 : 7;
        if (wmo == 63) return night ? 33 : 8;
        if (wmo == 65) return night ? 33 : 9;
        if (wmo == 66 || wmo == 67) return night ? 33 : 19;
        if (wmo == 68) return night ? 34 : 6;                // 雨夹雪
        if (wmo == 71) return night ? 34 : 14;
        if (wmo == 73) return night ? 34 : 15;
        if (wmo == 75) return night ? 34 : 16;
        if (wmo == 77) return night ? 34 : 13;
        if (wmo == 80 || wmo == 81) return night ? 33 : 3;
        if (wmo == 82) return night ? 33 : 10;
        if (wmo == 85 || wmo == 86) return night ? 34 : 13;
        if (wmo == 95) return night ? 35 : 4;
        if (wmo >= 96) return night ? 35 : 5;
        return 2;
    }

    /** 供通知栏 / 桌面小组件取图：WMO 码 → 图标 drawable id */
    public static int iconResFor(int wmo, boolean night) {
        int code = codeMap(wmo, night);
        int res = (code >= 0 && code < ICON_RES.length) ? ICON_RES[code] : 0;
        return res == 0 ? R.drawable.ic_wx_2 : res;
    }

    private static Bitmap bitmapFor(int iconCode) {
        if (RES == null) return null;
        int res = (iconCode >= 0 && iconCode < ICON_RES.length) ? ICON_RES[iconCode] : 0;
        if (res == 0) res = R.drawable.ic_wx_2;
        Bitmap b = BMP_CACHE.get(res);
        if (b == null) {
            b = BitmapFactory.decodeResource(RES, res);
            if (b != null) BMP_CACHE.put(res, b);
        }
        return b;
    }

    public void setData(List<WeatherApi.Hour> hours) {
        data = hours == null ? new ArrayList<WeatherApi.Hour>() : hours;
        offset = 0;
        cursor = data.isEmpty() ? -1 : 0;
        invalidate();
    }

    /** 改列宽：24 小时用 35dp（参考图原样），48 小时压到 22dp，一屏能多看几列 */
    public void setColWidth(float dpVal) {
        sliceW = dp(dpVal);
        invalidate();
    }

    /** 兼容旧调用 */
    public void setSliceWidth(float dpVal) {
        setColWidth(dpVal);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        setMeasuredDimension(resolveSize(0, widthMeasureSpec), (int) dp(VIEW_H));
    }

    private float dp(float v) { return v * getResources().getDisplayMetrics().density; }
    private float sp(float v) { return v * getResources().getDisplayMetrics().scaledDensity; }

    /** 降水率按 20% 取整（参考 App 的 "0" 视为无降水），用于分块，避免每小时都切成一小格 */
    private int probKey(int i) {
        double p = data.get(i).prob;
        if (p < 10) return 0;
        int q = (int) (Math.round(p / 20.0) * 20);
        return Math.min(Math.max(q, 0), 100);
    }

    /** 组：图标码 + 降水率都相同视为同一块 */
    private boolean sameBlock(int a, int b) {
        WeatherApi.Hour x = data.get(a), y = data.get(b);
        return codeMap(x.code, isNight(x.time)) == codeMap(y.code, isNight(y.time))
                && probKey(a) == probKey(b);
    }

    @Override
    protected void onDraw(Canvas cv) {
        super.onDraw(cv);
        cv.drawColor(0xFFFFFFFF);

        int n = data.size();
        if (n == 0) {
            p.setStyle(Paint.Style.FILL);
            p.setShader(null);
            p.setColor(0xFF9AA0A6);
            p.setTextSize(sp(12));
            p.setTextAlign(Paint.Align.CENTER);
            cv.drawText("暂无逐小时数据", getWidth() / 2f, getHeight() / 2f, p);
            return;
        }

        float w = getWidth();
        float chartW = w - gutter;
        float maxOffset = Math.max(0, sliceW * n - chartW);
        if (offset < 0) offset = 0;
        if (offset > maxOffset) offset = maxOffset;

        double maxT = -999, minT = 999;
        for (WeatherApi.Hour h : data) { maxT = Math.max(maxT, h.temp); minT = Math.min(minT, h.temp); }
        double span = Math.max(1, maxT - minT);

        float tTop = dp(T_TOP), tBot = dp(T_BOT), areaBot = dp(AREA_BOT);

        float[] xs = new float[n], ys = new float[n];
        for (int i = 0; i < n; i++) {
            xs[i] = gutter + i * sliceW + sliceW / 2f - offset;
            ys[i] = (float) (tBot - (data.get(i).temp - minT) / span * (tBot - tTop));
        }

        // ① 面积填充：整块一条竖向渐变（贴曲线处蓝紫、向下渐隐到白），与参考 App 的 d7ddff→ffffff 一致
        Path area = areaPath(xs, ys, areaBot);
        p.setStyle(Paint.Style.FILL);
        int sc;
        float yTop = ys[0];
        for (int i = 1; i < n; i++) yTop = Math.max(yTop, ys[i]);
        sc = cv.save();
        cv.clipRect(gutter - dp(1), 0, w, areaBot + dp(1));
        p.setShader(new LinearGradient(0, yTop, 0, areaBot, C_FILL_TOP, 0x00FFFFFF, Shader.TileMode.MIRROR));
        cv.drawPath(area, p);
        cv.restoreToCount(sc);

        // ② 只把「当前选中的那一列」压深（不按块扩散，否则会出现前后半天一个色）
        if (cursor >= 0 && cursor < n) {
            float gyTop = ys[cursor];
            sc = cv.save();
            cv.clipRect(Math.max(xs[cursor] - sliceW / 2f, gutter - dp(1)), 0,
                    xs[cursor] + sliceW / 2f, areaBot + dp(1));
            p.setShader(new LinearGradient(0, gyTop, 0, areaBot, C_FILL_TOP_SEL, 0x00FFFFFF, Shader.TileMode.MIRROR));
            cv.drawPath(area, p);
            cv.restoreToCount(sc);
        }
        p.setShader(null);

        // ③ 块与块之间的白色细分隔线
        p.setColor(0xFFFFFFFF);
        p.setStrokeWidth(1f);
        p.setStyle(Paint.Style.STROKE);
        for (int i = 0; i < n - 1; i++) {
            if (sameBlock(i, i + 1)) continue;
            float bx = xs[i] + sliceW / 2f;
            if (bx < gutter || bx > w) continue;
            cv.drawLine(bx, areaBot, bx, ys[i] + dp(1), p);
        }

        // ④ 曲线
        p.setColor(C_LINE);
        p.setStrokeWidth(dp(0.9f));
        p.setStyle(Paint.Style.STROKE);
        cv.drawPath(curvePath(xs, ys), p);
        p.setStyle(Paint.Style.FILL);

        // ⑤ 图标 / 降水率
        float iconTop = dp(ICON_TOP), iconH = dp(ICON_H);
        for (int i = 0; i < n; i++) {
            float cxx = xs[i];
            if (cxx < gutter - sliceW || cxx > w + sliceW) continue;
            WeatherApi.Hour h = data.get(i);
            Bitmap bm = bitmapFor(codeMap(h.code, isNight(h.time)));
            if (bm != null) {
                float bw = iconH * bm.getWidth() / (float) bm.getHeight();
                if (bw > sliceW * 1.1f) bw = sliceW * 1.1f;
                p.setAlpha(255);
                p.setFilterBitmap(true);
                cv.drawBitmap(bm, null, new RectF(cxx - bw / 2f, iconTop, cxx + bw / 2f, iconTop + iconH), p);
                p.setFilterBitmap(false);
            }
            // 与参考 App 一致：只在"块"的最后一列写降水率，且 0 不写
            if (probKey(i) > 0 && (i == n - 1 || !sameBlock(i, i + 1))) {
                p.setColor(C_PROB);
                p.setTextSize(sp(10));
                p.setTextAlign(Paint.Align.CENTER);
                cv.drawText(probKey(i) + "%", cxx, iconTop + iconH / 2f + dp(PROB_DY) + sp(3.5f), p);
            }
        }

        // ⑥ 空气：每列一枚 AQI 色药丸，选中列实心 + 白色等级
        float airTop = dp(AIR_TOP), airH = dp(AIR_H);
        for (int i = 0; i < n; i++) {
            float cxx = xs[i];
            if (cxx < gutter - sliceW || cxx > w + sliceW) continue;
            int aqi = data.get(i).aqi >= 0 ? data.get(i).aqi : 0;
            int col = WeatherApi.aqiColor(aqi) | 0xFF000000;
            float l = Math.max(gutter, cxx - sliceW / 2f + dp(0.7f));
            float r = Math.min(w, cxx + sliceW / 2f - dp(0.7f));
            if (i == cursor) {
                RectF rect = new RectF(l, airTop - dp(AIR_SEL_H - AIR_H), r, airTop + airH);
                p.setColor(col);
                cv.drawRoundRect(rect, dp(5), dp(5), p);
                p.setColor(0xFFFFFFFF);
                p.setTextSize(sp(10));
                p.setTextAlign(Paint.Align.CENTER);
                cv.drawText(WeatherApi.aqiLevel(aqi), rect.centerX(), rect.centerY() + sp(3.6f), p);
            } else {
                p.setColor(col);
                p.setAlpha(90);
                cv.drawRoundRect(new RectF(l, airTop, r, airTop + airH), dp(5), dp(5), p);
                p.setAlpha(255);
            }
        }

        // ⑦ 风力：按风力等级相同的连续段合并成一条 #EEEEEE 圆角条，居中写风级
        float windTop = dp(WIND_TOP), windH = dp(WIND_H);
        for (int i = 0; i < n; i++) {
            if (i < n - 1 && WeatherApi.windScale(data.get(i).wind).equals(WeatherApi.windScale(data.get(i + 1).wind))) continue;
            int s = i;
            while (s > 0 && WeatherApi.windScale(data.get(s - 1).wind).equals(WeatherApi.windScale(data.get(i).wind))) s--;
            float l = Math.max(gutter, xs[s] - sliceW / 2f);
            float r = Math.min(w, xs[i] + sliceW / 2f);
            if (r <= gutter || l >= w) continue;
            p.setColor(C_WIND_BG);
            cv.drawRoundRect(new RectF(l, windTop, r, windTop + windH), dp(5), dp(5), p);
            p.setColor(C_BLACK);
            p.setTextSize(sp(12));
            p.setTextAlign(Paint.Align.CENTER);
            cv.drawText(WeatherApi.windScale(data.get(i).wind), (l + r) / 2f,
                    windTop + windH / 2f + sp(4.2f), p);
        }

        // ⑧ 左侧刻度 / 行名
        p.setTextAlign(Paint.Align.LEFT);
        p.setColor(C_BLACK);
        p.setTextSize(sp(12));
        cv.drawText(Math.round(maxT) + "°", 0, tTop + sp(4.2f), p);
        cv.drawText(Math.round(minT) + "°", 0, tBot + sp(4.2f), p);
        p.setTextSize(sp(10));
        cv.drawText("空气", 0, airTop + airH / 2f + sp(3.6f), p);
        cv.drawText("风力", 0, windTop + windH / 2f + sp(3.6f), p);

        // ⑨ 时间轴：每 2 列一个
        float axisTop = dp(AXIS_TOP);
        p.setColor(C_BLACK);
        p.setTextSize(sp(11));
        p.setTextAlign(Paint.Align.CENTER);
        for (int i = 0; i < n; i += 2) {
            float cxx = xs[i];
            String label = hourLabel(data.get(i).time);
            float half = p.measureText(label) / 2f;
            // 右侧放不下就整条不画，避免出现 "12:0" 这种被裁掉半截的字
            if (cxx - half < gutter || cxx + half > w - dp(1)) continue;
            cv.drawText(label, cxx, axisTop + dp(AXIS_H) / 2f + sp(4f), p);
        }

        // ⑩ 选中点 + 气泡
        if (cursor >= 0 && cursor < n) {
            WeatherApi.Hour h = data.get(cursor);
            float cxx = xs[cursor], cyy = ys[cursor];

            p.setColor(0xFFFFFFFF);
            cv.drawCircle(cxx, cyy, dp(DOT_R), p);
            p.setColor(C_BUBBLE);
            cv.drawCircle(cxx, cyy, dp(2.6f), p);

            String tip = hourText(h.time) + " " + WeatherApi.wmoText(h.code) + " " + Math.round(h.temp) + "°";
            float bw = dp(BUBBLE_W), bh = dp(BUBBLE_H);
            float by = cyy - dp(30);
            if (by < 0) by = 0;
            float bx;
            boolean rightSide = cursor < n / 2;
            if (rightSide) {
                bx = cxx + dp(4);
                if (bx + bw > w - dp(2)) bx = w - dp(2) - bw;
            } else {
                bx = cxx - dp(4) - bw;
                if (bx < gutter) bx = gutter;
            }
            RectF bub = new RectF(bx, by, bx + bw, by + bh);
            p.setColor(0x22FFFFFF);
            cv.drawRoundRect(new RectF(bub.left - dp(2), bub.top, bub.right + dp(2), bub.bottom + dp(6)),
                    dp(12), dp(12), p);
            p.setShader(null);
            p.setColor(C_BUBBLE);
            p.setAlpha(255);
            cv.drawRoundRect(bub, dp(10), dp(10), p);
            p.setShader(null);
            p.setColor(0xFFFFFFFF);
            p.setTextSize(sp(13));
            p.setTextAlign(Paint.Align.CENTER);
            cv.drawText(tip, bub.centerX(), bub.centerY() + sp(4.6f), p);
        }
    }

    /** 面积路径：曲线 + 底边闭合 */
    private Path areaPath(float[] xs, float[] ys, float bottom) {
        Path path = curvePath(xs, ys);
        path.lineTo(xs[xs.length - 1], bottom);
        path.lineTo(xs[0], bottom);
        path.close();
        return path;
    }

    /** 单调三次样条（参考 App 同款算法），每段切 8 份连线 */
    private Path curvePath(float[] xs, float[] ys) {
        Path path = new Path();
        int n = xs.length;
        if (n == 0) return path;

        float[] bx = new float[n + 1];
        float[] by = new float[n + 1];
        for (int i = 0; i < n; i++) {
            bx[i] = xs[i] - sliceW / 2f;
            by[i] = ys[i];
        }
        bx[n] = xs[n - 1] + sliceW / 2f;
        by[n] = ys[n - 1];

        float[][] cx = spline(bx, n + 1);
        float[][] cy = spline(by, n + 1);

        path.moveTo(eval(cx[0], 0f), eval(cy[0], 0f));
        for (int i = 0; i < cx.length; i++) {
            for (int k = 1; k <= 8; k++) {
                float t = k / 8f;
                path.lineTo(eval(cx[i], t), eval(cy[i], t));
            }
        }
        return path;
    }

    /** 单调三次样条系数：每段 {a0,a1,a2,a3}，f(t)=a0+a1t+a2t²+a3t³ */
    private static float[][] spline(float[] v, int count) {
        int size = count - 1;
        float[] f = new float[count];
        float[] d = new float[count];
        float[] c = new float[count];
        f[0] = 0.5f;
        for (int i = 1; i < size; i++) f[i] = 1f / (4f - f[i - 1]);
        f[size] = 1f / (2f - f[size - 1]);
        d[0] = (v[1] - v[0]) * 3 * f[0];
        for (int i = 1; i < size; i++) d[i] = ((v[i + 1] - v[i - 1]) * 3 - d[i - 1]) * f[i];
        d[size] = ((v[size] - v[size - 1]) * 3 - d[size - 1]) * f[size];
        c[size] = d[size];
        for (int i = size - 1; i >= 0; i--) c[i] = d[i] - f[i] * c[i + 1];

        float[][] out = new float[size][4];
        for (int i = 0; i < size; i++) {
            out[i][0] = v[i];
            out[i][1] = c[i];
            out[i][2] = ((v[i + 1] - v[i]) * 3 - c[i] * 2) - c[i + 1];
            out[i][3] = (v[i] - v[i + 1]) * 2 + c[i] + c[i + 1];
        }
        return out;
    }

    private static float eval(float[] c, float t) {
        return c[0] + c[1] * t + c[2] * t * t + c[3] * t * t * t;
    }

    private static boolean isNight(String iso) {
        if (iso == null) return false;
        int t = iso.indexOf('T');
        int hour = 12;
        try {
            if (t >= 0 && iso.length() >= t + 3) hour = Integer.parseInt(iso.substring(t + 1, t + 3));
        } catch (Throwable ignored) { }
        return hour < 6 || hour >= 18;
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = lastX = e.getX();
                downY = e.getY();
                dragging = false;
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                return true;
            case MotionEvent.ACTION_MOVE: {
                float dx = e.getX() - lastX;
                float adx = Math.abs(e.getX() - downX), ady = Math.abs(e.getY() - downY);
                if (adx > dp(8) && adx > ady) {
                    dragging = true;
                    offset -= dx;
                    lastX = e.getX();
                    invalidate();
                } else if (!dragging && ady > dp(8) && ady > adx) {
                    View sv = findScrollParent();
                    if (sv instanceof ScrollView) {
                        ((ScrollView) sv).scrollBy(0, (int) (downY - e.getY()));
                        downY = e.getY();
                    }
                }
                return true;
            }
            case MotionEvent.ACTION_CANCEL:
                dragging = false;
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
                return true;
            case MotionEvent.ACTION_UP: {
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
                if (!dragging) {
                    long now = System.currentTimeMillis();
                    if (now - lastTapAt < 260) {
                        offset = 0;
                        lastTapAt = 0;
                        invalidate();
                        return true;
                    }
                    lastTapAt = now;
                    float rel = e.getX() - gutter + offset;
                    int idx = (int) Math.floor(rel / sliceW);
                    cursor = (idx >= 0 && idx < data.size()) ? idx : -1;
                    invalidate();
                }
                dragging = false;
                return true;
            }
        }
        return super.onTouchEvent(e);
    }

    private View findScrollParent() {
        android.view.ViewParent vp = getParent();
        while (vp != null) {
            if (vp instanceof ScrollView) return (View) vp;
            vp = vp.getParent();
        }
        return null;
    }

    // ───────────────────── 公共小工具 ─────────────────────

    private static String hourLabel(String iso) {
        if (iso == null) return "";
        int t = iso.indexOf('T');
        if (t >= 0 && iso.length() >= t + 3) return iso.substring(t + 1, t + 3) + ":00";
        return iso;
    }

    /** 气泡里的「7点」写法 */
    private static String hourText(String iso) {
        if (iso == null) return "";
        int t = iso.indexOf('T');
        if (t >= 0 && iso.length() >= t + 3) return Integer.parseInt(iso.substring(t + 1, t + 3)) + "点";
        return iso;
    }

    /**
     * 彩色天气图标：优先用参考 App 的立体位图（26 种全覆盖），
     * r 为半宽；tint 仅兼容旧调用，传非 0 时也走位图。
     */
    public static void drawGlyph(Canvas cv, float cx, float cy, float r, int code, int tint) {
        Bitmap bm = bitmapFor(codeMap(code, false));
        Paint pt = new Paint(Paint.ANTI_ALIAS_FLAG);
        if (bm != null) {
            float wdt = r * 2f;
            float hgt = wdt * bm.getHeight() / (float) bm.getWidth();
            pt.setFilterBitmap(true);
            pt.setAlpha(255);
            cv.drawBitmap(bm, null, new RectF(cx - wdt / 2f, cy - hgt / 2f,
                    cx + wdt / 2f, cy + hgt / 2f), pt);
            return;
        }
        // 兜底：极简云
        pt.setStyle(Paint.Style.FILL);
        pt.setColor(0xFFFDFEFF);
        Path cloud = new Path();
        cloud.addCircle(cx - r * 0.36f, cy - r * 0.04f, r * 0.34f, Path.Direction.CW);
        Path mid = new Path();
        mid.addCircle(cx + r * 0.04f, cy - r * 0.22f, r * 0.32f, Path.Direction.CW);
        cloud.op(mid, Path.Op.UNION);
        Path right = new Path();
        right.addCircle(cx + r * 0.36f, cy + r * 0.02f, r * 0.27f, Path.Direction.CW);
        cloud.op(right, Path.Op.UNION);
        cv.drawPath(cloud, pt);
    }

    /** 兼容旧签名 */
    public static String levelText(int aqi) {
        return WeatherApi.aqiLevel(aqi);
    }
}
