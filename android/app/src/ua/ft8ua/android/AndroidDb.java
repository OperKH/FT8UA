package ua.ft8ua.android;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import ua.ft8ua.core.db.Db;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Db для Android: android.database.sqlite. */
public final class AndroidDb implements Db {
    final SQLiteDatabase d;

    public AndroidDb(String path) { d = SQLiteDatabase.openOrCreateDatabase(path, null); }
    public AndroidDb(String path, boolean readOnly) { d = SQLiteDatabase.openDatabase(path, null, readOnly ? SQLiteDatabase.OPEN_READONLY : SQLiteDatabase.OPEN_READWRITE); }

    static Object[] args(Object[] a) {
        Object[] o = new Object[a.length];
        for (int i = 0; i < a.length; i++) o[i] = a[i] instanceof Boolean ? (((Boolean) a[i]) ? 1L : 0L) : a[i];
        return o;
    }

    public void exec(String sql, Object... a) {
        String u = sql.trim().toUpperCase(Locale.ROOT);
        if (u.startsWith("PRAGMA") || a.length == 0) {
            if (u.startsWith("PRAGMA") && !u.contains("=")) { Cursor c = d.rawQuery(sql, null); c.moveToFirst(); c.close(); return; }
            d.execSQL(sql);
        } else d.execSQL(sql, args(a));
    }

    public List<Object[]> query(String sql, Object... a) {
        final List<Object[]> out = new ArrayList<Object[]>();
        each(sql, new Row() { public void on(Object[] r) { out.add(r); } }, a);
        return out;
    }

    public void each(String sql, Row row, Object... a) {
        // rawQuery приймає лише рядки: числові параметри SQLite порівнює з урахуванням типу — підставляємо їх як літерали
        StringBuilder b = new StringBuilder(sql.length() + 16);
        List<String> sa = new ArrayList<String>();
        int k = 0;
        for (int i = 0; i < sql.length(); i++) {
            char ch = sql.charAt(i);
            if (ch == '?' && k < a.length) {
                Object v = a[k++];
                if (v instanceof Number) b.append(((Number) v).longValue() == ((Number) v).doubleValue() ? String.valueOf(((Number) v).longValue()) : String.valueOf(((Number) v).doubleValue()));
                else if (v == null) b.append("NULL");
                else { b.append('?'); sa.add(String.valueOf(v)); }
            } else b.append(ch);
        }
        Cursor c = d.rawQuery(b.toString(), sa.toArray(new String[0]));
        try {
            int n = c.getColumnCount();
            while (c.moveToNext()) {
                Object[] r = new Object[n];
                for (int i = 0; i < n; i++) {
                    switch (c.getType(i)) {
                        case Cursor.FIELD_TYPE_NULL: r[i] = null; break;
                        case Cursor.FIELD_TYPE_INTEGER: r[i] = c.getLong(i); break;
                        case Cursor.FIELD_TYPE_FLOAT: r[i] = c.getDouble(i); break;
                        case Cursor.FIELD_TYPE_BLOB: r[i] = c.getBlob(i); break;
                        default: r[i] = c.getString(i);
                    }
                }
                row.on(r);
            }
        } finally { c.close(); }
    }

    public void tx(Runnable r) {
        if (d.inTransaction()) { r.run(); return; }
        d.beginTransaction();
        try { r.run(); d.setTransactionSuccessful(); } finally { d.endTransaction(); }
    }

    public void close() { d.close(); }
}
