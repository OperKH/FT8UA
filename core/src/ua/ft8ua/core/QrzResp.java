package ua.ft8ua.core;

import java.net.URLDecoder;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Розбір відповіді QRZ Logbook API (винесено з Qrz, 14.11 — баг test42 «завантажити журнал — порожній»). */
final class QrzResp {
    private QrzResp() { }

    /** Поля відповіді логбука після ADIF (якщо QRZ поставить ADIF не останнім). */
    static final Pattern NEXT_FIELD = Pattern.compile("&(RESULT|COUNT|LOGIDS|LOGID|REASON|STATUS|EXTENDED|DATA)=", Pattern.CASE_INSENSITIVE);

    /**
     * Відповідь логбука «RESULT=OK&COUNT=…&LOGIDS=…&ADIF=…». ADIF може прийти як є, з HTML-сутностями (&amp;lt;eor&amp;gt;), у %-кодуванні
     * або в обох разом (%26lt%3B) — розкодовуємо, доки не з'являться теги (тест-42, автор: «завантажити журнал — каже порожній»: %26lt%3B не розпізнавалось).
     */
    static Map<String, String> parse(String x) {
        Map<String, String> m = new HashMap<String, String>();
        if (x == null) x = "";
        Matcher am = Pattern.compile("(?:^|&)ADIF=", Pattern.CASE_INSENSITIVE).matcher(x);
        String head = x, a = null;
        if (am.find()) {
            int vs = am.end();
            Matcher nm = NEXT_FIELD.matcher(x);
            int ve = nm.find(vs) ? nm.start() : x.length();
            a = x.substring(vs, ve);
            head = x.substring(0, am.start()) + (ve < x.length() ? x.substring(ve) : "");
        }
        for (String kv : head.split("&")) {
            int e = kv.indexOf('=');
            if (e > 0) {
                String k = kv.substring(0, e).trim().toUpperCase(Locale.ROOT);
                try { m.put(k, URLDecoder.decode(kv.substring(e + 1), "UTF-8")); } catch (Throwable ex) { m.put(k, kv.substring(e + 1)); }
            }
        }
        if (a != null) m.put("ADIF", adifText(a));
        return m;
    }

    /** ADIF з відповіді QRZ → звичайний текст «<call:5>…<eor>»: %-кодування й HTML-сутності (у будь-якому порядку, до 3 шарів). */
    static String adifText(String a) {
        for (int i = 0; i < 3; i++) {
            String b = a;
            if (Pattern.compile("%(3[Cc]|3[Ee]|26)").matcher(b).find()) try { b = URLDecoder.decode(b, "UTF-8"); } catch (Throwable ignored) { } // зіпсований %-код — як є
            b = b.replace("&lt;", "<").replace("&gt;", ">").replace("&#60;", "<").replace("&#62;", ">").replace("&#x3C;", "<").replace("&#x3E;", ">")
                    .replace("&#x3c;", "<").replace("&#x3e;", ">").replace("&quot;", "\"").replace("&amp;", "&");
            if (b.equals(a)) break;
            a = b;
        }
        return a;
    }
}
