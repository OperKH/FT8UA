package ua.ft8ua.core;

import java.nio.file.*;
import java.util.*;

/** C2: «Куди відкрито зараз» — підсумок хто чув нас: континенти, країни, відмінки, порожньо без даних. Аргумент: тека assets. */
public class OpenNowTest {
    static int fails = 0, n = 0;
    static void check(String w, boolean ok, String got) { n++; if (!ok) fails++; System.out.println((ok ? "  ✓ " : "  ✗ ") + w + (ok ? "" : " → " + got)); }
    public static void main(String[] a) throws Exception {
        Path d = Paths.get(a.length > 0 ? a[0] : "assets");
        Cty cty = Cty.load(Files.readAllBytes(d.resolve("ua_cty.dat")), Files.readAllBytes(d.resolve("ua_cty_adif.txt")), Files.readAllBytes(d.resolve("ua_countries.txt")));
        String s = OpenNow.summary(Arrays.asList("DL1AA", "DL2BB", "SP9XX", "JA1ABC", "K1ABC"), cty);
        check("5 станцій, Європа першою", s.startsWith("Чують за 15 хв: 5 станцій · Європа 3"), s);
        check("Азія і Пн. Америка", s.contains("Азія 1") && s.contains("Пн. Америка 1"), s);
        check("країни за кількістю: Німеччина 2 першою", s.contains("— Німеччина 2, "), s);
        String one = OpenNow.summary(Collections.singletonList("SP9XX"), cty);
        check("одна станція — «1 станція»", one.startsWith("Чують за 15 хв: 1 станція · Європа 1 — Польща 1"), one);
        check("три — «3 станції»", OpenNow.summary(Arrays.asList("DL1AA", "SP9XX", "OK1XX"), cty).contains("3 станції"), "");
        check("нікого — порожньо", OpenNow.summary(new ArrayList<String>(), cty).isEmpty(), "");
        List<String> many = Arrays.asList("DL1AA", "SP9XX", "OK1XX", "HA1XX", "F1XX", "G1XX");
        check("понад 4 країни — «…»", OpenNow.summary(many, cty).endsWith(" …"), OpenNow.summary(many, cty));
        System.out.println(fails == 0 ? "КУДИ ВІДКРИТО: УСІ " + n + " ПЕРЕВІРОК ЗЕЛЕНІ" : "КУДИ ВІДКРИТО: ПРОВАЛЕНО " + fails);
        System.exit(fails == 0 ? 0 : 1);
    }
}
