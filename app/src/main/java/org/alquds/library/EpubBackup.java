package org.alquds.library;

import android.util.JsonReader;
import android.util.JsonToken;
import android.util.JsonWriter;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.StringReader;
import java.io.StringWriter;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Versioned local EPUB reading-state backup. The backup contains no book text or filenames. */
final class EpubBackup {
    private static final String FORMAT = "org.alquds.library.epub-state";
    private static final int VERSION = 1;
    private static final int MAX_BYTES = 2 * 1024 * 1024;

    static final class BookState {
        final String id;
        final EpubLibrary.Position position;
        final List<EpubLibrary.Position> bookmarks;

        BookState(String id, EpubLibrary.Position position, List<EpubLibrary.Position> bookmarks) {
            this.id = id;
            this.position = position;
            this.bookmarks = bookmarks;
        }
    }

    private EpubBackup() {}

    static void write(List<BookState> books, OutputStream output) throws IOException {
        StringWriter payload = new StringWriter();
        try (JsonWriter json = new JsonWriter(payload)) {
            json.beginArray();
            for (BookState book : books) {
                EpubBook.checkInterrupted();
                json.beginObject();
                json.name("id").value(book.id);
                json.name("position");
                writePosition(json, book.position);
                json.name("bookmarks").beginArray();
                for (EpubLibrary.Position bookmark : book.bookmarks) writePosition(json, bookmark);
                json.endArray();
                json.endObject();
            }
            json.endArray();
        }
        StringWriter envelope = new StringWriter();
        try (JsonWriter json = new JsonWriter(envelope)) {
            json.beginObject()
                    .name("format").value(FORMAT)
                    .name("version").value(VERSION)
                    .name("sha256").value(hex(hash(payload.toString())))
                    .name("payload").value(payload.toString())
                    .endObject();
        }
        byte[] serialized = envelope.toString().getBytes(StandardCharsets.UTF_8);
        if (serialized.length > MAX_BYTES) throw new IOException("EPUB backup size limit");
        output.write(serialized);
        output.flush();
    }

    static List<BookState> read(InputStream input) throws IOException {
        ByteArrayOutputStream bounded = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int count;
        while ((count = input.read(buffer)) != -1) {
            EpubBook.checkInterrupted();
            if (count > MAX_BYTES - bounded.size()) throw new IOException("EPUB backup size limit");
            bounded.write(buffer, 0, count);
        }
        String document = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bounded.toByteArray())).toString();
        try (JsonReader json = new JsonReader(new StringReader(document))) {
            json.beginObject();
            field(json, "format");
            if (!FORMAT.equals(string(json))) throw new IOException("Invalid EPUB backup format");
            field(json, "version");
            if (number(json, VERSION) != VERSION) throw new IOException("Unsupported EPUB backup version");
            field(json, "sha256");
            String digest = string(json);
            field(json, "payload");
            String payload = string(json);
            json.endObject();
            if (json.peek() != JsonToken.END_DOCUMENT || !digest.matches("[a-f0-9]{64}")
                    || !MessageDigest.isEqual(digest.getBytes(StandardCharsets.US_ASCII),
                                              hex(hash(payload)).getBytes(StandardCharsets.US_ASCII))) {
                throw new IOException("Invalid EPUB backup integrity");
            }
            return readPayload(payload);
        } catch (IllegalStateException | NumberFormatException error) {
            throw new IOException("Invalid EPUB backup structure", error);
        }
    }

    private static List<BookState> readPayload(String payload) throws IOException {
        List<BookState> books = new ArrayList<>();
        Set<String> bookIds = new HashSet<>();
        try (JsonReader json = new JsonReader(new StringReader(payload))) {
            json.beginArray();
            while (json.hasNext()) {
                EpubBook.checkInterrupted();
                if (books.size() >= 256) throw new IOException("EPUB backup book limit");
                json.beginObject();
                field(json, "id");
                String id = string(json);
                if (!id.matches("[a-f0-9]{64}") || !bookIds.add(id)) throw new IOException("Invalid or duplicate EPUB book");
                field(json, "position");
                EpubLibrary.Position position = readPosition(json);
                field(json, "bookmarks");
                json.beginArray();
                List<EpubLibrary.Position> bookmarks = new ArrayList<>();
                Set<Long> positions = new HashSet<>();
                while (json.hasNext()) {
                    EpubLibrary.Position mark = readPosition(json);
                    long key = ((long) mark.chapter << 32) | mark.offset;
                    if (bookmarks.size() >= 128 || !positions.add(key)) throw new IOException("Invalid EPUB backup bookmarks");
                    bookmarks.add(mark);
                }
                json.endArray();
                json.endObject();
                books.add(new BookState(id, position, bookmarks));
            }
            json.endArray();
            if (json.peek() != JsonToken.END_DOCUMENT) throw new IOException("Trailing EPUB backup data");
        }
        return books;
    }

    private static void writePosition(JsonWriter json, EpubLibrary.Position position) throws IOException {
        json.beginArray().value(position.chapter).value(position.offset).endArray();
    }

    private static EpubLibrary.Position readPosition(JsonReader json) throws IOException {
        json.beginArray();
        EpubLibrary.Position position = new EpubLibrary.Position(number(json, 255), number(json, 120_000));
        json.endArray();
        return position;
    }

    private static void field(JsonReader json, String expected) throws IOException {
        if (!expected.equals(json.nextName())) throw new IOException("Unexpected EPUB backup field");
    }

    private static String string(JsonReader json) throws IOException {
        if (json.peek() != JsonToken.STRING) throw new IOException("Expected EPUB backup string");
        return json.nextString();
    }

    private static int number(JsonReader json, int max) throws IOException {
        if (json.peek() != JsonToken.NUMBER) throw new IOException("Expected EPUB backup number");
        String literal = json.nextString();
        if (!literal.matches("0|[1-9][0-9]{0,5}")) throw new IOException("Invalid EPUB backup number");
        int value = Integer.parseInt(literal);
        if (value > max) throw new IOException("EPUB backup number exceeds limit");
        return value;
    }

    private static byte[] hash(String payload) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(payload.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException(error);
        }
    }

    private static String hex(byte[] bytes) {
        char[] letters = "0123456789abcdef".toCharArray();
        char[] encoded = new char[bytes.length * 2];
        for (int i = 0; i < bytes.length; i++) {
            int value = bytes[i] & 255;
            encoded[i * 2] = letters[value >>> 4];
            encoded[i * 2 + 1] = letters[value & 15];
        }
        return new String(encoded);
    }
}
