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
            Map.entry("missing.intro.sps", "%s a besoin des disquettes originales du jeu, sous forme des images IPF "
                    + "de la SPS (Software Preservation Society), n° %s. Elles ne sont pas fournies avec le portage ; "
                    + "les autres copies (ADF, versions modifiées) ne sont pas acceptées."),
            Map.entry("missing.list", "Manquant : %s"),
            Map.entry("other.edition", "Accepté aussi : %s (%s)"),
            Map.entry("edition.disks", "images de disquettes .adf, .adz, .ipf ou .zip"),
            Map.entry("edition.files", "image de CD .iso ou .bin avec son .cue, archive .lha ou .zip, ou dossier du jeu"),
            Map.entry("editions.chooser", "Données du jeu (ADF, ADZ, IPF, ZIP, LHA, ISO, BIN) ou dossier du jeu"),
            Map.entry("missing.none", "Aucune disquette du jeu n'a été trouvée."),
            Map.entry("drop", "Glissez ici vos fichiers .adf, .adz, .ipf ou .zip"),
            Map.entry("import", "Importer des fichiers…"),
            Map.entry("download", "Page de téléchargement"),
            Map.entry("fetch", "Télécharger"),
            Map.entry("sources", "Sources officielles du jeu : %s"),
            Map.entry("studio", "Un portage Eloane Studio — %s"),
            Map.entry("fetching", "Téléchargement de %s"),
            Map.entry("fetch.failed", "Échec du téléchargement."),
            Map.entry("folder", "Ouvrir le dossier"),
            Map.entry("retry", "Réessayer"),
            Map.entry("options", "Options"),
            Map.entry("options.link", "Options (O)"),
            Map.entry("options.asked", "Options après la recherche…"),
            Map.entry("quit", "Quitter"),
            Map.entry("chooser", "Disquettes du jeu (ADF, ADZ, ZIP)"),
            Map.entry("searched", "Dossiers examinés : %s"),
            Map.entry("imported", "%d disquette(s) importée(s)."),
            Map.entry("nothing.imported", "Aucune nouvelle disquette importée."),
            Map.entry("browser.failed", "Impossible d'ouvrir le navigateur. Adresse copiée dans le presse-papiers : %s"),
            // format "files" : dossier de fichiers plutôt que disquettes
            Map.entry("files.searching", "Recherche des fichiers du jeu…"),
            Map.entry("files.missing.title", "Fichiers du jeu introuvables"),
            Map.entry("files.missing.intro", "%s a besoin des fichiers originaux du jeu : les archives publiées "
                    + "(.lha ou .zip) ou le dossier où le jeu est déjà installé. Ils ne sont pas fournis avec le portage."),
            Map.entry("files.missing.none", "Aucun fichier du jeu n'a été trouvé."),
            Map.entry("files.drop", "Glissez ici les archives .lha ou .zip, ou le dossier du jeu"),
            Map.entry("files.chooser", "Archives du jeu (LHA, ZIP) ou dossier du jeu"),
            Map.entry("files.imported", "%d archive(s) ou dossier(s) pris en compte."),
            Map.entry("files.nothing.imported", "Aucun fichier du jeu importé."));

    private static final Map<String, String> EN = Map.ofEntries(
            Map.entry("searching", "Looking for the game disks…"),
            Map.entry("reading", "Reading %s"),
            Map.entry("importing", "Importing %s"),
            Map.entry("ready", "Ready"),
            Map.entry("missing.title", "Game disks not found"),
            Map.entry("missing.intro", "%s needs the original game disks (ADF files). "
                    + "They are not included with this port."),
            Map.entry("missing.intro.sps", "%s needs the original game disks, as the SPS (Software Preservation "
                    + "Society) IPF images, no. %s. They are not included with this port; other copies (ADF, modified "
                    + "versions) are not accepted."),
            Map.entry("missing.list", "Missing: %s"),
            Map.entry("other.edition", "Also accepted: %s (%s)"),
            Map.entry("edition.disks", "floppy disk images .adf, .adz, .ipf or .zip"),
            Map.entry("edition.files", "CD image .iso or .bin with its .cue, archive .lha or .zip, or the game's folder"),
            Map.entry("editions.chooser", "Game data (ADF, ADZ, IPF, ZIP, LHA, ISO, BIN) or game folder"),
            Map.entry("missing.none", "No disk of the game was found."),
            Map.entry("drop", "Drop your .adf, .adz, .ipf or .zip files here"),
            Map.entry("import", "Import files…"),
            Map.entry("download", "Download page"),
            Map.entry("fetch", "Download"),
            Map.entry("sources", "Official game sources: %s"),
            Map.entry("studio", "An Eloane Studio port — %s"),
            Map.entry("fetching", "Downloading %s"),
            Map.entry("fetch.failed", "Download failed."),
            Map.entry("folder", "Open folder"),
            Map.entry("retry", "Retry"),
            Map.entry("options", "Options"),
            Map.entry("options.link", "Options (O)"),
            Map.entry("options.asked", "Options after the search…"),
            Map.entry("quit", "Quit"),
            Map.entry("chooser", "Game disks (ADF, ADZ, ZIP)"),
            Map.entry("searched", "Folders searched: %s"),
            Map.entry("imported", "%d disk(s) imported."),
            Map.entry("nothing.imported", "No new disk imported."),
            Map.entry("browser.failed", "Could not open the browser. Address copied to the clipboard: %s"),
            Map.entry("files.searching", "Looking for the game files…"),
            Map.entry("files.missing.title", "Game files not found"),
            Map.entry("files.missing.intro", "%s needs the original game files: the published archives "
                    + "(.lha or .zip) or the folder where the game is already installed. They are not included with the port."),
            Map.entry("files.missing.none", "No file of the game was found."),
            Map.entry("files.drop", "Drop the .lha or .zip archives, or the game folder, here"),
            Map.entry("files.chooser", "Game archives (LHA, ZIP) or game folder"),
            Map.entry("files.imported", "%d archive(s) or folder(s) taken into account."),
            Map.entry("files.nothing.imported", "No game file imported."));

    /** Site du studio, dans la langue de l'utilisateur. */
    static final java.net.URI STUDIO_URL = java.net.URI.create(
            "fr".equals(Locale.getDefault().getLanguage()) ? "https://studio.eloane.fr/" : "https://studio.eloane.fr/en/");

    /** Textes du format {@code "files"} (dossier de fichiers) à la place de ceux des disquettes. */
    private static volatile boolean files;

    static void useFiles(boolean b) {
        files = b;
    }

    static String text(String key, Object... args) {
        Map<String, String> m = "fr".equals(Locale.getDefault().getLanguage()) ? FR : EN;
        String s = files && m.containsKey("files." + key) ? m.get("files." + key) : m.getOrDefault(key, key);
        return args.length == 0 ? s : String.format(s, args);
    }
}
