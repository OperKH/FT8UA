package ua.ft8ua.core;

import java.util.*;

/**
 * Діапазони й робочі частоти FT8/FT4 (той самий набір, що в 1.0.x), назви діапазонів за частотою, вікна WSPR-2,
 * у яких передавати не можна. Частоти — загальноприйняті частоти цифрових видів зв'язку (IARU/WSJT-X), Гц на шкалі трансивера.
 */
public final class Bands {
    private Bands() { }

    public static final class Freq {
        public final long hz; public final String band, mode; public final boolean main;
        Freq(long hz, String band, String mode, boolean main) { this.hz = hz; this.band = band; this.mode = mode; this.main = main; }
        @Override public String toString() { return band + " " + mhz(hz) + " МГц " + mode + (main ? " *" : ""); }
    }

    /** {«*» основна, Гц, діапазон} — FT8 (як bands.txt 1.0). */
    static final String[] FT8 = {
            "*:1810000:160m", "*:1840000:160m", "*:1908000:160m",
            " :3531000:80m", " :3567000:80m", "*:3573000:80m", " :3585000:80m",
            " :5126000:60m", "*:5357000:60m", " :5362000:60m",
            " :7056000:40m", " :7041000:40m", " :7071000:40m", "*:7074000:40m", " :7080000:40m",
            " :10131000:30m", " :10133000:30m", "*:10136000:30m", " :10143000:30m",
            " :14071000:20m", "*:14074000:20m", "*:14090000:20m",
            " :18095000:17m", "*:18100000:17m",
            "*:21074000:15m", " :21091000:15m",
            " :24911000:12m", "*:24915000:12m",
            "*:28074000:10m", " :28095000:10m",
            "*:40680000:8m",
            " :50310000:6m", "*:50313000:6m", "*:50323000:6m",
            " :70100000:4m", "*:70154000:4m",
            "*:144174000:2m", " :144460000:2m",
            "*:432174000:70cm"};

    /** FT4 (як bands_ft4.txt 1.0). */
    static final String[] FT4 = {
            "*:3575000:80m", " :3568000:80m", "*:7047500:40m", "*:10140000:30m", "*:14080000:20m", "*:18104000:17m",
            "*:21140000:15m", "*:24919000:12m", "*:28180000:10m", "*:50318000:6m", "*:144170000:2m"};

    static List<Freq> parse(String[] src, String mode) {
        ArrayList<Freq> l = new ArrayList<Freq>();
        for (String s : src) {
            String[] p = s.split(":");
            l.add(new Freq(Long.parseLong(p[1]), p[2], mode, p[0].trim().equals("*")));
        }
        return l;
    }

    public static final List<Freq> FT8_LIST = Collections.unmodifiableList(parse(FT8, "FT8"));
    public static final List<Freq> FT4_LIST = Collections.unmodifiableList(parse(FT4, "FT4"));

    /** МГц для показу: 7.074 або 7.0475 (FT4 на 40 м — не округлювати до 7.048, інакше трансивер ставлять не туди). */
    public static String mhz(long hz) { return String.format(Locale.ROOT, hz % 1000 != 0 ? "%.4f" : "%.3f", hz / 1e6); }

    /**
     * Частоти змагань FT8 (режим змагань): 80 м 3,576 і 40 м 7,077 МГц — з інструкції «Налаштування WSJT для чемпіонату України».
     * У стандартній таблиці частот WSJT-X (models/FrequencyList.cpp) окремих частот змагань немає, тож інших діапазонів не вигадуємо.
     */
    static final String[] CONTEST_FT8 = {"*:3576000:80m", "*:7077000:40m"};
    public static final List<Freq> CONTEST_LIST = Collections.unmodifiableList(parse(CONTEST_FT8, "FT8"));

    /** Частота змагань для діапазону («40m» → 7077000); 0 — немає. */
    public static long contestHz(String band) { for (Freq f : CONTEST_LIST) if (f.band.equals(band)) return f.hz; return 0; }
    public static boolean isContestHz(long hz) { for (Freq f : CONTEST_LIST) if (f.hz == hz) return true; return false; }
    /** Основна (★) частота FT8 діапазону — повернення зі змагальної; 0 — немає. */
    public static long mainHz(String band) { for (Freq f : FT8_LIST) if (f.main && f.band.equals(band)) return f.hz; return 0; }

    public static List<Freq> all() { return all(false); }

    /** Меню діапазонів; у режимі змагань — ще й частоти змагань (поза режимом їх немає). */
    public static List<Freq> all(boolean contest) {
        ArrayList<Freq> l = new ArrayList<Freq>(FT8_LIST);
        l.addAll(FT4_LIST);
        if (contest) l.addAll(CONTEST_LIST);
        Collections.sort(l, new Comparator<Freq>() { public int compare(Freq a, Freq b) { return Long.compare(a.hz, b.hz); } });
        return l;
    }

    /** Режим за частотою трансивера: FT4, якщо це частота FT4 зі списку, інакше FT8 (як 1.0). */
    public static String modeOf(long dialHz) {
        for (Freq f : FT4_LIST) if (f.hz == dialHz) return "FT4";
        return "FT8";
    }

    /** Межі діапазонів за ADIF (та сама таблиця, що в імпорті журналу 1.0) + 8 м і 5 м з ADIF 3.1. Гц. */
    static final long[][] RANGES = {{135700, 137800}, {472000, 479000}, {1800000, 2000000}, {3500000, 4000000}, {5060000, 5450000},
            {7000000, 7300000}, {10100000, 10150000}, {14000000, 14350000}, {18068000, 18168000}, {21000000, 21450000},
            {24890000, 24990000}, {28000000, 29700000}, {40000000, 45000000}, {50000000, 54000000}, {54000001, 69900000},
            {70000000, 71000000}, {144000000, 148000000}, {222000000, 225000000}, {420000000, 450000000}, {902000000, 928000000},
            {1240000000L, 1300000000L}, {2300000000L, 2450000000L}, {3300000000L, 3500000000L}, {5650000000L, 5925000000L},
            {10000000000L, 10500000000L}};
    static final String[] NAMES = {"2190m", "630m", "160m", "80m", "60m", "40m", "30m", "20m", "17m", "15m", "12m", "10m", "8m", "6m",
            "5m", "4m", "2m", "1.25m", "70cm", "33cm", "23cm", "13cm", "9cm", "6cm", "3cm"};

    /** Діапазон ADIF за частотою (Гц): «20m»; поза діапазонами — "" (у журнал не вигадуємо). */
    public static String meters(long hz) {
        for (int i = 0; i < RANGES.length; i++) if (hz >= RANGES[i][0] && hz <= RANGES[i][1]) return NAMES[i];
        return "";
    }

    static final long[][] WSPR = {{137400, 137600}, {475400, 475600}, {1838000, 1838200}, {3594000, 3594200}, {5288600, 5288800},
            {7040000, 7040200}, {10140100, 10140300}, {14097000, 14097200}, {18106000, 18106200}, {21096000, 21096200},
            {24926000, 24926200}, {28126000, 28126200}, {50294400, 50294600}, {70092400, 70092600}, {144489900, 144490100},
            {432301600, 432301800}, {1296501400L, 1296501600L}};

    /** Сигнал (частота трансивера + звукова частота) у вікні WSPR-2 — передавати не можна (як 1.0). */
    public static boolean inWspr(long dialHz, float audioHz) {
        long f = dialHz + Math.round(audioHz);
        for (long[] w : WSPR) if (f >= w[0] && f <= w[1]) return true;
        return false;
    }
}
