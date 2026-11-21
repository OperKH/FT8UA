import ua.ft8ua.core.*;
import java.util.*;
/** Етап 2: діапазони, WSPR-заборона, таймер циклів, локатори. */
public class CoreTest {
    static int f = 0, n = 0;
    static void c(String w, boolean ok) { n++; if (!ok) f++; System.out.println((ok ? "  ✓ " : "  ✗ ") + w); }
    public static void main(String[] a) {
        System.out.println("Діапазони");
        c("FT8: 39 частот, FT4: 11 (як 1.0)", Bands.FT8_LIST.size() == 39 && Bands.FT4_LIST.size() == 11);
        List<Bands.Freq> all = Bands.all();
        boolean sorted = true; for (int i = 1; i < all.size(); i++) if (all.get(i).hz < all.get(i - 1).hz) sorted = false;
        c("спільний список за зростанням частоти (50)", sorted && all.size() == 50);
        c("14.074 → FT8, 14.080 → FT4", Bands.modeOf(14074000).equals("FT8") && Bands.modeOf(14080000).equals("FT4"));
        c("назви діапазонів: 7.074→40m, 50.313→6m, 40.680→8m, 70.154→4m, 432.174→70cm",
                Bands.meters(7074000).equals("40m") && Bands.meters(50313000).equals("6m") && Bands.meters(40680000).equals("8m")
                        && Bands.meters(70154000).equals("4m") && Bands.meters(432174000).equals("70cm"));
        boolean everyKnown = true; for (Bands.Freq x : all) if (!Bands.meters(x.hz).equals(x.band)) { everyKnown = false; System.out.println("    " + x + " → " + Bands.meters(x.hz)); }
        c("кожна частота списку дає свій діапазон", everyKnown);
        c("WSPR: 14.095.6 + 1500 Гц — заборонено; 14.074 + 1500 — можна", Bands.inWspr(14095600, 1500) && !Bands.inWspr(14074000, 1500));
        System.out.println("Таймер циклів");
        long[] t = {0};
        Cycle cy = new Cycle(() -> t[0]);
        t[0] = 1_800_000_000_000L; // кратне 15 с
        c("слот на межі 15 с — парний/непарний чергуються", cy.seqNow() == ((1_800_000_000_000L / 15000) % 2) && cy.seq(t[0] + 15000) != cy.seq(t[0]));
        cy.setFt4(true); c("FT4: слот 7,5 с", cy.slotMs() == 7500 && cy.seq(t[0] + 7500) != cy.seq(t[0]));
        cy.setFt4(false);
        c("наступний початок свого слоту", cy.nextStart(t[0] + 1, cy.seq(t[0])) == t[0] + 30000 && cy.nextStart(t[0] + 1, 1 - cy.seq(t[0])) == t[0] + 15000);
        c("«передати зараз» — лише перші 2,5 с свого слоту", cy.lateStartAllowed(t[0] + 2000, cy.seq(t[0])) && !cy.lateStartAllowed(t[0] + 3000, cy.seq(t[0])));
        c("слот розшифровки: ранній прохід 13,2 с — той самий; повний о 16 с — попередній",
                cy.seqOfDecodedAt(t[0] + 13200) == cy.seq(t[0]) && cy.seqOfDecodedAt(t[0] + 16000) == cy.seq(t[0]));
        cy.offsetMs = 1200;
        c("поправка годинника враховується", cy.now() == t[0] + 1200);
        c("від'ємний час не ламає слот", cy.seq(-1) == 1 && cy.seq(-15001) == 0);
        System.out.println("Локатор");
        c("KO50 → FN42: ~7400 км, азимут ~305°", Math.abs(Locator.distanceKm("KO50", "FN42") - 7400) < 300 && Math.abs(Locator.azimuth("KO50", "FN42") - 305) < 10);
        c("KO50AA → KO50AA: 0 км; «ZZ99» не локатор", Locator.distanceKm("KO50AA", "KO50AA") == 0 && !Locator.isGrid("ZZ99"));
        System.out.println(f == 0 ? "ЯДРО (діапазони/цикли/локатор): УСІ " + n + " ПЕРЕВІРОК ЗЕЛЕНІ" : "ЯДРО: ПРОВАЛЕНО " + f + " з " + n);
        System.exit(f == 0 ? 0 : 1);
    }
}
