import ua.ft8ua.core.*;
import ua.ft8ua.core.web.Http;
import ua.ft8ua.desk.JdbcDb;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * Програма 2.0 цілком, без платформи: дві App (власні бази SQLite) у спільному ефірі на 48 кГц через AudioIn,
 * керування — тим самим веб-API, що й app.html (натиск на CQ, кнопка TX, зміна частоти TX). Перевірки: стан, водоспад,
 * QSO у журналах обох баз з частотою й діапазоном як 1.0, лічильники «вас кличуть» / «QSO записано», стоп.
 */
public class AppTest {
    static int f = 0, n = 0;
    static void c(String w, boolean ok) { n++; if (!ok) f++; System.out.println((ok ? "  ✓ " : "  ✗ ") + w); }

    static final int RATE = 48000;
    static String[] ASSET_DIRS = {};
    static long simNow = 1_800_000_000_000L - (1_800_000_000_000L % 60000) + 50000;
    static final class Play { long start; float[] w; float amp; long stop = Long.MAX_VALUE; String who; }
    static final List<Play> air = new ArrayList<>();
    static final Random rnd = new Random(11);

    static final class Node {
        final String name; final App app; final AudioIn in; final List<String> dial = new ArrayList<>(); float amp;
        Node(String name, File db, String call, String grid, float amp) throws Exception {
            this.name = name; this.amp = amp;
            db.delete();
            final Node me = this;
            app = new App(new JdbcDb(db.getPath()), new App.Platform() {
                public Station.AudioOut audioOut() {
                    return new Station.AudioOut() {
                        public int rate() { return RATE; }
                        public void play(float[] w) { Play p = new Play(); p.start = simNow; p.w = w; p.amp = me.amp; p.who = me.name; air.add(p); }
                        public void stop() { for (Play p : air) if (p.who.equals(me.name) && p.stop == Long.MAX_VALUE) p.stop = simNow; }
                    };
                }
                public Station.Ptt ptt() { return on -> { }; }
                public boolean setDial(long hz) { dial.add(String.valueOf(hz)); return true; }
                public byte[] asset(String nm) {
                    if (nm.equals("app.html") || nm.equals("ua2.html")) return "<html>FT8UA</html>".getBytes(StandardCharsets.UTF_8);
                    for (String d : ASSET_DIRS) { File x = new File(d, nm); if (x.exists()) try { return java.nio.file.Files.readAllBytes(x.toPath()); } catch (Exception e) { return null; } }
                    return null;
                }
            }, () -> simNow);
            app.station.syncDecode = true;
            in = new AudioIn(RATE, app.sink, () -> simNow);
            get("/api/cmd?c=set&k=callsign&v=" + call);
            get("/api/cmd?c=set&k=grid&v=" + grid);
        }
        String get(String url) {
            Http.Request r = new Http.Request("GET", url);
            return new String(app.handle(r).body, StandardCharsets.UTF_8);
        }
    }

    static float[] mix(long tMs, int len) {
        float[] x = new float[len];
        for (int i = 0; i < len; i++) x[i] = (float) (rnd.nextGaussian() * 0.1);
        for (Play p : air) {
            long base = (tMs - p.start) * RATE / 1000, stopIdx = p.stop == Long.MAX_VALUE ? Long.MAX_VALUE : (p.stop - p.start) * RATE / 1000;
            for (int i = 0; i < len; i++) { long k = base + i; if (k >= 0 && k < p.w.length && k < stopIdx) x[i] += p.w[(int) k] * p.amp; }
        }
        return x;
    }

    static String field(String json, String key) {
        int i = json.indexOf("\"" + key + "\":");
        if (i < 0) return null;
        int s = i + key.length() + 3;
        if (json.charAt(s) == '"') { int e = json.indexOf('"', s + 1); return json.substring(s + 1, e); }
        int e = s; while (e < json.length() && ",}]".indexOf(json.charAt(e)) < 0) e++;
        return json.substring(s, e);
    }

    public static void main(String[] a) throws Exception {
        File dir = new File(a.length > 0 ? a[0] : "apptest"); dir.mkdirs();
        if (a.length > 1) ASSET_DIRS = java.util.Arrays.copyOfRange(a, 1, a.length);
        float ampA = (float) Math.sqrt(2 * Math.pow(10, -9 / 10.0) * 0.01 * 2500 / 24000), ampB = (float) Math.sqrt(2 * Math.pow(10, -15 / 10.0) * 0.01 * 2500 / 24000);
        Node A = new Node("A", new File(dir, "a.db"), "UT3UTX", "KO50", ampA), B = new Node("B", new File(dir, "b.db"), "DL2AA", "JN58AB", ampB);
        c("стан до налаштування: позивний і локатор збережено", A.get("/api/state").contains("\"my\":\"UT3UTX\"") && B.get("/api/settings").contains("JN58AB"));
        c("кривий локатор відхилено", B.get("/api/cmd?c=set&k=grid&v=ZZ99").contains("\"ok\":false"));
        String bands = A.get("/api/bands");
        c("меню діапазонів: 50 частот, поточна 14,074", bands.split("\"i\":").length - 1 == 50 && bands.contains("\"cur\":14074000"));
        // VOX (як 1.0): спершу підтвердити частоту трансивера — інакше передача не йде
        A.get("/api/cmd?c=vox&b=14074000"); B.get("/api/cmd?c=vox&b=14074000");
        A.get("/api/cmd?c=txhz&hz=1100");
        B.get("/api/cmd?c=txhz&hz=1900");
        A.get("/api/cmd?c=tx&v=1"); // TX: CQ
        c("TX увімкнено: у стані act і кроки CQ", A.get("/api/state").contains("\"act\":true") && A.get("/api/state").contains("CQ UT3UTX KO50"));
        boolean bTapped = false;
        long t0 = simNow, end = simNow + 200_000;
        int step = 40;
        while (simNow < end) {
            float[] ch = mix(simNow, step * RATE / 1000);
            simNow += step;
            A.in.write(ch, 0, ch.length);
            B.in.write(ch, 0, ch.length);
            A.app.tick(); B.app.tick();
            if (!bTapped) {
                String s = B.get("/api/state");
                int i = s.indexOf("CQ UT3UTX KO50");
                if (i > 0) {
                    int k = s.lastIndexOf("\"k\":\"", i);
                    String key = s.substring(k + 5, s.indexOf('"', k + 5));
                    String r = B.get("/api/cmd?c=call&k=" + java.net.URLEncoder.encode(key, "UTF-8"));
                    c("B натиснув CQ від A в ефірі: " + r, r.contains("\"ok\":true"));
                    bTapped = true;
                }
            }
            if (A.app.store.count(false) > 0 && B.app.store.count(false) > 0 && "0".equals(String.valueOf(0)) && !A.app.station.transmitting() && !B.app.station.transmitting() && simNow - t0 > 60_000) break;
        }
        System.out.println("  час ефіру: " + (simNow - t0) / 1000 + " с");
        String la = A.get("/api/log"), lb = B.get("/api/log");
        System.out.println("  журнал A: " + la);
        System.out.println("  журнал B: " + lb);
        c("QSO у базі A: DL2AA JN58, 20m, 14.074000, FT8", la.contains("\"call\":\"DL2AA\"") && la.contains("\"grid\":\"JN58\"") && la.contains("\"band\":\"20m\"") && la.contains("\"freq\":\"14.074000\"") && la.contains("\"mode\":\"FT8\""));
        c("QSO у базі B: UT3UTX KO50", lb.contains("\"call\":\"UT3UTX\"") && lb.contains("\"grid\":\"KO50\""));
        String sa = A.get("/api/state");
        c("лічильники: A кликали (cs ≥ 1, cf = DL2AA), QSO записано (qs = 1)", Integer.parseInt(field(sa, "cs")) >= 1 && "DL2AA".equals(field(sa, "cf")) && "1".equals(field(sa, "qs")));
        String sp = A.get("/api/spec?since=0");
        System.out.println("  водоспад: рядків " + (sp.split("\",\"").length) + ", seq " + field(sp, "seq"));
        c("водоспад: рядки є (≥ 400 за 42 с), seq росте", sp.split("\",\"").length >= 400 && Long.parseLong(field(sp, "seq")) >= (simNow - t0) / 100 - 2);
        String sp2 = A.get("/api/spec?since=" + field(sp, "seq"));
        c("водоспад: «лише нові» — порожньо без нового звуку", sp2.contains("\"rows\":[]"));
        String days = A.get("/api/logdays");
        c("дні журналу", days.contains("\"n\":1"));
        String opts = A.get("/api/opts");
        c("опції: розділи як 1.0 (Станція → Довідка) і значення", opts.indexOf("\"id\":\"station\"") < opts.indexOf("\"id\":\"rig\"") && opts.indexOf("\"id\":\"rig\"") < opts.indexOf("\"id\":\"rxtx\"")
                && opts.indexOf("\"id\":\"rxtx\"") < opts.indexOf("\"id\":\"sound\"") && opts.indexOf("\"id\":\"sound\"") < opts.indexOf("\"id\":\"auto\"")
                && opts.indexOf("\"id\":\"auto\"") < opts.indexOf("\"id\":\"filter\"") && opts.contains("\"k\":\"x.call\",\"t\":\"Позивний\",\"h\":\"\",\"v\":\"UT3UTX\"") && opts.contains("заблоковані"));
        c("опція: затримка PTT 150 → збережено", A.get("/api/cmd?c=set&k=x.pttdelay&v=150").contains("\"ok\":true") && A.get("/api/opts").contains("\"k\":\"x.pttdelay\",\"t\":\"Затр. PTT\",\"h\":\"\",\"v\":\"150 мс\""));
        c("опція: «не відповідає» менше 5 → 5 (як 1.0)", A.get("/api/cmd?c=set&k=x.noreply&v=3").contains("\"ok\":true") && A.app.qso.noReplyLimit == 5);
        A.get("/api/cmd?c=set&k=x.hidden&v=291|230");
        c("приховані країни: США і Німеччина", A.app.block().blocked("K1ABC") && A.app.block().blocked("DL2AA") && !A.app.block().blocked("G4ABC"));
        A.get("/api/cmd?c=set&k=x.hidden&v=");
        String adi = new String(A.app.handle(new Http.Request("GET", "/api/log.adi")).bytes(), StandardCharsets.UTF_8);
        c("експорт ADI: QSO з DL2AA, DXCC 230, частота", adi.contains("<CALL:5>DL2AA") && adi.contains("<DXCC:3>230") && adi.contains("<FREQ:9>14.074000") && adi.contains("<EOR>"));
        int before = air.size();
        A.get("/api/cmd?c=tune&v=1");
        for (int i = 0; i < 20; i++) { simNow += 40; A.app.tick(); }
        c("тон налаштування: передача почалась (TX), стоп вимикає", air.size() == before + 1 && A.app.station.transmitting() && A.get("/api/cmd?c=tune&v=0").contains("ok") && !A.app.station.transmitting());
        A.get("/api/cmd?c=stop");
        c("стоп: TX вимкнено, автопілот вимкнено", A.get("/api/state").contains("\"act\":false") && A.get("/api/state").contains("\"auto\":false"));
        A.get("/api/cmd?c=band&i=" + 0);
        c("діапазон: 160 м, CAT отримав 1810000, збережено в базі", A.dial.contains("1810000") && A.get("/api/settings").contains("\"band\":1810000"));
        c("головна сторінка віддається", A.get("/").contains("FT8UA"));
        c("невідомий запит не валить програму", A.get("/api/zzz").contains("unknown"));
        A.app.close(); B.app.close();
        System.out.println(f == 0 ? "ПРОГРАМА 2.0 (API як 1.0): УСІ " + n + " ПЕРЕВІРОК ЗЕЛЕНІ" : "ПРОГРАМА 2.0: ПРОВАЛЕНО " + f + " з " + n);
        System.exit(f == 0 ? 0 : 1);
    }
}
