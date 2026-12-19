package fr.eloane.kit.launcher;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.Font;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.border.EmptyBorder;

/** Écran de démarrage : logo du studio, ligne d'état, barre de progression en bas. */
final class SplashPanel extends JPanel {

    private static final long serialVersionUID = 1L;

    static final Dimension SIZE = new Dimension(560, 400);

    private final Widgets.ProgressStrip strip = new Widgets.ProgressStrip();
    private final JLabel status = new JLabel(" ");

    /** @param onOptions clic sur « Options » (ou touche O) pendant la recherche */
    SplashPanel(Runnable onOptions) {
        super(new BorderLayout());
        setBackground(Theme.BACKGROUND);
        setPreferredSize(SIZE);
        add(new Widgets.LogoView(SIZE.height - 40, 48), BorderLayout.CENTER);

        status.setFont(Theme.font(Font.PLAIN, 12f));
        status.setForeground(Theme.MUTED);
        status.setBorder(new EmptyBorder(0, 18, 10, 18));

        JLabel options = new JLabel(Theme.text("options.link"));
        options.setFont(Theme.font(Font.PLAIN, 12f));
        options.setForeground(Theme.CYAN);
        options.setBorder(new EmptyBorder(0, 18, 10, 18));
        options.setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR));
        options.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mousePressed(java.awt.event.MouseEvent e) {
                options.setText(Theme.text("options.asked"));
                onOptions.run();
            }
        });
        getInputMap(WHEN_IN_FOCUSED_WINDOW).put(javax.swing.KeyStroke.getKeyStroke('o'), "kit-options");
        getInputMap(WHEN_IN_FOCUSED_WINDOW).put(javax.swing.KeyStroke.getKeyStroke('O'), "kit-options");
        getActionMap().put("kit-options", new javax.swing.AbstractAction() {
            private static final long serialVersionUID = 1L;

            @Override
            public void actionPerformed(java.awt.event.ActionEvent e) {
                options.setText(Theme.text("options.asked"));
                onOptions.run();
            }
        });

        JPanel south = new JPanel(new BorderLayout());
        south.setOpaque(false);
        south.add(status, BorderLayout.CENTER);
        south.add(options, BorderLayout.EAST);
        south.add(strip, BorderLayout.SOUTH);
        add(south, BorderLayout.SOUTH);
    }

    void setProgress(double fraction) {
        strip.setFraction(fraction);
    }

    void setStatus(String text) {
        status.setText(text == null || text.isEmpty() ? " " : text);
    }
}
