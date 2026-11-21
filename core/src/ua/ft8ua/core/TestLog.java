package ua.ft8ua.core;

/**
 * 18.11 (автор): журнали тестерів — автоматично на сервер UARO. Лише в альфа-версіях (19.11, SimVersion: «0.x.y»; старі 2.0.0-beta1, -test47 — теж);
 * увімкнено за замовчуванням, вимикається в Опціях (x.autolog). Перше надсилання — через 10 хв роботи, далі раз на 6 год
 * і одразу після падіння. Без віддаленого доступу — анонімно: випадковий номер установки + позивний з налаштувань.
 */
final class TestLog {
    private TestLog() { }

    static final long FIRST_MS = 10 * 60000L, EVERY_MS = 6 * 3600000L, RETRY_MS = 30 * 60000L;
    static volatile long startAt, nextTry;
    static volatile boolean busy;

    static volatile int testForce = -1; // тести: 0/1 — примусово, -1 — за версією

    static boolean test() { return testForce >= 0 ? testForce == 1 : Version.NAME.startsWith("0.") || Version.NAME.indexOf('-') > 0; } // 19.11: альфа 0.x — журнал тестерів іде (інакше вимкнеться)

    static boolean on(App app) { return test() && !"0".equals(app.setting("autolog", "1")); }

    /** Номер установки: 16 випадкових байтів hex, створюється один раз. */
    static String inst(App app) {
        String id = app.setting("inst_id", "");
        if (id.length() == 32) return id;
        byte[] b = new byte[16];
        new java.security.SecureRandom().nextBytes(b);
        StringBuilder s = new StringBuilder();
        for (byte x : b) s.append(String.format(java.util.Locale.ROOT, "%02x", x & 0xFF));
        id = s.toString();
        app.set("inst_id", id);
        return id;
    }

    /** Раз на секунду з App.tick. */
    static void tick(final App app, long now) {
        if (startAt == 0) startAt = now;
        if (busy || !on(app) || now < nextTry || now - startAt < FIRST_MS) return;
        long last = (long) App.num(app.setting("autolog_at", "0"), 0);
        if (now - last < EVERY_MS && last <= now) return;
        if (app.station.transmitting()) return;
        send(app, "журнал");
    }

    static void send(final App app, final String what) {
        if (busy) return;
        busy = true;
        nextTry = System.currentTimeMillis() + RETRY_MS;
        Bg.start(new Runnable() {
            public void run() {
                try {
                    byte[] z = Report.zip(app, app.pf instanceof App.DeskScreen ? "desk" : "phone");
                    Report.Sent s = Report.upload(app, z);
                    if (s.ok) {
                        app.set("autolog_at", Long.toString(System.currentTimeMillis()));
                        CrashBox.clear();
                        Report.ev("Тест: " + what + " надіслано автору (" + (z.length + 1023) / 1024 + " КБ)");
                    } else Report.ev("Тест: " + what + " не надіслано: " + s.msg);
                } catch (Throwable e) { Report.err("тест: надсилання журналу", e); }
                finally { busy = false; }
            }
        }, "ft8ua-testlog");
    }
}
