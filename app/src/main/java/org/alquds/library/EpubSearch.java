package org.alquds.library;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

final class EpubSearch {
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
        String query = ReadingText.normalize(input);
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
                int match = ReadingText.normalize(paragraph).indexOf(query);
                if (match >= 0) {
                    matches.add(new Match(chapter, start, end, ReadingText.snippet(paragraph, match)));
                    if (matches.size() == MAX_RESULTS) return matches;
                }
                start = end + 2;
            }
        }
        return matches;
    }
}
