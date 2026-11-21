package ua.ft8ua.core;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Довідник префіксів cty.dat (AD1C, country-files.com) — тихе оновлення раз на 30 днів, коли є інтернет (як 1.0 і WSJT-X).
 * Новий файл приймається, лише якщо розбирається і в ньому понад 300 країн; інакше лишається попередній (вбудований або завантажений раніше).
 * Файл зберігається в даних програми (App.ctyFile), не в теці користувача.
 */
final class CtyUpdate {
    private CtyUpdate() { }

    static final String[] URLS = {"https://www.country-files.com/bigcty/cty.dat", "https://www.country-files.com/cty/cty.dat"};
    static final long PERIOD = 30L * 24 * 3600 * 1000;
    private static volatile Thread started; // після App.close (Bg.stopAll) — знову запускається

    static void start(final App app) {
        if ((started != null && started.isAlive()) || app.ctyFile() == null) return;
        started = Bg.start(new Runnable() {
            public void run() {
                try { Thread.sleep(60000); } catch (InterruptedException e) { return; }
                while (true) {
                    try { check(app, false); } catch (Throwable e) { Report.err("оновлення cty.dat", e); }
                    try { Thread.sleep(6 * 3600 * 1000L); } catch (InterruptedException e) { return; }
                }
            }
        }, "ft8ua-cty-update");
    }

    /** force — не зважати на 30 днів. Повертає текст для показу або "". */
    static String check(App app, boolean force) {
        long last = (long) App.num(app.setting("cty_checked", "0"), 0), now = System.currentTimeMillis();
        if (!force && now - last < PERIOD) return "";
        java.io.File dst = app.ctyFile();
        if (dst == null) return "";
        for (String u : URLS) {
            HttpURLConnection h = null;
            try {
                h = (HttpURLConnection) new URL(u).openConnection();
                h.setConnectTimeout(15000);
                h.setReadTimeout(30000);
                h.setRequestProperty("User-Agent", "FT8UA");
                if (h.getResponseCode() != 200) continue;
                InputStream in = h.getInputStream();
                ByteArrayOutputStream o = new ByteArrayOutputStream(1 << 20);
                byte[] b = new byte[1 << 15];
                int n;
                while ((n = in.read(b)) > 0 && o.size() < 8_000_000) o.write(b, 0, n);
                in.close();
                byte[] dat = o.toByteArray();
                Cty c = app.ctyFrom(dat);
                if (c == null) continue;
                String old = app.cty().version;
                java.io.File tmp = new java.io.File(dst.getPath() + ".new");
                java.nio.file.Files.write(tmp.toPath(), dat);
                if (!tmp.renameTo(dst)) { java.nio.file.Files.write(dst.toPath(), dat); tmp.delete(); }
                app.set("cty_checked", String.valueOf(now));
                app.useCty(c);
                Report.ev("cty.dat: " + u + " VER" + c.version + " (було " + old + ")");
                return "Довідник префіксів оновлено: " + c.version;
            } catch (Throwable e) {
                Report.ev("cty.dat " + u + ": " + e);
            } finally {
                if (h != null) try { h.disconnect(); } catch (Throwable ignored) { }
            }
        }
        return "";
    }
}
