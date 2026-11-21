package ua.ft8ua.core;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * Режим розробника: «тестовий ефір» для обкатки програми без трансивера (як 1.0):
 * звук — FT8-сигнали, синтезовані з декодів справжніх записів ефіру (40 м 07.11, 15 м 06.11; dev_air40.txt,
 * dev_air15.txt) з шумом, у такт з UTC; декодер, водоспад, списки працюють по-справжньому. Віртуальна станція
 * відповідає на CQ і на виклики (кроки до RR73/73). Передача — без звуку і без PTT. Тестові QSO — з позначкою
 * «ТЕСТ» і видаляються при виході та при запуску програми. Режим не зберігається.
 */
public final class TestAir {
    public static final String MARK = "ТЕСТ · режим розробника";
    static final float SIGMA = 0.02f;
    static final String[] VCALLS = {"SP0DEV", "DL0DEV", "UT75DEV", "OK0DEV", "HA0DEV", "LY0DEV", "OE0DEV", "YO0DEV", "UR0DEV"};
    static final String[] VGRIDS = {"KO02", "JO62", "JN79", "JN97", "KO24", "JN78", "KN34", "KO50"};

    final App app;
    volatile boolean active;
    /** 21.11 (автор): у тестовому ефірі — не особисті позивний і локатор. Вигаданий позивний (у справжньому ефірі не видається:
     *  UT0 + «TST») і випадковий український локатор; справжні — тут, у налаштуваннях не змінюються, повертаються при виході. */
    static final String TEST_CALL = "UT0TST";
    static final String[] UA_GRIDS = {"KO50", "KO51", "KO40", "KO60", "KO61", "KO70", "KO80", "KN49", "KN59", "KN69", "KN78", "KN88", "KN98", "KO21", "KO30", "KN29", "KN18", "KN38", "KN46", "KN44"};
    volatile String realCall, realGrid;
    volatile long offAt = 0;
    final Set<String> devCalls = new HashSet<String>();
    final Random rnd = new Random();
    int vNext = 0;

    TestAir(App app) { this.app = app; }

    public boolean active() { return active; }

    // ------------------------------------------------------------ налаштування (як 1.0)

    /** 10.11 (автор): на час тестів режим розробника відкритий завжди (пункт «Розробник» у веб-версії без торкань). Повернути 7 торкань — TESTING = false. */
    public static final boolean TESTING = true;
    public boolean unlocked() { return TESTING || "1".equals(app.setting("dev.unlocked", "0")); }
    /** 0 — за діапазоном, 1 — 40 м, 2 — 15 м, 3 — мої записи WAV. */
    public int recChoice() {
        int r = (int) App.num(app.setting("dev.rec", "0"), 0);
        if (r == 0) { long b = app.qso.band; r = b > 6000000 && b < 8000000 ? 1 : 2; }
        return r;
    }
    public int recSetting() { return (int) App.num(app.setting("dev.rec", "0"), 0); }
    /** 0 — завжди, 1 — іноді мовчить, 2 — ніколи. */
    public int replyMode() { return (int) App.num(app.setting("dev.reply", "0"), 0); }

    // ------------------------------------------------------------ записи ефіру

    static final class Sig { int snr; float dt, f; int[] tones; String text; }

    List<List<Sig>> cycles = new ArrayList<List<Sig>>();
    int loadedRec = -1;

    List<List<Sig>> load(int rc) {
        List<List<Sig>> out = new ArrayList<List<Sig>>();
        byte[] b = app.pf.asset(rc == 1 ? "dev_air40.txt" : "dev_air15.txt");
        if (b == null) return out;
        try {
            BufferedReader br = new BufferedReader(new InputStreamReader(new ByteArrayInputStream(b), StandardCharsets.UTF_8));
            List<Sig> cur = null;
            String s;
            while ((s = br.readLine()) != null) {
                s = s.trim();
                if (s.startsWith("#")) { if (cur != null && !cur.isEmpty()) out.add(cur); cur = new ArrayList<Sig>(); continue; }
                String[] a = s.split(" ", 5);
                if (cur == null || a.length < 4 || a[3].length() != 79) continue;
                Sig g = new Sig();
                g.snr = Integer.parseInt(a[0]); g.dt = Float.parseFloat(a[1]); g.f = Float.parseFloat(a[2]);
                g.tones = new int[79];
                for (int i = 0; i < 79; i++) g.tones[i] = a[3].charAt(i) - '0';
                g.text = a.length >= 5 ? a[4].trim() : null;
                cur.add(g);
            }
            if (cur != null && !cur.isEmpty()) out.add(cur);
        } catch (Exception e) { Report.err("тестовий ефір: розбір запису", e); }
        return out;
    }

    // ------------------------------------------------------------ увімкнення / вимкнення

    /** "" — увімкнено, інакше пояснення. */
    public synchronized String start() {
        if (active) return "";
        if (!unlocked()) return "Режим розробника не відкрито";
        loadedRec = recChoice();
        cycles = load(loadedRec == 3 ? 2 : loadedRec);
        if (cycles.isEmpty()) return "Немає записів тестового ефіру";
        synchronized (cache) { cache.clear(); }
        synchronized (replies) { replies.clear(); }
        stations.clear();
        synchronized (devCalls) { devCalls.clear(); }
        offAt = 0;
        app.clearLists();
        app.station.stopTx(); // трансивер у тестовому ефірі не потрібен
        realCall = app.qso.myCall; realGrid = app.qso.myGrid;
        app.qso.myCall = TEST_CALL;
        app.qso.myGrid = UA_GRIDS[new java.util.Random().nextInt(UA_GRIDS.length)];
        active = true;
        return "";
    }

    public synchronized void stop() {
        if (!active) { cleanup(); return; }
        active = false;
        offAt = app.cycle.now();
        synchronized (cache) { cache.clear(); }
        app.clearLists();
        // передачу вимикаємо, ціль (віртуальна станція) — скидаємо: інакше TX продовжив би вже в ефір
        app.qso.setActivated(false);
        app.station.stopTx();
        app.qso.toCq();
        restoreMe();
        cleanup();
    }

    /** Справжній позивний / локатор (у тестовому ефірі qso.myCall — вигаданий). Для сайту, звітів, Опцій. */
    public String meCall() { String r = realCall; return active && r != null ? r : app.qso.myCall; }
    public String meGrid() { String r = realGrid; return active && r != null ? r : app.qso.myGrid; }

    /** Повернути справжні позивний і локатор (вихід з тестового ефіру). */
    void restoreMe() {
        if (realCall != null) app.qso.myCall = realCall;
        if (realGrid != null) app.qso.myGrid = realGrid;
        realCall = null; realGrid = null;
    }

    void noteCall(String text) {
        String[] w = text.trim().split("\\s+");
        if (w.length >= 2 && !"CQ".equals(w[0])) synchronized (devCalls) { devCalls.add(w[0].replace("<", "").replace(">", "")); }
    }

    /** QSO тестове: режим увімкнено або щойно вимкнено, а кореспондент — віртуальна станція і QSO почалося ще в тестовому ефірі. */
    boolean isTestQso(String call, long start) {
        if (active) return true;
        if (offAt == 0 || app.cycle.now() - offAt > 10 * 60000L) return false;
        if (start > offAt) return false; // Д10: справжнє QSO після виходу з тестового ефіру з тим самим позивним — не тестове
        synchronized (devCalls) { return call != null && devCalls.contains(call.replace("<", "").replace(">", "")); }
    }

    /** Видалити тестові QSO (вихід з режиму, запуск програми). */
    public int cleanup() {
        List<Object[]> r = app.db.query("SELECT COUNT(*) FROM qso WHERE comment = ?", MARK);
        int n = ((Number) r.get(0)[0]).intValue();
        if (n > 0) { app.logGuard.userShrank(); app.db.exec("DELETE FROM qso WHERE comment = ?", MARK); } // В7
        if (n > 0) app.worked.refresh(true);
        return n;
    }

    // ------------------------------------------------------------ звук

    final Map<Long, float[]> cache = new HashMap<Long, float[]>();
    final Object genLock = new Object();

    int slotN() { return (int) (app.cycle.slotMs() * 12); }

    float[] slot(long k) {
        synchronized (cache) { float[] s = cache.get(k); if (s != null) return s; }
        synchronized (genLock) {
            synchronized (cache) { float[] s = cache.get(k); if (s != null) return s; }
            float[] s = make(k);
            synchronized (cache) {
                cache.put(k, s);
                List<Long> old = new ArrayList<Long>();
                for (Long x : cache.keySet()) if (x < k - 1 || x > k + 2) old.add(x);
                for (Long x : old) cache.remove(x);
            }
            return s;
        }
    }

    float[] make(long k) {
        int rc = recChoice();
        int slotN = slotN();
        boolean ft4 = app.station.ft4();
        float[] mine = rc == 3 ? myWav(k, ft4, slotN) : null; // «Мої записи WAV» (1.0): справжній ефір, записаний «Запис циклів у WAV»
        if (rc == 3) rc = 2; // записів поточного режиму немає — грають вбудовані станції
        if (rc != loadedRec) { List<List<Sig>> n = load(rc); if (!n.isEmpty()) { cycles = n; loadedRec = rc; } }
        float[] out = new float[slotN];
        Random r = new Random(k * 7919L + 17);
        if (mine != null) System.arraycopy(mine, 0, out, 0, Math.min(slotN, mine.length));
        else for (int i = 0; i < slotN; i++) out[i] = (float) (r.nextGaussian() * SIGMA);
        List<Sig> here = new ArrayList<Sig>();
        if (mine == null && !cycles.isEmpty()) {
            here = cycles.get((int) (((k % cycles.size()) + cycles.size()) % cycles.size()));
            for (Sig g : here) {
                if (ft4) { int[] t4 = g.text == null ? null : Ft4Wsjt.tones(g.text); if (t4 != null) add(out, Ft4Wsjt.wave(t4, g.f, 12000), g.dt, g.snr); }
                else add(out, Ft8Tx.wave(g.tones, g.f, 12000), g.dt, g.snr);
            }
        }
        if (System.getProperty("ft8ua.debug") != null) System.err.println("DEV make " + k + " replies " + replies.size() + " " + Thread.currentThread().getName());
        List<Reply> rs = new ArrayList<Reply>();
        synchronized (replies) {
            for (int i = replies.size() - 1; i >= 0; i--) {
                Reply x = replies.get(i);
                if (x.slot == k) rs.add(x);
                if (x.slot <= k) replies.remove(i);
            }
        }
        for (Reply x : rs) {
            float nf = freeFreq(here, x.f); // віртуальна станція не накладається на станцію з запису
            if (nf != x.f) { x.f = nf; St st = stations.get(x.his); if (st != null) st.f = nf; }
            float[] w;
            if (ft4) { int[] t = Ft4Wsjt.tones(x.text); w = t == null ? null : Ft4Wsjt.wave(t, x.f, 12000); }
            else { Ft8Tx.Prepared p = Ft8Tx.prepare(new Msg77(), x.text); w = p.ok() ? Ft8Tx.wave(p.tones, x.f, 12000) : null; }
            if (w != null) add(out, w, x.dt, x.snr);
            if (System.getProperty("ft8ua.debug") != null) System.err.println("DEV reply in slot " + k + ": " + x.text + " ok=" + (w != null) + " f=" + x.f);
        }
        return out;
    }

    /** Цикл із «Моїх записів WAV»: файли ft8ua_…_FT8|FT4.wav з теки запису, по колу; рівень шуму — як у вбудованого ефіру. */
    float[] myWav(long k, boolean ft4, int slotN) {
        try {
            java.io.File d = app.wavRec.dir();
            String[] names = d == null ? null : d.list();
            if (names == null) return null;
            List<String> l = new ArrayList<String>();
            for (String n : names) if (n.startsWith("ft8ua_") && n.endsWith(ft4 ? "_FT4.wav" : "_FT8.wav")) l.add(n);
            if (l.isEmpty()) return null;
            java.util.Collections.sort(l);
            byte[] b = java.nio.file.Files.readAllBytes(new java.io.File(d, l.get((int) (((k % l.size()) + l.size()) % l.size()))).toPath());
            int n = Math.min(slotN, Math.max(0, (b.length - 44) / 2));
            if (n < 1000) return null;
            float[] x = new float[slotN];
            double sum = 0;
            for (int i = 0; i < n; i++) { x[i] = (short) ((b[44 + 2 * i] & 0xFF) | (b[45 + 2 * i] << 8)); sum += x[i] * (double) x[i]; }
            double rms = Math.sqrt(sum / n);
            float g = rms > 0 ? (float) (SIGMA / rms) : 0;
            for (int i = 0; i < n; i++) x[i] *= g;
            return x;
        } catch (Throwable e) { return null; }
    }

    static float freeFreq(List<Sig> here, float f) {
        for (int d = 0; d <= 2400; d += 35) {
            for (int sgn = -1; sgn <= 1; sgn += 2) {
                float c = f + sgn * d;
                if (c < 300 || c > 2700) continue;
                boolean ok = true;
                for (Sig g : here) if (Math.abs(g.f - c) < 70) { ok = false; break; }
                if (ok) return c;
                if (d == 0) break;
            }
        }
        return f;
    }

    static void add(float[] out, float[] w, float dt, int snr) {
        double pn = SIGMA * SIGMA * 2500.0 / 6000.0;
        float amp = (float) Math.sqrt(2 * pn * Math.pow(10, snr / 10.0));
        int start = Math.round((0.5f + dt) * 12000);
        for (int i = 0; i < w.length; i++) { int j = start + i; if (j >= 0 && j < out.length) out[j] += amp * w[i]; }
    }

    /** Замість звуку трансивера: x[off..off+len) з першим відліком у wallMs (12 кГц). */
    void fill(float[] x, int off, int len, long wallMs) {
        int slotN = slotN();
        long p = wallMs * 12;
        long k = Math.floorDiv(p, (long) slotN);
        float[] s = slot(k);
        int j = (int) (p - k * slotN);
        for (int i = 0; i < len; i++) {
            if (j >= slotN) { k++; s = slot(k); j = 0; }
            x[off + i] = s[j++];
        }
        if (j > slotN - 1.4 * 12000) { // наступний слот — заздалегідь, у фоні
            final long nk = k + 1;
            boolean have;
            synchronized (cache) { have = cache.containsKey(nk); }
            if (!have && prefetching != nk) {
                prefetching = nk;
                Bg.start(new Runnable() { public void run() { slot(nk); } }, "ft8ua-devgen");
            }
        }
    }

    volatile long prefetching = Long.MIN_VALUE;

    // ------------------------------------------------------------ передача без звуку + віртуальна станція

    static final class Reply { long slot; String text, his; float f, dt; int snr; }
    static final class St { float f, dt; int snr, hisRpt; String grid; }

    final List<Reply> replies = new ArrayList<Reply>();
    final Map<String, St> stations = new HashMap<String, St>();
    Reply lastReply;
    long txStartedAt;

    /** Передача у тестовому ефірі: звуку немає, плануємо відповідь у наступному слоті. */
    void onTx(String text) {
        if (System.getProperty("ft8ua.debug") != null) System.err.println("DEV tx " + text + " now " + app.cycle.now());
        long slotK = Math.floorDiv(app.cycle.now(), app.cycle.slotMs());
        synchronized (replies) {
            // нова передача в тому самому слоті перебиває попередню — відповідь скасовуємо
            if (lastReply != null && lastReply.slot == slotK + 1 && replies.remove(lastReply)) synchronized (cache) { cache.remove(slotK + 1); }
            lastReply = null;
        }
        noteCall(text);
        Reply r = plan(text, slotK + 1);
        synchronized (replies) { lastReply = r; }
        txStartedAt = app.cycle.now();
    }

    /** Передачу обірвали раніше 4/5 тривалості — такий сигнал не декодується, відповіді не буде. */
    void onTxStop() {
        long txMs = app.station.ft4() ? 5040 : 12640;
        if (app.cycle.now() - txStartedAt >= txMs * 4 / 5) return;
        synchronized (replies) {
            Reply r = lastReply;
            if (r != null && replies.remove(r)) synchronized (cache) { cache.remove(r.slot); }
            lastReply = null;
        }
    }

    float quietFreq() {
        float best = 350 + rnd.nextInt(2300);
        int bestHits = Integer.MAX_VALUE;
        for (int a = 0; a < 40; a++) {
            float f = 350 + rnd.nextInt(2300);
            int hits = 0;
            for (List<Sig> c : cycles) for (Sig g : c) if (Math.abs(g.f - f) < 70) { hits++; break; }
            if (hits < bestHits) { bestHits = hits; best = f; }
        }
        return best;
    }

    St station(String call) {
        St s = stations.get(call);
        if (s == null) {
            s = new St();
            s.f = quietFreq();
            s.dt = 0.05f + rnd.nextFloat() * 0.4f;
            s.snr = -4 - rnd.nextInt(16);
            s.hisRpt = -6 - rnd.nextInt(14);
            s.grid = VGRIDS[rnd.nextInt(VGRIDS.length)];
            stations.put(call, s);
        }
        return s;
    }

    static String rpt(int v) { return (v >= 0 ? "+" : "-") + String.format(Locale.ROOT, "%02d", Math.abs(v)); }

    static boolean standard(String call) { return Msg77.stdcall(call); }

    Reply plan(String text, long slot) {
        int mode = replyMode();
        if (mode == 2 || text == null) return null;
        if (mode == 1 && rnd.nextInt(100) < 35) return null;
        String me = app.qso.myCall == null ? "" : app.qso.myCall.trim().toUpperCase(Locale.ROOT);
        if (me.length() < 3) return null;
        String[] t = text.trim().toUpperCase(Locale.ROOT).replace("<", "").replace(">", "").split("\\s+");
        String his = null, msg = null;
        if (t.length >= 2 && t[0].equals("CQ")) {
            his = VCALLS[vNext++ % VCALLS.length];
            St s = station(his);
            msg = standard(his) && standard(me) ? me + " " + his + " " + s.grid : "<" + me + "> " + his; // нестандартний — без локатора, як WSJT-X
        } else if (t.length >= 2 && t[1].equals(me) && !t[0].contains("...")) {
            his = t[0];
            St s = station(his);
            String rest = t.length > 2 ? t[2] : "";
            // нестандартний позивний у звітах — хешем у «<…>», як WSJT-X
            String pre = (standard(me) ? me : "<" + me + ">") + " " + (standard(his) ? his : "<" + his + ">");
            if (rest.equals("RR73") || rest.equals("RRR")) msg = pre + " 73";
            else if (rest.equals("73")) msg = null;
            else if (rest.length() == 0 || rest.matches("[A-R]{2}[0-9]{2}")) msg = pre + " " + rpt(s.snr);
            else if (rest.matches("[+-][0-9]{1,2}")) msg = pre + " R" + rpt(s.snr);
            else if (rest.matches("R[+-][0-9]{1,2}")) msg = pre + " RR73";
        }
        if (msg == null) return null;
        St s = station(his);
        Reply r = new Reply();
        r.slot = slot; r.text = msg; r.his = his; r.f = s.f; r.dt = s.dt; r.snr = s.hisRpt;
        synchronized (replies) { replies.add(r); }
        if (System.getProperty("ft8ua.debug") != null) System.err.println("DEV reply planned slot " + slot + ": " + msg);
        synchronized (cache) { cache.remove(slot); }
        return r;
    }
}
