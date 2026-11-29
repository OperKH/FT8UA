package ua.ft8ua.core;

import ua.ft8ua.desk.JdbcDb;

import java.io.File;
import java.util.*;

/** B7: вільна частота без стопу — знімок нашого слоту (лише без нашої передачі), перед CQ — найпросторіше місце,
 *  під час QSO — лише коли кореспондент двічі повторює і частота зайнята, малим кроком; немає місця — лишаємось, передачу не зупиняємо. */
public class FreeFreqTest {
    static int fails = 0, n = 0;
    static void check(String w, boolean ok, Object got) { n++; if (!ok) fails++; System.out.println((ok ? "  ✓ " : "  ✗ ") + w + (ok ? "" : " → " + got)); }

    static App app;
    static List<Rx> at(int seq, float... hz) { List<Rx> l = new ArrayList<Rx>(); for (float f : hz) l.add(new Rx("CQ DL" + (int) f + " JO50", -10, 0.1f, f, seq, app.qso.band, false)); return l; }
    static void snap(int seq, float... hz) { app.txf.lastDecSlot = seq * 15000L; app.txf.auto(at(seq, hz)); }

    public static void main(String[] a) throws Exception {
        File db = File.createTempFile("freefreq", ".db"); db.delete();
        app = new App(new JdbcDb(db.getPath()), new App.Platform() {
            public Station.AudioOut audioOut() { return new Station.AudioOut() { public int rate() { return 48000; } public void play(float[] w) { } public void stop() { } }; }
            public Station.Ptt ptt() { return new Station.Ptt() { public void ptt(boolean on) { } }; }
            public boolean setDial(long hz) { return true; }
            public byte[] asset(String nm) { return null; }
        }, Cycle.SYSTEM);
        app.set("callsign", "UT3UTX"); app.set("grid", "KO50");
        app.qso.myCall = "UT3UTX"; app.qso.myGrid = "KO50";
        app.qso.txHz = 1500;
        app.qso.cq(1); // мій слот 0, CQ, передача ще не ввімкнена

        System.out.println("Перед CQ: свіжий знімок нашого слоту");
        snap(0, 1510, 1900);
        check("передачу не ввімкнено — частоту не чіпаємо (22.11: не скакати щохвилини)", app.qso.txHz == 1500, app.qso.txHz);
        app.txf.tick(); // ще не ввімкнено
        check("tick без увімкнення — лишаємось", app.qso.txHz == 1500, app.qso.txHz);
        app.qso.setActivated(true); app.txf.tick(); // натиснули CQ
        float f1 = app.qso.txHz;
        check("CQ: наша 1500 зайнята (1510) — перейшли на вільне місце", Math.abs(f1 - 1510) >= 60 && Math.abs(f1 - 1900) >= 60 && f1 != 1500, f1);
        snap(1, f1); // чужий слот — на нашу частоту не впливає
        check("сигнал на нашій частоті в чужому слоті — лишаємось", app.qso.txHz == f1, app.qso.txHz);

        app.qso.setActivated(false); app.txf.tick();
        System.out.println("Під час QSO");
        app.qso.callStation(new Rx("CQ DL1AA JO50", -10, 0.1f, 1200, 1, app.qso.band, false));
        app.qso.setActivated(true);
        app.qso.txHz = 1500;
        snap(0, 1510); // ми в цьому слоті передаємо — знімок не береться
        check("у своєму слоті під час передачі знімок не береться (лишається попередній)", app.txf.slotOcc[0].length == 2, Arrays.toString(app.txf.slotOcc[0]));
        app.txf.slotOcc[0] = new float[]{1510}; app.txf.slotOccAt[0] = System.currentTimeMillis();
        app.qso.theyRepeat = 0; app.txf.lastDecSlot = 15000; app.txf.auto(at(1));
        check("QSO іде, частота зайнята — лишаємось (не стрибаємо без потреби)", app.qso.txHz == 1500, app.qso.txHz);
        app.qso.theyRepeat = 2; app.txf.auto(at(1));
        float f2 = app.qso.txHz;
        check("кореспондент двічі повторює + чужий сигнал на нашій — малий крок (≤ 80 Гц)", f2 != 1500 && Math.abs(f2 - 1500) <= 80 && Math.abs(f2 - 1510) >= 60, f2);
        check("після стрибка лічильник повторів скинуто", app.qso.theyRepeat() == 0, app.qso.theyRepeat());
        check("передача не зупинена", app.qso.activated(), app.qso.activated());
        app.qso.txHz = 1500; app.qso.theyRepeat = 2; app.txf.slotOcc[0] = new float[]{1700}; app.txf.auto(at(1));
        check("повторює, але наша частота вільна — лишаємось", app.qso.txHz == 1500, app.qso.txHz);
        float[] full = new float[60]; for (int i = 0; i < full.length; i++) full[i] = 450 + 35 * i;
        app.txf.slotOcc[0] = full; app.qso.theyRepeat = 2; app.txf.auto(at(1));
        check("вільного місця немає — лишаємось і передаємо далі", app.qso.txHz == 1500 && app.qso.activated(), app.qso.txHz);
        app.txf.slotOccAt[0] = System.currentTimeMillis() - 10 * 60000L; app.txf.slotOcc[0] = new float[]{1510}; app.qso.theyRepeat = 2; app.txf.auto(at(1));
        check("знімок старий (10 хв) — не стрибаємо наосліп", app.qso.txHz == 1500, app.qso.txHz);

        System.out.println("Вибір місця");
        int[] band = {500, 2400};
        check("найближче вільне: 1500 при сигналах 1500/1520 → 1440", TxFreq.best(new float[]{1500, 1520}, band, 1500, true) == 1440, TxFreq.best(new float[]{1500, 1520}, band, 1500, true));
        check("усе зайнято — −1", TxFreq.best(full, band, 1500, true) < 0, TxFreq.best(full, band, 1500, true));
        // 0.1.7 (Б7): перенесення з-поза смуги — зрозуміле повідомлення
        app.set("tx_band", "0"); app.txf.move(295, 770);
        check("295 Гц поза смугою → повідомлення «перенесено на 770»", app.noteText.equals("Частота TX 295 Гц поза смугою 500–2400 Гц — перенесено на 770 Гц"), app.noteText);
        String was = app.noteText; app.txf.move(1200, 1500);
        check("перенесення в межах смуги — без повідомлення", app.noteText.equals(was), app.noteText);
        // 29.11 (тестер, SDR): своя смуга TX через Опції
        AppOpts.setTable(app, "x.txband", "3"); AppOpts.setTable(app, "x.txlo", "150"); String r = AppOpts.setTable(app, "x.txhi", "2950");
        check("своя смуга 150–2950", Arrays.equals(app.txf.band(), new int[]{150, 2950}) && r.contains("150–2950"), Arrays.toString(app.txf.band()) + " " + r);
        check("своя: 2700 Гц у смузі", !app.txf.outOfBand(2700), "поза");
        r = AppOpts.setTable(app, "x.txlo", "2900");
        check("межі ближче 100 Гц → типова 500–2400 і пояснення", Arrays.equals(app.txf.band(), new int[]{500, 2400}) && r.contains("діє 500–2400"), Arrays.toString(app.txf.band()) + " " + r);
        check("TX до > 3000 — відмова", AppOpts.setTable(app, "x.txhi", "3500").contains("false"), "прийнято");
        AppOpts.setTable(app, "x.rxwide", "1");
        check("«Прийом від 100 Гц» → декодер 100", app.station.rxLo == 100, app.station.rxLo);
        AppOpts.setTable(app, "x.rxwide", "0"); AppOpts.setTable(app, "x.txband", "0");
        check("типові: прийом 200, TX 500–2400", app.station.rxLo == 200 && Arrays.equals(app.txf.band(), new int[]{500, 2400}), app.station.rxLo);
        System.out.println(fails == 0 ? "ВІЛЬНА ЧАСТОТА: УСІ " + n + " ПЕРЕВІРОК ЗЕЛЕНІ" : "ВІЛЬНА ЧАСТОТА: ПРОВАЛЕНО " + fails + " з " + n);
        System.exit(fails == 0 ? 0 : 1);
    }
}
