package org.alquds.library;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;

public final class EpubFixtureProvider extends ContentProvider {
    static final Uri URI = Uri.parse("content://org.alquds.library.test.epub-fixture/book");

    @Override public boolean onCreate() { return true; }
    @Override public String getType(Uri uri) { return URI.equals(uri) ? "application/epub+zip" : null; }

    @Override public Cursor query(Uri uri, String[] projection, String selection, String[] args, String order) {
        MatrixCursor result = new MatrixCursor(new String[]{OpenableColumns.DISPLAY_NAME});
        if (URI.equals(uri)) result.addRow(new Object[]{"synthetic.epub"});
        return result;
    }

    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (!URI.equals(uri) || !"r".equals(mode)) throw new FileNotFoundException();
        File fixture = new File(getContext().getCacheDir(), "synthetic.epub");
        try (FileOutputStream stream = new FileOutputStream(fixture)) {
            stream.write(EpubFixtures.archive(EpubFixtures.book(true)));
        } catch (IOException error) {
            throw new FileNotFoundException("Could not write the EPUB fixture");
        }
        return ParcelFileDescriptor.open(fixture, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri uri, ContentValues values, String selection, String[] args) { return 0; }
    @Override public int delete(Uri uri, String selection, String[] args) {
        return URI.equals(uri) && new File(getContext().getCacheDir(), "synthetic.epub").delete() ? 1 : 0;
    }
}
