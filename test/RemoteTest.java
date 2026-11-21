import ua.ft8ua.core.web.*;
import ua.ft8ua.relay.RelayServer;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

/** Наскрізний тест віддаленого доступу: браузер → ретранслятор → тунель WebSocket → RemoteGate → обробник програми. */
public class RemoteTest {
    static int fails = 0, checks = 0;
    static void check(String w, boolean ok) { checks++; if (!ok) fails++; System.out.println((ok ? "  ✓ " : "  ✗ ") + w); }

    static String[] http(int port, String method, String path, String token, String body) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL("http://127.0.0.1:" + port + path).openConnection();
        c.setRequestMethod(method);
        if (token != null) c.setRequestProperty("Authorization", "Bearer " + token);
        if (body != null) { c.setDoOutput(true); c.getOutputStream().write(body.getBytes(StandardCharsets.UTF_8)); }
        int code = c.getResponseCode();
        InputStream in = code < 400 ? c.getInputStream() : c.getErrorStream();
        String s = in == null ? "" : new String(in.readAllBytes(), StandardCharsets.UTF_8);
        return new String[]{String.valueOf(code), s};
    }

    public static void main(String[] a) throws Exception {
        final List<String> audit = Collections.synchronizedList(new ArrayList<>());
        final Map<String, String> store = new HashMap<>();
        final AtomicInteger txCalls = new AtomicInteger(), lost = new AtomicInteger();
        Http.Handler app = r -> {
            if (r.path.equals("/api/state")) return Http.Response.json("{\"call\":\"UT3UTX\",\"remote\":" + r.remote + "}");
            if (r.path.equals("/api/tx")) { txCalls.incrementAndGet(); return Http.Response.text(200, "tx ok"); }
            if (r.path.equals("/api/qrz/key")) return Http.Response.text(200, "SECRET");
            if (r.path.equals("/big")) { byte[] b = new byte[300000]; Arrays.fill(b, (byte) 'x'); return Http.Response.bytes("text/plain", b); }
            return Http.Response.text(404, "nf");
        };
        RemoteGate gate = new RemoteGate(app, new RemoteGate.Store() {
            public String get(String k) { return store.get(k); }
            public void put(String k, String v) { store.put(k, v); }
        }, audit::add);
        final long[] off = {0};
        gate.clock = () -> System.currentTimeMillis() + off[0];
        RelayServer relay = new RelayServer(0, (id, t) -> "dev1".equals(id) && "tok-dev1".equals(t));
        relay.start();
        int rp = relay.port();
        RelayClient dev = new RelayClient("ws://127.0.0.1:" + rp + "/relay", "dev1", "tok-dev1", "UT3UTX", "2.0-test", gate, new RelayClient.Listener() {
            public void onState(boolean c, String i) { }
            public void onRemoteLost() { lost.incrementAndGet(); }
        });
        dev.start();
        for (int i = 0; i < 50 && !relay.online("dev1"); i++) Thread.sleep(100);
        System.out.println("Віддалений доступ");
        check("програма вдома підключилась до ретранслятора", relay.online("dev1"));
        check("чужий пристрій без прив'язки — відмова", "401".equals(rawDevice(rp)));
        check("доступ вимкнено — сайт отримує 503", http(rp, "GET", "/d/dev1/api/state", null, null)[0].equals("503"));
        gate.setEnabled(true);
        gate.setPin("Pass&w%rd 4321");
        check("без входу — 401", http(rp, "GET", "/d/dev1/api/state", null, null)[0].equals("401"));
        check("невірний пароль — 401", http(rp, "POST", "/d/dev1/api/remote/login", null, "pin=wrong1111")[0].equals("401"));
        for (int i = 0; i < 4; i++) http(rp, "POST", "/d/dev1/api/remote/login", null, "pin=wrong000" + i);
        check("після 5 невдалих спроб — блокування 429 на 15 хв (навіть із правильним паролем)", http(rp, "POST", "/d/dev1/api/remote/login", null, "pin=" + java.net.URLEncoder.encode("Pass&w%rd 4321", "UTF-8"))[0].equals("429"));
        off[0] += 16 * 60 * 1000L; // минуло 16 хв — блокування (15 хв) знято
        String[] lg = http(rp, "POST", "/d/dev1/api/remote/login", null, "pin=" + java.net.URLEncoder.encode("Pass&w%rd 4321", "UTF-8"));
        String tok = lg[1].replaceAll(".*\"token\":\"([^\"]+)\".*", "$1");
        check("правильний пароль (з &, %, пробілом) — токен сесії", lg[0].equals("200") && tok.length() > 20);
        String[] st = http(rp, "GET", "/d/dev1/api/state", tok, null);
        check("стан станції через тунель, позначено remote=true", st[0].equals("200") && st[1].contains("\"remote\":true"));
        check("передача без дозволу «з мережі» — 403", http(rp, "POST", "/d/dev1/api/tx", tok, "")[0].equals("403") && txCalls.get() == 0);
        check("Д2: set автопілота / частоти TX / слоту без дозволу передачі — 403", http(rp, "GET", "/d/dev1/api/cmd?c=set&k=x.autopilot&v=1", tok, null)[0].equals("403")
                && http(rp, "GET", "/d/dev1/api/cmd?c=set&k=x.txhz&v=900", tok, null)[0].equals("403") && http(rp, "GET", "/d/dev1/api/cmd?c=set&k=x.slot&v=1", tok, null)[0].equals("403"));
        check("Д2: звичайне налаштування без дозволу передачі — проходить", http(rp, "GET", "/d/dev1/api/cmd?c=set&k=p.lang&v=0", tok, null)[0].equals("404"));
        check("Д3: імпорт журналу за будь-яким шляхом з importLogData — 403", http(rp, "POST", "/d/dev1/d/x/importLogData/", tok, "x")[0].equals("403") && http(rp, "POST", "/d/dev1/importLogData", tok, "x")[0].equals("403"));
        gate.setTxAllowed(true);
        check("з дозволом — передача виконана", http(rp, "POST", "/d/dev1/api/tx", tok, "")[0].equals("200") && txCalls.get() == 1);
        check("ключі QRZ віддалено — ніколи (403)", http(rp, "GET", "/d/dev1/api/qrz/key", tok, null)[0].equals("403"));
        check("великі відповіді (300 КБ) проходять тунелем", http(rp, "GET", "/d/dev1/big", tok, null)[1].length() == 300000);
        check("локальний запит — без PIN, remote=false", app.handle(new Http.Request("GET", "/api/state")).status == 200
                && gate.handle(new Http.Request("GET", "/api/state")).status == 200);
        gate.setEnabled(false);
        check("вимкнули доступ на телефоні — сесії відкликано, 503", http(rp, "GET", "/d/dev1/api/state", tok, null)[0].equals("503"));
        gate.setEnabled(true);
        check("після повторного ввімкнення старий токен не діє", http(rp, "GET", "/d/dev1/api/state", tok, null)[0].equals("401"));
        check("журнал віддалених дій ведеться", audit.stream().anyMatch(x -> x.contains("невдалий вхід")) && audit.stream().anyMatch(x -> x.contains("POST /api/tx")));
        // 21.11 (автор: «вибиває», «довго підключається»): вимкнути-увімкнути доступ тричі поспіль — одне з'єднання, без «привидів»
        RelayClient cur = dev;
        for (int k = 0; k < 3; k++) {
            cur.stop();
            cur = new RelayClient("ws://127.0.0.1:" + rp + "/relay", "dev1", "tok-dev1", "UT3UTX", "2.0-test", gate, new RelayClient.Listener() {
                public void onState(boolean c, String i) { }
                public void onRemoteLost() { lost.incrementAndGet(); }
            });
            cur.start();
        }
        long t0 = System.currentTimeMillis();
        for (int i = 0; i < 50 && !relay.online("dev1"); i++) Thread.sleep(100);
        long up = System.currentTimeMillis() - t0, sinceA = relay.since("dev1");
        check("після 3 вимкнень-увімкнень — на зв'язку за ≤ 5 с (" + up + " мс)", relay.online("dev1") && up <= 5000);
        Thread.sleep(3000);
        check("старі спроби не заходять на сайт і не викидають нове з'єднання", relay.online("dev1") && relay.since("dev1") == sinceA);
        cur.stop();
        for (int i = 0; i < 30 && relay.online("dev1"); i++) Thread.sleep(100);
        Thread.sleep(2500);
        check("вимкнули — з'єднання закрите і не повертається", !relay.online("dev1"));
        check("станція не на зв'язку: браузер бачить сторінку сайту, а не голий текст", page(rp, "/d/dev1/s/AAAAAAAAAAAAAAAAAAAA/").contains("Станція не на зв'язку"));
        check("вхід закінчився — сторінка входу пояснює", page(rp, "/?e=session").contains("Вхід закінчився"));
        dev = new RelayClient("ws://127.0.0.1:" + rp + "/relay", "dev1", "tok-dev1", "UT3UTX", "2.0-test", gate, new RelayClient.Listener() {
            public void onState(boolean c, String i) { }
            public void onRemoteLost() { lost.incrementAndGet(); }
        });
        dev.start();
        for (int i = 0; i < 50 && !relay.online("dev1"); i++) Thread.sleep(100);
        http(rp, "GET", "/d/dev1/api/state", tok, null); // віддалена робота щойно була (для перевірки аварійної зупинки)
        relay.stop();
        for (int i = 0; i < 30 && lost.get() == 0; i++) Thread.sleep(100);
        check("зв'язок із сервером пропав після віддаленої роботи — аварійна зупинка", lost.get() >= 1);
        dev.stop();
        // локальний сервер
        LocalServer ls = new LocalServer(0, gate);
        ls.start(true);
        String[] loc = http(ls.port(), "GET", "/api/state", null, null);
        check("локальний HTTP-сервер працює без PIN", loc[0].equals("200") && loc[1].contains("\"remote\":false"));
        ls.stop();
        System.out.println(fails == 0 ? "ВІДДАЛЕНИЙ ДОСТУП: УСІ " + checks + " ПЕРЕВІРОК ЗЕЛЕНІ" : "ВІДДАЛЕНИЙ ДОСТУП: ПРОВАЛЕНО " + fails + " з " + checks);
        System.exit(fails == 0 ? 0 : 1);
    }

    /** Сторінка, як її відкриває браузер (Accept: text/html). */
    static String page(int port, String path) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL("http://127.0.0.1:" + port + path).openConnection();
        c.setRequestProperty("Accept", "text/html,application/xhtml+xml");
        c.setInstanceFollowRedirects(false);
        int code = c.getResponseCode();
        InputStream in = code < 400 ? c.getInputStream() : c.getErrorStream();
        return in == null ? "" : new String(in.readAllBytes(), StandardCharsets.UTF_8);
    }

    static String rawDevice(int port) throws IOException {
        try (Socket s = new Socket("127.0.0.1", port)) {
            s.getOutputStream().write(("GET /relay HTTP/1.1\r\nHost: x\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Key: " + Ws.newKey()
                    + "\r\nSec-WebSocket-Version: 13\r\nX-FT8UA-Device: evil\r\nAuthorization: Bearer nope\r\n\r\n").getBytes());
            String l = new BufferedReader(new InputStreamReader(s.getInputStream())).readLine();
            return l == null ? "" : l.split(" ")[1];
        }
    }
}
