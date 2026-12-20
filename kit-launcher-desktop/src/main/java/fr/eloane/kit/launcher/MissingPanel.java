package fr.eloane.kit.launcher;

import fr.eloane.kit.data.PortConfig;
import fr.eloane.kit.data.ScanResult;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.border.EmptyBorder;

/**
 * Écran affiché quand les disquettes manquent : explication, autres éditions acceptées, zone de
 * dépôt, import, lien vers la page de téléchargement de {@code config_adf.json}.
 */
final class MissingPanel extends JPanel {

    private static final long serialVersionUID = 1L;

    static final Dimension SIZE = new Dimension(760, 500);
    /** Largeur du texte en pixels ; le HTML de Swing compte en points (×4/3), d'où la conversion dans {@link Widgets#html}. */
    private static final int TEXT_WIDTH = 680;
    private static final Color MISSING = new Color(0xFF6B81);

    /** Ce que l'utilisateur peut demander. */
    enum Action { FETCH, IMPORT, DOWNLOAD, SOURCES, STUDIO, FOLDER, RETRY, OPTIONS, QUIT }

    private final Widgets.ProgressStrip strip = new Widgets.ProgressStrip();
    private final JLabel info;
    private final JComponent buttons;

    MissingPanel(PortConfig config, ScanResult result, String message, Consumer<Action> onAction) {
        this(config, java.util.List.of(), result, message, onAction);
    }

    MissingPanel(PortConfig config, java.util.List<PortConfig> others, ScanResult result, String message,
                 Consumer<Action> onAction) {
        super(new BorderLayout());
        setBackground(Theme.BACKGROUND);
        setPreferredSize(SIZE);

        add(new Widgets.LogoView(130, 16), BorderLayout.NORTH);

        JPanel body = new JPanel();
        body.setOpaque(false);
        body.setLayout(new BoxLayout(body, BoxLayout.Y_AXIS));
        body.setBorder(new EmptyBorder(0, 40, 0, 40));
        body.setMaximumSize(new Dimension(SIZE.width, Integer.MAX_VALUE));

        body.add(Widgets.text(Theme.text("missing.title"), 21f, Font.BOLD, Theme.TEXT, TEXT_WIDTH));
        body.add(Box.createVerticalStrut(8));
        body.add(Widgets.text(Theme.text("missing.intro", config.game()), 13f, Font.PLAIN, Theme.TEXT, TEXT_WIDTH));
        body.add(Box.createVerticalStrut(6));
        String missing = result.missing().isEmpty()
                ? Theme.text("missing.none")
                : Theme.text("missing.list", result.missing().stream().map(PortConfig.DiskSpec::label)
                        .collect(Collectors.joining(", ")));
        body.add(Widgets.text(missing, 13f, Font.BOLD, MISSING, TEXT_WIDTH));
        for (PortConfig other : others) {
            // autre édition acceptée (PortEditions), le CD32 à côté des disquettes par exemple
            String what = Theme.text(other.data().usesFiles() ? "edition.files" : "edition.disks");
            body.add(Box.createVerticalStrut(4));
            body.add(Widgets.text(Theme.text("other.edition", other.edition(), what), 13f, Font.PLAIN, Theme.TEXT, TEXT_WIDTH));
        }
        body.add(Box.createVerticalStrut(16));
        if (config.data().localImport()) {
            DropZone zone = new DropZone(Theme.text("drop"));
            zone.setAlignmentX(0f);
            body.add(zone);
            body.add(Box.createVerticalStrut(10));
        }
        info = Widgets.text(message == null ? " " : message, 12f, Font.PLAIN, Theme.MUTED, TEXT_WIDTH);
        body.add(info);
        config.data().download().filter(PortConfig.Download::enabled).ifPresent(d -> {
            String host = d.direct() ? d.files().get(0).url().getHost() : d.url().getHost();
            String desc = (d.description().isBlank() ? "" : d.description() + " — ") + host;
            body.add(Box.createVerticalStrut(4));
            body.add(Widgets.text(desc, 12f, Font.PLAIN, Theme.MUTED, TEXT_WIDTH));
            d.sources().ifPresent(src -> {
                // lien vers les sources officielles (licence libre, données comprises)
                body.add(Box.createVerticalStrut(4));
                body.add(link(Theme.text("sources", src.getHost() + src.getPath()), Theme.CYAN, Action.SOURCES, onAction));
            });
        });
        // le studio, sur chaque portage (pas de don dans le jeu : seulement un lien vers son site)
        body.add(Box.createVerticalStrut(10));
        body.add(link(Theme.text("studio", Theme.STUDIO_URL.getHost()), Theme.MUTED, Action.STUDIO, onAction));
        add(body, BorderLayout.CENTER);

        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        left.setOpaque(false);
        // Téléchargement direct possible : c'est le bouton principal, il remplace le lien vers la page.
        boolean direct = config.data().download().map(PortConfig.Download::direct).orElse(false);
        if (direct) {
            left.add(button("fetch", true, Action.FETCH, onAction));
        }
        if (config.data().localImport()) {
            left.add(button("import", !direct, Action.IMPORT, onAction));
        }
        config.data().download().filter(PortConfig.Download::enabled).filter(d -> !d.direct())
                .ifPresent(d -> left.add(button("download", !config.data().localImport(), Action.DOWNLOAD, onAction)));
        if (config.data().localImport()) {
            left.add(button("folder", false, Action.FOLDER, onAction));
        }
        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        right.setOpaque(false);
        right.add(button("options", false, Action.OPTIONS, onAction));
        right.add(button("retry", false, Action.RETRY, onAction));
        right.add(button("quit", false, Action.QUIT, onAction));
        JPanel row = new JPanel(new BorderLayout());
        row.setOpaque(false);
        row.add(left, BorderLayout.WEST);
        row.add(right, BorderLayout.EAST);
        buttons = row;

        JPanel south = new JPanel(new BorderLayout());
        south.setOpaque(false);
        row.setBorder(new EmptyBorder(14, 32, 18, 32));
        south.add(row, BorderLayout.CENTER);
        south.add(strip, BorderLayout.SOUTH);
        add(south, BorderLayout.SOUTH);
    }

    /** Texte cliquable, avec une main au survol. */
    private static JLabel link(String text, Color color, Action a, Consumer<Action> onAction) {
        JLabel link = Widgets.text(text, 12f, Font.PLAIN, color, TEXT_WIDTH);
        link.setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR));
        link.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mouseClicked(java.awt.event.MouseEvent e) {
                onAction.accept(a);
            }
        });
        return link;
    }

    private static Widgets.FlatButton button(String key, boolean primary, Action a, Consumer<Action> onAction) {
        Widgets.FlatButton b = new Widgets.FlatButton(Theme.text(key), primary);
        b.addActionListener(e -> onAction.accept(a));
        return b;
    }

    void setProgress(double fraction) {
        strip.setFraction(fraction);
    }

    /** Pendant un import ou une nouvelle recherche : boutons désactivés, message d'avancement. */
    void setBusy(boolean busy, String message) {
        for (java.awt.Component group : buttons.getComponents()) {
            for (java.awt.Component c : ((java.awt.Container) group).getComponents()) {
                c.setEnabled(!busy);
            }
        }
        info.setText(Widgets.html(message == null || message.isEmpty() ? " " : message, TEXT_WIDTH));
    }

    /** Zone de dépôt en pointillés (le dépôt lui-même est géré par toute la fenêtre). */
    private static final class DropZone extends JComponent {

        private static final long serialVersionUID = 1L;
        private final String label;

        DropZone(String label) {
            this.label = label;
            setPreferredSize(new Dimension(TEXT_WIDTH, 64));
            setMaximumSize(new Dimension(Integer.MAX_VALUE, 64));
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            Theme.quality(g);
            int w = getWidth() - 1;
            int h = getHeight() - 1;
            g.setColor(Theme.SUNKEN);
            g.fillRoundRect(0, 0, w, h, 12, 12);
            g.setColor(new Color(0x13, 0xE5, 0xE0, 150));
            g.setStroke(new BasicStroke(1.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 1f, new float[] {6f, 5f}, 0f));
            g.drawRoundRect(0, 0, w, h, 12, 12);
            g.setFont(Theme.font(Font.PLAIN, 13f));
            g.setColor(Theme.TEXT);
            FontMetrics fm = g.getFontMetrics();
            g.drawString(label, (getWidth() - fm.stringWidth(label)) / 2, (getHeight() + fm.getAscent() - fm.getDescent()) / 2);
            g.dispose();
        }
    }
}
