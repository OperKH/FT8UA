package ua.ft8ua.core;

import java.util.*;

/**
 * C2: «Куди відкрито зараз» — хто чув нас за останні 15 хв (PSK Reporter + станції, що відповіли нам в ефірі),
 * одним рядком: континенти за кількістю станцій і найчастіші країни. Порожньо — нас ніхто не чув (або ще не передавали).
 */
final class OpenNow {
    static final long WIN = 15 * 60000L, EVERY = 20000L;
    static final String[][] CONT = {{"EU", "Європа"}, {"AS", "Азія"}, {"NA", "Пн. Америка"}, {"SA", "Пд. Америка"}, {"AF", "Африка"}, {"OC", "Океанія"}, {"AN", "Антарктида"}};

    private final App app;
    private volatile String line = "";
    private volatile long at;

    OpenNow(App app) { this.app = app; }

    /** Рядок для екрана (перераховується не частіше ніж раз на 20 с). */
    String line() {
        long now = System.currentTimeMillis();
        if (now - at > EVERY) { at = now; try { line = build(now); } catch (Throwable e) { line = ""; } }
        return line;
    }

    String build(long now) {
        Map<String, Long> heard = new HashMap<String, Long>(); // базовий позивний → коли чув
        List<PskHeard.Spot> s = app.pskHeard.spots;
        if (s != null) for (PskHeard.Spot q : s) if (now - q.ts <= WIN) heard.put(PskHeard.key(q.call), q.ts);
        for (Map.Entry<String, Long> e : app.pskHeard.direct().entrySet()) if (now - e.getValue() <= WIN) heard.put(e.getKey(), e.getValue());
        return summary(heard.keySet(), app.cty());
    }

    /** «Чують за 15 хв: 12 станцій · Європа 9 · Азія 2 · Пн. Америка 1 — Німеччина 4, Польща 3, Японія 2». */
    static String summary(Collection<String> calls, Cty cty) {
        if (calls.isEmpty() || cty == null) return "";
        final Map<String, Integer> cont = new HashMap<String, Integer>(), ctry = new HashMap<String, Integer>();
        int n = 0;
        for (String c : calls) {
            Cty.Info i = cty.find(c);
            if (i == null) continue;
            n++;
            inc(cont, i.cont); inc(ctry, cty.country(c, false));
        }
        if (n == 0) return "";
        StringBuilder b = new StringBuilder("Чують за 15 хв: ").append(n).append(n == 1 ? " станція" : n < 5 ? " станції" : " станцій");
        List<String> cs = new ArrayList<String>(cont.keySet());
        Collections.sort(cs, new Comparator<String>() { public int compare(String a, String x) { return cont.get(x) - cont.get(a); } });
        for (String c : cs) b.append(" · ").append(contName(c)).append(' ').append(cont.get(c));
        List<String> ks = new ArrayList<String>(ctry.keySet());
        Collections.sort(ks, new Comparator<String>() { public int compare(String a, String x) { int d = ctry.get(x) - ctry.get(a); return d != 0 ? d : a.compareTo(x); } });
        b.append(" — ");
        for (int i = 0; i < ks.size() && i < 4; i++) b.append(i > 0 ? ", " : "").append(ks.get(i)).append(' ').append(ctry.get(ks.get(i)));
        if (ks.size() > 4) b.append(" …");
        return b.toString();
    }

    static String contName(String c) { for (String[] x : CONT) if (x[0].equals(c)) return x[1]; return c; }
    static void inc(Map<String, Integer> m, String k) { if (k == null || k.isEmpty()) return; Integer v = m.get(k); m.put(k, v == null ? 1 : v + 1); }
}
