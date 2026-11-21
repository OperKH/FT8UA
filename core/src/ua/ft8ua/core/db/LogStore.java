package ua.ft8ua.core.db;

import java.security.SecureRandom;
import java.util.*;

/**
 * Власна база FT8UA 2.0: журнал QSO, налаштування, стежені позивні, позивний→локатор.
 * Кожне QSO має uuid і час зміни; видалення — позначка deleted (основа для синхронізації телефон ↔ ПК).
 * Версія схеми — PRAGMA user_version.
 */
public final class LogStore {
    public static final int SCHEMA = 1;
    final Db db;
    static final SecureRandom RND = new SecureRandom();

    public LogStore(Db db) { this.db = db; }

    public void create() {
        int v = version();
        if (v >= SCHEMA) return;
        db.tx(new Runnable() {
            public void run() {
                db.exec("CREATE TABLE IF NOT EXISTS qso (id INTEGER PRIMARY KEY AUTOINCREMENT, uuid TEXT NOT NULL UNIQUE,"
                        + " call TEXT NOT NULL, grid TEXT, mode TEXT, submode TEXT, rst_sent TEXT, rst_rcvd TEXT,"
                        + " qso_date TEXT, time_on TEXT, qso_date_off TEXT, time_off TEXT, band TEXT, freq TEXT,"
                        + " station_callsign TEXT, my_grid TEXT, comment TEXT, dxcc INTEGER,"
                        + " qsl_rcvd INTEGER NOT NULL DEFAULT 0, lotw_rcvd INTEGER NOT NULL DEFAULT 0, lotw_import INTEGER NOT NULL DEFAULT 0,"
                        + " updated_at INTEGER NOT NULL, deleted INTEGER NOT NULL DEFAULT 0, legacy_id INTEGER)");
                db.exec("CREATE INDEX IF NOT EXISTS qso_call ON qso(call)");
                db.exec("CREATE INDEX IF NOT EXISTS qso_time ON qso(qso_date, time_on)");
                                db.exec("CREATE TABLE IF NOT EXISTS settings (key TEXT PRIMARY KEY, value TEXT)");
                db.exec("CREATE TABLE IF NOT EXISTS follow (call TEXT PRIMARY KEY)");
                db.exec("CREATE TABLE IF NOT EXISTS call_grid (call TEXT PRIMARY KEY, grid TEXT, updated_at INTEGER)");
                db.exec("PRAGMA user_version = " + SCHEMA);
            }
        });
    }

    public int version() {
        List<Object[]> r = db.query("PRAGMA user_version");
        return r.isEmpty() || r.get(0)[0] == null ? 0 : ((Number) r.get(0)[0]).intValue();
    }

    /** Унікальний ідентифікатор QSO: 128 випадкових біт, 22 символи base64url (коротше за класичний UUID — менша база). */
    public static String newUuid() {
        byte[] b = new byte[16];
        RND.nextBytes(b);
        final String A = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_";
        StringBuilder s = new StringBuilder(22);
        int buf = 0, bits = 0;
        for (byte x : b) {
            buf = (buf << 8) | (x & 0xFF);
            bits += 8;
            while (bits >= 6) { bits -= 6; s.append(A.charAt((buf >> bits) & 63)); }
        }
        if (bits > 0) s.append(A.charAt((buf << (6 - bits)) & 63));
        return s.toString();
    }

    /** Поля QSO (ADIF-назви). */
    public static final class Qso {
        public String uuid, call, grid, mode, submode, rstSent, rstRcvd, date, timeOn, dateOff, timeOff, band, freq, station, myGrid, comment;
        public Integer dxcc;
        public boolean qsl, lotw, lotwImport, deleted;
        public long updatedAt;
        public Long legacyId;
    }

    public void add(Qso q, long now) {
        if (q.uuid == null) q.uuid = newUuid();
        q.updatedAt = now;
        db.exec("INSERT INTO qso (uuid, call, grid, mode, submode, rst_sent, rst_rcvd, qso_date, time_on, qso_date_off, time_off, band, freq,"
                        + " station_callsign, my_grid, comment, dxcc, qsl_rcvd, lotw_rcvd, lotw_import, updated_at, deleted, legacy_id)"
                        + " VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                q.uuid, q.call, q.grid, q.mode, q.submode, q.rstSent, q.rstRcvd, q.date, q.timeOn, q.dateOff, q.timeOff, q.band, q.freq,
                q.station, q.myGrid, q.comment, q.dxcc == null ? null : (long) q.dxcc, q.qsl ? 1L : 0L, q.lotw ? 1L : 0L, q.lotwImport ? 1L : 0L,
                q.updatedAt, q.deleted ? 1L : 0L, q.legacyId);
    }

    public long count(boolean withDeleted) {
        List<Object[]> r = db.query("SELECT COUNT(*) FROM qso" + (withDeleted ? "" : " WHERE deleted = 0"));
        return ((Number) r.get(0)[0]).longValue();
    }

    /** Видалення — позначкою (щоб синхронізація не «воскресила» QSO). */
    public void delete(String uuid, long now) { db.exec("UPDATE qso SET deleted = 1, updated_at = ? WHERE uuid = ?", now, uuid); }

    public String setting(String k) {
        List<Object[]> r = db.query("SELECT value FROM settings WHERE key = ?", k);
        return r.isEmpty() ? null : (String) r.get(0)[0];
    }

    public void setSetting(String k, String v) { db.exec("INSERT OR REPLACE INTO settings (key, value) VALUES (?, ?)", k, v); }
}
