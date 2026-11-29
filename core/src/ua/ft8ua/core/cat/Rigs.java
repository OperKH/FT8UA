package ua.ft8ua.core.cat;

import java.util.*;

/** Таблиця моделей трансиверів (91, з OmniRig і rigctld): назва, адреса CI-V, швидкість порту, набір команд {@link Cat}. Швидкість 0 — мережеве з'єднання. */
public final class Rigs {
    private Rigs() { }

    public static final class Rig {
        public final String name;
        public final int civ, baud, set;
        Rig(String name, int civ, int baud, int set) { this.name = name; this.civ = civ; this.baud = baud; this.set = set; }
        public boolean network() { return baud == 0; }
        @Override public String toString() { return name; }
    }

    /** Стандартні швидкості порту (список в Опціях). */
    static final int[] BAUDS = {300, 600, 1200, 2400, 4800, 9600, 14400, 19200, 28800, 38400, 57600, 115200, 230400, 460800, 921600};
    public static boolean baudOk(int b) { for (int x : BAUDS) if (x == b) return true; return false; }

    /** 22.11 (тестери FT-891 — «трансивер не відповів»): нові Yaesu (CAT RTS у меню, типово увімкнено) приймають CAT лише при піднятій RTS — як Hamlib (апаратне рукостискання). */
    public static boolean rtsHandshake(Rig r) {
        if (r == null) return false;
        if (r.name.startsWith("YAESU")) return r.set == 2 || r.set == 3 || r.set == 4 || r.set == 6 || r.set == 19; // FT-450 теж (Hamlib HARDWARE)
        return r.name.startsWith("KENWOOD TS-590") || r.name.startsWith("KENWOOD TS-990") || r.name.startsWith("KENWOOD TS-2000") || r.name.startsWith("KENWOOD TS-570"); // Hamlib HARDWARE; клони на тих самих наборах — без
    }

    static final Rig[] ALL = {
        new Rig("ICOM IC-78", 0x62, 19200, 0),
        new Rig("ICOM IC-703", 0x68, 19200, 0),
        new Rig("ICOM IC-705", 0xA4, 115200, 0),
        new Rig("ICOM IC-706MKII", 0x4E, 19200, 0),
        new Rig("ICOM IC-706MKIIG", 0x58, 19200, 0),
        new Rig("ICOM IC-707 / IC-725A", 0x3E, 9600, 0),
        new Rig("ICOM IC-718", 0x5E, 19200, 0),
        new Rig("ICOM IC-725", 0x28, 9600, 0),
        new Rig("ICOM IC-746", 0x56, 19200, 22),
        new Rig("ICOM IC-746PRO", 0x66, 19200, 22),
        new Rig("ICOM IC-746PRO (загальний протокол ICOM)", 0x66, 19200, 0),
        new Rig("ICOM IC-756PRO", 0x5C, 19200, 22),
        new Rig("ICOM IC-756PRO2", 0x64, 19200, 22),
        new Rig("ICOM IC-756PRO3", 0x6E, 19200, 22),
        new Rig("ICOM IC-756PRO3 (загальний протокол ICOM)", 0x6E, 19200, 0),
        new Rig("ICOM IC-775", 0x46, 19200, 0),
        new Rig("ICOM IC-821 / IC-821H", 0x4C, 1200, 23), // 25.11 (тестер): CI-V 4C, 1200 — заводська швидкість; PTT командою немає
        new Rig("ICOM IC-905", 0xAC, 115200, 0),
        new Rig("ICOM IC-910H", 0x60, 19200, 0),
        new Rig("ICOM IC-7000", 0x70, 19200, 0),
        new Rig("ICOM IC-7100", 0x88, 19200, 0),
        new Rig("ICOM IC-7200", 0x76, 19200, 0),
        new Rig("ICOM IC-7300", 0x94, 115200, 0),
        new Rig("ICOM IC-7300MK2", 0xB6, 115200, 0),
        new Rig("ICOM IC-7400", 0x66, 19200, 0),
        new Rig("ICOM IC-7410", 0x80, 19200, 0),
        new Rig("ICOM IC-7600", 0x7A, 19200, 0),
        new Rig("ICOM IC-7610", 0x98, 115200, 0),
        new Rig("ICOM IC-7700", 0x74, 19200, 0),
        new Rig("ICOM IC-7760", 0xB2, 115200, 0),
        new Rig("ICOM IC-7800", 0x6A, 19200, 0),
        new Rig("ICOM IC-7850", 0x8E, 115200, 0),
        new Rig("ICOM IC-7851", 0x8E, 115200, 0),
        new Rig("ICOM IC-9100", 0x7C, 19200, 0),
        new Rig("ICOM IC-9700", 0xA2, 115200, 0),
        new Rig("ICOM IC-R8600", 0x96, 115200, 0),
        new Rig("ICOM ID-52A", 0xA6, 115200, 0),
        new Rig("YAESU FT-450(D)", 0x00, 4800, 4),
        new Rig("YAESU FT-710", 0x00, 38400, 6),
        new Rig("YAESU FT-817", 0x00, 4800, 1),
        new Rig("YAESU FT-818", 0x00, 4800, 1),
        new Rig("YAESU FT-847", 0x00, 4800, 21),
        new Rig("YAESU FT-857", 0x00, 4800, 1),
        new Rig("YAESU FT-891 / FT-991 / FT-991A (USB)", 0x00, 4800, 2),
        new Rig("YAESU FT-891 / FT-991 / FT-991A (DATA-USB)", 0x00, 4800, 19),
        new Rig("YAESU FT-897(D)", 0x00, 4800, 1),
        new Rig("YAESU FT-950", 0x00, 4800, 3),
        new Rig("YAESU FT-2000(D)", 0x00, 4800, 3),
        new Rig("YAESU FTDX10", 0x00, 38400, 6),
        new Rig("YAESU FTDX101", 0x00, 38400, 6),
        new Rig("YAESU FTDX (інші моделі)", 0x00, 4800, 3),
        new Rig("KENWOOD TK-90", 0x00, 9600, 5),
        new Rig("KENWOOD TS-480", 0x00, 9600, 7),
        new Rig("KENWOOD TS-570", 0x00, 4800, 18),
        new Rig("KENWOOD TS-590", 0x00, 9600, 7),
        new Rig("KENWOOD TS-890", 0x00, 115200, 7),
        new Rig("KENWOOD TS-990", 0x00, 115200, 7),
        new Rig("KENWOOD TS-2000", 0x00, 9600, 14),
        new Rig("ELECRAFT K3S / K3 / KX3 / KX2", 0x00, 38400, 10),
        new Rig("ELECRAFT K4", 0x00, 38400, 10),
        new Rig("FLEXRADIO серія 6000", 0x00, 00, 12),
        new Rig("XIEGU G90 / G90S (U-DIG)", 0x70, 19200, 13),
        new Rig("XIEGU G90 / G90S (USB)", 0x70, 19200, 9),
        new Rig("XIEGU G106C (U-DIG)", 0x70, 19200, 13),
        new Rig("XIEGU G106C (USB)", 0x70, 19200, 9),
        new Rig("XIEGU X108", 0x70, 19200, 9),
        new Rig("XIEGU X5105", 0x70, 19200, 9),
        new Rig("XIEGU X6100 (U-DIG)", 0xA4, 19200, 13),
        new Rig("XIEGU X6100 (альтернативна прошивка)", 0xA4, 19200, 20),
        new Rig("XIEGU X6200 (U-DIG)", 0xA4, 19200, 13),
        new Rig("GUOHE Q900", 0x00, 115200, 8),
        new Rig("GUOHE PMR-171", 0x00, 115200, 8),
        new Rig("LAB599 Discovery TX-500 (TS-2000)", 0x00, 9600, 14),
        new Rig("FX-4CR (TS-480)", 0x00, 115200, 7),
        new Rig("KN990 (FT-817)", 0x00, 38400, 1),
        new Rig("Malamute / M2 / DDC / Mini (TS-480)", 0x00, 9600, 7),
        new Rig("Malamute / M2 / DDC / Mini (FT-817 · стара прошивка)", 0x00, 9600, 1),
        new Rig("mcHF / M0NKA / RS-918 / RS-978 (FT-817)", 0x00, 4800, 1),
        new Rig("QRP Labs QDX (TS-480)", 0x00, 9600, 7),
        new Rig("QRP Labs QMX / QMX+ (TS-480)", 0x00, 9600, 7),
        new Rig("uBITX (FT-817)", 0x00, 38400, 1),
        new Rig("(tr)uSDX (TS-480 · 9600 бод)", 0x00, 9600, 7),
        new Rig("(tr)uSDX / uSDR (TS-480 · 38400 бод)", 0x00, 38400, 7),
        new Rig("(tr)uSDX (звук через CAT)", 0x00, 115200, 17),
        new Rig("Wolf / Wolf-2 / Wolf Mini (FT-450)", 0x00, 4800, 4),
        new Rig("Wolf / Wolf-2 / Wolf Mini (TS-2000)", 0x00, 9600, 14),
        new Rig("Wolf / Wolf-2 / Wolf Mini (власний протокол · DIG-U)", 0x00, 4800, 15),
        new Rig("Wolf / Wolf-2 / Wolf Mini (власний протокол · USB)", 0x00, 4800, 16),
        new Rig("Wolf-Lite (FT-450 · PTT через RTS)", 0x00, 4800, 4),
        new Rig("Hamlib rigctld", 0x00, 0, 25), // 0.1.7: TCP 127.0.0.1:4532; модель і порт — у rigctld; у списку лише, якщо rigctld слухає
        new Rig("OmniRig (Windows)", 0x00, 0, 24), // 0.1.7: без порту й швидкості — трансивер налаштовано в самому OmniRig; у списку лише, якщо OmniRig встановлено
    };

    public static List<Rig> all() { return Collections.unmodifiableList(Arrays.asList(ALL)); }

    /** 0.1.7 (А2): моделі CI-V з типовою адресою c, через кому (до двох) — «це адреса IC-7300MK2»; "" — немає. */
    public static String byCiv(int c) {
        StringBuilder b = new StringBuilder(); int n = 0;
        for (Rig r : ALL) if (r.civ == c && c != 0 && r.set == 0 && n < 2) { b.append(n++ > 0 ? ", " : "").append(r.name.replace("ICOM ", "")); }
        return b.toString();
    }

    /** 0.1.7: «OmniRig 1 — …» у списку портів ПК (DeskSerial: лише Windows і лише якщо OmniRig встановлено). */
    public static boolean isOmni(String port) { return port != null && port.startsWith("OmniRig "); }
    /** 0.1.7: «rigctld 127.0.0.1:4532 — Hamlib» (ПК, якщо rigctld слухає). */
    public static boolean isRigctl(String port) { return port != null && port.startsWith("rigctld "); }
    /** Модель, якою керує міст (OmniRig, rigctld), — не кабельна: без швидкості й CI-V. */
    public static int bridgeSet(String port) { return isOmni(port) ? Cat.OMNIRIG : isRigctl(port) ? Cat.RIGCTLD : -1; }

    /** Пошук за назвою (точно, без урахування регістру). */
    public static Rig byName(String n) {
        if (n == null) return null;
        for (Rig r : ALL) if (r.name.equalsIgnoreCase(n.trim())) return r;
        return null;
    }
}
