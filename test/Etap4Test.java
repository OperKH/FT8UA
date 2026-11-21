package ua.ft8ua.core;

import java.util.*;

/** Етап 4 (аналіз коду 19.11): В2, В3, В6 … — по перевірці на знахідку. */
public class Etap4Test {
    static int fails = 0, n = 0;
    static void check(String w, boolean ok) { n++; if (!ok) fails++; System.out.println((ok ? "  ✓ " : "  ✗ ") + w); }

    static long simNow;

    static QsoEngine engine(String call, String grid) {
        QsoEngine q = new QsoEngine(new QsoEngine.Env() {
            public long now() { return simNow; }
            public boolean excluded(String c) { return false; }
            public boolean worked(String c) { return false; }
            public boolean workedOtherBand(String c) { return false; }
            public boolean workedTodayOnBand(String c) { return false; }
            public String continent(String c) { return "EU"; }
            public long heardMeAt(String c) { return 0; }
            public String gridOf(String c) { return ""; }
            public boolean loggedRecently(String c, long b, String m, long t) { return false; }
            public void logQso(QsoEngine.Qso x) { }
        });
        q.myCall = call; q.myGrid = grid; q.txHz = 1500;
        return q;
    }

    public static void main(String[] a) throws Exception {
        lateTx();
        compound();
        bandChange();
        remoteDecay();
        sntp();
        appLog();
        kod2();
        zh12();
        midnight();
        d9();
        System.out.println(fails == 0 ? "ЕТАП 4: УСІ " + n + " ПЕРЕВІРОК ЗЕЛЕНІ" : "ЕТАП 4: ПРОВАЛЕНО " + fails + " з " + n);
        System.exit(fails == 0 ? 0 : 1);
    }

    /** В3: складені й нестандартні позивні — у <…>, як WSJT-X; в ефір іде повний позивний. */
    static void compound() {
        String[][] pairs = {{"SP/UR5EU", "K1ABC"}, {"UR5EU/M", "K1ABC"}, {"EM30UA", "K1ABC"}, {"UT3UTX", "EM30UA"}, {"UT3UTX", "SP/UR5EU"}};
        for (String[] p : pairs) {
            QsoEngine q = engine(p[0], "KO50");
            q.target = p[1]; q.targetSnr = -12;
            for (int o = 1; o <= 6; o++) {
                String t = q.textFor(o);
                Ft8Tx.Prepared pr = Ft8Tx.prepare(new Msg77(), t);
                String sent = pr.sent == null ? "" : pr.sent.trim();
                boolean full = sent.replace("<", "").replace(">", "").contains(p[0]) && (o == 6 || sent.replace("<", "").replace(">", "").contains(p[1]));
                boolean free = pr.i3 == 0 && pr.n3 == 0;
                check("В3: " + p[0] + "↔" + p[1] + " крок " + o + ": «" + t + "» → «" + sent + "»", pr.ok() && full && !free && sent.equals(t));
            }
        }
        QsoEngine q = engine("UT3UTX", "KO50"); q.target = "K1ABC"; q.targetSnr = -5;
        check("В3: стандартні позивні — без змін", "K1ABC UT3UTX KO50".equals(q.textFor(1)) && "K1ABC UT3UTX R-05".equals(q.textFor(3)) && "CQ UT3UTX KO50".equals(q.textFor(6)));
        q = engine("UT3UTX/P", "KO50"); q.target = "K1ABC";
        check("В3: /P — стандартне (тип 2)", "K1ABC UT3UTX/P KO50".equals(q.textFor(1)));
        Rx r = new Rx("UT3UTX <SP/UR5EU> -12", 0, 0, 1000, 0, 14074000, false);
        check("В3: прийом «UT3UTX <SP/UR5EU> -12» — відправник SP/UR5EU, крок 2", "SP/UR5EU".equals(r.from) && r.order() == 2);
    }

    /** В6: записане на попередньому діапазоні не розшифровується й не позначається новим. */
    static void bandChange() {
        simNow = 1_700_000_000_000L;
        Cycle cy = new Cycle(() -> simNow);
        QsoEngine q = engine("UT3UTX", "KO50");
        q.band = 14074000;
        Station st = new Station(cy, q, new Station.AudioOut() {
            public int rate() { return 12000; }
            public void play(float[] w) { }
            public void stop() { }
        }, on -> { });
        st.syncDecode = true;
        final List<Long> got = new ArrayList<>();
        st.events = new Station.Events() {
            public void decoded(long s, List<Rx> fresh, List<Rx> all, boolean full, long ms) { got.add(s); }
            public void tx(String text, boolean on) { }
        };
        long s0 = cy.startOf(simNow);
        float[] x = new float[12000];
        st.onAudio(x, 0, x.length, s0);
        check("В6: буфер записано на 20 м", st.bandOf(s0) == 14074000L);
        q.band = 7074000; // діапазон змінено під час розшифровки
        st.decodeNow(s0, true);
        check("В6: розшифровка старого діапазону відкинута (подій " + got.size() + ")", got.isEmpty());
        q.band = 14074000;
        st.decodeNow(s0, true);
        check("В6: той самий діапазон — розшифровано", got.size() == 1);
        st.newBand();
        check("В6: нова частота — буфери очищено", st.buffer(s0) == null);
    }

    /** Д1: невдалі входи з різних адрес — наростаюча затримка (≤ 1 хв), лічильник згасає; власник не лишається на 15 хв без входу. */
    static void remoteDecay() throws Exception {
        final Map<String, String> store = new HashMap<>();
        ua.ft8ua.core.web.RemoteGate g = new ua.ft8ua.core.web.RemoteGate(r -> ua.ft8ua.core.web.Http.Response.text(200, "ok"), new ua.ft8ua.core.web.RemoteGate.Store() {
            public String get(String k) { return store.get(k); }
            public void put(String k, String v) { store.put(k, v); }
        }, line -> { });
        final long[] now = {1_700_000_000_000L};
        g.clock = () -> now[0];
        g.setEnabled(true);
        g.setPin("Good 4321");
        for (int ip = 0; ip < 4; ip++) for (int i = 0; i < 5; i++) login(g, "10.0.0." + ip, "bad0000" + i);
        check("аудит 20.11: після 20 невдалих з 4 адрес власник зі своїм паролем входить (глобальне блокування не відмовляє всім)", login(g, "10.0.0.9", "Good 4321") == 200);
        login(g, "10.0.2.1", "bad00009");
        check("аудит 20.11: під час глобального блокування — не частіше спроби на 5 с", login(g, "10.0.0.9", "Good 4321") == 429);
        now[0] += 5_100;
        check("аудит 20.11: через 5 с власник знову входить", login(g, "10.0.0.9", "Good 4321") == 200);
        // атака з h4/v3: раз на хвилину хибний пароль з нових адрес — власник з паролем раз на 10 с має входити
        int okN = 0, tries = 0;
        for (int t = 0; t < 360; t++) { now[0] += 10_000; if (t % 6 == 0) login(g, "10.9." + (t / 6) + ".1", "bad" + t); tries++; if (login(g, "10.0.0.9", "Good 4321") == 200) okN++; }
        check("аудит 20.11: атака «тримати блокування» — власник входить (" + okN + "/" + tries + ")", okN > tries * 0.8);
        for (int i = 0; i < 5; i++) { now[0] += 5_100; login(g, "2001:db8:1:2::" + (i + 1), "bad00001"); }
        now[0] += 5_100;
        boolean same = login(g, "2001:db8:1:2::99", "Good 4321") == 429;
        now[0] += 5_100;
        check("аудит 20.11: IPv6 — 5 невдалих з різних адрес однієї мережі /64 блокують усю мережу, інша мережа входить", same && login(g, "2001:db8:1:3::1", "Good 4321") == 200);
        now[0] += 61_000;
        check("Д1: через хвилину власник входить (а не через 15 хв)", login(g, "10.0.0.9", "Good 4321") == 200);
        now[0] += 16 * 60_000L;
        for (int ip = 0; ip < 3; ip++) login(g, "10.0.1." + ip, "bad00001");
        check("Д1: після 15 хв тиші лічильник згас — кілька невдалих не блокують інших", login(g, "10.0.0.8", "Good 4321") == 200);
    }

    static int login(ua.ft8ua.core.web.RemoteGate g, String ip, String pin) throws Exception {
        ua.ft8ua.core.web.Http.Request r = new ua.ft8ua.core.web.Http.Request("POST", "/api/remote/login");
        r.client = ip;
        r.body = ("pin=" + java.net.URLEncoder.encode(pin, "UTF-8")).getBytes("UTF-8");
        r.remote = true;
        return g.handle(r).status;
    }

    /** Аналіз коду 19.11, ч. 2: Н8 (права передачі через сайт), Н3/Н2/Н4 (QRZ). */
    static void kod2() throws Exception {
        ua.ft8ua.core.web.RemoteGate g = new ua.ft8ua.core.web.RemoteGate(r -> ua.ft8ua.core.web.Http.Response.text(200, "ok"), new ua.ft8ua.core.web.RemoteGate.Store() {
            public String get(String k) { return null; }
            public void put(String k, String v) { }
        }, line -> { });
        check("Н8: годинник, частота змагань, PTT/порт — лише з правом передачі", g.txKeys.containsAll(Arrays.asList("x.utcdelay", "x.contest", "x.contest_freq", "w.rig", "w.port", "w.ptt")) && g.txCmds.contains("contest"));
        java.io.File db = java.io.File.createTempFile("etap4q", ".db"); db.delete();
        App a = new App(new ua.ft8ua.desk.JdbcDb(db.getPath()), new P(), System::currentTimeMillis);
        a.set("my.call", "UT3UTX"); a.set("my.grid", "KO50"); a.loadSettings();
        a.set("qrz_api", "TEST-KEY-0000-0000");
        boolean before = a.qrz.canSend();
        a.set("qrz_book_call", "UT3UTX");
        check("Н3: власник логбука невідомий — не надсилати; відомий — так", !before && a.qrz.canSend());
        long now = 1_800_000_000_000L;
        boolean empty = a.qrz.fullDue(now);
        a.set("qrz_conf_all", String.valueOf(now));
        check("Н2: повний логбук QRZ — не частіше раз на добу (і після перезапуску)", empty && !a.qrz.fullDue(now + 6 * 3600_000L) && a.qrz.fullDue(now + 25 * 3600_000L));
        // 19.11 (автор): короткий обрив зв'язку з сайтом — автопілот продовжує; довгий — ні (К3)
        a.qso.autopilot = true; a.qso.setActivated(true);
        a.remote.lost(now);
        boolean stopped = !a.qso.autopilot && !a.qso.activated();
        boolean resumed = a.remote.back(now + 60_000L) && a.qso.autopilot && a.qso.activated();
        check("обрив з сайтом: стоп одразу, за 1 хв зв'язок повернувся — автопілот продовжує", stopped && resumed);
        a.remote.lost(now); boolean late = a.remote.back(now + 3 * 60_000L);
        check("обрив довший за 2 хв — автопілот лишається вимкненим", !late && !a.qso.autopilot && !a.qso.activated());
        a.qso.autopilot = false; a.qso.setActivated(false); a.remote.lost(now);
        check("до обриву автопілот був вимкнений — не вмикається", !a.remote.back(now + 10_000L) && !a.qso.autopilot);
        a.qso.autopilot = true; a.qso.setActivated(true); a.remote.lost(now); a.remote.back(now + 1000L);
        check("після відновлення повторний підйом без нового обриву — ні", !a.remote.back(now + 2000L));
        a.stopAll();
        a.qrz.running.set(true);
        boolean threw = false;
        try { a.qrz.missing(0); } catch (Exception e) { threw = true; }
        a.qrz.running.set(false);
        check("Н4: друга звірка з QRZ, поки йде перша, — відмова", threw);
        a.close();
    }

    /** Д8: відповідь SNTP перевіряється. */
    static void sntp() {
        long t1 = 1_700_000_000_000L, t4 = t1 + 40;
        byte[] req = new byte[48]; req[0] = 0x1B; Sntp.put(req, 40, t1);
        byte[] ok = new byte[48]; ok[0] = 0x24; ok[1] = 2; System.arraycopy(req, 40, ok, 24, 8); Sntp.put(ok, 32, t1 + 520); Sntp.put(ok, 40, t1 + 521);
        long[] r = Sntp.parse(req, ok, 48, t1, t4, 1500);
        check("Д8: добра відповідь — поправка ≈ 500 мс", r != null && Math.abs(r[0] - 500) <= 2);
        byte[] b = ok.clone(); b[0] = (byte) (0xC0 | 0x24);
        check("Д8: LI = 3 — відкинуто", Sntp.parse(req, b, 48, t1, t4, 1500) == null);
        b = ok.clone(); b[1] = 16;
        check("Д8: stratum 16 — відкинуто", Sntp.parse(req, b, 48, t1, t4, 1500) == null);
        check("Д8: коротка відповідь — відкинуто", Sntp.parse(req, ok, 40, t1, t4, 1500) == null);
        b = ok.clone(); b[24] ^= 1;
        check("Д8: не на наш запит — відкинуто", Sntp.parse(req, b, 48, t1, t4, 1500) == null);
        b = ok.clone(); Arrays.fill(b, 40, 48, (byte) 0);
        check("Д8: нульовий час — відкинуто", Sntp.parse(req, b, 48, t1, t4, 1500) == null);
        b = ok.clone(); Sntp.put(b, 32, t1 + 3L * 86400000); Sntp.put(b, 40, t1 + 3L * 86400000 + 1);
        check("Д8: поправка 3 доби — відкинуто", Sntp.parse(req, b, 48, t1, t4, 1500) == null);
    }

    /** Ж1/Ж2 (ефір 19.11): зміна позивного вимикає й АВТО; хто не відповів на всі виклики — автопілот не кличе ~30 хв. */
    static void zh12() throws Exception {
        simNow = 1_700_000_000_000L;
        QsoEngine q = engine("UT3UUE", "KO50");
        q.autopilot = true; q.setActivated(true);
        Rx cq = new Rx("CQ 5B4AMM KM64", -10, 0, 1200, 0, q.band, false);
        q.start(q.pick(Arrays.asList(cq), null));
        boolean called = "5B4AMM".equals(q.target()) && q.order() == 1;
        for (int i = 0; i < 7 && "5B4AMM".equals(q.target()); i++) { simNow += 15_000L; q.silent(1 - q.mySeq()); }
        check("Ж2: 6 викликів без відповіді — ціль відпущено, позначено «не відповідає»", called && !"5B4AMM".equals(q.target()) && q.noAnswer.containsKey("5B4AMM"));
        simNow += 16 * 60_000L;
        check("Ж2: за 16 хв автопілот її не кличе (раніше пауза 15 хв від старту)", q.pick(Arrays.asList(cq), null) == null);
        simNow += 15 * 60_000L;
        check("Ж2: за 31 хв — можна знову", q.pick(Arrays.asList(cq), null) != null);
        QsoEngine m = engine("UT3UUE", "KO50"); m.autopilot = true; m.setActivated(true);
        m.noAnswer.put("5B4AMM", simNow);
        m.callStation(cq);
        check("Ж2: ручний виклик оператором — дозволено", "5B4AMM".equals(m.target()) && m.pick(Arrays.asList(cq), null) == null);
        QsoEngine r = engine("UT3UUE", "KO50"); r.autopilot = true; r.setActivated(true);
        r.start(new Rx("CQ HA1TIB JN86", -8, 0, 1300, 0, r.band, false));
        r.parse(new ArrayList<Rx>(Arrays.asList(new Rx("UT3UUE HA1TIB -08", -8, 0, 1300, 1 - r.mySeq(), r.band, false))));
        boolean replied = "HA1TIB".equals(r.target()) && r.order() == 3;
        for (int i = 0; i < 7 && "HA1TIB".equals(r.target()); i++) { simNow += 15_000L; r.silent(1 - r.mySeq()); }
        check("Ж2: відповіла, але QSO не завершено — «не відповідає» не ставиться", replied && !"HA1TIB".equals(r.target()) && !r.noAnswer.containsKey("HA1TIB"));

        java.io.File db = java.io.File.createTempFile("etap4z", ".db"); db.delete();
        App a = new App(new ua.ft8ua.desk.JdbcDb(db.getPath()), new P(), System::currentTimeMillis);
        a.set("my.call", "UT3UTX"); a.set("my.grid", "KO50"); a.set("owner_call", "UT3UTX"); a.loadSettings();
        a.qso.autopilot = true; a.set("autopilot", "1"); a.qso.setActivated(true);
        String res = AppOpts.set(a, "x.call", "UT3UUE");
        check("Ж1: зміна позивного — TX і АВТО вимкнено, з поясненням", !a.qso.autopilot && !a.qso.activated() && "0".equals(a.setting("autopilot", "")) && String.valueOf(a.noteText).contains("АВТО вимкнено") && "UT3UUE".equals(a.qso.myCall));
        a.qso.autopilot = true; a.qso.setActivated(true);
        res = AppOpts.set(a, "x.call", "ut3uue");
        check("Ж1: той самий позивний — АВТО не чіпаємо", a.qso.autopilot && a.qso.activated() && !res.contains("АВТО"));
        String js = new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get("web/ua2_core.js")), "UTF-8");
        check("Ж1: екран — АВТО без передачі лише рамкою (half), не як робота", js.contains("S.auto ? (S.act ? ' on' : ' half')"));
        a.stopAll();
        a.close();
    }

    static final class P implements App.Platform, App.Files {
        final Map<String, byte[]> files = new HashMap<>();
        public Station.AudioOut audioOut() { return new Station.AudioOut() { public int rate() { return 48000; } public void play(float[] w) { } public void stop() { } }; }
        public Station.Ptt ptt() { return on -> { }; }
        public boolean setDial(long hz) { return true; }
        public byte[] asset(String nm) { return null; }
        public String save(String name, byte[] data) { files.put(name, data); return name; }
        public byte[] load(String name) { return files.get(name); }
    }

    static long addQso(App a, String call, long at) {
        ua.ft8ua.core.db.LogStore.Qso q = new ua.ft8ua.core.db.LogStore.Qso();
        q.uuid = UUID.randomUUID().toString(); q.call = call; q.mode = "FT8"; q.band = "20m"; q.date = "20261119"; q.timeOn = "120000";
        a.store.add(q, at);
        return ((Number) a.db.query("SELECT MAX(id) FROM qso").get(0)[0]).longValue();
    }

    static String cmd(App a, String c) {
        ua.ft8ua.core.web.Http.Request r = new ua.ft8ua.core.web.Http.Request("POST", "/api/cmd?c=" + c);
        r.client = "127.0.0.1";
        return Commands.cmd(a, r);
    }

    static int live(App a) { return ((Number) a.db.query("SELECT COUNT(*) FROM qso WHERE deleted = 0").get(0)[0]).intValue(); }

    /** В7, Д5, Д10 — журнал. */
    static void appLog() throws Exception {
        java.io.File db = java.io.File.createTempFile("etap4", ".db"); db.delete();
        P pf = new P();
        App a = new App(new ua.ft8ua.desk.JdbcDb(db.getPath()), pf, System::currentTimeMillis);
        a.set("my.call", "UT3UTX"); a.set("my.grid", "KO50"); a.loadSettings();
        // В7: автокопія на 3 QSO, видалення одного, «перезапуск» до перезапису автокопії
        long id1 = addQso(a, "K1ABC", 1), id2 = addQso(a, "K1ABD", 1); addQso(a, "K1ABE", 1);
        java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
        Adif.write(a.db, bo, "UT3UTX");
        pf.files.put(a.logGuard.adiName(), bo.toByteArray());
        a.set("adi_count.UT3UTX", "3");
        cmd(a, "logdel&id=" + id1);
        a.shrinkOk = false; // перезапуск: у пам'яті прапорця вже немає
        a.lgMissing = 0;
        a.logGuard.check();
        check("В7: після видалення й перезапуску — не пропонує «повернути» видалене (lgMissing " + a.lgMissing + ")", a.lgMissing == 0 && a.logGuard.shrank());
        for (int i = 0; i < 80 && a.logGuard.shrank(); i++) Thread.sleep(100);
        check("В7: автокопію перезаписано (QSO в ній: " + LogGuard.eors(pf.files.get(a.logGuard.adiName())) + ")", LogGuard.eors(pf.files.get(a.logGuard.adiName())) == 2 && !a.logGuard.shrank());
        // Д5: «Скасувати імпорт» не чіпає QSO, записане автоматом під час імпорту
        long from = ((Number) a.db.query("SELECT MAX(id) FROM qso").get(0)[0]).longValue();
        long impAt = 1_700_000_000_123L;
        addQso(a, "DL1AA", impAt); long liveId = addQso(a, "DL1BB", impAt + 5000); addQso(a, "DL1CC", impAt);
        long to = ((Number) a.db.query("SELECT MAX(id) FROM qso").get(0)[0]).longValue();
        a.set("imp.from", String.valueOf(from)); a.set("imp.to", String.valueOf(to)); a.set("imp.live", WebApi.liveIds(a, from, to, impAt));
        int before = live(a);
        cmd(a, "impundo&go=1");
        boolean kept = ((Number) a.db.query("SELECT deleted FROM qso WHERE id = ?", liveId).get(0)[0]).intValue() == 0;
        check("Д5: скасовано 2 імпортовані, живе QSO лишилось", kept && live(a) == before - 2);
        // Д10: справжнє QSO після виходу з тестового ефіру з позивним із тесту — не «ТЕСТ»
        a.dev.offAt = a.cycle.now() - 1000;
        a.dev.devCalls.add("SP0DEV");
        check("Д10: QSO, почате в тестовому ефірі, — тестове", a.dev.isTestQso("SP0DEV", a.dev.offAt - 30000));
        check("Д10: QSO, почате після виходу, — справжнє", !a.dev.isTestQso("SP0DEV", a.cycle.now()));
        // Windows 19.11: «Змінити позивний?» англійською — текст теж англійською
        a.set("owner_call", "UR5EU");
        a.set("lang", "1");
        String en = a.session.askText();
        a.set("lang", "0");
        String ua = a.session.askText();
        check("Сесія: текст підтвердження англійською без кирилиці: " + en.replace("\n", " "), !en.isEmpty() && !en.matches("(?s).*[А-Яа-яЇїІіЄєҐґ].*") && ua.contains("Почнеться сесія"));
        a.close();
    }

    /** В2: таймер стояв — передача в цьому слоті не починається запізно. */
    static void lateTx() {
        for (int late = 0; late < 2; late++) {
            simNow = 1_700_000_000_000L;
            Cycle cy = new Cycle(() -> simNow);
            QsoEngine q = engine("UT3UTX", "KO50");
            final List<String> ev = new ArrayList<>();
            Station st = new Station(cy, q, new Station.AudioOut() {
                public int rate() { return 12000; }
                public void play(float[] w) { ev.add("play"); }
                public void stop() { }
            }, on -> ev.add(on ? "ptt+" : "ptt-"));
            q.cq(cy.seqNow());
            q.setActivated(true);
            long s0 = cy.startOf(simNow);
            while (cy.seq(s0) != q.mySeq()) s0 += cy.slotMs();
            s0 += 2 * cy.slotMs();
            simNow = s0 + 100; st.tick();
            simNow = s0 + (late == 1 ? 3000 : 520); st.tick();
            if (late == 0) check("В2: вчасний старт — звук грає " + ev, ev.contains("play"));
            else check("В2: запізнення 2,5 с — звук не грає, PTT знято " + ev, !ev.contains("play") && "ptt-".equals(ev.get(ev.size() - 1)) && !st.transmitting());
        }
    }
    /** Дочитка 19.11 Д3q: звірка ±2 хв з QRZ переходить через північ. */
    static void midnight() {
        Set<String> have = new HashSet<String>();
        have.add(Qrz.confKey("DL1AA", "20261120", "0000"));
        Qrz.Rec r = new Qrz.Rec(); r.call = "DL1AA"; r.date = "20261119"; r.time = "2359";
        check("Д3q: 23:59 у журналі, 00:00 наступної доби в QRZ — є", Qrz.present(have, r));
        Qrz.Rec r2 = new Qrz.Rec(); r2.call = "DL1AA"; r2.date = "20261120"; r2.time = "0001";
        have.clear(); have.add(Qrz.confKey("DL1AA", "20261119", "2359"));
        check("Д3q: і навпаки — 00:01 проти 23:59 попередньої доби", Qrz.present(have, r2));
        check("Д3q: кінець року", Qrz.shiftDay("20261231", 1).equals("20270101") && Qrz.shiftDay("20270101", -1).equals("20261231"));
    }

    /** Д9: відправник CQ для a7 — позивний перед локатором, не модифікатор. */
    static void d9() {
        Ft8Wsjt d = new Ft8Wsjt();
        check("Д9: CQ DX K1ABC FN42 → K1ABC", "K1ABC".equals(d.cqSender("CQ DX K1ABC FN42".split(" "))));
        check("Д9: CQ POTA UT3UTX KO50 → UT3UTX", "UT3UTX".equals(d.cqSender("CQ POTA UT3UTX KO50".split(" "))));
        check("Д9: CQ K1ABC FN42 → K1ABC", "K1ABC".equals(d.cqSender("CQ K1ABC FN42".split(" "))));
        check("Д9: CQ K1ABC → K1ABC; CQ DX K1ABC → K1ABC", "K1ABC".equals(d.cqSender("CQ K1ABC".split(" "))) && "K1ABC".equals(d.cqSender("CQ DX K1ABC".split(" "))));
    }
}
