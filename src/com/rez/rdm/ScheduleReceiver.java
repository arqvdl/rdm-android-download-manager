package com.rez.rdm;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

public class ScheduleReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        String a = intent.getAction();
        if (a == null) return;
        boolean isOn = Sched.ACTION_ON.equals(a);
        // Re-arm the next occurrence first, so the chain survives anything below.
        Sched.arm(context);
        Intent svc = new Intent(context, DownloadService.class);
        svc.setAction(isOn ? DownloadService.ACT_SCHED_ON : DownloadService.ACT_SCHED_OFF);
        try {
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(svc);
            else context.startService(svc);
        } catch (Exception e) {
            Sched.log(context, (isOn ? "روشن‌شدن" : "خاموش‌شدن") + " زمان‌بندی: سرویس شروع نشد — " + e.getMessage());
        }
    }
}
