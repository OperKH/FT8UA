import java.util.Arrays;

/**
 * Д14: підпис APK без пароля в аргументах команди (видно в ps). Пароль — зі змінної середовища FT8UA_SIGN_PASS,
 * далі uber-apk-signer (signer.jar) у тому самому процесі.
 */
public class Sign {
    public static void main(String[] a) throws Exception {
        String p = System.getenv("FT8UA_SIGN_PASS");
        if (p == null || p.isEmpty()) { System.err.println("ПОМИЛКА: немає FT8UA_SIGN_PASS"); System.exit(1); }
        String[] b = Arrays.copyOf(a, a.length + 4);
        b[a.length] = "--ksPass"; b[a.length + 1] = p; b[a.length + 2] = "--ksKeyPass"; b[a.length + 3] = p;
        Class.forName("at.favre.tools.apksigner.SignTool").getMethod("main", String[].class).invoke(null, (Object) b);
    }
}
