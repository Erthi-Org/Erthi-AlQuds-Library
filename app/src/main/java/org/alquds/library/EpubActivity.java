package org.alquds.library;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.text.InputFilter;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

public final class EpubActivity extends Activity {
    private static final int PICK_EPUB = 62;
    private static final int EXPORT_STATE = 63;
    private static final int IMPORT_STATE = 64;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private EpubLibrary library;
    private SharedPreferences settings;
    private EpubLibrary.Entry entry;
    private EpubBook book;
    private int chapter, wantedOffset;
    private int selectedTextEnd = -1;
    private boolean restoreScroll, busy, dark;
    private TextView status, page;
    private ScrollView scroll;
    private Future<?> running;
    private final Runnable saveScroll = () -> savePosition(position());

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        library = new EpubLibrary(this);
        settings = getSharedPreferences("epub-reader", MODE_PRIVATE);
        dark = settings.getBoolean("dark", HeritagePalette.isDark(this));
        String id = state == null ? null : state.getString("id");
        if (id == null) shelf();
        else {
            LinearLayout view = screen(getString(R.string.epub_shelf));
            button(view, getString(R.string.epub_back), this::shelf);
            open(id, new EpubLibrary.Position(state.getInt("chapter"), state.getInt("offset")));
        }
    }

    private void shelf() {
        entry = null;
        book = null;
        LinearLayout controls = screen(getString(R.string.epub_shelf));
        button(controls, getString(R.string.epub_import), () -> {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT)
                    .setType("application/epub+zip").addCategory(Intent.CATEGORY_OPENABLE);
            try {
                startActivityForResult(intent, PICK_EPUB);
            } catch (android.content.ActivityNotFoundException error) {
                status.setText(R.string.epub_unavailable_picker);
            }
        });
        button(controls, getString(R.string.epub_export_state), () -> pickBackup(true));
        button(controls, getString(R.string.epub_restore_state), () -> pickBackup(false));
        work(library::list, books -> {
            if (books.isEmpty()) status.setText(R.string.epub_empty);
            for (EpubLibrary.Entry document : books) {
                button(controls, document.author.isEmpty() ? document.title
                        : document.title + " — " + document.author, () -> open(document.id, null));
                button(controls, getString(R.string.epub_delete_named, document.title), () ->
                        new AndalusianDialog(this).setTitle(R.string.epub_delete_title)
                                .setMessage(R.string.epub_delete_message)
                                .setPositiveButton(R.string.epub_delete, (dialog, which) ->
                                        work(() -> { library.delete(document.id); return null; }, ignored -> shelf()))
                                .setNegativeButton(R.string.epub_close, null).show());
            }
        });
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null || requestCode != PICK_EPUB
                && requestCode != EXPORT_STATE && requestCode != IMPORT_STATE) return;
        Uri uri = data.getData();
        if (uri == null || !"content".equals(uri.getScheme())) {
            status.setText(R.string.epub_error);
            return;
        }
        if (requestCode == EXPORT_STATE) {
            exportState(uri);
            return;
        }
        if (requestCode == IMPORT_STATE) {
            new AndalusianDialog(this).setTitle(R.string.epub_restore_state)
                    .setMessage(R.string.epub_confirm_restore)
                    .setPositiveButton(R.string.epub_restore_state, (dialog, button) -> restoreState(uri))
                    .setNegativeButton(R.string.epub_close, null).show();
            return;
        }
        work(() -> {
            String name = "EPUB";
            try (Cursor cursor = getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME},
                    null, null, null)) {
                if (cursor != null && cursor.moveToFirst()) name = cursor.getString(0);
            }
            try (InputStream source = getContentResolver().openInputStream(uri)) {
                if (source == null) throw new IOException("Missing EPUB stream");
                return library.importBook(source, name);
            }
        }, id -> open(id, null));
    }

    private void pickBackup(boolean export) {
        Intent picker = new Intent(export ? Intent.ACTION_CREATE_DOCUMENT : Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType("application/json");
        if (export) picker.putExtra(Intent.EXTRA_TITLE, "alquds-epub-state.json");
        try {
            startActivityForResult(picker, export ? EXPORT_STATE : IMPORT_STATE);
        } catch (android.content.ActivityNotFoundException error) {
            status.setText(R.string.epub_unavailable_picker);
        }
    }

    private void exportState(Uri destination) {
        work(() -> {
            try (OutputStream stream = getContentResolver().openOutputStream(destination, "wt")) {
                if (stream == null) throw new IOException("Missing backup destination");
                library.exportState(stream);
            }
            return null;
        }, ignored -> status.setText(R.string.epub_export_done), R.string.epub_backup_error);
    }

    private void restoreState(Uri source) {
        work(() -> {
            try (InputStream stream = getContentResolver().openInputStream(source)) {
                if (stream == null) throw new IOException("Missing backup source");
                return library.restoreState(stream);
            }
        }, matched -> status.setText(getString(R.string.epub_restore_done, matched)), R.string.epub_backup_error);
    }

    private void open(String id, EpubLibrary.Position restored) {
        work(() -> new OpenBook(library.entry(id), library.read(id)), result -> {
            entry = result.entry;
            book = result.book;
            EpubLibrary.Position position = restored == null
                    ? new EpubLibrary.Position(entry.chapter, entry.offset) : restored;
            showChapter(position, -1);
        });
    }

    private void showChapter(EpubLibrary.Position position, int highlightEnd) {
        chapter = Math.max(0, Math.min(position.chapter, book.chapters.size() - 1));
        String text = book.chapters.get(chapter).text;
        wantedOffset = Math.max(0, Math.min(text.length(), position.offset));
        selectedTextEnd = highlightEnd;
        restoreScroll = true;
        LinearLayout content = screen(entry.title);
        button(content, getString(R.string.epub_tools), this::tools);
        page = label("", settings.getInt("text_size", 20));
        page.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);
        page.setTextIsSelectable(true);
        page.setLineSpacing(0, settings.getFloat("spacing", 1.3f));
        if (highlightEnd > wantedOffset && highlightEnd <= text.length()) {
            SpannableString marked = new SpannableString(text);
            marked.setSpan(new BackgroundColorSpan(HeritagePalette.GILT), wantedOffset, highlightEnd,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            marked.setSpan(new ForegroundColorSpan(HeritagePalette.INK), wantedOffset, highlightEnd,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            page.setText(marked);
        } else {
            page.setText(text);
        }
        content.addView(label(chapterName(chapter), 20));
        content.addView(page);
        if (chapter > 0) button(content, getString(R.string.epub_previous),
                () -> showChapter(new EpubLibrary.Position(chapter - 1, 0), -1));
        if (chapter + 1 < book.chapters.size()) button(content, getString(R.string.epub_next),
                () -> showChapter(new EpubLibrary.Position(chapter + 1, 0), -1));
        ScrollView targetScroll = scroll;
        TextView targetPage = page;
        targetPage.getViewTreeObserver().addOnGlobalLayoutListener(new android.view.ViewTreeObserver.OnGlobalLayoutListener() {
            @Override public void onGlobalLayout() {
                if (targetPage.getLayout() == null) return;
                targetPage.getViewTreeObserver().removeOnGlobalLayoutListener(this);
                if (scroll != targetScroll || page != targetPage) return;
                if (wantedOffset > 0) {
                    int line = targetPage.getLayout().getLineForOffset(wantedOffset);
                    targetScroll.scrollTo(0, targetPage.getTop() + targetPage.getLayout().getLineTop(line));
                }
                restoreScroll = false;
            }
        });
        scroll.setOnScrollChangeListener((view, x, y, oldX, oldY) -> {
            if (!restoreScroll) {
                scroll.removeCallbacks(saveScroll);
                scroll.postDelayed(saveScroll, 350);
            }
        });
        savePosition(new EpubLibrary.Position(chapter, wantedOffset));
    }

    boolean isDarkTheme() { return dark; }

    private void tools() {
        String[] options = {
                getString(R.string.epub_contents), getString(R.string.epub_search),
                getString(R.string.epub_save_bookmark), getString(R.string.epub_bookmarks),
                getString(R.string.epub_display), getString(R.string.epub_back)
        };
        Runnable[] actions = {this::contents, this::search, this::addBookmark, this::bookmarks, this::appearance,
                () -> { savePosition(position()); shelf(); }};
        new AndalusianDialog(this).setTitle(R.string.epub_tools)
                .setItems(options, (dialog, which) -> actions[which].run())
                .setNegativeButton(R.string.epub_close, null).show();
    }

    private void contents() {
        String[] labels = new String[book.chapters.size()];
        for (int i = 0; i < labels.length; i++) labels[i] = chapterName(i);
        new AndalusianDialog(this).setTitle(R.string.epub_contents).setItems(labels,
                (dialog, index) -> showChapter(new EpubLibrary.Position(index, 0), -1))
                .setNegativeButton(R.string.epub_close, null).show();
    }

    private String chapterName(int index) {
        String title = book.chapters.get(index).title;
        return title.isEmpty() ? getString(R.string.epub_chapter, index + 1)
                : getString(R.string.epub_named_chapter, index + 1, title);
    }

    private void search() {
        EditText query = new EditText(this);
        query.setSingleLine(true);
        query.setHint(R.string.epub_search);
        query.setFilters(new InputFilter[] { new InputFilter.LengthFilter(120) });
        HeritagePalette.styleInput(query, dark);
        new AndalusianDialog(this).setTitle(R.string.epub_search).setView(query)
                .setPositiveButton(R.string.epub_find, (dialog, which) -> {
                    String input = query.getText().toString();
                    if (ArabicSearch.normalize(input).isEmpty()) return;
                    EpubBook targetBook = book;
                    work(() -> EpubSearch.find(targetBook, input), this::results);
                }).setNegativeButton(R.string.epub_close, null).show();
    }

    private void results(List<EpubSearch.Match> matches) {
        AndalusianDialog dialog = new AndalusianDialog(this);
        dialog.setTitle(matches.size() == EpubSearch.MAX_RESULTS ? R.string.epub_limited_results : R.string.epub_results);
        if (matches.isEmpty()) dialog.setMessage(R.string.epub_no_matches);
        else {
            String[] labels = new String[matches.size()];
            for (int i = 0; i < labels.length; i++) {
                EpubSearch.Match match = matches.get(i);
                labels[i] = chapterName(match.chapter) + "\n" + match.snippet;
            }
            dialog.setItems(labels, (window, index) -> {
                EpubSearch.Match match = matches.get(index);
                showChapter(new EpubLibrary.Position(match.chapter, match.start), match.end);
            });
        }
        dialog.setNegativeButton(R.string.epub_close, null).show();
    }

    private void addBookmark() {
        EpubLibrary.Position position = position();
        String id = entry.id;
        work(() -> { library.addBookmark(id, position); return null; },
                ignored -> Toast.makeText(this, R.string.epub_bookmark_saved, Toast.LENGTH_SHORT).show());
    }

    private void bookmarks() {
        String id = entry.id;
        work(() -> library.bookmarks(id), positions -> {
            AndalusianDialog dialog = new AndalusianDialog(this);
            dialog.setTitle(R.string.epub_bookmarks);
            if (positions.isEmpty()) dialog.setMessage(R.string.epub_no_bookmarks);
            else {
                String[] labels = new String[positions.size()];
                for (int i = 0; i < labels.length; i++) {
                    EpubLibrary.Position mark = positions.get(i);
                    labels[i] = getString(R.string.epub_bookmark_location, chapterName(mark.chapter), mark.offset + 1);
                }
                dialog.setItems(labels, (window, index) -> {
                    EpubLibrary.Position mark = positions.get(index);
                    new AndalusianDialog(this).setTitle(labels[index])
                            .setPositiveButton(R.string.epub_open_bookmark, (action, which) -> showChapter(mark, -1))
                            .setNeutralButton(R.string.epub_remove_bookmark, (action, which) ->
                                    work(() -> { library.removeBookmark(id, mark); return null; }, ignored -> bookmarks()))
                            .setNegativeButton(R.string.epub_close, null).show();
                });
            }
            dialog.setNegativeButton(R.string.epub_close, null).show();
        });
    }

    private void appearance() {
        String[] labels = {getString(R.string.epub_small_text), getString(R.string.epub_medium_text),
                getString(R.string.epub_large_text), getString(R.string.epub_spacing),
                getString(dark ? R.string.epub_light : R.string.epub_dark)};
        new AndalusianDialog(this).setTitle(R.string.epub_display).setItems(labels, (dialog, which) -> {
            EpubLibrary.Position position = position();
            SharedPreferences.Editor change = settings.edit();
            if (which < 3) change.putInt("text_size", 16 + which * 4);
            else if (which == 3) change.putFloat("spacing", settings.getFloat("spacing", 1.3f) > 1.3f ? 1.3f : 1.65f);
            else {
                dark = !dark;
                change.putBoolean("dark", dark);
            }
            change.apply();
            showChapter(position, selectedTextEnd);
        }).setNegativeButton(R.string.epub_close, null).show();
    }

    private EpubLibrary.Position position() {
        int offset = wantedOffset;
        if (!restoreScroll && page != null && page.getLayout() != null) {
            int line = page.getLayout().getLineForVertical(Math.max(0, scroll.getScrollY() - page.getTop()));
            offset = page.getLayout().getLineStart(line);
        }
        return new EpubLibrary.Position(chapter, offset);
    }

    private void savePosition(EpubLibrary.Position position) {
        if (entry == null) return;
        String id = entry.id;
        worker.execute(() -> {
            try {
                library.savePosition(id, position);
            } catch (RuntimeException error) {
                runOnUiThread(() -> { if (!isDestroyed()) status.setText(R.string.epub_save_error); });
            }
        });
    }

    private <T> void work(Callable<T> task, java.util.function.Consumer<T> result) {
        work(task, result, R.string.epub_error);
    }

    private <T> void work(Callable<T> task, java.util.function.Consumer<T> result, int failureMessage) {
        busy = true;
        status.setText(R.string.epub_loading);
        running = worker.submit(() -> {
            try {
                T data = task.call();
                runOnUiThread(() -> {
                    if (isDestroyed() || isFinishing()) return;
                    busy = false;
                    status.setText("");
                    result.accept(data);
                });
            } catch (Exception error) {
                runOnUiThread(() -> {
                    if (isDestroyed() || isFinishing()) return;
                    busy = false;
                    status.setText(failureMessage);
                });
            }
        });
    }

    private LinearLayout screen(String title) {
        if (scroll != null) scroll.removeCallbacks(saveScroll);
        page = null;
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_LOCALE);
        root.setBackground(HeritagePalette.backdrop(this, dark));
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars());
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            } else {
                view.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                        insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            }
            return insets;
        });
        scroll = new ScrollView(this);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, -1));
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(16), dp(12), dp(16), dp(12));
        scroll.addView(content);
        TextView heading = label(title, 24);
        if (Build.VERSION.SDK_INT >= 28) heading.setAccessibilityHeading(true);
        content.addView(heading);
        status = label("", 14);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        content.addView(status);
        setContentView(root);
        View decor = getWindow().getDecorView();
        int flags = decor.getSystemUiVisibility() & ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
        decor.setSystemUiVisibility(dark ? flags : flags | View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        root.requestApplyInsets();
        return content;
    }

    private TextView label(String value, int size) {
        TextView label = new TextView(this);
        label.setText(value);
        label.setTextSize(size);
        label.setTextColor(dark ? HeritagePalette.IVORY : HeritagePalette.INK);
        label.setPadding(dp(3), dp(8), dp(3), dp(8));
        return label;
    }

    private void button(LinearLayout parent, String title, Runnable action) {
        Button button = new Button(this);
        button.setText(title);
        button.setAllCaps(false);
        button.setMinHeight(dp(48));
        button.setTextColor(dark ? HeritagePalette.GILT : HeritagePalette.INK);
        button.setBackground(HeritagePalette.button(dark, getResources().getDisplayMetrics().density));
        button.setOnClickListener(view -> { if (!busy) action.run(); });
        LinearLayout.LayoutParams spacing = new LinearLayout.LayoutParams(-1, -2);
        spacing.bottomMargin = dp(8);
        parent.addView(button, spacing);
    }

    private int dp(int size) {
        return Math.round(size * getResources().getDisplayMetrics().density);
    }

    @Override public void onBackPressed() {
        if (busy) { finish(); return; }
        if (entry == null) super.onBackPressed();
        else { savePosition(position()); shelf(); }
    }

    @Override protected void onPause() {
        if (scroll != null) scroll.removeCallbacks(saveScroll);
        savePosition(position());
        super.onPause();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        if (entry != null) {
            EpubLibrary.Position position = position();
            state.putString("id", entry.id);
            state.putInt("chapter", position.chapter);
            state.putInt("offset", position.offset);
        }
    }

    @Override protected void onDestroy() {
        if (scroll != null) scroll.removeCallbacks(saveScroll);
        if (running != null) running.cancel(true);
        worker.execute(library::close);
        worker.shutdown();
        super.onDestroy();
    }

    private static final class OpenBook {
        final EpubLibrary.Entry entry;
        final EpubBook book;

        OpenBook(EpubLibrary.Entry entry, EpubBook book) {
            this.entry = entry;
            this.book = book;
        }
    }
}
