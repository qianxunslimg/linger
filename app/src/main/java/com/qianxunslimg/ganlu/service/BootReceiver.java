package com.qianxunslimg.ganlu.service;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import com.qianxunslimg.ganlu.data.Prefs;

public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null) return;
        Prefs prefs = new Prefs(context);
        if (prefs.isServiceEnabled() && prefs.isAutoStartOnBoot()) {
            Intent svc = new Intent(context, GanluMonitorService.class);
            svc.setAction(GanluMonitorService.ACTION_START);
            context.startForegroundService(svc);
        }
    }
}
