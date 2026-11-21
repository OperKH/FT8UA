package ua.ft8ua.core;

import java.io.File;
import java.io.FileOutputStream;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Запис циклів прийому у WAV (1.0 WavRec): 12 кГц, 16 біт, моно, лише живий ефір; технічна тека (кеш програми / папка даних),
 * ft8ua_РРРРММДД_ГГХХСС_<кГц>_FT8|FT4.wav (UTC початку циклу); ліміт 300 МБ / 30 днів; вимикається сам через 10 хв.
 */
final class WavRec implements Station.Raw {
    static final long MAX_MS = 10 * 60 * 1000L, MAX_BYTES = 300L * 1024 * 1024, MAX_AGE = 30L * 86400000L;
    final App app;
    volatile long startedAt;

    WavRec(App app) { this.app = app; }

    boolean on() { return "1".equals(app.setting("wav_rec", "0")); }
    void set(boolean v) { app.set("wav_rec", v ? "1" : "0"); startedAt = System.currentTimeMillis(); }

    File dir() {
        File d = app.pf instanceof App.Dirs ? ((App.Dirs) app.pf).cacheDir() : null;
        if (d == null) return null;
        d = new File(d, "wav");
        d.mkdirs();
        return d;
    }

    public void slot(final long st, final float[] live, int len, final boolean ft4) {
        if (!on() || app.dev.active()) return;
        final float[] x = java.util.Arrays.copyOf(live, len); // буфер циклу живий — пишемо власну копію
        if (startedAt == 0) startedAt = System.currentTimeMillis();
        if (System.currentTimeMillis() - startedAt > MAX_MS) { set(false); app.note("Запис циклів у WAV вимкнено (минуло 10 хв)"); return; }
        final long band = app.qso.band;
        Bg.start(new Runnable() { public void run() { save(st, x, band, ft4); } }, "ft8ua-wav");
    }

    void save(long utc, float[] x, long band, boolean ft4) {
        File d = dir();
        if (d == null) return;
        try {
            SimpleDateFormat f = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US);
            f.setTimeZone(TimeZone.getTimeZone("UTC"));
            File out = new File(d, "ft8ua_" + f.format(new Date(utc)) + "_" + (band / 1000) + (ft4 ? "_FT4" : "_FT8") + ".wav");
            FileOutputStream os = new FileOutputStream(out);
            boolean ok = false;
            try { os.write(wav(x)); ok = true; } finally { // диск повний — потік закрито, недописаний файл прибрано
                try { os.close(); } catch (Throwable e) { ok = false; }
                if (!ok) out.delete();
            }
            trim(d);
        } catch (Throwable e) { Report.ev("WAV: " + e.getMessage()); }
    }

    static byte[] wav(float[] x) {
        float peak = 0;
        for (float v : x) peak = Math.max(peak, Math.abs(v));
        float scale = peak <= 1.5f ? 32767f : 1f;
        int n = x.length, rate = 12000;
        byte[] b = new byte[44 + 2 * n];
        put4(b, 0, 0x46464952); put4(b, 4, 36 + 2 * n); put4(b, 8, 0x45564157); put4(b, 12, 0x20746d66); put4(b, 16, 16);
        b[20] = 1; b[22] = 1; put4(b, 24, rate); put4(b, 28, rate * 2); b[32] = 2; b[34] = 16; put4(b, 36, 0x61746164); put4(b, 40, 2 * n);
        for (int i = 0; i < n; i++) {
            int v = Math.max(-32768, Math.min(32767, Math.round(x[i] * scale)));
            b[44 + 2 * i] = (byte) v;
            b[45 + 2 * i] = (byte) (v >> 8);
        }
        return b;
    }

    static void put4(byte[] b, int o, int v) { b[o] = (byte) v; b[o + 1] = (byte) (v >> 8); b[o + 2] = (byte) (v >> 16); b[o + 3] = (byte) (v >> 24); }

    static void trim(File d) {
        File[] l = d.listFiles();
        if (l == null) return;
        Arrays.sort(l, new java.util.Comparator<File>() { public int compare(File a, File b) { return Long.compare(b.lastModified(), a.lastModified()); } }); // без лямбд: збірка Android (smali) їх не підтримує — «No static method metafactory»
        long sum = 0, now = System.currentTimeMillis();
        for (File f : l) {
            sum += f.length();
            if (sum > MAX_BYTES || now - f.lastModified() > MAX_AGE) f.delete();
        }
    }

    /** Видалити всі записи WAV (кнопка в «Розробник»; автор 13.11). Повертає, скільки видалено і скільки МБ звільнено. */
    String clear() {
        File d = dir(); File[] l = d == null ? null : d.listFiles();
        int n = 0; long b = 0;
        for (int i = 0; l != null && i < l.length; i++) { long len = l[i].length(); if (l[i].getName().endsWith(".wav") && l[i].delete()) { n++; b += len; } }
        return "Видалено записів WAV: " + n + " (" + (b / (1024 * 1024)) + " МБ)";
    }

    int count() { File d = dir(); String[] n = d == null ? null : d.list(); return n == null ? 0 : n.length; }
}
