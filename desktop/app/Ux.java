import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Font;
import java.awt.GradientPaint;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.Insets;
import java.awt.RenderingHints;
import java.awt.event.ActionListener;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Date;
import java.util.Locale;

import javax.swing.BorderFactory;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.plaf.basic.BasicButtonUI;

/** Colors, type and small pieces of the computer program: the same Midnight design as the phone. */
final class Ux {
    static final Color BG = new Color(0x0B1022), SURFACE = new Color(0x141B36), RAISED = new Color(0x171F3F),
            HOVER = new Color(0x222C55), TEXT = new Color(0xF4F6FF), SUB = new Color(0xA9B2D0),
            LINE = new Color(0x2B3560), ACCENT = new Color(0x4FD2FF), DANGER = new Color(0xE5707B);
    /** The first two panel colors of the phone, with the darker backs of their folders. */
    static final Color[] PANEL = {new Color(0x4FD2FF), new Color(0xD9B46A)};
    private static final Color[] BACK = {new Color(0x2A7FB8), new Color(0x8F7238)};

    private static final String FAMILY = Arrays.asList(GraphicsEnvironment.getLocalGraphicsEnvironment()
            .getAvailableFontFamilyNames()).contains("Segoe UI") ? "Segoe UI" : Font.SANS_SERIF;

    static final boolean SPANISH = Locale.getDefault().getLanguage().equals("es");

    static String t(String english, String spanish) { return SPANISH ? spanish : english; }

    static Font font(float size) { return new Font(FAMILY, Font.PLAIN, 12).deriveFont(size); }

    static Font bold(float size) { return new Font(FAMILY, Font.BOLD, 12).deriveFont(size); }

    static Color alpha(Color c, int a) { return new Color(c.getRed(), c.getGreen(), c.getBlue(), a); }

    /** A color seen through another, so lists can repaint solid rows. */
    static Color mix(Color over, Color under, float amount) {
        return new Color(Math.round(under.getRed() + (over.getRed() - under.getRed()) * amount),
                Math.round(under.getGreen() + (over.getGreen() - under.getGreen()) * amount),
                Math.round(under.getBlue() + (over.getBlue() - under.getBlue()) * amount));
    }

    static JLabel label(String text, Font font, Color color) {
        JLabel l = new JLabel(text);
        l.setFont(font);
        l.setForeground(color);
        return l;
    }

    /** A rounded surface with a hairline around it. */
    static class Card extends JPanel {
        private Color fill, line;
        private final int radius;

        Card(Color fill, Color line, int radius) {
            super(new BorderLayout());
            this.fill = fill;
            this.line = line;
            this.radius = radius;
            setOpaque(false);
        }

        void colors(Color fill, Color line) {
            this.fill = fill;
            this.line = line;
            repaint();
        }

        @Override protected void paintComponent(Graphics g) {
            Graphics2D g2 = smooth(g);
            g2.setColor(fill);
            g2.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, radius, radius);
            if (line != null) {
                g2.setColor(line);
                g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, radius, radius);
            }
            g2.dispose();
            super.paintComponent(g);
        }
    }

    static JButton button(String text, boolean primary, ActionListener action) {
        return button(text, primary ? ACCENT : RAISED, primary ? BG : TEXT, action);
    }

    static JButton button(String text, Color fill, Color ink, ActionListener action) {
        JButton b = new JButton(text);
        b.setUI(new BasicButtonUI() {
            @Override public void paint(Graphics g, javax.swing.JComponent c) {
                Graphics2D g2 = smooth(g);
                JButton button = (JButton) c;
                Color now = fill;
                if (button.getModel().isPressed()) now = mix(Color.BLACK, fill.getAlpha() == 0 ? RAISED : fill, 0.2f);
                else if (button.getModel().isRollover()) now = fill.getAlpha() == 0 || fill.equals(RAISED) ? HOVER
                        : mix(Color.WHITE, fill, 0.18f);
                g2.setColor(button.isEnabled() ? now : SURFACE);
                g2.fillRoundRect(0, 0, c.getWidth(), c.getHeight(), 14, 14);
                g2.dispose();
                super.paint(g, c);
            }
        });
        b.setFont(bold(12.5f));
        b.setForeground(ink);
        b.setOpaque(false);
        b.setContentAreaFilled(false);
        b.setBorder(BorderFactory.createEmptyBorder(8, 14, 8, 14));
        b.setMargin(new Insets(0, 0, 0, 0));
        b.setFocusable(false);
        b.setRolloverEnabled(true);
        b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        b.addActionListener(action);
        return b;
    }

    static Graphics2D smooth(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        return g2;
    }

    static String size(long bytes) {
        if (bytes < 1024) return bytes + " B";
        double v = bytes;
        String[] units = {"KB", "MB", "GB", "TB"};
        int i = -1;
        do {
            v /= 1024;
            i++;
        } while (v >= 1024 && i < units.length - 1);
        return String.format(v >= 100 ? "%.0f %s" : "%.1f %s", v, units[i]);
    }

    static String date(long time) { return time <= 0 ? "" : new SimpleDateFormat("yyyy-MM-dd  HH:mm").format(new Date(time)); }

    /** The folders and pages of the phone, drawn on the same 48 point grid. */
    static Icon icon(boolean folder, String name, int panel, int size) {
        return new Icon() {
            @Override public int getIconWidth() { return size; }
            @Override public int getIconHeight() { return size; }

            @Override public void paintIcon(Component c, Graphics g, int x, int y) {
                Graphics2D g2 = smooth(g);
                g2.translate(x, y);
                g2.scale(size / 48.0, size / 48.0);
                if (folder) folder(g2, panel);
                else page(g2, name);
                g2.dispose();
            }
        };
    }

    private static void folder(Graphics2D g, int panel) {
        Color front = PANEL[panel];
        g.setColor(new Color(0, 0, 0, 48));
        g.fill(new RoundRectangle2D.Float(3, 17, 42, 28.6f, 14, 14));
        Path2D.Float p = new Path2D.Float();
        p.moveTo(2, 10);
        p.quadTo(2, 4.4f, 7.6f, 4.4f);
        p.lineTo(15.4f, 4.4f);
        p.curveTo(18.4f, 4.4f, 19.4f, 9.6f, 22.8f, 9.6f);
        p.lineTo(40.4f, 9.6f);
        p.quadTo(46, 9.6f, 46, 15.2f);
        p.lineTo(46, 30);
        p.lineTo(2, 30);
        p.closePath();
        g.setColor(BACK[panel]);
        g.fill(p);
        g.setPaint(new GradientPaint(0, 15, mix(Color.WHITE, front, 0.22f), 0, 44, mix(Color.BLACK, front, 0.08f)));
        g.fill(new RoundRectangle2D.Float(2, 15, 44, 29, 13, 13));
        g.setColor(new Color(255, 255, 255, 102));
        g.fill(new RoundRectangle2D.Float(6.5f, 15.9f, 35, 1.1f, 1, 1));
    }

    private static void page(Graphics2D g, String name) {
        String ext = name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
        if (name.lastIndexOf('.') < 0) ext = "";
        Color color = colorFor(ext);
        boolean box = "zip rar 7z tar gz tgz iso cab jar apk xz bz2".contains(ext) && !ext.isEmpty();
        Path2D.Float p = new Path2D.Float();
        if (box) p.append(new RoundRectangle2D.Float(7, 7, 34, 34, 18, 18), false);
        else {
            p.moveTo(10, 8);
            p.quadTo(10, 4, 14, 4);
            p.lineTo(29, 4);
            p.lineTo(39, 14);
            p.lineTo(39, 40);
            p.quadTo(39, 44, 35, 44);
            p.lineTo(14, 44);
            p.quadTo(10, 44, 10, 40);
            p.closePath();
        }
        g.setColor(mix(color, SURFACE, 0.19f));
        g.fill(p);
        g.setColor(alpha(color, 153));
        g.setStroke(new java.awt.BasicStroke(1.3f));
        g.draw(p);
        if (!box) {
            Path2D.Float corner = new Path2D.Float();
            corner.moveTo(29, 4);
            corner.lineTo(29, 11);
            corner.quadTo(29, 14, 32, 14);
            corner.lineTo(39, 14);
            corner.closePath();
            g.setColor(color);
            g.fill(corner);
        }
        String label = ext.toUpperCase(Locale.ROOT);
        if (label.length() > 4) label = label.substring(0, 4);
        g.setColor(color);
        if (label.isEmpty()) {
            g.fill(new RoundRectangle2D.Float(16, 20, 17, 2.6f, 2, 2));
            g.fill(new RoundRectangle2D.Float(16, 26, 17, 2.6f, 2, 2));
            g.fill(new RoundRectangle2D.Float(16, 32, 11, 2.6f, 2, 2));
            return;
        }
        float top = box ? 17.5f : 23;
        g.fill(new RoundRectangle2D.Float(box ? 11 : 6, top, box ? 26 : 30, 13, 7, 7));
        g.setColor(BG);
        g.setFont(bold(label.length() > 3 ? 8 : 9.4f));
        float width = g.getFontMetrics().stringWidth(label);
        g.drawString(label, (box ? 24 : 21) - width / 2, top + 9.6f);
    }

    private static Color colorFor(String e) {
        String k = " " + e + " ";
        if (" jpg jpeg png gif webp bmp heic svg xls xlsx csv ods ".contains(k)) return new Color(0x63E6B0);
        if (" mp4 mkv avi mov webm 3gp ".contains(k)) return new Color(0xB79CFF);
        if (" mp3 m4a wav ogg flac aac opus ppt pptx odp ".contains(k)) return new Color(0xFFAE70);
        if (e.equals("pdf")) return new Color(0xFF8A96);
        if (" doc docx txt md odt rtf json xml html ".contains(k)) return new Color(0x8FB8FF);
        if (" zip rar 7z tar gz tgz iso cab jar xz bz2 ".contains(k)) return new Color(0xFFD166);
        if (e.equals("apk")) return new Color(0x5EE0D2);
        return new Color(0xB8C0DA);
    }
}
