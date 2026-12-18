package fr.eloane.kit.launcher;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.GradientPaint;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.SwingConstants;
import javax.swing.border.EmptyBorder;

/** Petits composants dessinés aux couleurs du studio. */
final class Widgets {

    private Widgets() {
    }

    /** Le logo, centré et mis à l'échelle sans déformation dans l'espace disponible. */
    static final class LogoView extends JComponent {

        private static final long serialVersionUID = 1L;
        private final int margin;

        LogoView(int preferredHeight, int margin) {
            this.margin = margin;
            setPreferredSize(new Dimension(10, preferredHeight));
            setOpaque(false);
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            Theme.quality(g);
            BufferedImage logo = Theme.logo();
            int w = getWidth() - 2 * margin;
            int h = getHeight() - 2 * margin;
            if (logo != null && w > 0 && h > 0) {
                double s = Math.min((double) w / logo.getWidth(), (double) h / logo.getHeight());
                int dw = (int) Math.round(logo.getWidth() * s);
                int dh = (int) Math.round(logo.getHeight() * s);
                g.drawImage(logo, (getWidth() - dw) / 2, (getHeight() - dh) / 2, dw, dh, null);
            } else {
                g.setColor(Theme.TEXT);
                g.setFont(Theme.font(java.awt.Font.BOLD, 36f));
                FontMetrics fm = g.getFontMetrics();
                String s = "ELOANE STUDIO";
                g.drawString(s, (getWidth() - fm.stringWidth(s)) / 2, getHeight() / 2 + fm.getAscent() / 2);
            }
            g.dispose();
        }
    }

    /** Barre de progression fine, du cyan au rouge du logo, collée au bas de la fenêtre. */
    static final class ProgressStrip extends JComponent {

        private static final long serialVersionUID = 1L;
        private double fraction;

        ProgressStrip() {
            setPreferredSize(new Dimension(10, Theme.BAR_HEIGHT));
            setOpaque(true);
        }

        void setFraction(double f) {
            double v = Math.max(0, Math.min(1, f));
            if (v != fraction) {
                fraction = v;
                repaint();
            }
        }

        double fraction() {
            return fraction;
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            int w = getWidth();
            int h = getHeight();
            g.setColor(Theme.SUNKEN);
            g.fillRect(0, 0, w, h);
            int fill = (int) Math.round(w * fraction);
            if (fill > 0) {
                // Le dégradé couvre toute la largeur : la couleur de tête vire au rouge en approchant de la fin.
                g.setPaint(new GradientPaint(0, 0, Theme.CYAN, Math.max(1, w), 0, Theme.RED));
                g.fillRect(0, 0, fill, h);
                g.setColor(new Color(255, 255, 255, 70));
                g.fillRect(0, 0, fill, Math.max(1, h / 3));
            }
            g.dispose();
        }
    }

    /** Bouton plat : plein cyan (principal) ou contour cyan (secondaire). */
    static final class FlatButton extends JButton {

        private static final long serialVersionUID = 1L;
        private final boolean primary;

        FlatButton(String text, boolean primary) {
            super(text);
            this.primary = primary;
            setFont(Theme.font(java.awt.Font.BOLD, 13f));
            setForeground(primary ? Theme.BACKGROUND : Theme.TEXT);
            setBorder(new EmptyBorder(8, 14, 8, 14));
            setContentAreaFilled(false);
            setFocusPainted(false);
            setOpaque(false);
            setRolloverEnabled(true);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            Theme.quality(g);
            boolean hot = getModel().isRollover() || isFocusOwner();
            boolean down = getModel().isPressed();
            int w = getWidth() - 1;
            int h = getHeight() - 1;
            if (primary) {
                Color c = down ? Theme.CYAN.darker() : hot ? Theme.CYAN.brighter() : Theme.CYAN;
                g.setColor(isEnabled() ? c : Theme.MUTED);
                g.fillRoundRect(0, 0, w, h, 8, 8);
            } else {
                if (hot || down) {
                    g.setColor(new Color(0x13, 0xE5, 0xE0, down ? 60 : 30));
                    g.fillRoundRect(0, 0, w, h, 8, 8);
                }
                g.setStroke(new BasicStroke(1.2f));
                g.setColor(isEnabled() ? Theme.CYAN : Theme.MUTED);
                g.drawRoundRect(0, 0, w, h, 8, 8);
            }
            g.dispose();
            super.paintComponent(g0);
        }
    }

    /** Texte sur fond sombre, avec retour à la ligne. */
    static JLabel text(String s, float size, int style, Color color, int width) {
        JLabel l = new JLabel(html(s, width));
        l.setFont(Theme.font(style, size));
        l.setForeground(color);
        l.setHorizontalAlignment(SwingConstants.LEFT);
        l.setAlignmentX(0f);
        return l;
    }

    static String html(String s, int width) {
        String esc = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\n", "<br>");
        // Le HTML de Swing exprime la largeur CSS en points : 1 px d'écran = 3/4 de « px » CSS.
        return "<html><div style='width:" + (width * 3 / 4) + "px'>" + esc + "</div></html>";
    }
}
