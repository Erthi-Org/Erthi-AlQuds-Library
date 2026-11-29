package org.alquds.library;

import android.annotation.TargetApi;
import android.graphics.pdf.PdfRenderer;
import android.graphics.pdf.content.PdfPageTextContent;
import android.os.Bundle;
import android.os.SystemClock;

import java.util.ArrayList;

final class PdfTextSearch {
    private static final int PAGE_LIMIT = 128;
    private static final int TEXT_LIMIT = 48_000;
    private static final int RESULT_LIMIT = 48;
    private static final long SCAN_MILLIS = 8_000;
    private static final String PAGE_NUMBERS = "pageNumbers";
    private static final String SNIPPETS = "snippets";
    private static final String HAS_TEXT = "hasText";
    private static final String PARTIAL = "partial";

    final int[] pages;
    final ArrayList<String> snippets;
    final boolean hasText;
    final boolean partial;

    private PdfTextSearch(int[] pages, ArrayList<String> snippets, boolean hasText, boolean partial) {
        this.pages = pages;
        this.snippets = snippets;
        this.hasText = hasText;
        this.partial = partial;
    }

    static PdfTextSearch from(Bundle result) {
        return new PdfTextSearch(result.getIntArray(PAGE_NUMBERS), result.getStringArrayList(SNIPPETS),
                result.getBoolean(HAS_TEXT), result.getBoolean(PARTIAL));
    }

    @TargetApi(35)
    static void scan(PdfRenderer renderer, String query, Bundle reply) {
        String normalized = ReadingText.normalize(query);
        int total = renderer.getPageCount();
        int scanLimit = Math.min(total, PAGE_LIMIT);
        long deadline = SystemClock.uptimeMillis() + SCAN_MILLIS;
        ArrayList<Integer> numbers = new ArrayList<>();
        ArrayList<String> snippets = new ArrayList<>();
        boolean hasText = false;
        boolean partial = total > scanLimit;
        for (int index = 0; index < scanLimit; index++) {
            if (SystemClock.uptimeMillis() >= deadline || numbers.size() == RESULT_LIMIT) {
                partial = true;
                break;
            }
            StringBuilder text = new StringBuilder();
            try (PdfRenderer.Page page = renderer.openPage(index)) {
                for (PdfPageTextContent item : page.getTextContents()) {
                    String part = item.getText();
                    if (part.isEmpty()) continue;
                    if (text.length() > 0) text.append(' ');
                    int length = Math.min(part.length(), TEXT_LIMIT - text.length());
                    text.append(part, 0, length);
                    if (text.length() == TEXT_LIMIT) {
                        partial = true;
                        break;
                    }
                }
            }
            String original = text.toString();
            String searchable = ReadingText.normalize(original);
            hasText |= !searchable.isEmpty();
            int offset = searchable.indexOf(normalized);
            if (!normalized.isEmpty() && offset >= 0) {
                numbers.add(index);
                snippets.add(ReadingText.snippet(original, offset));
            }
        }
        int[] pages = new int[numbers.size()];
        for (int index = 0; index < pages.length; index++) pages[index] = numbers.get(index);
        reply.putIntArray(PAGE_NUMBERS, pages);
        reply.putStringArrayList(SNIPPETS, snippets);
        reply.putBoolean(HAS_TEXT, hasText);
        reply.putBoolean(PARTIAL, partial);
    }
}
