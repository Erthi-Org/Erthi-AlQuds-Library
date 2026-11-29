package org.alquds.library;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

final class EpubFixtures {
    static Map<String, String> book(boolean epub3) {
        Map<String, String> entries = new LinkedHashMap<>();
        entries.put("mimetype", "application/epub+zip");
        entries.put("META-INF/container.xml",
                "<container xmlns='urn:oasis:names:tc:opendocument:xmlns:container' version='1.0'>"
                + "<rootfiles><rootfile full-path='OPS/package.opf' media-type='application/oebps-package+xml'/>"
                + "</rootfiles></container>");
        entries.put("OPS/package.opf", "<package xmlns='http://www.idpf.org/2007/opf' version='"
                + (epub3 ? "3.0" : "2.0") + "'><metadata xmlns:dc='http://purl.org/dc/elements/1.1/'>"
                + "<dc:title>كتاب EPUB اصطناعي</dc:title><dc:creator>مؤلف تجريبي</dc:creator><dc:language>ar</dc:language>"
                + "</metadata><manifest><item id='c1' href='chapters/one.xhtml' media-type='application/xhtml+xml'/>"
                + "<item id='c2' href='chapters/two%20words.xhtml' media-type='application/xhtml+xml'/>"
                + (epub3 ? "<item id='nav' href='nav.xhtml' properties='nav' media-type='application/xhtml+xml'/>"
                         : "<item id='nav' href='book.ncx' media-type='application/x-dtbncx+xml'/>")
                + "</manifest><spine toc='nav' page-progression-direction='rtl'>"
                + "<itemref idref='c1'/><itemref idref='c2'/></spine></package>");
        entries.put("OPS/chapters/one.xhtml", xhtml("<h1>الفصل العربي</h1><p>قِرَاءَةٌ، عَرَبِيَّةٌ فِي القُدس.</p>"
                + "<script>IGNORE_SCRIPT</script><iframe src='https://example.invalid'>IGNORE_IFRAME</iframe>"
                + "<p hidden='hidden'>IGNORE_HIDDEN</p>"));
        entries.put("OPS/chapters/two words.xhtml", xhtml("<h1>English chapter</h1><p>Independent Latin text.</p>"));
        entries.put("OPS/nav.xhtml", xhtml("<nav xmlns:epub='http://www.idpf.org/2007/ops' epub:type='toc'>"
                + "<ol><li><a href='chapters/one.xhtml#heading'>باب عربي</a></li>"
                + "<li><a href='chapters/two%20words.xhtml'>Latin chapter</a></li></ol></nav>"));
        entries.put("OPS/book.ncx", "<!DOCTYPE ncx SYSTEM 'https://example.invalid/ncx.dtd'>"
                + "<ncx xmlns='http://www.daisy.org/z3986/2005/ncx/'><navMap>"
                + "<navPoint><navLabel><text>باب عربي</text></navLabel><content src='chapters/one.xhtml'/></navPoint>"
                + "<navPoint><navLabel><text>Latin chapter</text></navLabel>"
                + "<content src='chapters/two%20words.xhtml'/></navPoint></navMap></ncx>");
        return entries;
    }

    static String xhtml(String body) {
        return "<html xmlns='http://www.w3.org/1999/xhtml'><head><title>Synthetic</title></head><body>"
                + body + "</body></html>";
    }

    static byte[] archive(Map<String, String> entries) throws IOException {
        ByteArrayOutputStream result = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(result)) {
            for (Map.Entry<String, String> member : entries.entrySet()) {
                byte[] bytes = member.getValue().getBytes(StandardCharsets.UTF_8);
                ZipEntry entry = new ZipEntry(member.getKey());
                entry.setTime(0);
                if ("mimetype".equals(member.getKey())) {
                    CRC32 crc = new CRC32();
                    crc.update(bytes);
                    entry.setMethod(ZipEntry.STORED);
                    entry.setSize(bytes.length);
                    entry.setCrc(crc.getValue());
                }
                zip.putNextEntry(entry);
                zip.write(bytes);
                zip.closeEntry();
            }
        }
        return result.toByteArray();
    }
}
