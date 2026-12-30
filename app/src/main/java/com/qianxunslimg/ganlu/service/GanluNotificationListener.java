package com.qianxunslimg.ganlu.service;

import android.app.Notification;
import android.app.Person;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Parcelable;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import com.qianxunslimg.ganlu.data.EventDbHelper;
import com.qianxunslimg.ganlu.data.EventRecord;
import com.qianxunslimg.ganlu.data.Prefs;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Clean non-root system notification archiver via standard NotificationListenerService.
 * Stores app label, package name (for real icon lookup & per-app mute), title, and full expanded text.
 */
public class GanluNotificationListener extends NotificationListenerService {
    public static volatile boolean isConnected = false;

    private static final long DEDUPE_TTL_MS = 5 * 60_000L;
    private static final int DEDUPE_MAX_ENTRIES = 128;
    private static final LinkedHashMap<String, Long> recentKeys = new LinkedHashMap<>();

    @Override
    public void onListenerConnected() {
        super.onListenerConnected();
        isConnected = true;
        syncActiveNotifications();
        broadcastUiRefresh();
    }

    private void syncActiveNotifications() {
        try {
            StatusBarNotification[] active = getActiveNotifications();
            if (active == null) return;
            for (StatusBarNotification sbn : active) {
                if (sbn != null) onNotificationPosted(sbn);
            }
        } catch (Throwable ignored) {}
    }

    @Override
    public void onListenerDisconnected() {
        super.onListenerDisconnected();
        isConnected = false;
        requestRebindSafe(this);
        broadcastUiRefresh();
    }

    public static void requestRebindSafe(Context ctx) {
        if (ctx == null) return;
        try {
            Context app = ctx.getApplicationContext();
            if (app == null) app = ctx;
            NotificationListenerService.requestRebind(
                    new ComponentName(app, GanluNotificationListener.class));
        } catch (Throwable ignored) {}
    }

    public static void forceRebind(Context ctx) {
        if (ctx == null) return;
        try {
            Context app = ctx.getApplicationContext();
            if (app == null) app = ctx;
            ComponentName cn = new ComponentName(app, GanluNotificationListener.class);
            PackageManager pm = app.getPackageManager();
            pm.setComponentEnabledSetting(cn,
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.DONT_KILL_APP);
            pm.setComponentEnabledSetting(cn,
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                    PackageManager.DONT_KILL_APP);
        } catch (Throwable ignored) {}
        requestRebindSafe(ctx);
    }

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
        String title = charSeq(extras.getCharSequence(Notification.EXTRA_TITLE));
        String appLabel = resolveAppLabel(pkg);
        String baseTitle = title.isEmpty() ? appLabel : title;
        String extraJson = buildExtraJson(pkg, appLabel);
        long now = System.currentTimeMillis();

        boolean handled = false;
        boolean inserted = false;

        // MessagingStyle: archive every message separately so multi-message updates keep earlier lines.
        ArrayList<Parcelable> messageList = null;
        try {
            Parcelable[] arr = extras.getParcelableArray(Notification.EXTRA_MESSAGES);
            if (arr != null && arr.length > 0) {
                messageList = new ArrayList<>(arr.length);
                for (Parcelable p : arr) messageList.add(p);
            }
        } catch (Throwable ignored) {}
        if (messageList == null) {
            try {
                messageList = extras.getParcelableArrayList(Notification.EXTRA_MESSAGES);
            } catch (Throwable ignored) {}
        }
        if (messageList != null && !messageList.isEmpty()) {
            handled = true;
            for (Parcelable p : messageList) {
                if (!(p instanceof Bundle)) continue;
                Bundle mb = (Bundle) p;
                String text = charSeq(mb.getCharSequence("text"));
                if (text.isEmpty()) continue;
                String sender = readSender(mb);
                String itemTitle = baseTitle;
                if (!sender.isEmpty() && !sender.equals(baseTitle)) {
                    itemTitle = baseTitle + " · " + sender;
                }
                long msgTime = 0L;
                try {
                    msgTime = mb.getLong("time", 0L);
                } catch (Throwable ignored) {}
                long ts = msgTime > 0 && msgTime <= now ? msgTime : now;
                inserted |= insertUnique(pkg, itemTitle, text, extraJson, ts);
            }
        }

        // InboxStyle: archive each line separately.
        if (!handled) {
            CharSequence[] lines = readTextLines(extras);
            if (lines != null && lines.length > 0) {
                handled = true;
                for (CharSequence cs : lines) {
                    String line = charSeq(cs);
                    if (isGenericSummaryLine(line, title, appLabel)) continue;
                    inserted |= insertUnique(pkg, baseTitle, line, extraJson, now);
                }
            }
        }

        // Plain notification fallback.
        if (!handled) {
            String bigText = charSeq(extras.getCharSequence(Notification.EXTRA_BIG_TEXT));
            String text = !bigText.isEmpty()
                    ? bigText
                    : charSeq(extras.getCharSequence(Notification.EXTRA_TEXT));
            boolean isGroupSummary = (notif.flags & Notification.FLAG_GROUP_SUMMARY) != 0;
            if (isGroupSummary && text.isEmpty()) return;
            if (title.isEmpty() && text.isEmpty()) return;
            inserted = insertUnique(pkg, baseTitle, text, extraJson, now);
        }

        if (inserted) broadcastUiRefresh();
    }

    private boolean insertUnique(String pkg, String title, String detail, String extraJson, long timestamp) {
        String displayTitle = title == null ? "" : title.trim();
        String body = detail == null ? "" : detail.trim();
        if (displayTitle.isEmpty() && body.isEmpty()) return false;
        String key = pkg + "|" + displayTitle + "|" + body;
        if (shouldSkipDuplicate(key, System.currentTimeMillis())) return false;
        EventDbHelper.getInstance(this).insertAt(timestamp, EventRecord.CAT_NOTIF,
                displayTitle, body, null, null, extraJson);
        return true;
    }

    private static synchronized boolean shouldSkipDuplicate(String key, long now) {
        Iterator<Map.Entry<String, Long>> it = recentKeys.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, Long> entry = it.next();
            if (now - entry.getValue() > DEDUPE_TTL_MS) it.remove();
        }
        Long seenAt = recentKeys.remove(key);
        if (seenAt != null && now - seenAt <= DEDUPE_TTL_MS) {
            recentKeys.put(key, now);
            return true;
        }
        recentKeys.put(key, now);
        while (recentKeys.size() > DEDUPE_MAX_ENTRIES) {
            Iterator<String> oldest = recentKeys.keySet().iterator();
            if (!oldest.hasNext()) break;
            oldest.next();
            oldest.remove();
        }
        return false;
    }

    private static String readSender(Bundle mb) {
        if (Build.VERSION.SDK_INT >= 28) {
            try {
                Parcelable p = mb.getParcelable("sender_person");
                if (p instanceof Person) {
                    CharSequence name = ((Person) p).getName();
                    if (name != null) {
                        String s = name.toString().trim();
                        if (!s.isEmpty()) return s;
                    }
                }
            } catch (Throwable ignored) {}
        }
        return charSeq(mb.getCharSequence("sender"));
    }

    private static CharSequence[] readTextLines(Bundle extras) {
        try {
            CharSequence[] lines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES);
            if (lines != null && lines.length > 0) return lines;
        } catch (Throwable ignored) {}
        try {
            ArrayList<CharSequence> list = extras.getCharSequenceArrayList(Notification.EXTRA_TEXT_LINES);
            if (list != null && !list.isEmpty()) return list.toArray(new CharSequence[0]);
        } catch (Throwable ignored) {}
        return null;
    }

    private static boolean isGenericSummaryLine(String line, String title, String appLabel) {
        if (line == null) return true;
        String t = line.trim();
        if (t.isEmpty()) return true;
        if (t.equals(title) || t.equals(appLabel)) return true;
        return t.matches("(?i)^(\\d+\\s*条\\s*(新)?(消息|通知)?|\\d+\\s*(new\\s*)?(messages?|notifications?)|查看全部.*|查看更多.*|更多.*消息.*)$");
    }

    private static String charSeq(CharSequence cs) {
        return cs == null ? "" : cs.toString().trim();
    }

    private static String buildExtraJson(String pkg, String appLabel) {
        try {
            JSONObject obj = new JSONObject();
            obj.put("pkg", pkg);
            obj.put("app", appLabel);
            return obj.toString();
        } catch (Throwable ignored) {
            return null;
        }
    }

    private void broadcastUiRefresh() {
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
