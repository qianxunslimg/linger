package com.qianxunslimg.ganlu.data;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.HashSet;
import java.util.Set;

public class Prefs {
    private static final String FILE = "ganlu_prefs";

    private static final String KEY_SERVICE_ENABLED = "service_enabled";
    private static final String KEY_LOC_INTERVAL_SEC = "loc_interval_sec";
    private static final String KEY_SKIP_ON_WIFI = "skip_on_wifi";
    private static final String KEY_SKIP_WHEN_STILL = "skip_when_still";
    private static final String KEY_NOTIF_ARCHIVE = "notif_archive_enabled";
    private static final String KEY_IGNORED_NOTIF_PKGS = "ignored_notif_pkgs";
    private static final String KEY_BARO_DELTA_HPA = "baro_delta_hpa";
    private static final String KEY_AUTO_START_BOOT = "auto_start_boot";
    private static final String KEY_EXCLUDE_FROM_RECENTS = "exclude_from_recents";

    public enum ThemeMode { SYSTEM, LIGHT, DARK }
    private static final String KEY_THEME = "theme_mode";

    private final SharedPreferences sp;

    public Prefs(Context ctx) {
        this.sp = ctx.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    public ThemeMode getThemeMode() {
        try {
            return ThemeMode.valueOf(sp.getString(KEY_THEME, ThemeMode.SYSTEM.name()));
        } catch (IllegalArgumentException ignored) {
            return ThemeMode.SYSTEM;
        }
    }

    public void setThemeMode(ThemeMode mode) {
        sp.edit().putString(KEY_THEME, mode.name()).apply();
    }

    public boolean isServiceEnabled() {
        return sp.getBoolean(KEY_SERVICE_ENABLED, false);
    }

    public void setServiceEnabled(boolean enabled) {
        sp.edit().putBoolean(KEY_SERVICE_ENABLED, enabled).apply();
    }

    public int getLocationIntervalSec() {
        return sp.getInt(KEY_LOC_INTERVAL_SEC, 60);
    }

    public void setLocationIntervalSec(int sec) {
        sp.edit().putInt(KEY_LOC_INTERVAL_SEC, Math.max(15, sec)).apply();
    }

    public boolean isSkipOnWifi() {
        return sp.getBoolean(KEY_SKIP_ON_WIFI, true);
    }

    public void setSkipOnWifi(boolean v) {
        sp.edit().putBoolean(KEY_SKIP_ON_WIFI, v).apply();
    }

    public boolean isSkipWhenStill() {
        return sp.getBoolean(KEY_SKIP_WHEN_STILL, true);
    }

    public void setSkipWhenStill(boolean v) {
        sp.edit().putBoolean(KEY_SKIP_WHEN_STILL, v).apply();
    }

    public boolean isNotifArchiveEnabled() {
        return sp.getBoolean(KEY_NOTIF_ARCHIVE, true);
    }

    public void setNotifArchiveEnabled(boolean v) {
        sp.edit().putBoolean(KEY_NOTIF_ARCHIVE, v).apply();
    }

    public Set<String> getIgnoredNotifPackages() {
        Set<String> raw = sp.getStringSet(KEY_IGNORED_NOTIF_PKGS, null);
        return raw == null ? new HashSet<>() : new HashSet<>(raw);
    }

    public void addIgnoredNotifPackage(String pkg) {
        if (pkg == null || pkg.isEmpty()) return;
        Set<String> set = getIgnoredNotifPackages();
        set.add(pkg);
        sp.edit().putStringSet(KEY_IGNORED_NOTIF_PKGS, set).apply();
    }

    public void removeIgnoredNotifPackage(String pkg) {
        if (pkg == null || pkg.isEmpty()) return;
        Set<String> set = getIgnoredNotifPackages();
        set.remove(pkg);
        sp.edit().putStringSet(KEY_IGNORED_NOTIF_PKGS, set).apply();
    }

    public float getBarometerDeltaHpa() {
        return sp.getFloat(KEY_BARO_DELTA_HPA, 0.35f);
    }

    public void setBarometerDeltaHpa(float hpa) {
        sp.edit().putFloat(KEY_BARO_DELTA_HPA, hpa).apply();
    }

    public boolean isAutoStartOnBoot() {
        return sp.getBoolean(KEY_AUTO_START_BOOT, true);
    }

    public void setAutoStartOnBoot(boolean v) {
        sp.edit().putBoolean(KEY_AUTO_START_BOOT, v).apply();
    }

    public boolean isExcludeFromRecents() {
        return sp.getBoolean(KEY_EXCLUDE_FROM_RECENTS, false);
    }

    public void setExcludeFromRecents(boolean v) {
        sp.edit().putBoolean(KEY_EXCLUDE_FROM_RECENTS, v).apply();
    }
}
