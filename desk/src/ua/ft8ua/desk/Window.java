package ua.ft8ua.desk;

import io.avaje.webview.Webview;

/** Головне вікно: WebView2 (Windows), WebKitGTK (Linux) — avaje-webview. Запасний варіант — браузер у режимі застосунку. */
final class Window {
    private Window() { }

    /** Чи вміщається вікно w×h у робочу область екрана (без панелі задач); невідомо — так. */
    static boolean fits(int w, int h) {
        try {
            if (java.awt.GraphicsEnvironment.isHeadless()) return true;
            java.awt.Rectangle r = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
            return r.width >= w + 16 && r.height >= h + 40; // рамка і заголовок вікна
        } catch (Throwable e) { return true; }
    }

    /** 21.11 (автор, 2а): ключ власника (App.ownerKey) — вікну через скрипт, браузеру — у «#k=» (екран прибирає його з адреси). */
    static volatile String KEY;
    static String withKey(String url) { return KEY == null || url.contains("#") ? url : url + "#k=" + KEY; }

    /** desk/res/ua2_desk.js з jar — поведінка вікна ПК (контекстне меню, клавіші браузера, масштаб, перетягування). */
    static String deskJs() {
        try (java.io.InputStream in = Window.class.getResourceAsStream("/ua2_desk.js")) {
            return in == null ? null : new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        } catch (Throwable e) { return null; }
    }

    /** Офіційний бутстрапер Evergreen WebView2 Runtime (Microsoft). Той самий — у desk/win/ft8ua.nsi. */
    static final String WV2_URL = "https://go.microsoft.com/fwlink/p/?LinkId=2124703";

    /** Системний браузер за замовчуванням (не конкретний msedge/chrome). */
    static boolean browse(String url) {
        if (!WinLook.MAC) try { if (java.awt.Desktop.isDesktopSupported()) { java.awt.Desktop.getDesktop().browse(new java.net.URI(url)); return true; } } catch (Throwable e) { System.out.println("Браузер: " + e); }
        return WinLook.openUrl(url);
    }

    /** Windows без вікна WebView2: зрозуміле повідомлення й завантаження Runtime на «Так». */
    static void noWebView2(String url) {
        String t = "Вікно FT8UA не відкрилося: потрібен Microsoft Edge WebView2 Runtime (безкоштовний компонент Windows від Microsoft).\n"
            + "FT8UA працює й відкрита у вашому браузері: " + url + "\n\n"
            + "Завантажити WebView2 Runtime зараз? Після встановлення перезапустіть FT8UA.\n\n"
            + "The FT8UA window needs Microsoft Edge WebView2 Runtime. FT8UA is open in your browser. Download the Runtime now?";
        if (WinLook.msgBox(t, "FT8UA — потрібен WebView2", 0x4 | 0x30) == 6) browse(WV2_URL); // MB_YESNO | MB_ICONWARNING; IDYES
    }

    /** Відкрите вікно (null — сховане в треї); «Відкрити» з трею — підняти його або створити нове. */
    private static volatile Webview current;
    private static volatile boolean macKeep;

    /** macOS: «Працювати далі» після закриття вікна — завершити цикл знищеного вікна, show() створить нове. */
    static void reopenMac() {
        macKeep = true;
        synchronized (LIVE) { Webview w = current; if (w != null) w.dispatch(w::close); }
    }
    /** Д11: вікно будується або відкрите — «Відкрити» з трею не лишає зайвого дозволу (інакше після закриття вікно відкривалось знову). */
    private static volatile boolean shown;
    /** Д12: current обнуляється до webview_destroy під цим замком — wake() не звертається до знищеного вікна. */
    private static final Object LIVE = new Object();
    private static final java.util.concurrent.Semaphore OPEN = new java.util.concurrent.Semaphore(0);

    static void wake() {
        synchronized (LIVE) {
            final Webview w = current;
            if (w == null) { if (!shown) OPEN.release(); return; }
            try {
                w.dispatch(new Runnable() { public void run() { if (WinLook.WIN) WinLook.front(w.nativeWindowPointer()); else if (!WinLook.MAC) LinuxTray.show(w.nativeWindowPointer()); } });
            } catch (Throwable e) { System.out.println("Вікно поверх: " + e); }
        }
    }

    private static java.nio.channels.FileLock single;

    /**
     * В16: одна копія на теку даних. Друга (вікно першої сховане в треї, порт зайнятий) просить першу показати вікно й виходить — false.
     * wait — перезапуск/оновлення: стара копія ще закривається, чекаємо її замок до 30 с.
     */
    static boolean first(java.io.File dir, boolean wait) {
        java.io.File wakeFile = new java.io.File(dir, "ft8ua.wake");
        try {
            java.nio.channels.FileChannel ch = java.nio.channels.FileChannel.open(new java.io.File(dir, "ft8ua.lock").toPath(),
                java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.WRITE);
            java.nio.channels.FileLock l = ch.tryLock();
            for (int i = 0; l == null && wait && i < 150; i++) { Thread.sleep(200); l = ch.tryLock(); }
            if (l == null) {
                ch.close();
                if (askWake(wakeFile)) { System.out.println("FT8UA уже працює — показую її вікно"); return false; }
                System.out.println("FT8UA уже працює, але не відповідає");
                if (WinLook.WIN) WinLook.msgBox("FT8UA уже працює (значок у треї). Якщо вікна немає — завершіть javaw.exe у диспетчері завдань.\n\nFT8UA is already running.", "FT8UA", 0x30);
                return false;
            }
            single = l;
            final java.net.ServerSocket ss = new java.net.ServerSocket(0, 4, java.net.InetAddress.getLoopbackAddress());
            java.nio.file.Files.write(wakeFile.toPath(), String.valueOf(ss.getLocalPort()).getBytes(java.nio.charset.StandardCharsets.US_ASCII));
            Thread t = new Thread(new Runnable() {
                public void run() {
                    while (true) {
                        try (java.net.Socket s = ss.accept()) {
                            s.setSoTimeout(2000);
                            if (s.getInputStream().read() == 'W') wake();
                        } catch (Throwable e) { if (ss.isClosed()) return; }
                    }
                }
            }, "ft8ua-wake");
            t.setDaemon(true);
            t.start();
        } catch (Throwable e) { System.out.println("Одна копія: " + e); } // без замка — як раніше
        return true;
    }

    private static boolean askWake(java.io.File wakeFile) {
        try (java.net.Socket s = new java.net.Socket()) {
            int port = Integer.parseInt(new String(java.nio.file.Files.readAllBytes(wakeFile.toPath()), java.nio.charset.StandardCharsets.US_ASCII).trim());
            s.connect(new java.net.InetSocketAddress(java.net.InetAddress.getLoopbackAddress(), port), 2000);
            s.getOutputStream().write('W');
            s.getOutputStream().flush();
            return true;
        } catch (Throwable e) { return false; }
    }

    /** До вимкнення програми: хрестик ховає вікно в трей, «Відкрити» з трею — нове вікно (WebView створюється в цьому ж потоці). Без трею — як раніше: хрестик вимикає. */
    static void show(String url, long until, Runnable quit) {
        boolean tray = WinLook.WIN && Tray.start(quit), wv = !Boolean.getBoolean("ft8ua.browser"); // ft8ua.browser — одразу браузер (перевірка запасного шляху) // Linux — LinuxTray у вікні (хрестик ховає, вікно живе до вимкнення)
        while (System.currentTimeMillis() < until) {
            shown = true;
            OPEN.drainPermits();
            if (wv) wv = window(url, until, quit);
            else browse(withKey(url));
            shown = false;
            if (!tray && wv && WinLook.MAC && macKeep) { macKeep = false; continue; } // 0.1.7: закрили під час TX/АВТО, у питанні — «Працювати далі» (MacApp.onTerminate): вікно знову
            if (!tray) { if (!wv && WinLook.MAC && until == Long.MAX_VALUE) MacApp.loop(Tray.en(), quit, url); if (!wv) sleepUntil(until); return; } // macOS: без вікна — цикл подій, інакше «не відповідає»
            if (System.currentTimeMillis() >= until) return;
            if (wv && !Tray.busy()) return; // 23.11: хрестик вимикає (тестер не знайшов, як закрити програму в треї)
            if (wv && WinLook.msgBox(Tray.en() ? "Transmit or autopilot is on.\n\nYes — quit FT8UA.\nNo — keep running in the tray." : "Увімкнено передачу або автопілот.\n\nТак — вимкнути FT8UA.\nНі — працювати далі у треї.", "FT8UA", 0x4 | 0x30) != 7) return; // MB_YESNO | MB_ICONWARNING; 7 — «Ні»
            if (wv) Tray.hidden(); // режим браузера: вікна не було — «сховано в трей» не кажемо
            try { while (!OPEN.tryAcquire(500, java.util.concurrent.TimeUnit.MILLISECONDS)) if (System.currentTimeMillis() >= until) return; }
            catch (InterruptedException e) { return; }
        }
    }

    private static void sleepUntil(long until) {
        while (System.currentTimeMillis() < until) { try { Thread.sleep(500); } catch (InterruptedException ex) { return; } }
    }

    /**
     * Як Webview.run(), але без webview_terminate після webview_destroy: avaje-webview 0.10 викликає його для вже знищеного вікна —
     * SIGSEGV при закритті (hs_err_pid*.log), повторне вікно з трею неможливе.
     */
    private static void run(Webview wv) throws Throwable {
        try { run0(wv); } finally { synchronized (LIVE) { current = null; } }
    }

    private static void run0(Webview wv) throws Throwable {
        Object n; Object p; java.lang.reflect.Method r, d;
        try {
            java.lang.reflect.Field fn = wv.getClass().getDeclaredField("wbNative"), fw = wv.getClass().getDeclaredField("webview");
            fn.setAccessible(true); fw.setAccessible(true);
            n = fn.get(wv); p = fw.get(wv);
            r = n.getClass().getDeclaredMethod("webview_run", java.lang.foreign.MemorySegment.class);
            d = n.getClass().getDeclaredMethod("webview_destroy", java.lang.foreign.MemorySegment.class);
            r.setAccessible(true); d.setAccessible(true);
        } catch (ReflectiveOperationException | RuntimeException e) { System.out.println("Вікно: " + e); wv.run(); return; }
        try { r.invoke(n, p); synchronized (LIVE) { current = null; } d.invoke(n, p); } catch (java.lang.reflect.InvocationTargetException e) { throw e.getCause(); }
    }

    /** Одне вікно до його закриття; false — WebView недоступний (тоді відкрито браузер). */
    private static boolean window(String url, long until, Runnable quit) {
        try {
            int[] mac = WinLook.MAC ? MacApp.screen() : null; // AWT на macOS вимкнено — розмір екрана від системи
            final int w = mac == null ? 1280 : Math.min(1280, mac[0]), h = mac == null ? 820 : Math.min(820, mac[1] - 130); // меню, заголовок, Dock
            WinLook.appId(); // до створення вікна: панель завдань групує як FT8UA, а не java/javaw
            Webview.Builder wb = Webview.builder();
            // 28.11 (macOS): avaje-webview розпаковує libwebview.dylib у ПОТОЧНУ теку, а для програми з Finder/Dock це «/» (лише читання) —
            // «Read-only file system», вікно не створювалось, екран ішов у браузер. На macOS — у тимчасову теку (Windows/Linux — як раніше).
            if (WinLook.MAC) wb = wb.extractToTemp(true);
            final Webview wv = wb.title("FT8UA " + ua.ft8ua.core.App.VERSION).width(w).height(h).enableDeveloperTools(false).shutdownHook(false).build(); // адреса — після setInitScript/bind (діють лише на наступні переходи)
            if (WinLook.WIN) {
                final java.lang.foreign.MemorySegment hwnd = wv.nativeWindowPointer();
                WinLook.icon(hwnd);
                WinLook.caption(hwnd, true);
                wv.bind("ft8uaTheme", a -> { WinLook.caption(hwnd, !a.contains("pole")); return ""; }); // ua2_desk.js: тема інтерфейсу змінилась
            }
            if (!WinLook.WIN && !WinLook.MAC) LinuxTray.attach(wv.nativeWindowPointer(), quit); // macOS: хрестик закриває вікно (без трею)
            if (WinLook.MAC) { MacApp.attach(Tray.en(), quit); MacApp.finish(Tray.en(), wv.nativeWindowPointer().address()); }
            String js = deskJs();
            if (KEY != null) js = "window.FT8UA_KEY=\"" + KEY + "\";" + (js == null ? "" : js); // 21.11 (2а): ключ власника — лише цьому вікну
            if (js != null) wv.setInitScript(js); // вікно ПК — програма, а не браузер (лише тут; телефон і сайт без змін)
            wv.loadURL(url);
            if (!fits(w, h)) wv.maximizeWindow(); // Windows не обрізає вікно по екрану: на 1366×768 чи 150 % масштабу «×» і низ були за краєм
            if (until != Long.MAX_VALUE) {
                Thread t = new Thread(() -> {
                    while (System.currentTimeMillis() < until) { try { Thread.sleep(200); } catch (InterruptedException e) { return; } }
                    synchronized (LIVE) { if (current == wv) wv.dispatch(wv::close); } // Д12: старе (знищене) вікно не чіпати
                }, "ft8ua-until");
                t.setDaemon(true);
                t.start();
            }
            current = wv;
            run(wv); // до закриття вікна
            return true;
        } catch (Throwable e) {
            String why = e + (e.getCause() != null ? " ← " + e.getCause() : "");
            System.out.println("Вікно WebView недоступне (" + why + "), відкриваю в браузері: " + url);
            ua.ft8ua.core.Report.ev("Вікно WebView недоступне — екран у браузері: " + why); // 28.11 (macOS 27): причина потрапляє у звіт
            // test47: «start msedge» падав без Edge («cannot find msedge») і лишав порожні вікна cmd — тепер системний браузер за замовчуванням
            if (!browse(withKey(url))) System.out.println("Браузер не запущено — відкрийте " + url + " у браузері");
            if (WinLook.WIN) noWebView2(url);
            return false;
        }
    }
}
