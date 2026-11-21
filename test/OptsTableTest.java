package ua.ft8ua.core;

import ua.ft8ua.desk.JdbcDb;

import java.io.File;
import java.util.*;
import java.util.regex.*;

/** K7: таблиця опцій (AppOpts.OPTS) — кожен ключ: межі, некоректні значення, збереження; кожен перемикач/вибір з /api/opts відомий set(). */
public class OptsTableTest {
    static int fails = 0, n = 0;
    static void check(String w, boolean ok, String got) { n++; if (!ok) fails++; System.out.println((ok ? "  ✓ " : "  ✗ ") + w + (ok ? "" : " → " + got)); }
    static boolean ok(String r) { return r != null && r.contains("\"ok\":true"); }

    public static void main(String[] a) throws Exception {
        File db = File.createTempFile("opts", ".db"); db.delete();
        App app = new App(new JdbcDb(db.getPath()), new ClockTest.P(), System::currentTimeMillis);
        app.set("my.call", "UT3UTX"); app.loadSettings();
        System.out.println("Таблиця опцій: " + AppOpts.OPTS.size() + " ключів");
        for (AppOpts.Opt o : AppOpts.OPTS.values()) {
            List<String> good = new ArrayList<String>(), bad = new ArrayList<String>(o.digits ? Arrays.asList("abc") : Arrays.asList("abc", "1e999x")); // digits: як 1.0 — нецифрові знаки відкидаються
            if (o.kind == 'b') { good.addAll(Arrays.asList("1", "0", "true", "false")); bad.addAll(Arrays.asList("2", "-1", "yes")); }
            if (o.kind == 'i') { good.add(String.valueOf(o.min)); good.add(String.valueOf(o.max)); if (!o.digits) bad.add(String.valueOf(o.min - 1)); bad.add(String.valueOf(o.max + 1)); }
            if (o.kind == 'c') good.addAll(Arrays.asList(String.valueOf(o.min), String.valueOf(o.max)));
            if (o.kind == 'e') { good.addAll(Arrays.asList(o.vals)); bad.add("7777"); }
            for (String v : good) {
                String r = AppOpts.set(app, o.k, v), want = o.kind == 'b' ? (v.equals("1") || v.equals("true") ? "1" : "0") : v;
                check(o.k + " = " + v + " → збережено " + want, ok(r) && want.equals(app.setting(o.store, "∅")), r + " " + app.setting(o.store, "∅"));
            }
            for (String v : bad) {
                String before = app.setting(o.store, "∅"), r = AppOpts.set(app, o.k, v);
                if (o.def != null && (v.equals("abc") || v.equals("1e999x"))) {
                    check(o.k + " = «" + v + "» → типове " + o.def, ok(r) && String.valueOf(o.def).equals(app.setting(o.store, "∅")), r + " " + app.setting(o.store, "∅"));
                } else check(o.k + " = «" + v + "» → відхилено, не змінено", r != null && r.contains("\"ok\":false") && before.equals(app.setting(o.store, "∅")), r + " " + app.setting(o.store, "∅"));
            }
            if (o.kind == 'c') {
                AppOpts.set(app, o.k, String.valueOf(o.max + 50));
                check(o.k + " понад межу → обрізано до " + o.max, String.valueOf(o.max).equals(app.setting(o.store, "∅")), app.setting(o.store, "∅"));
                AppOpts.set(app, o.k, String.valueOf(o.min - 50));
                check(o.k + " нижче межі → обрізано до " + o.min, String.valueOf(o.min).equals(app.setting(o.store, "∅")), app.setting(o.store, "∅"));
            }
            check(o.k + ": є назва", o.name != null && !o.name.isEmpty(), o.name);
        }
        System.out.println("Кожен перемикач і вибір з /api/opts відомий set()");
        String js = AppOpts.json(app);
        Matcher m = Pattern.compile("\\{\"ty\":\"(b|s)\",\"k\":\"([xp]\\.[a-z_]+)\",\"t\":\"(?:[^\"\\\\]|\\\\.)*\",\"h\":\"(?:[^\"\\\\]|\\\\.)*\",\"v\":(true|false|\"(?:[^\"\\\\]|\\\\.)*\")").matcher(js);
        int keys = 0;
        while (m.find()) {
            String k = m.group(2), v = m.group(3);
            if (v.startsWith("\"")) v = v.substring(1, v.length() - 1);
            String r = AppOpts.set(app, k, v);
            keys++;
            check(k + " (поточне «" + v + "») приймається", ok(r) || (r != null && !r.contains("невідомий")), String.valueOf(r));
        }
        check("у /api/opts знайдено перемикачі й вибори (" + keys + ")", keys >= 15, "" + keys);
        System.out.println(fails == 0 ? "ОПЦІЇ: УСІ " + n + " ПЕРЕВІРОК ЗЕЛЕНІ" : "ОПЦІЇ: ПРОВАЛЕНО " + fails + " з " + n);
        System.exit(fails == 0 ? 0 : 1);
    }
}
