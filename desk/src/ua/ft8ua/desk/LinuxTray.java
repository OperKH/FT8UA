package ua.ft8ua.desk;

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
 * Linux: значок FT8UA через AppIndicator (GNOME з розширенням індикаторів — типово в Ubuntu; KDE, XFCE…) і хрестик, що ховає вікно GTK.
 * AWT-трей у GNOME/Wayland недоступний, тому — libayatana-appindicator3 (або libappindicator3) напряму. Усе — у потоці GTK (вікна).
 */
@SuppressWarnings("restricted") // Panama (--enable-native-access=ALL-UNNAMED)
final class LinuxTray {
    private LinuxTray() { }

    private static final Linker L = Linker.nativeLinker();
    private static final Arena A = Arena.global();
    private static final ValueLayout.OfLong P = ValueLayout.JAVA_LONG; // gpointer/gulong як число (amd64/arm64)
    private static MemorySegment window = MemorySegment.NULL;
    private static Runnable quit;
    private static boolean on;

    private static MethodHandle fn(SymbolLookup s, String name, FunctionDescriptor d) { return L.downcallHandle(s.find(name).orElseThrow(), d); }

    private static SymbolLookup lib(String... names) {
        for (String n : names) { try { return SymbolLookup.libraryLookup(n, A); } catch (Throwable ignored) { } } // немає цієї бібліотеки — пробуємо наступну
        return null;
    }

    /** Після створення вікна, до run(): значок у треї й хрестик → сховати. false — індикаторів немає (хрестик вимикає, як раніше). */
    static boolean attach(MemorySegment gtkWindow, Runnable onQuit) {
        try {
            if (!watcher()) { System.out.println("Трей: панель не показує індикатори (StatusNotifierWatcher) — хрестик вимикає програму"); return false; }
            SymbolLookup ai = lib("libayatana-appindicator3.so.1", "libappindicator3.so.1");
            if (ai == null) { System.out.println("Трей: немає libayatana-appindicator3 — хрестик вимикає програму"); return false; }
            SymbolLookup gtk = lib("libgtk-3.so.0"), gobj = lib("libgobject-2.0.so.0");
            window = gtkWindow;
            quit = onQuit;
            MethodHandle connect = fn(gobj, "g_signal_connect_data", FunctionDescriptor.of(P, ValueLayout.ADDRESS, ValueLayout.ADDRESS, P, P, P, ValueLayout.JAVA_INT));
            MethodHandles.Lookup lk = MethodHandles.lookup();
            MemorySegment onDel = L.upcallStub(lk.findStatic(LinuxTray.class, "onDelete", MethodType.methodType(int.class, long.class, long.class, long.class)),
                FunctionDescriptor.of(ValueLayout.JAVA_INT, P, P, P), A);
            MemorySegment onItem = L.upcallStub(lk.findStatic(LinuxTray.class, "onItem", MethodType.methodType(void.class, long.class, long.class)),
                FunctionDescriptor.ofVoid(P, P), A);

            MethodHandle aNew = fn(ai, "app_indicator_new", FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.JAVA_INT));
            MethodHandle aStatus = fn(ai, "app_indicator_set_status", FunctionDescriptor.ofVoid(ValueLayout.ADDRESS, ValueLayout.JAVA_INT));
            MethodHandle aMenu = fn(ai, "app_indicator_set_menu", FunctionDescriptor.ofVoid(ValueLayout.ADDRESS, ValueLayout.ADDRESS));
            MethodHandle aTitle = fn(ai, "app_indicator_set_title", FunctionDescriptor.ofVoid(ValueLayout.ADDRESS, ValueLayout.ADDRESS));
            MethodHandle mNew = fn(gtk, "gtk_menu_new", FunctionDescriptor.of(ValueLayout.ADDRESS));
            MethodHandle iNew = fn(gtk, "gtk_menu_item_new_with_label", FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.ADDRESS));
            MethodHandle sNew = fn(gtk, "gtk_separator_menu_item_new", FunctionDescriptor.of(ValueLayout.ADDRESS));
            MethodHandle append = fn(gtk, "gtk_menu_shell_append", FunctionDescriptor.ofVoid(ValueLayout.ADDRESS, ValueLayout.ADDRESS));
            MethodHandle showAll = fn(gtk, "gtk_widget_show_all", FunctionDescriptor.ofVoid(ValueLayout.ADDRESS));

            String png = iconFile();
            MemorySegment ind = (MemorySegment) aNew.invokeExact(A.allocateFrom("ft8ua"), A.allocateFrom(png == null ? "audio-input-microphone" : png), 0); // CATEGORY_APPLICATION_STATUS
            if (ind.address() == 0) return false;
            MemorySegment menu = (MemorySegment) mNew.invokeExact();
            String[] names = { "Відкрити FT8UA", null, "Вимкнути FT8UA" };
            for (int i = 0; i < names.length; i++) {
                MemorySegment it = names[i] == null ? (MemorySegment) sNew.invokeExact() : (MemorySegment) iNew.invokeExact(A.allocateFrom(names[i]));
                if (names[i] != null) { long ignored = (long) connect.invokeExact(it, A.allocateFrom("activate"), onItem.address(), (long) i, 0L, 0); }
                append.invokeExact(menu, it);
            }
            showAll.invokeExact(menu);
            aMenu.invokeExact(ind, menu);
            aTitle.invokeExact(ind, A.allocateFrom("FT8UA"));
            aStatus.invokeExact(ind, 1); // ACTIVE
            long h = (long) connect.invokeExact(window, A.allocateFrom("delete-event"), onDel.address(), 0L, 0L, 0);
            on = h != 0;
            return on;
        } catch (Throwable e) { System.out.println("Трей: " + e); return false; }
    }

    /** Чи є в сесії панель індикаторів (GNOME з розширенням AppIndicator, KDE…). Без неї значок не видно — тоді хрестик не ховає. */
    static boolean watcher() {
        try {
            Process p = new ProcessBuilder("gdbus", "call", "--session", "-d", "org.freedesktop.DBus", "-o", "/org/freedesktop/DBus",
                "-m", "org.freedesktop.DBus.NameHasOwner", "org.kde.StatusNotifierWatcher").redirectErrorStream(true).start();
            String r = new String(p.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            return p.waitFor(5, java.util.concurrent.TimeUnit.SECONDS) && r.contains("true");
        } catch (Throwable e) { return false; }
    }

    /** Значок з jar у файл (індикатор приймає шлях до PNG). */
    private static String iconFile() {
        try (java.io.InputStream in = LinuxTray.class.getResourceAsStream("/ft8ua_tray.png")) {
            if (in == null) return null;
            java.io.File f = java.io.File.createTempFile("ft8ua_tray_", ".png");
            f.deleteOnExit();
            java.nio.file.Files.copy(in, f.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            return f.getAbsolutePath();
        } catch (Throwable e) { return null; }
    }

    /** Хрестик: без передачі/автопілота — закрити (програма вимкнеться); інакше сховати вікно (TRUE — подію оброблено). */
    static int onDelete(long widget, long event, long data) {
        if (!Tray.busy()) return 0; // 23.11: без передачі/автопілота хрестик вимикає програму
        try {
            fn(lib("libgtk-3.so.0"), "gtk_widget_hide", FunctionDescriptor.ofVoid(ValueLayout.ADDRESS)).invokeExact(MemorySegment.ofAddress(widget));
        } catch (Throwable e) { System.out.println("Трей: " + e); return 0; }
        return 1;
    }

    /** Пункт меню трею: 0 — відкрити, 2 — вимкнути. */
    static void onItem(long item, long data) {
        if (data == 2) { new Thread(quit, "ft8ua-tray-quit").start(); return; }
        show(window);
    }

    /** Показати вікно поверх інших (потік GTK). */
    static void show(MemorySegment window) {
        if (window == null || window.address() == 0) return;
        try {
            SymbolLookup gtk = lib("libgtk-3.so.0");
            fn(gtk, "gtk_widget_show", FunctionDescriptor.ofVoid(ValueLayout.ADDRESS)).invokeExact(window);
            fn(gtk, "gtk_window_present", FunctionDescriptor.ofVoid(ValueLayout.ADDRESS)).invokeExact(window);
        } catch (Throwable e) { System.out.println("Вікно поверх: " + e); }
    }
}
