package com.yufan.weather;

import java.util.Calendar;
import java.util.Locale;
import java.util.TimeZone;

/**
 * 农历 / 建除十二神 / 宜忌 / 月出月落 —— 全部本地算，不联网（与电脑端 Net.cs 的 Lunar 同口径）。
 *
 * 农历走 android.icu.util.ChineseCalendar（系统内置 ICU，API 24+），不引第三方表。
 * 建除十二神按「月建 + 日序」推：index = (农历月 + 农历日) % 12，对应建、除、满、平、定、执、破、危、成、收、开、闭。
 * 月出月落用简化天文算法（Meeus 低精度月球位置 + 高度角过零点扫描），误差分钟级，够页面展示。
 */
public final class Lunar {

    private static final String[] MONTHS = {"正月", "二月", "三月", "四月", "五月", "六月",
            "七月", "八月", "九月", "十月", "冬月", "腊月"};
    private static final String[] DAYS = {"初一", "初二", "初三", "初四", "初五", "初六", "初七", "初八", "初九", "初十",
            "十一", "十二", "十三", "十四", "十五", "十六", "十七", "十八", "十九", "二十",
            "廿一", "廿二", "廿三", "廿四", "廿五", "廿六", "廿七", "廿八", "廿九", "三十"};

    private static final String[] JIANCHU = {"建", "除", "满", "平", "定", "执", "破", "危", "成", "收", "开", "闭"};

    /** 建除十二神 → 宜 / 忌（常用黄历说法） */
    private static final String[][] YI = {
            {"祭祀", "祈福", "出行", "上任", "会友"},                  // 建
            {"沐浴", "扫舍", "治病", "解除", "整手足甲"},              // 除
            {"祭祀", "祈福", "结亲", "开市", "纳财"},                  // 满
            {"修饰垣墙", "平治道涂", "嫁娶", "安床", "交易"},          // 平
            {"嫁娶", "订盟", "纳采", "祭祀", "修造"},                  // 定
            {"祭祀", "祈福", "捕捉", "纳畜", "栽种"},                  // 执
            {"破屋", "坏垣", "求医", "治病", "拆卸"},                  // 破
            {"祭祀", "安床", "拆卸", "伐木", "畋猎"},                  // 危
            {"裁衣", "沐浴", "开厕", "修造", "冠笄", "安碓"},           // 成
            {"纳财", "开市", "交易", "立券", "栽种"},                  // 收
            {"祈福", "入学", "开市", "动土", "安葬"},                  // 开
            {"筑堤", "塞穴", "补垣", "修屋", "收纳"},                  // 闭
    };
    private static final String[][] JI = {
            {"破土", "掘井", "安葬", "开仓"},                          // 建
            {"嫁娶", "远行", "开市", "安葬"},                          // 除
            {"安葬", "破土", "开仓", "出货"},                          // 满
            {"开市", "安葬", "破土", "掘井"},                          // 平
            {"诉讼", "出行", "破土", "开仓"},                          // 定
            {"开市", "出行", "安葬", "破土"},                          // 执
            {"嫁娶", "移徙", "入宅", "祈福", "掘井", "开光"},           // 破
            {"嫁娶", "出行", "入宅", "开市"},                          // 危
            {"诉讼", "安葬", "破土", "开仓"},                          // 成
            {"安葬", "破土", "开市", "远行"},                          // 收
            {"安葬", "破土", "伐木", "行丧"},                          // 开
            {"出行", "嫁娶", "开市", "安葬"},                          // 闭
    };

    public static class Info {
        public String monthDay = "";    // 十一月初七
        public String leapTag = "";     // 闰
        public String jianchu = "";     // 成
        public String[] yi = new String[0];
        public String[] ji = new String[0];
        public String solar = "";       // 12月15日
        public String week = "";        // 周二
        public boolean ok;
        public int month, day;
    }

    private Lunar() { }

    /** 取某毫秒时刻的农历信息 */
    public static Info of(long millis) {
        Info info = new Info();
        Calendar sc = Calendar.getInstance(TimeZone.getTimeZone("Asia/Shanghai"), Locale.CHINA);
        sc.setTimeInMillis(millis);
        info.solar = (sc.get(Calendar.MONTH) + 1) + "月" + sc.get(Calendar.DAY_OF_MONTH) + "日";
        String[] wk = {"周日", "周一", "周二", "周三", "周四", "周五", "周六"};
        info.week = wk[sc.get(Calendar.DAY_OF_WEEK) - 1];

        int month = -1, day = -1;
        boolean leap = false;
        try {
            android.icu.util.ChineseCalendar cc = new android.icu.util.ChineseCalendar();
            cc.setTimeInMillis(millis);
            month = cc.get(android.icu.util.ChineseCalendar.MONTH);      // 0 基
            day = cc.get(android.icu.util.ChineseCalendar.DAY_OF_MONTH);
            leap = cc.get(android.icu.util.ChineseCalendar.IS_LEAP_MONTH) == 1;
        } catch (Throwable ignored) { }

        if (month < 0 || month > 11 || day < 1 || day > 30) {
            info.ok = false;
            info.monthDay = "农历不可用";
            return info;
        }
        info.ok = true;
        info.month = month + 1;
        info.day = day;
        info.leapTag = leap ? "闰" : "";
        info.monthDay = (leap ? "闰" : "") + MONTHS[month] + DAYS[day - 1];

        int idx = (info.month + day) % 12;
        info.jianchu = JIANCHU[idx];
        info.yi = YI[idx];
        info.ji = JI[idx];
        return info;
    }

    // ───────────────────── 月出 / 月落 / 月相 ─────────────────────

    public static class Moon {
        public String rise = "";   // HH:mm，空=当天不升
        public String set = "";    // HH:mm，空=当天不落
        public double phase;       // 0 新月 → 0.5 满月
        public String phaseName = "";
        public double illum;       // 照亮比例 0~1
        public boolean up;         // 此刻是否在地平线上
    }

    /** 月出月落（分钟扫描，按当地时间） */
    public static Moon moon(long millis, double lat, double lon) {
        Moon m = new Moon();
        Calendar sc = Calendar.getInstance(TimeZone.getTimeZone("Asia/Shanghai"));
        sc.setTimeInMillis(millis);
        int y = sc.get(Calendar.YEAR), mo = sc.get(Calendar.MONTH) + 1, d = sc.get(Calendar.DAY_OF_MONTH);
        int tzMin = 8 * 60;
        double base = toDays(y, mo, d) + 0.5 - tzMin / 1440.0;   // 当地 0 点

        double prev = altitude(base, lat, lon);
        int riseMin = -1, setMin = -1;
        for (int i = 1; i <= 1440; i++) {
            double alt = altitude(base + i / 1440.0, lat, lon);
            if (prev < 0 && alt >= 0 && riseMin < 0) riseMin = i;
            if (prev >= 0 && alt < 0 && setMin < 0) setMin = i;
            prev = alt;
        }
        m.rise = riseMin >= 0 ? hhmm(riseMin) : "";
        m.set = setMin >= 0 ? hhmm(setMin) : "";
        m.up = altitude(base + (sc.get(Calendar.HOUR_OF_DAY) * 60 + sc.get(Calendar.MINUTE)) / 1440.0, lat, lon) > 0;
        double[] pd = phaseAndIllum(base);
        m.phase = pd[0];
        m.illum = pd[1];
        m.phaseName = phaseName(pd[0]);
        return m;
    }

    public static String phaseName(double phase) {
        double p = phase % 1;
        if (p < 0) p += 1;
        if (p < 0.033 || p >= 0.967) return "新月";
        if (p < 0.216) return "娥眉月";
        if (p < 0.283) return "上弦月";
        if (p < 0.466) return "盈凸月";
        if (p < 0.533) return "满月";
        if (p < 0.716) return "亏凸月";
        if (p < 0.783) return "下弦月";
        return "残月";
    }

    private static String hhmm(int minute) {
        int mm = minute % 60, hh = (minute / 60) % 24;
        return String.format(Locale.US, "%02d:%02d", hh, mm);
    }

    // ── 天文小算法 ──

    private static double rad = Math.PI / 180.0;
    private static double toDays(int y, int m, int d) {
        return 367.0 * y - Math.floor(7 * (y + Math.floor((m + 9) / 12.0)) / 4.0)
                + Math.floor(275 * m / 9.0) + d - 730530.0;
    }

    /** 月球高度角（度） */
    private static double altitude(double days, double lat, double lon) {
        // 简化轨道要素（度）
        double N = 125.1228 - 0.0529538083 * days;
        double i = 5.1454;
        double w = 318.0634 + 0.1643573223 * days;
        double a = 60.2666;
        double e = 0.054900;
        double M = 115.3654 + 13.0649929509 * days;

        double Mr = norm360(M) * rad;
        double E = Mr + e * Math.sin(Mr) * (1 + e * Math.cos(Mr));
        double x = a * (Math.cos(E) - e);
        double y = a * Math.sqrt(1 - e * e) * Math.sin(E);
        double r = Math.sqrt(x * x + y * y);
        double v = Math.atan2(y, x);
        double Ec = v * 180 / Math.PI;

        double Nr = N * rad, ir = i * rad, wr = w * rad;
        double xh = r * (Math.cos(Nr) * Math.cos(Ec * rad + wr) - Math.sin(Nr) * Math.sin(Ec * rad + wr) * Math.cos(ir));
        double yh = r * (Math.sin(Nr) * Math.cos(Ec * rad + wr) + Math.cos(Nr) * Math.sin(Ec * rad + wr) * Math.cos(ir));
        double zh = r * (Math.sin(Ec * rad + wr) * Math.sin(ir));
        double lonEcl = Math.atan2(yh, xh) / rad;
        double latEcl = Math.atan2(zh, Math.sqrt(xh * xh + yh * yh)) / rad;

        // 加摄动（主要项）
        double Ms = norm360(356.0470 + 0.9856002585 * days);
        double Ls = norm360(282.9404 + 4.70935e-5 * days + Ms);
        double Lm = norm360(N + w + M);
        double D = norm360(Lm - Ls);
        double F = norm360(Lm - N);
        lonEcl += -1.274 * Math.sin((2 * D - M) * rad)
                + 0.658 * Math.sin(2 * D * rad)
                - 0.186 * Math.sin(Ms * rad)
                - 0.059 * Math.sin((2 * D - Ms) * rad)
                - 0.080 * Math.sin((M - 2 * D) * rad)
                + 0.053 * Math.sin((M + 2 * D) * rad);
        latEcl += -0.173 * Math.sin((F - 2 * D) * rad)
                - 0.055 * Math.sin((M - F - 2 * D) * rad);

        // 黄道 → 赤道
        double obl = 23.4393 - 3.563e-7 * days;
        double xe = Math.cos(latEcl * rad) * Math.cos(lonEcl * rad);
        double ye = Math.cos(latEcl * rad) * Math.sin(lonEcl * rad);
        double ze = Math.sin(latEcl * rad);
        double xq = xe;
        double yq = ye * Math.cos(obl * rad) - ze * Math.sin(obl * rad);
        double zq = ye * Math.sin(obl * rad) + ze * Math.cos(obl * rad);
        double ra = Math.atan2(yq, xq) / rad;
        double dec = Math.atan2(zq, Math.sqrt(xq * xq + yq * yq)) / rad;

        double lst = norm360(280.46061837 + 360.98564736629 * days + lon);
        double ha = norm360(lst - ra) * rad;
        double decr = dec * rad, latr = lat * rad;
        double sinAlt = Math.sin(latr) * Math.sin(decr) + Math.cos(latr) * Math.cos(decr) * Math.cos(ha);
        return Math.asin(Math.max(-1, Math.min(1, sinAlt))) / rad - 0.5667;   // 扣地平视差/折射
    }

    /** 月相 0~1 与照亮比例 */
    private static double[] phaseAndIllum(double days) {
        double sunLon = norm360(282.9404 + 4.70935e-5 * days + norm360(356.0470 + 0.9856002585 * days));
        double N = 125.1228 - 0.0529538083 * days;
        double w = 318.0634 + 0.1643573223 * days;
        double M = 115.3654 + 13.0649929509 * days;
        double moonLon = norm360(N + w + M);
        double elong = norm360(moonLon - sunLon);
        double phase = elong / 360.0;
        double illum = (1 - Math.cos(elong * rad)) / 2.0;
        return new double[]{phase, illum};
    }

    private static double norm360(double x) {
        double v = x % 360;
        return v < 0 ? v + 360 : v;
    }
}
