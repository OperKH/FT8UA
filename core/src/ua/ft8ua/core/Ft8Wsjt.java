package ua.ft8ua.core;

import java.util.ArrayList;

/**
 * Декодер FT8 FT8UA — перенесення декодера WSJT-X 2.7 (lib/ft8_decode.f90, ft8/*.f90; GPLv3,
 * © 2001–2024 Joe Taylor K1JT, Steve Franke K9AN та ін.) з Fortran на Java.
 * FT8UA поширюється під GPLv3. Алгоритм збережено якомога ближче до оригіналу, щоб результати збігались.
 *
 * Використання: decodeCycle(int16 семпли 12 кГц, 15 с) → список повідомлень. Таблиці хешів позивних
 * і стан (для декодування з підказкою) живуть в екземплярі — створюйте один на весь час роботи.
 */
public final class Ft8Wsjt {
    // ft8_params.f90
    static final int KK = 91, ND = 58, NS = 21, NN = 79, NSPS = 1920, NZ = NSPS * NN, NMAX = 15 * 12000;
    static final int NFFT1 = 2 * NSPS, NH1 = NFFT1 / 2, NSTEP = NSPS / 4, NHSYM = NMAX / NSTEP - 3, NDOWN = 60;
    static final int NP2 = 2812;
    static final int[] ICOS7 = {3, 1, 4, 0, 6, 5, 2};
    static final int[] GRAYMAP = {0, 1, 3, 2, 5, 6, 4, 7};
    static final float TWOPI = (float) (8.0 * Math.atan(1.0));

    /** Результат розшифровки. */
    public static final class Decode {
        public String text;
        public int snr;
        public float dt, freq, sync;
        public int apType, hardErrors;
        public int[] itone;
        public Msg77.Fields fields;
    }

    public Ft8Wsjt() {
        initTaper();
        initCsync();
        initOsd(91);
    }

    // Налаштування як у WSJT-X
    public int ndepth = 3, nfa = 200, nfb = 4000, napwid = 50, ncontest = 0, nQSOProgress = 0;
    public int nfqso = 1500, nftx = 1500;
    public boolean apOn = false, apCqOnly = false;
    public String mycall = "", hiscall = "";
    public final Msg77 msg = new Msg77();

    // ------------------------------------------------------------------ FFT (кеш планів)
    // плани FFT мають робочі буфери, тому в кожного потоку свої
    private final ThreadLocal<java.util.HashMap<Integer, Fft>> fftsTl = new ThreadLocal<java.util.HashMap<Integer, Fft>>() {
        @Override
        protected java.util.HashMap<Integer, Fft> initialValue() {
            return new java.util.HashMap<Integer, Fft>();
        }
    };

    private Fft fft(int n) {
        java.util.HashMap<Integer, Fft> ffts = fftsTl.get();
        Fft f = ffts.get(n);
        if (f == null) {
            f = new Fft(n);
            ffts.put(n, f);
        }
        return f;
    }

    /** Комплексне FFT на місці. isign=-1 — пряме (e^-i), +1 — зворотне, без нормування (як FFTW). */
    void cfft(float[] re, float[] im, int n, int isign) {
        fft(n).transform(re, im, isign);
    }

    /** r2c: x[0..n) дійсне → re/im[0..n/2]. */
    void rfft(float[] x, int n, float[] re, float[] im) {
        int h = n / 2;
        Fft f = fft(h);
        for (int k = 0; k < h; k++) { f.ar[k] = x[2 * k]; f.ai[k] = x[2 * k + 1]; }
        double[][] z = f.exec(-1);
        double[] zr = z[0], zi = z[1];
        double[] tc = rcos.get(n), ts = tc == null ? null : rsin.get(n);
        if (tc == null) {
            tc = new double[h + 1];
            ts = new double[h + 1];
            for (int k = 0; k <= h; k++) { tc[k] = Math.cos(2 * Math.PI * k / n); ts[k] = Math.sin(2 * Math.PI * k / n); }
            rsin.put(n, ts);
            rcos.put(n, tc);
        }
        for (int k = 0; k <= h; k++) {
            int a = k % h, b = (h - k) % h;
            double pr = zr[a], pi = zi[a], qr = zr[b], qi = -zi[b]; // Z[k], conj(Z[h-k])
            double er = 0.5 * (pr + qr), ei = 0.5 * (pi + qi);
            double dr = 0.5 * (pr - qr), di = 0.5 * (pi - qi); // (Z - conjZ)/2
            // o = (dr + i di) / i * e^{-i2πk/n} = (di - i dr) * (c - i s)
            double c = tc[k], s = ts[k];
            double orr = di * c - dr * s, oi = -di * s - dr * c;
            re[k] = (float) (er + orr);
            im[k] = (float) (ei + oi);
        }
    }

    private final java.util.concurrent.ConcurrentHashMap<Integer, double[]> rcos = new java.util.concurrent.ConcurrentHashMap<Integer, double[]>(),
            rsin = new java.util.concurrent.ConcurrentHashMap<Integer, double[]>();

    // ------------------------------------------------------------------ сортування (NR indexx, shell)

    /** indexx: індекси (1-базові) за зростанням arr[off..off+n). */
    static int[] indexx(float[] arr, int off, int n) {
        final int M = 7, NSTACK = 50;
        int[] indx = new int[n + 1];
        int[] istack = new int[NSTACK + 1];
        for (int j = 1; j <= n; j++) indx[j] = j;
        int jstack = 0, l = 1, ir = n;
        while (true) {
            if (ir - l < M) {
                for (int j = l + 1; j <= ir; j++) {
                    int indxt = indx[j];
                    float a = arr[off + indxt - 1];
                    int i;
                    for (i = j - 1; i >= 1; i--) {
                        if (arr[off + indx[i] - 1] <= a) break;
                        indx[i + 1] = indx[i];
                    }
                    indx[i + 1] = indxt;
                }
                if (jstack == 0) return indx;
                ir = istack[jstack];
                l = istack[jstack - 1];
                jstack -= 2;
            } else {
                int k = (l + ir) / 2;
                int t = indx[k]; indx[k] = indx[l + 1]; indx[l + 1] = t;
                if (arr[off + indx[l + 1] - 1] > arr[off + indx[ir] - 1]) { t = indx[l + 1]; indx[l + 1] = indx[ir]; indx[ir] = t; }
                if (arr[off + indx[l] - 1] > arr[off + indx[ir] - 1]) { t = indx[l]; indx[l] = indx[ir]; indx[ir] = t; }
                if (arr[off + indx[l + 1] - 1] > arr[off + indx[l] - 1]) { t = indx[l + 1]; indx[l + 1] = indx[l]; indx[l] = t; }
                int i = l + 1, j = ir;
                int indxt = indx[l];
                float a = arr[off + indxt - 1];
                while (true) {
                    do i++; while (arr[off + indx[i] - 1] < a);
                    do j--; while (arr[off + indx[j] - 1] > a);
                    if (j < i) break;
                    t = indx[i]; indx[i] = indx[j]; indx[j] = t;
                }
                indx[l] = indx[j];
                indx[j] = indxt;
                jstack += 2;
                if (ir - i + 1 >= j - l) {
                    istack[jstack] = ir;
                    istack[jstack - 1] = i;
                    ir = j - 1;
                } else {
                    istack[jstack] = j - 1;
                    istack[jstack - 1] = l;
                    l = i;
                }
            }
        }
    }

    static void shell(int n, float[] a) { // a[1..n]
        int inc = 1;
        do inc = 3 * inc + 1; while (inc <= n);
        do {
            inc /= 3;
            for (int i = inc + 1; i <= n; i++) {
                float v = a[i];
                int j = i;
                while (a[j - inc] > v) {
                    a[j] = a[j - inc];
                    j -= inc;
                    if (j <= inc) break;
                }
                a[j] = v;
            }
        } while (inc > 1);
    }

    static float pctile(float[] x, int off, int npts, int npct) {
        float[] t = new float[npts + 1];
        System.arraycopy(x, off, t, 1, npts);
        shell(npts, t);
        int j = Math.round(npts * 0.01f * npct);
        if (j < 1) j = 1;
        if (j > npts) j = npts;
        return t[j];
    }

    // ------------------------------------------------------------------ базова лінія спектра

    private float[] nuttallWin;

    /** sbase[1..NH1] — базова лінія шуму в дБ. */
    float[] getSpectrumBaseline(float[] dd, int nfa, int nfb) {
        final int NST = NFFT1 / 2, NF = 93;
        if (nuttallWin == null) {
            nuttallWin = new float[NFFT1];
            double pi = 4.0 * Math.atan(1.0);
            float sum = 0;
            for (int i = 0; i < NFFT1; i++) {
                nuttallWin[i] = (float) (0.3635819 - 0.4891775 * Math.cos(2 * pi * i / NFFT1) + 0.1365995 * Math.cos(4 * pi * i / NFFT1)
                        - 0.0106411 * Math.cos(6 * pi * i / NFFT1));
                sum += nuttallWin[i];
            }
            for (int i = 0; i < NFFT1; i++) nuttallWin[i] = nuttallWin[i] / sum * NSPS * 2 / 300.0f;
        }
        float[] savg = new float[NH1 + 1];
        float[] x = new float[NFFT1], re = new float[NH1 + 1], im = new float[NH1 + 1];
        for (int j = 1; j <= NF; j++) {
            int ia = (j - 1) * NST;
            if (ia + NFFT1 > NMAX) break;
            for (int i = 0; i < NFFT1; i++) x[i] = dd[ia + i] * nuttallWin[i];
            rfft(x, NFFT1, re, im);
            for (int i = 1; i <= NH1; i++) savg[i] += re[i] * re[i] + im[i] * im[i];
        }
        if (nfa < 100) nfa = 100;
        if (nfb > 4910) nfb = 4910;
        return baseline(savg, nfa, nfb);
    }

    static float[] baseline(float[] s, int nfa, int nfb) {
        double df = 12000.0 / 3840.0;
        int ia = Math.max(1, (int) Math.round(nfa / df));
        int ib = (int) Math.round(nfb / df);
        for (int i = ia; i <= ib; i++) s[i] = (float) (10.0 * Math.log10(s[i]));
        int nseg = 10, npct = 10;
        int nlen = (ib - ia + 1) / nseg;
        int i0 = (ib - ia + 1) / 2;
        double[] x = new double[1001], y = new double[1001];
        int k = 0;
        for (int n = 1; n <= nseg; n++) {
            int ja = ia + (n - 1) * nlen, jb = ja + nlen - 1;
            float base = pctile(s, ja, nlen, npct);
            for (int i = ja; i <= jb; i++) {
                if (s[i] <= base) {
                    if (k < 1000) k++;
                    x[k] = i - i0;
                    y[k] = s[i];
                }
            }
        }
        double[] a = polyfit(x, y, k, 5);
        float[] sbase = new float[NH1 + 1];
        for (int i = ia; i <= ib; i++) {
            double t = i - i0;
            sbase[i] = (float) (a[1] + t * (a[2] + t * (a[3] + t * (a[4] + t * a[5]))) + 0.65);
        }
        return sbase;
    }

    static double[] polyfit(double[] x, double[] y, int npts, int nterms) {
        int nmax = 2 * nterms - 1;
        double[] sumx = new double[11], sumy = new double[11];
        for (int i = 1; i <= npts; i++) {
            double xi = x[i], yi = y[i], xterm = 1;
            for (int n = 1; n <= nmax; n++) { sumx[n] += xterm; xterm *= xi; }
            double yterm = yi;
            for (int n = 1; n <= nterms; n++) { sumy[n] += yterm; yterm *= xi; }
        }
        double[][] array = new double[11][11];
        for (int j = 1; j <= nterms; j++) for (int k = 1; k <= nterms; k++) array[j][k] = sumx[j + k - 1];
        double delta = determ(array, nterms);
        double[] a = new double[nterms + 1];
        if (delta == 0) return a;
        for (int l = 1; l <= nterms; l++) {
            for (int j = 1; j <= nterms; j++) {
                for (int k = 1; k <= nterms; k++) array[j][k] = sumx[j + k - 1];
                array[j][l] = sumy[j];
            }
            a[l] = determ(array, nterms) / delta;
        }
        return a;
    }

    static double determ(double[][] array, int norder) {
        double det = 1;
        for (int k = 1; k <= norder; k++) {
            if (array[k][k] == 0) {
                int j;
                for (j = k; j <= norder; j++) if (array[k][j] != 0) break;
                if (j > norder) return 0;
                for (int i = k; i <= norder; i++) { double s8 = array[i][j]; array[i][j] = array[i][k]; array[i][k] = s8; }
                det = -det;
            }
            det *= array[k][k];
            if (k < norder) {
                for (int i = k + 1; i <= norder; i++)
                    for (int j = k + 1; j <= norder; j++) array[i][j] = array[i][j] - array[i][k] * array[k][j] / array[k][k];
            }
        }
        return det;
    }

    // ------------------------------------------------------------------ sync8: пошук кандидатів

    float[] sbase;

    /** Повертає кандидатів: float[3][ncand] (частота, dt, sync). */
    float[][] sync8(float[] dd, int nfa, int nfb, float syncmin, int nfqso, int maxcand) {
        final int MAXPRECAND = 1000, JZ = 62;
        float[][] s = new float[NH1 + 1][NHSYM + 1];
        float[] x = new float[NFFT1], re = new float[NH1 + 1], im = new float[NH1 + 1];
        float tstep = NSTEP / 12000.0f;
        float df = 12000.0f / NFFT1;
        float fac = 1.0f / 300.0f;
        for (int j = 1; j <= NHSYM; j++) {
            int ia = (j - 1) * NSTEP;
            for (int i = 0; i < NSPS; i++) x[i] = fac * dd[ia + i];
            for (int i = NSPS; i < NFFT1; i++) x[i] = 0;
            rfft(x, NFFT1, re, im);
            for (int i = 1; i <= NH1; i++) s[i][j] = re[i] * re[i] + im[i] * im[i];
        }
        sbase = getSpectrumBaseline(dd, nfa, nfb);
        int ia = Math.max(1, Math.round(nfa / df));
        int ib = Math.round(nfb / df);
        int nssy = NSPS / NSTEP, nfos = NFFT1 / NSPS;
        int jstrt = (int) (0.5f / tstep);
        float[][] sync2d = new float[NH1 + 1][2 * JZ + 1];
        for (int i = ia; i <= ib; i++) {
            for (int j = -JZ; j <= JZ; j++) {
                float ta = 0, tb = 0, tc = 0, t0a = 0, t0b = 0, t0c = 0;
                for (int n = 0; n <= 6; n++) {
                    int m = j + jstrt + nssy * n;
                    if (m >= 1 && m <= NHSYM) {
                        ta += s[i + nfos * ICOS7[n]][m];
                        for (int q = 0; q <= 6; q++) t0a += s[i + nfos * q][m];
                    }
                    tb += s[i + nfos * ICOS7[n]][m + nssy * 36];
                    for (int q = 0; q <= 6; q++) t0b += s[i + nfos * q][m + nssy * 36];
                    if (m + nssy * 72 <= NHSYM) {
                        tc += s[i + nfos * ICOS7[n]][m + nssy * 72];
                        for (int q = 0; q <= 6; q++) t0c += s[i + nfos * q][m + nssy * 72];
                    }
                }
                float t = ta + tb + tc, t0 = t0a + t0b + t0c;
                t0 = (t0 - t) / 6.0f;
                float syncAbc = t / t0;
                t = tb + tc;
                t0 = t0b + t0c;
                t0 = (t0 - t) / 6.0f;
                float syncBc = t / t0;
                sync2d[i][j + JZ] = Math.max(syncAbc, syncBc);
            }
        }
        float[] red = new float[NH1 + 1], red2 = new float[NH1 + 1];
        int[] jpeak = new int[NH1 + 1], jpeak2 = new int[NH1 + 1];
        int mlag = 10, mlag2 = JZ;
        for (int i = ia; i <= ib; i++) {
            int best = -mlag;
            for (int j = -mlag; j <= mlag; j++) if (sync2d[i][j + JZ] > sync2d[i][best + JZ]) best = j;
            jpeak[i] = best;
            red[i] = sync2d[i][best + JZ];
            best = -mlag2;
            for (int j = -mlag2; j <= mlag2; j++) if (sync2d[i][j + JZ] > sync2d[i][best + JZ]) best = j;
            jpeak2[i] = best;
            red2[i] = sync2d[i][best + JZ];
        }
        int iz = ib - ia + 1;
        int[] indx = indexx(red, ia, iz);
        int npctile = Math.round(0.40f * iz);
        if (npctile < 1) return new float[3][0];
        int ibase = Math.min(NH1, Math.max(1, indx[npctile] - 1 + ia));
        float base = red[ibase];
        for (int i = 0; i <= NH1; i++) red[i] /= base;
        int[] indx2 = indexx(red2, ia, iz);
        int ibase2 = Math.min(NH1, Math.max(1, indx2[npctile] - 1 + ia));
        float base2 = red2[ibase2];
        for (int i = 0; i <= NH1; i++) red2[i] /= base2;
        float[][] c0 = new float[4][MAXPRECAND + 1];
        int k = 0;
        int lim = Math.min(MAXPRECAND, iz);
        for (int i = 1; i <= lim; i++) {
            int n = ia + indx[iz + 1 - i] - 1;
            if (k >= MAXPRECAND) break;
            if (red[n] >= syncmin && !Float.isNaN(red[n])) {
                k++;
                c0[1][k] = n * df;
                c0[2][k] = (jpeak[n] - 0.5f) * tstep;
                c0[3][k] = red[n];
            }
            if (Math.abs(jpeak2[n] - jpeak[n]) == 0) continue;
            if (k >= MAXPRECAND) break;
            if (red2[n] >= syncmin && !Float.isNaN(red2[n])) {
                k++;
                c0[1][k] = n * df;
                c0[2][k] = (jpeak2[n] - 0.5f) * tstep;
                c0[3][k] = red2[n];
            }
        }
        // 13.11: решта смуг (у WSJT-X — не перевіряються: лише перші 1000 за red). При смузі 200–4000 Гц смуг 1216, і сигнал із
        // Δt +0,46…+0,6 с (поза вікном ±0,4 с для red) опинявся тут, хоча red2 у нього величезний — чистий +10 дБ губився.
        // Додаємо лише кандидатів red2 і ПІСЛЯ основних — порядок і результат основних не змінюються.
        float[][] c1 = new float[4][iz + 2];
        int k1 = 0;
        for (int i = lim + 1; i <= iz; i++) {
            int n = ia + indx[iz + 1 - i] - 1;
            if (Math.abs(jpeak2[n] - jpeak[n]) == 0) continue;
            if (red2[n] >= syncmin && !Float.isNaN(red2[n])) { k1++; c1[1][k1] = n * df; c1[2][k1] = (jpeak2[n] - 0.5f) * tstep; c1[3][k1] = red2[n]; }
        }
        int ncand = k;
        for (int i = 2; i <= ncand; i++) {
            for (int j = 1; j <= i - 1; j++) {
                float fdiff = Math.abs(c0[1][i]) - Math.abs(c0[1][j]);
                float tdiff = Math.abs(c0[2][i] - c0[2][j]);
                if (Math.abs(fdiff) < 4.0f && tdiff < 0.04f) {
                    if (c0[3][i] >= c0[3][j]) c0[3][j] = 0;
                    if (c0[3][i] < c0[3][j]) c0[3][i] = 0;
                }
            }
        }
        int[] ix = indexx(c0[3], 1, ncand);
        float[][] cand = new float[3][maxcand + 2];
        k = 1;
        for (int i = 1; i <= ncand; i++) {
            if (Math.abs(c0[1][i] - nfqso) <= 10.0f && c0[3][i] >= syncmin) {
                cand[0][k] = c0[1][i];
                cand[1][k] = c0[2][i];
                cand[2][k] = c0[3][i];
                c0[3][i] = 0;
                k++;
            }
        }
        for (int i = ncand; i >= 1; i--) {
            int j = ix[i];
            if (c0[3][j] >= syncmin) {
                cand[1][k] = c0[2][j];
                cand[2][k] = c0[3][j];
                cand[0][k] = Math.abs(c0[1][j]);
                k++;
                if (k > maxcand) break;
            }
        }
        int nc = k - 1;
        // додаткові кандидати (решта смуг, див. вище): за спаданням синхронізації, без дублів основних, до 100
        java.util.ArrayList<float[]> ex = new java.util.ArrayList<float[]>();
        if (k1 > 0) {
            int[] ix1 = indexx(c1[3], 1, k1);
            for (int q = k1; q >= 1 && ex.size() < 100; q--) {
                int j = ix1[q];
                boolean dup = false;
                for (int i = 1; i <= nc && !dup; i++) if (Math.abs(cand[0][i] - c1[1][j]) < 4.0f && Math.abs(cand[1][i] - c1[2][j]) < 0.04f) dup = true;
                for (float[] e : ex) if (Math.abs(e[0] - c1[1][j]) < 4.0f && Math.abs(e[1] - c1[2][j]) < 0.04f) dup = true;
                if (!dup) ex.add(new float[]{c1[1][j], c1[2][j], c1[3][j]});
            }
        }
        float[][] out = new float[3][nc + ex.size()];
        for (int i = 0; i < nc; i++) {
            out[0][i] = cand[0][i + 1];
            out[1][i] = cand[1][i + 1];
            out[2][i] = cand[2][i + 1];
        }
        for (int i = 0; i < ex.size(); i++) { out[0][nc + i] = ex.get(i)[0]; out[1][nc + i] = ex.get(i)[1]; out[2][nc + i] = ex.get(i)[2]; }
        return out;
    }

    // ------------------------------------------------------------------ пониження частоти дискретизації

    private float[] dsRe, dsIm; // FFT усього циклу (кешується, поки newdat=false)
    private float[] taper;

    /** ft8_downsample: c1 (3200 комплексних) навколо f0. */
    void downsample(float[] dd, boolean newdat, float f0, float[] c1r, float[] c1i) {
        final int NFFT1d = 192000, NFFT2 = 3200;
        if (taper == null) initTaper();
        if (newdat || dsRe == null) spectrum(dd);
        dsDown(f0, c1r, c1i);
    }

    private void initTaper() {
        {
            taper = new float[101];
            float pi = (float) (4.0 * Math.atan(1.0));
            for (int i = 0; i <= 100; i++) taper[i] = (float) (0.5 * (1.0 + Math.cos(i * pi / 100)));
        }
    }

    synchronized void spectrum(float[] dd) {
        final int NFFT1d = 192000;
        float[] x = new float[NFFT1d], r = new float[NFFT1d / 2 + 1], im = new float[NFFT1d / 2 + 1];
        System.arraycopy(dd, 0, x, 0, NMAX);
        rfft(x, NFFT1d, r, im);
        dsRe = r;
        dsIm = im;
    }

    /** Друга половина ft8_downsample: вирізати смугу навколо f0 і повернути в часову область (3200 відліків). */
    void dsDown(float f0, float[] c1r, float[] c1i) {
        final int NFFT1d = 192000, NFFT2 = 3200;
        float df = 12000.0f / NFFT1d, baud = 12000.0f / NSPS;
        int i0 = Math.round(f0 / df);
        float ft = f0 + 8.5f * baud;
        int it = Math.min(Math.round(ft / df), NFFT1d / 2);
        float fb = f0 - 1.5f * baud;
        int ib = Math.max(1, Math.round(fb / df));
        float[] tr = new float[NFFT2], ti = new float[NFFT2];
        int k = 0;
        for (int i = ib; i <= it; i++) {
            tr[k] = dsRe[i];
            ti[k] = dsIm[i];
            k++;
        }
        for (int i = 0; i <= 100; i++) {
            tr[i] *= taper[100 - i];
            ti[i] *= taper[100 - i];
        }
        for (int i = 0; i <= 100; i++) {
            tr[k - 1 - 100 + i] *= taper[i];
            ti[k - 1 - 100 + i] *= taper[i];
        }
        int sh = i0 - ib; // cshift вліво на sh
        for (int i = 0; i < NFFT2; i++) {
            int src = ((i + sh) % NFFT2 + NFFT2) % NFFT2;
            c1r[i] = tr[src];
            c1i[i] = ti[src];
        }
        cfft(c1r, c1i, NFFT2, 1);
        float fac = (float) (1.0 / Math.sqrt((double) NFFT1d * NFFT2));
        for (int i = 0; i < NFFT2; i++) {
            c1r[i] *= fac;
            c1i[i] *= fac;
        }
    }

    private float[][] csyncR, csyncI;

    float sync8d(float[] cr, float[] ci, int i0, float[] twr, float[] twi, boolean twk) {
        if (csyncR == null) initCsync();
        float sync = 0;
        float[] sr = new float[32], si = new float[32];
        for (int i = 0; i <= 6; i++) {
            int i1 = i0 + i * 32, i2 = i1 + 36 * 32, i3 = i1 + 72 * 32;
            for (int j = 0; j < 32; j++) {
                if (twk) {
                    sr[j] = twr[j] * csyncR[i][j] - twi[j] * csyncI[i][j];
                    si[j] = twr[j] * csyncI[i][j] + twi[j] * csyncR[i][j];
                } else {
                    sr[j] = csyncR[i][j];
                    si[j] = csyncI[i][j];
                }
            }
            sync += pz(cr, ci, i1, sr, si) + pz(cr, ci, i2, sr, si) + pz(cr, ci, i3, sr, si);
        }
        return sync;
    }

    private void initCsync() {
        float[][] csyncR = new float[7][32], csyncI = new float[7][32];
        {
            for (int i = 0; i <= 6; i++) {
                float phi = 0, dphi = TWOPI * ICOS7[i] / 32.0f;
                for (int j = 0; j < 32; j++) {
                    csyncR[i][j] = (float) Math.cos(phi);
                    csyncI[i][j] = (float) Math.sin(phi);
                    phi = (phi + dphi) % TWOPI;
                }
            }
        }
        this.csyncI = csyncI;
        this.csyncR = csyncR;
    }

    private static float pz(float[] cr, float[] ci, int i1, float[] sr, float[] si) {
        if (i1 < 0 || i1 + 31 > NP2 - 1) return 0;
        float zr = 0, zi = 0;
        for (int j = 0; j < 32; j++) { // cd0 * conj(csync)
            zr += cr[i1 + j] * sr[j] + ci[i1 + j] * si[j];
            zi += ci[i1 + j] * sr[j] - cr[i1 + j] * si[j];
        }
        return zr * zr + zi * zi;
    }

    static void twkfreq1(float[] cr, float[] ci, int npts, float fsample, float a1) {
        float wr = 1, wi = 0;
        float x0 = 0.5f * (npts + 1), s = 2.0f / npts;
        float twopi = 6.283185307f;
        for (int i = 1; i <= npts; i++) {
            float dphi = a1 * (twopi / fsample);
            float sr = (float) Math.cos(dphi), si = (float) Math.sin(dphi);
            float nr = wr * sr - wi * si, ni = wr * si + wi * sr;
            wr = nr;
            wi = ni;
            float r = cr[i - 1], im = ci[i - 1];
            cr[i - 1] = wr * r - wi * im;
            ci[i - 1] = wr * im + wi * r;
        }
    }

    // ------------------------------------------------------------------ LDPC (174,91): BP + OSD

    static int[] NRW = new int[83];

    static {
        for (int m = 0; m < 83; m++) NRW[m] = Ldpc174.NRW[m];
    }

    static float platanh(float x) {
        int isign = 1;
        float z = x;
        if (x < 0) { isign = -1; z = Math.abs(x); }
        if (z <= 0.664f) return x / 0.83f;
        if (z <= 0.9217f) return isign * (z - 0.4064f) / 0.322f;
        if (z <= 0.9951f) return isign * (z - 0.8378f) / 0.0524f;
        if (z <= 0.9998f) return isign * (z - 0.9914f) / 0.0012f;
        return isign * 7.0f;
    }

    static final int[] CRCP = {1, 1, 0, 0, 1, 1, 1, 0, 1, 0, 1, 0, 1, 1, 1};

    /** get_crc14 по 96 бітах mc[1..96]; 0 — CRC вірна. */
    static int getCrc14(byte[] mc, int len) {
        int[] r = new int[16];
        for (int i = 1; i <= 15; i++) r[i] = mc[i];
        for (int i = 0; i <= len - 15; i++) {
            r[15] = mc[i + 15];
            int r1 = r[1];
            for (int q = 1; q <= 15; q++) r[q] = (r[q] + r1 * CRCP[q - 1]) % 2;
            int f = r[1];
            for (int q = 1; q < 15; q++) r[q] = r[q + 1];
            r[15] = f;
        }
        int v = 0;
        for (int i = 1; i <= 14; i++) v = (v << 1) | r[i];
        return v;
    }

    /** Результат decode174_91. */
    static final class LdpcOut {
        byte[] message91 = new byte[92], cw = new byte[175]; // 1-базові
        int nharderror = -1, ntype = 0;
        float dmin = 0;
    }

    LdpcOut decode174_91(float[] llr, int keff, int maxosd, int norder, byte[] apmask) {
        final int N = 174, M = 83, maxiterations = 30;
        LdpcOut o = new LdpcOut();
        int nosd = 0;
        if (maxosd > 3) maxosd = 3;
        float[][] zsave = new float[4][N + 1];
        if (maxosd == 0) { nosd = 1; System.arraycopy(llr, 0, zsave[1], 0, N + 1); }
        else if (maxosd > 0) nosd = maxosd;
        float[][] tov = new float[4][N + 1], toc = new float[8][M + 1], tanhtoc = new float[8][M + 1];
        float[] zn = new float[N + 1], zsum = new float[N + 1];
        byte[] cw = new byte[N + 1];
        int ncnt = 0, nclast = 0;
        for (int iter = 0; iter <= maxiterations; iter++) {
            for (int i = 1; i <= N; i++) {
                if (apmask[i] != 1) zn[i] = llr[i] + tov[1][i] + tov[2][i] + tov[3][i];
                else zn[i] = llr[i];
            }
            for (int i = 1; i <= N; i++) zsum[i] += zn[i];
            if (iter > 0 && iter <= maxosd) System.arraycopy(zsum, 0, zsave[iter], 0, N + 1);
            for (int i = 1; i <= N; i++) cw[i] = (byte) (zn[i] > 0 ? 1 : 0);
            int ncheck = 0;
            for (int i = 0; i < M; i++) {
                int sy = 0;
                for (int q = 0; q < NRW[i]; q++) sy += cw[Ldpc174.NM[i][q]];
                if (sy % 2 != 0) ncheck++;
            }
            if (ncheck == 0) {
                byte[] m96 = new byte[97];
                for (int i = 1; i <= 77; i++) m96[i] = cw[i];
                for (int i = 78; i <= 91; i++) m96[i + 5] = cw[i];
                int nbad = getCrc14(m96, 96);
                int nh = 0;
                for (int i = 1; i <= N; i++) if ((2 * cw[i] - 1) * llr[i] < 0) nh++;
                o.nharderror = nh;
                if (nbad == 0) {
                    System.arraycopy(cw, 1, o.message91, 1, 91);
                    float dmin = 0;
                    for (int i = 1; i <= N; i++) {
                        int hd = llr[i] >= 0 ? 1 : 0;
                        if ((hd ^ cw[i]) != 0) dmin += Math.abs(llr[i]);
                    }
                    o.dmin = dmin;
                    o.cw = cw;
                    o.ntype = 1;
                    return o;
                }
            }
            if (iter > 0) {
                int nd = ncheck - nclast;
                if (nd < 0) ncnt = 0;
                else ncnt++;
                if (ncnt >= 5 && iter >= 10 && ncheck > 15) { o.nharderror = -1; break; }
            }
            nclast = ncheck;
            for (int j = 0; j < M; j++) {
                for (int i = 0; i < NRW[j]; i++) {
                    int ibj = Ldpc174.NM[j][i];
                    float t = zn[ibj];
                    for (int kk = 0; kk < 3; kk++) if (Ldpc174.MN[ibj - 1][kk] == j + 1) t -= tov[kk + 1][ibj];
                    toc[i + 1][j + 1] = t;
                }
            }
            for (int i = 1; i <= M; i++) for (int q = 1; q <= 7; q++) tanhtoc[q][i] = (float) Math.tanh(-toc[q][i] / 2);
            for (int j = 1; j <= N; j++) {
                for (int i = 0; i < 3; i++) {
                    int ichk = Ldpc174.MN[j - 1][i];
                    float tmn = 1;
                    for (int q = 0; q < NRW[ichk - 1]; q++) if (Ldpc174.NM[ichk - 1][q] != j) tmn *= tanhtoc[q + 1][ichk];
                    tov[i + 1][j] = 2 * platanh(-tmn);
                }
            }
        }
        for (int i = 1; i <= nosd; i++) {
            float[] z = zsave[i];
            LdpcOut r = osd174_91(z, keff, apmask, norder);
            if (r.nharderror > 0) {
                float dmin = 0;
                for (int q = 1; q <= N; q++) {
                    int hd = llr[q] >= 0 ? 1 : 0;
                    if ((hd ^ r.cw[q]) != 0) dmin += Math.abs(llr[q]);
                }
                r.dmin = dmin;
                r.ntype = 2;
                return r;
            }
        }
        o.ntype = 0;
        o.nharderror = -1;
        return o;
    }

    // ---- кодування

    /** Паритетні біти: codeword[1..174] з message91[1..91]. */
    static byte[] encodeNoCrc(byte[] m91) {
        byte[] cw = new byte[175];
        for (int i = 1; i <= 91; i++) cw[i] = m91[i];
        for (int i = 0; i < 83; i++) {
            int nsum = 0;
            for (int j = 0; j < 91; j++) {
                int bit = Ldpc174.gen(i, j);
                nsum += m91[j + 1] * bit;
            }
            cw[92 + i] = (byte) (nsum % 2);
        }
        return cw;
    }

    /** boost::augmented_crc<14,0x2757> по байтах. */
    static int crc14aug(byte[] data, int len) {
        int rem = 0;
        for (int i = 0; i < len; i++)
            for (int b = 7; b >= 0; b--) {
                int top = (rem >> 13) & 1;
                rem = ((rem << 1) | ((data[i] >> b) & 1)) & 0x3FFF;
                if (top != 0) rem ^= 0x2757;
            }
        return rem;
    }

    /** encode174_91: 77 біт [1..77] → 174 біти з CRC. */
    static byte[] encode174_91(byte[] m77) {
        byte[] bytes = new byte[12];
        for (int i = 0; i < 77; i++) if (m77[i + 1] != 0) bytes[i >> 3] |= (byte) (0x80 >> (i & 7));
        int crc = crc14aug(bytes, 12);
        byte[] m91 = new byte[92];
        for (int i = 1; i <= 77; i++) m91[i] = m77[i];
        for (int i = 0; i < 14; i++) m91[78 + i] = (byte) ((crc >> (13 - i)) & 1);
        return encodeNoCrc(m91);
    }

    static int[] tonesFrom77(byte[] m77) {
        byte[] cw = encode174_91(m77);
        int[] itone = new int[NN + 1];
        for (int i = 0; i < 7; i++) {
            itone[1 + i] = ICOS7[i];
            itone[37 + i] = ICOS7[i];
            itone[NN - 6 + i] = ICOS7[i];
        }
        int k = 7;
        for (int j = 1; j <= ND; j++) {
            int i = 3 * j - 2;
            k++;
            if (j == 30) k += 7;
            int indx = cw[i] * 4 + cw[i + 1] * 2 + cw[i + 2];
            itone[k] = GRAYMAP[indx];
        }
        return itone;
    }

    // ---- OSD

    private byte[][] osdGen; // [1..91][1..174]

    private void initOsd(int k) {
        final int N = 174;
        byte[][] osdGen = new byte[k + 1][N + 1];
            for (int i = 1; i <= k; i++) {
                byte[] m91 = new byte[92];
                m91[i] = 1;
                if (i <= 77) {
                    byte[] m96 = new byte[97];
                    System.arraycopy(m91, 1, m96, 1, 91);
                    int ncrc = getCrc14(m96, 96);
                    for (int q = 0; q < 14; q++) m91[78 + q] = (byte) ((ncrc >> (13 - q)) & 1);
                    for (int q = 78; q <= k; q++) m91[q] = 0;
                }
                osdGen[i] = encodeNoCrc(m91);
            }
        this.osdGen = osdGen;
    }

    LdpcOut osd174_91(float[] llr, int k, byte[] apmask, int ndeep) {
        final int N = 174;
        if (osdGen == null) initOsd(k);
        float[] rx = llr.clone(), absrx = new float[N + 1];
        byte[] apmaskr = apmask.clone(), hdec = new byte[N + 1];
        for (int i = 1; i <= N; i++) { hdec[i] = (byte) (rx[i] >= 0 ? 1 : 0); absrx[i] = Math.abs(rx[i]); }
        int[] indx = indexx(absrx, 1, N);
        byte[][] genmrb = new byte[k + 1][N + 1];
        int[] indices = new int[N + 1];
        for (int i = 1; i <= N; i++) {
            for (int r = 1; r <= k; r++) genmrb[r][i] = osdGen[r][indx[N + 1 - i]];
            indices[i] = indx[N + 1 - i];
        }
        for (int id = 1; id <= k; id++) {
            for (int icol = id; icol <= k + 20; icol++) {
                if (genmrb[id][icol] == 1) {
                    if (icol != id) {
                        for (int r = 1; r <= k; r++) { byte t = genmrb[r][id]; genmrb[r][id] = genmrb[r][icol]; genmrb[r][icol] = t; }
                        int t = indices[id]; indices[id] = indices[icol]; indices[icol] = t;
                    }
                    for (int ii = 1; ii <= k; ii++) {
                        if (ii != id && genmrb[ii][id] == 1) for (int q = 1; q <= N; q++) genmrb[ii][q] ^= genmrb[id][q];
                    }
                    break;
                }
            }
        }
        // g2(N,k) = transpose(genmrb): g2[n][i] = genmrb[i][n]
        byte[] hd2 = new byte[N + 1], ap2 = new byte[N + 1];
        float[] abs2 = new float[N + 1];
        for (int i = 1; i <= N; i++) { hd2[i] = hdec[indices[i]]; abs2[i] = absrx[indices[i]]; ap2[i] = apmaskr[indices[i]]; }
        hdec = hd2; absrx = abs2; apmaskr = ap2;
        byte[] m0 = new byte[k + 1];
        System.arraycopy(hdec, 1, m0, 1, k);
        byte[] c0 = mrbencode(m0, genmrb, N, k);
        int nhardmin = 0;
        float dmin = 0;
        for (int i = 1; i <= N; i++) if ((c0[i] ^ hdec[i]) != 0) { nhardmin++; dmin += absrx[i]; }
        byte[] cw = c0;
        if (ndeep > 0) {
            if (ndeep > 6) ndeep = 6;
            int nord, npre1, npre2, nt, ntheta, ntau = 0;
            if (ndeep == 1) { nord = 1; npre1 = 0; npre2 = 0; nt = 40; ntheta = 12; }
            else if (ndeep == 2) { nord = 1; npre1 = 1; npre2 = 0; nt = 40; ntheta = 10; }
            else if (ndeep == 3) { nord = 1; npre1 = 1; npre2 = 1; nt = 40; ntheta = 12; ntau = 14; }
            else if (ndeep == 4) { nord = 2; npre1 = 1; npre2 = 1; nt = 40; ntheta = 12; ntau = 17; }
            else if (ndeep == 5) { nord = 3; npre1 = 1; npre2 = 1; nt = 40; ntheta = 12; ntau = 15; }
            else { nord = 4; npre1 = 1; npre2 = 1; nt = 95; ntheta = 12; ntau = 15; }
            byte[] misub = new byte[k + 1], mi = new byte[k + 1], me = new byte[k + 1];
            byte[] e2sub = new byte[N - k + 1], e2 = new byte[N - k + 1];
            // паритетна частина рядків генератора як бітові маски (біт q-1 ↔ позиція k+q)
            long[] rp0 = new long[k + 1], rp1 = new long[k + 1];
            for (int r = 1; r <= k; r++) {
                long w0 = 0, w1 = 0;
                for (int q = 1; q <= N - k; q++) if (genmrb[r][k + q] == 1) { if (q <= 64) w0 |= 1L << (q - 1); else w1 |= 1L << (q - 65); }
                rp0[r] = w0;
                rp1[r] = w1;
            }
            long nt0 = nt >= 64 ? -1L : (1L << nt) - 1, nt1 = nt <= 64 ? 0 : (nt >= 128 ? -1L : (1L << (nt - 64)) - 1);
            long e2s0 = 0, e2s1 = 0;
            for (int iorder = 1; iorder <= nord; iorder++) {
                java.util.Arrays.fill(misub, (byte) 0);
                for (int q = k - iorder + 1; q <= k; q++) misub[q] = 1;
                int iflag = k - iorder + 1;
                while (iflag >= 0) {
                    int iend = (iorder == nord && npre1 == 0) ? iflag : 1;
                    float d1 = 0;
                    boolean misubAp = false;
                    for (int q = 1; q <= k; q++) if ((apmaskr[q] & misub[q]) == 1) { misubAp = true; break; }
                    byte[] cBase = null; // кодове слово для m0^misub
                    for (int n1 = iflag; n1 >= iend; n1--) {
                        if (misubAp || apmaskr[n1] == 1) continue;
                        int nd1kpt;
                        if (n1 == iflag) {
                            if (cBase == null) {
                                for (int q = 1; q <= k; q++) me[q] = (byte) (m0[q] ^ misub[q]);
                                cBase = mrbencode(me, genmrb, N, k);
                            }
                            long w0 = 0, w1 = 0;
                            for (int q = 1; q <= N - k; q++) {
                                byte v = (byte) (cBase[k + q] ^ hdec[k + q]);
                                e2sub[q] = v;
                                if (v != 0) { if (q <= 64) w0 |= 1L << (q - 1); else w1 |= 1L << (q - 65); }
                            }
                            e2s0 = w0;
                            e2s1 = w1;
                            System.arraycopy(e2sub, 0, e2, 0, N - k + 1);
                            nd1kpt = 1 + Long.bitCount(e2s0 & nt0) + Long.bitCount(e2s1 & nt1);
                            d1 = 0;
                            for (int q = 1; q <= k; q++) if ((cBase[q] ^ hdec[q]) != 0) d1 += absrx[q];
                            if (nd1kpt <= ntheta) {
                                float dd = d1;
                                for (int q = 1; q <= N - k; q++) dd += e2sub[q] * absrx[k + q];
                                if (dd < dmin) {
                                    dmin = dd;
                                    cw = cBase.clone();
                                    nhardmin = 0;
                                    for (int q = 1; q <= N; q++) nhardmin += cBase[q] ^ hdec[q];
                                }
                            }
                        } else {
                            long w0 = e2s0 ^ rp0[n1], w1 = e2s1 ^ rp1[n1];
                            nd1kpt = 2 + Long.bitCount(w0 & nt0) + Long.bitCount(w1 & nt1);
                            if (nd1kpt <= ntheta) {
                                if (cBase == null) {
                                    for (int q = 1; q <= k; q++) me[q] = (byte) (m0[q] ^ misub[q]);
                                    cBase = mrbencode(me, genmrb, N, k);
                                }
                                byte[] ce = cBase.clone();
                                for (int q = 1; q <= N; q++) ce[q] ^= genmrb[n1][q];
                                for (int q = 1; q <= N - k; q++) e2[q] = (byte) (e2sub[q] ^ genmrb[n1][k + q]);
                                float dd = d1 + ((ce[n1] ^ hdec[n1]) * absrx[n1]);
                                for (int q = 1; q <= N - k; q++) dd += e2[q] * absrx[k + q];
                                if (dd < dmin) {
                                    dmin = dd;
                                    cw = ce;
                                    nhardmin = 0;
                                    for (int q = 1; q <= N; q++) nhardmin += ce[q] ^ hdec[q];
                                }
                            }
                        }
                    }
                    iflag = nextpat91(misub, k, iorder);
                }
            }
            if (npre2 == 1) {
                // boxit91: таблиця пар стовпців за шаблоном перших ntau бітів
                java.util.HashMap<Integer, ArrayList<int[]>> box = new java.util.HashMap<Integer, ArrayList<int[]>>();
                for (int i1 = k; i1 >= 1; i1--) {
                    for (int i2 = i1 - 1; i2 >= 1; i2--) {
                        int ipat = 0;
                        for (int q = 1; q <= ntau; q++) if ((genmrb[i1][k + q] ^ genmrb[i2][k + q]) == 1) ipat += 1 << (ntau - q);
                        ArrayList<int[]> l = box.get(ipat);
                        if (l == null) { l = new ArrayList<int[]>(); box.put(ipat, l); }
                        l.add(new int[]{i1, i2});
                    }
                }
                java.util.Arrays.fill(misub, (byte) 0);
                for (int q = k - nord + 1; q <= k; q++) misub[q] = 1;
                int iflag = k - nord + 1;
                int lastpat = -1;
                while (iflag >= 0) {
                    for (int q = 1; q <= k; q++) me[q] = (byte) (m0[q] ^ misub[q]);
                    byte[] ce = mrbencode(me, genmrb, N, k);
                    for (int q = 1; q <= N - k; q++) e2sub[q] = (byte) (ce[k + q] ^ hdec[k + q]);
                    for (int i2 = 0; i2 <= ntau; i2++) {
                        int ipat = 0;
                        for (int q = 1; q <= ntau; q++) {
                            int bit = e2sub[q] ^ ((i2 > 0 && q == i2) ? 1 : 0);
                            if (bit == 1) ipat += 1 << (ntau - q);
                        }
                        // fetchit91: якщо той самий шаблон, що й минулого разу — продовжуємо з наступного (як в оригіналі)
                        ArrayList<int[]> l = box.get(ipat);
                        if (l == null || ipat == lastpat) { lastpat = ipat; if (l == null) continue; }
                        lastpat = ipat;
                        for (int[] pr : l) {
                            System.arraycopy(misub, 0, mi, 0, k + 1);
                            mi[pr[0]] = 1;
                            mi[pr[1]] = 1;
                            int sum = 0;
                            boolean skip = false;
                            for (int q = 1; q <= k; q++) { sum += mi[q]; if ((apmaskr[q] & mi[q]) == 1) skip = true; }
                            if (sum < nord + npre1 + npre2 || skip) continue;
                            for (int q = 1; q <= k; q++) me[q] = (byte) (m0[q] ^ mi[q]);
                            byte[] ce2 = mrbencode(me, genmrb, N, k);
                            float dd = 0;
                            int nx = 0;
                            for (int q = 1; q <= N; q++) if ((ce2[q] ^ hdec[q]) != 0) { dd += absrx[q]; nx++; }
                            if (dd < dmin) {
                                dmin = dd;
                                cw = ce2;
                                nhardmin = nx;
                            }
                        }
                    }
                    iflag = nextpat91(misub, k, nord);
                }
            }
        }
        // повернути порядок бітів
        byte[] cwo = new byte[N + 1];
        for (int i = 1; i <= N; i++) cwo[indices[i]] = cw[i];
        LdpcOut o = new LdpcOut();
        o.cw = cwo;
        System.arraycopy(cwo, 1, o.message91, 1, 91);
        byte[] m96 = new byte[97];
        for (int i = 1; i <= 77; i++) m96[i] = cwo[i];
        for (int i = 78; i <= 91; i++) m96[i + 5] = cwo[i];
        int nbad = getCrc14(m96, 96);
        o.nharderror = nbad != 0 ? -nhardmin : nhardmin;
        o.dmin = dmin;
        return o;
    }

    /** codeword = XOR рядків генератора (у порядку MRB) для бітів me. genmrb[i][1..N]. */
    static byte[] mrbencode(byte[] me, byte[][] genmrb, int N, int K) {
        byte[] c = new byte[N + 1];
        for (int i = 1; i <= K; i++) if (me[i] == 1) for (int q = 1; q <= N; q++) c[q] ^= genmrb[i][q];
        return c;
    }

    static int nextpat91(byte[] mi, int k, int iorder) {
        int ind = -1;
        for (int i = 1; i <= k - 1; i++) if (mi[i] == 0 && mi[i + 1] == 1) ind = i;
        if (ind < 0) return -1;
        byte[] ms = new byte[k + 1];
        for (int i = 1; i <= ind - 1; i++) ms[i] = mi[i];
        ms[ind] = 1;
        ms[ind + 1] = 0;
        if (ind + 1 < k) {
            int s = 0;
            for (int i = 1; i <= k; i++) s += ms[i];
            int nz = iorder - s;
            for (int i = k - nz + 1; i <= k; i++) ms[i] = 1;
        }
        System.arraycopy(ms, 0, mi, 0, k + 1);
        for (int i = 1; i <= k; i++) if (mi[i] == 1) return i;
        return -1;
    }

    // ------------------------------------------------------------------ віднімання сигналу

    private float[] sfCwR, sfCwI, endcorr;
    private float[] pulse;
    static final int NFILT = 4000;

    /** Синтез комплексного GFSK-сигналу (gen_ft8wave, icmplx=1). */
    void genFt8Wave(int[] itone, float f0, float[] cr, float[] ci) {
        final int nsym = 79, nsps = 1920, nwave = NZ;
        float twopi = (float) (8.0 * Math.atan(1.0));
        float dt = 1.0f / 12000.0f;
        if (pulse == null) {
            pulse = new float[3 * nsps + 1];
            for (int i = 1; i <= 3 * nsps; i++) {
                float tt = (i - 1.5f * nsps) / nsps;
                pulse[i] = gfskPulse(2.0f, tt);
            }
        }
        float dphiPeak = twopi / nsps;
        float[] dphi = new float[(nsym + 2) * nsps];
        for (int j = 1; j <= nsym; j++) {
            int ib = (j - 1) * nsps;
            for (int q = 0; q < 3 * nsps; q++) dphi[ib + q] += dphiPeak * pulse[q + 1] * itone[j];
        }
        for (int q = 0; q < 2 * nsps; q++) dphi[q] += dphiPeak * itone[1] * pulse[nsps + 1 + q];
        for (int q = 0; q < 2 * nsps; q++) dphi[nsym * nsps + q] += dphiPeak * itone[nsym] * pulse[q + 1];
        float add = twopi * f0 * dt;
        for (int q = 0; q < dphi.length; q++) dphi[q] += add;
        final int NTAB = 65536;
        float phi = 0;
        int k = 0;
        for (int j = nsps; j <= nsps + nwave - 1; j++) {
            int i = (int) (phi * NTAB / twopi);
            float ph = i * twopi / NTAB;
            cr[k] = (float) Math.cos(ph);
            ci[k] = (float) Math.sin(ph);
            k++;
            phi = (phi + dphi[j]) % twopi;
        }
        int nramp = Math.round(nsps / 8.0f);
        for (int i = 0; i < nramp; i++) {
            float w = (float) ((1.0 - Math.cos(twopi * i / (2.0 * nramp))) / 2.0);
            cr[i] *= w;
            ci[i] *= w;
        }
        int k1 = nsym * nsps - nramp;
        for (int i = 0; i < nramp; i++) {
            float w = (float) ((1.0 + Math.cos(twopi * i / (2.0 * nramp))) / 2.0);
            cr[k1 + i] *= w;
            ci[k1 + i] *= w;
        }
    }

    static float gfskPulse(float b, float t) {
        double c = Math.PI * Math.sqrt(2.0 / Math.log(2.0));
        return (float) (0.5 * (erf(c * b * (t + 0.5)) - erf(c * b * (t - 0.5))));
    }

    static double erf(double x) { // точність ~1e-15 (W. J. Cody, через ряди/неперервний дріб)
        double t = Math.abs(x);
        double r;
        if (t < 2.5) {
            double sum = t, term = t, x2 = t * t;
            for (int n = 1; n < 100; n++) {
                term *= -x2 / n;
                double add = term / (2 * n + 1);
                sum += add;
                if (Math.abs(add) < 1e-17) break;
            }
            r = 2 / Math.sqrt(Math.PI) * sum;
        } else {
            // erfc неперервним дробом
            double f = 0;
            for (int n = 60; n >= 1; n--) f = n / 2.0 / (t + f);
            r = 1 - Math.exp(-t * t) / Math.sqrt(Math.PI) / (t + f);
        }
        return x < 0 ? -r : r;
    }

    private void subtractInit() {
        int nfft = NMAX;
        double pi = 4.0 * Math.atan(1.0);
        float fac = 1.0f / nfft;
        float[] window = new float[NFILT + 1];
        float sumw = 0;
        for (int j = -NFILT / 2; j <= NFILT / 2; j++) {
            window[j + NFILT / 2] = (float) Math.pow(Math.cos(pi * j / NFILT), 2);
            sumw += window[j + NFILT / 2];
        }
        float[] r = new float[nfft], im = new float[nfft];
        // cw(1:NFILT+1)=window/sumw; cw=cshift(cw,NFILT/2+1)
        float[] tmp = new float[nfft];
        for (int i = 0; i <= NFILT; i++) tmp[i] = window[i] / sumw;
        int sh = NFILT / 2 + 1;
        for (int i = 0; i < nfft; i++) r[i] = tmp[(i + sh) % nfft];
        if (SLOW_FILTER) { // спектр вікна потрібен лише для FFT-варіанту фільтра
            cfft(r, im, nfft, -1);
            for (int i = 0; i < nfft; i++) { r[i] *= fac; im[i] *= fac; }
            sfCwR = r;
            sfCwI = im;
        }
        endcorr = new float[NFILT / 2 + 2];
        for (int j = 1; j <= NFILT / 2 + 1; j++) {
            float s = 0;
            for (int q = j - 1; q <= NFILT / 2; q++) s += window[q + NFILT / 2];
            endcorr[j] = 1.0f / (1.0f - s / sumw);
        }
    }

    /** Відняти сигнал з тонами itone на f0, dt з dd0 (на місці). */
    void subtractft8(float[] dd0, int[] itone, float f0, float dt, boolean lrefinedt) {
        if (endcorr == null || (SLOW_FILTER && sfCwR == null)) subtractInit();
        float[] crefR = new float[NZ], crefI = new float[NZ];
        genFt8Wave(itone, f0, crefR, crefI);
        if (lrefinedt) {
            float sqa = sqf(dd0, crefR, crefI, f0, dt, -90, true, false);
            float sqb = sqf(dd0, crefR, crefI, f0, dt, 90, true, false);
            float sq0 = sqf(dd0, crefR, crefI, f0, dt, 0, true, false);
            float b = (sqb - sqa) / 2.0f, c = (sqb + sqa - 2.0f * sq0) / 2.0f;
            float dx = -b / (2.0f * c);
            if (Math.abs(dx) > 1.0f) return;
            int i2 = Math.round(90.0f * dx);
            sqf(dd0, crefR, crefI, f0, dt, i2, false, true);
        } else {
            sqf(dd0, crefR, crefI, f0, dt, 0, false, true);
        }
    }

    static boolean SLOW_FILTER = false;
    private double[] p0r, p0i, p1r, p1i, p2r, p2i, wcos, wsin;

    /**
     * Те саме, що згортка з вікном cos² довжини NFILT+1 через FFT у subtractft8 (включно зі зсувом на 1 відлік),
     * але за O(n): cos² = ½ + ¼(e^{iωt} + e^{-iωt}), кожен доданок — ковзна сума через префіксні суми.
     */
    private void cosFilter(float[] fr, float[] fi, int nframe) {
        final int L = NFILT / 2;
        if (p0r == null) {
            p0r = new double[nframe + 1]; p0i = new double[nframe + 1];
            p1r = new double[nframe + 1]; p1i = new double[nframe + 1];
            p2r = new double[nframe + 1]; p2i = new double[nframe + 1];
            wcos = new double[NFILT];
            wsin = new double[NFILT];
            for (int i = 0; i < NFILT; i++) { wcos[i] = Math.cos(2 * Math.PI * i / NFILT); wsin[i] = Math.sin(2 * Math.PI * i / NFILT); }
        }
        double sumw = 0;
        for (int j = -L; j <= L; j++) sumw += (float) Math.pow(Math.cos(Math.PI * j / NFILT), 2);
        double a0r = 0, a0i = 0, a1r = 0, a1i = 0, a2r = 0, a2i = 0;
        for (int m = 0; m < nframe; m++) {
            double zr = fr[m], zi = fi[m], c = wcos[m % NFILT], sn = wsin[m % NFILT];
            a0r += zr; a0i += zi;
            a1r += zr * c + zi * sn; a1i += zi * c - zr * sn; // z·e^{-iωm}
            a2r += zr * c - zi * sn; a2i += zi * c + zr * sn; // z·e^{+iωm}
            p0r[m + 1] = a0r; p0i[m + 1] = a0i; p1r[m + 1] = a1r; p1i[m + 1] = a1i; p2r[m + 1] = a2r; p2i[m + 1] = a2i;
        }
        double inv = 1.0 / sumw;
        for (int i = 0; i < nframe; i++) {
            int p = i + 1;
            int lo = Math.max(0, p - L), hi = Math.min(nframe - 1, p + L);
            double s0r = 0, s0i = 0, s1r = 0, s1i = 0, s2r = 0, s2i = 0;
            if (lo <= hi) {
                s0r = p0r[hi + 1] - p0r[lo]; s0i = p0i[hi + 1] - p0i[lo];
                s1r = p1r[hi + 1] - p1r[lo]; s1i = p1i[hi + 1] - p1i[lo];
                s2r = p2r[hi + 1] - p2r[lo]; s2i = p2i[hi + 1] - p2i[lo];
            }
            double c = wcos[p % NFILT], sn = wsin[p % NFILT];
            double e1r = s1r * c - s1i * sn, e1i = s1r * sn + s1i * c; // e^{iωp}·S1
            double e2r = s2r * c + s2i * sn, e2i = s2i * c - s2r * sn; // e^{-iωp}·S2
            fr[i] = (float) ((0.5 * s0r + 0.25 * (e1r + e2r)) * inv);
            fi[i] = (float) ((0.5 * s0i + 0.25 * (e1i + e2i)) * inv);
        }
        for (int i = nframe; i < fr.length; i++) { fr[i] = 0; fi[i] = 0; }
    }

    private float sqf(float[] dd0, float[] crefR, float[] crefI, float f0, float dt, int idt, boolean ldt, boolean commit) {
        final int nfft = NMAX, nframe = NZ;
        int nstart = (int) (dt * 12000) + 1 + idt;
        float[] dd = commit ? dd0 : dd0.clone();
        float[] fr = new float[nfft], fi = new float[nfft];
        for (int i = 1; i <= nframe; i++) {
            int j = nstart - 1 + i;
            if (j >= 1 && j <= NMAX) {
                float v = dd[j - 1];
                fr[i - 1] = v * crefR[i - 1];
                fi[i - 1] = -v * crefI[i - 1];
            }
        }
        if (SLOW_FILTER) {
            cfft(fr, fi, nfft, -1);
            for (int i = 0; i < nfft; i++) {
                float a = fr[i] * sfCwR[i] - fi[i] * sfCwI[i];
                float b = fr[i] * sfCwI[i] + fi[i] * sfCwR[i];
                fr[i] = a;
                fi[i] = b;
            }
            cfft(fr, fi, nfft, 1);
        } else cosFilter(fr, fi, nframe);
        for (int j = 1; j <= NFILT / 2 + 1; j++) {
            fr[j - 1] *= endcorr[j];
            fi[j - 1] *= endcorr[j];
        }
        for (int q = 0; q <= NFILT / 2; q++) {
            int idx = nframe - q; // cfilt(nframe:nframe-NFILT/2:-1) * endcorrection(1..)
            fr[idx - 1] *= endcorr[q + 1];
            fi[idx - 1] *= endcorr[q + 1];
        }
        float[] x = ldt ? new float[nfft + 2] : null;
        for (int i = 1; i <= nframe; i++) {
            int j = nstart + i - 1;
            if (j >= 1 && j <= NMAX) {
                float zr = fr[i - 1] * crefR[i - 1] - fi[i - 1] * crefI[i - 1];
                dd[j - 1] = dd[j - 1] - 2.0f * zr;
                if (ldt) x[i - 1] = dd[j - 1];
            }
        }
        float sqq = 0;
        if (ldt) {
            float[] re = new float[nfft / 2 + 1], im = new float[nfft / 2 + 1];
            rfft(x, nfft, re, im);
            float df = 12000.0f / nfft;
            int ia = (int) ((f0 - 1.5f * 6.25f) / df), ib = (int) ((f0 + 8.5f * 6.25f) / df);
            for (int i = ia; i <= ib; i++) sqq += re[i] * re[i] + im[i] * im[i];
        }
        return sqq;
    }

    // ------------------------------------------------------------------ ft8b: розшифровка кандидата

    static final int[] MCQ = {0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1, 0, 0};
    static final int[] MRRR = {0, 1, 1, 1, 1, 1, 1, 0, 1, 0, 0, 1, 0, 0, 1, 0, 0, 0, 1};
    static final int[] M73 = {0, 1, 1, 1, 1, 1, 1, 0, 1, 0, 0, 1, 0, 1, 0, 0, 0, 0, 1};
    static final int[] MRR73 = {0, 1, 1, 1, 1, 1, 1, 0, 0, 1, 1, 1, 0, 1, 0, 1, 0, 0, 1};
    static final int[] NAPPASSES = {2, 2, 2, 4, 4, 3};
    static final int[][] NAPTYPES = {{1, 2, 0, 0}, {2, 3, 0, 0}, {2, 3, 0, 0}, {3, 4, 5, 6}, {3, 4, 5, 6}, {3, 1, 2, 0}};

    int[] apsym = new int[59];

    /** Вихід ft8b. */
    static final class B {
        boolean ok;
        String msg;
        int[] itone, c77;
        float xdt, f1, xsnr, dmin;
        int iaptype, nharderrors;
        boolean dsDirty; // downsample cache invalidated
    }

    private final ThreadLocal<Msg77> msgTl = new ThreadLocal<Msg77>() {
        @Override
        protected Msg77 initialValue() {
            return new Msg77();
        }
    };

    /**
     * Когерентний прохід (14.11): півширина вікна опорної фази в символах; 0 — вимкнено.
     * FT8 — CPFSK з h=1, тож фаза на межах символів не залежить від переданих тонів; когерентний прийом дає
     * ≈1 дБ на слабких сигналах, якщо фаза стабільна ~1–2 с (тихий ефір, без сильного завмирання).
     */
    public int cohWin = 10;
    /** Сторож хибних: найбільша зважена відстань OSD-розв'язку когерентного проходу (на 2 наборах справжні ≤ 31,5, хибний — 41). */
    static final float COH_DMIN = 34f;

    /**
     * Когерентна метрика бітів (FT8 — CPFSK з h=1: фаза на межах символів не залежить від тонів, тож опорна фаза стала).
     * 1) залишкова частота й фаза — за 21 символом Костаса (пошук ±0,3 Гц); 2) опорна фаза кожного символу — сума
     * сусідніх (±w) відомих (Костас) і рішених (найсильніший тон) символів; 3) LLR тону ∝ Re(c·r*), біт — log-sum-exp.
     */
    void cohBmet(float[][] csR, float[][] csI, float[] bmet, int w) {
        final float TS = 0.16f;
        float bestA = -1, bd = 0;
        for (int q = -30; q <= 30; q++) {
            float d = q * 0.01f, zr = 0, zi = 0;
            for (int b = 0; b < 3; b++) for (int k = 1; k <= 7; k++) {
                int ks = k + 36 * b, t = ICOS7[k - 1];
                double a = -TWOPI * d * (ks - 1) * TS, c = Math.cos(a), sn = Math.sin(a);
                zr += (float) (csR[t][ks] * c - csI[t][ks] * sn);
                zi += (float) (csR[t][ks] * sn + csI[t][ks] * c);
            }
            float m = zr * zr + zi * zi;
            if (m > bestA) { bestA = m; bd = d; }
        }
        float[][] cr = new float[8][NN + 1], ci = new float[8][NN + 1];
        for (int k = 1; k <= NN; k++) {
            double a = -TWOPI * bd * (k - 1) * TS, c = Math.cos(a), sn = Math.sin(a);
            for (int t = 0; t < 8; t++) { cr[t][k] = (float) (csR[t][k] * c - csI[t][k] * sn); ci[t][k] = (float) (csR[t][k] * sn + csI[t][k] * c); }
        }
        int[] th = new int[NN + 1];
        for (int k = 1; k <= NN; k++) {
            if (k <= 7 || (k >= 37 && k <= 43) || k >= 73) th[k] = ICOS7[(k <= 7 ? k : k >= 73 ? k - 72 : k - 36) - 1];
            else { int bt = 0; float bm = -1; for (int t = 0; t < 8; t++) { float m = cr[t][k] * cr[t][k] + ci[t][k] * ci[t][k]; if (m > bm) { bm = m; bt = t; } } th[k] = bt; }
        }
        float[] pr = new float[NN + 2], pi = new float[NN + 2];
        for (int k = 1; k <= NN; k++) { pr[k] = pr[k - 1] + cr[th[k]][k]; pi[k] = pi[k - 1] + ci[th[k]][k]; }
        float[] rr = new float[NN + 1], ri = new float[NN + 1];
        double sumA = 0, sumN = 0; int nA = 0, nN = 0;
        for (int k = 1; k <= NN; k++) {
            int lo = Math.max(1, k - w), hi = Math.min(NN, k + w);
            float xr = pr[hi] - pr[lo - 1] - cr[th[k]][k], xi = pi[hi] - pi[lo - 1] - ci[th[k]][k];
            float n = (float) Math.sqrt(xr * xr + xi * xi) + 1e-12f;
            rr[k] = xr / n; ri[k] = xi / n;
            for (int t = 0; t < 8; t++) {
                float y = cr[t][k] * rr[k] + ci[t][k] * ri[k], z = ci[t][k] * rr[k] - cr[t][k] * ri[k];
                if (t == th[k]) { sumA += y; nA++; sumN += z * z; nN++; }
                else { sumN += y * y + z * z; nN += 2; }
            }
        }
        float A = (float) Math.max(1e-9, sumA / nA), s2 = (float) Math.max(1e-12, sumN / nN);
        float g = 2 * A / s2;
        float[] L = new float[8];
        for (int ihalf = 1; ihalf <= 2; ihalf++) {
            for (int k = 1; k <= 29; k++) {
                int ks = ihalf == 1 ? k + 7 : k + 43;
                for (int i = 0; i < 8; i++) { int t = GRAYMAP[i]; L[i] = g * (cr[t][ks] * rr[ks] + ci[t][ks] * ri[ks]); }
                float mx = L[0]; for (int i = 1; i < 8; i++) mx = Math.max(mx, L[i]);
                int i32 = 1 + (k - 1) * 3 + (ihalf - 1) * 87;
                for (int ib = 0; ib <= 2; ib++) {
                    int bit = 2 - ib;
                    double s1 = 0, s0 = 0;
                    for (int i = 0; i < 8; i++) { double e = Math.exp(L[i] - mx); if (((i >> bit) & 1) != 0) s1 += e; else s0 += e; }
                    if (i32 + ib <= 174) bmet[i32 + ib] = (float) (Math.log(s1 + 1e-30) - Math.log(s0 + 1e-30));
                }
            }
        }
    }

    B ft8b(float[] dd0, int nQSOProgress, int nfqso, int nftx, int ndepth, int nzhsym, boolean lapon, boolean lapcqonly,
           int napwid, boolean lsubtract, boolean nagain, float f1, float xdt, float xbase) {
        B out = new B();
        float fs2 = 12000.0f / NDOWN, dt2 = 1.0f / fs2;
        float delfbest = 0;
        int ibest = 0;
        float[] cdR = new float[3200], cdI = new float[3200];
        downsample(dd0, false, f1, cdR, cdI);
        int i0 = Math.round((xdt + 0.5f) * fs2);
        float smax = 0;
        float[] twr = new float[32], twi = new float[32];
        for (int idt = i0 - 10; idt <= i0 + 10; idt++) {
            float sync = sync8d(cdR, cdI, idt, twr, twi, false);
            if (sync > smax) { smax = sync; ibest = idt; }
        }
        smax = 0;
        for (int ifr = -5; ifr <= 5; ifr++) {
            float delf = ifr * 0.5f;
            float dphi = TWOPI * delf * dt2, phi = 0;
            for (int i = 0; i < 32; i++) {
                twr[i] = (float) Math.cos(phi);
                twi[i] = (float) Math.sin(phi);
                phi = (phi + dphi) % TWOPI;
            }
            float sync = sync8d(cdR, cdI, ibest, twr, twi, true);
            if (sync > smax) { smax = sync; delfbest = delf; }
        }
        twkfreq1(cdR, cdI, NP2, fs2, -delfbest);
        f1 = f1 + delfbest;
        downsample(dd0, false, f1, cdR, cdI);
        float[] ss = new float[10];
        for (int idt = -4; idt <= 4; idt++) ss[idt + 5] = sync8d(cdR, cdI, ibest + idt, twr, twi, false);
        int iloc = 1;
        for (int i = 1; i <= 9; i++) if (ss[i] > ss[iloc]) iloc = i;
        ibest = iloc - 5 + ibest;
        xdt = (ibest - 1) * dt2;
        float[][] csR = new float[8][NN + 1], csI = new float[8][NN + 1], s8 = new float[8][NN + 1];
        float[] symR = new float[32], symI = new float[32];
        for (int k = 1; k <= NN; k++) {
            int i1 = ibest + (k - 1) * 32;
            java.util.Arrays.fill(symR, 0);
            java.util.Arrays.fill(symI, 0);
            if (i1 >= 0 && i1 + 31 <= NP2 - 1) {
                System.arraycopy(cdR, i1, symR, 0, 32);
                System.arraycopy(cdI, i1, symI, 0, 32);
            }
            cfft(symR, symI, 32, -1);
            for (int t = 0; t < 8; t++) {
                csR[t][k] = symR[t] / 1e3f;
                csI[t][k] = symI[t] / 1e3f;
                s8[t][k] = (float) Math.hypot(symR[t], symI[t]);
            }
        }
        int nsync = 0;
        for (int k = 1; k <= 7; k++) {
            if (ICOS7[k - 1] == argmax8(s8, k)) nsync++;
            if (ICOS7[k - 1] == argmax8(s8, k + 36)) nsync++;
            if (ICOS7[k - 1] == argmax8(s8, k + 72)) nsync++;
        }
        if (nsync <= 6) return out;
        float[] bmeta = new float[175], bmetb = new float[175], bmetc = new float[175], bmetd = new float[175];
        float[] s2 = new float[512];
        for (int nsym = 1; nsym <= 3; nsym++) {
            int nt = 1 << (3 * nsym);
            for (int ihalf = 1; ihalf <= 2; ihalf++) {
                for (int k = 1; k <= 29; k += nsym) {
                    int ks = ihalf == 1 ? k + 7 : k + 43;
                    for (int i = 0; i < nt; i++) {
                        int i1 = i / 64, i2 = (i & 63) / 8, i3 = i & 7;
                        float r, im;
                        if (nsym == 1) {
                            r = csR[GRAYMAP[i3]][ks];
                            im = csI[GRAYMAP[i3]][ks];
                        } else if (nsym == 2) {
                            r = csR[GRAYMAP[i2]][ks] + csR[GRAYMAP[i3]][ks + 1];
                            im = csI[GRAYMAP[i2]][ks] + csI[GRAYMAP[i3]][ks + 1];
                        } else {
                            r = csR[GRAYMAP[i1]][ks] + csR[GRAYMAP[i2]][ks + 1] + csR[GRAYMAP[i3]][ks + 2];
                            im = csI[GRAYMAP[i1]][ks] + csI[GRAYMAP[i2]][ks + 1] + csI[GRAYMAP[i3]][ks + 2];
                        }
                        s2[i] = (float) Math.hypot(r, im);
                    }
                    int i32 = 1 + (k - 1) * 3 + (ihalf - 1) * 87;
                    int ibmax = nsym == 1 ? 2 : nsym == 2 ? 5 : 8;
                    for (int ib = 0; ib <= ibmax; ib++) {
                        int bit = ibmax - ib;
                        float m1 = -Float.MAX_VALUE, m0 = -Float.MAX_VALUE;
                        for (int i = 0; i < nt; i++) {
                            if (((i >> bit) & 1) != 0) { if (s2[i] > m1) m1 = s2[i]; }
                            else if (s2[i] > m0) m0 = s2[i];
                        }
                        float bm = m1 - m0;
                        if (i32 + ib > 174) continue;
                        if (nsym == 1) {
                            bmeta[i32 + ib] = bm;
                            float den = Math.max(m1, m0);
                            bmetd[i32 + ib] = den > 0 ? bm / den : 0;
                        } else if (nsym == 2) bmetb[i32 + ib] = bm;
                        else bmetc[i32 + ib] = bm;
                    }
                }
            }
        }
        float[] bmete = cohWin > 0 ? new float[175] : null;
        if (bmete != null) { cohBmet(csR, csI, bmete, cohWin); normalizebmet(bmete); }
        normalizebmet(bmeta);
        normalizebmet(bmetb);
        normalizebmet(bmetc);
        normalizebmet(bmetd);
        float scalefac = 2.83f;
        float[] llra = new float[175], llrb = new float[175], llrc = new float[175], llrd = new float[175];
        float apmag = 0;
        for (int i = 1; i <= 174; i++) {
            llra[i] = scalefac * bmeta[i];
            llrb[i] = scalefac * bmetb[i];
            llrc[i] = scalefac * bmetc[i];
            llrd[i] = scalefac * bmetd[i];
            apmag = Math.max(apmag, Math.abs(llra[i]));
        }
        apmag *= 1.01f;
        // 14.11: 5-й прохід — когерентна метрика (cohBmet), після чотирьох звичайних і перед AP
        int nreg = bmete != null ? 5 : 4;
        int npasses;
        if (lapon) npasses = lapcqonly ? nreg + 1 : nreg + NAPPASSES[nQSOProgress];
        else npasses = nreg;
        if (nzhsym < 50) npasses = nreg;
        for (int ipass = 1; ipass <= npasses; ipass++) {
            float[] llrz;
            if (ipass == 5 && nreg == 5) { llrz = new float[175]; for (int i = 1; i <= 174; i++) llrz[i] = scalefac * bmete[i]; }
            else llrz = (ipass == 2 ? llrb : ipass == 3 ? llrc : ipass == 4 ? llrd : llra).clone();
            byte[] apmask = new byte[175];
            int iaptype = 0;
            if (ipass > nreg) {
                llrz = llra.clone();
                iaptype = lapcqonly ? 1 : NAPTYPES[nQSOProgress][ipass - nreg - 1];
                if (iaptype >= 3 && (Math.abs(f1 - nfqso) > napwid && Math.abs(f1 - nftx) > napwid)) continue;
                if (iaptype >= 2 && apsym[1] > 1) continue;
                if (iaptype >= 3 && apsym[30] > 1) continue;
                if (iaptype == 1) {
                    for (int i = 1; i <= 29; i++) { apmask[i] = 1; llrz[i] = apmag * (2 * MCQ[i - 1] - 1); }
                    apmask[75] = apmask[76] = apmask[77] = 1;
                    llrz[75] = -apmag;
                    llrz[76] = -apmag;
                    llrz[77] = apmag;
                }
                if (iaptype == 2) {
                    for (int i = 1; i <= 29; i++) { apmask[i] = 1; llrz[i] = apmag * apsym[i]; }
                    apmask[75] = apmask[76] = apmask[77] = 1;
                    llrz[75] = -apmag;
                    llrz[76] = -apmag;
                    llrz[77] = apmag;
                }
                if (iaptype == 3) {
                    for (int i = 1; i <= 58; i++) { apmask[i] = 1; llrz[i] = apmag * apsym[i]; }
                    apmask[75] = apmask[76] = apmask[77] = 1;
                    llrz[75] = -apmag;
                    llrz[76] = -apmag;
                    llrz[77] = apmag;
                }
                if (iaptype == 4 || iaptype == 5 || iaptype == 6) {
                    for (int i = 1; i <= 77; i++) apmask[i] = 1;
                    for (int i = 1; i <= 58; i++) llrz[i] = apmag * apsym[i];
                    int[] tail = iaptype == 4 ? MRRR : iaptype == 5 ? M73 : MRR73;
                    for (int i = 0; i < 19; i++) llrz[59 + i] = apmag * (2 * tail[i] - 1);
                }
            }
            int maxosd = 2, norder = 2;
            if (ndepth == 1) maxosd = -1;
            if (ndepth == 2) maxosd = 0;
            if (ndepth == 3 && (Math.abs(nfqso - f1) <= napwid || Math.abs(nftx - f1) <= napwid)) maxosd = 2;
            LdpcOut d = decode174_91(llrz, 91, maxosd, norder, apmask);
            if (d.nharderror < 0 || d.nharderror > 36) continue;
            if (ipass == 5 && nreg == 5 && d.ntype == 2 && d.dmin > COH_DMIN) continue; // сторож хибних для когерентного OSD
            boolean allZero = true;
            for (int i = 1; i <= 174; i++) if (d.cw[i] != 0) { allZero = false; break; }
            if (allZero) continue;
            int[] c77 = new int[77];
            byte[] m77 = new byte[78];
            for (int i = 0; i < 77; i++) { c77[i] = d.message91[i + 1]; m77[i + 1] = d.message91[i + 1]; }
            int n3 = c77[71] * 4 + c77[72] * 2 + c77[73], i3 = c77[74] * 4 + c77[75] * 2 + c77[76];
            if (i3 > 5 || (i3 == 0 && n3 > 6)) continue;
            if (i3 == 0 && n3 == 2) continue;
            Msg77 tm = msgTl.get();
            tm.setMyCall(mycall);
            tm.setDxCall(hiscall);
            String text = tm.unpack77(c77, 1);
            if (text == null) continue;
            if (osdCheck && d.ntype == 2 && !tm.osdPlausible(c77)) continue; // 18.11: OSD із неможливим позивним — хибне
            int[] itone = tonesFrom77(m77);
            out.c77 = c77;
            float xsig = 0, xnoi = 0;
            for (int i = 1; i <= 79; i++) {
                xsig += s8[itone[i]][i] * s8[itone[i]][i];
                int ios = (itone[i] + 4) % 7;
                xnoi += s8[ios][i] * s8[ios][i];
            }
            float xsnr = 0.001f, xsnr2 = 0.001f;
            float arg = xsig / xnoi - 1.0f;
            if (arg > 0.1f) xsnr = arg;
            arg = xsig / xbase / 3.0e6f - 1.0f;
            if (arg > 0.1f) xsnr2 = arg;
            xsnr = (float) (10.0 * Math.log10(xsnr)) - 27.0f;
            xsnr2 = (float) (10.0 * Math.log10(xsnr2)) - 27.0f;
            if (!nagain) xsnr = xsnr2;
            if (nsync <= 10 && xsnr < -24.0f) return out;
            if (xsnr < -24.0f) xsnr = -24.0f;
            out.ok = true;
            out.msg = text;
            out.itone = itone;
            out.xdt = xdt;
            out.f1 = f1;
            out.xsnr = xsnr;
            out.iaptype = iaptype;
            out.nharderrors = d.nharderror;
            out.dmin = d.dmin;
            return out;
        }
        return out;
    }

    private static int argmax8(float[][] s8, int k) {
        int b = 0;
        for (int t = 1; t < 8; t++) if (s8[t][k] > s8[b][k]) b = t;
        return b;
    }

    static void normalizebmet(float[] b) {
        float s = 0, s2 = 0;
        for (int i = 1; i <= 174; i++) { s += b[i]; s2 += b[i] * b[i]; }
        float av = s / 174f, av2 = s2 / 174f, var = av2 - av * av;
        float sig = var > 0 ? (float) Math.sqrt(var) : (float) Math.sqrt(av2);
        for (int i = 1; i <= 174; i++) b[i] /= sig;
    }

    // ------------------------------------------------------------------ AP-символи

    void ft8apset() {
        java.util.Arrays.fill(apsym, 0);
        apsym[1] = 99;
        apsym[30] = 99;
        String my = mycall == null ? "" : mycall.trim().toUpperCase();
        if (my.length() < 3) return;
        String his = hiscall == null ? "" : hiscall.trim().toUpperCase();
        boolean nohis = his.length() < 3;
        if (nohis) his = "KA1ABC";
        else msg.saveHashCall(his);
        String m = my + " " + his + " RRR";
        if (!Msg77.stdcall(my)) m = "<" + my + "> " + his + " RRR";
        int[] i3 = new int[1];
        int[] c77 = msg.pack77std(m, i3);
        if (c77 == null || i3[0] != 1) return;
        msg.setMyCall(mycall);
        msg.setDxCall(hiscall);
        String chk = msg.unpack77(c77, 1);
        if (chk == null || !chk.equals(m)) return;
        for (int i = 1; i <= 58; i++) apsym[i] = 2 * c77[i - 1] - 1;
        if (nohis) apsym[30] = 99;
    }

    // ------------------------------------------------------------------ головний цикл (ft8_decode)

    private static final int MAX_EARLY = 100;

    /**
     * Розшифрувати один 15-секундний цикл. iwave — 180000 відліків int16 (12 кГц), коротший — доповнюється нулями.
     * Повторює послідовність WSJT-X для готового запису: ранній прохід (41), віднімання (47), повний прохід (50).
     */
    public ArrayList<Decode> decodeCycle(short[] iwave) {
        float[] wave = new float[NMAX];
        for (int i = 0; i < Math.min(NMAX, iwave.length); i++) wave[i] = iwave[i];
        return decode(wave);
    }

    /** Те саме для дійсних відліків (будь-якого масштабу, напр. -1..1). */
    public ArrayList<Decode> decodeCycle(float[] x, float scale) {
        float[] wave = new float[NMAX];
        for (int i = 0; i < Math.min(NMAX, x.length); i++) wave[i] = x[i] * scale;
        return decode(wave);
    }

    /** Сторож хибних OSD: відкидати розшифровки OSD з неможливими позивними / телеметрією (Msg77.osdPlausible). */
    public boolean osdCheck = true;
    /** Режекція постійних несучих (13.11): «палиці» на водоспаді (гармоніки БЖ, генератори, плата) вирізаються до розшифровки. */
    public boolean notcher = true;
    /** Скільки несучих вирізано в останньому циклі (для звіту). */
    public volatile int notched;
    /** Поріг піку несучої відносно медіани ±25 Гц. */
    public float notchK = 300f;

    /**
     * Довге FFT усього циклу (192000 точок, 0,0625 Гц): постійна несуча — дуже вузький пік (енергія в 1–3 бінах),
     * а FT8-сигнал за 12,6 с розмазаний на ≥ 6 Гц (тони по 0,16 с) і такого піку не дає. Пік, у якому ≥ 60 % енергії
     * смуги ±0,5 Гц і який у 300+ разів вищий за медіану ±25 Гц, вирізається (±0,25 Гц з плавними краями), далі — назад у час.
     */
    void notch(float[] x) {
        final int N = 192000, H = N / 2;
        float[] buf = new float[N], re = new float[H + 1], im = new float[H + 1];
        System.arraycopy(x, 0, buf, 0, Math.min(NMAX, x.length));
        rfft(buf, N, re, im);
        float[] p = new float[H + 1];
        for (int i = 0; i <= H; i++) p[i] = re[i] * re[i] + im[i] * im[i];
        final float df = 12000f / N;
        int lo = Math.round(100 / df), hi = Math.min(H - 500, Math.round(4100 / df));
        int W = Math.round(25 / df), HALF = Math.round(0.5f / df), CUT = Math.max(2, Math.round(0.25f / df));
        float[] tmp = new float[2 * W + 1];
        int cnt = 0;
        boolean[] cut = new boolean[H + 1];
        for (int i = lo; i <= hi; i++) {
            if (p[i] < p[i - 1] || p[i] < p[i + 1]) continue;
            float near = 0, core3 = p[i - 1] + p[i] + p[i + 1];
            for (int k = i - HALF; k <= i + HALF; k++) near += p[k];
            if (core3 < 0.6f * near) continue;
            int n = 0;
            for (int k = i - W; k <= i + W; k += 7) tmp[n++] = p[k];
            java.util.Arrays.sort(tmp, 0, n);
            float med = tmp[n / 2];
            if (med <= 0 || p[i] < notchK * med) continue;
            for (int k = i - CUT; k <= i + CUT; k++) cut[k] = true;
            cnt++;
        }
        notched = cnt;
        if (cnt == 0) return;
        for (int i = 0; i <= H; i++) if (cut[i]) { re[i] = 0; im[i] = 0; }
        // назад у час: повний комплексний спектр (ермітова симетрія) → зворотне FFT
        float[] cr = new float[N], ci = new float[N];
        for (int i = 0; i <= H; i++) { cr[i] = re[i]; ci[i] = im[i]; }
        for (int i = 1; i < H; i++) { cr[N - i] = re[i]; ci[N - i] = -im[i]; }
        cfft(cr, ci, N, 1);
        float sc = 1f / N;
        for (int i = 0; i < Math.min(NMAX, x.length); i++) x[i] = cr[i] * sc;
    }

    /** Подавлювач імпульсних завад (13.11): клацання генераторів/інверторів/реле обнуляються до розшифровки. */
    public boolean blanker = true;
    /** Поріг: відлік вважається імпульсом, якщо |x| більше за blankK × середньоквадратичне сусідньої ділянки (без імпульсів). */
    public float blankK = 7f;
    /** Скільки відліків обнулено в останньому циклі (для звіту). */
    public volatile int blanked;

    /**
     * Бланкер: рівень — медіана |x| по блоках 50 мс (стійка до імпульсів), оцінка СКВ = 1,4826·медіана.
     * Відлік, що перевищує поріг, і ±2 мс навколо — у нуль. FT8-сигнали вузькі й тихі відносно суми, тож поріг 7σ
     * їх не зачіпає навіть при гучній станції (пік суми синусоїд ~ √2·A); імпульси клацань — у 20–80 разів вищі за шум.
     */
    void blank(float[] x) { blanked = blankAll(x, blankK); }

    /** Те саме для будь-якого запису 12 кГц (FT8, FT4); повертає кількість обнулених відліків. */
    static int blankAll(float[] x, float blankK) {
        final int B = 600, PAD = 24;
        int nb = x.length / B;
        float[] lev = new float[nb];
        float[] tmp = new float[B];
        for (int b = 0; b < nb; b++) {
            for (int i = 0; i < B; i++) tmp[i] = Math.abs(x[b * B + i]);
            java.util.Arrays.sort(tmp);
            lev[b] = 1.4826f * tmp[B / 2];
        }
        // рівень ділянки — медіана сусідніх блоків (±5), щоб тиха пауза не давала хибних спрацювань
        float[] ref = new float[nb];
        float[] w = new float[11];
        for (int b = 0; b < nb; b++) {
            int n = 0;
            for (int k = Math.max(0, b - 5); k <= Math.min(nb - 1, b + 5); k++) w[n++] = lev[k];
            java.util.Arrays.sort(w, 0, n);
            ref[b] = w[n / 2];
        }
        int cnt = 0, until = -1;
        for (int i = 0; i < x.length; i++) {
            int b = Math.min(nb - 1, i / B);
            float thr = blankK * Math.max(ref[b], 1e-3f);
            if (Math.abs(x[i]) > thr) {
                for (int j = Math.max(0, i - PAD); j < i; j++) if (x[j] != 0) { x[j] = 0; cnt++; }
                until = i + PAD;
            }
            if (i <= until) { if (x[i] != 0) cnt++; x[i] = 0; }
        }
        return cnt;
    }

    /** Час (System.currentTimeMillis), після якого нові проходи й кандидати пропускаються; 0 — без обмеження. */
    public volatile long deadline = 0;

    /** Викликається після раннього проходу — щоб показати перші розшифровки, не чекаючи глибоких. */
    public interface Early {
        void early(ArrayList<Decode> decodes);
    }

    public Early onEarly;

    private boolean late() {
        return deadline > 0 && System.currentTimeMillis() > deadline;
    }

    private synchronized ArrayList<Decode> decode(float[] wave) {
        ArrayList<Decode> out = new ArrayList<Decode>();
        if (blanker) blank(wave);
        if (notcher) notch(wave);
        ft8apset();
        ArrayList<String> all = new ArrayList<String>();
        ArrayList<int[]> itoneSave = new ArrayList<int[]>();
        ArrayList<float[]> ftSave = new ArrayList<float[]>();
        // ---- прохід 41: ранні розшифровки на повному записі, syncmin 2.0
        float[] dd = wave.clone();
        runPasses(dd, 41, 2.0f, all, itoneSave, ftSave, out);
        int ndecEarly = all.size();
        if (onEarly != null) onEarly.early(new ArrayList<Decode>(out));
        // ---- прохід 47: віднімання ранніх розшифровок з уточненням dt
        float[] dd1;
        boolean[] lsub = new boolean[MAX_EARLY];
        dd = wave.clone();
        // В18 (20.11): віднімання — 3–4 FFT на декод; після дедлайну не віднімати (прохід 50 і a7 однаково пропускаються)
        if (ndecEarly >= 1 && !late()) {
            for (int i = 0; i < Math.min(ndecEarly, MAX_EARLY); i++) {
                if (late()) break;
                float[] ft = ftSave.get(i);
                if (ft[1] - 0.5f < 0.396f) {
                    subtractft8(dd, itoneSave.get(i), ft[0], ft[1], ndepth > 2);
                    lsub[i] = true;
                }
            }
        }
        dd1 = dd.clone();
        // ---- прохід 50: повний, syncmin 1.3 (ndepth<=2 — 1.6)
        dd = wave.clone();
        if (ndecEarly >= 1 && !late()) {
            int n = 47 * 3456;
            System.arraycopy(dd1, 0, dd, 0, n);
            for (int i = 0; i < Math.min(ndecEarly, MAX_EARLY); i++) {
                if (late()) break;
                if (lsub[i]) continue;
                float[] ft = ftSave.get(i);
                subtractft8(dd, itoneSave.get(i), ft[0], ft[1], true);
            }
        }
        runPasses(dd, 50, ndepth <= 2 ? 1.6f : 1.3f, all, itoneSave, ftSave, out);
        if (a7On && a7prev != null && !a7prev.isEmpty() && !late()) {
            try {
                runA7(dd, all, out);
            } catch (Throwable ignored) {
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ a7: прийом за попередніми циклами

    /** Повідомлення з циклу 30 с тому (та сама послідовність): текст, частота, dt (як у Decode). */
    public static final class A7 {
        public String text;
        public float f, dt;

        public A7(String text, float f, float dt) {
            this.text = text;
            this.f = f;
            this.dt = dt;
        }
    }

    /** Станції циклу 30 с тому; null або порожньо — a7 не працює. */
    public ArrayList<A7> a7prev;
    public boolean a7On = true;
    /** Пороги прийняття (калібровано на записах 07.11): нормована відстань і запас до другого кандидата. */
    public float a7MaxDist = 0.25f, a7MinGap = 1.25f, a7MaxDistCq = 0.20f;
    /** Для тестів: відстань найкращого і другого кандидата останнього a7. */
    public float a7LastD1, a7LastD2;

    /**
     * Як ft8_a7d у WSJT-X 2.6+: станція, яку чули 30 с тому, найімовірніше передає наступний крок QSO з тими самими
     * позивними. На залишку після всіх розшифровок і віднімань перевіряємо на її частоті й dt усі ймовірні
     * повідомлення (локатор, RRR, RR73, 73, рапорти −30…+30 з R і без) і приймаємо найкраще, якщо воно
     * однозначне (відстань м'яких бітів мала і набагато менша за другого кандидата).
     */
    private void runA7(float[] dd, ArrayList<String> all, ArrayList<Decode> out) {
        java.util.HashSet<String> senders = new java.util.HashSet<String>();
        for (String t : all) {
            String[] w = t.trim().split("\\s+");
            if (w.length >= 2) senders.add(w[0].equals("CQ") ? cqSender(w) : w[1]);
        }
        spectrum(dd);
        for (A7 p : a7prev) {
            if (late()) break;
            if (p == null || p.text == null) continue;
            String[] w = p.text.trim().split("\\s+");
            if (w.length < 2) continue;
            ArrayList<String> cands = new ArrayList<String>();
            String sender;
            if (w[0].equals("CQ")) {
                sender = cqSender(w);
                cands.add(p.text.trim());
            } else {
                if (w[0].contains("...") || w[1].contains("...")) continue;
                sender = w[1];
                String base = w[0] + " " + w[1];
                if (w.length >= 3 && isGridTok(w[2])) cands.add(base + " " + w[2]);
                cands.add(base);
                cands.add(base + " RRR");
                cands.add(base + " RR73");
                cands.add(base + " 73");
                for (int r = -30; r <= 30; r++) {
                    String rs = (r >= 0 ? "+" : "-") + (Math.abs(r) < 10 ? "0" : "") + Math.abs(r);
                    cands.add(base + " " + rs);
                    cands.add(base + " R" + rs);
                }
            }
            if (senders.contains(sender)) continue; // цю станцію вже розшифровано звичайним шляхом
            Decode d = a7One(dd, p, cands);
            if (d == null || all.contains(d.text)) continue;
            all.add(d.text);
            out.add(d);
            senders.add(sender);
            subtractft8(dd, d.itone, d.freq, d.dt + 0.5f, false);
        }
    }

    /** Д9 (21.11): відправник CQ — останній позивний перед локатором: «CQ DX K1ABC FN42» → K1ABC (було «DX» → a7 пропускав інші «CQ DX»).
     *  a7CqFix=false — стара поведінка (для заміру). */
    public boolean a7CqFix = true;
    String cqSender(String[] w) {
        int n = w.length;
        if (!a7CqFix) return n >= 3 && !isGridTok(w[n - 1]) ? w[n - 1] : w[1];
        return n >= 3 && isGridTok(w[n - 1]) ? w[n - 2] : w[n - 1];
    }

    private static boolean isGridTok(String t) {
        return t != null && t.length() == 4 && t.charAt(0) >= 'A' && t.charAt(0) <= 'R' && t.charAt(1) >= 'A' && t.charAt(1) <= 'R'
                && Character.isDigit(t.charAt(2)) && Character.isDigit(t.charAt(3)) && !t.equals("RR73");
    }

    private Decode a7One(float[] dd0, A7 p, ArrayList<String> cands) {
        float fs2 = 12000.0f / NDOWN, dt2 = 1.0f / fs2;
        float f1 = p.f, xdt = p.dt;
        float[] cdR = new float[3200], cdI = new float[3200];
        downsample(dd0, false, f1, cdR, cdI);
        int i0 = Math.round((xdt + 0.5f) * fs2), ibest = i0;
        float smax = 0;
        float[] twr = new float[32], twi = new float[32];
        for (int idt = i0 - 10; idt <= i0 + 10; idt++) {
            float sync = sync8d(cdR, cdI, idt, twr, twi, false);
            if (sync > smax) { smax = sync; ibest = idt; }
        }
        float delfbest = 0;
        smax = 0;
        for (int ifr = -5; ifr <= 5; ifr++) {
            float delf = ifr * 0.5f;
            float dphi = TWOPI * delf * dt2, phi = 0;
            for (int i = 0; i < 32; i++) {
                twr[i] = (float) Math.cos(phi);
                twi[i] = (float) Math.sin(phi);
                phi = (phi + dphi) % TWOPI;
            }
            float sync = sync8d(cdR, cdI, ibest, twr, twi, true);
            if (sync > smax) { smax = sync; delfbest = delf; }
        }
        f1 = f1 + delfbest;
        downsample(dd0, false, f1, cdR, cdI);
        float[] ss = new float[10];
        for (int idt = -4; idt <= 4; idt++) ss[idt + 5] = sync8d(cdR, cdI, ibest + idt, twr, twi, false);
        int iloc = 1;
        for (int i = 1; i <= 9; i++) if (ss[i] > ss[iloc]) iloc = i;
        ibest = iloc - 5 + ibest;
        xdt = (ibest - 1) * dt2;
        float[][] csR = new float[8][NN + 1], csI = new float[8][NN + 1], s8 = new float[8][NN + 1];
        float[] symR = new float[32], symI = new float[32];
        for (int k = 1; k <= NN; k++) {
            int i1 = ibest + (k - 1) * 32;
            java.util.Arrays.fill(symR, 0);
            java.util.Arrays.fill(symI, 0);
            if (i1 >= 0 && i1 + 31 <= NP2 - 1) {
                System.arraycopy(cdR, i1, symR, 0, 32);
                System.arraycopy(cdI, i1, symI, 0, 32);
            }
            cfft(symR, symI, 32, -1);
            for (int t = 0; t < 8; t++) {
                csR[t][k] = symR[t] / 1e3f;
                csI[t][k] = symI[t] / 1e3f;
                s8[t][k] = (float) Math.hypot(symR[t], symI[t]);
            }
        }
        // м'які біти (одиночні символи, як llra у ft8b)
        float[] bmeta = new float[175];
        for (int ihalf = 1; ihalf <= 2; ihalf++) {
            for (int k = 1; k <= 29; k++) {
                int ks = ihalf == 1 ? k + 7 : k + 43;
                float[] s2 = new float[8];
                for (int i = 0; i < 8; i++) s2[i] = (float) Math.hypot(csR[GRAYMAP[i]][ks], csI[GRAYMAP[i]][ks]);
                int i32 = 1 + (k - 1) * 3 + (ihalf - 1) * 87;
                for (int ib = 0; ib <= 2; ib++) {
                    int bit = 2 - ib;
                    float m1 = -Float.MAX_VALUE, m0 = -Float.MAX_VALUE;
                    for (int i = 0; i < 8; i++) {
                        if (((i >> bit) & 1) != 0) { if (s2[i] > m1) m1 = s2[i]; }
                        else if (s2[i] > m0) m0 = s2[i];
                    }
                    if (i32 + ib <= 174) bmeta[i32 + ib] = m1 - m0;
                }
            }
        }
        normalizebmet(bmeta);
        float tot = 0;
        for (int i = 1; i <= 174; i++) tot += Math.abs(bmeta[i]);
        if (tot <= 0) return null;
        float d1 = Float.MAX_VALUE, d2 = Float.MAX_VALUE;
        int[] best77 = null;
        byte[] bestM = null;
        Msg77 pk = msgTl.get();
        for (String c : cands) {
            int[] c77 = pk.pack77std(c, new int[2]);
            if (c77 == null) continue;
            int base = c77.length >= 78 ? 1 : 0;
            byte[] m77 = new byte[78];
            for (int i = 1; i <= 77; i++) m77[i] = (byte) c77[i - 1 + base];
            byte[] cw = encode174_91(m77);
            float dist = 0;
            for (int i = 1; i <= 174; i++) {
                boolean one = cw[i] != 0;
                if ((bmeta[i] > 0) != one) dist += Math.abs(bmeta[i]);
            }
            if (dist < d1) {
                d2 = d1;
                d1 = dist;
                bestM = m77;
                best77 = new int[77];
                for (int i = 0; i < 77; i++) best77[i] = m77[i + 1];
            } else if (dist < d2) d2 = dist;
        }
        if (bestM == null) return null;
        float n1 = d1 / tot, n2 = d2 / tot;
        a7LastD1 = n1;
        a7LastD2 = n2;
        // CQ — лише один кандидат, порівнювати нема з чим: суворіший поріг
        if (n1 > (cands.size() == 1 ? a7MaxDistCq : a7MaxDist) || (d2 < Float.MAX_VALUE && d2 < a7MinGap * Math.max(d1, 1e-6f))) return null;
        int[] itone = tonesFrom77(bestM);
        // синхросимволи мають бути хоч трохи на місці — захист від прийому «з шуму»
        int nsync = 0;
        for (int k = 1; k <= 7; k++) {
            if (ICOS7[k - 1] == argmax8(s8, k)) nsync++;
            if (ICOS7[k - 1] == argmax8(s8, k + 36)) nsync++;
            if (ICOS7[k - 1] == argmax8(s8, k + 72)) nsync++;
        }
        if (nsync < 4) return null;
        msg.setMyCall(mycall);
        msg.setDxCall(hiscall);
        String text = msg.unpack77(best77, 1);
        if (text == null) return null;
        float xsig = 0, xnoi = 0;
        for (int i = 1; i <= 79; i++) {
            xsig += s8[itone[i]][i] * s8[itone[i]][i];
            int ios = (itone[i] + 4) % 7;
            xnoi += s8[ios][i] * s8[ios][i];
        }
        float arg = xsig / Math.max(xnoi, 1e-9f) - 1.0f;
        float xsnr = arg > 0.1f ? (float) (10.0 * Math.log10(arg)) - 27.0f : -24.0f;
        Decode d = new Decode();
        d.text = text;
        d.snr = Math.round(Math.max(-28f, xsnr));
        d.dt = xdt - 0.5f;
        d.freq = f1;
        d.apType = 7;
        d.sync = n1; // для a7: нормована відстань (довідково)
        d.itone = itone;
        d.fields = msg.last;
        return d;
    }

    private void runPasses(float[] dd, int nzhsym, float syncmin, ArrayList<String> all, ArrayList<int[]> itoneSave,
                           ArrayList<float[]> ftSave, ArrayList<Decode> out) {
        int npass = ndepth == 1 ? 2 : 3;
        int n2 = 0;
        for (int ipass = 1; ipass <= npass; ipass++) {
            if (late()) break;
            int ndeep = ndepth;
            if (ipass == 1) {
                if (ndepth == 3) ndeep = 2;
            } else if (ipass == 2) {
                n2 = all.size();
                if (all.size() == 0) continue;
            } else {
                if (all.size() - n2 == 0) continue;
            }
            if (nzhsym == 41) syncmin = 2.0f;
            else syncmin = ndepth <= 2 ? 1.6f : 1.3f;
            final float[][] cand = sync8(dd, nfa, nfb, syncmin, nfqso, 600);
            spectrum(dd); // newdat=.true. на початку проходу; далі в проході спектр не змінюється
            final int nc = cand[0].length;
            final B[] res = new B[nc];
            final float[] fdd = dd;
            final int fndeep = ndeep, fnz = nzhsym;
            // Кандидати в межах проходу незалежні (ft8b читає лише кешований спектр), тому декодуємо паралельно,
            // а віднімання і розпакування тексту (таблиці хешів) — послідовно в порядку кандидатів, як у WSJT-X.
            parallel(nc, new IntTask() {
                public void run(int ic) {
                    if (late()) return;
                    float f1 = cand[0][ic], xdt = cand[1][ic];
                    int bi = Math.max(1, Math.min(NH1, Math.round(f1 / 3.125f)));
                    float xbase = (float) Math.pow(10.0, 0.1 * (sbase[bi] - 40.0));
                    res[ic] = ft8b(fdd, nQSOProgress, nfqso, nftx, fndeep, fnz, apOn, apCqOnly, napwid, false, false, f1, xdt, xbase);
                }
            });
            for (int ic = 0; ic < nc; ic++) {
                B b = res[ic];
                if (b == null || !b.ok) continue;
                subtractft8(dd, b.itone, b.f1, b.xdt, false);
                msg.setMyCall(mycall);
                msg.setDxCall(hiscall);
                String text = msg.unpack77(b.c77, 1);
                if (text == null) continue;
                b.msg = text;
                int nsnr = Math.round(b.xsnr);
                float xdtOut = b.xdt - 0.5f;
                if (all.contains(b.msg)) continue;
                all.add(b.msg);
                itoneSave.add(b.itone);
                ftSave.add(new float[]{b.f1, b.xdt});
                Decode d = new Decode();
                d.text = b.msg;
                d.snr = nsnr;
                d.dt = xdtOut;
                d.freq = b.f1;
                d.sync = cand[2][ic];
                d.apType = b.iaptype;
                d.hardErrors = b.nharderrors;
                d.itone = b.itone;
                d.fields = msg.last;
                out.add(d);
            }
        }
    }

    // ------------------------------------------------------------------ потоки

    /** Кількість потоків декодування (0 — за кількістю ядер). */
    public int threads = 0;
    private java.util.concurrent.ExecutorService pool;
    private int poolSize;

    interface IntTask {
        void run(int i);
    }

    private void parallel(final int n, final IntTask t) {
        int nt = threads > 0 ? threads : Runtime.getRuntime().availableProcessors();
        nt = Math.max(1, Math.min(nt, 8));
        if (nt == 1 || n < 4) {
            for (int i = 0; i < n; i++) t.run(i);
            return;
        }
        if (pool == null || poolSize != nt) {
            if (pool != null) pool.shutdown();
            poolSize = nt;
            // 8.11: потоки без роботи 60 с завершуються (пул FT4 не висить, поки працюєте у FT8, і навпаки)
            java.util.concurrent.ThreadPoolExecutor tpe = new java.util.concurrent.ThreadPoolExecutor(nt, nt, 60, java.util.concurrent.TimeUnit.SECONDS,
                    new java.util.concurrent.LinkedBlockingQueue<Runnable>(), new java.util.concurrent.ThreadFactory() {
                public Thread newThread(Runnable r) {
                    Thread th = new Thread(r, "ft8ua-dec");
                    th.setDaemon(true);
                    return th;
                }
            });
            tpe.allowCoreThreadTimeOut(true);
            pool = tpe;
        }
        final java.util.concurrent.atomic.AtomicInteger next = new java.util.concurrent.atomic.AtomicInteger();
        ArrayList<java.util.concurrent.Future<?>> fs = new ArrayList<java.util.concurrent.Future<?>>();
        for (int w = 0; w < nt; w++) {
            fs.add(pool.submit(new Runnable() {
                public void run() {
                    int i;
                    while ((i = next.getAndIncrement()) < n) t.run(i);
                }
            }));
        }
        for (java.util.concurrent.Future<?> f : fs) {
            try {
                f.get();
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        }
    }

    /** Звільнити потоки декодера. */
    public void close() {
        if (pool != null) pool.shutdown();
        pool = null;
    }

    // ------------------------------------------------------------------ FFT

    /** Ітеративне FFT Стокгема, основи 4/2/3/5; таблиці кореневих множників у double, обчислення в double. */
    static final class Fft {
        final int n;
        final double[] cos, sin;
        final int[] radix;
        double[] ar, ai, br, bi;

        Fft(int n) {
            this.n = n;
            cos = new double[n];
            sin = new double[n];
            for (int i = 0; i < n; i++) {
                cos[i] = Math.cos(2 * Math.PI * i / n);
                sin[i] = Math.sin(2 * Math.PI * i / n);
            }
            ArrayList<Integer> f = new ArrayList<Integer>();
            int m = n;
            while (m % 4 == 0) { f.add(4); m /= 4; }
            while (m % 2 == 0) { f.add(2); m /= 2; }
            while (m % 3 == 0) { f.add(3); m /= 3; }
            while (m % 5 == 0) { f.add(5); m /= 5; }
            if (m != 1) throw new IllegalArgumentException("FFT size " + n);
            radix = new int[f.size()];
            for (int i = 0; i < radix.length; i++) radix[i] = f.get(i);
            ar = new double[n]; ai = new double[n]; br = new double[n]; bi = new double[n];
        }

        void transform(float[] re, float[] im, int isign) {
            for (int i = 0; i < n; i++) { ar[i] = re[i]; ai[i] = im[i]; }
            double[][] o = exec(isign);
            double[] xr = o[0], xi = o[1];
            for (int i = 0; i < n; i++) { re[i] = (float) xr[i]; im[i] = (float) xi[i]; }
        }

        /** Вхід — у ar/ai; повертає {re, im} (один із внутрішніх буферів). */
        double[][] exec(int isign) {
            double[] xr = ar, xi = ai, yr = br, yi = bi;
            double sg = isign < 0 ? -1 : 1;
            int ns = 1;
            for (int R : radix) {
                int nr = n / R, tws = n / (ns * R);
                for (int k = 0; k < ns; k++) {
                    int tw = k * tws;
                    double w1r = cos[tw], w1i = sg * sin[tw];
                    double w2r = cos[(2 * tw) % n], w2i = sg * sin[(2 * tw) % n];
                    double w3r = cos[(3 * tw) % n], w3i = sg * sin[(3 * tw) % n];
                    double w4r = cos[(4 * tw) % n], w4i = sg * sin[(4 * tw) % n];
                    for (int j = k; j < nr; j += ns) {
                        int od = (j - k) * R + k;
                        double a0r = xr[j], a0i = xi[j];
                        double t, a1r, a1i, a2r = 0, a2i = 0, a3r = 0, a3i = 0, a4r = 0, a4i = 0;
                        a1r = xr[j + nr]; a1i = xi[j + nr];
                        t = a1r * w1r - a1i * w1i; a1i = a1r * w1i + a1i * w1r; a1r = t;
                        if (R == 2) {
                            yr[od] = a0r + a1r; yi[od] = a0i + a1i;
                            yr[od + ns] = a0r - a1r; yi[od + ns] = a0i - a1i;
                            continue;
                        }
                        a2r = xr[j + 2 * nr]; a2i = xi[j + 2 * nr];
                        t = a2r * w2r - a2i * w2i; a2i = a2r * w2i + a2i * w2r; a2r = t;
                        if (R == 3) {
                            double t1r = a1r + a2r, t1i = a1i + a2i, t2r = a1r - a2r, t2i = a1i - a2i;
                            double mr = a0r - 0.5 * t1r, mi = a0i - 0.5 * t1i;
                            double c = sg * 0.86602540378443864676;
                            double nrr = -c * t2i, nii = c * t2r;
                            yr[od] = a0r + t1r; yi[od] = a0i + t1i;
                            yr[od + ns] = mr + nrr; yi[od + ns] = mi + nii;
                            yr[od + 2 * ns] = mr - nrr; yi[od + 2 * ns] = mi - nii;
                            continue;
                        }
                        a3r = xr[j + 3 * nr]; a3i = xi[j + 3 * nr];
                        t = a3r * w3r - a3i * w3i; a3i = a3r * w3i + a3i * w3r; a3r = t;
                        if (R == 4) {
                            double t0r = a0r + a2r, t0i = a0i + a2i, t1r = a0r - a2r, t1i = a0i - a2i;
                            double t2r = a1r + a3r, t2i = a1i + a3i, dr = a1r - a3r, di = a1i - a3i;
                            double t3r = -sg * di, t3i = sg * dr;
                            yr[od] = t0r + t2r; yi[od] = t0i + t2i;
                            yr[od + 2 * ns] = t0r - t2r; yi[od + 2 * ns] = t0i - t2i;
                            yr[od + ns] = t1r + t3r; yi[od + ns] = t1i + t3i;
                            yr[od + 3 * ns] = t1r - t3r; yi[od + 3 * ns] = t1i - t3i;
                            continue;
                        }
                        a4r = xr[j + 4 * nr]; a4i = xi[j + 4 * nr];
                        t = a4r * w4r - a4i * w4i; a4i = a4r * w4i + a4i * w4r; a4r = t;
                        final double c1 = 0.30901699437494742410, c2 = -0.80901699437494742410;
                        final double s1 = 0.95105651629515357212, s2 = 0.58778525229247312917;
                        double t1r = a1r + a4r, t1i = a1i + a4i, t2r = a2r + a3r, t2i = a2i + a3i;
                        double t3r = a1r - a4r, t3i = a1i - a4i, t4r = a2r - a3r, t4i = a2i - a3i;
                        double m1r = a0r + c1 * t1r + c2 * t2r, m1i = a0i + c1 * t1i + c2 * t2i;
                        double m2r = a0r + c2 * t1r + c1 * t2r, m2i = a0i + c2 * t1i + c1 * t2i;
                        double u1r = s1 * t3r + s2 * t4r, u1i = s1 * t3i + s2 * t4i;
                        double u2r = s2 * t3r - s1 * t4r, u2i = s2 * t3i - s1 * t4i;
                        double n1r = -sg * u1i, n1i = sg * u1r, n2r = -sg * u2i, n2i = sg * u2r;
                        yr[od] = a0r + t1r + t2r; yi[od] = a0i + t1i + t2i;
                        yr[od + ns] = m1r + n1r; yi[od + ns] = m1i + n1i;
                        yr[od + 4 * ns] = m1r - n1r; yi[od + 4 * ns] = m1i - n1i;
                        yr[od + 2 * ns] = m2r + n2r; yi[od + 2 * ns] = m2i + n2i;
                        yr[od + 3 * ns] = m2r - n2r; yi[od + 3 * ns] = m2i - n2i;
                    }
                }
                double[] q = xr; xr = yr; yr = q;
                q = xi; xi = yi; yi = q;
                ns *= R;
            }
            return new double[][]{xr, xi};
        }
    }
}
