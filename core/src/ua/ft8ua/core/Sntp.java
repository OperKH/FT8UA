package ua.ft8ua.core;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;

/** Час з інтернету (SNTP, RFC 4330) без прав адміністратора: повертає поправку до годинника комп'ютера/телефона, мс. */
public final class Sntp {
    private Sntp() { }

    public static final String[] SERVERS = {"time.google.com", "pool.ntp.org", "time.cloudflare.com", "ua.pool.ntp.org"};

    /** Поправка (сервер − локальний), мс; Long.MIN_VALUE — не вдалося. Найкраща з кількох спроб (найменша затримка). */
    public static long offsetMs(int timeoutMs) {
        long best = Long.MIN_VALUE, bestRtt = Long.MAX_VALUE;
        for (String h : SERVERS) {
            for (int k = 0; k < 2; k++) {
                long[] r = query(h, timeoutMs);
                if (r != null && r[1] < bestRtt) { bestRtt = r[1]; best = r[0]; }
            }
            if (bestRtt < 150) break;
        }
        return best;
    }

    /** [поправка, затримка туди-назад] або null. */
    static long[] query(String host, int timeoutMs) {
        DatagramSocket s = null;
        try {
            s = new DatagramSocket();
            s.setSoTimeout(timeoutMs);
            byte[] b = new byte[48];
            b[0] = 0x1B; // LI 0, версія 3, клієнт
            long t1 = System.currentTimeMillis();
            put(b, 40, t1);
            InetAddress a = InetAddress.getByName(host);
            s.send(new DatagramPacket(b, b.length, a, 123));
            DatagramPacket p = new DatagramPacket(new byte[48], 48);
            s.receive(p);
            long t4 = System.currentTimeMillis();
            byte[] r = p.getData();
            return parse(b, r, p.getLength(), t1, t4, timeoutMs);
        } catch (Exception e) {
            return null;
        } finally {
            if (s != null) s.close();
        }
    }

    /** Д8: найбільша поправка, якій віримо (годинник ПК/телефона помиляється на години — не на дні). */
    static final long MAX_OFFSET_MS = 24L * 3600 * 1000;

    /** Розбір відповіді: [поправка, затримка] або null, якщо відповідь непридатна (Д8: довжина, LI = 3, stratum 0/16+, нульовий час, чужа відповідь, межі). */
    static long[] parse(byte[] req, byte[] r, int len, long t1, long t4, long timeoutMs) {
        if (r == null || len < 48) return null;
        if ((r[0] & 7) != 4 && (r[0] & 7) != 5) return null;
        if (((r[0] >> 6) & 3) == 3) return null; // LI = 3 — годинник сервера не синхронізовано
        int stratum = r[1] & 0xFF;
        if (stratum == 0 || stratum >= 16) return null; // 0 — «kiss of death», 16 — не синхронізовано
        for (int i = 0; i < 8; i++) if (r[24 + i] != req[40 + i]) return null; // відповідь не на наш запит
        boolean zero = true;
        for (int i = 40; i < 48; i++) if (r[i] != 0) { zero = false; break; }
        if (zero) return null;
        long t2 = get(r, 32), t3 = get(r, 40);
        long off = ((t2 - t1) + (t3 - t4)) / 2, rtt = (t4 - t1) - (t3 - t2);
        if (rtt < -10 || rtt > Math.max(timeoutMs, 1) || Math.abs(off) > MAX_OFFSET_MS) return null;
        return new long[]{off, rtt};
    }

    static final long EPOCH = 2208988800L; // 1900 → 1970, с

    static long get(byte[] b, int o) {
        long sec = 0, fr = 0;
        for (int i = 0; i < 4; i++) sec = (sec << 8) | (b[o + i] & 0xFF);
        for (int i = 4; i < 8; i++) fr = (fr << 8) | (b[o + i] & 0xFF);
        return (sec - EPOCH) * 1000 + fr * 1000 / 0x100000000L;
    }

    static void put(byte[] b, int o, long ms) {
        long sec = ms / 1000 + EPOCH, fr = (ms % 1000) * 0x100000000L / 1000;
        for (int i = 3; i >= 0; i--) { b[o + i] = (byte) sec; sec >>= 8; }
        for (int i = 7; i >= 4; i--) { b[o + i] = (byte) fr; fr >>= 8; }
    }
}
