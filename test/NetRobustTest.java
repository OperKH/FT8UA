package ua.ft8ua.core;

import ua.ft8ua.core.web.Http;
import ua.ft8ua.core.web.Multipart;
import ua.ft8ua.core.web.Tunnel;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.Random;

/**
 * Черга 22 (перевірка коду): пошкоджені дані з мережі не валять потоки — кадри тунелю, multipart, обірвані заголовки HTTP,
 * розщеплення заголовків відповіді, «/» як позивний з ADIF.
 */
public class NetRobustTest {
    static int fails = 0, n = 0;
    static void check(String w, boolean ok) { n++; if (!ok) fails++; System.out.println((ok ? "  ✓ " : "  ✗ ") + w); }
    static byte[] b(String s) { return s.getBytes(StandardCharsets.UTF_8); }

    static boolean onlyIo(byte[] f) {
        try { Tunnel.parse(f); return true; } catch (IOException e) { return true; } catch (Throwable e) { System.out.println("    " + e); return false; }
    }

    static final class P implements App.Platform {
        public Station.AudioOut audioOut() { return new Station.AudioOut() { public int rate() { return 48000; } public void play(float[] w) { } public void stop() { } }; }
        public Station.Ptt ptt() { return new Station.Ptt() { public void ptt(boolean on) { } }; }
        public boolean setDial(long hz) { return true; }
        public byte[] asset(String nm) { return null; }
    }
    static String cmd(App app, String q, String client) {
        Http.Request r = new Http.Request("POST", "/api/cmd?c=" + q); r.client = client;
        return new String(app.handle(r).body, StandardCharsets.UTF_8);
    }

    /** К2, Д4: що можна змінити з локальної мережі (без пароля) і з сайту. */
    static void access() throws Exception {
        System.out.println("Налаштування з мережі (К2) і журнал (Д4)");
        File f = File.createTempFile("netrobust", ".db"); f.delete();
        App app = new App(new ua.ft8ua.desk.JdbcDb(f.getPath()), new P(), Cycle.SYSTEM);
        String lan = "192.168.1.20";
        boolean deny = true;
        for (String k : new String[]{"p.remote_pin", "p.remote_salt", "p.remote_url", "p.remote_on", "p.owner_call", "p.inst_id", "p.txdelay", "p.pttdelay", "p.qrz_key"}) {
            String r = cmd(app, "set&k=" + k + "&v=1", lan);
            if (!r.contains("\"ok\":false")) { deny = false; System.out.println("    пропущено: " + k + " → " + r); }
        }
        check("заборонені p.* з мережі відхилено (remote*, owner_call, inst_id, txdelay, pttdelay, qrz*)", deny && app.setting("remote_url", "").isEmpty() && app.setting("txdelay", "").isEmpty());
        check("дозволене p.lang з мережі — так", cmd(app, "set&k=p.lang&v=0", lan).contains("\"ok\":true"));
        check("x.remoteon / x.remotetx з мережі — відмова", cmd(app, "set&k=x.remoteon&v=1", lan).contains("\"ok\":false") && cmd(app, "set&k=x.remotetx&v=1", lan).contains("\"ok\":false") && !app.remote.gate.txAllowed());
        check("x.remotetx на самому пристрої — так", cmd(app, "set&k=x.remotetx&v=1", "127.0.0.1").contains("\"ok\":true") && app.remote.gate.txAllowed());
        app.set("txdelay", "99999"); app.set("pttdelay", "-5");
        app.loadSettings();
        check("затримки з бази — у межах (TX ≤ 2500, PTT ≥ 0)", app.station.txDelayMs == 2500 && app.station.pttDelayMs == 0);
        app.db.exec("INSERT INTO qso (uuid, call, band, mode, updated_at) VALUES ('netrobust-1', 'K1ABC', '20m', 'FT8', 1)");
        long id = ((Number) app.db.query("SELECT MAX(id) FROM qso").get(0)[0]).longValue();
        check("logedit: позивний з ' і < — відмова", cmd(app, "logedit&id=" + id + "&call=" + java.net.URLEncoder.encode("K1');alert(1)//", "UTF-8"), lan).contains("\"ok\":false"));
        check("logedit: UT3UTX/P — так", cmd(app, "logedit&id=" + id + "&call=UT3UTX/P", lan).contains("\"ok\":true"));
        app.close();
    }

    public static void main(String[] a) throws Exception {
        System.out.println("Тунель");
        boolean ok = true;
        for (String s : new String[]{"\n\nxx", "Q1\n\n", "A1\n\n", "A1\nabc\ntext\n\n", "A1\n200\n\n", "Z\n\n", "", "\n"}) ok &= onlyIo(b(s));
        Random r = new Random(5);
        for (int i = 0; i < 3000; i++) { byte[] f = new byte[r.nextInt(40)]; r.nextBytes(f); if (r.nextBoolean() && f.length > 3) { f[1] = '\n'; f[2] = '\n'; } ok &= onlyIo(f); }
        check("пошкоджені кадри — лише IOException (3000 випадкових + граничні)", ok);
        Http.Response x = Http.Response.text(200, "тіло");
        x.type = null;
        Tunnel.Parsed p = Tunnel.parse(Tunnel.response("7", x));
        check("відповідь без типу: статус і тіло цілі", p.resp.status == 200 && new String(p.resp.body, StandardCharsets.UTF_8).equals("тіло"));
        Http.Request q = new Http.Request("GET", "/api/x\nAuthorization: Bearer evil");
        Tunnel.Parsed pq = Tunnel.parse(Tunnel.request("1\nX: y", q));
        check("\\n у шляху/id не підробляє заголовки тунелю", pq.req.header("Authorization") == null && pq.req.header("X") == null);

        System.out.println("HTTP і multipart");
        try { Http.read(new ByteArrayInputStream(b("POST /a HTTP/1.1\r\nHost: x\r\nContent-Le")), 1000); check("обірвані заголовки — помилка", false); }
        catch (IOException e) { check("обірвані заголовки — помилка, не неповний запит", true); }
        Http.Request ok2 = Http.read(new ByteArrayInputStream(b("GET /a HTTP/1.1\r\nHost: x\r\n\r\n")), 1000);
        check("звичайний запит читається", ok2 != null && ok2.path.equals("/a"));
        Http.Response h = Http.Response.text(200, "x");
        h.headers.put("Content-Disposition", "attachment; filename=\"a\r\nSet-Cookie: s=1\"");
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        Http.write(bo, h);
        String raw = new String(bo.toByteArray(), StandardCharsets.UTF_8);
        check("\\r\\n у заголовку відповіді не розщеплює її", !raw.contains("\r\nSet-Cookie"));
        check("boundary з незакритою лапкою — null, не падіння", Multipart.boundary("multipart/form-data; boundary=\"abc") == null);
        check("boundary у лапках", "abc".equals(Multipart.boundary("multipart/form-data; boundary=\"abc\"")));
        String body = "--B\r\nContent-Disposition: form-data; name=\"file1\"; filename=\"a.adi\"\r\n\r\nHELLO<eor>\r\n--B--\r\n";
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        long k = Multipart.firstFile(new ByteArrayInputStream(b(body)), "B", o);
        check("multipart: файл цілий", k == 10 && o.toString("UTF-8").equals("HELLO<eor>"));
        o.reset();
        check("multipart обірваний до межі — −1 (не імпортувати обрізаний)", Multipart.firstFile(new ByteArrayInputStream(b(body.substring(0, 80))), "B", o) == -1);
        o.reset();
        check("multipart лише з кінцевою межею — −1", Multipart.firstFile(new ByteArrayInputStream(b("--B--\r\n\r\nxx")), "B", o) == -1);

        System.out.println("«Лише на пристрої» — одна перевірка (Http.Request.isLocal)");
        String[][] cases = {{"", "1"}, {"127.0.0.1", "1"}, {"127.5.6.7", "1"}, {"::1", "1"}, {"0:0:0:0:0:0:0:1", "1"}, {"::ffff:127.0.0.1", "1"},
                {"192.168.1.20", "0"}, {"10.0.0.2", "0"}, {"::ffff:192.168.1.2", "0"}, {"1270.0.0.1", "0"}, {"fe80::1", "0"}};
        boolean allOk = true;
        for (String[] c : cases) { Http.Request rq = new Http.Request("GET", "/"); rq.client = c[0]; if (rq.isLocal() != c[1].equals("1")) { allOk = false; System.out.println("    не так: " + c[0]); } }
        check("127.x, ::1, порожній — пристрій; мережа й «1270.…» — ні", allOk);
        Http.Request viaSite = new Http.Request("GET", "/"); viaSite.remote = true; viaSite.client = "127.0.0.1";
        check("через сайт (remote) — ніколи не «пристрій», навіть з адресою 127.0.0.1", !viaSite.isLocal());
        Http.Request hd = Http.readHead(new ByteArrayInputStream(b("POST /report HTTP/1.1\r\nContent-Length: 5\r\n\r\nHELLO")));
        check("readHead: заголовки без тіла, довжина " + Http.contentLength(hd), hd != null && hd.body.length == 0 && Http.contentLength(hd) == 5);
        Http.Request bad = new Http.Request("POST", "/"); bad.headers.put("Content-Length", "x1");
        check("некоректна Content-Length — −1", Http.contentLength(bad) == -1);

        System.out.println("Позивні");
        check("Qrz.base(\"/\") і \"//\" — без падіння", Qrz.base("/").isEmpty() && Qrz.base("//").isEmpty() && Qrz.base("UT3UTX/P").equals("UT3UTX"));

        access();

        System.out.println(fails == 0 ? "МЕРЕЖА І ВХОДИ: УСІ " + n + " ПЕРЕВІРОК ЗЕЛЕНІ" : "МЕРЕЖА І ВХОДИ: ПРОВАЛЕНО " + fails + " з " + n);
        System.exit(fails == 0 ? 0 : 1);
    }
}
