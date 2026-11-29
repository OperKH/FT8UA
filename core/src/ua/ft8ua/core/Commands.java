package ua.ft8ua.core;

import ua.ft8ua.core.web.Http;
import java.text.SimpleDateFormat;
import java.util.*;

/**
 * Команди екрана (/api/cmd?c=…): передача, виклик, діапазон, налаштування, журнал, QRZ, тести CAT/PTT.
 * Таблиця «назва → команда» (K6, 13.11): у кожної команди в одному місці — хто може її викликати (прапорці нижче).
 * Сайт (RemoteGate) бере звідси списки «передача» і «ніколи через сайт» (Remote, union зі своїми типовими).
 * Відповіді — як до переробки (test/CommandsGoldenTest, еталон test/cmd/commands_golden.txt); замок — той самий App.
 */
final class Commands {
    private Commands() { }

    /** Журнал причин передачі (тестер, 12.11.2026): хто і звідки натиснув. */
    static final int LOG = 1;
    /** Керує передачею: через сайт — лише з дозволом «передача з мережі». */
    static final int TX = 2;
    /** Через сайт — ніколи (лише на станції або в домашній мережі). */
    static final int NEVER = 4;
    /** Лише на самому пристрої (не з мережі й не з сайту) — див. Cmd.here. */
    static final int HERE = 8;
    /** Довгий мережевий запит (QRZ): без замка app — інакше «Стоп» і TX чекають на нього хвилину. */
    static final int NET = 16;
    /** Без замка app (К4, В9): «Стоп» не чекає довгих команд; довгі дії (тест CAT/PTT, очищення журналу) не тримають app. */
    static final int FREE = 32;

    /** Команда таблиці: прапорці доступу й дія. */
    abstract static class Cmd {
        final int flags;
        /** Для HERE: відповідь, якщо викликано не на самому пристрої. */
        String here = "";
        Cmd(int flags) { this.flags = flags; }
        abstract String run(App app, Http.Request r, String c);
    }

    static final Map<String, Cmd> TABLE = new LinkedHashMap<String, Cmd>();

    static void put(Cmd cmd, String... names) { for (String n : names) TABLE.put(n, cmd); }

    /** Назви команд з прапорцем f (для RemoteGate і тестів). */
    static Set<String> with(int f) {
        Set<String> s = new TreeSet<String>();
        for (Map.Entry<String, Cmd> e : TABLE.entrySet()) if ((e.getValue().flags & f) != 0) s.add(e.getKey());
        return s;
    }

    static {
        transmit();
        band();
        log();
        net();
        station();
    }

    static String cmd(App app, Http.Request r) {
        String c = r.param("c", "");
        if (TABLE.containsKey(c)) app.lastCmdAt = System.currentTimeMillis(); // дія людини — для автовимкнення (Guards.idleOff)
        if ("1".equals(r.param("ok", "")) && r.param("go", null) == null) r.params.put("go", "1");
        Cmd k = TABLE.get(c);
        if (k != null && (k.flags & NET) != 0) { // мережа — поза монітором app; HERE перевіряється й тут (аудит 20.11)
            if ((k.flags & HERE) != 0 && !r.isLocal()) return App.ok(false, k.here);
            return k.run(app, r, c);
        }
        if (k != null && (k.flags & FREE) != 0) {
            if ((k.flags & LOG) != 0) logOrigin(r, c);
            if ((k.flags & HERE) != 0 && !r.isLocal()) return App.ok(false, k.here);
            return k.run(app, r, c);
        }
        synchronized (app) {
            if (k != null && (k.flags & LOG) != 0) logOrigin(r, c);
            if (needVox(app, r, c)) {
                app.lamp.voxAsk(); // 1.0 VoxGuard.pressAllowed: одразу вікно підтвердження і підказка
                return App.ok(false, "Спершу підтвердіть частоту трансивера — «Встановлено»");
            }
            if (k == null) return App.ok(false, "Ще не реалізовано у 2.0: " + c);
            if ((k.flags & HERE) != 0 && !r.isLocal()) return App.ok(false, k.here);
            return k.run(app, r, c);
        }
    }


    static void logOrigin(Http.Request r, String c) {
        String v = r.param("v", null);
        String ua = r.header("User-Agent"); boolean scr = ua != null && ua.contains("Mozilla"); // екран/браузер — Mozilla; adb/curl/скрипти — ні
        Report.ev("Команда " + c + (v == null ? "" : "=" + (v.length() > 20 ? v.substring(0, 20) : v)) + " — " + (r.remote ? "сайт" : r.isLocal() ? (scr ? "екран" : "ПК/скрипт (" + (ua == null ? "без підпису" : ua.length() > 24 ? ua.substring(0, 24) : ua) + ")") : "мережа " + r.client));
    }

    /** Почати передачу без підтвердженої частоти (VOX) не можна: виклик, TX (вмикання), тон. */
    static boolean needVox(App app, Http.Request r, String c) {
        boolean start = c.equals("call") || c.equals("tx") && !"0".equals(r.param("v", null)) && !app.qso.activated() || c.equals("tune") && !"0".equals(r.param("v", "1"))
                || c.equals("auto") && !"0".equals(r.param("v", null)) && !(app.qso.autopilot && app.qso.activated()); // АВТО вмикає й передачу (14.11)
        return start && !app.lamp.voxOk();
    }

    /** Відповідь-питання для вікна підтвердження (утримання кнопки): ask — заголовок, text — пояснення, btn — кнопка. */
    static String ask(String ask, String text, String btn) {
        return new Json().obj().kv("ok", true).kv("msg", "").kv("ask", ask).kv("text", text).kv("btn", btn).end().toString();
    }

    static boolean go(Http.Request r) { return "1".equals(r.param("go", "")); }

    static String okm(String m) { return App.ok(!m.startsWith("!"), m.startsWith("!") ? m.substring(1) : m); }

    // ------------------------------------------------------------------ передача і виклик
    static void transmit() {
        put(new Cmd(LOG | TX) { String run(App app, Http.Request r, String c) {
            if (app.qso.txBlocked()) return App.ok(false, App.NEED_CALL);
            App.Heard h = app.find(r.param("k", null));
            if (h == null) return App.ok(false, "повідомлення вже немає в списку");
            boolean own = app.qso.isMe(h.rx.from); // свій рядок: кореспондент — кому передавали (24.11)
            String peer = own ? h.rx.to : h.rx.from;
            if (app.block().blocked(peer)) return App.ok(false, "станцію відфільтровано");
            boolean busy = own && (h.rx.isCQ() || peer.length() < 3) && app.qso.running(); // 24.11: клік по своєму CQ посеред QSO його обривав
            if (busy) return App.ok(false, "Триває QSO. Щоб почати CQ — кнопка «CQ»");
            if (!app.qso.activated()) app.qso.setActivated(true);
            app.qso.callStation(h.rx);
            if (own && (h.rx.isCQ() || peer.length() < 3)) return App.ok(true, "CQ");
            app.follow(peer); // 1.0: покликана станція — у «відстежувані»: її повідомлення видно у «Виклику»
            return App.ok(true, "Виклик " + peer);
        } }, "call");
        put(new Cmd(LOG | TX) { String run(App app, Http.Request r, String c) {
            if (app.qso.txBlocked()) return App.ok(false, App.NEED_CALL);
            if (!app.qso.haveTarget() && !"CQ".equals(app.qso.target())) app.qso.cq(app.cycle.seqNow()); else app.qso.toCq();
            return App.ok(true, app.qso.activated() ? "CQ" : "CQ готовий — натисніть TX, щоб передавати"); // А4: передача вимкнена — сказати, а не мовчати
        } }, "cq");
        put(new Cmd(LOG | TX) { String run(App app, Http.Request r, String c) {
            String v = r.param("v", null);
            boolean want = v == null ? !app.qso.activated() : "1".equals(v);
            if (want && app.qso.txBlocked()) return App.ok(false, App.NEED_CALL);
            if (want && app.qso.target() == null) app.qso.cq(app.cycle.seqNow());
            app.qso.setActivated(want);
            if (!want) { app.station.stopTx(); if (app.qso.autopilot) { app.qso.autopilot = false; app.set("autopilot", "0"); app.note("АВТО вимкнено разом із передачею (кнопка TX). Щоб продовжити — натисніть АВТО"); } } // 22.11: тестер не розумів, чому «скидає Авто»; TX вимкнено — АВТО теж (14.11: АВТО = автопілот + передача)
            return App.ok(true, want && !app.lamp.noTx().isEmpty() ? app.lamp.noTx() : "TX");
        } }, "tx");
        put(new Cmd(LOG | FREE) { String run(App app, Http.Request r, String c) {
            app.stopAll();
            return App.ok(true, "Передачу зупинено");
        } }, "stop");
        put(new Cmd(0) { String run(App app, Http.Request r, String c) {
            app.station.rxOn = !app.station.rxOn;
            if (!app.station.rxOn) app.stopAll(); // В1: без прийому — і без АВТО
            return App.ok(true, "RX");
        } }, "rx");
        put(new Cmd(LOG | TX) { String run(App app, Http.Request r, String c) {
            // 14.11 (автор): АВТО — «все»: автопілот і передача разом; вимкнення АВТО зупиняє й передачу. Захисти (VOX, ліміти, КСХ, сайт) — як для TX
            String v = r.param("v", null);
            boolean on = v == null ? !(app.qso.autopilot && app.qso.activated()) : "1".equals(v); // увімкнено без передачі (з Опцій, після стопу) — натискання запускає
            if (on && app.qso.txBlocked()) return App.ok(false, App.NEED_CALL);
            app.qso.autopilot = on;
            app.set("autopilot", on ? "1" : "0");
            if (on) { if (app.qso.target() == null) app.qso.cq(app.cycle.seqNow()); if (!app.qso.activated()) app.qso.setActivated(true); }
            else { app.qso.setActivated(false); app.station.stopTx(); }
            return App.ok(true, on ? "Автопілот увімкнено" : "Автопілот вимкнено");
        } }, "auto");
        put(new Cmd(TX) { String run(App app, Http.Request r, String c) { app.qso.setStep((int) App.num(r.param("o", "0"), 0)); return App.ok(true, ""); } }, "fn");
        put(new Cmd(LOG | TX) { String run(App app, Http.Request r, String c) { app.qso.toggleSlot(); return App.ok(true, app.qso.mySeq() == 0 ? "Слот: парний (00/30)" : "Слот: непарний (15/45)"); } }, "slot");
        put(new Cmd(LOG | TX) { String run(App app, Http.Request r, String c) {
            int hz = (int) App.num(r.param("hz", "-1"), -1);
            if (hz < 100 || hz > 3000) return App.ok(false, "частота поза межами");
            app.qso.txHz = hz;
            app.set("txhz", String.valueOf(hz));
            app.txf.txHzManualAt = System.currentTimeMillis(); // вибрав сам — автопідбір вільної частоти 30 хв не чіпає (лише якщо вийде за смугу)
            return App.ok(true, "TX " + hz + " Гц");
        } }, "txhz");
        put(new Cmd(LOG | TX) { String run(App app, Http.Request r, String c) {
            boolean on = !"0".equals(r.param("v", "1"));
            if (on && app.qso.txBlocked()) return App.ok(false, App.NEED_CALL);
            if (on) { app.qso.setActivated(false); app.station.tune(10000); } else app.station.stopTx();
            return App.ok(true, on && !app.lamp.noTx().isEmpty() ? app.lamp.noTx() : on ? "Тон 10 с на " + Math.round(app.qso.txHz) + " Гц" : "Тон вимкнено");
        } }, "tune");
        put(new Cmd(0) { String run(App app, Http.Request r, String c) { app.lamp.voxConfirm((long) App.num(r.param("b", "0"), 0), r.remote ? "мережа" : "екран"); return App.ok(true, ""); } }, "vox");
        put(new Cmd(LOG | TX | FREE) { String run(App app, Http.Request r, String c) { return rigTest(app, c); } }, "ptttest");
        put(new Cmd(FREE) { String run(App app, Http.Request r, String c) { return rigTest(app, c); } }, "cattest");
    }

    /** Відмова перевірки — і в журнал подій (24.11, тестер: 10 натискань «PTT», причини не видно). */
    private static String no(String c, String m) { Report.ev((c.equals("ptttest") ? "Тест PTT: " : "Тест CAT: ") + m); return App.ok(false, m); }

    // 27.11 (UT7AXA TS-590 через USB — 115200, UX7IW FT-950 — 19200 замість 4800): трансивер мовчить, бо швидкість у меню інша.
    static final int[] BAUDS = {4800, 9600, 19200, 38400, 57600, 115200, 1200, 2400};

    /** Трансивер не відповів — перебрати швидкості порту. Знайшли — лишаємо її (desk.baud), ні — повертаємо як було. Мережа й Bluetooth — без перебору. */
    static String baudScan(App app) {
        if (!(app.pf instanceof App.Devices) || app.station.transmitting() || app.qso.activated()) return null; // TX увімкнено — порт не перевідкриваємо
        String port = app.setting("desk.port", "");
        ua.ft8ua.core.cat.Rigs.Rig rig = ua.ft8ua.core.cat.Rigs.byName(app.setting("desk.rig", ""));
        if (port.isEmpty() || port.startsWith("BT:") || ua.ft8ua.core.cat.Rigs.bridgeSet(port) >= 0 || rig == null || rig.set == ua.ft8ua.core.cat.Cat.FLEX_NETWORK || rig.set == ua.ft8ua.core.cat.Cat.XIEGU_6100_NET) return null;
        synchronized (BAUDS) { // огляд 27.11: два «Тести CAT» разом (екран + мережа) зберегли б чужу швидкість як «було»
            if (app.guards.catScan) return null;
            app.guards.catScan = true;
        }
        try { return baudTry(app, (App.Devices) app.pf, rig); } finally { app.guards.catScan = false; }
    }

    static String baudTry(App app, App.Devices dv, ua.ft8ua.core.cat.Rigs.Rig rig) {
        String was = app.setting("desk.baud", "");
        int cur = app.rigBaud(rig);
        long end = System.currentTimeMillis() + 20000; // екран чекає 30 с
        for (int b : BAUDS) {
            if (b == cur) continue;
            if (System.currentTimeMillis() > end) break;
            app.set("desk.baud", String.valueOf(b));
            try { dv.reopenRig(); } catch (Throwable e) { continue; }
            ua.ft8ua.core.cat.Cat k = dv.cat();
            if (k == null) continue;
            long t0 = System.currentTimeMillis();
            k.readFreq();
            while (k.freqAt < t0 && System.currentTimeMillis() - t0 < 1200) try { Thread.sleep(100); } catch (InterruptedException e) { break; }
            if (k.freqAt >= t0) return "Трансивер відповів на " + b + " бод (було " + cur + "): " + Bands.mhz(k.freq()) + " МГц. Швидкість змінено в Опціях → Трансивер";
        }
        app.set("desk.baud", was);
        try { dv.reopenRig(); } catch (Throwable ignored) { } // повертаємо як було; помилку покаже сторожа CAT
        return null;
    }

    /** 1.0 RigTest.catQuick / pttQuick: чи відповідає трансивер; PTT на 1 с без звуку. */
    static String rigTest(App app, String c) {
        ua.ft8ua.core.cat.Cat k = app.pf instanceof App.Devices ? ((App.Devices) app.pf).cat() : null;
        boolean vox = "VOX".equals(app.setting("desk.ptt", "VOX"));
        if (c.equals("ptttest") && vox) return no(c, k != null ? "PTT через VOX. CAT підключено — надійніше вибрати «Керування: CAT», тоді передача вмикається командою без затримки" : "PTT через VOX — перевірте тоном для налаштування"); // 22.11: тестер — «дивно працював VOX» при робочому CAT
        if (k == null && app.lamp.noPort()) return no(c, "Порт трансивера не вибрано (Опції → Трансивер → Порт)");
        if (k == null) return no(c, app.setting("desk.rig", "").isEmpty() ? "Трансивер не підключено" : "Немає з'єднання з трансивером");
        boolean catRig = !app.setting("desk.rig", "").isEmpty();
        if (!catRig && (c.equals("cattest") || "CAT".equals(app.setting("desk.ptt", "")))) return no(c, "Модель трансивера не вибрано — команди CAT не працюватимуть"); // 24.11 (тестер)
        if (app.guards.catScan) return no(c, "Перевірка CAT уже триває — зачекайте");
        if (c.equals("cattest")) {
            long t0 = System.currentTimeMillis();
            k.readFreq();
            while (k.freqAt < t0 && System.currentTimeMillis() - t0 < 2500) try { Thread.sleep(100); } catch (InterruptedException e) { break; } // перервано — відповідь як «не відповів»
            if (k.freqAt < t0) {
                String b = baudScan(app);
                if (b != null) { Report.ev("Тест CAT: " + b); return App.ok(true, b); }
                return no(c, "Трансивер не відповів на запит частоти ні на " + app.rigBaud(ua.ft8ua.core.cat.Rigs.byName(app.setting("desk.rig", ""))) + " бод, ні на інших швидкостях. Перевірте порт і налаштування CAT у меню трансивера");
            }
            String m = "Трансивер відповів: " + Bands.mhz(k.freq()) + " МГц";
            if (app.qso.band > 0 && Math.abs(app.qso.band - k.freq()) > 500) m += ". Увага: у програмі вибрано " + Bands.mhz(app.qso.band) + " МГц" + " — частоти різні";
            return App.ok(true, m);
        }
        if (k.noCatPtt()) return no(c, Lamp.NO_CAT_PTT);
        if (app.station.transmitting()) return no(c, "Зараз іде передача — спершу зупиніть її");
        try {
            k.ptt(true);
            try { Thread.sleep(1000); } catch (InterruptedException ignored) { } // перервано — PTT однаково вимикаємо нижче
            k.ptt(false);
        } catch (Throwable e) {
            try { k.ptt(false); } catch (Throwable ignored) { } // PTT OFF — остання спроба, помилку вже повідомляємо
            Report.ev("Перевірка PTT: помилка " + e);
            return App.ok(false, "Помилка команди PTT");
        }
        Report.ev("Перевірка PTT 1 с");
        String how = app.setting("desk.ptt", "CAT"); // 23.11 (тестер, FT-950 з PTT=RTS): «спрацював» — неправда, програма не бачить, чи трансивер перейшов на передачу
        return App.ok(true, "PTT (" + how + ") увімкнено на 1 с без звуку. Трансивер не перейшов на передачу? "
                + (!"CAT".equals(how) ? catRig ? "Виберіть «Керування: CAT» — багато трансиверів вмикають передачу лише командою CAT" : "Перевірте порт і чи інтерфейс вмикає передачу лінією " + how : "Перевірте швидкість CAT і CAT RTS у меню трансивера"));
    }

    // ------------------------------------------------------------------ діапазон, звук, списки, налаштування
    static void band() {
        put(new Cmd(LOG) { String run(App app, Http.Request r, String c) {
            int i = (int) App.num(r.param("i", "-1"), -1);
            List<Bands.Freq> l = Bands.all(app.qso.contest); // у режимі змагань — ще й частоти змагань (той самий список, що в меню)
            if (i < 0 || i >= l.size()) return App.ok(false, "немає такого діапазону");
            app.applyBand(l.get(i).hz, true);
            synchronized (app.heard) { app.heard.clear(); }
            return App.ok(true, l.get(i).band + " " + l.get(i).mode);
        } }, "band");
        put(new Cmd(0) { String run(App app, Http.Request r, String c) { synchronized (app.heard) { app.heard.clear(); } return App.ok(true, ""); } }, "clear");
        put(new Cmd(0) { String run(App app, Http.Request r, String c) { synchronized (app.mine) { app.mine.clear(); } return App.ok(true, ""); } }, "clearmine");
        put(new Cmd(0) { String run(App app, Http.Request r, String c) {
            app.volume = (int) Math.max(0, Math.min(100, App.num(r.param("v", "100"), 100)));
            app.set("volume", String.valueOf(app.volume));
            app.applyVolume();
            return App.ok(true, app.volume + "%");
        } }, "vol");
        put(new Cmd(0) { String run(App app, Http.Request r, String c) {
            String k = r.param("k", "");
            if ((k.startsWith("x.remote") || k.startsWith("p.remote")) && !r.isLocal()) return App.ok(false, "Вхід з інтернету налаштовується лише на самому пристрої"); // К2: не з мережі й не з сайту
            if (k.equals("p.remote_url")) { app.set("remote_url", r.param("v", "").trim()); return App.ok(true, ""); } // адреса ретранслятора (тести, свій сервер) — лише на пристрої (перевірка вище)
            String res = AppOpts.set(app, k, r.param("v", ""));
            return res != null ? res : App.ok(false, "невідомий параметр");
        } }, "set");
        put(new Cmd(0) { String run(App app, Http.Request r, String c) { return app.contest.cmd(c); } }, "contestnew", "contestshow", "contesthide");
        put(new Cmd(0) { String run(App app, Http.Request r, String c) { // v=start — нові змагання (номер 0001, окремий журнал); on / off
            String v = r.param("v", "");
            if (v.equals("start")) return App.ok(true, app.contest.start());
            String f = app.contest.setOn(v.equals("on") || v.equals("1"));
            return App.ok(true, (app.qso.contest ? "Режим змагань увімкнено: " + app.contest.status() : "Режим змагань вимкнено") + f);
        } }, "contest");
        put(new Cmd(0) { String run(App app, Http.Request r, String c) {
            // 29.11 (правило 10): на самому пристрої — файл у «Завантаження/FT8UA» (телефон і ПК однаково); у браузері здалеку — завантаження файлу
            if (r != null && !r.isLocal() || !(app.pf instanceof App.Files)) return new Json().obj().kv("ok", true).kv("msg", "Звіт Cabrillo завантажується").kv("url", "api/cabrillo").end().toString();
            String f = ((App.Files) app.pf).save(app.contest.fileName(), app.contest.cabrillo().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return App.ok(f != null, f != null ? "Звіт Cabrillo збережено: Завантаження/FT8UA/" + app.contest.fileName() : "Звіт Cabrillo не збережено — немає доступу до теки «Завантаження»");
        } }, "cabrillo");
    }

    // ------------------------------------------------------------------ журнал
    static void log() {
        put(new Cmd(0) { String run(App app, Http.Request r, String c) { return okm(app.logGuard.restore()); } }, "logrestore");
        put(new Cmd(0) { String run(App app, Http.Request r, String c) { app.lgMissing = 0; return App.ok(true, ""); } }, "lgdismiss");
        put(new Cmd(0) { String run(App app, Http.Request r, String c) { // 1.0 LogClear.undoImport
            long from = (long) App.num(app.setting("imp.from", "-1"), -1), to = (long) App.num(app.setting("imp.to", "-1"), -1);
            String live = app.setting("imp.live", "").replaceAll("[^0-9,]", ""); // Д5: живі QSO, записані під час імпорту
            String notLive = live.isEmpty() ? "" : " AND id NOT IN (" + live + ")";
            int n = from < 0 || to <= from ? 0 : ((Number) app.db.query("SELECT COUNT(*) FROM qso WHERE id > ? AND id <= ? AND deleted = 0" + notLive, from, to).get(0)[0]).intValue();
            if (!go(r)) {
                if (n <= 0) return App.ok(false, "Немає імпорту, який можна скасувати");
                String when = new SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.ROOT).format(new Date((long) App.num(app.setting("imp.at", "0"), 0)));
                return ask("Скасувати останній імпорт?", "Імпорт " + when + ": " + n + " QSO буде прибрано з журналу програми. Логбук QRZ.com не змінюється.", "Скасувати імпорт");
            }
            app.logGuard.userShrank(); // В7
            app.db.exec("UPDATE qso SET deleted = 1, updated_at = ? WHERE id > ? AND id <= ? AND deleted = 0" + notLive, app.cycle.now(), from, to);
            app.set("imp.from", "-1"); app.set("imp.to", "-1"); app.set("imp.live", "");
            app.qsoSeq++; app.worked.refresh(true);
            Report.ev("Імпорт скасовано: " + n + " QSO");
            return App.ok(true, "Імпорт скасовано: прибрано " + n + " QSO");
        } }, "impundo");
        put(new Cmd(NEVER | FREE) { String run(App app, Http.Request r, String c) { return logClear(app, r); } }, "logclear");
        put(new Cmd(0) { String run(App app, Http.Request r, String c) { // 1.0 LogTools.editQso: позивний, рапорти, коментар
            long id = (long) App.num(r.param("id", "0"), 0);
            String cs = r.param("call", "").trim().toUpperCase(Locale.ROOT);
            if (id <= 0 || cs.length() < 3 || !cs.matches("[A-Z0-9/]+")) return App.ok(false, "Помилка: позивний"); // Д4: лише A–Z, 0–9 і «/»
            Integer dx = app.cty().dxcc(cs) > 0 ? app.cty().dxcc(cs) : null;
            app.db.exec("UPDATE qso SET call = ?, rst_sent = ?, rst_rcvd = ?, comment = ?, dxcc = ?, updated_at = ? WHERE id = ?", cs, r.param("sent", "").trim(), r.param("rcvd", "").trim(), r.param("cm", ""), dx, app.cycle.now(), id);
            app.qsoSeq++; app.worked.refresh(true);
            Report.ev("QSO змінено: " + id + " " + cs);
            return App.ok(true, "QSO збережено");
        } }, "logedit");
        put(new Cmd(0) { String run(App app, Http.Request r, String c) {
            long id = (long) App.num(r.param("id", "0"), 0);
            app.logGuard.userShrank(); // В7
            app.db.exec("UPDATE qso SET deleted = 1, updated_at = ? WHERE id = ?", app.cycle.now(), id);
            app.qsoSeq++; app.worked.refresh(true);
            Report.ev("QSO видалено: " + id);
            return App.ok(true, "QSO видалено");
        } }, "logdel");
    }

    /** 1.0 LogClear.clearAll: спершу копія ADI, потім очищення. */
    static String logClear(App app, Http.Request r) {
        long n = app.store.count(false);
        if (!go(r)) {
            if (n <= 0) return App.ok(false, "Журнал і так порожній");
            return ask("Очистити журнал програми?", "Буде видалено всі " + n + " QSO у телефоні. Спершу журнал збережеться у «Завантаження/FT8UA/ft8ua_log_до_очищення_….adi». Логбук QRZ.com не змінюється.", "Очистити");
        }
        String name = "ft8ua_log_до_очищення_" + new SimpleDateFormat("yyyyMMdd_HHmm", Locale.ROOT).format(new Date()) + ".adi";
        String where;
        try {
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            Adif.write(app.db, bo, app.qso.myCall);
            where = app.pf instanceof App.Files ? ((App.Files) app.pf).save(name, bo.toByteArray()) : null;
        } catch (Throwable e) { Report.ev("Копія журналу перед очищенням: " + e); where = null; }
        if (where == null) return App.ok(false, "Не вдалося зберегти копію журналу — нічого не видалено");
        app.logGuard.userShrank(); // В7
        app.db.exec("UPDATE qso SET deleted = 1, updated_at = ? WHERE deleted = 0", app.cycle.now());
        app.qsoSeq++; app.worked.refresh(true);
        Report.ev("Журнал очищено: " + n + " QSO, копія " + where);
        return App.ok(true, "Журнал очищено: " + n + " QSO. Копія: " + where);
    }

    // ------------------------------------------------------------------ QRZ, сайт, оновлення, звіт
    static void net() {
        put(new Cmd(NET) { String run(App app, Http.Request r, String c) { return App.ok(true, app.qrz.keyCheckNow()); } }, "qrzkey");
        put(new Cmd(0) { String run(App app, Http.Request r, String c) { return App.ok(true, app.qrz.download()); } }, "qrzdl");
        put(new Cmd(NET) { String run(App app, Http.Request r, String c) { // 1.0 QrzSync.manual: звірка, список відсутніх, «Надіслати»
            if (go(r)) { app.qrz.manualSend(); return App.ok(true, "Надсилаю в QRZ…"); }
            String e = app.qrz.manualCheck();
            if (e != null) return App.ok(false, e.substring(1));
            java.util.List<Qrz.Rec> pm = app.qrz.pendingManual; // Н4: локальна копія — другий запит міг уже забрати список
            if (pm == null) return App.ok(false, "Звірка з QRZ уже йде");
            return ask("Немає в QRZ: " + pm.size() + " QSO", app.qrz.manualList(), "Надіслати");
        } }, "qrzsync");
        put(new Cmd(NEVER) { String run(App app, Http.Request r, String c) { // S5: обірвати всі входи через сайт
            int n = app.remote.gate.active().size();
            if (!go(r)) {
                if (n <= 0) return App.ok(false, "Активних входів через сайт немає");
                return ask("Вийти всюди?", "Буде завершено входів через сайт: " + n + ". Щоб зайти знову, потрібен пароль.", "Вийти всюди");
            }
            app.remote.gate.revokeAll();
            Report.ev("локально: вийти всюди (" + n + ")");
            return App.ok(true, "Усі входи через сайт завершено");
        } }, "remotelogout");
        put(new Cmd(0) { String run(App app, Http.Request r, String c) { app.updater.checkAsync(); return App.ok(true, "Перевіряю оновлення…"); } }, "updcheck"); // п. 20: перевірка — можна й через сайт
        Cmd upd = new Cmd(NEVER | HERE) { String run(App app, Http.Request r, String c) { return update(app, r, c); } }; // натисканням людини на самому пристрої
        upd.here = "Оновлення встановлюється лише на самому пристрої";
        put(upd, "upddl", "updinstall");
        put(new Cmd(0) { String run(App app, Http.Request r, String c) { return report(app, r); } }, "report");
        Cmd crash = new Cmd(NEVER | HERE) { String run(App app, Http.Request r, String c) { return CrashBox.answer(app, "1".equals(r.param("v", ""))); } }; // згода на автозвіт — лише на самому пристрої
        crash.here = "Згода на автозвіт — лише на самому пристрої";
        put(crash, "crash");
    }

    /** Завантаження (upddl) і встановлення (updinstall) оновлення — з вікном підтвердження. */
    static String update(App app, Http.Request r, String c) {
        Updater u = app.updater;
        Updater.Info x = u.info;
        boolean desk = "desk".equals(u.plat());
        if (c.equals("upddl")) {
            if (x == null || !Updater.newer(x, Version.CODE)) return App.ok(false, "Немає нової версії — спершу «Перевірити»");
            if (!go(r)) {
                String n = x.notes.length() > 1500 ? x.notes.substring(0, 1500) + "…" : x.notes;
                return ask("Завантажити версію " + x.version + "?", (n.isEmpty() ? "" : n + "\n\n") + "Розмір " + (x.size + 524288) / 1048576 + " МБ. Файл перевіряється за SHA-256; встановлення — окремою кнопкою.", "Завантажити");
            }
            u.downloadAsync();
            return App.ok(true, "Завантажую " + x.version + "…");
        }
        if (!"ready".equals(u.state) || x == null) return App.ok(false, "Спершу завантажте оновлення");
        if (u.qsoBusy()) return App.ok(false, "Іде QSO або передача — зупиніть і спробуйте ще раз");
        if (!go(r))
            return ask((desk ? "Перезапустити з версією " : "Встановити версію ") + x.version + "?",
                    desk ? "Програма закриється й запуститься нова версія. Журнал і налаштування збережуться." : "Відкриється вікно встановлення Android — підтвердіть там. Журнал і налаштування збережуться.",
                    desk ? "Перезапустити" : "Встановити");
        return okm(u.install());
    }

    /** ZIP → ретранслятор UARO; не вийшло — файлом (Поділитися / завантаження). */
    static String report(App app, Http.Request r) {
        Report.ev("Звіт створено");
        byte[] z = Report.zip(app, app.plat(r));
        Report.Sent s = Report.upload(app, z);
        if (s.ok) { CrashBox.clear(); Report.ev("Звіт надіслано на сервер UARO (" + (z.length + 1023) / 1024 + " КБ)"); return App.ok(true, s.msg); }
        Report.ev("Звіт не надіслано: " + s.msg);
        String why = "На сервер не надіслано: " + s.msg + ". ";
        if (app.pf instanceof App.Sharer) return App.ok(true, why + ((App.Sharer) app.pf).share(Report.zipName(), z));
        return new Json().obj().kv("ok", true).kv("msg", why + "Файл звіту завантажується — надішліть його UT3UTX").kv("href", "api/report.zip").end().toString();
    }

    // ------------------------------------------------------------------ станція: сесія, розробник, час, локатор, вихід
    static void station() {
        put(new Cmd(0) { String run(App app, Http.Request r, String c) { String m = app.session.revert(); return App.ok(m.length() > 0, m); } }, "sessno"); // 1.0: «Ні» — повернути позивний сесії
        put(new Cmd(0) { String run(App app, Http.Request r, String c) { // 1.0: «Змінити» — нова сесія (у вебі — після утримання)
            if (app.session.ok()) return App.ok(false, "Сесія вже для " + app.session.my());
            if (!go(r) && r.param("ok", null) == null && r.param("now", null) == null) return App.ok(true, app.session.askText());
            return App.ok(true, app.session.adopt());
        } }, "sessadopt");
        put(new Cmd(0) { String run(App app, Http.Request r, String c) { // 7 торкань по версії — режим розробника (як 1.0)
            long t = System.currentTimeMillis();
            if (t - app.tapAt > 3000) app.taps = 0;
            app.tapAt = t;
            if (++app.taps >= 7) { app.taps = 0; app.set("dev.unlocked", "1"); return new Json().obj().kv("ok", true).kv("msg", "").kv("dev", true).end().toString(); }
            return App.ok(true, "");
        } }, "vertap");
        put(new Cmd(0) { String run(App app, Http.Request r, String c) { return App.ok(true, app.wavRec.clear()); } }, "wavclear");
        put(new Cmd(NEVER) { String run(App app, Http.Request r, String c) { app.dev.stop(); app.set("dev.unlocked", "0"); return App.ok(true, "Розділ «Розробник» сховано"); } }, "devhide");
        put(new Cmd(0) { String run(App app, Http.Request r, String c) { return App.ok(true, app.clk.gpsSync(false)); } }, "gpstime");
        put(new Cmd(0) { String run(final App app, Http.Request r, String c) {
            if (!(app.pf instanceof App.Gps)) return App.ok(false, "Геолокація недоступна");
            ((App.Gps) app.pf).location(new App.LocDone() {
                public void done(double lat, double lon, String err) {
                    if (err != null) { app.note("Локатор: " + err); return; }
                    String g = Locator.fromLatLon(lat, lon);
                    app.qso.myGrid = g; app.set("my.grid", g);
                    app.note("Локатор: " + g);
                }
            });
            return App.ok(true, "Визначаю локатор…");
        } }, "gpsgrid");
        put(new Cmd(0) { String run(final App app, Http.Request r, String c) {
            Bg.start(new Runnable() { public void run() { app.syncTime(); } }, "ft8ua-sntp");
            return App.ok(true, "Синхронізую час з інтернетом…");
        } }, "synctime");
        put(new Cmd(0) { String run(App app, Http.Request r, String c) { // «Вимкнути FT8UA» — після утримання кнопки (захист від випадкового натискання)
            try { app.qso.setActivated(false); app.station.stopTx(); } catch (Throwable e) { Report.ev("Вимкнення: зупинка передачі — " + e); }
            final App.Platform p0 = app.pf;
            Bg.start(new Runnable() { public void run() {
                try { Thread.sleep(700); } catch (InterruptedException ignored) { } // перервано — вимикаємо одразу
                if (p0 instanceof App.Devices) ((App.Devices) p0).quit();
            } }, "quit");
            return App.ok(true, "FT8UA вимикається");
        } }, "quit");
    }

    /** 0.1.7 (А2): вибір моделі — пресет. VOX → «Керування: CAT», якщо модель вмикає передачу командою; порт один — вибрати його. Повертає, що встановлено (для повідомлення). */
    static String rigPreset(App app, App.Devices dv, String rig) {
        ua.ft8ua.core.cat.Rigs.Rig r = ua.ft8ua.core.cat.Rigs.byName(rig);
        if (r == null) return "";
        String m = "";
        if ("VOX".equals(app.setting("desk.ptt", "VOX")) && ua.ft8ua.core.cat.Cat.hasPtt(r.set)) { app.set("desk.ptt", "CAT"); m += " · керування: CAT"; }
        if (r.set == ua.ft8ua.core.cat.Cat.RIGCTLD) { // 29.11: порт rigctld — з адреси (типово 127.0.0.1:4532), на всіх платформах
            String p = ua.ft8ua.core.cat.Rigctl.portName(app.setting("rigctld_addr", ""));
            if (!p.equals(app.setting("desk.port", ""))) { app.set("desk.port", p); m += " · " + p.split(" — ")[0]; }
        } else if (r.set == ua.ft8ua.core.cat.Cat.OMNIRIG && ua.ft8ua.core.cat.Rigs.bridgeSet(app.setting("desk.port", "")) != r.set) { // міст: порт «OmniRig 1»
            for (String p : dv.serialPorts()) if (ua.ft8ua.core.cat.Rigs.bridgeSet(p) == r.set) { app.set("desk.port", p); m += " · порт " + p.split(" — ")[0]; break; }
        } else if (app.setting("desk.port", "").isEmpty()) {
            java.util.List<String> p = dv.serialPorts();
            if (p != null && p.size() == 1) { app.set("desk.port", p.get(0)); m += " · порт " + p.get(0) + " вибрано сам: він один"; }
        }
        if (!m.isEmpty()) Report.ev("Пресет моделі " + rig + m);
        return m;
    }

    /** 29.11 (правило 10): ПК — USB-GPS-приймач (NMEA) для «Час по GPS» і локатора; у телефона GPS вбудований. */
    static void gpsPortItem(AppOpts.J j, App app) {
        if (!(app.pf instanceof App.Devices) || "phone".equals(app.deviceKind) || !(app.pf instanceof App.Gps)) return;
        java.util.List<String> p = new java.util.ArrayList<String>();
        for (String s : ((App.Devices) app.pf).serialPorts()) if (ua.ft8ua.core.cat.Rigs.bridgeSet(s) < 0) p.add(s);
        String cur = app.setting("gps_port", "");
        if (!cur.isEmpty() && !p.contains(cur)) p.add(0, cur);
        p.add(0, "");
        String[] lab = p.toArray(new String[0]);
        lab[0] = "Немає";
        j.item("s", "x.gpsport", "GPS-приймач", "USB-GPS (NMEA, 4800/9600 бод) — точний час без інтернету і локатор. Порт — не той, що в трансивера").v(cur).opts(p.toArray(new String[0]), lab).f("row", "1").end();
    }

    /** 29.11 (правило 10): модель «Hamlib rigctld» — поле адреси (ПК — свій rigctld, телефон — rigctld на ПК чи Raspberry Pi у мережі). */
    static void rigctlItem(AppOpts.J j, App app, ua.ft8ua.core.cat.Rigs.Rig rg) {
        if (rg == null || rg.set != ua.ft8ua.core.cat.Cat.RIGCTLD) return;
        String a = app.setting("rigctld_addr", "");
        j.item("t", "x.rigctld", "Адреса rigctld", "Комп'ютер, де запущено rigctld (Hamlib), і порт. Цей пристрій — 127.0.0.1:4532; інший у мережі — його адреса, напр. 192.168.1.20:4532 (rigctld з -T 0.0.0.0)")
                .v(a.isEmpty() ? ua.ft8ua.core.cat.Rigctl.HOST + ":" + ua.ft8ua.core.cat.Rigctl.PORT : a).f("ph", "127.0.0.1:4532").end();
    }
    static String setRigctl(App app, String v) {
        Object[] a = ua.ft8ua.core.cat.Rigctl.parse(v);
        if (a == null) return App.ok(false, "Адреса rigctld: хост:порт, напр. 192.168.1.20:4532");
        String s = a[0] + ":" + a[1];
        app.set("rigctld_addr", s);
        app.set("desk.port", ua.ft8ua.core.cat.Rigctl.portName(s));
        String e = app.pf instanceof App.Devices ? ((App.Devices) app.pf).reopenRig() : "";
        return App.ok(true, e == null || e.isEmpty() ? "rigctld: " + s : e);
    }

    static boolean isOmni(String port) { return ua.ft8ua.core.cat.Rigs.isOmni(port); }
    static boolean hasOmni(App.Devices dv) { for (String p : dv.serialPorts()) if (isOmni(p)) return true; return false; }
    /** Чи є в списку портів міст для набору set (OmniRig / rigctld) — тоді модель показуємо. */
    static boolean hasBridge(App.Devices dv, int set) { for (String p : dv.serialPorts()) if (ua.ft8ua.core.cat.Rigs.bridgeSet(p) == set) return true; return false; }

    /** Вибрали порт «OmniRig N» чи «rigctld …» — модель теж міст, керування CAT (передачу вмикає OmniRig / rigctld, як налаштовано в ньому). */
    static String portPreset(App app, String port) {
        int b = ua.ft8ua.core.cat.Rigs.bridgeSet(port);
        String name = b == ua.ft8ua.core.cat.Cat.OMNIRIG ? "OmniRig (Windows)" : b == ua.ft8ua.core.cat.Cat.RIGCTLD ? "Hamlib rigctld" : null;
        if (name == null || name.equals(app.setting("desk.rig", ""))) return "";
        app.set("desk.rig", name);
        if (!"VOX".equals(app.setting("desk.ptt", "VOX"))) app.set("desk.ptt", "CAT");
        Report.ev("Порт " + port + ": модель " + name);
        return " · модель: " + name;
    }
}
