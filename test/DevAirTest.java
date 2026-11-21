import ua.ft8ua.core.*;
import ua.ft8ua.core.web.Http;
import ua.ft8ua.desk.JdbcDb;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Тестовий ефір 2.0 як 1.0: розблокування 7 торканнями, ефір із записів, віртуальні станції (зокрема нестандартна UT75DEV), QSO «ТЕСТ», без звуку й PTT, очищення при виході. */
public class DevAirTest {
    static int f = 0, n = 0;
    static void c(String w, boolean ok) { n++; if (!ok) f++; System.out.println((ok ? "  ✓ " : "  ✗ ") + w); }
    static long now = 1_800_000_000_000L - (1_800_000_000_000L % 60000) + 44000;
    static int played = 0, pttOn = 0;
    static App app;
    static String get(String u) { return new String(app.handle(new Http.Request("GET", u)).body, StandardCharsets.UTF_8); }

    public static void main(String[] a) throws Exception {
        File dir = new File(a[0]); dir.mkdirs();
        File dbf = new File(dir, "dev.db"); dbf.delete();
        final String[] assets = Arrays.copyOfRange(a, 1, a.length);
        app = new App(new JdbcDb(dbf.getPath()), new App.Platform() {
            public Station.AudioOut audioOut() { return new Station.AudioOut() { public int rate() { return 48000; } public void play(float[] w) { played++; } public void stop() { } }; }
            public Station.Ptt ptt() { return on -> { if (on) pttOn++; }; }
            public boolean setDial(long hz) { return true; }
            public byte[] asset(String nm) { for (String d : assets) { File x = new File(d, nm); if (x.exists()) try { return java.nio.file.Files.readAllBytes(x.toPath()); } catch (Exception e) { } } return null; }
        }, () -> now);
        app.station.syncDecode = true;
        get("/api/cmd?c=set&k=x.call&v=UT3UTX"); get("/api/cmd?c=set&k=x.grid&v=KO50");
        c("без розблокування тестовий ефір не вмикається", get("/api/cmd?c=set&k=x.dev&v=1").contains("\"ok\":false") && !get("/api/opts").contains("\"id\":\"dev\""));
        String r = "";
        for (int i = 0; i < 7; i++) r = get("/api/cmd?c=vertap");
        c("7 торкань по версії → розділ «Розробник»: " + r, r.contains("Розробник") && get("/api/opts").contains("\"id\":\"dev\""));
        c("тестовий ефір увімкнено, у стані dev", get("/api/cmd?c=set&k=x.dev&v=1").contains("\"ok\":true") && get("/api/state").contains("\"dev\":true"));
        AudioIn in = new AudioIn(48000, app.sink, () -> now);
        float[] silence = new float[48000 / 25];
        int cqDone = 0;
        long t0 = now;
        Set<String> logged = new LinkedHashSet<>();
        get("/api/cmd?c=tx&v=1");
        while (now - t0 < 420_000 && logged.size() < 3) {
            in.write(silence, 0, silence.length);
            now += 40;
            app.tick();
            for (Object[] q : app.db.query("SELECT call, comment FROM qso")) logged.add(q[0] + "|" + q[1]);
            // після QSO — знову CQ (як автопілот/користувач)
            if (!app.qso.activated()) get("/api/cmd?c=tx&v=1");
        }
        String st = get("/api/state");
        int mi = st.indexOf("\"mycall\""); System.out.println("  mycall: " + st.substring(mi, Math.min(st.length(), mi + 1500)).replaceAll("\"(k|t|dt|bd|cq|wk|from|tagA|tagB|dist|ac|af|ao|bc|bf|bo)\":[^,]*,", ""));
        int heard = st.split("\"txt\":").length - 1;
        System.out.println("  QSO: " + logged + "; за " + (now - t0) / 1000 + " с; повідомлень в ефірі " + heard);
        c("ефір із записів розшифровується (≥ 10 станцій)", heard >= 10);
        c("3 тестові QSO з віртуальними станціями, позначка «ТЕСТ»", logged.size() >= 3 && logged.stream().allMatch(x -> x.endsWith(TestAir.MARK) && x.contains("0DEV")));
        c("нестандартна UT75DEV — QSO пройшло", logged.stream().anyMatch(x -> x.startsWith("UT75DEV")));
        c("звук не йшов на трансивер, PTT не вмикався", played == 0 && pttOn == 0);
        get("/api/cmd?c=set&k=x.dev&v=0");
        long left = ((Number) app.db.query("SELECT COUNT(*) FROM qso").get(0)[0]).longValue();
        String s2 = get("/api/state");
        c("вихід: тестові QSO видалено, списки очищено, TX вимкнено", left == 0 && !s2.contains("\"dev\":true") && s2.contains("\"act\":false") && s2.split("\"txt\":").length - 1 == 0);
        app.close();
        System.out.println(f == 0 ? "ТЕСТОВИЙ ЕФІР: УСІ " + n + " ПЕРЕВІРОК ЗЕЛЕНІ" : "ТЕСТОВИЙ ЕФІР: ПРОВАЛЕНО " + f + " з " + n);
        System.exit(f == 0 ? 0 : 1);
    }
}
