package fr.eloane.kit.data;

import fr.eloane.kit.adf.Adf;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Les disquettes d'un portage, identifiées d'après {@code config_adf.json}, ou son dossier de
 * fichiers (format {@code "files"} : voir {@link #root()}). C'est ce que le lanceur remet au jeu.
 *
 * <pre>{@code
 * byte[] level = disks.read("disk2:levels/level1.bin");   // disquette précise
 * byte[] font  = disks.read("fonts/topaz.font");          // première disquette qui l'a
 * byte[] track = disks.disk("disk3").get().track(40, 0);
 * }</pre>
 */
public final class DiskSet {

    /**
     * Une disquette trouvée.
     *
     * @param spec   la disquette attendue à laquelle elle a été attribuée
     * @param adf    son contenu
     * @param source le fichier d'où elle vient
     */
    public record Disk(PortConfig.DiskSpec spec, Adf adf, Path source) {

        public String id() {
            return spec.id();
        }
    }

    private static final DiskSet EMPTY = new DiskSet(List.of());

    private final List<Disk> disks;
    /** Dossier des données, pour le format {@code "files"} ; null sinon. */
    private final Path root;

    DiskSet(List<Disk> disks) {
        this(disks, null);
    }

    private DiskSet(List<Disk> disks, Path root) {
        this.disks = List.copyOf(disks);
        this.root = root;
    }

    /** Dossier de fichiers d'origine (format {@code "files"}). */
    public static DiskSet files(Path root) {
        return new DiskSet(List.of(), root.toAbsolutePath().normalize());
    }

    /** Dossier des données du format {@code "files"}, où le jeu lit ses fichiers. */
    public Optional<Path> root() {
        return Optional.ofNullable(root);
    }

    /** Aucun disque : jeu sans disquette, ou données facultatives absentes. */
    public static DiskSet empty() {
        return EMPTY;
    }

    public List<Disk> disks() {
        return disks;
    }

    public boolean isEmpty() {
        return disks.isEmpty() && root == null;
    }

    public int size() {
        return disks.size();
    }

    /** La disquette d'identifiant {@code id} ({@code disk1}…), insensible à la casse. */
    public Optional<Adf> disk(String id) {
        return disks.stream().filter(d -> d.id().equalsIgnoreCase(id)).map(Disk::adf).findFirst();
    }

    /** La disquette numéro {@code index} (0 pour la première trouvée). */
    public Adf disk(int index) {
        return disks.get(index).adf();
    }

    /**
     * Lit un fichier. Le préfixe avant {@code :} peut désigner une disquette par son identifiant
     * ({@code disk2:}) ou son nom de volume ({@code "DEMO  (2/3):"}). Sans préfixe, ou si le
     * préfixe ne désigne aucune disquette, toutes les disquettes sont essayées dans l'ordre.
     */
    public byte[] read(String path) throws IOException {
        if (root != null) {
            return Files.readAllBytes(inRoot(path));
        }
        Optional<Adf> adf = locate(path);
        if (!adf.isPresent()) {
            throw new NoSuchFileException(path, null, "absent de toutes les disquettes");
        }
        return adf.get().read(stripPrefix(path));
    }

    /** Vrai si un fichier existe sur l'une des disquettes (même règle de préfixe que {@link #read}). */
    public boolean exists(String path) {
        try {
            if (root != null) {
                return Files.isRegularFile(inRoot(path));
            }
            return locate(path).isPresent();
        } catch (IOException e) {
            return false;
        }
    }

    /** La disquette qui contient le fichier. */
    private Optional<Adf> locate(String path) throws IOException {
        int colon = path.indexOf(':');
        String rest = stripPrefix(path);
        if (colon > 0) {
            String prefix = path.substring(0, colon);
            for (Disk d : disks) {
                boolean byId = d.id().equalsIgnoreCase(prefix);
                boolean byVolume = d.adf().volumeName().map(v -> v.equalsIgnoreCase(prefix)).orElse(false);
                if (byId || byVolume) {
                    return d.adf().exists(rest) ? Optional.of(d.adf()) : Optional.empty();
                }
            }
        }
        for (Disk d : disks) {
            if (d.adf().exists(rest)) {
                return Optional.of(d.adf());
            }
        }
        return Optional.empty();
    }

    /** Fichier du dossier des données ; refuse de sortir du dossier. */
    private Path inRoot(String path) throws IOException {
        Path p = root.resolve(stripPrefix(path).replace('\\', '/')).normalize();
        if (!p.startsWith(root)) {
            throw new NoSuchFileException(path, null, "hors du dossier des données");
        }
        return p;
    }

    private static String stripPrefix(String path) {
        int colon = path.indexOf(':');
        return colon >= 0 ? path.substring(colon + 1) : path;
    }

    @Override
    public String toString() {
        if (root != null) {
            return "DiskSet[" + root + "]";
        }
        return "DiskSet" + disks.stream().map(d -> d.id() + "=" + d.adf().name()).collect(Collectors.toList());
    }
}
