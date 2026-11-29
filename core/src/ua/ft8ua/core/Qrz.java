package ua.ft8ua.core;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * QRZ.com (як 1.0 Qrz + QrzSync + Session): вхід XML (підписка, e-mail), ключ API логбука,
 * надсилання QSO в QRZ Logbook, досилка пропущених, підтвердження, завантаження журналу з QRZ.
 * Логін, пароль, сесія і ключ — лише в налаштуваннях цього пристрою; у звіт і в мережу програми не потрапляють.
 */
final class Qrz {
    static final String XML = "https://xmldata.qrz.com/xml/current/";
    static final String BOOK = "https://logbook.qrz.com/api";
    static final String[] SECRET = {"qrz_user", "qrz_pass", "qrz_sess", "qrz_api"};
    static final long EVERY = 30L * 60 * 1000, CONF_EVERY = 15L * 60 * 1000, KEY_EVERY = 10L * 60 * 1000;
    /** Н2: увесь логбук QRZ (підтвердження старих QSO) — не частіше раз на добу; між тим — вікно 31 день. */
    static final long CONF_ALL_EVERY = 24L * 3600 * 1000;
    static final int AUTO_DAYS = 30, AUTO_MAX = 50;
    /** Для тестів: інша адреса логбука/XML. */
    static String bookUrl = System.getProperty("ft8ua.qrz.book", BOOK), xmlUrl = System.getProperty("ft8ua.qrz.xml", XML);

    final App app;
    volatile boolean downloading, confBusy;
    /** Н4: звірка з QRZ (автодосилка чи ручна) — лише одна водночас. */
    final java.util.concurrent.atomic.AtomicBoolean running = new java.util.concurrent.atomic.AtomicBoolean();
    long nextAuto, nextConf, nextKey;

    Qrz(App app) { this.app = app; nextAuto = System.currentTimeMillis() + 60000; nextConf = System.currentTimeMillis() + 90000; }

    // ------------------------------------------------------------ налаштування (з перенесенням з 1.0)

    String get(String k) {
        String v = app.store.setting(k);
        if (v != null) return v;
        String old = k.equals("qrz_api") ? app.store.setting("v1.qrzApiKey") : k.equals("qrz_up") ? app.store.setting("v1.enableQRZ") : app.store.setting("ua." + k);
        return old == null ? "" : old;
    }
    boolean flag(String k, boolean def) { String v = get(k).trim(); return v.isEmpty() ? def : v.equals("1") || v.equalsIgnoreCase("true"); }
    void put(String k, String v) { app.set(k, v); }

    String user() { return get("qrz_user").trim(); }
    String key() { return get("qrz_api").trim(); }
    boolean anyEntered() { return key().length() > 0 || user().length() > 0; }
    boolean bookOk() { return key().length() > 0 && flag("qrz_book_ok", true); }
    boolean uploadOn() { return flag("qrz_up", false); }
    /** Н3: власник логбука відомий (ключ перевірено STATUS). До того QSO в QRZ не надсилаються. */
    boolean bookKnown() { return get("qrz_book_call").trim().length() >= 3; }

    /** Логбук належить поточному позивному (1.0 Session.qrzOk). */
    boolean mine() {
        if (!app.session.ok()) return false; // 1.0 Session: позивний змінено, зміну не підтверджено — нічого назовні
        String b = get("qrz_book_call").trim().toUpperCase(Locale.ROOT), m = app.qso.myCall == null ? "" : app.qso.myCall;
        return b.isEmpty() || m.isEmpty() || base(b).equals(base(m));
    }
    String why() { if (!app.session.ok()) return app.session.why(); return "Логбук QRZ належить " + get("qrz_book_call").toUpperCase(Locale.ROOT) + ", а позивний програми — " + app.qso.myCall + ". QSO не надсилаються"; }

    /** Старий стан (1.0 або до виправлення) з датою QRZ «Fri Nov 5 19:43:31 2027» → «05.11.2027». */
    static String fixSt(String s) {
        if (s == null) return "";
        Matcher m = Pattern.compile("^(підписка XML до )(.+)$").matcher(s);
        return m.find() ? m.group(1) + subDate(m.group(2)) : s;
    }
    String summary() {
        if (user().isEmpty()) return key().isEmpty() ? "Не підключено" : "Ключ API логбука";
        String st = fixSt(get("qrz_status"));
        return user() + (st.length() > 0 ? " · " + st : "");
    }

    static String base(String c) {
        String s = c == null ? "" : c.trim().toUpperCase(Locale.ROOT).replace("<", "").replace(">", "");
        String[] p = s.split("/");
        if (p.length == 0) return ""; // «/» або «//» з ADIF — не падати
        String best = p[0];
        for (String x : p) if (x.length() > best.length()) best = x;
        return best;
    }

    // ------------------------------------------------------------ мережа

    static String get(String url, int readMs) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(8000);
        c.setReadTimeout(readMs);
        c.setRequestProperty("User-Agent", "FT8UA/" + App.VERSION);
        try { return read(c.getInputStream()); } finally { c.disconnect(); }
    }

    static String post(String url, String body) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(10000);
        c.setReadTimeout(60000);
        c.setDoOutput(true);
        c.setRequestMethod("POST");
        c.setRequestProperty("User-Agent", "FT8UA/" + App.VERSION);
        c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
        byte[] b = body.getBytes("UTF-8");
        c.setFixedLengthStreamingMode(b.length);
        try {
            java.io.OutputStream o = c.getOutputStream();
            o.write(b);
            o.close();
            int code = c.getResponseCode();
            if (code >= 400) { // 27.11 (UR5YPV, 403): показати, що саме відповів QRZ, а не лише код
                InputStream es = c.getErrorStream();
                String t = es == null ? "" : read(es).replaceAll("(?is)<(script|style)[^>]*>.*?</\\1>", " ").replaceAll("<[^>]*>", " ").replaceAll("\\s+", " ").trim(); // без CSS/JS сторінки
                throw new java.io.IOException("HTTP " + code + (t.isEmpty() ? "" : ": " + (t.length() > 160 ? t.substring(0, 160) : t)));
            }
            return read(c.getInputStream());
        } finally { c.disconnect(); }
    }

    static String read(InputStream in) throws Exception {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        byte[] b = new byte[16384];
        int n;
        while ((n = in.read(b)) > 0) o.write(b, 0, n);
        in.close();
        return new String(o.toByteArray(), "UTF-8");
    }

    static String enc(String s) { try { return URLEncoder.encode(s, "UTF-8"); } catch (Exception e) { return ""; } }

    static String tag(String x, String t) {
        Matcher m = Pattern.compile("<" + t + ">([^<]*)</" + t + ">", Pattern.CASE_INSENSITIVE).matcher(x);
        return m.find() ? m.group(1).trim() : "";
    }

    /** Відповідь логбука «RESULT=OK&COUNT=…&LOGIDS=…&ADIF=…» → поля (розбір і розкодування ADIF — {@link QrzResp}). */
    static Map<String, String> parseResp(String x) { return QrzResp.parse(x); }
    static String v(Map<String, String> m, String k) { String s = m.get(k); return s == null ? "" : s; }

    static String field(String rec, String name) {
        Matcher m = Pattern.compile("(?i)<" + Pattern.quote(name) + ":(\\d+)(:[^>]*)?>").matcher(rec);
        if (!m.find()) return "";
        int n = Integer.parseInt(m.group(1)), s = m.end();
        return rec.substring(s, Math.min(rec.length(), s + n)).trim();
    }
    static String shiftDay(String d8, int days) {
        try { java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("yyyyMMdd", Locale.ROOT); f.setTimeZone(java.util.TimeZone.getTimeZone("UTC")); return f.format(new java.util.Date(f.parse(d8).getTime() + days * 86400000L)); } catch (Throwable e) { return d8; }
    }
    static String confKey(String call, String date8, String time4) { return base(call) + "|" + date8 + "|" + time4; }

    boolean online() { Boolean on = app.lamp == null ? null : app.lamp.netKnown(); return on == null || on; }

    String errText(Throwable e) {
        if (!online()) return "Немає інтернету";
        String t = String.valueOf(e.getMessage()), l = t.toLowerCase(Locale.ROOT);
        if (l.contains("subscription") || l.contains("invalid") || l.contains("auth"))
            return "QRZ Logbook відмовив: " + t + " (потрібна підписка й правильний ключ API)";
        if (t.startsWith("HTTP 403") || t.startsWith("HTTP 401"))
            return "QRZ Logbook не пустив (" + t + "). Перевірте ключ API: QRZ.com → My Logbook → Settings → API Key, ключ має бути саме від логбука вашого позивного";
        return "Помилка QRZ Logbook: " + t;
    }

    // ------------------------------------------------------------ вхід XML і ключ

    /** Перевірити вхід і підписку XML; зберегти стан. Повертає рядок стану. */
    String check() {
        String st;
        boolean ok;
        try {
            String x = get(xmlUrl + "?username=" + enc(user()) + ";password=" + enc(get("qrz_pass")) + ";agent=FT8UA", 15000);
            String key = tag(x, "Key"), err = tag(x, "Error"), sub = tag(x, "SubExp");
            if (key.isEmpty()) { st = err.length() > 0 ? "помилка входу: " + err : "помилка входу"; ok = false; }
            else {
                put("qrz_sess", key);
                ok = sub.length() > 0 && !sub.toLowerCase(Locale.ROOT).contains("non-subscriber");
                st = ok ? "підписка XML до " + subDate(sub) : "без підписки XML — e-mail недоступний";
            }
        } catch (Throwable e) {
            st = online() ? "QRZ.com не відповідає" : "немає інтернету";
            ok = flag("qrz_ok", false);
        }
        put("qrz_ok", ok ? "1" : "0");
        put("qrz_status", st);
        return st;
    }

    static String subDate(String d) {
        String x = d == null ? "" : d.trim();
        Matcher m = Pattern.compile("(\\d{4})-(\\d{2})-(\\d{2})").matcher(x);
        if (m.find()) return m.group(3) + "." + m.group(2) + "." + m.group(1);
        m = Pattern.compile("(?i)(jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*\\s+(\\d{1,2})\\b.*?(\\d{4})").matcher(x); // QRZ: «Fri Nov 5 19:43:31 2027»
        if (m.find()) {
            int mo = "janfebmaraprmayjunjulaugsepoctnovdec".indexOf(m.group(1).toLowerCase(Locale.ROOT)) / 3 + 1;
            return String.format(Locale.ROOT, "%02d.%02d.%s", Integer.parseInt(m.group(2)), mo, m.group(3));
        }
        return x;
    }

    /** Ключ API логбука: STATUS. true — працює; запам'ятовує, чий логбук. */
    boolean checkKey() throws Exception {
        String k = key();
        if (k.isEmpty()) return false;
        Map<String, String> r = parseResp(post(bookUrl, "KEY=" + enc(k) + "&ACTION=STATUS"));
        boolean ok = "OK".equalsIgnoreCase(v(r, "RESULT"));
        put("qrz_book_ok", ok ? "1" : "0");
        String call = v(r, "CALLSIGN");
        if (ok && call.length() > 0) put("qrz_book_call", call.trim().toUpperCase(Locale.ROOT));
        return ok;
    }

    /** «Підключити»: нові дані входу. Порожній пароль/ключ — лишити збережений. */
    String setup(final String u, final String p, final String k) {
        String user = u == null ? "" : u.trim().toUpperCase(Locale.ROOT);
        put("qrz_user", user);
        put("qrz_conf_all", ""); // Н2: новий вхід — повне читання логбука при першій нагоді
        if (p != null && p.length() > 0) put("qrz_pass", p);
        put("qrz_sess", "");
        put("qrz_status", user.isEmpty() ? "" : "перевіряю…");
        final String old = key();
        final String nk = k == null || k.trim().isEmpty() ? old : k.trim();
        put("qrz_api", nk);
        if (nk.isEmpty()) put("qrz_up", "0");
        else if (!nk.equals(old) || !uploadOn()) { put("qrz_up_off_user", "0"); put("qrz_book_ok", "1"); }
        if (!nk.equals(old)) put("qrz_book_call", ""); // огляд 19.11 В1: власник нового ключа невідомий, доки STATUS не назве — інакше QSO пішли б у чужий логбук
        Report.ev("QRZ: дані входу змінено" + (nk.isEmpty() ? "" : ", є ключ API"));
        bg("ua-qrz-setup", new Runnable() { public void run() {
            if (user().length() > 0) app.note("QRZ.com: " + check());
            if (nk.length() > 0) {
                try { checkKey(); } catch (Throwable e) { Report.err("QRZ: перевірка ключа", e); }
                ensureUpload();
                String kh = String.valueOf(nk.hashCode());
                if (!kh.equals(get("qrz_dl_kh")) && bookOk() && bookKnown() && mine()) { put("qrz_dl_kh", kh); download(); } // увесь журнал з QRZ — при новому ключі
            }
        } });
        return user.isEmpty() && nk.isEmpty() ? "QRZ не підключено" : "Перевіряю QRZ.com…";
    }

    /** «Відключити»: стерти вхід, ключ, кеш e-mail. */
    String disconnect() {
        for (String k : SECRET) put(k, "");
        put("qrz_ok", "0"); put("qrz_status", ""); put("qrz_up", "0"); put("qrz_book_ok", "1"); put("qrz_book_call", "");
        app.db.exec("DELETE FROM settings WHERE key LIKE 'qrz_mail_%' OR key LIKE 'ua.qrz_%' OR key IN ('v1.qrzApiKey')");
        Report.ev("QRZ відключено");
        return "QRZ відключено";
    }

    /** Новий ключ = надсилання вмикається саме, якщо користувач його не вимикав. */
    void ensureUpload() {
        if (key().length() > 0 && !uploadOn() && !flag("qrz_up_off_user", false) && mine()) setUpload(true);
    }
    void setUpload(boolean on) {
        put("qrz_up", on ? "1" : "0");
        if (on) nextAuto = 0; // одразу досилаємо пропущене
        else if (get("qrz_pending_since").isEmpty() || get("qrz_pending_since").equals("0")) put("qrz_pending_since", String.valueOf(System.currentTimeMillis()));
    }
    String setUploadByUser(boolean on) {
        if (on && key().isEmpty()) return "!Спершу введіть ключ API логбука в «Підключення QRZ.com»";
        put("qrz_up_off_user", on ? "0" : "1");
        setUpload(on);
        return "";
    }

    // ------------------------------------------------------------ журнал ↔ логбук

    static final class Rec { String call, date, time, adif; }

    static String adiF(String tag, Object o) {
        String v = o == null ? "" : String.valueOf(o).trim();
        if (v.isEmpty()) return "";
        try { return "<" + tag + ":" + v.getBytes("UTF-8").length + ">" + v + " "; } catch (Exception e) { return ""; }
    }

    /** QSO журналу з дати since (yyyyMMdd; "" — усі), лише власний позивний, без тестових. */
    List<Rec> local(String since, long onlyId) {
        List<Rec> out = new ArrayList<Rec>();
        String my = base(app.qso.myCall);
        List<Object[]> rows = app.db.query("SELECT call, grid, mode, submode, rst_sent, rst_rcvd, qso_date, time_on, qso_date_off, time_off, band, freq, station_callsign, my_grid, comment FROM qso"
                + " WHERE deleted = 0 AND qso_date >= ? AND (comment IS NULL OR comment <> ?)" + (onlyId > 0 ? " AND id = " + onlyId : "") + " ORDER BY qso_date, time_on", since, TestAir.MARK);
        for (Object[] r : rows) {
            String call = App.s(r[0]).toUpperCase(Locale.ROOT), date = App.s(r[6]).replaceAll("[^0-9]", ""), time = App.s(r[7]).replaceAll("[^0-9]", "");
            if (call.length() < 3 || date.length() < 8 || time.length() < 4) continue;
            String st = App.s(r[12]).toUpperCase(Locale.ROOT);
            if (my.length() > 0 && st.length() > 0 && !base(st).equals(my)) continue;
            String freq = App.s(r[11]);
            try { if (freq.length() > 0 && freq.indexOf('.') < 0) freq = String.format(Locale.US, "%.6f", Long.parseLong(freq) / 1e6); } catch (Throwable ignored) { }
            String cm = App.s(r[14]);
            if (cm.isEmpty() || cm.matches("(?i)^(distance: [^,]*, )?(qso|swl) by ft8(cn|ua)$")) cm = App.qsoSign(App.s(r[13]), App.s(r[1]), cm); // підпис «Distance: N km, QSO by FT8UA», як в 1.0 (автор 13.11: «зникли підписи у QSO»)
            StringBuilder a = new StringBuilder();
            a.append(adiF("call", call)).append(adiF("gridsquare", r[1])).append(adiF("mode", r[2])).append(adiF("submode", r[3]))
                    .append(adiF("rst_sent", r[4])).append(adiF("rst_rcvd", r[5])).append(adiF("qso_date", date)).append(adiF("time_on", time))
                    .append(adiF("qso_date_off", r[8])).append(adiF("time_off", r[9])).append(adiF("band", r[10])).append(adiF("freq", freq))
                    .append(adiF("station_callsign", st)).append(adiF("my_gridsquare", r[13])).append(adiF("comment", cm)).append("<eor>");
            Rec x = new Rec();
            x.call = call; x.date = date.substring(0, 8); x.time = time; x.adif = a.toString();
            out.add(x);
        }
        return out;
    }

    static String ymd(long ms, boolean dash) {
        SimpleDateFormat f = new SimpleDateFormat(dash ? "yyyy-MM-dd" : "yyyyMMdd", Locale.ROOT);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        return f.format(new Date(ms));
    }

    /** QSO з логбука QRZ (з дати from, або весь): ключі позивний|дата|час; підтвердження — одразу в журнал. */
    Set<String> remote(String from) throws Exception {
        String k = key();
        Set<String> out = new HashSet<String>(), conf = new HashSet<String>();
        long after = 0;
        boolean between = from != null;
        for (int page = 0; page < 2000; page++) {
            String opt = "MAX:250,AFTERLOGID:" + after + (between ? ",BETWEEN:" + from + "+" + ymd(System.currentTimeMillis() + 86400000L, true) : "");
            Map<String, String> r = parseResp(post(bookUrl, "KEY=" + enc(k) + "&ACTION=FETCH&OPTION=" + enc(opt)));
            String res = v(r, "RESULT"), reason = v(r, "REASON");
            if (!"OK".equalsIgnoreCase(res)) {
                if (reason.toLowerCase(Locale.ROOT).contains("no log entries") || "0".equals(r.get("COUNT"))) break;
                if (between && page == 0) { between = false; page = -1; continue; }
                throw new Exception(reason.length() > 0 ? reason : res);
            }
            String adif = v(r, "ADIF");
            collectConfirmed(adif, conf);
            int n = 0;
            for (String rec : adif.split("(?i)<eor>")) {
                String d = field(rec, "qso_date").replaceAll("[^0-9]", ""), t = field(rec, "time_on").replaceAll("[^0-9]", ""), call = field(rec, "call");
                if (call.isEmpty()) continue;
                n++;
                if (d.length() >= 8 && t.length() >= 4) out.add(confKey(call, d.substring(0, 8), t.substring(0, 4)));
            }
            long maxId = maxId(after, r, adif);
            if (n < 250 || maxId <= after) break;
            after = maxId;
        }
        addConfirmed(conf);
        return out;
    }

    static long maxId(long after, Map<String, String> r, String adif) {
        long maxId = after;
        for (String id : v(r, "LOGIDS").split(",")) try { maxId = Math.max(maxId, Long.parseLong(id.trim())); } catch (Throwable ignored) { }
        Matcher lm = Pattern.compile("(?i)<app_qrzlog_logid:\\d+>(\\d+)").matcher(adif);
        while (lm.find()) try { maxId = Math.max(maxId, Long.parseLong(lm.group(1))); } catch (Throwable ignored) { }
        return maxId;
    }

    static void collectConfirmed(String adif, Set<String> out) {
        for (String rec : adif.split("(?i)<eor>")) {
            if (!field(rec, "app_qrzlog_status").toUpperCase(Locale.ROOT).startsWith("C")) continue;
            String d = field(rec, "qso_date").replaceAll("[^0-9]", ""), t = field(rec, "time_on").replaceAll("[^0-9]", "");
            if (d.length() >= 8 && t.length() >= 4) out.add(confKey(field(rec, "call"), d.substring(0, 8), t.substring(0, 4)));
        }
    }

    /** Підтвердження QRZ → журнал (qsl_rcvd = 2, якщо ще не підтверджено). */
    int addConfirmed(Set<String> conf) {
        if (conf == null || conf.isEmpty()) return 0;
        final List<Object[]> hit = new ArrayList<Object[]>();
        for (Object[] r : app.db.query("SELECT id, call, qso_date, time_on FROM qso WHERE deleted = 0 AND qsl_rcvd = 0")) {
            String d = App.s(r[2]).replaceAll("[^0-9]", ""), t = App.s(r[3]).replaceAll("[^0-9]", "");
            if (d.length() >= 8 && t.length() >= 4 && conf.contains(confKey(App.s(r[1]), d.substring(0, 8), t.substring(0, 4)))) hit.add(r);
        }
        int n = hit.size();
        if (n > 0) app.db.tx(new Runnable() { public void run() { // Н2: одна транзакція замість UPDATE поштучно
            long now = app.cycle.now();
            for (Object[] r : hit) app.db.exec("UPDATE qso SET qsl_rcvd = 2, updated_at = ? WHERE id = ?", now, r[0]);
        } });
        if (n > 0) { app.qsoSeq++; Report.ev("QRZ: нових підтверджень " + n); }
        return n;
    }

    static boolean present(Set<String> have, Rec r) {
        String t = r.time.replaceAll("[^0-9]", "");
        if (t.length() < 4) return false;
        int min;
        try { min = Integer.parseInt(t.substring(0, 2)) * 60 + Integer.parseInt(t.substring(2, 4)); } catch (Throwable e) { return false; }
        for (int d = -2; d <= 2; d++) {
            int m = min + d, sh = m < 0 ? -1 : m >= 1440 ? 1 : 0; // огляд 19.11 Д3q: через північ — сусідня дата
            m = (m + 1440) % 1440;
            if (have.contains(confKey(r.call, sh == 0 ? r.date : shiftDay(r.date, sh), String.format(Locale.US, "%02d%02d", m / 60, m % 60)))) return true;
        }
        return false;
    }

    /** QSO журналу, яких немає в QRZ (days = 0 — увесь журнал). */
    List<Rec> missing(int days) throws Exception {
        if (!running.compareAndSet(false, true)) throw new Exception("Звірка з QRZ уже йде");
        try {
            String since = days > 0 ? ymd(System.currentTimeMillis() - days * 86400000L, false) : "";
            List<Rec> loc = local(since, 0);
            if (loc.isEmpty()) return loc;
            Set<String> have = remote(days > 0 ? ymd(System.currentTimeMillis() - (days + 1) * 86400000L, true) : null);
            List<Rec> out = new ArrayList<Rec>();
            for (Rec r : loc) if (!present(have, r)) out.add(r);
            return out;
        } finally { running.set(false); }
    }

    /** Надіслати (не більше max); прийняті QRZ (дублікат — теж прийнятий). */
    int upload(List<Rec> list, int max) throws Exception {
        String k = key();
        int ok = 0, sent = 0;
        for (Rec r : list) {
            if (sent >= max) break;
            sent++;
            Map<String, String> m = parseResp(post(bookUrl, "KEY=" + enc(k) + "&ACTION=INSERT&ADIF=" + enc(r.adif)));
            String res = v(m, "RESULT"), reason = v(m, "REASON").toLowerCase(Locale.ROOT);
            if ("OK".equalsIgnoreCase(res) || "REPLACE".equalsIgnoreCase(res) || reason.contains("duplicate")) ok++;
            else if (reason.contains("invalid api key") || reason.contains("subscription") || reason.contains("auth")) throw new Exception(m.get("REASON"));
            else Report.ev("QRZ Logbook: відхилено " + r.call + " " + r.date + " — " + v(m, "REASON"));
        }
        return ok;
    }

    boolean canSend() { return !app.dev.active() && key().length() > 0 && bookOk() && bookKnown() && mine(); }

    /** Нове QSO в журналі: одразу в QRZ (≈20 с як 1.0), або запам'ятати, звідки досилати. */
    void onQso(final long id) {
        if (app.dev.active() || key().isEmpty() || !mine()) return;
        if (!uploadOn() || !bookKnown()) { // Н3: власник логбука ще невідомий — досилка після перевірки ключа
            if (get("qrz_pending_since").isEmpty() || get("qrz_pending_since").equals("0")) put("qrz_pending_since", String.valueOf(System.currentTimeMillis()));
            return;
        }
        bg("ua-qrz-insert", new Runnable() { public void run() {
            try {
                List<Rec> one = local("", id);
                if (!one.isEmpty() && upload(one, 1) == 0) nextAuto = System.currentTimeMillis() + 120000;
                else if (!one.isEmpty()) Report.ev("QRZ Logbook: " + one.get(0).call + " надіслано");
            } catch (Throwable e) { nextAuto = System.currentTimeMillis() + 120000; Report.ev("QRZ Logbook: " + errText(e)); }
        } });
    }

    int windowDays() {
        long since = (long) App.num(get("qrz_pending_since"), 0);
        if (since <= 0) return AUTO_DAYS;
        return Math.max(AUTO_DAYS, (int) ((System.currentTimeMillis() - since) / 86400000L) + 2);
    }

    /** Раз на секунду з App: автоматична досилка (кожні 30 хв) і підтвердження (кожні 15 хв). */
    void tick(long now) {
        if (app.dev.active() || key().isEmpty() || !online()) return;
        if (!bookKnown()) { // Н3: «Підключити» без інтернету — перевіряти ключ, доки не дізнаємось власника логбука
            if (now >= nextKey) { nextKey = now + KEY_EVERY; bg("ua-qrz-key", new Runnable() { public void run() { try { checkKey(); } catch (Throwable e) { Report.ev("QRZ: перевірка ключа — " + errText(e)); } } }); }
            return;
        }
        if (now >= nextAuto && !running.get()) {
            nextAuto = now + EVERY;
            ensureUpload();
            if (uploadOn() && canSend()) bg("ua-qrz-sync", new Runnable() { public void run() { autoOnce(); } });
        } else if (now >= nextConf && !running.get() && !confBusy && bookOk() && mine()) {
            nextConf = now + CONF_EVERY;
            final boolean all = fullDue(System.currentTimeMillis());
            confBusy = true;
            bg("ua-qrz-conf", new Runnable() { public void run() {
                try { if (all) { remote(null); put("qrz_conf_all", String.valueOf(System.currentTimeMillis())); } else remote(ymd(System.currentTimeMillis() - 31L * 86400000L, true)); }
                catch (Throwable e) { Report.err("QRZ: підтвердження", e); } finally { confBusy = false; }
            } });
        }
    }

    /** Н2: час повного читання логбука (збережено — і після перезапуску не раніше, ніж за добу). */
    boolean fullDue(long now) { long last = (long) App.num(get("qrz_conf_all"), 0); return last <= 0 || last > now || now - last > CONF_ALL_EVERY; }

    void autoOnce() {
        try {
            boolean catchUp = App.num(get("qrz_pending_since"), 0) > 0;
            List<Rec> miss = missing(windowDays());
            int n = miss.isEmpty() ? 0 : upload(miss, catchUp ? Integer.MAX_VALUE : AUTO_MAX);
            if (catchUp) put("qrz_pending_since", "0"); // огляд 19.11 Д2q: усе спробувано без збою мережі/ключа (інакше — виняток вище); відхилені QRZ — не причина досилки назавжди
            if (n > 0 && (catchUp || n > 2)) app.note("QRZ Logbook: досилано QSO: " + n);
        } catch (Throwable e) { Report.ev("QRZ auto: " + errText(e)); }
    }

    /** «Перевірити» ключ. */
    String keyCheckNow() {
        try { return checkKey() ? "QRZ Logbook: ключ API працює" : "QRZ Logbook: ключ API не працює (потрібна підписка або перевірте ключ)"; }
        catch (Throwable e) { return online() ? "QRZ Logbook: ключ API не працює (потрібна підписка або перевірте ключ)" : "Немає інтернету"; }
    }

    /** «Вивантажити»: крок 1 — звірка (повертає список), крок 2 — надіслати. */
    volatile List<Rec> pendingManual;
    String manualCheck() {
        if (!mine()) return "!" + why();
        if (key().isEmpty()) return "!Спершу введіть ключ API логбука в «Підключення QRZ.com»";
        if (running.get()) return "!Звірка з QRZ уже йде";
        if (!bookKnown()) { try { checkKey(); } catch (Throwable e) { return "!" + errText(e); } if (!bookKnown()) return "!Ключ API не перевірено — QRZ не назвав власника логбука"; if (!mine()) return "!" + why(); }
        try {
            List<Rec> m = missing(0);
            if (m.isEmpty()) return "!Усі QSO журналу вже є в QRZ Logbook";
            pendingManual = m;
            return null;
        } catch (Throwable e) { return "!" + errText(e); }
    }
    String manualList() {
        StringBuilder sb = new StringBuilder();
        List<Rec> m = pendingManual;
        for (int i = 0; m != null && i < Math.min(8, m.size()); i++) {
            Rec r = m.get(i);
            sb.append(r.call).append("  ").append(r.date.substring(6, 8)).append('.').append(r.date.substring(4, 6)).append('.').append(r.date.substring(0, 4))
                    .append(' ').append(r.time.substring(0, 2)).append(':').append(r.time.substring(2, 4)).append('\n');
        }
        if (m != null && m.size() > 8) sb.append("…");
        return sb.toString().trim();
    }
    void manualSend() {
        final List<Rec> m = pendingManual;
        pendingManual = null;
        if (m == null || m.isEmpty()) return;
        bg("ua-qrz-send", new Runnable() { public void run() {
            try { app.note("Надіслано в QRZ Logbook: " + upload(m, Integer.MAX_VALUE) + " з " + m.size()); }
            catch (Throwable e) { app.note(errText(e)); }
        } });
    }

    /** Увесь журнал з QRZ Logbook → журнал програми (сторінками по 250). */
    String download() {
        final String k = key();
        if (k.isEmpty()) return "Спершу введіть ключ API логбука в «Підключення QRZ.com»";
        if (downloading) return "Журнал з QRZ уже завантажується";
        downloading = true;
        bg("ua-qrz-dl", new Runnable() { public void run() {
            String msg;
            File f = null;
            Writer w = null;
            try {
                f = File.createTempFile("ua_qrz_log", ".adi");
                w = new OutputStreamWriter(new FileOutputStream(f), "UTF-8");
                w.write("QRZ Logbook export via FT8UA\n<adif_ver:5>3.1.4 <programid:5>FT8UA <eoh>\n");
                long after = 0;
                int got = 0;
                Set<String> conf = new HashSet<String>();
                for (int page = 0; page < 2000; page++) {
                    String x = post(bookUrl, "KEY=" + enc(k) + "&ACTION=FETCH&OPTION=" + enc("MAX:250,AFTERLOGID:" + after));
                    Map<String, String> r = parseResp(x);
                    if (!"OK".equalsIgnoreCase(v(r, "RESULT"))) {
                        String reason = r.containsKey("REASON") ? r.get("REASON") : x.length() > 120 ? x.substring(0, 120) : x;
                        if (got == 0 && !reason.toLowerCase(Locale.ROOT).contains("no log entries")) throw new Exception(reason);
                        break;
                    }
                    String adif = v(r, "ADIF");
                    int n = 0;
                    Matcher em = Pattern.compile("(?i)<eor>").matcher(adif);
                    while (em.find()) n++;
                    if (page == 0) Report.ev("QRZ: завантаження — відповідь " + x.length() + " байт, COUNT " + v(r, "COUNT") + ", записів " + n);
                    if (n == 0 && got == 0 && App.num(v(r, "COUNT"), 0) > 0) { // QRZ каже «є», а розібрати не вдалося — не «порожньо»
                        String sn = adif.length() > 60 ? adif.substring(0, 60) : adif;
                        Report.ev("QRZ: ADIF не розпізнано, початок: " + sn);
                        throw new Exception("QRZ повернув " + v(r, "COUNT") + " QSO, але програма не змогла їх розібрати — надішліть звіт розробнику");
                    }
                    int eoh = adif.toLowerCase(Locale.ROOT).indexOf("<eoh>");
                    String recs = eoh >= 0 ? adif.substring(eoh + 5) : adif;
                    collectConfirmed(recs, conf);
                    w.write(recs);
                    w.write("\n");
                    got += n;
                    long maxId = maxId(after, r, adif);
                    if (n < 250 || maxId <= after) break;
                    after = maxId;
                }
                w.close();
                w = null;
                if (got == 0) msg = "У QRZ Logbook QSO немає";
                else {
                    AdiImport.Result res = new AdiImport(app.db, app.store, app.qso.myCall, app.cycle.now()).run(f, null);
                    msg = "З QRZ: " + got + " QSO · нових " + res.added + ", оновлено " + res.updated + (res.errors > 0 ? ", помилок " + res.errors : "");
                    put("qrz_dl_at", String.valueOf(System.currentTimeMillis()));
                    addConfirmed(conf);
                    app.qsoSeq++;
                    app.worked.refresh(true);
                }
            } catch (Throwable e) {
                msg = !online() ? "Немає інтернету" : errText(e);
            } finally { // файл закрито й на помилці мережі — інакше на Windows тимчасовий файл не видаляється
                if (w != null) try { w.close(); } catch (Throwable ignored) { }
                downloading = false;
                if (f != null) f.delete();
            }
            app.note(msg);
        } });
        return "Завантажую журнал з QRZ…";
    }

    static void bg(String name, Runnable r) { Bg.start(r, name); }
}
