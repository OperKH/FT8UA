package ua.ft8ua.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Фонові потоки ядра (код 10/10, K4): одна фабрика — іменовані («ft8ua-…»), daemon, у реєстрі.
 * {@link #stopAll} (з App.close) перериває всі живі й чекає їх завершення: після виходу з програми потоків ядра не лишається.
 * Цикли фонових задач мають виходити на InterruptedException. Декодер (власний пул) і сервери web/ (свій stop) — поза реєстром.
 */
public final class Bg {
    private Bg() { }

    private static final Map<Thread, Boolean> LIVE = Collections.synchronizedMap(new WeakHashMap<Thread, Boolean>());

    /** Створити й запустити фоновий потік. */
    public static Thread start(Runnable r, String name) {
        Thread t = new Thread(r, name == null ? "ft8ua-bg" : name.startsWith("ft8ua") ? name : "ft8ua-" + (name.startsWith("ua-") ? name.substring(3) : name));
        t.setDaemon(true);
        LIVE.put(t, Boolean.TRUE);
        t.start();
        return t;
    }

    public static Thread start(Runnable r) { return start(r, null); }

    /** Живі потоки з реєстру. */
    public static List<Thread> alive() {
        List<Thread> out = new ArrayList<Thread>();
        synchronized (LIVE) { for (Thread t : LIVE.keySet()) if (t != null && t.isAlive()) out.add(t); }
        return out;
    }

    /** Перервати всі й чекати до waitMs разом; повертає ті, що ще живі (крім поточного потоку). */
    public static List<Thread> stopAll(long waitMs) {
        Thread me = Thread.currentThread();
        List<Thread> l = alive();
        for (Thread t : l) if (t != me) t.interrupt();
        long end = System.currentTimeMillis() + Math.max(0, waitMs);
        for (Thread t : l) {
            if (t == me) continue;
            long left = end - System.currentTimeMillis();
            if (left <= 0) break;
            try { t.join(left); } catch (InterruptedException e) { Thread.currentThread().interrupt(); break; }
        }
        List<Thread> rest = alive();
        rest.remove(me);
        return rest;
    }
}
