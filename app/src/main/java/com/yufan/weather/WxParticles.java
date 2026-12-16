package com.yufan.weather;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

import java.util.Random;

/**
 * 天气页前景动画：稀疏雨丝 / 雪花。
 * 只画前景（不铺背景、不挡卡片），雨季走雨丝、雪天走雪花，其余天气自动停掉省电。
 */
class WxParticles extends View {

    static final int NONE = 0, RAIN = 1, SNOW = 2;

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Random rnd = new Random();

    private int kind = NONE;
    private float[] x = new float[0], y = new float[0], sp = new float[0], size = new float[0], drift = new float[0];
    private int[] col = new int[0];

    /** 雨丝随机取色：淡蓝/青/紫/粉/近白，色相拉开一点才看得出是随机的，透明度压低不抢眼 */
    private static final int[] RAIN_COLORS = {
            0x585886B8, 0x566E9AD6, 0x547FD3E0, 0x529AAEE6, 0x5593B7DE,
            0x4E7AB6D9, 0x54A9C6E8, 0x4E8FD3B8, 0x4C9A8FD8, 0x4ED89AAE,
            0x48FFFFFF
    };
    /** 雪花随机取色：白到淡蓝白 */
    private static final int[] SNOW_COLORS = {0xB8FFFFFF, 0xB0F4FAFF, 0xB4FFFFFF, 0xAAE8F2FF};
    private int n;
    private long lastMs;
    private float radius;
    /** 下落速度倍率（天气设置里可调，1 = 标准） */
    private float speed = 1f;
    private final android.graphics.Path clipPath = new android.graphics.Path();
    private final android.graphics.RectF clipRect = new android.graphics.RectF();

    WxParticles(Context c) {
        super(c);
        setWillNotDraw(false);
    }

    /** 圆角裁剪半径（跟卡片圆角一致，雨丝不会溢出卡片） */
    void setRound(float px) {
        radius = Math.max(0, px);
        invalidate();
    }

    /** 下落速度倍率：1 = 标准（天气设置里的「雨滴速度 100%」） */
    void setSpeed(float mul) {
        speed = mul < 0.2f ? 0.2f : (mul > 3f ? 3f : mul);
    }

    /** 按天气码切换：雨→雨丝，雪→雪花，其它停 */
    void setWeather(int wmo) {
        int k = NONE;
        if (isSnow(wmo)) k = SNOW;
        else if (isRain(wmo)) k = RAIN;
        if (k == kind) {
            if (kind != NONE) postInvalidateOnAnimation();
            return;
        }
        kind = k;
        n = 0;
        invalidate();
    }

    static boolean isRain(int c) {
        return (c >= 51 && c <= 67) || (c >= 80 && c <= 82) || c >= 95;
    }

    static boolean isSnow(int c) {
        return c == 71 || c == 73 || c == 75 || c == 77 || c == 85 || c == 86;
    }

    private void seed(int w, int h) {
        if (w <= 0 || h <= 0) return;
        float d = getResources().getDisplayMetrics().density;
        // 按面积铺：一屏多高就铺多少，横竖都均匀，别只按宽度算（长页面会空一大片）
        int cols = Math.max(4, Math.round(w / (78 * d)));
        int rows = Math.max(3, Math.round(h / (150 * d)));
        int want = kind == RAIN ? Math.max(16, Math.min(70, cols * rows))
                : Math.max(12, Math.min(56, cols * rows * 3 / 4));
        if (n == want && x.length == want) return;
        n = want;
        x = new float[n];
        y = new float[n];
        sp = new float[n];
        size = new float[n];
        drift = new float[n];
        col = new int[n];
        for (int i = 0; i < n; i++) reset(i, w, h, true);
    }

    private void reset(int i, int w, int h, boolean anywhere) {
        float d = getResources().getDisplayMetrics().density;
        if (kind == RAIN) {
            x[i] = rnd.nextFloat() * (w + 40 * d) - 20 * d;
            y[i] = anywhere ? rnd.nextFloat() * h : -rnd.nextFloat() * 40 * d;
            sp[i] = (620 + rnd.nextFloat() * 480) * d;      // px/s（基础速度已压慢，倍率由设置控制）
            size[i] = (14 + rnd.nextFloat() * 12) * d;         // 雨丝长度
            col[i] = RAIN_COLORS[rnd.nextInt(RAIN_COLORS.length)];
        } else {
            x[i] = rnd.nextFloat() * w;
            y[i] = anywhere ? rnd.nextFloat() * h : -rnd.nextFloat() * 30 * d;
            sp[i] = (30 + rnd.nextFloat() * 40) * d;
            size[i] = (1.1f + rnd.nextFloat() * 1.5f) * d;   // 雪花半径
            drift[i] = rnd.nextFloat() * 6.28f;
            col[i] = SNOW_COLORS[rnd.nextInt(SNOW_COLORS.length)];
        }
    }

    @Override
    protected void onDraw(Canvas cv) {
        if (kind == NONE) return;
        int w = getWidth(), h = getHeight();
        seed(w, h);
        long now = System.currentTimeMillis();
        if (lastMs == 0) lastMs = now;
        float dt = Math.min(0.05f, (now - lastMs) / 1000f);
        lastMs = now;

        float d = getResources().getDisplayMetrics().density;
        for (int i = 0; i < n; i++) {
            y[i] += sp[i] * speed * dt;
            if (kind == RAIN) {
                x[i] += sp[i] * speed * dt * 0.16f;          // 斜着下
                if (y[i] > h + 4 || x[i] > w + 20 * d) reset(i, w, h, false);
            } else {
                drift[i] += dt * 1.6f;
                x[i] += Math.sin(drift[i]) * 0.5f * d;
                if (y[i] > h + 4) reset(i, w, h, false);
            }
        }

        if (kind == RAIN) {
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeWidth(1.2f * d);
            for (int i = 0; i < n; i++) {
                p.setColor(col[i]);                          // 每条雨丝自己的颜色
                cv.drawLine(x[i], y[i], x[i] - size[i] * 0.16f, y[i] - size[i], p);
            }
        } else {
            p.setStyle(Paint.Style.FILL);
            for (int i = 0; i < n; i++) {
                p.setColor(col[i]);
                cv.drawCircle(x[i], y[i], size[i], p);
                p.setColor((col[i] & 0x00FFFFFF) | 0x55000000);
                cv.drawCircle(x[i] + size[i] * 0.9f, y[i] + size[i] * 0.9f, size[i] * 0.55f, p);
            }
        }
        postInvalidateOnAnimation();
    }

    @Override
    public void draw(Canvas cv) {
        // 自己按圆角裁（clipToOutline 对这种自绘 View 不生效，雨丝会漏到别的卡片上）
        if (radius > 0) {
            clipRect.set(0, 0, getWidth(), getHeight());
            clipPath.reset();
            clipPath.addRoundRect(clipRect, radius, radius, android.graphics.Path.Direction.CW);
            cv.save();
            cv.clipPath(clipPath);
            super.draw(cv);
            cv.restore();
        } else {
            super.draw(cv);
        }
    }
}
