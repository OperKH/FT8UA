package ua.ft8ua.core;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * «Надіслати звіт»: файл для розробника — версія, платформа, система, налаштування без паролів, PIN, ключів і e-mail,
 * журнал подій програми, останні QSO і розшифровки. Текстом (api/report) або ZIP-архівом (api/report.zip), який кнопка
 * надсилає на ретранслятор UARO (POST /report, лише зареєстрована станція — той самий пристрій і токен, що й віддалений доступ).
 * Захист у два шари: (1) значення секретних ключів не виводяться; (2) у готовому тексті кожне значення секретного ключа
 * і кожна адреса e-mail замінюються на «(приховано)» — навіть якщо потрапили в журнал подій чи стан.
 */
public final class Report {
    private Report() { }

    /** Журнал подій програми (кільце 3 000 рядків, UTC). */
    private static final ArrayDeque<String> EV = new ArrayDeque<String>();
    private static final SimpleDateFormat TS = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT);
    static { TS.setTimeZone(TimeZone.getTimeZone("UTC")); }
    static final String HIDDEN = "(приховано)";
    /** Найбільший архів, який програма надсилає (ретранслятор приймає до 2 МБ). */
    static final int MAX_ZIP = 2 * 1024 * 1024;

    public static void ev(String s) {
        String line;
        synchronized (TS) { line = TS.format(new Date()) + "  " + s; }
        synchronized (EV) { EV.addLast(line); while (EV.size() > 3000) EV.removeFirst(); }
    }

    /** Останній запис помилки за місцем: місце|клас → {час, пропущено} (щоб помилка в циклі не витіснила журнал подій). */
    private static final Map<String, long[]> ERR = new HashMap<String, long[]>();

    /**
     * Помилка, яку програма пережила (фонова задача, необов'язкова частина стану тощо): до журналу подій — і отже у звіт тестерів.
     * Та сама (місце + клас помилки) — не частіше разу на хвилину, з лічильником пропущених.
     * Правило коду (K3): порожній catch — лише для закриття ресурсів, сну, розбору чисел/дат із чужих даних
     * і там, де причина написана коментарем; решта — Report.err.
     */
    public static void err(String where, Throwable e) {
        String cls = e == null ? "?" : e.getClass().getSimpleName();
        String key = where + "|" + cls;
        long now = System.currentTimeMillis(), skipped;
        synchronized (ERR) {
            long[] x = ERR.get(key);
            if (x != null && now - x[0] < 60000) { x[1]++; return; }
            skipped = x == null ? 0 : x[1];
            if (ERR.size() > 500) ERR.clear();
            ERR.put(key, new long[]{now, 0});
        }
        String m = e == null ? "" : e.getMessage();
        if (m != null && m.length() > 160) m = m.substring(0, 160) + "…";
        ev("Помилка: " + where + " — " + cls + (m == null || m.isEmpty() ? "" : ": " + m) + (skipped > 0 ? " (ще " + skipped + " за хвилину)" : ""));
    }

    static boolean secret(String k) {
        String l = k.toLowerCase(Locale.ROOT);
        return l.contains("pass") || l.contains("key") || l.contains("mail") || l.contains("token") || l.contains("pin")
                || l.contains("secret") || l.contains("sess") || l.contains("cookie") || l.contains("_api") || l.contains("qrz_user") || l.contains("salt") || l.contains("qrz_mail");
    }

    /** В10: особисте (адреса, ім'я, сайт, ідентифікатор пристрою) — значення вичищаються з усього звіту. */
    static final Set<String> PRIVATE = new HashSet<String>(Arrays.asList("contest.addr1", "contest.addr2", "contest.opname", "contest.ops", "contest.club",
            "qsl_name", "qsl_surname", "qsl_nick", "qsl_site", "qsl_title", "inst_id"));
    /** В10: у nalashtuvannia.txt значення лише цих (технічних) налаштувань; решта — «(приховано)». */
    static final Set<String> SHOWN = new HashSet<String>(Arrays.asList("adi_backup", "msg_raw", "alc_alarm", "ap_battery", "ap_cq_limit", "ap.heard", "ap_hours", "ap_max_qso",
            "ap.priority", "autolog", "autolog_at", "autopilot", "auto_txfreq", "band", "cache_auto", "clock.air", "clock_air_auto", "clock.auto", "clock.offset",
            "contest.on", "contest.cat", "contest.assisted", "contest.freq", "contest.no", "contest.unlocked", "cqmod", "crash_auto", "cty_checked", "deep",
            "desk.baud", "desk.civ", "desk.in", "desk.out", "desk.port", "desk.ptt", "desk.rig", "desk.rts", "dev.rec", "dev.reply", "dev.unlocked", "filter.cont", "filter.dxcc",
            "filter.prefixes", "gps_time_at", "gps_time_auto", "gps_time_ofs", "hunt.dxcc", "hunt.on", "hunt.prefixes", "idle_off", "imp.at", "imp.from", "imp.to", "in_gain_db",
            "in_source", "keep_screen", "lang", "migrated_at", "migrated_from_10", "my.call", "my.grid", "my_rig", "my_antenna", "noreply", "after_qso", "ntp_at", "ntp_auto",
            "out_bits", "out_rate", "phone_alerts", "psk_spot", "pttdelay", "rate_fix", "remote_on", "remote_tx", "snd_set", "swr_alarm", "swr_stop", "synfreq",
            "theme", "tx_band", "tx_lo", "tx_hi", "rx_wide", "txdelay", "txhz", "tx_pwr", "upd_auto", "upd_checked", "vibrate", "volume", "vox_band", "vox_seen", "wav_rec", "web_beep"));

    /** У звіті приховано: секрети, особисте і все про віддалений доступ (пристрій, токен, PIN, сесії), крім «увімкнено» / «дозвіл TX». */
    static boolean hidden(String k) {
        String l = k.toLowerCase(Locale.ROOT);
        if (secret(l) || PRIVATE.contains(l)) return true;
        return l.startsWith("remote") && !l.equals("remote_on") && !l.equals("remote_tx");
    }

    static String stamp() {
        SimpleDateFormat f = new SimpleDateFormat("yyyyMMdd_HHmm", Locale.ROOT);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        return f.format(new Date());
    }
    public static String fileName() { return "ft8ua2_zvit_" + stamp() + ".txt"; }
    public static String zipName() { return "ft8ua2_zvit_" + stamp() + ".zip"; }

    interface Out { void line(String s); }

    /** Значення всіх прихованих налаштувань (від 4 символів) — щоб вичистити їх з будь-якого місця звіту. */
    static List<String> secretValues(App app) {
        final List<String> out = new ArrayList<String>();
        final String my = app.qso.myCall == null ? "" : app.qso.myCall.trim();
        try {
            app.db.each("SELECT key, value FROM settings", new ua.ft8ua.core.db.Db.Row() {
                public void on(Object[] r) {
                    String k = String.valueOf(r[0]);
                    String v = r[1] == null ? "" : String.valueOf(r[1]).trim();
                    if (v.equalsIgnoreCase(my)) return; // логін QRZ = позивний: він публічний, і без нього звіт марний
                    if (hidden(k) && v.length() >= 4 && !v.equals("0") && !v.equals("1") && !v.equalsIgnoreCase("true") && !v.equalsIgnoreCase("false")) out.add(v);
                }
            });
        } catch (Throwable e) { err("звіт: значення секретів", e); } // другий шар без них — лишається перший (рядки приховано) і e-mail
        Collections.sort(out, new Comparator<String>() { public int compare(String a, String b) { return b.length() - a.length(); } });
        return out;
    }

    private static final java.util.regex.Pattern MAIL = java.util.regex.Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");

    /** Другий шар захисту: значення секретів і адреси e-mail → «(приховано)». */
    static String scrub(String s, List<String> secrets) {
        for (String v : secrets) if (s.contains(v)) s = s.replace(v, HIDDEN);
        return MAIL.matcher(s).replaceAll(HIDDEN);
    }

    static String meta(App app, String plat) {
        StringBuilder b = new StringBuilder();
        b.append("FT8UA2.0 — звіт для розробника\n");
        b.append("Версія: ").append(App.VERSION).append('\n');
        b.append("Платформа: ").append(plat == null ? "" : plat).append(" · пристрій ").append(app.deviceKind).append('\n');
        synchronized (TS) { b.append("Створено (UTC): ").append(TS.format(new Date())).append('\n'); }
        b.append("Позивний: ").append(app.qso.myCall == null ? "" : app.qso.myCall).append('\n');
        b.append("Система: ").append(System.getProperty("os.name")).append(' ').append(System.getProperty("os.version")).append(" · ").append(System.getProperty("os.arch"))
                .append(" · Java ").append(System.getProperty("java.version")).append(" · ").append(System.getProperty("java.vm.name")).append('\n');
        Runtime rt = Runtime.getRuntime();
        b.append("Пам'ять: ").append((rt.totalMemory() - rt.freeMemory()) / 1048576).append(" / ").append(rt.maxMemory() / 1048576).append(" МБ\n");
        try { b.append("Підключення: ").append(app.lamp.connLine()).append('\n'); } catch (Throwable e) { err("звіт: підключення", e); }
        try { String hw = app.heardWeak.text(); if (!hw.isEmpty()) b.append("Як тебе чують: ").append(hw).append('\n'); } catch (Throwable e) { err("звіт: як чують", e); }
        return b.toString();
    }

    static String state(App app) {
        try { return app.state() + "\n"; } catch (Throwable e) { return "помилка: " + e + "\n"; }
    }

    static String settings(App app) {
        final StringBuilder b = new StringBuilder();
        try {
            app.db.each("SELECT key, value FROM settings ORDER BY key", new ua.ft8ua.core.db.Db.Row() {
                public void on(Object[] r) {
                    String k = String.valueOf(r[0]);
                    String v = r[1] == null ? "" : String.valueOf(r[1]);
                    if (hidden(k) || !SHOWN.contains(k)) v = v.isEmpty() ? "" : HIDDEN; // В10: лише білий список
                    if (v.length() > 300) v = v.substring(0, 300) + "…";
                    b.append(k).append(" = ").append(v.replace('\n', ' ')).append('\n');
                }
            });
        } catch (Throwable e) { b.append("помилка: ").append(e).append('\n'); }
        return b.toString();
    }

    static String qso(App app) {
        final StringBuilder b = new StringBuilder();
        try {
            app.db.each("SELECT qso_date, time_on, call, band, freq, mode, rst_sent, rst_rcvd, grid, comment FROM qso WHERE deleted = 0 ORDER BY id DESC LIMIT 100",
                    new ua.ft8ua.core.db.Db.Row() {
                        public void on(Object[] r) {
                            StringBuilder l = new StringBuilder();
                            for (Object x : r) l.append(x == null ? "" : x).append('\t');
                            b.append(l.toString().trim()).append('\n');
                        }
                    });
        } catch (Throwable e) { b.append("помилка: ").append(e).append('\n'); }
        return b.toString();
    }

    static String events() {
        StringBuilder b = new StringBuilder();
        synchronized (EV) { for (String s : EV) b.append(s).append('\n'); }
        return b.toString();
    }

    static String decodes(App app) {
        StringBuilder b = new StringBuilder();
        try { for (String s : app.recentTexts(400)) b.append(s).append('\n'); } catch (Throwable e) { b.append("помилка: ").append(e).append('\n'); }
        return b.toString();
    }

    /** Текстовий звіт одним файлом (api/report, «Поділитися» без сервера). */
    public static byte[] build(App app) { return build(app, ""); }

    public static byte[] build(App app, String plat) {
        StringBuilder b = new StringBuilder();
        b.append(meta(app, plat)).append('\n');
        b.append("=== Стан ===\n").append(state(app)).append('\n');
        b.append("=== Налаштування (без паролів, ключів, e-mail) ===\n").append(settings(app)).append('\n');
        b.append("=== Останні QSO (до 100) ===\n").append(qso(app)).append('\n');
        b.append("=== Журнал подій ===\n").append(events()).append('\n');
        b.append("=== Розшифровки (останні) ===\n").append(decodes(app));
        return scrub(b.toString(), secretValues(app)).getBytes(StandardCharsets.UTF_8);
    }

    /** Архів звіту: окремі файли, кожен очищений від секретів; не більше MAX_ZIP (розшифровки й події — з кінця, найсвіжіші). */
    public static byte[] zip(App app, String plat) {
        List<String> sec = secretValues(app);
        String[][] parts = {
                {"pro_zvit.txt", meta(app, plat)},
                {"stan.json", state(app)},
                {"nalashtuvannia.txt", settings(app)},
                {"qso.txt", qso(app)},
                {"podii.txt", events()},
                {"rozshyfrovky.txt", decodes(app)},
        };
        String crash = CrashBox.pending(); // падіння минулого запуску (передреліз, п. 1)
        if (!crash.isEmpty()) { parts = Arrays.copyOf(parts, parts.length + 1); parts[parts.length - 1] = new String[]{"crash.txt", crash}; }
        int cut = 0;
        while (true) {
            byte[] z = zipParts(parts, sec, cut);
            if (z.length <= MAX_ZIP || cut >= 6) return z;
            cut++;
        }
    }

    static byte[] zipParts(String[][] parts, List<String> sec, int cut) {
        try {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            ZipOutputStream z = new ZipOutputStream(bo, StandardCharsets.UTF_8);
            z.setLevel(9);
            for (String[] p : parts) {
                String t = p[1];
                if (cut > 0 && (p[0].equals("podii.txt") || p[0].equals("rozshyfrovky.txt"))) { // завеликий — лишити свіжий хвіст
                    int keep = t.length() >> cut;
                    if (keep < t.length()) t = "…(обрізано)\n" + t.substring(t.length() - keep);
                }
                ZipEntry e = new ZipEntry(p[0]);
                z.putNextEntry(e);
                z.write(scrub(t, sec).getBytes(StandardCharsets.UTF_8));
                z.closeEntry();
            }
            z.close();
            return bo.toByteArray();
        } catch (Exception e) { throw new RuntimeException(e); }
    }

    /** Адреса прийому звітів на ретрансляторі: wss://ft8ua.uaro.org.ua/relay → https://ft8ua.uaro.org.ua/report. */
    static String uploadUrl(String relayUrl) {
        String u = relayUrl == null ? "" : relayUrl.trim();
        if (u.startsWith("wss://")) u = "https://" + u.substring(6);
        else if (u.startsWith("ws://")) u = "http://" + u.substring(5);
        if (!u.startsWith("https://") && !u.startsWith("http://")) return "";
        int q = u.indexOf('?'); if (q >= 0) u = u.substring(0, q);
        if (u.endsWith("/relay")) u = u.substring(0, u.length() - 6);
        while (u.endsWith("/")) u = u.substring(0, u.length() - 1);
        return u + "/report";
    }

    /** Результат надсилання: ok + повідомлення для людини. */
    static final class Sent { final boolean ok; final String msg; Sent(boolean ok, String msg) { this.ok = ok; this.msg = msg; } }

    /**
     * POST архіву на ретранслятор. Приймає лише зареєстрована станція (пристрій і токен віддаленого доступу);
     * нових не створює — без віддаленого доступу звіт зберігається файлом.
     */
    static Sent upload(App app, byte[] zip) {
        String id = app.store.setting("remote_dev"), tok = app.store.setting("remote_token");
        boolean paired = id != null && id.length() >= 16 && tok != null && tok.length() >= 24;
        if (!paired && !TestLog.test())
            return new Sent(false, "станція ще не підключалась до сервера UARO (Опції → Віддалений доступ)");
        String url = uploadUrl(app.setting("remote_url", Remote.URL));
        if (url.isEmpty()) return new Sent(false, "невідома адреса сервера");
        java.net.HttpURLConnection c = null;
        try {
            c = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
            c.setConnectTimeout(5000);
            c.setReadTimeout(8000); // разом ≤ 13 с: екран чекає відповіді 15 с
            c.setInstanceFollowRedirects(false);
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.setFixedLengthStreamingMode(zip.length);
            c.setRequestProperty("Content-Type", "application/zip");
            if (paired) {
                c.setRequestProperty("X-FT8UA-Device", id);
                c.setRequestProperty("Authorization", "Bearer " + tok);
            } else c.setRequestProperty("X-FT8UA-Inst", TestLog.inst(app)); // тестова збірка: анонімно (18.11, автор)
            c.setRequestProperty("X-FT8UA-Ver", Version.NAME);
            c.setRequestProperty("X-FT8UA-Call", app.qso.myCall == null ? "" : app.qso.myCall.trim());
            OutputStream o = c.getOutputStream();
            try { o.write(zip); } finally { o.close(); }
            int code = c.getResponseCode();
            InputStream in = code < 400 ? c.getInputStream() : c.getErrorStream();
            String body = "";
            if (in != null) try {
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                byte[] buf = new byte[4096]; int n;
                while ((n = in.read(buf)) > 0 && bo.size() < 8192) bo.write(buf, 0, n);
                body = new String(bo.toByteArray(), StandardCharsets.UTF_8);
            } finally { in.close(); }
            if (code == 200) return new Sent(true, "Звіт надіслано на сервер UARO");
            if (code == 401) return new Sent(false, "сервер не впізнав станцію — увімкніть віддалений доступ і дочекайтесь «На зв'язку»");
            if (code == 413) return new Sent(false, "звіт завеликий");
            if (code == 429) return new Sent(false, "забагато звітів — спробуйте пізніше");
            return new Sent(false, "сервер відповів " + code + (body.length() > 0 && body.length() < 120 ? " (" + body.trim() + ")" : ""));
        } catch (Throwable e) {
            return new Sent(false, "немає зв'язку з сервером (" + e.getClass().getSimpleName() + ")");
        } finally {
            if (c != null) c.disconnect();
        }
    }
}
