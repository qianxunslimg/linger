package com.qianxunslimg.ganlu.data;

public class EventRecord {
    public static final String CAT_LOCATION = "LOCATION";
    public static final String CAT_BLUETOOTH = "BLUETOOTH";
    public static final String CAT_WIFI = "WIFI";
    public static final String CAT_BATTERY = "BATTERY";
    public static final String CAT_SCREEN = "SCREEN";
    public static final String CAT_BAROMETER = "BAROMETER";
    public static final String CAT_NOTIF = "NOTIF";
    public static final String CAT_IR = "IR";
    public static final String CAT_SYSTEM = "SYSTEM";

    public final long id;
    public final long timestamp;
    public final String category;
    public final String title;
    public final String detail;
    public final Double lat;
    public final Double lon;
    public final String extraJson;

    public EventRecord(long id, long timestamp, String category, String title,
                       String detail, Double lat, Double lon, String extraJson) {
        this.id = id;
        this.timestamp = timestamp;
        this.category = category;
        this.title = title;
        this.detail = detail;
        this.lat = lat;
        this.lon = lon;
        this.extraJson = extraJson;
    }

    public static String categoryLabel(String cat) {
        if (CAT_LOCATION.equals(cat)) return "定位";
        if (CAT_BLUETOOTH.equals(cat)) return "蓝牙";
        if (CAT_WIFI.equals(cat)) return "Wi-Fi";
        if (CAT_BATTERY.equals(cat)) return "电池";
        if (CAT_SCREEN.equals(cat)) return "亮屏";
        if (CAT_BAROMETER.equals(cat)) return "气压";
        if (CAT_NOTIF.equals(cat)) return "通知";
        if (CAT_IR.equals(cat)) return "红外";
        return "系统";
    }

    public static int categoryColor(String cat) {
        if (CAT_LOCATION.equals(cat)) return 0xFF22D3EE;   // cyan
        if (CAT_BLUETOOTH.equals(cat)) return 0xFF60A5FA;  // blue
        if (CAT_WIFI.equals(cat)) return 0xFF34D399;       // emerald
        if (CAT_BATTERY.equals(cat)) return 0xFFFBBF24;    // amber
        if (CAT_SCREEN.equals(cat)) return 0xFFA78BFA;     // violet
        if (CAT_BAROMETER.equals(cat)) return 0xFF2DD4BF;  // teal
        if (CAT_NOTIF.equals(cat)) return 0xFFF472B6;      // pink
        if (CAT_IR.equals(cat)) return 0xFFFB7185;         // rose
        return 0xFF94A3B8;                                 // slate
    }
}
