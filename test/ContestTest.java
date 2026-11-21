package ua.ft8ua.core;

import ua.ft8ua.desk.JdbcDb;
import java.io.File;
import java.util.*;

/** Режим змагань FT Roundup: обмін «RST + номер» (i3=3, як WSJT-X), обидва напрямки QSO, нумерація, повтори, журнал змагань, Cabrillo. */
public class ContestTest {
    static int fails = 0, n = 0;
    static void check(String w, boolean ok) { n++; if (!ok) fails++; System.out.println((ok ? "  ✓ " : "  ✗ ") + w); }
    static final class P implements App.Platform {
        public Station.AudioOut audioOut() { return new Station.AudioOut() { public int rate() { return 48000; } public void play(float[] w) { } public void stop() { } }; }
        public Station.Ptt ptt() { return new Station.Ptt() { public void ptt(boolean on) { } }; }
        public boolean setDial(long hz) { return true; }
        public byte[] asset(String nm) { return null; }
    }
    static Rx rx(App a, String t, int seq) { return new Rx(t, -10, 0.1f, 1200, seq, a.qso.band, false); }
    static QsoEngine.Qso cq(long hz, String call, String rs, int stx, String rr, int srx, String xr) {
        QsoEngine.Qso q = new QsoEngine.Qso(); q.band = hz; q.call = call; q.mode = "FT8"; q.rstS = rs; q.stx = stx; q.rstR = rr; q.srx = srx; q.xr = xr; q.grid = "";
        return q;
    }
    static String cmd(App a, String c) {
        ua.ft8ua.core.web.Http.Request r = new ua.ft8ua.core.web.Http.Request("POST", "/api/cmd?c=" + c);
        r.client = "127.0.0.1";
        return Commands.cmd(a, r);
    }
    static boolean ok(String json) { return json.contains("\"ok\":true"); }
    static boolean hasContest(App a) { return AppOpts.json(a).contains("\"x.contest\""); }
    static String msgJson(App a, App.Heard h) { Json j = new Json(); StateJson.msg(a, j, h); return j.toString(); }
    static List<Rx> one(Rx r) { List<Rx> l = new ArrayList<Rx>(); l.add(r); return l; }

    public static void main(String[] args) throws Exception {
        // кодування i3=3 (як WSJT-X): туди й назад
        Msg77 m = new Msg77();
        for (String t : new String[]{"UR5XX UT3UTX 559 0012", "UT3UTX UR5XX R 579 0007", "TU; UR7YY UT3UTX 579 0013"}) {
            Msg77.Packed pk = m.pack77(t);
            String back = m.unpack77(pk.c77, 0);
            check("i3=3: «" + t + "» → i3=" + pk.i3 + " → «" + back.trim() + "»", pk.i3 == 3 && back.trim().equals(t));
        }
        Rx tu = new Rx("TU; UR7YY UT3UTX 579 0013", -5, 0, 1000, 0, 7074000, false);
        check("«TU; …» розбирається: кому UR7YY, від UT3UTX, крок 2, номер 13", tu.to.equals("UR7YY") && tu.from.equals("UT3UTX") && tu.order() == 2 && Rx.serialOf(tu.extra) == 13);
        check("«R 579 0007» — крок 3", Rx.orderOf("R 579 0007") == 3 && Rx.serialOf("R 579 0007") == 7 && Rx.rstOf("R 579 0007").equals("579"));
        // обмін штатом/провінцією (США/Канада у FT Roundup)
        Msg77.Packed ps = m.pack77("UT3UTX K1ABC R 589 MA");
        check("i3=3 зі штатом: «UT3UTX K1ABC R 589 MA» туди й назад", ps.i3 == 3 && m.unpack77(ps.c77, 0).trim().equals("UT3UTX K1ABC R 589 MA"));
        check("«R 589 MA» — крок 3, обмін MA, RST 589; «559 0012» — обмін 0012", Rx.orderOf("R 589 MA") == 3 && Rx.exchOf("R 589 MA").equals("MA") && Rx.rstOf("R 589 MA").equals("589")
                && Rx.serialOf("R 589 MA") == 0 && Rx.exchOf("559 0012").equals("0012") && Rx.orderOf("589 ON") == 2 && Rx.exchOf("-10").isEmpty());
        // частоти змагань: лише в режимі змагань
        boolean in0 = false, in1 = false;
        for (Bands.Freq f : Bands.all(false)) if (f.hz == 7077000 || f.hz == 3576000) in0 = true;
        int k1 = 0; for (Bands.Freq f : Bands.all(true)) if (f.hz == 7077000 || f.hz == 3576000) k1++;
        check("частоти 7,077 і 3,576 МГц — лише в меню режиму змагань", !in0 && k1 == 2 && Bands.contestHz("40m") == 7077000 && Bands.contestHz("80m") == 3576000 && Bands.contestHz("20m") == 0);

        File db = File.createTempFile("contest", ".db"); db.delete();
        App a = new App(new JdbcDb(db.getPath()), new P(), System::currentTimeMillis);
        a.set("my.call", "UT3UTX"); a.set("my.grid", "KO50"); a.set("band", "7074000"); a.loadSettings();
        a.qso.band = 7074000;
        check("типово режим змагань вимкнено", !a.qso.contest);
        // прихований розділ «Змагання» (автор 13.11): відкривається з «Розробник» або 7 торканнями по «Автопілот»
        check("розділ «Змагання» в Опціях прихований за замовчуванням", !hasContest(a));
        check("contestshow → розділ видно", ok(cmd(a, "contestshow")) && hasContest(a));
        check("contesthide → знову прихований", ok(cmd(a, "contesthide")) && !hasContest(a));
        a.set("dev.unlocked", "1");
        check("у «Розробник» є кнопка «Показати розділ «Змагання»»", AppOpts.json(a).contains("\"contestshow\""));
        a.contest.start();
        check("«Почати змагання» → увімкнено, номер 0001", a.qso.contest && a.qso.contestNo == 1);
        check("увімкнено на 40 м → частота змагань 7,077 МГц (і в налаштуваннях)", a.qso.band == 7077000 && a.setting("band", "").equals("7077000"));
        a.qso.setActivated(true);

        // 1) я відповідаю на CQ
        a.qso.callStation(rx(a, "CQ UKR UR5XX KN29", 0));
        String t1 = a.qso.nextTx();
        check("відповідь на CQ — одразу обмін без локатора: «" + t1 + "»", t1.matches("UR5XX UT3UTX 5[2-9]9 0001"));
        check("повтор кроку — номер той самий", a.qso.nextTx().equals(t1));
        a.qso.onCycle(0, one(rx(a, "UT3UTX UR5XX R 579 0007", 0)));
        String t2 = a.qso.nextTx();
        check("отримав R + обмін → RR73: «" + t2 + "»", t2.equals("UR5XX UT3UTX RR73"));
        check("QSO в журналі змагань, номер став 0002", a.contest.count() == 1 && a.qso.contestNo == 2);
        check("повтор UR5XX на 40 м", a.contest.dupe("UR5XX", "40m") && !a.contest.dupe("UR5XX", "80m"));

        // 2) я даю CQ
        a.qso.cq(0);
        String c = a.qso.nextTx();
        check("CQ з назвою змагань: «" + c + "»", c.equals("CQ UKR UT3UTX KO50"));
        a.qso.onCycle(0, one(rx(a, "UT3UTX UR7YY 559 0010", 0)));
        String r1 = a.qso.nextTx();
        check("на виклик відповідаю R + обмін: «" + r1 + "»", r1.matches("UR7YY UT3UTX R 5[2-9]9 0002"));
        a.qso.onCycle(0, one(rx(a, "UT3UTX UR7YY RR73", 0)));
        String r2 = a.qso.nextTx();
        check("RR73 → 73: «" + r2 + "»", r2.equals("UR7YY UT3UTX 73"));
        check("друге QSO, номер 0003", a.contest.count() == 2 && a.qso.contestNo == 3);

        // 3) автопілот пропускає повтор
        a.qso.autopilot = true;
        a.qso.cq(1);
        a.qso.onCycle(0, one(rx(a, "CQ UKR UR5XX KN29", 0)));
        check("автопілот не кличе повтор UR5XX", !"UR5XX".equals(a.qso.target()));
        a.qso.autopilot = false;

        // мітка «ПОВТОР» в Ефірі/Виклику — лише для цього діапазону
        String tg = StateJson.tagOf(a, new App.Heard(rx(a, "CQ UKR UR5XX KN29", 0), 0, false));
        String tg80 = StateJson.tagOf(a, new App.Heard(new Rx("CQ UKR UR5XX KN29", -10, 0.1f, 1200, 0, 3576000, false), 0, false));
        String tgNew = StateJson.tagOf(a, new App.Heard(rx(a, "CQ UKR UR1ZZ KO50", 0), 0, false));
        check("мітка «ПОВТОР»: UR5XX на 40 м — так, на 80 м і нова станція — ні", tg.equals("ПОВТОР") && !tg80.equals("ПОВТОР") && !tgNew.equals("ПОВТОР"));
        check("стан для екрана містить «ПОВТОР»", msgJson(a, new App.Heard(rx(a, "CQ UKR UR5XX KN29", 0), 0, false)).contains("\"tagA\":\"ПОВТОР\""));

        // 4) Cabrillo
        String cab = a.contest.cabrillo();
        check("Cabrillo: заголовок і LOCATION SU", cab.startsWith("START-OF-LOG:3.0") && cab.contains("LOCATION: SU") && cab.contains("CALLSIGN: UT3UTX") && cab.trim().endsWith("END-OF-LOG:"));
        check("Cabrillo: 2 рядки QSO з номерами", cab.split("QSO: ", -1).length - 1 == 2 && cab.contains(" 0001      UR5XX") && cab.contains(" 0010") && cab.contains(" 0007") && cab.contains("QSO:  7077 DG "));
        System.out.print(cab);
        check("основний журнал теж має обидва QSO", a.db.query("SELECT count(*) FROM qso WHERE deleted = 0").get(0)[0].toString().equals("2"));
        a.contest.setOn(false);
        a.qso.cq(0);
        check("вимкнено — звичайний CQ з локатором", a.qso.nextTx().equals("CQ UT3UTX KO50"));
        check("вимкнено — частота назад 7,074 МГц, мітки «ПОВТОР» немає", a.qso.band == 7074000 && !StateJson.tagOf(a, new App.Heard(rx(a, "CQ UR5XX KN29", 0), 0, false)).equals("ПОВТОР"));
        a.contest.setOn(true); a.applyBand(14074000, true); a.contest.setOn(false); a.contest.setOn(true);
        check("20 м: частоти змагань немає — частота не змінюється", a.qso.band == 14074000);
        a.contest.setOn(false);
        a.applyBand(7076000, true); a.contest.setOn(true);
        check("своя нестандартна частота 7,076 — режим змагань її не змінює", a.qso.band == 7076000);
        a.contest.setOn(false);
        a.set("contest.freq", "7080"); a.applyBand(7074000, true); a.contest.setOn(true);
        check("своя частота змагань 7080 кГц — ставиться при увімкненні", a.qso.band == 7080000);
        a.contest.setOn(false);
        check("вимкнено — зі своєї частоти змагань назад на 7,074", a.qso.band == 7074000);
        a.set("contest.freq", "");
        a.applyBand(7074000, true);
        String o1 = AppOpts.set(a, "x.contest_freq", "7080");
        check("Опції: своя частота «7080» → «Частота змагань 7.080 МГц»", o1 != null && o1.contains("7.080 МГц") && a.contest.customHz() == 7080000);
        a.contest.setOn(true);
        check("…і режим ставить 7,080", a.qso.band == 7080000);
        a.contest.setOn(false);
        String o2 = AppOpts.set(a, "x.contest_freq", "abc");
        check("Опції: невірна частота → підказка, своєї частоти немає", o2 != null && o2.contains("Невірна частота") && a.contest.customHz() == 0);
        String o3 = AppOpts.set(a, "x.contest_freq", "");
        a.contest.setOn(true); long f40 = a.qso.band; a.contest.setOn(false);
        a.applyBand(3573000, true); a.contest.setOn(true); long f80 = a.qso.band; a.contest.setOn(false);
        check("Опції: порожньо → стандартні 7,077 / 3,576", o3 != null && o3.contains("стандартна") && f40 == 7077000 && f80 == 3576000);
        a.contest.setOn(true);
        check("режим увімкнено → розділ видно, хоч і не відкрито", "0".equals(a.setting("contest.unlocked", "0")) && hasContest(a));
        check("contesthide при ввімкненому режимі — відмова", !ok(cmd(a, "contesthide")) && hasContest(a));
        a.contest.setOn(false);
        check("вимкнено й не відкрито → знову прихований", !hasContest(a));

        // Cabrillo рядок у рядок з еталоном у форматі WSJT-X (test/contest/ftru_wsjtx.cbr)
        File db2 = File.createTempFile("contest2", ".db"); db2.delete();
        App g = new App(new JdbcDb(db2.getPath()), new P(), System::currentTimeMillis);
        g.set("my.call", "UT3UTX"); g.set("my.grid", "KO50"); g.set("band", "7074000"); g.set("tx_pwr", "5"); g.loadSettings();
        g.contest.start();
        g.contest.log(cq(7077000, "UR5XX", "559", 1, "579", 7, ""), "20261213", "120415");
        g.contest.log(cq(3576000, "K1ABC", "569", 2, "589", 0, "MA"), "20261213", "183000");
        g.contest.log(cq(7077000, "<UR7YY>", "579", 3, "559", 13, ""), "20261213", "190245");
        g.contest.log(cq(144174000, "UT1AA", "599", 4, "599", 21, ""), "20261213", "201500");
        String got = g.contest.cabrillo();
        String want = new String(java.nio.file.Files.readAllBytes(new File(args.length > 0 ? args[0] : "test/contest", "ftru_wsjtx.cbr").toPath()), "UTF-8");
        String[] gl = got.split("\r\n", -1), wl = want.split("\r\n", -1);
        int bad = -1;
        for (int i = 0; i < Math.max(gl.length, wl.length); i++) if (i >= gl.length || i >= wl.length || !gl[i].equals(wl[i])) { bad = i; break; }
        check("Cabrillo = еталон WSJT-X рядок у рядок (" + wl.length + " рядків, CRLF)" + (bad < 0 ? "" : ": рядок " + (bad + 1) + " «" + (bad < gl.length ? gl[bad] : "—") + "» ≠ «" + (bad < wl.length ? wl[bad] : "—") + "»"), bad < 0 && got.equals(want));
        // Н6: CLAIMED-SCORE — без повторів; Н7: перенос рядка в полі заголовка не дає зайвих рядків
        g.contest.log(cq(7077000, "UR5XX", "559", 5, "579", 9, ""), "20261213", "210000");
        g.set("contest.loc", "SU\r\nX-EVIL: 1");
        String cab2 = g.contest.cabrillo();
        check("Н6: повтор UR5XX на 40 м — CLAIMED-SCORE лишається 4", cab2.contains("CLAIMED-SCORE: 4\r\n"));
        check("Н7: CR/LF у LOCATION — один рядок заголовка", cab2.contains("LOCATION: SU X-EVIL: 1\r\n") && !cab2.contains("\r\nX-EVIL"));
        System.out.println(fails == 0 ? "ЗМАГАННЯ: УСІ " + n + " ПЕРЕВІРОК ЗЕЛЕНІ" : "ЗМАГАННЯ: ПРОВАЛЕНО " + fails + " з " + n);
        System.exit(fails == 0 ? 0 : 1);
    }
}
