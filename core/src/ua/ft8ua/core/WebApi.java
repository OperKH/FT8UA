package ua.ft8ua.core;

import ua.ft8ua.core.db.Db;
import ua.ft8ua.core.db.LogStore;
import ua.ft8ua.core.web.Http;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Веб-API ядра для єдиного екрана web/ua2.html: маршрути, платформа сторінки, файли екрана, QRZ, імпорт ADI з браузера. Винесено з App (13.11) без зміни поведінки. */
final class WebApi {
    private WebApi() { }

    /** Запит, що змінює стан (команди, налаштування, файли, журнал). Читання (стан, журнал, карта…) — ні. */
    static boolean changes(Http.Request r, String p) {
        if ("POST".equals(r.method)) return true;
        if (p.equals("/api/cmd") || p.equals("/api/mapclear") || p.equals("/api/qslbg") || p.equals("/api/impstop") || p.equals("/api/openurl") || p.contains("importLogData")) return true;
        if (p.equals("/api/dev")) return r.params.containsKey("on") || r.params.containsKey("rec") || r.params.containsKey("reply");
        if (p.equals("/api/logsum")) return r.params.containsKey("ftset");
        if (p.equalsIgnoreCase("/followCallsigns")) return r.params.containsKey("add") || r.params.containsKey("del") || r.params.containsKey("clear");
        return false;
    }

    /**
     * Дія — лише зі «своєї» сторінки: Origin (якщо є) = Host; Sec-Fetch-Site (якщо є) — same-origin або none;
     * браузер без Sec-Fetch-Site (старий) — лише POST (тоді він шле Origin). Скрипти й тести без браузера (curl, adb) — як раніше.
     * Через сайт: Host і Origin — адреса сайту (заголовки йдуть тунелем), cookie сайту — SameSite=Strict.
     */
    static boolean sameOrigin(Http.Request r) { return Http.sameOrigin(r); }

    /** Ім'я вкладення QSL: лише безпечні знаки і завжди .jpg (аудит 20.11: не довільне розширення в «Зображення»). */
    static String jpgName(String n) { n = n.replaceAll("[^A-Za-z0-9_.-]", "_"); return n.toLowerCase(java.util.Locale.ROOT).endsWith(".jpg") ? n : n + ".jpg"; }

    /** Тіло запиту: понад 1 МБ воно у файлі (bodyFile), а r.body порожнє. Більше max — порожнє. */
    static byte[] body(Http.Request r, long max) {
        if (r.bodyFile == null) return r.body;
        try { return r.bodyFile.length() > max ? new byte[0] : java.nio.file.Files.readAllBytes(r.bodyFile.toPath()); }
        catch (Exception e) { return new byte[0]; }
    }

    private static volatile Object pageOf;
    private static volatile byte[] pageCache;

    /**
     * Єдиний екран: web/ua2.html + модулі (ua2*.css, ua2_*.js), вставлені на місце рядків-коментарів «#include ім'я» (по одному на рядок).
     * Браузер отримує одну сторінку, як і раніше; збирається раз на запуск (файли екрана не змінюються під час роботи).
     */
    static byte[] page(App.Platform pf) {
        if (pageOf == pf && pageCache != null) return pageCache;
        byte[] h = pf.asset("ua2.html");
        if (h == null) return null;
        String s = new String(h, StandardCharsets.UTF_8);
        StringBuilder b = new StringBuilder(s.length() * 2);
        int i = 0;
        while (i < s.length()) {
            int e = s.indexOf('\n', i);
            String line = e < 0 ? s.substring(i) : s.substring(i, e + 1);
            String t = line.trim();
            if (t.startsWith("/*#include ") && t.endsWith("*/")) {
                String name = t.substring(11, t.length() - 2).trim();
                byte[] m = name.matches("[A-Za-z0-9_.-]+") ? pf.asset(name) : null;
                if (m != null) b.append(new String(m, StandardCharsets.UTF_8)); else { b.append(line); Report.ev("екран: немає модуля " + name); }
            } else b.append(line);
            i = e < 0 ? s.length() : e + 1;
        }
        byte[] out = b.toString().getBytes(StandardCharsets.UTF_8);
        pageCache = out; pageOf = pf;
        return out;
    }

    /** eQSL листом: GET — e-mail (+ коли вже надсилали), ?sent=1 — коли надсилали, POST картки — відкрити пошту й запам'ятати. */
    static String qslMail(App app, Http.Request r) {
        String call = r.param("call", "").trim().toUpperCase(Locale.ROOT);
        String sk = app.qsl.sentKey(call, r.param("date", ""), r.param("time", ""));
        if (r.params.containsKey("sent")) return new Json().obj().kv("when", app.qsl.sentWhen(sk, "dd.MM.yyyy HH:mm")).kv("at", app.qsl.sentWhen(sk, "dd.MM HH:mm")).end().toString();
        if (!"POST".equals(r.method)) { // e-mail кореспондента; з date/time — ще й коли цю картку вже надсилали (кнопка «Вже надіслано …»)
            String[] e = app.qsl.email(call);
            return new Json().obj().kv("mail", e[0]).kv("err", e[1] == null ? "" : e[1]).kv("at", r.params.containsKey("date") ? app.qsl.sentWhen(sk, "dd.MM HH:mm") : "").end().toString();
        }
        if (app.dev.active()) return App.ok(false, "Тестовий ефір — листи вимкнено");
        if (!app.qrz.mine()) return App.ok(false, app.qrz.why());
        String[] e = app.qsl.email(call);
        if (e[0].isEmpty()) return App.ok(false, call + ": у профілі QRZ немає e-mail — лист не відкрито");
        byte[] jpg = body(r, 16L << 20); // аудит 20.11: не більше 16 МБ у пам'ять
        if (r.bodyFile != null) r.bodyFile.delete();
        if (jpg == null || jpg.length < 4) return App.ok(false, "Немає картки");
        Map<String, String> q = new HashMap<String, String>();
        String d = r.param("date", "").replaceAll("[^0-9]", ""), t = r.param("time", "").replaceAll("[^0-9]", "");
        q.put("call", call); q.put("date", d.length() >= 8 ? d.substring(6, 8) + "/" + d.substring(4, 6) + "/" + d.substring(0, 4) : d);
        q.put("time", t.length() >= 4 ? t.substring(0, 2) + ":" + t.substring(2, 4) : t);
        String fr = r.param("freq", "");
        try { double fv = Double.parseDouble(fr); if (fv > 1000) fv /= 1e6; fr = String.format(Locale.US, Math.abs(fv * 1000 - Math.round(fv * 1000)) > 0.01 ? "%.4f" : "%.3f", fv); } catch (Exception ignored) { }
        q.put("freq", fr); q.put("band", r.param("band", "")); q.put("mode", r.param("mode", "").toUpperCase(Locale.ROOT));
        String rs = r.param("rst", "").trim();
        try { int rv = Integer.parseInt(rs); rs = rv > 0 ? "+" + rv : String.valueOf(rv); } catch (Exception ignored) { }
        q.put("rst", rs.equals("-100") || rs.equals("-120") ? "" : rs);
        String subj = "QSL " + app.qso.myCall + " - " + call + " · " + q.get("date") + " " + q.get("time") + " UTC · " + (q.get("band").isEmpty() ? "" : q.get("band") + " ") + q.get("mode");
        String m = app.pf instanceof App.Mailer ? ((App.Mailer) app.pf).mail(e[0], subj, app.qsl.mailText(q, e[2]), jpgName(r.param("name", "QSL_" + call + ".jpg")), jpg) : null;
        if (m == null) return App.ok(false, "QSL поштою для " + call + ": не вдалося відкрити пошту — картку не надіслано");
        String k = app.qsl.sentKey(call, d, t);
        app.set(k, String.valueOf(System.currentTimeMillis()));
        Report.ev("QSL e-mail: " + call);
        /* Android повертає "" (Gmail відкрито) — раніше екран мовчав; тепер завжди видно, що й коли (14.11, баг автора втретє) */
        String at = app.qsl.sentWhen(k, "dd.MM HH:mm");
        return new Json().obj().kv("ok", true).kv("msg", "QSL поштою для " + call + ": лист відкрито (" + at + ")" + (m.trim().isEmpty() ? "" : ". " + m)).kv("at", at).end().toString();
    }

    static Http.Response handle(App app, Http.Request r) {
        try {
            String p = r.path;
            if (changes(r, p) && !sameOrigin(r)) { // S3: дія з чужого сайту (CSRF) — відмова
                Report.ev("відхилено чужий запит: " + p + " " + r.method + " Origin=" + r.header("Origin") + " Sec-Fetch-Site=" + r.header("Sec-Fetch-Site"));
                Http.Response x = Http.Response.json(App.ok(false, "Запит з іншого сайту відхилено"));
                x.status = 403;
                return x;
            }
            if (p.contains("importLogData")) return Http.Response.text(200, importLog(app, r));
            if (p.equals("/api/qrz")) return Http.Response.json(qrzApi(app, r));
            if (p.equals("/api/openurl")) { // ПК: зовнішнє посилання — у системний браузер (у вікні програми немає «Назад»); лише https і лише на самому ПК
                String u = r.param("u", "");
                boolean ok = "desk".equals(plat(app, r)) && u.startsWith("https://") && u.length() < 2000 && app.pf instanceof App.Browser && ((App.Browser) app.pf).browse(u);
                return Http.Response.json(App.ok(ok, ok ? "" : "Не вдалося відкрити браузер"));
            }
            if (p.equals("/api/remote/pin")) { // PIN віддаленого входу — лише на самому пристрої, тілом POST
                if (!r.isLocal() || !"POST".equals(r.method)) return Http.Response.json(App.ok(false, "PIN задається лише на самому пристрої")); // не з LAN: PIN відкриває вхід з інтернету
                String pin = new String(r.body, java.nio.charset.StandardCharsets.UTF_8);
                if (pin.startsWith("pin=")) try { pin = java.net.URLDecoder.decode(pin.substring(4), "UTF-8"); } catch (Exception e) { pin = ""; }
                String m = app.remote.setPin(pin);
                return Http.Response.json(App.ok(!m.startsWith("!"), m.startsWith("!") ? m.substring(1) : m));
            }
            if (p.equals("/")) { byte[] b = page(app.pf); return b == null ? Http.Response.text(404, "not found") : cached(Http.Response.bytes("text/html; charset=utf-8", b), b); } // єдиний екран для телефона, ПК, вебу й сайту (розкладка — за шириною)
            { Http.Response m = WebMore.route(app, r, p); if (m != null) return m; } // «Інструменти» і копія налаштувань
            if (App.OLD_PATHS.contains(p)) return Http.Response.redirect(p.startsWith("/api/") ? "../" : "./"); // старі адреси вебу 1.0 → головна (відносно — працює й через сайт)
            if (!p.startsWith("/api/") && !p.equals("/downAllQsl")) {
                String name = p.substring(1);
                if (name.matches("[A-Za-z0-9_.-]+")) {
                    String type = name.endsWith(".json") ? "application/json" : name.endsWith(".js") ? "application/javascript; charset=utf-8" : name.endsWith(".css") ? "text/css; charset=utf-8" : name.endsWith(".png") ? "image/png" : name.endsWith(".woff2") ? "font/woff2" : name.endsWith(".txt") ? "text/plain; charset=utf-8" : "application/octet-stream";
                    return asset(app, name, type);
                }
                return Http.Response.text(404, "not found");
            }
            if (p.equals("/api/state")) { // plat — відмінності платформ для екрана (phone / desk / web / remote); web — не на самому пристрої
                if ("1".equals(r.param("u", ""))) app.lastCmdAt = System.currentTimeMillis(); // людина торкалась екрана (Guards.idleOff)
                if ("1".equals(r.param("v", "")) && r.isLocal()) app.uiSeenAt = System.currentTimeMillis(); // 29.11: вікно програми на екрані (сповіщення ОС на ПК — лише коли сховано)
                String st = StateJson.state(app), pl = plat(app, r);
                return Http.Response.json(st.substring(0, st.lastIndexOf('}')) + ",\"plat\":\"" + pl + "\"" + (pl.equals("web") || pl.equals("remote") ? ",\"web\":true" : "") + "}");
            }
            if (p.equals("/api/spec")) return Http.Response.json(StateJson.spec(app, (long) App.num(r.param("since", "0"), 0), (int) App.num(r.param("n", "420"), 420), (int) App.num(r.param("w", "0"), 0)));
            if (p.equals("/api/bands")) return Http.Response.json(StateJson.bands(app));
            if (p.equals("/api/cmd")) return Http.Response.json(Commands.cmd(app, r));
            if (p.equals("/api/log")) return Http.Response.json(LogApi.log(app, r.param("q", ""), r.param("d", ""), r.param("cf", "0"), r.param("b", ""), r.param("m", ""), (long) App.num(r.param("id", "0"), 0)));
            if (p.equals("/api/qsomap")) return Http.Response.json(LogApi.qsoMap(app, r.param("band", ""), r.param("d", "24h")));
            if (p.equals("/api/cabrillo")) { Http.Response x = Http.Response.bytes("text/plain; charset=utf-8", app.contest.cabrillo().getBytes("UTF-8")); x.headers.put("Content-Disposition", "attachment; filename=\"" + app.contest.fileName() + "\""); return x; }
            if (p.equals("/api/atlas")) { byte[] b = app.pf.asset("countries-110m.json"); if (b == null) return Http.Response.text(404, "no atlas"); return cached(Http.Response.bytes("application/json", b), b); } // S4: контури країн зі станції (world-atlas, ISC), без CDN
            if (p.equals("/api/land")) { byte[] b = app.pf.asset("land_rough.json"); return Http.Response.json(b == null ? "[]" : new String(b, "UTF-8")); }
            if (p.equals("/api/clabels.txt")) { byte[] b = app.pf.asset("country_labels.txt"); return Http.Response.bytes("text/plain; charset=utf-8", b == null ? new byte[0] : b); }
            if (p.equals("/api/heard")) { app.pskHeard.refreshAndWait(25000); return Http.Response.json(app.pskHeard.json(r.param("band", ""), App.periodSinceMs(r.param("d", "")))); }
            if (p.equals("/api/mapclear")) { App.mapClearAt = System.currentTimeMillis(); app.set("map_clear_at", String.valueOf(App.mapClearAt)); return Http.Response.json(App.ok(true, "Карту очищено — показуються лише нові QSO і звіти")); }
            if (p.equals("/api/img") && "POST".equals(r.method)) {
                String name = r.param("name", "FT8UA.png").replaceAll("[^A-Za-z0-9_.-]", "_");
                if (!name.endsWith(".png") && !name.endsWith(".jpg")) name += ".png";
                byte[] png = body(r, 16L << 20); // аудит 20.11: не більше 16 МБ у пам'ять (було — до 2 ГБ)
                if (r.bodyFile != null) r.bodyFile.delete();
                if (png == null || png.length < 8 || !((png[1] == 'P' && png[2] == 'N' && png[3] == 'G') || ((png[0] & 0xFF) == 0xFF && (png[1] & 0xFF) == 0xD8))) return Http.Response.json(App.ok(false, "Не вдалося зберегти: немає картинки"));
                boolean sh = "1".equals(r.param("share", ""));
                String m = app.pf instanceof App.Images ? ((App.Images) app.pf).saveImage(name, png, sh) : null;
                if (m == null && app.pf instanceof App.Files) { String w = ((App.Files) app.pf).save(name, png); m = w == null ? null : "Збережено: " + w; }
                return Http.Response.json(App.ok(m != null, m == null ? "Не вдалося зберегти" : m));
            }
            if (p.equals("/api/qsl")) return Http.Response.json(app.qsl.json());
            if (p.equals("/api/qslbatch")) return Http.Response.json(app.qsl.batchJson());
            if (p.equals("/api/qsltpl")) {
                if ("POST".equals(r.method)) {
                    if (r.remote) return Http.Response.json(App.ok(false, "Шаблон вибирається на самому пристрої"));
                    String m = app.qsl.setTemplate(new String(body(r, 13L << 20), java.nio.charset.StandardCharsets.US_ASCII));
                    return Http.Response.json(App.ok(!m.startsWith("!"), m.startsWith("!") ? m.substring(1) : m));
                }
                String t = app.qsl.template();
                return Http.Response.json(new Json().obj().kv("d", t == null ? "" : t).end().toString());
            }
            if (p.equals("/api/qslbg")) return Http.Response.json(App.ok(true, app.qsl.setGen((int) App.num(r.param("k", "0"), 0), (long) App.num(r.param("s", "0"), 0))));
            if (p.equals("/api/qslmail")) return Http.Response.json(qslMail(app, r));
            if (p.equals("/api/dxcc")) return Http.Response.json(LogSum.dxcc(app));
            if (p.equals("/api/logsum")) {
                if (r.params.containsKey("ftset")) app.set("logsum_ft", "1".equals(r.param("ftset", "0")) ? "1" : "0");
                return Http.Response.json(LogSum.json(app, "1".equals(r.param("ft", "1"))));
            }
            if (p.equals("/api/day")) return Http.Response.json(LogApi.dayJson(app, r.param("d", DayStats.today())));
            if (p.equals("/api/logbands")) { Json j = new Json().obj().key("bands").arr(); for (Object[] x : app.db.query("SELECT band, MAX(CAST(freq AS REAL)) f FROM qso WHERE deleted = 0 AND band IS NOT NULL AND band <> '' GROUP BY band ORDER BY f")) j.val(App.s(x[0])); return Http.Response.json(j.end().end().toString()); }
            if (p.equals("/api/logdays")) return Http.Response.json(LogApi.logDays(app));
            if (p.equals("/api/settings")) return Http.Response.json(StateJson.settingsJson(app));
            if (p.equals("/api/opts")) return Http.Response.json(AppOpts.json(app));
            if (p.equals("/api/dev")) { // тестовий ефір: лише якщо режим розробника відкрито
                if (app.dev.unlocked()) {
                    String rec = r.param("rec", null), rep = r.param("reply", null);
                    if (rec != null) app.set("dev.rec", String.valueOf((int) App.num(rec, 0)));
                    if (rep != null) app.set("dev.reply", String.valueOf((int) App.num(rep, 0)));
                }
                String on = r.param("on", null);
                if (on == null) return Http.Response.json("{\"dev\":" + app.dev.active() + ",\"rec\":" + app.dev.recChoice() + ",\"reply\":" + app.dev.replyMode() + "}");
                if ("0".equals(on)) app.dev.stop(); else if (app.dev.unlocked()) app.dev.start();
                return Http.Response.json("{\"dev\":" + app.dev.active() + "}");
            }
            if (p.equals("/api/countries")) return Http.Response.json(StateJson.countriesJson(app, "hunt".equals(r.param("k", null))));
            if (p.equals("/api/report.zip")) {
                Http.Response x = Http.Response.bytes("application/zip", Report.zip(app, plat(app, r)));
                x.headers.put("Content-Disposition", "attachment; filename=\"" + Report.zipName() + "\"");
                return x;
            }
            if (p.equals("/api/report")) {
                Http.Response x = Http.Response.bytes("text/plain; charset=utf-8", Report.build(app, plat(app, r)));
                x.headers.put("Content-Disposition", "attachment; filename=\"" + Report.fileName() + "\"");
                return x;
            }
            if (p.equals("/api/log.adi") || p.equals("/downAllQsl")) {
                Http.Response x = Http.Response.bytes("application/octet-stream", new byte[0]);
                x.stream = new Http.Stream() { public void writeTo(java.io.OutputStream o) throws java.io.IOException { Adif.write(app.db, o, app.qso.myCall); } };
                x.headers.put("Content-Disposition", "attachment; filename=\"ft8ua_log.adi\"");
                return x;
            }
            return Http.Response.json("{\"error\":\"unknown\"}");
        } catch (Throwable e) {
            return Http.Response.json("{\"error\":" + Json.q(String.valueOf(e)) + "}");
        }
    }

    /** Платформа сторінки: phone — екран телефона, desk — вікно ПК, web — браузер у мережі, remote — через сайт. */
    static String plat(App app, Http.Request r) {
        if (r.remote) return "remote";
        if (!r.isLocal()) return "web";
        return app.pf instanceof App.DeskScreen ? "desk" : "phone";
    }

    static Http.Response asset(App app, String name, String type) {
        byte[] b = app.pf.asset(name);
        if (b == null) return Http.Response.text(404, "not found");
        return cached(Http.Response.bytes(type, b), b);
    }

    /** W1: незмінні файли екрана — ETag + «перевір перед використанням» (no-cache): повторне відкриття — 304 без тіла. */
    static Http.Response cached(Http.Response x, byte[] b) {
        x.headers.put("ETag", Http.etag(b));
        x.headers.put("Cache-Control", "no-cache");
        return x;
    }

    /** Вхід QRZ: лише на цьому пристрої (не через віддалений доступ). Пароль і ключ назовні не віддаються. */
    static String qrzApi(App app, Http.Request r) {
        if (r.remote || ("POST".equals(r.method) && !r.isLocal())) return App.ok(false, "Вхід QRZ вводиться лише на самому пристрої");
        if ("POST".equals(r.method)) {
            Map<String, String> f = new HashMap<String, String>();
            try {
                for (String kv : new String(r.body, "UTF-8").split("&")) {
                    int e = kv.indexOf('=');
                    if (e > 0) f.put(java.net.URLDecoder.decode(kv.substring(0, e), "UTF-8"), java.net.URLDecoder.decode(kv.substring(e + 1), "UTF-8"));
                }
            } catch (Exception ignored) { } // зіпсований %-код у формі — поле пропускається
            if ("off".equals(f.get("a"))) return App.ok(true, app.qrz.disconnect());
            return App.ok(true, app.qrz.setup(f.get("u"), f.get("p"), f.get("k")));
        }
        String k = app.qrz.key();
        return new Json().obj().kv("ok", true).kv("u", app.qrz.user().isEmpty() ? app.qso.myCall : app.qrz.user()).kv("hp", app.qrz.get("qrz_pass").length() > 0)
                .kv("hk", k.length() > 0).kv("kt", k.length() > 4 ? k.substring(k.length() - 4) : "").kv("st", app.qrz.summary()).end().toString();
    }

    /** Імпорт ADI з браузера (multipart, поле file1) — у фоні, прогрес і підсумок у стані, як 1.0. */
    static String importLog(App app, Http.Request r) {
        if (app.impPct >= 0 && app.impPct < 100) return "Імпорт уже триває";
        String bnd = ua.ft8ua.core.web.Multipart.boundary(r.header("Content-Type"));
        if (bnd == null) return "Помилка: немає файлу";
        java.io.File tmp = null;
        try {
            final java.io.File f = java.io.File.createTempFile("ft8ua_import", ".adi");
            tmp = f;
            long n;
            java.io.OutputStream o = new java.io.FileOutputStream(f);
            try {
                java.io.InputStream in = r.bodyFile != null ? new java.io.FileInputStream(r.bodyFile) : new java.io.ByteArrayInputStream(r.body);
                try { n = ua.ft8ua.core.web.Multipart.firstFile(in, bnd, o); } finally { in.close(); }
            } finally { o.close(); }
            if (n <= 0) { f.delete(); return "Помилка: порожній або обірваний файл"; }
            tmp = null; // далі файлом володіє імпорт
            runImport(app, f, false);
            return "Імпорт розпочато — триває у фоні, підсумок з'явиться тут";
        } catch (java.io.IOException e) { return "Помилка: " + e.getMessage(); }
        finally { if (tmp != null) tmp.delete(); } // помилка читання — тимчасовий файл не накопичується
    }

    static void runImport(App app, final java.io.File f, final boolean restore) {
            app.impPct = 0;
            app.impMsg = "";
            app.impStop = false;
            Bg.start(new Runnable() {
                public void run() {
                    long from = app.maxQsoId();
                    final long impAt = app.cycle.now();
                    try {
                        AdiImport.Result res = new AdiImport(app.db, app.store, app.qso.myCall, impAt).run(f, new AdiImport.Progress() { public void pct(int p) { if (app.impStop) throw new App.ImpStopped(); app.impPct = Math.min(99, p); } });
                        long to = app.maxQsoId();
                        if (to > from) { app.set("imp.from", String.valueOf(from)); app.set("imp.to", String.valueOf(to)); app.set("imp.at", String.valueOf(System.currentTimeMillis())); app.set("imp.live", liveIds(app, from, to, impAt)); }
                        app.qsoSeq++; app.worked.refresh(true);
                        app.impMsg = (restore ? "Журнал відновлено з автокопії: " : "Імпорт завершено: ") + res;
                        if (restore) { app.lgMissing = 0; app.logGuard.backupSoon(); }
                        Report.ev(app.impMsg);
                    } catch (App.ImpStopped e) { // 1.0 «Скасувати» під час імпорту: уже додане можна прибрати «Скасувати останній імпорт»
                        long to = app.maxQsoId();
                        if (to > from) { app.set("imp.from", String.valueOf(from)); app.set("imp.to", String.valueOf(to)); app.set("imp.at", String.valueOf(System.currentTimeMillis())); app.set("imp.live", liveIds(app, from, to, impAt)); }
                        app.qsoSeq++; app.worked.refresh(true);
                        app.impMsg = "Імпорт зупинено: додано " + (to - from) + " QSO" + (to > from ? " (прибрати їх — «Скасувати останній імпорт»)" : "");
                        Report.ev(app.impMsg);
                    } catch (Throwable e) {
                        app.impMsg = "Помилка: " + e;
                    } finally { app.impPct = 100; f.delete(); }
                }
            }, "ft8ua-import");
    }

    /** Д5: QSO, записані автоматом під час імпорту (у діапазоні id імпорту, але з іншим часом запису) — «Скасувати імпорт» їх не чіпає. */
    static String liveIds(App app, long from, long to, long impAt) {
        StringBuilder b = new StringBuilder();
        for (Object[] r : app.db.query("SELECT id FROM qso WHERE id > ? AND id <= ? AND updated_at <> ?", from, to, impAt)) b.append(b.length() > 0 ? "," : "").append(((Number) r[0]).longValue());
        return b.toString();
    }
}
