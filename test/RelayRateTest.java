import ua.ft8ua.relay.RateLimit;
import ua.ft8ua.relay.Registry;
import ua.ft8ua.relay.RelayServer;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;

/** S6: обмеження частоти запитів на ретрансляторі — відро з жетонами, 429 з Retry-After, окремо вхід, адреса і станція. */
public class RelayRateTest {
    static int fails = 0, n = 0;
    static void check(String w, boolean ok) { n++; if (!ok) fails++; System.out.println((ok ? "  ✓ " : "  ✗ ") + w); }
    static int code(int port, String method, String path) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL("http://127.0.0.1:" + port + path).openConnection();
        c.setInstanceFollowRedirects(false); c.setRequestMethod(method);
        if (method.equals("POST")) { c.setDoOutput(true); c.getOutputStream().write("call=UT3UTX&pin=1".getBytes(StandardCharsets.UTF_8)); }
        int r = c.getResponseCode();
        if (r == 429) check("429 з Retry-After", c.getHeaderField("Retry-After") != null);
        return r;
    }
    /** Сирий запит без тіла; відповідь (перший рядок і далі) або "" — за 5 с нічого. */
    static String raw(int port, String req) throws IOException {
        try (Socket so = new Socket("127.0.0.1", port)) {
            so.setSoTimeout(5000);
            so.getOutputStream().write(req.getBytes(StandardCharsets.ISO_8859_1));
            so.getOutputStream().flush();
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] b = new byte[4096]; int k;
            try { while ((k = so.getInputStream().read(b)) > 0) bo.write(b, 0, k); } catch (SocketTimeoutException e) { }
            return new String(bo.toByteArray(), StandardCharsets.UTF_8);
        }
    }
    /** Перший рядок відповіді на WebSocket-підключення станції /relay. */
    static String wsHead(int port, String dev, String ip) throws IOException {
        try (Socket so = new Socket("127.0.0.1", port)) {
            so.setSoTimeout(5000);
            so.getOutputStream().write(("GET /relay HTTP/1.1\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nX-FT8UA-Device: " + dev + "\r\nAuthorization: Bearer token-0123456789abcdef\r\n"
                    + "X-Real-IP: " + ip + "\r\nSec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==\r\nSec-WebSocket-Version: 13\r\n\r\n").getBytes(StandardCharsets.ISO_8859_1));
            StringBuilder b = new StringBuilder(); int c;
            while ((c = so.getInputStream().read()) > 0 && c != '\n') b.append((char) c);
            return b.toString();
        }
    }
    /** Станція під'єдналась (101) і тримає з'єднання, нічого не відповідаючи. */
    static Socket wsOpen(int port, String dev, String ip) throws IOException {
        Socket so = new Socket("127.0.0.1", port);
        so.getOutputStream().write(("GET /relay HTTP/1.1\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nX-FT8UA-Device: " + dev + "\r\nAuthorization: Bearer token-0123456789abcdef\r\n"
                + "X-Real-IP: " + ip + "\r\nSec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==\r\nSec-WebSocket-Version: 13\r\n\r\n").getBytes(StandardCharsets.ISO_8859_1));
        int c, nl = 0; while (nl < 2 && (c = so.getInputStream().read()) >= 0) { if (c == '\n') nl++; else if (c != '\r') nl = 0; }
        return so;
    }
    public static void main(String[] a) throws Exception {
        final long[] t = {1000000};
        RateLimit l = new RateLimit(2, 5);
        l.clock = new RateLimit.Clock() { public long now() { return t[0]; } };
        int ok = 0; for (int i = 0; i < 8; i++) if (l.take("ip1")) ok++;
        check("сплеск: 5 з 8 пропущено", ok == 5);
        check("інша адреса — своє відро", l.take("ip2"));
        t[0] += 1000; ok = 0; for (int i = 0; i < 5; i++) if (l.take("ip1")) ok++;
        check("за 1 с — ще 2 запити", ok == 2);
        t[0] += 120000; l.take("x");
        check("давно тихі адреси прибрано (пам'ять не росте)", l.size() <= 2);

        File dir = java.nio.file.Files.createTempDirectory("rr").toFile();
        RelayServer s = new RelayServer(0, new Registry(new File(dir, "d.txt")));
        s.perDev = new RateLimit(0.001, 4);
        s.start();
        int p = s.port();
        check("сторінка входу з тієї ж адреси працює", code(p, "GET", "/") == 200);
        int d429 = 0; for (int i = 0; i < 6; i++) if (code(p, "GET", "/d/dev1/api/state") == 429) d429++;
        check("станція: понад 4 запити — 429 (" + d429 + " з 6)", d429 == 2);
        s.perIp = new RateLimit(0.001, 2);
        int i429 = 0; for (int i = 0; i < 4; i++) if (code(p, "GET", "/") == 429) i429++;
        check("адреса: понад 2 запити — 429", i429 == 2);
        s.stop();

        System.out.println("K1: адреса клієнта, тіло до перевірки, межа одночасних");
        InetAddress lo = InetAddress.getByName("127.0.0.1"), net = InetAddress.getByName("192.0.2.7");
        check("X-Real-IP від nginx (127.0.0.1) — береться", RelayServer.clientIp(lo, "203.0.113.5").equals("203.0.113.5"));
        check("X-Real-IP не від проксі — ігнорується", RelayServer.clientIp(net, "203.0.113.5").equals("192.0.2.7"));
        check("X-Real-IP зі сміттям або задовгий — адреса з'єднання", RelayServer.clientIp(lo, "1.2.3.4, evil").equals("127.0.0.1")
                && RelayServer.clientIp(lo, new String(new char[60]).replace('\0', '1')).equals("127.0.0.1"));
        RelayServer s2 = new RelayServer(0, new Registry(new File(dir, "d2.txt")));
        s2.reports = new ua.ft8ua.relay.ReportStore(new File(dir, "rep"));
        s2.start();
        int p2 = s2.port();
        check("звіт від незареєстрованої станції з Content-Length 100 МБ — 401 одразу, тіло не читається",
                raw(p2, "POST /report HTTP/1.1\r\nX-FT8UA-Device: devdevdev1\r\nAuthorization: Bearer xxxxxxxxxxxxxxxxxxxx\r\nContent-Length: 104857600\r\n\r\n").startsWith("HTTP/1.1 401"));
        check("вхід із тілом 1 МБ — 413 без читання", raw(p2, "POST /login HTTP/1.1\r\nContent-Length: 1048576\r\n\r\n").startsWith("HTTP/1.1 413"));
        check("тунель із тілом 5 МБ — 413 без читання", raw(p2, "POST /d/dev1/api/import HTTP/1.1\r\nContent-Length: 5242880\r\n\r\n").startsWith("HTTP/1.1 413"));
        check("некоректна Content-Length — 400", raw(p2, "POST /login HTTP/1.1\r\nContent-Length: -5\r\n\r\n").startsWith("HTTP/1.1 400"));
        s2.maxHttpPerIp = 2;
        Socket[] hold = new Socket[2];
        for (int i = 0; i < 2; i++) { // два «повільні» запити з однієї адреси: заголовки є, тіла немає
            hold[i] = new Socket("127.0.0.1", p2);
            hold[i].getOutputStream().write("POST /login HTTP/1.1\r\nX-Real-IP: 198.51.100.9\r\nContent-Length: 10\r\n\r\n".getBytes(StandardCharsets.ISO_8859_1));
        }
        Thread.sleep(300);
        check("третій одночасний з тієї ж адреси — 503", raw(p2, "GET / HTTP/1.1\r\nX-Real-IP: 198.51.100.9\r\n\r\n").startsWith("HTTP/1.1 503"));
        check("інша адреса в цей час — обслуговується", raw(p2, "GET / HTTP/1.1\r\nX-Real-IP: 198.51.100.10\r\n\r\n").startsWith("HTTP/1.1 200"));
        for (Socket h : hold) h.close();
        Thread.sleep(300);
        check("після закриття — та сама адреса знову обслуговується", raw(p2, "GET / HTTP/1.1\r\nX-Real-IP: 198.51.100.9\r\n\r\n").startsWith("HTTP/1.1 200"));
        System.out.println("Аудит 20.11: ліміти на мережу /64, станція, що мовчить, окремі слоти входу");
        for (int i = 0; i < 2; i++) {
            hold[i] = new Socket("127.0.0.1", p2);
            hold[i].getOutputStream().write(("POST /login HTTP/1.1\r\nX-Real-IP: 2001:db8:1:2::" + (i + 1) + "\r\nContent-Length: 10\r\n\r\n").getBytes(StandardCharsets.ISO_8859_1));
        }
        Thread.sleep(300);
        check("IPv6: третій одночасний з ІНШОЇ адреси тієї ж /64 — 503", raw(p2, "GET / HTTP/1.1\r\nX-Real-IP: 2001:db8:1:2::77\r\n\r\n").startsWith("HTTP/1.1 503"));
        check("IPv6: інша мережа /64 — обслуговується", raw(p2, "GET / HTTP/1.1\r\nX-Real-IP: 2001:db8:1:3::1\r\n\r\n").startsWith("HTTP/1.1 200"));
        for (Socket h : hold) h.close();
        Thread.sleep(300);
        s2.maxHttpPerIp = 16; s2.maxPendingPerDev = 2; s2.timeoutMs = 4000;
        Socket silent = wsOpen(p2, "devSilent0001", "198.51.100.30"); // станція зареєструвалась і мовчить
        Socket[] pend = new Socket[2];
        for (int i = 0; i < 2; i++) {
            pend[i] = new Socket("127.0.0.1", p2);
            pend[i].getOutputStream().write(("GET /d/devSilent0001/x" + i + " HTTP/1.1\r\nX-Real-IP: 198.51.100.4" + i + "\r\n\r\n").getBytes(StandardCharsets.ISO_8859_1));
        }
        Thread.sleep(400);
        String third = raw(p2, "GET /d/devSilent0001/x9 HTTP/1.1\r\nX-Real-IP: 198.51.100.49\r\n\r\n");
        check("станція, що мовчить: третій одночасний запит до неї — одразу 503 «зайнята»", third.startsWith("HTTP/1.1 503") && third.contains("зайнята"));
        check("сторінка входу — свої слоти, працює", raw(p2, "GET / HTTP/1.1\r\nX-Real-IP: 198.51.100.50\r\n\r\n").startsWith("HTTP/1.1 200"));
        for (Socket h : pend) h.close();
        silent.close();
        s2.stop();
        File rd = new File(dir, "rep2");
        ua.ft8ua.relay.ReportStore rs = new ua.ft8ua.relay.ReportStore(rd);
        rs.maxAnonTotal = 100 * 1024;
        byte[] zip = new byte[30 * 1024]; zip[0] = 'P'; zip[1] = 'K'; zip[2] = 3; zip[3] = 4;
        int a200 = 0, a507 = 0;
        for (int i = 0; i < 5; i++) { int st = rs.save("I0123456789abcdef0123456789abcde" + i, "", zip, true).status; if (st == 200) a200++; if (st == 507) a507++; }
        check("анонімні журнали: окрема квота (" + a200 + " збережено, " + a507 + " — 507)", a200 == 3 && a507 == 2);
        check("зареєстрована станція після вичерпання анонімної квоти — зберігається", rs.save("devReg000001", "UT3UTX", zip).status == 200);
        String[] names = rd.list();
        int anonF = 0; if (names != null) for (String n : names) if (n.endsWith("-anon.zip")) anonF++;
        check("анонімні файли позначені «-anon.zip»", anonF == 3);

        System.out.println("Реєстр: ліміт нових станцій, застарілі записи, власник позивного");
        RelayServer s3 = new RelayServer(0, new Registry(new File(dir, "d3.txt")));
        s3.newDevIp = new RateLimit(0.0001, 2);
        s3.start();
        int okN = 0, refN = 0;
        for (int i = 0; i < 4; i++) { String st = wsHead(s3.port(), "devNewOne000" + i, "198.51.100.20"); if (st.contains(" 101")) okN++; if (st.contains(" 429")) refN++; }
        check("нові станції з однієї адреси: 2 пропущено, далі 429 (" + okN + "/" + refN + ")", okN == 2 && refN == 2);
        check("вже відома станція з тієї ж адреси — пропускається", wsHead(s3.port(), "devNewOne0000", "198.51.100.20").contains(" 101"));
        check("нова станція з іншої адреси — пропускається", wsHead(s3.port(), "devNewTwo0000", "198.51.100.21").contains(" 101"));
        check("IPv6: ліміт на мережу /64", RelayServer.net("2001:db8:1:2::5").equals(RelayServer.net("2001:db8:1:2:ffff::9")) && !RelayServer.net("2001:db8:1:3::5").equals(RelayServer.net("2001:db8:1:2::5")));
        s3.stop();
        final long[] now = {1000L * 86400000L};
        Registry rg = new Registry(new File(dir, "d4.txt"));
        rg.clock = new RateLimit.Clock() { public long now() { return now[0]; } };
        rg.max = 3;
        String tk = "token-0123456789abcdef";
        rg.ok("devAAAAAAAA", tk); rg.setCall("devAAAAAAAA", "UT3UTX");
        rg.ok("devBBBBBBBB", tk); rg.ok("devCCCCCCCC", tk);
        check("реєстр повний (3) — нова станція не приймається одразу", !rg.ok("devDDDDDDDD", tk));
        now[0] += 2 * 86400000L;
        check("записи без позивного старші за добу прибрано — місце є", rg.ok("devDDDDDDDD", tk) && !rg.has("devBBBBBBBB") && rg.has("devAAAAAAAA"));
        rg.setCall("devDDDDDDDD", "UT3UTX");
        check("власник позивного — хто першим заявив", "devAAAAAAAA".equals(rg.owner("UT3UTX")));
        Registry rg2 = new Registry(new File(dir, "d4.txt"));
        rg2.clock = rg.clock;
        check("власник і час зберігаються на диску", "devAAAAAAAA".equals(rg2.owner("UT3UTX")) && rg2.size() == 2);
        rg.ok("devEEEEEEEE", tk); rg.setCall("devEEEEEEEE", "UR5ZZZ");
        rg.setCall("devEEEEEEEE", "UT3UTX");
        check("давній пристрій, що згодом назвався чужим позивним, власником не стає", "devAAAAAAAA".equals(rg.owner("UT3UTX")));
        now[0] += 60 * 86400000L; rg.touch("devDDDDDDDD"); rg.touch("devEEEEEEEE");
        now[0] += 31 * 86400000L; rg.touch("devDDDDDDDD");
        check("власник мовчить понад 90 днів — запис зникає, позивний переходить до наступного", !rg.has("devAAAAAAAA") && "devDDDDDDDD".equals(rg.owner("UT3UTX")));
        rg.max = 2; now[0] += 8 * 86400000L; rg.touch("devDDDDDDDD");
        check("повний реєстр: витісняється найдовше мовчазний (понад 7 днів), живий лишається", rg.ok("devFFFFFFFF", tk) && !rg.has("devEEEEEEEE") && rg.has("devDDDDDDDD"));
        System.out.println(fails == 0 ? "ЛІМІТИ РЕТРАНСЛЯТОРА: УСІ " + n + " ПЕРЕВІРОК ЗЕЛЕНІ" : "ЛІМІТИ РЕТРАНСЛЯТОРА: ПРОВАЛЕНО " + fails);
        System.exit(fails == 0 ? 0 : 1);
    }
}
