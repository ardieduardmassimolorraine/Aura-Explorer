package com.atlascompany.aura;

import android.os.Looper;

import com.atlascompany.aura.link.Requester;

import java.io.File;
import java.io.FileFilter;
import java.util.ArrayList;
import java.util.List;

/**
 * A file or folder on a connected device, so a panel can show it like any other. Its path starts with
 * "/@aura/", which exists nowhere on this phone: anything that treats it as a local file simply fails.
 * What it knows comes from the listing; only listFiles talks to the other device.
 */
final class Remote extends File {
    private static final long serialVersionUID = 1L;
    private static final String ROOT = "/@aura/";

    final String device, rel;
    private final boolean folder;
    private final long size, modified;

    private Remote(String device, String rel, boolean folder, long size, long modified) {
        super(ROOT + device + (rel.isEmpty() ? "" : "/" + rel));
        this.device = device;
        this.rel = rel;
        this.folder = folder;
        this.size = size;
        this.modified = modified;
    }

    static boolean is(File f) { return f != null && f.getPath().startsWith(ROOT); }

    /** The top of what the device shares. */
    static Remote root(String device) { return new Remote(device, "", true, 0, 0); }

    /** The same place again, from a path kept while a screen was made anew. */
    static Remote folder(String path) {
        String rest = path.substring(ROOT.length());
        int slash = rest.indexOf('/');
        return slash < 0 ? root(rest) : new Remote(rest.substring(0, slash), rest.substring(slash + 1), true, 0, 0);
    }

    static Remote of(File f) { return f instanceof Remote ? (Remote) f : folder(f.getPath()); }

    /** A name the other device sent is used only if it cannot lead anywhere else. */
    static boolean safe(String name) {
        return !name.isEmpty() && !name.contains("/") && !name.equals(".") && !name.equals("..");
    }

    static String join(String folder, String name) { return folder.isEmpty() ? name : folder + "/" + name; }

    Remote child(Requester.Item i) { return new Remote(device, join(rel, i.name), i.folder, i.size, i.modified); }

    Remote child(String name, boolean directory) { return new Remote(device, join(rel, name), directory, 0, 0); }

    @Override public String getName() { return rel.isEmpty() ? Devices.name(device) : super.getName(); }
    @Override public boolean exists() { return true; }
    @Override public boolean isDirectory() { return folder; }
    @Override public boolean isFile() { return !folder; }
    @Override public boolean isHidden() { return false; }
    @Override public boolean canRead() { return true; }
    @Override public boolean canWrite() { return true; }
    @Override public long length() { return size; }
    @Override public long lastModified() { return modified; }

    @Override public File getParentFile() {
        if (rel.isEmpty()) return null;
        int slash = rel.lastIndexOf('/');
        return slash < 0 ? root(device) : new Remote(device, rel.substring(0, slash), true, 0, 0);
    }

    @Override public String getParent() {
        File parent = getParentFile();
        return parent == null ? null : parent.getPath();
    }

    /** Asks the other device; never on the main thread, where it answers null. */
    @Override public File[] listFiles() {
        if (Looper.myLooper() == Looper.getMainLooper()) return null;
        try {
            List<File> out = new ArrayList<>();
            for (Requester.Item i : Devices.requester(device).list(rel).items)
                if (safe(i.name)) out.add(child(i));
            return out.toArray(new File[0]);
        } catch (Exception e) {
            return null;
        }
    }

    @Override public File[] listFiles(FileFilter filter) {
        File[] all = listFiles();
        if (all == null) return null;
        List<File> out = new ArrayList<>();
        for (File f : all) if (filter == null || filter.accept(f)) out.add(f);
        return out.toArray(new File[0]);
    }

    @Override public String[] list() { return null; }
}
