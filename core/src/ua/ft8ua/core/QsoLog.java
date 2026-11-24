package ua.ft8ua.core;

import ua.ft8ua.core.db.LogStore;

import java.util.List;

/**
 * Журнал для автомата QSO (QsoEngine.Env): дублі, «вже працював», рідкісність, запис QSO у журнал, Cabrillo, автокопію й QRZ.
 * Винесено з App (код 10/10, K8) без зміни поведінки.
 */
final class QsoLog implements QsoEngine.Env {
    private final App app;
    QsoLog(App app) { this.app = app; }

    private String meters() { return Bands.meters(app.qso.band); }
    private static String bare(String call) { return call.replace("<", "").replace(">", ""); }

    public long now() { return app.cycle.now(); }
    public boolean excluded(String call) { return app.block().blocked(call); }
    public boolean huntSkip(String call) { return app.block().huntSkip(call); }
    public boolean contHidden(String call) {
        java.util.Set<String> hc = app.hiddenCont();
        if (hc.isEmpty()) return false;
        Cty.Info i = app.cty().find(call);
        return i != null && hc.contains(i.cont);
    }
    public int rarity(String call) { try { return app.worked.rarity(bare(call), Bands.meters(app.qso.band)); } catch (Throwable e) { return -1; } }
    public boolean worked(String call) { return !app.db.query("SELECT 1 FROM qso WHERE call = ? AND band = ? AND deleted = 0 LIMIT 1", bare(call), meters()).isEmpty(); }
    public boolean workedOtherBand(String call) { return !app.db.query("SELECT 1 FROM qso WHERE call = ? AND band <> ? AND deleted = 0 LIMIT 1", bare(call), meters()).isEmpty(); }
    public boolean contestDupe(String call) { return app.contest.dupe(bare(call), meters()); }
    public boolean workedTodayOnBand(String call) {
        return !app.db.query("SELECT 1 FROM qso WHERE call = ? AND band = ? AND qso_date = ? AND deleted = 0 LIMIT 1", bare(call), meters(), App.utcDate(now())).isEmpty();
    }
    public String continent(String call) { Cty.Info i = app.cty().find(call); return i == null ? null : i.cont; }
    public long heardMeAt(String call) { return app.pskHeard.last(call); }
    public int heardSnr(String call) { return app.pskHeard.snr(call, 15); }
    public String gridOf(String call) {
        List<Object[]> r = app.db.query("SELECT grid FROM call_grid WHERE call = ?", call);
        return r.isEmpty() || r.get(0)[0] == null ? "" : String.valueOf(r.get(0)[0]);
    }
    public boolean loggedRecently(String call, long band, String mode, long now) {
        Long t;
        synchronized (app.recent) { t = app.recent.get(call + "|" + band + "|" + mode); }
        return t != null && now - t < QsoEngine.DUPE_MS;
    }
    public void logQso(QsoEngine.Qso q) {
        LogStore.Qso x = new LogStore.Qso();
        x.call = bare(q.call); x.grid = q.grid; x.mode = q.mode; // <ПОЗИВНИЙ> — лише в ефірі (хеш), у журнал — без дужок
        x.rstSent = String.valueOf(q.sent); x.rstRcvd = String.valueOf(q.rcvd);
        long st = q.start == 0 ? q.end : q.start;
        x.date = App.utcDate(st); x.timeOn = App.utcTime(st); x.dateOff = App.utcDate(q.end); x.timeOff = App.utcTime(q.end);
        x.band = Bands.meters(q.band); x.freq = App.mhz(q.band);
        x.station = q.myCall; x.myGrid = app.qso.myGrid; x.comment = app.dev.isTestQso(q.call, st) ? TestAir.MARK : App.qsoSign(app.qso.myGrid, q.grid, ""); // підпис як в 1.0 (у журналі на екрані не показується)
        int dx = app.cty().dxcc(q.call);
        if (dx > 0) x.dxcc = dx;
        app.store.add(x, now());
        if (q.stx > 0) app.contest.log(q, x.dateOff, x.timeOff); // Cabrillo — час кінця QSO, як у WSJT-X
        app.logGuard.backupSoon();
        try { List<Object[]> li = app.db.query("SELECT id FROM qso WHERE uuid = ?", x.uuid); /* огляд 19.11 Д4q: за uuid, а не max(id) — імпорт паралельно не підмінить */ if (!li.isEmpty() && li.get(0)[0] != null) app.qrz.onQso(((Number) li.get(0)[0]).longValue()); } catch (Throwable e) { Report.err("QRZ: нове QSO", e); }
        Report.ev("QSO записано: " + x.call + " " + x.band + " " + q.mode + " " + x.rstSent + "/" + x.rstRcvd + (TestAir.MARK.equals(x.comment) ? " (ТЕСТ)" : ""));
        synchronized (app.recent) { app.recent.put(q.call + "|" + q.band + "|" + q.mode, q.end); }
        app.qsoSeq++; app.logSeq++; // logSeq — лише нове QSO (видалення й правка журналу — не «записано»)
    }
}
