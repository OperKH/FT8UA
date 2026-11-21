package ua.ft8ua.core;

import java.io.File;
import java.io.FileOutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Звіт про падіння (передреліз, п. 1): необроблена помилка потоку → «crash_pending.txt» у теці даних програми
 * (версія, потік, стек — без налаштувань і паролів). Під час наступного запуску:
 * налаштування «crash_auto» = "1" — звіт (архів як у «Надіслати лог» + crash.txt) іде на сервер UARO сам;
 * "" — програма один раз питає (вікно на екрані); "0" — не надсилає, текст падіння лишається в ручному звіті.
 * Після успішного надсилання (авто чи кнопкою) файл видаляється.
 */
final class CrashBox {
    private CrashBox() { }

    static final String FILE = "crash_pending.txt";
    static final int MAX = 64 * 1024;
    private static volatile File dir;
    private static volatile boolean installed;
    /** Екран показує питання, коли число змінюється (як вікно VOX). */
    static volatile int askSeq;
    static volatile boolean started; // тести скидають

    /** Обробник падінь: один на процес, попередній (Android Crash, системний) теж викликається. */
    static synchronized void install(App app) {
        last = app;
        File d = app.pf instanceof App.Dirs ? ((App.Dirs) app.pf).dataDir() : null;
        if (d != null) dir = d;
        if (installed) return;
        installed = true;
        final Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            public void uncaughtException(Thread t, Throwable e) {
                pttOff();
                try { save(t == null ? "?" : t.getName(), e); } catch (Throwable ignored) { } // обробник падіння не має кидати сам
                if (prev != null) prev.uncaughtException(t, e);
                else if (e != null) e.printStackTrace(); // як типовий обробник JVM
            }
        });
    }

    /** Остання програма в процесі — щоб при падінні зняти PTT. */
    private static volatile App last;

    /** В8: при падінні спершу знімаємо PTT (без замка станції — її монітор може тримати інший потік), потім звук. */
    static void pttOff() {
        App a = last;
        Station s = a == null ? null : a.station;
        if (s == null) return;
        try { s.setPtt(false); } catch (Throwable ignored) { } // обробник падіння не має кидати сам
        try { s.out.stop(); } catch (Throwable ignored) { } // звук — друга спроба, PTT вже знято
    }

    static File file() { File d = dir; return d == null ? null : new File(d, FILE); }

    static synchronized void save(String thread, Throwable e) {
        File f = file();
        if (f == null) return;
        if (f.isFile() && f.length() > MAX) return; // перше падіння важливіше за лавину однакових
        StringWriter sw = new StringWriter();
        if (e != null) e.printStackTrace(new PrintWriter(sw));
        SimpleDateFormat ts = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT);
        ts.setTimeZone(TimeZone.getTimeZone("UTC"));
        String s = ts.format(new Date()) + " UTC  FT8UA " + App.VERSION + " · " + System.getProperty("os.name") + " · Java " + System.getProperty("java.version")
                + "\nПотік: " + thread + "\n" + sw + "\n";
        FileOutputStream o = null;
        try { o = new FileOutputStream(f, true); o.write(s.getBytes(StandardCharsets.UTF_8)); }
        catch (Throwable x) { /* падіння — найкраще, що можна */ }
        finally { if (o != null) try { o.close(); } catch (Throwable x) { } }
    }

    /** Текст падіння, що чекає надсилання; "" — немає. */
    static String pending() {
        File f = file();
        if (f == null || !f.isFile()) return "";
        try {
            byte[] b = java.nio.file.Files.readAllBytes(f.toPath());
            int n = Math.min(b.length, MAX + 8192);
            return new String(b, 0, n, StandardCharsets.UTF_8);
        } catch (Throwable e) { Report.err("падіння: читання", e); return ""; }
    }

    static void clear() { File f = file(); if (f != null && f.isFile() && !f.delete()) Report.ev("Падіння: файл не видалено"); }

    /** Через кілька секунд після запуску (App.tick): є падіння — надіслати / спитати / лишити. */
    static void onStart(final App app) {
        if (started) return;
        started = true;
        if (pending().isEmpty()) return;
        if (TestLog.on(app)) { Report.ev("Минулий запуск закінчився падінням — тестова збірка, надсилаю журнал"); TestLog.send(app, "падіння"); return; }
        String m = app.setting("crash_auto", "");
        Report.ev("Минулий запуск закінчився падінням" + ("1".equals(m) ? " — надсилаю звіт" : "0".equals(m) ? " — автозвіт вимкнено" : " — питаю згоду"));
        if ("1".equals(m)) sendAsync(app);
        else if (!"0".equals(m)) askSeq++;
    }

    /** Відповідь на питання: так — увімкнути автозвіт і надіслати зараз; ні — більше не питати. */
    static String answer(App app, boolean yes) {
        app.set("crash_auto", yes ? "1" : "0");
        askSeq = 0;
        if (!yes) return App.ok(true, "Автозвіт вимкнено. Увімкнути: Опції → Довідка і звіт");
        if (pending().isEmpty()) return App.ok(true, "Автозвіт увімкнено");
        sendAsync(app);
        return App.ok(true, "Звіт про падіння надсилається…");
    }

    static void sendAsync(final App app) {
        Bg.start(new Runnable() {
            public void run() {
                try {
                    byte[] z = Report.zip(app, "");
                    Report.Sent s = Report.upload(app, z);
                    if (s.ok) { clear(); Report.ev("Звіт про падіння надіслано на сервер UARO"); }
                    else Report.ev("Звіт про падіння не надіслано: " + s.msg);
                } catch (Throwable e) { Report.err("падіння: надсилання", e); }
            }
        }, "ft8ua-crash");
    }
}
