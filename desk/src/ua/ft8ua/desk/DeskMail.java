package ua.ft8ua.desk;

import java.io.File;
import java.util.concurrent.TimeUnit;

/**
 * 29.11 (правило 10): лист eQSL з карткою вкладенням на ПК — як на Android (mailto вкладень не вміє).
 * Linux — xdg-email --attach (Thunderbird, Evolution, KMail); macOS — Mail (AppleScript); Windows — Outlook (COM), якщо встановлено.
 * Не вдалося (немає поштової програми з вкладеннями) — false: лист через mailto, картку людина додає сама.
 */
final class DeskMail {
    private DeskMail() { }

    static boolean attach(String to, String subject, String body, File f) {
        try {
            if (WinLook.WIN) return run(new String[]{"powershell", "-NoProfile", "-NonInteractive", "-Command",
                    "$o = New-Object -ComObject Outlook.Application; $m = $o.CreateItem(0); $m.To = " + ps(to) + "; $m.Subject = " + ps(subject)
                            + "; $m.Body = " + ps(body) + "; [void]$m.Attachments.Add(" + ps(f.getAbsolutePath()) + "); $m.Display()"}, 20);
            if (WinLook.MAC) return run(new String[]{"osascript", // лише якщо Mail уже відкрито: інакше Mail без облікового запису показав би майстер налаштування
                    "-e", "if application \"Mail\" is not running then error \"Mail не відкрито\"",
                    "-e", "tell application \"Mail\"",
                    "-e", "set m to make new outgoing message with properties {subject:" + DeskNotify.as(subject) + ", content:" + DeskNotify.as(body) + ", visible:true}",
                    "-e", "tell m to make new to recipient at end of to recipients with properties {address:" + DeskNotify.as(to) + "}",
                    "-e", "tell m to make new attachment with properties {file name:(POSIX file " + DeskNotify.as(f.getAbsolutePath()) + ")} at after the last paragraph of content",
                    "-e", "activate", "-e", "end tell"}, 20);
            if (!Awake.onPath("xdg-email")) return false;
            return run(new String[]{"xdg-email", "--subject", subject, "--body", body, "--attach", f.getAbsolutePath(), to}, 20);
        } catch (Throwable e) { return false; } // немає поштової програми з вкладеннями — запасний шлях mailto
    }

    /** Рядок PowerShell в одинарних лапках. */
    static String ps(String s) { return "'" + (s == null ? "" : s).replace("'", "''") + "'"; }

    private static boolean run(String[] cmd, int sec) throws Exception {
        Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
        p.getOutputStream().close();
        if (!p.waitFor(sec, TimeUnit.SECONDS)) { p.destroyForcibly(); return false; }
        return p.exitValue() == 0;
    }
}
