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

        SplashPanel splash = new SplashPanel(() -> { });
        splash.setStatus("Lecture de Demo Game (Disk 1 of 2).adf");
        splash.setProgress(0.62);
        save(splash, SplashPanel.SIZE.width, SplashPanel.SIZE.height, out.resolve("splash.png"));

        ScanResult r = new ScanResult(DiskSet.empty(), CONFIG.data().disks(), false, List.of(Path.of("adf")), List.of());
        MissingPanel missing = new MissingPanel(CONFIG, r, "1 disquette(s) importée(s).", a -> { });
        save(missing, MissingPanel.SIZE.width, MissingPanel.SIZE.height, out.resolve("missing.png"));
        assertTrue(Files.size(out.resolve("missing.png")) > 1000);

        PortConfig direct = PortConfig.parse("""
                { "game": "Demo Game", "data": {
                    "disks": [ { "label": "Disk A" }, { "label": "Disk B" }, { "label": "Disk C" } ],
                    "download": { "url": "https://example.org/", "description": "Disk images (4 MB)",
                                  "license": "permission", "sources": "https://github.com/example/demo-game",
                                  "files": [ "https://example.org/disks.zip" ] } } }
                """);
        ScanResult r3 = new ScanResult(DiskSet.empty(), direct.data().disks(), false, List.of(Path.of("adf")), List.of());
        save(new MissingPanel(direct, r3, null, a -> { }), MissingPanel.SIZE.width, MissingPanel.SIZE.height,
                out.resolve("missing-direct.png"));
        MissingPanel fetch = new MissingPanel(direct, r3, null, a -> { });
        fetch.setBusy(true, "Téléchargement de disks.zip");
        fetch.setProgress(0.4);
        save(fetch, MissingPanel.SIZE.width, MissingPanel.SIZE.height, out.resolve("missing-fetch.png"));

        fr.eloane.kit.display.DisplaySettings settings = new fr.eloane.kit.display.DisplaySettings();
        settings.shader(fr.eloane.kit.display.DisplaySettings.Shader.CRT);
        settings.gpu("NVIDIA GeForce RTX 3070 Laptop GPU/PCIe/SSE2, OpenGL 4.6.0");
        OptionsPanel options = new OptionsPanel(settings, "Jouer", () -> { }, () -> { });
        save(options, OptionsPanel.SIZE.width, OptionsPanel.SIZE.height, out.resolve("options.png"));

        PortConfig files = PortConfig.parse("""
                { "game": "Demo Game", "data": { "format": "files",
                    "files": { "dir": "DemoGame", "required": [ "DemoGame.Exe" ] },
                    "download": { "url": "https://example.org/demo-game",
                                  "description": "Full game released for free by its authors — 19 archives (183 MB)", "license": "freeware",
                                  "files": [ "https://example.org/demo-game.lha" ] } } }
                """);
        // deux éditions : disquettes, ou le CD32
        PortConfig floppies = PortConfig.parse("""
                { "game": "Demo Game", "id": "demo", "edition": "Disquettes", "editions": ["config_cd.json"],
                  "data": { "disks": [ { "label": "Disk 1" }, { "label": "Disk 2" } ],
                            "download": { "url": "https://example.org/demo-game/",
                                          "description": "Original Amiga game disks", "license": "commercial" } } }
                """);
        PortConfig cd32 = PortConfig.parse("""
                { "game": "Demo Game", "id": "demo", "edition": "CD32",
                  "data": { "format": "files", "files": { "required": [ "demo.dat" ] } } }
                """);
        ScanResult r5 = new ScanResult(DiskSet.empty(), floppies.data().disks(), false, List.of(Path.of("adf")), List.of());
        save(new MissingPanel(floppies, List.of(cd32), r5, null, a -> { }), MissingPanel.SIZE.width, MissingPanel.SIZE.height,
                out.resolve("missing-editions.png"));

        Theme.useFiles(true);
        try {
            ScanResult r4 = new ScanResult(DiskSet.empty(), List.of(), false, List.of(Path.of("data")), List.of());
            save(new MissingPanel(files, r4, null, a -> { }), MissingPanel.SIZE.width, MissingPanel.SIZE.height,
                    out.resolve("missing-files.png"));
        } finally {
            Theme.useFiles(false);
        }
    }

    @Test
    void headlessReportsMissingDisksWithDownloadPage(@TempDir Path tmp) {
        IllegalStateException e = assertThrows(IllegalStateException.class, () ->
                PortLauncher.launch(CONFIG, PortLauncher.Options.defaults().withDirs(DataDirs.of(tmp))));
        assertTrue(e.getMessage().contains("example.org"), e.getMessage());
    }

    @Test
    void headlessKeepsTheEditionFound(@TempDir Path tmp) {
        // l'édition principale manque (disquettes), l'autre n'a besoin de rien : c'est elle qui est retenue
        PortConfig main = PortConfig.parse("""
                { "game": "Demo", "id": "demo", "edition": "Floppy disks", "data": { "disks": [ { "label": "Disk 1", "volume": "DEMO1" } ] } }
                """);
        PortConfig other = PortConfig.parse("""
                { "game": "Demo", "id": "demo", "edition": "CD32", "data": { "format": "none" } }
                """);
        fr.eloane.kit.data.PortEditions editions = new fr.eloane.kit.data.PortEditions(List.of(main, other));
        fr.eloane.kit.data.PortEditions.Found f = PortLauncher.launchEdition(editions,
                PortLauncher.Options.defaults().withDirs(DataDirs.of(tmp)));
        assertEquals("CD32", f.edition().edition());
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> PortLauncher.launch(main,
                PortLauncher.Options.defaults().withDirs(DataDirs.of(tmp))));
        assertTrue(e.getMessage().contains("Demo"), e.getMessage());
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
