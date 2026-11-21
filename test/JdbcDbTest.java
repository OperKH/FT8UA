import ua.ft8ua.core.db.Db;
import ua.ft8ua.desk.JdbcDb;

import java.io.File;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

/** База ПК (JdbcDb): паралельні потоки без «inconsistent internal state»; повільне потокове читання (вивантаження журналу через
 *  повільний сайт) не блокує інші запити й записи; each віддає всі рядки по порядку, і коли ті самі запити йдуть паралельно. */
public class JdbcDbTest {
    static int fails = 0, n = 0;
    static void check(String w, boolean ok, Object got) { n++; if (!ok) fails++; System.out.println((ok ? "  ✓ " : "  ✗ ") + w + (ok ? "" : " → " + got)); }

    public static void main(String[] a) throws Exception {
        File f = File.createTempFile("jdbctest", ".db"); f.delete();
        final JdbcDb db = new JdbcDb(f.getPath());
        db.exec("CREATE TABLE t (id INTEGER PRIMARY KEY, v TEXT)");
        db.tx(new Runnable() { public void run() { for (int i = 0; i < 3000; i++) db.exec("INSERT INTO t (v) VALUES (?)", "r" + i); } });

        // повільний «клієнт» читає всю таблицю; тим часом інший потік пише й читає
        final List<Long> got = Collections.synchronizedList(new ArrayList<Long>());
        Thread slow = new Thread(new Runnable() { public void run() {
            db.each("SELECT id, v FROM t ORDER BY id", new Db.Row() { public void on(Object[] r) {
                got.add((Long) r[0]);
                if (got.size() % 500 == 0) try { Thread.sleep(300); } catch (InterruptedException ignored) { }
            } });
        } });
        slow.start();
        Thread.sleep(150);
        long t0 = System.currentTimeMillis();
        db.exec("INSERT INTO t (v) VALUES (?)", "під час читання");
        long w = db.query("SELECT COUNT(*) FROM t").size();
        long dt = System.currentTimeMillis() - t0;
        check("запис і запит під час повільного читання — без очікування (" + dt + " мс)", dt < 250 && w == 1, dt);
        slow.join();
        boolean order = got.size() >= 3000;
        for (int i = 0; i < 3000 && order; i++) order = got.get(i) == i + 1;
        check("потокове читання віддало всі 3000 рядків по порядку", order, got.size());

        // ті самі запити з кількох потоків одночасно
        final AtomicInteger errs = new AtomicInteger(), ok = new AtomicInteger();
        List<Thread> th = new ArrayList<Thread>();
        for (int k = 0; k < 6; k++) {
            Thread t = new Thread(new Runnable() { public void run() {
                for (int i = 0; i < 150; i++) try {
                    db.query("SELECT v FROM t WHERE id = ?", (long) (i % 50 + 1));
                    final int[] c = {0};
                    db.each("SELECT id FROM t WHERE id <= ?", new Db.Row() { public void on(Object[] r) { c[0]++; } }, 20L);
                    if (c[0] == 20) ok.incrementAndGet(); else errs.incrementAndGet();
                    db.exec("UPDATE t SET v = ? WHERE id = ?", "x" + i, (long) (i % 50 + 1));
                } catch (Throwable e) { errs.incrementAndGet(); }
            } });
            th.add(t); t.start();
        }
        for (Thread t : th) t.join();
        check("6 потоків × 150 (query, each, exec) — без помилок", errs.get() == 0 && ok.get() == 900, errs.get() + " помилок, " + ok.get());
        db.close();
        System.out.println(fails == 0 ? "БАЗА ПК: УСІ " + n + " ПЕРЕВІРОК ЗЕЛЕНІ" : "БАЗА ПК: ПРОВАЛЕНО " + fails + " з " + n);
        System.exit(fails == 0 ? 0 : 1);
    }
}
