package com.yufan.weather;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;

/**
 * 桌面组件的卡片底图：只画一张浅色渐变圆角卡，按天气极淡地偏一点色。
 *
 * 组件（RemoteViews）不能放会动的 View，之前的雨丝 / 雪花静态位图已去掉，
 * 不再画任何「动画前景」。
 */
public final class WxArt {

    /** 卡片上沿色：晴天微暖、雨天偏冷 */
    private static int tintTop(int code) {
        if (code == 0 || code == 1) return 0xFFFDFAF2;
        if (code == 2) return 0xFFF8FBFE;
        if (code == 3 || code == 45 || code == 48) return 0xFFF4F7FA;
        if (isSnow(code)) return 0xFFF6FAFE;
        if (isRain(code)) return 0xFFF1F6FC;
        return 0xFFFBFDFF;
    }

    private static int tintBottom(int code) {
        if (code == 0 || code == 1) return 0xFFFBF1DC;
        if (code == 2) return 0xFFEFF5FB;
        if (code == 3 || code == 45 || code == 48) return 0xFFE9EEF4;
        if (isSnow(code)) return 0xFFE8F1FA;
        if (isRain(code)) return 0xFFE2ECF7;
        return 0xFFF4F9FE;
    }

    private static boolean isRain(int code) {
        return (code >= 51 && code <= 67) || (code >= 80 && code <= 82) || code >= 95;
    }

    private static boolean isSnow(int code) {
        return code == 71 || code == 73 || code == 75 || code == 77 || code == 85 || code == 86;
    }

    /** 出整卡底图（纯背景，无粒子） */
    public static Bitmap card(Context c, int code, int w, int h, float radiusPx) {
        return card(c, code, w, h, radiusPx, 100);
    }

    /** 同上看，alphaPct = 背景不透明度百分比（100 不透，越小越透出壁纸） */
    public static Bitmap card(Context c, int code, int w, int h, float radiusPx, int alphaPct) {
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(out);
        float rad = Math.max(2f, radiusPx);
        Path clip = new Path();
        clip.addRoundRect(new RectF(0, 0, w, h), rad, rad, Path.Direction.CW);
        cv.clipPath(clip);

        Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
        bg.setShader(new LinearGradient(0, 0, 0, h, tintTop(code), tintBottom(code), Shader.TileMode.CLAMP));
        bg.setAlpha(Math.round(255 * (alphaPct < 0 ? 0 : (alphaPct > 100 ? 100 : alphaPct)) / 100f));
        cv.drawRect(0, 0, w, h, bg);
        return out;
    }
}
