package ua.ft8ua.core;

import java.util.List;
import java.util.Locale;

/**
 * Режим змагань FT Roundup (як у WSJT-X «Особливий вид активності → FT Roundup», номер «DX»): окремий журнал змагань
 * (основний журнал теж отримує QSO, як завжди), наскрізні номери, повтори на діапазоні, звіт Cabrillo 3.0.
 */
public final class Contest {
    final App app;
    Contest(App app) { this.app = app; }

    private volatile boolean tableOk = false;
    void table() {
        if (tableOk) return;
        app.db.exec("CREATE TABLE IF NOT EXISTS contest_qso (id INTEGER PRIMARY KEY AUTOINCREMENT, cid TEXT NOT NULL, call TEXT NOT NULL,"
                + " band TEXT, freq_khz INTEGER, mode TEXT, qso_date TEXT, time_on TEXT, rst_s TEXT, stx INTEGER, rst_r TEXT, srx INTEGER, grid TEXT, created_at INTEGER, xr TEXT)");
        try { app.db.exec("ALTER TABLE contest_qso ADD COLUMN xr TEXT"); } catch (Throwable ignored) { } // старі бази (до 13.11) — без xr
        tableOk = true;
    }

    /** Повтори поточних змагань «ПОЗИВНИЙ|діапазон» — кеш для екрана (мітка «ПОВТОР» на кожному оновленні) і автопілота. */
    private volatile java.util.Set<String> dupes = null;
    private synchronized java.util.Set<String> dupes() { // скидається лише в start() (новий cid); synchronized — огляд 19.11 Д4: старіший набір не затирає новий
        java.util.Set<String> d = dupes;
        if (d != null) return d;
        String c = cid();
        d = java.util.Collections.synchronizedSet(new java.util.HashSet<String>());
        try { table(); for (Object[] r : app.db.query("SELECT call, band FROM contest_qso WHERE cid = ?", c)) d.add(r[0] + "|" + r[1]); } catch (Throwable e) { Report.err("змагання: повтори", e); }
        dupes = d;
        return d;
    }

    boolean on() { return "1".equals(app.setting("contest.on", "0")); }
    String cid() { String c = app.setting("contest.id", ""); if (c.isEmpty()) { c = App.utcDate(System.currentTimeMillis()); app.set("contest.id", c); } return c; }
    /** Назва змагань у Cabrillo; стара типова «FT8-RU» (до 13.11, «RU» читалось як Росія) → ARRL-RTTY, як у WSJT-X. */
    String title() { String t = app.setting("contest.title", "ARRL-RTTY").trim(); return t.isEmpty() || t.equalsIgnoreCase("FT8-RU") ? "ARRL-RTTY" : t; }
    String name() { String n = app.setting("contest.name", "UKR").trim().toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", ""); return n.length() > 4 ? n.substring(0, 4) : n; }

    /** Налаштування → двигун QSO. */
    void apply() {
        app.qso.contest = on();
        app.qso.contestName = name();
        app.qso.contestNo = Math.max(1, (int) App.num(app.setting("contest.no", "1"), 1));
    }

    /** Нові змагання: окремий журнал з нуля, номер 0001. */
    String start() {
        table();
        String c = App.utcDate(System.currentTimeMillis()) + "_" + (System.currentTimeMillis() / 1000 % 100000);
        app.set("contest.id", c);
        app.set("contest.no", "1");
        dupes = null;
        setOn(true);
        Report.ev("Змагання: почато " + c);
        return "Змагання почато: номер 0001";
    }

    /** Розділ «Змагання» в Опціях відкрито (типово прихований). */
    boolean unlocked() { return "1".equals(app.setting("contest.unlocked", "0")); }

    /** Команди: contestnew — нові змагання; contestshow / contesthide — показати / сховати розділ (не ховається, поки режим увімкнено). */
    String cmd(String c) {
        if (c.equals("contestshow")) { app.set("contest.unlocked", "1"); return App.ok(true, "Розділ «Змагання» відкрито — внизу Опцій"); }
        if (c.equals("contesthide")) { if (app.qso.contest) return App.ok(false, "Спершу вимкніть режим змагань"); app.set("contest.unlocked", "0"); return App.ok(true, "Розділ «Змагання» сховано"); }
        return App.ok(true, start());
    }

    /** Опції розділу «Змагання» (x.contest…); null — невідомий ключ. */
    String set(String k, String v) {
        if (k.equals("x.contest")) { String f = setOn("1".equals(v) || "true".equals(v)); return App.ok(true, (app.qso.contest ? "Режим змагань: " + status() : "Режим змагань вимкнено") + f); }
        if (k.equals("x.contest_name")) { app.set("contest.name", v.trim().toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "")); apply(); return App.ok(true, name()); }
        if (k.equals("x.contest_freq")) { String f = v.trim().replace(',', '.'); app.set("contest.freq", f); long c = customHz(); return App.ok(true, f.isEmpty() ? "Частота змагань — стандартна" : c > 0 ? "Частота змагань " + Bands.mhz(c) + " МГц" : "Невірна частота: вкажіть кГц, напр. 7080"); }
        if (k.equals("x.contest_cat") || k.equals("x.contest_loc") || k.equals("x.contest_title")) { app.set("contest." + k.substring(10), v.trim().toUpperCase(Locale.ROOT)); return App.ok(true, ""); }
        return null;
    }

    /** Своя частота змагань (Опції, кГц, напр. 7080); 0 — не задано. */
    long customHz() { double k = App.num(app.setting("contest.freq", "").replace(',', '.'), 0); return k >= 1800 && k <= 450000 ? Math.round(k * 1000) : 0; }

    /** Увімкнути / вимкнути режим. Частота: своя частота змагань, якщо задана; інакше на 40 і 80 м — 7,077 / 3,576.
     *  Перемикаємо лише зі стандартної FT8-частоти діапазону: якщо оператор стоїть на своїй (нестандартній) частоті — не чіпаємо (автор 13.11).
     *  При вимкненні — назад (як була або ★ діапазону). */
    String setOn(boolean on) {
        app.set("contest.on", on ? "1" : "0");
        apply();
        long hz = app.qso.band;
        String m = Bands.meters(hz);
        if (on) {
            long cu = customHz();
            long c = cu > 0 ? cu : Bands.contestHz(m);
            boolean standard = hz == Bands.mainHz(m);
            if (c > 0 && c != hz && (cu > 0 || (standard && "FT8".equals(Bands.modeOf(hz))))) { app.set("contest.prev", String.valueOf(hz)); app.applyBand(c, true); return " · частота змагань " + Bands.mhz(c) + " МГц"; }
            if (c > 0 && c != hz) return " · лишаю вашу частоту " + Bands.mhz(hz) + " МГц";
        } else if (Bands.isContestHz(hz) || (customHz() > 0 && hz == customHz())) {
            long p = (long) App.num(app.setting("contest.prev", "0"), 0);
            if (p <= 0 || !Bands.meters(p).equals(m)) p = Bands.mainHz(m);
            if (p > 0) { app.applyBand(p, true); return " · частота " + Bands.mhz(p) + " МГц"; }
        }
        return "";
    }

    /** Повтор у цих змаганнях: та сама станція на тому ж діапазоні (на іншому — можна, як у WSJT-X). */
    boolean dupe(String call, String band) {
        if (call == null || call.length() < 3) return false;
        return dupes().contains(call.replace("<", "").replace(">", "") + "|" + band);
    }

    void log(QsoEngine.Qso q, String date, String time) {
        if (q.stx <= 0) return;
        app.set("contest.no", String.valueOf(app.qso.contestNo)); // огляд 19.11 Д3: номер зберегти одразу — збій запису не повторить відданий номер
        try {
            table();
            String call = q.call.replace("<", "").replace(">", "");
            String xr = q.xr != null && !q.xr.isEmpty() ? q.xr : q.srx > 0 ? String.format(Locale.ROOT, "%04d", q.srx) : "";
            app.db.exec("INSERT INTO contest_qso (cid, call, band, freq_khz, mode, qso_date, time_on, rst_s, stx, rst_r, srx, grid, created_at, xr) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                    cid(), call, Bands.meters(q.band), q.band / 1000, q.mode, date, time, q.rstS, q.stx, q.rstR, q.srx, q.grid, System.currentTimeMillis(), xr);
            dupes().add(call + "|" + Bands.meters(q.band));
            app.set("contest.no", String.valueOf(app.qso.contestNo));
            Report.ev("Змагання: QSO " + q.call + " " + q.rstS + " " + String.format(Locale.ROOT, "%04d", q.stx) + " / " + q.rstR + " " + (xr.isEmpty() ? "?" : xr));
        } catch (Throwable e) { Report.ev("Змагання: не записано " + q.call + ": " + e); }
    }

    int count() { try { table(); List<Object[]> r = app.db.query("SELECT count(*) FROM contest_qso WHERE cid = ?", cid()); return r.isEmpty() ? 0 : ((Number) r.get(0)[0]).intValue(); } catch (Throwable e) { return 0; } }

    /** Н6: заявлений результат — QSO без повторів (той самий позивний на тому ж діапазоні). */
    int score() { try { table(); List<Object[]> r = app.db.query("SELECT count(*) FROM (SELECT DISTINCT call, band FROM contest_qso WHERE cid = ?)", cid()); return r.isEmpty() ? 0 : ((Number) r.get(0)[0]).intValue(); } catch (Throwable e) { return 0; } }

    /** Н7: значення поля заголовка Cabrillo — один рядок (без CR/LF), не довше 120 знаків. */
    static String hd(Object o) { String v = String.valueOf(o).replaceAll("[\\r\\n\\t]+", " ").trim(); return v.length() > 120 ? v.substring(0, 120) : v; }

    /** Рядок стану для екрана: «UKR · № 0013 · 12 QSO». */
    String status() { return name() + " · № " + String.format(Locale.ROOT, "%04d", app.qso.contestNo) + " · " + count() + " QSO"; }

    /**
     * Звіт Cabrillo 3.0 — рядок у рядок як WSJT-X 2.7 (widgets/ExportCabrillo.cpp, models/CabrilloLog.cpp):
     * той самий порядок заголовка (типові значення — як у вікні WSJT-X: CONTEST ARRL-RTTY, ONE, NON-ASSISTED, ALL),
     * рядки «QSO: частота DG дата час мій_позивний(12) обмін_даний(13) позивний(12) обмін_прийнятий(13)»;
     * частота — шкала трансивера в кГц (6 м і вище — назва діапазону: 50, 144, 432…), режим завжди DG, час — кінець QSO (UTC).
     * Рядки — CRLF (як WSJT-X у Windows).
     */
    String cabrillo() {
        table();
        StringBuilder b = new StringBuilder();
        String cat = app.setting("contest.cat", "SINGLE-OP ALL");
        String[] c = cat.split(" ");
        double pw = App.num(app.setting("tx_pwr", "0"), 0);
        String my = app.qso.myCall;
        b.append("START-OF-LOG:3.0\r\n");
        b.append("LOCATION: ").append(hd(app.setting("contest.loc", "SU"))).append("\r\n");
        b.append("CONTEST: ").append(hd(title())).append("\r\n");
        b.append("CALLSIGN: ").append(hd(my)).append("\r\n");
        b.append("CATEGORY-OPERATOR: ").append(hd(c[0])).append("\r\n");
        b.append("CATEGORY-TRANSMITTER: ONE\r\n");
        b.append("CATEGORY-POWER: ").append(pw > 100 ? "HIGH" : pw > 5 || pw <= 0 ? "LOW" : "QRP").append("\r\n");
        b.append("CATEGORY-ASSISTED: ").append(hd(app.setting("contest.assisted", "NON-ASSISTED"))).append("\r\n");
        b.append("CATEGORY-BAND: ").append(hd(c.length > 1 ? c[1] : "ALL")).append("\r\n");
        b.append("CLAIMED-SCORE: ").append(score()).append("\r\n");
        b.append("OPERATORS: ").append(hd(app.setting("contest.ops", my))).append("\r\n");
        b.append("CLUB: ").append(hd(app.setting("contest.club", ""))).append("\r\n");
        b.append("NAME: ").append(hd(app.setting("contest.opname", ""))).append("\r\n");
        b.append("ADDRESS: ").append(hd(app.setting("contest.addr1", ""))).append("\r\n");
        b.append("ADDRESS: ").append(hd(app.setting("contest.addr2", ""))).append("\r\n");
        for (Object[] r : app.db.query("SELECT freq_khz, qso_date, time_on, rst_s, stx, call, rst_r, srx, xr FROM contest_qso WHERE cid = ? ORDER BY id", cid())) {
            String d = String.valueOf(r[1]), t = String.valueOf(r[2]);
            String xr = r[8] == null || String.valueOf(r[8]).isEmpty() ? String.format(Locale.ROOT, "%04d", ((Number) r[7]).intValue()) : String.valueOf(r[8]);
            String sent = r[3] + " " + String.format(Locale.ROOT, "%04d", ((Number) r[4]).intValue());
            String rcvd = (r[6] == null || String.valueOf(r[6]).isEmpty() ? "599" : String.valueOf(r[6])) + " " + xr;
            b.append(String.format(Locale.ROOT, "QSO: %5s DG %s-%s-%s %s %-12s %-13s %-12s %-13s\r\n",
                    freq(((Number) r[0]).longValue()), d.substring(0, 4), d.substring(4, 6), d.substring(6, 8), t.length() >= 4 ? t.substring(0, 4) : t,
                    my, sent, r[5], rcvd));
        }
        b.append("END-OF-LOG:\r\n");
        return b.toString();
    }

    /** Частота для Cabrillo як у WSJT-X: до 6 м — кГц, 6 м і вище — назва діапазону. */
    static String freq(long khz) {
        String m = Bands.meters(khz * 1000);
        String[][] v = {{"6m", "50"}, {"4m", "70"}, {"2m", "144"}, {"1.25m", "222"}, {"70cm", "432"}, {"33cm", "902"}, {"23cm", "1.2G"}, {"13cm", "2.3G"}, {"9cm", "3.4G"}, {"6cm", "5.7G"}, {"3cm", "10G"}};
        for (String[] x : v) if (x[0].equals(m)) return x[1];
        return String.valueOf(khz);
    }

    String fileName() { return (app.qso.myCall.isEmpty() ? "FT8UA" : app.qso.myCall.replace('/', '_')) + "_" + name() + "_" + cid() + ".cbr"; }
}
