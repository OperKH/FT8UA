package ua.ft8ua.core;

import ua.ft8ua.core.web.RelayClient;
import ua.ft8ua.core.web.RemoteGate;

import java.security.SecureRandom;

/**
 * Віддалений доступ через ft8ua.uaro.org.ua: програма сама тримає з'єднання з ретранслятором UARO,
 * людина на сайті вводить позивний і PIN. PIN перевіряє RemoteGate (тут), сервер його не знає.
 * Вмикання, PIN і дозвіл передачі — лише на самому пристрої. Втрата зв'язку після віддаленої роботи — стоп передачі й автопілота.
 */
final class Remote {
    static final String URL = "wss://ft8ua.uaro.org.ua/relay";
    final App app;
    final RemoteGate gate;
    RelayClient client;
    String clientCall = "", clientUrl = "";
    volatile boolean connected;
    volatile String info = "";

    Remote(App app) {
        this.app = app;
        gate = new RemoteGate(app, new RemoteGate.Store() {
            public String get(String k) { return app.store.setting(k); }
            public void put(String k, String v) { app.set(k, v); }
        }, new RemoteGate.Audit() { public void log(String line) { Report.ev(line); } });
        gate.txCmds.addAll(Commands.with(Commands.TX)); // права команд — з таблиці Commands (до типових сайту — лише суворіше)
        gate.neverCmds.addAll(Commands.with(Commands.NEVER | Commands.HERE));
        gate.onLogin = new RemoteGate.LoginListener() { // S5: сповіщення на станції про кожен новий вхід
            public void onLogin(String client, String agent) { app.note("Новий вхід через сайт: " + (agent.isEmpty() ? "браузер" : agent) + ", " + client + ". Не ви? Опції → Віддалений доступ → «Вийти всюди» і змініть пароль"); }
        };
    }

    boolean pinSet() { String p = app.store.setting("remote_pin"); return p != null && !p.isEmpty(); }
    /** 19.11 (автор): обрив коротший — автопілот продовжує сам; довший — лишається вимкненим (К3). */
    static final long RESUME_MS = 120000;
    long lostAt; boolean lostAuto, lostAct;

    /** Зв'язок із сайтом втрачено під час віддаленої сесії: передачу й автопілот — стоп (К3), стан — запам'ятати. */
    synchronized void lost(long now) {
        lostAt = now; lostAuto = app.qso.autopilot; lostAct = app.qso.activated();
        app.stopAll(); // К3: як команда stop — інакше activated лишається і наступний слот знову передає
        app.note("Зв'язок із сервером UARO втрачено — передачу й автопілот зупинено" + (lostAuto ? "; якщо зв'язок повернеться за 2 хв — автопілот продовжить" : ""));
    }

    /** Зв'язок повернувся: якщо за RESUME_MS і до обриву працював автопілот — продовжити (CQ або той самий QSO). */
    synchronized boolean back(long now) {
        boolean go = lostAt > 0 && lostAuto && now - lostAt <= RESUME_MS && !app.qso.autopilot && !app.qso.txBlocked();
        lostAt = 0;
        if (!go) return false;
        app.qso.autopilot = true;
        app.set("autopilot", "1");
        if (app.qso.target() == null) app.qso.cq(app.cycle.seqNow());
        if (!app.qso.activated()) app.qso.setActivated(true);
        app.note("Зв'язок із сервером UARO відновлено — автопілот продовжує");
        Report.ev("Віддалений доступ: автопілот відновлено після короткого обриву");
        return true;
    }

    String url() { return app.setting("remote_url", URL).trim(); }

    String id() {
        String v = app.store.setting("remote_dev");
        if (v == null || v.length() < 16) { v = rnd(16); app.set("remote_dev", v); }
        return v;
    }
    String token() {
        String v = app.store.setting("remote_token");
        if (v == null || v.length() < 24) { v = rnd(32); app.set("remote_token", v); }
        return v;
    }
    static String rnd(int bytes) {
        byte[] b = new byte[bytes];
        new SecureRandom().nextBytes(b);
        StringBuilder s = new StringBuilder();
        String a = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_";
        for (byte x : b) s.append(a.charAt((x & 0xFF) % 64));
        return s.toString();
    }

    /** Увімкнути / вимкнути з'єднання відповідно до налаштувань (викликається при зміні опцій і позивного). */
    synchronized void apply() {
        String call = app.dev.meCall() == null ? "" : app.dev.meCall().trim();
        boolean want = gate.enabled() && pinSet() && call.length() >= 3; // 10.11 (автор): тестовий ефір — і з веба (передача в ньому все одно вимкнена)
        if (client != null && (!want || !call.equals(clientCall) || !url().equals(clientUrl))) { client.stop(); client = null; connected = false; }
        if (want && client == null) {
            clientCall = call;
            clientUrl = url();
            client = new RelayClient(clientUrl, id(), token(), call, App.VERSION, gate, new RelayClient.Listener() {
                public void onState(boolean c, String i) {
                    boolean was = connected;
                    connected = c;
                    info = c ? "" : i;
                    if (c != was) Report.ev("Віддалений доступ: " + (c ? "на зв'язку з ft8ua.uaro.org.ua" : "немає зв'язку (" + i + ")"));
                    if (c && !was) back(System.currentTimeMillis());
                }
                public void onRemoteLost() { lost(System.currentTimeMillis()); }
            });
            client.kind = app.deviceKind;
            client.start();
        }
        if (!want) info = !gate.enabled() ? "" : !pinSet() ? "Спершу задайте пароль" : call.length() < 3 ? "Спершу вкажіть позивний" : "";
    }

    /** Стан для Опцій — коротко, без технічних причин (причина — у журналі подій звіту). */
    String status() {
        if (!gate.enabled()) return "Вимкнено";
        if (client == null) return info.isEmpty() ? "Не підключено" : info;
        if (connected) return "На зв'язку";
        long n = (client.nextTryAt - System.currentTimeMillis() + 999) / 1000;
        return n > 0 ? "Підключаюсь… (спроба через " + n + " с)" : "Підключаюсь…";
    }

    /** Сайт для опису: «ft8ua.uaro.org.ua». */
    String siteHost() {
        try { String h = java.net.URI.create(url()).getHost(); return h == null ? "" : h; } catch (Exception e) { return ""; }
    }

    /**
     * Пряма адреса цього пристрою на сайті (?call=…&dev=…). За самим позивним сайт пускає на основний пристрій позивного;
     * другий пристрій (телефон поруч із ПК, перевстановлена програма) — за цією адресою. "" — доступ вимкнено.
     */
    String directUrl() {
        String u = Report.uploadUrl(url()), call = app.dev.meCall() == null ? "" : app.dev.meCall().trim();
        if (!gate.enabled() || u.isEmpty() || call.length() < 3) return "";
        try { call = java.net.URLEncoder.encode(call, "UTF-8"); } catch (java.io.UnsupportedEncodingException e) { return ""; } // UTF-8 є завжди
        return u.substring(0, u.length() - 6) + "?call=" + call + "&dev=" + id();
    }

    /** Адреса в локальній мережі (Wi‑Fi): http://192.168.x.x:порт/ або "" — не знайдено. */
    String lanUrl() {
        try {
            String best = null;
            for (java.net.NetworkInterface ni : java.util.Collections.list(java.net.NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback() || ni.isVirtual()) continue;
                String nm = ni.getName().toLowerCase(java.util.Locale.ROOT);
                if (nm.startsWith("rmnet") || nm.startsWith("ccmni") || nm.startsWith("tun") || nm.startsWith("docker") || nm.startsWith("veth")) continue;
                for (java.net.InetAddress a : java.util.Collections.list(ni.getInetAddresses())) {
                    if (!(a instanceof java.net.Inet4Address) || !a.isSiteLocalAddress()) continue;
                    if (best == null || nm.startsWith("wlan") || nm.startsWith("ap")) best = a.getHostAddress();
                }
            }
            return best == null || app.localPort <= 0 ? "" : "http://" + best + ":" + app.localPort + "/";
        } catch (Throwable e) { return ""; }
    }

    String setPin(String pin) {
        if (!gate.setPin(pin)) return "!Пароль — від 8 до 64 символів, без пробілів на початку й у кінці";
        apply();
        return "Пароль збережено. Старі входи з мережі скасовано";
    }
}
