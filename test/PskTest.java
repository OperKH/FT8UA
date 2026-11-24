import ua.ft8ua.core.*;
import java.lang.reflect.*;
import java.util.*;

/** PSK Reporter: розбір «мене чули» (XML retrieve) і пакет IPFIX (довжини, шаблони) — як 1.0. */
public class PskTest {
    static int fails = 0;
    static void ok(boolean c, String m) { System.out.println((c ? "OK   " : "FAIL ") + m); if (!c) fails++; }
    public static void main(String[] a) throws Exception {
        // IPFIX: шаблони і записи
        Method tpl = PskReporter.class.getDeclaredMethod("templates"); tpl.setAccessible(true);
        byte[] t = (byte[]) tpl.invoke(null);
        int l1 = ((t[2] & 255) << 8) | (t[3] & 255);
        ok(t[0] == 0 && t[1] == 3 && l1 == 0x24, "шаблон приймача: set 3, довжина 36");
        int off = l1, id2 = ((t[off] & 255) << 8) | (t[off + 1] & 255), l2 = ((t[off + 2] & 255) << 8) | (t[off + 3] & 255);
        ok(id2 == 2 && l2 == 0x3C && t.length == l1 + l2, "шаблон відправника: set 2, довжина 60, усього " + t.length);
        Method set = PskReporter.class.getDeclaredMethod("set", int.class, byte[].class); set.setAccessible(true);
        byte[] s = (byte[]) set.invoke(null, 0x9993, new byte[]{1, 2, 3, 4, 5});
        ok(s.length % 4 == 0 && ((s[2] & 255) << 8 | (s[3] & 255)) == s.length, "набір вирівняно до 4 байт");
        Method vc = PskReporter.class.getDeclaredMethod("validCall", String.class); vc.setAccessible(true);
        ok((Boolean) vc.invoke(null, "UT3UTX") && !(Boolean) vc.invoke(null, "<UT3UTX>") && !(Boolean) vc.invoke(null, "CQ") && (Boolean) vc.invoke(null, "SP9/UT3UTX"), "перевірка позивних");
        Method h2 = PskReporter.class.getDeclaredMethod("heardTwice", String.class, long.class); h2.setAccessible(true);
        ok(!(Boolean) h2.invoke(null, "SO7ZFJ|140", 1000000L) && !(Boolean) h2.invoke(null, "SO7ZFJ|140", 1000000L) && (Boolean) h2.invoke(null, "SO7ZFJ|140", 1030000L), "слабкий позивний — спот лише з другого слота");
        ok(!(Boolean) h2.invoke(null, "SO7ZFJ|140", 1030000L + 16 * 60000L), "через 16 хв — знову перший раз");
        ok(ua.ft8ua.core.cat.Rigs.baudOk(38400) && !ua.ft8ua.core.cat.Rigs.baudOk(34800) && !ua.ft8ua.core.cat.Rigs.baudOk(9800), "швидкість: одруки не стандартні");
        System.out.println(fails == 0 ? "PSK: УСІ ПЕРЕВІРКИ ЗЕЛЕНІ" : "PSK: ПОМИЛКИ " + fails);
        System.exit(fails == 0 ? 0 : 1);
    }
}
