package com.rez.rdm;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** Download record model + JSON persistence + app settings (SharedPreferences). */
public class Store {

    public static class Dl {
        public long id;
        public String url = "";
        public String name = "file";
        public long size = -1;          // -1 = unknown
        public int parts = 4;
        public boolean ranges = false;
        public String status = "QUEUED"; // QUEUED, DOWNLOADING, PAUSED, DONE, ERROR
        public String category = "دیگر";
        public String error = "";
        public int attempts = 0;
        public long createdAt = 0;

        public JSONObject toJson() throws Exception {
            JSONObject o = new JSONObject();
            o.put("id", id); o.put("url", url); o.put("name", name);
            o.put("size", size); o.put("parts", parts); o.put("ranges", ranges);
            o.put("status", status); o.put("category", category);
            o.put("error", error); o.put("attempts", attempts); o.put("createdAt", createdAt);
            return o;
        }
        public static Dl fromJson(JSONObject o) throws Exception {
            Dl d = new Dl();
            d.id = o.optLong("id"); d.url = o.optString("url"); d.name = o.optString("name", "file");
            d.size = o.optLong("size", -1); d.parts = o.optInt("parts", 4);
            d.ranges = o.optBoolean("ranges"); d.status = o.optString("status", "PAUSED");
            d.category = o.optString("category", "دیگر"); d.error = o.optString("error", "");
            d.attempts = o.optInt("attempts"); d.createdAt = o.optLong("createdAt");
            return d;
        }
    }

    public static synchronized List<Dl> load(Context c) {
        List<Dl> out = new ArrayList<>();
        try {
            File f = new File(c.getFilesDir(), "downloads.json");
            if (!f.exists()) return out;
            byte[] b = new byte[(int) f.length()];
            FileInputStream in = new FileInputStream(f);
            int r = 0; while (r < b.length) { int n = in.read(b, r, b.length - r); if (n < 0) break; r += n; }
            in.close();
            JSONArray a = new JSONArray(new String(b, StandardCharsets.UTF_8));
            for (int i = 0; i < a.length(); i++) {
                Dl d = Dl.fromJson(a.getJSONObject(i));
                if ("DOWNLOADING".equals(d.status)) d.status = "PAUSED"; // safe state after restart
                out.add(d);
            }
        } catch (Exception ignored) { }
        return out;
    }

    public static synchronized void save(Context c, List<Dl> list) {
        try {
            JSONArray a = new JSONArray();
            for (Dl d : list) a.put(d.toJson());
            File f = new File(c.getFilesDir(), "downloads.json");
            FileOutputStream out = new FileOutputStream(f);
            out.write(a.toString().getBytes(StandardCharsets.UTF_8));
            out.close();
        } catch (Exception ignored) { }
    }

    public static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("rdm_settings", Context.MODE_PRIVATE);
    }
    public static int getParts(Context c)      { return prefs(c).getInt("parts", 4); }
    public static int getMaxSimul(Context c)   { return prefs(c).getInt("maxSimul", 3); }
    public static int getSpeedLimit(Context c) { return prefs(c).getInt("speedLimit", 0); } // KB/s, 0=unlimited
    public static int getMaxRetry(Context c)   { return prefs(c).getInt("maxRetry", 3); }
    public static boolean getNotify(Context c) { return prefs(c).getBoolean("notifyDone", true); }
    public static boolean getVibrate(Context c){ return prefs(c).getBoolean("vibrateDone", true); }

    public static String categoryOf(String name) {
        String n = name.toLowerCase();
        if (n.matches(".*\\.(mp4|mkv|avi|mov|webm|3gp|m4v)$")) return "ویدیو";
        if (n.matches(".*\\.(mp3|wav|ogg|flac|m4a|aac|opus)$")) return "موسیقی";
        if (n.matches(".*\\.(zip|rar|7z|tar|gz|bz2|xz)$")) return "فشرده";
        if (n.matches(".*\\.(pdf|doc|docx|txt|xls|xlsx|ppt|pptx|epub)$")) return "سند";
        if (n.matches(".*\\.(apk|exe|msi|dmg|deb)$")) return "برنامه";
        return "دیگر";
    }

    public static String fmtSize(long b) {
        if (b < 0) return "نامشخص";
        if (b < 1024) return b + " B";
        double v = b; String[] u = {"KB", "MB", "GB", "TB"}; int i = -1;
        while (v >= 1024 && i < u.length - 1) { v /= 1024; i++; }
        return String.format(java.util.Locale.US, "%.1f %s", v, u[Math.max(i, 0)]);
    }
    public static String fmtSpeed(double bps) {
        if (bps <= 0) return "0 KB/s";
        if (bps < 1024 * 1024) return String.format(java.util.Locale.US, "%.0f KB/s", bps / 1024);
        return String.format(java.util.Locale.US, "%.1f MB/s", bps / (1024 * 1024));
    }
    public static String fmtEta(long sec) {
        if (sec < 0 || sec > 24 * 3600) return "—";
        if (sec < 60) return sec + " ثانیه";
        if (sec < 3600) return (sec / 60) + " دقیقه";
        return (sec / 3600) + " ساعت و " + ((sec % 3600) / 60) + " دقیقه";
    }
}
