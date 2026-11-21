package ua.ft8ua.relay;

import ua.ft8ua.core.web.*;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Ретранслятор UARO (основа серверної частини): програми вдома тримають до нього WebSocket (/relay), браузер ходить на
 * /d/<пристрій>/… — запит іде тунелем у програму, відповідь — назад. Пароль і сесії перевіряє програма, сервер їх не бачить.
 * На сервері UARO має стояти за HTTPS (nginx/Apache як проксі з TLS).
 */
public final class RelayServer {
    public interface DeviceAuth { boolean ok(String deviceId, String token); }

    final int port;
    final DeviceAuth auth;
    ServerSocket ss;
    volatile boolean run;
    /** Межа потоків: станції (WebSocket, години) + запити браузерів; понад межу з'єднання закривається, пам'ять не росте. */
    public static final int MAX_THREADS = 512;
    final ThreadPoolExecutor pool = new ThreadPoolExecutor(0, MAX_THREADS, 60, TimeUnit.SECONDS, new SynchronousQueue<Runnable>(),
            new ThreadFactory() { public Thread newThread(Runnable r) { Thread t = new Thread(r, "relay-conn"); t.setDaemon(true); return t; } });
    /** Одночасні запити браузерів (не станцій) — разом і з однієї адреси. */
    public static final int MAX_HTTP = 64;
    public int maxHttpPerIp = 16;
    final java.util.concurrent.Semaphore httpSlots = new java.util.concurrent.Semaphore(MAX_HTTP);
    /** Аудит 20.11: вхід, оновлення, звіти — окремі слоти, тунель до станцій їх не займе. */
    public static final int MAX_OTHER = 16;
    final java.util.concurrent.Semaphore otherSlots = new java.util.concurrent.Semaphore(MAX_OTHER);
    /** Аудит 20.11: одночасних запитів до ОДНІЄЇ станції; станція, що мовчить, не тримає весь пул на 20 с. */
    public int maxPendingPerDev = 16;
    final Map<String, java.util.concurrent.atomic.AtomicInteger> busyIp = new ConcurrentHashMap<String, java.util.concurrent.atomic.AtomicInteger>();
    /** Межі тіла запиту: тунель до станції (імпорт журналу через сайт) / вхід та інше. Звіт — reports.maxBytes. */
    public int maxTunnelBody = 4 * 1024 * 1024, maxOtherBody = 64 * 1024; // В11: тунель 8→4 МБ (64 слоти × тіло — у межах -Xmx256m разом із кадрами станцій)
    /** В11: найбільше повідомлення від станції (Ws.MAX_FRAME ядра — 16 МБ і виділяється наперед); читається частинами. */
    public int maxDevFrame = 8 * 1024 * 1024;
    final Map<String, Dev> devices = new ConcurrentHashMap<String, Dev>();
    final AtomicLong seq = new AtomicLong();
    public long timeoutMs = 20000;
    /** 21.11: станція шле пінг кожні 20 с (старі — 30 с); мовчить довше — з'єднання вважаємо мертвим. */
    public long deadMs = 45000;
    /** Шлях на сайті, напр. "/ft8" (uaro.org.ua/ft8/); "" — корінь (тести). */
    public String prefix = "";
    final Map<String, long[]> loginHits = new ConcurrentHashMap<String, long[]>();

    static final class Dev {
        final String id; final OutputStream out; final Socket s;
        final Map<String, CompletableFuture<Http.Response>> wait = new ConcurrentHashMap<String, CompletableFuture<Http.Response>>();
        volatile String call = "", kind = "";
        final long since = System.currentTimeMillis();
        /** Останній кадр від станції (мс) — 21.11: запит без відповіді, а станція мовчить > DEAD_MS — з'єднання мертве, закрити. */
        volatile long lastRx = System.currentTimeMillis();
        Dev(String id, Socket s, OutputStream out) { this.id = id; this.s = s; this.out = out; }
    }

    public RelayServer(int port, DeviceAuth auth) { this.port = port; this.auth = auth; }

    public int port() { return ss.getLocalPort(); }
    public boolean online(String id) { return devices.containsKey(id); }
    /** Коли під'єдналось поточне з'єднання пристрою (мс), 0 — не на зв'язку. Для тестів і стану. */
    public long since(String id) { Dev d = devices.get(id); return d == null ? 0 : d.since; }

    public void start() throws IOException {
        ss = new ServerSocket(port, 50, java.net.InetAddress.getByName("127.0.0.1"));
        run = true;
        Thread t = new Thread(new Runnable() {
            public void run() {
                while (run) {
                    Socket s0 = null;
                    try {
                        final Socket s = ss.accept();
                        s0 = s;
                        pool.execute(new Runnable() { public void run() { conn(s); } });
                    } catch (RejectedExecutionException e) { // усі потоки зайняті — закрити, не ставити в чергу
                        try { s0.close(); } catch (Throwable ignored) { }
                    } catch (Throwable e) { // В11: будь-яка помилка (і нестача пам'яті/потоків) не зупиняє прийом з'єднань
                        if (s0 != null) try { s0.close(); } catch (Throwable ignored) { }
                        if (!run) return;
                    }
                }
            }
        }, "relay-accept");
        t.setDaemon(true);
        t.start();
    }

    public void stop() {
        run = false;
        try { ss.close(); } catch (IOException ignored) { }
        for (Dev d : devices.values()) try { d.s.close(); } catch (IOException ignored) { }
        pool.shutdownNow();
    }

    /**
     * Адреса клієнта: X-Real-IP — лише від проксі на цьому ж сервері (nginx, 127.0.0.1); від будь-кого іншого заголовок
     * ігнорується (інакше підставною адресою обходять ліміти). Значення — лише символи IP, до 45.
     */
    static String clientIp(Socket s, Http.Request r) { return clientIp(s.getInetAddress(), r.header("X-Real-IP")); }

    public static String clientIp(java.net.InetAddress from, String x) {
        String peer = from.getHostAddress();
        if (x == null || !from.isLoopbackAddress()) return peer;
        x = x.trim();
        return x.length() > 0 && x.length() <= 45 && x.matches("[0-9A-Fa-f.:]+") ? x : peer;
    }

    void conn(Socket s) {
        String ip = null, bkey = null;
        boolean slot = false;
        java.util.concurrent.Semaphore pool2 = httpSlots;
        try {
            s.setSoTimeout(20000); // заголовки — швидко (повільний клієнт не тримає потік)
            InputStream in = s.getInputStream();
            OutputStream out = s.getOutputStream();
            Http.Request r = Http.readHead(in);
            if (r == null) { s.close(); return; }
            if (r.path.equals(prefix + "/relay") && "websocket".equalsIgnoreCase(r.header("Upgrade"))) { s.setSoTimeout(75000); device(s, in, out, r); return; }
            ip = clientIp(s, r);
            pool2 = r.path.startsWith(prefix + "/d/") ? httpSlots : otherSlots;
            if (!pool2.tryAcquire()) { reply(s, out, r, busy()); ip = null; return; }
            slot = true;
            bkey = net(ip); // аудит 20.11: одночасні запити — на мережу /64, не на окрему адресу
            int busyNow;
            synchronized (busyIp) { // лічильник і його видалення — разом, без гонки (інакше ліміт на IP «просідав»)
                java.util.concurrent.atomic.AtomicInteger n = busyIp.get(bkey);
                if (n == null) { n = new java.util.concurrent.atomic.AtomicInteger(); busyIp.put(bkey, n); }
                busyNow = n.incrementAndGet();
            }
            if (busyNow > maxHttpPerIp) { reply(s, out, r, busy()); return; }
            s.setSoTimeout(60000);
            Http.Response resp;
            if (r.path.equals(prefix + "/report")) resp = report(r, ip, in); // тіло — лише після перевірки станції
            else {
                long len = Http.contentLength(r);
                int max = r.path.startsWith(prefix + "/d/") ? maxTunnelBody : maxOtherBody;
                if (len < 0) resp = Http.Response.text(400, "bad Content-Length");
                else if (len > max) resp = Http.Response.text(413, "too large");
                else { readBody(in, r, len); resp = browser(r, ip); }
            }
            reply(s, out, r, resp);
        } catch (Throwable e) {
            try { s.close(); } catch (IOException ignored) { }
        } finally {
            if (bkey != null) synchronized (busyIp) { java.util.concurrent.atomic.AtomicInteger n = busyIp.get(bkey); if (n != null && n.decrementAndGet() <= 0) busyIp.remove(bkey); }
            if (slot) pool2.release();
        }
    }

    static void reply(Socket s, OutputStream out, Http.Request r, Http.Response resp) throws IOException {
        Http.write(out, Http.prepare(r, resp));
        s.close();
    }

    /** В11: тіло запиту частинами — пам'ять росте лише з даними, що справді прийшли (не наперед за Content-Length). */
    static void readBody(InputStream in, Http.Request r, long len) throws IOException {
        if (len <= 0) return;
        java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream((int) Math.min(len, 65536));
        byte[] b = new byte[(int) Math.min(len, 65536)];
        long left = len;
        while (left > 0) {
            int k = in.read(b, 0, (int) Math.min(b.length, left));
            if (k < 0) throw new IOException("eof");
            o.write(b, 0, k);
            left -= k;
        }
        r.body = o.toByteArray();
    }

    static final class Frame { final int op; final byte[] data; Frame(int op, byte[] data) { this.op = op; this.data = data; } }

    /** В11: кадр WebSocket від станції — як Ws.read, але з меншою межею і читанням частинами (без виділення max наперед). */
    static Frame readFrame(InputStream in, int max) throws IOException {
        java.io.ByteArrayOutputStream acc = null;
        int firstOp = -1;
        byte[] buf = new byte[65536];
        while (true) {
            int b0 = in.read();
            if (b0 < 0) return null;
            int b1 = in.read();
            if (b1 < 0) return null;
            boolean fin = (b0 & 0x80) != 0;
            int op = b0 & 0x0F;
            boolean masked = (b1 & 0x80) != 0;
            long len = b1 & 0x7F;
            if (len == 126) len = ((in.read() & 0xFF) << 8) | (in.read() & 0xFF);
            else if (len == 127) { len = 0; for (int i = 0; i < 8; i++) len = (len << 8) | (in.read() & 0xFF); }
            if (len < 0 || len > max || (acc != null && acc.size() + len > max)) throw new IOException("frame too large");
            byte[] key = null;
            if (masked) { key = new byte[4]; for (int i = 0; i < 4; i++) { int c = in.read(); if (c < 0) throw new IOException("eof"); key[i] = (byte) c; } }
            java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream((int) Math.min(len, buf.length));
            long left = len;
            while (left > 0) {
                int k = in.read(buf, 0, (int) Math.min(buf.length, left));
                if (k < 0) throw new IOException("eof");
                o.write(buf, 0, k);
                left -= k;
            }
            byte[] d = o.toByteArray();
            if (masked) for (int i = 0; i < d.length; i++) d[i] ^= key[i & 3];
            if (op >= 8) return new Frame(op, d); // керувальні кадри — не фрагментуються
            if (op != 0) firstOp = op;
            if (fin && acc == null) return new Frame(op, d);
            if (acc == null) acc = new java.io.ByteArrayOutputStream();
            acc.write(d);
            if (fin) return new Frame(firstOp, acc.toByteArray());
        }
    }

    static Http.Response busy() { Http.Response x = Http.Response.text(503, "Сервер зайнятий — спробуйте за мить"); x.headers.put("Retry-After", "2"); return x; }

    void device(Socket s, InputStream in, OutputStream out, Http.Request r) throws IOException {
        String id = r.header("X-FT8UA-Device"), a = r.header("Authorization");
        String tok = a != null && a.startsWith("Bearer ") ? a.substring(7) : "";
        Registry reg = auth instanceof Registry ? (Registry) auth : null;
        if (reg != null && id != null && !reg.has(id) && !(newDevIp.take(net(clientIp(s, r))) && newDevAll.take("*"))) { // нова станція — ліміт реєстрацій
            Http.Response x = tooMany();
            x.headers.put("Retry-After", "600");
            Http.write(out, x); s.close(); return;
        }
        if (id == null || !auth.ok(id, tok)) { Http.write(out, Http.Response.text(401, "device not paired")); s.close(); return; }
        String accept = Ws.acceptKey(r.header("Sec-WebSocket-Key"));
        out.write(("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: " + accept + "\r\n\r\n")
                .getBytes(StandardCharsets.ISO_8859_1));
        out.flush();
        Dev d = new Dev(id, s, out);
        Dev old = devices.put(id, d);
        if (old != null) try { old.s.close(); } catch (IOException ignored) { }
        String why = "закрито";
        try {
            while (run) {
                Frame f = readFrame(in, maxDevFrame);
                if (f == null || f.op == Ws.CLOSE) { why = "станція закрила"; break; }
                d.lastRx = System.currentTimeMillis();
                if (f.op == Ws.PING) { Ws.send(out, Ws.PONG, f.data, false); if (reg != null) reg.touch(id); continue; } // пінг — станція жива (запис не застаріває)
                if (f.op != Ws.BIN || f.data.length == 0) continue;
                if (f.data[0] == 'H') {
                    for (String l : new String(f.data, StandardCharsets.UTF_8).split("\n")) {
                        if (l.startsWith("call=")) d.call = l.substring(5).trim().toUpperCase(java.util.Locale.ROOT);
                        if (l.startsWith("kind=")) d.kind = l.substring(5).trim();
                    }
                    if (reg != null) reg.setCall(id, base(d.call));
                    System.out.println("станція " + d.call + " (" + tail(id) + "): на зв'язку" + (old != null ? ", замінила попереднє з'єднання" : ""));
                    continue;
                }
                Tunnel.Parsed p = Tunnel.parse(f.data);
                if (p.kind == 'A') { CompletableFuture<Http.Response> w = d.wait.remove(p.id); if (w != null) w.complete(p.resp); }
            }
        } catch (IOException e) {
            why = String.valueOf(e.getMessage());
            throw e;
        } finally {
            boolean cur = devices.remove(id, d);
            System.out.println("станція " + d.call + " (" + tail(id) + "): відключилась — " + why + ", " + (System.currentTimeMillis() - d.since) / 1000 + " с" + (cur ? "" : " (вже замінена новим з'єднанням)"));
            for (CompletableFuture<Http.Response> w : d.wait.values()) w.complete(Http.Response.text(503, "device offline"));
            try { s.close(); } catch (IOException ignored) { }
        }
    }

    /** Автооновлення: тека <дані>/update (latest.txt і файли кладе автор командою Updates). null — вимкнено. */
    public Updates updates;

    /** S6: ліміти — запити браузера з однієї адреси і запити до однієї станції (усі глядачі разом). Вхід — окремо, 10 спроб/хв з адреси (login). */
    public RateLimit perIp = new RateLimit(20, 120), perDev = new RateLimit(40, 240);
    /** Реєстрація НОВИХ станцій (WebSocket /relay повз perIp): з адреси (IPv6 — мережа /64) 10 одразу, далі 6 на годину; усього — 120 на годину. */
    public RateLimit newDevIp = new RateLimit(1 / 600.0, 10), newDevAll = new RateLimit(1 / 30.0, 200);

    /** Ключ ліміту: IPv4 — адреса, IPv6 — перші 64 біти (у одного абонента їх мільярди). */
    public static String net(String ip) {
        if (ip == null || ip.indexOf(':') < 0) return ip;
        try {
            byte[] b = java.net.InetAddress.getByName(ip).getAddress(); // літерал IPv6 — без DNS
            if (b.length != 16) return ip;
            StringBuilder k = new StringBuilder();
            for (int i = 0; i < 8; i++) k.append(String.format("%02x", b[i] & 0xFF));
            return k + "::/64";
        } catch (Exception e) { return ip; } // не розібрано — ключ як є
    }

    static Http.Response tooMany() { Http.Response x = Http.Response.text(429, "Забагато запитів — зачекайте трохи"); x.headers.put("Retry-After", "2"); return x; }

    /** Сторінка входу (prefix/), вхід (prefix/login), prefix/d/<пристрій>/<шлях> → тунель. */
    Http.Response browser(Http.Request r, String ip) {
        if (!perIp.take(net(ip))) return tooMany();
        String path = r.path;
        if (!prefix.isEmpty()) {
            if (path.equals(prefix)) return redirect(prefix + "/");
            if (!path.startsWith(prefix + "/")) return Http.Response.text(404, "UARO relay");
            path = path.substring(prefix.length());
        }
        if (path.equals("/") || path.isEmpty()) {
            String c = r.param("call", ""), d = r.param("dev", "");
            String e = "session".equals(r.param("e", "")) ? "Вхід закінчився (минуло 4 год, змінено пароль або «Вийти всюди») — увійдіть знову" : null;
            return LoginPage.page(prefix, c, d, e, devWarn(c, d));
        }
        if (path.equals("/favicon.ico")) return redirect("/download/favicon.ico"); // 21.11: Chrome на Android бере /favicon.ico, а не SVG
        if (path.equals("/login") && "POST".equals(r.method)) return login(r, ip);
        if (path.equals("/login")) return redirect(prefix + "/"); // 19.11: оновлення сторінки / перемикання «Версія для ПК» — на вхід, не «UARO relay»
        if (path.startsWith("/update/")) return updates == null ? Http.Response.text(404, "UARO relay") : updates.handle(r, path); // п. 20: опис версії й файли (публікує лише автор)
        if (!path.startsWith("/d/")) return Http.Response.text(404, "UARO relay");
        String rest = path.substring(3);
        int sl = rest.indexOf('/');
        if (sl < 0) return redirect(prefix + "/d/" + rest + "/");
        String id = rest.substring(0, sl);
        if (!perDev.take(id)) return tooMany();
        if (r.header("Service-Worker") != null || isSw(rest.substring(sl)))
            return Http.Response.text(403, "service worker not allowed"); // К1: Service Worker станції захопив би весь домен
        String org = r.header("Origin"), host = r.header("Host");
        if (org != null && !"GET".equals(r.method) && (host == null || !org.replaceFirst("^[a-z]+://", "").replaceAll("/$", "").equalsIgnoreCase(host)))
            return Http.Response.text(403, "cross-site request"); // S3: дія з чужого сайту
        // К1 (20.11, без піддоменів): сесія — у шляху /d/<id>/s/<токен>/…, а не в cookie. Усі станції на одному домені, тож cookie
        // браузер підставив би й у запит зі сторінки ЧУЖОЇ станції; токен у шляху чужа сторінка не знає.
        String sub = rest.substring(sl);
        Map<String, String> hd = new java.util.LinkedHashMap<String, String>(r.headers);
        if (sub.startsWith("/s/")) {
            int e = sub.indexOf('/', 3);
            String tok = e < 0 ? sub.substring(3) : sub.substring(3, e);
            if (!tok.matches("[A-Za-z0-9_-]{16,128}")) return Http.Response.text(404, "UARO relay");
            if (e < 0) return redirect(prefix + "/d/" + id + "/s/" + tok + "/");
            sub = sub.substring(e);
            for (java.util.Iterator<String> it = hd.keySet().iterator(); it.hasNext(); ) if (it.next().equalsIgnoreCase("authorization")) it.remove();
            hd.put("Authorization", "Bearer " + tok);
        }
        Http.Response resp = forward(id, r.method, sub + (r.query.isEmpty() ? "" : "?" + r.query), hd, r.body, ip);
        if (resp.status == 503 && "GET".equals(r.method) && !sub.startsWith("/api/") && accHtml(r)) // 21.11: сторінка, а не голий текст
            return LoginPage.offline(prefix, prefix + path + (r.query.isEmpty() ? "" : "?" + r.query), !"станція не відповіла".equals(LoginPage.body(resp)));
        return safeHeaders(resp, id);
    }

    /** Браузер відкриває сторінку (не запит скрипта). */
    static boolean accHtml(Http.Request r) { String a = r.header("Accept"); return a != null && a.contains("text/html"); }

    /** К1: шлях на кшталт …/sw.js, …/service-worker.js — не віддавати (реєстрація Service Worker). */
    static boolean isSw(String path) {
        int q = path.indexOf('?');
        String p = (q < 0 ? path : path.substring(0, q)).toLowerCase(java.util.Locale.ROOT);
        String last = p.substring(p.lastIndexOf('/') + 1);
        return last.endsWith(".js") && (last.startsWith("sw") || last.contains("service-worker") || last.contains("serviceworker"));
    }

    /**
     * К1 (частково): з відповіді станції — лише білий список заголовків. Сайт спільний для всіх станцій, тому CSP, HSTS,
     * Service-Worker-Allowed, Refresh, Link тощо станція не задає (захисні ставить сам ретранслятор — Http.secure).
     * Тип і довжину тіла задає тунель (Response.type, тіло), не заголовки. Location — лише відносна адреса в межах станції;
     * Set-Cookie — не передається взагалі (К1, 20.11): сесія — токен у шляху /d/<id>/s/<токен>/.
     */
    Http.Response safeHeaders(Http.Response resp, String id) {
        Map<String, String> h = new java.util.LinkedHashMap<String, String>();
        for (Map.Entry<String, String> e : resp.headers.entrySet()) {
            String k = e.getKey(), v = e.getValue();
            if (v == null) continue;
            String lk = k.toLowerCase(java.util.Locale.ROOT);
            if (lk.equals("cache-control") || lk.equals("etag") || lk.equals("last-modified") || lk.equals("expires") || lk.equals("retry-after")) h.put(k, v);
            else if (lk.equals("content-disposition") && v.trim().toLowerCase(java.util.Locale.ROOT).startsWith("attachment")) h.put(k, v); // завантаження (журнал, налаштування, звіт)
            else if (lk.equals("location") && v.matches("[A-Za-z0-9._~\\-][^:\\\\]*") && !v.startsWith("/")) h.put(k, v); // ./  ../  api/… — без схеми, без //
        }
        resp.headers.clear();
        resp.headers.putAll(h);
        return resp;
    }

    /** Звіти тестерів; null — прийом вимкнено. */
    public ReportStore reports;

    /** POST prefix/report: ZIP від зареєстрованої станції (пристрій + токен, як у тунелі) → reports/ поза вебкоренем. */
    Http.Response report(Http.Request r, String ip, InputStream in) throws IOException {
        if (!perIp.take(net(ip))) return tooMany();
        if (reports == null) return Http.Response.text(404, "UARO relay");
        if (!"POST".equals(r.method)) return Http.Response.text(405, "POST");
        String id = r.header("X-FT8UA-Device"), a = r.header("Authorization");
        String tok = a != null && a.startsWith("Bearer ") ? a.substring(7) : "";
        boolean okDev = id != null && (auth instanceof Registry ? ((Registry) auth).known(id, tok) : auth.ok(id, tok));
        boolean anon = false;
        if (!okDev) { // 18.11 (автор): журнали тестових збірок — анонімно, за випадковим номером установки
            String inst = r.header("X-FT8UA-Inst");
            if (inst == null || !inst.matches("[0-9a-f]{32}")) return Http.Response.text(401, "device not paired"); // тіло не читається взагалі
            if (!reports.ipTake(net(ip))) return tooMany(); // аудит 20.11: IPv6 — уся мережа /64
            id = "I" + inst;
            anon = true;
        }
        long len = Http.contentLength(r);
        if (len < 0) return Http.Response.text(400, "bad Content-Length");
        if (len > reports.maxBytes) return Http.Response.text(413, "звіт завеликий");
        if (!perDev.take(id)) return tooMany();
        Http.readBody(in, r, reports.maxBytes, null);
        String call = r.header("X-FT8UA-Call");
        if (!anon && auth instanceof Registry) { String c = ((Registry) auth).call(id); if (c != null && !c.isEmpty()) call = c; } // позивний — з реєстру, не з запиту
        ReportStore.Saved sv = reports.save(id, call, r.body, anon);
        if (sv.status != 200) return Http.Response.text(sv.status, sv.name);
        System.out.println("звіт: " + sv.name + " (" + r.body.length + " Б)");
        return Http.Response.json("{\"ok\":true,\"name\":\"" + sv.name + "\"}");
    }

    Http.Response forward(String id, String method, String target, Map<String, String> headers, byte[] body, String ip) {
        Dev d = devices.get(id);
        if (d == null) return Http.Response.text(503, "станція не на зв'язку");
        if (d.wait.size() >= maxPendingPerDev) return Http.Response.text(503, "станція зайнята — зачекайте"); // аудит 20.11: станція, що мовчить, не займає всі слоти
        Http.Request fwd = new Http.Request(method, target);
        for (Map.Entry<String, String> e : headers.entrySet()) {
            String k = e.getKey().toLowerCase();
            if (k.equals("authorization") || k.equals("content-type") || k.equals("accept") || k.equals("origin") || k.equals("host") || k.equals("sec-fetch-site") || k.equals("user-agent")) fwd.headers.put(e.getKey(), e.getValue());
        }
        fwd.headers.put("X-Relay-Client", ip);
        fwd.body = body;
        String rid = Long.toHexString(seq.incrementAndGet());
        CompletableFuture<Http.Response> w = new CompletableFuture<Http.Response>();
        d.wait.put(rid, w);
        try {
            Ws.send(d.out, Ws.BIN, Tunnel.request(rid, fwd), false);
            return w.get(timeoutMs, TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            if (System.currentTimeMillis() - d.lastRx > deadMs) { // 21.11: станція давно мовчить — мертве з'єднання; закрити, щоб вона перепідключилась
                System.out.println("станція " + d.call + " (" + tail(id) + "): не відповідає " + (System.currentTimeMillis() - d.lastRx) / 1000 + " с — з'єднання закрито");
                try { d.s.close(); } catch (IOException ignored) { }
            }
            return Http.Response.text(503, "станція не відповіла");
        } catch (Exception e) {
            return Http.Response.text(503, "станція не на зв'язку");
        } finally {
            d.wait.remove(rid);
        }
    }

    /** Токен сесії з відповіді станції на /api/remote/login ({"token":"…"}); null — немає або не той вигляд. */
    static String token(Http.Response resp) {
        String b = resp.body == null ? "" : new String(resp.body, StandardCharsets.UTF_8);
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\"token\"\\s*:\\s*\"([A-Za-z0-9_-]{16,128})\"").matcher(b);
        return m.find() ? m.group(1) : null;
    }

    /** Кінець id для журналу (не весь id). */
    static String tail(String id) { return id == null ? "" : id.length() <= 4 ? id : "…" + id.substring(id.length() - 4); }

    static Http.Response redirect(String to) {
        Http.Response r = Http.Response.text(303, "");
        r.headers.put("Location", to);
        return r;
    }

    /** Кому піти паролем. 21.11 (автор, 1б): основна станція позивного (власник у реєстрі) на зв'язку — лише їй; не на зв'язку —
     *  інші пристрої з цим позивним (19.11: «можна зайти з будь-якого пристрою»), ?dev= — першим, далі давніші в реєстрі. */
    java.util.List<String> targets(String call, String dev) {
        java.util.List<String> l = new java.util.ArrayList<String>();
        String b = base(call);
        if (b.isEmpty()) return l;
        String owner = auth instanceof Registry ? ((Registry) auth).owner(b) : null; // рішення автора 21.11 (1б): основна станція на зв'язку — пароль лише їй
        if (owner != null && devices.containsKey(owner) && base(devices.get(owner).call).equals(b)) { l.add(owner); return l; }
        if (!dev.isEmpty()) { Dev d = devices.get(dev); if (d != null && base(d.call).equals(b)) l.add(dev); }
        java.util.List<Dev> all = new java.util.ArrayList<Dev>();
        for (Dev d : devices.values()) if (base(d.call).equals(b) && !l.contains(d.id)) all.add(d);
        all.sort((x, y) -> Integer.compare(auth instanceof Registry ? ((Registry) auth).order(x.id) : 0, auth instanceof Registry ? ((Registry) auth).order(y.id) : 0));
        for (Dev d : all) l.add(d.id);
        return l;
    }

    /**
     * Куди передати пароль. Без dev — лише власнику позивного (Registry.owner: перший пристрій, що його заявив);
     * чужий пристрій, що назвався тим самим позивним, пароля не отримує. З dev (пряма адреса з програми) — цьому
     * пристрою, якщо він на зв'язку з цим позивним. null — нікого.
     */
    String target(String call, String dev) {
        String b = base(call);
        if (b.isEmpty()) return null;
        if (!dev.isEmpty()) { Dev d = devices.get(dev); return d != null && base(d.call).equals(b) ? dev : null; }
        // 19.11 (автор): без прив'язки до пристрою — будь-який пристрій з цим позивним на зв'язку; кілька — давніший у реєстрі
        String best = null; int bi = Integer.MAX_VALUE;
        for (Dev d : devices.values()) {
            if (!base(d.call).equals(b)) continue;
            int i = auth instanceof Registry ? ((Registry) auth).order(d.id) : 0;
            if (best == null || i < bi) { best = d.id; bi = i; }
        }
        return best;
    }

    /**
     * Фішинг ?dev=: будь-хто може зареєструвати свій пристрій під чужим позивним і розіслати пряму адресу на нього —
     * введений пароль тоді отримає чужа програма. Пряма адреса НЕ на власника позивного (Registry.owner) — попередження
     * з кодом пристрою (останні 4 символи; власник бачить свою адресу в Опціях). null — попереджати нема про що.
     */
    String devWarn(String call, String dev) {
        return null; // 19.11 (автор): вхід з будь-якого пристрою — без попередження «НЕ основного пристрою»
    }

    static String enc(String s) { try { return java.net.URLEncoder.encode(s, "UTF-8"); } catch (Exception e) { return ""; } }

    static String base(String c) {
        String s = c == null ? "" : c.trim().toUpperCase(java.util.Locale.ROOT);
        String best = "";
        for (String x : s.split("/")) if (x.length() > best.length()) best = x;
        return best;
    }

    /** Вхід: позивний + пароль → пароль перевіряє програма; сайт його не зберігає. */
    Http.Response login(Http.Request r, String ip) {
        long now = System.currentTimeMillis();
        if (loginHits.size() > 10000) loginHits.entrySet().removeIf(e -> now - e.getValue()[0] > 60000); // S6: пам'ять не росте від перебору адрес
        long[] h = loginHits.computeIfAbsent(net(ip), k -> new long[]{now, 0}); // аудит 20.11: IPv6 — уся мережа /64
        synchronized (h) {
            if (now - h[0] > 60000) { h[0] = now; h[1] = 0; }
            if (++h[1] > 10) return LoginPage.page(prefix, "", null, "Забагато спроб. Зачекайте хвилину");
        }
        Map<String, String> f = LoginPage.form(r.body);
        String call = f.getOrDefault("call", "").trim().toUpperCase(java.util.Locale.ROOT), pin = f.getOrDefault("pin", ""), dev = f.getOrDefault("dev", "");
        String warn = devWarn(call, dev);
        if (call.isEmpty()) return LoginPage.page(prefix, "", dev, "Вкажіть позивний", warn);
        java.util.List<String> ids = targets(call, dev);
        if (ids.isEmpty()) return LoginPage.page(prefix, call, dev, "Станція " + call + " зараз не на зв'язку", warn);
        if (pin.isEmpty()) return LoginPage.page(prefix, call, dev, "Введіть пароль станції", warn);
        Map<String, String> hd = new java.util.LinkedHashMap<String, String>();
        hd.put("Content-Type", "application/x-www-form-urlencoded");
        Http.Response resp = null;
        for (String id : ids) { // пароль вирішує, на який пристрій вхід
            resp = forward(id, "POST", "/api/remote/login", hd, ("pin=" + enc(pin)).getBytes(StandardCharsets.UTF_8), ip);
            if (resp.status == 200) {
                String tok = token(resp);
                if (tok == null) return LoginPage.page(prefix, call, dev, "Станція не дала сесію — оновіть програму на станції", warn);
                return redirect(prefix + "/d/" + id + "/s/" + tok + "/"); // К1: сесія в шляху; cookie не ставимо
            }
        }
        String msg = resp.status == 401 ? "Невірний пароль" : resp.status == 429 ? "Забагато невдалих спроб — станція заблокувала вхід на 15 хв"
                : resp.status == 503 ? "На станції вимкнено віддалений доступ або вона не відповіла" : "Помилка входу (" + resp.status + ")";
        return LoginPage.page(prefix, call, dev, msg, warn);
    }

    /** java -jar ft8ua-relay.jar [--port 8095] [--prefix ""] [--data /var/lib/ft8ua-relay]; типово — окремий піддомен ft8ua.uaro.org.ua (без префікса). */
    public static void main(String[] a) throws Exception {
        int port = 8095;
        Http.hsts = true; // сайт — лише за HTTPS
        String prefix = "", data = "ft8ua-relay-data";
        for (int i = 0; i + 1 < a.length; i += 2) {
            if (a[i].equals("--port")) port = Integer.parseInt(a[i + 1]);
            if (a[i].equals("--prefix")) prefix = a[i + 1].replaceAll("/+$", "");
            if (a[i].equals("--data")) data = a[i + 1];
        }
        Registry reg = new Registry(new java.io.File(data, "devices.txt"));
        RelayServer s = new RelayServer(port, reg);
        s.prefix = prefix;
        s.updates = new Updates(new java.io.File(data, "update"));
        s.reports = new ReportStore(new java.io.File(data, "reports")); // поза вебкоренем: сервер цих файлів не віддає
        s.reports.startCleaner();
        s.start();
        System.out.println("FT8UA relay: 127.0.0.1:" + s.port() + ", шлях " + (prefix.isEmpty() ? "/" : prefix + "/") + ", станцій у реєстрі " + reg.size());
        Thread.currentThread().join();
    }
}
