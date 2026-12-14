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
        SQLiteDatabase db = getWritableDatabase();
        ContentValues cv = new ContentValues();
        cv.put("ts", System.currentTimeMillis());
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

    public List<EventRecord> searchEvents(int dayOffset, String categoryFilter, String keyword, int limit) {
        if (keyword == null || keyword.trim().isEmpty()) {
            return queryEventsForDay(dayOffset, categoryFilter, limit);
        }
        String kw = "%" + keyword.trim() + "%";
        List<EventRecord> list = new ArrayList<>();
        SQLiteDatabase db = getReadableDatabase();
        String selection;
        String[] args;
        if (categoryFilter == null || categoryFilter.isEmpty() || "ALL".equals(categoryFilter)) {
            selection = "(title LIKE ? OR detail LIKE ?)";
            args = new String[]{kw, kw};
        } else {
            selection = "category = ? AND (title LIKE ? OR detail LIKE ?)";
            args = new String[]{categoryFilter, kw, kw};
        }
        try (Cursor c = db.query(TABLE_EVENTS, null, selection, args, null, null, "ts DESC",
                limit > 0 ? String.valueOf(limit) : null)) {
            while (c.moveToNext()) {
                list.add(readRow(c));
            }
        }
        return list;
    }

    public List<EventRecord> queryLocationsForDay(int dayOffset) {
        long[] bounds = dayBounds(dayOffset);
        List<EventRecord> list = new ArrayList<>();
        SQLiteDatabase db = getReadableDatabase();
        try (Cursor c = db.query(TABLE_EVENTS, null,
                "ts >= ? AND ts < ? AND category = ? AND lat IS NOT NULL AND lon IS NOT NULL",
                new String[]{String.valueOf(bounds[0]), String.valueOf(bounds[1]), EventRecord.CAT_LOCATION},
                null, null, "ts ASC", "500")) {
            while (c.moveToNext()) {
                list.add(readRow(c));
            }
        }
        return list;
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
