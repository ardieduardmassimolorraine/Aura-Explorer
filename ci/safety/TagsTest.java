package com.atlascompany.aura;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Random;

/** Changing labels must never change the sound. Runs on the computer. */
public class TagsTest {
    private static int checks;

    private static void check(boolean ok, String what) {
        checks++;
        if (!ok) throw new AssertionError(what);
    }

    private static byte[] sound(int n) {
        byte[] b = new byte[n];
        new Random(7).nextBytes(b);
        b[0] = (byte) 0xFF;
        return b;
    }

    private static byte[] join(byte[]... parts) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] p : parts) out.write(p);
        return out.toByteArray();
    }

    private static byte[] le(int n) { return new byte[]{(byte) n, (byte) (n >> 8), (byte) (n >> 16), (byte) (n >> 24)}; }

    private static boolean contains(byte[] all, byte[] part) {
        outer:
        for (int i = 0; i + part.length <= all.length; i++) {
            for (int j = 0; j < part.length; j++) if (all[i + j] != part[j]) continue outer;
            return true;
        }
        return false;
    }

    public static void main(String[] args) throws Exception {
        File room = Files.createTempDirectory("tags").toFile();
        byte[] audio = sound(200_001), cover = sound(5_001);
        byte[] old = new byte[128];
        old[0] = 'T';
        old[1] = 'A';
        old[2] = 'G';
        byte[] info = join("fmt ".getBytes(), le(16), new byte[16], "data".getBytes(), le(audio.length), audio, new byte[1]);
        byte[][] files = {
                audio,
                join(audio, old),
                join("fLaC".getBytes(), new byte[]{(byte) 0x80, 0, 0, 34}, new byte[34], audio),
                join("RIFF".getBytes(), le(4 + info.length), "WAVE".getBytes(), info),
        };
        String[] names = {"a.mp3", "b.mp3", "c.flac", "d.wav"};
        for (int i = 0; i < names.length; i++) {
            File f = new File(room, names[i]);
            Files.write(f.toPath(), files[i]);
            AudioTags.Tags t = new AudioTags.Tags();
            t.title = "Canción número " + i;
            t.artist = "Ardi";
            t.album = "Atlas";
            t.cover = cover;
            AudioTags.write(f, t);
            AudioTags.Tags back = AudioTags.read(f);
            check(t.title.equals(back.title), names[i] + " title " + back.title);
            check("Ardi".equals(back.artist) && "Atlas".equals(back.album), names[i] + " artist and album");
            check(Arrays.equals(cover, back.cover), names[i] + " cover");
            check(contains(Files.readAllBytes(f.toPath()), audio), names[i] + " sound untouched");
            // Changing one thing leaves the others.
            AudioTags.Tags one = new AudioTags.Tags();
            one.artist = "Otro";
            AudioTags.write(f, one);
            back = AudioTags.read(f);
            check("Otro".equals(back.artist) && t.title.equals(back.title) && Arrays.equals(cover, back.cover), names[i] + " keeps the rest");
            check(contains(Files.readAllBytes(f.toPath()), audio), names[i] + " sound still untouched");
            // The same change twice gives the very same file.
            byte[] once = Files.readAllBytes(f.toPath());
            AudioTags.write(f, one);
            check(once.length == f.length(), names[i] + " does not grow");
        }
        for (String name : new String[]{"bad.flac", "bad.wav"}) {
            File f = new File(room, name);
            Files.write(f.toPath(), audio);
            AudioTags.Tags t = new AudioTags.Tags();
            t.title = "x";
            try {
                AudioTags.write(f, t);
                check(false, name + " should be refused");
            } catch (IOException expected) {
                check(Arrays.equals(audio, Files.readAllBytes(f.toPath())), name + " left alone");
            }
        }
        check(room.list().length == names.length + 2, "no leftovers");
        System.out.println("TAGS OK: " + checks + " checks");
    }
}
