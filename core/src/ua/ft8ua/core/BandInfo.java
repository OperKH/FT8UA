package ua.ft8ua.core;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Прогноз проходження HAMQSL (solarxml.php, не частіше разу на годину) і кількість станцій FT8/FT4
 * на прийомі з PSK Reporter (раз на 3 год). Усе кешується; без мережі — останні дані. (Як 1.0.)
 */
public final class BandInfo {
    /** Сховище налаштувань (App) — для кешу кількості станцій. */
    static volatile App app;
    private static final String TAG = "BandInfo";
    private static final long HAMQSL_TTL = 60 * 60 * 1000L, PSK_TTL = 3 * 60 * 60 * 1000L; // кількість станцій — не частіше разу на 3 години

    // HAMQSL
    static volatile String sfi = "", kidx = "", aidx = "", updated = "";
    static final Map<String, String> day = new HashMap<String, String>(), night = new HashMap<String, String>();
    static volatile String eskip6 = "", eskip4 = "";
    static volatile String ssn = "", xray = "", noise = "", muf = "";
    static volatile long hamqslAt = 0;
    // PSK Reporter: метри → кількість різних позивних
    static final Map<String, Integer> psk = new HashMap<String, Integer>();
    /** Те саме для FT4. */
    static final Map<String, Integer> psk4 = new HashMap<String, Integer>();
    static volatile long pskAt = 0, pskRetryAt = 0;
    private static volatile boolean loading = false;

    private BandInfo() {
    }

    private static String get(String url, int timeout) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(timeout);
        c.setReadTimeout(timeout * 2);
        c.setRequestProperty("User-Agent", "FT8UA/2.0");
        try {
            InputStream in = c.getInputStream();
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] b = new byte[16384];
            int n;
            while ((n = in.read(b)) > 0) o.write(b, 0, n);
            in.close();
            return new String(o.toByteArray(), "UTF-8");
        } finally {
            c.disconnect();
        }
    }

    private static String tag(String xml, String t) {
        Matcher m = Pattern.compile("<" + t + ">\\s*([^<]*?)\\s*</" + t + ">").matcher(xml);
        return m.find() ? m.group(1) : "";
    }

    /** Оновити дані у фоні; done викликається на головному потоці, коли щось змінилось. */
    public static void refresh(final Runnable done) {
        if (loading) return;
        final long now = System.currentTimeMillis();
        loadSaved();
        final boolean needH = now - hamqslAt > HAMQSL_TTL, needP = now - pskAt > PSK_TTL && now > pskRetryAt;
        if (!needH && !needP) return;
        loading = true;
        Bg.start(new Runnable() {
            public void run() {
                boolean changed = false;
                try {
                    if (needH) {
                        try {
                            String x = get("https://www.hamqsl.com/solarxml.php", 8000);
                            sfi = tag(x, "solarflux");
                            kidx = tag(x, "kindex");
                            aidx = tag(x, "aindex");
                            updated = tag(x, "updated");
                            ssn = tag(x, "sunspots");
                            xray = tag(x, "xray");
                            noise = tag(x, "signalnoise");
                            muf = tag(x, "muf");
                            Matcher m = Pattern.compile("<band name=\"([^\"]+)\" time=\"(day|night)\">([^<]*)</band>").matcher(x);
                            synchronized (day) {
                                while (m.find()) (m.group(2).equals("day") ? day : night).put(m.group(1), m.group(3).trim());
                            }
                            Matcher v = Pattern.compile("<phenomenon name=\"E-Skip\" location=\"(europe_6m|europe_4m)\">([^<]*)</phenomenon>").matcher(x);
                            while (v.find()) {
                                if (v.group(1).equals("europe_6m")) eskip6 = v.group(2).trim();
                                else eskip4 = v.group(2).trim();
                            }
                            hamqslAt = System.currentTimeMillis();
                            changed = true;
                        } catch (Throwable e) {
                            
                        }
                    }
                    if (needP) {
                        try {
                            // активні приймачі FT8 і FT4 (з частотами) — без звітів, лише список моніторів
                            Map<String, Set<String>> per4 = new HashMap<String, Set<String>>();
                            Map<String, Set<String>> per = active(per4); // один запит: приймачі всіх режимів з позначкою mode
                            if (!per.isEmpty()) {
                                synchronized (psk) {
                                    psk.clear();
                                    for (Map.Entry<String, Set<String>> e : per.entrySet()) psk.put(e.getKey(), e.getValue().size());
                                    if (per4 != null) {
                                        psk4.clear();
                                        for (Map.Entry<String, Set<String>> e : per4.entrySet()) psk4.put(e.getKey(), e.getValue().size());
                                    }
                                }
                                pskAt = System.currentTimeMillis();
                                save();
                                changed = true;
                            }
                        } catch (Throwable e) {
                            
                        }
                    }
                } finally {
                    loading = false;
                }
                if (changed && done != null) done.run();
            }
        }, "ua-bandinfo");
    }

    private static volatile Thread autoT; // після App.close (Bg.stopAll) — знову запускається

    /** Оновлення у фоні: прохід кожні 30 хв; станції — раз на 3 год, умови (HAMQSL) — раз на годину. */
    static void startAuto() {
        if (autoT != null && autoT.isAlive()) return;
        autoT = Bg.start(new Runnable() {
            public void run() {
                try { Thread.sleep(20000); } catch (InterruptedException e) { return; }
                while (true) {
                    try { refresh(null); } catch (Throwable e) { Report.err("прохідність: оновлення", e); }
                    try { Thread.sleep(30 * 60 * 1000L); } catch (InterruptedException e) { return; }
                }
            }
        }, "ft8ua-bandinfo-auto");
    }

    /** Діапазон (метри) → різні позивні активних приймачів FT8 за 15 хв; FT4 — у ft4. */
    private static Map<String, Set<String>> active(Map<String, Set<String>> ft4) throws Exception {
        String x = get("https://retrieve.pskreporter.info/query?flowStartSeconds=-900&mode=FT8&rptlimit=1", 15000);
        if (x.contains("too many queries")) {
            pskRetryAt = System.currentTimeMillis() + 60 * 60 * 1000L; // обмеження — наступна спроба через годину
            throw new Exception("PSK Reporter rate limit");
        }
        Matcher m = Pattern.compile("<activeReceiver\\b[^>]*>").matcher(x);
        Map<String, Set<String>> per = new HashMap<String, Set<String>>();
        while (m.find()) {
            String tg = m.group();
            String md = attr(tg, "mode").toUpperCase();
            Map<String, Set<String>> into = md.equals("FT4") ? ft4 : (md.equals("FT8") || md.length() == 0 ? per : null);
            if (into == null) continue; // інші режими (CW, JS8, WSPR…) не рахуємо
            String call = attr(tg, "callsign");
            long f;
            try { f = Long.parseLong(attr(tg, "frequency")); } catch (Throwable e) { continue; }
            String band = meter(f);
            if (band.length() == 0 || call.length() == 0) continue;
            Set<String> s = into.get(band);
            if (s == null) { s = new HashSet<String>(); into.put(band, s); }
            s.add(call);
        }
        return per;
    }

    private static boolean savedLoaded = false;

    /** Кількість станцій і час оновлення зберігаються — перезапуск програми не робить нового запиту. */
    static synchronized void loadSaved() {
        if (savedLoaded) return;
        savedLoaded = true;
        try {
            App ap = app;
            if (ap == null) return;
            long t = (long) App.num(ap.setting("psk_counts_at", "0"), 0);
            String v = ap.setting("psk_counts", ""), v4 = ap.setting("psk4_counts2", "");
            if (t <= 0 || v.length() == 0) return;
            synchronized (psk) {
                for (String kv : v.split(",")) {
                    String[] a = kv.split("=");
                    if (a.length == 2) psk.put(a[0], Integer.parseInt(a[1]));
                }
                for (String kv : v4.split(",")) {
                    String[] a = kv.split("=");
                    if (a.length == 2) psk4.put(a[0], Integer.parseInt(a[1]));
                }
            }
            if (v4.length() == 0) t = 0; // FT4 ще не завантажувався — оновити при першій нагоді
            if (pskAt == 0) pskAt = t;
        } catch (Throwable ignored) {
        }
    }

    private static void save() {
        try {
            App a = app;
            if (a == null) return;
            StringBuilder sb = new StringBuilder();
            synchronized (psk) {
                for (Map.Entry<String, Integer> e : psk.entrySet()) sb.append(sb.length() > 0 ? "," : "").append(e.getKey()).append('=').append(e.getValue());
            }
            StringBuilder sb4 = new StringBuilder();
            synchronized (psk) {
                for (Map.Entry<String, Integer> e : psk4.entrySet()) sb4.append(sb4.length() > 0 ? "," : "").append(e.getKey()).append('=').append(e.getValue());
            }
            a.set("psk_counts_at", String.valueOf(pskAt));
            a.set("psk_counts", sb.toString());
            a.set("psk4_counts2", sb4.length() == 0 ? "-" : sb4.toString());
        } catch (Throwable ignored) {
        }
    }

    /** «05:12 UTC, 2 год тому» */
    static String pskAge() {
        if (pskAt <= 0) return "";
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("dd.MM HH:mm", java.util.Locale.US);
        f.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
        long m = Math.max(0, (System.currentTimeMillis() - pskAt) / 60000);
        String ago = m < 1 ? "щойно" : m < 60 ? m + " хв тому" : (m / 60) + " год тому";
        return f.format(new java.util.Date(pskAt)) + " UTC, " + ago;
    }

    static String meter(long f) {
        return Bands.meters(f);
    }

    /** Ніч у локаторі користувача (сонячний час поза 6–18). */
    static boolean isNight() {
        double lon = 30;
        try {
            String g = app == null ? null : app.qso.myGrid;
            if (g != null && g.length() >= 4) {
                g = g.toUpperCase();
                lon = (g.charAt(0) - 'A') * 20 - 180 + (g.charAt(2) - '0') * 2 + 1;
            }
        } catch (Throwable ignored) {
        }
        java.util.Calendar c = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC"));
        double h = c.get(java.util.Calendar.HOUR_OF_DAY) + c.get(java.util.Calendar.MINUTE) / 60.0 + lon / 15.0;
        h = (h % 24 + 24) % 24;
        return h < 6 || h >= 18;
    }

    private static String group(String m) {
        if (m.equals("80m") || m.equals("60m") || m.equals("40m")) return "80m-40m";
        if (m.equals("30m") || m.equals("20m")) return "30m-20m";
        if (m.equals("17m") || m.equals("15m")) return "17m-15m";
        if (m.equals("12m") || m.equals("10m")) return "12m-10m";
        return null;
    }

    /** 2 — добре, 1 — задовільно, 0 — погано/закрито, -1 — немає даних. Текст — у out[0]. */
    static int cond(String meter, String[] out) {
        String g = group(meter);
        String v = null;
        if (g != null) {
            synchronized (day) {
                v = (isNight() ? night : day).get(g);
            }
        } else if (meter.equals("6m") && eskip6.length() > 0) v = eskip6;
        else if (meter.equals("4m") && eskip4.length() > 0) v = eskip4;
        if (v == null || v.length() == 0) {
            out[0] = "";
            return -1;
        }
        String l = v.toLowerCase();
        if (l.contains("good")) { out[0] = "добре"; return 2; }
        if (l.contains("fair")) { out[0] = "задовільно"; return 1; }
        if (l.contains("closed")) { out[0] = "закрито"; return 0; }
        if (l.contains("poor")) { out[0] = "погано"; return 0; }
        out[0] = "відкрито";
        return 2;
    }

    private static String word(String v) {
        if (v == null || v.length() == 0) return "";
        String l = v.toLowerCase();
        if (l.contains("good")) return "добре";
        if (l.contains("fair")) return "задовільно";
        if (l.contains("closed")) return "закрито";
        if (l.contains("poor")) return "погано";
        return "відкрито";
    }

    /**
     * Картка HAMQSL для одного діапазону: [заголовок, проходження вдень/вночі, сонце й магнітне поле, X-ray/шум/MUF].
     * Порожні рядки — немає даних.
     */
    static String[] card(String meter) {
        String m = meter == null ? "" : meter;
        String name = m.replace("cm", " см").replace("m", " м");
        String g = group(m);
        String prop = "";
        if (g != null) {
            String d, nt;
            synchronized (day) { d = word(day.get(g)); nt = word(night.get(g)); }
            boolean nightNow = isNight();
            if (d.length() > 0 || nt.length() > 0)
                prop = (nightNow ? "Зараз ніч: " + nt + "  ·  вдень: " + d : "Зараз день: " + d + "  ·  вночі: " + nt);
        } else if (m.equals("6m") || m.equals("4m")) {
            String e = word(m.equals("6m") ? eskip6 : eskip4);
            if (e.length() > 0) prop = "Es (спорадичний E, Європа): " + e;
        }
        if (prop.length() == 0 && sfi.length() > 0) prop = "Для цього діапазону HAMQSL прогнозу не дає";
        StringBuilder sun = new StringBuilder();
        if (sfi.length() > 0) sun.append("SFI ").append(sfi.trim()).append(" (").append(sunWord()).append(")");
        if (kidx.length() > 0) sun.append(sun.length() > 0 ? "  ·  " : "").append("K ").append(kidx.trim()).append(" (").append(magWord()).append(")");
        if (aidx.length() > 0) sun.append("  ·  A ").append(aidx.trim());
        if (ssn.length() > 0) sun.append("  ·  плями ").append(ssn.trim());
        StringBuilder more = new StringBuilder();
        if (xray.length() > 0) more.append("X-ray ").append(xray.trim());
        if (noise.length() > 0) more.append(more.length() > 0 ? "  ·  " : "").append("шум ").append(noise.trim());
        String mf = muf.trim();
        if (mf.length() > 0 && !mf.toLowerCase().contains("norpt")) more.append(more.length() > 0 ? "  ·  " : "").append("MUF ").append(mf).append(" МГц");
        String title = sfi.length() == 0 ? "Прогноз завантажується…" : "Зараз на " + name;
        return new String[]{title, prop, sun.toString(), more.toString()};
    }

    static int stations(String meter) {
        synchronized (psk) {
            Integer n = psk.get(meter);
            return n == null ? -1 : n;
        }
    }

    static int stations4(String meter) {
        synchronized (psk) {
            Integer n = psk4.get(meter);
            if (n != null) return n;
            return psk4.isEmpty() ? -1 : 0;
        }
    }

    /** «FT8 106 · FT4 12» для заголовка діапазону. */
    static String counts(String meter) {
        int a = stations(meter), b = stations4(meter);
        if (a < 0 && b < 0) return pskAt > 0 ? "—" : "";
        return "FT8 " + (a < 0 ? "—" : String.valueOf(a)) + "  ·  FT4 " + (b < 0 ? "—" : String.valueOf(b));
    }

    static String sunWord() {
        try {
            int s = Integer.parseInt(sfi.trim());
            return s >= 150 ? "дуже добре" : s >= 110 ? "добре" : s >= 90 ? "помірно" : "слабко";
        } catch (Throwable e) {
            return "";
        }
    }

    static String magWord() {
        try {
            int k = Integer.parseInt(kidx.trim());
            return k <= 2 ? "спокійне" : k <= 4 ? "неспокійне" : "буря";
        } catch (Throwable e) {
            return "";
        }
    }

    static String attr(String tag, String name) {
        Matcher m = Pattern.compile("\\b" + name + "\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s/>]+))").matcher(tag);
        if (!m.find()) return "";
        for (int g = 1; g <= 3; g++) if (m.group(g) != null) return m.group(g);
        return "";
    }

    /** Колір діапазону (як у журналі 1.0) і той самий — читабельний на темному тлі. */
    static int bandColor(String band) {
        String b = band == null ? "" : band.toLowerCase().replace(" ", "").replace("м", "m").replace("сm", "cm");
        if (b.equals("2200m")) return 0xFFFF4500;
        if (b.equals("630m") || b.equals("600m")) return 0xFF1E90FF;
        if (b.equals("160m")) return 0xFF7CFC00;
        if (b.equals("80m")) return 0xFFE550E5;
        if (b.equals("60m")) return 0xFF00008B;
        if (b.equals("40m")) return 0xFF5959FF;
        if (b.equals("30m")) return 0xFF62D962;
        if (b.equals("20m")) return 0xFFF2C40C;
        if (b.equals("17m")) return 0xFFF2F261;
        if (b.equals("15m")) return 0xFFCCA166;
        if (b.equals("12m")) return 0xFFB22222;
        if (b.equals("11m")) return 0xFF00FF00;
        if (b.equals("10m")) return 0xFFFF69B4;
        if (b.equals("8m")) return 0xFF7F00F1;
        if (b.equals("6m")) return 0xFFFF0000;
        if (b.equals("4m")) return 0xFFCC0044;
        if (b.equals("2m")) return 0xFFFF1493;
        if (b.equals("70cm")) return 0xFF999900;
        if (b.equals("23cm")) return 0xFF5AB8C7;
        return 0xFFBDBDBD;
    }

    static int bandColorOnDark(String band) {
        int c = bandColor(band);
        int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
        double lum = 0.299 * r + 0.587 * g + 0.114 * b;
        if (lum >= 110) return c;
        double k = Math.min(0.75, (110 - lum) / 140 + 0.25);
        r = (int) (r + (255 - r) * k);
        g = (int) (g + (255 - g) * k);
        b = (int) (b + (255 - b) * k);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    static String summary() {
        if (sfi.length() == 0) return "Прогноз завантажується…";
        StringBuilder sb = new StringBuilder();
        sb.append("Сонце: ").append(sfi.trim()).append(" (").append(sunWord()).append(")");
        if (kidx.length() > 0) sb.append("  ·  Магнітне поле: ").append(magWord()).append(" (K ").append(kidx.trim()).append(")");
        sb.append(isNight() ? "  ·  зараз ніч" : "  ·  зараз день");
        return sb.toString();
    }

    static String explain() {
        return "Сонце (SFI, сонячний потік): до 90 — верхні діапазони здебільшого закриті; 90–150 — нормально, добре працюють 20–15 м; понад 150 — відкриваються 12 і 10 м.\n\n"
                + "Магнітне поле (індекс K за 3 години, 0–9): 0–2 — спокійно, проходження стабільне; 3–4 — неспокійно; 5 і вище — магнітна буря, далекі траси пропадають.\n\n"
                + "Індекс A — те саме за добу: до 10 — тихо, 10–30 — неспокійно, понад 30 — буря."
                + (aidx.length() > 0 ? "\n\nЗараз: SFI " + sfi.trim() + ", K " + kidx.trim() + ", A " + aidx.trim() + "." : "")
                + "\n\nОцінка для діапазонів — розрахунковий прогноз HAMQSL.com (N0NBH) для дня чи ночі у вашому локаторі. "
                + "Кількість станцій — приймачі FT8, активні на PSK Reporter.";
    }

    static String sources() {
        StringBuilder sb = new StringBuilder("HAMQSL.com (N0NBH)");
        if (updated.length() > 0) sb.append(" · ").append(updated.trim());
        sb.append("\nPSK Reporter (станції)");
        if (pskAt > 0) sb.append(" · оновлено ").append(pskAge()).append(" · раз на 3 год");
        else sb.append(" · ще не завантажено");
        return sb.toString();
    }
}
