package ua.ft8ua.core.web;

import java.io.*;
import java.nio.charset.StandardCharsets;

/** Перший файл із тіла multipart/form-data — потоком (файл журналу на сотні МБ не тримається в пам'яті). */
public final class Multipart {
    private Multipart() { }

    public static String boundary(String contentType) {
        if (contentType == null) return null;
        int i = contentType.indexOf("boundary=");
        if (i < 0) return null;
        String b = contentType.substring(i + 9).trim();
        if (b.startsWith("\"")) { int e = b.indexOf('"', 1); if (e < 0) return null; b = b.substring(1, e); } // без закривальної лапки — не падати
        int sc = b.indexOf(';');
        if (sc >= 0) b = b.substring(0, sc);
        return b.isEmpty() ? null : b;
    }

    /** Скопіювати вміст першої частини з файлом у out; повертає кількість байтів або −1. */
    public static long firstFile(InputStream in0, String boundary, OutputStream out) throws IOException {
        InputStream in = new BufferedInputStream(in0, 1 << 16);
        byte[] delim = ("\r\n--" + boundary).getBytes(StandardCharsets.ISO_8859_1);
        // заголовки частини: до першого порожнього рядка після межі
        String line;
        boolean inPart = false;
        while ((line = readLine(in)) != null) {
            if (!inPart) { if (line.startsWith("--" + boundary) && !line.startsWith("--" + boundary + "--")) inPart = true; continue; } // кінцева межа — не початок частини
            if (line.isEmpty()) break;
        }
        if (line == null) return -1;
        // тіло до «\r\n--межа» (пошук зі зсувом, як у потоковому KMP-спрощенні)
        long n = 0;
        int k = delim.length;
        byte[] ring = new byte[k];
        int head = 0, filled = 0;
        OutputStream o = new BufferedOutputStream(out, 1 << 16);
        int c;
        while ((c = in.read()) >= 0) {
            if (filled == k) { o.write(ring[head]); n++; } else filled++;
            ring[head] = (byte) c;
            head = (head + 1) % k;
            if (filled == k && (byte) c == delim[k - 1]) {
                boolean eq = true;
                for (int i = 0; i < k && eq; i++) if (ring[(head + i) % k] != delim[i]) eq = false;
                if (eq) { o.flush(); return n; }
            }
        }
        o.flush();
        return -1; // тіло обірвалось до межі — обрізаний файл не імпортувати як повний
    }

    static String readLine(InputStream in) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        int c;
        while ((c = in.read()) >= 0) {
            if (c == '\n') break;
            if (c != '\r') b.write(c);
            if (b.size() > 8192) break;
        }
        if (c < 0 && b.size() == 0) return null;
        return new String(b.toByteArray(), StandardCharsets.UTF_8);
    }
}
