package ua.ft8ua.relay;

import ua.ft8ua.core.web.Http;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Автооновлення через сайт (черга, п. 20): ретранслятор лише ВІДДАЄ опис останньої версії й файли.
 * Опис і файли кладе ТІЛЬКИ автор — командою на сервері (нижче), веб-форми немає.
 *
 *   GET /update/latest.txt          — опис: рядки «ключ=значення», порожній рядок, далі примітки (з docs/vypusky/<версія>.md)
 *   GET /update/files/<назва>       — файл, ЛИШЕ якщо його названо в поточному описі (інших файлів теки не видно)
 *
 * Публікація (автор, на сервері; SHA-256 і розмір рахує команда сама):
 *   java -cp ft8ua-relay.jar ua.ft8ua.relay.Updates <тека даних>/update 2.0.0-test42 242 --apk FT8UA.apk --jar ft8ua.jar --exe FT8UA-2.0.0-test42-setup.exe --notes 2.0.0-test42.md
 * Будь-яку з платформ можна пропустити — її файл і версія лишаються з попереднього опису (В17, «<платформа>.code»).
 */
public final class Updates {
    public static final String MAGIC = "FT8UA-UPDATE 1";
    static final String NAME_RE = "[A-Za-z0-9][A-Za-z0-9._-]{0,79}";
    final File dir;

    public Updates(File dir) { this.dir = dir; }

    /** path — без префікса сайту, починається з /update/. */
    public Http.Response handle(Http.Request r, String path) {
        if (!"GET".equals(r.method) && !"HEAD".equals(r.method)) return Http.Response.text(405, "read only");
        Map<String, String> m = manifest();
        if (path.equals("/update/latest.txt")) {
            File f = new File(dir, "latest.txt");
            if (m == null) return Http.Response.text(404, "немає опублікованої версії");
            try {
                Http.Response x = Http.Response.bytes("text/plain; charset=utf-8", Files.readAllBytes(f.toPath()));
                x.headers.put("Cache-Control", "no-cache");
                return x;
            } catch (IOException e) { return Http.Response.text(500, "помилка читання"); }
        }
        if (path.startsWith("/update/files/")) {
            final String name = path.substring(14);
            if (m == null || !name.matches(NAME_RE) || !(name.equals(m.get("android.file")) || name.equals(m.get("desk.file")) || name.equals(m.get("win.file"))))
                return Http.Response.text(404, "not found");
            final File f = new File(dir, name);
            if (!f.isFile()) return Http.Response.text(404, "not found");
            Http.Response x = new Http.Response();
            x.type = name.endsWith(".apk") ? "application/vnd.android.package-archive" : name.endsWith(".exe") ? "application/vnd.microsoft.portable-executable" : "application/java-archive";
            x.headers.put("Content-Length", String.valueOf(f.length()));
            x.headers.put("Content-Disposition", "attachment; filename=\"" + name + "\"");
            x.stream = new Http.Stream() {
                public void writeTo(OutputStream out) throws IOException {
                    InputStream in = new FileInputStream(f);
                    try { byte[] b = new byte[1 << 16]; int n; while ((n = in.read(b)) > 0) out.write(b, 0, n); } finally { in.close(); }
                }
            };
            return x;
        }
        return Http.Response.text(404, "not found");
    }

    /** Поточний опис або null (немає / не той формат). */
    Map<String, String> manifest() {
        try {
            File f = new File(dir, "latest.txt");
            if (!f.isFile() || f.length() > 256 * 1024) return null;
            return parse(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
        } catch (IOException e) { return null; }
    }

    static Map<String, String> parse(String t) {
        String[] ls = t.replace("\r", "").split("\n", -1);
        if (ls.length == 0 || !ls[0].trim().equals(MAGIC)) return null;
        Map<String, String> m = new LinkedHashMap<String, String>();
        for (int i = 1; i < ls.length && !ls[i].trim().isEmpty(); i++) {
            int e = ls[i].indexOf('=');
            if (e > 0) m.put(ls[i].substring(0, e).trim(), ls[i].substring(e + 1).trim());
        }
        return m;
    }

    static String sha256(File f) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        InputStream in = new FileInputStream(f);
        try { byte[] b = new byte[1 << 16]; int n; while ((n = in.read(b)) > 0) md.update(b, 0, n); } finally { in.close(); }
        StringBuilder s = new StringBuilder();
        for (byte x : md.digest()) s.append(String.format("%02x", x & 0xFF));
        return s.toString();
    }

    /** Публікація (лише автор, на сервері): копіює файли в теку, рахує SHA-256 і розмір, атомарно замінює latest.txt. */
    public static String publish(File dir, String version, int code, File apk, File jar, File notes) throws Exception { return publish(dir, version, code, apk, jar, null, notes); }

    /** exe — установник Windows (setup.exe): ним оновлюється програма, встановлена в Program Files (jar там замінити не можна). */
    public static String publish(File dir, String version, int code, File apk, File jar, File exe, File notes) throws Exception {
        if (!version.matches("[0-9A-Za-z.\\-]{1,40}")) throw new IllegalArgumentException("назва версії: лише літери, цифри, крапка, дефіс");
        if (code <= 0) throw new IllegalArgumentException("код версії — додатне число");
        if (apk == null && jar == null && exe == null) throw new IllegalArgumentException("потрібен --apk, --jar або --exe");
        dir.mkdirs();
        Map<String, String> was = new Updates(dir).manifest(); // В17: платформи, яких цього разу немає, переносяться зі старого опису (зі своєю версією)
        String date = new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT).format(new java.util.Date());
        String[] kinds = {"android", "desk", "win"};
        File[] src = {apk, jar, exe};
        String[] ext = {".apk", ".jar", "-setup.exe"};
        StringBuilder p = new StringBuilder();
        String gv = version, gd = date; int gc = code;
        for (int i = 0; i < kinds.length; i++) {
            String k = kinds[i], name, sha, kv = version, kd = date; long size; int kc = code;
            if (src[i] != null) {
                if (!src[i].isFile()) throw new IllegalArgumentException("немає файлу " + src[i]);
                name = "FT8UA-" + version + ext[i];
                File dst = new File(dir, name);
                if (!src[i].getCanonicalFile().equals(dst.getCanonicalFile())) Files.copy(src[i].toPath(), dst.toPath(), StandardCopyOption.REPLACE_EXISTING);
                sha = sha256(dst); size = dst.length();
            } else {
                String wf = was == null ? null : was.get(k + ".file");
                if (wf == null || !wf.matches(NAME_RE) || !new File(dir, wf).isFile()) continue;
                boolean own = was.containsKey(k + ".code");
                name = was.get(k + ".file"); sha = was.get(k + ".sha256"); size = Long.parseLong(was.get(k + ".size"));
                kv = was.get(own ? k + ".version" : "version"); kd = String.valueOf(was.get(own ? k + ".date" : "date")); kc = Integer.parseInt(was.get(own ? k + ".code" : "code"));
            }
            if (kc < gc) { gc = kc; gv = kv; gd = kd; } // спільні version/code — найстаріша платформа: старі програми (без «<платформа>.code») не отримають «оновлення» до своєї ж версії
            p.append(k).append(".file=").append(name).append('\n').append(k).append(".sha256=").append(sha).append('\n').append(k).append(".size=").append(size).append('\n');
            p.append(k).append(".version=").append(kv).append('\n').append(k).append(".code=").append(kc).append('\n').append(k).append(".date=").append(kd).append('\n');
        }
        StringBuilder b = new StringBuilder(MAGIC).append('\n');
        b.append("version=").append(gv).append('\n').append("code=").append(gc).append('\n').append("date=").append(gd).append('\n').append(p);
        b.append('\n');
        if (notes != null) b.append(new String(Files.readAllBytes(notes.toPath()), StandardCharsets.UTF_8).trim()).append('\n');
        File tmp = new File(dir, "latest.txt.new");
        Files.write(tmp.toPath(), b.toString().getBytes(StandardCharsets.UTF_8));
        Files.move(tmp.toPath(), new File(dir, "latest.txt").toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        return b.toString();
    }

    public static void main(String[] a) throws Exception {
        if (a.length < 3) {
            System.out.println("Публікація версії (лише автор): Updates <тека update> <назва версії> <код> [--apk файл] [--jar файл] [--exe setup.exe] [--notes примітки.md]");
            System.exit(2);
        }
        File apk = null, jar = null, exe = null, notes = null;
        for (int i = 3; i + 1 < a.length; i += 2) {
            if (a[i].equals("--apk")) apk = new File(a[i + 1]);
            else if (a[i].equals("--jar")) jar = new File(a[i + 1]);
            else if (a[i].equals("--exe")) exe = new File(a[i + 1]);
            else if (a[i].equals("--notes")) notes = new File(a[i + 1]);
        }
        System.out.print(publish(new File(a[0]), a[1], Integer.parseInt(a[2]), apk, jar, exe, notes));
        System.out.println("Опубліковано: " + new File(a[0], "latest.txt"));
    }
}
