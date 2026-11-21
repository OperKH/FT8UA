package ua.ft8ua.core.web;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/** Локальний HTTP-сервер (домашня мережа / цей пристрій). Без сторонніх бібліотек — однаково на Android і Windows. */
public final class LocalServer {
    /** 21.11 (автор, 2а): ключ власника — екран програми (WebView телефона, вікно ПК) шле його в X-FT8UA-Key; без нього 127.0.0.1 — як локальна мережа. */
    public interface Owner { String ownerKey(); }
    private final Http.Handler handler;
    private final int port;
    private ServerSocket ss;
    private final AtomicBoolean run = new AtomicBoolean(false);
    /** 6 потоків, черга до 64 з'єднань; понад це — з'єднання закривається (перевірка коду: необмежена черга). */
    private final java.util.concurrent.ThreadPoolExecutor pool = new java.util.concurrent.ThreadPoolExecutor(6, 6, 30, java.util.concurrent.TimeUnit.SECONDS,
            new java.util.concurrent.ArrayBlockingQueue<Runnable>(64));
    public int maxBody = 8 * 1024 * 1024;
    /** Куди писати великі тіла запитів (імпорт журналу); null — не приймати. */
    public volatile java.io.File spoolDir;

    /** Порівняння за сталий час; порожній ключ власника — перевірки немає (тести, старі оболонки). */
    static boolean keyOk(String key, String got) {
        if (key == null || key.isEmpty()) return true;
        if (got == null) return false;
        byte[] a = key.getBytes(java.nio.charset.StandardCharsets.UTF_8), b = got.trim().getBytes(java.nio.charset.StandardCharsets.UTF_8);
        return java.security.MessageDigest.isEqual(a, b);
    }

    public LocalServer(int port, Http.Handler handler) { this.port = port; this.handler = handler; }

    public int port() { return ss == null ? port : ss.getLocalPort(); }

    /** onlyThisDevice — лише 127.0.0.1 (без доступу з мережі). */
    public void start(boolean onlyThisDevice) throws IOException {
        ServerSocket x = new ServerSocket();
        try {
            x.setReuseAddress(true);
            x.bind(onlyThisDevice ? new InetSocketAddress(InetAddress.getByAddress(new byte[]{127, 0, 0, 1}), port) : new InetSocketAddress(port), 50);
        } catch (IOException e) { // порт зайнятий — сокет закрито, port() дає заданий порт, а не −1
            try { x.close(); } catch (IOException ignored) { }
            throw e;
        }
        ss = x;
        run.set(true);
        Thread t = new Thread(new Runnable() {
            public void run() {
                while (run.get()) {
                    try {
                        final Socket s = ss.accept();
                        try {
                            s.setSoTimeout(15000);
                            pool.execute(new Runnable() { public void run() { serve(s); } });
                        } catch (Throwable busy) { try { s.close(); } catch (IOException ignored) { } } // черга повна або сокет зламаний — не тече
                    } catch (IOException e) {
                        if (!run.get()) return;
                        try { Thread.sleep(200); } catch (InterruptedException ie) { return; } // помилка accept — пауза, не крутимо процесор
                    }
                }
            }
        }, "ft8ua-http");
        t.setDaemon(true);
        t.start();
    }

    void serve(Socket s) {
        try {
            InputStream in = s.getInputStream();
            OutputStream out = s.getOutputStream();
            Http.Response resp;
            Http.Request r = null;
            try {
                r = Http.readHead(in);
                if (r == null) return;
                r.remote = false;
                r.client = s.getInetAddress().getHostAddress();
                if (handler instanceof Owner && Http.Request.loopback(r.client)) r.keyless = !keyOk(((Owner) handler).ownerKey(), r.header("X-FT8UA-Key"));
                if (!Http.privateNet(s.getInetAddress())) resp = Http.Response.text(403, "LAN only"); // режим LAN: не з інтернету (IPv6 без брандмауера)
                else if (!Http.hostOk(r.header("Host"))) resp = Http.Response.text(403, "forbidden host"); // DNS rebinding — тіло не читаємо
                else {
                    Http.readBody(in, r, maxBody, Http.sameOrigin(r) ? spoolDir : null); // чужий сайт не пише гігабайти на диск
                    resp = handler.handle(r);
                    if (resp == null) resp = Http.Response.text(404, "not found");
                }
            } catch (IOException e) {
                resp = Http.Response.text(400, "bad request");
            } catch (Throwable e) {
                resp = Http.Response.text(500, "error");
            }
            try { Http.write(out, Http.prepare(r, resp)); }
            finally { if (r != null && r.bodyFile != null) r.bodyFile.delete(); }
        } catch (IOException ignored) {
        } finally {
            try { s.close(); } catch (IOException ignored) { }
        }
    }

    public void stop() {
        run.set(false);
        try { if (ss != null) ss.close(); } catch (IOException ignored) { }
        pool.shutdownNow();
    }
}
