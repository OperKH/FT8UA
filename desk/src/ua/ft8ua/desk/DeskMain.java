package ua.ft8ua.desk;

import ua.ft8ua.core.*;
import ua.ft8ua.core.cat.Cat;
import ua.ft8ua.core.cat.Rigs;
import ua.ft8ua.core.web.LocalServer;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.util.*;

/**
 * FT8UA 2.0 для Windows: окреме вікно WebView2 з тим самим екраном web/ua2.html, що на телефоні (широка розкладка). Дані — %APPDATA%\FT8UA.
 *
 * Параметри (для перевірок і налаштування без інтерфейсу): --data тека, --http порт, --headless (без вікна),
 * --wav файл (замість звукової карти — запис 12 кГц по колу, у реальному часі), --in/--out назва звукового пристрою,
 * --port COMx, --rig «ICOM IC-7300», --ptt CAT|RTS|DTR|VOX, --list (пристрої й порти), --seconds N (вийти через N с).
 */
public final class DeskMain {
    final Map<String, String> opt = new HashMap<String, String>();
    App app;
    final DeskSound sound = new DeskSound();
    final DeskSerial serial = new DeskSerial();
    volatile Cat cat;
    volatile int inRate = 0;
    volatile boolean silenceOn;
    LocalServer server;
    volatile boolean running = true;

    static String[] ARGS = new String[0];
    public static void main(String[] a) throws Exception { ARGS = a; safeTmp(); new DeskMain().run(a); }

    /** Тема системи: "1" — світла («Поле»), "0" — темна; null — не вдалося визначити (лишається типова). */
    static String systemTheme() {
        try {
            if (WinLook.MAC) return MacApp.theme();
            String[] cmd = WinLook.WIN ? new String[]{"reg", "query", "HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Themes\\Personalize", "/v", "AppsUseLightTheme"}
                    : new String[]{"gsettings", "get", "org.gnome.desktop.interface", "color-scheme"};
            Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
            if (!p.waitFor(3, java.util.concurrent.TimeUnit.SECONDS)) { p.destroyForcibly(); return null; } // спершу чекаємо: читання завислої команди тримало б запуск (вивід — кілька рядків)
            if (p.exitValue() != 0) return null;
            String out = new String(p.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            if (WinLook.WIN) return out.contains("0x1") ? "1" : out.contains("0x0") ? "0" : null;
            return out.contains("dark") ? "0" : out.contains("default") || out.contains("light") ? "1" : null;
        } catch (Throwable e) { return null; }
    }

    /**
     * Windows: System.load не відкриває DLL зі шляху, якого немає в кодовій сторінці системи (кирилиця в імені користувача
     * при англійській мові системи) — sqlite-jdbc падав «No native library found». Тоді тимчасова тека — своя підтека Windows\Temp (В15).
     */
    static void safeTmp() {
        if (!System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win")) return;
        try {
            java.nio.charset.Charset cs = java.nio.charset.Charset.forName(System.getProperty("sun.jnu.encoding", "Cp1252"));
            if (cs.newEncoder().canEncode(System.getProperty("java.io.tmpdir", ""))) return;
            // В15: не ProgramData\FT8UA (запис для всіх користувачів — підкладена DLL); Windows\Temp — кожен бачить лише свої файли
            String[] c = { System.getenv("SystemRoot") + "\\Temp\\FT8UA-" + Integer.toHexString(System.getProperty("user.name", "").hashCode()) };
            for (String p : c) {
                File d = new File(p);
                if (p.startsWith("null") || !cs.newEncoder().canEncode(p) || !(d.isDirectory() || d.mkdirs()) || !d.canWrite()) continue;
                System.setProperty("java.io.tmpdir", p);
                System.setProperty("org.sqlite.tmpdir", p);
                return;
            }
        } catch (Throwable ignored) { } // лишаємо як є
    }

    /** Перезапуск: той самий javaw з тими самими параметрами, потім вихід. */
    static boolean relaunch() {
        try {
            String jh = System.getProperty("java.home");
            File jw = new File(jh, "bin" + File.separator + "javaw.exe");
            if (!jw.isFile()) jw = new File(jh, "bin" + File.separator + "java");
            java.util.List<String> cmd = new java.util.ArrayList<String>();
            cmd.add(jw.getPath());
            cmd.add("-cp"); cmd.add(System.getProperty("java.class.path"));
            cmd.add(DeskMain.class.getName());
            File mac = WinLook.MAC ? MacApp.bundle() : null; // у пакеті macOS немає bin/java
            if (mac != null) { cmd.clear(); cmd.add("open"); cmd.add("-n"); cmd.add(mac.getPath()); cmd.add("--args"); }
            for (int i = 0; i < ARGS.length; i++) { if (ARGS[i].equals("--replace-jar")) { i++; continue; } if (!ARGS[i].equals("--wait")) cmd.add(ARGS[i]); }
            cmd.add("--wait"); // нова копія чекає, поки ця звільнить замок (Window.first)
            new ProcessBuilder(cmd).directory(new File(System.getProperty("user.dir"))).start();
            return true;
        } catch (Throwable e) { return false; }
    }

    /** Jar, з якого запущено програму; null — запуск з тек класів (розробка). */
    static File ownJar() {
        try {
            File f = new File(DeskMain.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            return f.isFile() && f.getName().endsWith(".jar") ? f : null;
        } catch (Throwable e) { return null; }
    }

    /**
     * Встановлено установником (Program Files, поруч uninstall.exe): тека програми лише для читання, тож оновлення — новим
     * setup.exe (/S, з запитом UAC), а не заміною jar. Інакше (zip, Linux) — null: оновлення jar, як раніше.
     */
    static String updatePlat() {
        if (WinLook.MAC && MacApp.bundle() != null) return ""; // 24.11: заміна jar усередині .app ламає підпис, bin/java немає — лише новий .dmg
        File cur = ownJar();
        if (cur == null || !System.getProperty("os.name", "").toLowerCase().contains("win")) return null;
        return new File(cur.getParentFile(), "uninstall.exe").isFile() ? "win" : null;
    }

    static String psq(String s) { return "'" + s.replace("'", "''") + "'"; }

    /**
     * Оновлення установником (Windows, Program Files): PowerShell (без прав) запускає перевірений ядром setup.exe /S з UAC
     * і пише «OK», коли користувач дозволив; програма тоді виходить (установник чекає до 30 с, поки вона закриється).
     * Той самий PowerShell чекає кінця установки й запускає програму знову — вже БЕЗ прав адміністратора.
     */
    String runSetup(final File f) {
        try {
            File cur = ownJar();
            if (cur == null) return "!Оновлення — лише для встановленої програми";
            String jh = System.getProperty("java.home");
            File exe = new File(jh, "bin" + File.separator + "FT8UA.exe");
            if (!exe.isFile()) exe = new File(jh, "bin" + File.separator + "javaw.exe");
            StringBuilder args = new StringBuilder("@('--enable-native-access=ALL-UNNAMED','-jar'," + psq(cur.getPath()));
            for (int i = 0; i < ARGS.length; i++) { if (ARGS[i].equals("--replace-jar")) { i++; continue; } args.append(',').append(psq(ARGS[i])); }
            args.append(')');
            String ps = "$ErrorActionPreference='Stop'\n"
                + "try { $p = Start-Process -FilePath " + psq(f.getPath()) + " -ArgumentList '/S' -Verb RunAs -PassThru } catch { [Console]::Out.WriteLine('NO'); exit 3 }\n"
                + "[Console]::Out.WriteLine('OK'); [Console]::Out.Flush()\n"
                + "$p.WaitForExit()\n"
                + "Start-Sleep -Seconds 1\n"
                + "Start-Process -FilePath " + psq(exe.getPath()) + " -ArgumentList (" + args + " | % { '\"' + $_ + '\"' }) -WorkingDirectory " + psq(cur.getParentFile().getPath()) + "\n"; // В15: тека програми (там webview.dll від установника)
            String enc = Base64.getEncoder().encodeToString(ps.getBytes(java.nio.charset.StandardCharsets.UTF_16LE));
            final Process p = new ProcessBuilder("powershell.exe", "-NoProfile", "-NonInteractive", "-WindowStyle", "Hidden", "-ExecutionPolicy", "Bypass", "-EncodedCommand", enc)
                .redirectErrorStream(true).start();
            final java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
            final boolean[] ok = { false };
            Thread t = new Thread(new Runnable() {
                public void run() {
                    try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                        String l;
                        while ((l = r.readLine()) != null) if (l.trim().equals("OK")) { ok[0] = true; break; }
                    } catch (Throwable ignored) { } // PowerShell закрився без «OK» — скасовано (нижче)
                    done.countDown();
                    if (ok[0]) {
                        Report.ev("оновлення: запущено установник " + f.getName());
                        try { Thread.sleep(1000); } catch (InterruptedException ignored) { }
                        shutdown();
                    }
                }
            }, "ft8ua-update-setup");
            t.start();
            if (!done.await(120, java.util.concurrent.TimeUnit.SECONDS)) return "Підтвердіть запит Windows — після цього програма оновиться й запуститься знову";
            return ok[0] ? "Встановлюю оновлення — програма перезапуститься…" : "!Оновлення скасовано (Windows не отримав дозволу)";
        } catch (Throwable e) { return "!Не вдалося запустити установник: " + e.getMessage(); }
    }

    /**
     * Автооновлення (п. 20), ПК: перевірений ядром jar кладемо поруч із поточним («…-update.jar», щоб lib/ знайшлися),
     * запускаємо його з --replace-jar <поточний> і виходимо; нова програма, коли стара закриється, копіює себе на місце старої.
     */
    String installUpdate(File f) {
        if (f.getName().endsWith("-setup.exe")) return runSetup(f);
        try {
            File cur = ownJar();
            if (cur == null) return "!Оновлення — лише для зібраної програми (jar)";
            File next = new File(cur.getParentFile(), cur.getName().replaceAll("\\.jar$", "") + "-update.jar");
            Files.copy(f.toPath(), next.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            String jh = System.getProperty("java.home");
            File jw = new File(jh, "bin" + File.separator + "javaw.exe");
            if (!jw.isFile()) jw = new File(jh, "bin" + File.separator + "java");
            String cp = System.getProperty("java.class.path", "");
            StringBuilder ncp = new StringBuilder(next.getPath());
            for (String x : cp.split(java.util.regex.Pattern.quote(File.pathSeparator))) {
                if (x.isEmpty() || new File(x).getAbsoluteFile().equals(cur.getAbsoluteFile())) continue;
                ncp.append(File.pathSeparator).append(x);
            }
            java.util.List<String> cmd = new java.util.ArrayList<String>();
            cmd.add(jw.getPath()); cmd.add("-cp"); cmd.add(ncp.toString()); cmd.add(DeskMain.class.getName());
            for (int i = 0; i < ARGS.length; i++) { if (ARGS[i].equals("--replace-jar")) { i++; continue; } cmd.add(ARGS[i]); }
            cmd.add("--replace-jar"); cmd.add(cur.getPath());
            new ProcessBuilder(cmd).directory(new File(System.getProperty("user.dir"))).start();
            Thread t = new Thread(new Runnable() { public void run() { try { Thread.sleep(1500); } catch (InterruptedException ignored) { } shutdown(); } }, "ft8ua-update-exit");
            t.start();
            return "Перезапускаю з новою версією…";
        } catch (Throwable e) { return "!Не вдалося перезапустити: " + e.getMessage(); }
    }

    /** Новий процес після оновлення: дочекатись, поки стара програма закриється, і скопіювати себе на місце старого jar. */
    static void replaceOld(final String target) {
        final File me = ownJar();
        if (me == null || target == null) return;
        Thread t = new Thread(new Runnable() {
            public void run() {
                for (int i = 0; i < 60; i++) {
                    try { Thread.sleep(1000); Files.copy(me.toPath(), new File(target).toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING); System.out.println("Оновлення: " + target + " замінено"); return; }
                    catch (Throwable e) { /* стара ще працює (Windows тримає файл) — пробуємо ще */ }
                }
                System.out.println("Оновлення: не вдалося замінити " + target);
            }
        }, "ft8ua-update-replace");
        t.setDaemon(true);
        t.start();
    }

    static File dataDir(String o) {
        if (o != null) return new File(o);
        String ad = System.getenv("APPDATA");
        return ad != null ? new File(ad, "FT8UA") : new File(System.getProperty("user.home"), ".ft8ua");
    }

    void run(String[] a) throws Exception {
        for (int i = 0; i < a.length; i++) {
            String k = a[i];
            if (!k.startsWith("--")) continue;
            String v = i + 1 < a.length && !a[i + 1].startsWith("--") ? a[++i] : "1";
            opt.put(k.substring(2), v);
        }
        if (opt.containsKey("list")) {
            System.out.println("Запис: " + DeskSound.devices(true));
            System.out.println("Відтворення: " + DeskSound.devices(false));
            System.out.println("Порти: " + DeskSerial.ports());
            return;
        }
        if (opt.containsKey("replace-jar")) replaceOld(opt.get("replace-jar"));
        else { File me = ownJar(); if (me != null) { File u = new File(me.getParentFile(), me.getName().replaceAll("\\.jar$", "") + "-update.jar"); if (u.isFile()) u.delete(); } } // залишок попереднього оновлення
        File dir = dataDir(opt.get("data"));
        dataRoot = dir;
        dir.mkdirs();
        if (!opt.containsKey("headless") && !Window.first(dir, opt.containsKey("wait") || opt.containsKey("replace-jar"))) return; // В16: уже працює — показано її вікно
        File[] olds = new File(dir, "update").listFiles(); // установник попереднього оновлення (47 МБ) — після встановлення не потрібен
        if (olds != null) for (File o : olds) if (o.getName().endsWith("-setup.exe")) o.delete();
        JdbcDb db = new JdbcDb(new File(dir, "ft8ua2.db").getPath());
        app = new App(db, platform(), Cycle.SYSTEM);
        final App a0 = app;
        if ("?".equals(app.setting("theme", "?")) && app.setting("callsign", "").isEmpty()) { String th = systemTheme(); if (th != null) app.set("theme", th); } // 23.11 (тестер: «не подобається чорний»): нова установка — тема системи; у кого вже працює — без змін
        Tray.busy = () -> running && (a0.qso.activated() || a0.qso.autopilot || a0.station.transmitting()); // вихід уже йде (⌘Q, «Вимкнути») — не питати
        Tray.en = () -> "1".equals(a0.setting("lang", "0")); // меню й підказка трею — мовою інтерфейсу
        for (String k : new String[]{"in", "out", "port", "rig", "ptt"}) if (opt.containsKey(k)) app.set("desk." + k, opt.get(k));
        openRig();
        startAudio();
        if (!opt.containsKey("nosync") && !"0".equals(app.setting("clock.auto", "1"))) {
            Thread ts = new Thread(new Runnable() { public void run() { System.out.println(app.syncTime()); } }, "ft8ua-sntp");
            ts.setDaemon(true);
            ts.start();
        }
        int http = Integer.parseInt(opt.containsKey("http") ? opt.get("http") : "7051");
        Window.KEY = app.ownerKey(); // 21.11 (2а)
        server = new LocalServer(http, app);
        server.spoolDir = new File(System.getProperty("java.io.tmpdir"));
        // 27.11 (черга 0.1.7): після автооновлення нова копія стартує, поки стара ще тримає порт (BindException) — чекаємо до 20 с
        for (int i = 0; ; i++) {
            try { server.start(!app.lanOn()); break; }
            catch (java.net.BindException e) { if (i >= 40 || !opt.containsKey("replace-jar")) throw e; Thread.sleep(500); }
        }
        app.localPort = server.port();
        System.out.println("FT8UA 2.0: http://127.0.0.1:" + server.port() + "/  дані: " + dir);
        Thread timer = new Thread(new Runnable() {
            public void run() {
                int k = 0;
                while (running) {
                    try { app.tick(); } catch (Throwable e) { e.printStackTrace(); }
                    if (k++ % 150 == 0) awake.set("1".equals(app.setting("keep_screen", "0"))); // «Не гасити екран» — раз на ~3 с
                    try { Thread.sleep(20); } catch (InterruptedException e) { return; }
                }
            }
        }, "ft8ua-timer");
        timer.setDaemon(true);
        timer.start();
        final long until = opt.containsKey("seconds") ? System.currentTimeMillis() + 1000L * Integer.parseInt(opt.get("seconds")) : Long.MAX_VALUE;
        if (opt.containsKey("headless")) {
            while (running && System.currentTimeMillis() < until) Thread.sleep(200);
        } else {
            Window.show("http://127.0.0.1:" + server.port() + "/", until, new Runnable() { public void run() { shutdown(); } });
        }
        shutdown();
    }

    void shutdown() {
        running = false;
        awake.stop();
        try { app.station.stopTx(); } catch (Throwable e) { ua.ft8ua.core.Report.err("вихід: зупинка TX", e); }
        try { Thread.sleep(200); } catch (InterruptedException ignored) { } // «PTT off» (CAT) встигає вийти з порту до його закриття
        serial.close();
        if (DeskSound.idle()) sound.close(); // інакше вихід чекав би замок потоку, що висить у звуковій системі
        if (server != null) server.stop();
        app.close();
        System.exit(0);
    }

    File dataRoot = new File(".");
    /** «Не гасити екран під час роботи» на ПК (Windows/Linux). */
    final Awake awake = new Awake();
    /** Тека «Завантаження/FT8UA» (ft8ua.files — для тестів). */
    static File filesRoot() { String t = System.getProperty("ft8ua.files"); return t != null ? new File(t) : new File(new File(System.getProperty("user.home"), "Downloads"), "FT8UA"); }
    static File filesFile(String name) { String d = App.subDir(name); File r = filesRoot(); return new File(d.isEmpty() ? r : new File(r, d), new File(name).getName()); }
    App.Platform platform() { return new DeskPlatform(); }

    /** «Надіслати звіт»: файл у папці даних\\zvity, Провідник з виділеним файлом і Telegram UT3UTX. */
    static String shareReport(File root, String name, byte[] data) {
        try {
            File d = new File(root, "zvity");
            d.mkdirs();
            File f = new File(d, name);
            java.nio.file.Files.write(f.toPath(), data);
            WinLook.reveal(f); // показати файл у провіднику/Finder — зручність
            Window.browse("https://t.me/UT3UTX"); // без браузера — файл лишається в теці zvity
            return "Звіт збережено: " + f.getAbsolutePath() + ". Перетягніть файл у чат UT3UTX у Telegram";
        } catch (Throwable e) {
            return "Не вдалося зберегти звіт: " + e.getMessage();
        }
    }

    final class DeskPlatform implements App.DeskScreen, App.Platform, App.Devices, App.Sharer, ua.ft8ua.core.Lamp.Health, App.Files, App.Images, App.Mailer, App.Dirs, App.Lan, App.Install, App.Browser, App.Alerts, App.Battery, App.Gps {
        /** 29.11 (правило 10): GPS на ПК — USB-приймач NMEA (Опції → Станція → «GPS-приймач»). */
        public void gpsTime(final App.GpsDone d) { DeskGps.read(app.setting("gps_port", ""), new DeskGps.Fix() { public void done(long ofs, double la, double lo, String err) { d.done(ofs, err); } }); }
        public void location(final App.LocDone d) { DeskGps.read(app.setting("gps_port", ""), new DeskGps.Fix() { public void done(long ofs, double la, double lo, String err) { d.done(la, lo, err); } }); }
        public int batteryLevel() { return DeskBattery.level(); } // 29.11 (правило 10): ноутбук — як телефон
        public boolean charging() { return DeskBattery.charging(); }
        /** 29.11 (правило 10): сповіщення ОС, коли вікна не видно (як шторка Android). */
        boolean away() { return System.currentTimeMillis() - app.uiSeenAt > 5000; }
        boolean en() { return "1".equals(app.setting("lang", "0")); }
        public void called(String from, int snr, String text) { if (away()) DeskNotify.show(from + (en() ? " is calling you (" + snr + " dB)" : " викликає вас (" + snr + " дБ)"), text); }
        public void info(String msg) { if (away() && !"0".equals(app.setting("phone_alerts", "1"))) DeskNotify.show("FT8UA", msg); }
        public boolean browse(String url) {
            return Window.browse(url); // macOS — без java.awt
        }
        public void lan(boolean on) {
            try { int p = server.port(); server.stop(); LocalServer s = new LocalServer(p, app); s.spoolDir = server.spoolDir; s.start(!on); server = s; app.localPort = s.port(); }
            catch (Throwable e) { System.out.println("LAN: " + e); }
        }
        public String install(File f) { return installUpdate(f); }
        public String updatePlat() { return DeskMain.updatePlat(); }
        public File cacheDir() { return dataRoot; }
        public File dataDir() { return dataRoot; }
        /** Свій файл з «Завантаження/FT8UA[/ПІДТЕКА]»; старі копії (до 14.11 — тека даних\\ADI) — запасний варіант. */
        public byte[] load(String name) {
            try {
                File f = filesFile(name);
                if (!f.isFile()) f = new File(new File(dataRoot, "ADI"), new File(name).getName());
                return f.isFile() ? java.nio.file.Files.readAllBytes(f.toPath()) : null;
            } catch (Throwable e) { return null; }
        }
        /** Як на телефоні: «Завантаження/FT8UA/<name>» — Windows %USERPROFILE%\\Downloads\\FT8UA, Linux ~/Downloads/FT8UA (не тека даних програми). */
        public String save(String name, byte[] data) {
            try { File f = filesFile(name); f.getParentFile().mkdirs(); java.nio.file.Files.write(f.toPath(), data); return f.getAbsolutePath(); } catch (Throwable e) { return null; }
        }
        public Boolean rigConnected() { return cat != null && !serial.isLost(); }
        public Boolean backgroundAllowed() { return null; }
        public String share(String name, byte[] data) { return shareReport(dataRoot, name, data); }
        /** Windows: картка у «Зображення\\FT8UA», лист — у поштовій програмі (mailto не вміє вкладення: файл показуємо в Провіднику). */
        public String mail(String to, String subject, String body, String fileName, byte[] jpeg) {
            String stub = System.getProperty("ft8ua.mail.stub"); // лише тести: замість пошти — рядок у файл; поводиться як Android (успіх — "", збій — файл <stub>.fail → null)
            if (stub != null) try {
                if (new File(stub + ".fail").exists()) return null;
                java.nio.file.Files.write(new File(stub).toPath(), (to + "\t" + subject + "\t" + fileName + "\t" + jpeg.length + "\n").getBytes("UTF-8"),
                        java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
                return "";
            } catch (Throwable e) { return null; }
            try {
                File d = new File(new File(System.getProperty("user.home"), "Pictures"), "FT8UA");
                d.mkdirs();
                File f = new File(d, fileName);
                java.nio.file.Files.write(f.toPath(), jpeg);
                if (DeskMail.attach(to, subject, body, f)) return "Лист для " + to + " з карткою відкрито в поштовій програмі"; // 29.11 (правило 10): вкладення, як на Android
                String u = "mailto:" + to + "?subject=" + enc(subject) + "&body=" + enc(body);
                boolean sent = false;
                if (!WinLook.MAC) try { java.awt.Desktop.getDesktop().mail(new java.net.URI(u)); sent = true; } catch (Throwable e) { } // немає поштової програми для AWT — запасний шлях нижче
                if (!sent) WinLook.openUrl(u); // 29.11: і Linux (xdg-open)
                WinLook.reveal(f); // зручність; файл уже збережено
                return "Лист для " + to + " відкрито. Додайте картку " + f.getName() + " із «Зображення\\FT8UA» вкладенням";
            } catch (Throwable e) { return null; }
        }
        String enc(String s) { try { return java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20"); } catch (Exception e) { return ""; } }
        public String saveImage(String name, byte[] png, boolean share) {
            try {
                File d = new File(new File(System.getProperty("user.home"), "Pictures"), "FT8UA");
                d.mkdirs();
                File f = new File(d, name);
                java.nio.file.Files.write(f.toPath(), png);
                if (share) WinLook.reveal(f); // зручність; файл уже збережено
                return share ? "Збережено: " + f.getAbsolutePath() + " — перетягніть файл у чат" : "Збережено в Зображення → FT8UA";
            } catch (Throwable e) { return "Не вдалося зберегти: " + e.getMessage(); }
        }
        public Station.AudioOut audioOut() { return sound; }
        public Station.Ptt ptt() { return new Station.Ptt() { public void ptt(boolean on) { Cat c = cat; if (c != null) c.ptt(on); } }; }
        public boolean setDial(long hz) { Cat c = cat; if (c == null) return false; c.setFreq(hz); c.setUsbMode(); return true; }
        public byte[] asset(String name) {
            try (InputStream in = DeskMain.class.getResourceAsStream("/web/" + name)) {
                if (in == null) return null;
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                byte[] buf = new byte[65536];
                int n;
                while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
                return b.toByteArray();
            } catch (IOException e) { return null; }
        }
        public List<String> soundDevices(boolean in) { return DeskSound.devices(in); }
        public List<String> serialPorts() { return DeskSerial.ports(app.setting("rigctld_addr", "")); }
        public String rigStatus() {
            if (cat == null) return !serial.err().isEmpty() ? serial.err() : "VOX".equals(app.setting("desk.ptt", "VOX")) ? "не підключено (VOX)" : "порт не вибрано";
            String om = serial.omniState();
            return app.setting("desk.rig", "") + ", " + app.setting("desk.port", "").split(" — ")[0] + ", PTT " + app.setting("desk.ptt", "VOX") + (om == null ? "" : " · " + om);
        }
        public String soundStatus() {
            AudioIn ai = sound.audioIn();
            if (ai == null) return sound.error.isEmpty() ? "запис не відкрито" : sound.error;
            double d = ai.drift();
            return "запис " + inRate + " Гц" + (d != 1.0 ? String.format(Locale.ROOT, ", поправка кодека %.4f", d) : "") + "; передача " + sound.rate() + " Гц";
        }
        public String reopenRig() { serial.close(); cat = null; openRig(); return cat == null && !app.setting("desk.port", "").isEmpty() ? serial.err() : ""; }
        public void quit() { shutdown(); }
        public boolean restart() { // спершу звільнити порт і файли, потім новий процес
            new Thread(new Runnable() { public void run() { try { Thread.sleep(300); } catch (InterruptedException ignored) { } if (server != null) server.stop(); relaunch(); shutdown(); } }).start();
            return true;
        }
        public String reopenSound() {
            if (!DeskSound.idle()) return DeskSound.HUNG; // попереднє відкриття досі висить у системі — не чіпати лінії (замок)
            sound.closeIn();
            startAudio();
            return inRate == 0 ? sound.error : "";
        }
        public void setVolume(float v) { sound.volume = v; }
        public Cat cat() { return cat; }
        public AudioIn audioIn() { return sound.audioIn(); }
    }

    void openRig() {
        String port = app.setting("desk.port", ""), rigName = app.setting("desk.rig", ""), ptt = app.setting("desk.ptt", "VOX");
        if (port.isEmpty()) return;
        Rigs.Rig rig = Rigs.byName(rigName);
        int mode = ptt.equals("CAT") ? Cat.PTT_CAT : ptt.equals("RTS") ? Cat.PTT_RTS : ptt.equals("DTR") ? Cat.PTT_DTR : Cat.PTT_VOX;
        int br = Rigs.bridgeSet(port); // 0.1.7: OmniRig / rigctld — свій набір, передача командою (RTS/DTR налаштовано в мості)
        if (br >= 0 && mode != Cat.PTT_VOX) mode = Cat.PTT_CAT;
        Cat c = new Cat(br >= 0 ? br : rig == null ? Cat.ICOM : rig.set, app.rigCiv(rig), mode, serial);
        if (serial.open(port, app.rigBaud(rig), c)) {
            c.ptt(false); // після обриву: спершу зняти передачу
            if ("1".equals(app.setting("desk.rts", "0")) && Rigs.rtsHandshake(rig) && mode != Cat.PTT_RTS) serial.setRts(true); // 22.11: Yaesu з CAT RTS — інакше мовчить
            cat = c;
            c.setFreq(app.qso.band);
            c.setUsbMode();
        } else System.out.println(serial.err());
    }

    /** Відкриття звуку — з тайм-аутом (звуковий сервер, що завис, не блокує старт); пізніше відкриється саме, якщо система оживе. */
    void startAudio() {
        final boolean wav = opt.containsKey("wav");
        final String out = app.setting("desk.out", ""), in = app.setting("desk.in", "");
        boolean done = DeskSound.call(new Runnable() {
            public void run() {
                sound.outBits = "32".equals(app.setting("out_bits", "16")) ? 32 : 16; try { sound.outWant = Integer.parseInt(app.setting("out_rate", "48000").trim()); } catch (Exception e) { sound.outWant = 48000; } // 29.11 (правило 10): формат виходу, як на Android
                sound.openOut(out);
                if (!wav) inRate = sound.openIn(in, app.sink, new AudioIn.Clock() { public long ms() { return app.cycle.now(); } });
            }
        }, "ft8ua-sound-open");
        if (wav) { wavLoop(new File(opt.get("wav"))); return; }
        if (!done) sound.error = DeskSound.HUNG;
        if (inRate == 0) { System.out.println(sound.error); silence(); }
    }

    /** Без звукової карти: тиша в реальному часі (годинник для тестового ефіру й водоспаду). */
    void silence() {
        if (silenceOn) return; // повторні невдалі спроби не множать потоки тиші
        silenceOn = true;
        Thread t = new Thread(new Runnable() {
            public void run() {
                AudioIn in = new AudioIn(Station.SR, app.sink, new AudioIn.Clock() { public long ms() { return app.cycle.now(); } });
                float[] z = new float[Station.SR / 50];
                long next = System.currentTimeMillis();
                while (running) {
                    next += 20;
                    long w = next - System.currentTimeMillis();
                    if (w > 0) try { Thread.sleep(w); } catch (InterruptedException e) { return; }
                    if (inRate == 0) in.write(z, 0, z.length);
                }
            }
        }, "ft8ua-silence");
        t.setDaemon(true);
        t.start();
    }

    /** Запис з файлу WAV (16 біт, моно) у реальному часі, по колу, вирівняний на початок циклу. */
    void wavLoop(final File f) {
        Thread t = new Thread(new Runnable() {
            public void run() {
                try {
                    byte[] b = Files.readAllBytes(f.toPath());
                    int rate = ByteBuffer.wrap(b, 24, 4).order(ByteOrder.LITTLE_ENDIAN).getInt();
                    int p = 12, len = 0;
                    while (p + 8 <= b.length) {
                        String id = new String(b, p, 4, "US-ASCII");
                        len = ByteBuffer.wrap(b, p + 4, 4).order(ByteOrder.LITTLE_ENDIAN).getInt();
                        if (id.equals("data")) break;
                        p += 8 + len + (len & 1);
                    }
                    int n = Math.min(len, b.length - p - 8) / 2;
                    short[] s = new short[n];
                    ByteBuffer.wrap(b, p + 8, n * 2).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(s);
                    AudioIn in = new AudioIn(rate, app.sink, new AudioIn.Clock() { public long ms() { return app.cycle.now(); } });
                    long slot = app.cycle.slotMs();
                    while (running) {
                        long now = app.cycle.now();
                        long start = (now / slot + 1) * slot;
                        Thread.sleep(Math.max(0, start - now));
                        int step = rate / 50;
                        for (int i = 0; i < n && running; i += step) {
                            int k = Math.min(step, n - i);
                            long due = start + (long) (i + k) * 1000 / rate;
                            long w = due - app.cycle.now();
                            if (w > 0) Thread.sleep(w);
                            in.write(s, i, k);
                        }
                    }
                } catch (Exception e) { e.printStackTrace(); }
            }
        }, "ft8ua-wav");
        t.setDaemon(true);
        t.start();
    }
}
