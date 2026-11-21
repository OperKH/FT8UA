package ua.ft8ua.relay;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Реєстр станцій ретранслятора без реєстрації на сайті: перше підключення пристрою закріплює його токен
 * (зберігається лише SHA-256), далі приймається тільки він. Файл: «device_id хеш позивний|- час_мс» по рядку.
 * Позивний належить пристрою, що першим його заявив (порядок у файлі = порядок заявки позивного): лише йому
 * вхід за позивним передає пароль. Інші пристрої з тим самим позивним — лише за прямою адресою (?dev=…).
 * Перевстановлена програма (новий id) стає власником, коли старий запис зникне: 90 днів без зв'язку.
 */
public final class Registry implements RelayServer.DeviceAuth {
    static final long H = 3600000L, DAY = 24 * H;
    final File file;
    final Map<String, String> map = new LinkedHashMap<String, String>();
    final Map<String, String> calls = new LinkedHashMap<String, String>();
    final Map<String, Long> seen = new LinkedHashMap<String, Long>(); // останній зв'язок, мс
    public int max = 100000;
    /** Без зв'язку довше — запис зникає (і позивний звільняється); без позивного (не станція) — за добу. */
    public long idleMs = 90 * DAY, unusedMs = DAY;
    public RateLimit.Clock clock = new RateLimit.Clock() { public long now() { return System.currentTimeMillis(); } };
    long lastPurge, lastSave;
    boolean dirty;

    public Registry(File f) {
        file = f;
        long now = clock.now();
        lastPurge = now;
        try {
            if (f.exists()) for (String l : new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8).split("\n")) {
                String[] p = l.trim().split(" ");
                if (p.length < 2) continue;
                map.put(p[0], p[1]);
                if (p.length >= 3 && !p[2].equals("-")) calls.put(p[0], p[2]);
                long t = now; // старий формат без часу — від запуску
                if (p.length >= 4) try { t = Math.min(now, Long.parseLong(p[3])); } catch (NumberFormatException ignored) { } // зіпсоване — від запуску
                seen.put(p[0], t);
            }
        } catch (Exception e) { System.err.println("реєстр: " + e); }
    }

    public synchronized int size() { return map.size(); }

    /**
     * Позивний станції (з її привітання). Зміна позивного ставить запис у кінець: власник позивного — той, хто першим
     * заявив саме його, а не давно зареєстрований пристрій, що згодом назвався чужим позивним.
     */
    public synchronized void setCall(String id, String baseCall) {
        if (!map.containsKey(id) || baseCall == null || !baseCall.matches("[A-Z0-9]{3,12}") || baseCall.equals(calls.get(id))) return;
        String h = map.remove(id);
        calls.remove(id);
        seen.remove(id);
        map.put(id, h);
        calls.put(id, baseCall);
        seen.put(id, clock.now());
        save();
    }

    /** Власник позивного (основа, напр. UT3UTX): пристрій, що першим його заявив; null — немає. */
    public synchronized String owner(String baseCall) {
        if (baseCall == null || baseCall.isEmpty()) return null;
        for (String k : map.keySet()) if (baseCall.equals(calls.get(k))) return k;
        return null;
    }

    /** Місце пристрою в реєстрі (давніший — менше); немає — Integer.MAX_VALUE. */
    public synchronized int order(String id) {
        int i = 0;
        for (String k : map.keySet()) { if (k.equals(id)) return i; i++; }
        return Integer.MAX_VALUE;
    }

    public synchronized String call(String id) { return calls.get(id); }

    public synchronized boolean has(String id) { return id != null && map.containsKey(id); }

    /** Станція на зв'язку (пінг): час — у пам'яті, на диск — не частіше ніж раз на годину. */
    public synchronized void touch(String id) {
        if (!map.containsKey(id)) return;
        long now = clock.now();
        seen.put(id, now);
        dirty = true;
        if (now - lastPurge > H) purge(now);
        if (dirty && now - lastSave > H) save();
    }

    /** Лише вже зареєстрована станція з правильним токеном (нових не реєструє) — для прийому звітів. */
    public synchronized boolean known(String id, String token) {
        if (id == null || token == null || token.length() < 16) return false;
        String have = map.get(id);
        return have != null && MessageDigest.isEqual(have.getBytes(StandardCharsets.US_ASCII), sha(token).getBytes(StandardCharsets.US_ASCII));
    }

    public synchronized boolean ok(String id, String token) {
        if (id == null || !id.matches("[A-Za-z0-9_-]{8,64}") || token == null || token.length() < 16) return false;
        String h = sha(token), have = map.get(id);
        if (have != null) {
            boolean ok = MessageDigest.isEqual(have.getBytes(StandardCharsets.US_ASCII), h.getBytes(StandardCharsets.US_ASCII));
            if (ok) touch(id);
            return ok;
        }
        long now = clock.now();
        if (now - lastPurge > H || map.size() >= max) purge(now);
        if (map.size() >= max && !evictOldest(now)) return false;
        map.put(id, h);
        seen.put(id, now);
        save();
        return true;
    }

    /** Прибрати давно мовчазні записи й записи без позивного, старші за добу: межа max не заповнюється назавжди. */
    void purge(long now) {
        lastPurge = now;
        boolean any = false;
        for (Iterator<Map.Entry<String, String>> it = map.entrySet().iterator(); it.hasNext(); ) {
            String id = it.next().getKey();
            Long t = seen.get(id);
            long idle = now - (t == null ? now : t);
            if (idle > idleMs || (!calls.containsKey(id) && idle > unusedMs)) { it.remove(); calls.remove(id); seen.remove(id); any = true; }
        }
        if (any) save();
    }

    /** Реєстр повний: звільнити місце від найдовше мовчазного запису, якщо він мовчить понад 7 днів (живі станції не витісняються). */
    boolean evictOldest(long now) {
        String old = null;
        long ot = Long.MAX_VALUE;
        for (Map.Entry<String, Long> e : seen.entrySet()) if (e.getValue() < ot) { ot = e.getValue(); old = e.getKey(); }
        if (old == null || now - ot < 7 * DAY) return false;
        map.remove(old); calls.remove(old); seen.remove(old);
        return true;
    }

    void save() {
        try {
            File dir = file.getAbsoluteFile().getParentFile(); // відносний шлях без теки — не NPE (реєстр не губиться після перезапуску)
            if (dir != null) dir.mkdirs();
            StringBuilder b = new StringBuilder();
            for (Map.Entry<String, String> e : map.entrySet()) {
                String c = calls.get(e.getKey());
                Long t = seen.get(e.getKey());
                b.append(e.getKey()).append(' ').append(e.getValue()).append(' ').append(c == null || c.isEmpty() ? "-" : c)
                 .append(' ').append(t == null ? clock.now() : t).append('\n');
            }
            File t = new File(file.getAbsolutePath() + ".tmp");
            Files.write(t.toPath(), b.toString().getBytes(StandardCharsets.UTF_8));
            Files.move(t.toPath(), file.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            lastSave = clock.now();
            dirty = false;
        } catch (Exception e) { System.err.println("реєстр: " + e); }
    }

    static String sha(String s) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));
            StringBuilder b = new StringBuilder();
            for (byte x : d) b.append(String.format("%02x", x & 0xFF));
            return b.toString();
        } catch (Exception e) { throw new RuntimeException(e); }
    }
}
