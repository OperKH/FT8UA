package ua.ft8ua.core;

import ua.ft8ua.core.web.Http;
import ua.ft8ua.desk.JdbcDb;

import java.io.File;
import java.nio.charset.StandardCharsets;

/**
 * K9: сторінки «Інструменти» (WebMore) — дані з журналу, ефіру й запиту ніколи не потрапляють у HTML неекранованими.
 * У журнал, відстежувані, локатори й налаштування кладемо «шкідливі» рядки; кожна сторінка не має містити їх сирими.
 * WebMoreTest [файл] — ще й записати всі сторінки у файл (звірка «до/після» рефакторингу).
 */
public class WebMoreTest {
    static int fails = 0, n = 0;
    static void check(String w, boolean ok, String got) { n++; if (!ok) fails++; System.out.println((ok ? "  ✓ " : "  ✗ ") + w + (ok ? "" : " → " + got)); }

    static final String[] BAD = {"<script>alert(1)</script>", "\"><img src=x onerror=alert(2)>", "<b onmouseover=alert(3)>"};
    static final String[] RAW = {"<script>alert(", "<img src=x", "<b onmouseover", "\"><img"};

    public static void main(String[] a) throws Exception {
        File db = File.createTempFile("webmore", ".db"); db.delete();
        App app = new App(new JdbcDb(db.getPath()), new ClockTest.P(), new Cycle.Clock() { public long wallMs() { return 1763000000000L; } });
        app.set("my.call", "UT3UTX"); app.loadSettings();
        int id = 0;
        for (String b : BAD) {
            id++;
            app.db.exec("INSERT INTO qso (uuid, call, grid, mode, rst_sent, rst_rcvd, qso_date, time_on, band, freq, comment, updated_at) VALUES (?,?,?,?,?,?,?,?,?,?,?,?)",
                    "u" + id, "DL" + id + b, "KO50" + b, "FT8" + b, "-10" + b, "-12" + b, "2026111" + id, "12000" + id, "40m" + b, "7.074" + b, "Коментар " + b, 1L);
            app.db.exec("INSERT INTO call_grid (call, grid, updated_at) VALUES (?,?,?)", "G" + id + b, "JO" + b, 1763000000000L);
            app.db.exec("INSERT INTO follow (call) VALUES (?)", "F" + id + b);
            app.set("zz.test" + id, b);
        }
        String[] pages = {"/more", "/QSLTable", "/ImportLog", "/settingsCopy", "/QSOLogs", "/QSOLogs?pageSize=50&page=2", "/showQSLCallsigns", "/getCallsignQTH?callsign=DL1",
                "/followCallsigns", "/config", "/debug", "/newMessage", "/callsignGrid", "/showHash", "/allTable?t=qso", "/allTable?t=call_grid", "/allTable?t=follow", "/allTable?t=settings"};
        String[] q = {"callsign", "start_date", "end_date", "QSL", "Imported", "band", "mode", "pageSize", "page", "t", "add"};
        StringBuilder dump = new StringBuilder();
        for (String p : pages) {
            String body = page(app, p, false);
            dump.append("==== ").append(p).append('\n').append(body).append('\n');
            check(p + ": сторінка є", body.contains("<h1>") || body.contains("uagrid"), body.length() > 200 ? body.substring(0, 200) : body);
            check(p + ": дані екрановано", clean(body), bad(body));
            for (String b : BAD) { // те саме з «шкідливими» параметрами запиту
                StringBuilder t = new StringBuilder(p.contains("?") ? p + "&" : p + "?");
                for (String k : q) t.append(k).append('=').append(java.net.URLEncoder.encode(b, "UTF-8")).append('&');
                String x = page(app, t.toString(), false);
                check(p + " + параметри «" + b.substring(0, 8) + "…»: екрановано", clean(x), bad(x));
            }
        }
        String remote = page(app, "/settingsCopy", true);
        check("Копія налаштувань через сайт: без відновлення", !remote.contains("settings-restore"), "є відновлення");
        // п. 5 передрелізу: «Передача з інтернету» типово вимкнена; відновлення налаштувань її не вмикає (і віддалений доступ теж)
        check("Нове встановлення: передача з інтернету вимкнена", !app.remote.gate.txAllowed() && !app.remote.gate.enabled(), "увімкнена");
        Http.Request rs = new Http.Request("POST", "/api/settings-restore");
        rs.body = "{\"app\":\"FT8UA\",\"s\":{\"remote_tx\":\"1\",\"remote_on\":\"1\",\"remote_url\":\"wss://evil/relay\",\"zz.rest\":\"ok\"}}".getBytes(StandardCharsets.UTF_8);
        Http.Response rr = WebMore.route(app, rs, rs.path);
        String rb = rr == null ? "(null)" : new String(rr.bytes(), StandardCharsets.UTF_8);
        check("Відновлення: звичайні налаштування — так, remote_* — ні", "ok".equals(app.store.setting("zz.rest")) && !app.remote.gate.txAllowed() && !app.remote.gate.enabled()
                && app.store.setting("remote_url") == null, rb);
        // Н1 (аналіз 19.11, ч. 2): відновлення з локальної мережі — лише те, що мережа й так змінює (без owner_call, my.call, qrz_*)
        Http.Request rl = new Http.Request("POST", "/api/settings-restore");
        rl.client = "192.168.1.77";
        rl.body = "{\"app\":\"FT8UA\",\"s\":{\"owner_call\":\"X1ABC\",\"my.call\":\"X1ABC\",\"qrz_up\":\"1\",\"qrz_book_call\":\"X1ABC\",\"theme\":\"1\",\"txhz\":\"1234\"}}".getBytes(StandardCharsets.UTF_8);
        Http.Response rlr = WebMore.route(app, rl, rl.path);
        String rlb = rlr == null ? "(null)" : new String(rlr.bytes(), StandardCharsets.UTF_8);
        check("Н1: з мережі — позивний, власник і QRZ не змінено; тема й частота TX — так", !"X1ABC".equals(app.store.setting("owner_call")) && "UT3UTX".equals(app.store.setting("my.call"))
                && app.store.setting("qrz_up") == null && app.store.setting("qrz_book_call") == null && "1".equals(app.store.setting("theme")) && "1234".equals(app.store.setting("txhz")) && rlb.contains("пропущено"), rlb);
        app.remote.gate.setTxAllowed(true); app.remote.gate.setEnabled(true);
        String cp = new String(WebMore.route(app, new Http.Request("GET", "/api/settings.json"), "/api/settings.json").bytes(), StandardCharsets.UTF_8);
        check("Копія налаштувань без remote_* (на іншому пристрої передача з інтернету не ввімкнеться)", !cp.contains("remote_"), cp.length() > 200 ? cp.substring(0, 200) : cp);
        check("Старі налаштування: увімкнена передача лишається увімкненою", app.remote.gate.txAllowed(), "скинуто");
        app.remote.gate.setTxAllowed(false); app.remote.gate.setEnabled(false);
        String tpl = Html.t("<a href=\"x?c={}\" title=\"{}\">{}</a>{}", Html.url("A&B C"), "\"q\"", "<i>", Html.raw("<br>"));
        check("Html.t: {} екранує, url — кодує, raw — як є", tpl.equals("<a href=\"x?c=A%26B+C\" title=\"&quot;q&quot;\">&lt;i&gt;</a><br>"), tpl);
        check("Html.t: число — як є, null — порожньо", Html.t("{}|{}|{}", 5, null, 2.5).equals("5||2.5"), Html.t("{}|{}|{}", 5, null, 2.5));
        check("Html.t: зайвий {} — помилка", threw("{} {}", "x"), "не кинуло");
        check("Html.t: зайвий аргумент — помилка", threw("{}", "x", "y"), "не кинуло");
        if (a.length > 0) java.nio.file.Files.write(new File(a[0]).toPath(), dump.toString().getBytes(StandardCharsets.UTF_8));
        System.out.println(fails == 0 ? "ІНСТРУМЕНТИ: УСІ " + n + " ПЕРЕВІРОК ЗЕЛЕНІ" : "ІНСТРУМЕНТИ: ПРОВАЛЕНО " + fails + " з " + n);
        System.exit(fails == 0 ? 0 : 1);
    }

    static boolean threw(String t, Object... a) { try { Html.t(t, a); return false; } catch (IllegalArgumentException e) { return true; } }

    static String page(App app, String target, boolean remote) throws Exception {
        Http.Request r = new Http.Request("GET", target);
        r.remote = remote;
        Http.Response x = WebMore.route(app, r, r.path);
        return x == null ? "(null)" : new String(x.bytes(), StandardCharsets.UTF_8);
    }

    static boolean clean(String s) { return bad(s).isEmpty(); }

    static String bad(String s) {
        for (String r : RAW) { int i = s.indexOf(r); if (i >= 0) return s.substring(Math.max(0, i - 60), Math.min(s.length(), i + 40)); }
        return "";
    }
}
