package ua.ft8ua.core;

import java.io.File;

/** Як 1.0 CacheClean.auto: раз на добу — тимчасові файли старші за добу з теки кешу. Журнал, налаштування й відстежувані позивні не чіпаються. */
final class CacheClean {
    private CacheClean() { }

    static void auto(final App app) {
        if (!(app.pf instanceof App.Dirs)) return;
        Bg.start(new Runnable() {
            public void run() {
                try {
                    Thread.sleep(30000);
                    long last = (long) App.num(app.setting("cache_auto", "0"), 0), now = System.currentTimeMillis();
                    if (now - last < 86400000L) return;
                    app.set("cache_auto", String.valueOf(now));
                    File c = ((App.Dirs) app.pf).cacheDir(), d = ((App.Dirs) app.pf).dataDir();
                    if (c == null || (d != null && c.getCanonicalPath().equals(d.getCanonicalPath()))) return; // ПК: кеш = теки даних — нічого не чіпаємо
                    int n = old(c, now - 86400000L, 0);
                    if (n > 0) Report.ev("кеш: прибрано " + n + " тимчасових файлів");
                } catch (InterruptedException e) { return; // вихід із програми (Bg.stopAll)
                } catch (Throwable e) { Report.err("прибирання кешу", e); }
            }
        }, "ft8ua-cache");
    }

    static int old(File dir, long before, int depth) {
        File[] l = dir == null || depth > 3 ? null : dir.listFiles();
        if (l == null) return 0;
        int n = 0;
        for (File f : l) {
            if (f.isDirectory()) n += old(f, before, depth + 1);
            else if (f.lastModified() < before && !f.getName().endsWith(".db") && !f.getName().equals("cty.dat") && f.delete()) n++;
        }
        return n;
    }
}
