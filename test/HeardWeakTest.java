package ua.ft8ua.core;

import ua.ft8ua.core.db.LogStore;
import ua.ft8ua.desk.JdbcDb;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.*;

/** A3: підказка «тебе чують слабо» — медіана (як чують нас − як чуємо ми), поріг −8 дБ, ≥ 6 замірів; у лампі й звіті, колір не змінює. */
public class HeardWeakTest {
    static int fails = 0, n = 0;
    static void check(String w, boolean ok, Object got) { n++; if (!ok) fails++; System.out.println((ok ? "  ✓ " : "  ✗ ") + w + (ok ? "" : " → " + got)); }

    public static void main(String[] a) throws Exception {
        String s = HeardWeak.summary(Arrays.asList(-12, -10, -14, -9, -11, -15), 6, 0);
        check("медіана −11,5 → «слабо: на 11 дБ гірше»", s.startsWith("слабо: на 11 дБ гірше, ніж ви їх (6 QSO за добу)"), s);
        s = HeardWeak.summary(Arrays.asList(-2, 1, 0, -3, 2, -1, 0), 4, 3);
        check("симетрично — «як ви їх», джерела QSO і PSK", s.equals("як ви їх (0 дБ, 4 QSO, 3 PSK за добу)"), s);
        check("замало замірів (5) — порожньо", HeardWeak.summary(Arrays.asList(-20, -20, -20, -20, -20), 5, 0).isEmpty(), "");
        check("поріг: медіана −7 — ще «як ви їх»", HeardWeak.summary(Arrays.asList(-7, -7, -7, -7, -7, -7), 6, 0).startsWith("як ви їх (-7"), "");
        check("RST 599 і сміття — не дБ", HeardWeak.num("599") == null && HeardWeak.num("R-10") == null && HeardWeak.num("+05") == 5 && HeardWeak.num(" -12") == -12, "");

        File db = File.createTempFile("heardweak", ".db"); db.delete();
        App app = new App(new JdbcDb(db.getPath()), new App.Platform() {
            public Station.AudioOut audioOut() { return new Station.AudioOut() { public int rate() { return 48000; } public void play(float[] w) { } public void stop() { } }; }
            public Station.Ptt ptt() { return new Station.Ptt() { public void ptt(boolean on) { } }; }
            public boolean setDial(long hz) { return true; }
            public byte[] asset(String nm) { return null; }
        }, Cycle.SYSTEM);
        SimpleDateFormat f = new SimpleDateFormat("yyyyMMdd", Locale.ROOT); f.setTimeZone(TimeZone.getTimeZone("UTC"));
        String today = f.format(new Date());
        int[][] r = {{-5, -17}, {-8, -20}, {0, -9}, {-10, -24}, {-3, -15}, {-12, -22}, {-6, -18}};
        for (int i = 0; i < r.length; i++) {
            LogStore.Qso q = new LogStore.Qso();
            q.call = "DL" + i + "AA"; q.mode = "FT8"; q.band = "40m"; q.freq = "7.074000"; q.date = today; q.timeOn = "1000" + i + "0"; q.dateOff = today; q.timeOff = q.timeOn;
            q.rstSent = String.valueOf(r[i][0]); q.rstRcvd = String.valueOf(r[i][1]); q.station = "UT3UTX"; q.myGrid = "KO50"; q.comment = "";
            app.store.add(q, System.currentTimeMillis());
        }
        LogStore.Qso t = new LogStore.Qso(); t.call = "TEST1"; t.mode = "FT8"; t.band = "40m"; t.date = today; t.timeOn = "110000"; t.rstSent = "0"; t.rstRcvd = "30"; t.comment = TestAir.MARK; t.station = "UT3UTX";
        app.store.add(t, System.currentTimeMillis());
        { // старше доби — не враховується
            Calendar c = Calendar.getInstance(TimeZone.getTimeZone("UTC")); c.add(Calendar.HOUR, -26);
            String od = f.format(c.getTime()); SimpleDateFormat hf = new SimpleDateFormat("HHmmss", Locale.ROOT); hf.setTimeZone(TimeZone.getTimeZone("UTC"));
            for (int i = 0; i < 4; i++) { LogStore.Qso q = new LogStore.Qso(); q.call = "OLD" + i; q.mode = "FT8"; q.band = "40m"; q.date = od; q.timeOn = hf.format(c.getTime()); q.rstSent = "0"; q.rstRcvd = "30"; q.station = "UT3UTX"; q.comment = ""; app.store.add(q, System.currentTimeMillis()); }
        }
        String hw = app.heardWeak.text();
        check("журнал: 7 QSO, медіана −12 (тестове QSO не враховано)", hw.startsWith("слабо: на 12 дБ гірше, ніж ви їх (7 QSO за добу)"), hw);
        String st = app.state();
        check("у лампі «Як тебе чують»", st.contains("Як тебе чують") && st.contains("на 12 дБ гірше"), "");
        boolean lvOk = true;
        for (Lamp.Chk k : app.lamp.checks()) if (k.name.equals("Як тебе чують") && k.lv != 0) lvOk = false;
        check("лише підказка — колір лампи не змінює (рівень 0)", lvOk, "");
        check("у звіті для розробника", new String(Report.build(app), "UTF-8").contains("Як тебе чують: слабо"), "");
        System.out.println(fails == 0 ? "ЯК ТЕБЕ ЧУЮТЬ: УСІ " + n + " ПЕРЕВІРОК ЗЕЛЕНІ" : "ЯК ТЕБЕ ЧУЮТЬ: ПРОВАЛЕНО " + fails + " з " + n);
        System.exit(fails == 0 ? 0 : 1);
    }
}
