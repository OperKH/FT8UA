package ua.ft8ua.core;

import ua.ft8ua.core.db.Db;
import ua.ft8ua.core.db.LogStore;
import ua.ft8ua.core.web.Http;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.*;

/** Журнал, карта, підсумок дня і календар для екрана (/api/log, /api/qsomap, /api/day, /api/logdays). Винесено з App (13.11) без зміни поведінки. */
final class LogApi {
    private LogApi() { }

    static String log(App app, String q, String d, String conf, String band, String mode, long id) {
        String w = " WHERE deleted = 0";
        List<Object> a = new ArrayList<Object>();
        if (id > 0) { w += " AND id = ?"; a.add(id); }
        if (q != null && q.trim().length() > 0) { w += " AND call LIKE ?"; a.add("%" + q.trim().toUpperCase(Locale.ROOT) + "%"); }
        if (d != null && d.matches("\\d{8}")) { w += " AND qso_date = ?"; a.add(d); }
        int cf = (int) App.num(conf, 0);
        if (cf == 1) w += " AND qsl_rcvd = 0 AND lotw_rcvd = 0";
        if (cf == 2) w += " AND (qsl_rcvd <> 0 OR lotw_rcvd <> 0)";
        String fb = band == null ? "" : band.trim(), fm = mode == null ? "" : mode.trim().toUpperCase(Locale.ROOT);
        if (!fb.isEmpty()) { w += " AND band = ?"; a.add(fb); }
        if (!fm.isEmpty()) { w += " AND upper(mode) = ?"; a.add(fm); }
        List<Object[]> rows = app.db.query("SELECT id, call, grid, mode, rst_sent, rst_rcvd, qso_date, time_on, band, freq, qsl_rcvd, lotw_rcvd, time_off, my_grid, comment FROM qso" + w
                + " ORDER BY qso_date DESC, time_on DESC LIMIT 500", a.toArray());
        Json j = new Json().obj().kv("total", app.store.count(false)).key("list").arr();
        for (Object[] r : rows) {
            String call = App.s(r[1]), grid = App.s(r[2]).toUpperCase(Locale.ROOT), cn = app.cty().country(call, false);
            String obl = cn.endsWith("Україна") ? Cty.oblastOf(call) : null;
            String km = "";
            try {
                String mg = App.s(r[13]).length() >= 4 ? App.s(r[13]) : app.qso.myGrid;
                if (Locator.isGrid4(grid.length() >= 4 ? grid.substring(0, 4) : "") && Locator.isGrid4(mg.length() >= 4 ? mg.substring(0, 4) : "")) km = String.valueOf(Locator.distanceKm(mg, grid));
            } catch (Throwable ignored) { } // зіпсований локатор у записі журналу — без відстані
            String cm = App.s(r[14]).trim();
            if (cm.matches("(?i)^(distance: [^,]*, )?(qso|swl) by ft8(cn|ua)$")) cm = "";
            j.obj().kv("id", ((Number) r[0]).longValue()).kv("call", call).kv("grid", grid).kv("mode", App.s(r[3])).kv("sent", App.s(r[4])).kv("rcvd", App.s(r[5]))
                    .kv("date", App.s(r[6])).kv("time", App.s(r[7])).kv("toff", App.s(r[12])).kv("band", App.s(r[8])).kv("freq", App.s(r[9]))
                    .kv("qsl", r[10] != null && ((Number) r[10]).intValue() != 0).kv("lotw", r[11] != null && ((Number) r[11]).intValue() != 0).kv("qz", r[10] != null && ((Number) r[10]).intValue() == 2)
                    .kv("mailed", App.num(app.setting(app.qsl.sentKey(call, App.s(r[6]), App.s(r[7])), "0"), 0) > 0) /* eQSL надіслано поштою (лише після «Надіслати») */
                    .kv("cn", cn).kv("fl", app.cty().flag(cn)).kv("obl", obl == null ? "" : obl).kv("km", km).kv("cm", TestAir.MARK.equals(cm) ? "ТЕСТ" : cm).end();
        }
        return j.end().end().toString();
    }

    /** Початок періоду карти, мс; 0 — без обмеження. 10m/1h/3h/12h/24h/7d/30d/y, run — з запуску програми, clr — з «Очистити карту». */
    static long periodSinceMs(String code) {
        if (code == null || code.isEmpty()) return 0;
        long now = System.currentTimeMillis();
        if (code.equals("10m")) return now - 10 * 60000L;
        if (code.equals("1h")) return now - 3600000L;
        if (code.equals("3h")) return now - 3 * 3600000L;
        if (code.equals("12h")) return now - 12 * 3600000L;
        if (code.equals("24h") || code.equals("1")) return now - 24 * 3600 * 1000L;
        if (code.equals("7d")) return now - 7 * 86400000L;
        if (code.equals("30d")) return now - 30 * 86400000L;
        if (code.equals("run")) return App.STARTED_AT;
        if (code.equals("clr")) return App.mapClearAt > 0 ? App.mapClearAt : App.STARTED_AT; // -1 — ще не очищали
        if (code.equals("y")) { Calendar c = Calendar.getInstance(TimeZone.getTimeZone("UTC")); c.setTimeInMillis(now); c.set(c.get(Calendar.YEAR), 0, 1, 0, 0, 0); c.set(Calendar.MILLISECOND, 0); return c.getTimeInMillis(); }
        return 0;
    }

    static String periodSince(String code) {
        long ms = periodSinceMs(code);
        if (ms <= 0) return null;
        SimpleDateFormat f = new SimpleDateFormat("yyyyMMddHHmmss", Locale.ROOT);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        return f.format(new Date(ms));
    }

    /** Дані карти (1.0 WebApp.qsoMap): моє місце, діапазони, QSO з координатами (локатор або центр країни). */
    static String qsoMap(App app, String band, String day) {
        String since = day != null && day.length() == 8 && day.matches("\\d{8}") ? null : periodSince(day);
        String w = " WHERE deleted = 0";
        List<Object> a = new ArrayList<Object>();
        if (day != null && day.matches("\\d{8}")) { w += " AND qso_date = ?"; a.add(day); }
        List<Object[]> rows = app.db.query("SELECT call, grid, band, qso_date, time_on, rst_rcvd, mode FROM qso" + w + " ORDER BY qso_date, time_on", a.toArray());
        double[] me = Locator.isGrid4(app.qso.myGrid.length() >= 4 ? app.qso.myGrid.substring(0, 4) : "") ? Locator.center(app.qso.myGrid) : null;
        Json j = new Json().obj();
        if (me != null) j.key("me").arr().raw(String.valueOf(me[0])).raw(String.valueOf(me[1])).end();
        TreeSet<String> bs = new TreeSet<String>();
        List<Object[]> keep = new ArrayList<Object[]>();
        for (Object[] r : rows) {
            String dt = App.s(r[3]) + Worked.pad6(App.s(r[4]));
            if (since != null && dt.compareTo(since) < 0) continue;
            if (!App.s(r[2]).isEmpty()) bs.add(App.s(r[2]));
            keep.add(r);
        }
        j.key("bands").arr(); for (String b : bs) j.val(b); j.end();
        j.key("q").arr();
        for (Object[] r : keep) {
            if (band != null && !band.isEmpty() && !band.equals(App.s(r[2]))) continue;
            String call = App.s(r[0]), grid = App.s(r[1]).toUpperCase(Locale.ROOT);
            double[] p = Locator.isGrid4(grid.length() >= 4 ? grid.substring(0, 4) : "") ? Locator.center(grid) : null;
            Cty.Info ci = app.cty().find(call);
            if (p == null && ci != null) p = new double[]{ci.lat, -ci.lon};
            String cn = app.cty().country(call, false);
            j.obj().kv("call", call).kv("grid", grid).kv("band", App.s(r[2])).kv("date", App.s(r[3])).kv("time", App.s(r[4])).kv("rcvd", App.s(r[5])).kv("mode", App.s(r[6]))
                    .kv("c", cn).kv("f", app.cty().flag(cn)).kv("dx", ci == null ? "" : String.valueOf(ci.dxcc));
            if (p != null) {
                j.key("lat").raw(String.format(Locale.ROOT, "%.4f", p[0])).key("lon").raw(String.format(Locale.ROOT, "%.4f", p[1]));
                if (me != null) {
                    double la1 = Math.toRadians(me[0]), la2 = Math.toRadians(p[0]), dl = Math.toRadians(p[1] - me[1]);
                    double hh = Math.pow(Math.sin((la2 - la1) / 2), 2) + Math.cos(la1) * Math.cos(la2) * Math.pow(Math.sin(dl / 2), 2);
                    j.kv("km", Math.round(6371 * 2 * Math.asin(Math.min(1, Math.sqrt(hh)))));
                }
            } else j.kv("km", 0);
            j.end();
        }
        return j.end().end().toString();
    }

    static String dayLine(App app) {
        long now = System.currentTimeMillis();
        if (!app.dayLineBusy && now - app.dayLineAt > 30000) {
            app.dayLineBusy = true;
            app.dayLineAt = now;
            Bg.start(new Runnable() { public void run() {
                try {
                    String d = DayStats.today();
                    List<Object[]> r = app.db.query("SELECT COUNT(*), COUNT(DISTINCT dxcc) FROM qso WHERE deleted = 0 AND qso_date = ? AND (comment IS NULL OR comment <> ?)", d, TestAir.MARK);
                    int q = ((Number) r.get(0)[0]).intValue(), c = r.get(0)[1] == null ? 0 : ((Number) r.get(0)[1]).intValue();
                    int called = app.dayStats.counts(d)[0];
                    int psk = 0;
                    Set<String> seen = new HashSet<String>();
                    for (PskHeard.Spot s : app.pskHeard.spots) if (s.ts > 0 && d.equals(App.utcDate(s.ts)) && seen.add(s.call)) psk++;
                    StringBuilder b = new StringBuilder("сьогодні: ").append(q).append(" QSO");
                    if (c > 0) b.append(" · ").append(c).append(" країн");
                    if (called > 0) b.append(" · ").append(Math.min(100, q * 100 / called)).append("% успішних");
                    if (psk > 0) b.append(" · мене чули ").append(psk);
                    app.dayLineText = b.toString();
                } catch (Throwable ignored) {
                } finally { app.dayLineBusy = false; }
            } }, "ft8ua-dayline");
        }
        return app.dayLineText;
    }

    /** Дані «Підсумку дня» (1.0 LogTools.computeDay + DaySummary): QSO доби з координатами й зонами, «мене чули» за добу, лічильники. */
    static String dayJson(App app, String day) {
        if (day == null || !day.matches("\\d{8}")) day = DayStats.today();
        double[] me = Locator.isGrid(app.qso.myGrid) ? Locator.center(app.qso.myGrid) : null;
        Json j = new Json().obj().kv("day", day).kv("my", app.qso.myCall).kv("grid", app.qso.myGrid)
                .kv("rig", app.setting("my_rig", "")).kv("pwr", app.setting("tx_pwr", "")).kv("ant", app.setting("my_antenna", ""));
        if (me != null) j.key("me").arr().raw(String.valueOf(me[0])).raw(String.valueOf(me[1])).end();
        int[] ds = app.dayStats.counts(day);
        j.kv("called", ds[0]).kv("heard", ds[1]).kv("heardCtry", ds[2]);
        j.key("q").arr();
        for (Object[] r : app.db.query("SELECT call, grid, band, time_on, mode, rst_rcvd FROM qso WHERE deleted = 0 AND qso_date = ? ORDER BY time_on", day)) {
            String call = App.s(r[0]), grid = App.s(r[1]).toUpperCase(Locale.ROOT);
            Cty.Info ci = app.cty().find(call);
            double[] pnt = Locator.isGrid4(grid.length() >= 4 ? grid.substring(0, 4) : "") ? Locator.center(grid) : ci != null ? new double[]{ci.lat, -ci.lon} : null;
            j.obj().kv("call", call).kv("grid", grid).kv("band", App.s(r[2])).kv("time", App.s(r[3])).kv("mode", App.s(r[4]).isEmpty() ? "FT8" : App.s(r[4]).toUpperCase(Locale.ROOT)).kv("rcvd", App.s(r[5]))
                    .kv("c", app.cty().country(call, false)).kv("dx", ci == null ? "" : String.valueOf(ci.dxcc)).kv("cont", ci == null ? "" : ci.cont).kv("cq", ci == null ? 0 : ci.cq).kv("itu", ci == null ? 0 : ci.itu);
            if (pnt != null) {
                j.key("lat").raw(String.format(Locale.ROOT, "%.4f", pnt[0])).key("lon").raw(String.format(Locale.ROOT, "%.4f", pnt[1]));
                if (me != null) j.kv("km", Math.round(PskHeard.km(me[0], me[1], pnt[0], pnt[1])));
            }
            j.end();
        }
        j.end();
        app.pskHeard.loadSaved();
        long t0;
        try { SimpleDateFormat f = new SimpleDateFormat("yyyyMMdd", Locale.ROOT); f.setTimeZone(TimeZone.getTimeZone("UTC")); t0 = f.parse(day).getTime(); } catch (Exception e) { t0 = 0; }
        j.key("hd").arr();
        for (PskHeard.Spot q : app.pskHeard.spots) {
            if (q.ts < t0 || q.ts >= t0 + 86400000L) continue;
            Cty.Info ci = app.cty().find(q.call);
            j.obj().kv("call", q.call).kv("band", q.band).kv("mode", q.mode).key("lat").raw(String.valueOf(q.lat)).key("lon").raw(String.valueOf(q.lon)).kv("km", Math.round(q.km)).kv("ts", q.ts).kv("dx", ci == null ? "" : String.valueOf(ci.dxcc)).end();
        }
        return j.end().end().toString();
    }

    static String logDays(App app) {
        Json j = new Json().obj().key("days").arr();
        for (Object[] r : app.db.query("SELECT qso_date, COUNT(*) FROM qso WHERE deleted = 0 GROUP BY qso_date ORDER BY qso_date DESC LIMIT 400"))
            j.obj().kv("d", App.s(r[0])).kv("n", ((Number) r[1]).longValue()).end();
        return j.end().end().toString();
    }
}
