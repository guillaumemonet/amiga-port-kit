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

    SplashPanel() {
        super(new BorderLayout());
        setBackground(Theme.BACKGROUND);
        setPreferredSize(SIZE);
        add(new Widgets.LogoView(SIZE.height - 40, 48), BorderLayout.CENTER);

        status.setFont(Theme.font(Font.PLAIN, 12f));
        status.setForeground(Theme.MUTED);
        status.setBorder(new EmptyBorder(0, 18, 10, 18));

        JPanel south = new JPanel(new BorderLayout());
        south.setOpaque(false);
        south.add(status, BorderLayout.CENTER);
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
