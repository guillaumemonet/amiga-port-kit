package fr.eloane.kit.data;

import java.io.File;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Dossiers où un portage range et cherche ses disquettes.
 *
 * <p>Sur desktop, les ADF importés vont dans {@code ~/.amiga-ports/<id>/adf}. La recherche suit
 * cet ordre :
 * <ol>
 *   <li>la propriété système {@code port.adf.dir} (plusieurs dossiers séparés par
 *       {@link File#pathSeparator}) ;</li>
 *   <li>la variable d'environnement {@code PORT_ADF_DIR} ;</li>
 *   <li>le dossier de stockage {@code ~/.amiga-ports/<id>/adf} ;</li>
 *   <li>{@code ./adf} puis {@code ../adf} : en développement, le dossier {@code adf/} du dossier
 *       de travail {@code ports/<nom>-java/}.</li>
 * </ol>
 *
 * <p>Sur Android, construire l'instance avec {@link #of} à partir de {@code getFilesDir()}.
 *
 * @param storage dossier où les disquettes importées sont copiées
 * @param search  dossiers examinés, dans l'ordre
 */
public record DataDirs(Path storage, List<Path> search) {

    /** Propriété système qui désigne le ou les dossiers d'ADF. */
    public static final String PROPERTY = "port.adf.dir";
    /** Variable d'environnement qui désigne le ou les dossiers d'ADF. */
    public static final String ENV = "PORT_ADF_DIR";
    /** Racine des données de tous les portages, sous le dossier de l'utilisateur. */
    public static final String ROOT = ".amiga-ports";

    public DataDirs {
        search = List.copyOf(search);
    }

    /** Dossier de données d'un portage sur desktop : {@code ~/.amiga-ports/<id>}. */
    public static Path userDataDir(String id) {
        return Paths.get(System.getProperty("user.home"), ROOT, id);
    }

    /** Dossiers par défaut d'un portage desktop. */
    public static DataDirs desktop(PortConfig config) {
        Path storage = userDataDir(config.id()).resolve("adf");
        Set<Path> dirs = new LinkedHashSet<>();
        addAll(dirs, System.getProperty(PROPERTY));
        addAll(dirs, System.getenv(ENV));
        dirs.add(storage);
        dirs.add(Paths.get("adf"));
        dirs.add(Paths.get("..", "adf"));
        List<Path> list = new ArrayList<>();
        for (Path p : dirs) {
            list.add(p.toAbsolutePath().normalize());
        }
        return new DataDirs(storage.toAbsolutePath(), list);
    }

    /** Dossiers explicites (Android, tests...) : le stockage est aussi le premier dossier examiné. */
    public static DataDirs of(Path storage, Path... more) {
        List<Path> list = new ArrayList<>();
        list.add(storage);
        list.addAll(List.of(more));
        return new DataDirs(storage, list);
    }

    private static void addAll(Set<Path> dirs, String value) {
        if (value == null || value.trim().isEmpty()) {
            return;
        }
        for (String s : value.split(File.pathSeparator)) {
            if (!s.trim().isEmpty()) {
                dirs.add(Paths.get(s.trim()));
            }
        }
    }
}
