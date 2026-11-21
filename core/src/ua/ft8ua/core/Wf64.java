package ua.ft8ua.core;

/** Base64 рядка водоспаду (колишній App.Base64, K8) (байт + 130 як 1.0: клієнт віднімає 130). */
final class Wf64 {
    static final char[] A = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/".toCharArray();
    static String encode(byte[] d) {
        StringBuilder s = new StringBuilder((d.length + 2) / 3 * 4);
        for (int i = 0; i < d.length; i += 3) {
            int b0 = d[i] & 0xFF, b1 = i + 1 < d.length ? d[i + 1] & 0xFF : 0, b2 = i + 2 < d.length ? d[i + 2] & 0xFF : 0;
            s.append(A[b0 >> 2]).append(A[((b0 & 3) << 4) | (b1 >> 4)]);
            s.append(i + 1 < d.length ? A[((b1 & 15) << 2) | (b2 >> 6)] : '=');
            s.append(i + 2 < d.length ? A[b2 & 63] : '=');
        }
        return s.toString();
    }
}
