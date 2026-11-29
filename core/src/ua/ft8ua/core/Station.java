package ua.ft8ua.core;

import java.util.*;

/**
 * Станція: прийом → розшифровка циклу → крок QSO → передача в свій слот. Без платформи: звук і PTT — через інтерфейси,
 * час — через {@link Cycle}. Оболонка (Android/Windows) викликає {@link #onAudio} для кожної порції запису і {@link #tick}
 * кожні 20–50 мс.
 *
 * Поведінка як 1.0: FT8 — ранній прохід на 13,2 с (швидкий, до 2,5 с) і повний після кінця циклу (глибокий, з a7, до 11 с);
 * розбір кроків один раз за цикл (ранній, якщо щось є; повторно — лише якщо відповідь мені знайшлась у повному);
 * FT4 — один прохід після 6,1 с запису (до 1,3 с). Власне відлуння (свій позивний відправником) не показується.
 * Передача: на початку свого слоту PTT, через pttDelay — звук; зміна кроку не пізніше 2 с від початку слоту перезапускає
 * передачу з новим текстом; пізній старт — лише в перші 2,5 с.
 */
public final class Station {
    public static final int SR = 12000;
    static final int EARLY_MS = 13200, FT4_REC_MS = 6100;
    static final long BUDGET_MS = 11000, EARLY_BUDGET_MS = 2500, FT4_BUDGET_MS = 1300;

    /** Звуковий вихід платформи. */
    public interface AudioOut {
        int rate();
        void play(float[] wave);
        void stop();
    }

    /** PTT: CAT, RTS/DTR або нічого (VOX). */
    public interface Ptt { void ptt(boolean on); }

    /**
     * Сирий звук повного циклу (12 кГц) — для запису у WAV (1.0 WavRec). samples — живий буфер циклу (не змінювати),
     * потрібні перші len відліків; копію робить приймач, лише якщо справді записує (17.11: без зайвої копії 720 КБ щоциклу).
     */
    public interface Raw { void slot(long slotStart, float[] samples, int len, boolean ft4); }
    public volatile Raw raw;

    /** Події для інтерфейсу. Викликаються з потоку tick/розшифровки. */
    public interface Events {
        void decoded(long slotStart, List<Rx> fresh, List<Rx> all, boolean full, long ms);
        void tx(String text, boolean on);
    }

    public final Cycle cycle;
    public final QsoEngine qso;
    final AudioOut out;
    final Ptt ptt;
    public volatile Events events;
    /** Фільтр ефіру (росія/білорусь, хибні Q, приховані країни); null — без фільтра. */
    public volatile Block block;
    public volatile int pttDelayMs = 100;
    /** 1.0 «Затр. TX»: від початку циклу до початку звуку (типово 500 мс). */
    public volatile int txDelayMs = 500;
    public volatile boolean deep = true, rxOn = true;
    public volatile int rxLo = 200; // 29.11 (тестер, SDR): нижня межа пошуку FT8 — 200 Гц (типово) або 100 Гц
    /** Синхронна розшифровка в tick() (тести); у програмі — окремий потік. */
    public boolean syncDecode = false;

    private final Ft8Wsjt dec8 = new Ft8Wsjt();

    /** Хеші позивних декодера (для сторінки «Хеші позивних»): {позивний, h22, h12, h10}. */
    java.util.List<String[]> hashes() {
        java.util.List<String[]> l = new java.util.ArrayList<String[]>();
        Msg77 m = dec8.msg;
        synchronized (m) {
            for (int i = 0; i < m.calls22.length; i++) {
                String c = m.calls22[i];
                if (c == null || c.trim().isEmpty() || m.ihash22[i] < 0) continue;
                int h22 = m.ihash22[i];
                l.add(new String[]{c.trim(), String.valueOf(h22), String.valueOf(h22 >> 10), String.valueOf(h22 >> 12)});
            }
        }
        return l;
    }
    private Ft4Wsjt dec4;
    private final Object decLock = new Object();

    // ---- запис: буфер на кожен слот (ключ — початок слоту, мс)
    private final LinkedHashMap<Long, float[]> bufs = new LinkedHashMap<Long, float[]>() {
        @Override protected boolean removeEldestEntry(Map.Entry<Long, float[]> e) { return size() > 4; }
    };
    /** В6: діапазон, на якому записано буфер слоту (під замком bufs). */
    private final HashMap<Long, Long> bufBand = new HashMap<Long, Long>();

    /** Стан одного циклу (спільний для раннього і повного проходів). */
    static final class Cyc {
        final long start;
        final List<Rx> all = Collections.synchronizedList(new ArrayList<Rx>());
        final Set<String> shown = Collections.synchronizedSet(new HashSet<String>());
        volatile boolean early, full, parsed, hadToMe;
        Cyc(long s) { start = s; }
    }

    private final LinkedHashMap<Long, Cyc> cycs = new LinkedHashMap<Long, Cyc>() {
        @Override protected boolean removeEldestEntry(Map.Entry<Long, Cyc> e) { return size() > 6; }
    };

    /** Повідомлення ефіру (останні 300, як «Повідомлень N/300»). */
    public final List<Rx> heard = Collections.synchronizedList(new ArrayList<Rx>());

    // ---- передача
    private long txSlot = Long.MIN_VALUE;   // слот, у якому вже почали передачу
    private long playAt = 0, endAt = 0, pttAt = 0;
    /** В2: найбільше запізнення старту звуку від запланованого; більше — передачу в цьому слоті скасовано. */
    static final long LATE_MS = 1000;
    long playStart, playSlot; // Н8 (23.11): коли фактично почався звук TX — у журнал разом із кінцем
    private boolean pttOn = false, playing = false, tuning = false;
    private float[] txWave;
    private String txText = "";

    public Station(Cycle cycle, QsoEngine qso, AudioOut out, Ptt ptt) {
        this.cycle = cycle; this.qso = qso; this.out = out; this.ptt = ptt;
    }

    public boolean ft4() { return cycle.ft4(); }

    public synchronized void setFt4(boolean on) {
        if (on == cycle.ft4()) return;
        stopTx();
        cycle.setFt4(on);
        qso.mode = on ? "FT4" : "FT8";
        synchronized (bufs) { bufs.clear(); bufBand.clear(); }
        synchronized (cycs) { cycs.clear(); }
    }

    /** В6: інший діапазон — записане на попередньому не розшифровувати (хибні споти на PSK Reporter, виклик станцій, яких тут немає). */
    public void newBand() {
        synchronized (bufs) { bufs.clear(); bufBand.clear(); }
        synchronized (cycs) { cycs.clear(); }
    }

    long bandOf(long st) { synchronized (bufs) { Long b = bufBand.get(st); return b == null ? qso.band : b; } }

    // ------------------------------------------------------------------ прийом

    /** Порція запису 12 кГц (відліки −1…1); wallMs — час першого відліку за годинником програми (з поправкою). */
    public void onAudio(float[] x, int off, int len, long wallMs) {
        if (!rxOn || x == null || len <= 0) return;
        long slot = cycle.slotMs();
        int per = (int) (slot * SR / 1000);
        int i = 0;
        while (i < len) {
            long t = wallMs + (long) i * 1000 / SR;
            long st = Math.floorDiv(t, slot) * slot;
            int pos = (int) ((t - st) * SR / 1000);
            float[] b;
            synchronized (bufs) {
                b = bufs.get(st);
                if (b == null) { b = new float[per]; bufs.put(st, b); bufBand.keySet().retainAll(bufs.keySet()); bufBand.put(st, qso.band); }
            }
            int n = Math.min(len - i, per - pos);
            if (n <= 0) { i++; continue; }
            System.arraycopy(x, off + i, b, pos, n);
            i += n;
        }
    }

    float[] buffer(long slotStart) { synchronized (bufs) { return bufs.get(slotStart); } }

    Cyc cyc(long st) {
        synchronized (cycs) {
            Cyc c = cycs.get(st);
            if (c == null) { c = new Cyc(st); cycs.put(st, c); }
            return c;
        }
    }

    /** Розшифровки циклу st, які ще не показані. */
    List<Rx> convert(List<Ft8Wsjt.Decode> res, Cyc c, boolean deepStage) { return convert(res, c, deepStage, qso.band); }

    List<Rx> convert(List<Ft8Wsjt.Decode> res, Cyc c, boolean deepStage, long band) {
        List<Rx> out = new ArrayList<Rx>();
        int seq = cycle.seq(c.start);
        String my = baseCall(qso.myCall);
        for (Ft8Wsjt.Decode d : res) {
            if (d.text == null) continue;
            Rx r = new Rx(d.text.trim(), d.snr, d.dt, d.freq, seq, band, deepStage || d.apType > 0);
            if (my.length() >= 3 && baseCall(r.from).equals(my)) continue; // власне відлуння
            Block bl = block;
            if (bl != null && bl.drop(r)) continue;
            if (c.shown.contains(r.text)) continue;
            out.add(r);
        }
        Filter f = filter;
        if (f != null) out = f.keep(out); // В4: неправдоподібне (ClockFix.plausible) не бачить ні екран, ні автомат QSO
        for (Iterator<Rx> i = out.iterator(); i.hasNext(); ) if (!c.shown.add(i.next().text)) i.remove();
        return out;
    }

    /** Відсів неправдоподібних декодів до c.all (App: ClockFix.plausible). */
    interface Filter { List<Rx> keep(List<Rx> l); }
    volatile Filter filter;

    /** Основний позивний без префікса/суфікса через «/» (найдовша частина з цифрою). */
    static String baseCall(String c) {
        if (c == null) return "";
        String s = c.trim().toUpperCase(Locale.ROOT).replace("<", "").replace(">", "");
        String best = "";
        for (String p : s.split("/")) if (p.matches(".*\\d.*") && p.length() > best.length()) best = p;
        return best.isEmpty() ? s : best;
    }

    boolean toMe(List<Rx> l) {
        if (qso.myCall.trim().length() < 3) return false;
        synchronized (l) { for (Rx r : l) if (qso.isMe(r.to)) return true; }
        return false;
    }

    void decode(final long st, final boolean full) {
        Runnable job = new Runnable() { public void run() { // В8: збій розшифровки (повна пам'ять, база, декодер) — у журнал, процес живе
            try { decodeNow(st, full); } catch (Throwable e) { Report.err("розшифровка", e); }
        } };
        if (syncDecode) job.run();
        else decExec().execute(job);
    }

    /** Д16 (20.11): один довгоживучий потік розшифровки замість нового щослота — плани FFT (ThreadLocal) не будуються щоразу наново.
     *  Черга FIFO; розшифровки й так ішли по одній (decLock). */
    private java.util.concurrent.ThreadPoolExecutor decExec;

    private synchronized java.util.concurrent.ThreadPoolExecutor decExec() {
        if (decExec == null) {
            java.util.concurrent.ThreadPoolExecutor e = new java.util.concurrent.ThreadPoolExecutor(1, 1, 60, java.util.concurrent.TimeUnit.SECONDS,
                    new java.util.concurrent.LinkedBlockingQueue<Runnable>(), new java.util.concurrent.ThreadFactory() {
                public Thread newThread(Runnable r) {
                    Thread th = new Thread(r, "ft8ua-decode");
                    th.setDaemon(true);
                    return th;
                }
            });
            e.allowCoreThreadTimeOut(true); // прийом вимкнено понад 60 с — потік і його буфери FFT звільняються
            decExec = e;
        }
        return decExec;
    }

    void decodeNow(long st, boolean full) {
        float[] b = buffer(st);
        if (b == null) return;
        Raw rw = raw;
        if (full && rw != null) try { rw.slot(st, b, cycle.ft4() ? Math.min(b.length, FT4_REC_MS * SR / 1000) : b.length, cycle.ft4()); } catch (Throwable ignored) { /* запис сирого звуку необов'язковий — декодування не зупиняти */ }
        Cyc c = cyc(st);
        long band = bandOf(st);
        synchronized (decLock) {
            long t0 = System.currentTimeMillis(); // В18: бюджет — від входу в decLock, не з черги за попереднім декодом
            List<Ft8Wsjt.Decode> res;
            String his = qso.haveTarget() ? qso.target() : "";
            if (cycle.ft4()) {
                if (dec4 == null) dec4 = new Ft4Wsjt();
                // 17.11: декодер сам копіює вхід (перші NMAX відліків) — окрема копія буфера не потрібна
                float[] x = b;
                dec4.ndepth = deep ? 3 : 2;
                dec4.nfqso = Math.round(qso.txHz);
                dec4.mycall = qso.myCall.trim();
                dec4.hiscall = his;
                dec4.apOn = dec4.mycall.length() >= 3;
                dec4.nQSOProgress = apProgress(his);
                dec4.deadline = t0 + FT4_BUDGET_MS;
                res = dec4.decode(x, 32767f);
            } else {
                // 17.11: decodeCycle сам копіює вхід у новий масив NMAX (решта — нулі), тож повний прохід бере буфер
                // без копії, а ранній — одну обрізану копію (до 13,2 с) замість двох; вхід декодера той самий до біта
                float[] x = full ? b : Arrays.copyOf(b, Math.min(b.length, EARLY_MS * SR / 1000));
                Ft8Wsjt d = dec8;
                boolean dp = full && deep;
                d.ndepth = dp ? 3 : 1;
                d.nfa = rxLo;
                d.nfqso = Math.round(qso.txHz);
                d.nftx = d.nfqso;
                d.mycall = qso.myCall.trim();
                d.hiscall = his;
                d.apOn = dp && d.mycall.length() >= 3;
                d.nQSOProgress = apProgress(his); // 13.11: справжній крок QSO (як у WSJT-X), а не завжди «рапорт»
                d.deadline = t0 + (full ? BUDGET_MS : EARLY_BUDGET_MS);
                d.a7On = dp;
                d.a7prev = dp ? a7Prev(st) : null;
                res = d.decodeCycle(x, 32767f);
            }
            boolean deepStage = full && !cycle.ft4();
            List<Rx> fresh = convert(res, c, deepStage, band);
            if (band != qso.band) { // В6: діапазон змінився під час розшифровки — не на екран, не в PSK Reporter, не автомату QSO
                Report.ev("Розшифровка слоту попереднього діапазону відкинута (" + fresh.size() + ")");
                return;
            }
            if (txSlot == st) fresh.clear(); // у свій цикл передачі на вході лише власний сигнал (VOX/монітор) — хибні «станції» на кшталт 2Z1FFS і хибний зсув годинника
            c.all.addAll(fresh);
            synchronized (heard) { heard.addAll(fresh); while (heard.size() > 300) heard.remove(0); }
            long ms = System.currentTimeMillis() - t0;
            Events ev = events;
            if (ev != null && (!fresh.isEmpty() || full)) ev.decoded(st, fresh, new ArrayList<Rx>(c.all), full || cycle.ft4(), ms);
            boolean fin = full || cycle.ft4();
            if (!fin && c.all.isEmpty()) return; // порожній ранній прохід не «закриває» цикл
            if (!c.parsed || (fin && !c.hadToMe && toMe(fresh))) {
                c.parsed = true;
                c.hadToMe = c.hadToMe || toMe(c.all);
                sequence(c, fin);
            }
        }
    }

    ArrayList<Ft8Wsjt.A7> a7Prev(long st) {
        Cyc c;
        synchronized (cycs) { c = cycs.get(st - 2 * cycle.slotMs()); }
        ArrayList<Ft8Wsjt.A7> out = new ArrayList<Ft8Wsjt.A7>();
        if (c == null) return out;
        synchronized (c.all) {
            for (Rx r : c.all) if (!r.text.contains("<")) out.add(new Ft8Wsjt.A7(r.text, r.freqHz, r.dt));
        }
        return out;
    }

    /** Крок QSO за розшифровками циклу; зміна — перезапуск передачі, якщо від початку слоту не більше 2 с. */
    synchronized void sequence(Cyc c, boolean fin) {
        String t0 = qso.target();
        int o0 = qso.order();
        List<Rx> l;
        synchronized (c.all) { l = new ArrayList<Rx>(c.all); }
        if (l.isEmpty() && !fin) return;
        qso.onCycle(cycle.seq(c.start), l);
        boolean changed = o0 != qso.order() || !String.valueOf(t0).equals(String.valueOf(qso.target()));
        if (!changed || !qso.activated()) return;
        long now = cycle.now();
        long st = cycle.startOf(now);
        if (txSlot == st && cycle.inSlot(now) < 2000) {
            stopAudio();
            txSlot = Long.MIN_VALUE; // tick() почне передачу заново з новим текстом
        }
    }

    // ------------------------------------------------------------------ час

    /** Виклик з таймера оболонки (20–50 мс). */
    public void tick() {
        long now = cycle.now();
        long slot = cycle.slotMs();
        long st = cycle.startOf(now), in = now - st;
        // розшифровка
        if (cycle.ft4()) {
            Cyc c = cyc(st);
            if (in >= FT4_REC_MS + 50 && !c.full && buffer(st) != null) { c.full = true; decode(st, true); }
        } else {
            Cyc c = cyc(st);
            if (in >= EARLY_MS + 50 && !c.early && buffer(st) != null) { c.early = true; decode(st, false); }
            Cyc p = cyc(st - slot);
            if (in >= 300 && !p.full && buffer(st - slot) != null) { p.full = true; decode(st - slot, true); }
        }
        txTick(now, st, in);
    }

    synchronized void txTick(long now, long st, long in) {
        if (playing && now >= endAt) { if (!tuning) Report.ev(String.format(java.util.Locale.ROOT, "TX час: звук з %+.2f с слота, %.1f с, кінець %+.2f с", (playStart - playSlot) / 1000.0, (now - playStart) / 1000.0, (now - playSlot) / 1000.0).replace('.', ',')); stopAudio(); setPtt(false); notifyTx(false); tuning = false; }
        if (!pttOn && !playing && txWave != null && now >= pttAt) setPtt(true); // PTT за «Затр. PTT» до звуку
        if (pttOn && !playing && txWave != null && now >= playAt) {
            if (!tuning && now - playAt > LATE_MS) { // В2: таймер стояв (база, GC) — не залазити в слот кореспондента
                Report.ev("TX пропущено: запізнення " + (now - playAt) + " мс");
                qso.txSkipped();
                stopTx();
                return;
            }
            float[] w = txWave;
            txWave = null;
            out.play(w);
            playing = true;
            playStart = cycle.now(); playSlot = cycle.startOf(playStart);
            endAt = cycle.now() + Math.round(w.length * 1000.0 / out.rate()) + 50; // від фактичного старту
        }
        if (tuning) return;
        if (!qso.activated()) { if (pttOn || txWave != null) stopTx(); return; }
        if (txSlot == st || cycle.seq(now) != qso.mySeq() || in >= 2500) { idlePtt(); return; }
        String text = qso.nextTx();
        if (text == null) { idlePtt(); return; }
        int[] tones;
        float[] w;
        if (cycle.ft4()) {
            tones = Ft4Wsjt.tones(text);
            if (tones == null) { idlePtt(); return; }
            w = Ft4Wsjt.wave(tones, qso.txHz, out.rate());
        } else {
            Ft8Tx.Prepared p = Ft8Tx.prepare(new Msg77(), text);
            if (!p.ok()) { idlePtt(); return; }
            if (!p.sent.trim().equals(text.trim())) Report.ev("TX: в ефір іде «" + p.sent.trim() + "» замість «" + text.trim() + "»"); // В3: обрізане видно в журналі
            w = Ft8Tx.wave(p.tones, qso.txHz, out.rate());
        }
        txSlot = st;
        txText = text;
        txWave = w;
        playAt = Math.max(now + (pttOn ? 0 : pttDelayMs), st + Math.max(txDelayMs, pttDelayMs));
        pttAt = playAt - pttDelayMs;
        if (!pttOn && now >= pttAt) setPtt(true);
        notifyTx(true);
    }

    /**
     * 17.11: PTT увімкнено, але грати нічого (перезапуск з {@link #sequence} зупинив звук, а новий крок у цьому слоті
     * не передається: інша черговість, nextTx() == null) — відпустити PTT. Раніше PTT лишався без звуку до наступної
     * передачі, і Guards.txLimit обривав її як «довшу за слот» (журнал 17.11 08:35:29–08:35:46).
     */
    void idlePtt() { if (pttOn && !playing && txWave == null) { setPtt(false); notifyTx(false); } }

    void notifyTx(boolean on) { Events ev = events; if (ev != null) ev.tx(txText, on); }

    void setPtt(boolean on) { pttOn = on; if (ptt != null) ptt.ptt(on); }

    void stopAudio() { if (playing) out.stop(); playing = false; txWave = null; }

    /** Тон для налаштування потужності/ALC на частоті TX (передача в ефір, лише з кнопки користувача). */
    public synchronized void tune(long ms) {
        stopTx();
        int rate = out.rate();
        int n = (int) (rate * ms / 1000);
        float[] w = new float[n];
        double ph = 0, dp = 2 * Math.PI * qso.txHz / rate;
        int ramp = rate / 100;
        for (int i = 0; i < n; i++) {
            float a = i < ramp ? i / (float) ramp : i > n - ramp ? (n - i) / (float) ramp : 1f;
            w[i] = (float) Math.sin(ph) * a;
            ph += dp;
        }
        long now = cycle.now();
        txSlot = cycle.startOf(now); // не починати ще й повідомлення в цьому слоті
        txText = "TUNE";
        tuning = true;
        txWave = w;
        playAt = now + pttDelayMs;
        pttAt = now;
        setPtt(true);
        notifyTx(true);
    }

    /** Зупинити передачу (кнопка «Стоп», зміна діапазону, аварійне). */
    public synchronized void stopTx() {
        tuning = false;
        boolean was = pttOn || txWave != null;
        stopAudio();
        if (pttOn) setPtt(false);
        if (was) notifyTx(false);
    }

    public synchronized boolean transmitting() { return pttOn; }
    public synchronized boolean tuningNow() { return tuning; }
    public synchronized String txText() { return txText; }

    public void close() { stopTx(); dec8.close(); if (dec4 != null) dec4.close(); }

    /** Крок QSO для AP-декодування (WSJT-X nQSOProgress: 0 CQ, 1 відповів локатором, 2 рапорт, 3 R+рапорт, 4 RRR/RR73, 5 73). */
    int apProgress(String his) {
        if (his.length() < 3) return 0;
        int o = qso.order();
        return o >= 1 && o <= 5 ? o : 0;
    }
}
