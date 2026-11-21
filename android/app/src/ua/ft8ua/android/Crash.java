package ua.ft8ua.android;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.provider.MediaStore;

/**
 * 10.11: збої запуску на телефоні без ПК — текст помилки в «Завантаження/FT8UA/ft8ua2_crash.txt» (дописується),
 * щоб автор міг переслати файл UT3UTX. Паролів і ключів у файлі немає — лише стек помилки й версія.
 */
final class Crash {
    private Crash() { }
    private static volatile boolean installed;

    static void install(final Context c) {
        if (installed) return;
        installed = true;
        final Context app = c.getApplicationContext();
        final Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            public void uncaughtException(Thread t, Throwable e) {
                try { note(app, "CRASH in thread " + t.getName(), e); } catch (Throwable ignored) { } // обробник падіння не має кидати сам
                if (prev != null) prev.uncaughtException(t, e);
            }
        });
    }

    static synchronized void note(Context c, String what, Throwable e) {
        try {
            java.io.StringWriter sw = new java.io.StringWriter();
            if (e != null) e.printStackTrace(new java.io.PrintWriter(sw));
            String line = new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.ROOT).format(new java.util.Date())
                    + "  FT8UA2.0 " + android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL + " Android " + android.os.Build.VERSION.RELEASE
                    + "\n" + what + "\n" + sw + "\n";
            byte[] old = read(c);
            byte[] add = line.getBytes("UTF-8");
            byte[] all;
            if (old != null && old.length < 200_000) { all = new byte[old.length + add.length]; System.arraycopy(old, 0, all, 0, old.length); System.arraycopy(add, 0, all, old.length, add.length); }
            else all = add;
            ContentResolver cr = c.getContentResolver();
            Uri col = MediaStore.Downloads.EXTERNAL_CONTENT_URI;
            cr.delete(col, MediaStore.MediaColumns.DISPLAY_NAME + "=? AND " + MediaStore.MediaColumns.RELATIVE_PATH + "=?", new String[]{"ft8ua2_crash.txt", "Download/FT8UA/"});
            ContentValues v = new ContentValues();
            v.put(MediaStore.MediaColumns.DISPLAY_NAME, "ft8ua2_crash.txt");
            v.put(MediaStore.MediaColumns.MIME_TYPE, "text/plain");
            v.put(MediaStore.MediaColumns.RELATIVE_PATH, "Download/FT8UA");
            Uri u = cr.insert(col, v);
            if (u == null) return;
            boolean ok = false;
            java.io.OutputStream o = null;
            try {
                o = cr.openOutputStream(u);
                if (o != null) { o.write(all); ok = true; }
            } finally { // потік закрито й на помилці; порожній запис у «Завантаженнях» не лишається
                if (o != null) try { o.close(); } catch (Throwable ce) { ok = false; }
                if (!ok) try { cr.delete(u, null, null); } catch (Throwable ignored) { }
            }
        } catch (Throwable ignored) { } // звіт падіння — найкраще, що можна; програма вже падає
    }

    static byte[] read(Context c) {
        android.database.Cursor q = null;
        try {
            ContentResolver cr = c.getContentResolver();
            Uri col = MediaStore.Downloads.EXTERNAL_CONTENT_URI;
            q = cr.query(col, new String[]{MediaStore.MediaColumns._ID}, MediaStore.MediaColumns.DISPLAY_NAME + "=? AND " + MediaStore.MediaColumns.RELATIVE_PATH + "=?", new String[]{"ft8ua2_crash.txt", "Download/FT8UA/"}, null);
            if (q == null || !q.moveToFirst()) return null;
            java.io.InputStream in = cr.openInputStream(android.content.ContentUris.withAppendedId(col, q.getLong(0)));
            if (in == null) return null;
            try {
                java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
                byte[] b = new byte[16384]; int n;
                while ((n = in.read(b)) > 0) o.write(b, 0, n);
                return o.toByteArray();
            } finally { try { in.close(); } catch (Throwable ignored) { } }
        } catch (Throwable e) { return null; } finally { if (q != null) q.close(); }
    }
}
