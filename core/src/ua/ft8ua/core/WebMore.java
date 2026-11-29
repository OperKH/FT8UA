package ua.ft8ua.core;

import java.text.SimpleDateFormat;
import java.util.*;

import ua.ft8ua.core.web.Http;

/**
 * Сторінки «Інструменти» вебу 1.0 (/more та інші) — власний код 2.0 на даних 2.0, вигляд 1.0 WebUi.
 * SWL (декодовані повідомлення, QSO інших станцій) не робимо: його замінює відправка прийнятого на PSK Reporter.
 * Адреси відносні — працюють і через сайт (/d/<пристрій>/…).
 */
final class WebMore {
    private WebMore() { }

    static Http.Response route(App app, Http.Request r, String p) {
        String q = p.toLowerCase(Locale.ROOT);
        try {
            if (q.equals("/more")) return html(app, home());
            if (q.equals("/qsltable")) return "1".equals(r.param("export", "")) ? adi(app, r) : html(app, exportPage(r));
            if (q.equals("/importlog")) return html(app, importPage());
            if (q.equals("/qsologs")) return "adi".equals(r.param("exportFile", "")) ? adi(app, r) : html(app, qsoLogs(app, r));
            if (q.equals("/showqslcallsigns")) return html(app, calls(app, r));
            if (q.equals("/getcallsignqth")) return html(app, qth(app, r));
            if (q.equals("/followcallsigns")) return html(app, follows(app, r));
            if (q.equals("/config")) return html(app, config(app));
            if (q.equals("/settingscopy")) return html(app, settingsPage(r));
            if (q.equals("/debug")) return html(app, debug(app));
            if (q.equals("/newmessage")) return html(app, newMessages(app));
            if (q.equals("/callsigngrid")) return html(app, callGrid(app, r));
            if (q.equals("/showhash")) return html(app, hashes(app));
            if (q.equals("/alltable")) return html(app, tables(app, r));
            Http.Response s = settingsCopy(app, r, p);
            if (s != null) return s;
        } catch (Throwable e) {
            return html(app, "<p>Помилка: " + e(String.valueOf(e)) + "</p>");
        }
        return null;
    }

    // ------------------------------------------------------------------ копія налаштувань (без паролів, ключів і віддаленого доступу), зупинка імпорту
    static Http.Response settingsCopy(App app, Http.Request r, String p) {
        if (p.equals("/api/settings.json")) { // 1.0: резервна копія налаштувань (без паролів, ключів і віддаленого доступу)
            Json j = new Json().obj().kv("app", "FT8UA").kv("ver", App.VERSION);
            j.key("s").obj();
            boolean light = "1".equals(r.param("light", "")); // для Опцій вебу: великі значення (зображення шаблону) — лише «є»
            for (Object[] o : app.db.query("SELECT key, value FROM settings ORDER BY key")) { String k = s(o[0]); if (!keep(k)) continue; String v = s(o[1]); j.kv(k, light && v.length() > 2000 ? "1" : v); }
            j.end();
            Http.Response x = Http.Response.json(j.end().toString());
            if (!light) x.headers.put("Content-Disposition", "attachment; filename=\"ft8ua_settings.json\"");
            return x;
        }
        if (p.equals("/api/settings-restore") && "POST".equals(r.method)) {
            if (r.remote) return Http.Response.json(App.ok(false, "Відновлення налаштувань — лише на самому пристрої або в домашній мережі"));
            String body = new String(WebApi.body(r, 32L << 20), java.nio.charset.StandardCharsets.UTF_8); // великий qsl_tpl — тіло у файлі
            int n = 0, skip = 0;
            boolean local = r.isLocal();
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("\"([a-z0-9_.]{1,40})\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"").matcher(body);
            int si = body.indexOf("\"s\"");
            while (m.find()) {
                if (si >= 0 && m.start() < si) continue;
                String k = m.group(1);
                if (!keep(k) || (!local && !lanOk(k))) { if (keep(k)) skip++; continue; } // Н1: з мережі — лише те, що мережа й так може змінити (як set, К2)
                app.set(k, unq(m.group(2)));
                n++;
            }
            if (n <= 0) return Http.Response.json(App.ok(false, "У файлі немає налаштувань FT8UA"));
            final App fa = app;
            boolean busy = app.station.transmitting() || app.qso.haveTarget(); // Н1: не перезапускати посеред передачі чи QSO
            boolean can = app.pf instanceof App.Devices && !busy;
            if (can) { Thread t = new Thread(new Runnable() { public void run() { try { Thread.sleep(800); } catch (InterruptedException ignored) { } ((App.Devices) fa.pf).restart(); } }, "restart"); t.setDaemon(false); t.start(); } // свідомо поза Bg: не daemon і переживає close() — перезапуск після нього
            return Http.Response.json(App.ok(true, "Налаштування відновлено (" + n + ")" + (skip > 0 ? ", пропущено з мережі " + skip + " (позивний, QRZ, службові — лише на самому пристрої)" : "") + ". " + (can ? "Програма перезапускається…" : busy ? "Перезапустіть програму після QSO." : "Перезапустіть програму.")));
        }
        if (p.equals("/api/impstop")) { app.impStop = true; return Http.Response.json(App.ok(true, "Зупиняю імпорт…")); }
        return null;
    }


    /** У копію налаштувань не потрапляють паролі, ключі, віддалений доступ і службові мітки. */
    static String unq(String v) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < v.length(); i++) {
            char c = v.charAt(i);
            if (c != '\\' || i + 1 >= v.length()) { b.append(c); continue; }
            char n = v.charAt(++i);
            if (n == 'n') b.append('\n'); else if (n == 't') b.append('\t'); else if (n == 'r') b.append('\r');
            else if (n == 'u' && i + 4 < v.length()) { try { b.append((char) Integer.parseInt(v.substring(i + 1, i + 5), 16)); i += 4; } catch (NumberFormatException e) { b.append(n); } } // зіпсована послідовність u+4 hex — не обривати відновлення на півдорозі
            else b.append(n);
        }
        return b.toString();
    }

    /** Н1: ключі, які відновлення з локальної мережі може записати, — ті, що мережа й так змінює командою set (білий список К2 + таблиця опцій). Без owner_call, my.call, qrz_*, inst_id. */
    static final java.util.Set<String> LAN_KEYS = new java.util.HashSet<String>(java.util.Arrays.asList("my.grid", "cqmod", "noreply", "after_qso", "filter.cont", "filter.prefixes",
            "filter.dxcc", "hunt.prefixes", "hunt.dxcc", "contest.name", "contest.cat", "contest.loc", "contest.title", "desk.civ", "desk.baud", "desk.in", "desk.out"));
    static boolean lanOk(String k) {
        if (AppOpts.PSET.contains(k) || LAN_KEYS.contains(k)) return true;
        for (AppOpts.Opt o : AppOpts.OPTS.values()) if (o.store.equals(k)) return true;
        return false;
    }

    static boolean keep(String k) { return !(Report.secret(k) || k.startsWith("remote") || k.startsWith("imp.") || k.startsWith("dev.") || k.equals("lan")); }

    // ------------------------------------------------------------------ оформлення (як 1.0 WebUi)
    static String e(String s) { return Html.esc(s); }


    static String s(Object o) { return o == null ? "" : String.valueOf(o); }

    static Http.Response html(App app, String body) {
        boolean pole;
        pole = "1".equals(app.setting("theme", "0"));
        String bg = pole ? "#FAFAF7" : "#121212", card = pole ? "#FFFFFF" : "#1C1C1E", alt = pole ? "#F4F4F0" : "#18181A",
                line = pole ? "#D6D6D0" : "#333336", ac = pole ? "#B35F00" : "#F2B93B", on = pole ? "#FFFFFF" : "#1A1400",
                tx = pole ? "#111111" : "#ECECEC", mut = pole ? "#5A5A5A" : "#A6A6A6", head = pole ? "#F2F2EE" : "#1C1C1E";
        String css = "<style>:root{--bg:" + bg + ";--card:" + card + ";--alt:" + alt + ";--line:" + line + ";--ac:" + ac + ";--on:" + on + ";--tx:" + tx + ";--mut:" + mut + ";--head:" + head + "}\n"
                + "*{box-sizing:border-box}html,body{margin:0;background:var(--bg);color:var(--tx);font-family:Roboto,'Segoe UI',Arial,sans-serif;font-size:14px;line-height:1.4}body{padding:0 0 32px}\n"
                + ".uabar{position:sticky;top:0;z-index:9;display:flex;align-items:center;gap:12px;padding:10px 16px;background:var(--head);border-bottom:2px solid var(--ac)}\n"
                + ".uabrand{font-weight:900;font-size:20px;letter-spacing:1px;color:var(--ac)!important}.uabrand:before{content:'';display:inline-block;width:14px;height:14px;margin-right:8px;background:var(--ac);transform:rotate(45deg) translateY(-2px)}\n"
                + ".uahome{margin-left:auto;padding:6px 12px;border:1.5px solid var(--ac);border-radius:10px;font-weight:700;font-size:13px}.uamain{max-width:1100px;margin:0 auto;padding:16px}\n"
                + "a,a:link,a:visited{color:var(--ac);text-decoration:none}a:hover{text-decoration:underline}\n"
                + "table{background:var(--card);border-collapse:collapse;margin:6px 0;max-width:100%;width:100%}tr:nth-child(even) td{background:var(--alt)}\n"
                + "td,th{color:var(--tx);font-size:13px;padding:6px 9px;border:1px solid var(--line);text-align:left;vertical-align:top}th{background:var(--head);color:var(--ac);font-weight:700}\n"
                + ".tw{overflow-x:auto}h1{font-size:20px;margin:6px 4px 12px;color:var(--ac)}p.mut,.mut{color:var(--mut)}\n"
                + "form.f{display:flex;flex-wrap:wrap;gap:8px;align-items:flex-end;background:var(--card);border:1px solid var(--line);border-radius:14px;padding:12px;margin:0 0 12px}\n"
                + "form.f label{display:flex;flex-direction:column;gap:4px;font-size:12px;color:var(--mut)}\n"
                + "input,select,textarea,button{background:var(--alt);color:var(--tx);border:1.5px solid var(--line);border-radius:10px;padding:7px 10px;font:inherit}\n"
                + "input:focus,select:focus{outline:none;border-color:var(--ac)}input[type=submit],button,.btn{background:var(--ac);color:var(--on)!important;border:1.5px solid var(--ac);font-weight:800;cursor:pointer;border-radius:10px;padding:7px 12px;display:inline-block}\n"
                + ".btn2{border:1.5px solid var(--ac);border-radius:10px;padding:6px 12px;font-weight:700;display:inline-block}\n"
                + ".pg{display:flex;gap:12px;align-items:center;margin:10px 0;flex-wrap:wrap}.ok{color:#3FB950;font-weight:700}.no{color:#FF6B5B}\n"
                + "h2.uah{margin:22px 4px 8px;font-size:13px;letter-spacing:1.5px;text-transform:uppercase;color:var(--mut)}\n"
                + ".uagrid{display:grid;grid-template-columns:repeat(auto-fill,minmax(260px,1fr));gap:10px}\n"
                + "a.uacard{display:block;padding:14px 16px;background:var(--card);border:1px solid var(--line);border-radius:14px;color:var(--tx)!important}a.uacard:hover{border-color:var(--ac);text-decoration:none}\n"
                + "a.uacard b{display:block;font-size:16px;color:var(--tx)}a.uacard span{display:block;margin-top:4px;font-size:12.5px;color:var(--mut)}\n"
                + "a.uacard.main{background:var(--ac);border-color:var(--ac)}a.uacard.main b,a.uacard.main span{color:var(--on)}\n"
                + ".bar{height:10px;background:var(--alt);border-radius:5px;overflow:hidden;margin:10px 0}.bar i{display:block;height:100%;width:0;background:var(--ac)}\n"
                + ".uafoot{margin-top:28px;text-align:center;color:var(--mut);font-size:12px}</style>\n";
        String page = "<!DOCTYPE html><html lang=\"uk\"><head><meta charset=\"UTF-8\"><title>FT8UA</title><meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0\">\n" + css + "</head><body>\n"
                + "<div class=\"uabar\"><a class=\"uabrand\" href=\"./\">FT8UA</a><a class=\"uahome\" href=\"more\">Інструменти</a><a class=\"uahome\" style=\"margin-left:8px\" href=\"./\">До програми</a></div>\n"
                + "<div class=\"uamain\">\n" + body + "\n<div class=\"uafoot\">FT8UA · Громадська організація «Оператори аматорських радіостанцій України» · Радіоаматори для радіоаматорів</div></div></body></html>";
        Http.Response x = Http.Response.text(200, page);
        x.type = "text/html; charset=utf-8";
        return x;
    }

    static void card(StringBuilder sb, String href, String title, String sub, boolean main) {
        sb.append(Html.t("<a class=\"uacard{}\" href=\"{}\"><b>{}</b><span>{}</span></a>\n", Html.raw(main ? " main" : ""), href, title, sub));
    }

    static String home() {
        StringBuilder sb = new StringBuilder();
        sb.append("<h2 class=\"uah\">Журнал</h2><div class=\"uagrid\">\n");
        card(sb, "QSLTable", "Експорт журналу", "ADI-файл: резервна копія, LoTW, QRZ, eQSL, Clublog", true);
        card(sb, "ImportLog", "Імпорт журналу", "ADI з JTDX, WSJT-X, LoTW, Log32, N1MM", false);
        card(sb, "QSOLogs", "Пошук у журналі", "Усі QSO, фільтр за позивним, датою, діапазоном", false);
        card(sb, "showQSLCallsigns", "Позивні QSO", "З ким був зв'язок і підтвердження", false);
        sb.append("</div><h2 class=\"uah\">Ефір</h2><div class=\"uagrid\">\n");
        card(sb, "getCallsignQTH", "QTH позивного", "Локатор і країна за позивним", false);
        card(sb, "followCallsigns", "Відстежувані позивні", "Список і видалення", false);
        sb.append("</div><h2 class=\"uah\">Службове</h2><div class=\"uagrid\">\n");
        card(sb, "config", "Налаштування", "Поточні параметри програми", false);
        card(sb, "settingsCopy", "Копія налаштувань", "Зберегти у файл і відновити (без паролів і ключів)", false);
        card(sb, "debug", "Стан роботи", "Діагностика прийому й передачі", false);
        card(sb, "newMessage", "Розібрані повідомлення", "Останні декодування по полях", false);
        card(sb, "callsignGrid", "Позивні й локатори", "Таблиця відповідності", false);
        card(sb, "showHash", "Хеші позивних", "Для скорочених позивних <...>", false);
        card(sb, "allTable", "Таблиці бази даних", "Перегляд усіх таблиць", false);
        sb.append("</div>\n");
        return sb.toString();
    }


    // ------------------------------------------------------------------ журнал: умови вибірки
    static String d8(String v) { // 2026-11-10 або 20261110 → 20261110
        String x = v == null ? "" : v.replace("-", "").trim();
        return x.matches("\\d{8}") ? x : "";
    }

    static String dIso(String d8) { return d8.length() == 8 ? d8.substring(0, 4) + "-" + d8.substring(4, 6) + "-" + d8.substring(6) : ""; }

    /** Умова WHERE і параметри з полів фільтра (callsign, start_date, end_date, QSL, Imported, band, mode). */
    static String where(Http.Request r, List<Object> a) {
        String w = " WHERE deleted = 0";
        String cs = r.param("callsign", "").trim().toUpperCase(Locale.ROOT);
        if (!cs.isEmpty()) { w += " AND call LIKE ?"; a.add("%" + cs + "%"); }
        String from = d8(r.param("start_date", r.param("from", ""))), to = d8(r.param("end_date", r.param("to", "")));
        if (!from.isEmpty()) { w += " AND qso_date >= ?"; a.add(from); }
        if (!to.isEmpty()) { w += " AND qso_date <= ?"; a.add(to); }
        String qsl = r.param("QSL", "");
        if (qsl.equals("1")) w += " AND (qsl_rcvd <> 0 OR lotw_rcvd <> 0)";
        if (qsl.equals("0")) w += " AND qsl_rcvd = 0 AND lotw_rcvd = 0";
        String imp = r.param("Imported", "");
        if (imp.equals("1")) w += " AND lotw_import <> 0";
        if (imp.equals("0")) w += " AND lotw_import = 0";
        String band = r.param("band", "").trim();
        if (!band.isEmpty()) { w += " AND band = ?"; a.add(band); }
        String mode = r.param("mode", "").trim().toUpperCase(Locale.ROOT);
        if (!mode.isEmpty()) { w += " AND upper(mode) = ?"; a.add(mode); }
        return w;
    }

    static Http.Response adi(final App app, Http.Request r) {
        final List<Object> a = new ArrayList<Object>();
        final String w = where(r, a);
        Http.Response x = Http.Response.bytes("application/octet-stream", new byte[0]);
        x.stream = new Http.Stream() { public void writeTo(java.io.OutputStream o) throws java.io.IOException { Adif.write(app.db, o, app.qso.myCall, w, a.toArray()); } };
        x.headers.put("Content-Disposition", "attachment; filename=\"ft8ua_log" + (a.isEmpty() && w.equals(" WHERE deleted = 0") ? "" : "_filtered") + ".adi\"");
        return x;
    }

    static String sel(String name, String cur, String[][] o) {
        StringBuilder b = new StringBuilder(Html.t("<select name=\"{}\">", name));
        for (String[] x : o) b.append(Html.t("<option value=\"{}\"{}>{}</option>", x[0], Html.raw(x[0].equals(cur) ? " selected" : ""), x[1]));
        return b.append("</select>").toString();
    }

    static String exportPage(Http.Request r) {
        StringBuilder b = new StringBuilder("<h1>Експорт журналу</h1><p class=\"mut\">ADI-файл для резервної копії, LoTW, QRZ, eQSL, Clublog. Без дат — увесь журнал.</p>");
        b.append("<form class=\"f\" action=\"QSLTable\" method=\"get\"><input type=\"hidden\" name=\"export\" value=\"1\">")
                .append("<label>Від<input type=\"date\" name=\"from\"></label><label>До<input type=\"date\" name=\"to\"></label>")
                .append("<label>Підтвердження").append(sel("QSL", "", new String[][]{{"", "Усі QSO"}, {"0", "Непідтверджені"}, {"1", "Підтверджені"}})).append("</label>")
                .append("<input type=\"submit\" value=\"Завантажити ADI\"></form>")
                .append("<p><a class=\"btn2\" href=\"downAllQsl\">Увесь журнал одним файлом</a></p>");
        return b.toString();
    }

    /** Копія налаштувань: файл без паролів, ключів, віддаленого доступу; відновлення — лише на самому пристрої або в домашній мережі. */
    static String settingsPage(Http.Request r) {
        return "<h1>Копія налаштувань</h1><p class=\"mut\">Позивний, локатор, трансивер, звук, автопілот, QSL — усе, крім паролів, ключів API і віддаленого доступу.</p>"
                + "<p><a class=\"btn2\" href=\"api/settings.json\">Зберегти у файл</a></p>"
                + (r.remote ? "<p class=\"mut\">Відновлення — лише на самому пристрої або в домашній мережі.</p>"
                : "<h2>Відновити з файлу</h2><form class=\"f\" onsubmit=\"return go()\"><input type=\"file\" id=\"sf\" accept=\".json\"><input type=\"submit\" value=\"Відновити\"></form><p id=\"st\" class=\"mut\"></p>"
                + "<script>function go(){var f=document.getElementById('sf').files[0];if(!f)return false;var rd=new FileReader();rd.onload=function(){"
                + "if(!confirm('Замінити налаштування програми налаштуваннями з файлу? Програма перезапуститься.'))return;var x=new XMLHttpRequest();x.open('POST','api/settings-restore',true);"
                + "x.onload=function(){var t=x.responseText;try{t=JSON.parse(t).msg||t}catch(e){}document.getElementById('st').textContent=t};x.send(rd.result)};rd.readAsText(f);return false}</script>");
    }

    static String importPage() {
        return "<h1>Імпорт журналу</h1><p class=\"mut\">Файл ADI з QRZ, LoTW, JTDX, WSJT-X, Log32, N1MM. Записи, які вже є в журналі, не дублюються. Після імпорту в «Ефірі» видно, з ким ви вже працювали.</p>"
                + "<form class=\"f\" id=\"fi\" onsubmit=\"return go()\"><input type=\"file\" id=\"file1\" accept=\".adi,.adif,.txt\"><input type=\"submit\" value=\"Імпортувати\"></form>"
                + "<div class=\"bar\"><i id=\"pb\"></i></div><p id=\"st\" class=\"mut\"></p><p id=\"cx\" style=\"display:none\"><button onclick=\"var x=new XMLHttpRequest();x.open('POST','api/impstop',true);x.send()\">Скасувати імпорт</button></p><p><a class=\"btn2\" href=\"QSOLogs\">Пошук у журналі</a></p>"
                + "<script>function go(){var f=document.getElementById('file1').files[0];if(!f){st('Оберіть файл');return false}var fd=new FormData();fd.append('file1',f);var x=new XMLHttpRequest();"
                + "x.open('POST','importLogData',true);x.upload.onprogress=function(e){if(e.lengthComputable)st('Надсилаю файл… '+Math.round(e.loaded*100/e.total)+' %')};"
                + "x.onload=function(){st(x.responseText);poll()};x.send(fd);return false}"
                + "function st(t){document.getElementById('st').textContent=t}"
                + "function poll(){var x=new XMLHttpRequest();x.open('GET','api/state',true);x.onload=function(){try{var s=JSON.parse(x.responseText);var p=s.impPct;if(p>=0)document.getElementById('pb').style.width=Math.min(100,p)+'%';"
                + "document.getElementById('cx').style.display=p>=0&&p<100?'block':'none';if(s.impMsg)st(s.impMsg);else if(p>=0&&p<100)st('Імпорт… '+p+' %');if(p>=0&&p<100)setTimeout(poll,700)}catch(e){}};x.send()}poll()</script>";
    }

    static String qsoLogs(App app, Http.Request r) {
        List<Object> a = new ArrayList<Object>();
        String w = where(r, a);
        int pageSize = (int) App.num(r.param("pageSize", "100"), 100);
        if (pageSize != 50 && pageSize != 100 && pageSize != 200 && pageSize != 500) pageSize = 100;
        long total = WebMore.n(app.db.query("SELECT COUNT(*) FROM qso" + w, a.toArray()));
        int pages = (int) Math.max(1, (total + pageSize - 1) / pageSize);
        int page = (int) Math.max(1, Math.min(pages, App.num(r.param("page", "1"), 1)));
        String cs = r.param("callsign", ""), from = dIso(d8(r.param("start_date", ""))), to = dIso(d8(r.param("end_date", "")));
        String qsl = r.param("QSL", ""), imp = r.param("Imported", ""), band = r.param("band", ""), mode = r.param("mode", "");
        StringBuilder b = new StringBuilder("<h1>Пошук у журналі</h1>");
        b.append("<form class=\"f\" action=\"QSOLogs\" method=\"get\">")
                .append(Html.t("<label>Позивний<input name=\"callsign\" value=\"{}\" placeholder=\"UT0XXX\" style=\"text-transform:uppercase\"></label>", cs))
                .append(Html.t("<label>Від<input type=\"date\" name=\"start_date\" value=\"{}\"></label>", from))
                .append(Html.t("<label>До<input type=\"date\" name=\"end_date\" value=\"{}\"></label>", to))
                .append("<label>Підтвердження").append(sel("QSL", qsl, new String[][]{{"", "Усі"}, {"1", "Підтверджені"}, {"0", "Непідтверджені"}})).append("</label>")
                .append("<label>Звідки").append(sel("Imported", imp, new String[][]{{"", "Усі"}, {"0", "Проведені в програмі"}, {"1", "Імпортовані з LoTW"}})).append("</label>")
                .append("<label>Діапазон").append(sel("band", band, bands(app))).append("</label>")
                .append("<label>Вид").append(sel("mode", mode, new String[][]{{"", "FT8 і FT4"}, {"FT8", "FT8"}, {"FT4", "FT4"}})).append("</label>")
                .append("<label>На сторінці").append(sel("pageSize", String.valueOf(pageSize), new String[][]{{"50", "50"}, {"100", "100"}, {"200", "200"}, {"500", "500"}})).append("</label>")
                .append("<input type=\"submit\" value=\"Шукати\"></form>");
        Html.Raw qs = Html.raw(Html.t("callsign={}&start_date={}&end_date={}&QSL={}&Imported={}&band={}&mode={}",
                Html.url(cs), Html.url(from), Html.url(to), Html.url(qsl), Html.url(imp), Html.url(band), Html.url(mode)));
        b.append(Html.t("<div class=\"pg\"><b>Знайдено: {}</b>{}</div>", total,
                Html.raw(total > 0 ? Html.t(" <a class=\"btn2\" href=\"QSOLogs?{}&exportFile=adi\">Завантажити знайдене (ADI)</a>", qs) : "")));
        List<Object> a2 = new ArrayList<Object>(a);
        a2.add(pageSize);
        a2.add((page - 1) * pageSize);
        List<Object[]> rows = app.db.query("SELECT id, qso_date, time_on, call, grid, band, freq, mode, rst_sent, rst_rcvd, qsl_rcvd, lotw_rcvd, comment, lotw_import FROM qso" + w
                + " ORDER BY qso_date DESC, time_on DESC LIMIT ? OFFSET ?", a2.toArray());
        b.append("<div class=\"tw\"><table><tr><th>№</th><th>Дата</th><th>UTC</th><th>Позивний</th><th>Країна</th><th>Локатор</th><th>Діапазон</th><th>Частота</th><th>Вид</th><th>RST ↑</th><th>RST ↓</th><th>Підтвердження</th><th>Коментар</th></tr>");
        int i = (page - 1) * pageSize;
        Cty cty = app.cty();
        for (Object[] o : rows) {
            String call = s(o[3]), cn = cty.country(call, false);
            boolean conf = WebMore.i(o[10]) != 0 || WebMore.i(o[11]) != 0;
            Html.Raw st = Html.raw((conf ? "<span class=\"ok\">" + (WebMore.i(o[11]) != 0 ? "LoTW" : "QSL") + "</span>" : "<span class=\"mut\">—</span>")
                    + (WebMore.i(o[13]) != 0 ? " <span class=\"mut\">(імпорт LoTW)</span>" : ""));
            b.append(Html.t("<tr><td>{}</td><td>{}</td><td>{}</td><td><a href=\"QSOLogs?pageSize={}&callsign={}\"><b>{}</b></a></td><td>{}</td><td>{}</td><td>{}</td><td>{}</td><td>{}</td><td>{}</td><td>{}</td><td>{}</td><td>{}</td></tr>",
                    ++i, dIso(s(o[1])), t6(s(o[2])), pageSize, Html.url(call), call, (cn.isEmpty() ? "" : cty.flag(cn) + " ") + cn, s(o[4]), s(o[5]), s(o[6]),
                    s(o[7]).isEmpty() ? "FT8" : s(o[7]), s(o[8]), s(o[9]), st, s(o[12])));
        }
        b.append("</table></div>");
        if (pages > 1) {
            String base = Html.t("QSOLogs?{}&pageSize={}&page=", qs, pageSize);
            b.append("<div class=\"pg\">").append(page > 1 ? Html.t("<a href=\"{}1\">|&lt;</a><a href=\"{}{}\">&lt;&lt;</a>", Html.raw(base), Html.raw(base), page - 1) : "")
                    .append(Html.t("<span>Сторінка {} з {}</span>", page, pages))
                    .append(page < pages ? Html.t("<a href=\"{}{}\">&gt;&gt;</a><a href=\"{}{}\">&gt;|</a>", Html.raw(base), page + 1, Html.raw(base), pages) : "").append("</div>");
        }
        return b.toString();
    }

    static String[][] bands(App app) {
        List<String[]> l = new ArrayList<String[]>();
        l.add(new String[]{"", "Усі"});
        for (Object[] o : app.db.query("SELECT band, MAX(CAST(freq AS REAL)) f FROM qso WHERE deleted = 0 AND band IS NOT NULL AND band <> '' GROUP BY band ORDER BY f")) l.add(new String[]{s(o[0]), s(o[0])});
        return l.toArray(new String[0][]);
    }

    static String t6(String t) { return t.length() >= 6 ? t.substring(0, 2) + ":" + t.substring(2, 4) + ":" + t.substring(4, 6) : t.length() == 4 ? t.substring(0, 2) + ":" + t.substring(2) : t; }

    static long n(List<Object[]> l) { return l.isEmpty() || l.get(0)[0] == null ? 0 : ((Number) l.get(0)[0]).longValue(); }

    static int i(Object o) { return o instanceof Number ? ((Number) o).intValue() : 0; }

    static String calls(App app, Http.Request r) {
        String f = r.param("callsign", "").trim().toUpperCase(Locale.ROOT);
        List<Object> a = new ArrayList<Object>();
        String w = " WHERE deleted = 0";
        if (!f.isEmpty()) { w += " AND call LIKE ?"; a.add("%" + f + "%"); }
        List<Object[]> rows = app.db.query("SELECT call, COUNT(*), MAX(qso_date || time_on), MAX(CASE WHEN qsl_rcvd <> 0 OR lotw_rcvd <> 0 THEN 1 ELSE 0 END), GROUP_CONCAT(DISTINCT band), MAX(grid) FROM qso" + w
                + " GROUP BY call ORDER BY MAX(qso_date || time_on) DESC LIMIT 2000", a.toArray());
        StringBuilder b = new StringBuilder(Html.t("<h1>Позивні QSO</h1><form class=\"f\" action=\"showQSLCallsigns\"><label>Позивний<input name=\"callsign\" value=\"{}\"></label><input type=\"submit\" value=\"Шукати\"></form>", f));
        b.append(Html.t("<p class=\"mut\">Позивних: {}{}</p>", rows.size(), rows.size() >= 2000 ? " (показано перші 2000)" : ""));
        b.append("<div class=\"tw\"><table><tr><th>Позивний</th><th>Країна</th><th>Локатор</th><th>QSO</th><th>Діапазони</th><th>Останнє QSO</th><th>Підтверджено</th></tr>");
        Cty cty = app.cty();
        for (Object[] o : rows) {
            String call = s(o[0]), cn = cty.country(call, false), last = s(o[2]);
            b.append(Html.t("<tr><td><a href=\"QSOLogs?callsign={}\"><b>{}</b></a></td><td>{}</td><td>{}</td><td>{}</td><td>{}</td><td>{}</td><td>{}</td></tr>",
                    Html.url(call), call, (cn.isEmpty() ? "" : cty.flag(cn) + " ") + cn, s(o[5]), s(o[1]), s(o[4]).replace(",", ", "),
                    last.length() >= 12 ? dIso(last.substring(0, 8)) + " " + t6(last.substring(8)) : last,
                    Html.raw(i(o[3]) != 0 ? "<span class=\"ok\">так</span>" : "<span class=\"mut\">ні</span>")));
        }
        return b.append("</table></div>").toString();
    }

    static String qth(App app, Http.Request r) {
        String cs = r.param("callsign", "").trim().toUpperCase(Locale.ROOT);
        StringBuilder b = new StringBuilder(Html.t("<h1>QTH позивного</h1><form class=\"f\" action=\"getCallsignQTH\"><label>Позивний<input name=\"callsign\" value=\"{}\" placeholder=\"UT0XXX\" autofocus></label><input type=\"submit\" value=\"Знайти\"></form>", cs));
        if (cs.length() < 3) return b.toString();
        Cty.Info ci = app.cty().find(cs);
        String cn = app.cty().country(cs, false);
        List<Object[]> g = app.db.query("SELECT grid, updated_at FROM call_grid WHERE call = ?", cs);
        String grid = g.isEmpty() ? "" : s(g.get(0)[0]);
        if (grid.isEmpty()) { List<Object[]> q = app.db.query("SELECT grid FROM qso WHERE call = ? AND grid IS NOT NULL AND grid <> '' AND deleted = 0 ORDER BY qso_date DESC LIMIT 1", cs); if (!q.isEmpty()) grid = s(q.get(0)[0]); }
        b.append("<table>");
        row(b, "Позивний", Html.raw(Html.t("<b>{}</b>", cs)));
        row(b, "Країна", (cn.isEmpty() ? "" : app.cty().flag(cn) + " ") + (cn.isEmpty() ? "невідома" : cn) + (ci == null ? "" : " · DXCC " + ci.dxcc));
        if (ci != null) { row(b, "Континент", ci.cont); row(b, "Зона CQ / ITU", ci.cq + " / " + ci.itu); }
        row(b, "Локатор", Html.raw(grid.isEmpty() ? "<span class=\"mut\">не чули</span>" : Html.t("{}{}", grid,
                Html.raw(g.isEmpty() ? "" : Html.t(" <span class=\"mut\">(з ефіру {})</span>", new SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.ROOT).format(new Date(WebMore.lng(g.get(0)[1]))))))));
        double[] me = Locator.isGrid(app.qso.myGrid) ? Locator.center(app.qso.myGrid) : null;
        double[] to = grid.length() >= 4 && Locator.isGrid4(grid.substring(0, 4)) ? Locator.center(grid) : ci != null ? new double[]{ci.lat, -ci.lon} : null;
        if (me != null && to != null) {
            row(b, "Відстань", Html.raw(Html.t("{} км{}", Math.round(PskHeard.km(me[0], me[1], to[0], to[1])), Html.raw(grid.isEmpty() ? " <span class=\"mut\">(до центру країни)</span>" : ""))));
            row(b, "Азимут", Math.round(az(me[0], me[1], to[0], to[1])) + "°");
        }
        long n = n(app.db.query("SELECT COUNT(*) FROM qso WHERE call = ? AND deleted = 0", cs));
        row(b, "QSO у журналі", Html.raw(n > 0 ? Html.t("<a href=\"QSOLogs?callsign={}\">{}</a>", Html.url(cs), n) : "0"));
        row(b, "QRZ.com", Html.raw(Html.t("<a target=\"_blank\" href=\"https://www.qrz.com/db/{}\">відкрити</a>", Html.url(cs))));
        return b.append("</table>").toString();
    }

    static long lng(Object o) { return o instanceof Number ? ((Number) o).longValue() : 0; }

    static double az(double la1, double lo1, double la2, double lo2) {
        double f1 = Math.toRadians(la1), f2 = Math.toRadians(la2), dl = Math.toRadians(lo2 - lo1);
        double y = Math.sin(dl) * Math.cos(f2), x = Math.cos(f1) * Math.sin(f2) - Math.sin(f1) * Math.cos(f2) * Math.cos(dl);
        return (Math.toDegrees(Math.atan2(y, x)) + 360) % 360;
    }

    /** Рядок «назва — значення»: значення екранується (готовий HTML — лише через {@link Html#raw}). */
    static void row(StringBuilder b, String k, Object v) { b.append(Html.t("<tr><th style=\"width:180px\">{}</th><td>{}</td></tr>", k, v)); }

    static String follows(App app, Http.Request r) {
        String add = r.param("add", "").trim(), del = r.param("del", "").trim();
        boolean all = "1".equals(r.param("clear", ""));
        String msg = "";
        if (!add.isEmpty()) { app.follow(add); msg = "Додано: " + add.toUpperCase(Locale.ROOT); }
        if (!del.isEmpty()) { app.unfollow(del); msg = "Видалено: " + del.toUpperCase(Locale.ROOT); }
        if (all && "POST".equals(r.method)) { for (String c : new ArrayList<String>(app.follows())) app.unfollow(c); msg = "Список очищено"; }
        List<String> l = new ArrayList<String>(app.follows());
        Collections.sort(l);
        StringBuilder b = new StringBuilder("<h1>Відстежувані позивні</h1><p class=\"mut\">Повідомлення цих станцій видно у «Виклику». Станція, яку ви покликали, додається сюди сама.</p>");
        if (!msg.isEmpty()) b.append(Html.t("<p class=\"ok\">{}</p>", msg));
        b.append("<form class=\"f\" action=\"followCallsigns\"><label>Додати позивний<input name=\"add\" placeholder=\"UT0XXX\" style=\"text-transform:uppercase\"></label><input type=\"submit\" value=\"Додати\"></form>");
        b.append(Html.t("<p class=\"mut\">У списку: {}</p><div class=\"tw\"><table><tr><th>Позивний</th><th>Країна</th><th></th></tr>", l.size()));
        for (String c : l) {
            String cn = app.cty().country(c, false);
            b.append(Html.t("<tr><td><a href=\"getCallsignQTH?callsign={}\"><b>{}</b></a></td><td>{}</td><td><a class=\"btn2\" href=\"followCallsigns?del={}\">Видалити</a></td></tr>",
                    Html.url(c), c, (cn.isEmpty() ? "" : app.cty().flag(cn) + " ") + cn, Html.url(c)));
        }
        b.append("</table></div>");
        if (!l.isEmpty()) b.append("<form method=\"post\" action=\"followCallsigns?clear=1\" onsubmit=\"return confirm('Очистити весь список відстежуваних позивних?')\"><input type=\"submit\" value=\"Очистити список\"></form>");
        return b.toString();
    }

    static String config(App app) {
        StringBuilder b = new StringBuilder("<h1>Налаштування</h1><p class=\"mut\">Поточні параметри програми. Паролі, ключі й віддалений доступ не показуються.</p><div class=\"tw\"><table><tr><th>Параметр</th><th>Значення</th></tr>");
        row(b, "Версія", App.VERSION);
        row(b, "Позивний", app.qso.myCall);
        row(b, "Локатор", app.qso.myGrid);
        row(b, "Частота", Bands.mhz(app.qso.band) + " МГц" + " · " + Bands.meters(app.qso.band) + " · " + (app.station.ft4() ? "FT4" : "FT8"));
        row(b, "Частота TX", Math.round(app.qso.txHz) + " Гц");
        for (Object[] o : app.db.query("SELECT key, value FROM settings ORDER BY key")) {
            String k = s(o[0]);
            if (Report.secret(k) || k.startsWith("remote")) continue;
            String v = s(o[1]);
            if (v.length() > 160) v = v.substring(0, 160) + "…";
            b.append(Html.t("<tr><td>{}</td><td>{}</td></tr>", k, v));
        }
        return b.append("</table></div>").toString();
    }

    static String debug(App app) {
        StringBuilder b = new StringBuilder("<h1>Стан роботи</h1><table>");
        row(b, "Версія", App.VERSION);
        row(b, "Час UTC", new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT) { { setTimeZone(TimeZone.getTimeZone("UTC")); } }.format(new Date(app.cycle.now())));
        row(b, "Поправка годинника", app.cycle.offsetMs + " мс");
        row(b, "Середній зсув Δt", String.format(Locale.ROOT, "%.2f с", app.clockDt).replace('.', ','));
        row(b, "Режим", (app.station.ft4() ? "FT4" : "FT8") + " · цикл " + (app.cycle.slotMs() / 1000.0) + " с");
        row(b, "Прийом", app.station.rxOn ? "увімкнено" : "вимкнено");
        row(b, "Передача", app.station.transmitting() ? Html.raw("<span class=\"no\">іде передача</span>") : (app.qso.activated() ? "дозволена" : "вимкнена"));
        row(b, "Автопілот", app.qso.autopilot ? "увімкнено" : "вимкнено");
        row(b, "Ціль", (app.qso.target() == null ? "—" : app.qso.target()) + " · крок " + app.qso.order());
        row(b, "Декодування", app.lastDecCount + " за цикл" + (app.decMs >= 0 ? " · " + app.decMs + " мс" : ""));
        row(b, "Рівень входу", Float.isNaN(app.inputDb) ? "—" : Math.round(app.inputDb) + " дБ");
        if (app.lastDecodeAt > 0) row(b, "Останнє декодування", ((System.currentTimeMillis() - app.lastDecodeAt) / 1000) + " с тому");
        if (app.pf instanceof App.Devices) {
            App.Devices d = (App.Devices) app.pf;
            try { row(b, "Звук", d.soundStatus()); } catch (Throwable ignored) { } // збій одного рядка стану — решта сторінки показується
            try { row(b, "Трансивер", d.rigStatus()); } catch (Throwable ignored) { } // збій одного рядка стану — решта сторінки показується
        }
        try { row(b, "Віддалений доступ", app.remote.status()); } catch (Throwable ignored) { } // збій одного рядка стану — решта сторінки показується
        row(b, "Тестовий ефір", app.dev.active() ? "увімкнено" : "вимкнено");
        b.append("</table><h2 class=\"uah\">Лампа стану</h2><table><tr><th>Перевірка</th><th>Стан</th></tr>");
        try {
            for (Lamp.Chk k : app.lamp.checks())
                b.append(Html.t("<tr><td>{}</td><td>{}{}</span></td></tr>", k.name, Html.raw(k.lv == 0 ? "<span class=\"ok\">" : k.lv == 1 ? "<span>" : "<span class=\"no\">"), k.val));
        } catch (Throwable ignored) { } // збій одного рядка стану — решта сторінки показується
        b.append("</table><p><a class=\"btn2\" href=\"debug\">Оновити</a></p>");
        return b.toString();
    }

    static String newMessages(App app) {
        List<App.Heard> l = new ArrayList<App.Heard>();
        synchronized (app.heard) { l.addAll(app.heard); }
        long last = l.isEmpty() ? 0 : l.get(l.size() - 1).slot;
        StringBuilder b = new StringBuilder("<h1>Розібрані повідомлення</h1><p class=\"mut\">Останні декодування по полях (останні 2 цикли).</p><div class=\"tw\"><table><tr><th>UTC</th><th>дБ</th><th>Δt</th><th>Гц</th><th>Повідомлення</th><th>Кому</th><th>Від кого</th><th>Додаток</th><th>Локатор</th><th>Країна</th><th>CQ</th></tr>");
        SimpleDateFormat f = new SimpleDateFormat("HH:mm:ss", Locale.ROOT);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        for (int i = l.size() - 1; i >= 0; i--) {
            App.Heard h = l.get(i);
            if (h.slot < last - 2 * app.cycle.slotMs()) break;
            Rx r = h.rx;
            String cn = r.from.length() >= 3 ? app.cty().country(r.from, false) : "";
            b.append(Html.t("<tr><td>{}</td><td>{}</td><td>{}</td><td>{}</td><td><b>{}</b></td><td>{}</td><td>{}</td><td>{}</td><td>{}</td><td>{}</td><td>{}</td></tr>",
                    f.format(new Date(h.slot)), r.snr, String.format(Locale.ROOT, "%.1f", r.dt).replace('.', ','), Math.round(r.freqHz), r.text, r.to, r.from, r.extra, r.grid(), cn, r.isCQ() ? "так" : ""));
        }
        return b.append("</table></div><p><a class=\"btn2\" href=\"newMessage\">Оновити</a></p>").toString();
    }

    static String callGrid(App app, Http.Request r) {
        String f = r.param("callsign", "").trim().toUpperCase(Locale.ROOT);
        List<Object> a = new ArrayList<Object>();
        String w = "";
        if (!f.isEmpty()) { w = " WHERE call LIKE ?"; a.add("%" + f + "%"); }
        long total = n(app.db.query("SELECT COUNT(*) FROM call_grid" + w, a.toArray()));
        List<Object[]> rows = app.db.query("SELECT call, grid, updated_at FROM call_grid" + w + " ORDER BY updated_at DESC LIMIT 1000", a.toArray());
        StringBuilder b = new StringBuilder(Html.t("<h1>Позивні й локатори</h1><form class=\"f\" action=\"callsignGrid\"><label>Позивний<input name=\"callsign\" value=\"{}\"></label><input type=\"submit\" value=\"Шукати\"></form>", f));
        b.append(Html.t("<p class=\"mut\">Записів: {}{}</p><div class=\"tw\"><table><tr><th>Позивний</th><th>Локатор</th><th>Оновлено</th></tr>", total, total > 1000 ? " (показано останні 1000)" : ""));
        SimpleDateFormat df = new SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.ROOT);
        for (Object[] o : rows) b.append(Html.t("<tr><td><a href=\"getCallsignQTH?callsign={}\">{}</a></td><td>{}</td><td>{}</td></tr>", Html.url(s(o[0])), s(o[0]), s(o[1]), lng(o[2]) > 0 ? df.format(new Date(lng(o[2]))) : ""));
        return b.append("</table></div>").toString();
    }

    static String hashes(App app) {
        List<String[]> l = app.station.hashes();
        StringBuilder b = new StringBuilder(Html.t("<h1>Хеші позивних</h1><p class=\"mut\">Декодер запам'ятовує позивні, щоб розкривати скорочені &lt;...&gt;. Записів: {}</p>", l.size()));
        b.append("<div class=\"tw\"><table><tr><th>Позивний</th><th>Хеш 22</th><th>Хеш 12</th><th>Хеш 10</th></tr>");
        for (String[] x : l) b.append(Html.t("<tr><td>{}</td><td>{}</td><td>{}</td><td>{}</td></tr>", x[0], x[1], x[2], x[3]));
        return b.append("</table></div>").toString();
    }

    static final String[] TABLES = {"qso", "follow", "call_grid", "settings"};

    static String tables(App app, Http.Request r) {
        String t = r.param("t", "");
        StringBuilder b = new StringBuilder("<h1>Таблиці бази даних</h1><div class=\"tw\"><table><tr><th>Таблиця</th><th>Записів</th><th></th></tr>");
        for (String x : TABLES) b.append(Html.t("<tr><td>{}</td><td>{}</td><td><a class=\"btn2\" href=\"allTable?t={}\">Переглянути</a></td></tr>", x, n(app.db.query("SELECT COUNT(*) FROM " + x)), Html.url(x)));
        b.append("</table></div>");
        if (!Arrays.asList(TABLES).contains(t)) return b.toString();
        List<Object[]> rows = app.db.query("SELECT * FROM " + t + (t.equals("qso") ? " ORDER BY id DESC" : "") + " LIMIT 200");
        List<String> cols = app.db.columns(t);
        b.append(Html.t("<h2 class=\"uah\">{} (перші 200)</h2><div class=\"tw\"><table><tr>", t));
        for (String c : cols) b.append(Html.t("<th>{}</th>", c));
        b.append("</tr>");
        for (Object[] o : rows) {
            if (t.equals("settings") && (Report.secret(s(o[0])) || s(o[0]).startsWith("remote"))) continue;
            b.append("<tr>");
            for (Object v : o) { String x = s(v); if (x.length() > 80) x = x.substring(0, 80) + "…"; b.append(Html.t("<td>{}</td>", x)); }
            b.append("</tr>");
        }
        return b.append("</table></div>").toString();
    }
}
