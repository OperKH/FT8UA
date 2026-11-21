import ua.ft8ua.core.cat.Cat;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/**
 * Розбір відповідей трансивера проти зафіксованого еталону test/cat/cat_parse.txt (без збірки 1.0 і стенда).
 * Рядок еталону: «набір частота варіант шматок байти_hex прочитано». Відповіді згенеровано тут (resp) за протоколами;
 * «прочитано» знято з ядра 13.11.2026. «CatParseTest <файл> make» — перезаписати еталон (лише свідомо).
 */
public class CatParseTest {
    static final int[] SETS = {0, 22, 9, 13, 1, 21, 2, 19, 3, 4, 6, 15, 16, 5, 7, 10, 11, 14, 17, 18, 8};
    static final long[] FREQS = {14074000, 7074000, 3573000, 144174000, 50313000, 1840000, 28074000, 432174000};
    static final int[] CHUNKS = {0, 1, 3};

    static int bcd(long v) { return (int) (((v / 10) % 10) << 4 | (v % 10)); }
    static byte[] a(String s) { return s.getBytes(StandardCharsets.US_ASCII); }
    static int crc16(byte[] d, int off, int len) {
        int crc = 0xFFFF;
        for (int i = off; i < off + len; i++) {
            crc ^= (d[i] & 0xFF) << 8;
            for (int k = 0; k < 8; k++) crc = (crc & 0x8000) != 0 ? ((crc << 1) ^ 0x1021) & 0xFFFF : (crc << 1) & 0xFFFF;
        }
        return crc;
    }

    /** Відповідь трансивера з частотою f; alt — інший різновид (передача частоти / IF / VFO B). */
    static byte[] resp(int set, long f, boolean alt) {
        switch (set) {
            case 0: case 22: case 9: case 13: { // Icom CI-V: FE FE E0 civ 03|00 [5 BCD, молодші спершу] FD
                return new byte[]{(byte) 0xFE, (byte) 0xFE, (byte) (alt ? 0x00 : 0xE0), (byte) 0x94, (byte) (alt ? 0x00 : 0x03),
                        (byte) bcd(f), (byte) bcd(f / 100), (byte) bcd(f / 10000), (byte) bcd(f / 1000000), (byte) bcd(f / 100000000), (byte) 0xFD};
            }
            case 1: case 21: { // Yaesu 5 байт: 4 BCD (десятки Гц, старші спершу) + режим
                long v = f / 10;
                return new byte[]{(byte) bcd(v / 1000000), (byte) bcd(v / 10000), (byte) bcd(v / 100), (byte) bcd(v), (byte) (alt ? 0x0A : 0x01)};
            }
            case 8: { // GuoHe: A5×4, довжина, 0x0B, 3 байти, VFO A ×4, VFO B ×4, вибрана VFO, CRC ×2
                byte[] b = new byte[4 + 1 + 13 + 2];
                for (int i = 0; i < 4; i++) b[i] = (byte) 0xA5;
                b[4] = 15; b[5] = 0x0B;
                long fa = alt ? 7000000 : f, fb = alt ? f : 7100000;
                for (int k = 0; k < 4; k++) { b[9 + k] = (byte) (fa >> (24 - 8 * k)); b[13 + k] = (byte) (fb >> (24 - 8 * k)); }
                b[17] = (byte) (alt ? 1 : 0);
                int c = crc16(b, 4, 14);
                b[18] = (byte) (c >> 8); b[19] = (byte) c;
                return b;
            }
            case 2: case 19: case 6: // Yaesu 9 цифр
                return a(alt ? String.format(Locale.ROOT, "IF001%09d+000000C00000;", f) : String.format(Locale.ROOT, "FA%09d;", f));
            case 3: case 4: case 15: case 16: // Yaesu 8 цифр
                return a(alt ? String.format(Locale.ROOT, "IF001%08d+000000C00000;", f) : String.format(Locale.ROOT, "FA%08d;", f));
            case 5: // Kenwood TK-90: CR
                return a(String.format(Locale.ROOT, alt ? "IF%011d     +00000000000000000\r" : "FA%011d\r", f));
            case 11: // Flex: ZZFA
                return a(String.format(Locale.ROOT, alt ? "ZZIF%011d     +00000000000000000;" : "ZZFA%011d;", f));
            default: // Kenwood / Elecraft / truSDX: FA… або IF…
                return a(String.format(Locale.ROOT, alt ? "IF%011d     +00000000000000000;" : "FA%011d;", f));
        }
    }

    static String hex(byte[] b) { StringBuilder s = new StringBuilder(); for (byte x : b) s.append(String.format("%02X", x & 0xFF)); return s.toString(); }
    static byte[] unhex(String h) { byte[] b = new byte[h.length() / 2]; for (int i = 0; i < b.length; i++) b[i] = (byte) Integer.parseInt(h.substring(2 * i, 2 * i + 2), 16); return b; }

    static long parse(int set, byte[] b, int chunk) {
        Cat c = new Cat(set, 0x94, Cat.PTT_CAT, new Cat.Link() { public void write(byte[] x) { } public void setRts(boolean on) { } public void setDtr(boolean on) { } });
        if (chunk == 0) c.onData(b); else for (int i = 0; i < b.length; i += chunk) c.onData(Arrays.copyOfRange(b, i, Math.min(b.length, i + chunk)));
        return c.freq();
    }

    public static void main(String[] a) throws Exception {
        if (a.length > 1 && a[1].equals("make")) {
            List<String> out = new ArrayList<>();
            out.add("# CAT 2.0: еталон розбору відповідей (набір частота варіант шматок байти_hex прочитано). Знято з ядра 13.11.2026. Перезапис: CatParseTest <файл> make");
            for (int set : SETS) for (long f : FREQS) for (int alt = 0; alt < 2; alt++) for (int ch : CHUNKS) {
                byte[] b = resp(set, f, alt == 1);
                out.add(set + " " + f + " " + alt + " " + ch + " " + hex(b) + " " + parse(set, b, ch));
            }
            Files.write(Paths.get(a[0]), out, StandardCharsets.UTF_8);
            System.out.println("CAT-РОЗБІР: еталон записано, рядків " + (out.size() - 1));
            return;
        }
        int n = 0, bad = 0, right = 0;
        for (String l : Files.readAllLines(Paths.get(a[0]), StandardCharsets.UTF_8)) {
            if (l.isEmpty() || l.startsWith("#")) continue;
            String[] p = l.trim().split(" ");
            int set = Integer.parseInt(p[0]), ch = Integer.parseInt(p[3]);
            long f = Long.parseLong(p[1]), want = Long.parseLong(p[5]);
            byte[] b = unhex(p[4]);
            long got = parse(set, b, ch);
            n++;
            if (got == f) right++;
            if (got != want) { bad++; if (bad <= 25) System.out.println("  ✗ " + l + " → " + got); }
            // відповідь, яку генерує тест, не змінилась (інакше еталон застарів)
            if (!hex(resp(set, f, p[2].equals("1"))).equals(p[4])) { bad++; System.out.println("  ✗ генератор відповіді змінився: " + l); }
        }
        System.out.println("  прочитано правильно: " + right + " з " + n);
        System.out.println(bad == 0 && n > 0 ? "CAT-РОЗБІР: УСІ " + n + " ВИПАДКІВ ЯК В ЕТАЛОНІ" : "CAT-РОЗБІР: ПРОБЛЕМ " + bad + " з " + n);
        System.exit(bad == 0 && n > 0 ? 0 : 1);
    }
}
