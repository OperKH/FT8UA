package ua.ft8ua.desk;

import ua.ft8ua.core.cat.Cat;

/**
 * 0.1.7: Hamlib rigctld через міст ua.ft8ua.core.cat.Rigctl (29.11 — у ядрі, спільний з Android). Запускає test/cat/run_rigctld.sh: справжній rigctld (Hamlib) на порту з аргументу.
 * «DeskRigctlTest <порт> dummy» — модель Dummy (-m 1): частота, режим, PTT, закриття знімає передачу, обрив → lost.
 * «DeskRigctlTest <порт> ts480» — rigctld TS-480 поверх імітації Kenwood (fake_rig.py) на віртуальному порту: лише частота й PTT.
 */
public class DeskRigctlTest {
    static int bad, n;
    static void ok(boolean c, String m) { n++; if (!c) { bad++; System.out.println("  ✗ " + m); } }
    static boolean waitFor(java.util.function.BooleanSupplier c, long ms) throws Exception {
        long end = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < end) { if (c.getAsBoolean()) return true; Thread.sleep(50); }
        return c.getAsBoolean();
    }
    /** Окремий клієнт rigctld (як rigctl): одна команда — одна відповідь. */
    static String ask(int port, String cmd) {
        try (java.net.Socket s = new java.net.Socket("127.0.0.1", port)) {
            s.setSoTimeout(3000);
            s.getOutputStream().write((cmd + "\n").getBytes("US-ASCII"));
            return new java.io.BufferedReader(new java.io.InputStreamReader(s.getInputStream(), "US-ASCII")).readLine();
        } catch (Exception e) { return "помилка " + e.getMessage(); }
    }

    public static void main(String[] a) throws Exception {
        final int port = Integer.parseInt(a[0]);
        boolean dummy = a[1].equals("dummy");
        String name = "rigctld 127.0.0.1:" + port + " — Hamlib";
        ok(ua.ft8ua.core.cat.Rigctl.cmd("FA00014074000").equals("F 14074000") && ua.ft8ua.core.cat.Rigctl.cmd("TX1").equals("T 1") && ua.ft8ua.core.cat.Rigctl.cmd("RX").equals("T 0") && ua.ft8ua.core.cat.Rigctl.cmd("FA").equals("f"), "переклад команд");
        Object[] ad = ua.ft8ua.core.cat.Rigctl.addr(name);
        ok("127.0.0.1".equals(ad[0]) && Integer.valueOf(port).equals(ad[1]), "адреса з назви порту");
        final DeskSerial s = new DeskSerial();
        final Cat c = new Cat(Cat.RIGCTLD, 0, Cat.PTT_CAT, s);
        ok(s.open(name, 0, c), "не з'єдналось: " + s.error);
        c.ptt(false);
        c.setFreq(14074000); c.setUsbMode(); c.readFreq();
        ok(waitFor(() -> c.freq() == 14074000 && c.freqAt > 0, 5000), "частота не прочиталась: " + c.freq() + " " + s.error);
        ok(waitFor(() -> "rigctld: на зв'язку".equals(s.omniState()), 3000), "стан: " + s.omniState());
        c.ptt(true);
        ok(waitFor(() -> "1".equals(ask(port, "t")), 3000), "PTT не ввімкнено: t=" + ask(port, "t"));
        if (dummy) ok(String.valueOf(ask(port, "m")).matches("PKTUSB|USB"), "режим: " + ask(port, "m"));
        s.close();
        ok(waitFor(() -> "0".equals(ask(port, "t")), 3000), "закриття не зняло передачу: t=" + ask(port, "t"));
        ok(!s.lost, "закриття — не обрив");
        // 29.11: адреса з Опцій і той самий міст напряму (як на Android — Rigctl замість порту)
        Object[] pa = ua.ft8ua.core.cat.Rigctl.parse("192.168.1.20");
        ok(pa != null && "192.168.1.20".equals(pa[0]) && Integer.valueOf(4532).equals(pa[1]) && ua.ft8ua.core.cat.Rigctl.parse("pi.local:4533") != null && ua.ft8ua.core.cat.Rigctl.parse("a b:1") == null && ua.ft8ua.core.cat.Rigctl.parse("h:70000") == null, "розбір адреси rigctld");
        ok(ua.ft8ua.core.cat.Rigctl.portName("10.0.0.5:4600").equals("rigctld 10.0.0.5:4600 — Hamlib"), "назва порту з адреси");
        final ua.ft8ua.core.cat.Rigctl rd = new ua.ft8ua.core.cat.Rigctl();
        final Cat cd = new Cat(Cat.RIGCTLD, 0, Cat.PTT_CAT, rd);
        ok(rd.open(name, cd), "напряму (Android): не з'єдналось: " + rd.error);
        cd.ptt(false); cd.setFreq(7074000); cd.readFreq();
        ok(waitFor(() -> cd.freq() == 7074000, 5000), "напряму (Android): частота " + cd.freq() + " " + rd.error);
        rd.close();
        if (dummy) {
            final DeskSerial s2 = new DeskSerial();
            Cat c2 = new Cat(Cat.RIGCTLD, 0, Cat.PTT_CAT, s2);
            ok(!s2.open("rigctld 127.0.0.1:9 — Hamlib", 0, c2) && s2.error.startsWith("rigctld не відповідає"), "немає rigctld — зрозуміла помилка: " + s2.error);
        }
        System.out.println(bad == 0 ? "RIGCTLD: УСІ " + n + " ПЕРЕВІРОК ЗЕЛЕНІ (" + a[1] + ")" : "RIGCTLD: ПОМИЛОК " + bad + " з " + n + " (" + a[1] + ")");
        System.exit(bad == 0 ? 0 : 1);
    }
}
