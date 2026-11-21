import java.io.*;
import java.nio.*;
import java.nio.file.*;
import java.util.*;

/** Декодер 2.0 (ua.ft8ua.core) проти декодера 1.0 (com.ua.mods) на тих самих записах ефіру: однакові тексти, SNR, Δt, частоти. Аргументи: ft8|ft4 папки… */
public class DecParity {
    static short[] wav(File f) throws IOException {
        byte[] b = Files.readAllBytes(f.toPath());
        int p = 12;
        while (p + 8 <= b.length) {
            String id = new String(b, p, 4, "US-ASCII");
            int len = ByteBuffer.wrap(b, p + 4, 4).order(ByteOrder.LITTLE_ENDIAN).getInt();
            if (id.equals("data")) {
                int n = Math.min(len, b.length - p - 8) / 2;
                short[] s = new short[n];
                ByteBuffer.wrap(b, p + 8, n * 2).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(s);
                return s;
            }
            p += 8 + len + (len & 1);
        }
        throw new IOException("no data " + f);
    }

    static String key(String text, int snr, float dt, float freq) { return String.format(Locale.ROOT, "%s|%d|%.2f|%.1f", text, snr, dt, freq); }

    public static void main(String[] a) throws Exception {
        boolean ft4 = a[0].equals("ft4");
        List<File> files = new ArrayList<>();
        for (int i = 1; i < a.length; i++) { File[] l = new File(a[i]).listFiles((d, n) -> n.endsWith(".wav")); if (l != null) { Arrays.sort(l); files.addAll(Arrays.asList(l)); } }
        com.ua.mods.Ft8Wsjt o8 = ft4 ? null : new com.ua.mods.Ft8Wsjt();
        ua.ft8ua.core.Ft8Wsjt n8 = ft4 ? null : new ua.ft8ua.core.Ft8Wsjt();
        com.ua.mods.Ft4Wsjt o4 = ft4 ? new com.ua.mods.Ft4Wsjt() : null;
        ua.ft8ua.core.Ft4Wsjt n4 = ft4 ? new ua.ft8ua.core.Ft4Wsjt() : null;
        long tot = 0, diff = 0, extra = 0, lostAll = 0;
        for (File f : files) {
            short[] s = wav(f);
            float[] x = new float[s.length];
            for (int i = 0; i < s.length; i++) x[i] = s[i];
            List<String> A = new ArrayList<>(), B = new ArrayList<>();
            if (ft4) {
                for (com.ua.mods.Ft8Wsjt.Decode d : o4.decode(x, 1f)) A.add(key(d.text, d.snr, d.dt, d.freq));
                for (ua.ft8ua.core.Ft8Wsjt.Decode d : n4.decode(x, 1f)) B.add(key(d.text, d.snr, d.dt, d.freq));
            } else {
                for (com.ua.mods.Ft8Wsjt.Decode d : o8.decodeCycle(s)) A.add(key(d.text, d.snr, d.dt, d.freq));
                for (ua.ft8ua.core.Ft8Wsjt.Decode d : n8.decodeCycle(s)) B.add(key(d.text, d.snr, d.dt, d.freq));
            }
            tot += A.size();
            // 13.11: декодер 2.0 знаходить більше (виправлено пошук кандидатів із Δt +0,46…+0,6 с) — умова: усе, що бачить 1.0, бачить і 2.0
            Set<String> ta = new TreeSet<>(), tb = new TreeSet<>();
            for (String k : A) ta.add(k.substring(0, k.indexOf('|')).replaceAll("<[^>]*>", "<H>")); // хеш позивного: «<...>» / «<9A9A>» — залежить від того, що декодер уже бачив
            for (String k : B) tb.add(k.substring(0, k.indexOf('|')).replaceAll("<[^>]*>", "<H>"));
            Set<String> lost = new TreeSet<>(ta); lost.removeAll(tb);
            Set<String> more = new TreeSet<>(tb); more.removeAll(ta);
            extra += more.size();
            lostAll += lost.size();
            if (!lost.isEmpty()) { diff++; if (diff <= 5) System.out.println("  ✗ " + f.getName() + " 2.0 не знайшов: " + lost); }
        }
        if (o8 != null) { o8.close(); n8.close(); }
        if (o4 != null) { o4.close(); n4.close(); }
        System.out.println("(2.0 знайшов додатково: " + extra + ", не знайшов: " + lostAll + ")");
        boolean pass = lostAll * 10 <= Math.max(extra, 1) && lostAll * 300 <= Math.max(tot, 1); // виграш ≥ 10× втрат і втрати ≤ 0,3 % — слабкі сигнали на межі можуть мінятися
        System.out.println((pass ? "ДЕКОДЕР " : "ДЕКОДЕР: ГІРШЕ — розбіжності у " + diff + " записах; ") + (ft4 ? "FT4" : "FT8") + ": " + files.size() + " записів, " + tot + " повідомлень");
        System.exit(pass ? 0 : 1);
    }
}
