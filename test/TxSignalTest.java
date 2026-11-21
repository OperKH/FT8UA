package ua.ft8ua.core;

/** Сигнал передачі FT8 (13.11): GFSK як WSJT-X — пік ≤ 1, плавні фронти, вузький спектр (поза ±50 Гц від смуги — менше −40 дБ). */
public class TxSignalTest {
    static int fails = 0, n = 0;
    static void check(String w, boolean ok) { n++; if (!ok) fails++; System.out.println((ok ? "  ✓ " : "  ✗ ") + w); }

    public static void main(String[] a) {
        Ft8Tx.Prepared p = Ft8Tx.prepare(new Msg77(), "CQ UT3UTX KO50");
        float f0 = 1500f;
        float[] w = Ft8Tx.wave(p.tones, f0, 12000);
        float peak = 0; for (float v : w) peak = Math.max(peak, Math.abs(v));
        check("пік сигналу ≤ 1,0 (без обрізання): " + peak, peak <= 1.0001f);
        check("плавний початок (перші 5 мс < 0,5)", Math.abs(w[10]) < 0.5f && Math.abs(w[0]) < 0.01f);
        check("плавний кінець", Math.abs(w[w.length - 1]) < 0.01f);
        // спектр: енергія в смузі [f0-50, f0+8·6,25+50] проти поза нею
        int N = 1 << 18; double[] re = new double[N], im = new double[N];
        for (int i = 0; i < w.length && i < N; i++) re[i] = w[i];
        fft(re, im);
        double in = 0, out = 0, df = 12000.0 / N;
        for (int k = 1; k < N / 2; k++) {
            double f = k * df, pw = re[k] * re[k] + im[k] * im[k];
            if (f >= f0 - 50 && f <= f0 + 50 + 8 * 6.25) in += pw; else out += pw;
        }
        double db = 10 * Math.log10(out / in);
        check(String.format(java.util.Locale.ROOT, "енергія поза смугою ±50 Гц: %.1f дБ (має бути < −40)", db), db < -40);
        System.out.println(fails == 0 ? "СИГНАЛ TX: УСІ " + n + " ПЕРЕВІРОК ЗЕЛЕНІ" : "СИГНАЛ TX: ПРОВАЛЕНО " + fails + " з " + n);
        System.exit(fails == 0 ? 0 : 1);
    }

    static void fft(double[] re, double[] im) {
        int n = re.length;
        for (int i = 1, j = 0; i < n; i++) { int bit = n >> 1; for (; (j & bit) != 0; bit >>= 1) j ^= bit; j ^= bit; if (i < j) { double t = re[i]; re[i] = re[j]; re[j] = t; t = im[i]; im[i] = im[j]; im[j] = t; } }
        for (int len = 2; len <= n; len <<= 1) {
            double ang = -2 * Math.PI / len, wr = Math.cos(ang), wi = Math.sin(ang);
            for (int i = 0; i < n; i += len) { double cr = 1, ci = 0; for (int k = 0; k < len / 2; k++) {
                double ur = re[i + k], ui = im[i + k], vr = re[i + k + len / 2] * cr - im[i + k + len / 2] * ci, vi = re[i + k + len / 2] * ci + im[i + k + len / 2] * cr;
                re[i + k] = ur + vr; im[i + k] = ui + vi; re[i + k + len / 2] = ur - vr; im[i + k + len / 2] = ui - vi;
                double t = cr * wr - ci * wi; ci = cr * wi + ci * wr; cr = t; } }
        }
    }
}
