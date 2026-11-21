package ua.ft8ua.core;

import java.util.*;

/** Замір Д15 (21.11): синтетичні цикли FT4, станції з годинником, що поспішає (Δt < −0,5 с → ibest < 0), і контроль (Δt ≥ −0,3 с).
 *  Той самий набір розшифровується з d15=false (як WSJT-X) і d15=true. Аргументи: [циклів, типово 60] [seed, типово 1].
 *  Шум білий, SNR — у смузі 2500 Гц (як WSJT-X). Не входить у test_quick (довго). */
public class Ft4Bench {
    static final int SR = 12000, N = 21 * 3456;
    static final float[] DTS = {-0.9f, -0.8f, -0.7f, -0.6f, -0.3f, 0f, 0.3f};

    static String call(Random r) {
        String p = new String[]{"K", "W", "DL", "UT", "UR", "SP", "OK", "G", "F", "I", "EA", "OH"}[r.nextInt(12)];
        return p + r.nextInt(10) + (char) ('A' + r.nextInt(26)) + (char) ('A' + r.nextInt(26)) + (char) ('A' + r.nextInt(26));
    }

    static String grid(Random r) {
        return "" + (char) ('A' + r.nextInt(18)) + (char) ('A' + r.nextInt(18)) + r.nextInt(10) + r.nextInt(10);
    }

    public static void main(String[] a) {
        int cycles = a.length > 0 ? Integer.parseInt(a[0]) : 60;
        Random r = new Random(a.length > 1 ? Long.parseLong(a[1]) : 1);
        Ft4Wsjt old = new Ft4Wsjt(), neu = new Ft4Wsjt();
        old.d15 = false;
        neu.d15 = true;
        int[][] hit = new int[2][DTS.length];
        int[] tot = new int[DTS.length], fals = new int[2];
        long[] ms = new long[2];
        int[] snrHitOld = new int[40], snrHitNew = new int[40], snrTot = new int[40];
        for (int c = 0; c < cycles; c++) {
            float[] x = new float[N];
            double sigma = 0.01;
            for (int i = 0; i < N; i++) x[i] = (float) (r.nextGaussian() * sigma);
            Map<String, Integer> truth = new HashMap<String, Integer>(); // текст → індекс Δt
            Map<String, Integer> truthSnr = new HashMap<String, Integer>();
            int k = 0;
            for (int s = 0; s < 14; s++) { // 14 станцій на цикл, частоти 300…2900 Гц через 180 Гц
                int di = k++ % DTS.length;
                float dt = DTS[di];
                int snr = -22 + r.nextInt(14); // −22…−9 дБ
                String text = "CQ " + call(r) + " " + grid(r);
                int[] it;
                try { it = Ft4Wsjt.tones(text); } catch (Throwable e) { continue; }
                if (it == null) continue;
                float f0 = 300 + s * 180 + r.nextInt(40);
                float[] w = Ft4Wsjt.wave(it, f0, SR);
                double amp = Math.sqrt(2 * sigma * sigma * 2500.0 / (SR / 2.0) * Math.pow(10, snr / 10.0));
                int start = Math.round((0.5f + dt) * SR);
                for (int i = 0; i < w.length; i++) {
                    int j = start + i;
                    if (j >= 0 && j < N) x[j] += (float) (w[i] * amp);
                }
                truth.put(text, di);
                truthSnr.put(text, snr);
                tot[di]++;
                snrTot[snr + 30]++;
            }
            for (int v = 0; v < 2; v++) {
                Ft4Wsjt d = v == 0 ? old : neu;
                long t0 = System.nanoTime();
                List<Ft8Wsjt.Decode> res = d.decode(x, 32767f);
                ms[v] += (System.nanoTime() - t0) / 1000000;
                Set<String> seen = new HashSet<String>();
                for (Ft8Wsjt.Decode o : res) {
                    String t = o.text.trim();
                    if (!seen.add(t)) continue;
                    Integer di = truth.get(t);
                    if (di == null) { fals[v]++; System.out.println("  хибна (" + (v == 0 ? "до" : "після") + "): " + t); continue; }
                    hit[v][di]++;
                    int sn = truthSnr.get(t) + 30;
                    if (v == 0) snrHitOld[sn]++; else snrHitNew[sn]++;
                }
            }
        }
        System.out.println("FT4, циклів " + cycles + ": Δt, с | всього | до (WSJT-X) | після (Д15)");
        int so = 0, sn = 0, st = 0;
        for (int i = 0; i < DTS.length; i++) {
            System.out.printf(Locale.ROOT, "  %+.1f | %d | %d | %d%n", DTS[i], tot[i], hit[0][i], hit[1][i]);
            so += hit[0][i]; sn += hit[1][i]; st += tot[i];
        }
        System.out.println("  разом | " + st + " | " + so + " | " + sn);
        System.out.println("SNR, дБ | всього | до | після");
        for (int i = 0; i < 40; i++) if (snrTot[i] > 0) System.out.println("  " + (i - 30) + " | " + snrTot[i] + " | " + snrHitOld[i] + " | " + snrHitNew[i]);
        System.out.println("хибних: до " + fals[0] + ", після " + fals[1] + "; с/цикл: до " + String.format(Locale.ROOT, "%.2f", ms[0] / 1000.0 / cycles) + ", після " + String.format(Locale.ROOT, "%.2f", ms[1] / 1000.0 / cycles));
    }
}
