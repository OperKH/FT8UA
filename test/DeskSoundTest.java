package ua.ft8ua.desk;

/** Звукова система, що висне (PipeWire завис): звернення з тайм-аутом, повтор не плодить потоків і не блокує. */
public final class DeskSoundTest {
    static int bad = 0, n = 0;
    static void ok(boolean c, String m) { n++; if (!c) { bad++; System.out.println("✗ " + m); } }

    public static void main(String[] a) throws Exception {
        DeskSound.waitMs = 300;
        final Object gate = new Object();
        final boolean[] open = {false};
        Runnable hang = new Runnable() {
            public void run() { synchronized (gate) { while (!open[0]) try { gate.wait(); } catch (InterruptedException e) { return; } } }
        };
        long t0 = System.currentTimeMillis();
        ok(!DeskSound.call(hang, "t-hang"), "висне — false");
        long dt = System.currentTimeMillis() - t0;
        ok(dt >= 250 && dt < 2000, "тайм-аут ≈ 300 мс, а не вічно (" + dt + ")");
        ok(!DeskSound.idle(), "поки висить — не idle");
        final int[] ran = {0};
        Runnable quick = new Runnable() { public void run() { ran[0]++; } };
        t0 = System.currentTimeMillis();
        ok(!DeskSound.call(quick, "t-quick"), "поки висить — нове звернення не запускається");
        ok(System.currentTimeMillis() - t0 < 100 && ran[0] == 0, "і повертає одразу");
        ok(DeskSound.devices(true).isEmpty(), "перелік пристроїв — порожній, без блокування");
        synchronized (gate) { open[0] = true; gate.notifyAll(); }
        for (int i = 0; i < 50 && !DeskSound.idle(); i++) Thread.sleep(20);
        ok(DeskSound.idle(), "система ожила — idle");
        ok(DeskSound.call(quick, "t-quick") && ran[0] == 1, "повторна спроба працює");
        System.out.println("ЗВУК-ТАЙМАУТ: " + (n - bad) + "/" + n + (bad == 0 ? " OK" : " ПОМИЛКИ"));
        System.exit(bad == 0 ? 0 : 1);
    }
}
