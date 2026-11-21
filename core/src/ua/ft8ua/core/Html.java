package ua.ft8ua.core;

/**
 * Малий шаблон HTML з екрануванням за замовчуванням (сторінки «Інструменти» — WebMore).
 * {@code t("<td>{}</td>", x)}: кожне «{}» — наступний аргумент; рядок і будь-що інше екрануються,
 * числа — як є, {@link #raw} — готовий фрагмент як є, {@link #url} — значення для адреси (кодується).
 * Кількість «{}» і аргументів мусить збігатися — інакше IllegalArgumentException (помилка видна в тесті).
 */
final class Html {
    private Html() { }

    /** Готовий фрагмент HTML (лише з {@link #t} або сталих рядків коду — не з даних). */
    static final class Raw {
        final String s;
        Raw(String s) { this.s = s == null ? "" : s; }
        @Override public String toString() { return s; }
    }

    static Raw raw(String s) { return new Raw(s); }

    /** Значення параметра адреси: URL-кодування (безпечне і в атрибуті). */
    static Raw url(String s) {
        try { return new Raw(java.net.URLEncoder.encode(s == null ? "" : s, "UTF-8")); } catch (Exception x) { return new Raw(""); }
    }

    static String esc(String s) {
        if (s == null) return "";
        StringBuilder b = new StringBuilder(s.length() + 8);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '<') b.append("&lt;"); else if (c == '>') b.append("&gt;"); else if (c == '&') b.append("&amp;"); else if (c == '"') b.append("&quot;"); else if (c == '\'') b.append("&#39;"); else b.append(c); // аудит 20.11: і «'» — на випадок атрибута в одинарних лапках
        }
        return b.toString();
    }

    /** Шаблон: «{}» → аргументи по черзі (екрановані, якщо не Raw і не число). */
    static String t(String tpl, Object... a) {
        StringBuilder b = new StringBuilder(tpl.length() + 32 * a.length);
        int k = 0, i = 0;
        while (true) {
            int j = tpl.indexOf("{}", i);
            if (j < 0) break;
            if (k >= a.length) throw new IllegalArgumentException("шаблон: «{}» більше, ніж аргументів: " + tpl);
            b.append(tpl, i, j).append(val(a[k++]));
            i = j + 2;
        }
        if (k != a.length) throw new IllegalArgumentException("шаблон: аргументів більше, ніж «{}»: " + tpl);
        return b.append(tpl, i, tpl.length()).toString();
    }

    static String val(Object o) {
        if (o == null) return "";
        if (o instanceof Raw) return ((Raw) o).s;
        if (o instanceof Number) return String.valueOf(o);
        return esc(String.valueOf(o));
    }
}
