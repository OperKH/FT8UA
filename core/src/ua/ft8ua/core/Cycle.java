package ua.ft8ua.core;

/**
 * Таймер циклів: слоти FT8 15 с / FT4 7,5 с за UTC з поправкою годинника (інтернет, GPS, «за ефіром»).
 * Слот: 0 — парний, 1 — непарний (як 1.0). Без потоків — лише розрахунки; оболонка викликає з власного таймера.
 */
public final class Cycle {

    public interface Clock { long wallMs(); }

    public static final Clock SYSTEM = new Clock() { public long wallMs() { return System.currentTimeMillis(); } };

    private final Clock clock;
    /** Поправка годинника, мс (додається до системного часу). */
    public volatile long offsetMs = 0;
    private volatile boolean ft4 = false;

    public Cycle(Clock clock) { this.clock = clock == null ? SYSTEM : clock; }

    public void setFt4(boolean on) { ft4 = on; }
    public boolean ft4() { return ft4; }
    public long slotMs() { return ft4 ? 7500 : 15000; }

    /** Точний UTC з поправкою. */
    public long now() { return clock.wallMs() + offsetMs; }

    public long slotIndex(long t) { return Math.floorDiv(t, slotMs()); }
    public int seq(long t) { return (int) Math.floorMod(slotIndex(t), 2L); }
    public int seqNow() { return seq(now()); }
    public long startOf(long t) { return slotIndex(t) * slotMs(); }
    public long inSlot(long t) { return t - startOf(t); }
    /** Початок найближчого слоту з парністю seq (не раніше за t). */
    public long nextStart(long t, int seq) {
        long s = startOf(t);
        if (s < t) s += slotMs();
        if (seq(s) != seq) s += slotMs();
        return s;
    }

    /** «Передати зараз» (зміна цілі посеред слоту): лише в перші 2,5 с свого слоту (як 1.0). */
    public boolean lateStartAllowed(long t, int mySeq) { return seq(t) == mySeq && inSlot(t) < 2500; }

    /** Слот, до якого належать щойно розшифровані повідомлення (розшифровка закінчується вже в наступному слоті). */
    public int seqOfDecodedAt(long decodeDoneAt) { return seq(decodeDoneAt - slotMs() / 2); }
}
