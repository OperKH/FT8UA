package ua.ft8ua.core;

import ua.ft8ua.core.db.Db;
import ua.ft8ua.core.db.LogStore;
import ua.ft8ua.core.web.Http;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.*;

/** JSON для екрана: стан (/api/state), повідомлення ефіру, водоспад (/api/spec), меню діапазонів, країни, налаштування. Винесено з App (13.11) без зміни поведінки. */
final class StateJson {
    private StateJson() { }

    static String state(App app) {
        app.worked.refresh(false);
        Json j = new Json().obj();
        try { app.lamp.json(j); } catch (Throwable e) { Report.ev("lamp: " + e); }
        j.kv("pole", "1".equals(app.setting("theme", "0"))); // тема програми (Шек / Поле) — одна для телефона, ПК, вебу й сайту
        try {
            String[] bw = new String[1];
            int bq = BandInfo.cond(Bands.meters(app.qso.band), bw);
            j.kv("bq", bq).kv("bc", bw[0] == null ? "" : bw[0]).kv("sfi", BandInfo.sfi.trim()).kv("kidx", BandInfo.kidx.trim());
        } catch (Throwable e) { Report.err("стан: прохідність", e); }
        if (App.mapClearAt == 0) { long mc = (long) App.num(app.setting("map_clear_at", "0"), 0); App.mapClearAt = mc > 0 ? mc : -1; }
        if (app.lgMissing > 0) j.kv("lmiss", app.lgMissing);
        try { String sw = app.session.why(); if (sw.length() > 0) j.kv("sess", sw).kv("sessAsk", app.session.askText()); } catch (Throwable e) { Report.err("стан: сесія позивного", e); } // 1.0 Session: чужий позивний
        Float lv = app.inputDb;
        if (!Float.isNaN(lv)) j.kv("lvl", Math.round(lv));
        j.kv("mod", app.qso.modifier).kv("txrx", app.qso.syncFreq).kv("cs", app.callSeq).kv("qs", app.qsoSeq).kv("ql", app.logSeq).kv("snd", (long) App.num(app.setting("snd_set", "1"), 1)).kv("cf", app.lastCaller).kv("wb", !"0".equals(app.setting("web_beep", "1"))).kv("en", "1".equals(app.setting("lang", "0"))).kv("raw", "1".equals(app.setting("msg_raw", "0")))
                .kv("band", Bands.meters(app.qso.band) + " " + Bands.mhz(app.qso.band) + " " + (app.station.ft4() ? "FT4" : "FT8"))
                .kv("vol", app.volume).kv("bandHz", app.qso.band).kv("my", app.qso.myCall).kv("grid", app.qso.myGrid).kv("utc", app.cycle.now()).kv("slot", app.cycle.slotMs())
                .kv("rx", app.station.rxOn).kv("act", app.qso.activated()).kv("tx", app.station.transmitting()).kv("auto", app.qso.autopilot);
        if (app.lastDecodeAt > 0) j.kv("stale", (System.currentTimeMillis() - app.lastDecodeAt) / 1000);
        { String on = app.openNow.line(); if (!on.isEmpty()) j.kv("open", on); } // C2: куди відкрито зараз
        j.kv("dl", LogApi.dayLine(app)).kv("lgMiss", app.lgMissing).kv("impPct", app.impPct).kv("impMsg", app.impMsg).kv("order", app.qso.order());
        if (app.decMs >= 0) j.kv("decMs", app.decMs);
        if ("1".equals(app.setting("keep_screen", "0"))) j.kv("ks", true);
        j.kv("gps", app.pf instanceof App.Gps).kv("ver", App.VERSION).kv("ndec", app.lastDecCount).kv("cdt", String.format(Locale.ROOT, "%.2f", app.clockDt).replace('.', ','));
        if (app.lastHeardAt > 0) j.kv("hd", true); // А1: була розшифровка — картки «Підключення» більше не треба
        if (app.reportToTelegram) j.kv("tg", true);
        if (app.noteSeq > 0) j.kv("note", app.noteText).kv("noteSeq", app.noteSeq);
        if (CrashBox.askSeq > 0) j.kv("crashAsk", CrashBox.askSeq); // минулий запуск упав — спитати згоду на автозвіт
        if ("1".equals(app.setting("crash_auto", ""))) j.kv("crashAuto", true);
        if (TestLog.test()) j.kv("test", true).kv("logAuto", TestLog.on(app)); // 18.11: журнал тестера — автоматично // перемикач у «Довідка і звіт»
        if (app.dev.active()) j.kv("dev", true);
        j.kv("dec", app.decoding).kv("offset", String.format(Locale.ROOT, "%.2f", app.clockDt)).kv("clkoff", app.cycle.offsetMs).kv("txhz", Math.round(app.qso.txHz)).kv("txedge", app.txf.outOfBand(app.qso.txHz)).kv("txband", app.txf.band()[0] + "–" + app.txf.band()[1]);
        String target = app.qso.haveTarget() ? app.qso.target() : app.qso.target() == null ? "" : app.qso.target();
        String tries = "";
        if (target.length() > 0 && !target.startsWith("CQ") && app.qso.lim() > 0) tries = "виклик " + Math.min(app.qso.noReplyCount + 1, app.qso.lim()) + "/" + app.qso.lim();
        String tcn = "", tfl = "";
        try { if (target.length() >= 3 && !"CQ".equals(target)) { tcn = app.cty().country(target, false); tfl = tcn.length() > 0 ? app.cty().flag(tcn) : ""; } } catch (Throwable e) { Report.err("стан: країна цілі", e); }
        if (app.qso.contest) j.kv("ct", app.contest.status());
        j.kv("target", target).kv("tries", tries).kv("tc", tcn).kv("tf", tfl).kv("seq", app.qso.mySeq()).kv("txmsg", app.station.transmitting() ? app.station.txText() : "");
        j.key("fn").arr();
        if (app.qso.haveTarget() || "CQ".equals(app.qso.target())) {
            for (int o : new int[]{6, 1, 2, 3, 4, 5}) {
                if (!app.qso.haveTarget() && o != 6) continue;
                String fm = app.qso.myCall.trim().isEmpty() ? App.NEED_CALL : app.qso.textFor(o); // 22.11: тестери бачили «CQ  KN69» без позивного й тиснули CQ
                j.obj().kv("o", o).kv("m", fm).kv("done", app.qso.order() > o && o != 6 && app.qso.order() != 6).kv("cur", app.qso.order() == o).end();
            }
        }
        j.end();
        j.key("msgs").arr();
        java.util.Set<String> hc = app.hiddenCont();
        java.util.List<App.Heard> hl, ml; // Н9: під замком — лише копія; база й країни — поза ним (замок потрібен і розшифровці)
        synchronized (app.heard) { hl = new java.util.ArrayList<App.Heard>(app.heard); }
        synchronized (app.mine) { ml = new java.util.ArrayList<App.Heard>(app.mine); }
        java.util.Map<String, Object> memo = new java.util.HashMap<String, Object>(); // Н9: позивний повторюється в списку — один запит до бази на запит стану
        for (int i = hl.size() - 1, n = 0; i >= 0 && n < 250; i--) { App.Heard h = hl.get(i); if (!hc.isEmpty() && app.contHidden(h.rx, hc)) continue; msg(app, j, h, memo); n++; }
        j.end();
        j.key("mycall").arr();
        for (int i = ml.size() - 1, n = 0; i >= 0 && n < 60; i--, n++) msg(app, j, ml.get(i), memo);
        j.end();
        return j.end().toString();
    }

    /** Мітка біля відправника (1.0: лише біля відправника; свої повідомлення — без мітки). */
    static String tagOf(App app, App.Heard h) {
        Rx m = h.rx;
        if (app.qso.isMe(m.from) || m.from.length() < 3) return ""; // «Виклик» — як «Ефір» (автор 13.11)
        if (app.qso.contest && app.contest.dupe(m.from, Bands.meters(m.band))) return "ПОВТОР"; // змагання: уже є QSO в цих змаганнях на цьому діапазоні
        String t = app.worked.tag(m.from, Bands.meters(m.band));
        return t == null ? "" : t;
    }

    static void msg(App app, Json j, App.Heard h) { msg(app, j, h, null); }

    static void msg(App app, Json j, App.Heard h, java.util.Map<String, Object> memo) {
        Rx m = h.rx;
        QsoLog ql = new QsoLog(app);
        j.obj();
        j.kv("k", h.key()).kv("t", App.hms(h.slot)).kv("snr", m.snr).kv("dt", String.format(Locale.ROOT, "%.1f", m.dt).replace('.', ','))
                .kv("hz", Math.round(m.freqHz)).kv("bd", Bands.meters(m.band)).kv("bh", m.band).kv("txt", m.text).kv("cq", m.isCQ())
                .kv("me", app.qso.isMe(m.to) && !app.qso.isMe(m.from)).kv("mine", h.mine && !app.qso.isMe(m.to)).kv("own", app.qso.isMe(m.from)).kv("wk", !app.qso.isMe(m.from) && m.from.length() >= 3 && worked(ql, m.from, memo))
                .kv("from", m.from).kv("hm", app.qso.isMe(m.from) ? "" : app.pskHeard.text(m.from)).kv("tagA", tagOf(app, h)).kv("tagB", "").kv("sq", m.seq).kv("ms", h.slot)
                .kv("obd", m.band == 0 || Math.abs(m.band - app.qso.band) < 1000 ? "" : Bands.meters(m.band));
        String fr = "1".equals(app.setting("msg_raw", "0")) ? null : friendly(m); // 22.11 (тестер): «як в ефірі» — текст FT8 як є
        if (fr != null) j.kv("fr", fr);
        place(app, j, "a", m.from);
        if (!m.isCQ()) place(app, j, "b", m.to);
        String g = m.grid().isEmpty() ? gridOf(ql, m.from, memo) : m.grid();
        String dist = "";
        if (!app.qso.isMe(m.from) && g.length() >= 4 && Locator.isGrid(app.qso.myGrid)) dist = Math.round(Locator.distanceKm(app.qso.myGrid, g)) + " км";
        j.kv("dist", dist);
        j.end();
    }

    static boolean worked(QsoLog ql, String c, java.util.Map<String, Object> memo) {
        Object v = memo == null ? null : memo.get("w|" + c);
        if (v == null) { v = ql.worked(c); if (memo != null) memo.put("w|" + c, v); }
        return (Boolean) v;
    }

    static String gridOf(QsoLog ql, String c, java.util.Map<String, Object> memo) {
        Object v = memo == null ? null : memo.get("g|" + c);
        if (v == null) { v = ql.gridOf(c); if (v == null) v = ""; if (memo != null) memo.put("g|" + c, v); }
        return (String) v;
    }

    /** «хто → кому …» або «хто викликає кому …» (як 1.0); null — показувати текст як є. */
    static String friendly(Rx m) {
        if (m.isCQ() || m.to == null || m.from == null || m.to.isEmpty() || m.from.isEmpty()) return null;
        String to0 = m.to.toUpperCase(Locale.ROOT);
        if (to0.startsWith("QRZ") || to0.startsWith("DE")) return null;
        String star = m.weak ? "*" : "";
        String ex = m.extra == null ? "" : m.extra.trim();
        boolean fun1 = ex.isEmpty() || (Locator.isGrid4(ex) && !ex.equals("RR73"));
        return (star + m.from + (fun1 ? " викликає " : " → ") + m.to + " " + ex).trim();
    }

    static void place(App app, Json j, String p, String call) {
        String c = call == null || call.length() < 3 ? "" : app.cty().country(call, false);
        j.kv(p + "c", c).kv(p + "f", c.isEmpty() ? "" : app.cty().flag(c));
        String ob = c.endsWith("Україна") ? Cty.oblastOf(call) : null;
        j.kv(p + "o", ob == null ? "" : ob);
    }

    /** n — не більше рядків (перше відкриття через сайт — коротка історія); w — звузити рядок до w точок (максимум у групі), менше даних через тунель. */
    static String spec(App app, long since, int n, int w) {
        long end = app.wf.seq();
        int lim = Math.max(1, Math.min(420, n));
        long from = since <= 0 ? Math.max(0, end - lim) : Math.max(since, end - 420);
        Json j = new Json().obj();
        j.key("rows").arr();
        long[] rt = new long[(int) Math.max(0, end - from)];
        int nr = 0;
        for (long k = from; k < end; k++) {
            byte[] row = app.wf.get(k);
            if (row == null) continue;
            rt[nr++] = app.wf.time(k);
            if (w >= 64 && w < row.length) {
                byte[] o = new byte[w];
                for (int i = 0; i < w; i++) { int a = i * row.length / w, b = Math.max(a + 1, (i + 1) * row.length / w); int mx = 0; for (int q = a; q < b; q++) mx = Math.max(mx, row[q] & 0xFF); o[i] = (byte) mx; }
                row = o;
            }
            j.val(Wf64.encode(row));
        }
        // мітки й межі циклів (1.0 UaWaterfall): рядок водоспаду для часу t — end − (зараз − t) / 100 мс
        long now = app.cycle.now(), sl = app.cycle.slotMs();
        j.end().key("rt").arr(); // Д1w: час кожного рядка — мітки стають над своїм рядком (паузи без звуку, повільний таймер)
        for (int i = 0; i < nr; i++) j.num(rt[i]);
        j.end().kv("seq", end).kv("now", now).kv("sl", sl).key("marks").arr();
        long oldest = now - 420L * Waterfall.MS_PER_ROW - sl;
        synchronized (app.marks) {
            for (Object[] m : app.marks) if ((Long) m[0] >= oldest) j.obj().kv("u", (Long) m[0]).kv("hz", Math.round((Float) m[1])).kv("t", (String) m[2]).kv("k", (Integer) m[3]).kv("w", (Boolean) m[4]).end();
        }
        j.end().kv("txhz", Math.round(app.qso.txHz));
        return j.end().toString();
    }

    /** Меню «Діапазон» як 1.0: картка прогнозу, групи (колір, оцінка, станції PSK), частоти з ★. */
    static String bands(App app) {
        BandInfo.refresh(null);
        List<Bands.Freq> l = Bands.all(app.qso.contest);
        String curM = Bands.meters(app.qso.band);
        String[] cd = BandInfo.card(curM);
        Json j = new Json().obj().kv("cur", app.qso.band).kv("cm", curM);
        j.key("prop").obj().kv("title", cd[0]).kv("col", App.hex(BandInfo.bandColorOnDark(curM))).kv("now", cd[1]).kv("solar", cd[2]).kv("more", cd[3]).kv("explain", BandInfo.explain()).end();
        j.kv("src", BandInfo.sources());
        j.key("list").arr();
        String[] w = new String[1];
        for (int i = 0; i < l.size(); i++) {
            Bands.Freq f = l.get(i);
            int q = BandInfo.cond(f.band, w);
            j.obj().kv("i", i).kv("hz", f.hz).kv("band", f.band).kv("mode", f.mode).kv("main", f.main).kv("ct", app.qso.contest && Bands.isContestHz(f.hz)).kv("col", App.hex(BandInfo.bandColorOnDark(f.band)))
                    .kv("q", q < 0 ? "" : w[0]).kv("qq", q).kv("cnt", BandInfo.counts(f.band)).end();
        }
        j.end();
        return j.end().toString();
    }

    static String countriesJson(App app) { return countriesJson(app, false); }

    /** hunt — вибрані для полювання (черга 24) замість прихованих; ключ «hidden» той самий. */
    static String countriesJson(App app, boolean hunt) {
        Json j = new Json().obj().key("hidden").arr();
        for (Integer d : hunt ? app.block().huntDxcc : app.block().hiddenDxcc) j.val(String.valueOf(d));
        j.end().key("list").arr();
        for (String[] e : app.cty().countries()) { j.arr(); for (String x : e) j.val(x); j.end(); }
        return j.end().end().toString();
    }

    static String settingsJson(App app) {
        return new Json().obj().kv("callsign", app.qso.myCall).kv("grid", app.qso.myGrid).kv("band", app.qso.band).kv("txhz", Math.round(app.qso.txHz))
                .kv("autopilot", app.qso.autopilot).kv("cqmod", app.qso.modifier).end().toString();
    }
}
