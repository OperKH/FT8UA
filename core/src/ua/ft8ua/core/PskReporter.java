package ua.ft8ua.core;


import java.io.ByteArrayOutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;

/**
 * Надсилання прийнятих станцій на PSK Reporter (протокол IPFIX по UDP, report.pskreporter.info:4739).
 * Пакети раз на 5 хвилин, кожен позивний — не частіше разу на 5 хвилин на діапазоні,
 * шаблони — у перших трьох пакетах і далі раз на годину (вимоги pskreporter.info/pskdev.html).
 */
public final class PskReporter {
    private static final String HOST = "report.pskreporter.info";
    private static final int PORT = 4739;
    private static final long PERIOD = 5 * 60 * 1000L;
    private static final int MAX_PACKET = 1400;

    private static final class Spot {
        String call, grid;
        long freq;
        int snr;
        long time;
        String mode = "FT8";
    }

    private static final ArrayList<Spot> queue = new ArrayList<Spot>();
    private static final Map<String, Long> lastSeen = new HashMap<String, Long>();
    private static final int domain = (int) (Math.random() * Integer.MAX_VALUE);
    private static int seq = 0, packets = 0;
    private static long lastTemplates = 0, lastSend = 0;
    private static boolean sending = false;

    private PskReporter() {
    }

    // 24.11 (тестер): на порожньому вході шум раз на кілька годин дає «позивний» на −22 дБ — слабкий спот лише з другого разу за 15 хв.
    static final int WEAK_SNR = -18;
    private static final Map<String, Long> weakSeen = new HashMap<String, Long>();

    static boolean heardTwice(String key, long slotMs) {
        if (weakSeen.size() > 5000) weakSeen.clear();
        Long p = weakSeen.put(key, slotMs);
        return p != null && p != slotMs && slotMs - p <= 15 * 60000L;
    }

    static boolean validCall(String c) {
        if (c == null) return false;
        c = c.trim();
        if (c.length() < 3 || c.length() > 13 || c.contains("<") || c.contains("...")) return false;
        boolean digit = false, letter = false;
        for (int i = 0; i < c.length(); i++) {
            char ch = c.charAt(i);
            if (ch >= '0' && ch <= '9') digit = true;
            else if (ch >= 'A' && ch <= 'Z') letter = true;
            else if (ch != '/') return false;
        }
        return digit && letter;
    }

    static boolean validGrid(String g) {
        return g != null && g.matches("[A-R]{2}[0-9]{2}([a-xA-X]{2})?") && !g.equalsIgnoreCase("RR73");
    }

    /** 9.11: нова сесія (інший позивний) — споти, зібрані від імені попереднього, не надсилаємо. */
    static void clearQueue() {
        synchronized (queue) { queue.clear(); }
        synchronized (lastSeen) { lastSeen.clear(); }
    }

    /** Мій позивний і локатор (від імені кого шлемо). */
    static volatile String myCall = "", myGrid = "";

    /** Після повного проходу розшифровки (1.0: хук після декодування). slotMs — початок циклу, mode — FT8/FT4. */
    public static void add(java.util.List<Rx> msgs, long slotMs, String mode, String me, String grid) {
        if (msgs == null || me == null) return;
        try {
            me = me.trim().toUpperCase();
            if (!validCall(me)) return;
            if (!me.equals(myCall)) clearQueue(); // інший позивний — нова сесія
            myCall = me;
            myGrid = grid == null ? "" : grid.trim().toUpperCase();
            long now = System.currentTimeMillis();
            synchronized (queue) {
                for (int i = 0; i < msgs.size(); i++) {
                    Rx m = msgs.get(i);
                    if (m == null || m.band <= 0) continue;
                    String call = m.from == null ? null : m.from.trim().toUpperCase();
                    if (!validCall(call) || call.equalsIgnoreCase(me)) continue;
                    if (m.text.contains("<" + call + ">")) continue; // хеш (В3: Rx знімає дужки) — як раніше, не спотимо
                    if ((m.weak || m.snr <= WEAK_SNR) && !heardTwice(call + "|" + (m.band / 100000), slotMs > 0 ? slotMs : now)) continue;
                    long freq = m.band + Math.round(m.freqHz);
                    String key = call + "|" + (m.band / 100000);
                    Long last = lastSeen.get(key);
                    if (last != null && now - last < PERIOD) continue;
                    lastSeen.put(key, now);
                    Spot s = new Spot();
                    s.call = call;
                    s.freq = freq;
                    s.snr = Math.max(-128, Math.min(127, m.snr));
                    s.mode = mode;
                    String g = m.grid() == null ? "" : m.grid().trim();
                    s.grid = validGrid(g) ? g.toUpperCase() : "";
                    s.time = slotMs > 0 ? slotMs / 1000 : now / 1000;
                    queue.add(s);
                }
                if (lastSeen.size() > 5000) lastSeen.clear();
                if (queue.size() > 2000) queue.subList(0, queue.size() - 2000).clear();
                if (now - lastSend >= PERIOD && !queue.isEmpty() && !sending) {
                    lastSend = now;
                    sending = true;
                    final ArrayList<Spot> batch = new ArrayList<Spot>(queue);
                    queue.clear();
                    Bg.start(new Runnable() {
                        public void run() {
                            try {
                                send(batch);
                                Report.ev("PSK Reporter: надіслано " + batch.size() + " спотів");
                            } catch (Throwable e) {
                                Report.ev("PSK Reporter: " + e);
                            } finally {
                                synchronized (queue) { sending = false; }
                            }
                        }
                    }, "ft8ua-pskreporter");
                }
            }
        } catch (Throwable e) {
            Report.ev("PSK Reporter add: " + e);
        }
    }

    // ------------------------------------------------------------ IPFIX

    private static void u16(ByteArrayOutputStream o, int v) {
        o.write((v >> 8) & 0xFF);
        o.write(v & 0xFF);
    }

    private static void u32(ByteArrayOutputStream o, long v) {
        o.write((int) ((v >> 24) & 0xFF));
        o.write((int) ((v >> 16) & 0xFF));
        o.write((int) ((v >> 8) & 0xFF));
        o.write((int) (v & 0xFF));
    }

    private static void str(ByteArrayOutputStream o, String s) {
        byte[] b;
        try {
            b = (s == null ? "" : s).getBytes("UTF-8");
        } catch (Exception e) {
            b = new byte[0];
        }
        int n = Math.min(254, b.length);
        o.write(n);
        o.write(b, 0, n);
    }

    private static void pad(ByteArrayOutputStream o) {
        while (o.size() % 4 != 0) o.write(0);
    }

    private static void field(ByteArrayOutputStream o, int id, int len) {
        u16(o, 0x8000 | id);
        u16(o, len);
        u32(o, 30351);
    }

    private static byte[] templates() {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        // приймач: options template set
        u16(o, 3); u16(o, 0x24); u16(o, 0x9992); u16(o, 3); u16(o, 0);
        field(o, 2, 0xFFFF);  // receiverCallsign
        field(o, 4, 0xFFFF);  // receiverLocator
        field(o, 8, 0xFFFF);  // decodingSoftware
        u16(o, 0);
        // відправник: template set
        u16(o, 2); u16(o, 0x3C); u16(o, 0x9993); u16(o, 7);
        field(o, 1, 0xFFFF);  // senderCallsign
        field(o, 5, 4);       // frequency
        field(o, 6, 1);       // sNR
        field(o, 10, 0xFFFF); // mode
        field(o, 3, 0xFFFF);  // senderLocator
        field(o, 11, 1);      // informationSource
        u16(o, 150); u16(o, 4); // flowStartSeconds
        return o.toByteArray();
    }

    private static byte[] set(int id, byte[] records) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        int len = 4 + records.length;
        int padded = (len + 3) / 4 * 4;
        u16(o, id);
        u16(o, padded);
        o.write(records, 0, records.length);
        while (o.size() < padded) o.write(0);
        return o.toByteArray();
    }

    private static byte[] receiver() {
        ByteArrayOutputStream r = new ByteArrayOutputStream();
        str(r, myCall);
        str(r, myGrid);
        str(r, "FT8UA " + App.VERSION);
        return set(0x9992, r.toByteArray());
    }

    private static byte[] record(Spot s) {
        ByteArrayOutputStream r = new ByteArrayOutputStream();
        str(r, s.call);
        u32(r, s.freq);
        r.write(s.snr & 0xFF);
        str(r, s.mode);
        str(r, s.grid);
        r.write(1); // informationSource: автоматично
        u32(r, s.time);
        return r.toByteArray();
    }

    private static void send(ArrayList<Spot> batch) throws Exception {
        InetAddress addr = InetAddress.getByName(HOST);
        DatagramSocket sock = new DatagramSocket();
        try {
            int i = 0;
            while (i < batch.size()) {
                long now = System.currentTimeMillis();
                boolean withTpl = packets < 3 || now - lastTemplates > 3600 * 1000L;
                byte[] tpl = withTpl ? templates() : new byte[0];
                byte[] rcv = receiver();
                ByteArrayOutputStream recs = new ByteArrayOutputStream();
                int room = MAX_PACKET - 16 - tpl.length - rcv.length - 8;
                while (i < batch.size()) {
                    byte[] one = record(batch.get(i));
                    if (recs.size() + one.length > room && recs.size() > 0) break;
                    recs.write(one, 0, one.length);
                    i++;
                }
                byte[] snd = set(0x9993, recs.toByteArray());
                ByteArrayOutputStream p = new ByteArrayOutputStream();
                int total = 16 + tpl.length + rcv.length + snd.length;
                u16(p, 0x000A);
                u16(p, total);
                u32(p, now / 1000);
                u32(p, seq++);
                u32(p, domain);
                p.write(tpl, 0, tpl.length);
                p.write(rcv, 0, rcv.length);
                p.write(snd, 0, snd.length);
                byte[] data = p.toByteArray();
                sock.send(new DatagramPacket(data, data.length, addr, PORT));
                packets++;
                if (withTpl) lastTemplates = now;
            }
        } finally {
            sock.close();
        }
    }
}
