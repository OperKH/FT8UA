package ua.ft8ua.core;

import java.text.SimpleDateFormat;
import java.util.*;

/**
 * A3: «тебе чують слабо» — лише підказка (лампа «Стан станції», звіт). Порівнюємо, як чують нас, з тим, як чуємо ми тих самих станцій:
 * рапорти кореспондентів у журналі за добу (отримано − надіслано) і PSK Reporter (їхній прийом нас − наш прийом їх).
 * На однакових умовах шлях симетричний; медіана нижча за −8 дБ на ≥ 6 замірах — нас чують помітно гірше, ніж ми їх
 * (менша потужність за сусідів, рівень звуку/ALC, антена). Колір лампи не змінює.
 */
final class HeardWeak {
    static final int MIN = 6, LIMIT = -8;
    private final App app;
    private volatile String text = "";
    private volatile long at;

    HeardWeak(App app) { this.app = app; }

    /** Рядок для лампи/звіту або порожньо (замало даних). Раз на хвилину. */
    String text() {
        long now = System.currentTimeMillis();
        if (now - at > 60000) { at = now; try { text = build(now); } catch (Throwable e) { text = ""; } }
        return text;
    }

    String build(long now) {
        List<Integer> d = new ArrayList<Integer>();
        SimpleDateFormat f = new SimpleDateFormat("yyyyMMdd", Locale.ROOT);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        Date d0 = new Date(now - 24L * 3600 * 1000);
        String since = f.format(d0);
        SimpleDateFormat hf = new SimpleDateFormat("HHmmss", Locale.ROOT);
        hf.setTimeZone(TimeZone.getTimeZone("UTC"));
        String sinceT = hf.format(d0);
        int q = 0;
        for (Object[] r : app.db.query("SELECT rst_sent, rst_rcvd FROM qso WHERE deleted = 0 AND (qso_date > ? OR (qso_date = ? AND time_on >= ?)) AND (mode = 'FT8' OR mode = 'FT4' OR submode = 'FT4') AND (comment IS NULL OR comment <> ?)", since, since, sinceT, TestAir.MARK)) { // рівно 24 год (раніше — з початку вчорашньої доби, до 48 год)
            Integer s = num(r[0]), g = num(r[1]);
            if (s != null && g != null) { d.add(g - s); q++; }
        }
        int p = 0;
        List<PskHeard.Spot> sp = app.pskHeard.spots;
        if (sp != null) for (PskHeard.Spot x : sp) {
            if (now - x.ts > 24L * 3600 * 1000) continue;
            Integer them = num(x.rcvd);
            long[] us = app.qso.lastSnr.get(x.call); // як ми чули цю станцію (останнє)
            if (them == null || us == null || now - us[1] > 24L * 3600 * 1000) continue;
            d.add(them - (int) us[0]); p++;
        }
        return summary(d, q, p);
    }

    /** «на 11 дБ слабше, ніж ви їх (9 QSO, 4 PSK за добу) — …» / «як ти їх (−2 дБ, …)» / порожньо, якщо замало. */
    static String summary(List<Integer> d, int qso, int psk) {
        if (d.size() < MIN) return "";
        List<Integer> s = new ArrayList<Integer>(d);
        Collections.sort(s);
        int m = s.size() % 2 == 1 ? s.get(s.size() / 2) : Math.round((s.get(s.size() / 2 - 1) + s.get(s.size() / 2)) / 2f);
        String src = (qso > 0 ? qso + " QSO" : "") + (qso > 0 && psk > 0 ? ", " : "") + (psk > 0 ? psk + " PSK" : "") + " за добу";
        if (m <= LIMIT) return "слабо: на " + (-m) + " дБ гірше, ніж ви їх (" + src + "). Якщо потужність як у сусідів — перевірте рівень звуку/ALC, антену й КСХ";
        return "як ви їх (" + (m > 0 ? "+" : "") + m + " дБ, " + src + ")";
    }

    static Integer num(Object o) {
        if (o == null) return null;
        String t = String.valueOf(o).trim().replace("+", "");
        if (!t.matches("-?[0-9]{1,3}")) return null;
        int v = Integer.parseInt(t);
        return v < -40 || v > 40 ? null : v; // RST 599 і подібне — не дБ
    }
}
