package org.alquds.library;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

final class EpubSearch {
    private static final Pattern PUNCTUATION = Pattern.compile("\\p{P}+");
    static final int MAX_RESULTS = 80;

    static final class Match {
        final int chapter, start, end;
        final String snippet;

        Match(int chapter, int start, int end, String snippet) {
            this.chapter = chapter;
            this.start = start;
            this.end = end;
            this.snippet = snippet;
        }
    }

    private EpubSearch() {}

    static List<Match> find(EpubBook book, String input) throws IOException {
        String query = normalize(input);
        List<Match> matches = new ArrayList<>();
        if (query.isEmpty()) return matches;
        for (int chapter = 0; chapter < book.chapters.size(); chapter++) {
            String text = book.chapters.get(chapter).text;
            int start = 0;
            while (start < text.length()) {
                EpubBook.checkInterrupted();
                int separator = text.indexOf("\n\n", start);
                int end = separator < 0 ? text.length() : separator;
                String paragraph = text.substring(start, end);
                int match = normalize(paragraph).indexOf(query);
                if (match >= 0) {
                    int offset = originalOffset(paragraph, match);
                    int snippetStart = Math.max(0, offset - 32);
                    int snippetEnd = Math.min(paragraph.length(), offset + 110);
                    String snippet = (snippetStart > 0 ? "…" : "") + paragraph.substring(snippetStart, snippetEnd)
                            + (snippetEnd < paragraph.length() ? "…" : "");
                    matches.add(new Match(chapter, start, end, snippet));
                    if (matches.size() == MAX_RESULTS) return matches;
                }
                start = end + 2;
            }
        }
        return matches;
    }

    private static String normalize(String value) {
        return ArabicSearch.normalize(PUNCTUATION.matcher(value).replaceAll(" "));
    }

    private static int originalOffset(String text, int normalizedOffset) {
        int start = 0, end = text.length();
        while (start < end) {
            int middle = (start + end) / 2;
            if (normalize(text.substring(0, middle)).length() > normalizedOffset) end = middle;
            else start = middle + 1;
        }
        return Math.max(0, start - 1);
    }
}
