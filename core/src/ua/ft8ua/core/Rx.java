package ua.ft8ua.core;

/** Розшифроване повідомлення одного циклу: текст, рівень, час, частота, слот, діапазон і розібрані поля. */
public final class Rx {
    public final String text, to, from, extra, modifier;
    /** DXpedition (0.1): «K1ABC RR73; W9XYZ <KH1/KH7Z> -11» — станція, якій у цьому ж повідомленні дали RR73 (K1ABC); інакше «». */
    public final String to2;
    public final int snr, seq;
    public final float dt, freqHz;
    public final long band;
    public final boolean weak;

    public Rx(String text, int snr, float dt, float freqHz, int seq, long band, boolean weak) {
        this.text = text == null ? "" : text.trim().replaceAll(" +", " ");
        this.snr = snr; this.dt = dt; this.freqHz = freqHz; this.seq = seq; this.band = band; this.weak = weak;
        String t0 = this.text.startsWith("TU; ") ? this.text.substring(4) : this.text; // змагання: «TU; UR7YY UT3UTX 579 0013» — підтвердження попередньому + новий обмін
        String[] w = t0.isEmpty() ? new String[0] : t0.split(" ");
        String to = "", from = "", extra = "", mod = null, to2 = "";
        if (w.length >= 1 && (w[0].equals("CQ") || w[0].equals("DE") || w[0].equals("QRZ"))) {
            to = w[0];
            if (w.length >= 4) { mod = w[1]; from = w[2]; extra = join(w, 3); }
            else if (w.length == 3) {
                // «CQ DX K1ABC» (без локатора) або «CQ K1ABC FN42»
                if (Locator.isGrid4(w[2])) { from = w[1]; extra = w[2]; } // Д7: хвіст — лише локатор («CQ POTA RA3XYZ» — відправник RA3XYZ)
                else { mod = w[1]; from = w[2]; }
            } else if (w.length == 2) from = w[1];
        } else if (w.length == 5 && w[1].equals("RR73;")) {
            // DXpedition: перший позивний отримав RR73, другому — рапорт; відправник — хеш <...> (невідомий) або <CALL>. «RR73;» — не позивний (давав «Росія» за префіксом R)
            to2 = w[0]; to = w[2]; extra = w[4];
            String f = w[3].replace("<", "").replace(">", "");
            from = f.equals("...") ? "" : f;
        } else if (w.length >= 2) {
            to = w[0]; from = w[1]; extra = join(w, 2);
        } else if (w.length == 1) extra = w[0];
        if (to.equals("<...>")) to = "";
        to = unhash(to); from = unhash(from); // В3: «UT3UTX <SP/UR5EU> -12» — відправник SP/UR5EU (хеш, як у WSJT-X)
        this.to = to; this.from = from; this.extra = extra; this.modifier = mod; this.to2 = to2;
    }

    static String unhash(String c) { return c.length() > 2 && c.charAt(0) == '<' && c.charAt(c.length() - 1) == '>' && !c.equals("<...>") ? c.substring(1, c.length() - 1) : c; }

    private static String join(String[] w, int from) {
        StringBuilder b = new StringBuilder();
        for (int i = from; i < w.length; i++) { if (b.length() > 0) b.append(' '); b.append(w[i]); }
        return b.toString();
    }

    /** Локатор у повідомленні (CQ / крок 1) або "" — для таблиці позивний→локатор. */
    public String grid() { return !extra.equals("RR73") && Locator.isGrid4(extra) ? extra : ""; }

    public boolean isCQ() { return to.equals("CQ") || to.equals("DE") || to.equals("QRZ"); }

    /** Крок QSO за останнім словом (як у 1.0): 5 «73», 4 «RR73/RRR», 3 «R±NN», 2 «±NN», 1 локатор/порожньо, 6 CQ, −1 інше. */
    public int order() { return isCQ() ? 6 : orderOf(extra); }

    public static int orderOf(String e) {
        String x = e == null ? "" : e.trim();
        if (x.equals("73")) return 5;
        if (x.matches("R " + EXCH)) return 3; // змагання (FT Roundup): R + RST + номер / штат / провінція
        if (x.matches(EXCH)) return 2;
        if (x.equals("RR73") || x.equals("RRR")) return 4;
        if (x.length() >= 3 && x.charAt(0) == 'R' && x.charAt(1) != 'R' && isInt(x.substring(1))) return 3;
        if (x.length() >= 2 && isInt(x) && parse(x) != 73) return 2;
        if ((x.matches("[A-Z][A-Z][0-9][0-9]") && !x.equals("RR73")) || x.isEmpty()) return 1;
        return -1;
    }

    static boolean isInt(String s) { return s.matches("[+-]?[0-9]+"); }
    static int parse(String s) { return Integer.parseInt(s.startsWith("+") ? s.substring(1) : s); }

    /** Звіт із «R-10»/«-10»; -100 — немає. */
    public static int reportOf(String e) {
        String s = e == null ? "" : e.replace("R", "").trim();
        return isInt(s) ? parse(s) : -100;
    }

    /** Змагання: номер із обміну «559 0012» / «R 559 0012»; 0 — немає. */
    public static int serialOf(String e) {
        String x = e == null ? "" : e.trim();
        if (!x.matches("(R )?5[2-9]9 [0-9]{4}")) return 0;
        return Integer.parseInt(x.substring(x.length() - 4));
    }

    /** Обмін FT Roundup (i3=3, як WSJT-X): RST 5x9 + номер 0001…7999 або штат/провінція США/Канади (2–3 літери). */
    static final String EXCH = "5[2-9]9 ([0-9]{4}|[A-Z]{2,3})";

    /** Змагання: RST з обміну («559»); "" — немає. */
    public static String rstOf(String e) {
        String x = e == null ? "" : e.trim();
        if (!x.matches("(R )?" + EXCH)) return "";
        if (x.startsWith("R ")) x = x.substring(2);
        return x.substring(0, 3);
    }

    /** Змагання: обмін без RST — «0007» або «MA»; "" — немає. */
    public static String exchOf(String e) {
        String x = e == null ? "" : e.trim();
        if (!x.matches("(R )?" + EXCH)) return "";
        return x.substring(x.lastIndexOf(' ') + 1);
    }

    @Override public String toString() { return seq + " " + snr + " " + Math.round(freqHz) + " " + text; }
}
