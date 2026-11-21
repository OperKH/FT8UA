package ua.ft8ua.core;

import ua.ft8ua.core.web.Http;
import ua.ft8ua.desk.JdbcDb;

import java.io.File;
import java.util.*;

/** K4: фонові потоки ядра — одна фабрика Bg; після App.close() живих потоків ядра немає (декодер — свій пул, поза перевіркою). */
public class ThreadsTest {
    static int fails = 0, n = 0;
    static void check(String w, boolean ok) { n++; if (!ok) fails++; System.out.println((ok ? "  ✓ " : "  ✗ ") + w); }
    static final class P implements App.Platform {
        public Station.AudioOut audioOut() { return new Station.AudioOut() { public int rate() { return 48000; } public void play(float[] w) { } public void stop() { } }; }
        public Station.Ptt ptt() { return new Station.Ptt() { public void ptt(boolean on) { } }; }
        public boolean setDial(long hz) { return true; }
        public byte[] asset(String nm) { return null; }
    }

    /** Живі потоки ядра (ft8ua-…, ua-…), крім декодера (власний пул на весь процес). */
    static List<String> coreThreads() {
        List<String> out = new ArrayList<String>();
        for (Thread t : Thread.getAllStackTraces().keySet()) {
            String nm = t.getName();
            if (!t.isAlive() || !(nm.startsWith("ft8ua") || nm.startsWith("ua-"))) continue;
            if (nm.startsWith("ft8ua-dec") || nm.startsWith("ft8ua-ft4")) continue;
            out.add(nm);
        }
        return out;
    }

    static String cmd(App app, String q) { return new String(app.handle(new Http.Request("POST", "/api/cmd?c=" + q)).body, java.nio.charset.StandardCharsets.UTF_8); }

    /** К3, К4, В9, В1: «Стоп» не чекає ні довгих команд, ні розшифровки; розшифровка + виклик/діапазон/очищення не взаємоблокуються. */
    static void stopNoHang(final App app) throws Exception {
        System.out.println("«Стоп» під час розшифровки й зміни діапазону (К4, В9)");
        app.follow("K1ABC");
        final Object hold = new Object();
        Thread longCmd = new Thread(new Runnable() { public void run() { // довга команда тримає монітор app (як тест CAT / перевідкриття трансивера)
            synchronized (app) { synchronized (hold) { hold.notifyAll(); } try { Thread.sleep(1500); } catch (InterruptedException e) { return; } }
        } }, "test-long");
        synchronized (hold) { longCmd.start(); hold.wait(2000); }
        final List<Rx> fresh = new ArrayList<Rx>();
        fresh.add(new Rx("K1ABC W9XYZ FN42", -5, 0.1f, 1200, 0, 14074000, false));
        fresh.add(new Rx("CQ K1ABC FN42", -7, 0.1f, 1500, 0, 14074000, false));
        Thread dec = new Thread(new Runnable() { public void run() { app.onDecoded(1000, fresh, true); } }, "test-dec");
        long t0 = System.currentTimeMillis();
        dec.start(); dec.join(1000);
        check("розшифровка відстежуваних, поки app зайнято, не чекає: " + (System.currentTimeMillis() - t0) + " мс", !dec.isAlive());
        t0 = System.currentTimeMillis();
        String r = cmd(app, "stop");
        check("stop, поки app зайнято: " + (System.currentTimeMillis() - t0) + " мс", r.contains("\"ok\":true") && System.currentTimeMillis() - t0 < 700);
        longCmd.join();

        final long end = System.currentTimeMillis() + 2000;
        final int[] errs = {0};
        Thread d2 = new Thread(new Runnable() { public void run() {
            for (long s = 0; System.currentTimeMillis() < end; s += 15000) try { app.onDecoded(s, fresh, true); } catch (Throwable e) { errs[0]++; }
        } }, "test-dec2");
        Thread ui = new Thread(new Runnable() { public void run() {
            for (int i = 0; System.currentTimeMillis() < end; i++) try {
                cmd(app, "band&i=" + (i % 2)); cmd(app, "clear");
                App.Heard h = null;
                synchronized (app.heard) { if (!app.heard.isEmpty()) h = app.heard.get(app.heard.size() - 1); }
                if (h != null) cmd(app, "call&k=" + java.net.URLEncoder.encode(h.key(), "UTF-8"));
                cmd(app, "stop");
            } catch (Throwable e) { errs[0]++; }
        } }, "test-ui");
        d2.start(); ui.start();
        d2.join(8000); ui.join(8000);
        check("розшифровка + виклик/діапазон/очищення/стоп 2 с — без зависання", !d2.isAlive() && !ui.isAlive() && errs[0] == 0);
        if (d2.isAlive() || ui.isAlive()) { System.out.println("ЗАВИСЛО — вихід"); System.exit(1); }

        app.qso.autopilot = true; app.qso.setActivated(true);
        app.stopAll();
        check("stopAll (обрив сайту, «Стоп TX» у шторці): передача й АВТО вимкнені", !app.qso.activated() && !app.qso.autopilot && "0".equals(app.setting("autopilot", "?")));
        app.qso.autopilot = true; app.qso.setActivated(true);
        boolean rxWas = app.station.rxOn;
        cmd(app, "rx");
        check("rx (вимкнути прийом) вимикає й АВТО (В1)", app.station.rxOn == !rxWas && !app.qso.activated() && !app.qso.autopilot);
        if (!app.station.rxOn) cmd(app, "rx");
    }

    /** В4: неправдоподібне відсіюється в Station.convert — до c.all (автомат QSO), не лише для екрана; відкинуте не мітиться «показаним». */
    static void plausibleFirst(App app) {
        System.out.println("Фільтр неправдоподібних — до автомата QSO (В4)");
        check("App ставить фільтр станції", app.station.filter != null);
        Station.Filter was = app.station.filter;
        final boolean[] drop = {true};
        app.station.filter = new Station.Filter() { public List<Rx> keep(List<Rx> l) {
            List<Rx> o = new ArrayList<Rx>(); for (Rx r : l) if (!drop[0] || !r.text.contains("2Z1FFS")) o.add(r); return o;
        } };
        List<Ft8Wsjt.Decode> res = new ArrayList<Ft8Wsjt.Decode>();
        for (String t : new String[]{"UT3UTX 2Z1FFS JN63", "CQ K1ABC FN42"}) { Ft8Wsjt.Decode d = new Ft8Wsjt.Decode(); d.text = t; d.snr = -20; d.freq = 1000; res.add(d); }
        Station.Cyc c = new Station.Cyc(0);
        List<Rx> out = app.station.convert(res, c, true);
        check("хибне 2Z1FFS не дійшло до c.all, справжнє — дійшло", out.size() == 1 && out.get(0).from.equals("K1ABC"));
        drop[0] = false;
        out = app.station.convert(res, c, true);
        check("відкинуте не позначено показаним (наступний прохід може його взяти)", out.size() == 1 && out.get(0).from.equals("2Z1FFS"));
        app.station.filter = was;
    }

    public static void main(String[] a) throws Exception {
        File db = File.createTempFile("threads", ".db"); db.delete();
        App app = new App(new JdbcDb(db.getPath()), new P(), System::currentTimeMillis);
        app.handle(new Http.Request("POST", "/api/cmd?c=set&k=callsign&v=UT3UTX"));

        System.out.println("Фабрика Bg");
        final Object gate = new Object();
        Thread loop = Bg.start(new Runnable() { public void run() {
            while (true) { try { Thread.sleep(60000); } catch (InterruptedException e) { return; } }
        } }, "test-loop");
        Thread wait = Bg.start(new Runnable() { public void run() {
            synchronized (gate) { try { gate.wait(); } catch (InterruptedException e) { return; } }
        } }, "ft8ua-test-wait");
        check("ім'я з префіксом ft8ua-, daemon", loop.getName().equals("ft8ua-test-loop") && loop.isDaemon() && wait.getName().equals("ft8ua-test-wait"));
        check("у реєстрі: " + Bg.alive().size() + " живих", Bg.alive().contains(loop) && Bg.alive().contains(wait));
        check("до close() — потоки ядра є (" + coreThreads() + ")", !coreThreads().isEmpty());

        stopNoHang(app);
        plausibleFirst(app);

        System.out.println("App.close() зупиняє всі");
        long t0 = System.currentTimeMillis();
        app.close();
        long ms = System.currentTimeMillis() - t0;
        List<String> left = coreThreads();
        for (int i = 0; i < 30 && !left.isEmpty(); i++) { Thread.sleep(100); left = coreThreads(); }
        check("після close() живих потоків ядра нема" + (left.isEmpty() ? "" : ": " + left), left.isEmpty());
        check("реєстр Bg порожній", Bg.alive().isEmpty());
        check("close() не чекає довше 2 с (" + ms + " мс)", ms < 2000);

        System.out.println("Після close() фабрика працює (новий запуск сервісу в тому ж процесі)");
        Thread again = Bg.start(new Runnable() { public void run() { } }, "again");
        again.join(1000);
        check("новий потік стартує й завершується", !again.isAlive());
        BandInfo.startAuto();
        check("автооновлення прохідності перезапускається після close()", coreThreads().contains("ft8ua-bandinfo-auto"));
        Bg.stopAll(1000);

        System.out.println(fails == 0 ? "ПОТОКИ: УСІ " + n + " ПЕРЕВІРОК ЗЕЛЕНІ" : "ПОТОКИ: ПРОВАЛЕНО " + fails);
        System.exit(fails == 0 ? 0 : 1);
    }
}
