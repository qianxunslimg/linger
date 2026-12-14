package com.qianxunslimg.ganlu.service;

import android.app.Notification;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import com.qianxunslimg.ganlu.data.EventDbHelper;
import com.qianxunslimg.ganlu.data.EventRecord;
import com.qianxunslimg.ganlu.data.Prefs;

import org.json.JSONObject;

/**
 * Clean non-root system notification archiver via standard NotificationListenerService.
 * Stores app label, package name (for real icon lookup & per-app mute), title, and full expanded text.
 */
public class GanluNotificationListener extends NotificationListenerService {
    private static volatile String lastDedupeKey = "";
    private static volatile long lastDedupeTs = 0L;

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        if (sbn == null || sbn.getPackageName() == null) return;
        String pkg = sbn.getPackageName();
        if (pkg.equals(getPackageName())) return;
        if (sbn.isOngoing()) return;

        Prefs prefs = new Prefs(this);
        if (!prefs.isNotifArchiveEnabled()) return;
        if (prefs.getIgnoredNotifPackages().contains(pkg)) return;

        Notification notif = sbn.getNotification();
        if (notif == null || notif.extras == null) return;

        Bundle extras = notif.extras;
        CharSequence titleCs = extras.getCharSequence(Notification.EXTRA_TITLE);
        CharSequence textCs = extras.getCharSequence(Notification.EXTRA_TEXT);
        CharSequence bigTextCs = extras.getCharSequence(Notification.EXTRA_BIG_TEXT);

        String title = titleCs != null ? titleCs.toString().trim() : "";
        String text = (bigTextCs != null && bigTextCs.length() > 0)
                ? bigTextCs.toString().trim()
                : (textCs != null ? textCs.toString().trim() : "");
        if (title.isEmpty() && text.isEmpty()) return;

        String dedupeKey = pkg + "|" + title + "|" + text;
        long now = System.currentTimeMillis();
        if (dedupeKey.equals(lastDedupeKey) && (now - lastDedupeTs) < 4000L) {
            return;
        }
        lastDedupeKey = dedupeKey;
        lastDedupeTs = now;

        String appLabel = resolveAppLabel(pkg);
        String displayTitle = title.isEmpty() ? appLabel : title;
        String detail = text;

        String extraJson = null;
        try {
            JSONObject obj = new JSONObject();
            obj.put("pkg", pkg);
            obj.put("app", appLabel);
            extraJson = obj.toString();
        } catch (Throwable ignored) {}

        EventDbHelper.getInstance(this).insertEvent(EventRecord.CAT_NOTIF, displayTitle, detail, null, null, extraJson);

        Intent i = new Intent(GanluMonitorService.ACTION_UI_REFRESH);
        i.setPackage(getPackageName());
        sendBroadcast(i);
    }

    private String resolveAppLabel(String pkg) {
        try {
            PackageManager pm = getPackageManager();
            ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
            CharSequence label = pm.getApplicationLabel(ai);
            if (label != null && label.length() > 0) {
                return label.toString();
            }
        } catch (Throwable ignored) {}
        return pkg;
    }
}
