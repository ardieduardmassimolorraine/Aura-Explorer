import com.atlascompany.aura.link.ComputerSide;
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
    static final String VERSION = "3.1";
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
    private BufferedImage qr;
    private String qrFor = "";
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
                running = new AuraPc();
            } catch (Exception e) {
                JOptionPane.showMessageDialog(null, String.valueOf(e.getMessage()), "Aura Explorer", JOptionPane.ERROR_MESSAGE);
                System.exit(1);
            }
        });
    }

    private AuraPc() throws IOException {
        link = new ComputerSide(computerName(), this);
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

    private static String computerName() {
        String name = System.getenv("COMPUTERNAME");
        if (name != null) return name;
        try {
            return InetAddress.getLocalHost().getHostName();
        } catch (IOException e) {
            return "PC";
        }
    }

    /** This computer's addresses on the local network, real adapters first. */
    static List<String> addresses() {
        List<String> real = new ArrayList<>(), other = new ArrayList<>();
        try {
            for (NetworkInterface n : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!n.isUp() || n.isLoopback()) continue;
                String label = (n.getDisplayName() + " " + n.getName()).toLowerCase(Locale.ROOT);
                boolean virtual = label.matches(".*(virtual|vmware|vbox|hyper-v|wsl|docker|vethernet|tap-).*");
                for (InetAddress a : Collections.list(n.getInetAddresses()))
                    if (a instanceof Inet4Address && a.isSiteLocalAddress()) (virtual ? other : real).add(a.getHostAddress());
            }
        } catch (SocketException ignored) {
        }
        real.addAll(other);
        return real;
    }

    private void refreshCode() {
        if (link.connected()) return;
        List<String> hosts = addresses();
        String text = hosts.isEmpty() ? "" : link.code(hosts).toString();
        if (text.equals(qrFor)) return;
        qrFor = text;
        qr = hosts.isEmpty() ? null : Qr.of(text, 320);
        qrView.repaint();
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
                Ux.t("2.  On the phone, open Aura Explorer  →  Menu  →  Connect to PC.", "2.  En el teléfono abre Aura Explorer  →  Menú  →  Conectar a la PC."),
                Ux.t("3.  Scan this code.", "3.  Escanea este código.")};
        for (String step : steps) {
            words.add(Ux.label(step, Ux.font(15), Ux.TEXT));
            words.add(Box.createVerticalStrut(10));
        }
        words.add(Box.createVerticalStrut(14));
        words.add(Ux.label(Ux.t("If Windows asks about the firewall, press Allow.", "Si Windows pregunta por el firewall, presiona Permitir."), Ux.font(12), Ux.SUB));
        words.add(Box.createVerticalStrut(4));
        words.add(Ux.label(Ux.t("The connection is encrypted and stays inside your network.", "La conexión va cifrada y no sale de tu red."), Ux.font(12), Ux.SUB));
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
        computer = new FilePane(Ux.t("This computer", "Esta computadora"), new Side.Computer(), start, this);
        phone = new FilePane(name, new Side.Phone(link), "", this);
        files.removeAll();
        files.setBorder(BorderFactory.createEmptyBorder(12, 12, 0, 12));

        JPanel middle = new JPanel(new GridBagLayout());
        middle.setOpaque(false);
        GridBagConstraints g = new GridBagConstraints();
        g.gridx = 0;
        g.fill = GridBagConstraints.HORIZONTAL;
        g.insets = new Insets(5, 0, 5, 0);
        middle.add(Ux.button(Ux.t("Copy  →", "Copiar  →"), true, e -> copyAcross(computer)), g);
        middle.add(Ux.button(Ux.t("←  Copy", "←  Copiar"), true, e -> copyAcross(phone)), g);

        JPanel both = new JPanel(new GridBagLayout());
        both.setOpaque(false);
        GridBagConstraints c = new GridBagConstraints();
        c.fill = GridBagConstraints.BOTH;
        c.weighty = 1;
        c.weightx = 1;
        computer.setPreferredSize(new Dimension(100, 100));
        phone.setPreferredSize(new Dimension(100, 100));
        both.add(computer, c);
        c.weightx = 0;
        c.insets = new Insets(0, 10, 0, 10);
        both.add(middle, c);
        c.weightx = 1;
        c.insets = new Insets(0, 0, 0, 0);
        both.add(phone, c);
        files.add(both, BorderLayout.CENTER);

        JPanel bar = new JPanel(new BorderLayout(12, 0));
        bar.setOpaque(false);
        phoneStatus.setText("●  " + Ux.t("Connected to ", "Conectado a ") + name);
        phoneStatus.setForeground(Ux.ACCENT);
        bar.add(phoneStatus, BorderLayout.WEST);
        JPanel work = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
        work.setOpaque(false);
        progress.setPreferredSize(new Dimension(220, 6));
        progress.setBorderPainted(false);
        progress.setBackground(Ux.RAISED);
        progress.setForeground(Ux.ACCENT);
        progress.setVisible(false);
        stop.setVisible(false);
        status.setText(Ux.t("Drag files from one side to the other.", "Arrastra archivos de un lado al otro."));
        work.add(status);
        work.add(progress);
        work.add(stop);
        work.add(Ux.button(Ux.t("Disconnect", "Desconectar"), false, e -> link.disconnect()));
        bar.add(work, BorderLayout.CENTER);
        files.add(bar, BorderLayout.SOUTH);
        files.revalidate();
        cards.show(pages, "files");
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
        String made = Side.Phone.join(folder, link.mkdir(folder, e.name));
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
        if (chosen.size() != 1 || !pane.side.writable(pane.path)) return;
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
