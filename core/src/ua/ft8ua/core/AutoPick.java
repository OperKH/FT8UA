package ua.ft8ua.core;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Locale;

/** Правила вибору цілі автопілотом (винесено з QsoEngine). Мапа — Ж2 (19.11): хто не відповів на всі виклики,
 *  того автопілот не кличе MS (як «не відповідає» у JTDX); ручний виклик — можна. */
final class AutoPick extends HashMap<String, Long> {
    private static final long serialVersionUID = 1L;
    static final long MS = 30 * 60 * 1000L;

    void mark(String call, long now) {
        put(call, now);
        Report.ev("Не відповідає: " + call + " — автопілот не кличе " + MS / 60000 + " хв");
    }

    boolean recent(String call, long now) {
        Long t = get(call);
        return t != null && now - t < MS;
    }

    /** CQ з модифікатором (CQ DX / CQ EU …): чи можна відповідати з мого континенту. */
    static boolean modifierAllows(String modifier, String myCont, String theirCont) {
        String mod = modifier == null ? "" : modifier.trim().toUpperCase(Locale.ROOT);
        if (mod.isEmpty()) return true;
        String mine = myCont == null ? "EU" : myCont.toUpperCase(Locale.ROOT);
        if (mod.equals("DX")) return theirCont == null || !theirCont.toUpperCase(Locale.ROOT).equals(mine);
        if (Arrays.asList("EU", "NA", "SA", "AF", "AS", "OC", "AN").contains(mod)) return mod.equals(mine);
        if (Arrays.asList("JA", "USA", "VK", "ZL").contains(mod)) return false;
        return true;
    }
}
