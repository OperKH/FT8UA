package ua.ft8ua.core;

import java.util.ArrayList;

/**
 * Декодер і генератор FT4 FT8UA — перенесення WSJT-X 2.7 (lib/ft4_decode.f90, lib/ft4/*.f90; GPLv3,
 * © Joe Taylor K1JT, Steve Franke K9AN та ін.) з Fortran на Java. Код LDPC(174,91), CRC і пакування
 * повідомлень спільні з FT8 (Ft8Wsjt, Msg77).
 * <p>
 * Цикл 7,5 с; на вхід — 72 576 відліків (6,048 с) з початку циклу, 12 кГц. FFT довжиною NMAX (має множник 7)
 * замінено на 73 728 з доповненням нулями — частота після проріджування та сама (666,67/с).
 */
public final class Ft4Wsjt {
    static final int NN = 103, ND = 87, NSPS = 576, NMAX = 21 * 3456, NFFT1 = 2304, NH1 = NFFT1 / 2;
    static final int NSTEP = NSPS, NHSYM = (NMAX - NFFT1) / NSTEP, NDOWN = 18, NSS = NSPS / NDOWN, NDMAX = NMAX / NDOWN;
    static final int NFFTP = 73728, NFFT2P = NFFTP / NDOWN, MAXCAND = 100;
    static final int[] ICOS4A = {0, 1, 3, 2}, ICOS4B = {1, 0, 2, 3}, ICOS4C = {2, 3, 1, 0}, ICOS4D = {3, 2, 0, 1};
    static final int[] GRAY4 = {0, 1, 3, 2};
    static final byte[] RVEC = {0, 1, 0, 0, 1, 0, 1, 0, 0, 1, 0, 1, 1, 1, 1, 0, 1, 0, 0, 0, 1, 0, 0, 1, 1, 0, 1, 1, 0,
            1, 0, 0, 1, 0, 1, 1, 0, 0, 0, 0, 1, 0, 0, 0, 1, 0, 1, 0, 0, 1, 1, 1, 1, 0, 0, 1, 0, 1,
            0, 1, 0, 1, 0, 1, 1, 0, 1, 1, 1, 1, 1, 0, 0, 0, 1, 0, 1};
    static final float TWOPI = (float) (8.0 * Math.atan(1.0));
    static final float FS2 = 12000.0f / NDOWN;

    public int ndepth = 3, nfa = 200, nfb = 4000, nfqso = 1500, nQSOProgress = 0, napwid = 80;
    public boolean apOn = true;
    public String mycall = "", hiscall = "";
    public final Msg77 msg = new Msg77();
    /** Час (currentTimeMillis), після якого нові кандидати пропускаються; 0 — без обмеження. */
    public volatile long deadline = 0;

    private final Ft8Wsjt h = new Ft8Wsjt(); // FFT, LDPC, OSD

    public Ft4Wsjt() {
        init();
    }

    // ------------------------------------------------------------------ тони

    /** Тони FT4 (1..103, значення 0..3) з 77 бітів повідомлення (1-базові, без скремблювання). */
    public static int[] tonesFrom77(byte[] m77) {
        byte[] s = new byte[78];
        for (int i = 1; i <= 77; i++) s[i] = (byte) ((m77[i] + RVEC[i - 1]) & 1);
        byte[] cw = Ft8Wsjt.encode174_91(s);
        int[] t = new int[NN + 1];
        int[] d = new int[ND];
        for (int i = 1; i <= ND; i++) {
            int is = cw[2 * i] + 2 * cw[2 * i - 1];
            d[i - 1] = is <= 1 ? is : (is == 2 ? 3 : 2);
        }
        for (int i = 0; i < 4; i++) {
            t[1 + i] = ICOS4A[i];
            t[34 + i] = ICOS4B[i];
            t[67 + i] = ICOS4C[i];
            t[100 + i] = ICOS4D[i];
        }
        for (int i = 0; i < 29; i++) {
            t[5 + i] = d[i];
            t[38 + i] = d[29 + i];
            t[71 + i] = d[58 + i];
        }
        return t;
    }

    /** Тони FT4 з тексту або null (пакування pack77 — усі типи повідомлень, як genft4 WSJT-X). */
    public static int[] tones(String text) {
        if (text == null) return null;
        Ft8Tx.Prepared p = Ft8Tx.prepare(new Msg77(), text.trim().toUpperCase(java.util.Locale.ROOT));
        if (!p.ok()) return null;
        int[] c = p.c77;
        byte[] m77 = new byte[78];
        int base = c.length >= 78 ? 1 : 0;
        for (int i = 1; i <= 77; i++) m77[i] = (byte) c[i - 1 + base];
        return tonesFrom77(m77);
    }

    // ------------------------------------------------------------------ генерація сигналу (gen_ft4wave)

    /**
     * Дійсний сигнал FT4 з плавними фронтами (GFSK BT=1), 105 символів з нарощуванням і спадом, будь-яка частота
     * дискретизації (і 44 100, де на символ не ціле число відліків). Тривалість 5,04 с.
     */
    public static float[] wave(int[] itone, float f0, int rate) {
        double nsps = NSPS * rate / 12000.0;
        int nsym = NN;
        int ntot = (int) Math.round((nsym + 2) * nsps);
        double[] dphi = new double[ntot + 1];
        double peak = 2 * Math.PI / nsps;
        float[] tab = pulseTab(rate, nsps);
        double step = PT_OS; // відліків таблиці на один відлік сигналу
        for (int j = 1; j <= nsym; j++) {
            if (itone[j] == 0) continue;
            double ib = (j - 1) * nsps;
            int a = (int) Math.ceil(ib), b = (int) Math.floor(ib + 3 * nsps);
            double k = peak * itone[j];
            for (int i = Math.max(0, a); i <= Math.min(ntot, b); i++) {
                double p = (i - ib) * step;
                int q = (int) p;
                if (q + 1 >= tab.length) continue;
                double fr = p - q;
                dphi[i] += k * (tab[q] * (1 - fr) + tab[q + 1] * fr);
            }
        }
        float[] w = new float[ntot];
        double phi = 0, base = 2 * Math.PI * f0 / rate;
        for (int k = 0; k < ntot; k++) {
            w[k] = (float) Math.sin(phi);
            phi = (phi + dphi[k] + base) % (2 * Math.PI);
        }
        int n1 = (int) Math.round(nsps);
        for (int i = 0; i < n1 && i < ntot; i++) {
            double r = (1.0 - Math.cos(2 * Math.PI * i / (2.0 * n1))) / 2.0;
            w[i] *= r;
            w[ntot - 1 - i] *= r;
        }
        return w;
    }

    private static final int PT_OS = 8;
    private static final java.util.HashMap<Integer, float[]> PTAB = new java.util.HashMap<Integer, float[]>();

    /** Імпульс GFSK (BT=1) на 3 символи з кроком 1/8 відліку — рахуємо erf один раз на частоту дискретизації. */
    private static synchronized float[] pulseTab(int rate, double nsps) {
        float[] t = PTAB.get(rate);
        if (t != null) return t;
        int n = (int) Math.ceil(3 * nsps * PT_OS) + 2;
        t = new float[n];
        for (int i = 0; i < n; i++) t[i] = Ft8Wsjt.gfskPulse(1.0f, (float) ((i / (double) PT_OS - 1.5 * nsps) / nsps));
        PTAB.put(rate, t);
        return t;
    }

    /** Комплексний опорний сигнал для віднімання (12 кГц, як gen_ft4wave з icmplx=1). */
    private static void cwave(int[] itone, float f0, float[] cr, float[] ci) {
        int nframe = (NN + 2) * NSPS;
        double[] dphi = new double[nframe];
        double peak = 2 * Math.PI / NSPS;
        float[] pulse = PULSE;
        for (int j = 1; j <= NN; j++) {
            int ib = (j - 1) * NSPS;
            for (int i = 0; i < 3 * NSPS; i++) if (ib + i < nframe) dphi[ib + i] += peak * pulse[i] * itone[j];
        }
        double phi = 0, base = 2 * Math.PI * f0 / 12000.0;
        for (int k = 0; k < nframe; k++) {
            cr[k] = (float) Math.cos(phi);
            ci[k] = (float) Math.sin(phi);
            phi = (phi + dphi[k] + base) % (2 * Math.PI);
        }
        for (int i = 0; i < NSPS; i++) {
            float r = (float) ((1.0 - Math.cos(2 * Math.PI * i / (2.0 * NSPS))) / 2.0);
            cr[i] *= r;
            ci[i] *= r;
            int k1 = (NN + 1) * NSPS + i;
            float r2 = (float) ((1.0 + Math.cos(2 * Math.PI * i / (2.0 * NSPS))) / 2.0);
            cr[k1] *= r2;
            ci[k1] *= r2;
        }
    }

    // ------------------------------------------------------------------ ініціалізація

    private static final float[] PULSE = new float[3 * NSPS];

    static {
        for (int i = 1; i <= 3 * NSPS; i++) PULSE[i - 1] = Ft8Wsjt.gfskPulse(1.0f, (i - 1.5f * NSPS) / NSPS);
    }

    private float[] dsWin, nuttall;
    private float[][] csR = new float[4][2 * NSS], csI = new float[4][2 * NSS];
    private float[][] twR = new float[33][2 * NSS], twI = new float[33][2 * NSS]; // idf -16..16
    private float[] subWr, subWi;
    private int[] mcq = new int[30];
    private int[] apbits = new int[175];
    private String apMy0 = null, apHis0 = null;

    private void init() {
        // ft4_downsample: вікно в частотній області
        float df = 12000.0f / NFFTP, baud = 12000.0f / NSPS;
        int iwt = (int) (0.5f * baud / df), iwf = (int) (4 * baud / df);
        float[] w = new float[NFFT2P];
        double pi = Math.PI;
        for (int i = 0; i < iwt; i++) w[i] = (float) (0.5 * (1 + Math.cos(pi * (iwt - 1 - i) / iwt)));
        for (int i = iwt; i < iwt + iwf; i++) w[i] = 1f;
        for (int i = 0; i < iwt; i++) w[iwt + iwf + i] = (float) (0.5 * (1 + Math.cos(pi * i / iwt)));
        int iws = (int) (baud / df);
        dsWin = new float[NFFT2P];
        for (int i = 0; i < NFFT2P; i++) dsWin[i] = w[(i + iws) % NFFT2P];
        nuttall = new float[NFFT1];
        for (int i = 0; i < NFFT1; i++)
            nuttall[i] = (float) (0.3635819 - 0.4891775 * Math.cos(2 * pi * i / NFFT1) + 0.1365995 * Math.cos(4 * pi * i / NFFT1)
                    - 0.0106411 * Math.cos(6 * pi * i / NFFT1));
        // sync4d: еталонні Costas на половинній частоті
        int[][] ic = {ICOS4A, ICOS4B, ICOS4C, ICOS4D};
        for (int a = 0; a < 4; a++) {
            double phi = 0;
            int k = 0;
            for (int i = 0; i < 4; i++) {
                double dphi = 2 * TWOPI * ic[a][i] / (double) NSS;
                for (int j = 0; j < NSS / 2; j++) {
                    csR[a][k] = (float) Math.cos(phi);
                    csI[a][k] = (float) Math.sin(phi);
                    phi = (phi + dphi) % TWOPI;
                    k++;
                }
            }
        }
        for (int idf = -16; idf <= 16; idf++) {
            float[] r = twR[idf + 16], im = twI[idf + 16];
            java.util.Arrays.fill(r, 1f);
            Ft8Wsjt.twkfreq1(r, im, 2 * NSS, FS2 / 2, idf);
        }
        // CQ для AP
        int[] cq = {0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1, 0, 0};
        for (int i = 1; i <= 29; i++) mcq[i] = 2 * ((cq[i - 1] + RVEC[i - 1]) & 1) - 1;
        // фільтр віднімання (subtractft4)
        final int NFILT = 1400;
        subWr = new float[NFFTP];
        subWi = new float[NFFTP];
        float sum = 0;
        float[] win = new float[NFILT + 1];
        for (int j = -NFILT / 2; j <= NFILT / 2; j++) {
            win[j + NFILT / 2] = (float) Math.pow(Math.cos(pi * j / NFILT), 2);
            sum += win[j + NFILT / 2];
        }
        // cw(1:NFILT+1)=window/sum; cshift(cw, NFILT/2+1) → cw[i] = old[(i + NFILT/2) mod N] (0-базові)
        float[] old = new float[NFFTP];
        for (int i = 0; i <= NFILT; i++) old[i] = win[i] / sum;
        for (int i = 0; i < NFFTP; i++) subWr[i] = old[(i + NFILT / 2) % NFFTP];
        h.cfft(subWr, subWi, NFFTP, -1);
        float fac = 1.0f / NFFTP;
        for (int i = 0; i < NFFTP; i++) {
            subWr[i] *= fac;
            subWi[i] *= fac;
        }
    }

    private void apset() {
        String my = mycall == null ? "" : mycall.trim().toUpperCase();
        String his = hiscall == null ? "" : hiscall.trim().toUpperCase();
        if (my.equals(apMy0) && his.equals(apHis0)) return;
        apMy0 = my;
        apHis0 = his;
        java.util.Arrays.fill(apbits, 0);
        apbits[1] = 99;
        apbits[30] = 99;
        if (my.length() < 3) return;
        boolean nohis = his.length() < 3;
        String h0 = nohis ? my : his;
        String m = my + " " + h0 + " RR73";
        int[] i3 = new int[1];
        int[] c77 = msg.pack77std(m, i3);
        if (c77 == null || i3[0] != 1) return;
        msg.setMyCall(my);
        msg.setDxCall(h0);
        String chk = msg.unpack77(c77, 1);
        if (chk == null || !chk.equals(m)) return;
        byte[] s = new byte[78];
        for (int i = 1; i <= 77; i++) s[i] = (byte) ((c77[i - 1] + RVEC[i - 1]) & 1);
        byte[] cw = Ft8Wsjt.encode174_91(s);
        for (int i = 1; i <= 174; i++) apbits[i] = 2 * cw[i] - 1;
        if (nohis) apbits[30] = 99;
    }

    // ------------------------------------------------------------------ проріджування (ft4_downsample)

    private float[] bigRe, bigIm;

    private void bigFft(float[] dd) {
        float[] x = new float[NFFTP];
        System.arraycopy(dd, 0, x, 0, NMAX);
        bigRe = new float[NFFTP / 2 + 1];
        bigIm = new float[NFFTP / 2 + 1];
        h.rfft(x, NFFTP, bigRe, bigIm);
    }

    /** c (NDMAX відліків) — смуга навколо f0, 666,67 відліків/с. */
    private void downsample(float f0, float[] cr, float[] ci) {
        float df = 12000.0f / NFFTP;
        int i0 = Math.round(f0 / df);
        float[] r = new float[NFFT2P], im = new float[NFFT2P];
        int half = NFFTP / 2;
        if (i0 >= 0 && i0 <= half) { r[0] = bigRe[i0]; im[0] = bigIm[i0]; }
        for (int i = 1; i <= NFFT2P / 2; i++) {
            if (i0 + i >= 0 && i0 + i <= half) { r[i] = bigRe[i0 + i]; im[i] = bigIm[i0 + i]; }
            if (i0 - i >= 0 && i0 - i <= half && i < NFFT2P / 2) { r[NFFT2P - i] = bigRe[i0 - i]; im[NFFT2P - i] = bigIm[i0 - i]; }
        }
        // Fortran: c1(NFFT2-i) для i=NFFT2/2 перезаписує c1(NFFT2/2) — повторюємо
        int ihalf = NFFT2P / 2;
        if (i0 - ihalf >= 0 && i0 - ihalf <= half) { r[ihalf] = bigRe[i0 - ihalf]; im[ihalf] = bigIm[i0 - ihalf]; }
        for (int i = 0; i < NFFT2P; i++) {
            float w = dsWin[i] / NFFT2P;
            r[i] *= w;
            im[i] *= w;
        }
        h.cfft(r, im, NFFT2P, 1);
        System.arraycopy(r, 0, cr, 0, NDMAX);
        System.arraycopy(im, 0, ci, 0, NDMAX);
    }

    // ------------------------------------------------------------------ кандидати (getcandidates4 + ft4_baseline)

    private float[][] candidates(float[] dd, float fa, float fb, float syncmin, int nfqso) {
        float df = 12000.0f / NFFT1;
        float[] savg = new float[NH1 + 1];
        float[] x = new float[NFFT1], re = new float[NH1 + 1], im = new float[NH1 + 1];
        float fac = 1.0f / 300.0f;
        int nh = 0;
        for (int j = 1; j <= NHSYM; j++) {
            int ia = (j - 1) * NSTEP;
            if (ia + NFFT1 > NMAX) break;
            for (int i = 0; i < NFFT1; i++) x[i] = fac * dd[ia + i] * nuttall[i];
            h.rfft(x, NFFT1, re, im);
            for (int i = 1; i <= NH1; i++) savg[i] += re[i] * re[i] + im[i] * im[i];
            nh++;
        }
        for (int i = 1; i <= NH1; i++) savg[i] /= NHSYM;
        float[] savsm = new float[NH1 + 1];
        for (int i = 8; i <= NH1 - 7; i++) {
            float s = 0;
            for (int k = i - 7; k <= i + 7; k++) s += savg[k];
            savsm[i] = s / 15f;
        }
        int nfa = (int) (fa / df);
        if (nfa < Math.round(200.0f / df)) nfa = Math.round(200.0f / df);
        int nfb = (int) (fb / df);
        if (nfb > Math.round(4910.0f / df)) nfb = Math.round(4910.0f / df);
        float[] sbase = baseline(savg, nfa, nfb);
        for (int i = nfa; i <= nfb; i++) if (sbase[i] <= 0) return new float[2][0];
        for (int i = nfa; i <= nfb; i++) savsm[i] /= sbase[i];
        float foff = -1.5f * 12000.0f / NSPS;
        float[] cf = new float[MAXCAND], cs = new float[MAXCAND];
        int nc = 0;
        for (int i = nfa + 1; i <= nfb - 1; i++) {
            if (savsm[i] >= savsm[i - 1] && savsm[i] >= savsm[i + 1] && savsm[i] >= syncmin) {
                float den = savsm[i - 1] - 2 * savsm[i] + savsm[i + 1];
                float del = den != 0 ? 0.5f * (savsm[i - 1] - savsm[i + 1]) / den : 0f;
                float fpeak = (i + del) * df + foff;
                if (fpeak < 200.0f || fpeak > 4910.0f) continue;
                float speak = savsm[i] - 0.25f * (savsm[i - 1] - savsm[i + 1]) * del;
                cf[nc] = fpeak;
                cs[nc] = speak;
                nc++;
                if (nc == MAXCAND) break;
            }
        }
        float[][] out = new float[2][nc];
        int n1 = 0;
        for (int i = 0; i < nc; i++) if (Math.abs(cf[i] - nfqso) <= 20f) { out[0][n1] = cf[i]; out[1][n1] = cs[i]; n1++; }
        for (int i = 0; i < nc; i++) if (Math.abs(cf[i] - nfqso) > 20f) { out[0][n1] = cf[i]; out[1][n1] = cs[i]; n1++; }
        return out;
    }

    private static float[] baseline(float[] s0, int nfa, int nfb) {
        float[] s = s0.clone();
        double df = 12000.0 / NFFT1;
        int ia = Math.max((int) Math.round(200.0 / df), nfa), ib = Math.min(NH1, nfb);
        for (int i = ia; i <= ib; i++) s[i] = (float) (10.0 * Math.log10(s[i]));
        int nseg = 10, npct = 10, nlen = (ib - ia + 1) / nseg, i0 = (ib - ia + 1) / 2;
        double[] x = new double[1001], y = new double[1001];
        int k = 0;
        for (int n = 1; n <= nseg; n++) {
            int ja = ia + (n - 1) * nlen, jb = ja + nlen - 1;
            float base = Ft8Wsjt.pctile(s, ja, nlen, npct);
            for (int i = ja; i <= jb; i++) {
                if (s[i] <= base) {
                    if (k < 1000) k++;
                    x[k] = i - i0;
                    y[k] = s[i];
                }
            }
        }
        double[] a = Ft8Wsjt.polyfit(x, y, k, 5);
        float[] sb = new float[NH1 + 1];
        for (int i = ia; i <= ib; i++) {
            double t = i - i0;
            double v = a[1] + t * (a[2] + t * (a[3] + t * (a[4] + t * a[5]))) + 0.65;
            sb[i] = (float) Math.pow(10.0, v / 10.0);
        }
        return sb;
    }

    // ------------------------------------------------------------------ синхронізація (sync4d)

    private float sync4d(float[] cr, float[] ci, int i0, int idf) {
        float[] tr = twR[idf + 16], ti = twI[idf + 16];
        final int NP = NDMAX, L = 4 * NSS;
        float fac = 1.0f / (2.0f * NSS);
        int[] starts = {i0, i0 + 33 * NSS, i0 + 66 * NSS, i0 + 99 * NSS};
        float sync = 0;
        for (int a = 0; a < 4; a++) {
            int i1 = starts[a];
            float[] sr = csR[a], si = csI[a];
            double zr = 0, zi = 0;
            int m0 = 0, m1 = -1, off = 0; // відліки cd0[i1+2m], еталон [off+m]
            if (i1 >= 0 && i1 + L - 1 <= NP - 1) {
                m0 = 0;
                m1 = 2 * NSS - 1;
            } else if (a == 0 && i1 < 0) {
                int npts = (i1 + L - 1) / 2;
                if (npts > 16) { // cd0(0:i1+L-1:2) · conj(csync2(2NSS-npts:)) — npts+1 відліків
                    for (int m = 0; m <= npts; m++) {
                        int j = 2 * m, q = 2 * NSS - 1 - npts + m;
                        float er = tr[q] * sr[q] - ti[q] * si[q], ei = tr[q] * si[q] + ti[q] * sr[q];
                        zr += cr[j] * er + ci[j] * ei;
                        zi += ci[j] * er - cr[j] * ei;
                    }
                }
                sync += (float) Math.hypot(zr * fac, zi * fac);
                continue;
            } else if (a == 3 && i1 + L - 1 > NP - 1) {
                int npts = (NP - 1 - i1 + 1) / 2;
                m0 = 0;
                m1 = npts > 16 ? npts - 1 : -1;
            }
            for (int m = m0; m <= m1; m++) {
                int j = i1 + 2 * m, q = m + off;
                float er = tr[q] * sr[q] - ti[q] * si[q], ei = tr[q] * si[q] + ti[q] * sr[q];
                zr += cr[j] * er + ci[j] * ei;
                zi += ci[j] * er - cr[j] * ei;
            }
            sync += (float) Math.hypot(zr * fac, zi * fac);
        }
        return sync;
    }

    // ------------------------------------------------------------------ м'які біти (get_ft4_bitmetrics)

    /** bm[nseq 1..3][1..206]; null — погана синхронізація. */
    private float[][] bitmetrics(float[] cdr, float[] cdi) {
        float[][] csr = new float[4][NN + 1], csi = new float[4][NN + 1], s4 = new float[4][NN + 1];
        float[] symR = new float[NSS], symI = new float[NSS];
        for (int k = 1; k <= NN; k++) {
            int i1 = (k - 1) * NSS;
            System.arraycopy(cdr, i1, symR, 0, NSS);
            System.arraycopy(cdi, i1, symI, 0, NSS);
            h.cfft(symR, symI, NSS, -1);
            for (int t = 0; t < 4; t++) {
                csr[t][k] = symR[t];
                csi[t][k] = symI[t];
                s4[t][k] = (float) Math.hypot(symR[t], symI[t]);
            }
        }
        int nsync = 0;
        for (int k = 1; k <= 4; k++) {
            if (ICOS4A[k - 1] == argmax4(s4, k)) nsync++;
            if (ICOS4B[k - 1] == argmax4(s4, k + 33)) nsync++;
            if (ICOS4C[k - 1] == argmax4(s4, k + 66)) nsync++;
            if (ICOS4D[k - 1] == argmax4(s4, k + 99)) nsync++;
        }
        if (nsync < 8) return null;
        float[][] bm = new float[4][2 * NN + 1];
        float[] s2 = new float[256];
        for (int nseq = 1; nseq <= 3; nseq++) {
            int nsym = nseq == 1 ? 1 : nseq == 2 ? 2 : 4;
            int nt = 1 << (2 * nsym);
            int ibmax = nsym == 1 ? 1 : nsym == 2 ? 3 : 7;
            for (int ks = 1; ks <= NN - nsym + 1; ks += nsym) {
                for (int i = 0; i < nt; i++) {
                    int i1 = i / 64, i2 = (i & 63) / 16, i3 = (i & 15) / 4, i4 = i & 3;
                    float zr, zi;
                    if (nsym == 1) {
                        zr = csr[GRAY4[i4]][ks];
                        zi = csi[GRAY4[i4]][ks];
                    } else if (nsym == 2) {
                        zr = csr[GRAY4[i3]][ks] + csr[GRAY4[i4]][ks + 1];
                        zi = csi[GRAY4[i3]][ks] + csi[GRAY4[i4]][ks + 1];
                    } else {
                        zr = csr[GRAY4[i1]][ks] + csr[GRAY4[i2]][ks + 1] + csr[GRAY4[i3]][ks + 2] + csr[GRAY4[i4]][ks + 3];
                        zi = csi[GRAY4[i1]][ks] + csi[GRAY4[i2]][ks + 1] + csi[GRAY4[i3]][ks + 2] + csi[GRAY4[i4]][ks + 3];
                    }
                    s2[i] = (float) Math.hypot(zr, zi);
                }
                int ipt = 1 + (ks - 1) * 2;
                for (int ib = 0; ib <= ibmax; ib++) {
                    int bit = ibmax - ib;
                    float m1 = -Float.MAX_VALUE, m0 = -Float.MAX_VALUE;
                    for (int i = 0; i < nt; i++) {
                        if (((i >> bit) & 1) != 0) { if (s2[i] > m1) m1 = s2[i]; }
                        else if (s2[i] > m0) m0 = s2[i];
                    }
                    if (ipt + ib > 2 * NN) continue;
                    bm[nseq][ipt + ib] = m1 - m0;
                }
            }
        }
        bm[2][205] = bm[1][205];
        bm[2][206] = bm[1][206];
        for (int i = 201; i <= 204; i++) bm[3][i] = bm[2][i];
        bm[3][205] = bm[1][205];
        bm[3][206] = bm[1][206];
        for (int q = 1; q <= 3; q++) normalize(bm[q], 2 * NN);
        return bm;
    }

    private static int argmax4(float[][] s, int k) {
        int b = 0;
        for (int t = 1; t < 4; t++) if (s[t][k] > s[b][k]) b = t;
        return b;
    }

    private static void normalize(float[] b, int n) {
        double s = 0, s2 = 0;
        for (int i = 1; i <= n; i++) { s += b[i]; s2 += b[i] * b[i]; }
        double av = s / n, av2 = s2 / n, var = av2 - av * av;
        float sig = (float) (var > 0 ? Math.sqrt(var) : Math.sqrt(av2));
        if (sig <= 0) return;
        for (int i = 1; i <= n; i++) b[i] /= sig;
    }

    // ------------------------------------------------------------------ віднімання (subtractft4)

    void subtract(float[] dd, int[] itone, float f0, float dt) {
        int nframe = (NN + 2) * NSPS;
        int nstart = (int) (dt * 12000 + 1 - NSPS);
        float[] cr = new float[nframe], ci = new float[nframe];
        cwave(itone, f0, cr, ci);
        float[] ar = new float[NFFTP], ai = new float[NFFTP];
        for (int i = 1; i <= nframe; i++) {
            int id = nstart - 1 + i; // 1-базовий індекс dd
            if (id >= 1 && id <= NMAX) {
                float v = dd[id - 1];
                ar[i - 1] = v * cr[i - 1];
                ai[i - 1] = -v * ci[i - 1];
            }
        }
        h.cfft(ar, ai, NFFTP, -1);
        for (int i = 0; i < NFFTP; i++) {
            float r = ar[i] * subWr[i] - ai[i] * subWi[i], im = ar[i] * subWi[i] + ai[i] * subWr[i];
            ar[i] = r;
            ai[i] = im;
        }
        h.cfft(ar, ai, NFFTP, 1);
        for (int i = 1; i <= nframe; i++) {
            int j = nstart + i - 1;
            if (j >= 1 && j <= NMAX) dd[j - 1] -= 2 * (ar[i - 1] * cr[i - 1] - ai[i - 1] * ci[i - 1]);
        }
    }

    // ------------------------------------------------------------------ головний цикл (ft4_decode)

    private static final int[] NAPPASSES = {2, 2, 2, 2, 2, 3};
    private static final int[][] NAPTYPES = {{1, 2, 0, 0}, {2, 3, 0, 0}, {2, 3, 0, 0}, {3, 6, 0, 0}, {3, 6, 0, 0}, {3, 1, 2, 0}};

    /** Результат одного кандидата (до розпакування тексту). */
    private static final class Res {
        byte[] m77;
        int[] itone;
        float f1, smax, snr;
        int ibest, iaptype, nharderror;
    }

    private final ThreadLocal<Msg77> chkMsg = new ThreadLocal<Msg77>() {
        @Override
        protected Msg77 initialValue() {
            return new Msg77();
        }
    };

    /** Кількість потоків (0 — за кількістю ядер, до 8). */
    public int threads = 0;
    private java.util.concurrent.ExecutorService pool;

    /** Розшифрувати цикл: x — відліки з початку циклу (12 кГц, ≥ 72 576, коротше доповнюється нулями). */
    /** Подавлювач імпульсних завад (13.11). */
    public boolean blanker = true;
    /** Д15 (21.11): годинник станції поспішає > 0,5 с (ibest < 0) — копіювати весь залишок кадру. false — як у WSJT-X ft4_decode.f90. */
    public boolean d15 = true;
    public volatile int blanked;

    public synchronized ArrayList<Ft8Wsjt.Decode> decode(float[] x, float scale) {
        float[] dd = new float[NMAX];
        for (int i = 0; i < Math.min(NMAX, x.length); i++) dd[i] = x[i] * scale;
        if (blanker) blanked = Ft8Wsjt.blankAll(dd, 7f); // 13.11: подавлювач імпульсних завад, як у FT8
        apset();
        ArrayList<Ft8Wsjt.Decode> out = new ArrayList<Ft8Wsjt.Decode>();
        ArrayList<String> decodes = new ArrayList<String>();
        final boolean dosubtract = ndepth > 1, doosd = ndepth >= 3;
        int nsp = ndepth == 1 ? 1 : 3;
        int nd1 = 0;
        for (int isp = 1; isp <= nsp; isp++) {
            if (isp == 2) {
                if (decodes.isEmpty()) break;
                nd1 = decodes.size();
            } else if (isp == 3) {
                if (decodes.size() - nd1 == 0) break;
            }
            if (late()) break;
            final float[][] cand = candidates(dd, nfa, nfb, 1.2f, nfqso);
            bigFft(dd);
            final int nc = cand[0].length;
            final Res[] res = new Res[nc];
            // кандидати в проході незалежні (спектр уже пораховано) — паралельно; віднімання і текст — по черзі, як у WSJT-X
            runAll(nc, new Ft8Wsjt.IntTask() {
                public void run(int ic) {
                    if (late()) return;
                    res[ic] = one(cand[0][ic], cand[1][ic] - 1.0f, doosd);
                }
            });
            for (int ic = 0; ic < nc; ic++) {
                Res r = res[ic];
                if (r == null) continue;
                int[] c77 = new int[77];
                for (int i = 1; i <= 77; i++) c77[i - 1] = r.m77[i];
                msg.setMyCall(mycall);
                msg.setDxCall(hiscall);
                String text = msg.unpack77(c77, 1);
                if (text == null) continue;
                if (dosubtract) subtract(dd, r.itone, r.f1, r.ibest / 666.67f);
                if (decodes.contains(text)) continue;
                decodes.add(text);
                float xsnr = r.snr > 0 ? (float) (10 * Math.log10(r.snr)) - 14.8f : -21f;
                Ft8Wsjt.Decode d = new Ft8Wsjt.Decode();
                d.text = text;
                d.snr = Math.round(Math.max(-21f, xsnr));
                d.dt = r.ibest / 666.67f - 0.5f;
                d.freq = r.f1;
                d.sync = r.smax;
                d.apType = r.iaptype;
                d.hardErrors = r.nharderror;
                d.itone = r.itone;
                d.fields = msg.last;
                out.add(d);
            }
        }
        return out;
    }

    private void runAll(final int n, final Ft8Wsjt.IntTask t) {
        int nt = threads > 0 ? threads : Runtime.getRuntime().availableProcessors();
        nt = Math.max(1, Math.min(nt, 8));
        if (nt == 1 || n < 4) {
            for (int i = 0; i < n; i++) t.run(i);
            return;
        }
        if (pool == null) {
            // 8.11: потоки без роботи 60 с завершуються (пул FT4 не висить, поки працюєте у FT8, і навпаки)
            java.util.concurrent.ThreadPoolExecutor tpe = new java.util.concurrent.ThreadPoolExecutor(nt, nt, 60, java.util.concurrent.TimeUnit.SECONDS,
                    new java.util.concurrent.LinkedBlockingQueue<Runnable>(), new java.util.concurrent.ThreadFactory() {
                public Thread newThread(Runnable r) {
                    Thread th = new Thread(r, "ft8ua-ft4");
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

    /** Звільнити потоки. */
    public void close() {
        if (pool != null) pool.shutdownNow();
        pool = null;
    }

    /** Один кандидат: пошук dt/частоти по трьох сегментах, м'які біти, проходи LDPC (без AP і з AP). */
    private Res one(float f0, float snr, boolean doosd) {
        float[] cd2r = new float[NDMAX], cd2i = new float[NDMAX], cbr = new float[NDMAX], cbi = new float[NDMAX];
        float[] cdr = new float[NN * NSS], cdi = new float[NN * NSS];
        downsample(f0, cd2r, cd2i);
        normalize(cd2r, cd2i, NDMAX, (float) NMAX / NDOWN);
        float smax = 0, smax1 = 0;
        int ibest = -1, idfbest = 0;
        int nharderror = -1;
        for (int iseg = 1; iseg <= 3; iseg++) {
            for (int isync = 1; isync <= 2; isync++) {
                int idfmin, idfmax, idfstp, ibmin, ibmax, ibstp;
                if (isync == 1) {
                    idfmin = -12; idfmax = 12; idfstp = 3; ibstp = 4;
                    if (iseg == 1) { ibmin = 108; ibmax = 560; }
                    else if (iseg == 2) { smax1 = smax; ibmin = 560; ibmax = 1012; }
                    else { ibmin = -344; ibmax = 108; }
                } else {
                    idfmin = idfbest - 4; idfmax = idfbest + 4; idfstp = 1;
                    ibmin = ibest - 5; ibmax = ibest + 5; ibstp = 1;
                }
                ibest = -1;
                idfbest = 0;
                smax = -99f;
                for (int idf = idfmin; idf <= idfmax; idf += idfstp) {
                    if (idf < -16 || idf > 16) continue;
                    for (int is = ibmin; is <= ibmax; is += ibstp) {
                        float s = sync4d(cd2r, cd2i, is, idf);
                        if (s > smax) { smax = s; ibest = is; idfbest = idf; }
                    }
                }
            }
            if (iseg == 1) smax1 = smax;
            if (smax < 1.2f) continue;
            if (iseg > 1 && smax < smax1) continue;
            float f1 = f0 + idfbest;
            if (f1 <= 10f || f1 >= 4990f) continue;
            downsample(f1, cbr, cbi);
            normalize(cbr, cbi, NDMAX, (float) NSS * NN);
            java.util.Arrays.fill(cdr, 0);
            java.util.Arrays.fill(cdi, 0);
            if (ibest >= 0) {
                int it = Math.min(NDMAX - 1, ibest + NN * NSS - 1), np = it - ibest + 1;
                System.arraycopy(cbr, ibest, cdr, 0, np);
                System.arraycopy(cbi, ibest, cdi, 0, np);
            } else {
                int n = d15 ? NN * NSS + ibest : NN * NSS + 2 * ibest; // Д15: кадр, що почався до буфера, — решта кадру повністю (було на |ibest| коротше: хвіст нулями)
                if (n > 0) {
                    System.arraycopy(cbr, 0, cdr, -ibest, n);
                    System.arraycopy(cbi, 0, cdi, -ibest, n);
                }
            }
            float[][] bm = bitmetrics(cdr, cdi);
            if (bm == null) continue;
            if (syncQual(bm[1]) < 20) continue;
            float sc = 2.83f;
            float[] llra = llr(bm[1], sc), llrb = llr(bm[2], sc), llrc = llr(bm[3], sc);
            float apmag = 0;
            for (int i = 1; i <= 174; i++) apmag = Math.max(apmag, Math.abs(llra[i]));
            apmag *= 1.1f;
            int prog = Math.max(0, Math.min(5, nQSOProgress));
            int npasses = 3 + NAPPASSES[prog];
            if (ndepth == 1 || !apOn) npasses = 3;
            for (int ipass = 1; ipass <= npasses; ipass++) {
                float[] llr;
                byte[] apmask = new byte[175];
                int iaptype = 0;
                if (ipass == 1) llr = llra;
                else if (ipass == 2) llr = llrb;
                else if (ipass == 3) llr = llrc;
                else {
                    llr = llrc.clone();
                    iaptype = NAPTYPES[prog][ipass - 4];
                    if (iaptype == 0) continue;
                    if (iaptype >= 3 && Math.abs(f1 - nfqso) > napwid) continue;
                    if (iaptype >= 2 && apbits[1] > 1) continue;
                    if (iaptype >= 3 && apbits[30] > 1) continue;
                    if (iaptype == 1) { for (int i = 1; i <= 29; i++) { apmask[i] = 1; llr[i] = apmag * mcq[i]; } }
                    if (iaptype == 2) { for (int i = 1; i <= 29; i++) { apmask[i] = 1; llr[i] = apmag * apbits[i]; } }
                    if (iaptype == 3) { for (int i = 1; i <= 58; i++) { apmask[i] = 1; llr[i] = apmag * apbits[i]; } }
                    if (iaptype >= 4) {
                        for (int i = 1; i <= 77; i++) apmask[i] = 1;
                        if (iaptype == 6) for (int i = 1; i <= 77; i++) llr[i] = apmag * apbits[i];
                    }
                }
                int maxosd = Math.abs(nfqso - f1) <= napwid ? 3 : 2;
                if (!doosd) maxosd = -1;
                Ft8Wsjt.LdpcOut r = h.decode174_91(llr, 91, maxosd, 2, apmask);
                nharderror = r.nharderror;
                int sum = 0;
                for (int i = 1; i <= 77; i++) sum += r.message91[i];
                if (sum == 0) continue;
                if (nharderror < 0) continue;
                byte[] m77 = new byte[78];
                int[] c77 = new int[77];
                for (int i = 1; i <= 77; i++) {
                    m77[i] = (byte) ((r.message91[i] + RVEC[i - 1]) & 1);
                    c77[i - 1] = m77[i];
                }
                Msg77 cm = chkMsg.get();
                if (cm.unpack77(c77, 1) == null) return null; // як «exit» у WSJT-X
                Res o = new Res();
                o.m77 = m77;
                o.itone = tonesFrom77(m77);
                o.f1 = f1;
                o.smax = smax;
                o.snr = snr;
                o.ibest = ibest;
                o.iaptype = iaptype;
                o.nharderror = nharderror;
                return o;
            }
            if (nharderror >= 0) return null;
        }
        return null;
    }

    private boolean late() {
        return deadline > 0 && System.currentTimeMillis() > deadline;
    }

    private static void normalize(float[] r, float[] i, int n, float div) {
        double s = 0;
        for (int k = 0; k < n; k++) s += r[k] * r[k] + i[k] * i[k];
        s /= div;
        if (s <= 0) return;
        float f = (float) (1.0 / Math.sqrt(s));
        for (int k = 0; k < n; k++) { r[k] *= f; i[k] *= f; }
    }

    private static int syncQual(float[] b) {
        int[][] pat = {{0, 0, 0, 1, 1, 0, 1, 1}, {0, 1, 0, 0, 1, 1, 1, 0}, {1, 1, 1, 0, 0, 1, 0, 0}, {1, 0, 1, 1, 0, 0, 0, 1}};
        int[] st = {1, 67, 133, 199};
        int n = 0;
        for (int a = 0; a < 4; a++)
            for (int i = 0; i < 8; i++) if ((b[st[a] + i] >= 0 ? 1 : 0) == pat[a][i]) n++;
        return n;
    }

    private static float[] llr(float[] b, float sc) {
        float[] l = new float[175];
        for (int i = 0; i < 58; i++) {
            l[1 + i] = sc * b[9 + i];
            l[59 + i] = sc * b[75 + i];
            l[117 + i] = sc * b[141 + i];
        }
        return l;
    }
}
