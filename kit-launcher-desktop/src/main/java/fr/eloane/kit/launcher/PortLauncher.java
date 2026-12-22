package fr.eloane.kit.launcher;

import fr.eloane.kit.data.DataDirs;
import fr.eloane.kit.data.DiskDownloader;
import fr.eloane.kit.data.DiskImporter;
import fr.eloane.kit.data.DiskSet;
import fr.eloane.kit.data.PortConfig;
import fr.eloane.kit.data.PortEditions;
import fr.eloane.kit.data.Progress;
import fr.eloane.kit.data.ScanResult;
import fr.eloane.kit.display.DisplaySettings;
import fr.eloane.kit.display.OptionList;
import java.awt.Desktop;
import java.awt.GraphicsEnvironment;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import javax.swing.JFileChooser;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.filechooser.FileNameExtensionFilter;

/**
 * Démarrage commun des portages desktop : logo du studio pendant la recherche des disquettes,
 * barre de progression, puis écran d'aide si elles manquent (import, page de téléchargement).
 *
 * <pre>{@code
 * public static void main(String[] args) {
 *     DiskSet disks = PortLauncher.launch();   // lit config_adf.json (ressource ou fichier)
 *     new Game(disks).run();
 * }
 * }</pre>
 *
 * <p>Un jeu publié en plusieurs éditions (disquettes, CD32…) les nomme dans {@code config_adf.json}
 * ({@code "editions"}, voir {@link PortEditions}) : la première trouvée est retenue, l'import
 * accepte les fichiers de chacune, et {@link #launchEdition} dit laquelle a été trouvée.
 *
 * <p>À appeler depuis le thread principal, avant d'ouvrir la fenêtre du jeu : l'appel bloque
 * jusqu'à ce que les disquettes soient prêtes. Si l'utilisateur quitte, le programme s'arrête
 * (voir {@link Options#exitOnQuit}).
 */
public final class PortLauncher {

    /**
     * Réglages du lanceur.
     *
     * @param minSplash  durée minimale d'affichage du logo
     * @param dirs       dossiers de recherche et de stockage ; null : {@link DataDirs#desktop}
     * @param exitOnQuit {@code System.exit(0)} si l'utilisateur quitte ; sinon {@link #launch} renvoie null
     */
    public record Options(Duration minSplash, DataDirs dirs, boolean exitOnQuit) {

        public static Options defaults() {
            return new Options(Duration.ofMillis(1500), null, true);
        }

        public Options withMinSplash(Duration d) {
            return new Options(d, dirs, exitOnQuit);
        }

        public Options withDirs(DataDirs d) {
            return new Options(minSplash, d, exitOnQuit);
        }

        public Options withExitOnQuit(boolean b) {
            return new Options(minSplash, dirs, b);
        }
    }

    private PortLauncher() {
    }

    /**
     * Lit {@code config_adf.json} (ressource du classpath ou fichier du dossier courant) et les
     * éditions qu'il nomme, puis démarre.
     */
    public static DiskSet launch() {
        PortEditions editions;
        try {
            editions = PortEditions.locate(Thread.currentThread().getContextClassLoader());
        } catch (IOException | IllegalArgumentException e) {
            throw new IllegalStateException(e.getMessage(), e);
        }
        return launch(editions, Options.defaults());
    }

    /**
     * Démarre avec une configuration et des réglages donnés. Les éditions que la configuration
     * nomme ({@code "editions"}) sont lues à côté, comme ressources du classpath ou fichiers du
     * dossier courant.
     */
    public static DiskSet launch(PortConfig config, Options options) {
        Objects.requireNonNull(config, "config");
        PortEditions editions;
        try {
            editions = config.editions().isEmpty() ? PortEditions.of(config)
                    : PortEditions.load(config, PortEditions.resources(Thread.currentThread().getContextClassLoader()));
        } catch (IOException | IllegalArgumentException e) {
            throw new IllegalStateException(e.getMessage(), e);
        }
        return launch(editions, options);
    }

    /** Démarre avec des éditions données ; renvoie les données de la première trouvée. */
    public static DiskSet launch(PortEditions editions, Options options) {
        PortEditions.Found f = launchEdition(editions, options);
        return f == null ? null : f.result().disks();
    }

    /**
     * Comme {@link #launch(PortEditions, Options)}, en disant aussi quelle édition a été trouvée
     * ({@link PortEditions.Found#edition}) ; null si l'utilisateur quitte sans {@code exitOnQuit}.
     */
    public static PortEditions.Found launchEdition(PortEditions editions, Options options) {
        Objects.requireNonNull(editions, "editions");
        if (SwingUtilities.isEventDispatchThread()) {
            throw new IllegalStateException("PortLauncher.launch() bloque : ne pas l'appeler depuis le thread Swing");
        }
        PortConfig config = editions.main();
        DataDirs dirs = options.dirs() != null ? options.dirs() : DataDirs.desktop(config);
        Theme.useFiles(config.data().usesFiles());
        if (GraphicsEnvironment.isHeadless()) {
            return headless(editions, dirs);
        }
        PortEditions.Found found = new Session(editions, dirs, options).run();
        if (found == null && options.exitOnQuit()) {
            System.exit(0);
        }
        return found;
    }

    /** Sans écran (serveur, tests) : pas de fenêtre, une erreur claire si les disquettes manquent. */
    private static PortEditions.Found headless(PortEditions editions, DataDirs dirs) {
        PortEditions.Found f = editions.scan(dirs, Progress.NONE);
        if (!f.complete()) {
            PortConfig config = editions.main();
            String url = config.data().download().map(d -> " ; téléchargement : " + d.url()).orElse("");
            String what = config.data().usesFiles() ? "fichiers du jeu" : "disquettes";
            String others = editions.others().stream().map(PortConfig::edition).collect(Collectors.joining(", "));
            throw new IllegalStateException(config.game() + " : " + what + " introuvables dans " + dirs.search()
                    + (others.isEmpty() ? "" : " (ni l'édition " + others + ")")
                    + " (propriété -D" + DataDirs.PROPERTY + " pour un autre dossier)" + url);
        }
        return f;
    }

    // ------------------------------------------------------------------ session interactive

    /** Une demande de l'utilisateur, transmise du thread Swing au thread du lanceur. */
    private record Request(MissingPanel.Action action, List<Path> files) {
    }

    private static final class Session {

        private final PortEditions editions;
        private final PortConfig config;
        private final DataDirs dirs;
        private final Options options;
        private final BlockingQueue<Request> requests = new LinkedBlockingQueue<>();

        private LauncherWindow window;
        private SplashPanel splash;
        /** « Options » demandé sur l'écran de démarrage. */
        private volatile boolean optionsAsked;
        private MissingPanel missing;
        /** Avancement réel du travail en cours, lu par l'animation. */
        private volatile double work;
        private volatile String status = "";

        Session(PortEditions editions, DataDirs dirs, Options options) {
            this.editions = editions;
            this.config = editions.main();
            this.dirs = dirs;
            this.options = options;
        }

        PortEditions.Found run() {
            onEdt(() -> {
                window = new LauncherWindow(config.game(), () -> requests.add(new Request(MissingPanel.Action.QUIT, List.of())),
                        files -> requests.add(new Request(MissingPanel.Action.IMPORT, files)));
                splash = new SplashPanel(() -> optionsAsked = true);
                splash.setStatus(Theme.text("searching"));
                window.show(splash);
            });
            try {
                PortEditions.Found result = scanWithSplash();
                String message = null;
                while (!result.complete()) {
                    ScanResult shown = result.result();
                    String msg = message;
                    onEdt(() -> {
                        missing = new MissingPanel(config, editions.others(), shown, msg, a -> requests.add(new Request(a, List.of())));
                        window.show(missing);
                    });
                    Request r = requests.take();
                    message = null;
                    switch (r.action()) {
                        case QUIT -> {
                            return null;
                        }
                        case DOWNLOAD -> message = browse(config.data().download().map(PortConfig.Download::url).orElse(null));
                        case SOURCES -> message = browse(config.data().download().flatMap(PortConfig.Download::sources).orElse(null));
                        case STUDIO -> message = browse(Theme.STUDIO_URL);
                        case FETCH -> message = fetch();
                        case FOLDER -> openFolder();
                        case IMPORT -> {
                            List<Path> files = r.files().isEmpty() ? chooseFiles() : r.files();
                            if (!files.isEmpty()) {
                                message = importFiles(files);
                            }
                        }
                        case RETRY -> { }
                        case OPTIONS -> {
                            if (!showOptions(OptionList.text("back"))) {
                                return null;
                            }
                        }
                        default -> { }
                    }
                    if (r.action() == MissingPanel.Action.IMPORT || r.action() == MissingPanel.Action.RETRY
                            || r.action() == MissingPanel.Action.FETCH) {
                        result = scanInMissingPanel();
                    }
                }
                if (optionsAsked && !showOptions(OptionList.text("play"))) {
                    return null;
                }
                return result;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return null;
            } finally {
                onEdt(() -> {
                    if (window != null) {
                        window.dispose();
                    }
                });
            }
        }

        /**
         * Recherche avec le logo. La barre affiche le plus petit de l'avancement réel et du temps
         * écoulé rapporté à {@code minSplash} : elle se remplit régulièrement, même quand la
         * recherche est instantanée, et n'arrive au bout que lorsque tout est prêt.
         */
        private PortEditions.Found scanWithSplash() throws InterruptedException {
            long start = System.nanoTime();
            long min = Math.max(0, options.minSplash().toNanos());
            AtomicReference<Timer> timer = new AtomicReference<>();
            onEdt(() -> {
                Timer t = new Timer(16, e -> {
                    double time = min == 0 ? 1 : (System.nanoTime() - start) / (double) min;
                    splash.setProgress(Math.min(work, time));
                    splash.setStatus(status);
                });
                t.start();
                timer.set(t);
            });
            PortEditions.Found r = editions.scan(dirs, (f, name) -> {
                work = f * 0.999; // 100 % seulement quand le résultat est connu
                status = name.isEmpty() ? Theme.text("searching") : Theme.text("reading", name);
            });
            work = 1;
            status = r.complete() ? Theme.text("ready") : "";
            long left = min - (System.nanoTime() - start);
            if (left > 0) {
                Thread.sleep(left / 1_000_000, (int) (left % 1_000_000));
            }
            Thread.sleep(120); // laisse la barre pleine visible un instant
            onEdt(() -> {
                timer.get().stop();
                splash.setProgress(1);
            });
            return r;
        }

        /** Écran « Options » ; false si l'utilisateur quitte. */
        private boolean showOptions(String primary) throws InterruptedException {
            DisplaySettings settings = DisplaySettings.load(DisplaySettings.desktopFile(config.id()));
            settings.threeD(config.render3d());
            onEdt(() -> window.show(new OptionsPanel(settings, primary,
                    () -> requests.add(new Request(MissingPanel.Action.RETRY, List.of())),
                    () -> requests.add(new Request(MissingPanel.Action.QUIT, List.of())))));
            while (true) {
                Request r = requests.take();
                if (r.action() == MissingPanel.Action.QUIT) {
                    return false;
                }
                if (r.action() == MissingPanel.Action.RETRY) {
                    return true;
                }
            }
        }

        private PortEditions.Found scanInMissingPanel() {
            onEdt(() -> missing.setBusy(true, Theme.text("searching")));
            PortEditions.Found r = editions.scan(dirs, (f, name) -> SwingUtilities.invokeLater(() -> {
                missing.setProgress(f);
                if (!name.isEmpty()) {
                    missing.setBusy(true, Theme.text("reading", name));
                }
            }));
            if (r.complete()) {
                pause(250);
            }
            return r;
        }

        private String importFiles(List<Path> files) {
            onEdt(() -> missing.setBusy(true, ""));
            DiskImporter.Result r = editions.importFiles(dirs.storage(), files, (f, name) ->
                    SwingUtilities.invokeLater(() -> {
                        missing.setProgress(f);
                        missing.setBusy(true, Theme.text("importing", name));
                    }));
            String msg = r.written().isEmpty() ? Theme.text("nothing.imported") : Theme.text("imported", r.written().size());
            if (!r.problems().isEmpty()) {
                msg += "\n" + r.problems().stream().limit(3).collect(Collectors.joining("\n"));
            }
            return msg;
        }

        /** Téléchargement direct ({@code data.download.files}), demandé par l'utilisateur. */
        private String fetch() {
            PortConfig.Download d = config.data().download().filter(PortConfig.Download::direct).orElse(null);
            if (d == null) {
                return null;
            }
            onEdt(() -> missing.setBusy(true, ""));
            DiskImporter.Result r = new DiskDownloader(dirs.storage(), "amiga-port-kit (" + config.id() + ")", config)
                    .download(d.files(), (f, name) -> SwingUtilities.invokeLater(() -> {
                        missing.setProgress(f);
                        if (!name.isEmpty()) {
                            missing.setBusy(true, Theme.text("fetching", name));
                        }
                    }));
            String msg = r.written().isEmpty()
                    ? (r.problems().isEmpty() ? Theme.text("nothing.imported") : Theme.text("fetch.failed"))
                    : Theme.text("imported", r.written().size());
            if (!r.problems().isEmpty()) {
                msg += "\n" + r.problems().stream().limit(3).collect(Collectors.joining("\n"));
            }
            return msg;
        }

        private List<Path> chooseFiles() {
            AtomicReference<List<Path>> out = new AtomicReference<>(List.of());
            onEdt(() -> {
                JFileChooser fc = new JFileChooser();
                fc.setMultiSelectionEnabled(true);
                boolean files = editions.all().stream().anyMatch(c -> c.data().usesFiles());
                boolean disks = editions.all().stream().anyMatch(c -> c.data().usesDisks());
                if (files && disks) {
                    // plusieurs éditions : disquettes, archives et images de CD (le .cue est ignoré à l'import)
                    fc.setFileSelectionMode(JFileChooser.FILES_AND_DIRECTORIES);
                    fc.setFileFilter(new FileNameExtensionFilter(Theme.text("editions.chooser"),
                            "adf", "adz", "gz", "zip", "ipf", "lha", "lzh", "iso", "bin", "cue"));
                } else if (files) {
                    fc.setFileSelectionMode(JFileChooser.FILES_AND_DIRECTORIES);
                    fc.setFileFilter(new FileNameExtensionFilter(Theme.text("chooser"), "lha", "lzh", "zip", "iso", "bin", "cue"));
                } else {
                    fc.setFileFilter(new FileNameExtensionFilter(Theme.text("chooser"), "adf", "adz", "gz", "zip", "ipf"));
                }
                if (fc.showOpenDialog(window) == JFileChooser.APPROVE_OPTION) {
                    out.set(List.of(fc.getSelectedFiles()).stream().map(File::toPath).toList());
                }
            });
            return out.get();
        }

        /** Ouvre une page dans le navigateur ; renvoie un message si le navigateur n'a pas pu s'ouvrir. */
        private String browse(java.net.URI url) {
            if (url == null) {
                return null;
            }
            try {
                if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                    Desktop.getDesktop().browse(url);
                    return null;
                }
            } catch (IOException | RuntimeException e) {
                // repli ci-dessous
            }
            try {
                Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(url.toString()), null);
            } catch (RuntimeException e) {
                // pas de presse-papiers : l'adresse reste affichée
            }
            return Theme.text("browser.failed", url);
        }

        private void openFolder() {
            try {
                Files.createDirectories(dirs.storage());
                if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.OPEN)) {
                    Desktop.getDesktop().open(dirs.storage().toFile());
                }
            } catch (IOException | RuntimeException e) {
                // sans gestionnaire de fichiers, rien de plus à faire
            }
        }

        private static void pause(long ms) {
            try {
                Thread.sleep(ms);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }

        private static void onEdt(Runnable r) {
            try {
                SwingUtilities.invokeAndWait(r);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (java.lang.reflect.InvocationTargetException e) {
                throw new IllegalStateException(e.getCause());
            }
        }
    }
}
