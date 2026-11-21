package ua.ft8ua.android;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;

/**
 * Автооновлення (п. 20): віддає вікну встановлення Android лише перевірений ядром APK з теки «update» (тільки читання,
 * без експорту — доступ лише за тимчасовим дозволом з Intent). Перевірку SHA-256 і рішення «встановлювати» робить ядро (Updater).
 */
public final class UpdateProvider extends ContentProvider {
    static final String AUTH = "ua.ft8ua.update";

    /** Та сама тека, що Updater.dir(): дані програми (батьківська тека кешу) / update. */
    static File dir(android.content.Context c) {
        File k = c.getExternalCacheDir();
        if (k == null) k = c.getCacheDir();
        return new File(k.getParentFile(), "update");
    }

    static Uri uri(File f) { return Uri.parse("content://" + AUTH + "/" + Uri.encode(f.getName())); }

    File file(Uri u) throws FileNotFoundException {
        String n = u.getLastPathSegment();
        if (n == null || !n.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,79}\\.apk")) throw new FileNotFoundException("bad name");
        File f = new File(dir(getContext()), n);
        if (!f.isFile()) throw new FileNotFoundException(n);
        return f;
    }

    public boolean onCreate() { return true; }
    public String getType(Uri u) { return "application/vnd.android.package-archive"; }

    public ParcelFileDescriptor openFile(Uri u, String mode) throws FileNotFoundException {
        if (mode != null && !mode.equals("r")) throw new FileNotFoundException("read only");
        return ParcelFileDescriptor.open(file(u), ParcelFileDescriptor.MODE_READ_ONLY);
    }

    public Cursor query(Uri u, String[] proj, String sel, String[] args, String sort) {
        try {
            File f = file(u);
            MatrixCursor c = new MatrixCursor(new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE});
            c.addRow(new Object[]{f.getName(), f.length()});
            return c;
        } catch (FileNotFoundException e) { return null; }
    }

    public Uri insert(Uri u, ContentValues v) { throw new UnsupportedOperationException(); }
    public int delete(Uri u, String s, String[] a) { throw new UnsupportedOperationException(); }
    public int update(Uri u, ContentValues v, String s, String[] a) { throw new UnsupportedOperationException(); }
}
