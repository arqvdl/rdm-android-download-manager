package com.rez.rdm;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Data-schedule state, exact-alarm arming and the in-app event log. */
public class Sched {
    public static final String ACTION_ON  = "com.rez.rdm.SCHED_ON";
    public static final String ACTION_OFF = "com.rez.rdm.SCHED_OFF";
    private static final int RC_ON = 1001, RC_OFF = 1002;

    // UI order: Saturday..Friday -> Calendar.DAY_OF_WEEK values
    public static final int[] DOW_ORDER = {Calendar.SATURDAY, Calendar.SUNDAY, Calendar.MONDAY,
            Calendar.TUESDAY, Calendar.WEDNESDAY, Calendar.THURSDAY, Calendar.FRIDAY};
    public static final String[] DOW_NAMES = {"شنبه", "یکشنبه", "دوشنبه", "سه‌شنبه", "چهارشنبه", "پنجشنبه", "جمعه"};

    public static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("rdm_sched", Context.MODE_PRIVATE);
    }
    public static boolean enabled(Context c) { return prefs(c).getBoolean("enabled", false); }
    public static int onH(Context c)  { return prefs(c).getInt("onH", 1); }
    public static int onM(Context c)  { return prefs(c).getInt("onM", 0); }
    public static int offH(Context c) { return prefs(c).getInt("offH", 7); }
    public static int offM(Context c) { return prefs(c).getInt("offM", 0); }
    /** bit (dow-1) set = active that day; default all days. */
    public static int daysMask(Context c) { return prefs(c).getInt("daysMask", 0x7F); }
    public static long nextOn(Context c)  { return prefs(c).getLong("nextOn", 0); }
    public static long nextOff(Context c) { return prefs(c).getLong("nextOff", 0); }

    public static long computeNext(int h, int m, int mask, long fromMillis) {
        Calendar base = Calendar.getInstance();
        base.setTimeInMillis(fromMillis);
        for (int i = 0; i < 9; i++) {
            Calendar cand = (Calendar) base.clone();
            cand.add(Calendar.DAY_OF_YEAR, i);
            cand.set(Calendar.HOUR_OF_DAY, h);
            cand.set(Calendar.MINUTE, m);
            cand.set(Calendar.SECOND, 0);
            cand.set(Calendar.MILLISECOND, 0);
            if (cand.getTimeInMillis() <= fromMillis) continue;
            int dow = cand.get(Calendar.DAY_OF_WEEK);
            if ((mask & (1 << (dow - 1))) != 0) return cand.getTimeInMillis();
        }
        return 0;
    }

    private static PendingIntent pi(Context c, String action, int rc) {
        Intent i = new Intent(c, ScheduleReceiver.class).setAction(action);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
        return PendingIntent.getBroadcast(c, rc, i, flags);
    }

    /** (Re)arm both alarms. Returns a human status string (Persian). */
    public static synchronized String arm(Context c) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return "AlarmManager در دسترس نیست";
        am.cancel(pi(c, ACTION_ON, RC_ON));
        am.cancel(pi(c, ACTION_OFF, RC_OFF));
        if (!enabled(c)) {
            prefs(c).edit().putLong("nextOn", 0).putLong("nextOff", 0).apply();
            return "زمان‌بندی غیرفعال است";
        }
        long now = System.currentTimeMillis();
        int mask = daysMask(c);
        long nOn = computeNext(onH(c), onM(c), mask, now);
        long nOff = computeNext(offH(c), offM(c), mask, now);
        prefs(c).edit().putLong("nextOn", nOn).putLong("nextOff", nOff).apply();
        boolean exact = true;
        if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms()) exact = false;
        try {
            if (exact) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nOn, pi(c, ACTION_ON, RC_ON));
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nOff, pi(c, ACTION_OFF, RC_OFF));
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nOn, pi(c, ACTION_ON, RC_ON));
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nOff, pi(c, ACTION_OFF, RC_OFF));
            }
        } catch (SecurityException e) {
            try {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nOn, pi(c, ACTION_ON, RC_ON));
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nOff, pi(c, ACTION_OFF, RC_OFF));
                exact = false;
            } catch (Exception e2) {
                return "ثبت هشدار ناموفق بود: " + e2.getMessage();
            }
        }
        return exact ? "فعال و دقیق (Exact Alarm)" : "فعال — برای دقت دقیقه‌ای، مجوز «هشدار دقیق» را بدهید";
    }

    // ---------- event log (last ~20 shown) ----------
    public static synchronized void log(Context c, String msg) {
        try {
            String line = new SimpleDateFormat("MM-dd HH:mm", Locale.US).format(new Date())
                    + " — " + msg + "\n";
            File f = new File(c.getFilesDir(), "events.log");
            String old = "";
            if (f.exists()) {
                byte[] b = new byte[(int) Math.min(f.length(), 20000)];
                FileInputStream in = new FileInputStream(f);
                int r = 0; while (r < b.length) { int n = in.read(b, r, b.length - r); if (n < 0) break; r += n; }
                in.close();
                old = new String(b, StandardCharsets.UTF_8);
            }
            String all = old + line;
            String[] lines = all.split("\n");
            StringBuilder sb = new StringBuilder();
            int start = Math.max(0, lines.length - 60);
            for (int i = start; i < lines.length; i++) if (!lines[i].isEmpty()) sb.append(lines[i]).append("\n");
            FileOutputStream out = new FileOutputStream(f);
            out.write(sb.toString().getBytes(StandardCharsets.UTF_8));
            out.close();
        } catch (Exception ignored) { }
    }

    public static synchronized List<String> readLog(Context c) {
        List<String> out = new ArrayList<>();
        try {
            File f = new File(c.getFilesDir(), "events.log");
            if (!f.exists()) return out;
            byte[] b = new byte[(int) f.length()];
            FileInputStream in = new FileInputStream(f);
            int r = 0; while (r < b.length) { int n = in.read(b, r, b.length - r); if (n < 0) break; r += n; }
            in.close();
            String[] lines = new String(b, StandardCharsets.UTF_8).split("\n");
            for (int i = lines.length - 1; i >= 0 && out.size() < 20; i--)
                if (!lines[i].trim().isEmpty()) out.add(lines[i]);
        } catch (Exception ignored) { }
        return out;
    }

    public static String fmtTime(long ms) {
        if (ms <= 0) return "—";
        return new SimpleDateFormat("EEEE HH:mm", new Locale("fa")).format(new Date(ms));
    }
    public static String fmtCountdown(long ms) {
        if (ms <= 0) return "—";
        long s = Math.max(0, (ms - System.currentTimeMillis()) / 1000);
        long h = s / 3600, m = (s % 3600) / 60, ss = s % 60;
        return String.format(Locale.US, "%02d:%02d:%02d", h, m, ss);
    }
}
