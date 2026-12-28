package com.leyutek.nibpmonitor.data;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;

import com.leyutek.nibpmonitor.util.DateRanges;

import java.util.ArrayList;
import java.util.List;

/**
 * Synchronous CRUD for measurement rows. Failures are thrown, not swallowed;
 * UI code must reach this DAO through HealthRepository's single-thread queue.
 */
public class MeasurementDao {
    public static final String TABLE = "measurement";
    static final String COL_ID = "id";
    static final String COL_PATIENT_ID = "patient_id";
    static final String COL_MEASURED_AT = "measured_at";
    static final String COL_TEMP1 = "temp1";
    static final String COL_TEMP2 = "temp2";
    static final String COL_TEMP1_LEAD = "temp1_lead";
    static final String COL_TEMP2_LEAD = "temp2_lead";
    static final String COL_SYS = "sys";
    static final String COL_DIA = "dia";
    static final String COL_MAP = "map";
    static final String COL_PULSE_RATE = "pulse_rate";
    static final String COL_HAS_NIBP = "has_nibp";
    static final String COL_CREATED_AT = "created_at";

    private final AppDatabase database;

    public MeasurementDao(AppDatabase database) {
        if (database == null) throw new IllegalArgumentException("database == null");
        this.database = database;
    }

    /** Returns the new row id (always > 0) or throws on failure. */
    public long insert(Measurement measurement) {
        return insert(database.getWritableDatabase(), measurement);
    }

    long insert(SQLiteDatabase db, Measurement measurement) {
        if (measurement == null) throw new IllegalArgumentException("measurement == null");
        return db.insertOrThrow(TABLE, null, valuesFor(measurement));
    }

    /** Inserts all rows atomically. Returns the number of inserted rows. */
    public int insertBatch(List<Measurement> measurements) {
        if (measurements == null) throw new IllegalArgumentException("measurements == null");
        SQLiteDatabase db = database.getWritableDatabase();
        db.beginTransaction();
        try {
            int inserted = insertBatch(db, measurements);
            db.setTransactionSuccessful();
            return inserted;
        } finally {
            db.endTransaction();
        }
    }

    int insertBatch(SQLiteDatabase db, List<Measurement> measurements) {
        int inserted = 0;
        for (Measurement measurement : measurements) {
            insert(db, measurement);
            inserted++;
        }
        return inserted;
    }

    /** Returns the number of updated rows; zero means the id did not exist. */
    public int update(Measurement measurement) {
        if (measurement == null) throw new IllegalArgumentException("measurement == null");
        if (measurement.getId() <= 0) throw new IllegalArgumentException("measurement id must be > 0");
        return database.getWritableDatabase().update(TABLE, valuesFor(measurement),
                COL_ID + " = ?", new String[]{String.valueOf(measurement.getId())});
    }

    /** Returns the number of deleted rows; child alarms/waveforms cascade. */
    public int delete(long id) {
        return database.getWritableDatabase().delete(TABLE, COL_ID + " = ?",
                new String[]{String.valueOf(id)});
    }

    public Measurement queryById(long id) {
        SQLiteDatabase db = database.getReadableDatabase();
        Cursor cursor = db.query(TABLE, null, COL_ID + " = ?",
                new String[]{String.valueOf(id)}, null, null, null, "1");
        try {
            return cursor.moveToFirst() ? read(cursor) : null;
        } finally {
            cursor.close();
        }
    }

    /** Newest first; callers that draw a time axis should sort ascending. */
    public List<Measurement> queryAll() {
        SQLiteDatabase db = database.getReadableDatabase();
        Cursor cursor = db.query(TABLE, null, null, null, null, null,
                COL_MEASURED_AT + " DESC, " + COL_ID + " DESC");
        try {
            return readAll(cursor);
        } finally {
            cursor.close();
        }
    }

    /** Rows whose measured_at is in [startInclusive, endExclusive), newest first. */
    public List<Measurement> queryByRange(long startInclusive, long endExclusive) {
        SQLiteDatabase db = database.getReadableDatabase();
        Cursor cursor = db.query(TABLE, null,
                COL_MEASURED_AT + " >= ? AND " + COL_MEASURED_AT + " < ?",
                new String[]{String.valueOf(startInclusive), String.valueOf(endExclusive)},
                null, null, COL_MEASURED_AT + " DESC, " + COL_ID + " DESC");
        try {
            return readAll(cursor);
        } finally {
            cursor.close();
        }
    }

    public List<Measurement> queryByDay(long dayStartMillis) {
        return queryByRange(dayStartMillis, DateRanges.endExclusive(dayStartMillis));
    }

    public long count() {
        return DatabaseUtils.queryNumEntries(database.getReadableDatabase(), TABLE);
    }

    /** Same count inside an existing transaction (demo-data empty-library gate). */
    long count(SQLiteDatabase db) {
        return DatabaseUtils.queryNumEntries(db, TABLE);
    }

    private static ContentValues valuesFor(Measurement m) {
        ContentValues values = new ContentValues();
        if (m.getPatientId() == null) {
            values.putNull(COL_PATIENT_ID);
        } else {
            values.put(COL_PATIENT_ID, m.getPatientId());
        }
        values.put(COL_MEASURED_AT, m.getMeasuredAt());
        values.put(COL_TEMP1, m.getTemp1());
        values.put(COL_TEMP2, m.getTemp2());
        values.put(COL_TEMP1_LEAD, m.isTemp1Lead() ? 1 : 0);
        values.put(COL_TEMP2_LEAD, m.isTemp2Lead() ? 1 : 0);
        values.put(COL_SYS, m.getSys());
        values.put(COL_DIA, m.getDia());
        values.put(COL_MAP, m.getMap());
        values.put(COL_PULSE_RATE, m.getPulseRate());
        values.put(COL_HAS_NIBP, m.hasNibp() ? 1 : 0);
        values.put(COL_CREATED_AT, m.getCreatedAt());
        return values;
    }

    private static List<Measurement> readAll(Cursor cursor) {
        List<Measurement> result = new ArrayList<Measurement>();
        while (cursor.moveToNext()) {
            result.add(read(cursor));
        }
        return result;
    }

    private static Measurement read(Cursor c) {
        return Measurement.builder()
                .id(c.getLong(c.getColumnIndexOrThrow(COL_ID)))
                .patientId(c.isNull(c.getColumnIndexOrThrow(COL_PATIENT_ID))
                        ? null : c.getString(c.getColumnIndexOrThrow(COL_PATIENT_ID)))
                .measuredAt(c.getLong(c.getColumnIndexOrThrow(COL_MEASURED_AT)))
                .temp1(c.getFloat(c.getColumnIndexOrThrow(COL_TEMP1)))
                .temp2(c.getFloat(c.getColumnIndexOrThrow(COL_TEMP2)))
                .temp1Lead(c.getInt(c.getColumnIndexOrThrow(COL_TEMP1_LEAD)) != 0)
                .temp2Lead(c.getInt(c.getColumnIndexOrThrow(COL_TEMP2_LEAD)) != 0)
                .sys(c.getInt(c.getColumnIndexOrThrow(COL_SYS)))
                .dia(c.getInt(c.getColumnIndexOrThrow(COL_DIA)))
                .map(c.getInt(c.getColumnIndexOrThrow(COL_MAP)))
                .pulseRate(c.getInt(c.getColumnIndexOrThrow(COL_PULSE_RATE)))
                .hasNibp(c.getInt(c.getColumnIndexOrThrow(COL_HAS_NIBP)) != 0)
                .createdAt(c.getLong(c.getColumnIndexOrThrow(COL_CREATED_AT)))
                .build();
    }
}
