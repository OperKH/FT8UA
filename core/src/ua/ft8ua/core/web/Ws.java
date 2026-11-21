package ua.ft8ua.core.web;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;

/** Мінімальний WebSocket (RFC 6455): кадри, маскування, ping/pong. Для тунелю до ретранслятора UARO. */
public final class Ws {
    private Ws() { }

    public static final int TEXT = 1, BIN = 2, CLOSE = 8, PING = 9, PONG = 10;
    static final String GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11";
    static final SecureRandom RND = new SecureRandom();
    public static final int MAX_FRAME = 16 * 1024 * 1024;

    public static final class Frame {
        public final int op; public final byte[] data;
        Frame(int op, byte[] data) { this.op = op; this.data = data; }
    }

    public static String acceptKey(String key) {
        try {
            byte[] h = MessageDigest.getInstance("SHA-1").digest((key + GUID).getBytes(StandardCharsets.ISO_8859_1));
            return Base64.enc(h);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    public static String newKey() {
        byte[] b = new byte[16];
        RND.nextBytes(b);
        return Base64.enc(b);
    }

    /** Надіслати кадр; mask — клієнт завжди маскує (вимога RFC). */
    public static void send(OutputStream out, int op, byte[] data, boolean mask) throws IOException {
        int n = data.length;
        byte[] hdr = new byte[14];
        int p = 0;
        hdr[p++] = (byte) (0x80 | op);
        int m = mask ? 0x80 : 0;
        if (n < 126) hdr[p++] = (byte) (m | n);
        else if (n < 65536) { hdr[p++] = (byte) (m | 126); hdr[p++] = (byte) (n >> 8); hdr[p++] = (byte) n; }
        else { hdr[p++] = (byte) (m | 127); for (int i = 7; i >= 0; i--) hdr[p++] = (byte) (i >= 4 ? 0 : (n >>> (8 * i))); }
        byte[] key = null;
        if (mask) { key = new byte[4]; RND.nextBytes(key); System.arraycopy(key, 0, hdr, p, 4); p += 4; }
        synchronized (out) {
            out.write(hdr, 0, p);
            if (mask) {
                byte[] d = new byte[n];
                for (int i = 0; i < n; i++) d[i] = (byte) (data[i] ^ key[i & 3]);
                out.write(d);
            } else out.write(data);
            out.flush();
        }
    }

    /** Прочитати кадр (фрагменти зшиваються); null — кінець потоку. */
    public static Frame read(InputStream in) throws IOException {
        java.io.ByteArrayOutputStream acc = null;
        int firstOp = -1;
        while (true) {
            int b0 = in.read();
            if (b0 < 0) return null;
            int b1 = in.read();
            if (b1 < 0) return null;
            boolean fin = (b0 & 0x80) != 0;
            int op = b0 & 0x0F;
            boolean masked = (b1 & 0x80) != 0;
            long len = b1 & 0x7F;
            if (len == 126) len = ((in.read() & 0xFF) << 8) | (in.read() & 0xFF);
            else if (len == 127) { len = 0; for (int i = 0; i < 8; i++) len = (len << 8) | (in.read() & 0xFF); }
            if (len < 0 || len > MAX_FRAME) throw new IOException("frame too large");
            byte[] key = null;
            if (masked) { key = new byte[4]; Http.readFully(in, key); }
            byte[] d = new byte[(int) len];
            Http.readFully(in, d);
            if (masked) for (int i = 0; i < d.length; i++) d[i] ^= key[i & 3];
            if (op >= 8) return new Frame(op, d); // керувальні кадри — не фрагментуються
            if (op != 0) firstOp = op;
            if (fin && acc == null) return new Frame(op, d);
            if (acc == null) acc = new java.io.ByteArrayOutputStream();
            acc.write(d);
            if (acc.size() > MAX_FRAME) throw new IOException("message too large");
            if (fin) return new Frame(firstOp, acc.toByteArray());
        }
    }
}
