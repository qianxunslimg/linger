package com.qianxunslimg.ganlu.data;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class EventDbHelper extends SQLiteOpenHelper {
    private static final String DB_NAME = "ganlu.db";
    private static final int DB_VERSION = 1;
    private static final String TABLE_EVENTS = "events";

    private static volatile EventDbHelper sInstance;

    public static EventDbHelper getInstance(Context context) {
        if (sInstance == null) {
            synchronized (EventDbHelper.class) {
                if (sInstance == null) {
                    sInstance = new EventDbHelper(context.getApplicationContext());
                }
            }
        }
        return sInstance;
    }

    private EventDbHelper(Context context) {
        super(context, DB_NAME, null, DB_VERSION);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE " + TABLE_EVENTS + " ("
                + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
                + "ts INTEGER NOT NULL,"
                + "category TEXT NOT NULL,"
                + "title TEXT NOT NULL,"
                + "detail TEXT,"
                + "lat REAL,"
                + "lon REAL,"
                + "extra_json TEXT"
                + ");");
        db.execSQL("CREATE INDEX idx_events_ts ON " + TABLE_EVENTS + " (ts DESC);");
        db.execSQL("CREATE INDEX idx_events_cat_ts ON " + TABLE_EVENTS + " (category, ts DESC);");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        // v1 initial schema
    }

    public long insertEvent(String category, String title, String detail) {
        return insertEvent(category, title, detail, null, null, null);
    }

    public long insertEvent(String category, String title, String detail,
                            Double lat, Double lon, String extraJson) {
        return insertAt(System.currentTimeMillis(), category, title, detail, lat, lon, extraJson);
    }

    public long insertAt(long timestamp, String category, String title, String detail,
                         Double lat, Double lon, String extraJson) {
        SQLiteDatabase db = getWritableDatabase();
        ContentValues cv = new ContentValues();
        cv.put("ts", timestamp);
        cv.put("category", category);
        cv.put("title", title);
        cv.put("detail", detail == null ? "" : detail);
        if (lat != null) cv.put("lat", lat);
        if (lon != null) cv.put("lon", lon);
        if (extraJson != null) cv.put("extra_json", extraJson);
        return db.insert(TABLE_EVENTS, null, cv);
    }

    public static long[] dayBounds(int dayOffset) {
        Calendar cal = Calendar.getInstance();
        cal.add(Calendar.DAY_OF_YEAR, dayOffset);
        cal.set(Calendar.HOUR_OF_DAY, 0);
        cal.set(Calendar.MINUTE, 0);
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);
        long start = cal.getTimeInMillis();
        cal.add(Calendar.DAY_OF_YEAR, 1);
        long end = cal.getTimeInMillis();
        return new long[]{start, end};
    }

    public List<EventRecord> queryEventsForDay(int dayOffset, String categoryFilter, int limit) {
        long[] bounds = dayBounds(dayOffset);
        List<EventRecord> list = new ArrayList<>();
        SQLiteDatabase db = getReadableDatabase();

        String selection;
        String[] args;
        if (categoryFilter == null || categoryFilter.isEmpty() || "ALL".equals(categoryFilter)) {
            selection = "ts >= ? AND ts < ?";
            args = new String[]{String.valueOf(bounds[0]), String.valueOf(bounds[1])};
        } else {
            selection = "ts >= ? AND ts < ? AND category = ?";
            args = new String[]{String.valueOf(bounds[0]), String.valueOf(bounds[1]), categoryFilter};
        }

        try (Cursor c = db.query(TABLE_EVENTS, null, selection, args, null, null, "ts DESC",
                limit > 0 ? String.valueOf(limit) : null)) {
            while (c.moveToNext()) {
                list.add(readRow(c));
            }
        }
        return list;
    }

    public List<EventRecord> queryRecentByCategory(String category, int limit) {
        List<EventRecord> list = new ArrayList<>();
        String selection = null;
        String[] args = null;
        if (category != null && !category.isEmpty() && !"ALL".equals(category)) {
            selection = "category = ?";
            args = new String[]{category};
        }
        try (Cursor c = getReadableDatabase().query(TABLE_EVENTS, null, selection, args,
                null, null, "ts DESC, id DESC", limit > 0 ? String.valueOf(limit) : null)) {
            while (c.moveToNext()) {
                list.add(readRow(c));
            }
        }
        return list;
    }

    public List<EventRecord> notifications(long start, long end, String keyword, boolean allDays, int limit) {
        // instr 按字面匹配，避免用户输入的 % 和 _ 变成 LIKE 通配符。
        String where = "category = 'NOTIF'";
        List<String> args = new ArrayList<>();
        if (!allDays) {
            where += " AND ts >= ? AND ts < ?";
            args.add(Long.toString(start));
            args.add(Long.toString(end));
        }
        if (!keyword.isEmpty()) {
            where += " AND (instr(lower(title),lower(?)) OR instr(lower(detail),lower(?))"
                    + " OR instr(lower(extra_json),lower(?)))";
            args.add(keyword);
            args.add(keyword);
            args.add(keyword);
        }
        List<EventRecord> result = new ArrayList<>();
        try (Cursor c = getReadableDatabase().query(TABLE_EVENTS, null, where, args.toArray(new String[0]),
                null, null, "ts DESC, id DESC", null)) {
            String term = keyword.toLowerCase(Locale.ROOT);
            while (c.moveToNext()) {
                EventRecord row = readRow(c);
                // extra_json 中还有 pkg 等字段名，搜索只匹配实际展示的应用名称。
                if (!term.isEmpty() && !row.title.toLowerCase(Locale.ROOT).contains(term)
                        && (row.detail == null || !row.detail.toLowerCase(Locale.ROOT).contains(term))) {
                    if (row.extraJson == null) continue;
                    try {
                        String app = new JSONObject(row.extraJson).optString("app", "");
                        if (!app.toLowerCase(Locale.ROOT).contains(term)) continue;
                    } catch (org.json.JSONException invalidMetadata) {
                        continue;
                    }
                }
                result.add(row);
                if (allDays && result.size() >= limit) break;
            }
        }
        return result;
    }

    // 一次取完整自然日。跨午夜的连接从上次启停边界恢复，不读通知正文或往日轨迹。
    public List<EventRecord> queryTimeline(long start, long end) {
        String sql = "SELECT * FROM events WHERE ts >= ? AND ts < ? "
                + "AND category IN ('LOCATION','WIFI','BLUETOOTH','SYSTEM') "
                + "UNION ALL SELECT * FROM events WHERE ts < ? AND category IN ('WIFI','BLUETOOTH') "
                + "AND ts >= COALESCE((SELECT MAX(ts) FROM events WHERE category='SYSTEM' AND ts < ?), 0) "
                + "ORDER BY ts ASC, id ASC";
        String from = Long.toString(start);
        List<EventRecord> records = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(sql, new String[]{from, Long.toString(end), from, from})) {
            while (c.moveToNext()) records.add(readRow(c));
        }
        return records;
    }

    public int[] getHourlyCountsForDay(int dayOffset) {
        long[] bounds = dayBounds(dayOffset);
        int[] hours = new int[24];
        SQLiteDatabase db = getReadableDatabase();
        Calendar cal = Calendar.getInstance();
        try (Cursor c = db.rawQuery(
                "SELECT ts FROM " + TABLE_EVENTS + " WHERE ts >= ? AND ts < ?",
                new String[]{String.valueOf(bounds[0]), String.valueOf(bounds[1])})) {
            while (c.moveToNext()) {
                cal.setTimeInMillis(c.getLong(0));
                int h = cal.get(Calendar.HOUR_OF_DAY);
                if (h >= 0 && h < 24) hours[h]++;
            }
        }
        return hours;
    }

    public EventRecord getLatestByCategory(String category) {
        SQLiteDatabase db = getReadableDatabase();
        try (Cursor c = db.query(TABLE_EVENTS, null, "category = ?", new String[]{category},
                null, null, "ts DESC", "1")) {
            if (c.moveToFirst()) {
                return readRow(c);
            }
        }
        return null;
    }

    public EventRecord getLatestEvent() {
        SQLiteDatabase db = getReadableDatabase();
        try (Cursor c = db.query(TABLE_EVENTS, null, null, null, null, null, "ts DESC", "1")) {
            if (c.moveToFirst()) {
                return readRow(c);
            }
        }
        return null;
    }

    public Map<String, Integer> getCategoryCountsForDay(int dayOffset) {
        long[] bounds = dayBounds(dayOffset);
        Map<String, Integer> map = new HashMap<>();
        SQLiteDatabase db = getReadableDatabase();
        try (Cursor c = db.rawQuery(
                "SELECT category, COUNT(*) FROM " + TABLE_EVENTS + " WHERE ts >= ? AND ts < ? GROUP BY category",
                new String[]{String.valueOf(bounds[0]), String.valueOf(bounds[1])})) {
            while (c.moveToNext()) {
                map.put(c.getString(0), c.getInt(1));
            }
        }
        return map;
    }

    public int getTotalCountForDay(int dayOffset) {
        long[] bounds = dayBounds(dayOffset);
        SQLiteDatabase db = getReadableDatabase();
        try (Cursor c = db.rawQuery(
                "SELECT COUNT(*) FROM " + TABLE_EVENTS + " WHERE ts >= ? AND ts < ?",
                new String[]{String.valueOf(bounds[0]), String.valueOf(bounds[1])})) {
            if (c.moveToFirst()) return c.getInt(0);
        }
        return 0;
    }

    public int getTotalCountAll() {
        SQLiteDatabase db = getReadableDatabase();
        try (Cursor c = db.rawQuery("SELECT COUNT(*) FROM " + TABLE_EVENTS, null)) {
            if (c.moveToFirst()) return c.getInt(0);
        }
        return 0;
    }

    public void clearAll() {
        getWritableDatabase().delete(TABLE_EVENTS, null, null);
    }

    public File exportDayToJson(Context context, int dayOffset) throws Exception {
        List<EventRecord> records = queryEventsForDay(dayOffset, "ALL", 0);
        SimpleDateFormat dayFmt = new SimpleDateFormat("yyyyMMdd", Locale.US);
        SimpleDateFormat isoFmt = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSZ", Locale.US);
        Calendar cal = Calendar.getInstance();
        cal.add(Calendar.DAY_OF_YEAR, dayOffset);
        String dayStr = dayFmt.format(cal.getTime());

        JSONObject root = new JSONObject();
        root.put("app", "ganlu");
        root.put("day", dayStr);
        root.put("exported_at", isoFmt.format(new Date()));
        root.put("count", records.size());

        JSONArray arr = new JSONArray();
        for (EventRecord r : records) {
            JSONObject o = new JSONObject();
            o.put("id", r.id);
            o.put("ts", r.timestamp);
            o.put("time", isoFmt.format(new Date(r.timestamp)));
            o.put("category", r.category);
            o.put("title", r.title);
            o.put("detail", r.detail);
            if (r.lat != null) o.put("lat", r.lat);
            if (r.lon != null) o.put("lon", r.lon);
            if (r.extraJson != null) o.put("extra", r.extraJson);
            arr.put(o);
        }
        root.put("events", arr);

        File dir = context.getExternalFilesDir("exports");
        if (dir == null) dir = context.getFilesDir();
        if (!dir.exists()) dir.mkdirs();

        File out = new File(dir, "ganlu-" + dayStr + ".json");
        try (FileOutputStream fos = new FileOutputStream(out)) {
            fos.write(root.toString(2).getBytes(StandardCharsets.UTF_8));
        }
        return out;
    }

    private EventRecord readRow(Cursor c) {
        long id = c.getLong(c.getColumnIndexOrThrow("id"));
        long ts = c.getLong(c.getColumnIndexOrThrow("ts"));
        String cat = c.getString(c.getColumnIndexOrThrow("category"));
        String title = c.getString(c.getColumnIndexOrThrow("title"));
        String detail = c.getString(c.getColumnIndexOrThrow("detail"));
        int latIdx = c.getColumnIndexOrThrow("lat");
        int lonIdx = c.getColumnIndexOrThrow("lon");
        Double lat = c.isNull(latIdx) ? null : c.getDouble(latIdx);
        Double lon = c.isNull(lonIdx) ? null : c.getDouble(lonIdx);
        String extra = c.getString(c.getColumnIndexOrThrow("extra_json"));
        return new EventRecord(id, ts, cat, title, detail, lat, lon, extra);
    }
}
