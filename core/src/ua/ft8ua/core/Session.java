package ua.ft8ua.core;

import java.util.*;

/**
 * Сесія станції (як 1.0): від чийого імені програма щось надсилає назовні (QRZ Logbook, QRZ.com XML, листи QSL, PSK Reporter).
 * Власник — позивний, для якого надсилання дозволене. Позивний у «Станції» змінили на інший — надсилання вимикається само, доки:
 *  - позивний не повернуть (усе відновлюється без жодних дій), або
 *  - не підтвердять «Змінити» — новий власник, а вхід у QRZ і дані картки попереднього стираються.
 * Логбук QRZ (за ключем API) іншого позивного — у QRZ нічого не йде (Qrz.mine).
 */
final class Session {
    final App app;
    Session(App app) { this.app = app; }

    /** Налаштування, що належать позивному: вхід у QRZ, ключ API, дані для картки. */
    static final String[] KEYS = {"qrz_user", "qrz_pass", "qrz_sess", "qrz_api", "qrz_ok", "qrz_book_call", "qrz_book_ok", "qrz_up_off_user", "qrz_status", "qrz_conf_all",
            "qsl_call", "qsl_name", "qsl_surname", "qsl_nick", "qsl_email", "qsl_site", "qsl_title"};

    static String base(String c) {
        String b = Qrz.base(c == null ? "" : c.trim().toUpperCase(Locale.ROOT));
        return b.matches("[A-Z0-9]{3,}") ? b : "";
    }

    String my() { return base(app.qso.myCall); }

    /** Позивний власника; уперше — з QSO, проведених у цій програмі, або з QRZ, або поточний. */
    synchronized String owner() {
        String o = app.setting("owner_call", "");
        if (o.length() >= 3) return o;
        o = guess();
        if (o.length() >= 3) app.set("owner_call", o);
        return o;
    }

    String guess() {
        try {
            List<Object[]> r = app.db.query("SELECT station_callsign, COUNT(*) n FROM qso WHERE deleted = 0 AND lotw_import = 0 AND station_callsign IS NOT NULL AND station_callsign <> ''"
                    + " GROUP BY station_callsign ORDER BY n DESC LIMIT 1");
            if (!r.isEmpty()) { String b = base(App.s(r.get(0)[0])); if (b.length() >= 3) return b; }
        } catch (Throwable e) { Report.err("сесія: позивний з журналу", e); }
        String b = base(app.setting("qrz_book_call", ""));
        if (b.length() >= 3) return b;
        b = base(app.setting("qrz_user", ""));
        if (b.length() >= 3 && b.matches(".*\\d.*")) return b;
        return my();
    }

    /** Позивний у «Станції» = власник: можна надсилати. */
    boolean ok() {
        String m = my();
        return m.length() >= 3 && m.equals(owner());
    }

    /** Порожньо — усе гаразд; інакше — пояснення (смуга у вебі, вікно на телефоні). */
    String why() {
        String m = my(), o = owner();
        if (m.length() < 3 || o.length() < 3 || m.equals(o)) return "";
        return "Позивний змінено: " + o + " → " + m + ". Підтвердіть зміну — почнеться сесія для " + m + ". До того QRZ, PSK Reporter і листи QSL не надсилаються.";
    }

    /** Текст підтвердження «Змінити позивний?». */
    String askText() { return askText("1".equals(app.setting("lang", "0"))); }

    /** en — англійською (інтерфейс English: заголовок і кнопки вікна перекладає екран, а текст з позивними словник не бере). */
    String askText(boolean en) {
        String m = my(), o = owner();
        if (en) return o + " → " + m + "\n\nA session for " + m + " will start: QRZ, PSK Reporter and QSL emails — on behalf of " + m + ". The QRZ login and card data for " + o + " will be deleted.";
        return o + " → " + m + "\n\nПочнеться сесія для " + m + ": QRZ, PSK Reporter і листи QSL — від імені " + m + ". Вхід у QRZ і дані картки для " + o + " буде видалено.";
    }

    /** «Змінити»: нова сесія; налаштування попереднього позивного не зберігаються. */
    synchronized String adopt() {
        String m = my();
        if (m.length() < 3) return "Спершу вкажіть позивний";
        String o = owner();
        if (m.equals(o)) return "Сесія вже для " + m;
        for (String k : KEYS) app.set(k, "");
        app.set("owner_call", m);
        try { PskReporter.clearQueue(); } catch (Throwable e) { Report.err("сесія: черга PSK", e); }
        Report.ev("Сесія: " + o + " → " + m + " (дані попереднього видалено)");
        return "Сесія " + m + ": QRZ ще не підключено — увійдіть в «Опції → QRZ»";
    }

    /** «Ні»: позивний повертається до поточної сесії. */
    String revert() {
        String o = owner();
        if (o.length() < 3 || ok()) return "";
        app.setMyCall(o);
        Report.ev("Сесія: позивний повернуто " + o);
        return "Позивний повернуто: " + o;
    }
}
