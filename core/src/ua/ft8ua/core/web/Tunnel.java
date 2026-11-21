package ua.ft8ua.core.web;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * Протокол тунелю «ретранслятор UARO ↔ програма вдома» поверх двійкових кадрів WebSocket.
 * Запит:  "Q" id "\n" метод " " шлях "\n" (заголовок ": " значення "\n")* "\n" тіло
 * Відповідь: "A" id "\n" статус "\n" тип "\n" (заголовок ": " значення "\n")* "\n" тіло
 * Привітання програми: "H\n" (ключ "=" значення "\n")*
 */
public final class Tunnel {
    private Tunnel() { }

    public static byte[] request(String id, Http.Request r) {
        StringBuilder h = new StringBuilder("Q").append(clean(id)).append('\n').append(clean(r.method).replace(' ', '_')).append(' ')
                .append(clean(r.path)).append(r.query.isEmpty() ? "" : "?" + clean(r.query)).append('\n'); // %0A у шляху не підробить заголовки тунелю
        for (Map.Entry<String, String> e : r.headers.entrySet()) h.append(clean(e.getKey())).append(": ").append(clean(e.getValue())).append('\n');
        h.append('\n');
        return join(h.toString(), r.body);
    }

    public static byte[] response(String id, Http.Response r) {
        byte[] b;
        int status = r.status;
        try { b = r.bytes(); } catch (java.io.IOException e) { b = new byte[0]; status = 500; } // не віддавати обрізане тіло як 200
        String type = clean(r.type).trim();
        StringBuilder h = new StringBuilder("A").append(clean(id)).append('\n').append(status).append('\n')
                .append(type.isEmpty() ? "application/octet-stream" : type).append('\n'); // порожній тип зламав би межу заголовка
        if (status == r.status) for (Map.Entry<String, String> e : r.headers.entrySet()) h.append(clean(e.getKey())).append(": ").append(clean(e.getValue())).append('\n');
        h.append('\n');
        return join(h.toString(), b);
    }

    static String clean(String s) { return s == null ? "" : s.replace("\r", " ").replace("\n", " "); }

    static byte[] join(String head, byte[] body) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        byte[] hb = head.getBytes(StandardCharsets.UTF_8);
        o.write(hb, 0, hb.length);
        o.write(body, 0, body.length);
        return o.toByteArray();
    }

    /** Межа заголовка («\n\n»). */
    static int split(byte[] f) {
        for (int i = 0; i + 1 < f.length; i++) if (f[i] == '\n' && f[i + 1] == '\n') return i;
        return -1;
    }

    public static final class Parsed {
        public char kind;
        public String id;
        public Http.Request req;
        public Http.Response resp;
    }

    /** Розбір кадру з мережі: будь-який пошкоджений кадр — IOException (не падіння потоку тунелю). */
    public static Parsed parse(byte[] f) throws IOException {
        try { return parse0(f); }
        catch (IOException e) { throw e; }
        catch (RuntimeException e) { throw new IOException("bad tunnel frame: " + e.getClass().getSimpleName()); }
    }

    static Parsed parse0(byte[] f) throws IOException {
        int s = split(f);
        if (s < 1) throw new IOException("bad tunnel frame"); // немає межі або порожній перший рядок
        String[] lines = new String(f, 0, s, StandardCharsets.UTF_8).split("\n", -1);
        byte[] body = new byte[f.length - s - 2];
        System.arraycopy(f, s + 2, body, 0, body.length);
        Parsed p = new Parsed();
        p.kind = lines[0].charAt(0);
        p.id = lines[0].substring(1);
        if (p.kind == 'Q') {
            if (lines.length < 2) throw new IOException("bad tunnel request");
            String[] rl = lines[1].split(" ", 2);
            p.req = new Http.Request(rl[0], rl.length > 1 ? rl[1] : "/");
            for (int i = 2; i < lines.length; i++) header(lines[i], p.req.headers);
            p.req.body = body;
        } else if (p.kind == 'A') {
            if (lines.length < 3) throw new IOException("bad tunnel response");
            p.resp = new Http.Response();
            p.resp.status = Integer.parseInt(lines[1].trim());
            p.resp.type = lines[2];
            for (int i = 3; i < lines.length; i++) header(lines[i], p.resp.headers);
            p.resp.body = body;
        } else throw new IOException("unknown frame kind " + p.kind);
        return p;
    }

    static void header(String l, Map<String, String> m) {
        int c = l.indexOf(':');
        if (c > 0) m.put(l.substring(0, c).trim(), l.substring(c + 1).trim());
    }
}
