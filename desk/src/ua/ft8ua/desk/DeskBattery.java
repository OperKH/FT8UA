package ua.ft8ua.desk;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 29.11 (правило 10): заряд батареї ноутбука — «Автопілот: зупинитися при заряді нижче», як на Android.
 * Linux — /sys/class/power_supply/BAT*, macOS — pmset -g batt, Windows — Win32_Battery (PowerShell).
 * Читаємо не частіше разу на хвилину (PowerShell — до секунди). Без батареї (стаціонарний ПК) — −1: правило не діє.
 */
final class DeskBattery {
    private DeskBattery() { }
    private static volatile long at;
    private static volatile int level = -1;
    private static volatile boolean charging = true;

    static int level() { refresh(); return level; }
    static boolean charging() { refresh(); return charging; }

    private static synchronized void refresh() {
        long now = System.currentTimeMillis();
        if (now - at < 60000 && at > 0) return;
        at = now;
        try {
            if (WinLook.WIN) win();
            else if (WinLook.MAC) mac();
            else linux();
        } catch (Throwable e) { level = -1; charging = true; } // не вдалося прочитати — правило заряду не діє
    }

    private static void linux() throws Exception {
        level = -1; charging = true;
        try (java.util.stream.Stream<Path> s = Files.list(Paths.get("/sys/class/power_supply"))) {
            for (Path p : (Iterable<Path>) s::iterator) {
                if (!p.getFileName().toString().startsWith("BAT")) continue;
                level = Integer.parseInt(new String(Files.readAllBytes(p.resolve("capacity")), StandardCharsets.US_ASCII).trim());
                String st = new String(Files.readAllBytes(p.resolve("status")), StandardCharsets.US_ASCII).trim();
                charging = !st.equals("Discharging");
                return;
            }
        }
    }

    private static void mac() throws Exception {
        String o = run("pmset", "-g", "batt");
        Matcher m = Pattern.compile("(\\d{1,3})%;\\s*([a-zA-Z ]+)").matcher(o);
        if (!m.find()) { level = -1; charging = true; return; }
        level = Integer.parseInt(m.group(1));
        charging = !m.group(2).trim().startsWith("discharging");
    }

    private static void win() throws Exception {
        String o = run("powershell", "-NoProfile", "-NonInteractive", "-Command",
                "$b = Get-CimInstance Win32_Battery | Select-Object -First 1; if ($b) { \"$($b.EstimatedChargeRemaining) $($b.BatteryStatus)\" }");
        Matcher m = Pattern.compile("(\\d{1,3})\\s+(\\d+)").matcher(o);
        if (!m.find()) { level = -1; charging = true; return; }
        level = Integer.parseInt(m.group(1));
        charging = !m.group(2).equals("1"); // 1 — розряджається; 2 і більше — мережа / заряджання
    }

    private static String run(String... cmd) throws Exception {
        Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
        p.getOutputStream().close();
        if (!p.waitFor(5, TimeUnit.SECONDS)) { p.destroyForcibly(); return ""; }
        return new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
    }
}
