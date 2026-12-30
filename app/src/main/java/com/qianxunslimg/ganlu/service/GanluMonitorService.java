package com.qianxunslimg.ganlu.service;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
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
import com.qianxunslimg.ganlu.data.AppPowerTracker;
import com.qianxunslimg.ganlu.data.EventDbHelper;
import com.qianxunslimg.ganlu.data.EventRecord;
import com.qianxunslimg.ganlu.data.Prefs;

import org.json.JSONObject;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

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

    private static final String OLD_CHANNEL_ID = "ganlu_monitor_channel";
    public static final String CHANNEL_ID = "ganlu_monitor_silent";
    private static final int NOTIF_ID = 1001;
    private static final long ACTIVE_FIX_TIMEOUT_MS = 5000L;

    public static volatile boolean isRunning = false;
    public static volatile String currentWifiSsid = "未连接";
    public static volatile boolean isOnWifi = false;
    public static volatile float latestPressureHpa = Float.NaN;
    public static volatile String latestLocationSummary = "等待采样";
    public static volatile long lastLocationSampleTs = 0L;
    public static volatile String lastLocationStrategyNote = "尚未触发";
    private final Map<String, String> connectedBtDevices = new HashMap<>();
    private Network trackedWifi;
    private Network initialWifi;
    private long lastFixTs;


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
            lastLocationStrategyNote = "暂时无法定位，请在信号良好处重试";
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
            db.insertEvent(EventRecord.CAT_SYSTEM, "后台记录已暂停", "用户手动暂停后台记录");
            stopSelf();
            return START_NOT_STICKY;
        }

        if (ACTION_SAMPLE_NOW.equals(action) && isRunning) {
            runSmartLocationTick(true);
            return START_STICKY;
        }

        prefs.setServiceEnabled(true);
        if (!isRunning) {
            // 前台服务只发布一次。定位、亮灭屏等高频事件仅触发应用内刷新。
            startForegroundSafe(buildNotification());
            isRunning = true;
            AppPowerTracker.onMonitorStart(this);
            db.insertEvent(EventRecord.CAT_SYSTEM, "后台记录已启动",
                    "采样间隔 " + prefs.getLocationIntervalSec() + "s · 低功耗模式");
            startAllProbes();
            if (ACTION_SAMPLE_NOW.equals(action)) runSmartLocationTick(true);
            notifyUiRefresh();
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        isRunning = false;
        AppPowerTracker.onMonitorStop(this);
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
        GanluNotificationListener.requestRebindSafe(this);
        registerSystemBroadcasts();
        snapshotBluetooth();
        registerWifiCallback();
        registerSensors();
        registerPassiveLocation();
        logBatterySnapshot("服务启动电池快照");

        handler.removeCallbacks(locationTickRunnable);
        handler.postDelayed(locationTickRunnable, 3000L);
    }

    private void stopAllProbes() {
        handler.removeCallbacksAndMessages(null);
        isOnWifi = false;
        currentWifiSsid = "未连接";
        connectedBtDevices.clear();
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
                            recordLink(EventRecord.CAT_BLUETOOTH, "off", "", "", "蓝牙已关闭", "系统蓝牙开关关闭");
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

    // 启动时只记已观测到的连接。耳机可同时存在于多个 profile，按地址去重。
    private void snapshotBluetooth() {
        if (!hasBluetoothConnectPermission()) return;
        BluetoothManager manager = getSystemService(BluetoothManager.class);
        BluetoothAdapter adapter = manager == null ? null : manager.getAdapter();
        if (adapter == null) return;
        try {
            if (!adapter.isEnabled()) return;
            for (BluetoothDevice device : manager.getConnectedDevices(BluetoothProfile.GATT)) {
                recordBluetooth(device, true, true);
            }
            BluetoothProfile.ServiceListener listener = new BluetoothProfile.ServiceListener() {
                @Override public void onServiceConnected(int profile, BluetoothProfile proxy) {
                    try {
                        if (isRunning && hasBluetoothConnectPermission()) {
                            for (BluetoothDevice device : proxy.getConnectedDevices()) {
                                recordBluetooth(device, true, true);
                            }
                        }
                    } catch (SecurityException ignored) {
                        // 权限可能在异步回调到达之前被收回。
                    } finally {
                        adapter.closeProfileProxy(profile, proxy);
                    }
                }
                @Override public void onServiceDisconnected(int profile) {}
            };
            adapter.getProfileProxy(getApplicationContext(), listener, BluetoothProfile.A2DP);
            adapter.getProfileProxy(getApplicationContext(), listener, BluetoothProfile.HEADSET);
        } catch (SecurityException | IllegalStateException ignored) {
            // 仍可使用后续系统连接广播。
        }
    }

    private void handleBluetoothAcl(Intent intent, boolean connected) {
        BluetoothDevice device = Build.VERSION.SDK_INT >= 33
                ? intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice.class)
                : intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
        recordBluetooth(device, connected, false);
    }

    private void recordBluetooth(BluetoothDevice dev, boolean connected, boolean snapshot) {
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
        String key = addr.isEmpty() ? name : addr;
        if (connected) {
            if (connectedBtDevices.put(key, name) != null) return;
        } else {
            String previousName = connectedBtDevices.remove(key);
            if (previousName != null) name = previousName;
        }
        String action = snapshot ? "snapshot" : connected ? "connect" : "disconnect";
        recordLink(EventRecord.CAT_BLUETOOTH, action, name, addr,
                (connected ? "连接蓝牙: " : "断开蓝牙: ") + name,
                snapshot ? "开始记录时已连接" : connected ? "设备已连接" : "设备已断开");
    }

    private void recordLink(String category, String action, String name, String deviceId,
                            String title, String detail) {
        Map<String, String> fields = new HashMap<>();
        fields.put("action", action);
        fields.put("name", name);
        if (!deviceId.isEmpty()) fields.put("deviceId", deviceId);
        db.insertEvent(category, title, detail, null, null, new JSONObject(fields).toString());
        notifyUiRefresh();
    }

    private void registerWifiCallback() {
        if (connectivityManager == null) return;
        NetworkRequest req = new NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build();
        try {
            initialWifi = connectivityManager.getActiveNetwork();
            wifiCallback = Build.VERSION.SDK_INT >= 31
                    ? new WifiHistoryCallback(ConnectivityManager.NetworkCallback.FLAG_INCLUDE_LOCATION_INFO)
                    : new WifiHistoryCallback();
            connectivityManager.registerNetworkCallback(req, wifiCallback, handler);
        } catch (SecurityException ignored) {
            lastLocationStrategyNote = "无法读取 Wi-Fi 状态";
        }
    }

    // 回调在主线程串行处理。网络切换时，新网络可能先于旧网络的 onLost 到达。
    private final class WifiHistoryCallback extends ConnectivityManager.NetworkCallback {
        WifiHistoryCallback() { super(); }
        @android.annotation.TargetApi(31)
        WifiHistoryCallback(int flags) { super(flags); }

        @Override public void onAvailable(Network network) {
            trackedWifi = network;
        }

        @Override public void onCapabilitiesChanged(Network network, NetworkCapabilities caps) {
            if (!isRunning || !network.equals(trackedWifi)) return;
            WifiInfo info = Build.VERSION.SDK_INT >= 29 && caps.getTransportInfo() instanceof WifiInfo
                    ? (WifiInfo) caps.getTransportInfo() : null;
            String ssid = wifiName(info);
            if (ssid == null) ssid = readCurrentWifiSsid();
            if (ssid == null) {
                if (isOnWifi && network.equals(lastNamedNetwork)) return;
                ssid = "名称不可用";
            }
            lastNamedNetwork = network;
            if (isOnWifi && ssid.equals(currentWifiSsid)) return;
            boolean snapshot = network.equals(initialWifi);
            initialWifi = null;
            isOnWifi = true;
            currentWifiSsid = ssid;
            recordLink(EventRecord.CAT_WIFI, snapshot ? "snapshot" : "connect", ssid, "",
                    "连上 Wi-Fi: " + ssid, snapshot ? "开始记录时已连接" : "接入无线网络");
        }

        private Network lastNamedNetwork;

        @Override public void onLost(Network network) {
            if (!isRunning || !network.equals(trackedWifi)) return;
            trackedWifi = null;
            if (!isOnWifi) return;
            String prev = currentWifiSsid;
            isOnWifi = false;
            currentWifiSsid = "未连接";
            significantMotionSeen = true;
            recordLink(EventRecord.CAT_WIFI, "disconnect", prev, "", "断开 Wi-Fi: " + prev, "离开无线网络");
        }
    }

    private static String wifiName(WifiInfo info) {
        if (info == null || info.getSSID() == null) return null;
        String raw = info.getSSID();
        if (raw.startsWith("\"") && raw.endsWith("\"") && raw.length() >= 2) {
            raw = raw.substring(1, raw.length() - 1);
        }
        return raw.isEmpty() || WifiManager.UNKNOWN_SSID.equals(raw) ? null : raw;
    }

    @SuppressWarnings("deprecation")
    private String readCurrentWifiSsid() {
        try {
            WifiManager wifi = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            return wifi == null ? null : wifiName(wifi.getConnectionInfo());
        } catch (SecurityException ignored) {
            return null;
        }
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
                if (loc == null || activeFixListener != null) return;
                long now = System.currentTimeMillis();
                // Rate-limit passive piggyback to at most once every 30s
                if (now - lastLocationSampleTs < 30_000L) return;
                saveLocation(loc, "被动定位");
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
            if (activeFixListener != null) return;
            // 1. Piggyback already got a fresh fix recently
            if (now - lastLocationSampleTs < intervalMs - 10_000L) {
                lastLocationStrategyNote = "已有最近的定位";
                notifyUiRefresh();
                return;
            }
            // 2. Anchored on Wi-Fi -> zero GPS power
            if (prefs.isSkipOnWifi() && isOnWifi) {
                lastLocationStrategyNote = "已连接 Wi-Fi，已暂停主动定位";
                notifyUiRefresh();
                return;
            }
            // 3. Stillness gate via hardware step counter
            if (prefs.isSkipWhenStill() && !significantMotionSeen
                    && lastStepTotal >= 0 && Math.abs(lastStepTotal - stepSnapshotAtLastLoc) < 3f) {
                lastLocationStrategyNote = "静止中，已暂停主动定位";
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
            saveLocation(bestRecent, "最近定位");
            stepSnapshotAtLastLoc = lastStepTotal;
            significantMotionSeen = false;
            return;
        }

        activeFixListener = new LocationListener() {
            @Override
            public void onLocationChanged(Location loc) {
                if (loc == null || this != activeFixListener || (loc.getTime() > 0 && loc.getTime() <= lastFixTs)) return;
                cancelActiveFix();
                saveLocation(loc, sourceTag);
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
            AppPowerTracker.onGnssStart(this);
            lastLocationStrategyNote = "正在定位…";
            handler.postDelayed(activeFixTimeoutRunnable, ACTIVE_FIX_TIMEOUT_MS);
        } else {
            cancelActiveFix();
            lastLocationStrategyNote = "请开启系统定位";
        }
        notifyUiRefresh();
    }

    private void cancelActiveFix() {
        AppPowerTracker.onGnssEnd(this);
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
                if (l != null && l.getTime() > lastFixTs && (now - l.getTime()) <= maxAgeMs) {
                    if (best == null || l.getAccuracy() < best.getAccuracy()) {
                        best = l;
                    }
                }
            } catch (SecurityException denied) {
                return null;
            } catch (IllegalArgumentException unavailable) {
                // 部分设备没有网络定位提供方，继续检查下一个来源。
            }
        }
        return best;
    }

    private void saveLocation(Location loc, String sourceLabel) {
        long now = System.currentTimeMillis();
        long fixTs = loc.getTime() > 0 && loc.getTime() <= now ? loc.getTime() : now;
        if (fixTs <= lastFixTs) return;
        lastFixTs = fixTs;
        lastLocationSampleTs = now;
        String title = String.format(Locale.US, "%.5f, %.5f", loc.getLatitude(), loc.getLongitude());
        String detail = String.format(Locale.US, "%s · 精度 ±%.0fm · 速度 %.1fm/s",
                sourceLabel, loc.getAccuracy(), loc.hasSpeed() ? loc.getSpeed() : 0f);
        latestLocationSummary = title + " (" + sourceLabel + ")";
        lastLocationStrategyNote = "最近采样成功: " + sourceLabel;
        Map<String, Object> fields = new HashMap<>();
        fields.put("source", sourceLabel);
        fields.put("provider", loc.getProvider());
        if (loc.hasAccuracy()) fields.put("accuracy", loc.getAccuracy());
        if (loc.hasSpeed()) fields.put("speed", loc.getSpeed());
        db.insertAt(fixTs, EventRecord.CAT_LOCATION, title, detail, loc.getLatitude(), loc.getLongitude(),
                new JSONObject(fields).toString());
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
        notifyUiRefresh();
    }

    private void notifyUiRefresh() {
        Intent i = new Intent(ACTION_UI_REFRESH);
        i.setPackage(getPackageName());
        sendBroadcast(i);
    }

    @SuppressWarnings("deprecation")
    private Notification buildNotification() {
        Intent openIntent = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(this, 0, openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        return new Notification.Builder(this, CHANNEL_ID)
                .setContentTitle("足迹记录中")
                .setCategory(Notification.CATEGORY_SERVICE)
                .setShowWhen(false)
                .setLocalOnly(true)
                .setSmallIcon(com.qianxunslimg.ganlu.R.drawable.ic_status)
                .setColor(0xFF126AF3)
                .setPriority(Notification.PRIORITY_MIN)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(pi)
                .build();
    }

    private void createNotificationChannel() {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        // 旧渠道可能被系统缓存为 IMPORTANCE_LOW，删掉后重建为最低优先级。
        try {
            nm.deleteNotificationChannel(OLD_CHANNEL_ID);
        } catch (Throwable ignored) {}
        NotificationChannel ch = new NotificationChannel(
                CHANNEL_ID, "后台记录（可关闭）", NotificationManager.IMPORTANCE_MIN);
        ch.setDescription("静默显示后台记录状态，不提醒单条事件");
        ch.setSound(null, null);
        ch.enableVibration(false);
        ch.enableLights(false);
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
