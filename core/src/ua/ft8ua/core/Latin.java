package ua.ft8ua.core;

import java.util.Locale;

/**
 * Латиниця для QSL-картки: транслітерація українських імен за офіційними правилами (постанова КМУ № 55, 2010)
 * і короткий словник для додаткових даних (посада, організація, антена, місто), решта — транслітерацією.
 * (перенесено з 1.0 Latin без змін логіки)
 */
public final class Latin {
    private Latin() {
    }

    static boolean hasCyr(String s) {
        if (s == null) return false;
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch >= 0x0400 && ch <= 0x04FF) return true;
        }
        return false;
    }

    private static boolean isLetter(char ch) {
        return Character.isLetter(ch) || ch == '\'' || ch == '’' || ch == 'ʼ';
    }

    /** Транслітерація: Олександр → Oleksandr, Юрій → Yurii, Згурський → Zghurskyi. */
    public static String translit(String s) {
        if (s == null || !hasCyr(s)) return s == null ? "" : s;
        StringBuilder out = new StringBuilder(s.length() + 8);
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            char lo = Character.toLowerCase(ch);
            boolean up = ch != lo;
            boolean first = i == 0 || !isLetter(s.charAt(i - 1));
            String t;
            switch (lo) {
                case 'а': t = "a"; break;
                case 'б': t = "b"; break;
                case 'в': t = "v"; break;
                case 'г': t = (i > 0 && Character.toLowerCase(s.charAt(i - 1)) == 'з') ? "gh" : "h"; break;
                case 'ґ': t = "g"; break;
                case 'д': t = "d"; break;
                case 'е': t = "e"; break;
                case 'є': t = first ? "ye" : "ie"; break;
                case 'ж': t = "zh"; break;
                case 'з': t = "z"; break;
                case 'и': t = "y"; break;
                case 'і': t = "i"; break;
                case 'ї': t = first ? "yi" : "i"; break;
                case 'й': t = first ? "y" : "i"; break;
                case 'к': t = "k"; break;
                case 'л': t = "l"; break;
                case 'м': t = "m"; break;
                case 'н': t = "n"; break;
                case 'о': t = "o"; break;
                case 'п': t = "p"; break;
                case 'р': t = "r"; break;
                case 'с': t = "s"; break;
                case 'т': t = "t"; break;
                case 'у': t = "u"; break;
                case 'ф': t = "f"; break;
                case 'х': t = "kh"; break;
                case 'ц': t = "ts"; break;
                case 'ч': t = "ch"; break;
                case 'ш': t = "sh"; break;
                case 'щ': t = "shch"; break;
                case 'ь': t = ""; break;
                case 'ю': t = first ? "yu" : "iu"; break;
                case 'я': t = first ? "ya" : "ia"; break;
                // літери, яких немає в українській абетці (на випадок, якщо їх ввели)
                case 'ы': t = "y"; break;
                case 'э': t = "e"; break;
                case 'ё': t = "io"; break;
                case 'ъ': t = ""; break;
                case '\'': case '’': case 'ʼ':
                    // апостроф між літерами не передається
                    t = (i > 0 && i + 1 < s.length() && hasCyr(String.valueOf(s.charAt(i - 1))) && hasCyr(String.valueOf(s.charAt(i + 1)))) ? "" : String.valueOf(ch);
                    up = false;
                    break;
                default: t = String.valueOf(ch); up = false;
            }
            if (up && t.length() > 0) {
                // ВЕЛИКІ слова лишаються великими: ЩУКА → SHCHUKA, Щука → Shchuka
                boolean wordUpper = (i + 1 < s.length() && Character.isUpperCase(s.charAt(i + 1)))
                        || (i > 0 && Character.isUpperCase(s.charAt(i - 1)));
                t = wordUpper ? t.toUpperCase(Locale.ROOT) : Character.toUpperCase(t.charAt(0)) + t.substring(1);
            }
            out.append(t);
        }
        return out.toString();
    }

    // Найчастіші слова на QSL-картці; довші фрази — першими
    private static final String[][] DICT = {
            {"громадська організація «оператори аматорських радіостанцій україни»", "NGO \"Ukrainian Amateur Radio Operators\""},
            {"громадська організація", "NGO"},
            {"го", "NGO"},
            {"оператори аматорських радіостанцій україни", "Ukrainian Amateur Radio Operators"},
            {"ліга радіоаматорів україни", "Ukrainian Amateur Radio League"},
            {"радіоаматори для радіоаматорів", "By radio amateurs, for radio amateurs"},
            {"радіоаматор", "radio amateur"},
            {"радіоклуб", "radio club"},
            {"засновник", "founder"},
            {"співзасновник", "co-founder"},
            {"голова правління", "chairman of the board"},
            {"голова", "chairman"},
            {"президент", "president"},
            {"віцепрезидент", "vice president"},
            {"секретар", "secretary"},
            {"член", "member"},
            {"оператор", "operator"},
            {"начальник станції", "station manager"},
            {"область", "region"},
            {"обл.", "reg."},
            {"район", "district"},
            {"місто", "city"},
            {"україна", "Ukraine"},
            {"київ", "Kyiv"},
            {"харків", "Kharkiv"},
            {"одеса", "Odesa"},
            {"дніпро", "Dnipro"},
            {"львів", "Lviv"},
            {"запоріжжя", "Zaporizhzhia"},
            {"вінниця", "Vinnytsia"},
            {"полтава", "Poltava"},
            {"чернігів", "Chernihiv"},
            {"житомир", "Zhytomyr"},
            {"суми", "Sumy"},
            {"миколаїв", "Mykolaiv"},
            {"херсон", "Kherson"},
            {"черкаси", "Cherkasy"},
            {"рівне", "Rivne"},
            {"луцьк", "Lutsk"},
            {"тернопіль", "Ternopil"},
            {"івано-франківськ", "Ivano-Frankivsk"},
            {"ужгород", "Uzhhorod"},
            {"чернівці", "Chernivtsi"},
            {"хмельницький", "Khmelnytskyi"},
            {"кропивницький", "Kropyvnytskyi"},
            {"антена", "antenna"},
            {"диполь", "dipole"},
            {"вертикал", "vertical"},
            {"штир", "whip"},
            {"дельта", "delta loop"},
            {"рамка", "loop"},
            {"довгий провід", "long wire"},
            {"провід", "wire"},
            {"трансивер", "transceiver"},
            {"підсилювач", "amplifier"},
            {"дякую за зв'язок", "thanks for the QSO"},
            {"дякую за qso", "thanks for the QSO"},
            {"дякую", "thank you"},
            {"з повагою", "best regards"},
    };

    /** Додаткові дані англійською: відомі слова — перекладом, решта — латиницею. */
    public static String english(String s) {
        if (s == null || !hasCyr(s)) return s == null ? "" : s;
        String src = s;
        StringBuilder out = new StringBuilder();
        String low = src.toLowerCase(Locale.ROOT);
        int i = 0;
        outer:
        while (i < src.length()) {
            for (int k = 0; k < DICT.length; k++) {
                String w = DICT[k][0];
                if (low.startsWith(w, i)) {
                    boolean startOk = i == 0 || !Character.isLetter(low.charAt(i - 1));
                    int e = i + w.length();
                    boolean endOk = e >= low.length() || !Character.isLetter(low.charAt(e)) || w.endsWith(".");
                    // відмінки: «області», «антени» — беремо основу, якщо далі лише закінчення
                    int tail = e;
                    while (tail < low.length() && Character.isLetter(low.charAt(tail)) && tail - e < 3) tail++;
                    boolean caseOk = !endOk && w.length() >= 4 && tail - e <= 3 && (tail >= low.length() || !Character.isLetter(low.charAt(tail)));
                    if (startOk && (endOk || caseOk)) {
                        String tr = DICT[k][1];
                        if (Character.isUpperCase(src.charAt(i)) && tr.length() > 0 && Character.isLowerCase(tr.charAt(0)))
                            tr = Character.toUpperCase(tr.charAt(0)) + tr.substring(1);
                        out.append(tr);
                        i = endOk ? e : tail;
                        continue outer;
                    }
                }
            }
            int j = i;
            while (j < src.length() && Character.isLetter(src.charAt(j))) j++;
            if (j == i) j = i + 1;
            out.append(translit(src.substring(i, j)));
            i = j;
        }
        return out.toString().replace('«', '"').replace('»', '"');
    }
}
