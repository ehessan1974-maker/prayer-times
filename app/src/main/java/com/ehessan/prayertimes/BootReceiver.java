package com.ehessan.prayertimes;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * مستقبِل الإقلاع — يعيد جدولة المنبّهات المحفوظة بعد إعادة تشغيل الجهاز
 * أو تحديث التطبيق (MY_PACKAGE_REPLACED)، ثم يشغّل خدمة الحفاظ على المنبّهات.
 */
public class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        String action = intent != null ? intent.getAction() : null;
        boolean relevant = Intent.ACTION_BOOT_COMPLETED.equals(action)
                || Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)
                || "android.intent.action.QUICKBOOT_POWERON".equals(action);
        if (!relevant) return;
        AlarmScheduler.createChannels(context);
        AlarmScheduler.rescheduleFromPrefs(context);
        AlarmReceiver.scheduleMaintenance(context);
        KeepAliveService.start(context);
    }
}
