package ua.ft8ua.core;

import java.util.*;

/**
 * Фільтр станцій, як 1.0: росія і білорусь заблоковані завжди (RA–RZ, R0–R9, UA–UI, EU–EW, також у складених
 * позивних); позивних на «Q» не буває (хибні розшифровки шуму); приховані країни (DXCC) і префікси — налаштування.
 * Власний позивний з росії/білорусі — програма не приймає (рішення UARO 8.11).
 */
public final class Block {
    public volatile Set<Integer> hiddenDxcc = Collections.emptySet();
    public volatile List<String> hiddenPrefixes = Collections.emptyList();
    /** Полювання (черга 24): автопілот кличе й відповідає лише цим країнам / префіксам; порожньо або вимкнено — без обмежень. */
    public volatile boolean huntOn = false;
    public volatile Set<Integer> huntDxcc = Collections.emptySet();
    public volatile List<String> huntPrefixes = Collections.emptyList();
    final Cty cty;

    public Block(Cty cty) { this.cty = cty; }

    static boolean looksLikeCall(String s) { return Cty.looksLikeCall(s); }

    static boolean ruByPrefix(String s) {
        if (s.length() < 3) return false;
        char a = s.charAt(0), b = s.charAt(1);
        if (a == 'R') return true;
        if (a == 'U' && b >= 'A' && b <= 'I') return true;
        return a == 'E' && (b == 'U' || b == 'V' || b == 'W');
    }

    public static boolean isRuBy(String call) {
        if (call == null) return false;
        String c = call.toUpperCase(Locale.ROOT).replace("<", "").replace(">", "").trim();
        if (c.length() < 3 || c.contains("...")) return false;
        for (String p : c.split("/")) if (p.length() >= 3 && looksLikeCall(p) && ruByPrefix(p)) return true;
        return false;
    }

    public static boolean qCall(String c) {
        if (c == null) return false;
        String base = "";
        for (String p : c.trim().toUpperCase(Locale.ROOT).split("/")) if (p.length() > base.length()) base = p;
        return base.matches("Q[A-Z0-9]?[0-9][A-Z0-9]*[A-Z]");
    }

    boolean prefixBlocked(String call) { return startsWithAny(call, hiddenPrefixes); }

    static boolean startsWithAny(String call, List<String> ps) {
        String u = call.toUpperCase(Locale.ROOT).replace("<", "").replace(">", "").trim();
        for (String p : ps) if (!p.isEmpty() && u.startsWith(p)) return true;
        return false;
    }

    /** Полювання увімкнено і список не порожній. */
    public boolean hunting() { return huntOn && (!huntDxcc.isEmpty() || !huntPrefixes.isEmpty()); }

    /** Полювання: станція не з обраних країн / префіксів — автопілот її не кличе й не відповідає (показ в Ефірі не змінюється). */
    public boolean huntSkip(String call) {
        if (call == null || !hunting()) return false;
        if (startsWithAny(call, huntPrefixes)) return false;
        Set<Integer> h = huntDxcc;
        if (h.isEmpty() || cty == null) return true;
        int d = cty.dxcc(call);
        return !(d > 0 && h.contains(d));
    }

    /** Прихована країна або префікс (налаштування користувача). */
    public boolean countryBlocked(String call) {
        if (call == null) return false;
        if (prefixBlocked(call)) return true;
        Set<Integer> h = hiddenDxcc;
        if (h.isEmpty() || cty == null) return false;
        int d = cty.dxcc(call);
        return d > 0 && h.contains(d);
    }

    /** Не кликати / не відповідати (автопілот, натиск). */
    public boolean blocked(String call) { return isRuBy(call) || countryBlocked(call); }

    /** Прибрати з ефіру (як фільтр після розшифровки в 1.0). */
    public boolean drop(Rx m) {
        if (isRuBy(m.from) || isRuBy(m.to)) return true;
        if (qCall(m.from) || qCall(m.to)) return true;
        return countryBlocked(m.from) || (!m.isCQ() && countryBlocked(m.to));
    }
}
