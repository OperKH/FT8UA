package ua.ft8ua.core;

import java.text.SimpleDateFormat;
import java.util.*;

/**
 * Годинник програми = база (інтернет / GPS / вручну) + поправка за ефіром. Винесено з App (код 10/10, K8) без зміни поведінки.
 * Поля стану (clockBase, clockAir, clockDt, clockMsg …) лишились в App — їх читають екран, Опції й тести.
 * Автокорекція за ефіром (1.0 Extras.airClock): медіана Δt двічі поспіль ≥0,25 с в один бік, різниця між циклами ≤0,3 с — це наш годинник.
 */
final class ClockFix {
    private final App app;
    ClockFix(App app) { this.app = app; }

    private float airPrev;
    private long airLastFix;
    volatile boolean gpsBusy;
    volatile String gpsLast = "";

    void apply() { app.cycle.offsetMs = app.clockBase + app.clockAir; app.set("clock.offset", String.valueOf(app.clockBase)); app.set("clock.air", String.valueOf(app.clockAir)); }

    void setBase(long b) { app.clockBase = b; apply(); }

    /** Після повної розшифровки: Δt ефіру → лампа «Точний час», автовибір частоти TX, поправка годинника. */
    void air(List<Rx> all) {
        app.lastDecCount = all == null ? 0 : all.size();
        if (all != null && !all.isEmpty()) {
            // власний сигнал (чути на вході під час своєї передачі, Δt ≈ +0,7 с через затримку звуку) у зсув годинника не входить
            List<Rx> oth = new ArrayList<Rx>();
            for (Rx m : all) if (!app.qso.isMe(m.from)) oth.add(m);
            float[] d0 = new float[oth.size()];
            for (int i = 0; i < d0.length; i++) d0[i] = oth.get(i).dt;
            Arrays.sort(d0);
            // зсув годинника рахуємо лише за ≥ 4 станціями: одна станція з власним неточним годинником (напр. Δt +0,8) не робить «неточний час» у нас
            if (d0.length >= 4) app.clockDt = d0[d0.length / 2];
            if (d0.length >= 4) app.clockBadCycles = Math.abs(app.clockDt) > 1.0f ? app.clockBadCycles + 1 : 0;
        }
        if (!"0".equals(app.setting("auto_txfreq", "1"))) app.txf.auto(all);
        app.txf.checkEdge();
        if (!"1".equals(app.setting("clock_air_auto", "1"))) return;
        if (all == null || all.size() < 5 || app.dev.active() || app.station.transmitting()) { airPrev = 0f; return; }
        float med = app.clockDt, prev = airPrev;
        airPrev = med;
        // від 0,25 с два цикли поспіль в один бік (±0,3 с) — підправити; не частіше разу на 2 хв; уся поправка за ефіром — не більше ±3 с
        if (Math.abs(med) < 0.25f || Math.abs(med) > 5f) return;
        if (Math.abs(prev) < 0.25f || Math.signum(prev) != Math.signum(med) || Math.abs(prev - med) > 0.3f) return;
        long now = System.currentTimeMillis();
        if (now - airLastFix < 120000) return;
        airLastFix = now;
        float mm = Math.abs(prev) < Math.abs(med) ? prev : med; // обережно: менший з двох
        int fix = Math.round(mm * 1000f);
        long na = Math.max(-3000, Math.min(3000, app.clockAir - fix));
        fix = (int) (app.clockAir - na);
        if (fix == 0) return;
        app.clockAir = na;
        apply();
        airPrev = 0f;
        app.note("Годинник підправлено за ефіром: " + (-fix >= 0 ? "+" : "") + (-fix) + " мс");
    }

    /** Час по GPS: поправка програми (системний годинник не змінюється), як «Синхронізувати час». */
    String gpsSync(final boolean quiet) {
        if (!(app.pf instanceof App.Gps)) return "GPS на цьому пристрої немає";
        if (gpsBusy) return "Уже чекаю сигнал GPS";
        gpsBusy = true;
        ((App.Gps) app.pf).gpsTime(new App.GpsDone() {
            public void done(long ofs, String err) {
                gpsBusy = false;
                if (err == null && Math.abs(ofs) > 3600 * 1000L) err = "GPS дав неправдоподібний час — пропущено";
                if (err != null) { gpsLast = err; Report.ev("GPS: " + err); if (!quiet) app.note("GPS: " + err); return; }
                gpsLast = "";
                setBase(ofs);
                app.set("gps_time_at", String.valueOf(System.currentTimeMillis() + ofs));
                app.set("gps_time_ofs", String.valueOf(ofs));
                app.clockBadCycles = 0;
                app.clockMsg = "Час синхронізовано по GPS, поправка " + (ofs >= 0 ? "+" : "") + ofs + " мс";
                Report.ev(app.clockMsg);
                if (!quiet) app.note(app.clockMsg);
            }
        });
        return "Чекаю сигнал GPS (до 1,5 хв, краще біля вікна чи надворі)…";
    }

    String gpsStatus() {
        long at = (long) App.num(app.setting("gps_time_at", "0"), 0);
        if (at <= 0) return gpsLast.isEmpty() ? "ще не синхронізовано" : gpsLast;
        SimpleDateFormat f = new SimpleDateFormat("dd.MM HH:mm", Locale.ROOT);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        long ofs = (long) App.num(app.setting("gps_time_ofs", "0"), 0);
        return f.format(new Date(at)) + " UTC · поправка " + (ofs >= 0 ? "+" : "") + ofs + " мс" + (gpsLast.isEmpty() ? "" : " · " + gpsLast);
    }

    /** Синхронізація годинника програми з інтернетом (SNTP); системний годинник не змінюється. */
    String syncTime() {
        long off = Sntp.offsetMs(1500);
        if (off == Long.MIN_VALUE) { app.clockMsg = "Не вдалося отримати час з інтернету"; Report.ev(app.clockMsg); return app.clockMsg; }
        setBase(off);
        app.set("ntp_at", String.valueOf(System.currentTimeMillis()));
        app.clockBadCycles = 0;
        app.clockMsg = "Годинник: поправка " + AppOpts.sec(off, 2) + (app.clockAir != 0 ? " (за ефіром ще " + AppOpts.sec(app.clockAir, 2) + ")" : "");
        Report.ev(app.clockMsg);
        return app.clockMsg;
    }

    /**
     * Відсіяти неправдоподібні слабкі декоди (глибоке/AP-декодування, «*»): невідомий префікс або локатор далеко від країни позивного
     * (живий ефір 13.11: «9J2VTO UT3UTX NE17» — Замбія з локатором у Центральній Азії; «2Z1FFS UT3UTX …»). Як «?» у WSJT-X, але не показуємо й не відповідаємо.
     */
    static List<Rx> plausible(App app, List<Rx> l) {
        if (l == null || l.isEmpty()) return l;
        Cty cy = null;
        try { cy = app.cty(); } catch (Throwable e) { Report.err("довідник країн", e); }
        if (cy == null || !cy.loaded()) return l; // довідника країн немає — не фільтруємо
        List<Rx> out = null;
        for (int i = 0; i < l.size(); i++) {
            Rx r = l.get(i);
            boolean bad = implausible(cy, r);
            if (bad) { if (out == null) out = new ArrayList<Rx>(l.subList(0, i)); Report.ev("Відкинуто неправдоподібний декод: " + r.text + " (" + r.snr + " дБ)"); }
            else if (out != null) out.add(r);
        }
        return out == null ? l : out;
    }

    /** Слабкий декод, якому не можна вірити. 25.11 (тестер): «UT5ERZ EK2MMF/R NC39», «UT5ERZ A98FPV/R R AQ76» — /R і /P перевіряємо за основним позивним, локатор — і після «R»; інші з «/» (EA8/…, /MM) не чіпаємо. */
    static boolean implausible(Cty cy, Rx r) {
        if (!r.weak) return false;
        String call = r.from.endsWith("/R") || r.from.endsWith("/P") ? r.from.substring(0, r.from.length() - 2) : r.from;
        if (call.length() < 3 || call.contains("/")) return false;
        Cty.Info ci = cy.find(call);
        if (ci == null) return true;
        String x = r.extra.startsWith("R ") ? r.extra.substring(2) : r.extra;
        String g = x.length() >= 4 ? x.substring(0, 4) : "";
        if (!Locator.isGrid4(g) || g.equals("RR73")) return false;
        double[] p = Locator.center(g);
        return p != null && kmBetween(p[0], p[1], ci.lat, -ci.lon) > 5500;
    }

    static double kmBetween(double la1, double lo1, double la2, double lo2) {
        double r = Math.PI / 180, a = Math.sin((la2 - la1) * r / 2), b = Math.sin((lo2 - lo1) * r / 2);
        return 2 * 6371 * Math.asin(Math.min(1, Math.sqrt(a * a + Math.cos(la1 * r) * Math.cos(la2 * r) * b * b)));
    }
}
