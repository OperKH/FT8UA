import ua.ft8ua.core.*;

import java.io.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/**
 * Порівняння декодерів FT8: синтетичний ефір із відомим вмістом + декодування ядром FT8UA.
 *   gen    OUTDIR N SEED  — N циклів по 15 с (12 кГц, 16 біт) і truth.csv (файл|текст|snr|f|dt|сцена)
 *   decode DIR            — декодувати всі *.wav ядром FT8UA: файл|текст|snr|dt|f, і час на цикл у stderr
 * SNR — як у WSJT-X: потужність сигналу до потужності шуму в смузі 2500 Гц.
 */
public class DecoderBench {
    static final int RATE = 12000, N = 180000;
    static final String[] PFX = {"K", "W", "N", "AA", "DL", "G", "F", "I", "EA", "JA", "VK", "UR", "UT", "SP", "OK", "HA",
            "YO", "LZ", "SV", "PY", "LU", "ZS", "VE", "OH", "SM", "LA", "OZ", "ON", "PA", "S5", "9A", "YL", "LY", "ES"};
    static final String L = "ABCDEFGHIJKLMNOPQRSTUVWXYZ";

    static String call(Random r) {
        StringBuilder b = new StringBuilder(PFX[r.nextInt(PFX.length)]).append(r.nextInt(10));
        int n = 1 + r.nextInt(3);
        for (int i = 0; i < n; i++) b.append(L.charAt(r.nextInt(26)));
        return b.toString();
    }

    static String grid(Random r) {
        return "" + L.charAt(r.nextInt(18)) + L.charAt(r.nextInt(18)) + r.nextInt(10) + r.nextInt(10);
    }

    static String rpt(Random r) { int v = -24 + r.nextInt(30); return (v >= 0 ? "+" : "-") + String.format("%02d", Math.abs(v)); }

    static String msg(Random r) {
        String a = call(r), b = call(r);
        switch (r.nextInt(6)) {
            case 0: return "CQ " + a + " " + grid(r);
            case 1: return b + " " + a + " " + grid(r);
            case 2: return b + " " + a + " " + rpt(r);
            case 3: return b + " " + a + " R" + rpt(r);
            case 4: return b + " " + a + " RR73";
            default: return b + " " + a + " 73";
        }
    }

    static void writeWav(File f, float[] x) throws IOException {
        ByteBuffer b = ByteBuffer.allocate(44 + x.length * 2).order(ByteOrder.LITTLE_ENDIAN);
        b.put("RIFF".getBytes()).putInt(36 + x.length * 2).put("WAVE".getBytes()).put("fmt ".getBytes())
                .putInt(16).putShort((short) 1).putShort((short) 1).putInt(RATE).putInt(RATE * 2).putShort((short) 2)
                .putShort((short) 16).put("data".getBytes()).putInt(x.length * 2);
        for (float v : x) b.putShort((short) Math.max(-32767, Math.min(32767, Math.round(v))));
        Files.write(f.toPath(), b.array());
    }

    static short[] readWav(File f) throws IOException {
        byte[] b = Files.readAllBytes(f.toPath());
        int p = 12;
        while (p + 8 <= b.length) {
            String id = new String(b, p, 4, "US-ASCII");
            int len = ByteBuffer.wrap(b, p + 4, 4).order(ByteOrder.LITTLE_ENDIAN).getInt();
            if (id.equals("data")) {
                int n = Math.min(len, b.length - p - 8) / 2;
                short[] s = new short[n];
                ByteBuffer.wrap(b, p + 8, n * 2).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(s);
                return s;
            }
            p += 8 + len + (len & 1);
        }
        throw new IOException("no data " + f);
    }

    static void gen(File dir, int count, long seed) throws IOException {
        dir.mkdirs();
        Random r = new Random(seed);
        Msg77 m = new Msg77();
        String[] scenes = {"white", "white", "crowded", "impulse", "carriers", "strong_neighbour", "drift_dt"};
        try (PrintWriter truth = new PrintWriter(new OutputStreamWriter(new FileOutputStream(new File(dir, "truth.csv")), StandardCharsets.UTF_8))) {
            for (int c = 0; c < count; c++) {
                String scene = scenes[c % scenes.length];
                float sigma = 300f;                                   // шум на відлік (білий, 0..6 кГц)
                float noise2500 = sigma * sigma * 2500f / 6000f;       // потужність шуму в 2500 Гц
                float[] x = new float[N];
                for (int i = 0; i < N; i++) x[i] = (float) (r.nextGaussian() * sigma);
                int nsig = scene.equals("crowded") ? 35 + r.nextInt(15) : 8 + r.nextInt(12);
                List<float[]> used = new ArrayList<>();
                String name = String.format("c%04d_%s.wav", c, scene);
                for (int k = 0; k < nsig; k++) {
                    String text = msg(r);
                    Ft8Tx.Prepared p = Ft8Tx.prepare(m, text);
                    if (!p.ok()) continue;
                    float f0 = 200 + r.nextFloat() * 2700;
                    if (!scene.equals("crowded")) {                    // без точного накладання, крім «crowded»
                        boolean clash = false;
                        for (float[] u : used) if (Math.abs(u[0] - f0) < 60) clash = true;
                        if (clash) { k--; continue; }
                    }
                    float dt = scene.equals("drift_dt") ? -1.0f + r.nextFloat() * 3.0f : -0.3f + r.nextFloat() * 1.0f;
                    float snr = -27f + r.nextFloat() * 30f;
                    if (scene.equals("strong_neighbour") && k == 0) snr = 15f;
                    if (scene.equals("strong_neighbour") && k > 0 && k < 4) {
                        f0 = used.get(0)[0] + (k % 2 == 0 ? 1 : -1) * (60 + r.nextFloat() * 80);
                        snr = -22f + r.nextFloat() * 10f;
                    }
                    float amp = (float) Math.sqrt(2 * noise2500 * Math.pow(10, snr / 10.0));
                    float[] w = Ft8Tx.wave(p.tones, f0, RATE);
                    int off = Math.round((0.5f + dt) * RATE);
                    for (int i = 0; i < w.length; i++) { int j = off + i; if (j >= 0 && j < N) x[j] += amp * w[i]; }
                    used.add(new float[]{f0});
                    truth.printf(Locale.ROOT, "%s|%s|%.1f|%.1f|%.2f|%s%n", name, p.sent.trim(), snr, f0, dt, scene);
                }
                if (scene.equals("impulse"))                           // клацання: короткі потужні імпульси
                    for (int k = 0; k < 120; k++) { int at = r.nextInt(N - 40); float a = sigma * (20 + r.nextFloat() * 60); for (int i = 0; i < 30; i++) x[at + i] += (float) (a * r.nextGaussian()); }
                if (scene.equals("carriers"))                          // постійні несучі («палиці» на водоспаді)
                    for (int k = 0; k < 6; k++) { float f = 200 + r.nextFloat() * 2700, a = sigma * (2 + r.nextFloat() * 6); for (int i = 0; i < N; i++) x[i] += a * (float) Math.sin(2 * Math.PI * f * i / RATE); }
                writeWav(new File(dir, name), x);
            }
        }
    }

    /**
     * Окремий набір із завмираннями (13.11, черга D1) — щоб не міняти основний набір і старі цифри.
     * Сцени: white (довідка), fading_mid (ITU «помірні»: 2 промені, затримка 1 мс, доплер 0,5 Гц),
     * fading_poor (ITU «погані»: 2 мс, 1 Гц). Модель Ватерсона: кожен промінь — комплексний гаусів процес
     * (сума 16 синусоїд з доплерами ~N(0, fd/2)), середня потужність сигналу збережена (SNR у truth — середній).
     */
    static void genFade(File dir, int count, long seed) throws IOException {
        dir.mkdirs();
        Random r = new Random(seed);
        Msg77 m = new Msg77();
        String[] scenes = {"white", "fading_mid", "fading_poor"};
        try (PrintWriter truth = new PrintWriter(new OutputStreamWriter(new FileOutputStream(new File(dir, "truth.csv")), StandardCharsets.UTF_8))) {
            for (int c = 0; c < count; c++) {
                String scene = scenes[c % scenes.length];
                float sigma = 300f, noise2500 = sigma * sigma * 2500f / 6000f;
                float[] x = new float[N];
                for (int i = 0; i < N; i++) x[i] = (float) (r.nextGaussian() * sigma);
                int nsig = 8 + r.nextInt(12);
                List<float[]> used = new ArrayList<>();
                String name = String.format("f%04d_%s.wav", c, scene);
                for (int k = 0; k < nsig; k++) {
                    String text = msg(r);
                    Ft8Tx.Prepared p = Ft8Tx.prepare(m, text);
                    if (!p.ok()) continue;
                    float f0 = 200 + r.nextFloat() * 2700;
                    boolean clash = false;
                    for (float[] u : used) if (Math.abs(u[0] - f0) < 60) clash = true;
                    if (clash) { k--; continue; }
                    float dt = -0.3f + r.nextFloat() * 1.0f, snr = -24f + r.nextFloat() * 24f;
                    float amp = (float) Math.sqrt(2 * noise2500 * Math.pow(10, snr / 10.0));
                    float[] w = Ft8Tx.wave(p.tones, f0, RATE);
                    if (!scene.equals("white")) w = fade(w, scene.equals("fading_mid") ? 0.001f : 0.002f, scene.equals("fading_mid") ? 0.5f : 1.0f, r);
                    int off = Math.round((0.5f + dt) * RATE);
                    for (int i = 0; i < w.length; i++) { int j = off + i; if (j >= 0 && j < N) x[j] += amp * w[i]; }
                    used.add(new float[]{f0});
                    truth.printf(Locale.ROOT, "%s|%s|%.1f|%.1f|%.2f|%s%n", name, p.sent.trim(), snr, f0, dt, scene);
                }
                writeWav(new File(dir, name), x);
            }
        }
    }

    /** Ватерсон: y = Re(g1·a(t) + g2·a(t−τ)), a — аналітичний сигнал (через FFT), g — гаусів процес з доплером fd. */
    static float[] fade(float[] w, float tau, float fd, Random r) {
        int L = 1; while (L < w.length + 64) L <<= 1;
        double[] re = new double[L], im = new double[L];
        for (int i = 0; i < w.length; i++) re[i] = w[i];
        fft(re, im, false);
        for (int k = 1; k < L / 2; k++) { re[k] *= 2; im[k] *= 2; }
        for (int k = L / 2 + 1; k < L; k++) { re[k] = 0; im[k] = 0; }
        fft(re, im, true);
        int d = Math.round(tau * RATE);
        double[][] g1 = gauss(w.length, fd, r), g2 = gauss(w.length, fd, r);
        float[] y = new float[w.length];
        for (int t = 0; t < w.length; t++) {
            double ar = re[t], ai = im[t], br = t >= d ? re[t - d] : 0, bi = t >= d ? im[t - d] : 0;
            double v = (g1[0][t] * ar - g1[1][t] * ai) + (g2[0][t] * br - g2[1][t] * bi);
            y[t] = (float) (v / Math.sqrt(2.0));
        }
        return y;
    }

    /** Комплексний гаусів процес одиничної потужності з гаусовим доплерівським спектром (σ = fd/2). */
    static double[][] gauss(int n, float fd, Random r) {
        final int M = 16;
        double[] f = new double[M], ph = new double[M], ph2 = new double[M];
        for (int i = 0; i < M; i++) { f[i] = r.nextGaussian() * fd / 2; ph[i] = r.nextDouble() * 2 * Math.PI; ph2[i] = r.nextDouble() * 2 * Math.PI; }
        double[][] g = new double[2][n];
        double sc = Math.sqrt(1.0 / M);
        for (int t = 0; t < n; t++) {
            double a = 0, b = 0, tt = (double) t / RATE;
            for (int i = 0; i < M; i++) { a += Math.cos(2 * Math.PI * f[i] * tt + ph[i]); b += Math.sin(2 * Math.PI * f[i] * tt + ph2[i]); }
            g[0][t] = a * sc; g[1][t] = b * sc;
        }
        return g;
    }

    static void fft(double[] re, double[] im, boolean inv) {
        int n = re.length;
        for (int i = 1, j = 0; i < n; i++) { int bit = n >> 1; for (; (j & bit) != 0; bit >>= 1) j ^= bit; j ^= bit; if (i < j) { double t = re[i]; re[i] = re[j]; re[j] = t; t = im[i]; im[i] = im[j]; im[j] = t; } }
        for (int len = 2; len <= n; len <<= 1) {
            double ang = (inv ? 2 : -2) * Math.PI / len, wr = Math.cos(ang), wi = Math.sin(ang);
            for (int i = 0; i < n; i += len) { double cr = 1, ci = 0; for (int k = 0; k < len / 2; k++) {
                int u = i + k, v = i + k + len / 2;
                double vr = re[v] * cr - im[v] * ci, vi = re[v] * ci + im[v] * cr;
                re[v] = re[u] - vr; im[v] = im[u] - vi; re[u] += vr; im[u] += vi;
                double t = cr * wr - ci * wi; ci = cr * wi + ci * wr; cr = t; } }
        }
        if (inv) for (int i = 0; i < n; i++) { re[i] /= n; im[i] /= n; }
    }

    static void decode(File dir) throws IOException {
        File[] l = dir.listFiles((d, n) -> n.endsWith(".wav"));
        Arrays.sort(l);
        Ft8Wsjt dec = new Ft8Wsjt();
        long total = 0;
        PrintStream out = new PrintStream(new FileOutputStream(FileDescriptor.out), true, "UTF-8");
        for (File f : l) {
            short[] s = readWav(f);
            long t = System.nanoTime();
            List<Ft8Wsjt.Decode> ds = dec.decodeCycle(s);
            total += System.nanoTime() - t;
            for (Ft8Wsjt.Decode d : ds) out.printf(Locale.ROOT, "%s|%s|%d|%.2f|%.1f%n", f.getName(), d.text.trim(), d.snr, d.dt, d.freq);
        }
        dec.close();
        System.err.printf(Locale.ROOT, "FT8UA: %d циклів, %.2f с на цикл%n", l.length, total / 1e9 / Math.max(1, l.length));
    }

    public static void main(String[] a) throws Exception {
        if (a[0].equals("gen")) gen(new File(a[1]), Integer.parseInt(a[2]), Long.parseLong(a[3]));
        else if (a[0].equals("genfade")) genFade(new File(a[1]), Integer.parseInt(a[2]), Long.parseLong(a[3]));
        else decode(new File(a[1]));
    }
}
