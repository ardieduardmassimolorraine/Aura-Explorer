import com.atlascompany.aura.link.Renamer;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.GridLayout;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.DefaultTableModel;

/** Ultra Rename: many files at once, on either device, with every new name shown first. */
final class RenameDialog {
    /** Asks for the rules and returns the new names, or null if cancelled. */
    static List<String> ask(JFrame frame, List<Side.Entry> chosen, List<Side.Entry> everything) {
        JDialog dialog = new JDialog(frame, "Ultra Rename", true);
        JTextField pattern = field(), find = field(), replace = field(), before = field(), after = field();
        JCheckBox regex = check("Regex"), match = check(Ux.t("Match case", "Distinguir mayúsculas"));
        JComboBox<String> scope = combo(Ux.t("Name", "Nombre"), Ux.t("Extension", "Extensión"), Ux.t("Both", "Ambos"));
        JComboBox<String> letters = combo(Ux.t("As is", "Igual"), Ux.t("lower", "minúsculas"),
                Ux.t("UPPER", "MAYÚSCULAS"), Ux.t("Title", "Título"));
        JComboBox<String> digits = combo("1", "2", "3", "4");

        JPanel form = new JPanel(new GridLayout(0, 2, 12, 8));
        form.setOpaque(false);
        add(form, Ux.t("New name, e.g. Trip {n}", "Nombre nuevo, ej. Viaje {n}"), pattern);
        add(form, Ux.t("Digits of {n}", "Cifras de {n}"), digits);
        add(form, Ux.t("Find", "Buscar"), find);
        add(form, Ux.t("Replace with", "Reemplazar con"), replace);
        add(form, Ux.t("Add before", "Añadir antes"), before);
        add(form, Ux.t("Add after", "Añadir después"), after);
        add(form, Ux.t("Apply to", "Aplicar a"), scope);
        add(form, Ux.t("Letters", "Letras"), letters);
        form.add(regex);
        form.add(match);

        DefaultTableModel model = new DefaultTableModel(new String[]{Ux.t("Now", "Ahora"), Ux.t("Will be", "Quedará")}, 0) {
            @Override public boolean isCellEditable(int row, int column) { return false; }
        };
        JTable table = new JTable(model);
        table.setBackground(Ux.SURFACE);
        table.setForeground(Ux.TEXT);
        table.setFont(Ux.font(13));
        table.setRowHeight(26);
        table.setShowGrid(false);
        table.getTableHeader().setBackground(Ux.RAISED);
        table.getTableHeader().setForeground(Ux.SUB);
        JScrollPane scroll = new JScrollPane(table);
        scroll.getViewport().setBackground(Ux.SURFACE);
        scroll.setBorder(BorderFactory.createLineBorder(Ux.LINE));
        scroll.setPreferredSize(new Dimension(640, 240));

        javax.swing.JLabel problem = Ux.label(" ", Ux.font(12), Ux.DANGER);
        List<List<String>> result = new ArrayList<>();
        List<String> names = new ArrayList<>();
        JButton apply = Ux.button(Ux.t("Rename", "Renombrar"), true, e -> {
            result.add(new ArrayList<>(names));
            dialog.dispose();
        });

        // What is already in the folder and is not being renamed.
        Set<String> staying = new HashSet<>();
        Set<String> leaving = new HashSet<>();
        for (Side.Entry e : chosen) leaving.add(key(e.name));
        for (Side.Entry e : everything) if (!leaving.contains(key(e.name))) staying.add(key(e.name));

        Runnable update = () -> {
            Renamer.Rules r = new Renamer.Rules();
            r.pattern = pattern.getText();
            r.find = find.getText();
            r.replace = replace.getText();
            r.prefix = before.getText();
            r.suffix = after.getText();
            r.regex = regex.isSelected();
            r.matchCase = match.isSelected();
            r.scope = scope.getSelectedIndex();
            r.letters = letters.getSelectedIndex();
            r.digits = digits.getSelectedIndex() + 1;
            List<Renamer.Source> sources = new ArrayList<>();
            for (Side.Entry e : chosen) sources.add(new Renamer.Source(e.name, e.folder, e.modified));
            String error = null;
            names.clear();
            try {
                names.addAll(Renamer.names(sources, r));
            } catch (IllegalArgumentException bad) {
                for (Side.Entry e : chosen) names.add(e.name);
                error = Ux.t("That expression is not valid", "Esa expresión no es válida");
            }
            model.setRowCount(0);
            Set<String> used = new HashSet<>(staying);
            int changes = 0;
            for (int i = 0; i < chosen.size(); i++) {
                String to = names.get(i);
                if (!to.equals(chosen.get(i).name)) changes++;
                boolean bad = to.isEmpty() || to.startsWith(".") || to.matches(".*[\\\\/].*") || !used.add(key(to));
                if (bad && error == null) error = Ux.t("Repeated or invalid name: ", "Nombre repetido o no válido: ") + to;
                model.addRow(new Object[]{chosen.get(i).name, to});
            }
            problem.setText(error == null ? " " : error);
            apply.setEnabled(error == null && changes > 0);
            apply.setText(Ux.t("Rename ", "Renombrar ") + changes);
        };
        DocumentListener typing = new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent e) { update.run(); }
            @Override public void removeUpdate(DocumentEvent e) { update.run(); }
            @Override public void changedUpdate(DocumentEvent e) { update.run(); }
        };
        for (JTextField f : new JTextField[]{pattern, find, replace, before, after}) f.getDocument().addDocumentListener(typing);
        regex.addActionListener(e -> update.run());
        match.addActionListener(e -> update.run());
        for (JComboBox<String> c : java.util.Arrays.asList(scope, letters, digits)) c.addActionListener(e -> update.run());

        JPanel buttons = new JPanel();
        buttons.setOpaque(false);
        buttons.setLayout(new BoxLayout(buttons, BoxLayout.X_AXIS));
        buttons.add(problem);
        buttons.add(Box.createHorizontalGlue());
        buttons.add(Ux.button(Ux.t("Cancel", "Cancelar"), false, e -> dialog.dispose()));
        buttons.add(Box.createHorizontalStrut(8));
        buttons.add(apply);

        JPanel page = new JPanel(new BorderLayout(0, 14));
        page.setBackground(Ux.BG);
        page.setBorder(BorderFactory.createEmptyBorder(18, 18, 18, 18));
        page.add(form, BorderLayout.NORTH);
        page.add(scroll, BorderLayout.CENTER);
        page.add(buttons, BorderLayout.SOUTH);
        update.run();
        dialog.setContentPane(page);
        dialog.pack();
        dialog.setLocationRelativeTo(frame);
        dialog.setVisible(true);
        return result.isEmpty() ? null : result.get(0);
    }

    /** Renames one by one through temporary names so files can swap, and undoes all of it if one fails. */
    static void apply(Side side, String folder, List<Side.Entry> chosen, List<String> names) throws IOException {
        String stamp = "aura-tmp-" + System.nanoTime() + "-";
        // What each file is called right now, so a failure can be walked back.
        List<String> now = new ArrayList<>();
        for (Side.Entry e : chosen) now.add(e.name);
        try {
            for (int i = 0; i < chosen.size(); i++)
                if (!chosen.get(i).name.equals(names.get(i))) step(side, folder, chosen.get(i), now, i, stamp + i);
            for (int i = 0; i < chosen.size(); i++)
                if (!chosen.get(i).name.equals(names.get(i))) step(side, folder, chosen.get(i), now, i, names.get(i));
        } catch (IOException failed) {
            for (int i = 0; i < chosen.size(); i++)
                if (!now.get(i).equals(chosen.get(i).name)) {
                    try {
                        step(side, folder, chosen.get(i), now, i, stamp + "back-" + i);
                    } catch (IOException ignored) {
                    }
                }
            for (int i = 0; i < chosen.size(); i++)
                if (!now.get(i).equals(chosen.get(i).name)) {
                    try {
                        step(side, folder, chosen.get(i), now, i, chosen.get(i).name);
                    } catch (IOException ignored) {
                    }
                }
            throw failed;
        }
    }

    private static void step(Side side, String folder, Side.Entry e, List<String> now, int i, String to) throws IOException {
        side.rename(new Side.Entry(now.get(i), side.join(folder, now.get(i)), e.folder, e.size, e.modified), to);
        now.set(i, to);
    }

    private static String key(String name) { return name.toLowerCase(Locale.ROOT); }

    private static JTextField field() {
        JTextField f = new JTextField();
        f.setBackground(Ux.RAISED);
        f.setForeground(Ux.TEXT);
        f.setCaretColor(Ux.TEXT);
        f.setFont(Ux.font(13));
        f.setBorder(BorderFactory.createEmptyBorder(6, 10, 6, 10));
        return f;
    }

    private static JCheckBox check(String text) {
        JCheckBox c = new JCheckBox(text);
        c.setOpaque(false);
        c.setForeground(Ux.TEXT);
        c.setFont(Ux.font(13));
        return c;
    }

    private static JComboBox<String> combo(String... options) {
        JComboBox<String> c = new JComboBox<>(options);
        c.setBackground(Ux.RAISED);
        c.setForeground(Ux.TEXT);
        c.setFont(Ux.font(13));
        return c;
    }

    private static void add(JPanel form, String name, java.awt.Component control) {
        JPanel row = new JPanel(new BorderLayout(8, 0));
        row.setOpaque(false);
        javax.swing.JLabel l = Ux.label(name, Ux.font(12), Ux.SUB);
        l.setPreferredSize(new Dimension(150, 26));
        row.add(l, BorderLayout.WEST);
        row.add(control, BorderLayout.CENTER);
        form.add(row);
    }
}
