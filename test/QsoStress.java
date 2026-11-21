import ua.ft8ua.core.*;

import java.util.*;

/** Стрес-ефір: N станцій з автопілотом, втрати повідомлень, тисячі слотів. Шукаємо застрягання, дублі, невідповідності. */
public class QsoStress {
    public static void main(String[] a) {
        long seed = a.length > 0 ? Long.parseLong(a[0]) : 1;
        int slots = a.length > 1 ? Integer.parseInt(a[1]) : 3000;
        double loss = a.length > 2 ? Double.parseDouble(a[2]) : 0.3;
        Random r = new Random(seed);
        String[][] st = {{"UT3UTX", "KO50", "EU"}, {"K1ABC", "FN42", "NA"}, {"DL2AA", "JO50", "EU"}, {"JA2BB", "PM84", "AS"},
                {"PA3XYZ/P", "JO22", "EU"}, {"VK3CC", "QF22", "OC"}};
        final long[] clock = {1_800_000_000_000L};
        int n = st.length;
        QsoEngine[] e = new QsoEngine[n];
        Msg77[] rx = new Msg77[n];
        @SuppressWarnings("unchecked") List<QsoEngine.Qso>[] logs = new List[n];
        Map<String, String> cont = new HashMap<>();
        for (String[] s : st) cont.put(s[0], s[2]);
        for (int i = 0; i < n; i++) {
            final List<QsoEngine.Qso> log = logs[i] = new ArrayList<>();
            final Set<String> today = new HashSet<>();
            e[i] = new QsoEngine(new QsoEngine.Env() {
                public long now() { return clock[0]; }
                public boolean excluded(String c) { return false; }
                public boolean worked(String c) { return false; }
                public boolean workedOtherBand(String c) { return false; }
                public boolean workedTodayOnBand(String c) { return false; } // навмисно: дозволяє повтори → перевіряємо дублі
                public String continent(String c) { return cont.get(c); }
                public long heardMeAt(String c) { return 0; }
                public String gridOf(String c) { return ""; }
                public boolean loggedRecently(String c, long b, String m, long now) { return false; }
                public void logQso(QsoEngine.Qso q) { log.add(q); today.add(q.call); }
            });
            e[i].myCall = st[i][0]; e[i].myGrid = st[i][1]; e[i].txHz = 300 + 400 * i; e[i].autopilot = true; e[i].noReplyLimit = 5;
            e[i].setActivated(true); e[i].cq(r.nextInt(2));
            rx[i] = new Msg77(); rx[i].setMyCall(st[i][0]);
        }
        Map<String, Integer> repeat = new HashMap<>();
        int maxRepeat = 0, crashes = 0, totalTx = 0;
        String worstRepeat = "";
        String[] lastTx = new String[n];
        int[] same = new int[n];
        for (int t = 0; t < slots; t++) {
            int slot = t % 2;
            String[] tx = new String[n];
            for (int i = 0; i < n; i++) {
                try {
                    if (e[i].mySeq() == slot) {
                        tx[i] = e[i].nextTx();
                        if (tx[i] != null) {
                            totalTx++;
                            same[i] = tx[i].equals(lastTx[i]) && !tx[i].startsWith("CQ ") ? same[i] + 1 : 0;
                            lastTx[i] = tx[i];
                            if (same[i] > maxRepeat) { maxRepeat = same[i]; worstRepeat = st[i][0] + ": " + tx[i]; }
                        }
                    }
                } catch (Throwable ex) { crashes++; if (crashes < 5) ex.printStackTrace(); }
            }
            for (int i = 0; i < n; i++) {
                if (tx[i] != null) continue;
                List<Rx> heard = new ArrayList<>();
                for (int j = 0; j < n; j++) {
                    if (tx[j] == null || r.nextDouble() < loss) continue;
                    try {
                        Ft8Tx.Prepared p = Ft8Tx.prepare(new Msg77(), tx[j]);
                        String txt = rx[i].unpack77(p.c77, 1);
                        if (txt != null) heard.add(new Rx(txt, -20 + r.nextInt(30), 0.1f, e[j].txHz, slot, e[i].band, r.nextDouble() < 0.1));
                    } catch (Throwable ex) { crashes++; if (crashes < 5) ex.printStackTrace(); }
                }
                Collections.shuffle(heard, r);
                try { e[i].onCycle(slot, heard); } catch (Throwable ex) { crashes++; if (crashes < 5) ex.printStackTrace(); }
            }
            clock[0] += 15000;
        }
        // дублі: той самий позивний частіше ніж раз на 10 хв
        int dupes = 0, total = 0, matched = 0;
        for (int i = 0; i < n; i++) {
            Map<String, Long> last = new HashMap<>();
            for (QsoEngine.Qso q : logs[i]) {
                total++;
                Long p = last.get(q.call);
                if (p != null && q.end - p < QsoEngine.DUPE_MS) dupes++;
                last.put(q.call, q.end);
                // чи кореспондент теж записав QSO зі мною близько за часом (±3 хв)
                for (int j = 0; j < n; j++) if (st[j][0].equals(q.call))
                    for (QsoEngine.Qso o : logs[j]) if (o.call.equals(st[i][0]) && Math.abs(o.end - q.end) <= 180000) { matched++; break; }
            }
        }
        System.out.printf(Locale.ROOT, "Стрес (зерно %d, %d слотів, втрати %.0f%%): передач %d, QSO у журналах %d, підтверджено обома %d (%.0f%%), дублів %d, падінь %d, найдовший повтор одного повідомлення %d (%s)%n",
                seed, slots, loss * 100, totalTx, total, matched, total == 0 ? 0 : 100.0 * matched / total, dupes, crashes, maxRepeat, worstRepeat);
        int race = race(seed);
        System.out.println("Стрес потоків (клацання під час onCycle/nextTx): падінь " + race);
        boolean ok = crashes == 0 && dupes == 0 && total > 0 && maxRepeat <= 12 && race == 0;
        System.out.println(ok ? "СТРЕС: OK" : "СТРЕС: ПРОБЛЕМА");
        System.exit(ok ? 0 : 1);
    }

    /** Клацання з іншого потоку (виклик, крок, слот, CQ), поки потік циклів робить onCycle/nextTx і пише QSO. Повертає кількість винятків. */
    static int race(long seed) {
        final long[] clock = {1_800_000_000_000L};
        final java.util.concurrent.atomic.AtomicInteger bad = new java.util.concurrent.atomic.AtomicInteger();
        final java.util.concurrent.atomic.AtomicBoolean stop = new java.util.concurrent.atomic.AtomicBoolean();
        final QsoEngine q = new QsoEngine(new QsoEngine.Env() {
            public long now() { synchronized (clock) { return clock[0]; } }
            public boolean excluded(String c) { return false; }
            public boolean worked(String c) { return false; }
            public boolean workedOtherBand(String c) { return false; }
            public boolean workedTodayOnBand(String c) { return false; }
            public String continent(String c) { return "EU"; }
            public long heardMeAt(String c) { return 0; }
            public String gridOf(String c) { return ""; }
            public boolean loggedRecently(String c, long b, String m, long now) { return false; }
            public void logQso(QsoEngine.Qso x) { if (x.call == null || x.call.isEmpty()) bad.incrementAndGet(); }
        });
        q.myCall = "UT3UTX"; q.myGrid = "KO50"; q.autopilot = true; q.setActivated(true); q.cq(0);
        final String[] calls = {"K1ABC", "DL2AA", "JA2BB", "VK3CC", "PA3XYZ"};
        final String[] steps = {" FN42", " -10", " R-12", " RR73", " 73"};
        final Random r0 = new Random(seed);
        Thread clicks = new Thread(new Runnable() { public void run() {
            Random r = new Random(seed + 1);
            while (!stop.get()) try {
                String c = calls[r.nextInt(calls.length)];
                switch (r.nextInt(6)) {
                    case 0: q.callStation(new Rx("CQ " + c + " FN42", -10, 0.1f, 1200, r.nextInt(2), q.band, false)); break;
                    case 1: q.callStation(new Rx("UT3UTX " + c + " -05", -5, 0.1f, 900, r.nextInt(2), q.band, false)); break;
                    case 2: q.setStep(1 + r.nextInt(6)); break;
                    case 3: q.toggleSlot(); break;
                    case 4: q.toCq(); break;
                    default: q.textFor(q.order()); q.reports(); q.haveTarget(); q.mySeq();
                }
            } catch (Throwable e) { if (bad.incrementAndGet() < 3) e.printStackTrace(); }
        } }, "clicks");
        clicks.start();
        for (int t = 0; t < 40000; t++) try {
            synchronized (clock) { clock[0] += 15000; }
            List<Rx> l = new ArrayList<Rx>();
            for (int i = 0; i < 3; i++) {
                String c = calls[r0.nextInt(calls.length)];
                l.add(new Rx("UT3UTX " + c + steps[r0.nextInt(steps.length)], -12, 0.1f, 1000 + 100 * i, t % 2, q.band, false));
            }
            q.onCycle(t % 2, l);
            q.nextTx();
        } catch (Throwable e) { if (bad.incrementAndGet() < 3) e.printStackTrace(); }
        stop.set(true);
        try { clicks.join(5000); } catch (InterruptedException ignored) { }
        return bad.get();
    }
}
