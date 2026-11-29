package ua.ft8ua.core.cat;

import ua.ft8ua.core.Bg;
import ua.ft8ua.core.Report;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 0.1.7: керування через Hamlib rigctld (TCP) — однаково на Windows, Linux, macOS і Android (правило 10, 29.11; було лише на ПК і лише 127.0.0.1).
 * Адреса — Опції → Трансивер → «Адреса rigctld» (типово 127.0.0.1:4532; телефон — rigctld на ПК чи Raspberry Pi у мережі).
 * Cat набору RIGCTLD пише команди Kenwood (FA, TX1, RX, MD2) — тут вони стають командами rigctld (f, F, T, M) по одній:
 * команда → відповідь, потім наступна. Модель, порт і швидкість трансивера задають у rigctld (-m, -r, -s).
 */
public final class Rigctl implements Cat.Link {
    public static final String HOST = "127.0.0.1";
    public static final int PORT = 4532;
    private static final Pattern ADDR = Pattern.compile("^\\s*([A-Za-z0-9.\\-]+|\\[[0-9A-Fa-f:]+\\])(?::(\\d{1,5}))?\\s*$");
    private final LinkedBlockingQueue<String> q = new LinkedBlockingQueue<String>();
    private final StringBuilder part = new StringBuilder();
    private volatile Socket sock;
    private volatile boolean closing;
    /** Помилка для лампи й Опцій; порожньо — на зв'язку. */
    public volatile String error = "";
    /** З'єднання обірвалось — сторожа CAT у ядрі перепідключає. */
    public volatile boolean lost;
    public volatile String state = "";

    /** «host:port» з Опцій → {хост, порт}; некоректне — null. */
    public static Object[] parse(String a) {
        Matcher m = ADDR.matcher(a == null ? "" : a);
        if (!m.find()) return null;
        int p = m.group(2) == null ? PORT : Integer.parseInt(m.group(2));
        if (p < 1 || p > 65535) return null;
        return new Object[]{m.group(1).replace("[", "").replace("]", ""), p};
    }

    /** Назва «порту» у списку: «rigctld 192.168.1.5:4532 — Hamlib». */
    public static String portName(String addr) {
        Object[] a = parse(addr);
        if (a == null) a = new Object[]{HOST, PORT};
        return "rigctld " + a[0] + ":" + a[1] + " — Hamlib";
    }

    /** «rigctld host:port — …» → {хост, порт}. */
    public static Object[] addr(String port) {
        Matcher m = Pattern.compile("^rigctld ([^\\s]+?):(\\d+)").matcher(port == null ? "" : port);
        return m.find() ? new Object[]{m.group(1), Integer.parseInt(m.group(2))} : new Object[]{HOST, PORT};
    }

    /** Чи слухає rigctld на адресі (≤ 0,3 с). */
    public static boolean listening(String addr) {
        Object[] a = parse(addr);
        if (a == null) return false;
        Socket s = new Socket();
        try { s.connect(new InetSocketAddress((String) a[0], (Integer) a[1]), 300); return true; }
        catch (Throwable e) { return false; }
        finally { try { s.close(); } catch (Throwable ignored) { } } // перевірка: сокет лише закриваємо
    }

    public boolean open(String port, final Cat c) {
        final Object[] a = addr(port);
        error = "";
        lost = false;
        try {
            final Socket s = new Socket();
            s.connect(new InetSocketAddress((String) a[0], (Integer) a[1]), 2000);
            s.setSoTimeout(10000); // rigctld з повільним трансивером і повторами відповідає за кілька секунд
            s.setTcpNoDelay(true);
            sock = s;
            Bg.start(new Runnable() { public void run() { loop(s, c); } }, "ft8ua-rigctld");
            state = "rigctld: з'єднано";
            return true;
        } catch (Throwable e) {
            error = "rigctld не відповідає на " + a[0] + ":" + a[1] + " — запустіть rigctld (Hamlib) з моделлю й портом трансивера і перевірте адресу (Опції → Трансивер)";
            return false;
        }
    }

    /** Команди Kenwood від Cat (можуть приходити частинами) → черга команд rigctld. */
    public void write(byte[] b) {
        synchronized (part) {
            part.append(new String(b, StandardCharsets.US_ASCII));
            int i;
            while ((i = part.indexOf(";")) >= 0) {
                String k = part.substring(0, i).trim();
                part.delete(0, i + 1);
                String r = cmd(k);
                if (r != null) q.offer(r);
            }
        }
    }
    public void setRts(boolean on) { } // rigctld: лінії порту — у самому rigctld (-p / -P)
    public void setDtr(boolean on) { }

    /** Kenwood → rigctld; null — не для rigctld. */
    public static String cmd(String k) {
        if (k.equals("FA")) return "f";
        if (k.matches("FA\\d{4,12}")) return "F " + Long.parseLong(k.substring(2));
        if (k.equals("TX1")) return "T 1";
        if (k.equals("RX")) return "T 0";
        if (k.equals("MD2")) return "M PKTUSB 0";
        return null;
    }

    private void loop(Socket s, Cat c) {
        try {
            BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.US_ASCII));
            OutputStream out = s.getOutputStream();
            while (!closing) {
                String k = q.poll(500, TimeUnit.MILLISECONDS);
                if (k == null) continue;
                out.write((k + "\n").getBytes(StandardCharsets.US_ASCII));
                out.flush();
                String r = in.readLine();
                if (r == null) break;
                reply(k, r.trim(), c, out, in);
            }
        } catch (Throwable e) {
            if (!closing) Report.ev("rigctld: " + e.getMessage());
        }
        if (!closing && s == sock) { lost = true; if (error.isEmpty()) error = "rigctld: з'єднання обірвалось"; }
    }

    private void reply(String k, String r, Cat c, OutputStream out, BufferedReader in) throws Exception {
        if (k.equals("f")) {
            if (r.matches("\\d{4,12}")) { c.onData(String.format(java.util.Locale.ROOT, "FA%011d;", Long.parseLong(r)).getBytes(StandardCharsets.US_ASCII)); ok(); }
            else err(k, r);
            return;
        }
        if (r.equals("RPRT 0")) { ok(); return; }
        if (k.startsWith("M PKTUSB")) { // режиму DATA немає — звичайний USB
            out.write("M USB 0\n".getBytes(StandardCharsets.US_ASCII)); out.flush();
            String r2 = in.readLine();
            if (r2 != null && r2.trim().equals("RPRT 0")) { ok(); return; }
        }
        err(k, r);
    }

    private void ok() { if (error.startsWith("rigctld")) error = ""; state = "rigctld: на зв'язку"; }

    private void err(String k, String r) {
        String m = k.startsWith("T ") ? "rigctld: трансивер не вмикає передачу командою — перевірте PTT у rigctld (-p, -P) або виберіть «Керування» VOX"
                : "rigctld: трансивер не відповідає (" + r + ") — перевірте модель, порт і швидкість у rigctld";
        if (!m.equals(error)) Report.ev(m + " [" + k + "]");
        error = m;
        state = m;
    }

    /** Стан для Опцій і лампи. */
    public String status() { return !error.isEmpty() ? error : state; }

    public void close() {
        Socket s = sock;
        if (s == null) return;
        q.clear();
        q.offer("T 0"); // спершу зняти передачу — через ту саму чергу (команда → відповідь)
        long end = System.currentTimeMillis() + 1000;
        while (!q.isEmpty() && System.currentTimeMillis() < end) try { Thread.sleep(20); } catch (InterruptedException e) { break; }
        try { Thread.sleep(150); } catch (InterruptedException ignored) { } // відповідь на «T 0»; перерване очікування — закриваємо одразу
        closing = true;
        sock = null;
        try { s.close(); } catch (Throwable ignored) { } // закриття сокета: помилка тут нічого не змінює
    }
}
