package ua.ft8ua.core;

import ua.ft8ua.core.web.Http;
import ua.ft8ua.desk.JdbcDb;
import com.sun.net.httpserver.*;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * Баг test42 (автор): «Підсумок станції по QRZ не працює; завантажити журнал — каже порожній».
 * Відповідь QRZ Logbook FETCH у різних кодуваннях ADIF (як є, HTML-сутності, %-кодування, %-кодовані сутності, ADIF не останнім)
 * → завантаження → журнал → «Підсумок станції за даними QRZ». Без справжнього QRZ: локальний сервер-імітатор.
 */
public class QrzFetchTest {
    static int fails = 0, n = 0;
    static void check(String w, boolean ok) { n++; if (!ok) fails++; System.out.println((ok ? "  ✓ " : "  ✗ ") + w); }
    static final class P implements App.Platform {
        public Station.AudioOut audioOut() { return new Station.AudioOut() { public int rate() { return 48000; } public void play(float[] w) { } public void stop() { } }; }
        public Station.Ptt ptt() { return new Station.Ptt() { public void ptt(boolean on) { } }; }
        public boolean setDial(long hz) { return true; }
        public byte[] asset(String nm) { return null; }
    }
    static volatile String mode = "ent";
    static volatile int records = 3;

    static String adif(int from, int k) {
        StringBuilder b = new StringBuilder();
        for (int i = from; i < from + k; i++)
            b.append("<app_qrzlog_logid:").append(String.valueOf(1000 + i).length()).append('>').append(1000 + i)
             .append("<call:6>SP9").append((char) ('A' + i / 26 % 26)).append((char) ('A' + i % 26)).append('X')
             .append("<qso_date:8>202611").append(String.format("%02d", 1 + i % 28)).append("<time_on:6>").append(String.format("%02d%02d00", i / 60 % 24, i % 60))
             .append("<band:3>20m<mode:3>FT8<station_callsign:6>UT3UTX<comment:7>R&D 5+5<app_qrzlog_status:1>").append(i % 2 == 0 ? "C" : "N").append("<eor>\n");
        return b.toString();
    }

    static String encode(String a) throws Exception {
        String ent = a.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
        switch (mode) {
            case "raw": return a;
            case "pct": return URLEncoder.encode(a, "UTF-8");
            case "pctent": return URLEncoder.encode(ent, "UTF-8");
            default: return ent;
        }
    }

    public static void main(String[] args) throws Exception {
        System.setProperty("ft8ua.net", "1"); // без справжньої мережі: помилку QRZ не підміняти «Немає інтернету»
        HttpServer s = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        s.createContext("/book", new HttpHandler() { public void handle(HttpExchange x) throws IOException {
            String body = URLDecoder.decode(new String(x.getRequestBody().readAllBytes(), StandardCharsets.UTF_8), "UTF-8");
            String resp;
            try {
                long after = Long.parseLong(body.replaceAll(".*AFTERLOGID:(\\d+).*", "$1"));
                int from = (int) Math.max(0, after - 999);
                int k = Math.max(0, Math.min(250, records - from));
                if (k == 0) resp = "RESULT=FAIL&REASON=no log entries found&COUNT=0";
                else {
                    StringBuilder ids = new StringBuilder();
                    for (int i = from; i < from + k; i++) ids.append(i > from ? "," : "").append(1000 + i);
                    String a = encode(adif(from, k));
                    resp = mode.equals("adiffirst") ? "ADIF=" + a + "&RESULT=OK&COUNT=" + records + "&LOGIDS=" + ids
                            : "RESULT=OK&COUNT=" + records + "&LOGIDS=" + ids + "&ADIF=" + a;
                }
            } catch (Exception e) { resp = "RESULT=FAIL&REASON=" + e; }
            byte[] b = resp.getBytes(StandardCharsets.UTF_8);
            x.sendResponseHeaders(200, b.length); x.getResponseBody().write(b); x.close();
        } });
        s.start();
        Qrz.bookUrl = "http://127.0.0.1:" + s.getAddress().getPort() + "/book";

        System.out.println("Розбір відповіді FETCH");
        String a = adif(0, 2);
        for (String m : new String[]{"raw", "ent", "pct", "pctent"}) {
            mode = m;
            Map<String, String> r = Qrz.parseResp("RESULT=OK&COUNT=2&LOGIDS=1000,1001&ADIF=" + encode(a));
            check(m + ": ADIF розкодовано, «R&D 5+5» цілий", r.get("ADIF").equals(a) && "2".equals(r.get("COUNT")));
        }
        mode = "ent";
        Map<String, String> r = Qrz.parseResp("ADIF=" + encode(a) + "&RESULT=OK&COUNT=2&LOGIDS=1000,1001");
        check("ADIF не останнім — RESULT, COUNT, LOGIDS на місці", "OK".equals(r.get("RESULT")) && "2".equals(r.get("COUNT")) && "1000,1001".equals(r.get("LOGIDS")) && r.get("ADIF").equals(a));

        System.out.println("Завантаження журналу з QRZ → «Підсумок станції за даними QRZ»");
        for (String m : new String[]{"ent", "pctent", "pct", "adiffirst"}) {
            mode = m; records = m.equals("ent") ? 600 : 3; // 600 — три сторінки по 250, відповідь > 64 КБ
            File db = File.createTempFile("qrzfetch", ".db"); db.delete();
            App app = new App(new JdbcDb(db.getPath()), new P(), System::currentTimeMillis);
            app.handle(new Http.Request("POST", "/api/cmd?c=set&k=callsign&v=UT3UTX"));
            app.set("qrz_api", "TEST-KEY-0000-0000");
            app.qrz.download();
            for (int i = 0; i < 300 && app.qrz.downloading; i++) Thread.sleep(50);
            long rows = ((Number) app.db.query("SELECT COUNT(*) FROM qso WHERE deleted = 0").get(0)[0]).longValue();
            String sum = new String(app.handle(new Http.Request("GET", "/api/logsum?ft=0")).body, StandardCharsets.UTF_8);
            check(m + ": «" + app.noteText + "», у журналі " + rows, rows == records && app.noteText.startsWith("З QRZ: " + records + " QSO"));
            check(m + ": підсумок за даними QRZ — " + records + " QSO, підтверджено QRZ", sum.contains("\"total\":" + records) && sum.contains("\"fromQrz\":true") && !sum.contains("\"qrz\":0"));
            app.close();
        }
        System.out.println("QRZ каже «є», а розібрати не вдалося — не «порожньо»");
        File db = File.createTempFile("qrzfetch", ".db"); db.delete();
        App app = new App(new JdbcDb(db.getPath()), new P(), System::currentTimeMillis);
        app.handle(new Http.Request("POST", "/api/cmd?c=set&k=callsign&v=UT3UTX"));
        app.set("qrz_api", "TEST-KEY-0000-0000");
        HttpServer s2 = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        s2.createContext("/book", new HttpHandler() { public void handle(HttpExchange x) throws IOException {
            byte[] b = "RESULT=OK&COUNT=5&LOGIDS=1,2,3,4,5&ADIF=щось незрозуміле".getBytes(StandardCharsets.UTF_8);
            x.sendResponseHeaders(200, b.length); x.getResponseBody().write(b); x.close(); } });
        s2.start();
        Qrz.bookUrl = "http://127.0.0.1:" + s2.getAddress().getPort() + "/book";
        app.qrz.download();
        for (int i = 0; i < 300 && app.qrz.downloading; i++) Thread.sleep(50);
        check("повідомлення не «QSO немає»: " + app.noteText, !app.noteText.contains("немає") && app.noteText.contains("5 QSO"));
        check("у журналі подій — розмір і COUNT відповіді", Report.events().contains("COUNT 5"));
        app.close();
        s.stop(0); s2.stop(0);
        System.out.println(fails == 0 ? "QRZ FETCH: УСІ " + n + " ПЕРЕВІРОК ЗЕЛЕНІ" : "QRZ FETCH: ПРОВАЛЕНО " + fails);
        System.exit(fails == 0 ? 0 : 1);
    }
}
