package ua.ft8ua.core;

import java.util.*;

/**
 * Лампа стану (1.0 Lamp) і підтвердження частоти в режимі VOX (1.0 VoxGuard).
 * Лампа: зелена — все гаразд, жовта — варто перевірити, червона — щось заважає роботі; торкання — усі перевірки.
 */
public final class Lamp {
    /** Що знає лише оболонка; null — не перевіряти. */
    public interface Health {
        Boolean rigConnected();
        Boolean backgroundAllowed();
    }

    static final class Chk {
        final int lv; final String name, val, label;
        Chk(int lv, String name, String val, String label) { this.lv = lv; this.name = name; this.val = val; this.label = label; }
    }

    private final App app;
    private long quietFrom, quietBand = -1, lowFrom;
    volatile Boolean net;            // перевірка інтернету раз на хвилину
    Boolean netKnown() { return net; }
    private volatile long netAt;

    Lamp(App app) { this.app = app; }

    // ---------------------------------------------------------------- VOX

    private volatile long voxConfirmed = -1, voxSeenAt;
    private final long born = System.currentTimeMillis();
    volatile int voxAskSeq;          // екран показує вікно, коли число змінюється
    private volatile long voxBandAsked = -1;

    private volatile boolean voxModeV;
    volatile long voxModeAt; // 0 — перечитати (App.set("desk.ptt"))

    /** В2: кеш на 3 с — voxOk() викликається з потоку таймера TX, а запит до бази може стояти під час імпорту. */
    boolean voxMode() {
        long t = System.currentTimeMillis();
        if (voxModeAt == 0 || t - voxModeAt > 3000 || t < voxModeAt) { voxModeV = "VOX".equals(app.setting("desk.ptt", "VOX")); voxModeAt = t; }
        return voxModeV;
    }

    /** 24.11 (тестер): керування CAT/RTS/DTR вибрано, а порт — ні: трансивер на передачу не перейде. */
    boolean noPort() { return app.pf instanceof App.Devices && !app.dev.active() && !voxMode() && app.setting("desk.port", "").isEmpty(); }
    static final String NO_PORT = "Порт трансивера не вибрано (Опції → Трансивер → Порт) — на передачу він не перейде";

    /** 25.11: вибрано CAT, а модель не має команди передачі. */
    boolean noCatPtt() {
        if (app.dev.active() || !"CAT".equals(app.setting("desk.ptt", "VOX"))) return false;
        ua.ft8ua.core.cat.Rigs.Rig r = ua.ft8ua.core.cat.Rigs.byName(app.setting("desk.rig", ""));
        return r != null && !ua.ft8ua.core.cat.Cat.hasPtt(r.set);
    }
    static final String NO_CAT_PTT = "Ця модель не вмикає передачу через CAT — виберіть «Керування» RTS, DTR або VOX";
    /** Чому трансивер не перейде на передачу; "" — перешкод не видно. */
    String noTx() { return noPort() ? NO_PORT : noCatPtt() ? NO_CAT_PTT : ""; }

    /** Частоту трансивера підтверджено для поточного діапазону (або програма керує ним сама). */
    boolean voxOk() {
        if (app.dev.active()) return true;
        if (!voxMode()) return true;
        long b = app.qso.band;
        if (b <= 0) return false;
        if (voxConfirmed != b) voxRestore(b);
        if (voxConfirmed == b) { voxSeen(b, true); return true; }
        return false;
    }

    /** 1.0 (9.11): після перезапуску підтвердження зберігається, якщо програма працювала на тій самій частоті ≤10 хв тому (лише в першу хвилину). */
    private void voxRestore(long b) {
        if (System.currentTimeMillis() - born > 60000) return;
        if (!String.valueOf(b).equals(app.setting("vox_band", ""))) return;
        long age = System.currentTimeMillis() - (long) App.num(app.setting("vox_seen", "0"), 0);
        if (age < 0 || age > 10L * 60 * 1000) return;
        voxConfirmed = b;
        Report.ev("VOX: діапазон " + b + " збережено після перезапуску (" + age / 1000 + " с тому)");
    }

    private void voxSeen(long b, boolean async) {
        long now = System.currentTimeMillis();
        if (now - voxSeenAt < 30000) return;
        voxSeenAt = now;
        final String band = String.valueOf(b), seen = String.valueOf(now);
        if (!async) { app.set("vox_band", band); app.set("vox_seen", seen); return; }
        Bg.start(new Runnable() { // В2: запис у базу — не в потоці таймера TX
            public void run() {
                try { app.set("vox_band", band); app.set("vox_seen", seen); } catch (Throwable e) { Report.err("VOX: запис", e); }
            }
        }, "vox-seen");
    }

    void voxConfirm(long forBand, String src) {
        if (forBand != app.qso.band) return;
        voxConfirmed = forBand;
        voxSeenAt = 0;
        voxSeen(forBand, false);
        Report.ev("VOX: частоту підтверджено " + forBand + " (" + src + ")");
    }

    /** Скасувати підтвердження (VoxCheck: PSK Reporter чує нас на іншому діапазоні) — програма знову попросить «Встановлено». */
    void voxReset() { voxConfirmed = -1; app.set("vox_band", ""); voxAskSeq++; Report.ev("VOX: підтвердження скасовано — звіти PSK Reporter з іншого діапазону"); }

    /** Показати вікно підтвердження (на старті, після зміни діапазону, при натиску TX). */
    void voxAsk() { if (!voxOk()) voxAskSeq++; }

    /** Викликати з таймера: зміна діапазону → нове вікно. */
    void voxTick() {
        long b = app.qso.band;
        if (b != voxBandAsked && System.currentTimeMillis() - born > 4000) { voxBandAsked = b; voxAsk(); }
    }

    // ---------------------------------------------------------------- лампа

    List<Chk> checks() {
        List<Chk> r = new ArrayList<Chk>();
        long now = System.currentTimeMillis();
        boolean rx = app.station.rxOn;
        boolean quietAudio = false;
        if (!rx) r.add(new Chk(1, "Прийом", "вимкнено", "Прийом вимкнено"));
        else {
            long la = app.lastAudioAt;
            float db = app.inputDb;
            String dbs = Float.isNaN(db) ? "—" : Math.round(db) + " дБ";
            int lv = app.inputLevel();
            if (lv == 0) { if (lowFrom == 0) lowFrom = now; } else lowFrom = 0;
            if (lv == 0 && now - lowFrom < 20000) lv = 1;
            quietAudio = lv == 0;
            String ik = "";
            try { if (!app.dev.active() && app.pf instanceof App.Devices) ik = ((App.Devices) app.pf).inputKind(); } catch (Throwable ignored) { } // збій оболонки — лампа без цього рядка
            if ("denied".equals(ik)) r.add(new Chk(2, "Вхід звуку", "немає дозволу на мікрофон — Налаштування Android → Програми → FT8UA → Дозволи → Мікрофон", "Немає дозволу на мікрофон")); // 24.11: без нього немає й звуку USB
            if (app.dev.active()) r.add(new Chk(0, "Звук з трансивера", "тестовий ефір", ""));
            else if (app.audioLost) r.add(new Chk(2, "Звук з трансивера", "пропав — передачу зупинено (USB, ферити)", "Звук пропав"));
            else if (la == 0 || now - la > 45000) r.add(new Chk(2, "Звук з трансивера", "немає", "Немає звуку"));
            else if (lv == 0) r.add(new Chk(1, "Звук з трансивера", "тихо, " + dbs, "Тихий звук"));
            else if (lv == 2) r.add(new Chk(1, "Звук з трансивера", "перевантаження", "Перевантаження"));
            else r.add(new Chk(0, "Звук з трансивера", dbs, ""));
            if ("mic".equals(ik)) r.add(new Chk(1, "Вхід звуку", "мікрофон телефона — трансивер не підключено: кабель-гарнітура (VOX) або USB-звукова карта через OTG", "Звук з мікрофона")); // 22.11: 4 з 7 телефонів тестерів слухали кімнату
        }
        long silentMs = 0;
        if (rx) {
            long band = app.qso.band;
            if (band != quietBand || quietFrom == 0) { quietBand = band; quietFrom = now; }
            long since = Math.max(quietFrom, app.lastHeardAt);
            silentMs = now - since;
            boolean sound = app.lastAudioAt > 0 && now - app.lastAudioAt < 45000;
            long min = Math.max(1, silentMs / 60000);
            if (sound && silentMs > 120000 && quietAudio)
                r.add(new Chk(2, "Станції в ефірі", "тиша і жодної станції " + min + " хв — перевірте кабель, гучність і чи ввімкнено трансивер", "Немає сигналу"));
            else if (sound && silentMs > 120000)
                r.add(new Chk(1, "Станції в ефірі", "жодної станції " + min + " хв — перевірте антену, діапазон, режим USB (не LSB), рівень звуку і чи звук іде від трансивера, а не з мікрофона" + (app.pf instanceof App.DeskScreen ? " (Опції → Звук → вхід)" : ""), "Нікого не чути"));
            else if (sound) r.add(new Chk(0, "Станції в ефірі", app.lastHeardAt > quietFrom ? "чути" : "слухаю…", ""));
        } else quietFrom = 0;
        float dt = app.clockDt;
        String dts = String.format(Locale.ROOT, "%+.1f", dt).replace('.', ',') + " с";
        float ad = Math.abs(dt);
        if (ad > 1.5f && app.clockBadCycles >= 2) r.add(new Chk(2, "Точний час", dts, "Неточний час"));
        else if (ad > 1.0f && app.clockBadCycles >= 2) r.add(new Chk(1, "Точний час", dts, "Неточний час")); // FT8 терпить ±1 с; жовте — лише коли зсув тримається кілька циклів
        else r.add(new Chk(0, "Точний час", dts, ""));
        int n = app.lastDecCount;
        boolean none = rx && n == 0 && silentMs > 120000;
        r.add(new Chk(none ? 1 : 0, "Декодування", !rx ? "—" : none ? "нічого не розшифровано" : n + " за цикл", none ? "Нікого не чути" : ""));
        netCheck();
        Boolean nt = net;
        if (nt != null) r.add(nt ? new Chk(0, "Інтернет (QRZ, PSK)", "є", "") : new Chk(1, "Інтернет (QRZ, PSK)", "немає", "Немає інтернету"));
        Health h = app.pf instanceof Health ? (Health) app.pf : null;
        if (voxMode()) r.add(voxOk() ? new Chk(0, "Керування", "VOX", "") : new Chk(1, "Керування", "VOX: частоту не підтверджено", "Підтвердіть VOX — торкніться"));
        else {
            Boolean on = h == null ? null : h.rigConnected();
            if (app.catLost) r.add(new Chk(2, "Керування", "CAT втрачено — перепідключаю (КСХ, кабель, ферити)", "CAT втрачено"));
            else if (on != null && on && app.guards.catSilent()) r.add(new Chk(1, "Керування", "CAT: трансивер не відповідає — перевірте порт, швидкість (бод) і налаштування CAT у меню трансивера" + (ua.ft8ua.core.cat.Rigs.rtsHandshake(ua.ft8ua.core.cat.Rigs.byName(app.setting("desk.rig", ""))) && !"1".equals(app.setting("desk.rts", "0")) && !"RTS".equals(app.setting("desk.ptt", "")) ? " (CAT RTS вимкнути або в Опціях → Трансивер «Тримати RTS»)" : ""), "CAT не відповідає"));
            else if (on != null && on && "CAT".equals(app.setting("desk.ptt", "")) && app.setting("desk.rig", "").isEmpty()) r.add(new Chk(1, "Керування", "CAT: модель трансивера не вибрано (Опції → Трансивер)", "Виберіть модель трансивера")); // 24.11 (тестер)
            else if (on != null && !on && noPort()) r.add(new Chk(2, "Керування", "порт не вибрано (Опції → Трансивер → Порт)", "Виберіть порт трансивера"));
            else if (on != null && on && noCatPtt()) r.add(new Chk(1, "Керування", NO_CAT_PTT, "Передача не через CAT"));
            else if (on != null) r.add(on ? new Chk(0, "Керування", "CAT", "") : new Chk(2, "Керування", "CAT не підключено", "CAT не підключено"));
        }
        { String hw = app.heardWeak.text(); if (!hw.isEmpty()) r.add(new Chk(0, "Як тебе чують", hw, "")); } // A3: лише підказка, колір лампи не змінює
        Boolean bg = h == null ? null : h.backgroundAllowed();
        if (bg != null) r.add(bg ? new Chk(0, "Робота у фоні", "дозволено", "") : new Chk(1, "Робота у фоні", "обмежено Android", "Фон обмежено"));
        return r;
    }

    /** Г10: «С✓ Т✓ З✗ П✗ Пд–» — станція, трансивер (керування), звук, прийом, передача; час до першої розшифровки. Для звіту. */
    String connLine() {
        int t = -1, z = -1;
        for (Chk k : checks()) {
            if ("Керування".equals(k.name)) t = Math.max(t, k.lv);
            if ("Звук з трансивера".equals(k.name) || "Вхід звуку".equals(k.name)) z = Math.max(z, k.lv);
        }
        boolean st = app.qso.myCall != null && !app.qso.myCall.isEmpty() && app.qso.myGrid != null && !app.qso.myGrid.isEmpty();
        String s = "С" + (st ? "✓" : "✗") + " Т" + (t < 0 ? "–" : t == 0 ? "✓" : "✗") + " З" + (z < 0 ? "–" : z == 0 ? "✓" : "✗")
                + " П" + (app.firstHeardAt > 0 ? "✓" : "✗") + " Пд" + (app.txAt > 0 ? "✓" : "–");
        return s + (app.firstHeardAt > 0 ? " · перша розшифровка через " + Math.max(0, (app.firstHeardAt - app.bornAt) / 1000) + " с" : " · розшифровок немає");
    }

    static int level(List<Chk> l) { int m = 0; for (Chk k : l) if (k.lv > m) m = k.lv; return m; }

    static String label(List<Chk> l) {
        int m = level(l);
        if (m == 0) return "";
        for (Chk k : l) if (k.lv == m) return k.label;
        return "";
    }

    private void netCheck() {
        long now = System.currentTimeMillis();
        if (now - netAt < 60000) return;
        netAt = now;
        String force = System.getProperty("ft8ua.net"); // лише тести без інтернету: -Dft8ua.net=1
        if (force != null) { net = force.equals("1"); return; }
        Bg.start(new Runnable() {
            public void run() {
                boolean ok = false;
                java.net.HttpURLConnection c = null;
                try {
                    c = (java.net.HttpURLConnection) new java.net.URL("https://clients3.google.com/generate_204").openConnection();
                    c.setConnectTimeout(4000);
                    c.setReadTimeout(4000);
                    c.setInstanceFollowRedirects(false);
                    ok = c.getResponseCode() == 204;
                } catch (Throwable ignored) { // немає мережі чи HTTPS заблоковано — ok лишається false, далі запасна перевірка
                } finally { if (c != null) try { c.disconnect(); } catch (Throwable ignored) { } } // з'єднання — і при таймауті/SSL-помилці
                if (!ok) { // запасна перевірка: HTTPS заблоковано (проксі, фаєрвол), а DNS працює — інтернет є
                    try { ok = java.net.InetAddress.getByName("www.google.com") != null; } catch (Throwable e) { ok = false; }
                }
                net = ok;
            }
        }, "ft8ua-net");
    }

    void json(Json j) {
        List<Chk> l = checks();
        j.key("lamp").obj().kv("lv", level(l)).kv("t", label(l)).key("chk").arr();
        for (Chk k : l) j.arr().raw(String.valueOf(k.lv)).val(k.name).val(k.val).end();
        j.end().end();
        boolean vm = voxMode();
        if (vm && !voxOk()) {
            long b = app.qso.band;
            j.key("vox").obj().kv("seq", voxAskSeq).kv("b", b).kv("t", Bands.meters(b).replace("m", " м").replace("c м", " см") + "  ·  "
                    + Bands.mhz(b).replace('.', ',') + " МГц  ·  USB").end();
        }
    }
}
