package com.rez.rdm;

import android.content.ComponentName;
import android.content.Context;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.os.IBinder;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import rikka.shizuku.Shizuku;

/**
 * Client side of the Shizuku integration.
 * States (shown verbatim in the UI):
 *   ST_NOT_INSTALLED — Shizuku app not present
 *   ST_NOT_RUNNING   — installed, but its server is not started
 *   ST_NO_PERMISSION — server running, RDM not granted access yet
 *   ST_READY         — binder alive + permission granted: privileged exec works
 * Every call is wrapped so a missing/dead Shizuku can never crash the app.
 */
public class ShizukuHelper {
    public static final int ST_NOT_INSTALLED = 0;
    public static final int ST_NOT_RUNNING   = 1;
    public static final int ST_NO_PERMISSION = 2;
    public static final int ST_READY         = 3;
    public static final String SHIZUKU_PKG = "moe.shizuku.privileged.api";

    public static volatile String lastError = "";

    private static IPrivService service;
    private static CountDownLatch latch;
    private static boolean binding = false;

    private static final ServiceConnection CONN = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder binder) {
            if (binder != null && binder.pingBinder()) {
                service = IPrivService.Stub.asInterface(binder);
            } else {
                service = null;
            }
            binding = false;
            CountDownLatch l = latch;
            if (l != null) l.countDown();
        }
        @Override
        public void onServiceDisconnected(ComponentName name) {
            service = null;
            binding = false;
            CountDownLatch l = latch;
            if (l != null) l.countDown();
        }
    };

    public static boolean isInstalled(Context c) {
        try {
            c.getPackageManager().getPackageInfo(SHIZUKU_PKG, 0);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    public static int state(Context c) {
        try {
            if (!isInstalled(c)) return ST_NOT_INSTALLED;
            boolean alive = false;
            try { alive = Shizuku.pingBinder(); } catch (Throwable t) { alive = false; }
            if (!alive) return ST_NOT_RUNNING;
            try {
                return Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
                        ? ST_READY : ST_NO_PERMISSION;
            } catch (Throwable t) {
                return ST_NOT_RUNNING;
            }
        } catch (Throwable t) {
            return ST_NOT_RUNNING;
        }
    }

    public static String stateFa(int st) {
        switch (st) {
            case ST_NOT_INSTALLED: return "Shizuku نصب نیست";
            case ST_NOT_RUNNING:   return "Shizuku نصب است ولی اجرا نشده است";
            case ST_NO_PERMISSION: return "Shizuku در حال اجراست ولی به RDM دسترسی نداده‌ای";
            case ST_READY:         return "Shizuku آماده است ✓";
            default:               return "نامشخص";
        }
    }

    /** Next single action the user must take, in plain Persian. */
    public static String nextStepFa(int st) {
        switch (st) {
            case ST_NOT_INSTALLED: return "اول Shizuku را نصب کن (دکمه پایین).";
            case ST_NOT_RUNNING:   return "Shizuku را باز کن و با «اشکال‌زدایی بی‌سیم» اجراش کن (مرحله‌های راهنما پایین همین صفحه).";
            case ST_NO_PERMISSION: return "دکمه «دادن دسترسی به RDM» را بزن و در پنجره Shizuku تأیید کن.";
            case ST_READY:         return "همه‌چیز آماده است؛ دکمه‌های تست دیتا کار می‌کنند.";
            default:               return "";
        }
    }

    /** Wait (poll) until the Shizuku binder has been delivered to this process. */
    private static boolean awaitBinder(long timeoutMs) {
        long end = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < end) {
            try { if (Shizuku.pingBinder()) return true; } catch (Throwable ignored) { }
            try { Thread.sleep(150); } catch (InterruptedException e) { return false; }
        }
        try { return Shizuku.pingBinder(); } catch (Throwable t) { return false; }
    }

    private static synchronized IPrivService ensureService(Context c, long timeoutMs) {
        try {
            if (service != null) {
                try {
                    if (service.asBinder().pingBinder()) return service;
                } catch (Throwable t) { service = null; }
            }
            if (!awaitBinder(3000)) { lastError = "بایندر Shizuku نرسید"; return null; }
            if (!binding) {
                latch = new CountDownLatch(1);
                binding = true;
                Shizuku.UserServiceArgs args = new Shizuku.UserServiceArgs(
                        new ComponentName(c.getPackageName(), PrivService.class.getName()))
                        .daemon(false)
                        .processNameSuffix("priv")
                        .debuggable(false)
                        .version(2);
                Shizuku.bindUserService(args, CONN);
            }
            CountDownLatch l = latch;
            if (l != null) l.await(timeoutMs, TimeUnit.MILLISECONDS);
            if (service == null) lastError = "سرویس ممتاز Shizuku وصل نشد";
            return service;
        } catch (Throwable t) {
            binding = false;
            lastError = t.getClass().getSimpleName() + ": " + t.getMessage();
            return null;
        }
    }

    /**
     * Run a shell command as the shell user via the Shizuku user service.
     * Returns "<exitCode>\n<output>", or null on failure (see lastError).
     * Must be called from a background thread.
     */
    public static String exec(Context c, String cmd) {
        IPrivService s = ensureService(c, 6000);
        if (s == null) return null;
        try {
            return s.exec(cmd);
        } catch (Throwable t) {
            service = null;
            lastError = t.getClass().getSimpleName() + ": " + t.getMessage();
            return null;
        }
    }

    public static int execCode(String result) {
        if (result == null) return -1;
        int nl = result.indexOf('\n');
        try {
            return Integer.parseInt((nl < 0 ? result : result.substring(0, nl)).trim());
        } catch (Exception e) { return -1; }
    }

    public static String execOutput(String result) {
        if (result == null) return "";
        int nl = result.indexOf('\n');
        return nl < 0 ? "" : result.substring(nl + 1).trim();
    }

    /**
     * Toggle mobile data through Shizuku: `svc data` first, `cmd phone data` as fallback.
     * Returns true if a command exited 0. Caller verifies the real state afterwards.
     */
    public static boolean svcData(Context c, boolean enable) {
        String onOff = enable ? "enable" : "disable";
        String r = exec(c, "svc data " + onOff);
        if (execCode(r) == 0) return true;
        String out1 = execOutput(r);
        r = exec(c, "cmd phone data " + onOff);
        if (execCode(r) == 0) return true;
        String out2 = execOutput(r);
        lastError = "svc: " + (out1.isEmpty() ? "بدون خروجی" : out1)
                + " | cmd phone: " + (out2.isEmpty() ? "بدون خروجی" : out2);
        return false;
    }

    /** Arm the WRITE_SECURE_SETTINGS fallback by granting it to ourselves via Shizuku. */
    public static boolean grantSecureSettings(Context c) {
        String r = exec(c, "pm grant " + c.getPackageName()
                + " android.permission.WRITE_SECURE_SETTINGS");
        return execCode(r) == 0;
    }

    public static void requestPermission(int requestCode) {
        try { Shizuku.requestPermission(requestCode); }
        catch (Throwable t) { lastError = t.getClass().getSimpleName() + ": " + t.getMessage(); }
    }
}
