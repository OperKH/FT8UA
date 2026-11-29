package ua.ft8ua.core.cat;

import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * Керування трансивером (CAT) у ядрі FT8UA 2.0: команди частоти, режиму, PTT і читання частоти для родин протоколів
 * (Icom CI-V, Yaesu 5-байтовий, Yaesu текстовий, Kenwood текстовий, GuoHe Q900) — за документацією виробників.
 * Набір команд задає номер «набору» моделі (той самий, що в таблиці моделей 1.0). Порт — інтерфейс Link (USB, COM, Bluetooth).
 */
public final class Cat {

    /** Канал до трансивера: запис байтів і лінії RTS/DTR. */
    public interface Link {
        void write(byte[] b);
        void setRts(boolean on);
        void setDtr(boolean on);
    }

    public static final int PTT_CAT = 1, PTT_RTS = 2, PTT_DTR = 3, PTT_VOX = 0;

    // Номери наборів команд (як у таблиці моделей 1.0)
    public static final int ICOM = 0, YAESU_2 = 1, YAESU_3_9 = 2, YAESU_3_8 = 3, YAESU_3_450 = 4, KENWOOD_TK90 = 5, YAESU_DX10 = 6,
            KENWOOD_TS590 = 7, GUOHE_Q900 = 8, XIEGU_G90S = 9, ELECRAFT = 10, FLEX_CABLE = 11, FLEX_NETWORK = 12, XIEGU_6100 = 13,
            KENWOOD_TS2000 = 14, WOLF_DIGU = 15, WOLF_USB = 16, TRUSDX = 17, KENWOOD_TS570 = 18, YAESU_3_9_DIG = 19,
            XIEGU_6100_NET = 20, YAESU_847 = 21, ICOM_756 = 22, ICOM_OLD = 23,
            OMNIRIG = 24, // 0.1.7: OmniRig (Windows) — міст DeskOmni приймає текстові команди Kenwood (FA, TX1, RX, MD2) і перекладає в OmniRig
            RIGCTLD = 25; // 0.1.7: Hamlib rigctld (TCP) — міст DeskRigctl, ті самі команди Kenwood

    enum Family { CIV, Y5, YTXT, KTXT, GUOHE }

    final int set;
    final Family fam;
    public volatile int civ = 0x94; // огляд 27.11: пише потік читання порту (адреса з відповіді), читають потоки команд
    public int pttMode = PTT_CAT;
    final Link link;
    long freq;
    /** Коли трансивер востаннє повідомив частоту (мс) — для «Тест CAT». */
    public volatile long freqAt;
    /** Показники Icom під час передачі (0–255, -1 — немає): КСХ (120 ≈ 3,0) і ALC. */
    public volatile int swr = -1, alc = -1;
    /** 27.11 (UR5WAI, IC-7300MK2): адреса CI-V у меню трансивера ≠ адресі моделі. Трансивер шле частоту зі своєї адреси —
     *  беремо її, доки від заданої не чули нічого. -1 — не мінялась; інакше — стара адреса (для повідомлення). */
    public volatile int civWas = -1;
    int civHeard = -1; // адреса, від якої вже чули відповідь
    int civCand = -1, civCandN; // огляд 27.11: чужа адреса — лише після 2 кадрів від неї й жодного від інших (кілька пристроїв на шині — не міняємо)
    final java.io.ByteArrayOutputStream rx = new java.io.ByteArrayOutputStream();

    public Cat(int set, int civ, int pttMode, Link link) {
        this.set = set; this.civ = civ; this.pttMode = pttMode; this.link = link;
        this.fam = familyOf(set);
    }

    public long freq() { return freq; }

    static Family familyOf(int s) {
        switch (s) {
            case ICOM: case ICOM_756: case ICOM_OLD: case XIEGU_G90S: case XIEGU_6100: case XIEGU_6100_NET: return Family.CIV;
            case YAESU_2: case YAESU_847: return Family.Y5;
            case YAESU_3_9: case YAESU_3_9_DIG: case YAESU_3_8: case YAESU_3_450: case YAESU_DX10: case WOLF_DIGU: case WOLF_USB: return Family.YTXT;
            case GUOHE_Q900: return Family.GUOHE;
            default: return Family.KTXT;
        }
    }

    static byte[] a(String s) { return s.getBytes(StandardCharsets.US_ASCII); }

    void send(byte[] b) { link.write(b); }

    // ---------------------------------------------------------------- Icom CI-V
    byte[] civ(int... body) {
        byte[] b = new byte[body.length + 5];
        b[0] = (byte) 0xFE; b[1] = (byte) 0xFE; b[2] = (byte) civ; b[3] = (byte) 0xE0;
        for (int i = 0; i < body.length; i++) b[4 + i] = (byte) body[i];
        b[b.length - 1] = (byte) 0xFD;
        return b;
    }

    static int bcd(long v) { return (int) (((v / 10) % 10) << 4 | (v % 10)); }

    // ---------------------------------------------------------------- GuoHe
    static int crc16(byte[] d, int off, int len) { // CRC-16/CCITT-FALSE
        int crc = 0xFFFF;
        for (int i = off; i < off + len; i++) {
            crc ^= (d[i] & 0xFF) << 8;
            for (int k = 0; k < 8; k++) crc = (crc & 0x8000) != 0 ? ((crc << 1) ^ 0x1021) & 0xFFFF : (crc << 1) & 0xFFFF;
        }
        return crc;
    }

    static byte[] guohe(int... body) {
        byte[] b = new byte[4 + body.length + 2];
        for (int i = 0; i < 4; i++) b[i] = (byte) 0xA5;
        for (int i = 0; i < body.length; i++) b[4 + i] = (byte) body[i];
        int crc = crc16(b, 4, body.length);
        b[b.length - 2] = (byte) (crc >> 8);
        b[b.length - 1] = (byte) crc;
        return b;
    }

    // ---------------------------------------------------------------- команди
    public void setFreq(long hz) {
        freq = hz;
        switch (fam) {
            case CIV: send(civ(0x05, bcd(hz), bcd(hz / 100), bcd(hz / 10000), bcd(hz / 1000000), bcd(hz / 100000000))); break;
            case Y5: {
                long v = hz / 10;
                send(new byte[]{(byte) bcd(v / 1000000), (byte) bcd(v / 10000), (byte) bcd(v / 100), (byte) bcd(v), 0x01});
                break;
            }
            case YTXT: send(a(String.format(Locale.ROOT, set == YAESU_3_9 || set == YAESU_3_9_DIG || set == YAESU_DX10 ? "FA%09d;" : "FA%08d;", hz))); break;
            case GUOHE: {
                int f = (int) hz;
                send(guohe(0x0B, 0x09, f >>> 24 & 0xFF, f >>> 16 & 0xFF, f >>> 8 & 0xFF, f & 0xFF, f >>> 24 & 0xFF, f >>> 16 & 0xFF, f >>> 8 & 0xFF, f & 0xFF));
                break;
            }
            default:
                if (set == FLEX_CABLE) send(a(String.format(Locale.ROOT, "ZZFA%011d\r", hz)));
                else if (set == KENWOOD_TK90) send(a(String.format(Locale.ROOT, "FA%011d\r", hz)));
                else send(a(String.format(Locale.ROOT, "FA%011d;", hz)));
        }
    }

    /** Режим для цифри: USB або DATA-USB (залежно від моделі, як у 1.0). */
    public void setUsbMode() {
        switch (set) {
            case ICOM_OLD: send(civ(0x06, 0x01)); break; // старі Icom: звичайний USB, режиму DATA немає
            case XIEGU_G90S: send(civ(0x06, 0x01, 0x01)); break;
            case ICOM: case ICOM_756: case XIEGU_6100: case XIEGU_6100_NET: send(civ(0x26, 0x00, 0x01, 0x01, 0x01)); break;
            case YAESU_2: send(new byte[]{0x0A, 0, 0, 0, 0x07}); break;
            case YAESU_847: send(new byte[]{0x01, 0, 0, 0, 0x07}); break;
            case YAESU_3_9: case YAESU_3_8: case WOLF_USB: send(a("MD02;")); break;
            case YAESU_3_9_DIG: case YAESU_3_450: case YAESU_DX10: case WOLF_DIGU: send(a("MD0C;")); break;
            case GUOHE_Q900: send(guohe(0x05, 0x0A, 0x00, 0x00)); break;
            case FLEX_CABLE: send(a("ZZMD07;")); break;
            case KENWOOD_TK90: send(a("MD2\r")); break;
            default: send(a("MD2;"));
        }
    }

    /** Чи вмикає модель передачу командою CAT (старі Icom — ні). */
    public static boolean hasPtt(int set) { return set != ICOM_OLD; }
    public boolean noCatPtt() { return pttMode == PTT_CAT && !hasPtt(set); }

    public void ptt(boolean on) {
        if (set == ICOM || set == ICOM_756) { if (on) send(civ(0x1A, 0x05, 0x01, 0x19, 0x01)); } // DATA-режим перед передачею (як 1.0)
        if (set == GUOHE_Q900) { send(guohe(0x04, 0x07, on ? 0x00 : 0x01)); return; } // GuoHe — завжди командою
        if (pttMode == PTT_RTS) { link.setRts(on); return; }
        if (pttMode == PTT_DTR) { link.setDtr(on); return; }
        if (pttMode != PTT_CAT) return;
        if (!hasPtt(set)) return; // передача — лише RTS/DTR/VOX
        switch (fam) {
            case CIV: send(civ(0x1C, 0x00, on ? 0x01 : 0x00)); break;
            case Y5: send(new byte[]{0, 0, 0, 0, (byte) (on ? 0x08 : 0x88)}); break;
            case YTXT:
                if (set == YAESU_3_450 || set == WOLF_DIGU || set == WOLF_USB) send(a(on ? "TX1;" : "TX0;"));
                else send(a(on ? "MX1;" : "MX0;"));
                break;
            default:
                switch (set) {
                    case KENWOOD_TK90: send(a(on ? "TX\r" : "RX\r")); break;
                    case FLEX_CABLE: send(a(on ? "ZZTX1;" : "ZZTX0;")); break;
                    case KENWOOD_TS2000: send(a(on ? "TX0;" : "RX;")); break;
                    case TRUSDX: send(a(on ? ";TX0;" : ";RX;")); break;
                    case ELECRAFT: case KENWOOD_TS570: send(a(on ? "TX;" : "RX;")); break;
                    default: send(a(on ? "TX1;" : "RX;"));
                }
        }
    }

    public void readFreq() {
        switch (fam) {
            case CIV: send(civ(0x03)); break;
            case Y5: send(new byte[]{0, 0, 0, 0, 0x03}); break;
            case GUOHE: send(guohe(0x03, 0x0B)); break;
            case YTXT: send(a("FA;")); break;
            default:
                if (set == FLEX_CABLE) send(a("ZZFA;"));
                else if (set == KENWOOD_TK90) send(a("FA\r"));
                else if (set == TRUSDX) { send(a(";RX;")); send(a("FA;")); }
                else send(a("FA;"));
        }
    }

    /** Запит КСХ і ALC (лише Icom CI-V; іншим нічого не надсилаємо). */
    public boolean readMeters() {
        if (fam != Family.CIV || set == ICOM_OLD) return false;
        send(civ(0x15, 0x12));
        send(civ(0x15, 0x13));
        return true;
    }

    // ---------------------------------------------------------------- відповіді трансивера
    static int unbcd(int b) { return ((b >> 4) & 0x0F) * 10 + (b & 0x0F); }

    void found(long hz) {
        if (hz <= 0) return;
        freq = hz;
        freqAt = System.currentTimeMillis();
    }

    /** Байти від трансивера (частинами, як прийшли з порту). */
    public void onData(byte[] d) {
        rx.write(d, 0, d.length);
        byte[] b = rx.toByteArray();
        int used = 0;
        switch (fam) {
            case CIV: {
                for (int i = 0; i + 1 < b.length; i++) {
                    if ((b[i] & 0xFF) != 0xFE || (b[i + 1] & 0xFF) != 0xFE) continue;
                    int end = -1;
                    for (int k = i + 2; k < b.length; k++) if ((b[k] & 0xFF) == 0xFD) { end = k; break; }
                    if (end < 0) { used = i; break; }
                    // FE FE E0 civ cmd [5 BCD] FD — 0x00 (передача частоти) або 0x03 (відповідь на запит)
                    int dst = b[i + 2] & 0xFF, src = b[i + 3] & 0xFF;
                    boolean fromRig = src != 0xE0 && (dst == 0xE0 || dst == 0x00); // наше ехо (… civ E0 …) не рахуємо
                    if (fromRig && src == civ) civHeard = civ;
                    if (end - i >= 10 && ((b[i + 4] & 0xFF) == 0x00 || (b[i + 4] & 0xFF) == 0x03)) {
                        if (fromRig && src != civ && civHeard != civ && src != 0x00 && civCand != -2) {
                            if (civCand == -1 || civCand == src) { civCand = src; civCandN++; } else civCand = -2; // дві різні чужі адреси — шина спільна
                            if (civCand == src && civCandN >= 2) { civWas = civ; civ = src; civHeard = src; }
                        }
                        long f = 0;
                        for (int k = 4; k >= 0; k--) f = f * 100 + unbcd(b[i + 5 + k] & 0xFF);
                        found(f);
                    } else if (end - i >= 8 && (b[i + 4] & 0xFF) == 0x15 && ((b[i + 5] & 0xFF) == 0x12 || (b[i + 5] & 0xFF) == 0x13)) {
                        int m = unbcd(b[i + 6] & 0xFF) * 100 + unbcd(b[i + 7] & 0xFF);
                        if ((b[i + 5] & 0xFF) == 0x12) swr = m; else alc = m;
                    }
                    used = end + 1;
                    i = end;
                }
                if (used == 0 && b.length > 0 && (b[0] & 0xFF) != 0xFE) used = b.length; // сміття
                break;
            }
            case Y5: {
                while (b.length - used >= 5) {
                    long f = 0;
                    for (int k = 0; k < 4; k++) f = f * 100 + unbcd(b[used + k] & 0xFF);
                    found(f * 10);
                    used += 5;
                }
                break;
            }
            case GUOHE: { // A5×4, довжина L (команда + дані + CRC), CRC-16 по [довжина, команда, дані]
                for (int i = 0; i + 5 <= b.length; ) {
                    if ((b[i] & 0xFF) == 0xA5 && (b[i + 1] & 0xFF) == 0xA5 && (b[i + 2] & 0xFF) == 0xA5 && (b[i + 3] & 0xFF) == 0xA5) {
                        int L = b[i + 4] & 0xFF;
                        if (L < 3) { i++; used = i; continue; }
                        if (i + 5 + L > b.length) { used = i; break; }
                        int crc = crc16(b, i + 4, L - 1), got = ((b[i + 3 + L] & 0xFF) << 8) | (b[i + 4 + L] & 0xFF);
                        int s = i + 4; // кадр стану: [довжина][0x0B][3 байти][VFO A ×4][VFO B ×4][вибрана VFO]…[CRC ×2]
                        if (crc == got && L >= 15 && (b[s + 1] & 0xFF) == 0x0B) {
                            int o = (b[s + 13] & 0xFF) == 0 ? s + 5 : s + 9;
                            long f = ((long) (b[o] & 0xFF) << 24) | ((b[o + 1] & 0xFF) << 16) | ((b[o + 2] & 0xFF) << 8) | (b[o + 3] & 0xFF);
                            found(f);
                        }
                        i += 5 + L;
                        used = i;
                    } else { i++; used = i; }
                }
                break;
            }
            default: { // текстові: «FA<цифри>;» (або CR), ZZFA… у Flex
                String s = new String(b, StandardCharsets.US_ASCII);
                int start = 0;
                for (int i = 0; i < s.length(); i++) {
                    char ch = s.charAt(i);
                    if (ch == ';' || ch == '\r') {
                        String cmd = s.substring(start, i).trim();
                        if (cmd.startsWith("ZZ")) cmd = cmd.substring(2);
                        if (cmd.startsWith("FA") || cmd.startsWith("IF")) {
                            String digits = cmd.startsWith("IF") ? (cmd.length() >= 13 ? cmd.substring(2, 13) : "") : cmd.substring(2);
                            if (digits.matches("[0-9]{6,12}")) found(Long.parseLong(digits));
                        }
                        start = i + 1;
                    }
                }
                used = start;
            }
        }
        rx.reset();
        if (used < b.length) rx.write(b, used, b.length - used);
        if (rx.size() > 4096) rx.reset();
    }
}
