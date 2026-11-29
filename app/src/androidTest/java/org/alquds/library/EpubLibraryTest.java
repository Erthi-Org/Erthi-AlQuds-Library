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
