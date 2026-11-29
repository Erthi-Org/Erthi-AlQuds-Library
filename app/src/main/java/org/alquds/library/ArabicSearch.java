package org.alquds.library;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

/** Shared normalization for user queries and indexed metadata. */
public final class ArabicSearch {
    private static final Pattern MARKS = Pattern.compile("[\\p{M}ـ]");
    private static final Pattern WHITESPACE = Pattern.compile("\\s+");

    private ArabicSearch() {}

    public static String normalize(String value) {
        if (value == null) return "";
        String folded = MARKS.matcher(Normalizer.normalize(value, Normalizer.Form.NFKC)).replaceAll("")
                .replace('أ', 'ا').replace('إ', 'ا').replace('آ', 'ا')
                .replace('ٱ', 'ا').replace('ى', 'ي')
                .toLowerCase(Locale.ROOT).trim();
        return WHITESPACE.matcher(folded).replaceAll(" ");
    }

    /** Escape LIKE syntax so user input remains literal, including percent and underscore. */
    public static String likePattern(String value) {
        return "%" + normalize(value).replace("\\", "\\\\")
                .replace("%", "\\%").replace("_", "\\_") + "%";
    }
}
