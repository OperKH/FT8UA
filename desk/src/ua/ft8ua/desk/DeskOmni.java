package ua.ft8ua.desk;

import ua.ft8ua.core.Report;
import ua.ft8ua.core.cat.Cat;

import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * 0.1.7: керування через OmniRig (Windows). OmniRig — COM-сервер; з Java до нього — через PowerShell (ft8ua_omnirig.ps1 з jar):
 * Cat набору OMNIRIG пише команди Kenwood (FA, TX1, RX, MD2), міст перекладає їх у властивості OmniRig і повертає «FA…;».
 * Трансивер, порт і PTT налаштовано в самому OmniRig; тут лише номер (Rig 1 або Rig 2).
 * -Dft8ua.omni.cmd="python3 fake.py" — інший міст (тести на Linux); FT8UA_OMNI_MOCK=1 — міст без OmniRig (CI Windows).
 */
final class DeskOmni {
    private final DeskSerial owner;
    private volatile Process proc;
    private volatile OutputStream to;
    /** Стан OmniRig: 4 — на зв'язку; -1 — ще невідомо. */
    volatile int status = -1;
    volatile String statusText = "";

    DeskOmni(DeskSerial owner) { this.owner = owner; }

    private static volatile long checkedAt;
    private static volatile boolean installed;

    /** Чи є OmniRig у системі (раз на хвилину: реєстр HKCR\OmniRig.OmniRigX). */
    static boolean available() {
        if (System.getProperty("ft8ua.omni.cmd") != null || System.getenv("FT8UA_OMNI_MOCK") != null) return true;
        if (!WinLook.WIN) return false;
        long now = System.currentTimeMillis();
        if (now - checkedAt < 60000) return installed;
        checkedAt = now;
        try {
            Process p = new ProcessBuilder("reg", "query", "HKCR\\OmniRig.OmniRigX").redirectErrorStream(true).start();
            p.getInputStream().close();
            installed = p.waitFor(3, TimeUnit.SECONDS) && p.exitValue() == 0;
            if (p.isAlive()) p.destroyForcibly();
        } catch (Throwable e) { installed = false; }
        return installed;
    }

    /** «OmniRig 2 — …» → 2. */
    static int rigNo(String port) { return port != null && port.startsWith("OmniRig 2") ? 2 : 1; }

    private static List<String> command(int n) throws Exception {
        List<String> c = new ArrayList<String>();
        String o = System.getProperty("ft8ua.omni.cmd");
        if (o != null) { for (String s : o.trim().split("\\s+")) c.add(s); c.add(String.valueOf(n)); return c; }
        File f = File.createTempFile("ft8ua_omnirig", ".ps1");
        f.deleteOnExit();
        try (InputStream in = DeskOmni.class.getResourceAsStream("/ft8ua_omnirig.ps1")) {
            if (in == null) throw new IllegalStateException("немає ft8ua_omnirig.ps1 у програмі");
            byte[] b = in.readAllBytes(), bom = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF}; // BOM: Windows PowerShell 5.1 інакше читає файл як ANSI
            byte[] all = new byte[b.length + 3];
            System.arraycopy(bom, 0, all, 0, 3);
            System.arraycopy(b, 0, all, 3, b.length);
            Files.write(f.toPath(), all);
        }
        c.add("powershell.exe"); c.add("-NoLogo"); c.add("-NoProfile"); c.add("-NonInteractive"); c.add("-ExecutionPolicy"); c.add("Bypass");
        c.add("-File"); c.add(f.getAbsolutePath()); c.add(String.valueOf(n));
        return c;
    }

    boolean open(String port, final Cat c) {
        close();
        final int n = rigNo(port);
        try {
            ProcessBuilder pb = new ProcessBuilder(command(n));
            pb.redirectError(ProcessBuilder.Redirect.DISCARD);
            final Process p = pb.start();
            proc = p;
            to = p.getOutputStream();
            status = -1; statusText = "";
            Thread t = new Thread(new Runnable() { public void run() { read(p, c, n); } }, "ft8ua-omnirig");
            t.setDaemon(true);
            t.start();
            return true;
        } catch (Throwable e) {
            owner.error = "OmniRig: міст не запустився — " + e.getMessage();
            return false;
        }
    }

    private void read(Process p, Cat c, int n) {
        StringBuilder b = new StringBuilder();
        try (InputStream in = p.getInputStream()) {
            byte[] buf = new byte[512];
            int k;
            while ((k = in.read(buf)) > 0) {
                b.append(new String(buf, 0, k, StandardCharsets.UTF_8));
                int i;
                while ((i = b.indexOf(";")) >= 0) {
                    String m = b.substring(0, i).trim();
                    b.delete(0, i + 1);
                    line(m, c, n);
                }
                if (b.length() > 4096) b.setLength(0);
            }
        } catch (Throwable ignored) { } // потік закрито (міст вийшов або close) — нижче: обрив, якщо це не close()
        if (p == proc) { owner.lost = true; if (owner.error.isEmpty()) owner.error = "OmniRig: зв'язок із OmniRig обірвався"; }
    }

    void line(String m, Cat c, int n) {
        if (m.startsWith("ST")) {
            int sp = m.indexOf(' ');
            try { status = Integer.parseInt(sp < 0 ? m.substring(2) : m.substring(2, sp)); } catch (NumberFormatException e) { status = -1; }
            statusText = state(status, n);
            owner.error = status == 4 ? "" : statusText;
            Report.ev("OmniRig Rig " + n + ": " + statusText + (sp < 0 ? "" : " (" + m.substring(sp + 1) + ")"));
        } else if (m.startsWith("ER")) {
            String e = m.substring(2).trim();
            owner.error = "OmniRig: " + (e.equals("PTT") ? "ця модель в OmniRig не вмикає передачу — виберіть у FT8UA «Керування» VOX або налаштуйте PTT в OmniRig"
                    : e.contains("80040154") || e.contains("OmniRig.OmniRigX") ? "не встановлено або не зареєстровано" : e);
            Report.ev(owner.error);
        } else if (c != null) c.onData((m + ";").getBytes(StandardCharsets.US_ASCII));
    }

    /** Стан OmniRig (RigStatusX) — зрозумілим текстом. */
    static String state(int s, int n) {
        switch (s) {
            case 0: return "OmniRig: Rig " + n + " не налаштовано — виберіть трансивер і порт у вікні OmniRig";
            case 1: return "OmniRig: Rig " + n + " вимкнено в OmniRig";
            case 2: return "OmniRig: порт трансивера зайнятий іншою програмою";
            case 3: return "OmniRig: трансивер не відповідає — перевірте модель, порт і швидкість у OmniRig";
            case 4: return "OmniRig: на зв'язку";
            default: return "OmniRig: стан невідомий";
        }
    }

    void write(byte[] b) {
        OutputStream o = to;
        if (o == null) return;
        try { o.write(b); o.flush(); }
        catch (Throwable e) { if (o == to) { owner.lost = true; owner.error = "OmniRig: зв'язок із OmniRig обірвався"; } }
    }

    void close() {
        Process p = proc;
        proc = null;
        to = null;
        if (p == null) return;
        try { OutputStream o = p.getOutputStream(); o.write("RX;".getBytes(StandardCharsets.US_ASCII)); o.close(); } catch (Throwable ignored) { } // спершу зняти передачу
        try { if (!p.waitFor(1500, TimeUnit.MILLISECONDS)) p.destroy(); } catch (InterruptedException e) { p.destroy(); }
    }
}
