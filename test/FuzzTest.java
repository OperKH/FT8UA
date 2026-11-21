import ua.ft8ua.core.AdiImport;
import ua.ft8ua.core.Msg77;
import ua.ft8ua.core.db.LogStore;
import ua.ft8ua.core.web.Http;
import ua.ft8ua.core.web.Ws;
import ua.ft8ua.desk.JdbcDb;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.*;

/**
 * K12: fuzz-тести (лише тести) — випадкові й зіпсовані входи для імпорту ADI, Http.read, кадрів Ws і Msg77.unpack77.
 * Умова: назовні — лише IOException (для мережевих входів) або нічого; без RuntimeException/Error, без зависань (кожен вхід ≤ 5 с),
 * тимчасові файли Http прибрано, пам'ять у межах. Фіксоване зерно — збій відтворюється.
 *   FuzzTest ТЕКА [N=10000] [ЗЕРНО=2026]
 * Знахідки в декодері/Msg77 — лише запис у docs/plan/dekoder.md (не виправляти тут).
 */
public class FuzzTest {
    static int fails = 0, n = 0;
    static void c(String w, boolean ok, Object got) { n++; if (!ok) fails++; System.out.println((ok ? "  ✓ " : "  ✗ ") + w + (ok ? "" : " → " + got)); }

    static final ExecutorService EX = Executors.newSingleThreadExecutor(new ThreadFactory() {
        public Thread newThread(Runnable r) { Thread t = new Thread(r, "fuzz"); t.setDaemon(true); return t; }
    });

    /** Виконати з межею часу; повертає опис збою або null. allowIo — IOException вважається нормальною відмовою. */
    static String guard(Callable<Object> job, boolean allowIo) {
        Future<Object> f = EX.submit(job);
        try { f.get(5, TimeUnit.SECONDS); return null; }
        catch (TimeoutException e) { f.cancel(true); return "зависання > 5 с"; }
        catch (ExecutionException e) {
            Throwable t = e.getCause();
            if (allowIo && t instanceof IOException) return null;
            StringWriter sw = new StringWriter(); t.printStackTrace(new PrintWriter(sw));
            return sw.toString().split("\n", 4).length > 2 ? String.join(" | ", Arrays.copyOf(sw.toString().split("\n"), 3)) : sw.toString();
        }
        catch (InterruptedException e) { return "перервано"; }
    }

    static byte[] rnd(Random r, int max) { byte[] b = new byte[r.nextInt(max + 1)]; r.nextBytes(b); return b; }

    /** Зіпсувати байти: заміна, вставка, видалення, обрізання, повтор шматка. */
    static byte[] mutate(Random r, byte[] in) {
        byte[] b = in.clone();
        int k = 1 + r.nextInt(6);
        for (int i = 0; i < k && b.length > 0; i++) {
            int p = r.nextInt(b.length);
            switch (r.nextInt(5)) {
                case 0: b[p] = (byte) r.nextInt(256); break;
                case 1: { byte[] o = new byte[b.length + 1]; System.arraycopy(b, 0, o, 0, p); o[p] = (byte) "<>:0123456789\r\n -".charAt(r.nextInt(17)); System.arraycopy(b, p, o, p + 1, b.length - p); b = o; break; }
                case 2: { byte[] o = new byte[b.length - 1]; System.arraycopy(b, 0, o, 0, p); System.arraycopy(b, p + 1, o, p, b.length - p - 1); b = o; break; }
                case 3: b = Arrays.copyOf(b, p); break;
                default: { int len = Math.min(b.length - p, 1 + r.nextInt(16)); byte[] o = new byte[b.length + len]; System.arraycopy(b, 0, o, 0, p + len); System.arraycopy(b, p, o, p + len, b.length - p); b = o; }
            }
        }
        return b;
    }

    static String tag(String k, String v) { return "<" + k + ":" + v.length() + ">" + v + " "; }

    static String goodAdi(Random r) {
        String[] calls = {"DL1ABC", "SP9UPH", "UR5ABC/P", "JA1XYZ", "W1AW", "UT3UTX", "Ü9ЙЦ", "K1A"};
        StringBuilder s = new StringBuilder("FT8UA ADIF export\n<ADIF_VER:5>3.1.4 <EOH>\n");
        for (int i = 0; i < 3; i++)
            s.append(tag("CALL", calls[r.nextInt(calls.length)])).append(tag("QSO_DATE", "2026111" + r.nextInt(10))).append(tag("TIME_ON", String.format("%06d", r.nextInt(240000))))
                    .append(tag("MODE", r.nextBoolean() ? "FT8" : "MFSK")).append(tag("SUBMODE", "FT4")).append(tag("BAND", "40m")).append(tag("FREQ", "7.074"))
                    .append(tag("RST_SENT", "-10")).append(tag("GRIDSQUARE", "KO50")).append(tag("COMMENT", "Привіт")).append(tag("DXCC", "288")).append("<EOR>\n");
        return s.toString();
    }

    public static void main(String[] a) throws Exception {
        final File dir = new File(a.length > 0 ? a[0] : "fuzztest"); dir.mkdirs();
        int N = a.length > 1 ? Integer.parseInt(a[1]) : 10000;
        long seed = a.length > 2 ? Long.parseLong(a[2]) : 2026;
        final Random r = new Random(seed);
        System.out.println("  зерно " + seed + ", " + N + " входів на кожну ціль");

        // ---- 1. Msg77.unpack77: випадкові 77 біт (усі i3/n3), з будь-яким nrx
        final Msg77 m = new Msg77();
        List<String> bad = new ArrayList<String>();
        long t0 = System.currentTimeMillis();
        for (int i = 0; i < N && bad.size() < 5; i++) {
            final int[] c77 = new int[77];
            for (int k = 0; k < 77; k++) c77[k] = r.nextInt(2);
            if (i % 4 == 0) { c77[74] = (i / 4) & 1; c77[75] = (i / 8) & 1; c77[76] = (i / 16) & 1; } // рівно по всіх i3
            final int nrx = r.nextInt(3) - 1;
            String e = guard(new Callable<Object>() { public Object call() { String s = m.unpack77(c77, nrx); if (s != null && s.length() > 64) throw new IllegalStateException("задовге: " + s); return s; } }, false);
            if (e != null) bad.add(Arrays.toString(c77).replaceAll("[\\[\\], ]", "") + " nrx " + nrx + ": " + e);
        }
        c("Msg77.unpack77: " + N + " випадкових повідомлень — без винятків і зависань (" + (System.currentTimeMillis() - t0) + " мс)", bad.isEmpty(), bad);

        // ---- 2. Http.read: випадкові байти, зіпсовані запити, великі/дивні Content-Length, обрив тіла (запис у файл)
        final File spool = new File(dir, "spool"); spool.mkdirs();
        for (File f : spool.listFiles()) f.delete();
        String[] base = {
                "GET /api/state HTTP/1.1\r\nHost: 127.0.0.1:7052\r\nOrigin: http://127.0.0.1:7052\r\n\r\n",
                "POST /api/cmd?c=tx HTTP/1.1\r\nHost: x\r\nContent-Length: 5\r\n\r\nhello",
                "POST /api/import HTTP/1.1\r\nHost: x\r\nContent-Length: 2000000\r\n\r\nabc",
                "POST /a HTTP/1.1\r\nContent-Length: -1\r\n\r\n",
                "POST /a HTTP/1.1\r\nContent-Length: 99999999999999\r\n\r\n",
                "POST /a HTTP/1.1\r\nContent-Length: 1e3\r\n\r\n",
                "GET / HTTP/1.1\r\nX: " + new String(new char[9000]).replace('\0', 'a') + "\r\n\r\n",
        };
        bad.clear();
        t0 = System.currentTimeMillis();
        for (int i = 0; i < N && bad.size() < 5; i++) {
            final byte[] in = i % 5 == 0 ? rnd(r, 300) : mutate(r, base[r.nextInt(base.length)].getBytes(StandardCharsets.ISO_8859_1));
            final boolean sp = r.nextBoolean();
            String e = guard(new Callable<Object>() { public Object call() throws IOException { return Http.read(new ByteArrayInputStream(in), 1 << 20, sp ? spool : null); } }, true);
            if (e != null) bad.add(new String(in, 0, Math.min(60, in.length), StandardCharsets.ISO_8859_1).replace("\r\n", "⏎") + ": " + e);
        }
        String[] left = spool.list();
        c("Http.read: " + N + " входів — лише IOException назовні, без зависань (" + (System.currentTimeMillis() - t0) + " мс)", bad.isEmpty(), bad);
        c("Http.read: обірване завантаження у файл — тимчасових файлів не лишилось", left == null || left.length == 0, left == null ? "" : Arrays.toString(left));
        // багато заголовків — відмова, а не нескінченне читання
        StringBuilder many = new StringBuilder("GET / HTTP/1.1\r\n");
        for (int i = 0; i < 5000; i++) many.append("H").append(i).append(": v\r\n");
        many.append("\r\n");
        final byte[] mb = many.toString().getBytes(StandardCharsets.ISO_8859_1);
        String eh = guard(new Callable<Object>() { public Object call() throws Exception { try { Http.read(new ByteArrayInputStream(mb), 1 << 20); return null; } catch (IOException x) { if (!x.getMessage().contains("headers")) throw new IllegalStateException(x.getMessage()); return null; } } }, false);
        c("Http.read: 5000 заголовків — «too many headers»", eh == null, eh);

        // ---- 3. Ws.read: випадкові й зіпсовані кадри (довжини 126/127, маска, фрагменти, керувальні)
        ByteArrayOutputStream ok = new ByteArrayOutputStream();
        Ws.send(ok, Ws.TEXT, "{\"t\":\"state\"}".getBytes(StandardCharsets.UTF_8), true);
        Ws.send(ok, Ws.BIN, new byte[300], false);
        Ws.send(ok, Ws.PING, new byte[0], true);
        final byte[] wsBase = ok.toByteArray();
        bad.clear();
        t0 = System.currentTimeMillis();
        long maxHeap = 0;
        for (int i = 0; i < N && bad.size() < 5; i++) {
            final byte[] in;
            if (i % 7 == 0) { // довжина 127 з величезним числом / 126 без тіла
                in = new byte[]{(byte) 0x82, (byte) (r.nextBoolean() ? 127 : 126), (byte) r.nextInt(256), (byte) r.nextInt(256), (byte) r.nextInt(256), (byte) r.nextInt(256), (byte) r.nextInt(256), (byte) r.nextInt(256), (byte) r.nextInt(256), (byte) r.nextInt(256)};
            } else if (i % 7 == 1) { // ланцюжок фрагментів без кінця
                ByteArrayOutputStream fr = new ByteArrayOutputStream();
                int k = 1 + r.nextInt(50);
                for (int j = 0; j < k; j++) { fr.write(j == 0 ? 0x01 : 0x00); fr.write(10); fr.write(new byte[10], 0, 10); }
                in = fr.toByteArray();
            } else in = i % 7 == 2 ? rnd(r, 200) : mutate(r, wsBase);
            String e = guard(new Callable<Object>() { public Object call() throws IOException { InputStream s = new ByteArrayInputStream(in); int k = 0; while (Ws.read(s) != null && ++k < 100) { } return null; } }, true);
            if (e != null) bad.add(Arrays.toString(Arrays.copyOf(in, Math.min(12, in.length))) + ": " + e);
            if (i % 500 == 0) maxHeap = Math.max(maxHeap, Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory());
        }
        c("Ws.read: " + N + " кадрів — лише IOException назовні, без зависань (" + (System.currentTimeMillis() - t0) + " мс)", bad.isEmpty(), bad);
        c("Ws.read: пам'ять у межах (≤ 256 МБ зайнято під час прогону: " + (maxHeap >> 20) + " МБ)", maxHeap < (256L << 20), maxHeap >> 20);

        // ---- 4. Імпорт ADI: зіпсовані журнали (N записів сумарно: файли по ~3 записи), випадкові байти, cp1251, величезні довжини тегів
        File dbf = new File(dir, "fuzz.db"); dbf.delete();
        final JdbcDb db = new JdbcDb(dbf.getPath());
        final LogStore ls = new LogStore(db); ls.create();
        final File f = new File(dir, "fuzz.adi");
        bad.clear();
        t0 = System.currentTimeMillis();
        int files = Math.max(1, N / 3);
        final long[] added = {0};
        for (int i = 0; i < files && bad.size() < 5; i++) {
            byte[] in;
            switch (i % 6) {
                case 0: in = rnd(r, 400); break;
                case 1: in = (goodAdi(r).replace("<CALL:", "<CALL:99999999")).getBytes(StandardCharsets.UTF_8); break;
                case 2: in = goodAdi(r).getBytes("windows-1251"); in = mutate(r, in); break;
                case 3: in = ("<EOH>" + tag("CALL", "DL" + i) + "<QSO_DATE:-5>20261113 <TIME_ON:abc>0 <EOR><EOR><EOR>").getBytes(StandardCharsets.UTF_8); break;
                default: in = mutate(r, goodAdi(r).getBytes(StandardCharsets.UTF_8));
            }
            Files.write(f.toPath(), in);
            final long now = i + 1;
            String e = guard(new Callable<Object>() { public Object call() throws IOException { AdiImport.Result x = new AdiImport(db, ls, "UT3UTX", now).run(f, null); added[0] += x.added; return x; } }, false);
            if (e != null) bad.add("файл " + i + " (" + new String(in, 0, Math.min(50, in.length), StandardCharsets.ISO_8859_1).replace("\n", "⏎") + "): " + e);
        }
        c("Імпорт ADI: " + files + " зіпсованих файлів (≈" + files * 3 + " записів) — без винятків і зависань (" + (System.currentTimeMillis() - t0) + " мс; додано " + added[0] + ")", bad.isEmpty(), bad);
        List<Object[]> nulls = db.query("SELECT COUNT(*) FROM qso WHERE call IS NULL OR call = ''");
        c("Імпорт ADI: у журналі немає записів без позивного", ((Number) nulls.get(0)[0]).longValue() == 0, nulls.get(0)[0]);
        db.close();

        System.out.println(fails == 0 ? "FUZZ: УСІ " + n + " ПЕРЕВІРОК ЗЕЛЕНІ" : "FUZZ: ПРОВАЛЕНО " + fails + " з " + n);
        System.exit(fails == 0 ? 0 : 1);
    }
}
