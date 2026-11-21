package ua.ft8ua.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * QSL-картка (1.0 QslCard): шаблон (своє зображення або готовий фон), тексти власника латиницею, лист eQSL.
 * Малює картку екран (canvas, як 1.0); тут — налаштування, шаблон і підготовлені написи.
 */
final class Qsl {
    static final String[] TEXT_STYLES = {"Класичний", "Золотий", "Контурний", "На плашках", "Ретро", "Елегантний", "Неон", "Мінімалістичний", "Масивний", "Друкарський"};
    static final String[] SIGNS = {"BEST 73!", "73!", "VY 73!", "TNX FER QSO! 73", "GL ES 73!", "PSE QSL TNX!", "Без напису"};
    static final String MAIL_TPL = "Dear {NAME},\n\nThank you for the QSO on {DATE} at {TIME} UTC, {FREQ} MHz ({BAND}), {MODE}.\n"
            + "Your report: {RST} dB.\n\nPlease find my QSL card attached.\n\n73! de {MYCALL}\n\nSent with FT8UA";

    final App app;
    Qsl(App app) { this.app = app; }

    String s(String k) { return app.setting(k, "").trim(); }
    boolean b(String k, boolean def) { String v = s(k); return v.isEmpty() ? def : v.equals("1") || v.equalsIgnoreCase("true"); }
    int i(String k, int def) { try { return Integer.parseInt(s(k)); } catch (Exception e) { return def; } }

    /** Шаблон: "img" — своє зображення, "gen" — готовий фон, "" — не вибрано. */
    String kind() {
        String t = app.store.setting("qsl_tpl");
        if (t != null && !t.isEmpty()) return "img";
        String g = s("qsl_bg_gen");
        return g.matches("\\d+:\\d+") ? "gen" : "";
    }

    String sign() {
        String v = s("qsl_sign");
        int i = v.isEmpty() ? (b("qsl_best73", true) ? 0 : SIGNS.length - 1) : i("qsl_sign", 0);
        return i < 0 || i >= SIGNS.length - 1 ? "" : SIGNS[i];
    }

    String json() {
        Json j = new Json().obj().kv("kind", kind()).kv("gen", s("qsl_bg_gen")).kv("tall", i("qsl_table_tall", 0) == 1)
                .kv("tst", Math.min(1, Math.max(0, i("qsl_table_style", 0)))).kv("text", b("qsl_text", true)).kv("callOn", b("qsl_call", true))
                .kv("ts", Math.max(0, Math.min(TEXT_STYLES.length - 1, i("qsl_text_style", 0)))).kv("sign", sign())
                .kv("my", app.qso.myCall).kv("qrzMail", app.qrz.flag("qrz_ok", false) && app.qrz.user().length() > 0);
        List<String> l = new ArrayList<String>();
        String grid = app.qso.myGrid == null ? "" : app.qso.myGrid.trim();
        Cty.Info ci = app.qso.myCall == null || app.qso.myCall.isEmpty() ? null : app.cty().find(app.qso.myCall);
        if (grid.length() >= 4) l.add("QTH: " + grid.toUpperCase(Locale.ROOT));
        if (ci != null && ci.itu > 0) l.add("ITU ZONE: " + ci.itu);
        if (ci != null && ci.cq > 0) l.add("CQ ZONE: " + ci.cq);
        String rig = Latin.english(s("my_rig")), pwr = s("tx_pwr"), ant = Latin.english(s("my_antenna"));
        if (rig.length() > 0) l.add("RIG: " + rig.toUpperCase(Locale.ROOT));
        if (pwr.length() > 0 || ant.length() > 0)
            l.add(((pwr.length() > 0 ? "PWR: " + pwr.toUpperCase(Locale.ROOT).replace("W", "").trim() + " W" : "") + (pwr.length() > 0 && ant.length() > 0 ? "  " : "")
                    + (ant.length() > 0 ? "ANT: " + ant.toUpperCase(Locale.ROOT) : "")).trim());
        if (s("qsl_email").length() > 0) l.add(s("qsl_email").toUpperCase(Locale.ROOT));
        if (s("qsl_site").length() > 0) l.add(s("qsl_site").toUpperCase(Locale.ROOT));
        j.key("left").arr();
        for (String x : l) j.val(x);
        j.end();
        String name = Latin.translit(s("qsl_name")), nick = Latin.translit(s("qsl_nick")), sur = Latin.translit(s("qsl_surname")), title = Latin.english(s("qsl_title"));
        StringBuilder full = new StringBuilder();
        if (name.length() > 0) full.append(name);
        if (nick.length() > 0) full.append(full.length() > 0 ? " " : "").append('"').append(nick).append('"');
        if (sur.length() > 0) full.append(full.length() > 0 ? " " : "").append(sur);
        j.kv("full", full.toString().toUpperCase(Locale.ROOT)).key("title").arr();
        if (title.length() > 0) for (String t : title.toUpperCase(Locale.ROOT).split("\\n|\\|")) if (t.trim().length() > 0) j.val(t.trim());
        j.end();
        String tpl = s("qsl_mail_tpl");
        j.kv("mailTpl", tpl.isEmpty() ? MAIL_TPL : tpl.replace("\\n", "\n"));
        return j.end().toString();
    }

    /** Зберегти своє зображення (data URL JPEG/PNG, екран уже зменшив до ≤ 2400 px). */
    String setTemplate(String dataUrl) {
        if (dataUrl == null || !dataUrl.matches("(?s)data:image/(jpeg|png);base64,[A-Za-z0-9+/=\\s]+") || dataUrl.length() > 12_000_000) return "!Не вдалося відкрити зображення";
        app.set("qsl_tpl", dataUrl.replaceAll("\\s", ""));
        app.set("qsl_bg_gen", "");
        return "Шаблон картки збережено";
    }

    String setGen(int kind, long seed) {
        app.store.setSetting("qsl_tpl", "");
        app.set("qsl_bg_gen", kind + ":" + seed);
        return "Фон «" + new String[]{"Хвилі ефіру", "Глобус", "Водоспад", "Нічна станція", "Полярне сяйво", "Осцилограф"}[((kind % 6) + 6) % 6] + "» вибрано";
    }

    /** Тіло шаблону для екрана (data URL) або null. */
    String template() { String t = app.store.setting("qsl_tpl"); return t == null || t.isEmpty() ? null : t; }

    /** E-mail кореспондента з QRZ XML (кеш як 1.0: є — назавжди, немає — 30 днів). [адреса, помилка, ім'я] */
    String[] email(String call) {
        String b = Qrz.base(call);
        if (b.length() < 3) return new String[]{"", null, ""};
        String c = s("qrz_mail_" + b);
        if (validMail(c) && app.store.setting("qrz_mail_n_" + b) != null) return new String[]{c, null, s("qrz_mail_n_" + b)};
        long no = (long) App.num(s("qrz_nomail_" + b), 0);
        if (no > 0 && System.currentTimeMillis() - no < 30L * 86400000L) return new String[]{"", "У профілі QRZ e-mail не вказано", ""};
        String mail = "", err = null, fn = "";
        try {
            for (int attempt = 0; attempt < 2; attempt++) {
                String key = app.qrz.get("qrz_sess");
                if (key.isEmpty()) { app.qrz.check(); key = app.qrz.get("qrz_sess"); if (key.isEmpty()) { err = "QRZ.com: " + app.qrz.get("qrz_status"); break; } }
                String x = Qrz.get(Qrz.xmlUrl + "?s=" + Qrz.enc(key) + ";callsign=" + Qrz.enc(b), 15000);
                String e = Qrz.tag(x, "Error");
                if (Qrz.tag(x, "Key").isEmpty() || e.toLowerCase(Locale.ROOT).contains("session")) { app.qrz.put("qrz_sess", ""); if (attempt == 0) continue; }
                mail = Qrz.tag(x, "email").trim();
                if (!validMail(mail)) mail = "";
                fn = Qrz.tag(x, "fname").trim();
                if (Qrz.tag(x, "call").length() > 0) app.set("qrz_mail_n_" + b, fn);
                if (mail.isEmpty()) err = e.length() > 0 ? "QRZ.com: " + e : "У профілі QRZ e-mail не вказано";
                break;
            }
        } catch (Throwable t) {
            err = app.qrz.online() ? "QRZ.com не відповідає" : "Немає інтернету";
        }
        if (mail.length() > 0) { app.set("qrz_mail_" + b, mail); app.set("qrz_nomail_" + b, ""); }
        else if (err != null && err.startsWith("У профілі")) app.set("qrz_nomail_" + b, String.valueOf(System.currentTimeMillis()));
        return new String[]{mail, err, fn};
    }

    static boolean validMail(String e) { return e != null && e.trim().matches("[^@\\s<>,;]+@[^@\\s<>,;]+\\.[A-Za-z]{2,}"); }

    /** Ім'я для листа: «MARIO» → «Mario». */
    static String cap(String s) {
        StringBuilder o = new StringBuilder();
        for (String w : (s == null ? "" : s).toLowerCase(Locale.ROOT).split(" ")) {
            if (w.isEmpty()) continue;
            if (o.length() > 0) o.append(' ');
            o.append(Character.toUpperCase(w.charAt(0))).append(w.substring(1));
        }
        return o.toString();
    }

    static String nz(String v) { return v == null ? "" : v; }

    String mailText(Map<String, String> q, String name) {
        String tpl = s("qsl_mail_tpl");
        if (tpl.isEmpty()) tpl = MAIL_TPL;
        tpl = tpl.replace("\\n", "\n");
        String to = nz(q.get("call")), rst = q.get("rst");
        name = name == null ? "" : name.trim(); // ім'я з самих пробілів — не падати й не писати «Dear ,»
        String t = tpl.replace("{NAME}", name.isEmpty() ? to : cap(name.split("\\s+")[0])).replace("{CALL}", to).replace("{MYCALL}", nz(app.qso.myCall))
                .replace("{DATE}", nz(q.get("date"))).replace("{TIME}", nz(q.get("time"))).replace("{FREQ}", nz(q.get("freq"))).replace("{BAND}", nz(q.get("band")))
                .replace("{MODE}", nz(q.get("mode"))).replace("{RST}", rst == null ? "" : rst);
        return t.replace(" ()", "").replace("Your report:  dB.\n", "");
    }

    /** Коли надіслано eQSL за ключем sentKey, у форматі f (місцевий час); "" — не надсилали. */
    String sentWhen(String key, String f) {
        long w = (long) App.num(s(key), 0);
        return w > 0 ? new java.text.SimpleDateFormat(f, Locale.ROOT).format(new java.util.Date(w)) : "";
    }

    String sentKey(String call, String date, String time) { return "qsl_sent_" + Qrz.base(call) + "_" + date.replaceAll("[^0-9]", "") + time.replaceAll("[^0-9]", ""); }

    /** Масове надсилання (1.0 QslBatch): що заважає, або останні QSO з позначками «вже надсилали» / «немає e-mail». */
    String batchJson() {
        String why = app.dev.active() ? "Увімкнено тестовий ефір — листи вимкнено"
                : !app.qrz.mine() ? app.qrz.why()
                : !(app.qrz.flag("qrz_ok", false) && app.qrz.user().length() > 0) ? "Адреси e-mail беруться з QRZ.com — підключіть QRZ з підпискою XML в «Опції → QRZ.com»"
                : kind().isEmpty() ? "Спершу виберіть шаблон QSL-картки" : "";
        Json j = new Json().obj().kv("why", why).kv("today", DayStats.today()).key("list").arr();
        if (why.isEmpty()) for (Object[] r : app.db.query("SELECT id, call, qso_date, time_on, band, mode, rst_sent, freq FROM qso WHERE deleted = 0 AND (comment IS NULL OR comment <> ?) ORDER BY qso_date DESC, time_on DESC LIMIT 300", TestAir.MARK)) {
            String call = App.s(r[1]).toUpperCase(Locale.ROOT), d = App.s(r[2]).replaceAll("[^0-9]", ""), t = App.s(r[3]).replaceAll("[^0-9]", "");
            String b = Qrz.base(call);
            long no = (long) App.num(s("qrz_nomail_" + b), 0);
            boolean noMail = no > 0 && System.currentTimeMillis() - no < 30L * 86400000L && !validMail(s("qrz_mail_" + b));
            j.obj().kv("id", ((Number) r[0]).longValue()).kv("call", call).kv("date", d).kv("time", t).kv("band", App.s(r[4])).kv("mode", App.s(r[5]).toUpperCase(Locale.ROOT))
                    .kv("sent", App.s(r[6])).kv("freq", App.s(r[7])).kv("mailed", App.num(s(sentKey(call, d, t)), 0) > 0).kv("at", sentWhen(sentKey(call, d, t), "dd.MM HH:mm")).kv("noMail", noMail).end();
        }
        return j.end().end().toString();
    }
}
