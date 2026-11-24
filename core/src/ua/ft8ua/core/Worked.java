package ua.ft8ua.core;

import java.text.SimpleDateFormat;
import java.util.*;

/**
 * Мітки біля відправника в ефірі (1.0 UaMods.tagFor / Extras.newness): «вже є» — з цим позивним уже є QSO на цьому
 * діапазоні; «нова країна» — країни зовсім немає в журналі; «нова на діапазоні» — країни на діапазоні ще не було; «сьогодні ще ні» —
 * за останню добу з країною QSO не було. Поки журнал не прочитано — без мітки. Перечитування у фоні: нові QSO,
 * нова доба UTC або раз на 10 хв.
 */
final class Worked {
    private final App app;
    private volatile Map<String, Set<Integer>> dxBand = null;   // діапазон → DXCC
    private volatile Set<Integer> dxAll = null, dxDay = null;
    private volatile Set<String> callBand = null;              // «ПОЗИВНИЙ|20m»
    private volatile long at;
    private volatile int seq = -1;
    private volatile String day = "";
    private volatile boolean busy;

    Worked(App app) { this.app = app; }

    static String utcDay(long t) { SimpleDateFormat f = new SimpleDateFormat("yyyyMMdd", Locale.ROOT); f.setTimeZone(TimeZone.getTimeZone("UTC")); return f.format(new Date(t)); }

    void refresh(final boolean force) {
        long now = System.currentTimeMillis();
        String d = utcDay(now);
        if (busy) return;
        if (!force && seq == app.qsoSeq && d.equals(day) && now - at < 600000) return;
        busy = true;
        final int s0 = app.qsoSeq;
        Bg.start(new Runnable() {
            public void run() {
                try {
                    final Map<String, Set<Integer>> band = new HashMap<String, Set<Integer>>();
                    final Set<Integer> all = new HashSet<Integer>(), dayS = new HashSet<Integer>();
                    final Set<String> cb = new HashSet<String>();
                    SimpleDateFormat f = new SimpleDateFormat("yyyyMMddHHmmss", Locale.ROOT);
                    f.setTimeZone(TimeZone.getTimeZone("UTC"));
                    final String since = f.format(new Date(System.currentTimeMillis() - 24 * 3600 * 1000L));
                    final Cty cty = app.cty();
                    app.db.each("SELECT call, band, qso_date, time_on, dxcc FROM qso WHERE deleted = 0", new ua.ft8ua.core.db.Db.Row() {
                        public void on(Object[] r) {
                            String call = r[0] == null ? "" : String.valueOf(r[0]).toUpperCase(Locale.ROOT).trim();
                            String b = r[1] == null ? "" : String.valueOf(r[1]).toLowerCase(Locale.ROOT).trim();
                            cb.add(Station.baseCall(call) + "|" + b);
                            int dx = r[4] == null ? 0 : ((Number) r[4]).intValue();
                            if (dx <= 0) dx = cty.dxcc(call);
                            if (dx <= 0) return;
                            all.add(dx);
                            Set<Integer> s = band.get(b);
                            if (s == null) { s = new HashSet<Integer>(); band.put(b, s); }
                            s.add(dx);
                            String dt = (r[2] == null ? "" : String.valueOf(r[2]).trim()) + pad6(r[3] == null ? "" : String.valueOf(r[3]).trim());
                            if (dt.compareTo(since) >= 0) dayS.add(dx);
                        }
                    });
                    dxBand = band; dxAll = all; dxDay = dayS; callBand = cb;
                    seq = s0; day = utcDay(System.currentTimeMillis()); at = System.currentTimeMillis();
                } catch (Throwable e) {
                    Report.ev("Worked: " + e);
                } finally {
                    busy = false;
                }
            }
        }, "ft8ua-worked");
    }

    static String pad6(String t) { if (t.length() == 4) t += "00"; while (t.length() < 6) t = "0" + t; return t.substring(0, 6); }

    /** B5: наскільки цінне QSO: 4 — нова країна (DXCC), 3 — нова на діапазоні, 2 — країна сьогодні на діапазоні ще ні, 1 — новий позивний, 0 — уже є; −1 — невідомо. */
    int rarity(String call, String band) {
        Set<String> cb = callBand;
        if (cb == null || call == null || call.length() < 3) return -1;
        String b = band.toLowerCase(Locale.ROOT);
        if (cb.contains(Station.baseCall(call.toUpperCase(Locale.ROOT)) + "|" + b)) return 0;
        int dx = app.cty().dxcc(call);
        Set<Integer> all = dxAll, bs = dxBand.get(b), dd = dxDay;
        if (dx <= 0 || all == null) return 1;
        if (!all.contains(dx)) return 4;
        if (bs == null || !bs.contains(dx)) return 3;
        return dd != null && dd.contains(dx) ? 1 : 2;
    }

    String tag(String call, String band) {
        Set<String> cb = callBand;
        if (cb == null || call == null || call.length() < 3) return null;
        String b = band.toLowerCase(Locale.ROOT);
        if (cb.contains(Station.baseCall(call.toUpperCase(Locale.ROOT)) + "|" + b)) return "вже є";
        int dx = app.cty().dxcc(call);
        if (dx <= 0) return null;
        Set<Integer> all = dxAll, bs = dxBand.get(b), dd = dxDay;
        if (all == null) return null;
        if (!all.contains(dx)) return "нова країна"; // 22.11 (тестер): нової країни в журналі немає зовсім — окрема мітка, не «нова на діапазоні»
        if (bs == null || !bs.contains(dx)) return "нова на діапазоні";
        return dd != null && dd.contains(dx) ? null : "сьогодні ще ні";
    }
}
