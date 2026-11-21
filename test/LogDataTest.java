package ua.ft8ua.core;

import ua.ft8ua.core.db.LogStore;
import ua.ft8ua.desk.JdbcDb;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/**
 * K11: прямі тести журнальних модулів — експорт Adif ↔ імпорт AdiImport (туди й назад), LogSum (підсумок і DXCC),
 * DayStats (лічильники доби), Qsl (лист, картка — без секретів), межі AppOpts.set. Без мережі.
 *   LogDataTest ТЕКА ASSETS
 */
public class LogDataTest {
    static int fails = 0, n = 0;
    static void c(String w, boolean ok, Object got) { n++; if (!ok) fails++; System.out.println((ok ? "  ✓ " : "  ✗ ") + w + (ok ? "" : " → " + got)); }

    static App newApp(File dbf, final File assets) throws Exception {
        dbf.delete();
        return new App(new JdbcDb(dbf.getPath()), new App.Platform() {
            public Station.AudioOut audioOut() { return new Station.AudioOut() { public int rate() { return 48000; } public void play(float[] w) { } public void stop() { } }; }
            public Station.Ptt ptt() { return new Station.Ptt() { public void ptt(boolean on) { } }; }
            public boolean setDial(long hz) { return true; }
            public byte[] asset(String nm) { try { File f = new File(assets, nm); return f.isFile() ? Files.readAllBytes(f.toPath()) : null; } catch (IOException e) { return null; } }
        }, Cycle.SYSTEM);
    }

    static LogStore.Qso q(String call, String grid, String mode, String band, String date, String time, String comment) {
        LogStore.Qso q = new LogStore.Qso();
        q.call = call; q.grid = grid; q.mode = mode; q.band = band; q.freq = band.equals("40m") ? "7.074000" : "14.074000"; q.date = date; q.timeOn = time;
        q.dateOff = date; q.timeOff = time; q.rstSent = "-10"; q.rstRcvd = "-12"; q.station = "UT3UTX"; q.myGrid = "KO50"; q.comment = comment;
        return q;
    }

    public static void main(String[] a) throws Exception {
        File dir = new File(a.length > 0 ? a[0] : "logdatatest"); dir.mkdirs();
        File assets = new File(a.length > 1 ? a[1] : "assets");
        App app = newApp(new File(dir, "src.db"), assets);
        app.qso.myCall = "UT3UTX"; app.qso.myGrid = "KO50";

        // ---- журнал: 6 QSO + тестове + видалене
        LogStore.Qso[] qs = {
                q("DL1ABC", "JO62", "FT8", "40m", "20261110", "101500", "Distance: 1200 km, QSO by FT8UA"),
                q("SP9UPH", "JO90", "FT8", "40m", "20261111", "120000", "Привіт <тест> & «лапки»"),
                q("JA1XYZ", "PM95", "FT4", "20m", "20261112", "033000", ""),
                q("W1AW", "FN31", "SSB", "20m", "20251231", "235959", ""),
                q("UR5ABC/P", "KO50", "FT8", "40m", "20261113", "080000", ""),
                q("UR5ABC", "KO50", "FT8", "20m", "20261113", "081500", ""),
        };
        qs[0].qsl = true; qs[2].lotw = true; qs[0].dxcc = 230;
        for (LogStore.Qso x : qs) app.store.add(x, 1L);
        app.store.add(q("TEST1", "KO50", "FT8", "40m", "20261113", "090000", TestAir.MARK), 1L);
        LogStore.Qso del = q("DEL1AA", "KO50", "FT8", "40m", "20261113", "091500", ""); del.deleted = true; app.store.add(del, 1L);

        // ---- Adif: довжина тегу в байтах UTF-8, порожні/NULL поля пропущено
        StringBuilder b = new StringBuilder();
        Adif.f(b, "COMMENT", "Київ"); Adif.f(b, "NAME", null); Adif.f(b, "X", "  ");
        c("Adif.f: довжина в байтах UTF-8, порожні й NULL пропущено", b.toString().equals("<COMMENT:8>Київ "), b);

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Adif.write(app.db, out, "UT3UTX");
        String adi = new String(out.toByteArray(), StandardCharsets.UTF_8);
        int eor = adi.split("<EOR>", -1).length - 1;
        c("експорт: заголовок ADIF 3.1.4, PROGRAMID FT8UA", adi.contains("<ADIF_VER:5>3.1.4") && adi.contains("<PROGRAMID:5>FT8UA <EOH>"), adi.substring(0, Math.min(80, adi.length())));
        c("експорт: 7 записів (видалене не йде; тестове — йде, як і в журналі)", eor == 7, eor);
        c("експорт: за датою (W1AW 2025 — першим)", adi.indexOf("W1AW") < adi.indexOf("DL1ABC") && adi.indexOf("DL1ABC") < adi.indexOf("SP9UPH"), "");
        c("експорт: QSL_RCVD і LOTW_QSL_RCVD лише для підтверджених", adi.split("QSL_RCVD:1>Y", -1).length - 1 == 2 && adi.contains("<LOTW_QSL_RCVD:1>Y"), "");
        c("експорт: DXCC і підпис FT8UA", adi.contains("<DXCC:3>230") && adi.contains("QSO by FT8UA"), "");

        // ---- туди й назад: імпорт у порожню базу
        File f = new File(dir, "rt.adi"); Files.write(f.toPath(), out.toByteArray());
        File db2f = new File(dir, "dst.db"); db2f.delete();
        JdbcDb db2 = new JdbcDb(db2f.getPath());
        LogStore ls2 = new LogStore(db2); ls2.create();
        AdiImport.Result r = new AdiImport(db2, ls2, "UT3UTX", 2L).run(f, null);
        c("туди й назад: імпортовано 7, помилок 0", r.added == 7 && r.errors == 0, r);
        String cols = "call, grid, mode, band, freq, qso_date, time_on, rst_sent, rst_rcvd, comment, qsl_rcvd <> 0, lotw_rcvd <> 0";
        List<Object[]> s1 = app.db.query("SELECT " + cols + " FROM qso WHERE deleted = 0 ORDER BY qso_date, time_on");
        List<Object[]> s2 = db2.query("SELECT " + cols + " FROM qso WHERE deleted = 0 ORDER BY qso_date, time_on");
        boolean same = s1.size() == s2.size();
        String diff = "";
        for (int i = 0; same && i < s1.size(); i++)
            for (int k = 0; k < s1.get(i).length; k++) {
                String x = String.valueOf(s1.get(i)[k]), y = String.valueOf(s2.get(i)[k]);
                if (k == 4) { x = String.valueOf(App.num(x, 0)); y = String.valueOf(App.num(y, 0)); } // частота: 7.074000 = 7.074
                if (x.equals("null")) x = ""; if (y.equals("null")) y = ""; // порожнє поле в ADI не пишеться → NULL
                if (!x.equals(y)) { same = false; diff = i + "/" + k + ": " + x + " ≠ " + y; }
            }
        c("туди й назад: позивний, локатор, режим, діапазон, частота, дата/час, рапорти, коментар (кирилиця, <>&), QSL — однакові", same, diff);
        AdiImport.Result r2 = new AdiImport(db2, ls2, "UT3UTX", 3L).run(f, null);
        c("повторний імпорт власного експорту — 0 нових", r2.added == 0 && ls2.count(false) == 7, r2);
        db2.close();

        // ---- LogSum
        String js = LogSum.json(app, false);
        c("LogSum: 6 QSO (тестове й видалене не враховано)", js.contains("\"total\":6"), js.substring(0, Math.min(200, js.length())));
        c("LogSum: підтверджено 2 (QSL 1, LoTW 1)", js.contains("\"conf\":2") && js.contains("\"lotw\":1"), "");
        c("LogSum: позивних 5 (UR5ABC/P = UR5ABC)", js.contains("\"calls\":5"), "");
        c("LogSum: режими й роки", js.contains("\"FT8\":4") && js.contains("\"FT4\":1") && js.contains("\"SSB\":1") && js.contains("\"2025\":1") && js.contains("\"2026\":5"), "");
        c("LogSum: квадратів 5 (KO50 двічі)", js.contains("\"sq\":5"), "");
        app.set("logsum_ft", "1");
        String jf = LogSum.json(app, true);
        c("LogSum: лише FT8/FT4 — 5", jf.contains("\"total\":5") && jf.contains("\"fto\":true"), "");
        app.set("logsum_ft", "0");
        String dx = LogSum.dxcc(app);
        c("DXCC: зроблено 5 країн (Німеччина, Польща, Японія, США, Україна), підтверджено 2", dx.contains("\"worked\":5") && dx.contains("\"conf\":2"), dx);
        c("DXCC: діапазони від довшого (40 м перед 20 м)", dx.indexOf("\"40m\"") >= 0 && dx.indexOf("\"40m\"") < dx.indexOf("\"20m\""), dx);
        c("bandM: 40m=40, 70cm=0.7, сміття=-1", LogSum.bandM("40m") == 40 && Math.abs(LogSum.bandM("70cm") - 0.7) < 1e-9 && LogSum.bandM("abc") == -1 && LogSum.bandM(null) == -1, "");

        // ---- DayStats
        DayStats ds = app.dayStats;
        int[] c0 = ds.counts(null);
        ds.onCalled("DL1ABC UT3UTX KO50"); ds.onCalled("DL1ABC/P UT3UTX -10"); ds.onCalled("CQ UT3UTX KO50"); ds.onCalled("<...> UT3UTX"); ds.onCalled(null);
        ds.onDecoded(Arrays.asList(new Rx("CQ SP9UPH JO90", -10, 0.1f, 1200, 0, 7074000, false), new Rx("UT3UTX SP9UPH R-10", -5, 0.1f, 1200, 0, 7074000, false),
                new Rx("CQ JA1XYZ PM95", -20, 0.2f, 800, 1, 7074000, false)));
        ds.onDecoded(null);
        int[] c1 = ds.counts(null);
        c("DayStats: кому передавав — 1 (DL1ABC/P = DL1ABC; CQ, <...>, null не рахуються)", c1[0] - c0[0] == 1, Arrays.toString(c1));
        c("DayStats: почув 2 станції з 2 країн (SP9UPH двічі — один раз)", c1[1] - c0[1] == 2 && c1[2] - c0[2] == 2, Arrays.toString(c1));
        int[] old = ds.counts("19990101");
        c("DayStats: чужа доба без даних — нулі", old[0] == 0 && old[1] == 0 && old[2] == 0, Arrays.toString(old));

        c("віддалений доступ без пароля — не вмикається", AppOpts.set(app, "x.remoteon", "1").contains("false"), "");

        // ---- Qsl: лист і картка без секретів
        app.set("qrz_pass", "SECRETPASS77"); app.set("qrz_api", "APIKEY-1234-5678"); app.set("qrz_sess", "SESS9999"); app.set("remote_pin", "PIN4242");
        app.set("qsl_name", "Леонід"); app.set("qsl_nick", "Digger"); app.set("my_rig", "FT-817"); app.set("tx_pwr", "5w"); app.set("my_antenna", "диполь");
        Map<String, String> m = new HashMap<String, String>();
        m.put("call", "DL1ABC"); m.put("date", "2026-11-10"); m.put("time", "10:15"); m.put("freq", "7.074"); m.put("band", "40m"); m.put("mode", "FT8"); m.put("rst", "-12");
        String mail = app.qsl.mailText(m, "HANS PETER");
        c("лист: «Dear Hans», частота, рапорт, мій позивний", mail.startsWith("Dear Hans,") && mail.contains("7.074 MHz (40m), FT8") && mail.contains("Your report: -12 dB.") && mail.contains("73! de UT3UTX"), mail);
        String mail2 = app.qsl.mailText(new HashMap<String, String>(Collections.singletonMap("call", "SP9UPH")), "   ");
        c("лист: ім'я з пробілів → позивний; без рапорту — без рядка «Your report»", mail2.startsWith("Dear SP9UPH,") && !mail2.contains("Your report") && !mail2.contains("null"), mail2);
        String card = app.qsl.json();
        String all = mail + mail2 + card;
        c("лист і картка: без пароля, ключа API, сесії QRZ і PIN", !all.contains("SECRETPASS77") && !all.contains("APIKEY-1234") && !all.contains("SESS9999") && !all.contains("PIN4242"), "");
        c("картка: латиниця (ім'я, антена), RIG/PWR, QTH", card.contains("LEONID \\\"DIGGER\\\"") || card.contains("LEONID \"DIGGER\""), card);
        c("картка: RIG: FT-817, PWR: 5 W, QTH: KO50", card.contains("RIG: FT-817") && card.contains("PWR: 5 W") && card.contains("QTH: KO50"), card);
        c("validMail: так/ні", Qsl.validMail("dl1abc@darc.de") && !Qsl.validMail("a@b") && !Qsl.validMail("x y@z.de") && !Qsl.validMail("<a@b.de>") && !Qsl.validMail(null), "");
        c("cap: «MARIO ROSSI» → «Mario Rossi»", Qsl.cap("MARIO  ROSSI").equals("Mario Rossi") && Qsl.cap(null).isEmpty(), Qsl.cap("MARIO  ROSSI"));
        c("шаблон: не зображення — відмова, нічого не збережено", app.qsl.setTemplate("data:text/html;base64,PHNjcmlwdD4=").startsWith("!") && app.qsl.template() == null, "");
        c("шаблон: PNG приймається", !app.qsl.setTemplate("data:image/png;base64,iVBORw0KGgo=").startsWith("!") && "img".equals(app.qsl.kind()), "");
        app.set("qsl_sign", "99");
        c("напис: номер поза списком — без напису", app.qsl.sign().isEmpty(), app.qsl.sign());
        app.set("qsl_sign", "2");
        c("напис: VY 73!", app.qsl.sign().equals("VY 73!"), app.qsl.sign());

        // ---- межі AppOpts.set
        c("локатор: «KO5» — відмова, старий лишається", AppOpts.set(app, "x.grid", "KO5").contains("\"ok\":false") && app.qso.myGrid.equals("KO50"), app.qso.myGrid);
        c("локатор: «ko50aa» → KO50AA", AppOpts.set(app, "x.grid", "ko50aa").contains("\"ok\":true") && app.qso.myGrid.equals("KO50AA"), app.qso.myGrid);
        c("CQ-модифікатор: «UKR», «123», «» — так; «UKRAINE», «12» — ні", AppOpts.set(app, "x.cqmod", "ukr").contains("true") && AppOpts.set(app, "x.cqmod", "123").contains("true")
                && AppOpts.set(app, "x.cqmod", "").contains("true") && AppOpts.set(app, "x.cqmod", "UKRAINE").contains("false") && AppOpts.set(app, "x.cqmod", "12").contains("false"), "");
        c("TX Гц: 99 і 3001 — ні; 100 і 3000 — так", AppOpts.set(app, "x.txhz", "99").contains("false") && AppOpts.set(app, "x.txhz", "3001").contains("false")
                && AppOpts.set(app, "x.txhz", "100").contains("true") && AppOpts.set(app, "x.txhz", "3000").contains("true") && app.qso.txHz == 3000, app.qso.txHz);
        c("затримка TX: 2501 — ні; 0 і 2500 — так", AppOpts.set(app, "x.txdelay", "2501").contains("false") && AppOpts.set(app, "x.txdelay", "0").contains("true")
                && AppOpts.set(app, "x.txdelay", "2500").contains("true") && app.station.txDelayMs == 2500, app.station.txDelayMs);
        c("затримка PTT: 2001 — ні; 2000 — так", AppOpts.set(app, "x.pttdelay", "2001").contains("false") && AppOpts.set(app, "x.pttdelay", "2000").contains("true"), "");
        c("поправка UTC: ±30 с — межа", AppOpts.set(app, "x.utcdelay", "30001").contains("false") && AppOpts.set(app, "x.utcdelay", "-30001").contains("false")
                && AppOpts.set(app, "x.utcdelay", "0").contains("true"), "");
        AppOpts.set(app, "x.vol", "150");
        int v1 = app.volume;
        AppOpts.set(app, "x.vol", "-5");
        c("гучність: 150 → 100, −5 → 0", v1 == 100 && app.volume == 0, v1 + "/" + app.volume);
        AppOpts.set(app, "x.noreply", "2");
        int nr = app.qso.noReplyLimit;
        AppOpts.set(app, "x.noreply", "0");
        c("«без відповіді»: 2 → 5 (мінімум), 0 — без межі", nr == 5 && app.qso.noReplyLimit == 0, nr + "/" + app.qso.noReplyLimit);
        AppOpts.set(app, "x.txband", "7");
        c("tx_band: 7 → 2 (межа)", app.setting("tx_band", "").equals("2"), app.setting("tx_band", ""));
        c("p.out_bits 24 і p.out_rate 44100 — ні; 16/48000 — так", AppOpts.set(app, "p.out_bits", "24").contains("false") && AppOpts.set(app, "p.out_rate", "44100").contains("false")
                && AppOpts.set(app, "p.out_bits", "16").contains("true") && AppOpts.set(app, "p.out_rate", "48000").contains("true"), "");
        c("p.qrz_pass / p.qrz_api через опції — не приймається (null)", AppOpts.set(app, "p.qrz_pass", "x") == null && AppOpts.set(app, "p.qrz_api", "x") == null
                && app.setting("qrz_pass", "").equals("SECRETPASS77"), "");
        c("p.ключ: лише [a-z_]{2,24}", AppOpts.set(app, "p.Bad-Key", "1") == null && AppOpts.set(app, "p.a", "1") == null, "");
        c("p.rate_fix: 3 — ні; 2 — так", AppOpts.set(app, "p.rate_fix", "3").contains("false") && AppOpts.set(app, "p.rate_fix", "2").contains("true"), "");
        AppOpts.set(app, "p.rate_fix", "0");
        AppOpts.set(app, "x.prefixes", "ua, r1;<script> RA RA ABCDEFGHIJ");
        c("префікси: верхній регістр, без сміття й повторів, ≤ 8 знаків", app.setting("filter.prefixes", "").equals("UA R1 SCRIPT RA"), app.setting("filter.prefixes", ""));
        AppOpts.set(app, "x.cont", "eu, xx AS eu");
        c("континенти: лише відомі, без повторів", app.setting("filter.cont", "").equals("EU AS"), app.setting("filter.cont", ""));
        c("тестовий ефір: dev.rec 4 і dev.reply 3 — ні", AppOpts.set(app, "x.devrec", "4").contains("false") && AppOpts.set(app, "x.devreply", "3").contains("false")
                && AppOpts.set(app, "x.devrec", "3").contains("true"), "");
        c("джерело звуку: 7 — ні; 1 — так", AppOpts.set(app, "x.in_source", "7").contains("false") && AppOpts.set(app, "x.in_source", "1").contains("true"), "");
        c("невідомий ключ — null", AppOpts.set(app, "x.nonexistent", "1") == null, "");

        System.out.println(fails == 0 ? "ЖУРНАЛ, QSL, ОПЦІЇ: УСІ " + n + " ПЕРЕВІРОК ЗЕЛЕНІ" : "ЖУРНАЛ, QSL, ОПЦІЇ: ПРОВАЛЕНО " + fails + " з " + n);
        System.exit(fails == 0 ? 0 : 1);
    }
}
