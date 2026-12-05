package com.rez.rdm;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        String status = Sched.arm(context);
        if (Sched.enabled(context)) Sched.log(context, "بعد از راه‌اندازی گوشی، زمان‌بندی دوباره فعال شد — " + status);
    }
}
