package ua.ft8ua.desk;

import java.io.File;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/**
 * macOS (24.11): меню програми (без нього у вікні не працюють ⌘C/⌘V/⌘Q), вихід з Dock/⌘Q через shutdown() — спершу зняти передачу
 * (NSApp terminate завершує процес повз Java), без App Nap (фонове вікно гальмувало б таймери передачі).
 * Objective-C — через Panama, у головному потоці, після створення вікна.
 */
@SuppressWarnings("restricted") // Panama (--enable-native-access=ALL-UNNAMED)
final class MacApp {
    private MacApp() { }

    private static final Linker L = Linker.nativeLinker();
    private static final Arena A = Arena.global();
    private static final ValueLayout.OfLong P = ValueLayout.JAVA_LONG; // id/SEL/NSUInteger — 64 біти
    private static SymbolLookup lib;
    private static Runnable quit;

    private static MethodHandle fn(String name, FunctionDescriptor d) { return L.downcallHandle(lib.find(name).orElseThrow(), d); }
    private static long cls(String n) throws Throwable { return (long) fn("objc_getClass", FunctionDescriptor.of(P, ValueLayout.ADDRESS)).invoke(A.allocateFrom(n)); }
    private static long sel(String n) throws Throwable { return (long) fn("sel_registerName", FunctionDescriptor.of(P, ValueLayout.ADDRESS)).invoke(A.allocateFrom(n)); }

    private static long msg(long o, String s, long... a) throws Throwable {
        ValueLayout[] t = new ValueLayout[a.length + 2];
        java.util.Arrays.fill(t, P);
        Object[] v = new Object[t.length];
        v[0] = o;
        v[1] = sel(s);
        for (int i = 0; i < a.length; i++) v[i + 2] = a[i];
        return (long) fn("objc_msgSend", FunctionDescriptor.of(P, t)).invokeWithArguments(v);
    }

    private static long str(String s) throws Throwable { return msg(cls("NSString"), "stringWithUTF8String:", A.allocateFrom(s).address()); }

    private static long menu(long bar, String title) throws Throwable {
        long it = msg(msg(cls("NSMenuItem"), "alloc"), "init"), m = msg(msg(cls("NSMenu"), "alloc"), "initWithTitle:", str(title));
        msg(it, "setSubmenu:", m);
        msg(bar, "addItem:", it);
        return m;
    }

    private static void item(long menu, String title, String action, String key) throws Throwable {
        msg(menu, "addItemWithTitle:action:keyEquivalent:", str(title), sel(action), str(key));
    }

    /** Після створення вікна, до run(). Збій — програма працює далі без меню. */
    static void attach(boolean en, Runnable onQuit) {
        try {
            quit = onQuit;
            lib = SymbolLookup.libraryLookup("/usr/lib/libobjc.A.dylib", A);
            long app = msg(cls("NSApplication"), "sharedApplication");
            // NSActivityUserInitiatedAllowingIdleSystemSleep | NSActivityLatencyCritical — до кінця роботи (retain)
            msg(msg(msg(cls("NSProcessInfo"), "processInfo"), "beginActivityWithOptions:reason:", 0xFF00EFFFFFL, str("FT8")), "retain");
            long bar = msg(msg(cls("NSMenu"), "alloc"), "init"), m = menu(bar, "FT8UA");
            item(m, en ? "Hide FT8UA" : "Сховати FT8UA", "hide:", "h");
            item(m, en ? "Quit FT8UA" : "Вимкнути FT8UA", "terminate:", "q");
            m = menu(bar, en ? "Edit" : "Редагування");
            item(m, en ? "Undo" : "Скасувати", "undo:", "z");
            item(m, en ? "Redo" : "Повернути", "redo:", "Z");
            item(m, en ? "Cut" : "Вирізати", "cut:", "x");
            item(m, en ? "Copy" : "Копіювати", "copy:", "c");
            item(m, en ? "Paste" : "Вставити", "paste:", "v");
            item(m, en ? "Select All" : "Вибрати все", "selectAll:", "a");
            m = menu(bar, en ? "Window" : "Вікно");
            item(m, en ? "Minimize" : "Згорнути", "performMiniaturize:", "m");
            item(m, en ? "Close" : "Закрити", "performClose:", "w");
            msg(app, "setMainMenu:", bar);
            long d = msg(app, "delegate");
            if (d == 0) { System.out.println("macOS: немає NSApp delegate — вихід без перехоплення"); return; }
            MemorySegment up = L.upcallStub(MethodHandles.lookup().findStatic(MacApp.class, "onTerminate", MethodType.methodType(long.class, long.class, long.class, long.class)),
                FunctionDescriptor.of(P, P, P, P), A);
            long c = (long) fn("object_getClass", FunctionDescriptor.of(P, P)).invoke(d);
            fn("class_replaceMethod", FunctionDescriptor.of(P, P, P, ValueLayout.ADDRESS, ValueLayout.ADDRESS))
                .invokeWithArguments(c, sel("applicationShouldTerminate:"), up, A.allocateFrom("Q@:@"));
            msg(app, "setDelegate:", 0L); // NSApplication запам'ятовує, які методи має delegate, — призначити заново
            msg(app, "setDelegate:", d);
            System.out.println("macOS: меню й вихід налаштовано");
        } catch (Throwable e) { System.out.println("macOS: меню — " + e); }
    }

    private static void size(long o, String s, double w, double h) throws Throwable {
        fn("objc_msgSend", FunctionDescriptor.ofVoid(P, P, ValueLayout.JAVA_DOUBLE, ValueLayout.JAVA_DOUBLE)).invoke(o, sel(s), w, h);
    }

    /**
     * Рідна поведінка вікна macOS (28.11). Викликати одразу після attach() у тому ж (головному) потоці; win — NSWindow вікна WebView.
     * Звичайний застосунок (Dock, ⌘Tab, виходить наперед); позиція й розмір вікна запам'ятовуються (NSWindow frame autosave);
     * повний екран (зелена кнопка, ⌃⌘F), мінімальний розмір; у меню — «Про FT8UA», «Вигляд», «Збільшити», «Усі вікна наперед», перелік вікон.
     * Збій — програма працює далі без цих доповнень.
     */
    private static volatile long win; // NSWindow поточного вікна (onTerminate: чи ще видно)
    private static volatile boolean miniNext; // 29.11: наступне вікно — одразу згорнути в Dock («Працювати далі» після червоної кнопки)

    static void finish(boolean en, long win) {
        MacApp.win = win;
        try {
            long app = msg(cls("NSApplication"), "sharedApplication");
            msg(app, "setActivationPolicy:", 0L); // як у loop(): значок у Dock і ⌘Tab
            if (win != 0) {
                msg(win, "setCollectionBehavior:", msg(win, "collectionBehavior") | (1L << 7)); // NSWindowCollectionBehaviorFullScreenPrimary
                size(win, "setContentMinSize:", 800, 560);
                msg(win, "setFrameAutosaveName:", str("FT8UA")); // відновлює збережені позицію й розмір, далі зберігає сам
                if (miniNext) { miniNext = false; msg(win, "miniaturize:", 0L); System.out.println("macOS: вікно згорнуто в Dock — програма працює далі"); }
                else msg(app, "activateIgnoringOtherApps:", 1L);
            } else msg(app, "activateIgnoringOtherApps:", 1L);
            long bar = msg(app, "mainMenu"), n = bar == 0 ? 0 : msg(bar, "numberOfItems");
            if (n < 3) return; // меню від attach() немає
            long m = msg(msg(bar, "itemAtIndex:", 0L), "submenu"); // меню програми: «Про FT8UA» першим
            msg(m, "insertItemWithTitle:action:keyEquivalent:atIndex:", str(en ? "About FT8UA" : "Про FT8UA"), sel("orderFrontStandardAboutPanel:"), str(""), 0L);
            msg(m, "insertItem:atIndex:", msg(cls("NSMenuItem"), "separatorItem"), 1L);
            long vi = msg(msg(cls("NSMenuItem"), "alloc"), "init"), v = msg(msg(cls("NSMenu"), "alloc"), "initWithTitle:", str(en ? "View" : "Вигляд"));
            msg(msg(v, "addItemWithTitle:action:keyEquivalent:", str(en ? "Enter Full Screen" : "Повний екран"), sel("toggleFullScreen:"), str("f")), "setKeyEquivalentModifierMask:", (1L << 20) | (1L << 18)); // ⌃⌘F
            msg(vi, "setSubmenu:", v);
            msg(bar, "insertItem:atIndex:", vi, n - 1); // перед «Вікно»
            long w = msg(msg(bar, "itemAtIndex:", n), "submenu"); // «Вікно» — тепер останнє
            item(w, en ? "Zoom" : "Збільшити", "performZoom:", "");
            msg(w, "addItem:", msg(cls("NSMenuItem"), "separatorItem"));
            item(w, en ? "Bring All to Front" : "Усі вікна наперед", "arrangeInFront:", "");
            msg(app, "setWindowsMenu:", w);
            System.out.println("macOS: вікно й меню налаштовано (повний екран, позиція вікна)");
        } catch (Throwable e) { System.out.println("macOS: вікно — " + e); }
    }

    private static String reopenUrl;

    /**
     * 28.11 (тестер, macOS 27): вікно WebView не створилось — екран у браузері, а головний потік спав: Dock показував «не відповідає»
     * і значок стрибав. Тепер головний потік крутить цикл подій macOS (NSApp run): меню, ⌘Q і Dock → Вимкнути — через shutdown(),
     * клік по значку в Dock знову відкриває браузер. Повертається лише при помилці (тоді — як раніше, сон).
     */
    static void loop(boolean en, Runnable onQuit, String url) {
        try {
            reopenUrl = url;
            lib = SymbolLookup.libraryLookup("/usr/lib/libobjc.A.dylib", A);
            long app = msg(cls("NSApplication"), "sharedApplication");
            msg(app, "setActivationPolicy:", 0L); // NSApplicationActivationPolicyRegular — значок у Dock і меню
            if (msg(app, "delegate") == 0) { // без вікна WebView делегата немає — свій клас з двома методами
                long c = (long) fn("objc_allocateClassPair", FunctionDescriptor.of(P, P, ValueLayout.ADDRESS, P)).invoke(cls("NSObject"), A.allocateFrom("FT8UADelegate"), 0L);
                MethodHandle add = fn("class_addMethod", FunctionDescriptor.of(ValueLayout.JAVA_BYTE, P, P, ValueLayout.ADDRESS, ValueLayout.ADDRESS));
                MemorySegment t = L.upcallStub(MethodHandles.lookup().findStatic(MacApp.class, "onTerminate", MethodType.methodType(long.class, long.class, long.class, long.class)), FunctionDescriptor.of(P, P, P, P), A);
                MemorySegment r = L.upcallStub(MethodHandles.lookup().findStatic(MacApp.class, "onReopen", MethodType.methodType(byte.class, long.class, long.class, long.class, byte.class)),
                    FunctionDescriptor.of(ValueLayout.JAVA_BYTE, P, P, P, ValueLayout.JAVA_BYTE), A);
                add.invokeWithArguments(c, sel("applicationShouldTerminate:"), t, A.allocateFrom("Q@:@"));
                add.invokeWithArguments(c, sel("applicationShouldHandleReopen:hasVisibleWindows:"), r, A.allocateFrom("c@:@c"));
                fn("objc_registerClassPair", FunctionDescriptor.ofVoid(P)).invoke(c);
                msg(app, "setDelegate:", msg(msg(c, "alloc"), "init"));
            }
            attach(en, onQuit);
            System.out.println("macOS: режим браузера, цикл подій запущено");
            msg(app, "run"); // до виходу (System.exit із shutdown())
        } catch (Throwable e) { System.out.println("macOS: цикл подій — " + e); }
    }

    /** Клік по значку в Dock, коли вікна немає (режим браузера), — відкрити екран у браузері знову. */
    static byte onReopen(long self, long cmd, long app, byte visible) {
        if (reopenUrl != null) Window.browse(Window.withKey(reopenUrl));
        return 1;
    }

    /** ⌘Q, Dock → Вимкнути, вихід із системи: shutdown() знімає передачу й закриває порт; до System.exit — NSTerminateLater (вихід із системи не скасовується). */
    static long onTerminate(long self, long cmd, long sender) {
        // 0.1.7: під час передачі чи АВТО — спитати (червона кнопка останнього вікна теж приходить сюди: webview — «завершити після останнього вікна»)
        if (Tray.busy() && !confirmQuit(Tray.en())) {
            boolean shown = false;
            try { shown = win != 0 && msg(win, "isVisible") != 0; } catch (Throwable e) { shown = false; }
            if (!shown) { miniNext = true; Window.reopenMac(); } // вікно вже закрито — нове відкриється згорнутим у Dock (29.11, правило 10: як «Ні» → трей на Windows/Linux)
            return 0; // NSTerminateCancel
        }
        new Thread(quit, "ft8ua-mac-quit").start();
        return 2;
    }

    /** 0.1.7: вікно закрили під час передачі чи автопілота — NSAlert «Вимкнути FT8UA?» (головний потік). true — вимикати; збій — true, як було. */
    static boolean confirmQuit(boolean en) {
        try {
            long a = msg(msg(cls("NSAlert"), "alloc"), "init");
            msg(a, "setMessageText:", str(en ? "Quit FT8UA?" : "Вимкнути FT8UA?"));
            msg(a, "setInformativeText:", str(en ? "Transmit or autopilot is on." : "Увімкнено передачу або автопілот."));
            msg(a, "addButtonWithTitle:", str(en ? "Quit" : "Вимкнути"));
            msg(a, "addButtonWithTitle:", str(en ? "Keep running" : "Працювати далі"));
            msg(msg(cls("NSApplication"), "sharedApplication"), "activateIgnoringOtherApps:", 1L);
            long r = msg(a, "runModal");
            System.out.println("macOS: питання про вихід — " + (r == 1000 ? "вимкнути" : "працювати далі"));
            return r == 1000; // NSAlertFirstButtonReturn
        } catch (Throwable e) { System.out.println("macOS: питання про вихід — " + e); return true; }
    }

    /** Розмір головного екрана в точках; null — невідомо. */
    static int[] screen() {
        try {
            SymbolLookup cg = SymbolLookup.libraryLookup("/System/Library/Frameworks/CoreGraphics.framework/CoreGraphics", A);
            int id = (int) L.downcallHandle(cg.find("CGMainDisplayID").orElseThrow(), FunctionDescriptor.of(ValueLayout.JAVA_INT)).invoke();
            FunctionDescriptor d = FunctionDescriptor.of(P, ValueLayout.JAVA_INT);
            int w = (int) (long) L.downcallHandle(cg.find("CGDisplayPixelsWide").orElseThrow(), d).invoke(id);
            int h = (int) (long) L.downcallHandle(cg.find("CGDisplayPixelsHigh").orElseThrow(), d).invoke(id);
            return w < 640 || h < 480 ? null : new int[]{ w, h };
        } catch (Throwable e) { System.out.println("macOS: екран — " + e); return null; }
    }

    /** Тека FT8UA.app, з якої запущено програму; null — не з пакета. */
    static File bundle() {
        for (File f = new File(System.getProperty("java.home", "")); f != null; f = f.getParentFile()) if (f.getName().endsWith(".app")) return f;
        return null;
    }

    /** Тема macOS: AppleInterfaceStyle=Dark — темна; ключа немає (код 1) — світла. */
    static String theme() throws Exception {
        Process p = new ProcessBuilder("defaults", "read", "-g", "AppleInterfaceStyle").redirectErrorStream(true).start();
        if (!p.waitFor(3, java.util.concurrent.TimeUnit.SECONDS)) { p.destroyForcibly(); return null; }
        return p.exitValue() == 0 && new String(p.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8).contains("Dark") ? "0" : "1";
    }
}
