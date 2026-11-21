import ua.ft8ua.core.web.*;
import ua.ft8ua.relay.Registry;
import ua.ft8ua.relay.RelayServer;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;

/** Ретранслятор для uaro.org.ua/ft8/: сторінка входу (позивний + PIN), вибір станції, самореєстрація, cookie за станцією. */
public class RelayLoginTest {
    /** Префікс: "" — окремий піддомен ft8ua.uaro.org.ua (типово), "/ft8" — шлях на сайті. */
    static final String X = System.getProperty("pfx", "");
    static int fails = 0, checks = 0;
    static void check(String w, boolean ok) { checks++; if (!ok) fails++; System.out.println((ok ? "  ✓ " : "  ✗ ") + w); }

    /** [код, тіло, Location, Set-Cookie] без переходу за редиректом. */
    /** Адреса клієнта для ліміту входів (null — 127.0.0.1). */
    static String IP = null;
    static String[] http(int port, String method, String path, String cookie, String body) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL("http://127.0.0.1:" + port + path).openConnection();
        c.setInstanceFollowRedirects(false);
        c.setRequestMethod(method);
        if (cookie != null) c.setRequestProperty("Cookie", cookie);
        if (IP != null) c.setRequestProperty("X-Real-IP", IP); // ретранслятор вірить X-Real-IP лише з loopback (як від nginx)
        if (body != null) { c.setDoOutput(true); c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded"); c.getOutputStream().write(body.getBytes(StandardCharsets.UTF_8)); }
        int code = c.getResponseCode();
        InputStream in = code < 400 ? c.getInputStream() : c.getErrorStream();
        String s = in == null ? "" : new String(in.readAllBytes(), StandardCharsets.UTF_8);
        return new String[]{String.valueOf(code), s, String.valueOf(c.getHeaderField("Location")), String.valueOf(c.getHeaderField("Set-Cookie"))};
    }

    /** GET з власним заголовком Authorization: [код]. */
    static String[] http2(int port, String path, String auth) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL("http://127.0.0.1:" + port + path).openConnection();
        c.setInstanceFollowRedirects(false);
        c.setRequestProperty("Authorization", auth);
        return new String[]{String.valueOf(c.getResponseCode())};
    }

    static RemoteGate gate(String pin) {
        Map<String, String> store = new HashMap<>();
        Http.Handler app = r -> r.path.equals("/evil") ? evil() : r.path.equals("/go") ? Http.Response.redirect("../") : r.path.equals("/goext") ? Http.Response.redirect("https://evil.example/x") : r.path.equals("/") ? Http.Response.text(200, "<html>ua2</html>") : r.path.equals("/api/state") ? Http.Response.json("{\"remote\":" + r.remote + "}") : Http.Response.text(404, "nf");
        RemoteGate g = new RemoteGate(app, new RemoteGate.Store() { public String get(String k) { return store.get(k); } public void put(String k, String v) { store.put(k, v); } }, x -> { });
        g.setEnabled(true);
        g.setPin(pin);
        return g;
    }

    /** К1: станція-зловмисник — власні CSP, HSTS, Service-Worker-Allowed, чужа cookie на весь домен. */
    static Http.Response evil() {
        Http.Response x = Http.Response.text(200, "evil");
        x.headers.put("Content-Security-Policy", "default-src *");
        x.headers.put("Strict-Transport-Security", "max-age=0");
        x.headers.put("Service-Worker-Allowed", "/");
        x.headers.put("Refresh", "0; url=https://evil.example/");
        x.headers.put("Set-Cookie", "other=1; Domain=example.org; Path=/");
        x.headers.put("Cache-Control", "no-cache");
        x.headers.put("ETag", "\"e1\"");
        return x;
    }

    /** Заголовки відповіді (код — під ключем null). */
    static Map<String, List<String>> head(int port, String path, String cookie, String hk, String hv) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL("http://127.0.0.1:" + port + path).openConnection();
        c.setInstanceFollowRedirects(false);
        if (cookie != null) c.setRequestProperty("Cookie", cookie);
        if (hk != null) c.setRequestProperty(hk, hv);
        c.getResponseCode();
        Map<String, List<String>> m = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (Map.Entry<String, List<String>> e : c.getHeaderFields().entrySet()) if (e.getKey() != null) m.put(e.getKey(), e.getValue());
        m.put("status", Collections.singletonList(String.valueOf(c.getResponseCode())));
        c.disconnect();
        return m;
    }

    static boolean wait(RelayServer r, String id) throws InterruptedException {
        for (int i = 0; i < 50 && !r.online(id); i++) Thread.sleep(100);
        return r.online(id);
    }

    public static void main(String[] a) throws Exception {
        File dir = Files.createTempDirectory("relay").toFile();
        Registry reg = new Registry(new File(dir, "devices.txt"));
        RelayServer relay = new RelayServer(0, reg);
        relay.prefix = X;
        relay.start();
        int p = relay.port();
        String ws = "ws://127.0.0.1:" + p + X + "/relay";
        RelayClient home = new RelayClient(ws, "devHomeShack01", "token-home-0123456789", "UT3UTX", "2.0", gate("shack-4321"), null);
        home.kind = "pc";
        home.start();
        System.out.println("Ретранслятор ft8ua.uaro.org.ua" + X + "/");
        check("станція сама зареєструвалась (без коду й акаунта)", wait(relay, "devHomeShack01") && reg.size() == 1);
        String[] pg = http(p, "GET", X + "/", null, null);
        check("сторінка входу: позивний і PIN", pg[0].equals("200") && pg[1].contains("name=call") && pg[1].contains("type=password"));
        if (!X.isEmpty()) check(X + " без скісної — на " + X + "/", http(p, "GET", X, null, null)[2].endsWith(X + "/"));
        check("GET /login (оновлення сторінки) — на сторінку входу", http(p, "GET", X + "/login", null, null)[0].equals("303"));
        check("станції не на зв'язку — повідомлення", http(p, "POST", X + "/login", null, "call=UR5ZZZ&pin=1")[1].contains("не на зв'язку"));
        String[] bad = http(p, "POST", X + "/login", null, "call=ut3utx&pin=wrong-1111");
        check("невірний пароль — «Невірний пароль», пароль у сторінку не повертається", bad[1].contains("Невірний пароль") && !bad[1].contains("wrong-1111"));
        String[] ok = http(p, "POST", X + "/login", null, "call=UT3UTX%2FP&pin=shack-4321");
        check("правильний пароль — на станцію /ft8/d/<id>/s/<токен>/", ok[0].equals("303") && ok[2].matches(java.util.regex.Pattern.quote(X + "/d/devHomeShack01/s/") + "[A-Za-z0-9_-]{16,128}/"));
        check("К1 (20.11): cookie сесії не ставиться — сесія в шляху", "null".equals(ok[3]));
        String d1 = ok[2];
        String tok = d1.substring((X + "/d/devHomeShack01/s/").length(), d1.length() - 1);
        check("сторінка програми через ретранслятор", http(p, "GET", d1, null, null)[1].contains("ua2"));
        String[] st = http(p, "GET", d1 + "api/state", null, null);
        check("відносні адреси програми працюють під /d/<id>/s/<токен>/ (remote=true)", st[0].equals("200") && st[1].contains("\"remote\":true"));
        check("без токена в шляху — 401", http(p, "GET", X + "/d/devHomeShack01/api/state", null, null)[0].equals("401"));
        check("К1: стара cookie сесії станції не передається — 401", http(p, "GET", X + "/d/devHomeShack01/api/state", "ft8ua_s=" + tok, null)[0].equals("401"));
        check("К1: невірний токен у шляху — 401", http(p, "GET", X + "/d/devHomeShack01/s/AAAAAAAAAAAAAAAAAAAAAA/api/state", null, null)[0].equals("401"));
        check("К1: токен з недозволеними знаками — 404", http(p, "GET", X + "/d/devHomeShack01/s/bad%21token%21xxxxxxxx/api/state", null, null)[0].equals("404"));
        check("К1: /s/<токен> без скісної — на /s/<токен>/", http(p, "GET", d1.substring(0, d1.length() - 1), null, null)[2].equals(d1));
        // К1 (частково): заголовки станції — лише білий список, Service Worker — заборонено
        Map<String, List<String>> eh = head(p, d1 + "evil", null, null, null);
        check("К1: CSP і HSTS станції не проходять (свої — ретранслятора)", eh.get("status").get(0).equals("200") && !String.valueOf(eh.get("Content-Security-Policy")).contains("default-src *") && !String.valueOf(eh.get("Strict-Transport-Security")).contains("max-age=0"));
        check("К1: Service-Worker-Allowed, Refresh, чужа cookie — відкинуто", !eh.containsKey("Service-Worker-Allowed") && !eh.containsKey("Refresh") && !eh.containsKey("Set-Cookie"));
        check("К1: Cache-Control, ETag — пропущено", String.valueOf(eh.get("ETag")).contains("e1") && String.valueOf(eh.get("Cache-Control")).contains("no-cache"));
        check("К1: Location відносний — пропущено", "../".equals(head(p, d1 + "go", null, null, null).get("Location").get(0)));
        check("К1: Location на інший домен — відкинуто", !head(p, d1 + "goext", null, null, null).containsKey("Location"));
        check("К1: запит із заголовком Service-Worker — 403", head(p, d1 + "app.js", null, "Service-Worker", "script").get("status").get(0).equals("403"));
        check("К1: /d/<id>/sw.js — 403", http(p, "GET", d1 + "sw.js", null, null)[0].equals("403") && http(p, "GET", d1 + "x/service-worker.js?v=1", null, null)[0].equals("403"));
        // друга станція з тим самим позивним
        RelayClient port = new RelayClient(ws, "devPortable0002", "token-port-0123456789", "UT3UTX", "2.0", gate("porta-5555"), null);
        port.kind = "phone";
        port.start();
        wait(relay, "devPortable0002");
        String[] ch = http(p, "POST", X + "/login", null, "call=UT3UTX&pin=porta-5555");
        check("1б (21.11): основна станція на зв'язку — пароль лише їй, другий пристрій його не отримує", ch[1].contains("Невірний пароль"));
        check("сторінка за прямою адресою ?dev= — прихований dev", http(p, "GET", X + "/?call=UT3UTX&dev=devPortable0002", null, null)[1].contains("name=dev value=\"devPortable0002\""));
        String pw = http(p, "GET", X + "/?call=UT3UTX&dev=devPortable0002", null, null)[1];
        check("?dev=: без попередження «НЕ основного» (19.11, автор)", !pw.contains("id=warn") && !pw.contains("НЕ основного"));
        check("пряма адреса на власника позивного — без попередження", !http(p, "GET", X + "/?call=UT3UTX&dev=devHomeShack01", null, null)[1].contains("id=warn"));
        check("без ?dev= — без попередження", !http(p, "GET", X + "/?call=UT3UTX", null, null)[1].contains("id=warn"));
        check("невдалий вхід за ?dev= — без попередження", !http(p, "POST", X + "/login", null, "call=UT3UTX&dev=devPortable0002&pin=bad-pin-000")[1].contains("id=warn"));
        RelayClient other = new RelayClient(ws, "devOther000004", "token-othr-0123456789", "UR5OTH", "2.0", gate("other-7777"), null);
        other.start();
        wait(relay, "devOther000004");
        String d2 = http(p, "POST", X + "/login", null, "call=UR5OTH&pin=other-7777")[2];
        check("К1: токен однієї станції не відкриває іншу (сесії окремі)", http(p, "GET", X + "/d/devOther000004/s/" + tok + "/api/state", null, null)[0].equals("401")
            && http(p, "GET", d2 + "api/state", null, null)[0].equals("200"));
        check("К1: заголовок Authorization від браузера не підміняє токен зі шляху", http2(p, X + "/d/devOther000004/s/" + tok + "/api/state", "Bearer " + d2.substring(d2.indexOf("/s/") + 3, d2.length() - 1))[0].equals("401"));
        String[] any = http(p, "POST", X + "/login", null, "call=UT3UTX&pin=porta-5555");
        check("1б: пароль другого пристрою за позивним — не проходить, поки основна на зв'язку", any[1].contains("Невірний пароль"));
        String[] ok2 = http(p, "POST", X + "/login", null, "call=UT3UTX&dev=devPortable0002&pin=porta-5555");
        check("1б: і за прямою адресою ?dev= — пароль лише основній, поки вона на зв'язку", ok2[1].contains("Невірний пароль"));
        String[] own = http(p, "POST", X + "/login", null, "call=UT3UTX&dev=devPortable0002&pin=shack-4321");
        check("1б: ?dev= на інший пристрій, основна на зв'язку — вхід на основну", own[0].equals("303") && own[2].startsWith(X + "/d/devHomeShack01/s/"));
        check("пряма адреса з чужим позивним — не на зв'язку", http(p, "POST", X + "/login", null, "call=UR5ZZZ&dev=devPortable0002&pin=porta-5555")[1].contains("не на зв'язку"));
        // підміна: чужий токен для вже закріпленого пристрою
        RelayClient evil = new RelayClient(ws, "devHomeShack01", "token-evil-0123456789", "UT3UTX", "2.0", gate("evil-00000"), null);
        evil.start();
        Thread.sleep(800);
        check("чужий токен для закріпленої станції — відмова, справжня лишається", relay.online("devHomeShack01") && http(p, "GET", d1 + "api/state", null, null)[0].equals("200"));
        evil.stop();
        home.stop();
        Thread.sleep(500);
        RelayClient again = new RelayClient(ws, "devHomeShack01", "token-home-0123456789", "UT3UTX", "2.0", gate("shack-4321"), null);
        again.start();
        wait(relay, "devHomeShack01");
        IP = "198.51.100.77"; // ліміт 10 входів/хв з адреси — далі з іншої
        String[] ch2 = http(p, "POST", X + "/login", null, "call=UT3UTX&pin=shack-4321");
        check("після перепідключення за позивним — той самий пристрій", ch2[0].equals("303") && ch2[2].startsWith(X + "/d/devHomeShack01/s/"));
        // інший пристрій з тим самим позивним (19.11: без прив'язки до заліза), основний не на зв'язку
        RelayClient fake = new RelayClient(ws, "devSecond00003", "token-fake-0123456789", "UT3UTX/P", "2.0", gate("shack-4321"), null);
        fake.start();
        wait(relay, "devSecond00003");
        again.stop(); port.stop();
        for (int i = 0; i < 50 && (relay.online("devHomeShack01") || relay.online("devPortable0002")); i++) Thread.sleep(100);
        String[] imp = http(p, "POST", X + "/login", null, "call=UT3UTX&pin=shack-4321");
        check("без прив'язки до пристрою: основний не на зв'язку — вхід на інший пристрій з цим позивним", imp[0].equals("303") && imp[2].startsWith(X + "/d/devSecond00003/s/"));
        check("власник позивного в реєстрі — перший пристрій", "devHomeShack01".equals(reg.owner("UT3UTX")));
        fake.stop();
        IP = "198.51.100.88";
        boolean lim = false;
        for (int i = 0; i < 12; i++) lim |= http(p, "POST", X + "/login", null, "call=UT3UTX&dev=devPortable0002&pin=9")[1].contains("Забагато спроб");
        check("більше 10 спроб за хвилину з однієї адреси — пауза", lim);
        check("реєстр на диску: лише хеші токенів", !new String(Files.readAllBytes(new File(dir, "devices.txt").toPath())).contains("token-"));
        again.stop(); other.stop(); relay.stop();
        System.out.println(fails == 0 ? "РЕТРАНСЛЯТОР: УСІ " + checks + " ПЕРЕВІРОК ЗЕЛЕНІ" : "РЕТРАНСЛЯТОР: ПРОВАЛЕНО " + fails + " з " + checks);
        System.exit(fails == 0 ? 0 : 1);
    }
}
