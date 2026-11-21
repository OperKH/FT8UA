package ua.ft8ua.core;

import ua.ft8ua.core.web.Http;
import ua.ft8ua.desk.JdbcDb;
import ua.ft8ua.relay.Registry;
import ua.ft8ua.relay.RelayServer;
import ua.ft8ua.relay.Updates;

import java.io.File;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/** П. 20 — автооновлення через сайт: опис версії, порівняння, SHA-256, зламаний файл, старіша/однакова версія, сервер недоступний, лише на пристрої. */
public class UpdateTest {
    static int fails = 0, n = 0;
    static void check(String w, boolean ok) { n++; if (!ok) fails++; System.out.println((ok ? "  ✓ " : "  ✗ ") + w); }

    static final class P implements App.Platform, App.Dirs, App.Install {
        final File root; File installed; int calls;
        P(File root) { this.root = root; }
        public Station.AudioOut audioOut() { return new Station.AudioOut() { public int rate() { return 48000; } public void play(float[] w) { } public void stop() { } }; }
        public Station.Ptt ptt() { return on -> { }; }
        public boolean setDial(long hz) { return true; }
        public byte[] asset(String nm) { return null; }
        public File cacheDir() { return new File(root, "cache"); }
        public File dataDir() { return root; }
        public String install(File f) { installed = f; calls++; return "Відкрито встановлення"; }
    }

    static int code(int port, String method, String path) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL("http://127.0.0.1:" + port + path).openConnection();
        c.setRequestMethod(method);
        return c.getResponseCode();
    }

    static String cmd(App app, String c, boolean remote, String client) {
        Http.Request r = new Http.Request("POST", "/api/cmd?c=" + c + "&go=1");
        r.remote = remote; r.client = client;
        return Commands.cmd(app, r);
    }

    public static void main(String[] a) throws Exception {
        String sha = "ab".repeat(32);
        String ok = "FT8UA-UPDATE 1\nversion=2.0.0-test99\ncode=299\ndate=2026-11-14\nandroid.file=FT8UA-2.0.0-test99.apk\nandroid.sha256=" + sha + "\nandroid.size=1000\n\n# Що нового\n- правка\n";
        Updater.Info i = Updater.parse(ok, "android");
        check("опис розібрано: версія, код, файл, SHA, примітки", i != null && i.code == 299 && i.file.equals("FT8UA-2.0.0-test99.apk") && i.sha.equals(sha) && i.notes.contains("правка"));
        check("для ПК у цьому описі файлу немає — не пропонуємо", Updater.parse(ok, "desk") == null);
        check("чужий формат — відхилено", Updater.parse(ok.replace("FT8UA-UPDATE 1", "<html>"), "android") == null);
        check("SHA не 64 hex — відхилено", Updater.parse(ok.replace(sha, "1234"), "android") == null);
        check("назва з шляхом (../) — відхилено", Updater.parse(ok.replace("android.file=FT8UA-2.0.0-test99.apk", "android.file=../x.apk"), "android") == null);
        String w = ok.replace("android.", "win.").replace(".apk\n", "-setup.exe\n");
        Updater.Info wi = Updater.parse(w, "win");
        check("Windows (Program Files): setup.exe — розібрано", wi != null && wi.file.equals("FT8UA-2.0.0-test99-setup.exe"));
        check("Windows: jar або exe не установника — відхилено", Updater.parse(w.replace("-setup.exe\n", ".jar\n"), "win") == null && Updater.parse(w.replace("-setup.exe\n", ".exe\n"), "win") == null);
        check("опис з установником — для ПК (jar) і Android нічого", Updater.parse(w, "desk") == null && Updater.parse(w, "android") == null);
        check("APK для ПК / не те розширення — відхилено", Updater.parse(ok.replace(".apk\n", ".exe\n"), "android") == null);
        Updater.Info old = Updater.parse(ok.replace("code=299", "code=" + (Version.CODE - 1)), "android");
        Updater.Info same = Updater.parse(ok.replace("code=299", "code=" + Version.CODE), "android");
        check("старіша версія — не нова", !Updater.newer(old, Version.CODE));
        check("однакова версія — не нова", !Updater.newer(same, Version.CODE));
        check("більший код — нова", Updater.newer(i, Version.CODE));
        check("типова адреса — лише https://ft8ua.uaro.org.ua", Updater.BASE.startsWith("https://ft8ua.uaro.org.ua/") && Updater.allowed(Updater.BASE + "latest.txt") && !Updater.allowed("https://evil.example/update/latest.txt") && !Updater.allowed("http://ft8ua.uaro.org.ua/update/latest.txt"));
        Updater.testBase = "http://evil.example/update/";
        check("тестова адреса не на 127.0.0.1 — заборонено", !Updater.allowed("http://evil.example/update/latest.txt"));

        // справжній ретранслятор + програма
        File tmp = Files.createTempDirectory("upd").toFile();
        File upd = new File(tmp, "relay/update");
        RelayServer s = new RelayServer(0, new Registry(new File(tmp, "d.txt")));
        s.updates = new Updates(upd);
        s.start();
        int port = s.port();
        Updater.testBase = "http://127.0.0.1:" + port + "/update/";
        P pf = new P(new File(tmp, "app"));
        pf.root.mkdirs();
        App app = new App(new JdbcDb(new File(tmp, "a.db").getPath()), pf, System::currentTimeMillis);
        app.set("my.call", "UT3UTX"); app.loadSettings();
        Updater u = app.updater;

        String m = u.check();
        check("нічого не опубліковано — «ще немає» (" + m + ")", "none".equals(u.state) && m.contains("немає"));

        File apk = new File(tmp, "built.apk");
        byte[] body = new byte[300000];
        new java.util.Random(7).nextBytes(body);
        Files.write(apk.toPath(), body);
        File notes = new File(tmp, "n.md");
        Files.write(notes.toPath(), "# FT8UA — що нового\n- автооновлення\n".getBytes(StandardCharsets.UTF_8));
        Updates.publish(upd, "2.0.0-test99", Version.CODE + 1, apk, null, notes);
        check("ретранслятор: файл не з опису — 404", code(port, "GET", "/update/files/built.apk") == 404 && code(port, "GET", "/update/files/latest.txt") == 404);
        check("ретранслятор: лише читання (POST — 405)", code(port, "POST", "/update/latest.txt") == 405);

        m = u.check();
        check("нова версія знайдена (" + m + ")", "avail".equals(u.state) && u.info != null && u.info.version.equals("2.0.0-test99") && u.info.notes.contains("автооновлення"));
        check("сповіщення про нову версію", app.noteText != null && app.noteText.contains("2.0.0-test99"));
        check("встановити до завантаження — відмова", u.install().startsWith("!") && pf.calls == 0);
        check("через сайт завантажити не можна", cmd(app, "upddl", true, "s1").contains("\"ok\":false"));
        check("з іншого комп'ютера в мережі — теж ні", cmd(app, "upddl", false, "192.168.1.5").contains("\"ok\":false"));
        m = u.download();
        check("завантажено й SHA-256 збігся (" + m + ")", "ready".equals(u.state) && u.file != null && Updater.sha256(u.file).equals(Updater.sha256(apk)));
        app.qso.autopilot = true;
        check("під час автопілота/QSO — не встановлювати", u.install().startsWith("!") && pf.calls == 0);
        app.qso.autopilot = false;
        check("через сайт встановити не можна", cmd(app, "updinstall", true, "s1").contains("\"ok\":false") && pf.calls == 0);
        String r = cmd(app, "updinstall", false, "127.0.0.1");
        check("на пристрої: встановлення відкрито перевіреним файлом (" + r + ")", r.contains("\"ok\":true") && pf.calls == 1 && pf.installed.equals(u.file));
        String opts = new String(WebApi.handle(app, new Http.Request("GET", "/api/opts")).bytes(), StandardCharsets.UTF_8);
        check("Опції: розділ «Оновлення» з кнопкою «Встановити»", opts.contains("\"Оновлення\"") && opts.contains("updinstall"));

        // файл підмінено після перевірки — install видаляє
        File got = u.file;
        Files.write(got.toPath(), new byte[]{1, 2, 3});
        check("файл змінено після перевірки — відмова й видалення", u.install().startsWith("!") && !got.exists() && pf.calls == 1);

        // зламаний SHA в описі
        File lt = new File(upd, "latest.txt");
        String good = new String(Files.readAllBytes(lt.toPath()), StandardCharsets.UTF_8);
        String bad = good.replaceAll("android\\.sha256=[0-9a-f]{64}", "android.sha256=" + "0".repeat(64));
        Files.write(lt.toPath(), bad.getBytes(StandardCharsets.UTF_8));
        u.check();
        m = u.download();
        File[] left = new File(pf.root, "update").listFiles();
        check("зламаний SHA-256 — файл видалено, не пропонується (" + m + ")", m.startsWith("!") && "err".equals(u.state) && u.file == null && (left == null || left.length == 0));
        check("після зламаного SHA встановлення неможливе", u.install().startsWith("!") && pf.calls == 1);

        // файл на сервері пошкоджено (той самий розмір)
        Files.write(lt.toPath(), good.getBytes(StandardCharsets.UTF_8));
        byte[] bent = body.clone(); bent[1000] ^= 1;
        Files.write(new File(upd, "FT8UA-2.0.0-test99.apk").toPath(), bent);
        u.check();
        m = u.download();
        left = new File(pf.root, "update").listFiles();
        check("пошкоджений файл на сервері — видалено", m.startsWith("!") && u.file == null && (left == null || left.length == 0));

        // старіша й однакова версії
        Updates.publish(upd, "2.0.0-test40", Version.CODE - 1, apk, null, null);
        m = u.check();
        check("старіша версія на сайті — не пропонується (" + m + ")", "none".equals(u.state) && u.download().startsWith("!"));
        Updates.publish(upd, App.VERSION, Version.CODE, apk, null, null);
        m = u.check();
        check("та сама версія — «у вас остання» (" + m + ")", "none".equals(u.state) && m.contains("остання"));
        String wl = Updates.publish(upd, "2.0.0-test98", Version.CODE + 1, apk, null, apk, null);
        check("ретранслятор: установник Windows в описі й віддається", wl.contains("win.file=FT8UA-2.0.0-test98-setup.exe") && Updater.parse(wl, "win") != null
            && code(port, "GET", "/update/files/FT8UA-2.0.0-test98-setup.exe") == 200);
        // В17: публікація лише ПК (jar) не стирає Android і Windows — їхні файл і версія лишаються
        String dl = Updates.publish(upd, "2.0.0-test97", Version.CODE + 2, null, apk, null, null);
        Updater.Info ia = Updater.parse(dl, "android"), id = Updater.parse(dl, "desk"), iw = Updater.parse(dl, "win");
        check("В17: лише jar — Android і Windows лишились зі своєю версією, ПК — нова",
            ia != null && ia.code == Version.CODE + 1 && ia.version.equals("2.0.0-test98") && iw != null && iw.file.equals("FT8UA-2.0.0-test98-setup.exe")
            && id != null && id.code == Version.CODE + 2 && id.version.equals("2.0.0-test97"));
        check("В17: файли інших платформ і далі віддаються", code(port, "GET", "/update/files/FT8UA-2.0.0-test98.apk") == 200 && code(port, "GET", "/update/files/FT8UA-2.0.0-test98-setup.exe") == 200 && code(port, "GET", "/update/files/FT8UA-2.0.0-test97.jar") == 200);
        check("В17: спільний код (для старих програм) — найстаріша платформа", dl.contains("\ncode=" + (Version.CODE + 1) + "\n") && dl.contains("\nversion=2.0.0-test98\n"));

        // QSO: виклик з передачею — зайнято; після «Стоп» (позивний лишився, передачу вимкнено) — вільно
        app.qso.myGrid = "KO50";
        app.qso.setActivated(true);
        app.qso.callStation(new Rx("CQ DL1AA JO50", -10, 0.1f, 1050, 1, app.qso.band, false));
        check("іде QSO — встановлення заборонено", app.qso.haveTarget() && u.qsoBusy());
        app.qso.setActivated(false);
        check("після «Стоп» позивний лишився, але встановлювати можна", app.qso.haveTarget() && !u.qsoBusy());
        app.qso.autopilot = true;
        check("автопілот — встановлення заборонено", u.qsoBusy());
        app.qso.autopilot = false;

        // сервер недоступний
        s.stop();
        m = u.check();
        check("сервер недоступний — повідомлення, без падіння (" + m + ")", "err".equals(u.state) && m.contains("недоступний"));

        Updater.testBase = null;
        app.close();
        System.out.println(fails == 0 ? "АВТООНОВЛЕННЯ: УСІ " + n + " ПЕРЕВІРОК ЗЕЛЕНІ" : "АВТООНОВЛЕННЯ: ПРОВАЛЕНО " + fails);
        System.exit(fails == 0 ? 0 : 1);
    }
}
