package com.yufan.weather;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 天气页的本地设置与缓存（独立 SharedPreferences，不动 Config.java）。
 *
 * 存：当前城市/区县、城市码与经纬度、收藏城市、上一次抓到的结果 JSON 与时间戳。
 * 冷启动先渲染缓存（标「缓存 · 时间」），后台再刷新。
 */
public final class WeatherStore {

    private static final String SP = "yf_weather";
    private static final String K_CITY = "city";
    private static final String K_AREA = "area";
    private static final String K_CODE = "code";
    private static final String K_LAT = "lat";
    private static final String K_LON = "lon";
    private static final String K_FAVS = "favs";
    private static final String K_CACHE = "cache";
    private static final String K_CACHE_AT = "cache_at";
    private static final String K_LAST_SYNC = "last_sync";

    private static WeatherStore inst;

    private final SharedPreferences sp;

    private WeatherStore(Context c) {
        sp = c.getApplicationContext().getSharedPreferences(SP, Context.MODE_PRIVATE);
    }

    public static synchronized WeatherStore get(Context c) {
        if (inst == null) inst = new WeatherStore(c);
        return inst;
    }

    // ───────── 当前城市 ─────────

    public String city() { return sp.getString(K_CITY, "韶关"); }
    public String area() { return sp.getString(K_AREA, "全市"); }
    public String code() { return sp.getString(K_CODE, "101280201"); }
    public String lat() { return sp.getString(K_LAT, "24.80"); }
    public String lon() { return sp.getString(K_LON, "113.59"); }

    public String label() {
        String a = area();
        return "全市".equals(a) ? city() : city() + " · " + a;
    }

    /** 设当前城市（自动纠正城市码与经纬度，防止旧配置跑偏） */
    public void setCity(CityTable.City c) {
        if (c == null) return;
        sp.edit().putString(K_CITY, c.name)
                .putString(K_AREA, c.area)
                .putString(K_CODE, c.code)
                .putString(K_LAT, c.lat)
                .putString(K_LON, c.lon)
                .apply();
    }

    /** 按名字或区县名切换（找不到返回 false） */
    public boolean setCityByName(String name) {
        CityTable.City c = CityTable.findFuzzy(name);
        if (c == null) return false;
        setCity(c);
        return true;
    }

    /** 定位得到的展示名（如「浈江区风度路」）；手动选城市时清空 */
    public void setLocName(String name) {
        sp.edit().putString("loc_name", name == null ? "" : name).apply();
    }

    public String locName() { return sp.getString("loc_name", ""); }

    // ───────── 收藏 ─────────

    public List<String> favs() {
        Set<String> s = sp.getStringSet(K_FAVS, null);
        if (s == null || s.isEmpty()) {
            // 第一次用：把默认两条（韶关、广州）真正落盘，免得点一次「收藏」把默认项挤掉
            Set<String> def = new LinkedHashSet<>();
            def.add("韶关|全市");
            def.add("广州|全市");
            sp.edit().putStringSet(K_FAVS, def).apply();
            s = def;
        }
        List<String> list = new ArrayList<>(s);
        java.util.Collections.sort(list);
        return list;
    }

    public void toggleFav(String key) {
        Set<String> s = new LinkedHashSet<>(sp.getStringSet(K_FAVS, new LinkedHashSet<String>()));
        if (s.contains(key)) s.remove(key); else s.add(key);
        sp.edit().putStringSet(K_FAVS, s).apply();
    }

    public boolean isFav(String key) {
        Set<String> s = sp.getStringSet(K_FAVS, null);
        return s != null && s.contains(key);
    }

    // ───────── 缓存 ─────────

    public void saveCache(String json) {
        sp.edit().putString(K_CACHE, json).putLong(K_CACHE_AT, System.currentTimeMillis()).apply();
    }

    public String cache() { return sp.getString(K_CACHE, ""); }
    public long cacheAt() { return sp.getLong(K_CACHE_AT, 0L); }

    public void markSync() { sp.edit().putLong(K_LAST_SYNC, System.currentTimeMillis()).apply(); }
    public long lastSync() { return sp.getLong(K_LAST_SYNC, 0L); }
}
