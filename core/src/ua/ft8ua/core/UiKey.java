package ua.ft8ua.core;

import java.nio.charset.StandardCharsets;

/**
 * 21.11 (автор, 2а): ключ власника на цей запуск. Екран програми (WebView телефона, вікно ПК) шле його в X-FT8UA-Key;
 * запит з 127.0.0.1 без ключа (інша програма на тому ж пристрої) має права локальної мережі, а не «лише на пристрої».
 */
final class UiKey {
    private UiKey() { }

    /** Новий ключ; на ПК — ще й файл «uikey» у теці даних (лише власник, 600) для скриптів власника і тестів. Телефон — без файла (тека даних на спільному сховищі; ключ — через міст ua2.key). */
    static String create(App.Platform pf) {
        byte[] b = new byte[24];
        new java.security.SecureRandom().nextBytes(b);
        String k = ua.ft8ua.core.web.Base64.enc(b).replace('+', '-').replace('/', '_').replace("=", "");
        try {
            java.io.File d = pf instanceof App.DeskScreen && pf instanceof App.Dirs ? ((App.Dirs) pf).dataDir() : null;
            if (d != null) {
                d.mkdirs();
                java.io.File f = new java.io.File(d, "uikey");
                java.nio.file.Files.write(f.toPath(), k.getBytes(StandardCharsets.UTF_8));
                try { java.nio.file.Files.setPosixFilePermissions(f.toPath(), java.nio.file.attribute.PosixFilePermissions.fromString("rw-------")); }
                catch (Throwable e) { f.setReadable(false, false); f.setReadable(true, true); }
            }
        } catch (Throwable e) { Report.err("ключ екрана", e); }
        return k;
    }
}
