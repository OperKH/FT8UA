package ua.ft8ua.core;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * «Загальний підсумок журналу» / «Підсумок станції за даними QRZ» (1.0 LogSummary.compute): статистика всього журналу.
 * Картинку малює екран (як «Добовий звіт»); тут лише числа. ftOnly — фільтр «FT8 і FT4» (1.0 logsum_ft).
 */
final class LogSum {
    private LogSum() { }

    static void inc(Map<String, Integer> m, String k) { Integer v = m.get(k); m.put(k, v == null ? 1 : v + 1); }

    static String json(App app, boolean ft8Only) {
        boolean fto = ft8Only && "1".equals(app.setting("logsum_ft", "0"));
        int total = 0, conf = 0, lotw = 0, qrz = 0, paper = 0;
        HashSet<String> calls = new HashSet<String>(), cq = new HashSet<String>(), itu = new HashSet<String>(), sq = new HashSet<String>(), cont = new HashSet<String>();
        Map<String, Integer> countries = new HashMap<String, Integer>(), modes = new HashMap<String, Integer>(), bands = new HashMap<String, Integer>();
        TreeMap<Integer, Integer> years = new TreeMap<Integer, Integer>();
        Map<String, Object[]> info = new HashMap<String, Object[]>();
        HashSet<String> seen = new HashSet<String>();
        StringBuilder pts = new StringBuilder();
        int np = 0;
        List<Object[]> rows = app.db.query("SELECT call, grid, band, mode, qso_date, qsl_rcvd, lotw_rcvd FROM qso WHERE deleted = 0 AND (comment IS NULL OR comment <> ?) ORDER BY qso_date, time_on", TestAir.MARK);
        for (Object[] r : rows) {
            String call = App.s(r[0]).trim().toUpperCase(Locale.ROOT);
            if (call.length() < 3) continue;
            String grid = App.s(r[1]).trim().toUpperCase(Locale.ROOT), band = App.s(r[2]).trim().toLowerCase(Locale.ROOT), mode = App.s(r[3]).trim().toUpperCase(Locale.ROOT), date = App.s(r[4]).trim();
            if (fto && !mode.equals("FT8") && !mode.equals("FT4")) continue;
            total++;
            int qs = r[5] == null ? 0 : ((Number) r[5]).intValue();
            boolean lw = r[6] != null && ((Number) r[6]).intValue() != 0;
            if (qs != 0 || lw) conf++;
            if (lw) lotw++;
            if (qs == 2) qrz++;
            else if (qs != 0) paper++;
            calls.add(Qrz.base(call));
            inc(modes, mode.isEmpty() ? "?" : mode);
            if (!band.isEmpty()) inc(bands, band);
            if (date.length() >= 4) try { int y = Integer.parseInt(date.substring(0, 4)); Integer v = years.get(y); years.put(y, v == null ? 1 : v + 1); } catch (NumberFormatException ignored) { }
            Object[] ci = info.get(call);
            if (ci == null) {
                Cty.Info i = app.cty().find(call);
                ci = new Object[]{i == null ? "" : app.cty().country(call, false), i == null ? "" : i.cont, i == null ? 0 : i.cq, i == null ? 0 : i.itu};
                info.put(call, ci);
            }
            if (((String) ci[0]).length() > 0) inc(countries, (String) ci[0]);
            if (((String) ci[1]).length() > 0) cont.add((String) ci[1]);
            if ((Integer) ci[2] > 0) cq.add(String.valueOf(ci[2]));
            if ((Integer) ci[3] > 0) itu.add(String.valueOf(ci[3]));
            String g4 = grid.length() >= 4 ? grid.substring(0, 4) : "";
            if (Locator.isGrid4(g4)) {
                sq.add(g4);
                double[] c = Locator.center(grid);
                if (np < 40000 && seen.add(band + "|" + Math.round(c[0] * 2) + "," + Math.round(c[1] * 2))) {
                    if (np++ > 0) pts.append(',');
                    pts.append('[').append(String.format(Locale.ROOT, "%.2f,%.2f", c[0], c[1])).append(']');
                }
            }
        }
        long at = (long) App.num(app.setting("qrz_dl_at", "0"), 0);
        Json j = new Json().obj().kv("my", app.qso.myCall).kv("ft8", ft8Only).kv("fto", fto).kv("asOf", ft8Only || at <= 0 ? System.currentTimeMillis() : at).kv("fromQrz", !ft8Only && at > 0)
                .kv("total", total).kv("conf", conf).kv("lotw", lotw).kv("qrz", qrz).kv("paper", paper)
                .kv("calls", calls.size()).kv("cont", cont.size()).kv("cq", cq.size()).kv("itu", itu.size()).kv("sq", sq.size());
        map(j, "countries", countries);
        map(j, "modes", modes);
        map(j, "bands", bands);
        j.key("years").obj();
        for (Map.Entry<Integer, Integer> e : years.entrySet()) j.kv(String.valueOf(e.getKey()), e.getValue());
        j.end();
        j.key("pts").raw("[" + pts + "]");
        return j.end().toString();
    }

    static void map(Json j, String k, Map<String, Integer> m) {
        j.key(k).obj();
        for (Map.Entry<String, Integer> e : m.entrySet()) j.kv(e.getKey(), e.getValue());
        j.end();
    }
    /** «Прогрес DXCC» (1.0 Dxcc.compute/json): країни зроблено/підтверджено, по діапазонах, список без підтвердження. */
    static String dxcc(App app) {
        java.util.TreeSet<String> worked = new java.util.TreeSet<String>(), conf = new java.util.TreeSet<String>();
        Map<String, HashSet<String>> bw = new HashMap<String, HashSet<String>>(), bc = new HashMap<String, HashSet<String>>();
        Map<String, String> cache = new HashMap<String, String>();
        for (Object[] r : app.db.query("SELECT call, band, qsl_rcvd, lotw_rcvd FROM qso WHERE deleted = 0 AND (comment IS NULL OR comment <> ?)", TestAir.MARK)) {
            String call = App.s(r[0]).trim().toUpperCase(Locale.ROOT);
            if (call.length() < 3) continue;
            String cn = cache.get(call);
            if (cn == null) { cn = app.cty().find(call) == null ? "" : app.cty().country(call, false); cache.put(call, cn); }
            if (cn.isEmpty()) continue;
            boolean yes = (r[2] != null && ((Number) r[2]).intValue() != 0) || (r[3] != null && ((Number) r[3]).intValue() != 0);
            String band = App.s(r[1]).trim().toLowerCase(Locale.ROOT);
            worked.add(cn);
            if (yes) conf.add(cn);
            if (!band.isEmpty()) {
                if (!bw.containsKey(band)) bw.put(band, new HashSet<String>());
                bw.get(band).add(cn);
                if (yes) { if (!bc.containsKey(band)) bc.put(band, new HashSet<String>()); bc.get(band).add(cn); }
            }
        }
        java.util.List<String> bands = new java.util.ArrayList<String>(bw.keySet());
        java.util.Collections.sort(bands, new java.util.Comparator<String>() { public int compare(String a, String b) { return Double.compare(bandM(b), bandM(a)); } });
        Json j = new Json().obj().kv("worked", worked.size()).kv("conf", conf.size()).kv("ver", app.cty().version).key("bands").arr();
        for (String b : bands) j.obj().kv("b", b).kv("w", bw.get(b).size()).kv("c", bc.containsKey(b) ? bc.get(b).size() : 0).end();
        j.end().key("un").arr();
        java.text.Collator col = java.text.Collator.getInstance(new Locale("uk"));
        java.util.List<String> un = new java.util.ArrayList<String>();
        for (String w : worked) if (!conf.contains(w)) un.add(w);
        java.util.Collections.sort(un, col);
        for (String w : un) j.val(w);
        return j.end().end().toString();
    }

    static double bandM(String b) {
        try {
            String k = b == null ? "" : b.trim().toLowerCase(Locale.ROOT);
            if (k.endsWith("cm")) return Double.parseDouble(k.substring(0, k.length() - 2)) / 100.0;
            if (k.endsWith("mm")) return Double.parseDouble(k.substring(0, k.length() - 2)) / 1000.0;
            if (k.endsWith("m")) return Double.parseDouble(k.substring(0, k.length() - 1));
        } catch (Throwable ignored) { } // нестандартна назва діапазону в журналі — невідомий (−1)
        return -1;
    }
}
