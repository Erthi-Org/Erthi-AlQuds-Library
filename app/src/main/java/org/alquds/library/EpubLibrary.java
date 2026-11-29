package org.alquds.library;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

final class EpubLibrary extends SQLiteOpenHelper {
    private static final Object LOCK = new Object();
    private static final long MAX_LIBRARY_BYTES = 256L * 1024 * 1024;
    private static final int MAX_BOOKS = 256;
    private final File directory;

    static final class Entry {
        final String id, title, author;
        final int chapter, offset;

        Entry(Cursor cursor) {
            id = cursor.getString(0);
            title = cursor.getString(1);
            author = cursor.getString(2);
            chapter = cursor.getInt(3);
            offset = cursor.getInt(4);
        }
    }

    static final class Position {
        final int chapter, offset;

        Position(int chapter, int offset) {
            this.chapter = chapter;
            this.offset = offset;
        }
    }

    EpubLibrary(Context context) {
        this(context, "local-epubs");
    }

    EpubLibrary(Context context, String name) {
        super(context, name + ".db", null, 1);
        directory = new File(context.getNoBackupFilesDir(), name);
    }

    @Override public void onConfigure(SQLiteDatabase database) {
        database.setForeignKeyConstraintsEnabled(true);
    }

    @Override public void onCreate(SQLiteDatabase database) {
        database.execSQL("CREATE TABLE books(id TEXT PRIMARY KEY,title TEXT NOT NULL,author TEXT NOT NULL,"
                + "chapter INTEGER NOT NULL DEFAULT 0,offset INTEGER NOT NULL DEFAULT 0)");
        database.execSQL("CREATE TABLE bookmarks(book_id TEXT NOT NULL REFERENCES books(id) ON DELETE CASCADE,"
                + "chapter INTEGER NOT NULL,offset INTEGER NOT NULL,PRIMARY KEY(book_id,chapter,offset))");
    }

    @Override public void onUpgrade(SQLiteDatabase database, int from, int to) {
        throw new IllegalStateException("Unsupported EPUB schema upgrade");
    }

    List<Entry> list() {
        List<Entry> result = new ArrayList<>();
        try (Cursor rows = getReadableDatabase().rawQuery(
                "SELECT id,title,author,chapter,offset FROM books ORDER BY title,id", null)) {
            while (rows.moveToNext()) result.add(new Entry(rows));
        }
        return result;
    }

    Entry entry(String id) throws IOException {
        file(id);
        try (Cursor row = getReadableDatabase().rawQuery(
                "SELECT id,title,author,chapter,offset FROM books WHERE id=?", new String[]{id})) {
            if (!row.moveToFirst()) throw new IOException("EPUB record missing");
            return new Entry(row);
        }
    }

    EpubBook read(String id) throws IOException {
        synchronized (LOCK) {
            return EpubBook.read(file(entry(id).id));
        }
    }

    String importBook(InputStream source, String fallbackTitle) throws IOException {
        synchronized (LOCK) {
            SQLiteDatabase database = getWritableDatabase();
            File[] contents = prepareDirectory(database);
            long used = 0;
            int count = 0;
            for (File stored : contents) {
                used += stored.length();
                count++;
            }
            if (count >= MAX_BOOKS) throw new IOException("EPUB library book limit");
            long available = Math.min(MAX_LIBRARY_BYTES - used, directory.getUsableSpace() - 16L * 1024 * 1024);
            long allowed = Math.min(EpubBook.MAX_FILE_BYTES, available);
            if (allowed <= 0) throw new IOException("EPUB library limit");
            File pending = File.createTempFile("epub-", ".part", directory);
            try {
                String id = copy(source, pending, allowed);
                File destination = file(id);
                if (destination.isFile()) return entry(id).id;
                EpubBook book = EpubBook.read(pending);
                ContentValues row = new ContentValues();
                row.put("id", id);
                row.put("title", book.title.isEmpty() ? safeTitle(fallbackTitle) : book.title);
                row.put("author", book.author);
                boolean replaceMissingCopy;
                try (Cursor existing = database.rawQuery("SELECT 1 FROM books WHERE id=?", new String[]{id})) {
                    replaceMissingCopy = existing.moveToFirst();
                }
                if (!pending.renameTo(destination)) throw new IOException("Cannot commit EPUB copy");
                try {
                    // Reimporting matching bytes also repairs a missing private copy without
                    // resetting its reading state or bookmarks.
                    if (!replaceMissingCopy) database.insertOrThrow("books", null, row);
                } catch (RuntimeException failure) {
                    destination.delete();
                    throw failure;
                }
                return id;
            } finally {
                pending.delete();
            }
        }
    }

    private File[] prepareDirectory(SQLiteDatabase database) throws IOException {
        if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException("EPUB storage unavailable");
        File[] files = directory.listFiles();
        if (files == null) throw new IOException("EPUB storage unavailable");
        List<File> retained = new ArrayList<>();
        for (File candidate : files) {
            String name = candidate.getName();
            if (name.startsWith("epub-") && name.endsWith(".part")) {
                if (!candidate.delete()) throw new IOException("Cannot clean staged EPUB");
            } else if (name.matches("[a-f0-9]{64}\\.epub")) {
                String id = name.substring(0, 64);
                try (Cursor row = database.rawQuery("SELECT 1 FROM books WHERE id=?", new String[]{id})) {
                    if (row.moveToFirst()) retained.add(candidate);
                    else if (!candidate.delete()) throw new IOException("Cannot clean orphaned EPUB");
                }
            }
        }
        return retained.toArray(new File[0]);
    }

    private static String copy(InputStream source, File destination, long limit) throws IOException {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
        try (FileOutputStream output = new FileOutputStream(destination)) {
            long used = 0;
            byte[] buffer = new byte[8192];
            int read;
            while ((read = source.read(buffer)) != -1) {
                EpubBook.checkInterrupted();
                if (read > limit - used) throw new IOException("EPUB file limit");
                output.write(buffer, 0, read);
                digest.update(buffer, 0, read);
                used += read;
            }
            output.getFD().sync();
        }
        StringBuilder id = new StringBuilder(64);
        for (byte value : digest.digest()) id.append(String.format(Locale.ROOT, "%02x", value & 0xff));
        return id.toString();
    }

    private static String safeTitle(String value) {
        String title = value == null ? "" : value.replaceAll("[\\p{Cntrl}\\u202A-\\u202E\\u2066-\\u2069]", " ").trim();
        return title.isEmpty() ? "EPUB" : title.substring(0, Math.min(180, title.length()));
    }

    private File file(String id) throws IOException {
        if (id == null || !id.matches("[a-f0-9]{64}")) throw new IOException("Invalid EPUB ID");
        return new File(directory, id + ".epub");
    }

    void savePosition(String id, Position position) {
        ContentValues values = new ContentValues();
        values.put("chapter", position.chapter);
        values.put("offset", position.offset);
        getWritableDatabase().update("books", values, "id=?", new String[]{id});
    }

    List<Position> bookmarks(String id) {
        List<Position> result = new ArrayList<>();
        try (Cursor rows = getReadableDatabase().rawQuery(
                "SELECT chapter,offset FROM bookmarks WHERE book_id=? ORDER BY chapter,offset", new String[]{id})) {
            while (rows.moveToNext()) result.add(new Position(rows.getInt(0), rows.getInt(1)));
        }
        return result;
    }

    void addBookmark(String id, Position position) throws IOException {
        SQLiteDatabase database = getWritableDatabase();
        database.beginTransaction();
        try {
            addBookmark(database, id, position);
            database.setTransactionSuccessful();
        } finally {
            database.endTransaction();
        }
    }

    private void addBookmark(SQLiteDatabase database, String id, Position position) throws IOException {
        try (Cursor existing = database.rawQuery(
                "SELECT 1 FROM bookmarks WHERE book_id=? AND chapter=? AND offset=?",
                new String[]{id, Integer.toString(position.chapter), Integer.toString(position.offset)})) {
            if (existing.moveToFirst()) return;
        }
        try (Cursor marks = database.rawQuery("SELECT COUNT(*) FROM bookmarks WHERE book_id=?", new String[]{id})) {
            if (marks.moveToFirst() && marks.getInt(0) >= 128) throw new IOException("EPUB bookmark limit");
        }
        ContentValues values = new ContentValues();
        values.put("book_id", id);
        values.put("chapter", position.chapter);
        values.put("offset", position.offset);
        database.insertWithOnConflict("bookmarks", null, values, SQLiteDatabase.CONFLICT_IGNORE);
    }

    void removeBookmark(String id, Position position) {
        getWritableDatabase().delete("bookmarks", "book_id=? AND chapter=? AND offset=?",
                new String[]{id, Integer.toString(position.chapter), Integer.toString(position.offset)});
    }

    void exportState(OutputStream destination) throws IOException {
        SQLiteDatabase database = getReadableDatabase();
        List<EpubBackup.BookState> snapshot = new ArrayList<>();
        database.beginTransaction();
        try {
            for (Entry book : list()) {
                snapshot.add(new EpubBackup.BookState(book.id, new Position(book.chapter, book.offset),
                        bookmarks(book.id)));
            }
            database.setTransactionSuccessful();
        } finally {
            database.endTransaction();
        }
        EpubBackup.write(snapshot, destination);
    }

    int restoreState(InputStream source) throws IOException {
        List<EpubBackup.BookState> records = EpubBackup.read(source);
        synchronized (LOCK) {
            List<EpubBackup.BookState> matching = new ArrayList<>();
            for (EpubBackup.BookState record : records) {
                EpubBook.checkInterrupted();
                File stored = file(record.id);
                if (!stored.isFile()) continue;
                try (Cursor row = getReadableDatabase().rawQuery("SELECT 1 FROM books WHERE id=?",
                        new String[]{record.id})) {
                    if (!row.moveToFirst()) continue;
                }
                EpubBook book = EpubBook.read(stored);
                validatePosition(book, record.position);
                for (Position mark : record.bookmarks) validatePosition(book, mark);
                matching.add(record);
            }
            SQLiteDatabase database = getWritableDatabase();
            database.beginTransaction();
            try {
                for (EpubBackup.BookState record : matching) {
                    EpubBook.checkInterrupted();
                    savePosition(record.id, record.position);
                    for (Position mark : record.bookmarks) addBookmark(database, record.id, mark);
                }
                database.setTransactionSuccessful();
            } finally {
                database.endTransaction();
            }
            return matching.size();
        }
    }

    private static void validatePosition(EpubBook book, Position position) throws IOException {
        if (position.chapter >= book.chapters.size()
                || position.offset > book.chapters.get(position.chapter).text.length()) {
            throw new IOException("EPUB backup position outside book");
        }
    }

    void delete(String id) throws IOException {
        synchronized (LOCK) {
            File privateCopy = file(id);
            SQLiteDatabase db = getWritableDatabase();
            db.delete("books", "id=?", new String[]{id});
            if (privateCopy.exists() && !privateCopy.delete()) throw new IOException("Cannot remove private EPUB copy");
        }
    }
}
