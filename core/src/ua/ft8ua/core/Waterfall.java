package ua.ft8ua.core;

/**
 * Історія водоспаду (як 1.0): 10 рядків/с, 3 хв, рядок — 512 бінів по ≈ 5,86 Гц (0…3000 Гц), байт = дБ + 130.
 * Звук (12 кГц, −1…1) — {@link #feed}; рядок рахує {@link #row} (таймер оболонки або tick).
 */
public final class Waterfall {
    public static final int ROWS = 1800, BINS = 512, MS_PER_ROW = 100, N = 2048;

    private final float[] last = new float[N];
    private int lp = 0;
    private boolean any = false;
    private final byte[][] ring = new byte[ROWS][];
    private final long[] times = new long[ROWS];
    private volatile long seq = 0;
    private final double[] win = new double[N];
    private final double[] fre = new double[N], fim = new double[N];
    private final Object rowLock = new Object();

    public Waterfall() { for (int i = 0; i < N; i++) win[i] = 0.5 - 0.5 * Math.cos(2 * Math.PI * i / (N - 1)); }

    public synchronized void feed(float[] x, int off, int len) {
        for (int i = 0; i < len; i++) { last[lp] = x[off + i]; if (++lp == N) lp = 0; }
        any = true;
    }

    /** Порахувати й записати рядок (час — за годинником програми). */
    public void row(long now) {
        byte[] out = new byte[BINS];
        synchronized (rowLock) { // 17.11: робочі масиви FFT (2 × 16 КБ, 10 разів/с) — спільні, а не нові на кожен рядок
            double[] re = fre, im = fim;
            synchronized (this) {
                if (!any) return;
                for (int i = 0; i < N; i++) re[i] = last[(lp + i) % N] * win[i];
            }
            java.util.Arrays.fill(im, 0.0);
            fft(re, im);
            for (int i = 0; i < BINS; i++) {
                double db = 10 * Math.log10(re[i] * re[i] + im[i] * im[i] + 1e-18);
                out[i] = (byte) Math.max(0, Math.min(255, (int) Math.round(db + 130)));
            }
        }
        synchronized (ring) {
            int k = (int) (seq % ROWS);
            ring[k] = out;
            times[k] = now;
            seq++;
        }
    }

    public long seq() { return seq; }

    /** Час рядка k (годинник програми); 0 — рядка вже/ще немає. */
    public long time(long k) {
        synchronized (ring) { return k < 0 || k >= seq || k < seq - ROWS ? 0 : times[(int) (k % ROWS)]; }
    }

    public byte[] get(long k) {
        synchronized (ring) {
            if (k < 0 || k >= seq || k < seq - ROWS) return null;
            return ring[(int) (k % ROWS)];
        }
    }

    static void fft(double[] re, double[] im) {
        int n = re.length;
        for (int i = 1, j = 0; i < n; i++) {
            int bit = n >> 1;
            for (; (j & bit) != 0; bit >>= 1) j ^= bit;
            j ^= bit;
            if (i < j) { double t = re[i]; re[i] = re[j]; re[j] = t; t = im[i]; im[i] = im[j]; im[j] = t; }
        }
        for (int len = 2; len <= n; len <<= 1) {
            double ang = -2 * Math.PI / len, wr = Math.cos(ang), wi = Math.sin(ang);
            for (int i = 0; i < n; i += len) {
                double cr = 1, ci = 0;
                for (int k = 0; k < len / 2; k++) {
                    int a = i + k, b = i + k + len / 2;
                    double xr = re[b] * cr - im[b] * ci, xi = re[b] * ci + im[b] * cr;
                    re[b] = re[a] - xr; im[b] = im[a] - xi;
                    re[a] += xr; im[a] += xi;
                    double t = cr * wr - ci * wi;
                    ci = cr * wi + ci * wr;
                    cr = t;
                }
            }
        }
    }
}
