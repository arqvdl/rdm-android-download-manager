package com.rez.rdm;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.TimePickerDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;

public class MainActivity extends Activity {
    private Typeface tfReg, tfMed, tfBold;
    private FrameLayout content;
    private LinearLayout downloadsTab, scheduleTab, settingsTab;
    private LinearLayout listContainer, logContainer;
    private EditText urlInput, partsInput, searchInput;
    private String filter = "ALL";
    private LinearLayout chipsRow;
    private TextView schedStatus, nextOnTv, nextOffTv, countdownTv;
    private LinearLayout shizukuCard;
    private TextView shizukuStatusTv, shizukuStepTv, dataStateTv, testBannerTv;
    private Button shizukuActionBtn, phonePermBtn;
    private int shizukuState = -1;
    private Switch schedSwitch;
    private Button onTimeBtn, offTimeBtn;
    private CheckBox[] dayBoxes = new CheckBox[7];
    private Handler handler = new Handler();
    private int currentTab = 0;
    private Button[] navBtns = new Button[3];

    // ---------- UI helpers ----------
    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density + 0.5f); }

    private TextView tv(String s, float size, Typeface tf, int color) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextSize(size); t.setTypeface(tf); t.setTextColor(color);
        return t;
    }
    private GradientDrawable box(int fill, int stroke, int radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill); g.setCornerRadius(dp(radius));
        if (stroke != 0) g.setStroke(dp(1), stroke);
        return g;
    }
    private Button btn(String s, boolean primary) {
        Button b = new Button(this);
        b.setText(s); b.setTextSize(13); b.setTypeface(tfMed);
        b.setAllCaps(false);
        if (primary) { b.setBackground(box(Color.BLACK, 0, 10)); b.setTextColor(Color.WHITE); }
        else { b.setBackground(box(Color.WHITE, Color.BLACK, 10)); b.setTextColor(Color.BLACK); }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(42));
        lp.setMargins(dp(4), dp(4), dp(4), dp(4));
        b.setLayoutParams(lp);
        b.setPadding(dp(14), 0, dp(14), 0);
        return b;
    }
    private EditText input(String hint, String val) {
        EditText e = new EditText(this);
        e.setHint(hint); e.setText(val);
        e.setTextSize(14); e.setTypeface(tfReg); e.setTextColor(Color.BLACK);
        e.setBackground(box(Color.WHITE, Color.rgb(200, 200, 200), 10));
        e.setPadding(dp(12), dp(10), dp(12), dp(10));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(4), 0, dp(4));
        e.setLayoutParams(lp);
        return e;
    }
    private LinearLayout card() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setBackground(box(Color.WHITE, Color.rgb(225, 225, 225), 14));
        l.setPadding(dp(14), dp(12), dp(14), dp(12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(6), 0, dp(6));
        l.setLayoutParams(lp);
        return l;
    }
    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    // ---------- lifecycle ----------
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try { tfReg = Typeface.createFromAsset(getAssets(), "fonts/Doran-Regular.ttf"); } catch (Exception e) { tfReg = Typeface.DEFAULT; }
        try { tfMed = Typeface.createFromAsset(getAssets(), "fonts/Doran-Medium.ttf"); } catch (Exception e) { tfMed = tfReg; }
        try { tfBold = Typeface.createFromAsset(getAssets(), "fonts/Doran-Bold.ttf"); } catch (Exception e) { tfBold = Typeface.DEFAULT_BOLD; }
        getWindow().getDecorView().setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        getWindow().setStatusBarColor(Color.BLACK);

        Sched.arm(this); // re-arm schedule on every app start

        // Shizuku: refresh the status card the moment the binder arrives / permission resolves.
        try {
            rikka.shizuku.Shizuku.addBinderReceivedListenerSticky(new rikka.shizuku.Shizuku.OnBinderReceivedListener() {
                public void onBinderReceived() {
                    runOnUiThread(new Runnable() { public void run() { refreshShizukuCard(); } });
                }
            });
            rikka.shizuku.Shizuku.addRequestPermissionResultListener(new rikka.shizuku.Shizuku.OnRequestPermissionResultListener() {
                public void onRequestPermissionResult(int requestCode, int grantResult) {
                    runOnUiThread(new Runnable() { public void run() {
                        boolean ok = grantResult == PackageManager.PERMISSION_GRANTED;
                        setBanner(ok ? "✓ دسترسی Shizuku به RDM داده شد — حالا دکمه‌های تست کار می‌کنند"
                                     : "✗ دسترسی Shizuku داده نشد — بدون آن تغییر خودکار دیتا ممکن نیست", ok);
                        Sched.log(MainActivity.this, ok ? "دسترسی Shizuku داده شد ✓" : "دسترسی Shizuku رد شد");
                        refreshShizukuCard();
                        refreshLog();
                    } });
                }
            });
        } catch (Throwable ignored) { }

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.WHITE);

        // header
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(16), dp(14), dp(16), dp(10));
        TextView logo = tv("R.", 22, tfBold, Color.WHITE);
        logo.setBackground(box(Color.BLACK, 0, 10));
        logo.setPadding(dp(12), dp(4), dp(12), dp(6));
        header.addView(logo);
        LinearLayout ht = new LinearLayout(this);
        ht.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams htp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        htp.setMargins(dp(10), 0, 0, 0);
        ht.setLayoutParams(htp);
        ht.addView(tv("RDM", 20, tfBold, Color.BLACK));
        ht.addView(tv("دانلود منیجر مینیمال", 11, tfReg, Color.rgb(120, 120, 120)));
        header.addView(ht);
        root.addView(header);

        content = new FrameLayout(this);
        content.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        root.addView(content);

        downloadsTab = buildDownloadsTab();
        scheduleTab = buildScheduleTab();
        settingsTab = buildSettingsTab();
        content.addView(scroll(downloadsTab));
        content.addView(scroll(scheduleTab));
        content.addView(scroll(settingsTab));

        // bottom nav
        LinearLayout nav = new LinearLayout(this);
        nav.setOrientation(LinearLayout.HORIZONTAL);
        nav.setBackground(box(Color.WHITE, Color.rgb(230, 230, 230), 0));
        nav.setPadding(dp(8), dp(6), dp(8), dp(10));
        String[] labels = {"دانلودها", "زمان‌بندی دیتا", "تنظیمات"};
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            Button b = btn(labels[i], i == 0);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(44), 1);
            b.setLayoutParams(lp);
            b.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { showTab(idx); }
            });
            navBtns[i] = b;
            nav.addView(b);
        }
        root.addView(nav);
        setContentView(root);
        showTab(0);

        handler.postDelayed(new Runnable() {
            public void run() {
                if (currentTab == 0) refreshList();
                if (currentTab == 1) { refreshScheduleTexts(); refreshShizukuCard(); }
                handler.postDelayed(this, 1000);
            }
        }, 1000);
    }

    private ScrollView scroll(LinearLayout inner) {
        ScrollView s = new ScrollView(this);
        inner.setPadding(dp(14), dp(8), dp(14), dp(16));
        s.addView(inner);
        return s;
    }

    private void showTab(int idx) {
        currentTab = idx;
        for (int i = 0; i < 3; i++) {
            content.getChildAt(i).setVisibility(i == idx ? View.VISIBLE : View.GONE);
            navBtns[i].setBackground(box(i == idx ? Color.BLACK : Color.WHITE, i == idx ? 0 : Color.BLACK, 10));
            navBtns[i].setTextColor(i == idx ? Color.WHITE : Color.BLACK);
        }
        if (idx == 0) refreshList();
        if (idx == 1) { refreshScheduleTexts(); refreshLog(); refreshShizukuCard(); }
    }

    // ---------- Downloads tab ----------
    private LinearLayout buildDownloadsTab() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);

        urlInput = input("لینک فایل را اینجا بچسبانید…", "");
        urlInput.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        l.addView(urlInput);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        Button paste = btn("چسباندن لینک", false);
        paste.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                if (cm != null && cm.hasPrimaryClip()) {
                    ClipData cd = cm.getPrimaryClip();
                    if (cd != null && cd.getItemCount() > 0) {
                        CharSequence t = cd.getItemAt(0).getText();
                        if (t != null) { urlInput.setText(t.toString().trim()); toast("لینک چسبانده شد"); return; }
                    }
                }
                toast("کلیپ‌بورد خالی است");
            }
        });
        row.addView(paste);
        partsInput = input("بخش", String.valueOf(Store.getParts(this)));
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(dp(76), dp(42));
        plp.setMargins(dp(4), dp(4), dp(4), dp(4));
        partsInput.setLayoutParams(plp);
        partsInput.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        partsInput.setGravity(Gravity.CENTER);
        row.addView(partsInput);
        TextView pl = tv("بخش موازی (۱ تا ۱۶)", 11, tfReg, Color.rgb(120, 120, 120));
        row.addView(pl);
        l.addView(row);

        Button add = btn("＋ افزودن دانلود", true);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48));
        add.setLayoutParams(alp);
        add.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { addDownload(); }
        });
        l.addView(add);

        LinearLayout row2 = new LinearLayout(this);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        Button startAll = btn("شروع همه", false);
        startAll.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { DownloadService.send(MainActivity.this, DownloadService.ACT_START_ALL, -1); refreshList(); }
        });
        Button pauseAll = btn("توقف همه", false);
        pauseAll.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { DownloadService.send(MainActivity.this, DownloadService.ACT_PAUSE_ALL, -1); refreshList(); }
        });
        row2.addView(startAll); row2.addView(pauseAll);
        l.addView(row2);

        searchInput = input("جستجو در دانلودها…", "");
        searchInput.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) { refreshList(); }
            public void afterTextChanged(Editable s) { }
        });
        l.addView(searchInput);

        chipsRow = new LinearLayout(this);
        chipsRow.setOrientation(LinearLayout.HORIZONTAL);
        String[][] chips = {{"ALL", "همه"}, {"DOWNLOADING", "در حال دانلود"}, {"PAUSED", "متوقف"},
                {"DONE", "کامل"}, {"ERROR", "خطا"}};
        for (String[] ch : chips) {
            final String key = ch[0];
            Button b = btn(ch[1], key.equals(filter));
            b.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { filter = key; rebuildChips(); refreshList(); }
            });
            b.setTag(key);
            chipsRow.addView(b);
        }
        ScrollView hs = new ScrollView(this); // horizontal-ish container fallback
        l.addView(chipsRow);

        listContainer = new LinearLayout(this);
        listContainer.setOrientation(LinearLayout.VERTICAL);
        l.addView(listContainer);
        return l;
    }

    private void rebuildChips() {
        for (int i = 0; i < chipsRow.getChildCount(); i++) {
            Button b = (Button) chipsRow.getChildAt(i);
            boolean active = filter.equals(b.getTag());
            b.setBackground(box(active ? Color.BLACK : Color.WHITE, active ? 0 : Color.BLACK, 10));
            b.setTextColor(active ? Color.WHITE : Color.BLACK);
        }
    }

    private void addDownload() {
        final String url = urlInput.getText().toString().trim();
        if (!url.startsWith("http://") && !url.startsWith("https://")) { toast("لینک معتبر نیست"); return; }
        int parts = Store.getParts(this);
        try { parts = Integer.parseInt(partsInput.getText().toString().trim()); } catch (Exception ignored) { }
        if (parts < 1) parts = 1; if (parts > 16) parts = 16;
        final int fParts = parts;
        toast("در حال بررسی لینک…");
        new Thread(new Runnable() {
            public void run() {
                final Store.Dl d = probe(url);
                d.parts = fParts;
                runOnUiThread(new Runnable() {
                    public void run() {
                        List<Store.Dl> list = Store.load(MainActivity.this);
                        list.add(0, d);
                        Store.save(MainActivity.this, list);
                        urlInput.setText("");
                        DownloadService.send(MainActivity.this, DownloadService.ACT_START, d.id);
                        toast("دانلود اضافه شد: " + d.name);
                        refreshList();
                    }
                });
            }
        }).start();
    }

    /** Probe URL: HEAD, falling back to a 1-byte range GET. Returns name/size/ranges. */
    private Store.Dl probe(String url) {
        Store.Dl d = new Store.Dl();
        d.id = System.currentTimeMillis();
        d.url = url;
        d.createdAt = d.id;
        d.status = "QUEUED";
        String name = null; long size = -1; boolean ranges = false;
        try {
            HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
            c.setRequestMethod("HEAD");
            c.setConnectTimeout(12000); c.setReadTimeout(12000);
            c.setRequestProperty("User-Agent", "RDM/1.1 Android");
            c.connect();
            if (c.getResponseCode() < 400) {
                size = c.getContentLengthLong();
                String ar = c.getHeaderField("Accept-Ranges");
                ranges = ar != null && ar.contains("bytes");
                name = nameFrom(c.getHeaderField("Content-Disposition"), url);
            }
            c.disconnect();
        } catch (Exception ignored) { }
        if (size < 0 || name == null) {
            try {
                HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
                c.setConnectTimeout(12000); c.setReadTimeout(12000);
                c.setRequestProperty("User-Agent", "RDM/1.1 Android");
                c.setRequestProperty("Range", "bytes=0-0");
                c.connect();
                int code = c.getResponseCode();
                if (code == 206) {
                    ranges = true;
                    String cr = c.getHeaderField("Content-Range"); // bytes 0-0/12345
                    if (cr != null && cr.contains("/")) {
                        try { size = Long.parseLong(cr.substring(cr.indexOf('/') + 1).trim()); } catch (Exception ignored) { }
                    }
                } else if (code == 200) {
                    size = c.getContentLengthLong();
                }
                if (name == null) name = nameFrom(c.getHeaderField("Content-Disposition"), url);
                try { c.getInputStream().close(); } catch (Exception ignored) { }
                c.disconnect();
            } catch (Exception ignored) { }
        }
        d.name = (name == null || name.isEmpty()) ? "file_" + d.id : name;
        d.size = size;
        d.ranges = ranges;
        d.category = Store.categoryOf(d.name);
        return d;
    }

    private String nameFrom(String disposition, String url) {
        try {
            if (disposition != null) {
                for (String part : disposition.split(";")) {
                    part = part.trim();
                    if (part.startsWith("filename=")) {
                        String n = part.substring(9).replace("\"", "").trim();
                        if (!n.isEmpty()) return java.net.URLDecoder.decode(n, "UTF-8");
                    }
                }
            }
            String path = new URL(url).getPath();
            String n = path.substring(path.lastIndexOf('/') + 1);
            if (!n.isEmpty()) return java.net.URLDecoder.decode(n, "UTF-8");
        } catch (Exception ignored) { }
        return null;
    }

    private String statusFa(String s) {
        switch (s) {
            case "DOWNLOADING": return "در حال دانلود";
            case "PAUSED": return "متوقف";
            case "QUEUED": return "در صف";
            case "DONE": return "کامل شد";
            case "ERROR": return "خطا";
            default: return s;
        }
    }

    private void refreshList() {
        if (listContainer == null) return;
        listContainer.removeAllViews();
        List<Store.Dl> list = Store.load(this);
        String q = searchInput == null ? "" : searchInput.getText().toString().trim().toLowerCase(Locale.US);
        int shown = 0;
        for (final Store.Dl d : list) {
            if (!"ALL".equals(filter)) {
                if ("PAUSED".equals(filter) && !("PAUSED".equals(d.status) || "QUEUED".equals(d.status))) continue;
                if (!filter.equals(d.status) && !"PAUSED".equals(filter)) continue;
            }
            if (!q.isEmpty() && !d.name.toLowerCase(Locale.US).contains(q)) continue;
            shown++;
            LinearLayout c = card();
            TextView name = tv(d.name, 14, tfMed, Color.BLACK);
            name.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
            c.addView(name);
            long done = DownloadService.downloadedOf(this, d);
            int pct = d.size > 0 ? (int) (done * 100 / d.size) : ("DONE".equals(d.status) ? 100 : 0);
            ProgressBar pb = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
            pb.setMax(100); pb.setProgress(pct);
            c.addView(pb);
            Double sp = DownloadService.speeds.get(d.id);
            String meta = d.category + " • " + statusFa(d.status) + " • " + pct + "٪ • "
                    + Store.fmtSize(done) + " از " + Store.fmtSize(d.size);
            if ("DOWNLOADING".equals(d.status) && sp != null && sp > 0) {
                meta += " • " + Store.fmtSpeed(sp);
                if (d.size > 0) meta += " • مانده: " + Store.fmtEta((long) ((d.size - done) / sp));
            }
            if ("ERROR".equals(d.status) && d.error != null && !d.error.isEmpty()) meta += " • " + d.error;
            c.addView(tv(meta, 11, tfReg, Color.rgb(110, 110, 110)));
            LinearLayout br = new LinearLayout(this);
            br.setOrientation(LinearLayout.HORIZONTAL);
            if ("DOWNLOADING".equals(d.status) || "QUEUED".equals(d.status)) {
                Button b = btn("توقف", false);
                b.setOnClickListener(new View.OnClickListener() {
                    public void onClick(View v) { DownloadService.send(MainActivity.this, DownloadService.ACT_PAUSE, d.id); refreshList(); }
                });
                br.addView(b);
            } else if (!"DONE".equals(d.status)) {
                Button b = btn("ERROR".equals(d.status) ? "تلاش مجدد" : "شروع", true);
                b.setOnClickListener(new View.OnClickListener() {
                    public void onClick(View v) { DownloadService.send(MainActivity.this, DownloadService.ACT_START, d.id); refreshList(); }
                });
                br.addView(b);
            }
            Button del = btn("حذف", false);
            del.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    new AlertDialog.Builder(MainActivity.this)
                            .setTitle("حذف دانلود")
                            .setMessage("«" + d.name + "» و فایل‌های ناتمامش حذف شود؟")
                            .setPositiveButton("حذف", new DialogInterface.OnClickListener() {
                                public void onClick(DialogInterface di, int w) {
                                    DownloadService.send(MainActivity.this, DownloadService.ACT_CANCEL, d.id);
                                    // also remove a completed file if the service had no task
                                    File f = DownloadService.finalFile(MainActivity.this, d);
                                    List<Store.Dl> l2 = Store.load(MainActivity.this);
                                    boolean stillThere = false;
                                    for (Store.Dl x : l2) if (x.id == d.id) stillThere = true;
                                    if (!stillThere && f.exists()) f.delete();
                                    handler.postDelayed(new Runnable() { public void run() { refreshList(); } }, 400);
                                }
                            })
                            .setNegativeButton("انصراف", null)
                            .show();
                }
            });
            br.addView(del);
            c.addView(br);
            listContainer.addView(c);
        }
        if (shown == 0) {
            TextView empty = tv("هنوز دانلودی نیست.\nلینک فایل را بالا بچسبانید و «افزودن دانلود» را بزنید.", 13, tfReg, Color.rgb(130, 130, 130));
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(0, dp(30), 0, 0);
            listContainer.addView(empty);
        }
    }

    // ---------- Schedule tab ----------
    private LinearLayout buildScheduleTab() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);

        l.addView(tv("زمان‌بندی دیتا", 18, tfBold, Color.BLACK));
        l.addView(tv("سر ساعت روشن شدن، دانلودها خودکار شروع می‌شوند و RDM دیتای سیم‌کارت را روشن می‌کند؛ سر ساعت خاموش شدن، اول دانلودها متوقف و بعد دیتا خاموش می‌شود.", 12, tfReg, Color.rgb(90, 90, 90)));

        // ---- Shizuku status card: the FIRST thing on this screen ----
        shizukuCard = card();
        shizukuCard.addView(tv("دسترسی خودکار به دیتا — Shizuku", 15, tfBold, Color.BLACK));
        shizukuStatusTv = tv("وضعیت Shizuku: …", 14, tfBold, Color.BLACK);
        shizukuCard.addView(shizukuStatusTv);
        dataStateTv = tv("وضعیت فعلی دیتا: …", 13, tfMed, Color.BLACK);
        shizukuCard.addView(dataStateTv);
        shizukuStepTv = tv("", 12, tfReg, Color.rgb(80, 80, 80));
        shizukuCard.addView(shizukuStepTv);
        shizukuActionBtn = btn("…", true);
        LinearLayout.LayoutParams salp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48));
        shizukuActionBtn.setLayoutParams(salp);
        shizukuActionBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { onShizukuAction(); }
        });
        shizukuCard.addView(shizukuActionBtn);
        phonePermBtn = btn("مجوز خواندن وضعیت تلفن (برای تأیید واقعی دیتا)", false);
        LinearLayout.LayoutParams pplp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44));
        phonePermBtn.setLayoutParams(pplp);
        phonePermBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (Build.VERSION.SDK_INT >= 23) requestPermissions(new String[]{"android.permission.READ_PHONE_STATE"}, 42);
            }
        });
        shizukuCard.addView(phonePermBtn);
        l.addView(shizukuCard);

        LinearLayout swRow = new LinearLayout(this);
        swRow.setOrientation(LinearLayout.HORIZONTAL);
        swRow.setGravity(Gravity.CENTER_VERTICAL);
        swRow.addView(tv("فعال بودن زمان‌بندی", 14, tfMed, Color.BLACK));
        schedSwitch = new Switch(this);
        schedSwitch.setChecked(Sched.enabled(this));
        schedSwitch.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            public void onCheckedChanged(android.widget.CompoundButton b, boolean checked) {
                Sched.prefs(MainActivity.this).edit().putBoolean("enabled", checked).apply();
                String st = Sched.arm(MainActivity.this);
                Sched.log(MainActivity.this, checked ? "زمان‌بندی فعال شد — " + st : "زمان‌بندی غیرفعال شد");
                refreshScheduleTexts();
            }
        });
        swRow.addView(schedSwitch);
        l.addView(swRow);

        onTimeBtn = btn("ساعت روشن شدن: " + fmtHM(Sched.onH(this), Sched.onM(this)), true);
        onTimeBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { pickTime(true); }
        });
        offTimeBtn = btn("ساعت خاموش شدن: " + fmtHM(Sched.offH(this), Sched.offM(this)), false);
        offTimeBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { pickTime(false); }
        });
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48));
        onTimeBtn.setLayoutParams(tlp); offTimeBtn.setLayoutParams(tlp);
        l.addView(onTimeBtn); l.addView(offTimeBtn);

        l.addView(tv("تکرار در روزهای:", 13, tfMed, Color.BLACK));
        LinearLayout days = new LinearLayout(this);
        days.setOrientation(LinearLayout.VERTICAL);
        int mask = Sched.daysMask(this);
        for (int i = 0; i < 7; i++) {
            CheckBox cb = new CheckBox(this);
            cb.setText(Sched.DOW_NAMES[i]);
            cb.setTypeface(tfReg); cb.setTextSize(13);
            final int dow = Sched.DOW_ORDER[i];
            cb.setChecked((mask & (1 << (dow - 1))) != 0);
            cb.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
                public void onCheckedChanged(android.widget.CompoundButton b, boolean checked) {
                    int m = Sched.daysMask(MainActivity.this);
                    if (checked) m |= (1 << (dow - 1)); else m &= ~(1 << (dow - 1));
                    if (m == 0) m = 0x7F; // never allow an empty mask
                    Sched.prefs(MainActivity.this).edit().putInt("daysMask", m).apply();
                    Sched.arm(MainActivity.this);
                    refreshScheduleTexts();
                }
            });
            dayBoxes[i] = cb;
            days.addView(cb);
        }
        l.addView(days);

        LinearLayout status = card();
        schedStatus = tv("", 13, tfMed, Color.BLACK);
        nextOnTv = tv("", 12, tfReg, Color.rgb(60, 60, 60));
        nextOffTv = tv("", 12, tfReg, Color.rgb(60, 60, 60));
        countdownTv = tv("", 16, tfBold, Color.BLACK);
        status.addView(schedStatus); status.addView(nextOnTv); status.addView(nextOffTv); status.addView(countdownTv);
        l.addView(status);

        Button exactBtn = btn("مجوز «هشدار دقیق» (Exact Alarm)", false);
        exactBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (Build.VERSION.SDK_INT >= 31) {
                    try {
                        startActivity(new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                                Uri.parse("package:" + getPackageName())));
                    } catch (Exception e) {
                        try { startActivity(new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM)); }
                        catch (Exception e2) { toast("باز نشد — از تنظیمات سیستم دستی بدهید"); }
                    }
                } else toast("در این نسخه اندروید نیازی نیست");
            }
        });
        l.addView(exactBtn);

        l.addView(tv("تست فوری دیتا", 14, tfBold, Color.BLACK));
        testBannerTv = tv("نتیجه تست اینجا نمایش داده می‌شود — وضعیت واقعی گوشی خوانده و تأیید می‌شود.", 14, tfBold, Color.BLACK);
        testBannerTv.setBackground(box(Color.WHITE, Color.BLACK, 10));
        testBannerTv.setPadding(dp(12), dp(10), dp(12), dp(10));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.setMargins(0, dp(4), 0, dp(4));
        testBannerTv.setLayoutParams(blp);
        l.addView(testBannerTv);
        Button nowOn = btn("تست: روشن کردن دیتا همین حالا", true);
        nowOn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { runDataTest(true); }
        });
        Button nowOff = btn("تست: خاموش کردن دیتا همین حالا", false);
        nowOff.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { runDataTest(false); }
        });
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48));
        nowOn.setLayoutParams(nlp); nowOff.setLayoutParams(nlp);
        l.addView(nowOn); l.addView(nowOff);

        LinearLayout expl = card();
        expl.addView(tv("حقیقت اندروید ۱۰ به بالا", 13, tfBold, Color.BLACK));
        expl.addView(tv("گوگل به اپ‌های معمولی اجازه خاموش/روشن کردن مستقیم دیتای سیم‌کارت را نمی‌دهد. RDM به ترتیب این لایه‌ها را امتحان می‌کند و نتیجه هرکدام را با خواندن وضعیت واقعی گوشی تأیید می‌کند: ۱) Shizuku — بدون روت، با دسترسی شل سیستم (همین کارت بالای صفحه) — ۲) روت با دستور svc data — ۳) متد داخلی سیستم (روی بعضی گوشی‌ها/نسخه‌ها) — ۴) نوشتن در تنظیمات امن سیستم (اگر مجوزش داده شده باشد) — ۵) در غیر این صورت دقیقاً سر همان دقیقه، اعلان برجسته می‌دهد و پنل اینترنت را باز می‌کند تا با یک لمس دیتا را تغییر دهید. خودِ زمان‌بندی (شروع/توقف دانلودها) در همه حالت‌ها دقیق و خودکار اجرا می‌شود.", 12, tfReg, Color.rgb(60, 60, 60)));
        l.addView(expl);

        LinearLayout guide = card();
        guide.addView(tv("راهنمای راه‌اندازی Shizuku (بدون روت، بدون کامپیوتر)", 13, tfBold, Color.BLACK));
        guide.addView(tv("۱) Shizuku را نصب کن (دکمه کارت بالای همین صفحه).\n۲) در تنظیمات گوشی ← «گزینه‌های توسعه‌دهنده» ← «اشکال‌زدایی بی‌سیم» (Wireless Debugging) را روشن کن.\n۳) Shizuku را باز کن، «Pairing» / «جفت‌سازی» را بزن و کد جفت‌سازی را از اعلانی که می‌آید وارد کن.\n۴) در Shizuku دکمه «Start» / «شروع» را بزن تا اجراش شروع شود.\n۵) برگرد به RDM و دکمه «دادن دسترسی به RDM» را بزن و تأیید کن.\n\nنکته مهم: بعد از هر بار ری‌استارت گوشی، Shizuku خاموش می‌شود؛ کافی است یک بار با همان روش بی‌سیم (مرحله ۲ تا ۴، بدون کامپیوتر) روشنش کنی. کارت بالای صفحه همیشه وضعیتش را نشان می‌دهد.", 12, tfReg, Color.rgb(60, 60, 60)));
        l.addView(guide);

        LinearLayout preShow = card();
        preShow.addView(tv("قبل از نمایش به رئیس ✓", 13, tfBold, Color.BLACK));
        preShow.addView(tv("۱) Shizuku را نصب و با اشکال‌زدایی بی‌سیم اجرا کن. ۲) به RDM دسترسی بده تا کارت بالا «آماده است ✓» شود. ۳) تنها، دکمه «تست: خاموش کردن دیتا» را بزن و صبر کن بنر بنویسد «✓ دیتا خاموش شد — تأیید شد». ۴) با «تست: روشن کردن» برگردانش. ۵) فقط وقتی هر دو تست در خلوت موفق بود، جلوی رئیس نمایش بده.", 12, tfReg, Color.rgb(60, 60, 60)));
        l.addView(preShow);

        l.addView(tv("گزارش رویدادها", 14, tfBold, Color.BLACK));
        logContainer = new LinearLayout(this);
        logContainer.setOrientation(LinearLayout.VERTICAL);
        l.addView(logContainer);
        return l;
    }

    private String fmtHM(int h, int m) { return String.format(Locale.US, "%02d:%02d", h, m); }

    private void pickTime(final boolean isOn) {
        int h = isOn ? Sched.onH(this) : Sched.offH(this);
        int m = isOn ? Sched.onM(this) : Sched.offM(this);
        new TimePickerDialog(this, new TimePickerDialog.OnTimeSetListener() {
            public void onTimeSet(android.widget.TimePicker v, int hh, int mm) {
                SharedPreferences.Editor e = Sched.prefs(MainActivity.this).edit();
                if (isOn) e.putInt("onH", hh).putInt("onM", mm); else e.putInt("offH", hh).putInt("offM", mm);
                e.apply();
                onTimeBtn.setText("ساعت روشن شدن: " + fmtHM(Sched.onH(MainActivity.this), Sched.onM(MainActivity.this)));
                offTimeBtn.setText("ساعت خاموش شدن: " + fmtHM(Sched.offH(MainActivity.this), Sched.offM(MainActivity.this)));
                String st = Sched.arm(MainActivity.this);
                Sched.log(MainActivity.this, "ساعت‌ها به‌روز شد — " + st);
                refreshScheduleTexts();
            }
        }, h, m, true).show();
    }

    private void refreshScheduleTexts() {
        if (schedStatus == null) return;
        boolean en = Sched.enabled(this);
        long nOn = Sched.nextOn(this), nOff = Sched.nextOff(this);
        schedStatus.setText(en ? "وضعیت: مسلح و فعال ✓" : "وضعیت: غیرفعال");
        nextOnTv.setText("روشن شدن بعدی: " + Sched.fmtTime(nOn) + "  (" + fmtHM(Sched.onH(this), Sched.onM(this)) + ")");
        nextOffTv.setText("خاموش شدن بعدی: " + Sched.fmtTime(nOff) + "  (" + fmtHM(Sched.offH(this), Sched.offM(this)) + ")");
        if (en) {
            long next = (nOn > 0 && (nOff <= 0 || nOn < nOff)) ? nOn : nOff;
            String which = (next == nOn) ? "تا روشن شدن" : "تا خاموش شدن";
            countdownTv.setText(which + ": " + Sched.fmtCountdown(next));
        } else countdownTv.setText("");
        if (dataStateTv != null) dataStateTv.setText("وضعیت فعلی دیتا: " + DataToggle.dataStateFa(this));
    }

    // ---------- Shizuku card + test banner ----------
    private void setBanner(String text, boolean success) {
        if (testBannerTv == null) return;
        testBannerTv.setText(text);
        if (success) {
            testBannerTv.setBackground(box(Color.BLACK, 0, 10));
            testBannerTv.setTextColor(Color.WHITE);
        } else {
            testBannerTv.setBackground(box(Color.WHITE, Color.BLACK, 10));
            testBannerTv.setTextColor(Color.BLACK);
        }
    }

    private void refreshShizukuCard() {
        if (shizukuStatusTv == null) return;
        try {
            int st = ShizukuHelper.state(this);
            shizukuState = st;
            shizukuStatusTv.setText("وضعیت Shizuku: " + ShizukuHelper.stateFa(st));
            shizukuStepTv.setText(ShizukuHelper.nextStepFa(st));
            switch (st) {
                case ShizukuHelper.ST_NOT_INSTALLED: shizukuActionBtn.setText("نصب Shizuku"); break;
                case ShizukuHelper.ST_NOT_RUNNING:   shizukuActionBtn.setText("باز کردن Shizuku برای اجرا"); break;
                case ShizukuHelper.ST_NO_PERMISSION: shizukuActionBtn.setText("دادن دسترسی به RDM"); break;
                case ShizukuHelper.ST_READY:         shizukuActionBtn.setText("فعال‌سازی لایه پشتیبان (تنظیمات امن)"); break;
                default:                             shizukuActionBtn.setText("…"); break;
            }
            boolean needPhonePerm = Build.VERSION.SDK_INT >= 23
                    && checkSelfPermission("android.permission.READ_PHONE_STATE") != PackageManager.PERMISSION_GRANTED;
            phonePermBtn.setVisibility(needPhonePerm ? View.VISIBLE : View.GONE);
            dataStateTv.setText("وضعیت فعلی دیتا: " + DataToggle.dataStateFa(this));
        } catch (Throwable ignored) { }
    }

    private void flashShizukuCard() {
        if (shizukuCard == null) return;
        try {
            shizukuCard.setBackground(box(Color.BLACK, 0, 14));
            handler.postDelayed(new Runnable() {
                public void run() {
                    try { shizukuCard.setBackground(box(Color.WHITE, Color.rgb(225, 225, 225), 14)); }
                    catch (Throwable ignored) { }
                }
            }, 1200);
        } catch (Throwable ignored) { }
    }

    private void onShizukuAction() {
        final int st = shizukuState >= 0 ? shizukuState : ShizukuHelper.state(this);
        try {
            switch (st) {
                case ShizukuHelper.ST_NOT_INSTALLED: {
                    setBanner("در حال باز کردن صفحه نصب Shizuku…", false);
                    boolean opened = false;
                    try {
                        startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://shizuku.rikka.app")));
                        opened = true;
                    } catch (Throwable ignored) { }
                    if (!opened) {
                        try { startActivity(new Intent(Intent.ACTION_VIEW,
                                Uri.parse("market://search?q=Shizuku&c=apps"))); }
                        catch (Throwable e2) { setBanner("✗ صفحه نصب باز نشد — «Shizuku» را از گوگل‌پلی یا سایت shizuku.rikka.app نصب کن", false); }
                    }
                    break;
                }
                case ShizukuHelper.ST_NOT_RUNNING: {
                    setBanner("در حال باز کردن Shizuku… داخلش «Start» را بزن (راهنما پایین همین صفحه است)", false);
                    Intent li = getPackageManager().getLaunchIntentForPackage(ShizukuHelper.SHIZUKU_PKG);
                    if (li != null) startActivity(li);
                    else setBanner("✗ Shizuku باز نشد — از لیست برنامه‌ها خودت بازش کن و Start بزن", false);
                    break;
                }
                case ShizukuHelper.ST_NO_PERMISSION: {
                    setBanner("⏳ پنجره دسترسی Shizuku باز می‌شود — «Allow» را بزن…", false);
                    ShizukuHelper.requestPermission(100);
                    toast("اگر پنجره‌ای نیامد، Shizuku را باز کن و از لیست برنامه‌ها به RDM دسترسی بده");
                    break;
                }
                case ShizukuHelper.ST_READY: {
                    setBanner("⏳ در حال فعال‌سازی لایه پشتیبان…", false);
                    new Thread(new Runnable() { public void run() {
                        final boolean ok = ShizukuHelper.grantSecureSettings(MainActivity.this);
                        runOnUiThread(new Runnable() { public void run() {
                            setBanner(ok ? "✓ لایه پشتیبان (WRITE_SECURE_SETTINGS) فعال شد"
                                         : "✗ فعال‌سازی لایه پشتیبان نشد — " + ShizukuHelper.lastError, ok);
                            Sched.log(MainActivity.this, ok ? "لایه پشتیبان تنظیمات امن فعال شد" : "فعال‌سازی لایه پشتیبان ناموفق");
                            refreshLog();
                        } });
                    } }).start();
                    break;
                }
                default: setBanner("وضعیت Shizuku نامشخص است", false);
            }
        } catch (Throwable t) {
            setBanner("✗ خطا: " + t.getMessage(), false);
        }
        refreshShizukuCard();
    }

    /**
     * The test buttons. Contract: the press ALWAYS changes the screen within a
     * second (banner + toast + log), reads the real data state before & after,
     * and only claims success when the state actually matches the target.
     */
    private void runDataTest(final boolean enable) {
        final String verb = enable ? "روشن" : "خاموش";
        setBanner("⏳ در حال " + verb + " کردن دیتا… وضعیت فعلی: " + DataToggle.dataStateFa(this), false);
        toast("در حال اجرا…");
        Sched.log(this, "تست دستی " + verb + " کردن دیتا شروع شد");
        new Thread(new Runnable() { public void run() {
            Boolean before = DataToggle.readDataEnabled(MainActivity.this);
            String r;
            try {
                r = DataToggle.toggle(MainActivity.this, enable);
            } catch (Throwable t) {
                r = "خطای غیرمنتظره: " + t.getMessage();
            }
            final Boolean after = DataToggle.readDataEnabled(MainActivity.this);
            final String result = r;
            final Boolean bBefore = before;
            runOnUiThread(new Runnable() { public void run() {
                String msg;
                boolean ok;
                if (after == null) {
                    msg = "؟ وضعیت دیتا خوانده نشد (مجوز «وضعیت تلفن» را بده) — نتیجه تلاش: " + result;
                    ok = false;
                } else if (after == enable) {
                    if (bBefore != null && bBefore == enable) {
                        msg = "✓ دیتا همین حالا هم " + verb + " بود — وضعیت فعلی گوشی: " + (enable ? "روشن" : "خاموش");
                    } else {
                        msg = "✓ دیتا " + verb + " شد — وضعیت واقعی گوشی تأیید شد";
                    }
                    ok = true;
                } else {
                    msg = "✗ نشد — دیتا همچنان " + (after ? "روشن" : "خاموش") + " است — دلیل: " + result;
                    ok = false;
                }
                setBanner(msg, ok);
                toast(ok ? "انجام شد ✓" : "نشد — دلیل در بنر و گزارش است");
                Sched.log(MainActivity.this, "تست دستی " + verb + " کردن — " + msg);
                if (!ok && ShizukuHelper.state(MainActivity.this) != ShizukuHelper.ST_READY) flashShizukuCard();
                refreshShizukuCard();
                refreshLog();
            } });
        } }).start();
    }

    private void refreshLog() {
        if (logContainer == null) return;
        logContainer.removeAllViews();
        List<String> logs = Sched.readLog(this);
        if (logs.isEmpty()) { logContainer.addView(tv("هنوز رویدادی ثبت نشده است.", 12, tfReg, Color.rgb(130, 130, 130))); return; }
        for (String s : logs) {
            TextView t = tv(s, 11, tfReg, Color.rgb(70, 70, 70));
            t.setPadding(0, dp(3), 0, dp(3));
            logContainer.addView(t);
        }
    }

    // ---------- Settings tab ----------
    private LinearLayout buildSettingsTab() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.addView(tv("تنظیمات موتور دانلود", 16, tfBold, Color.BLACK));

        l.addView(tv("تعداد بخش پیش‌فرض هر دانلود (۱ تا ۱۶)", 12, tfReg, Color.rgb(90, 90, 90)));
        final EditText partsE = input("", String.valueOf(Store.getParts(this)));
        partsE.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        l.addView(partsE);
        l.addView(tv("حداکثر دانلود همزمان (۱ تا ۳)", 12, tfReg, Color.rgb(90, 90, 90)));
        final EditText simulE = input("", String.valueOf(Store.getMaxSimul(this)));
        simulE.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        l.addView(simulE);
        l.addView(tv("محدودیت سرعت هر دانلود — KB/s (۰ = بدون محدودیت)", 12, tfReg, Color.rgb(90, 90, 90)));
        final EditText speedE = input("", String.valueOf(Store.getSpeedLimit(this)));
        speedE.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        l.addView(speedE);
        l.addView(tv("تلاش دوباره خودکار هنگام خطا (دفعات)", 12, tfReg, Color.rgb(90, 90, 90)));
        final EditText retryE = input("", String.valueOf(Store.getMaxRetry(this)));
        retryE.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        l.addView(retryE);

        final CheckBox notifyCb = new CheckBox(this);
        notifyCb.setText("اعلان پایان دانلود");
        notifyCb.setTypeface(tfReg); notifyCb.setChecked(Store.getNotify(this));
        l.addView(notifyCb);
        final CheckBox vibCb = new CheckBox(this);
        vibCb.setText("لرزش هنگام پایان دانلود");
        vibCb.setTypeface(tfReg); vibCb.setChecked(Store.getVibrate(this));
        l.addView(vibCb);

        Button save = btn("ذخیره تنظیمات", true);
        save.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                try {
                    int p = clamp(Integer.parseInt(partsE.getText().toString()), 1, 16);
                    int s = clamp(Integer.parseInt(simulE.getText().toString()), 1, 3);
                    int sp = Math.max(0, Integer.parseInt(speedE.getText().toString()));
                    int r = clamp(Integer.parseInt(retryE.getText().toString()), 0, 10);
                    Store.prefs(MainActivity.this).edit()
                            .putInt("parts", p).putInt("maxSimul", s)
                            .putInt("speedLimit", sp).putInt("maxRetry", r)
                            .putBoolean("notifyDone", notifyCb.isChecked())
                            .putBoolean("vibrateDone", vibCb.isChecked())
                            .apply();
                    toast("تنظیمات ذخیره شد");
                } catch (Exception e) { toast("عددها را درست وارد کنید"); }
            }
        });
        l.addView(save);

        l.addView(tv("مجوزها", 16, tfBold, Color.BLACK));
        l.addView(tv("برای اجرای دقیق زمان‌بندی، این مجوزها را بدهید:", 12, tfReg, Color.rgb(90, 90, 90)));

        Button notifBtn = btn("مجوز اعلان‌ها", false);
        notifBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (Build.VERSION.SDK_INT >= 33) requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 41);
                else toast("در این نسخه اندروید اعلان‌ها پیش‌فرض فعال‌اند");
            }
        });
        l.addView(notifBtn);

        Button phoneBtn = btn("مجوز خواندن وضعیت تلفن (تأیید واقعی دیتا)", false);
        phoneBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (Build.VERSION.SDK_INT >= 23) {
                    if (checkSelfPermission("android.permission.READ_PHONE_STATE") == PackageManager.PERMISSION_GRANTED) {
                        toast("قبلاً داده شده است ✓"); return;
                    }
                    requestPermissions(new String[]{"android.permission.READ_PHONE_STATE"}, 42);
                } else toast("در این نسخه اندروید نیازی نیست");
            }
        });
        l.addView(phoneBtn);
        Button battBtn = btn("استثنا از بهینه‌سازی باتری", false);
        battBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                try {
                    PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
                    if (pm != null && Build.VERSION.SDK_INT >= 23 && pm.isIgnoringBatteryOptimizations(getPackageName())) {
                        toast("قبلاً فعال شده است ✓"); return;
                    }
                    Intent i = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                            Uri.parse("package:" + getPackageName()));
                    startActivity(i);
                } catch (Exception e) {
                    try { startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)); }
                    catch (Exception e2) { toast("باز نشد"); }
                }
            }
        });
        l.addView(battBtn);

        Button writeBtn = btn("دسترسی تغییر تنظیمات سیستم", false);
        writeBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                try {
                    if (Build.VERSION.SDK_INT >= 23 && Settings.System.canWrite(MainActivity.this)) { toast("قبلاً فعال شده است ✓"); return; }
                    startActivity(new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS,
                            Uri.parse("package:" + getPackageName())));
                } catch (Exception e) { toast("باز نشد"); }
            }
        });
        l.addView(writeBtn);

        l.addView(tv("پشتیبان‌گیری", 16, tfBold, Color.BLACK));
        l.addView(tv("فایل‌ها در پوشه دانلودهای اختصاصی اپ ذخیره می‌شوند:\nAndroid/data/com.rez.rdm/files/Download", 11, tfReg, Color.rgb(110, 110, 110)));
        Button expBtn = btn("خروجی گرفتن (Export)", false);
        expBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { exportData(); }
        });
        Button impBtn = btn("وارد کردن (Import)", false);
        impBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { importData(); }
        });
        l.addView(expBtn); l.addView(impBtn);

        LinearLayout about = card();
        TextView logo = tv("R.", 26, tfBold, Color.WHITE);
        logo.setBackground(box(Color.BLACK, 0, 10));
        logo.setPadding(dp(14), dp(6), dp(14), dp(8));
        about.addView(logo);
        about.addView(tv("RDM — نسخه ۱٫۱", 14, tfBold, Color.BLACK));
        about.addView(tv("دانلود منیجر مینیمال مشکی‌وسفید؛ موتور چندبخشی واقعی + زمان‌بندی دقیق دیتا + تغییر خودکار دیتا با Shizuku (بدون روت).", 12, tfReg, Color.rgb(90, 90, 90)));
        l.addView(about);
        return l;
    }

    private int clamp(int v, int lo, int hi) { return Math.max(lo, Math.min(hi, v)); }

    private void exportData() {
        try {
            JSONObject root = new JSONObject();
            JSONArray arr = new JSONArray();
            for (Store.Dl d : Store.load(this)) arr.put(d.toJson());
            root.put("downloads", arr);
            JSONObject st = new JSONObject();
            SharedPreferences p = Store.prefs(this);
            st.put("parts", p.getInt("parts", 4)); st.put("maxSimul", p.getInt("maxSimul", 3));
            st.put("speedLimit", p.getInt("speedLimit", 0)); st.put("maxRetry", p.getInt("maxRetry", 3));
            st.put("notifyDone", p.getBoolean("notifyDone", true)); st.put("vibrateDone", p.getBoolean("vibrateDone", true));
            root.put("settings", st);
            JSONObject sc = new JSONObject();
            SharedPreferences sp2 = Sched.prefs(this);
            sc.put("enabled", sp2.getBoolean("enabled", false));
            sc.put("onH", sp2.getInt("onH", 1)); sc.put("onM", sp2.getInt("onM", 0));
            sc.put("offH", sp2.getInt("offH", 7)); sc.put("offM", sp2.getInt("offM", 0));
            sc.put("daysMask", sp2.getInt("daysMask", 0x7F));
            root.put("schedule", sc);
            File f = new File(DownloadService.dlDir(this), "RDM-backup.json");
            FileOutputStream out = new FileOutputStream(f);
            out.write(root.toString(2).getBytes(StandardCharsets.UTF_8));
            out.close();
            Sched.log(this, "پشتیبان ذخیره شد: " + f.getName());
            toast("ذخیره شد: " + f.getAbsolutePath());
        } catch (Exception e) { toast("خطا در خروجی: " + e.getMessage()); }
    }

    private void importData() {
        try {
            File f = new File(DownloadService.dlDir(this), "RDM-backup.json");
            if (!f.exists()) { toast("فایل RDM-backup.json در پوشه دانلود اپ نیست"); return; }
            byte[] b = new byte[(int) f.length()];
            FileInputStream in = new FileInputStream(f);
            int r = 0; while (r < b.length) { int n = in.read(b, r, b.length - r); if (n < 0) break; r += n; }
            in.close();
            JSONObject root = new JSONObject(new String(b, StandardCharsets.UTF_8));
            if (root.has("downloads")) {
                java.util.List<Store.Dl> list = new java.util.ArrayList<>();
                JSONArray arr = root.getJSONArray("downloads");
                for (int i = 0; i < arr.length(); i++) {
                    Store.Dl d = Store.Dl.fromJson(arr.getJSONObject(i));
                    if ("DOWNLOADING".equals(d.status)) d.status = "PAUSED";
                    list.add(d);
                }
                Store.save(this, list);
            }
            if (root.has("settings")) {
                JSONObject st = root.getJSONObject("settings");
                Store.prefs(this).edit()
                        .putInt("parts", st.optInt("parts", 4)).putInt("maxSimul", st.optInt("maxSimul", 3))
                        .putInt("speedLimit", st.optInt("speedLimit", 0)).putInt("maxRetry", st.optInt("maxRetry", 3))
                        .putBoolean("notifyDone", st.optBoolean("notifyDone", true))
                        .putBoolean("vibrateDone", st.optBoolean("vibrateDone", true)).apply();
            }
            if (root.has("schedule")) {
                JSONObject sc = root.getJSONObject("schedule");
                Sched.prefs(this).edit()
                        .putBoolean("enabled", sc.optBoolean("enabled", false))
                        .putInt("onH", sc.optInt("onH", 1)).putInt("onM", sc.optInt("onM", 0))
                        .putInt("offH", sc.optInt("offH", 7)).putInt("offM", sc.optInt("offM", 0))
                        .putInt("daysMask", sc.optInt("daysMask", 0x7F)).apply();
                Sched.arm(this);
            }
            Sched.log(this, "پشتیبان بازیابی شد");
            toast("بازیابی شد — اپ را دوباره باز کنید تا همه‌چیز تازه شود");
            refreshList();
        } catch (Exception e) { toast("خطا در وارد کردن: " + e.getMessage()); }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == 41) {
            boolean ok = grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED;
            toast(ok ? "مجوز اعلان داده شد ✓" : "مجوز اعلان داده نشد");
        }
        if (requestCode == 42) {
            boolean ok = grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED;
            toast(ok ? "مجوز وضعیت تلفن داده شد ✓ — حالا وضعیت دیتا واقعی خوانده می‌شود" : "مجوز وضعیت تلفن داده نشد — تأیید واقعی دیتا ممکن نیست");
            refreshShizukuCard();
        }
    }
}
