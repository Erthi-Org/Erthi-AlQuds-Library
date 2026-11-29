package org.alquds.library;

import android.app.Instrumentation;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.pdf.PdfDocument;
import android.os.Build;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.TextView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.Test;
import org.junit.runner.RunWith;

import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class PdfTextSearchTest {
    private final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();

    @Test public void searchesNativePdfTextAndKeepsOlderDevicesOnImageRendering() throws Exception {
        Context context = instrumentation.getTargetContext();
        try (LocalPdfStore store = new LocalPdfStore(context)) {
            String title = "Searchable synthetic PDF";
            String id = store.importPdf(new ByteArrayInputStream(PdfFixtures.twoPages()), title).id;
            try {
                if (Build.VERSION.SDK_INT >= 35) {
                    PdfTextSearch matches = IsolatedPdfRenderer.search(context, store.file(id), "PDF test, page 2");
                    assertArrayEquals(new int[]{1}, matches.pages);
                    assertTrue(matches.snippets.get(0).contains("page 2"));
                    assertTrue(matches.hasText);
                    assertFalse(matches.partial);
                    assertEquals(0, IsolatedPdfRenderer.search(context, store.file(id), "nonexistent").pages.length);
                    assertImageOnly(context, store);
                } else {
                    try {
                        IsolatedPdfRenderer.search(context, store.file(id), "PDF");
                        fail("The old renderer must not load the text API");
                    } catch (IOException expected) {
                        assertTrue(expected.getMessage().contains("Android 15"));
                    }
                }
                try (ActivityScenario<LocalPdfActivity> activity = ActivityScenario.launch(LocalPdfActivity.class)) {
                    await(activity, title + " — 2 صفحة", true);
                    activity.onActivity(view -> click(view.findViewById(android.R.id.content), title + " — 2 صفحة"));
                    await(activity, "الصفحة 1 من 2", true);
                    String button = context.getString(R.string.pdf_text_search);
                    if (Build.VERSION.SDK_INT >= 35) {
                        await(activity, button, true);
                        activity.onActivity(view -> click(view.findViewById(android.R.id.content), button));
                        Bundle input = new Bundle();
                        input.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "page 2");
                        performWindowAction(context.getString(R.string.pdf_text_query),
                                AccessibilityNodeInfo.ACTION_SET_TEXT, input);
                        performWindowAction(context.getString(R.string.epub_find), AccessibilityNodeInfo.ACTION_CLICK, null);
                        waitForWindowText("Local PDF test");
                        captureSearch();
                        performWindowAction("Local PDF test", AccessibilityNodeInfo.ACTION_CLICK, null);
                        await(activity, "الصفحة 2 من 2", true);
                    } else {
                        await(activity, button, false);
                    }
                }
            } finally {
                store.delete(id);
            }
        }
    }

    private void assertImageOnly(Context context, LocalPdfStore store) throws Exception {
        byte[] content;
        PdfDocument pdf = new PdfDocument();
        try (ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
            PdfDocument.Page page = pdf.startPage(new PdfDocument.PageInfo.Builder(100, 100, 1).create());
            Canvas canvas = page.getCanvas();
            canvas.drawColor(Color.GREEN);
            pdf.finishPage(page);
            pdf.writeTo(bytes);
            content = bytes.toByteArray();
        } finally {
            pdf.close();
        }
        String id = store.importPdf(new ByteArrayInputStream(content), "Synthetic graphic without text").id;
        try {
            PdfTextSearch empty = IsolatedPdfRenderer.search(context, store.file(id), "Anything");
            assertFalse(empty.hasText);
            assertFalse(empty.partial);
            assertEquals(0, empty.pages.length);
        } finally {
            store.delete(id);
        }
    }

    private void captureSearch() throws IOException {
        instrumentation.waitForIdleSync();
        try (ParcelFileDescriptor screen = instrumentation.getUiAutomation().executeShellCommand(
                "screencap -p /data/local/tmp/alquds-pdf-text-search.png");
             InputStream output = new ParcelFileDescriptor.AutoCloseInputStream(screen)) {
            byte[] bytes = new byte[1024];
            while (output.read(bytes) != -1) { /* Wait for screencap. */ }
        }
    }

    private void waitForWindowText(String label) { performWindowAction(label, 0, null); }

    private void performWindowAction(String label, int action, Bundle values) {
        long deadline = SystemClock.uptimeMillis() + 15000;
        while (SystemClock.uptimeMillis() < deadline) {
            AccessibilityNodeInfo root = instrumentation.getUiAutomation().getRootInActiveWindow();
            if (root != null) {
                for (AccessibilityNodeInfo match : root.findAccessibilityNodeInfosByText(label)) {
                    if (action == 0) return;
                    AccessibilityNodeInfo candidate = match;
                    if (action == AccessibilityNodeInfo.ACTION_CLICK) {
                        // The input dialog title also contains “Search”. Select only a button there.
                        if (label.equals(instrumentation.getTargetContext().getString(R.string.epub_find))
                                && !"android.widget.Button".contentEquals(match.getClassName())) continue;
                        while (candidate != null && !candidate.isClickable()) candidate = candidate.getParent();
                    }
                    if (candidate != null && candidate.performAction(action, values)) return;
                }
            }
            SystemClock.sleep(50);
        }
        fail("Missing PDF search dialog action: " + label);
    }

    private static void await(ActivityScenario<LocalPdfActivity> activity, String text, boolean expected) {
        AtomicBoolean found = new AtomicBoolean();
        long deadline = SystemClock.uptimeMillis() + 15000;
        while (SystemClock.uptimeMillis() < deadline) {
            activity.onActivity(view -> found.set(find(view.findViewById(android.R.id.content), text) != null));
            if (found.get() == expected) return;
            SystemClock.sleep(50);
        }
        fail("PDF UI state did not match " + text);
    }

    private static void click(View root, String label) {
        TextView button = find(root, label);
        assertTrue(button instanceof Button);
        assertTrue(button.performClick());
    }

    private static TextView find(View input, String text) {
        if (input instanceof TextView && text.contentEquals(((TextView) input).getText())) return (TextView) input;
        if (input instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) input;
            for (int index = 0; index < group.getChildCount(); index++) {
                TextView result = find(group.getChildAt(index), text);
                if (result != null) return result;
            }
        }
        return null;
    }
}
