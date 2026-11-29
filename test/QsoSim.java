import ua.ft8ua.core.*;

import java.util.*;

/** Етап 2: сценарії QSO за специфікацією 1.0 — два ядра «в ефірі» через справжнє пакування FT8. */
public class QsoSim {
    static long clock = 1_800_000_000_000L; // мс, кратне 15 с
    static int fails = 0, checks = 0;

    static final class Stub implements QsoEngine.Env {
        final List<QsoEngine.Qso> log = new ArrayList<>();
        final Set<String> worked = new HashSet<>(), excl = new HashSet<>(), today = new HashSet<>(), otherBand = new HashSet<>();
        final Map<String, String> cont = new HashMap<>(), grids = new HashMap<>();
        final Map<String, Long> heard = new HashMap<>();
        public long now() { return clock; }
        public boolean excluded(String c) { return excl.contains(c); }
        public boolean worked(String c) { return worked.contains(c); }
        public boolean workedOtherBand(String c) { return otherBand.contains(c); }
        public boolean workedTodayOnBand(String c) { return today.contains(c); }
        public String continent(String c) { return cont.get(c); }
        public long heardMeAt(String c) { return heard.getOrDefault(c, 0L); }
        public String gridOf(String c) { return grids.getOrDefault(c, ""); }
        public boolean loggedRecently(String c, long b, String m, long now) { return false; }
        public void logQso(QsoEngine.Qso q) { log.add(q); today.add(q.call); }
    }

    static final class Station {
        final String name; final QsoEngine e; final Stub env = new Stub(); final Msg77 rx = new Msg77(); final float hz; int snrSeen;
        boolean deaf = false, mute = false;
        Station(String call, String grid, float hz, int snrSeen) {
            this.name = call; this.hz = hz; this.snrSeen = snrSeen;
            e = new QsoEngine(env); e.myCall = call; e.myGrid = grid; e.txHz = hz; rx.setMyCall(call);
        }
    }

    /** Один слот: хто передає (mySeq == slot) — передає; решта приймає. Повертає передане за слот. */
    static List<String> slot(int slot, Station... st) {
        List<String> sent = new ArrayList<>();
        Map<Station, String> tx = new LinkedHashMap<>();
        for (Station s : st) if (s.e.activated() && s.e.mySeq() == slot && !s.mute) {
            String t = s.e.nextTx();
            if (t != null) { tx.put(s, t); sent.add(s.name + ": " + t); }
        }
        for (Station r : st) {
            if (tx.containsKey(r)) continue;
            List<Rx> heard = new ArrayList<>();
            if (!r.deaf) for (Map.Entry<Station, String> en : tx.entrySet()) {
                Ft8Tx.Prepared p = Ft8Tx.prepare(new Msg77(), en.getValue());
                String txt = r.rx.unpack77(p.c77, 1); // як розшифрує приймач (зі своєю таблицею хешів)
                if (txt != null) heard.add(new Rx(txt, en.getKey().snrSeen, 0.1f, en.getKey().hz, slot, r.e.band, false));
            }
            r.e.onCycle(slot, heard);
        }
        clock += 15000;
        return sent;
    }

    static void check(String what, boolean ok) {
        checks++;
        if (!ok) { fails++; System.out.println("  ✗ " + what); } else System.out.println("  ✓ " + what);
    }

    static List<String> run(int n, int startSlot, Station... st) {
        List<String> all = new ArrayList<>();
        for (int i = 0; i < n; i++) all.addAll(slot((startSlot + i) % 2, st));
        return all;
    }

    public static void main(String[] a) {
        // 1. Мій CQ → повна відповідь кореспондента (WSJT-X-послідовність)
        System.out.println("1. Повне QSO на мій CQ");
        Station A = new Station("UT3UTX", "KO50", 1500, -12), B = new Station("K1ABC", "FN42", 1200, -8);
        A.e.setActivated(true); B.e.setActivated(true);
        A.e.cq(1); // мій слот 0
        // B — «оператор»: почув CQ A і натиснув на нього
        List<String> t1 = new ArrayList<>(slot(0, A, B));
        Rx cqA = new Rx("CQ UT3UTX KO50", -12, 0.1f, 1500, 0, B.e.band, false);
        B.e.callStation(cqA);
        t1.addAll(run(7, 1, A, B));
        t1.forEach(x -> System.out.println("    " + x));
        check("A: CQ → -08 → RR73 (WSJT-X: CQ, звіт, RR73)", t1.contains("UT3UTX: CQ UT3UTX KO50") && t1.contains("UT3UTX: K1ABC UT3UTX -08") && t1.contains("UT3UTX: K1ABC UT3UTX RR73"));
        check("B: локатор → R-звіт → 73", t1.contains("K1ABC: UT3UTX K1ABC FN42") && t1.contains("K1ABC: UT3UTX K1ABC R-12") && t1.contains("K1ABC: UT3UTX K1ABC 73"));
        check("A записав QSO рівно раз, звіти s-08 r-12", A.env.log.size() == 1 && A.env.log.get(0).sent == -8 && A.env.log.get(0).rcvd == -12);
        check("B записав QSO рівно раз, звіти s-12 r-08", B.env.log.size() == 1 && B.env.log.get(0).sent == -12 && B.env.log.get(0).rcvd == -8);
        check("A після 73 повернувся на CQ", A.e.order() == 6 && !A.e.haveTarget());
        check("B після 73 на CQ", B.e.order() == 6);
        check("типово після QSO передача лишається увімкненою (далі CQ)", A.e.activated());
        // 1б. 27.11 (тестер): «Після QSO — вимкнути передачу»
        System.out.println("1б. Після QSO — вимкнути передачу");
        clock += 600000;
        A = new Station("UT3UTX", "KO50", 1500, -12); B = new Station("K1ABC", "FN42", 1200, -8);
        A.e.stopAfterQso = true; A.e.setActivated(true); B.e.setActivated(true); A.e.cq(1);
        slot(0, A, B);
        B.e.callStation(new Rx("CQ UT3UTX KO50", -12, 0.1f, 1500, 0, B.e.band, false));
        run(7, 1, A, B);
        check("QSO записано, A на CQ, передачу вимкнено", A.env.log.size() == 1 && A.e.order() == 6 && !A.e.activated());

        // 2. Кореспондент одразу дає звіт (пропускає локатор)
        System.out.println("2. Відповідь на CQ одразу звітом");
        clock += 600000;
        A = new Station("UT3UTX", "KO50", 1500, -3); B = new Station("DL1XX", "JO62", 900, -15);
        A.e.setActivated(true); B.e.setActivated(true); A.e.cq(1);
        slot(0, A, B);
        B.e.callStation(new Rx("CQ UT3UTX KO50", -3, 0.1f, 1500, 0, B.e.band, false));
        // B «оператор» вручну обрав крок 2 (звіт)
        List<String> t2 = new ArrayList<>();
        // підміна: B шле звіт замість локатора — через повідомлення, як WSJT-X «Tx2 перший»
        Rx skip = new Rx("UT3UTX DL1XX -03", -15, 0.1f, 900, 1, A.e.band, false);
        A.e.onCycle(1, List.of(skip)); clock += 15000;
        t2.addAll(run(1, 0, A));
        t2.forEach(x -> System.out.println("    " + x));
        check("A відповів R-звітом (крок 3)", t2.contains("UT3UTX: DL1XX UT3UTX R-15"));

        // 3. RR73 без відповіді: 2 цикли — назад на CQ (латка 9.11)
        System.out.println("3. Після мого RR73 кореспондент замовк");
        clock += 600000;
        A = new Station("UT3UTX", "KO50", 1500, -10); B = new Station("SP9AAA", "JO90", 1000, -11);
        A.e.setActivated(true); B.e.setActivated(true); A.e.cq(1);
        slot(0, A, B);
        B.e.callStation(new Rx("CQ UT3UTX KO50", -10, 0.1f, 1500, 0, B.e.band, false));
        List<String> t3 = new ArrayList<>(run(4, 1, A, B)); // B: локатор, A: звіт, B: R, A: RR73
        B.mute = true; // B зник
        t3.addAll(run(6, 1, A, B));
        t3.forEach(x -> System.out.println("    " + x));
        long rr = t3.stream().filter(x -> x.equals("UT3UTX: SP9AAA UT3UTX RR73")).count();
        check("RR73 пішов не більше 3 разів (не без кінця)", rr >= 1 && rr <= 3);
        check("A повернувся на CQ", A.e.order() == 6);
        check("QSO записано один раз (при RR73)", A.env.log.size() == 1);

        // 4. Звіт 0 дБ → «+00», і SNR 0 при відомому SNR підміняється
        System.out.println("4. Звіт 0 дБ");
        check("0 → «+00», -5 → «-05», 7 → «+07»", QsoEngine.snrText(0).equals("+00") && QsoEngine.snrText(-5).equals("-05") && QsoEngine.snrText(7).equals("+07"));

        // 5. Ліміт «без відповіді»: кличу станцію, вона мовчить → після ліміту CQ
        System.out.println("5. Станція не відповідає");
        clock += 600000;
        A = new Station("UT3UTX", "KO50", 1500, -10);
        A.e.setActivated(true); A.e.noReplyLimit = 3;
        A.e.callStation(new Rx("CQ JA1ZZZ PM95", -20, 0.1f, 700, 1, A.e.band, false));
        List<String> t5 = new ArrayList<>();
        Station noise = new Station("OH2BBB", "KP20", 2000, -5); noise.e.setActivated(true); noise.e.cq(0); // CQ у слоті 1
        t5.addAll(run(12, 0, A, noise));
        long calls = t5.stream().filter(x -> x.startsWith("UT3UTX: JA1ZZZ UT3UTX")).count();
        System.out.println("    викликів JA1ZZZ: " + calls + ", тепер: " + A.e.target());
        check("кликав JA1ZZZ рівно ліміт разів (3) і пішов на CQ", calls == 3 && A.e.order() == 6);
        clock += 600000;
        A = new Station("UT3UTX", "KO50", 1500, -10);
        A.e.stopAfterQso = true; A.e.setActivated(true); A.e.noReplyLimit = 3;
        A.e.callStation(new Rx("CQ JA1ZZZ PM95", -20, 0.1f, 700, 1, A.e.band, false));
        noise = new Station("OH2BBB", "KP20", 2000, -5); noise.e.setActivated(true); noise.e.cq(0);
        run(12, 0, A, noise);
        check("«вимкнути передачу»: не відповів — CQ не кличе, TX вимкнено", A.e.order() == 6 && !A.e.activated());

        // 6. Хтось інший кличе мене посеред мого CQ — відповідаю йому; складний позивний /P
        System.out.println("6. Відповідь станції зі складним позивним");
        clock += 600000;
        A = new Station("UT3UTX", "KO50", 1500, -10); B = new Station("PA3XYZ/P", "JO22", 1100, -9);
        A.e.setActivated(true); B.e.setActivated(true); A.e.cq(1);
        slot(0, A, B);
        B.e.callStation(new Rx("CQ UT3UTX KO50", -10, 0.1f, 1500, 0, B.e.band, false));
        List<String> t6 = new ArrayList<>(run(7, 1, A, B));
        t6.forEach(x -> System.out.println("    " + x));
        check("QSO з PA3XYZ/P записано обома", A.env.log.size() == 1 && B.env.log.size() == 1 && A.env.log.get(0).call.equals("PA3XYZ/P"));

        // 7. Автопілот: вибір за балами, пауза, pile-up, модифікатор
        System.out.println("7. Автопілот");
        clock += 600000;
        A = new Station("UT3UTX", "KO50", 1500, -10);
        A.env.cont.put("UT3UTX", "EU"); A.env.cont.put("W1AW", "NA"); A.env.cont.put("DL2AA", "EU"); A.env.cont.put("JA2BB", "AS"); A.env.cont.put("F5CC", "EU");
        A.e.autopilot = true; A.e.setActivated(true); A.e.cq(1);
        List<Rx> cyc = new ArrayList<>();
        cyc.add(new Rx("CQ DL2AA JO50", -2, 0.1f, 800, 1, A.e.band, false));
        cyc.add(new Rx("CQ W1AW FN31", -9, 0.1f, 1300, 1, A.e.band, false));
        cyc.add(new Rx("CQ NA JA2BB PM84", 5, 0.1f, 1800, 1, A.e.band, false)); // лише для NA — мені не можна
        cyc.add(new Rx("CQ F5CC JN18", -20, 0.1f, 2200, 1, A.e.band, false)); // слабкий і не DX — −2000
        A.e.onCycle(1, cyc);
        System.out.println("    ціль: " + A.e.target());
        check("обрано DL2AA (-2 дБ, +100 новий) попри DX W1AW (-9: -90+100+60)", A.e.target().equals("DL2AA"));
        Station A2 = new Station("UT3UTX", "KO50", 1500, -10);
        A2.env.cont.putAll(A.env.cont); A2.e.autopilot = true; A2.e.setActivated(true); A2.e.cq(1);
        List<Rx> pile = new ArrayList<>(cyc);
        for (String c : new String[]{"SP1A", "SP2B", "SP3C", "SP4D"}) pile.add(new Rx("DL2AA " + c + " KO02", -5, 0.1f, 820, 1, A.e.band, false));
        A2.e.onCycle(1, pile);
        System.out.println("    pile-up на DL2AA → ціль: " + A2.e.target());
        check("pile-up (4 кличуть DL2AA, мене не чув) — пропущено, обрано W1AW", A2.e.target().equals("W1AW"));

        // 8. Дубль: те саме QSO за 10 хв не пишеться вдруге
        System.out.println("8. Повтор QSO за 10 хв");
        clock += 600000;
        A = new Station("UT3UTX", "KO50", 1500, -10); B = new Station("K1ABC", "FN42", 1200, -8);
        A.e.setActivated(true); B.e.setActivated(true);
        for (int rep = 0; rep < 2; rep++) {
            A.e.cq(1);
            slot(0, A, B);
            B.e.callStation(new Rx("CQ UT3UTX KO50", -12, 0.1f, 1500, 0, B.e.band, false));
            run(7, 1, A, B);
        }
        check("за 2 хв два QSO з K1ABC → у журналі A один запис", A.env.log.size() == 1);

        // 9. В5: RR73 / R-рапорт від станції, з якою обміну не було, — QSO не пишеться (і без рапортів попереднього QSO)
        System.out.println("9. Хибне RR73 / R-рапорт без обміну");
        clock += 600000;
        A = new Station("UT3UTX", "KO50", 1500, -10); B = new Station("K1ABC", "FN42", 1200, -8);
        A.e.setActivated(true); B.e.setActivated(true); A.e.cq(1);
        slot(0, A, B);
        B.e.callStation(new Rx("CQ UT3UTX KO50", -12, 0.1f, 1500, 0, B.e.band, false));
        run(7, 1, A, B);
        int before = A.env.log.size();
        clock += 15000;
        A.e.onCycle(1, List.of(new Rx("UT3UTX 2Z1FFS RR73", -20, 0.1f, 700, 1, A.e.band, true)));
        int[] rep0 = A.e.reports();
        clock += 30000;
        A.e.onCycle(1, List.of(new Rx("UT3UTX 3Z9QQQ R-12", -20, 0.1f, 900, 1, A.e.band, true)));
        check("після QSO з K1ABC хибні RR73 і R-12 від незнайомих не записано", before == 1 && A.env.log.size() == 1);
        check("рапорти K1ABC не перейшли на 2Z1FFS", rep0[0] == -100 && rep0[1] == -100);

        // 10. Д6: невідомий хвіст («UT3UTX K1ABC 73 GL») — крок 1, а не 0
        System.out.println("10. Невідомий хвіст від станції");
        clock += 600000;
        A = new Station("UT3UTX", "KO50", 1500, -10);
        A.e.setActivated(true); A.e.cq(1);
        A.e.onCycle(1, List.of(new Rx("UT3UTX K1ABC 73 GL", -5, 0.1f, 700, 1, A.e.band, false)));
        check("ціль K1ABC, крок 1 (було: крок 0)", "K1ABC".equals(A.e.target()) && A.e.order() == 1);

        // 11. Д7: «CQ POTA RA3XYZ» — відправник RA3XYZ, POTA — модифікатор
        System.out.println("11. CQ з модифікатором без локатора");
        Rx pota = new Rx("CQ POTA RA3XYZ", -5, 0.1f, 700, 1, 0, false);
        Rx grid = new Rx("CQ K1ABC FN42", -5, 0.1f, 700, 1, 0, false);
        check("CQ POTA RA3XYZ → від RA3XYZ, модифікатор POTA; CQ K1ABC FN42 → від K1ABC", pota.from.equals("RA3XYZ") && "POTA".equals(pota.modifier) && grid.from.equals("K1ABC") && grid.extra.equals("FN42"));

        // 12. Н7 (тестер 23.11): клік по RR73 запізнився (розшифровка після старту нашого слота) — 73 у цей слот не пішло;
        // наступний цикл кореспондента (тиша або його CQ) не повинен скидати на CQ, доки 73 не передано.
        System.out.println("12. Пізній клік по RR73 / R-рапорту — спершу передати, потім CQ");
        A = new Station("UT3UTX", "KO50", 1500, -10);
        A.e.setActivated(true);
        A.e.callStation(new Rx("UT3UTX K1ABC RR73", -10, 0.1f, 1200, 1, A.e.band, false));
        check("клік по RR73 → крок 5 (73)", A.e.order() == 5 && "K1ABC".equals(A.e.target()));
        A.e.onCycle(1, new ArrayList<Rx>()); // наш слот пропущено, у слоті K1ABC — тиша
        check("тиша до нашої 73 — не CQ", A.e.order() == 5 && "K1ABC".equals(A.e.target()));
        A.e.onCycle(1, List.of(new Rx("CQ K1ABC FN42", -10, 0.1f, 1200, 1, A.e.band, false)));
        check("CQ кореспондента до нашої 73 — не CQ", A.e.order() == 5 && "K1ABC".equals(A.e.target()));
        String t73 = A.e.nextTx();
        check("у наш слот іде 73: " + t73, t73 != null && t73.trim().equals("K1ABC UT3UTX 73"));
        A.e.onCycle(1, new ArrayList<Rx>());
        check("73 передано, далі тиша — CQ", A.e.order() == 6);
        A = new Station("UT3UTX", "KO50", 1500, -10);
        A.e.setActivated(true);
        A.e.callStation(new Rx("UT3UTX K1ABC RR73", -10, 0.1f, 1200, 1, A.e.band, false));
        A.e.nextTx();
        try { java.lang.reflect.Method sk = QsoEngine.class.getDeclaredMethod("txSkipped"); sk.setAccessible(true); sk.invoke(A.e); } catch (Exception ex) { throw new RuntimeException(ex); }
        A.e.onCycle(1, new ArrayList<Rx>());
        check("слот пропущено через запізнення — 73 ще не передано, не CQ", A.e.order() == 5);
        A = new Station("UT3UTX", "KO50", 1500, -10);
        A.e.setActivated(true);
        A.e.callStation(new Rx("UT3UTX K1ABC R-12", -10, 0.1f, 1200, 1, A.e.band, false));
        A.e.onCycle(1, new ArrayList<Rx>()); A.e.onCycle(1, new ArrayList<Rx>()); A.e.onCycle(1, new ArrayList<Rx>());
        check("клік по R-рапорту, RR73 ще не передано — 3 тихі цикли не скидають на CQ", A.e.order() == 4 && "K1ABC".equals(A.e.target()));

        // 13. Н1: клік по своєму рядку в «Виклику» — той самий крок тій самій станції, не виклик себе
        System.out.println("13. Клік по своєму рядку");
        A = new Station("UT3UTX", "KO50", 1500, -10);
        A.e.setActivated(true);
        A.e.callStation(new Rx("K1ABC UT3UTX R-12", 0, 0f, 1500, 0, A.e.band, false));
        check("свій «K1ABC UT3UTX R-12» → ціль K1ABC, крок 3, мій слот той самий (0)", "K1ABC".equals(A.e.target()) && A.e.order() == 3 && A.e.mySeq() == 0);
        A.e.callStation(new Rx("CQ DL1XYZ JO60", 5, 0.1f, 900, 1, A.e.band, false));
        A.e.callStation(new Rx("K1ABC UT3UTX -14", 0, 0f, 1500, 0, A.e.band, false));
        check("старий свій рапорт K1ABC після іншої цілі: у рядку -14, не +05", "K1ABC UT3UTX -14".equals(A.e.textFor(2).trim()) && A.e.order() == 2);
        check("QSO триває — клік по своєму CQ не виконується (Commands «call»)", A.e.running());
        A.e.callStation(new Rx("CQ UT3UTX KO50", 0, 0f, 1500, 1, A.e.band, false));
        check("свій CQ → CQ у слоті 1", A.e.order() == 6 && A.e.mySeq() == 1);
        check("на CQ QSO не триває", !A.e.running());
        A.e.callStation(new Rx("UT3UTX K1ABC FN42", -7, 0.1f, 1200, 1, A.e.band, false));
        check("виклик мені «UT3UTX K1ABC FN42» → рапорт (крок 2)", "K1ABC".equals(A.e.target()) && A.e.order() == 2);
        A.e.callStation(new Rx("UT3UTX/P K1ABC", -7, 0.1f, 1200, 1, A.e.band, false));
        check("виклик мені без локатора → рапорт (крок 2)", A.e.order() == 2);

        System.out.println();
        System.out.println(fails == 0 ? "СЦЕНАРІЇ QSO: УСІ " + checks + " ПЕРЕВІРОК ЗЕЛЕНІ" : "СЦЕНАРІЇ QSO: ПРОВАЛЕНО " + fails + " з " + checks);
        System.exit(fails == 0 ? 0 : 1);
    }
}
