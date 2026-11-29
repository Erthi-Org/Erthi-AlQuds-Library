package org.alquds.library;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.TextView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import java.io.InputStream;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.Test;
import org.junit.runner.RunWith;

import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class EpubActivityTest {
    @Test public void importsFromContentProviderAndResumesAcrossRecreationAndRelaunch() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        SharedPreferences settings = context.getSharedPreferences("epub-reader", Context.MODE_PRIVATE);
        boolean hadTheme = settings.contains("dark");
        boolean oldTheme = settings.getBoolean("dark", true);
        assertTrue(settings.edit().putBoolean("dark", true).commit());
        try (EpubLibrary library = new EpubLibrary(context)) {
            String id = null;
            try {
                try (ActivityScenario<EpubActivity> scenario = ActivityScenario.launch(EpubActivity.class)) {
                    await(scenario, context.getString(R.string.epub_empty));
                    await(scenario, context.getString(R.string.epub_export_state));
                    await(scenario, context.getString(R.string.epub_restore_state));
                    capture("epub-state-shelf");
                    scenario.onActivity(activity -> activity.onActivityResult(62, Activity.RESULT_OK,
                            new Intent().setData(EpubFixtureProvider.URI)));
                    await(scenario, "قِرَاءَةٌ، عَرَبِيَّةٌ فِي القُدس.");
                    id = library.list().get(0).id;
                    assertEquals(1, context.getContentResolver().delete(EpubFixtureProvider.URI, null, null));
                    capture("epub-dark");
                    String next = context.getString(R.string.epub_next);
                    scenario.onActivity(activity -> click(activity, next));
                    await(scenario, "Independent Latin text.");
                    assertTrue(settings.edit().putBoolean("dark", false).commit());
                    scenario.recreate();
                    await(scenario, "Independent Latin text.");
                    capture("epub-light");
                }
                try (ActivityScenario<EpubActivity> scenario = ActivityScenario.launch(EpubActivity.class)) {
                    String title = "كتاب EPUB اصطناعي — مؤلف تجريبي";
                    await(scenario, title);
                    scenario.onActivity(activity -> click(activity, title));
                    await(scenario, "Independent Latin text.");
                }
            } finally {
                if (id != null) library.delete(id);
                context.getContentResolver().delete(EpubFixtureProvider.URI, null, null);
                SharedPreferences.Editor restore = settings.edit();
                if (hadTheme) restore.putBoolean("dark", oldTheme);
                else restore.remove("dark");
                assertTrue(restore.commit());
            }
        }
    }

    private static void capture(String name) throws Exception {
        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        instrumentation.waitForIdleSync();
        try (ParcelFileDescriptor screen = instrumentation.getUiAutomation().executeShellCommand(
                "screencap -p /data/local/tmp/alquds-" + name + ".png");
             InputStream output = new ParcelFileDescriptor.AutoCloseInputStream(screen)) {
            byte[] bytes = new byte[1024];
            while (output.read(bytes) != -1) { /* Wait for screencap. */ }
        }
    }

    private static void click(EpubActivity activity, String expected) {
        TextView view = find(activity.findViewById(android.R.id.content), expected);
        assertTrue("Missing button " + expected, view instanceof Button);
        assertTrue(view.performClick());
    }

    private static void await(ActivityScenario<EpubActivity> scenario, String expected) {
        long deadline = SystemClock.uptimeMillis() + 18000;
        AtomicBoolean found = new AtomicBoolean();
        while (SystemClock.uptimeMillis() < deadline) {
            scenario.onActivity(activity -> found.set(find(activity.findViewById(android.R.id.content), expected) != null));
            if (found.get()) return;
            SystemClock.sleep(50);
        }
        fail("Missing EPUB UI text: " + expected);
    }

    private static TextView find(View root, String expected) {
        if (root instanceof TextView && ((TextView) root).getText().toString().contains(expected)) return (TextView) root;
        if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) {
                TextView found = find(group.getChildAt(i), expected);
                if (found != null) return found;
            }
        }
        return null;
    }
}
