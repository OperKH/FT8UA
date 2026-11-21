package ua.ft8ua.core;
import java.util.*;
public class ApTest {
    public static void main(String[] a) throws Exception {
        String[] msgs = {"UT3UTX SP6CA -15", "UT3UTX SP6CA R-12", "UT3UTX SP6CA RR73", "UT3UTX SP6CA 73"};
        int[] prog = {1, 2, 3, 4};
        Ft8Wsjt d = new Ft8Wsjt();
        d.mycall = "UT3UTX"; d.hiscall = "SP6CA"; d.apOn = true; d.ndepth = 3; d.nfqso = 1500; d.nftx = 1500;
        for (int m = 0; m < msgs.length; m++) for (float snr : new float[]{-24, -25, -26}) {
            int okFix = 0, okOld = 0, N = Integer.parseInt(a[0]);
            for (int seed = 0; seed < N; seed++) {
                Random r = new Random(seed * 31 + m * 7 + (int) snr);
                float sigma = 300f, noise2500 = sigma * sigma * 2500f / 6000f; float[] x = new float[180000];
                for (int i = 0; i < x.length; i++) x[i] = (float) (r.nextGaussian() * sigma);
                Ft8Tx.Prepared p = Ft8Tx.prepare(new Msg77(), msgs[m]);
                float amp = (float) Math.sqrt(2 * noise2500 * Math.pow(10, snr / 10.0));
                float f0 = 1450 + r.nextFloat() * 100; float[] w = Ft8Tx.wave(p.tones, f0, 12000);
                int off = Math.round((0.5f + 0.2f * r.nextFloat()) * 12000);
                for (int i = 0; i < w.length; i++) { int j = off + i; if (j < x.length) x[j] += amp * w[i]; }
                d.nQSOProgress = 2; boolean o1 = false; for (Ft8Wsjt.Decode q : d.decodeCycle(x.clone(), 1f)) if (q.text.trim().equals(msgs[m])) o1 = true;
                d.nQSOProgress = prog[m]; boolean o2 = false; for (Ft8Wsjt.Decode q : d.decodeCycle(x.clone(), 1f)) if (q.text.trim().equals(msgs[m])) o2 = true;
                if (o1) okOld++; if (o2) okFix++;
            }
            System.out.printf(Locale.ROOT, "%-20s %5.0f dB: завжди «рапорт» %d/%d, справжній крок %d/%d%n", msgs[m], snr, okOld, N, okFix, N);
        }
    }
}
