package ua.ft8ua.core.web;

/** Base64 без залежностей (java.util.Base64 немає на старих Android). */
public final class Base64 {
    private Base64() { }

    private static final char[] A = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/".toCharArray();

    public static String enc(byte[] b) {
        StringBuilder s = new StringBuilder((b.length + 2) / 3 * 4);
        for (int i = 0; i < b.length; i += 3) {
            int v = (b[i] & 0xFF) << 16 | (i + 1 < b.length ? (b[i + 1] & 0xFF) << 8 : 0) | (i + 2 < b.length ? b[i + 2] & 0xFF : 0);
            s.append(A[v >> 18 & 63]).append(A[v >> 12 & 63]);
            s.append(i + 1 < b.length ? A[v >> 6 & 63] : '=');
            s.append(i + 2 < b.length ? A[v & 63] : '=');
        }
        return s.toString();
    }

    public static byte[] dec(String s) {
        int[] m = new int[128];
        java.util.Arrays.fill(m, -1);
        for (int i = 0; i < A.length; i++) m[A[i]] = i;
        java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
        int buf = 0, bits = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '=' || c >= 128 || m[c] < 0) continue;
            buf = buf << 6 | m[c];
            bits += 6;
            if (bits >= 8) { bits -= 8; o.write(buf >> bits & 0xFF); }
        }
        return o.toByteArray();
    }
}
