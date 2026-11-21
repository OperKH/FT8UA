import ua.ft8ua.core.*;

import java.util.*;

/** Автопілот (черга B2…): рішення QsoEngine на розшифровках одного циклу, без ефіру. Мій слот — 0, чужі — 1. */
public class AutopilotTest {
    static long clock = 1_800_000_000_000L;
    static int fails = 0, n = 0;
    static void check(String w, boolean ok, String got) { n++; if (!ok) fails++; System.out.println((ok ? "  ✓ " : "  ✗ ") + w + (ok ? "" : " → " + got)); }

    static final class Stub implements QsoEngine.Env {
        final Set<String> worked = new HashSet<String>(), today = new HashSet<String>(), otherBand = new HashSet<String>();
        final Map<String, String> cont = new HashMap<String, String>();
        final Map<String, Integer> rare = new HashMap<String, Integer>();
        public int rarity(String c) { Integer r = rare.get(c); return r == null ? -1 : r; }
        public long now() { return clock; }
        Block blk = null; // черга 24: справжній фільтр (приховані + полювання), якщо задано
        public boolean excluded(String c) { return blk != null && blk.blocked(c); }
        public boolean huntSkip(String c) { return blk != null && blk.huntSkip(c); }
        public boolean worked(String c) { return worked.contains(c); }
        public boolean workedOtherBand(String c) { return otherBand.contains(c); }
        public boolean workedTodayOnBand(String c) { return today.contains(c); }
        public String continent(String c) { return cont.get(c); }
        final Map<String, Long> heardAt = new HashMap<String, Long>();
        final Map<String, Integer> heardSnr = new HashMap<String, Integer>();
        public long heardMeAt(String c) { Long t = heardAt.get(c); return t == null ? 0 : t; }
        public int heardSnr(String c) { Integer v = heardSnr.get(c); return v == null ? -99 : v; }
        public String gridOf(String c) { return ""; }
        public boolean loggedRecently(String c, long b, String m, long now) { return false; }
        public void logQso(QsoEngine.Qso q) { today.add(q.call); }
    }

    static final Map<QsoEngine, Stub> STUBS = new HashMap<QsoEngine, Stub>();
    static Object stubOf(QsoEngine e) { return STUBS.get(e); }
    static QsoEngine eng(boolean auto) {
        Stub s0 = new Stub();
        QsoEngine e = new QsoEngine(s0);
        STUBS.put(e, s0);
        e.myCall = "UT3UTX"; e.myGrid = "KO50"; e.txHz = 1500; e.autopilot = auto;
        e.setActivated(true); e.cq(1); // мій слот 0
        return e;
    }

    /** Один чужий цикл (слот 1) з повідомленнями; «текст@snr» — свій рівень сигналу. */
    static void cyc(QsoEngine e, String... texts) {
        List<Rx> l = new ArrayList<Rx>();
        int f = 900;
        for (String t : texts) { int at = t.indexOf('@'); l.add(new Rx(at < 0 ? t : t.substring(0, at), at < 0 ? -10 : Integer.parseInt(t.substring(at + 1)), 0.1f, f += 150, 1, e.band, false)); }
        e.onCycle(1, l);
        clock += 30000;
    }

    /** Довести QSO з DL1AA до кроку o (1 — мій виклик з локатором … 4 — мій RR73). */
    static QsoEngine at(int o, boolean auto) {
        QsoEngine e = eng(auto);
        cyc(e, "CQ DL1AA JO50");
        if (!auto) e.callStation(new Rx("CQ DL1AA JO50", -10, 0.1f, 1050, 1, e.band, false));
        if (o >= 2) cyc(e, "UT3UTX DL1AA JO50");
        if (o >= 3) cyc(e, "UT3UTX DL1AA -10");
        if (o >= 4) cyc(e, "UT3UTX DL1AA R-08");
        return e;
    }

    static Cty cty() {
        try {
            java.nio.file.Path d = java.nio.file.Paths.get(AutopilotTest.class.getProtectionDomain().getCodeSource().getLocation().toURI()).getParent().resolve("assets");
            if (!java.nio.file.Files.exists(d.resolve("ua_cty.dat"))) d = java.nio.file.Paths.get("assets");
            return Cty.load(java.nio.file.Files.readAllBytes(d.resolve("ua_cty.dat")), java.nio.file.Files.readAllBytes(d.resolve("ua_cty_adif.txt")), java.nio.file.Files.readAllBytes(d.resolve("ua_countries.txt")));
        } catch (Exception x) { throw new RuntimeException("cty: " + x); }
    }

    /** Черга 24: полювання «лише ці країни / префікси». */
    static void hunt() {
        System.out.println("Полювання: лише ці країни / префікси");
        Cty cty = cty();
        int ja = cty.dxcc("JA1ABC"), vk = cty.dxcc("VK2ABC");
        check("cty: JA і VK розпізнано", ja > 0 && vk > 0 && ja != vk, ja + " " + vk);
        Block b = new Block(cty);
        b.huntOn = true; b.huntDxcc = new HashSet<Integer>(Arrays.asList(ja));
        QsoEngine e = eng(true); ((Stub) stubOf(e)).blk = b;
        cyc(e, "CQ DL1AA JO50@5", "CQ JA1ABC PM95@-15");
        check("CQ з країни зі списку (JA) — кличемо, а не гучнішого DL", "JA1ABC".equals(e.target()) && e.order() == 1, e.target() + " " + e.order());
        e = eng(true); ((Stub) stubOf(e)).blk = b;
        cyc(e, "CQ DL1AA JO50@5", "CQ OK1ZZ JO70@0");
        check("CQ лише з інших країн — нікого не кличемо (CQ)", "CQ".equals(e.target()), e.target() + " " + e.order());
        e = eng(true); ((Stub) stubOf(e)).blk = b;
        cyc(e, "UT3UTX DL1AA JO50@5");
        check("нас кличе станція не зі списку — не відповідаємо", "CQ".equals(e.target()), e.target() + " " + e.order());
        e = eng(true); ((Stub) stubOf(e)).blk = b;
        cyc(e, "UT3UTX DL1AA JO50@5", "UT3UTX JA1ABC PM95@-18");
        check("кличуть DL і JA — відповідаємо JA (зі списку)", "JA1ABC".equals(e.target()), e.target());
        e = eng(false); ((Stub) stubOf(e)).blk = b;
        cyc(e, "UT3UTX DL1AA JO50@5");
        check("без автопілота (ручний режим) — відповідаємо як раніше", "DL1AA".equals(e.target()), e.target());
        e = eng(true); ((Stub) stubOf(e)).blk = b;
        e.callStation(new Rx("CQ OK1ZZ JO70", -10, 0.1f, 1050, 1, e.band, false));
        check("ручний виклик станції не зі списку — не обмежено", "OK1ZZ".equals(e.target()), e.target());
        Block p = new Block(cty);
        p.huntOn = true; p.huntPrefixes = Arrays.asList("VK", "ZL");
        e = eng(true); ((Stub) stubOf(e)).blk = p;
        cyc(e, "CQ DL1AA JO50@5", "CQ ZL1XYZ RF72@-16");
        check("префікс зі списку (ZL) — кличемо", "ZL1XYZ".equals(e.target()), e.target());
        Block h = new Block(cty);
        h.huntOn = true; h.huntDxcc = new HashSet<Integer>(Arrays.asList(ja)); h.hiddenPrefixes = Arrays.asList("JA1");
        e = eng(true); ((Stub) stubOf(e)).blk = h;
        cyc(e, "CQ JA1ABC PM95@-5", "CQ JA7XYZ QM07@-15");
        check("приховані мають пріоритет: JA1 приховано — кличемо JA7", "JA7XYZ".equals(e.target()), e.target());
        Block z = new Block(cty);
        z.huntOn = true; // порожній список — вимкнено
        e = eng(true); ((Stub) stubOf(e)).blk = z;
        cyc(e, "CQ DL1AA JO50@5", "CQ JA1ABC PM95@-15");
        check("порожній список — як раніше (гучніший DL)", "DL1AA".equals(e.target()), e.target());
        e = eng(true); ((Stub) stubOf(e)).blk = z;
        cyc(e, "UT3UTX DL1AA JO50@5");
        check("порожній список — відповідаємо всім", "DL1AA".equals(e.target()), e.target());
        Block off = new Block(cty);
        off.huntDxcc = new HashSet<Integer>(Arrays.asList(ja)); // список є, перемикач вимкнено
        e = eng(true); ((Stub) stubOf(e)).blk = off;
        cyc(e, "CQ DL1AA JO50@5", "CQ JA1ABC PM95@-15");
        check("перемикач вимкнено — як раніше", "DL1AA".equals(e.target()), e.target());
    }

    public static void main(String[] a) {
        System.out.println("B2: ціль почала QSO з іншим — автопілот одразу відпускає");
        String[] what = {"", "мій виклик (локатор)", "мій рапорт", "мій R+рапорт", "мій RR73"};
        String[][] busy = {{}, {"SP9XX DL1AA JO50"}, {"SP9XX DL1AA -05"}, {"SP9XX DL1AA R-07"}, {"SP9XX DL1AA JO50"}};
        for (int o = 1; o <= 4; o++) {
            QsoEngine e = at(o, true);
            check("крок " + o + " (" + what[o] + "): ціль DL1AA, крок " + e.order(), "DL1AA".equals(e.target()) && e.order() == o, e.target() + " " + e.order());
            cyc(e, busy[o][0], "CQ OK1ZZ JO70");
            check("крок " + o + ": DL1AA → " + busy[o][0].split(" ")[0] + " — відпущено, наступна ціль OK1ZZ", "OK1ZZ".equals(e.target()) && e.order() == 1, e.target() + " " + e.order());
        }
        QsoEngine e = at(1, true);
        cyc(e, "SP9XX DL1AA JO50");
        check("немає кого кликати — повертається до CQ", "CQ".equals(e.target()) && e.order() == 6, e.target() + " " + e.order());
        e = at(2, true);
        cyc(e, "SP9XX DL1AA RR73");
        check("RR73 іншому (кінець чужого QSO) — не відпускає", "DL1AA".equals(e.target()), e.target() + " " + e.order());
        e = at(2, true);
        cyc(e, "CQ DL1AA JO50");
        check("ціль дає CQ — не відпускає", "DL1AA".equals(e.target()), e.target() + " " + e.order());
        e = at(2, true);
        cyc(e, "SP9XX DL1AA -05", "UT3UTX DL1AA -10");
        check("ціль відповідає і нам (кілька потоків) — веде QSO з нами", "DL1AA".equals(e.target()) && e.order() == 3, e.target() + " " + e.order());
        e = at(2, false);
        cyc(e, "SP9XX DL1AA -05", "CQ OK1ZZ JO70");
        check("без автопілота (вибрав оператор) — ціль лишається", "DL1AA".equals(e.target()), e.target() + " " + e.order());
        System.out.println("B7: кореспондент повторює попереднє (нас не прийняв)");
        e = at(2, true);
        cyc(e, "UT3UTX DL1AA JO50");
        check("ще раз локатор — повтор 1", e.theyRepeat() == 1 && e.order() == 2, "" + e.theyRepeat());
        cyc(e, "UT3UTX DL1AA JO50");
        check("ще раз — повтор 2", e.theyRepeat() == 2, "" + e.theyRepeat());
        cyc(e, "UT3UTX DL1AA -10");
        check("прийшов рапорт — QSO іде, повторів 0", e.theyRepeat() == 0 && e.order() == 3, e.theyRepeat() + " " + e.order());
        System.out.println("B5: на мій CQ кличуть кілька — найрідкісніший");
        e = eng(false); Stub st = (Stub) stubOf(e);
        st.rare.put("DL1AA", 0); st.rare.put("ZS6ABC", 4); st.rare.put("SP9XX", 3);
        cyc(e, "UT3UTX DL1AA JO50@5", "UT3UTX ZS6ABC KG33@-18", "UT3UTX SP9XX JO90@0");
        check("нова країна (ZS6, −18 дБ) раніше за сильніших уже зроблених", "ZS6ABC".equals(e.target()), e.target());
        e = eng(false); st = (Stub) stubOf(e);
        st.rare.put("DL1AA", 0); st.rare.put("SP9XX", 3); st.rare.put("OK1XX", 1);
        cyc(e, "UT3UTX SP9XX JO90@-15", "UT3UTX OK1XX JO70@0", "UT3UTX DL1AA JO50@5");
        check("нова на діапазоні раніше за новий позивний і вже зроблений", "SP9XX".equals(e.target()), e.target());
        e = eng(false); st = (Stub) stubOf(e);
        st.rare.put("DL1AA", 1); st.rare.put("OK1XX", 1);
        cyc(e, "UT3UTX DL1AA JO50@-12", "UT3UTX OK1XX JO70@-3");
        check("однаково рідкісні — сильніший", "OK1XX".equals(e.target()), e.target());
        e = eng(false);
        cyc(e, "UT3UTX DL1AA JO50@-9", "UT3UTX OK1XX JO70@-9");
        check("однаково й однаковий сигнал — новіший (останній у циклі), як раніше", "OK1XX".equals(e.target()), e.target());
        System.out.println("B1: перевага тим, хто чув нас сильно й нещодавно (PSK)");
        {
            QsoEngine p1 = eng(true); Stub s1 = (Stub) stubOf(p1);
            s1.heardAt.put("SP2BB", clock - 5 * 60000L); s1.heardSnr.put("SP2BB", -8);
            cyc(p1, "CQ DL1AA JO50@-5", "CQ SP2BB JO93@-14");
            check("чув нас −8 дБ 5 хв тому — обрано його, а не гучнішого без PSK", "SP2BB".equals(p1.target()), p1.target());
        }
        {
            QsoEngine p2 = eng(true); Stub s2 = (Stub) stubOf(p2);
            s2.heardAt.put("SP2BB", clock - 5 * 60000L); s2.heardSnr.put("SP2BB", -8);
            s2.heardAt.put("OK1CC", clock - 5 * 60000L); s2.heardSnr.put("OK1CC", -22);
            cyc(p2, "CQ OK1CC JN79@-10", "CQ SP2BB JO93@-10");
            check("обидва чули нас: сильніший прийом (−8) важить більше, ніж слабкий (−22)", "SP2BB".equals(p2.target()), p2.target());
        }
        System.out.println("Ж2: станцію, що не відповіла на жоден виклик, автопілот не кличе 30 хв");
        {
            QsoEngine g = eng(true);
            cyc(g, "CQ DL1AA JO50");
            check("кличемо DL1AA", "DL1AA".equals(g.target()) && g.order() == 1, g.target() + " " + g.order());
            for (int i = 0; i < 30 && "DL1AA".equals(g.target()); i++) cyc(g, "CQ OK1ZZ JO70@-25");
            check("DL1AA мовчить — відпущено", !"DL1AA".equals(g.target()), g.target());
            g.toCq(); clock += 20 * 60000L;
            cyc(g, "CQ DL1AA JO50");
            check("через 20 хв DL1AA знову дає CQ — не кличемо", !"DL1AA".equals(g.target()), g.target());
            g.toCq(); clock += 12 * 60000L;
            cyc(g, "CQ DL1AA JO50");
            check("через 32 хв — кличемо знову", "DL1AA".equals(g.target()), g.target());
        }
        hunt();
        System.out.println(fails == 0 ? "АВТОПІЛОТ: УСІ " + n + " ПЕРЕВІРОК ЗЕЛЕНІ" : "АВТОПІЛОТ: ПРОВАЛЕНО " + fails + " з " + n);
        System.exit(fails == 0 ? 0 : 1);
    }
}
