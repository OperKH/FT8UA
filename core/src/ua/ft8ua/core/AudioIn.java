package ua.ft8ua.core;

/**
 * Запис зі звукової карти будь-якої частоти (48 000, 44 100, 12 000 …) → 12 000 відліків/с для декодера, з мітками часу.
 *
 * Корекція «біжучого» годинника кодека (як 1.0): за годинником програми рахуємо, скільки відліків справді приходить за
 * секунду (вікна по 20 с, згладжування 0,7/0,3); якщо відхилення від номіналу 1,5–20 % — перераховуємо на справжні
 * 12 000/с, а передачу — з тією самою поправкою ({@link #txDrift()}). До 1,5 % FT8 не заважає — не чіпаємо.
 * Мітки часу: лічильник відліків, прив'язаний до годинника; перерва або розбіжність понад 200 мс — нова прив'язка.
 */
public final class AudioIn {
    /** Куди віддавати 12 кГц (Station.onAudio). */
    public interface Sink { void onAudio(float[] x, int off, int len, long wallMs); }

    public interface Clock { long ms(); }

    final int rate;
    final Sink sink;
    final Clock clock;
    public volatile boolean autoFix = true;
    /** 1.0 «Корекція частоти дискретизації»: 0 — прийом і передача, 2 — лише прийом, 1 — вимкнено. */
    public static volatile int fixMode = 0;

    // ---- фільтр перед проріджуванням (вікно Блекмана, зріз 4,8 кГц)
    final float[] taps;
    final float[] hist;
    int hp = 0;

    // ---- відфільтрований потік і дробова позиція
    float[] buf = new float[1 << 15];
    int have = 0;
    double pos = 0;

    // ---- мітки часу
    long anchorWall = Long.MIN_VALUE, produced = 0;

    // ---- вимір частоти
    long t0 = 0, last = 0, n = 0;
    volatile double measured = 0;
    int windows = 0;

    public AudioIn(int rate, Sink sink, Clock clock) {
        this.rate = rate; this.sink = sink; this.clock = clock;
        if (rate == Station.SR) { taps = null; hist = null; }
        else {
            int nt = (int) Math.ceil(8.0 * rate / Station.SR) * 2 + 1;
            taps = new float[nt];
            double fc = 4800.0 / rate, sum = 0;
            int m = nt / 2;
            for (int i = 0; i < nt; i++) {
                int k = i - m;
                double s = k == 0 ? 2 * fc : Math.sin(2 * Math.PI * fc * k) / (Math.PI * k);
                double w = 0.42 - 0.5 * Math.cos(2 * Math.PI * i / (nt - 1)) + 0.08 * Math.cos(4 * Math.PI * i / (nt - 1));
                taps[i] = (float) (s * w);
                sum += taps[i];
            }
            for (int i = 0; i < nt; i++) taps[i] = (float) (taps[i] / sum);
            hist = new float[nt];
        }
    }

    /** Відхилення «реальна/номінальна» частота, або 1, якщо правити не треба. */
    public double drift() {
        double m = measured;
        if (!autoFix || fixMode == 1 || m <= 0 || windows < 1) return 1.0;
        double d = m / rate;
        if (Math.abs(d - 1) < 0.015 || Math.abs(d - 1) > 0.2) return 1.0;
        return d;
    }

    /** Поправка для передачі: той самий кодек так само «біжить» на виході. */
    public double txDrift() { return fixMode == 0 ? drift() : 1.0; }

    public double measuredRate() { return measured; }

    /** Номінальна частота запису (Гц). */
    public int nominal() { return rate; }

    void measure(int len, long now) {
        if (t0 == 0 || now - last > 1500) { t0 = now; last = now; n = 0; return; }
        n += len;
        last = now;
        long el = now - t0;
        if (el >= 20000) {
            double r = n * 1000.0 / el;
            if (r > rate * 0.7 && r < rate * 1.3) { measured = measured <= 0 ? r : measured * 0.7 + r * 0.3; windows++; }
            t0 = now; n = 0;
        }
    }

    /** Порція 16-біт PCM (моно), щойно прочитана з пристрою. */
    public void write(short[] x, int off, int len) {
        float[] f = new float[len];
        for (int i = 0; i < len; i++) f[i] = x[off + i] / 32768f;
        write(f, 0, len);
    }

    /** Порція відліків −1…1 (моно), щойно прочитана з пристрою. */
    public synchronized void write(float[] x, int off, int len) {
        long now = clock.ms();
        measure(len, now);
        double d = drift();
        // відфільтрувати й додати в потік
        if (have + len > buf.length) {
            int keep = Math.min(have, Math.max(0, (int) Math.floor(pos) - 1));
            System.arraycopy(buf, keep, buf, 0, have - keep);
            have -= keep;
            pos -= keep;
            if (have + len > buf.length) buf = java.util.Arrays.copyOf(buf, Math.max(buf.length * 2, have + len));
        }
        for (int i = 0; i < len; i++) {
            float v = x[off + i];
            if (taps != null) {
                hist[hp] = v;
                int nt = taps.length, j = hp;
                double s = 0;
                for (int k = 0; k < nt; k++) { s += taps[k] * hist[j]; if (--j < 0) j = nt - 1; }
                if (++hp == nt) hp = 0;
                v = (float) s;
            }
            buf[have++] = v;
        }
        // перерахувати на 12 000/с (за справжньою частотою)
        double step = d * rate / Station.SR;
        int cap = (int) ((have - pos) / step) + 2;
        float[] out = new float[Math.max(cap, 1)];
        int k = 0;
        if (taps == null && d == 1.0) {
            int p0 = (int) pos;
            k = have - p0;
            System.arraycopy(buf, p0, out, 0, k);
            pos = have;
        } else {
            while (pos + 1 < have) {
                int i = (int) pos;
                double fr = pos - i;
                out[k++] = (float) (buf[i] * (1 - fr) + buf[i + 1] * fr);
                pos += step;
            }
        }
        if (k == 0) return;
        // мітка часу першого відліку порції: кінець читання мінус тривалість усього, що ще не віддано
        double backlogMs = (have - pos) / (rate * d) * 1000.0;
        long firstWall = Math.round(now - backlogMs - k * 1000.0 / Station.SR);
        long expect = anchorWall == Long.MIN_VALUE ? Long.MIN_VALUE : anchorWall + produced * 1000 / Station.SR;
        if (expect == Long.MIN_VALUE || Math.abs(firstWall - expect) > 200) { anchorWall = firstWall; produced = 0; expect = firstWall; }
        produced += k;
        sink.onAudio(out, 0, k, expect);
    }

    /** Сигнал передачі, згенерований на номінальній частоті, — з поправкою на «біжучий» кодек. */
    public float[] fixTx(float[] w) {
        double d = txDrift();
        if (d == 1.0 || w == null) return w;
        int n2 = (int) Math.round(w.length * d);
        float[] o = new float[n2];
        for (int i = 0; i < n2; i++) {
            double p = i / d;
            int j = (int) p;
            double fr = p - j;
            o[i] = j + 1 < w.length ? (float) (w[j] * (1 - fr) + w[j + 1] * fr) : j < w.length ? w[j] : 0f;
        }
        return o;
    }
}
