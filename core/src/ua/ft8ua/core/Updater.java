package ua.ft8ua.core;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Автооновлення через сайт (черга, п. 20). Уся логіка — тут, в ядрі: опис версії з ретранслятора, порівняння,
 * завантаження, перевірка SHA-256. Оболонка ({@link App.Install}) лише відкриває встановлення (Android) або перезапускає (ПК).
 *
 * Безпека: лише власний домен ретранслятора через HTTPS, без переходів (redirect); назва файлу — з опису, але адресу
 * складаємо самі; файл із неправильним SHA-256 чи розміром видаляється й не пропонується; встановлення — лише натисканням
 * людини на самому пристрої (не через сайт), і не під час QSO. Опис публікує лише автор (команда Updates на сервері).
 */
final class Updater {
    static final String BASE = "https://ft8ua.uaro.org.ua/update/";
    /** Лише для тестів: локальний ретранслятор (http://127.0.0.1:порт/update/). У програмі — завжди null. */
    static volatile String testBase;
    static final long MAX_SIZE = 200L * 1024 * 1024;
    static final long PERIOD = 12L * 3600 * 1000;

    /** Опис версії для цієї платформи. */
    static final class Info {
        String version = "", file = "", sha = "", notes = "", date = "";
        int code;
        long size;
    }

    final App app;
    /** "" — не перевіряли; checking, none, avail, dl, ready, err. */
    volatile String state = "";
    volatile String msg = "";
    volatile Info info;
    volatile File file;
    volatile int pct;
    private volatile boolean busy, autoStarted;

    Updater(App app) { this.app = app; }

    static String base() { String t = testBase; return t != null ? t : BASE; }

    /** Платформа для опису: android (APK) / desk (jar) / win (setup.exe, встановлена програма Windows); null — оболонка не вміє встановлювати. */
    String plat() {
        if (!(app.pf instanceof App.Install)) return null;
        String p = ((App.Install) app.pf).updatePlat();
        if (p != null) return p.isEmpty() ? "mac" : p; // "" — macOS: заміна всередині .app ламає підпис — нову версію показуємо, .dmg людина ставить сама (29.11, правило 10)
        return app.pf instanceof App.DeskScreen ? "desk" : "android";
    }

    // ---------- чисті функції (тести) ----------

    /** Розбір опису ретранслятора для платформи; null — не той формат або для платформи немає файлу / дані неправильні. */
    static Info parse(String text, String plat) {
        if (text == null || plat == null) return null;
        String[] ls = text.replace("\r", "").split("\n", -1);
        if (ls.length == 0 || !ls[0].trim().equals("FT8UA-UPDATE 1")) return null;
        Map<String, String> m = new LinkedHashMap<String, String>();
        int i = 1;
        for (; i < ls.length && !ls[i].trim().isEmpty(); i++) {
            int e = ls[i].indexOf('=');
            if (e > 0) m.put(ls[i].substring(0, e).trim(), ls[i].substring(e + 1).trim());
        }
        StringBuilder notes = new StringBuilder();
        for (i++; i < ls.length; i++) notes.append(ls[i]).append('\n');
        Info x = new Info();
        boolean own = m.containsKey(plat + ".code"); // В17: версія своєї платформи (публікація лише однієї платформи не чіпає інших); старий опис — спільна
        x.version = val(m, own ? plat + ".version" : "version");
        x.date = val(m, own ? plat + ".date" : "date");
        try { x.code = Integer.parseInt(val(m, own ? plat + ".code" : "code")); x.size = Long.parseLong(val(m, plat + ".size")); } catch (NumberFormatException e) { return null; }
        x.file = val(m, plat + ".file");
        x.sha = val(m, plat + ".sha256").toLowerCase(Locale.ROOT);
        x.notes = notes.toString().trim();
        String ext = "desk".equals(plat) ? ".jar" : "win".equals(plat) ? "-setup.exe" : ".apk";
        if (!x.version.matches("[0-9A-Za-z.\\-]{1,40}") || x.code <= 0) return null;
        if (!x.file.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,79}") || !x.file.endsWith(ext)) return null;
        if (!x.sha.matches("[0-9a-f]{64}") || x.size <= 0 || x.size > MAX_SIZE) return null;
        return x;
    }

    static String val(Map<String, String> m, String k) { String v = m.get(k); return v == null ? "" : v; }

    /** Нова — лише з більшим кодом версії (той самий код або менший — не пропонуємо). */
    static boolean newer(Info i, int curCode) { return i != null && i.code > curCode; }

    static String sha256(File f) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        InputStream in = new FileInputStream(f);
        try { byte[] b = new byte[1 << 16]; int n; while ((n = in.read(b)) > 0) md.update(b, 0, n); } finally { in.close(); }
        return hex(md.digest());
    }

    static String hex(byte[] d) {
        StringBuilder s = new StringBuilder();
        for (byte x : d) s.append(String.format(Locale.ROOT, "%02x", x & 0xFF));
        return s.toString();
    }

    /** Адреса лише з власного домену через HTTPS (або тестова локальна). */
    static boolean allowed(String url) {
        String b = base();
        return url.startsWith(b) && (b.equals(BASE) || b.startsWith("http://127.0.0.1:"));
    }

    static HttpURLConnection open(String url) throws Exception {
        if (!allowed(url)) throw new SecurityException("чужа адреса оновлення");
        HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
        h.setInstanceFollowRedirects(false); // жодних переходів на інші адреси
        h.setConnectTimeout(15000);
        h.setReadTimeout(30000);
        h.setRequestProperty("User-Agent", "FT8UA/" + App.VERSION);
        return h;
    }

    File dir() {
        File d = app.pf instanceof App.Dirs ? ((App.Dirs) app.pf).dataDir() : null;
        return d == null ? null : new File(d, "update");
    }

    // ---------- дії ----------

    /** Перевірити опис на ретрансляторі (блокує до ~30 с). Повертає повідомлення для показу. */
    String check() {
        String pl = plat();
        if (pl == null) { state = "err"; return msg = "Ця версія програми не оновлюється через сайт"; }
        state = "checking";
        HttpURLConnection h = null;
        try {
            h = open(base() + "latest.txt");
            int rc = h.getResponseCode();
            if (rc == 404) { state = "none"; info = null; return msg = "На сайті ще немає опублікованої версії"; }
            if (rc != 200) throw new java.io.IOException("відповідь " + rc);
            InputStream in = h.getInputStream();
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            try { byte[] b = new byte[8192]; int n; while ((n = in.read(b)) > 0 && o.size() < 256 * 1024) o.write(b, 0, n); } finally { in.close(); }
            Info x = parse(new String(o.toByteArray(), StandardCharsets.UTF_8), "mac".equals(pl) ? "desk" : pl); // macOS: версія й код — ті самі, що в ПК-збірки
            app.set("upd_checked", String.valueOf(System.currentTimeMillis()));
            if (x == null) { state = "none"; info = null; return msg = "Для цієї платформи нової версії немає"; }
            if (!newer(x, Version.CODE)) { state = "none"; info = x; return msg = "У вас остання версія (" + App.VERSION + ")"; }
            Info old = info;
            info = x;
            File f = file;
            if (f != null && f.isFile() && old != null && old.sha.equals(x.sha)) { state = "ready"; return msg = "Версію " + x.version + " завантажено й перевірено"; }
            file = null;
            state = "avail";
            msg = "Доступна нова версія " + x.version;
            if (!x.version.equals(app.setting("upd_noted", ""))) { app.set("upd_noted", x.version); app.note(msg + " — Опції → Оновлення"); }
            return msg;
        } catch (Throwable e) {
            state = "err";
            Report.ev("оновлення: перевірка — " + e);
            return msg = "Сайт оновлень недоступний — спробуйте пізніше";
        } finally {
            if (h != null) try { h.disconnect(); } catch (Throwable ignored) { }
        }
    }

    /** Завантажити файл і перевірити SHA-256 і розмір (блокує). Неправильний — видаляється. */
    String download() {
        final Info x = info;
        if (x == null || !newer(x, Version.CODE)) return "!Немає нової версії — спершу «Перевірити»";
        if ("mac".equals(plat())) { // 29.11 (правило 10): macOS — сторінка завантаження з новим .dmg
            String u = base().replaceAll("update/?$", "download/");
            boolean ok = app.pf instanceof App.Browser && ((App.Browser) app.pf).browse(u);
            return ok ? "Відкрито сторінку завантаження — встановіть новий .dmg (Apple Silicon чи Intel)" : "!Новий .dmg — на " + u;
        }
        File d = dir();
        if (d == null) return "!Немає теки для завантаження";
        d.mkdirs();
        File[] old = d.listFiles();
        if (old != null) for (File o : old) o.delete(); // попередні завантаження
        File part = new File(d, x.file + ".part"), dst = new File(d, x.file);
        state = "dl"; pct = 0; file = null;
        HttpURLConnection h = null;
        try {
            h = open(base() + "files/" + x.file);
            h.setReadTimeout(60000);
            if (h.getResponseCode() != 200) throw new java.io.IOException("відповідь " + h.getResponseCode());
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            InputStream in = h.getInputStream();
            OutputStream out = new FileOutputStream(part);
            long got = 0;
            try {
                byte[] b = new byte[1 << 16]; int n;
                while ((n = in.read(b)) > 0) {
                    got += n;
                    if (got > x.size) throw new java.io.IOException("файл більший, ніж в описі");
                    md.update(b, 0, n);
                    out.write(b, 0, n);
                    pct = (int) (got * 100 / x.size);
                }
            } finally { in.close(); out.close(); }
            String sha = hex(md.digest());
            if (got != x.size || !sha.equals(x.sha)) {
                part.delete();
                state = "err";
                Report.ev("оновлення: SHA-256 не збігся (" + x.file + ", " + got + " Б, " + sha + ") — файл видалено");
                return msg = "!Файл пошкоджений (SHA-256 не збігається) — видалено. Спробуйте пізніше";
            }
            if (!part.renameTo(dst)) { part.delete(); throw new java.io.IOException("не вдалося зберегти"); }
            file = dst;
            state = "ready";
            Report.ev("оновлення: завантажено " + x.file + " SHA-256 " + sha);
            return msg = "Версію " + x.version + " завантажено й перевірено";
        } catch (Throwable e) {
            part.delete();
            state = "err";
            Report.ev("оновлення: завантаження — " + e);
            return msg = "!Не вдалося завантажити — спробуйте пізніше";
        } finally {
            if (h != null) try { h.disconnect(); } catch (Throwable ignored) { }
        }
    }

    /** Ідуть QSO / передача / автопілот — не встановлювати (програма перезапуститься). Після «Стоп» позивний лишається
     *  в target, але передачу вимкнено (activated=false) — це вже не QSO, інакше «зупиніть» не допомагало (емулятор 17.11). */
    boolean qsoBusy() { return app.station.transmitting() || app.qso.autopilot || (app.qso.haveTarget() && app.qso.activated()); }

    /** Відкрити встановлення (Android) / перезапустити (ПК). Перед цим — ще раз SHA-256. */
    String install() {
        Info x = info;
        File f = file;
        if (x == null || f == null || !f.isFile() || !"ready".equals(state)) return "!Спершу завантажте оновлення";
        if (qsoBusy()) return "!Іде QSO або передача — зупиніть і спробуйте ще раз";
        try {
            if (!sha256(f).equals(x.sha) || f.length() != x.size) {
                f.delete(); file = null; state = "err";
                return msg = "!Файл змінився після перевірки — видалено. Завантажте ще раз";
            }
        } catch (Throwable e) { return "!Не вдалося перевірити файл"; }
        if (!(app.pf instanceof App.Install)) return "!Ця версія програми не оновлюється через сайт";
        Report.ev("оновлення: встановлення " + x.version + " (" + f.getName() + ")");
        String m = ((App.Install) app.pf).install(f);
        return m == null ? "!Не вдалося відкрити встановлення" : m;
    }

    void checkAsync() { run(true); }
    void downloadAsync() { run(false); }

    private void run(final boolean chk) {
        if (busy) return;
        busy = true;
        Bg.start(new Runnable() {
            public void run() {
                try { String m = chk ? check() : download(); if (!chk || !"avail".equals(state)) app.note(m.startsWith("!") ? m.substring(1) : m); }
                catch (Throwable e) { Report.err("оновлення: " + (chk ? "перевірка" : "завантаження"), e); }
                finally { busy = false; }
            }
        }, "ft8ua-update");
    }

    /** Тиха перевірка раз на 12 год (лише перевірка; завантаження й встановлення — тільки натисканням). */
    void autoStart() {
        if (autoStarted || plat() == null || TestAir.TESTING) return;
        autoStarted = true;
        Bg.start(new Runnable() {
            public void run() {
                try { Thread.sleep(90000); } catch (InterruptedException e) { return; }
                while (true) {
                    try {
                        long last = (long) App.num(app.setting("upd_checked", "0"), 0);
                        if (!"0".equals(app.setting("upd_auto", "1")) && System.currentTimeMillis() - last > PERIOD && !busy) check();
                    } catch (Throwable e) { Report.err("оновлення: автоперевірка", e); }
                    try { Thread.sleep(3600 * 1000L); } catch (InterruptedException e) { return; }
                }
            }
        }, "ft8ua-update-auto");
    }

    /** Рядок стану для Опцій. */
    String status() {
        Info x = info;
        String s = state;
        if ("checking".equals(s)) return "Перевіряю…";
        if ("dl".equals(s)) return "Завантажую " + (x == null ? "" : x.version) + "… " + pct + " %";
        if (s.isEmpty()) return "Встановлено " + App.VERSION + ". Ще не перевіряли";
        return msg;
    }
}
