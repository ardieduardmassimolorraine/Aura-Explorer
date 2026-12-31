package com.atlascompany.aura;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Enumeration;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** The words inside a file, for searching: plain text and code, Word, Excel, PowerPoint and OpenDocument. */
final class Contents {
    private static final int MOST = 2 * 1024 * 1024;
    private static final String PACKED = " docx xlsx pptx odt ods odp ";

    /** Null when the file has no words that can be read. Only the first 2 MB are looked at. */
    static String read(File f) {
        try {
            if (PACKED.contains(" " + Ui.ext(f) + " ")) return packed(f);
            if (!Ui.isText(f)) return null;
            try (InputStream in = new FileInputStream(f)) {
                return new String(some(in, MOST), StandardCharsets.UTF_8);
            }
        } catch (IOException | RuntimeException | OutOfMemoryError unreadable) {
            return null;
        }
    }

    private static String packed(File f) throws IOException {
        StringBuilder text = new StringBuilder();
        try (ZipFile zip = new ZipFile(f)) {
            Enumeration<? extends ZipEntry> all = zip.entries();
            while (all.hasMoreElements() && text.length() < MOST) {
                ZipEntry e = all.nextElement();
                String n = e.getName();
                if (!n.equals("word/document.xml") && !n.equals("xl/sharedStrings.xml") && !n.equals("content.xml")
                        && !(n.startsWith("ppt/slides/") && n.endsWith(".xml"))) continue;
                try (InputStream in = zip.getInputStream(e)) {
                    String xml = new String(some(in, MOST * 2), StandardCharsets.UTF_8);
                    // Ends of paragraphs and cells are spaces; other tags can split a word, so they vanish.
                    text.append(xml.replaceAll("</(w:p|a:p|text:p|si)>", " ").replaceAll("<[^>]*>", "")
                            .replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&"))
                            .append(' ');
                }
            }
        }
        return text.toString();
    }

    private static byte[] some(InputStream in, int most) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[1 << 14];
        int n;
        while (out.size() < most && (n = in.read(buf)) > 0) out.write(buf, 0, n);
        return out.toByteArray();
    }

    /** A few words around the first place the word appears. */
    static String around(String text, String word) {
        if (word == null) return null;
        int at = text.toLowerCase(Locale.ROOT).indexOf(word);
        if (at < 0) return null;
        int from = Math.max(0, at - 18), to = Math.min(text.length(), at + word.length() + 30);
        return (from > 0 ? "…" : "") + text.substring(from, to).replaceAll("\\s+", " ").trim() + (to < text.length() ? "…" : "");
    }
}
