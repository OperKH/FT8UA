package ua.ft8ua.core;

import java.math.BigInteger;
import java.util.ArrayList;

/**
 * Пакування/розпакування 77-бітних повідомлень FT8/FT4 (формат WSJT-X «77-bit»), ядро FT8UA 2.0.
 * Перенесено з WSJT-X lib/77bit/packjt77.f90 (GPLv3, © Joe Taylor K1JT та ін.) — FT8UA поширюється під GPLv3.
 * Таблиці хешів позивних живуть у екземплярі (як модульні змінні у Fortran) і зберігаються між циклами.
 */
public final class Msg77 {
    static final int NTOKENS = 2063592, MAX22 = 4194304, MAXGRID4 = 32400, MAXHASH = 1000;
    static final String C38 = " 0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ/";
    static final String A1 = " 0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ", A2 = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ",
            A3 = "0123456789", A4 = " ABCDEFGHIJKLMNOPQRSTUVWXYZ";
    static final String C42 = " 0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ+-./?";

    final String[] calls10 = new String[1024], calls12 = new String[4096];
    final String[] calls22 = new String[MAXHASH];
    final int[] ihash22 = new int[MAXHASH];
    int nzhash = 0;
    String mycall13 = "", dxcall13 = "";
    private String mycall0 = "", dxcall0 = "";
    private boolean mySet, dxSet;
    private int hashmy10, hashmy12, hashmy22, hashdx10, hashdx12, hashdx22;

    public Msg77() {
        java.util.Arrays.fill(calls10, "");
        java.util.Arrays.fill(calls12, "");
        java.util.Arrays.fill(calls22, "");
        java.util.Arrays.fill(ihash22, -1);
    }

    public void setMyCall(String c) {
        mycall13 = c == null ? "" : c.trim().toUpperCase();
    }

    public void setDxCall(String c) {
        dxcall13 = c == null ? "" : c.trim().toUpperCase();
    }

    // ------------------------------------------------------------------ рядки у стилі Fortran

    static String pad(String s, int n) {
        if (s.length() >= n) return s.substring(0, n);
        StringBuilder b = new StringBuilder(s);
        while (b.length() < n) b.append(' ');
        return b.toString();
    }

    static String rtrim(String s) {
        int e = s.length();
        while (e > 0 && s.charAt(e - 1) == ' ') e--;
        return s.substring(0, e);
    }

    static String adjustl(String s, int n) {
        int i = 0;
        while (i < s.length() && s.charAt(i) == ' ') i++;
        return pad(s.substring(i), n);
    }

    static String adjustr(String s, int n) {
        String t = rtrim(s);
        StringBuilder b = new StringBuilder();
        while (b.length() + t.length() < n) b.append(' ');
        return b.append(t).toString();
    }

    // ------------------------------------------------------------------ хеші

    static int ihashcall(String c0, int m) {
        String c = pad(c0, 13);
        long n8 = 0;
        for (int i = 0; i < 11; i++) {
            int j = C38.indexOf(c.charAt(i));
            n8 = 38 * n8 + j;
        }
        return (int) ((47055833459L * n8) >>> (64 - m));
    }

    String hash10(int n10) {
        if (n10 < 0 || n10 > 1023) return "<...>";
        return calls10[n10].length() > 0 ? "<" + rtrim(calls10[n10]) + ">" : "<...>";
    }

    String hash12(int n12) {
        if (n12 < 0 || n12 > 4095) return "<...>";
        return calls12[n12].length() > 0 ? "<" + rtrim(calls12[n12]) + ">" : "<...>";
    }

    String hash22(int n22) {
        for (int i = 0; i < nzhash; i++) if (ihash22[i] == n22) return "<" + rtrim(calls22[i]) + ">";
        return "<...>";
    }

    /** Запам'ятати позивний у таблицях хешів; повертає {n10, n12, n22} (або null, якщо не збережено). */
    int[] saveHashCall(String c13) {
        String cw = pad(c13, 13);
        if (cw.charAt(0) == ' ' || cw.startsWith("<...>")) return null;
        if (cw.charAt(0) == '<') cw = pad(cw.substring(1), 13);
        int i = cw.indexOf('>');
        if (i >= 0) cw = pad(cw.substring(0, i), 13);
        if (rtrim(cw).length() < 3) return null;
        String cwt = rtrim(cw);
        int n10 = ihashcall(cw, 10);
        if (n10 >= 0 && n10 <= 1023 && !cwt.equals(mycall13)) calls10[n10] = cwt;
        int n12 = ihashcall(cw, 12);
        if (n12 >= 0 && n12 <= 4095 && !cwt.equals(mycall13)) calls12[n12] = cwt;
        int n22 = ihashcall(cw, 22);
        boolean exists = false;
        for (int k = 0; k < MAXHASH; k++) if (ihash22[k] == n22) { calls22[k] = cwt; exists = true; }
        if (!exists) {
            System.arraycopy(ihash22, 0, ihash22, 1, MAXHASH - 1);
            System.arraycopy(calls22, 0, calls22, 1, MAXHASH - 1);
            ihash22[0] = n22;
            calls22[0] = cwt;
            if (nzhash < MAXHASH) nzhash++;
        }
        return new int[]{n10, n12, n22};
    }

    // ------------------------------------------------------------------ біти

    static long bits(int[] c77, int start, int len) {
        long v = 0;
        for (int i = 0; i < len; i++) v = (v << 1) | c77[start + i];
        return v;
    }

    static void put(int[] c77, int start, int len, long v) {
        for (int i = len - 1; i >= 0; i--) {
            c77[start + i] = (int) (v & 1);
            v >>= 1;
        }
    }

    // ------------------------------------------------------------------ позивні (28 біт)

    /** [позивний(13), "1" якщо успіх]. */
    String unpack28(int n28, boolean[] ok) {
        ok[0] = true;
        String c13;
        if (n28 < NTOKENS) {
            if (n28 == 0) return "DE";
            if (n28 == 1) return "QRZ";
            if (n28 == 2) return "CQ";
            if (n28 <= 1002) return String.format("CQ_%03d", n28 - 3);
            if (n28 <= 532443) {
                int n = n28 - 1003;
                int i1 = n / (27 * 27 * 27);
                n -= 27 * 27 * 27 * i1;
                int i2 = n / (27 * 27);
                n -= 27 * 27 * i2;
                int i3 = n / 27;
                int i4 = n - 27 * i3;
                String s = "" + A4.charAt(i1) + A4.charAt(i2) + A4.charAt(i3) + A4.charAt(i4);
                s = rtrim(adjustl(s, 13));
                return check28("CQ_" + s, ok);
            }
        }
        int n = n28 - NTOKENS;
        if (n < MAX22) return check28(hash22(n), ok);
        n -= MAX22;
        int i1 = n / (36 * 10 * 27 * 27 * 27);
        n -= 36 * 10 * 27 * 27 * 27 * i1;
        int i2 = n / (10 * 27 * 27 * 27);
        n -= 10 * 27 * 27 * 27 * i2;
        int i3 = n / (27 * 27 * 27);
        n -= 27 * 27 * 27 * i3;
        int i4 = n / (27 * 27);
        n -= 27 * 27 * i4;
        int i5 = n / 27;
        int i6 = n - 27 * i5;
        if (i1 >= A1.length() || i2 >= A2.length() || i3 >= A3.length()) { ok[0] = false; return "QU1RK"; }
        c13 = "" + A1.charAt(i1) + A2.charAt(i2) + A3.charAt(i3) + A4.charAt(i4) + A4.charAt(i5) + A4.charAt(i6);
        return check28(rtrim(adjustl(c13, 13)), ok);
    }

    private static String check28(String c, boolean[] ok) {
        String p = pad(c, 13);
        int i0 = p.indexOf(' ');
        if (i0 >= 0 && i0 < rtrim(p).length()) {
            ok[0] = false;
            return "QU1RK";
        }
        return rtrim(c);
    }

    int pack28(String c13in) {
        String c13 = pad(c13in, 13);
        int n28;
        if (c13.startsWith("DE ")) return 0;
        if (c13.startsWith("QRZ ")) return 1;
        if (c13.startsWith("CQ ")) return 2;
        if (c13.startsWith("CQ_")) {
            int n = rtrim(c13).length();
            if (n >= 4 && n <= 7) {
                int nlet = 0, nnum = 0;
                for (int i = 3; i < n; i++) {
                    char c = c13.charAt(i);
                    if (c >= 'A' && c <= 'Z') nlet++;
                    if (c >= '0' && c <= '9') nnum++;
                }
                if (nnum == 3 && nlet == 0) return 3 + Integer.parseInt(c13.substring(3, 6));
                if (nlet >= 1 && nlet <= 4 && nnum == 0) {
                    String c4 = adjustr(c13.substring(3, n), 4);
                    int m = 0;
                    for (int i = 0; i < 4; i++) {
                        char c = c4.charAt(i);
                        int j = (c >= 'A' && c <= 'Z') ? c - 'A' + 1 : 0;
                        m = 27 * m + j;
                    }
                    return 3 + 1000 + m;
                }
            }
        }
        if (c13.charAt(0) == '<') {
            saveHashCall(c13);
            int i2 = c13.indexOf('>');
            String c = pad(c13.substring(1, i2), 13);
            int n22 = ihashcall(c, 22);
            return (NTOKENS + n22) & ((1 << 28) - 1);
        }
        int n = rtrim(c13).length();
        int iarea = n;
        for (int i = n; i >= 2; i--) {
            iarea = i;
            if (isDigit(c13.charAt(i - 1))) break;
            if (i == 2) iarea = 1;
        }
        int npdig = 0, nplet = 0, nslet = 0;
        for (int i = 1; i <= iarea - 1; i++) {
            if (isDigit(c13.charAt(i - 1))) npdig++;
            if (isLetter(c13.charAt(i - 1))) nplet++;
        }
        for (int i = iarea + 1; i <= n; i++) if (isLetter(c13.charAt(i - 1))) nslet++;
        if (iarea < 2 || iarea > 3 || nplet == 0 || npdig >= iarea - 1 || nslet > 3) {
            saveHashCall(c13);
            int n22 = ihashcall(c13, 22);
            return (NTOKENS + n22) & ((1 << 28) - 1);
        }
        saveHashCall(c13);
        String cs = iarea == 2 ? " " + c13.substring(0, 5) : c13.substring(0, 6);
        int i1 = A1.indexOf(cs.charAt(0)), i2 = A2.indexOf(cs.charAt(1)), i3 = A3.indexOf(cs.charAt(2));
        int i4 = A4.indexOf(cs.charAt(3)), i5 = A4.indexOf(cs.charAt(4)), i6 = A4.indexOf(cs.charAt(5));
        long v = 36L * 10 * 27 * 27 * 27 * i1 + 10L * 27 * 27 * 27 * i2 + 27L * 27 * 27 * i3 + 27L * 27 * i4 + 27L * i5 + i6;
        v += NTOKENS + MAX22;
        n28 = (int) (v & ((1 << 28) - 1));
        return n28;
    }

    static boolean isDigit(char c) {
        return c >= '0' && c <= '9';
    }

    static boolean isLetter(char c) {
        return c >= 'A' && c <= 'Z';
    }

    /** chkcall: чи схоже на позивний; bc[0] — базовий позивний (6). */
    static boolean chkcall(String w0, String[] bc) {
        String w = pad(w0, 13);
        bc[0] = w.substring(0, 6);
        int n1 = rtrim(w).length();
        if (n1 > 11) return false;
        if (w.indexOf('.') >= 0 || w.indexOf('+') >= 0 || w.indexOf('-') >= 0 || w.indexOf('?') >= 0) return false;
        int i0 = w.indexOf('/') + 1;
        if (n1 > 6 && i0 <= 0) return false;
        if (Math.max(i0 - 1, n1 - i0) > 6) return false;
        if (i0 >= 2 && i0 <= n1 - 1) {
            if (i0 - 1 <= n1 - i0) bc[0] = pad(w.substring(i0, n1), 6);
            else bc[0] = pad(w.substring(0, i0 - 1), 6);
        }
        String b = bc[0];
        int nbc = rtrim(b).length();
        if (nbc > 6) return false;
        if (!isLetter(b.charAt(0)) && !isLetter(b.charAt(1))) return false;
        if (b.charAt(0) == 'Q' && !pad(b, 6).startsWith("QU1RK")) return false;
        int i1 = 0;
        if (isDigit(b.charAt(1))) i1 = 2;
        if (isDigit(b.charAt(2))) i1 = 3;
        if (i1 == 0 || i1 == nbc) return false;
        int n = 0;
        for (int i = i1 + 1; i <= nbc; i++) {
            char c = b.charAt(i - 1);
            if (c < 'A' || c > 'Z') return false;
            n++;
        }
        return n >= 1 && n <= 3;
    }

    static boolean stdcall(String call) {
        String c = pad(call, 12);
        int n = rtrim(c).length();
        int iarea = 1;
        for (int i = n; i >= 2; i--) {
            iarea = i;
            if (isDigit(c.charAt(i - 1))) break;
            if (i == 2) iarea = 1;
        }
        int npdig = 0, nplet = 0, nslet = 0;
        for (int i = 1; i <= iarea - 1; i++) {
            if (isDigit(c.charAt(i - 1))) npdig++;
            if (isLetter(c.charAt(i - 1))) nplet++;
        }
        for (int i = iarea + 1; i <= n; i++) if (isLetter(c.charAt(i - 1))) nslet++;
        return !(iarea < 2 || iarea > 3 || nplet == 0 || npdig >= iarea - 1 || nslet > 3);
    }

    // ------------------------------------------------------------------ пакування (стандартні повідомлення, тип 1/2)

    /** Повертає 77 біт або null, якщо повідомлення не стандартне (тип 1/2). i3n3[0]=i3. */
    int[] pack77std(String msg0, int[] i3n3) {
        String msg = pad(msg0, 37);
        ArrayList<String> w = split77(msg);
        int nwords = w.size();
        i3n3[0] = -1;
        if (nwords < 2 || nwords > 4) return null;
        String[] b1 = new String[1], b2 = new String[1];
        boolean ok1 = chkcall(w.get(0), b1), ok2 = chkcall(w.get(1), b2);
        String w1 = pad(w.get(0), 13), w2 = pad(w.get(1), 13);
        if (w1.startsWith("DE ") || w1.startsWith("CQ_") || w1.startsWith("CQ ") || w1.startsWith("QRZ ")) ok1 = true;
        if (w1.charAt(0) == '<' && w1.indexOf('>') + 1 >= 5) ok1 = true;
        if (w2.charAt(0) == '<' && w2.indexOf('>') + 1 >= 5) ok2 = true;
        if (!ok1 || !ok2) return null;
        if (w1.charAt(0) == '<' && w2.indexOf('/') >= 0) return null;
        if (w2.charAt(0) == '<' && w1.indexOf('/') >= 0) return null;
        if (nwords == 2 && (!ok2 || w2.indexOf('/') + 1 >= 2)) return null;
        int ir = 0, irpt = 0;
        String last = pad(w.get(nwords - 1), 13);
        if (nwords > 2) {
            char c1 = last.charAt(0);
            String c2 = last.substring(0, 2), lt = rtrim(last);
            if (!isGrid4(last.substring(0, 4)) && c1 != '+' && c1 != '-' && !c2.equals("R+") && !c2.equals("R-")
                    && !lt.equals("RRR") && !lt.equals("RR73") && !lt.equals("73")) return null;
            try {
                if (c1 == '+' || c1 == '-') {
                    ir = 0;
                    irpt = Integer.parseInt(lt.replace("+", ""));
                    if (irpt >= -50 && irpt <= -31) irpt += 101;
                    irpt += 35;
                } else if (c2.equals("R+") || c2.equals("R-")) {
                    ir = 1;
                    irpt = Integer.parseInt(lt.substring(1).replace("+", ""));
                    if (irpt >= -50 && irpt <= -31) irpt += 101;
                    irpt += 35;
                } else if (lt.equals("RRR")) irpt = 2;
                else if (lt.equals("RR73")) irpt = 3;
                else if (lt.equals("73")) irpt = 4;
            } catch (NumberFormatException e) {
                return null;
            }
        }
        int i1p = (rtrim(w1) + " ").indexOf("/P ") + 1, i2p = (rtrim(w2) + " ").indexOf("/P ") + 1;
        int i3 = -1;
        if (nwords == 2 || nwords == 3 || (nwords == 4 && pad(w.get(2), 13).startsWith("R "))) {
            i3 = 1;
            if (i1p >= 4 || i2p >= 4) i3 = 2;
        }
        if (i3 < 0) return null;
        String c13 = b1[0];
        if (w1.startsWith("CQ_") || w1.charAt(0) == '<') c13 = w1;
        int n28a = pack28(c13);
        c13 = b2[0];
        if (w2.charAt(0) == '<') c13 = w2;
        int n28b = pack28(c13);
        int ipa = (i1p >= 4 || (rtrim(w1) + " ").indexOf("/R ") + 1 >= 4) ? 1 : 0;
        int ipb = (i2p >= 4 || (rtrim(w2) + " ").indexOf("/R ") + 1 >= 4) ? 1 : 0;
        String grid4 = last.substring(0, 4);
        int igrid4;
        if (isGrid4(grid4)) {
            ir = nwords >= 3 && rtrim(pad(w.get(2), 13)).equals("R") ? 1 : 0;
            igrid4 = (grid4.charAt(0) - 'A') * 1800 + (grid4.charAt(1) - 'A') * 100 + (grid4.charAt(2) - '0') * 10 + (grid4.charAt(3) - '0');
        } else igrid4 = MAXGRID4 + irpt;
        if (nwords == 2) {
            ir = 0;
            igrid4 = MAXGRID4 + 1;
        }
        int[] c77 = new int[77];
        put(c77, 0, 28, n28a);
        c77[28] = ipa;
        put(c77, 29, 28, n28b);
        c77[57] = ipb;
        c77[58] = ir;
        put(c77, 59, 15, igrid4);
        put(c77, 74, 3, i3);
        i3n3[0] = i3;
        return c77;
    }

    static boolean isGrid4(String g) {
        return rtrim(g).length() == 4 && g.charAt(0) >= 'A' && g.charAt(0) <= 'R' && g.charAt(1) >= 'A' && g.charAt(1) <= 'R'
                && isDigit(g.charAt(2)) && isDigit(g.charAt(3));
    }

    ArrayList<String> split77(String msg) {
        ArrayList<String> w = new ArrayList<String>();
        for (String s : msg.toUpperCase().trim().split(" +")) if (s.length() > 0) w.add(s.length() > 13 ? s.substring(0, 13) : s);
        if (w.size() >= 3) {
            String[] bc = new String[1];
            if (chkcall(w.get(2), bc) && w.get(0).equals("CQ")) {
                String q = "CQ_" + (w.get(1).length() > 10 ? w.get(1).substring(0, 10) : w.get(1));
                w.remove(0);
                w.set(0, q);
            }
        }
        return w;
    }

    // ------------------------------------------------------------------ розпакування

    static String rpt3(int v) {
        String s = String.format("%3s", v < 0 ? "-" + String.format("%02d", -v) : String.format("%02d", v));
        if (s.charAt(0) == ' ') s = "+" + s.substring(1);
        return s;
    }

    /** Поля останнього розпакованого повідомлення (хто кому, звіт, локатор тощо). */
    public static final class Fields {
        public int i3, n3, report = -100, rFlag, rttyTu, euSerial;
        public String to = "", from = "", extra = "", grid = null, rttyState, arrlClass, arrlRac, dxCallTo2;
        public long toH10, toH12, toH22, fromH10, fromH12, fromH22;
    }

    public Fields last;

    /** Сторож хибних для OSD (18.11): позивні в повідомленні мають бути схожі на справжні.
     *  Явний позивний (не хеш) у полі, де мусить бути позивний, — chkcall (буква в перших двох знаках, не Q, цифра,
     *  суфікс-літери); службові слова (DE/QRZ/CQ/CQ_xxx) — лише першим полем i3=1/2; телеметрія (0.5) — відкидається;
     *  нестандартний позивний i3=4 — без пробілів усередині, основна частина — префікс + цифри + літери. */
    boolean osdPlausible(int[] c77) {
        int n3 = (int) bits(c77, 71, 3), i3 = (int) bits(c77, 74, 3);
        if (i3 == 0 && n3 == 5) return false;
        if (i3 == 0 && (n3 == 1 || n3 == 3 || n3 == 4)) return callSlot((int) bits(c77, 0, 28), false) && callSlot((int) bits(c77, 28, 28), false);
        if (i3 == 1 || i3 == 2) return callSlot((int) bits(c77, 0, 28), true) && callSlot((int) bits(c77, 29, 28), false);
        if (i3 == 3) return callSlot((int) bits(c77, 1, 28), false) && callSlot((int) bits(c77, 29, 28), false);
        if (i3 == 4) {
            long n58 = bits(c77, 12, 58);
            char[] c11 = new char[11];
            for (int i = 10; i >= 0; i--) { c11[i] = C38.charAt((int) (n58 % 38)); n58 /= 38; }
            String cs = new String(c11).trim();
            if (cs.length() < 3 || cs.indexOf(' ') >= 0) return false;
            String base = "";
            for (String part : cs.split("/")) if (part.length() > base.length()) base = part;
            return base.matches("[A-Z0-9]?[A-Z][A-Z0-9]?[0-9]{1,4}[A-Z]{1,8}");
        }
        return true;
    }

    private boolean callSlot(int n28, boolean tokenOk) {
        if (n28 < NTOKENS) return tokenOk;
        if (n28 - NTOKENS < MAX22) return true;
        boolean[] u = new boolean[1];
        String c = unpack28(n28, u);
        return u[0] && chkcall(c, new String[1]);
    }

    /** Розпакувати; повертає текст або null (невдало). nrx=1 — прийняте повідомлення. */
    public String unpack77(int[] c77, int nrx) {
        Fields f = new Fields();
        String r = unpack77f(c77, nrx, f);
        last = r == null ? null : f;
        if (r != null) {
            f.i3 = (int) bits(c77, 74, 3);
            f.n3 = (int) bits(c77, 71, 3);
            if (f.to == null) f.to = "";
            if (f.from == null) f.from = "";
            if (f.extra == null) f.extra = "";
        }
        return r;
    }

    private static int rptInt(String s) {
        try {
            return Integer.parseInt(s.trim().replace("+", ""));
        } catch (Exception e) {
            return -100;
        }
    }

    private String unpack77f(int[] c77, int nrx, Fields f) {
        if (!rtrim(mycall13).equals(rtrim(mycall0))) {
            if (rtrim(mycall13).length() > 2) {
                mySet = true;
                mycall0 = mycall13;
                int[] h = saveHashCall(mycall13);
                if (h != null) { hashmy10 = h[0]; hashmy12 = h[1]; hashmy22 = h[2]; }
            } else mySet = false;
        }
        if (!rtrim(dxcall13).equals(rtrim(dxcall0))) {
            if (rtrim(dxcall13).length() > 2) {
                dxSet = true;
                dxcall0 = dxcall13;
                hashdx10 = ihashcall(dxcall13, 10);
                hashdx12 = ihashcall(dxcall13, 12);
                hashdx22 = ihashcall(dxcall13, 22);
            }
        }
        boolean ok = true;
        boolean[] u = new boolean[1];
        int n3 = (int) bits(c77, 71, 3), i3 = (int) bits(c77, 74, 3);
        String msg = "";
        if (i3 == 0 && n3 == 0) {
            msg = rtrim(adjustl(unpacktext77(c77), 13));
            if (msg.length() == 0) return null;
            f.extra = msg;
        } else if (i3 == 0 && n3 == 1) {
            int n28a = (int) bits(c77, 0, 28), n28b = (int) bits(c77, 28, 28), n10 = (int) bits(c77, 56, 10), n5 = (int) bits(c77, 66, 5);
            int irpt = 2 * n5 - 30;
            String crpt = rpt3(irpt);
            String c1 = unpack28(n28a, u);
            if (!u[0] || n28a <= 2) ok = false;
            String c2 = unpack28(n28b, u);
            if (!u[0] || n28b <= 2) ok = false;
            String c3 = hash10(n10);
            if (nrx == 1 && dxSet && hashdx10 == n10) c3 = "<" + rtrim(dxcall13) + ">";
            if (nrx == 0 && mySet && n10 == hashmy10) c3 = "<" + rtrim(mycall13) + ">";
            msg = c1 + " RR73; " + c2 + " " + c3 + " " + crpt;
            f.to = c1; f.dxCallTo2 = c2; f.from = c3; f.report = irpt; f.fromH10 = n10; f.extra = "RR73";
        } else if (i3 == 0 && n3 == 2) {
            return null;
        } else if (i3 == 0 && (n3 == 3 || n3 == 4)) {
            int n28a = (int) bits(c77, 0, 28), n28b = (int) bits(c77, 28, 28), ir = c77[56], intx = (int) bits(c77, 57, 4),
                    nclass = (int) bits(c77, 61, 3), isec = (int) bits(c77, 64, 7);
            if (isec > CSEC.length || isec < 1) { ok = false; isec = 1; }
            String c1 = unpack28(n28a, u);
            if (!u[0] || n28a <= 2) ok = false;
            String c2 = unpack28(n28b, u);
            if (!u[0] || n28b <= 2) ok = false;
            int ntx = intx + 1;
            if (n3 == 4) ntx += 16;
            String cntx = String.format("%2d", ntx) + (char) ('A' + nclass);
            String sec = CSEC[isec - 1];
            if (ir == 0 && ntx < 10) msg = c1 + " " + c2 + cntx + " " + sec;
            if (ir == 1 && ntx < 10) msg = c1 + " " + c2 + " R" + cntx + " " + sec;
            if (ir == 0 && ntx >= 10) msg = c1 + " " + c2 + " " + cntx + " " + sec;
            if (ir == 1 && ntx >= 10) msg = c1 + " " + c2 + " R " + cntx + " " + sec;
            f.to = c1; f.from = c2; f.rFlag = ir; f.euSerial = ntx; f.arrlClass = "" + (char) ('A' + nclass); f.arrlRac = sec.trim();
            f.extra = msg.substring(Math.min(msg.length(), (c1 + " " + c2).length())).trim();
        } else if (i3 == 0 && n3 == 5) {
            long a = bits(c77, 0, 23), b = bits(c77, 23, 24), c = bits(c77, 47, 24);
            String s = String.format("%06X%06X%06X", a, b, c);
            int k = 0;
            while (k < s.length() && s.charAt(k) == '0') k++; // як у WSJT-X: усі нулі → порожньо
            msg = s.substring(k);
            f.extra = msg;
        } else if (i3 == 0 && n3 == 6) {
            int j48 = c77[47], j49 = c77[48], j50 = c77[49];
            int itype;
            if (j50 == 1) itype = 2;
            else if (j49 == 0) itype = 1;
            else if (j48 == 0) itype = 3;
            else return null;
            if (itype == 1) {
                int n28 = (int) bits(c77, 0, 28), igrid4 = (int) bits(c77, 28, 15), idbm = (int) bits(c77, 43, 5);
                idbm = Math.round(idbm * 10.0f / 3.0f);
                if (idbm < 0 || idbm > 60) ok = false;
                String c1 = unpack28(n28, u);
                if (!u[0]) ok = false;
                String g = toGrid4(igrid4);
                if (g == null) { ok = false; g = "    "; }
                msg = c1 + " " + g + " " + idbm;
                if (ok) saveHashCall(c1);
            } else if (itype == 2) {
                int n28 = (int) bits(c77, 0, 28), npfx = (int) bits(c77, 28, 16), idbm = (int) bits(c77, 44, 5);
                idbm = Math.round(idbm * 10.0f / 3.0f);
                if (idbm < 0 || idbm > 60) ok = false;
                String c1 = unpack28(n28, u);
                if (!u[0]) ok = false;
                int nzzz = 46656;
                String cpfx;
                if (npfx < nzzz) {
                    char[] p = {' ', ' ', ' '};
                    for (int i = 2; i >= 0; i--) {
                        p[i] = A2.charAt(npfx % 36);
                        npfx /= 36;
                        if (npfx == 0) break;
                    }
                    cpfx = new String(p).trim();
                    msg = cpfx + "/" + c1 + " " + idbm;
                    saveHashCall(cpfx + "/" + c1);
                } else {
                    npfx -= nzzz;
                    if (npfx <= 35) cpfx = "" + A2.charAt(npfx);
                    else if (npfx <= 1295) cpfx = "" + A2.charAt(npfx / 36) + A2.charAt(npfx % 36);
                    else if (npfx <= 12959) cpfx = "" + A2.charAt(npfx / 360) + A2.charAt((npfx / 10) % 36) + A2.charAt(npfx % 10);
                    else return null;
                    msg = c1 + "/" + cpfx + " " + idbm;
                    saveHashCall(c1 + "/" + cpfx);
                }
            } else {
                int n22 = (int) bits(c77, 0, 22), igrid6 = (int) bits(c77, 22, 25);
                String c1 = unpack28(n22 + 2063592, u);
                if (!u[0]) ok = false;
                String g = toGridX(igrid6, 25);
                if (g == null) { ok = false; g = ""; }
                msg = c1 + " " + g;
            }
            f.extra = msg;
        } else if (i3 == 0 && n3 > 6) {
            return null;
        } else if (i3 == 1 || i3 == 2) {
            int n28a = (int) bits(c77, 0, 28), ipa = c77[28], n28b = (int) bits(c77, 29, 28), ipb = c77[57], ir = c77[58];
            int igrid4 = (int) bits(c77, 59, 15);
            String c1 = unpack28(n28a, u);
            if (nrx == 1 && mySet && hashmy22 == n28a - 2063592) { c1 = "<" + rtrim(mycall13) + ">"; u[0] = true; }
            if (!u[0]) ok = false;
            String c2 = unpack28(n28b, u);
            if (!u[0]) ok = false;
            if (c1.startsWith("CQ_")) c1 = "CQ " + c1.substring(3);
            f.rFlag = ir;
            if (n28a >= 2063592 && n28a < 2063592 + 4194304) f.toH22 = n28a - 2063592;
            if (n28b >= 2063592 && n28b < 2063592 + 4194304) f.fromH22 = n28b - 2063592;
            if (c1.indexOf('<') < 0) {
                int i = pad(c1, 13).indexOf(' ') + 1;
                if (i >= 4 && ipa == 1 && i3 == 1) c1 = rtrim(c1) + "/R";
                if (i >= 4 && ipa == 1 && i3 == 2) c1 = rtrim(c1) + "/P";
            }
            if (c2.indexOf('<') < 0) {
                int i = pad(c2, 13).indexOf(' ') + 1;
                if (i >= 4 && ipb == 1 && i3 == 1) c2 = rtrim(c2) + "/R";
                if (i >= 4 && ipb == 1 && i3 == 2) c2 = rtrim(c2) + "/P";
                if (i >= 4) saveHashCall(c2);
            }
            if (igrid4 <= MAXGRID4) {
                String g = toGrid4(igrid4);
                if (g == null) { ok = false; g = "    "; }
                msg = ir == 0 ? c1 + " " + c2 + " " + g : c1 + " " + c2 + " R " + g;
                if (msg.startsWith("CQ ") && ir == 1) ok = false;
                f.extra = ir == 0 ? g : "R " + g;
                f.grid = "RR73".equals(g) ? null : g;
            } else {
                int irpt = igrid4 - MAXGRID4;
                if (irpt == 1) msg = c1 + " " + c2;
                if (irpt == 2) msg = c1 + " " + c2 + " RRR";
                if (irpt == 3) msg = c1 + " " + c2 + " RR73";
                if (irpt == 4) msg = c1 + " " + c2 + " 73";
                if (irpt >= 5) {
                    int isnr = irpt - 35;
                    if (isnr > 50) isnr -= 101;
                    String crpt = rpt3(isnr);
                    msg = ir == 0 ? c1 + " " + c2 + " " + crpt : c1 + " " + c2 + " R" + crpt;
                    f.extra = ir == 0 ? crpt : "R" + crpt;
                    f.report = isnr;
                }
                if (irpt == 2) f.extra = "RRR";
                if (irpt == 3) f.extra = "RR73";
                if (irpt == 4) f.extra = "73";
                if (irpt == 0) msg = "";
                if (msg.startsWith("CQ ") && irpt >= 2) ok = false;
            }
            f.to = c1;
            f.from = c2;
        } else if (i3 == 3) {
            int itu = c77[0], n28a = (int) bits(c77, 1, 28), n28b = (int) bits(c77, 29, 28), ir = c77[57], irpt = (int) bits(c77, 58, 3),
                    nexch = (int) bits(c77, 61, 13);
            String crpt = "5" + (irpt + 2) + "9";
            String c1 = unpack28(n28a, u);
            if (!u[0]) ok = false;
            String c2 = unpack28(n28b, u);
            if (!u[0]) ok = false;
            int imult = nexch > 8000 ? nexch - 8000 : 0, nserial = nexch < 8000 ? nexch : 0;
            String tail = null;
            if (imult >= 1 && imult <= CMULT.length) tail = CMULT[imult - 1];
            else if (nserial >= 1 && nserial <= 7999) tail = String.format("%04d", nserial);
            if (tail != null) msg = (itu == 1 ? "TU; " : "") + c1 + " " + c2 + (ir == 1 ? " R " : " ") + crpt + " " + tail;
            f.to = c1; f.from = c2; f.rttyTu = itu; f.rFlag = ir; f.report = rptInt(crpt); f.rttyState = tail;
            f.extra = (ir == 1 ? "R " : "") + crpt + " " + tail;
        } else if (i3 == 4) {
            int n12 = (int) bits(c77, 0, 12);
            long n58 = bits(c77, 12, 58);
            int iflip = c77[70], nrpt = (int) bits(c77, 71, 2), icq = c77[73];
            char[] c11 = new char[11];
            for (int i = 10; i >= 0; i--) {
                c11[i] = C38.charAt((int) (n58 % 38));
                n58 /= 38;
            }
            String cs = rtrim(adjustl(new String(c11), 13));
            String c3 = hash12(n12), c1, c2;
            if (iflip == 0) {
                c1 = c3;
                c2 = cs;
                saveHashCall(c2);
                if (nrx == 1 && dxSet && mySet && c2.equals(rtrim(dxcall13)) && n12 == hashmy12) c1 = "<" + rtrim(mycall13) + ">";
                if (nrx == 1 && mySet && c1.contains("<...>") && n12 == hashmy12) c1 = "<" + rtrim(mycall13) + ">";
            } else {
                c1 = cs;
                c2 = c3;
                if (nrx == 0 && mySet && n12 == hashmy12) c2 = "<" + rtrim(mycall13) + ">";
            }
            if (icq == 0) {
                if (nrpt == 0) msg = c1 + " " + c2;
                if (nrpt == 1) msg = c1 + " " + c2 + " RRR";
                if (nrpt == 2) msg = c1 + " " + c2 + " RR73";
                if (nrpt == 3) msg = c1 + " " + c2 + " 73";
            } else msg = "CQ " + c2;
            if (icq == 1) { f.to = "CQ"; f.from = c2; }
            else {
                f.to = c1; f.from = c2;
                if (iflip == 0) f.toH12 = n12; else f.fromH12 = n12;
                f.extra = nrpt == 1 ? "RRR" : nrpt == 2 ? "RR73" : nrpt == 3 ? "73" : "";
            }
        } else if (i3 == 5) {
            int n12 = (int) bits(c77, 0, 12), n22 = (int) bits(c77, 12, 22), ir = c77[34], irpt = (int) bits(c77, 35, 3),
                    iserial = (int) bits(c77, 38, 11), igrid6 = (int) bits(c77, 49, 25);
            if (igrid6 < 0 || igrid6 > 18662399) return null;
            String c1 = hash12(n12);
            if (n12 == hashmy12) c1 = "<" + rtrim(mycall13) + ">";
            String c2 = hash22(n22);
            String cexch = String.format("%2d%04d", 52 + irpt, iserial);
            String g = toGridX(igrid6, 24);
            if (g == null) { ok = false; g = ""; }
            msg = c1 + " " + c2 + (ir == 1 ? " R " : " ") + cexch + " " + g;
            f.to = c1; f.from = c2; f.rFlag = ir; f.report = 52 + irpt; f.euSerial = iserial; f.grid = g; f.toH12 = n12; f.fromH22 = n22;
            f.extra = (ir == 1 ? "R " : "") + cexch + " " + g;
        } else {
            return null;
        }
        if (msg.startsWith("CQ <")) ok = false;
        return ok ? msg : null;
    }

    static String toGrid4(int n) {
        int j1 = n / 1800;
        if (j1 < 0 || j1 > 17) return null;
        n -= j1 * 1800;
        int j2 = n / 100;
        if (j2 < 0 || j2 > 17) return null;
        n -= j2 * 100;
        int j3 = n / 10;
        if (j3 < 0 || j3 > 9) return null;
        int j4 = n - j3 * 10;
        return "" + (char) ('A' + j1) + (char) ('A' + j2) + (char) ('0' + j3) + (char) ('0' + j4);
    }

    /** sub=24 — to_grid6 (повний 6-знаковий), sub=25 — to_grid (5,6-й символи можуть бути порожні). */
    static String toGridX(int n, int sub) {
        int s2 = sub * sub;
        int j1 = n / (1800 * s2);
        if (j1 < 0 || j1 > 17) return null;
        n -= j1 * 1800 * s2;
        int j2 = n / (100 * s2);
        if (j2 < 0 || j2 > 17) return null;
        n -= j2 * 100 * s2;
        int j3 = n / (10 * s2);
        if (j3 < 0 || j3 > 9) return null;
        n -= j3 * 10 * s2;
        int j4 = n / s2;
        if (j4 < 0 || j4 > 9) return null;
        n -= j4 * s2;
        int j5 = n / sub;
        if (j5 < 0 || j5 > sub - 1) return null;
        int j6 = n - j5 * sub;
        if (j6 < 0 || j6 > sub - 1) return null;
        String g = "" + (char) ('A' + j1) + (char) ('A' + j2) + (char) ('0' + j3) + (char) ('0' + j4);
        if (sub == 24 || j5 != 24 || j6 != 24) g += "" + (char) ('A' + j5) + (char) ('A' + j6);
        return g;
    }

    static String unpacktext77(int[] c77) {
        BigInteger v = BigInteger.ZERO;
        for (int i = 0; i < 71; i++) v = v.shiftLeft(1).or(BigInteger.valueOf(c77[i]));
        char[] c = new char[13];
        BigInteger b42 = BigInteger.valueOf(42);
        for (int i = 12; i >= 0; i--) {
            BigInteger[] qr = v.divideAndRemainder(b42);
            c[i] = C42.charAt(qr[1].intValue());
            v = qr[0];
        }
        return new String(c);
    }

    static final String[] CSEC = {"AB", "AK", "AL", "AR", "AZ", "BC", "CO", "CT", "DE", "EB", "EMA", "ENY", "EPA", "EWA", "GA", "GH",
            "IA", "ID", "IL", "IN", "KS", "KY", "LA", "LAX", "NS", "MB", "MDC", "ME", "MI", "MN", "MO", "MS", "MT", "NC", "ND", "NE",
            "NFL", "NH", "NL", "NLI", "NM", "NNJ", "NNY", "TER", "NTX", "NV", "OH", "OK", "ONE", "ONN", "ONS", "OR", "ORG", "PAC",
            "PR", "QC", "RI", "SB", "SC", "SCV", "SD", "SDG", "SF", "SFL", "SJV", "SK", "SNJ", "STX", "SV", "TN", "UT", "VA", "VI",
            "VT", "WCF", "WI", "WMA", "WNY", "WPA", "WTX", "WV", "WWA", "WY", "DX", "PE", "NB"};
    static final String[] CMULT;

    static {
        String[] base = {"AL", "AK", "AZ", "AR", "CA", "CO", "CT", "DE", "FL", "GA", "HI", "ID", "IL", "IN", "IA", "KS", "KY", "LA",
                "ME", "MD", "MA", "MI", "MN", "MS", "MO", "MT", "NE", "NV", "NH", "NJ", "NM", "NY", "NC", "ND", "OH", "OK", "OR", "PA",
                "RI", "SC", "SD", "TN", "TX", "UT", "VT", "VA", "WA", "WV", "WI", "WY", "NB", "NS", "QC", "ON", "MB", "SK", "AB", "BC",
                "NWT", "NF", "LB", "NU", "YT", "PEI", "DC", "DR", "FR", "GD", "GR", "OV", "ZH", "ZL"};
        CMULT = new String[171];
        System.arraycopy(base, 0, CMULT, 0, base.length);
        for (int i = base.length; i < 171; i++) CMULT[i] = String.format("X%02d", i - base.length + 1);
    }

    // ================================================================== пакування всіх типів (порт pack77 WSJT-X)

    /** Базовий позивний для повідомлень «$DX …» (як dxbase у WSJT-X). */
    public String dxbase = "";

    /** Результат пакування: 77 біт (0/1), i3, n3. */
    public static final class Packed {
        public final int[] c77;
        public final int i3, n3;
        Packed(int[] c77, int i3, int n3) { this.c77 = c77; this.i3 = i3; this.n3 = n3; }
    }

    /** Слова повідомлення після split77 (кожне — до 13 символів) і нормалізований текст. */
    static final class Words {
        String msg;            // 37 символів: великі літери, одиночні пробіли
        final String[] w = new String[20]; // 1-базові, кожне доповнене пробілами до 13
        int n;
        String w(int i) { return i >= 1 && i < w.length && w[i] != null ? w[i] : pad("", 13); }
        String t(int i) { return rtrim(w(i)); }
    }

    /** split77: великі літери, згортання пробілів, розбиття на слова; «CQ XX K1ABC …» → «CQ_XX K1ABC …». */
    static Words split77f(String msg37) {
        Words r = new Words();
        char[] m = pad(msg37, 37).toCharArray();
        int iz = rtrim(new String(m)).length();
        int j = 0, k = 0, n = 0;
        char c0 = ' ';
        char[][] w = new char[20][13];
        for (char[] x : w) java.util.Arrays.fill(x, ' ');
        for (int i = 0; i < iz; i++) {
            char c = m[i] == 0 ? ' ' : m[i];
            if (c == ' ' && c0 == ' ') continue;
            if (c != ' ' && c0 == ' ') { k++; n = 0; }
            j++;
            n++;
            if (c >= 'a' && c <= 'z') c = (char) (c - 32);
            m[j - 1] = c;
            if (n <= 13 && k < 20) w[k][n - 1] = c;
            c0 = c;
        }
        for (int i = j; i < 37; i++) m[i] = ' ';
        r.msg = new String(m);
        r.n = k;
        for (int i = 1; i < 20; i++) r.w[i] = new String(w[i]);
        if (r.n >= 3) {
            String[] bc = new String[1];
            if (chkcall(r.w[3], bc) && r.w[1].startsWith("CQ ")) {
                r.w[1] = pad("CQ_" + r.w[2].substring(0, 10), 13);
                for (int i = 2; i <= 12; i++) r.w[i] = r.w[i + 1];
                r.n--;
            }
        }
        return r;
    }

    private static int[] bitsOf(long[] vals, int[] lens) {
        int[] c = new int[77];
        int p = 0;
        for (int i = 0; i < vals.length; i++) { put(c, p, lens[i], vals[i]); p += lens[i]; }
        if (p != 77) throw new IllegalStateException("bits " + p);
        return c;
    }

    /** Ціле число у стилі списочного читання Fortran: [+-]цифри; інакше null. */
    static Integer readInt(String s) {
        String t = s.trim();
        if (!t.matches("[+-]?[0-9]+")) return null;
        try { return Integer.valueOf(t.startsWith("+") ? t.substring(1) : t); } catch (NumberFormatException e) { return null; }
    }

    /** Вміст між «<» і «>» (як c13(2:i2-1) у Fortran; без «>» — порожньо). */
    private static String inner(String s) {
        int i2 = s.indexOf('>');
        return i2 < 1 ? "" : s.substring(1, i2);
    }

    /** Пакування повідомлення (як pack77 у WSJT-X). i3hint/n3hint: звичайно -1/-1; 0/5 — телеметрія; 0/6 — WSPR тип 3. */
    public Packed pack77(String msg0, int i3hint, int n3hint) {
        String msg = pad(msg0 == null ? "" : msg0, 37);
        if (msg.startsWith("$DX")) {
            int i1 = msg.indexOf(' ');
            msg = pad(rtrim(dxbase) + " " + msg.substring(i1 + 1), 37);
        }
        Words ws = null;
        boolean tryTel;
        if (i3hint == 0 && n3hint == 5) tryTel = true;
        else {
            ws = split77f(msg);
            msg = ws.msg;
            tryTel = false;
            boolean cq = msg.startsWith("CQ ") || msg.startsWith("DE ") || msg.startsWith("QRZ ");
            if (!cq) {
                Packed p = pack77_01(ws);
                if (p != null) return p;
                p = pack77_03(ws);
                if (p != null) return p;
                if (ws.n < 2) tryTel = true;
            }
        }
        if (tryTel) {
            int i0 = msg.indexOf(' ');
            String c18 = i0 < 0 ? msg : msg.substring(0, i0);
            if (c18.length() > 18) c18 = c18.substring(0, 18);
            c18 = adjustr(c18, 18);
            long[] ntel = {-99, -99, -99};
            for (int f = 0; f < 3; f++) {
                String fld = c18.substring(6 * f, 6 * f + 6).replace(" ", "");
                if (fld.length() == 0) { ntel[f] = 0; continue; }
                if (!fld.matches("[0-9A-Fa-f]+")) break; // помилка читання: решта лишається -99
                ntel[f] = Long.parseLong(fld, 16);
            }
            if (ntel[0] >= (1L << 23)) return freeText(msg);
            if (ntel[0] >= 0 && ntel[1] >= 0 && ntel[2] >= 0)
                return new Packed(bitsOf(new long[]{ntel[0], ntel[1], ntel[2], 5, 0}, new int[]{23, 24, 24, 3, 3}), 0, 5);
            if (ws == null) { ws = split77f(msg); msg = ws.msg; }
        }
        Packed p = pack77_06(ws, i3hint, n3hint);
        if (p != null) return p;
        p = pack77_1(ws);
        if (p != null) return p;
        p = pack77_3(ws);
        if (p != null) return p;
        p = pack77_4(ws);
        if (p != null) return p;
        p = pack77_5(ws);
        if (p != null) return p;
        return freeText(msg);
    }

    public Packed pack77(String msg) { return pack77(msg, -1, -1); }

    private Packed freeText(String msg) {
        int[] c = new int[77];
        int[] t = packtext77(pad(msg, 13).substring(0, 13));
        System.arraycopy(t, 0, c, 0, 71);
        return new Packed(c, 0, 0); // n3=0, i3=0 — останні 6 біт нулі
    }

    /** Вільний текст: 13 символів (вирівняно праворуч) у системі числення 42 → 71 біт. */
    static int[] packtext77(String c13) {
        String w = adjustr(c13, 13);
        java.math.BigInteger v = java.math.BigInteger.ZERO, b42 = java.math.BigInteger.valueOf(42);
        for (int i = 0; i < 13; i++) {
            int j = C42.indexOf(w.charAt(i));
            if (j < 0) j = 0;
            v = v.multiply(b42).add(java.math.BigInteger.valueOf(j));
        }
        int[] c = new int[71];
        for (int i = 70; i >= 0; i--) { c[i] = v.testBit(70 - i) ? 1 : 0; }
        return c;
    }

    // 0.1 — DXpedition: «K1ABC RR73; W9XYZ <KH1/KH7Z> -11»
    private Packed pack77_01(Words ws) {
        if (ws.n != 5) return null;
        if (!ws.t(2).equals("RR73;")) return null;
        if (ws.w(4).charAt(0) != '<') return null;
        if (ws.w(4).indexOf('>') < 0) return null;
        Integer n = readInt(ws.w(5));
        if (n == null) return null;
        int n5 = (n + 30) / 2;
        if (n5 < 0) n5 = 0;
        if (n5 > 31) n5 = 31;
        String[] bc = new String[1];
        if (!chkcall(ws.w(1), bc)) return null;
        if (!chkcall(ws.w(3), bc)) return null;
        int n28a = pack28(ws.w(1)), n28b = pack28(ws.w(3));
        saveHashCall(ws.w(4));
        int n10 = ihashcall(pad(inner(ws.w(4)), 13), 10);
        return new Packed(bitsOf(new long[]{n28a, n28b, n10, n5, 1, 0}, new int[]{28, 28, 10, 5, 3, 3}), 0, 1);
    }

    // 0.3/0.4 — ARRL Field Day: «WA9XYZ KA1ABC R 16A EMA»
    private Packed pack77_03(Words ws) {
        int nw = ws.n;
        if (nw < 4 || nw > 5) return null;
        String[] bc = new String[1];
        if (!chkcall(ws.w(1), bc) || !chkcall(ws.w(2), bc)) return null;
        String last3 = ws.w(nw).substring(0, 3);
        int isec = -1;
        for (int i = 0; i < CSEC.length; i++) if (pad(CSEC[i], 3).equals(last3)) { isec = i + 1; break; }
        if (isec == -1) return null;
        if (nw == 5 && !ws.t(3).equals("R")) return null;
        String wx = ws.t(nw - 1);
        int j = wx.length() - 1;
        Integer ntx = j >= 1 ? readInt(wx.substring(0, j)) : null;
        if (ntx == null || ntx < 1 || ntx > 32) return null;
        int nclass = wx.charAt(j) - 'A';
        int m = ws.t(nw).length();
        if (m < 2 || m > 3) return null;
        if (nclass < 0 || nclass > 7) return null; // у WSJT-X дає «***» → «bad message»
        int n3 = 3, intx = ntx - 1;
        if (intx >= 16) { n3 = 4; intx = ntx - 17; }
        int n28a = pack28(ws.w(1)), n28b = pack28(ws.w(2));
        int ir = ws.w(3).startsWith("R ") ? 1 : 0;
        return new Packed(bitsOf(new long[]{n28a, n28b, ir, intx, nclass, isec, n3, 0}, new int[]{28, 28, 1, 4, 3, 7, 3, 3}), 0, n3);
    }

    private static boolean isGrid6(String g, boolean allow4) {
        String t = rtrim(g);
        int L = t.length();
        if (!(L == 6 || (allow4 && L == 4))) return false;
        String p = pad(g, 6);
        if (p.charAt(0) < 'A' || p.charAt(0) > 'R' || p.charAt(1) < 'A' || p.charAt(1) > 'R') return false;
        if (!isDigit(p.charAt(2)) || !isDigit(p.charAt(3))) return false;
        if (L == 4) return true;
        return p.charAt(4) >= 'A' && p.charAt(4) <= 'X' && p.charAt(5) >= 'A' && p.charAt(5) <= 'X';
    }

    // 0.6 — WSPR (типи 1, 2, 3)
    private Packed pack77_06(Words ws, int i3hint, int n3hint) {
        int m1 = ws.t(1).length(), m2 = ws.t(2).length(), m3 = ws.t(3).length();
        String w1 = ws.w(1), w2 = ws.w(2), w3 = ws.w(3);
        if (ws.n == 3 && m1 >= 3 && m1 <= 6 && m2 == 4 && m3 <= 2) {
            if (!isGrid4(w2.substring(0, 4))) return null;
            if (!isDigit(w3.charAt(0))) return null;
            if (m3 == 2 && !isDigit(w3.charAt(1))) return null;
            int n28 = pack28(w1);
            String g = w2.substring(0, 4);
            int igrid4 = (g.charAt(0) - 'A') * 1800 + (g.charAt(1) - 'A') * 100 + (g.charAt(2) - '0') * 10 + (g.charAt(3) - '0');
            int idbm = readInt(w3);
            if (idbm < 0) idbm = 0;
            if (idbm > 60) idbm = 60;
            idbm = nint(0.3f * idbm);
            return new Packed(bitsOf(new long[]{n28, igrid4, idbm, 0, 0, 0, 6, 0}, new int[]{28, 15, 5, 1, 1, 21, 3, 3}), 0, 6);
        }
        if (ws.n == 2 && m1 >= 5 && m1 <= 10 && m2 <= 2) {
            int i1 = w1.indexOf('/') + 1;
            if (i1 < 2 || i1 == m1) return null;
            if (!isDigit(w2.charAt(0))) return null;
            if (i1 == m1 - 3 && !isDigit(w1.charAt(m1 - 1))) return null;
            if (m2 == 2 && !isDigit(w2.charAt(1))) return null;
            String[] bc = new String[1];
            if (!chkcall(w1, bc)) return null;
            int npfx = 0;
            if (i1 <= 4) {
                npfx = A2.indexOf(w1.charAt(0));
                if (i1 >= 3) npfx = 36 * npfx + A2.indexOf(w1.charAt(1));
                if (i1 == 4) npfx = 36 * npfx + A2.indexOf(w1.charAt(2));
            } else {
                if (m1 - i1 == 1) npfx = A2.indexOf(w1.charAt(i1));
                if (m1 - i1 == 2) npfx = 36 * A2.indexOf(w1.charAt(i1)) + A2.indexOf(w1.charAt(i1 + 1));
                if (m1 - i1 == 3) {
                    if (!isDigit(w1.charAt(i1 + 2))) return null;
                    npfx = 36 * 10 * A2.indexOf(w1.charAt(i1)) + 10 * A2.indexOf(w1.charAt(i1 + 1)) + A2.indexOf(w1.charAt(i1 + 2));
                }
                npfx += 46656;
            }
            int n28 = pack28(pad(bc[0], 13));
            int idbm = readInt(w2);
            if (idbm < 0) idbm = 0;
            if (idbm > 60) idbm = 60;
            idbm = nint(0.3f * idbm);
            return new Packed(bitsOf(new long[]{n28, npfx, idbm, 1, 0, 6, 0}, new int[]{28, 16, 5, 1, 21, 3, 3}), 0, 6);
        }
        if (i3hint == 0 && n3hint == 6 && ws.n == 2 && m1 >= 5 && m1 <= 12 && m2 <= 6) {
            if (w1.indexOf('<') < 0 || w1.indexOf('>') < 0) return null;
            String g6 = w2.substring(0, 6);
            if (!isGrid6(g6, true)) return null;
            int n28 = pack28(w1);
            int n22 = n28 - 2063592;
            int k1 = (g6.charAt(0) - 'A') * 18 * 10 * 10 * 25 * 25, k2 = (g6.charAt(1) - 'A') * 10 * 10 * 25 * 25,
                    k3 = (g6.charAt(2) - '0') * 10 * 25 * 25, k4 = (g6.charAt(3) - '0') * 25 * 25;
            int igrid6 = g6.substring(4, 6).equals("  ") ? k1 + k2 + k3 + k4 + 24 * 25 + 24
                    : k1 + k2 + k3 + k4 + (g6.charAt(4) - 'A') * 25 + (g6.charAt(5) - 'A');
            return new Packed(bitsOf(new long[]{n22, igrid6, 2, 0, 6, 0}, new int[]{22, 25, 3, 21, 3, 3}), 0, 6);
        }
        return null;
    }

    /** nint Fortran: округлення до найближчого, половина — від нуля. */
    static int nint(float x) { return x >= 0 ? (int) Math.floor(x + 0.5f) : -(int) Math.floor(-x + 0.5f); }

    // 1/2 — стандартне повідомлення (з /R або /P)
    private Packed pack77_1(Words ws) {
        int nw = ws.n;
        if (nw < 2 || nw > 4) return null;
        String[] b1 = new String[1], b2 = new String[1];
        String w1 = ws.w(1), w2 = ws.w(2);
        boolean ok1 = chkcall(w1, b1), ok2 = chkcall(w2, b2);
        if (w1.startsWith("DE ") || w1.startsWith("CQ_") || w1.startsWith("CQ ") || w1.startsWith("QRZ ")) ok1 = true;
        if (w1.charAt(0) == '<' && w1.indexOf('>') + 1 >= 5) ok1 = true;
        if (w2.charAt(0) == '<' && w2.indexOf('>') + 1 >= 5) ok2 = true;
        if (!ok1 || !ok2) return null;
        if (w1.charAt(0) == '<' && w2.indexOf('/') >= 0) return null;
        if (w2.charAt(0) == '<' && w1.indexOf('/') >= 0) return null;
        if (nw == 2 && (!ok2 || w2.indexOf('/') + 1 >= 2)) return null;
        int ir = 0, irpt = 0;
        String wl = ws.w(nw);
        if (nw != 2) {
            char c1 = wl.charAt(0);
            String c2 = wl.substring(0, 2), tl = rtrim(wl);
            if (!isGrid4(wl.substring(0, 4)) && c1 != '+' && c1 != '-' && !c2.equals("R+") && !c2.equals("R-")
                    && !tl.equals("RRR") && !tl.equals("RR73") && !tl.equals("73")) return null;
            if (c1 == '+' || c1 == '-') {
                Integer v = readInt(wl);
                if (v == null) return null;
                irpt = v;
                if (irpt >= -50 && irpt <= -31) irpt += 101;
                irpt += 35;
            } else if (c2.equals("R+") || c2.equals("R-")) {
                ir = 1;
                Integer v = readInt(wl.substring(1));
                if (v == null) return null;
                irpt = v;
                if (irpt >= -50 && irpt <= -31) irpt += 101;
                irpt += 35;
            } else if (tl.equals("RRR")) irpt = 2;
            else if (tl.equals("RR73")) irpt = 3;
            else if (tl.equals("73")) irpt = 4;
        }
        int i1p = (rtrim(w1) + " ").indexOf("/P ") + 1, i2p = (rtrim(w2) + " ").indexOf("/P ") + 1;
        int i3;
        if (nw == 2 || nw == 3 || (nw == 4 && ws.w(3).startsWith("R "))) {
            i3 = 1;
            if (i1p >= 4 || i2p >= 4) i3 = 2;
        } else return null;
        String c13 = pad(b1[0], 13);
        if (c13.startsWith("CQ_") || w1.charAt(0) == '<') c13 = w1;
        int n28a = pack28(c13);
        c13 = pad(b2[0], 13);
        if (w2.charAt(0) == '<') c13 = w2;
        int n28b = pack28(c13);
        int ipa = (i1p >= 4 || (rtrim(w1) + " ").indexOf("/R ") + 1 >= 4) ? 1 : 0;
        int ipb = (i2p >= 4 || (rtrim(w2) + " ").indexOf("/R ") + 1 >= 4) ? 1 : 0;
        String g = wl.substring(0, 4);
        int igrid4;
        if (isGrid4(g)) {
            ir = ws.t(3).equals("R") ? 1 : 0;
            igrid4 = (g.charAt(0) - 'A') * 1800 + (g.charAt(1) - 'A') * 100 + (g.charAt(2) - '0') * 10 + (g.charAt(3) - '0');
        } else igrid4 = MAXGRID4 + irpt;
        if (nw == 2) { ir = 0; igrid4 = MAXGRID4 + 1; }
        return new Packed(bitsOf(new long[]{n28a, ipa, n28b, ipb, ir, igrid4, i3}, new int[]{28, 1, 28, 1, 1, 15, 3}), i3, 0);
    }

    // 3 — ARRL RTTY Roundup: «TU; W9XYZ K1ABC R 579 MA»
    private Packed pack77_3(Words ws) {
        if (ws.w(1).charAt(0) == '<' && ws.w(2).charAt(0) == '<') return null;
        int nw = ws.n;
        if (nw < 4 || nw > 6) return null;
        int i1 = ws.t(1).equals("TU;") ? 2 : 1;
        String[] bc = new String[1];
        if (!chkcall(ws.w(i1), bc) || !chkcall(ws.w(i1 + 1), bc)) return null;
        String crpt = ws.w(nw - 1).substring(0, 3);
        if (crpt.indexOf('-') >= 0 || crpt.indexOf('+') >= 0) return null;
        int nserial = 0;
        if (crpt.charAt(0) == '5' && crpt.charAt(1) >= '2' && crpt.charAt(1) <= '9' && crpt.charAt(2) == '9') {
            Integer v = readInt(ws.w(nw));
            if (v != null) nserial = v;
        }
        String mult = null;
        int imult = -1;
        String last = ws.t(nw);
        for (int i = 0; i < CMULT.length; i++) if (last.length() <= 3 && CMULT[i].equals(last)) { imult = i + 1; mult = CMULT[i]; break; }
        int nexch = 0;
        if (nserial > 0) nexch = nserial;
        if (imult > 0) nexch = 8000 + imult;
        if (mult == null && nserial <= 0) return null;
        int itu = ws.t(1).equals("TU;") ? 1 : 0;
        int n28a = pack28(ws.w(1 + itu)), n28b = pack28(ws.w(2 + itu));
        int ir = ws.w(3 + itu).startsWith("R ") ? 1 : 0;
        Integer rv = readInt(ws.w(3 + itu + ir));
        if (rv == null) return null; // у WSJT-X тут невизначений результат
        int irpt = (rv - 509) / 10 - 2;
        if (irpt < 0) irpt = 0;
        if (irpt > 7) irpt = 7;
        if (nexch >= 8192) return null; // не влазить у 13 біт — у WSJT-X «***»
        return new Packed(bitsOf(new long[]{itu, n28a, n28b, ir, irpt, nexch, 3}, new int[]{1, 28, 28, 1, 3, 13, 3}), 3, 0);
    }

    // 4 — один нестандартний позивний і один хешований: «<WA9XYZ> PJ4/KA1ABC RR73»
    private Packed pack77_4(Words ws) {
        int nw = ws.n;
        if (nw != 2 && nw != 3) return null;
        String w1 = ws.w(1), w2 = ws.w(2);
        String call1 = w1.charAt(0) == '<' ? pad(w1.substring(1, Math.max(1, ws.t(1).length() - 1)), 13) : w1;
        String call2 = w2.charAt(0) == '<' ? pad(w2.substring(1, Math.max(1, ws.t(2).length() - 1)), 13) : w2;
        String[] b1 = new String[1], b2 = new String[1];
        boolean ok1 = chkcall(call1, b1), ok2 = chkcall(call2, b2);
        if (call1.equals(pad(b1[0], 13)) && call2.equals(pad(b2[0], 13)) && ok1 && ok2) return null;
        int icq = 0, iflip, n12;
        boolean i3set = false;
        if (ws.t(1).equals("CQ") || (ok1 && ok2)) {
            if (ws.t(1).equals("CQ") && ws.t(2).length() <= 4) return null;
            i3set = true;
            if (ws.t(1).equals("CQ")) icq = 1;
        }
        String c11;
        if (icq == 1) {
            iflip = 0;
            n12 = 0;
            c11 = adjustr(call2.substring(0, 11), 11);
            int[] h = saveHashCall(w2);
            if (h != null) n12 = h[1];
        } else if (w1.charAt(0) == '<') {
            iflip = 0;
            int[] h = saveHashCall(w1);
            if (h == null) return null;
            n12 = h[1];
            c11 = adjustr(call2.substring(0, 11), 11);
        } else if (w2.charAt(0) == '<') {
            iflip = 1;
            int[] h = saveHashCall(w2);
            if (h == null) return null;
            n12 = h[1];
            c11 = adjustr(call1.substring(0, 11), 11);
        } else return null; // у WSJT-X — невизначені c11/n12 (некоректне повідомлення)
        if (!i3set && icq == 0 && !(w1.charAt(0) == '<' || w2.charAt(0) == '<')) return null;
        long n58 = 0;
        for (int i = 0; i < 11; i++) {
            int j = C38.indexOf(c11.charAt(i));
            if (j < 0) return null; // у WSJT-X — сміття в бітах
            n58 = n58 * 38 + j;
        }
        int nrpt = 0;
        String t3 = ws.t(3);
        if (t3.equals("RRR")) nrpt = 1;
        if (t3.equals("RR73")) nrpt = 2;
        if (t3.equals("73")) nrpt = 3;
        if (icq == 1) { iflip = 0; nrpt = 0; }
        return new Packed(bitsOf(new long[]{n12, n58, iflip, nrpt, icq, 4}, new int[]{12, 58, 1, 2, 1, 3}), 4, i3set ? 0 : -1); // n3 як у WSJT-X (у бітах не передається)
    }

    // 5 — EU VHF Contest: «<PA3XYZ> <G4ABC/P> R 590003 IO91NP»
    private Packed pack77_5(Words ws) {
        int nw = ws.n;
        if (nw < 4 || nw > 5) return null;
        if (ws.w(1).charAt(0) != '<' || ws.w(2).charAt(0) != '<') return null;
        Integer nx = readInt(ws.w(nw - 1));
        if (nx == null || nx < 520001 || nx > 594095) return null;
        String g6 = ws.w(nw).substring(0, 6);
        if (!isGrid6(g6, false)) return null;
        saveHashCall(ws.w(1));
        int n12 = ihashcall(pad(inner(ws.w(1)), 13), 12);
        saveHashCall(ws.w(2));
        int n22 = ihashcall(pad(inner(ws.w(2)), 13), 22);
        int ir = ws.w(3).startsWith("R ") ? 1 : 0;
        int irpt = nx / 10000 - 52;
        int iserial = nx % 10000;
        if (iserial > 2047) iserial = 2047;
        int igrid6 = (g6.charAt(0) - 'A') * 18 * 10 * 10 * 24 * 24 + (g6.charAt(1) - 'A') * 10 * 10 * 24 * 24
                + (g6.charAt(2) - '0') * 10 * 24 * 24 + (g6.charAt(3) - '0') * 24 * 24 + (g6.charAt(4) - 'A') * 24 + (g6.charAt(5) - 'A');
        return new Packed(bitsOf(new long[]{n12, n22, ir, irpt, iserial, igrid6, 5}, new int[]{12, 22, 1, 3, 11, 25, 3}), 5, 0);
    }
}
