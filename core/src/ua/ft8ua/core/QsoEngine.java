package ua.ft8ua.core;

import java.util.*;

/**
 * Автомат QSO ядра FT8UA 2.0: кроки 1–6, відповіді, «без відповіді», кінець QSO, запис у журнал, автопілот.
 * Поведінка — як у 1.0.x (специфікація claude/ft8ua_2_spec_qso.md); код власний.
 * Потоки: стан змінюють лише synchronized-методи (монітор автомата — найглибший: під ним не брати app/station/decLock).
 */
public final class QsoEngine {

    /** Що автомату треба знати ззовні (журнал, фільтри, країни, PSK) — оболонка підставляє своє, тести — заглушки. */
    public interface Env {
        long now();
        boolean excluded(String call);              // фільтр країн / префіксів / виключені позивні
        default boolean contHidden(String call) { return false; } // прихований континент — автопілот не кличе
        default boolean huntSkip(String call) { return false; }    // полювання: не з обраних країн/префіксів — автопілот не кличе й не відповідає
        boolean worked(String call);                 // уже є QSO з цим позивним (на цьому діапазоні — як у 1.0)
        boolean workedOtherBand(String call);        // QSO з ним були на інших діапазонах
        boolean workedTodayOnBand(String call);      // сьогодні на поточному діапазоні вже було
        String continent(String call);               // null — невідомо
        long heardMeAt(String call);                 // коли PSK Reporter бачив, що він мене чув; 0 — ні
        default int rarity(String call) { return -1; } // B5: 4 нова країна, 3 нова на діапазоні, 2 сьогодні ще ні, 1 новий позивний, 0 уже є
        default int heardSnr(String call) { return -99; } // найкращий SNR, з яким він чув мене за 15 хв (PSK); -99 — не чув
        String gridOf(String call);                  // локатор з історії; "" — невідомо
        boolean loggedRecently(String call, long band, String mode, long now); // захист від дублів (журнал, 10 хв)
        void logQso(Qso q);
        default boolean contestDupe(String call) { return false; } // змагання: уже є в журналі змагань на цьому діапазоні
    }

    /** Запис QSO для журналу. */
    public static final class Qso {
        public long start, end, band;
        public String myCall, myGrid, call, grid, mode;
        public int sent, rcvd, txHz;
        public boolean saved;
        /** Змагання: номери й RST обміну (0 / "" — не змагання). */
        public int stx, srx;
        public String rstS = "", rstR = "", xr = ""; // xr — прийнятий обмін без RST («0007» / «MA»)
        @Override public String toString() { return call + " " + grid + " s" + sent + " r" + rcvd + " " + mode + " " + band; }
    }

    // ---------------------------------------------------------------- налаштування
    public String myCall = "", myGrid = "", modifier = "", mode = "FT8";
    public long band = 14074000;
    public int noReplyLimit = 0, priority = 0;
    public volatile boolean autopilot = false, apHeard = true, syncFreq = false;
    /** Режим змагань (FT Roundup, як у WSJT-X): обмін «RST + номер», наскрізна нумерація, CQ з назвою змагань. */
    public volatile boolean contest = false;
    public volatile String contestName = "UKR";
    public volatile int contestNo = 1;
    int sentNo = 0, rcvdNo = 0;
    String rcvdRst = "", rcvdEx = ""; // rcvdEx — прийнятий обмін без RST: «0007» або штат/провінція «MA» (FT Roundup)
    /** RST за рівнем сигналу: 5x9, x = 2…9 (як у WSJT-X). */
    static String rst(int snr) { int x = Math.max(2, Math.min(9, (snr + 36) / 6)); return "5" + x + "9"; }
    String exch() { if (sentNo <= 0) sentNo = contestNo; return rst(targetSnr) + " " + String.format(Locale.ROOT, "%04d", sentNo); }
    /** Ліміти автопілота (1.0): QSO з моменту ввімкнення, CQ поспіль без відповіді. */
    public volatile int apQso = 0, cqStreak = 0;
    public float txHz = 1500;
    public static final long DUPE_MS = 10 * 60 * 1000L;

    final Env env;

    public QsoEngine(Env env) { this.env = env; }

    // ---------------------------------------------------------------- стан
    String target = "CQ";
    float targetHz; int targetSeq, targetSnr;
    int order = 6, mySeq = 0;
    int txN; // Н7 (23.11): скільки разів поточний крок справді пішов в ефір (пізній клік — 73/RR73 ще не передано, CQ не можна)
    int sentTarget = -100, rcvdTarget = -100, sendReport = 0, receivedReport = 0; boolean gotReport; // В5: рапорт від цілі прийнято
    public int noReplyCount = 0;
    boolean activated = false, freeText = false;
    long startTime = 0;
    private int rr73Miss = 0; private String rr73Call = "";
    final Map<String, Qso> records = new LinkedHashMap<String, Qso>();
    final Map<String, Long> loggedAt = new HashMap<String, Long>();
    /** Історія (прийняті повідомлення «мені/від мене» і мої передачі) — для звітів у записі QSO. */
    final ArrayList<Rx> history = new ArrayList<Rx>();
    @SuppressWarnings({"unchecked", "rawtypes"}) final ArrayList<Rx>[] lastBySeq = new ArrayList[]{new ArrayList<Rx>(), new ArrayList<Rx>()};
    final long[] lastBySeqAt = {0, 0};
    final Map<String, Long> tried = new HashMap<String, Long>();
    final Map<String, Integer> triedN = new HashMap<String, Integer>();
    final AutoPick noAnswer = new AutoPick(); // Ж2
    final Map<String, long[]> lastSnr = Collections.synchronizedMap(new HashMap<String, long[]>()); // читає й HeardWeak (інший потік)
    String myContinent = null;

    public synchronized String target() { return target; }
    /** B7: скільки циклів поспіль ціль повторює попереднє повідомлення (нашого не прийняла); 0 — QSO іде. */
    volatile int theyRepeat;
    public int theyRepeat() { return theyRepeat; }
    public void theyRepeatReset() { theyRepeat = 0; }
    public synchronized int order() { return order; }
    public synchronized int mySeq() { return mySeq; }
    public synchronized boolean activated() { return activated; }
    /** QSO триває: передачу ввімкнено, ціль є, кроки 1–5. */
    public synchronized boolean running() { return activated() && haveTarget() && order <= 5; }
    public synchronized boolean haveTarget() { return target != null && !target.equals("CQ"); }

    // ---------------------------------------------------------------- позивні
    /** Короткий позивний: для складного — найдовша частина між «/». */
    static String shortCall(String c) {
        if (c == null) return "";
        if (!c.contains("/")) return c;
        String best = "";
        for (String p : c.split("/")) if (p.length() > best.length()) best = p;
        return best;
    }

    int lim() { return noReplyLimit == 0 && autopilot ? 5 : noReplyLimit; } // «без ліміту» з автопілотом — 5; налаштування не перетирається
    boolean isMe(String call) {
        if (call != null && myCall.length() > 0) for (String p : call.replace("<", "").replace(">", "").trim().split("/")) if (p.equalsIgnoreCase(shortCall(myCall))) return true; // цілий позивний: UR5EU ≠ UR5EUA
        return false;
    }

    /** «Від цілі»: для цілі з «/» — відправник міститься в ній (JTDX обрізає), інакше точний збіг. */
    static boolean fromTarget(String from, String target) {
        if (from == null || target == null || from.isEmpty()) return false;
        return target.contains("/") ? target.contains(from) : from.equals(target);
    }

    public boolean txBlocked() { return myCall.trim().length() < 3 || !Locator.isGrid(myGrid.trim()); }

    /** Увімкнути/вимкнути передачу; без позивного й локатора — не вмикається (як 1.0). */
    public synchronized boolean setActivated(boolean on) {
        return activated = on && !txBlocked();
    }

    // ---------------------------------------------------------------- тексти кроків
    public static String snrText(int snr) { return (snr >= 0 ? "+" : "-") + String.format(Locale.ROOT, "%02d", Math.abs(snr)); }

    String grid4() { String g = myGrid.trim().toUpperCase(Locale.ROOT); return g.length() >= 4 ? g.substring(0, 4) : g; }

    /** Текст кроку (1…6) для поточної цілі. */
    public synchronized String textFor(int o) {
        if (contest) switch (o) {
            case 1: case 2: return target + " " + myCall + " " + exch(); // у змаганнях локатор не передаємо — одразу обмін
            case 3: return target + " " + myCall + " R " + exch();
            case 4: return target + " " + myCall + " RR73";
            case 5: return target + " " + myCall + " 73";
            default: return "CQ " + (contestName.trim().isEmpty() ? "" : contestName.trim().toUpperCase(Locale.ROOT) + " ") + myCall + " " + grid4();
        }
        { String ns = TxText.nonStd(o, haveTarget() ? target : "", myCall, targetSnr); if (ns != null) return ns; } // В3: складені/нестандартні — у <…>
        switch (o) {
            case 1: return target + " " + myCall + " " + grid4();
            case 2: return target + " " + myCall + " " + snrText(targetSnr);
            case 3: return target + " " + myCall + " R" + snrText(targetSnr);
            case 4: case 5: return target + " " + myCall + (o == 4 ? " RR73" : " 73");
            default: return "CQ " + (modifier.trim().isEmpty() ? "" : modifier.trim().toUpperCase(Locale.ROOT) + " ") + myCall + " " + grid4();
        }
    }

    /**
     * Що передати в мій слот (null — передача вимкнена). Фіксує час початку QSO (кроки 1/2 — щоразу, інакше перший раз)
     * і звіт, який я дав (кроки 2/3), як 1.0.
     */
    public synchronized String nextTx() {
        if (!activated) return null;
        long now = env.now();
        if (order == 1 || order == 2) startTime = now;
        if (startTime == 0) startTime = now;
        if (order == 2 || order == 3) sentTarget = targetSnr;
        String t = textFor(order);
        if (t != null) txN++;
        if (t != null) { if (t.trim().toUpperCase(java.util.Locale.ROOT).startsWith("CQ ")) cqStreak++; else if (t.trim().length() > 0) cqStreak = 0; }
        history.add(new Rx(t, 0, 0, txHz, mySeq, band, false));
        trimHistory();
        return t;
    }

    /** Слот пропущено через запізнення: текст у ефір не пішов (24.11). */
    synchronized void txSkipped() { if (txN > 0) txN--; }

    private void trimHistory() { while (history.size() > 200) history.remove(0); }

    // ---------------------------------------------------------------- керування
    void resetReports() { sentTarget = -100; rcvdTarget = -100; sendReport = 0; receivedReport = 0; gotReport = false; } // В5: і запасні, і ознака

    void setOrder(int o) {
        if (o != order) txN = 0;
        order = o;
        if (o == 1) resetReports();
        if (o == 4 || o == 5) updateRecord(o);
    }

    /** generateFun: новий набір кроків — лічильник «без відповіді» з нуля, підстановка відомого SNR замість 0. */
    void regen() {
        noReplyCount = 0;
        if (targetSnr == 0 && haveTarget()) {
            long[] v = lastSnr.get(target);
            if (v != null && env.now() - v[1] < 5 * 60 * 1000L && v[0] != 0) targetSnr = (int) v[0];
        }
        setOrder(order);
    }

    /** setTransmit: нова ціль (order -1 — за останнім словом extra: +1, після 73 — крок 1). */
    void setTransmit(String call, float hz, int seq, int snr, int o, String extra) {
        startTime = 0;
        if (!call.equals(target)) { sentNo = 0; rcvdNo = 0; rcvdRst = ""; rcvdEx = ""; resetReports(); } // В5: рапорти попередньої станції — не цій // номер для нової станції — наступний; для тієї ж — не змінюється
        target = call;
        targetHz = hz == 0 ? txHz : hz;
        targetSeq = seq;
        targetSnr = snr;
        if (o == -1) { o = Rx.orderOf(extra) + 1; if (o == 6) o = 1; }
        order = o; txN = 0;
        if (syncFreq) txHz = targetHz;
        int was = mySeq;
        mySeq = (seq + 1) % 2;
        if (was != mySeq) Report.ev("Слот TX → " + (mySeq == 0 ? "парний (00/30)" : "непарний (15/45)") + ": " + ("CQ".equals(call) ? "CQ" : "відповідь " + call) + (autopilot ? " [автопілот]" : ""));
        regen();
    }

    /** Загальний виклик (CQ) з наступного слоту: nowSeq — поточний слот. */
    public synchronized void cq(int nowSeq) {
        if (txBlocked()) return;
        setTransmit("CQ", txHz, nowSeq, 0, 6, "");
    }

    /** resetToCQ: на CQ без зміни слоту. */
    void resetToCQ() {
        theyRepeat = 0;
        if (txBlocked()) return;
        resetReports();
        order = 6;
        target = "CQ";
        regen();
    }

    /** 27.11 (тестер): «Після QSO — зупинити передачу». Кінець QSO або вичерпані виклики без автопілота: на CQ, але TX вимкнено. */
    public boolean stopAfterQso;

    void endQso() { resetToCQ(); stopIfAsked(); }

    void stopIfAsked() { if (stopAfterQso && !autopilot && activated) { activated = false; Report.ev("QSO завершено — передачу вимкнено (Опції: «Після QSO»)"); } }

    /** Користувач обрав повідомлення: CQ — крок 1; мені — наступний крок; іншим — крок 1. */
    public synchronized void callStation(Rx m) {
        if (m == null || m.from.isEmpty()) return;
        if (isMe(m.from)) { // Н1 (23.11): свій рядок у «Виклику» — повторити цей крок тій самій станції (не кликати себе)
            if (m.isCQ() || m.to.length() < 3) { cq((m.seq + 1) % 2); return; }
            int ow = m.order();
            int rp = ow == 2 || ow == 3 ? Rx.reportOf(m.extra) : -100; // 24.11: рапорт — з того рядка; іншій станції не даємо рапорт поточної цілі (0 — regen візьме lastSnr)
            setTransmit(m.to, txHz, (m.seq + 1) % 2, rp != -100 ? rp : m.to.equals(target) ? targetSnr : 0, ow < 1 || ow > 5 ? 1 : ow, "");
            return;
        }
        int o = m.isCQ() ? 1 : isMe(m.to) ? next(m.order()) : 1;
        if (o == 1) resetReports();
        setTransmit(m.from, m.freqHz, m.seq, m.snr, o, m.extra);
    }

    static int next(int ord) { return ord <= -1 || ord >= 5 ? 1 : ord + 1; } // Д6: крок у відповідь; невідомий хвіст (−1) і 73 — крок 1, як callStation
    public synchronized void setFreeText(boolean on) { freeText = on; }

    /** Кнопка «CQ»: на загальний виклик без зміни слоту (resetToCQ 1.0). */
    public synchronized void toCq() { resetToCQ(); }

    /** Вибір кроку вручну (1…6), як натиск на рядок списку кроків 1.0. */
    public synchronized void setStep(int o) { if (o >= 1 && o <= 6 && (haveTarget() || o == 6)) { setOrder(o); noReplyCount = 0; } }

    /** Перемкнути свій слот (парний/непарний). */
    public synchronized void toggleSlot() { mySeq = 1 - mySeq; Report.ev("Слот TX → " + (mySeq == 0 ? "парний (00/30)" : "непарний (15/45)") + ": вручну"); }

    /** Звіти поточного QSO: [дав, отримав] (−100 — ще немає). */
    public synchronized int[] reports() { return new int[]{sentTarget, rcvdTarget}; }

    // ---------------------------------------------------------------- журнал
    void updateRecord(int o) {
        if (!haveTarget()) return;
        Qso r = records.get(target);
        if (r == null) {
            r = new Qso();
            r.start = startTime;
            r.call = target;
            r.grid = env.gridOf(target);
            records.put(target, r);
        }
        switch (o) {
            case 1:
                r.grid = env.gridOf(target);
                r.sent = sentTarget != -100 ? sentTarget : sendReport;
                if (r.saved) records.remove(target);
                break;
            case 2:
            case 3:
                r.sent = sentTarget != -100 ? sentTarget : sendReport;
                r.rcvd = rcvdTarget != -100 ? rcvdTarget : receivedReport;
                if (r.saved) records.remove(target);
                break;
            case 4:
            case 5:
                long now = env.now();
                Long t = loggedAt.get(key(target));
                boolean dupe = (t != null && now - t < DUPE_MS) || env.loggedRecently(target, band, mode, now);
                if (dupe) r.saved = true;
                if (!r.saved) { complete(r); r.saved = true; }
                break;
            default:
                break;
        }
    }

    String key(String call) { return call + "|" + band + "|" + mode; }

    synchronized void complete(Qso r) { // history — лише під монітором (onCycle/nextTx додають, trimHistory видаляє)
        long now = env.now(); String grid = env.gridOf(target); boolean sent = false;
        if (startTime == 0) startTime = now;
        for (int i = history.size() - 1; i >= 0; i--) {
            Rx m = history.get(i);
            int o = Rx.orderOf(m.extra);
            if ((o == 2 || o == 3) && m.from.equals(target) && isMe(m.to)) { rcvdTarget = Rx.reportOf(m.extra); if (rcvdTarget == -100) receivedReport = m.snr; gotReport = true; break; }
        }
        for (int i = history.size() - 1; i >= 0; i--) {
            Rx m = history.get(i);
            int o = Rx.orderOf(m.extra);
            if ((o == 2 || o == 3) && m.to.equals(target) && isMe(m.from)) { sentTarget = Rx.reportOf(m.extra); sent = true; break; }
        }
        if (!gotReport || !sent) { Report.ev("QSO з " + target + " не записано: обміну рапортами не було"); return; } // В5: хибне чи запізніле RR73/R-рапорт
        Qso q = new Qso();
        q.start = startTime; q.end = now; q.myCall = myCall; q.myGrid = grid4(); q.call = target; q.grid = grid;
        q.sent = sentTarget != -100 ? sentTarget : sendReport;
        q.rcvd = rcvdTarget != -100 ? rcvdTarget : receivedReport;
        q.mode = mode; q.band = band; q.txHz = Math.round(txHz);
        if (contest) {
            if (rcvdEx.isEmpty()) for (int i = history.size() - 1; i >= 0; i--) { Rx m = history.get(i); if (m.from.equals(target) && isMe(m.to) && !Rx.exchOf(m.extra).isEmpty()) { rcvdNo = Rx.serialOf(m.extra); rcvdEx = Rx.exchOf(m.extra); rcvdRst = Rx.rstOf(m.extra); break; } }
            q.stx = sentNo > 0 ? sentNo : contestNo; q.srx = rcvdNo; q.xr = rcvdEx; q.rstS = rst(targetSnr); q.rstR = rcvdRst;
            contestNo = Math.max(contestNo, q.stx) + 1; sentNo = 0;
        }
        loggedAt.put(key(target), now);
        if (autopilot) apQso++;
        env.logQso(q);
    }

    // ---------------------------------------------------------------- цикл
    /**
     * Розшифровки одного циклу слоту seq (після його кінця). Свій слот передачі ігнорується, порожній цикл —
     * окреме правило (п. 6 специфікації).
     */
    public synchronized void onCycle(int seq, List<Rx> msgs) {
        if (msgs != null) { // DXpedition «UT3UTX RR73; W9XYZ <DX> -11»: для нас це RR73 від DX-станції
            List<Rx> add = null;
            for (Rx m : msgs) if (!m.to2.isEmpty() && isMe(m.to2)) {
                String f = !m.from.isEmpty() ? m.from : haveTarget() ? target : "";
                if (f.isEmpty()) continue;
                if (add == null) add = new java.util.ArrayList<Rx>(msgs);
                add.add(new Rx(m.to2 + " " + f + " RR73", m.snr, m.dt, m.freqHz, m.seq, m.band, m.weak));
            }
            if (add != null) msgs = add;
        }
        long now = env.now();
        if (msgs != null && !msgs.isEmpty()) {
            if (seq == 0 || seq == 1) { lastBySeq[seq] = new ArrayList<Rx>(msgs); lastBySeqAt[seq] = now; }
            for (Rx m : msgs) {
                if (m.from.length() >= 3 && m.snr != 0) lastSnr.put(m.from, new long[]{m.snr, now});
                if (isMe(m.to) || isMe(m.from)) history.add(m);
            }
            trimHistory();
        }
        if (!activated || freeText) return;
        if (msgs == null || msgs.isEmpty()) { silent(seq); return; }
        if (seq == mySeq) return;
        parse(new ArrayList<Rx>(msgs));
        if (order == 4 && seq != mySeq && txN > 0) {
            boolean heard = false;
            for (Rx m : msgs) if (m.from.equals(target) && isMe(m.to)) { heard = true; break; }
            rr73Tick(heard);
        }
    }

    boolean rr73Tick(boolean heard) {
        if (!target.equals(rr73Call)) { rr73Call = target; rr73Miss = 0; }
        if (heard) { rr73Miss = 0; return false; }
        rr73Miss++;
        if (rr73Miss < 2) return false;
        rr73Miss = 0;
        rr73Call = "";
        if (!newTarget(new ArrayList<Rx>())) endQso();
        return true;
    }

    void silent(int seq) {
        if (seq == mySeq) return;
        if (order == 6) return;
        if (order == 5) { if (txN > 0) endQso(); return; } // Н7: 73 ще не передано — спершу передати
        if (order == 4 && txN == 0) return;
        if (order == 4 && rr73Tick(false)) return;
        noReplyCount++;
        if (lim() > 0 && noReplyCount >= lim()) {
            gaveUp();
            if (!newTarget(new ArrayList<Rx>())) endQso();
        } else if (lim() == 0 && order == 4 && noReplyCount > 20) endQso();
    }

    void gaveUp() { if (haveTarget() && order == 1) noAnswer.mark(target, env.now()); } // Ж2: вичерпано виклики, ціль жодного разу не відповіла

    boolean excludedMsg(Rx m) { return m.seq == mySeq || m.band != band || env.excluded(m.from); }

    int targetOrderFrom(List<Rx> msgs) {
        for (int i = msgs.size() - 1; i >= 0; i--) {
            Rx m = msgs.get(i);
            if (m.seq == mySeq) continue;
            if (isMe(m.to) && fromTarget(m.from, target)) {
                int o = Rx.orderOf(m.extra);
                if (contest && !Rx.exchOf(m.extra).isEmpty()) { rcvdNo = Rx.serialOf(m.extra); rcvdEx = Rx.exchOf(m.extra); rcvdRst = Rx.rstOf(m.extra); }
                if (o == 2 || o == 3) {
                    receivedReport = Rx.reportOf(m.extra);
                    rcvdTarget = receivedReport; gotReport = true;
                    if (receivedReport == -100) receivedReport = m.snr;
                }
                sendReport = m.snr;
                int ord = m.order();
                if (ord != -1) return ord;
            }
        }
        return -1;
    }

    void parse(List<Rx> msgs) {
        if (myCall.length() < 3 || msgs.isEmpty()) return;
        if (msgs.get(0).seq == mySeq) return;
        if (autopilot && haveTarget() && order >= 1 && order <= 4) { // B2: ціль почала QSO з іншим — одразу відпустити (не чекати ліміту викликів)
            String other = QsoScan.busyWith(this, msgs);
            if (other != null) {
                Report.ev("Автопілот: " + target + " працює з " + other + " — відпускаю");
                if (!newTarget(msgs)) resetToCQ();
                return;
            }
        }
        int newOrder = targetOrderFrom(msgs);
        if (newOrder != -1) theyRepeat = newOrder + 1 == order && order >= 2 && order <= 4 ? theyRepeat + 1 : 0; // B7: прислав те саме, що й минулого разу
        if (newOrder != -1) noReplyCount = 0;
        updateRecord(newOrder);
        if (newOrder == 5 || (order == 5 && newOrder == -1 && txN > 0)
                || (order == 4 && lim() > 0 && noReplyCount > lim() * 2)
                || (order == 4 && QsoScan.callsMe(this, msgs) > 1)
                || (order == 4 && lim() == 0 && noReplyCount > 20)) {
            endQso();
            callsMe(msgs);
            setOrder(order);
            return;
        }
        if (newOrder != -1) {
            if (newOrder == 1 || newOrder == 2) { resetReports(); regen(); }
            setOrder(newOrder + 1);
            return;
        }
        if (callsMe(msgs)) return;
        if (order == 6) { callsMe(msgs); return; }
        boolean anyStrong = false;
        for (Rx m : msgs) if (!m.weak) { anyStrong = true; break; }
        if (anyStrong) noReplyCount++;
        if (lim() > 0 && noReplyCount >= lim()) {
            gaveUp();
            if (!newTarget(msgs)) { order = 6; target = "CQ"; stopIfAsked(); }
            regen();
        }
    }

    /** checkCQMeOrFollow: хтось кличе мене (спершу — ціль), інакше автопілот. Рідний «автовиклик стежених» вимкнено. */
    boolean callsMe(List<Rx> msgs) {
        for (int i = msgs.size() - 1; i >= 0; i--) {
            Rx m = msgs.get(i);
            if (excludedMsg(m)) continue;
            if (isMe(m.to) && m.from.equals(target) && !m.extra.trim().equals("73")) {
                setTransmit(m.from, m.freqHz, m.seq, m.snr, next(m.order()), m.extra);
                return true;
            }
        }
        // B5: кличуть кілька — найрідкісніший (нова країна > нова на діапазоні > сьогодні ще ні > новий позивний), далі сильніший, далі новіший
        Rx best = null;
        int bestR = Integer.MIN_VALUE, bestS = Integer.MIN_VALUE;
        for (int i = msgs.size() - 1; i >= 0; i--) {
            Rx m = msgs.get(i);
            if (excludedMsg(m) || (autopilot && env.huntSkip(m.from))) continue; // полювання: іншим автопілот не відповідає
            if (isMe(m.to) && !m.extra.trim().equals("73")) {
                int r = env.rarity(m.from);
                if (best == null || r > bestR || (r == bestR && m.snr > bestS)) { best = m; bestR = r; bestS = m.snr; }
            }
        }
        if (best != null) {
            setTransmit(best.from, best.freqHz, best.seq, best.snr, next(best.order()), best.extra);
            return true;
        }
        return autopilotStart(msgs);
    }

    // ---------------------------------------------------------------- автопілот
    boolean autopilotStart(List<Rx> msgs) {
        if (!autopilot || !activated) return false;
        if (haveTarget()) return false;
        Rx m = pick(candidates(msgs), null);
        if (m == null) return false;
        start(m);
        return true;
    }

    /** getNewTargetCallsign: без автопілота — нікого (на CQ); з автопілотом — найкраща інша станція. */
    boolean newTarget(List<Rx> msgs) {
        if (!autopilot) return false;
        if (!activated) {
            for (int i = msgs.size() - 1; i >= 0; i--) {
                Rx m = msgs.get(i);
                if (m.band != band || !m.isCQ() || env.huntSkip(m.from) || noAnswer.recent(m.from, env.now())) continue;
                if (!m.from.equals(target) && !env.worked(m.from)) { order = 1; target = m.from; return true; }
            }
            return false;
        }
        Rx m = pick(candidates(msgs), haveTarget() ? target : null);
        if (m == null) return false;
        start(m);
        return true;
    }

    List<Rx> candidates(List<Rx> msgs) {
        ArrayList<Rx> out = new ArrayList<Rx>();
        if (msgs != null) out.addAll(msgs);
        long now = env.now();
        for (int k = 0; k < 2; k++) {
            if (now - lastBySeqAt[k] > 20000) continue;
            if (msgs != null && !msgs.isEmpty() && msgs.get(0).seq == k) continue;
            out.addAll(lastBySeq[k]);
        }
        return out;
    }

    int heardBonus(String call, long now) {
        if (!apHeard) return 0;
        long t = env.heardMeAt(call);
        if (t <= 0) return 0;
        long a = Math.max(0, now - t);
        if (a > 24L * 3600 * 1000) return 0;
        int b = (int) Math.round(400.0 / (1.0 + a / 1800000.0));
        // 13.11 (автор: «цей фактор + бонус PSK»): чув нас сильно й нещодавно — шанс відповіді найвищий
        int snr = env.heardSnr(call);
        if (snr >= -15) b += Math.min(450, 300 + 10 * (snr + 15));
        return b;
    }

    boolean modifierAllows(Rx m, String theirCont) {
        if (myContinent == null && m.modifier != null && !m.modifier.trim().isEmpty()) myContinent = env.continent(myCall);
        return AutoPick.modifierAllows(m.modifier, myContinent, theirCont);
    }

    Rx pick(List<Rx> msgs, String exclude) {
        long now = env.now();
        Map<String, Set<String>> callers = new HashMap<String, Set<String>>();
        ArrayList<Rx> all = new ArrayList<Rx>(msgs);
        for (int k = 0; k < 2; k++) if (now - lastBySeqAt[k] < 35000) all.addAll(lastBySeq[k]);
        for (Rx q : all) {
            if (q.isCQ() || q.to.length() < 3 || q.from.isEmpty() || isMe(q.from)) continue;
            Set<String> s = callers.get(q.to);
            if (s == null) { s = new HashSet<String>(); callers.put(q.to, s); }
            s.add(q.from);
        }
        if (myContinent == null) myContinent = env.continent(myCall);
        Rx best = null;
        int bestScore = Integer.MIN_VALUE;
        for (Rx m : msgs) {
            if (!m.isCQ()) continue;
            String call = m.from;
            if (call.length() < 3 || call.contains("<") || call.contains("...")) continue;
            if (exclude != null && call.equals(exclude)) continue;
            if (m.band != band || isMe(call) || env.excluded(call) || env.contHidden(call) || env.huntSkip(call)) continue;
            if (contest ? env.contestDupe(call) : (env.worked(call) || env.workedTodayOnBand(call))) continue; // змагання: пропускаємо лише повтори в журналі змагань
            Long t = tried.get(call);
            Integer tn = triedN.get(call);
            long pause = 15 * 60 * 1000L * Math.min(8, tn == null ? 1 : Math.max(1, tn));
            if ((t != null && now - t < pause) || noAnswer.recent(call, now)) continue; // Ж2: і хто щойно не відповів на всі виклики
            String cont = env.continent(call);
            if (!modifierAllows(m, cont)) continue;
            int score = m.snr * 10;
            boolean dx = cont != null && myContinent != null && !cont.equalsIgnoreCase(myContinent);
            if (priority != 3 && !env.workedOtherBand(call)) score += 100;
            if (priority == 0 && dx) score += 60;
            if (priority == 1 && dx) score += 1500;
            if (priority == 2 && m.modifier != null && m.modifier.trim().equalsIgnoreCase("DX")) score += 1500;
            if (priority != 3 && m.snr < -17 && !dx) score -= 2000;
            int hb = heardBonus(call, now);
            score += hb;
            Set<String> pc = callers.get(call);
            int pn = pc == null ? 0 : pc.size();
            if (pn >= 4 && hb == 0) continue;
            if (pn >= 2) score -= 80 * (pn - 1);
            if (score > bestScore) { bestScore = score; best = m; }
        }
        return best;
    }

    void start(Rx m) {
        tried.put(m.from, env.now());
        Integer n0 = triedN.get(m.from); triedN.put(m.from, n0 == null ? 1 : n0 + 1);
        resetReports();
        setTransmit(m.from, m.freqHz, m.seq, m.snr, 1, m.extra);
    }
}
