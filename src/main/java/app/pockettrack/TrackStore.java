package app.pockettrack;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.graphics.PointF;

import java.util.ArrayList;

final class TrackStore extends SQLiteOpenHelper {
    static final class Route {
        final ArrayList<PointF> points = new ArrayList<>();
        long durationMs;
        long gapMs;
        int state;
        double stride;
    }

    TrackStore(Context context) {
        super(context, "routes.db", null, 1);
    }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE routes (id INTEGER PRIMARY KEY, stride REAL NOT NULL,"
                + " duration INTEGER NOT NULL DEFAULT 0, state INTEGER NOT NULL DEFAULT 0,"
                + " gap INTEGER NOT NULL DEFAULT 0)");
        db.execSQL("CREATE TABLE points (id INTEGER PRIMARY KEY, route INTEGER NOT NULL,"
                + " x REAL NOT NULL, y REAL NOT NULL, time INTEGER NOT NULL)");
    }

    @Override public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        throw new IllegalStateException("Unsupported route database version");
    }

    long start(double stride) {
        ContentValues values = new ContentValues();
        values.put("stride", stride);
        return getWritableDatabase().insertOrThrow("routes", null, values);
    }

    void append(long route, double x, double y, long elapsedMs) {
        ContentValues values = new ContentValues();
        values.put("route", route);
        values.put("x", x);
        values.put("y", y);
        values.put("time", elapsedMs);
        getWritableDatabase().insertOrThrow("points", null, values);
    }

    void finish(long id, long durationMs, long gapMs, boolean completed) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            ContentValues values = new ContentValues();
            values.put("duration", durationMs);
            values.put("gap", gapMs);
            values.put("state", completed ? 1 : 2);
            String[] route = {Long.toString(id)};
            db.update("routes", values, "id=?", route);
            if (completed) {
                db.delete("points", "route<?", route);
                db.delete("routes", "id<?", route);
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    Route latest() {
        SQLiteDatabase db = getReadableDatabase();
        try (Cursor record = db.rawQuery(
                "SELECT id,stride,duration,state,gap FROM routes ORDER BY id DESC LIMIT 1", null)) {
            if (!record.moveToFirst()) return null;
            Route route = new Route();
            route.stride = record.getDouble(1);
            route.durationMs = record.getLong(2);
            route.state = record.getInt(3);
            route.gapMs = record.getLong(4);
            route.points.add(new PointF(0, 0));
            try (Cursor points = db.rawQuery("SELECT x,y,time FROM points WHERE route=? ORDER BY id",
                    new String[]{record.getString(0)})) {
                while (points.moveToNext()) {
                    route.points.add(new PointF(points.getFloat(0), points.getFloat(1)));
                    route.durationMs = Math.max(route.durationMs, points.getLong(2));
                }
            }
            return route;
        }
    }
}
