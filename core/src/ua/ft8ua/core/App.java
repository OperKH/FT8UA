package ua.ft8ua.core;

import ua.ft8ua.core.db.Db;
import ua.ft8ua.core.db.LogStore;
import ua.ft8ua.core.web.Http;

import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.*;

/**
 * Програма FT8UA 2.0 без платформи: станція, журнал, налаштування, водоспад і веб-API для єдиного екрана web/ua2.html
 * (той самий екран на Android у WebView і на Windows у WebView2). Оболонка дає звук, PTT/CAT і файли інтерфейсу.
 */
public final class App implements Http.Handler, ua.ft8ua.core.web.LocalServer.Owner {
    /** Що дає оболонка. */
    public interface Platform {
        Station.AudioOut audioOut();
        Station.Ptt ptt();
        /** Поставити частоту трансивера (CAT) і режим USB/DATA; false — CAT немає. */
        boolean setDial(long hz);
        /** Файл інтерфейсу (app.html …) або null. */
        byte[] asset(String name);
    }

    /** Пристрої оболонки для розділів «Трансивер» і «Звук» (Windows); телефон — свої екрани. */
    public interface Devices {
        List<String> soundDevices(boolean in);
        List<String> serialPorts();
        String rigStatus();
        String soundStatus();
        /** Перевідкрити трансивер за налаштуваннями desk.*; "" — успіх, інакше пояснення. */
        String reopenRig();
        String reopenSound();
        void setVolume(float v);
        /** Підключений трансивер (CAT) або null — для «Тест CAT» і «PTT». */
        default ua.ft8ua.core.cat.Cat cat() { return null; }
        default AudioIn audioIn() { return null; } // поточний запис (для «Корекції частоти дискретизації»)
        default String inputKind() { return ""; } // 22.11: "mic" — до телефона нічого не підключено (запис з вбудованого мікрофона)
        /** Повністю вимкнути програму (кнопка «Вимкнути FT8UA»). */
        default void quit() { }
        /** Перезапустити програму (після відновлення налаштувань); false — не вміє. */
        default boolean restart() { return false; }
    }

    /** Платформа ПК (вікно на тому самому ПК): у /api/state plat = desk. */
    public interface DeskScreen { }

    public static final String VERSION = Version.NAME; // один номер для всіх платформ: файл VERSION → tools/version.sh
    int taps;
    long tapAt;

    public final LogStore store;
    public final Cycle cycle;
    public final QsoEngine qso;
    public final Station station;
    public final Waterfall wf = new Waterfall();
    /** Тестовий ефір (режим розробника). */
    public final TestAir dev = new TestAir(this);
    private volatile Cty cty;
    final Platform pf;
    public final Db db;
    /** Режим змагань (FT Roundup). */
    public final Contest contest = new Contest(this);

    // ---- лічильники для інтерфейсу (сигнали «вас кличуть», «QSO записано»)
    volatile int callSeq = 0, qsoSeq = 0, logSeq = 0; /** Людина користується програмою (екран, запуск) — автовимкнення відкласти. */ public void touched() { lastCmdAt = System.currentTimeMillis(); }
    volatile String lastCaller = "";
    volatile long lastDecodeAt = 0;
    volatile boolean decoding = false;
    volatile long decMs = -1;
    volatile float inputDb = Float.NaN, inputPeak = 0f;
    volatile long lastAudioAt, lastHeardAt, voxRemindAt, lastCmdAt, firstHeardAt, txAt; final long bornAt = System.currentTimeMillis(); // перша розшифровка, остання передача — рядок «Підключення» у звіті
    volatile int lastDecCount;
    /** Медіана Δt останнього циклу і скільки циклів поспіль |Δt| > 1,5 с (лампа «Точний час»). */
    volatile float clockDt;
    volatile int clockBadCycles;
    final Lamp lamp = new Lamp(this);

    /** 1.0 Extras.inputLevel: 2 — перевантаження (пік ≥0,98), 0 — тихо (RMS < 0,002), 1 — норма, -1 — немає даних. */
    int inputLevel() {
        if (Float.isNaN(inputDb) || System.currentTimeMillis() - lastAudioAt > 3000) return -1;
        if (inputPeak >= 0.98f) return 2;
        if (inputDb < 20 * Math.log10(0.002)) return 0;
        return 1;
    }
    volatile int volume = 100;
    volatile String clockMsg = "";
    volatile int impPct = -1;
    volatile boolean impStop;
    static final class ImpStopped extends RuntimeException { private static final long serialVersionUID = 1L; ImpStopped() { super("stopped", null, false, false); } }
    volatile String impMsg = "";

    /** Рядок ефіру: розшифровка + слот. */
    public static final class Heard {
        public final Rx rx; public final long slot; public final boolean mine;
        Heard(Rx rx, long slot, boolean mine) { this.rx = rx; this.slot = slot; this.mine = mine; }
        String key() { return slot + "|" + rx.text; }
    }
    final List<Heard> heard = new ArrayList<Heard>();   // останні 300
    final List<Heard> mine = new ArrayList<Heard>();    // мої передачі й адресовані мені, 100

    /** Останні розшифровки для звіту: «UTC  дБ  Δt  Гц  текст». */
    List<String> recentTexts(int n) {
        List<String> r = new ArrayList<String>();
        synchronized (heard) {
            for (int i = Math.max(0, heard.size() - n); i < heard.size(); i++) {
                Heard x = heard.get(i);
                r.add(utcTime(x.slot) + "  " + x.rx.snr + "  " + String.format(Locale.ROOT, "%.1f", x.rx.dt) + "  " + Math.round(x.rx.freqHz) + "  " + x.rx.text);
            }
        }
        return r;
    }

    /** Оболонка вміє сама зберегти файл і відкрити Telegram (Windows). */
    public interface Sharer { String share(String name, byte[] data); }
    /** Збереження файлу в «Завантаження/FT8UA» (Android, ПК — тека Downloads користувача); name — файл або «ПІДТЕКА/файл» (одна підтека, див. subDir): автокопія журналу — «<ПОЗИВНИЙ>/ft8ua_log.adi». Повертає, куди збережено, або null. */
    public interface Files { String save(String name, byte[] data); /** Прочитати свій файл з тієї ж теки; null — немає. */ default byte[] load(String name) { return null; } }
    /** Підтека з імені «ПІДТЕКА/файл» для Files: лише літери, цифри, «-», «_» (інакше "" — сама тека FT8UA). */
    public static String subDir(String name) { int k = name == null ? -1 : name.indexOf('/'); String d = k <= 0 ? "" : name.substring(0, k); return d.matches("[A-Za-z0-9_-]{1,20}") && name.indexOf('/', k + 1) < 0 ? d : ""; }
    /** Картинки (підсумки, QSL): у Галерею «Pictures/FT8UA» (Android) або «Зображення\\FT8UA» (Windows); share — ще й надіслати. Повертає повідомлення. */
    public interface Images { String saveImage(String name, byte[] png, boolean share); }
    /** Час по GPS (1.0 GpsTime): поправка годинника з фіксу GNSS; err — причина, якщо не вдалося. */
    public interface Gps {
        void gpsTime(GpsDone d);
        /** Координати для «локатор за геолокацією» (1.0: кнопка біля локатора). */
        default void location(LocDone d) { d.done(0, 0, "Геолокація недоступна"); }
    }
    public interface LocDone { void done(double lat, double lon, String err); }
    public interface GpsDone { void done(long offsetMs, String err); }
    /** Технічна тека програми (кеш): записи WAV. */
    public interface Dirs { java.io.File cacheDir(); /** Дані програми (не тека користувача). */ default java.io.File dataDir() { java.io.File c = cacheDir(); return c == null ? null : c.getParentFile(); } }
    /** Автооновлення (п. 20): Android — відкрити встановлення APK; ПК — перезапуститись з новим jar. Файл уже перевірено (SHA-256). Повертає повідомлення або null. */
    public interface Install {
        String install(java.io.File f);
        /** Інший опис на сайті (напр. «win» — setup.exe для встановленої в Program Files); null — android / desk за типом оболонки. */
        default String updatePlat() { return null; }
    }
    /** Заряд батареї (телефон): рівень 0–100 або -1; чи заряджається. Для ліміту автопілота «Зупинитися при заряді нижче». */
    public interface Battery { int batteryLevel(); boolean charging(); }
    /** Відкрити зовнішню адресу (QRZ.com тощо) у системному браузері, а не у вікні програми (ПК). */
    public interface Browser { boolean browse(String url); }
    /** Лист eQSL з карткою (1.0 Qrz.sendMail): Android — поштова програма з вкладенням; Windows — картка у «Зображення\\FT8UA» і лист у поштовій програмі. */
    public interface Mailer { String mail(String to, String subject, String body, String fileName, byte[] jpeg); }
    /** Оповіщення оболонки (1.0 UaMods.called): мене кличуть. */
    public interface Alerts { void called(String from, int snr, String text); default void info(String msg) { } }
    /** Оболонка відкриває Telegram з файлом звіту сама (Android). */
    public volatile boolean reportToTelegram;
    final Map<String, Long> recent = new HashMap<String, Long>(); // позивний|діапазон|режим → час запису (дублі 10 хв)

    public App(Db db, Platform pf, Cycle.Clock clock) {
        this.db = db;
        this.pf = pf;
        uiKey = UiKey.create(pf);
        CrashBox.install(this); // передреліз, п. 1: падіння → файл, звіт при наступному запуску
        store = new LogStore(db);
        store.create();
        cycle = new Cycle(clock);
        qso = new QsoEngine(new QsoLog(this));
        final Station.AudioOut realOut = pf.audioOut();
        final Station.Ptt realPtt = pf.ptt();
        // тестовий ефір: передача без звуку й без PTT, відповідає віртуальна станція
        station = new Station(cycle, qso, new Station.AudioOut() {
            public int rate() { return realOut.rate(); }
            public void play(float[] w) {
                if (dev.active()) { dev.onTx(station.txText()); return; }
                if (!lamp.voxOk()) { // 1.0 VoxGuard.txAllowed: без підтвердження частоти не передаємо, нагадуємо не частіше разу на 20 с
                    long t = System.currentTimeMillis();
                    if (t - voxRemindAt > 20000) { voxRemindAt = t; lamp.voxAsk(); }
                    Report.ev("TX заблоковано: VOX — частоту не підтверджено");
                    return;
                }
                realOut.play(w);
            }
            public void stop() { if (dev.active()) dev.onTxStop(); else realOut.stop(); }
        }, new Station.Ptt() {
            public void ptt(boolean on) { if (!dev.active() || !on) realPtt.ptt(on); }
        });
        BandInfo.app = this;
        BandInfo.startAuto();
        dev.cleanup(); // тестові QSO, що лишились після аварійного виходу
        loadSettings();
        block();
        station.raw = wavRec;
        station.filter = new Station.Filter() { public List<Rx> keep(List<Rx> l) { return ClockFix.plausible(App.this, l); } }; // В4: до c.all — і для автомата QSO
        station.events = new Station.Events() {
            public void decoded(long slot, List<Rx> fresh, List<Rx> all, boolean full, long ms) { if (full) { txf.lastDecSlot = slot; decMs = ms; clk.air(all); pskSpots(slot, all); dayStats.onDecoded(all); } onDecoded(slot, fresh, full); }
            public void tx(String text, boolean on) { if (on && lamp.voxOk()) voxCheck.onTx(cycle.startOf(cycle.now()), qso.band, text); Report.ev((on ? "TX " : "TX стоп ") + text); if (on && !"TUNE".equals(text)) { txAt = System.currentTimeMillis(); guards.txHints(); } if (on && !"TUNE".equals(text)) dayStats.onCalled(text); if (on && !"TUNE".equals(text)) addMine(new Rx(text, 0, 0, qso.txHz, cycle.seq(cycle.now()), qso.band, false), cycle.startOf(cycle.now())); }
        };
    }

    /** Автовибір частоти TX, годинник за ефіром і GPS/SNTP, сторожі CAT/КСХ/автопілота, журнал для автомата QSO, автокопія журналу (K8: окремі класи). */
    final TxFreq txf = new TxFreq(this);
    final ClockFix clk = new ClockFix(this);
    final Guards guards = new Guards(this);
    final LogGuard logGuard = new LogGuard(this);

    /** Коротке повідомлення для екрана (як Toast в 1.0); екран показує нове за noteSeq. */
    volatile String noteText = "";
    volatile int noteSeq;
    void note(String t) { noteText = t; noteSeq++; Report.ev(t); }

    /** Годинник = база (інтернет / GPS / вручну) + поправка за ефіром (затримка звуку пристрою, залишок). 13.11: GPS/інтернет більше не стирають поправку за ефіром. */
    volatile long clockBase, clockAir;
    long ntpNext = System.currentTimeMillis() + 15000;
    public void clockSetBase(long b) { clk.setBase(b); }

    /** Довідник країн (з файлів оболонки; лінивo). */
    private final Object ctyLock = new Object();
    public Cty cty() {
        Cty c = cty;
        if (c == null) {
            synchronized (ctyLock) { // не монітор app: cty() кличе автомат QSO під своїм монітором
                if (cty == null) { // завантажений раніше cty.dat (CtyUpdate) — якщо цілий; інакше вбудований
                    Cty up = null;
                    try { java.io.File f = ctyFile(); if (f != null && f.isFile()) up = ctyFrom(java.nio.file.Files.readAllBytes(f.toPath())); } catch (Throwable e) { Report.err("завантажений cty.dat", e); } // пошкоджений — вбудований
                    cty = up != null ? up : Cty.load(pf.asset("ua_cty.dat"), pf.asset("ua_cty_adif.txt"), pf.asset("ua_countries.txt"));
                }
                c = cty;
            }
        }
        return c;
    }

    /** Довідник з нового cty.dat або null, якщо файл не розбирається чи країн ≤ 300. */
    Cty ctyFrom(byte[] dat) {
        if (dat == null || dat.length < 10000) return null;
        Cty c = Cty.load(dat, pf.asset("ua_cty_adif.txt"), pf.asset("ua_countries.txt"));
        return c.countries().size() > 300 ? c : null;
    }
    /** Де лежить оновлений cty.dat: дані програми (поруч з текою кешу), не в теці користувача. */
    java.io.File ctyFile() { try { java.io.File d = pf instanceof Dirs ? ((Dirs) pf).dataDir() : null; return d == null ? null : new java.io.File(d, "cty.dat"); } catch (Throwable e) { return null; } }
    void useCty(Cty c) { cty = c; block = null; worked.refresh(true); }

    private volatile Block block;
    /** Приховані континенти (побажання тестер 10.11, як фільтр JTDX): не показуються в «Ефірі», автопілот їх не кличе; розшифровуються, ідуть на PSK Reporter і в «Виклик» як завжди. */
    java.util.Set<String> hiddenCont() {
        java.util.Set<String> s = new java.util.HashSet<String>();
        for (String x : setting("filter.cont", "").toUpperCase(Locale.ROOT).split("[ ,]+")) if (x.matches("EU|AS|AF|NA|SA|OC|AN")) s.add(x);
        return s;
    }

    boolean contHidden(Rx r, java.util.Set<String> hc) {
        if (qso.isMe(r.to) || qso.isMe(r.from)) return false; // мене кличуть — показуємо завжди
        if (qso.haveTarget() && (r.from.equals(qso.target()) || r.to.equals(qso.target()))) return false; // поточне QSO
        Cty.Info ci = r.from.length() >= 3 ? cty().find(r.from) : null;
        return ci != null && hc.contains(ci.cont);
    }

    public Block block() {
        Block b = block;
        if (b == null) { b = new Block(cty()); loadFilter(b); block = b; station.block = b; }
        return b;
    }

    void applyVolume() { if (pf instanceof Devices) ((Devices) pf).setVolume(volume / 100f); }

    void loadFilter(Block b) {
        Set<Integer> h = new HashSet<Integer>();
        for (String x : setting("filter.dxcc", "").split("[ ,|]+")) try { if (!x.isEmpty()) h.add(Integer.parseInt(x)); } catch (NumberFormatException ignored) { }
        List<String> p = new ArrayList<String>();
        for (String x : setting("filter.prefixes", "").toUpperCase(Locale.ROOT).split("[ ,]+")) if (!x.isEmpty()) p.add(x);
        b.hiddenDxcc = h;
        b.hiddenPrefixes = p;
        Set<Integer> hd = new HashSet<Integer>(); // полювання (черга 24)
        for (String x : setting("hunt.dxcc", "").split("[ ,|]+")) try { if (!x.isEmpty()) hd.add(Integer.parseInt(x)); } catch (NumberFormatException ignored) { }
        List<String> hp = new ArrayList<String>();
        for (String x : setting("hunt.prefixes", "").toUpperCase(Locale.ROOT).split("[ ,]+")) if (!x.isEmpty()) hp.add(x);
        b.huntDxcc = hd;
        b.huntPrefixes = hp;
        b.huntOn = "1".equals(setting("hunt.on", "0"));
    }

    /** Власний позивний не з росії/білорусі (рішення UARO 8.11: інакше програма мовчки не працює). */
    public boolean rxOk() { return !Block.isRuBy(qso.myCall); }

    // ------------------------------------------------------------------ налаштування

    /** Значення 2.0 або перенесене з 1.0 (v1.*) або типове. */
    public String setting(String k, String def) {
        String v = store.setting(k);
        if (v == null) {
            String old = V1.get(k);
            if (old != null) v = store.setting("v1." + old);
            if (v == null) v = store.setting("ua." + k); // налаштування 1.0 (ua_mods), напр. qsl_name, my_rig
        }
        return v == null ? def : v;
    }

    static final Map<String, String> V1 = new HashMap<String, String>();
    static { V1.put("my.call", "callsign"); V1.put("my.grid", "grid"); V1.put("band", "band"); V1.put("txhz", "freq"); V1.put("synfreq", "synFreq"); }

    public void set(String k, String v) { store.setSetting(k, v); if ("desk.ptt".equals(k) && lamp != null) lamp.voxModeAt = 0; }

    void loadSettings() {
        qso.myCall = setting("my.call", "").trim().toUpperCase(Locale.ROOT);
        qso.myGrid = setting("my.grid", "").trim().toUpperCase(Locale.ROOT);
        qso.txHz = (float) Math.max(100, Math.min(3000, num(setting("txhz", "1500"), 1500))); // К2: межі, як в Опціях
        qso.syncFreq = "1".equals(setting("synfreq", "0"));
        qso.modifier = setting("cqmod", "");
        qso.autopilot = false; // 14.11: АВТО вмикає й передачу — після запуску не відновлюється, лише натисканням (як TX)
        String nt = store.setting("notify"); // 14.11: «Оповіщення на телефоні» + «Сповіщення, коли мене кличуть» → одна опція phone_alerts (увімкнена, якщо була будь-яка)
        if (nt != null) { if ("0".equals(setting("phone_alerts", "1")) && !"0".equals(nt)) set("phone_alerts", "1"); db.exec("DELETE FROM settings WHERE key = ?", "notify"); }
        try { contest.apply(); } catch (Throwable e) { Report.err("змагання: застосувати", e); }
        try { db.exec("UPDATE qso SET call = replace(replace(call, '<', ''), '>', '') WHERE call LIKE '<%'"); } catch (Throwable ignored) { } // 10.11: test6 писав <ПОЗИВНИЙ> у журнал
        qso.priority = (int) num(setting("ap.priority", "0"), 0);
        qso.apHeard = !"0".equals(setting("ap.heard", "1"));
        qso.noReplyLimit = (int) num(setting("noreply", "5"), 5); qso.stopAfterQso = "stop".equals(setting("after_qso", "cq"));
        station.pttDelayMs = (int) Math.max(0, Math.min(2000, num(setting("pttdelay", "100"), 100))); // К2: межі, як в Опціях — не зсунути передачу в чужий слот
        station.txDelayMs = (int) Math.max(0, Math.min(2500, num(setting("txdelay", "500"), 500)));
        AudioIn.fixMode = (int) num(setting("rate_fix", "0"), 0);
        station.deep = !"0".equals(setting("deep", "1")); station.rxLo = "1".equals(setting("rx_wide", "0")) ? 100 : 200; // 29.11: прийом від 100 Гц
        volume = (int) num(setting("volume", "100"), 100);
        clockBase = (long) num(setting("clock.offset", "0"), 0); clockAir = (long) num(setting("clock.air", "0"), 0); cycle.offsetMs = clockBase + clockAir;
        applyVolume();
        long band = (long) num(setting("band", "14074000"), 14074000);
        applyBand(band, false);
    }

    static double num(String s, double def) { try { return Double.parseDouble(s.trim()); } catch (Exception e) { return def; } }

    void applyBand(long hz, boolean save) {
        station.stopTx();
        if (qso.band != hz && qso.haveTarget()) { qso.toCq(); Report.ev("Зміна частоти: ціль скинуто на CQ"); } // інша частота — попередній кореспондент тут не чує
        if (qso.band != hz) station.newBand(); // В6: записане на старому діапазоні не розшифровувати
        qso.band = hz;
        station.setFt4("FT4".equals(Bands.modeOf(hz)));
        if (save) { set("band", String.valueOf(hz)); pf.setDial(hz); }
    }

    // ------------------------------------------------------------------ звук

    volatile float inGain = 1f;
    int gainTick;

    /** Приймач 12 кГц для {@link AudioIn}: станція + водоспад + рівень входу. */
    public final AudioIn.Sink sink = new AudioIn.Sink() {
        public void onAudio(float[] x, int off, int len, long wallMs) {
            if (!rxOk()) return;
            if (dev.active()) dev.fill(x, off, len, wallMs);
            if ((gainTick++ & 63) == 0) inGain = (float) Math.pow(10, num(setting("in_gain_db", "0"), 0) / 20.0);
            float g = inGain;
            if (g != 1f) for (int i = 0; i < len; i++) x[off + i] *= g; // 1.0 «Підсилення входу»: декодер, водоспад, індикатор
            station.onAudio(x, off, len, wallMs);
            wf.feed(x, off, len);
            double s = 0, pk = 0;
            for (int i = 0; i < len; i++) { float a = x[off + i]; s += a * a; if (Math.abs(a) > pk) pk = Math.abs(a); }
            if (len > 0) { inputDb = (float) (10 * Math.log10(s / len + 1e-12)); inputPeak = (float) pk; lastAudioAt = System.currentTimeMillis(); }
        }
    };

    long lastRow = 0;

    /** Таймер оболонки (20–50 мс). */
    public void tick() {
        station.tick();
        lamp.voxTick();
        long now = cycle.now();
        if (now - lastRow >= Waterfall.MS_PER_ROW) { // рівно 10 рядків/с, незалежно від кроку таймера
            lastRow = now - lastRow > 1000 ? now : lastRow + Waterfall.MS_PER_ROW;
            wf.row(now);
        }
        if (now - lastQrzTick >= 1000) { lastQrzTick = now; try { guards.apLimits(); } catch (Throwable ignored) { } try { guards.meterTick(); } catch (Throwable ignored) { } try { guards.catGuard(); } catch (Throwable ignored) { } try { guards.audioGuard(); } catch (Throwable ignored) { } try { guards.txLimit(); } catch (Throwable ignored) { } try { txf.tick(); } catch (Throwable ignored) { } try { guards.catProbe(); } catch (Throwable ignored) { } try { guards.idleOff(); } catch (Throwable ignored) { } try { voxCheck.tick(); } catch (Throwable ignored) { } if (lgAt > 0 && System.currentTimeMillis() > lgAt) { lgAt = 0; Bg.start(new Runnable() { public void run() { try { logGuard.check(); } catch (Throwable ignored) { } } }, "ft8ua-logguard"); } try { qrz.tick(System.currentTimeMillis()); } catch (Throwable ignored) { } if (++remoteTick % 5 == 0) try { remote.apply(); } catch (Throwable ignored) { } try { TestLog.tick(this, System.currentTimeMillis()); } catch (Throwable ignored) { } if (remoteTick == 3) { CrashBox.onStart(this); CtyUpdate.start(this); CacheClean.auto(this); updater.autoStart(); } if (station.transmitting()) lastTxSeen = now; if (remoteTick % 60 == 7 && now - lastTxSeen < 30 * 60000L && !dev.active()) try { pskHeard.refresh(); } catch (Throwable ignored) { } // «Приймав N тому» свіже, поки працюємо на передачу (PSK сам не частіше 5 хв)
            if (System.currentTimeMillis() >= ntpNext && !station.transmitting()) { ntpNext = System.currentTimeMillis() + 30 * 60 * 1000L; if (!"0".equals(setting("ntp_auto", "1"))) { Bg.start(new Runnable() { public void run() { String m = syncTime(); if (m.startsWith("Не вдалося")) ntpNext = System.currentTimeMillis() + 5 * 60 * 1000L; } }, "ft8ua-sntp-auto"); } }
            if (pf instanceof Gps && System.currentTimeMillis() >= gpsNext) { gpsNext = System.currentTimeMillis() + 30 * 60 * 1000L; if (!"0".equals(setting("gps_time_auto", "1")) && System.currentTimeMillis() - (long) num(setting("ntp_at", "0"), 0) > 2 * 3600 * 1000L) clk.gpsSync(true); /* GPS — лише коли інтернет-часу давно немає (точніший) */ } }
    }
    long lastQrzTick;
    int remoteTick;
    volatile long lastTxSeen;

    // ------------------------------------------------------------------ трансивер

    /** CI-V адреса: задана вручну (desk.civ, hex) або типова для моделі. */
    public int rigCiv(ua.ft8ua.core.cat.Rigs.Rig r) {
        String v = setting("desk.civ", "").trim();
        if (v.matches("[0-9A-Fa-f]{1,2}")) return Integer.parseInt(v, 16);
        return r == null ? 0x94 : r.civ;
    }

    /** Швидкість порту: задана вручну (desk.baud) або типова для моделі. */
    public int rigBaud(ua.ft8ua.core.cat.Rigs.Rig r) {
        int b = (int) num(setting("desk.baud", "0"), 0);
        if (ua.ft8ua.core.cat.Rigs.baudOk(b)) return b; // 24.11: 9800, 34800 (одруки) — типова для моделі
        return r == null || r.baud == 0 ? 9600 : r.baud;
    }

    /** CAT зник під час роботи (сторожа CAT — Guards): лампа «CAT втрачено», передачу вимкнено. */
    public volatile boolean catLost, audioLost;

    // ------------------------------------------------------------------ ефір

    /** Мітки водоспаду (1.0 «Мітки»): рядок водоспаду, частота, текст, вид (0 — звичайне, 1 — CQ, 2 — мені). */
    final List<Object[]> marks = new ArrayList<Object[]>();

    void onDecoded(long slot, List<Rx> fresh, boolean full) {
        lastDecodeAt = System.currentTimeMillis();
        if (!fresh.isEmpty()) { lastHeardAt = lastDecodeAt; if (firstHeardAt == 0) firstHeardAt = lastDecodeAt; }
        boolean called = false;
        synchronized (heard) { // К4: під heard — лише список (без app, бази й інших замків)
            for (Rx r : fresh) heard.add(new Heard(r, slot, false));
            while (heard.size() > 300) heard.remove(0);
        }
        for (Rx r : fresh) {
            synchronized (marks) { // 1.0 WfHist: повний текст у своєму циклі, без повторів; уже в журналі — закреслено
                boolean dup = false;
                for (int q = marks.size() - 1; q >= 0 && q >= marks.size() - 60; q--) if ((Long) marks.get(q)[0] == slot && r.text.equals(marks.get(q)[2])) { dup = true; break; }
                if (!dup) marks.add(new Object[]{slot, r.freqHz, r.text, qso.isMe(r.to) ? 2 : r.isCQ() ? 1 : 0, "вже є".equals(worked.tag(r.from, Bands.meters(r.band)))});
                while (marks.size() > 400) marks.remove(0);
            }
            pskHeard.note(r, slot);
            if (!r.grid().isEmpty() && r.from.length() >= 3)
                db.exec("INSERT OR REPLACE INTO call_grid (call, grid, updated_at) VALUES (?,?,?)", r.from, r.grid(), cycle.now());
            if (!qso.isMe(r.to) && !qso.isMe(r.from) && followed(r) && !block().blocked(r.from)) addMine(r, slot); // 1.0: повідомлення відстежуваних позивних — у «Виклику»
            if (qso.isMe(r.to)) { addMine(r, slot); if (!called) { called = true; lastCaller = r.from; if (pf instanceof Alerts && !"0".equals(setting("phone_alerts", "1"))) try { ((Alerts) pf).called(r.from, r.snr, r.text); } catch (Throwable e) { Report.err("сповіщення: кличуть", e); } } }
        }
        if (called) callSeq++;
    }

    /** Очистити списки ефіру й «Виклику». */
    public void clearLists() {
        synchronized (heard) { heard.clear(); }
        synchronized (mine) { mine.clear(); }
    }

    /** Відстежувані позивні (1.0: таблиця followCallsigns, переноситься з 1.0). */
    private volatile java.util.Set<String> followSet;
    private final Object followLock = new Object();
    /** К4: свій замок, не монітор app (потік розшифровки кличе це для кожного декоду); набір — потокобезпечний. */
    java.util.Set<String> follows() {
        java.util.Set<String> f = followSet;
        if (f != null) return f;
        synchronized (followLock) {
            if (followSet == null) {
                f = java.util.Collections.newSetFromMap(new java.util.concurrent.ConcurrentHashMap<String, Boolean>());
                try { for (Object[] o : db.query("SELECT call FROM follow")) if (o[0] != null) f.add(String.valueOf(o[0]).toUpperCase(Locale.ROOT)); } catch (Throwable ignored) { }
                followSet = f;
            }
            return followSet;
        }
    }

    /** Зупинити передачу й АВТО: команди stop/rx, «Стоп TX» у шторці, обрив зв'язку з сайтом (К3, В1). Без монітора app (К4, В9): спершу TX, потім база. */
    public void stopAll() {
        qso.autopilot = false;
        qso.setActivated(false);
        station.stopTx();
        set("autopilot", "0");
    }
    void follow(String call) {
        if (call == null) return;
        String c = call.trim().toUpperCase(Locale.ROOT);
        if (c.length() < 3 || c.startsWith("<")) return;
        if (follows().add(c)) try { db.exec("INSERT OR IGNORE INTO follow (call) VALUES (?)", c); } catch (Throwable e) { Report.err("стежити: запис", e); }
    }
    void unfollow(String call) {
        String c = call == null ? "" : call.trim().toUpperCase(Locale.ROOT);
        follows().remove(c);
        try { db.exec("DELETE FROM follow WHERE call = ?", c); } catch (Throwable e) { Report.err("стежити: видалити", e); }
    }
    boolean followed(Rx r) {
        java.util.Set<String> f = follows();
        if (f.isEmpty()) return false;
        return (r.from != null && f.contains(r.from.toUpperCase(Locale.ROOT))) || (r.to != null && !r.to.isEmpty() && !"CQ".equals(r.to) && f.contains(r.to.toUpperCase(Locale.ROOT)));
    }

    void addMine(Rx r, long slot) {
        synchronized (mine) { mine.add(new Heard(r, slot, true)); while (mine.size() > 100) mine.remove(0); }
    }

    Heard find(String key) {
        if (key == null) return null;
        for (List<Heard> l : java.util.Arrays.asList(heard, mine)) synchronized (l) { for (int i = l.size() - 1; i >= 0; i--) if (l.get(i).key().equals(key)) return l.get(i); } // Н1: і «Виклик» (свої TX, старші)
        return null;
    }

    // ------------------------------------------------------------------ журнал (Env автомата QSO)

    String meters() { return Bands.meters(qso.band); }

    /** Підпис QSO в журналі/QRZ, як в 1.0: «Distance: 1257 km, QSO by FT8UA» (без локаторів — «QSO by FT8UA»); SWL лишається SWL. */
    static String qsoSign(String myGrid, String grid, String old) {
        String kind = old != null && old.toUpperCase(Locale.ROOT).contains("SWL BY") ? "SWL" : "QSO";
        try {
            String a = myGrid == null ? "" : myGrid.trim(), b = grid == null ? "" : grid.trim();
            if (a.length() >= 4 && b.length() >= 4 && Locator.isGrid4(a.substring(0, 4)) && Locator.isGrid4(b.substring(0, 4)))
                return "Distance: " + Locator.distanceKm(a, b) + " km, " + kind + " by FT8UA";
        } catch (Throwable ignored) { } // зіпсований локатор у журналі — підпис без відстані
        return kind + " by FT8UA";
    }

    static String utcDate(long t) { SimpleDateFormat f = new SimpleDateFormat("yyyyMMdd", Locale.ROOT); f.setTimeZone(TimeZone.getTimeZone("UTC")); return f.format(new Date(t)); }
    static String utcTime(long t) { SimpleDateFormat f = new SimpleDateFormat("HHmmss", Locale.ROOT); f.setTimeZone(TimeZone.getTimeZone("UTC")); return f.format(new Date(t)); }
    /** Частота журналу, як 1.0: частота трансивера, «%d.%06d» МГц. */
    static String mhz(long hz) { return String.format(Locale.ROOT, "%d.%06d", hz / 1000000, hz % 1000000); }

    // ------------------------------------------------------------------ веб-API (формати 2.0, екран web/ua2.html)

    public Http.Response handle(Http.Request r) { return WebApi.handle(this, r); }

    String plat(Http.Request r) { return WebApi.plat(this, r); }

    /** Адреси вебу 1.0 (app.html і його картинки) — тепер ведуть на головну. */
    static final java.util.Set<String> OLD_PATHS = new java.util.HashSet<String>(java.util.Arrays.asList(
            "/index.html", "/app.html", "/web", "/api/today", "/api/logstat", "/api/voxok", "/api/day.png", "/api/map.png", "/api/qsl.png",
            "/api/qslday.html", "/api/qslprev.png", "/api/dxcc.html", "/api/logsum.png", "/api/qslbg.html", "/api/report.txt")); // /api/report.zip — знову діє: архів звіту 2.0

    static String hms(long t) { String s = utcTime(t); return s.substring(0, 2) + ":" + s.substring(2, 4) + ":" + s.substring(4, 6); }

    final Worked worked = new Worked(this);
    final PskHeard pskHeard = new PskHeard(this);
    final OpenNow openNow = new OpenNow(this);
    final HeardWeak heardWeak = new HeardWeak(this);
    final VoxCheck voxCheck = new VoxCheck(this);
    final Qrz qrz = new Qrz(this);
    final Session session = new Session(this);

    /** 21.11 (автор, 2а): ключ власника на цей запуск — лише екрану програми (UiKey). */
    final String uiKey; public String ownerKey() { return uiKey; }

    /** Позивний станції (як поле «Позивний» в Опціях). */
    void setMyCall(String c) {
        c = c == null ? "" : c.trim().toUpperCase(Locale.ROOT); if (dev.active() && dev.realCall != null) { dev.realCall = c; set("my.call", c); return; } // тестовий ефір: справжній — після виходу
        if (!c.equals(qso.myCall)) { // новий позивний — не передаємо зі старим
            boolean was = qso.activated() || qso.autopilot;
            qso.setActivated(false); station.stopTx(); qso.toCq();
            if (qso.autopilot) { qso.autopilot = false; set("autopilot", "0"); } // Ж1 (19.11): АВТО не світиться без передачі
            if (was && qso.myCall.length() > 0) note("Позивний змінено — передачу й АВТО вимкнено. Увімкніть знову.");
        }
        qso.myCall = c; set("my.call", c);
    }
    /** Тип пристрою для сторінки входу ft8ua.uaro.org.ua: "pc" або "phone" (задає оболонка). */
    public volatile String deviceKind = "pc"; public volatile long uiSeenAt; // 29.11: uiSeenAt — останнє опитування з видимого екрана на пристрої (ПК: сповіщення ОС, коли вікна не видно > 5 с)
    /** Порт локального веб-сервера (для адреси «у локальній мережі»). */
    public volatile int localPort;
    /** Оболонка перезапускає локальний сервер: true — доступ з локальної мережі, false — лише цей пристрій. */
    public interface Lan { void lan(boolean on); }
    public boolean lanOn() { return true; } // 10.11 (автор): локальна мережа завжди, як 1.0; перемикач прибрано
    final Remote remote = new Remote(this);
    final Updater updater = new Updater(this);
    final Qsl qsl = new Qsl(this);
    final WavRec wavRec = new WavRec(this);

    /** Шаблон QSL з 1.0 (файл qsl_template.img тієї самої програми) — один раз, якщо в 2.0 шаблону ще немає. */
    public void importQslTemplate(byte[] img) {
        if (img == null || img.length < 16 || !qsl.kind().isEmpty() || "1".equals(setting("qsl_tpl_imported", "0"))) return;
        boolean png = img[1] == 'P' && img[2] == 'N' && img[3] == 'G', jpg = (img[0] & 0xFF) == 0xFF && (img[1] & 0xFF) == 0xD8;
        if (!png && !jpg || img.length > 8_000_000) return;
        qsl.setTemplate("data:image/" + (png ? "png" : "jpeg") + ";base64," + ua.ft8ua.core.web.Base64.enc(img));
        set("qsl_tpl_imported", "1");
        Report.ev("Шаблон QSL перенесено з 1.0");
    }
    final DayStats dayStats = new DayStats(this);

    String state() { return StateJson.state(this); }

    static String hex(int c) { return String.format(Locale.ROOT, "#%06X", c & 0xFFFFFF); }

    static String ok(boolean ok, String msg) { return new Json().obj().kv("ok", ok).kv("msg", msg).end().toString(); }

    static final String NEED_CALL = "Спершу вкажіть свій позивний і локатор: Опції → Станція";

    void runImport(final java.io.File f, final boolean restore) { WebApi.runImport(this, f, restore); }

    long gpsNext = System.currentTimeMillis() + 20000;

    /** Синхронізація годинника програми з інтернетом (SNTP); системний годинник не змінюється (оболонки, Опції). */
    public String syncTime() { return clk.syncTime(); }

    /** Початок періоду карти (UTC yyyyMMddHHmmss) або null — весь час (1.0 LogTools.periodSince). */
    static final long STARTED_AT = System.currentTimeMillis();
    static volatile long mapClearAt;

    static long periodSinceMs(String code) { return LogApi.periodSinceMs(code); }

    static String periodSince(String code) { return LogApi.periodSince(code); }

    // ---- 1.0 TopBar.dayLine: «сьогодні: N QSO · K країн · S% успішних · мене чули P» (раз на 30 с, у фоні)
    volatile String dayLineText = "";
    volatile long dayLineAt;
    volatile boolean dayLineBusy;

    // ---- 1.0 LogGuard: захист журналу. Користувач сам видалив/очистив — зменшення не тривога; інакше пропонуємо повернути з автокопії.
    volatile int lgMissing;
    long lgAt = System.currentTimeMillis() + 15000;
    volatile boolean shrinkOk;

    /** 1.0: споти на PSK Reporter — увімкнено в опціях, не тестовий ефір, VOX підтверджено, є позивний. */
    void pskSpots(long slot, List<Rx> all) {
        if ("0".equals(setting("psk_spot", "1")) || dev.active() || !lamp.voxOk() || qso.txBlocked()) return;
        if (session.ok()) PskReporter.add(all, cycle.startOf(slot), station.ft4() ? "FT4" : "FT8", qso.myCall, qso.myGrid); // 1.0: чужий позивний — у PSK Reporter нічого
    }

    long maxQsoId() { List<Object[]> r = db.query("SELECT MAX(id) FROM qso"); return r.isEmpty() || r.get(0)[0] == null ? 0 : ((Number) r.get(0)[0]).longValue(); }

    static String s(Object o) { return o == null ? "" : String.valueOf(o); }

    public void close() { station.close(); List<Thread> left = Bg.stopAll(800); if (!left.isEmpty()) Report.ev("Вихід: не зупинились потоки " + left); } // K4: усі фонові потоки ядра

    static byte[] utf8(String s) { return s.getBytes(StandardCharsets.UTF_8); }
}
