import ua.ft8ua.core.*;
import java.util.*;
public class Robust {
    public static void main(String[] a) {
        Msg77 m = new Msg77();
        Random r = new Random(42);
        String alpha = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcz0123456789 /<>;+-.?_$#@!\t\u0000ЇЄІАБВГабвг€";
        int crash = 0, n = 0;
        List<String> fx = new ArrayList<>(Arrays.asList(null, "", " ", "<", ">", "<>", "< >", "<<<", "CQ <", "CQ <>", "<A>", "<.>", "$DX K1ABC",
                "$DX", ";", "RR73;", "TU;", "TU; ", "A B C D E F G H I J K L M N O P Q R S T U V W", "КУ UT3UTX KO50", "CQ UT3UTX КО50",
                "\t\tCQ\tUT3UTX KO50", "<UT3UTX K1ABC -10", "UT3UTX> K1ABC", "K1ABC RR73; W9XYZ <> -11", "K1ABC RR73; W9XYZ <...> -11",
                "<...> K1ABC RR73", "CQ <...>", "0", "FFFFFFFFFFFFFFFFFFFFFFFFF", "<PA3XYZ> <> R 590003 IO91NP", "<> <> 590003 IO91NP",
                "CQ_", "CQ_ K1ABC FN42", "/", "//", "K1ABC/ W9XYZ FN42", "/K1ABC W9XYZ FN42", "K1ABC W9XYZ R-", "K1ABC W9XYZ R+", "K1ABC W9XYZ -",
                "K1ABC W9XYZ +99999999999", "K1ABC W9XYZ -2147483648", "K1ABC RR73; W9XYZ <KH1/KH7Z> 99999999999"));
        for (int i = 0; i < 200000; i++) {
            int L = r.nextInt(45);
            StringBuilder b = new StringBuilder();
            for (int k = 0; k < L; k++) b.append(alpha.charAt(r.nextInt(alpha.length())));
            fx.add(b.toString());
        }
        for (String s : fx) {
            n++;
            try {
                Ft8Tx.Prepared p = Ft8Tx.prepare(m, s);
                if (p.tones.length != 79) throw new IllegalStateException("tones " + p.tones.length);
                for (int t : p.tones) if (t < 0 || t > 7) throw new IllegalStateException("tone " + t);
                if (p.c77.length != 77) throw new IllegalStateException("bits");
            } catch (Throwable e) {
                crash++;
                if (crash <= 10) System.out.println("ПАДІННЯ на «" + s + "»: " + e);
            }
        }
        for (int rate : new int[]{8000, 11025, 12000, 16000, 22050, 24000, 32000, 44100, 48000, 96000}) {
            float[] w = Ft8Tx.wave(Ft8Tx.prepare(m, "CQ UT3UTX KO50").tones, 1500, rate);
            float pk = 0; for (float v : w) pk = Math.max(pk, Math.abs(v));
            System.out.println("Сигнал " + rate + " Гц: " + w.length + " відліків, пік " + pk);
        }
        try { Ft8Tx.wave(new int[79], 1500, 44056); System.out.println("44056: без помилки?!"); } catch (IllegalArgumentException e) { System.out.println("44056 Гц: відмова, як і задумано (" + e.getMessage() + ")"); }
        long t0 = System.nanoTime();
        for (int i = 0; i < 20; i++) Ft8Tx.wave(Ft8Tx.prepare(m, "CQ UT3UTX KO50").tones, 1500, 48000);
        System.out.printf("Генерація циклу 48 кГц: %.1f мс%n", (System.nanoTime() - t0) / 20 / 1e6);
        System.out.println("Перевірено рядків: " + n + ", падінь: " + crash);
        System.exit(crash == 0 ? 0 : 1);
    }
}
