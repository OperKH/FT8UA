package ua.ft8ua.core;

import java.util.*;

/**
 * Перевірка VOX за PSK Reporter (ідея автора 10.11): частоту підтвердили, а станції чують нас на іншому діапазоні —
 * ймовірно, трансивер налаштовано не так. Кожен звіт порівнюється з діапазоном, на якому ми передавали саме в той цикл
 * (не з поточним), тож часті переходи між діапазонами не заважають. Тривога — лише на реальній вибірці:
 * щонайменше 3 такі звіти від 2 різних станцій за останню годину і їх більше, ніж збігів.
 */
final class VoxCheck {
    final App app;
    /** [початок слоту, частота діапазону] наших передач (лише підтверджений VOX, без тону). */
    private final List<long[]> txLog = new ArrayList<long[]>();
    private long lastRefresh, checkedAt, warnedAt;
    String last = "";

    VoxCheck(App app) { this.app = app; }

    synchronized void onTx(long slotStart, long band, String text) {
        if (band <= 0 || "TUNE".equals(text)) return;
        if (!txLog.isEmpty() && txLog.get(txLog.size() - 1)[0] == slotStart) return;
        txLog.add(new long[]{slotStart, band});
        long old = System.currentTimeMillis() - 6 * 3600000L;
        while (!txLog.isEmpty() && (txLog.size() > 2000 || txLog.get(0)[0] < old)) txLog.remove(0);
    }

    synchronized long bandAt(long ts) {
        for (int i = txLog.size() - 1; i >= 0; i--) {
            long st = txLog.get(i)[0];
            if (ts >= st - 5000 && ts <= st + 20000) return txLog.get(i)[1];
            if (st < ts - 60000) break;
        }
        return 0;
    }

    synchronized boolean txRecently(long ms) { return !txLog.isEmpty() && System.currentTimeMillis() - txLog.get(txLog.size() - 1)[0] < ms; }

    /** Раз на секунду: лише VOX, не тестовий ефір; звіти PSK — не частіше ніж раз на 15 хв і лише коли передавали. */
    void tick() {
        if (app.dev.active() || !app.lamp.voxMode()) return;
        long now = System.currentTimeMillis();
        if (txRecently(20 * 60000L) && now - lastRefresh > 15 * 60000L) { lastRefresh = now; app.pskHeard.refresh(); }
        long at = app.pskHeard.at;
        if (at == 0 || at == checkedAt) return;
        checkedAt = at;
        String w = check(app.pskHeard.spots, now);
        if (w == null || now - warnedAt < 3600000L) return;
        warnedAt = now;
        last = w;
        app.lamp.voxReset();
        app.note(w);
        if (app.pf instanceof App.Alerts) try { ((App.Alerts) app.pf).info(w); } catch (Throwable e) { Report.err("сповіщення VOX", e); }
    }

    /** Повідомлення-попередження або null. */
    String check(List<PskHeard.Spot> spots, long now) {
        if (spots == null) return null;
        int match = 0, miss = 0;
        Set<String> who = new HashSet<String>();
        Map<String, Integer> heardOn = new HashMap<String, Integer>();
        String ourBand = "";
        for (PskHeard.Spot s : spots) {
            if (s.ts <= 0 || now - s.ts > 3600000L || s.band == null || s.band.isEmpty()) continue;
            long b = bandAt(s.ts);
            if (b <= 0) continue;
            String ours = Bands.meters(b);
            if (ours.equals(s.band)) { match++; continue; }
            miss++;
            who.add(s.call);
            Integer n = heardOn.get(s.band);
            heardOn.put(s.band, n == null ? 1 : n + 1);
            ourBand = ours;
        }
        if (miss < 3 || who.size() < 2 || miss <= match) return null;
        String top = "";
        int tn = 0;
        for (Map.Entry<String, Integer> e : heardOn.entrySet()) if (e.getValue() > tn) { tn = e.getValue(); top = e.getKey(); }
        Report.ev("VOX-перевірка: PSK Reporter чув нас на " + top + " (" + miss + " звітів, " + who.size() + " станцій), у програмі " + ourBand + "; збігів " + match);
        return "Ймовірно, налаштування трансивера невірні: PSK Reporter чує вас на " + m(top) + ", а в програмі був " + m(ourBand)
                + " (" + miss + " звітів від " + who.size() + " станцій). Перевірте трансивер і підтвердьте частоту ще раз";
    }

    static String m(String band) { return band.replace("m", " м").replace("c м", " см"); }
}
