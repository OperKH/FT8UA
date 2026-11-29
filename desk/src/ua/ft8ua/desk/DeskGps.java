package ua.ft8ua.desk;

import com.fazecast.jSerialComm.SerialPort;
import java.nio.charset.StandardCharsets;
import java.util.Calendar;
import java.util.TimeZone;

/**
 * 29.11 (правило 10): GPS на ПК — USB-приймач (рядки NMEA з послідовного порту, 4800 або 9600 бод), як GPS телефона:
 * «Час по GPS» і «локатор за геолокацією». Порт — Опції → Станція → «GPS-приймач».
 * Беремо $..RMC зі статусом A: дата, час UTC (відлік рядка — початок секунди; рядок приходить через ~0,1–0,5 с — точність FT8 ±1 с вистачає),
 * широта й довгота. Поки приймач не бачить супутників (статус V) — чекаємо до 60 с.
 */
final class DeskGps {
    private DeskGps() { }

    /** Результат: {поправка мс, широта, довгота} або помилка. */
    interface Fix { void done(long ofs, double lat, double lon, String err); }

    static void read(final String port, final Fix f) {
        Thread t = new Thread(new Runnable() { public void run() { go(port, f); } }, "ft8ua-gps");
        t.setDaemon(true);
        t.start();
    }

    private static void go(String port, Fix f) {
        if (port == null || port.isEmpty()) { f.done(0, 0, 0, "GPS-приймач не вибрано (Опції → Станція → GPS-приймач)"); return; }
        String sys = port.split(" — ")[0].trim();
        SerialPort p = null;
        for (SerialPort x : SerialPort.getCommPorts()) if (x.getSystemPortName().equalsIgnoreCase(sys)) p = x;
        if (p == null && sys.startsWith("/dev/")) p = SerialPort.getCommPort(sys);
        if (p == null) { f.done(0, 0, 0, "GPS-приймач " + sys + " не знайдено — підключіть його"); return; }
        boolean sawNmea = false;
        for (int baud : new int[]{9600, 4800}) {
            p.setComPortParameters(baud, 8, SerialPort.ONE_STOP_BIT, SerialPort.NO_PARITY);
            p.setComPortTimeouts(SerialPort.TIMEOUT_READ_SEMI_BLOCKING, 1000, 0);
            if (!p.openPort()) { f.done(0, 0, 0, "Порт GPS " + sys + " зайнятий іншою програмою"); return; }
            try {
                long end = System.currentTimeMillis() + (sawNmea ? 60000 : 4000);
                StringBuilder line = new StringBuilder();
                byte[] b = new byte[256];
                while (System.currentTimeMillis() < end) {
                    int n = p.readBytes(b, b.length);
                    long now = System.currentTimeMillis();
                    for (int i = 0; i < n; i++) {
                        char c = (char) (b[i] & 0xFF);
                        if (c == '\n') {
                            String s = line.toString().trim();
                            line.setLength(0);
                            if (s.startsWith("$") && s.length() > 6) { if (!sawNmea) end = now + 60000; sawNmea = true; }
                            double[] r = rmc(s);
                            if (r != null) { f.done((long) r[0] - now, r[1], r[2], null); return; }
                        } else if (line.length() < 200) line.append(c);
                    }
                }
            } finally { p.closePort(); }
            if (sawNmea) break;
        }
        f.done(0, 0, 0, sawNmea ? "GPS-приймач не бачить супутників (60 с) — поставте його ближче до вікна" : "з порту " + sys + " не йдуть дані NMEA — це GPS-приймач?");
    }

    /** $GPRMC/$GNRMC зі статусом A і правильною сумою → {час UTC мс, широта, довгота}; інакше null. */
    static double[] rmc(String s) {
        if (!s.matches("^\\$..RMC,.*")) return null;
        int star = s.lastIndexOf('*');
        if (star > 0 && star + 3 <= s.length()) {
            int sum = 0;
            for (int i = 1; i < star; i++) sum ^= s.charAt(i);
            try { if (Integer.parseInt(s.substring(star + 1, star + 3), 16) != sum) return null; } catch (NumberFormatException e) { return null; }
            s = s.substring(0, star);
        }
        String[] a = s.split(",", -1);
        if (a.length < 10 || !"A".equals(a[2]) || a[1].length() < 6 || a[9].length() != 6 || a[3].isEmpty() || a[5].isEmpty()) return null;
        try {
            Calendar c = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
            c.clear();
            int yy = Integer.parseInt(a[9].substring(4, 6));
            c.set(yy < 80 ? 2000 + yy : 1900 + yy, Integer.parseInt(a[9].substring(2, 4)) - 1, Integer.parseInt(a[9].substring(0, 2)),
                    Integer.parseInt(a[1].substring(0, 2)), Integer.parseInt(a[1].substring(2, 4)), Integer.parseInt(a[1].substring(4, 6)));
            long ms = c.getTimeInMillis() + (a[1].length() > 7 ? Math.round(Double.parseDouble("0" + a[1].substring(6)) * 1000) : 0);
            double lat = deg(a[3], 2) * ("S".equals(a[4]) ? -1 : 1), lon = deg(a[5], 3) * ("W".equals(a[6]) ? -1 : 1);
            return new double[]{ms, lat, lon};
        } catch (RuntimeException e) { return null; }
    }

    private static double deg(String v, int dd) { return Integer.parseInt(v.substring(0, dd)) + Double.parseDouble(v.substring(dd)) / 60.0; }
}
