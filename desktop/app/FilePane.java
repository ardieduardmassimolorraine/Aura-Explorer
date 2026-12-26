import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.StringSelection;
import java.awt.datatransfer.Transferable;
import java.awt.event.ActionEvent;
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
import javax.swing.BorderFactory;
import javax.swing.DropMode;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.KeyStroke;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.TransferHandler;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableCellRenderer;

/** The list of one side, with its path and buttons. */
final class FilePane extends JPanel {
    interface Host {
        void open(FilePane pane, Side.Entry file);
        /** Files dragged from the other pane, or from the computer's own file manager, onto this one. */
        void dropped(FilePane to, String folder, FilePane from, List<Side.Entry> entries, List<File> outside);
        void newFolder(FilePane pane);
        void rename(FilePane pane);
        void delete(FilePane pane);
        void copyAcross(FilePane from);
        void failed(String message);
    }

    private static final String DRAG = "aura-drag";
    private static FilePane dragging;

    final Side side;
    private final Host host;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final List<Side.Entry> rows = new ArrayList<>();
    private final javax.swing.JLabel where, foot;
    final JTable table;
    String path;

    private final AbstractTableModel model = new AbstractTableModel() {
        @Override public int getRowCount() { return rows.size(); }
        @Override public int getColumnCount() { return 3; }

        @Override public String getColumnName(int c) {
            return c == 0 ? Ux.t("Name", "Nombre") : c == 1 ? Ux.t("Size", "Tamaño") : Ux.t("Modified", "Modificado");
        }

        @Override public Object getValueAt(int r, int c) {
            Side.Entry e = rows.get(r);
            return c == 0 ? e.name : c == 1 ? e.folder ? "" : Ux.size(e.size) : Ux.date(e.modified);
        }
    };

    FilePane(String title, Side side, String start, Host host) {
        super(new BorderLayout());
        this.side = side;
        this.host = host;
        path = start;
        setBackground(Ux.SURFACE);
        setBorder(BorderFactory.createLineBorder(Ux.LINE));

        JPanel head = new JPanel(new BorderLayout(0, 8));
        head.setOpaque(false);
        head.setBorder(BorderFactory.createEmptyBorder(12, 14, 10, 14));
        head.add(Ux.label(title, Ux.bold(15), Ux.TEXT), BorderLayout.NORTH);
        where = Ux.label(" ", Ux.font(12), Ux.SUB);
        head.add(where, BorderLayout.CENTER);
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        buttons.setOpaque(false);
        for (JComponent b : new JComponent[]{
                Ux.button(Ux.t("↑ Up", "↑ Subir"), false, e -> up()),
                Ux.button(Ux.t("Refresh", "Actualizar"), false, e -> reload()),
                Ux.button(Ux.t("New folder", "Nueva carpeta"), false, e -> host.newFolder(this)),
                Ux.button(Ux.t("Rename", "Renombrar"), false, e -> host.rename(this)),
                Ux.button(Ux.t("Delete", "Eliminar"), false, e -> host.delete(this))}) {
            buttons.add(b);
            buttons.add(javax.swing.Box.createHorizontalStrut(6));
        }
        head.add(buttons, BorderLayout.SOUTH);
        add(head, BorderLayout.NORTH);

        table = new JTable(model);
        style();
        JScrollPane scroll = new JScrollPane(table);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.getViewport().setBackground(Ux.SURFACE);
        scroll.getViewport().setTransferHandler(new Dropping());
        scroll.getVerticalScrollBar().setUI(new ThinBar());
        scroll.getVerticalScrollBar().setPreferredSize(new java.awt.Dimension(10, 0));
        scroll.getVerticalScrollBar().setUnitIncrement(24);
        add(scroll, BorderLayout.CENTER);

        foot = Ux.label(" ", Ux.font(11), Ux.SUB);
        foot.setBorder(BorderFactory.createEmptyBorder(6, 14, 8, 14));
        add(foot, BorderLayout.SOUTH);
        reload();
    }

    private void style() {
        table.setBackground(Ux.SURFACE);
        table.setForeground(Ux.TEXT);
        table.setFont(Ux.font(13));
        table.setRowHeight(30);
        table.setShowGrid(false);
        table.setIntercellSpacing(new java.awt.Dimension(0, 0));
        table.setFillsViewportHeight(true);
        table.setSelectionBackground(Ux.SELECTED);
        table.setSelectionForeground(Ux.TEXT);
        table.setAutoResizeMode(JTable.AUTO_RESIZE_SUBSEQUENT_COLUMNS);
        TableCellRenderer cell = new DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable t, Object value, boolean selected, boolean focus, int row, int column) {
                super.getTableCellRendererComponent(t, value, selected, false, row, column);
                setBorder(BorderFactory.createEmptyBorder(0, column == 0 ? 14 : 6, 0, 10));
                setForeground(column == 0 ? Ux.TEXT : Ux.SUB);
                setBackground(selected ? Ux.SELECTED : Ux.SURFACE);
                setHorizontalAlignment(column == 1 ? SwingConstants.RIGHT : SwingConstants.LEFT);
                Side.Entry e = rows.get(row);
                setIcon(column == 0 ? Ux.icon(e.folder, e.name) : null);
                setIconTextGap(10);
                return this;
            }
        };
        table.setDefaultRenderer(Object.class, cell);
        table.getColumnModel().getColumn(0).setPreferredWidth(260);
        table.getColumnModel().getColumn(1).setPreferredWidth(80);
        table.getColumnModel().getColumn(2).setPreferredWidth(130);
        table.getTableHeader().setReorderingAllowed(false);
        table.getTableHeader().setDefaultRenderer(new DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable t, Object value, boolean selected, boolean focus, int row, int column) {
                super.getTableCellRendererComponent(t, value, false, false, row, column);
                setFont(Ux.font(11));
                setForeground(Ux.SUB);
                setBackground(Ux.SURFACE);
                setHorizontalAlignment(column == 1 ? SwingConstants.RIGHT : SwingConstants.LEFT);
                setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, Ux.LINE),
                        BorderFactory.createEmptyBorder(4, column == 0 ? 14 : 6, 6, 10)));
                return this;
            }
        });

        table.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && SwingUtilities.isLeftMouseButton(e)) openRow(table.rowAtPoint(e.getPoint()));
            }
        });
        key(KeyEvent.VK_ENTER, () -> openRow(table.getSelectedRow()));
        key(KeyEvent.VK_BACK_SPACE, this::up);
        key(KeyEvent.VK_F2, () -> host.rename(this));
        key(KeyEvent.VK_DELETE, () -> host.delete(this));
        key(KeyEvent.VK_F5, () -> host.copyAcross(this));

        table.setDragEnabled(true);
        table.setDropMode(DropMode.ON);
        table.setTransferHandler(new Dropping());
    }

    private void key(int code, Runnable action) {
        String id = "aura" + code;
        table.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(KeyStroke.getKeyStroke(code, 0), id);
        table.getActionMap().put(id, new AbstractAction() {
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
            if (s.getComponent() == table) {
                int row = table.rowAtPoint(s.getDropLocation().getDropPoint());
                if (row >= 0 && rows.get(row).folder) folder = rows.get(row).path;
            }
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

    List<Side.Entry> selected() {
        List<Side.Entry> out = new ArrayList<>();
        for (int row : table.getSelectedRows()) if (row < rows.size()) out.add(rows.get(row));
        return out;
    }

    private void openRow(int row) {
        if (row < 0 || row >= rows.size()) return;
        Side.Entry e = rows.get(row);
        if (e.folder) go(e.path);
        else host.open(this, e);
    }

    void go(String to) {
        path = to;
        rows.clear();
        model.fireTableDataChanged();
        reload();
    }

    void up() {
        if (!path.isEmpty()) go(side.parent(path));
    }

    /** Reads the folder away from the window's own thread, so a slow disk or network never freezes it. */
    void reload() {
        String at = path;
        where.setText(side.show(at));
        foot.setText(Ux.t("Loading…", "Cargando…"));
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
                rows.clear();
                rows.addAll(result);
                model.fireTableDataChanged();
                String free = side.free < 0 ? "" : "   ·   " + Ux.size(side.free) + " " + Ux.t("free", "libres");
                foot.setText(message != null ? message : rows.size() + " " + Ux.t("items", "elementos") + free);
            });
        });
    }

    void close() { io.shutdownNow(); }

    private static final class ThinBar extends javax.swing.plaf.basic.BasicScrollBarUI {
        @Override protected void configureScrollBarColors() {
            thumbColor = Ux.RAISED;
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
            g2.setColor(new java.awt.Color(0x3A4A43));
            g2.fillRoundRect(r.x + 2, r.y + 2, r.width - 4, r.height - 4, 6, 6);
            g2.dispose();
        }
    }
}
