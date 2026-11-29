package ua.ft8ua.desk;

import ua.ft8ua.core.cat.Cat;

import java.io.File;
import java.nio.file.Files;

/**
 * 0.1.7: OmniRig через міст. «DeskOmniTest fake <fake_omnirig.py>» (Linux, test_quick) — повна перевірка з імітацією;
 * «DeskOmniTest ps» (Windows CI, FT8UA_OMNI_MOCK=1) — справжній ft8ua_omnirig.ps1 з jar/теки класів у PowerShell 5.1.
 */
public class DeskOmniTest {
    static int bad, n;
    static void ok(boolean c, String m) { n++; if (!c) { bad++; System.out.println("  ✗ " + m); } }
    static String log(File f) throws Exception { return f.exists() ? new String(Files.readAllBytes(f.toPath()), "UTF-8") : ""; }
    static boolean waitFor(java.util.function.BooleanSupplier c, long ms) throws Exception {
        long end = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < end) { if (c.getAsBoolean()) return true; Thread.sleep(50); }
        return c.getAsBoolean();
    }

    public static void main(String[] a) throws Exception {
        boolean fake = a.length > 0 && a[0].equals("fake");
        long wait = fake ? 5000 : 30000; // PowerShell на CI запускається довго
        File lg = File.createTempFile("omni", ".log");
        final String py = fake ? "python3 " + a[1] + " --log " + lg.getPath() : null;
        if (fake) System.setProperty("ft8ua.omni.cmd", py);
        // ---- на зв'язку: частота, режим, PTT, читання частоти, закриття знімає передачу
        DeskSerial s = new DeskSerial();
        ok(DeskSerial.ports().contains("OmniRig 1 — OmniRig, трансивер Rig 1"), "у списку портів немає OmniRig 1");
        Cat c = new Cat(Cat.OMNIRIG, 0, Cat.PTT_CAT, s);
        ok(s.open("OmniRig 1 — OmniRig, трансивер Rig 1", 9600, c), "міст не відкрився: " + s.error);
        c.ptt(false);
        c.setFreq(14074000); c.setUsbMode();
        c.readFreq();
        final Cat cc = c;
        ok(waitFor(() -> cc.freq() == 14074000 && cc.freqAt > 0, wait), "частота не прочиталась: " + c.freq() + " " + s.error);
        ok(waitFor(() -> "OmniRig: на зв'язку".equals(s.omniState()), wait), "стан: " + s.omniState());
        ok(s.error.isEmpty() && !s.lost, "помилка на зв'язку: " + s.error);
        if (fake) {
            c.ptt(true); c.readFreq();
            ok(waitFor(() -> { try { return log(lg).contains("PTT ON"); } catch (Exception e) { return false; } }, wait), "PTT не дійшов: " + log(lg));
            s.close();
            ok(waitFor(() -> { try { return log(lg).endsWith("PTT OFF\nEOF\n"); } catch (Exception e) { return false; } }, wait), "закриття не зняло передачу: " + log(lg).replace("\n", " | "));
            ok(!s.lost, "закриття — це не обрив");
            String l = log(lg);
            ok(l.contains("FREQ 14074000") && l.contains("MODE DIG"), "частота/режим: " + l.replace("\n", " | "));
            // ---- не налаштовано: частоти немає, зрозумілий текст
            System.setProperty("ft8ua.omni.cmd", py + " --state 0");
            DeskSerial s2 = new DeskSerial(); Cat c2 = new Cat(Cat.OMNIRIG, 0, Cat.PTT_CAT, s2);
            ok(s2.open("OmniRig 2 — OmniRig, трансивер Rig 2", 9600, c2), "Rig 2 не відкрився");
            c2.readFreq();
            ok(waitFor(() -> s2.error.contains("Rig 2 не налаштовано"), wait), "немає тексту «не налаштовано»: " + s2.error);
            ok(c2.freqAt == 0, "частота від неналаштованого OmniRig");
            s2.close();
            // ---- обрив мосту → lost (сторожа CAT перепідключить)
            System.setProperty("ft8ua.omni.cmd", py + " --die 2");
            DeskSerial s3 = new DeskSerial(); Cat c3 = new Cat(Cat.OMNIRIG, 0, Cat.PTT_CAT, s3);
            s3.open("OmniRig 1 — x", 9600, c3); c3.readFreq(); c3.readFreq(); c3.readFreq();
            ok(waitFor(() -> s3.lost, wait), "обрив не помічено");
            ok(s3.error.contains("обірвався"), "текст обриву: " + s3.error);
            s3.close();
            // ---- текст помилки COM від мосту
            DeskOmni o = new DeskOmni(s3);
            o.line("ERRetrieving the COM class factory for component with CLSID failed due to the following error: 80040154", null, 1);
            ok(s3.error.equals("OmniRig: не встановлено або не зареєстровано"), "ER: " + s3.error);
            ok(DeskOmni.rigNo("OmniRig 2 — x") == 2 && DeskOmni.rigNo("OmniRig 1 — x") == 1, "номер Rig");
        } else s.close();
        System.out.println(bad == 0 ? "OMNIRIG: УСІ " + n + " ПЕРЕВІРОК ЗЕЛЕНІ" + (fake ? " (імітація)" : " (PowerShell)") : "OMNIRIG: ПОМИЛОК " + bad + " з " + n);
        System.exit(bad == 0 ? 0 : 1);
    }

}
