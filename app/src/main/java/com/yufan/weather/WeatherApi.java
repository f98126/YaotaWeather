package com.yufan.weather;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * 天气数据层（口径对齐电脑端 Net.cs「天气 v2」，并按手机端页面加厚）：
 *
 *   1) 实况 · 中国天气网站点观测  http://d1.weather.com.cn/sk_2d/{code}.html（必须带 Referer）
 *   2) 逐小时 / 逐天 · Open-Meteo：温度、体感、降水、降水概率、湿度、气压、风速风向、天气码、
 *      日出日落、紫外线；past_days=1 多拿昨天，forecast_days=16 拿未来 15 天
 *   3) 空气质量 · Open-Meteo CAMS：AQI / PM2.5 / PM10 / O₃ / NO₂（逐小时，用于色带）
 *
 * 三路并发，任一路失败只影响对应卡片，不让整页白屏；全部走 HttpURLConnection。
 */
public final class WeatherApi {

    private static final int TIMEOUT = 8000;

    // ───────────────────── 数据模型 ─────────────────────

    public static class Obs {
        public boolean ok;
        public String city = "", text = "", temp = "", hum = "", wind = "", windScale = "";
        public String windSpeed = "", rain = "", rain24 = "", press = "", vis = "", time = "", aqi = "";
    }

    public static class Hour {
        public String time = "";
        public double temp, feel, precip, prob, hum, press, wind;
        public String windDir = "";
        public int code, aqi = -1;
    }

    public static class Day {
        public String date = "", sunrise = "", sunset = "", windDir = "", windNote = "";
        /** 白天天气文字（中国天气网原文，如「中雨」），空则用 wmoText(code) */
        public String textDay = "";
        /** 夜间天气文字（「中雨转小雨」的后半段），空则沿用白天 */
        public String textNight = "";
        public double tmax, tmin, precip, prob, windMax, uvMax;
        public int code, aqi = -1;
        /** 夜间天气码，<0 表示这天没有夜间预报（跟白天同一个码） */
        public int codeNight = -1;
        public boolean past;

        /** 夜间码（没有就用白天的） */
        public int nightCode() { return codeNight >= 0 ? codeNight : code; }

        /** 白天文字：中国天气网常只给一个「雨」「雪」字，这种就按码翻成「中雨」 */
        public String dayText() { return textDay.length() > 1 ? textDay : wmoText(code); }

        public String nightText() {
            if (textNight.length() > 1) return textNight;
            if (textNight.length() == 1) return wmoText(nightCode());
            return dayText();
        }
    }

    public static class Air {
        public boolean ok;
        public double aqi, pm25, pm10, o3, no2;
        public List<String> hourTime = new ArrayList<>();
        public List<Double> hourAqi = new ArrayList<>();
    }

    public static class Bundle {
        public Obs obs = new Obs();        public Air air = new Air();
        public List<Hour> hours = new ArrayList<>();
        public List<Day> days = new ArrayList<>();
        public String err = "";
        public long at = System.currentTimeMillis();
        public String locName = "";
        /** 这一份数据来自哪家（Open-Meteo / 中国天气网 / 和风天气） */
        public String src = "Open-Meteo";
        /** 补充说明，如「逐时 Open-Meteo」「5 天」 */
        public String srcNote = "";

        public boolean hasData() {
            return obs.ok || !hours.isEmpty() || !days.isEmpty() || air.ok;
        }
    }

    private WeatherApi() { }

    // ───────────────────── 40 日趋势 ─────────────────────

    /** 未来 40 日的温度 / 降水（Open-Meteo 季节预报，集合平均） */
    public static class Trend {
        public List<String> dates = new ArrayList<>();
        public List<Double> tmax = new ArrayList<>(), tmin = new ArrayList<>(), precip = new ArrayList<>();
        public int days, up, rain;
        public String srcNote = "";

        public boolean ok() { return days > 0; }

        /** 统计：升温次数（连续上升算一次）、降水天数（≥1mm） */
        void stats() {
            days = dates.size();
            up = 0;
            rain = 0;
            for (int i = 0; i < days; i++) {
                if (i > 0 && tmax.get(i) > tmax.get(i - 1) + 0.5
                        && !(i > 1 && tmax.get(i - 1) > tmax.get(i - 2) + 0.5)) up++;
                if (i < precip.size() && precip.get(i) >= 1.0) rain++;
            }
        }
    }

    /** 抓 40 日趋势（同步，调用方放子线程）；失败返回 null */
    public static Trend trend40(String lat, String lon) {
        try {
            String url = "https://seasonal-api.open-meteo.com/v1/seasonal?latitude=" + lat
                    + "&longitude=" + lon
                    + "&daily=temperature_2m_max,temperature_2m_min,precipitation_sum"
                    + "&forecast_days=40&timezone=Asia%2FShanghai";
            String txt = httpGet(url, null);
            if (txt.length() > 0) {
                Trend t = parseTrend(txt);
                if (t != null && t.ok()) return t;
            }
        } catch (Throwable ignored) { }
        return null;
    }

    static Trend parseTrend(String txt) {
        Trend t = new Trend();
        try {
            JSONObject d = new JSONObject(txt).optJSONObject("daily");
            if (d == null) return null;
            JSONArray dates = d.optJSONArray("time");
            JSONArray mx = d.optJSONArray("temperature_2m_max");
            JSONArray mn = d.optJSONArray("temperature_2m_min");
            JSONArray pr = d.optJSONArray("precipitation_sum");
            if (dates == null || mx == null || mn == null) return null;
            for (int i = 0; i < dates.length(); i++) {
                if (mx.isNull(i) || mn.isNull(i)) continue;
                t.dates.add(dates.optString(i));
                t.tmax.add(mx.optDouble(i));
                t.tmin.add(mn.optDouble(i));
                t.precip.add(pr != null ? pr.optDouble(i, 0) : 0);
            }
        } catch (Throwable e) {
            return null;
        }
        t.srcNote = "Open-Meteo 季节预报";
        t.stats();
        return t;
    }

    // ───────────────────── 对外入口 ─────────────────────

    /** 同步抓一整套（调用方必须放在子线程）；按用户选的数据源分发，失败自动回退 */
    public static Bundle load(Context c) {
        int src = WeatherSource.get(c);
        if (src == WeatherSource.QWEATHER) {
            String key = WeatherSource.qKey(c);
            if (key.length() > 0) {
                Bundle b = loadQWeather(c, key);
                if (b.hasData()) return b;
                Bundle fb = loadOpenMeteo(c);
                fb.err = "和风失败，已回退 Open-Meteo";
                return fb;
            }
            Bundle fb = loadOpenMeteo(c);
            fb.err = "和风未填 key，已回退 Open-Meteo";
            return fb;
        }
        if (src == WeatherSource.CN_WEATHER) {
            Bundle b = loadOpenMeteo(c);
            return withCn(c, b);
        }
        return loadOpenMeteo(c);
    }

    /** 三家通用的同步抓取（默认源） */
    static Bundle loadOpenMeteo(Context c) {
        final WeatherStore st = WeatherStore.get(c);
        final Bundle b = new Bundle();
        final String lat = st.lat(), lon = st.lon(), code = st.code();

        Thread tObs = new Thread(() -> b.obs = obsNow(code), "wx-obs");
        Thread tFc = new Thread(() -> {
            String fc = forecastRaw(lat, lon);
            List<Hour> hs = parseHours(fc, 48);
            List<Day> ds = parseDays(fc, 17);
            synchronized (b) { b.hours = hs; b.days = ds; }
        }, "wx-fc");
        Thread tAir = new Thread(() -> b.air = airNow(lat, lon), "wx-air");

        tObs.start();
        tFc.start();
        tAir.start();
        for (Thread t : new Thread[]{tObs, tFc, tAir}) {
            try { t.join(12000); } catch (InterruptedException ignored) { }
        }

        mergeAir(b);

        if (!b.obs.ok && b.hours.isEmpty() && b.days.isEmpty() && !b.air.ok) {
            b.err = "网络或数据源暂不可用";
        }
        return b;
    }

    /** 逐小时 + 逐天共用的原始响应（昨天 → 今天+15 天） */
    static String forecastRaw(String lat, String lon) {
        String url = "https://api.open-meteo.com/v1/forecast?latitude=" + lat + "&longitude=" + lon
                + "&hourly=temperature_2m,apparent_temperature,precipitation,precipitation_probability,"
                + "relative_humidity_2m,pressure_msl,wind_speed_10m,wind_direction_10m,weather_code"
                + "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_sum,"
                + "precipitation_probability_max,sunrise,sunset,wind_speed_10m_max,wind_direction_10m_dominant,uv_index_max"
                + "&past_days=1&forecast_days=16&timezone=Asia%2FShanghai";
        String txt = httpGet(url, null);
        if (txt.length() == 0) txt = httpGet(url, null);
        return txt;
    }

    // ───────────────────── 1) 官方实况 ─────────────────────

    public static Obs obsNow(String code) {
        Obs o = new Obs();
        if (code == null || code.length() == 0) return o;
        String ts = String.valueOf(System.currentTimeMillis());
        String url = "http://d1.weather.com.cn/sk_2d/" + code + ".html?_=" + ts;
        String referer = "http://www.weather.com.cn/weather1d/" + code + ".shtml";
        String txt = httpGet(url, referer);
        if (txt.length() == 0) return o;
        int a = txt.indexOf('{');
        int z = txt.lastIndexOf('}');
        if (a < 0 || z <= a) return o;
        try {
            JSONObject j = new JSONObject(txt.substring(a, z + 1));
            o.ok = true;
            o.city = j.optString("cityname", "");
            o.text = j.optString("weather", "");
            o.temp = j.optString("temp", "");
            o.hum = j.optString("SD", j.optString("sd", ""));       // 93%
            o.wind = j.optString("WD", j.optString("winddirection", ""));
            o.windSpeed = j.optString("wse", j.optString("windspeed", ""));
            o.windScale = j.optString("WS", "");
            o.rain = j.optString("rain", "");
            o.rain24 = j.optString("rain24h", "");
            o.press = j.optString("qy", j.optString("pressure", ""));
            o.vis = j.optString("njd", j.optString("visibility", ""));
            o.aqi = j.optString("aqi", "");
            o.time = j.optString("time", "");
        } catch (Throwable t) {
            o.ok = false;
        }
        return o;
    }

    // ───────────────────── 2) 逐小时 / 逐天 ─────────────────────

    /** 解析逐小时：从「现在这个整点」起取 max 个点 */
    static List<Hour> parseHours(String txt, int max) {
        List<Hour> list = new ArrayList<>();
        if (txt == null || txt.length() == 0) return list;
        try {
            JSONObject hourly = new JSONObject(txt).getJSONObject("hourly");
            JSONArray t = hourly.getJSONArray("time");
            JSONArray temp = hourly.optJSONArray("temperature_2m");
            JSONArray feel = hourly.optJSONArray("apparent_temperature");
            JSONArray prec = hourly.optJSONArray("precipitation");
            JSONArray prob = hourly.optJSONArray("precipitation_probability");
            JSONArray hum = hourly.optJSONArray("relative_humidity_2m");
            JSONArray press = hourly.optJSONArray("pressure_msl");
            JSONArray wind = hourly.optJSONArray("wind_speed_10m");
            JSONArray wdir = hourly.optJSONArray("wind_direction_10m");
            JSONArray code = hourly.optJSONArray("weather_code");
            String nowPrefix = nowHourPrefix();
            int startIdx = 0;
            for (int i = 0; i < t.length(); i++) {
                if (t.optString(i, "").compareTo(nowPrefix) >= 0) { startIdx = i; break; }
            }
            for (int i = startIdx; i < t.length() && list.size() < max; i++) {
                Hour h = new Hour();
                h.time = t.optString(i, "");
                h.temp = num(temp, i);
                h.feel = num(feel, i);
                h.precip = num(prec, i);
                h.prob = num(prob, i);
                h.hum = num(hum, i);
                h.press = num(press, i);
                h.wind = num(wind, i);
                h.windDir = dirText(num(wdir, i));
                h.code = (int) num(code, i);
                list.add(h);
            }
        } catch (Throwable ignored) { }
        return list;
    }

    /** 解析逐天（含昨天那一行，past=true） */
    static List<Day> parseDays(String txt, int max) {
        List<Day> list = new ArrayList<>();
        if (txt == null || txt.length() == 0) return list;
        try {
            JSONObject daily = new JSONObject(txt).getJSONObject("daily");
            JSONArray date = daily.getJSONArray("time");
            JSONArray code = daily.optJSONArray("weather_code");
            JSONArray tmax = daily.optJSONArray("temperature_2m_max");
            JSONArray tmin = daily.optJSONArray("temperature_2m_min");
            JSONArray prec = daily.optJSONArray("precipitation_sum");
            JSONArray prob = daily.optJSONArray("precipitation_probability_max");
            JSONArray rise = daily.optJSONArray("sunrise");
            JSONArray set = daily.optJSONArray("sunset");
            JSONArray wmax = daily.optJSONArray("wind_speed_10m_max");
            JSONArray wdir = daily.optJSONArray("wind_direction_10m_dominant");
            JSONArray uv = daily.optJSONArray("uv_index_max");
            String today = new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
            for (int i = 0; i < date.length() && list.size() < max; i++) {
                Day d = new Day();
                d.date = date.optString(i, "");
                d.code = (int) num(code, i);
                d.codeNight = d.code;   // Open-Meteo 一天一个码，夜间同码（图标走夜版）
                d.tmax = num(tmax, i);
                d.tmin = num(tmin, i);
                d.precip = num(prec, i);
                d.prob = num(prob, i);
                d.sunrise = hhmm(rise == null ? "" : rise.optString(i, ""));
                d.sunset = hhmm(set == null ? "" : set.optString(i, ""));
                d.windMax = num(wmax, i);
                d.windDir = dirText(num(wdir, i));
                d.uvMax = num(uv, i);
                d.past = d.date.compareTo(today) < 0;
                list.add(d);
            }
        } catch (Throwable ignored) { }
        return list;
    }

    // ───────────────────── 3) 空气质量 ─────────────────────

    public static Air airNow(String lat, String lon) {
        Air a = new Air();
        String url = "https://air-quality-api.open-meteo.com/v1/air-quality?latitude=" + lat + "&longitude=" + lon
                + "&hourly=pm2_5,pm10,ozone,nitrogen_dioxide,us_aqi&forecast_days=2&timezone=Asia%2FShanghai";
        String txt = httpGet(url, null);
        if (txt.length() == 0) return a;
        try {
            JSONObject hourly = new JSONObject(txt).getJSONObject("hourly");
            JSONArray t = hourly.getJSONArray("time");
            JSONArray pm25 = hourly.optJSONArray("pm2_5");
            JSONArray pm10 = hourly.optJSONArray("pm10");
            JSONArray o3 = hourly.optJSONArray("ozone");
            JSONArray no2 = hourly.optJSONArray("nitrogen_dioxide");
            JSONArray aqi = hourly.optJSONArray("us_aqi");
            String nowPrefix = nowHourPrefix();
            int startIdx = 0;
            for (int i = 0; i < t.length(); i++) {
                if (t.optString(i, "").compareTo(nowPrefix) >= 0) { startIdx = i; break; }
            }
            for (int i = startIdx; i < t.length() && a.hourTime.size() < 48; i++) {
                a.hourTime.add(t.optString(i, ""));
                a.hourAqi.add(num(aqi, i));
            }
            if (startIdx < t.length()) {
                a.ok = true;
                a.aqi = num(aqi, startIdx);
                a.pm25 = num(pm25, startIdx);
                a.pm10 = num(pm10, startIdx);
                a.o3 = num(o3, startIdx);
                a.no2 = num(no2, startIdx);
            }
        } catch (Throwable ignored) { }
        return a;
    }

    /** 逐小时 AQI 贴到小时点、逐日取当天最大值贴到天 */
    static void mergeAir(Bundle b) {
        if (b.air == null || b.air.hourTime.isEmpty()) return;
        for (Hour h : b.hours) {
            int idx = b.air.hourTime.indexOf(h.time);
            if (idx >= 0 && idx < b.air.hourAqi.size()) h.aqi = (int) Math.round(b.air.hourAqi.get(idx));
        }
        for (Day d : b.days) {
            double mx = -1;
            for (int i = 0; i < b.air.hourTime.size(); i++) {
                if (b.air.hourTime.get(i).startsWith(d.date)) mx = Math.max(mx, b.air.hourAqi.get(i));
            }
            if (mx >= 0) d.aqi = (int) Math.round(mx);
        }
    }

    // ───────────────────── 数据源二：中国天气网（免 key） ─────────────────────

    /**
     * 用中国天气网补实况 + 逐天 + 生活指数；它没有干净的逐小时接口，
     * 逐时与空气仍沿用刚才 Open-Meteo 那份，界面上标注出来。
     */
    static Bundle withCn(Context c, Bundle base) {
        String code = WeatherStore.get(c).code();
        // 留一份 Open-Meteo 的逐天（带风力/降水），后面给中国天气网第 6 天以后补风
        List<Day> omDays = new ArrayList<>(base.days);
        String js = cnIndex(code);
        if (js.length() > 0) {
            Obs o = parseCnObs(js);
            if (o.ok) base.obs = o;
            List<Day> ds = parseCnDays(js);
            if (!ds.isEmpty()) {
                base.days = ds;
                base.srcNote = ds.size() + " 天";
            }
        }
        extendCn15(base, code);
        fillWind(base.days, omDays);
        base.src = "中国天气网";
        if (!base.hours.isEmpty()) {
            base.srcNote = (base.srcNote.length() > 0 ? base.srcNote + " · " : "") + "逐时 Open-Meteo";
        } else if (base.err.length() == 0) {
            base.err = "中国天气网无逐时数据";
        }
        return base;
    }

    /** 中国天气网 40 天日历（前 15 天真实预报）→ 补足 15 天预报 */
    static void extendCn15(Bundle base, String code) {
        if (base == null || code == null || code.length() == 0) return;
        if (base.days.size() >= 15) return;
        String referer = "http://www.weather.com.cn/weather40d/" + code + ".shtml";
        SimpleDateFormat ym = new SimpleDateFormat("yyyyMM", Locale.US);
        Calendar cal = Calendar.getInstance();
        for (int k = 0; k < 2 && base.days.size() < 15; k++) {
            String s = ym.format(cal.getTime());
            String url = "http://d1.weather.com.cn/calendar_new/" + s.substring(0, 4)
                    + "/" + code + "_" + s + ".html";
            String txt = httpGet(url, referer);
            List<Day> extra = parseCnCalendar(txt);
            for (Day d : extra) {
                if (base.days.size() >= 15) break;
                boolean dup = false;
                for (Day e : base.days) if (e.date.equals(d.date)) { dup = true; break; }
                if (!dup) base.days.add(d);
            }
            cal.add(Calendar.MONTH, 1);
        }
        // 按日期排序，昨天仍排在最前
        Collections.sort(base.days, new Comparator<Day>() {
            @Override public int compare(Day x, Day y) { return x.date.compareTo(y.date); }
        });
        base.srcNote = "中国天气网 " + base.days.size() + " 天";
    }

    /** 中国天气网第 6 天以后不给风向风级，用 Open-Meteo 同一天的数据回填（顺手补降水） */
    static void fillWind(List<Day> days, List<Day> om) {
        if (days == null || om == null || om.isEmpty()) return;
        for (Day d : days) {
            boolean weak = d.windMax <= 0 && (d.windNote.length() == 0 || "微风".equals(d.windNote));
            if (!weak) continue;
            for (Day o : om) {
                if (!o.date.equals(d.date) || o.windMax <= 0) continue;
                d.windMax = o.windMax;
                if (o.windDir.length() > 0) d.windDir = o.windDir;
                d.windNote = "";
                if (d.prob <= 0 && o.prob > 0) d.prob = o.prob;
                if (d.precip <= 0) d.precip = o.precip;
                break;
            }
        }
    }

    /** calendar_new：cla=d15 是真实预报，d40 是常年均值（也照收，用来凑满 15 天） */
    static List<Day> parseCnCalendar(String txt) {
        List<Day> list = new ArrayList<>();
        if (txt == null || txt.length() == 0) return list;
        int a = txt.indexOf('['), z = txt.lastIndexOf(']');
        if (a < 0 || z <= a) return list;
        String today = new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
        try {
            JSONArray arr = new JSONArray(txt.substring(a, z + 1));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject j = arr.getJSONObject(i);
                String raw = j.optString("date", "");
                if (raw.length() != 8) continue;
                String date = raw.substring(0, 4) + "-" + raw.substring(4, 6) + "-" + raw.substring(6, 8);
                if (date.compareTo(today) < 0 || list.size() >= 15) continue;
                String cla = j.optString("cla", "");
                boolean realFc = cla.indexOf("d15") >= 0;
                if (!realFc && cla.indexOf("d40") < 0) continue;
                Day d = new Day();
                d.date = date;
                String w = j.optString("w1", "");
                String[] seg = w.split("转");
                String first = seg.length > 0 ? seg[0].trim() : "";
                String sec = seg.length > 1 ? seg[1].trim() : "";
                int cw = first.length() > 0 ? codeOfText(first) : -1;
                d.code = cw >= 0 ? cw : 3;
                d.textDay = first;
                if (sec.length() > 0) {
                    d.textNight = sec;
                    int cn = codeOfText(sec);
                    d.codeNight = cn >= 0 ? cn : d.code;
                }
                d.tmax = j.optDouble("max", j.optDouble("hmax", 0));
                d.tmin = j.optDouble("min", j.optDouble("hmin", 0));
                d.precip = 0;
                // hgl = 降水概率百分数（"17%"），日历里是有的，别再用 60/0 糊
                String hgl = j.optString("hgl", "").replace("%", "").trim();
                int pg = -1;
                try { if (hgl.length() > 0) pg = Integer.parseInt(hgl); } catch (Throwable ignored) { }
                d.prob = pg >= 0 ? pg : (realFc && (w.contains("雨") || w.contains("雪")) ? 60 : 0);
                // wd1 只有「微风」这类粗描述（没有风向/风级），先记成备注，后面用 Open-Meteo 补
                String wd1 = j.optString("wd1", "").trim();
                if (wd1.length() > 0 && !"无持续风向".equals(wd1)) d.windNote = wd1;
                d.past = false;
                list.add(d);
            }
        } catch (Throwable ignored) { }
        return list;
    }

    static String cnIndex(String code) {
        if (code == null || code.length() == 0) return "";
        String url = "http://d1.weather.com.cn/weather_index/" + code + ".html?_=" + System.currentTimeMillis();
        String txt = httpGet(url, "http://www.weather.com.cn/weather1d/" + code + ".shtml");
        if (txt.length() == 0) txt = httpGet(url, "http://www.weather.com.cn/");
        return txt;
    }

    /** weather_index 里抠出 dataSK 段 */
    static Obs parseCnObs(String js) {
        Obs o = new Obs();
        int a = js.indexOf("dataSK");
        if (a < 0) return o;
        a = js.indexOf('{', a);
        int z = js.indexOf('}', a);
        if (a < 0 || z <= a) return o;
        try {
            JSONObject j = new JSONObject(js.substring(a, z + 1));
            o.ok = true;
            o.city = j.optString("cityname", "");
            o.text = j.optString("weather", "");
            o.temp = j.optString("temp", "");
            o.hum = j.optString("SD", "");
            o.wind = j.optString("WD", "");
            o.windSpeed = j.optString("wse", "");
            o.windScale = j.optString("WS", "");
            o.rain = j.optString("rain", "");
            o.rain24 = j.optString("rain24h", "");
            o.press = j.optString("qy", "");
            o.vis = j.optString("njd", "");
            o.aqi = j.optString("aqi", "");
            o.time = j.optString("time", "");
        } catch (Throwable ignored) {
            o.ok = false;
        }
        return o;
    }

    /** weather_index 里抠出 fc.f 数组（5 天：fa 白天码 fb 夜间码 fc 高温 fd 低温 fi 月/日） */
    static List<Day> parseCnDays(String js) {
        List<Day> list = new ArrayList<>();
        // 必须锚在 "var fc" 上：JSON 里也有 "fc" 字段（高温），先找 "fc" 会取到数组外的位置
        int a = js.indexOf("var fc");
        if (a < 0) a = js.indexOf("var  fc");
        if (a < 0) return list;
        a = js.indexOf('[', a);
        int z = js.indexOf(']', a);
        if (a < 0 || z <= a) return list;
        String today = new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
        String year = today.substring(0, 4);
        try {
            JSONArray arr = new JSONArray(js.substring(a, z + 1));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject j = arr.getJSONObject(i);
                Day d = new Day();
                String mmdd = j.optString("fi", "");           // "12/15"
                String[] p = mmdd.split("/");
                if (p.length == 2) {
                    String m = p[0].length() == 1 ? "0" + p[0] : p[0];
                    String dd = p[1].length() == 1 ? "0" + p[1] : p[1];
                    d.date = year + "-" + m + "-" + dd;
                }
                d.code = cnCodeToWmo(j.optInt("fa", 0));
                int fb = j.optInt("fb", -1);   // fb = 夜间天气码
                d.codeNight = fb >= 0 ? cnCodeToWmo(fb) : d.code;
                d.tmax = j.optDouble("fc", 0);
                d.tmin = j.optDouble("fd", 0);
                d.precip = 0;
                d.prob = 0;
                d.windDir = j.optString("fe", "");
                String fg = j.optString("fg", "").replace("<", "").replace("＜", "").trim();
                d.windNote = fg.length() > 0 ? fg : "";
                d.windMax = 0;
                d.uvMax = 0;
                d.past = d.date.compareTo(today) < 0;
                list.add(d);
            }
        } catch (Throwable ignored) { }
        return list;
    }

    /** 中国天气网天气码 → 我们内部统一用的 WMO 码（图标与文案都按 WMO 走） */
    static int cnCodeToWmo(int cn) {
        switch (cn) {
            case 0: return 0;            // 晴
            case 1: return 2;            // 多云
            case 2: return 3;            // 阴
            case 3: return 80;           // 阵雨
            case 4: return 95;           // 雷阵雨
            case 5: return 96;           // 雷阵雨伴冰雹
            case 6: return 68;           // 雨夹雪
            case 7: return 61;           // 小雨
            case 8: return 63;           // 中雨
            case 9: case 10: case 11: case 12: return 65;   // 大雨及以上
            case 13: return 85;          // 阵雪
            case 14: return 71;          // 小雪
            case 15: return 73;          // 中雪
            case 16: case 17: return 75; // 大雪/暴雪
            case 18: return 45;          // 雾
            case 19: return 66;          // 冻雨
            case 20: case 29: case 30: case 31: return 45;  // 沙尘类（图标借雾）
            case 53: return 45;          // 霾
            default: return cn <= 3 ? cn : 3;
        }
    }

    // ───────────────────── 数据源三：和风天气（需 key） ─────────────────────

    static Bundle loadQWeather(Context c, String key) {
        WeatherStore st = WeatherStore.get(c);
        String loc = st.lon() + "," + st.lat();
        Bundle b = new Bundle();
        b.src = "和风天气";

        String nowTxt = httpGet("https://devapi.qweather.com/v7/weather/now?location=" + loc
                + "&key=" + key, null);
        String h24 = httpGet("https://devapi.qweather.com/v7/weather/24h?location=" + loc
                + "&key=" + key, null);
        String d7 = httpGet("https://devapi.qweather.com/v7/weather/7d?location=" + loc
                + "&key=" + key, null);
        String air = httpGet("https://devapi.qweather.com/v7/air/now?location=" + loc
                + "&key=" + key, null);

        b.obs = parseQNow(nowTxt);
        b.hours = parseQHours(h24);
        b.days = parseQDays(d7);
        b.air = parseQAir(air);
        if (!b.days.isEmpty()) b.srcNote = "7 天";
        if (b.err.length() == 0 && !b.hasData()) b.err = "和风无数据（key 或配额问题）";
        return b;
    }

    static Obs parseQNow(String txt) {
        Obs o = new Obs();
        try {
            JSONObject now = new JSONObject(txt).getJSONObject("now");
            o.ok = true;
            o.temp = now.optString("temp", "");
            o.text = now.optString("text", "");
            o.hum = now.optString("humidity", "") + "%";
            o.wind = now.optString("windDir", "");
            o.windScale = now.optString("windScale", "") + "级";
            o.windSpeed = now.optString("windSpeed", "");
            o.press = now.optString("pressure", "");
            o.vis = now.optString("vis", "");
            o.time = now.optString("obsTime", "");
            o.time = o.time.length() >= 16 ? o.time.substring(11, 16) : o.time;
        } catch (Throwable ignored) { }
        return o;
    }

    static List<Hour> parseQHours(String txt) {
        List<Hour> list = new ArrayList<>();
        try {
            JSONArray arr = new JSONObject(txt).getJSONArray("hourly");
            for (int i = 0; i < arr.length(); i++) {
                JSONObject j = arr.getJSONObject(i);
                Hour h = new Hour();
                String t = j.optString("fxTime", "");
                h.time = t.length() >= 16 ? t.substring(0, 13) + ":00" : t;   // 2026-12-16T04:00+08:00
                h.temp = j.optDouble("temp", 0);
                h.feel = j.optDouble("feelsLike", h.temp);
                h.precip = j.optDouble("precip", 0);
                h.prob = j.optDouble("pop", 0);
                h.hum = j.optDouble("humidity", 0);
                h.press = j.optDouble("pressure", 0);
                h.wind = j.optDouble("windSpeed", 0);
                h.windDir = j.optString("windDir", "");
                h.code = qIconToWmo(j.optString("icon", "100"));
                list.add(h);
            }
        } catch (Throwable ignored) { }
        return list;
    }

    static List<Day> parseQDays(String txt) {
        List<Day> list = new ArrayList<>();
        String today = new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
        try {
            JSONArray arr = new JSONObject(txt).getJSONArray("daily");
            for (int i = 0; i < arr.length(); i++) {
                JSONObject j = arr.getJSONObject(i);
                Day d = new Day();
                d.date = j.optString("fxDate", "");
                d.code = qIconToWmo(j.optString("iconDay", "100"));
                d.tmax = j.optDouble("tempMax", 0);
                d.tmin = j.optDouble("tempMin", 0);
                d.precip = j.optDouble("precip", 0);
                d.prob = 0;
                d.sunrise = hhmm(j.optString("sunrise", ""));
                d.sunset = hhmm(j.optString("sunset", ""));
                d.windDir = j.optString("windDirDay", "");
                String qws = j.optString("windScaleDay", "").trim();
                d.windNote = qws.length() > 0 ? qws + "级" : "";
                d.windMax = 0;
                d.uvMax = j.optDouble("uvIndex", 0);
                d.past = d.date.compareTo(today) < 0;
                list.add(d);
            }
        } catch (Throwable ignored) { }
        return list;
    }

    static Air parseQAir(String txt) {
        Air a = new Air();
        try {
            JSONObject now = new JSONObject(txt).getJSONObject("now");
            a.ok = true;
            a.aqi = now.optDouble("aqi", 0);
            a.pm25 = now.optDouble("pm2p5", 0);
            a.pm10 = now.optDouble("pm10", 0);
            a.o3 = now.optDouble("o3", 0);
            a.no2 = now.optDouble("no2", 0);
        } catch (Throwable ignored) { }
        return a;
    }

    /** 和风图标码 → WMO 码 */
    static int qIconToWmo(String icon) {
        int v = 100;
        try { v = Integer.parseInt(icon.trim()); } catch (Throwable ignored) { }
        if (v == 100) return 0;
        if (v == 101 || v == 102 || v == 103) return 2;
        if (v == 104) return 3;
        if (v >= 300 && v <= 304) return 80;
        if (v == 305 || v == 309) return 61;
        if (v == 306 || v == 314) return 63;
        if (v == 307 || v == 315 || v == 316) return 65;
        if (v == 310 || v == 311 || v == 312 || v == 317 || v == 318) return 65;
        if (v == 313) return 66;
        if (v == 308 || v == 319) return 65;
        if (v >= 400 && v <= 403) return 71;
        if (v == 404 || v == 405 || v == 406) return 68;
        if (v == 407 || v == 408) return 85;
        if (v >= 409 && v <= 410) return 75;
        if (v == 499) return 73;
        if (v >= 500 && v <= 502) return 45;
        if (v == 503 || v == 504) return 45;
        if (v == 507 || v == 508) return 45;
        if (v >= 900) return 0;
        return 3;
    }

    // ───────────────────── 缓存序列化 ─────────────────────

    public static String toJson(Bundle b) {
        try {
            JSONObject r = new JSONObject();
            JSONObject o = new JSONObject();
            o.put("ok", b.obs.ok);
            o.put("city", b.obs.city);
            o.put("text", b.obs.text);
            o.put("temp", b.obs.temp);
            o.put("hum", b.obs.hum);
            o.put("wind", b.obs.wind);
            o.put("windScale", b.obs.windScale);
            o.put("windSpeed", b.obs.windSpeed);
            o.put("rain", b.obs.rain);
            o.put("rain24", b.obs.rain24);
            o.put("press", b.obs.press);
            o.put("vis", b.obs.vis);
            o.put("time", b.obs.time);
            o.put("aqi", b.obs.aqi);
            r.put("obs", o);

            JSONArray hs = new JSONArray();
            for (Hour h : b.hours) {
                JSONObject j = new JSONObject();
                j.put("time", h.time);
                j.put("temp", h.temp);
                j.put("feel", h.feel);
                j.put("precip", h.precip);
                j.put("prob", h.prob);
                j.put("hum", h.hum);
                j.put("press", h.press);
                j.put("wind", h.wind);
                j.put("windDir", h.windDir);
                j.put("code", h.code);
                j.put("aqi", h.aqi);
                hs.put(j);
            }
            r.put("hours", hs);

            JSONArray ds = new JSONArray();
            for (Day d : b.days) {
                JSONObject j = new JSONObject();
                j.put("date", d.date);
                j.put("sunrise", d.sunrise);
                j.put("sunset", d.sunset);
                j.put("windDir", d.windDir);
                j.put("windNote", d.windNote);
                j.put("tmax", d.tmax);
                j.put("tmin", d.tmin);
                j.put("precip", d.precip);
                j.put("prob", d.prob);
                j.put("windMax", d.windMax);
                j.put("uvMax", d.uvMax);
                j.put("code", d.code);
                j.put("aqi", d.aqi);
                j.put("past", d.past);
                ds.put(j);
            }
            r.put("days", ds);

            JSONObject a = new JSONObject();
            a.put("ok", b.air.ok);
            a.put("aqi", b.air.aqi);
            a.put("pm25", b.air.pm25);
            a.put("pm10", b.air.pm10);
            a.put("o3", b.air.o3);
            a.put("no2", b.air.no2);
            JSONArray at = new JSONArray();
            for (String s : b.air.hourTime) at.put(s);
            a.put("hourTime", at);
            JSONArray av = new JSONArray();
            for (Double v : b.air.hourAqi) av.put(v);
            a.put("hourAqi", av);
            r.put("air", a);

            r.put("at", b.at);
            r.put("err", b.err);
            r.put("src", b.src);
            r.put("srcNote", b.srcNote);
            return r.toString();
        } catch (Throwable t) {
            return "";
        }
    }

    public static Bundle fromJson(String json) {
        if (json == null || json.length() == 0) return null;
        try {
            JSONObject r = new JSONObject(json);
            Bundle b = new Bundle();
            JSONObject o = r.optJSONObject("obs");
            if (o != null) {
                b.obs.ok = o.optBoolean("ok", false);
                b.obs.city = o.optString("city", "");
                b.obs.text = o.optString("text", "");
                b.obs.temp = o.optString("temp", "");
                b.obs.hum = o.optString("hum", "");
                b.obs.wind = o.optString("wind", "");
                b.obs.windScale = o.optString("windScale", "");
                b.obs.windSpeed = o.optString("windSpeed", "");
                b.obs.rain = o.optString("rain", "");
                b.obs.rain24 = o.optString("rain24", "");
                b.obs.press = o.optString("press", "");
                b.obs.vis = o.optString("vis", "");
                b.obs.time = o.optString("time", "");
                b.obs.aqi = o.optString("aqi", "");
            }
            JSONArray hs = r.optJSONArray("hours");
            if (hs != null) {
                for (int i = 0; i < hs.length(); i++) {
                    JSONObject j = hs.getJSONObject(i);
                    Hour h = new Hour();
                    h.time = j.optString("time", "");
                    h.temp = j.optDouble("temp", 0);
                    h.feel = j.optDouble("feel", 0);
                    h.precip = j.optDouble("precip", 0);
                    h.prob = j.optDouble("prob", 0);
                    h.hum = j.optDouble("hum", 0);
                    h.press = j.optDouble("press", 0);
                    h.wind = j.optDouble("wind", 0);
                    h.windDir = j.optString("windDir", "");
                    h.code = j.optInt("code", 0);
                    h.aqi = j.optInt("aqi", -1);
                    b.hours.add(h);
                }
            }
            JSONArray ds = r.optJSONArray("days");
            if (ds != null) {
                for (int i = 0; i < ds.length(); i++) {
                    JSONObject j = ds.getJSONObject(i);
                    Day d = new Day();
                    d.date = j.optString("date", "");
                    d.sunrise = j.optString("sunrise", "");
                    d.sunset = j.optString("sunset", "");
                    d.windDir = j.optString("windDir", "");
                    d.windNote = j.optString("windNote", "");
                    d.tmax = j.optDouble("tmax", 0);
                    d.tmin = j.optDouble("tmin", 0);
                    d.precip = j.optDouble("precip", 0);
                    d.prob = j.optDouble("prob", 0);
                    d.windMax = j.optDouble("windMax", 0);
                    d.uvMax = j.optDouble("uvMax", 0);
                    d.code = j.optInt("code", 0);
                    d.aqi = j.optInt("aqi", -1);
                    d.past = j.optBoolean("past", false);
                    b.days.add(d);
                }
            }
            JSONObject a = r.optJSONObject("air");
            if (a != null) {
                b.air.ok = a.optBoolean("ok", false);
                b.air.aqi = a.optDouble("aqi", 0);
                b.air.pm25 = a.optDouble("pm25", 0);
                b.air.pm10 = a.optDouble("pm10", 0);
                b.air.o3 = a.optDouble("o3", 0);
                b.air.no2 = a.optDouble("no2", 0);
                JSONArray at = a.optJSONArray("hourTime");
                if (at != null) for (int i = 0; i < at.length(); i++) b.air.hourTime.add(at.optString(i, ""));
                JSONArray av = a.optJSONArray("hourAqi");
                if (av != null) for (int i = 0; i < av.length(); i++) b.air.hourAqi.add(av.optDouble(i, 0));
            }
            b.at = r.optLong("at", System.currentTimeMillis());
            b.err = r.optString("err", "");
            b.src = r.optString("src", "Open-Meteo");
            b.srcNote = r.optString("srcNote", "");
            return b;
        } catch (Throwable t) {
            return null;
        }
    }

    // ───────────────────── 文案 / 图标 / 规则 ─────────────────────

    /** WMO 天气码 → 中文（与电脑端 WmoText 一致） */
    /** 反向：把中文天气词（中国天气网给的实况文字）折成 WMO 码，方便选插画/图标 */
    public static int codeOfText(String t) {
        if (t == null) return -1;
        String s = t.trim();
        if (s.length() == 0) return -1;
        if (s.contains("雷")) return s.contains("冰雹") ? 96 : 95;
        if (s.contains("暴雨")) return 65;
        if (s.contains("大雨")) return 65;
        if (s.contains("中雨")) return 63;
        if (s.contains("小雨") || s.contains("细雨")) return 61;
        if (s.contains("阵雨")) return 80;
        if (s.contains("冻雨")) return 66;
        if (s.contains("大雪")) return 75;
        if (s.contains("中雪")) return 73;
        if (s.contains("小雪") || s.contains("米雪")) return 71;
        if (s.contains("雨")) return 63;      // 中国天气网 40 天日历常只写「雨」，按中雨算
        if (s.contains("雪")) return 71;      // 同理，光写「雪」按小雪算
        if (s.contains("雾") || s.contains("霾")) return 45;
        if (s.contains("阴")) return 3;
        if (s.contains("多云")) return 2;
        if (s.contains("晴")) return 0;
        if (s.contains("沙") || s.contains("尘")) return 3;
        return -1;
    }

    public static String wmoText(int code) {        // 口径对齐主流天气 App（中国气象用「小/中/大」说雨雪强度，不按 WMO 原文直译「强阵雨」）
        if (code == 0) return "晴";
        if (code == 1) return "晴间多云";
        if (code == 2) return "多云";
        if (code == 3) return "阴";
        if (code == 45 || code == 48) return "雾";
        if (code == 51 || code == 53 || code == 55) return "小雨";
        if (code == 56 || code == 57 || code == 66 || code == 67) return "冻雨";
        if (code == 61) return "小雨";
        if (code == 63) return "中雨";
        if (code == 65) return "大雨";
        if (code == 71) return "小雪";
        if (code == 73) return "中雪";
        if (code == 75) return "大雪";
        if (code == 77) return "小雪";
        if (code == 80) return "阵雨";
        if (code == 81) return "中雨";
        if (code == 82) return "大雨";
        if (code == 85) return "小雪";
        if (code == 86) return "大雪";
        if (code == 95) return "雷阵雨";
        if (code == 96 || code == 99) return "雷阵雨伴冰雹";
        return "阴";
    }
    /** 蒲福风级（按 km/h） */
    public static String windScale(double kmh) {
        if (kmh < 1) return "0级";
        if (kmh < 6) return "1级";
        if (kmh < 12) return "2级";
        if (kmh < 20) return "3级";
        if (kmh < 29) return "4级";
        if (kmh < 39) return "5级";
        if (kmh < 50) return "6级";
        if (kmh < 62) return "7级";
        if (kmh < 75) return "8级";
        if (kmh < 89) return "9级";
        return "10级+";
    }

    /** 风向角度 → 中文 */
    public static String dirText(double deg) {
        if (deg < 0) return "";
        String[] names = {"北风", "东北风", "东风", "东南风", "南风", "西南风", "西风", "西北风"};
        int i = (int) Math.round(((deg % 360) / 45.0)) % 8;
        return names[i];
    }

    public static String aqiLevel(double aqi) {
        if (aqi <= 50) return "优";
        if (aqi <= 100) return "良";
        if (aqi <= 150) return "轻度污染";
        if (aqi <= 200) return "中度污染";
        if (aqi <= 300) return "重度污染";
        return "严重污染";
    }

    public static int aqiColor(double aqi) {
        if (aqi <= 50) return 0xFF2E9E5B;
        if (aqi <= 100) return 0xFFA8B400;
        if (aqi <= 150) return 0xFFE08A22;
        if (aqi <= 200) return 0xFFD64545;
        if (aqi <= 300) return 0xFF8E44AD;
        return 0xFF7B241C;
    }

    /** 温度 → 冷暖色（-5℃ 蓝 → 35℃ 红） */
    public static int tempColor(double t) {
        double k = Math.max(0, Math.min(1, (t + 5) / 40.0));
        int r = (int) (60 + k * 195);
        int g = (int) (140 - k * 60);
        int b = (int) (220 - k * 180);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    /** 降水概率 → 蓝色透明柱 */
    public static int probColor(double p) {
        int a = (int) Math.max(0, Math.min(255, 30 + p * 2.0));
        return (a << 24) | 0x4A90D9;
    }

    /** 生活指数：3 列 × 4 行，返回 {emoji, 名称, 结论} × 12 */
    public static String[][] lifeIndex(Obs o, List<Hour> hours, List<Day> days) {
        double t = parseD(o.temp, 20);
        double hum = parseD(stripPct(o.hum), 60);
        double wind = parseD(stripUnit(o.windSpeed), 5);
        double tmax = 30, tmin = 10, uv = 0, rain24 = 0;
        if (days != null && !days.isEmpty()) {
            tmax = days.get(0).tmax;
            tmin = days.get(0).tmin;
            uv = days.get(0).uvMax;
        }
        for (int i = 0; i < Math.min(24, hours.size()); i++) rain24 += hours.get(i).precip;

        String cloth;
        if (t >= 30) cloth = "短袖短裤";
        else if (t >= 25) cloth = "短袖薄衫";
        else if (t >= 20) cloth = "长袖衬衫";
        else if (t >= 15) cloth = "薄外套";
        else if (t >= 10) cloth = "夹克风衣";
        else if (t >= 5) cloth = "厚外套";
        else cloth = "棉衣羽绒";

        String car = rain24 > 5 ? "不宜洗车" : (rain24 > 0.5 ? "较不宜" : "较适宜");
        String fish = (rain24 > 8 || wind > 30) ? "不适宜" : (rain24 > 2 ? "较适宜" : "适宜");
        String road = rain24 > 5 ? "路面湿滑" : (rain24 > 0.5 ? "略湿" : "路况理想");
        String makeup = hum > 80 ? "注意控油" : (hum < 40 ? "重点保湿" : "保湿");
        String travel = (rain24 > 10 || tmax > 36) ? "不适宜" : "很适宜";
        // 空气指数格只显示等级（优/良/轻度污染……）：优先用与空气质量卡一致的 US AQI（今天）
        double airVal = -1;
        if (days != null) {
            for (Day dd : days) {
                if (!dd.past && dd.aqi > 0) { airVal = dd.aqi; break; }
            }
        }
        if (airVal <= 0) {
            try { if (o.aqi != null && o.aqi.trim().length() > 0) airVal = Double.parseDouble(o.aqi.trim()); }
            catch (Exception ignore) { }
        }
        String airq = airVal > 0 ? aqiLevel(airVal) : "优";
        String allergy = (hum > 80 || wind > 25) ? "较易发" : "不易发";
        String heat = tmax > 35 ? "易中暑" : (tmax > 30 ? "较易中暑" : "不易中暑");
        String sport = (rain24 > 3 || tmax >= 35 || t <= 0) ? "不宜运动" : (wind > 30 ? "风力偏大" : "较适宜");
        String cold = t <= 8 ? "易发" : (t <= 15 ? "较易发" : "少发");
        String uvTxt = uv >= 8 ? "很强" : (uv >= 6 ? "强" : (uv >= 3 ? "中等" : "最弱"));

        return new String[][]{
                {"🎣", "钓鱼", fish}, {"🚗", "洗车", car}, {"👕", "穿衣", cloth},
                {"💊", "感冒", cold}, {"💄", "化妆", makeup}, {"🛣", "路况", road},
                {"🏝", "旅游", travel}, {"😷", "空气", airq}, {"🕶", "紫外线", uvTxt},
                {"🌸", "过敏", allergy}, {"🥵", "中暑", heat}, {"🏃", "运动", sport},
        };
    }

    // ───────────────────── 内部工具 ─────────────────────

    private static String nowHourPrefix() {
        return new SimpleDateFormat("yyyy-MM-dd'T'HH", Locale.US).format(new Date());
    }

    private static double num(JSONArray arr, int i) {
        if (arr == null || i < 0 || i >= arr.length()) return 0;
        return arr.optDouble(i, 0);
    }

    static double parseD(String s, double def) {
        try { return Double.parseDouble(s.trim()); } catch (Throwable t) { return def; }
    }

    private static String stripPct(String s) {
        if (s == null) return "";
        return s.replace("%", "").trim();
    }

    private static String stripUnit(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if ((ch >= '0' && ch <= '9') || ch == '.') sb.append(ch);
        }
        return sb.toString();
    }

    private static String hhmm(String iso) {
        if (iso == null) return "";
        int p = iso.indexOf('T');
        if (p >= 0 && iso.length() >= p + 6) return iso.substring(p + 1, p + 6);
        return iso;
    }

    /** 带 Referer/UA 的 GET（中国天气网校验来源），失败返回空串 */
    static String httpGet(String url, String referer) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setConnectTimeout(TIMEOUT);
            conn.setReadTimeout(TIMEOUT);
            conn.setRequestProperty("User-Agent",
                    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36");
            conn.setRequestProperty("Accept", "*/*");
            if (referer != null && referer.length() > 0) conn.setRequestProperty("Referer", referer);
            int code = conn.getResponseCode();
            if (code < 200 || code >= 400) {
                android.util.Log.w("WeatherApi", "HTTP " + code + " " + url);
                return "";
            }
            InputStream in = conn.getInputStream();
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            in.close();
            return new String(bo.toByteArray(), "UTF-8");
        } catch (Throwable t) {
            android.util.Log.w("WeatherApi", "GET 失败 " + url + " : " + t);
            return "";
        } finally {
            if (conn != null) try { conn.disconnect(); } catch (Throwable ignored) { }
        }
    }

    /** 城市搜索兜底（内置表查不到时） */
    public static CityTable.City geoLookup(String name) {
        try {
            String url = "https://geocoding-api.open-meteo.com/v1/search?name="
                    + URLEncoder.encode(name, "UTF-8") + "&count=1&language=zh&format=json";
            String txt = httpGet(url, null);
            if (txt.length() == 0) return null;
            JSONArray arr = new JSONObject(txt).optJSONArray("results");
            if (arr == null || arr.length() == 0) return null;
            JSONObject j = arr.getJSONObject(0);
            String nm = j.optString("name", name);
            double lat = j.optDouble("latitude", 0);
            double lon = j.optDouble("longitude", 0);
            return new CityTable.City(nm, "全市", "", String.valueOf(lat), String.valueOf(lon));
        } catch (Throwable t) {
            return null;
        }
    }
}

