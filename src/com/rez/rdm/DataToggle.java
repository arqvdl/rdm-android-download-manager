package com.rez.rdm;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.os.Build;
import android.provider.Settings;
import android.telephony.TelephonyManager;
import java.io.DataOutputStream;
import java.lang.reflect.Method;

/**
 * Layered mobile-data toggle — every layer is VERIFIED against the real phone
 * state (TelephonyManager.isDataEnabled) before success is claimed:
 *  1) Shizuku user service (shell uid): `svc data enable|disable`,
 *     fallback `cmd phone data enable|disable` — the real non-root route.
 *  2) root: `svc data enable/disable` via su.
 *  3) reflection: TelephonyManager.setDataEnabled / ConnectivityManager.setMobileDataEnabled
 *     (older Android / privileged installs).
 *  4) WRITE_SECURE_SETTINGS: Settings.Global "mobile_data" (+ dual-SIM keys).
 *  5) fallback: high-priority notification + Internet panel (one user tap).
 * Never throws. Must be called from a background thread.
 */
public class DataToggle {
    public static final String CHANNEL = "rdm_data";

    /** Real data state: TRUE / FALSE, or null when it cannot be read (no READ_PHONE_STATE). */
    public static Boolean readDataEnabled(Context c) {
        try {
            TelephonyManager tm = (TelephonyManager) c.getSystemService(Context.TELEPHONY_SERVICE);
            if (tm == null) return null;
            return tm.isDataEnabled();
        } catch (Throwable t) {
            return null;
        }
    }

    public static String dataStateFa(Context c) {
        Boolean b = readDataEnabled(c);
        if (b == null) return "نامشخص (مجوز خواندن وضعیت تلفن لازم است)";
        return b ? "روشن" : "خاموش";
    }

    /** Poll the real state for up to ~2.5s. TRUE = reached target, FALSE = definitely not, null = unreadable. */
    private static Boolean verifyWait(Context c, boolean target) {
        Boolean last = null;
        for (int i = 0; i < 9; i++) {
            Boolean b = readDataEnabled(c);
            if (b != null) {
                last = b;
                if (b == target) return Boolean.TRUE;
            }
            try { Thread.sleep(300); } catch (InterruptedException e) { break; }
        }
        return last == null ? null : Boolean.FALSE;
    }

    public static String toggle(Context c, boolean enable) {
        String verb = enable ? "روشن" : "خاموش";
        StringBuilder notes = new StringBuilder();

        // ---------- Layer 1: Shizuku ----------
        int st = ShizukuHelper.state(c);
        if (st == ShizukuHelper.ST_READY) {
            if (ShizukuHelper.svcData(c, enable)) {
                Boolean v = verifyWait(c, enable);
                if (v == Boolean.TRUE) {
                    // Arm the secure-settings fallback for future runs (best effort).
                    try { ShizukuHelper.grantSecureSettings(c); } catch (Throwable ignored) { }
                    return "دیتا " + verb + " شد — Shizuku ✓ تأیید شد";
                } else if (v == null) {
                    return "دستور Shizuku اجرا شد ولی خواندن وضعیت دیتا ممکن نشد — مجوز «وضعیت تلفن» را از تنظیمات بده تا تأیید واقعی انجام شود";
                }
                notes.append("Shizuku: دستور اجرا شد ولی وضعیت عوض نشد. ");
            } else {
                notes.append("Shizuku: ").append(ShizukuHelper.lastError).append(". ");
            }
        } else {
            notes.append("Shizuku آماده نیست (").append(ShizukuHelper.stateFa(st)).append("). ");
        }

        // ---------- Layer 2: root ----------
        try {
            if (runSu(enable ? "svc data enable" : "svc data disable")) {
                Boolean v = verifyWait(c, enable);
                if (v == Boolean.TRUE) return "دیتا با دسترسی روت " + verb + " شد ✓ تأیید شد";
                if (v == null) return "دیتا با دسترسی روت " + verb + " شد (تأیید وضعیت ممکن نشد)";
                notes.append("روت: دستور اجرا شد ولی وضعیت عوض نشد. ");
            }
        } catch (Throwable ignored) { }

        // ---------- Layer 3: reflection ----------
        if (tryReflection(c, enable)) {
            Boolean v = verifyWait(c, enable);
            if (v == Boolean.TRUE) return "دیتا " + verb + " شد (متد داخلی سیستم) ✓ تأیید شد";
            if (v == null) return "دیتا " + verb + " شد (متد داخلی سیستم — تأیید وضعیت ممکن نشد)";
            notes.append("متد داخلی: اجرا شد ولی وضعیت عوض نشد. ");
        }

        // ---------- Layer 4: WRITE_SECURE_SETTINGS ----------
        if (c.checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS")
                == PackageManager.PERMISSION_GRANTED) {
            try {
                Settings.Global.putInt(c.getContentResolver(), "mobile_data", enable ? 1 : 0);
                try { Settings.Global.putInt(c.getContentResolver(), "mobile_data1", enable ? 1 : 0); } catch (Throwable ignored) { }
                try { Settings.Global.putInt(c.getContentResolver(), "mobile_data0", enable ? 1 : 0); } catch (Throwable ignored) { }
                Boolean v = verifyWait(c, enable);
                if (v == Boolean.TRUE) return "دیتا " + verb + " شد (تنظیمات امن سیستم) ✓ تأیید شد";
                notes.append("تنظیمات امن: نوشته شد ولی وضعیت عوض نشد. ");
            } catch (Throwable t) {
                notes.append("تنظیمات امن: ").append(t.getMessage()).append(". ");
            }
        }

        // ---------- Layer 5: panel ----------
        postPanelNotification(c, enable);
        try {
            Intent p = panelIntent();
            p.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            c.startActivity(p);
        } catch (Throwable ignored) { }
        String n = notes.toString().trim();
        return "نشد — اجرای مستقیم ممکن نشد" + (n.isEmpty() ? "" : " (" + n + ")")
                + " — پنل اینترنت باز شد؛ با یک لمس دیتا را " + verb + " کن";
    }

    private static boolean tryReflection(Context c, boolean enable) {
        try {
            TelephonyManager tm = (TelephonyManager) c.getSystemService(Context.TELEPHONY_SERVICE);
            if (tm != null) {
                try {
                    Method m = tm.getClass().getMethod("setDataEnabled", boolean.class);
                    m.invoke(tm, enable);
                    return true;
                } catch (Throwable ignored) { }
                try {
                    Method m = tm.getClass().getMethod("setDataEnabled", int.class, boolean.class);
                    m.invoke(tm, 0, enable);
                    return true;
                } catch (Throwable ignored) { }
            }
            ConnectivityManager cm = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm != null) {
                Method m = cm.getClass().getMethod("setMobileDataEnabled", boolean.class);
                m.setAccessible(true);
                m.invoke(cm, enable);
                return true;
            }
        } catch (Throwable ignored) { }
        return false;
    }

    private static Intent panelIntent() {
        if (Build.VERSION.SDK_INT >= 29) {
            return new Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY);
        }
        return new Intent(Settings.ACTION_DATA_ROAMING_SETTINGS);
    }

    private static void postPanelNotification(Context c, boolean enable) {
        try {
            NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            if (Build.VERSION.SDK_INT >= 26) {
                NotificationChannel ch = new NotificationChannel(CHANNEL, "زمان‌بندی دیتا",
                        NotificationManager.IMPORTANCE_HIGH);
                nm.createNotificationChannel(ch);
            }
            Intent p = panelIntent();
            PendingIntent pi = PendingIntent.getActivity(c, enable ? 77 : 78, p,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            Notification n = new Notification.Builder(c, CHANNEL)
                    .setSmallIcon(android.R.drawable.stat_sys_download_done)
                    .setContentTitle(enable ? "RDM: زمان روشن شدن دیتا" : "RDM: زمان خاموش شدن دیتا")
                    .setContentText(enable ? "برای روشن کردن دیتای سیم‌کارت لمس کنید" : "برای خاموش کردن دیتای سیم‌کارت لمس کنید")
                    .setContentIntent(pi)
                    .setAutoCancel(true)
                    .build();
            nm.notify(enable ? 7001 : 7002, n);
        } catch (Throwable ignored) { }
    }

    private static boolean runSu(String cmd) {
        Process p = null;
        try {
            p = Runtime.getRuntime().exec("su");
            DataOutputStream os = new DataOutputStream(p.getOutputStream());
            os.writeBytes(cmd + "\n");
            os.writeBytes("exit\n");
            os.flush();
            os.close();
            final Process fp = p;
            Thread waiter = new Thread(new Runnable() {
                public void run() { try { fp.waitFor(); } catch (Exception ignored) { } }
            });
            waiter.start();
            waiter.join(3000);
            if (waiter.isAlive()) { p.destroy(); return false; }
            return p.exitValue() == 0;
        } catch (Throwable e) {
            return false;
        } finally {
            if (p != null) try { p.destroy(); } catch (Throwable ignored) { }
        }
    }
}
