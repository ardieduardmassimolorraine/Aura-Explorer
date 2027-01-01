package com.atlascompany.aura;

import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Title, artist, album and cover of MP3, FLAC and WAV files. Only the labels are rewritten: the
 * sound is copied byte for byte into a new file, compared, and only then put in place of the old one.
 */
final class AudioTags {
    static final class Tags {
        String title, artist, album;
        byte[] cover;
        String coverType = "image/jpeg";
        int coverWidth, coverHeight;
    }

    private static final String UNSAFE = "This file's tags are in a form Aura cannot change safely";

    static boolean supports(File f) {
        String n = f.getName().toLowerCase(Locale.ROOT);
        return n.endsWith(".mp3") || n.endsWith(".flac") || n.endsWith(".wav");
    }

    /** Where the sound itself is inside a file. */
    private static final class Span {
        final long from, length;
        Span(long from, long length) { this.from = from; this.length = length; }
    }

    static Tags read(File f) throws IOException {
        try (RandomAccessFile in = new RandomAccessFile(f, "r")) {
            String n = f.getName().toLowerCase(Locale.ROOT);
            if (n.endsWith(".flac")) return readFlac(in);
            if (n.endsWith(".wav")) return readWav(in);
            Id3 id3 = Id3.at(in, 0);
            return id3 == null ? new Tags() : id3.tags();
        }
    }

    /** Fields left null stay as they are. */
    static void write(File f, Tags change) throws IOException {
        String n = f.getName().toLowerCase(Locale.ROOT);
        if (!supports(f)) throw new IOException(UNSAFE);
        File part = new File(f.getParentFile(), ".aura-tag-" + System.nanoTime() + ".part");
        long length = f.length(), modified = f.lastModified();
        try {
            Span before, after;
            try (RandomAccessFile in = new RandomAccessFile(f, "r");
                 FileOutputStream file = new FileOutputStream(part)) {
                BufferedOutputStream out = new BufferedOutputStream(file, 1 << 16);
                if (n.endsWith(".flac")) before = writeFlac(in, out, change);
                else if (n.endsWith(".wav")) before = writeWav(in, out, change);
                else before = writeMp3(in, out, change);
                out.flush();
                file.getFD().sync();
            }
            try (RandomAccessFile made = new RandomAccessFile(part, "r")) {
                after = n.endsWith(".flac") ? flacSound(made) : n.endsWith(".wav") ? wavSound(made) : mp3Sound(made);
            }
            if (before.length != after.length || !Arrays.equals(digest(f, before), digest(part, after)))
                throw new IOException("The sound would have changed, so nothing was touched");
            if (f.length() != length || f.lastModified() != modified) throw new IOException("The file changed meanwhile");
            if (!part.renameTo(f)) throw new IOException("Could not save the file");
        } finally {
            part.delete();
        }
    }

    // ---------- MP3 and the ID3 block ----------

    private static final class Frame {
        final String id;
        final byte[] flags, body;
        Frame(String id, byte[] flags, byte[] body) { this.id = id; this.flags = flags; this.body = body; }
    }

    private static final class Id3 {
        int version = 3;
        long size;
        final List<Frame> frames = new ArrayList<>();

        /** The tag starting at this place, or null when there is none. */
        static Id3 at(RandomAccessFile in, long from) throws IOException {
            if (in.length() - from < 10) return null;
            byte[] head = bytes(in, from, 10);
            if (head[0] != 'I' || head[1] != 'D' || head[2] != '3') return null;
            Id3 tag = new Id3();
            tag.version = head[3] & 255;
            int flags = head[5] & 255, body = syncsafe(head, 6);
            if (tag.version < 3 || tag.version > 4 || (flags & 0x80) != 0 || body < 0 || from + 10 + body > in.length())
                throw new IOException(UNSAFE);
            tag.size = 10 + body + ((flags & 0x10) != 0 ? 10 : 0);
            byte[] all = bytes(in, from + 10, body);
            int p = 0;
            if ((flags & 0x40) != 0) p = tag.version == 3 ? 4 + big(all, 0) : syncsafe(all, 0);
            while (p + 10 <= all.length && all[p] != 0) {
                String id = new String(all, p, 4, StandardCharsets.ISO_8859_1);
                int n = tag.version == 4 ? syncsafe(all, p + 4) : big(all, p + 4);
                if (!id.matches("[A-Z0-9]{4}") || n < 0 || p + 10 + n > all.length) throw new IOException(UNSAFE);
                tag.frames.add(new Frame(id, Arrays.copyOfRange(all, p + 8, p + 10), Arrays.copyOfRange(all, p + 10, p + 10 + n)));
                p += 10 + n;
            }
            return tag;
        }

        Tags tags() {
            Tags t = new Tags();
            for (Frame f : frames) {
                if (f.body.length < 2) continue;
                if (f.id.equals("TIT2")) t.title = text(f.body);
                else if (f.id.equals("TPE1")) t.artist = text(f.body);
                else if (f.id.equals("TALB")) t.album = text(f.body);
                else if (f.id.equals("APIC")) {
                    int p = 1;
                    while (p < f.body.length && f.body[p] != 0) p++;
                    String type = new String(f.body, 1, p - 1, StandardCharsets.ISO_8859_1);
                    p += 2;
                    boolean wide = f.body[0] == 1 || f.body[0] == 2;
                    while (p < f.body.length && (f.body[p] != 0 || wide && p + 1 < f.body.length && f.body[p + 1] != 0)) p += wide ? 2 : 1;
                    p += wide ? 2 : 1;
                    if (p < f.body.length) {
                        t.cover = Arrays.copyOfRange(f.body, p, f.body.length);
                        t.coverType = type;
                    }
                }
            }
            return t;
        }

        private static String text(byte[] b) {
            Charset c = b[0] == 1 ? StandardCharsets.UTF_16 : b[0] == 2 ? StandardCharsets.UTF_16BE
                    : b[0] == 3 ? StandardCharsets.UTF_8 : StandardCharsets.ISO_8859_1;
            String s = new String(b, 1, b.length - 1, c);
            int end = s.indexOf('\0');
            return end < 0 ? s : s.substring(0, end);
        }

        private void set(String id, String value) throws IOException {
            if (value == null) return;
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            if (version == 4) {
                b.write(3);
                b.write(value.getBytes(StandardCharsets.UTF_8));
            } else {
                b.write(1);
                b.write(0xFF);
                b.write(0xFE);
                b.write(value.getBytes(StandardCharsets.UTF_16LE));
            }
            frames.removeIf(f -> f.id.equals(id));
            frames.add(new Frame(id, new byte[2], b.toByteArray()));
        }

        byte[] with(Tags change) throws IOException {
            set("TIT2", change.title);
            set("TPE1", change.artist);
            set("TALB", change.album);
            if (change.cover != null) {
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                b.write(0);
                b.write(change.coverType.getBytes(StandardCharsets.ISO_8859_1));
                b.write(0);
                b.write(3);
                b.write(0);
                b.write(change.cover);
                frames.removeIf(f -> f.id.equals("APIC"));
                frames.add(new Frame("APIC", new byte[2], b.toByteArray()));
            }
            ByteArrayOutputStream body = new ByteArrayOutputStream();
            for (Frame f : frames) {
                body.write(f.id.getBytes(StandardCharsets.ISO_8859_1));
                body.write(version == 4 ? toSyncsafe(f.body.length) : toBig(f.body.length));
                body.write(f.flags);
                body.write(f.body);
            }
            if (body.size() >= 1 << 28) throw new IOException(UNSAFE);
            ByteArrayOutputStream all = new ByteArrayOutputStream();
            all.write(new byte[]{'I', 'D', '3', (byte) version, 0, 0});
            all.write(toSyncsafe(body.size()));
            body.writeTo(all);
            return all.toByteArray();
        }
    }

    private static boolean hasOldTag(RandomAccessFile in) throws IOException {
        if (in.length() < 128) return false;
        byte[] b = bytes(in, in.length() - 128, 3);
        return b[0] == 'T' && b[1] == 'A' && b[2] == 'G';
    }

    private static Span mp3Sound(RandomAccessFile in) throws IOException {
        Id3 tag = Id3.at(in, 0);
        long from = tag == null ? 0 : tag.size;
        return new Span(from, in.length() - from - (hasOldTag(in) ? 128 : 0));
    }

    private static Span writeMp3(RandomAccessFile in, OutputStream out, Tags change) throws IOException {
        Id3 tag = Id3.at(in, 0);
        Span sound = mp3Sound(in);
        out.write((tag == null ? new Id3() : tag).with(change));
        copy(in, out, sound.from, sound.length);
        if (hasOldTag(in)) {
            // The small tag some old players read, at the very end.
            byte[] old = bytes(in, in.length() - 128, 128);
            field(old, 3, change.title);
            field(old, 33, change.artist);
            field(old, 63, change.album);
            out.write(old);
        }
        return sound;
    }

    private static void field(byte[] tag, int at, String value) {
        if (value == null) return;
        byte[] b = value.getBytes(StandardCharsets.ISO_8859_1);
        Arrays.fill(tag, at, at + 30, (byte) 0);
        System.arraycopy(b, 0, tag, at, Math.min(30, b.length));
    }

    // ---------- FLAC ----------

    private static final class Block {
        final int type;
        final byte[] body;
        Block(int type, byte[] body) { this.type = type; this.body = body; }
    }

    /** Reads the label blocks and returns where the sound starts. */
    private static long flac(RandomAccessFile in, List<Block> blocks) throws IOException {
        Id3 front = Id3.at(in, 0);
        long at = front == null ? 0 : front.size;
        if (in.length() < at + 8 || !new String(bytes(in, at, 4), StandardCharsets.ISO_8859_1).equals("fLaC")) throw new IOException(UNSAFE);
        at += 4;
        boolean last = false;
        while (!last) {
            if (at + 4 > in.length()) throw new IOException(UNSAFE);
            byte[] head = bytes(in, at, 4);
            last = (head[0] & 0x80) != 0;
            int n = (head[1] & 255) << 16 | (head[2] & 255) << 8 | (head[3] & 255);
            if (at + 4 + n > in.length()) throw new IOException(UNSAFE);
            blocks.add(new Block(head[0] & 0x7F, bytes(in, at + 4, n)));
            at += 4 + n;
        }
        return at;
    }

    private static Span flacSound(RandomAccessFile in) throws IOException {
        long from = flac(in, new ArrayList<>());
        return new Span(from, in.length() - from);
    }

    /** The vendor line first, then every "KEY=value" comment. */
    private static List<byte[]> comments(byte[] b) throws IOException {
        List<byte[]> out = new ArrayList<>();
        try {
            int n = little(b, 0), p = 4 + n;
            out.add(Arrays.copyOfRange(b, 4, p));
            int count = little(b, p);
            p += 4;
            for (int i = 0; i < count; i++) {
                int len = little(b, p);
                if (len < 0 || p + 4 + len > b.length) throw new IOException(UNSAFE);
                out.add(Arrays.copyOfRange(b, p + 4, p + 4 + len));
                p += 4 + len;
            }
        } catch (IndexOutOfBoundsException | IllegalArgumentException broken) {
            throw new IOException(UNSAFE);
        }
        return out;
    }

    private static String commentKey(byte[] line) {
        String s = new String(line, StandardCharsets.UTF_8);
        int equals = s.indexOf('=');
        return equals < 0 ? "" : s.substring(0, equals).toUpperCase(Locale.ROOT);
    }

    private static Tags readFlac(RandomAccessFile in) throws IOException {
        List<Block> blocks = new ArrayList<>();
        flac(in, blocks);
        Tags t = new Tags();
        for (Block block : blocks) {
            if (block.type == 4) {
                List<byte[]> all = comments(block.body);
                for (int i = 1; i < all.size(); i++) {
                    String s = new String(all.get(i), StandardCharsets.UTF_8), key = commentKey(all.get(i));
                    String value = s.substring(s.indexOf('=') + 1);
                    if (key.equals("TITLE")) t.title = value;
                    else if (key.equals("ARTIST")) t.artist = value;
                    else if (key.equals("ALBUM")) t.album = value;
                }
            } else if (block.type == 6 && block.body.length > 32) {
                byte[] b = block.body;
                int mime = big(b, 4), desc = big(b, 8 + mime), data = 8 + mime + 4 + desc + 16;
                if (mime >= 0 && desc >= 0 && data + 4 <= b.length) {
                    t.coverType = new String(b, 8, mime, StandardCharsets.ISO_8859_1);
                    t.cover = Arrays.copyOfRange(b, data + 4, Math.min(b.length, data + 4 + big(b, data)));
                }
            }
        }
        return t;
    }

    private static Span writeFlac(RandomAccessFile in, OutputStream out, Tags change) throws IOException {
        List<Block> blocks = new ArrayList<>();
        long sound = flac(in, blocks);
        Id3 front = Id3.at(in, 0);
        List<byte[]> lines = null;
        List<Block> keep = new ArrayList<>();
        for (Block b : blocks) {
            if (b.type == 4) lines = comments(b.body);
            else if (b.type == 1) continue;
            else if (b.type == 6 && change.cover != null && b.body.length > 4 && big(b.body, 0) == 3) continue;
            else keep.add(b);
        }
        if (lines == null) {
            lines = new ArrayList<>();
            lines.add("Aura Explorer".getBytes(StandardCharsets.UTF_8));
        }
        byte[] vendor = lines.remove(0);
        String[][] fresh = {{"TITLE", change.title}, {"ARTIST", change.artist}, {"ALBUM", change.album}};
        for (String[] f : fresh) {
            if (f[1] == null) continue;
            lines.removeIf(l -> commentKey(l).equals(f[0]));
            lines.add((f[0] + "=" + f[1]).getBytes(StandardCharsets.UTF_8));
        }
        if (change.cover != null) lines.removeIf(l -> commentKey(l).equals("METADATA_BLOCK_PICTURE"));
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        b.write(toLittle(vendor.length));
        b.write(vendor);
        b.write(toLittle(lines.size()));
        for (byte[] l : lines) {
            b.write(toLittle(l.length));
            b.write(l);
        }
        // The stream description must stay first.
        keep.add(Math.min(1, keep.size()), new Block(4, b.toByteArray()));
        if (change.cover != null) {
            ByteArrayOutputStream p = new ByteArrayOutputStream();
            byte[] mime = change.coverType.getBytes(StandardCharsets.ISO_8859_1);
            p.write(toBig(3));
            p.write(toBig(mime.length));
            p.write(mime);
            p.write(toBig(0));
            p.write(toBig(change.coverWidth));
            p.write(toBig(change.coverHeight));
            p.write(toBig(24));
            p.write(toBig(0));
            p.write(toBig(change.cover.length));
            p.write(change.cover);
            keep.add(new Block(6, p.toByteArray()));
        }
        if (front != null) copy(in, out, 0, front.size);
        out.write("fLaC".getBytes(StandardCharsets.ISO_8859_1));
        for (int i = 0; i < keep.size(); i++) {
            Block block = keep.get(i);
            int n = block.body.length;
            if (n > 0xFFFFFF) throw new IOException("That cover picture is too large");
            out.write(block.type | (i == keep.size() - 1 ? 0x80 : 0));
            out.write(n >> 16);
            out.write(n >> 8);
            out.write(n);
            out.write(block.body);
        }
        Span span = new Span(sound, in.length() - sound);
        copy(in, out, span.from, span.length);
        return span;
    }

    // ---------- WAV ----------

    private static final class Chunk {
        final String id;
        final long at, length;
        Chunk(String id, long at, long length) { this.id = id; this.at = at; this.length = length; }
    }

    private static long riffEnd(RandomAccessFile in) throws IOException {
        if (in.length() < 12) throw new IOException(UNSAFE);
        byte[] head = bytes(in, 0, 12);
        if (!new String(head, 0, 4, StandardCharsets.ISO_8859_1).equals("RIFF")
                || !new String(head, 8, 4, StandardCharsets.ISO_8859_1).equals("WAVE")) throw new IOException(UNSAFE);
        return Math.min(in.length(), 8 + (little(head, 4) & 0xFFFFFFFFL));
    }

    private static List<Chunk> chunks(RandomAccessFile in) throws IOException {
        long end = riffEnd(in), at = 12;
        List<Chunk> out = new ArrayList<>();
        while (at + 8 <= end) {
            byte[] head = bytes(in, at, 8);
            long n = little(head, 4) & 0xFFFFFFFFL;
            if (at + 8 + n > end) throw new IOException(UNSAFE);
            out.add(new Chunk(new String(head, 0, 4, StandardCharsets.ISO_8859_1), at + 8, n));
            at += 8 + n + (n & 1);
        }
        return out;
    }

    private static Span wavSound(RandomAccessFile in) throws IOException {
        for (Chunk c : chunks(in)) if (c.id.equals("data")) return new Span(c.at, c.length);
        throw new IOException(UNSAFE);
    }

    private static boolean isInfo(RandomAccessFile in, Chunk c) throws IOException {
        return c.id.equals("LIST") && c.length >= 4 && new String(bytes(in, c.at, 4), StandardCharsets.ISO_8859_1).equals("INFO");
    }

    private static List<Frame> info(RandomAccessFile in, Chunk c) throws IOException {
        if (c.length > 1 << 20) throw new IOException(UNSAFE);
        byte[] b = bytes(in, c.at, (int) c.length);
        List<Frame> out = new ArrayList<>();
        int p = 4;
        while (p + 8 <= b.length) {
            int n = little(b, p + 4);
            if (n < 0 || p + 8 + n > b.length) throw new IOException(UNSAFE);
            out.add(new Frame(new String(b, p, 4, StandardCharsets.ISO_8859_1), null, Arrays.copyOfRange(b, p + 8, p + 8 + n)));
            p += 8 + n + (n & 1);
        }
        return out;
    }

    private static Tags readWav(RandomAccessFile in) throws IOException {
        Tags t = new Tags(), id3 = null;
        for (Chunk c : chunks(in)) {
            if (isInfo(in, c)) for (Frame f : info(in, c)) {
                String value = new String(f.body, StandardCharsets.UTF_8);
                int zero = value.indexOf('\0');
                if (zero >= 0) value = value.substring(0, zero);
                if (f.id.equals("INAM")) t.title = value;
                else if (f.id.equals("IART")) t.artist = value;
                else if (f.id.equals("IPRD")) t.album = value;
            }
            else if (c.id.equalsIgnoreCase("id3 ")) {
                Id3 tag = Id3.at(in, c.at);
                if (tag != null) id3 = tag.tags();
            }
        }
        if (id3 == null) return t;
        if (id3.title == null) id3.title = t.title;
        if (id3.artist == null) id3.artist = t.artist;
        if (id3.album == null) id3.album = t.album;
        return id3;
    }

    private static Span writeWav(RandomAccessFile in, OutputStream out, Tags change) throws IOException {
        List<Chunk> all = chunks(in), keep = new ArrayList<>();
        List<Frame> info = new ArrayList<>();
        Id3 id3 = new Id3();
        Span sound = wavSound(in);
        for (Chunk c : all) {
            if (isInfo(in, c)) info.addAll(info(in, c));
            else if (c.id.equalsIgnoreCase("id3 ")) {
                Id3 old = Id3.at(in, c.at);
                if (old != null) id3 = old;
            } else keep.add(c);
        }
        String[][] fresh = {{"INAM", change.title}, {"IART", change.artist}, {"IPRD", change.album}};
        for (String[] f : fresh) {
            if (f[1] == null) continue;
            info.removeIf(x -> x.id.equals(f[0]));
            info.add(new Frame(f[0], null, (f[1] + "\0").getBytes(StandardCharsets.UTF_8)));
        }
        ByteArrayOutputStream list = new ByteArrayOutputStream();
        list.write("INFO".getBytes(StandardCharsets.ISO_8859_1));
        for (Frame f : info) chunk(list, f.id, f.body);
        ByteArrayOutputStream labels = new ByteArrayOutputStream();
        chunk(labels, "LIST", list.toByteArray());
        chunk(labels, "id3 ", id3.with(change));
        long total = 4 + labels.size();
        for (Chunk c : keep) total += 8 + c.length + (c.length & 1);
        if (total > 0xFFFFFFFFL) throw new IOException(UNSAFE);
        out.write("RIFF".getBytes(StandardCharsets.ISO_8859_1));
        out.write(toLittle((int) total));
        out.write("WAVE".getBytes(StandardCharsets.ISO_8859_1));
        for (Chunk c : keep) {
            out.write(c.id.getBytes(StandardCharsets.ISO_8859_1));
            out.write(toLittle((int) c.length));
            copy(in, out, c.at, c.length);
            if ((c.length & 1) != 0) out.write(0);
        }
        labels.writeTo(out);
        // Anything after the sound file proper is kept as it was.
        long end = riffEnd(in);
        if ((end & 1) != 0 && end < in.length()) end++;
        copy(in, out, end, in.length() - end);
        return sound;
    }

    private static void chunk(OutputStream out, String id, byte[] body) throws IOException {
        out.write(id.getBytes(StandardCharsets.ISO_8859_1));
        out.write(toLittle(body.length));
        out.write(body);
        if ((body.length & 1) != 0) out.write(0);
    }

    // ---------- bytes ----------

    private static byte[] bytes(RandomAccessFile in, long at, int n) throws IOException {
        if (n < 0 || at + n > in.length() || n > 40 << 20) throw new IOException(UNSAFE);
        byte[] b = new byte[n];
        in.seek(at);
        in.readFully(b);
        return b;
    }

    private static void copy(RandomAccessFile in, OutputStream out, long from, long length) throws IOException {
        byte[] buf = new byte[1 << 16];
        in.seek(from);
        while (length > 0) {
            int n = in.read(buf, 0, (int) Math.min(buf.length, length));
            if (n < 0) throw new IOException("The file ended early");
            out.write(buf, 0, n);
            length -= n;
        }
    }

    private static byte[] digest(File f, Span span) throws IOException {
        try (RandomAccessFile in = new RandomAccessFile(f, "r")) {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[1 << 16];
            in.seek(span.from);
            long left = span.length;
            while (left > 0) {
                int n = in.read(buf, 0, (int) Math.min(buf.length, left));
                if (n < 0) throw new IOException("The file ended early");
                md.update(buf, 0, n);
                left -= n;
            }
            return md.digest();
        } catch (NoSuchAlgorithmException impossible) {
            throw new IOException(impossible);
        }
    }

    private static int syncsafe(byte[] b, int p) {
        if (((b[p] | b[p + 1] | b[p + 2] | b[p + 3]) & 0x80) != 0) return -1;
        return b[p] << 21 | b[p + 1] << 14 | b[p + 2] << 7 | b[p + 3];
    }

    private static byte[] toSyncsafe(int n) { return new byte[]{(byte) (n >> 21 & 127), (byte) (n >> 14 & 127), (byte) (n >> 7 & 127), (byte) (n & 127)}; }

    private static int big(byte[] b, int p) { return (b[p] & 255) << 24 | (b[p + 1] & 255) << 16 | (b[p + 2] & 255) << 8 | (b[p + 3] & 255); }

    private static byte[] toBig(int n) { return new byte[]{(byte) (n >> 24), (byte) (n >> 16), (byte) (n >> 8), (byte) n}; }

    private static int little(byte[] b, int p) { return (b[p] & 255) | (b[p + 1] & 255) << 8 | (b[p + 2] & 255) << 16 | (b[p + 3] & 255) << 24; }

    private static byte[] toLittle(int n) { return new byte[]{(byte) n, (byte) (n >> 8), (byte) (n >> 16), (byte) (n >> 24)}; }
}
