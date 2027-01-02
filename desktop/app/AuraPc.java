import com.atlascompany.aura.link.ComputerSide;
import com.atlascompany.aura.link.FileServer;
import com.atlascompany.aura.link.LinkCode;

import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Toolkit;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.StringSelection;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.UIManager;
import javax.swing.WindowConstants;

/** Aura Explorer for the computer: show the code, the phone scans it, and both sit side by side. */
public final class AuraPc implements FilePane.Host, ComputerSide.Listener {
    static final String VERSION = "3.19.0";
    static AuraPc running;

    final ComputerSide link;
    final JFrame frame = new JFrame("Aura Explorer");
    private final CardLayout cards = new CardLayout();
    private final JPanel pages = new JPanel(cards);
    private final JPanel files = new JPanel(new BorderLayout(0, 10));
    private final ExecutorService jobs = Executors.newSingleThreadExecutor();
    private final AtomicBoolean cancel = new AtomicBoolean();
    private final JProgressBar progress = new JProgressBar(0, 1000);
    private final JLabel status = Ux.label(" ", Ux.font(12), Ux.SUB);
    private final JLabel phoneStatus = Ux.label(" ", Ux.font(12), Ux.SUB);
    private final javax.swing.JButton stop;
    private FilePane computer, phone;
    /** Cut files waiting to be pasted, and the panel they came from. */
    private static final String HELD = "aura-held";
    private final List<Side.Entry> held = new ArrayList<>();
    private FilePane heldFrom;
    private boolean heldMove;
    private boolean browse = true, changes = true;
    private FileServer served;
    private BufferedImage qr;
    private String qrFor = "";
    private final JLabel reach = Ux.label(" ", Ux.font(12), Ux.SUB);
    private final JComponent qrView = new JComponent() {
        @Override protected void paintComponent(Graphics g) {
            Graphics2D g2 = Ux.smooth(g);
            g2.setColor(java.awt.Color.WHITE);
            g2.fillRoundRect(0, 0, getWidth(), getHeight(), 24, 24);
            if (qr != null) g2.drawImage(qr, (getWidth() - qr.getWidth()) / 2, (getHeight() - qr.getHeight()) / 2, null);
            else {
                g2.setColor(Ux.BG);
                g2.setFont(Ux.font(14));
                String text = Ux.t("No network. Connect to Wi-Fi.", "Sin red. Conéctate al Wi-Fi.");
                g2.drawString(text, (getWidth() - g2.getFontMetrics().stringWidth(text)) / 2, getHeight() / 2);
            }
            g2.dispose();
        }
    };

    public static void main(String[] args) {
        System.setProperty("awt.useSystemAAFontSettings", "on");
        SwingUtilities.invokeLater(() -> {
            try {
                UIManager.setLookAndFeel(UIManager.getCrossPlatformLookAndFeelClassName());
                UIManager.put("OptionPane.background", Ux.SURFACE);
                UIManager.put("Panel.background", Ux.SURFACE);
                UIManager.put("OptionPane.messageForeground", Ux.TEXT);
                UIManager.put("TextField.background", Ux.RAISED);
                UIManager.put("TextField.foreground", Ux.TEXT);
                UIManager.put("TextField.caretForeground", Ux.TEXT);
                UIManager.put("Button.background", Ux.RAISED);
                UIManager.put("Button.foreground", Ux.TEXT);
                UIManager.put("PopupMenu.background", Ux.RAISED);
                UIManager.put("PopupMenu.border", BorderFactory.createLineBorder(Ux.LINE));
                UIManager.put("MenuItem.background", Ux.RAISED);
                UIManager.put("MenuItem.foreground", Ux.TEXT);
                UIManager.put("MenuItem.selectionBackground", Ux.HOVER);
                UIManager.put("MenuItem.selectionForeground", Ux.TEXT);
                UIManager.put("MenuItem.disabledForeground", Ux.alpha(Ux.SUB, 0x80));
                UIManager.put("MenuItem.opaque", Boolean.TRUE);
                UIManager.put("Separator.foreground", Ux.LINE);
                UIManager.put("Separator.background", Ux.RAISED);
                UIManager.put("PopupMenuSeparator.foreground", Ux.LINE);
                UIManager.put("PopupMenuSeparator.background", Ux.RAISED);
                running = new AuraPc();
            } catch (Exception e) {
                JOptionPane.showMessageDialog(null, String.valueOf(e.getMessage()), "Aura Explorer", JOptionPane.ERROR_MESSAGE);
                System.exit(1);
            }
        });
    }

    private AuraPc() throws IOException {
        java.util.prefs.Preferences saved = java.util.prefs.Preferences.userNodeForPackage(AuraPc.class);
        link = new ComputerSide(computerName(), this, saved.getByteArray("pairing", null));
        link.addresses = AuraPc::addresses;
        // Kept, so a phone that was paired once finds this computer again by itself.
        saved.putByteArray("pairing", link.key());
        share();
        stop = Ux.button(Ux.t("Cancel", "Cancelar"), false, e -> cancel.set(true));
        pages.add(welcome(), "welcome");
        files.setBackground(Ux.BG);
        pages.add(files, "files");

        JPanel root = new JPanel(new BorderLayout());
        root.setBackground(Ux.BG);
        root.add(pages, BorderLayout.CENTER);
        JLabel footer = Ux.label("Atlas Company  ·  Aura Explorer " + VERSION, Ux.font(11), Ux.SUB);
        footer.setHorizontalAlignment(SwingConstants.CENTER);
        footer.setBorder(BorderFactory.createEmptyBorder(6, 0, 8, 0));
        root.add(footer, BorderLayout.SOUTH);

        frame.setContentPane(root);
        frame.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        frame.addWindowListener(new WindowAdapter() {
            @Override public void windowClosed(WindowEvent e) {
                link.close();
                System.exit(0);
            }
        });
        java.net.URL icon = AuraPc.class.getResource("/icon.png");
        if (icon != null) frame.setIconImage(Toolkit.getDefaultToolkit().getImage(icon));
        frame.setMinimumSize(new Dimension(940, 600));
        frame.setSize(1120, 720);
        frame.setLocationRelativeTo(null);
        frame.setVisible(true);

        refreshCode();
        new Timer(3000, e -> refreshCode()).start();
    }

    /** Lets the connected phone see and organize this computer's personal folder, if allowed. */
    private void share() throws IOException {
        if (served == null) {
            served = new FileServer(new File(System.getProperty("user.home")),
                    file -> SwingUtilities.invokeLater(this::touched),
                    file -> new Side.Computer().delete(new Side.Entry(file.getName(), file.getPath(), file.isDirectory(), 0, 0)),
                    Side.Computer::safe);
        }
        served.allowChanges(changes);
        link.share(browse ? served : null);
    }

    private Timer refresh;

    /** Something the phone did on this computer; many changes make one fresh look. */
    private void touched() {
        if (refresh == null) {
            refresh = new Timer(700, e -> { if (computer != null) computer.reload(); });
            refresh.setRepeats(false);
        }
        refresh.restart();
    }

    private static String computerName() {
        String name = System.getenv("COMPUTERNAME");
        if (name != null) return name;
        try {
            return InetAddress.getLocalHost().getHostName();
        } catch (IOException e) {
            return "PC";
        }
    }

    /** A private network that reaches across the internet, such as Tailscale, uses 100.64.0.0/10. */
    static boolean tunnel(InetAddress a) {
        byte[] b = a.getAddress();
        return b.length == 4 && (b[0] & 0xFF) == 100 && (b[1] & 0xC0) == 64;
    }

    /** This computer's addresses: the local network first, then Tailscale, then virtual adapters. */
    static List<String> addresses() {
        List<String> real = new ArrayList<>(), far = new ArrayList<>(), other = new ArrayList<>();
        try {
            for (NetworkInterface n : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!n.isUp() || n.isLoopback()) continue;
                String label = (n.getDisplayName() + " " + n.getName()).toLowerCase(Locale.ROOT);
                boolean virtual = label.matches(".*(virtual|vmware|vbox|hyper-v|wsl|docker|vethernet|tap-).*");
                for (InetAddress a : Collections.list(n.getInetAddresses()))
                    if (a instanceof Inet4Address && (a.isSiteLocalAddress() || tunnel(a)))
                        (tunnel(a) ? far : virtual ? other : real).add(a.getHostAddress());
            }
        } catch (SocketException ignored) {
        }
        real.addAll(far);
        real.addAll(other);
        return real;
    }

    private void refreshCode() {
        if (link.connected()) return;
        List<String> hosts = addresses();
        reach.setText(hosts.isEmpty() ? " " : Ux.t("This computer: ", "Esta computadora: ") + String.join("  ·  ", hosts)
                + Ux.t("   port ", "   puerto ") + link.code(hosts).port);
        String text = hosts.isEmpty() ? "" : link.code(hosts).toString();
        if (text.equals(qrFor)) return;
        qrFor = text;
        qr = hosts.isEmpty() ? null : Qr.of(text, 320);
        qrView.repaint();
    }

    private static File startup() {
        return new File(System.getenv("APPDATA"), "Microsoft\\Windows\\Start Menu\\Programs\\Startup\\Aura Explorer.cmd");
    }

    /** A two-line file in the Startup folder, which the person can also see and delete. */
    private void startWithWindows(String program, boolean on) {
        try {
            if (!on) Files.deleteIfExists(startup().toPath());
            else Files.write(startup().toPath(), ("@chcp 65001 >nul\r\n@start \"\" \"" + program + "\"\r\n")
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8));
        } catch (IOException e) {
            failed(e.getMessage());
        }
    }

    private JComponent welcome() {
        JPanel page = new JPanel(new GridBagLayout());
        page.setBackground(Ux.BG);
        JPanel words = new JPanel();
        words.setOpaque(false);
        words.setLayout(new BoxLayout(words, BoxLayout.Y_AXIS));
        words.add(Ux.label(Ux.t("Connect your phone", "Conecta tu teléfono"), Ux.bold(30), Ux.TEXT));
        words.add(Box.createVerticalStrut(22));
        String[] steps = {
                Ux.t("1.  Put the phone and this computer on the same Wi-Fi.", "1.  Pon el teléfono y esta computadora en el mismo Wi-Fi."),
                Ux.t("2.  On the phone, open Aura Explorer  →  Menu  →  Connect a PC or phone.", "2.  En el teléfono abre Aura Explorer  →  Menú  →  Conectar PC o teléfono."),
                Ux.t("3.  Scan this code.", "3.  Escanea este código.")};
        for (String step : steps) {
            words.add(Ux.label(step, Ux.font(15), Ux.TEXT));
            words.add(Box.createVerticalStrut(10));
        }
        words.add(Box.createVerticalStrut(14));
        words.add(Ux.label(Ux.t("If Windows asks about the firewall, press Allow.", "Si Windows pregunta por el firewall, presiona Permitir."), Ux.font(12), Ux.SUB));
        words.add(Box.createVerticalStrut(4));
        words.add(Ux.label(Ux.t("Set this Wi-Fi as a Private network in Windows. The connection is encrypted.",
                "Marca este Wi-Fi como red Privada en Windows. La conexión va cifrada."), Ux.font(12), Ux.SUB));
        words.add(Box.createVerticalStrut(4));
        words.add(Ux.label(Ux.t("From another network: install Tailscale here and on the phone, with the same account.",
                "Desde otra red: instala Tailscale aquí y en el teléfono, con la misma cuenta."), Ux.font(12), Ux.SUB));
        words.add(Box.createVerticalStrut(12));
        words.add(reach);
        String program = System.getProperty("jpackage.app-path");
        if (program != null && System.getenv("APPDATA") != null) {
            words.add(Box.createVerticalStrut(8));
            javax.swing.JCheckBox start = option(Ux.t("Open Aura when this computer starts", "Abrir Aura al encender esta computadora"),
                    startup().exists(), on -> startWithWindows(program, on));
            words.add(start);
        }
        words.add(Box.createVerticalStrut(20));
        words.add(Ux.button(Ux.t("Copy code as text", "Copiar el código como texto"), false, e -> {
            if (!qrFor.isEmpty()) Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(qrFor), null);
        }));

        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(0, 24, 0, 24);
        page.add(words, c);
        qrView.setPreferredSize(new Dimension(340, 340));
        page.add(qrView, c);
        return page;
    }

    @Override public void phone(String name) {
        SwingUtilities.invokeLater(() -> {
            if (name == null) {
                if (link.connected()) return;
                cancel.set(true);
                cards.show(pages, "welcome");
                qrFor = "";
                refreshCode();
            } else show(name);
        });
    }

    private void show(String name) {
        String start = computer == null ? System.getProperty("user.home") : computer.path;
        if (computer != null) {
            computer.close();
            phone.close();
        }
        held.clear();
        heldFrom = null;
        computer = new FilePane(0, Ux.t("This computer", "Esta computadora"), new Side.Computer(), start, this);
        phone = new FilePane(1, name, new Side.Phone(link), "", this);
        files.removeAll();
        files.setBorder(BorderFactory.createEmptyBorder(14, 14, 0, 14));

        JPanel top = new JPanel(new BorderLayout());
        top.setOpaque(false);
        top.setBorder(BorderFactory.createEmptyBorder(0, 6, 4, 0));
        JLabel title = Ux.label("AURA EXPLORER", Ux.bold(21), Ux.TEXT);
        top.add(title, BorderLayout.WEST);
        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
        right.setOpaque(false);
        right.add(option(Ux.t("Phone can browse this PC", "El teléfono puede ver esta PC"), browse, on -> browse = on));
        right.add(option(Ux.t("and change files", "y cambiar archivos"), changes, on -> changes = on));
        phoneStatus.setText("●  " + name);
        phoneStatus.setForeground(Ux.ACCENT);
        right.add(phoneStatus);
        right.add(Ux.button(Ux.t("Disconnect", "Desconectar"), false, e -> link.disconnect()));
        top.add(right, BorderLayout.EAST);
        files.add(top, BorderLayout.NORTH);

        JPanel both = new JPanel(new java.awt.GridLayout(1, 2, 14, 0));
        both.setOpaque(false);
        computer.setPreferredSize(new Dimension(100, 100));
        phone.setPreferredSize(new Dimension(100, 100));
        both.add(computer);
        both.add(phone);
        files.add(both, BorderLayout.CENTER);
        computer.active(true);

        JPanel bar = new JPanel(new BorderLayout(12, 0));
        bar.setOpaque(false);
        JPanel work = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
        work.setOpaque(false);
        progress.setPreferredSize(new Dimension(220, 6));
        progress.setBorderPainted(false);
        progress.setBackground(Ux.RAISED);
        progress.setForeground(Ux.ACCENT);
        progress.setVisible(false);
        stop.setVisible(false);
        status.setText(Ux.t("Drag files from one side to the other.", "Arrastra archivos de un lado al otro."));
        bar.setBorder(BorderFactory.createEmptyBorder(6, 0, 0, 0));
        work.add(status);
        work.add(progress);
        work.add(stop);
        bar.add(work, BorderLayout.CENTER);
        files.add(bar, BorderLayout.SOUTH);
        files.revalidate();
        cards.show(pages, "files");
    }

    private javax.swing.JCheckBox option(String text, boolean on, java.util.function.Consumer<Boolean> set) {
        javax.swing.JCheckBox box = new javax.swing.JCheckBox(text, on);
        box.setOpaque(false);
        box.setForeground(Ux.SUB);
        box.setFont(Ux.font(12));
        box.setFocusable(false);
        box.addActionListener(e -> {
            set.accept(box.isSelected());
            try {
                share();
            } catch (IOException problem) {
                failed(problem.getMessage());
            }
        });
        return box;
    }

    // ---------- copy, cut and paste ----------

    @Override public void activated(FilePane pane) {
        computer.active(pane == computer);
        phone.active(pane == phone);
    }

    @Override public void copy(FilePane pane) { hold(pane, false); }

    @Override public void cut(FilePane pane) {
        if (pane.side.writable(pane.path)) hold(pane, true);
    }

    /** Remembers what was chosen; the system clipboard is marked so files copied later elsewhere win. */
    private void hold(FilePane pane, boolean move) {
        List<Side.Entry> chosen = pane.selected();
        if (chosen.isEmpty()) return;
        held.clear();
        held.addAll(chosen);
        heldFrom = pane;
        heldMove = move;
        try {
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(HELD), null);
        } catch (IllegalStateException busy) {
            // Another program is holding the clipboard; Aura's own copy still works.
        }
        status.setText(Ux.t("Now open the folder you want and press Paste.", "Abre la carpeta que quieras y pulsa Pegar."));
        computer.pending();
        phone.pending();
    }

    @Override public int waiting(FilePane pane) { return heldFrom != null && pane.side.writable(pane.path) ? held.size() : 0; }

    @Override public void paste(FilePane pane) {
        if (!pane.side.writable(pane.path)) return;
        List<File> outside = copiedInTheSystem();
        if (outside != null) {
            dropped(pane, pane.path, null, null, outside);
            return;
        }
        if (held.isEmpty() || heldFrom == null) return;
        List<Side.Entry> entries = new ArrayList<>(held);
        FilePane from = heldFrom;
        boolean move = heldMove, same = from.side == pane.side;
        String folder = pane.path;
        if (move) { // cut files are pasted once
            held.clear();
            heldFrom = null;
            computer.pending();
            phone.pending();
        }
        long[] total = {0};
        run(move ? Ux.t("Moving…", "Moviendo…") : Ux.t("Copying…", "Copiando…"), total, done -> {
            if (same && move) {
                for (Side.Entry e : entries) from.side.move(e, folder);
                return;
            }
            for (Side.Entry e : entries) total[0] += measure(from.side, e);
            for (Side.Entry e : entries) {
                if (same && e.folder && (folder + "/").replace('\\', '/').startsWith((e.path + "/").replace('\\', '/')))
                    throw new IOException(Ux.t("Cannot put a folder inside itself", "No se puede meter una carpeta dentro de sí misma"));
                if (same && from.side != phone.side) duplicate(new File(e.path), new File(folder), done);
                else if (same) relay(e, folder, done);
                else if (from == computer) send(e, folder, done);
                else fetch(e, new File(folder), done);
            }
            if (move) { // only now that everything arrived, and only into a Trash
                boolean kept = false;
                for (Side.Entry e : entries) {
                    if (from == computer && hidden(new File(e.path))) kept = true;
                    else from.side.delete(e);
                }
                if (kept) throw new IOException(Ux.t("Copied. Folders with hidden files were kept where they were.",
                        "Copiado. Las carpetas con archivos ocultos se quedaron en su sitio."));
            }
        });
    }

    /** Files copied in the computer's own file manager, or null when the last copy was made here. */
    @SuppressWarnings("unchecked")
    private static List<File> copiedInTheSystem() {
        try {
            java.awt.datatransfer.Clipboard clipboard = Toolkit.getDefaultToolkit().getSystemClipboard();
            if (!clipboard.isDataFlavorAvailable(DataFlavor.javaFileListFlavor)) return null;
            return (List<File>) clipboard.getData(DataFlavor.javaFileListFlavor);
        } catch (Exception e) {
            return null;
        }
    }

    /** A second copy on this computer, never over anything. */
    private void duplicate(File from, File into, AtomicLong done) throws IOException {
        if (cancel.get()) throw new IOException("Cancelled");
        if (Files.isSymbolicLink(from.toPath())) return;
        File target = Side.Computer.unused(into, from.getName());
        if (!from.isDirectory()) {
            Files.copy(from.toPath(), target.toPath(), java.nio.file.StandardCopyOption.COPY_ATTRIBUTES);
            done.addAndGet(from.length());
            return;
        }
        if (!target.mkdir()) throw new IOException(Ux.t("Could not create the folder", "No se pudo crear la carpeta"));
        File[] children = from.listFiles();
        if (children == null) throw new IOException(Ux.t("Cannot read ", "No se puede leer ") + from.getName());
        for (File child : children) duplicate(child, target, done);
    }

    /** A copy within the phone passes through a temporary folder here. */
    private void relay(Side.Entry e, String folder, AtomicLong done) throws IOException {
        File room = Files.createTempDirectory("aura").toFile();
        try {
            fetch(e, room, new AtomicLong());
            File[] got = room.listFiles();
            if (got != null) for (File f : got)
                send(new Side.Entry(f.getName(), f.getPath(), f.isDirectory(), f.isDirectory() ? 0 : f.length(), f.lastModified()), folder, done);
        } finally {
            wipe(room);
        }
    }

    private static void wipe(File f) {
        File[] children = f.listFiles();
        if (children != null && !Files.isSymbolicLink(f.toPath())) for (File child : children) wipe(child);
        f.delete();
    }

    private static boolean hidden(File f) {
        if (f.getName().startsWith(".") || Files.isSymbolicLink(f.toPath())) return true;
        File[] children = f.listFiles();
        if (children != null) for (File child : children) if (hidden(child)) return true;
        return false;
    }

    // ---------- copying ----------

    @Override public void copyAcross(FilePane from) {
        FilePane to = from == computer ? phone : computer;
        if (!to.side.writable(to.path)) {
            failed(Ux.t("Open a folder on the other side first.", "Primero abre una carpeta en el otro lado."));
            return;
        }
        transfer(from, from.selected(), to, to.path);
    }

    @Override public void dropped(FilePane to, String folder, FilePane from, List<Side.Entry> entries, List<File> outside) {
        if (from == null) {
            // Dragged in from the computer's own file manager.
            List<Side.Entry> found = new ArrayList<>();
            for (File f : outside)
                found.add(new Side.Entry(f.getName(), f.getPath(), f.isDirectory(), f.isDirectory() ? 0 : f.length(), f.lastModified()));
            transfer(computer, found, to, folder);
        } else transfer(from, entries, to, folder);
    }

    private interface Step { void run(AtomicLong done) throws Exception; }

    /** Runs one long job at a time, with a progress bar. */
    private void run(String title, long[] total, Step step) {
        jobs.execute(() -> {
            cancel.set(false);
            AtomicLong done = new AtomicLong();
            Timer tick = new Timer(150, e -> {
                if (total[0] > 0) {
                    progress.setValue((int) (done.get() * 1000 / total[0]));
                    status.setText(title + "   " + Ux.size(done.get()) + " / " + Ux.size(total[0]));
                }
            });
            SwingUtilities.invokeLater(() -> {
                progress.setValue(0);
                progress.setVisible(true);
                stop.setVisible(true);
                status.setText(title);
                tick.start();
            });
            String error = null;
            try {
                step.run(done);
            } catch (Exception e) {
                error = e.getMessage() == null ? e.toString() : e.getMessage();
            }
            String message = error;
            SwingUtilities.invokeLater(() -> {
                tick.stop();
                progress.setVisible(false);
                stop.setVisible(false);
                status.setText(message == null ? Ux.t("Done", "Listo") : message);
                computer.reload();
                if (link.connected()) phone.reload();
                if (message != null && !message.equals("Cancelled")) failed(message);
            });
        });
    }

    private void transfer(FilePane from, List<Side.Entry> entries, FilePane to, String folder) {
        if (entries.isEmpty() || from == to) return;
        boolean sending = to == phone;
        long[] total = {0};
        run(sending ? Ux.t("Sending to the phone…", "Enviando al teléfono…") : Ux.t("Copying to the computer…", "Copiando a la computadora…"), total, done -> {
            for (Side.Entry e : entries) total[0] += measure(from.side, e);
            for (Side.Entry e : entries) {
                if (sending) send(e, folder, done);
                else fetch(e, new File(folder), done);
            }
        });
    }

    private long measure(Side side, Side.Entry e) throws IOException {
        if (cancel.get()) throw new IOException("Cancelled");
        if (!e.folder) return e.size;
        long sum = 0;
        for (Side.Entry child : side.list(e.path)) sum += measure(side, child);
        return sum;
    }

    private void send(Side.Entry e, String folder, AtomicLong done) throws IOException {
        if (cancel.get()) throw new IOException("Cancelled");
        if (!e.folder) {
            link.upload(new File(e.path), folder, cancel, done::addAndGet);
            return;
        }
        String made = phone.side.join(folder, link.mkdir(folder, e.name));
        File[] children = new File(e.path).listFiles();
        if (children == null) throw new IOException(Ux.t("Cannot read ", "No se puede leer ") + e.name);
        for (File f : children) {
            if (Files.isSymbolicLink(f.toPath()) || f.getName().startsWith(".")) continue;
            send(new Side.Entry(f.getName(), f.getPath(), f.isDirectory(), f.isDirectory() ? 0 : f.length(), f.lastModified()), made, done);
        }
    }

    private void fetch(Side.Entry e, File folder, AtomicLong done) throws IOException {
        if (cancel.get()) throw new IOException("Cancelled");
        File target = Side.Computer.unused(folder, e.name);
        if (!e.folder) {
            link.download(e.path, target, cancel, done::addAndGet);
            if (e.modified > 0) target.setLastModified(e.modified);
            return;
        }
        if (!target.mkdir()) throw new IOException(Ux.t("Could not create the folder", "No se pudo crear la carpeta"));
        for (Side.Entry child : phone.side.list(e.path)) fetch(child, target, done);
    }

    // ---------- the rest ----------

    @Override public void open(FilePane pane, Side.Entry e) {
        // Never start a program that came from the phone by accident.
        if (e.name.toLowerCase(Locale.ROOT).matches(".*\\.(exe|msi|bat|cmd|com|scr|ps1|vbs|vbe|js|jse|wsf|jar|lnk|reg|hta|cpl|pif)")) {
            failed(Ux.t("This is a program. Aura does not run it from here.", "Es un programa. Aura no lo ejecuta desde aquí."));
            return;
        }
        if (pane == computer) {
            start(new File(e.path));
            return;
        }
        long[] total = {e.size};
        run(Ux.t("Opening…", "Abriendo…"), total, done -> {
            File folder = Files.createTempDirectory("aura").toFile();
            File copy = Side.Computer.unused(folder, e.name);
            link.download(e.path, copy, cancel, done::addAndGet);
            copy.deleteOnExit();
            folder.deleteOnExit();
            SwingUtilities.invokeLater(() -> start(copy));
        });
    }

    private void start(File f) {
        try {
            Desktop.getDesktop().open(f);
        } catch (Exception e) {
            failed(Ux.t("No program can open this file.", "Ningún programa puede abrir este archivo."));
        }
    }

    private String ask(String question, String initial) {
        Object value = JOptionPane.showInputDialog(frame, question, "Aura Explorer", JOptionPane.PLAIN_MESSAGE, null, null, initial);
        String s = value == null ? "" : value.toString().trim();
        return s.isEmpty() ? null : s;
    }

    @Override public void newFolder(FilePane pane) {
        if (!pane.side.writable(pane.path)) return;
        String folder = pane.path, name = ask(Ux.t("Folder name", "Nombre de la carpeta"), "");
        if (name != null) run(Ux.t("Creating…", "Creando…"), new long[1], done -> pane.side.mkdir(folder, name));
    }

    @Override public void rename(FilePane pane) {
        List<Side.Entry> chosen = pane.selected();
        if (chosen.isEmpty() || !pane.side.writable(pane.path)) return;
        if (chosen.size() > 1) {
            String folder = pane.path;
            List<String> names = RenameDialog.ask(frame, chosen, pane.entries());
            if (names != null) run(Ux.t("Renaming…", "Renombrando…"), new long[1],
                    done -> RenameDialog.apply(pane.side, folder, chosen, names));
            return;
        }
        String name = ask(Ux.t("New name", "Nuevo nombre"), chosen.get(0).name);
        if (name != null) run(Ux.t("Renaming…", "Renombrando…"), new long[1], done -> pane.side.rename(chosen.get(0), name));
    }

    @Override public void delete(FilePane pane) {
        List<Side.Entry> chosen = pane.selected();
        if (chosen.isEmpty() || !pane.side.writable(pane.path)) return;
        String where = pane == phone ? Ux.t("the Trash of the phone", "la Papelera del teléfono") : Ux.t("the Recycle Bin", "la Papelera de reciclaje");
        String question = Ux.t("Move " + chosen.size() + " item(s) to " + where + "?", "¿Enviar " + chosen.size() + " elemento(s) a " + where + "?");
        if (JOptionPane.showConfirmDialog(frame, question, "Aura Explorer", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE)
                != JOptionPane.OK_OPTION) return;
        run(Ux.t("Deleting…", "Eliminando…"), new long[1], done -> {
            for (Side.Entry e : chosen) pane.side.delete(e);
        });
    }

    @Override public void failed(String message) {
        JOptionPane.showMessageDialog(frame, message, "Aura Explorer", JOptionPane.PLAIN_MESSAGE);
    }
}
