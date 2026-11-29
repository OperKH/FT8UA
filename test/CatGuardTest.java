package ua.ft8ua.core;

import ua.ft8ua.core.cat.Cat;
import ua.ft8ua.core.web.Http;
import ua.ft8ua.desk.JdbcDb;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * Сторожа CAT (12.11.2026): порт зник → передача зупинена й вимкнена, лампа «CAT втрачено», перепідключення, PTT OFF першим;
 * поки CAT немає — передачу не ввімкнути; стоп передачі при КСХ ≥ 3 чотири секунди поспіль; журнал причин передачі.
 */
public class CatGuardTest {
    static int fails = 0, n = 0;
    static void check(String w, boolean ok) { n++; if (!ok) fails++; System.out.println((ok ? "  ✓ " : "  ✗ ") + w); }

    static volatile boolean connected = true;
    static volatile int reopens = 0, quits = 0;
    static final List<String> sent = Collections.synchronizedList(new ArrayList<String>());
    static final List<String> alerts = new ArrayList<String>();
    static Cat cat;
    static volatile int replyBaud = 0; // >0 — трансивер відповідає на запит частоти лише на цій швидкості

    static final class Plat implements App.Platform, App.Devices, Lamp.Health, App.Alerts {
        public Station.AudioOut audioOut() { return new Station.AudioOut() { public int rate() { return 48000; } public void play(float[] w) { } public void stop() { } }; }
        public Station.Ptt ptt() { return on -> { Cat c = cat; if (c != null) c.ptt(on); }; }
        public boolean setDial(long hz) { return true; }
        public byte[] asset(String nm) { return null; }
        public List<String> soundDevices(boolean in) { return new ArrayList<String>(); }
        public List<String> serialPorts() { return Arrays.asList("USB: test [0001:0002/0]"); }
        public String rigStatus() { return connected ? "ok" : "lost"; }
        public String soundStatus() { return "ok"; }
        public String reopenRig() { reopens++; connected = true; cat.ptt(false); return ""; }
        public String reopenSound() { return ""; }
        public void setVolume(float v) { }
        public Cat cat() { return cat; }
        public Boolean rigConnected() { return connected; }
        public Boolean backgroundAllowed() { return null; }
        public void called(String from, int snr, String text) { }
        public void info(String msg) { alerts.add(msg); }
        public void quit() { quits++; }
    }

    static App app;
    static String get(String url) { Http.Request r = new Http.Request("GET", url); r.headers.put("User-Agent", "Mozilla/5.0 (Linux; Android 15) WebView"); r.headers.put("Sec-Fetch-Site", "same-origin"); /* як екран (WebView) */ return new String(app.handle(r).body, StandardCharsets.UTF_8); }

    public static void main(String[] a) throws Exception {
        File db = File.createTempFile("catguard", ".db"); db.delete();
        cat = new Cat(Cat.ICOM, 0x94, Cat.PTT_CAT, new Cat.Link() {
            public void write(byte[] b) {
                StringBuilder s = new StringBuilder(); for (byte x : b) s.append(String.format("%02X", x & 0xFF)); sent.add(s.toString());
                if (replyBaud > 0 && app != null && b.length == 6 && (b[4] & 0xFF) == 0x03 && app.rigBaud(ua.ft8ua.core.cat.Rigs.byName(app.setting("desk.rig", ""))) == replyBaud)
                    cat.onData(new byte[]{(byte) 0xFE, (byte) 0xFE, (byte) 0xE0, (byte) cat.civ, 0x03, 0x00, 0x40, 0x07, 0x07, 0x00, (byte) 0xFD});
            }
            public void setRts(boolean on) { }
            public void setDtr(boolean on) { }
        });
        app = new App(new JdbcDb(db.getPath()), new Plat(), System::currentTimeMillis);
        get("/api/cmd?c=set&k=callsign&v=UT3UTX");
        get("/api/cmd?c=set&k=grid&v=KO50");
        app.set("desk.port", "USB: test [0001:0002/0]");
        app.set("desk.ptt", "CAT");

        app.guards.catGuard();
        check("порт на місці — CAT не втрачено", !app.catLost);
        app.qso.setActivated(true);
        check("передачу ввімкнено", app.qso.activated());

        connected = false;
        app.guards.catGuard();
        check("порт зник — CAT втрачено", app.catLost);
        check("передачу вимкнено одразу", !app.qso.activated() && !app.station.transmitting());
        check("підказка користувачу (КСХ, кабель, ферити)", app.noteText.contains("CAT втрачено") && !alerts.isEmpty());
        check("лампа: «CAT втрачено»", app.state().contains("CAT втрачено"));

        app.qso.setActivated(true);
        app.guards.catGuard();
        check("поки CAT немає — передачу не ввімкнути", !app.qso.activated());

        sent.clear();
        app.guards.catRetryAt = 0;
        app.guards.catGuard();
        for (int i = 0; i < 50 && app.guards.catReopening; i++) Thread.sleep(20);
        check("перепідключення спробовано", reopens == 1);
        check("після підключення першою іде команда «PTT OFF» (FE FE 94 E0 1C 00 00 FD)", !sent.isEmpty() && sent.get(0).equals("FEFE94E01C0000FD"));
        app.guards.catGuard();
        check("CAT відновлено", !app.catLost && app.noteText.contains("CAT відновлено"));

        // КСХ: 4 секунди поспіль ≥ 3,0 під час передачі → стоп
        get("/api/cmd?c=tune&v=1");
        boolean tx = app.station.transmitting();
        check("налаштування (тон) — йде передача", tx);
        app.qso.setActivated(true);
        for (int i = 0; i < 3; i++) { cat.swr = 130; app.guards.meterTick(); }
        check("3 с поганого КСХ — ще передаємо (лише попередження)", app.station.transmitting());
        cat.swr = 130; app.guards.meterTick();
        check("4 с поганого КСХ — передачу зупинено й вимкнено", !app.station.transmitting() && !app.qso.activated() && app.noteText.contains("КСХ"));

        get("/api/cmd?c=tune&v=1");
        for (int i = 0; i < 3; i++) { cat.swr = 130; app.guards.meterTick(); }
        cat.swr = 60; app.guards.meterTick();
        cat.swr = 130; app.guards.meterTick();
        check("короткі сплески КСХ (не поспіль) — передачу не зупинено", app.station.transmitting());
        app.station.stopTx();

        // 0.1.7 (Б6): ALC зависокий дві передачі поспіль, а нас не чули — одна підказка «Звук іде не з FT8UA?»
        app.guards.meterTick(); // кінець передачі вище
        app.guards.alcRuns = 0; app.guards.alcHinted = false;
        app.pskHeard.at = System.currentTimeMillis(); app.pskHeard.error = "";
        PskHeard.Spot sp = new PskHeard.Spot(); sp.ts = System.currentTimeMillis() - 60000; app.pskHeard.spots = new ArrayList<PskHeard.Spot>(Arrays.asList(sp));
        for (int k = 0; k < 2; k++) { get("/api/cmd?c=tune&v=1"); cat.alc = 130; app.guards.meterTick(); app.station.stopTx(); app.guards.meterTick(); }
        check("ALC 2 передачі, але PSK нас чув хвилину тому — без підказки", !app.guards.alcHinted && app.guards.alcRuns == 2);
        app.pskHeard.spots = new ArrayList<PskHeard.Spot>();
        get("/api/cmd?c=tune&v=1"); cat.alc = 130; app.guards.meterTick(); app.station.stopTx(); app.guards.meterTick();
        check("ALC 3 передачі, нас не чули 20 хв — підказка «Звук іде не з FT8UA?»", app.guards.alcHinted && app.noteText.startsWith("Звук іде не з FT8UA?"));
        app.guards.alcHinted = false; app.guards.alcRuns = 0;
        get("/api/cmd?c=tune&v=1"); cat.alc = 130; app.guards.meterTick(); app.station.stopTx(); app.guards.meterTick();
        get("/api/cmd?c=tune&v=1"); cat.alc = 40; app.guards.meterTick(); app.station.stopTx(); app.guards.meterTick();
        check("ALC високий лише в одній передачі — без підказки", !app.guards.alcHinted && app.guards.alcRuns == 0);
        app.pskHeard.at = 0;

        // журнал причин передачі
        get("/api/cmd?c=slot");
        String rep = new String(Report.build(app), StandardCharsets.UTF_8);
        check("звіт: зміна слоту вручну і команда з екрана", rep.contains("Слот TX") && rep.contains("вручну") && rep.contains("Команда slot — екран"));
        Http.Request r = new Http.Request("GET", "/api/cmd?c=slot"); r.remote = true;
        app.handle(r);
        rep = new String(Report.build(app), StandardCharsets.UTF_8);
        check("звіт: команда через сайт підписана «сайт»", rep.contains("Команда slot — сайт"));


        // 22.11 (тестер): лампа «CAT ✓» лише після відповіді трансивера
        app.catLost = false; connected = true; cat.freqAt = 0;
        app.set("desk.rig", "ICOM IC-7300");
        sent.clear();
        app.guards.catProbe();
        check("щойно підключено — ще не «не відповідає»", !app.guards.catSilent());
        app.guards.catOpenAt -= 20000;
        check("12+ с без відповіді — «CAT не відповідає»", app.guards.catSilent() && get("/api/state").contains("CAT: трансивер не відповідає"));
        app.guards.catProbeAt = 0; app.guards.catProbe();
        check("запит частоти надіслано (CI-V 03)", sent.stream().anyMatch(x -> x.endsWith("03FD")));
        cat.freqAt = System.currentTimeMillis();
        check("трансивер відповів — лампа CAT зелена", !app.guards.catSilent() && !get("/api/state").contains("не відповідає"));
        cat.freqAt = System.currentTimeMillis() - 80000;
        check("відповідав, а потім замовк — знову «CAT не відповідає»", app.guards.catSilent() && get("/api/state").contains("CAT: трансивер не відповідає"));
        cat.freqAt = System.currentTimeMillis();
        check("знову відповів — лампа зелена", !app.guards.catSilent());
        // 25.11 (тестер): модель без команди передачі
        app.set("desk.rig", "ICOM IC-821 / IC-821H");
        String pt = app.setting("desk.ptt", "");
        app.set("desk.ptt", "CAT"); app.lamp.voxModeAt = 0;
        check("без PTT по CAT — попередження", app.lamp.noTx().equals(Lamp.NO_CAT_PTT) && get("/api/state").contains(Lamp.NO_CAT_PTT));
        app.set("desk.ptt", "RTS");
        check("PTT = RTS — без попередження", app.lamp.noTx().isEmpty());
        app.set("desk.ptt", pt); app.lamp.voxModeAt = 0;
        app.set("desk.rig", ""); sent.clear(); cat.freqAt = 0;
        app.guards.catProbe(); app.guards.catOpenAt -= 20000; app.guards.catProbeAt = 0; app.guards.catProbe();
        check("без моделі (лише PTT) — не опитуємо й не жовтіємо", sent.isEmpty() && !app.guards.catSilent());
        // 27.11 (UT7AXA, UX7IW): «Тест CAT» сам знаходить швидкість порту
        app.set("desk.rig", "ICOM IC-7300"); app.set("desk.baud", ""); replyBaud = 19200; cat.freqAt = 0;
        String ct = get("/api/cmd?c=cattest");
        check("Тест CAT: знайдено 19200 бод і збережено", ct.contains("19200") && "19200".equals(app.setting("desk.baud", "")));
        replyBaud = 1; app.set("desk.baud", "");
        try { Thread.sleep(400); } catch (InterruptedException e) { } // 29.11: запізніла відповідь імітації з попереднього тесту не має зарахуватися цьому
        cat.freqAt = 0;
        ct = get("/api/cmd?c=cattest");
        check("Тест CAT: жодна швидкість — швидкість як була", ct.contains("ні на інших швидкостях") && app.setting("desk.baud", "").isEmpty());
        app.guards.catScan = true; ct = get("/api/cmd?c=cattest"); app.guards.catScan = false;
        check("Тест CAT: поки триває інший перебір — «уже триває», швидкість не чіпає", ct.contains("уже триває") && app.setting("desk.baud", "").isEmpty());
        app.qso.setActivated(true); replyBaud = 19200; ct = get("/api/cmd?c=cattest"); app.qso.setActivated(false);
        check("Тест CAT: TX увімкнено — швидкості не перебирає", !ct.contains("19200") && app.setting("desk.baud", "").isEmpty());
        replyBaud = 0;
        // 27.11 (UR5WAI): адреса CI-V з частоти, яку шле трансивер
        alerts.clear(); cat.civ = 0xB6; app.set("desk.civ", "B6");
        for (int i = 0; i < 2; i++) cat.onData(new byte[]{(byte) 0xFE, (byte) 0xFE, 0x00, (byte) 0x94, 0x00, 0x00, 0x40, 0x07, 0x07, 0x00, (byte) 0xFD});
        app.guards.catProbe();
        check("CI-V: трансивер шле з 94 — адресу змінено й сказано", cat.civ == 0x94 && "94".equals(app.setting("desk.civ", "")) && alerts.stream().anyMatch(x -> x.contains("адреси 94")));
        app.set("desk.civ", ""); app.set("desk.rig", "");
        // 23.11 (автор): автовимкнення, коли нікого не чути й ніхто не користується
        app.qso.setActivated(false); app.qso.autopilot = false; alerts.clear(); quits = 0;
        app.guards.idleFrom = 0; app.guards.idleOff();
        check("щойно запущено — не вимикає", quits == 0 && alerts.isEmpty());
        app.guards.idleFrom -= 59 * 60000L; app.lastHeardAt = 0; app.lastCmdAt = 0; app.guards.idleOff();
        check("59 хв тиші — попередження за 2 хв", quits == 0 && alerts.stream().anyMatch(x -> x.contains("вимкнеться за 2 хв")));
        get("/api/state?u=1"); app.guards.idleOff();
        check("дія людини — відлік спочатку, не вимикає", quits == 0 && !app.guards.idleWarned);
        app.guards.idleFrom -= 61 * 60000L; app.lastCmdAt = 0; app.guards.idleOff(); app.guards.idleOff();
        check("сон ПК: щойно попереджено — за секунду не вимикає", quits == 0 && app.guards.idleWarned);
        get("/api/cmd?c=set&k=p.vibrate&v=1"); app.guards.idleOff();
        check("зміна опції — теж дія людини", quits == 0 && !app.guards.idleWarned);
        app.lastCmdAt = 0; app.guards.idleOff(); app.guards.idleWarnAt -= 121000; app.guards.idleOff();
        check("61 хв тиші — вимкнено", quits == 1 && Report.build(app) != null && new String(Report.build(app), StandardCharsets.UTF_8).contains("Автовимкнення"));
        quits = 0; app.guards.idleFrom -= 61 * 60000L; app.lastHeardAt = System.currentTimeMillis() - 1000; app.guards.idleOff(); app.guards.idleOff();
        check("станції чути — не вимикає", quits == 0);
        app.set("idle_off", "0"); app.lastHeardAt = 0; app.guards.idleFrom -= 600 * 60000L; app.guards.idleOff(); app.guards.idleOff();
        check("«Ніколи» — не вимикає", quits == 0);
        app.set("idle_off", "60"); app.qso.autopilot = true; app.guards.idleOff(); app.guards.idleFrom -= 600 * 60000L; app.guards.idleOff(); app.qso.autopilot = false;
        check("автопілот увімкнено — не вимикає", quits == 0);
        System.out.println(fails == 0 ? "СТОРОЖА CAT: УСІ " + n + " ПЕРЕВІРОК ЗЕЛЕНІ" : "СТОРОЖА CAT: ПРОВАЛЕНО " + fails + " з " + n);
        System.exit(fails == 0 ? 0 : 1);
    }
}
