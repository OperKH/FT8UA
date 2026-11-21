package ua.ft8ua.core;

import ua.ft8ua.core.db.Db;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/** Журнал у форматі ADIF (ADI) — потоком, без копії всього журналу в пам'яті. */
public final class Adif {
    private Adif() { }

    static void f(StringBuilder b, String tag, Object v) {
        if (v == null) return;
        String s = String.valueOf(v).trim();
        if (s.isEmpty()) return;
        b.append('<').append(tag).append(':').append(s.getBytes(StandardCharsets.UTF_8).length).append('>').append(s).append(' ');
    }

    /** Увесь журнал (без видалених), за часом. */
    public static void write(Db db, final OutputStream out, String myCall) throws IOException { write(db, out, myCall, " WHERE deleted = 0", new Object[0]); }

    /** Вибірка журналу за умовою (сторінки «Пошук у журналі», «Експорт журналу»). */
    public static void write(Db db, final OutputStream out, String myCall, String where, Object[] args) throws IOException {
        out.write(("FT8UA ADIF export\n<ADIF_VER:5>3.1.4 <PROGRAMID:5>FT8UA <EOH>\n").getBytes(StandardCharsets.UTF_8));
        final IOException[] err = {null};
        db.each("SELECT call, grid, mode, submode, rst_sent, rst_rcvd, qso_date, time_on, qso_date_off, time_off, band, freq, station_callsign, my_grid, comment, dxcc,"
                + " qsl_rcvd, lotw_rcvd FROM qso" + where + " ORDER BY qso_date, time_on", new Db.Row() {
            public void on(Object[] r) {
                if (err[0] != null) return;
                StringBuilder b = new StringBuilder(256);
                f(b, "CALL", r[0]); f(b, "GRIDSQUARE", r[1]); f(b, "MODE", r[2]); f(b, "SUBMODE", r[3]); f(b, "RST_SENT", r[4]); f(b, "RST_RCVD", r[5]);
                f(b, "QSO_DATE", r[6]); f(b, "TIME_ON", r[7]); f(b, "QSO_DATE_OFF", r[8]); f(b, "TIME_OFF", r[9]); f(b, "BAND", r[10]); f(b, "FREQ", r[11]);
                f(b, "STATION_CALLSIGN", r[12]); f(b, "MY_GRIDSQUARE", r[13]); f(b, "COMMENT", r[14]); f(b, "DXCC", r[15]);
                if (r[16] != null && ((Number) r[16]).intValue() != 0) f(b, "QSL_RCVD", "Y");
                if (r[17] != null && ((Number) r[17]).intValue() != 0) f(b, "LOTW_QSL_RCVD", "Y");
                b.append("<EOR>\n");
                try { out.write(b.toString().getBytes(StandardCharsets.UTF_8)); } catch (IOException e) { err[0] = e; }
            }
        }, args);
        if (err[0] != null) throw err[0];
    }
}
