package org.alquds.library;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Offline personal PDF shelf; external providers are accessed only after explicit selection. */
public final class LocalPdfActivity extends Activity {
    private static final int PICK_PDF = 41;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private LocalPdfStore store;
    private java.util.concurrent.Future<?> pdfSearchTask;
    private LinearLayout content;
    private TextView status;
    private ImageView image;
    private Button bookmarkToggle;
    private List<Integer> bookmarkedPages;
    private Bitmap displayed;
    private String documentId;
    private int page, pages, generation;
    private boolean busy, dark;
    private int ink;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        dark = HeritagePalette.isDark(this);
        ink = dark ? HeritagePalette.IVORY : HeritagePalette.INK;
        store = new LocalPdfStore(this);
        documentId = state == null ? null : state.getString("document");
        if (documentId == null) showShelf(""); else open(documentId, state.getInt("page", 0));
    }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }

    private TextView text(String value, int size) {
        TextView label = new TextView(this);
        label.setText(value); label.setTextSize(size); label.setTextColor(ink);
        label.setPadding(dp(4), dp(10), dp(4), dp(10));
        return label;
    }

    private Button button(String label, Runnable action) {
        return button(content, label, action);
    }

    private Button button(LinearLayout parent, String label, Runnable action) {
        Button button = new Button(this);
        button.setText(label); button.setAllCaps(false); button.setMinHeight(dp(52));
        button.setTextColor(ink); button.setPadding(dp(16),dp(10),dp(16),dp(10));
        UiIcons.apply(button,UiIcons.label(label));
        button.setBackground(HeritagePalette.button(dark, getResources().getDisplayMetrics().density));
        button.setOnClickListener(view -> { if (!busy) action.run(); });
        LinearLayout.LayoutParams layout=new LinearLayout.LayoutParams(-1,-2);
        layout.setMargins(0,dp(4),0,dp(5));parent.addView(button,layout);
        return button;
    }

    private void screen(String title) {
        if (pdfSearchTask != null) pdfSearchTask.cancel(true);
        if (image != null) image.setImageDrawable(null);
        if (displayed != null) { displayed.recycle(); displayed = null; }
        image = null;
        bookmarkToggle = null;
        bookmarkedPages = null;
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL); root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        root.setBackground(HeritagePalette.backdrop(this, dark));
        root.setPadding(dp(16),dp(12),dp(16),dp(12));
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.ime());
                view.setPadding(dp(16) + bars.left, bars.top, dp(16) + bars.right, bars.bottom);
            } else {
                view.setPadding(dp(16) + insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                        dp(16) + insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            }
            return insets;
        });
        ScrollView scroll = new ScrollView(this);
        content = new LinearLayout(this); content.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(content); root.addView(scroll, new LinearLayout.LayoutParams(-1, -1));
        setContentView(root); root.requestApplyInsets();
        TextView heading = text(title, 24);
        heading.setTextColor(dark ? HeritagePalette.GILT : HeritagePalette.INK);
        if (android.os.Build.VERSION.SDK_INT >= 28) heading.setAccessibilityHeading(true);
        content.addView(heading);
        status = text("", 16); status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        content.addView(status);
    }

    private void showShelf(String message) {
        int request = ++generation;
        documentId = null; busy = false;
        screen("كتبي على هذا الجهاز");
        button("الرجوع إلى المكتبة", this::finish);
        content.addView(text("اختر ملف PDF تملكه أو يحق لك استخدامه. يُحفظ على هذا الجهاز فقط، دون رفعه إلى خادم. الحد 64 ميبيبايت للملف و512 ميبيبايت للمكتبة المحلية.", 15));
        button("إضافة ملف PDF من الهاتف", () -> {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("application/pdf")
                    .addCategory(Intent.CATEGORY_OPENABLE);
            try { startActivityForResult(intent, PICK_PDF); }
            catch (android.content.ActivityNotFoundException error) { status.setText("لا يوجد منتقي ملفات متاح على الجهاز."); }
        });
        button(getString(R.string.epub_shelf), () -> startActivity(new Intent(this, EpubActivity.class)));
        EditText search = new EditText(this);
        search.setSingleLine(true);
        search.setHint(R.string.pdf_shelf_search);
        HeritagePalette.styleInput(search, dark);
        search.setEnabled(false);
        content.addView(search, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout books = new LinearLayout(this);
        books.setOrientation(LinearLayout.VERTICAL);
        content.addView(books);
        status.setText(message.isEmpty() ? "جارٍ تحميل كتبك…" : message);
        worker.execute(() -> {
            try {
                List<LocalPdfStore.Document> documents = store.list();
                handler.post(() -> {
                    if (isDestroyed() || request != generation) return;
                    displayShelf(books, documents, "", message);
                    search.setEnabled(!documents.isEmpty());
                    search.addTextChangedListener(new TextWatcher() {
                        @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
                        @Override public void onTextChanged(CharSequence text, int start, int before, int count) {
                            if (request == generation) displayShelf(books, documents, text.toString(), "");
                        }
                        @Override public void afterTextChanged(Editable text) {}
                    });
                });
            } catch (RuntimeException error) { failure(request, "تعذر تحميل كتبك. أعد فتح الشاشة."); }
        });
    }

    private void displayShelf(LinearLayout books, List<LocalPdfStore.Document> documents,
                              String query, String message) {
        books.removeAllViews();
        String normalizedQuery = ArabicSearch.normalize(query);
        int matched = 0;
        for (LocalPdfStore.Document document : documents) {
            if (!normalizedQuery.isEmpty() && !ArabicSearch.normalize(document.title).contains(normalizedQuery)) continue;
            matched++;
            button(books, document.title + " — " + document.pages + " صفحة", () -> open(document.id, -1));
            button(books, "حذف النسخة المحلية: " + document.title, () -> new AndalusianDialog(this)
                    .setTitle("حذف النسخة المحلية؟")
                    .setMessage("سيُحذف الملف وموضع القراءة من التطبيق. يبقى ملفك الأصلي لدى مصدره.")
                    .setNegativeButton("إلغاء", null)
                    .setPositiveButton("حذف", (dialog, which) -> delete(document.id)).show());
        }
        if (!message.isEmpty()) status.setText(message);
        else if (documents.isEmpty()) status.setText("لم تضف كتبًا بعد.");
        else if (matched == 0) status.setText(R.string.pdf_shelf_no_matches);
        else status.setText(getString(R.string.pdf_shelf_count, matched));
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != PICK_PDF || resultCode != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        if (!"content".equals(uri.getScheme())) { status.setText("اختر ملفًا من منتقي الملفات."); return; }
        busy = true; int request = ++generation;
        status.setText("جارٍ نسخ الملف والتحقق منه…");
        worker.execute(() -> {
            try {
                String title = "كتاب PDF";
                try (Cursor cursor = getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
                    if (cursor != null && cursor.moveToFirst()) title = cursor.getString(0);
                }
                LocalPdfStore.Document document;
                try (InputStream input = getContentResolver().openInputStream(uri)) {
                    if (input == null) throw new IOException("No file stream");
                    document = store.importPdf(input, title);
                }
                handler.post(() -> {
                    if (!isDestroyed() && request == generation) { busy = false; open(document.id, 0); }
                });
            } catch (IOException | RuntimeException error) {
                failure(request, "تعذر استيراد الملف. اختر PDF سليمًا غير محمي، ضمن حد المساحة، ثم أعد المحاولة.");
            }
        });
    }

    private void open(String id, int requestedPage) {
        int request = ++generation; busy = true; documentId = id;
        if (requestedPage >= 0) page = requestedPage;
        screen("قارئ PDF المحلي");
        status.setText("جارٍ فتح الكتاب…");
        worker.execute(() -> {
            try {
                LocalPdfStore.Document document = store.get(id);
                int index = requestedPage < 0 ? document.lastPage : Math.min(Math.max(0, requestedPage), document.pages - 1);
                List<Integer> bookmarks = store.bookmarks(id);
                handler.post(() -> {
                    if (isDestroyed() || request != generation) return;
                    page = index; pages = document.pages; busy = false;
                    content.addView(text(document.title, 20));
                    button("الرجوع إلى كتبي", () -> showShelf(""));
                    button("الصفحة السابقة", () -> { if (page > 0) render(page - 1); }).setEnabled(page > 0);
                    button("الصفحة التالية", () -> { if (page + 1 < pages) render(page + 1); }).setEnabled(page + 1 < pages);
                    button("انتقل إلى صفحة", this::jump);
                    if (android.os.Build.VERSION.SDK_INT >= 35) {
                        button(getString(R.string.pdf_text_search), this::searchText);
                    }
                    image = new ImageView(this); image.setAdjustViewBounds(true);
                    content.addView(image, new LinearLayout.LayoutParams(-1, -2));
                    content.addView(text("الصفحة صورة؛ لا تتوفر قراءة نص PDF بقارئ الشاشة في هذا الإصدار.", 14));
                    bookmarkedPages = bookmarks;
                    bookmarkToggle = button(bookmarkLabel(), this::toggleBookmark);
                    button(getString(R.string.pdf_bookmarks), this::showBookmarks);
                    render(index);
                });
            } catch (IOException | RuntimeException error) {
                handler.post(() -> { if (!isDestroyed() && request == generation) showShelf("تعذر فتح الكتاب. لم يُحذف من قائمتك."); });
            }
        });
    }

    private void render(int index) {
        // Rebuild page controls after navigation, preserving the requested page through rotation.
        if (index != page) { open(documentId, index); return; }
        int request = generation; String id = documentId; busy = true;
        status.setText("جارٍ عرض الصفحة…");
        worker.execute(() -> {
            Bitmap bitmap = null;
            try {
                bitmap = IsolatedPdfRenderer.render(this, store.file(id), index);
                store.savePage(id, index);
                Bitmap result = bitmap; bitmap = null;
                handler.post(() -> {
                    if (isDestroyed() || request != generation) { result.recycle(); return; }
                    image.setImageBitmap(result); displayed = result;
                    image.setContentDescription("صورة الصفحة " + (index + 1) + " من " + pages);
                    status.setText("الصفحة " + (index + 1) + " من " + pages);
                    busy = false;
                });
            } catch (IOException | RuntimeException error) {
                if (bitmap != null) bitmap.recycle();
                failure(request, "تعذر عرض الصفحة أو حفظ موضعها. ارجع إلى كتبك وأعد المحاولة.");
            }
        });
    }

    private String bookmarkLabel() {
        return getString(bookmarkedPages.contains(page)
                ? R.string.pdf_bookmark_remove : R.string.pdf_bookmark_add);
    }

    private void toggleBookmark() {
        int request = generation;
        String id = documentId;
        int index = page;
        boolean save = !bookmarkedPages.contains(index);
        busy = true;
        worker.execute(() -> {
            try {
                store.setBookmark(id, index, save);
                List<Integer> updated = store.bookmarks(id);
                handler.post(() -> {
                    if (isDestroyed() || request != generation) return;
                    bookmarkedPages = updated;
                    bookmarkToggle.setText(bookmarkLabel());
                    busy = false;
                });
            } catch (IOException | RuntimeException error) {
                failure(request, getString(R.string.pdf_bookmark_error));
            }
        });
    }

    private void showBookmarks() {
        AndalusianDialog dialog = new AndalusianDialog(this);
        dialog.setTitle(R.string.pdf_bookmarks).setNegativeButton(R.string.pdf_bookmark_close, null);
        if (bookmarkedPages.isEmpty()) {
            dialog.setMessage(R.string.pdf_bookmarks_empty);
        } else {
            String[] labels = new String[bookmarkedPages.size()];
            for (int i = 0; i < labels.length; i++) {
                labels[i] = getString(R.string.pdf_bookmark_page, bookmarkedPages.get(i) + 1);
            }
            dialog.setItems(labels, (window, which) -> open(documentId, bookmarkedPages.get(which)));
        }
        dialog.show();
    }

    private void searchText() {
        EditText query = new EditText(this);
        query.setSingleLine(true);
        query.setHint(R.string.pdf_text_query);
        query.setContentDescription(getString(R.string.pdf_text_query));
        query.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(120)});
        HeritagePalette.styleInput(query, dark);
        new AndalusianDialog(this).setTitle(R.string.pdf_text_search).setView(query)
                .setNegativeButton(R.string.pdf_bookmark_close, null)
                .setPositiveButton(R.string.epub_find, (dialog, which) -> {
                    String entered = query.getText().toString();
                    if (ReadingText.normalize(entered).isEmpty()) return;
                    searchText(entered);
                }).show();
    }

    private void searchText(String query) {
        String id = documentId;
        int request = generation;
        busy = true;
        status.setText(R.string.pdf_text_scanning);
        pdfSearchTask = worker.submit(() -> {
            try {
                PdfTextSearch results = IsolatedPdfRenderer.search(this, store.file(id), query);
                handler.post(() -> {
                    if (isDestroyed() || request != generation) return;
                    busy = false;
                    status.setText("الصفحة " + (page + 1) + " من " + pages);
                    showSearchResults(results);
                });
            } catch (IOException | RuntimeException error) {
                failure(request, getString(R.string.pdf_text_error));
            }
        });
    }

    private void showSearchResults(PdfTextSearch results) {
        AndalusianDialog dialog = new AndalusianDialog(this);
        dialog.setTitle(results.partial ? R.string.pdf_text_partial : R.string.epub_results);
        if (results.pages.length == 0) {
            dialog.setMessage(results.partial ? R.string.pdf_text_partial_empty
                    : results.hasText ? R.string.epub_no_matches : R.string.pdf_text_absent);
        } else {
            String[] options = new String[results.pages.length];
            for (int index = 0; index < options.length; index++) {
                options[index] = getString(R.string.pdf_bookmark_page, results.pages[index] + 1)
                        + "\n" + results.snippets.get(index);
            }
            dialog.setItems(options, (window, index) -> open(documentId, results.pages[index]));
        }
        dialog.setNegativeButton(R.string.pdf_bookmark_close, null).show();
    }

    private void jump() {
        EditText input = new EditText(this);
        input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        HeritagePalette.styleInput(input, dark);
        input.setHint("من 1 إلى " + pages);
        input.setContentDescription("رقم الصفحة");
        new AndalusianDialog(this).setTitle("انتقل إلى صفحة").setView(input)
                .setNegativeButton("إلغاء", null).setPositiveButton("انتقال", (dialog, which) -> {
                    try {
                        int target = Integer.parseInt(input.getText().toString());
                        if (target < 1 || target > pages) throw new NumberFormatException();
                        open(documentId, target - 1);
                    } catch (NumberFormatException error) { status.setText("أدخل رقم صفحة من 1 إلى " + pages + "."); }
                }).show();
    }

    private void delete(String id) {
        busy = true; int request = ++generation;
        worker.execute(() -> {
            try {
                store.delete(id);
                handler.post(() -> { if (!isDestroyed() && request == generation) showShelf("حُذفت النسخة من التطبيق."); });
            } catch (IOException | RuntimeException error) { failure(request, "تعذر حذف النسخة المحلية. أعد المحاولة."); }
        });
    }

    private void failure(int request, String message) {
        handler.post(() -> { if (!isDestroyed() && request == generation) { busy = false; status.setText(message); } });
    }

    @SuppressWarnings("deprecation")
    @Override public void onBackPressed() {
        if (documentId != null) showShelf(""); else super.onBackPressed();
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        out.putString("document", documentId); out.putInt("page", page);
        super.onSaveInstanceState(out);
    }

    @Override protected void onDestroy() {
        generation++;
        if (pdfSearchTask != null) pdfSearchTask.cancel(true);
        if (image != null) image.setImageDrawable(null);
        if (displayed != null) displayed.recycle();
        worker.execute(() -> store.close()); worker.shutdown();
        super.onDestroy();
    }
}
