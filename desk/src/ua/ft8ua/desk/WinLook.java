package ua.ft8ua.desk;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.util.Locale;

/**
 * Windows: вікно як у звичайної програми, а не браузера — темний заголовок у колір інтерфейсу (DWM), значок FT8UA у вікні й
 * на панелі завдань (WM_SETICON) і власний AppUserModelID (той самий, що в ярликах установника — desk/win/ft8ua.nsi), щоб
 * вікно не групувалось із java/javaw. Panama (java.lang.foreign). Будь-яка помилка — тихо, вікно лишається як є.
 */
final class WinLook {
    private WinLook() { }

    /** Має збігатися з AUMID ярликів у desk/win/ft8ua.nsi. */
    static final String AUMID = "UARO.FT8UA";
    static final boolean WIN = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    static final boolean MAC = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("mac"); // 22.11: macOS — без GTK-трею, open замість xdg-open

    /** Показати файл у теці (провідник Windows / Finder); Linux — нічого. Зручність: файл уже збережено. */
    static void reveal(java.io.File f) {
        try {
            if (WIN) new ProcessBuilder("explorer.exe", "/select," + f.getAbsolutePath()).start();
            else if (MAC) new ProcessBuilder("open", "-R", f.getAbsolutePath()).start();
        } catch (Throwable ignored) { } // не вдалося показати — файл однаково збережено
    }

    /** Відкрити адресу системою (браузер, пошта) без java.awt — на macOS AWT конфліктує з вікном у головному потоці. */
    static boolean openUrl(String url) {
        try {
            new ProcessBuilder(WIN ? new String[] { "rundll32", "url.dll,FileProtocolHandler", url } : MAC ? new String[] { "open", url } : new String[] { "xdg-open", url }).start();
            return true;
        } catch (Throwable e) { System.out.println("Відкрити " + url + ": " + e); return false; }
    }
    private static final Linker L = Linker.nativeLinker();
    private static final Arena LIBS = Arena.global();

    @SuppressWarnings("restricted") // Panama: виклики WinAPI (запуск з --enable-native-access=ALL-UNNAMED)
    private static MethodHandle fn(String lib, String name, FunctionDescriptor d) {
        SymbolLookup s = SymbolLookup.libraryLookup(lib, LIBS);
        return L.downcallHandle(s.find(name).orElseThrow(), d);
    }

    /** До створення вікна: власний AppUserModelID процесу. */
    static void appId() {
        if (!WIN) return;
        try (Arena a = Arena.ofConfined()) {
            MethodHandle f = fn("shell32", "SetCurrentProcessExplicitAppUserModelID", FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS));
            int hr = (int) f.invokeExact(wstr(a, AUMID));
            if (hr != 0) System.out.println("AppUserModelID: 0x" + Integer.toHexString(hr));
        } catch (Throwable e) { System.out.println("AppUserModelID: " + e); }
    }

    /** Заголовок під тему інтерфейсу: dark — «Шек» (#121212), інакше «Поле» (#F2F2EE). Win10 — лише темний/світлий, без кольору. */
    static void caption(MemorySegment hwnd, boolean dark) {
        if (!WIN || hwnd == null || hwnd.address() == 0) return;
        try (Arena a = Arena.ofConfined()) {
            MethodHandle f = fn("dwmapi", "DwmSetWindowAttribute", FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_INT));
            MemorySegment v = a.allocate(ValueLayout.JAVA_INT);
            v.set(ValueLayout.JAVA_INT, 0, dark ? 1 : 0);
            int hr = (int) f.invokeExact(hwnd, 20, v, 4);                                    // DWMWA_USE_IMMERSIVE_DARK_MODE (Win10 20H1+, Win11)
            if (hr != 0) { int ignored = (int) f.invokeExact(hwnd, 19, v, 4); }               // старіші Win10
            v.set(ValueLayout.JAVA_INT, 0, dark ? 0x00121212 : 0x00EEF2F2);                  // COLORREF 0x00BBGGRR
            int ignored = (int) f.invokeExact(hwnd, 35, v, 4);                                // DWMWA_CAPTION_COLOR (Win11)
            v.set(ValueLayout.JAVA_INT, 0, dark ? 0x00E6E6E6 : 0x00202020);
            ignored = (int) f.invokeExact(hwnd, 36, v, 4);                                    // DWMWA_TEXT_COLOR (Win11)
        } catch (Throwable e) { System.out.println("Заголовок вікна: " + e); }
    }

    /** Значок вікна (мале — заголовок, велике — панель завдань і Alt+Tab) з .ico кількох розмірів у ресурсах jar. */
    static void icon(MemorySegment hwnd) {
        if (!WIN || hwnd == null || hwnd.address() == 0) return;
        try (Arena a = Arena.ofConfined()) {
            java.io.File ico = java.io.File.createTempFile("ft8ua_", ".ico");
            ico.deleteOnExit();
            try (java.io.InputStream in = WinLook.class.getResourceAsStream("/ft8ua.ico")) {
                if (in == null) return;
                java.nio.file.Files.copy(in, ico.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
            MethodHandle load = fn("user32", "LoadImageW", FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.JAVA_INT));
            MethodHandle send = fn("user32", "SendMessageW", FunctionDescriptor.of(ValueLayout.JAVA_LONG, ValueLayout.ADDRESS, ValueLayout.JAVA_INT, ValueLayout.JAVA_LONG, ValueLayout.ADDRESS));
            MethodHandle met = fn("user32", "GetSystemMetrics", FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT));
            MemorySegment p = wstr(a, ico.getAbsolutePath());
            int[][] kinds = { { 0, 49, 50 }, { 1, 11, 12 } };                                 // ICON_SMALL: SM_CXSMICON/SM_CYSMICON; ICON_BIG: SM_CXICON/SM_CYICON
            for (int[] k : kinds) {
                int w = (int) met.invokeExact(k[1]), h = (int) met.invokeExact(k[2]);
                MemorySegment hi = (MemorySegment) load.invokeExact(MemorySegment.NULL, p, 1, w, h, 0x10); // IMAGE_ICON, LR_LOADFROMFILE
                if (hi.address() != 0) { long ignored = (long) send.invokeExact(hwnd, 0x80, (long) k[0], hi); } // WM_SETICON
            }
        } catch (Throwable e) { System.out.println("Значок вікна: " + e); }
    }

    /** Показати вікно поверх інших (значок у треї, коли вікно вже відкрите). */
    static void front(MemorySegment hwnd) {
        if (!WIN || hwnd == null || hwnd.address() == 0) return;
        try {
            int ignored = (int) fn("user32", "ShowWindow", FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_INT)).invokeExact(hwnd, 9); // SW_RESTORE
            ignored = (int) fn("user32", "SetForegroundWindow", FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS)).invokeExact(hwnd);
        } catch (Throwable e) { System.out.println("Вікно поверх: " + e); }
    }

    /** Системне вікно повідомлення (MessageBoxW) поверх усіх; flags — MB_*. Повертає ID кнопки, 0 — не вдалося. */
    static int msgBox(String text, String title, int flags) {
        if (!WIN) return 0;
        try (Arena a = Arena.ofConfined()) {
            MethodHandle f = fn("user32", "MessageBoxW", FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.JAVA_INT));
            return (int) f.invokeExact(MemorySegment.NULL, wstr(a, text), wstr(a, title), flags | 0x40000); // MB_TOPMOST
        } catch (Throwable e) { System.out.println("Повідомлення: " + e); return 0; }
    }

    private static MemorySegment wstr(Arena a, String s) {
        return a.allocateFrom(s, java.nio.charset.StandardCharsets.UTF_16LE);
    }
}
