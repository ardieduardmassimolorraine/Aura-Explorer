package com.atlascompany.aura;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.junit.Assume.assumeTrue;

import android.os.Environment;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/** ZIP and RAR must never lose or corrupt anything, so every file is compared byte for byte. */
@RunWith(AndroidJUnit4.class)
public class ArchivesTest {
    private File in, out;
    private final FileOps.Progress quiet = name -> { };

    @Before public void clean() throws IOException {
        File work = new File(InstrumentationRegistry.getInstrumentation().getTargetContext().getCacheDir(), "archives");
        Fixtures.wipe(work);
        in = new File(work, "in");
        out = new File(work, "out");
        in.mkdirs();
        out.mkdirs();
    }

    private void verify(File folder) throws Exception {
        for (Map.Entry<String, String> e : Fixtures.manifest().entrySet()) {
            File f = new File(folder, e.getKey());
            assertTrue("missing " + e.getKey(), f.isFile());
            assertEquals("contents differ: " + e.getKey(), e.getValue(), Fixtures.sha256(f));
        }
        assertTrue("empty folder lost", new File(folder, "empty").isDirectory());
    }

    private void good(String name, String password, boolean locked) throws Exception {
        File archive = Fixtures.copy(name, in);
        assertEquals(name + " password detection", locked, Archives.needsPassword(archive));
        File dest = new File(out, name + "-out");
        Archives.extract(archive, dest, password, new AtomicBoolean(), quiet);
        verify(dest);
    }

    private void bad(File archive, String password) throws Exception {
        File dest = new File(out, archive.getName() + "-bad");
        try {
            Archives.extract(archive, dest, password, new AtomicBoolean(), quiet);
            fail(archive.getName() + " should have failed");
        } catch (IOException expected) {
            assertFalse("half-extracted files left behind for " + archive.getName(), dest.exists());
        }
    }

    @Test public void rar() throws Exception { good("plain.rar", "", false); }
    @Test public void rarWithPassword() throws Exception { good("pass.rar", "secret", true); }
    @Test public void rarWithHiddenNames() throws Exception { good("headers.rar", "secret", true); }
    @Test public void rarSolid() throws Exception { good("solid.rar", "", false); }

    @Test public void rar4() throws Exception {
        assumeTrue(Fixtures.exists("rar4.rar"));
        good("rar4.rar", "", false);
    }

    @Test public void rar4WithPassword() throws Exception {
        assumeTrue(Fixtures.exists("rar4pass.rar"));
        good("rar4pass.rar", "secret", true);
    }

    private File[] volumes() throws IOException {
        File[] parts = new File[3];
        for (int i = 0; i < 3; i++) parts[i] = Fixtures.copy("split.part" + (i + 1) + ".rar", in);
        return parts;
    }

    @Test public void rarInParts() throws Exception {
        File[] parts = volumes();
        assertFalse(Archives.needsPassword(parts[0]));
        File dest = new File(out, "split");
        Archives.extract(parts[0], dest, "", new AtomicBoolean(), quiet);
        verify(dest);
    }

    @Test public void rarWithMissingPartFails() throws Exception {
        File[] parts = volumes();
        assertTrue(parts[1].delete());
        bad(parts[0], "");
    }

    @Test public void sevenZip() throws Exception { good("plain.7z", "", false); }
    @Test public void sevenZipEncrypted() throws Exception { good("enc.7z", "secret", true); }
    @Test public void zip() throws Exception { good("tree.zip", "", false); }
    @Test public void zipLegacyPassword() throws Exception { good("legacy.zip", "secret", true); }
    @Test public void zipAesPassword() throws Exception { good("aes.zip", "secret", true); }
    @Test public void tar() throws Exception { good("tree.tar", "", false); }
    @Test public void tarGz() throws Exception { good("tree.tar.gz", "", false); }
    @Test public void tarBz2() throws Exception { good("tree.tar.bz2", "", false); }
    @Test public void tarXz() throws Exception { good("tree.tar.xz", "", false); }

    @Test public void wrongPasswordsFailCleanly() throws Exception {
        for (String name : new String[]{"pass.rar", "headers.rar", "enc.7z", "legacy.zip", "aes.zip"}) {
            File archive = Fixtures.copy(name, in);
            bad(archive, "wrong");
            bad(archive, "");
        }
    }

    @Test public void damagedArchivesFailCleanly() throws Exception {
        bad(Fixtures.copy("broken.rar", in), "");
        bad(Fixtures.copy("broken.zip", in), "");
    }

    @Test public void entriesCannotEscapeTheFolder() throws Exception {
        File archive = Fixtures.copy("slip.zip", in);
        try {
            Archives.extract(archive, new File(out, "slip"), "", new AtomicBoolean(), quiet);
        } catch (IOException ignored) { }
        assertFalse(new File(out, "evil.txt").exists());
    }

    @Test public void cancelLeavesNothing() throws Exception {
        File archive = Fixtures.copy("plain.rar", in);
        File dest = new File(out, "cancelled");
        try {
            Archives.extract(archive, dest, "", new AtomicBoolean(true), quiet);
            fail("should have been cancelled");
        } catch (IOException expected) {
            assertFalse(dest.exists());
        }
    }

    @Test public void existingFolderIsNeverTouched() throws Exception {
        File archive = Fixtures.copy("tree.zip", in);
        File dest = new File(out, "mine");
        assertTrue(dest.mkdirs());
        File keep = new File(dest, "keep.txt");
        assertTrue(keep.createNewFile());
        try {
            Archives.extract(archive, dest, "", new AtomicBoolean(), quiet);
            fail("should refuse an existing folder");
        } catch (IOException expected) {
            assertTrue(keep.exists());
        }
    }

    /** ZIPs made by the app are read back here, and again on the computer with 7-Zip. */
    @Test public void createdZipsAreComplete() throws Exception {
        File source = new File(out, "source");
        Archives.extract(Fixtures.copy("tree.zip", in), source, "", new AtomicBoolean(), quiet);
        List<File> children = Arrays.asList(source.listFiles());
        File shared = new File(Environment.getExternalStorageDirectory(), "Download/aura-made");
        Fixtures.wipe(shared);
        assertTrue(shared.mkdirs());
        for (String password : new String[]{"", "secret"}) {
            File zip = new File(shared, password.isEmpty() ? "made.zip" : "made-aes.zip");
            Archives.zip(children, zip, password, new AtomicBoolean(), quiet);
            assertEquals(!password.isEmpty(), Archives.needsPassword(zip));
            File dest = new File(out, zip.getName() + "-out");
            Archives.extract(zip, dest, password, new AtomicBoolean(), quiet);
            verify(dest);
        }
    }
}
