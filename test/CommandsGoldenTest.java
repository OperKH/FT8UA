package ua.ft8ua.core;

import ua.ft8ua.core.web.Http;
import ua.ft8ua.desk.JdbcDb;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;

/**
 * K6: відповіді всіх команд /api/cmd до й після переробки Commands однакові (еталон test/cmd/commands_golden.txt).
 * Без «report» (надсилає на сервер — свій тест ReportTest). Кожна команда — з екрана (127.0.0.1, Mozilla), частина — ще й з мережі та через сайт; стан програми між командами — як у живій.
 *   CommandsGoldenTest <еталон> [--write]   (--write — записати еталон з поточного коду)
 */
public class CommandsGoldenTest {
    static final class Plat implements App.Platform {
        public Station.AudioOut audioOut() { return new Station.AudioOut() { public int rate() { return 48000; } public void play(float[] w) { } public void stop() { } }; }
        public Station.Ptt ptt() { return new Station.Ptt() { public void ptt(boolean on) { } }; }
        public boolean setDial(long hz) { return true; }
        public byte[] asset(String nm) { return null; }
    }

    static App app;

    /** from: s — екран, n — мережа (192.168.1.5), r — сайт (remote). */
    static String run(String from, String q) {
        Http.Request r = new Http.Request("GET", "/api/cmd?" + q);
        r.headers.put("User-Agent", "Mozilla/5.0 (Linux; Android 15) WebView");
        r.headers.put("Sec-Fetch-Site", "same-origin");
        if (from.equals("n")) r.client = "192.168.1.5"; else r.client = "127.0.0.1";
        if (from.equals("r")) r.remote = true;
        String s = Commands.cmd(app, r);
        return s.replaceAll("\\d{2}\\.\\d{2}\\.\\d{4} \\d{2}:\\d{2}", "DD.MM.YYYY HH:MM").replaceAll("\\d{8}_\\d{4}", "YYYYMMDD_HHMM");
    }

    static final String[] CMDS = {
            // спершу без позивного: передача заблокована
            "s tx", "s cq", "s tune", "s call&k=x",
            "s set&k=callsign&v=UT3UTX", "s set&k=grid&v=KO50", "s set&k=nosuch&v=1",
            // VOX ще не підтверджено → передача просить підтвердження
            "s tx&v=1", "s call&k=x", "s tune&v=1", "s tune&v=0", "s tx&v=0",
            "s vox&b=7074000", "n vox&b=14074000", "r vox&b=7074000",
            "s tx", "s tx", "s tx&v=1", "s tx&v=0", "s cq", "s cq", "s stop", "s rx", "s rx",
            "s call&k=nosuch", "s auto", "s auto", "s auto&v=1", "s auto&v=0", "s fn&o=3", "s fn",
            "s slot", "s slot", "s txhz&hz=50", "s txhz&hz=1234", "s txhz&hz=3001", "s txhz",
            "s band&i=-1", "s band&i=0", "s band&i=3", "s band&i=9999", "s clear", "s clearmine",
            "s vol&v=50", "s vol&v=200", "s vol&v=-3", "s vol",
            "s logrestore", "s lgdismiss", "s impundo", "s impundo&go=1", "s impundo&ok=1",
            "s logclear", "s logclear&go=1", "s logedit&id=0&call=X", "s logedit&id=5&call=ab", "s logedit&id=1&call=dl1abc&sent=-10&rcvd=-12&cm=x", "s logdel&id=1", "s logdel",
            "s remotelogout", "s remotelogout&go=1",
            "s upddl", "n upddl", "r upddl", "s updinstall", "n updinstall&go=1", "r updinstall",
            "s sessno", "s sessadopt", "s sessadopt&go=1",
            "s vertap", "s vertap", "s vertap", "s vertap", "s vertap", "s vertap", "s vertap", "s vertap",
            "s wavclear", "s devhide", "s gpsgrid", "s contestnew", "s contest&v=on", "s contest&v=start", "s contest&v=off", "s contest",
            "s cabrillo", "s cattest", "s ptttest", "s set&k=desk.ptt&v=CAT",
            "s qrzkey", "s qrzdl", "s qrzsync", "s qrzsync&go=1", "s updcheck", "s synctime",
            "s quit", "s nosuch", "s", "r tx", "n cq", "r stop",
    };

    public static void main(String[] a) throws Exception {
        File golden = new File(a[0]);
        boolean write = a.length > 1 && a[1].equals("--write");
        File db = File.createTempFile("cmdgolden", ".db"); db.delete();
        app = new App(new JdbcDb(db.getPath()), new Plat(), new Cycle.Clock() { public long wallMs() { return System.currentTimeMillis(); } });
        StringBuilder out = new StringBuilder();
        for (String line : CMDS) {
            int sp = line.indexOf(' ');
            String from = sp < 0 ? line : line.substring(0, sp), q = sp < 0 ? "" : "c=" + line.substring(sp + 1);
            out.append(line).append(" → ").append(run(from, q)).append('\n');
        }
        db.delete();
        // права: таблиця Commands і типові списки сайту (RemoteGate) збігаються; сайт бере їх з таблиці
        ua.ft8ua.core.web.RemoteGate gt = app.remote.gate, plain = new ua.ft8ua.core.web.RemoteGate(null, null, null);
        boolean rights = Commands.TABLE.keySet().containsAll(Commands.with(Commands.TX)) && gt.txCmds.containsAll(Commands.with(Commands.TX))
                && gt.neverCmds.containsAll(Commands.with(Commands.NEVER | Commands.HERE)) && gt.txCmds.equals(plain.txCmds) && gt.neverCmds.equals(plain.neverCmds);
        out.append("права: передача через сайт ").append(Commands.with(Commands.TX)).append("; ніколи через сайт ").append(Commands.with(Commands.NEVER | Commands.HERE))
                .append("; лише на пристрої ").append(Commands.with(Commands.HERE)).append("; журнал причин ").append(Commands.with(Commands.LOG)).append("; узгоджено з сайтом: ").append(rights).append('\n');
        if (write) { Files.write(golden.toPath(), out.toString().getBytes(StandardCharsets.UTF_8)); System.out.println("КОМАНДИ: еталон записано (" + CMDS.length + ")"); System.exit(0); }
        List<String> want = Arrays.asList(new String(Files.readAllBytes(golden.toPath()), StandardCharsets.UTF_8).split("\n"));
        List<String> got = Arrays.asList(out.toString().split("\n"));
        int bad = 0;
        for (int i = 0; i < Math.max(want.size(), got.size()); i++) {
            String w = i < want.size() ? want.get(i) : "(немає)", g = i < got.size() ? got.get(i) : "(немає)";
            if (!w.equals(g)) { bad++; if (bad <= 10) System.out.println("  ✗ очікувалось: " + w + "\n           стало: " + g); }
        }
        System.out.println(bad == 0 ? "КОМАНДИ: УСІ " + got.size() + " ВІДПОВІДЕЙ ЯК В ЕТАЛОНІ" : "КОМАНДИ: ✗ " + bad + " відповідей інші, ніж в еталоні");
        System.exit(bad == 0 ? 0 : 1);
    }
}
