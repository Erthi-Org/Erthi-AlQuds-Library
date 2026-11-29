package org.alquds.library;

import android.content.Context;
import android.os.SystemClock;
import android.util.Log;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.util.Map;
import java.util.UUID;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class EpubLibraryTest {
    private Context context;
    private String name;
    private EpubLibrary library;

    @Before public void setup() {
        context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        name = "epub-test-" + UUID.randomUUID();
        library = new EpubLibrary(context, name);
    }

    @After public void clean() {
        library.close();
        context.deleteDatabase(name + ".db");
        File dir = new File(context.getNoBackupFilesDir(), name);
        File[] files = dir.listFiles();
        if (files != null) for (File file : files) file.delete();
        dir.delete();
    }

    @Test public void epub2And3ResolveNavigationAndOmitActiveContent() throws Exception {
        for (boolean epub3 : new boolean[]{false, true}) {
            EpubBook book = library.read(install(EpubFixtures.book(epub3)));
            assertEquals("ar", book.language);
            assertEquals("مؤلف تجريبي", book.author);
            assertEquals("باب عربي", book.chapters.get(0).title);
            assertEquals("Latin chapter", book.chapters.get(1).title);
            assertTrue(book.chapters.get(0).text.contains("قِرَاءَةٌ، عَرَبِيَّةٌ"));
            assertFalse(book.chapters.get(0).text.contains("IGNORE"));
            assertTrue(book.chapters.get(1).text.contains("Independent Latin text."));
            EpubSearch.Match match = EpubSearch.find(book, "قراءة عربية").get(0);
            assertEquals(0, match.chapter);
            assertTrue(match.snippet.contains("قِرَاءَةٌ"));
            assertEquals(1, EpubSearch.find(book, "latin TEXT").get(0).chapter);
            assertTrue(EpubSearch.find(book, "missing phrase").isEmpty());
        }
    }

    @Test public void persistsBookmarksAndReadingPositionAndDeduplicates() throws Exception {
        Map<String, String> book = EpubFixtures.book(true);
        String id = install(book);
        EpubLibrary.Position saved = new EpubLibrary.Position(1, 17);
        library.savePosition(id, saved);
        library.addBookmark(id, saved);
        library.addBookmark(id, saved);
        library.close();
        library = new EpubLibrary(context, name);
        assertEquals(id, install(book));
        assertEquals(1, library.list().size());
        assertEquals(17, library.entry(id).offset);
        assertEquals(1, library.entry(id).chapter);
        assertEquals(1, library.bookmarks(id).size());
        assertEquals(17, library.bookmarks(id).get(0).offset);
        library.delete(id);
        assertTrue(library.list().isEmpty());
        assertTrue(library.bookmarks(id).isEmpty());
    }

    @Test public void reimportRepairsMissingPrivateCopyAndPreservesReadingState() throws Exception {
        Map<String, String> original = EpubFixtures.book(true);
        String id = install(original);
        EpubLibrary.Position saved = new EpubLibrary.Position(1, 8);
        library.savePosition(id, saved);
        library.addBookmark(id, saved);
        assertTrue(new File(context.getNoBackupFilesDir(), name + "/" + id + ".epub").delete());
        assertEquals(id, install(original));
        assertEquals(2, library.read(id).chapters.size());
        assertEquals(1, library.list().size());
        assertEquals(8, library.entry(id).offset);
        assertEquals(8, library.bookmarks(id).get(0).offset);
    }

    @Test public void rejectsPathsOutsideArchiveAndProtectedPackagesWithoutLosingBooks() throws Exception {
        String retained = install(EpubFixtures.book(true));
        Map<String, String> unsafe = EpubFixtures.book(true);
        unsafe.put("../outside.xhtml", "synthetic");
        reject(unsafe);
        unsafe = EpubFixtures.book(true);
        unsafe.put("OPS/package.opf", unsafe.get("OPS/package.opf").replace("chapters/one.xhtml", "%2e%2e/%2e%2e/path.xhtml"));
        reject(unsafe);
        unsafe = EpubFixtures.book(true);
        unsafe.put("META-INF/encryption.xml", "<encrypted/>");
        reject(unsafe);
        assertEquals(retained, library.list().get(0).id);
        assertEquals(1, library.list().size());
    }

    @Test public void rejectsInternalDtdAndOverLimitMember() throws Exception {
        Map<String, String> unsafe = EpubFixtures.book(true);
        unsafe.put("OPS/chapters/one.xhtml", "<!DOCTYPE html [<!ENTITY example 'marker'>]>" + EpubFixtures.xhtml("<p>Text</p>"));
        reject(unsafe);
        unsafe = EpubFixtures.book(true);
        unsafe.put("OPS/chapters/one.xhtml", new String(new char[520 * 1024]).replace('\0', 'a'));
        reject(unsafe);
        assertTrue(library.list().isEmpty());
    }

    @Test public void measuresOpenAndSearchOnSyntheticMultiChapterBook() throws Exception {
        Map<String, String> source = EpubFixtures.book(true);
        StringBuilder body = new StringBuilder("<h1>عنوان</h1>");
        for (int i = 0; i < 2000; i++) body.append("<p>فقرة عربية تجريبية ").append(i).append("</p>");
        source.put("OPS/chapters/one.xhtml", EpubFixtures.xhtml(body.toString()));
        source.put("OPS/chapters/two words.xhtml", EpubFixtures.xhtml(body.toString()));
        String id = install(source);
        long start = SystemClock.elapsedRealtimeNanos();
        EpubBook book = library.read(id);
        long opened = SystemClock.elapsedRealtimeNanos();
        assertEquals(2, EpubSearch.find(book, "عربية تجريبية 1999").size());
        long searched = SystemClock.elapsedRealtimeNanos();
        Log.i("AlQudsEpubTiming", "paragraphs=4000 openMs=" + (opened - start) / 1_000_000d
                + " searchMs=" + (searched - opened) / 1_000_000d);
    }

    @Test public void exportsAndRestoresStateOnlyForMatchingBooks() throws Exception {
        String restored = install(EpubFixtures.book(true));
        String unaffected = install(EpubFixtures.book(false));
        EpubLibrary.Position position = new EpubLibrary.Position(1, 12);
        library.savePosition(restored, position);
        library.addBookmark(restored, position);
        java.io.ByteArrayOutputStream exported = new java.io.ByteArrayOutputStream();
        library.exportState(exported);
        library.delete(unaffected);
        library.savePosition(restored, new EpubLibrary.Position(0, 0));
        library.removeBookmark(restored, position);
        EpubLibrary.Position local = new EpubLibrary.Position(0, 8);
        library.addBookmark(restored, local);

        byte[] bytes = exported.toByteArray();
        assertFalse(new String(bytes, java.nio.charset.StandardCharsets.UTF_8).contains("مؤلف تجريبي"));
        assertEquals(1, library.restoreState(new ByteArrayInputStream(bytes)));
        assertEquals(1, library.restoreState(new ByteArrayInputStream(bytes)));
        assertEquals(1, library.list().size());
        assertEquals(12, library.entry(restored).offset);
        assertEquals(1, library.entry(restored).chapter);
        assertEquals(2, library.bookmarks(restored).size());
    }

    @Test public void rejectsBadIntegrityAndInvalidPositionWithoutChangingExistingBooks() throws Exception {
        String first = install(EpubFixtures.book(true));
        String second = install(EpubFixtures.book(false));
        EpubLibrary.Position current = new EpubLibrary.Position(0, 3);
        library.savePosition(first, current);
        java.io.ByteArrayOutputStream invalidPosition = new java.io.ByteArrayOutputStream();
        EpubBackup.write(java.util.Arrays.asList(
                new EpubBackup.BookState(first, new EpubLibrary.Position(1, 10), java.util.Collections.emptyList()),
                new EpubBackup.BookState(second, new EpubLibrary.Position(29, 0), java.util.Collections.emptyList())),
                invalidPosition);
        byte[] invalid = invalidPosition.toByteArray();
        rejectRestore(invalid);
        byte[] damaged = invalid.clone();
        String doc = new String(damaged, java.nio.charset.StandardCharsets.UTF_8);
        int checksumMarker = doc.indexOf("\"sha256\":\"") + 10;
        assertTrue(checksumMarker >= 10);
        damaged[checksumMarker] = damaged[checksumMarker] == '0' ? (byte) '1' : (byte) '0';
        rejectRestore(damaged);
        rejectRestore(java.util.Arrays.copyOf(invalid, invalid.length / 2));

        java.io.ByteArrayOutputStream duplicate = new java.io.ByteArrayOutputStream();
        EpubBackup.BookState record = new EpubBackup.BookState(first, current, java.util.Collections.emptyList());
        EpubBackup.write(java.util.Arrays.asList(record, record), duplicate);
        rejectRestore(duplicate.toByteArray());
        assertEquals(0, library.entry(first).chapter);
        assertEquals(3, library.entry(first).offset);
        assertEquals(0, library.entry(second).offset);
        assertTrue(library.bookmarks(first).isEmpty());
    }

    @Test public void rollsBackEarlierUpdatesWhenBookmarkMergeExceedsLimit() throws Exception {
        String first = install(EpubFixtures.book(true));
        Map<String, String> large = EpubFixtures.book(false);
        large.put("OPS/chapters/one.xhtml", EpubFixtures.xhtml("<p>"
                + new String(new char[260]).replace((char) 0, 'x') + "</p>"));
        String second = install(large);
        java.util.List<EpubLibrary.Position> full = new java.util.ArrayList<>();
        EpubLibrary.Position initial = new EpubLibrary.Position(0, 0);
        for (int offset = 0; offset < 128; offset++) full.add(new EpubLibrary.Position(0, offset));
        java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
        EpubBackup.write(java.util.Collections.singletonList(new EpubBackup.BookState(second, initial, full)), bytes);
        assertEquals(1, library.restoreState(new ByteArrayInputStream(bytes.toByteArray())));
        bytes.reset();
        EpubLibrary.Position incoming = new EpubLibrary.Position(0, 130);
        EpubBackup.write(java.util.Arrays.asList(
                new EpubBackup.BookState(first, new EpubLibrary.Position(1, 10), java.util.Collections.emptyList()),
                new EpubBackup.BookState(second, incoming, java.util.Collections.singletonList(incoming))), bytes);
        rejectRestore(bytes.toByteArray());
        assertEquals(0, library.entry(first).chapter);
        assertEquals(0, library.entry(first).offset);
        assertEquals(0, library.entry(second).offset);
        assertEquals(128, library.bookmarks(second).size());
    }

    private void rejectRestore(byte[] bytes) throws Exception {
        try {
            library.restoreState(new ByteArrayInputStream(bytes));
            fail("Invalid EPUB backup was restored");
        } catch (IOException expected) {
            assertEquals(2, library.list().size());
        }
    }

    private String install(Map<String, String> entries) throws Exception {
        return library.importBook(new ByteArrayInputStream(EpubFixtures.archive(entries)), "test.epub");
    }

    private void reject(Map<String, String> entries) throws Exception {
        try {
            install(entries);
            fail("An invalid EPUB was imported");
        } catch (IOException expected) {
            File[] staged = new File(context.getNoBackupFilesDir(), name).listFiles((dir, value) -> value.endsWith(".part"));
            assertNotNull(staged);
            assertEquals(0, staged.length);
        }
    }
}
