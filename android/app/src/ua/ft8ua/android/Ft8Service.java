package ua.ft8ua.android;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.AudioTrack;
import android.media.MediaRecorder;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;
import ua.ft8ua.core.App;
import ua.ft8ua.core.AudioIn;
import ua.ft8ua.core.Cycle;
import ua.ft8ua.core.Station;
import ua.ft8ua.core.cat.Cat;
import ua.ft8ua.core.cat.Rigs;
import ua.ft8ua.core.web.LocalServer;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Фонова служба FT8UA 2.0: ядро (App), запис і передача звуку, CAT (Bluetooth; USB — бібліотекою usb-serial-for-android),
 * локальний веб-сервер для екрана (WebView) і браузера в мережі. Працює з вимкненим екраном (служба переднього плану).
 */
public final class Ft8Service extends Service {
    /** Ключ власника поточного запуску ядра (App.ownerKey) — для моста MainActivity. */
    static volatile String uiKey;
    /** Значок 2.0 у шторці (ic_stat_ft8ua), не такий, як в 1.0. */
    int statIcon(int def) { int id = getResources().getIdentifier("ic_stat_ft8ua", "drawable", getPackageName()); return id != 0 ? id : def; }

    public static final int PORT = 7052;
    static volatile Ft8Service self;
    static volatile String startError = "";
    /** Сервер слухає порт — екран можна вантажити. */
    static volatile boolean ready;

    App app;
    LocalServer server;
    AndroidDb db;
    volatile boolean running;
    PowerManager.WakeLock wake;
    volatile AudioRecord rec; // читають потоки запису, передачі й веб
    volatile AudioTrack track;
    volatile int inRate, outRate = 48000;
    volatile boolean outFloat;
    volatile float volume = 1f;
    volatile AudioIn audioIn;
    /** Мова інтерфейсу English (Опції → Оформлення) — для сповіщень у шторці. */
    boolean en() { try { return app != null && "1".equals(app.setting("lang", "0")); } catch (Throwable e) { return false; } }
    volatile Cat cat;
    final BtSerial bt = new BtSerial();
    final UsbSerial usb = new UsbSerial();
    volatile ua.ft8ua.core.cat.Rigctl rigctl; // 29.11 (правило 10): Hamlib rigctld у мережі — як на ПК
    android.content.BroadcastReceiver usbRx;
    Thread recThread, timer, txThread;
    String soundErr = "";

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && "stop".equals(intent.getAction())) { stopSelf(); return START_NOT_STICKY; }
        if (intent != null && "fg".equals(intent.getAction())) startFg();
        if (intent != null && "stoptx".equals(intent.getAction())) { try { app.stopAll(); } catch (Throwable ignored) { } } // 1.0 «Стоп TX» у сповіщенні; В1: вимикає й АВТО // дозвіл на мікрофон щойно дали — оновити тип служби
        return START_NOT_STICKY; // 10.11: без перезапуску у фоні (Android 14 не дозволяє мікрофон з фону → «періодично перестає працювати»)
    }

    @Override public void onCreate() {
        super.onCreate();
        self = this;
        Crash.install(this);
        startFg();
        // 10.11: запуск (база, перенесення з 1.0, cty, звук, трансивер) — у фоні: на головному потоці це давало чорний екран і «не відповідає»
        Thread init = new Thread(new Runnable() { public void run() { init(); } }, "ft8ua-init");
        init.setPriority(Thread.MAX_PRIORITY);
        init.start();
    }

    void init() {
        try {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ft8ua:air");
            if (destroyed) return;
            wake.acquire();
            getDatabasePath("ft8ua2.db").getParentFile().mkdirs();
            db = new AndroidDb(getDatabasePath("ft8ua2.db").getPath());
            migrate10(db);
            app = new App(db, new Plat(), Cycle.SYSTEM);
            if ("?".equals(app.setting("theme", "?")) && app.setting("callsign", "").isEmpty()) // 29.11 (правило 10): нова установка — тема системи, як на ПК
                app.set("theme", (getResources().getConfiguration().uiMode & android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES ? "0" : "1");
            app.deviceKind = "phone";
            try { // шаблон QSL-картки з 1.0 (той самий пакет при оновленні)
                java.io.File qt = new java.io.File(getFilesDir(), "qsl_template.img");
                if (qt.exists() && qt.length() < 8_000_000) app.importQslTemplate(java.nio.file.Files.readAllBytes(qt.toPath()));
            } catch (Throwable e) { ua.ft8ua.core.Report.err("QSL-шаблон зі старої теки", e); }
            app.reportToTelegram = true;
            if (destroyed) { app.close(); if (wake.isHeld()) wake.release(); return; }
            running = true;
            openRig();
            openSound();
            uiKey = app.ownerKey(); // 21.11 (2а): для моста ua2.key — лише WebView програми
            server = new LocalServer(PORT, app);
            server.spoolDir = getCacheDir();
            server.start(!app.lanOn()); // 10.11: локальна мережа — як у 1.0, увімкнена одразу
            app.localPort = PORT;
            timer = new Thread(new Runnable() {
                public void run() {
                    while (running) {
                        try { app.tick(); } catch (Throwable e) { android.util.Log.e("FT8UA2", "tick", e); }
                        try { fgTick(); } catch (Throwable e) { ua.ft8ua.core.Report.err("сповіщення служби", e); }
                        try { Thread.sleep(20); } catch (InterruptedException e) { return; }
                    }
                }
            }, "ft8ua-timer");
            timer.setPriority(Thread.MAX_PRIORITY);
            timer.start();
            if (!"0".equals(app.setting("clock.auto", "1"))) new Thread(new Runnable() { public void run() { app.syncTime(); } }, "ft8ua-sntp").start();
            if (destroyed) { // onDestroy пройшов, поки йшов запуск — прибрати все, що встигли відкрити
                running = false; closeSound(); bt.close(); usb.close(); if (usbRx != null) try { unregisterReceiver(usbRx); } catch (Throwable ignored) { } if (server != null) server.stop(); app.close(); if (wake.isHeld()) wake.release(); return;
            }
            startError = "";
            ready = true;
            android.util.Log.i("FT8UA2", "ready: server " + server.port() + ", sound " + (audioIn == null ? soundErr : inRate + " Hz") + ", rig " + (cat == null ? "-" : "ok"));
        } catch (Throwable e) {
            startError = String.valueOf(e);
            android.util.Log.e("FT8UA2", "start", e);
        }
    }

    /** Перший запуск 2.0 поверх 1.0 (той самий пакет): журнал, налаштування, стежені, локатори з бази 1.0 (data.db) і налаштувань ua_mods. */
    void migrate10(AndroidDb dst) {
        try {
            java.io.File old = getDatabasePath("data.db");
            if (!old.exists()) return;
            ua.ft8ua.core.db.LogStore ls = new ua.ft8ua.core.db.LogStore(dst);
            ls.create();
            if ("1".equals(ls.setting("migrated_from_10"))) return;
            AndroidDb o = new AndroidDb(old.getPath(), true);
            try {
                ua.ft8ua.core.db.Migrate10.Report r = ua.ft8ua.core.db.Migrate10.run(o, ls, getSharedPreferences("ua_mods", MODE_PRIVATE).getAll(), System.currentTimeMillis());
                android.util.Log.i("FT8UA2", "migrate 1.0: " + r);
            } finally { o.close(); }
        } catch (Throwable e) { android.util.Log.e("FT8UA2", "migrate", e); }
    }

    volatile String fgStatus = null;
    long fgAt;

    /** 1.0 KeepAliveService: «FT8UA працює», рядок стану, кнопка «Стоп TX», канал «Робота у фоні». */
    Notification fgBuild() {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel("keepalive", en() ? "Background work" : "Робота у фоні", NotificationManager.IMPORTANCE_LOW);
            ch.setShowBadge(false);
            nm.createNotificationChannel(ch);
            try { nm.deleteNotificationChannel("air"); } catch (Throwable ignored) { } // старого каналу може не бути
        }
        Intent open = new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pi = PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, "keepalive") : new Notification.Builder(this);
        b.setContentTitle(en() ? "FT8UA is running" : "FT8UA працює").setContentText(fgStatus == null ? (en() ? "Receiving" : "Прийом") : fgStatus)
                .setSmallIcon(statIcon(android.R.drawable.stat_sys_headset)).setContentIntent(pi).setOngoing(true).setOnlyAlertOnce(true);
        try {
            PendingIntent sp = PendingIntent.getService(this, 2, new Intent(this, Ft8Service.class).setAction("stoptx"), PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            b.addAction(new Notification.Action.Builder(null, en() ? "Stop TX" : "Стоп TX", sp).build());
            // «Вимкнути» — відкриває програму з вікном підтвердження (утримання кнопки), а не вимикає одразу
            PendingIntent qp = PendingIntent.getActivity(this, 3, new Intent(this, MainActivity.class).setAction("quitask").addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            b.addAction(new Notification.Action.Builder(null, en() ? "Turn off" : "Вимкнути", qp).build());
        } catch (Throwable e) { ua.ft8ua.core.Report.err("кнопки сповіщення", e); }
        return b.build();
    }

    /** 1.0 statusUpdate: «Слухаю 14.074MHz (20m)», «CQ · …», «QSO з … · …», «Автопілот · … · QSO: N». */
    void fgTick() {
        long now = System.currentTimeMillis();
        if (now - fgAt < 1000) return;
        fgAt = now;
        ua.ft8ua.core.QsoEngine q = app.qso;
        long f = q.band;
        String band = String.format(Locale.ROOT, "%d.%03dMHz (%s)", f / 1000000, (f % 1000000) / 1000, ua.ft8ua.core.Bands.meters(f));
        boolean en = en();
        String st = (en ? "Listening " : "Слухаю ") + band;
        if (q.activated()) {
            st = q.haveTarget() ? (en ? "QSO with " : "QSO з ") + q.target() + " · " + band : "CQ · " + band;
            if (q.autopilot) st = (en ? "Autopilot · " : "Автопілот · ") + st + (q.apQso > 0 ? " · QSO: " + q.apQso : "");
        }
        if (st.equals(fgStatus)) return;
        fgStatus = st;
        try { ((NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE)).notify(1, fgBuild()); } catch (Throwable e) { ua.ft8ua.core.Report.err("оновлення сповіщення", e); }
    }

    void startFg() {
        Notification n = fgBuild();
        // 10.11: Android 14 вбиває програму (SecurityException), якщо тип «мікрофон» без дозволу на мікрофон
        // (перший запуск — дозвіл ще не дали) або служба перезапускається у фоні. Тип — лише той, на який є дозвіл; помилка не валить програму.
        boolean mic = checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED;
        int[] types = Build.VERSION.SDK_INT >= 30
                ? new int[]{(mic ? ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE : 0) | ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE, mic ? ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE : -1, 0}
                : new int[]{0};
        for (int t : types) {
            if (t < 0) continue;
            try {
                if (Build.VERSION.SDK_INT >= 30 && t != 0) startForeground(1, n, t); else startForeground(1, n);
                return;
            } catch (Throwable e) { android.util.Log.e("FT8UA2", "startForeground " + t, e); Crash.note(this, "startForeground " + t, e); }
        }
    }

    /** Служба вже знищується — init() у фоні не повинен нічого запускати (перевірка коду: гонка init/onDestroy). */
    volatile boolean destroyed;

    @Override public void onDestroy() {
        destroyed = true;
        running = false;
        ready = false;
        try { app.station.stopTx(); } catch (Throwable e) { ua.ft8ua.core.Report.err("вихід: зупинка TX", e); }
        closeSound();
        bt.close();
        usb.close();
        if (usbRx != null) try { unregisterReceiver(usbRx); } catch (Throwable ignored) { }
        if (server != null) server.stop();
        if (app != null) app.close();
        if (wake != null && wake.isHeld()) wake.release();
        self = null;
        super.onDestroy();
    }

    // ------------------------------------------------------------------ звук

    AudioDeviceInfo device(boolean in, String name) {
        AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        AudioDeviceInfo[] ds = am.getDevices(in ? AudioManager.GET_DEVICES_INPUTS : AudioManager.GET_DEVICES_OUTPUTS);
        if (name != null && !name.isEmpty()) for (AudioDeviceInfo d : ds) if (label(d).equals(name)) return d;
        for (AudioDeviceInfo d : ds) if (d.getType() == AudioDeviceInfo.TYPE_USB_DEVICE || d.getType() == AudioDeviceInfo.TYPE_USB_HEADSET) return d; // кодек трансивера
        return null;
    }

    static String label(AudioDeviceInfo d) {
        String t;
        switch (d.getType()) {
            case AudioDeviceInfo.TYPE_USB_DEVICE: case AudioDeviceInfo.TYPE_USB_HEADSET: t = "USB"; break;
            case AudioDeviceInfo.TYPE_BUILTIN_MIC: t = "Мікрофон"; break;
            case AudioDeviceInfo.TYPE_BUILTIN_SPEAKER: t = "Динамік"; break;
            case AudioDeviceInfo.TYPE_WIRED_HEADSET: case AudioDeviceInfo.TYPE_WIRED_HEADPHONES: t = "Гарнітура"; break;
            case AudioDeviceInfo.TYPE_BLUETOOTH_SCO: case AudioDeviceInfo.TYPE_BLUETOOTH_A2DP: t = "Bluetooth"; break;
            default: t = "Тип " + d.getType();
        }
        CharSequence pn = d.getProductName();
        return t + (pn == null ? "" : ": " + pn) + " #" + d.getId();
    }

    synchronized void openSound() {
        closeSound();
        soundErr = "";
        AudioDeviceInfo inDev = device(true, app.setting("desk.in", "")), outDev = device(false, app.setting("desk.out", ""));
        int[] srcs = {MediaRecorder.AudioSource.UNPROCESSED, MediaRecorder.AudioSource.VOICE_RECOGNITION, MediaRecorder.AudioSource.MIC};
        int want = -1; try { want = Integer.parseInt(app.setting("in_source", "-1").trim()); } catch (Exception ignored) { } // 1.0 «Обробка входу»: вибране джерело, а якщо не відкрилось — авто
        if (want >= 0) srcs = new int[]{want, MediaRecorder.AudioSource.UNPROCESSED, MediaRecorder.AudioSource.VOICE_RECOGNITION, MediaRecorder.AudioSource.MIC};
        for (int r : new int[]{48000, 44100, 12000}) {
            for (int src : srcs) {
                try {
                    int min = AudioRecord.getMinBufferSize(r, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
                    if (min <= 0) continue;
                    AudioRecord a = new AudioRecord(src, r, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, Math.max(min, r / 5 * 2));
                    if (a.getState() != AudioRecord.STATE_INITIALIZED) { a.release(); continue; }
                    if (inDev != null) a.setPreferredDevice(inDev);
                    try { a.startRecording(); } catch (Throwable e) { a.release(); throw e; } // перевірка коду: не лишати AudioRecord при помилці
                    rec = a; inRate = r;
                    break;
                } catch (Throwable e) { soundErr = "Запис: " + e.getMessage(); }
            }
            if (rec != null) break;
        }
        if (rec == null) { if (soundErr.isEmpty()) soundErr = "Запис недоступний (дозвіл на мікрофон?)"; return; }
        final AudioRecord a = rec;
        final AudioIn ai = new AudioIn(inRate, app.sink, new AudioIn.Clock() { public long ms() { return app.cycle.now(); } });
        audioIn = ai;
        recThread = new Thread(new Runnable() {
            public void run() {
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_AUDIO);
                short[] s = new short[inRate / 50];
                while (running && rec == a) {
                    int n = a.read(s, 0, s.length);
                    if (n > 0) ai.write(s, 0, n);
                    else if (n < 0) try { Thread.sleep(20); } catch (InterruptedException e) { return; }
                }
            }
        }, "ft8ua-rec");
        recThread.start();
        // передача
        try {
            int or; try { or = Integer.parseInt(app.setting("out_rate", "48000").trim()); } catch (Exception e) { or = 48000; }
            if (or != 12000 && or != 24000) or = 48000;
            boolean fl = "32".equals(app.setting("out_bits", "16"));
            int enc = fl ? AudioFormat.ENCODING_PCM_FLOAT : AudioFormat.ENCODING_PCM_16BIT;
            int min = AudioTrack.getMinBufferSize(or, AudioFormat.CHANNEL_OUT_MONO, enc);
            AudioTrack t = new AudioTrack(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build(),
                    new AudioFormat.Builder().setSampleRate(or).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).setEncoding(enc).build(),
                    Math.max(min, or / 5 * 2 * (fl ? 4 : 2)), AudioTrack.MODE_STREAM, AudioManager.AUDIO_SESSION_ID_GENERATE);
            if (outDev != null) t.setPreferredDevice(outDev);
            outFloat = fl;
            track = t; outRate = or;
        } catch (Throwable e) { soundErr = "Передача: " + e.getMessage(); }
    }

    synchronized void closeSound() {
        AudioRecord a = rec;
        rec = null;
        audioIn = null; // перевірка коду: інакше стан показував «запис 48000 Гц» після закриття звуку
        if (a != null) { try { a.stop(); } catch (Throwable ignored) { } a.release(); }
        stopPlay();
        if (track != null) { track.release(); track = null; }
    }

    final Station.AudioOut out = new Station.AudioOut() {
        public int rate() { return outRate; }
        public void play(float[] wave) {
            final AudioTrack t = track;
            if (t == null) return;
            stopPlay();
            AudioIn ai = audioIn;
            final float[] w = ai == null ? wave : ai.fixTx(wave);
            txThread = new Thread(new Runnable() {
                public void run() {
                    android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_AUDIO);
                    short[] b = new short[2048];
                    float[] fb = new float[2048];
                    boolean fl = outFloat;
                    float v = volume;
                    t.play();
                    int i = 0;
                    while (i < w.length && !Thread.currentThread().isInterrupted()) {
                        int n = Math.min(b.length, w.length - i);
                        if (fl) {
                            for (int k = 0; k < n; k++) fb[k] = Math.max(-1f, Math.min(1f, w[i + k] * v));
                            t.write(fb, 0, n, AudioTrack.WRITE_BLOCKING);
                        } else {
                            for (int k = 0; k < n; k++) b[k] = (short) Math.round(Math.max(-1f, Math.min(1f, w[i + k] * v)) * 32767f);
                            t.write(b, 0, n);
                        }
                        i += n;
                    }
                    if (!Thread.currentThread().isInterrupted()) { t.stop(); }
                }
            }, "ft8ua-tx");
            txThread.start();
        }
        public void stop() { stopPlay(); }
    };

    void stopPlay() {
        Thread th = txThread;
        if (th != null) { th.interrupt(); txThread = null; }
        AudioTrack t = track;
        if (t != null) try { t.pause(); t.flush(); } catch (Throwable ignored) { } // трек уже зупинено/звільнено
    }

    // ------------------------------------------------------------------ трансивер

    synchronized void openRig() {
        bt.close();
        usb.close();
        ua.ft8ua.core.cat.Rigctl rc0 = rigctl; rigctl = null; if (rc0 != null) rc0.close();
        cat = null;
        String port = app.setting("desk.port", ""), rigName = app.setting("desk.rig", ""), ptt = app.setting("desk.ptt", "VOX");
        Rigs.Rig rig = Rigs.byName(rigName);
        int mode = ptt.equals("CAT") ? Cat.PTT_CAT : ptt.equals("RTS") ? Cat.PTT_RTS : ptt.equals("DTR") ? Cat.PTT_DTR : Cat.PTT_VOX;
        int baud = app.rigBaud(rig);
        if (Rigs.isRigctl(port)) { // 29.11: адреса — з Опцій (rigctld на ПК чи Raspberry Pi у мережі)
            ua.ft8ua.core.cat.Rigctl r = new ua.ft8ua.core.cat.Rigctl();
            rigctl = r;
            final Cat c = new Cat(Cat.RIGCTLD, 0, mode == Cat.PTT_VOX ? Cat.PTT_VOX : Cat.PTT_CAT, r);
            if (r.open(port, c)) { c.ptt(false); cat = c; c.setFreq(app.qso.band); c.setUsbMode(); }
        } else if (port.startsWith("BT:")) {
            final Cat c = new Cat(rig == null ? Cat.ICOM : rig.set, app.rigCiv(rig), mode, bt);
            if (bt.open(this, port.substring(3).trim(), c)) { c.ptt(false); cat = c; c.setFreq(app.qso.band); c.setUsbMode(); }
        } else if (port.startsWith("USB:")) {
            if (usbRx == null) {
                usbRx = new android.content.BroadcastReceiver() {
                    public void onReceive(Context c, Intent i) { new Thread(new Runnable() { public void run() { openRig(); } }).start(); }
                };
                if (Build.VERSION.SDK_INT >= 33) registerReceiver(usbRx, new android.content.IntentFilter(UsbSerial.ACTION), Context.RECEIVER_NOT_EXPORTED);
                else registerReceiver(usbRx, new android.content.IntentFilter(UsbSerial.ACTION));
            }
            final Cat c = new Cat(rig == null ? Cat.ICOM : rig.set, app.rigCiv(rig), mode, usb);
            if (usb.open(this, port, baud, c)) { c.ptt(false); if ("1".equals(app.setting("desk.rts", "0")) && Rigs.rtsHandshake(rig) && mode != Cat.PTT_RTS) usb.setRts(true); cat = c; c.setFreq(app.qso.band); c.setUsbMode(); } // 22.11: Yaesu з CAT RTS
        }
    }

    final class Plat implements App.Platform, App.Devices, ua.ft8ua.core.Lamp.Health, App.Alerts, App.Files, App.Images, App.Mailer, App.Dirs, App.Gps, App.Lan, App.Battery, App.Install {
        public int batteryLevel() { try { return ((android.os.BatteryManager) getSystemService(BATTERY_SERVICE)).getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY); } catch (Throwable e) { return -1; } }
        public boolean charging() { try { return ((android.os.BatteryManager) getSystemService(BATTERY_SERVICE)).isCharging(); } catch (Throwable e) { return true; } }
        public void lan(final boolean on) {
            new Thread(new Runnable() { public void run() {
                try { LocalServer old = server; old.stop(); LocalServer s = new LocalServer(PORT, app); s.spoolDir = getCacheDir(); s.start(!on); server = s; }
                catch (Throwable e) { android.util.Log.e("FT8UA2", "lan", e); }
            } }, "ft8ua-lan").start();
        }
        /** 1.0 GpsTime: час фіксу GNSS + вік фіксу → поправка; чекаємо до 90 с, потім GPS відпускаємо. */
        public void gpsTime(final App.GpsDone d) {
            if (checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                final MainActivity a = MainActivity.last;
                if (a != null) a.runOnUiThread(new Runnable() { public void run() { try { a.requestPermissions(new String[]{android.Manifest.permission.ACCESS_FINE_LOCATION}, 7); } catch (Throwable e) { ua.ft8ua.core.Report.err("дозвіл на місце", e); } } });
                d.done(0, "немає дозволу на геолокацію — дозвольте й натисніть ще раз");
                return;
            }
            final android.location.LocationManager lm = (android.location.LocationManager) getSystemService(LOCATION_SERVICE);
            if (lm == null || !lm.isProviderEnabled(android.location.LocationManager.GPS_PROVIDER)) { d.done(0, "GPS вимкнений у телефоні"); return; }
            final android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
            final android.location.LocationListener[] ref = new android.location.LocationListener[1];
            final boolean[] fin = new boolean[1];
            final Runnable timeout = new Runnable() { public void run() { if (fin[0]) return; fin[0] = true; try { lm.removeUpdates(ref[0]); } catch (Throwable ignored) { } /* слухач уже знято */ d.done(0, "немає сигналу GPS"); } };
            ref[0] = new android.location.LocationListener() {
                public void onLocationChanged(android.location.Location l) {
                    if (fin[0] || l == null || !android.location.LocationManager.GPS_PROVIDER.equals(l.getProvider()) || l.getTime() <= 0) return;
                    long age = (android.os.SystemClock.elapsedRealtimeNanos() - l.getElapsedRealtimeNanos()) / 1000000L;
                    if (age < 0 || age > 10000) return;
                    fin[0] = true;
                    h.removeCallbacks(timeout);
                    try { lm.removeUpdates(this); } catch (Throwable ignored) { } // слухач уже знято
                    d.done(l.getTime() + age - System.currentTimeMillis(), null);
                }
                public void onStatusChanged(String p, int s, android.os.Bundle b) { }
                public void onProviderEnabled(String p) { }
                public void onProviderDisabled(String p) { }
            };
            h.post(new Runnable() { public void run() {
                try { lm.requestLocationUpdates(android.location.LocationManager.GPS_PROVIDER, 1000L, 0f, ref[0], android.os.Looper.getMainLooper()); h.postDelayed(timeout, 90000); }
                catch (Throwable e) { fin[0] = true; d.done(0, e instanceof SecurityException ? "немає дозволу на геолокацію" : String.valueOf(e.getMessage())); }
            } });
        }
        /** Координати: свіжі (до 10 хв) з будь-якого джерела, інакше чекаємо мережу/GPS до 60 с. */
        public void location(final App.LocDone d) {
            if (checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) != android.content.pm.PackageManager.PERMISSION_GRANTED
                    && checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                final MainActivity a = MainActivity.last;
                if (a != null) a.runOnUiThread(new Runnable() { public void run() { try { a.requestPermissions(new String[]{android.Manifest.permission.ACCESS_FINE_LOCATION, android.Manifest.permission.ACCESS_COARSE_LOCATION}, 8); } catch (Throwable e) { ua.ft8ua.core.Report.err("дозвіл на місце", e); } } });
                d.done(0, 0, "немає дозволу на геолокацію — дозвольте й натисніть ще раз");
                return;
            }
            final android.location.LocationManager lm = (android.location.LocationManager) getSystemService(LOCATION_SERVICE);
            if (lm == null) { d.done(0, 0, "геолокація недоступна"); return; }
            try {
                android.location.Location best = null;
                for (String pr : lm.getProviders(true)) {
                    android.location.Location l = lm.getLastKnownLocation(pr);
                    if (l != null && System.currentTimeMillis() - l.getTime() < 600000L && (best == null || l.getAccuracy() < best.getAccuracy())) best = l;
                }
                if (best != null) { d.done(best.getLatitude(), best.getLongitude(), null); return; }
            } catch (Throwable e) { ua.ft8ua.core.Report.err("останнє відоме місце", e); }
            final android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
            final android.location.LocationListener[] ref = new android.location.LocationListener[1];
            final boolean[] fin = new boolean[1];
            final Runnable timeout = new Runnable() { public void run() { if (fin[0]) return; fin[0] = true; try { lm.removeUpdates(ref[0]); } catch (Throwable ignored) { } /* слухач уже знято */ d.done(0, 0, "не вдалося визначити місце (увімкніть геолокацію)"); } };
            ref[0] = new android.location.LocationListener() {
                public void onLocationChanged(android.location.Location l) {
                    if (fin[0] || l == null) return;
                    fin[0] = true;
                    h.removeCallbacks(timeout);
                    try { lm.removeUpdates(this); } catch (Throwable ignored) { } // слухач уже знято
                    d.done(l.getLatitude(), l.getLongitude(), null);
                }
                public void onStatusChanged(String p, int s, android.os.Bundle b) { }
                public void onProviderEnabled(String p) { }
                public void onProviderDisabled(String p) { }
            };
            h.post(new Runnable() { public void run() {
                try {
                    boolean any = false;
                    for (String pr : new String[]{android.location.LocationManager.NETWORK_PROVIDER, android.location.LocationManager.GPS_PROVIDER})
                        if (lm.isProviderEnabled(pr)) { lm.requestLocationUpdates(pr, 1000L, 0f, ref[0], android.os.Looper.getMainLooper()); any = true; }
                    if (!any) { fin[0] = true; d.done(0, 0, "геолокацію вимкнено в телефоні"); return; }
                    h.postDelayed(timeout, 60000);
                } catch (Throwable e) { fin[0] = true; d.done(0, 0, e instanceof SecurityException ? "немає дозволу на геолокацію" : String.valueOf(e.getMessage())); }
            } });
        }
        /** Автооновлення (п. 20): APK уже перевірено ядром (SHA-256) — лише відкрити системне вікно встановлення; людина підтверджує там. */
        public String install(java.io.File f) {
            try {
                android.content.Context ctx = MainActivity.last != null ? MainActivity.last : Ft8Service.this;
                if (!getPackageManager().canRequestPackageInstalls()) {
                    Intent s = new Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, android.net.Uri.parse("package:" + getPackageName()));
                    s.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    ctx.startActivity(s);
                    return "Дозвольте FT8UA встановлювати програми й натисніть «Встановити» ще раз";
                }
                Intent i = new Intent(Intent.ACTION_VIEW);
                i.setDataAndType(UpdateProvider.uri(f), "application/vnd.android.package-archive");
                i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(i);
                return "Відкрито встановлення — підтвердіть у вікні Android";
            } catch (Throwable e) { android.util.Log.e("FT8UA2", "install", e); return null; }
        }
        public java.io.File cacheDir() { java.io.File b = getExternalCacheDir(); return b != null ? b : getCacheDir(); }
        /** 1.0 Qrz.sendMail: Gmail, якщо встановлений, інакше вибір поштової програми; картка — вкладенням із Галереї. */
        public String mail(String to, String subject, String body, String fileName, byte[] jpeg) {
            try {
                android.content.ContentResolver cr = getContentResolver();
                android.net.Uri col = android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
                cr.delete(col, android.provider.MediaStore.MediaColumns.DISPLAY_NAME + "=? AND " + android.provider.MediaStore.MediaColumns.RELATIVE_PATH + "=?", new String[]{fileName, "Pictures/FT8UA/"});
                android.content.ContentValues v = new android.content.ContentValues();
                v.put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, fileName);
                v.put(android.provider.MediaStore.MediaColumns.MIME_TYPE, "image/jpeg");
                v.put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/FT8UA");
                android.net.Uri u = cr.insert(col, v);
                if (u == null) return null;
                if (!writeUri(cr, u, jpeg)) return null; // потік закрито, порожній запис прибрано
                android.content.Intent i = new android.content.Intent(android.content.Intent.ACTION_SEND);
                i.setType("image/jpeg");
                i.putExtra(android.content.Intent.EXTRA_EMAIL, new String[]{to});
                i.putExtra(android.content.Intent.EXTRA_SUBJECT, subject);
                i.putExtra(android.content.Intent.EXTRA_TEXT, body);
                i.putExtra(android.content.Intent.EXTRA_STREAM, u);
                i.addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION | android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
                try {
                    android.content.Intent g = new android.content.Intent(i);
                    g.setPackage("com.google.android.gm");
                    startActivity(g);
                } catch (Throwable e) {
                    android.content.Intent ch = android.content.Intent.createChooser(i, "Надіслати QSL e-mail");
                    ch.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK | android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    startActivity(ch);
                }
                return "";
            } catch (Throwable e) { android.util.Log.e("FT8UA2", "mail", e); return null; }
        }

        /** 1.0 QslCard.saveToGallery / share: Галерея → Pictures/FT8UA; «Поділитися» — вибір програми. */
        public String saveImage(String name, byte[] png, boolean share) {
            try {
                android.content.ContentResolver cr = getContentResolver();
                android.net.Uri col = android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
                cr.delete(col, android.provider.MediaStore.MediaColumns.DISPLAY_NAME + "=? AND " + android.provider.MediaStore.MediaColumns.RELATIVE_PATH + "=?", new String[]{name, "Pictures/FT8UA/"});
                android.content.ContentValues v = new android.content.ContentValues();
                v.put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, name);
                v.put(android.provider.MediaStore.MediaColumns.MIME_TYPE, "image/png");
                v.put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/FT8UA");
                android.net.Uri u = cr.insert(col, v);
                if (u == null) return "Не вдалося зберегти";
                if (!writeUri(cr, u, png)) return "Не вдалося зберегти"; // потік закрито, порожній запис прибрано
                if (!share) return "Збережено в Галерею → Pictures/FT8UA";
                android.content.Intent i = new android.content.Intent(android.content.Intent.ACTION_SEND);
                i.setType("image/png");
                i.putExtra(android.content.Intent.EXTRA_STREAM, u);
                i.addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION);
                android.content.Intent ch = android.content.Intent.createChooser(i, "Поділитися");
                ch.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK | android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION);
                startActivity(ch);
                return "";
            } catch (Throwable e) { android.util.Log.e("FT8UA2", "img", e); return "Не вдалося зберегти: " + e.getMessage(); }
        }
        /** Свій файл з «Завантаження/FT8UA» (захист журналу 1.0 LogGuard); null — немає або не наш. */
        public byte[] load(String name) {
            android.database.Cursor q = null;
            try {
                android.content.ContentResolver cr = getContentResolver();
                android.net.Uri col = android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI;
                q = cr.query(col, new String[]{android.provider.MediaStore.MediaColumns._ID}, OWN, own(name), android.provider.MediaStore.MediaColumns._ID + " DESC");
                if (q == null || !q.moveToFirst()) return null;
                android.net.Uri u = android.content.ContentUris.withAppendedId(col, q.getLong(0));
                java.io.InputStream in = cr.openInputStream(u);
                if (in == null) return null;
                try {
                    java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
                    byte[] b = new byte[65536]; int n;
                    while ((n = in.read(b)) > 0) o.write(b, 0, n);
                    return o.toByteArray();
                } finally { try { in.close(); } catch (Throwable ignored) { } }
            } catch (Throwable e) { return null; } finally { if (q != null) q.close(); }
        }
        /** Наш файл і його копії «ім'я (N).adi», «ім'я_kN.adi»: так їх називає Android, якщо ім'я зайняте файлом попередньої установки (чужий — не видалити). Лише в підтеці позивного: у «FT8UA/» — експорти людини. */
        static final String OWN = android.provider.MediaStore.MediaColumns.RELATIVE_PATH + "=? AND (" + android.provider.MediaStore.MediaColumns.DISPLAY_NAME + "=? OR " + android.provider.MediaStore.MediaColumns.DISPLAY_NAME + " LIKE ? OR " + android.provider.MediaStore.MediaColumns.DISPLAY_NAME + " LIKE ?)";
        String[] own(String name) {
            String f = fileOf(name), st = f.replaceAll("\\.[^.]*$", ""), ex = f.substring(st.length());
            boolean sub = !ua.ft8ua.core.App.subDir(name).isEmpty();
            return new String[]{dirOf(name), f, sub ? st + " (%)" + ex : f, sub ? st + "_k%" + ex : f};
        }
        /** «Завантаження/FT8UA/<name>» (name може мати одну підтеку: «UT3UTX/ft8ua_log.adi»); той самий файл перезаписується (автокопія журналу). */
        public String save(String name, byte[] data) {
            try {
                android.content.ContentResolver cr = getContentResolver();
                android.net.Uri col = android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI;
                cr.delete(col, OWN, own(name));
                String f = fileOf(name), st = f.replaceAll("\\.[^.]*$", ""), ex = f.substring(st.length());
                for (int k = 1; k <= 9; k++) {
                    android.content.ContentValues v = new android.content.ContentValues();
                    v.put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, k == 1 ? f : st + "_k" + k + ex); // усі «(1)…(31)» зайняті чужими — інше ім'я (24.11)
                    v.put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, dirOf(name));
                    android.net.Uri u = null;
                    try { u = cr.insert(col, v); } catch (IllegalStateException e) { if (k == 9) throw e; }
                    if (u == null) continue;
                    if (!writeUri(cr, u, data)) return null; // потік закрито, порожній запис прибрано
                    return "Завантаження/FT8UA/" + name;
                }
                return null;
            } catch (Throwable e) { android.util.Log.e("FT8UA2", "save", e); return null; }
        }
        /** Підтека з імені «ПІДТЕКА/файл» (лише літери, цифри, «-», «_»), інакше — сама «Download/FT8UA/». */
        String dirOf(String name) { String d = ua.ft8ua.core.App.subDir(name); return d.isEmpty() ? "Download/FT8UA/" : "Download/FT8UA/" + d + "/"; }
        String fileOf(String name) { int k = name.lastIndexOf('/'); return k < 0 ? name : name.substring(k + 1); }
        /** 1.0 UaMods.called: вібрація і сповіщення «… викликає вас». */
        public void called(String from, int snr, String text) {
            try {
                if (!"0".equals(app.setting("vibrate", "1"))) {
                    android.os.Vibrator v = (android.os.Vibrator) getSystemService(VIBRATOR_SERVICE);
                    if (v != null) v.vibrate(android.os.VibrationEffect.createWaveform(new long[]{0, 250, 120, 250}, -1));
                }
            } catch (Throwable e) { ua.ft8ua.core.Report.err("вібрація", e); }
            try {
                if ("0".equals(app.setting("phone_alerts", "1"))) return; // одна опція «Сповіщення, коли мене кличуть» (ядро теж не кличе called() без неї)
                if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) return;
                NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
                boolean open = MainActivity.shown; // 24.11: екран відкрито — звук і значок без спливаючого вікна (воно закривало TX і АВТО)
                if (open && !"0".equals(app.setting("web_beep", "1")) && !"0".equals(app.setting("snd_set", "1"))) return; // 29.11 (правило 10): програма відкрита — звук вибраного набору й повідомлення на екрані, як на ПК
                nm.createNotificationChannel(open ? new NotificationChannel("call_open", en() ? "You are being called (app open)" : "Вас кличуть (програма відкрита)", NotificationManager.IMPORTANCE_DEFAULT)
                        : new NotificationChannel("call", en() ? "You are being called" : "Вас кличуть", NotificationManager.IMPORTANCE_HIGH));
                Intent li = new Intent(Ft8Service.this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
                android.app.PendingIntent pi = android.app.PendingIntent.getActivity(Ft8Service.this, 0, li, android.app.PendingIntent.FLAG_UPDATE_CURRENT | android.app.PendingIntent.FLAG_IMMUTABLE);
                Notification n = new Notification.Builder(Ft8Service.this, open ? "call_open" : "call").setSmallIcon(statIcon(android.R.drawable.stat_notify_chat))
                        .setContentTitle(from + (en() ? " is calling you (" + snr + " dB)" : " викликає вас (" + snr + " дБ)")).setContentText(text).setAutoCancel(true)
                        .setCategory(Notification.CATEGORY_MESSAGE).setContentIntent(pi).build();
                nm.notify(0x5A00 + (from.hashCode() & 0xFF), n);
            } catch (Throwable e) { android.util.Log.e("FT8UA2", "notify", e); }
        }
        /** Автопілот зупинився (1.0: сповіщення 0x5C00). */
        public void info(String msg) {
            try {
                if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) return;
                NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
                nm.createNotificationChannel(new NotificationChannel("call", en() ? "You are being called" : "Вас кличуть", NotificationManager.IMPORTANCE_HIGH));
                Intent li = new Intent(Ft8Service.this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
                android.app.PendingIntent pi = android.app.PendingIntent.getActivity(Ft8Service.this, 0, li, android.app.PendingIntent.FLAG_UPDATE_CURRENT | android.app.PendingIntent.FLAG_IMMUTABLE);
                nm.notify(0x5C00, new Notification.Builder(Ft8Service.this, "call").setSmallIcon(statIcon(android.R.drawable.ic_media_pause))
                        .setContentTitle("FT8UA").setContentText(msg).setStyle(new Notification.BigTextStyle().bigText(msg)).setAutoCancel(true).setContentIntent(pi).build());
            } catch (Throwable e) { android.util.Log.e("FT8UA2", "info", e); }
        }
        public Boolean rigConnected() { String p = app.setting("desk.port", ""); ua.ft8ua.core.cat.Rigctl rc = rigctl; return cat != null && !(p.startsWith("USB:") && usb.lost) && !(p.startsWith("BT:") && bt.lost) && !(rc != null && rc.lost); }
        public Boolean backgroundAllowed() {
            try { return ((android.os.PowerManager) getSystemService(POWER_SERVICE)).isIgnoringBatteryOptimizations(getPackageName()); } catch (Throwable e) { return null; }
        }
        public Station.AudioOut audioOut() { return out; }
        public Station.Ptt ptt() { return new Station.Ptt() { public void ptt(boolean on) { Cat c = cat; if (c != null) c.ptt(on); } }; }
        public boolean setDial(long hz) { Cat c = cat; if (c == null) return false; c.setFreq(hz); c.setUsbMode(); return true; }
        public byte[] asset(String name) {
            try {
                InputStream in = getAssets().open("web/" + name);
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                byte[] buf = new byte[65536];
                int n;
                while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
                in.close();
                return b.toByteArray();
            } catch (Exception e) { return null; }
        }
        public List<String> soundDevices(boolean in) {
            List<String> l = new ArrayList<String>();
            AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
            for (AudioDeviceInfo d : am.getDevices(in ? AudioManager.GET_DEVICES_INPUTS : AudioManager.GET_DEVICES_OUTPUTS)) l.add(label(d));
            return l;
        }
        public List<String> serialPorts() { List<String> l = new ArrayList<String>(UsbSerial.ports(Ft8Service.this)); l.addAll(bt.bonded(Ft8Service.this)); String ra = app.setting("rigctld_addr", ""); if (!ra.trim().isEmpty()) l.add(ua.ft8ua.core.cat.Rigctl.portName(ra)); return l; } // 29.11: rigctld у мережі — коли задано адресу
        public String rigStatus() { ua.ft8ua.core.cat.Rigctl rc = rigctl; return cat != null ? (rc != null && !rc.error.isEmpty() ? rc.error : app.setting("desk.rig", "") + ", " + app.setting("desk.port", "")) : rc != null && !rc.error.isEmpty() ? rc.error : !usb.error.isEmpty() ? usb.error : bt.error.isEmpty() ? ("VOX".equals(app.setting("desk.ptt", "VOX")) ? "не підключено (VOX)" : "порт не вибрано") : bt.error; }
        public String soundStatus() {
            AudioIn ai = audioIn;
            if (ai == null) return soundErr.isEmpty() ? "запис не відкрито" : soundErr;
            double d = ai.drift();
            String il = ""; try { AudioDeviceInfo rd = rec != null ? rec.getRoutedDevice() : null; if (rd != null) il = label(rd) + ", "; } catch (Throwable ignored) { } // 22.11: який вхід реально пишеться — у звіт
            return il + "запис " + inRate + " Гц" + (d != 1.0 ? String.format(Locale.ROOT, ", поправка %.4f", d) : "") + "; передача " + outRate + " Гц";
        }
        public String inputKind() { // 22.11: лише вбудований мікрофон серед входів — трансивер не підключено
            try {
                if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) return "denied";
                AudioRecord r = rec; // 29.11 (автор, S24): вхід, з якого запис іде насправді; список усіх входів має й Bluetooth/годинник — попередження мовчало
                AudioDeviceInfo rd = r != null ? r.getRoutedDevice() : null;
                if (rd != null) return rd.getType() == AudioDeviceInfo.TYPE_BUILTIN_MIC ? "mic" : "";
                AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
                for (AudioDeviceInfo d : am.getDevices(AudioManager.GET_DEVICES_INPUTS)) {
                    int t = d.getType();
                    if (t != AudioDeviceInfo.TYPE_BUILTIN_MIC && t != AudioDeviceInfo.TYPE_TELEPHONY && t != AudioDeviceInfo.TYPE_FM_TUNER && t != AudioDeviceInfo.TYPE_REMOTE_SUBMIX) return "";
                }
                return "mic";
            } catch (Throwable e) { return ""; }
        }
        public String reopenRig() { openRig(); String p = app.setting("desk.port", ""); ua.ft8ua.core.cat.Rigctl rc = rigctl; return cat == null && p.startsWith("BT:") ? bt.error : cat == null && p.startsWith("USB:") ? usb.error : cat == null && rc != null ? rc.error : ""; }
        public void quit() {
            final android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
            h.post(new Runnable() { public void run() {
                try { MainActivity a = MainActivity.last; if (a != null) a.finishAndRemoveTask(); } catch (Throwable ignored) { } // вихід: вікно вже закрите
                try { stopForeground(true); } catch (Throwable ignored) { } // вихід: служба вже не на передньому плані
                stopSelf();
            } });
            h.postDelayed(new Runnable() { public void run() { android.os.Process.killProcess(android.os.Process.myPid()); } }, 1500);
        }
        public boolean restart() { // 1.0 Phoenix: закрити й відкрити знову (будильник на 1,5 с)
            try {
                android.content.Intent i = new android.content.Intent(Ft8Service.this, MainActivity.class).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK | android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK);
                android.app.PendingIntent pi = android.app.PendingIntent.getActivity(Ft8Service.this, 7, i, android.app.PendingIntent.FLAG_CANCEL_CURRENT | android.app.PendingIntent.FLAG_IMMUTABLE);
                android.app.AlarmManager am = (android.app.AlarmManager) getSystemService(ALARM_SERVICE);
                am.set(android.app.AlarmManager.RTC, System.currentTimeMillis() + 1500, pi);
            } catch (Throwable e) { return false; }
            quit();
            return true;
        }
        public String reopenSound() { openSound(); return audioIn == null ? soundErr : ""; }
        public void setVolume(float v) { volume = v; }
        public Cat cat() { return cat; }
        public AudioIn audioIn() { return audioIn; }
    }

    /** Записати файл MediaStore: потік закривається й на помилці, а недописаний чи порожній запис видаляється. */
    static boolean writeUri(android.content.ContentResolver cr, android.net.Uri u, byte[] data) {
        java.io.OutputStream o = null;
        boolean ok = false;
        try {
            o = cr.openOutputStream(u);
            if (o != null) { o.write(data); ok = true; }
        } catch (Throwable ignored) {
        } finally {
            if (o != null) try { o.close(); } catch (Throwable e) { ok = false; }
            if (!ok) try { cr.delete(u, null, null); } catch (Throwable ignored) { }
        }
        return ok;
    }
}
