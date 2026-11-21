package ua.ft8ua.core;

import java.util.*;

/** VoxCheck: тривога лише на реальній вибірці; діапазон порівнюється з тим, на якому ми передавали в той цикл. */
public class VoxCheckTest {
    static int fails = 0, n = 0;
    static void check(String w, boolean ok) { n++; if (!ok) fails++; System.out.println((ok ? "  ✓ " : "  ✗ ") + w); }
    static PskHeard.Spot sp(String call, String band, long ts) { PskHeard.Spot s = new PskHeard.Spot(); s.call = call; s.band = band; s.ts = ts; return s; }

    public static void main(String[] a) {
        long now = System.currentTimeMillis(), t0 = now - 40 * 60000L;
        VoxCheck v = new VoxCheck(null);
        for (int i = 0; i < 20; i++) v.onTx(t0 + i * 30000L, i < 10 ? 14074000L : 7074000L, "CQ UT3UTX KO50"); // 10 циклів на 20 м, потім 40 м
        List<PskHeard.Spot> ok = Arrays.asList(sp("DL1A", "20m", t0 + 2000), sp("SP2B", "20m", t0 + 32000), sp("OK1C", "40m", t0 + 10 * 30000L + 3000), sp("HA5D", "40m", t0 + 12 * 30000L + 1000));
        check("часта зміна діапазону, звіти збігаються з тим, де передавали — тривоги немає", v.check(ok, now) == null);
        List<PskHeard.Spot> bad = Arrays.asList(sp("DL1A", "15m", t0 + 2000), sp("SP2B", "15m", t0 + 32000), sp("OK1C", "15m", t0 + 62000), sp("HA5D", "20m", t0 + 92000));
        String w = v.check(bad, now);
        check("3 звіти з 15 м від 3 станцій, коли ми були на 20 м — тривога", w != null && w.contains("15 м") && w.contains("20 м"));
        List<PskHeard.Spot> one = Arrays.asList(sp("DL1A", "15m", t0 + 2000), sp("DL1A", "15m", t0 + 32000), sp("DL1A", "15m", t0 + 62000));
        check("усі хибні звіти від однієї станції — не тривожимо (може бути її помилка)", v.check(one, now) == null);
        List<PskHeard.Spot> two = Arrays.asList(sp("DL1A", "15m", t0 + 2000), sp("SP2B", "15m", t0 + 32000));
        check("лише 2 звіти — замало для висновку", v.check(two, now) == null);
        List<PskHeard.Spot> mix = Arrays.asList(sp("DL1A", "15m", t0 + 2000), sp("SP2B", "15m", t0 + 32000), sp("OK1C", "15m", t0 + 62000),
                sp("A1", "20m", t0 + 92000), sp("A2", "20m", t0 + 122000), sp("A3", "20m", t0 + 152000), sp("A4", "20m", t0 + 182000));
        check("збігів більше, ніж розбіжностей — тривоги немає", v.check(mix, now) == null);
        List<PskHeard.Spot> old = Arrays.asList(sp("DL1A", "15m", now - 3 * 3600000L), sp("SP2B", "15m", now - 3 * 3600000L), sp("OK1C", "15m", now - 3 * 3600000L));
        check("звіти, коли ми не передавали (або старші за годину), не враховуються", v.check(old, now) == null);
        System.out.println(fails == 0 ? "VOX-ПЕРЕВІРКА: УСІ " + n + " ПЕРЕВІРОК ЗЕЛЕНІ" : "VOX-ПЕРЕВІРКА: ПРОВАЛЕНО " + fails + " з " + n);
        System.exit(fails == 0 ? 0 : 1);
    }
}
