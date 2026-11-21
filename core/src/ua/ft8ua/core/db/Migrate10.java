package ua.ft8ua.core.db;

import java.util.*;

/**
 * Перенесення з бази 1.0.x (формат даних, без коду 1.0): журнал QSLTable (з полем dxcc FT8UA), config, стежені позивні,
 * позивний→локатор, налаштування FT8UA (Android-налаштування «ua_mods» — оболонка передає мапою).
 * Усе в одній транзакції; повторний запуск не дублює (позначка migrated_from_10).
 */
public final class Migrate10 {
    private Migrate10() { }

    public static final class Report {
        public long qsoOld, qsoNew, config, follow, grids, prefs, emptyCall;
        public boolean skipped;
        public final List<String> notes = new ArrayList<String>();
        @Override public String toString() {
            return skipped ? "уже перенесено раніше" : "QSO " + qsoOld + " → " + qsoNew + (emptyCall > 0 ? " (з них без позивного " + emptyCall + ")" : "") + ", налаштування " + config + "+" + prefs + ", стежені " + follow + ", локатори " + grids + (notes.isEmpty() ? "" : ", " + notes);
        }
    }

    static boolean hasTable(Db d, String t) { return !d.query("SELECT name FROM sqlite_master WHERE type='table' AND name=?", t).isEmpty(); }

    static Set<String> columns(Db d, String t) {
        Set<String> s = new HashSet<String>();
        for (Object[] r : d.query("PRAGMA table_info(" + t + ")")) s.add(String.valueOf(r[1]).toLowerCase(Locale.ROOT));
        return s;
    }

    static String str(Object o) { return o == null ? null : String.valueOf(o); }

    public static Report run(final Db old, final LogStore dst, final Map<String, ?> uaPrefs, final long now) {
        final Report rep = new Report();
        dst.create();
        if ("1".equals(dst.setting("migrated_from_10"))) { rep.skipped = true; return rep; }
        dst.db.tx(new Runnable() {
            public void run() {
                if (hasTable(old, "QSLTable")) {
                    Set<String> cols = columns(old, "QSLTable");
                    boolean hasDxcc = cols.contains("dxcc");
                    String sel = "SELECT id, call, gridsquare, mode, rst_sent, rst_rcvd, qso_date, time_on, qso_date_off, time_off, band, freq,"
                            + " station_callsign, my_gridsquare, comment, isQSL, isLotW_QSL, isLotW_import" + (hasDxcc ? ", dxcc" : "") + " FROM QSLTable ORDER BY id";
                    final long[] n = {0};
                    final boolean dx = hasDxcc;
                    old.each(sel, new Db.Row() { public void on(Object[] r) {
                        rep.qsoOld++;
                        String call = str(r[1]);
                        if (call == null || call.trim().isEmpty()) { rep.emptyCall++; call = call == null ? "" : call; } // не губимо жодного запису
                        LogStore.Qso q = new LogStore.Qso();
                        q.legacyId = r[0] == null ? null : ((Number) r[0]).longValue();
                        q.call = call; q.grid = str(r[2]); q.mode = str(r[3]); q.rstSent = str(r[4]); q.rstRcvd = str(r[5]);
                        q.date = str(r[6]); q.timeOn = str(r[7]); q.dateOff = str(r[8]); q.timeOff = str(r[9]); q.band = str(r[10]); q.freq = str(r[11]);
                        q.station = str(r[12]); q.myGrid = str(r[13]); q.comment = str(r[14]);
                        q.qsl = num(r[15]) != 0; q.lotw = num(r[16]) != 0; q.lotwImport = num(r[17]) != 0;
                        if (dx && r[18] != null) q.dxcc = (int) num(r[18]);
                        dst.add(q, now);
                        n[0]++;
                    } });
                    rep.qsoNew = n[0];
                }
                if (hasTable(old, "config")) for (Object[] r : old.query("SELECT KeyName, Value FROM config ORDER BY id")) {
                    if (r[0] == null) continue;
                    dst.setSetting("v1." + r[0], str(r[1])); // старі назви ключів — з префіксом; оболонка 2.0 зчитує потрібні
                    rep.config++;
                }
                if (hasTable(old, "followCallsigns")) for (Object[] r : old.query("SELECT callsign FROM followCallsigns")) {
                    if (r[0] == null) continue;
                    dst.db.exec("INSERT OR IGNORE INTO follow (call) VALUES (?)", str(r[0]));
                    rep.follow++;
                }
                if (hasTable(old, "CallsignQTH")) for (Object[] r : old.query("SELECT callsign, grid, updateTime FROM CallsignQTH")) {
                    if (r[0] == null) continue;
                    dst.db.exec("INSERT OR REPLACE INTO call_grid (call, grid, updated_at) VALUES (?,?,?)", str(r[0]), str(r[1]), r[2] == null ? 0L : num(r[2]));
                    rep.grids++;
                }
                if (uaPrefs != null) for (Map.Entry<String, ?> e : uaPrefs.entrySet()) {
                    Object v = e.getValue();
                    dst.setSetting("ua." + e.getKey(), v == null ? null : (v instanceof Set ? join((Set<?>) v) : String.valueOf(v)));
                    rep.prefs++;
                }
                dst.setSetting("migrated_from_10", "1");
                dst.setSetting("migrated_at", String.valueOf(now));
            }
        });
        return rep;
    }

    static long num(Object o) {
        if (o == null) return 0;
        if (o instanceof Number) return ((Number) o).longValue();
        try { return Long.parseLong(String.valueOf(o).trim()); } catch (NumberFormatException e) { return 0; }
    }

    static String join(Set<?> s) {
        StringBuilder b = new StringBuilder();
        for (Object o : new TreeSet<Object>(s)) { if (b.length() > 0) b.append('\u001F'); b.append(o); }
        return b.toString();
    }
}
