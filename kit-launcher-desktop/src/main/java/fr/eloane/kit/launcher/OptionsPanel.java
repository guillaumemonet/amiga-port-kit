package fr.eloane.kit.launcher;

import fr.eloane.kit.display.DisplaySettings;
import fr.eloane.kit.display.OptionList;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.DisplayMode;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GraphicsDevice;
import java.awt.GraphicsEnvironment;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import javax.swing.AbstractAction;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.KeyStroke;
import javax.swing.border.EmptyBorder;

/**
 * Écran « Options » : affichage (mode, écran, résolution, rendu…) et commandes. Les réglages sont
 * enregistrés à chaque changement. Clavier : flèches haut et bas pour choisir, gauche et droite
 * pour changer, Entrée pour jouer.
 */
final class OptionsPanel extends JPanel {

    private static final long serialVersionUID = 1L;

    static final Dimension SIZE = new Dimension(760, 640);
    private static final int ROW = 30;
    private static final int HEADER = 34;

    private final transient DisplaySettings settings;
    private transient List<OptionList.Option> options = List.of();
    private final Rows rows = new Rows();
    private final JLabel hint;
    private int selected;

    /**
     * @param primary libellé du bouton principal (« Jouer » ou « Retour »)
     * @param onDone  bouton principal ; {@code onQuit} : bouton « Quitter »
     */
    OptionsPanel(DisplaySettings settings, String primary, Runnable onDone, Runnable onQuit) {
        super(new BorderLayout());
        this.settings = settings;
        setBackground(Theme.BACKGROUND);
        setPreferredSize(SIZE);

        JPanel north = new JPanel(new BorderLayout());
        north.setOpaque(false);
        north.add(new Widgets.LogoView(80, 10), BorderLayout.NORTH);
        JLabel title = Widgets.text(OptionList.text("options"), 21f, Font.BOLD, Theme.TEXT, 680);
        title.setBorder(new EmptyBorder(0, 40, 6, 40));
        north.add(title, BorderLayout.SOUTH);
        add(north, BorderLayout.NORTH);

        rows.setBorder(new EmptyBorder(0, 40, 0, 40));
        add(rows, BorderLayout.CENTER);

        hint = Widgets.text(" ", 12f, Font.PLAIN, Theme.MUTED, 680);
        String gpu = settings.gpu().isEmpty() ? OptionList.text("gpu.unknown") : OptionList.text("gpu", settings.gpu());
        JLabel gpuLabel = Widgets.text(gpu, 12f, Font.PLAIN, Theme.MUTED, 680);
        JPanel info = new JPanel(new BorderLayout());
        info.setOpaque(false);
        info.setBorder(new EmptyBorder(6, 40, 0, 40));
        info.add(hint, BorderLayout.NORTH);
        info.add(gpuLabel, BorderLayout.SOUTH);

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        buttons.setOpaque(false);
        buttons.setBorder(new EmptyBorder(12, 32, 18, 32));
        Widgets.FlatButton quit = new Widgets.FlatButton(Theme.text("quit"), false);
        quit.addActionListener(e -> onQuit.run());
        Widgets.FlatButton done = new Widgets.FlatButton(primary, true);
        done.addActionListener(e -> onDone.run());
        buttons.add(quit);
        buttons.add(done);

        JPanel south = new JPanel(new BorderLayout());
        south.setOpaque(false);
        south.add(info, BorderLayout.NORTH);
        south.add(buttons, BorderLayout.CENTER);
        south.add(new Widgets.ProgressStrip(), BorderLayout.SOUTH);
        add(south, BorderLayout.SOUTH);

        key(KeyEvent.VK_UP, () -> select(selected - 1));
        key(KeyEvent.VK_DOWN, () -> select(selected + 1));
        key(KeyEvent.VK_LEFT, () -> change(selected, -1));
        key(KeyEvent.VK_RIGHT, () -> change(selected, 1));
        key(KeyEvent.VK_ENTER, onDone);
        rebuild();
    }

    private void key(int code, Runnable r) {
        String name = "kit-" + code;
        getInputMap(WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(code, 0), name);
        getActionMap().put(name, new AbstractAction() {
            private static final long serialVersionUID = 1L;

            @Override
            public void actionPerformed(java.awt.event.ActionEvent e) {
                r.run();
            }
        });
    }

    /** Refait la liste : les options visibles dépendent des valeurs (intensité seulement avec les scanlines…). */
    private void rebuild() {
        String key = options.isEmpty() ? null : options.get(Math.min(selected, options.size() - 1)).key();
        options = OptionList.desktop(settings, monitors(), resolutions(settings.monitor()));
        selected = 0;
        for (int i = 0; i < options.size(); i++) {
            if (options.get(i).key().equals(key)) {
                selected = i;
            }
        }
        showHint();
        rows.revalidate();
        rows.repaint();
    }

    private void select(int i) {
        selected = Math.floorMod(i, options.size());
        showHint();
        rows.repaint();
    }

    private void change(int i, int delta) {
        OptionList.Option o = options.get(i);
        if (delta > 0) {
            o.next();
        } else {
            o.previous();
        }
        if (o.key().equals("monitor")) {
            settings.fullscreenSize(0, 0); // les résolutions dépendent de l'écran
        }
        settings.save();
        selected = i;
        rebuild();
    }

    private void showHint() {
        String h = options.isEmpty() ? "" : options.get(selected).hint();
        hint.setText(Widgets.html(h.isEmpty() ? " " : h, 680));
    }

    // ------------------------------------------------------------------ écrans

    /** Les écrans, le principal en premier (même ordre que GLFW). */
    private static List<GraphicsDevice> devices() {
        List<GraphicsDevice> list = new ArrayList<>();
        try {
            GraphicsEnvironment ge = GraphicsEnvironment.getLocalGraphicsEnvironment();
            GraphicsDevice primary = ge.getDefaultScreenDevice();
            list.add(primary);
            for (GraphicsDevice d : ge.getScreenDevices()) {
                if (d != primary) {
                    list.add(d);
                }
            }
        } catch (RuntimeException e) {
            // pas d'écran : liste vide
        }
        return list;
    }

    private static List<String> monitors() {
        List<String> out = new ArrayList<>();
        List<GraphicsDevice> list = devices();
        for (int i = 0; i < list.size(); i++) {
            DisplayMode m = list.get(i).getDisplayMode();
            String size = m.getWidth() + " × " + m.getHeight();
            out.add(OptionList.text(i == 0 ? "monitor.primary" : "monitor.other", i + 1, size));
        }
        return out;
    }

    /** Résolutions de l'écran, de la plus grande à la plus petite, sans doublon. */
    private static List<int[]> resolutions(int monitor) {
        List<GraphicsDevice> list = devices();
        if (list.isEmpty()) {
            return List.of();
        }
        GraphicsDevice d = list.get(Math.min(monitor, list.size() - 1));
        List<int[]> out = new ArrayList<>();
        for (DisplayMode m : d.getDisplayModes()) {
            if (m.getWidth() < 640 || m.getHeight() < 480) {
                continue;
            }
            boolean known = out.stream().anyMatch(r -> r[0] == m.getWidth() && r[1] == m.getHeight());
            if (!known) {
                out.add(new int[] {m.getWidth(), m.getHeight()});
            }
        }
        out.sort(Comparator.<int[]>comparingInt(r -> r[0] * r[1]).reversed());
        return out;
    }

    // ------------------------------------------------------------------ liste

    /** Les lignes : rubriques, libellé à gauche, valeur entre flèches à droite. */
    private final class Rows extends JComponent {

        private static final long serialVersionUID = 1L;

        Rows() {
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            MouseAdapter mouse = new MouseAdapter() {
                @Override
                public void mouseMoved(MouseEvent e) {
                    int i = rowAt(e.getY());
                    if (i >= 0 && i != selected) {
                        select(i);
                    }
                }

                @Override
                public void mousePressed(MouseEvent e) {
                    int i = rowAt(e.getY());
                    if (i < 0) {
                        return;
                    }
                    // flèche gauche ou clic droit : valeur précédente
                    boolean back = e.getButton() == MouseEvent.BUTTON3 || e.getX() < valueLeft() + 24;
                    change(i, back ? -1 : 1);
                }
            };
            addMouseListener(mouse);
            addMouseMotionListener(mouse);
        }

        private int valueLeft() {
            return getWidth() - getInsets().right - 300;
        }

        /** Ligne sous ce y, ou -1. */
        private int rowAt(int y) {
            int top = 0;
            String section = null;
            for (int i = 0; i < options.size(); i++) {
                OptionList.Option o = options.get(i);
                if (!o.section().equals(section)) {
                    section = o.section();
                    top += HEADER;
                }
                if (y >= top && y < top + ROW) {
                    return i;
                }
                top += ROW;
            }
            return -1;
        }

        @Override
        public Dimension getPreferredSize() {
            return new Dimension(SIZE.width, 2 * HEADER + options.size() * ROW);
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            Theme.quality(g);
            int left = getInsets().left;
            int right = getWidth() - getInsets().right;
            int valueLeft = valueLeft();
            int top = 0;
            String section = null;
            for (int i = 0; i < options.size(); i++) {
                OptionList.Option o = options.get(i);
                if (!o.section().equals(section)) {
                    section = o.section();
                    g.setFont(Theme.font(Font.BOLD, 12f));
                    g.setColor(Theme.CYAN);
                    g.drawString(section.toUpperCase(java.util.Locale.ROOT), left, top + HEADER - 10);
                    top += HEADER;
                }
                boolean on = i == selected;
                if (on) {
                    g.setColor(Theme.SUNKEN);
                    g.fillRoundRect(left - 10, top + 1, right - left + 20, ROW - 2, 8, 8);
                }
                FontMetrics fm;
                g.setFont(Theme.font(Font.PLAIN, 14f));
                fm = g.getFontMetrics();
                int base = top + (ROW + fm.getAscent() - fm.getDescent()) / 2;
                g.setColor(Theme.TEXT);
                g.drawString(o.label(), left, base);
                // valeur centrée entre ‹ et ›
                Color arrows = on ? Theme.CYAN : Theme.MUTED;
                g.setColor(arrows);
                g.setFont(Theme.font(Font.BOLD, 16f));
                g.drawString("‹", valueLeft + 6, base);
                g.drawString("›", right - 12, base);
                g.setFont(Theme.font(on ? Font.BOLD : Font.PLAIN, 14f));
                fm = g.getFontMetrics();
                String v = o.value();
                g.setColor(on ? Theme.TEXT : new Color(0xC8D4E0));
                g.drawString(v, valueLeft + (right - valueLeft - fm.stringWidth(v)) / 2, base);
                top += ROW;
            }
            g.dispose();
        }
    }
}
