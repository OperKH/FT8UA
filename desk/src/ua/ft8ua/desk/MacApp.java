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

    /** ⌘Q, Dock → Вимкнути, вихід із системи: shutdown() знімає передачу й закриває порт; до System.exit — NSTerminateLater (вихід із системи не скасовується). */
    static long onTerminate(long self, long cmd, long sender) {
        new Thread(quit, "ft8ua-mac-quit").start();
        return 2;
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
