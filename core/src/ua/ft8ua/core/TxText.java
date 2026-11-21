package ua.ft8ua.core;

import java.util.Locale;

/** В3 (аналіз коду 19.11): тексти кроків для складених і нестандартних позивних — як genStdMsgs у WSJT-X. */
final class TxText {
    private TxText() { }

    /** Позивний вміщується в стандартне повідомлення (тип 1/2) повністю — інакше в ефір піде лише базовий. */
    static boolean stdForTx(String c) {
        String x = c == null ? "" : c.trim().toUpperCase(Locale.ROOT);
        if (x.length() < 3) return true; // ще не задано — як раніше
        if (x.endsWith("/P") || x.endsWith("/R")) x = x.substring(0, x.length() - 2);
        return x.indexOf('/') < 0 && Msg77.stdcall(x);
    }

    /**
     * Текст кроку o, якщо хоч один позивний нестандартний: нестандартний повністю — лише в типі 4, деінде — хеш у &lt;…&gt;;
     * null — обидва стандартні (звичайні тексти). target "" — цілі немає (CQ).
     */
    static String nonStd(int o, String target, String myCall, int snr) {
        boolean myStd = stdForTx(myCall), hisStd = o >= 1 && o <= 5 && target.length() > 0 ? stdForTx(target) : true;
        if (myStd && hisStd) return null;
        String my = myStd ? myCall : "<" + myCall + ">", his = hisStd ? target : "<" + target + ">";
        boolean mine = !myStd; // тип 4 несе повністю мій позивний (інакше — його)
        switch (o) {
            case 1: return mine ? "<" + target + "> " + myCall : target + " <" + myCall + ">";
            case 2: return his + " " + my + " " + QsoEngine.snrText(snr);
            case 3: return his + " " + my + " R" + QsoEngine.snrText(snr);
            case 4: return mine ? "<" + target + "> " + myCall + " RR73" : target + " <" + myCall + "> RR73";
            case 5: return mine ? "<" + target + "> " + myCall + " 73" : target + " <" + myCall + "> 73";
            default: return myStd ? null : "CQ " + myCall; // тип 4: без локатора й без модифікатора
        }
    }
}
