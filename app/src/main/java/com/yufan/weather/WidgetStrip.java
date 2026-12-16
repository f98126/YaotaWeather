package com.yufan.weather;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.Shader;

import java.util.HashMap;
import java.util.List;

/**
 * 小组件里的「最近 5 小时」条：每小时 = 立体天气图标 + 温度 + 天气小字，下面叠温度曲线与时间轴。
 * 全部画成一张 Bitmap（RemoteViews 放不了自定义 View），按卡片尺寸等比缩放。
 */
public class WidgetStrip {

    public static final int COLS = 5;

    private static final HashMap<Integer, Bitmap> ICON = new HashMap<>();

    static Bitmap draw(Context c, WeatherApi.Bundle b, int w, int h,
                       int lineColor, int fillColor, int textColor, int faintColor,
                       boolean showTime, boolean showCond) {
        List<WeatherApi.Hour> hs = b.hours;
        if (hs == null || hs.isEmpty()) return null;
        int n = Math.min(hs.size(), COLS);
        float colW = (float) w / n;

        Bitmap bm = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(bm);

        float timeZone = showTime ? 0.14f : 0.06f;
        float iconZone = showCond ? 0.27f : 0.40f;
        float tempZone = showCond ? 0.16f : 0.22f;
        float condZone = showCond ? 0.12f : 0f;
        float curveTop = (iconZone + tempZone + condZone) * h;
        float curveBot = h * (1f - timeZone);

        // ── 图标 ──
        float isz = Math.min(iconZone * h, colW * (showCond ? 0.46f : 0.66f));
        for (int i = 0; i < n; i++) {
            WeatherApi.Hour hh = hs.get(i);
            Bitmap ic = iconFor(c, MiniChart.iconResFor(hh.code, WeatherNotify.isNight(hh.time)));
            if (ic == null) continue;
            float cx = i * colW + colW / 2f;
            Rect dst = new Rect((int) (cx - isz / 2f), (int) (iconZone * h - isz),
                                (int) (cx + isz / 2f), (int) (iconZone * h));
            cv.drawBitmap(ic, null, dst, null);
        }

        // ── 温度＋天气小字 ──
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setTextAlign(Paint.Align.CENTER);
        for (int i = 0; i < n; i++) {
            WeatherApi.Hour hh = hs.get(i);
            float cx = i * colW + colW / 2f;

            p.setColor(lineColor);
            p.setFakeBoldText(true);
            p.setTextSize(Math.min(tempZone * h * 0.86f, colW * 0.42f));
            cv.drawText(Math.round(hh.temp) + "°", cx, (iconZone + tempZone * 0.82f) * h, p);

            p.setColor(textColor);
            p.setFakeBoldText(false);
            String s = WeatherApi.wmoText(hh.code);
            if (!showCond) continue;
            float cs = Math.min(condZone * h * 0.86f, colW * 0.30f);
            p.setTextSize(cs);
            while (cs > 6f && p.measureText(s) > colW * 0.86f) {
                cs -= 1f;
                p.setTextSize(cs);
            }
            cv.drawText(s, cx, (iconZone + tempZone + condZone * 0.88f) * h, p);
        }

        // ── 温度曲线 ──
        float lo = Float.MAX_VALUE, hi = -Float.MAX_VALUE;
        float[] v = new float[n];
        for (int i = 0; i < n; i++) {
            v[i] = (float) hs.get(i).temp;
            if (v[i] < lo) lo = v[i];
            if (v[i] > hi) hi = v[i];
        }
        if (hi - lo < 1f) hi = lo + 1f;
        float band = curveBot - curveTop;
        float pad = band * 0.26f;
        float span = (band - pad * 2f) / (hi - lo);
        float[] px = new float[n], py = new float[n];
        for (int i = 0; i < n; i++) {
            px[i] = i * colW + colW / 2f;
            py[i] = curveTop + pad + (hi - v[i]) * span;
        }
        Path path = new Path();
        path.moveTo(px[0], py[0]);
        for (int i = 0; i < n - 1; i++) {
            float x0 = px[Math.max(0, i - 1)], y0 = py[Math.max(0, i - 1)];
            float x1 = px[i], y1 = py[i];
            float x2 = px[i + 1], y2 = py[i + 1];
            float x3 = px[Math.min(n - 1, i + 2)], y3 = py[Math.min(n - 1, i + 2)];
            path.cubicTo(x1 + (x2 - x0) / 6f, y1 + (y2 - y0) / 6f,
                         x2 - (x3 - x1) / 6f, y2 - (y3 - y1) / 6f, x2, y2);
        }
        // 面积填充：两头拉到画布左右边、底部到曲线带底（渐隐到透明），避免出现方块状硬边
        Path area = new Path();
        area.moveTo(0, py[0]);
        area.lineTo(px[0], py[0]);
        for (int i = 0; i < n - 1; i++) {
            float x0 = px[Math.max(0, i - 1)], y0 = py[Math.max(0, i - 1)];
            float x1 = px[i], y1 = py[i];
            float x2 = px[i + 1], y2 = py[i + 1];
            float x3 = px[Math.min(n - 1, i + 2)], y3 = py[Math.min(n - 1, i + 2)];
            area.cubicTo(x1 + (x2 - x0) / 6f, y1 + (y2 - y0) / 6f,
                         x2 - (x3 - x1) / 6f, y2 - (y3 - y1) / 6f, x2, y2);
        }
        area.lineTo(w, py[n - 1]);
        area.lineTo(w, curveBot);
        area.lineTo(0, curveBot);
        area.close();
        Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        fill.setStyle(Paint.Style.FILL);
        fill.setShader(new LinearGradient(0, curveTop, 0, curveBot,
                new int[]{fillColor, fillColor & 0x00FFFFFF}, null, Shader.TileMode.CLAMP));
        cv.drawPath(area, fill);

        Paint ln = new Paint(Paint.ANTI_ALIAS_FLAG);
        ln.setStyle(Paint.Style.STROKE);
        ln.setStrokeWidth(Math.max(2.6f, h / 70f));
        ln.setStrokeCap(Paint.Cap.ROUND);
        ln.setStrokeJoin(Paint.Join.ROUND);
        ln.setColor(lineColor);
        cv.drawPath(path, ln);

        // 拐点小圆点
        Paint dotFill = new Paint(Paint.ANTI_ALIAS_FLAG);
        dotFill.setStyle(Paint.Style.FILL);
        dotFill.setColor(0xFFFFFFFF);
        Paint dotRing = new Paint(Paint.ANTI_ALIAS_FLAG);
        dotRing.setStyle(Paint.Style.STROKE);
        dotRing.setStrokeWidth(Math.max(1.6f, h / 110f));
        dotRing.setColor(lineColor);
        float r = Math.max(3.0f, h / 55f);
        for (int i = 0; i < n; i++) {
            cv.drawCircle(px[i], py[i], r, dotFill);
            cv.drawCircle(px[i], py[i], r, dotRing);
        }

        // ── 时间轴 ──
        if (showTime) {
            Paint ap = new Paint(Paint.ANTI_ALIAS_FLAG);
            ap.setColor(faintColor);
            ap.setTextAlign(Paint.Align.CENTER);
            ap.setTextSize(Math.min(h * 0.105f, colW * 0.26f));
            for (int i = 0; i < n; i++) {
                String t = hourLabel(hs.get(i).time);
                if (t.length() == 0) continue;
                cv.drawText(t, px[i], h * 0.99f, ap);
            }
        }
        return bm;
    }

    static String hourLabel(String time) {
        try {
            if (time.length() >= 13) return time.substring(11, 13) + ":00";
        } catch (Throwable ignored) { }
        return "";
    }

    static Bitmap iconFor(Context c, int res) {
        if (res == 0) return null;
        Bitmap b = ICON.get(res);
        if (b != null) return b;
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inScaled = false;
            b = BitmapFactory.decodeResource(c.getResources(), res, o);
        } catch (Throwable ignored) { }
        if (b != null) ICON.put(res, b);
        return b;
    }
}

