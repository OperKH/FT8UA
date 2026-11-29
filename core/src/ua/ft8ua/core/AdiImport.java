package ua.ft8ua.core;

import ua.ft8ua.core.db.Db;
import ua.ft8ua.core.db.LogStore;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.*;
import java.util.*;

/**
 * Імпорт журналу ADI потоком (журнали на сотні тисяч QSO), правила як 1.0:
 * довжина поля в символах або в байтах UTF-8; файли Windows-1251 (не UTF-8) — як cp1251; SUBMODE → MODE (MFSK+FT4 → FT4),
 * USB/LSB → SSB; діапазон — за частотою, якщо позначки немає або вона не збігається; час HHMM збігається з наявним
 * HHMMSS; записи без нормального позивного чи дати — помилки; журнал іншої станції (STATION_CALLSIGN / OPERATOR /
 * MY_CALL ≠ мій) — пропускається; наявне QSO не дублюється, а підтвердження QSL/LoTW з файлу дописуються («оновлено»);
 * DXCC від логера записується.
 */
public final class AdiImport {
    public static final class Result {
        public int added, updated, errors, foreign;
        public String foreignCall = "";
        public final List<String> errSamples = new ArrayList<String>();
        @Override public String toString() {
            return "нових " + added + ", оновлено " + updated + ", помилок " + errors + (foreign > 0 ? ", пропущено записів іншої станції (" + foreignCall + "): " + foreign : "");
        }
    }

    public interface Progress { void pct(int p); }

    final Db db;
    final LogStore store;
    final String myCall;
    final long now;

    public AdiImport(Db db, LogStore store, String myCall, long now) { this.db = db; this.store = store; this.myCall = myCall == null ? "" : myCall.trim().toUpperCase(Locale.ROOT); this.now = now; }

    /** Чи файл — правильний UTF-8 (інакше Windows-1251, як 1.0). */
    static boolean utf8(File f) throws IOException {
        CharsetDecoder d = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT);
        InputStream in = new BufferedInputStream(new FileInputStream(f), 1 << 16);
        try {
            Reader r = new InputStreamReader(in, d);
            char[] b = new char[1 << 15];
            while (r.read(b) > 0) { }
            return true;
        } catch (CharacterCodingException e) {
            return false;
        } finally { in.close(); }
    }

    public Result run(File f, Progress pr) throws IOException {
        Charset cs = utf8(f) ? StandardCharsets.UTF_8 : Charset.forName("windows-1251");
        final long total = Math.max(1, f.length());
        final long[] pos = {0};
        InputStream raw = new FilterInputStream(new BufferedInputStream(new FileInputStream(f), 1 << 16)) {
            @Override public int read() throws IOException { int r = super.read(); if (r >= 0) pos[0]++; return r; }
            @Override public int read(byte[] b, int o, int l) throws IOException { int r = super.read(b, o, l); if (r > 0) pos[0] += r; return r; }
        };
        final Reader rd = new InputStreamReader(raw, cs);
        final Result res = new Result();
        final int[] lastPct = {-1};
        final IOException[] err = {null};
        final Progress p = pr;
        try {
            // пачками по 2000 записів у транзакції
            final boolean[] eof = {false}, skip = {false};
            final StringBuilder rec = new StringBuilder(1024);
            final char[] buf = new char[1 << 15];
            final int[] bufN = {0}, bufI = {0};
            while (!eof[0]) {
                db.tx(new Runnable() {
                    public void run() {
                        int inTx = 0;
                        try {
                            while (inTx < 2000) {
                                if (bufI[0] >= bufN[0]) {
                                    bufN[0] = rd.read(buf);
                                    bufI[0] = 0;
                                    if (bufN[0] <= 0) { eof[0] = true; if (!skip[0] && rec.toString().trim().length() > 0 && rec.indexOf("<") >= 0) { record(rec.toString(), res); } return; }
                                }
                                char ch = buf[bufI[0]++];
                                if (ch == '﻿' && rec.length() == 0) continue;
                                rec.append(ch);
                                if (rec.length() > MAX_REC) { // аудит 20.11: запис без <eor> не росте без меж — рахуємо помилкою, далі шукаємо <eor>
                                    if (!skip[0]) { res.errors++; skip[0] = true; }
                                    rec.delete(0, rec.length() - 8);
                                }
                                if (ch != '>' || rec.length() < 5) continue;
                                int L = rec.length();
                                if (rec.charAt(L - 5) != '<') continue;
                                char c2 = (char) (rec.charAt(L - 4) | 0x20), c3 = (char) (rec.charAt(L - 3) | 0x20), c4 = (char) (rec.charAt(L - 2) | 0x20);
                                if (c2 != 'e' || c3 != 'o') continue;
                                if (c4 == 'h') { rec.setLength(0); skip[0] = false; continue; }
                                if (c4 != 'r') continue;
                                if (skip[0]) { skip[0] = false; rec.setLength(0); continue; }
                                record(rec.toString(), res);
                                rec.setLength(0);
                                inTx++;
                                int pc = (int) (pos[0] * 100 / total);
                                if (p != null && pc != lastPct[0]) { lastPct[0] = pc; p.pct(pc); }
                            }
                        } catch (IOException e) { err[0] = e; eof[0] = true; }
                    }
                });
            }
        } finally { rd.close(); } // і при «Скасувати імпорт»
        if (err[0] != null) throw err[0];
        if (p != null) p.pct(100);
        return res;
    }

    /** Значення поля: довжина в символах або в байтах UTF-8 (як 1.0). */
    static String value(String t, int len) {
        int e = t.length();
        while (e > 0 && Character.isWhitespace(t.charAt(e - 1))) e--;
        t = t.substring(0, e);
        if (t.length() <= len) return t;
        if (t.getBytes(StandardCharsets.UTF_8).length == len) return t;
        return t.substring(0, len);
    }

    static Map<String, String> parse(String b) {
        Map<String, String> m = new HashMap<String, String>();
        int i = 0, n = b.length();
        while (i < n) {
            int lt = b.indexOf('<', i);
            if (lt < 0) break;
            int gt = b.indexOf('>', lt);
            if (gt < 0) break;
            String tag = b.substring(lt + 1, gt);
            String[] p = tag.split(":");
            if (p.length < 2) { i = gt + 1; continue; }
            int len;
            try { len = Integer.parseInt(p[1].trim()); } catch (NumberFormatException e) { i = gt + 1; continue; }
            if (len < 0) { i = gt + 1; continue; } // K12 (fuzz): «<QSO_DATE:-5>» падало StringIndexOutOfBounds — тег пропускається, як нечислова довжина
            int vs = gt + 1;
            // значення до наступного тегу (у ньому може бути «<» або «>»)
            int next = vs;
            int k = vs;
            while (true) {
                int q = b.indexOf('<', k);
                if (q < 0) { next = n; break; }
                if (q - vs >= len || isTag(b, q)) { next = q; break; }
                k = q + 1;
            }
            String v = value(b.substring(vs, Math.max(vs, next)), len);
            if (len > 0 && v.length() > 0) m.put(p[0].trim().toUpperCase(Locale.ROOT), v);
            i = Math.max(next, vs);
        }
        return m;
    }

    /** Найдовший запис ADIF (символів); довший — помилка (зазвичай запис має сотні знаків). */
    static final int MAX_REC = 64 * 1024;

    static boolean isTag(String b, int at) {
        int gt = -1; // аудит 20.11: шукаємо «>» лише в межах 40 знаків (не O(n²) на довгому записі)
        for (int i = at + 1, e = Math.min(b.length(), at + 41); i < e; i++) if (b.charAt(i) == '>') { gt = i; break; }
        if (gt < 0) return false;
        String t = b.substring(at + 1, gt).toLowerCase(Locale.ROOT);
        return t.equals("eor") || t.equals("eoh") || t.matches("[a-z_0-9]+:\\d+(:[a-z])?");
    }

    static String up(String s) { return s == null ? "" : s.trim().toUpperCase(Locale.ROOT); }

    static String bandOf(String freq) {
        if (freq == null) return null;
        try {
            double f = Double.parseDouble(freq.trim().replace(',', '.'));
            if (f > 100000) f /= 1e6;
            String b = Bands.meters(Math.round(f * 1e6));
            return b.isEmpty() ? null : b;
        } catch (NumberFormatException e) { return null; }
    }

    void bad(Result r, String body) { r.errors++; if (r.errSamples.size() < 200) r.errSamples.add(body.trim()); }

    String foreign(Map<String, String> m) {
        if (myCall.length() < 3) return null;
        String mine = Station.baseCall(myCall);
        for (String k : new String[]{"STATION_CALLSIGN", "OPERATOR", "MY_CALL"}) {
            String v = up(m.get(k));
            // 23.11 (тестер): OPERATOR = «SERHII» (ім'я, не позивний) — пропущено 2/3 журналу. Чужим вважаємо лише позивний (літера + цифра).
            if (v.length() >= 3 && v.matches("[A-Z0-9/]*[A-Z][A-Z0-9/]*") && v.matches(".*\\d.*") && !Station.baseCall(v).equals(mine)) return v;
        }
        return null;
    }

    void record(String body, Result res) {
        Map<String, String> m = parse(body);
        if (m.isEmpty()) return;
        String call = up(m.get("CALL"));
        String date = m.get("QSO_DATE") == null ? "" : m.get("QSO_DATE").replaceAll("[^0-9]", "");
        String time = m.get("TIME_ON") == null ? "" : m.get("TIME_ON").replaceAll("[^0-9]", "");
        if (time.length() == 3 || time.length() == 5) time = "0" + time;
        if (time.length() > 6) time = time.substring(0, 6);
        if (!call.matches("[A-Z0-9/]{3,}") || !realDate(date) || !time.matches("([01]\\d|2[0-3])[0-5]\\d([0-5]\\d)?")) { bad(res, body); return; }
        String fc = foreign(m);
        if (fc != null) { res.foreign++; res.foreignCall = fc; bad(res, "інша станція " + fc + ": " + body); return; }
        String sub = up(m.get("SUBMODE")), mode = up(m.get("MODE"));
        if (sub.length() > 0 && (mode.isEmpty() || mode.equals("MFSK") || mode.equals("PSK") || mode.equals("JT65") || mode.equals("FSK"))) mode = sub;
        if (mode.equals("USB") || mode.equals("LSB")) mode = "SSB";
        String band = m.get("BAND") == null ? null : m.get("BAND").trim().toLowerCase(Locale.ROOT);
        String fb = bandOf(m.get("FREQ"));
        if (fb != null && !fb.equals(band)) band = fb;
        if (time.length() == 4) {
            List<Object[]> t = db.query("SELECT time_on FROM qso WHERE call = ? AND qso_date = ? AND mode = ? AND substr(time_on,1,4) = ? AND deleted = 0 LIMIT 1", call, date, mode, time);
            time = t.isEmpty() ? time + "00" : String.valueOf(t.get(0)[0]);
        }
        boolean qsl = "Y".equalsIgnoreCase(trim(m.get("QSL_RCVD"))), lotw = "Y".equalsIgnoreCase(trim(m.get("LOTW_QSL_RCVD")));
        Long dxcc = null;
        try { if (m.get("DXCC") != null) { long d = Long.parseLong(m.get("DXCC").trim()); if (d > 0) dxcc = d; } } catch (NumberFormatException ignored) { }
        List<Object[]> ex = db.query("SELECT id, qsl_rcvd, lotw_rcvd FROM qso WHERE call = ? AND qso_date = ? AND time_on = ? AND mode = ? AND IFNULL(band,'') = ? AND deleted = 0 LIMIT 1",
                call, date, time, mode, band == null ? "" : band);
        if (!ex.isEmpty()) {
            Object[] e = ex.get(0);
            boolean q0 = ((Number) e[1]).intValue() != 0, l0 = ((Number) e[2]).intValue() != 0;
            if ((qsl && !q0) || (lotw && !l0)) {
                db.exec("UPDATE qso SET qsl_rcvd = ?, lotw_rcvd = ?, updated_at = ? WHERE id = ?", (qsl || q0) ? 1L : 0L, (lotw || l0) ? 1L : 0L, now, e[0]);
                res.updated++;
            }
            return;
        }
        LogStore.Qso q = new LogStore.Qso();
        q.call = call; q.grid = trim(m.get("GRIDSQUARE")); q.mode = mode; q.submode = sub.isEmpty() ? null : sub;
        q.rstSent = trim(m.get("RST_SENT")); q.rstRcvd = trim(m.get("RST_RCVD"));
        q.date = date; q.timeOn = time; q.dateOff = realDate(digits(m.get("QSO_DATE_OFF"))) ? digits(m.get("QSO_DATE_OFF")) : ""; q.timeOff = digits(m.get("TIME_OFF"));
        q.band = band; q.freq = trim(m.get("FREQ")); q.station = trim(m.get("STATION_CALLSIGN")); q.myGrid = trim(m.get("MY_GRIDSQUARE"));
        q.comment = trim(m.get("COMMENT")); q.dxcc = dxcc == null ? null : dxcc.intValue(); q.qsl = qsl; q.lotw = lotw; q.lotwImport = lotw;
        store.add(q, now);
        res.added++;
    }

    static String trim(String s) { return s == null ? null : s.trim(); }
    static String digits(String s) { return s == null ? null : s.replaceAll("[^0-9]", ""); }

    /** 27.11 (агенти-тестери): «20259999» проходив як дата й показувався «99.99.2025». Лише справжня дата 1930–2099. */
    static boolean realDate(String d) {
        if (d == null || !d.matches("(19[3-9]\\d|20\\d\\d)(0[1-9]|1[0-2])(0[1-9]|[12]\\d|3[01])")) return false;
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.ROOT);
        f.setLenient(false);
        try { f.parse(d); return true; } catch (java.text.ParseException e) { return false; }
    }
}
