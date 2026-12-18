package arena;

import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.net.*;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import javax.swing.*;
import javax.swing.border.EmptyBorder;

final class Theme {
    static final Color INK = new Color(0x193E34), MUTED = new Color(0x526C60),
            CANVAS = new Color(0xF6F6EE), PAPER = new Color(0xFFFEF9),
            LINE = new Color(0xD2DBCD), SOFT = new Color(0xE9EFE3), GOLD = new Color(0xF6D36C);
    static final Color[] SNAKES = {new Color(0xE95D43), new Color(0x327DDB),
            new Color(0x4CA982), new Color(0xE5A629), new Color(0x9A74D1)};
    private static final Set<String> FAMILIES = new HashSet<>(Arrays.asList(
            GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames()));
    private static final String UI = first("Microsoft JhengHei UI", "Microsoft JhengHei", "PingFang TC",
            "Noto Sans CJK TC", "Dialog");
    private static final String LATIN = first("Bahnschrift", "Inter", "Arial", "Dialog");
    private Theme() {}

    private static String first(String... options) {
        return Arrays.stream(options).filter(FAMILIES::contains).findFirst().orElse("Dialog");
    }
    static Font font(int size, boolean bold) { return new Font(UI, bold ? Font.BOLD : Font.PLAIN, size); }
    static Font latin(int size, boolean bold) { return new Font(LATIN, bold ? Font.BOLD : Font.PLAIN, size); }
    static Color snake(int index) { return SNAKES[Math.floorMod(index, SNAKES.length)]; }
    static void smooth(Graphics2D g) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
    }
    static JPanel clear(LayoutManager layout) {
        JPanel p = new JPanel(layout);
        p.setOpaque(false);
        return p;
    }
    static JLabel label(String text, int size, boolean bold, Color color) {
        JLabel label = new JLabel(text);
        label.setFont(font(size, bold));
        label.setForeground(color);
        return label;
    }
    static class Card extends JPanel {
        final Color fill, outline;
        final int arc;
        Card(LayoutManager layout, Color fill, Color outline, int arc) {
            super(layout);
            this.fill = fill; this.outline = outline; this.arc = arc;
            setOpaque(false);
        }
        @Override protected void paintComponent(Graphics original) {
            Graphics2D g = (Graphics2D) original.create();
            smooth(g);
            g.setColor(fill);
            g.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, arc, arc);
            if (outline != null) {
                g.setColor(outline);
                g.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, arc, arc);
            }
            g.dispose();
            super.paintComponent(original);
        }
    }
    static final class Button extends JButton {
        private final boolean primary;
        Button(String text, boolean primary) {
            super(text);
            this.primary = primary;
            setOpaque(false);
            setBorder(new EmptyBorder(8, 14, 8, 14));
            setFocusPainted(false);
            setContentAreaFilled(false);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setFont(font(15, true));
            setForeground(primary ? Color.WHITE : INK);
        }
        @Override protected void paintComponent(Graphics original) {
            Graphics2D g = (Graphics2D) original.create();
            smooth(g);
            Color c = primary ? INK : PAPER;
            if (!isEnabled()) c = primary ? MUTED : SOFT;
            else if (getModel().isPressed()) c = primary ? INK.darker() : LINE;
            else if (getModel().isRollover()) c = primary ? new Color(0x285C4C) : SOFT;
            g.setColor(c);
            g.fillRoundRect(1, 1, getWidth()-3, getHeight()-3, 13, 13);
            g.setColor(isFocusOwner() ? new Color(0xC28A21) : primary ? INK : LINE);
            g.setStroke(new BasicStroke(isFocusOwner() ? 2f : 1f));
            g.drawRoundRect(1, 1, getWidth()-3, getHeight()-3, 13, 13);
            g.dispose();
            super.paintComponent(original);
        }
    }
    static final class Field extends JTextField {
        private final String placeholder;
        Field(String placeholder, String value) {
            super(value);
            this.placeholder = placeholder;
            setOpaque(false);
            setBorder(new EmptyBorder(7, 12, 7, 12));
            setFont(font(15, false)); setForeground(INK); setCaretColor(INK);
            setSelectionColor(new Color(0xCEE5D4));
            setPreferredSize(new Dimension(100, 42));
            addFocusListener(new java.awt.event.FocusAdapter() {
                @Override public void focusGained(java.awt.event.FocusEvent e) { repaint(); }
                @Override public void focusLost(java.awt.event.FocusEvent e) { repaint(); }
            });
        }
        @Override protected void paintComponent(Graphics original) {
            Graphics2D g = (Graphics2D) original.create();
            smooth(g); g.setColor(PAPER);
            g.fillRoundRect(1, 1, getWidth()-3, getHeight()-3, 12, 12);
            g.setColor(isFocusOwner() ? new Color(0x438567) : LINE);
            g.setStroke(new BasicStroke(isFocusOwner() ? 1.7f : 1f));
            g.drawRoundRect(1, 1, getWidth()-3, getHeight()-3, 12, 12);
            if (getText().isEmpty()) {
                g.setFont(getFont()); g.setColor(MUTED);
                g.drawString(placeholder, 13, (getHeight()-g.getFontMetrics().getHeight())/2+g.getFontMetrics().getAscent());
            }
            g.dispose();
            super.paintComponent(original);
        }
    }
    static BufferedImage logo(int size) {
        BufferedImage image = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        smooth(g); g.scale(size/48.0,size/48.0);
        g.setColor(GOLD); g.fillRoundRect(0,0,48,48,14,14);
        Path2D s = new Path2D.Double();
        s.moveTo(9,33); s.curveTo(13,41,25,37,23,30); s.curveTo(21,25,14,27,15,21);
        s.curveTo(16,14,25,16,30,17);
        g.setStroke(new BasicStroke(6.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.setColor(INK); g.draw(s); g.fillOval(24,9,16,16);
        g.setColor(PAPER); g.fillOval(30,9,7,7); g.fillOval(34,14,7,7);
        g.setColor(INK); g.fillOval(34,11,3,3); g.fillOval(38,16,3,3);
        g.dispose();
        return image;
    }
    static String fit(String value, FontMetrics fm, int maxWidth) {
        if (fm.stringWidth(value) <= maxWidth) return value;
        int end = value.length();
        while (end > 0 && fm.stringWidth(value.substring(0,end) + "…") > maxWidth)
            end = value.offsetByCodePoints(end, -1);
        return value.substring(0,end) + "…";
    }
}
