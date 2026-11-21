import ua.ft8ua.core.*;

import java.io.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** Золотий тест етапу 1: ядро FT8UA 2.0 проти WSJT-X (ref77). Аргументи: corpus.txt ref.txt папка_з_wave */
public class Golden {
    static String rtrim(String s) { int e = s.length(); while (e > 0 && s.charAt(e - 1) == ' ') e--; return s.substring(0, e); }
    static String bits(int[] c) { StringBuilder b = new StringBuilder(); for (int v : c) b.append(v); return b.toString(); }
    static String tones(int[] t) { StringBuilder b = new StringBuilder(); for (int v : t) b.append(v); return b.toString(); }

    public static void main(String[] a) throws Exception {
        List<String> corpus = Files.readAllLines(Paths.get(a[0]), StandardCharsets.UTF_8);
        List<String> ref = Files.readAllLines(Paths.get(a[1]), StandardCharsets.UTF_8);
        String dir = a.length > 2 ? a[2] : ".";
        Msg77 m = new Msg77();
        int nUb = 0, ri = 0, n = 0, bad = 0, nM = 0, nH = 0, nW = 0;
        Map<String, Integer> byType = new TreeMap<>();
        for (String line : corpus) {
            String r = ref.get(ri++);
            n++;
            String[] f = r.split("\\|", -1);
            if (line.startsWith("C ")) { m.setMyCall(line.substring(2)); continue; }
            if (line.startsWith("D ")) { m.setDxCall(line.substring(2)); continue; }
            if (line.startsWith("M ")) {
                nM++;
                String text = line.substring(2);
                Ft8Tx.Prepared p = Ft8Tx.prepare(m, text);
                String[] in = f[2].trim().split("\\s+");
                int ri3 = Integer.parseInt(in[0]), rn3 = Integer.parseInt(in[1]);
                String rbits = f[3], rsent = rtrim(f[4]), rtones = f[5];
                String jbits = p.ok() ? bits(p.c77) : "0".repeat(77);
                String jsent = p.ok() ? p.sent : "*** bad message ***";
                String jtones = tones(p.tones);
                List<String> diff = new ArrayList<>();
                if (p.i3 != ri3 || p.n3 != rn3) diff.add("i3/n3 " + p.i3 + "." + p.n3 + " ≠ " + ri3 + "." + rn3);
                if (!jbits.equals(rbits)) diff.add("біти");
                if (!jsent.equals(rsent)) diff.add("текст «" + jsent + "» ≠ «" + rsent + "»");
                if (!jtones.equals(rtones)) diff.add("тони");
                String key = ri3 + "." + rn3;
                byType.merge(key, 1, Integer::sum);
                // Невизначена поведінка WSJT-X (неініціалізовані змінні у pack77_3/pack77_4): там у бітах сміття
                // від попереднього повідомлення. FT8UA шле такі тексти вільним текстом — так кореспондент хоч щось прочитає.
                boolean ub = p.i3 == 0 && p.n3 == 0 && ((ri3 == 4 && text.indexOf('<') < 0 && !text.trim().toUpperCase().startsWith("CQ "))
                        || (ri3 == 3 && rsent.startsWith("*** bad"))
                        || (ri3 == 3 && text.trim().matches("(?s).* 5[01]9 \\S+"))); // звіт 5[01]9: номер у WSJT-X не ініціалізовано
                if (!diff.isEmpty() && ub) { nUb++; if (nUb <= 8) System.out.println("UB WSJT-X «" + text + "»: WSJT-X «" + rsent + "», FT8UA вільним текстом «" + jsent + "»"); }
                else if (!diff.isEmpty()) {
                    bad++;
                    if (bad <= 40) System.out.println("РІЗНИЦЯ «" + text + "»: " + String.join("; ", diff));
                }
            } else if (line.startsWith("H ")) {
                nH++;
                String rest = line.substring(2);
                int k = rest.indexOf('|');
                String[] h = rest.substring(0, k).trim().split("\\s+");
                String text = rest.substring(k + 1);
                Msg77.Packed p = m.pack77(text, Integer.parseInt(h[0]), Integer.parseInt(h[1]));
                String sent = m.unpack77(p.c77, 0);
                String rbits = f[3], rsent = rtrim(f[4]);
                boolean ok = bits(p.c77).equals(rbits) && rsent.equals(sent == null ? "" : sent);
                if (!ok) { bad++; System.out.println("РІЗНИЦЯ (підказка) «" + text + "»: біти " + bits(p.c77).equals(rbits) + ", текст «" + sent + "» / «" + rsent + "»"); }
            } else if (line.startsWith("W ") || line.startsWith("X ")) {
                int rate = line.startsWith("X ") ? 48000 : 12000;
                nW++;
                String rest = line.substring(2);
                int k = rest.indexOf('|');
                float f0 = Float.parseFloat(rest.substring(0, k));
                String text = rest.substring(k + 1);
                Ft8Tx.Prepared p = Ft8Tx.prepare(m, text);
                if (!tones(p.tones).equals(f[3])) { bad++; System.out.println("РІЗНИЦЯ тонів сигналу «" + text + "»"); }
                float[] jw = Ft8Tx.wave(p.tones, f0, rate);
                byte[] raw = Files.readAllBytes(Paths.get(dir, f[1]));
                FloatBuffer fb = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer();
                float[] rw = new float[fb.remaining()];
                fb.get(rw);
                double maxd = 0, se = 0, sr = 0;
                for (int i = 0; i < rw.length; i++) { double d = Math.abs(jw[i] - rw[i]); maxd = Math.max(maxd, d); se += d * d; sr += rw[i] * rw[i]; }
                boolean ok = jw.length == rw.length && maxd < 1e-3;
                System.out.printf(Locale.US, "Сигнал «%s» f0=%.2f, " + rate + " Гц: відліків %d/%d, макс. різниця %.2e, похибка %.1f дБ — %s%n",
                        text, f0, jw.length, rw.length, maxd, 10 * Math.log10(se / sr + 1e-30), ok ? "OK" : "РІЗНИЦЯ");
                if (!ok) bad++;
            }
        }
        System.out.println("Невизначена поведінка WSJT-X (у FT8UA — вільний текст): " + nUb);
        System.out.println("Повідомлень: " + nM + ", з підказкою: " + nH + ", сигналів: " + nW + "; типи (i3.n3 → кількість): " + byType);
        System.out.println(bad == 0 ? "УСЕ ЗБІГАЄТЬСЯ З WSJT-X" : "РОЗБІЖНОСТЕЙ: " + bad);
        System.exit(bad == 0 ? 0 : 1);
    }
}
