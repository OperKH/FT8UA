package ua.ft8ua.core.web;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.*;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/**
 * Захист віддаленого доступу (на пристрої, не на сервері): PIN перевіряє сама програма, сервер його не знає.
 * Локальні запити (з цього пристрою / домашньої мережі) проходять як і раніше. Віддалені — лише:
 * віддалений доступ увімкнено; вхід PIN (обмеження спроб, блокування); сесія з токеном і терміном; керування передачею —
 * лише з окремим дозволом; паролі/ключі сервісів — ніколи; кожна дія — у журнал.
 */
public final class RemoteGate implements Http.Handler {

    /** Збереження налаштувань доступу (оболонка: файл/Prefs). */
    public interface Store {
        String get(String k);
        void put(String k, String v);
    }

    public interface Audit { void log(String line); }
    /** Новий вхід через сайт (S5): адреса й браузер — для сповіщення на станції. */
    public interface LoginListener { void onLogin(String client, String agent); }
    public volatile LoginListener onLogin;

    final Http.Handler inner;
    final Store store;
    final Audit audit;
    public long sessionMs = 4 * 3600 * 1000L;
    public int maxTries = 5;
    public long lockMs = 15 * 60 * 1000L;
    final SecureRandom rnd = new SecureRandom();
    final Map<String, long[]> sessions = new HashMap<String, long[]>(); // токен → {закінчення, останній запит}
    final Map<String, String[]> info = new HashMap<String, String[]>(); // токен → {адреса, браузер} (лише в пам'яті)
    final Map<String, int[]> fails = new HashMap<String, int[]>();
    final Map<String, Long> lockedUntil = new HashMap<String, Long>();
    long gLastFail, gNextTry;

    /** Прибрати прострочені блокування й лічильники адрес без блокування (глобальний «*» лишається). */
    void prune(long now) {
        for (Iterator<Map.Entry<String, Long>> it = lockedUntil.entrySet().iterator(); it.hasNext(); ) { Map.Entry<String, Long> e = it.next(); if (!e.getKey().equals("*") && e.getValue() < now) it.remove(); }
        for (Iterator<String> it = fails.keySet().iterator(); it.hasNext(); ) { String k = it.next(); if (!k.equals("*") && !lockedUntil.containsKey(k)) it.remove(); }
    }

    /** Ключ лічильника невдалих входів: IPv4 — адреса, IPv6 — мережа /64 (як на ретрансляторі). */
    static String net(String ip) {
        if (ip == null || ip.indexOf(':') < 0) return ip;
        String[] p = ip.replace("[", "").replace("]", "").split(":", -1);
        if (ip.contains("::")) { // розгорнути «::» до повних 8 груп
            java.util.List<String> l = new java.util.ArrayList<String>();
            String[] h = ip.replace("[", "").replace("]", "").split("::", -1);
            String[] a = h[0].isEmpty() ? new String[0] : h[0].split(":"), z = h.length > 1 && !h[1].isEmpty() ? h[1].split(":") : new String[0];
            for (String x : a) l.add(x);
            for (int i = a.length + z.length; i < 8; i++) l.add("0");
            for (String x : z) l.add(x);
            p = l.toArray(new String[0]);
        }
        if (p.length < 4) return ip;
        StringBuilder b = new StringBuilder();
        try { for (int i = 0; i < 4; i++) b.append(Integer.toHexString(Integer.parseInt(p[i].isEmpty() ? "0" : p[i], 16))).append(':'); } catch (NumberFormatException e) { return ip; }
        return b + ":/64";
    }
    volatile long lastRemoteAt = 0;
    public Clock clock = new Clock() { public long now() { return System.currentTimeMillis(); } };

    public interface Clock { long now(); }

    /** Шляхи, що керують передачею / автопілотом (лише з дозволом «передача з мережі»). */
    public final Set<String> txPaths = new HashSet<String>(Arrays.asList("/api/tx", "/api/txon", "/api/txoff", "/api/autopilot", "/api/call",
            "/api/cq", "/api/txhz", "/api/tune", "/api/freetext"));
    /** Шляхи, яких віддалено не можна ніколи (паролі, ключі, обліковки). */
    public final Set<String> neverRemote = new HashSet<String>(Arrays.asList("/api/qrz/login", "/api/qrz/key", "/api/qrz/password",
            "/api/remote/pin", "/api/remote/pair", "/api/remote/enable", "/api/remote/revoke", "/api/qrz", "/importLogData"));

    /** Команди /api/cmd?c=…, що керують передачею (2.0) — лише з дозволом «передача з мережі». */
    public final Set<String> txCmds = new HashSet<String>(Arrays.asList("tx", "cq", "call", "auto", "tune", "ptttest", "txhz", "slot", "fn", "contest")); // contest — як x.contest (Н8)
    /** Д2: ключі set, що керують передачею (автопілот, частота, слот, затримки), — теж лише з дозволом «передача з мережі». */
    public final Set<String> txKeys = new HashSet<String>(Arrays.asList("x.autopilot", "x.txhz", "x.slot", "x.txrx", "x.autotx", "x.txdelay", "x.pttdelay",
            "x.utcdelay", "x.contest", "x.contest_freq", "w.rig", "w.port", "w.ptt", "w.rts", "w.civ", "w.baud", "w.in", "w.out", "x.txband")); // Н8: годинник, частота змагань, PTT/порт; аудит 20.11: CI-V, швидкість, звук, смуга TX
    /** Команди, яких віддалено не можна ніколи. */
    public final Set<String> neverCmds = new HashSet<String>(Arrays.asList("logclear", "devhide", "remotepin", "remoteon", "remotetx", "remotelogout", "upddl", "updinstall", "crash"));

    public RemoteGate(Http.Handler inner, Store store, Audit audit) { this.inner = inner; this.store = store; this.audit = audit; }

    public boolean enabled() { return "1".equals(store.get("remote_on")); }
    public boolean txAllowed() { return "1".equals(store.get("remote_tx")); }
    public long lastRemoteAt() { return lastRemoteAt; }

    // ---------------------------------------------------------------- налаштування (лише локально)
    public void setEnabled(boolean on) { store.put("remote_on", on ? "1" : "0"); if (!on) revokeAll(); log("локально: віддалений доступ " + (on ? "увімкнено" : "вимкнено")); }
    public void setTxAllowed(boolean on) { store.put("remote_tx", on ? "1" : "0"); log("локально: передача з мережі " + (on ? "дозволена" : "заборонена")); }

    /** Задати пароль (8–64 символи; 10.11 — замість PIN). Зберігається лише PBKDF2-хеш із сіллю. */
    public boolean setPin(String pin) {
        if (pin == null || pin.length() < 8 || pin.length() > 64 || pin.trim().length() != pin.length()) return false;
        byte[] salt = new byte[16];
        rnd.nextBytes(salt);
        store.put("remote_salt", Base64.enc(salt));
        store.put("remote_pin", Base64.enc(hash(pin, salt)));
        revokeAll();
        log("локально: PIN змінено");
        return true;
    }

    public void revokeAll() { synchronized (sessions) { sessions.clear(); info.clear(); saveSess(); } }

    /** Активні сесії (S5), без токенів: {адреса, браузер, останній запит мс, закінчення мс}; новіші — першими. */
    public List<String[]> active() {
        List<String[]> l = new ArrayList<String[]>();
        long now = clock.now();
        synchronized (sessions) {
            loadSess();
            for (Map.Entry<String, long[]> e : sessions.entrySet()) {
                if (e.getValue()[0] < now) continue;
                String[] i = info.get(e.getKey());
                l.add(new String[]{i == null ? "?" : i[0], i == null ? "" : i[1], String.valueOf(e.getValue()[1]), String.valueOf(e.getValue()[0])});
            }
        }
        Collections.sort(l, new Comparator<String[]>() { public int compare(String[] a, String[] b) { return Long.valueOf(b[2]).compareTo(Long.valueOf(a[2])); } });
        return l;
    }

    /** Сесії зберігаються у налаштуваннях: перезапуск/оновлення програми не викидає з сайту. */
    boolean sessLoaded = false;
    void loadSess() {
        if (sessLoaded) return;
        sessLoaded = true;
        String v = store.get("remote_sess");
        if (v == null || v.isEmpty()) return;
        long now = clock.now();
        for (String p : v.split(";")) {
            int i = p.indexOf(':');
            if (i <= 0) continue;
            try { long exp = Long.parseLong(p.substring(i + 1)); if (exp > now) sessions.put(p.substring(0, i), new long[]{exp, now}); } catch (Exception ignored) { } // зіпсований запис сесії — пропустити (вхід заново)
        }
    }
    void saveSess() {
        StringBuilder b = new StringBuilder();
        for (Map.Entry<String, long[]> e : sessions.entrySet()) { if (b.length() > 0) b.append(';'); b.append(e.getKey()).append(':').append(e.getValue()[0]); }
        store.put("remote_sess", b.toString());
    }

    static byte[] hash(String pin, byte[] salt) {
        try {
            PBEKeySpec spec = new PBEKeySpec(pin.toCharArray(), salt, 120000, 256);
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1").generateSecret(spec).getEncoded();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    static boolean eq(byte[] a, byte[] b) {
        if (a == null || b == null || a.length != b.length) return false;
        int r = 0;
        for (int i = 0; i < a.length; i++) r |= a[i] ^ b[i];
        return r == 0;
    }

    void log(String s) { if (audit != null) audit.log(s); }

    /** Коротко про браузер: «Chrome · Android», «Firefox · Windows» … */
    static String agent(Http.Request r) {
        String u = r.header("User-Agent");
        if (u == null) return "";
        String b = u.contains("Edg/") ? "Edge" : u.contains("Firefox/") ? "Firefox" : u.contains("Chrome/") ? "Chrome" : u.contains("Safari/") ? "Safari" : "браузер";
        String o = u.contains("Android") ? "Android" : u.contains("iPhone") || u.contains("iPad") ? "iOS" : u.contains("Windows") ? "Windows" : u.contains("Mac OS") ? "macOS" : u.contains("Linux") ? "Linux" : "";
        return o.isEmpty() ? b : b + " · " + o;
    }

    String token(Http.Request r) {
        String a = r.header("Authorization");
        if (a != null && a.startsWith("Bearer ")) return a.substring(7).trim();
        String c = r.header("Cookie");
        if (c != null) for (String p : c.split(";")) { p = p.trim(); if (p.startsWith("ft8ua_s=")) return p.substring(8); }
        return null;
    }

    boolean validSession(String t) {
        if (t == null) return false;
        synchronized (sessions) {
            loadSess();
            long[] s = sessions.get(t);
            if (s == null) return false;
            long now = clock.now();
            if (now > s[0]) { sessions.remove(t); saveSess(); return false; }
            s[1] = now;
            return true;
        }
    }

    /** synchronized (аудит 20.11): лічильники невдач змінюються з кількох потоків тунелю — без втрат; заодно вхід по одному (повільніший перебір). */
    synchronized Http.Response login(Http.Request r) {
        if (fails.size() > 1000 || lockedUntil.size() > 1000) prune(clock.now()); // пам'ять не росте від перебору адрес
        String who = net(r.client == null ? "?" : r.client); // аудит 20.11: IPv6 — уся мережа /64 (інакше перебір з однієї мережі обходить ліміт)
        long now = clock.now();
        Long lu = lockedUntil.get(who);
        Long gl = lockedUntil.get("*");
        if (lu != null && now < lu) { log("віддалено: вхід заблоковано (" + who + ")"); return Http.Response.text(429, "locked"); }
        if (gl != null && now < gl) { // аудит 20.11: глобальне блокування не відмовляє всім — пароль перевіряється, але не частіше разу на 5 с на станцію
            if (now < gNextTry) { log("віддалено: вхід — зачекайте (" + who + ")"); return Http.Response.text(429, "locked"); }
            gNextTry = now + 5000L;
        }
        String salt = store.get("remote_salt"), ph = store.get("remote_pin");
        String pin = new String(r.body, StandardCharsets.UTF_8);
        if (pin.startsWith("pin=")) { try { pin = java.net.URLDecoder.decode(pin.substring(4), "UTF-8"); } catch (Exception e) { pin = ""; } }
        boolean ok = salt != null && ph != null && pin.length() >= 4 && pin.length() <= 64 && eq(hash(pin, Base64.dec(salt)), Base64.dec(ph));
        if (!ok) {
            int[] f = fails.get(who);
            if (f == null) { f = new int[1]; fails.put(who, f); }
            f[0]++;
            int[] g = fails.get("*");
            if (g == null) { g = new int[1]; fails.put("*", g); }
            if (now - gLastFail > lockMs) g[0] = 0; // Д1: лічильник згасає — 15 хв без невдалих спроб
            gLastFail = now;
            g[0]++;
            if (f[0] >= maxTries) { lockedUntil.put(who, now + lockMs); f[0] = 0; }
            int over = g[0] - maxTries * 4;
            if (over >= 0) lockedUntil.put("*", now + Math.min(60000L, 2000L << Math.min(over, 5))); // перебір з різних адрес — наростаюча затримка до 1 хв, а не 15 хв без входу для власника
            log("віддалено: невдалий вхід (" + who + ")");
            return Http.Response.text(401, "bad pin");
        }
        fails.remove(who);
        byte[] t = new byte[24];
        rnd.nextBytes(t);
        String tok = Base64.enc(t).replace('+', '-').replace('/', '_').replace("=", "");
        synchronized (sessions) { loadSess(); for (Iterator<Map.Entry<String, long[]>> it = sessions.entrySet().iterator(); it.hasNext(); ) if (it.next().getValue()[0] < now) it.remove(); sessions.put(tok, new long[]{now + sessionMs, now}); info.put(tok, new String[]{who, agent(r)}); saveSess(); }
        log("віддалено: вхід (" + who + ")");
        LoginListener ll = onLogin;
        if (ll != null) try { ll.onLogin(who, agent(r)); } catch (Throwable e) { ua.ft8ua.core.Report.err("сповіщення про вхід через сайт", e); }
        Http.Response resp = Http.Response.json("{\"token\":\"" + tok + "\",\"tx\":" + txAllowed() + "}");
        resp.headers.put("Set-Cookie", "ft8ua_s=" + tok + "; Path=/; HttpOnly; Secure; SameSite=Strict");
        return resp;
    }

    @Override
    public Http.Response handle(Http.Request r) {
        if (!r.remote) return inner.handle(r); // локально — як раніше
        if (!enabled()) return Http.Response.text(503, "remote off");
        if (r.path.equals("/api/remote/login") && r.method.equals("POST")) return login(r);
        if (neverRemote.contains(r.path) || r.path.contains("importLogData")) { log("віддалено: заборонено " + r.path); return Http.Response.text(403, "not remotely"); } // Д3: імпорт — за входженням, як у WebApi
        if (!validSession(token(r))) {
            if (r.method.equals("GET") && !r.path.startsWith("/api/") && (r.path.equals("/") || r.path.endsWith(".html"))) {
                Http.Response h = Http.Response.text(401, "<!doctype html><meta charset=utf-8><script>location.replace('/?e=session')</script><a href='/?e=session'>Вхід</a>");
                h.type = "text/html; charset=utf-8";
                return h;
            }
            return Http.Response.text(401, "login");
        }
        lastRemoteAt = clock.now(); // К3: лише сеанс із входом (обрив зв'язку зупиняє передачу — не через анонімний запит)
        if (r.path.equals("/api/remote/logout")) { synchronized (sessions) { loadSess(); sessions.remove(token(r)); saveSess(); } log("віддалено: вихід"); return Http.Response.text(200, "ok"); }
        String cmd = r.path.equals("/api/cmd") ? r.param("c", "") : "";
        String key = cmd.equals("set") ? r.param("k", "") : "";
        if (neverCmds.contains(cmd) || key.startsWith("x.remote") || key.startsWith("p.remote") || key.equals("x.lan") || key.equals("p.lan")) { log("віддалено: заборонено " + cmd + " " + key); return Http.Response.text(403, "not remotely"); }
        boolean tx = txPaths.contains(r.path) || txCmds.contains(cmd) || txKeys.contains(key);
        if (tx && !txAllowed()) { log("віддалено: відмова керування передачею " + r.path); return Http.Response.text(403, "tx not allowed remotely"); }
        if (tx || !r.method.equals("GET")) log("віддалено: " + r.method + " " + r.path + (r.query.isEmpty() ? "" : "?" + r.query));
        return inner.handle(r);
    }
}
