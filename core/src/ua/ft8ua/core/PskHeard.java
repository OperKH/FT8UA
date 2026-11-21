package ua.ft8ua.core;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * «Мене чули» (1.0 PskHeard + HeardMe): звіти PSK Reporter про прийом мого позивного (останні 6 годин на сервері,
 * на пристрої накопичуються до доби; запит не частіше раз на 5 хв) і прямі прийоми — станція надіслала повідомлення
 * на мій позивний. «● Приймав N хв тому» в ефірі, точки на карті, перевага автопілота.
 */
final class PskHeard {
    static final long TTL = 5 * 60 * 1000L, WINDOW = 24L * 3600 * 1000;

    static final class Spot { String call, grid, band, mode, rcvd, time; double lat, lon, km; long ts; }

    private final App app;
    volatile List<Spot> spots = new ArrayList<Spot>();
    volatile long at = 0, blockedUntil = 0;
    volatile String forCall = "", error = "";
    volatile boolean loading, lastEmpty;
    private final ConcurrentHashMap<String, Long> direct = new ConcurrentHashMap<String, Long>();
    private volatile boolean loaded;

    PskHeard(App app) { this.app = app; }

    static String key(String call) { return call == null ? "" : Station.baseCall(call.trim().toUpperCase(Locale.ROOT).replace("<", "").replace(">", "")); }

    String myBase() {
        String me = app.qso.myCall == null ? "" : app.qso.myCall.trim().toUpperCase(Locale.ROOT);
        if (me.contains("/")) { String best = ""; for (String p : me.split("/")) if (p.length() > best.length()) best = p; me = best; }
        return me;
    }

    String age() {
        if (at <= 0) return "";
        long m = Math.max(0, (System.currentTimeMillis() - at) / 60000);
        return m < 1 ? "щойно" : m < 60 ? m + " хв тому" : (m / 60) + " год тому";
    }

    boolean fresh() {
        if (System.currentTimeMillis() < blockedUntil && forCall.equals(myBase())) return true;
        return at > 0 && System.currentTimeMillis() - at < (lastEmpty ? 90 * 1000L : TTL) && forCall.equals(myBase());
    }

    /** Злити нові звіти зі збереженими (до доби, один на приймач·діапазон·вид) і зберегти. */
    List<Spot> merge(String me, List<Spot> fresh) {
        long cut = System.currentTimeMillis() - WINDOW;
        Map<String, Spot> m = new HashMap<String, Spot>();
        String key = "psk_spots_" + me;
        for (String line : app.setting(key, "").split("\n")) {
            String[] f = line.split("\\|", -1);
            if (f.length < 8) continue;
            try {
                Spot q = new Spot();
                q.call = f[0]; q.grid = f[1]; q.lat = Double.parseDouble(f[2]); q.lon = Double.parseDouble(f[3]); q.band = f[4]; q.rcvd = f[5];
                q.ts = Long.parseLong(f[6]); q.km = Double.parseDouble(f[7]); q.mode = f.length > 8 && f[8].length() > 0 ? f[8] : "FT8";
                if (q.ts < cut) continue;
                m.put(q.call + "|" + q.band + "|" + q.mode, q);
            } catch (Throwable ignored) { } // зіпсований рядок збереженого файлу — пропустити
        }
        for (Spot q : fresh) { String k = q.call + "|" + q.band + "|" + q.mode; Spot o = m.get(k); if (o == null || q.ts >= o.ts) m.put(k, q); }
        List<Spot> out = new ArrayList<Spot>(m.values());
        StringBuilder sb = new StringBuilder();
        for (Spot q : out) sb.append(q.call).append('|').append(q.grid).append('|').append(q.lat).append('|').append(q.lon).append('|').append(q.band).append('|')
                .append(q.rcvd == null ? "" : q.rcvd).append('|').append(q.ts).append('|').append(q.km).append('|').append(q.mode).append('\n');
        app.set(key, sb.toString());
        for (Spot q : out) if (q.time == null && q.ts > 0) q.time = App.utcTime(q.ts);
        return out;
    }

    void loadSaved() {
        String me = myBase();
        if (me.length() < 3) return;
        if (spots.isEmpty() || !forCall.equals(me)) { spots = merge(me, new ArrayList<Spot>()); forCall = me; }
    }

    /** Оновити у фоні (якщо застаріло). */
    void refresh() {
        final String me = myBase();
        if (me.length() < 3) { error = "Не вказано позивний"; return; }
        synchronized (this) { if (fresh() || loading) return; loading = true; } // Н5: перевірка й позначка разом — не 2 запити з різних потоків
        Bg.start(new Runnable() { public void run() {
            try {
                String x = get(url() + "?senderCallsign=" + java.net.URLEncoder.encode(me, "UTF-8") + "&flowStartSeconds=-21600&rronly=1&rptlimit=500");
                forCall = me;
                at = System.currentTimeMillis();
                if (x.contains("too many queries")) {
                    blockedUntil = System.currentTimeMillis() + 15 * 60 * 1000L;
                    spots = merge(me, new ArrayList<Spot>());
                    error = "PSK Reporter: перевищено кількість запитів з вашої мережі — показую збережені звіти, оновлю за 15 хв";
                } else if (!x.contains("receptionReports")) {
                    String tx = x.replaceAll("<[^>]*>", " ").replaceAll("\\s+", " ").trim();
                    spots = merge(me, new ArrayList<Spot>());
                    error = "PSK Reporter: " + (tx.length() > 160 ? tx.substring(0, 160) + "…" : tx);
                    at = 0; blockedUntil = System.currentTimeMillis() + TTL; // огляд 19.11 Д1: після помилки — не частіше раз на 5 хв (правило PSK Reporter)
                } else {
                    List<Spot> got = parse(x);
                    lastEmpty = got.isEmpty();
                    spots = merge(me, got);
                    error = "";
                    Report.ev("PSK Reporter: мене чули " + got.size() + " нових, усього " + spots.size());
                }
            } catch (Throwable e) {
                forCall = me; blockedUntil = System.currentTimeMillis() + TTL; // Д1: помилка — пауза 5 хв, а не запит щохвилини з кожного екрана
                try { spots = merge(me, new ArrayList<Spot>()); } catch (Throwable e2) { Report.err("PSK: збережені плями", e2); }
                boolean net = e instanceof java.net.UnknownHostException || e instanceof java.net.ConnectException || e instanceof java.net.NoRouteToHostException;
                error = net ? "Немає інтернету — показую збережені звіти PSK Reporter"
                        : e instanceof java.net.SocketTimeoutException ? "PSK Reporter не відповідає (сервер перевантажений) — показую збережені звіти"
                        : "PSK Reporter недоступний — показую збережені звіти";
            } finally { loading = false; }
        } }, "ft8ua-pskheard");
    }

    void refreshAndWait(long timeout) {
        refresh();
        if (!spots.isEmpty()) timeout = Math.min(timeout, 1500); // є збережені — віддаємо одразу, свіжі прийдуть з наступним опитуванням (без «гальмування» карти)
        long end = System.currentTimeMillis() + timeout;
        try { Thread.sleep(50); while (loading && System.currentTimeMillis() < end) Thread.sleep(100); } catch (InterruptedException ignored) { }
    }

    String json(String band) { return json(band, 0); }

    /** since — лише звіти, новіші за цей момент (період карти), мс; 0 — усі за добу. */
    String json(String band, long since) {
        Json j = new Json().obj().kv("err", error).kv("age", age()).kv("at", at).key("spots").arr();
        for (Spot q : spots) {
            if (band != null && !band.isEmpty() && !band.equals(q.band)) continue;
            if (since > 0 && q.ts > 0 && q.ts < since) continue;
            j.obj().kv("call", q.call).kv("grid", q.grid).key("lat").raw(String.valueOf(q.lat)).key("lon").raw(String.valueOf(q.lon)).kv("band", q.band)
                    .kv("snr", q.rcvd == null ? "" : q.rcvd).kv("mode", q.mode).kv("ts", q.ts).kv("km", Math.round(q.km)).kv("time", q.time == null ? "" : q.time).end();
        }
        return j.end().end().toString();
    }

    /** Адреса запиту PSK Reporter; -Dft8ua.psk — лише тести (мок або закритий порт, щоб не тягнути справжні звіти). */
    static String url() { String u = System.getProperty("ft8ua.psk"); return u != null && u.length() > 0 ? u : "https://retrieve.pskreporter.info/query"; }

    /** До 500 звітів — десятки КБ; більше 8 МБ — щось не те. */
    static final int MAX_RESP = 8 << 20;

    static String get(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(10000);
        c.setReadTimeout(25000);
        c.setRequestProperty("User-Agent", "FT8UA/" + App.VERSION);
        try {
            InputStream in = c.getInputStream();
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] b = new byte[16384];
            int n;
            while ((n = in.read(b)) > 0) { o.write(b, 0, n); if (o.size() > MAX_RESP) { in.close(); throw new java.io.IOException("відповідь PSK Reporter завелика"); } } // аудит 20.11: не без меж
            in.close();
            return new String(o.toByteArray(), "UTF-8");
        } finally { c.disconnect(); }
    }

    static String attr(String tag, String name) {
        Matcher m = Pattern.compile("\\b" + name + "\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s/>]+))").matcher(tag);
        if (!m.find()) return "";
        for (int g = 1; g <= 3; g++) if (m.group(g) != null) return m.group(g);
        return "";
    }

    static double km(double la1, double lo1, double la2, double lo2) {
        double a = Math.toRadians(la1), b = Math.toRadians(la2), d = Math.toRadians(lo2 - lo1);
        double h = Math.sin((b - a) / 2) * Math.sin((b - a) / 2) + Math.cos(a) * Math.cos(b) * Math.sin(d / 2) * Math.sin(d / 2);
        return 6371 * 2 * Math.asin(Math.min(1, Math.sqrt(h)));
    }

    /** Один приймач на діапазон — найкращий рапорт. */
    List<Spot> parse(String x) {
        Map<String, Spot> best = new HashMap<String, Spot>();
        Matcher m = Pattern.compile("<receptionReport\\b[^>]*>").matcher(x);
        double[] me = Locator.isGrid(app.qso.myGrid) ? Locator.center(app.qso.myGrid) : null;
        while (m.find()) {
            String t = m.group();
            String call = attr(t, "receiverCallsign").toUpperCase(Locale.ROOT);
            String loc = attr(t, "receiverLocator");
            String l6 = loc.length() > 6 ? loc.substring(0, 6) : loc.length() > 4 && loc.length() < 6 ? loc.substring(0, 4) : loc;
            double[] g = Locator.isGrid(l6) ? Locator.center(l6) : null;
            if (call.length() < 3 || g == null) continue;
            long f;
            try { f = Long.parseLong(attr(t, "frequency")); } catch (Throwable e) { continue; }
            String band = Bands.meters(f);
            if (band == null || band.isEmpty()) continue;
            int snr = -99;
            try { snr = Integer.parseInt(attr(t, "sNR")); } catch (Throwable ignored) { }
            String mode = attr(t, "mode").toUpperCase(Locale.ROOT);
            if (mode.isEmpty()) mode = "FT8";
            String key = call + "|" + band + "|" + mode;
            Spot old = best.get(key);
            int oldSnr = -99;
            try { oldSnr = old == null ? -99 : Integer.parseInt(old.rcvd); } catch (Throwable ignored) { }
            if (old != null && oldSnr >= snr) continue;
            Spot q = new Spot();
            q.call = call; q.grid = l6; q.lat = g[0]; q.lon = g[1]; q.band = band; q.mode = mode; q.rcvd = snr == -99 ? "" : String.valueOf(snr);
            try { long sec = Long.parseLong(attr(t, "flowStartSeconds")); q.ts = sec * 1000; q.time = App.utcTime(q.ts); } catch (Throwable ignored) { }
            if (me != null) q.km = km(me[0], me[1], g[0], g[1]);
            best.put(key, q);
        }
        return new ArrayList<Spot>(best.values());
    }

    // ---------------------------------------------------------------- «Приймав N хв тому» (1.0 HeardMe)

    private void ensureLoaded() {
        if (loaded || myBase().length() < 3) return;
        loaded = true;
        try { if (spots.isEmpty()) loadSaved(); } catch (Throwable e) { Report.err("PSK: збережені плями", e); }
        long cut = System.currentTimeMillis() - WINDOW;
        for (String l : app.setting("heard_direct", "").split("\n")) {
            int i = l.indexOf('|');
            if (i <= 0) continue;
            try { long t = Long.parseLong(l.substring(i + 1)); if (t >= cut) { Long o = direct.get(l.substring(0, i)); if (o == null || t > o) direct.put(l.substring(0, i), t); } } catch (Throwable ignored) { }
        }
    }

    private volatile long savedAt;

    /** Повідомлення «X → мій позивний»: X мене приймав (не в тестовому ефірі). */
    void note(Rx m, long t) {
        if (app.dev.active() || m == null || !app.qso.isMe(m.to) || app.qso.isMe(m.from)) return;
        ensureLoaded();
        String k = key(m.from);
        if (k.length() < 3) return;
        Long o = direct.get(k);
        if (o == null || t > o) { direct.put(k, t); save(); }
    }

    /** Станції, що відповіли нам в ефірі: базовий позивний → коли (лише читання, для «Куди відкрито зараз»). */
    Map<String, Long> direct() { ensureLoaded(); return Collections.unmodifiableMap(direct); }

    private void save() {
        long now = System.currentTimeMillis();
        if (now - savedAt < 30000) return;
        savedAt = now;
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, Long> e : direct.entrySet()) if (now - e.getValue() <= WINDOW) sb.append(e.getKey()).append('|').append(e.getValue()).append('\n');
        app.set("heard_direct", sb.toString());
    }

    private List<Spot> pskSrc;
    private Map<String, Long> pskMap = new HashMap<String, Long>();

    private synchronized long psk(String k) {
        List<Spot> s = spots;
        if (s != pskSrc) {
            Map<String, Long> m = new HashMap<String, Long>();
            for (Spot q : s) { String kk = key(q.call); Long o = m.get(kk); if (o == null || q.ts > o) m.put(kk, q.ts); }
            pskMap = m;
            pskSrc = s;
        }
        Long v = pskMap.get(k);
        return v == null ? 0 : v;
    }

    /** Коли станція востаннє нас приймала (мс) або 0 (старше доби). */
    long last(String call) {
        ensureLoaded();
        String k = key(call);
        if (k.length() < 3 || app.qso.isMe(call)) return 0;
        Long d = direct.get(k);
        long t = Math.max(d == null ? 0 : d, psk(k));
        return System.currentTimeMillis() - t <= WINDOW ? t : 0;
    }

    /** Найкращий SNR, з яким станція чула нас за останні minutes хв (PSK Reporter); -99 — не чула. */
    int snr(String call, int minutes) {
        ensureLoaded();
        String k = key(call);
        if (k.length() < 3 || app.qso.isMe(call)) return -99;
        long from = System.currentTimeMillis() - minutes * 60000L;
        int best = -99;
        List<Spot> s = spots;
        if (s != null) for (Spot q : s) {
            if (q.ts < from || !key(q.call).equals(k) || q.rcvd == null || q.rcvd.isEmpty()) continue;
            try { best = Math.max(best, Integer.parseInt(q.rcvd.trim())); } catch (NumberFormatException ignored) { }
        }
        return best;
    }

    String text(String call) {
        long t = last(call);
        if (t <= 0) return "";
        long m = Math.max(0, (System.currentTimeMillis() - t) / 60000);
        return "Приймав " + (m < 1 ? "щойно" : m < 60 ? m + " хв тому" : (m / 60) + " год тому");
    }
}
