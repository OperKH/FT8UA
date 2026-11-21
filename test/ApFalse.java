package ua.ft8ua.core;
import java.util.*;
public class ApFalse {
    public static void main(String[] a) throws Exception {
        Ft8Wsjt d = new Ft8Wsjt();
        d.mycall = "UT3UTX"; d.hiscall = "SP6CA"; d.apOn = true; d.ndepth = 3; d.nfqso = 1500; d.nftx = 1500;
        int N = Integer.parseInt(a[0]), fals = 0, any = 0;
        for (int seed = 0; seed < N; seed++) {
            Random r = new Random(1000 + seed); float[] x = new float[180000];
            for (int i = 0; i < x.length; i++) x[i] = (float) (r.nextGaussian() * 300);
            for (int pr = 0; pr <= 5; pr++) { d.nQSOProgress = pr; for (Ft8Wsjt.Decode q : d.decodeCycle(x.clone(), 1f)) { any++; if (q.text.contains("UT3UTX") || q.text.contains("SP6CA")) { fals++; System.out.println("ХИБНИЙ: " + q.text + " prog " + pr); } } }
        }
        System.out.println("шум " + N + " циклів × 6 кроків: усього декодів " + any + ", хибних з UT3UTX/SP6CA " + fals);
    }
}
