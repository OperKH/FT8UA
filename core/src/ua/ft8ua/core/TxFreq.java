package ua.ft8ua.core;

import java.util.ArrayList;
import java.util.List;

/**
 * Смуга передачі трансивера і автовибір вільної частоти TX (1.0 Extras; B7). Винесено з App (код 10/10, K8) без зміни поведінки.
 * Після розшифровки: наша частота зайнята (±60 Гц у нашому слоті) або поза смугою — перенести на вільне місце. Під час QSO не міняємо (як «Hold Tx Freq»).
 */
final class TxFreq {
    private final App app;
    TxFreq(App app) { this.app = app; }

    private volatile int warnedHz = -1;
    /** Коли оператор востаннє сам поставив частоту TX (30 хв автовибір не чіпає). */
    volatile long txHzManualAt;
    /** Початок останнього розшифрованого циклу (мс). */
    volatile long lastDecSlot = -1;
    /** B7: свіжий знімок зайнятості кожного слоту (частоти чужих сигналів) — лише з циклів, коли ми в цьому слоті не передавали. */
    final float[][] slotOcc = new float[2][];
    final long[] slotOccAt = new long[2];

    int[] band() { int k = (int) App.num(app.setting("tx_band", "0"), 0); return k == 1 ? new int[]{300, 2700} : k == 2 ? new int[]{800, 2200} : k == 3 ? own(app) : new int[]{500, 2400}; }
    /** 29.11 (тестер, SDR): своя смуга TX — межі з Опцій; некоректні (менше 100 Гц ширини) — типова 500–2400. */
    static int[] own(App app) {
        int lo = (int) Math.max(100, Math.min(3000, App.num(app.setting("tx_lo", "500"), 500)));
        int hi = (int) Math.max(100, Math.min(3000, App.num(app.setting("tx_hi", "2400"), 2400)));
        return hi - lo >= 100 ? new int[]{lo, hi} : new int[]{500, 2400};
    }
    /** 29.11 (тестер, SDR): своя смуга TX (межі від і до) і нижня межа прийому. */
    static void items(AppOpts.J j, App app) {
        if ("3".equals(app.setting("tx_band", "0"))) { int[] ob = TxFreq.own(app); // 29.11: своя смуга — межі від і до
            j.item("n", "x.txlo", "TX від, Гц", null).v(String.valueOf(ob[0])).f("hl", "Своя смуга передачі\n\nМежі, у яких програма вибирає частоту TX і куди переносить її з-поза смуги. 100–3000 Гц, ширина не менше 100 Гц. Для SDR і трансиверів з широким фільтром.").end();
            j.item("n", "x.txhi", "TX до, Гц", null).v(String.valueOf(ob[1])).f("hl", "Своя смуга передачі\n\nМежі, у яких програма вибирає частоту TX і куди переносить її з-поза смуги. 100–3000 Гц, ширина не менше 100 Гц. Для SDR і трансиверів з широким фільтром.").end(); }
        j.item("s", "x.rxwide", "Прийом від", "Нижня межа пошуку станцій FT8. 100 Гц — для SDR і широкого фільтра; станції нижче 200 Гц трапляються рідко").v(app.setting("rx_wide", "0"))
                .opts(new String[]{"0", "1"}, new String[]{"200 Гц (типово)", "100 Гц (SDR, широкий фільтр)"}).end();
    }
    boolean outOfBand(float f) { int[] b = band(); return f < b[0] || f > b[1]; }

    /** TX поза смугою — попередити (раз на кожну нову частоту), якщо автовибір не перенесе. */
    void checkEdge() {
        float cur = app.qso.txHz;
        if (!outOfBand(cur)) { warnedHz = -1; return; }
        boolean auto = !"0".equals(app.setting("auto_txfreq", "1"));
        boolean holdQso = app.qso.syncFreq && app.qso.haveTarget();
        if (auto && !holdQso) return;
        int hz = Math.round(cur);
        if (hz == warnedHz) return;
        warnedHz = hz;
        int[] b = band();
        app.note("Частота TX " + hz + " Гц — на краю смуги трансивера (" + b[0] + "–" + b[1] + " Гц): сигнал може бути слабким");
    }

    void auto(List<Rx> msgs) {
        QsoEngine qso = app.qso;
        long nowMs = System.currentTimeMillis();
        int mySeq = qso.mySeq();
        if (lastDecSlot >= 0) {
            int sq = app.cycle.seq(lastDecSlot); // lastDecSlot — початок циклу (мс)
            if (!(sq == mySeq && qso.activated())) { // у своєму слоті під час передачі нас не чути — знімок не беремо
                List<Float> occ = new ArrayList<Float>();
                if (msgs != null) for (Rx m : msgs) if (m.freqHz > 0.01f && !qso.isMe(m.from)) occ.add(m.freqHz);
                float[] f = new float[occ.size()];
                for (int i = 0; i < f.length; i++) f[i] = occ.get(i);
                slotOcc[sq] = f; slotOccAt[sq] = nowMs;
            }
        }
        if (app.station.transmitting()) return;
        float cur = qso.txHz;
        if (nowMs - txHzManualAt < 30 * 60000L && !outOfBand(cur)) return;
        // 22.11 (тестер: 7 переїздів за 9 хв без передачі): поки передачу не ввімкнено — частоту не чіпаємо (лише якщо поза смугою);
        // вільне місце вибираємо в момент увімкнення — tick().
        if (!qso.activated() && !outOfBand(cur)) return;
        float[] occ = slotOcc[mySeq];
        boolean fresh = occ != null && nowMs - slotOccAt[mySeq] < 3 * 60000L;
        if (!fresh) occ = new float[0];
        int[] band = band();
        if (qso.haveTarget()) {
            if (qso.syncFreq && !outOfBand(cur)) return;
            // під час QSO — лише якщо кореспондент двічі повторює попереднє (нас не прийняв) і на нашій частоті чужий сигнал: малий крок
            if (outOfBand(cur)) { move(cur, best(occ, band, cur, false)); return; }
            if (qso.theyRepeat() < 2 || !busy(occ, cur)) return;
            float to = best(occ, band, cur, true);
            qso.theyRepeatReset();
            if (to < 0) { Report.ev("Частота TX зайнята, кореспондент нас не приймає, вільного місця поруч немає — лишаюсь на " + Math.round(cur) + " Гц"); return; }
            move(cur, to);
            return;
        }
        // CQ / перед викликом: свіжий знімок нашого слоту
        if (!busy(occ, cur) && !outOfBand(cur)) return;
        float to = best(occ, band, cur, false);
        if (to < 0) return; // немає вільного — лишаємось (передачу не зупиняємо ніколи)
        move(cur, to);
    }

    private boolean wasActive;

    /** Щосекунди: передачу щойно ввімкнено (CQ, виклик, АВТО) — якщо наша частота зайнята у свіжому знімку свого слоту, перейти на вільну. */
    void tick() {
        QsoEngine qso = app.qso;
        boolean act = qso.activated();
        boolean start = act && !wasActive;
        wasActive = act;
        if (!start || app.station.transmitting() || "0".equals(app.setting("auto_txfreq", "1"))) return;
        long nowMs = System.currentTimeMillis();
        float cur = qso.txHz;
        if (nowMs - txHzManualAt < 30 * 60000L || qso.syncFreq && qso.haveTarget()) return;
        int sq = qso.mySeq();
        float[] occ = slotOcc[sq];
        if (occ == null || nowMs - slotOccAt[sq] > 3 * 60000L || !busy(occ, cur)) return;
        move(cur, best(occ, band(), cur, false));
    }

    static boolean busy(float[] occ, float cur) { for (float o : occ) if (Math.abs(o - cur) < 60) return true; return false; }

    /** Найкраще місце: near — найближче з відступом ≥ 60 Гц від чужих (малий крок під час QSO); інакше — найпросторіше з невеликою перевагою близьких. −1 — немає. */
    static float best(float[] occ, int[] band, float cur, boolean near) {
        float best = -1, bestS = -1e9f;
        for (int f = band[0] + 100; f <= band[1] - 100; f += 10) {
            float d = 5000f;
            for (float o : occ) d = Math.min(d, Math.abs(o - f));
            if (d < 60) continue;
            float s = near ? -Math.abs(f - cur) : d - Math.abs(f - cur) * 0.02f;
            if (s > bestS) { bestS = s; best = f; }
        }
        return best;
    }

    void move(float cur, float to) {
        if (to < 0) return;
        int hz = Math.round(to);
        if (hz == Math.round(cur)) return;
        app.qso.txHz = hz;
        app.set("txhz", String.valueOf(hz));
        if (outOfBand(cur)) { int[] b = band(); app.note("Частота TX " + Math.round(cur) + " Гц поза смугою " + b[0] + "–" + b[1] + " Гц — перенесено на " + hz + " Гц"); } // 0.1.7 (Б7)
        Report.ev("Автовибір частоти TX: " + Math.round(cur) + " → " + hz + " Гц" + (app.qso.haveTarget() ? " (кореспондент нас не приймає — частота зайнята)" : ""));
    }
}
