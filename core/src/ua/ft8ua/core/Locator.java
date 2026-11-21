package ua.ft8ua.core;

/** Локатор Maidenhead: перевірка, центр квадрата, відстань і азимут (сфера, R = 6371 км). */
public final class Locator {
    private Locator() { }

    public static boolean isGrid4(String g) {
        return g != null && g.length() == 4 && g.charAt(0) >= 'A' && g.charAt(0) <= 'R' && g.charAt(1) >= 'A' && g.charAt(1) <= 'R'
                && Character.isDigit(g.charAt(2)) && Character.isDigit(g.charAt(3));
    }

    public static boolean isGrid(String g) {
        if (g == null) return false;
        String u = g.toUpperCase();
        if (u.length() == 4) return isGrid4(u);
        if (u.length() == 6) return isGrid4(u.substring(0, 4)) && u.charAt(4) >= 'A' && u.charAt(4) <= 'X' && u.charAt(5) >= 'A' && u.charAt(5) <= 'X';
        return false;
    }

    /** Центр квадрата: {широта, довгота} у градусах; null — не локатор. */
    public static double[] center(String g) {
        if (!isGrid(g)) return null;
        String u = g.toUpperCase();
        double lon = (u.charAt(0) - 'A') * 20 - 180 + (u.charAt(2) - '0') * 2;
        double lat = (u.charAt(1) - 'A') * 10 - 90 + (u.charAt(3) - '0');
        if (u.length() == 6) {
            lon += (u.charAt(4) - 'A') * (2.0 / 24) + 1.0 / 24;
            lat += (u.charAt(5) - 'A') * (1.0 / 24) + 0.5 / 24;
        } else { lon += 1; lat += 0.5; }
        return new double[]{lat, lon};
    }

    /** Відстань між локаторами, км; -1 — невідомо. */
    public static int distanceKm(String a, String b) {
        double[] p = center(a), q = center(b);
        if (p == null || q == null) return -1;
        double f1 = Math.toRadians(p[0]), f2 = Math.toRadians(q[0]), dl = Math.toRadians(q[1] - p[1]);
        double c = Math.sin(f1) * Math.sin(f2) + Math.cos(f1) * Math.cos(f2) * Math.cos(dl);
        return (int) Math.round(6371.0 * Math.acos(Math.max(-1, Math.min(1, c))));
    }

    /** Азимут з a на b, градуси 0…359; -1 — невідомо. */
    public static int azimuth(String a, String b) {
        double[] p = center(a), q = center(b);
        if (p == null || q == null) return -1;
        double f1 = Math.toRadians(p[0]), f2 = Math.toRadians(q[0]), dl = Math.toRadians(q[1] - p[1]);
        double y = Math.sin(dl) * Math.cos(f2), x = Math.cos(f1) * Math.sin(f2) - Math.sin(f1) * Math.cos(f2) * Math.cos(dl);
        return (int) ((Math.round(Math.toDegrees(Math.atan2(y, x))) + 360) % 360);
    }

    /** Квадрат Maidenhead з 4 знаків (як 1.0) за широтою й довготою. */
    public static String fromLatLon(double lat, double lon) {
        double x = Math.max(0, Math.min(359.9999, lon + 180)), y = Math.max(0, Math.min(179.9999, lat + 90));
        return "" + (char) ('A' + (int) (x / 20)) + (char) ('A' + (int) (y / 10)) + (char) ('0' + (int) (x % 20 / 2)) + (char) ('0' + (int) (y % 10));
    }
}
