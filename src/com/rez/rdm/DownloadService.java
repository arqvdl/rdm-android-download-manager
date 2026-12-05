package com.rez.rdm;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.IBinder;
import android.os.VibrationEffect;
import android.os.Vibrator;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

/** Foreground service hosting the multi-part download engine. */
public class DownloadService extends Service {
    public static final String ACT_START     = "com.rez.rdm.START";
    public static final String ACT_PAUSE     = "com.rez.rdm.PAUSE";
    public static final String ACT_CANCEL    = "com.rez.rdm.CANCEL";
    public static final String ACT_START_ALL = "com.rez.rdm.START_ALL";
    public static final String ACT_PAUSE_ALL = "com.rez.rdm.PAUSE_ALL";
    public static final String ACT_SCHED_ON  = "com.rez.rdm.SVC_SCHED_ON";
    public static final String ACT_SCHED_OFF = "com.rez.rdm.SVC_SCHED_OFF";
    public static final String EXTRA_ID = "id";
    private static final String CHANNEL = "rdm_downloads";
    private static final int NOTIF_ID = 1;

    public static final ConcurrentHashMap<Long, Task> tasks = new ConcurrentHashMap<>();
    public static final ConcurrentHashMap<Long, Double> speeds = new ConcurrentHashMap<>();
    public static volatile boolean running = false;

    private Thread updater;

    // ---------------- Task ----------------
    public static class Task {
        public Store.Dl dl;
        public volatile boolean stop = false;
        public volatile boolean cancelled = false;
        public volatile long downloaded = 0;
        public List<Thread> threads = new ArrayList<>();
    }

    public static File dlDir(Context c) {
        File d = c.getExternalFilesDir(android.os.Environment.DIRECTORY_DOWNLOADS);
        if (d == null) d = new File(c.getFilesDir(), "downloads");
        if (!d.exists()) d.mkdirs();
        return d;
    }
    public static File partFile(Context c, Store.Dl dl, int i) {
        return new File(dlDir(c), dl.id + "_" + sanitize(dl.name) + ".part" + i);
    }
    public static File finalFile(Context c, Store.Dl dl) {
        return new File(dlDir(c), sanitize(dl.name));
    }
    private static String sanitize(String n) {
        return n.replaceAll("[\\\\/:*?\"<>|]", "_");
    }
    public static long downloadedOf(Context c, Store.Dl dl) {
        Task t = tasks.get(dl.id);
        if (t != null) return t.downloaded;
        if ("DONE".equals(dl.status)) {
            File f = finalFile(c, dl);
            return f.exists() ? f.length() : (dl.size > 0 ? dl.size : 0);
        }
        long sum = 0;
        for (int i = 0; i < Math.max(dl.parts, 1) + 2; i++) {
            File p = partFile(c, dl, i);
            if (p.exists()) sum += p.length();
        }
        return sum;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        running = true;
        createChannel();
        startForeground(NOTIF_ID, buildNotification("RDM", "موتور دانلود فعال است", -1));
        startUpdater();
    }

    @Override
    public void onDestroy() {
        running = false;
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) return START_STICKY;
        String a = intent.getAction();
        if (a == null) return START_STICKY;
        final long id = intent.getLongExtra(EXTRA_ID, -1);
        switch (a) {
            case ACT_START:
                if (id >= 0) startDownload(id);
                break;
            case ACT_PAUSE:
                if (id >= 0) pauseDownload(id, true);
                break;
            case ACT_CANCEL:
                if (id >= 0) cancelDownload(id);
                break;
            case ACT_START_ALL:
                startAll();
                break;
            case ACT_PAUSE_ALL:
                pauseAll();
                break;
            case ACT_SCHED_ON:
                new Thread(new Runnable() { public void run() { handleSched(true); } }).start();
                break;
            case ACT_SCHED_OFF:
                new Thread(new Runnable() { public void run() { handleSched(false); } }).start();
                break;
        }
        return START_STICKY;
    }

    private void handleSched(boolean on) {
        if (on) {
            String res = DataToggle.toggle(this, true);
            Sched.log(this, "⏰ ساعت روشن شدن دیتا رسید — " + res);
            startAll();
        } else {
            pauseAll();
            String res = DataToggle.toggle(this, false);
            Sched.log(this, "⏰ ساعت خاموش شدن دیتا رسید — دانلودها متوقف شدند — " + res);
        }
    }

    // ---------------- queue ----------------
    private synchronized void startAll() {
        List<Store.Dl> list = Store.load(this);
        for (Store.Dl d : list) {
            if ("PAUSED".equals(d.status) || "QUEUED".equals(d.status) || "ERROR".equals(d.status)) {
                d.status = "QUEUED"; d.error = "";
            }
        }
        Store.save(this, list);
        ensureSlots();
    }

    private synchronized void pauseAll() {
        List<Store.Dl> list = Store.load(this);
        for (Store.Dl d : list) {
            Task t = tasks.get(d.id);
            if (t != null) t.stop = true;
            if ("DOWNLOADING".equals(d.status) || "QUEUED".equals(d.status)) d.status = "PAUSED";
        }
        Store.save(this, list);
    }

    public void pauseDownload(long id, boolean save) {
        Task t = tasks.get(id);
        if (t != null) t.stop = true;
        setStatus(id, "PAUSED", null);
    }

    private void cancelDownload(long id) {
        Task t = tasks.remove(id);
        if (t != null) { t.stop = true; t.cancelled = true; }
        List<Store.Dl> list = Store.load(this);
        Store.Dl found = null;
        for (Store.Dl d : list) if (d.id == id) found = d;
        if (found != null) {
            list.remove(found);
            Store.save(this, list);
            for (int i = 0; i < Math.max(found.parts, 1) + 2; i++) {
                File p = partFile(this, found, i);
                if (p.exists()) p.delete();
            }
        }
        ensureSlots();
    }

    private void setStatus(long id, String status, String error) {
        List<Store.Dl> list = Store.load(this);
        for (Store.Dl d : list) if (d.id == id) {
            d.status = status;
            if (error != null) d.error = error;
        }
        Store.save(this, list);
    }

    private synchronized void ensureSlots() {
        int max = Store.getMaxSimul(this);
        int active = 0;
        for (Task t : tasks.values()) if (!t.stop) active++;
        if (active >= max) return;
        List<Store.Dl> list = Store.load(this);
        for (Store.Dl d : list) {
            if (active >= max) break;
            if ("QUEUED".equals(d.status) && !tasks.containsKey(d.id)) {
                startTask(d);
                active++;
            }
        }
    }

    private void startDownload(long id) {
        List<Store.Dl> list = Store.load(this);
        for (Store.Dl d : list) if (d.id == id) {
            if ("DONE".equals(d.status)) return;
            d.status = "QUEUED"; d.error = "";
            Store.save(this, list);
            break;
        }
        ensureSlots();
    }

    // ---------------- engine ----------------
    private void startTask(final Store.Dl dl) {
        final Task t = new Task();
        t.dl = dl;
        t.downloaded = downloadedOf(this, dl);
        tasks.put(dl.id, t);
        setStatus(dl.id, "DOWNLOADING", "");
        new Thread(new Runnable() {
            public void run() { runTask(t); }
        }, "rdm-task-" + dl.id).start();
    }

    private void runTask(final Task t) {
        final Store.Dl dl = t.dl;
        int maxRetry = Store.getMaxRetry(this);
        while (true) {
            try {
                downloadAllParts(t);
                if (t.cancelled) return;
                if (t.stop) { setStatus(dl.id, "PAUSED", null); cleanupTask(t); return; }
                mergeParts(t);
                dl.size = finalFile(this, dl).length();
                setStatus(dl.id, "DONE", "");
                Sched.log(this, "دانلود کامل شد: " + dl.name);
                onCompleteNotify(dl);
                cleanupTask(t);
                ensureSlots();
                return;
            } catch (Exception e) {
                if (t.cancelled) return;
                if (t.stop) { setStatus(dl.id, "PAUSED", null); cleanupTask(t); return; }
                dl.attempts++;
                if (dl.attempts <= maxRetry) {
                    Sched.log(this, "خطا در دانلود «" + dl.name + "» — تلاش دوباره " + dl.attempts + "/" + maxRetry);
                    t.downloaded = downloadedOf(this, dl);
                    try { Thread.sleep(2000); } catch (InterruptedException ignored) { }
                    if (t.stop || t.cancelled) { setStatus(dl.id, "PAUSED", null); cleanupTask(t); return; }
                    continue;
                }
                setStatus(dl.id, "ERROR", e.getMessage() == null ? "خطای شبکه" : e.getMessage());
                Sched.log(this, "دانلود ناموفق: " + dl.name + " — " + e.getMessage());
                cleanupTask(t);
                ensureSlots();
                return;
            }
        }
    }

    private void cleanupTask(Task t) {
        tasks.remove(t.dl.id);
        speeds.remove(t.dl.id);
    }

    private void downloadAllParts(final Task t) throws Exception {
        final Store.Dl dl = t.dl;
        final int nParts = (dl.ranges && dl.size > 0) ? Math.max(1, dl.parts) : 1;
        final List<Exception> errors = new ArrayList<>();
        List<Thread> ths = new ArrayList<>();
        if (dl.size > 0 && nParts > 1) {
            long chunk = dl.size / nParts;
            for (int i = 0; i < nParts; i++) {
                final int idx = i;
                final long start = i * chunk;
                final long end = (i == nParts - 1) ? dl.size - 1 : (start + chunk - 1);
                Thread th = new Thread(new Runnable() {
                    public void run() {
                        try { downloadRange(t, idx, start, end); }
                        catch (Exception e) { synchronized (errors) { errors.add(e); } }
                    }
                }, "rdm-part-" + dl.id + "-" + i);
                ths.add(th); th.start();
            }
        } else {
            Thread th = new Thread(new Runnable() {
                public void run() {
                    try { downloadRange(t, 0, 0, dl.size > 0 ? dl.size - 1 : -1); }
                    catch (Exception e) { synchronized (errors) { errors.add(e); } }
                }
            }, "rdm-part-" + dl.id + "-0");
            ths.add(th); th.start();
        }
        t.threads = ths;
        for (Thread th : ths) th.join();
        if (t.stop || t.cancelled) return;
        synchronized (errors) { if (!errors.isEmpty()) throw errors.get(0); }
    }

    private void downloadRange(Task t, int idx, long start, long end) throws Exception {
        Store.Dl dl = t.dl;
        File pf = partFile(this, dl, idx);
        long have = pf.exists() ? pf.length() : 0;
        long want = (end >= 0) ? (end - start + 1) : -1;
        if (want >= 0 && have >= want) return; // part already complete
        HttpURLConnection conn = null;
        try {
            URL u = new URL(dl.url);
            conn = (HttpURLConnection) u.openConnection();
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(30000);
            conn.setRequestProperty("User-Agent", "RDM/1.0 Android");
            if (end >= 0) conn.setRequestProperty("Range", "bytes=" + (start + have) + "-" + end);
            else if (have > 0 && dl.ranges) conn.setRequestProperty("Range", "bytes=" + have + "-");
            int code = conn.getResponseCode();
            boolean append = have > 0 && (code == 206);
            if (code != 200 && code != 206) throw new Exception("HTTP " + code);
            if (have > 0 && code == 200) { have = 0; append = false; } // server ignored range: restart part
            InputStream in = conn.getInputStream();
            RandomAccessFile raf = new RandomAccessFile(pf, "rw");
            raf.seek(append ? have : 0);
            if (!append) raf.setLength(0);
            byte[] buf = new byte[16384];
            long windowStart = System.currentTimeMillis();
            long windowBytes = 0;
            int r;
            while ((r = in.read(buf)) != -1) {
                if (t.stop || t.cancelled) { raf.close(); in.close(); return; }
                raf.write(buf, 0, r);
                synchronized (t) { t.downloaded += r; }
                // speed limit (per download)
                int limitKB = Store.getSpeedLimit(this);
                if (limitKB > 0) {
                    windowBytes += r;
                    long limit = limitKB * 1024L;
                    if (windowBytes >= limit) {
                        long elapsed = System.currentTimeMillis() - windowStart;
                        if (elapsed < 1000) Thread.sleep(1000 - elapsed);
                        windowStart = System.currentTimeMillis();
                        windowBytes = 0;
                    }
                }
            }
            raf.close();
            in.close();
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private void mergeParts(Task t) throws Exception {
        Store.Dl dl = t.dl;
        int nParts = (dl.ranges && dl.size > 0) ? Math.max(1, dl.parts) : 1;
        File out = finalFile(this, dl);
        FileOutputStream fos = new FileOutputStream(out);
        byte[] buf = new byte[32768];
        for (int i = 0; i < nParts; i++) {
            File p = partFile(this, dl, i);
            if (!p.exists()) { if (nParts == 1) throw new Exception("فایل بخش دانلود یافت نشد"); else continue; }
            FileInputStream fis = new FileInputStream(p);
            int r;
            while ((r = fis.read(buf)) != -1) fos.write(buf, 0, r);
            fis.close();
        }
        fos.close();
        for (int i = 0; i < nParts; i++) {
            File p = partFile(this, dl, i);
            if (p.exists()) p.delete();
        }
        if (dl.size < 0) dl.size = out.length();
    }

    private void onCompleteNotify(Store.Dl dl) {
        if (Store.getNotify(this)) {
            try {
                Intent open = new Intent(this, MainActivity.class);
                PendingIntent pi = PendingIntent.getActivity(this, (int) dl.id, open,
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
                Notification n = new Notification.Builder(this, CHANNEL)
                        .setSmallIcon(android.R.drawable.stat_sys_download_done)
                        .setContentTitle("دانلود کامل شد")
                        .setContentText(dl.name)
                        .setContentIntent(pi)
                        .setAutoCancel(true)
                        .build();
                NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
                if (nm != null) nm.notify(1000 + (int) dl.id, n);
            } catch (Exception ignored) { }
        }
        if (Store.getVibrate(this)) {
            try {
                Vibrator v = (Vibrator) getSystemService(VIBRATOR_SERVICE);
                if (v != null) {
                    if (Build.VERSION.SDK_INT >= 26) v.vibrate(VibrationEffect.createOneShot(250, VibrationEffect.DEFAULT_AMPLITUDE));
                    else v.vibrate(250);
                }
            } catch (Exception ignored) { }
        }
    }

    // ---------------- updater / notification ----------------
    private void startUpdater() {
        updater = new Thread(new Runnable() {
            public void run() {
                ConcurrentHashMap<Long, Long> last = new ConcurrentHashMap<>();
                while (running) {
                    try { Thread.sleep(1000); } catch (InterruptedException e) { return; }
                    long totalDl = 0, totalSize = 0; double totalSpeed = 0;
                    boolean any = false;
                    for (Task t : tasks.values()) {
                        if (t.stop) continue;
                        any = true;
                        Long prev = last.get(t.dl.id);
                        double sp = (prev == null) ? 0 : Math.max(0, t.downloaded - prev);
                        speeds.put(t.dl.id, sp);
                        last.put(t.dl.id, t.downloaded);
                        totalDl += t.downloaded;
                        if (t.dl.size > 0) totalSize += t.dl.size;
                        totalSpeed += sp;
                    }
                    if (any) {
                        int pct = totalSize > 0 ? (int) (totalDl * 100 / totalSize) : -1;
                        String txt = Store.fmtSize(totalDl) + (totalSize > 0 ? " از " + Store.fmtSize(totalSize) : "")
                                + " — " + Store.fmtSpeed(totalSpeed);
                        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
                        if (nm != null) nm.notify(NOTIF_ID, buildNotification("RDM در حال دانلود…", txt, pct));
                    } else {
                        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
                        if (nm != null) nm.notify(NOTIF_ID, buildNotification("RDM", "موتور دانلود فعال است", -1));
                    }
                }
            }
        }, "rdm-updater");
        updater.start();
    }

    private Notification buildNotification(String title, String text, int pct) {
        Intent open = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle(title)
                .setContentText(text)
                .setContentIntent(pi)
                .setOngoing(true);
        if (pct >= 0) b.setProgress(100, pct, false);
        return b.build();
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null) {
                NotificationChannel ch = new NotificationChannel(CHANNEL, "دانلودها",
                        NotificationManager.IMPORTANCE_LOW);
                nm.createNotificationChannel(ch);
            }
        }
    }

    public static void send(Context c, String action, long id) {
        Intent i = new Intent(c, DownloadService.class).setAction(action);
        if (id >= 0) i.putExtra(EXTRA_ID, id);
        try {
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i);
            else c.startService(i);
        } catch (Exception ignored) { }
    }
}
