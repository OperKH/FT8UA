package ua.ft8ua.desk;

import java.io.File;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * «Не гасити екран під час роботи» на ПК (14.11, автор): поки опція ввімкнена й програма працює — система не гасить екран і не засинає.
 * Без нових бібліотек і без зміни системних налаштувань: допоміжний процес тримає заборону лише доки живий —
 * Windows: PowerShell з SetThreadExecutionState(ES_CONTINUOUS | ES_SYSTEM_REQUIRED | ES_DISPLAY_REQUIRED);
 * Linux: gnome-session-inhibit (idle:suspend) або systemd-inhibit (idle:sleep).
 * Процес сам завершується, коли зникає FT8UA (перевірка PID кожні 20–30 с), — навіть після аварійного виходу.
 */
final class Awake {
    private Process p;
    private String why = "";

    /** Увімкнути/вимкнути (викликається з таймера ПК раз на кілька секунд). */
    synchronized void set(boolean on) {
        boolean alive = p != null && alive(p);
        if (on == alive) return;
        if (!on) { stop(); return; }
        try {
            List<String> cmd = command(pid());
            if (cmd == null) { if (!"нема".equals(why)) System.out.println("Не гасити екран: на цій системі немає засобу (gnome-session-inhibit / systemd-inhibit)"); why = "нема"; return; }
            ProcessBuilder pb = new ProcessBuilder(cmd);
            pb.redirectErrorStream(true);
            pb.redirectOutput(ProcessBuilder.Redirect.appendTo(new File(System.getProperty("java.io.tmpdir"), "ft8ua_awake.log")));
            p = pb.start();
            why = "";
        } catch (Throwable e) { ua.ft8ua.core.Report.err("не гасити екран (ПК)", e); p = null; }
    }

    synchronized void stop() {
        if (p != null) { try { p.destroy(); } catch (Throwable ignored) { } p = null; } // процес тримав заборону — з ним вона й знімається
    }

    static boolean alive(Process x) { try { x.exitValue(); return false; } catch (IllegalThreadStateException e) { return true; } }

    /** PID цієї JVM (Java 8: «pid@host»); 0 — невідомо. */
    static long pid() {
        try { String n = ManagementFactory.getRuntimeMXBean().getName(); return Long.parseLong(n.substring(0, n.indexOf('@'))); } catch (Throwable e) { return 0; }
    }

    /** Команда допоміжного процесу для цієї ОС; null — немає засобу. */
    static List<String> command(long pid) {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        List<String> c = new ArrayList<String>();
        if (os.contains("win")) {
            // лише одинарні лапки (без "), щоб аргумент не ламався в командному рядку Windows
            String alive = pid > 0 ? "Get-Process -Id " + pid + " -ErrorAction SilentlyContinue" : "$true";
            String ps = "$s='[DllImport(''kernel32.dll'')] public static extern uint SetThreadExecutionState(uint f);';"
                    + "$k=Add-Type -MemberDefinition $s -Name FtAwake -Namespace FT8UA -PassThru;"
                    + "while(" + alive + "){ [void]$k::SetThreadExecutionState([uint32]2147483651); Start-Sleep -Seconds 30 }";
            c.add("powershell"); c.add("-NoProfile"); c.add("-NonInteractive"); c.add("-WindowStyle"); c.add("Hidden"); c.add("-Command"); c.add(ps);
            return c;
        }
        if (os.contains("mac")) { // 22.11: macOS — системний caffeinate, живе поки живе програма
            c.add("caffeinate"); c.add("-di");
            if (pid > 0) { c.add("-w"); c.add(String.valueOf(pid)); }
            return c;
        }
        String loop = pid > 0 ? "while kill -0 " + pid + " 2>/dev/null; do sleep 20; done" : "while true; do sleep 20; done";
        if (onPath("gnome-session-inhibit")) {
            c.add("gnome-session-inhibit"); c.add("--inhibit"); c.add("idle:suspend"); c.add("--reason"); c.add("FT8UA: не гасити екран");
        } else if (onPath("systemd-inhibit")) {
            c.add("systemd-inhibit"); c.add("--what=idle:sleep"); c.add("--who=FT8UA"); c.add("--why=Не гасити екран"); c.add("--mode=block");
        } else if (onPath("xdg-screensaver")) { // 29.11 (правило 10): інші стільниці Linux — скидати лічильник заставки
            c.add("sh"); c.add("-c"); c.add(pid > 0 ? "while kill -0 " + pid + " 2>/dev/null; do xdg-screensaver reset >/dev/null 2>&1; sleep 50; done" : "while true; do xdg-screensaver reset >/dev/null 2>&1; sleep 50; done");
            return c;
        } else return null;
        c.add("sh"); c.add("-c"); c.add(loop);
        return c;
    }

    static boolean onPath(String exe) {
        String path = System.getenv("PATH");
        if (path == null) return false;
        for (String d : path.split(File.pathSeparator)) if (!d.isEmpty() && new File(d, exe).canExecute()) return true;
        return false;
    }
}
