package ua.ft8ua.core;

import java.util.*;

/** 29.11 (тестер, SDR): «Прийом від 100 Гц» — станції на 120–190 Гц розшифровуються лише з nfa = 100;
 *  типові 200 Гц — як було (нижче 200 нічого); решта смуги однакова; на чистому шумі 100 Гц не додає хибних. */
public class RxLoTest {
    static int fails = 0, n = 0;
    static void check(String w, boolean ok, Object got) { n++; if (!ok) fails++; System.out.println((ok ? "  ✓ " : "  ✗ ") + w + (ok ? "" : " → " + got)); }

    static float[] air(String[] msgs, float[] f0, double snrDb, long seed, boolean sig) {
        Msg77 m = new Msg77();
        Random rnd = new Random(seed);
        float[] cyc = new float[15 * 12000];
        double s = Math.pow(10, snrDb / 20.0);
        if (sig) for (int i = 0; i < msgs.length; i++) {
            float[] w = Ft8Tx.wave(Ft8Tx.prepare(m, msgs[i]).tones, f0[i], 12000);
            for (int k = 0; k < w.length && 6000 + k < cyc.length; k++) cyc[6000 + k] += (float) (s * w[k]);
        }
        double sigma = Math.sqrt(0.5 * 6000.0 / 2500.0);
        for (int k = 0; k < cyc.length; k++) cyc[k] += (float) (sigma * rnd.nextGaussian());
        float peak = 0;
        for (float v : cyc) peak = Math.max(peak, Math.abs(v));
        for (int k = 0; k < cyc.length; k++) cyc[k] *= 20000f / peak;
        return cyc;
    }

    static Set<String> dec(float[] x, int nfa) {
        Ft8Wsjt d = new Ft8Wsjt();
        d.nfa = nfa;
        d.ndepth = 3;
        Set<String> r = new TreeSet<String>();
        for (Ft8Wsjt.Decode q : d.decodeCycle(x, 32767f)) r.add(q.text.trim() + " @" + Math.round(q.freq));
        return r;
    }

    static int below(Set<String> s, int hz) { int c = 0; for (String t : s) if (Integer.parseInt(t.substring(t.lastIndexOf('@') + 1)) < hz) c++; return c; }

    public static void main(String[] a) {
        String[] msgs = {"CQ UT3UTX KO50", "K1ABC UR5ABC KN29", "CQ DL1AB JO62", "UT3UTX K1ABC FN42", "CQ SP9XY KN09"};
        float[] f0 = {120, 150, 180, 1500, 2900};
        float[] x = air(msgs, f0, -12, 7, true);
        Set<String> d200 = dec(x, 200), d100 = dec(x, 100);
        check("200 Гц (типово): нижче 200 Гц нічого", below(d200, 200) == 0, d200);
        check("100 Гц: усі 3 станції на 120–180 Гц", below(d100, 200) == 3, d100);
        Set<String> hi200 = new TreeSet<String>(), hi100 = new TreeSet<String>();
        for (String t : d200) if (below(Collections.singleton(t), 200) == 0) hi200.add(t);
        for (String t : d100) if (below(Collections.singleton(t), 200) == 0) hi100.add(t);
        check("1500 і 2900 Гц — однаково з обома межами", hi200.equals(hi100) && hi200.size() == 2, hi200 + " / " + hi100);
        int f2 = 0, f1 = 0;
        for (long seed = 11; seed < 17; seed++) { float[] z = air(msgs, f0, 0, seed, false); f2 += dec(z, 200).size(); f1 += dec(z, 100).size(); }
        check("чистий шум, 6 циклів: 100 Гц не додає хибних (" + f2 + " / " + f1 + ")", f1 <= f2, f2 + " / " + f1);
        System.out.println(fails == 0 ? "ПРИЙОМ ВІД 100 ГЦ: УСІ " + n + " ПЕРЕВІРОК ЗЕЛЕНІ" : "ПРИЙОМ ВІД 100 ГЦ: ✗ " + fails + " з " + n);
        System.exit(fails == 0 ? 0 : 1);
    }
}
