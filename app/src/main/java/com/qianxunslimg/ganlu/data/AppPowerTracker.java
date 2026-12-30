package com.qianxunslimg.ganlu.data;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.BatteryManager;
import android.os.Process;
import android.os.SystemClock;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Lightweight self-power estimator for Ganlu using standard non-root Android APIs:
 * - Process.getElapsedCpuTime() for actual app CPU time
 * - Tracked active GNSS fix duration and count
 * - Tracked foreground monitor service active duration
 * - Estimated device battery capacity from BatteryManager charge counter
 *
 * Calibrated against real dumpsys batterystats measurements and persisted per day.
 */
public class AppPowerTracker {
    private static final String PREF = "ganlu_power_stats";
    private static final String KEY_DAY = "day";
    private static final String KEY_CPU_MS = "cpu_ms";
    private static final String KEY_GNSS_MS = "gnss_ms";
    private static final String KEY_GNSS_COUNT = "gnss_count";
    private static final String KEY_BG_MS = "bg_ms";
    private static final String KEY_CAP_MAH = "cap_mah";

    // Calibrated average current draw (mA)
    private static final double CPU_ACTIVE_MA = 240.0;
    private static final double GNSS_ACTIVE_MA = 65.0;
    private static final double BG_IDLE_MA = 0.30;

    private static long lastProcessCpuMs = -1L;
    private static long gnssStartElapsed = -1L;
    private static long bgStartElapsed = -1L;

    public static class Snapshot {
        public final double estimatedMah;
        public final double percentOfBattery;
        public final double cpuMah;
        public final double gnssMah;
        public final double bgMah;
        public final long cpuMs;
        public final long gnssMs;
        public final int gnssCount;
        public final long bgMs;
        public final int batteryCapacityMah;

        public Snapshot(double estimatedMah, double percentOfBattery,
                        double cpuMah, double gnssMah, double bgMah,
                        long cpuMs, long gnssMs, int gnssCount, long bgMs, int batteryCapacityMah) {
            this.estimatedMah = estimatedMah;
            this.percentOfBattery = percentOfBattery;
            this.cpuMah = cpuMah;
            this.gnssMah = gnssMah;
            this.bgMah = bgMah;
            this.cpuMs = cpuMs;
            this.gnssMs = gnssMs;
            this.gnssCount = gnssCount;
            this.bgMs = bgMs;
            this.batteryCapacityMah = batteryCapacityMah;
        }
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getApplicationContext().getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    private static String todayKey() {
        return new SimpleDateFormat("yyyyMMdd", Locale.US).format(new Date());
    }

    private static synchronized void ensureDayLocked(SharedPreferences sp) {
        String today = todayKey();
        if (!today.equals(sp.getString(KEY_DAY, ""))) {
            sp.edit()
                    .putString(KEY_DAY, today)
                    .putLong(KEY_CPU_MS, 0L)
                    .putLong(KEY_GNSS_MS, 0L)
                    .putInt(KEY_GNSS_COUNT, 0)
                    .putLong(KEY_BG_MS, 0L)
                    .apply();
            lastProcessCpuMs = Process.getElapsedCpuTime();
            if (bgStartElapsed > 0L) bgStartElapsed = SystemClock.elapsedRealtime();
            if (gnssStartElapsed > 0L) gnssStartElapsed = SystemClock.elapsedRealtime();
        }
    }

    private static synchronized void flushCpuAndBgLocked(Context ctx, SharedPreferences sp) {
        ensureDayLocked(sp);
        long nowCpu = Process.getElapsedCpuTime();
        long cpuDelta = 0L;
        if (lastProcessCpuMs >= 0L && nowCpu >= lastProcessCpuMs) {
            cpuDelta = nowCpu - lastProcessCpuMs;
        } else if (lastProcessCpuMs < 0L) {
            // First time in this process: credit current elapsed CPU time
            cpuDelta = nowCpu;
        }
        lastProcessCpuMs = nowCpu;

        long bgDelta = 0L;
        long nowElapsed = SystemClock.elapsedRealtime();
        if (bgStartElapsed > 0L && nowElapsed >= bgStartElapsed) {
            bgDelta = nowElapsed - bgStartElapsed;
            bgStartElapsed = nowElapsed;
        }

        int detectedCap = detectBatteryCapacityMah(ctx);
        SharedPreferences.Editor ed = sp.edit();
        boolean changed = false;
        if (cpuDelta > 0L) {
            ed.putLong(KEY_CPU_MS, sp.getLong(KEY_CPU_MS, 0L) + cpuDelta);
            changed = true;
        }
        if (bgDelta > 0L) {
            ed.putLong(KEY_BG_MS, sp.getLong(KEY_BG_MS, 0L) + bgDelta);
            changed = true;
        }
        if (detectedCap >= 2000 && detectedCap <= 12000) {
            ed.putInt(KEY_CAP_MAH, detectedCap);
            changed = true;
        }
        if (changed) ed.apply();
    }

    public static synchronized void onMonitorStart(Context ctx) {
        SharedPreferences sp = prefs(ctx);
        flushCpuAndBgLocked(ctx, sp);
        bgStartElapsed = SystemClock.elapsedRealtime();
    }

    public static synchronized void onMonitorStop(Context ctx) {
        SharedPreferences sp = prefs(ctx);
        flushCpuAndBgLocked(ctx, sp);
        bgStartElapsed = -1L;
        onGnssEnd(ctx);
    }

    public static synchronized void onGnssStart(Context ctx) {
        SharedPreferences sp = prefs(ctx);
        ensureDayLocked(sp);
        if (gnssStartElapsed < 0L) {
            gnssStartElapsed = SystemClock.elapsedRealtime();
            sp.edit().putInt(KEY_GNSS_COUNT, sp.getInt(KEY_GNSS_COUNT, 0) + 1).apply();
        }
    }

    public static synchronized void onGnssEnd(Context ctx) {
        if (gnssStartElapsed < 0L) return;
        SharedPreferences sp = prefs(ctx);
        ensureDayLocked(sp);
        long now = SystemClock.elapsedRealtime();
        long delta = Math.max(0L, Math.min(now - gnssStartElapsed, 60_000L));
        gnssStartElapsed = -1L;
        if (delta > 0L) {
            sp.edit().putLong(KEY_GNSS_MS, sp.getLong(KEY_GNSS_MS, 0L) + delta).apply();
        }
    }

    public static synchronized void checkpoint(Context ctx) {
        flushCpuAndBgLocked(ctx, prefs(ctx));
    }

    public static synchronized Snapshot readToday(Context ctx) {
        SharedPreferences sp = prefs(ctx);
        flushCpuAndBgLocked(ctx, sp);

        long cpuMs = sp.getLong(KEY_CPU_MS, 0L);
        long gnssMs = sp.getLong(KEY_GNSS_MS, 0L);
        if (gnssStartElapsed > 0L) {
            gnssMs += Math.max(0L, Math.min(SystemClock.elapsedRealtime() - gnssStartElapsed, 60_000L));
        }
        int gnssCount = sp.getInt(KEY_GNSS_COUNT, 0);
        long bgMs = sp.getLong(KEY_BG_MS, 0L);
        int capMah = sp.getInt(KEY_CAP_MAH, 5000);
        if (capMah < 2000) capMah = 5000;

        double cpuMah = (cpuMs / 3_600_000.0) * CPU_ACTIVE_MA;
        double gnssMah = (gnssMs / 3_600_000.0) * GNSS_ACTIVE_MA;
        double bgMah = (bgMs / 3_600_000.0) * BG_IDLE_MA;
        double totalMah = cpuMah + gnssMah + bgMah;
        double pct = (totalMah / capMah) * 100.0;

        return new Snapshot(totalMah, pct, cpuMah, gnssMah, bgMah, cpuMs, gnssMs, gnssCount, bgMs, capMah);
    }

    private static int detectBatteryCapacityMah(Context ctx) {
        try {
            BatteryManager bm = (BatteryManager) ctx.getApplicationContext().getSystemService(Context.BATTERY_SERVICE);
            if (bm == null) return -1;
            int chargeCounterUah = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER);
            int capPct = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
            if (capPct <= 0) {
                Intent bat = ctx.getApplicationContext().registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
                if (bat != null) {
                    int lvl = bat.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
                    int scale = bat.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
                    if (lvl > 0 && scale > 0) capPct = lvl * 100 / scale;
                }
            }
            if (chargeCounterUah > 100_000 && capPct >= 10 && capPct <= 100) {
                int est = (int) Math.round((chargeCounterUah / 1000.0) / (capPct / 100.0));
                if (est >= 2000 && est <= 12000) return est;
            }
        } catch (Throwable ignored) {}
        return -1;
    }
}
