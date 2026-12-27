import com.atlascompany.aura.link.ComputerSide;

import java.awt.Desktop;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/** One of the two places files live: this computer or the phone. */
abstract class Side {
    static final class Entry {
        final String name, path;
        final boolean folder;
        final long size, modified;

        Entry(String name, String path, boolean folder, long size, long modified) {
            this.name = name;
            this.path = path;
            this.folder = folder;
            this.size = size;
            this.modified = modified;
        }
    }

    long free = -1;

    abstract List<Entry> list(String path) throws IOException;
    abstract String parent(String path);
    abstract String join(String folder, String name);
    abstract String show(String path);
    abstract boolean writable(String path);
    abstract String mkdir(String folder, String name) throws IOException;
    abstract void rename(Entry e, String name) throws IOException;
    abstract void delete(Entry e) throws IOException;
    /** Into another folder of the same side, never over something else. */
    abstract void move(Entry e, String folder) throws IOException;

    static final class Computer extends Side {
        @Override List<Entry> list(String path) throws IOException {
            List<Entry> out = new ArrayList<>();
            if (path.isEmpty()) { // the drives
                free = -1;
                for (File drive : File.listRoots()) out.add(new Entry(drive.getPath(), drive.getPath(), true, 0, 0));
                return out;
            }
            File folder = new File(path);
            File[] files = folder.listFiles();
            if (files == null) throw new IOException(Ux.t("Cannot open this folder", "No se puede abrir esta carpeta"));
            free = folder.getUsableSpace();
            for (File f : files)
                if (!f.isHidden() && !f.getName().startsWith("."))
                    out.add(new Entry(f.getName(), f.getPath(), f.isDirectory(), f.isDirectory() ? 0 : f.length(), f.lastModified()));
            return out;
        }

        @Override String join(String folder, String name) { return new File(folder, name).getPath(); }

        @Override String parent(String path) {
            String up = new File(path).getParent();
            return up == null ? "" : up;
        }

        @Override String show(String path) { return path.isEmpty() ? Ux.t("Drives", "Unidades") : path; }

        @Override boolean writable(String path) { return !path.isEmpty(); }

        @Override String mkdir(String folder, String name) throws IOException {
            File f = new File(folder, safe(name));
            if (!f.mkdir()) throw new IOException(Ux.t("Could not create the folder", "No se pudo crear la carpeta"));
            return f.getPath();
        }

        @Override void rename(Entry e, String name) throws IOException {
            File from = new File(e.path), to = new File(from.getParentFile(), safe(name));
            if (to.exists() && !to.getName().equalsIgnoreCase(from.getName()) || !from.renameTo(to))
                throw new IOException(Ux.t("Could not rename", "No se pudo renombrar"));
        }

        @Override void delete(Entry e) throws IOException {
            // Only ever to the Recycle Bin.
            if (!Desktop.isDesktopSupported() || !Desktop.getDesktop().isSupported(Desktop.Action.MOVE_TO_TRASH)
                    || !Desktop.getDesktop().moveToTrash(new File(e.path)))
                throw new IOException(Ux.t("Could not move to the Recycle Bin", "No se pudo enviar a la Papelera"));
        }

        @Override void move(Entry e, String folder) throws IOException {
            File from = new File(e.path), into = new File(folder);
            if ((into.getCanonicalPath() + File.separator).startsWith(from.getCanonicalPath() + File.separator))
                throw new IOException(Ux.t("Cannot put a folder inside itself", "No se puede meter una carpeta dentro de sí misma"));
            if (into.getCanonicalFile().equals(from.getCanonicalFile().getParentFile())) return;
            Files.move(from.toPath(), unused(into, from.getName()).toPath());
        }

        /** A name this computer accepts, whatever the phone called the file. */
        static String safe(String name) {
            String s = name.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_").replaceAll("[. ]+$", "");
            if (s.isEmpty()) s = "_";
            if (s.matches("(?i)(con|prn|aux|nul|com\\d|lpt\\d)(\\..*)?")) s = "_" + s;
            return s;
        }

        /** The same name, or "name (2)" and so on if it is taken: nothing is overwritten. */
        static File unused(File folder, String name) {
            name = safe(name);
            File f = new File(folder, name);
            int dot = name.lastIndexOf('.');
            String base = dot > 0 ? name.substring(0, dot) : name, extension = dot > 0 ? name.substring(dot) : "";
            for (int i = 2; Files.exists(f.toPath()); i++) f = new File(folder, base + " (" + i + ")" + extension);
            return f;
        }
    }

    static final class Phone extends Side {
        final ComputerSide link;

        Phone(ComputerSide link) { this.link = link; }

        @Override String join(String folder, String name) { return folder.isEmpty() ? name : folder + "/" + name; }

        @Override List<Entry> list(String path) throws IOException {
            ComputerSide.Listing listing = link.list(path);
            free = listing.free;
            List<Entry> out = new ArrayList<>();
            for (ComputerSide.Item i : listing.items)
                out.add(new Entry(i.name, join(path, i.name), i.folder, i.size, i.modified));
            return out;
        }

        @Override String parent(String path) {
            int slash = path.lastIndexOf('/');
            return slash < 0 ? "" : path.substring(0, slash);
        }

        @Override String show(String path) {
            return Ux.t("Internal storage", "Almacenamiento interno") + (path.isEmpty() ? "" : "  ›  " + path.replace("/", "  ›  "));
        }

        @Override boolean writable(String path) { return true; }

        @Override String mkdir(String folder, String name) throws IOException { return join(folder, link.mkdir(folder, name)); }

        @Override void rename(Entry e, String name) throws IOException { link.rename(e.path, name); }

        @Override void delete(Entry e) throws IOException { link.delete(e.path); }

        @Override void move(Entry e, String folder) throws IOException { link.move(e.path, folder); }
    }
}
