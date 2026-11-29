package ua.ft8ua.desk;

import java.awt.MenuItem;
import java.awt.PopupMenu;
import java.awt.SystemTray;
import java.awt.TrayIcon;

/**
 * Значок FT8UA у треї (Windows — область сповіщень; Linux — індикатори GNOME/KDE).
 * 23.11 (тестер: «не зміг вимкнути»): хрестик вимикає програму; лише коли ввімкнено передачу чи автопілот — питає, і «Ні» ховає сюди.
 */
final class Tray {
    private Tray() { }

    private static TrayIcon icon;
    private static boolean told;
    private static MenuItem openItem, offItem;
    /** Мова інтерфейсу англійська (налаштування «lang» = 1); null — українська. */
    static volatile java.util.function.BooleanSupplier en;

    /** Передача чи автопілот увімкнені — хрестик спершу питає. */
    static volatile java.util.function.BooleanSupplier busy;
    static boolean busy() { java.util.function.BooleanSupplier b = busy; try { return b != null && b.getAsBoolean(); } catch (Throwable x) { return false; } }

    static boolean en() { java.util.function.BooleanSupplier e = en; try { return e != null && e.getAsBoolean(); } catch (Throwable x) { return false; } }

    /** Підписи меню — мовою інтерфейсу (перед показом меню: мову можна змінити під час роботи). */
    static void labels() {
        boolean e = en();
        if (openItem != null) openItem.setLabel(e ? "Open FT8UA" : "Відкрити FT8UA");
        if (offItem != null) offItem.setLabel(e ? "Quit FT8UA" : "Вимкнути FT8UA");
    }

    /** true — значок є (тоді хрестик лише ховає вікно). Без трею (headless, GNOME без індикаторів) — false: хрестик вимикає, як раніше. */
    static boolean start(Runnable quit) {
        try {
            if (java.awt.GraphicsEnvironment.isHeadless() || !SystemTray.isSupported()) { System.out.println("Трей недоступний — хрестик вимикає програму"); return false; }
            java.awt.Image img;
            try (java.io.InputStream in = Tray.class.getResourceAsStream("/ft8ua_tray.png")) {
                if (in == null) return false;
                img = javax.imageio.ImageIO.read(in);
            }
            PopupMenu m = new PopupMenu();
            MenuItem open = new MenuItem("Відкрити FT8UA");
            openItem = open;
            open.addActionListener(e -> Window.wake());
            MenuItem off = new MenuItem("Вимкнути FT8UA");
            offItem = off;
            off.addActionListener(e -> { SystemTray.getSystemTray().remove(icon); new Thread(quit, "ft8ua-tray-quit").start(); });
            m.add(open);
            m.addSeparator();
            m.add(off);
            icon = new TrayIcon(img, "FT8UA " + ua.ft8ua.core.App.VERSION, m);
            icon.setImageAutoSize(true);
            labels();
            icon.addMouseListener(new java.awt.event.MouseAdapter() { @Override public void mousePressed(java.awt.event.MouseEvent ev) { labels(); } });
            icon.addActionListener(e -> Window.wake()); // подвійне клацання (Windows) / клацання (Linux)
            SystemTray.getSystemTray().add(icon);
            return true;
        } catch (Throwable e) { System.out.println("Трей: " + e); icon = null; return false; }
    }

    /** 29.11: сповіщення ОС (Windows) — повідомлення значка в треї; немає значка — false. */
    static boolean message(String title, String body) {
        TrayIcon i = icon;
        if (i == null) return false;
        try { i.displayMessage(title, body, TrayIcon.MessageType.INFO); return true; } catch (Throwable e) { return false; }
    }

    /** Один раз за запуск, після першого закриття вікна: програма не вимкнулась. */
    static void hidden() {
        if (icon == null || told) return;
        told = true;
        try {
            if (en()) icon.displayMessage("FT8UA keeps running", "The window is hidden in the tray. To quit — right-click the icon → «Quit FT8UA».", TrayIcon.MessageType.INFO);
            else icon.displayMessage("FT8UA працює далі", "Вікно сховано в трей. Вимкнути — правою кнопкою на значку → «Вимкнути FT8UA».", TrayIcon.MessageType.INFO);
        }
        catch (Throwable ignored) { } // підказка — зручність; без неї трей працює
    }
}
