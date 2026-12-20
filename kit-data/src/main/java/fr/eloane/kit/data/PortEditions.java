package fr.eloane.kit.data;

import fr.eloane.kit.adf.AdfImages;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Les éditions d'un jeu qu'un portage accepte : par exemple les disquettes et le CD32.
 * Le joueur n'en possède souvent qu'une ; le lanceur prend la première trouvée.
 *
 * <p>La configuration principale ({@code config_adf.json}) nomme les autres dans {@code "editions"} ;
 * chacune est un fichier de configuration complet, rangé à côté (ressources du classpath, assets
 * Android), avec le même {@code "id"} : toutes partagent le dossier de stockage.
 *
 * <pre>{@code
 * // config_adf.json : { "game": "Demo Game", "edition": "Floppy disks",
 * //                     "editions": ["config_cd.json"], "data": { "format": "ADF", ... } }
 * // config_cd.json  : { "game": "Demo Game", "id": "demo", "edition": "CD32",
 * //                     "data": { "format": "files", "files": { "required": [...] } } }
 * PortEditions editions = PortEditions.load(main, name -> getAssets().open(name));
 * PortEditions.Found f = editions.scan(dirs, Progress.NONE);
 * if (f.complete() && f.edition().data().usesFiles()) { ... }   // le CD32
 * }</pre>
 *
 * <p>Un portage sans {@code "editions"} n'a qu'une édition : tout se passe comme avec
 * {@link DiskScanner} et {@link DiskImporter} seuls.
 */
public final class PortEditions {

    /** Ouvre un fichier de configuration voisin, par son nom. */
    @FunctionalInterface
    public interface Source {
        InputStream open(String name) throws IOException;
    }

    /** Ouvre (à nouveau) le fichier à importer : il peut être lu une fois par édition essayée. */
    @FunctionalInterface
    public interface Opener {
        InputStream open() throws IOException;
    }

    /**
     * Résultat d'une recherche.
     *
     * @param edition l'édition trouvée ; si aucune n'est complète, la principale
     * @param result  la recherche de cette édition
     */
    public record Found(PortConfig edition, ScanResult result) {

        /** Le jeu peut démarrer. */
        public boolean complete() {
            return result.complete();
        }
    }

    private final List<PortConfig> all;

    /** @param all les éditions, la principale d'abord */
    public PortEditions(List<PortConfig> all) {
        if (all.isEmpty()) {
            throw new IllegalArgumentException("aucune édition");
        }
        String id = all.get(0).id();
        for (PortConfig c : all) {
            if (!c.id().equals(id)) {
                throw new IllegalArgumentException("édition « " + c.edition() + " » : id \"" + c.id()
                        + "\" au lieu de \"" + id + "\" (toutes les éditions partagent le dossier de stockage)");
            }
        }
        this.all = List.copyOf(all);
    }

    /** Une seule édition. */
    public static PortEditions of(PortConfig main) {
        return new PortEditions(List.of(main));
    }

    /** La configuration principale et les éditions qu'elle nomme, lues par {@code source}. */
    public static PortEditions load(PortConfig main, Source source) throws IOException {
        List<PortConfig> all = new ArrayList<>();
        all.add(main);
        for (String name : main.editions()) {
            try (InputStream in = source.open(name)) {
                if (in == null) {
                    throw new FileNotFoundException(name);
                }
                all.add(PortConfig.load(in));
            } catch (IOException | RuntimeException e) {
                throw new IOException(PortConfig.FILE_NAME + " : édition " + name + " introuvable ou illisible : "
                        + e.getMessage(), e);
            }
        }
        return new PortEditions(all);
    }

    /**
     * Comme {@link PortConfig#locate} : la configuration principale du classpath (ou du dossier
     * courant), et ses éditions à côté.
     */
    public static PortEditions locate(ClassLoader loader) throws IOException {
        PortConfig main = PortConfig.locate(loader);
        return load(main, name -> {
            InputStream in = loader.getResourceAsStream(name);
            return in != null ? in : java.nio.file.Files.newInputStream(java.nio.file.Paths.get(name));
        });
    }

    /** La configuration principale ({@code config_adf.json}). */
    public PortConfig main() {
        return all.get(0);
    }

    /** Toutes les éditions, la principale d'abord. */
    public List<PortConfig> all() {
        return all;
    }

    /** Les éditions autres que la principale. */
    public List<PortConfig> others() {
        return all.subList(1, all.size());
    }

    /**
     * Cherche chaque édition, dans l'ordre, jusqu'à en trouver une complète. Ne lève pas
     * d'exception (voir {@link DiskScanner#scan}).
     */
    public Found scan(DataDirs dirs, Progress progress) {
        Found first = null;
        int n = all.size();
        for (int i = 0; i < n; i++) {
            PortConfig c = all.get(i);
            int k = i;
            ScanResult r = new DiskScanner(c, dirs).scan((f, name) -> progress.update((k + f) / n, name));
            if (r.complete()) {
                progress.update(1, "");
                return new Found(c, r);
            }
            if (first == null) {
                first = new Found(c, r);
            }
        }
        progress.update(1, "");
        return first;
    }

    /**
     * Importe un fichier choisi par le joueur pour l'édition qui le reconnaît : les disquettes
     * ({@code .adf}, {@code .adz}, {@code .zip} de disquettes) d'abord, puis les archives et images
     * de CD ({@code .lha}, {@code .zip}, {@code .iso}, {@code .bin}). Un {@code .cue} est ignoré
     * sans erreur : il ne décrit que les pistes, les données sont dans le {@code .bin}.
     *
     * @param storage dossier de stockage ({@link DataDirs#storage})
     * @param name    nom du fichier, qui décide des éditions essayées
     * @param open    ouvre le fichier, une fois par édition essayée
     */
    public DiskImporter.Result importStream(Path storage, String name, Opener open) {
        String n = name.toLowerCase(Locale.ROOT);
        if (n.endsWith(".cue")) {
            return new DiskImporter.Result(List.of(), 0, List.of());
        }
        List<PortConfig> tried = new ArrayList<>();
        for (PortConfig c : all) {
            if (c.data().usesDisks() && AdfImages.isCandidateName(name)) {
                tried.add(c);
            }
        }
        for (PortConfig c : all) {
            if (c.data().usesFiles() && GameFiles.isArchiveName(name)) {
                tried.add(c);
            }
        }
        if (tried.isEmpty()) {
            String what = all.stream().anyMatch(c -> c.data().usesFiles())
                    ? "ni disquette (.adf, .adz, .zip), ni archive (.lha, .zip), ni image de CD (.iso, .bin)"
                    : "pas une image de disquette (.adf, .adz, .zip)";
            return new DiskImporter.Result(List.of(), 0, List.of(name + " : " + what));
        }
        List<String> problems = null;
        for (PortConfig c : tried) {
            DiskImporter.Result r;
            try (InputStream in = open.open()) {
                if (in == null) {
                    throw new FileNotFoundException(name);
                }
                r = new DiskImporter(storage, c).importStream(name, in);
            } catch (IOException | RuntimeException e) {
                r = new DiskImporter.Result(List.of(), 0, List.of(name + " : " + e.getMessage()));
            }
            if (!r.written().isEmpty() || r.skipped() > 0) {
                return r;
            }
            if (problems == null && !r.problems().isEmpty()) {
                problems = r.problems();
            }
        }
        return new DiskImporter.Result(List.of(), 0,
                problems != null ? problems : List.of(name + " : aucune donnée du jeu dans ce fichier"));
    }
}
