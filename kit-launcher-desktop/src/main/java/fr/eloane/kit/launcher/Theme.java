package fr.eloane.kit.launcher;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.util.Locale;
import java.util.Map;
import javax.imageio.ImageIO;

/** Couleurs, polices, textes et logo du studio, communs à tous les écrans du lanceur. */
final class Theme {

    /** Fond du logo. */
    static final Color BACKGROUND = new Color(0x00203A);
    /** Fond des zones en retrait (rail de la barre, zone de dépôt). */
    static final Color SUNKEN = new Color(0x0A2C4A);
    /** Cyan du « E ». */
    static final Color CYAN = new Color(0x13E5E0);
    /** Rouge des barres du logo. */
    static final Color RED = new Color(0xCA2340);
    static final Color TEXT = new Color(0xE8EEF4);
    static final Color MUTED = new Color(0x8FA3B8);

    /** Hauteur de la barre de progression, en bas de la fenêtre. */
    static final int BAR_HEIGHT = 6;

    private static BufferedImage logo;
    private static boolean logoLoaded;

    private Theme() {
    }

    static Font font(int style, float size) {
        return new Font(Font.SANS_SERIF, style, 12).deriveFont(size);
    }

    static void quality(Graphics2D g) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
    }

    /** Le logo du studio (ressource {@code logo.webp}), ou null s'il est illisible. */
    static synchronized BufferedImage logo() {
        if (!logoLoaded) {
            logoLoaded = true;
            ImageIO.scanForPlugins(); // greffon WebP, quel que soit le chargeur de classes
            try (InputStream in = Theme.class.getResourceAsStream("logo.webp")) {
                logo = in == null ? null : ImageIO.read(in);
            } catch (IOException | RuntimeException e) {
                logo = null;
            }
        }
        return logo;
    }

    // ------------------------------------------------------------------ textes

    private static final Map<String, String> FR = Map.ofEntries(
            Map.entry("searching", "Recherche des disquettes…"),
            Map.entry("reading", "Lecture de %s"),
            Map.entry("importing", "Import de %s"),
            Map.entry("ready", "Prêt"),
            Map.entry("missing.title", "Disquettes introuvables"),
            Map.entry("missing.intro", "%s a besoin des disquettes originales du jeu (fichiers ADF). "
                    + "Elles ne sont pas fournies avec le portage."),
            Map.entry("missing.list", "Manquant : %s"),
            Map.entry("missing.none", "Aucune disquette du jeu n'a été trouvée."),
            Map.entry("drop", "Glissez ici vos fichiers .adf, .adz ou .zip"),
            Map.entry("import", "Importer des fichiers…"),
            Map.entry("download", "Page de téléchargement"),
            Map.entry("fetch", "Télécharger"),
            Map.entry("fetching", "Téléchargement de %s"),
            Map.entry("fetch.failed", "Échec du téléchargement."),
            Map.entry("folder", "Ouvrir le dossier"),
            Map.entry("retry", "Réessayer"),
            Map.entry("quit", "Quitter"),
            Map.entry("chooser", "Disquettes du jeu (ADF, ADZ, ZIP)"),
            Map.entry("searched", "Dossiers examinés : %s"),
            Map.entry("imported", "%d disquette(s) importée(s)."),
            Map.entry("nothing.imported", "Aucune nouvelle disquette importée."),
            Map.entry("browser.failed", "Impossible d'ouvrir le navigateur. Adresse copiée dans le presse-papiers : %s"));

    private static final Map<String, String> EN = Map.ofEntries(
            Map.entry("searching", "Looking for the game disks…"),
            Map.entry("reading", "Reading %s"),
            Map.entry("importing", "Importing %s"),
            Map.entry("ready", "Ready"),
            Map.entry("missing.title", "Game disks not found"),
            Map.entry("missing.intro", "%s needs the original game disks (ADF files). "
                    + "They are not included with this port."),
            Map.entry("missing.list", "Missing: %s"),
            Map.entry("missing.none", "No disk of the game was found."),
            Map.entry("drop", "Drop your .adf, .adz or .zip files here"),
            Map.entry("import", "Import files…"),
            Map.entry("download", "Download page"),
            Map.entry("fetch", "Download"),
            Map.entry("fetching", "Downloading %s"),
            Map.entry("fetch.failed", "Download failed."),
            Map.entry("folder", "Open folder"),
            Map.entry("retry", "Retry"),
            Map.entry("quit", "Quit"),
            Map.entry("chooser", "Game disks (ADF, ADZ, ZIP)"),
            Map.entry("searched", "Folders searched: %s"),
            Map.entry("imported", "%d disk(s) imported."),
            Map.entry("nothing.imported", "No new disk imported."),
            Map.entry("browser.failed", "Could not open the browser. Address copied to the clipboard: %s"));

    static String text(String key, Object... args) {
        Map<String, String> m = "fr".equals(Locale.getDefault().getLanguage()) ? FR : EN;
        String s = m.getOrDefault(key, key);
        return args.length == 0 ? s : String.format(s, args);
    }
}
