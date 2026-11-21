package ua.ft8ua.core.web;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import javax.net.ssl.SSLSocketFactory;

/**
 * Вихідне з'єднання програми до ретранслятора UARO (wss://…): тримає тунель, виконує запити з сайту через RemoteGate.
 * Пропав зв'язок, а віддалена сесія була активна останні 10 хв — onRemoteLost (оболонка: стоп передачі й автопілота).
 */
public final class RelayClient {

    public interface Listener {
        void onState(boolean connected, String info);
        void onRemoteLost();
    }

    final String url, deviceId, deviceToken, call, version;
    /** Тип пристрою для сторінки входу: "phone" або "pc" (станції одного позивного там — «Шек 1», «Шек 2»). */
    public volatile String kind = "";
    final RemoteGate gate;
    final Listener listener;
    volatile boolean run = false;
    volatile Socket sock;
    /** Рукостискання вдалося в останній сесії — пауза перед повтором знову 2 с, «стоп передачі» — один раз на розрив. */
    volatile boolean established;
    /** Коли наступна спроба підключення (мс, 0 — зараз підключено або пробує). Для стану в Опціях. */
    public volatile long nextTryAt;
    /** 21.11 (автор: «довго підключається, вибиває»): пінг частіше, мертве з'єднання — за 45 с (було 90), пауза між спробами — до 15 с (було 60). */
    static final int PING_MS = 20000, READ_TIMEOUT_MS = 45000;
    static final long BACKOFF_MIN = 1000, BACKOFF_MAX = 15000;
    volatile Thread loopThread;
    /** Потоки відповідей — фонові (не тримають процес ПК після закриття), зупиняються в stop(). */
    final ExecutorService pool = Executors.newFixedThreadPool(4, new java.util.concurrent.ThreadFactory() {
        public Thread newThread(Runnable r) { Thread t = new Thread(r, "ft8ua-relay-req"); t.setDaemon(true); return t; }
    });

    public RelayClient(String url, String deviceId, String deviceToken, String call, String version, RemoteGate gate, Listener l) {
        this.url = url; this.deviceId = deviceId; this.deviceToken = deviceToken; this.call = call; this.version = version;
        this.gate = gate; this.listener = l;
    }

    public void start() {
        if (run) return;
        run = true;
        Thread t = new Thread(new Runnable() { public void run() { loop(); } }, "ft8ua-relay");
        t.setDaemon(true);
        loopThread = t;
        t.start();
    }

    public void stop() {
        run = false;
        Thread t = loopThread;
        if (t != null) t.interrupt(); // 21.11: спроба в паузі чи в підключенні — одразу кінець, старий потік більше не заходить на сайт
        Socket s = sock;
        try { if (s != null) s.close(); } catch (IOException ignored) { }
        pool.shutdownNow();
    }

    void loop() {
        long backoff = BACKOFF_MIN;
        boolean lostSent = false;
        while (run) {
            established = false;
            try {
                session();
            } catch (Throwable e) {
                if (listener != null) listener.onState(false, String.valueOf(e.getMessage()));
            }
            if (established) { backoff = BACKOFF_MIN; lostSent = false; } // сесія була — не чекати хвилину після звичайного розриву
            if (run && !lostSent && gate.clock.now() - gate.lastRemoteAt() < 10 * 60 * 1000L && listener != null) { lostSent = true; listener.onRemoteLost(); }
            if (!run) break;
            nextTryAt = System.currentTimeMillis() + backoff;
            try { Thread.sleep(backoff); } catch (InterruptedException e) { break; }
            nextTryAt = 0;
            backoff = Math.min(BACKOFF_MAX, backoff * 2);
        }
    }

    void session() throws IOException {
        URI u = URI.create(url);
        boolean tls = "wss".equalsIgnoreCase(u.getScheme()) || "https".equalsIgnoreCase(u.getScheme());
        int port = u.getPort() > 0 ? u.getPort() : tls ? 443 : 80;
        Socket s = new Socket();
        sock = s; // stop() може перервати й саме підключення
        try {
            s.connect(new InetSocketAddress(u.getHost(), port), 15000); // невдале підключення — сокет закриває finally
            s.setSoTimeout(READ_TIMEOUT_MS);
            if (tls) { // TLS поверх з'єднання: SNI і перевірка імені хоста в сертифікаті (інакше підміна сервера перехопить токен)
                javax.net.ssl.SSLSocket ss = (javax.net.ssl.SSLSocket) ((SSLSocketFactory) SSLSocketFactory.getDefault()).createSocket(s, u.getHost(), port, true);
                javax.net.ssl.SSLParameters sp = ss.getSSLParameters();
                sp.setEndpointIdentificationAlgorithm("HTTPS");
                ss.setSSLParameters(sp);
                ss.setSoTimeout(READ_TIMEOUT_MS);
                s = ss;
                sock = s;
                ss.startHandshake();
            }
            final Socket mine = s;
            InputStream in = s.getInputStream();
            final OutputStream out = s.getOutputStream();
            String key = Ws.newKey();
            String path = (u.getRawPath() == null || u.getRawPath().isEmpty() ? "/" : u.getRawPath()) + (u.getRawQuery() == null ? "" : "?" + u.getRawQuery());
            String host = u.getHost().contains(":") ? "[" + u.getHost() + "]" : u.getHost();
            if (u.getPort() > 0 && u.getPort() != (tls ? 443 : 80)) host += ":" + u.getPort();
            String req = "GET " + path + " HTTP/1.1\r\nHost: " + host + "\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n"
                    + "Sec-WebSocket-Key: " + key + "\r\nSec-WebSocket-Version: 13\r\n"
                    + "Authorization: Bearer " + deviceToken + "\r\nX-FT8UA-Device: " + deviceId + "\r\n\r\n";
            out.write(req.getBytes(StandardCharsets.ISO_8859_1));
            out.flush();
            String status = Http.readLine(in, 4096);
            if (status == null || !status.contains(" 101")) throw new IOException("relay refused: " + status);
            String h, accept = null;
            while ((h = Http.readLine(in, 8192)) != null && !h.isEmpty())
                if (h.toLowerCase().startsWith("sec-websocket-accept:")) accept = h.substring(h.indexOf(':') + 1).trim();
            if (!Ws.acceptKey(key).equals(accept)) throw new IOException("bad websocket accept");
            if (!run) return; // 21.11: вимкнули під час підключення — не реєструватись (інакше викине нове з'єднання цього ж пристрою)
            Ws.send(out, Ws.BIN, ("H\ncall=" + one(call) + "\ndevice=" + one(deviceId) + "\nver=" + one(version) + "\nkind=" + one(kind) + "\n").getBytes(StandardCharsets.UTF_8), true);
            established = true;
            if (listener != null) listener.onState(true, "connected");
            Thread ping = new Thread(new Runnable() {
                public void run() {
                    while (run && !mine.isClosed()) { // свій сокет: після перепідключення старий потік пінгу завершується
                        try { Thread.sleep(PING_MS); Ws.send(out, Ws.PING, new byte[0], true); } catch (Exception e) { return; }
                    }
                }
            }, "ft8ua-relay-ping");
            ping.setDaemon(true);
            ping.start();
            while (run) {
                Ws.Frame f = Ws.read(in);
                if (f == null || f.op == Ws.CLOSE) throw new IOException("relay closed");
                if (f.op == Ws.PING) { Ws.send(out, Ws.PONG, f.data, true); continue; }
                if (f.op != Ws.BIN) continue;
                final Tunnel.Parsed p;
                try { p = Tunnel.parse(f.data); } catch (IOException e) { continue; } // пошкоджений кадр — пропустити, з'єднання не рвати
                if (p.kind != 'Q') continue;
                pool.execute(new Runnable() {
                    public void run() {
                        Http.Response resp;
                        try {
                            p.req.remote = true;
                            String c = p.req.header("X-Relay-Client");
                            p.req.client = c == null ? "relay" : c;
                            resp = gate.handle(p.req);
                            if (resp == null) resp = Http.Response.text(404, "not found");
                        } catch (Throwable e) {
                            resp = Http.Response.text(500, "error");
                        }
                        try { Ws.send(out, Ws.BIN, Tunnel.response(p.id, resp), true); } catch (IOException ignored) { } // зв'язок з ретранслятором обірвано — цикл читання перепідключиться сам
                    }
                });
            }
        } finally {
            try { s.close(); } catch (IOException ignored) { }
            if (sock == s) sock = null;
        }
    }

    /** Поле привітання — один рядок (без \r\n: не підставити чужі поля). */
    static String one(String v) { return v == null ? "" : v.replace('\r', ' ').replace('\n', ' '); }
}
