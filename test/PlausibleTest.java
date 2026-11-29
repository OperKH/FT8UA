package ua.ft8ua.core;

import java.nio.file.*;

/** Неправдоподібні слабкі декоди (ClockFix.implausible): фантоми з ефіру відсіяно, справжні лишаються. Аргументи: тека assets [файл рядків — лише показати відсіяне]. */
public class PlausibleTest {
    static int f = 0, n = 0;
    static void c(String w, boolean ok) { n++; if (!ok) f++; System.out.println((ok ? "  ✓ " : "  ✗ ") + w); }
    static Rx rx(String t, boolean weak) { return new Rx(t, -15, 0, 1500, 0, 14074000, weak); }

    public static void main(String[] a) throws Exception {
        Path d = Paths.get(a[0]);
        Cty cy = Cty.load(Files.readAllBytes(d.resolve("ua_cty.dat")), Files.readAllBytes(d.resolve("ua_cty_adif.txt")), Files.readAllBytes(d.resolve("ua_countries.txt")));
        c("довідник країн", cy.loaded());
        String[] bad = {"UT5ERZ EK2MMF/R NC39", "UT5ERZ A98FPV/R R AQ76", "UT5ERZ A98FPV R AQ76", "UR4CU M51MRD/R DG42", "3C8GI/R XE1BCZ/R AP28", "BH5JNM/P IL9UOD/P RN83", "UT3UTX 9J2VTO NE17"};
        for (String t : bad) { c("відсіяно: " + t, ClockFix.implausible(cy, rx(t, true))); c("не слабкий лишається: " + t, !ClockFix.implausible(cy, rx(t, false))); }
        String[] good = {"CQ IT9GJK/P JM77", "F4NKP IT9GJK/P RR73", "UT0TST EA8/DL1ABC IL18", "UT0TST DL1ABC/P R JO31", "UT0TST DL1ABC R JO31", "UT0TST W9XYZ/R EN37", "UT0TST W1AW/MM", "UT0TST DL1ABC/P R-12", "UT0TST DL1ABC R 579 0013"};
        for (String t : good) c("лишається: " + t, !ClockFix.implausible(cy, rx(t, true)));
        if (a.length > 1) {
            int all = 0;
            for (String t : Files.readAllLines(Paths.get(a[1]))) { all++; if (ClockFix.implausible(cy, rx(t, true))) System.out.println("ВІДСІЯНО " + t); }
            System.out.println("рядків " + all);
        }
        System.out.println(f == 0 ? "ПРАВДОПОДІБНІСТЬ: УСІ " + n + " ЗЕЛЕНІ" : "ПРАВДОПОДІБНІСТЬ: ПРОВАЛЕНО " + f + " з " + n);
        System.exit(f == 0 ? 0 : 1);
    }
}
