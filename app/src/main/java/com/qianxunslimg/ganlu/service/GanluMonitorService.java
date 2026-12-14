package com.qianxunslimg.ganlu.service;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

import com.qianxunslimg.ganlu.MainActivity;
import com.qianxunslimg.ganlu.data.EventDbHelper;
import com.qianxunslimg.ganlu.data.EventRecord;
import com.qianxunslimg.ganlu.data.Prefs;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Low-power non-root personal device black-box monitor service.
 *
 * Battery-saving strategy for 1-min location polling:
 * 1. Always piggybacks PASSIVE_PROVIDER (zero extra GNSS power).
 * 2. Skips active GPS when anchored on Wi-Fi (configurable).
 * 3. Skips active GPS when step/motion delta is zero since last sample (configurable).
 * 4. Hard 5-second timeout when requesting an active location fix so indoor/subway never hangs.
 */
public class GanluMonitorService extends Service {
    public static final String ACTION_START = "com.qianxunslimg.ganlu.action.START";
    public static final String ACTION_STOP = "com.qianxunslimg.ganlu.action.STOP";
    public static final String ACTION_SAMPLE_NOW = "com.qianxunslimg.ganlu.action.SAMPLE_NOW";
    public static final String ACTION_UI_REFRESH = "com.qianxunslimg.ganlu.action.UI_REFRESH";

    private static final String CHANNEL_ID = "ganlu_monitor_channel";
    private static final int NOTIF_ID = 1001;
    private static final long ACTIVE_FIX_TIMEOUT_MS = 5000L;

    public static volatile boolean isRunning = false;
    public static volatile String currentWifiSsid = "未连接";
    public static volatile boolean isOnWifi = false;
    public static volatile float latestPressureHpa = Float.NaN;
    public static volatile String latestLocationSummary = "等待采样";
    public static volatile long lastLocationSampleTs = 0L;
    public static volatile String lastLocationStrategyNote = "尚未触发";
    public static final Set<String> connectedBtDevices = Collections.synchronizedSet(new LinkedHashSet<>());

    private EventDbHelper db;
    private Prefs prefs;
    private Handler handler;
    private LocationManager locationManager;
    private SensorManager sensorManager;
    private ConnectivityManager connectivityManager;

    private float lastLoggedPressure = Float.NaN;
    private long lastBaroLogTs = 0L;
    private float lastStepTotal = -1f;
    private float stepSnapshotAtLastLoc = -1f;
    private volatile boolean significantMotionSeen = true;

    private LocationListener passiveListener;
    private LocationListener activeFixListener;
    private ConnectivityManager.NetworkCallback wifiCallback;
    private SensorEventListener sensorListener;
    private BroadcastReceiver systemReceiver;

    private final Runnable locationTickRunnable = new Runnable() {
        @Override
        public void run() {
            if (!isRunning) return;
            runSmartLocationTick(false);
            long intervalMs = prefs.getLocationIntervalSec() * 1000L;
            handler.postDelayed(this, intervalMs);
        }
    };

    private final Runnable activeFixTimeoutRunnable = new Runnable() {
        @Override
        public void run() {
            cancelActiveFix();
            lastLocationStrategyNote = "主动定位 5s 超时熔断（可能处于室内/地下）";
            notifyUiRefresh();
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        db = EventDbHelper.getInstance(this);
        prefs = new Prefs(this);
        handler = new Handler(Looper.getMainLooper());
        locationManager = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
        sensorManager = (SensorManager) getSystemService(Context.SENSOR_SERVICE);
        connectivityManager = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        createNotificationChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent != null ? intent.getAction() : ACTION_START;

        if (ACTION_STOP.equals(action)) {
            prefs.setServiceEnabled(false);
            db.insertEvent(EventRecord.CAT_SYSTEM, "黑匣子服务已停止", "用户手动暂停后台记录");
            stopSelf();
            return START_NOT_STICKY;
        }

        if (ACTION_SAMPLE_NOW.equals(action) && isRunning) {
            runSmartLocationTick(true);
            return START_STICKY;
        }

        prefs.setServiceEnabled(true);
        startForegroundSafe(buildNotification("正在初始化传感器探针…"));

        if (!isRunning) {
            isRunning = true;
            startAllProbes();
            db.insertEvent(EventRecord.CAT_SYSTEM, "黑匣子服务已启动",
                    "间隔 " + prefs.getLocationIntervalSec() + "s · 免Root低功耗模式");
            updateNotification();
            notifyUiRefresh();
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        isRunning = false;
        stopAllProbes();
        notifyUiRefresh();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void startForegroundSafe(Notification notif) {
        if (Build.VERSION.SDK_INT >= 34) {
            int fgsType = ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE;
            if (hasLocationPermission()) {
                fgsType |= ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION;
            }
            startForeground(NOTIF_ID, notif, fgsType);
        } else {
            startForeground(NOTIF_ID, notif);
        }
    }

    private void startAllProbes() {
        registerSystemBroadcasts();
        registerWifiCallback();
        registerSensors();
        registerPassiveLocation();
        queryInitialWifiState();
        logBatterySnapshot("服务启动电池快照");

        handler.removeCallbacks(locationTickRunnable);
        handler.postDelayed(locationTickRunnable, 3000L);
    }

    private void stopAllProbes() {
        handler.removeCallbacksAndMessages(null);
        cancelActiveFix();

        if (passiveListener != null && locationManager != null) {
            try {
                locationManager.removeUpdates(passiveListener);
            } catch (Throwable ignored) {}
            passiveListener = null;
        }
        if (sensorListener != null && sensorManager != null) {
            try {
                sensorManager.unregisterListener(sensorListener);
            } catch (Throwable ignored) {}
            sensorListener = null;
        }
        if (wifiCallback != null && connectivityManager != null) {
            try {
                connectivityManager.unregisterNetworkCallback(wifiCallback);
            } catch (Throwable ignored) {}
            wifiCallback = null;
        }
        if (systemReceiver != null) {
            try {
                unregisterReceiver(systemReceiver);
            } catch (Throwable ignored) {}
            systemReceiver = null;
        }
    }

    private void registerSystemBroadcasts() {
        systemReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (intent == null || intent.getAction() == null) return;
                String act = intent.getAction();
                switch (act) {
                    case BluetoothDevice.ACTION_ACL_CONNECTED:
                        handleBluetoothAcl(intent, true);
                        break;
                    case BluetoothDevice.ACTION_ACL_DISCONNECTED:
                        handleBluetoothAcl(intent, false);
                        break;
                    case BluetoothAdapter.ACTION_STATE_CHANGED:
                        int st = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR);
                        if (st == BluetoothAdapter.STATE_ON) {
                            record(EventRecord.CAT_BLUETOOTH, "蓝牙已开启", "系统蓝牙开关打开");
                        } else if (st == BluetoothAdapter.STATE_OFF) {
                            connectedBtDevices.clear();
                            record(EventRecord.CAT_BLUETOOTH, "蓝牙已关闭", "系统蓝牙开关关闭");
                        }
                        break;
                    case Intent.ACTION_SCREEN_ON:
                        record(EventRecord.CAT_SCREEN, "点亮屏幕", "屏幕唤醒");
                        break;
                    case Intent.ACTION_SCREEN_OFF:
                        record(EventRecord.CAT_SCREEN, "熄灭屏幕", "屏幕关闭");
                        break;
                    case Intent.ACTION_USER_PRESENT:
                        record(EventRecord.CAT_SCREEN, "解锁手机", "用户解锁进入桌面");
                        break;
                    case Intent.ACTION_POWER_CONNECTED:
                        logBatterySnapshot("接入充电器");
                        break;
                    case Intent.ACTION_POWER_DISCONNECTED:
                        logBatterySnapshot("拔掉充电器");
                        break;
                    default:
                        break;
                }
            }
        };

        IntentFilter filter = new IntentFilter();
        filter.addAction(BluetoothDevice.ACTION_ACL_CONNECTED);
        filter.addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED);
        filter.addAction(BluetoothAdapter.ACTION_STATE_CHANGED);
        filter.addAction(Intent.ACTION_SCREEN_ON);
        filter.addAction(Intent.ACTION_SCREEN_OFF);
        filter.addAction(Intent.ACTION_USER_PRESENT);
        filter.addAction(Intent.ACTION_POWER_CONNECTED);
        filter.addAction(Intent.ACTION_POWER_DISCONNECTED);

        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(systemReceiver, filter, Context.RECEIVER_EXPORTED);
        } else {
            registerReceiver(systemReceiver, filter);
        }
    }

    private void handleBluetoothAcl(Intent intent, boolean connected) {
        BluetoothDevice dev = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
        String name = "未知蓝牙设备";
        String addr = "";
        if (dev != null) {
            try {
                if (hasBluetoothConnectPermission()) {
                    String n = dev.getName();
                    if (n != null && !n.trim().isEmpty()) name = n.trim();
                    addr = dev.getAddress() != null ? dev.getAddress() : "";
                } else {
                    name = "蓝牙设备(需授予附近设备权限)";
                }
            } catch (SecurityException se) {
                name = "蓝牙设备(未授权)";
            }
        }
        if (connected) {
            connectedBtDevices.add(name);
            record(EventRecord.CAT_BLUETOOTH, "连接蓝牙: " + name,
                    addr.isEmpty() ? "ACL 已建立连接" : "MAC: " + addr);
        } else {
            connectedBtDevices.remove(name);
            record(EventRecord.CAT_BLUETOOTH, "断开蓝牙: " + name,
                    addr.isEmpty() ? "ACL 连接已断开" : "MAC: " + addr);
        }
    }

    private void registerWifiCallback() {
        if (connectivityManager == null) return;
        NetworkRequest req = new NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .build();
        wifiCallback = new ConnectivityManager.NetworkCallback() {
            @Override
            public void onAvailable(Network network) {
                isOnWifi = true;
                String ssid = readCurrentWifiSsid();
                currentWifiSsid = ssid;
                record(EventRecord.CAT_WIFI, "连上 Wi-Fi: " + ssid, "进入 Wi-Fi 锚定状态");
            }

            @Override
            public void onLost(Network network) {
                String prev = currentWifiSsid;
                isOnWifi = false;
                currentWifiSsid = "未连接";
                significantMotionSeen = true;
                record(EventRecord.CAT_WIFI, "断开 Wi-Fi: " + prev, "已离开 Wi-Fi，准备恢复动态定位");
            }
        };
        try {
            connectivityManager.registerNetworkCallback(req, wifiCallback);
        } catch (Throwable ignored) {}
    }

    private void queryInitialWifiState() {
        try {
            if (connectivityManager != null) {
                Network active = connectivityManager.getActiveNetwork();
                NetworkCapabilities caps = active != null ? connectivityManager.getNetworkCapabilities(active) : null;
                isOnWifi = caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI);
                currentWifiSsid = isOnWifi ? readCurrentWifiSsid() : "未连接";
            }
        } catch (Throwable ignored) {}
    }

    @SuppressWarnings("deprecation")
    private String readCurrentWifiSsid() {
        try {
            WifiManager wm = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            if (wm != null) {
                WifiInfo info = wm.getConnectionInfo();
                if (info != null && info.getSSID() != null) {
                    String raw = info.getSSID();
                    if (raw.startsWith("\"") && raw.endsWith("\"") && raw.length() >= 2) {
                        raw = raw.substring(1, raw.length() - 1);
                    }
                    if (!"<unknown ssid>".equalsIgnoreCase(raw) && !raw.isEmpty()) {
                        return raw;
                    }
                }
            }
        } catch (Throwable ignored) {}
        return "Wi-Fi(需定位权限读名称)";
    }

    private void registerSensors() {
        if (sensorManager == null) return;
        sensorListener = new SensorEventListener() {
            @Override
            public void onSensorChanged(SensorEvent event) {
                if (event.sensor.getType() == Sensor.TYPE_PRESSURE && event.values.length > 0) {
                    float hpa = event.values[0];
                    latestPressureHpa = hpa;
                    long now = System.currentTimeMillis();
                    float threshold = prefs.getBarometerDeltaHpa();
                    if (Float.isNaN(lastLoggedPressure)) {
                        lastLoggedPressure = hpa;
                        lastBaroLogTs = now;
                        float alt = SensorManager.getAltitude(SensorManager.PRESSURE_STANDARD_ATMOSPHERE, hpa);
                        record(EventRecord.CAT_BAROMETER,
                                String.format(Locale.US, "初始气压 %.1f hPa", hpa),
                                String.format(Locale.US, "估算相对海拔 %.1f m", alt));
                    } else if (Math.abs(hpa - lastLoggedPressure) >= threshold && (now - lastBaroLogTs) > 15000L) {
                        float delta = hpa - lastLoggedPressure;
                        String hint = delta > 0 ? "气压升高（下降/进地下地铁）" : "气压降低（上楼/出站）";
                        float alt = SensorManager.getAltitude(SensorManager.PRESSURE_STANDARD_ATMOSPHERE, hpa);
                        record(EventRecord.CAT_BAROMETER,
                                String.format(Locale.US, "%s %.2f hPa", delta > 0 ? "+" : "", delta),
                                String.format(Locale.US, "当前 %.1f hPa · %s · 相对海拔 %.1f m", hpa, hint, alt));
                        lastLoggedPressure = hpa;
                        lastBaroLogTs = now;
                    }
                } else if (event.sensor.getType() == Sensor.TYPE_STEP_COUNTER && event.values.length > 0) {
                    float total = event.values[0];
                    if (lastStepTotal < 0) {
                        lastStepTotal = total;
                        stepSnapshotAtLastLoc = total;
                    } else if (total - lastStepTotal >= 3f) {
                        significantMotionSeen = true;
                        lastStepTotal = total;
                    }
                }
            }

            @Override
            public void onAccuracyChanged(Sensor sensor, int accuracy) {}
        };

        Sensor baro = sensorManager.getDefaultSensor(Sensor.TYPE_PRESSURE);
        if (baro != null) {
            sensorManager.registerListener(sensorListener, baro, SensorManager.SENSOR_DELAY_NORMAL, 5_000_000);
        }
        Sensor step = sensorManager.getDefaultSensor(Sensor.TYPE_STEP_COUNTER);
        if (step != null && hasActivityRecognitionPermission()) {
            sensorManager.registerListener(sensorListener, step, SensorManager.SENSOR_DELAY_NORMAL, 10_000_000);
        }
    }

    private void registerPassiveLocation() {
        if (locationManager == null || !hasLocationPermission()) return;
        passiveListener = new LocationListener() {
            @Override
            public void onLocationChanged(Location loc) {
                if (loc == null) return;
                long now = System.currentTimeMillis();
                // Rate-limit passive piggyback to at most once every 30s
                if (now - lastLocationSampleTs < 30_000L) return;
                saveLocation(loc, "被动白嫖(零耗电)");
            }

            @Override public void onStatusChanged(String p, int s, Bundle e) {}
            @Override public void onProviderEnabled(String p) {}
            @Override public void onProviderDisabled(String p) {}
        };
        try {
            if (locationManager.getAllProviders().contains(LocationManager.PASSIVE_PROVIDER)) {
                locationManager.requestLocationUpdates(
                        LocationManager.PASSIVE_PROVIDER, 30_000L, 15f, passiveListener, Looper.getMainLooper());
            }
        } catch (SecurityException ignored) {}
    }

    private void runSmartLocationTick(boolean forceActive) {
        if (locationManager == null || !hasLocationPermission()) {
            lastLocationStrategyNote = "未授予定位权限，跳过采样";
            notifyUiRefresh();
            return;
        }

        long now = System.currentTimeMillis();
        long intervalMs = prefs.getLocationIntervalSec() * 1000L;

        if (!forceActive) {
            // 1. Piggyback already got a fresh fix recently
            if (now - lastLocationSampleTs < intervalMs - 10_000L) {
                lastLocationStrategyNote = "本周期已通过被动通道白嫖到定位，跳过主动搜星";
                notifyUiRefresh();
                return;
            }
            // 2. Anchored on Wi-Fi -> zero GPS power
            if (prefs.isSkipOnWifi() && isOnWifi) {
                lastLocationStrategyNote = "已锚定 Wi-Fi (" + currentWifiSsid + ")，零耗电跳过 GPS";
                notifyUiRefresh();
                return;
            }
            // 3. Stillness gate via hardware step counter
            if (prefs.isSkipWhenStill() && !significantMotionSeen
                    && lastStepTotal >= 0 && Math.abs(lastStepTotal - stepSnapshotAtLastLoc) < 3f) {
                lastLocationStrategyNote = "协处理器判定静止中，跳过本次搜星";
                notifyUiRefresh();
                return;
            }
        }

        // Request a short active fix with a 5-second fuse
        requestBoundedActiveFix(forceActive ? "手动采样" : "动态定位");
    }

    private void requestBoundedActiveFix(String sourceTag) {
        cancelActiveFix();
        if (!hasLocationPermission()) return;

        // Grab best cached location immediately as fallback if recent (<90s)
        Location bestRecent = getRecentLastKnownLocation(90_000L);
        if (bestRecent != null && !"手动采样".equals(sourceTag)) {
            saveLocation(bestRecent, "系统缓存复用(极低耗电)");
            stepSnapshotAtLastLoc = lastStepTotal;
            significantMotionSeen = false;
            return;
        }

        activeFixListener = new LocationListener() {
            @Override
            public void onLocationChanged(Location loc) {
                if (loc == null) return;
                cancelActiveFix();
                saveLocation(loc, sourceTag + "·" + loc.getProvider());
                stepSnapshotAtLastLoc = lastStepTotal;
                significantMotionSeen = false;
            }

            @Override public void onStatusChanged(String p, int s, Bundle e) {}
            @Override public void onProviderEnabled(String p) {}
            @Override public void onProviderDisabled(String p) {}
        };

        boolean requested = false;
        try {
            if (locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                locationManager.requestLocationUpdates(
                        LocationManager.NETWORK_PROVIDER, 0L, 0f, activeFixListener, Looper.getMainLooper());
                requested = true;
            }
            if (locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                locationManager.requestLocationUpdates(
                        LocationManager.GPS_PROVIDER, 0L, 0f, activeFixListener, Looper.getMainLooper());
                requested = true;
            }
        } catch (SecurityException ignored) {}

        if (requested) {
            lastLocationStrategyNote = "正在拉取定位（5秒超时熔断保护中）…";
            handler.postDelayed(activeFixTimeoutRunnable, ACTIVE_FIX_TIMEOUT_MS);
        } else {
            lastLocationStrategyNote = "系统定位开关未打开";
        }
        notifyUiRefresh();
    }

    private void cancelActiveFix() {
        handler.removeCallbacks(activeFixTimeoutRunnable);
        if (activeFixListener != null && locationManager != null) {
            try {
                locationManager.removeUpdates(activeFixListener);
            } catch (Throwable ignored) {}
            activeFixListener = null;
        }
    }

    private Location getRecentLastKnownLocation(long maxAgeMs) {
        if (locationManager == null || !hasLocationPermission()) return null;
        long now = System.currentTimeMillis();
        Location best = null;
        for (String p : new String[]{LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER}) {
            try {
                Location l = locationManager.getLastKnownLocation(p);
                if (l != null && (now - l.getTime()) <= maxAgeMs) {
                    if (best == null || l.getAccuracy() < best.getAccuracy()) {
                        best = l;
                    }
                }
            } catch (Throwable ignored) {}
        }
        return best;
    }

    private void saveLocation(Location loc, String sourceLabel) {
        lastLocationSampleTs = System.currentTimeMillis();
        String title = String.format(Locale.US, "%.5f, %.5f", loc.getLatitude(), loc.getLongitude());
        String detail = String.format(Locale.US, "%s · 精度 ±%.0fm · 速度 %.1fm/s",
                sourceLabel, loc.getAccuracy(), loc.hasSpeed() ? loc.getSpeed() : 0f);
        latestLocationSummary = title + " (" + sourceLabel + ")";
        lastLocationStrategyNote = "最近采样成功: " + sourceLabel;
        db.insertEvent(EventRecord.CAT_LOCATION, title, detail, loc.getLatitude(), loc.getLongitude(), null);
        updateNotification();
        notifyUiRefresh();
    }

    private void logBatterySnapshot(String reason) {
        Intent bat = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (bat == null) return;
        int level = bat.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int scale = bat.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
        int pct = scale > 0 ? (level * 100 / scale) : level;
        int tempTenths = bat.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0);
        int voltageMv = bat.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0);
        String detail = String.format(Locale.US, "电量 %d%% · 温度 %.1f°C · 电压 %.2fV",
                pct, tempTenths / 10.0f, voltageMv / 1000.0f);
        record(EventRecord.CAT_BATTERY, reason + " (" + pct + "%)", detail);
    }

    private void record(String category, String title, String detail) {
        db.insertEvent(category, title, detail);
        updateNotification();
        notifyUiRefresh();
    }

    private void notifyUiRefresh() {
        Intent i = new Intent(ACTION_UI_REFRESH);
        i.setPackage(getPackageName());
        sendBroadcast(i);
    }

    private void updateNotification() {
        int todayCount = db.getTotalCountForDay(0);
        EventRecord last = db.getLatestEvent();
        String sub = "今日已记录 " + todayCount + " 条";
        if (last != null) {
            sub += " · " + EventRecord.categoryLabel(last.category) + ": " + last.title;
        }
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) {
            nm.notify(NOTIF_ID, buildNotification(sub));
        }
    }

    private Notification buildNotification(String contentText) {
        Intent openIntent = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(this, 0, openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Notification.Builder b = new Notification.Builder(this, CHANNEL_ID)
                .setContentTitle("感录 · 免Root黑匣子运行中")
                .setContentText(contentText)
                .setSmallIcon(android.R.drawable.ic_menu_compass)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(pi);
        return b.build();
    }

    private void createNotificationChannel() {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        NotificationChannel ch = new NotificationChannel(
                CHANNEL_ID, "感录后台传感器记录", NotificationManager.IMPORTANCE_LOW);
        ch.setDescription("保持低功耗传感器与事件时间轴在后台运行");
        ch.setShowBadge(false);
        nm.createNotificationChannel(ch);
    }

    private boolean hasLocationPermission() {
        return checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                || checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    private boolean hasBluetoothConnectPermission() {
        if (Build.VERSION.SDK_INT < 31) return true;
        return checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED;
    }

    private boolean hasActivityRecognitionPermission() {
        if (Build.VERSION.SDK_INT < 29) return true;
        return checkSelfPermission(Manifest.permission.ACTIVITY_RECOGNITION) == PackageManager.PERMISSION_GRANTED;
    }
}
