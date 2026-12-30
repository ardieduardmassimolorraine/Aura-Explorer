import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridLayout;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.StringSelection;
import java.awt.datatransfer.Transferable;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import javax.swing.AbstractAction;
import javax.swing.AbstractListModel;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.DropMode;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.KeyStroke;
import javax.swing.ListCellRenderer;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.TransferHandler;

/** One panel: its number and color, its path, its files as a grid or a list, and its own bar. */
final class FilePane extends Ux.Card {
    interface Host {
        void open(FilePane pane, Side.Entry file);
        /** Files dragged from the other pane, or from the computer's own file manager, onto this one. */
        void dropped(FilePane to, String folder, FilePane from, List<Side.Entry> entries, List<File> outside);
        void newFolder(FilePane pane);
        void rename(FilePane pane);
        void delete(FilePane pane);
        void copyAcross(FilePane from);
        void copy(FilePane pane);
        void cut(FilePane pane);
        void paste(FilePane pane);
        /** How many copied or cut files can be pasted into this pane. */
        int waiting(FilePane pane);
        void activated(FilePane pane);
        void failed(String message);
    }

    private static final String DRAG = "aura-drag";
    private static FilePane dragging;
    private static final int GRID = 118;

    final Side side;
    private final Host host;
    private final int number;
    private final Color color;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final List<Side.Entry> rows = new ArrayList<>();
    private final JLabel info, where;
    private final JButton view, paste, across;
    final JList<Side.Entry> list;
    private boolean grid = true;
    String path;

    private final class Model extends AbstractListModel<Side.Entry> {
        @Override public int getSize() { return rows.size(); }
        @Override public Side.Entry getElementAt(int i) { return rows.get(i); }
        void changed() { fireContentsChanged(this, 0, Math.max(0, rows.size())); }
    }

    private final Model model = new Model();

    FilePane(int number, String title, Side side, String start, Host host) {
        super(Ux.SURFACE, Ux.LINE, 26);
        this.number = number;
        this.color = Ux.PANEL[number];
        this.side = side;
        this.host = host;
        path = start;
        setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));

        Ux.Card head = new Ux.Card(Ux.mix(color, Ux.SURFACE, 0.13f), Ux.alpha(color, 0x70), 20);
        head.setBorder(BorderFactory.createEmptyBorder(10, 12, 10, 10));
        JLabel badge = new JLabel(String.valueOf(number + 1), SwingConstants.CENTER) {
            @Override protected void paintComponent(Graphics g) {
                Graphics2D g2 = Ux.smooth(g);
                g2.setColor(color);
                g2.fillRoundRect(0, (getHeight() - 26) / 2, 26, 26, 10, 10);
                g2.dispose();
                super.paintComponent(g);
            }
        };
        badge.setFont(Ux.bold(13));
        badge.setForeground(Ux.BG);
        badge.setPreferredSize(new java.awt.Dimension(26, 26));
        JPanel words = new JPanel(new GridLayout(2, 1));
        words.setOpaque(false);
        words.setBorder(BorderFactory.createEmptyBorder(0, 12, 0, 8));
        where = Ux.label(title, Ux.bold(14), Ux.TEXT);
        info = Ux.label(" ", Ux.font(11.5f), Ux.SUB);
        words.add(where);
        words.add(info);
        view = Ux.button(Ux.t("List", "Lista"), Ux.alpha(color, 0), color, e -> toggle());
        head.add(badge, BorderLayout.WEST);
        head.add(words, BorderLayout.CENTER);
        head.add(view, BorderLayout.EAST);
        add(head, BorderLayout.NORTH);

        list = new JList<Side.Entry>(model) {
            @Override public boolean getScrollableTracksViewportWidth() { return true; }

            @Override protected void paintComponent(Graphics g) {
                super.paintComponent(g);
                if (rows.isEmpty()) {
                    g.setFont(Ux.font(13));
                    g.setColor(Ux.SUB);
                    String s = Ux.t("Nothing here", "Aquí no hay nada");
                    g.drawString(s, (getWidth() - g.getFontMetrics().stringWidth(s)) / 2, 80);
                }
            }
        };
        list.setBackground(Ux.SURFACE);
        list.setForeground(Ux.TEXT);
        list.setCellRenderer(new Cell());
        list.setVisibleRowCount(-1);
        layoutList();
        JScrollPane scroll = new JScrollPane(list);
        scroll.setBorder(BorderFactory.createEmptyBorder(8, 0, 6, 0));
        scroll.setOpaque(false);
        scroll.getViewport().setBackground(Ux.SURFACE);
        scroll.getVerticalScrollBar().setUI(new ThinBar());
        scroll.getVerticalScrollBar().setPreferredSize(new java.awt.Dimension(10, 0));
        scroll.getVerticalScrollBar().setUnitIncrement(24);
        add(scroll, BorderLayout.CENTER);

        Ux.Card bar = new Ux.Card(Ux.RAISED, Ux.LINE, 22);
        bar.setLayout(new BorderLayout());
        bar.setBorder(BorderFactory.createEmptyBorder(5, 6, 5, 6));
        JPanel tools = new JPanel(new FlowLayout(FlowLayout.LEFT, 2, 0));
        tools.setOpaque(false);
        for (JButton b : new JButton[]{
                tool("↑", e -> up()),
                tool(Ux.t("New", "Nuevo"), e -> host.newFolder(this)),
                tool(Ux.t("Copy", "Copiar"), e -> host.copy(this)),
                tool(Ux.t("Cut", "Cortar"), e -> host.cut(this)),
                tool(Ux.t("Delete", "Borrar"), e -> host.delete(this))}) tools.add(b);
        paste = Ux.button("", Ux.alpha(color, 0x40), Ux.TEXT, e -> host.paste(this));
        paste.setVisible(false);
        tools.add(Box.createHorizontalStrut(4));
        tools.add(paste);
        bar.add(tools, BorderLayout.CENTER);
        across = Ux.button(number == 0 ? Ux.t("Copy to 2  →", "Copiar al 2  →") : Ux.t("←  Copy to 1", "←  Copiar al 1"),
                color, Ux.BG, e -> host.copyAcross(this));
        bar.add(across, BorderLayout.EAST);
        add(bar, BorderLayout.SOUTH);
        wire();
        reload();
    }

    private JButton tool(String text, java.awt.event.ActionListener action) {
        JButton b = Ux.button(text, Ux.alpha(Ux.RAISED, 0), Ux.TEXT, action);
        b.setBorder(BorderFactory.createEmptyBorder(8, 9, 8, 9));
        return b;
    }

    private void layoutList() {
        list.setLayoutOrientation(grid ? JList.HORIZONTAL_WRAP : JList.VERTICAL);
        list.setFixedCellWidth(grid ? GRID : -1);
        list.setFixedCellHeight(grid ? 112 : 46);
    }

    private void toggle() {
        grid = !grid;
        view.setText(grid ? Ux.t("List", "Lista") : Ux.t("Grid", "Cuadrícula"));
        layoutList();
        list.revalidate();
        list.repaint();
    }

    /** A grid tile or a list row, like the ones on the phone. */
    private final class Cell extends JPanel implements ListCellRenderer<Side.Entry> {
        private final JLabel icon = new JLabel(), name = new JLabel(), more = new JLabel();
        private boolean on;

        Cell() {
            super(null);
            setOpaque(false);
            add(icon);
            add(name);
            add(more);
        }

        @Override public Component getListCellRendererComponent(JList<? extends Side.Entry> l, Side.Entry e,
                                                                int index, boolean selected, boolean focus) {
            on = selected;
            int width = grid ? GRID : l.getWidth();
            icon.setIcon(Ux.icon(e.folder, e.name, number, grid ? 62 : 32));
            name.setText(e.name);
            name.setFont(Ux.font(grid ? 12 : 13));
            name.setForeground(Ux.TEXT);
            more.setForeground(Ux.SUB);
            more.setFont(Ux.font(11));
            if (grid) {
                icon.setBounds((width - 62) / 2, 8, 62, 62);
                name.setHorizontalAlignment(SwingConstants.CENTER);
                name.setBounds(6, 72, width - 12, 18);
                more.setHorizontalAlignment(SwingConstants.CENTER);
                more.setBounds(6, 89, width - 12, 16);
                more.setText(e.folder ? "" : Ux.size(e.size));
            } else {
                icon.setBounds(10, 7, 32, 32);
                name.setHorizontalAlignment(SwingConstants.LEFT);
                name.setBounds(54, 4, width - 66, 20);
                more.setHorizontalAlignment(SwingConstants.LEFT);
                more.setBounds(54, 23, width - 66, 17);
                more.setText((e.folder ? "" : Ux.size(e.size) + "   ·   ") + Ux.date(e.modified));
            }
            setToolTipText(e.name);
            return this;
        }

        @Override protected void paintComponent(Graphics g) {
            if (!on) return;
            Graphics2D g2 = Ux.smooth(g);
            g2.setColor(Ux.alpha(color, 0x2E));
            g2.fillRoundRect(3, 2, getWidth() - 6, getHeight() - 4, 16, 16);
            g2.setColor(Ux.alpha(color, 0x99));
            g2.drawRoundRect(3, 2, getWidth() - 7, getHeight() - 5, 16, 16);
            g2.dispose();
        }
    }

    private void wire() {
        list.addMouseListener(new MouseAdapter() {
            @Override public void mousePressed(MouseEvent e) {
                host.activated(FilePane.this);
                list.requestFocusInWindow();
                int row = at(e.getPoint());
                // A click on the empty part lets go of the selection.
                if (row < 0) list.clearSelection();
                // The right button chooses what it points at before offering what to do with it.
                else if (SwingUtilities.isRightMouseButton(e) && !list.isSelectedIndex(row)) list.setSelectedIndex(row);
                if (e.isPopupTrigger()) offer(e);
            }

            @Override public void mouseReleased(MouseEvent e) {
                if (e.isPopupTrigger()) offer(e);
            }

            @Override public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && SwingUtilities.isLeftMouseButton(e)) openRow(at(e.getPoint()));
            }
        });
        key(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), () -> openRow(list.getSelectedIndex()));
        key(KeyStroke.getKeyStroke(KeyEvent.VK_BACK_SPACE, 0), this::up);
        key(KeyStroke.getKeyStroke(KeyEvent.VK_F2, 0), () -> host.rename(this));
        key(KeyStroke.getKeyStroke(KeyEvent.VK_DELETE, 0), () -> host.delete(this));
        key(KeyStroke.getKeyStroke(KeyEvent.VK_F5, 0), () -> host.copyAcross(this));
        key(KeyStroke.getKeyStroke(KeyEvent.VK_C, InputEvent.CTRL_DOWN_MASK), () -> host.copy(this));
        key(KeyStroke.getKeyStroke(KeyEvent.VK_X, InputEvent.CTRL_DOWN_MASK), () -> host.cut(this));
        key(KeyStroke.getKeyStroke(KeyEvent.VK_V, InputEvent.CTRL_DOWN_MASK), () -> host.paste(this));
        list.setDragEnabled(true);
        list.setDropMode(DropMode.ON);
        list.setTransferHandler(new Dropping());
    }

    private void offer(MouseEvent e) {
        menu().show(list, e.getX(), e.getY());
    }

    /** Everything that can be done here, in one place. */
    JPopupMenu menu() {
        boolean some = !list.isSelectionEmpty(), here = side.writable(path);
        JPopupMenu menu = new JPopupMenu();
        item(menu, Ux.t("Open", "Abrir"), "Enter", some, () -> openRow(list.getSelectedIndex()));
        item(menu, number == 0 ? Ux.t("Copy to panel 2", "Copiar al panel 2") : Ux.t("Copy to panel 1", "Copiar al panel 1"), "F5", some, () -> host.copyAcross(this));
        menu.addSeparator();
        item(menu, Ux.t("Copy", "Copiar"), "Ctrl+C", some, () -> host.copy(this));
        item(menu, Ux.t("Cut", "Cortar"), "Ctrl+X", some && here, () -> host.cut(this));
        item(menu, Ux.t("Paste", "Pegar"), "Ctrl+V", here, () -> host.paste(this));
        menu.addSeparator();
        item(menu, Ux.t("Rename", "Renombrar"), "F2", some && here, () -> host.rename(this));
        item(menu, Ux.t("Delete", "Borrar"), "Del", some && here, () -> host.delete(this));
        item(menu, Ux.t("New folder", "Nueva carpeta"), "", here, () -> host.newFolder(this));
        menu.addSeparator();
        item(menu, Ux.t("Select all", "Seleccionar todo"), "Ctrl+A", true, () -> {
            if (!rows.isEmpty()) list.setSelectionInterval(0, rows.size() - 1);
        });
        item(menu, Ux.t("Refresh", "Actualizar"), "", true, this::reload);
        return menu;
    }

    private static void item(JPopupMenu menu, String text, String keys, boolean enabled, Runnable action) {
        JMenuItem i = new JMenuItem(keys.isEmpty() ? text : text + "     " + keys);
        i.setFont(Ux.font(13));
        i.setBorder(BorderFactory.createEmptyBorder(7, 12, 7, 12));
        i.setEnabled(enabled);
        i.addActionListener(e -> action.run());
        menu.add(i);
    }

    private int at(java.awt.Point p) {
        int i = list.locationToIndex(p);
        return i >= 0 && list.getCellBounds(i, i).contains(p) ? i : -1;
    }

    private void key(KeyStroke stroke, Runnable action) {
        String id = "aura" + stroke;
        list.getInputMap(JComponent.WHEN_FOCUSED).put(stroke, id);
        list.getActionMap().put(id, new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) { action.run(); }
        });
    }

    private final class Dropping extends TransferHandler {
        @Override public int getSourceActions(JComponent c) { return COPY; }

        @Override protected Transferable createTransferable(JComponent c) {
            dragging = FilePane.this;
            return new StringSelection(DRAG);
        }

        @Override public boolean canImport(TransferSupport s) {
            if (!s.isDrop()) return false;
            boolean outside = s.isDataFlavorSupported(DataFlavor.javaFileListFlavor);
            boolean inside = s.isDataFlavorSupported(DataFlavor.stringFlavor) && dragging != null && dragging != FilePane.this;
            return (outside || inside) && side.writable(path);
        }

        @SuppressWarnings("unchecked")
        @Override public boolean importData(TransferSupport s) {
            if (!canImport(s)) return false;
            String folder = path;
            int row = at(s.getDropLocation().getDropPoint());
            if (row >= 0 && rows.get(row).folder) folder = rows.get(row).path;
            try {
                if (s.isDataFlavorSupported(DataFlavor.javaFileListFlavor)) {
                    host.dropped(FilePane.this, folder, null, null,
                            (List<File>) s.getTransferable().getTransferData(DataFlavor.javaFileListFlavor));
                } else {
                    if (!DRAG.equals(s.getTransferable().getTransferData(DataFlavor.stringFlavor))) return false;
                    host.dropped(FilePane.this, folder, dragging, dragging.selected(), null);
                }
                return true;
            } catch (Exception e) {
                return false;
            }
        }
    }

    /** The panel being used wears its color around it. */
    void active(boolean on) { colors(Ux.SURFACE, on ? Ux.alpha(color, 0xB0) : Ux.LINE); }

    void pending() {
        int n = host.waiting(this);
        paste.setText(Ux.t("Paste ", "Pegar ") + n);
        paste.setToolTipText("Ctrl+V");
        paste.setVisible(n > 0);
        revalidate();
    }

    List<Side.Entry> selected() { return new ArrayList<>(list.getSelectedValuesList()); }

    List<Side.Entry> entries() { return new ArrayList<>(rows); }

    private void openRow(int row) {
        if (row < 0 || row >= rows.size()) return;
        Side.Entry e = rows.get(row);
        if (e.folder) go(e.path);
        else host.open(this, e);
    }

    void go(String to) {
        path = to;
        list.clearSelection();
        rows.clear();
        model.changed();
        reload();
    }

    void up() {
        if (!path.isEmpty()) go(side.parent(path));
    }

    /** Reads the folder away from the window's own thread, so a slow disk or network never freezes it. */
    void reload() {
        String at = path;
        where.setText(side.show(at));
        info.setText(Ux.t("Loading…", "Cargando…"));
        io.execute(() -> {
            List<Side.Entry> found = new ArrayList<>();
            String error = null;
            try {
                found = side.list(at);
                found.sort(Comparator.<Side.Entry, Boolean>comparing(e -> !e.folder)
                        .thenComparing(e -> e.name, String.CASE_INSENSITIVE_ORDER));
            } catch (Exception e) {
                error = e.getMessage();
            }
            List<Side.Entry> result = found;
            String message = error;
            SwingUtilities.invokeLater(() -> {
                if (!at.equals(path)) return;
                list.clearSelection();
                rows.clear();
                rows.addAll(result);
                model.changed();
                list.revalidate();
                list.repaint();
                long folders = rows.stream().filter(e -> e.folder).count(), bytes = rows.stream().mapToLong(e -> e.size).sum();
                String free = side.free < 0 ? "" : "   ·   " + Ux.size(side.free) + " " + Ux.t("free", "libres");
                info.setText(message != null ? message : folders + " " + Ux.t("folders", "carpetas") + "  ·  "
                        + (rows.size() - folders) + " " + Ux.t("files", "archivos") + "  ·  " + Ux.size(bytes) + free);
            });
        });
    }

    void close() { io.shutdownNow(); }

    private static final class ThinBar extends javax.swing.plaf.basic.BasicScrollBarUI {
        @Override protected void configureScrollBarColors() {
            thumbColor = Ux.LINE;
            trackColor = Ux.SURFACE;
        }

        private javax.swing.JButton none() {
            javax.swing.JButton b = new javax.swing.JButton();
            b.setPreferredSize(new java.awt.Dimension(0, 0));
            return b;
        }

        @Override protected javax.swing.JButton createDecreaseButton(int orientation) { return none(); }
        @Override protected javax.swing.JButton createIncreaseButton(int orientation) { return none(); }

        @Override protected void paintThumb(java.awt.Graphics g, JComponent c, java.awt.Rectangle r) {
            java.awt.Graphics2D g2 = Ux.smooth(g);
            g2.setColor(Ux.LINE);
            g2.fillRoundRect(r.x + 2, r.y + 2, r.width - 4, r.height - 4, 6, 6);
            g2.dispose();
        }
    }
}
