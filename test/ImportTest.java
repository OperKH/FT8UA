import ua.ft8ua.core.AdiImport;
import ua.ft8ua.core.db.LogStore;
import ua.ft8ua.desk.JdbcDb;
import java.io.*;
import java.nio.charset.*;
import java.nio.file.*;
import java.util.*;

/** Імпорт ADI як 1.0: граничні записи, cp1251, повторний імпорт без дублів, журнал US2YW потоком при малій пам'яті. */
public class ImportTest {
    static int f = 0, n = 0;
    static void c(String w, boolean ok) { n++; if (!ok) f++; System.out.println((ok ? "  ✓ " : "  ✗ ") + w); }
    static String t(String k, String v) { return "<" + k + ":" + v.length() + ">" + v + " "; }
    public static void main(String[] a) throws Exception {
        File dir = new File(a[0]); dir.mkdirs();
        File dbf = new File(dir, "imp.db"); dbf.delete();
        JdbcDb db = new JdbcDb(dbf.getPath());
        LogStore ls = new LogStore(db); ls.create();
        StringBuilder s = new StringBuilder("header <EOH>\n");
        s.append(t("CALL", "DL2AA") + t("QSO_DATE", "20261109") + t("TIME_ON", "201500") + t("MODE", "MFSK") + t("SUBMODE", "FT4") + t("FREQ", "14.080") + t("BAND", "20M") + t("QSL_RCVD", "N") + "<EOR>\n");
        s.append(t("CALL", "K1ABC") + t("QSO_DATE", "2026-11-09") + t("TIME_ON", "0418") + t("MODE", "USB") + t("FREQ", "18.0956") + t("BAND", "18m") + "<EOR>\n"); // HHMM, USB→SSB, 18m→17m
        s.append(t("CALL", "UR5ABC") + t("QSO_DATE", "20261109") + t("TIME_ON", "101010") + t("MODE", "FT8") + "<COMMENT:6>Привіт <EOR>\n"); // довжина в символах
        s.append("<CALL:5>UR5XY <QSO_DATE:8>20261109 <TIME_ON:6>111111 <MODE:3>FT8 <COMMENT:12>Привіт<EOR>\n"); // довжина в байтах UTF-8
        s.append(t("CALL", "X") + t("QSO_DATE", "2") + "<EOR>\n"); // сміття
        s.append(t("CALL", "JA2BB") + t("QSO_DATE", "20261109") + t("TIME_ON", "121212") + t("MODE", "FT8") + t("STATION_CALLSIGN", "US2YW") + "<EOR>\n"); // інша станція
        s.append(t("CALL", "G4ABC") + t("QSO_DATE", "20261109") + t("TIME_ON", "131313") + t("MODE", "FT8") + t("STATION_CALLSIGN", "UT3UTX/P") + t("DXCC", "223") + t("LOTW_QSL_RCVD", "Y") + "<EOR>\n");
        s.append(t("CALL", "F5XYZ") + t("QSO_DATE", "20261109") + t("TIME_ON", "141414") + t("MODE", "FT8") + t("OPERATOR", "SERHII") + "<EOR>\n"); // ім'я в OPERATOR — не чужий журнал (тестер)
        File f1 = new File(dir, "edge.adi");
        Files.write(f1.toPath(), s.toString().getBytes(StandardCharsets.UTF_8));
        AdiImport.Result r = new AdiImport(db, ls, "UT3UTX", 1L).run(f1, null);
        System.out.println("  граничні: " + r);
        c("граничні: нових 6, помилок 2 (сміття + інша станція US2YW); OPERATOR=SERHII — свій", r.added == 6 && r.errors == 2 && r.foreign == 1 && "US2YW".equals(r.foreignCall));
        List<Object[]> q = db.query("SELECT call, mode, band, time_on, comment, dxcc, lotw_rcvd FROM qso ORDER BY id");
        c("MFSK+FT4 → FT4, «20M» → 20m", "FT4".equals(q.get(0)[1]) && "20m".equals(q.get(0)[2]));
        c("USB → SSB, 18m на 18,0956 МГц → 17m, HHMM → HHMM00", "SSB".equals(q.get(1)[1]) && "17m".equals(q.get(1)[2]) && "041800".equals(q.get(1)[3]));
        c("кирилиця: довжина в символах і в байтах", "Привіт".equals(q.get(2)[4]) && "Привіт".equals(q.get(3)[4]));
        c("DXCC від логера і LoTW", Long.valueOf(223).equals(q.get(4)[5]) && Long.valueOf(1).equals(q.get(4)[6]));
        // повторний імпорт + QSL з'явилось
        String s2 = s.toString().replace(t("QSL_RCVD", "N"), t("QSL_RCVD", "Y")).replace(t("TIME_ON", "0418"), t("TIME_ON", "0418"));
        Files.write(f1.toPath(), s2.getBytes(StandardCharsets.UTF_8));
        AdiImport.Result r2 = new AdiImport(db, ls, "UT3UTX", 2L).run(f1, null);
        c("повторний імпорт: 0 нових, 1 оновлено (QSL), HHMM збігся з наявним: " + r2, r2.added == 0 && r2.updated == 1 && ls.count(false) == 6);
        // cp1251
        File f2 = new File(dir, "cp1251.adi");
        Files.write(f2.toPath(), (t("CALL", "UT5UDX") + t("QSO_DATE", "20261108") + t("TIME_ON", "090000") + t("MODE", "SSB") + t("NAME", "Олег") + t("COMMENT", "Київ") + "<EOR>\n").getBytes("windows-1251"));
        AdiImport.Result r3 = new AdiImport(db, ls, "UT3UTX", 3L).run(f2, null);
        List<Object[]> k = db.query("SELECT comment FROM qso WHERE call='UT5UDX'");
        c("Windows-1251: кирилиця читається", r3.added == 1 && "Київ".equals(k.get(0)[0]));
        // аудит 20.11: запис без <eor> на 1 МБ (і «<» без «>» усередині) — одна помилка, далі імпорт іде
        StringBuilder huge = new StringBuilder(t("CALL", "HUGE1") + "<COMMENT:2000000>");
        for (int i = 0; i < 1_000_000; i++) huge.append(i % 50 == 0 ? '<' : 'x');
        huge.append("<EOR>\n").append(t("CALL", "OK1AB") + t("QSO_DATE", "20261110") + t("TIME_ON", "101010") + t("MODE", "FT8") + "<EOR>\n");
        File f3 = new File(dir, "huge.adi");
        Files.write(f3.toPath(), huge.toString().getBytes(StandardCharsets.UTF_8));
        long th = System.currentTimeMillis();
        AdiImport.Result r4 = new AdiImport(db, ls, "UT3UTX", 6L).run(f3, null);
        c("запис 1 МБ без меж — помилка, наступний імпортовано, швидко (" + r4 + ", " + (System.currentTimeMillis() - th) + " мс)", r4.errors == 1 && r4.added == 1 && System.currentTimeMillis() - th < 5000);
        // 27.11 (агенти-тестери): «99.99.2025» — неіснуючі дата й час не імпортуються, справжні — так
        File f4 = new File(dir, "dates.adi");
        Files.write(f4.toPath(), (t("CALL", "BAD1") + t("QSO_DATE", "20259999") + t("TIME_ON", "1010") + t("MODE", "FT8") + "<EOR>\n"
                + t("CALL", "BAD2") + t("QSO_DATE", "20250230") + t("TIME_ON", "1010") + t("MODE", "FT8") + "<EOR>\n"
                + t("CALL", "BAD3") + t("QSO_DATE", "20250101") + t("TIME_ON", "2575") + t("MODE", "FT8") + "<EOR>\n"
                + t("CALL", "GOOD1") + t("QSO_DATE", "20240229") + t("TIME_ON", "235959") + t("MODE", "FT8") + "<EOR>\n").getBytes(StandardCharsets.UTF_8));
        AdiImport.Result r5 = new AdiImport(db, ls, "UT3UTX", 7L).run(f4, null);
        c("неіснуючі дата/час (99.99, 30 лютого, 25:75) — помилки, 29.02.2024 — імпортовано (" + r5 + ")", r5.errors == 3 && r5.added == 1);
        if (a.length > 1 && new File(a[1]).exists()) {
            File big = new File(a[1]);
            long t0 = System.currentTimeMillis();
            final int[] pc = {0};
            AdiImport.Result rb = new AdiImport(db, ls, "", 4L).run(big, p -> pc[0] = p);
            long ms = System.currentTimeMillis() - t0;
            System.out.printf(Locale.ROOT, "  журнал US2YW (%d МБ): %s; %.1f с; прогрес %d%%; пам'ять JVM %d МБ%n", big.length() >> 20, rb, ms / 1000.0, pc[0], Runtime.getRuntime().maxMemory() >> 20);
            long cnt = ls.count(false);
            AdiImport.Result rb2 = new AdiImport(db, ls, "", 5L).run(big, null);
            c("US2YW: імпорт потоком, повторний — 0 нових (" + rb2 + ")", rb.added > 330000 && rb2.added == 0 && ls.count(false) == cnt && pc[0] == 100);
        }
        db.close();
        System.out.println(f == 0 ? "ІМПОРТ ADI: УСІ " + n + " ПЕРЕВІРОК ЗЕЛЕНІ" : "ІМПОРТ ADI: ПРОВАЛЕНО " + f + " з " + n);
        System.exit(f == 0 ? 0 : 1);
    }
}
