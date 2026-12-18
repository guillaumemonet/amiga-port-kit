package fr.eloane.kit.launcher;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eloane.kit.data.DataDirs;
import fr.eloane.kit.data.DiskSet;
import fr.eloane.kit.data.PortConfig;
import fr.eloane.kit.data.ScanResult;
import java.awt.Component;
import java.awt.Container;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import javax.imageio.ImageIO;
import javax.swing.JComponent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Vérifie le logo et dessine les écrans hors écran (build/launcher-preview/*.png). */
class LauncherRenderTest {

    private static final PortConfig CONFIG = PortConfig.parse("""
            { "game": "Demo Game", "data": {
                "disks": [ { "label": "Disque 1" }, { "label": "Disque 2" } ],
                "download": { "enabled": true, "url": "https://example.org/search?query=demo+game",
                              "description": "Original Amiga game files" } } }
            """);

    @Test
    void logoWebpLoads() {
        BufferedImage logo = Theme.logo();
        assertNotNull(logo, "logo.webp illisible : greffon ImageIO WebP absent ?");
        assertEquals(484, logo.getWidth());
        assertEquals(330, logo.getHeight());
    }

    @Test
    void renderScreens() throws IOException {
        Path out = Path.of("build", "launcher-preview");
        Files.createDirectories(out);

        SplashPanel splash = new SplashPanel();
        splash.setStatus("Lecture de Demo Game (Disk 1 of 2).adf");
        splash.setProgress(0.62);
        save(splash, SplashPanel.SIZE.width, SplashPanel.SIZE.height, out.resolve("splash.png"));

        ScanResult r = new ScanResult(DiskSet.empty(), CONFIG.data().disks(), false, List.of(Path.of("adf")), List.of());
        MissingPanel missing = new MissingPanel(CONFIG, r, "1 disquette(s) importée(s).", a -> { });
        save(missing, MissingPanel.SIZE.width, MissingPanel.SIZE.height, out.resolve("missing.png"));
        assertTrue(Files.size(out.resolve("missing.png")) > 1000);

        PortConfig direct = PortConfig.parse("""
                { "game": "Project X", "data": {
                    "disks": [ { "label": "Disk 1" }, { "label": "Disk 2" }, { "label": "Disk 3" } ],
                    "download": { "url": "https://example.org/", "description": "Amiga archive",
                                  "files": [ "https://example.org/download.php?id=16" ] } } }
                """);
        ScanResult r3 = new ScanResult(DiskSet.empty(), direct.data().disks(), false, List.of(Path.of("adf")), List.of());
        save(new MissingPanel(direct, r3, null, a -> { }), MissingPanel.SIZE.width, MissingPanel.SIZE.height,
                out.resolve("missing-direct.png"));
        MissingPanel fetch = new MissingPanel(direct, r3, null, a -> { });
        fetch.setBusy(true, "Téléchargement de downloads_demose_ADFs.zip");
        fetch.setProgress(0.4);
        save(fetch, MissingPanel.SIZE.width, MissingPanel.SIZE.height, out.resolve("missing-fetch.png"));
    }

    @Test
    void headlessReportsMissingDisksWithDownloadPage(@TempDir Path tmp) {
        IllegalStateException e = assertThrows(IllegalStateException.class, () ->
                PortLauncher.launch(CONFIG, PortLauncher.Options.defaults().withDirs(DataDirs.of(tmp))));
        assertTrue(e.getMessage().contains("example.org"), e.getMessage());
    }

    @Test
    void headlessNoDiskGameStartsAtOnce() {
        PortConfig noDisk = PortConfig.parse("{ \"game\": \"Demo\", \"data\": { \"format\": \"none\" } }");
        DiskSet s = PortLauncher.launch(noDisk, PortLauncher.Options.defaults().withDirs(DataDirs.of(Path.of("x"))));
        assertTrue(s.isEmpty());
        assertTrue(Optional.ofNullable(s).isPresent());
    }

    private static void save(JComponent c, int w, int h, Path file) throws IOException {
        c.setSize(w, h);
        layout(c);
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        c.printAll(g);
        g.dispose();
        ImageIO.write(img, "png", new File(file.toString()));
    }

    private static void layout(Component c) {
        c.doLayout();
        if (c instanceof Container k) {
            for (Component child : k.getComponents()) {
                layout(child);
            }
        }
    }
}
