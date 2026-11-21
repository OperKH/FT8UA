package ua.ft8ua.relay;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/** S6: обмеження частоти запитів — «відро з жетонами» на ключ (IP, станція): у середньому perSec, сплеск до burst. */
public final class RateLimit {
    public interface Clock { long now(); }

    final double perSec, burst;
    final Map<String, double[]> b = new HashMap<String, double[]>(); // ключ → {жетони, час мс}
    public Clock clock = new Clock() { public long now() { return System.currentTimeMillis(); } };
    long lastSweep;

    public RateLimit(double perSec, double burst) { this.perSec = perSec; this.burst = burst; }

    /** true — можна; false — забагато (відповісти 429). */
    public synchronized boolean take(String key) {
        long now = clock.now();
        if (now - lastSweep > 60000) sweep(now);
        double[] x = b.get(key);
        if (x == null) { x = new double[]{burst, now}; b.put(key, x); }
        x[0] = Math.min(burst, x[0] + (now - x[1]) * perSec / 1000.0);
        x[1] = now;
        if (x[0] < 1) return false;
        x[0] -= 1;
        return true;
    }

    /** Повні відра давно без запитів — прибрати (пам'ять не росте від перебору адрес). */
    void sweep(long now) {
        lastSweep = now;
        for (Iterator<Map.Entry<String, double[]>> it = b.entrySet().iterator(); it.hasNext(); ) {
            double[] x = it.next().getValue();
            if (x[0] + (now - x[1]) * perSec / 1000.0 >= burst) it.remove();
        }
    }

    public synchronized int size() { return b.size(); }
}
