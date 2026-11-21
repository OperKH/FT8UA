import ua.ft8ua.core.db.*;
import ua.ft8ua.desk.JdbcDb;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * Перенесення бази 1.0 → 2.0: синтетична база у форматі 1.0 (точна схема 1.0 + поле dxcc) з граничними записами
 * і повним журналом US2YW (333 тис. QSO), читання потоком при обмеженій пам'яті, звірка поле в поле, повторний запуск.
 * Аргументи: папка роботи [ADIF]
 */
public class MigrateTest {
    static int f = 0, n = 0;
    static void c(String w, boolean ok) { n++; if (!ok) f++; System.out.println((ok ? "  ✓ " : "  ✗ ") + w); }

    static final String[] FIELDS = {"call", "gridsquare", "mode", "rst_sent", "rst_rcvd", "qso_date", "time_on", "qso_date_off", "time_off",
            "band", "freq", "station_callsign", "my_gridsquare", "comment"};

    public static void main(String[] a) throws Exception {
        File dir = new File(a[0]);
        dir.mkdirs();
        File oldF = new File(dir, "old10.db"), newF = new File(dir, "ft8ua2.db");
        if (a.length > 2 && a[2].equals("mem")) { // лише перенесення готової бази 1.0 при малій пам'яті
            newF.delete();
            JdbcDb o = new JdbcDb(oldF.getPath()), d = new JdbcDb(newF.getPath());
            long t = System.currentTimeMillis();
            Migrate10.Report r = Migrate10.run(o, new LogStore(d), null, 1L);
            System.out.printf(Locale.ROOT, "  мала пам'ять (ліміт JVM %d МБ): %s за %.1f с%n", Runtime.getRuntime().maxMemory() >> 20, r, (System.currentTimeMillis() - t) / 1000.0);
            o.close(); d.close();
            System.exit(r.qsoNew > 0 ? 0 : 1);
        }
        oldF.delete(); newF.delete();
        JdbcDb old = new JdbcDb(oldF.getPath());
        old.exec("CREATE TABLE config (KeyName TEXT,Value TEXT,\nid INTEGER NOT NULL PRIMARY KEY AUTOINCREMENT)");
        old.exec("CREATE TABLE followCallsigns (callsign  TEXT UNIQUE)");
        old.exec("CREATE TABLE QSLTable (\nid INTEGER PRIMARY KEY AUTOINCREMENT,\nisQSL INTEGER DEFAULT 0,\nisLotW_import INTEGER DEFAULT 0,\nisLotW_QSL INTEGER DEFAULT 0,\n"
                + "call TEXT,\ngridsquare TEXT,\nmode TEXT,\nrst_sent TEXT,\nrst_rcvd TEXT,\nqso_date TEXT,\ntime_on TEXT,\nqso_date_off TEXT,\ntime_off TEXT,\n"
                + "band TEXT,\nfreq TEXT,\nstation_callsign TEXT,\nmy_gridsquare TEXT,\ncomment TEXT)");
        old.exec("ALTER TABLE QSLTable ADD COLUMN dxcc INTEGER");
        old.exec("CREATE TABLE CallsignQTH(callsign text, grid text,updateTime Int ,PRIMARY KEY(callsign))");
        old.exec("INSERT INTO config (KeyName, Value) VALUES ('callsign','UT3UTX'),('grid','KO50'),('freq','1500'),('band','14074000')");
        old.exec("INSERT INTO followCallsigns VALUES ('K1ABC'),('DL2AA')");
        old.exec("INSERT INTO CallsignQTH VALUES ('K1ABC','FN42',1700000000),('JA2BB','PM84',1700000001)");
        final String ins = "INSERT INTO QSLTable (isQSL,isLotW_import,isLotW_QSL,call,gridsquare,mode,rst_sent,rst_rcvd,qso_date,time_on,qso_date_off,time_off,band,freq,station_callsign,my_gridsquare,comment,dxcc) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)";
        // граничні записи
        old.tx(() -> {
            old.exec(ins, 1, 0, 1, "K1ABC", "FN42", "FT8", "-10", "-12", "20261109", "201500", "20261109", "201630", "20m", "14.074", "UT3UTX", "KO50", "Тест «лапки» 'апостроф' ; кома, émoji 📻", 291);
            old.exec(ins, 0, 0, 0, "UR5/PA3XYZ/P", null, "FT4", null, null, "20261109", "0418", null, null, "40m", null, null, null, null, null);
            old.exec(ins, 0, 1, 0, "", "KO50", "FT8", "+0", "+0", "20261109", "000000", "", "", "", "", "", "", "", null); // порожній позивний
            old.exec(ins, 0, 0, 0, "JA2BB", "PM84", "MFSK", "5", "5", "19990101", "235959", "19990102", "000001", "17m", "18100000", "UT3UTX", "KO50AA", "x".repeat(5000), 339);
        });
        long edge = 4;
        // журнал US2YW (потоком)
        long t0 = System.currentTimeMillis();
        long[] added = {0};
        if (a.length > 1 && new File(a[1]).exists()) {
            old.tx(() -> {
                try (Reader rd = new InputStreamReader(new BufferedInputStream(new FileInputStream(a[1]), 1 << 16), StandardCharsets.UTF_8)) {
                    Map<String, String> rec = new HashMap<>();
                    StringBuilder tag = new StringBuilder();
                    int ch;
                    while ((ch = rd.read()) != -1) {
                        if (ch != '<') continue;
                        tag.setLength(0);
                        while ((ch = rd.read()) != -1 && ch != '>') tag.append((char) ch);
                        String t = tag.toString().toLowerCase(Locale.ROOT);
                        if (t.equals("eor")) {
                            old.exec(ins, 0, 0, 0, rec.get("call"), rec.get("gridsquare"), rec.get("mode"), rec.get("rst_sent"), rec.get("rst_rcvd"),
                                    rec.get("qso_date"), rec.get("time_on"), rec.get("qso_date_off"), rec.get("time_off"), rec.get("band"), rec.get("freq"),
                                    rec.get("station_callsign"), rec.get("my_gridsquare"), rec.get("comment"),
                                    rec.get("dxcc") == null ? null : Long.valueOf(rec.get("dxcc").trim()));
                            added[0]++;
                            rec.clear();
                            continue;
                        }
                        String[] p = t.split(":");
                        if (p.length < 2) continue;
                        int len;
                        try { len = Integer.parseInt(p[1].trim()); } catch (NumberFormatException e) { continue; }
                        char[] v = new char[len];
                        int got = 0;
                        while (got < len) { int r = rd.read(v, got, len - got); if (r < 0) break; got += r; }
                        rec.put(p[0], new String(v, 0, got));
                    }
                } catch (IOException e) { throw new UncheckedIOException(e); }
            });
        }
        System.out.printf(Locale.ROOT, "  база 1.0: %d граничних + %d QSO журналу US2YW (%.1f с)%n", edge, added[0], (System.currentTimeMillis() - t0) / 1000.0);
        Map<String, Object> prefs = new LinkedHashMap<>();
        prefs.put("autopilot", true); prefs.put("ap_priority", 1); prefs.put("blocked_countries", new HashSet<>(Arrays.asList("UA", "UA9", "EU")));
        prefs.put("qrz_session_UT3UTX", "token-not-a-password");
        JdbcDb neu = new JdbcDb(newF.getPath());
        LogStore ls = new LogStore(neu);
        Runtime rt = Runtime.getRuntime();
        System.gc();
        long t1 = System.currentTimeMillis();
        Migrate10.Report rep = Migrate10.run(old, ls, prefs, 1_800_000_000_000L);
        long ms = System.currentTimeMillis() - t1;
        System.out.printf(Locale.ROOT, "  перенесення: %s; %.1f с; пам'ять JVM (ліміт) %d МБ%n", rep, ms / 1000.0, rt.maxMemory() >> 20);
        long expect = edge + added[0];
        c("кожне QSO перенесено, навіть без позивного: " + rep.qsoNew + " з " + rep.qsoOld, rep.qsoNew == expect && ls.count(false) == expect);
        // звірка поле в поле (потоком: обидві бази впорядковані за старим id)
        String selOld = "SELECT id," + String.join(",", FIELDS) + ",isQSL,isLotW_QSL,isLotW_import,dxcc FROM QSLTable ORDER BY id";
        String selNew = "SELECT legacy_id,call,grid,mode,rst_sent,rst_rcvd,qso_date,time_on,qso_date_off,time_off,band,freq,station_callsign,my_grid,comment,qsl_rcvd,lotw_rcvd,lotw_import,dxcc FROM qso ORDER BY legacy_id";
        List<Object[]> buf = new ArrayList<>();
        long[] diff = {0}, cmp = {0};
        Iterator<Object[]>[] it = new Iterator[1];
        // нова база — у пам'ять лише ідентифікатори порівняння блоками: читаємо обидві потоком через злиття
        final ArrayDeque<Object[]> q = new ArrayDeque<>();
        neu.each(selNew, q::add); // нова база після перенесення (тестова машина), стара — потоком
        old.each(selOld, r -> {
            Object[] m = q.poll();
            cmp[0]++;
            if (m == null) { diff[0]++; return; }
            for (int i = 0; i < r.length; i++) {
                Object x = r[i], y = m[i];
                if (i >= 15 && i <= 17) { x = x == null ? 0L : ((Number) x).longValue() != 0 ? 1L : 0L; y = y == null ? 0L : y; }
                if (i == 1 && x == null) x = "";
                if (!Objects.equals(x == null ? null : String.valueOf(x), y == null ? null : String.valueOf(y))) {
                    if (diff[0] < 5) System.out.println("    різниця id=" + r[0] + " поле " + i + ": «" + x + "» ≠ «" + y + "»");
                    diff[0]++;
                    break;
                }
            }
        });
        c("звірка поле в поле (" + cmp[0] + " QSO): розбіжностей " + diff[0], diff[0] == 0 && cmp[0] == expect);
        c("налаштування 1.0 (config) і FT8UA перенесено", "UT3UTX".equals(ls.setting("v1.callsign")) && "true".equals(ls.setting("ua.autopilot"))
                && ls.setting("ua.blocked_countries").contains("UA9"));
        c("стежені позивні і локатори перенесено", rep.follow == 2 && rep.grids == 2);
        c("кожне QSO має унікальний uuid", ((Number) neu.query("SELECT COUNT(DISTINCT uuid) FROM qso").get(0)[0]).longValue() == expect);
        c("версія схеми 2.0 записана", ls.version() == LogStore.SCHEMA);
        Migrate10.Report rep2 = Migrate10.run(old, ls, prefs, 1_800_000_100_000L);
        c("повторний запуск нічого не дублює", rep2.skipped && ls.count(true) == expect);
        String u = (String) neu.query("SELECT uuid FROM qso WHERE call='K1ABC' AND legacy_id=1").get(0)[0];
        ls.delete(u, 1_800_000_200_000L);
        c("видалення — позначкою (для синхронізації)", ls.count(false) == expect - 1 && ls.count(true) == expect);
        old.close(); neu.close();
        System.out.printf(Locale.ROOT, "  розмір: стара %d МБ, нова %d МБ%n", oldF.length() >> 20, newF.length() >> 20);
        System.out.println(f == 0 ? "ПЕРЕНЕСЕННЯ 1.0 → 2.0: УСІ " + n + " ПЕРЕВІРОК ЗЕЛЕНІ" : "ПЕРЕНЕСЕННЯ: ПРОВАЛЕНО " + f + " з " + n);
        System.exit(f == 0 ? 0 : 1);
    }
}
