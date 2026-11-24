package ua.ft8ua.core;

import java.util.List;

/** Перевірки розшифровок циклу щодо цілі QSO (винесено з QsoEngine, межа розміру файлу). Викликаються під монітором автомата. */
final class QsoScan {
    private QsoScan() { }

    /**
     * B2: ціль цього циклу почала або веде QSO з іншою станцією (локатор, рапорт, R+рапорт — не нам), а нам не відповіла.
     * RR73/73 іншому — це кінець чужого QSO (ціль може прийти до нас), CQ — не QSO: тоді null.
     */
    static String busyWith(QsoEngine e, List<Rx> msgs) {
        String other = null;
        for (Rx m : msgs) {
            if (m.seq == e.mySeq || !QsoEngine.fromTarget(m.from, e.target)) continue;
            if (e.isMe(m.to)) return null; // нам теж відповідає — не відпускаємо
            if (m.isCQ() || m.to.length() < 3) continue;
            int o = m.order();
            if (o >= 1 && o <= 3) other = m.to;
        }
        return other;
    }

    /** 0 — ціль кличе мене; 1 — від цілі нічого; >1 — ціль кличе інших. */
    static int callsMe(QsoEngine e, List<Rx> msgs) {
        int n = 1;
        for (int i = msgs.size() - 1; i >= 0; i--) {
            Rx m = msgs.get(i);
            if (m.seq == e.mySeq) continue;
            if (e.isMe(m.to) && QsoEngine.fromTarget(m.from, e.target)) return 0;
            if (QsoEngine.fromTarget(m.from, e.target)) n++;
        }
        return n;
    }
}
