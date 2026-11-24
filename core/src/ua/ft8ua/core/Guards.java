package ua.ft8ua.core;

/**
 * Сторожі, що працюють раз на секунду з App.tick: сторожа CAT, тривоги КСХ/ALC, ліміти автопілота. Винесено з App (код 10/10, K8) без зміни поведінки.
 * Прапорець «CAT втрачено» (App.catLost) лишився в App — його показує лампа.
 */
final class Guards {
    private final App app;
    Guards(App app) { this.app = app; }

    // ---- Сторожа CAT (12.11.2026; тестер: при КСХ > 4 порт CAT відпадає/залипає):
    // порт зник → передачу зупинено й вимкнено, лампа «CAT втрачено», перепідключення кожні 3 с (оболонка після відкриття спершу знімає PTT).
    volatile boolean catReopening;
    boolean catWas;
    long catRetryAt;
    int swrBad;
    boolean swrWarned, alcWarned;
    long apStart;
    boolean apWas;

    /** Зупинити передачу; АВТО теж вимикається (14.11: АВТО = автопілот + передача, щоб кнопка не світилась без передачі). */
    private void stopTx() {
        app.qso.setActivated(false);
        app.station.stopTx();
        if (app.qso.autopilot) { app.qso.autopilot = false; app.set("autopilot", "0"); app.note("АВТО вимкнено захистом передачі — причину див. у повідомленні"); } // 22.11: причина — в alert/ev того, хто викликав
    }

    /** Повідомлення на екран і сповіщення оболонки. */
    private void alert(String m) {
        app.note(m);
        if (app.pf instanceof App.Alerts) try { ((App.Alerts) app.pf).info(m); } catch (Throwable e) { Report.err("сповіщення", e); }
    }


    // ---- Сторожа звуку (16.11.2026; тестер: USB-звук відпав під час TX, а CQ ішли наосліп понад годину):
    // вхід звуку мовчить > 10 с (раніше дані були) → передачу зупинено, лампа «Звук пропав»; повернувся → повідомлення.
    // 22.11 (тестер, SDR Malamute): SDR на час передачі не віддає звук прийому — сторож рвав кожен TX на 11-й с.
    // Тепер тишу під час TX не рахуємо: 10 с — від кінця передачі (пропаде USB-звук — зупинимо до наступного слота).
    long txOnAt, txSeenAt;
    boolean audioWarnedLost;

    void audioGuard() {
        if (app.dev.active()) { app.audioLost = false; audioWarnedLost = false; return; }
        long la = app.lastAudioAt, now = System.currentTimeMillis();
        if (la == 0) return; // звук ще не з'являвся — звичайне «Немає звуку»
        if (app.station.transmitting()) { txSeenAt = now; return; }
        boolean lost = now - Math.max(la, txSeenAt) > (app.cycle.ft4() ? 6000 : 10000); // FT4: TX 4,5 с, наступний свій — через 10,5 с
        if (lost) {
            app.audioLost = true;
            boolean tx = app.station.transmitting() || app.qso.activated();
            if (tx) stopTx();
            if (!audioWarnedLost) { audioWarnedLost = true; Report.ev("Звук: пропав (" + (now - la) / 1000 + " с без даних)" + (tx ? ", передачу зупинено" : "")); alert("Звук пропав" + (tx ? ": передачу зупинено" : "") + ". Перевірте USB-кабель і ферити (наводка від передачі)."); }
        } else if (app.audioLost && now - la < 3000) {
            app.audioLost = false;
            if (audioWarnedLost) { audioWarnedLost = false; Report.ev("Звук: відновлено"); alert("Звук відновлено — передачу можна вмикати знову"); }
        }
    }

    /** Жорсткий ліміт однієї передачі (тестер: 24,9 с): FT8 ≈ 12,6 с, FT4 ≈ 4,5 с; TUNE має власну довжину. */
    void txLimit() {
        if (!app.station.transmitting() || app.station.tuningNow()) { txOnAt = 0; return; }
        long now = System.currentTimeMillis();
        if (txOnAt == 0) { txOnAt = now; return; }
        long max = app.cycle.ft4() ? 8000 : 16000;
        if (now - txOnAt > max) {
            txOnAt = 0;
            stopTx();
            Report.ev("TX: обірвано, довше слота (> " + max / 1000 + " с)");
            alert("Передачу обірвано: вона тривала довше слота.");
        }
    }

    // 22.11 (тестер): лампа «CAT ✓» горіла, хоча трансивер жодного разу не відповів (порт відкрито, команди не доходять).
    // Тепер — запит частоти після підключення (кожні 5 с, доки не відповість; далі раз на хвилину), не під час передачі.
    private Object catObj;
    long catOpenAt;
    long catProbeAt;

    void catProbe() {
        ua.ft8ua.core.cat.Cat k = null;
        try { if (app.pf instanceof App.Devices && !app.dev.active() && !app.setting("desk.rig", "").isEmpty()) k = ((App.Devices) app.pf).cat(); } catch (Throwable ignored) { } // без моделі (лише PTT через RTS/DTR) — не опитуємо
        long now = System.currentTimeMillis();
        if (k != catObj) { catObj = k; catOpenAt = now; catProbeAt = now + 2000; }
        if (k == null || now < catProbeAt || app.station.transmitting()) return;
        boolean ok = catReplied();
        catProbeAt = now + (ok ? 60000 : 5000);
        k.readFreq();
    }

    /** Трансивер відповів на запит частоти після останнього підключення. */
    boolean catReplied() {
        Object o = catObj;
        return o instanceof ua.ft8ua.core.cat.Cat && ((ua.ft8ua.core.cat.Cat) o).freqAt >= catOpenAt;
    }

    /** Порт відкрито давно (> 12 с), а трансивер так і не відповів. */
    boolean catSilent() { return catObj != null && !catReplied() && System.currentTimeMillis() - catOpenAt > 12000; }

    // 23.11 (автор): програму забувають вимкнути — телефони тестерів добами слухали тишу без трансивера (батарея).
    // Ніхто не чути, немає передачі й дій людини idle_off хв (типово 60) → попередження за 2 хв, далі вимкнення. Віддалений доступ і тестовий ефір — не вимикаємо.
    long idleFrom, idleWarnAt;
    boolean idleWarned;

    void idleOff() {
        long now = System.currentTimeMillis();
        int min = (int) App.num(app.setting("idle_off", "60"), 60);
        boolean busy = app.station.transmitting() || app.qso.activated() || app.qso.autopilot || app.dev.active() || app.remote.gate.enabled();
        if (idleFrom == 0 || busy || min <= 0 || !(app.pf instanceof App.Devices)) { idleFrom = now; idleWarned = false; return; }
        long last = Math.max(idleFrom, Math.max(app.lastHeardAt, app.lastCmdAt));
        long left = last + min * 60000L - now;
        if (left > 120000) { if (idleWarned) idleWarned = false; return; }
        if (!idleWarned) { idleWarned = true; idleWarnAt = now; alert("FT8UA вимкнеться за 2 хв: " + min + " хв нікого не чути і ніхто не користувався. Щоб залишити — будь-яка дія в програмі"); return; }
        if (left > 0 || now - idleWarnAt < 120000) return; // 24.11: 2 хв — від самого попередження (після сну ПК інакше вимкнулась би за секунду)
        idleFrom = now;
        Report.ev("Автовимкнення: " + min + " хв нікого не чути, без передачі й дій");
        ((App.Devices) app.pf).quit();
    }

    void catGuard() {
        if (!(app.pf instanceof App.Devices) || !(app.pf instanceof Lamp.Health)) return;
        String port = app.setting("desk.port", "");
        if (port.isEmpty() || app.dev.active()) { app.catLost = false; catWas = false; return; }
        Boolean on = ((Lamp.Health) app.pf).rigConnected();
        if (on == null) return;
        long now = System.currentTimeMillis();
        if (on) {
            if (app.catLost) { app.catLost = false; alert("CAT відновлено — передачу можна вмикати знову"); }
            catWas = true;
            return;
        }
        if (!catWas && !app.catLost) return; // ще не підключався — звичайне «CAT не підключено»
        if (!app.catLost) {
            app.catLost = true;
            catRetryAt = now + 2000;
            boolean tx = app.station.transmitting() || app.qso.activated();
            stopTx();
            alert("CAT втрачено" + (tx ? ": передачу зупинено" : "") + ". Перевірте КСХ, кабель і ферити — перепідключаю…");
        }
        if (app.qso.activated()) stopTx(); // поки CAT немає — жодної передачі
        if (now >= catRetryAt && !catReopening) {
            catRetryAt = now + 3000;
            catReopening = true;
            final App.Devices dv = (App.Devices) app.pf;
            Bg.start(new Runnable() { public void run() { try { String e = dv.reopenRig(); Report.ev("CAT: перепідключення " + (e == null || e.isEmpty() ? "вдалося" : "— " + e)); } catch (Throwable e) { Report.ev("CAT: " + e); } finally { catReopening = false; } } }, "ft8ua-catguard");
        }
    }

    /** 1.0 «Тривоги КСХ / ALC»: під час передачі опитуємо Icom і попереджаємо (КСХ ≥ 3,0; ALC > 120). */
    void meterTick() {
        App.Devices dv = app.pf instanceof App.Devices ? (App.Devices) app.pf : null;
        ua.ft8ua.core.cat.Cat c = dv == null ? null : dv.cat();
        if (c == null) return;
        if (!app.station.transmitting()) { c.swr = -1; c.alc = -1; swrBad = 0; return; }
        if (!c.readMeters()) return;
        boolean sw = c.swr >= 120 && !"0".equals(app.setting("swr_alarm", "1"));
        if (sw && !swrWarned) app.note("Увага! КСХ зависокий.");
        swrWarned = sw;
        // Стоп при поганому КСХ: ≥ 3,0 чотири секунди поспіль (Icom CI-V віддає КСХ; інші — лише сторожа CAT)
        if (sw && !"0".equals(app.setting("swr_stop", "1"))) { // вимкнені тривоги КСХ — і стопу немає
            if (++swrBad >= 4) {
                swrBad = 0;
                stopTx();
                alert("Передачу зупинено: КСХ ≥ 3 кілька секунд поспіль. Перевірте антену й кабель.");
            }
        } else swrBad = 0;
        boolean al = c.alc > 120 && !"0".equals(app.setting("alc_alarm", "1"));
        if (al && !alcWarned) app.note("Увага! ALC зависокий.");
        alcWarned = al;
    }

    /** Ліміти автопілота (1.0 checkAutopilotLimits): кількість QSO, години, CQ поспіль без відповіді, заряд батареї. */
    void apLimits() {
        QsoEngine qso = app.qso;
        boolean active = qso.autopilot && qso.activated();
        if (active && !apWas) { apStart = System.currentTimeMillis(); qso.apQso = 0; qso.cqStreak = 0; }
        apWas = active;
        if (!active) return;
        int maxQso = (int) App.num(app.setting("ap_max_qso", "0"), 0), hours = (int) App.num(app.setting("ap_hours", "0"), 0);
        int cqMax = (int) App.num(app.setting("ap_cq_limit", "0"), 0), batt = (int) App.num(app.setting("ap_battery", "0"), 0);
        String reason = null;
        if (maxQso > 0 && qso.apQso >= maxQso) reason = "зроблено " + qso.apQso + " QSO";
        if (reason == null && cqMax > 0 && qso.cqStreak >= cqMax) reason = qso.cqStreak + " CQ поспіль без відповіді";
        if (reason == null && app.lastHeardAt > 0 && System.currentTimeMillis() - Math.max(app.lastHeardAt, apStart) > 15 * 60000L) reason = "жодної станції 15 хв (передача наосліп?)";
        if (reason == null && hours > 0 && System.currentTimeMillis() - apStart > hours * 3600000L) reason = "минуло " + hours + " год";
        if (reason == null && batt > 0 && app.pf instanceof App.Battery) {
            App.Battery b = (App.Battery) app.pf;
            int lvl = b.batteryLevel();
            if (lvl > 0 && lvl < batt && !b.charging()) reason = "заряд батареї " + lvl + "%";
        }
        if (reason == null) return;
        stopTx();
        apWas = false;
        alert("Автопілот зупинив передачу: " + reason);
    }
}
