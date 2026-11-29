package ua.ft8ua.desk;

import java.util.concurrent.TimeUnit;

/**
 * 29.11 (правило 10): сповіщення ОС на ПК — як шторка на Android. «Вас кличуть», «автопілот зупинився», VOX.
 * Windows — значок у треї (displayMessage), Linux — notify-send (libnotify), macOS — osascript «display notification».
 * Показуємо лише коли вікна програми не видно (екран не опитував стан > 5 с): у відкритій програмі — звук і повідомлення на екрані.
 */
final class DeskNotify {
    private DeskNotify() { }

    static boolean show(String title, String body) {
        try {
            if (WinLook.WIN) return Tray.message(title, body);
            String[] cmd = WinLook.MAC
                    ? new String[]{"osascript", "-e", "display notification " + as(body) + " with title " + as(title)}
                    : new String[]{"notify-send", "-a", "FT8UA", "-i", "dialog-information", title, body};
            Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
            p.getOutputStream().close();
            if (!p.waitFor(3, TimeUnit.SECONDS)) { p.destroyForcibly(); return false; }
            return p.exitValue() == 0;
        } catch (Throwable e) { return false; } // немає notify-send / osascript — без сповіщення, програма працює далі
    }

    /** Рядок AppleScript у лапках: без лапок і зворотних скісних усередині. */
    static String as(String s) { return "\"" + (s == null ? "" : s).replace("\\", "\\\\").replace("\"", "\\\"").replace('\n', ' ') + "\""; }
}
