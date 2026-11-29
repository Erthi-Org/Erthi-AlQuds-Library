package org.alquds.library;

import java.util.regex.Pattern;

final class ReadingText {
    private static final Pattern PUNCTUATION = Pattern.compile("\\p{P}+");

    private ReadingText() {}

    static String normalize(String value) {
        return ArabicSearch.normalize(PUNCTUATION.matcher(value).replaceAll(" "));
    }

    static String snippet(String text, int normalizedMatch) {
        int start = 0, end = text.length();
        while (start < end) {
            int middle = (start + end) / 2;
            if (normalize(text.substring(0, middle)).length() > normalizedMatch) end = middle;
            else start = middle + 1;
        }
        int position = Math.max(0, start - 1);
        int before = Math.max(0, position - 32);
        int after = Math.min(text.length(), position + 110);
        return (before > 0 ? "…" : "") + text.substring(before, after) + (after < text.length() ? "…" : "");
    }
}
