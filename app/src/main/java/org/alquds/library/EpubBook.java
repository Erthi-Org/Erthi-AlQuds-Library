package org.alquds.library;

import android.util.Xml;

import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserException;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Reads reflowable text from an EPUB package without extracting archive members. */
final class EpubBook {
    static final long MAX_FILE_BYTES = 32L * 1024 * 1024;
    private static final long MAX_EXPANDED_BYTES = 64L * 1024 * 1024;
    private static final int MAX_ENTRIES = 2048;
    private static final int MAX_CHAPTERS = 256;
    private static final int MAX_XML_BYTES = 512 * 1024;
    private static final int MAX_CHAPTER_CHARS = 120_000;
    private static final int MAX_BOOK_CHARS = 4_000_000;
    private static final String EPUB_MIME = "application/epub+zip";
    private static final String NCX = "http://www.daisy.org/z3986/2005/ncx/";
    private static final String EPUB = "http://www.idpf.org/2007/ops";
    private static final String XHTML = "http://www.w3.org/1999/xhtml";
    private static final String OPF = "http://www.idpf.org/2007/opf";
    private static final String DC = "http://purl.org/dc/elements/1.1/";
    private static final String CONTAINER = "urn:oasis:names:tc:opendocument:xmlns:container";
    private static final String BLOCKS = "|p|br|div|section|article|blockquote|li|tr|pre|h1|h2|h3|h4|h5|h6|";
    private static final String SKIPPED = "|script|style|iframe|object|embed|svg|math|audio|video|form|template|";

    static final class Chapter {
        final String title;
        final String text;

        Chapter(String title, String text) {
            this.title = title;
            this.text = text;
        }
    }

    final String title;
    final String author;
    final String language;
    final List<Chapter> chapters;

    private EpubBook(String title, String author, String language, List<Chapter> chapters) {
        this.title = title;
        this.author = author;
        this.language = language;
        this.chapters = Collections.unmodifiableList(chapters);
    }

    static EpubBook read(File file) throws IOException {
        if (!file.isFile() || file.length() > MAX_FILE_BYTES) throw new IOException("Invalid EPUB size");
        try (ZipFile archive = new ZipFile(file)) {
            Map<String, ZipEntry> entries = index(archive);
            String mime = new String(readEntry(archive, entries, "mimetype", 32), StandardCharsets.US_ASCII);
            if (!EPUB_MIME.equals(mime) || entries.containsKey("META-INF/encryption.xml")
                    || entries.containsKey("META-INF/rights.xml")) {
                throw new IOException("Invalid or protected EPUB");
            }
            XmlPullParser container = xml(readEntry(archive, entries, "META-INF/container.xml", MAX_XML_BYTES));
            String root = null;
            while (token(container) != XmlPullParser.END_DOCUMENT) {
                if (start(container, "rootfile", CONTAINER)
                        && "application/oebps-package+xml".equals(attr(container, "media-type"))) {
                    root = resolve("", attr(container, "full-path"));
                    break;
                }
            }
            if (root == null) throw new IOException("EPUB package missing");
            return readPackage(archive, entries, root);
        } catch (XmlPullParserException | IllegalArgumentException error) {
            throw new IOException("Invalid EPUB structure", error);
        }
    }

    private static EpubBook readPackage(ZipFile archive, Map<String, ZipEntry> entries, String root)
            throws IOException, XmlPullParserException {
        XmlPullParser opf = xml(readEntry(archive, entries, root, MAX_XML_BYTES));
        Map<String, String> manifest = new HashMap<>();
        Set<String> itemIds = new HashSet<>();
        List<String> spine = new ArrayList<>();
        String title = "", author = "", language = "";
        String section = "";
        String navigation = null, tocId = null;
        Map<String, String> ncx = new HashMap<>();
        boolean validPackage = false;
        while (token(opf) != XmlPullParser.END_DOCUMENT) {
            if (opf.getDepth() == 1 && start(opf, "package", OPF)) {
                String version = attr(opf, "version");
                validPackage = version != null && (version.startsWith("2.") || version.startsWith("3."));
            }
            if (opf.getEventType() == XmlPullParser.END_TAG && opf.getDepth() == 2) section = "";
            if (opf.getEventType() != XmlPullParser.START_TAG) continue;
            if (opf.getDepth() == 2 && OPF.equals(opf.getNamespace())) {
                section = opf.getName();
                if ("spine".equals(section)) tocId = attr(opf, "toc");
            }
            if (opf.getDepth() != 3) continue;
            if ("metadata".equals(section) && DC.equals(opf.getNamespace())) {
                if (title.isEmpty() && start(opf, "title", DC)) title = metadata(opf);
                else if (author.isEmpty() && start(opf, "creator", DC)) author = metadata(opf);
                else if (language.isEmpty() && start(opf, "language", DC)) language = metadata(opf);
            } else if ("manifest".equals(section) && start(opf, "item", OPF)) {
                String id = attr(opf, "id");
                if (id == null || id.isEmpty() || !itemIds.add(id)) throw new IOException("Invalid manifest ID");
                if ("application/xhtml+xml".equals(attr(opf, "media-type"))) {
                    String path = resolve(root, attr(opf, "href"));
                    manifest.put(id, path);
                    String properties = attr(opf, "properties");
                    if (properties != null && java.util.Arrays.asList(properties.split("\\s+")).contains("nav")) {
                        navigation = path;
                    }
                } else if ("application/x-dtbncx+xml".equals(attr(opf, "media-type"))) {
                    ncx.put(id, resolve(root, attr(opf, "href")));
                }
            } else if ("spine".equals(section) && start(opf, "itemref", OPF)
                    && !"no".equals(attr(opf, "linear"))) {
                if (spine.size() >= MAX_CHAPTERS) throw new IOException("Too many EPUB chapters");
                spine.add(attr(opf, "idref"));
            }
        }
        if (!validPackage || spine.isEmpty()) throw new IOException("Unsupported EPUB package");
        String contents = navigation == null ? ncx.get(tocId) : navigation;
        Map<String, String> titles = contents == null ? Collections.emptyMap()
                : navigationTitles(archive, entries, contents, navigation != null);
        List<Chapter> chapters = new ArrayList<>();
        int total = 0;
        long parsed = 0;
        for (String id : spine) {
            String member = manifest.get(id);
            if (member == null) throw new IOException("Unsupported spine item");
            byte[] chapterContent = readEntry(archive, entries, member, MAX_XML_BYTES);
            parsed += chapterContent.length;
            if (parsed > 32L * 1024 * 1024) throw new IOException("EPUB spine processing limit");
            Chapter chapter = chapter(xml(chapterContent));
            String navigationTitle = titles.get(member);
            if (navigationTitle != null) chapter = new Chapter(navigationTitle, chapter.text);
            total += chapter.text.length();
            if (total > MAX_BOOK_CHARS) throw new IOException("EPUB text limit");
            chapters.add(chapter);
        }
        if (total == 0) throw new IOException("EPUB has no readable text");
        return new EpubBook(title, author, language, chapters);
    }

    private static Map<String, String> navigationTitles(ZipFile archive, Map<String, ZipEntry> entries,
                                                        String source, boolean xhtml)
            throws IOException, XmlPullParserException {
        Map<String, String> result = new HashMap<>();
        XmlPullParser parser = xml(readEntry(archive, entries, source, MAX_XML_BYTES));
        if (xhtml) {
            int toc = -1;
            while (token(parser) != XmlPullParser.END_DOCUMENT) {
                if (start(parser, "nav", XHTML) && "toc".equals(parser.getAttributeValue(EPUB, "type"))) {
                    toc = parser.getDepth();
                } else if (toc >= 0 && parser.getDepth() == toc && parser.getEventType() == XmlPullParser.END_TAG) {
                    break;
                } else if (toc >= 0 && start(parser, "a", XHTML)) {
                    String link = attr(parser, "href");
                    putNavigationTitle(result, source, link, metadata(parser));
                }
            }
        } else {
            ArrayDeque<NavigationPoint> points = new ArrayDeque<>();
            while (token(parser) != XmlPullParser.END_DOCUMENT) {
                if (start(parser, "navPoint", NCX)) {
                    points.push(new NavigationPoint());
                } else if (!points.isEmpty() && start(parser, "text", NCX)) {
                    points.peek().label = metadata(parser);
                } else if (!points.isEmpty() && start(parser, "content", NCX)) {
                    points.peek().link = attr(parser, "src");
                } else if (!points.isEmpty() && parser.getEventType() == XmlPullParser.END_TAG
                        && "navPoint".equals(parser.getName()) && NCX.equals(parser.getNamespace())) {
                    NavigationPoint point = points.pop();
                    putNavigationTitle(result, source, point.link, point.label);
                }
            }
        }
        return result;
    }

    private static final class NavigationPoint {
        String label = "";
        String link;
    }

    private static void putNavigationTitle(Map<String, String> titles, String source, String link, String label) {
        if (label.isEmpty()) return;
        try {
            titles.putIfAbsent(resolve(source, link), label);
        } catch (IOException unsupportedLink) {
            // The navigation document may link to extras that are never opened by this reader.
        }
    }

    private static Chapter chapter(XmlPullParser parser) throws IOException, XmlPullParserException {
        StringBuilder text = new StringBuilder();
        String chapterTitle = "";
        int bodyDepth = -1;
        int skipDepth = -1;
        int headingDepth = -1;
        int headingStart = 0;
        while (token(parser) != XmlPullParser.END_DOCUMENT) {
            int depth = parser.getDepth();
            int event = parser.getEventType();
            if (skipDepth >= 0) {
                if (event == XmlPullParser.END_TAG && depth == skipDepth) skipDepth = -1;
                continue;
            }
            if (start(parser, "body", XHTML)) {
                bodyDepth = depth;
                continue;
            }
            if (bodyDepth < 0) continue;
            if (event == XmlPullParser.START_TAG || event == XmlPullParser.END_TAG) {
                String name = parser.getName();
                if (depth == bodyDepth && event == XmlPullParser.END_TAG) break;
                if (event == XmlPullParser.START_TAG
                        && (!XHTML.equals(parser.getNamespace()) || SKIPPED.contains("|" + name + "|")
                        || attr(parser, "hidden") != null || "true".equals(attr(parser, "aria-hidden")))) {
                    skipDepth = depth;
                    continue;
                }
                if (chapterTitle.isEmpty() && headingDepth < 0 && event == XmlPullParser.START_TAG
                        && name.matches("h[1-6]")) {
                    headingDepth = depth;
                    headingStart = text.length();
                }
                if (headingDepth == depth && event == XmlPullParser.END_TAG) {
                    chapterTitle = compact(text.substring(headingStart), 180);
                    headingDepth = -1;
                }
                if (BLOCKS.contains("|" + name + "|")) paragraph(text);
            } else if (event == XmlPullParser.TEXT || event == XmlPullParser.CDSECT
                    || event == XmlPullParser.ENTITY_REF || event == XmlPullParser.IGNORABLE_WHITESPACE) {
                appendText(text, parser.getText());
                if (text.length() > MAX_CHAPTER_CHARS) throw new IOException("EPUB chapter text limit");
            }
        }
        return new Chapter(chapterTitle, text.toString().trim());
    }

    private static void appendText(StringBuilder out, String value) {
        if (value == null) return;
        for (int i = 0; i < value.length(); i++) {
            char current = value.charAt(i);
            if (Character.isWhitespace(current) || Character.isSpaceChar(current)) {
                if (out.length() != 0 && out.charAt(out.length() - 1) > ' ') out.append(' ');
            } else {
                out.append(current);
            }
        }
    }

    private static void paragraph(StringBuilder text) {
        int end = text.length();
        while (end > 0 && text.charAt(end - 1) <= ' ') end--;
        text.setLength(end);
        if (end > 0) text.append("\n\n");
    }

    private static Map<String, ZipEntry> index(ZipFile archive) throws IOException {
        Map<String, ZipEntry> entries = new HashMap<>();
        Set<String> names = new HashSet<>();
        long expanded = 0;
        Enumeration<? extends ZipEntry> all = archive.entries();
        while (all.hasMoreElements()) {
            checkInterrupted();
            ZipEntry entry = all.nextElement();
            String name = entry.getName();
            String path = entry.isDirectory() ? name.substring(0, name.length() - 1) : name;
            if (!safeName(path) || !names.add(path) || names.size() > MAX_ENTRIES) {
                throw new IOException("Invalid EPUB member");
            }
            long size = entry.getSize();
            if (size < 0 || size > MAX_EXPANDED_BYTES - expanded) throw new IOException("EPUB expansion limit");
            expanded += size;
            if (!entry.isDirectory()) entries.put(path, entry);
        }
        for (String path : entries.keySet()) {
            int separator = path.indexOf('/');
            while (separator >= 0) {
                if (entries.containsKey(path.substring(0, separator))) throw new IOException("Conflicting EPUB paths");
                separator = path.indexOf('/', separator + 1);
            }
        }
        return entries;
    }

    private static boolean safeName(String name) {
        if (name.length() > 1024 || name.indexOf('\\') >= 0 || name.indexOf(':') >= 0
                || name.chars().anyMatch(Character::isISOControl)) return false;
        for (String part : name.split("/", -1)) {
            if (part.isEmpty() || ".".equals(part) || "..".equals(part)) return false;
        }
        return true;
    }

    private static String resolve(String base, String href) throws IOException {
        if (href == null) throw new IOException("EPUB path missing");
        try {
            URI ref = new URI(href);
            String path = ref.getPath();
            if (ref.isAbsolute() || ref.getRawAuthority() != null || ref.getRawQuery() != null
                    || path == null || path.isEmpty() || path.startsWith("/")) throw new IOException("Invalid EPUB link");
            ArrayDeque<String> parts = new ArrayDeque<>();
            int slash = base.lastIndexOf('/');
            String combined = (slash < 0 ? "" : base.substring(0, slash + 1)) + path;
            for (String part : combined.split("/", -1)) {
                if ("..".equals(part)) {
                    if (parts.isEmpty()) throw new IOException("EPUB link outside archive");
                    parts.removeLast();
                } else if (!".".equals(part)) {
                    if (!safeName(part)) throw new IOException("Invalid EPUB path");
                    parts.addLast(part);
                }
            }
            if (parts.isEmpty()) throw new IOException("Empty EPUB path");
            return android.text.TextUtils.join("/", parts);
        } catch (URISyntaxException error) {
            throw new IOException("Invalid EPUB link", error);
        }
    }

    private static byte[] readEntry(ZipFile archive, Map<String, ZipEntry> entries, String path, int limit)
            throws IOException {
        ZipEntry entry = entries.get(path);
        if (entry == null || entry.getSize() > limit) throw new IOException("Missing or oversized EPUB resource");
        try (InputStream stream = archive.getInputStream(entry); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            CRC32 crc = new CRC32();
            int size;
            while ((size = stream.read(buffer)) != -1) {
                checkInterrupted();
                if (size > limit - output.size()) throw new IOException("EPUB resource limit");
                output.write(buffer, 0, size);
                crc.update(buffer, 0, size);
            }
            if (output.size() != entry.getSize() || crc.getValue() != entry.getCrc()) {
                throw new IOException("Invalid EPUB member integrity");
            }
            return output.toByteArray();
        }
    }

    static void checkInterrupted() throws IOException {
        if (Thread.currentThread().isInterrupted()) throw new IOException("EPUB operation interrupted");
    }

    private static XmlPullParser xml(byte[] content) throws XmlPullParserException {
        XmlPullParser parser = Xml.newPullParser();
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true);
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false);
        parser.setInput(new ByteArrayInputStream(content), null);
        return parser;
    }

    private static int token(XmlPullParser parser) throws IOException, XmlPullParserException {
        checkInterrupted();
        int token = parser.nextToken();
        // Retain EPUB 2 external DOCTYPE compatibility, but leave DTD processing off.
        if (token == XmlPullParser.DOCDECL && (parser.getText() == null || parser.getText().contains("["))
                || parser.getDepth() > 64) throw new IOException("Unsupported EPUB XML declaration or depth");
        return token;
    }

    private static boolean start(XmlPullParser parser, String name, String namespace) throws XmlPullParserException {
        return parser.getEventType() == XmlPullParser.START_TAG
                && name.equals(parser.getName()) && namespace.equals(parser.getNamespace());
    }

    private static String attr(XmlPullParser parser, String name) {
        return parser.getAttributeValue("", name);
    }

    private static String metadata(XmlPullParser parser) throws IOException, XmlPullParserException {
        int depth = parser.getDepth();
        StringBuilder value = new StringBuilder();
        while (token(parser) != XmlPullParser.END_DOCUMENT) {
            if (parser.getEventType() == XmlPullParser.END_TAG && parser.getDepth() == depth) break;
            if (parser.getEventType() == XmlPullParser.TEXT && value.length() <= 180) value.append(parser.getText());
        }
        return compact(value.toString(), 180);
    }

    private static String compact(String input, int limit) {
        String value = input.replaceAll("[\\p{Cntrl}\\u202A-\\u202E\\u2066-\\u2069]", " ").trim();
        return value.length() > limit ? value.substring(0, limit) : value;
    }
}
