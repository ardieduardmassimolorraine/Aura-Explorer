import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.Insets;
import java.awt.RenderingHints;
import java.awt.event.ActionListener;
import java.awt.geom.Path2D;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Date;
import java.util.Locale;

import javax.swing.BorderFactory;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.plaf.basic.BasicButtonUI;

/** Colors, type and small pieces shared by the computer program; the same Emerald look as the phone. */
final class Ux {
    static final Color BG = new Color(0x101513), SURFACE = new Color(0x171E1B), RAISED = new Color(0x212A26),
            TEXT = new Color(0xE4EAE7), SUB = new Color(0x8B9A93), LINE = new Color(0x26312C), ACCENT = new Color(0x3FAE86),
            SELECTED = new Color(0x1F3D32);

    private static final String FAMILY = Arrays.asList(GraphicsEnvironment.getLocalGraphicsEnvironment()
            .getAvailableFontFamilyNames()).contains("Segoe UI") ? "Segoe UI" : Font.SANS_SERIF;

    static final boolean SPANISH = Locale.getDefault().getLanguage().equals("es");

    static String t(String english, String spanish) { return SPANISH ? spanish : english; }

    static Font font(int size) { return new Font(FAMILY, Font.PLAIN, size); }

    static Font bold(int size) { return new Font(FAMILY, Font.BOLD, size); }

    static JLabel label(String text, Font font, Color color) {
        JLabel l = new JLabel(text);
        l.setFont(font);
        l.setForeground(color);
        return l;
    }

    static JButton button(String text, boolean primary, ActionListener action) {
        JButton b = new JButton(text);
        b.setUI(new BasicButtonUI() {
            @Override public void paint(Graphics g, javax.swing.JComponent c) {
                Graphics2D g2 = smooth(g);
                JButton button = (JButton) c;
                Color fill = primary ? ACCENT : RAISED;
                if (button.getModel().isPressed()) fill = fill.darker();
                else if (button.getModel().isRollover()) fill = primary ? fill.brighter() : new Color(0x2B3631);
                g2.setColor(button.isEnabled() ? fill : SURFACE);
                g2.fillRoundRect(0, 0, c.getWidth(), c.getHeight(), 10, 10);
                g2.dispose();
                super.paint(g, c);
            }
        });
        b.setFont(font(13));
        b.setForeground(primary ? BG : TEXT);
        b.setOpaque(false);
        b.setContentAreaFilled(false);
        b.setBorder(BorderFactory.createEmptyBorder(7, 14, 7, 14));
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

    /** A flat folder or page, like the ones on the phone. */
    static Icon icon(boolean folder, String name) {
        final Color color = folder ? ACCENT : colorFor(name);
        return new Icon() {
            @Override public int getIconWidth() { return 20; }
            @Override public int getIconHeight() { return 20; }

            @Override public void paintIcon(Component c, Graphics g, int x, int y) {
                Graphics2D g2 = smooth(g);
                g2.translate(x, y);
                Path2D.Float p = new Path2D.Float();
                if (folder) {
                    g2.setColor(color.darker());
                    g2.fillRoundRect(1, 3, 9, 6, 3, 3);
                    g2.fillRoundRect(1, 5, 18, 8, 3, 3);
                    g2.setColor(color);
                    g2.fillRoundRect(1, 7, 18, 10, 3, 3);
                } else {
                    p.moveTo(4, 1);
                    p.lineTo(12, 1);
                    p.lineTo(17, 6);
                    p.lineTo(17, 19);
                    p.lineTo(4, 19);
                    p.closePath();
                    g2.setColor(color);
                    g2.fill(p);
                    g2.setColor(new Color(255, 255, 255, 110));
                    g2.fillPolygon(new int[]{12, 17, 12}, new int[]{1, 6, 6}, 3);
                }
                g2.dispose();
            }
        };
    }

    private static Color colorFor(String name) {
        String e = name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
        if ("jpg jpeg png gif webp bmp heic".contains(e)) return new Color(0x4F9378);
        if ("mp4 mkv avi mov webm 3gp".contains(e)) return new Color(0x7A6EA8);
        if ("mp3 m4a wav ogg flac aac opus".contains(e)) return new Color(0xB47D50);
        if (e.equals("pdf")) return new Color(0xB25557);
        if ("doc docx txt md xls xlsx ppt pptx csv".contains(e)) return new Color(0x5479AD);
        if ("zip rar 7z tar gz".contains(e)) return new Color(0xA48C48);
        return new Color(0x737C85);
    }
}
