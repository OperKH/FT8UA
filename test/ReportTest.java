package ua.ft8ua.core;

import ua.ft8ua.core.web.Http;
import ua.ft8ua.desk.JdbcDb;
import ua.ft8ua.relay.Registry;
import ua.ft8ua.relay.RelayServer;
import ua.ft8ua.relay.ReportStore;

import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.regex.*;
import java.util.zip.*;

/**
 * Звіт-архів тестерів (черга 19): ZIP без паролів, PIN, ключів API, токенів і e-mail — на СПРАВЖНІХ ключах налаштувань
 * (зібраних з коду ядра й Android) і з «витоком» секрету в журнал подій; надсилання на ретранслятор лише зареєстрованою
 * станцією; тека звітів поза вебкоренем, ліміт розміру, лише ZIP, ліміт на добу, автовидалення через 30 днів.
 */
public class ReportTest {
    static int fails = 0, n = 0;
    static void check(String w, boolean ok) { n++; if (!ok) fails++; System.out.println((ok ? "  ✓ " : "  ✗ ") + w); }
    static final class P implements App.Platform {
        public Station.AudioOut audioOut() { return new Station.AudioOut() { public int rate() { return 48000; } public void play(float[] w) { } public void stop() { } }; }
        public Station.Ptt ptt() { return on -> { }; }
        public boolean setDial(long hz) { return true; }
        public byte[] asset(String nm) { return null; }
    }

    static final class PD implements App.Platform, App.Dirs {
        final File d; PD(File d) { this.d = d; }
        public java.io.File cacheDir() { return new File(d, "cache"); }
        public java.io.File dataDir() { return d; }
        public Station.AudioOut audioOut() { return new P().audioOut(); }
        public Station.Ptt ptt() { return on -> { }; }
        public boolean setDial(long hz) { return true; }
        public byte[] asset(String nm) { return null; }
    }

    static Map<String, String> unzip(byte[] z) throws IOException {
        Map<String, String> m = new LinkedHashMap<>();
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(z), StandardCharsets.UTF_8)) {
            ZipEntry e;
            while ((e = in.getNextEntry()) != null) m.put(e.getName(), new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
        return m;
    }

    /** Ключі налаштувань, які справді є в коді (рядкові літерали біля setting/set і всі qrz/qsl/remote/v1.*). */
    static Set<String> realKeys(File... roots) throws IOException {
        Set<String> keys = new TreeSet<>();
        Pattern call = Pattern.compile("(?:setting|set|setSetting)\\(\"([A-Za-z0-9_.]+)\"");
        Pattern fam = Pattern.compile("\"((?:qrz|qsl|remote|v1\\.|smtp|mail)[A-Za-z0-9_.]*)\"");
        for (File r : roots) {
            if (!r.exists()) continue;
            for (File f : (Iterable<File>) Files.walk(r.toPath()).filter(p -> p.toString().endsWith(".java")).map(java.nio.file.Path::toFile)::iterator) {
                String s = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
                for (Pattern p : new Pattern[]{call, fam}) { Matcher m = p.matcher(s); while (m.find()) keys.add(m.group(1)); }
            }
        }
        Set<String> out = new TreeSet<>();
        for (String k : keys) {
            if (k.endsWith(".txt") || k.endsWith(".json") || k.endsWith(".dat") || k.endsWith(".html")) continue;
            out.add(k.endsWith("_") || k.endsWith(".") ? k + "UR5XX" : k); // родини ключів: qrz_mail_<позивний> …
        }
        return out;
    }

    /** Ключі, значення яких — секрет (пароль, PIN, ключ API, токен, сесія, e-mail, ідентифікатор пристрою). */
    static boolean mustHide(String k) {
        String l = k.toLowerCase(Locale.ROOT);
        return l.matches(".*(pass|pin|key|token|sess|salt|secret|cookie|mail|_api).*") || l.equals("qrz_user")
                || (l.startsWith("remote") && !l.equals("remote_on") && !l.equals("remote_tx") && !l.equals("remoteon") && !l.equals("remotetx"));
    }

    static String[] post(int port, String path, Map<String, String> hd, byte[] body) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL("http://127.0.0.1:" + port + path).openConnection();
        c.setRequestMethod(body == null ? "GET" : "POST");
        for (Map.Entry<String, String> e : hd.entrySet()) c.setRequestProperty(e.getKey(), e.getValue());
        if (body != null) { c.setDoOutput(true); c.getOutputStream().write(body); }
        int code = c.getResponseCode();
        InputStream in = code < 400 ? c.getInputStream() : c.getErrorStream();
        return new String[]{String.valueOf(code), in == null ? "" : new String(in.readAllBytes(), StandardCharsets.UTF_8)};
    }

    public static void main(String[] a) throws Exception {
        File root = new File(a.length > 0 ? a[0] : ".");
        File db = File.createTempFile("report", ".db"); db.delete();
        App app = new App(new JdbcDb(db.getPath()), new P(), System::currentTimeMillis);
        app.handle(new Http.Request("POST", "/api/cmd?c=set&k=callsign&v=UT3UTX"));
        app.set("my.grid", "KO50");
        app.set("qsl_name", "Леонід");
        app.set("contest.addr1", "вул. Тестова 17, кв. 5");
        app.set("contest.opname", "Тарас Шевченко");

        System.out.println("Звіт-архів: секрети на справжніх ключах");
        Set<String> keys = realKeys(new File(root, "core/src"), new File(root, "android/app/src"), new File(root, "desk/src"));
        for (String k : new String[]{"qrz_pass", "qrzkey", "qrz_api", "qrz_sess", "qrz_user", "qsl_email", "remote_pin", "remote_salt",
                "remote_sess", "remote_token", "remote_dev", "v1.qrzApiKey"}) check("ключ «" + k + "» є в коді", keys.contains(k));
        Map<String, String> secrets = new LinkedHashMap<>();
        int i = 0;
        for (String k : keys) {
            if (!mustHide(k)) continue;
            String v = k.contains("mail") ? "tester" + i + "@example.org" : "Zs3kr_" + (i * 7919 + 104729) + "_qX";
            i++;
            secrets.put(k, v);
            app.set(k, v);
        }
        app.set("qrz_user", "UT3UTX"); // логін QRZ = позивний — сам рядок приховано, позивний у звіті лишається
        secrets.remove("qrz_user");
        check("секретних ключів знайдено в коді: " + secrets.size(), secrets.size() >= 15);
        boolean allHidden = true;
        for (String k : secrets.keySet()) if (!Report.hidden(k)) { allHidden = false; System.out.println("    не приховано: " + k); }
        check("Report.hidden() приховує кожен секретний ключ з коду", allHidden);
        // «витік»: секрет і пошта потрапили в журнал подій (помилка QRZ з ключем у адресі тощо)
        Report.ev("QRZ: помилка https://logbook.qrz.com/api?KEY=" + secrets.get("qrz_api") + " pass=" + secrets.get("qrz_pass") + " від ivan.petrenko@example.com");
        Report.ev("Звичайна подія: CAT FT-817 на зв'язку");

        byte[] zip = Report.zip(app, "phone");
        Map<String, String> files = unzip(zip);
        check("архів — ZIP (PK\\3\\4), розмір ≤ 2 МБ (" + zip.length + " Б)", zip.length > 22 && zip[0] == 'P' && zip[1] == 'K' && zip.length <= Report.MAX_ZIP);
        check("у архіві: про звіт, стан, налаштування, QSO, події, розшифровки", files.keySet().containsAll(Arrays.asList("pro_zvit.txt", "stan.json", "nalashtuvannia.txt", "qso.txt", "podii.txt", "rozshyfrovky.txt")));
        String all = String.join("\n", files.values());
        String txt = new String(app.handle(new Http.Request("GET", "/api/report")).body, StandardCharsets.UTF_8);
        for (String[] w : new String[][]{{"архіві", all}, {"текстовому звіті", txt}}) {
            List<String> leak = new ArrayList<>();
            for (Map.Entry<String, String> e : secrets.entrySet()) if (w[1].contains(e.getValue())) leak.add(e.getKey());
            check("у " + w[0] + " немає жодного значення секретних ключів" + (leak.isEmpty() ? "" : " — ВИТІК: " + leak), leak.isEmpty());
            check("у " + w[0] + " немає адрес e-mail", !Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}").matcher(w[1]).find());
        }
        String st = files.get("nalashtuvannia.txt");
        check("про звіт: рядок «Підключення: С… Т… З… П… Пд…» (Г10)", java.util.regex.Pattern.compile("(?m)^Підключення: С[✓✗] Т[✓✗–] З[✓✗–] П[✓✗] Пд[✓–] · ").matcher(files.get("pro_zvit.txt")).find());
        check("налаштування: секретні рядки позначено «(приховано)»", st.contains("qrz_pass = (приховано)") && st.contains("remote_token = (приховано)") && st.contains("qsl_email = (приховано)"));
        check("налаштування: технічні значення на місці (локатор)", st.contains("my.grid = KO50"));
        check("В10: ім'я й адреса — «(приховано)» і ніде в архіві", st.contains("qsl_name = (приховано)") && st.contains("contest.addr1 = (приховано)")
                && !all.contains("Леонід") && !all.contains("Тестова 17") && !all.contains("Тарас Шевченко"));
        String pro = files.get("pro_zvit.txt");
        check("про звіт: версія, платформа, позивний", pro.contains(App.VERSION) && pro.contains("Платформа: phone") && pro.contains("UT3UTX"));
        check("журнал подій: є, витік у ньому вичищено", files.get("podii.txt").contains("CAT FT-817") && files.get("podii.txt").contains("KEY=(приховано)"));
        Http.Response zr = app.handle(new Http.Request("GET", "/api/report.zip"));
        check("api/report.zip — ZIP для завантаження", zr.status == 200 && zr.body.length > 22 && zr.body[0] == 'P' && String.valueOf(zr.headers.get("Content-Disposition")).contains(".zip"));

        System.out.println("Report.err: збої видно в журналі подій, без засмічення");
        for (int k = 0; k < 50; k++) Report.err("тест: фонова задача", new java.io.IOException("обрив " + k));
        String ev1 = Report.events();
        int cnt = 0; for (int at = ev1.indexOf("тест: фонова задача"); at >= 0; at = ev1.indexOf("тест: фонова задача", at + 1)) cnt++;
        check("помилка в циклі — один запис за хвилину (" + cnt + "), з класом і причиною", cnt == 1 && ev1.contains("IOException: обрив 0"));
        Report.err("тест: інше місце", new IllegalStateException());
        check("інше місце — окремий запис", Report.events().contains("тест: інше місце — IllegalStateException"));

        System.out.println("Надсилання на ретранслятор");
        File dir = Files.createTempDirectory("relayrep").toFile();
        Registry reg = new Registry(new File(dir, "devices.txt"));
        RelayServer relay = new RelayServer(0, reg);
        relay.reports = new ReportStore(new File(dir, "reports"));
        final long[] now = {System.currentTimeMillis()};
        relay.reports.clock = () -> now[0];
        relay.start();
        int port = relay.port();
        String dev = "DevAbcdefgh12345678", tok = "TokTokTokTokTokTokTokTok12345678";
        app.set("remote_dev", dev);
        app.set("remote_token", tok);
        app.set("remote_url", "ws://127.0.0.1:" + port + "/relay");
        check("адреса звітів з адреси ретранслятора", Report.uploadUrl("wss://ft8ua.uaro.org.ua/relay").equals("https://ft8ua.uaro.org.ua/report"));
        TestLog.testForce = 0; // звичайна версія: анонімно не надсилає
        String r1 = new String(app.handle(new Http.Request("POST", "/api/cmd?c=report")).body, StandardCharsets.UTF_8);
        check("незареєстрована станція — сервер не приймає, кнопка дає файл (api/report.zip)", r1.contains("api/report.zip") && r1.contains("не впізнав"));
        check("звіт не реєструє нову станцію", reg.size() == 0);
        reg.ok(dev, tok); // станція підключилась до ретранслятора (віддалений доступ) — тепер зареєстрована
        reg.setCall(dev, "UT3UTX");
        String r2 = new String(app.handle(new Http.Request("POST", "/api/cmd?c=report")).body, StandardCharsets.UTF_8);
        File[] got = relay.reports.dir().listFiles();
        check("зареєстрована станція — «Звіт надіслано»", r2.contains("Звіт надіслано") && got != null && got.length == 1);
        if (got != null && got.length == 1) {
            File f = got[0];
            byte[] b = Files.readAllBytes(f.toPath());
            check("файл: ім'я з дати, позивного, пристрою; .zip", f.getName().matches("\\d{8}_\\d{6}_UT3UTX_DEVABCDE_[0-9a-f]{8}\\.zip"));
            String saved = String.join("\n", unzip(b).values());
            boolean clean = true; for (String v : secrets.values()) if (saved.contains(v)) clean = false;
            check("на сервері — той самий чистий архів (без секретів)", clean && saved.contains("Платформа:"));
            try { check("права файлу — лише власник (rw-------)", java.nio.file.attribute.PosixFilePermissions.toString(Files.getPosixFilePermissions(f.toPath())).equals("rw-------")); } catch (UnsupportedOperationException e) { }
            check("тека звітів — поза вебкоренем: сайт файлів не віддає", !post(port, "/reports/" + f.getName(), Map.of(), null)[0].equals("200") && !post(port, "/d/x/../reports/" + f.getName(), Map.of(), null)[1].startsWith("PK"));
        }
        Map<String, String> h = new HashMap<>();
        h.put("X-FT8UA-Device", dev); h.put("Authorization", "Bearer " + tok); h.put("Content-Type", "application/zip");
        check("GET /report — 405", post(port, "/report", h, null)[0].equals("405"));
        Map<String, String> bad = new HashMap<>(h); bad.put("Authorization", "Bearer WrongWrongWrongWrong123");
        check("чужий токен — 401", post(port, "/report", bad, zip)[0].equals("401"));
        check("не ZIP (скрипт) — 415", post(port, "/report", h, "<?php system($_GET[1]); ?>.................".getBytes(StandardCharsets.UTF_8))[0].equals("415"));
        byte[] big = new byte[2 * 1024 * 1024 + 10]; big[0] = 'P'; big[1] = 'K'; big[2] = 3; big[3] = 4;
        String bigResp; // сервер відповідає 413 за Content-Length, тіла не читаючи
        try (java.net.Socket so = new java.net.Socket("127.0.0.1", port)) {
            so.setSoTimeout(5000);
            so.getOutputStream().write(("POST /report HTTP/1.1\r\nX-FT8UA-Device: " + dev + "\r\nAuthorization: Bearer " + tok + "\r\nContent-Length: " + big.length + "\r\n\r\n").getBytes(StandardCharsets.ISO_8859_1));
            bigResp = new String(so.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        }
        check("понад 2 МБ — 413 одразу, тіло не читається", bigResp.startsWith("HTTP/1.1 413"));
        h.put("X-FT8UA-Call", "../../etc/passwd");
        String[] ok = post(port, "/report", h, zip);
        check("позивний — з реєстру, ім'я файлу без «../»", ok[0].equals("200") && ok[1].contains("UT3UTX") && !ok[1].contains(".."));
        System.out.println("Журнал тестової збірки — анонімно (18.11)");
        TestLog.testForce = 1;
        App ta = new App(new JdbcDb(File.createTempFile("tlog", ".db").getPath() + "x"), new PD(java.nio.file.Files.createTempDirectory("tlog").toFile()), System::currentTimeMillis);
        ta.set("remote_url", "ws://127.0.0.1:" + port + "/relay");
        ta.qso.myCall = "UR5EU";
        check("бета: журнал увімкнено за замовчуванням", TestLog.on(ta));
        int n0 = relay.reports.dir().listFiles().length;
        Report.Sent ts = Report.upload(ta, zip);
        File[] an = relay.reports.dir().listFiles((d, x) -> x.contains("_UR5EU_I"));
        check("бета без віддаленого доступу — прийнято, ім'я з позивним і номером установки", ts.ok && an != null && an.length == 1 && an[0].getName().matches("\\d{8}_\\d{6}_UR5EU_I[0-9A-F]{7}_[0-9a-f]{8}-anon\\.zip"));
        check("номер установки — 32 hex, сталий", TestLog.inst(ta).matches("[0-9a-f]{32}") && TestLog.inst(ta).equals(ta.setting("inst_id", "")));
        check("реєстр станцій не змінився", reg.size() == 1);
        Map<String, String> ah = new HashMap<>(); ah.put("Content-Type", "application/zip");
        ah.put("X-FT8UA-Inst", "../zz"); check("кривий номер установки — 401", post(port, "/report", ah, zip)[0].equals("401"));
        ah.put("X-FT8UA-Inst", "0123456789abcdef0123456789abcdef"); ah.put("X-FT8UA-Call", "../../etc/passwd");
        String[] ar = post(port, "/report", ah, zip);
        check("анонімно: позивний очищено від «../»", ar[0].equals("200") && !ar[1].contains("..") && !ar[1].contains("/"));
        ah.put("X-FT8UA-Inst", "0123456789abcdef0123456789abcdee");
        check("анонімно: не ZIP — 415", post(port, "/report", ah, "<?php ?>..............................".getBytes(StandardCharsets.UTF_8))[0].equals("415"));
        relay.reports.perIpPerDay = 0;
        ah.put("X-FT8UA-Inst", "fedcba9876543210fedcba9876543210");
        check("анонімно: ліміт з адреси за добу — 429", post(port, "/report", ah, zip)[0].equals("429"));
        relay.reports.perIpPerDay = 30;
        ta.set("autolog", "0");
        check("вимкнено в Опціях — не надсилає", !TestLog.on(ta));
        TestLog.testForce = 0;
        check("звичайна версія — журнал не надсилається", !TestLog.on(ta));
        for (File x : relay.reports.dir().listFiles()) if (x.getName().contains("_I")) x.delete();
        relay.reports.perDevPerDay = 3;
        post(port, "/report", h, zip);
        check("ліміт звітів на станцію за добу — 429", post(port, "/report", h, zip)[0].equals("429"));
        int before = relay.reports.dir().listFiles().length;
        now[0] += 29L * 86400000L;
        check("через 29 днів звіти ще лежать", relay.reports.clean(now[0]) == 0 && relay.reports.dir().listFiles().length == before);
        now[0] += 2L * 86400000L;
        check("через 31 день — автовидалення (" + before + ")", relay.reports.clean(now[0]) == before && relay.reports.dir().listFiles().length == 0);
        relay.stop();

        System.out.println("Звіт про падіння (передреліз, п. 1)");
        File cd = java.nio.file.Files.createTempDirectory("crash").toFile();
        File db2 = File.createTempFile("crash", ".db"); db2.delete();
        App ca = new App(new JdbcDb(db2.getPath()), new PD(cd), System::currentTimeMillis);
        check("немає падіння — немає й файлу", CrashBox.pending().isEmpty());
        CrashBox.save("ft8ua-test", new IllegalStateException("тестове падіння"));
        check("падіння записано у теку даних", new File(cd, CrashBox.FILE).isFile() && CrashBox.pending().contains("тестове падіння"));
        check("архів звіту містить crash.txt", unzip(Report.zip(ca, "desk")).getOrDefault("crash.txt", "").contains("IllegalStateException"));
        CrashBox.started = false; CrashBox.askSeq = 0;
        TestLog.testForce = 0;
        CrashBox.onStart(ca);
        check("без згоди — програма питає (crashAsk у стані)", CrashBox.askSeq == 1);
        CrashBox.answer(ca, false);
        check("«Ні» — запам'ятано, більше не питає, файл лишається", "0".equals(ca.setting("crash_auto", "")) && CrashBox.askSeq == 0 && !CrashBox.pending().isEmpty());
        CrashBox.started = false; CrashBox.onStart(ca);
        check("після «Ні» наступний запуск не питає", CrashBox.askSeq == 0);
        CrashBox.clear();
        check("файл падіння видаляється", CrashBox.pending().isEmpty());
        System.out.println(fails == 0 ? "ЗВІТ-АРХІВ: УСІ " + n + " ПЕРЕВІРОК ЗЕЛЕНІ" : "ЗВІТ-АРХІВ: ПРОВАЛЕНО " + fails + " з " + n);
        System.exit(fails == 0 ? 0 : 1);
    }
}
