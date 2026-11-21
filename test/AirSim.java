import ua.ft8ua.core.*;

import java.util.*;

/**
 * Наскрізний ефір: дві станції 2.0 (Station) з окремими годинниками ділять один «ефір» — звук передачі одного з шумом
 * потрапляє в запис обох (і власне відлуння теж). Справжні передача FT8/FT4, розшифровка (ранній і повний проходи),
 * кроки QSO, PTT, перезапуск передачі. Перевірки: QSO в обох журналах, звіти збігаються з рівнями в ефірі, PTT
 * вмикається лише в своєму слоті, власне відлуння не показується, Δt ≈ затримці PTT.
 * Аргументи: [ft4] [зсув годинника B, мс]
 */
public class AirSim {
    static int f = 0, n = 0;
    static void c(String w, boolean ok) { n++; if (!ok) f++; System.out.println((ok ? "  ✓ " : "  ✗ ") + w); }

    static final int SR = 12000;
    static long simNow = 1_800_000_000_000L - (1_800_000_000_000L % 60000) + 50000; // за 10 с до хвилини

    static final class Play { long start; float[] w; float amp; long stop = Long.MAX_VALUE; String who; }
    static final List<Play> air = new ArrayList<>();
    static final Random rnd = new Random(7);

    static final class Node {
        final String name;
        final Station st;
        final QsoEngine q;
        final List<QsoEngine.Qso> log = new ArrayList<>();
        final List<String> ptt = new ArrayList<>();
        final List<Rx> rx = new ArrayList<>();
        final Map<String, String> grids = new HashMap<>();
        final long skew;
        float amp;
        Node(String call, String grid, float amp, long skew, boolean ft4) {
            this.name = call; this.amp = amp; this.skew = skew;
            Cycle cy = new Cycle(() -> simNow + this.skew);
            final Node me = this;
            q = new QsoEngine(new QsoEngine.Env() {
                public long now() { return cy.now(); }
                public boolean excluded(String c) { return false; }
                public boolean worked(String c) { for (QsoEngine.Qso x : log) if (x.call.equals(c)) return true; return false; }
                public boolean workedOtherBand(String c) { return false; }
                public boolean workedTodayOnBand(String c) { return worked(c); }
                public String continent(String c) { return "EU"; }
                public long heardMeAt(String c) { return 0; }
                public String gridOf(String c) { return grids.getOrDefault(c, ""); }
                public boolean loggedRecently(String c, long b, String m, long t) { for (QsoEngine.Qso x : log) if (x.call.equals(c) && t - x.end < QsoEngine.DUPE_MS) return true; return false; }
                public void logQso(QsoEngine.Qso x) { log.add(x); }
            });
            q.myCall = call; q.myGrid = grid; q.txHz = call.startsWith("UT") ? 1200 : 1700;
            st = new Station(cy, q, new Station.AudioOut() {
                public int rate() { return SR; }
                public void play(float[] w) { Play p = new Play(); p.start = simNow; p.w = w; p.amp = me.amp; p.who = name; air.add(p); }
                public void stop() { for (Play p : air) if (p.who.equals(name) && p.stop == Long.MAX_VALUE) p.stop = simNow; }
            }, on -> ptt.add((on ? "ON " : "OFF ") + (cy.now() % cy.slotMs()) + " seq" + cy.seqNow()));
            st.syncDecode = true;
            st.setFt4(ft4);
            st.events = new Station.Events() {
                public void decoded(long s, List<Rx> fresh, List<Rx> all, boolean full, long ms) { rx.addAll(fresh); for (Rx r : fresh) if (!r.grid().isEmpty()) grids.put(r.from, r.grid()); }
                public void tx(String text, boolean on) { }
            };
        }
    }

    /** Звук ефіру за проміжок [t, t+len) відліків від початку епохи (у мс-часі симуляції). */
    static float[] mix(long tMs, int len) {
        float[] x = new float[len];
        for (int i = 0; i < len; i++) x[i] = (float) (rnd.nextGaussian() * 0.1);
        for (Play p : air) {
            long base = (tMs - p.start) * SR / 1000;
            long stopIdx = p.stop == Long.MAX_VALUE ? Long.MAX_VALUE : (p.stop - p.start) * SR / 1000;
            for (int i = 0; i < len; i++) {
                long k = base + i;
                if (k >= 0 && k < p.w.length && k < stopIdx) x[i] += p.w[(int) k] * p.amp;
            }
        }
        return x;
    }

    public static void main(String[] a) throws Exception {
        boolean ft4 = a.length > 0 && a[0].equals("ft4");
        long skewB = a.length > 1 ? Long.parseLong(a[1]) : 0;
        // рівні: A чують на ≈ −10 дБ, B — на ≈ −16 дБ (шум σ 0,1 у смузі 6 кГц; WSJT-X рахує в 2,5 кГц)
        float ampA = (float) Math.sqrt(2 * Math.pow(10, -10 / 10.0) * 0.01 * 2500 / 6000), ampB = (float) Math.sqrt(2 * Math.pow(10, -16 / 10.0) * 0.01 * 2500 / 6000);
        Node A = new Node("UT3UTX", "KO50", ampA, 0, ft4), B = new Node("DL2AA", "JN58", ampB, skewB, ft4);
        A.q.setActivated(true);
        A.q.cq(A.st.cycle.seqNow());
        boolean bCalled = false;
        long end = simNow + (ft4 ? 90_000 : 180_000);
        int stepMs = 50;
        while (simNow < end) {
            float[] chunk = mix(simNow, stepMs * SR / 1000);
            A.st.onAudio(chunk, 0, chunk.length, simNow + A.skew);
            B.st.onAudio(chunk, 0, chunk.length, simNow + B.skew);
            simNow += stepMs;
            A.st.tick();
            B.st.tick();
            if (!bCalled) for (Rx r : new ArrayList<>(B.rx)) if (r.isCQ() && r.from.equals("UT3UTX")) {
                B.q.setActivated(true);
                B.q.callStation(r); // користувач B натиснув на CQ
                bCalled = true;
                break;
            }
            if (!A.log.isEmpty() && !B.log.isEmpty() && A.q.target().equals("CQ") && !A.st.transmitting() && !B.st.transmitting()) break;
        }
        String mode = ft4 ? "FT4" : "FT8";
        System.out.println("  " + mode + ", зсув годинника B " + skewB + " мс, тривалість " + (simNow - (end - (ft4 ? 90_000 : 180_000))) / 1000 + " с");
        for (Node x : new Node[]{A, B}) {
            System.out.println("  " + x.name + " чув: " + x.rx.size() + "; PTT: " + x.ptt);
            for (QsoEngine.Qso q : x.log) System.out.println("    журнал: " + q.call + " " + q.grid + " дав " + q.sent + " отримав " + q.rcvd + " " + q.mode);
        }
        c(mode + ": B почув CQ від A і відповів", bCalled);
        c(mode + ": QSO є в журналі A (DL2AA) і B (UT3UTX)", A.log.stream().anyMatch(q -> q.call.equals("DL2AA")) && B.log.stream().anyMatch(q -> q.call.equals("UT3UTX")));
        QsoEngine.Qso qa = A.log.isEmpty() ? null : A.log.get(0), qb = B.log.isEmpty() ? null : B.log.get(0);
        c(mode + ": звіти правдиві (A чує B ≈ −16, B чує A ≈ −10, ±3 дБ; B отримав від A те, що A дав)", qa != null && qb != null
                && Math.abs(qa.sent + 16) <= 3 && Math.abs(qb.sent + 10) <= 3 && qb.rcvd == qa.sent && qa.rcvd == qb.sent);
        c(mode + ": локатор кореспондента записано", qa != null && "JN58".equals(qa.grid) && qb != null && "KO50".equals(qb.grid));
        c(mode + ": власне відлуння не показано", A.rx.stream().noneMatch(r -> r.from.equals("UT3UTX")) && B.rx.stream().noneMatch(r -> r.from.equals("DL2AA")));
        boolean slots = true;
        for (Node x : new Node[]{A, B}) for (String p : x.ptt) if (p.startsWith("ON ") && Long.parseLong(p.split(" ")[1]) >= 2500) slots = false;
        c(mode + ": PTT вмикається лише на початку свого слоту (до 2,5 с)", slots && !A.ptt.isEmpty() && !B.ptt.isEmpty());
        double dtA = B.rx.stream().filter(r -> r.from.equals("UT3UTX")).mapToDouble(r -> r.dt).average().orElse(99);
        c(mode + String.format(Locale.ROOT, ": Δt сигналу A у B %.2f с (очікувано ≈ «Затр. TX» 0,5 − 0,5 + зсув годинника)", dtA),
                Math.abs(dtA - (0.5 - 0.5 + skewB / 1000.0)) < 0.35);
        A.st.close(); B.st.close();
        System.out.println(f == 0 ? "ЕФІР 2.0 (" + mode + "): УСІ " + n + " ПЕРЕВІРОК ЗЕЛЕНІ" : "ЕФІР 2.0 (" + mode + "): ПРОВАЛЕНО " + f + " з " + n);
        System.exit(f == 0 ? 0 : 1);
    }
}
