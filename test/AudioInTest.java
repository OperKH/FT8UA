import ua.ft8ua.core.*;
import java.util.*;

/** Запис будь-якої частоти → 12 кГц: 12/44,1/48 кГц, «біжучі» кодеки (+2,1 %, +6,25 %, −4 %), порції різного розміру. Розшифровка третього циклу. */
public class AudioInTest {
    static int f = 0, n = 0;
    static void c(String w, boolean ok) { n++; if (!ok) f++; System.out.println((ok ? "  ✓ " : "  ✗ ") + w); }

    static void run(int nominal, int actual, int chunkMs) {
        String[] msgs = {"CQ UT3UTX KO50", "K1ABC DL2AA JN58", "UT3UTX K1ABC -12"};
        float[] hz = {800, 1500, 2300};
        Random rnd = new Random(nominal + actual);
        int per = actual * 15;
        float[] cyc = new float[per];
        for (int m = 0; m < 3; m++) {
            float[] w = Ft8Tx.wave(Ft8Tx.prepare(new Msg77(), msgs[m]).tones, hz[m], actual);
            int st = actual / 2; // старт 0,5 с
            for (int i = 0; i < w.length && st + i < per; i++) cyc[st + i] += w[i] * 0.05f;
        }
        final long[] clock = {0};
        final float[] got = new float[12000 * 15];
        final int[] cnt = {0};
        AudioIn in = new AudioIn(nominal, (x, off, len, wall) -> {
            for (int i = 0; i < len; i++) {
                long t = wall * 12 + i - 30000L * 12; // третій цикл: 30–45 с
                if (t >= 0 && t < got.length) { got[(int) t] = x[off + i]; cnt[0]++; }
            }
        }, () -> clock[0]);
        int step = actual * chunkMs / 1000;
        float[] chunk = new float[step];
        long sent = 0;
        for (int c = 0; c < 3 * 15000 / chunkMs + 10; c++) {
            for (int i = 0; i < step; i++) { long k = sent + i; chunk[i] = cyc[(int) (k % per)] + (float) (rnd.nextGaussian() * 0.05); }
            sent += step;
            clock[0] = Math.round(sent * 1000.0 / actual); // мітка часу кінця читання
            in.write(chunk, 0, step);
        }
        Ft8Wsjt d = new Ft8Wsjt();
        List<Ft8Wsjt.Decode> r = d.decodeCycle(got, 32767f);
        d.close();
        int ok = 0;
        StringBuilder s = new StringBuilder();
        for (Ft8Wsjt.Decode x : r) {
            for (int m = 0; m < 3; m++) if (x.text.trim().equals(msgs[m]) && Math.abs(x.freq - hz[m]) < 3 && Math.abs(x.dt) < 0.2) ok++;
            s.append(String.format(Locale.ROOT, " [%s %.1f Гц Δt %.2f]", x.text.trim(), x.freq, x.dt));
        }
        c(String.format(Locale.ROOT, "%d Гц (насправді %d, порції %d мс): поправка %.4f, розшифровано %d/3%s", nominal, actual, chunkMs, in.drift(), ok, s), ok == 3);
    }

    public static void main(String[] a) {
        run(12000, 12000, 20);
        run(48000, 48000, 10);
        run(44100, 44100, 23);
        run(48000, 49000, 10);   // +2,1 %
        run(12000, 12750, 40);   // +6,25 % (як у користувача 06.11)
        run(48000, 46075, 21);   // −4 %
        System.out.println(f == 0 ? "ЗАПИС → 12 кГц: УСІ " + n + " ПЕРЕВІРОК ЗЕЛЕНІ" : "ЗАПИС: ПРОВАЛЕНО " + f + " з " + n);
        System.exit(f == 0 ? 0 : 1);
    }
}
