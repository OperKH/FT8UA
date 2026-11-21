import ua.ft8ua.core.*;
import ua.ft8ua.core.web.LocalServer;
import ua.ft8ua.desk.JdbcDb;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;

/** Імпорт журналу з браузера (як app.html: POST /importLogData, multipart file1) через справжній HTTP, файл 91 МБ при малій пам'яті. */
public class HttpImportTest {
    public static void main(String[] a) throws Exception {
        File dir = new File(a[0]); dir.mkdirs();
        File dbf = new File(dir, "http.db"); dbf.delete();
        App app = new App(new JdbcDb(dbf.getPath()), new App.Platform() {
            public Station.AudioOut audioOut() { return new Station.AudioOut() { public int rate() { return 48000; } public void play(float[] w) { } public void stop() { } }; }
            public Station.Ptt ptt() { return on -> { }; }
            public boolean setDial(long hz) { return false; }
            public byte[] asset(String n) { return null; }
        }, Cycle.SYSTEM);
        LocalServer srv = new LocalServer(0, app);
        srv.spoolDir = new File(dir, "spool");
        srv.start(true);
        File adi = new File(a[1]);
        String b = "----ft8uaBoundary7";
        byte[] head = ("--" + b + "\r\nContent-Disposition: form-data; name=\"file1\"; filename=\"log.adi\"\r\nContent-Type: application/octet-stream\r\n\r\n").getBytes(StandardCharsets.UTF_8);
        byte[] tail = ("\r\n--" + b + "--\r\n").getBytes(StandardCharsets.UTF_8);
        HttpURLConnection c = (HttpURLConnection) new URL("http://127.0.0.1:" + srv.port() + "/importLogData").openConnection();
        c.setDoOutput(true);
        c.setRequestMethod("POST");
        c.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + b);
        c.setFixedLengthStreamingMode(head.length + adi.length() + tail.length);
        long t0 = System.currentTimeMillis();
        try (OutputStream o = c.getOutputStream(); InputStream in = new FileInputStream(adi)) {
            o.write(head);
            byte[] buf = new byte[1 << 16]; int n;
            while ((n = in.read(buf)) > 0) o.write(buf, 0, n);
            o.write(tail);
        }
        String resp = new String(c.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        System.out.println("  відповідь: " + resp + " (" + (System.currentTimeMillis() - t0) + " мс)");
        String st = "";
        for (int i = 0; i < 600; i++) {
            st = new String(new URL("http://127.0.0.1:" + srv.port() + "/api/state").openStream().readAllBytes(), StandardCharsets.UTF_8);
            if (st.contains("\"impPct\":100")) break;
            Thread.sleep(500);
        }
        int i = st.indexOf("\"impMsg\":");
        String msg = st.substring(i, st.indexOf("\",", i) + 1);
        long cnt = app.store.count(false);
        String[] left = new File(dir, "spool").list();
        System.out.printf("  %s; QSO у базі %d; пам'ять JVM %d МБ; тимчасових файлів лишилось %d%n", msg, cnt, Runtime.getRuntime().maxMemory() >> 20, left == null ? 0 : left.length);
        boolean ok = cnt > 330000 && msg.contains("нових 331598") && (left == null || left.length == 0);
        srv.stop(); app.close();
        System.out.println(ok ? "ІМПОРТ З БРАУЗЕРА: ЗЕЛЕНЕ" : "ІМПОРТ З БРАУЗЕРА: ПРОВАЛЕНО");
        System.exit(ok ? 0 : 1);
    }
}
