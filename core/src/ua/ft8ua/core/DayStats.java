package ua.ft8ua.core;

import java.text.SimpleDateFormat;
import java.util.*;

/**
 * Лічильники доби UTC для «Підсумку дня» (1.0 DayStats): кому я передавав (% успішних), скільки станцій і країн почув.
 * Зберігаються в налаштуваннях (ds_yyyyMMdd_*), старші 7 діб видаляються. Тестовий ефір не рахується.
 */
final class DayStats {
    private final App app;
    private String day = "";
    private final Set<String> called = new HashSet<String>(), heard = new HashSet<String>(), heardCtry = new HashSet<String>();
    private long savedAt;
    private boolean dirty;

    DayStats(App app) { this.app = app; }

    static String today() { SimpleDateFormat f = new SimpleDateFormat("yyyyMMdd", Locale.ROOT); f.setTimeZone(TimeZone.getTimeZone("UTC")); return f.format(new Date()); }

    private Set<String> load(String key) {
        Set<String> s = new HashSet<String>();
        for (String x : app.setting(key, "").split("\\|")) if (x.length() > 0) s.add(x);
        return s;
    }

    private static String join(Set<String> s) { StringBuilder b = new StringBuilder(); for (String x : s) b.append(b.length() > 0 ? "|" : "").append(x); return b.toString(); }

    private synchronized void roll() {
        String d = today();
        if (d.equals(day)) return;
        if (dirty) save(true);
        day = d;
        called.clear(); heard.clear(); heardCtry.clear();
        called.addAll(load("ds_" + d + "_called")); heard.addAll(load("ds_" + d + "_heard")); heardCtry.addAll(load("ds_" + d + "_hctry"));
        String cut = new SimpleDateFormat("yyyyMMdd", Locale.ROOT).format(new Date(System.currentTimeMillis() - 7 * 86400000L));
        try { app.db.exec("DELETE FROM settings WHERE key LIKE 'ds\\_%' ESCAPE '\\' AND substr(key, 4, 8) < ?", cut); } catch (Throwable e) { Report.err("підсумок дня: прибирання", e); }
    }

    private synchronized void save(boolean force) {
        if (!dirty || day.isEmpty()) return;
        long now = System.currentTimeMillis();
        if (!force && now - savedAt < 60000) return;
        app.set("ds_" + day + "_called", join(called)); app.set("ds_" + day + "_heard", join(heard)); app.set("ds_" + day + "_hctry", join(heardCtry));
        savedAt = now;
        dirty = false;
    }

    synchronized void onDecoded(List<Rx> msgs) {
        if (msgs == null || app.dev.active()) return;
        roll();
        for (Rx m : msgs) {
            String call = m.from == null ? "" : m.from.replace("<", "").replace(">", "").trim().toUpperCase(Locale.ROOT);
            if (call.length() < 3 || call.contains("...") || app.block().blocked(call)) continue;
            if (heard.add(Station.baseCall(call))) { dirty = true; int dx = app.cty().dxcc(call); if (dx > 0) heardCtry.add(String.valueOf(dx)); }
        }
        save(false);
    }

    synchronized void onCalled(String txText) {
        if (txText == null || app.dev.active()) return;
        String c = txText.trim().split("\\s+")[0].replace("<", "").replace(">", "").toUpperCase(Locale.ROOT);
        if (c.length() < 3 || c.contains("...") || c.startsWith("CQ")) return;
        roll();
        if (called.add(Station.baseCall(c))) dirty = true;
        save(false);
    }

    /** [кому передавав, почув станцій, почув країн] за добу d. */
    synchronized int[] counts(String d) {
        roll();
        if (d == null || d.equals(day)) return new int[]{called.size(), heard.size(), heardCtry.size()};
        return new int[]{load("ds_" + d + "_called").size(), load("ds_" + d + "_heard").size(), load("ds_" + d + "_hctry").size()};
    }
}
