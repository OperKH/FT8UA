package ua.ft8ua.core;

/**
 * Передача FT8 у ядрі FT8UA 2.0: 77 біт → CRC14 → LDPC(174,91) → 79 тонів (Костас + код Грея) → сигнал GFSK.
 * Порт WSJT-X (genft8.f90, encode174_91.f90, gen_ft8wave.f90; GPLv3, © Joe Taylor K1JT та ін.).
 * Арифметика сигналу — одинарна точність, як у Fortran, щоб збігатися з WSJT-X відлік у відлік.
 */
public final class Ft8Tx {
    private Ft8Tx() { }

    public static final int NN = 79, ND = 58;
    static final int[] COSTAS = {3, 1, 4, 0, 6, 5, 2};
    static final int[] GRAY = {0, 1, 3, 2, 5, 6, 4, 7};
    public static final float BT = 2.0f;

    /** boost::augmented_crc&lt;14,0x2757&gt; по len байтах (як crc14.cpp у WSJT-X). */
    public static int crc14(byte[] data, int len) {
        int rem = 0;
        for (int i = 0; i < len; i++)
            for (int b = 7; b >= 0; b--) {
                int top = (rem >> 13) & 1;
                rem = ((rem << 1) | ((data[i] >> b) & 1)) & 0x3FFF;
                if (top != 0) rem ^= 0x2757;
            }
        return rem;
    }

    /** 77 біт повідомлення (0/1) → 174 біти кодового слова (0-базові). */
    public static int[] encode174_91(int[] c77) {
        byte[] bytes = new byte[12];
        for (int i = 0; i < 77; i++) if (c77[i] != 0) bytes[i >> 3] |= (byte) (0x80 >> (i & 7));
        int crc = crc14(bytes, 12);
        int[] m = new int[Ldpc174.K];
        System.arraycopy(c77, 0, m, 0, 77);
        for (int i = 0; i < 14; i++) m[77 + i] = (crc >> (13 - i)) & 1;
        int[] cw = new int[Ldpc174.N];
        System.arraycopy(m, 0, cw, 0, Ldpc174.K);
        for (int i = 0; i < Ldpc174.M; i++) {
            int s = 0;
            for (int j = 0; j < Ldpc174.K; j++) s += m[j] * Ldpc174.gen(i, j);
            cw[Ldpc174.K + i] = s & 1;
        }
        return cw;
    }

    /** 77 біт → 79 тонів 0..7 (S7 D29 S7 D29 S7). */
    public static int[] tones(int[] c77) {
        int[] cw = encode174_91(c77);
        int[] t = new int[NN];
        for (int i = 0; i < 7; i++) { t[i] = COSTAS[i]; t[36 + i] = COSTAS[i]; t[72 + i] = COSTAS[i]; }
        int k = 6;
        for (int j = 1; j <= ND; j++) {
            int i = 3 * j - 3;
            k++;
            if (j == 30) k += 7;
            t[k] = GRAY[cw[i] * 4 + cw[i + 1] * 2 + cw[i + 2]];
        }
        return t;
    }

    /** Результат підготовки передачі: що піде в ефір (як розшифрує кореспондент), біти і тони. */
    public static final class Prepared {
        public final String sent; public final int[] c77, tones; public final int i3, n3;
        Prepared(String sent, int[] c77, int[] tones, int i3, int n3) { this.sent = sent; this.c77 = c77; this.tones = tones; this.i3 = i3; this.n3 = n3; }
        public boolean ok() { return sent != null; }
    }

    /** Текст → біти → тони, з перевіркою розпакуванням (як genft8: нерозпакувне — «*** bad message ***», тони нулі). */
    public static Prepared prepare(Msg77 m, String text) {
        Msg77.Packed p = m.pack77(text);
        String sent = m.unpack77(p.c77, 0);
        if (sent == null) return new Prepared(null, p.c77, new int[NN], p.i3, p.n3);
        return new Prepared(sent, p.c77, tones(p.c77), p.i3, p.n3);
    }

    private static float erff(float x) { return (float) Erf.erf(x); }

    /** gfsk_pulse WSJT-X (одинарна точність). */
    static float gfskPulse(float b, float t) {
        float pi = 4.0f * (float) Math.atan(1.0f);
        float c = pi * (float) Math.sqrt(2.0f / (float) Math.log(2.0f));
        return 0.5f * (erff(c * b * (t + 0.5f)) - erff(c * b * (t - 0.5f)));
    }

    /** Відліків на символ: 0,16 с × частота дискретизації (12000 → 1920, 48000 → 7680, 44100 → 7056). */
    public static int nsps(int rate) {
        if (rate <= 0 || (rate * 4) % 25 != 0) throw new IllegalArgumentException("rate " + rate);
        return rate * 4 / 25;
    }

    /**
     * Дійсний сигнал FT8 (gen_ft8wave, icmplx=0): 79 символів × nsps відліків, амплітуда 1, плавні фронти на першому
     * й останньому символах. f0 — частота тону 0, Гц.
     */
    public static float[] wave(int[] itone, float f0, int rate) {
        final int nsym = NN, nsps = nsps(rate);
        final float twopi = 8.0f * (float) Math.atan(1.0f);
        final float dt = 1.0f / rate;
        float[] pulse = new float[3 * nsps];
        for (int i = 1; i <= 3 * nsps; i++) {
            float tt = (i - 1.5f * nsps) / (float) nsps;
            pulse[i - 1] = gfskPulse(BT, tt);
        }
        float dphiPeak = twopi * 1.0f / (float) nsps;
        float[] dphi = new float[(nsym + 2) * nsps];
        for (int j = 1; j <= nsym; j++) {
            int ib = (j - 1) * nsps;
            float k = itone[j - 1];
            for (int q = 0; q < 3 * nsps; q++) dphi[ib + q] = dphi[ib + q] + dphiPeak * pulse[q] * k;
        }
        for (int q = 0; q < 2 * nsps; q++) dphi[q] = dphi[q] + dphiPeak * itone[0] * pulse[nsps + q];
        for (int q = 0; q < 2 * nsps; q++) dphi[nsym * nsps + q] = dphi[nsym * nsps + q] + dphiPeak * itone[nsym - 1] * pulse[q];
        float add = twopi * f0 * dt;
        for (int q = 0; q < dphi.length; q++) dphi[q] = dphi[q] + add;
        int nwave = nsym * nsps;
        float[] wave = new float[nwave];
        float phi = 0.0f;
        int kk = 0;
        for (int j = nsps; j <= nsps + nwave - 1; j++) {
            wave[kk++] = (float) Math.sin(phi);
            phi = fmod(phi + dphi[j], twopi);
        }
        int nramp = Math.round(nsps / 8.0f);
        for (int i = 0; i < nramp; i++) wave[i] *= (1.0f - (float) Math.cos(twopi * i / (2.0f * nramp))) / 2.0f;
        int k1 = nsym * nsps - nramp;
        for (int i = 0; i < nramp; i++) wave[k1 + i] *= (1.0f + (float) Math.cos(twopi * i / (2.0f * nramp))) / 2.0f;
        return wave;
    }

    /** mod() Fortran для дійсних: a - int(a/p)*p (знак як у a). */
    static float fmod(float a, float p) { return a % p; }
}
