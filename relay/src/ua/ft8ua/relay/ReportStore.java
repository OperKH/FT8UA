package ua.ft8ua.relay;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.SecureRandom;
import java.text.SimpleDateFormat;
import java.util.*;

/**
 * Звіти тестерів (ZIP від кнопки «Надіслати звіт»): окрема тека в даних ретранслятора (типово …/ft8ua-relay-data/reports),
 * поза вебкоренем — ретранслятор файлів не віддає взагалі, читає їх лише автор на сервері.
 * Захист: розмір ≤ maxBytes, лише ZIP (сигнатура PK\3\4), вміст не розпаковується і не виконується, ім'я файлу складає сервер
 * (дата, позивний, пристрій — лише [A-Z0-9]), права 600, ліміт на станцію за добу, загальний ліміт теки, автовидалення
 * через keepDays днів.
 */
public final class ReportStore {
    public interface Clock { long now(); }

    final File dir;
    public int maxBytes = 2 * 1024 * 1024;
    public long maxTotal = 500L * 1024 * 1024;
    /** Аудит 20.11: анонімні журнали (без пристрою) — не більше цієї частки місця; решта — зареєстрованим станціям. */
    public long maxAnonTotal = 200L * 1024 * 1024;
    public int perDevPerDay = 20;
    /** Анонімні журнали тестерів: з однієї адреси за добу (будь-які номери установок). */
    public int perIpPerDay = 30;
    public int keepDays = 30;
    public Clock clock = new Clock() { public long now() { return System.currentTimeMillis(); } };
    final Map<String, long[]> day = new HashMap<String, long[]>(); // пристрій → {початок доби, кількість}
    long lastClean;

    public ReportStore(File dir) { this.dir = dir; }

    public File dir() { return dir; }

    /** Результат: status — HTTP-код (200 — збережено), name — ім'я файлу або причина. */
    public static final class Saved { public final int status; public final String name; Saved(int s, String n) { status = s; name = n; } }

    static boolean isZip(byte[] b) { return b != null && b.length >= 22 && b[0] == 'P' && b[1] == 'K' && b[2] == 3 && b[3] == 4; }

    static String safe(String s, int max) {
        StringBuilder b = new StringBuilder();
        for (char c : (s == null ? "" : s).toUpperCase(Locale.ROOT).toCharArray()) if ((c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')) b.append(c);
        String r = b.toString();
        return r.length() > max ? r.substring(0, max) : r;
    }

    public synchronized Saved save(String devId, String call, byte[] body) { return save(devId, call, body, false); }

    /** anon — анонімний журнал тестера (файл «…-anon.zip», окрема квота maxAnonTotal). */
    public synchronized Saved save(String devId, String call, byte[] body, boolean anon) {
        long now = clock.now();
        if (body == null || body.length == 0) return new Saved(400, "порожній звіт");
        if (body.length > maxBytes) return new Saved(413, "звіт завеликий");
        if (!isZip(body)) return new Saved(415, "очікується ZIP");
        long[] d = day.get(devId);
        if (d == null || now - d[0] > 86400000L) { d = new long[]{now, 0}; day.put(devId, d); }
        if (d[1] >= perDevPerDay) return new Saved(429, "забагато звітів за добу");
        clean(now);
        if (total() + body.length > maxTotal) return new Saved(507, "немає місця для звітів");
        if (anon && anonTotal() + body.length > maxAnonTotal) return new Saved(507, "немає місця для анонімних звітів");
        try {
            if (!dir.isDirectory() && !dir.mkdirs()) return new Saved(500, "немає теки");
            owner(dir, true);
            SimpleDateFormat f = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ROOT);
            f.setTimeZone(TimeZone.getTimeZone("UTC"));
            byte[] rb = new byte[4];
            new SecureRandom().nextBytes(rb);
            String rnd = String.format(Locale.ROOT, "%08x", ((rb[0] & 0xFFL) << 24) | ((rb[1] & 0xFF) << 16) | ((rb[2] & 0xFF) << 8) | (rb[3] & 0xFF));
            String c = safe(call, 12);
            String name = f.format(new Date(now)) + "_" + (c.isEmpty() ? "NOCALL" : c) + "_" + safe(devId, 8) + "_" + rnd + (anon ? "-anon" : "") + ".zip";
            File t = new File(dir, name + ".tmp"), out = new File(dir, name);
            Files.write(t.toPath(), body);
            owner(t, false);
            Files.move(t.toPath(), out.toPath(), StandardCopyOption.REPLACE_EXISTING);
            out.setLastModified(now);
            d[1]++;
            return new Saved(200, name);
        } catch (Exception e) {
            return new Saved(500, "не збережено");
        }
    }

    /** Анонімний звіт з адреси ip: false — за добу вже perIpPerDay. */
    public synchronized boolean ipTake(String ip) {
        long now = clock.now();
        String k = "ip:" + ip;
        long[] d = day.get(k);
        if (d == null || now - d[0] > 86400000L) { d = new long[]{now, 0}; day.put(k, d); }
        if (d[1] >= perIpPerDay) return false;
        d[1]++;
        return true;
    }
    /** Лише власник: rw для файлу, rwx для теки (POSIX); на інших ФС — як вийде. Без права виконання для файлів. */
    static void owner(File f, boolean isDir) {
        try {
            Files.setPosixFilePermissions(f.toPath(), java.nio.file.attribute.PosixFilePermissions.fromString(isDir ? "rwx------" : "rw-------"));
        } catch (Throwable e) {
            f.setExecutable(false, false);
            f.setReadable(false, false); f.setReadable(true, true);
            f.setWritable(false, false); f.setWritable(true, true);
        }
    }

    long anonTotal() {
        long s = 0;
        File[] l = dir.listFiles();
        if (l != null) for (File x : l) if (x.isFile() && x.getName().endsWith("-anon.zip")) s += x.length();
        return s;
    }

    long total() {
        long s = 0;
        File[] l = dir.listFiles();
        if (l != null) for (File x : l) if (x.isFile()) s += x.length();
        return s;
    }

    /** Видалити звіти, старші за keepDays днів (і забуті .tmp). Повертає кількість видалених. */
    public synchronized int clean(long now) {
        lastClean = now;
        int n = 0;
        File[] l = dir.listFiles();
        if (l == null) return 0;
        long lim = now - keepDays * 86400000L;
        for (File x : l) {
            if (!x.isFile()) continue;
            boolean old = x.lastModified() < lim || (x.getName().endsWith(".tmp") && x.lastModified() < now - 3600000L);
            if (old && x.delete()) n++;
        }
        for (Iterator<Map.Entry<String, long[]>> it = day.entrySet().iterator(); it.hasNext(); )
            if (now - it.next().getValue()[0] > 86400000L) it.remove();
        return n;
    }

    /** Прибирання щогодини у фоні (і так — при кожному новому звіті). */
    public void startCleaner() {
        Thread t = new Thread(new Runnable() {
            public void run() {
                while (true) {
                    try { clean(clock.now()); } catch (Throwable e) { System.err.println("звіти: прибирання — " + e); }
                    try { Thread.sleep(3600000L); } catch (InterruptedException e) { return; }
                }
            }
        }, "reports-clean");
        t.setDaemon(true);
        t.start();
    }
}
