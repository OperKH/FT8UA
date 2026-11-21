package ua.ft8ua.core.web;

import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Веб-запит і відповідь ядра FT8UA 2.0 — однакові для локальної мережі й віддаленого тунелю (ретранслятор UARO).
 * Обробник (Handler) не знає, звідки прийшов запит; знає лише Request.remote — щоб віддалено діяли окремі обмеження.
 */
public final class Http {
    private Http() { }

    public interface Handler { Response handle(Request r); }

    public static final class Request {
        public final String method, path, query;
        public final Map<String, String> headers = new LinkedHashMap<String, String>();
        public final Map<String, String> params = new LinkedHashMap<String, String>();
        public byte[] body = new byte[0];
        /** Велике тіло (імпорт журналу) — у тимчасовому файлі, не в пам'яті; null — тіло в body. */
        public java.io.File bodyFile;
        /** true — запит прийшов через ретранслятор (з інтернету), false — з локальної мережі/цього пристрою. */
        public boolean remote;
        /** Хто: IP у локальній мережі або ідентифікатор віддаленої сесії. */
        public String client = "";

        /**
         * Запит із самого пристрою (екран телефона/ПК, adb, скрипт на ньому): не через сайт і з адреси 127.x / ::1
         * (порожній client — запит, створений усередині програми). Єдине місце цієї перевірки — права «лише на пристрої» тримаються на ній.
         */
        public boolean isLocal() { return !remote && !keyless && loopback(client); }
        /** 21.11 (автор, 2а): запит з 127.0.0.1 без ключа власника (інша програма на тому ж пристрої) — права як у локальної мережі, не «на пристрої». */
        public boolean keyless;

        /** Адреса цього ж пристрою: порожня, 127.x, ::1 (і повна форма), ::ffff:127.x. */
        public static boolean loopback(String ip) {
            if (ip == null || ip.isEmpty()) return true;
            String l = ip.toLowerCase(Locale.ROOT);
            if (l.startsWith("::ffff:")) l = l.substring(7);
            return l.startsWith("127.") || l.equals("::1") || l.equals("0:0:0:0:0:0:0:1");
        }

        public Request(String method, String target) {
            this.method = method == null ? "GET" : method.toUpperCase(Locale.ROOT);
            String t = target == null ? "/" : target;
            int q = t.indexOf('?');
            this.path = q < 0 ? t : t.substring(0, q);
            this.query = q < 0 ? "" : t.substring(q + 1);
            for (String kv : query.split("&")) {
                if (kv.isEmpty()) continue;
                int e = kv.indexOf('=');
                try {
                    String k = URLDecoder.decode(e < 0 ? kv : kv.substring(0, e), "UTF-8");
                    String v = e < 0 ? "" : URLDecoder.decode(kv.substring(e + 1), "UTF-8");
                    params.put(k, v);
                } catch (Exception ignored) { } // зіпсований %-код у чужому запиті — параметр пропускається
            }
        }

        public String param(String k, String def) { String v = params.get(k); return v == null ? def : v; }
        public String header(String k) {
            for (Map.Entry<String, String> e : headers.entrySet()) if (e.getKey().equalsIgnoreCase(k)) return e.getValue();
            return null;
        }
    }

    public interface Stream { void writeTo(OutputStream out) throws IOException; }

    public static final class Response {
        public int status = 200;
        public String type = "text/plain; charset=utf-8";
        public byte[] body = new byte[0];
        public final Map<String, String> headers = new LinkedHashMap<String, String>();
        /** Потокове тіло (великий журнал): пишеться прямо в з'єднання, без копії в пам'яті. */
        public Stream stream;
        /** Браузер приймає gzip (ставить prepare). */
        public boolean gzip;

        /** Тіло як масив (для тунелю віддаленого доступу). */
        public byte[] bytes() throws IOException {
            if (stream == null) return body;
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            stream.writeTo(o);
            body = o.toByteArray();
            stream = null;
            return body;
        }

        public static Response text(int status, String s) {
            Response r = new Response();
            r.status = status;
            r.body = s.getBytes(StandardCharsets.UTF_8);
            return r;
        }

        /** 302 на іншу адресу (відносну — тоді працює й через сайт /d/…/). */
        public static Response redirect(String to) {
            Response r = text(302, "");
            r.headers.put("Location", to);
            return r;
        }

        public static Response json(String s) {
            Response r = text(200, s);
            r.type = "application/json; charset=utf-8";
            return r;
        }

        public static Response bytes(String type, byte[] b) {
            Response r = new Response();
            r.type = type;
            r.body = b;
            return r;
        }
    }

    static String reason(int s) {
        switch (s) {
            case 200: return "OK";
            case 204: return "No Content";
            case 400: return "Bad Request";
            case 401: return "Unauthorized";
            case 403: return "Forbidden";
            case 404: return "Not Found";
            case 413: return "Payload Too Large";
            case 429: return "Too Many Requests";
            case 503: return "Service Unavailable";
            default: return s >= 500 ? "Server Error" : "Status";
        }
    }

    /** Прочитати рядок HTTP (до \r\n), не більше max байтів. */
    static String readLine(InputStream in, int max) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        int c, prev = -1;
        while ((c = in.read()) != -1) {
            if (c == '\n') break;
            if (prev == '\r') b.write('\r');
            if (c != '\r') b.write(c);
            prev = c;
            if (b.size() > max) throw new IOException("line too long");
        }
        if (c == -1 && b.size() == 0) return null;
        return new String(b.toByteArray(), StandardCharsets.ISO_8859_1);
    }

    static void readFully(InputStream in, byte[] b) throws IOException {
        int off = 0;
        while (off < b.length) {
            int n = in.read(b, off, b.length - off);
            if (n < 0) throw new IOException("eof");
            off += n;
        }
    }

    /** Найбільше тіло, що пишеться у файл (журнали ADI тестерів — десятки МБ; 2 ГБ — межа). */
    public static long MAX_SPOOL = 2L << 30;

    /** Розібрати HTTP/1.1 запит із потоку; null — з'єднання закрито. Тіло — не більше maxBody. */
    public static Request read(InputStream in, int maxBody) throws IOException { return read(in, maxBody, null); }

    /** Те саме; тіло понад 1 МБ пишеться у файл у spoolDir (до 2 ГБ), якщо spoolDir задано. */
    public static Request read(InputStream in, int maxBody, java.io.File spoolDir) throws IOException {
        Request r = readHead(in);
        if (r != null) readBody(in, r, maxBody, spoolDir);
        return r;
    }

    /** Клієнт із приватної мережі (LAN, точка доступу, VPN 100.64/10, IPv6 fc00::/7 і fe80::) — режим LAN не відкриває API в інтернет. */
    public static boolean privateNet(java.net.InetAddress a) {
        if (a == null || a.isLoopbackAddress() || a.isSiteLocalAddress() || a.isLinkLocalAddress()) return true;
        byte[] b = a.getAddress();
        if (b.length == 4) return (b[0] & 0xff) == 100 && (b[1] & 0xc0) == 64;
        return (b[0] & 0xfe) == 0xfc;
    }

    /**
     * Host — сама адреса пристрою (localhost або IP-літерал), а не чуже ім'я: захист від DNS rebinding
     * (сайт evil.tld перенаправляє своє ім'я на 127.0.0.1 — тоді Origin = Host, і перевірка CSRF не рятує).
     * Без Host (старі скрипти) — як раніше.
     */
    public static boolean hostOk(String host) {
        if (host == null) return true;
        String h = host.trim().toLowerCase(java.util.Locale.ROOT);
        if (h.startsWith("[")) return h.indexOf(']') > 1; // IPv6-літерал
        int c = h.indexOf(':');
        if (c >= 0) h = h.substring(0, c);
        return h.equals("localhost") || h.matches("[0-9]{1,3}(\\.[0-9]{1,3}){3}");
    }

    /**
     * Дія — лише зі «своєї» сторінки: Origin (якщо є) = Host; Sec-Fetch-Site (якщо є) — same-origin або none;
     * браузер без Sec-Fetch-Site (старий) — лише POST (тоді він шле Origin). Скрипти й тести без браузера (curl, adb) — як раніше.
     */
    public static boolean sameOrigin(Request r) {
        String o = r.header("Origin"), host = r.header("Host"), sfs = r.header("Sec-Fetch-Site"), ua = r.header("User-Agent");
        if (o != null) {
            int i = o.indexOf("://");
            String oh = i < 0 ? o : o.substring(i + 3);
            if (oh.endsWith("/")) oh = oh.substring(0, oh.length() - 1);
            if (host == null || !oh.equalsIgnoreCase(host)) return false;
        }
        if (sfs != null) return sfs.equals("same-origin") || sfs.equals("none");
        boolean browser = ua != null && ua.contains("Mozilla");
        return !(browser && !"POST".equals(r.method));
    }

    /** Лише рядок запиту й заголовки (тіло ще в потоці) — щоб вирішити, чи читати тіло і скільки (ретранслятор: спершу станція й токен). */
    public static Request readHead(InputStream in) throws IOException {
        String first = readLine(in, 8192);
        if (first == null || first.isEmpty()) return null;
        String[] p = first.split(" ");
        if (p.length < 2) throw new IOException("bad request line");
        Request r = new Request(p[0], p[1]);
        String h;
        int count = 0;
        while ((h = readLine(in, 8192)) != null && !h.isEmpty()) {
            if (++count > 100) throw new IOException("too many headers");
            int c = h.indexOf(':');
            if (c > 0) r.headers.put(h.substring(0, c).trim(), h.substring(c + 1).trim());
        }
        if (h == null) throw new IOException("truncated headers"); // обрив посеред заголовків — не обробляти неповний запит
        return r;
    }

    /** Довжина тіла з Content-Length; 0 — немає; -1 — некоректна. */
    public static long contentLength(Request r) {
        String cl = r.header("Content-Length");
        if (cl == null) return 0;
        try { long n = Long.parseLong(cl.trim()); return n < 0 ? -1 : n; } catch (NumberFormatException e) { return -1; }
    }

    /** Дочитати тіло після readHead: не більше maxBody (або у файл spoolDir, якщо задано й тіло понад 1 МБ). */
    public static void readBody(InputStream in, Request r, int maxBody, java.io.File spoolDir) throws IOException {
        String cl = r.header("Content-Length");
        if (cl != null) {
            long n;
            try { n = Long.parseLong(cl.trim()); } catch (NumberFormatException e) { throw new IOException("bad Content-Length"); } // перевірка коду: некоректна довжина → помилка, не падіння
            if (n < 0) throw new IOException("bad Content-Length");
            if (spoolDir != null && n > (1 << 20)) {
                if (n > MAX_SPOOL) throw new IOException("body too large"); // верхня межа завантаження у файл
                spoolDir.mkdirs();
                java.io.File f = java.io.File.createTempFile("upload", ".bin", spoolDir);
                boolean ok = false;
                java.io.OutputStream o;
                try { o = new java.io.BufferedOutputStream(new java.io.FileOutputStream(f), 1 << 16); } catch (IOException e) { f.delete(); throw e; }
                try {
                    byte[] b = new byte[1 << 16];
                    long left = n;
                    while (left > 0) {
                        int k = in.read(b, 0, (int) Math.min(b.length, left));
                        if (k < 0) throw new IOException("eof");
                        o.write(b, 0, k);
                        left -= k;
                    }
                    ok = true;
                } finally { try { o.close(); } catch (IOException ignored) { } if (!ok) f.delete(); } // обірване завантаження — тимчасовий файл видаляється
                r.bodyFile = f;
                return;
            }
            if (n < 0 || n > maxBody) throw new IOException("body too large");
            r.body = new byte[(int) n];
            readFully(in, r.body);
        }
    }

    /**
     * Захисні заголовки на ВСІХ відповідях (станція і ретранслятор): CSP — лише свій сайт; виняток — тайли супутника (Esri)
     * (лише за кнопкою «Супутник»); контури країн — зі станції (api/atlas). 'unsafe-inline' — бо код екрана вбудований у сторінку (onclick=…);
     * від впровадження чужого тексту захищає екранування h() у екрані.
     */
    public static final String CSP = "default-src 'self'; script-src 'self' 'unsafe-inline'; style-src 'self' 'unsafe-inline'; "
            + "img-src 'self' data: blob: https://server.arcgisonline.com; connect-src 'self'; font-src 'self' data:; "
            + "media-src 'self' data: blob:; object-src 'none'; base-uri 'self'; form-action 'self'; frame-ancestors 'none'";
    /** HSTS — лише ретранслятор (сайт за HTTPS); станція в домашній мережі — http. */
    public static volatile boolean hsts;

    static boolean has(Response r, String k) { for (String x : r.headers.keySet()) if (x.equalsIgnoreCase(k)) return true; return false; }

    static void secure(Response r) {
        if (!has(r, "Content-Security-Policy")) r.headers.put("Content-Security-Policy", CSP);
        if (!has(r, "X-Frame-Options")) r.headers.put("X-Frame-Options", "DENY");
        if (!has(r, "X-Content-Type-Options")) r.headers.put("X-Content-Type-Options", "nosniff");
        if (!has(r, "Referrer-Policy")) r.headers.put("Referrer-Policy", "no-referrer");
        if (hsts && !has(r, "Strict-Transport-Security")) r.headers.put("Strict-Transport-Security", "max-age=31536000");
    }

    /** ETag для незмінного вмісту (сторінка, файли екрана): той самий вміст — той самий ETag. */
    public static String etag(byte[] b) {
        java.util.zip.CRC32 c = new java.util.zip.CRC32();
        c.update(b, 0, b.length);
        return "\"" + Long.toHexString(c.getValue()) + "-" + Integer.toHexString(b.length) + "\"";
    }

    /** W1: перед відправкою — 304, якщо в браузера та сама версія (ETag), і стиснення gzip, якщо браузер уміє. */
    public static Response prepare(Request q, Response r) {
        if (q == null || r == null) return r;
        String et = null;
        for (Map.Entry<String, String> e : r.headers.entrySet()) if (e.getKey().equalsIgnoreCase("ETag")) et = e.getValue();
        String inm = q.header("If-None-Match");
        if (et != null && inm != null && r.status == 200 && inm.contains(et)) {
            Response n = Response.text(304, "");
            n.headers.put("ETag", et);
            n.headers.put("Cache-Control", "no-cache");
            return n;
        }
        String ae = q.header("Accept-Encoding");
        r.gzip = ae != null && ae.toLowerCase(java.util.Locale.ROOT).contains("gzip");
        return r;
    }

    static boolean textual(String t) { return t != null && (t.startsWith("text/") || t.contains("json") || t.contains("javascript") || t.contains("svg")); }

    public static void write(OutputStream out, Response r) throws IOException {
        secure(r);
        if (r.gzip && r.stream == null && r.body.length > 1024 && textual(r.type) && !has(r, "Content-Encoding")) {
            ByteArrayOutputStream bo = new ByteArrayOutputStream(r.body.length / 3 + 64);
            java.util.zip.GZIPOutputStream z = new java.util.zip.GZIPOutputStream(bo);
            z.write(r.body); z.close();
            r.body = bo.toByteArray();
            r.headers.put("Content-Encoding", "gzip");
            r.headers.put("Vary", "Accept-Encoding");
        }
        StringBuilder b = new StringBuilder();
        b.append("HTTP/1.1 ").append(r.status).append(' ').append(reason(r.status)).append("\r\n");
        b.append("Content-Type: ").append(hv(r.type)).append("\r\n");
        if (r.stream == null) b.append("Content-Length: ").append(r.body.length).append("\r\n");
        if (!has(r, "Cache-Control")) b.append("Cache-Control: no-store\r\n"); // дані станції — завжди свіжі; сторінка й файли — з ETag
        b.append("Connection: close\r\n");
        for (Map.Entry<String, String> e : r.headers.entrySet()) b.append(hv(e.getKey())).append(": ").append(hv(e.getValue())).append("\r\n");
        b.append("\r\n");
        out.write(b.toString().getBytes(StandardCharsets.ISO_8859_1));
        if (r.stream != null) {
            BufferedOutputStream bo = new BufferedOutputStream(out, 1 << 16);
            r.stream.writeTo(bo);
            bo.flush();
        } else out.write(r.body);
        out.flush();
    }

    /** Заголовок відповіді — один рядок: \r і \n з імені файлу чи адреси не розщеплять відповідь. */
    static String hv(String v) { return v == null ? "" : v.replace('\r', ' ').replace('\n', ' '); }
}
