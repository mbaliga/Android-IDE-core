package dev.fonebrew.backup;

import android.database.Cursor;
import android.database.MatrixCursor;
import android.os.CancellationSignal;
import android.os.ParcelFileDescriptor;
import android.provider.DocumentsContract.Document;
import android.provider.DocumentsContract.Root;
import android.provider.DocumentsProvider;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;

/**
 * One folder, served the way a file app serves one. Java on purpose: it runs in the test package's own
 * process, and the Kotlin library is only in the app's.
 */
public class SomeFolder extends DocumentsProvider {
    static final String ROOT = "root";
    private static final String[] COLUMNS = {Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE, Document.COLUMN_FLAGS};

    private File dir() {
        File d = new File(getContext().getFilesDir(), "folder");
        d.mkdirs();
        return d;
    }

    private File file(String id) throws FileNotFoundException {
        if (ROOT.equals(id)) return dir();
        File f = new File(dir(), id);
        if (!f.exists()) throw new FileNotFoundException(id);
        return f;
    }

    private void row(MatrixCursor c, String id, File f) {
        boolean root = ROOT.equals(id);
        c.addRow(new Object[] {
            id, root ? "Copies" : f.getName(), root ? Document.MIME_TYPE_DIR : "application/zip", f.length(),
            root ? Document.FLAG_DIR_SUPPORTS_CREATE : Document.FLAG_SUPPORTS_WRITE | Document.FLAG_SUPPORTS_DELETE});
    }

    @Override public boolean onCreate() { return true; }

    @Override public Cursor queryRoots(String[] projection) {
        return new MatrixCursor(new String[] {Root.COLUMN_ROOT_ID, Root.COLUMN_DOCUMENT_ID, Root.COLUMN_TITLE, Root.COLUMN_FLAGS, Root.COLUMN_ICON});
    }

    // The columns come back in this order whatever was asked for, so ask for one at a time or by name.
    @Override public Cursor queryDocument(String id, String[] projection) throws FileNotFoundException {
        MatrixCursor all = new MatrixCursor(COLUMNS);
        row(all, id, file(id));
        return only(all, projection);
    }

    @Override public Cursor queryChildDocuments(String parent, String[] projection, String sort) {
        MatrixCursor all = new MatrixCursor(COLUMNS);
        for (File f : dir().listFiles()) row(all, f.getName(), f);
        return only(all, projection);
    }

    private static Cursor only(MatrixCursor all, String[] projection) {
        if (projection == null) return all;
        MatrixCursor c = new MatrixCursor(projection);
        while (all.moveToNext()) {
            Object[] r = new Object[projection.length];
            for (int i = 0; i < r.length; i++) {
                int at = all.getColumnIndex(projection[i]);
                r[i] = at < 0 ? null : all.getString(at);
            }
            c.addRow(r);
        }
        return c;
    }

    @Override public boolean isChildDocument(String parent, String id) { return ROOT.equals(parent); }

    @Override public String createDocument(String parent, String type, String name) throws FileNotFoundException {
        File f = new File(dir(), name);
        for (int n = 1; f.exists(); n++) f = new File(dir(), name.replace(".zip", " (" + n + ").zip"));
        try {
            f.createNewFile();
        } catch (IOException e) {
            throw new FileNotFoundException(e.getMessage());
        }
        return f.getName();
    }

    @Override public void deleteDocument(String id) throws FileNotFoundException { file(id).delete(); }

    @Override public ParcelFileDescriptor openDocument(String id, String mode, CancellationSignal signal) throws FileNotFoundException {
        return ParcelFileDescriptor.open(file(id), ParcelFileDescriptor.parseMode(mode));
    }
}
