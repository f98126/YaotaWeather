package com.yufan.weather;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.Address;
import android.location.Geocoder;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.Looper;

import org.json.JSONObject;

import java.util.List;
import java.util.Locale;

/**
 * 天气页「定位」。
 *
 * 拿到的是真实所在地（手机上就是所在酒店 / 小区级别的坐标），流程：
 *   1) 系统定位：先取 30 分钟内的 lastKnown（GPS / 网络 / 被动），没有就 requestSingleUpdate(网络) 等 8 秒
 *   2) 逆地理：android.location.Geocoder（中文本地化）→ 市 / 区县 / 街道门牌
 *   3) 兜底：无定位权限或无定位结果时走 IP 定位（ip-api），拿到经纬度后再逆地理
 *   4) 落到城市表：CityTable.nearest(lat, lon) 给最近市县 + 中国天气网城市码，保证实况卡有数据
 *
 * 全部阻塞操作都在工作线程，回调回主线程。
 */
public final class LocationHelper {

    public static final int REQ_CODE = 2001;

    public static class Loc {
        public double lat, lon;
        public String city = "";       // 韶关市
        public String district = "";   // 浈江区
        public String street = "";     // 风度路 / 华美达广场酒店
        public String source = "";     // GPS / 网络 / IP
        public String err = "";
        public CityTable.City city0;   // 匹配到的城市表条目

        /** 顶部标题：优先「区 + 街道」，退化到「区」「市」 */
        public String title() {
            if (street != null && street.length() > 0) {
                String head = (district == null || district.length() == 0) ? city : district + street;
                if (district != null && district.length() > 0 && street.startsWith(district)) head = street;
                return head;
            }
            if (district != null && district.length() > 0) return district;
            if (city != null && city.length() > 0) return city;
            return "";
        }

        public boolean ok() { return lat != 0 || lon != 0; }
    }

    public interface Cb {
        void onDone(Loc loc);
    }

    private LocationHelper() { }

    public static boolean hasPermission(Context c) {
        return c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                || c.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    /** 后台线程调用；cb 回主线程 */
    public static void locate(Context ctx, Cb cb) {
        final Context app = ctx.getApplicationContext();
        new Thread(() -> {
            Loc loc = new Loc();
            try {
                if (hasPermission(app)) {
                    Location l = bestLastKnown(app);
                    if (l == null) l = requestSingle(app);
                    if (l != null) {
                        loc.lat = l.getLatitude();
                        loc.lon = l.getLongitude();
                        loc.source = "GPS".equals(l.getProvider()) ? "GPS" : "网络";
                    }
                }
                if (!loc.ok()) {
                    Loc ip = byIp();
                    if (ip != null) { loc.lat = ip.lat; loc.lon = ip.lon; loc.source = "IP"; }
                }
                if (loc.ok()) {
                    reverse(app, loc);
                    double[] km = new double[1];
                    CityTable.City c = CityTable.nearest(loc.lat, loc.lon, km);
                    if (c != null && km[0] < 300) {
                        loc.city0 = c;
                        if (loc.district.length() == 0) loc.district = c.area.equals("全市") ? "" : c.area;
                        if (loc.city.length() == 0) loc.city = c.name;
                    }
                } else {
                    loc.err = hasPermission(app) ? "定位失败，可手动选城市" : "未授权定位";
                }
            } catch (Throwable t) {
                loc.err = "定位异常：" + t.getClass().getSimpleName();
            }
            final Loc out = loc;
            new android.os.Handler(Looper.getMainLooper()).post(() -> {
                try { cb.onDone(out); } catch (Throwable ignored) { }
            });
        }, "wx-locate").start();
    }

    // ───────── 系统定位 ─────────

    private static Location bestLastKnown(Context c) {
        try {
            LocationManager lm = (LocationManager) c.getSystemService(Context.LOCATION_SERVICE);
            if (lm == null) return null;
            Location best = null;
            for (String p : new String[]{LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER}) {
                try {
                    if (!lm.isProviderEnabled(p)) continue;
                    Location l = lm.getLastKnownLocation(p);
                    if (l == null) continue;
                    if (System.currentTimeMillis() - l.getTime() > 30L * 60 * 1000) continue;
                    if (best == null || l.getTime() > best.getTime()) best = l;
                } catch (Throwable ignored) { }
            }
            return best;
        } catch (Throwable t) {
            return null;
        }
    }

    /** 单次定位（阻塞最多 9 秒） */
    private static Location requestSingle(Context c) {
        final Object lock = new Object();
        final Location[] out = new Location[1];
        final LocationManager lm = (LocationManager) c.getSystemService(Context.LOCATION_SERVICE);
        if (lm == null) return null;
        LocationListener lis = new LocationListener() {
            @Override public void onLocationChanged(Location location) {
                synchronized (lock) { out[0] = location; lock.notifyAll(); }
            }
            @Override public void onStatusChanged(String provider, int status, Bundle extras) { }
            @Override public void onProviderEnabled(String provider) { }
            @Override public void onProviderDisabled(String provider) { }
        };
        Looper looper = Looper.getMainLooper();
        try {
            if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER))
                lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 0, 0, lis, looper);
            if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER))
                lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 0, 0, lis, looper);
        } catch (Throwable t) {
            return null;
        }
        synchronized (lock) {
            long end = System.currentTimeMillis() + 9000;
            while (out[0] == null) {
                long left = end - System.currentTimeMillis();
                if (left <= 0) break;
                try { lock.wait(left); } catch (InterruptedException ignored) { break; }
            }
        }
        try { lm.removeUpdates(lis); } catch (Throwable ignored) { }
        return out[0];
    }

    /** IP 定位兜底（不带权限也能落到城市） */
    private static Loc byIp() {
        try {
            String txt = WeatherApi.httpGet("http://ip-api.com/json/?lang=zh-CN&fields=status,city,lat,lon", null);
            if (txt.length() == 0) return null;
            JSONObject j = new JSONObject(txt);
            if (!"success".equals(j.optString("status", ""))) return null;
            Loc l = new Loc();
            l.lat = j.optDouble("lat", 0);
            l.lon = j.optDouble("lon", 0);
            l.source = "IP";
            return l;
        } catch (Throwable t) {
            return null;
        }
    }

    // ───────── 逆地理 ─────────

    private static void reverse(Context c, Loc loc) {
        try {
            Geocoder g = new Geocoder(c, Locale.CHINA);
            if (!Geocoder.isPresent()) return;
            List<Address> list = g.getFromLocation(loc.lat, loc.lon, 1);
            if (list == null || list.isEmpty()) return;
            Address a = list.get(0);
            loc.city = nz(a.getLocality(), nz(a.getAdminArea(), ""));
            loc.district = nz(a.getSubLocality(), nz(a.getSubAdminArea(), ""));
            String street = nz(a.getThoroughfare(), "");
            String num = nz(a.getSubThoroughfare(), "");
            String feature = nz(a.getFeatureName(), "");
            String s = street;
            if (s.length() == 0) s = feature;
            else if (feature.length() > 0 && !s.contains(feature)) s = s + feature;
            if (num.length() > 0 && !s.contains(num)) s = s + num;
            loc.street = s;
        } catch (Throwable ignored) { }
    }

    private static String nz(String s, String def) {
        return (s == null || s.trim().length() == 0) ? def : s.trim();
    }
}
