package ua.ft8ua.core;

import ua.ft8ua.desk.JdbcDb;
import java.io.File;
import java.util.*;

/** Годинник 13.11: база (інтернет/GPS/вручну) + поправка за ефіром; синхронізація не стирає поправку за ефіром; поріг 0,25 с. */
public class ClockTest {
    static int fails = 0, n = 0;
    static void check(String w, boolean ok) { n++; if (!ok) fails++; System.out.println((ok ? "  ✓ " : "  ✗ ") + w); }
    static List<Rx> cyc(float dt) { List<Rx> l = new ArrayList<Rx>(); String[] c = {"SP6CA", "DL4YA", "OE5ROR", "TA2EE", "IZ0MIT", "HA1BF"}; for (int i = 0; i < c.length; i++) l.add(new Rx("CQ " + c[i] + " JO80", -10, dt + (i % 3) * 0.02f, 500 + i * 200, 0, 7074000, false)); return l; }
    static final class P implements App.Platform {
        public Station.AudioOut audioOut() { return new Station.AudioOut() { public int rate() { return 48000; } public void play(float[] w) { } public void stop() { } }; }
        public Station.Ptt ptt() { return on -> { }; }
        public boolean setDial(long hz) { return true; }
        public byte[] asset(String nm) { return null; }
    }
    public static void main(String[] a) throws Exception {
        File db = File.createTempFile("clock", ".db"); db.delete();
        App app = new App(new JdbcDb(db.getPath()), new P(), System::currentTimeMillis);
        app.set("my.call", "UT3UTX"); app.loadSettings();
        app.set("clock_air_auto", "1");
        app.clk.air(cyc(0.5f));
        check("один цикл +0,5 с — ще не правимо", app.clockAir == 0);
        app.clk.air(cyc(0.5f));
        check("два цикли +0,5 с — поправка за ефіром ≈ −500 мс", app.clockAir <= -480 && app.clockAir >= -560);
        long air = app.clockAir;
        app.clockSetBase(120);
        check("синхронізація (база +120) не стирає поправку за ефіром", app.clockAir == air && app.cycle.offsetMs == 120 + air);
        app.clk.air(cyc(0.3f)); app.clk.air(cyc(0.3f));
        check("не частіше разу на 2 хв", app.clockAir == air);
        app.loadSettings();
        check("після перезапуску база й поправка збережені", app.clockBase == 120 && app.clockAir == air);
        App b = new App(new JdbcDb(db.getPath()), new P(), System::currentTimeMillis);
        b.clk.air(cyc(0.15f)); b.clk.air(cyc(0.15f));
        check("менше 0,25 с — не чіпаємо", b.clockAir == air);
        System.out.println(fails == 0 ? "ГОДИННИК: УСІ " + n + " ПЕРЕВІРОК ЗЕЛЕНІ" : "ГОДИННИК: ПРОВАЛЕНО " + fails + " з " + n);
        System.exit(fails == 0 ? 0 : 1);
    }
}
