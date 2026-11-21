import ua.ft8ua.core.cat.Cat;
import java.nio.file.*;
import java.util.*;

/** CAT 2.0 проти зафіксованого еталону (test/cat/cat_cmds.txt): ті самі байти для кожного набору команд, режиму PTT і дії. Без збірки 1.0. */
public class CatTest {
    static final List<String> log = new ArrayList<>();
    static String hex(byte[] b) { StringBuilder s = new StringBuilder(); for (byte x : b) s.append(String.format("%02X", x & 0xFF)); return s.toString(); }
    public static void main(String[] a) throws Exception {
        // Еталон: test/cat/cat_cmds.txt — знято один раз з ядра 2.0 (13.11.2026; тоді збігалось з 1.0 байт у байт).
        // «CatTest <файл> make» — перезаписати еталон з поточного ядра (лише свідомо, після перевірки в ефірі).
        boolean make = a.length > 1 && a[1].equals("make");
        Map<String, String> gold = new LinkedHashMap<>();
        List<String> out = new ArrayList<>();
        if (!make) for (String l : Files.readAllLines(Paths.get(a[0]))) {
            if (l.isEmpty() || l.startsWith("#")) continue;
            int c = l.indexOf(':');
            gold.put(l.substring(0, c), l.substring(c + 1).trim());
        }
        int bad = 0, n = 0;
        long[] freqs = {14074000, 7074000, 3573000, 144174000, 50313000, 1840000, 28074000};
        int[] sets = {0, 22, 1, 21, 2, 19, 3, 4, 5, 6, 7, 8, 9, 10, 11, 13, 14, 15, 16, 17, 18};
        for (int set : sets) for (String mode : new String[]{"CAT", "RTS"}) {
            Cat cat = new Cat(set, 0x94, mode.equals("CAT") ? Cat.PTT_CAT : Cat.PTT_RTS, new Cat.Link() {
                public void write(byte[] b) { log.add("TX " + hex(b)); }
                public void setRts(boolean on) { log.add("RTS " + (on ? "ON" : "OFF")); }
                public void setDtr(boolean on) { log.add("DTR " + (on ? "ON" : "OFF")); }
            });
            Map<String, Runnable> acts = new LinkedHashMap<>();
            for (long f : freqs) acts.put("FREQ " + f, () -> cat.setFreq(f));
            acts.put("USB", cat::setUsbMode);
            acts.put("PTT ON", () -> cat.ptt(true));
            acts.put("PTT OFF", () -> cat.ptt(false));
            acts.put("READ", cat::readFreq);
            for (Map.Entry<String, Runnable> e : acts.entrySet()) {
                log.clear();
                e.getValue().run();
                String got = String.join(" ; ", log), key = set + " " + mode + " " + e.getKey(), want = gold.get(key);
                n++;
                if (make) { out.add(key + ": " + got); continue; }
                if (!got.equals(want)) { bad++; if (bad <= 25) System.out.println("  ✗ " + key + "\n      еталон: " + want + "\n      2.0: " + got); }
            }
        }
        // таблиця моделей: кожен кабельний набір перевірено вище; мережеві (12, 20) — окремий етап
        Set<Integer> tested = new HashSet<>(); for (int s : sets) tested.add(s);
        int rigs = 0;
        for (ua.ft8ua.core.cat.Rigs.Rig r : ua.ft8ua.core.cat.Rigs.all()) {
            rigs++; n++;
            boolean ok = tested.contains(r.set) || r.set == Cat.FLEX_NETWORK || r.set == Cat.XIEGU_6100_NET;
            if (r.name.toUpperCase().contains("FT8CN")) ok = false;
            if (!ok) { bad++; System.out.println("  ✗ модель " + r.name + " набір " + r.set); }
        }
        ua.ft8ua.core.cat.Rigs.Rig x = ua.ft8ua.core.cat.Rigs.byName("ICOM IC-7300");
        n++; if (rigs != 88 || x == null || x.civ != 0x94 || x.baud != 115200) { bad++; System.out.println("  ✗ таблиця моделей: " + rigs); }
        if (make) {
            out.add(0, "# CAT 2.0: еталон команд (набір режим_PTT дія: байти в порт / лінії). Знято з ядра 13.11.2026 (= 1.0 байт у байт). Перезапис: CatTest <файл> make");
            Files.write(Paths.get(a[0]), out, java.nio.charset.StandardCharsets.UTF_8);
            System.out.println("CAT: еталон записано, рядків " + (out.size() - 1));
            System.exit(0);
        }
        System.out.println(bad == 0 ? "CAT: УСІ " + n + " КОМАНД ЗБІГАЮТЬСЯ З ЕТАЛОНОМ БАЙТ У БАЙТ" : "CAT: РОЗБІЖНОСТЕЙ " + bad + " з " + n);
        System.exit(bad == 0 ? 0 : 1);
    }
}
